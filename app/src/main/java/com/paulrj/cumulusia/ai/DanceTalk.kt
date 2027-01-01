package com.paulrj.cumulusia.ai

import java.text.Normalizer
import java.util.Locale

/**
 * 💃🗣️ (30-dic-2026, entrega 933) LO QUE LE DICES SOBRE EL BAILE, en los 14 idiomas:
 *   STOP  = «no bailes», «para de bailar», «deja de bailar», «no quiero que bailes»…
 *   FOCUS = «céntrate en mí», «concentrémonos», «enfoquémonos», «vamos a trabajar»… (solo cuenta si está bailando)
 *   DANCE = «baila», «ponte a bailar», «sigue bailando», «no dejes de bailar»…
 * En español vale siempre; en los otros idiomas, cuando la app está en ese idioma.
 */
object DanceTalk {
    enum class Order { NONE, DANCE, STOP, FOCUS }

    private const val A = "(?iu)(?<!\\p{L})("
    private const val Z = ")(?!\\p{L})"
    private fun rx(s: String) = Regex(A + s + Z)

    private val esKeep = rx("no (dejes|pares) de bailar|(sigue|continua) bailando")
    private val esStop = rx("no (me )?bailes|no (quiero|quisiera|me gusta|necesito|te pedi) que (tu )?(me )?bailes|" +
        "(para|deja|dejate|termina|basta|detente|pare|deje|parale)( ya)? (de |con |con el |el )(tanto )?(bailar|baile|bailecito)|" +
        "no (sigas|estes) bailando|no (te pongas|vuelvas|empieces) a bailar|no mas baile|nada de (bailar|baile|bailes)|" +
        "no es (momento|hora) (de|para) bailar|ya no (quiero|bailes)( mas)? baile|(quiero |necesito )?que (dejes|pares|termines) de bailar|(termine|terminar|parar|dejar) de bailar")
    private val esFocus = rx("centrate|concentrate|enfocate|concentremonos|centremonos|enfoquemonos|enfoquemosnos|nos (concentremos|enfoquemos|centremos)|" +
        "vamos a (trabajar|concentrarnos|enfocarnos)|hay que (trabajar|concentrarse|enfocarse)|tenemos que (trabajar|concentrarnos|enfocarnos)|" +
        "(ponte|pongamonos) a trabajar|(ponte|pongamonos) seri[oa]s?|estamos trabajando|trabajemos|sigamos (trabajando|con (el trabajo|lo nuestro))|" +
        "a trabajar|hazme caso|pon(me|e)? (mas )?atencion|presta(me)? (mas )?atencion|(no )?me distraes|no me dejas concentrar(me)?")
    private const val ES_LEAD = "^((ya|ahora|oye|mira|por favor|ok|okey|bueno|dale|si|y|entonces|cumulus|emo|hola|ven|pero|tu|eso) )*"
    private val esDance = Regex(ES_LEAD + "(baila|bailame|bailate|bailemos|bailes|ponte a bailar|(si )?puedes (volver a )?bailar|quiero que (tu )?(me )?bailes|quiero ver(te)? bailar|" +
        "vuelve a bailar|vamos a bailar|a bailar|hazme un baile|empieza a bailar|bailas conmigo)( \\p{L}+){0,4}$")
    private val esFill = setOf("ya", "asi", "que", "en", "lo", "mi", "por", "favor", "ahora", "estamos", "haciendo", "y", "o", "nosotros", "oye", "mejor", "no",
        "de", "a", "me", "la", "el", "con", "esto", "eso", "mas", "si", "bueno", "ok", "mira", "pero", "cumulus", "emo", "tu", "un", "poco", "momento", "gracias", "aqui",
        "tenemos", "nuestro", "nuestra", "trabajo", "trabajando", "quiero", "te", "dije", "porque", "para", "bien", "solo", "conmigo", "señor", "senor")

