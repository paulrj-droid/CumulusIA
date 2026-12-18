package com.paulrj.cumulusia.ui

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.IBinder
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.paulrj.cumulusia.manager.LanguageManager

/**
 * 📺 (18-dic-2026) YT_SYSTEM_PIP: la pantalla del video de YouTube que vive en la MINIATURA DEL SISTEMA (Picture-in-Picture),
 * la misma que usa la app de YouTube. Android la dibuja encima de todo (también del teclado y de otras apps) y se encarga
 * de sus gestos: arrastrar, pegarse a un lado, esconderse en el borde, agrandar con dos dedos y la ✕ de abajo para cerrar.
 *  • Se abre sola al tocar un enlace de YouTube en Cumulus (YtMiniPlayer.tryOpen) y pasa al tiro a miniatura.
 *  • Tocándola → sus botones: ⏯ pausa/reproducir · ⤢ pantalla completa (aquí, con la barra «⤓ Miniatura · ↗ YouTube · ✕ Cerrar»).
 *  • En pantalla completa, «atrás» o «⤓ Miniatura» la vuelven a achicar.
 *  • 🔊 (YT_BG_PLAY) sigue sonando con la pantalla apagada y fuera de Cumulus; mientras suena se ve el aviso
 *    «Video de YouTube» en la barra de notificaciones con «✕ Cerrar» (YtPlayService, abajo).
 * Todo el manejo del video (cargar, errores, 5 s, pausa cuando habla la IA, diagnóstico) está en YtMiniPlayer.
 */
class YtPipActivity : Activity() {
    companion object {
        const val EX_URL = "yt_url"
        const val EX_VIDEO = "yt_video"
        const val EX_LIST = "yt_list"
        const val EX_MORE = "yt_more"
        private const val ACT_TOGGLE = "com.paulrj.cumulusia.YT_PIP_TOGGLE"
        private const val ACT_PREV = "com.paulrj.cumulusia.YT_PIP_PREV"
        private const val ACT_NEXT = "com.paulrj.cumulusia.YT_PIP_NEXT"
    }

    /** 🔊 (YT_BG_PLAY) el navegador del video cree que sigue a la vista aunque se apague la pantalla: así no se pausa solo. */
    private class KeepAliveWeb(ctx: Context) : WebView(ctx) {
        override fun onWindowVisibilityChanged(visibility: Int) {
            super.onWindowVisibilityChanged(if (YtMiniPlayer.YT_BG_PLAY) View.VISIBLE else visibility)
        }
    }

