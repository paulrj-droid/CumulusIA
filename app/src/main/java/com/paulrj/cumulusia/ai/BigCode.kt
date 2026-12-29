package com.paulrj.cumulusia.ai

/**
 * 🔬 (29-dic-2026, entrega 913) TRABAJAR CON ARCHIVOS GRANDES (decenas de miles de líneas) CON CUALQUIER IA DE LA NUBE.
 *
 * Un archivo de 33.000 líneas no cabe entero en un mensaje. Se trabaja como lo hace un programador: buscar la parte, leer solo ese
 * tramo, cambiar solo ese texto y entregar el archivo COMPLETO. Aquí están las herramientas que no necesitan IA: el mapa del
 * archivo, la búsqueda en todo el proyecto, la ayuda cuando un texto no calza, la revisión de llaves y la cuenta de lo que cambió.
 * (Solo Kotlin puro: no usa Android.)
 */
object BigCode {
    /** Líneas que se leen por vez. */
    const val READ_LINES = 400
    /** Resultados de una búsqueda. */
    const val MAX_HITS = 60
    /** Tamaño máximo de un archivo de código dentro de un .zip (antes 3 MB). */
    const val MAX_FILE = 12_000_000

    /** Deja constancia de que un texto largo ya se usó y se sacó de la conversación para que no se llene. */
    const val SEEN = "[… Cumulus sacó este texto largo de la conversación para que no se llene: si lo necesitas otra vez, vuelve a leerlo con leer_lineas …]"
    const val WRITTEN = "[… Cumulus sacó este código de la conversación: YA quedó escrito en el archivo …]"

    private fun ext(name: String) = name.substringAfterLast('/').substringAfterLast('.', "").lowercase()

    // ------------------------------------------------------------------ buscar
    /** Busca [query] (sin importar mayúsculas) en un archivo o en varios: «ruta:línea: texto». */
    fun search(files: List<Pair<String, String>>, query: String, onePath: Boolean): String {
        val out = StringBuilder()
        var n = 0
        val more = mutableListOf<String>()
        for ((path, text) in files) {
            var here = 0
            // (rápido también en archivos de varios MB: se busca en el texto entero y recién ahí se cuenta la línea)
            var at = text.indexOf(query, ignoreCase = true)
            var line = 1; var from = 0
            while (at >= 0) {
                for (k in from until at) if (text[k] == '\n') line++
                val a = text.lastIndexOf('\n', at - 1) + 1
                val b = text.indexOf('\n', at).let { if (it < 0) text.length else it }
                here++
                if (n < MAX_HITS) { out.append(if (onePath) "" else "$path:").append(line).append(": ").append(text.substring(a, b).trimEnd('\r').take(200)).append('\n'); n++ }
                if (b >= text.length) break
                from = at; at = text.indexOf(query, b, ignoreCase = true)
            }
            if (n >= MAX_HITS && here > 0) more += "$path ($here)"
        }
        if (n == 0) return ""
        if (more.isNotEmpty()) out.append("(hay más: ").append(more.take(20).joinToString(", ")).append(". Usa un texto más preciso o la ruta de un archivo)")
        return out.toString().trimEnd()
    }

