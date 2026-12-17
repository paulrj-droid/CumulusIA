package com.paulrj.cumulusia.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * ▶️ (17-dic-2026) YT_IN_APP: los enlaces de YouTube se ven DENTRO de Cumulus, en una miniatura flotante.
 *  • Tocas un enlace de un video de YouTube (youtube.com/watch, youtu.be, shorts, live, music.youtube.com, listas) →
 *    se abre una ventanita con el video sonando, abajo a la derecha. La puedes ARRASTRAR desde su barra de arriba.
 *  • Botones de la barra: «↗ YouTube» (lo abre en la app de YouTube), «⤢» (agrandar / achicar) y «✕» (cerrar).
 *  • Si el dueño del video no deja verlo fuera de YouTube (pasa con algunos videoclips oficiales) o no carga en
 *    5 s, se cierra la miniatura y se abre la app de YouTube, como antes.
 *  • Las BÚSQUEDAS de YouTube (como «Ver estas noticias en YouTube») también: se buscan sus videos y se ponen en
 *    fila en la miniatura (YT_SEARCH_IN_APP). Los enlaces que no son de YouTube (transporte, vuelos, maquillaje,
 *    fuentes…) se abren como siempre.
 *  • Al salir de Cumulus el video se pausa (YouTube no deja que suene con la app minimizada).
 *  • 🩺 Diagnóstico: mantén apretada la barra de la miniatura → qué videos se abrieron adentro, cuáles no y por qué.
 *  YT_IN_APP = false: todos los enlaces se abren como antes (la app de YouTube).
 */
object YtMiniPlayer {
    const val YT_IN_APP = true
    private const val LOAD_TIMEOUT_MS = 5000L   // (17-dic-2026: 5 s; antes 12 s)

    data class Target(val videoId: String?, val listId: String?, val more: List<String> = emptyList())

    /** 🔎 (17-dic-2026) YT_SEARCH_IN_APP: los enlaces de BÚSQUEDA de YouTube (como «▶️ Ver estas noticias en YouTube»)
     *  también van a la miniatura: se buscan los videos de esa búsqueda y se ponen en fila (el primero suena y los
     *  demás siguen solos). Si no encuentra ninguno, se abre YouTube como antes. false: las búsquedas abren YouTube. */
    const val YT_SEARCH_IN_APP = true
    /** Busca en YouTube y devuelve los ids de los videos (lo pone MainActivity: usa la misma búsqueda que la música). */
    @Volatile var searchResolver: ((String) -> List<String>)? = null