    /** idioma → (no pares de bailar, no bailes, concéntrate, baila) */
    private class L(val keep: Regex, val stop: Regex, val focus: Regex, val dance: Regex)
    private val other = mapOf(
        "en" to L(rx("(don['’]?t|do not) stop dancing|keep (on )?dancing|continue dancing"),
            rx("(don['’]?t|do not) dance|stop (the )?danc(e|ing)|no (more )?dancing|quit dancing|(don['’]?t|do not) want you to dance|you (can|should) stop dancing"),
            rx("(let['’]?s |let us )?focus( on (me|this|work))?|(let['’]?s |let us )?concentrate|let['’]?s (get (back )?to )?work|get (back )?to work|pay attention( to me)?|we['’]?re working|listen to me"),
            rx("dance|start dancing|you can dance|let['’]?s dance|i want you to dance|show me (a|your) dance")),
        "pt" to L(rx("n[ãa]o (pare|para|pares) de dan[çc]ar|continu[ae] (dan[çc]ando|a dan[çc]ar)"),
            rx("n[ãa]o dan[çc](e|es|a)|n[ãa]o danc(e|es)|(par[ea]|deix[ae]|chega) de dan[çc]ar?|n[ãa]o quero que (voc[êe] |tu )?dances?|sem dan[çc]ar"),
            rx("se concentr[ae]|concentr[ae]([- ]te|[- ]se)?|(se )?foca|(se )?foque|vamos (trabalhar|focar|nos concentrar)|prest[ae] aten[çc][ãa]o|estamos trabalhando|ao trabalho"),
            rx("dan[çc]a|dance|dances|pode(s)? dan[çc]ar|come[çc][ae] a dan[çc]ar|quero que (voc[êe] )?dances?|vamos dan[çc]ar")),
        "de" to L(rx("(hör|höre) nicht auf (zu tanzen|mit (dem )?tanzen)|nicht aufhören zu tanzen|tanz(e)? weiter"),
            rx("(hör|höre) (bitte )?auf (zu tanzen|mit (dem )?tanzen)|tanz(e)? (bitte |jetzt )?nicht( mehr)?|nicht (mehr )?tanzen|kein tanzen|will nicht dass du tanzt"),
            rx("konzentrier(e|en)?( dich| wir uns)?( auf mich)?|fokussier(e|en)?( dich| wir uns)?|lass uns arbeiten|an die arbeit|pass auf|wir arbeiten( gerade)?|hör mir zu"),
            rx("tanz|tanze|(du )?(darfst|kannst) (du )?tanzen|fang an zu tanzen|ich will dass du tanzt|lass uns tanzen")),
        "fr" to L(rx("(n['’ ]?)?arr[êe]te pas de danser|continue (de |à )danser"),
            rx("(ne )?danse (pas|plus)|arr[êe]te(s)? de danser|(veux|voudrais) pas que tu danses|pas de danse|cesse de danser"),
            rx("concentre[- ]toi( sur moi)?|concentrons[- ]nous|au travail|on travaille|travaillons|fais attention|écoute[- ]moi|on se concentre"),
            rx("danse|tu peux danser|mets[- ]toi (à|a) danser|je veux que tu danses|dansons|danse pour moi")),
        "it" to L(rx("non smettere di ballare|continua a ballare"),
            rx("non ballare( più)?|smett(i|ila|ere) di ballare|basta (ballare|ballo)|non voglio che (tu )?balli"),
            rx("concentrati( su di me)?|concentriamoci|(mettiamoci|andiamo) (a lavorare|al lavoro)|al lavoro|lavoriamo|stiamo lavorando|fai attenzione|stai attent[oa]|ascoltami"),
            rx("balla|puoi ballare|mettiti a ballare|voglio che (tu )?balli|balliamo")),
        "id" to L(rx("jangan berhenti (menari|joget|nari)|(terus|lanjut) (menari|joget|nari)"),
            rx("(jangan|berhenti|stop) (menari|joget|nari|berjoget)( lagi)?|(tidak|nggak|gak) (mau|ingin) kamu (menari|joget)"),
            rx("fokus|konsentrasi|(ayo|mari)( kita)? (kerja|bekerja|fokus|konsentrasi)|perhatikan (aku|saya)|kita (sedang|lagi) (kerja|bekerja)|dengarkan (aku|saya)"),
            rx("menarilah|menari|joget|berjoget|(ayo|mari) (menari|joget)|kamu boleh (menari|joget)")),
        "vi" to L(rx("đừng (ngừng|dừng) nhảy|(cứ |tiếp tục )nhảy( tiếp)?|nhảy tiếp( đi)?"),
            rx("đừng (có )?(nhảy|múa)( nữa)?|(ngừng|dừng|thôi) (nhảy|múa)( lại)?|không (được )?(nhảy|múa)( nữa)?|không muốn (bạn|em|cậu) (nhảy|múa)"),
            rx("(hãy )?tập trung( vào (tôi|mình|em|anh|việc))?|làm việc (thôi|đi|nào)|bắt đầu làm việc|chú ý|nghe (tôi|mình|em|anh) này"),
            rx("(hãy )?(nhảy|múa)( đi| nào)?|bạn (có thể|được) (nhảy|múa)|nhảy múa( đi)?")),
        "ru" to L(rx("не (переставай|прекращай) танцевать|(продолжай|дальше) танцевать|танцуй дальше"),
            rx("не танцуй(те)?|(перестань|прекрати|хватит|кончай) танцевать|хватит танцев|не хочу чтобы ты танцевал[аи]?"),
            rx("сосредоточ(ься|имся)( на мне)?|сконцентрируйся|давай (работать|поработаем|сосредоточимся)|за работу|мы работаем|обрати внимание|послушай меня"),
            rx("танцуй|потанцуй|станцуй|(ты )?можешь танцевать|давай (танцевать|потанцуем)|начни танцевать|хочу чтобы ты танцевал[аи]?")),
        "zh" to L(Regex("(别|別|不要)停(下|止)?(来|來)?(跳|舞)|(继续|繼續|接着)跳"),
            Regex("(别|別|不要|不许|不許|不用|停止)(再)?跳(舞|了)?|不(想|要)(让|讓|要)?你跳"),
            Regex("专心|專心|集中(注意力|精神|精力)|(开始|開始|继续|繼續|我们|我們|咱们)(工作|干活|做事)|认真(点|一点)|認真(點|一點)|注意听|注意聽"),
            Regex("跳(个|個|支|一支|一段)?舞|跳起(来|來)|跳吧|跟着跳")),
        "ja" to L(Regex("踊り続けて|踊るのを?(やめないで|止めないで)|もっと踊って"),
            Regex("踊らないで|踊るな|踊る?のを?(やめて|止めて|やめろ)|踊り(は|を)?(やめて|止めて|いらない)|踊ってほしくない|踊らなくていい|ダンス(は|を)?(やめて|止めて)"),
            Regex("集中(して|しよう|しましょう)|仕事(しよう|に戻ろう|をしよう|しましょう|中)|ちゃんと聞いて|話を聞いて|私を見て"),
            Regex("踊って|踊ろう|踊っていい|ダンスして|踊りましょう")),
        "ko" to L(Regex("계속 ?(춤|춰)|춤 ?(을 )?멈추지 ?마"),
            Regex("춤 ?(을 |은 )?(추지 ?마|그만|멈춰)|그만 ?(춰|춤)|춤추지 ?마|안 ?췄으면"),
            Regex("집중(해|하자|합시다|하세요)|일하자|일 ?(좀 )?합시다|일해야|일하는 ?중|내 ?말 ?(좀 )?들어"),
            Regex("춤 ?(을 )?(춰|추자|출래)|춤춰|댄스 ?해")),
        "th" to L(Regex("อย่าหยุดเต้น|เต้นต่อ"),
            Regex("อย่า(เพิ่ง)?เต้น|หยุดเต้น|เลิกเต้น|ไม่ต้องเต้น|ไม่อยากให้(คุณ|เธอ|หนู)?เต้น|พอแล้วไม่เต้น"),
            Regex("ตั้งใจ(หน่อย|ฟัง)|โฟกัส|มีสมาธิ|ทำงานกัน|มาทำงาน|เรากำลังทำงาน|สนใจ(ฉัน|ผม)(หน่อย)?|ฟัง(ฉัน|ผม)หน่อย"),
            Regex("เต้น(เลย|สิ|หน่อย|ได้|กัน|รำ)?")),
        "ar" to L(rx("لا تتوقفي? عن الرقص|(استمري?|واصلي?) (في الرقص|بالرقص|الرقص)"),
            rx("لا ترقصي?|توقفي? عن الرقص|كفى رقص(ا|اً)?|(أوقفي?|اوقفي?) الرقص|لا (أريدك|اريدك) (أن|ان) ترقصي?"),
            rx("ركزي?( معي)?|لنركز|فلنركز|لنعمل|هيا (نعمل|بنا نعمل|للعمل|إلى العمل)|انتبهي?( لي)?|نحن نعمل|اسمعني|اسمعيني"),
            rx("ارقصي?|يمكنك (الرقص|(أن|ان) ترقصي?)|هيا نرقص|لنرقص|أريدك (أن|ان) ترقصي?"))
    )

