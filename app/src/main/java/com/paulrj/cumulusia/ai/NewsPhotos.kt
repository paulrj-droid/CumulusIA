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

    private val murlRx = Regex("murl&quot;:&quot;(https?://.+?)&quot;(?:,&quot;turl&quot;:&quot;(https?://.+?)&quot;)?")

    /** Bing Imágenes: (la foto original, su copia chica en Bing por si el sitio original no la entrega). */
    fun bingImages(html: String): List<Pair<String, String?>> = murlRx.findAll(html).map { m ->
        secure(plain(m.groupValues[1])) to m.groupValues[2].ifEmpty { null }?.let { secure(plain(it)) }
    }.distinctBy { it.first }.toList()
}
