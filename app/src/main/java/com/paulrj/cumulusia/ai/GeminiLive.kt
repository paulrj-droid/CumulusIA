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
    /** 🔇 LIVE_ECHO_GUARD: mientras Gemini habla, el micrófono solo le manda tu voz si hablas FUERTE (para interrumpirla);
     *  así no se escucha a sí misma por el parlante y no se corta sola. false: le manda todo lo que oye el micrófono. */
    const val LIVE_ECHO_GUARD = true
    private const val ECHO_GUARD_RMS = 2200.0

    enum class State { CONNECTING, LISTENING, SPEAKING, ENDED, ERROR }

    interface Listener {
        fun onState(state: State, detail: String?)
        /** Al terminar cada respuesta: lo que dijiste tú y lo que contestó Gemini (puede venir vacío). */
        fun onTurn(userText: String, aiText: String)
    }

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
    @Volatile private var setupDone = false
    @Volatile private var generation = 0
    private val main = Handler(Looper.getMainLooper())
    private val userBuf = StringBuilder()
    private val aiBuf = StringBuilder()
    private var oldMode = AudioManager.MODE_NORMAL
    private var oldSource = 0
    private val events = ArrayDeque<String>()

    private fun ev(s: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
        synchronized(events) { events.addLast("$t  $s"); while (events.size > 60) events.removeFirst() }
    }

    fun diagnostics(): String = "🎙️ Voz en vivo (Gemini Live)\nModelo: $MODEL\nAhora: " +
        (if (active) (if (setupDone) "conectada" else "conectando…") else "apagada") +
        "\nParlante (LIVE_SPEAKER): " + (if (LIVE_SPEAKER) "sí" else "no") +
        " · Anti-eco (LIVE_ECHO_GUARD): " + (if (LIVE_ECHO_GUARD) "sí" else "no") +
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
        val req = Request.Builder().url(WS_URL + apiKey).build()
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (gen != generation) return
                ev("🔌 conectado: mando la configuración")
                val setup = JSONObject().put("setup", JSONObject()
                    .put("model", "models/$MODEL")
                    .put("generationConfig", JSONObject().put("responseModalities", org.json.JSONArray().put("AUDIO")))
                    .put("systemInstruction", JSONObject().put("parts", org.json.JSONArray().put(JSONObject().put("text", systemText))))
                    .put("inputAudioTranscription", JSONObject())
                    .put("outputAudioTranscription", JSONObject()))
                webSocket.send(setup.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) { if (gen == generation) handle(text) }
            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) { if (gen == generation) handle(bytes.utf8()) }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (gen != generation) return
                ev("🔚 Gemini cerró la conexión ($code ${reason.take(160)})")
                val bad = code != 1000
                stop(if (bad) State.ERROR else State.ENDED, if (bad) "$code ${reason.take(200)}" else null)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (gen != generation) return
                val det = (response?.code?.let { "HTTP $it " } ?: "") + (t.message ?: t.javaClass.simpleName)
                ev("❌ falló la conexión: $det")
                stop(State.ERROR, det)
            }
        })
    }

    /** Lo que llega de Gemini. */
    private fun handle(text: String) {
        val o = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (o.has("setupComplete")) {
            setupDone = true
            ev("✅ listo: te escucha")
            startAudio()
            post { listener?.onState(State.LISTENING, null) }
            return
        }
        o.optJSONObject("goAway")?.let { ev("⏳ Gemini avisa que va a cortar pronto (${it.optString("timeLeft")})") }
        val sc = o.optJSONObject("serverContent") ?: return
        if (sc.optBoolean("interrupted")) {
            ev("✋ la interrumpiste: se corta su voz")
            flushPlayback()
        }
        sc.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let { synchronized(userBuf) { userBuf.append(it) } }
        sc.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }?.let { synchronized(userBuf) { aiBuf.append(it) } }
        sc.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
            for (i in 0 until parts.length()) {
                val data = parts.optJSONObject(i)?.optJSONObject("inlineData")?.optString("data").orEmpty()
                if (data.isNotEmpty()) runCatching { playQ.offer(Base64.decode(data, Base64.DEFAULT)) }
            }
        }
        if (sc.optBoolean("turnComplete")) {
            val (u, a) = synchronized(userBuf) {
                val p = userBuf.toString().trim() to aiBuf.toString().trim()
                userBuf.setLength(0); aiBuf.setLength(0); p
            }
            ev("💬 terminó la respuesta (tú: ${u.length} letras · Gemini: ${a.length} letras)")
            if (u.isNotEmpty() || a.isNotEmpty()) post { listener?.onTurn(u, a) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudio() {
        val ctx = appCtx ?: return
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // 🔊 modo «llamada» (así el teléfono quita el eco de su propia voz) pero por el parlante, salvo con audífonos
        runCatching {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (LIVE_SPEAKER) {
                val devs = am.availableCommunicationDevices
                val headset = devs.firstOrNull { it.type in setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET) }
                val target = headset ?: devs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                if (target != null) am.setCommunicationDevice(target)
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
        val gen = generation
        playThread = Thread {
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
                runCatching { t.write(buf, 0, buf.size) }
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
            runCatching { rec.startRecording() }
            while (active && gen == generation) {
                var got = 0
                while (got < chunk.size && active) {
                    val n = rec.read(chunk, got, chunk.size - got)
                    if (n <= 0) break
                    got += n
                }
                if (got < chunk.size) continue
                val level = rms(chunk, 0, chunk.size)
                val aiTalking = SystemClock.uptimeMillis() < playEndAt
                if (!aiTalking && level > 900) AvatarVoice.userTalkAt = SystemClock.uptimeMillis()   // 👂 el avatar te escucha
                // 🔇 (LIVE_ECHO_GUARD) mientras habla Gemini, solo pasa tu voz si es fuerte (para interrumpirla)
                val send = if (LIVE_ECHO_GUARD && aiTalking && level < ECHO_GUARD_RMS) silence else chunk
                val msg = "{\"realtimeInput\":{\"audio\":{\"data\":\"" + Base64.encodeToString(send, Base64.NO_WRAP) +
                    "\",\"mimeType\":\"audio/pcm;rate=$IN_RATE\"}}}"
                if (ws?.send(msg) != true) break
            }
            runCatching { rec.stop() }; runCatching { rec.release() }
        }.apply { name = "GeminiLive-mic"; start() }
        // 👄 «está hablando» para el avatar (y los colores de escuchar)
        main.post(speakTick)
    }

    private val speakTick = object : Runnable {
        override fun run() {
            if (!active) return
            val talking = SystemClock.uptimeMillis() < playEndAt + 150L
            AvatarVoice.speaking = talking
            AvatarVoice.listening = !talking && setupDone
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
        playQ.clear()
        runCatching { track?.pause(); track?.flush(); track?.play() }
        playEndAt = 0L
        AvatarVoice.clear()
    }

    /** Apaga la conversación. [why] = cómo terminó (para avisar), null = la apagaste tú. */
    fun stop(why: State?, detail: String? = null) {
        if (!active && ws == null) return
        val wasActive = active
        active = false; setupDone = false
        generation++
        runCatching { ws?.close(1000, "bye") }; ws = null
        playQ.clear()
        runCatching { track?.pause(); track?.flush(); track?.release() }; track = null
        micThread = null; playThread = null
        main.removeCallbacks(speakTick)
        AvatarVoice.speaking = false; AvatarVoice.listening = false; AvatarVoice.clear()
        if (wasActive) AvatarVoice.source = oldSource
        appCtx?.let { c ->
            runCatching {
                val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.clearCommunicationDevice(); am.mode = oldMode
            }
        }
        ev(when (why) { null -> "⏹️ la apagaste"; State.ERROR -> "❌ terminó con error: ${detail.orEmpty().take(200)}"; else -> "🔚 terminó" })
        val l = listener
        if (wasActive && why != null) post { l?.onState(why, detail) }
    }

    private fun post(r: () -> Unit) = main.post { runCatching(r) }
}