    // 🎤 (31-dic-2026, entrega 938) «canta», «cántame», «canta conmigo», «repite la canción»… · «no cantes», «deja de cantar»
    private val esSing = Regex(ES_LEAD + "(canta|cantame|cantemos|cantes|canta conmigo|ponte a cantar|(si )?puedes cantar|quiero que (tu )?(me )?cantes|vuelve a cantar|sigue cantando|" +
        "empieza a cantar|a cantar|rapea|rapeame|repite la cancion|repite lo que dice la cancion)( \\p{L}+){0,5}$")
    private val esNoSing = rx("no (me )?cantes|(deja|para|basta|termina|dejate)( ya)? de (cantar|repetir la cancion)|no quiero que (me )?cantes|ya no cantes")
    private val otherSing = mapOf(
        "en" to (rx("sing|sing (it|along|with me|for me|the song)|(can|could) you sing|repeat the song|rap") to rx("(don['’]?t|do not|stop) sing(ing)?|no singing")),
        "pt" to (rx("canta|cante|cantar|canta comigo|repete a can[çc][ãa]o") to rx("n[ãa]o cant(e|es|a)|(para|pare|deixa) de cantar")),
        "de" to (rx("sing|singe|sing mit( mir)?|kannst du singen|wiederhole das lied") to rx("sing(e)? nicht|nicht singen|hör auf zu singen")),
        "fr" to (rx("chante|chante[- ]moi|chante avec moi|tu peux chanter|répète la chanson") to rx("(ne )?chante (pas|plus)|arr[êe]te de chanter")),
        "it" to (rx("canta|cantami|canta con me|puoi cantare|ripeti la canzone") to rx("non cantare|smett(i|ila) di cantare")),
        "id" to (rx("nyanyi(kan|lah)?|bernyanyi(lah)?|ayo (ber)?nyanyi|tirukan lagunya") to rx("(jangan|berhenti) (ber)?nyanyi")),
        "vi" to (rx("hát( đi| cho tôi nghe| theo)?|hãy hát|nhắc lại lời bài hát") to rx("đừng hát( nữa)?|(ngừng|dừng|thôi) hát")),
        "ru" to (rx("(с|)пой|пой со мной|можешь спеть|повтори песню") to rx("не пой|(перестань|хватит|прекрати) петь")),
        "zh" to (Regex("唱(歌|一?首|一段|几句|幾句|吧)?|跟着唱|跟著唱") to Regex("(别|別|不要|停止)(再)?唱")),
        "ja" to (Regex("歌って|歌ってみて|一緒に歌(って|おう)") to Regex("歌わないで|歌うのを?(やめて|止めて)")),
        "ko" to (Regex("노래 ?(해|불러|좀)|따라 ?불러") to Regex("노래 ?(하지 ?마|그만|부르지 ?마)")),
        "th" to (Regex("ร้องเพลง|ร้องตาม|ร้องให้ฟัง") to Regex("อย่าร้อง|หยุดร้อง|เลิกร้อง")),
        "ar" to (rx("غن(ي)?( لي| معي)?|هل يمكنك الغناء|كرري? الأغنية") to rx("لا تغني?|توقفي? عن الغناء")))

