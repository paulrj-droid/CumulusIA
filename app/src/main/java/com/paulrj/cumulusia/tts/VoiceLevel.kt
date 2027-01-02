package com.paulrj.cumulusia.tts

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/**
 * 🔊 (2-ene-2027, entregas 970 y 971) VOLUMEN PAREJO AL HABLAR, con cualquier voz: Android, ElevenLabs y .onnx.
 *
 * Las voces dicen unas frases más fuertes y otras más bajas (medido en el video del señor: de una frase a otra, hasta 8 dB; y hay frases que parten bajito y terminan
 * fuerte). En una noticia larga se oía que el volumen subía y bajaba solo. Aquí se mide cuánto suena cada tramo (como lo oye una persona, norma BS.1770) y se lleva,
 * de a poco, al volumen de SIEMPRE de esa voz. El volumen general no cambia, y la voz (timbre, entonación, parecido, velocidad) tampoco.
 *
 *  • [Live]: la voz de Android. El teléfono entrega cada pedacito cerca de medio segundo ANTES de que suene, y aquí se dice cuánto subir o bajar en cada instante.
 *  • [even]: ElevenLabs y .onnx. La parte completa ya está lista antes de sonar: se empareja entera.
 *
 * Aquí está solo el cálculo; quien lo usa es TtsEngineManager. Si algo falla, suena como antes.
 */
object VoiceLevel {
    /** false: como antes (la voz tal cual). */
    const val ON = true

    /** ¿A quién le toca ahora? (lo pone MainActivity: la IA de la nube). Sin esto, a nadie. */
    @Volatile var wanted: (() -> Boolean)? = null
    fun wantedNow(): Boolean = ON && (runCatching { wanted?.invoke() }.getOrNull() ?: false)

    private const val FRAME = 0.02      // (s) cada cuánto se mide
    private const val BACK = 35         // (× 20 ms) cuánto mira hacia atrás: el volumen de una frase, no el de una sílaba
    private const val AHEAD = 30        // (× 20 ms) cuánto mira hacia adelante (lo que ya llegó y todavía no suena)
    private const val KEEP = 0.85       // cuánto se empareja (1 = del todo)
    private const val MAX_DB = 6.0      // lo más que sube o baja
    private const val LEARN = 0.15      // cuánto aprende de cada lectura el «volumen de siempre»
    private const val PEAK = 0.95       // tope para que nunca se sature

    /** Una lectura en voz alta. [usual] = el volumen de siempre de esta voz, en dB (NaN si todavía no se conoce). */
    class Live(private val usual: Double) {
        private class Part(rate: Int, val chans: Int) {
            val n = max(1, (rate * FRAME).toInt()); val w = weights(rate)
            var power = DoubleArray(2048); var peak = FloatArray(2048); var m = 0
            var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0; var z1 = 0.0; var z2 = 0.0
            var sum = 0.0; var pk = 0; var inFrame = 0; var mix = 0; var chan = 0; var low = -1
            val msPerFrame = 1000.0 / rate
        }
        private val parts = HashMap<String, Part>()
        private var now: Part? = null; private var nowId = ""; private var t0 = 0.0; private var synced = false
        private var sumOn = 0.0; private var nOn = 0        // (lo que se ha oído de esta voz en esta lectura)
        private var cur = 0.0; private var goal = 0.0; private var lastAt = 0L
        var most = 0.0; private set                         // (lo más que subió o bajó, para el registro)

        /** Empieza a prepararse la parte [id]. */
        @Synchronized fun begin(id: String, rate: Int, chans: Int) { if (rate in 8_000..96_000 && chans in 1..2) parts[id] = Part(rate, chans) }

