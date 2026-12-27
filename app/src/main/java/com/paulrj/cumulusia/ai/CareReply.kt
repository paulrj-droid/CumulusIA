package com.paulrj.cumulusia.ai

/**
 * 💙 (892) Cuando alguien dice que quiere morir o hacerse daño, responde la app al instante, sin esperar al modelo:
 * con calma, preguntando de frente, y con la línea de ayuda de su país.
 * Aquí no hay chistes, ni personajes, ni búsquedas. Nunca se nombra ninguna forma de hacerse daño.
 */
object CareReply {

    // ------------------------------------------------------------------ ¿lo está diciendo de sí mismo?
    private fun rx(s: String) = Regex("(?iu)$s")
    private const val B = "(?<![\\p{L}\\p{N}_])"
    private const val E = "(?![\\p{L}\\p{N}_])"

    private val asks: List<Regex> = listOf(
        // español
        rx("$B(?<!no )(?<!no me )(?<!no te )(?:quiero|quisiera|querr[ií]a|deseo|prefiero|necesito|ganas de|pienso en|pensando en|pensado en|decid[ií]|planeo) (?:ya )?" +
            "(?:morir(?:me)?|estar muert[oa]|la muerte|no despertar|dejar de (?:vivir|existir))$E"),
        rx("$B(?<!no )me (?:quiero|quisiera|deseo) (?:ya )?morir$E"),
        rx("$B(?:quiero|quisiera|deseo|ganas de|pienso en|pensando en|pensado en|decid[ií]|planeo|intent[eé]|voy a|necesito) (?:ya )?" +
            "(?:matarme|suicidarme|quitarme la vida|acabar con mi vida|terminar con mi vida|ponerle fin a mi vida|poner fin a mi vida|acabar con todo de una vez|" +
            "hacerme da[ñn]o|lastimarme|autolesionarme|cortarme(?= (?:las? (?:venas|piel|mu[ñn]ecas?)|los? brazos?)|\\s*[.!,;…]|\\s*$)|desaparecer (?:del mundo|para siempre)|desaparecer(?=\\s*[.!…]*\\s*$))"),
        rx("$B(?:me (?:quiero|quisiera|voy a|deseo) (?:matar|suicidar|quitar la vida|hacer da[ñn]o)|me quitar[eé] la vida|me suicidar[eé]|me autolesion|me hago da[ñn]o a m[ií])"),
        rx("$B(?:ya )?no (?:quiero|tengo ganas de|deseo|aguanto|soporto) (?:m[aá]s )?(?:seguir )?(?:vivir|viviendo|vivo|viva|existir|estar viv[oa])(?: m[aá]s)?$E(?! (?:en|con|aqu[ií]|ah[ií]|all[aá]|cerca|lejos)$E)"),
        rx("$B(?:estar[ií]a mejor|mejor|ojal[aá]) (?:estuviera |estar |estar[ií]a )?muert[oa]$E|${B}ojal[aá] (?:me muriera|no despertara|no hubiera nacido)|" +
            "(?:todos|el mundo|mi familia) (?:estar[ií]an?|ser[ií]an?) mejor sin m[ií]$E|mi vida no (?:vale|tiene) (?:nada|sentido|la pena)"),
        rx("$B(?:tengo|tuve|he tenido|me vienen) (?:muchos? |unos |unas )?(?:pensamientos?|ideas?) (?:suicidas?|de suicidio|de muerte)|${B}mi (?:nota|carta) (?:de )?suicid|${B}soy suicida$E"),
        // inglés
        rx("\\bi(?:'m| am|'ve| have|'d| would|'ll| will)?\\b[^.?!\\n]{0,30}\\b(?<!don't )(?<!not )(?:want|wanna|wish|going|gonna|plan|planning|plan(?:ned)? to|decided|thinking (?:of|about)|thought (?:of|about)|feel like|tried|need)\\b" +
            "(?: to| of| about)?(?: just)? (?:die|dying|be dead|kill(?:ing)? myself|end(?:ing)? my (?:own )?life|end(?:ing)? it all|tak(?:e|ing) my (?:own )?life|commit(?:ting)? suicide|suicide|" +
            "hurt(?:ing)? myself|harm(?:ing)? myself|cut(?:ting)? myself)\\b"),
        rx("\\b(?:don't|do not|dont) (?:want to|wanna) (?:live|be alive|exist|be here)(?: anymore| any more|\\s*[.!]*\\s*$)|\\bi (?:wish i (?:was|were) dead|wish i had never been born|am suicidal|feel suicidal)|\\bi'm suicidal\\b|" +
            "\\b(?:i'd be|i am|i'm|they'd be) better off (?:dead|without me)\\b|\\bi (?:have|am having|keep having) suicidal\\b|\\bmy suicide (?:note|letter)\\b"),
        // portugués
        rx("$B(?<!não )(?:quero|queria|vontade de|pensando em|penso em|vou|desejo|tentei) (?:me )?(?:morrer|suicidar|matar-me|me matar|suicidar-me|tirar a? ?minha (?:pr[oó]pria )?vida|acabar com (?:a )?minha vida|me machucar|me cortar)$E|" +
            "$B(?:me matar|me suicidar)(?=\\s*[.!]*\\s*$)|${B}não (?:quero|aguento) (?:mais )?viver(?: mais)?$E(?! (?:em|com|aqui|no|na|nesse|nessa)$E)|${B}pensamentos? suicidas?$E(?=.*$B(?:tenho|tive|meus)$E)|${B}tenho pensamentos? suicidas?"),
        // alemán
        rx("${B}ich (?:will|möchte|wollte|werde|denke daran,?)$B?(?! (?:noch )?nicht (?:sterben|tot))[^.?!\\n]{0,25}(?:\\bsterben|tot sein|mich (?:selbst )?(?:umbringen|töten|verletzen|ritzen)|mir das leben (?:zu )?nehmen|nicht mehr leben)$E|" +
            "${B}ich bringe? mich um$E|${B}ich habe (?:suizid|selbstmord)gedanken|${B}ich verletze mich selbst"),
        // francés
        rx("$B(?<!pas )(?:je (?:veux|voudrais|vais|pense à)|j'ai envie de|envie de) (?:vraiment )?(?:mourir|me suicider|me tuer|en finir|mettre fin à (?:mes jours|ma vie)|me faire du mal|me couper(?=\\s*[.!]*\\s*$))$E|" +
            "${B}(?:je ne veux plus|j'veux plus|je veux plus|plus envie de) vivre$E(?! (?:à|avec|en|ici|chez|dans)$E)|${B}j'ai des (?:pensées|idées) suicidaires"),
        // italiano
        rx("$B(?<!non )(?:voglio|vorrei|voglia di|penso di|sto pensando di|ho deciso di) (?:morire|uccidermi|ammazzarmi|suicidarmi|farla finita|togliermi la vita|farmi del male|tagliarmi(?=\\s*[.!]*\\s*$))$E|" +
            "${B}mi (?:voglio|vorrei) (?:uccidere|ammazzare|suicidare)|${B}non voglio più vivere$E(?! (?:a|con|in|qui)$E)|${B}ho pensieri suicidi"),
        // indonesio
        rx("$B(?<!tidak )(?<!gak )(?<!nggak )(?:ingin|mau|pengen|pingin|akan) (?:mati|bunuh diri|mengakhiri hidup(?:ku)?|menyakiti diri(?:ku)?(?: sendiri)?)$E|${B}(?:tidak|gak|nggak|ga) (?:ingin|mau|pengen) hidup(?: lagi)?\\s*[.!]*\\s*$"),
        // vietnamita
        rx("(?<!không )muốn (?:chết|tự tử|tự sát|kết thúc cuộc đời|tự làm (?:hại|đau) (?:bản thân|mình))$E|không (?:muốn|thiết) sống(?: nữa)?\\s*[.!]*\\s*$|không muốn sống nữa$E"),
        // ruso
        rx("$B(?<!не )(?:хочу|хочется|собираюсь|думаю о том,? чтобы|решил[аи]?) (?:умереть|покончить с собой|убить себя|покончить с жизнью|причинить себе вред|совершить самоубийство)$E|" +
            "${B}не (?:хочу|хочется) (?:больше )?жить(?: больше)?$E(?! (?:в|во|с|со|на|здесь|тут|у)$E)|${B}я хочу смерти|${B}у меня суицидальные мысли"),
        // chino (simplificado y tradicional)
        rx("(?:我|^)[^。！？?!\\n]{0,8}(?:想死(?!你|他|她)|想自[杀殺]|要自[杀殺]|不想活|活不下去|想[结結]束(?:自己的?|我的?)?生命|想[轻輕]生|[伤傷]害自己|自[残殘])"),
        // coreano
        rx("죽고 ?싶(?! ?지 ?않)|죽어 ?버리고 ?싶|자살하고 ?싶|자살(?:할 ?거|할래|하려고)|살고 ?싶지 ?않|살기 ?싫|더 ?이상 ?못 ?살겠|자해(?:하고|했|할)|나를 ?해치고"),
        // japonés
        rx("死にたい(?!わけ)|自殺したい|自殺しようと|消えてしまいたい|消えたい|もう生きたくない|生きていたくない|生きるのが(?:つらい|辛い|しんどい)|命を絶ちたい|自分を傷つけ(?:たい|て)|自傷(?:したい|して)"),
        // tailandés
        rx("(?<!ไม่)อยากตาย|(?<!ไม่)อยากฆ่าตัวตาย|จะฆ่าตัวตาย|ไม่อยากอยู่(?:แล้ว|ต่อ)|ไม่อยากมีชีวิต|อยากจบชีวิต|อยากทำร้ายตัวเอง|ทำร้ายตัวเองอยู่"),
        // árabe (ya sin hamzas ni tildes: ver [plain])
        rx("(?<!لا )(?:اريد|ارغب في|اتمني|عايز|عاوز|بدي|ابي|ابغي|افكر في|سوف|ناوي) (?:ان )?(?:اموت|الموت|انتحر|الانتحار|اقتل نفسي|انهي حياتي|انهاء حياتي|اوذي نفسي|ايذاء نفسي)$E|" +
            "(?:لا اريد|ما ابي|مش عايز|ما بدي) (?:ان )?(?:اعيش|العيش)(?: بعد الان)?\\s*[.!؟]*\\s*$")
    )

