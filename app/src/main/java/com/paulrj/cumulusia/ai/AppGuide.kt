package com.paulrj.cumulusia.ai

import com.paulrj.cumulusia.ProjectCheck

/**
 * 🧭 (29-dic-2026, entrega 912) CREAR UNA APP CON LA IA EN LA NUBE, GUIANDO AL USUARIO PASO A PASO.
 *
 * Cumulus NO compila nada: la IA de la nube (Claude, ChatGPT, Gemini…) entrega cada archivo completo, dice en qué carpeta va,
 * si es nuevo o reemplaza a otro, y explica cómo subirlo a GitHub para que GitHub lo compile y dé el APK. Si sale un error,
 * el usuario pega el texto (o manda una captura) y la IA corrige y entrega solo lo que cambió.
 *
 *  • Las instrucciones para la IA están aquí (van solo cuando el trabajo es una app, un juego o una página).
 *  • La receta de compilación (.github/workflows/build.yml) la pone Cumulus, siempre igual: así no depende de lo que la IA recuerde.
 *  • Antes de entregar se revisa lo que suele romper la compilación ([gaps] y ProjectCheck), sin gastar IA.
 *
 * ON = false: como en la 911.
 */
object AppGuide {
    const val ON = true

    /** Vueltas de trabajo por pedido cuando es una app (lo demás sigue con 16). Si no alcanza: «sí, sigue». */
    const val MAX_STEPS = 60

    const val WORKFLOW_PATH = ".github/workflows/build.yml"

    private val appRx = Regex("(?iu)(?<![\\p{L}\\p{N}])(apps?|aplicaci[oó]n(es)?|juegos?|videojuegos?|(p[aá]ginas?|sitios?) web|p[aá]gina (para|de|con|donde|que)|software|" +
        "programa (en|de|para|que)|apk|android|kotlin|html|landing|calculadora)(?![\\p{L}\\p{N}])")

    private val problemRx = Regex("(?iu)(?<![\\p{L}\\p{N}])(error(es)?|fall[aoó]|fallan|fallando|compil\\p{L}*|build|github|gradle|actions|apk|en rojo|failed|" +
        "se cierra|se cae|crash\\p{L}*|no (me )?(abre|funciona|sirve|carga|anda|instala|aparece|deja))(?![\\p{L}\\p{N}])")

    private val codeExt = setOf("kt", "kts", "java", "xml", "gradle", "html", "htm", "css", "js", "mjs", "cjs", "ts", "tsx", "jsx", "py", "dart", "swift",
        "go", "rs", "php", "c", "cc", "cpp", "h", "hpp", "cs", "rb", "lua", "vue", "svelte", "sql", "toml", "properties")

    private fun ext(path: String) = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()

    /** ¿Es el trabajo de una app, un juego o una página? [texts]: lo último conversado · [files]: rutas de la carpeta de trabajo. */
    fun isAppWork(texts: List<String>, files: List<String>): Boolean =
        ON && (files.any { ext(it) in codeExt } || texts.any { appRx.containsMatchIn(it) })

    /** «me salió este error», «falló en GitHub», «la app se cierra»: con un proyecto en el chat, es para corregirlo. */
    fun isBuildProblem(text: String): Boolean = ON && problemRx.containsMatchIn(text)

    /** 🔬 (913) Con un proyecto en el chat: «quiero que el botón…», «revisa la pantalla…», «¿dónde está la función…?» es sobre su código. */
    fun isAboutProject(text: String, files: List<String>): Boolean = ON && files.any { ext(it) in codeExt } && projectRx.containsMatchIn(text)

    private val projectRx = Regex("(?iu)(?<![\\p{L}])((quiero|quisiera|necesito|me gustar[ií]a|haz|procura|que) que|(tiene|deber[ií]a) que|revis\\p{L}*|verifi\\p{L}*|arregl\\p{L}*|optimi\\p{L}*|" +
        "funci[oó]n(es)?|bot[oó]n(es)?|pantallas?|men[uú]s?|c[oó]digo|archivos?|proyecto|l[ií]neas?|clases?|variables?|dise[ñn]o|(mi|la|esta|tu) app)(?![\\p{L}])")

