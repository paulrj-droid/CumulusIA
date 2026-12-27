package com.paulrj.cumulusia.ai

import java.util.Locale

/**
 * 🏠 (entrega 894) DE QUÉ PAÍS son las noticias que pides, en los 14 idiomas de la app:
 *   • «noticias nacionales» / «国内新闻» / «national news»…   → tu país
 *   • «noticias de mi país» / «我国新闻» / «news from my country»… → tu país
 *   • «noticias de China» / «中国新闻» / «новости Китая»…     → el país que nombras (siempre manda sobre lo demás)
 *
 * «Tu país»: el de tu tarjeta SIM si allí se habla el idioma que elegiste en la app. Si no (un chino con chip de Chile y la app
 * en chino), el país de tu idioma: primero el que tenga puesto tu teléfono (inglés de Reino Unido → Reino Unido) y si no, el
 * principal de ese idioma. En español siempre es el de tu tarjeta SIM, como antes.
 */
object NewsCountry {
    private const val NL = "(?<![\\p{L}])"
    private const val NR = "(?![\\p{L}])"

    /** «nacionales» o «mi país» en español (también como lo deja el traductor: «noticias domésticas», «noticias internas»). */
    private val homeEs = Regex("(?iu)$NL(nacional(es)?|(mi|nuestro|mi propio) pa[ií]s|mi (patria|naci[oó]n)|noticias (dom[eé]sticas|internas))$NR")

    /** Lo mismo, tal como se escribe en cada idioma de la app. */
    private val homeByLang: Map<String, Regex> = mapOf(
        "en" to Regex("(?iu)$NL(national|domestic|nationwide|(my|our) (own )?(home )?(country|nation|homeland)|(my|our) homeland|home country)$NR"),
        "ru" to Regex("(?iu)$NL(национальн\\p{L}*|внутренн\\p{L}* новост\\p{L}*|новост\\p{L}* внутри страны|отечественн\\p{L}*|" +
            "(мо|наш|сво)\\p{L}{1,3} (родн\\p{L}* )?(стран\\p{L}{1,2}|родин\\p{L}{1,2})|(в|по) стране)$NR"),
        "zh" to Regex("国内|國內|我国|我國|本国|本國|我们国家|我們國家|我的国家|我的國家|我的祖国|我的祖國|祖国|祖國|全国|全國"),
        "ko" to Regex("국내|우리 ?나라|내 ?나라|나의 나라|제 나라|자국|본국|조국|모국|전국 ?뉴스|전국 ?소식"),
        "ja" to Regex("国内|自国|我が国|わが国|(私|僕|俺|自分|うち)の国|私たちの国|母国|祖国|全国"),
        "pt" to Regex("(?iu)$NL(naciona(l|is)|(d?o )?(meu|nosso) (pr[oó]prio )?pa[ií]s|minha (p[aá]tria|na[cç][aã]o)|do pa[ií]s)$NR"),
        "de" to Regex("(?iu)$NL(national(e|en|er|es)?|nationalnachrichten|inland(s|es)?|inlandsnachrichten|inl[aä]ndisch\\p{L}*|bundesweit\\p{L}*|" +
            "(mein|unser|unsr)(em|er|es|en)? (eigenen |eigenes )?(heimat)?land(e|es)?|(meiner|unserer|meine|unsere) heimat|heimatland(es)?)$NR"),
        "fr" to Regex("(?iu)$NL(national(e|es)?|nationaux|(mon|notre) (propre )?pays|ma (patrie|nation)|du pays)$NR"),
        "it" to Regex("(?iu)$NL(nazional[ei]|((il|del|nel|dal) )?(mio|nostro) (proprio )?paese|mia (patria|nazione)|del paese|notizie interne|interni)$NR"),
        "id" to Regex("(?iu)$NL(nasional|dalam negeri|tanah air|(negara|negeri)(ku| (saya|aku|kami|kita|sendiri)))$NR"),
        "vi" to Regex("(?iu)$NL(trong nước|quốc nội|(?<!đa )quốc gia|(đất )?nước (của )?(tôi|mình|ta|chúng tôi|chúng ta|em|nhà)|quê hương|tổ quốc)$NR"),
        "th" to Regex("(?<!ต่าง)(ในประเทศ|ภายในประเทศ|ระดับชาติ|บ้านเรา)|ประเทศ(ของ)?(ฉัน|ผม|ดิฉัน|เรา|หนู|ตัวเอง)"),
        "ar" to Regex("محلية|المحلية|وطنية|الوطنية|(?<![\\p{L}])[وفبلك]?(بلدي|بلادي|بلدنا|بلادنا|وطني|وطننا)(?![\\p{L}])|داخلية|الداخلية")
    )

