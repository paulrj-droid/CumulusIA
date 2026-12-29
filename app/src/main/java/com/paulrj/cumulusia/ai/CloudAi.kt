package com.paulrj.cumulusia.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * ☁️ IA EN LA NUBE (con la clave de cada usuario).
 *
 * Un solo conector para varios servicios: casi todos hablan el mismo «idioma» (el de OpenAI: /chat/completions).
 * Claude (Anthropic) va con su conexión oficial (/v1/messages), que es la más completa.
 *
 * - La app le manda lo MISMO que al modelo del teléfono: instrucciones (modo, personalidad, avatar…), la conversación
 *   y tu mensaje (con los datos de internet si los hay). Así todo lo demás sigue funcionando igual.
 * - La clave se guarda CIFRADA en el teléfono (llave del sistema Android, que no sale del teléfono).
 * - Este archivo no toca el modelo del teléfono, ni NPU/GPU/CPU, ni las voces.
 */
object CloudAi {
    /** 🔁 (18-dic-2026) CLOUD_BUSY_RETRY: si el servicio responde «saturado / con problemas» (errores 500, 502, 503 o
     *  504, como el «503 high demand» de Gemini), se reintenta SOLO hasta 2 veces (esperando 2 y 4 s) antes de mostrar
     *  el error. Esos picos casi siempre duran segundos. false: se rinde al primer intento, como antes. */
    const val CLOUD_BUSY_RETRY = true
    /** 🙈 (18-dic-2026) CLOUD_HIDE_RAW: con esos errores (500-599) al usuario solo le sale una frase simple en primera
     *  persona, sin el texto técnico en inglés con llaves y comillas (ese queda en la Actividad de la IA).
     *  false: como antes (el nombre del servicio y el detalle técnico). */
    const val CLOUD_HIDE_RAW = true

    private const val PREFS = "CumulusCloudAi"

    /** El tipo de conexión de cada servicio. */
    enum class Kind { ANTHROPIC, OPENAI }

    /** Los servicios de la lista (el nombre no se traduce: es el nombre propio de cada uno). */
    enum class Provider(val key: String, val label: String, val baseUrl: String, val kind: Kind, val keyUrl: String) {
        CLAUDE("claude", "Claude", "https://api.anthropic.com/v1/", Kind.ANTHROPIC, "console.anthropic.com"),
        GEMINI("gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai/", Kind.OPENAI, "aistudio.google.com"),
        CHATGPT("chatgpt", "ChatGPT", "https://api.openai.com/v1/", Kind.OPENAI, "platform.openai.com"),
        OPENROUTER("openrouter", "OpenRouter", "https://openrouter.ai/api/v1/", Kind.OPENAI, "openrouter.ai"),
        GROQ("groq", "Groq", "https://api.groq.com/openai/v1/", Kind.OPENAI, "console.groq.com"),
        DEEPSEEK("deepseek", "DeepSeek", "https://api.deepseek.com/v1/", Kind.OPENAI, "platform.deepseek.com"),
        MISTRAL("mistral", "Mistral", "https://api.mistral.ai/v1/", Kind.OPENAI, "console.mistral.ai"),
        CUSTOM("custom", "Personalizado", "", Kind.OPENAI, "");

        companion object {
            fun of(key: String?): Provider = values().firstOrNull { it.key == key } ?: CLAUDE
        }
    }

    /** Un problema con la nube, explicado para el usuario (en español: la app lo muestra en tu idioma). */
    class CloudError(message: String) : Exception(message)
    /** 🔒 (892) Una dirección http:// (sin «s») no funciona: Android no la deja pasar porque tu clave viajaría a la vista. */
    const val HTTP_NOTICE = "La dirección del servicio debe empezar con https://. Con http:// la app no se conecta, porque no es una conexión segura."
    fun isPlainHttp(url: String): Boolean = url.trim().startsWith("http://", ignoreCase = true)

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    // La llamada en curso (⏹️ detener la corta al instante)
    @Volatile private var current: Call? = null
    @Volatile private var cancelled = false

    // ------------------------------------------------------------------ ajustes guardados
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean("enabled", false)
    fun setEnabled(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("enabled", on).apply() }

    fun provider(ctx: Context): Provider = Provider.of(prefs(ctx).getString("provider", Provider.CLAUDE.key))
    fun setProvider(ctx: Context, p: Provider) { prefs(ctx).edit().putString("provider", p.key).apply() }

    fun model(ctx: Context, p: Provider = provider(ctx)): String = prefs(ctx).getString("model_${p.key}", "").orEmpty()
    fun setModel(ctx: Context, p: Provider, model: String) { prefs(ctx).edit().putString("model_${p.key}", model.trim()).apply() }

    fun customUrl(ctx: Context): String = prefs(ctx).getString("custom_url", "").orEmpty()
    fun setCustomUrl(ctx: Context, url: String) { prefs(ctx).edit().putString("custom_url", url.trim()).apply() }

    // (la clave ya descifrada se recuerda mientras la app está abierta: se consulta varias veces por mensaje)
    private val keyCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun apiKey(ctx: Context, p: Provider = provider(ctx)): String {
        keyCache[p.key]?.let { return it }
        val k = prefs(ctx).getString("key_${p.key}", null)?.let { KeyVault.decrypt(it) }.orEmpty()
        keyCache[p.key] = k
        return k
    }

    fun setApiKey(ctx: Context, p: Provider, key: String) {
        val k = key.trim()
        keyCache[p.key] = k
        prefs(ctx).edit().apply {
            if (k.isEmpty()) remove("key_${p.key}") else putString("key_${p.key}", KeyVault.encrypt(k))
        }.apply()
    }