    fun isAndroid(files: List<String>): Boolean =
        files.any { it.endsWith("AndroidManifest.xml") || Regex("(^|/)app/build\\.gradle(\\.kts)?$").containsMatchIn(it) }

    /** 📱 (914) El botón para ver la app en la entrega (solo en las de la nube). */
    const val SEE_APP = "Ver maqueta"
    const val SEE_WEB = "Ver la página"
    const val SEE_APP_HINT = "Mira cómo se ve antes de compilar. Es una maqueta: los botones sencillos responden y lo demás funciona al instalar la app."
    const val SEE_WEB_HINT = "Pruébala aquí mismo: sus botones y menús funcionan de verdad."

    /** Antes de crear: qué preguntar y qué prometer. */
    const val PLAN_RULE = "SI EL PEDIDO ES CREAR UNA APP, UN JUEGO O UNA PÁGINA: en vez de los cambios, responde corto con: " +
        "1) lo que entendiste; 2) solo las preguntas que de verdad falten (máximo 3: qué debe hacer, nombre, colores); " +
        "3) si conviene página web (se abre al tiro en el navegador, sin compilar) o app Android (se instala; GitHub la compila gratis y tú lo guías), y cuál recomiendas; " +
        "4) qué traerá la primera entrega y qué queda para las siguientes: una app grande se hace por etapas. " +
        "Si algo no se puede cumplir de verdad (por ejemplo «otro WhatsApp», o necesita un servidor pagado), dilo ahora y ofrece una versión que sí se pueda. " +
        "Termina preguntando si lo haces así. " +
        "SI EL USUARIO TRAE UN ERROR DE COMPILACIÓN O UNA CAPTURA: busca la causa en los archivos con las herramientas, explica en palabras simples qué pasó y qué archivo cambiarías, y pregunta si lo corriges. " +
        "Si el error no se alcanza a leer, pide el texto rojo que sale en GitHub (Actions → la compilación con ✗ → el paso en rojo). " +
        "Cumulus no compila: nunca digas que lo compilaste ni que lo probaste."

