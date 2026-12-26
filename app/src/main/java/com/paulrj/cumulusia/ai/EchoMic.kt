package com.paulrj.cumulusia.ai

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * 🎧 (25-dic-2026, entrega 841) MICRÓFONO CON CANCELACIÓN DE ECO para el voz a voz (nube antigua e IA local).
 *
 * El teléfono sabe qué está sonando por el parlante y lo RESTA de lo que oye el micrófono: queda casi solo tu voz, sea cual
 * sea la voz de la IA (ElevenLabs, .onnx o Android). Ese audio limpio se le entrega al reconocedor de voz de Android por
 * EXTRA_AUDIO_SOURCE. Si el reconocedor del teléfono no lo acepta, se avisa ([onRejected]) y la app vuelve al de siempre.
 * No usa el modo «llamada», así que no cambia el volumen ni por dónde suena la voz. No graba ni guarda nada.
 */
object EchoMic {
    const val RATE = 16000
    private const val CHUNK = RATE / 25 * 2          // 40 ms
    private const val REJECT_MS = 2500L              // sin leer nada este rato = no lo acepta
    private const val LINGER_MS = 1500L              // entre una escucha y otra sigue abierto (no se pierden palabras)
    private const val F_SETPIPE_SZ = 1031

    /** [loud] = suena una voz (con la IA callada) · [reading] = el reconocedor sí está leyendo el audio. */
    @Volatile var onLevel: ((loud: Boolean, reading: Boolean) -> Unit)? = null
    @Volatile var onRejected: (() -> Unit)? = null
    @Volatile var aiTalking: () -> Boolean = { false }

    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    @Volatile private var generation = 0
    @Volatile private var running = false
    private var sink: ParcelFileDescriptor? = null
    private var source: ParcelFileDescriptor? = null
    private var capacity = 65536
    private var written = 0L
    private var blockedSince = 0L
    private var rejectedSent = false
    private var idleSince = 0L
    private val queue = ArrayDeque<ByteArray>()      // esperando que el reconocedor lea
    private val between = ArrayDeque<ByteArray>()    // lo que sonó entre una escucha y la siguiente

    @Volatile private var floor = 200.0              // el silencio de la pieza
    private var aiMs = 0L; private var aiSum = 0.0
    private var lastPost = 0L

    /** Milisegundos seguidos de voz de la IA sin que se colara ninguna palabra suya (lo reinicia la app si se cuela). */
    @Volatile var cleanMs = 0L
    /** Cuánto sonó tu voz en esta escucha. */
    @Volatile var voicedMs = 0L; private set
    /** 🩺 (842) Cuánto llegó en silencio ABSOLUTO (ceros): otro programa tiene el micrófono (por ejemplo, la grabadora de pantalla). */
    @Volatile var zeroMs = 0L; private set
    /**
     * 🔇 (26-dic-2026, entrega 844) Milisegundos SEGUIDOS en que Android dice que otra app nos dejó sin micrófono. El silencio en
     * cero NO es una falla: la cancelación de eco lo deja así cuando nadie habla o cuando habla la IA (en la 843 se contaba como
     * «mudo» y se apagaba sola).
     */
    @Volatile var silencedMs = 0L; private set
    /** Milisegundos SEGUIDOS en cero con la IA callada, sin que haya sonado NADA desde que se abrió el micrófono. */
    @Volatile var deadMs = 0L; private set
    private var heardSomething = false   // (desde que se abrió el micrófono)
    /** El sonido más fuerte de esta escucha (0-32767). */
    @Volatile var peak = 0; private set
    fun writtenMs(): Long = synchronized(lock) { written / (RATE * 2 / 1000) }

    // 🔊 (26-dic-2026, entrega 843) VOLUMEN AUTOMÁTICO: con cancelación de eco, en varios teléfonos tu voz llega muy bajita y el
    //    reconocedor no oye nada. Se mide tu voz y se sube justo lo necesario (hasta 12 veces); si llega bien, no se toca.
    //    AUTO_GAIN = false: como la 842.
    private const val AUTO_GAIN = true
    private const val VOICE_TARGET = 3000.0
    private const val MAX_GAIN = 12.0
    /** Cuánto se está subiendo tu voz (se recuerda entre una escucha y otra). */
    @Volatile var gain = 1.0; private set
    private var gainSeen = 0

