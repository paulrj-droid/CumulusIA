package com.paulrj.cumulusia.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 🧊 (2-dic-2026) RELIEVE 3D (2.5D) DEL AVATAR PERSONALIZADO
 * Una IA pequeña de PROFUNDIDAD (Depth Anything V2 Small, versión de Qualcomm AI Hub: licencia MIT; el modelo original
 * Small es Apache-2.0) mira la imagen UNA SOLA VEZ y calcula qué partes están más cerca (nariz, mentón) y cuáles más lejos
 * (orejas, cuello, cabello de atrás). Se guarda una grilla chica (64×64) junto al avatar («.depth», 16 KB) y el avatar la
 * usa al girar: cada parte se corre según su profundidad → se ve con volumen.
 * La IA se baja una sola vez (~99 MB) y después de calcular se cierra (no queda ocupando memoria).
 */
object AvatarDepth {
    private const val TAG = "AvatarDepth"
    const val GRID = 64

    val SPEC = ImageAiModels.Spec("depth_anything_v2_small", "Depth Anything V2 (relieve 3D)", 99,
        "depth_anything_v2_small_float.tflite", ImageAiModels.Format.TFLITE, listOf(
            "https://huggingface.co/qualcomm/Depth-Anything-V2/resolve/3388c56142d6ea92507a2456155fada5a019edc7/Depth-Anything-V2.tflite"))

    /** El relieve calculado: [grid] GRID×GRID de 0 (lejos) a 1 (cerca) · [ms] cuánto tardó la IA · [where] GPU o CPU. */
    class Result(val grid: FloatArray, val ms: Long, val where: String)

    fun fileFor(avatarPath: String) = File("$avatarPath.depth")

    /** Lee el relieve guardado de ese avatar (o null si no tiene). */
    fun load(avatarPath: String): FloatArray? = runCatching {
        val f = fileFor(avatarPath)
        if (!f.exists() || f.length() < GRID * GRID * 4L + 4) return null
        DataInputStream(f.inputStream().buffered()).use { inp ->
            if (inp.readInt() != GRID) return null
            FloatArray(GRID * GRID) { inp.readFloat() }
        }
    }.getOrNull()

    private fun save(avatarPath: String, grid: FloatArray) = runCatching {
        DataOutputStream(fileFor(avatarPath).outputStream().buffered()).use { out ->
            out.writeInt(GRID); grid.forEach { out.writeFloat(it) }
        }
    }

    /**
     * Devuelve el relieve de ese avatar: el guardado, o lo calcula ahora (baja la IA si hace falta) y lo guarda.
     * Corre en segundo plano (tarda unos segundos la primera vez).
     */
    @Synchronized fun ensureFor(ctx: Context, avatarPath: String, onProgress: (String) -> Unit = {}): Result? {
        load(avatarPath)?.let { return Result(it, 0L, "") }
        val bmp = runCatching { BitmapFactory.decodeFile(avatarPath) }.getOrNull() ?: return null
        return try {
            compute(ctx, bmp, onProgress)?.also { save(avatarPath, it.grid) }
        } finally { runCatching { bmp.recycle() } }
    }

