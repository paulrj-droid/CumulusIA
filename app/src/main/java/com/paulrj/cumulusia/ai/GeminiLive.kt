package com.paulrj.cumulusia.ai

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import com.paulrj.cumulusia.ui.AvatarVoice
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * 🎙️☁️ (18-dic-2026) VOZ EN VIVO con Gemini Live 1 (modelo «gemini-live-1» de Google, salió el 16-dic-2026).
 *
 * Es una conversación por voz APARTE de la «Conversación por voz» de siempre (esa no se toca):
 *  • Tu voz va DIRECTO a Gemini (sin el reconocimiento de voz del teléfono) y Gemini contesta con SU voz (sin ElevenLabs
 *    ni la voz del teléfono). Por eso responde más rápido y más natural, y lo puedes INTERRUMPIR hablando encima.
 *  • Usa la MISMA clave de Gemini que pusiste en ☰ → IA EN LA NUBE. Gemini tiene un nivel gratis (pocas sesiones al día);
 *    con plan de pago cobra por minuto de audio (≈ US$0,005 lo que dices y ≈ US$0,018 lo que contesta).
 *  • El avatar mueve la boca con el volumen REAL de la voz de Gemini.
 *  • Lo que dicen los dos se escribe en el chat al terminar cada respuesta.
 *  • No usa las búsquedas de Cumulus (noticias, YouTube, el clima…): responde con lo que sabe Gemini.
 *  • 🔎 (18-dic-2026, entrega 753, LIVE_GOOGLE_SEARCH) con la BÚSQUEDA DE GOOGLE prendida: para lo actual (noticias,
 *    clima, partidos, precios) Gemini busca en Google mientras conversa, como en la app de Gemini.
 *  • 👁️ (18-dic-2026, entrega 751) con «Avatar visión» prendida, Gemini también VE: le llega una foto por segundo de la
 *    cámara delantera (la misma de Avatar visión). Sin Avatar visión, solo escucha.
 * Conexión: WebSocket «BidiGenerateContent» de la API de Gemini (audio 16 kHz de ida, 24 kHz de vuelta).
 * 🩺 Diagnóstico (modo desarrollador): escribe en el chat «diagnóstico de la voz en vivo».
 */
object GeminiLive {
    const val MODEL = "gemini-live-1"
    private const val WS_URL =
        "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key="
    private const val IN_RATE = 16000
    private const val OUT_RATE = 24000

    /** 🔊 LIVE_SPEAKER: la voz sale por el PARLANTE (no por el auricular de llamadas), salvo que tengas audífonos puestos. */
    const val LIVE_SPEAKER = true
    /** 🔊 (1-ene-2027, entrega 956) LIVE_MEDIA_VOLUME: su voz obedece al volumen del teléfono (la barra de multimedia), como la nube antigua y la IA local.
     *  Ver [LiveVolume]. false: como antes (sale por el volumen de llamadas y los botones no la mueven). */
    const val LIVE_MEDIA_VOLUME = true
    /** 🔇 LIVE_ECHO_GUARD: mientras Gemini habla, el micrófono solo le manda tu voz si hablas FUERTE (para interrumpirla);
     *  así no se escucha a sí misma por el parlante y no se corta sola. false: le manda todo lo que oye el micrófono. */
    const val LIVE_ECHO_GUARD = true
    private const val ECHO_GUARD_RMS = 2200.0
    private const val SING_GUARD_RMS = 5000.0   // 🎤 (934)

    // ------------------------------------------------------------------ ⏱️ (29-dic-2026, entrega 915) RESPONDE APENAS TERMINAS DE HABLAR
    /** LIVE_USER_FIRST: desde que empiezas a hablar hasta que ella contesta, Cumulus no le pide nada aparte (hablar por su cuenta,
     *  reaccionar a un gesto…): un pedido en ese momento le hace botar la respuesta que estaba preparando y empezar de nuevo.
     *  Tu voz se nota por el micrófono, sin esperar el texto de Google, que a veces llega tarde. false = como la 914. */
    const val LIVE_USER_FIRST = true
    /** LIVE_FAST_TURN: Google espera [TURN_SILENCE_MS] de silencio para dar por terminado lo que dijiste (lo normal son unos 800 ms).
     *  Si no acepta ese ajuste, se conecta sola sin él. false = lo que trae Google. */
    const val LIVE_FAST_TURN = true
    private const val TURN_SILENCE_MS = 500
    @Volatile private var fastRejected = false
    @Volatile private var voiceAt = 0L   // la última vez que se oyó tu voz (y ella todavía no contesta)
    @Volatile private var heardAt = 0L   // Google ya entendió algo tuyo, o Cumulus está buscando lo que pidió: viene su respuesta

    /** 👂 (entrega 916) LIVE_SOFT_VOICE: también nota si hablas bajito o lejos del teléfono: compara tu voz con el ruido de la pieza,
     *  en vez de pedir un volumen fijo (900). Nunca pide más que antes. Solo sirve para saber que estás hablando: a Gemini le llega
     *  el mismo sonido de siempre. false = como la 915. */
    const val LIVE_SOFT_VOICE = true

    /** Te está por contestar. */
    fun replyComing(): Boolean = LIVE_USER_FIRST && active && heardAt > 0L && SystemClock.uptimeMillis() - heardAt < 12_000L
    /** Estás hablando, o recién terminaste (si en 3 s no era nada —un ruido—, se olvida). */
    fun userVoice(): Boolean = LIVE_USER_FIRST && active && voiceAt > 0L && SystemClock.uptimeMillis() - voiceAt < 3_000L

    enum class State { CONNECTING, LISTENING, SPEAKING, ENDED, ERROR }

    /** 👁️ De dónde sale la foto de la cámara (JPEG) que se le manda a Gemini cada segundo. null o que devuelva null =
     *  no se manda nada (Avatar visión apagada). Lo pone MainActivity. */
    @Volatile var frameSource: (() -> ByteArray?)? = null

    /** 🗣️ (18-dic-2026, entrega 752) las 30 voces de Gemini (las mismas de la API de Google). [female] = voz de mujer;
     *  [style] = cómo suena (en español; se traduce al mostrarla). */
    data class Voice(val name: String, val female: Boolean, val style: String)
    val VOICES = listOf(
        Voice("Zephyr", true, "brillante"), Voice("Puck", false, "alegre"), Voice("Charon", false, "informativa"),
        Voice("Kore", true, "firme"), Voice("Fenrir", false, "entusiasta"), Voice("Leda", true, "juvenil"),
        Voice("Orus", false, "firme"), Voice("Aoede", true, "ligera"), Voice("Callirrhoe", true, "tranquila"),
        Voice("Autonoe", true, "brillante"), Voice("Enceladus", false, "susurrante"), Voice("Iapetus", false, "clara"),
        Voice("Umbriel", false, "tranquila"), Voice("Algieba", false, "suave"), Voice("Despina", true, "suave"),
        Voice("Erinome", true, "clara"), Voice("Algenib", false, "ronca"), Voice("Rasalgethi", false, "informativa"),
        Voice("Laomedeia", true, "alegre"), Voice("Achernar", true, "delicada"), Voice("Alnilam", false, "firme"),
        Voice("Schedar", false, "pareja"), Voice("Gacrux", true, "madura"), Voice("Pulcherrima", true, "directa"),
        Voice("Achird", false, "amigable"), Voice("Zubenelgenubi", false, "casual"), Voice("Vindemiatrix", true, "gentil"),
        Voice("Sadachbia", false, "animada"), Voice("Sadaltager", false, "sabia"), Voice("Sulafat", true, "cálida")
    )
    /** La voz elegida (null = la que trae Gemini por defecto). La pone MainActivity antes de empezar. */
    @Volatile var voiceName: String? = null
    /** 🔎 LIVE_GOOGLE_SEARCH: Gemini puede buscar en Google mientras conversa (noticias, clima, lo de hoy).
     *  En el plan de pago, Google cobra aparte cada búsqueda pasada su cantidad gratis. false: solo de memoria (como la 752). */
    const val LIVE_GOOGLE_SEARCH = true
    @Volatile private var searches = 0