    private fun learnGain(level: Double) {
        val want = (VOICE_TARGET / level.coerceAtLeast(1.0)).coerceIn(1.0, MAX_GAIN)
        // (los primeros pedacitos de voz ajustan rápido; después, suave. Para bajar, siempre rápido: no satura)
        val step = if (want < gain) 0.4 else if (gainSeen < 8) 0.5 else 0.06
        gainSeen++
        gain += (want - gain) * step
    }

    private fun louder(b: ByteArray): ByteArray {
        val g = gain
        if (!AUTO_GAIN || g < 1.05) return b
        var i = 0
        while (i + 1 < b.size) {
            val v = (((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xff)) * g).toInt().coerceIn(-32000, 32000)
            b[i] = v.toByte(); b[i + 1] = (v shr 8).toByte(); i += 2
        }
        return b
    }

    /** ¿El reconocedor de verdad leyó el audio de esta escucha? (más de lo que cabe esperando en la tubería) */
    fun wasRead(): Boolean = synchronized(lock) { written > capacity }
    /** Cuánto lleva esta escucha. */
    fun sessionMs(): Long = synchronized(lock) { if (openedAt == 0L) 0L else SystemClock.elapsedRealtime() - openedAt }
    private var openedAt = 0L

    fun isSupported(): Boolean = runCatching { AcousticEchoCanceler.isAvailable() }.getOrDefault(false)

    /** Abre el micrófono (si hace falta) y entrega el audio limpio para UNA escucha. null = no se pudo. */
    fun openSession(): ParcelFileDescriptor? {
        synchronized(lock) {
            if (!running && !start()) return null
            closeSession()
            return try {
                val p = ParcelFileDescriptor.createPipe()
                val w = p[1]
                Os.fcntlInt(w.fileDescriptor, OsConstants.F_SETFL, OsConstants.O_NONBLOCK)
                capacity = runCatching { Os.fcntlInt(w.fileDescriptor, F_SETPIPE_SZ, 16384) }.getOrDefault(65536).let { if (it in 4096..65536) it else 65536 }
                source = p[0]; sink = w
                written = 0L; blockedSince = 0L; rejectedSent = false; voicedMs = 0L; zeroMs = 0L; silencedMs = 0L; peak = 0; idleSince = 0L; openedAt = SystemClock.elapsedRealtime()
                queue.clear(); queue.addAll(between); between.clear()
                p[0]
            } catch (t: Throwable) { closeSession(); null }
        }
    }

    /** El reconocedor ya recibió su punta del audio: la nuestra se cierra. */
    fun handedOver() = synchronized(lock) { runCatching { source?.close() }; source = null }

    /** Terminó tu frase: se le avisa al reconocedor que no hay más audio. */
    fun endSession() = synchronized(lock) { flush(); closeSession(); if (idleSince == 0L) idleSince = SystemClock.elapsedRealtime() }

    private fun closeSession() {
        runCatching { sink?.close() }; sink = null
        runCatching { source?.close() }; source = null
        queue.clear()
    }

    /** Suelta el micrófono del todo. */
    fun stop() {
        generation++
        running = false
        synchronized(lock) { closeSession(); between.clear() }
    }

    @SuppressLint("MissingPermission")
    private fun start(): Boolean {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = runCatching {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                .setBufferSizeInBytes(maxOf(min, CHUNK * 8))
                .setPrivacySensitive(false)
                .build()
        }.getOrNull() ?: return false
        if (rec.state != AudioRecord.STATE_INITIALIZED) { runCatching { rec.release() }; return false }
        val aec = runCatching { AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull()
        val ns = runCatching { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } else null }.getOrNull()
        val ok = runCatching { rec.startRecording(); rec.recordingState == AudioRecord.RECORDSTATE_RECORDING }.getOrDefault(false)
        if (!ok) { runCatching { aec?.release() }; runCatching { ns?.release() }; runCatching { rec.release() }; return false }
        val gen = ++generation
        running = true
        cleanMs = 0L; aiMs = 0L; aiSum = 0.0; floor = 200.0; deadMs = 0L; heardSomething = false
        synchronized(lock) { between.clear(); idleSince = 0L }
        Thread {
            val buf = ByteArray(CHUNK)
            var bad = 0
            var count = 0
            while (running && gen == generation) {
                var got = 0
                while (got < CHUNK && gen == generation) {
                    val n = rec.read(buf, got, CHUNK - got)
                    if (n <= 0) break
                    got += n
                }
                if (got < CHUNK) { if (++bad > 25) break; SystemClock.sleep(20L); continue }
                bad = 0
                if (++count % 5 == 0) {   // (cada 0,2 s)
                    val taken = runCatching { rec.activeRecordingConfiguration?.isClientSilenced == true }.getOrDefault(false)
                    silencedMs = if (taken) silencedMs + 200L else 0L
                }
                if (!onChunk(buf.copyOf(), gen)) break
            }
            runCatching { rec.stop() }
            runCatching { aec?.release() }; runCatching { ns?.release() }
            runCatching { rec.release() }
            if (gen == generation) { running = false; synchronized(lock) { closeSession(); between.clear() } }
        }.apply { name = "EchoMic"; start() }
        return true
    }

