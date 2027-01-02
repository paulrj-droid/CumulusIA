package com.paulrj.cumulusia.ai

import java.text.Normalizer
import kotlin.math.abs

/**
 * 👇📰 (1-ene-2027, entrega 966) MIRA EL CHAT AL EMPEZAR CADA PARTE. Cuando ella relata algo que entregó en el chat (noticias, videos de YouTube, micros,
 * vuelos, maquillaje, delivery, vacaciones…), baja la cara y la mirada 2 segundos al empezar la parte 1, la 2, la 3… y la levanta mientras ya la va
 * contando. NO hay ninguna pausa: la voz sigue igual que siempre. Vale para los tres avatares. En una conversación normal no lo hace.
 *  • Nube antigua (lee el texto tal cual): se sabe en qué letra empieza cada parte ([parts], [places]) y [ReadClock] sigue por dónde va la voz.
 *  • Gemini Live (lo cuenta con sus palabras): [Teller] reconoce de cuál parte empieza a hablar, por lo que va diciendo.
 * Aquí solo hay cuentas (nada de Android); el movimiento está en AvatarLook.glance().
 */
object ChatGlance {
    /** false = como la 965 (no baja la mirada). */
    const val ON = true
    /** ¿También cuando responde la IA local (la del teléfono)? false = no, hasta que el señor diga si va. */
    const val LOCAL = false
    /** Cuánto mira hacia abajo · lo mínimo entre un vistazo y el siguiente (si dos partes vienen muy pegadas, uno vale por las dos). */
    const val DOWN_MS = 2_000L
    const val GAP_MS = 3_200L

    private val numRx = Regex("^[*_#>\\s]*(\\d{1,3}[.)]|\\d\\uFE0F?\\u20E3)\\s*\\S")
    private val dotRx = Regex("^[-*+•▪◦‣–]\\s+\\S")
    private val urlRx = Regex("https?://\\S+")

    /**
     * Las partes de una respuesta (cómo empieza cada una): las numeradas; si no hay, las viñetas o cada enlace con su nombre. Si trae algo para ver pero
     * es una sola cosa (una foto, un enlace, la tarjeta del clima, un código): una parte vacía = desde que empieza. Lista vacía = es conversación.
     * [files] = la respuesta lleva fotos o archivos.
     */
    fun parts(reply: String, files: Boolean = false): List<String> {
        val lines = reply.replace(Regex("```[\\s\\S]*?(```|$)"), "\n").lines().map { it.trim() }
            .filter { l -> urlRx.replace(l, "").count { it.isLetter() } >= 2 }
        val nums = lines.filter { numRx.containsMatchIn(it) }
        if (nums.size >= 2) return nums
        val rows = lines.filter { dotRx.containsMatchIn(it) || it.contains("://") }
        if (rows.size >= 2) return rows
        return if (files || reply.contains("://") || reply.contains("```")) listOf("") else emptyList()
    }

    /** En qué letra de [text] (lo que lee la voz) empieza cada parte. */
    fun places(text: String, heads: List<String>): IntArray {
        val out = ArrayList<Int>(); var from = 0
        for (h in heads) {
            val probe = h.trim().take(28).trim()
            if (probe.isEmpty()) { if (out.isEmpty()) out += 0; continue }
            val at = if (probe.length < 2) -1 else text.indexOf(probe, from)
            if (at < 0) continue
            out += at; from = at + probe.length
        }
        return out.toIntArray()
    }

    /** Cuánto se demora en decir cada letra (una letra = 1): los números, las pausas y las letras chinas o coreanas toman más. Va sumado. */
    internal fun weigh(t: String): FloatArray {
        val w = FloatArray(t.length + 1)
        for (i in t.indices) {
            val c = t[i]; val next = t.getOrNull(i + 1)
            w[i + 1] = w[i] + when {
                c.isLetter() -> when (c) { in '\u4E00'..'\u9FFF' -> 3f; in '\u3040'..'\u30FF' -> 2f; in '\uAC00'..'\uD7A3' -> 2.6f; else -> 1f }
                c.isWhitespace() -> 1f
                c.isDigit() -> if (next?.isDigit() == true || t.getOrNull(i - 1)?.isDigit() == true) 4.5f else 3f
                c in ".!?…;:" -> if (next == null || next.isWhitespace()) 6f else 1f
                c in "。！？；：" -> 6f
                c == ',' -> if (next?.isWhitespace() == true) 3f else 1f
                c in "，、()·—–" -> 2.5f
                c == '%' || c == '$' || c == '€' -> 7f
                else -> 0.3f
            }
        }
        return w
    }