    /** Calcula el relieve de [bmp] (las partes transparentes quedan «lejos»). */
    fun compute(ctx: Context, bmp: Bitmap, onProgress: (String) -> Unit = {}): Result? {
        val file = ImageAiModels(ctx.applicationContext, onProgress) { false }.ensure(SPEC) ?: run {
            Log.w(TAG, "No se pudo bajar la IA de profundidad"); return null
        }
        var gpu: org.tensorflow.lite.gpu.GpuDelegate? = null
        var interp: org.tensorflow.lite.Interpreter? = null
        var where = "GPU"
        try {
            // 1) GPU (rápido); si no se puede, CPU con 4 hilos
            interp = runCatching {
                val g = org.tensorflow.lite.gpu.GpuDelegate(); gpu = g
                org.tensorflow.lite.Interpreter(file, org.tensorflow.lite.Interpreter.Options().addDelegate(g))
            }.getOrNull()
            if (interp == null) {
                runCatching { gpu?.close() }; gpu = null; where = "CPU"
                interp = org.tensorflow.lite.Interpreter(file, org.tensorflow.lite.Interpreter.Options().setNumThreads(4))
            }
            val it0 = interp!!
            val inShape = it0.getInputTensor(0).shape()          // [1,518,518,3] o [1,3,518,518]
            val nchw = inShape.size == 4 && inShape[1] == 3
            val ih = if (nchw) inShape[2] else inShape[1]; val iw = if (nchw) inShape[3] else inShape[2]
            val outShape = it0.getOutputTensor(0).shape()        // [1,H,W] · [1,1,H,W] · [1,H,W,1]
            val outN = outShape.fold(1) { a, b -> a * b }
            val oh: Int; val ow: Int
            when {
                outShape.size == 4 && outShape[1] == 1 -> { oh = outShape[2]; ow = outShape[3] }
                outShape.size == 4 -> { oh = outShape[1]; ow = outShape[2] }
                outShape.size == 3 -> { oh = outShape[1]; ow = outShape[2] }
                else -> { oh = ih; ow = iw }
            }
            // 2) la imagen a iw×ih, colores de 0 a 1 (las partes transparentes en negro)
            val small = Bitmap.createScaledBitmap(bmp, iw, ih, true)
            val px = IntArray(iw * ih); small.getPixels(px, 0, iw, 0, 0, iw, ih)
            if (small !== bmp) small.recycle()
            val input = ByteBuffer.allocateDirect(4 * 3 * iw * ih).order(ByteOrder.nativeOrder())
            if (nchw) {
                for (c in 0..2) for (p in px) {
                    val a = (p ushr 24 and 255) / 255f
                    val v = when (c) { 0 -> p shr 16 and 255; 1 -> p shr 8 and 255; else -> p and 255 } / 255f
                    input.putFloat(v * a)
                }
            } else for (p in px) {
                val a = (p ushr 24 and 255) / 255f
                input.putFloat((p shr 16 and 255) / 255f * a); input.putFloat((p shr 8 and 255) / 255f * a); input.putFloat((p and 255) / 255f * a)
            }
            input.rewind()
            val output = ByteBuffer.allocateDirect(4 * outN).order(ByteOrder.nativeOrder())
            val t0 = SystemClock.uptimeMillis()
            it0.run(input, output)
            val ms = SystemClock.uptimeMillis() - t0
            output.rewind()
            val raw = FloatArray(outN); output.asFloatBuffer().get(raw)
            // 3) a la grilla GRID×GRID (promedio), 0 = lejos · 1 = cerca (solo con lo que se ve: lo transparente = lejos)
            val sum = FloatArray(GRID * GRID); val cnt = IntArray(GRID * GRID)
            val opaque = BooleanArray(GRID * GRID)
            for (gy in 0 until GRID) for (gx in 0 until GRID) {
                val sx = ((gx + 0.5f) / GRID * iw).toInt().coerceIn(0, iw - 1); val sy = ((gy + 0.5f) / GRID * ih).toInt().coerceIn(0, ih - 1)
                opaque[gy * GRID + gx] = (px[sy * iw + sx] ushr 24) > 40
            }
            for (y in 0 until oh) for (x in 0 until ow) {
                val g = (y * GRID / oh) * GRID + (x * GRID / ow)
                sum[g] += raw[(y * ow + x).coerceAtMost(outN - 1)]; cnt[g]++
            }
            val grid = FloatArray(GRID * GRID) { if (cnt[it] > 0) sum[it] / cnt[it] else 0f }
            var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
            for (i in grid.indices) if (opaque[i]) { lo = minOf(lo, grid[i]); hi = maxOf(hi, grid[i]) }
            if (hi <= lo) return null
            for (i in grid.indices) grid[i] = if (opaque[i]) ((grid[i] - lo) / (hi - lo)).coerceIn(0f, 1f) else 0f
            // (Depth Anything da «profundidad inversa»: número grande = más cerca, justo lo que se necesita)
            Log.d(TAG, "Relieve listo: IA ${ms} ms en $where")
            return Result(grid, ms, where)
        } catch (t: Throwable) {
            Log.e(TAG, "No se pudo calcular el relieve", t)
            return null
        } finally {
            runCatching { interp?.close() }; runCatching { gpu?.close() }
        }
    }
}