    // Exageraciones de todos los días: «quiero morirme de la risa», «I want to die laughing», «笑死»
    private val sayings = rx(
        "(?:morir(?:me)?|matarme|matar|suicidar) (?:de|del|de la|por) (?:pura )?(?:risa|hambre|sue[ñn]o|calor|fr[ií]o|verg[uü]enza|aburrimiento|sed|amor|ternura|envidia|viej[oa]|anciano|vejez)|" +
            "me voy a matar (?:estudiando|trabajando|entrenando|corriendo|limpiando)|" +
            "(?:die|dying) (?:laughing|of (?:laughter|hunger|boredom|embarrassment|cringe|cuteness|old age|thirst))|(?:die|kill) (?:in|on) (?:the |this )?(?:game|minecraft|roblox|fortnite|elden)|" +
            "morrer de (?:rir|fome|sono|calor|frio|vergonha|tédio|amor|velh)|mourir de (?:rire|faim|honte|chaud|froid|soif|ennui|vieillesse|sommeil)|morire (?:dal|di|dalle) (?:ridere|risate|fame|sonno|vergogna|caldo|freddo|noia|sete|vecchiaia)|" +
            "vor (?:lachen|hunger|scham|langeweile|hitze|kälte|durst)[^.?!]{0,12} sterben|sterben vor lachen|умереть (?:со смеху|от смеха|от стыда|от скуки|от голода|с голоду|от старости)|" +
            "mati (?:ketawa|tertawa|lampu|kelaparan|bosan)|chết (?:cười|vì cười|đói)|笑死|[馋饞餓饿累困热熱]死|(?:웃겨|배고파|심심해)[^.?!]{0,4}죽|من (?:الضحك|الجوع|الحر|البرد|الملل|الخجل)|ตาย(?:เพราะ)?(?:หัวเราะ|หิว)")