    /**
     * 🕰️ POR DÓNDE VA LA VOZ que lee (nube antigua), sin tocarla: la voz de Android dice la palabra exacta; con ElevenLabs y la voz descargada se sabe a
     * qué hora empieza cada pedazo, y adentro se calcula por la velocidad (que se aprende sola) y se corrige en cada pausa que hace.
     */
    class ReadClock(text: String, private val starts: IntArray) {
        private val w = weigh(text)
        /** Dónde sigue hablando después de cada pausa (punto, coma, paréntesis…). */
        private val marks = ArrayList<Int>().apply {
            var last = ' '
            for (i in text.indices) if (!text[i].isWhitespace()) {
                if (i > 0 && (last in "。！？；：，、" || (text[i - 1].isWhitespace() && last in ".!?…;:,)·—–"))) add(i)
                last = text[i]
            }
        }
        private val cueP = ArrayList<Int>(); private val cueT = ArrayList<Long>(); private var used = -1
        private var atW = 0f; private var at = 0L
        private var exactW = -1f; private var exactAt = 0L
        private var still = 0L; private var measured = false
        private var next = 0

        /** Desde [t] suena lo que empieza en la letra [pos]. */
        @Synchronized fun cue(pos: Int, t: Long) { cueP += pos.coerceIn(0, w.size - 1); cueT += t }
        /** Justo en [t] empezó la palabra que está en la letra [pos]. */
        @Synchronized fun exact(pos: Int, t: Long) { exactW = w[pos.coerceIn(0, w.size - 1)]; exactAt = t }

        private fun learn(said: Float, ms: Long) {
            if (said < 40f || ms <= 0L) return
            val r = said / ms
            if (r in 0.007f..0.035f) { speed = if (learned) speed * 0.65f + r * 0.35f else r; learned = true }
        }

        /** ¿Empieza una parte ahora? [quiet] = en este momento la voz está en una pausa (false si no se puede medir). */
        @Synchronized fun tick(now: Long, quiet: Boolean): Boolean {
            if (next >= starts.size) return false
            val k = cueT.indexOfLast { it <= now }
            if (k > used) {
                if (used >= 0) learn(w[cueP[k]] - w[cueP[used]], cueT[k] - cueT[used])
                used = k; atW = w[cueP[k]]; at = cueT[k]; still = 0L
            }
            if (used < 0) return false
            // (la voz descargada avisa antes a qué hora empieza el pedazo que sigue: ahí la velocidad de este es exacta)
            val rate = if (used + 1 < cueT.size && cueT[used + 1] > at && w[cueP[used + 1]] > atW) (w[cueP[used + 1]] - atW) / (cueT[used + 1] - at) else speed
            val sure = exactW >= 0f && exactAt >= cueT[used]
            var p = if (sure) exactW + minOf((now - exactAt) * rate, 16f) else atW + (now - at) * rate
            val goal = w[starts[next]]
            var here = false
            if (quiet) { measured = true; if (still == 0L) still = now }
            else if (still > 0L) {
                // terminó una pausa: está justo después de un punto o una coma; el más cercano a lo calculado
                val long = now - still >= 120L; still = 0L
                if (long && !sure) marks.minByOrNull { abs(w[it] - p) }?.let { m ->
                    if (abs(w[m] - p) <= minOf(24f, 9f + (p - atW) * 0.2f)) { learn(w[m] - atW, now - at); atW = w[m]; at = now; p = atW; here = abs(atW - goal) < 1f }
                }
            }
            val go = here || (quiet && !sure && p >= goal - 9f) || p >= goal + (if (measured && !sure) 9f else 0f)
            if (!go) return false
            while (next < starts.size && w[starts[next]] <= maxOf(p, goal) + 1f) next++
            return true
        }

