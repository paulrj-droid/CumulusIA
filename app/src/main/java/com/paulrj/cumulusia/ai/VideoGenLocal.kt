package com.paulrj.cumulusia.ai

import android.content.Context

/**
 * 🎬🧪 (12-dic-2026) PRUEBA: VIDEO DENTRO DEL TELÉFONO, sin internet, con Wan 2.1 T2V 1.3B
 * (Alibaba · licencia Apache 2.0), en la CPU, con stable-diffusion.cpp (la misma librería libcumulus_sd.so
 * de la IA de imágenes). Si la prueba no convence, se apaga con LOCAL_VIDEO_TEST = false en MainActivity.
 */
object VideoGenNative {

    /** true = la librería está y trae las funciones de video (una librería anterior no las tiene). */
    val available: Boolean by lazy {
        ImageGenNative.available && runCatching { nativeProgress(); true }.getOrDefault(false)
    }

    /** Por qué no está disponible (para la ventana de error). */
    fun whyUnavailable(): String = when {
        !ImageGenNative.available -> "la librería de imágenes (libcumulus_sd.so) no vino en esta compilación" +
            ImageGenNative.loadError.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        else -> "la librería de imágenes es una versión anterior, sin las funciones de video (falta compilar el nuevo sd-jni.cpp)"
    }

    external fun nativeLoad(diffusionPath: String, vaePath: String, t5Path: String, threads: Int): Boolean
    external fun nativeModelVersion(): String
    /** Todos los cuadros seguidos (cuadros × w × h × 3 bytes RGB) o null. El texto va en inglés. */
    external fun nativeTxt2Vid(prompt: String, negative: String, w: Int, h: Int, frames: Int,
                               steps: Int, cfg: Float, flowShift: Float, seed: Long): ByteArray?
    external fun nativeCancel()
    external fun nativeFree()
    external fun nativeProgress(): Int
    external fun nativeLastError(): String
    external fun nativeLastLogs(): String

    fun cancel() { if (available) runCatching { nativeCancel() } }
    fun free() { if (available) runCatching { nativeFree() } }
    fun progress(): Int = if (available) runCatching { nativeProgress() }.getOrDefault(0) else 0
    fun lastError(): String = if (available) runCatching { nativeLastError() }.getOrDefault("") else whyUnavailable()
    fun lastLogs(): String = if (available) runCatching { nativeLastLogs() }.getOrDefault("") else ""
    fun modelVersion(): String = if (available) runCatching { nativeModelVersion() }.getOrDefault("") else ""
}

/** 📥 Los 3 archivos de Wan 2.1 1.3B (≈4,0 GB). Se bajan una sola vez a la carpeta privada de la IA de imágenes. */
object WanModels {
    /** El modelo de video (Wan 2.1 T2V 1.3B, cuantizado Q4_0 · Apache 2.0). */
    val DIFFUSION = ImageAiModels.Spec("wan21_t2v_13b_q4", "Wan 2.1 1.3B (video)", 917, "wan2.1_t2v_1.3b-q4_0.gguf",
        ImageAiModels.Format.GGUF, listOf("https://huggingface.co/calcuis/wan-1.3b-gguf/resolve/main/wan2.1_t2v_1.3b-q4_0.gguf"))

    /** El traductor de texto de Wan (umT5-XXL, solo el codificador, Q3_K_S · Apache 2.0). */
    val TEXT = ImageAiModels.Spec("umt5_xxl_q3ks", "umT5-XXL (texto del video)", 2860, "umt5-xxl-encoder-Q3_K_S.gguf",
        ImageAiModels.Format.GGUF, listOf("https://huggingface.co/city96/umt5-xxl-encoder-gguf/resolve/main/umt5-xxl-encoder-Q3_K_S.gguf"))

    /** El VAE de Wan 2.1 (pasa de la «idea» del video a los cuadros · Apache 2.0). */
    val VAE = ImageAiModels.Spec("wan21_vae", "VAE de Wan 2.1", 254, "wan_2.1_vae.safetensors",
        ImageAiModels.Format.SAFETENSORS, listOf("https://huggingface.co/Comfy-Org/Wan_2.1_ComfyUI_repackaged/resolve/main/split_files/vae/wan_2.1_vae.safetensors"))

    val ALL = listOf(DIFFUSION, TEXT, VAE)

    val TOTAL_MB: Int get() = ALL.sumOf { it.sizeMb }

    fun allReady(context: Context): Boolean = ALL.all { ImageAiModels.isReady(context, it) }

    /** Lo que falta por descargar (MB). */
    fun missingMb(context: Context): Int = ALL.filterNot { ImageAiModels.isReady(context, it) }.sumOf { it.sizeMb }

    /** 🗑️ Borra los 3 archivos (para quitar la prueba y recuperar el espacio). */
    fun deleteAll(context: Context): Long {
        var freed = 0L
        for (spec in ALL) {
            val f = ImageAiModels.file(context, spec)
            val part = java.io.File(f.parentFile, f.name + ".part")
            for (x in listOf(f, part)) if (x.exists()) { freed += x.length(); x.delete() }
        }
        return freed
    }
}