    /** 🧩 (entrega 754) CAMINO 2: las funciones de Cumulus que Gemini puede pedir (YouTube, gestos del avatar…).
     *  Las pone MainActivity: [functionDeclarations] = qué funciones hay; [onToolCall] = las hace y contesta. */
    @Volatile var functionDeclarations: org.json.JSONArray? = null
    @Volatile var onToolCall: ((name: String, args: JSONObject, reply: (JSONObject) -> Unit) -> Unit)? = null
    @Volatile private var toolCalls = 0

    /** ⏳ (entrega 757) LIVE_LONG_SESSION: conversaciones LARGAS. Google corta cada sesión de voz en vivo pasado un tiempo
     *  (menos con la cámara). Con esto: (1) comprime lo más viejo de la conversación para que quepa más, y (2) antes del
     *  corte —o si se cae la conexión— se RECONECTA SOLA sin perder el hilo (Google entrega una «llave» para seguir).
     *  El micrófono y la voz siguen abiertos mientras tanto. false: como la 756 (al cortar, «La voz en vivo se cortó»). */
    const val LIVE_LONG_SESSION = true
    private const val MAX_RECONNECTS = 4
    @Volatile private var resumeHandle: String? = null
    @Volatile private var reconnects = 0
    @Volatile private var reconnectsTotal = 0
    @Volatile private var sockGen = 0
    @Volatile private var audioStarted = false
    private var curKey = ""
    private var curSystem = ""