        /** Un pedacito de la voz (16 bits), un instante antes de que suene. */
        @Synchronized fun audio(id: String, pcm: ByteArray) {
            val p = parts[id] ?: return
            for (b in pcm) {
                if (p.low < 0) { p.low = b.toInt() and 0xFF; continue }
                val s = (b.toInt() shl 8) or p.low; p.low = -1
                p.mix += s; p.pk = max(p.pk, abs(s))
                if (++p.chan < p.chans) continue
                val v = p.mix / p.chans / 32768.0; p.mix = 0; p.chan = 0
                val w = p.w
                val y = w[0] * v + w[1] * p.x1 + w[2] * p.x2 - w[3] * p.y1 - w[4] * p.y2
                p.x2 = p.x1; p.x1 = v
                val z = y - 2.0 * p.y1 + p.y2 - w[5] * p.z1 - w[6] * p.z2
                p.y2 = p.y1; p.y1 = y; p.z2 = p.z1; p.z1 = z
                p.sum += z * z
                if (++p.inFrame < p.n) continue
                if (p.m == p.power.size) { p.power = p.power.copyOf(p.m * 2); p.peak = p.peak.copyOf(p.m * 2) }
                val e = p.sum / p.n
                p.power[p.m] = e; p.peak[p.m] = p.pk / 32768f; p.m++
                p.sum = 0.0; p.pk = 0; p.inFrame = 0
                if (db(e) > floor()) { sumOn += e; nOn++ }
            }
        }

        /** Empieza a sonar la parte [id]. */
        @Synchronized fun started(id: String, at: Long) {
            now = parts[id] ?: return
            if (nowId.isNotEmpty() && nowId != id) parts.remove(nowId)
            nowId = id; t0 = at + 40.0; synced = false
        }

        /** El teléfono avisa que va sonando justo la muestra [frame]: así se sabe exacto dónde va. */
        @Synchronized fun word(id: String, frame: Int, at: Long) {
            val p = now ?: return
            if (id != nowId || frame <= 0) return
            val t = at - frame * p.msPerFrame
            t0 = if (!synced) t else t0 + (t - t0) * 0.5
            synced = true
        }

        /** Cuánto subir (+) o bajar (−), en dB, lo que suena en este momento. */
        @Synchronized fun gain(at: Long): Double {
            val dt = if (lastAt == 0L) 0.04 else ((at - lastAt) / 1000.0).coerceIn(0.0, 0.5); lastAt = at
            val p = now ?: return cur
            val ref = reference()
            val pos = (at - t0) / (FRAME * 1000.0); val f = pos.toInt()
            if (!ref.isNaN() && f < p.m + 5) {
                var a = 0.0; var b = 0.0
                for (k in max(0, f - BACK)..min(p.m - 1, f + AHEAD)) {
                    if (db(p.power[k]) <= floor()) continue   // (las pausas no cuentan)
                    val d = (k - pos) / (if (k < pos) BACK + 1 else AHEAD + 1); val q = 1.0 - d * d
                    if (q > 0.0) { a += q * p.power[k]; b += q }
                }
                if (b > 3.0) goal = ((ref - db(a / b)) * KEEP).coerceIn(-MAX_DB, MAX_DB)
            }
            // que nunca se sature (mira un poco antes y un poco después, por si el reloj va algo corrido)
            var lim = MAX_DB
            for (k in max(0, f - 8)..min(p.m - 1, f + 15)) lim = min(lim, 20.0 * log10(PEAK / max(p.peak[k].toDouble(), 1e-4)))
            cur += (min(goal, lim) - cur) * (1.0 - exp(-dt / 0.15))
            cur = min(cur, max(lim, 0.0))
            if (abs(cur) > abs(most)) most = cur
            return cur
        }

        /** El volumen de siempre, con lo que se aprendió en esta lectura (NaN si no alcanzó a oír nada). */
        @Synchronized fun learned(): Double {
            val secs = nOn * FRAME
            if (secs < 3.0) return usual
            val mine = db(sumOn / nOn)
            return if (usual.isNaN() || abs(usual - mine) > 12.0) mine else usual + (mine - usual) * LEARN * min(1.0, secs / 20.0)
        }