    // ------------------------------------------------------------------ mapa del archivo
    private val outlineRx: Map<String, Regex> = run {
        val kt = Regex("^\\s*(?:@\\w+(?:\\([^)]*\\))?\\s+)*(?:(?:public|private|internal|protected|override|open|abstract|final|suspend|inline|data|sealed|enum|inner|companion|lateinit|const|operator|tailrec|annotation|value)\\s+)*" +
            "(?:fun|class|object|interface|typealias)\\b.*|^(?: {4}|\\t)?(?:(?:private|internal|public|protected|override|lateinit|const)\\s+)*va[lr]\\s+.*")
        val js = Regex("^\\s*(?:export\\s+)?(?:default\\s+)?(?:async\\s+)?(?:function\\b.*|class\\s+\\w.*|(?:const|let|var)\\s+\\w+\\s*=\\s*(?:async\\s*)?(?:function|\\(|\\w+\\s*=>).*)|^\\s{2,4}(?:static\\s+|async\\s+)*(?!if\\b|for\\b|while\\b|switch\\b|catch\\b|return\\b)\\w+\\s*\\([^;]*\\)\\s*\\{.*")
        val java = Regex("^\\s*(?:(?:public|private|protected|static|final|abstract|synchronized|native|default)\\s+)+[\\w<>\\[\\], .?]+(?:\\(|\\{|=|;).*|^\\s*(?:class|interface|enum|record)\\s+\\w.*")
        val c = Regex("^(?!\\s)(?!#|//|/\\*|\\}|\\{)[\\w:<>*&~,\\s]+\\([^;]*$|^\\s*(?:class|struct|namespace|enum)\\s+\\w.*")
        mapOf("kt" to kt, "kts" to kt, "js" to js, "mjs" to js, "cjs" to js, "ts" to js, "tsx" to js, "jsx" to js, "vue" to js, "svelte" to js,
            "java" to java, "cs" to java, "dart" to java, "c" to c, "cc" to c, "cpp" to c, "h" to c, "hpp" to c,
            "py" to Regex("^\\s*(?:async\\s+)?(?:def|class)\\s+\\w.*"), "go" to Regex("^(?:func|type)\\s.*"), "rs" to Regex("^\\s*(?:pub(?:\\([^)]*\\))?\\s+)?(?:async\\s+)?(?:fn|struct|enum|trait|impl|mod)\\b.*"),
            "swift" to Regex("^\\s*(?:\\w+\\s+)*(?:func|class|struct|enum|protocol|extension)\\s+\\w.*"), "php" to Regex("^\\s*(?:\\w+\\s+)*(?:function|class|trait|interface)\\s+\\w.*"),
            "rb" to Regex("^\\s*(?:def|class|module)\\s+\\w.*"), "css" to Regex("^\\s*[^\\s{};/][^{};]*\\{.*"), "scss" to Regex("^\\s*[^\\s{};/][^{};]*\\{.*"),
            "xml" to Regex("^.*\\b(?:android:id|name)=\".*"), "html" to Regex("^.*(?:\\bid=[\"']|<(?:section|main|header|footer|nav|form|script|style|h[1-3])\\b).*"),
            "htm" to Regex("^.*(?:\\bid=[\"']|<(?:section|main|header|footer|nav|form|script|style|h[1-3])\\b).*"), "md" to Regex("^#{1,4}\\s.*"),
            "gradle" to Regex("^\\s*\\w+\\s*\\{.*"), "sql" to Regex("(?i)^\\s*(?:create|alter)\\s.*"))
    }

    /** Las funciones, clases y partes de un archivo con su línea. [filter]: solo las que lo contienen · [from]: desde qué línea. */
    fun outline(name: String, text: String, filter: String = "", from: Int = 1, max: Int = 200): String {
        val rx = outlineRx[ext(name)]
        val lines = text.split('\n')
        val head = "$name: ${lines.size} líneas."
        if (rx == null) return "$head No sé hacer el mapa de este tipo de archivo: usa buscar_en_archivo."
        val out = StringBuilder(head)
        var n = 0
        for (i in (from.coerceAtLeast(1) - 1) until lines.size) {
            val l = lines[i]
            if (l.length > 2000 || (filter.isNotEmpty() && !l.contains(filter, ignoreCase = true)) || !rx.matches(l.trimEnd('\r'))) continue
            if (n == max) return out.append("\n(sigue: pide el mapa con desde=${i + 1}, o usa filtro)").toString()
            out.append('\n').append(i + 1).append(": ").append(l.trimEnd().take(140)); n++
        }
        if (n == 0) out.append(if (filter.isNotEmpty()) " Nada con «$filter»." else " Sin funciones ni clases.")
        return out.toString()
    }