    private fun speechConfig(v: String) = JSONObject().put("voiceConfig",
        JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", v)))
    private const val FRAME_MS = 1000L
    @Volatile private var framesSent = 0
    private var camThread: Thread? = null

    interface Listener {
        fun onState(state: State, detail: String?)
        /** Al terminar cada respuesta: lo que dijiste tú y lo que contestó Gemini (puede venir vacío). */
        fun onTurn(userText: String, aiText: String)
        /** 🎭 (entrega 754) mientras hablas: lo que vas diciendo (para los gestos que le pides al avatar). */
        fun onUserPartial(text: String) {}
        /** 🎭 (entrega 754) mientras Gemini habla: lo que va diciendo (para la cara del avatar). */
        fun onAiPartial(text: String) {}
    }

    /**
     * 🤫 (30-dic-2026, entrega 930) LE PEDISTE SILENCIO. Gemini contesta todo lo que oye (la letra de una canción, la tele…), aunque le
     * hayas dicho «quédate callada». Mientras dura el silencio, lo que diga NO suena ni queda en el chat, y no usa las funciones de
     * Cumulus. Se deja sonar solo su «está bien». Lo que contesta se guarda un momento: si resulta que sí le hablabas a ella, suena.
     */
    @Volatile private var hush = false
    @Volatile private var hushAckUntil = 0L     // hasta cuándo puede empezar su «está bien»
    @Volatile private var hushAckTurn = false   // está diciendo ese «está bien»
    @Volatile private var hushMuted = 0         // respuestas que no sonaron (diagnóstico)
    private var hushTurnMuted = false           // la respuesta que está llegando se está guardando
    private val hushBuf = ArrayList<ByteArray>()
    private fun hushGate() = hush && !hushAckTurn && SystemClock.uptimeMillis() >= hushAckUntil

    fun keepQuiet(on: Boolean) {
        if (on == hush) return
        hush = on
        if (on) hushAckUntil = SystemClock.uptimeMillis() + 6_000L
        else {
            hushAckUntil = 0L; hushAckTurn = false
            synchronized(hushBuf) { hushBuf.forEach { playQ.offer(it) }; hushBuf.clear() }   // (era para ella: que se oiga)
        }
        ev(if (on) "🤫 le pediste silencio: no suena hasta que le hables" else "🗣️ le hablaste: puede hablar de nuevo")
    }

    /** 🔇 (927) true: no se le manda tu micrófono (Cumulus minimizada con música de otra app sonando). La conexión sigue. */
    @Volatile var micHold = false
    @Volatile var active = false
        private set
    private var ws: WebSocket? = null
    private var listener: Listener? = null
    private var appCtx: Context? = null
    private var micThread: Thread? = null
    private var playThread: Thread? = null
    private var track: AudioTrack? = null
    private val playQ = LinkedBlockingQueue<ByteArray>()
    @Volatile private var playEndAt = 0L
    // ⏹️ (entrega 797) botón detener: turnOpen = Gemini todavía está mandando su respuesta; muteTurn = no se toca lo que falta
    @Volatile private var turnOpen = false
    @Volatile private var muteTurn = false

    /** ⏹️ ¿Está sonando (o por sonar) la voz de Gemini? */
    fun isTalking(): Boolean = active && (playQ.isNotEmpty() || SystemClock.uptimeMillis() < playEndAt + 400L)

    /** ⏹️ La callas con el botón: se corta su voz y se descarta el resto de ESA respuesta. La conversación sigue. */
    fun hush() {
        if (!isTalking()) return
        muteTurn = turnOpen
        flushPlayback()
        ev("⏹️ la detuviste con el botón")
    }
    @Volatile private var setupDone = false
    @Volatile private var generation = 0
    private val main = Handler(Looper.getMainLooper())
    private val userBuf = StringBuilder()
    private val aiBuf = StringBuilder()
    private var oldMode = AudioManager.MODE_NORMAL
    // 🔊 (entrega 956) el volumen de su voz
    @Volatile private var vol: LiveVolume? = null
    private var volCall0 = -1          // cómo tenías el volumen de llamadas (se te devuelve al terminar)
    private var volTicks = 0
    // 🔉 (1-ene-2027, entrega 958) VOLUMEN EN EL SONIDO MISMO: en modo «llamada» el teléfono solo obedecía el volumen de la pista en cero (la callaba) y
    //    en todo lo demás sonaba igual de fuerte. Ahora su voz ya sale con la fuerza que corresponde, y el teléfono no tiene nada que decidir.
    @Volatile private var voiceGain = 1f
    @Volatile private var flushes = 0

    /** Le pone la fuerza a un pedacito de sonido, pasando de a poco de [from] a [to] (sin clics). */
    private fun scale(b: ByteArray, off: Int, n: Int, from: Float, to: Float) {
        if (from == 1f && to == 1f) return
        val all = maxOf(n / 2, 1); var i = off; var k = 0
        while (i + 1 < off + n) {
            val s = ((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xFF)).toShort().toInt()
            val v = (s * (from + (to - from) * k / all)).toInt().coerceIn(-32768, 32767)
            b[i] = v.toByte(); b[i + 1] = (v shr 8).toByte(); i += 2; k++
        }
    }
    @Volatile private var volNote = "aún sin medir"

    private fun volumeStart(c: Context, am: AudioManager, t: AudioTrack, toSpeaker: Boolean) {
        vol = null; volCall0 = -1; volTicks = 0; voiceGain = 1f
        if (!LIVE_MEDIA_VOLUME) return
        val prefs = c.getSharedPreferences("voz_en_vivo", Context.MODE_PRIVATE)
        val apart = AssistantBar.use(c)      // 💬 (entrega 957) «Asistente de IA» si el teléfono la tiene aparte; si no, multimedia
        val stream = if (apart) AssistantBar.STREAM else AudioManager.STREAM_MUSIC
        val v = LiveVolume(object : LiveVolume.Io {
            private var on = toSpeaker && !am.isVolumeFixed; private var seenAt = SystemClock.uptimeMillis()
            override val speaker: Boolean get() { val now = SystemClock.uptimeMillis()
                if (now - seenAt > 2_000L) { seenAt = now; on = !am.isVolumeFixed && runCatching { am.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }.getOrDefault(on) }
                return on }
            override val bar: Int get() = am.getStreamVolume(stream)
            override val barTop: Int = am.getStreamMaxVolume(stream)
            override val movable: Boolean = !apart
            override val call: Int get() = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
            override val callTop: Int = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
            override fun setCall(v: Int) {
                // (se guarda por si la app se cierra de golpe: la próxima vez se te devuelve igual)
                if (volCall0 < 0) { volCall0 = prefs.getInt("llamada", -1).takeIf { it >= 0 } ?: call; prefs.edit().putInt("llamada", volCall0).apply() }
                runCatching { am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, v, 0) }
            }
            override fun stepBar(up: Boolean) { runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0) } }
            override fun decibels(v: Int): Float? = runCatching {
                val top = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.getStreamVolumeDb(AudioManager.STREAM_MUSIC, if (barTop == top) v else (v * top + barTop / 2) / maxOf(barTop, 1), AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            }.getOrNull()
            override fun gain(g: Float) {
                voiceGain = g
                volNote = (if (apart) "Asistente de IA " else "multimedia ") + "${runCatching { bar }.getOrDefault(-1)}/$barTop · llamadas ${runCatching { call }.getOrDefault(-1)}/$callTop · su voz al ${(g * 100).toInt()} %"
            }
            override fun keep(level: Int, bar: Int) { prefs.edit().putInt("nivel", level).putInt("nivel_barra", bar).apply() }
        }, if (apart) prefs.getInt("nivel", -1) else -1, if (apart) prefs.getInt("nivel_barra", -1) else -1)
        vol = v
        runCatching { v.tick() }.onFailure { ev("⚠️ volumen: ${it.javaClass.simpleName}") }
        ev("🔊 volumen: $volNote")
    }

    /** Devuelve el volumen de llamadas a como estaba. */
    private fun volumeStop(c: Context, am: AudioManager) {
        val v = vol ?: return; vol = null; val old = volCall0; volCall0 = -1
        if (old < 0 || !v.speaker) return   // (si terminó con audífonos, queda guardado para la próxima vez por el parlante)
        runCatching { am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, old, 0); c.getSharedPreferences("voz_en_vivo", Context.MODE_PRIVATE).edit().remove("llamada").apply() }
    }

    /** ¿Los botones de volumen los atiende la voz en vivo? (Con audífonos no: los maneja el teléfono, como siempre.) */
    fun volumeMine(): Boolean = LIVE_MEDIA_VOLUME && active && runCatching { vol?.speaker == true }.getOrDefault(false)

    /** A qué altura está su voz (0 a 1) cuando los botones la mueven a ella y no a una barra del teléfono; null = el teléfono ya muestra la suya. */
    fun volumeLevel(): Float? = vol?.let { if (it.ownLevel) it.level01() else null }

    /** (958) Con el dedo, en la barra de Cumulus: [f] de 0 a 1. */
    fun volumeSet(f: Float) { runCatching { vol?.takeIf { it.ownLevel }?.let { it.put(f); it.tick() } } }

    /** Subir o bajar con los botones, con la app a la vista. Multimedia se mueve con su barra. La de «Asistente de IA» Android no deja que la mueva
     *  una app en modo «llamada»: ahí los botones mueven el nivel de su voz, y si corres esa barra con el dedo, su voz la sigue. */
    fun volumeKey(up: Boolean): Boolean {
        val c = appCtx ?: return false; val v = vol ?: return false
        if (!volumeMine()) return false
        return runCatching {
            if (v.ownLevel) v.step(up)
            else (c.getSystemService(Context.AUDIO_SERVICE) as AudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC,
                if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            v.tick(); true
        }.getOrDefault(false)
    }
    private var oldSource = 0
    private val events = ArrayDeque<String>()

    private fun ev(s: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
        synchronized(events) { events.addLast("$t  $s"); while (events.size > 60) events.removeFirst() }
    }

    fun diagnostics(): String = "🎙️ Voz en vivo (Gemini Live)\nModelo: $MODEL\nAhora: " +
        (if (active) (if (setupDone) "conectada" else "conectando…") else "apagada") +
        "\nFotos de la cámara mandadas a Gemini (Avatar visión): $framesSent" +
        "\nFunciones de Cumulus pedidas por Gemini (camino 2): $toolCalls" +
        "\nConversación larga (LIVE_LONG_SESSION): " + (if (LIVE_LONG_SESSION) "sí · reconexiones: $reconnectsTotal · llave: " +
            (if (resumeHandle != null) "sí" else "aún no") else "no") +
        "\nBúsqueda de Google (LIVE_GOOGLE_SEARCH): " + (if (LIVE_GOOGLE_SEARCH) "prendida · búsquedas en esta conversación: $searches" else "apagada") +
        "\nParlante (LIVE_SPEAKER): " + (if (LIVE_SPEAKER) "sí" else "no") +
        " · Anti-eco (LIVE_ECHO_GUARD): " + (if (LIVE_ECHO_GUARD) "sí" else "no") +
        "\nVolumen (LIVE_MEDIA_VOLUME): " + (if (LIVE_MEDIA_VOLUME) volNote else "el de llamadas") +
        "\nBarra de las tres voces (ASSISTANT_BAR): " + (appCtx?.let { AssistantBar.note(it) } ?: "aún sin mirar (abre una conversación)") +
        "\nEspera al terminar de hablar (LIVE_FAST_TURN): " + (if (!LIVE_FAST_TURN) "la de Google" else if (fastRejected) "la de Google (no aceptó el ajuste)" else "$TURN_SILENCE_MS ms") +
        "\n\nÚltimos eventos:\n" + synchronized(events) { events.toList().takeLast(40).joinToString("\n") }.ifBlank { "(ninguno)" }

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)   // (la conexión queda abierta toda la conversación)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }

    /** Empieza la conversación. [systemText] = cómo debe comportarse (idioma, personalidad). */
    fun start(ctx: Context, apiKey: String, systemText: String, l: Listener) {
        stop(null)
        appCtx = ctx.applicationContext; listener = l
        oldSource = AvatarVoice.source
        runCatching { oldMode = (ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager).mode }
        active = true; setupDone = false
        val gen = ++generation
        synchronized(userBuf) { userBuf.setLength(0); aiBuf.setLength(0) }
        ev("▶️ conectando con $MODEL")
        post { listener?.onState(State.CONNECTING, null) }
        curKey = apiKey; curSystem = systemText
        resumeHandle = null; reconnects = 0; reconnectsTotal = 0; audioStarted = false
        voiceAt = 0L; heardAt = 0L   // ⏱️ (915)
        connect(gen)
    }

    /** Abre la conexión con Gemini (la primera vez, o al reconectar con la llave para seguir la conversación). */
    private fun connect(gen: Int) {
        val sg = ++sockGen
        val systemText = curSystem
        val req = Request.Builder().url(WS_URL + curKey).build()
        ws = http.newWebSocket(req, object : WebSocketListener() {
            private fun mine() = gen == generation && sg == sockGen
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!mine()) return
                ev(if (resumeHandle != null && reconnects > 0) "🔌 reconectado: sigo la conversación" else "🔌 conectado: mando la configuración")
                val setup = JSONObject().put("setup", JSONObject()
                    .put("model", "models/$MODEL")
                    .put("generationConfig", JSONObject().put("responseModalities", org.json.JSONArray().put("AUDIO")).apply {
                        voiceName?.let { put("speechConfig", speechConfig(it)) }   // 🗣️ la voz elegida
                    })
                    .put("systemInstruction", JSONObject().put("parts", org.json.JSONArray().put(JSONObject().put("text", systemText))))
                    .apply {
                        val tools = org.json.JSONArray()
                        functionDeclarations?.takeIf { it.length() > 0 }?.let { tools.put(JSONObject().put("functionDeclarations", it)) }   // 🧩
                        if (LIVE_GOOGLE_SEARCH) tools.put(JSONObject().put("googleSearch", JSONObject()))
                        if (tools.length() > 0) put("tools", tools)
                    }
                    .apply {
                        // ⏱️ (915) menos espera cuando terminas de hablar
                        if (LIVE_FAST_TURN && !fastRejected) put("realtimeInputConfig", JSONObject().put("automaticActivityDetection",
                            JSONObject().put("silenceDurationMs", TURN_SILENCE_MS)))
                    }
                    .put("inputAudioTranscription", JSONObject())
                    .put("outputAudioTranscription", JSONObject())
                    .apply {
                        if (LIVE_LONG_SESSION) {
                            // ⏳ comprimir lo viejo + la llave para seguir después de un corte
                            put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
                            put("sessionResumption", JSONObject().apply { resumeHandle?.let { put("handle", it) } })
                        }
                    })
                webSocket.send(setup.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) { if (mine()) handle(text) }
            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) { if (mine()) handle(bytes.utf8()) }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (!mine()) return
                ev("🔚 Gemini cerró la conexión ($code ${reason.take(160)})")
                // ⏱️ (915) 1007 antes de empezar = no aceptó la configuración: puede ser el ajuste del silencio; se prueba sin él
                if (code == 1007 && !setupDone && LIVE_FAST_TURN && !fastRejected) {
                    fastRejected = true
                    ev("⏱️ no aceptó el ajuste del silencio: me conecto sin él")
                    runCatching { webSocket.close(1000, null) }
                    connect(gen)
                    return
                }
                if (tryReconnect("se cerró ($code)")) return
                val bad = code != 1000
                stop(if (bad) State.ERROR else State.ENDED, if (bad) "$code ${reason.take(200)}" else null)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!mine()) return
                val det = (response?.code?.let { "HTTP $it " } ?: "") + (t.message ?: t.javaClass.simpleName)
                ev("❌ falló la conexión: $det")
                // (si nunca llegó a conectar —clave mala, sin internet— no se reintenta)
                if ((response?.code ?: 0) !in setOf(400, 401, 403, 404) && tryReconnect("se cayó")) return
                stop(State.ERROR, det)
            }
        })
    }

    /** ⏳ Reconecta con la llave (si hay) sin cortar el micrófono ni la voz. false = no se puede (se termina). */
    private fun tryReconnect(why: String): Boolean {
        if (!LIVE_LONG_SESSION || !active || resumeHandle == null || reconnects >= MAX_RECONNECTS) return false
        reconnects++; reconnectsTotal++
        ev("🔁 $why: me reconecto sola (intento $reconnects)")
        val gen = generation
        val old = ws
        sockGen++          // (lo que llegue de la conexión vieja ya no cuenta)
        ws = null; setupDone = false
        runCatching { old?.close(1000, "resume") }
        main.postDelayed({ if (active && gen == generation) connect(gen) }, if (reconnects == 1) 150L else 1200L)
        return true
    }

    /**
     * 🧩 (891) Le contesta a Gemini lo que pidió. Si justo se está reconectando, espera a que la conexión esté lista (hasta 15 s).
     * La conexión nueva no recuerda ese pedido: ahí el resultado va como un mensaje, para que igual te lo cuente.
     */
    private fun answerTool(gen: Int, sg: Int, id: String, name: String, res: JSONObject, tries: Int) {
        if (!active || gen != generation) return
        if (!setupDone) {
            if (tries < 60) main.postDelayed({ answerTool(gen, sg, id, name, res, tries + 1) }, 250L)
            else ev("⚠️ no pude contestarle $name: no volvió la conexión")
            return
        }
        val msg = if (sg == sockGen) JSONObject().put("toolResponse", JSONObject().put("functionResponses",
            org.json.JSONArray().put(JSONObject().put("id", id).put("name", name).put("response", res))))
        else JSONObject().put("clientContent", JSONObject()
            .put("turns", org.json.JSONArray().put(JSONObject().put("role", "user").put("parts", org.json.JSONArray()
                .put(JSONObject().put("text", "(Resultado de «$name», que pediste antes de un corte de conexión: $res)")))))
            .put("turnComplete", true))
        val ok = ws?.send(msg.toString()) == true
        heardAt = SystemClock.uptimeMillis()   // ⏱️ (915)
        ev(if (ok) "🧩 Cumulus le contestó $name" else "⚠️ no se pudo contestar $name")
    }

    /** Lo que llega de Gemini. */
    private fun handle(text: String) {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (o.has("setupComplete")) {
            setupDone = true
            turnOpen = false; muteTurn = false
            if (reconnects > 0) { ev("✅ sigue la conversación (reconectada)"); reconnects = 0 }
            else ev("✅ listo: te escucha")
            if (!audioStarted) { audioStarted = true; startAudio() }
            post { listener?.onState(State.LISTENING, null) }
            return
        }
        // ⏳ (entrega 757) la llave para seguir la conversación si se corta
        o.optJSONObject("sessionResumptionUpdate")?.let { u ->
            val h = u.optString("newHandle")
            if (u.optBoolean("resumable", true) && h.isNotBlank()) resumeHandle = h
            return
        }
        // 🧩 (entrega 754) Gemini le pide algo a Cumulus (buscar en YouTube, un gesto del avatar…)
        o.optJSONObject("toolCall")?.optJSONArray("functionCalls")?.let { calls ->
            for (i in 0 until calls.length()) {
                val c = calls.optJSONObject(i) ?: continue
                val id = c.optString("id"); val name = c.optString("name"); val args = c.optJSONObject("args") ?: JSONObject()
                toolCalls++
                heardAt = SystemClock.uptimeMillis()   // ⏱️ (915) está buscando lo que le pediste
                ev("🧩 Gemini pide a Cumulus: $name ${args.toString().take(120)}")
                val gen = generation
                val sg = sockGen
                val reply: (JSONObject) -> Unit = { res -> main.post { answerTool(gen, sg, id, name, res, 0) } }
                val h = onToolCall
                val quiet = JSONObject().put("error", "Tu usuario te pidió silencio: no hagas ni digas nada hasta que te hable.")
                if (h == null) reply(JSONObject().put("error", "no disponible"))
                else post {
                    // 🤫 (930) en silencio no hace nada por su cuenta (se espera un poco, por si justo le estabas hablando)
                    if (hushGate()) main.postDelayed({ if (hushGate()) reply(quiet) else runCatching { h(name, args, reply) } }, 700L)
                    else h(name, args, reply)
                }
            }
            return
        }
        if (o.has("toolCallCancellation")) { ev("🧩 Gemini canceló lo que había pedido"); return }
        o.optJSONObject("goAway")?.let {
            ev("⏳ Gemini avisa que va a cortar pronto (${it.optString("timeLeft")})")
            // (se reconecta ANTES del corte, si ya tiene la llave)
            if (LIVE_LONG_SESSION && resumeHandle != null) main.postDelayed({ if (active) tryReconnect("aviso de corte") }, 300L)
            return
        }
        val sc = o.optJSONObject("serverContent") ?: return
        // 🔎 (para el diagnóstico) Gemini buscó en Google
        if (sc.has("groundingMetadata")) {
            searches++
            val q = sc.optJSONObject("groundingMetadata")?.optJSONArray("webSearchQueries")?.let { a ->
                (0 until a.length()).joinToString(" · ") { a.optString(it) } }.orEmpty()
            ev("🔎 buscó en Google" + (if (q.isNotBlank()) ": ${q.take(120)}" else ""))
        }
        if (sc.optBoolean("interrupted")) {
            ev("✋ la interrumpiste: se corta su voz")
            turnOpen = false; muteTurn = false
            synchronized(hushBuf) { hushBuf.clear() }   // 🤫 (930)
            if (hushAckTurn) { hushAckTurn = false; hushAckUntil = 0L }
            flushPlayback()
        }
        sc.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
            if (!turnOpen) heardAt = SystemClock.uptimeMillis()   // ⏱️ (915) (si ya está contestando, no)
            val all = synchronized(userBuf) { userBuf.append(it); userBuf.toString() }
            post { listener?.onUserPartial(all) }   // 🎭
        }
        sc.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let {
            val all = synchronized(userBuf) { aiBuf.append(it); aiBuf.toString() }
            if (!muteTurn && !hushGate()) post { listener?.onAiPartial(all) }   // 🎭
        }
        sc.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
            for (i in 0 until parts.length()) {
                val data = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data").orEmpty()
                if (data.isNotEmpty()) {
                    if (!turnOpen && voiceAt > 0L) {
                        val tenths: Long = (SystemClock.uptimeMillis() - voiceAt) / 100L
                        ev("⏱️ te contestó ${tenths / 10L},${tenths % 10L} s después de que terminaste de hablar")
                    }
                    voiceAt = 0L; heardAt = 0L   // ⏱️ (915) ya contesta
                    if (!turnOpen && hush && SystemClock.uptimeMillis() < hushAckUntil) hushAckTurn = true   // 🤫 (930) su «está bien»
                    turnOpen = true
                    if (!muteTurn) runCatching {
                        val pcm = Base64.decode(data, Base64.DEFAULT)
                        if (hushGate()) synchronized(hushBuf) { hushTurnMuted = true; if (hushBuf.size < 600) hushBuf.add(pcm) } else playQ.offer(pcm)
                    }
                }
            }
        }
        if (sc.optBoolean("turnComplete")) {
            turnOpen = false; muteTurn = false
            heardAt = 0L   // ⏱️ (915)
            if (singingUntil > 0L) singingUntil = maxOf(SystemClock.uptimeMillis(), playEndAt)   // 🎤 (934)
            val (u, a) = synchronized(userBuf) {
                val p = userBuf.toString().trim() to aiBuf.toString().trim()
                userBuf.setLength(0); aiBuf.setLength(0); p
            }
            ev("💬 terminó la respuesta (tú: ${u.length} letras · Gemini: ${a.length} letras)")
            // 🤫 (930) dijo su «está bien» (o contestó callada): desde aquí, nada suena hasta que le hables
            val muted = hushTurnMuted; hushTurnMuted = false
            if (hush && hushAckTurn) { hushAckTurn = false; hushAckUntil = 0L }
            if (muted) {
                // (lo que dijiste puede llegar escrito un poco después: se espera antes de botar la respuesta)
                main.postDelayed({
                    if (hush) { synchronized(hushBuf) { hushBuf.clear() }; hushMuted++; ev("🤫 contestó algo que oyó y no sonó (${a.length} letras)") }
                    else if (u.isNotEmpty() || a.isNotEmpty()) runCatching { listener?.onTurn(u, a) }
                }, 1_200L)
            } else if (u.isNotEmpty() || a.isNotEmpty()) post { listener?.onTurn(u, a) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudio() {
        val ctx = appCtx ?: return
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // 🔊 modo «llamada» (así el teléfono quita el eco de su propia voz) pero por el parlante, salvo con audífonos
        var toSpeaker = false
        runCatching {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (LIVE_SPEAKER) {
                val devs = am.availableCommunicationDevices
                val headset = devs.firstOrNull { it.type in setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET) }
                val target = headset ?: devs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (target != null) am.setCommunicationDevice(target)
                toSpeaker = headset == null && target != null
                ev("🔊 la voz sale por: " + (if (headset != null) "audífonos" else "parlante"))
            }
        }.onFailure { ev("⚠️ no se pudo elegir el parlante (${it.javaClass.simpleName})") }
        AvatarVoice.source = 1   // 👄 la boca del avatar sigue el volumen real
        // ── la voz de Gemini ──
        val outMin = AudioTrack.getMinBufferSize(OUT_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(OUT_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(outMin * 2, OUT_RATE / 5 * 2))
                .setTransferMode(AudioTrack.MODE_STREAM).build()
        }.getOrNull()
        if (t == null) { ev("❌ no se pudo abrir el parlante"); stop(State.ERROR, "AudioTrack"); return }
        track = t; t.play()
        runCatching { volumeStart(ctx, am, t, toSpeaker) }   // 🔊 (entrega 956)
        val gen = generation
        playThread = Thread {
            var heard = -1f   // (958) la fuerza con que va sonando
            while (active && gen == generation) {
                val buf = runCatching { playQ.poll(200, TimeUnit.MILLISECONDS) }.getOrNull() ?: continue
                // 👄 volumen de cada pedacito de 40 ms, con la hora en que va a sonar
                val now = SystemClock.uptimeMillis()
                var at = maxOf(now, playEndAt)
                val piece = OUT_RATE / 25 * 2
                var off = 0
                while (off < buf.size) {
                    val n = minOf(piece, buf.size - off)
                    AvatarVoice.pushAt((rms(buf, off, n) / 6000.0).toFloat().coerceIn(0f, 1f), at)
                    at += n / 2 * 1000L / OUT_RATE
                    off += n
                }
                playEndAt = at
                // 🔉 (958) de a 40 ms, cada uno con la fuerza de ESE momento: así subir o bajar se nota mientras habla. (Si la interrumpes, se bota el resto, como antes)
                val cut = flushes; var sent = 0
                while (sent < buf.size && active && gen == generation && flushes == cut) {
                    val n = minOf(piece, buf.size - sent); val want = voiceGain; if (heard < 0f) heard = want
                    scale(buf, sent, n, heard, want); heard = want
                    if (runCatching { t.write(buf, sent, n) }.getOrDefault(-1) < n) break
                    sent += n
                }
            }
        }.apply { name = "GeminiLive-voz"; start() }
        // ── tu micrófono ──
        val inMin = AudioRecord.getMinBufferSize(IN_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, IN_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(inMin, IN_RATE / 5 * 2))
        }.getOrNull()
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { ev("❌ no se pudo abrir el micrófono"); stop(State.ERROR, "AudioRecord"); return }
        runCatching { if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(rec.audioSessionId)?.enabled = true }
        runCatching { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(rec.audioSessionId)?.enabled = true }
        micThread = Thread {
            val chunk = ByteArray(IN_RATE / 10 * 2)   // (100 ms)
            val silence = ByteArray(chunk.size)
            var room = 150.0  // 👂 (916) el ruido de la pieza: baja rápido y sube de a poco
            var talkRun = 0   // ⏱️ (915) pedacitos seguidos con voz (100 ms cada uno): un golpe o un clic no cuenta
            runCatching { rec.startRecording() }
            while (active && gen == generation) {
                var got = 0
                while (got < chunk.size && active) {
                    val n = rec.read(chunk, got, chunk.size - got)
                    if (n <= 0) break
                    got += n
                }
                if (got < chunk.size) continue
                val level = if (micHold) 0.0 else rms(chunk, 0, chunk.size)   // (927)
                val aiTalking = SystemClock.uptimeMillis() < playEndAt
                // 🎵 (933) ¿suena música alrededor? (se mide aquí mismo, en el teléfono; su propia voz no cuenta)
                if (MusicSense.enabled) runCatching { if (aiTalking || micHold) MusicSense.pause(SystemClock.uptimeMillis()) else { MusicSense.gated = true; MusicSense.pcm(chunk, SystemClock.uptimeMillis()) } }
                if (!aiTalking && level > 900) AvatarVoice.userTalkAt = SystemClock.uptimeMillis()   // 👂 el avatar te escucha
                if (!aiTalking && !micHold) room = if (level < room) room * 0.7 + level * 0.3 else minOf(room * 1.01 + 0.5, level)
                val voiceLevel = if (LIVE_SOFT_VOICE) (room * 2.5).coerceIn(220.0, 900.0) else 900.0
                talkRun = if (aiTalking) 0 else if (level > voiceLevel) minOf(talkRun + 1, 6) else maxOf(talkRun - 1, 0)
                if (talkRun >= 3 && level > voiceLevel) voiceAt = SystemClock.uptimeMillis()   // ⏱️ (915)
                // 🔇 (LIVE_ECHO_GUARD) mientras habla Gemini, solo pasa tu voz si es fuerte (para interrumpirla)
                val send = if (micHold || LIVE_ECHO_GUARD && aiTalking && level < ECHO_GUARD_RMS ||
                    level < SING_GUARD_RMS && SystemClock.uptimeMillis() < singingUntil) silence else chunk   // 🎤 (934)
                val msg = "{\"realtimeInput\":{\"audio\":{\"data\":\"" + Base64.encodeToString(send, Base64.NO_WRAP) +
                    "\",\"mimeType\":\"audio/pcm;rate=$IN_RATE\"}}}"
                // (891) nada sale antes de que Gemini acepte la configuración: si el audio llegaba primero, cerraba la conexión nueva
                if (!setupDone) continue
                if (ws?.send(msg) != true && !LIVE_LONG_SESSION) break   // (mientras se reconecta, ese pedacito se pierde)
            }
            runCatching { rec.stop() }; runCatching { rec.release() }
        }.apply { name = "GeminiLive-mic"; start() }
        // 👁️ las fotos de la cámara (si Avatar visión está prendida), una por segundo
        framesSent = 0; searches = 0; toolCalls = 0
        camThread = Thread {
            var lastOk = true
            while (active && gen == generation) {
                val jpg = runCatching { frameSource?.invoke() }.getOrNull()
                if (jpg != null && jpg.isNotEmpty()) {
                    val msg = "{\"realtimeInput\":{\"video\":{\"data\":\"" + Base64.encodeToString(jpg, Base64.NO_WRAP) +
                        "\",\"mimeType\":\"image/jpeg\"}}}"
                    if (setupDone && ws?.send(msg) == true) {   // (891) (igual que el micrófono)
                        framesSent++
                        if (!lastOk || framesSent == 1) ev("👁️ Gemini ya ve por la cámara (Avatar visión)")
                        lastOk = true
                    }
                } else if (lastOk && framesSent > 0) { ev("🙈 sin fotos de la cámara (Avatar visión apagada o en pausa)"); lastOk = false }
                runCatching { Thread.sleep(FRAME_MS) }
            }
        }.apply { name = "GeminiLive-cam"; start() }
        // 👄 «está hablando» para el avatar (y los colores de escuchar)
        main.post(speakTick)
    }

    private val speakTick = object : Runnable {
        override fun run() {
            if (!active) return
            val talking = SystemClock.uptimeMillis() < playEndAt + 150L
            AvatarVoice.speaking = talking
            AvatarVoice.listening = !talking && setupDone
            if (++volTicks % 3 == 0) runCatching { vol?.tick() }   // 🔊 (entrega 956) ¿moviste el volumen?
            main.postDelayed(this, 100L)
        }
    }

    private fun rms(b: ByteArray, off: Int, len: Int): Double {
        var sum = 0.0; var n = 0; var i = off
        while (i + 1 < off + len) {
            val s = ((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xFF)).toShort().toDouble()
            sum += s * s; n++; i += 2
        }
        return if (n == 0) 0.0 else Math.sqrt(sum / n)
    }

    /** La interrumpiste: se corta lo que estaba diciendo. */
    private fun flushPlayback() {
        playQ.clear(); flushes++
        runCatching { track?.pause(); track?.flush(); track?.play() }
        playEndAt = 0L
        AvatarVoice.clear()
    }

    /** Apaga la conversación. [why] = cómo terminó (para avisar), null = la apagaste tú. */
    fun stop(why: State?, detail: String? = null) {
        if (!active && ws == null) return
        val wasActive = active
        active = false; setupDone = false
        generation++; sockGen++
        resumeHandle = null; audioStarted = false
        hush = false; hushAckTurn = false; hushAckUntil = 0L; hushTurnMuted = false; synchronized(hushBuf) { hushBuf.clear() }   // 🤫 (930)
        runCatching { ws?.close(1000, "bye") }; ws = null
        playQ.clear()
        runCatching { track?.pause(); track?.flush(); track?.release() }; track = null
        micThread = null; playThread = null; camThread = null
        main.removeCallbacks(speakTick)
        AvatarVoice.speaking = false; AvatarVoice.listening = false; AvatarVoice.clear()
        if (wasActive) AvatarVoice.source = oldSource
        appCtx?.let { c ->
            runCatching {
                val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                volumeStop(c, am)   // 🔊 (entrega 956)
                am.clearCommunicationDevice(); am.mode = oldMode
            }
        }
        ev(when (why) { null -> "⏹️ la apagaste"; State.ERROR -> "❌ terminó con error: ${detail.orEmpty().take(200)}"; else -> "🔚 terminó" })
        val l = listener
        if (wasActive && why != null) post { l?.onState(why, detail) }
    }

    private fun post(r: () -> Unit) = main.post { runCatching(r) }

    /** 📎 (entrega 757) Le muestra a Gemini una foto adjunta (JPEG) con una nota, sin pedirle que responda todavía:
     *  la ve y la tiene en cuenta cuando le hables. true = se mandó. */
    fun shareImage(jpeg: ByteArray, note: String): Boolean {
        if (!active || !setupDone) return false
        val msg = JSONObject().put("clientContent", JSONObject()
            .put("turns", org.json.JSONArray().put(JSONObject().put("role", "user").put("parts", org.json.JSONArray()
                .put(JSONObject().put("text", note))
                .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg")
                    .put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP)))))))
            .put("turnComplete", false))
        val ok = ws?.send(msg.toString()) == true
        ev(if (ok) "📎 le mostré a Gemini una foto adjunta (${jpeg.size / 1024} KB)" else "⚠️ no se pudo mandar la foto adjunta")
        return ok
    }

    /** 💬🙋 (entrega 761) Le pide a Gemini que hable AHORA por su cuenta (modo conversacional, o para reaccionar a un
     *  gesto tuyo). [note] = la situación, entre paréntesis. No hace nada si ella ya está hablando. true = se mandó. */
    fun nudge(note: String): Boolean {
        if (!active || !setupDone || SystemClock.uptimeMillis() < playEndAt) return false
        if (hush) return false   // 🤫 (930) le pediste silencio
        if (userVoice() || replyComing()) return false   // ⏱️ (915) te está escuchando o te va a contestar: eso va primero
        val msg = JSONObject().put("clientContent", JSONObject()
            .put("turns", org.json.JSONArray().put(JSONObject().put("role", "user")
                .put("parts", org.json.JSONArray().put(JSONObject().put("text", note)))))
            .put("turnComplete", true))
        val ok = ws?.send(msg.toString()) == true
        ev(if (ok) "💬 le pedí que hable por su cuenta: ${note.take(90)}" else "⚠️ no se pudo pedirle que hable")
        return ok
    }

    /**
     * 🎤 (934) Le pide que diga algo corto MIENTRAS SUENA MÚSICA («¡buena música!», un pedacito de la canción). [nudge] no sirve ahí: la
     * canción parece tu voz y nunca encontraría un momento. Mientras lo dice, el micrófono solo deja pasar una voz fuerte (la canción
     * no la corta).
     */
    @Volatile private var singingUntil = 0L
    fun sing(note: String): Boolean {
        if (!active || !setupDone || hush || turnOpen || playQ.isNotEmpty() || SystemClock.uptimeMillis() < playEndAt) return false
        val msg = JSONObject().put("clientContent", JSONObject()
            .put("turns", org.json.JSONArray().put(JSONObject().put("role", "user")
                .put("parts", org.json.JSONArray().put(JSONObject().put("text", note)))))
            .put("turnComplete", true))
        singingUntil = SystemClock.uptimeMillis() + 7_000L
        val ok = ws?.send(msg.toString()) == true
        ev(if (ok) "🎤 suena música: ${note.take(90)}" else "⚠️ no se pudo pedirle el pedacito de la canción")
        return ok
    }

    /** 📎 Le avisa a Gemini algo (un archivo adjunto, por ejemplo), sin pedirle que responda todavía. */
    fun shareNote(note: String): Boolean {
        if (!active || !setupDone) return false
        val msg = JSONObject().put("clientContent", JSONObject()
            .put("turns", org.json.JSONArray().put(JSONObject().put("role", "user")
                .put("parts", org.json.JSONArray().put(JSONObject().put("text", note)))))
            .put("turnComplete", false))
        val ok = ws?.send(msg.toString()) == true
        ev(if (ok) "📎 le avisé a Gemini: ${note.take(80)}" else "⚠️ no se pudo avisar del adjunto")
        return ok
    }

    // ════════════════════════════════════════════════════════════════════════════
    // ▶️ (entrega 752) «Probar» una voz: Gemini dice un saludo corto con esa voz. La muestra queda guardada en el
    //    teléfono, así la segunda vez suena al tiro y no gasta otra sesión de Gemini.
    // ════════════════════════════════════════════════════════════════════════════
    private var prevWs: WebSocket? = null
    private var prevTrack: AudioTrack? = null
    @Volatile private var prevGen = 0

    private fun newMediaTrack(): AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(OUT_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(OUT_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2, OUT_RATE))
        .setTransferMode(AudioTrack.MODE_STREAM).build()

    /** Para lo que se esté probando. */
    fun stopPreview() {
        prevGen++
        runCatching { prevWs?.cancel() }; prevWs = null
        runCatching { prevTrack?.pause(); prevTrack?.flush(); prevTrack?.release() }; prevTrack = null
    }

    /** Hace sonar la voz [voice]. [lang] = idioma de la app. [onDone] true = sonó, false = no se pudo (en el hilo principal). */
    fun preview(ctx: Context, apiKey: String, voice: String, lang: String, onDone: (Boolean) -> Unit) {
        stopPreview()
        val gen = prevGen
        val cache = java.io.File(ctx.cacheDir, "live_voice_${voice}_$lang.pcm")
        val t = runCatching { newMediaTrack() }.getOrNull() ?: run { onDone(false); return }
        prevTrack = t; t.play()
        fun done(ok: Boolean) = main.post { if (gen == prevGen) runCatching { onDone(ok) } }
        if (cache.exists() && cache.length() > 4000) {
            ev("▶️ pruebo la voz $voice (guardada)")
            Thread {
                runCatching { val b = cache.readBytes(); if (gen == prevGen) t.write(b, 0, b.size) }
                done(true)
            }.start()
            return
        }
        ev("▶️ pruebo la voz $voice (le pido una muestra a Gemini)")
        val pcm = java.io.ByteArrayOutputStream()
        var finished = false
        val ask = "Saluda en una sola frase corta, en el idioma de código «$lang», presentándote como Cumulus y diciendo que " +
            "así suena tu voz. No digas nada más."
        prevWs = http.newWebSocket(Request.Builder().url(WS_URL + apiKey).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("setup", JSONObject()
                    .put("model", "models/$MODEL")
                    .put("generationConfig", JSONObject().put("responseModalities", org.json.JSONArray().put("AUDIO"))
                        .put("speechConfig", speechConfig(voice)))).toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                if (gen != prevGen) { webSocket.cancel(); return }
                val o = runCatching { JSONObject(text) }.getOrNull() ?: return
                if (o.has("setupComplete")) {
                    webSocket.send(JSONObject().put("clientContent", JSONObject()
                        .put("turns", org.json.JSONArray().put(JSONObject().put("role", "user")
                            .put("parts", org.json.JSONArray().put(JSONObject().put("text", ask)))))
                        .put("turnComplete", true)).toString())
                    return
                }
                val sc = o.optJSONObject("serverContent") ?: return
                sc.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
                    for (i in 0 until parts.length()) {
                        val d = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data").orEmpty()
                        if (d.isNotEmpty()) runCatching {
                            val b = Base64.decode(d, Base64.DEFAULT); pcm.write(b); t.write(b, 0, b.size)
                        }
                    }
                }
                if (sc.optBoolean("turnComplete") && !finished) {
                    finished = true
                    webSocket.close(1000, "ok")
                    val all = pcm.toByteArray()
                    if (all.size > 4000) runCatching { cache.writeBytes(all) }
                    ev("✅ voz $voice: muestra lista (${all.size / 2 / OUT_RATE.toFloat()} s)")
                    done(all.size > 4000)
                }
            }
            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) = onMessage(webSocket, bytes.utf8())
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (!finished && code != 1000) { finished = true; ev("❌ voz $voice: Gemini cerró ($code ${reason.take(160)})"); done(false) }
            }
            override fun onFailure(webSocket: WebSocket, t2: Throwable, response: Response?) {
                if (!finished) { finished = true; ev("❌ voz $voice: ${response?.code ?: ""} ${t2.message ?: t2.javaClass.simpleName}"); done(false) }
            }
        })
    }
}

