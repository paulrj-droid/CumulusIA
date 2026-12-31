package com.paulrj.cumulusia.ai

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log

/**
 * 👂🎵 (31-dic-2026, entrega 936) EL MISMO OÍDO PARA LAS TRES IA. Con Gemini Live la app abre el micrófono y [MusicSense] oye el sonido
 * completo. Con la IA de la nube y la del teléfono lo abría el reconocedor de voz de Android, que solo entrega el volumen: por eso ahí casi
 * no reconocía la música. Ahora el micrófono lo abre la app y le pasa el sonido al reconocedor (RecognizerIntent.EXTRA_AUDIO_SOURCE, Android 13+):
 * el reconocedor te entiende igual y MusicSense oye todo.
 *
 * 🛟 Con respaldo: si el reconocedor no acepta el sonido, da errores, Android calla el micrófono o no entiende nada, vuelve SOLO a la forma de
 * siempre (el reconocedor abre su micrófono). Si está claro que este teléfono no lo acepta, queda anotado para no volver a probar
 * (hasta que se actualice Android).
 */
object SharedEar {
    private const val TAG = "CumulusOido"
    private const val RATE = 16_000
    private const val CHUNK_MS = 40
    private const val PREFS = "shared_ear"

    /** ¿Hay una escucha en curso? · ¿sigue la conversación por voz? · ¿está hablando la IA? (los pone MainActivity) */
    @Volatile var sessionOpen: () -> Boolean = { false }
    @Volatile var wanted: () -> Boolean = { false }
    @Volatile var aiSpeaking: () -> Boolean = { false }

    /** El micrófono lo tiene la app y MusicSense está oyendo el sonido completo. */
    @Volatile var feeding = false; private set
    /** Esta escucha va con el sonido de la app. */
    @Volatile var piped = false; private set
    @Volatile private var offReason = ""
    @Volatile private var proved = false       // el reconocedor ya entendió palabras con el sonido de la app
    private var fails = 0
    private var deaf = 0
    private var stuckSessions = 0
    @Volatile private var loudMs = 0
    @Volatile private var written = 0L

    private val lock = Any()
    private var sink: ParcelFileDescriptor? = null      // por aquí le mando el sonido
    private var source: ParcelFileDescriptor? = null    // esta punta se la queda el reconocedor
    private var worker: Thread? = null
    private var app: Context? = null
    private val main = Handler(Looper.getMainLooper())