    /** true = ya aceptaste el aviso de que tus mensajes salen del teléfono. */
    fun privacyAccepted(ctx: Context): Boolean = prefs(ctx).getBoolean("privacy_ok", false)
    fun setPrivacyAccepted(ctx: Context) { prefs(ctx).edit().putBoolean("privacy_ok", true).apply() }

    /** La dirección del servicio (la de «Personalizado» la escribes tú). */
    fun baseUrl(ctx: Context, p: Provider = provider(ctx)): String {
        val raw = if (p == Provider.CUSTOM) customUrl(ctx) else p.baseUrl
        if (raw.isBlank()) return ""
        var u = raw.trim()
        // (si pegaste la dirección completa, se deja solo la base)
        u = u.replace(Regex("/chat/completions/?$"), "/")
        return if (u.endsWith("/")) u else "$u/"
    }

    /** ☁️ Lista para usar: interruptor encendido, con clave, modelo (y dirección en «Personalizado»). */
    fun isReady(ctx: Context): Boolean {
        if (!isEnabled(ctx)) return false
        val p = provider(ctx)
        if (model(ctx, p).isBlank()) return false
        if (p == Provider.CUSTOM) return baseUrl(ctx, p).startsWith("http")
        return apiKey(ctx, p).isNotBlank()
    }

    /** Qué se está usando (para la ventana de actividad): «Claude · claude-sonnet-5-5». */
    fun describe(ctx: Context): String {
        val p = provider(ctx)
        return "${p.label} · ${model(ctx, p).ifBlank { "?" }}"
    }

    /** 📶 ¿Hay conexión a internet ahora mismo? */
    fun hasNetwork(ctx: Context): Boolean = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    /** ⏹️ Corta la respuesta que está llegando. */
    fun cancel() {
        cancelled = true
        runCatching { current?.cancel() }
    }

    // ------------------------------------------------------------------ conversación
    /**
     * Le manda a la nube las instrucciones, la conversación (roles «user» / «assistant») y las fotos del último mensaje.
     * [onPartial] recibe lo que lleva escrito (texto completo hasta ahora) mientras llega.
     * Devuelve la respuesta completa. Si algo falla, lanza [CloudError] con el motivo explicado.
     */
    fun chat(
        ctx: Context,
        system: String,
        roles: List<String>,
        contents: List<String>,
        images: List<File> = emptyList(),
        maxTokens: Int = 4096,
        temperature: Float = 0.7f,
        finishCut: Boolean = false,                    // ✂️ (836) true: si llega cortada, se pide lo que faltó
        onNote: ((String, String) -> Unit)? = null,    // (avisos para la ventana de actividad)
        onPartial: ((String) -> Unit)? = null
    ): String {
        val p = provider(ctx)
        val model = model(ctx, p)
        val key = apiKey(ctx, p)
        val base = baseUrl(ctx, p)
        if (model.isBlank()) throw CloudError("Elige un modelo para ${p.label} en ☰ → IA en la nube.")
        if (p != Provider.CUSTOM && key.isBlank()) throw CloudError("Falta la clave (API key) de ${p.label} en ☰ → IA en la nube.")
        if (!base.startsWith("http")) throw CloudError("Falta la dirección del servicio en ☰ → IA en la nube.")
        if (isPlainHttp(base)) throw CloudError(HTTP_NOTICE)   // (892)
        cancelled = false
        val msgs = cleanTurns(roles, contents)
        if (msgs.isEmpty()) return ""
        val pics = images.mapNotNull { runCatching { imageForCloud(it) }.getOrNull() }
        fun ask(m: List<Pair<String, String>>, limit: Int, cb: ((String) -> Unit)?): String {
            lastEnd = END_OK
            return if (p.kind == Kind.ANTHROPIC)
                chatAnthropic(base, key, model, system, m, pics, limit, temperature, cb)
            else
                chatOpenAi(p, base, key, model, system, m, pics, limit, temperature, cb)
        }
        val first = ask(msgs, maxTokens, onPartial)
        if (!CLOUD_FINISH_CUT || !finishCut) return first
        return finishCutAnswer(first, msgs, maxTokens, onNote, onPartial, ::ask)
    }

    // ------------------------------------------------------------------ respuestas que llegan cortadas
    /**
     * ✂️☁️ (25-dic-2026, entrega 836) Si la nube llega a su límite de largo (los modelos que «piensan» gastan ahí parte
     * de ese límite) o se cae la señal a la mitad, la respuesta quedaba a medias y la app la daba por terminada.
     * Ahora se le pide que siga donde quedó (hasta 2 veces) y se une. false = como antes.
     */
    private const val CLOUD_FINISH_CUT = true
    private const val END_OK = 0
    private const val END_LENGTH = 1    // llegó al límite de largo
    private const val END_BROKEN = 2    // se cayó la conexión a la mitad
    @Volatile private var lastEnd = END_OK