    /** Un pedacito de 40 ms. false = hay que cerrar el micrófono. */
    private fun onChunk(c: ByteArray, gen: Int): Boolean {
        val now = SystemClock.elapsedRealtime()
        val level = rms(c)
        val ai = runCatching { aiTalking() }.getOrDefault(false)
        var loud = false
        if (level < 1.0) zeroMs += 40
        if (level > peak) peak = level.toInt()
        if (level >= 1.0) heardSomething = true
        if (heardSomething) deadMs = 0L else if (!ai) deadMs += 40
        if (ai) { aiMs += 40; aiSum += level; cleanMs += 40 }
        else {
            floor = if (level < floor) floor * 0.9 + level * 0.1 else minOf(floor * 1.002, 1500.0)
            floor = floor.coerceAtLeast(30.0)
            loud = level > maxOf(if (AUTO_GAIN) 120.0 else 350.0, floor * 3)
            if (loud) voicedMs += 40
            if (loud) learnGain(level)
        }
        louder(c)   // (se mide antes y se sube después)
        var reject = false
        var reading = false
        synchronized(lock) {
            if (gen != generation) return false
            if (sink != null) {
                queue.addLast(c)
                while (queue.size > 75) queue.removeFirst()      // (3 s como máximo)
                flush()
                reading = written > capacity || blockedSince == 0L
                if (!rejectedSent && written <= capacity && blockedSince > 0L && now - blockedSince > REJECT_MS) { rejectedSent = true; reject = true }
            } else {
                between.addLast(c)
                while (between.size > 20) between.removeFirst()  // (0,8 s)
                if (idleSince > 0L && now - idleSince > LINGER_MS) { running = false; return false }
            }
        }
        if (reject) main.post { onRejected?.invoke() }
        if (now - lastPost >= 80L || loud) { lastPost = now; main.post { onLevel?.invoke(loud, reading) } }
        return true
    }

    private fun flush() {
        val w = sink ?: return
        while (queue.isNotEmpty()) {
            val c = queue.first()
            try {
                val n = Os.write(w.fileDescriptor, c, 0, c.size)
                if (n <= 0) return
                written += n
                blockedSince = 0L
                queue.removeFirst()
                if (n < c.size) queue.addFirst(c.copyOfRange(n, c.size))
            } catch (e: ErrnoException) {
                if (e.errno == OsConstants.EAGAIN) { if (blockedSince == 0L) blockedSince = SystemClock.elapsedRealtime() }
                else { runCatching { sink?.close() }; sink = null; queue.clear(); idleSince = SystemClock.elapsedRealtime() }   // (el reconocedor cerró su punta: terminó)
                return
            } catch (t: Throwable) { return }
        }
    }

    private fun rms(b: ByteArray): Double {
        var sum = 0.0; var i = 0
        while (i + 1 < b.size) { val v = ((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xff)).toDouble(); sum += v * v; i += 2 }
        return sqrt(sum / (b.size / 2))
    }

    /** Para la ventana de actividad: cuánto de la voz de la IA se cuela por el micrófono. */
    fun report(): String {
        if (aiMs < 1000L) return "Aún no la mido (falta que hable un poco)"
        val db = 20 * log10((aiSum / (aiMs / 40)).coerceAtLeast(1.0) / floor.coerceAtLeast(1.0))
        val how = when { db < 6 -> "casi nada: muy limpio"; db < 14 -> "un poco"; else -> "bastante: este teléfono cancela poco" }
        return "Su propia voz se cuela: $how (${db.toInt()} dB sobre el silencio) · ${cleanMs / 1000} s hablando sin colarse palabras"
    }
}