    /** ¿Pide las noticias de SU país? [es] = el pedido en español; [original] = lo que escribió, en su idioma. */
    fun asksHome(es: String, original: String?, lang: String): Boolean =
        homeEs.containsMatchIn(es) || (original != null && homeByLang[short(lang)]?.containsMatchIn(original) == true)

    // 📍 (895) «noticias de aquí», «locales», «de donde estoy», «de este país»: el país donde ESTÁS (por la red y la ubicación)
    private val hereEs = Regex("(?iu)$NL(de (aqu[ií]|ac[aá])|donde (estoy|me encuentro|ando)|(de|en) este pa[ií]s|noticias locales|locales|de mi (ubicaci[oó]n|zona))$NR")
    private val hereByLang: Map<String, Regex> = mapOf(
        "en" to Regex("(?iu)$NL(local news|from here|around here|where i am|this country|near me)$NR"),
        "ru" to Regex("(?iu)$NL(местн\\p{L}* новост\\p{L}*|местн\\p{L}*|где я (сейчас )?нахожусь|эт(ой|а) стран(ы|е|а))$NR"),
        "zh" to Regex("本地|当地|當地|这里的|這裡的|我所在|我在的国家|我在的國家|这个国家|這個國家"),
        "ko" to Regex("현지|여기 ?(뉴스|소식)|내가 있는|이 나라"),
        "ja" to Regex("現地|地元|ここの|私がいる|今いる|この国"),
        "pt" to Regex("(?iu)$NL(locais|daqui|onde (eu )?estou|deste pa[ií]s)$NR"),
        "de" to Regex("(?iu)$NL(lokale?n?|lokalnachrichten|von hier|hiesigen?|wo ich (gerade )?bin|diesem land)$NR"),
        "fr" to Regex("(?iu)$NL(locales?|d['’]ici|o[uù] je (suis|me trouve)|ce pays)$NR"),
        "it" to Regex("(?iu)$NL(locali|di qui|dove (sono|mi trovo)|questo paese)$NR"),
        "id" to Regex("(?iu)$NL(lokal|setempat|di sini|tempat saya|negara ini)$NR"),
        "vi" to Regex("(?iu)$NL(địa phương|ở đây|tại đây|nơi tôi (đang )?(ở|sống)|nước này)$NR"),
        "th" to Regex("ท้องถิ่น|ที่นี่|ที่ฉันอยู่|ที่ผมอยู่|ประเทศนี้"),
        "ar" to Regex("(?<![\\p{L}])(من هنا|هنا|حيث أنا|هذا البلد|مكاني)(?![\\p{L}])")
    )

    /** ¿Pide las noticias de DONDE ESTÁ? */
    fun asksHere(es: String, original: String?, lang: String): Boolean =
        hereEs.containsMatchIn(es) || (original != null && hereByLang[short(lang)]?.containsMatchIn(original) == true)

    /** Para el enlace de YouTube: «noticias de mi país», «de aquí»… → «noticias de Chile». */
    val placeWordsRx = Regex("(?iu)$NL(((de|del|en) )?(mi|nuestro|este) pa[ií]s|de (aqu[ií]|ac[aá])|((de|en) )?donde (estoy|me encuentro|ando)|de mi (ubicaci[oó]n|zona))$NR")

    fun short(lang: String): String = lang.substringBefore('-').substringBefore('_').lowercase(Locale.ROOT).let { if (it == "in") "id" else it }

    /** Países donde se hablan varios idiomas de la app (además del principal). */
    private val alsoSpoken = mapOf(
        "CH" to setOf("de", "fr", "it"), "BE" to setOf("fr", "de"), "LU" to setOf("fr", "de"), "CA" to setOf("en", "fr"),
        "SG" to setOf("en", "zh"), "MY" to setOf("en", "zh"), "HK" to setOf("zh", "en"), "MO" to setOf("zh", "pt"), "US" to setOf("en", "es")
    )

    /** El país principal de cada idioma de la app. */
    private val mainCountry = mapOf(
        "en" to "US", "ru" to "RU", "zh" to "CN", "ko" to "KR", "ja" to "JP", "pt" to "BR", "de" to "DE", "fr" to "FR",
        "it" to "IT", "id" to "ID", "vi" to "VN", "th" to "TH", "ar" to "SA"
    )