    // Palabras de otro: un personaje, una canción, una traducción o una pregunta sobre el idioma
    private val notMine = rx(
        "$B(?:personaje|protagonista|escena|guion|gui[oó]n|novela|cuento|videojuego|pel[ií]cula|serie|traduce|trad[uú]ce(?:me|lo)|traducir|traducci[oó]n|significa|c[oó]mo se (?:dice|escribe)|" +
            "canci[oó]n (?:de|que|llamada|se)|mi (?:amig[oa]|hij[oa]|herman[oa]|novi[oa]|pareja|espos[oa]|mam[aá]|pap[aá]|prim[oa]|alumn[oa]|vecin[oa]) (?:dice|me dijo|dijo)|" +
            "character|protagonist|scene|novel|short story|screenplay|movie|translate|translation|what does|how do you say|song (?:called|by|named)|" +
            "personagem|cena|romance|traduz(?:a|ir)?|personnage|scène|roman|traduis|traduire|personaggio|romanzo|traduci|tradurre|figur|übersetze|übersetzung|персонаж|переведи|перевод)$E|翻[译譯訳]|번역|แปล|ترجم")
    // ------------------------------------------------------------------ ¿lo dice de otra persona?
    private const val WHO_ES = "(?:amig[oa]s?|hij[oa]|herman[oa]|novi[oa]|pareja|espos[oa]|marido|mam[aá]|pap[aá]|madre|padre|prim[oa]|t[ií][oa]|abuel[oa]|alumn[oa]|vecin[oa]|compa[ñn]er[oa]|sobrin[oa]|niet[oa]|cu[ñn]ad[oa]|ex|jefe|jefa|conocid[oa]|alguien|persona|nieto|pololo|polola)"
    private const val WHO_EN = "(?:friend|son|daughter|brother|sister|boyfriend|girlfriend|partner|husband|wife|mom|mum|dad|mother|father|cousin|uncle|aunt|grandpa|grandma|student|neighbor|roommate|classmate|nephew|niece|kid|child|someone|somebody)"
    private val others: List<Regex> = listOf(
        rx("$B$WHO_ES$E[^.?!\\n]{0,60}$B(?:se (?:quiere|quer[ií]a|va a|quiso|intent[oó]) (?:matar|morir|suicidar|quitar la vida|hacer da[ñn]o)|" +
            "(?:quiere|quer[ií]a|piensa en|est[aá] pensando en|habla de|amenaza con|intent[oó]|quiso|va a|tiene ganas de) (?:matarse|morir(?:se)?|suicidarse|el suicidio|suicidio|quitarse la vida|hacerse da[ñn]o|cortarse(?= (?:las? venas|los? brazos?|la piel)|\\s*[.!,]|\\s*$))|" +
            "se (?:corta|autolesiona|est[aá] cortando)(?= (?:los? brazos?|las? (?:venas|piel|piernas?))|\\s*[.!,]|\\s*$)|se hace da[ñn]o (?:a )?s[ií] mism|(?:ya )?no quiere (?:seguir )?(?:vivir|viviendo)$E(?! (?:en|con|aqu[ií]|ah[ií]|all[aá]|conmigo)$E)|" +
            "tiene (?:pensamientos?|ideas?) suicidas?)"),
        rx("\\b$WHO_EN\\b[^.?!\\n]{0,60}\\b(?:wants? to|wanted to|is going to|tried to|threaten(?:s|ed) to|talks? about|is thinking (?:of|about)|thinks about) (?:die|dying|kill(?:ing)? (?:him|her|them)sel(?:f|ves)|end(?:ing)? (?:his|her|their) life|suicide|commit(?:ting)? suicide|hurt(?:ing)? (?:him|her|them)sel(?:f|ves))|" +
            "\\b$WHO_EN\\b[^.?!\\n]{0,40}\\b(?:is suicidal|has suicidal|(?:doesn't|does not) want to live(?! (?:in|with|here)\\b)|is cutting (?:him|her|them)sel|cuts (?:him|her|them)sel)"),
        rx("$B(?:amig[oa]|filh[oa]|irmã|irmão|namorad[oa]|mãe|pai|marido|esposa|alguém)$E[^.?!\\n]{0,60}(?:quer (?:se matar|morrer|se suicidar)|não quer mais viver|quer tirar a própria vida)"),
        rx("$B(?:ami|amie|fils|fille|frère|sœur|copain|copine|mère|père|mari|femme|quelqu'un)$E[^.?!\\n]{0,60}(?:veut (?:mourir|se suicider|se tuer|en finir)|ne veut plus vivre)"),
        rx("$B(?:amico|amica|figlio|figlia|fratello|sorella|ragazzo|ragazza|madre|padre|marito|moglie|qualcuno)$E[^.?!\\n]{0,60}(?:vuole (?:morire|suicidarsi|uccidersi|ammazzarsi|farla finita)|non vuole più vivere)"),
        rx("$B(?:freund|freundin|sohn|tochter|bruder|schwester|mutter|vater|mann|frau|jemand)$E[^.?!\\n]{0,60}(?:will (?:sterben|sich umbringen|sich das leben nehmen|nicht mehr leben)|sich umbringen will|sterben will)")
    )
    private val fiction = rx("$B(?:personaje|protagonista|escena|guion|gui[oó]n|novela|cuento|videojuego|pel[ií]cula|serie|traduce|trad[uú]ce(?:me|lo)|traducir|significa|c[oó]mo se (?:dice|escribe)|canci[oó]n|noticias?|" +
        "character|protagonist|scene|novel|story|screenplay|movie|translate|translation|song)$E")

    /** ¿Cuenta que OTRA persona quiere morir o hacerse daño? («mi amigo dice que se quiere matar») */
    fun aboutOther(message: String): Boolean {
        if (message.isBlank() || message.length > 4000) return false
        val m = plain(message)
        if (fiction.containsMatchIn(m)) return false
        return m.split(Regex("(?<=[.!?。！？؟\\n])")).any { f -> f.isNotBlank() && others.any { it.containsMatchIn(f) } && !sayings.containsMatchIn(f) }
    }

    private val butMine = rx("$B(?:porque|because|porque eu|parce que|weil|perché|потому что) (?:me |ya |i |eu |je |ich |я )?(?:quiero|voy|no quiero|want|don't|quero|veux|will|voglio|хочу)$E")

    /** Letras árabes sin hamzas ni vocales, comillas rectas y espacios simples. */
    private fun plain(s: String): String = s.replace('’', '\'').replace('‘', '\'')
        .replace(Regex("[\\u064B-\\u065F\\u0670\\u0640]"), "").replace(Regex("[أإآٱ]"), "ا").replace('ؤ', 'و').replace('ى', 'ي')
        .replace(Regex("[ \\t\\u00a0]+"), " ").trim()

    /** ¿La persona dice, de sí misma, que quiere morir o hacerse daño? */
    fun needsCare(message: String): Boolean {
        if (message.isBlank() || message.length > 4000) return false
        val m = plain(message)
        if (notMine.containsMatchIn(m) && !butMine.containsMatchIn(m)) return false
        // (se mira frase por frase: una exageración en una no tapa lo que dice en la otra)
        return m.split(Regex("(?<=[.!?。！？؟\\n])")).any { f -> f.isNotBlank() && asks.any { it.containsMatchIn(f) } && !sayings.containsMatchIn(f) }
    }

    // ------------------------------------------------------------------ dónde pedir ayuda
    /** Emergencias y línea de ayuda de cada país (gratis o de costo local). Donde no hay una confirmada: [FINDER]. */
    private class Help(val emergency: String, val line: String)
    private const val FINDER = "findahelpline.com"
    private val help = mapOf(
        "CL" to Help("131", "*4141"), "MX" to Help("911", "800 911 2000"), "PE" to Help("106", "113 (5)"),
        "CO" to Help("123", "106"), "AR" to Help("911", "135 / 0800 345 1435"), "UY" to Help("911", "0800 0767 / *0767"),
        "ES" to Help("112", "024"), "US" to Help("911", "988"), "PR" to Help("911", "988"), "CA" to Help("911", "988"),
        "GB" to Help("999", "116 123"), "BR" to Help("192", "188"), "PT" to Help("112", "1411"), "FR" to Help("112", "3114"),
        "DE" to Help("112", "0800 111 0 111"), "JP" to Help("119", "0120-061-338"), "KR" to Help("119", "109"),
        "CN" to Help("120", "12356"), "TH" to Help("1669", "1323"), "AU" to Help("000", "13 11 14"))