        companion object {
            /** Letras que dice por milésima de segundo (se aprende de la voz que esté usando). */
            @Volatile private var speed = 0.015f
            @Volatile private var learned = false
        }
    }

    // ---------------------------------------------------------------- 🎙️ Gemini Live
    private val stop = ("para como este esta estos estas esto sobre tras entre desde hasta pero porque cuando donde segun luego ante tiene tienen sera dice dijo hace hacia ayer hoy anos " +
        "nuevo nueva nuevos nuevas todo todos toda todas otra otro otras otros mas menos tambien ademas mientras noticia noticias chat lista primer primera segunda tercera ultimo ultima parte " +
        "puede pueden haber habia sido estan cada solo mucho muchos gran aqui ahora bueno mira dejo deje quieres cuente enlace enlaces foto fotos " +
        "quando onde segundo disse hoje ontem novo nova mais muito enquanto with from this that these those have will their they after over into about says said more than which while when where " +
        "also been were what your there first second third other news list today pour avec dans cette sont plus leur leurs apres avant depuis mais aussi comme selon nouvelle nouvelles premier " +
        "premiere deuxieme liste etre fait della delle degli sono dopo prima come anche questo questa nuovo nuova notizie notizia seconda oder nach uber gegen eine einen einer wird werden sind " +
        "sich auch mehr nicht dass beim neue neuen nachrichten erste zweite yang dengan untuk dari pada akan telah sudah dalam juga lebih berita daftar pertama kedua после перед также будет были " +
        "этого которыи новости список первая вторая التي الذي على الى بعد قبل هذا هذه الاخبار 뉴스 오늘 youtube video videos").split(" ").toSet()

    private class Word(val key: String, val at: Int, val value: Float)