/**
 * 🔊 (1-ene-2027, entrega 956) EL VOLUMEN DE LA VOZ EN VIVO. Para que el teléfono le quite el eco, esa voz sale en modo «llamada», y ese modo tiene su
 * propia barra de volumen: los botones movían la de multimedia y su voz quedaba siempre igual. Ahora, mientras conversan por el parlante, la barra de
 * llamadas queda quieta arriba y su voz sube y baja con la de multimedia, la misma que usan la nube antigua y la IA local. Si el teléfono mueve la de
 * llamadas (puede pasar con la app minimizada), ese mismo paso se le da a la de multimedia. El modo «llamada» y el quita-eco no cambian.
 */
internal class LiveVolume(private val io: Io, saved: Int = -1, savedBar: Int = -1) {
    interface Io {
        /** ¿Sale por el parlante? Con audífonos manda el teléfono, como siempre. */
        val speaker: Boolean
        /** La barra que manda: multimedia, o (entrega 957) «Asistente de IA» si el teléfono la tiene aparte. */
        val bar: Int
        val barTop: Int
        /** ¿Android deja que la app mueva esa barra? Multimedia sí; «Asistente de IA» no. */
        val movable: Boolean
        val call: Int
        val callTop: Int
        fun setCall(v: Int)
        fun stepBar(up: Boolean)
        fun decibels(v: Int): Float?
        fun gain(g: Float)
        fun keep(level: Int, bar: Int)
    }
    private var pin = -1; private var asked = -1; private var last = -1; private var refused = 0; private var wait = false
    // (957) el nivel elegido con los botones, y cómo estaba la barra en ese momento: si después corres la barra, manda la barra
    private var mine = saved; private var seen = savedBar
    val speaker: Boolean get() = io.speaker
    val ownLevel: Boolean get() = !io.movable