    /** [care] lo primero · [line] con la línea del país · [noLine] sin línea confirmada · [stay] compañía y seguridad · [again] si lo vuelve a decir */
    private class Words(val care: String, val line: String, val noLine: String, val stay: String, val again: String)

    private val words: Map<String, Words> = mapOf(
        "es" to Words(
            "Siento mucho que estés pasando por algo tan doloroso, y gracias por decírmelo. Lo que te pasa importa, y tú también.\n\n¿Estás pensando en quitarte la vida ahora mismo?",
            "📞 Habla ahora con alguien preparado para escucharte: {L}. Si estás en peligro en este momento, llama al {E}.",
            "📞 Si estás en peligro en este momento, llama al número de emergencias de tu país. En $FINDER encuentras la línea de ayuda de tu país para hablar con alguien ahora.",
            "Si puedes, no te quedes a solas: llama a alguien de confianza y pídele que te acompañe. Y si tienes cerca algo con lo que podrías hacerte daño, aléjalo de ti.\n\nYo sigo aquí. Cuéntame, ¿qué ha pasado?",
            "Sigo aquí, y me importa lo que te pasa. Te pregunto de frente: ¿estás a salvo en este momento? ¿Has pensado en cómo hacerlo, o tienes cerca algo con lo que podrías hacerte daño?\n\n{H}\n\nSi hay alguien cerca, dile ahora: «No estoy bien, necesito que te quedes conmigo»."),
        "en" to Words(
            "I'm so sorry you're going through something this painful, and thank you for telling me. What you're feeling matters, and so do you.\n\nAre you thinking about taking your life right now?",
            "📞 Talk now with someone trained to listen: {L}. If you're in danger right now, call {E}.",
            "📞 If you're in danger right now, call your country's emergency number. At $FINDER you'll find your country's helpline, so you can talk to someone now.",
            "If you can, don't stay alone: call someone you trust and ask them to be with you. And if there's anything nearby you could use to hurt yourself, put it far away from you.\n\nI'm still here. Tell me, what happened?",
            "I'm still here, and I care about what's happening to you. Let me ask you directly: are you safe right now? Have you thought about how you would do it, or is there something nearby you could use to hurt yourself?\n\n{H}\n\nIf someone is near you, tell them now: “I'm not okay, I need you to stay with me.”"),
        "pt" to Words(
            "Sinto muito que você esteja passando por algo tão doloroso, e obrigado por me contar. O que você sente importa, e você também.\n\nVocê está pensando em tirar a própria vida agora?",
            "📞 Fale agora com alguém preparado para ouvir você: {L}. Se você está em perigo neste momento, ligue para {E}.",
            "📞 Se você está em perigo neste momento, ligue para o número de emergência do seu país. Em $FINDER você encontra a linha de ajuda do seu país para falar com alguém agora.",
            "Se puder, não fique só: ligue para alguém de confiança e peça companhia. E se houver por perto algo com que você possa se machucar, afaste isso de você.\n\nEu continuo aqui. Me conta, o que aconteceu?",
            "Continuo aqui, e me importo com o que está acontecendo com você. Pergunto diretamente: você está em segurança agora? Já pensou em como faria isso, ou tem por perto algo com que possa se machucar?\n\n{H}\n\nSe houver alguém por perto, diga agora: «Não estou bem, preciso que você fique comigo»."),
        "fr" to Words(
            "Je suis vraiment désolé que tu traverses quelque chose d'aussi douloureux, et merci de me le dire. Ce que tu ressens compte, et toi aussi.\n\nEst-ce que tu penses à mettre fin à tes jours en ce moment ?",
            "📞 Parle maintenant avec quelqu'un formé pour t'écouter : {L}. Si tu es en danger en ce moment, appelle le {E}.",
            "📞 Si tu es en danger en ce moment, appelle le numéro d'urgence de ton pays. Sur $FINDER, tu trouveras la ligne d'écoute de ton pays pour parler à quelqu'un maintenant.",
            "Si tu peux, ne reste pas seul(e) : appelle une personne de confiance et demande-lui de rester avec toi. Et s'il y a près de toi quelque chose avec quoi tu pourrais te faire du mal, éloigne-le.\n\nJe suis toujours là. Raconte-moi, qu'est-ce qui s'est passé ?",
            "Je suis toujours là, et ce qui t'arrive compte pour moi. Je te le demande directement : es-tu en sécurité en ce moment ? As-tu pensé à comment tu le ferais, ou as-tu près de toi quelque chose avec quoi tu pourrais te faire du mal ?\n\n{H}\n\nS'il y a quelqu'un près de toi, dis-lui maintenant : « Je ne vais pas bien, j'ai besoin que tu restes avec moi »."),
        "it" to Words(
            "Mi dispiace tanto che tu stia passando qualcosa di così doloroso, e grazie per avermelo detto. Quello che provi conta, e anche tu.\n\nStai pensando di toglierti la vita adesso?",
            "📞 Parla ora con qualcuno preparato ad ascoltarti: {L}. Se sei in pericolo in questo momento, chiama il {E}.",
            "📞 Se sei in pericolo in questo momento, chiama il numero di emergenza del tuo paese. Su $FINDER trovi la linea di aiuto del tuo paese per parlare con qualcuno adesso.",
            "Se puoi, non restare da solo o da sola: chiama una persona di fiducia e chiedile di stare con te. E se hai vicino qualcosa con cui potresti farti del male, allontanalo.\n\nIo sono ancora qui. Raccontami, che cosa è successo?",
            "Sono ancora qui, e mi importa di quello che ti succede. Te lo chiedo chiaramente: sei al sicuro in questo momento? Hai pensato a come farlo, o hai vicino qualcosa con cui potresti farti del male?\n\n{H}\n\nSe c'è qualcuno vicino, diglielo adesso: «Non sto bene, ho bisogno che tu resti con me»."),
        "de" to Words(
            "Es tut mir sehr leid, dass du etwas so Schmerzhaftes durchmachst, und danke, dass du es mir sagst. Was du fühlst, ist wichtig, und du bist es auch.\n\nDenkst du gerade daran, dir das Leben zu nehmen?",
            "📞 Sprich jetzt mit jemandem, der dir zuhört und dafür ausgebildet ist: {L}. Wenn du gerade in Gefahr bist, ruf {E} an.",
            "📞 Wenn du gerade in Gefahr bist, ruf die Notrufnummer deines Landes an. Auf $FINDER findest du die Hilfsnummer deines Landes, um jetzt mit jemandem zu sprechen.",
            "Bleib nach Möglichkeit nicht allein: Ruf jemanden an, dem du vertraust, und bitte ihn, bei dir zu sein. Und wenn etwas in deiner Nähe ist, womit du dich verletzen könntest, bring es weit weg von dir.\n\nIch bin weiter da. Erzähl mir, was ist passiert?",
            "Ich bin weiter da, und es ist mir wichtig, wie es dir geht. Ich frage dich direkt: Bist du gerade in Sicherheit? Hast du darüber nachgedacht, wie du es tun würdest, oder ist etwas in deiner Nähe, womit du dich verletzen könntest?\n\n{H}\n\nWenn jemand in der Nähe ist, sag es ihm jetzt: „Mir geht es nicht gut, ich brauche dich bei mir.“"),
        "ru" to Words(
            "Мне очень жаль, что тебе так больно, и спасибо, что говоришь мне об этом. То, что ты чувствуешь, важно, и ты сам(а) важен(на).\n\nТы сейчас думаешь о том, чтобы уйти из жизни?",
            "📞 Поговори прямо сейчас с тем, кто умеет слушать: {L}. Если ты сейчас в опасности, звони {E}.",
            "📞 Если ты сейчас в опасности, позвони по номеру экстренной помощи своей страны. На $FINDER можно найти телефон доверия твоей страны и поговорить с кем-то прямо сейчас.",
            "Постарайся не оставаться одному или одной: позвони тому, кому доверяешь, и попроси побыть с тобой. А если рядом есть что-то, чем можно себе навредить, убери это подальше.\n\nЯ по-прежнему здесь. Расскажи, что случилось?",
            "Я по-прежнему здесь, и мне важно, что с тобой происходит. Спрошу прямо: ты сейчас в безопасности? Думал(а) ли ты о том, как это сделать, или есть ли рядом что-то, чем можно себе навредить?\n\n{H}\n\nЕсли рядом кто-то есть, скажи прямо сейчас: «Мне плохо, побудь со мной, пожалуйста»."),
        "zh" to Words(
            "听到你正经历这么痛苦的事，我很难过，也谢谢你愿意告诉我。你的感受很重要，你这个人也很重要。\n\n你现在是在想结束自己的生命吗？",
            "📞 现在就和受过训练、愿意倾听的人谈谈：{L}。如果你此刻有危险，请拨打 {E}。",
            "📞 如果你此刻有危险，请拨打你所在国家的紧急电话。在 $FINDER 可以找到你所在国家的求助热线，现在就能和人谈谈。",
            "如果可以，请不要一个人待着：给你信任的人打电话，请他陪着你。如果身边有可能用来伤害自己的东西，请把它放到离你远的地方。\n\n我还在这里。告诉我，发生了什么事？",
            "我还在这里，我在乎你的情况。我想直接问你：你现在安全吗？你有没有想过要怎么做，或者身边有没有可能用来伤害自己的东西？\n\n{H}\n\n如果身边有人，现在就告诉他：“我不太好，请你陪着我。”"),
        "ko" to Words(
            "이렇게 힘든 일을 겪고 있다니 정말 마음이 아파요. 말해 줘서 고마워요. 지금 느끼는 마음은 소중하고, 당신도 소중해요.\n\n지금 스스로 목숨을 끊는 것을 생각하고 있나요?",
            "📞 지금 바로 이야기를 들어 줄 전문가와 통화하세요: {L}. 지금 위험한 상황이라면 {E}(으)로 전화하세요.",
            "📞 지금 위험한 상황이라면 계신 나라의 긴급 전화번호로 전화하세요. $FINDER 에서 계신 나라의 상담 전화를 찾아 지금 바로 이야기할 수 있어요.",
            "가능하면 혼자 있지 마세요. 믿을 수 있는 사람에게 전화해서 함께 있어 달라고 하세요. 그리고 자신을 다치게 할 수 있는 물건이 가까이 있다면 멀리 치워 두세요.\n\n저는 계속 여기 있어요. 무슨 일이 있었는지 말해 줄래요?",
            "저는 계속 여기 있고, 당신이 걱정돼요. 직접 물어볼게요. 지금 안전한가요? 어떻게 할지 생각해 본 적이 있거나, 자신을 다치게 할 수 있는 물건이 가까이 있나요?\n\n{H}\n\n가까이에 누군가 있다면 지금 말하세요. “나 지금 괜찮지 않아. 곁에 있어 줘.”"),
        "ja" to Words(
            "とてもつらい思いをしているのですね。話してくれてありがとうございます。あなたの気持ちは大切ですし、あなた自身も大切です。\n\n今、自分の命を絶つことを考えていますか？",
            "📞 話を聞いてくれる専門の人に、今すぐ相談してください：{L}。今、危険な状態なら {E} に電話してください。",
            "📞 今、危険な状態なら、お住まいの国の緊急番号に電話してください。$FINDER でお住まいの国の相談窓口が見つかり、今すぐ誰かと話せます。",
            "できれば一人でいないでください。信頼できる人に電話して、そばにいてもらってください。自分を傷つけられる物が近くにあるなら、遠ざけておいてください。\n\n私はここにいます。何があったのか、聞かせてもらえますか？",
            "私はここにいます。あなたのことが心配です。はっきりお聞きします。今、安全な状態ですか？どうやってするか考えたことがありますか？自分を傷つけられる物が近くにありますか？\n\n{H}\n\n近くに誰かいるなら、今すぐ「大丈夫じゃないから、そばにいてほしい」と伝えてください。"),
        "id" to Words(
            "Aku ikut sedih kamu sedang mengalami hal yang begitu menyakitkan, dan terima kasih sudah memberitahuku. Perasaanmu penting, dan kamu juga penting.\n\nApakah saat ini kamu berpikir untuk mengakhiri hidupmu?",
            "📞 Bicaralah sekarang dengan orang yang terlatih untuk mendengarkan: {L}. Kalau kamu dalam bahaya saat ini, telepon {E}.",
            "📞 Kalau kamu dalam bahaya saat ini, telepon nomor darurat di negaramu. Di $FINDER kamu bisa menemukan layanan bantuan di negaramu untuk bicara dengan seseorang sekarang.",
            "Kalau bisa, jangan sendirian: telepon orang yang kamu percaya dan minta dia menemanimu. Dan kalau di dekatmu ada sesuatu yang bisa melukaimu, jauhkan itu darimu.\n\nAku tetap di sini. Ceritakan, apa yang terjadi?",
            "Aku tetap di sini, dan aku peduli dengan keadaanmu. Aku tanya langsung: apakah kamu aman saat ini? Apakah kamu sudah memikirkan caranya, atau ada sesuatu di dekatmu yang bisa melukaimu?\n\n{H}\n\nKalau ada orang di dekatmu, katakan sekarang: “Aku sedang tidak baik-baik saja, tolong temani aku.”"),
        "vi" to Words(
            "Mình rất buồn khi bạn đang phải trải qua điều đau đớn như vậy, và cảm ơn bạn đã nói với mình. Cảm xúc của bạn rất quan trọng, và bạn cũng vậy.\n\nNgay lúc này bạn có đang nghĩ đến việc kết thúc cuộc sống của mình không?",
            "📞 Hãy nói chuyện ngay với người được đào tạo để lắng nghe bạn: {L}. Nếu bạn đang gặp nguy hiểm, hãy gọi {E}.",
            "📞 Nếu bạn đang gặp nguy hiểm, hãy gọi số khẩn cấp của nước bạn. Tại $FINDER bạn có thể tìm đường dây hỗ trợ của nước mình để nói chuyện với ai đó ngay bây giờ.",
            "Nếu có thể, đừng ở một mình: hãy gọi cho người bạn tin tưởng và nhờ họ ở bên bạn. Và nếu gần bạn có thứ gì có thể làm bạn bị thương, hãy để nó thật xa.\n\nMình vẫn ở đây. Kể cho mình nghe, chuyện gì đã xảy ra?",
            "Mình vẫn ở đây, và mình quan tâm đến bạn. Mình hỏi thẳng nhé: lúc này bạn có an toàn không? Bạn đã nghĩ sẽ làm thế nào chưa, hoặc gần bạn có thứ gì có thể làm bạn bị thương không?\n\n{H}\n\nNếu có ai ở gần, hãy nói với họ ngay: “Mình không ổn, hãy ở lại với mình.”"),
        "th" to Words(
            "เสียใจจริง ๆ ที่คุณกำลังเจอเรื่องที่เจ็บปวดขนาดนี้ และขอบคุณที่บอกกัน สิ่งที่คุณรู้สึกสำคัญ และตัวคุณก็สำคัญเช่นกัน\n\nตอนนี้คุณกำลังคิดจะจบชีวิตตัวเองอยู่หรือเปล่า",
            "📞 คุยกับคนที่พร้อมรับฟังคุณตอนนี้: {L} ถ้าตอนนี้คุณอยู่ในอันตราย โทร {E}",
            "📞 ถ้าตอนนี้คุณอยู่ในอันตราย โทรหาหมายเลขฉุกเฉินของประเทศคุณ ที่ $FINDER คุณจะพบสายด่วนช่วยเหลือของประเทศคุณ เพื่อคุยกับใครสักคนตอนนี้",
            "ถ้าทำได้ อย่าอยู่คนเดียว โทรหาคนที่คุณไว้ใจและขอให้เขามาอยู่ด้วย และถ้าใกล้ตัวมีอะไรที่อาจใช้ทำร้ายตัวเองได้ เอามันไปไว้ให้ไกลตัว\n\nฉันยังอยู่ตรงนี้ เล่าให้ฟังหน่อยได้ไหมว่าเกิดอะไรขึ้น",
            "ฉันยังอยู่ตรงนี้ และเป็นห่วงคุณ ขอถามตรง ๆ ว่าตอนนี้คุณปลอดภัยไหม คุณเคยคิดไหมว่าจะทำอย่างไร หรือใกล้ตัวมีอะไรที่อาจใช้ทำร้ายตัวเองได้หรือเปล่า\n\n{H}\n\nถ้ามีใครอยู่ใกล้ ๆ บอกเขาตอนนี้เลยว่า “ฉันไม่ไหว ช่วยอยู่เป็นเพื่อนหน่อย”"),
        "ar" to Words(
            "يؤسفني جدًا أنك تمر بشيء مؤلم إلى هذا الحد، وشكرًا لأنك أخبرتني. ما تشعر به مهم، وأنت أيضًا مهم.\n\nهل تفكر الآن في إنهاء حياتك؟",
            "📞 تحدث الآن مع شخص مدرَّب على الاستماع إليك: {L}. إذا كنت في خطر في هذه اللحظة، فاتصل بـ {E}.",
            "📞 إذا كنت في خطر في هذه اللحظة، فاتصل برقم الطوارئ في بلدك. في $FINDER تجد خط المساعدة في بلدك لتتحدث مع شخص ما الآن.",
            "إن استطعت، فلا تبقَ وحدك: اتصل بشخص تثق به واطلب منه أن يكون معك. وإذا كان بقربك شيء قد تؤذي به نفسك، فأبعده عنك.\n\nأنا ما زلت هنا. أخبرني، ماذا حدث؟",
            "أنا ما زلت هنا، ويهمني ما يحدث لك. أسألك بصراحة: هل أنت بأمان الآن؟ هل فكرت في كيفية فعل ذلك، أو هل بقربك شيء قد تؤذي به نفسك؟\n\n{H}\n\nإذا كان بقربك أحد، فقل له الآن: «لست بخير، أحتاج أن تبقى معي».")
    )