    /** Prepara la escucha que está por empezar. false = que el reconocedor abra su propio micrófono, como siempre. */
    fun open(c: Context, intent: Intent): Boolean {
        app = c.applicationContext
        synchronized(lock) { skipped = false }
        closeSession(); piped = false
        if (Build.VERSION.SDK_INT < 33 || offReason.isNotEmpty()) return false
        val saved = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("bad", null)
        if (saved != null) {
            if (saved.substringBefore('|') == Build.FINGERPRINT) { offReason = saved.substringAfter('|'); return false }
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("bad").apply()
        }
        return try {
            val p = ParcelFileDescriptor.createPipe()
            // (nunca se queda esperando: si el reconocedor no lee, se nota y se vuelve a la forma de siempre)
            Os.fcntlInt(p[1].fileDescriptor, OsConstants.F_SETFL, OsConstants.O_NONBLOCK)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, p[0])
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
            synchronized(lock) { source = p[0]; sink = p[1]; loudMs = 0; written = 0L; if (worker == null) startWorker() }
            piped = true
            true
        } catch (t: Throwable) { Log.w(TAG, "no se pudo preparar", t); failed("no se pudo preparar"); false }
    }

    /** Esta escucha va como siempre (sin avatar en la pantalla no hay baile). */
    fun skip() { skipped = true; closeSession(); piped = false }
    @Volatile private var skipped = false

    /** Ya dijiste tu frase: se le avisa al reconocedor que no viene más sonido, para que la entregue. */
    fun finish() { synchronized(lock) { runCatching { sink?.close() }; sink = null } }

    private fun closeSession() { synchronized(lock) { runCatching { sink?.close() }; runCatching { source?.close() }; sink = null; source = null } }

    /** El reconocedor entendió palabras. */
    fun worked() { if (!piped) return; fails = 0; deaf = 0; if (written > 80_000L) proved = true }   // (más de lo que cabe sin que él lea)

    /** La escucha terminó sin palabras: si oyó voz fuerte y nunca ha entendido nada por aquí, no está sirviendo. */
    fun noWords() { if (piped && !proved && loudMs >= 1_200 && ++deaf >= 3) turnOff("no entendía lo que le hablaban", save = false) }

    /** El reconocedor dio un error o se quedó pegado con el sonido de la app. */
    fun failed(why: String) {
        if (offReason.isNotEmpty()) return
        fails++
        if (fails >= (if (proved) 4 else 2)) turnOff(why, save = !proved)
    }

    private fun turnOff(why: String, save: Boolean) {
        if (offReason.isNotEmpty()) return
        offReason = why
        Log.w(TAG, "vuelve a la forma de siempre: $why")
        if (save) runCatching { app?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)?.edit()?.putString("bad", Build.FINGERPRINT + "|" + why)?.apply() }
        piped = false
        closeSession()
    }

    @SuppressLint("MissingPermission")   // (la conversación por voz ya pidió el permiso)
    private fun startWorker() {
        val t = Thread {
            var rec: AudioRecord? = null
            try {
                val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE / 5 * 2))
                if (rec.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("el micrófono no abrió")
                rec.startRecording()
                val b = ByteArray(RATE * 2 * CHUNK_MS / 1000)
                var idle = 0; var stuck = 0; var mutedMs = 0
                feeding = true
                while (true) {
                    if (synchronized(lock) { (!wanted() || offReason.isNotEmpty() || skipped).also { if (it) { worker = null; runCatching { sink?.close() }; sink = null } } }) break
                    var got = 0
                    while (got < b.size) { val n = rec.read(b, got, b.size - got); if (n <= 0) throw IllegalStateException("el micrófono se cortó ($n)"); got += n }
                    // 🎵 el oído de la música (la voz de la IA no cuenta)
                    val now = SystemClock.uptimeMillis()
                    if (MusicSense.enabled) runCatching { if (aiSpeaking()) MusicSense.pause(now) else MusicSense.pcm(b, now) }
                    if (loud(b)) loudMs += CHUNK_MS
                    // 🗣️ y lo mismo para el reconocedor
                    if (!sessionOpen()) {
                        finish(); stuck = 0
                        idle += CHUNK_MS
                        // (nadie escucha: se suelta el micrófono, salvo que justo haya empezado otra)
                        if (idle >= 1_500 && synchronized(lock) { (sink == null).also { if (it) worker = null } }) break
                        continue
                    }
                    idle = 0
                    var full = false
                    synchronized(lock) {
                        val s = sink
                        if (s != null) try { written += Os.write(s.fileDescriptor, b, 0, b.size); stuck = 0 }
                        catch (e: ErrnoException) {
                            if (e.errno == OsConstants.EAGAIN) { stuck += CHUNK_MS; full = stuck == 1_520 }
                            else { runCatching { s.close() }; sink = null }          // (el reconocedor ya terminó)
                        }
                    }
                    if (full && ++stuckSessions >= 2) main.post { turnOff("el reconocedor no usa el sonido de la app", save = true) }
                    // 🔇 Android se lo dio a otro (al mismo reconocedor, por ejemplo)
                    mutedMs = if (rec.activeRecordingConfiguration?.isClientSilenced == true) mutedMs + CHUNK_MS else 0
                    if (mutedMs >= 2_000) { mutedMs = 0; main.post { failed("Android le quitó el micrófono a la app") } }
                }
            } catch (e: Throwable) {
                Log.w(TAG, "micrófono", e)
                main.post { failed(e.message ?: e.javaClass.simpleName) }
            } finally {
                runCatching { rec?.stop() }; runCatching { rec?.release() }
                synchronized(lock) {
                    if (worker === Thread.currentThread()) { worker = null; runCatching { sink?.close() }; sink = null }
                    if (worker == null) feeding = false
                }
            }
        }
        t.name = "Cumulus-oido"
        worker = t
        t.start()
    }

    private fun loud(b: ByteArray): Boolean {
        var s = 0.0; var i = 0
        while (i + 1 < b.size) { val v = ((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xFF)).toShort().toDouble(); s += v * v; i += 2 }
        return s / (b.size / 2) > 900.0 * 900.0
    }

    fun diagnostics(): String = "👂 Micrófono compartido (nube y teléfono): " + when {
        offReason.isNotEmpty() -> "APAGADO, se usa la forma de siempre ($offReason)"
        feeding -> "prendido" + (if (proved) " · el reconocedor te entiende por aquí" else " · probando")
        else -> "listo (se prende con la conversación por voz)"
    }
}