    /** El texto buscado de un enlace de búsqueda de YouTube (youtube.com/results?search_query=…), o null. */
    fun searchQuery(url: String): String? {
        val u = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return null
        val h = (u.host ?: "").lowercase(java.util.Locale.ROOT).removePrefix("www.").removePrefix("m.")
        if (h != "youtube.com" && h != "music.youtube.com") return null
        if (u.pathSegments?.firstOrNull() != "results" && u.pathSegments?.firstOrNull() != "search") return null
        return runCatching { u.getQueryParameter("search_query") ?: u.getQueryParameter("q") }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private var card: FrameLayout? = null
    private var web: WebView? = null
    private var host: Activity? = null
    private var expanded = false
    private var curUrl = ""
    private var loaded = false
    private val main = Handler(Looper.getMainLooper())
    private val events = ArrayDeque<String>()

    private fun ev(s: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
        synchronized(events) { events.addLast("$t  $s"); while (events.size > 40) events.removeFirst() }
    }

    /** ¿Es un video (o una lista) de YouTube que se puede ver en la miniatura? null = no (se abre como siempre). */
    fun parse(url: String): Target? {
        val u = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return null
        val h = (u.host ?: "").lowercase(java.util.Locale.ROOT).removePrefix("www.").removePrefix("m.")
        val idRx = Regex("^[A-Za-z0-9_-]{11}$")
        val seg = u.pathSegments ?: emptyList()
        var id: String? = when (h) {
            "youtu.be" -> seg.firstOrNull()
            "youtube.com", "music.youtube.com", "youtube-nocookie.com" -> when {
                seg.firstOrNull() == "watch" -> runCatching { u.getQueryParameter("v") }.getOrNull()
                seg.size >= 2 && seg[0] in setOf("shorts", "embed", "live", "v") -> seg[1]
                else -> null
            }
            else -> return null
        }
        if (id != null && !idRx.matches(id)) id = null
        val list = runCatching { u.getQueryParameter("list") }.getOrNull()?.takeIf { Regex("^[A-Za-z0-9_-]{10,}$").matches(it) }
        if (id == null && list == null) return null   // (búsquedas, canales, la portada: se abren como siempre)
        return Target(id, list)
    }

    /** true = lo abrí dentro de Cumulus · false = ábrelo como siempre. */
    fun tryOpen(activity: Activity, url: String): Boolean {
        if (!YT_IN_APP) return false
        val t = parse(url)
        // 🔎 una búsqueda de YouTube: se buscan sus videos y se ven en la miniatura, en fila
        val sq = if (t == null && YT_SEARCH_IN_APP) searchQuery(url) else null
        val resolver = searchResolver
        if (sq != null && resolver != null) {
            ev("🔎 búsqueda «${sq.take(60)}»: busco sus videos para la miniatura")
            Thread {
                val ids = runCatching { resolver(sq) }.getOrDefault(emptyList()).distinct().take(10)
                activity.runOnUiThread {
                    if (ids.isEmpty()) { ev("❌ la búsqueda no trajo videos: la abro en YouTube"); openExternal(activity, url) }
                    else {
                        ev("✅ ${ids.size} video(s) de la búsqueda en fila")
                        runCatching { show(activity, Target(ids.first(), null, ids.drop(1)), url) }.onFailure { openExternal(activity, url); close() }
                    }
                }
            }.start()
            return true
        }
        if (t == null) {
            if (url.contains("youtube.com") || url.contains("youtu.be")) ev("↗️ no es un video (búsqueda o canal): lo abro en YouTube · ${url.take(90)}")
            return false
        }
        activity.runOnUiThread { runCatching { show(activity, t, url) }.onFailure { e ->
            ev("❌ no se pudo armar la miniatura (${e.javaClass.simpleName}): lo abro en YouTube"); openExternal(activity, url); close()
        } }
        return true
    }

    fun isShowing() = card != null
    fun isExpanded() = card != null && expanded
    fun shrink() { if (expanded) toggleSize() }

    /** (al salir de Cumulus) pausa el video: YouTube no deja que suene con la app minimizada. */
    fun onHostStop() {
        val w = web ?: return
        runCatching { w.evaluateJavascript("try{player.pauseVideo()}catch(e){}", null); w.onPause() }
        ev("⏸️ saliste de Cumulus: video en pausa")
    }

    fun onHostResume() { runCatching { web?.onResume() } }

    fun close() {
        main.removeCallbacksAndMessages(null)
        runCatching { web?.evaluateJavascript("try{player.stopVideo()}catch(e){}", null) }
        runCatching { web?.destroy() }
        runCatching { (card?.parent as? ViewGroup)?.removeView(card) }
        web = null; card = null; host = null; expanded = false; loaded = false
    }

    private fun openExternal(activity: Activity, url: String) {
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun dp(a: Activity, v: Float) = (v * a.resources.displayMetrics.density).toInt()

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility", "AddJavascriptInterface")
    private fun show(a: Activity, t: Target, url: String) {
        close()
        host = a; curUrl = url; loaded = false; expanded = false
        ev("▶️ abro en la miniatura: " + (t.videoId?.let { "video $it" } ?: "") + (t.listId?.let { " · lista $it" } ?: "") +
            (if (t.more.isNotEmpty()) " · y ${t.more.size} más en fila" else ""))
        val root = a.findViewById<ViewGroup>(android.R.id.content) ?: run { openExternal(a, url); return }
        val c = FrameLayout(a).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(a, 14f).toFloat(); setColor(0xFF0E0E16.toInt()); setStroke(dp(a, 1f), 0x6626D2FF)
            }
            clipToOutline = true
            elevation = dp(a, 12f).toFloat()
        }
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        // ── la barra de arriba (se arrastra desde aquí) ──
        val bar = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(a, 8f), 0, dp(a, 4f), 0)
            setBackgroundColor(0xFF15151F.toInt())
        }
        fun btn(txt: String, on: () -> Unit) = TextView(a).apply {
            text = txt; setTextColor(Color.WHITE); textSize = 14f
            setPadding(dp(a, 10f), dp(a, 6f), dp(a, 10f), dp(a, 6f))
            setOnClickListener { on() }
        }
        val yt = btn("↗ YouTube") { ev("↗️ tocaste «YouTube»: lo abro en la app de YouTube"); openExternal(a, curUrl); close() }
        yt.setTextColor(0xFFFF4E45.toInt())
        bar.addView(yt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(btn("⤢") { toggleSize() })
        bar.addView(btn("✕") { ev("✕ cerraste la miniatura"); close() })
        col.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 34f)))
        // ── el video ──
        val w = WebView(a).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = WebChromeClient()
            addJavascriptInterface(Bridge(), "Cu")
        }
        col.addView(w, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        c.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        card = c; web = w
        root.addView(c, smallParams(a))
        // 🖐️ arrastrar desde la barra · 🩺 mantener apretada la barra = diagnóstico
        var dx = 0f; var dy = 0f; var moved = false
        bar.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { dx = c.translationX - e.rawX; dy = c.translationY - e.rawY; moved = false; false }
                MotionEvent.ACTION_MOVE -> {
                    val nx = e.rawX + dx; val ny = e.rawY + dy
                    if (kotlin.math.abs(nx - c.translationX) > 3 || kotlin.math.abs(ny - c.translationY) > 3) moved = true
                    c.translationX = nx; c.translationY = ny; true
                }
                else -> moved
            }
        }
        bar.setOnLongClickListener { showDiag(a); true }
        val origin = "https://" + a.packageName
        val vid = t.videoId?.let { "videoId:'$it'," } ?: ""
        val listVars = (t.listId?.let { "listType:'playlist',list:'$it'," } ?: "") +
            (if (t.more.isNotEmpty() && t.listId == null) "playlist:'${t.more.joinToString(",")}'," else "")
        val html = """<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;background:#000;height:100%;overflow:hidden}#p{position:absolute;top:0;left:0;width:100%;height:100%}</style></head>
<body><div id="p"></div>
<script>
var player;
function onYouTubeIframeAPIReady(){
 player=new YT.Player('p',{width:'100%',height:'100%',$vid
  playerVars:{autoplay:1,playsinline:1,rel:0,modestbranding:1,${listVars}origin:'$origin'},
  events:{onReady:function(e){Cu.ready();e.target.playVideo();},
          onStateChange:function(e){Cu.state(e.data);},
          onError:function(e){Cu.error(e.data);}}});
}
</script>
<script src="https://www.youtube.com/iframe_api"></script>
</body></html>"""
        w.loadDataWithBaseURL("$origin/", html, "text/html", "utf-8", null)
        // ⏱️ si en 12 s no cargó: se abre la app de YouTube (como antes)
        main.postDelayed({
            if (card === c && !loaded) { ev("⏱️ no cargó en ${LOAD_TIMEOUT_MS / 1000} s: lo abro en YouTube"); host?.let { openExternal(it, curUrl) }; close() }
        }, LOAD_TIMEOUT_MS)
    }

    private fun smallParams(a: Activity): FrameLayout.LayoutParams {
        val sw = a.resources.displayMetrics.widthPixels
        val w = (sw * 0.62f).toInt()
        val h = (w * 9f / 16f).toInt() + dp(a, 34f)
        return FrameLayout.LayoutParams(w, h, Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(a, 10f); bottomMargin = dp(a, 160f)
        }
    }

    private fun bigParams(a: Activity): FrameLayout.LayoutParams {
        val sw = a.resources.displayMetrics.widthPixels
        val w = sw - dp(a, 16f)
        val h = (w * 9f / 16f).toInt() + dp(a, 34f)
        return FrameLayout.LayoutParams(w, h, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(a, 96f) }
    }

    private fun toggleSize() {
        val a = host ?: return; val c = card ?: return
        expanded = !expanded
        c.translationX = 0f; c.translationY = 0f
        c.layoutParams = if (expanded) bigParams(a) else smallParams(a)
        ev(if (expanded) "⤢ agrandada" else "⤡ achicada")
    }

    private fun showDiag(a: Activity) {
        val txt = "▶️ Miniatura de YouTube\nInterruptor YT_IN_APP: " + (if (YT_IN_APP) "encendido" else "apagado") +
            "\nAhora: " + (if (card != null) (if (loaded) "video cargado" else "cargando…") else "cerrada") +
            "\nEnlace: " + curUrl.ifBlank { "—" } + "\n\nÚltimos eventos:\n" +
            synchronized(events) { events.toList().takeLast(25).joinToString("\n") }.ifBlank { "(ninguno)" }
        runCatching {
            android.app.AlertDialog.Builder(a).setTitle("🩺 Diagnóstico de la miniatura de YouTube").setMessage(txt)
                .setPositiveButton("Copiar") { _, _ ->
                    val cm = a.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("Diagnóstico YouTube", txt))
                }
                .setNegativeButton("Cerrar", null).show()
        }
    }

    private fun errName(code: Int) = when (code) {
        2 -> "enlace con datos inválidos"
        5 -> "el reproductor no pudo reproducirlo"
        100 -> "el video no existe o es privado"
        101, 150 -> "el dueño no deja verlo fuera de YouTube"
        152, 153 -> "YouTube rechazó el reproductor de la app"
        else -> "error $code"
    }

    /** Lo que avisa la página del video (corre en otro hilo: todo se pasa al hilo de la pantalla). */
    private class Bridge {
        @JavascriptInterface fun ready() { main.post { loaded = true; ev("✅ video cargado dentro de Cumulus") } }
        @JavascriptInterface fun state(s: Int) {
            val n = when (s) { -1 -> "sin empezar"; 0 -> "terminó"; 1 -> "sonando"; 2 -> "en pausa"; 3 -> "cargando"; 5 -> "listo"; else -> "$s" }
            main.post { if (s == 1) loaded = true; ev("🎞️ $n") }
        }
        @JavascriptInterface fun error(code: Int) {
            main.post {
                ev("❌ ${errName(code)} (código $code): lo abro en YouTube")
                val a = host; val u = curUrl
                close()
                if (a != null && u.isNotBlank()) openExternal(a, u)
            }
        }
    }
}