    /** 1 = «canta» · -1 = «no cantes» · 0 = no es eso. */
    fun sing(said: String, lang: String, aiName: String = ""): Int {
        if (said.isBlank() || said.length > 120) return 0
        val raw = noName(said, aiName)
        val e = es(raw)
        if (esNoSing.containsMatchIn(e)) return -1
        if (esSing.containsMatchIn(e)) return 1
        val o = otherSing[lang.lowercase(Locale.ROOT).substringBefore('-').let { if (it == "in") "id" else it }] ?: return 0
        val t = low(raw)
        if (o.second.containsMatchIn(t)) return -1
        val m = o.first.find(t) ?: return 0
        return if (t.length - m.value.length <= (if (t.any { it.code > 0x2E80 }) 4 else 14)) 1 else 0
    }

    private fun strip(t: String) = t.replace(Regex("[¿?¡!.,;:\"«»…。，、！？؟،]"), " ").replace(Regex("\\s+"), " ").trim()
    private fun es(t: String) = strip(Normalizer.normalize(t.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), ""))
    private fun low(t: String) = strip(Normalizer.normalize(t.lowercase(Locale.ROOT), Normalizer.Form.NFC))
    private fun noName(t: String, ai: String) = if (ai.isBlank()) t else t.replace(Regex("(?iu)(?<!\\p{L})${Regex.escape(ai)}(?!\\p{L})"), " ")
    private fun lang(l: String) = other[l.lowercase(Locale.ROOT).substringBefore('-').let { if (it == "in") "id" else it }]

    fun order(said: String, lang: String, aiName: String = ""): Order {
        if (said.isBlank() || said.length > 200) return Order.NONE
        val raw = noName(said, aiName)
        val e = es(raw)
        if (esKeep.containsMatchIn(e)) return Order.DANCE
        if (esStop.containsMatchIn(e)) return Order.STOP
        if (esFocus.containsMatchIn(e)) return Order.FOCUS
        if (esDance.containsMatchIn(e)) return Order.DANCE
        val o = lang(lang) ?: return Order.NONE
        val t = low(raw)
        if (o.keep.containsMatchIn(t)) return Order.DANCE
        if (o.stop.containsMatchIn(t)) return Order.STOP
        if (o.focus.containsMatchIn(t)) return Order.FOCUS
        // («baila» tiene que ser casi toda la frase: «mi hermana baila salsa» no es una orden)
        val m = o.dance.find(t) ?: return Order.NONE
        return if (t.length - m.value.length <= (if (t.any { it.code > 0x2E80 }) 4 else 14)) Order.DANCE else Order.NONE
    }

    /** ¿Le pide además que se concentre? («no bailes, céntrate en mí») */
    fun focus(said: String, lang: String): Boolean = esFocus.containsMatchIn(es(said)) || lang(lang)?.focus?.containsMatchIn(low(said)) == true

    /** ¿Era solo eso? («ya, vamos a trabajar, así que concentrémonos» sí; «vamos a trabajar, búscame los pasajes a Miami» no: eso sigue a la IA) */
    fun only(said: String, lang: String, aiName: String = ""): Boolean {
        val raw = noName(said, aiName)
        val e = es(raw)
        if (esDance.containsMatchIn(e)) return true
        var hit = false
        var left = e
        for (r in listOf(esKeep, esStop, esFocus)) if (r.containsMatchIn(left)) { hit = true; left = r.replace(left, " ") }
        if (hit) return left.split(' ').count { it.isNotBlank() && it !in esFill } <= 1
        val o = lang(lang) ?: return false
        val t = low(raw); left = t
        for (r in listOf(o.keep, o.stop, o.focus, o.dance)) if (r.containsMatchIn(left)) { hit = true; left = r.replace(left, " ") }
        return hit && left.count { it.isLetter() } <= (if (t.any { it.code > 0x2E80 }) 6 else 16)
    }

    /** Parece la letra de una canción: la misma palabra repetida («baila, baila, baila»). */
    fun likeLyrics(said: String): Boolean = es(said).split(' ').filter { it.length > 2 }.let { it.size != it.toSet().size }
}