    private fun finishCutAnswer(
        first: String, msgs: List<Pair<String, String>>, maxTokens: Int, onNote: ((String, String) -> Unit)?,
        onPartial: ((String) -> Unit)?, ask: (List<Pair<String, String>>, Int, ((String) -> Unit)?) -> String
    ): String {
        var text = first
        var tries = 0
        while (lastEnd != END_OK && tries < 2 && !cancelled) {
            tries++
            val why = if (lastEnd == END_LENGTH) "llegó al límite de largo" else "se cayó la conexión a la mitad"
            onNote?.invoke("✂️ La respuesta de la nube llegó cortada: pido lo que falta", "Motivo: $why · Llevaba ${text.length} letras")
            // (se vuelve al último espacio, o a la última línea si es código: así no se parte una palabra)
            val code = text.split("```").size % 2 == 0
            val at = if (code) text.lastIndexOf('\n') else text.indexOfLast { it.isWhitespace() }
            val head = if (at > 0) text.substring(0, at + 1) else text
            val turns = if (head.isBlank()) msgs else msgs + listOf(
                "assistant" to head.trimEnd(),
                "user" to "Tu respuesta anterior se cortó. Sigue exactamente desde donde quedó, sin saludar, sin repetir nada " +
                    "de lo ya escrito y sin comentar que se cortó. Quedó en: «${head.trimEnd().takeLast(80)}»")
            val more = try {
                ask(turns, maxOf(maxTokens, 4096)) { part -> onPartial?.invoke(joinCut(head, part, code)) }
            } catch (e: CloudError) {
                onNote?.invoke("✂️ No pude traer lo que faltaba", e.message.orEmpty())
                // (si no había llegado nada, se explica el motivo como siempre)
                if (text.isBlank()) throw e
                return text
            }
            if (more.isBlank()) return text
            text = joinCut(head, more, code)
        }
        return text
    }

    /** Une lo que ya había con lo que siguió (sin repetir el pedazo que a veces vuelve a escribir). */
    private fun joinCut(head: String, more: String, code: Boolean): String {
        if (head.isBlank()) return more
        var m = more
        if (code && m.trimStart().startsWith("```")) m = m.trimStart().substringAfter('\n', "")   // (vuelve a abrir el cuadro de código)
        if (!code) m = m.trimStart()
        val h = head.trimEnd()
        val max = minOf(h.length, m.trimStart().length, 300)
        for (n in max downTo 12) if (h.regionMatches(h.length - n, m.trimStart(), 0, n)) { m = m.trimStart().substring(n); break }
        return if (m.firstOrNull()?.let { it in ".,;:!?)" } == true || m.firstOrNull()?.isWhitespace() == true) h + m else head + m
    }

