package com.paulrj.cumulusia.manager

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * 🔥 (2-dic-2026) MONITOR DE CALOR (panel izquierdo → TEMPERATURA GENERAL → «🔥 Monitor de calor»)
 * Mide, cada 2 segundos y solo mientras está encendido, qué parte de la app está trabajando más:
 *  • CPU de CADA HILO de la app (lee /proc/self/task: es exacto) y los agrupa por componente (avatar, visión, IA…).
 *  • Avatar: cuántos cuadros por segundo dibuja y cuántos milisegundos tarda cada cuadro (lo mide el AvatarDrawable).
 *  • GPU: el % de todo el teléfono (no se puede separar por componente).
 *  • NPU: no tiene medidor; se ve por el consumo (mA) mientras la IA de chat genera en la NPU.
 *  • Consumo del teléfono (mA y W), temperatura de la batería y «margen térmico» de Android.
 *  • Promedios según lo que estaba pasando (IA generando o en espera, visión prendida o apagada, voz, micrófono).
 *  • 🧪 Prueba sin avatar: lo oculta 30 s y compara el consumo con y sin él (la forma más precisa de ver cuánto calienta).
 * No toca nada de la app: solo lee. Se apaga solo a los 20 minutos (o con «Detener»).
 */
object HeatMonitor {
    private const val TAG = "HeatMonitor"
    private const val EVERY_MS = 2000L
    // (2-dic-2026: 20 → 60 minutos, para sesiones largas)
    private const val AUTO_STOP_MS = 60 * 60_000L
    private const val KEEP = 1800   // muestras guardadas (60 min)

    // ---------------- 🎭 Medidor del avatar (lo llama el AvatarDrawable en cada cuadro) ----------------
    private val avFrames = AtomicLong()
    private val avNs = AtomicLong()
    /** Lo llama el AvatarDrawable después de dibujar un cuadro: [ns] = cuánto tardó en prepararlo. */
    fun avatarFrame(ns: Long) { if (running) { avFrames.incrementAndGet(); avNs.addAndGet(ns) } }
    /** 🧪 true = el avatar no se dibuja (solo durante la prueba sin avatar). */
    @Volatile var avatarPaused = false
        private set

    // ---------------- Lo que la pantalla de chat le cuenta ----------------
    class State(
        val aiBusy: Boolean, val engine: String, val vision: Boolean,
        val speaking: Boolean, val listening: Boolean, val avatar: String
    )
    @Volatile var stateSource: (() -> State)? = null
    @Volatile var gpuSource: (() -> Int?)? = null
    /** Para volver a dibujar el avatar al terminar la prueba. */
    @Volatile var onAvatarResume: (() -> Unit)? = null
    /** Para traducir el informe que se guarda en la Ventana de actividad al detenerse. */
    @Volatile var trSource: ((String) -> String)? = null
    @Volatile private var stoppedAt = 0L
    /** true = hay una medición guardada (aunque el monitor ya se haya detenido). */
    fun hasData(): Boolean = synchronized(samples) { samples.isNotEmpty() }

    // ---------------- Muestras ----------------
    class Sample(
        val at: Long, val appCpu: Float, val groups: Map<String, Float>, val threads: List<Pair<String, Float>>,
        val gpu: Int?, val mA: Int?, val watts: Float?, val charging: Boolean, val tempC: Float?,
        val headroom: Float?, val thermal: Int, val avFps: Float, val avMs: Float, val state: State?, val avatarTest: Boolean
    )
    private val samples = ArrayList<Sample>()
    private val errors = LinkedHashSet<String>()
    @Volatile var running = false
        private set
    @Volatile private var startedAt = 0L
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var appCtx: Context? = null

    // 🧵 (2-dic-2026) Qué está haciendo cada hilo ocupado (la función exacta): se mira cada 10 s
    private val doing = HashMap<String, String>()
    private var sampleN = 0