    /** A qué altura está su voz: de 0 a [Io.barTop]. */
    private fun level(): Int {
        val b = io.bar
        if (b != seen) { seen = b; if (mine >= 0) { mine = -1; io.keep(-1, b) } }
        return if (mine >= 0) mine else b
    }
    fun level01(): Float = level().toFloat() / maxOf(io.barTop, 1)

    /** (958) Con el dedo: [f] de 0 a 1. */
    fun put(f: Float) { if (io.movable) return; level(); mine = Math.round(f.coerceIn(0f, 1f) * io.barTop).coerceIn(0, io.barTop); io.keep(mine, seen) }

    fun step(up: Boolean) {
        if (io.movable) { io.stepBar(up); return }
        mine = (level() + (if (up) 1 else -1)).coerceIn(0, io.barTop); io.keep(mine, seen)
    }

    /** Se llama unas 3 veces por segundo mientras conversan, y con cada botón. */
    fun tick() {
        if (!io.speaker) { if (last != -1) { last = -1; io.gain(1f) }; pin = -1; asked = -1; return }
        val c = io.call
        if (wait) { refused = if (c == asked) 0 else refused + 1; wait = false }      // (¿el teléfono hizo caso la vez pasada?)
        // (la barra de llamadas se movió y no fuimos nosotros: ese paso es para su voz)
        if (pin >= 0 && c != pin && c != asked) repeat(minOf(kotlin.math.abs(c - pin), 3)) { step(c > pin) }
        val m = level(); val top = io.barTop
        // (un escalón bajo el máximo, para notar también si la suben; al máximo solo con su voz al máximo)
        val want = if (m >= top) io.callTop else maxOf(io.callTop - 1, 1)
        asked = want
        if (c != want && refused < 5) { io.setCall(want); wait = true }
        pin = io.call                       // (lo que de verdad quedó: si el teléfono no deja moverla, no se pelea con él)
        if (m != last) { last = m; io.gain(gainOf(m, top)) }
    }

