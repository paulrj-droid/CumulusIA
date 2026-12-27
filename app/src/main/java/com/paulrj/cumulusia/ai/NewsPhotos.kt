package com.paulrj.cumulusia.ai

/**
 * 📰🖼️ (892) La foto de cada noticia, para CUALQUIER país.
 * Google Noticias no manda fotos en su lista de titulares, pero su página sí las trae, junto a cada noticia:
 * aquí se leen esas fotos y se emparejan con su titular (por el código de la noticia o por el texto del titular).
 */
object NewsPhotos {
    /** Android no deja bajar nada por http:// (sin «s»): las fotos de Bing vienen así y por eso no aparecían. */
    fun secure(url: String): String = if (url.startsWith("http://", true)) "https://" + url.substring(7) else url

    /** La página de Google Noticias que corresponde a una lista de titulares (RSS). */
    fun pageOf(rss: String): String = rss.replace("news.google.com/rss", "news.google.com")

    private val idRx = Regex("(?:read|articles)/(CB[A-Za-z0-9_-]{16,})")
    private val imgRx = Regex("(?:https://news\\.google\\.com)?/api/attachments/([A-Za-z0-9_-]{16,})(?:(?:=|%3D|\\\\u003d|\\\\x3d)+-?w(\\d+)-h(\\d+))?")
    private val textRx = Regex(">([^<>]{8,400})<")

    fun idOf(item: String): String? = idRx.find(item)?.groupValues?.get(1)

    private fun plain(s: String): String = Regex("&#(x?)([0-9a-fA-F]{1,6});").replace(s) { m ->
        runCatching { String(Character.toChars(m.groupValues[2].toInt(if (m.groupValues[1].isEmpty()) 10 else 16))) }.getOrDefault(" ")
    }.replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&").trim()

    /** Código de la noticia o texto del titular (pasado por [key]) → dirección de su foto. */
    fun parse(html: String, key: (String) -> String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        fun url(m: MatchResult) = "https://news.google.com/api/attachments/${m.groupValues[1]}=-w800-h450-p-df"
        // (los logos de los diarios son cuadrados y chicos: esos no)
        fun isPhoto(m: MatchResult): Boolean {
            val w = m.groupValues[2].toIntOrNull() ?: return true
            val h = m.groupValues[3].toIntOrNull() ?: return true
            return w >= 80 && w > h * 1.15f
        }
        val starts = Regex("<article\\b").findAll(html).map { it.range.first }.toList()
        for ((i, s) in starts.withIndex()) {
            val limit = starts.getOrNull(i + 1) ?: html.length
            val end = html.indexOf("</article>", s).let { if (it in s until limit) it else minOf(limit, s + 40_000) }
            val card = html.substring(s, end)
            val photo = imgRx.findAll(card).firstOrNull { isPhoto(it) } ?: continue
            idRx.findAll(card).map { it.groupValues[1] }.distinct().forEach { out.putIfAbsent("id:$it", url(photo)) }
            textRx.findAll(card).map { plain(it.groupValues[1]) }.filter { it.length >= 8 }
                .forEach { t -> key(t).let { k -> if (k.length >= 6) out.putIfAbsent("t:$k", url(photo)) } }
        }
        if (out.isNotEmpty()) return out
        // Si Google cambia su página: cada foto con el enlace de noticia más cercano que viene después
        val ids = idRx.findAll(html).map { it.range.first to it.groupValues[1] }.toList()
        var j = 0
        for (m in imgRx.findAll(html)) {
            if (!isPhoto(m)) continue
            while (j < ids.size && ids[j].first < m.range.first) j++
            val near = ids.getOrNull(j) ?: break
            if (near.first - m.range.last < 6_000) out.putIfAbsent("id:${near.second}", url(m))
        }
        return out
    }