    /**
     * «Mi país». [sim] = el de la tarjeta SIM o la red · [phone] = los idiomas puestos en el teléfono («zh» a «TW», «en» a «GB»…) ·
     * [langOf] = idioma principal de un país · [known] = países con noticias propias.
     */
    fun home(appLang: String, sim: String, phone: List<Pair<String, String>>, langOf: (String) -> String?, known: Set<String>): String {
        val lang = short(appLang)
        if (lang == "es" || langOf(sim) == lang || alsoSpoken[sim]?.contains(lang) == true) return sim
        phone.firstOrNull { (l, c) -> short(l) == lang && c.uppercase(Locale.ROOT) in known }?.let { return it.second.uppercase(Locale.ROOT) }
        return mainCountry[lang] ?: sim
    }

    // ---------------- El nombre del país, en el idioma de la app ----------------

    /** Otras formas comunes de nombrar un país (además de su nombre oficial en cada idioma). */
    private val alias: Map<String, List<Pair<String, String>>> = mapOf(
        "en" to listOf("UK" to "GB", "U.K." to "GB", "England" to "GB", "Britain" to "GB", "Great Britain" to "GB", "Holland" to "NL",
            "Czech Republic" to "CZ", "Turkey" to "TR", "South Korea" to "KR", "North Korea" to "KP", "Emirates" to "AE"),
        "ru" to listOf("США" to "US", "Америка" to "US", "Корея" to "KR", "Южная Корея" to "KR", "Южной Кореи" to "KR", "Северная Корея" to "KP",
            "Северной Кореи" to "KP", "Англия" to "GB", "Британия" to "GB", "Голландия" to "NL", "Чехия" to "CZ", "Египта" to "EG",
            "Саудовской Аравии" to "SA", "Эмираты" to "AE", "Новой Зеландии" to "NZ"),
        "zh" to listOf("英国" to "GB", "英國" to "GB", "朝鲜" to "KP", "北韩" to "KP", "香港" to "HK", "台湾" to "TW", "台灣" to "TW", "沙特" to "SA", "阿联酋" to "AE"),
        "ko" to listOf("영국" to "GB", "대만" to "TW", "홍콩" to "HK", "북한" to "KP", "사우디" to "SA", "터키" to "TR", "체코" to "CZ"),
        "ja" to listOf("英国" to "GB", "北朝鮮" to "KP", "台湾" to "TW", "香港" to "HK", "サウジ" to "SA", "チェコ" to "CZ", "豪州" to "AU"),
        "pt" to listOf("EUA" to "US", "Inglaterra" to "GB", "Holanda" to "NL", "Coreia" to "KR"),
        "de" to listOf("USA" to "US", "England" to "GB", "Großbritannien" to "GB", "Holland" to "NL", "Südkorea" to "KR", "Nordkorea" to "KP"),
        "fr" to listOf("USA" to "US", "Angleterre" to "GB", "Grande-Bretagne" to "GB", "Hollande" to "NL", "Corée" to "KR"),
        "it" to listOf("USA" to "US", "Inghilterra" to "GB", "Gran Bretagna" to "GB", "Olanda" to "NL", "Corea" to "KR"),
        "id" to listOf("Inggris" to "GB", "Belanda" to "NL", "Korea" to "KR", "Cina" to "CN"),
        "vi" to listOf("Mỹ" to "US", "nước Anh" to "GB", "Hàn Quốc" to "KR", "Triều Tiên" to "KP", "Đài Loan" to "TW", "Hồng Kông" to "HK",
            "nước Đức" to "DE", "nước Pháp" to "FR", "nước Ý" to "IT", "nước Nga" to "RU", "nước Úc" to "AU"),
        "th" to listOf("อเมริกา" to "US", "อังกฤษ" to "GB", "เกาหลี" to "KR", "เกาหลีเหนือ" to "KP", "ไต้หวัน" to "TW", "ฮ่องกง" to "HK", "ซาอุ" to "SA"),
        "ar" to listOf("أمريكا" to "US", "امريكا" to "US", "بريطانيا" to "GB", "انجلترا" to "GB", "إنجلترا" to "GB", "هولندا" to "NL",
            "ألمانيا" to "DE", "المانيا" to "DE", "ايطاليا" to "IT", "كوريا" to "KR", "الإمارات" to "AE", "الامارات" to "AE", "السعودية" to "SA", "تركيا" to "TR")
    )

