package com.paulrj.cumulusia.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

/**
 * 🩺🔊 (2-ene-2027, entrega 972) «PRUEBA DE VOLUMEN» (solo modo desarrollador, solo en español).
 *
 * El señor oye que el volumen de la voz sube y baja solo mientras ella lee, con cualquier voz. Aquí ella lee el MISMO texto por caminos distintos (barra
 * «multimedia» o «Asistente de IA», con y sin el micrófono abierto) para oír en cuáles pasa. Mientras lee, anota cuándo se abre y se cierra el micrófono y si
 * alguna barra de volumen se mueve sola. No cambia nada de la app, salvo la barra que se elija abajo.
 */
class VolumeTest(
    private val act: Activity,
    /** Lee [text] por multimedia o no, con micrófono o no. false = para esa hace falta tener prendida la conversación por voz. */
    private val read: (media: Boolean, mic: Boolean, text: String) -> Boolean,
    private val talking: () -> Boolean,
    private val stop: () -> Unit,
    private val done: () -> Unit,
    private val mediaChosen: () -> Boolean,
    private val choose: (media: Boolean) -> Unit
) {
    private val ui = Handler(Looper.getMainLooper())
    private val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val log = StringBuilder()
    private var out: TextView? = null
    private var t0 = 0L
    private var running = false
    private var opens = 0
    private var micOn = false
    private var moved = 0
    @Volatile private var holding = false

    private val script = "Esta es una lectura de prueba, para escuchar si el volumen se mantiene parejo. " +
        "Primera parte. Hoy amaneció despejado en la ciudad, y se espera una tarde tranquila, con un poco de viento desde la costa. " +
        "Segunda parte. Los vecinos de un barrio antiguo abrieron una biblioteca pequeña, con libros donados por todos, y ya la visitan muchas familias. " +
        "Tercera parte. El próximo fin de semana habrá música en la plaza, comida casera y juegos para los niños. " +
        "Aquí termina la lectura de prueba."

    private val micWatch = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
            val n = configs?.size ?: 0
            if (running && n > 0 && !micOn) { opens++; note("🎙️ se abrió el micrófono") }
            if (running && n == 0 && micOn) note("🎙️ se cerró el micrófono")
            micOn = n > 0
        }
    }

    fun show() {
        val dp = act.resources.displayMetrics.density; val pad = (16 * dp).toInt()
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, pad / 2) }
        box.addView(TextView(act).apply {
            text = "Toque una, escuche la lectura completa y fíjese si el volumen sube y baja solo. Para las que dicen «con micrófono», tenga prendida la conversación por voz."
            textSize = 14f
        })
        fun option(label: String, media: Boolean, mic: Boolean, hold: Boolean = false) = box.addView(Button(act).apply {
            text = label; isAllCaps = false; textSize = 14f
            setOnClickListener { start(label, media, mic, hold) }
        })
        option("1 · Multimedia, con micrófono", media = true, mic = true)
        option("2 · Asistente de IA, con micrófono", media = false, mic = true)
        option("3 · Multimedia, sin micrófono", media = true, mic = false)
        option("4 · Asistente de IA, sin micrófono", media = false, mic = false)
        option("5 · Multimedia, con el micrófono sostenido", media = true, mic = true, hold = true)
        val kept = TextView(act).apply { textSize = 14f; setPadding(0, pad / 2, 0, 0) }
        fun sayKept() { kept.text = "Barra que usan ahora la nube antigua y la IA local: " + (if (mediaChosen()) "multimedia" else "Asistente de IA") }
        sayKept(); box.addView(kept)
        box.addView(Button(act).apply { text = "Cambiar de barra"; isAllCaps = false; textSize = 14f; setOnClickListener { choose(!mediaChosen()); sayKept() } })
        out = TextView(act).apply { textSize = 12f; setTextIsSelectable(true); setPadding(0, pad / 2, 0, 0); text = "Aquí aparece lo que pasó en cada lectura." }
        box.addView(out)
        am.registerAudioRecordingCallback(micWatch, ui)
        AlertDialog.Builder(act).setTitle("🩺 Prueba de volumen").setView(ScrollView(act).apply { addView(box) })
            .setPositiveButton("Cerrar", null)
            .setOnDismissListener {
                if (running) { stop(); end() }
                runCatching { am.unregisterAudioRecordingCallback(micWatch) }
                ui.removeCallbacksAndMessages(null)
            }.show()
    }

    private fun start(label: String, media: Boolean, mic: Boolean, hold: Boolean) {
        if (running) { stop(); end() }
        note("", raw = true); note("▶ $label", raw = true)
        t0 = SystemClock.uptimeMillis(); opens = 0; moved = 0; running = true
        micOn = runCatching { am.activeRecordingConfigurations.isNotEmpty() }.getOrDefault(false)
        if (hold) holdMic()
        if (!read(media, mic, script)) { running = false; holding = false; note("Prenda primero la conversación por voz y vuelva a tocarla.", raw = true); return }
        watch(volumes(), heard = false)
    }

    private fun volumes() = listOf(AudioManager.STREAM_MUSIC, 11, AudioManager.STREAM_VOICE_CALL).map { s -> runCatching { am.getStreamVolume(s) }.getOrDefault(-1) } + am.mode

    /** Diez veces por segundo: ¿se movió alguna barra?, ¿terminó de leer? */
    private fun watch(before: List<Int>, heard: Boolean) {
        ui.postDelayed({
            if (!running) return@postDelayed
            val now = volumes(); val names = listOf("multimedia", "Asistente de IA", "llamadas", "modo del sonido")
            for (i in now.indices) if (now[i] != before[i]) { moved++; note("🔊 ${names[i]}: ${before[i]} → ${now[i]}") }
            val talks = talking(); val late = SystemClock.uptimeMillis() - t0
            if ((heard && !talks) || late > 90_000L || (!heard && late > 15_000L)) { end(); return@postDelayed }
            watch(now, heard || talks)
        }, 100L)
    }

    private fun end() {
        if (!running) return
        note("Terminó. El micrófono se abrió $opens veces; las barras se movieron $moved veces.")
        running = false; holding = false
        done()
    }

    /** (5) Deja el micrófono abierto de corrido mientras lee, sin guardar nada: si así no sube y baja, lo que mueve el volumen es abrirlo y cerrarlo. */
    @SuppressLint("MissingPermission")
    private fun holdMic() {
        holding = true
        Thread({
            var rec: AudioRecord? = null
            try {
                val size = maxOf(AudioRecord.getMinBufferSize(16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), 6_400)
                val r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
                rec = r
                if (r.state != AudioRecord.STATE_INITIALIZED) { ui.post { note("No se pudo sostener el micrófono.") }; return@Thread }
                r.startRecording()
                val trash = ShortArray(1_600)
                while (holding) if (r.read(trash, 0, trash.size) < 0) break
            } catch (e: Throwable) {
                ui.post { note("No se pudo sostener el micrófono: ${e.javaClass.simpleName}") }
            } finally {
                runCatching { rec?.stop() }; runCatching { rec?.release() }
            }
        }, "prueba-volumen").start()
    }

    private fun note(s: String, raw: Boolean = false) {
        val at = if (raw) "" else String.format(Locale.US, "%.1f s  ", (SystemClock.uptimeMillis() - t0) / 1000.0)
        log.append(at).append(s).append('\n')
        out?.text = log.toString().trim()
    }
}