    private class Tick(val name: String, val ticks: Long)
    private var lastTicks = HashMap<Int, Tick>()
    private var lastWall = 0L
    private var lastAvFrames = 0L
    private var lastAvNs = 0L
    private val clkTck: Long by lazy {
        runCatching { android.system.Os.sysconf(android.system.OsConstants._SC_CLK_TCK) }.getOrDefault(100L).takeIf { it > 0 } ?: 100L
    }
    private val cores: Int by lazy { Runtime.getRuntime().availableProcessors().coerceAtLeast(1) }

    // ---------------- 🧪 Prueba sin avatar ----------------
    @Volatile private var testResult: TestRes? = null
    @Volatile private var testFrom = 0L
    @Volatile private var testUntil = 0L

    fun start(ctx: Context) {
        if (running) return
        appCtx = ctx.applicationContext
        synchronized(samples) { samples.clear() }
        synchronized(errors) { errors.clear() }
        synchronized(doing) { doing.clear() }
        sampleN = 0
        lastTicks = HashMap(); lastWall = 0L
        lastAvFrames = avFrames.get(); lastAvNs = avNs.get()
        testResult = null
        startedAt = SystemClock.elapsedRealtime(); stoppedAt = 0L
        val t = HandlerThread("cumulus-heatmon").also { it.start() }
        thread = t
        handler = Handler(t.looper).also { it.post(sampler) }
        running = true
        Log.d(TAG, "Monitor de calor encendido")
    }

    fun stop() {
        if (!running && thread == null) return
        running = false
        if (avatarPaused) endAvatarTest(cancelled = true)
        runCatching { handler?.removeCallbacksAndMessages(null) }
        runCatching { thread?.quitSafely() }
        thread = null; handler = null
        stoppedAt = SystemClock.elapsedRealtime()
        Log.d(TAG, "Monitor de calor detenido")
        // 💾 (2-dic-2026) el informe NO se borra: queda en la ventana (hasta tocar «▶ Medir») y se guarda en la
        //    Ventana de actividad, por si se cierra la app o se cumple el tiempo
        if (hasData()) runCatching {
            val tr = trSource ?: { t: String -> t }
            com.paulrj.cumulusia.AiActivity.log("🔥 Monitor de calor: informe guardado", report(tr))
        }
    }

    private val sampler = object : Runnable {
        override fun run() {
            if (!running) return
            runCatching { takeSample() }.onFailure { err("Muestra", it) }
            if (SystemClock.elapsedRealtime() - startedAt > AUTO_STOP_MS) { stop(); return }
            handler?.postDelayed(this, EVERY_MS)
        }
    }

    private fun err(what: String, t: Throwable) {
        synchronized(errors) { errors.add("$what: ${t.javaClass.simpleName} ${t.message.orEmpty().take(120)}") }
    }