    // ------------------------------------------------------------------ cuando el texto a reemplazar no calza
    /** Dónde está lo más parecido a [old], para que la IA lo copie tal cual (casi siempre fallan los espacios). */
    fun nearest(text: String, old: String): String {
        val lines = text.split('\n')
        val want = old.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        val first = want.maxByOrNull { it.length } ?: return ""
        if (first.length < 4) return ""
        val offset = old.split('\n').indexOfFirst { it.trim() == first }
        val at = lines.indices.filter { lines[it].trim() == first }.ifEmpty { lines.indices.filter { lines[it].contains(first) } }
        if (at.isEmpty()) return ""
        // (de varias coincidencias, la que tiene más líneas iguales alrededor)
        val size = old.split('\n').size
        val best = at.take(200).maxByOrNull { a -> (0 until size).count { k -> val i = a - offset + k; i in lines.indices && lines[i].trim() in want } } ?: return ""
        val a = (best - offset).coerceAtLeast(0); val b = (a + size - 1).coerceAtMost(minOf(lines.size - 1, a + 40))
        return "Lo más parecido está en las líneas ${a + 1} a ${b + 1}. Así está escrito en el archivo (cópialo tal cual, sin los números):\n" +
            (a..b).joinToString("\n") { "${it + 1}: ${lines[it].trimEnd('\r').take(400)}" }
    }

    /** Las líneas donde empieza [old] (cuando aparece varias veces). */
    fun places(text: String, old: String, max: Int = 8): List<Int> {
        val out = mutableListOf<Int>()
        var at = text.indexOf(old); var line = 1; var from = 0
        while (at >= 0 && out.size < max) {
            for (k in from until at) if (text[k] == '\n') line++
            out += line; from = at; at = text.indexOf(old, at + old.length.coerceAtLeast(1))
        }
        return out
    }

    /** true: [new] no es una versión nueva del archivo, sino un pedazo (se perdería el resto). */
    fun wouldLose(old: String, new: String): Boolean {
        val a = old.count { it == '\n' } + 1; val b = new.count { it == '\n' } + 1
        return a >= 300 && b < a * 6 / 10
    }

    // ------------------------------------------------------------------ cuánto cambió
    /** Cuántas líneas se agregaron y cuántas se quitaron. */
    fun changed(before: String, after: String): Pair<Int, Int> {
        val count = HashMap<String, Int>()
        before.split('\n').forEach { val k = it.trimEnd('\r'); count[k] = (count[k] ?: 0) + 1 }
        var added = 0
        after.split('\n').forEach { val k = it.trimEnd('\r'); val c = count[k] ?: 0; if (c > 0) count[k] = c - 1 else added++ }
        return added to count.values.sum()
    }

    /** Entre qué líneas de [after] está lo que cambió (de la primera a la última diferencia). */
    fun span(before: String, after: String): Pair<Int, Int> {
        var a = 0; val m = minOf(before.length, after.length)
        while (a < m && before[a] == after[a]) a++
        var z = 0
        while (z < m - a && before[before.length - 1 - z] == after[after.length - 1 - z]) z++
        fun lineAt(k: Int): Int { var l = 1; for (i in 0 until k) if (after[i] == '\n') l++; return l }
        return lineAt(a) to lineAt((after.length - z).coerceAtLeast(a))
    }