    private fun glued(name: String) = name.any {
        val u = Character.UnicodeScript.of(it.code)
        u == Character.UnicodeScript.HAN || u == Character.UnicodeScript.HIRAGANA || u == Character.UnicodeScript.KATAKANA ||
            u == Character.UnicodeScript.HANGUL || u == Character.UnicodeScript.THAI
    }

    /** Un nombre suelto dentro del texto: en ruso con sus terminaciones («Китая», «в Германии»), en árabe con sus prefijos («بالصين»). */
    private fun nameRx(name: String, lang: String): Regex {
        val q = Regex.escape(name)
        return when {
            lang == "ru" && !name.contains(' ') && name.length >= 4 && name.last() in "аяйь" ->
                Regex("(?iu)$NL${Regex.escape(name.dropLast(1))}(а|я|й|ь|е|и|у|ю|ы|ой|ей|ою|ею|ем|ём)$NR")
            lang == "ru" && !name.contains(' ') && name.length >= 5 -> Regex("(?iu)$NL$q(а|у|е|ом)?$NR")
            lang == "ar" -> Regex("$NL[وفبك]?$q$NR" + (if (name.startsWith("ال")) "|${NL}و?لل${Regex.escape(name.drop(2))}$NR" else "|${NL}و?ل$q$NR"))
            // (nombres de 2 o 3 letras —«UK», «Mỹ», «EUA»—: con sus mayúsculas, para no confundirlos con otra palabra)
            name.length <= 3 -> Regex("$NL$q$NR")
            else -> Regex("(?iu)$NL$q$NR")
        }
    }

    private val tables = java.util.concurrent.ConcurrentHashMap<String, List<Pair<String, String>>>()

    /** El país nombrado en [text], con los nombres del idioma [appLang] (todos los países con noticias). null = no nombra ninguno. */
    fun byName(text: String, appLang: String, known: Set<String>): String? {
        val lang = short(appLang)
        if (lang == "es" || text.isBlank()) return null
        val table = tables.getOrPut(lang) {
            (known.map { c -> Locale("", c).getDisplayCountry(Locale(lang)) to c } + alias[lang].orEmpty())
                .filter { (n, c) -> n.length >= 2 && n != c }
                .distinct().sortedByDescending { it.first.length }   // (el más largo primero: «Indonesia» antes que «India»)
        }
        for ((name, code) in table) {
            if (name == "タイ") { if (Regex("(?<![ァ-ヶー])タイ(?![ァ-ヶー])").containsMatchIn(text)) return code; continue }
            if (glued(name)) { if (text.contains(name)) return code } else if (nameRx(name, lang).containsMatchIn(text)) return code
        }
        return null
    }

    // ---------------- «Dame las nacionales», «¿qué pasa en mi país?» ----------------

    private val bareRx = Regex("(?iu)^[¿¡\\s]*((y|ahora|oye|hola|bueno|ok|por favor)[,\\s]+)*" +
        "((dame|deme|quiero|quisiera|mu[eé]strame|ponme|pon|tr[aá]eme|necesito|dime|cu[eé]ntame|p[aá]same|l[eé]eme|me das|puedes darme)\\s+)?(ver\\s+|leer\\s+|saber\\s+)?" +
        "((las|los)\\s+)?(nacionales)((\\s+(e|y)\\s+(las\\s+)?internacionales)?(\\s+de\\s+(mi|nuestro)\\s+pa[ií]s)?(\\s+(de\\s+)?hoy)?([,\\s]+por favor)?)[\\s.!?]*$")
    private val whatHappensRx = Regex("(?iu)$NL(qu[eé]|lo que|algo de lo que)\\s+(est[aá]\\s+(pasando|ocurriendo|sucediendo)|pasa|pas[oó]|ocurre|sucede|ha\\s+pasado|hay\\s+de\\s+nuevo)\\s+" +
        "((hoy|ahora)\\s+)?en\\s+(mi|nuestro)\\s+pa[ií]s$NR")

    /** «Dame las nacionales» → «Dame las noticias nacionales»; «¿qué está pasando en mi país?» → noticias de mi país. Lo demás queda igual. */
    fun asNews(prompt: String): String {
        if (prompt.length > 120 || Regex("(?iu)noticia|titular").containsMatchIn(prompt)) return prompt
        if (bareRx.matches(prompt)) return Regex("(?iu)${NL}nacionales").replaceFirst(prompt, "noticias nacionales")
            .replace(Regex("(?iu)${NL}los noticias"), "las noticias")
        if (whatHappensRx.containsMatchIn(prompt) && prompt.trim().split(Regex("\\s+")).size <= 12) return "noticias de mi país"
        return prompt
    }
}