    /**
     * Ordena la conversación como la piden los servicios: empieza con el usuario, se van turnando
     * (dos seguidos del mismo se juntan) y sin mensajes vacíos.
     */
    private fun cleanTurns(roles: List<String>, contents: List<String>): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        for (i in roles.indices) {
            val text = contents.getOrNull(i)?.trim().orEmpty()
            if (text.isEmpty()) continue
            val role = if (roles[i] == "user") "user" else "assistant"
            if (out.isEmpty() && role != "user") continue
            if (out.isNotEmpty() && out.last().first == role) {
                out[out.size - 1] = role to (out.last().second + "\n\n" + text)
            } else out.add(role to text)
        }
        // (el último tiene que ser tuyo)
        while (out.isNotEmpty() && out.last().first != "user") out.removeAt(out.size - 1)
        return out
    }

    /** 🖼️ La foto achicada (lado mayor 1280 px, JPEG): sube rápido y gasta menos. */
    private fun imageForCloud(f: File): Pair<String, String>? {
        if (!f.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, bounds)
        val big = maxOf(bounds.outWidth, bounds.outHeight)
        if (big <= 0) return null
        var sample = 1
        while (big / (sample * 2) >= 1280) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scale = minOf(1f, 1280f / maxOf(bmp.width, bmp.height))
        val out = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1),
            (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
        val bytes = ByteArrayOutputStream().use { s -> out.compress(Bitmap.CompressFormat.JPEG, 85, s); s.toByteArray() }
        if (out !== bmp) out.recycle()
        bmp.recycle()
        return "image/jpeg" to Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    // ------------------------------------------------------------------ Claude (Anthropic)
    private fun chatAnthropic(
        base: String, key: String, model: String, system: String, msgs: List<Pair<String, String>>,
        pics: List<Pair<String, String>>, maxTokens: Int, temperature: Float, onPartial: ((String) -> Unit)?
    ): String {
        fun body(withTemp: Boolean) = JSONObject().apply {
            put("model", model)
            put("max_tokens", maxTokens)
            if (system.isNotBlank()) put("system", system)
            if (withTemp) put("temperature", temperature.coerceIn(0f, 1f).toDouble())
            put("stream", true)
            put("messages", JSONArray().apply {
                msgs.forEachIndexed { i, (role, text) ->
                    val last = i == msgs.size - 1
                    put(JSONObject().apply {
                        put("role", role)
                        if (last && pics.isNotEmpty()) {
                            put("content", JSONArray().apply {
                                pics.forEach { (mime, b64) ->
                                    put(JSONObject().put("type", "image").put("source",
                                        JSONObject().put("type", "base64").put("media_type", mime).put("data", b64)))
                                }
                                put(JSONObject().put("type", "text").put("text", text))
                            })
                        } else put("content", text)
                    })
                }
            })
        }
        fun request(b: JSONObject) = Request.Builder()
            .url(base + "messages")
            .addHeader("x-api-key", key)
            .addHeader("anthropic-version", "2023-06-01")
            .addHeader("content-type", "application/json")
            .post(b.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            stream(request(body(true)), Provider.CLAUDE, model, onPartial, ::anthropicDelta)
        } catch (e: RetryWithout) {
            stream(request(body(false)), Provider.CLAUDE, model, onPartial, ::anthropicDelta)
        }
    }

    private fun anthropicDelta(json: JSONObject): String? {
        if (json.optString("type") == "error") {
            throw CloudError("Claude: " + json.optJSONObject("error")?.optString("message").orEmpty().take(220))
        }
        if (json.optString("type") == "message_delta" &&
            json.optJSONObject("delta")?.optString("stop_reason") == "max_tokens") lastEnd = END_LENGTH   // ✂️ (836)
        if (json.optString("type") != "content_block_delta") return null
        val d = json.optJSONObject("delta") ?: return null
        return if (d.optString("type") == "text_delta") d.optString("text") else null
    }

    // ------------------------------------------------------------------ compatibles con OpenAI
    private fun chatOpenAi(
        p: Provider, base: String, key: String, model: String, system: String, msgs: List<Pair<String, String>>,
        pics: List<Pair<String, String>>, maxTokens: Int, temperature: Float, onPartial: ((String) -> Unit)?
    ): String {
        // (los modelos nuevos de OpenAI piden «max_completion_tokens»; los demás, «max_tokens»)
        fun body(withTemp: Boolean, newTokens: Boolean) = JSONObject().apply {
            put("model", model)
            put("stream", true)
            put(if (newTokens) "max_completion_tokens" else "max_tokens", maxTokens)
            if (withTemp) put("temperature", temperature.coerceIn(0f, 1.5f).toDouble())
            put("messages", JSONArray().apply {
                if (system.isNotBlank()) put(JSONObject().put("role", "system").put("content", system))
                msgs.forEachIndexed { i, (role, text) ->
                    val last = i == msgs.size - 1
                    put(JSONObject().apply {
                        put("role", role)
                        if (last && pics.isNotEmpty()) {
                            put("content", JSONArray().apply {
                                put(JSONObject().put("type", "text").put("text", text))
                                pics.forEach { (mime, b64) ->
                                    put(JSONObject().put("type", "image_url")
                                        .put("image_url", JSONObject().put("url", "data:$mime;base64,$b64")))
                                }
                            })
                        } else put("content", text)
                    })
                }
            })
        }
        fun request(b: JSONObject) = Request.Builder()
            .url(base + "chat/completions")
            .apply { if (key.isNotBlank()) addHeader("Authorization", "Bearer $key") }
            .apply {
                if (p == Provider.OPENROUTER) {
                    addHeader("HTTP-Referer", "https://cumulusia.app")
                    addHeader("X-Title", "Cumulus")
                }
            }
            .addHeader("Content-Type", "application/json")
            .post(b.toString().toRequestBody("application/json".toMediaType()))
            .build()
        var withTemp = true
        var newTokens = p == Provider.CHATGPT
        // (hasta 2 reintentos: sin temperatura y/o con el otro nombre del límite de palabras)
        repeat(2) {
            try {
                return stream(request(body(withTemp, newTokens)), p, model, onPartial, ::openAiDelta)
            } catch (e: RetryWithout) {
                if (e.what == "temperature") withTemp = false else newTokens = !newTokens
            }
        }
        return stream(request(body(withTemp, newTokens)), p, model, onPartial, ::openAiDelta)
    }

    private fun openAiDelta(json: JSONObject): String? {
        json.optJSONObject("error")?.let { throw CloudError(it.optString("message").take(220)) }
        val ch = json.optJSONArray("choices")?.optJSONObject(0) ?: return null
        if (ch.optString("finish_reason").lowercase() in setOf("length", "max_tokens")) lastEnd = END_LENGTH   // ✂️ (836)
        val d = ch.optJSONObject("delta") ?: return null
        if (d.isNull("content")) return null
        return d.optString("content")
    }

    // ------------------------------------------------------------------ lectura de la respuesta en vivo
    /** El servicio rechazó un ajuste («temperature» o el nombre del límite de palabras): se reintenta sin él. */
    private class RetryWithout(val what: String) : Exception(what)

    private fun stream(
        req: Request, p: Provider, model: String, onPartial: ((String) -> Unit)?, delta: (JSONObject) -> String?
    ): String {
        // 🔁 (CLOUD_BUSY_RETRY) «saturado»: hasta 2 reintentos solos, esperando 2 y 4 s
        var attempt = 0
        while (true) {
            try { return streamOnce(req, p, model, onPartial, delta) }
            catch (e: BusyRetry) {
                attempt++
                if (!CLOUD_BUSY_RETRY || cancelled || attempt > 2) throw CloudError(e.msg)
                android.util.Log.w("CloudAi", "☁️ ${p.label} saturado (${e.code}): reintento $attempt de 2")
                try { Thread.sleep(2000L * attempt) } catch (_: InterruptedException) { throw CloudError(e.msg) }
                if (cancelled) throw CloudError(e.msg)
            }
        }
    }

    /** Error «saturado» (500-599) antes de que llegara nada: se puede reintentar. */
    private class BusyRetry(val code: Int, val msg: String) : Exception(msg)

    private fun streamOnce(
        req: Request, p: Provider, model: String, onPartial: ((String) -> Unit)?, delta: (JSONObject) -> String?
    ): String {
        val call = http.newCall(req)
        current = call
        val sb = StringBuilder()
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val raw = runCatching { resp.body?.string() }.getOrNull().orEmpty()
                    val detail = errorDetail(raw)
                    if (resp.code in 500..599) {
                        android.util.Log.w("CloudAi", "☁️ ${p.label} ${resp.code}: $detail")
                        throw BusyRetry(resp.code, friendly(resp.code, detail, p, model))
                    }
                    if (resp.code == 400) {
                        val low = detail.lowercase()
                        if (low.contains("temperature")) throw RetryWithout("temperature")
                        if (low.contains("max_tokens") || low.contains("max_completion_tokens")) throw RetryWithout("tokens")
                    }
                    throw CloudError(friendly(resp.code, detail, p, model))
                }
                val src = resp.body?.source() ?: throw CloudError("${p.label} no mandó respuesta.")
                var lastPush = 0L
                while (!cancelled) {
                    val line = src.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty()) continue
                    if (data == "[DONE]") break
                    val json = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    val piece = delta(json) ?: continue
                    if (piece.isEmpty()) continue
                    sb.append(piece)
                    val now = System.currentTimeMillis()
                    if (onPartial != null && now - lastPush > 100) { lastPush = now; runCatching { onPartial(sb.toString()) } }
                }
            }
        } catch (e: CloudError) {
            throw e
        } catch (e: RetryWithout) {
            throw e
        } catch (e: BusyRetry) {
            throw e
        } catch (t: Throwable) {
            if (cancelled) return sb.toString()
            if (sb.isNotEmpty()) lastEnd = END_BROKEN   // ✂️ (836)
            if (sb.isNotEmpty()) return sb.toString()   // (se cortó a la mitad: se entrega lo que alcanzó a llegar)
            throw CloudError(
                if (t is java.net.UnknownHostException || t is java.net.ConnectException)
                    "No pude conectarme con ${p.label}: revisa tu conexión a internet."
                else if (t is java.net.SocketTimeoutException)
                    "${p.label} tardó demasiado en responder. Inténtalo de nuevo."
                else "No pude hablar con ${p.label}: ${t.message ?: t.javaClass.simpleName}"
            )
        } finally {
            if (current === call) current = null
        }
        onPartial?.let { cb -> runCatching { cb(sb.toString()) } }
        return sb.toString()
    }

    private fun errorDetail(raw: String): String = runCatching {
        val j = JSONObject(raw)
        val e = j.opt("error")
        when (e) {
            is JSONObject -> e.optString("message").ifBlank { e.toString() }
            is String -> e
            else -> j.optString("message").ifBlank { raw }
        }
    }.getOrDefault(raw).trim().take(220)

    /** El error explicado en simple (en español: la app lo traduce a tu idioma). */
    private fun friendly(code: Int, detail: String, p: Provider, model: String): String {
        val why = when (code) {
            401, 403 -> "La clave (API key) de ${p.label} no es válida o no tiene permiso."
            402 -> "Tu cuenta de ${p.label} no tiene saldo."
            404 -> "${p.label} no encontró el modelo «$model» (o la dirección del servicio no es correcta)."
            408, 504 -> "${p.label} tardó demasiado en responder. Inténtalo de nuevo."
            413 -> "El mensaje (o la foto) es demasiado grande para ${p.label}."
            429 -> "Llegaste al límite de uso de ${p.label} (o se acabó el saldo). Espera un rato o revisa tu plan."
            in 500..599 -> if (CLOUD_HIDE_RAW) "Ahora mismo tengo mucha demanda en la nube. Inténtalo de nuevo en un momento."
                else "${p.label} está con problemas en este momento. Inténtalo en un rato."
            else -> "${p.label} respondió con un error ($code)."
        }
        if (CLOUD_HIDE_RAW && code in 500..599) return why   // (el detalle técnico queda en el registro)
        return if (detail.isBlank()) why else "$why\n($detail)"
    }

    // ------------------------------------------------------------------ modelos disponibles
    /** 📋 Los modelos que tu clave puede usar (para elegir uno de la lista). */
    fun listModels(ctx: Context, p: Provider, key: String, customUrl: String = ""): List<String> {
        val base = if (p == Provider.CUSTOM) {
            var u = customUrl.trim().replace(Regex("/chat/completions/?$"), "/")
            if (!u.endsWith("/")) u += "/"
            u
        } else p.baseUrl
        if (!base.startsWith("http")) throw CloudError("Escribe primero la dirección del servicio.")
        if (isPlainHttp(base)) throw CloudError(HTTP_NOTICE)   // (892)
        val req = Request.Builder()
            .url(base + if (p.kind == Kind.ANTHROPIC) "models?limit=100" else "models")
            .apply {
                if (p.kind == Kind.ANTHROPIC) {
                    addHeader("x-api-key", key.trim()); addHeader("anthropic-version", "2023-06-01")
                } else if (key.isNotBlank()) addHeader("Authorization", "Bearer ${key.trim()}")
            }
            .get().build()
        val raw = try {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw CloudError(friendly(resp.code, errorDetail(body), p, "?"))
                body
            }
        } catch (e: CloudError) { throw e } catch (t: Throwable) {
            throw CloudError("No pude conectarme con ${p.label}: revisa tu conexión a internet.")
        }
        val arr = runCatching { JSONObject(raw).optJSONArray("data") }.getOrNull()
            ?: runCatching { JSONArray(raw) }.getOrNull() ?: JSONArray()
        val skip = Regex("(?i)(embed|whisper|tts|dall-e|moderation|transcribe|realtime|audio|image|imagen|veo|aqa|guard|rerank|ocr)")
        val ids = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i)
            (o?.optString("id") ?: arr.optString(i)).takeIf { !it.isNullOrBlank() }?.removePrefix("models/")
        }.filter { !skip.containsMatchIn(it) }.distinct()
        // ChatGPT: solo los de conversación
        val chatOnly = if (p == Provider.CHATGPT) ids.filter { Regex("^(gpt|o\\d|chatgpt)", RegexOption.IGNORE_CASE).containsMatchIn(it) } else ids
        return chatOnly.sortedWith(compareBy({ !it.contains(":free") }, { it.lowercase() }))
    }

    // ------------------------------------------------------------------ 🔐 clave cifrada
    /** Cifra la clave con una llave del sistema Android (AndroidKeyStore): la llave nunca sale del teléfono. */
    // ------------------------------------------------------------------ 🛠️ (26-dic-2026, entrega 863) herramientas (solo la nube)
    /** Una herramienta que la nube puede pedir: [run] recibe lo que pidió y devuelve el texto del resultado. */
    class CloudTool(val name: String, val description: String, val params: JSONObject, val exec: (JSONObject) -> String)

    /** Último borrador de correo que la nube redactó con una herramienta («para», «asunto» y «cuerpo», en líneas). */
    @Volatile var lastEmailDraft: String = ""

    /** 🧩 (866) Carpeta de trabajo (copia del archivo o del .zip descomprimido; el original no se toca). null = no hay. */
    @Volatile var workRoot: File? = null

    /** 🧩 (866) Rutas (dentro de la carpeta) de los archivos que la nube cambió. */
    val workChangedFiles = mutableSetOf<String>()

    /** 🧩 (878) Chat donde se adjuntó el archivo de trabajo: en otros chats no se usa. */
    @Volatile var workChatId: String = ""

    /** 📄 (878) Nombre del Word / PDF cuyo texto se está trabajando ("" = no es un documento). */
    @Volatile var workDocName: String = ""

    /** 🧩 (878) Archivos cambiados en ESTE pedido (para no volver a ofrecer lo de antes). */
    val turnChanged = mutableSetOf<String>()

    /** 🧩 (879) Archivos CREADOS en este pedido, y el último (para seguir escribiéndolo por partes). */
    val turnMade = mutableSetOf<String>()
    @Volatile var lastMade: String = ""

    /** 🔬 (913) Cómo estaba cada archivo antes de ESTE pedido (null = no existía): para contar qué cambió y no romper nada. */
    val turnOriginal = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** 🧩 (879) true: la carpeta de trabajo la armó la nube creando archivos (no viene de un adjunto). */
    @Volatile var workOwn = false

    /** ✂️ (878) true: se acabaron los pasos antes de terminar. */
    @Volatile var ranOut = false

    /** 🧩 (866) Cambios hechos, en orden («ruta: línea N»). */
    val workChanges = mutableListOf<String>()

    /** 📦 (866) .zip con los archivos cambiados, si fueron varios (para descargar o compartir). */
    @Volatile var lastOutputZip: File? = null

    /** 📤 (864) Lo último que la nube creó con una herramienta: (título, texto, nombre de archivo). */
    @Volatile var lastOutput: Triple<String, String, String>? = null

    /**
     * 🛠️ Pedido con herramientas, sin streaming: la nube decide si usa una herramienta, la app la ejecuta y
     * le devuelve el resultado, y la nube responde. Solo para la nube; la IA local no pasa por aquí.
     */
    fun chatWithTools(ctx: Context, system: String, roles: List<String>, contents: List<String>, tools: List<CloudTool>, maxTurns: Int = 4,
                      images: List<File> = emptyList()): String {   // (912) images: la captura del error va con las herramientas
        val p = provider(ctx)
        val model = model(ctx, p)
        val key = apiKey(ctx, p)
        val base = baseUrl(ctx, p)
        if (model.isBlank()) throw CloudError("Elige un modelo para ${p.label} en ☰ → IA en la nube.")
        if (p != Provider.CUSTOM && key.isBlank()) throw CloudError("Falta la clave (API key) de ${p.label} en ☰ → IA en la nube.")
        if (!base.startsWith("http")) throw CloudError("Falta la dirección del servicio en ☰ → IA en la nube.")
        if (isPlainHttp(base)) throw CloudError(HTTP_NOTICE)   // (892)
        cancelled = false
        ranOut = false
        val turns = cleanTurns(roles, contents)
        if (turns.isEmpty()) return ""
        val pics = images.mapNotNull { runCatching { imageForCloud(it) }.getOrNull() }   // (912)
        return try {
            if (p.kind == Kind.ANTHROPIC) toolsAnthropic(p, base, key, model, system, turns, tools, maxTurns, pics)
            else toolsOpenAi(p, base, key, model, system, turns, tools, maxTurns, pics)
        } catch (t: Throwable) {
            if (cancelled) "" else throw t   // ⏹️ (878) detenido: no es un error
        }
    }

    /** ✂️ (878) El modelo no acepta una respuesta tan larga: se pide con menos. */
    private class TooLong : Exception()

    /** Pedidos con herramientas: llegan de una vez, así que se espera más por las respuestas largas. */
    private val toolHttp by lazy { http.newBuilder().readTimeout(600, TimeUnit.SECONDS).build() }

    private const val CUT_TOOL = "Esta herramienta llegó CORTADA por lo larga y no se ejecutó. Mándala en partes más chicas: " +
        "en crear_documento o crear_codigo, primero una parte y después las siguientes con continuar=true; " +
        "en reemplazar_en_archivo, cambia tramos más cortos."
    private const val GO_ON = "Tu respuesta llegó cortada. Sigue exactamente donde quedaste, sin repetir nada."
    private const val NO_MORE_STEPS = "\n\n⚠️ No alcancé a terminar todos los pasos. Escribe «sí, sigue» para continuar."

    /** 🔁 (913) En un trabajo largo, un «saturado» del servicio no bota todo lo hecho: espera y sigue (hasta 3 veces). */
    private fun postJson(p: Provider, model: String, req: Request): JSONObject {
        var tries = 0
        while (true) {
            try { return postOnce(p, model, req) }
            catch (e: Busy) {
                if (!CLOUD_BUSY_RETRY || ++tries > 3 || cancelled) throw CloudError(e.message.orEmpty())
                val until = System.currentTimeMillis() + 6_000L * tries * tries
                while (System.currentTimeMillis() < until && !cancelled) Thread.sleep(250)
            }
        }
    }
    private class Busy(message: String) : Exception(message)

    private fun postOnce(p: Provider, model: String, req: Request): JSONObject {
        val call = toolHttp.newCall(req)
        current = call   // ⏹️ (878) así «detener» también corta este pedido
        try {
            if (cancelled) call.cancel()
            return call.execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val detail = errorDetail(raw)
                    if (resp.code == 400 && detail.lowercase().contains("max_tokens")) throw TooLong()
                    if (resp.code in 500..599) throw Busy(friendly(resp.code, detail, p, model))   // (913)
                    throw CloudError(friendly(resp.code, detail, p, model))
                }
                JSONObject(raw)
            }
        } finally {
            if (current === call) current = null
        }
    }

    // ------------------------------------------------------------------ 🔬 (913) trabajos largos
    private const val KEEP_CHARS = 320_000   // letras de conversación antes de sacar lo ya usado (≈90.000 tokens: cabe en casi todos)
    private const val KEEP_LAST = 8          // los últimos mensajes van siempre completos

    /** Saca de la conversación lo que ya se leyó o ya quedó escrito: con decenas de pasos, si no, no cabe (y se cobra cada vez). */
    private fun slim(messages: JSONArray) {
        if (messages.toString().length < KEEP_CHARS) return
        fun args(o: JSONObject) = listOf("codigo", "texto", "viejo", "nuevo").forEach { k ->
            if (o.optString(k).length > 1500) o.put(k, BigCode.WRITTEN)
        }
        for (i in 0 until messages.length() - KEEP_LAST) {
            val m = messages.optJSONObject(i) ?: continue
            if (m.optString("role") == "tool" && m.optString("content").length > 1500)
                m.put("content", m.optString("content").take(200) + "\n" + BigCode.SEEN)
            m.optJSONArray("content")?.let { parts ->
                for (k in 0 until parts.length()) {
                    val b = parts.optJSONObject(k) ?: continue
                    if (b.optString("type") == "tool_result" && b.optString("content").length > 1500)
                        b.put("content", b.optString("content").take(200) + "\n" + BigCode.SEEN)
                    if (b.optString("type") == "tool_use") b.optJSONObject("input")?.let { args(it) }
                }
            }
            m.optJSONArray("tool_calls")?.let { calls ->
                for (k in 0 until calls.length()) {
                    val fn = calls.optJSONObject(k)?.optJSONObject("function") ?: continue
                    if (fn.optString("arguments").length > 1500)
                        runCatching { JSONObject(fn.optString("arguments")).also { args(it) } }.getOrNull()?.let { fn.put("arguments", it.toString()) }
                }
            }
        }
    }

    /** 💵 Claude cobra mucho menos por lo que ya leyó si se marca hasta dónde se repite: se marca el último bloque de cada vuelta. */
    private fun markCache(messages: JSONArray) {
        for (i in 0 until messages.length()) {
            val parts = messages.optJSONObject(i)?.optJSONArray("content") ?: continue
            for (k in 0 until parts.length()) {
                val b = parts.optJSONObject(k) ?: continue
                b.remove("cache_control")
                if (i == messages.length() - 1 && k == parts.length() - 1 && b.optString("type") in setOf("tool_result", "text"))
                    b.put("cache_control", JSONObject().put("type", "ephemeral"))
            }
        }
    }

    private fun runTool(tools: List<CloudTool>, name: String, input: JSONObject?): String {
        if (cancelled) return "Detenido por el usuario."
        val t = tools.firstOrNull { it.name == name } ?: return "Herramienta no disponible: $name"
        return runCatching { t.exec(input ?: JSONObject()) }.getOrElse { "Error: ${it.message ?: "fallo"}" }
    }

    private fun toolsAnthropic(
        p: Provider, base: String, key: String, model: String, system: String,
        turns: List<Pair<String, String>>, tools: List<CloudTool>, maxTurns: Int, pics: List<Pair<String, String>> = emptyList()
    ): String {
        val messages = JSONArray()
        turns.forEachIndexed { i, (role, text) ->
            // 📷 (912) las fotos van con el último mensaje
            val content: Any = if (i < turns.size - 1 || pics.isEmpty()) text else JSONArray().apply {
                pics.forEach { (mime, b64) ->
                    put(JSONObject().put("type", "image").put("source", JSONObject().put("type", "base64").put("media_type", mime).put("data", b64)))
                }
                put(JSONObject().put("type", "text").put("text", text))
            }
            messages.put(JSONObject().put("role", role).put("content", content))
        }
        val defs = JSONArray().apply {
            tools.forEach { put(JSONObject().put("name", it.name).put("description", it.description).put("input_schema", it.params)) }
        }
        val done = StringBuilder()   // ✂️ (878) trozos de una respuesta que llegó cortada
        var preamble = ""
        var limit = 16_384   // (913) (antes 8192: unas 700 líneas por vuelta)
        var turn = 0
        while (turn < maxTurns) {
            if (cancelled) return done.toString()
            slim(messages); markCache(messages)   // 🔬 (913)
            val body = JSONObject().put("model", model).put("max_tokens", limit).put("messages", messages)
            if (defs.length() > 0) body.put("tools", defs)   // (867) sin herramientas, no se manda la lista
            if (system.isNotBlank()) body.put("system", JSONArray().put(JSONObject().put("type", "text").put("text", system)
                .put("cache_control", JSONObject().put("type", "ephemeral"))))
            val req = Request.Builder()
                .url(base + "messages")
                .addHeader("x-api-key", key)
                .addHeader("anthropic-version", "2023-06-01")
                .addHeader("content-type", "application/json")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            val resp = try {
                postJson(p, model, req)
            } catch (e: TooLong) {
                if (limit <= 4096) throw CloudError("El modelo «$model» no aceptó el largo de la respuesta.")
                limit = if (limit > 8192) 8192 else 4096
                continue
            }
            turn++
            val content = resp.optJSONArray("content") ?: JSONArray()
            val cut = resp.optString("stop_reason") == "max_tokens"
            if (content.length() == 0) break
            messages.put(JSONObject().put("role", "assistant").put("content", content))
            val text = StringBuilder()
            val results = JSONArray()
            for (i in 0 until content.length()) {
                val b = content.getJSONObject(i)
                when (b.optString("type")) {
                    "text" -> text.append(b.optString("text"))
                    "tool_use" -> {
                        val result = JSONObject().put("type", "tool_result").put("tool_use_id", b.optString("id"))
                        // si se cortó, la incompleta es la última: no se ejecuta
                        if (cut && i == content.length() - 1) result.put("content", CUT_TOOL).put("is_error", true)
                        else result.put("content", runTool(tools, b.optString("name"), b.optJSONObject("input")))
                        results.put(result)
                    }
                }
            }
            if (cancelled) return done.toString()
            if (results.length() == 0) {
                done.append(text)
                if (!cut) return done.toString().ifBlank { preamble }
                messages.put(JSONObject().put("role", "user").put("content", GO_ON))
            } else {
                if (text.isNotBlank()) preamble = text.toString()
                messages.put(JSONObject().put("role", "user").put("content", results))
            }
        }
        if (turn < maxTurns) return done.toString().ifBlank { preamble }
        ranOut = true
        return done.toString().ifBlank { preamble } + NO_MORE_STEPS
    }

    private fun toolsOpenAi(
        p: Provider, base: String, key: String, model: String, system: String,
        turns: List<Pair<String, String>>, tools: List<CloudTool>, maxTurns: Int, pics: List<Pair<String, String>> = emptyList()
    ): String {
        val messages = JSONArray()
        if (system.isNotBlank()) messages.put(JSONObject().put("role", "system").put("content", system))
        turns.forEachIndexed { i, (role, text) ->
            val content: Any = if (i < turns.size - 1 || pics.isEmpty()) text else JSONArray().apply {   // 📷 (912)
                put(JSONObject().put("type", "text").put("text", text))
                pics.forEach { (mime, b64) ->
                    put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:$mime;base64,$b64")))
                }
            }
            messages.put(JSONObject().put("role", role).put("content", content))
        }
        val defs = JSONArray().apply {
            tools.forEach {
                put(JSONObject().put("type", "function").put("function",
                    JSONObject().put("name", it.name).put("description", it.description).put("parameters", it.params)))
            }
        }
        val done = StringBuilder()   // ✂️ (878) trozos de una respuesta que llegó cortada
        var preamble = ""
        var turn = 0
        while (turn < maxTurns) {
            if (cancelled) return done.toString()
            slim(messages)   // 🔬 (913)
            val body = JSONObject().put("model", model).put("messages", messages)
            if (defs.length() > 0) body.put("tools", defs)   // (867) sin herramientas, no se manda la lista
            val req = Request.Builder()
                .url(base + "chat/completions")
                .apply { if (key.isNotBlank()) addHeader("Authorization", "Bearer $key") }
                .apply {
                    if (p == Provider.OPENROUTER) {
                        addHeader("HTTP-Referer", "https://cumulusia.app")
                        addHeader("X-Title", "Cumulus")
                    }
                }
                .addHeader("Content-Type", "application/json")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
            val choice = postJson(p, model, req).getJSONArray("choices").getJSONObject(0)
            turn++
            val msg = choice.getJSONObject("message")
            val cut = choice.optString("finish_reason") == "length"
            val text = if (msg.isNull("content")) "" else msg.optString("content")
            val calls = msg.optJSONArray("tool_calls")
            if (calls == null || calls.length() == 0) {
                messages.put(msg)
                done.append(text)
                if (!cut || text.isEmpty()) return done.toString().ifBlank { preamble }
                messages.put(JSONObject().put("role", "user").put("content", GO_ON))
                continue
            }
            if (text.isNotBlank()) preamble = text
            val results = mutableListOf<JSONObject>()
            for (i in 0 until calls.length()) {
                val call = calls.getJSONObject(i)
                val fn = call.getJSONObject("function")
                val args = runCatching { JSONObject(fn.optString("arguments").ifBlank { "{}" }) }.getOrNull()
                val result = if (args == null || (cut && i == calls.length() - 1)) {
                    fn.put("arguments", "{}")   // cortada: no se ejecuta ni se devuelve a medias
                    CUT_TOOL
                } else runTool(tools, fn.optString("name"), args)
                results.add(JSONObject().put("role", "tool").put("tool_call_id", call.optString("id")).put("content", result))
            }
            messages.put(msg)
            results.forEach { messages.put(it) }
        }
        ranOut = true
        return done.toString().ifBlank { preamble } + NO_MORE_STEPS
    }

    private object KeyVault {
        private const val ALIAS = "cumulus_cloud_ai_key"

        private fun secretKey(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            gen.init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            return gen.generateKey()
        }

        fun encrypt(plain: String): String {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, secretKey())
            val iv = c.iv
            val enc = c.doFinal(plain.toByteArray(Charsets.UTF_8))
            return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(enc, Base64.NO_WRAP)
        }

        fun decrypt(stored: String): String? = runCatching {
            val (ivB64, encB64) = stored.split(":", limit = 2)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP)))
            String(c.doFinal(Base64.decode(encB64, Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrNull()
    }
}