    /** Cuánto suena su voz con la barra en [m]: la misma curva del teléfono, para que a igual altura suene parecido a la nube antigua y la local. */
    private fun gainOf(m: Int, top: Int): Float {
        if (m <= 0) return 0f
        if (m >= top) return 1f
        fun under(v: Int): Float { val a = io.decibels(v); val b = io.decibels(top); return if (a != null && b != null) a - b else Float.NaN }
        // (958) la curva sirve si de verdad baja: a media barra, entre 6 y 45 decibeles menos. Si no, una parecida hecha a mano
        val half = under(maxOf(top / 2, 1)); val db = under(m)
        return if (half > -45f && half < -6f && db > -90f && db <= 0f) Math.pow(10.0, db * 0.85 / 20.0).toFloat() else Math.pow(m.toDouble() / top, 2.6).toFloat()
    }
}

/**
 * 💬 (1-ene-2027, entrega 957) ASSISTANT_BAR: la voz de las TRES IA (Gemini Live, nube antigua y local) con la barra «Asistente de IA», la misma de la
 * app oficial de Gemini: así la música y los videos se suben y se bajan sin mover su voz, y al revés. Si el teléfono no tiene esa barra APARTE de
 * multimedia, todo queda con multimedia, igual que antes. ON = false: siempre multimedia.
 */