        private fun heard(): Double = if (nOn * FRAME < 3.0) Double.NaN else db(sumOn / nOn)
        /** A qué volumen se lleva: el de siempre; la primera vez, el promedio de lo que va diciendo. */
        private fun reference(): Double { val h = heard(); return if (usual.isNaN() || (!h.isNaN() && abs(usual - h) > 12.0)) h else usual }
        private fun floor(): Double = max(-55.0, (if (usual.isNaN()) -32.0 else usual) - 18.0)
    }

    /** Audio ya abierto, de −1 a 1, con los canales intercalados. */
    class Pcm(val data: FloatArray, val rate: Int, val chans: Int)

    /**
     * Empareja [x] entero (lo cambia ahí mismo). [usual] = el volumen de siempre de esta voz en dB (NaN si todavía no se conoce).
     * Devuelve el nuevo «volumen de siempre», o null si no había nada que emparejar (audio muy corto o en silencio): queda tal cual.
     */
    fun even(x: FloatArray, rate: Int, chans: Int, usual: Double): Double? {
        if (chans !in 1..2 || rate !in 8_000..96_000) return null
        val n = (rate * FRAME).toInt(); val total = x.size / chans; val m = total / n
        if (m < 15) return null
        // 1) cuánto suena cada 20 ms, como lo oye una persona (dos filtros) y su punto más alto
        val w = weights(rate); val e = DoubleArray(m); val top = DoubleArray(m)
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0; var z1 = 0.0; var z2 = 0.0
        for (f in 0 until m) {
            var sum = 0.0; var pk = 0f
            for (i in f * n until (f + 1) * n) {
                var s = 0.0
                for (c in 0 until chans) { val a = x[i * chans + c]; s += a; pk = max(pk, abs(a)) }
                val v = s / chans
                val y = w[0] * v + w[1] * x1 + w[2] * x2 - w[3] * y1 - w[4] * y2
                x2 = x1; x1 = v
                val z = y - 2.0 * y1 + y2 - w[5] * z1 - w[6] * z2
                y2 = y1; y1 = y; z2 = z1; z1 = z
                sum += z * z
            }
            e[f] = sum / n; top[f] = pk.toDouble()
        }
        // 2) dónde está hablando (las pausas no cuentan)
        val lo = DoubleArray(m) { db(e[it]) }
        val loud = lo.sortedArray()[(m * 0.95).toInt().coerceAtMost(m - 1)]
        val on = BooleanArray(m) { lo[it] > loud - 20.0 && lo[it] > -55.0 }
        var sumOn = 0.0; var nOn = 0
        for (f in 0 until m) if (on[f]) { sumOn += e[f]; nOn++ }
        if (nOn < 10) return null
        val mine = db(sumOn / nOn)
        // (una frase corta enseña menos que una parte larga)
        val goal = if (usual.isNaN() || abs(usual - mine) > 12.0) mine else usual + (mine - usual) * LEARN * min(1.0, nOn * FRAME / 10.0)
        // 3) volumen de cada tramo, y cuánto le falta o le sobra
        val h = BACK; val hw = DoubleArray(2 * h + 1) { bell(it, 2 * h + 1) }
        val g = DoubleArray(m) { Double.NaN }
        for (f in 0 until m) {
            var a = 0.0; var b = 0.0
            for (k in max(0, f - h)..min(m - 1, f + h)) if (on[k]) { val q = hw[k - f + h]; a += q * e[k]; b += q }
            if (b > 3.0) g[f] = ((goal - db(a / b)) * KEEP).coerceIn(-MAX_DB, MAX_DB)
        }
        bridge(g)                       // (en las pausas: pasa suave de una frase a la otra)
        val slow = smooth(g, 10)        // (sin saltos)
        // 4) que nunca se sature
        val lim = DoubleArray(m) { 20.0 * log10(PEAK / max(top[it], 1e-4)) }
        for (f in 0 until m) { var q = slow[f]; for (k in max(0, f - 5)..min(m - 1, f + 5)) q = min(q, lim[k]); g[f] = q }
        val gain = smooth(g, 5)
        for (f in 0 until m) gain[f] = 10.0.pow(gain[f] / 20.0)
        // 5) se aplica, pasando de un valor al otro poquito a poco
        for (i in 0 until total) {
            val p = (i + 0.5) / n - 0.5
            val a = p.toInt().coerceIn(0, m - 1); val b = min(a + 1, m - 1); val q = (p - a).coerceIn(0.0, 1.0)
            val k = (gain[a] * (1.0 - q) + gain[b] * q).toFloat()
            for (c in 0 until chans) x[i * chans + c] *= k
        }
        return goal
    }

