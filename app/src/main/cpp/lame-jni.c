// 🎵 (30-nov-2026) CUMULUS · CODIFICADOR MP3 (LAME)
//    Puente entre la app (Kotlin: ai/Mp3Encoder.kt) y LAME, el codificador MP3 libre más usado.
//    LAME tiene licencia LGPL: por eso va en su PROPIA librería (libcumulus_lame.so), separada del resto de la app.
//    Código fuente de LAME: https://lame.sourceforge.io

#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include "lame.h"

static lame_global_flags *G(jlong h) { return (lame_global_flags *) (intptr_t) h; }

// Crea el codificador: frecuencia, canales (1 o 2), kbps (por ejemplo 192) y calidad (0 = mejor y más lento … 9 = rápido)
JNIEXPORT jlong JNICALL
Java_com_paulrj_cumulusia_ai_Mp3Encoder_nativeInit(JNIEnv *env, jobject thiz, jint rate, jint channels, jint kbps, jint quality) {
    lame_global_flags *g = lame_init();
    if (g == NULL) return 0;
    lame_set_in_samplerate(g, rate);
    lame_set_out_samplerate(g, rate);
    lame_set_num_channels(g, channels);
    lame_set_mode(g, channels == 1 ? MONO : JOINT_STEREO);
    lame_set_brate(g, kbps);
    lame_set_quality(g, quality);
    lame_set_bWriteVbrTag(g, 0);   // (MP3 de calidad fija: sin la cabecera VBR, así todos los equipos leen bien la duración)
    if (lame_init_params(g) < 0) { lame_close(g); return 0; }
    return (jlong) (intptr_t) g;
}

// Codifica «frames» muestras por canal (PCM 16 bits, intercaladas izq/der). Devuelve cuántos bytes MP3 dejó en «out».
JNIEXPORT jint JNICALL
Java_com_paulrj_cumulusia_ai_Mp3Encoder_nativeEncode(JNIEnv *env, jobject thiz, jlong h, jshortArray pcm, jint frames, jint channels, jbyteArray out) {
    if (h == 0 || frames <= 0) return 0;
    jshort *p = (*env)->GetShortArrayElements(env, pcm, NULL);
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    jint outLen = (*env)->GetArrayLength(env, out);
    int n;
    if (channels == 1) n = lame_encode_buffer(G(h), p, p, frames, (unsigned char *) o, outLen);
    else n = lame_encode_buffer_interleaved(G(h), p, frames, (unsigned char *) o, outLen);
    (*env)->ReleaseShortArrayElements(env, pcm, p, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, out, o, 0);
    return n;
}

// Termina: entrega los últimos bytes MP3 que quedaron guardados
JNIEXPORT jint JNICALL
Java_com_paulrj_cumulusia_ai_Mp3Encoder_nativeFlush(JNIEnv *env, jobject thiz, jlong h, jbyteArray out) {
    if (h == 0) return 0;
    jbyte *o = (*env)->GetByteArrayElements(env, out, NULL);
    jint outLen = (*env)->GetArrayLength(env, out);
    int n = lame_encode_flush(G(h), (unsigned char *) o, outLen);
    (*env)->ReleaseByteArrayElements(env, out, o, 0);
    return n;
}

JNIEXPORT void JNICALL
Java_com_paulrj_cumulusia_ai_Mp3Encoder_nativeClose(JNIEnv *env, jobject thiz, jlong h) {
    if (h != 0) lame_close(G(h));
}
