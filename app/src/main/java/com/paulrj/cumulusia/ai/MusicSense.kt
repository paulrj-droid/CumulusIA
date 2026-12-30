package com.paulrj.cumulusia.ai

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 🎵👂 (30-dic-2026, entrega 933) ¿SUENA MÚSICA ALREDEDOR? (la radio de la micro, un parlante, la tele…). Para que el avatar baile
 * por su cuenta, sin botón. No manda nada a internet: mide en el teléfono el sonido que el micrófono ya está oyendo.
 *
 * La música tiene GOLPES A RITMO PAREJO durante varios segundos; una voz o el ruido de la calle, no. Cada 20 ms anota cuánto «saltó»
 * el sonido y, dos veces por segundo, busca si esos saltos se repiten cada 0,3 a 1,3 s en los últimos 6 s.
 *   • Gemini Live ([pcm]): tiene el sonido completo, separado en graves, medios y agudos.
 *   • IA de la nube e IA del teléfono ([level]): el reconocedor de voz de Android solo entrega el volumen, así que acierta menos y
 *     se le pide más seguridad.
 * Mientras habla la IA no se mide ([pause]): su propia voz no cuenta.
 */
object MusicSense {
    private const val STEP = 20            // ms de cada pedacito
    private const val N = 300              // 6 s
    private const val MIN_LAG = 15         // 0,3 s entre golpes (200 por minuto)
    private const val MAX_LAG = 64         // 1,3 s (algunas cumbias solo marcan un golpe sí y otro no)

    /** true: hay una conversación por voz y se mide. Lo pone MainActivity. */
    @Volatile var enabled = false
    /** 🎶 Suena música (con calma para prender y para apagar). */
    @Volatile var on = false; private set
    /** Cuán parejo es el ritmo ahora (0 a 1). */
    @Volatile var score = 0f; private set
    @Volatile var periodMs = 545L; private set
    /** Cuándo fue el último golpe (SystemClock.uptimeMillis). */
    @Volatile var beatAt = 0L; private set
    @Volatile var lastFeedAt = 0L; private set
    @Volatile private var sureMs = 100_000L   // ms oídos desde la última vez que el ritmo fue claro
    @Volatile var loud = 0f; private set      // volumen (dB)

    /** 🎶 El ritmo se oye claro AHORA (no solo hace un rato). */
    val sure: Boolean get() = on && sureMs < 2_500L

    /** 🗣️ (934) Hace cuánto se oyó una voz bastante más fuerte que la música (estás hablando tú, cerca del teléfono). */
    @Volatile private var overAt = 0L
    fun voiceOver(now: Long): Boolean = overAt > 0L && now - overAt < 3_000L
    private var overMs = 0L

    private val flux = Array(3) { FloatArray(N) }   // todo junto · solo graves (bombo, bajo) · solo agudos (platillos)
    private val lev = Array(3) { FloatArray(N) }    // el volumen de cada uno
    private var head = 0
    private var count = 0
    private var sinceCheck = 0
    private var goodMs = 0L; private var badMs = 0L; private var quietMs = 0L
    private var goodPeriod = 0f
    private var musicDb = 0f
    private var settle = 0
    private var byLevel = false

    // filtros (solo Gemini Live)
    private var l1 = 0f; private var l2 = 0f; private var l3 = 0f
    private val prev = FloatArray(4)
    private var primed = false
    // volumen (nube y teléfono)
    private var lvAt = 0L; private var lvDb = 0f; private var lvPrev = 0f

    @Synchronized fun reset() {
        flux.forEach { it.fill(0f) }; head = 0; count = 0; sinceCheck = 0; goodMs = 0L; badMs = 0L; quietMs = 0L; goodPeriod = 0f; musicDb = 0f
        settle = 0; primed = false; lvAt = 0L; on = false; score = 0f; sureMs = 100_000L; lastFeedAt = 0L; beatAt = 0L; periodMs = 545L
    }

    /** Habla la IA (o el micrófono está en pausa): no se mide, y al volver se espera un poco. */
    fun pause(now: Long) { settle = 15; lvAt = 0L; lastFeedAt = now }