    // 🔗 (893) Cada noticia lleva su propio enlace, para leerla completa en el diario:  «🔗 Leer la noticia: https://news.google.com/…»
    //    (en el chat se ve solo «🔗 Leer la noticia», tocable: la dirección de Google es larguísima)
    const val LINK_LABEL = "Leer la noticia"
    private val linkUrlRx = Regex("<link>\\s*(?:<!\\[CDATA\\[)?\\s*(https://news\\.google\\.com/[^\\s<\\]]+)")
    private val linkLineRx = Regex("^[ \\t]*🔗 (.{1,60}?)[ ]?[:：][ ]?(https://news\\.google\\.com/\\S+)[ \\t]*$")
    private val dropRx = Regex("\\n?[ \\t]*🔗 [^\\n]{1,70}https://news\\.google\\.com/\\S+")

    /** El enlace de una noticia de la lista de Google Noticias. */
    fun linkOf(item: String): String? = linkUrlRx.find(item)?.groupValues?.get(1)?.replace("&amp;", "&")
        ?: idOf(item)?.let { "https://news.google.com/rss/articles/$it?oc=5" }

    fun linkLine(label: String, url: String): String = "   🔗 $label: $url"

    /** ¿Esta línea es el enlace de una noticia? → (lo que se lee, la dirección) */
    fun readLink(line: String): Pair<String, String>? = linkLineRx.find(line)?.let { it.groupValues[1].trim() to it.groupValues[2] }

    /** El texto sin esos enlaces: para la voz (no leer «leer la noticia» 15 veces) y para la memoria de la IA (ocupaban todo el contexto). */
    fun withoutLinks(text: String): String = if (!text.contains("https://news.google.com/")) text else dropRx.replace(text, "")

    // ---------------- 📸 (896) La foto del propio diario ----------------
    //  El enlace de Google esconde la dirección del diario. Se le pide a Google (como hace su página al abrir la noticia),
    //  y de la página del diario se lee su foto de portada (la «og:image», la misma que se ve al compartir la noticia).

    /** Los códigos antiguos llevan la dirección del diario adentro; los nuevos no (null). */
    fun plainUrl(id: String): String? = runCatching {
        val raw = String(java.util.Base64.getUrlDecoder().decode(id.trimEnd('=')), Charsets.ISO_8859_1)
        Regex("https?://[\\x21-\\x7e]+").find(raw)?.value?.takeIf { it.length > 12 }
    }.getOrNull()

    /** De la página de la noticia en Google: (firma, hora), lo que pide para decir la dirección del diario. */
    fun signature(html: String): Pair<String, String>? {
        val sg = Regex("data-n-a-sg=\"([^\"]+)\"").find(html)?.groupValues?.get(1) ?: return null
        val ts = Regex("data-n-a-ts=\"(\\d+)\"").find(html)?.groupValues?.get(1) ?: return null
        return sg to ts
    }

    /** Lo que se le manda a Google para saber la dirección del diario. */
    fun resolveBody(id: String, sg: String, ts: String): String {
        val inner = "[\"garturlreq\",[[\"X\",\"X\",[\"X\",\"X\"],null,null,1,1,\"US:en\",null,1,null,null,null,null,null,0,1],\"X\",\"X\",1,[1,1,1],1,1,null,0,0,null,0],\"$id\",$ts,\"$sg\"]"
        val req = "[[[\"Fbv4je\",\"" + inner.replace("\\", "\\\\").replace("\"", "\\\"") + "\"]]]"
        return "f.req=" + java.net.URLEncoder.encode(req, "UTF-8")
    }

    /** La dirección del diario en la respuesta de Google. */
    fun resolved(answer: String): String? = Regex("garturlres\\\\*\"\\s*,\\s*\\\\*\"(https?:.+?)\\\\*\"").find(answer)?.groupValues?.get(1)
        ?.replace(Regex("\\\\+u([0-9a-fA-F]{4})")) { it.groupValues[1].toInt(16).toChar().toString() }?.replace("\\", "")
        ?.takeIf { !it.contains("//news.google.") }