    // ------------------------------------------------------------------ llaves, paréntesis y textos sin cerrar
    /**
     * Revisa que cada llave, paréntesis, corchete y texto se cierre (Kotlin, Java, JavaScript y CSS). null = todo cierra, o no es
     * uno de esos lenguajes. No es una compilación: es lo que se rompe cuando un archivo quedó cortado o un cambio se llevó una llave.
     */
    fun unclosed(name: String, t: String): String? {
        val lang = when (ext(name)) { "kt", "kts" -> 'k'; "java" -> 'j'; "js", "mjs", "cjs" -> 's'; "css" -> 'c'; else -> return null }
        // pila: qué está abierto y en qué línea · S " · A ' · R """ · B ` · T ${ (dentro de un texto)
        val kind = StringBuilder(); val lines = ArrayList<Int>()
        val spaces = ArrayList<Int>()
        fun push(c: Char, l: Int) { kind.append(c); lines.add(l); spaces.add(-1) }
        fun pop() { kind.setLength(kind.length - 1); lines.removeAt(lines.size - 1); spaces.removeAt(spaces.size - 1) }
        var i = 0; var line = 1; val n = t.length
        // (en un archivo de miles de líneas, «falta una llave» no sirve sin saber dónde: se mira qué llave no calza con su sangría)
        fun indent(at: Int): Int { val a = t.lastIndexOf('\n', at - 1) + 1; var k = a; while (k < n && (t[k] == ' ' || t[k] == '\t')) k++; return k - a }
        fun leads(at: Int): Boolean { var k = at - 1; while (k >= 0 && (t[k] == ' ' || t[k] == '\t')) k--; return k < 0 || t[k] == '\n' }
        var odd = 0; var oddClose = 0
        fun hint() = if (odd > 0) " Mira primero el bloque que empieza en la línea $odd: se cierra con el «}» de la línea $oddClose, que tiene otra sangría." else ""
        var last = ' '; var lastWord = ""     // (para saber si una «/» de JavaScript empieza una expresión regular)
        fun at(k: Int) = if (k < n) t[k] else '\u0000'
        while (i < n) {
            val c = t[i]
            if (c == '\n') line++
            when (val top = if (kind.isEmpty()) ' ' else kind[kind.length - 1]) {
                'S', 'A' -> {
                    val q = if (top == 'S') '"' else '\''
                    when {
                        c == '\\' -> { if (at(i + 1) == '\n') line++; i++ }
                        c == q -> pop()
                        c == '\n' -> return "Hay un texto entre comillas sin cerrar en la línea ${line - 1}."
                        lang == 'k' && c == '$' && at(i + 1) == '{' -> { push('T', line); i++ }
                    }
                    i++; last = '"'; continue
                }
                'R' -> {
                    if (c == '\\' && lang == 'j') { i += 2; continue }
                    if (c == '"' && at(i + 1) == '"' && at(i + 2) == '"') { while (at(i) == '"') i++; pop(); last = '"'; continue }
                    if (lang == 'k' && c == '$' && at(i + 1) == '{') { push('T', line); i++ }
                    i++; continue
                }
                'B' -> {
                    if (c == '\\') { if (at(i + 1) == '\n') line++; i += 2; continue }
                    if (c == '`') { pop(); last = '"' } else if (c == '$' && at(i + 1) == '{') { push('T', line); i++ }
                    i++; continue
                }
            }
            // código normal
            if (c == '/' && at(i + 1) == '/' && lang != 'c') { while (i < n && t[i] != '\n') i++; continue }
            if (c == '/' && at(i + 1) == '*') {
                var deep = 1; val start = line; i += 2
                while (i < n && deep > 0) {
                    if (t[i] == '\n') line++
                    if (t[i] == '*' && at(i + 1) == '/') { deep--; i += 2 }
                    else if (lang == 'k' && t[i] == '/' && at(i + 1) == '*') { deep++; i += 2 }
                    else i++
                }
                if (deep > 0) return "El comentario que empieza en la línea $start no se cierra."
                continue
            }
            when {
                c == '"' && (lang == 'k' || lang == 'j') && at(i + 1) == '"' && at(i + 2) == '"' -> { push('R', line); i += 3; continue }
                c == '"' -> { push('S', line); i++; continue }
                c == '\'' && (lang == 'k' || lang == 'j') -> {
                    if (at(i + 1) == '\\') { val e = t.indexOf('\'', i + 3); i = if (e in 0..(i + 9)) e + 1 else i + 1 }
                    else if (at(i + 2) == '\'') i += 3
                    else i++
                    last = '"'; continue
                }
                c == '\'' -> { push('A', line); i++; continue }
                c == '`' && lang == 'k' -> { val e = t.indexOf('`', i + 1); i = if (e < 0) i + 1 else e + 1; last = 'a'; continue }
                c == '`' && lang == 's' -> { push('B', line); i++; continue }
                c == '/' && lang == 's' && (last in " (,=:[!&|?{};+-*%~^<>" || (last == 'a' && lastWord in regexWords)) -> {
                    var k = i + 1; var cls = false
                    while (k < n && t[k] != '\n' && (cls || t[k] != '/')) {
                        if (t[k] == '\\') k++ else if (t[k] == '[') cls = true else if (t[k] == ']') cls = false
                        k++
                    }
                    if (at(k) == '/') { i = k + 1; last = '"' } else { i++; last = '/' }
                    continue
                }
                c == '{' || c == '(' || c == '[' -> { push(c, line); if (c == '{') spaces[spaces.size - 1] = indent(i) }
                c == '}' || c == ')' || c == ']' -> {
                    val want = if (c == '}') '{' else if (c == ')') '(' else '['
                    if (kind.isEmpty()) return "En la línea $line sobra un «$c»: se cierra algo que no estaba abierto." + hint()
                    val o = kind[kind.length - 1]
                    if (!(o == want || (o == 'T' && c == '}'))) return "En la línea $line hay un «$c», pero lo que estaba abierto era el «${if (o == 'T') "\${" else o.toString()}» de la línea ${lines.last()}." + hint()
                    if (o == '{' && leads(i) && indent(i) != spaces.last() && line != lines.last()) { odd = lines.last(); oddClose = line }
                    pop()
                    if (o == 'T') { i++; continue }
                }
            }
            if (c.isLetterOrDigit() || c == '_' || c == '$') {
                val s = i
                while (i < n && (t[i].isLetterOrDigit() || t[i] == '_' || t[i] == '$')) i++
                if (lang == 's') lastWord = t.substring(s, i)
                last = 'a'; continue
            }
            if (!c.isWhitespace()) last = c
            i++
        }
        if (kind.isEmpty()) return null
        val o = kind[kind.length - 1]
        val what = when (o) { 'S', 'A', 'R', 'B' -> "el texto entre comillas"; 'T' -> "el «\${»"; else -> "el «$o»" }
        return "El archivo termina con ${kind.length} cosa(s) sin cerrar: $what de la línea ${lines.last()}." + hint().ifEmpty { " ¿Quedó cortado?" }
    }

    private val regexWords = setOf("return", "typeof", "case", "in", "of", "do", "else", "void", "delete", "throw", "new", "instanceof", "yield", "await")

    // ------------------------------------------------------------------ instrucciones para la IA
    /** Antes de cambiar un proyecto que ya existe. */
    const val LOOK_RULE = "CÓDIGO QUE YA EXISTE (puede tener decenas de miles de líneas): NUNCA respondas de memoria ni supongas. Antes de proponer, " +
        "ubica la parte con buscar_en_archivo (sin ruta busca en todo el proyecto) o ver_estructura (el mapa de funciones con su línea), lee con leer_lineas solo ese tramo " +
        "y también quién lo usa. Propón diciendo en qué archivo y función va el cambio. Si el usuario solo pregunta, responde y no propongas cambios."

    /** Cómo cambiar un archivo grande sin romper el resto. */
    const val EDIT_RULE = "CÓMO TRABAJAR CON ARCHIVOS GRANDES (vale para 30 líneas o para 30.000):\n" +
        "1. Ubica: buscar_en_archivo y ver_estructura. 2. Lee con leer_lineas el tramo completo que vas a tocar y busca dónde más se usa. " +
        "3. Cambia con reemplazar_en_archivo: solo ese texto, copiado EXACTO, un cambio por vez; para agregar, reemplaza una línea por ella misma más lo nuevo. " +
        "4. Vuelve a leer lo cambiado. 5. Llama a revisar_proyecto: te dice si una llave quedó abierta y cuántas líneas cambiaste en cada archivo; si se quitaron líneas que no querías quitar, arréglalo.\n" +
        "- NO vuelvas a escribir entero un archivo grande con crear_codigo: la app ya entrega el archivo COMPLETO con tus cambios adentro. Tampoco pegues pedazos para que el usuario los ponga a mano.\n" +
        "- Toca solo lo que el usuario pidió. No borres, reordenes ni «mejores» lo demás. Lo que notes aparte, dilo al final como propuesta.\n" +
        "- Un archivo nuevo muy largo se escribe por partes con continuar=true, cada parte terminando en una línea completa.\n" +
        "- Al terminar llama a anotar_avance con un resumen corto: qué se ha hecho en cada entrega, decisiones y gustos del usuario, y lo que queda pendiente. Es tu memoria para los próximos mensajes."
}
