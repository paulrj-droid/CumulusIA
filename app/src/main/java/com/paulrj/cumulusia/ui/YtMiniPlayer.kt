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
 *    (18-dic-2026: eso es solo para esta miniatura de dentro de Cumulus; la del sistema, YT_SYSTEM_PIP, sigue sonando.)
 *  • 🩺 Diagnóstico: mantén apretada la barra de la miniatura → qué videos se abrieron adentro, cuáles no y por qué.
 *  YT_IN_APP = false: todos los enlaces se abren como antes (la app de YouTube).
 */
object YtMiniPlayer {
    // (18-dic-2026, entrega 749: APAGADO a pedido. Los enlaces de YouTube —videos, listas y búsquedas— vuelven a abrirse
    //  directo en la app de YouTube, como antes: con «atrás» vuelves a Cumulus y la miniatura de YouTube queda encima.
    //  Todo lo de la miniatura de Cumulus y la del sistema (YtPipActivity) queda guardado: true para volver a usarlo.)
    const val YT_IN_APP = false
    /** 🖐️ (18-dic-2026) YT_DRAG_FIX: la miniatura se arrastra desde CUALQUIER parte de su barra (también desde los
     *  botones: si mueves el dedo, arrastra; si solo tocas, es un toque) y tiene una manito «⠿» a la izquierda. No se
     *  sale de la pantalla. Antes el botón «↗ YouTube» ocupaba casi toda la barra y no se podía arrastrar. */
    const val YT_DRAG_FIX = true
    /** 🛡️ (18-dic-2026) YT_RENDER_GUARD: si el navegador que reproduce el video (un proceso aparte de Android) se cae,
     *  se cierra SOLO la miniatura y Cumulus sigue funcionando (antes Android cerraba la app completa). */
    const val YT_RENDER_GUARD = true
    /** 📺 (18-dic-2026) YT_PIP_GESTURES: la miniatura se maneja como la de YouTube (la miniatura flotante de Android):
     *  • se ARRASTRA desde cualquier parte, también tocando el video (un toque normal sigue siendo un toque: pausa, etc.);
     *  • al soltarla se pega al lado más cercano (izquierda o derecha), a la altura que la dejaste;
     *  • si la empujas fuera de la pantalla por un lado, se ESCONDE y queda una pestañita con flecha «‹» o «›»
     *    (el video sigue sonando); tocando la pestaña o deslizándola hacia adentro, vuelve;
     *  • si la arrastras hasta ABAJO, aparece una «✕» y al soltarla ahí se CIERRA;
     *  • también se cierra con la «✕» de su barra, como antes.
     *  (agrandada con ⤢ no se arrastra: se achica con ⤢ o con atrás). false: como en la 732. */
    const val YT_PIP_GESTURES = true
    const val YT_NO_LONGPRESS = true
    /** ⌨️ (18-dic-2026) YT_BEHIND_COMPOSER: el orden de capas es: teclado → barra de escritura del chat → miniatura →
     *  avatar y chat. La miniatura NO se dibuja ni recibe toques donde está la barra de escritura (queda «detrás»), y
     *  cuando se abre o se cierra el teclado NO se mueve: el teclado le pasa por encima. false: como en la 734. */
    const val YT_BEHIND_COMPOSER = false   // (18-dic-2026: apagado a pedido; ahora va como la de YouTube: YT_LIKE_YOUTUBE)
    /** 📺 (18-dic-2026) YT_LIKE_YOUTUBE: como la miniatura de YouTube (video del 18-dic):
     *  • queda ENCIMA de todo lo de la app, también de la barra de escritura (el teclado sí le pasa por encima);
     *  • si la sueltas sobre el teclado, o el teclado se abre y la tapa, VUELVE SOLA justo arriba del teclado;
     *  • al arrastrarla hacia abajo aparece una píldora «✕ Cerrar»: justo arriba del teclado si está abierto, o encima
     *    de la barra de escritura si está cerrado; soltándola encima, se cierra.
     *  false: la ✕ redonda abajo de la pantalla (734). */
    const val YT_LIKE_YOUTUBE = true
    /** ⌨️ (18-dic-2026) YT_IME_AWARE: en Android 15 la app se dibuja DETRÁS del teclado (la pantalla de la app no se
     *  achica), así que la miniatura ahora MIDE dónde empieza el teclado: no se queda escondida detrás de él, sube sola
     *  si el teclado la tapa, y si la sueltas sobre el teclado (aunque esté escondida a un lado) SE ABRE y queda justo
     *  arriba del teclado, como la de YouTube. La píldora «✕ Cerrar» queda justo arriba del teclado. */
    const val YT_IME_AWARE = true
    /** 📺 (18-dic-2026) YT_SYSTEM_PIP: el video va en la MINIATURA DEL SISTEMA (la misma de la app de YouTube), dibujada por
     *  Android y no por Cumulus, así que:
     *  • pasa por ENCIMA del teclado; al soltarla sobre el teclado sube sola y queda justo arriba;
     *  • se arrastra a cualquier altura y se pega al lado izquierdo o derecho; empujándola al borde se ESCONDE (pestañita);
     *  • con DOS DEDOS se agranda o se achica; tocándola aparecen sus botones (pausa, agrandar a pantalla completa, cerrar);
     *  • arrastrándola hacia ABAJO aparece la ✕ de Android (abajo, sobre el teclado) y al soltarla ahí se cierra;
     *  • sigue ahí aunque SALGAS de Cumulus (a WhatsApp, a la pantalla de inicio…).
     *  La pantalla del video es YtPipActivity (archivo YtPipActivity.kt). Si el teléfono no tiene miniatura del sistema o
     *  el usuario se la desactivó a Cumulus en los Ajustes, se usa la miniatura de antes (la de esta pantalla).
     *  false: la miniatura de antes, dentro de Cumulus (como en la 742). */
    const val YT_SYSTEM_PIP = true
    /** 🔊 (18-dic-2026) YT_BG_PLAY: con la miniatura del sistema, el video SIGUE SONANDO con la pantalla apagada y fuera de
     *  Cumulus (por el parlante o audífonos). Se muestra un aviso «Video de YouTube» en la barra de notificaciones, con
     *  «✕ Cerrar», mientras suena (Android lo exige para que no lo corte). ⚠️ OJO antes de Google Play: las reglas de
     *  YouTube para apps prohíben que suene en segundo plano (pantalla apagada); Google Play puede rechazar la app por
     *  eso. false: se pausa al apagar la pantalla (en la miniatura sobre otras apps sí sigue). */
    const val YT_BG_PLAY = false   // (18-dic-2026: apagado a pedido, por las reglas de YouTube; se prende de nuevo si
                                   //  YouTube algún día lo permite: también hay que quitar los <!-- --> del manifiesto)
    private var imeWatch: android.view.ViewTreeObserver.OnGlobalLayoutListener? = null
    private var lastUsableBottom = -1
    /** 🗣️ (18-dic-2026) YT_PAUSE_ON_VOICE: cuando la IA empieza a HABLAR (en el chat con ▶, con o sin avatar, o en voz a
     *  voz), la miniatura se PAUSA para que no se crucen las voces; cuando la IA termina (o la cortas con el botón
     *  cuadrado ⏹), sigue reproduciendo SOLA. También mientras TÚ grabas un mensaje con el micrófono del chat. Si tú la habías pausado a mano, no se vuelve a reproducir sola.
     *  (Usa la misma señal que mueve la boca del avatar: «la IA está hablando».) false: como en la 736. */
    const val YT_PAUSE_ON_VOICE = true
    /** «¿La IA está hablando?» (lo pone MainActivity). */
    @Volatile var speakingSource: (() -> Boolean)? = null
    private var playing = false
    private var pausedByVoice = false
    private var lastSpokeAt = 0L
    private val voiceWatch = object : Runnable {
        override fun run() {
            if ((card == null && pipWeb == null) || !YT_PAUSE_ON_VOICE) return
            val now = android.os.SystemClock.elapsedRealtime()
            val speaking = runCatching { speakingSource?.invoke() == true }.getOrDefault(false)
            if (speaking) lastSpokeAt = now
            if (speaking && playing && !pausedByVoice) {
                pausedByVoice = true
                runCatching { (web ?: pipWeb)?.evaluateJavascript("try{player.pauseVideo()}catch(e){}", null) }
                ev("🔇 habla la IA (o grabas con el micrófono): video en pausa")
            } else if (!speaking && pausedByVoice && now - lastSpokeAt > 700L) {
                // (se espera un poquito: entre frase y frase la voz se corta un instante)
                pausedByVoice = false
                runCatching { (web ?: pipWeb)?.evaluateJavascript("try{player.playVideo()}catch(e){}", null) }
                ev("▶️ terminó la voz: el video sigue")
            }
            voiceH.postDelayed(this, 200L)
        }
    }
    /** (la vigilancia de la voz y la miniatura del sistema usan su propio reloj: cerrar una miniatura no apaga la otra) */
    private val voiceH = Handler(Looper.getMainLooper())
    private val pipH = Handler(Looper.getMainLooper())
    private var rootSizeWatch: View.OnLayoutChangeListener? = null
    private var watchedRoot: View? = null
    private var stashed = 0   // 0 = visible · -1 = escondida a la izquierda · 1 = escondida a la derecha
    private var stashTab: TextView? = null
    private var dismissTarget: TextView? = null