    /** Campana (sin llegar a cero en las puntas). */
    private fun bell(i: Int, n: Int): Double = 0.5 - 0.5 * cos(2.0 * PI * (i + 1) / (n + 1))

    private fun smooth(v: DoubleArray, r: Int): DoubleArray = DoubleArray(v.size) { f ->
        var a = 0.0; var b = 0.0
        for (k in -r..r) { val q = bell(k + r, 2 * r + 1); a += q * v[(f + k).coerceIn(0, v.size - 1)]; b += q }
        a / b
    }

    /** Rellena lo que no se pudo medir con una línea entre lo de antes y lo de después. */
    private fun bridge(v: DoubleArray) {
        var last = -1
        for (i in v.indices) {
            if (v[i].isNaN()) continue
            if (last < 0) for (k in 0 until i) v[k] = v[i]
            else for (k in last + 1 until i) v[k] = v[last] + (v[i] - v[last]) * (k - last) / (i - last)
            last = i
        }
        for (k in last + 1 until v.size) v[k] = if (last < 0) 0.0 else v[last]
    }

    /** Lo guarda como .wav (sin comprimir: no pierde calidad), para el mismo reproductor de siempre. */
    fun writeWav(pcm: Pcm, file: File) {
        val bytes = pcm.data.size * 2
        BufferedOutputStream(FileOutputStream(file), 1 shl 16).use { o ->
            fun i32(v: Int) { o.write(v); o.write(v shr 8); o.write(v shr 16); o.write(v shr 24) }
            fun i16(v: Int) { o.write(v); o.write(v shr 8) }
            o.write("RIFF".toByteArray()); i32(36 + bytes); o.write("WAVEfmt ".toByteArray()); i32(16)
            i16(1); i16(pcm.chans); i32(pcm.rate); i32(pcm.rate * pcm.chans * 2); i16(pcm.chans * 2); i16(16)
            o.write("data".toByteArray()); i32(bytes)
            for (s in pcm.data) i16(Math.round(s * 32767f).coerceIn(-32767, 32767))
        }
    }

    private fun db(power: Double): Double = 10.0 * log10(power + 1e-12)

    /** Filtros de la norma BS.1770 para cualquier calidad de audio: [b0, b1, b2, a1, a2 del primero; a1, a2 del segundo (1, −2, 1 arriba)]. */
    private fun weights(rate: Int): DoubleArray {
        var k = tan(PI * 1681.974450955533 / rate); val q = 0.7071752369554196
        val vh = 10.0.pow(3.999843853973347 / 20.0); val vb = vh.pow(0.4996667741545416); val a0 = 1.0 + k / q + k * k
        val r = doubleArrayOf((vh + vb * k / q + k * k) / a0, 2.0 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0,
            2.0 * (k * k - 1.0) / a0, (1.0 - k / q + k * k) / a0, 0.0, 0.0)
        k = tan(PI * 38.13547087602444 / rate); val q2 = 0.5003270373238773; val d = 1.0 + k / q2 + k * k
        r[5] = 2.0 * (k * k - 1.0) / d; r[6] = (1.0 - k / q2 + k * k) / d
        return r
    }
}
