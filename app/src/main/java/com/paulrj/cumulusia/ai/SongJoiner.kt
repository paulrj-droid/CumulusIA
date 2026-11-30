package com.paulrj.cumulusia.ai

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.util.Log
import java.io.File
import java.nio.ByteOrder

/**
 * 🎵 (30-nov-2026) UNIR CANCIONES: varias canciones (MP3, M4A, AAC, WAV, FLAC, OGG, OPUS…) → UNA sola, pegadas una detrás
 * de otra (sin fundido), en el orden en que las mandaste.
 * Todas quedan con la misma calidad: 44.100 Hz, estéreo. Se lee y se escribe de a poco (no llena la memoria).
 * (Es aparte de la unión de videos: no la toca.)
 */
object SongJoiner {
    private const val TAG = "SongJoiner"
    const val RATE = 44100
    const val CHANNELS = 2

    /**
     * ✂️ (30-nov-2026) A pedido: sin pausa entre canciones. Se quita el silencio del COMIENZO y del FINAL de cada canción
     * (lo que queda bajo ~ -54 dB: el silencio que traen los archivos y el relleno del formato), así la siguiente suena
     * justo cuando termina la anterior. Los silencios en MEDIO de la canción no se tocan. false = como antes.
     */
    var TRIM_SILENCE = true
    private const val QUIET = 64            // (≈ -54 dB: bajo esto se considera silencio)
    private const val MAX_HOLD = RATE * 10  // (un silencio de más de 10 s al final se deja tal cual)

    /** Lo que recibe el sonido ya unido: PCM 16 bits estéreo intercalado. */
    fun interface Sink { fun write(pcm: ShortArray, frames: Int) }

    /** Duración de una canción en microsegundos (0 si no se sabe). */
    fun durationUs(f: File): Long = runCatching {
        val r = MediaMetadataRetriever()
        try { r.setDataSource(f.absolutePath); (r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000L }
        finally { runCatching { r.release() } }
    }.getOrDefault(0L)

    /** ¿Se puede leer esta canción? (tiene sonido que el teléfono sabe abrir) */
    fun readable(f: File): Boolean = runCatching {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(f.absolutePath)
            (0 until ex.trackCount).any { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }
        } finally { ex.release() }
    }.getOrDefault(false)

    /**
     * Une [songs] en orden y entrega todo el sonido a [sink]. [onProgress] va de 0 a 100.
     * Devuelve los segundos totales.
     */
    fun join(songs: List<File>, sink: Sink, onProgress: (Int) -> Unit): Long {
        val durs = songs.map { durationUs(it) }
        val total = durs.sum().coerceAtLeast(1L)
        var doneUs = 0L
        var frames = 0L
        for ((i, f) in songs.withIndex()) {
            val trim = if (TRIM_SILENCE) Trimmer(sink) else null
            frames += decodeOne(f, trim ?: sink) { posUs -> onProgress((((doneUs + posUs.coerceIn(0L, durs[i])) * 100) / total).toInt().coerceIn(0, 99)) }
            if (trim != null) frames -= trim.finish()
            doneUs += durs[i]
        }
        onProgress(100)
        return frames / RATE
    }