    /** Al crear o cambiar: cómo trabajar y cómo escribir la entrega. [n] = número de esta entrega. */
    /** [own] = la app la hizo la nube en este chat (false: un proyecto que adjuntó el usuario) · [seeApp] y [seeWeb]: lo que dice el
     *  botón que Cumulus pone en la entrega (914), en el idioma del usuario. */
    fun workRule(n: Int, android: Boolean, firstTime: Boolean, own: Boolean, seeApp: String = SEE_APP, seeWeb: String = SEE_WEB): String =
        "SI EL TRABAJO ES UNA APP, UN JUEGO, UNA PÁGINA U OTRO CÓDIGO (si es un correo o un documento, no uses este bloque). Esta es la ENTREGA $n. Reglas:\n" +
            "- Escribe cada archivo COMPLETO y funcional, con su ruta completa. Nada de «aquí va el resto», ejemplos vacíos ni botones que no hacen nada.\n" +
            "- Si es muy grande, haz una primera versión que funcione entera y deja lo demás para la entrega siguiente, diciéndolo.\n" +
            "- Cambia solo lo que el usuario pidió. Nunca pongas claves ni contraseñas en el código.\n" +
            "- Antes de responder llama a revisar_proyecto (si la tienes) y corrige lo que encuentre.\n" +
            "- Página web: index.html, style.css y script.js con rutas relativas, que se vea bien en el teléfono. Los datos del usuario, en localStorage.\n" +
            (if (own) ANDROID_RULE else "- Es un proyecto que ya existe: respeta sus versiones, su estilo y sus archivos de compilación.") + "\n" +
            "AL TERMINAR, tu respuesta es la guía para una persona que no sabe programar y que quizás solo tiene el teléfono. " +
            "Escríbela en su idioma, con listas y pasos numerados, SIN tablas, sin pegar el código (los archivos salen como tarjetas debajo de tu mensaje). En este orden:\n" +
            "1. «Entrega $n» y, en una o dos frases, qué hace.\n" +
            "2. Los archivos: uno por línea, con su ruta completa y si es NUEVO, REEMPLAZAR o BORRAR.\n" +
            "3. Agregado, Modificado y Eliminado (en cada uno, «nada» si no hay).\n" +
            "4. Los pasos para ponerla en marcha. El PRIMERO, si la app tiene pantallas o es una página: tocar «$seeApp» (Android) o «$seeWeb» (web), el botón que Cumulus pone debajo de tu mensaje, " +
            "para verla antes de seguir y pedirte ahí los cambios de diseño. En Android es una maqueta: se ve el diseño y responden los botones sencillos; lo demás funciona al instalarla. Después" +
            (when {
                !own -> ":\n" + EXISTING_STEPS
                android && !firstTime -> ":\n" + UPDATE_STEPS
                android -> ":\n" + FIRST_STEPS.replace("entrega_N", "entrega_$n")
                firstTime -> ". Si es una página web: " + WEB_STEPS + " Si es Android:\n" + FIRST_STEPS.replace("entrega_N", "entrega_$n") + "\nSi es otra cosa (Python, etc.): cómo instalar lo necesario y cómo ejecutarla."
                else -> ". Si es una página web: " + WEB_STEPS + " Si es Android:\n" + UPDATE_STEPS
            }) + "\n" +
            "5. «Sin probar»: di con honestidad que no la compilaste ni la probaste, y qué debería revisar primero.\n" +
            "6. Si sale un error: que copie el texto rojo, o mande una captura, y lo escriba aquí para corregirlo."

    /** Los mismos números de versión con los que compila Cumulus: se sabe que calzan entre sí. */
    private const val ANDROID_RULE = "- App Android: Kotlin con pantallas XML (sin Jetpack Compose), un solo módulo «app», minSdk 26. Usa EXACTAMENTE estos archivos de compilación, " +
        "cambiando solo el nombre, el paquete y las librerías que de verdad uses:\n" +
        "settings.gradle:\npluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\n" +
        "dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }\n" +
        "rootProject.name = \"NombreApp\"\ninclude ':app'\n" +
        "build.gradle (raíz):\nplugins {\n    id 'com.android.application' version '8.13.2' apply false\n    id 'org.jetbrains.kotlin.android' version '2.4.0' apply false\n}\n" +
        "gradle.properties:\nandroid.useAndroidX=true\norg.gradle.jvmargs=-Xmx3g -Dfile.encoding=UTF-8\n" +
        "app/build.gradle:\nplugins {\n    id 'com.android.application'\n    id 'org.jetbrains.kotlin.android'\n}\n" +
        "android {\n    namespace 'com.ejemplo.app'\n    compileSdk 36\n    defaultConfig { applicationId 'com.ejemplo.app'; minSdk 26; targetSdk 36; versionCode 1; versionName '1.0' }\n" +
        "    compileOptions { sourceCompatibility JavaVersion.VERSION_17; targetCompatibility JavaVersion.VERSION_17 }\n    kotlinOptions { jvmTarget = '17' }\n}\n" +
        "dependencies {\n    implementation 'androidx.core:core-ktx:1.12.0'\n    implementation 'androidx.appcompat:appcompat:1.6.1'\n    implementation 'com.google.android.material:material:1.11.0'\n" +
        "    implementation 'androidx.constraintlayout:constraintlayout:2.1.4'\n    implementation 'androidx.recyclerview:recyclerview:1.3.2'\n}\n" +
        "  Además: app/src/main/AndroidManifest.xml (la pantalla principal con android:exported=\"true\" y su intent-filter LAUNCHER), el Kotlin en app/src/main/java/<paquete>/ " +
        "(el mismo paquete del namespace), res/layout, res/values (strings, colors, themes) y el ícono como dibujo XML en res/drawable (no puedes crear PNG). " +
        "Con targetSdk 36 la app se dibuja debajo de las barras del sistema: deja ese margen con WindowInsets. " +
        "NO escribas gradlew, gradle-wrapper ni $WORKFLOW_PATH: la receta de compilación la agrega Cumulus (la primera vez, ponla en la lista de archivos como NUEVO)."

