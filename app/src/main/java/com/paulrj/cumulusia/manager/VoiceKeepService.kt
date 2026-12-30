package com.paulrj.cumulusia.manager

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * 🎙️⏳ (30-dic-2026, entrega 927) Mantiene viva la voz de la IA de la nube (Gemini Live o «Conversación por voz») con Cumulus
 * minimizada. Android corta el micrófono de una app que no se ve, salvo que muestre un aviso como este en la barra de arriba.
 *
 * - Parte cuando sales de Cumulus con la voz prendida (nunca con la voz apagada) y se quita al volver o al cerrar la app.
 * - No graba ni hace nada por su cuenta: solo pone el aviso (ver BG_KEEP en MainActivity).
 * - Se usa startService (no startForegroundService): si Android no deja poner el aviso, no se cierra la app.
 */
class VoiceKeepService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!wanted) { stopSelf(); return START_NOT_STICKY }
        try {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, tr("Voz activa al minimizar"), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
                it.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                PendingIntent.getActivity(this, 2, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            }
            val text = tr("Te sigue escuchando. Toca aquí para volver; para apagarla, cierra la app.")
            val n = NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(tr("Cumulus sigue activa"))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setOngoing(true).setSilent(true).setShowWhen(false)
                .build()
            startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            up = true
        } catch (t: Throwable) {
            // (Android no dejó: los interruptores siguen prendidos igual y la voz sigue apenas vuelves a Cumulus)
            up = false; lastError = t.message
            android.util.Log.w("VoiceKeep", "Sin aviso de voz en segundo plano: ${t.message}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { up = false; super.onDestroy() }

    private fun tr(es: String): String = runCatching { LanguageManager.text(this, es) }.getOrDefault(es)

    companion object {
        private const val CHANNEL = "cumulus_voice_keep"
        private const val ID = 4720
        @Volatile private var wanted = false
        /** ¿Está puesto el aviso? (el micrófono sigue escuchando con la app minimizada) */
        @Volatile var up = false; private set
        @Volatile var lastError: String? = null; private set

        /** Hay que llamarlo cuando Cumulus todavía se ve (onPause): después Android ya no deja usar el micrófono. */
        fun start(ctx: Context) {
            wanted = true; lastError = null
            runCatching { ctx.startService(Intent(ctx, VoiceKeepService::class.java)) }.onFailure { lastError = it.message }
        }

        fun stop(ctx: Context) {
            wanted = false
            runCatching { ctx.stopService(Intent(ctx, VoiceKeepService::class.java)) }
        }
    }
}