    // ---------------- Lectura ----------------
    private fun takeSample() {
        val ctx = appCtx ?: return
        val now = SystemClock.elapsedRealtime()
        // 1) CPU de cada hilo de la app
        val pid = android.os.Process.myPid()
        val cur = HashMap<Int, Tick>()
        val dir = File("/proc/self/task")
        val tids = dir.list()
        if (tids == null) err("CPU por hilo", IllegalStateException("no se pudo leer /proc/self/task"))
        tids?.forEach { s ->
            val tid = s.toIntOrNull() ?: return@forEach
            runCatching {
                val st = File(dir, "$s/stat").readText()
                val open = st.indexOf('('); val close = st.lastIndexOf(')')
                if (open < 0 || close < open) return@runCatching
                val name = st.substring(open + 1, close)
                val f = st.substring(close + 2).split(' ')
                val ticks = (f.getOrNull(11)?.toLongOrNull() ?: 0L) + (f.getOrNull(12)?.toLongOrNull() ?: 0L)
                cur[tid] = Tick(if (tid == pid) "main" else name, ticks)
            }
        }
        val dt = if (lastWall > 0L) (now - lastWall) / 1000f else 0f
        val perThread = ArrayList<Pair<String, Float>>()
        if (dt > 0.2f) {
            cur.forEach { (tid, t) ->
                val prev = lastTicks[tid]?.ticks ?: return@forEach   // (hilo nuevo: se mide desde la próxima vuelta)
                val pct = (t.ticks - prev).coerceAtLeast(0L) * 100f / (clkTck * dt)   // % de UN núcleo
                if (pct > 0f) perThread.add(t.name to pct)
            }
        }
        lastTicks = cur; lastWall = now
        val groups = HashMap<String, Float>()
        perThread.forEach { (n, p) -> val g = groupOf(n); groups[g] = (groups[g] ?: 0f) + p }
        val appCpu = perThread.sumOf { it.second.toDouble() }.toFloat() / cores   // % de todos los núcleos (como arriba)
        val top = perThread.groupBy { it.first }.map { (n, l) -> n to l.sumOf { it.second.toDouble() }.toFloat() }
            .sortedByDescending { it.second }.take(10)
        // 1b) 🧵 qué está haciendo cada hilo ocupado (cada 10 s)
        sampleN++
        if (sampleN % 5 == 2) runCatching { readStacks(top) }.onFailure { err("Qué hace cada hilo", it) }
        // 2) Avatar
        val fr = avFrames.get(); val ns = avNs.get()
        val dFr = fr - lastAvFrames; val dNs = ns - lastAvNs
        lastAvFrames = fr; lastAvNs = ns
        val avFps = if (dt > 0.2f) dFr / dt else 0f
        val avMs = if (dFr > 0) dNs / 1e6f / dFr else 0f
        // 3) GPU (todo el teléfono)
        val gpu = runCatching { gpuSource?.invoke() }.getOrNull()
        // 4) Batería: consumo, temperatura, si está cargando
        var mA: Int? = null; var watts: Float? = null; var charging = false; var tempC: Float? = null
        runCatching {
            val bi = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val status = bi?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val plugged = bi?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            charging = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            bi?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }?.let { tempC = it / 10f }
            val mv = bi?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val raw = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            if (raw != Int.MIN_VALUE && raw != 0) {
                // (Android pide microamperios; algunos teléfonos lo entregan en miliamperios)
                val a = kotlin.math.abs(raw)
                val ma = if (a > 20_000) a / 1000 else a
                mA = ma
                if (mv > 0) watts = ma * mv / 1_000_000f
            } else err("Consumo (mA)", IllegalStateException("el teléfono no entrega la corriente"))
        }.onFailure { err("Batería", it) }
        // 5) Margen térmico de Android (1,0 = el teléfono empieza a frenarse por calor)
        var headroom: Float? = null; var thermal = -1
        runCatching {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            thermal = pm.currentThermalStatus
            pm.getThermalHeadroom(10).takeIf { !it.isNaN() }?.let { headroom = it }
        }.onFailure { err("Margen térmico", it) }
        val state = runCatching { stateSource?.invoke() }.getOrNull()
        val inTest = avatarPaused && now >= testFrom
        val smp = Sample(now, appCpu, groups, top, gpu, mA, watts, charging, tempC, headroom, thermal, avFps, avMs, state, inTest)
        synchronized(samples) { samples.add(smp); while (samples.size > KEEP) samples.removeAt(0) }
        // 🧪 ¿terminó la prueba sin avatar?
        if (avatarPaused && now >= testUntil) endAvatarTest(cancelled = false)
    }

    /**
     * 🧵 Para los hilos que más trabajan (menos los de la pantalla, que ya se conocen): en qué función está cada uno ahora.
     * Solo se ven los hilos de Java; los nativos (C++) no muestran detalle.
     */
    private fun readStacks(top: List<Pair<String, Float>>) {
        val known = setOf("main", "RenderThread", "cumulus-heatmon")
        val want = top.filter { it.second >= 2f && it.first !in known && !it.first.startsWith("hwui") && !it.first.startsWith("binder") }
            .map { it.first }.toSet()
        if (want.isEmpty()) return
        val all = Thread.getAllStackTraces()
        val found = HashMap<String, String>()
        all.forEach { (t, st) -> if (t.name in want && t.name !in found) found[t.name] = describe(st) }
        synchronized(doing) {
            want.forEach { n -> doing[n] = found[n] ?: "·" }   // («·» = hilo nativo: no se puede ver)
            while (doing.size > 40) doing.remove(doing.keys.first())
        }
    }

    private fun describe(st: Array<StackTraceElement>): String {
        if (st.isEmpty()) return "·"
        val skip = listOf("java.", "javax.", "jdk.", "sun.", "kotlin.", "kotlinx.coroutines.", "dalvik.", "libcore.", "android.os.", "com.android.internal.")
        val top = st[0]
        val idle = top.methodName in setOf("park", "parkNanos", "sleep", "wait", "nativePollOnce", "take", "poll") ||
            top.className.endsWith("Unsafe") || top.className.endsWith("LockSupport")
        val mine = st.firstOrNull { e -> skip.none { e.className.startsWith(it) } }
        fun short(e: StackTraceElement): String {
            val pkg = e.className.substringBeforeLast('.', ""); val cls = e.className.substringAfterLast('.')
            val p = pkg.split('.')
            return (if (p.size > 3) p.take(3).joinToString(".") + "…" else if (pkg.isEmpty()) "" else "$pkg.") + cls + "." + e.methodName
        }
        val sb = StringBuilder(short(mine ?: top))
        if (top.isNativeMethod && !idle) sb.append(" ⟨").append(short(top)).append("⟩")
        if (idle) sb.append(" 💤")
        return sb.toString()
    }

    /** A qué componente pertenece un hilo (por su nombre). */
    private fun groupOf(n: String): String = when {
        n == "main" -> "Pantalla y avatar (hilo principal)"
        n == "RenderThread" || n.startsWith("hwui") -> "Dibujo enviado a la GPU (RenderThread)"
        n.startsWith("cumulus-vision") -> "Visión (cámara y caras)"
        n.startsWith("cumulus-gestures") -> "Gestos"
        n.startsWith("cumulus-heatmon") -> "Este monitor"
        n.contains("Camera", true) -> "Cámara"
        n.contains("Audio", true) || n.contains("tts", true) || n.contains("Speech", true) -> "Audio (micrófono y voz)"
        n.startsWith("OkHttp") || n.startsWith("Okio") -> "Internet"
        n.startsWith("binder") || n.startsWith("HwBinder") -> "Comunicación con Android"
        n.startsWith("HeapTask") || n.startsWith("Finalizer") || n.startsWith("ReferenceQueue") || n.startsWith("Jit ") ||
            n.startsWith("Signal") || n.startsWith("Profile") || n.startsWith("perfetto") || n.startsWith("ADB") -> "Sistema Java (memoria)"
        n.startsWith("Thread-") || n.startsWith("pool-") || n.startsWith("DefaultDispatch") || n.startsWith("AsyncTask") ||
            n.startsWith("com.paulrj") || n.startsWith("paulrj") -> "Tareas de la app (IA de chat, voz, búsquedas…)"
        else -> "Otros"
    }

    // ---------------- 🧪 Prueba sin avatar ----------------
    /** Oculta el avatar 30 s y compara. Devuelve false si ya hay una prueba o el monitor no tiene datos. */
    fun startAvatarTest(ctx: Context): Boolean {
        if (avatarPaused) return false
        if (!running) start(ctx)
        val now = SystemClock.elapsedRealtime()
        testFrom = now + 6_000L     // (los primeros 6 s no cuentan: el teléfono tarda un poco en bajar)
        testUntil = now + 30_000L
        testResult = null
        avatarPaused = true
        return true
    }

    private fun endAvatarTest(cancelled: Boolean) {
        avatarPaused = false
        runCatching { onAvatarResume?.invoke() }
        if (cancelled) return
        val list = synchronized(samples) { ArrayList(samples) }
        val start = testFrom - 6_000L
        val with = list.filter { it.at in (start - 20_000L) until start && !it.avatarTest }
        val without = list.filter { it.avatarTest }
        if (with.size < 3 || without.size < 3) {
            testResult = TestRes(null, null, null, null, null, null, null, null, false, missing = true)
            return
        }
        fun avg(l: List<Sample>, f: (Sample) -> Float?): Float? = l.mapNotNull(f).takeIf { it.isNotEmpty() }?.average()?.toFloat()
        val ma1 = avg(with) { it.mA?.toFloat() }; val ma2 = avg(without) { it.mA?.toFloat() }
        val w1 = avg(with) { it.watts }; val w2 = avg(without) { it.watts }
        val c1 = avg(with) { it.appCpu }; val c2 = avg(without) { it.appCpu }
        val g1 = avg(with) { it.gpu?.toFloat() }; val g2 = avg(without) { it.gpu?.toFloat() }
        val charging = (with + without).any { it.charging }
        testResult = TestRes(c1, c2, g1, g2, if (charging) null else ma1, if (charging) null else ma2, w1, w2, charging)
        runCatching { com.paulrj.cumulusia.AiActivity.log("🔥 Monitor de calor: prueba sin avatar lista", testText { it }) }
    }

    /** Resultado de la prueba sin avatar (con → sin). */
    class TestRes(val c1: Float?, val c2: Float?, val g1: Float?, val g2: Float?, val ma1: Float?, val ma2: Float?,
                  val w1: Float?, val w2: Float?, val charging: Boolean, val missing: Boolean = false)

    private fun testText(tr: (String) -> String): String {
        val r = testResult ?: return ""
        if (r.missing) return "🧪 " + tr("Prueba sin avatar: faltaron datos (deje el monitor encendido 20 s antes de la prueba)")
        val sb = StringBuilder("🧪 ${tr("Prueba sin avatar")} (${tr("con avatar → sin avatar")})\n")
        if (r.c1 != null && r.c2 != null) sb.append("   ${tr("CPU de la app")}: ${f0(r.c1)} % → ${f0(r.c2)} %  (${tr("el avatar usa")} ≈ ${f0(r.c1 - r.c2)} %)\n")
        if (r.g1 != null && r.g2 != null) sb.append("   GPU: ${f0(r.g1)} % → ${f0(r.g2)} %  (${tr("el avatar usa")} ≈ ${f0(r.g1 - r.g2)} %)\n")
        if (r.ma1 != null && r.ma2 != null) {
            sb.append("   ${tr("Consumo del teléfono")}: ${f0(r.ma1)} mA → ${f0(r.ma2)} mA  (${tr("el avatar gasta")} ≈ ${f0(r.ma1 - r.ma2)} mA")
            if (r.w1 != null && r.w2 != null) sb.append(" ≈ ${f1(r.w1 - r.w2)} W")
            sb.append(")\n")
        } else if (r.charging) sb.append("   ⚠️ ${tr("Está cargando: el consumo no se puede medir (desconecte el cargador para medir)")}\n")
        return sb.toString().trimEnd()
    }

    // ---------------- Informe ----------------
    private fun f0(v: Float) = String.format(Locale.US, "%.0f", v)
    private fun f1(v: Float) = String.format(Locale("es", "CL"), "%.1f", v)

    /** El informe completo (ya traducido con [tr]). */
    fun report(tr: (String) -> String): String {
        val list = synchronized(samples) { ArrayList(samples) }
        val errs = synchronized(errors) { ArrayList(errors) }
        val sb = StringBuilder()
        val secs = ((if (running || stoppedAt == 0L) SystemClock.elapsedRealtime() else stoppedAt) - startedAt) / 1000
        sb.append(if (running) "🔥 ${tr("Midiendo")}" else "⏸ ${tr("Monitor detenido")}")
            .append(": ${secs / 60} min ${secs % 60} s · ${list.size} ${tr("muestras")}").append("\n")
        if (avatarPaused) {
            val left = ((testUntil - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)
            sb.append("🧪 ${tr("Prueba sin avatar")}: $left s… (${tr("no toque la pantalla")})\n")
        }
        if (testResult != null) sb.append("\n").append(testText(tr)).append("\n")
        if (list.isEmpty()) {
            sb.append("\n").append(tr("Esperando las primeras mediciones…"))
            return sb.toString()
        }
        // (2-dic-2026: solo las muestras de los últimos 10 s en la MISMA situación que ahora —mismo avatar, visión e IA—,
        //  para que al apagar algo justo antes de copiar no se mezclen los números de antes con los de ahora)
        fun sit(x: Sample) = "${x.state?.avatar}|${x.state?.vision}|${x.state?.aiBusy}|${x.avatarTest}"
        val lastSit = sit(list.last())
        val recent = list.filter { it.at >= list.last().at - 10_000L && sit(it) == lastSit }.ifEmpty { listOf(list.last()) }
        fun avg(l: List<Sample>, f: (Sample) -> Float?): Float? = l.mapNotNull(f).takeIf { it.isNotEmpty() }?.average()?.toFloat()
        val last = list.last()
        // 🌡️ Teléfono
        sb.append("\n🌡️ ${tr("TELÉFONO")}\n")
        last.tempC?.let { sb.append("   ${tr("Batería")}: ${f1(it)} °C\n") }
        last.headroom?.let { sb.append("   ${tr("Margen térmico")}: ${String.format(Locale.US, "%.2f", it)} (${tr("1,00 = el teléfono empieza a frenarse por calor")})\n") }
        if (last.thermal >= 0) sb.append("   ${tr("Estado térmico")}: ${tr(thermalName(last.thermal))}\n")
        if (last.charging) sb.append("   ⚠️ ${tr("Está cargando: el consumo no se puede medir (desconecte el cargador para medir)")}\n")
        else avg(recent) { it.mA?.toFloat() }?.let { ma ->
            sb.append("   ${tr("Consumo del teléfono")}: ${f0(ma)} mA")
            avg(recent) { it.watts }?.let { sb.append(" ≈ ${f1(it)} W") }
            sb.append("\n")
        }
        avg(recent) { it.appCpu }?.let { sb.append("   ${tr("CPU de la app")}: ${f0(it)} % (${tr("de todos los núcleos")}: $cores)\n") }
        avg(recent) { it.gpu?.toFloat() }?.let { sb.append("   GPU: ${f0(it)} % (${tr("todo el teléfono")})\n") }
        // 🎭 Avatar
        val st = last.state
        sb.append("\n🎭 ${tr("AVATAR")}").append(st?.avatar?.let { " · $it" } ?: "").append("\n")
        val fps = avg(recent) { it.avFps } ?: 0f
        val ms = avg(recent.filter { it.avMs > 0f }) { it.avMs } ?: 0f
        if (avatarPaused) sb.append("   ${tr("Oculto por la prueba")}\n")
        else if (fps < 0.5f) sb.append("   ${tr("No se está dibujando")}\n")
        else sb.append("   ${f0(fps)} ${tr("cuadros/s")} · ${String.format(Locale.US, "%.1f", ms)} ms ${tr("por cuadro")} → ${f0(fps * ms / 10f)} % ${tr("de un núcleo")}\n")
        // 🤖 Estado
        if (st != null) {
            sb.append("\n🤖 ${tr("AHORA")}\n")
            sb.append("   ${tr(if (st.aiBusy) "IA de chat generando" else "IA de chat en espera")} (${st.engine})\n")
            sb.append("   ${tr(if (st.vision) "Visión encendida" else "Visión apagada")} · ${tr(if (st.speaking) "Voz de la IA hablando" else "Voz de la IA callada")} · ${tr(if (st.listening) "Micrófono escuchando" else "Micrófono apagado")}\n")
        }
        // 🧩 Por componente
        val g = HashMap<String, Float>()
        recent.forEach { s -> s.groups.forEach { (k, v) -> g[k] = (g[k] ?: 0f) + v / recent.size } }
        sb.append("\n🧩 ${tr("CPU POR COMPONENTE")} (${tr("últimos 10 s")} · % ${tr("de un núcleo")})\n")
        g.entries.sortedByDescending { it.value }.filter { it.value >= 0.5f }.forEach { sb.append("   ${f0(it.value)} % · ${tr(it.key)}\n") }
        // 🔎 Hilos
        val th = HashMap<String, Float>()
        recent.forEach { s -> s.threads.forEach { (k, v) -> th[k] = (th[k] ?: 0f) + v / recent.size } }
        sb.append("\n🔎 ${tr("HILOS MÁS OCUPADOS")}\n")
        th.entries.sortedByDescending { it.value }.take(8).filter { it.value >= 0.5f }
            .forEach { sb.append("   ${f0(it.value)} % · ${it.key}\n") }
        // 🧵 Qué hace cada hilo
        val dn = synchronized(doing) { HashMap(doing) }
        val busy = th.entries.sortedByDescending { it.value }.filter { it.value >= 2f && dn.containsKey(it.key) }.take(8)
        if (busy.isNotEmpty()) {
            sb.append("\n🧵 ${tr("QUÉ ESTÁ HACIENDO CADA HILO")}\n")
            busy.forEach { e ->
                val w = dn[e.key] ?: "·"
                sb.append("   ${e.key}: ").append(if (w == "·") tr("hilo nativo: no se puede ver qué hace") else w).append("\n")
            }
            sb.append("   (💤 = ${tr("esperando")})\n")
        }
        // 📈 Comparación por situación (toda la medición)
        val buckets = linkedMapOf<String, List<Sample>>()
        val real = list.filter { !it.avatarTest && it.state != null }
        real.groupBy { "${tr(if (it.state!!.aiBusy) "IA de chat generando" else "IA de chat en espera")} (${it.state.engine})" }.forEach { (k, v) -> buckets[k] = v }
        real.groupBy { tr(if (it.state!!.vision) "Visión encendida" else "Visión apagada") }.forEach { (k, v) -> buckets[k] = v }
        real.filter { it.state!!.speaking }.takeIf { it.isNotEmpty() }?.let { buckets[tr("Voz de la IA hablando")] = it }
        val noAv = tr("sin avatar")
        real.groupBy {
            val av = it.state!!.avatar
            if (av == noAv) "🚫 $noAv"
            else (if (it.avFps >= 45f) tr("Avatar a 60 cuadros/s") else if (it.avFps >= 5f) tr("Avatar en descanso (30)") else tr("Avatar quieto")) + " · " + av
        }.forEach { (k, v) -> buckets[k] = v }
        if (buckets.isNotEmpty()) {
            sb.append("\n📈 ${tr("PROMEDIOS SEGÚN LO QUE PASABA")} (${tr("toda la medición")})\n")
            buckets.forEach { (k, v) ->
                sb.append("   $k: CPU ${avg(v) { it.appCpu }?.let(::f0) ?: "—"} %")
                avg(v) { it.gpu?.toFloat() }?.let { sb.append(" · GPU ${f0(it)} %") }
                if (v.none { it.charging }) avg(v) { it.mA?.toFloat() }?.let { sb.append(" · ${f0(it)} mA") }
                sb.append("  (${v.size})\n")
            }
        }
        // ℹ️ Notas
        sb.append("\nℹ️ ${tr("La NPU no tiene medidor: su gasto se ve en el consumo (mA) mientras la IA de chat genera en la NPU.")}\n")
        sb.append("ℹ️ ${tr("La voz y el reconocimiento de voz de Google corren fuera de la app: no salen en la CPU, sí en el consumo.")}\n")
        sb.append("ℹ️ ${tr("Para medir la visión: apáguela un rato y mire los promedios.")}\n")
        if (errs.isNotEmpty()) {
            sb.append("\n❗ ${tr("NO SE PUDO LEER")}\n")
            errs.take(8).forEach { sb.append("   $it\n") }
        }
        return sb.toString().trimEnd()
    }

    private fun thermalName(s: Int) = when (s) {
        0 -> "normal"
        1, 2 -> "leve"
        3 -> "fuerte (el teléfono se frena)"
        else -> "crítico"
    }
}