    /** Las palabras que sirven para reconocer de qué habla (su raíz, dónde empieza y cuánto pesa). */
    private fun words(text: String, lang: String, title: Boolean): List<Word> {
        val out = ArrayList<Word>()
        val caps = Regex("\\p{L}{4,}").findAll(text).map { it.value.first().isUpperCase() }.toList()
        val names = lang != "de" && (!title || caps.count { it } * 2 <= caps.size + 1)   // (en un titular con Todas Las Palabras En Mayúscula no dice nada)
        var before = ""; var beforeAt = 0; var fresh = true
        for (m in Regex("[\\p{L}\\p{M}\\p{N}]+").findAll(text)) {
            val raw = m.value; val at = m.range.first
            val first = fresh || text.substring(0, at).trimEnd().lastOrNull()?.let { it in ".!?…:。！？\n" } == true
            fresh = false
            val x = Normalizer.normalize(Normalizer.normalize(raw.lowercase(java.util.Locale.ROOT), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), ""), Normalizer.Form.NFC)
            if (x.isEmpty()) continue
            val c = x[0]
            when {
                x.all { it.isDigit() } -> if (x.length in 2..3) out += Word(x, at, 0.7f)
                x.any { it in '\u4E00'..'\u9FFF' || it in '\u3040'..'\u30FF' } -> for (i in 0 until x.length - 1) {
                    val two = x.substring(i, i + 2)
                    if (two.any { it !in '\u3040'..'\u309F' }) out += Word(two, at + i, 0.6f)   // (lo que va solo en hiragana es gramática)
                }
                c in '\u0E00'..'\u0E7F' -> for (i in 0..x.length - 4) out += Word(x.substring(i, i + 4), at + i, 0.3f)
                c in '\uAC00'..'\uD7A3' -> if (x.length >= 2 && x !in stop) out += Word(x.take(2), at, 1f)
                lang == "vi" -> { if (before.isNotEmpty()) out += Word("$before $x", beforeAt, 0.8f); before = x; beforeAt = at }
                x in stop -> Unit
                c in '\u0600'..'\u06FF' -> x.replace(Regex("^(وال|بال|لل|ال|و)(?=.{3})"), "").let { if (it.length >= 3) out += Word(it.take(4), at, 1f) }
                x.length >= 4 -> out += Word(x.take(5), at, if (names && raw[0].isUpperCase() && !(title && first)) 1.6f else 1f)   // (un nombre propio vale más)
                x.length == 3 && raw.all { it.isUpperCase() } -> out += Word(x, at, 1f)   // (siglas)
            }
        }
        return out
    }

    /**
     * 🎙️ DE QUÉ PARTE EMPIEZA A HABLAR Gemini Live. Recibe lo que entregó en el chat (o lo que Cumulus le pasó) y lo que ella va diciendo. El primer
     * vistazo es cuando empieza a contarlo; los otros, cuando pasa a otra noticia, video u opción. Si no se reconoce ninguna (la contó con otras
     * palabras), uno cada cierto rato, siempre al empezar una frase.
     * La hora sale del sonido mismo: de todo lo que Gemini ha mandado, en qué proporción va esa frase.
     * [start] = false: no mira al empezar (todavía no se sabe si ya las está contando o solo dijo «déjeme buscarlas»).
     */
    class Teller(list: List<String>, private val lang: String, private var base: Long, private var from: Int, private val start: Boolean = true) {
        private var items: List<Map<String, Float>> = emptyList()
        private var many: Map<String, Int> = emptyMap()   // en cuántas partes sale cada palabra (la que sale en todas no dice nada)
        private var single = false
        private var fresh = true                      // recién entregado: el primer vistazo es al empezar
        private val before = StringBuilder()          // lo que contó en respuestas anteriores (para «sigue con las otras»)
        private var told: Set<Int> = emptySet()
        private var text = ""; private var w = FloatArray(1)
        private var spots: List<Int> = if (start) listOf(0) else emptyList(); private var fired = -1
        private var closed = false; private var endsAt = 0L; private var sentAt = 0L   // su respuesta ya llegó entera (y todavía puede estar sonando)
        /** (para el diagnóstico) cuántas partes ha reconocido. */
        var known = 0; private set
        /** Todavía está en la primera vez que lo cuenta. */
        val telling: Boolean get() = fresh

        init { more(list) }

        /** La lista definitiva del chat (ya traducida). */
        fun more(list: List<String>) {
            items = list.map { l -> words(l.replace(urlRx, "").replace(Regex("\\s*\\([^)]*\\)\\s*$"), ""), lang, true).groupBy { it.key }.mapValues { e -> e.value.maxOf { it.value } } }
            many = HashMap<String, Int>().also { h -> items.forEach { m -> m.keys.forEach { h[it] = (h[it] ?: 0) + 1 } } }
            single = list.size == 1
            told = if (before.isEmpty()) emptySet() else find(before.toString(), false, emptySet()).second
            if (text.isNotEmpty()) spots = find(text, fresh, told).first
        }

        /** Lo que va diciendo en esta respuesta (todo junto). */
        fun hear(all: String) {
            if (closed) done()
            if (all.length < from) from = 0
            val t = all.substring(from)
            if (t == text) return
            text = t; w = weigh(t); spots = find(t, fresh, told).first
        }

        /** ¿Empieza una parte ahora? [ends] = a qué hora termina de sonar todo lo que Gemini ha mandado; [sent] = cuánto sonido ha mandado (ms). */
        fun tick(now: Long, ends: Long, sent: Long): Boolean {
            if (closed && now > endsAt + 1_000L) done()
            if (text.isBlank() && (closed || sent <= base)) return false
            val p = spots.firstOrNull { it > fired } ?: return false
            val t = if (closed) soundsAt(p, endsAt, sentAt) else soundsAt(p, ends, sent)
            if (now < t) return false
            fired = p
            return now - t < LATE_MS
        }

        private fun soundsAt(p: Int, ends: Long, sent: Long): Long {
            val all = w[w.size - 1]
            return ends - ((sent - base) * (if (all <= 0f) 1f else 1f - w[minOf(p, w.size - 1)] / all)).toLong() - 120L
        }

        /** Terminó de mandar su respuesta (todavía puede estar sonando). */
        fun turnEnd(ends: Long, sent: Long) { if (closed) done(); closed = true; endsAt = ends; sentAt = sent; if (text.isBlank()) done() }

        /** La interrumpiste: lo que faltaba ya no va. */
        fun cut(sent: Long) { if (!closed) sentAt = sent; done() }

        private fun done() {
            if (text.isNotBlank()) { before.append(text).append('\n'); told = find(before.toString(), false, emptySet()).second; fresh = false }
            closed = false; text = ""; w = FloatArray(1); from = 0; base = sentAt; fired = -1; spots = if (fresh && start) listOf(0) else emptyList()
        }

        /** En qué letras de [t] pasa a otra parte, y cuáles ha contado. */
        private fun find(t: String, first: Boolean, old: Set<Int>): Pair<List<Int>, Set<Int>> {
            val w = weigh(t); val all = words(t, lang, false)
            val out = ArrayList<Int>(); val seen = HashSet(old)
            var item = -1; var last = -1000f; var hits = 0
            if (first) { if (start) out += 0; last = 0f }
            var a = 0; var q = 0
            var half = first && !start   // (venía hablando: esa frase ya empezó, no se mira a la mitad)
            while (a < t.length) {
                while (a < t.length && !t[a].isLetterOrDigit()) a++
                if (a >= t.length) break
                var b = a   // (hasta dónde llega la frase)
                while (b < t.length && !(t[b] in "。！？\n" || (t[b] in ".!?…" && (b + 1 >= t.length || t[b + 1].isWhitespace())))) b++
                val closed = b < t.length
                val acc = FloatArray(items.size); val since = IntArray(items.size) { -1 }; val used = HashSet<String>()
                var got = false; var mine = false
                while (q < all.size && all[q].at < b) {
                    val x = all[q++]
                    if (x.at < a || !used.add(x.key)) continue
                    for (k in items.indices) items[k][x.key]?.let { v -> acc[k] += minOf(v, x.value) / (many[x.key] ?: 1); if (since[k] < 0) since[k] = x.at }
                    var k = -1; var second = 0f
                    for (i in acc.indices) if (k < 0 || acc[i] > acc[k]) { if (k >= 0) second = acc[k]; k = i } else if (acc[i] > second) second = acc[i]
                    if (k < 0 || acc[k] < NEED || acc[k] < second + 0.4f) continue
                    if (k != item && k !in seen) {
                        // (desde el comienzo de la frase, o si en la misma frase ya habló de otra, desde la última coma)
                        val p = if (!got && !mine) a else t.lastIndexOfAny(charArrayOf(',', ';', ':', '—', '，', '、'), since[k]).let { if (it > a) it + 1 else since[k] }
                        if (!half && (out.isEmpty() || w[p] - last >= (if (first && hits == 0) FIRST else NEAR))) { out += p; last = w[p] }
                        seen += k; got = true; hits++
                    } else mine = true
                    item = k; acc.fill(0f); since.fill(-1)
                }
                if (!got && !mine && first && !single && closed && t[b] != '?' && t[b] != '？' && b - a >= 12 && w[a] - last >= (if (hits == 0) BLIND else BLIND_LONG)) { out += a; last = w[a] }
                a = b + 1; half = false
            }
            if (first) known = hits
            return out to seen
        }

        private companion object {
            const val LATE_MS = 3_500L       // (si se reconoce más tarde que esto, ya no va)
            const val NEED = 1.5f            // (dos palabras propias de esa parte, o un nombre)
            const val FIRST = 67f; const val NEAR = 48f            // 4,5 s desde el primero · 3,2 s entre los otros (15 letras = 1 segundo)
            const val BLIND = 135f; const val BLIND_LONG = 210f    // 9 s sin reconocer ninguna · 14 s si ya reconoció alguna
        }
    }
}