    private var web: WebView? = null
    private var bar: View? = null
    /** ⏮⏯⏭ (18-dic-2026) YT_FULL_CONTROLS: en pantalla completa, abajo del video: anterior · pausa · siguiente (como en
     *  la miniatura), y la barra de arriba con botones más chicos que caben enteros. false: como en la 744. */
    private val YT_FULL_CONTROLS = true
    private var controls: View? = null
    private var playBtn: android.widget.ImageView? = null
    private var nextBtn: android.widget.ImageView? = null
    private var stopped = false
    private var enteredOnce = false
    private var playingNow = true
    private var backCb: OnBackInvokedCallback? = null

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            when (i?.action) {
                ACT_TOGGLE -> YtMiniPlayer.pipToggle()
                ACT_PREV -> YtMiniPlayer.pipPrev()
                ACT_NEXT -> YtMiniPlayer.pipNext()
            }
        }
    }

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()
    private fun tr(s: String) = LanguageManager.text(this, s)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.setBackgroundColor(Color.BLACK)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
        // ── la barra de arriba (solo en pantalla completa; en la miniatura los botones son los de Android) ──
        val b = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
            setBackgroundColor(0xFF15151F.toInt())
        }
        fun btn(txt: String, color: Int, on: () -> Unit) = TextView(this).apply {
            text = txt; setTextColor(color); gravity = Gravity.CENTER
            if (YT_FULL_CONTROLS) {
                // (más chicos y repartidos en partes iguales: los tres caben enteros)
                textSize = 13f; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(6f), dp(7f), dp(6f), dp(7f))
            } else { textSize = 15f; setPadding(dp(14f), dp(8f), dp(14f), dp(8f)) }
            background = GradientDrawable().apply { cornerRadius = dp(18f).toFloat(); setColor(0xFF262633.toInt()) }
            setOnClickListener { on() }
        }
        val bMini = btn("⤓ " + tr("Miniatura"), Color.WHITE) { YtMiniPlayer.evPip("⤓ tocaste «Miniatura»"); enterPip() }
        val bYt = btn("↗ YouTube", 0xFFFF4E45.toInt()) {
            YtMiniPlayer.evPip("↗️ tocaste «YouTube» (miniatura del sistema): lo abro en la app de YouTube")
            val u = YtMiniPlayer.pipUrlNow()
            YtMiniPlayer.closePip()
            if (u.isNotBlank()) runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        val bClose = btn("✕ " + tr("Cerrar"), Color.WHITE) { YtMiniPlayer.evPip("✕ cerraste la miniatura del sistema"); YtMiniPlayer.closePip() }
        if (YT_FULL_CONTROLS) {
            b.setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
            for (v in listOf(bMini, bYt, bClose)) b.addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(3f); marginEnd = dp(3f)
            })
        } else {
            b.addView(bMini)
            b.addView(View(this), LinearLayout.LayoutParams(dp(8f), 1))
            b.addView(bYt)
            b.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            b.addView(bClose)
        }
        col.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val w = KeepAliveWeb(this)
        col.addView(w, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        // ⏮⏯⏭ (YT_FULL_CONTROLS) los controles de abajo, en pantalla completa
        if (YT_FULL_CONTROLS) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                setPadding(0, dp(10f), 0, dp(10f))
                setBackgroundColor(0xFF15151F.toInt())
            }
            fun ctl(res: Int, key: String, big: Boolean, on: () -> Unit) = android.widget.ImageView(this).apply {
                setImageResource(res); setColorFilter(Color.WHITE)
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                val pad = dp(if (big) 14f else 12f); setPadding(pad, pad, pad, pad)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (big) 0xFF3A3A4A.toInt() else 0xFF262633.toInt()) }
                contentDescription = tr(key)
                setOnClickListener { on() }
            }
            val prev = ctl(android.R.drawable.ic_media_previous, "Anterior", false) { YtMiniPlayer.pipPrev() }
            val play = ctl(android.R.drawable.ic_media_pause, "Pausar", true) { YtMiniPlayer.pipToggle() }
            val next = ctl(android.R.drawable.ic_media_next, "Siguiente", false) { YtMiniPlayer.pipNext() }
            for ((v, sz) in listOf(prev to 52f, play to 64f, next to 52f))
                row.addView(v, LinearLayout.LayoutParams(dp(sz), dp(sz)).apply { marginStart = dp(16f); marginEnd = dp(16f) })
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            controls = row; playBtn = play; nextBtn = next
            row.visibility = View.GONE
        }
        // (Android 15 dibuja la pantalla detrás de la barra de arriba: se deja el espacio)
        col.setOnApplyWindowInsetsListener { v, insets ->
            val s = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            v.setPadding(s.left, s.top, s.right, s.bottom); insets
        }
        setContentView(col)
        web = w; bar = b
        b.visibility = View.GONE   // (se abre directo como miniatura)
        runCatching { registerReceiver(rx, IntentFilter(ACT_TOGGLE).apply { addAction(ACT_PREV); addAction(ACT_NEXT) }, Context.RECEIVER_NOT_EXPORTED) }
        // ⬅️ atrás en pantalla completa = vuelve a miniatura (como YouTube)
        backCb = OnBackInvokedCallback { enterPip() }.also {
            runCatching { onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it) }
        }
        YtMiniPlayer.onPipPlaying = { p -> playingNow = p; refreshParams(); refreshControls() }
        if (!loadFrom(intent)) { finishAndRemoveTask(); return }
        if (YtMiniPlayer.YT_BG_PLAY) YtPlayService.start(this)
    }

    /** Carga el video que viene en el intent. false = no venía ninguno. */
    private fun loadFrom(i: Intent?): Boolean {
        val url = i?.getStringExtra(EX_URL) ?: return false
        val t = YtMiniPlayer.Target(i.getStringExtra(EX_VIDEO), i.getStringExtra(EX_LIST),
            i.getStringArrayExtra(EX_MORE)?.toList() ?: emptyList())
        val w = web ?: return false
        YtMiniPlayer.pipLoad(this, w, url, t)
        refreshParams()   // (⏭ gris o no, según si hay fila)
        refreshControls()
        return true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // otro enlace con la miniatura ya abierta: se cambia el video ahí mismo
        if (intent.getStringExtra(EX_URL) != null) {
            setIntent(intent)
            loadFrom(intent)
            if (!isInPictureInPictureMode) enterPip()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!enteredOnce) { enteredOnce = true; window.decorView.post { enterPip() } }
    }

    override fun onStart() { super.onStart(); stopped = false }
    override fun onStop() {
        super.onStop(); stopped = true
        // 🔇 (18-dic-2026, YT_BG_PLAY apagado) se apagó la pantalla: el video se PAUSA (las reglas de YouTube no dejan que
        //    suene sin verse). Al prender la pantalla, ▶ en la miniatura y sigue. (Sobre otras apps la miniatura se ve:
        //    ahí NO pasa por aquí y sigue sonando.) Con YT_BG_PLAY = true sigue sonando, como en la 743.
        if (!YtMiniPlayer.YT_BG_PLAY && !isFinishing) {
            runCatching { web?.evaluateJavascript("try{player.pauseVideo()}catch(e){}", null) }
            YtMiniPlayer.evPip("🔇 se apagó la pantalla: video en pausa (YT_BG_PLAY apagado)")
        }
    }

    private fun pipParams(): PictureInPictureParams {
        val pi = PendingIntent.getBroadcast(this, 1, Intent(ACT_TOGGLE).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val label = tr(if (playingNow) "Pausar" else "Reproducir")
        val icon = Icon.createWithResource("android", if (playingNow) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
        val play = RemoteAction(icon, label, label, pi)
        // ⏮⏭ (YT_PIP_PREV_NEXT) anterior · pausa · siguiente (si el teléfono deja 3 botones; si no, solo pausa)
        val actions = if (YtMiniPlayer.YT_PIP_PREV_NEXT && runCatching { maxNumPictureInPictureActions }.getOrDefault(1) >= 3) {
            fun act(code: Int, action: String, res: Int, key: String) = RemoteAction(
                Icon.createWithResource("android", res), tr(key), tr(key),
                PendingIntent.getBroadcast(this, code, Intent(action).setPackage(packageName),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            val prev = act(3, ACT_PREV, android.R.drawable.ic_media_previous, "Anterior")
            val next = act(4, ACT_NEXT, android.R.drawable.ic_media_next, "Siguiente").apply { isEnabled = YtMiniPlayer.pipHasQueue() }
            listOf(prev, play, next)
        } else listOf(play)
        return PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setAutoEnterEnabled(true)          // (si sales con el botón de inicio estando en grande, se achica sola)
            .setSeamlessResizeEnabled(true)
            .setActions(actions)
            .build()
    }

    private fun refreshParams() { runCatching { setPictureInPictureParams(pipParams()) } }

    /** (los controles de abajo en pantalla completa: ⏸ o ▶ según suene, y ⏭ apagado si no hay siguiente) */
    private fun refreshControls() {
        playBtn?.apply {
            setImageResource(if (playingNow) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
            contentDescription = tr(if (playingNow) "Pausar" else "Reproducir")
        }
        nextBtn?.apply { val on = YtMiniPlayer.pipHasQueue(); isEnabled = on; alpha = if (on) 1f else 0.35f }
    }

    private fun enterPip() {
        runCatching { enterPictureInPictureMode(pipParams()) }.onFailure { e ->
            // (no se pudo: queda en pantalla completa con su barra, para cerrarla o abrir YouTube)
            YtMiniPlayer.evPip("⚠️ Android no dejó pasar a miniatura (${e.javaClass.simpleName}): queda en pantalla completa")
            bar?.visibility = View.VISIBLE
            controls?.visibility = View.VISIBLE
        }
    }

    override fun onPictureInPictureModeChanged(isInPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPip, newConfig)
        bar?.visibility = if (isInPip) View.GONE else View.VISIBLE
        controls?.visibility = if (isInPip) View.GONE else View.VISIBLE
        if (isInPip) return
        if (stopped) {
            // 👇 la arrastraste a la ✕ de Android: se cierra
            YtMiniPlayer.evPip("👇 la cerraste con la ✕ de Android")
            YtMiniPlayer.closePip()
        } else YtMiniPlayer.evPip("⤢ agrandada a pantalla completa")
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(rx) }
        runCatching { backCb?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) } }
        if (YtMiniPlayer.onPipPlaying != null) YtMiniPlayer.onPipPlaying = null
        YtMiniPlayer.pipGone(this)
        web = null
        super.onDestroy()
    }
}