    /** El sonido del micrófono: 16.000 muestras por segundo, 16 bits. [now] = hora del final del pedacito. */
    @Synchronized fun pcm(b: ByteArray, now: Long) {
        if (byLevel) { reset(); byLevel = false }
        lastFeedAt = now
        val per = 320
        val frames = b.size / 2 / per
        for (f in 0 until frames) {
            var e0 = 0f; var e1 = 0f; var e2 = 0f; var e3 = 0f
            for (i in 0 until per) {
                val k = (f * per + i) * 2
                val x = ((b[k + 1].toInt() shl 8) or (b[k].toInt() and 0xFF)).toShort().toFloat()
                l1 += 0.0755f * (x - l1); l2 += 0.2696f * (x - l2); l3 += 0.6254f * (x - l3)   // (200, 800 y 2.500 Hz)
                val a = l1; val m = l2 - l1; val h = l3 - l2; val t = x - l3
                e0 += a * a; e1 += m * m; e2 += h * h; e3 += t * t
            }
            val v = floatArrayOf(e0, e1, e2, e3)
            var up = 0f; var low = 0f; var high = 0f; var tot = 0f
            for (i in 0 until 4) {
                val l = ln(1f + v[i] / per / 400f)
                if (primed) { val u = max(0f, l - prev[i]); up += u; if (i == 0) low = u; if (i == 3) high = u }
                prev[i] = l; tot += v[i]
            }
            if (!primed) { primed = true; up = 0f }
            push(up, low, high, prev[0], prev[3], 4.343f * ln(1f + tot / per), now - (frames - 1 - f) * STEP)
        }
    }

    /** El volumen que entrega el reconocedor de voz de Android (llega cada 50 a 100 ms, más o menos). */
    @Synchronized fun level(db: Float, now: Long) {
        if (!byLevel) { reset(); byLevel = true }
        lastFeedAt = now
        val gap = now - lvAt
        if (lvAt == 0L || gap > 400L) { lvAt = now; lvDb = db; lvPrev = db; return }   // (empieza, o el micrófono se reinició)
        val steps = (gap / STEP).toInt()
        if (steps <= 0) return
        for (s in 1..steps) {
            val v = lvDb + (db - lvDb) * s / steps
            push(max(0f, v - lvPrev), 0f, 0f, 0f, 0f, v, lvAt + s * STEP)
            lvPrev = v
        }
        lvAt += steps * STEP; lvDb = db
    }

    private fun push(up: Float, low: Float, high: Float, lowLev: Float, highLev: Float, db: Float, at: Long) {
        if (settle > 0) { settle--; return }
        flux[0][head] = up; flux[1][head] = low; flux[2][head] = high; lev[0][head] = db; lev[1][head] = lowLev; lev[2][head] = highLev; head = (head + 1) % N; if (count < N) count++
        loud += (db - loud) * (if (db > loud) 0.5f else 0.03f)
        sureMs += STEP
        // 🔇 ¿se apagó de golpe? (el volumen cae harto y se queda abajo)
        if (on) {
            if (musicDb == 0f) musicDb = loud
            val drop = if (byLevel) 4f else 12f
            if (loud < musicDb - drop) quietMs += STEP else { quietMs = 0L; musicDb += (loud - musicDb) * 0.004f }
            if (quietMs >= 1_500L) { off(); return }
            overMs = if (loud > musicDb + 4f) overMs + STEP else 0L
            if (overMs >= 300L) overAt = at
        }
        if (++sinceCheck >= 500 / STEP && count >= 200) { sinceCheck = 0; check(at) }
    }

    private fun off() { on = false; goodMs = 0L; badMs = 0L; quietMs = 0L; musicDb = 0f; sureMs = 100_000L; flux.forEach { it.fill(0f) }; count = 0; score = 0f }

    /** Cuán parejo se repite [f] (0 a 1), cada cuántos pedacitos, y los saltos ya limpios. */
    private class Pace(val v: Float, val period: Float, val x: FloatArray)
    private fun pace(f: FloatArray): Pace? {
        val n = count
        val x = FloatArray(n) { f[(head - n + it + N) % N] }
        // (se suaviza, y se le quita lo parejo de cada segundo: un ruido que sube o baja no cuenta)
        val r = if (byLevel) 3 else 1
        val s = FloatArray(n) { i -> var a = 0f; var c = 0; for (j in i - r..i + r) if (j in 0 until n) { a += x[j]; c++ }; a / c }
        val cum = FloatArray(n + 1); for (i in 0 until n) cum[i + 1] = cum[i] + s[i]
        for (i in 0 until n) { val a = max(0, i - 25); val z = minOf(n, i + 26); x[i] = s[i] - (cum[z] - cum[a]) / (z - a) }
        var e = 0f; for (v in x) e += v * v
        if (e / n < 1e-4f) return null
        val ac = FloatArray(MAX_LAG * 3 + 3)
        for (lag in MIN_LAG - 1 until ac.size) {
            var a = 0f; var p = 0f; var q = 0f
            for (i in lag until n) { a += x[i] * x[i - lag]; p += x[i] * x[i]; q += x[i - lag] * x[i - lag] }
            ac[lag] = if (p > 0f && q > 0f) a / kotlin.math.sqrt(p * q) else 0f
        }
        fun near(l: Int, w: Int): Float { var m = -1f; for (j in l - w..l + w) if (j in ac.indices) m = max(m, ac[j]); return m }
        // (tiene que repetirse a 1, 2 y 3 golpes: en una voz eso casi no pasa)
        var best = 0f; var lag = 0
        for (l in MIN_LAG..MAX_LAG) {
            if (ac[l] < ac[l - 1] || ac[l] < ac[l + 1]) continue
            val v = (ac[l] + near(2 * l, 1) + near(3 * l, 2)) / 3f
            if (v > best) { best = v; lag = l }
        }
        if (lag == 0) return null
        // (el centro exacto del golpe, entre pedacito y pedacito)
        val a = ac[lag - 1]; val b = ac[lag]; val c = ac[lag + 1]; val d = a - 2f * b + c
        return Pace(best, (lag + if (d < -1e-6f) (0.5f * (a - c) / d).coerceIn(-0.5f, 0.5f) else 0f) * STEP, x)
    }

