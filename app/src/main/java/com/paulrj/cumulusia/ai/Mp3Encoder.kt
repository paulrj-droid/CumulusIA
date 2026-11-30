package com.paulrj.cumulusia.ai

import android.util.Log

/**
 * 🎵 (30-nov-2026) CODIFICADOR MP3 con LAME (librería aparte: libcumulus_lame.so, licencia LGPL).
 * Si la librería no vino en la app (no se pudo bajar LAME al compilar), [available] es false y la app usa M4A.
 */
object Mp3Encoder {
    private const val TAG = "Mp3Encoder"

    val available: Boolean by lazy {
        runCatching { System.loadLibrary("cumulus_lame"); true }
            .onFailure { Log.w(TAG, "MP3: no está libcumulus_lame.so (se usará M4A)", it) }
            .getOrDefault(false)
    }

    private external fun nativeInit(rate: Int, channels: Int, kbps: Int, quality: Int): Long
    private external fun nativeEncode(h: Long, pcm: ShortArray, frames: Int, channels: Int, out: ByteArray): Int
    private external fun nativeFlush(h: Long, out: ByteArray): Int
    private external fun nativeClose(h: Long)

    /** Un MP3 que se va escribiendo de a poco en [out] (no guarda toda la canción en la memoria). */
    class Writer(private val out: java.io.OutputStream, private val rate: Int, private val channels: Int, kbps: Int = 192, quality: Int = 5) : AutoCloseable {
        private val h: Long = nativeInit(rate, channels, kbps, quality).also { if (it == 0L) throw IllegalStateException("LAME no se pudo iniciar") }
        private var buf = ByteArray(16384)
        private var closed = false

        /** [frames] muestras por canal, intercaladas (izq, der, izq, der…). */
        fun write(pcm: ShortArray, frames: Int) {
            if (frames <= 0) return
            val need = (frames * 5 / 4) + 7200
            if (buf.size < need) buf = ByteArray(need)
            val n = nativeEncode(h, pcm, frames, channels, buf)
            if (n < 0) throw java.io.IOException("LAME error $n")
            if (n > 0) out.write(buf, 0, n)
        }

        override fun close() {
            if (closed) return
            closed = true
            try {
                if (buf.size < 7200) buf = ByteArray(7200)
                val n = nativeFlush(h, buf)
                if (n > 0) out.write(buf, 0, n)
            } finally { nativeClose(h) }
        }
    }
}
