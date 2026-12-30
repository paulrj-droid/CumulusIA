package com.paulrj.cumulusia.ai

import java.util.Locale

/**
 * 🕒📅📆 (30-dic-2026, entrega 926) ¿Pide la HORA, la FECHA o el AÑO de ahora?
 * «Dame la hora», «necesito la hora», «¿qué hora es?» → HOUR · «quiero la fecha», «¿qué día es hoy?» → DATE ·
 * «¿en qué año estamos?», «dame el año» → YEAR. También juntas: «dame la hora y la fecha».
 * Tiene que ser TODA la frase: «¿a qué hora sale el bus?», «la fecha del partido», «¿en qué año murió…?» o «¿qué hora es en
 * Japón?» no son esto. Se mira tu frase en español (como la entiende la app) y, en los otros 13 idiomas, también la original.
 */
object ClockAsk {
    enum class Kind { HOUR, DATE, YEAR }

    fun asked(spanish: String, original: String = "", appLang: String = "es"): List<Kind> {
        if (spanish.length > 90) return emptyList()
        val es = runCatching { inSpanish(spanish) }.getOrDefault(emptyList())
        if (es.isNotEmpty()) return es
        val lang = appLang.lowercase(Locale.ROOT).substringBefore('-').substringBefore('_').let { if (it == "in") "id" else it }
        val rx = other[lang] ?: return emptyList()
        if (original.isBlank() || original.length > 90) return emptyList()
        val t = soft(original).let { if (lang in GLUED) it.replace(" ", "") else it }
        return listOf(Kind.HOUR to rx.first, Kind.DATE to rx.second, Kind.YEAR to rx.third).filter { it.second.matches(t) }.map { it.first }.take(1)
    }

    /** Minúsculas y sin signos (las tildes se quedan). */
    private fun soft(s: String) = s.lowercase(Locale.ROOT).replace('’', '\'').replace(Regex("[¿?¡!.,;:。、，！？؟،…\"«»-]+"), " ").replace(Regex("\\s+"), " ").trim()

    // ---------------- Español ----------------
    private const val LEAD = "((y|ya|ahora|oye|hola|a ver|bueno|ok|okey|por favor|disculpa|perdon|cumulus|emo|mira|entonces) )*"
    private const val TAIL = "( (por favor|porfa|porfavor|gracias|ahora|ahora mismo|ya|hoy|hoy dia|aqui|aca|po|en este momento|actualmente|cumulus|emo|entonces|exactamente))*"
    private const val VERB = "((me )?(dame|deme|das|da|dime|digame|decime|dices|di|quiero|quisiera|querria|necesito|ocupo|puedes|podrias|puede|podria|muestrame|sabes|sabe|pasame|entregame|gustaria|" +
        "quiero que me (des|digas|muestres)|necesito que me (des|digas|muestres)))( (darme|decirme|mostrarme|dar|decir|saber|ver|conocer|consultar))?"
    private const val HOUR = "(la hora( actual| exacta| de ahora| local| de aqui)?|(la )?hora actual)"
    private const val DATE = "(la fecha( actual| exacta| completa)?( del? (hoy|ahora|dia( de hoy)?))?|(la )?fecha (actual|de hoy))"
    private const val YEAR = "(el ano( actual| en (el )?que estamos| de ahora)?|(el )?ano actual)"
    private const val DAY = "(el dia( actual| de hoy| en (el )?que estamos)?|el dia de la semana|el mes( actual| en (el )?que estamos)?)"   // (solo con un verbo)
    private const val Q_HOUR = "(que horas? (es|son|tienes|tiene|tenemos|sera|seran|marca|marca tu reloj)|a que hora estamos|que hora|(tienes|tiene) (la )?hora)"
    private const val Q_DATE = "((a |en )?que (fecha|dia)( de la semana)? (es|estamos|tenemos|somos|vivimos|sera)|hoy (que|a que|en que) (dia|fecha)( de la semana)? (es|estamos)|a cuantos? estamos|a como estamos|" +
        "(en )?que mes (es|estamos)|cual es la fecha( actual| de hoy)?|que fecha|que dia)"
    private const val Q_YEAR = "((en |a )?que ano (es|estamos|vivimos|corre|va|tenemos)|en cual ano estamos|cual es el ano( actual)?|que ano)"
    private val esRx = Regex("^$LEAD((si |cual es |que )?$VERB )?(si )?(${"$HOUR|$DATE|$YEAR|$Q_HOUR|$Q_DATE|$Q_YEAR"})" +
        "((( y| e|) )($HOUR|$DATE|$YEAR|$DAY|$Q_HOUR|$Q_DATE|$Q_YEAR))*$TAIL$")
    private val esDayRx = Regex("^$LEAD$VERB $DAY(( y| e|) ($HOUR|$DATE|$YEAR|$DAY))*$TAIL$")
    private val hourWord = Regex("(?<![a-z])horas?(?![a-z])")
    private val dateWord = Regex("(?<![a-z])(fecha|dia|mes|a cuantos? estamos|a como estamos)(?![a-z])")
    private val yearWord = Regex("(?<![a-z])ano(?![a-z])")