    private val metaRx = Regex("<meta\\b[^>]*>", RegexOption.IGNORE_CASE)
    private val metaImgRx = Regex("(?:property|name|itemprop)\\s*=\\s*[\"']?(og:image(?::secure_url|:url)?|twitter:image(?::src)?)[\"'\\s>/]", RegexOption.IGNORE_CASE)
    private val contentRx = Regex("content\\s*=\\s*(?:\"([^\"]+)\"|'([^']+)')", RegexOption.IGNORE_CASE)
    private val ldImgRx = Regex("\"(?:image|thumbnailUrl)\"\\s*:\\s*(?:\\[\\s*)?(?:\\{[^{}]*?\"url\"\\s*:\\s*)?\"(https?:[^\"]+)\"")
    private val logoRx = Regex("(?i)(logo|favicon|placeholder|default[-_.]|sprite|blank\\.|no[-_]?image|avatar)|\\.svg(\\?|$)")

    /** La foto de portada de la página de un diario (null: no tiene, o es solo su logo). */
    fun coverOf(html: String, page: String): String? {
        val metas = metaRx.findAll(html).mapNotNull { m ->
            val kind = metaImgRx.find(m.value)?.groupValues?.get(1)?.lowercase() ?: return@mapNotNull null
            val c = contentRx.find(m.value) ?: return@mapNotNull null
            kind to c.groupValues[1].ifEmpty { c.groupValues[2] }
        }.toList()
        val all = metas.filter { it.first.startsWith("og:") }.map { it.second } + metas.filter { !it.first.startsWith("og:") }.map { it.second } +
            ldImgRx.findAll(html).map { it.groupValues[1].replace("\\/", "/") }.take(3)
        return all.asSequence().map { plain(it) }.filter { it.isNotBlank() }
            .mapNotNull { u -> runCatching { java.net.URL(java.net.URL(page), u.replace(" ", "%20")).toString() }.getOrNull() }
            .filter { it.startsWith("http") }.map { secure(it) }.firstOrNull { !logoRx.containsMatchIn(it.substringAfter("//").substringAfter('/')) }
    }

    /** ¿El título de la foto habla de la misma noticia? (palabras importantes de cada uno; en chino y japonés, de a 2 letras) */
    fun sameNews(headline: Set<String>, photoTitle: Set<String>): Boolean {
        if (headline.isEmpty() || photoTitle.isEmpty()) return false
        val common = headline.intersect(photoTitle)
        val part = common.size.toDouble() / minOf(headline.size, photoTitle.size)
        val pairs = headline.count { it.length == 2 } * 2 > headline.size
        return if (pairs) common.size >= 4 && part >= 0.3 else common.size >= 2 && part >= 0.4
    }

    private val titledRx = Regex("murl&quot;:&quot;(https?://.+?)&quot;(?:,&quot;turl&quot;:&quot;(https?://.+?)&quot;)?(?:(?!murl&quot;).){0,900}?&quot;t&quot;:&quot;(.*?)&quot;")

    /** Bing Imágenes con el título de CADA foto: (foto, copia chica, título). */
    fun bingTitled(html: String): List<Triple<String, String?, String>> = titledRx.findAll(html).map { m ->
        Triple(secure(plain(m.groupValues[1])), m.groupValues[2].ifEmpty { null }?.let { secure(plain(it)) },
            plain(plain(m.groupValues[3])).filter { it !in '\uE000'..'\uF8FF' })
    }.distinctBy { it.first }.toList()

    private val murlRx = Regex("murl&quot;:&quot;(https?://.+?)&quot;(?:,&quot;turl&quot;:&quot;(https?://.+?)&quot;)?")

    /** Bing Imágenes: (la foto original, su copia chica en Bing por si el sitio original no la entrega). */
    fun bingImages(html: String): List<Pair<String, String?>> = murlRx.findAll(html).map { m ->
        secure(plain(m.groupValues[1])) to m.groupValues[2].ifEmpty { null }?.let { secure(plain(it)) }
    }.distinctBy { it.first }.toList()
}