object AssistantBar {
    const val ON = true
    /** AudioManager.STREAM_ASSISTANT: Android la publicó para las apps en la versión 17; antes existía con este mismo número. */
    const val STREAM = 11
    @Volatile private var known: Boolean? = null

    /** ¿Este teléfono la tiene aparte? Se mira una sola vez (y de nuevo si se actualiza Android). */
    fun use(c: Context): Boolean {
        if (!ON) return false
        known?.let { return it }
        return synchronized(this) { known ?: look(c.applicationContext ?: c).also { known = it } }
    }

    private fun look(c: Context): Boolean {
        val p = c.getSharedPreferences("voz_en_vivo", Context.MODE_PRIVATE); val sys = android.os.Build.FINGERPRINT.hashCode()
        if (p.contains("barra_aparte") && p.getInt("barra_sistema", 0) == sys) return p.getBoolean("barra_aparte", false)
        val r = runCatching { apart(c.getSystemService(Context.AUDIO_SERVICE) as AudioManager) }.getOrNull() ?: return false
        p.edit().putBoolean("barra_aparte", r).putInt("barra_sistema", sys).apply()
        return r
    }

    private fun apart(am: AudioManager): Boolean? {
        if (am.isVolumeFixed) return false
        val music = AudioManager.STREAM_MUSIC; val mt = am.getStreamMaxVolume(music); val at = am.getStreamMaxVolume(STREAM)
        if (mt <= 1 || at <= 0) return false
        val m = am.getStreamVolume(music); val a = am.getStreamVolume(STREAM)
        if (kotlin.math.abs(m.toFloat() / mt - a.toFloat() / at) > 0.75f / minOf(mt, at)) return true      // (están a distinta altura: son dos barras)
        // (a la misma altura: se mueve multimedia un paso y se devuelve, sin mostrar nada; si la otra no la acompaña, son dos)
        val step = maxOf(1, mt / at); val to = if (m >= step) m - step else m + step
        am.setStreamVolume(music, to, 0)
        val moved = am.getStreamVolume(music) != m; val b = am.getStreamVolume(STREAM)
        am.setStreamVolume(music, m, 0)
        return if (moved) b == a else null     // (si el teléfono no dejó mirar, se intenta otra vez más adelante)
    }

    /** Con qué «etiqueta» suena la voz de la nube antigua y la local: de eso depende qué barra la mueve. */
    fun usage(c: Context): Int = if (runCatching { use(c) }.getOrDefault(false)) AudioAttributes.USAGE_ASSISTANT else AudioAttributes.USAGE_MEDIA

    fun note(c: Context): String = runCatching { val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (use(c)) "Asistente de IA, aparte de multimedia (${am.getStreamVolume(STREAM)}/${am.getStreamMaxVolume(STREAM)})" else "multimedia (este teléfono no tiene la de asistente aparte)" }.getOrDefault("no se pudo mirar")
}

