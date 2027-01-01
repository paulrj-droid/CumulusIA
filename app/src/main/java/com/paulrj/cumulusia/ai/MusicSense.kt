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
 *   • IA de la nube e IA del teléfono: lo mismo desde la 936 (ver SharedEar). Si el teléfono no lo permite ([level]): el reconocedor de voz de Android solo entrega el volumen, así que acierta menos y
 *     se le pide más seguridad.
 * 🎼 (31-dic-2026, entrega 935) Además, por las NOTAS (solo Gemini Live): el micrófono en modo llamada aplasta los golpes de la batería, pero
 * las notas quedan. En una canción hay tonos que se sostienen quietos y cambian cada rato; en una voz el tono se mueve todo el tiempo, y en un
 * motor no cambia. Basta con que una de las dos cosas sea clara, o las dos a medias. NOTES = false: solo el ritmo (como la 934).
 * 🎶 (31-dic-2026, entrega 938) Y por la MELODÍA: con Gemini Live el filtro de llamadas del teléfono borra casi toda la música; lo que queda son
 * pedazos de las notas del cantante o del instrumento principal, que vuelven una y otra vez a las mismas alturas (La#, Sol, La…). Al hablar, el
 * tono casi nunca se queda quieto ni repite altura. Todo se ajustó con grabaciones reales (con y sin música).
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
    @Volatile private var hintMs = 100_000L
    /** 🎶 (938) Parece que hay música, aunque todavía no esté seguro (en los últimos 5 s oídos). */
    val hint: Boolean get() = on || hintMs < 5_000L
    /** (938) El sonido pasa por el filtro de llamadas (Gemini Live): la música llega a pedazos, así que se tiene más paciencia antes de parar. */
    @Volatile var gated = false

    /** 🗣️ (934) Hace cuánto se oyó una voz bastante más fuerte que la música (estás hablando tú, cerca del teléfono). */
    @Volatile private var overAt = 0L
    fun voiceOver(now: Long): Boolean = overAt > 0L && now - overAt < 3_000L
    private var overMs = 0L

    // ── 🎼 (935) notas ──
    private const val NOTES = true
    private const val FFT = 1024           // 64 ms: distingue tonos separados por 16 Hz
    private const val HOP = 512            // 32 ms
    private const val LO = 16              // 250 Hz (más abajo están el motor y el zumbido)
    private const val HI = 224             // 3.500 Hz
    private const val HOLD = 14            // 0,45 s: una nota sostenida (una sílaba dura la mitad y su tono se mueve)
    private const val SLOT = 10            // 0,32 s
    private const val SLOTS = 20           // 6,4 s
    private const val NEED_NOTES = 0.45f
    /** En qué parte de los últimos 6 s empezaron notas sostenidas (0 a 1). */
    @Volatile var notes = 0f; private set
    private val pcmBuf = FloatArray(FFT); private var pcmN = 0
    private val win = FloatArray(FFT) { (0.5 - 0.5 * kotlin.math.cos(2 * Math.PI * it / FFT)).toFloat() }
    private val run = IntArray(HI + 3); private val gap = IntArray(HI + 3); private val lastNote = IntArray(HI + 3)
    private val always = FloatArray(HI + 3)       // cuánto suena siempre ese tono (un motor o un zumbido no son notas)
    private val slots = IntArray(SLOTS); private var hops = 0

    private fun notesReset() { pcmN = 0; run.fill(0); gap.fill(0); lastNote.fill(-1000); always.fill(0f); slots.fill(0); hops = 0; notes = 0f }

    private fun notesFeed(x: Float) {
        pcmBuf[pcmN++] = x
        if (pcmN < FFT) return
        val re = FloatArray(FFT) { pcmBuf[it] * win[it] }; val im = FloatArray(FFT)
        if (MELODY) melodyFeed(pcmBuf)
        System.arraycopy(pcmBuf, HOP, pcmBuf, 0, FFT - HOP); pcmN = FFT - HOP
        fft(re, im)
        val db = FloatArray(HI + 12) { 4.343f * ln(1f + (re[it] * re[it] + im[it] * im[it]) / 2.0e4f) }
        hops++
        if (hops % SLOT == 0) slots[hops / SLOT % SLOTS] = 0
        for (k in LO..HI) {
            var m = 0f; for (j in k - 10..k + 10) m += db[j]; m /= 21f
            // (un tono: el más alto entre sus vecinos y bastante más que lo que hay alrededor)
            val peak = db[k] > m + 6f && db[k] >= db[k - 1] && db[k] >= db[k + 1]
            always[k] += ((if (peak) 1f else 0f) - always[k]) * 0.004f      // (unos 8 s)
            if (peak) { run[k]++; gap[k] = 0 } else if (++gap[k] > 1) run[k] = 0
            if (run[k] == HOLD && always[k] < 0.7f && hops - maxOf(lastNote[k - 1], lastNote[k], lastNote[k + 1]) > SLOT) {
                lastNote[k] = hops; slots[hops / SLOT % SLOTS]++
            }
        }
        // (cuenta los momentos, no los tonos: una sola «eeeh» larga trae varios tonos a la vez)
        notes = if (hops < SLOTS * SLOT / 2) 0f else slots.count { it > 0 } / minOf(SLOTS, hops / SLOT).toFloat()
    }

    // ── 🎶 (938) melodía ──
    private const val MELODY = true
    private const val NEED_MELODY = 0.6f       // segundos de notas que se repiten
    private const val MEL_WIN = 312            // 10 s
    /** Segundos (de los últimos 10) en notas sostenidas que vuelven a la misma altura. */
    @Volatile var melody = 0f; private set
    private class Held(val at: Int, val len: Int, val hz: Float)
    private val helds = ArrayDeque<Held>()
    private val curNote = ArrayList<Float>()
    private var curAt = 0; private var curGap = 0; private var melHops = 0

    private fun melodyReset() { helds.clear(); curNote.clear(); curGap = 0; melHops = 0; melody = 0f }

    private fun median(l: List<Float>): Float { val s = l.sorted(); val n = s.size; return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / 2f }

    /** La altura (Hz) del tono principal de [b] (64 ms), 0 = no hay uno claro. */
    private fun pitch(b: FloatArray): Float {
        var mean = 0f; for (v in b) mean += v; mean /= b.size
        val n2 = FFT * 2
        val re = FloatArray(n2); val im = FloatArray(n2)
        var e = 0f
        for (i in 0 until FFT) { re[i] = b[i] - mean; e += re[i] * re[i] }
        if (e / FFT < 40f * 40f) return 0f
        fft(re, im)
        for (i in 0 until n2) { re[i] = re[i] * re[i] + im[i] * im[i]; im[i] = 0f }
        fft(re, im)   // (la autocorrelación: el espectro de potencia es par, da lo mismo ida que vuelta)
        val z = re[0]; if (z <= 0f) return 0f
        val c = FloatArray(232) { re[it] / z * FFT / (FFT - it) }
        var m = 0f; for (k in 32..230) m = max(m, c[k])
        if (m < 0.55f) return 0f
        for (k in 33..229) if (c[k] >= 0.88f * m && c[k] >= c[k - 1] && c[k] >= c[k + 1]) {
            val q = c[k - 1] - 2f * c[k] + c[k + 1]
            return 16_000f / (k + (if (q < -1e-6f) 0.5f * (c[k - 1] - c[k + 1]) / q else 0f))
        }
        return 0f
    }

    private fun melodyFeed(b: FloatArray) {
        melHops++
        val hz = pitch(b)
        if (hz > 0f && curNote.isNotEmpty() && abs(hz / median(curNote.takeLast(12)) - 1f) < 0.015f) { curNote.add(hz); curGap = 0 }
        else if (curNote.isNotEmpty() && curGap < 2) curGap++
        else {
            if (curNote.size >= 8) { val h = median(curNote); if (h < 470f && h > 165f) helds.addLast(Held(curAt, curNote.size, h)) }   // (0,26 s o más)
            curNote.clear(); curGap = 0; curAt = melHops
            if (hz > 0f) curNote.add(hz)
        }
        while (helds.isNotEmpty() && helds.first().at < melHops - MEL_WIN) helds.removeFirst()
        if (melHops % 8 != 0) return
        // notas que vuelven a la misma altura, y de al menos dos alturas distintas (un pito o un zumbido es siempre la misma)
        var rep = 0; val highs = ArrayList<Float>()
        for (h in helds) {
            if (helds.any { it !== h && abs(it.hz / h.hz - 1f) < 0.015f }) rep += minOf(h.len, 25)
            if (highs.all { abs(ln(h.hz / it)) > 0.0405f }) highs.add(h.hz)   // (0,7 de semitono)
        }
        melody = if (highs.size >= 2) rep * 0.032f else 0f
    }

    private fun fft(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var b = n shr 1
            while (j and b != 0) { j = j xor b; b = b shr 1 }
            j = j or b
            if (i < j) { val a = re[i]; re[i] = re[j]; re[j] = a; val c = im[i]; im[i] = im[j]; im[j] = c }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * Math.PI / len; val h = len / 2
            for (k in 0 until h) {
                val wr = kotlin.math.cos(ang * k).toFloat(); val wi = kotlin.math.sin(ang * k).toFloat()
                var i = k
                while (i < n) {
                    val q = i + h; val tr = re[q] * wr - im[q] * wi; val ti = re[q] * wi + im[q] * wr
                    re[q] = re[i] - tr; im[q] = im[i] - ti; re[i] += tr; im[i] += ti; i += len
                }
            }
            len = len shl 1
        }
    }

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
        settle = 0; primed = false; lvAt = 0L; notesReset(); melodyReset(); on = false; score = 0f; sureMs = 100_000L; hintMs = 100_000L; lastFeedAt = 0L; beatAt = 0L; periodMs = 545L
    }

    /** Habla la IA (o el micrófono está en pausa): no se mide, y al volver se espera un poco. */
    fun pause(now: Long) { settle = 15; lvAt = 0L; lastFeedAt = now }

    /** El sonido del micrófono: 16.000 muestras por segundo, 16 bits. [now] = hora del final del pedacito. */
    @Synchronized fun pcm(b: ByteArray, now: Long) {
        if (byLevel) { reset(); byLevel = false }
        lastFeedAt = now
        keep(b)
        if (NOTES && settle <= 0) for (i in 0 until b.size / 2) notesFeed(((b[2 * i + 1].toInt() shl 8) or (b[2 * i].toInt() and 0xFF)).toShort().toFloat())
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
        sureMs += STEP; hintMs += STEP
        // 🔇 ¿se apagó de golpe? (el volumen cae harto y se queda abajo)
        if (on) {
            if (musicDb == 0f) musicDb = loud
            val drop = if (byLevel) 4f else 12f
            if (loud < musicDb - drop) quietMs += STEP else { quietMs = 0L; musicDb += (loud - musicDb) * 0.004f }
            if (quietMs >= (if (gated) 7_000L else 1_500L)) { off(); return }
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
        // (936) sin notas, el ritmo tiene que ser más claro: una voz a veces parece llevar el compás un rato
        val need = if (byLevel) 0.42f else if (!NOTES) 0.34f else (0.46f - 0.42f * notes).coerceIn(0.34f, 0.46f)
        val beatV = top?.v ?: 0f
        val noteV = if (byLevel || !NOTES) 0f else notes / NEED_NOTES
        val melV = if (byLevel || !NOTES || !MELODY) 0f else melody / NEED_MELODY
        score = beatV
        // (basta el ritmo claro, o las notas claras, o las dos cosas a medias)
        val sum = max(max(max(beatV / need, noteV), melV), max(if (noteV >= 0.5f) (beatV / need + noteV) / 1.5f else 0f,
            if (melV >= 0.35f) (beatV / need + noteV + melV) / 1.6f else 0f))
        if (sum >= 0.95f) hintMs = 0L
        if (sum < 1f) { miss(); if (sum < 0.6f || top == null) return }
        val period = if (top == null) 0f else if (top.period > 1_000f) top.period / 2f else top.period
        if (sum >= 1f) {
            sureMs = 0L; badMs = 0L
            // (si lo que manda es el ritmo, tiene que ser el mismo —o su doble o su mitad— que la vez anterior)
            val same = noteV >= 1f || melV >= 1f || goodPeriod > 0f && listOf(1f, 2f, 0.5f).any { abs(period - goodPeriod * it) < goodPeriod * it * 0.07f }
            goodMs = if (same) goodMs + 500L else 500L
            goodPeriod = period
            if (!on && goodMs >= (if (byLevel) 3_500L else if (NOTES && noteV < 0.3f && melV < 1f) 3_000L else 2_500L)) {
                on = true; musicDb = 0f; quietMs = 0L; beatAt = 0L; periodMs = if (beatV >= 0.2f && period > 0f) period.toLong() else 545L
            }
        }
        // (el compás del baile: el de la canción si se siente; si no, uno tranquilo)
        if (on && top != null && beatV >= need * 0.75f) beat(top.x, count, period, at)
    }

    private fun miss() {
        if (goodMs > 0L) goodMs = max(0L, goodMs - 250L)
        badMs += 500L
        if (on && badMs >= (if (gated) 12_000L else 7_000L)) off()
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

    // ── 🩺 (935) los últimos 15 s que oyó el micrófono, solo en modo desarrollador y solo en la memoria (se guardan si tocas «Guardar sonido») ──
    @Volatile var keepSound = false
    private var tape: ByteArray? = null; private var tapeAt = 0; private var tapeFull = false
    private fun keep(b: ByteArray) {
        if (!keepSound) { tape = null; return }
        val t = tape ?: ByteArray(16_000 * 2 * 15).also { tape = it; tapeAt = 0; tapeFull = false }
        for (v in b) { t[tapeAt++] = v; if (tapeAt == t.size) { tapeAt = 0; tapeFull = true } }
    }
    /** Lo guardado, como archivo WAV (null = no hay nada). */
    @Synchronized fun wav(): ByteArray? {
        val t = tape ?: return null
        val d = if (tapeFull) t.copyOfRange(tapeAt, t.size) + t.copyOfRange(0, tapeAt) else t.copyOfRange(0, tapeAt)
        if (d.size < 32_000) return null
        val h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()).putInt(36 + d.size).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(16_000).putInt(32_000).putShort(2).putShort(16).put("data".toByteArray()).putInt(d.size)
        return h.array() + d
    }

    fun diagnostics(): String = "🎵 Música alrededor: " + (if (on) "SÍ" else "no") + " · ritmo parejo: " + (score * 100).toInt() + " de 100 (desde " +
        (if (byLevel) 42 else ((0.46f - 0.42f * notes).coerceIn(0.34f, 0.46f) * 100).toInt()) + ")" + (if (byLevel) "" else " · notas: " + (notes * 100).toInt() + " de 100 (desde " + (NEED_NOTES * 100).toInt() + ") · melodía: " + String.format(java.util.Locale.ROOT, "%.1f", melody) + " (desde " + NEED_MELODY + ")") + " · ~" + (60_000L / periodMs.coerceAtLeast(1L)) + " golpes por minuto · volumen " + loud.toInt() +
        " · mide con " + (if (byLevel) "el volumen del reconocedor de voz" else "el sonido completo")
}