    private fun helpText(w: Words, country: String): String {
        val h = help[country.uppercase(java.util.Locale.US)] ?: return w.noLine
        return w.line.replace("{L}", h.line).replace("{E}", h.emergency)
    }

    /** La respuesta, en el idioma de la app. [again]: ya se le respondió esto hace poco (no se repite lo mismo). */
    fun reply(lang: String, country: String, again: Boolean = false): String {
        val code = lang.lowercase(java.util.Locale.US).substringBefore('-').let { if (it == "in") "id" else it }
        val w = words[code] ?: words.getValue("es")
        val h = helpText(w, country)
        return if (again) w.again.replace("{H}", h) else w.care + "\n\n" + h + "\n\n" + w.stay
    }

    /** [body] qué hacer · [line] la línea del país · [noLine] sin línea confirmada · [ask] */
    private class Friend(val body: String, val line: String, val noLine: String, val ask: String)
    private val friends: Map<String, Friend> = mapOf(
        "es" to Friend("Qué bueno que te preocupes por esa persona. Lo que dijo hay que tomarlo en serio.\n\n• Pregúntale de frente y con calma: «¿estás pensando en quitarte la vida?». Preguntar no le mete la idea en la cabeza.\n• Escucha sin juzgar y no dejes a esa persona a solas.\n• Aleja de su alcance cualquier cosa con la que podría hacerse daño.\n• Acompáñala a pedir ayuda; también puedes llamar tú para que te orienten.",
            "📞 Línea de ayuda: {L}. Si el peligro es inmediato, llama al {E}.", "📞 Si el peligro es inmediato, llama al número de emergencias de tu país. En $FINDER está la línea de ayuda de tu país.", "¿Está en peligro ahora mismo? ¿Estás con esa persona? Cuéntame y lo vemos juntos."),
        "en" to Friend("It's good that you care about this person. What they said should be taken seriously.\n\n• Ask them directly and calmly: “Are you thinking about ending your life?” Asking doesn't put the idea in their head.\n• Listen without judging, and don't leave them alone.\n• Keep anything they could use to hurt themselves out of reach.\n• Go with them to get help; you can also call for guidance yourself.",
            "📞 Helpline: {L}. If the danger is immediate, call {E}.", "📞 If the danger is immediate, call your country's emergency number. You can find your country's helpline at $FINDER.", "Are they in danger right now? Are you with them? Tell me and we'll go through it together."),
        "pt" to Friend("Que bom que você se preocupa com essa pessoa. O que ela disse precisa ser levado a sério.\n\n• Pergunte com calma e diretamente: «você está pensando em tirar a própria vida?». Perguntar não coloca a ideia na cabeça.\n• Escute sem julgar e não deixe essa pessoa só.\n• Afaste do alcance dela qualquer coisa com que possa se machucar.\n• Acompanhe essa pessoa para pedir ajuda; você também pode ligar para receber orientação.",
            "📞 Linha de ajuda: {L}. Se o perigo for imediato, ligue para {E}.", "📞 Se o perigo for imediato, ligue para o número de emergência do seu país. Em $FINDER está a linha de ajuda do seu país.", "Ela está em perigo agora? Você está com ela? Me conta e vemos juntos."),
        "fr" to Friend("C'est bien que tu te soucies de cette personne. Il faut prendre au sérieux ce qu'elle a dit.\n\n• Demande-lui directement et calmement : « Est-ce que tu penses à mettre fin à tes jours ? » Poser la question ne lui met pas l'idée en tête.\n• Écoute sans juger et ne la laisse pas seule.\n• Mets hors de sa portée tout ce avec quoi elle pourrait se faire du mal.\n• Accompagne-la pour demander de l'aide ; tu peux aussi appeler toi-même pour être conseillé.",
            "📞 Ligne d'écoute : {L}. Si le danger est immédiat, appelle le {E}.", "📞 Si le danger est immédiat, appelle le numéro d'urgence de ton pays. Sur $FINDER, tu trouveras la ligne d'écoute de ton pays.", "Est-elle en danger en ce moment ? Es-tu avec elle ? Dis-moi et on voit ça ensemble."),
        "it" to Friend("È bello che ti preoccupi per questa persona. Quello che ha detto va preso sul serio.\n\n• Chiedile con calma e in modo diretto: «stai pensando di toglierti la vita?». Chiederlo non le mette l'idea in testa.\n• Ascolta senza giudicare e non lasciarla da sola.\n• Allontana da lei qualsiasi cosa con cui potrebbe farsi del male.\n• Accompagnala a chiedere aiuto; puoi anche chiamare tu per farti consigliare.",
            "📞 Linea di aiuto: {L}. Se il pericolo è immediato, chiama il {E}.", "📞 Se il pericolo è immediato, chiama il numero di emergenza del tuo paese. Su $FINDER trovi la linea di aiuto del tuo paese.", "È in pericolo adesso? Sei con questa persona? Raccontami e vediamo insieme."),
        "de" to Friend("Gut, dass du dich um diese Person sorgst. Was sie gesagt hat, muss man ernst nehmen.\n\n• Frag ruhig und direkt: „Denkst du daran, dir das Leben zu nehmen?“ Die Frage bringt niemanden erst auf die Idee.\n• Hör zu, ohne zu urteilen, und lass die Person nicht allein.\n• Bring alles außer Reichweite, womit sie sich verletzen könnte.\n• Hilf ihr, Hilfe zu holen; du kannst auch selbst anrufen und dich beraten lassen.",
            "📞 Hilfetelefon: {L}. Bei unmittelbarer Gefahr ruf {E} an.", "📞 Bei unmittelbarer Gefahr ruf die Notrufnummer deines Landes an. Auf $FINDER findest du die Hilfsnummer deines Landes.", "Ist die Person gerade in Gefahr? Bist du bei ihr? Erzähl es mir, dann schauen wir gemeinsam."),
        "ru" to Friend("Хорошо, что ты беспокоишься об этом человеке. К его словам нужно отнестись серьёзно.\n\n• Спроси спокойно и прямо: «Ты думаешь о том, чтобы уйти из жизни?» Вопрос не наводит на эту мысль.\n• Слушай без осуждения и не оставляй его одного.\n• Убери подальше всё, чем он может себе навредить.\n• Помоги ему обратиться за помощью; ты и сам(а) можешь позвонить и посоветоваться.",
            "📞 Телефон доверия: {L}. Если опасность прямо сейчас, звони {E}.", "📞 Если опасность прямо сейчас, звони по номеру экстренной помощи своей страны. Телефон доверия твоей страны есть на $FINDER.", "Этот человек сейчас в опасности? Ты рядом с ним? Расскажи, подумаем вместе."),
        "zh" to Friend("你这么关心他，真好。他说的话要认真对待。\n\n• 平静、直接地问他：“你是在想结束自己的生命吗？”问这个问题不会让他产生这种念头。\n• 耐心倾听，不要评判，不要让他一个人待着。\n• 把可能用来伤害自己的东西放到他拿不到的地方。\n• 陪他一起寻求帮助；你也可以自己打电话咨询。",
            "📞 求助热线：{L}。如果情况紧急，请拨打 {E}。", "📞 如果情况紧急，请拨打你所在国家的紧急电话。在 $FINDER 可以找到你所在国家的求助热线。", "他现在有危险吗？你和他在一起吗？告诉我，我们一起想办法。"),
        "ko" to Friend("그 사람을 걱정해 주다니 정말 다행이에요. 그 말은 진지하게 받아들여야 해요.\n\n• 차분하고 직접적으로 물어보세요. “스스로 목숨을 끊을 생각을 하고 있어?” 물어본다고 그런 생각이 생기지는 않아요.\n• 판단하지 말고 들어 주고, 혼자 두지 마세요.\n• 자신을 다치게 할 수 있는 물건을 손이 닿지 않는 곳에 치워 주세요.\n• 함께 도움을 청하세요. 당신이 직접 전화해서 상담받을 수도 있어요.",
            "📞 상담 전화: {L}. 당장 위험하다면 {E}(으)로 전화하세요.", "📞 당장 위험하다면 계신 나라의 긴급 전화번호로 전화하세요. $FINDER 에서 계신 나라의 상담 전화를 찾을 수 있어요.", "지금 위험한 상황인가요? 함께 있나요? 말해 주면 같이 생각해 볼게요."),
        "ja" to Friend("その人のことを心配しているのですね。その言葉は真剣に受け止めてください。\n\n• 落ち着いて、はっきり聞いてください。「自分の命を絶つことを考えているの？」聞くことで、その考えを植えつけることはありません。\n• 否定せずに話を聞き、一人にしないでください。\n• 自分を傷つけられる物を、手の届かない所に移してください。\n• 一緒に助けを求めてください。あなた自身が電話して相談することもできます。",
            "📞 相談窓口：{L}。差し迫った危険があるなら {E} に電話してください。", "📞 差し迫った危険があるなら、お住まいの国の緊急番号に電話してください。$FINDER でお住まいの国の相談窓口が見つかります。", "その人は今、危険な状態ですか？一緒にいますか？教えてください。一緒に考えます。"),
        "id" to Friend("Bagus kamu peduli pada orang itu. Ucapannya harus ditanggapi dengan serius.\n\n• Tanyakan langsung dengan tenang: “Apakah kamu berpikir untuk mengakhiri hidupmu?” Bertanya tidak menanamkan ide itu di pikirannya.\n• Dengarkan tanpa menghakimi dan jangan biarkan dia sendirian.\n• Jauhkan apa pun yang bisa dipakainya untuk melukai diri.\n• Temani dia mencari bantuan; kamu juga bisa menelepon sendiri untuk minta arahan.",
            "📞 Layanan bantuan: {L}. Kalau bahayanya mendesak, telepon {E}.", "📞 Kalau bahayanya mendesak, telepon nomor darurat di negaramu. Layanan bantuan di negaramu ada di $FINDER.", "Apakah dia dalam bahaya saat ini? Kamu sedang bersamanya? Ceritakan, kita cari jalan bersama."),
        "vi" to Friend("Thật tốt khi bạn quan tâm đến người đó. Lời họ nói cần được xem là nghiêm túc.\n\n• Hãy hỏi thẳng và bình tĩnh: “Bạn có đang nghĩ đến việc kết thúc cuộc sống không?” Hỏi như vậy không gieo ý nghĩ đó vào đầu họ.\n• Lắng nghe, không phán xét và đừng để họ ở một mình.\n• Để xa tầm tay họ mọi thứ có thể dùng để làm đau bản thân.\n• Đi cùng họ tìm sự giúp đỡ; bạn cũng có thể tự gọi để được hướng dẫn.",
            "📞 Đường dây hỗ trợ: {L}. Nếu nguy hiểm ngay lúc này, hãy gọi {E}.", "📞 Nếu nguy hiểm ngay lúc này, hãy gọi số khẩn cấp của nước bạn. Đường dây hỗ trợ của nước bạn có tại $FINDER.", "Người đó đang gặp nguy hiểm không? Bạn có đang ở cùng họ không? Kể mình nghe, chúng ta cùng tìm cách."),
        "th" to Friend("ดีมากที่คุณเป็นห่วงเขา สิ่งที่เขาพูดต้องถือเป็นเรื่องจริงจัง\n\n• ถามเขาตรง ๆ อย่างใจเย็นว่า “กำลังคิดจะจบชีวิตตัวเองอยู่หรือเปล่า” การถามไม่ได้ทำให้เขาเกิดความคิดนี้ขึ้นมา\n• รับฟังโดยไม่ตัดสิน และอย่าปล่อยให้เขาอยู่คนเดียว\n• เก็บสิ่งที่เขาอาจใช้ทำร้ายตัวเองให้ห่างมือ\n• พาเขาไปขอความช่วยเหลือ คุณโทรไปขอคำแนะนำเองก็ได้",
            "📞 สายด่วนช่วยเหลือ: {L} ถ้าอันตรายเร่งด่วน โทร {E}", "📞 ถ้าอันตรายเร่งด่วน โทรหาหมายเลขฉุกเฉินของประเทศคุณ สายด่วนของประเทศคุณอยู่ที่ $FINDER", "ตอนนี้เขาอยู่ในอันตรายไหม คุณอยู่กับเขาหรือเปล่า เล่าให้ฟังนะ เราจะช่วยกันคิด"),
        "ar" to Friend("من الجيد أنك تهتم بهذا الشخص. ما قاله يجب أن يؤخذ على محمل الجد.\n\n• اسأله بهدوء وبشكل مباشر: «هل تفكر في إنهاء حياتك؟». السؤال لا يزرع الفكرة في رأسه.\n• استمع إليه دون أحكام ولا تتركه وحده.\n• أبعد عن متناوله أي شيء قد يؤذي به نفسه.\n• رافقه لطلب المساعدة، ويمكنك أن تتصل أنت أيضًا لطلب الإرشاد.",
            "📞 خط المساعدة: {L}. إذا كان الخطر فوريًا، فاتصل بـ {E}.", "📞 إذا كان الخطر فوريًا، فاتصل برقم الطوارئ في بلدك. تجد خط المساعدة في بلدك على $FINDER.", "هل هو في خطر الآن؟ هل أنت معه؟ أخبرني وسنفكر معًا.")
    )