    private const val FIRST_STEPS =
        "   a) Entrar a github.com, crear una cuenta gratis si no tiene, tocar «+» → «New repository», ponerle un nombre, elegir «Private» y «Create repository».\n" +
            "   b) En Cumulus, bajar el .zip de esta entrega (la tarjeta entrega_N.zip → Descargar): queda en Descargas.\n" +
            "   c) En el repositorio: «uploading an existing file» (o «Add file» → «Upload files»), elegir ese .zip SIN descomprimirlo y tocar «Commit changes».\n" +
            "   d) «Add file» → «Create new file». En el nombre escribir $WORKFLOW_PATH (al poner cada / se crea la carpeta), pegar el contenido de la tarjeta build.yml " +
            "(tocarla → ⋮ → Copiar) y «Commit changes». Esto se hace una sola vez.\n" +
            "   e) Ir a «Actions»: la compilación «Compilar APK» parte sola. La receta abre el .zip y deja cada archivo en su carpeta. Demora unos minutos.\n" +
            "   f) Con el ✓ verde: tocarla, bajar hasta «Artifacts», descargar «app», abrir ese .zip e instalar el .apk (el teléfono pedirá permiso para instalar apps de ese origen).\n" +
            "   Explica también que, si prefiere hacerlo a mano o desde un computador, puede crear cada archivo con «Create new file» escribiendo su ruta completa."

    private const val UPDATE_STEPS =
        "   a) Bajar el .zip de esta entrega y subirlo a su repositorio con «Add file» → «Upload files» → «Commit changes», sin descomprimirlo: la receta reemplaza cada archivo en su carpeta. " +
            "O, archivo por archivo: entrar a su carpeta en GitHub, «Add file» → «Upload files» y subirlo con el MISMO nombre, sin «(1)».\n" +
            "   b) Si hay archivos para BORRAR: abrirlo en GitHub → «⋯» → «Delete file».\n" +
            "   c) «Actions» → esperar el ✓ verde → «Artifacts» → «app» → instalar el .apk encima del anterior (conserva sus datos)."

    private const val EXISTING_STEPS =
        "   a) Bajar cada archivo de su tarjeta y ponerlo en la MISMA carpeta de su proyecto, con el mismo nombre (sin «(1)»), reemplazando al anterior; los nuevos, en la carpeta indicada. " +
            "En GitHub: entrar a la carpeta → «Add file» → «Upload files» → «Commit changes»; un archivo en una carpeta que no existe, con «Create new file» escribiendo su ruta completa.\n" +
            "   b) Compilarlo como lo hace siempre. Si no sabe cómo, que lo diga y tú le explicas."

    private const val WEB_STEPS = "para usarla, bajar el .zip, descomprimirlo dejando los archivos juntos y abrir index.html; " +
        "para publicarla gratis, subir los archivos descomprimidos a un repositorio de GitHub y activar Settings → Pages (avísale que así queda pública)."