    /** Lee una canción, la deja en 44.100 Hz estéreo y la manda a [sink]. Devuelve los cuadros escritos. */
    private fun decodeOne(f: File, sink: Sink, onPos: (Long) -> Unit): Long {
        val ex = MediaExtractor()
        ex.setDataSource(f.absolutePath)
        val ti = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }
            ?: run { ex.release(); throw IllegalStateException("sin sonido: ${f.name}") }
        ex.selectTrack(ti)
        val inFmt = ex.getTrackFormat(ti)
        val mime = inFmt.getString(MediaFormat.KEY_MIME)!!
        var srcRate = runCatching { inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(RATE)
        var srcCh = runCatching { inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2)
        var floatPcm = false
        val dec = MediaCodec.createDecoderByType(mime)
        var written = 0L
        try {
            dec.configure(inFmt, null, null, 0); dec.start()
            val info = MediaCodec.BufferInfo()
            var inEos = false
            var rs = Resampler(srcRate, RATE)
            var lastPos = -1L
            while (true) {
                if (!inEos) {
                    val ii = dec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val ib = dec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(ib, 0)
                        if (n < 0) { dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inEos = true }
                        else { dec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val oi = dec.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = dec.outputFormat
                    srcRate = runCatching { of.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(srcRate)
                    srcCh = runCatching { of.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(srcCh)
                    floatPcm = runCatching { of.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT }.getOrDefault(false)
                    rs = Resampler(srcRate, RATE)
                } else if (oi >= 0) {
                    if (info.size > 0) {
                        val ob = dec.getOutputBuffer(oi)!!
                        ob.position(info.offset); ob.limit(info.offset + info.size)
                        ob.order(ByteOrder.nativeOrder())
                        val ch = srcCh.coerceAtLeast(1)
                        val inFrames: Int
                        val stereo: ShortArray
                        if (floatPcm) {
                            val fb = ob.asFloatBuffer(); inFrames = fb.remaining() / ch
                            stereo = ShortArray(inFrames * 2)
                            for (k in 0 until inFrames) {
                                val l = fb.get(k * ch); val r = if (ch > 1) fb.get(k * ch + 1) else l
                                stereo[k * 2] = (l.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                                stereo[k * 2 + 1] = (r.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                            }
                        } else {
                            val sb = ob.asShortBuffer(); inFrames = sb.remaining() / ch
                            stereo = ShortArray(inFrames * 2)
                            for (k in 0 until inFrames) {
                                val l = sb.get(k * ch); val r = if (ch > 1) sb.get(k * ch + 1) else l
                                stereo[k * 2] = l; stereo[k * 2 + 1] = r
                            }
                        }
                        val (outPcm, outFrames) = rs.process(stereo, inFrames)
                        if (outFrames > 0) { sink.write(outPcm, outFrames); written += outFrames }
                        val pos = info.presentationTimeUs
                        if (pos - lastPos > 500_000) { lastPos = pos; onPos(pos) }
                    }
                    dec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            runCatching { dec.stop() }; runCatching { dec.release() }; runCatching { ex.release() }
        }
        Log.d(TAG, "«${f.name}»: ${written / RATE} s")
        return written
    }

    /**
     * ✂️ Quita el silencio del comienzo (no deja pasar nada hasta que suena algo) y del final (lo silencioso se guarda
     * aparte y solo se escribe si después vuelve a sonar algo; lo que queda guardado al terminar, se bota).
     */
    private class Trimmer(private val out: Sink) : Sink {
        private var started = false
        private var hold = ShortArray(0); private var held = 0
        var dropped = 0L; private set

        private fun loud(pcm: ShortArray, k: Int) = kotlin.math.abs(pcm[k * 2].toInt()) > QUIET || kotlin.math.abs(pcm[k * 2 + 1].toInt()) > QUIET

        override fun write(pcm: ShortArray, frames: Int) {
            var from = 0
            if (!started) {
                while (from < frames && !loud(pcm, from)) from++
                dropped += from
                if (from >= frames) return
                started = true
            }
            // último cuadro que suena en este pedazo
            var last = frames - 1
            while (last >= from && !loud(pcm, last)) last--
            if (last < from) { keep(pcm, from, frames); return }   // todo el pedazo es silencio: se guarda
            flushHold()
            out.write(slice(pcm, from, last + 1), last + 1 - from)
            keep(pcm, last + 1, frames)
        }

        private fun slice(pcm: ShortArray, a: Int, b: Int): ShortArray = if (a == 0) pcm else pcm.copyOfRange(a * 2, b * 2)

        private fun keep(pcm: ShortArray, a: Int, b: Int) {
            val n = b - a; if (n <= 0) return
            if (held + n > MAX_HOLD) { flushHold(); out.write(slice(pcm, a, b), n); return }   // silencio largo: se deja
            if (hold.size < (held + n) * 2) hold = hold.copyOf(maxOf((held + n) * 2, hold.size * 2))
            System.arraycopy(pcm, a * 2, hold, held * 2, n * 2); held += n
        }

        private fun flushHold() { if (held > 0) { out.write(hold.copyOf(held * 2), held); held = 0 } }

        /** Termina la canción: el silencio del final no se escribe. Devuelve los cuadros quitados (comienzo + final). */
        fun finish(): Long { dropped += held; held = 0; return dropped }
    }

    /** Cambia la frecuencia (por ejemplo 48.000 → 44.100 Hz) de a pedazos, sin cortes entre pedazos (interpolación lineal). */
    private class Resampler(inRate: Int, private val outRate: Int) {
        private val same = inRate == outRate
        private val step = inRate.toDouble() / outRate
        private var pos = 0.0
        private var haveLast = false
        private var lastL: Short = 0; private var lastR: Short = 0

        fun process(stereo: ShortArray, frames: Int): Pair<ShortArray, Int> {
            if (same || frames == 0) return stereo to frames
            // Se antepone el último cuadro del pedazo anterior (índice 0) para interpolar sin saltos
            val off = if (haveLast) 1 else 0
            val n = frames + off
            fun l(i: Int): Int = if (off == 1 && i == 0) lastL.toInt() else stereo[(i - off) * 2].toInt()
            fun r(i: Int): Int = if (off == 1 && i == 0) lastR.toInt() else stereo[(i - off) * 2 + 1].toInt()
            val cap = ((n - pos) / step).toInt() + 2
            val out = ShortArray(cap * 2)
            var o = 0
            while (true) {
                val i = pos.toInt()
                if (i + 1 >= n) break
                val fr = pos - i
                out[o * 2] = (l(i) + (l(i + 1) - l(i)) * fr).toInt().toShort()
                out[o * 2 + 1] = (r(i) + (r(i + 1) - r(i)) * fr).toInt().toShort()
                o++
                if (o >= cap) break
                pos += step
            }
            // El último cuadro pasa al siguiente pedazo
            lastL = stereo[(frames - 1) * 2]; lastR = stereo[(frames - 1) * 2 + 1]; haveLast = true
            pos -= (n - 1)
            if (pos < 0) pos = 0.0
            return out to o
        }
    }
}