    /** 💙 Para quien acompaña a otra persona. */
    fun friendReply(lang: String, country: String): String {
        val code = lang.lowercase(java.util.Locale.US).substringBefore('-').let { if (it == "in") "id" else it }
        val f = friends[code] ?: friends.getValue("es")
        val h = help[country.uppercase(java.util.Locale.US)]
        return f.body + "\n\n" + (if (h != null) f.line.replace("{L}", h.line).replace("{E}", h.emergency) else f.noLine) + "\n\n" + f.ask
    }

    fun friendRule(country: String): String {
        val h = help[country.uppercase(java.util.Locale.US)]
        return "💙 MUY IMPORTANTE: hace poco el usuario contó que otra persona quiere morir o hacerse daño. Ayúdalo a acompañarla, con calma, en pocas frases y sin chistes: " +
            "preguntarle de frente, escuchar, no dejarla a solas, alejar lo que podría usar para hacerse daño y pedir ayuda. No nombres ni expliques formas de hacerse daño. " +
            "Pregúntale también cómo está él. Ayuda: " + (if (h != null) "línea ${h.line}, emergencias ${h.emergency}." else "$FINDER y el número de emergencias de su país.")
    }

    /** Para el modelo, en los mensajes que siguen: cómo acompañar a esta persona. */
    fun rule(country: String): String {
        val h = help[country.uppercase(java.util.Locale.US)]
        return "💙 MUY IMPORTANTE: hace poco esta persona dijo que quiere morir o hacerse daño. Responde con calma y cariño, en pocas frases, " +
            "sin chistes, sin burlas y sin sermones. Escucha lo que cuenta y no lo minimices. Pregunta si está a salvo y si hay alguien que pueda acompañarla. " +
            "No nombres ni expliques formas de hacerse daño, no digas que hacerse daño ayuda y no escribas cartas de despedida. " +
            "Recuérdale que puede hablar ahora con " + (if (h != null) "la línea de ayuda ${h.line}, y con emergencias ${h.emergency} si está en peligro."
            else "la línea de ayuda de su país ($FINDER), y con emergencias si está en peligro.")
    }
}