    /**
     * La receta de GitHub. Cualquier .zip que se suba a la raíz se abre y sus archivos quedan guardados en sus carpetas
     * (así también se puede desde un teléfono, que no sube carpetas). Lo de «.github» no se saca del .zip: GitHub no deja que una
     * receta cambie recetas.
     */
    val WORKFLOW = """
name: Compilar APK

on:
  push:
    branches: [ main, master ]
  workflow_dispatch:

permissions:
  contents: write

concurrency:
  group: compilar-@{{ github.ref }}
  cancel-in-progress: true

jobs:
  compilar:
    runs-on: ubuntu-latest
    timeout-minutes: 30
    steps:
      - uses: actions/checkout@v5

      - name: Poner los archivos del ZIP en sus carpetas
        run: |
          shopt -s nullglob
          zips=( *.zip )
          if [ "@{#zips[@]}" -gt 0 ]; then
            printf '%s\n' "@{zips[@]}" | sort -V | while IFS= read -r z; do
              echo "Abriendo @z"
              unzip -o -q "@z" -x '.github/*' < /dev/null
              rm -f -- "@z"
            done
            git config user.name "github-actions[bot]"
            git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
            git add -A
            git commit -q -m "Archivos del ZIP en sus carpetas" || true
            git push || echo "::warning::No pude guardar los archivos en el repositorio, pero se compila igual."
          fi

      - uses: actions/setup-java@v5
        with:
          distribution: temurin
          java-version: '17'

      # La misma firma de prueba siempre: asi una version nueva se instala encima de la anterior sin borrar los datos
      - name: Firma de prueba
        run: |
          mkdir -p "@HOME/.android"
          if [ ! -f firma-prueba.keystore ]; then
            keytool -genkeypair -keystore firma-prueba.keystore -storetype PKCS12 -storepass android -keypass android \
              -alias androiddebugkey -dname "CN=Android Debug,O=Android,C=US" -keyalg RSA -keysize 2048 -validity 10950
            git config user.name "github-actions[bot]"
            git config user.email "41898282+github-actions[bot]@users.noreply.github.com"
            git add -f firma-prueba.keystore
            git commit -q -m "Firma de prueba" && git push || echo "::warning::No pude guardar la firma de prueba."
          fi
          cp firma-prueba.keystore "@HOME/.android/debug.keystore"

      - name: Preparar Gradle
        run: |
          curl -fsSL --retry 3 -o /tmp/gradle.zip https://services.gradle.org/distributions/gradle-8.14.3-bin.zip
          unzip -q /tmp/gradle.zip -d /tmp

      - name: Compilar
        run: /tmp/gradle-8.14.3/bin/gradle assembleDebug --no-daemon --console=plain

      - uses: actions/upload-artifact@v6
        with:
          name: app
          path: app/build/outputs/apk/debug/*.apk
          if-no-files-found: error
""".trimStart('\n').replace('@' + "{", "$" + "{").replace("@z", "$" + "z").replace("@HOME", "$" + "HOME")

    /** Lo que revisar_proyecto y la revisión final le dicen a la IA. */
    fun reviewAsk(problems: List<String>): String =
        "(Revisión automática de Cumulus, no la escribió el usuario.) Antes de entregar encontré esto:\n" + problems.joinToString("\n") { "- $it" } +
            "\nCorrige con las herramientas lo que sea un error de verdad, sin cambiar nada más, y vuelve a escribir la respuesta completa de la entrega, con todos sus pasos. " +
            "No menciones esta revisión como si fuera del usuario."

    /** Todo lo que podría romper la compilación o la página, en un proyecto hecho por la nube (sin IA). */
    fun problems(files: List<ProjectCheck.SourceFile>): List<String> =
        (gaps(files) + runCatching { ProjectCheck.check(files).problems }.getOrDefault(emptyList())).distinct().take(15)