    private fun inSpanish(raw: String): List<Kind> {
        val q = java.text.Normalizer.normalize(soft(raw), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        if (!esRx.matches(q) && !esDayRx.matches(q)) return emptyList()
        val clean = q.replace("hoy dia", "hoy")
        return listOf(Kind.HOUR to hourWord, Kind.DATE to dateWord, Kind.YEAR to yearWord)
            .mapNotNull { (k, rx) -> rx.find(clean)?.let { k to it.range.first } }.sortedBy { it.second }.map { it.first }
    }

    // ---------------- Los otros 13 idiomas (por si el traductor cambia la frase) ----------------
    private val GLUED = setOf("zh", "ja", "ko", "th")   // (se miran sin espacios)
    private fun rx(body: String, tail: String = "") = Regex("(?:$body)$tail")
    private val other: Map<String, Triple<Regex, Regex, Regex>> by lazy {
        val en = "( (right now|now|today|please|currently|thanks))*"; val enAsk = "((can you |could you )?(tell|give) me|(i )?(want|need)( to know)?|i would like( to know)?)"
        val pt = "( (agora|hoje|por favor|aqui))*"; val ptAsk = "((me )?(dá|dê|diga|diz|fala|passa)( me)?|(eu )?(quero|preciso|queria)( saber)?)"; val ptNeed = "(eu )?preciso d"
        val de = "( (heute|jetzt|gerade|bitte|denn|wir|eigentlich|wissen))*"; val deAsk = "((sag|nenn|gib|sage) mir|(ich )?(will|möchte|brauche|muss)( gerne?)?)"
        val fr = "( (maintenant|aujourd'hui|s'il te plaît|s'il vous plaît|stp|svp|actuellement))*"
        val frAsk = "((donne|dis|donnez|dites) moi|(je veux|je voudrais|j'aimerais)( savoir| connaître)?|j'ai besoin d(e|u)( savoir| connaître)?)"
        val it = "( (adesso|ora|oggi|per favore|esatta|attuale))*"; val itAsk = "(dammi|dimmi|mi (dici|dai)|(voglio|vorrei)( sapere| conoscere)?|ho bisogno (di|del|dell)( sapere)?|mi serve)"
        val id = "( (sekarang|hari ini|ini|tolong|ya|dong))*"; val idAsk = "((tolong )?(beri tahu|beritahu|kasih tahu|berikan|kasih|beri)( aku| saya)?|(aku |saya )?(mau|ingin|butuh|perlu)( tahu)?)"
        val vi = "( (rồi|vậy|thế|nhỉ|ạ|bây giờ|hôm nay|hiện tại|nay))*"; val viAsk = "((hãy )?(cho|nói cho)( tôi| mình| em| anh)? biết|(tôi|mình) (muốn|cần) biết)"
        val ru = "( (сейчас|сегодня|пожалуйста|у нас|теперь))*"; val ruAsk = "(скажи|скажите|подскажи|назови|дай|покажи|я хочу знать|хочу знать|хочу узнать|мне нужно знать|мне нужна|мне нужен|мне нужно)( мне)?"
        val ar = "( (الآن|الان|اليوم|من فضلك|لو سمحت))*"; val arAsk = "((أخبرني|اخبرني|أعطني|اعطني|قل لي|قولي لي)( ب)?|(أريد|اريد|أحتاج|احتاج)( إلى)?( أن أعرف| معرفة)?)"
        val zhAsk = "(请)?(告诉我|告訴我|我想知道|我要知道|我需要知道|给我|給我|我要|我需要)"
        mapOf(
            "en" to Triple(rx("(what time is it|what's the time|what is the time|do you have the time|($enAsk )?(the )?(current |exact )?time|$enAsk what time it is)".replace("($enAsk )?(the )?(current |exact )?time", "($enAsk )?the (current |exact )?time|current time"), en),
                rx("what('s| is) (the date|today's date|today|the day)|what (day|date) is (it|today)|what day of the week is it|($enAsk )?(the |today's )(current |exact )?date|current date|$enAsk what (day|date) it is", en),
                rx("(what|which) year (is it|is this|are we in)|($enAsk )?the (current )?year|current year|$enAsk what year it is", en)),
            "pt" to Triple(rx("que horas? (são|é)|(tem|você tem) (as )?horas|($ptAsk )?(as horas|a hora|que horas são)( atual| certa)?|${ptNeed}(a hora|as horas)", pt),
                rx("(em )?que (dia|data) (é|estamos)|que dia da semana é|qual (é )?a data( de hoje| atual)?|($ptAsk )?a data( de hoje| atual)?|${ptNeed}a data( de hoje| atual)?", pt),
                rx("(em )?que ano (é|estamos|nós estamos|a gente está)|qual (é )?o ano( atual)?|($ptAsk )?o ano( atual)?|${ptNeed}o ano( atual)?", pt)),
            "de" to Triple(rx("wie spät ist es|wie ?viel uhr ist es|wie ?viel uhr|($deAsk )?die (aktuelle )?uhrzeit|$deAsk wie spät es ist", de),
                rx("welche[rsn] (tag|datum|wochentag) (ist|haben)( es)?|den wievielten haben|der wievielte ist|($deAsk )?das (heutige |aktuelle )?datum", de),
                rx("(in )?welche[ms] jahr (ist|haben|sind|leben)( es)?|($deAsk )?das (aktuelle )?jahr", de)),
            "fr" to Triple(rx("quelle heure (est il|il est)|il est quelle heure|(t'as|tu as|vous avez|avez vous) l'heure|($frAsk )?(l'heure|heure)( actuelle| exacte)?", fr),
                rx("(on est )?quel jour( de la semaine)?( on est| est on| sommes nous| est ce| sommes)?|quelle( est)?( la)? date( sommes nous| est ce| on est| du jour| d'aujourd'hui)?|on est le combien|($frAsk )?la date( du jour| d'aujourd'hui| actuelle)?", fr),
                rx("(en |on est en )?quelle année( sommes nous| on est| est ce| est on)?|($frAsk )?(l'année|année)( actuelle| en cours)?", fr)),
            "it" to Triple(rx("che or[ae] (è|sono)|hai l'ora|($itAsk )?(l'ora|ora|che ore sono)", it),
                rx("che (giorno|data) è|che giorno della settimana è|quanti ne abbiamo|qual è la data( di oggi)?|($itAsk )?(la )?data( di oggi)?", it),
                rx("(in )?che anno (è|siamo)|($itAsk )?(l'anno|anno)( attuale| corrente)?", it)),
            "id" to Triple(rx("(sekarang )?(jam|pukul) berapa|$idAsk (jam berapa|waktu sekarang|jam sekarang|jam|waktunya)|waktu sekarang", id),
                rx("(hari ini |sekarang )?(tanggal berapa|hari apa)|($idAsk )?tanggal( hari ini| sekarang)?", id),
                rx("(sekarang |ini )?tahun berapa|$idAsk tahun( ini| sekarang| berapa)?|tahun sekarang", id)),
            "vi" to Triple(rx("(bây giờ )?(là )?mấy giờ|$viAsk (mấy giờ|giờ|thời gian)|giờ hiện tại", vi),
                rx("(hôm nay )?(là )?(ngày mấy|ngày bao nhiêu|ngày nào|thứ mấy|ngày gì)|hôm nay là ngày (mấy|nào|bao nhiêu)|$viAsk (ngày|hôm nay là ngày mấy)", vi),
                rx("(năm nay |bây giờ |hiện tại )?(là )?năm (bao nhiêu|nào|mấy)|$viAsk năm", vi)),
            "ru" to Triple(rx("который( сейчас)? час|сколько( сейчас)? времени|($ruAsk )(точное |текущее )?время|(точное|текущее) время|время сейчас|$ruAsk который час", ru),
                rx("какое( сегодня| сейчас)? число|какая( сегодня| сейчас)? дата|какой( сегодня| сейчас)? день( недели)?|$ruAsk (сегодняшнюю |сегодняшняя |текущую )?дат[ауы]|сегодняшняя дата|текущая дата", ru),
                rx("какой( сейчас| сегодня)?( идёт| идет)? год|в каком( мы)?( сейчас)? году( мы)?( живём| живем| находимся)?|$ruAsk (текущий |какой сейчас )?год|текущий год", ru)),
            "ar" to Triple(rx("كم الساعة|الساعة كم|ما( هو)? الوقت|كم الوقت|$arAsk ?(الساعة|الوقت|بالوقت|بالساعة)", ar),
                rx("ما( هو)? تاريخ اليوم|ما( هو)? التاريخ|كم التاريخ|(أي|اي) يوم( هذا| نحن)?|ما( هو)? اليوم|$arAsk ?(التاريخ|تاريخ اليوم|بالتاريخ)", ar),
                rx("(في )?(أي|اي) (سنة|عام)( نحن| هذه| هذا)?|ما( هي| هو)? (السنة|العام)( الحالية| الحالي)?|$arAsk ?(السنة|العام)( الحالية| الحالي)?", ar)),
            "zh" to Triple(Regex("(请问)?(现在|現在)?(是)?(几点|幾點)(了|钟|鐘|钟了|鐘了)?(现在|現在)?|(请|請)?(告诉我|告訴我|我想知道|我要知道|我需要知道)?(现在|現在|当前|當前)(的)?(时间|時間)|(请|請)?(告诉我|告訴我|我想知道)(时间|時間)"),
                Regex("(请问)?(今天|现在|現在)?(是)?(几号|幾號|几月几号|幾月幾號|几月几日|幾月幾日|什么日期|什麼日期|星期几|星期幾|礼拜几|禮拜幾|周几|哪天|什么日子)|($zhAsk)?(今天|当前|當前|现在|現在)(的)?日期|$zhAsk(的)?日期"),
                Regex("(请问)?(今年|现在|現在)?(是)?(哪一年|哪年|几几年|什么年份|什麼年份|哪個年份)|($zhAsk)?(今年|当前|當前|现在|現在)(的|是哪个|是哪個)?年份|$zhAsk(的)?年份")),
            "ja" to Triple(Regex("(今|いま)?(は)?(何時|なんじ)(ですか|だ|なの|かな|か教えて|か教えてください)?|((今|現在)の)?(時間|時刻)(を)?(教えて|知りたい)(ください|です)?|(今|現在)の(時間|時刻)(は)?|現在時刻"),
                Regex("(今日|きょう|今)?(は)?(何日|何月何日|何曜日|なんにち|何の日)(ですか|だ|なの|かな)?|((今日|今|現在)の)?日付(を|は|が)?(教えて|知りたい|何ですか)(ください|です)?|今日の日付(は)?"),
                Regex("(今年|今)?(は)?(西暦)?(何年|なんねん)(ですか|だ|なの|かな)?|((今年|今|現在)の)?(年|西暦)(を|は|が)(教えて|知りたい)(ください|です)?|現在の年")),
            "ko" to Triple(Regex("(지금|현재)?(은|이)?몇시(야|예요|에요|입니까|죠|지|인가요|니|인지알려줘)?(지금)?|(지금|현재)?(시간|시각)(을|를)?(좀)?(알려줘|알려주세요|말해줘|알고싶어)|(지금|현재)(시간|시각)(은)?"),
                Regex("(오늘)?(은|이)?(며칠|몇월며칠|무슨요일|무슨날)(이야|이에요|예요|입니까|인가요|이지|야)?|(오늘)?(의)?날짜(를|가)?(좀)?(알려줘|알려주세요|말해줘|알고싶어|뭐야|줘|주세요|필요해)|오늘(의)?날짜(는)?"),
                Regex("(올해|지금|금년)?(가|이|는|은)?(몇년도|몇년)(이야|이에요|예요|야|입니까|인가요|지)?|(올해|현재|지금)?(의)?(연도|년도)(를|가)?(좀)?(알려줘|알려주세요|말해줘|알고싶어|뭐야|줘|주세요|필요해)|(현재|올해)연도")),
            "th" to Triple(Regex("(ตอนนี้|ขณะนี้)?(กี่โมง|เวลาเท่าไหร่|เวลาเท่าไร|เวลาอะไร)(แล้ว|ครับ|คะ|ค่ะ|ตอนนี้)*|(ช่วย|ขอ|อยาก)?(บอก|รู้)เวลา(ตอนนี้|ปัจจุบัน|หน่อย|ครับ|คะ|ค่ะ|ฉัน)*|เวลาตอนนี้|เวลาปัจจุบัน"),
                Regex("(วันนี้)?(เป็น)?(วันที่เท่าไหร่|วันที่เท่าไร|วันอะไร|วันที่อะไร)(แล้ว|ครับ|คะ|ค่ะ)*|(ช่วย|ขอ|อยาก)?(บอก|รู้|ขอ)วันที่(วันนี้|ปัจจุบัน|หน่อย|ครับ|คะ|ค่ะ)*|วันที่วันนี้"),
                Regex("(ปีนี้|ตอนนี้)?(เป็น|คือ)?(ปีอะไร|ปีที่เท่าไหร่|ปีเท่าไหร่|ปีไหน|ปีพศอะไร|พศอะไร|คศอะไร)(แล้ว|ครับ|คะ|ค่ะ)*|(ช่วย|ขอ|อยาก)?(บอก|รู้|ขอ)ปี(นี้|ปัจจุบัน|หน่อย|ครับ|คะ|ค่ะ)*|ปีปัจจุบัน"))
        )
    }
}