    /**
     * ¿Son golpecitos secos (el intermitente de la micro, un reloj)? Duran menos de 50 ms; un bombo o una nota, bastante más. Se
     * promedia el sonido de todos los golpes (así el ruido del motor no tapa cuánto dura cada uno).
     */
    private fun dry(f: FloatArray, period: Float): Boolean {
        if (byLevel) return false
        val bins = (period / STEP).toInt().coerceAtLeast(4)
        val sum = FloatArray(bins); val c = IntArray(bins)
        for (i in 0 until count) { val b = (((i * STEP) % period) / period * bins).toInt().coerceIn(0, bins - 1); sum[b] += f[(head - count + i + N) % N]; c[b]++ }
        for (b in 0 until bins) sum[b] = if (c[b] > 0) sum[b] / c[b] else 0f
        val v = sum.copyOf(); v.sort()
        val base = v[bins / 3]; val top = v[bins - 1]
        return sum.count { it > base + (top - base) * 0.35f } <= 3
    }

    /** Dos veces por segundo: ¿los saltos se repiten parejo? */
    private fun check(at: Long) {
        val all = if (byLevel) listOfNotNull(pace(flux[0])) else flux.indices.mapNotNull { i -> pace(flux[i])?.takeIf { !dry(lev[i], it.period) } }
        val top = all.maxByOrNull { it.v }
        if (top == null) { score = 0f; miss(); return }
        val best = top.v; val period = if (top.period > 1_000f) top.period / 2f else top.period; val x = top.x; val n = count
        score = best
        val need = if (byLevel) 0.42f else 0.34f
        if (best < need) { miss(); if (best < need * 0.6f) return }
        else {
            sureMs = 0L; badMs = 0L
            // (el mismo ritmo —o su doble o su mitad— que la vez anterior)
            val same = goodPeriod > 0f && listOf(1f, 2f, 0.5f).any { abs(period - goodPeriod * it) < goodPeriod * it * 0.07f }
            goodMs = if (same) goodMs + 500L else 500L
            goodPeriod = period
            if (!on && goodMs >= (if (byLevel) 3_500L else 2_500L)) { on = true; musicDb = 0f; quietMs = 0L; periodMs = period.toLong(); beatAt = 0L }
        }
        if (on && best >= need) beat(x, n, period, at)
    }

    private fun miss() {
        if (goodMs > 0L) goodMs = max(0L, goodMs - 250L)
        badMs += 500L
        if (on && badMs >= 6_000L) off()
    }

    /** Dónde cayó el último golpe, para que el baile vaya encima de la música. */
    private fun beat(x: FloatArray, n: Int, period: Float, at: Long) {
        periodMs = if (abs(period - periodMs) < periodMs * 0.08f) (periodMs * 0.7f + period * 0.3f).roundToInt().toLong() else period.toLong()
        val p = periodMs / STEP.toFloat()
        var bestP = 0; var bestV = -1e9f
        for (ph in 0 until p.toInt()) {
            var v = 0f; var k = 0
            while (true) { val i = n - 1 - ph - (k * p).roundToInt(); if (i < 0 || k > 8) break; v += x[i]; k++ }
            if (v > bestV) { bestV = v; bestP = ph }
        }
        val found = at - bestP * STEP
        if (beatAt == 0L || at - beatAt > 6_000L) { beatAt = found; return }
        // (se corrige de a poco, para que el baile no dé saltos)
        val beats = ((found - beatAt).toFloat() / periodMs).roundToInt()
        val expected = beatAt + beats * periodMs
        beatAt = expected + ((found - expected) * 0.4f).toLong()
    }

    fun diagnostics(): String = "🎵 Música alrededor: " + (if (on) "SÍ" else "no") + " · ritmo parejo: " + (score * 100).toInt() + " de 100 (desde " +
        (if (byLevel) 42 else 34) + ") · ~" + (60_000L / periodMs.coerceAtLeast(1L)) + " golpes por minuto · volumen " + loud.toInt() +
        " · mide con " + (if (byLevel) "el volumen del reconocedor de voz" else "el sonido completo")
}