    /** Lo que le falta a un proyecto Android para compilar y abrir. */
    fun gaps(files: List<ProjectCheck.SourceFile>): List<String> {
        val paths = files.map { it.path }
        if (!isAndroid(paths)) return emptyList()
        val out = mutableListOf<String>()
        fun find(vararg p: String) = files.firstOrNull { it.path in p }
        if (find("settings.gradle", "settings.gradle.kts") == null) out += "Falta settings.gradle en la raíz."
        if (find("build.gradle", "build.gradle.kts") == null) out += "Falta build.gradle en la raíz."
        val app = find("app/build.gradle", "app/build.gradle.kts")
        if (app == null) out += "Falta app/build.gradle."
        if (find("gradle.properties")?.content?.contains(Regex("android\\.useAndroidX\\s*=\\s*true")) != true)
            out += "Falta gradle.properties con android.useAndroidX=true."
        val manifest = find("app/src/main/AndroidManifest.xml")
        if (manifest == null) out += "Falta app/src/main/AndroidManifest.xml."
        val namespace = app?.content?.let { Regex("namespace\\s*=?\\s*[\"']([\\w.]+)[\"']").find(it)?.groupValues?.get(1) }
        if (app != null && namespace == null) out += "app/build.gradle no tiene namespace."
        val man = manifest?.content?.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), " ").orEmpty()
        if (manifest != null) {
            if (!man.contains("android.intent.category.LAUNCHER")) out += "El AndroidManifest.xml no tiene una pantalla con intent-filter LAUNCHER: la app no aparecería en el teléfono."
            // (desde Android 12, una pantalla con intent-filter sin «exported» no compila)
            Regex("<activity\\b[^>]*?(?<!/)>(.*?)</activity>", RegexOption.DOT_MATCHES_ALL).findAll(man)
                .filter { it.groupValues[1].contains("<intent-filter") && !it.value.substringBefore('>').contains("android:exported") }
                .forEach { _ -> out += "En el AndroidManifest.xml, la pantalla con intent-filter necesita android:exported=\"true\"." }
        }
        val code = files.filter { ext(it.path) in setOf("kt", "java") }
        // «.MainActivity» en el manifiesto = namespace + .MainActivity: tiene que ser el paquete del archivo
        if (namespace != null) Regex("<activity\\b[^>]*?android:name=\"([^\"]+)\"", RegexOption.DOT_MATCHES_ALL).findAll(man).forEach { m ->
            val raw = m.groupValues[1]
            val full = if (raw.startsWith(".")) namespace + raw else if ('.' !in raw) "$namespace.$raw" else raw
            val cls = full.substringAfterLast('.')
            val f = code.firstOrNull { Regex("\\bclass\\s+$cls\\b").containsMatchIn(it.content) } ?: return@forEach
            val pkg = Regex("(?m)^\\s*package\\s+([\\w.]+)").find(f.content)?.groupValues?.get(1).orEmpty()
            if (pkg != full.substringBeforeLast('.', "")) out += "El AndroidManifest.xml busca $full, pero ${f.name} tiene «package $pkg»."
        }
        // Dibujos e íconos que se usan y no existen
        val xml = files.filter { ext(it.path) == "xml" }.joinToString("\n") { it.content.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), " ") }
        for (kind in listOf("drawable", "mipmap", "menu", "anim", "xml", "font")) {
            val have = paths.filter { Regex("/res/$kind(-[^/]+)?/").containsMatchIn(it) }.map { it.substringAfterLast('/').substringBeforeLast('.') }.toSet()
            val used = Regex("@$kind/(\\w+)").findAll(xml).map { it.groupValues[1] }.toSet()
            (used - have).takeIf { it.isNotEmpty() }?.let { miss -> out += "Se usan y no existen: " + miss.take(10).joinToString(", ") { "@$kind/$it" } + "." }
        }
        // El tema de la app
        val styles = Regex("<style\\s+name=\"([^\"]+)\"").findAll(xml).map { it.groupValues[1] }.toSet()
        val libs = listOf("Theme.AppCompat", "Theme.Material3", "Theme.MaterialComponents", "Theme.Design", "ThemeOverlay.")
        Regex("android:theme=\"@style/([^\"]+)\"").findAll(man).map { it.groupValues[1] }.distinct()
            .filter { t -> t !in styles && libs.none { t.startsWith(it) } }.forEach { out += "El tema @style/$it del AndroidManifest.xml no existe en res/values." }
        return out
    }
}