    /** La caja de la miniatura: deja pasar los toques al video y a los botones, pero si el dedo se MUEVE, la arrastra. */
    private class DragFrame(ctx: android.content.Context) : FrameLayout(ctx) {
        private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
        private val cr = android.graphics.Rect(); private val me = IntArray(2); private val it2 = IntArray(2)
        /** (la barra de escritura del chat, en las coordenadas de la miniatura; null = no se cruzan) */
        private fun composerRect(): android.graphics.Rect? {
            if (!YT_BEHIND_COMPOSER) return null
            val comp = (context as? Activity)?.findViewById<View>(com.paulrj.cumulusia.R.id.chat_composer) ?: return null
            if (!comp.isShown) return null
            getLocationOnScreen(me); comp.getLocationOnScreen(it2)
            cr.set(it2[0] - me[0], it2[1] - me[1], it2[0] - me[0] + comp.width, it2[1] - me[1] + comp.height)
            return if (cr.intersects(0, 0, width, height)) cr else null
        }
        override fun dispatchDraw(canvas: android.graphics.Canvas) {
            val r = composerRect()
            if (r == null) { super.dispatchDraw(canvas); return }
            val save = canvas.save()
            canvas.clipOutRect(r)   // (la parte que queda sobre la barra de escritura no se dibuja: queda «detrás»)
            super.dispatchDraw(canvas)
            canvas.restoreToCount(save)
        }
        override fun draw(canvas: android.graphics.Canvas) {
            val r = composerRect()
            if (r == null) { super.draw(canvas); return }
            val save = canvas.save(); canvas.clipOutRect(r); super.draw(canvas); canvas.restoreToCount(save)
        }
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            // (un toque que cae sobre la barra de escritura es para la barra, no para la miniatura)
            if (e.actionMasked == MotionEvent.ACTION_DOWN) composerRect()?.let { r ->
                if (r.contains(e.x.toInt(), e.y.toInt())) return false
            }
            return super.dispatchTouchEvent(e)
        }
        private var sx = 0f; private var sy = 0f; private var tx0 = 0f; private var ty0 = 0f; private var dragging = false
        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            if (expanded) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; tx0 = translationX; ty0 = translationY; dragging = false }
                MotionEvent.ACTION_MOVE -> if (!dragging && (kotlin.math.abs(e.rawX - sx) > slop || kotlin.math.abs(e.rawY - sy) > slop)) {
                    dragging = true; onPipDragStart(this); return true
                }
            }
            return dragging
        }
        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (expanded) return super.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; tx0 = translationX; ty0 = translationY; dragging = false; return true }
                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && (kotlin.math.abs(e.rawX - sx) > slop || kotlin.math.abs(e.rawY - sy) > slop)) { dragging = true; onPipDragStart(this) }
                    if (dragging) { translationX = tx0 + e.rawX - sx; translationY = ty0 + e.rawY - sy; onPipDragMove(this) }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) onPipRelease(this) else if (stashed != 0) unstash(this)
                    dragging = false; return true
                }
            }
            return true
        }
    }

    private fun onPipDragStart(c: View) {
        stashTab?.visibility = View.GONE
        val a = host ?: return
        val root = c.parent as? ViewGroup ?: return
        if (YT_LIKE_YOUTUBE) {
            // 💊 «✕ Cerrar»: encima de la barra de escritura (teclado cerrado) o justo arriba del teclado (abierto)
            if (dismissTarget == null) {
                dismissTarget = TextView(a).apply {
                    text = "✕  " + com.paulrj.cumulusia.manager.LanguageManager.text(a, "Cerrar")
                    setTextColor(Color.WHITE); textSize = 15f; gravity = Gravity.CENTER
                    setPadding(dp(a, 18f), dp(a, 8f), dp(a, 18f), dp(a, 8f))
                    background = GradientDrawable().apply { cornerRadius = dp(a, 22f).toFloat(); setColor(0xE6303038.toInt()) }
                    elevation = dp(a, 14f).toFloat()
                }
                root.addView(dismissTarget, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
            }
            (dismissTarget?.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.bottomMargin = if (YT_IME_AWARE) {
                    // (justo arriba del teclado si está abierto; si no, encima de la barra de escritura)
                    val cover = root.height - usableBottom(root)
                    if (keyboardOpen(root)) cover + dp(a, 8f) else cover + composerHeight(a) + dp(a, 10f)
                } else if (keyboardOpen(root)) dp(a, 8f) else composerHeight(a) + dp(a, 10f)
                dismissTarget?.layoutParams = lp
            }
            dismissTarget?.apply {
                visibility = View.VISIBLE; alpha = 0f; bringToFront(); animate().alpha(1f).setDuration(150).start()
            }
            return
        }
        if (dismissTarget == null) {
            dismissTarget = TextView(a).apply {
                text = "✕"; setTextColor(Color.WHITE); textSize = 22f; gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xCC202028.toInt()); setStroke(dp(a, 2f), 0x88FFFFFF.toInt()) }
                elevation = dp(a, 14f).toFloat()
            }
            val sz = dp(a, 58f)
            root.addView(dismissTarget, FrameLayout.LayoutParams(sz, sz, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(a, 40f) })
        }
        dismissTarget?.apply { visibility = View.VISIBLE; alpha = 0f; animate().alpha(1f).setDuration(150).start() }
    }

    /** (¿la soltó sobre la ✕ de abajo?) */
    private fun overDismiss(c: View): Boolean {
        val root = c.parent as? View ?: return false
        val a = host ?: return false
        val cy = c.y + c.height / 2f
        if (YT_LIKE_YOUTUBE) {
            val t = dismissTarget ?: return false
            // (el centro de la miniatura llegó a la altura de la píldora, o más abajo)
            return cy > t.y - dp(a, 30f)
        }
        return cy > root.height - dp(a, 150f)
    }

    /** ¿El teclado está abierto? (la pantalla de la app quedó bastante más baja que la del teléfono) */
    private fun keyboardOpen(root: View): Boolean {
        if (YT_IME_AWARE) return imeBottom(root) > 0
        val full = root.rootView?.height ?: return false
        return full > 0 && root.height < full * 0.80f
    }

    /** Cuánto tapa el teclado (alto del teclado en pantalla; 0 si está cerrado). */
    private fun imeBottom(root: View): Int = runCatching {
        root.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.ime())?.bottom ?: 0
    }.getOrDefault(0)

    /** Hasta dónde (en las coordenadas de la miniatura) se puede ver: arriba del teclado o de la barra de navegación. */
    private fun usableBottom(root: View): Int {
        if (!YT_IME_AWARE) return root.height
        val wi = root.rootWindowInsets ?: return root.height
        val cover = maxOf(runCatching { wi.getInsets(android.view.WindowInsets.Type.ime()).bottom }.getOrDefault(0),
            runCatching { wi.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom }.getOrDefault(0))
        val loc = IntArray(2); root.getLocationOnScreen(loc)
        val screenH = root.rootView?.height ?: return root.height
        // (lo que tapa el teclado medido en la pantalla, pasado a las coordenadas de la app)
        return minOf(root.height, screenH - cover - loc[1])
    }

    /** El alto de la barra de escritura del chat (0 si no está). */
    private fun composerHeight(a: Activity): Int {
        val comp = a.findViewById<View>(com.paulrj.cumulusia.R.id.chat_composer) ?: return 0
        return if (comp.isShown) comp.height else 0
    }

    /** La miniatura quedó tapada por el teclado (o fuera de la pantalla): vuelve sola, justo arriba. */
    private fun pullIntoView(c: View, animate: Boolean) {
        val a = host ?: return
        val root = c.parent as? View ?: return
        if (expanded) return
        if (stashed != 0 && !YT_IME_AWARE) return
        val m = dp(a, 10f).toFloat()
        val maxY = usableBottom(root) - c.height - m
        val minY = dp(a, 70f).toFloat()
        if (c.y > maxY || c.y < minY) {
            val ty = c.y.coerceIn(minY, maxOf(minY, maxY)) - c.top
            if (animate) c.animate().translationY(ty).setDuration(200).start() else c.translationY = ty
        }
    }

    private fun onPipDragMove(c: View) {
        c.invalidate()
        val near = overDismiss(c)
        dismissTarget?.let { t -> val k = if (near) 1.25f else 1f; t.scaleX = k; t.scaleY = k }
    }

    private fun onPipRelease(c: View) {
        val a = host ?: return
        val root = c.parent as? View ?: return
        dismissTarget?.animate()?.alpha(0f)?.setDuration(150)?.withEndAction { dismissTarget?.visibility = View.GONE }?.start()
        // ✕ abajo: se cierra
        if (overDismiss(c)) {
            ev("👇 la arrastraste hasta abajo: miniatura cerrada")
            c.animate().translationY(c.translationY + dp(a, 200f)).alpha(0f).setDuration(180).withEndAction { close() }.start()
            return
        }
        val tab = dp(a, 30f).toFloat(); val m = dp(a, 10f).toFloat()
        val w = c.width.toFloat(); val pw = root.width.toFloat()
        // altura: dentro de la pantalla (debajo de la barra de arriba)
        val ub = usableBottom(root)
        val minY = dp(a, 70f).toFloat(); val maxY = ub - c.height - m
        // ⌨️ (YT_IME_AWARE) la soltó sobre el teclado: se ABRE (aunque estuviera escondida) y sube justo arriba
        val onKeyboard = YT_IME_AWARE && keyboardOpen(root) && c.y + c.height * 0.5f > ub
        val ty = (c.y.coerceIn(minY, maxOf(minY, maxY))) - c.top
        // ‹ › escondida a un lado (más de un tercio afuera)
        val targetX: Float = if (onKeyboard) {
            stashed = 0; stashTab?.visibility = View.GONE
            ev("⌨️ la soltaste sobre el teclado: se abre arriba del teclado")
            if (c.x + w / 2f < pw / 2f) m else pw - w - m
        } else when {
            c.x < -w * 0.33f -> { stashed = -1; -(w - tab) }
            c.x + w > pw + w * 0.33f -> { stashed = 1; pw - tab }
            else -> { stashed = 0; if (c.x + w / 2f < pw / 2f) m else pw - w - m }
        }
        c.animate().translationX(targetX - c.left).translationY(ty).setDuration(200).withEndAction { showStashTab(c) }.start()
        if (stashed != 0) ev(if (stashed < 0) "‹ escondida a la izquierda (sigue sonando)" else "› escondida a la derecha (sigue sonando)")
    }

    /** La pestañita con flecha cuando está escondida (tocándola vuelve). */
    private fun showStashTab(c: View) {
        val a = host ?: return
        val box = c as? FrameLayout ?: return
        if (stashed == 0) { stashTab?.visibility = View.GONE; return }
        val t = stashTab ?: TextView(a).apply {
            setTextColor(Color.WHITE); textSize = 22f; gravity = Gravity.CENTER
            setBackgroundColor(0xCC15151F.toInt())
            stashTab = this
        }
        if (t.parent == null) box.addView(t, FrameLayout.LayoutParams(dp(a, 30f), ViewGroup.LayoutParams.MATCH_PARENT))
        t.text = if (stashed > 0) "‹" else "›"
        t.layoutParams = (t.layoutParams as FrameLayout.LayoutParams).apply { gravity = if (stashed > 0) Gravity.START else Gravity.END }
        t.setOnClickListener { unstash(c) }
        t.visibility = View.VISIBLE
        t.bringToFront()
    }

    private fun unstash(c: View) {
        val a = host ?: return
        val root = c.parent as? View ?: return
        val m = dp(a, 10f).toFloat()
        val targetX = if (stashed < 0) m else root.width - c.width - m
        stashed = 0
        stashTab?.visibility = View.GONE
        c.animate().translationX(targetX - c.left).setDuration(200).start()
        ev("↩️ volvió a la pantalla")
    }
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

    fun isShowing() = card != null || pipWeb != null
    fun isExpanded() = card != null && expanded
    fun shrink() { if (expanded) toggleSize() }

    /** (al salir de Cumulus) pausa el video: YouTube no deja que suene con la app minimizada. */
    fun onHostStop() {
        hostVisible = false
        // ⏸️ (YT_PIP_PAUSE_OUTSIDE) saliste de Cumulus con la miniatura del sistema: se pausa (se mira un instante después,
        //    porque si solo la agrandaste a pantalla completa también se tapa Cumulus, y ahí NO se pausa)
        if ((YT_PIP_PAUSE_OUTSIDE || YT_PIP_CLOSE_OUTSIDE) && pipWeb != null) { pipH.removeCallbacks(outsideCheck); pipH.postDelayed(outsideCheck, 800L) }
        val w = web ?: return
        runCatching { w.evaluateJavascript("try{player.pauseVideo()}catch(e){}", null); w.onPause() }
        ev("⏸️ saliste de Cumulus: video en pausa")
    }

    fun onHostResume() { hostVisible = true; pipH.removeCallbacks(outsideCheck); runCatching { web?.onResume() } }

    /** ⏸️ (18-dic-2026) YT_PIP_PAUSE_OUTSIDE: cuando SALES de Cumulus (a WhatsApp, a la pantalla de inicio…) con la
     *  miniatura del sistema abierta, el video se PAUSA (cualquier video). La miniatura se queda: ▶ y sigue. Dentro de
     *  Cumulus (encima del teclado, del chat) todo sigue igual, y agrandarla a pantalla completa no la pausa.
     *  Así Cumulus no da gratis lo que YouTube reserva para Premium (la música en miniatura fuera de la app).
     *  false: sigue sonando sobre otras apps, como en la 746. */
    const val YT_PIP_PAUSE_OUTSIDE = true
    /** ✕ (18-dic-2026) YT_PIP_CLOSE_OUTSIDE: la miniatura funciona SOLO DENTRO de Cumulus: si sales de Cumulus (a WhatsApp,
     *  a la pantalla de inicio, a otra app…) la miniatura se CIERRA. Al volver, tocas el enlace de nuevo. Agrandarla a
     *  pantalla completa no la cierra, y apagar la pantalla solo la pausa. Para quien quiera escuchar fuera de Cumulus:
     *  «↗ YouTube» (con su propia cuenta). false: solo se pausa al salir (como en la 747). */
    const val YT_PIP_CLOSE_OUTSIDE = true
    @Volatile private var hostVisible = true
    private val outsideCheck = Runnable {
        val act = pipRef?.get()
        // (pantalla apagada NO es salir de Cumulus: ahí solo se pausa, en YtPipActivity.onStop)
        val screenOn = runCatching { (act?.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager).isInteractive }.getOrDefault(true)
        if (YT_PIP_CLOSE_OUTSIDE && screenOn && !hostVisible && pipWeb != null && act != null && act.isInPictureInPictureMode) {
            ev("✕ saliste de Cumulus: miniatura cerrada (YT_PIP_CLOSE_OUTSIDE)")
            closePip()
        } else if (YT_PIP_PAUSE_OUTSIDE && !hostVisible && pipWeb != null && act != null && act.isInPictureInPictureMode) {
            runCatching { pipWeb?.evaluateJavascript("try{player.pauseVideo()}catch(e){}", null) }
            pausedByVoice = false
            ev("⏸️ saliste de Cumulus: video en pausa (YT_PIP_PAUSE_OUTSIDE)")
        }
    }
    /** (la miniatura volvió a achicarse: si Cumulus no está detrás —por ejemplo saliste al inicio desde pantalla completa— se pausa) */
    internal fun onPipEntered() {
        if ((YT_PIP_PAUSE_OUTSIDE || YT_PIP_CLOSE_OUTSIDE) && pipWeb != null) { pipH.removeCallbacks(outsideCheck); pipH.postDelayed(outsideCheck, 800L) }
    }

    /** Cerrar dejando anotado el motivo en el diagnóstico. */
    fun closeBecause(why: String) { if (isShowing()) { ev(why); close() } }

    /** Cierra las dos: la de dentro de Cumulus y la del sistema. */
    fun close() { closeCard(); closePip() }

    /** (MainActivity se cierra) al cerrar Cumulus del todo se cierra también la del sistema; si Android solo rehace la
     *  pantalla (cambio de modo oscuro, idioma…) la del sistema sigue sonando. */
    fun onHostDestroy(finishing: Boolean) { closeCard(); if (finishing) closePip() }

    /** Cierra solo la miniatura de dentro de Cumulus. */
    private fun closeCard() {
        main.removeCallbacksAndMessages(null)
        if (pipWeb == null) voiceH.removeCallbacks(voiceWatch)
        runCatching { web?.evaluateJavascript("try{player.stopVideo()}catch(e){}", null) }
        runCatching { web?.destroy() }
        runCatching { (card?.parent as? ViewGroup)?.removeView(card) }
        runCatching { (dismissTarget?.parent as? ViewGroup)?.removeView(dismissTarget) }
        runCatching { rootSizeWatch?.let { watchedRoot?.removeOnLayoutChangeListener(it) } }
        runCatching { imeWatch?.let { watchedRoot?.viewTreeObserver?.removeOnGlobalLayoutListener(it) } }
        imeWatch = null
        rootSizeWatch = null; watchedRoot = null
        web = null; card = null; host = null; expanded = false; loaded = false
        stashed = 0; stashTab = null; dismissTarget = null
    }

    private fun openExternal(activity: Activity, url: String) {
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun dp(a: Activity, v: Float) = (v * a.resources.displayMetrics.density).toInt()

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility", "AddJavascriptInterface")
    private fun show(a: Activity, t: Target, url: String) {
        // 📺 (YT_SYSTEM_PIP) la miniatura del sistema, como la de YouTube
        if (YT_SYSTEM_PIP && canSystemPip(a)) { closeCard(); launchPip(a, t, url); return }
        if (YT_SYSTEM_PIP) ev("ℹ️ la miniatura del sistema no está disponible (o está desactivada para Cumulus): uso la de antes")
        closePip()
        closeCard()
        host = a; curUrl = url; loaded = false; expanded = false
        ev("▶️ abro en la miniatura: " + (t.videoId?.let { "video $it" } ?: "") + (t.listId?.let { " · lista $it" } ?: "") +
            (if (t.more.isNotEmpty()) " · y ${t.more.size} más en fila" else ""))
        val root = a.findViewById<ViewGroup>(android.R.id.content) ?: run { openExternal(a, url); return }
        val c = (if (YT_PIP_GESTURES) DragFrame(a) else FrameLayout(a)).apply {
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
        val grow = btn("⤢") { toggleSize() }
        val cls = btn("✕") { ev("✕ cerraste la miniatura"); close() }
        val grip = TextView(a).apply { text = "⠿"; setTextColor(0x99FFFFFF.toInt()); textSize = 16f; setPadding(dp(a, 2f), 0, dp(a, 6f), 0) }
        if (YT_DRAG_FIX) {
            bar.addView(grip)
            bar.addView(yt)
            bar.addView(View(a), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))   // (espacio para arrastrar)
        } else bar.addView(yt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(grow)
        bar.addView(cls)
        col.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 34f)))
        // ── el video ──
        val w = WebView(a).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = WebChromeClient()
            // 🛡️ (YT_RENDER_GUARD) el navegador del video se cayó: se cierra solo la miniatura (Cumulus sigue)
            if (YT_RENDER_GUARD) webViewClient = object : android.webkit.WebViewClient() {
                override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                    val why = if (detail?.didCrash() == true) "se cayó" else "Android lo cerró para liberar memoria"
                    ev("🛡️ el navegador del video $why: cierro solo la miniatura (Cumulus sigue)")
                    main.post { close() }
                    return true   // (true = la app se hace cargo: Android NO cierra Cumulus)
                }
                // (si tocas el logo de YouTube dentro del video, se abre afuera como antes, no dentro de la miniatura)
                override fun shouldOverrideUrlLoading(view: WebView?, req: android.webkit.WebResourceRequest?): Boolean {
                    val u = req?.url ?: return false
                    if (req.isForMainFrame && u.scheme in setOf("http", "https") && u.host != a.packageName) {
                        runCatching { a.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        return true
                    }
                    return false
                }
            }
            addJavascriptInterface(Bridge(), "Cu")
        }
        col.addView(w, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        c.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        card = c; web = w
        root.addView(c, smallParams(a))
        if (YT_LIKE_YOUTUBE) {
            // ⌨️ el teclado se abre: si la tapa, la miniatura sube sola justo arriba del teclado
            val l = View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                if ((bottom - top) != (oldBottom - oldTop)) card?.let { cc -> cc.post { pullIntoView(cc, true) } }
            }
            root.addOnLayoutChangeListener(l); rootSizeWatch = l; watchedRoot = root
            if (YT_IME_AWARE) {
                // (en Android 15 la pantalla no se achica con el teclado: se mira cuándo cambia lo que tapa el teclado)
                lastUsableBottom = -1
                val g = android.view.ViewTreeObserver.OnGlobalLayoutListener {
                    val ub = usableBottom(root)
                    if (ub != lastUsableBottom) { lastUsableBottom = ub; card?.let { cc -> cc.post { pullIntoView(cc, true) } } }
                }
                root.viewTreeObserver.addOnGlobalLayoutListener(g); imeWatch = g
            }
        } else if (YT_BEHIND_COMPOSER) {
            // ⌨️ el teclado se abre o se cierra: la pantalla de la app cambia de alto → la miniatura se queda donde estaba
            val l = View.OnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                val dh = (bottom - top) - (oldBottom - oldTop)
                val cc = card
                if (cc != null && dh != 0 && oldBottom - oldTop > 0 && !expanded) cc.translationY -= dh
                cc?.invalidate()
            }
            root.addOnLayoutChangeListener(l); rootSizeWatch = l; watchedRoot = root
        }
        // 🖐️ arrastrar desde la barra · 🩺 mantener apretada la barra = diagnóstico
        if (YT_DRAG_FIX && !YT_PIP_GESTURES) {
            // 🖐️ arrastrar desde cualquier parte de la barra (botones incluidos: si el dedo se mueve, arrastra)
            val slop = android.view.ViewConfiguration.get(a).scaledTouchSlop
            var sx = 0f; var sy = 0f; var tx0 = 0f; var ty0 = 0f; var dragging = false
            val drag = View.OnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; tx0 = c.translationX; ty0 = c.translationY; dragging = false; false }
                    MotionEvent.ACTION_MOVE -> {
                        val ddx = e.rawX - sx; val ddy = e.rawY - sy
                        if (!dragging && (kotlin.math.abs(ddx) > slop || kotlin.math.abs(ddy) > slop)) {
                            dragging = true
                            // (era un arrastre, no un toque: se cancela el toque del botón)
                            runCatching { v.onTouchEvent(MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }) }
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                        if (dragging) {
                            c.translationX = tx0 + ddx; c.translationY = ty0 + ddy
                            keepOnScreen(c)
                        }
                        dragging
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val was = dragging; dragging = false; was }
                    else -> dragging
                }
            }
            bar.setOnTouchListener(drag); grip.setOnTouchListener(drag)
            yt.setOnTouchListener(drag); grow.setOnTouchListener(drag); cls.setOnTouchListener(drag)
            for (i in 0 until bar.childCount) bar.getChildAt(i).let { ch -> if (ch !is TextView) ch.setOnTouchListener(drag) }
            bar.isClickable = true
            grip.setOnLongClickListener { showDiag(a); true }
        } else {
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
        }
        // 🩺 (18-dic-2026, YT_NO_LONGPRESS) ya no se abre manteniendo apretada la barra: chocaba con arrastrar (al tomar
        //    la miniatura el dedo queda quieto un instante y se abría el diagnóstico). Ahora: escribe en el chat
        //    «diagnóstico de la miniatura». false: como en la 733.
        if (!YT_NO_LONGPRESS) bar.setOnLongClickListener { showDiag(a); true }
        val origin = "https://" + a.packageName
        val html = playerHtml(origin, t)
        w.loadDataWithBaseURL("$origin/", html, "text/html", "utf-8", null)
        // 🗣️ (YT_PAUSE_ON_VOICE) vigila si la IA habla, para pausar y seguir solo
        playing = false; pausedByVoice = false; lastSpokeAt = 0L
        if (YT_PAUSE_ON_VOICE) { voiceH.removeCallbacks(voiceWatch); voiceH.postDelayed(voiceWatch, 500L) }
        // ⏱️ si en 5 s no cargó: se abre la app de YouTube (como antes)
        main.postDelayed({
            if (card === c && !loaded) { ev("⏱️ no cargó en ${LOAD_TIMEOUT_MS / 1000} s: lo abro en YouTube"); host?.let { openExternal(it, curUrl) }; close() }
        }, LOAD_TIMEOUT_MS)
    }

    /** La página del reproductor de YouTube (la misma para las dos miniaturas). */
    private fun playerHtml(origin: String, t: Target): String {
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
        return html
    }

    /** (que la miniatura no se salga de la pantalla al arrastrarla) */
    private fun keepOnScreen(c: View) {
        val p = c.parent as? View ?: return
        val minX = -c.left.toFloat(); val maxX = (p.width - c.right).toFloat()
        val minY = -c.top.toFloat(); val maxY = (p.height - c.bottom).toFloat()
        c.translationX = c.translationX.coerceIn(minOf(minX, maxX), maxOf(minX, maxX))
        c.translationY = c.translationY.coerceIn(minOf(minY, maxY), maxOf(minY, maxY))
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
        stashed = 0; stashTab?.visibility = View.GONE
        c.layoutParams = if (expanded) bigParams(a) else smallParams(a)
        ev(if (expanded) "⤢ agrandada" else "⤡ achicada")
    }

    /** 🩺 «diagnóstico de la miniatura» (desde el chat). */
    fun showDiagnostics(a: Activity) { a.runOnUiThread { showDiag(a) } }

    private fun showDiag(a: Activity) {
        val txt = "▶️ Miniatura de YouTube\nInterruptor YT_IN_APP: " + (if (YT_IN_APP) "encendido" else "apagado") +
            "\nAhora: " + (if (card != null) (if (loaded) "video cargado" else "cargando…") else "cerrada") +
            "\nMiniatura del sistema (YT_SYSTEM_PIP): " + (if (!YT_SYSTEM_PIP) "apagada" else if (canSystemPip(a)) "disponible" else "NO disponible (desactivada en Ajustes o el teléfono no la tiene)") +
            " · ahora: " + (if (pipWeb != null) (if (pipLoaded) "video cargado" else "cargando…") else "cerrada") +
            "\nSonar con la pantalla apagada (YT_BG_PLAY): " + (if (YT_BG_PLAY) "encendido" else "apagado") +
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

    // ════════════════════════════════════════════════════════════════════════════
    // 📺 (18-dic-2026) YT_SYSTEM_PIP: la miniatura del sistema (YtPipActivity)
    // ════════════════════════════════════════════════════════════════════════════
    private var pipRef: java.lang.ref.WeakReference<Activity>? = null
    internal var pipWeb: WebView? = null
        private set
    private var pipLoaded = false
    private var pipUrl = ""
    /** (avisa a la pantalla de la miniatura que cambió pausa/sonando, para el botón de pausa de Android) */
    internal var onPipPlaying: ((Boolean) -> Unit)? = null

    /** ¿Este teléfono tiene miniatura del sistema y Cumulus la tiene permitida? */
    fun canSystemPip(a: android.content.Context): Boolean {
        return runCatching {
            val hasIt = a.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
            val ops = a.getSystemService(android.content.Context.APP_OPS_SERVICE) as android.app.AppOpsManager
            hasIt && ops.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_PICTURE_IN_PICTURE, android.os.Process.myUid(),
                a.packageName) == android.app.AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }

    private fun launchPip(a: Activity, t: Target, url: String) {
        ev("📺 abro en la miniatura del sistema: " + (t.videoId?.let { "video $it" } ?: "") + (t.listId?.let { " · lista $it" } ?: "") +
            (if (t.more.isNotEmpty()) " · y ${t.more.size} más en fila" else ""))
        pipLaunchAt = android.os.SystemClock.elapsedRealtime()
        val i = Intent(a, YtPipActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(YtPipActivity.EX_URL, url)
            .putExtra(YtPipActivity.EX_VIDEO, t.videoId)
            .putExtra(YtPipActivity.EX_LIST, t.listId)
            .putExtra(YtPipActivity.EX_MORE, t.more.toTypedArray())
        runCatching { a.startActivity(i) }.onFailure { e ->
            ev("❌ no se pudo abrir la miniatura del sistema (${e.javaClass.simpleName}): lo abro en YouTube"); openExternal(a, url)
        }
    }

    /** (MainActivity: «¿se acaba de abrir la miniatura del sistema?» — mientras se abre, Cumulus queda tapado un instante y
     *  eso NO cuenta como salir de la app: no se apaga la voz a voz, ni el avatar visión, ni cuenta para el bloqueo) */
    @Volatile private var pipLaunchAt = 0L
    fun isLaunchingPip(): Boolean = android.os.SystemClock.elapsedRealtime() - pipLaunchAt < 2500L

    /** La pantalla de la miniatura del sistema arma su reproductor y carga el video. */
    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    internal fun pipLoad(act: Activity, w: WebView, url: String, t: Target) {
        pipRef = java.lang.ref.WeakReference(act)
        if (pipWeb !== w) {
            pipWeb = w
            w.setBackgroundColor(Color.BLACK)
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.settings.mediaPlaybackRequiresUserGesture = false
            w.webChromeClient = WebChromeClient()
            w.webViewClient = object : android.webkit.WebViewClient() {
                override fun onRenderProcessGone(view: WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                    val why = if (detail?.didCrash() == true) "se cayó" else "Android lo cerró para liberar memoria"
                    ev("🛡️ el navegador del video $why: cierro la miniatura del sistema (Cumulus sigue)")
                    pipH.post { closePip() }
                    return true
                }
                override fun shouldOverrideUrlLoading(view: WebView?, req: android.webkit.WebResourceRequest?): Boolean {
                    val u = req?.url ?: return false
                    if (req.isForMainFrame && u.scheme in setOf("http", "https") && u.host != act.packageName) {
                        runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        return true
                    }
                    return false
                }
            }
            w.addJavascriptInterface(PipBridge(), "Cu")
        }
        pipH.removeCallbacksAndMessages(null)
        pipUrl = url; pipLoaded = false
        pipHasQueue = t.listId != null || t.more.isNotEmpty()
        val origin = "https://" + act.packageName
        w.loadDataWithBaseURL("$origin/", playerHtml(origin, t), "text/html", "utf-8", null)
        playing = false; pausedByVoice = false; lastSpokeAt = 0L
        if (YT_PAUSE_ON_VOICE) { voiceH.removeCallbacks(voiceWatch); voiceH.postDelayed(voiceWatch, 500L) }
        pipH.postDelayed({
            if (pipWeb === w && !pipLoaded) {
                ev("⏱️ no cargó en ${LOAD_TIMEOUT_MS / 1000} s: lo abro en YouTube")
                val u = pipUrl; closePip(); openExternal(act, u)
            }
        }, LOAD_TIMEOUT_MS)
    }

    /** Botón de pausa / reproducir de la miniatura (y del aviso). */
    internal fun pipToggle() {
        runCatching { pipWeb?.evaluateJavascript("try{if(player.getPlayerState()==1)player.pauseVideo();else player.playVideo()}catch(e){}", null) }
        pausedByVoice = false
    }

    internal fun pipUrlNow() = pipUrl

    /** ⏮⏭ (18-dic-2026) YT_PIP_PREV_NEXT: en la miniatura del sistema hay ⏮ (anterior) · ⏯ · ⏭ (siguiente), con UN toque.
     *  • ⏭ pasa a la siguiente canción de la fila (búsquedas, listas); con un video suelto queda gris (no hay siguiente).
     *  • ⏮ vuelve a la canción anterior; si es la primera (o un video suelto), la empieza de nuevo.
     *  (Mantenerlos apretados para adelantar/retroceder no se puede: Android solo deja tocarlos.)
     *  false: solo ⏯, como en la 743. */
    const val YT_PIP_PREV_NEXT = true
    private var pipHasQueue = false
    internal fun pipHasQueue() = pipHasQueue

    internal fun pipNext() {
        ev("⏭ siguiente (miniatura del sistema)")
        runCatching { pipWeb?.evaluateJavascript("try{var l=player.getPlaylist(),i=player.getPlaylistIndex();if(l&&i<l.length-1)player.nextVideo()}catch(e){}", null) }
        pausedByVoice = false
    }

    internal fun pipPrev() {
        ev("⏮ anterior (miniatura del sistema)")
        runCatching { pipWeb?.evaluateJavascript("try{var l=player.getPlaylist(),i=player.getPlaylistIndex();if(l&&i>0)player.previousVideo();else player.seekTo(0,true)}catch(e){}", null) }
        pausedByVoice = false
    }

    /** Cierra la miniatura del sistema (y su aviso). */
    fun closePip() {
        pipH.removeCallbacksAndMessages(null)
        if (card == null) voiceH.removeCallbacks(voiceWatch)
        val w = pipWeb
        pipWeb = null; pipLoaded = false
        runCatching { w?.evaluateJavascript("try{player.stopVideo()}catch(e){}", null) }
        runCatching { w?.destroy() }
        val act = pipRef?.get(); pipRef = null
        runCatching { act?.let { if (!it.isFinishing) it.finishAndRemoveTask() } }
        runCatching { act?.let { YtPlayService.stop(it) } }
        if (w != null) ev("✕ miniatura del sistema cerrada")
    }

    /** (la pantalla de la miniatura se cerró por su cuenta: la ✕ de Android) */
    internal fun pipGone(act: Activity) {
        if (pipRef?.get() === act) { pipRef = null; closePip() }
    }

    internal fun evPip(s: String) = ev(s)

    private class PipBridge {
        @JavascriptInterface fun ready() { pipH.post { pipLoaded = true; ev("✅ video cargado en la miniatura del sistema") } }
        @JavascriptInterface fun state(s: Int) {
            val n = when (s) { -1 -> "sin empezar"; 0 -> "terminó"; 1 -> "sonando"; 2 -> "en pausa"; 3 -> "cargando"; 5 -> "listo"; else -> "$s" }
            pipH.post {
                if (s == 1) pipLoaded = true
                if (s == 1) playing = true else if (s == 0 || s == 2) playing = false
                runCatching { onPipPlaying?.invoke(playing) }
                ev("🎞️ $n (miniatura del sistema)")
            }
        }
        @JavascriptInterface fun error(code: Int) {
            pipH.post {
                ev("❌ ${errName(code)} (código $code): lo abro en YouTube")
                val a = pipRef?.get(); val u = pipUrl
                closePip()
                if (a != null && u.isNotBlank()) openExternal(a, u)
            }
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
            main.post {
                if (s == 1) loaded = true
                if (s == 1) playing = true else if (s == 0 || s == 2) playing = false
                // (si la pausaste tú a mano mientras no hablaba la IA, queda en pausa: solo sigue sola si la pausó la voz)
                ev("🎞️ $n")
            }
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
