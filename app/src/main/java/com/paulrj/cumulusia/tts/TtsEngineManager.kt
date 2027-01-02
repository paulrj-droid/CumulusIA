package com.paulrj.cumulusia.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

// ============================================================================
// ENUMERACIÓN DE PROVEEDORES DE VOZ
// ============================================================================
enum class TtsProvider {
    ANDROID_DEFAULT,
    LOCAL_DOWNLOADED,
    ELEVEN_LABS
}

/** 🎚️ (14-dic-2026) Dónde se guarda el modelo de voz de ElevenLabs elegido (en «TtsPrefs») y cuál se usa por defecto. */
const val ELEVEN_MODEL_PREF = "elevenlabs_model"
const val ELEVEN_DEFAULT_MODEL = "eleven_v4"

// ============================================================================
// GESTOR DE MOTOR TTS
// ============================================================================
class TtsEngineManager(
    private val context: Context
) : TextToSpeech.OnInitListener {

    private var androidTts: TextToSpeech? = null
    private var isAndroidTtsReady = false
    private var mediaPlayer: MediaPlayer? = null

    // ========================================================================
    // 👄 MEDIDOR DE VOZ PARA LA BOCA DEL AVATAR
    //    Escucha lo que sale por el parlante de la voz de Android y de ElevenLabs (el volumen real, unas 20 veces
    //    por segundo): la boca se abre cuando suena y se CIERRA en cada pausa. La voz descargada (.onnx) ya
    //    manda su volumen real por su cuenta. Si el teléfono no deja medir, se usa el modo de antes.
    // ========================================================================
    private var meter: android.media.audiofx.Visualizer? = null
    @Volatile private var meterActive = false
    private var androidSessionId = 0

    private fun meterOn(sessionId: Int): Boolean {
        meterOff()
        if (sessionId == 0) return false
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false
        return try {
            val v = android.media.audiofx.Visualizer(sessionId)
            v.enabled = false
            val range = android.media.audiofx.Visualizer.getCaptureSizeRange()
            v.captureSize = 512.coerceIn(range[0], range[1])
            runCatching { v.scalingMode = android.media.audiofx.Visualizer.SCALING_MODE_NORMALIZED }
            v.setDataCaptureListener(object : android.media.audiofx.Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(vis: android.media.audiofx.Visualizer?, wave: ByteArray?, rate: Int) {
                    val w = wave ?: return
                    if (w.isEmpty()) return
                    var sum = 0.0
                    for (b in w) { val x = ((b.toInt() and 0xFF) - 128) / 128.0; sum += x * x }
                    val rms = kotlin.math.sqrt(sum / w.size).toFloat()
                    com.paulrj.cumulusia.ui.AvatarVoice.push(minOf(1f, rms * 3.2f))
                }
                override fun onFftDataCapture(vis: android.media.audiofx.Visualizer?, fft: ByteArray?, rate: Int) = Unit
            }, android.media.audiofx.Visualizer.getMaxCaptureRate(), true, false)
            v.enabled = true
            meter = v; meterActive = true
            true
        } catch (t: Throwable) {
            android.util.Log.w("CumulusTTS", "Avatar: no se pudo medir la voz (${t.message})")
            meterOff(); false
        }
    }

    private fun meterOff() {
        meterActive = false
        meter?.let { v -> runCatching { v.enabled = false }; runCatching { v.release() } }
        meter = null
    }

    // ========================================================================
    // 🔊 (2-ene-2027, entrega 970) VOLUMEN PAREJO DE LA VOZ DEL TELÉFONO (ver VoiceLevel). El teléfono entrega cada pedacito de la voz un instante antes de
    //    que suene: se mide, y un regulador puesto SOLO en la sesión de esa voz (la misma de la boca) sube un poco lo que viene bajo y baja lo que viene fuerte.
    //    La sigue diciendo el teléfono, igual que siempre: no cambian la voz, los avisos de cada palabra ni cómo se interrumpe. Si el teléfono no lo permite, suena
    //    como antes. (ElevenLabs y las voces .onnx se emparejan antes de sonar: ver evenVolume y speakWithLocalVoice.)
    // ========================================================================
    @Volatile private var evenLive: VoiceLevel.Live? = null
    private var evenKnob: android.media.audiofx.DynamicsProcessing? = null

    private fun evenOn(sessionId: Int) {
        evenOff()
        if (sessionId <= 0 || !VoiceLevel.wantedNow()) return
        val knob = try {
            val stages = android.media.audiofx.DynamicsProcessing.Config.Builder(
                android.media.audiofx.DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, false, 0, false, 0, false, 0, false).build()   // (solo el volumen de entrada)
            android.media.audiofx.DynamicsProcessing(0, sessionId, stages).also { evenKnob = it; it.setInputGainAllChannelsTo(0f); it.setEnabled(true) }
        } catch (e: Throwable) {
            android.util.Log.w("CumulusTTS", "Volumen parejo: este teléfono no lo permite", e)
            evenOff(); return
        }
        val prefs = context.getSharedPreferences("TtsPrefs", Context.MODE_PRIVATE)
        val key = "voice_level_${androidVoiceName ?: "telefono"}_${appLocaleForTts().language}"   // (el volumen de siempre de esta voz)
        val live = VoiceLevel.Live(prefs.getFloat(key, Float.NaN).toDouble())
        evenLive = live
        Thread({
            try {
                while (evenLive === live) {
                    knob.setInputGainAllChannelsTo(live.gain(android.os.SystemClock.uptimeMillis()).toFloat())
                    Thread.sleep(40L)
                }
            } catch (e: Throwable) {
                if (evenLive === live) android.util.Log.w("CumulusTTS", "Volumen parejo: se detuvo", e)   // (si no, es que terminó de hablar)
            }
            live.learned().let { if (!it.isNaN()) prefs.edit().putFloat(key, it.toFloat()).apply() }
            android.util.Log.d("CumulusTTS", "🔊 Volumen parejo: movió hasta ${"%.1f".format(live.most)} dB")
        }, "voz-pareja").start()
    }

    /** Terminó de hablar (o la callaron): se saca el regulador. */
    private fun evenOff() {
        evenLive = null
        evenKnob?.let { k -> runCatching { k.setEnabled(false) }; runCatching { k.release() } }
        evenKnob = null
    }

    private val httpClient = OkHttpClient()

    var currentProvider: TtsProvider = TtsProvider.ANDROID_DEFAULT
    var currentLocalVoicePath: String? = null
    var androidVoiceName: String? = null
    var elevenLabsApiKey: String = ""
    var elevenLabsVoiceId: String = "21m00Tcm4TlvDq8ikWAM" // Voice ID por defecto (Ej: Rachel)
    // Último motivo por el que ElevenLabs rechazó la voz (se muestra al usuario en vez de callar)
    @Volatile var lastElevenError: String? = null

    // 🔔 La voz de Android avisa cuándo TERMINA de hablar. Antes avisaba apenas empezaba, y la
    //    conversación por voz creía que la IA ya se había callado (la interrupción no funcionaba
    //    y su propia voz se tomaba como si hablaras tú).
    private val mainHandler = Handler(Looper.getMainLooper())
    private val androidDone = ConcurrentHashMap<String, Pair<Int, () -> Unit>>()
    @Volatile private var pendingAndroid: Pair<String, (() -> Unit)?>? = null
    // La parte de ElevenLabs que está sonando espera aquí a que termine (stop() la libera)
    private var playbackWaiter: (() -> Unit)? = null
    // Cada vez que se habla o se detiene cambia el número: así un audio viejo nunca suena encima del nuevo
    private val speakSession = AtomicInteger(0)

    // 🗣️ Voz descargada o subida (.onnx, motor sherpa-onnx): lo que está sonando y por qué no pudo hablar
    @Volatile private var localTrack: AudioTrack? = null
    @Volatile var lastLocalError: String? = null
    /** Qué está haciendo la voz del teléfono la primera vez («Preparando la voz…», «Bajando los datos…»). */
    @Volatile var onLocalStatus: ((String) -> Unit)? = null

    init {
        // Inicializar TTS nativo de Android
        androidTts = TextToSpeech(context.applicationContext, this)

        // Cargar preferencias
        reloadVoiceChoice()
    }

    /**
     * 🔄 Lee la voz elegida (Android, voz descargada .onnx o ElevenLabs) desde lo guardado.
     * Se lee CADA VEZ que la IA va a hablar: así, si clonas una voz con ElevenLabs (USAR) o eliges otra, se usa esa al
     * tiro. Antes se leía solo al crear el motor y quedaba pegada la voz anterior (por ejemplo la .onnx), y ElevenLabs
     * no sonaba.
     */
    private fun reloadVoiceChoice() {
        val prefs = context.getSharedPreferences("TtsPrefs", Context.MODE_PRIVATE)
        val providerName = prefs.getString("selected_provider", TtsProvider.ANDROID_DEFAULT.name)
        currentProvider = try {
            TtsProvider.valueOf(providerName!!)
        } catch (e: Exception) {
            TtsProvider.ANDROID_DEFAULT
        }
        currentLocalVoicePath = prefs.getString("local_voice_path", null)
        // 🎯 (888) la voz que corresponde al idioma en que está la app AHORA (cada idioma recuerda la que elegiste en él)
        val name = VoiceTwin.chosen(prefs, VoiceTwin.lang(appLocaleForTts()))
        if (name != null) {
            if (name != androidVoiceName) { androidVoiceName = name; if (isAndroidTtsReady) applyAndroidVoice() }
        } else if (androidVoiceName != null) {
            // (elegiste la predeterminada del teléfono para este idioma)
            androidVoiceName = null
            if (isAndroidTtsReady) runCatching { androidTts?.language = appLocaleForTts() }
        }
        elevenLabsApiKey = ElevenKey.prefs(context).getString("elevenlabs_api_key", "") ?: ""   // 🔐 (891)
        elevenLabsVoiceId = prefs.getString("elevenlabs_voice_id", "21m00Tcm4TlvDq8ikWAM") ?: "21m00Tcm4TlvDq8ikWAM"
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            androidTts?.language = appLocaleForTts()   // (858) el motor habla en el idioma de la app
            // 💬 (1-ene-2027, entrega 957) su voz, con la barra «Asistente de IA» si el teléfono la tiene aparte
            runCatching { if (com.paulrj.cumulusia.ai.AssistantBar.use(context)) androidTts?.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()) }
            applyAndroidVoice()
            androidTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                // 🎭 Avatar: empieza a sonar esta parte → los gestos van al compás
                override fun onStart(utteranceId: String?) {
                    if (utteranceId != null) runCatching { evenLive?.started(utteranceId, android.os.SystemClock.uptimeMillis()) }   // 🔊 (970)
                    androidPartText.remove(utteranceId)?.let { part ->
                        androidNowText = part   // 👄 (para saber dónde vienen las pausas: comas, puntos…)
                        runCatching { com.paulrj.cumulusia.ui.AvatarMood.cueChunk(part, android.os.SystemClock.uptimeMillis()) }
                    }
                }
                // 🧑‍🚀 Avatar: la voz de Android avisa al empezar cada palabra → la boca se abre y el gesto sigue la frase
                override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                    if (utteranceId != null) runCatching { evenLive?.word(utteranceId, frame, android.os.SystemClock.uptimeMillis()) }   // 🔊 (970)
                    // (si se mide el volumen real, no hace falta) — la boca abre lo que dura la palabra y en la pausa se cierra
                    if (!meterActive) runCatching {
                        val p = androidNowText
                        val gap = if (end in 0..p.length) p.substring(end).takeWhile { !it.isLetterOrDigit() } else ""
                        com.paulrj.cumulusia.ui.AvatarVoice.pulseWord((end - start).coerceAtLeast(1), gap.any { it in ".,;:!?¡¿…\n。，、！？" })
                    }.onFailure { com.paulrj.cumulusia.ui.AvatarVoice.pulse() }
                    runCatching { com.paulrj.cumulusia.ui.AvatarMood.atCharInChunk(start) }
                }
                // 🔊 (970) cada pedacito de la voz, un instante antes de que suene
                override fun onBeginSynthesis(utteranceId: String?, sampleRateInHz: Int, audioFormat: Int, channelCount: Int) {
                    if (utteranceId != null && audioFormat == AudioFormat.ENCODING_PCM_16BIT) runCatching { evenLive?.begin(utteranceId, sampleRateInHz, channelCount) }
                }
                override fun onAudioAvailable(utteranceId: String?, audio: ByteArray?) {
                    if (utteranceId != null && audio != null) runCatching { evenLive?.audio(utteranceId, audio) }
                }
                override fun onDone(utteranceId: String?) = finishAndroid(utteranceId)
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = finishAndroid(utteranceId)
                override fun onError(utteranceId: String?, errorCode: Int) = finishAndroid(utteranceId)
            })
            isAndroidTtsReady = true
            // Lo que se pidió decir mientras la voz se preparaba, se dice ahora (antes se perdía)
            pendingAndroid?.let { (text, done) ->
                pendingAndroid = null
                mainHandler.post { speakWithAndroidTts(text, done) }
            }
        } else {
            // Sin voz de Android: no se deja a nadie esperando a que termine de hablar
            pendingAndroid?.let { (_, done) ->
                pendingAndroid = null
                if (done != null) mainHandler.post { done() }
            }
        }
    }

    // Terminó de hablar (o no pudo): avisa en el hilo principal, solo si nadie la detuvo antes
    private fun finishAndroid(utteranceId: String?) {
        val (session, done) = androidDone.remove(utteranceId ?: return) ?: return
        mainHandler.post { if (session == speakSession.get()) { meterOff(); evenOff() } }   // 👄 (terminó de hablar)
        mainHandler.post { if (session == speakSession.get()) done() }
    }

    /**
     * Método unificado de voz usado por la Burbuja y por el Chat.
     */
    fun speak(rawText: String, onComplete: (() -> Unit)? = null) {
        stop() // Detiene reproducciones anteriores
        // 🎭 el avatar prepara el gesto de cada frase (de las etiquetas que puso la IA, o por las palabras);
        //    las etiquetas como [alegria] se quitan: la voz nunca las lee
        val text = runCatching { com.paulrj.cumulusia.ui.AvatarMood.fromSpeech(rawText) }
            .getOrElse { com.paulrj.cumulusia.ui.AvatarMood.stripTags(rawText) }
        runCatching { reloadVoiceChoice() }   // 🔄 siempre la voz elegida más reciente (ElevenLabs, .onnx o Android)

        when (currentProvider) {
            TtsProvider.ANDROID_DEFAULT -> {
                exactVoice = false   // (887)
                speakWithAndroidTts(text, onComplete)
            }
            TtsProvider.LOCAL_DOWNLOADED -> {
                speakWithLocalVoice(text, onComplete)
            }
            TtsProvider.ELEVEN_LABS -> {
                speakWithElevenLabs(text, onComplete)
            }
        }
    }

    // Alias de conveniencia para invocaciones directas de speakText
    fun speakText(text: String, onComplete: (() -> Unit)? = null) {
        speak(text, onComplete)
    }

    private fun speakWithAndroidTts(text: String, onComplete: (() -> Unit)?) {
        com.paulrj.cumulusia.ui.AvatarVoice.source = 2   // 🧑‍🚀 (cómo se mueve la boca del avatar con esta voz)
        if (!isAndroidTtsReady) {
            // La voz de Android aún se está preparando: habla apenas esté lista
            pendingAndroid = text to onComplete
            return
        }
        applyAndroidVoice()
        val tts = androidTts ?: run { if (onComplete != null) mainHandler.post { onComplete() }; return }
        // Android lee hasta ~4000 letras de una vez: una respuesta larga se divide en partes seguidas
        val parts = splitForAndroid(text)
        val base = "TTS_ID_${System.currentTimeMillis()}"
        val lastId = "${base}_${parts.size - 1}"
        // El aviso «terminé» llega cuando suena la ÚLTIMA parte (no al empezar)
        if (onComplete != null) androidDone[lastId] = speakSession.get() to onComplete
        var failed = false
        // 👄 La voz de Android suena en una «sesión de audio» propia: así se mide su volumen real para la boca
        if (androidSessionId == 0) androidSessionId = runCatching {
            (context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).generateAudioSessionId()
        }.getOrDefault(0)
        val params = android.os.Bundle().apply { if (androidSessionId > 0) putInt(TextToSpeech.Engine.KEY_PARAM_SESSION_ID, androidSessionId) }
        if (meterOn(androidSessionId)) com.paulrj.cumulusia.ui.AvatarVoice.source = 1
        evenOn(androidSessionId)   // 🔊 (970)
        parts.forEachIndexed { i, part ->
            val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            androidPartText["${base}_$i"] = part   // 🎭 (para que el avatar sepa qué parte está sonando)
            if (tts.speak(part, mode, params, "${base}_$i") != TextToSpeech.SUCCESS) failed = true
        }
        // Si no pudo hablar, igual avisa que terminó (así la conversación sigue)
        if (failed) finishAndroid(lastId)
    }

    /** 👄 La parte que está sonando ahora con la voz de Android (para ver si después de cada palabra viene una pausa). */
    @Volatile private var androidNowText = ""

    /** 🎭 Texto de cada parte que se le pasó a la voz de Android (por su id). */
    private val androidPartText = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun splitForAndroid(text: String): List<String> {
        val max = 3500
        if (text.length <= max) return listOf(text)
        val parts = mutableListOf<String>()
        val sb = StringBuilder()
        for (sentence in Regex("[^.!?\\n]*[.!?\\n]+|[^.!?\\n]+").findAll(text).map { it.value }) {
            if (sb.isNotEmpty() && sb.length + sentence.length > max) { parts.add(sb.toString()); sb.clear() }
            var s = sentence
            while (s.length > max) {   // una frase larguísima se corta en un espacio
                val cut = s.lastIndexOf(' ', max).takeIf { it > max / 2 } ?: max
                parts.add(s.substring(0, cut)); s = s.substring(cut)
            }
            sb.append(s)
        }
        if (sb.isNotBlank()) parts.add(sb.toString())
        return parts.ifEmpty { listOf(text) }
    }

    /**
     * 🌐 (26-dic-2026, entrega 858) Idioma de la app como Locale, para que la voz del teléfono hable en ese idioma.
     * Con «zh», «pt» y «in» (indonesio) se usa su región, como en Android.
     */
    private fun appLocaleForTts(): Locale {
        val code = runCatching { com.paulrj.cumulusia.manager.LanguageManager.getSelectedLanguage(context) }.getOrDefault("es")
        return when (code) {
            "zh" -> Locale.SIMPLIFIED_CHINESE
            "pt" -> Locale("pt", "BR")
            "in" -> Locale("id")
            else -> Locale(code)
        }
    }

    /** 🎯 (858) Voces del teléfono ya encontradas, por nombre: se vuelven a usar aunque el motor esté en otro idioma. */
    private val savedVoiceCache = HashMap<String, android.speech.tts.Voice>()

    /** 🎯 (858) Idioma de una voz según su nombre («es-us-x-sfb-network» → es-US). */
    private fun localeOfVoiceName(name: String): Locale? {
        val parts = name.split('-')
        if (parts.size < 2 || parts[0].length !in 2..3) return null
        return Locale(parts[0], parts[1].uppercase(Locale.ROOT))
    }

    /**
     * 🎯 (26-dic-2026, entrega 858) Pone la voz elegida. Antes solo se buscaba en la lista del idioma actual del motor, así que
     * al cambiar el idioma de la app la voz española no se encontraba y seguía hablando en español. Ahora, si no aparece, se busca
     * en el idioma propio de la voz, y el idioma del motor vuelve a ser el de la app. La voz se pone al final.
     */
    private fun applyAndroidVoice() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return
        val tts = androidTts ?: return
        val requestedVoiceName = androidVoiceName ?: return
        var voice = tts.voices?.firstOrNull { it.name == requestedVoiceName }
        if (voice == null) {
            voice = savedVoiceCache[requestedVoiceName] ?: localeOfVoiceName(requestedVoiceName)?.let { voiceLocale ->
                val appLocale = appLocaleForTts()
                tts.language = voiceLocale
                val found = tts.voices?.firstOrNull { it.name == requestedVoiceName }
                tts.language = appLocale
                found
            }
        }
        if (voice != null) {
            savedVoiceCache[requestedVoiceName] = voice
            // 👥 (887) si la app está en otro idioma, habla la voz de ese idioma más parecida a la elegida (que sigue siendo la elegida)
            val speaking = if (exactVoice) voice else runCatching { twinOf(tts, voice) }.getOrDefault(voice)
            if (speaking != null) tts.voice = speaking
        }
    }

    // ========================================================================
    // 👥 (27-dic-2026, entrega 887) TU VOZ EN TODOS LOS IDIOMAS (solo las voces del teléfono; ElevenLabs y .onnx no pasan por aquí)
    //    Cada voz de Android habla UN idioma: una voz en español no sabe leer japonés. Tu voz queda elegida siempre; si la app
    //    está en otro idioma, habla la voz de ese idioma que más se le parece (se mide el tono de cada una) y al volver a tu
    //    idioma habla otra vez la tuya. VOICE_TWIN = false: como antes (la voz elegida tal cual, aunque no sepa leerlo).
    // ========================================================================
    private val VOICE_TWIN = true
    /** «▶ Probar» usa exactamente la voz que tocaste. */
    @Volatile private var exactVoice = false
    private var twinNow: Triple<String, String, android.speech.tts.Voice>? = null

    /** La voz que debe hablar ahora en lugar de [chosen]. null = deja la predeterminada del teléfono para ese idioma. */
    private fun twinOf(tts: TextToSpeech, chosen: android.speech.tts.Voice): android.speech.tts.Voice? {
        val appLocale = appLocaleForTts()
        val lang = VoiceTwin.lang(appLocale)
        if (!VOICE_TWIN || lang.isEmpty() || VoiceTwin.lang(chosen.locale) == lang) return chosen
        twinNow?.let { (name, l, v) -> if (name == chosen.name && l == lang) return v }
        var options = VoiceTwin.options(tts.voices.orEmpty(), lang)
        // (algunos motores solo muestran las voces del idioma que tienen puesto)
        if (options.isEmpty() && tts.setLanguage(appLocale) >= TextToSpeech.LANG_AVAILABLE) {
            options = VoiceTwin.options(tts.voices.orEmpty(), lang)
            if (options.isEmpty()) return null
        }
        if (options.isEmpty()) return chosen
        // (888) la misma voz en ese idioma, si el teléfono la tiene con el mismo nombre
        VoiceTwin.sameSpeaker(chosen.name, options.map { it.name })?.let { n -> options.first { it.name == n } }
            ?.let { twinNow = Triple(chosen.name, lang, it); return it }
        val saved = VoiceTwin.saved(context, chosen.name, lang)
        options.firstOrNull { it.name == saved }?.let { twinNow = Triple(chosen.name, lang, it); return it }
        VoiceTwin.search(context.applicationContext, chosen, options, lang)   // (en segundo plano, una sola vez por voz e idioma)
        return options.first()
    }

    /**
     * 🗣️ Habla con la voz descargada o subida (.onnx) usando el motor sherpa-onnx, dentro del teléfono.
     * La primera frase se arma corta para que empiece casi al tiro; las demás se preparan mientras suena.
     * Si la voz no se puede usar, se dice por qué (lastLocalError y la ventana de Actividad) y lee la voz de Android,
     * para que la conversación no se quede muda. [pathOverride] = probar otra voz (botón ▶ Probar).
     */
    private fun speakWithLocalVoice(text: String, onComplete: (() -> Unit)?, pathOverride: String? = null,
                                    fallbackToAndroid: Boolean = true) {
        com.paulrj.cumulusia.ui.AvatarVoice.source = 1   // 🧑‍🚀 (cómo se mueve la boca del avatar con esta voz)
        // Siempre la voz elegida más reciente (por si se cambió después de crear el motor)
        val path = pathOverride ?: context.getSharedPreferences("TtsPrefs", Context.MODE_PRIVATE)
            .getString("local_voice_path", null)?.takeIf { it.isNotBlank() } ?: currentLocalVoicePath
        val session = speakSession.incrementAndGet()
        lastLocalError = null
        if (path.isNullOrBlank()) {
            lastLocalError = "No hay una voz descargada elegida."
            if (fallbackToAndroid) speakWithAndroidTts(text, onComplete) else onComplete?.let { done -> mainHandler.post { done() } }
            return
        }
        val chunks = splitForSpeech(text)
        Thread {
            val tts = try {
                PiperVoice.engineFor(context, File(path)) { msg -> onLocalStatus?.let { cb -> mainHandler.post { cb(msg) } } }
            } catch (t: Throwable) {
                lastLocalError = (t as? PiperVoice.VoiceProblem)?.message ?: ("No pude usar la voz: " + (t.message ?: t.javaClass.simpleName))
                android.util.Log.w("CumulusTTS", "Voz local: $lastLocalError", t)
                runCatching { com.paulrj.cumulusia.AiActivity.log("🗣️ La voz elegida no pudo hablar; leo con la voz del teléfono", lastLocalError.orEmpty()) }
                mainHandler.post {
                    if (session != speakSession.get()) return@post
                    if (fallbackToAndroid) speakWithAndroidTts(text, onComplete) else onComplete?.invoke()
                }
                return@Thread
            }
            var track: AudioTrack? = null
            var written = 0L
            try {
                for (chunk in chunks) {
                    if (session != speakSession.get()) break
                    // (892) nunca con un motor ya soltado (borraste la voz o elegiste otra mientras hablaba): eso cerraba la app
                    val audio = synchronized(PiperVoice) {
                        if (session != speakSession.get() || !PiperVoice.isCurrent(tts)) null else tts.generate(chunk, 0, 1.0f)
                    } ?: break
                    if (session != speakSession.get()) break
                    val samples = audio.samples
                    if (samples.isEmpty()) continue
                    if (VoiceLevel.wantedNow()) runCatching {   // 🔊 (971) volumen parejo, antes de que suene (ver VoiceLevel)
                        val prefs = context.getSharedPreferences("TtsPrefs", Context.MODE_PRIVATE); val key = "voice_level_${File(path).name}"
                        VoiceLevel.even(samples, audio.sampleRate, 1, prefs.getFloat(key, Float.NaN).toDouble())?.let { prefs.edit().putFloat(key, it.toFloat()).apply() }
                    }
                    if (track == null) {
                        val rate = audio.sampleRate
                        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
                        track = AudioTrack.Builder()
                            .setAudioAttributes(AudioAttributes.Builder()
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .setUsage(com.paulrj.cumulusia.ai.AssistantBar.usage(context)).build())   // 💬 (957)
                            .setAudioFormat(AudioFormat.Builder()
                                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                                .setSampleRate(rate)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                            .setBufferSizeInBytes(maxOf(min, rate * 4 / 2))   // (medio segundo)
                            .setTransferMode(AudioTrack.MODE_STREAM)
                            .build()
                        localTrack = track
                        track.play()
                    }
                    // 🎭 Avatar: esta parte va a sonar después de lo que ya está en el parlante → ahí cambia el gesto
                    try {
                        val head0 = track!!.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                        com.paulrj.cumulusia.ui.AvatarMood.cueChunk(chunk, android.os.SystemClock.uptimeMillis() +
                            ((written - head0).coerceAtLeast(0L) * 1000L / audio.sampleRate.coerceAtLeast(1)))
                    } catch (_: Throwable) {}
                    // Se escribe por partes chicas: así «detener» corta al instante
                    var off = 0
                    val step = 2048
                    while (off < samples.size && session == speakSession.get()) {
                        val n = minOf(step, samples.size - off)
                        // 🧑‍🚀 Avatar: cuánto suena este pedazo (y cuándo va a sonar) para mover la boca
                        try {
                            val head = track!!.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                            val baseAt = android.os.SystemClock.uptimeMillis() + ((written - head).coerceAtLeast(0L) * 1000L / audio.sampleRate.coerceAtLeast(1))
                            var q = 0
                            while (q < n) {
                                val m = minOf(512, n - q)
                                var sum = 0.0
                                for (k in 0 until m) { val v = samples[off + q + k]; sum += v * v }
                                val rms = kotlin.math.sqrt(sum / m).toFloat()
                                com.paulrj.cumulusia.ui.AvatarVoice.pushAt(minOf(1f, rms * 5f), baseAt + q * 1000L / audio.sampleRate.coerceAtLeast(1))
                                q += m
                            }
                        } catch (_: Throwable) {}
                        val w = track!!.write(samples, off, n, AudioTrack.WRITE_BLOCKING)
                        if (w <= 0) break
                        off += w
                        written += w
                    }
                }
                // Espera a que termine de sonar lo último
                val t = track
                if (t != null) {
                    while (session == speakSession.get() && t.playbackHeadPosition.toLong() and 0xFFFFFFFFL < written) Thread.sleep(25)
                }
            } catch (t: Throwable) {
                android.util.Log.w("CumulusTTS", "La voz local se cortó", t)
            } finally {
                track?.let { tr ->
                    runCatching { tr.stop() }
                    runCatching { tr.release() }
                    if (localTrack === tr) localTrack = null
                }
            }
            mainHandler.post { if (session == speakSession.get()) onComplete?.invoke() }
        }.start()
    }

    /** ▶ Probar una voz descargada o subida (.onnx) con una frase corta, sin elegirla. */
    fun testLocalVoice(path: String, text: String, onComplete: (() -> Unit)?) {
        stop()
        speakWithLocalVoice(text, onComplete, pathOverride = path, fallbackToAndroid = false)
    }

    /** ▶ Probar la voz del teléfono con una frase corta. [voiceName] = una voz del teléfono en particular (null = la predeterminada). */
    fun testAndroidVoice(text: String, voiceName: String? = null, onComplete: (() -> Unit)?) {
        stop()
        exactVoice = true   // (887)
        if (voiceName != androidVoiceName) {
            androidVoiceName = voiceName
            // (volver a la predeterminada: se deja la voz por defecto del teléfono)
            if (voiceName == null && isAndroidTtsReady) runCatching { androidTts?.defaultVoice?.let { androidTts?.voice = it } }
        }
        speakWithAndroidTts(text, onComplete)
    }

    /**
     * Divide la respuesta en partes: la primera es corta (primera frase) para que la voz
     * empiece casi al instante; las siguientes son más largas para que suene fluido.
     */
    private fun splitForSpeech(text: String): List<String> {
        val sentences = Regex("[^.!?\\n]*[.!?]+|[^.!?\\n]+").findAll(text.replace("\n", " \n "))
            .map { it.value.trim() }.filter { it.isNotEmpty() }.toList()
        if (sentences.isEmpty()) return listOf(text)
        val chunks = mutableListOf<String>()
        val sb = StringBuilder()
        for (sentence in sentences) {
            val limit = if (chunks.isEmpty()) 120 else 380
            if (sb.isNotEmpty() && sb.length + sentence.length > limit) {
                chunks.add(sb.toString().trim()); sb.clear()
            }
            sb.append(sentence).append(' ')
            if (chunks.isEmpty() && sb.length >= 40) { chunks.add(sb.toString().trim()); sb.clear() }
        }
        if (sb.isNotBlank()) chunks.add(sb.toString().trim())
        return chunks
    }

    // Pide a ElevenLabs el audio de una parte (con el texto de alrededor para que la entonación siga natural)
    // 🎙️ Máxima fidelidad a la voz clonada: SOLO Eleven v4 (el modelo más nuevo de ElevenLabs).
    //    Si algún día deja de funcionar, se cambia aquí por un modelo anterior.
    // 🎚️ (14-dic-2026) Ahora se ELIGE en ☰ → ElevenLabs → «Modelo de voz» (v4 Turbo, v4, v3 o v2). Por defecto v4.
    private val elevenModel: String
        get() = context.getSharedPreferences("TtsPrefs", Context.MODE_PRIVATE)
            .getString(ELEVEN_MODEL_PREF, ELEVEN_DEFAULT_MODEL)?.takeIf { it.isNotBlank() } ?: ELEVEN_DEFAULT_MODEL

    /** 🎚️ Si el modelo elegido falló y se usó v4 en su lugar: por qué (para la ventana de error). null = no pasó. */
    @Volatile var lastElevenModelFallback: String? = null

    private fun fetchElevenLabsChunk(chunk: String, prev: String?, next: String?, index: Int, session: Int): File? {
        val model = elevenModel
        val file = requestElevenLabs(chunk, prev, next, index, session, model)
        if (file != null || model == ELEVEN_DEFAULT_MODEL) return file
        // 🎚️ El modelo elegido no sirvió (por ejemplo, ElevenLabs lo quitó o tu plan no lo tiene): esta parte se pide
        //    con Eleven v4, para que el avatar no se quede mudo. Se anota el motivo.
        val code = Regex("^HTTP (\\d+)").find(lastElevenError.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        if (code == null || code !in listOf(400, 403, 404, 422)) return null
        val why = lastElevenError
        val again = requestElevenLabs(chunk, prev, next, index, session, ELEVEN_DEFAULT_MODEL)
        if (again != null) {
            lastElevenModelFallback = "«$model» no funcionó ($why); se usó $ELEVEN_DEFAULT_MODEL"
            android.util.Log.w("CumulusTTS", "ElevenLabs: " + lastElevenModelFallback)
        }
        return again
    }

    /**
     * 🎚️ Prueba un modelo de ElevenLabs con una frase cortita («Hola.», gasta ~5 créditos).
     * null = funcionó · si no, el motivo exacto (HTTP y mensaje de ElevenLabs). Llamar fuera del hilo principal.
     */
    fun testElevenModel(model: String): String? {
        if (elevenLabsApiKey.isBlank()) return "No hay clave (API key) de ElevenLabs guardada"
        context.getSharedPreferences("TtsPrefs", Context.MODE_PRIVATE).getString("elevenlabs_voice_id", null)
            ?.takeIf { it.isNotBlank() }?.let { elevenLabsVoiceId = it }
        lastElevenError = null
        val f = runCatching { requestElevenLabs("Hola.", null, null, 0, -1, model) }
            .onFailure { lastElevenError = "Sin conexión con ElevenLabs: ${it.message ?: it.javaClass.simpleName}" }
            .getOrNull()
        if (f != null) { runCatching { f.delete() }; return null }
        return lastElevenError ?: "ElevenLabs no devolvió audio"
    }

    private fun requestElevenLabs(chunk: String, prev: String?, next: String?, index: Int, session: Int, model: String): File? {
        val v2 = model == "eleven_multilingual_v2"
        val v3 = model == "eleven_v3"   // 🎚️ (14-dic-2026) v3 solo acepta estabilidad 0.0, 0.5 o 1.0
        val url = "https://api.elevenlabs.io/v1/text-to-speech/$elevenLabsVoiceId/stream" +
            (if (v2) "?optimize_streaming_latency=3" else "")
        val jsonBody = JSONObject().apply {
            put("text", chunk)
            put("model_id", model)
            if (v2) {
                if (!prev.isNullOrBlank()) put("previous_text", prev.takeLast(300))
                if (!next.isNullOrBlank()) put("next_text", next.take(300))
            }
            put("voice_settings", JSONObject().apply {
                put("stability", if (v3) 0.5 else 0.4)          // más natural, como habla la persona
                put("similarity_boost", 0.95)  // lo más parecido posible a la voz original
                if (v2) put("use_speaker_boost", true)
            })
        }
        val request = Request.Builder()
            .url(url)
            .addHeader("xi-api-key", elevenLabsApiKey)
            .addHeader("Content-Type", "application/json")
            .post(jsonBody.toString().toRequestBody("application/json".toMediaType()))
            .build()
        httpClient.newCall(request).execute().use { response ->
            val body = response.body
            if (!response.isSuccessful || body == null) {
                val raw = runCatching { body?.string() }.getOrNull().orEmpty()
                val detail = runCatching {
                    val d = JSONObject(raw).opt("detail")
                    when (d) {
                        is JSONObject -> d.optString("message").ifBlank { d.optString("status") }
                        is String -> d
                        else -> raw
                    }
                }.getOrDefault(raw)
                lastElevenError = "HTTP ${response.code}: " + detail.take(220)
                return null
            }
            val file = File(context.cacheDir, "tts_el_${session}_$index.mp3")
            FileOutputStream(file).use { out -> body.byteStream().copyTo(out) }
            return if (file.length() > 0) file else null
        }
    }

    private suspend fun playAndWait(file: File, session: Int) = suspendCancellableCoroutine<Unit> { cont ->
        if (session != speakSession.get()) { cont.resume(Unit); return@suspendCancellableCoroutine }
        playAudioFile(file) { if (cont.isActive) cont.resume(Unit) }
    }

    /** 🔁 Esperas entre reintentos de una parte de ElevenLabs que no llegó (en total unos 30 s). */
    private val ELEVEN_RETRY_WAITS = longArrayOf(1000, 2000, 3000, 4000, 5000, 5000, 5000, 5000)

    // ========================================================================
    // 🔊 (2-ene-2027, entrega 971) VOLUMEN PAREJO DE ELEVENLABS (ver VoiceLevel): cada parte que entrega ElevenLabs se abre, se emparejan sus frases y suena en el mismo
    //    reproductor de siempre. La voz es la misma. Si algo falla o se demora, suena el audio original.
    // ========================================================================
    private fun evenVolume(file: File): File {
        if (!VoiceLevel.wantedNow()) return file
        val out = File(file.path.removeSuffix(".mp3") + "_parejo.wav")
        return try {
            val t0 = android.os.SystemClock.elapsedRealtime()
            val pcm = openVoice(file) ?: return file
            val prefs = context.getSharedPreferences("TtsPrefs", Context.MODE_PRIVATE)
            val key = "voice_level_$elevenLabsVoiceId"   // (el volumen de siempre de esta voz)
            val usual = VoiceLevel.even(pcm.data, pcm.rate, pcm.chans, prefs.getFloat(key, Float.NaN).toDouble()) ?: return file
            VoiceLevel.writeWav(pcm, out)
            prefs.edit().putFloat(key, usual.toFloat()).apply()
            runCatching { file.delete() }
            android.util.Log.d("CumulusTTS", "🔊 ${pcm.data.size / pcm.chans / pcm.rate} s parejos en ${android.os.SystemClock.elapsedRealtime() - t0} ms")
            out
        } catch (e: Throwable) {
            android.util.Log.w("CumulusTTS", "Volumen parejo: suena el original", e)
            runCatching { out.delete() }
            file
        }
    }

    /** Abre el audio (mp3) para poder medirlo. null = no se pudo, o se demoraba mucho. */
    private fun openVoice(file: File): VoiceLevel.Pcm? {
        val limit = android.os.SystemClock.elapsedRealtime() + 4_000L
        val ex = android.media.MediaExtractor()
        var dec: android.media.MediaCodec? = null
        try {
            ex.setDataSource(file.absolutePath)
            val ti = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: return null
            ex.selectTrack(ti)
            val fmt = ex.getTrackFormat(ti)
            var rate = fmt.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
            var chans = fmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
            val d = android.media.MediaCodec.createDecoderByType(fmt.getString(android.media.MediaFormat.KEY_MIME)!!)
            dec = d
            d.configure(fmt, null, null, 0); d.start()
            val info = android.media.MediaCodec.BufferInfo()
            var pcm = FloatArray(rate * chans * 30); var n = 0
            var sent = false
            while (true) {
                if (android.os.SystemClock.elapsedRealtime() > limit) return null
                while (!sent) {
                    val ii = d.dequeueInputBuffer(0L)
                    if (ii < 0) break
                    val size = ex.readSampleData(d.getInputBuffer(ii)!!, 0)
                    if (size < 0) { d.queueInputBuffer(ii, 0, 0, 0L, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM); sent = true }
                    else { d.queueInputBuffer(ii, 0, size, ex.sampleTime, 0); ex.advance() }
                }
                val oi = d.dequeueOutputBuffer(info, 10_000L)
                if (oi == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = d.outputFormat
                    rate = of.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE); chans = of.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                    val kind = runCatching { of.getInteger(android.media.MediaFormat.KEY_PCM_ENCODING) }.getOrDefault(AudioFormat.ENCODING_PCM_16BIT)
                    if (kind != AudioFormat.ENCODING_PCM_16BIT) return null
                } else if (oi >= 0) {
                    if (info.size > 0) {
                        val ob = d.getOutputBuffer(oi)!!
                        ob.position(info.offset); ob.limit(info.offset + info.size)
                        val sb = ob.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer()
                        val k = sb.remaining()
                        if (n + k > pcm.size) pcm = pcm.copyOf(maxOf(pcm.size * 2, n + k))
                        for (q in 0 until k) pcm[n + q] = sb.get(q) / 32768f
                        n += k
                    }
                    d.releaseOutputBuffer(oi, false)
                    if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            return if (n > 0) VoiceLevel.Pcm(pcm.copyOf(n), rate, chans) else null
        } finally {
            runCatching { dec?.stop() }; runCatching { dec?.release() }; runCatching { ex.release() }
        }
    }

    private fun speakWithElevenLabs(text: String, onComplete: (() -> Unit)?) {
        // 🧑‍🚀 (boca con el volumen real: cerrada mientras llega el audio, se abre cuando suena)
        com.paulrj.cumulusia.ui.AvatarVoice.source = 1
        if (elevenLabsApiKey.isEmpty()) {
            speakWithAndroidTts(text, onComplete) // Fallback si no hay API Key
            return
        }
        val session = speakSession.incrementAndGet()
        lastElevenError = null
        // Siempre la voz elegida más reciente (por si se cambió después de crear el motor)
        context.getSharedPreferences("TtsPrefs", Context.MODE_PRIVATE).getString("elevenlabs_voice_id", null)
            ?.takeIf { it.isNotBlank() }?.let { elevenLabsVoiceId = it }
        val chunks = splitForSpeech(text)
        val audios = List(chunks.size) { CompletableDeferred<File?>() }

        // 1) Descarga las partes en orden: la primera llega rápido y las demás se preparan mientras habla
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {   // 🧹 (971) lo que quedó sin sonar de lecturas viejas (cuando la interrumpes) se borra del teléfono
                val old = System.currentTimeMillis() - 30 * 60_000L
                context.cacheDir.listFiles { f -> f.name.startsWith("tts_el_") && f.lastModified() < old }?.forEach { it.delete() }
            }
            for (i in chunks.indices) {
                if (session != speakSession.get()) { audios.drop(i).forEach { it.complete(null) }; return@launch }
                // 🔁 Si una parte no llega (por ejemplo al minimizar la app, el teléfono corta internet un rato a las
                //    apps de atrás), se vuelve a pedir unas veces (hasta ~30 s) en vez de pasarse a la voz de Android.
                //    Mientras tanto la voz espera callada y después sigue con ElevenLabs.
                var file: File? = null
                var attempt = 0
                while (session == speakSession.get()) {
                    lastElevenError = null
                    file = runCatching {
                        fetchElevenLabsChunk(chunks[i], chunks.getOrNull(i - 1), chunks.getOrNull(i + 1), i, session)
                    }.onFailure { it.printStackTrace() }.getOrNull()
                    if (file != null) break
                    // (sin créditos, clave mala, voz que no existe… no se arregla esperando: ahí sí pasa a Android)
                    val code = Regex("^HTTP (\\d+)").find(lastElevenError.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                    val permanent = code != null && code in 400..499 && code != 408 && code != 429
                    if (permanent || attempt >= ELEVEN_RETRY_WAITS.size) break
                    android.util.Log.w("CumulusTTS", "ElevenLabs: parte ${i + 1} no llegó (${lastElevenError ?: "sin conexión"}); reintento ${attempt + 1}")
                    delay(ELEVEN_RETRY_WAITS[attempt++])
                }
                if (file != null && session == speakSession.get()) file = evenVolume(file)   // 🔊 (971)
                audios[i].complete(file)
            }
        }

        // 2) Reproduce cada parte apenas está lista, una detrás de otra
        CoroutineScope(Dispatchers.Main).launch {
            for (i in chunks.indices) {
                val file = audios[i].await()
                if (session != speakSession.get()) return@launch
                if (file == null) {
                    // Avisa por qué ElevenLabs no habló (voz no lista, sin créditos, clave, etc.)
                    lastElevenError?.let { why ->
                        android.util.Log.w("CumulusTTS", "ElevenLabs no habló: $why")   // 🔕 sin aviso emergente
                    }
                    // Si ElevenLabs falla, el resto lo lee la voz de Android
                    speakWithAndroidTts(chunks.drop(i).joinToString(" "), onComplete)
                    return@launch
                }
                runCatching { com.paulrj.cumulusia.ui.AvatarMood.cueChunk(chunks[i], android.os.SystemClock.uptimeMillis()) }   // 🎭
                playAndWait(file, session)
                withContext(Dispatchers.IO) { runCatching { file.delete() } }
                if (session != speakSession.get()) return@launch
            }
            onComplete?.invoke()
        }
    }

    private fun playAudioFile(file: File, onComplete: (() -> Unit)?) {
        playbackWaiter = onComplete
        try {
            mediaPlayer?.release()
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(com.paulrj.cumulusia.ai.AssistantBar.usage(context))   // 💬 (957) solo qué barra de volumen la mueve
                        .build()
                )
                setDataSource(file.absolutePath)
                prepare()
                // 👄 ElevenLabs: se mide el volumen real de lo que suena para la boca del avatar
                com.paulrj.cumulusia.ui.AvatarVoice.source = if (meterOn(audioSessionId)) 1 else 0   // (si no deja medir: sílabas)
                setOnCompletionListener {
                    if (playbackWaiter === onComplete) playbackWaiter = null
                    onComplete?.invoke()
                }
                setOnErrorListener { _, _, _ ->
                    if (playbackWaiter === onComplete) playbackWaiter = null
                    onComplete?.invoke()
                    true
                }
                start()
            }
        } catch (e: Exception) {
            e.printStackTrace()
            if (playbackWaiter === onComplete) playbackWaiter = null
            onComplete?.invoke()
        }
    }

    fun stop() {
        speakSession.incrementAndGet() // cancela las partes pendientes de ElevenLabs
        pendingAndroid = null
        androidDone.clear()            // lo que se detiene no avisa «terminé» (igual que ElevenLabs)
        try {
            // Se detiene SIEMPRE (antes solo si ya estaba sonando: lo que estaba por empezar se escapaba
            // y la IA seguía hablando aunque la interrumpieras)
            androidTts?.stop()
            mediaPlayer?.let { mp ->
                runCatching { if (mp.isPlaying) mp.stop() }
                mp.release()
            }
            mediaPlayer = null
            meterOff()   // 👄
            evenOff()   // 🔊 (970)
            // 🗣️ La voz descargada se calla al instante (lo que quedaba por sonar se descarta)
            localTrack?.let { tr -> runCatching { tr.pause() }; runCatching { tr.flush() } }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        // La parte de ElevenLabs que esperaba terminar de sonar se libera (y su archivo se borra)
        playbackWaiter?.let { waiter -> playbackWaiter = null; waiter() }
    }

    fun setProvider(provider: TtsProvider, voicePath: String? = null) {
        this.currentProvider = provider
        if (voicePath != null) {
            this.currentLocalVoicePath = voicePath
        }

        context.getSharedPreferences("TtsPrefs", Context.MODE_PRIVATE).edit().apply {
            putString("selected_provider", provider.name)
            putString("local_voice_path", voicePath)
            apply()
        }
    }

    fun release() {
        speakSession.incrementAndGet() // las partes de ElevenLabs que faltaban ya no suenan
        pendingAndroid = null
        androidDone.clear()
        try {
            androidTts?.stop()
            androidTts?.shutdown()
            evenOff()   // 🔊 (970)
            androidTts = null
            mediaPlayer?.release()
            mediaPlayer = null
            localTrack?.let { tr -> runCatching { tr.pause() }; runCatching { tr.flush() } }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        playbackWaiter?.let { waiter -> playbackWaiter = null; waiter() }
    }
}

/**
 * 🔐 (891) La clave de ElevenLabs vive en su propio archivo (CumulusElevenKey), que NO va a la copia de seguridad de Google.
 * Antes estaba junto a los ajustes, que sí se copian. La primera vez se pasa sola desde donde estaba: no hay que escribirla de nuevo.
 */
object ElevenKey {
    @Volatile private var moved = false

    /** Donde se lee y se guarda la clave («eleven_api_key»: la que escribiste; «elevenlabs_api_key»: con la que habla). */
    fun prefs(context: Context): android.content.SharedPreferences {
        val own = context.getSharedPreferences("CumulusElevenKey", Context.MODE_PRIVATE)
        if (!moved) synchronized(this) {
            if (!moved) moved = move(context, "CumulusAppPermissions", "eleven_api_key", own) and move(context, "TtsPrefs", "elevenlabs_api_key", own)
        }
        return own
    }

    /** Pasa una clave al archivo nuevo. Solo se borra de donde estaba cuando ya quedó guardada en el nuevo. */
    private fun move(context: Context, file: String, key: String, own: android.content.SharedPreferences): Boolean {
        val old = context.getSharedPreferences(file, Context.MODE_PRIVATE)
        if (!old.contains(key)) return true
        val value = old.getString(key, "").orEmpty()
        if (value.isNotBlank() && own.getString(key, "").isNullOrBlank() && !own.edit().putString(key, value).commit()) return false
        old.edit().remove(key).apply()
        return true
    }
}

// ============================================================================
// 👥 (27-dic-2026, entrega 887) BUSCA LA VOZ MÁS PARECIDA EN OTRO IDIOMA
//    Graba en un archivo (sin sonar) una frase con tu voz y con cada voz del otro idioma, mide el tono de cada una y se queda
//    con la más cercana. Todo dentro del teléfono; el resultado se guarda y no se vuelve a calcular.
// ============================================================================
object VoiceTwin {
    /** Idioma con 3 letras: «es» y «spa» son lo mismo (cada motor lo escribe a su manera), y «cmn» es chino. */
    fun lang(l: Locale): String = runCatching { l.isO3Language }.getOrDefault(l.language).lowercase(Locale.ROOT)
        .let { if (it == "cmn" || it == "chi") "zho" else it }
    private fun country(l: Locale): String = runCatching { l.isO3Country }.getOrDefault(l.country).uppercase(Locale.ROOT)

    private val mainCountry = mapOf("spa" to "USA", "eng" to "USA", "por" to "BRA", "zho" to "CHN", "fra" to "FRA", "deu" to "DEU")
    private val phrases = mapOf(
        "spa" to "Hola, hoy es un buen día para conversar un rato contigo.", "eng" to "Hello, today is a good day to talk with you for a while.",
        "por" to "Olá, hoje é um bom dia para conversar um pouco com você.", "rus" to "Привет, сегодня хороший день, чтобы немного поговорить.",
        "zho" to "你好，今天是和你聊天的好日子。", "kor" to "안녕하세요, 오늘은 이야기하기 좋은 날이에요.",
        "jpn" to "こんにちは、今日はゆっくりお話しするのにいい日ですね。", "deu" to "Hallo, heute ist ein guter Tag, um sich zu unterhalten.",
        "fra" to "Bonjour, aujourd'hui est une bonne journée pour parler un peu.", "ita" to "Ciao, oggi è una bella giornata per parlare un po'.",
        "ind" to "Halo, hari ini hari yang baik untuk mengobrol sebentar.", "vie" to "Xin chào, hôm nay là một ngày đẹp để trò chuyện.",
        "tha" to "สวัสดี วันนี้เป็นวันที่ดีสำหรับการพูดคุยกัน", "ara" to "مرحبا، اليوم يوم جميل للحديث معك قليلا.")

    private fun usable(v: android.speech.tts.Voice) = TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in v.features.orEmpty()

    /** Voces instaladas de ese idioma: del país principal si hay, y las que no necesitan internet si hay. */
    fun options(all: Collection<android.speech.tts.Voice>, lang: String): List<android.speech.tts.Voice> {
        val same = all.filter { lang(it.locale) == lang && usable(it) }
        val near = same.filter { country(it.locale) == mainCountry[lang] }.ifEmpty { same }
        return near.filter { !it.isNetworkConnectionRequired }.ifEmpty { near }.sortedBy { it.name }.take(14)
    }

    // ---- 🎯 (888) La voz elegida en cada idioma ----
    const val PHONE_DEFAULT = "__system_default__"
    private fun langKey(lang: String) = "voz_de|$lang"

    /** La voz del teléfono que toca con la app en [lang]: la que elegiste en ese idioma; si no, la última que elegiste. null = la predeterminada. */
    fun chosen(prefs: android.content.SharedPreferences, lang: String): String? =
        (prefs.getString(langKey(lang), null) ?: prefs.getString("android_voice_name", null))?.takeIf { it.isNotBlank() && it != PHONE_DEFAULT }

    /** Elegiste [id] con la app en [lang]. Lo que ya tenías elegido en otro idioma se conserva para cuando vuelvas a él. */
    fun remember(prefs: android.content.SharedPreferences, lang: String, id: String) {
        val before = prefs.getString("android_voice_name", null)
        val edit = prefs.edit()
        val oldLang = before?.let { langOfName(it) }
        if (oldLang != null && oldLang != lang && prefs.getString(langKey(oldLang), null) == null) edit.putString(langKey(oldLang), before)
        edit.putString(langKey(lang), id)
        if (id == PHONE_DEFAULT) edit.remove("android_voice_name") else edit.putString("android_voice_name", id)
        edit.apply()
    }

    /** Idioma de una voz por su nombre («es-us-x-sfb-local» → spa). null = el nombre no lo dice. */
    fun langOfName(name: String): String? = Regex("^([A-Za-z]{2,3})[-_]").find(name)?.groupValues?.get(1)
        ?.let { lang(Locale(it.lowercase(Locale.ROOT))) }?.takeIf { it.length == 3 }

    /**
     * La misma voz con otro idioma, cuando el motor le pone el mismo nombre en todos («es-US-SMTf00» y «ja-JP-SMTf00»).
     * Los nombres de Google («x-sfb») no se repiten entre idiomas: ahí se busca la más parecida por su tono.
     */
    fun sameSpeaker(chosen: String, options: List<String>): String? {
        fun who(n: String) = Regex("^[A-Za-z]{2,3}[-_](?:[A-Za-z]{2,3}[-_])?(.+)$").find(n)?.groupValues?.get(1)?.lowercase(Locale.ROOT)
        val mine = who(chosen) ?: return null
        if (mine.startsWith("x-") || mine == "language" || mine == "default") return null
        return options.firstOrNull { who(it) == mine }
    }

    private fun key(chosen: String, lang: String) = "voz_parecida|$chosen|$lang"
    fun saved(context: Context, chosen: String, lang: String): String? =
        context.getSharedPreferences("TtsPrefs", Context.MODE_PRIVATE).getString(key(chosen, lang), null)

    private val lastTry = ConcurrentHashMap<String, Long>()

    fun search(app: Context, chosen: android.speech.tts.Voice, options: List<android.speech.tts.Voice>, lang: String) {
        val k = key(chosen.name, lang)
        val now = System.currentTimeMillis()
        if (now - (lastTry[k] ?: 0L) < 120_000L) return   // (ya se está buscando, o recién falló)
        lastTry[k] = now
        Thread({
            runCatching {
                val best = if (options.size == 1) options[0] else closest(app, chosen, options, lang)
                if (best != null) app.getSharedPreferences("TtsPrefs", Context.MODE_PRIVATE).edit().putString(k, best.name).apply()
            }.onFailure { android.util.Log.w("CumulusTTS", "No pude buscar la voz parecida (${it.message})") }
        }, "cumulus-voz-parecida").start()
    }

    private fun closest(app: Context, chosen: android.speech.tts.Voice, options: List<android.speech.tts.Voice>, lang: String): android.speech.tts.Voice? {
        val ready = java.util.concurrent.CountDownLatch(1)
        var status = TextToSpeech.ERROR
        val engine = TextToSpeech(app) { st -> status = st; ready.countDown() }
        val dir = File(app.cacheDir, "voz_parecida").apply { mkdirs() }
        try {
            if (!ready.await(12, java.util.concurrent.TimeUnit.SECONDS) || status != TextToSpeech.SUCCESS) return null
            val waiting = ConcurrentHashMap<String, java.util.concurrent.CountDownLatch>()
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                private fun end(id: String?) { waiting[id ?: return]?.countDown() }
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) = end(utteranceId)
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) = end(utteranceId)
                override fun onError(utteranceId: String?, errorCode: Int) = end(utteranceId)
            })
            val mark = System.nanoTime()   // (889) dos búsquedas a la vez no usan el mismo archivo
            var n = 0
            fun tone(v: android.speech.tts.Voice): Float? {
                val phrase = phrases[lang(v.locale)] ?: return null
                val id = "tono_${mark}_${n++}"
                val f = File(dir, "$id.wav")
                val latch = java.util.concurrent.CountDownLatch(1)
                waiting[id] = latch
                return try {
                    engine.voice = v
                    if (engine.synthesizeToFile(phrase, android.os.Bundle(), f, id) != TextToSpeech.SUCCESS) return null
                    if (!latch.await(10, java.util.concurrent.TimeUnit.SECONDS)) return null
                    pitchOf(f)
                } finally { waiting.remove(id); f.delete() }
            }
            val mine = tone(chosen) ?: return null
            val until = System.currentTimeMillis() + 60_000L
            return options.takeWhile { System.currentTimeMillis() < until }.mapNotNull { v -> runCatching { tone(v) }.getOrNull()?.let { v to it } }
                .minByOrNull { (_, t) -> kotlin.math.abs(kotlin.math.ln(t / mine)) }?.first
        } finally {
            runCatching { engine.stop() }; runCatching { engine.shutdown() }
        }
    }

    /** Tono de la voz de un .wav, en Hz (la mitad de sus partes con voz está por encima y la mitad por debajo). null = no se pudo. */
    fun pitchOf(wav: File): Float? {
        val b = wav.readBytes()
        if (b.size < 2000 || String(b, 0, 4, Charsets.ISO_8859_1) != "RIFF") return null
        fun i16(p: Int) = (b[p].toInt() and 0xFF) or (b[p + 1].toInt() shl 8)
        fun i32(p: Int) = (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8) or ((b[p + 2].toInt() and 0xFF) shl 16) or (b[p + 3].toInt() shl 24)
        var pos = 12; var rate = 0; var ch = 1; var bits = 0; var from = -1; var to = b.size
        while (pos + 8 <= b.size) {
            val tag = String(b, pos, 4, Charsets.ISO_8859_1); val len = i32(pos + 4)
            if (tag == "fmt " && pos + 24 <= b.size) { ch = i16(pos + 10).coerceAtLeast(1); rate = i32(pos + 12); bits = i16(pos + 22) }
            // (algunos motores dejan el largo sin poner: se lee hasta el final)
            if (tag == "data") { from = pos + 8; if (len > 0 && from + len.toLong() <= b.size) to = from + len; break }
            if (len < 0) return null
            pos += 8 + len + (len and 1)
        }
        if (from < 0 || bits != 16 || rate !in 8000..96000) return null
        val step = (rate / 8000).coerceAtLeast(1)          // (con unas 8000 muestras por segundo basta para el tono)
        val sr = rate / step
        val frame = 2 * ch
        val x = FloatArray((to - from) / (frame * step)) { i ->
            var sum = 0f
            for (j in 0 until step) sum += i16(from + (i * step + j) * frame).toShort()
            sum / step
        }
        val win = sr / 20; val hop = sr / 50; val lo = sr / 400; val hi = sr / 65
        if (x.size < win + hi) return null
        var top = 0.0
        for (v in x) top = maxOf(top, kotlin.math.abs(v).toDouble())
        val tones = mutableListOf<Float>()
        var at = 0
        while (at + win + hi < x.size) {
            var e0 = 0.0
            for (i in 0 until win) e0 += x[at + i] * x[at + i]
            if (kotlin.math.sqrt(e0 / win) > top * 0.06) {
                val r = DoubleArray(hi + 1)
                for (lag in lo..hi) {
                    var s = 0.0; var e1 = 0.0
                    for (i in 0 until win) { val y = x[at + i + lag]; s += x[at + i] * y; e1 += y * y }
                    r[lag] = if (e1 > 0) s / kotlin.math.sqrt(e0 * e1) else 0.0
                }
                val best = r.max()
                // (el primer máximo casi tan alto como el mejor: así no se confunde con el doble del período)
                if (best > 0.6) for (lag in lo + 1 until hi) if (r[lag] >= best * 0.92 && r[lag] >= r[lag - 1] && r[lag] >= r[lag + 1]) {
                    tones += sr.toFloat() / lag; break
                }
            }
            at += hop
        }
        return if (tones.size < 8) null else tones.sorted()[tones.size / 2]
    }
}