/**
 * 🔊 (18-dic-2026) YT_BG_PLAY: el aviso «Video de YouTube» en la barra de notificaciones mientras suena la miniatura del
 * sistema. Android exige este aviso para no cortar el sonido con la pantalla apagada o fuera de Cumulus.
 * «✕ Cerrar» en el aviso cierra la miniatura. Se quita solo al cerrar la miniatura.
 */
class YtPlayService : Service() {
    companion object {
        private const val CH = "yt_play"
        private const val ID = 7431
        private const val ACT_STOP = "com.paulrj.cumulusia.YT_PLAY_STOP"
        fun start(c: Context) {
            runCatching { c.startForegroundService(Intent(c, YtPlayService::class.java)) }
                .onFailure { YtMiniPlayer.evPip("⚠️ no se pudo poner el aviso para sonar con la pantalla apagada (${it.javaClass.simpleName})") }
        }
        fun stop(c: Context) { runCatching { c.stopService(Intent(c, YtPlayService::class.java)) } }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACT_STOP) {
            YtMiniPlayer.evPip("✕ cerraste desde el aviso de la barra de notificaciones")
            android.os.Handler(mainLooper).post { YtMiniPlayer.closePip() }
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(NotificationManager::class.java)
        val title = LanguageManager.text(this, "Video de YouTube")
        runCatching {
            if (nm.getNotificationChannel(CH) == null)
                nm.createNotificationChannel(NotificationChannel(CH, title, NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        }
        val stopPi = PendingIntent.getService(this, 2, Intent(this, YtPlayService::class.java).setAction(ACT_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Cumulus")
            .setContentText(title)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null as Icon?, "✕ " + LanguageManager.text(this, "Cerrar"), stopPi).build())
            .build()
        runCatching { startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) }
            .onFailure { YtMiniPlayer.evPip("⚠️ Android no dejó poner el aviso (${it.javaClass.simpleName}): con la pantalla apagada puede cortarse"); stopSelf() }
        return START_NOT_STICKY
    }
}
