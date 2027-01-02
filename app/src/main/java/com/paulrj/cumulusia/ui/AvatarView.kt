package com.paulrj.cumulusia.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * 🗣️ Lo que la voz de la IA está haciendo, para que el avatar mueva la boca:
 *  - speaking: la IA está hablando (la boca se mueve).
 *  - listening: te está escuchando (los anillos cambian de color).
 *  - push(level): cuánto suena la voz en este momento (0..1). La voz descargada (.onnx) lo manda con el volumen real;
 *    la voz de Android avisa al empezar cada palabra (pulse). Si no llega nada, la boca sigue un ritmo de sílabas.
 */
object AvatarVoice {
    @Volatile var speaking = false
    @Volatile var listening = false
    @Volatile var level = 0f
    @Volatile var levelAt = 0L
    /** 👂 (27-nov-2026) Última vez que el micrófono oyó TU voz (no la de la IA): el avatar te escucha y reacciona. */
    @Volatile var userTalkAt = 0L
    /** 🙋 (27-nov-2026) Última vez que se entendieron PALABRAS tuyas (el ruido no cuenta): para saber si están callados. */
    @Volatile var userWordsAt = 0L
    /** De dónde sale el movimiento de la boca: 0 = ritmo de sílabas, 1 = volumen real (voz descargada), 2 = aviso por palabra (voz de Android). */
    @Volatile var source = 0
    /** La pantalla de chat dice si la IA está hablando / escuchando (así no hay que tocar cada lugar donde cambia). */
    @Volatile var speakingSource: (() -> Boolean)? = null
    @Volatile var listeningSource: (() -> Boolean)? = null

    fun isSpeaking(): Boolean = speaking || (runCatching { speakingSource?.invoke() }.getOrNull() ?: false)
    fun isListening(): Boolean = listening || (runCatching { listeningSource?.invoke() }.getOrNull() ?: false)

    // (la voz descargada escribe el audio un poquito antes de que suene: cada nivel se guarda con la hora en que va a sonar)
    private val lvAt = LongArray(64); private val lv = FloatArray(64); private var lvN = 0

    fun push(l: Float) = pushAt(l, SystemClock.uptimeMillis())
    fun pulse() = push(0.85f)

    /**
     * 👄 (voz de Android) Hasta cuándo suena la palabra que está diciendo. Después la boca se CIERRA hasta la palabra
     * siguiente: así en las pausas («Hola, soy Pablo. … Estoy aquí…») la boca también hace la pausa, siguiendo la voz.
     */
    @Volatile var wordUntil = 0L
    /** Empieza una palabra de [chars] letras; [pauseAfter] = después viene una coma, un punto, «?», «!»… (pausa). */
    fun pulseWord(chars: Int, pauseAfter: Boolean) {
        val now = SystemClock.uptimeMillis()
        pushAt(0.85f, now)
        // (~75 ms por letra a la velocidad normal; sin pausa después, un poquito más para unir con la palabra siguiente)
        wordUntil = now + (chars * 75L + (if (pauseAfter) 0L else 140L)).coerceIn(160L, 1100L)
    }

    @Synchronized fun pushAt(l: Float, at: Long) {
        val i = lvN % 64; lvAt[i] = at; lv[i] = l.coerceIn(0f, 1f); lvN++
    }

    /** Pasa al nivel «actual» el último que ya debería estar sonando. */
    @Synchronized fun tick(now: Long) {
        // (promedio de lo que sonó en los últimos ~120 ms: así la boca no tirita con cada pedacito de audio)
        var bestAt = -1L; var sum = 0f; var n = 0
        val from = maxOf(0, lvN - 64)
        for (k in from until lvN) {
            val i = k % 64
            if (lvAt[i] <= now && lvAt[i] > now - 120) { sum += lv[i]; n++ }
            if (lvAt[i] <= now && lvAt[i] > bestAt) bestAt = lvAt[i]
        }
        if (bestAt > 0) { level = if (n > 0) sum / n else 0f; levelAt = bestAt }
    }

    @Synchronized fun clear() { lvN = 0; level = 0f; levelAt = 0L }
}

/**
 * 🎭 Gestos del avatar (24): seis familias de emoción, cada una en 4 intensidades (de suave a fuerte).
 * Cada gesto mueve: cejas (lado de la nariz / lado de afuera), párpados (abiertos o entrecerrados), párpado de abajo,
 * comisuras de la boca (sonrisa / tristeza), ancho y apertura de la boca, dientes, arrugas de la frente y de la nariz.
 */
/**
 * 💥🔊 «Sonido de poder»: un sonido PROPIO (creado aquí en el código, sin archivos ni derechos de nadie) cuando el aura
 * explota al enojarse: un estruendo grave que sube, con zumbido eléctrico y chispazos, y se apaga junto con la explosión
 * (~1,6 s). Suena solo si el interruptor «Sonido de poder» está prendido y el avatar tiene aura; nunca mientras la IA habla.
 */
/**
 * ✨ (22-nov-2026) Interruptores de «Efectos especiales» (Ajustes) para el avatar PERSONALIZADO:
 * [aura] = el aura de energía detrás · [hair] = el cabello que se mueve como llamas. Prendidos por defecto.
 * (antes se apagaban solos si la foto era de una persona real; ahora los elige el usuario)
 */
object AvatarEffects {
    @Volatile var aura = true
    @Volatile var hair = true
    /** 🦷 (2-dic-2026) «Boca por dentro negra» (Efectos especiales, solo avatares personalizados): true = al abrir la
     *  boca el interior y los dientes se ven NEGROS (personajes sin dientes blancos) · false = dientes blancos. */
    @Volatile var darkMouth = false
    /** 👁️ (3-dic-2026) «Movimiento de ojos» (Efectos especiales, solo avatares personalizados): true = el iris mira a los
     *  lados (te sigue, mira alrededor) · false = los ojos quedan quietos, tal cual la imagen original del personaje
     *  (igual sigue parpadeando). */
    @Volatile var eyeMove = true
    /** ✨ (9-dic-2026) «Puntos y corona del fondo» (Efectos especiales, todos los avatares): true = puntitos que flotan y la
     *  corona (líneas circulares con puntos que giran) · false = fondo liso, sin ellos. */
    @Volatile var bgDots = true
    /** 👀 (14-dic-2026) «Mirada curiosa» (Efectos especiales, todos los avatares): true = de vez en cuando, por su cuenta,
     *  gira la cara y mira a su alrededor (a un lado, arriba, abajo) y vuelve · false = solo mira cuando corresponde. */
    @Volatile var curiousLook = true
    /** 🧊 (2-dic-2026) «Relieve 3D (2.5D)» (Efectos especiales, solo avatares personalizados): al girar, cada parte de la
     *  imagen se corre según su profundidad (calculada una vez por la IA de profundidad) → se ve con volumen. */
    @Volatile var depth3d = false
    /** 🎨 (23-nov-2026) color del aura: dorada (como siempre), azul, roja, celeste, morada, rosada, lila o blanca */
    @Volatile var auraColor: String = "gold"
    /** ⚡🔥 (23-nov-2026) efecto del aura (uno a la vez, del color elegido): "" = ninguno · "lightning" = relámpago ·
     *  "flash" = destello (prende y apaga) · "pulse" = latente (como latidos de un corazón) · "fire" = de fuego */
    @Volatile var auraFx: String = ""
    /** 🖥️ (23-nov-2026) Frecuencia del avatar: 60 = «Avatar estándar a 60 Hz» (por defecto: menos batería y calor)
     *  · 120 = «Avatar adaptable a 120 Hz» (se dibuja en cada refresco de la pantalla, como antes). */
    @Volatile var maxFps: Int = 60
    /** 🤓 (27-nov-2026) Avatar de Cumulus: 1 = «Avatar 1 (tradicional)» (por defecto) · 2 = «Avatar 2 (intelectual)».
     *  Vale cuando no hay una imagen propia de avatar puesta. */
    @Volatile var style: Int = 1
    /** 😴 (23-nov-2026) La última vez que tocaste la pantalla (para el modo descanso del avatar). */
    @Volatile var touchAt: Long = 0L
    /** 👁️ La pantalla de chat dice si la visión (cámara) está prendida: mientras lo esté, el avatar no descansa. */
    @Volatile var visionSource: (() -> Boolean)? = null
    /** 🖥️ (23-nov-2026) Avisa a la pantalla de chat cuando el avatar cambia de ritmo (30 en descanso · 60/120 activo),
     *  para pedirle al teléfono esos mismos Hz. */
    @Volatile var onFpsChange: ((Int) -> Unit)? = null

    /** El color (RGB) de cada aura. */
    fun rgb(key: String): Int = when (key) {
        "blue" -> android.graphics.Color.rgb(61, 107, 255)
        "red" -> android.graphics.Color.rgb(255, 40, 60)
        "cyan" -> android.graphics.Color.rgb(64, 200, 255)
        "purple" -> android.graphics.Color.rgb(150, 60, 255)
        "pink" -> android.graphics.Color.rgb(255, 90, 170)
        "lilac" -> android.graphics.Color.rgb(200, 160, 255)
        "white" -> android.graphics.Color.rgb(255, 255, 255)
        else -> android.graphics.Color.rgb(255, 214, 90)   // dorada
    }
}

object PowerSound {
    @Volatile var enabled = true
    private const val RATE = 22050
    private val pcm: ShortArray by lazy { build() }
    private var track: android.media.AudioTrack? = null

    private fun build(): ShortArray {
        val n = (RATE * 1.6f).toInt()
        val out = ShortArray(n)
        val rnd = java.util.Random(7)
        var lp = 0.0; var lp2 = 0.0; var crack = 0.0; var ph = 0.0; var ph2 = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val env = if (t < 0.10) t / 0.10 else Math.exp(-(t - 0.10) * 2.4)
            // estruendo grave que sube de tono al explotar
            val f = 48.0 + 46.0 * Math.min(t, 0.35) / 0.35
            ph += 2 * Math.PI * f / RATE
            val low = Math.sin(ph) * 0.55 + Math.sin(ph * 2.01) * 0.18
            // ruido de «viento de poder» (filtrado)
            val nz = rnd.nextDouble() * 2 - 1
            lp += (nz - lp) * 0.06; lp2 += (lp - lp2) * 0.25
            // zumbido eléctrico (vibra rápido)
            ph2 += 2 * Math.PI * (180.0 + 25.0 * Math.sin(2 * Math.PI * 32.0 * t)) / RATE
            val hum = Math.sin(ph2) * 0.10 * (0.5 + 0.5 * Math.sin(2 * Math.PI * 9.0 * t))
            // chispazos
            if (rnd.nextDouble() < 0.0035 * env) crack = if (rnd.nextBoolean()) 0.8 else -0.8
            crack *= 0.82
            val v = (low + lp2 * 2.6 + hum + crack * 0.45) * env * 0.85
            out[i] = (v.coerceIn(-1.0, 1.0) * 32000).toInt().toShort()
        }
        return out
    }

    /** Suena una vez (en segundo plano). [strong] = furia: un poco más fuerte. */
    fun play(strong: Boolean) {
        if (!enabled || AvatarVoice.speaking) return
        Thread {
            runCatching {
                val data = pcm
                track?.let { runCatching { it.stop(); it.release() } }
                val t = android.media.AudioTrack.Builder()
                    .setAudioAttributes(android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_GAME)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(android.media.AudioFormat.Builder()
                        .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
                    .setBufferSizeInBytes(data.size * 2)
                    .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                    .build()
                t.write(data, 0, data.size)
                t.setVolume(if (strong) 1.0f else 0.8f)
                t.play()
                track = t
            }
        }.start()
    }
}

/**
 * 🔊 (23-nov-2026) Sonidos PROPIOS para cuando el aura explota al enojarse (creados aquí en el código, sin archivos ni
 * derechos de nadie), cada uno con su interruptor en Efectos especiales (apagados por defecto). Suenan junto con el
 * «Sonido de poder» si también está prendido; nunca mientras la IA habla. Se reproducen igual que el Sonido de poder.
 */
private object EffectSoundPlayer {
    const val RATE = 22050

    /** Deja el sonido a buen volumen (el punto más fuerte al 92%). */
    fun toPcm(v: DoubleArray): ShortArray {
        var pk = 1e-9
        for (x in v) pk = Math.max(pk, Math.abs(x))
        return ShortArray(v.size) { i -> (v[i] / pk * 0.92 * 32000).toInt().coerceIn(-32767, 32767).toShort() }
    }

    fun play(data: ShortArray, strong: Boolean, old: android.media.AudioTrack?): android.media.AudioTrack? {
        old?.let { runCatching { it.stop(); it.release() } }
        return runCatching {
            val t = android.media.AudioTrack.Builder()
                .setAudioAttributes(android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_GAME)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(android.media.AudioFormat.Builder()
                    .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(data.size * 2)
                .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                .build()
            t.write(data, 0, data.size)
            t.setVolume(if (strong) 1.0f else 0.8f)
            t.play()
            t
        }.getOrNull()
    }
}

/** ⛈️ «Sonido de trueno»: un chasquido fuerte (el rayo) y después un trueno grave que retumba y se aleja (~2,8 s). */
object ThunderSound {
    @Volatile var enabled = false
    private val pcm: ShortArray by lazy { build() }
    private var track: android.media.AudioTrack? = null

    private fun build(): ShortArray {
        val rate = EffectSoundPlayer.RATE
        val n = (rate * 2.8).toInt()
        val out = DoubleArray(n)
        val r = java.util.Random(11)
        var lp = 0.0; var lp2 = 0.0; var lp3 = 0.0; var hpPrev = 0.0; var hp = 0.0
        var roll = 0.0; var rollT = 0.0; var crk = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / rate
            val nz = r.nextDouble() * 2 - 1
            // ⚡ el chasquido del rayo (agudo, muy corto) y un segundo chasquido
            hp = 0.6 * (hp + nz - hpPrev); hpPrev = nz
            var crackEnv = if (t > 0.004) Math.exp(-t * 18.0) else t / 0.004
            if (t > 0.12) crackEnv += 0.6 * Math.exp(-(t - 0.12) * 22.0)
            val crack = hp * crackEnv * 0.9
            // 🌩️ el retumbar: ruido grave que sube y baja (rueda) y se va apagando
            lp += (nz - lp) * 0.08; lp2 += (lp - lp2) * 0.08; lp3 += (lp2 - lp3) * 0.12
            if (t >= rollT) { rollT = t + 0.12 + r.nextDouble() * 0.35; roll = 0.45 + r.nextDouble() * 0.55 }
            crk += (roll - crk) * 0.0012
            val env = Math.min(1.0, t / 0.06) * Math.exp(-t * 0.85)
            val rumble = lp3 * 26 * crk * env + lp * 2.0 * env * Math.exp(-t * 3)
            out[i] = crack + rumble
        }
        return EffectSoundPlayer.toPcm(out)
    }

    /** Suena una vez (en segundo plano). [strong] = furia: un poco más fuerte. */
    fun play(strong: Boolean) {
        if (!enabled || AvatarVoice.speaking) return
        Thread { runCatching { track = EffectSoundPlayer.play(pcm, strong, track) } }.start()
    }
}

/** ⚡ «Sonido de electricidad»: zumbido eléctrico con chisporroteo y chispazos (~1,5 s). */
object ElectricSound {
    @Volatile var enabled = false
    private val pcm: ShortArray by lazy { build() }
    private var track: android.media.AudioTrack? = null

    private fun build(): ShortArray {
        val rate = EffectSoundPlayer.RATE
        val n = (rate * 1.5).toInt()
        val out = DoubleArray(n)
        val r = java.util.Random(5)
        var ph = 0.0; var hp = 0.0; var hpPrev = 0.0
        var gate = 0.0; var gateT = 0.0; var spark = 0.0; var sparkLen = 0
        for (i in 0 until n) {
            val t = i.toDouble() / rate
            val env = Math.min(1.0, t / 0.03) * (if (t < 0.9) 1.0 else Math.exp(-(t - 0.9) * 6))
            // zumbido (vibra como un cable con corriente)
            val f = 110 + 8 * Math.sin(2 * Math.PI * 7 * t)
            ph += 2 * Math.PI * f / rate
            val s = Math.sin(ph)
            val buzz = (if (s > 0) 1.0 else -1.0) * 0.18 + Math.sin(ph * 3) * 0.10 + Math.sin(ph * 5) * 0.06
            // chisporroteo (agudo, se prende y apaga al azar)
            val nz = r.nextDouble() * 2 - 1
            hp = 0.85 * (hp + nz - hpPrev); hpPrev = nz
            if (t >= gateT) { gateT = t + 0.01 + r.nextDouble() * 0.06; val g = r.nextDouble(); gate = g * g }
            val sizzle = hp * 0.35 * gate
            // chispazos
            if (sparkLen <= 0 && r.nextDouble() < 0.0025) { sparkLen = (rate * (0.004 + r.nextDouble() * 0.012)).toInt(); spark = 0.9 + r.nextDouble() * 0.6 }
            var sp = 0.0
            if (sparkLen > 0) { sp = nz * spark; sparkLen--; spark *= 0.995 }
            out[i] = (buzz * (0.6 + 0.4 * gate) + sizzle + sp * 0.7) * env
        }
        return EffectSoundPlayer.toPcm(out)
    }

    /** Suena una vez (en segundo plano). [strong] = furia: un poco más fuerte. */
    fun play(strong: Boolean) {
        if (!enabled || AvatarVoice.speaking) return
        Thread { runCatching { track = EffectSoundPlayer.play(pcm, strong, track) } }.start()
    }
}

/**
 * 😉 GESTOS A PEDIDO (20-nov-2026), por voz o por escrito, en los 14 idiomas (además de sus gestos propios), igual que
 * «mira arriba»: «guíñame» / «cierra un ojo» (cierra un ojo 1 s y lo abre solo), «cierra los ojos», «sonríeme»,
 * «dame / regálame una risa» o «ríete», «levanta las cejas» (las dos) y «levanta una ceja» (una arriba, la otra abajo).
 */
object AvatarGesture {
    @Volatile var winkUntil = 0L; @Volatile var winkSide = 1      // (1 = ojo de la derecha de la pantalla, −1 izquierda, 0 los dos)
    @Volatile var browUntil = 0L; @Volatile var browOne = false   // (false = las dos cejas arriba; true = una arriba y la otra abajo)
    @Volatile var browSide = 1
    /** 👋 (27-nov-2026) Avatar 2: hasta cuándo levanta el brazo y te saluda con la mano. */
    @Volatile var waveUntil = 0L
    /** 😤 (27-nov-2026) Hasta cuándo pone la pose «orgullosa» (brazos cruzados, ojos cerrados, cara de lado y mentón
     *  arriba): después de decir que no sabe algo, o de negarse a responderle a alguien que no es su usuario. */
    @Volatile var proudUntil = 0L
    private var flip = 1
    // 🔁 (20-nov-2026) el gesto se repite cuando la IA empieza a responder («¡Listo! 😉»): antes lo hacía solo al
    //    pedírselo y, como la respuesta llega unos segundos después, parecía que no lo había hecho
    @Volatile private var lastKind = 0; @Volatile private var lastAt = 0L; @Volatile private var replayed = true

    private fun remember(kind: Int) { lastKind = kind; lastAt = SystemClock.uptimeMillis(); replayed = false }

    /** Lo llama la voz al empezar a responder: repite el gesto que le pediste (una vez). */
    fun replay() {
        val now = SystemClock.uptimeMillis()
        if (replayed || now - lastAt > 60_000L) return
        replayed = true
        when (lastKind) {
            1 -> winkUntil = now + 1000L                       // guiño (el mismo ojo)
            2 -> { winkSide = 0; winkUntil = now + 1000L }      // los dos ojos
            3 -> browUntil = now + 2000L                        // cejas
        }
    }

    private fun fold(t: String) = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
    private fun rx(s: String) = Regex("(?<![\\p{L}])($s)(?![\\p{L}])")

    // (20-nov-2026: también como se escribe rápido o lo entiende el micrófono: «giñame», «sierra un ojo», «cierra me un ojo»)
    private val WINK = rx("g(u)?ina( ?me| ?le)?|g(u)?ino|g(u)?inar|g(u)?inate|[cs]ierra( ?me)? (un|1) ojo|[cs]ierrame (un|1) ojo|[cs]ierra el ojo|" +
        "[cs]ierra un solo ojo|wink( at me)?|close one eye|" +
        "pisca(r)?( o olho| um olho)?|piscadinha|feche um olho|clin d['’]oeil|ferme un oeil|zwinker\\p{L}*|schlie(ss|ß) ein auge|" +
        "occhiolino|chiudi un occhio|kedip\\p{L}*|tutup satu mata|nhay mat|nham mot mat|подмигни\\p{L}*|закрои один глаз")
    private val WINK_RAW = Regex("眨眼|眨个眼|眨個眼|闭一只眼|閉一隻眼|ウインク|ウィンク|片目を閉じ|윙크|한쪽 눈.*감|ขยิบตา|หลับตาข้างเดียว|غمز|اغمز")
    private val CLOSE_BOTH = rx("[cs]ierra( ?me)? (los|tus) (dos |2 )?ojos|[cs]ierrame los ojos|[cs]ierra los dos|close (your|both) eyes|fecha os olhos|ferme les yeux|" +
        "schlie(ss|ß) die augen|chiudi gli occhi|tutup mata(mu)?|nham mat|закрои глаза")
    private val CLOSE_BOTH_RAW = Regex("闭上眼|閉上眼|目を閉じ|눈을 감|눈 감아|หลับตา(?!ข้าง)|أغمض عينيك|اغمض عينيك")
    private val LAUGH = rx("riete|rie te|rieme|reite|(da ?me|regala ?me|haz ?me|tirate|echate|regalanos) una (risa|risita|carcajada)|una risita|una carcajada|carcajada|" +
        "laugh( for me)?|give me a laugh|ria pra mim|da uma risada|risada|rigole|ris un peu|lach mal|lachen|ridi|fatti una risata|" +
        "tertawa\\p{L}*|ketawa\\p{L}*|cuoi lon|cuoi to|засмеися|посмеися|рассмеися")
    private val LAUGH_RAW = Regex("笑一笑|大笑|哈哈笑|笑って|爆笑|웃어|หัวเราะ|اضحك")
    private val SMILE = rx("sonrie( ?me| ?le)?|sonreir|sonriete|(da ?me|regala ?me|haz ?me|regalanos) una sonrisa|una sonrisa|una sonrisita|smile( at me| for me)?|sorria|sorri pra mim|" +
        "souris[- ]moi|fais[- ]moi un sourire|un sourire|lachel\\p{L}*|lachle|sorridi|sorrisino|senyum\\p{L}*|cuoi (len|di|voi toi)|cuoi|улыбни\\p{L}*")
    private val SMILE_RAW = Regex("微笑|笑一个|笑一個|ほほえ|微笑ん|笑顔|미소|ยิ้ม|ابتسم")
    private val BROW_WORD = rx("[cs]ejas?|[cs]ejitas?|eyebrows?|brows?|sobrancelhas?|sourcils?|augenbrauen?|sopraccigli[oa]|alis|nhuong may|nhuong mot ben may|бров\\p{L}*")
    private val BROW_RAW = Regex("眉|눈썹|คิ้ว|حاجب")
    private val RAISE = rx("levanta|levanta ?me|levantar|sube|sube ?me|subir|alza|alzar|arquea|mueve|raise|lift|levante|leve|hebe?|alza|solleva|angkat|nhuong|подними|поднять")
    private val RAISE_RAW = Regex("挑|扬|揚|抬|上げ|올려|เลิก|ارفع")
    private val ONE = rx("una|1|one|uma|un|eine|uno|satu|mot|одну|una sola|solo una")
    private val ONE_RAW = Regex("一边|一邊|一下眉|片眉|한쪽|ข้างเดียว|واحد")

    // 👋 (27-nov-2026) Saludos y despedidas en los 14 idiomas: el avatar 2 te saluda con la mano (no cambia nada más)
    private val GREET = rx("hola|holi|holis|buenas|buen dia|buenos dias|buenas tardes|buenas noches|saludos|saluda( ?me| ?nos)?|chao|chau|adios|nos vemos|hasta luego|" +
        "hi|hello|hey|good (morning|afternoon|evening)|bye|goodbye|wave( at me)?|ola|oi|bom dia|boa tarde|boa noite|tchau|bonjour|salut|bonsoir|coucou|au revoir|" +
        "hallo|guten (morgen|tag|abend)|tschuss|servus|ciao|buongiorno|buonasera|salve|arrivederci|halo|hai|selamat (pagi|siang|sore|malam)|sampai jumpa|" +
        "xin chao|tam biet|привет\\p{L}*|здравству\\p{L}*|добр\\p{L}* (утро|день|вечер)|пока")
    private val GREET_RAW = Regex("你好|您好|嗨|早上好|晚上好|再见|再見|こんにちは|こんばんは|おはよう|さようなら|やあ|안녕|สวัสดี|ลาก่อน|مرحبا|السلام عليكم|أهلا|اهلا|مع السلامة")

    /** Lee lo que dijiste o escribiste: si pide un gesto, lo hace y devuelve true. */
    fun fromUser(text: String): Boolean {
        val t = fold(text); val r = text.lowercase()
        val now = SystemClock.uptimeMillis()
        if (GREET.containsMatchIn(t) || GREET_RAW.containsMatchIn(r)) waveUntil = now + 3000L   // 👋 (avatar 2)
        // 🤨 cejas (una o las dos)
        if ((BROW_WORD.containsMatchIn(t) || BROW_RAW.containsMatchIn(r)) && (RAISE.containsMatchIn(t) || RAISE_RAW.containsMatchIn(r))) {
            browOne = ONE.containsMatchIn(t) || ONE_RAW.containsMatchIn(r)
            flip = -flip; browSide = flip
            browUntil = now + 2000L
            remember(3)
            return true
        }
        // 😌 cerrar los dos ojos (1 s)
        if (CLOSE_BOTH.containsMatchIn(t) || CLOSE_BOTH_RAW.containsMatchIn(r)) { winkSide = 0; winkUntil = now + 1000L; remember(2); return true }
        // 😉 guiño: un ojo 1 s y lo abre solo
        if (WINK.containsMatchIn(t) || WINK_RAW.containsMatchIn(r)) { flip = -flip; winkSide = flip; winkUntil = now + 1000L; remember(1); return true }
        // 😂 risa / 🙂 sonrisa
        // (se mantiene también mientras te responde, como cuando reacciona a tu mensaje)
        if (LAUGH.containsMatchIn(t) || LAUGH_RAW.containsMatchIn(r)) { AvatarMood.holdForUser(AvatarMood.LAUGHTER); return true }
        if (SMILE.containsMatchIn(t) || SMILE_RAW.containsMatchIn(r)) { AvatarMood.holdForUser(AvatarMood.JOY); return true }
        return false
    }
}

/**
 * 🎵 (14-dic-2026) BAILE: el botón 🎵 (voz a voz con avatar) lo enciende. El avatar mueve la cabeza al ritmo:
 * el micrófono (que ya está encendido) oye la música y [feed] marca los golpes fuertes (el bombo); de ahí sale el
 * compás. Si no se oye ritmo claro, baila a ~110 golpes por minuto. Los tiempos son de SystemClock.uptimeMillis().
 */
object AvatarDance {
    @Volatile var active = false
    @Volatile var startedAt = 0L
    @Volatile var lastBeat = 0L
    @Volatile var periodMs = 545L
    /** 🔇 (14-dic-2026) Última vez que se oyó música (volumen sobre [MUSIC_DB]). Sin música ~2,5 s: deja de bailar
     *  aunque el botón 🎵 siga encendido; cuando vuelve la música, vuelve a bailar solo. */
    @Volatile var heardAt = 0L
    /** Volumen (rmsdB del micrófono) desde el que se considera que suena música. El silencio da ~-2 a 2. */
    const val MUSIC_DB = 3f
    const val SILENCE_MS = 2500L
    /** 🎶 (14-dic-2026) Última vez que se reconoció MÚSICA DE VERDAD: 3 golpes seguidos a ritmo parejo (una voz o un
     *  ruido no hacen eso). Recién ahí el avatar dice «¡Oh, buena música!». */
    @Volatile var musicSureAt = 0L
    private var regularBeats = 0
    private var avg = 0f

    /** 🎶🔒 (14-dic-2026) MÚSICA «AMARRADA»: una vez reconocida la música, sigue en modo baile mientras siga sonando
     *  (volumen de música), aunque la canción tenga partes sin golpes parejos. Recién la da por apagada después de
     *  [SILENCE_MS] de silencio MEDIDO: el rato en que el micrófono no mide (mientras el avatar habla o mientras el
     *  micrófono se reinicia) no cuenta como silencio. Antes pedía golpes parejos cada 4 s y, si la canción cambiaba
     *  de ritmo o el avatar hablaba, creía que la habías apagado («¿Por qué apagaste la música?») y escuchaba la
     *  letra como si le hablaras. MUSIC_LATCH = false: como antes. */
    const val MUSIC_LATCH = true
    @Volatile var latched = false
    @Volatile var quietMs = 0L

    /** ⏱️ (14-dic-2026) PARA RÁPIDO CUANDO APAGAS LA MÚSICA. Antes esperaba 2,5 s con el volumen bajo 3 (y si en tu
     *  pieza hay un poco de ruido, el volumen nunca bajaba de 3 y seguía bailando «pegado»). Ahora compara con el
     *  volumen que tenía ESA canción: la da por apagada si
     *    • el volumen queda bajo el de la canción (menos 2,5) durante [STOP_LOW_MS], o
     *    • pasan [STOP_BEATLESS_MS] sin un solo golpe fuerte (el ruido de la pieza no hace golpes).
     *  (el rato en que el micrófono no mide —mientras el avatar habla— sigue sin contar)
     *  MUSIC_FAST_STOP = false: como en la 668 (2,5 s bajo 3). */
    const val MUSIC_FAST_STOP = true
    /** ⚡ (14-dic-2026) REACCIÓN EN ~1 SEGUNDO: se da cuenta mucho antes de que apagaste la música.
     *  MUSIC_STOP_QUICK = false: los tiempos de la 678/679 (1,3 s · 2,6 s · 2,5 s). */
    const val MUSIC_STOP_QUICK = true
    val STOP_LOW_MS = if (MUSIC_STOP_QUICK) 700L else 1300L
    val STOP_BEATLESS_MS = if (MUSIC_STOP_QUICK) 1800L else 2600L
    @Volatile var musicLevel = 0f
    @Volatile var stopThr = 0f
    @Volatile var lowMs = 0L
    @Volatile var beatlessMs = 0L
    /** 🎙️ (14-dic-2026) Si el micrófono deja de mandar el volumen (se pausa o se reinicia) más de [NO_FEED_MS] —sin
     *  que el avatar esté hablando—, no hay cómo saber si sigue la música: se da por apagada (antes se quedaba
     *  «pegado» bailando hasta que el micrófono volvía a medir). La revisa MainActivity cada medio segundo. */
    // (690: 1,5 s era muy poco: el micrófono se reinicia entre frases de la letra y parecía que apagabas la música)
    val NO_FEED_MS = if (PHONE_MUSIC) 3000L else if (MUSIC_STOP_QUICK) 1500L else 2500L

    /** 📱 (15-dic-2026) MÚSICA DEL MISMO TELÉFONO. Si la música suena en el teléfono (YouTube, Spotify, etc.), Android
     *  dice al instante si está tocando o no: con eso Emo empieza a bailar y para de inmediato, sin adivinar por el
     *  micrófono (el micrófono del reconocedor de voz «borra» el sonido del propio teléfono para escucharte mejor, por
     *  eso medía mal la música y Emo se iba y volvía del escenario). Si la música viene de otro aparato (parlante,
     *  tele), sigue usando el micrófono como antes. PHONE_MUSIC = false: solo el micrófono (como en la 683). */
    const val PHONE_MUSIC = true
    @Volatile var phoneMusicOn = false
    fun phoneMusic(now: Long, playing: Boolean) {
        if (!PHONE_MUSIC || !active) return
        if (playing) {
            if (!phoneMusicOn) { phoneMusicOn = true; ev("📱 el teléfono está tocando música") }
            if (!latched) {
                latched = true; latchCount++
                if (DANCE_BY_SONG && lostAt > 0L && now - lostAt > 6000L) { songStyle = -1; songStyleWhy = "" }
                ev("🎶 música del teléfono → modo baile")
            }
            musicSureAt = now; heardAt = now; quietMs = 0L; lowMs = 0L; beatlessMs = 0L; lastFeedAt = now
        } else if (phoneMusicOn) {
            phoneMusicOn = false
            if (latched) { latched = false; lostCount++; lostAt = now; ev("📱 el teléfono dejó de tocar música → modo conversación") }
        }
    }

    /** ⚡ (14-dic-2026) EMPIEZA A BAILAR EN 1 A 2 SEGUNDOS:
     *    • reconoce la música con 2 golpes parejos seguidos (antes 3: unos 2 a 3 s), y
     *    • si REANUDAS la canción (ya conoce su volumen): basta ~0,9 s sonando a ese volumen con 2 golpes.
     *  MUSIC_START_QUICK = false: como antes (3 golpes parejos). */
    const val MUSIC_START_QUICK = true

    /** 🎧 (14-dic-2026) BAILA SEGÚN LA CANCIÓN. El micrófono solo entrega el volumen (no el sonido completo), así que
     *  el estilo se adivina de dos formas:
     *    • por la LETRA que el reconocedor de voz alcanza a entender (palabras de miedo → zombi; de reguetón →
     *      reguetón; palabras en coreano → k-pop), y
     *    • si no entiende la letra, por el RITMO (golpes por minuto): ~85-105 → reguetón · ~115-140 → k-pop ·
     *      lo demás → pop.
     *  El estilo queda para toda la canción (si la música para más de 6 s, se cuenta como canción nueva).
     *  DANCE_BY_SONG = false: cambia de estilo cada 16 golpes, como en la 682. */
    const val DANCE_BY_SONG = true
    @Volatile var songStyle = -1        // -1 = no se sabe · 0 pop · 1 zombi · 2 reguetón · 3 k-pop
    @Volatile var songStyleWhy = ""
    @Volatile var styleNow = ""
    @Volatile var lostAt = 0L
    /** 🕺 (16-dic-2026) EMO_MJ_STYLE: si en la letra se entiende «Michael Jackson» (como lo escriba), baila el estilo
     *  MICHAEL JACKSON (pasos suyos: Billie Jean, moonwalk de lado, Beat It y la pose en puntas). «Thriller» y las
     *  palabras de miedo siguen dando el zombi (y el zombi no se cambia a este estilo en la misma canción).
     *  false: «Michael Jackson» da el zombi, como en la 712. */
    private const val EMO_MJ_STYLE = true
    private val KW_MJ = listOf("michael jackson", "maikel jackson", "maicol jackson", "maikol jackson", "michel jackson",
        "mikel jackson", "jackson", "yakson", "jakson",
        // (los coros de sus canciones más conocidas, porque «Jackson» casi nunca sale en la letra)
        "billie jean", "billy jean", "bili yin", "beat it", "bit it", "smooth criminal", "annie are you ok",
        "annie are you okay", "black or white", "moonwalk", "remember the time", "dont stop til you get enough",
        "man in the mirror", "they dont care about us", "wanna be startin somethin", "mama se mama sa")
    /** 🧟 (16-dic-2026) EMO_THRILLER_WORDS: el reconocedor está en español y «Thriller» lo puede escribir de otra forma
     *  («tráiler», «driller», «trila»…), así que también valen esas formas (y el nombre de Michael Jackson si
     *  EMO_MJ_STYLE = false). false: solo la lista de antes. */
    private const val EMO_THRILLER_WORDS = true
    private val KW_THRILLER_EXTRA = listOf("trailer", "trailers", "driller", "thrill", "thrillers", "trila", "trilla", "triler",
        "thriler", "srila") +
        (if (EMO_MJ_STYLE) emptyList() else KW_MJ)
    private val KW_SCARY = (if (EMO_THRILLER_WORDS) KW_THRILLER_EXTRA else emptyList()) + listOf("thriller", "triller", "triler", "zombi", "zombie", "zombies", "monstruo", "monstruos", "monster", "monsters",
        "halloween", "miedo", "terror", "horror", "fantasma", "fantasmas", "ghost", "ghosts", "vampiro", "vampire", "bruja",
        "brujas", "witch", "calavera", "muertos", "dead", "scream", "grito", "diablo", "demonio", "demon", "creepy",
        "spooky", "scary", "pesadilla", "nightmare", "tumba", "cementerio", "sangre", "blood", "momia", "mummy")
    private val KW_REGGAETON = listOf("perreo", "perrear", "perreame", "reggaeton", "regueton", "dembow", "mami", "papi",
        "bichota", "bellaco", "bellaca", "bellaquear", "sandunga", "gata", "gasolina", "duro", "hasta abajo", "baby girl")
    private val KW_KPOP = listOf("kpop", "k pop", "oppa", "saranghae", "saranghe", "annyeong", "aigoo", "unnie", "hyung",
        "noona", "jagiya", "daebak")
    /** Lo que el reconocedor entendió de la letra mientras suena la música (no va a la IA). */
    fun hearLyrics(text: String) {
        if (!DANCE_BY_SONG || !active || text.isBlank()) return
        val t0 = java.text.Normalizer.normalize(text.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        val t = if (EMO_MJ_STYLE) t0.replace("'", "").replace("’", "") else t0   // («don't» = «dont»)
        fun hit(list: List<String>): String? = list.firstOrNull { Regex("(?<![a-z])" + Regex.escape(it) + "(?![a-z])").containsMatchIn(t) }
        val st: Int; val w: String
        val a = hit(KW_SCARY); val b = hit(KW_REGGAETON); val k = hit(KW_KPOP)
        val mj = if (EMO_MJ_STYLE) hit(KW_MJ) else null
        when {
            a != null -> { st = 1; w = a }
            mj != null -> { if (songStyle == 1) return; st = 4; w = mj }   // 🕺 (el zombi de Thriller se queda)
            k != null -> { st = 3; w = k }
            b != null -> { st = 2; w = b }
            else -> return
        }
        if (songStyle == st) return
        songStyle = st; songStyleWhy = "por la letra: «$w»"
        ev("🎧 estilo " + styleName(st) + " (por la letra: «" + w + "»)")
    }
    fun styleName(st: Int): String = when (st) { 0 -> "pop"; 1 -> "zombi"; 2 -> "reguetón"; 3 -> "k-pop"; 4 -> "michael jackson"; else -> "?" }
    private var loudMs = 0L
    private var loudBeats = 0
    const val STOP_CONFIRM = true
    const val WEAK_MUSIC = true
    const val WEAK_LEVEL = 7f
    const val STOP_BEATLESS_CONFIRM_MS = 1200L
    /** 🛡️ (15-dic-2026) Si el micrófono deja de medir (se reinicia entre frases de la letra), solo se da la música
     *  por apagada si lo ÚLTIMO que midió ya estaba bajo (la estabas apagando). Si lo último era música fuerte, se
     *  espera a que vuelva a medir (hasta 8 s). Antes, cada reinicio largo del micrófono parecía que la apagabas. */
    const val GAP_NEEDS_QUIET = true
    fun idleCheck(now: Long, busy: Boolean) {
        if (!MUSIC_FAST_STOP || !active || !latched || phoneMusicOn) return
        if (busy) { if (lastFeedAt > 0L) lastFeedAt = now; return }   // (mientras habla no se mide: no cuenta)
        val gap = if (lastFeedAt > 0L) now - lastFeedAt else 0L
        val wasLoud = GAP_NEEDS_QUIET && lastRms >= stopThr && stopThr > 0f
        if (lastFeedAt > 0L && gap > NO_FEED_MS && (!wasLoud || gap > 8_000L)) {
            latched = false; lostCount++; lostAt = SystemClock.uptimeMillis()
            ev("🎙️ el micrófono no mandó volumen por ${now - lastFeedAt} ms: música apagada → conversación")
            lowMs = 0L; beatlessMs = 0L
        }
    }
    @Volatile var lastFeedAt = 0L
    // 🧪 diagnóstico (mantener presionado el botón 🎵)
    @Volatile var lastRms = 0f
    @Volatile var feeds = 0
    @Volatile var latchCount = 0
    @Volatile var lostCount = 0
    private val events = ArrayDeque<String>()
    fun ev(msg: String) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
        synchronized(events) { events.addLast("$time  $msg"); while (events.size > 14) events.removeFirst() }
    }
    fun eventsText(): String = synchronized(events) { if (events.isEmpty()) "(nada todavía)" else events.joinToString("\n") }

    fun start() {
        val now = SystemClock.uptimeMillis()
        startedAt = now; lastBeat = 0L; periodMs = 545L; avg = 0f; heardAt = 0L; musicSureAt = 0L; regularBeats = 0; active = true
        latched = false; quietMs = 0L; lastFeedAt = 0L; feeds = 0; latchCount = 0; lostCount = 0
        musicLevel = 0f; stopThr = 0f; lowMs = 0L; beatlessMs = 0L; loudMs = 0L; loudBeats = 0
        songStyle = -1; songStyleWhy = ""; styleNow = ""; lostAt = 0L; phoneMusicOn = false
        synchronized(events) { events.clear() }
        ev("🎵 botón encendido")
    }

    /** ¿Baila AHORA? (botón encendido y suena MÚSICA DE VERDAD: golpes a ritmo parejo hace poco y volumen de música).
     *  (14-dic-2026: antes bastaba el volumen, y tu propia voz fuerte lo hacía bailar) */
    fun dancingNow(now: Long): Boolean = musicNow(now)

    /** 🎶 ¿Suena música de verdad ahora? Con el botón 🎵 encendido: sí = modo baile (no te escucha) ·
     *  no = modo conversación (te escucha normal, aunque el botón siga encendido). */
    fun musicNow(now: Long): Boolean = if (MUSIC_LATCH) active && latched else
        active && musicSureAt > 0L && now - musicSureAt < 4000L && heardAt > 0L && now - heardAt < SILENCE_MS

    fun stop() { active = false; latched = false; ev("🎵 botón apagado") }

    /** 💃 (30-dic-2026, entrega 933) BAILE POR SU CUENTA (sin botón): lo prende y lo apaga MainActivity, según la música que se oye
     *  alrededor (ai/MusicSense) y lo que le digas («baila», «no bailes»). El mismo baile de siempre en los tres avatares. */
    @Volatile var auto = false; private set
    fun autoStart(period: Long) {
        val now = SystemClock.uptimeMillis()
        startedAt = now; lastBeat = now; periodMs = period.coerceIn(300L, 1100L); phoneMusicOn = false
        if (lostAt == 0L || now - lostAt > 6_000L) { songStyle = -1; songStyleWhy = ""; styleNow = "" }   // 🎧 (canción nueva)
        auto = true; active = true; latched = true; latchCount++
        ev("💃 empieza a bailar por su cuenta")
    }
    fun autoStop(why: String) {
        if (!auto) return
        auto = false; active = false; latched = false; lostCount++; lostAt = SystemClock.uptimeMillis()
        ev("🧍 deja de bailar: $why")
    }
    /** El compás de lo que se oye ([beat] = 0: sigue con el que llevaba). */
    fun autoBeat(period: Long, beat: Long) {
        if (!auto) return
        val now = SystemClock.uptimeMillis()
        if (beat > 0L) { periodMs = period.coerceIn(300L, 1100L); lastBeat = beat }
        if (now > lastBeat) lastBeat += (now - lastBeat) / periodMs * periodMs
    }

    /** Volumen del micrófono (rmsdB, llega varias veces por segundo): un salto fuerte sobre el promedio = un golpe. */
    fun feed(rmsDb: Float) {
        if (!active) return
        val now = SystemClock.uptimeMillis()
        val gap = if (lastFeedAt > 0L) now - lastFeedAt else 0L
        lastFeedAt = now; lastRms = rmsDb; feeds++
        if (rmsDb > MUSIC_DB) { heardAt = now; quietMs = 0L }   // 🔇 hay música
        else quietMs += gap.coerceIn(0L, 250L)   // (solo el silencio medido: un rato sin medir no cuenta)
        val g = gap.coerceIn(0L, 250L)
        if (MUSIC_FAST_STOP && latched) {
            // (el volumen de esta canción: promedio lento de lo que suena con música)
            if (rmsDb > MUSIC_DB) musicLevel = if (musicLevel == 0f) rmsDb else musicLevel * 0.97f + rmsDb * 0.03f
            stopThr = max(MUSIC_DB + 1f, musicLevel - (if (MUSIC_STOP_QUICK) 3f else 2.5f))   // (⚡ un poco más bajo: las partes suaves de la canción no lo engañan)
            // 🎚️ (16-dic-2026) WEAK_MUSIC: con música que el micrófono oye bajito (canciones suaves, o el parlante lejos:
            //    en tu diagnóstico la canción medía 4,9 y se daba por apagada bajo 4,0 — casi lo mismo), el límite baja
            //    a la mitad de la canción y espera más antes de darla por apagada. false: como en la 698.
            if (WEAK_MUSIC && musicLevel in 0.1f..WEAK_LEVEL) stopThr = max(1.5f, musicLevel * 0.5f)
            if (rmsDb >= stopThr) lowMs = 0L else lowMs += g
            beatlessMs += g
        }
        // 🛡️ (15-dic-2026) STOP_CONFIRM: para dar la música por apagada tienen que pasar LAS DOS cosas (volumen bajo Y
        //    sin golpes). Antes bastaba una: una parte suave de la canción, o un rato sin golpes fuertes, ya lo hacía
        //    decir «¿por qué apagaste la música?» con la música sonando. Al apagar de verdad pasan las dos casi al tiro.
        //    STOP_CONFIRM = false: basta una (como en la 680).
        val weak = WEAK_MUSIC && musicLevel in 0.1f..WEAK_LEVEL
        val lowNeed = if (weak) 1600L else STOP_LOW_MS
        val beatNeed = if (weak) 2200L else STOP_BEATLESS_CONFIRM_MS
        val stopNow = if (STOP_CONFIRM) lowMs >= lowNeed && beatlessMs >= beatNeed
                      else lowMs >= STOP_LOW_MS || beatlessMs >= STOP_BEATLESS_MS
        if (MUSIC_LATCH && MUSIC_FAST_STOP && latched && !phoneMusicOn && stopNow) {
            latched = false; lostCount++; lostAt = SystemClock.uptimeMillis()
            ev(if (lowMs >= STOP_LOW_MS) "🔇 volumen bajó ($lowMs ms bajo ${"%.1f".format(stopThr)} dB" + (if (weak) ", canción suave" else "") + "): música apagada → conversación"
               else "🔇 $beatlessMs ms sin golpes: música apagada → conversación")
            lowMs = 0L; beatlessMs = 0L
        }
        // ⚡ ¿volvió la misma música? (suena al volumen de la canción que ya conocía)
        if (MUSIC_START_QUICK && !latched) {
            if (musicLevel > 0f && rmsDb >= max(MUSIC_DB + 1f, musicLevel - 2f)) loudMs += g else { loudMs = 0L; loudBeats = 0 }
        }
        if (MUSIC_LATCH && !MUSIC_FAST_STOP && latched && quietMs >= SILENCE_MS) {
            latched = false; lostCount++; lostAt = SystemClock.uptimeMillis()
            ev("🔇 ${quietMs} ms de silencio: la música se apagó → modo conversación")
        }
        avg = if (avg == 0f) rmsDb else avg * 0.9f + rmsDb * 0.1f
        if (rmsDb > avg + 1.2f && now - lastBeat > 280L) {
            val iv = now - lastBeat
            // 🎶 ¿golpe a ritmo parejo con los anteriores? (3 seguidos = es música)
            regularBeats = if (lastBeat > 0L && iv in 300L..1100L && kotlin.math.abs(iv - periodMs) < periodMs * 0.35f) regularBeats + 1
                else if (lastBeat > 0L && iv in 300L..1100L) 1 else 0
            if (latched && rmsDb >= stopThr) beatlessMs = 0L   // ⏱️ golpe fuerte: sigue la música
            if (MUSIC_START_QUICK && !latched && loudMs > 0L) loudBeats++
            val resumed = MUSIC_START_QUICK && !latched && loudMs >= 900L && loudBeats >= 2
            if ((regularBeats >= (if (MUSIC_START_QUICK) 2 else 3) || resumed) && rmsDb > MUSIC_DB) {
                musicSureAt = now
                if (!latched && resumed) ev("⚡ volvió la música (mismo volumen de antes)")
                if (!latched) { latched = true; quietMs = 0L; loudMs = 0L; loudBeats = 0
                    if (DANCE_BY_SONG && lostAt > 0L && now - lostAt > 6000L) { songStyle = -1; songStyleWhy = "" }   // 🎧 (canción nueva)
                    if (!MUSIC_START_QUICK || musicLevel == 0f) musicLevel = rmsDb
                    lowMs = 0L; beatlessMs = 0L; latchCount++; ev("🎶 música reconocida (ritmo ~${60000L / periodMs.coerceAtLeast(1L)} por minuto) → modo baile") }
            }
            if (lastBeat > 0L && iv in 300L..1100L) periodMs = (periodMs * 0.7f + iv * 0.3f).toLong()
            lastBeat = now
        }
    }
}

object AvatarMood {
    /** bIn, bOut (cejas: + sube), lid (+ cierra / − abre más), low (párpado de abajo sube), smile (+ arriba / − abajo),
     *  mw (ancho de boca), open (boca abierta), teeth (1 = enseña los dientes), fore (frente), nose (arruga la nariz) */
    class Expr(val bIn: Float, val bOut: Float, val lid: Float, val low: Float, val smile: Float, val mw: Float,
               val open: Float, val teeth: Float, val fore: Float, val nose: Float)

    const val NEUTRAL = -1
    // Familia 0: severidad → enojo
    const val STERNNESS = 0; const val INDIGNATION = 1; const val ANGER = 2; const val RAGE = 3
    // Familia 1: desdén → asco
    const val DISDAIN = 4; const val AVERSION = 5; const val DISGUST = 6; const val REVULSION = 7
    // Familia 2: preocupación → terror
    const val CONCERN = 8; const val ANXIETY = 9; const val FEAR = 10; const val TERROR = 11
    // Familia 3: satisfacción → risa
    const val SATISFACTION = 12; const val AMUSEMENT = 13; const val JOY = 14; const val LAUGHTER = 15
    // Familia 4: desánimo → dolor
    const val DEJECTION = 16; const val MELANCHOLY = 17; const val SADNESS = 18; const val GRIEF = 19
    // Familia 5: atención → asombro
    const val ALERTNESS = 20; const val WONDER = 21; const val SURPRISE = 22; const val SHOCK = 23

    val NEUTRAL_EXPR = Expr(0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f)
    val EXPRS = arrayOf(
        Expr(-0.012f, 0.000f, 0.15f, 0.10f, -0.20f, 0.95f, 0.00f, 0f, 0.0f, 0.0f),   // severidad
        Expr(-0.018f, 0.004f, -0.10f, 0.10f, -0.30f, 1.05f, 0.22f, 1f, 0.0f, 0.2f),  // indignación
        Expr(-0.024f, 0.006f, -0.15f, 0.15f, -0.40f, 1.10f, 0.35f, 1f, 0.0f, 0.4f),  // enojo
        Expr(-0.030f, 0.008f, -0.10f, 0.30f, -0.55f, 1.22f, 0.85f, 1f, 0.0f, 0.7f),  // furia
        Expr(0.000f, 0.004f, 0.30f, 0.00f, -0.25f, 0.90f, 0.00f, 0f, 0.0f, 0.0f),    // desdén
        Expr(-0.008f, 0.000f, 0.20f, 0.15f, -0.35f, 0.95f, 0.06f, 0f, 0.0f, 0.3f),   // rechazo
        Expr(-0.020f, -0.004f, 0.35f, 0.35f, -0.50f, 1.00f, 0.22f, 1f, 0.0f, 0.8f),  // asco
        Expr(-0.026f, -0.006f, 0.50f, 0.45f, -0.60f, 1.12f, 0.55f, 1f, 0.0f, 1.0f),  // repulsión
        Expr(0.010f, -0.004f, 0.00f, 0.00f, -0.20f, 0.95f, 0.00f, 0f, 0.3f, 0.0f),   // preocupación
        Expr(0.018f, -0.004f, -0.10f, 0.00f, -0.30f, 1.00f, 0.30f, 1f, 0.6f, 0.0f),  // ansiedad
        Expr(0.026f, 0.000f, -0.30f, 0.00f, -0.30f, 1.10f, 0.55f, 0f, 0.9f, 0.0f),   // miedo
        Expr(0.030f, 0.006f, -0.45f, 0.00f, -0.40f, 1.20f, 0.85f, 1f, 1.0f, 0.0f),   // terror
        Expr(0.000f, 0.000f, 0.10f, 0.10f, 0.35f, 1.05f, 0.00f, 0f, 0.0f, 0.0f),     // satisfacción
        Expr(0.002f, 0.002f, 0.12f, 0.15f, 0.50f, 1.10f, 0.08f, 1f, 0.0f, 0.0f),     // diversión
        Expr(0.004f, 0.006f, 0.10f, 0.22f, 0.75f, 1.20f, 0.30f, 1f, 0.0f, 0.0f),     // alegría
        Expr(0.006f, 0.004f, 0.40f, 0.35f, 0.90f, 1.25f, 0.70f, 1f, 0.0f, 0.1f),     // risa
        Expr(0.006f, -0.006f, 0.30f, 0.00f, -0.30f, 0.95f, 0.00f, 0f, 0.1f, 0.0f),   // desánimo
        Expr(0.014f, -0.008f, 0.25f, 0.00f, -0.35f, 1.00f, 0.00f, 0f, 0.4f, 0.0f),   // melancolía
        Expr(0.020f, -0.010f, 0.50f, 0.20f, -0.50f, 1.05f, 0.35f, 1f, 0.7f, 0.0f),   // tristeza
        Expr(0.026f, -0.012f, 0.60f, 0.30f, -0.60f, 1.15f, 0.70f, 1f, 1.0f, 0.2f),   // dolor
        Expr(0.006f, 0.006f, -0.15f, 0.00f, 0.00f, 0.95f, 0.00f, 0f, 0.2f, 0.0f),    // atención
        Expr(0.014f, 0.012f, -0.25f, 0.00f, 0.00f, 0.80f, 0.15f, 0f, 0.4f, 0.0f),    // asombro suave
        Expr(0.024f, 0.020f, -0.40f, 0.00f, 0.00f, 0.70f, 0.45f, 0f, 0.8f, 0.0f),    // sorpresa
        Expr(0.030f, 0.024f, -0.50f, 0.00f, -0.05f, 0.68f, 0.70f, 0f, 1.0f, 0.0f),   // impacto
    )

    @Volatile var current = NEUTRAL
    @Volatile var until = 0L

    /** Pone un gesto (por ejemplo desde otra parte de la app) durante unos milisegundos. */
    fun set(expr: Int, durationMs: Long) { current = expr; until = SystemClock.uptimeMillis() + durationMs }

    /** 😉 Gesto pedido («sonríeme», «ríete»): al tiro y también mientras te responde. */
    fun holdForUser(expr: Int) {
        val now = SystemClock.uptimeMillis()
        current = expr; until = now + 2500L; userHoldUntil = now + 15_000L
        askedUntil = now + 4_000L   // 👁️ (920) lo pediste tú: también con los párpados
    }
    /** 👁️ (920) Hasta cuándo dura un gesto que le PEDISTE (no los que hace ella sola al conversar). */
    @Volatile var askedUntil = 0L; private set

    private fun has(t: String, vararg w: String) = w.any { t.contains(it) }

    /** 😄 La risa como la lee la voz: «jajaja» llega como «ja ja ja» (y los emojis ya no están). */
    private val SPACED_LAUGH = Regex("(?<![\\p{L}])j[aeiou](?: j[aeiou])+(?![\\p{L}])")

    /** 😄 ¿Lo que va a decir es un chiste (o adivinanza / trabalenguas)? */
    private fun isJoke(t: String): Boolean = has(t.lowercase(), "chiste", "adivinanza", "trabalenguas", "joke", "riddle", "tongue twister")

    /** 🎭 Lee lo que la IA va a decir y elige el gesto (español, inglés y emojis). */
    fun fromText(text: String): Int {
        val t = text.lowercase()
        val strong = text.count { it == '!' } >= 2
        fun up(e: Int) = if (strong && e % 4 < 3) e + 1 else e
        return when {
            has(t, "jaja", "jeje", "jiji", "haha", "lol", "😂", "🤣") || SPACED_LAUGH.containsMatchIn(t) -> LAUGHTER
            has(t, "😱", "pánico", "panico", "aterra", "terrifying") -> TERROR
            has(t, "falleci", "murió", "murio", "luto", "😭", "passed away") -> GRIEF
            has(t, "asqueroso", "repugnante", "🤮", "disgusting") -> REVULSION
            has(t, "furia", "furioso", "odio", "😡", "furious") -> RAGE
            has(t, "asco", "🤢", "gross") -> up(DISGUST)
            has(t, "enojad", "enfadad", "molest", "😠", "angry") -> up(ANGER)
            has(t, "injusto", "inaceptable", "indign", "unfair", "unacceptable") -> up(INDIGNATION)
            has(t, "no debes", "prohibido", "no está permitido", "no esta permitido", "not allowed") -> STERNNESS
            has(t, "peligro", "miedo", "😨", "danger", "scary") -> up(FEAR)
            has(t, "urgente", "emergencia", "😰", "urgent", "emergency") -> up(ANXIETY)
            has(t, "preocup", "riesgo", "cuidado con", "😟", "worried", "risk") -> up(CONCERN)
            has(t, "triste", "😢", "😞", "sad ", "qué pena", "que pena", "me da pena", "mucha pena") -> up(SADNESS)   // (961: «qué pena»)
            has(t, "lo siento", "lo lamento", "lamentablemente", "perdón", "perdon", "disculpa", "sorry", "unfortunately") -> MELANCHOLY
            has(t, "no pude", "no puedo", "no es posible", "no fue posible", "no encontré", "no encontre", "😔", "i can't", "couldn't") -> DEJECTION
            has(t, "nostalgia", "extraño", "echo de menos", "miss you") -> MELANCHOLY
            has(t, "desagradable", "unpleasant") -> AVERSION
            has(t, "aburrido", "meh", "🙄", "boring") -> DISDAIN
            has(t, "😲", "😮", "wow", "increíble", "increible", "impresionante", "asombroso", "¿en serio", "no lo puedo creer", "sorprend", "asombr",
                "amazing", "incredible") -> if (strong) SHOCK else SURPRISE
            has(t, "buena pregunta", "qué interesante", "que interesante", "good question") -> WONDER
            has(t, "felicidades", "felicitaciones", "genial", "excelente", "fantástico", "fantastico", "maravill", "me alegra",
                "qué bien", "que bien", "🎉", "😄", "😃", "🥳", "congratulations", "great", "awesome", "wonderful") -> up(JOY)
            has(t, "😊", "😉", "😁", "divertido", "gracioso", "funny", "fun ") -> up(AMUSEMENT)
            has(t, "interesante", "fascinante", "curioso", "imagina", "interesting", "fascinating", "🤔") -> WONDER
            has(t, "atención", "atencion", "importante", "ojo:", "⚠", "warning", "important") -> ALERTNESS
            has(t, "listo", "perfecto", "con gusto", "de nada", "claro", "por supuesto", "✅", "👍", "🙂", "done", "sure", "of course", "you're welcome") -> SATISFACTION
            else -> NEUTRAL
        }
    }

    // ---------------------------------------------------------------- 🗣️ lo que TÚ le dices
    /** Mientras dure, el gesto que puso tu mensaje manda (la respuesta de la IA no lo cambia). */
    @Volatile private var userHoldUntil = 0L

    /**
     * 🎭 Reacciona a lo que le dices: insulto → enojo · algo lindo → contento · algo triste → triste ·
     * chiste / trabalenguas / algo feliz → sonríe · algo asombroso → asombro · algo curioso → cara de curioso ·
     * algo normal → normal.
     */
    fun fromUserText(text: String): Int {
        val t = " " + text.lowercase().replace('¿', ' ').replace('¡', ' ') + " "
        val bangs = text.count { it == '!' } >= 2
        val insults = listOf("idiota", "estúpid", "estupid", "tonto", "tonta", "imbécil", "imbecil", "inútil", "inutil", "basura",
            "maldit", "mierda", "cállate", "callate", "te odio", "eres malo", "eres mala", "no sirves", "no sirve para nada",
            "pésimo", "pesimo", "eres horrible", "eres feo", "eres fea", "asqueroso", "asquerosa", "weón", "weon", "huevón", "huevon",
            "aweonao", "culiao", "conchetumare", " ctm", "qliao", "tarado", "tarada", "pendejo", "pendeja", "gil ", "bruto", "bruta",
            " stupid", " idiot ", "useless", "shut up", "hate you", "dumb", "you suck")
        val swears = listOf("mierda", "conchetumare", " ctm", "culiao", "qliao", "maldit", "fuck")
        val n = insults.count { t.contains(it) }
        if (n > 0) return if (n >= 2 || bangs || swears.any { t.contains(it) }) RAGE else ANGER
        if (has(t, "jaja", "jeje", "jiji", "haha", "😂", "🤣")) return LAUGHTER
        if (has(t, "trabalenguas", "chiste", "adivinanza", "tres tristes tigres", "pablito clavó", "pablito clavo", "erre con erre",
                "el cielo está enladrillado", "el cielo esta enladrillado", "compré pocas copas", "joke", "tongue twister", "riddle")) return JOY
        if (has(t, "falleci", "murió", "murio", "se murió", "funeral", "luto", "😭", "passed away", "died")) return GRIEF
        if (has(t, "triste", "me siento mal", "estoy mal", "deprimid", "lloré", "llore", "llorando", "me duele", "estoy enferm",
                "tengo pena", "me da pena", "qué pena", "que pena", "mucha pena", "cara de pena",   // (961)
                "me dejó", "me dejo", "terminamos", "me despidieron", "perdí mi", "perdi mi", "estoy sol", "me siento sol",
                "😢", "😞", "😔", " sad ", "depressed", "lonely")) return SADNESS
        if (has(t, "te quiero", "te amo", "te adoro", "eres lind", "eres hermos", "eres guap", "eres genial", "eres el mejor",
                "eres la mejor", "eres increíble", "eres increible", "eres muy inteligente", "eres bacán", "eres bacan", "me encantas",
                "me caes bien", "gracias", "buen trabajo", "bien hecho", "qué lindo", "que lindo", "qué linda", "que linda", "❤", "😍", "🥰",
                "love you", "thank you", "thanks", "you're the best", "good job", "well done", "you're amazing")) return JOY
        if (has(t, "estoy feliz", "estoy contento", "estoy contenta", "qué alegría", "que alegria", "gané", " gane ", "aprobé", "aprobe",
                "me casé", "me case", "cumpleaños", "celebr", "buenas noticias", "lo logré", "lo logre", "😄", "😃", "🎉", "🥳",
                "i'm happy", "good news", "i won", "birthday")) return if (bangs) LAUGHTER else JOY
        if (has(t, "no lo vas a creer", "sabías que", "sabias que", "wow", "increíble", "increible", "asombroso", "impresionante",
                "no puede ser", "adivina qué", "adivina que", "mira esto", "de verdad", "en serio", "😮", "😲", "😱",
                "amazing", "incredible", "guess what", "no way")) return if (bangs) SHOCK else SURPRISE
        if (has(t, "por qué", "por que ", "cómo funciona", "como funciona", "qué pasaría", "que pasaria", "curios", "me pregunto",
                "qué es ", "que es ", "cómo se ", "como se ", "existe", "🤔", "what if", "why ", "how does", "i wonder")) return WONDER
        return NEUTRAL
    }

    /** Lo llama la app con lo que dijiste (por voz). El gesto se queda mientras la IA piensa y responde. */
    fun fromUser(text: String) {
        val e = fromUserText(text)
        if (e == NEUTRAL) { userHoldUntil = 0L; current = NEUTRAL; until = 0L; return }
        set(e, 60_000L)
        userHoldUntil = SystemClock.uptimeMillis() + 60_000L
    }

    // ---------------------------------------------------------------- 🎵 al compás de lo que dice la IA
    // Cada frase de la respuesta tiene su gesto; el avatar lo pone JUSTO cuando la voz llega a esa frase.
    private class Sentence(val start: Int, val end: Int, val mood: Int)
    @Volatile private var sentences: List<Sentence> = emptyList()
    @Volatile private var speechText = ""
    @Volatile private var holdMood = NEUTRAL          // gesto de tu mensaje (si había) para las frases sin emoción
    private val cuePos = ArrayList<Int>(); private val cueAt = ArrayList<Long>()
    @Volatile private var exactPos = -1; @Volatile private var exactAt = 0L
    @Volatile private var searchFrom = 0
    /** Letras por segundo que dice una voz (para calcular por dónde va entre un aviso y otro). */
    private const val CPS = 14f

    // ---------------------------------------------------------------- 🏷️ etiquetas que pone la IA
    /** Etiquetas de emoción que la IA puede escribir (con o sin tilde) → gesto. «neutral» = sin gesto a propósito. */
    private const val EXPLICIT_NEUTRAL = -2
    private val TAGS = mapOf(
        "alegria" to JOY, "feliz" to JOY, "carino" to JOY, "risa" to LAUGHTER, "diversion" to AMUSEMENT,
        "satisfaccion" to SATISFACTION, "tristeza" to SADNESS, "triste" to SADNESS, "dolor" to GRIEF,
        "melancolia" to MELANCHOLY, "sorpresa" to SURPRISE, "asombro" to SURPRISE, "impacto" to SHOCK,
        "curioso" to WONDER, "curiosidad" to WONDER, "interes" to WONDER, "atencion" to ALERTNESS,
        "enojo" to ANGER, "enfado" to ANGER, "furia" to RAGE, "indignacion" to INDIGNATION, "seriedad" to STERNNESS,
        "miedo" to FEAR, "terror" to TERROR, "preocupacion" to CONCERN, "ansiedad" to ANXIETY,
        "asco" to DISGUST, "desden" to DISDAIN, "desanimo" to DEJECTION,
        "neutral" to EXPLICIT_NEUTRAL, "calma" to EXPLICIT_NEUTRAL, "normal" to EXPLICIT_NEUTRAL,
        "joy" to JOY, "happy" to JOY, "laugh" to LAUGHTER, "sad" to SADNESS, "surprise" to SURPRISE,
        "curious" to WONDER, "angry" to ANGER, "fear" to FEAR, "worried" to CONCERN, "disgust" to DISGUST
    )
    private fun plainTag(t: String) = t.lowercase().trim()
        .replace('á', 'a').replace('é', 'e').replace('í', 'i').replace('ó', 'o').replace('ú', 'u')
    /** Cualquier etiqueta [palabra] o [mirar:lado] (o «emocion: x»): solo las conocidas se quitan. */
    private val TAG_RE = Regex("\\[\\s*([A-Za-zÁÉÍÓÚáéíóúñÑ]+)(?:\\s*:\\s*([A-Za-zÁÉÍÓÚáéíóúñÑ]+))?\\s*]")
    private fun isOurTag(m: MatchResult): Boolean {
        val a = plainTag(m.groupValues[1])
        return a in TAGS || a == "mirar" || a == "look" || a == "emocion" || a == "emotion" || garbledTag(m.groupValues[1], a)
    }

    /**
     * (19-nov-2026) Etiqueta de emoción mal escrita por la IA, como «[aleguridad]» (mezcló «alegría» y «seguridad»):
     * una sola palabra en minúsculas que empieza igual que una etiqueta conocida. También se quita (antes se veía).
     */
    private fun garbledTag(raw: String, a: String): Boolean =
        a.length in 4..16 && raw.none { it.isUpperCase() } &&
            TAGS.keys.any { k -> k.length >= 4 && a.take(3) == k.take(3) }

    /** 🧹 Quita las etiquetas del avatar del texto (para mostrar, copiar, descargar y leer en voz alta). */
    fun stripTags(text: String): String {
        if (!text.contains('[')) return text
        var out = TAG_RE.replace(text) { m -> if (isOurTag(m)) "" else m.value }
        // (mientras la IA escribe, una etiqueta a medias al final tampoco se ve: «[alegr»)
        out = out.replace(Regex("\\[[A-Za-zÁÉÍÓÚáéíóúñÑ:]{0,14}$"), "")
        return out.replace(Regex("(?m)^[ \\t]+(?=\\S)"), "").replace(Regex(" {2,}"), " ")
    }

    /**
     * Lo llama la voz al empezar a hablar: prepara el gesto de cada frase y devuelve el texto SIN etiquetas
     * (lo que la voz lee). Si la IA marcó la frase con una etiqueta, manda esa; si no, se elige por las palabras.
     */
    @Synchronized fun fromSpeech(raw: String): String {
        runCatching { AvatarGesture.replay() }   // 😉 (repite el gesto que le pediste, al responder)
        val now = SystemClock.uptimeMillis()
        holdMood = if (now < userHoldUntil && current != NEUTRAL) current else NEUTRAL
        // 1) se sacan las etiquetas y se anota dónde quedó cada una en el texto limpio
        val clean = StringBuilder()
        val tagAt = ArrayList<Pair<Int, Int>>()   // (posición en el texto limpio, gesto)
        var last = 0
        for (m in TAG_RE.findAll(raw)) {
            clean.append(raw, last, m.range.first); last = m.range.last + 1
            if (!isOurTag(m)) { clean.append(m.value); continue }
            val a = plainTag(m.groupValues[1]); val b = plainTag(m.groupValues[2])
            when {
                a == "mirar" || a == "look" -> AvatarLook.fromUser("mira " + b, asked = false)   // 👀 la IA mira hacia allá
                a == "emocion" || a == "emotion" -> TAGS[b]?.let { tagAt += clean.length to it }
                else -> tagAt += clean.length to TAGS.getValue(a)
            }
        }
        clean.append(raw, last, raw.length)
        val text = clean.toString().trim()
        val shift = clean.length - clean.toString().trimStart().length   // (lo que se recortó al principio)
        speechText = text
        // 2) cada frase: la etiqueta que cae en ella (o justo antes), o si no, por las palabras
        sentences = Regex("[^.!?…\\n]*[.!?…\\n]+|[^.!?…\\n]+").findAll(text)
            .map { m ->
                val st = m.range.first; val en = m.range.last + 1
                val tag = tagAt.firstOrNull { (pos, _) -> pos - shift in (st - 1) until en }
                val mood = when {
                    tag == null -> fromText(m.value)
                    else -> tag.second   // (EXPLICIT_NEUTRAL = la IA pidió cara normal en esta frase)
                }
                Sentence(st, en, mood)
            }.toList()
        // 😄 Si es un chiste: sonríe mientras lo cuenta (las frases sin emoción) y se ríe en el remate (la última frase)
        if (sentences.size > 1 && isJoke(text)) {
            val lastIdx = sentences.indexOfLast { it.end - it.start > 2 }
            sentences = sentences.mapIndexed { i, s ->
                when {
                    s.mood != NEUTRAL -> s                      // (la que ya tiene gesto, o la IA pidió cara normal, se respeta)
                    i == lastIdx -> Sentence(s.start, s.end, LAUGHTER)   // el remate
                    else -> Sentence(s.start, s.end, AMUSEMENT)          // contándolo, con una sonrisa
                }
            }
            if (holdMood == NEUTRAL) holdMood = AMUSEMENT
        }
        cuePos.clear(); cueAt.clear(); exactPos = -1; exactAt = 0L; searchFrom = 0
        val heads = partsNext; partsNext = emptyList()   // 👇📰 (966)
        parts = if (heads.isEmpty()) null else runCatching {
            com.paulrj.cumulusia.ai.ChatGlance.ReadClock(text, com.paulrj.cumulusia.ai.ChatGlance.places(text, heads.map { stripTags(it) })) }.getOrNull()
        // (el primer gesto se pone al tiro: la primera frase o el de tu mensaje)
        val first = (sentences.firstOrNull()?.mood ?: NEUTRAL).let { if (it == EXPLICIT_NEUTRAL) NEUTRAL else it }
        val e = if (first != NEUTRAL) first else holdMood
        if (e != NEUTRAL) set(e, 2500L)
        return text
    }

    /** La voz avisa que [chunk] (un pedazo de lo que dice) empieza a sonar en [atMs]. */
    @Synchronized fun cueChunk(chunk: String, atMs: Long) {
        val probe = chunk.trim().take(24)
        var pos = if (probe.isEmpty()) -1 else speechText.indexOf(probe, searchFrom)
        if (pos < 0) pos = searchFrom
        searchFrom = pos + 1
        cuePos.add(pos); cueAt.add(atMs)
        parts?.cue(pos, atMs)   // 👇📰 (966)
    }

    /** 👇📰 (1-ene-2027, entrega 966) Cómo empieza cada parte de lo que va a leer (noticia 1, 2, 3…). La pone MainActivity justo antes de hablar y vale solo para
     *  ese texto. Vacía = es conversación. */
    @Volatile var partsNext: List<String> = emptyList()
    @Volatile private var parts: com.paulrj.cumulusia.ai.ChatGlance.ReadClock? = null
    /** (968) ¿Lo que lee ahora es contenido del chat? */
    val telling: Boolean get() = parts != null
    /** ¿Está empezando a leer otra parte? [quiet] = la voz está en una pausa. */
    fun partStarts(now: Long, quiet: Boolean): Boolean = parts?.tick(now, quiet) ?: false

    /** La voz de Android avisa la letra exacta por donde va (dentro del pedazo que suena). */
    @Synchronized fun atCharInChunk(start: Int) {
        val base = if (cuePos.isEmpty()) 0 else cuePos[cuePos.size - 1]
        exactPos = base + start; exactAt = SystemClock.uptimeMillis()
        parts?.exact(exactPos, exactAt)   // 👇📰 (966)
    }

    /** Por qué letra va la voz ahora mismo. */
    @Synchronized private fun posNow(now: Long): Int {
        var bp = -1; var ba = 0L
        for (k in cuePos.indices) if (cueAt[k] <= now) { bp = cuePos[k]; ba = cueAt[k] }
        if (exactPos >= 0 && exactAt >= ba) { bp = exactPos; ba = exactAt }
        if (bp < 0) return 0
        return bp + ((now - ba) * CPS / 1000f).toInt()
    }

    /** 🎭 El gesto de la frase que se está diciendo (si la frase no tiene emoción, el de tu mensaje o neutro). */
    fun moodWhileSpeaking(now: Long): Int {
        val list = sentences
        if (list.isEmpty()) return current
        val p = posNow(now).coerceAtMost(speechText.length - 1).coerceAtLeast(0)
        val sNow = list.lastOrNull { it.start <= p } ?: list.first()
        // 🏷️ la IA pidió cara normal en esta frase: se quita el gesto al tiro
        if (sNow.mood == EXPLICIT_NEUTRAL) { current = NEUTRAL; until = 0L; return NEUTRAL }
        val m = if (sNow.mood != NEUTRAL) sNow.mood else holdMood
        if (m != NEUTRAL) { current = m; until = now + 2000L } else if (now >= until) current = NEUTRAL
        return if (m != NEUTRAL) m else if (now < until) current else NEUTRAL
    }
}

/**
 * 👀 Hacia dónde mira el avatar: SOLO cuando se lo pides («mira arriba», «mira abajo», «mira a la izquierda»,
 * «mira a la derecha»). Se queda mirando hacia allá 3 segundos y endereza la cara sola para mirarte
 * (o antes, si le dices «mira», «mírame» o «mira al frente»). Si no se lo pides, la cara no gira.
 * yaw: −1 izquierda … +1 derecha (como lo ves en la pantalla) · pitch: −1 abajo … +1 arriba.
 */
object AvatarLook {
    @Volatile var yaw = 0f
    @Volatile var pitch = 0f
    @Volatile var until = 0L
    /**
     * 👁️ Avatar visión: hacia dónde estás TÚ (lo que ve la cámara delantera), para seguirte con la mirada.
     * Se usa mientras [followUntil] no pasa y no hay una orden de mirar («mira arriba») en curso.
     */
    @Volatile var followYaw = 0f
    @Volatile var followPitch = 0f
    @Volatile var followUntil = 0L
    /** 🤔 (27-nov-2026) Hasta cuándo está pensando lo que le pediste (el avatar 2 pone el dedo en el mentón). */
    @Volatile var thinkUntil = 0L
    /** (921) Hasta cuándo dura una orden TUYA («mira a la derecha»): esa se cumple aunque esté hablando. */
    @Volatile var askedUntil = 0L; private set
    /** Cuánto se queda mirando hacia ese lado antes de enderezar la cara y volver a mirarte. */
    const val HOLD_MS = 3000L
    /** 🙆 (1-ene-2027, entrega 961) LA CABEZA INCLINADA hacia un hombro, mirándote de frente: −1 izquierda … +1 derecha (como lo ves en la
     *  pantalla), hasta [tiltUntil]. */
    @Volatile var tilt = 0f; private set
    @Volatile var tiltUntil = 0L; private set
    private var tiltFlip = 1f

    /** 🙆 (961) Los 6 movimientos de la cabeza: girar a un lado ([y]), bajarla o subirla con la mirada ([p]) o inclinarla a un lado ([r]). */
    fun go(y: Float, p: Float, r: Float, asked: Boolean) {
        yaw = y; pitch = p; tilt = r; until = SystemClock.uptimeMillis() + HOLD_MS
        tiltUntil = if (r != 0f) until else 0L
        askedUntil = if (asked) until else 0L
    }

    /** 👇📰 (1-ene-2027, entrega 966) UN VISTAZO AL CHAT: baja la cara y la mirada 2 segundos y la levanta, mientras sigue hablando (ver [ChatGlance]). Lo que
     *  le pides TÚ («mira a la derecha») va primero. */
    @Volatile var glanceUntil = 0L; private set
    @Volatile private var glanceAt = -60_000L
    /** 🙆 (2-ene-2027, entrega 968) Hasta cuándo está relatando algo que entregó en el chat: ahí no inclina la cabeza hacia los lados (con una noticia triste
     *  se ladeaba a un lado y al otro, y se veía raro). En la conversación, la pena sigue igual. */
    @Volatile var tellUntil = 0L
    fun glance() {
        val now = SystemClock.uptimeMillis()
        if (!com.paulrj.cumulusia.ai.ChatGlance.ON || now < askedUntil || now - glanceAt < com.paulrj.cumulusia.ai.ChatGlance.GAP_MS) return
        glanceAt = now; go(0f, -1f, 0f, true)
        until = now + com.paulrj.cumulusia.ai.ChatGlance.DOWN_MS; askedUntil = until; glanceUntil = until
    }

    /** (bajarla · subirla · inclinarla · girarla · izquierda · derecha) */
    private class Head(val down: Regex, val up: Regex, val tilt: Regex, val turn: Regex, val left: Regex, val right: Regex)
    private fun rw(s: String) = Regex("(?<!\\p{L})(?:$s)(?!\\p{L})")
    private val HEADS: List<Head> by lazy { listOf(
        // español (sin tildes)
        Head(rw("(baj|agach)(a|ar|as|es|ala|ame)( un (poco|poquito))? (la |tu )?cabe[czs]a|cabe[czs]a (hacia |para )?(abajo|adelante)"),
            rw("(sub|levant|alz)(a|e|ir|ar|as|es|ala|ame)( un (poco|poquito))? (la |tu )?cabe[czs]a|cabe[czs]a (hacia |para )?(arriba|atras)"),
            rw("(inclin|lade)(a|ar|as|es|ala|ame)( un (poco|poquito))? (la |tu )?cabe[czs]a|cabe[czs]a (de lado|ladeada|inclinada)"),
            rw("(gir|volte|vir|muev|mov)(a|ar|e|er|as|es|ala|ela|ame|eme)( un (poco|poquito))? (la |tu )?(cabe[czs]a|cara)"), Regex("izquierd"), Regex("derech")),
        Head(rw("(lower|drop|bow) (your |the )?head|put your head down|look down"), rw("(raise|lift) (your |the )?head|look up"),
            rw("(tilt|lean|cock) (your |the )?head"), rw("(turn|move) (your |the )?head|look"), rw("left"), rw("right")),
        Head(rw("(abaix|baix)[ae] (a |sua )?cabe[çc]a|olh[ae] (para|pra) baixo"), rw("(levant|ergu|erg)[ae] (a |sua )?cabe[çc]a|olh[ae] (para|pra) cima"),
            rw("(inclin|tomb|deit)[ae] (a |sua )?cabe[çc]a"), rw("(vir|gir|mex)[ae] (a |sua )?cabe[çc]a|olh[ae]"), rw("esquerda"), rw("direita")),
        Head(rw("senke? (den |deinen )?kopf|kopf runter|(schau|guck|blick)e? nach unten"), rw("hebe? (den |deinen )?kopf|(schau|guck|blick)e? nach oben"),
            rw("(neig|kipp|leg)e? (den |deinen )?kopf"), rw("(dreh|beweg)e? (den |deinen )?kopf|(schau|guck|blick)e?"), rw("links"), rw("rechts")),
        Head(rw("baissez? (la |ta )?tête|regardez? (en bas|vers le bas)"), rw("(re)?l[eè]vez? (la |ta )?tête|regardez? (en haut|vers le haut)"),
            rw("(penche|incline)z? (la |ta )?tête"), rw("(tourne|bouge)z? (la |ta )?tête|regardez?"), rw("gauche"), rw("droite")),
        Head(rw("(abbassa|china) (la )?testa|guarda (in basso|giù)"), rw("(alza|solleva) (la )?testa|guarda (in alto|su)"),
            rw("(inclina|piega) (la )?testa"), rw("(gira|volta|muovi) (la )?testa|guarda"), rw("sinistra"), rw("destra")),
        Head(rw("(tundukkan|turunkan) kepala(mu)?|lihat ke bawah"), rw("(angkat|dongakkan) kepala(mu)?|lihat ke atas"),
            rw("(miringkan|condongkan) kepala(mu)?"), rw("(palingkan|putar|tolehkan|gerakkan) kepala(mu)?|lihat ke"), rw("kiri"), rw("kanan")),
        Head(rw("cúi đầu( xuống)?|nhìn xuống"), rw("ngẩng đầu( lên)?|nhìn lên"), rw("nghiêng đầu"), rw("(quay|xoay) đầu|nhìn (sang|qua|về)"), rw("trái"), rw("phải")),
        Head(rw("опусти(те)? голову|(по)?смотри(те)? вниз"), rw("подними(те)? голову|(по)?смотри(те)? (вверх|наверх)"),
            rw("(на|с)клони(те)? голову"), rw("поверни(те)? голову|(по)?смотри(те)?"), rw("налево|влево"), rw("направо|вправо")),
        Head(Regex("低(头|頭|下头|下頭)|[往向朝]下看"), Regex("抬(起)?(头|頭)|[往向朝]上看"), Regex("歪(一下|着|著)?(头|頭)"), Regex("[转轉](一下)?(头|頭)|[往向朝][左右]"), Regex("左"), Regex("右")),
        Head(Regex("(頭|顔)を下げ|下を[見向]"), Regex("(頭|顔)を上げ|上を[見向]"), Regex("(首|頭)を(傾|かし)げ|(首|頭)を傾け"), Regex("[左右]を[見向]|(頭|顔|首)を[左右]"), Regex("左"), Regex("右")),
        Head(Regex("(고개|머리)를? ?숙|아래를? ?(봐|보)"), Regex("(고개|머리)를? ?들|위를? ?(봐|보)"), Regex("(고개|머리)를? ?(기울|갸웃)"), Regex("(고개|머리)를? ?돌|(왼쪽|오른쪽)을? ?(봐|보)"), Regex("왼쪽"), Regex("오른쪽")),
        Head(Regex("ก้ม(หัว|หน้า)|มอง(ลง|ข้างล่าง)"), Regex("เงย(หัว|หน้า)|มอง(ขึ้น|ข้างบน)"), Regex("เอียง(หัว|คอ|ศีรษะ)"), Regex("หัน(หัว|หน้า|ไป)|มอง(ไป)?ทาง"), Regex("ซ้าย"), Regex("ขวา")),
        Head(rw("[اأ]خفضي? ر[أا]سك|انظري? (إلى|الى) ال[أا]سفل"), rw("ارفعي? ر[أا]سك|انظري? (إلى|الى) ال[أا]على"),
            rw("[أا]م(ل|يلي) ر[أا]سك"), rw("[أا]د(ر|يري) ر[أا]سك|انظري? (إلى|الى)"), Regex("يسار"), Regex("يمين"))
    ) }

    /** 🙆 (961) «inclina la cabeza», «baja la cabeza», «sube la cabeza», «gira la cabeza a la derecha»…, en los 14 idiomas. */
    private fun headMove(text: String): Boolean {
        val raw = text.lowercase(); val es = plain(raw)
        for ((i, h) in HEADS.withIndex()) {
            val t = if (i == 0) es else raw
            val l = h.left.containsMatchIn(t); val r = h.right.containsMatchIn(t)
            when {
                h.down.containsMatchIn(t) -> go(0f, -1f, 0f, true)
                h.up.containsMatchIn(t) -> go(0f, 1f, 0f, true)
                h.tilt.containsMatchIn(t) -> { if (l == r) tiltFlip = -tiltFlip; go(0f, 0f, if (l == r) tiltFlip else if (l) -1f else 1f, true) }   // (sin decir el lado: una vez cada uno)
                l != r && h.turn.containsMatchIn(t) -> go(if (l) -1f else 1f, 0f, 0f, true)
                else -> continue
            }
            return true
        }
        return false
    }

    private fun plain(t: String) = t.lowercase()
        .replace('á', 'a').replace('é', 'e').replace('í', 'i').replace('ó', 'o').replace('ú', 'u')

    /** Lee lo que dijiste: si es una orden de mirar, mueve la cara y devuelve true. */
    fun fromUser(text: String, asked: Boolean = true): Boolean {
        if (asked && headMove(text)) return true   // 🙆 (961)
        val t = " " + plain(text) + " "
        val verb = listOf("mira", "mire", "mirar", "voltea", "gira", "girar", "dirige la mirada", "look", "turn").any { t.contains(it) }
        if (!verb) return false
        if (listOf("mirame", "mira me", "al frente", "adelante", "al centro", "a mi ", "hacia mi", "look at me", "straight", "center").any { t.contains(it) }) {
            yaw = 0f; pitch = 0f; until = 0L; tiltUntil = 0L; return true
        }
        var y = 0f; var p = 0f
        if (t.contains("izquierd") || t.contains(" left")) y = -1f
        if (t.contains("derech") || t.contains(" right")) y = 1f
        if (t.contains("arriba") || t.contains(" up ") || t.contains("al cielo") || t.contains("hacia el techo")) p = 1f
        if (t.contains("abajo") || t.contains(" down") || t.contains("al suelo") || t.contains("al piso")) p = -1f
        // «mira» solo (sin decir hacia dónde): endereza la cara y te mira
        if (y == 0f && p == 0f) { yaw = 0f; pitch = 0f; until = 0L; tiltUntil = 0L; return true }
        // (se queda mirando hacia allá 3 segundos y vuelve sola a mirarte)
        go(y, p, 0f, asked)
        return true
    }
}

/**
 * 👁️ (24-dic-2026, entrega 800) IRIS COMPLETO: encuentra la ABERTURA del ojo (del párpado o la pestaña de arriba hasta el
 * párpado de abajo) aunque tu línea haya tomado las pestañas, y dentro de ella separa el BLANCO del IRIS. Todo lo que no
 * es blanco es iris y se mueve entero; la pestaña queda siempre por encima. Solo números (sin nada de Android).
 */
internal object IrisCut {
    /** 🪮 HAIRS: los pelitos de la pestaña que quedan fuera de tu línea bajan con ella. false: quedan arriba, como antes. */
    private const val HAIRS = true
    /** Todo mide [w] × [h] y empieza en ([x0], [y0]) de la imagen. */
    class Cut(val x0: Int, val y0: Int, val w: Int, val h: Int, val fill: IntArray, val iris: IntArray, val mask: IntArray,
              val cx: Float, val cy: Float, val r: Float, val left: Float, val right: Float, val lid: Lid?,
              // (entrega 951) la sombra que ya tiene la foto a los lados del ojo, para ponérsela al iris cuando se mueve hacia ese lado (null = como antes)
              val shade: IntArray? = null,
              // (entrega 952) el brillo del ojo (el reflejo de la luz) aparte: al girar el ojo se queda casi en su lugar (null = va pegado al iris)
              val glow: IntArray? = null)
    /** 👁️ (entrega 801) La PESTAÑA de arriba recortada ([lash]) y la piel que queda en su lugar ([skin]), del mismo tamaño que
     *  el [Cut]; [plain] = la misma piel sin recortar, para los ojos sin pestaña ([hasLash] = false). En cada columna: [open] = donde empieza la abertura del ojo, [close] = hasta donde baja el párpado. */
    class Lid(val lash: IntArray, val skin: IntArray, val open: FloatArray, val close: FloatArray, val hasLash: Boolean, val plain: IntArray,
              val fold: Fold? = null)
    /** 👁️ (25-dic-2026, entrega 811) El párpado de VERDAD, listo para estirarse. Cada dibujo está «planchado»: la fila 0 es la línea de
     *  arriba (o el borde del ojo, en [low]) y la última es donde termina. [own] = la piel del párpado abierto sin pestaña; [smooth] = la
     *  misma ya cerrada, lisa; [low] = la piel entre el ojo y tu línea de abajo. Alturas en [FOLD_N] + 1 puntos a lo ancho: [top], [open], [close], [bot]. */
    class Fold(val own: IntArray, val ownH: Int, val smooth: IntArray, val smoothH: Int, val low: IntArray?, val lowH: Int,
               val top: FloatArray, val open: FloatArray, val close: FloatArray, val bot: FloatArray,
               // (entrega 816) [hair] = las puntas de la pestaña (se esconden al empezar a bajar) · [cap] = tapa las que se salieron de tu línea
               val hair: IntArray? = null, var cap: IntArray? = null, val capH: Int = 0,
               // (entrega 818) alto de la franja de la pestaña en cada punto: desde ahí nacen los pelitos
               val thick: FloatArray? = null,
               // (entrega 819) parche de piel para los pedazos de pestaña que quedaron FUERA de tu línea
               var tips: Tips? = null,
               // (entrega 948) para los pelitos al cerrar: [FOLD_N] + 1 alturas de lo macizo bajo el párpado, y después su largo, de qué lado está la
               // nariz (1 = izquierda, -1 = derecha), dónde empiezan, dónde terminan y su color (r, g, b). null = sin pelitos
               var brush: FloatArray? = null,
               // (entrega 954) velo de piel sobre la línea de expresión de arriba: la deja más tenue a medida que se cierra el ojo (mide como [cap])
               var veil: IntArray? = null)
    class Tips(val px: IntArray, val x0: Int, val y0: Int, val w: Int, val h: Int, val rim: IntArray)   // ([rim]: el borde de adentro, solo al cerrar)
    const val FOLD_N = 48


    private fun rr(c: Int) = (c shr 16) and 255
    private fun gg(c: Int) = (c shr 8) and 255
    private fun bb(c: Int) = c and 255
    private fun argb(a: Float, r: Float, g: Float, b: Float): Int =
        ((a * 255f + 0.5f).toInt().coerceIn(0, 255) shl 24) or ((r + 0.5f).toInt().coerceIn(0, 255) shl 16) or
            ((g + 0.5f).toInt().coerceIn(0, 255) shl 8) or (b + 0.5f).toInt().coerceIn(0, 255)
    private fun rad0(u: Float): Int = maxOf(1, (1.5f * u).toInt())
    private fun median(v: List<Float>): Float { val s = v.sorted(); return if (s.isEmpty()) 0f else s[s.size / 2] }

    /** Pedazos unidos de [m]: devuelve la etiqueta de cada punto y, de cada pedazo, (cantidad, centro x, centro y). */
    private fun pieces(m: BooleanArray, w: Int, h: Int): Pair<IntArray, List<FloatArray>> {
        val lab = IntArray(w * h); val out = ArrayList<FloatArray>(); val st = IntArray(w * h)
        for (i0 in 0 until w * h) if (m[i0] && lab[i0] == 0) {
            val id = out.size + 1; var sp = 0; st[sp++] = i0; lab[i0] = id
            var n = 0f; var sx = 0f; var sy = 0f
            while (sp > 0) {
                val i = st[--sp]; val x = i % w; val y = i / w; n++; sx += x; sy += y
                if (x > 0 && m[i - 1] && lab[i - 1] == 0) { lab[i - 1] = id; st[sp++] = i - 1 }
                if (x < w - 1 && m[i + 1] && lab[i + 1] == 0) { lab[i + 1] = id; st[sp++] = i + 1 }
                if (y > 0 && m[i - w] && lab[i - w] == 0) { lab[i - w] = id; st[sp++] = i - w }
                if (y < h - 1 && m[i + w] && lab[i + w] == 0) { lab[i + w] = id; st[sp++] = i + w }
            }
            out += floatArrayOf(n, sx / n, sy / n)
        }
        return lab to out
    }

    /** Resuelve 3 ecuaciones con 3 incógnitas (a = 3 filas de 4). null = no se puede. */
    private fun solve3(a: Array<DoubleArray>): DoubleArray? {
        for (i in 0..2) {
            var p = i
            for (k in i + 1..2) if (kotlin.math.abs(a[k][i]) > kotlin.math.abs(a[p][i])) p = k
            if (kotlin.math.abs(a[p][i]) < 1e-9) return null
            val t = a[i]; a[i] = a[p]; a[p] = t
            for (k in 0..2) if (k != i) {
                val f = a[k][i] / a[i][i]
                for (j in i..3) a[k][j] -= f * a[i][j]
            }
        }
        return DoubleArray(3) { a[it][3] / a[it][it] }
    }

    /** 👁️ (25-dic-2026, entrega 809) OUTER_MARK: si marcaste el ojo COMPLETO por fuera (de la rayita de arriba, sobre la pestaña,
     *  a la rayita de abajo), se busca adentro el iris, el borde de la pestaña y el párpado de abajo. Las marcas ajustadas al
     *  ojo (como el de líneas rectas de un personaje) siguen igual que antes. false: todo como antes. */
    private const val OUTER_MARK = true

    private fun buildOuter(pw: Int, ph: Int, xs: FloatArray, top: FloatArray, bot: FloatArray, skin: Int, photo: Boolean, get: (Int, Int, Int, Int) -> IntArray): Cut? {
        // (el iris se BUSCA en una copia chica del ojo: igual de seguro con cualquier tamaño de imagen, también 8K, y mucho más
        //  rápido. Los recortes se hacen después con la imagen original, sin perder nitidez)
        val k = (xs[xs.size - 1] - xs[0]) * xs.size / (xs.size - 1) / OUTER_SEARCH
        val f = if (k <= 1f) outerFind(pw, ph, xs, top, bot, skin, get)
        else outerFind((pw / k).toInt(), (ph / k).toInt(), FloatArray(xs.size) { xs[it] / k }, FloatArray(xs.size) { top[it] / k }, FloatArray(xs.size) { bot[it] / k }, skin, small(pw, ph, k, get))
        if (f == null) return null
        val m = maxOf(k, 1f); val c = floatArrayOf(f[0] * m, f[1] * m, f[2] * m)
        // (entrega 946: en la foto de una persona, primero con el borde verdadero de los párpados)
        if (EYE_ANY_SHAPE && photo) runCatching { outerCut(pw, ph, xs, top, bot, skin, c, true, false, get) }.getOrNull()?.let { return it }
        if (f[3] > 0f) build(pw, ph, xs, top, bot, skin, c, true, false, get)?.let { return it }
        return outerCut(pw, ph, xs, top, bot, skin, c, false, false, get)
    }

    /** (entrega 809) Ancho (px) al que se achica el ojo para BUSCAR el iris dentro de una marca por fuera. */
    private const val OUTER_SEARCH = 220f

    /** Busca el iris dentro de una marca por fuera: (centro x, centro y, radio, 1 = dibujo / 0 = foto). null = no es una marca por fuera. */
    private fun outerFind(pw: Int, ph: Int, xs: FloatArray, top: FloatArray, bot: FloatArray, skin: Int, get: (Int, Int, Int, Int) -> IntArray): FloatArray? {
        val cols = xs.size; val dc = (xs[cols - 1] - xs[0]) / (cols - 1)
        val ex0 = xs[0] - dc / 2; val ex1 = xs[cols - 1] + dc / 2; val ew = ex1 - ex0
        var eh = 0f; var tMin = Float.MAX_VALUE; var bMax = -Float.MAX_VALUE
        for (q in 0 until cols) { eh = maxOf(eh, bot[q] - top[q]); tMin = minOf(tMin, top[q]); bMax = maxOf(bMax, bot[q]) }
        if (ew < 40f || eh < ew * 0.3f) return null
        val u = (ew / 185f).coerceAtLeast(0.6f)
        val rx = (ex0 - 3).toInt().coerceIn(0, pw - 1); val ry = (tMin - 3 - ew * 0.2f).toInt().coerceIn(0, ph - 1)
        val w = (ex1 + 3).toInt().coerceIn(0, pw - 1) - rx + 1; val h = (bMax + 3).toInt().coerceIn(0, ph - 1) - ry + 1
        if (w < 30 || h < 12) return null
        val px = get(rx, ry, w, h)
        fun colAt(v: FloatArray, x: Float): Float { val f = ((x - xs[0]) / dc).coerceIn(0f, cols - 1f); val i = f.toInt().coerceAtMost(cols - 2); val t = f - i
            return v[i] * (1 - t) + v[i + 1] * t }
        val tl = FloatArray(w) { colAt(top, rx + it + 0.5f) }; val bl = FloatArray(w) { colAt(bot, rx + it + 0.5f) }
        val lum = FloatArray(w * h) { val c = px[it]; rr(c) * 0.3f + gg(c) * 0.59f + bb(c) * 0.11f }
        val a0 = (ex0 - rx).toInt().coerceIn(0, w - 1); val a1 = (ex1 - rx).toInt().coerceIn(0, w - 1)
        // (la luz, suavizada: para no perderse con pestañas sueltas ni con el granito de la imagen)
        val rb = maxOf(1, (1.2f * u).toInt()); val lb = blur(lum, w, h, rb)
        fun at(x: Float, y: Float): Float = lb[y.toInt().coerceIn(0, h - 1) * w + x.toInt().coerceIn(0, w - 1)]

        // (y el color, también suavizado: lo de AFUERA del iris tiene que ser casi sin color, como el blanco del ojo; así no se
        //  confunde el borde de la pupila, o una parte clara del mismo iris, con el borde del iris)
        val cr = blur(FloatArray(w * h) { rr(px[it]).toFloat() }, w, h, rb); val cg = blur(FloatArray(w * h) { gg(px[it]).toFloat() }, w, h, rb)
        val cb = blur(FloatArray(w * h) { bb(px[it]).toFloat() }, w, h, rb)
        // (cada piel es distinta: «con color» se mide contra ESTA piel, la que está pegada a tu línea por dentro)
        val ss = ArrayList<Float>(); for (x in a0..a1 step 2) for (d in 2..(ew * 0.05f).toInt() step 2) for (yy in intArrayOf((tl[x] - ry + d).toInt(), (bl[x] - ry - d).toInt())) {
            if (yy !in 0 until h) continue; val i = yy * w + x; val hi = maxOf(cr[i], cg[i], cb[i], 1f); ss += (hi - minOf(cr[i], cg[i], cb[i])) / hi }
        val pl0 = maxOf(0.46f, median(ss) * 0.98f).coerceAtMost(0.75f)
        val pale = FloatArray(w * h) { val hi = maxOf(cr[it], cg[it], cb[it], 1f); val lo = minOf(cr[it], cg[it], cb[it])
            val cold = if (cr[it] < maxOf(cg[it], cb[it]) * 0.93f) 0.12f else 0f      // (verde, celeste o azul: es iris)
            ((pl0 - cold - (hi - lo) / hi) / 0.14f).coerceIn(0f, 1f) }
        fun pl(x: Float, y: Float): Float = pale[y.toInt().coerceIn(0, h - 1) * w + x.toInt().coerceIn(0, w - 1)]

        // 🔎 el iris: el círculo que por los DOS lados pasa de oscuro (adentro) a claro (afuera)
        val angs = (-40..40 step 8).toList()
        val ca = FloatArray(angs.size) { kotlin.math.cos(Math.toRadians(angs[it].toDouble())).toFloat() }
        val sa = FloatArray(angs.size) { kotlin.math.sin(Math.toRadians(angs[it] + 8.0)).toFloat() }   // (un poco más hacia abajo)
        fun side(x: Float, y: Float, r: Float, sg: Int): Float {
            var t = 0f; val g = maxOf(1.5f, r * 0.09f)
            for (k in ca.indices) {
                val o = at(x + sg * ca[k] * (r + g), y + sa[k] * (r + g)); val i = at(x + sg * ca[k] * (r - g), y + sa[k] * (r - g))
                t += ((o - i) / (o + i + 40f)).coerceIn(-0.25f, 0.35f).let { if (it > 0f) it * pl(x + sg * ca[k] * r * 1.22f, y + sa[k] * r * 1.22f) else it }
            }
            return t / ca.size
        }
        val dkAll = lum.indices.filter { val x = it % w; val y = it / w + ry + 0.5f; x in a0..a1 && y > tl[x] && y < bl[x] }
        if (dkAll.size < 200) return null
        fun low(x: Float, y: Float, r: Float): Float {                     // (y por abajo también, si se ve)
            var t = 0f; var n = 0; val g = maxOf(1.5f, r * 0.09f)
            for (d in 60..120 step 12) { val c = kotlin.math.cos(Math.toRadians(d.toDouble())).toFloat(); val q = kotlin.math.sin(Math.toRadians(d.toDouble())).toFloat()
                val o = at(x + c * (r + g), y + q * (r + g)); val i = at(x + c * (r - g), y + q * (r - g)); t += ((o - i) / (o + i + 40f)).coerceIn(-0.1f, 0.3f); n++ }
            return t / n
        }
        fun score(x: Float, y: Float, r: Float): Float { val l = side(x, y, r, -1); val q = side(x, y, r, 1)
            return minOf(l, q) + 0.35f * (l + q) + 0.5f * low(x, y, r) }
        val st = maxOf(1f, ew / 70f); var best = -9f; var cx = 0f; var cy = 0f; var r = 0f
        var x = a0 + ew * 0.25f
        while (x < a1 - ew * 0.25f) {
            val t = colAt(top, rx + x) - ry; val b = colAt(bot, rx + x) - ry; var y = t + (b - t) * 0.35f
            while (y < t + (b - t) * 0.72f) {
                var q = ew * 0.155f                                        // (más chico sería la pupila, no el iris)
                while (q < minOf(ew * 0.27f, (b - t) * 0.5f)) { val v = score(x, y, q); if (v > best) { best = v; cx = x; cy = y; r = q }; q += st }
                y += st
            }
            x += st
        }
        if (best < 0.2f) return null
        var stp = st / 2
        while (stp >= 0.25f) {
            val bx = cx; val by = cy; val br = r
            for (dx in -1..1) for (dy in -1..1) for (dr in -1..1) { val v = score(bx + dx * stp, by + dy * stp, br + dr * stp)
                if (v > best) { best = v; cx = bx + dx * stp; cy = by + dy * stp; r = br + dr * stp } }
            stp /= 2
        }
// (si no está tan claro, se acepta solo si de verdad hay piel entre tu línea y la pestaña)
        //  (con pestañas postizas largas la línea cruza muchos pelos: ahí basta con que la marca sea bien alta)
        val high = cx.toInt().coerceIn(a0 + 1, a1 - 1).let { (bl[it] - tl[it]) / r } >= 2.6f && best >= 0.21f
        if (best < 0.36f && !high && (best < 0.22f || skinUnder(pw, ph, xs, top, bot, r, get) < 0.6f)) return null
        val ic = cx.toInt().coerceIn(a0 + 1, a1 - 1)
        val tall = bl[ic] - tl[ic]
        if (tall < r * 2.25f) return null                                  // (marca ajustada al ojo: el camino de siempre)

        // 🎨 ¿dibujo? Si el buscador por COLOR (blanco bien separado de la piel) encuentra el mismo iris, es más exacto ahí. En una
        //    foto el blanco del ojo es rosado o está en sombra y ese buscador se equivoca: entonces sigue el de aquí abajo.
        build(pw, ph, xs, top, bot, skin, null, true, false, get)?.let { o ->
            val dd = kotlin.math.hypot(o.cx - rx - cx, o.cy - ry - cy)
            if (dd < o.r * 0.25f && o.r > r * 0.96f && o.r < r * 1.25f) return floatArrayOf(o.cx, o.cy, o.r, 1f)
        }
        return floatArrayOf(cx + rx, cy + ry, r, 0f)
    }

    /**
     * 👁️ (1-ene-2027, entrega 946) EYE_ANY_SHAPE: OJOS RASGADOS (y de cualquier forma). Antes el borde del ojo se dibujaba con un arco
     * pensado para un ojo redondo: en un ojo rasgado, que es más bajo, con la esquina de adentro hacia abajo y el párpado de abajo casi
     * recto, ese arco se salía a la piel. Por eso, al mirar a un lado, el iris asomaba por encima del párpado, quedaba cortado arriba o
     * aparecía un pedazo café. Ahora se sigue el borde VERDADERO de la pestaña y del párpado de abajo, columna por columna, y el blanco
     * que queda a la vista se pinta con los tonos del blanco de ese mismo ojo. false: como en la entrega 945.
     */
    private const val EYE_ANY_SHAPE = true
    private class Edges(val open: FloatArray, val close: FloatArray, val c0: Int, val c1: Int, val eye: FloatArray, val lid: FloatArray)

    /** Curva suave que pasa por los puntos [p] (con peso [wt]) sin alejarse de la forma [base]. */
    private fun settle(base: FloatArray, p: FloatArray, wt: FloatArray, a0: Int, a1: Int, lam: Double, tol: Float): FloatArray {
        val n = a1 - a0 + 1; val z = DoubleArray(n); val k = DoubleArray(n) { 1.0 }
        for (pass in 0..5) {
            // (w + λ·D²ᵀD²) z = w·(p − base): cinco diagonales
            val d = DoubleArray(n); val e = DoubleArray(n); val f = DoubleArray(n); val b = DoubleArray(n)
            for (i in 0 until n) { val q = wt[a0 + i] * k[i]; d[i] = q + 1e-4; b[i] = q * (p[a0 + i] - base[a0 + i]) }
            for (i in 1 until n - 1) { d[i - 1] += lam; d[i] += 4 * lam; d[i + 1] += lam; e[i - 1] -= 2 * lam; e[i] -= 2 * lam; f[i - 1] += lam }
            for (i in 0 until n) {
                if (i + 1 < n) { val m = e[i] / d[i]; d[i + 1] -= m * e[i]; if (i + 2 < n) e[i + 1] -= m * f[i]; b[i + 1] -= m * b[i] }
                if (i + 2 < n) { val m = f[i] / d[i]; d[i + 2] -= m * f[i]; b[i + 2] -= m * b[i] }
            }
            for (i in n - 1 downTo 0) z[i] = (b[i] - (if (i + 1 < n) e[i] * z[i + 1] else 0.0) - (if (i + 2 < n) f[i] * z[i + 2] else 0.0)) / d[i]
            // (un punto que quedó lejos de la curva pesa menos: una pestaña suelta, un brillo)
            for (i in 0 until n) { val q = (p[a0 + i] - base[a0 + i] - z[i]) / tol; k[i] = 1.0 / (1.0 + q * q * q * q) }
        }
        return FloatArray(base.size) { base[it] + z[(it - a0).coerceIn(0, n - 1)].toFloat() }
    }

    /** [up0], [low0] = las curvas de antes (para empezar a buscar); [upY], [lowY] = los bordes encima y debajo del iris. */
    private fun realEdges(w: Int, h: Int, ry: Int, px: IntArray, tl: FloatArray, bl: FloatArray, a0: Int, a1: Int, cx: Float, cy: Float, r: Float,
                          upY: Float, lowY: Float, up0: FloatArray, low0: FloatArray, nose: Int): Edges? {
        if (a1 - a0 < r * 2.2f) return null
        val rb = maxOf(1, (r * 0.045f).toInt())
        val cr = blur(FloatArray(w * h) { rr(px[it]).toFloat() }, w, h, rb); val cg = blur(FloatArray(w * h) { gg(px[it]).toFloat() }, w, h, rb); val cb = blur(FloatArray(w * h) { bb(px[it]).toFloat() }, w, h, rb)
        val l = FloatArray(w * h) { cr[it] * 0.3f + cg[it] * 0.59f + cb[it] * 0.11f }
        val c = FloatArray(w * h) { (cr[it] - cb[it]) / maxOf(l[it], 24f) }               // (cuánto tira a piel: el blanco del ojo casi no tiene color)
        val ic = cx.toInt().coerceIn(a0, a1); val sm = maxOf(2, (r * 0.35f).toInt())
        fun even(v: FloatArray, m: Int): FloatArray { var g = v; repeat(2) { val o = g; g = FloatArray(w) { x -> var t = 0f; for (d in -m..m) t += o[(x + d).coerceIn(a0, a1)]; t / (2 * m + 1) } }; return g }
        // la forma de TU línea (del ojo que marcaste), llevada a la altura del borde de verdad
        val ts = even(FloatArray(w) { tl[it.coerceIn(a0, a1)] - ry }, sm); val bs = even(FloatArray(w) { bl[it.coerceIn(a0, a1)] - ry }, sm)
        val hh = maxOf(bs[ic] - ts[ic], 1f); val su = ((upY - ts[ic]) / hh).coerceIn(0.02f, 0.7f); val sl = ((lowY - ts[ic]) / hh).coerceIn(0.4f, 0.99f)
        val pu = FloatArray(w) { (ts[it] + (bs[it] - ts[it]) * su) * 0.6f + up0[it] * 0.4f }; val pl = FloatArray(w) { maxOf((ts[it] + (bs[it] - ts[it]) * sl) * 0.6f + low0[it] * 0.4f, pu[it]) }

        // ⚪ el blanco de cada lado y 🎨 la piel de debajo, columna por columna
        fun white(sg: Int): FloatArray? {
            val v = ArrayList<Int>()
            for (x in a0..a1) { if (sg * (x - cx) < r * 0.6f) continue
                for (y in (pu[x] + r * 0.2f).toInt()..(pl[x] - r * 0.15f).toInt()) if (y in 0 until h && kotlin.math.hypot(x + 0.5f - cx, y + 0.5f - cy).let { it > r * 1.16f && it < r * 2.1f }) v += y * w + x }
            if (v.size < 12) return null
            val lm = v.map { l[it] }.sorted()[(v.size * 0.8f).toInt()]; val g = v.filter { l[it] > lm * 0.62f }.sortedBy { c[it] }
            if (g.size < 8) return null
            val q = g.take(maxOf(g.size * 2 / 5, 6)); return floatArrayOf(median(q.map { c[it] }), median(q.map { l[it] }))
        }
        val s1 = white(-1); val s2 = white(1); val wl = s1 ?: s2 ?: return null; val wr = s2 ?: s1 ?: return null
        val kc = FloatArray(w); val kl = FloatArray(w)
        for (x in a0..a1) { val p = ((pl[x] + r * 0.2f).toInt()..(pl[x] + r * 0.55f).toInt()).map { it.coerceIn(0, h - 1) * w + x }; kc[x] = median(p.map { c[it] }); kl[x] = median(p.map { l[it] }) }
        val kcs = even(kc, sm); val kls = even(kl, sm)
        // ¿es parte del ojo? 1 = blanco, iris o rincón oscuro · 0 = piel
        val eye = FloatArray(w * h)
        for (x in a0..a1) {
            val t = ((x + 0.5f - (cx - r)) / (2 * r)).coerceIn(0f, 1f); val wc = wl[0] * (1 - t) + wr[0] * t; val gap = kcs[x] - wc; val sure = (gap / 0.07f).coerceIn(0f, 1f)
            val inner = (x - a0).toFloat() / (a1 - a0)
            for (y in 0 until h) { val i = y * w + x
                val pale = sure * (1f - (c[i] - wc) / maxOf(gap, 0.03f)).coerceIn(0f, 1f); val dark = ((kls[x] * 0.86f - l[i]) / (kls[x] * 0.3f)).coerceIn(0f, 1f)
                eye[i] = (pale + dark).coerceIn(0f, 1f) }
        }
        val dl = maxOf(2, (r * 0.13f).toInt())
        fun mean(v: FloatArray, x: Int, y0: Int, y1: Int): Float { var t = 0f; var n = 0; for (y in y0..y1) if (y in 0 until h) { t += v[y * w + x]; n++ }; return if (n == 0) 0f else t / n }

        // ⌣ el párpado de abajo: donde el ojo termina y empieza la piel
        val lowP = FloatArray(w); val lowW = FloatArray(w)
        for (x in a0..a1) {
            var best = 0f; var at = pl[x]; val y0 = maxOf(pl[x] - r * 0.5f, pu[x] + dl).toInt(); val y1 = (pl[x] + r * 0.3f).toInt()
            for (y in y0..y1) { val j = mean(eye, x, y - dl, y - 1) - mean(eye, x, y, y + dl - 1) - 0.3f * kotlin.math.abs(y - pl[x]) / r; if (j > best) { best = j; at = y.toFloat() } }
            lowP[x] = at; lowW[x] = ((best - 0.12f) / 0.4f).coerceIn(0f, 1f)
        }
        // ⌒ la pestaña: el borde de abajo de lo oscuro (a los lados del iris se ve claro; sobre el iris se sabe por el borde de ARRIBA y su grosor)
        val upP = FloatArray(w); val upW = FloatArray(w); val topP = FloatArray(w); val topW = FloatArray(w)
        for (x in a0..a1) {
            var best = 0f; var at = pu[x]
            for (y in (pu[x] - r * 0.45f).toInt()..(pu[x] + r * 0.42f).toInt()) {
                val dk = mean(l, x, y - dl, y - 1); val lt = mean(l, x, y, y + dl - 1)
                val j = maxOf((lt - dk) / 75f, (mean(eye, x, y, y + dl - 1) - mean(eye, x, y - dl, y - 1)) * 0.5f).coerceAtMost(1f) - 0.35f * kotlin.math.abs(y - pu[x]) / r
                if (j > best) { best = j; at = y.toFloat() }
            }
            upP[x] = at; upW[x] = ((best - 0.12f) / 0.45f).coerceIn(0f, 1f) * ((kotlin.math.abs(x + 0.5f - cx) / r - 0.62f) / 0.3f).coerceIn(0f, 1f)
            best = 0f; at = pu[x] - r * 0.3f
            for (y in (pu[x] - r * 0.6f).toInt()..(pu[x] + r * 0.05f).toInt()) { val j = (mean(l, x, y - dl, y - 1) - mean(l, x, y, y + dl - 1)) / 80f - 0.25f * kotlin.math.abs(y - pu[x] + r * 0.25f) / r; if (j > best) { best = j; at = y.toFloat() } }
            topP[x] = at; topW[x] = best
        }
        fun thick(s: Int): Float? { val v = (0..(r * 0.45f).toInt()).map { ic + s * ((r * 0.95f).toInt() + it) }.filter { it in a0..a1 && upW[it] > 0.3f && topW[it] > 0.15f }.map { upP[it] - topP[it] }.filter { it > 0f }
            return if (v.size < 4) null else median(v) }
        val t1 = thick(-1); val t2 = thick(1)
        if (t1 != null || t2 != null) for (x in maxOf(a0, (cx - r * 0.8f).toInt())..minOf(a1, (cx + r * 0.8f).toInt())) {
            val t = ((x + 0.5f - cx) / (1.9f * r) + 0.5f).coerceIn(0f, 1f); val e = topP[x] + (t1 ?: t2!!) * (1 - t) + (t2 ?: t1!!) * t
            val k = ((topW[x] - 0.15f) / 0.4f).coerceIn(0f, 1f) * 0.35f
            if (k > upW[x]) { upP[x] = e; upW[x] = k }
        }
        // (el brillo del ojo está sobre el iris: el párpado va por encima de él)
        val shine = FloatArray(w) { 9e9f }
        for (x in maxOf(a0, (cx - r * 0.75f).toInt())..minOf(a1, (cx + r * 0.75f).toInt())) {
            val v = ((pu[x] - r * 0.35f).toInt()..(cy + r * 0.2f).toInt()).filter { it in 0 until h }; if (v.isEmpty()) continue
            val top = v.maxByOrNull { l[it * w + x] }!!; val hi = l[top * w + x]; val lo = median(((cy + r * 0.25f).toInt()..(cy + r * 0.6f).toInt()).map { l[it.coerceIn(0, h - 1) * w + x] })
            if (hi < lo + 45f || hi < 95f) continue
            var y = top; while (y > 1 && l[(y - 1) * w + x] > lo + (hi - lo) * 0.3f && top - y < r * 0.5f) y--
            // (arriba tiene que volver a ponerse oscuro: si no, es la piel del párpado)
            if (l[maxOf(y - (r * 0.06f).toInt() - 1, 0) * w + x] < lo + (hi - lo) * 0.4f) shine[x] = y - r * 0.05f
        }
        val lam = Math.pow(r * 0.42, 4.0)                                              // (curvas del tamaño del iris, no más chicas)
        val open = settle(pu, upP, upW, a0, a1, lam, r * 0.09f); val close = settle(pl, lowP, lowW, a0, a1, lam * 0.5, r * 0.08f)
        // (si el brillo quedó cortado, la curva entera sube suave en esa parte)
        val lift = (a0..a1).maxOf { if (shine[it] > 8e9f) 0f else open[it] - shine[it] }.coerceIn(0f, r * 0.3f)
        if (lift > 0f) for (x in a0..a1) { val z = ((x + 0.5f - cx) / (r * 1.5f)).coerceIn(-1f, 1f); open[x] -= lift * (1 - z * z) * (1 - z * z) }
        for (x in 0 until w) { val q = x.coerceIn(a0, a1); open[x] = open[q]; close[x] = maxOf(close[q], open[x]) }
        // 📐 las esquinas: hasta donde de verdad hay ojo entre las dos curvas
        fun corner(dir: Int): Int { var x = ic; var bad = 0; var good = ic
            val seenLow = even(lowW, maxOf(2, (r * 0.1f).toInt()))
            while (x in a0..a1 && bad <= r * 0.12f) { val g = close[x] - open[x]; val f = if (g < 2f) 0f else mean(eye, x, open[x].toInt() + 1, close[x].toInt() - 1)
                if (g < r * 0.13f || (f < 0.3f && seenLow[x] < 0.3f && dir != nose && kotlin.math.abs(x - cx) > r)) bad++ else { bad = 0; good = x }; x += dir }
            return good }
        val c0 = corner(-1); val c1 = corner(1)
        if (cx - c0 < r * 0.7f || c1 - cx < r * 0.7f || close[ic] - open[ic] < r * 0.9f) return null
        val calm = settle(pl, lowP, lowW, a0, a1, lam * 8, r * 0.1f)
        val lid = FloatArray(w) { x -> val g = maxOf(calm[x.coerceIn(a0, a1)], close[x] - r * 0.1f) - open[x]; val d = if (x < c0) (c0 - x).toFloat() / maxOf(c0 - a0, 1) else if (x > c1) (x - c1).toFloat() / maxOf(a1 - c1, 1) else 0f
            val s = (1f - d).coerceIn(0f, 1f); open[x] + (if (d > 0f) maxOf(minOf(g, close[if (x < c0) c0 else c1] - open[if (x < c0) c0 else c1]), 0f) else maxOf(g, 0f)) * s * s + r * 0.05f * s * (minOf(x - a0, a1 - x) / (r * 0.4f)).coerceIn(0f, 1f) }
        for (x in 0 until w) { val d = minOf(x - c0, c1 - x) / (r * 0.3f); close[x] = open[x] + (close[x] - open[x]) * (if (d <= 0f) 0f else if (d >= 1f) 1f else kotlin.math.sqrt(d * (2f - d))) }
        return Edges(open, close, c0, c1, eye, lid)
    }

    /** 🔎 Ajusta el círculo del iris a su borde de verdad (donde pasa de oscuro a claro): (centro x, centro y, radio). null = no se ve bien. */
    private fun trueCircle(w: Int, h: Int, l: FloatArray, e: Edges, cx: Float, cy: Float, r: Float): FloatArray? {
        fun at(x: Float, y: Float): Float { val fx = (x - 0.5f).coerceIn(0f, w - 1.01f); val fy = (y - 0.5f).coerceIn(0f, h - 1.01f); val i = fx.toInt(); val j = fy.toInt(); val a = fx - i; val b = fy - j
            return (l[j * w + i] * (1 - a) + l[j * w + i + 1] * a) * (1 - b) + (l[(j + 1) * w + i] * (1 - a) + l[(j + 1) * w + i + 1] * a) * b }
        val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
        for (deg in -45..225 step 3) { val c = kotlin.math.cos(Math.toRadians(deg.toDouble())).toFloat(); val s = kotlin.math.sin(Math.toRadians(deg.toDouble())).toFloat()
            fun free(q: Float): Boolean { val x = (cx + c * q).toInt(); val y = cy + s * q; return x in e.c0..e.c1 && y > e.open[x] + r * 0.07f && y < e.close[x] - r * 0.07f }
            if (!free(r * 1.16f) || !free(r * 0.75f)) continue
            val a = (at(cx + c * r * 0.72f, cy + s * r * 0.72f) + at(cx + c * r * 0.8f, cy + s * r * 0.8f)) / 2; val b = (at(cx + c * r * 1.14f, cy + s * r * 1.14f) + at(cx + c * r * 1.2f, cy + s * r * 1.2f)) / 2
            if (b < a + 22f) continue
            var q = r * 0.78f; while (q < r * 1.16f && at(cx + c * q, cy + s * q) < (a + b) / 2) q += 0.25f
            if (q < r * 1.15f) { xs += cx + c * q; ys += cy + s * q } }
        if (xs.count { it < cx } < 4 || xs.count { it > cx } < 4) return null
        var use = BooleanArray(xs.size) { true }; var o = floatArrayOf(cx, cy, r)
        for (pass in 0..3) {
            val m = Array(3) { DoubleArray(4) }
            for (k in xs.indices) if (use[k]) { val x = (xs[k] - cx).toDouble(); val y = (ys[k] - cy).toDouble(); val v = doubleArrayOf(x, y, 1.0); val z = x * x + y * y
                for (i in 0..2) { for (j in 0..2) m[i][j] += v[i] * v[j]; m[i][3] += v[i] * z } }
            val s = solve3(m) ?: return null; val x0 = s[0] / 2; val y0 = s[1] / 2; val r0 = kotlin.math.sqrt(maxOf(s[2] + x0 * x0 + y0 * y0, 1.0))
            o = floatArrayOf((cx + x0).toFloat(), (cy + y0).toFloat(), r0.toFloat())
            val d = xs.indices.map { kotlin.math.abs(kotlin.math.hypot(xs[it] - o[0], ys[it] - o[1]) - o[2]) }; val lim = maxOf(median(d) * 2.5f, r * 0.02f)
            val nx = BooleanArray(xs.size) { d[it] <= lim }; if (nx.count { it } < 8) break; use = nx
        }
        return if (o[2] in r * 0.8f..r * 1.1f && kotlin.math.hypot(o[0] - cx, o[1] - cy) < r * 0.2f) o else null
    }

    /** ⚪ El blanco de un lado del iris, por alturas (0 = junto a la pestaña, última = junto al párpado de abajo). null = casi no se ve. */
    private fun whiteTones(w: Int, h: Int, px: IntArray, e: Edges, cx: Float, cy: Float, r: Float, sg: Int): Array<FloatArray>? {
        val nb = 12; val v = Array(nb) { ArrayList<Int>() }
        for (x in e.c0..e.c1) { if (sg * (x + 0.5f - cx) <= 0f) continue; val g = e.close[x] - e.open[x]; if (g < r * 0.3f) continue
            for (y in (e.open[x] + 1f).toInt()..(e.close[x] - 1f).toInt()) { if (y !in 0 until h) continue; val i = y * w + x; val d = kotlin.math.hypot(x + 0.5f - cx, y + 0.5f - cy)
                if (d > r * 1.15f && d < r * 1.9f && e.eye[i] > 0.5f) v[((y + 0.5f - e.open[x]) / g * nb).toInt().coerceIn(0, nb - 1)] += px[i] } }
        val have = v.indices.filter { v[it].size >= 4 }; if (have.size < 4) return null
        val raw = Array(nb) { b -> val a = have.lastOrNull { it <= b } ?: have.first(); val z = have.firstOrNull { it >= b } ?: have.last(); val t = if (a == z) 0f else (b - a).toFloat() / (z - a)
            fun m(q: Int) = floatArrayOf(median(v[q].map { rr(it).toFloat() }), median(v[q].map { gg(it).toFloat() }), median(v[q].map { bb(it).toFloat() }))
            val p = m(a); val s = m(z); FloatArray(3) { p[it] * (1 - t) + s[it] * t } }
        // (arriba, la sombra de la pestaña: suave, nunca café ni negra)
        val mid = FloatArray(3) { q -> median((3..8).map { raw[it][q] }) }
        for (b in 0 until nb) for (q in 0..2) raw[b][q] = raw[b][q].coerceIn(mid[q] * (if (b == 0) 0.62f else 0.72f), mid[q] * 1.12f)
        val lm = mid[0] * 0.3f + mid[1] * 0.59f + mid[2] * 0.11f
        for (b in 0 until nb) { val g = (raw[b][0] * 0.3f + raw[b][1] * 0.59f + raw[b][2] * 0.11f) / maxOf(lm, 1f); for (q in 0..2) raw[b][q] = raw[b][q] * 0.35f + mid[q] * g * 0.65f }
        return Array(nb) { b -> FloatArray(3) { (raw[maxOf(b - 1, 0)][it] + 2 * raw[b][it] + raw[minOf(b + 1, nb - 1)][it]) / 4f } }
    }

    /** Recorta el ojo de una FOTO marcada por fuera, con el iris [c] ya encontrado: abertura, blanco, iris, párpado y pestaña. */
    private fun outerCut(pw: Int, ph: Int, xs: FloatArray, top: FloatArray, bot: FloatArray, skin: Int, c: FloatArray, photo: Boolean, tight: Boolean, get: (Int, Int, Int, Int) -> IntArray): Cut? {
        val cols = xs.size; val dc = (xs[cols - 1] - xs[0]) / (cols - 1)
        val ex0 = xs[0] - dc / 2; val ex1 = xs[cols - 1] + dc / 2; val ew = ex1 - ex0
        var eh = 0f; var tMin = Float.MAX_VALUE; var bMax = -Float.MAX_VALUE
        for (q in 0 until cols) { eh = maxOf(eh, bot[q] - top[q]); tMin = minOf(tMin, top[q]); bMax = maxOf(bMax, bot[q]) }
        if (ew < 40f || eh < ew * (if (tight) 0.18f else 0.3f)) return null
        val u = (ew / 185f).coerceAtLeast(0.6f)
        val side = if (photo) ew * 0.14f else 0f
        val rx = (ex0 - 3 - side).toInt().coerceIn(0, pw - 1); val ry = (tMin - 3 - ew * (if (photo) 0.34f else 0.2f)).toInt().coerceIn(0, ph - 1)
        val w = (ex1 + 3 + side).toInt().coerceIn(0, pw - 1) - rx + 1; val h = (bMax + 3 + (if (photo) ew * 0.24f else 0f)).toInt().coerceIn(0, ph - 1) - ry + 1
        if (w < 30 || h < 12) return null
        val px = get(rx, ry, w, h)
        fun colAt(v: FloatArray, x: Float): Float { val f = ((x - xs[0]) / dc).coerceIn(0f, cols - 1f); val i = f.toInt().coerceAtMost(cols - 2); val t = f - i
            return v[i] * (1 - t) + v[i + 1] * t }
        val tl = FloatArray(w) { colAt(top, rx + it + 0.5f) }; val bl = FloatArray(w) { colAt(bot, rx + it + 0.5f) }
        val lum = FloatArray(w * h) { val c = px[it]; rr(c) * 0.3f + gg(c) * 0.59f + bb(c) * 0.11f }
        val a0 = (ex0 - rx).toInt().coerceIn(0, w - 1); val a1 = (ex1 - rx).toInt().coerceIn(0, w - 1)
        // (la luz, suavizada: para no perderse con pestañas sueltas ni con el granito de la imagen)
        val rb = maxOf(1, (1.2f * u).toInt()); val lb = blur(lum, w, h, rb)
        fun at(x: Float, y: Float): Float = lb[y.toInt().coerceIn(0, h - 1) * w + x.toInt().coerceIn(0, w - 1)]
        val cx = c[0] - rx; val cy = c[1] - ry; val r = c[2]
        val ic = cx.toInt().coerceIn(a0 + 1, a1 - 1)

        // ⌣ el párpado de abajo: donde termina el iris (o donde lo corta el párpado)
        fun med(v: List<Float>): Float = median(v)
        val inner = med((-6..6).flatMap { a -> listOf(0.55f, 0.75f).map { q -> at(cx + a / 6f * r * 0.5f, cy + q * r) } })
        val lowPts = (-5..5).mapNotNull { a -> val q = cx + a / 5f * r * 0.4f
            val out = at(q, cy + r * 1.3f); if (out < inner + 12f) null else {
                var y = cy + r * 0.45f; while (y < cy + r * 1.25f && at(q, y) < inner + (out - inner) * 0.6f) y += 0.5f; y } }
        val lowY = (if (lowPts.size >= 4) med(lowPts) else cy + r).coerceIn(cy + r * 0.55f, cy + r * 1.06f) + r * 0.05f
        // ¿adentro de la marca sobra piel arriba o abajo del ojo?
        if (!tight && bl[ic] - ry - lowY < r * 0.12f && cy - r * 0.75f - (tl[ic] - ry) < r * 0.6f) return null

        // ⌒ el borde de abajo de la pestaña: de lo más oscuro hacia lo claro
        fun lashEnd(xi: Int, y0: Float, y1: Float): Float? {
            val f = y0.toInt().coerceIn(0, h - 2); val t = y1.toInt().coerceIn(f + 1, h - 1)
            var dk = f; for (y in f..t) if (lb[y * w + xi] < lb[dk * w + xi]) dk = y
            val lo = lb[dk * w + xi]; var hi = lo; for (y in dk..minOf(t + (r * 0.25f).toInt(), h - 1)) hi = maxOf(hi, lb[y * w + xi])
            if (hi - lo < 18f) return null
            var y = dk; while (y < h - 1 && lb[y * w + xi] < lo + (hi - lo) * 0.42f) y++
            return y.toFloat()
        }
        val upPts = ArrayList<Float>()
        for (q in listOf(-0.8f, -0.7f, -0.6f, -0.5f, 0.5f, 0.6f, 0.7f, 0.8f))
            lashEnd((cx + q * r).toInt().coerceIn(a0, a1), cy - r * 1.2f, cy - r * 0.25f)?.let { upPts += it - q * q * r * 0.12f }
        // (947: en la foto de una persona se mira desde ADENTRO del ojo hacia arriba: lo primero oscuro encima del blanco es la pestaña, no el pliegue)
        val inUp = if (!photo) emptyList() else listOf(-1, 1).mapNotNull { sg ->
            val v = (0..9).mapNotNull { k -> val q = 1.06f + k * 0.06f; val xi = (cx + sg * q * r).toInt()
                if (xi !in a0..a1) null else { val yb = ((cy - r * 0.4f).toInt()..(cy + r * 0.55f).toInt()).filter { it in 0 until h }.maxByOrNull { lb[it * w + xi] } ?: 0; val hi = lb[yb * w + xi]
                    val top = maxOf((cy - r * 1.35f).toInt(), 1); var y = yb; while (y > top && lb[y * w + xi] > hi * 0.6f) y--
                    if (y <= top) null else { var d = 0; while (d < r * 0.2f && y - d > 1 && lb[(y - d) * w + xi] > hi * 0.5f) d++; if (lb[(y - d) * w + xi] > hi * 0.5f) null else y + 1f - q * q * r * 0.14f } } }
            if (v.size >= 4) med(v) else null }
        val upY = (if (inUp.isNotEmpty()) inUp.average().toFloat() else if (upPts.size >= 3) med(upPts) else cy - r * 0.72f).coerceIn(cy - r * 1.05f, cy - r * 0.3f)
        val yl = (tl[a0] + bl[a0]) / 2f - ry; val yr = (tl[a1] + bl[a1]) / 2f - ry
        fun arc(xi: Int, y0: Float): Float { val left = xi < ic; val e = if (left) yl else yr
            val t = kotlin.math.abs(xi - ic).toDouble() / maxOf(if (left) ic - a0 else a1 - ic, 1)
            return e + (y0 - e) * (1f - Math.pow(t, 1.9).toFloat()) }
        // (una sola curva suave por todos los puntos del borde, amarrada a las dos puntas de tu marca)
        val m = Array(5) { DoubleArray(6) }
        fun add(xi: Float, y: Float, wt: Double) { val t = ((xi - (a0 + a1) / 2f) / ((a1 - a0) / 2f)).toDouble(); val p = DoubleArray(5); p[0] = 1.0; for (k in 1..4) p[k] = p[k - 1] * t
            for (i in 0..4) { for (j in 0..4) m[i][j] += wt * p[i] * p[j]; m[i][5] += wt * p[i] * y } }
        val sx = maxOf(1, (ew / 90f).toInt())
        for (xi in a0..a1 step sx) {
            val g = arc(xi, upY); add(xi.toFloat(), g, 0.25)
            val d = kotlin.math.abs(xi - cx)
            if (d < r * 0.42f) continue                                    // (la pupila se confunde con la pestaña)
            lashEnd(xi, g - r * 0.4f, g + r * 0.25f)?.let { if (kotlin.math.abs(it - g) < r * 0.38f) add(xi.toFloat(), it, 1.0) }
        }
        add(a0.toFloat(), yl, 12.0); add(a1.toFloat(), yr, 12.0)
        val co = solveN(m) ?: return null
        val open = FloatArray(w); val close = FloatArray(w)
        for (xi in 0 until w) { val t = ((xi.coerceIn(a0, a1) - (a0 + a1) / 2f) / ((a1 - a0) / 2f)).toDouble(); var y = 0.0; for (k in 4 downTo 0) y = y * t + co[k]
            open[xi] = y.toFloat(); close[xi] = maxOf(arc(xi.coerceIn(a0, a1), lowY), open[xi]) }
        if (photo) runCatching { realEdges(w, h, ry, px, tl, bl, a0, a1, cx, cy, r, upY, lowY, open, close, if (kotlin.math.abs(cx + rx - pw / 2f) < ew * 0.3f) 0 else if (cx + rx < pw / 2f) 1 else -1) }.getOrNull()?.let { e ->
            realCut(pw, ph, xs, skin, rx, ry, w, h, px, lum, tl, bl, ex0, ex1, a0, a1, cx, cy, r, u, e, tight, get)?.let { return it } }
        if (photo) return null

        // 👁️ la abertura, el blanco de cada lado (por filas) y el iris entero
        val fe = (ew * 0.008f).coerceIn(1f, 5f); val ap = FloatArray(w * h)
        for (y in 0 until h) for (xi in a0..a1) ap[y * w + xi] = ((y + 0.5f - open[xi]) / fe).coerceIn(0f, 1f) * ((close[xi] - y) / fe).coerceIn(0f, 1f)
        fun white(sg: Int): Array<FloatArray>? {
            val rows = arrayOfNulls<FloatArray>(h)
            for (y in 0 until h) { val v = ArrayList<Int>()
                for (xi in a0..a1) { val i = y * w + xi
                    if (ap[i] < 0.99f || sg * (xi + 0.5f - cx) <= 0f) continue
                    val d = kotlin.math.hypot(xi + 0.5f - cx, y + 0.5f - cy)
                    if (d > r * 1.14f && d < r * 1.42f) v += px[i] }
                if (v.size >= 3) rows[y] = floatArrayOf(median(v.map { rr(it).toFloat() }), median(v.map { gg(it).toFloat() }), median(v.map { bb(it).toFloat() })) }
            val have = rows.indices.filter { rows[it] != null }
            if (have.size < 3) return null
            val fullR = Array(h) { y -> val a = have.lastOrNull { it <= y } ?: have.first(); val b = have.firstOrNull { it >= y } ?: have.last()
                val t = if (b == a) 0f else (y - a).toFloat() / (b - a); FloatArray(3) { rows[a]!![it] * (1 - t) + rows[b]!![it] * t } }
            val rad = maxOf(2, (r * 0.12f).toInt())
            return Array(h) { y -> FloatArray(3) { k -> var t = 0f; var n = 0f
                for (d in -rad..rad) { val g = rad + 1f - kotlin.math.abs(d); t += fullR[(y + d).coerceIn(0, h - 1)][k] * g; n += g }; t / n } }
        }
        val s1 = white(-1); val s2 = white(1); val wl = s1 ?: s2 ?: return null; val wr = s2 ?: s1 ?: return null
        val see0 = IntArray(w) { -1 }; val see1 = IntArray(w) { -1 }
        for (y in 0 until h) for (xi in 0 until w) if (ap[y * w + xi] >= 0.99f) { if (see0[xi] < 0) see0[xi] = y; see1[xi] = y }
        val okc = (0 until w).filter { see0[it] >= 0 && see1[it] - see0[it] >= 2 }; if (okc.isEmpty()) return null
        val fill = IntArray(w * h); val iris = IntArray(w * h); val mask = IntArray(w * h)
        for (xi in 0 until w) {
            val sxx = okc.minByOrNull { kotlin.math.abs(it - xi) }!!; val t = ((xi + 0.5f - (cx - r * 1.1f)) / (2.2f * r)).coerceIn(0f, 1f)
            for (y in 0 until h) { val i = y * w + xi; val d = kotlin.math.hypot(xi + 0.5f - cx, y + 0.5f - cy)
                mask[i] = argb(ap[i], 255f, 255f, 255f)
                val hole = ((r * 1.2f + 1f - d) / (r * 0.12f)).coerceIn(0f, 1f)
                if (hole > 0f) fill[i] = argb(hole, wl[y][0] * (1 - t) + wr[y][0] * t, wl[y][1] * (1 - t) + wr[y][1] * t, wl[y][2] * (1 - t) + wr[y][2] * t)
                val al = ((r * 1.07f - d) / maxOf(1.2f, r * 0.07f)).coerceIn(0f, 1f)
                if (al > 0f) { val t0 = see0[sxx] + 1; val b0 = maxOf(see1[sxx] - 1, t0)
                    val yy = (when { y < t0 -> minOf(2 * t0 - y, b0); y > b0 -> maxOf(2 * b0 - y, t0); else -> y }).coerceIn(0, h - 1); val c = px[yy * w + sxx]
                    iris[i] = argb(al, rr(c).toFloat(), gg(c).toFloat(), bb(c).toFloat()) } } }
        val lid = runCatching { lidOf(pw, ph, rx, ry, w, h, px, lum, tl, bl, ex0, ex1, open, close, a0, a1, a0, a1, true, u, skin, get) }.getOrNull()
        val inset = ew * 0.1f                                              // (las puntas de la marca quedan por fuera del ojo)
        return Cut(rx, ry, w, h, fill, iris, mask, cx + rx, cy + ry, r, ex0 + inset, ex1 - inset, lid)
    }

    /**
     * 👁️ (1-ene-2027, entrega 951) EYE_NATURAL: EL BLANCO NATURAL, SIN RASTRO DEL COLOR DEL IRIS. Al mover el iris, el lugar que dejaba se pintaba con
     * una mezcla de los dos lados del ojo, sombras incluidas: quedaba una mancha gris o verde agua al lado del blanco de la foto. Ahora se pinta con el
     * blanco de la MISMA foto que está justo al lado, a la misma altura, con la misma luz y sin el reflejo del iris. El resto del blanco no se toca.
     * Además, para que el ojo no parezca salirse: el iris pasa por debajo de la pestaña (en la esquina se dibujaba encima de su sombra), toma la
     * sombra que hay en ese lado y siempre deja un poco de blanco antes de la esquina. false: como en la entrega 950.
     */
    private const val EYE_NATURAL = true

    /**
     * ✨ (1-ene-2027, entrega 952) El BRILLO del ojo, aparte del iris. En un ojo de verdad el reflejo de la luz casi no se mueve cuando el ojo gira: queda
     * hacia el centro. Si va pegado al iris, el ojo parece mirar derecho aunque esté corrido, y los dos ojos parecen mirar distinto.
     * Devuelve (el iris sin el brillo, el brillo solo) o null si no hay un brillo claro.
     */
    private fun splitGlow(w: Int, h: Int, iris: IntArray, cx: Float, cy: Float, r: Float): Pair<IntArray, IntArray>? {
        fun lm(c: Int) = rr(c) * 0.3f + gg(c) * 0.59f + bb(c) * 0.11f
        val nr = 24; val rings = Array(nr) { ArrayList<Float>() }; val at = IntArray(w * h) { -1 }
        for (y in (cy - r).toInt()..(cy + r).toInt()) for (x in (cx - r).toInt()..(cx + r).toInt()) { if (x !in 0 until w || y !in 0 until h) continue; val i = y * w + x; val d = kotlin.math.hypot(x + 0.5f - cx, y + 0.5f - cy) / r
            if (d < 0.96f && (iris[i] ushr 24) == 255) { at[i] = (d * nr).toInt().coerceAtMost(nr - 1); rings[at[i]] += lm(iris[i]) } }
        val mid = FloatArray(nr); for (q in 0 until nr) mid[q] = if (rings[q].size > 3) median(rings[q]) else if (q > 0) mid[q - 1] else 20f
        // lo mucho más claro que el resto del iris a esa misma distancia del centro, y lo que está pegado a eso
        val on = BooleanArray(w * h); val pend = ArrayList<Int>(); val tops = ArrayList<Int>(); val area = Math.PI.toFloat() * r * r
        for (i in at.indices) if (at[i] >= 0 && lm(iris[i]) - mid[at[i]] > 75f) { on[i] = true; pend += i; tops += i }
        if (tops.size < maxOf(6f, area * 0.002f)) return null
        while (pend.isNotEmpty()) { val i = pend.removeAt(pend.size - 1); for (n in intArrayOf(i - 1, i + 1, i - w, i + w)) if (n in at.indices && !on[n] && at[n] >= 0 && lm(iris[n]) - mid[at[n]] > 24f) { on[n] = true; pend += n } }
        if (on.count { it } > area * 0.2f) return null
        val gr = maxOf(1, (r * 0.045f).toInt()); val m = BooleanArray(w * h)
        for (i in on.indices) if (on[i]) for (dy in -gr..gr) for (dx in -gr..gr) { val n = i + dy * w + dx; if (n in at.indices && at[n] >= 0) m[n] = true }
        // debajo del brillo: el mismo iris a la misma distancia del centro, de un lado y del otro
        fun side(ro: Float, an: Float, sg: Int): Pair<Int, Float>? { var k = 2; while (k < 160) { val t = an + sg * k * 0.01745f; val xx = (cx + ro * kotlin.math.cos(t)).toInt(); val yy = (cy + ro * kotlin.math.sin(t)).toInt()
            if (xx in 1 until w - 1 && yy in 1 until h - 1) { val n = yy * w + xx; if (at[n] >= 0 && !m[n]) { var a = 0f; var b = 0f; var c = 0f; var z = 0; for (q in intArrayOf(n, n - 1, n + 1, n - w, n + w)) if (at[q] >= 0 && !m[q]) { a += rr(iris[q]); b += gg(iris[q]); c += bb(iris[q]); z++ }; return argb(1f, a / z, b / z, c / z) to k.toFloat() } }
            k += 2 }; return null }
        val pk = tops.sortedBy { lm(iris[it]) }.let { it.subList((it.size * 0.6f).toInt(), it.size) }; val pr = pk.map { rr(iris[it]) }.average().toFloat(); val pg = pk.map { gg(iris[it]) }.average().toFloat(); val pb = pk.map { bb(iris[it]) }.average().toFloat(); val pl = pr * 0.3f + pg * 0.59f + pb * 0.11f
        val out = iris.copyOf(); val glow = IntArray(w * h)
        for (i in m.indices) if (m[i]) { val x = i % w + 0.5f - cx; val y = i / w + 0.5f - cy; val ro = kotlin.math.hypot(x, y); val an = kotlin.math.atan2(y, x); val a = side(ro, an, -1); val b = side(ro, an, 1)
            if (a == null && b == null) continue
            val c = if (a == null) b!!.first else if (b == null) a.first else { val t = a.second / (a.second + b.second); argb(1f, rr(a.first) * (1 - t) + rr(b.first) * t, gg(a.first) * (1 - t) + gg(b.first) * t, bb(a.first) * (1 - t) + bb(b.first) * t) }
            out[i] = c; val l = lm(c); glow[i] = argb(((lm(iris[i]) - l) / maxOf(pl - l, 20f)).coerceIn(0f, 1f), pr, pg, pb) }
        return out to glow
    }

    /** Cambia lo de [fill] (ver EYE_NATURAL). Devuelve (dónde empieza, dónde termina el ojo, la sombra de los lados) o null si casi no se ve blanco. */
    private fun naturalEye(w: Int, h: Int, px: IntArray, lum: FloatArray, e: Edges, cx: Float, cy: Float, r: Float, fe: Float, fill: IntArray, mask: IntArray): Triple<Float, Float, IntArray>? {
        val open = e.open; val close = e.close; val lb = blur(lum, w, h, maxOf(1, (r * 0.04f).toInt()))
        fun soft(v: Float): Float { val q = v.coerceIn(0f, 1f); return q * q * (3 - 2 * q) }
        // lo claro de cada columna (sin el borde húmedo de abajo ni la sombra de arriba)
        val clear = FloatArray(w) { x -> if (x !in e.c0..e.c1) 0f else { val a = (open[x] + r * 0.06f).toInt().coerceIn(0, h - 1); val b = (close[x] - r * 0.14f).toInt().coerceIn(0, h - 1)
            if (b - a < 2) 0f else { val s = FloatArray(b - a + 1) { lb[(a + it) * w + x] }; s.sort(); s[(s.size * 0.75f).toInt().coerceAtMost(s.size - 1)] } } }
        // hasta dónde llega el ojo de cada lado: donde el blanco se acaba (ahí empieza la pestaña o el lagrimal)
        val near = FloatArray(2); val end = FloatArray(2)
        for (sd in 0..1) { val g = if (sd == 0) -1 else 1; var k = (r * 1.06f).toInt(); while (k < r * 1.55f) { near[sd] = maxOf(near[sd], clear[(cx + g * k).toInt().coerceIn(0, w - 1)]); k++ }
            var x = (cx + g * r * 1.1f).toInt(); var last = x; var miss = 0; while (x in e.c0..e.c1 && miss < r * 0.14f) { if (clear[x] > near[sd] * 0.5f) { last = x; miss = 0 } else miss++; x += g }
            end[sd] = if (sd == 0) minOf(last.toFloat(), cx - r * 1.12f).coerceAtLeast(e.c0.toFloat()) else maxOf(last.toFloat(), cx + r * 1.12f).coerceAtMost(e.c1.toFloat()) }
        // ⚪ el blanco de cada lado, junto al iris, por alturas (0 = junto a la pestaña)
        val nb = 10; val tone = arrayOfNulls<Array<FloatArray>>(2); val tint = arrayOfNulls<FloatArray>(2); val own = ArrayList<Int>()
        fun mean(l: List<Int>) = FloatArray(3) { q -> l.sumOf { val c = px[it]; if (q == 0) rr(c) else if (q == 1) gg(c) else bb(c) } / maxOf(l.size, 1).toFloat() }
        fun lm(c: FloatArray) = maxOf(c[0] * 0.3f + c[1] * 0.59f + c[2] * 0.11f, 1f)
        fun hue(c: FloatArray) = FloatArray(3) { c[it] / lm(c) - 1f }
        for (y in (cy - r * 0.2f).toInt()..(cy + r * 0.7f).toInt()) for (x in (cx - r).toInt()..(cx + r).toInt()) { if (x !in 0 until w || y !in 0 until h) continue; val d = kotlin.math.hypot(x + 0.5f - cx, y + 0.5f - cy); if (d > r * 0.5f && d < r * 0.85f) own += y * w + x }
        for (sd in 0..1) {
            var v = Array(nb) { ArrayList<Int>() }; var have = emptyList<Int>(); val far = ArrayList<Int>()
            for (lim in floatArrayOf(1.4f, 1.7f, 2.1f)) { v = Array(nb) { ArrayList() }; far.clear()
                for (x in (if (sd == 0) end[0].toInt()..cx.toInt() else cx.toInt()..end[1].toInt())) { if (x !in 0 until w) continue; val g = close[x] - open[x]; if (g < r * 0.3f) continue
                    for (y in (open[x] + 1f).toInt()..(close[x] - 1f).toInt()) { if (y !in 0 until h) continue; val d = kotlin.math.hypot(x + 0.5f - cx, y + 0.5f - cy) / r
                        if (d > 1.08f && d < lim) v[((y + 0.5f - open[x]) / g * nb).toInt().coerceIn(0, nb - 1)] += y * w + x
                        if (d > 1.3f && d < 1.7f && lb[y * w + x] > near[sd] * 0.75f) far += y * w + x } }
                have = v.indices.filter { v[it].size >= 4 }; if (have.size >= 4) break }
            if (have.size < 4) continue
            val each = have.associateWith { b -> val s = v[b].sortedBy { lb[it] }; val q = if (near[sd] < near[1 - sd] * 0.72f) 0.25f else 0.5f; mean(s.subList((s.size * q).toInt(), maxOf((s.size * (if (q < 0.5f) 0.75f else 0.92f)).toInt(), (s.size * q).toInt() + 1))) }
            val raw = Array(nb) { b -> val a = have.lastOrNull { it <= b } ?: have.first(); val z = have.firstOrNull { it >= b } ?: have.last(); val t = if (a == z) 0f else (b - a).toFloat() / (z - a); FloatArray(3) { each.getValue(a)[it] * (1 - t) + each.getValue(z)[it] * t } }
            // (el reflejo del iris: lo que el blanco de al lado tiene de más de ese color, comparado con el blanco de un poco más afuera)
            if (own.size >= 12 && far.size >= 12) { val hi = hue(mean(own)); val hf = hue(mean(far)); val dv = FloatArray(3) { hi[it] - hf[it] }; val n = kotlin.math.sqrt(dv[0] * dv[0] + dv[1] * dv[1] + dv[2] * dv[2])
                if (n > 0.02f && hf.maxOf { kotlin.math.abs(it) } < 0.14f) for (c in raw) { val hc = hue(c); val l = lm(c); val more = (0..2).sumOf { ((hc[it] - hf[it]) * dv[it] / n).toDouble() }.toFloat(); if (more > 0f) for (q in 0..2) c[q] -= l * more * 0.5f * dv[q] / n } }
            // (el blanco más limpio de ese lado: lo claro, a media altura, con menos color)
            val pale = ArrayList<Int>(); for (x in (if (sd == 0) end[0].toInt()..cx.toInt() else cx.toInt()..end[1].toInt())) { if (x !in 0 until w) continue; val g = close[x] - open[x]; if (g < r * 0.3f) continue
                for (y in (open[x] + g * 0.22f).toInt()..(open[x] + g * 0.8f).toInt()) { if (y !in 0 until h) continue; val d = kotlin.math.hypot(x + 0.5f - cx, y + 0.5f - cy) / r; if (d > 1.08f && d < 1.8f && lb[y * w + x] > near[sd] * 0.7f) pale += y * w + x } }
            fun one(i: Int) = floatArrayOf(rr(px[i]).toFloat(), gg(px[i]).toFloat(), bb(px[i]).toFloat())
            tint[sd] = if (pale.size >= 12) { val s = pale.map { i -> i to hue(one(i)).sumOf { (it * it).toDouble() } }.sortedBy { it.second }.map { it.first }; hue(mean(s.subList((s.size * 0.1f).toInt(), maxOf((s.size * 0.45f).toInt(), (s.size * 0.1f).toInt() + 1)))) }
                else hue(FloatArray(3) { q -> (3..7).sumOf { raw[it][q].toDouble() }.toFloat() / 5f })
            tone[sd] = Array(nb) { b -> FloatArray(3) { (raw[maxOf(b - 1, 0)][it] + 2 * raw[b][it] + raw[minOf(b + 1, nb - 1)][it]) / 4f } } }
        val tl = tone[0] ?: tone[1] ?: return null; val tr = tone[1] ?: tone[0] ?: return null
        // (cada lado con su blanco; si un lado está en sombra, se va aclarando hacia el centro: la sombra nunca ensucia el lado claro)
        val l0 = (3..7).sumOf { lm(tl[it]).toDouble() }.toFloat(); val l1 = (3..7).sumOf { lm(tr[it]).toDouble() }.toFloat(); val lean = ((l1 - l0) / (maxOf(l0, l1) * 0.35f)).coerceIn(-1f, 1f)
        val from = -0.6f - 0.5f * maxOf(lean, 0f) + 0.5f * maxOf(-lean, 0f); val to = 0.6f + 0.5f * maxOf(-lean, 0f) - 0.5f * maxOf(lean, 0f)
        // 🔄 (entrega 952) el borde de arriba hacia las puntas: donde la sombra de la pestaña se confundía con el ojo, va bajando hasta la esquina
        val a0 = r * 0.95f; val top = open.copyOf()
        for (x in e.c0..e.c1) { val sd = if (x + 0.5f < cx) 0 else 1; val k = if (sd == 0) e.c0 else e.c1; val a = kotlin.math.abs(x + 0.5f - cx); val m = kotlin.math.abs(k + 0.5f - cx); if (a <= a0 || m <= r * 1.2f) continue
            val y0 = open[(cx + (if (sd == 0) -a0 else a0)).toInt().coerceIn(0, w - 1)]; val yk = close[(k + (if (sd == 0) 1 else -1) * r * 0.16f).toInt().coerceIn(0, w - 1)] - r * 0.05f; if (yk <= y0) continue
            val tp = yk - (yk - y0) * (1f - Math.pow(((a - a0) / (m - a0)).coerceIn(0f, 1f).toDouble(), 1.6).toFloat()); if (tp <= open[x] + 0.3f) continue; top[x] = tp
            for (y in 0 until h) { val i = y * w + x; val ap = ((y + 0.5f - tp) / fe + 0.5f).coerceIn(0f, 1f); if (ap < 1f) mask[i] = argb((mask[i] ushr 24) / 255f * ap, 255f, 255f, 255f) } }
        // 🌘 la sombra de los lados, por columnas
        val sm = maxOf(2, (r * 0.14f).toInt()); val ref = maxOf(near[0], near[1], 1f); var side = FloatArray(w) { x -> (1f - clear[x] / ref).coerceIn(0f, 0.5f) }
        repeat(2) { val o = side; side = FloatArray(w) { x -> var a = 0f; for (d in -sm..sm) a += o[(x + d).coerceIn(0, w - 1)]; a / (2 * sm + 1) } }
        val shade = IntArray(w * h); val tall = maxOf(median(listOf(-1, 1).flatMap { g -> (108..140 step 4).map { (cx + g * r * it / 100f).toInt() }.filter { it in e.c0..e.c1 }.map { close[it] - open[it] } }.ifEmpty { listOf(r) }), r * 0.5f)
        // (donde el ojo es más abierto, lo que sobra de alto se llena con lo más blanco)
        val best = (if (l1 >= l0) tr else tl).let { s -> val m = s.maxOf { lm(it) }; (s.indexOfFirst { lm(it) >= m * 0.97f } + 0.5f) / nb }
        // (la luz: la de cada lado, a la misma altura)
        val ll = FloatArray(nb) { lm(tl[it]) }; val lr = FloatArray(nb) { lm(tr[it]) }; var light = FloatArray(w * h)
        for (x in 0 until w) { val xx = x.coerceIn(e.c0, e.c1); val g = maxOf(close[xx] - open[xx], 1f); val t = (((x + 0.5f - cx) / r - from) / (to - from)).coerceIn(0f, 1f)
            for (y in 0 until h) { val dt = y + 0.5f - open[xx]; val db = close[xx] - y - 0.5f; val rel = if (g <= tall) dt / g else if (dt < tall * best) dt / tall else if (db < tall * (1f - best)) 1f - db / tall else best
                val f = (rel * nb - 0.5f).coerceIn(0f, nb - 1.001f); val b = f.toInt(); val z = f - b; light[y * w + x] = (ll[b] * (1 - z) + ll[b + 1] * z) * (1 - t) + (lr[b] * (1 - z) + lr[b + 1] * z) * t } }
        repeat(2) { light = blur(light, w, h, maxOf(1, (r * 0.08f).toInt())) }
        // (el tono: el de cada lado junto a la foto, y hacia el centro el más limpio de los dos)
        // (y nunca verdoso: el verde jamás por encima del rojo y el azul)
        for (c in tint) if (c != null) { val over = c[1] - ((c[0] + c[2]) / 2f - 0.01f); if (over > 0f) { c[1] -= over; for (q in 0..2) c[q] += over * 0.59f } }
        val hl = tint[0] ?: tint[1] ?: return null; val hr = tint[1] ?: tint[0] ?: return null
        val pure = if (hl.sumOf { (it * it).toDouble() } < hr.sumOf { (it * it).toDouble() }) hl else hr
        for (x in 0 until w) { val a = kotlin.math.abs(x + 0.5f - cx) / r; val mine = if (x + 0.5f < cx) hl else hr; val u = soft(1.15f - a); val tc = FloatArray(3) { mine[it] * (1 - u) + pure[it] * u }
            val dim = side[x] * soft((a - 0.85f) / 0.3f)
            for (y in 0 until h) { val i = y * w + x; val d = kotlin.math.hypot(x + 0.5f - cx, y + 0.5f - cy)
                shade[i] = argb(1f - (1f - dim) * (1f - 0.42f * (1f - soft((y + 0.5f - top[x]) / (r * 0.42f)))), 12f, 7f, 6f)     // (952: y la del párpado, que no se mueve con el iris)
                val hole = if ((if (x + 0.5f < cx) lean else -lean) > 0.6f) soft((r * 1.5f - d) / (r * 0.47f)) else soft((r * 1.46f - d) / (r * 0.34f)); if (hole <= 0f) { fill[i] = 0; continue }
                val l = light[i]; fill[i] = argb(hole, l * (1f + tc[0]), l * (1f + tc[1]), l * (1f + tc[2])) } }
        // (hasta dónde puede llegar el borde del iris al girar: casi la esquina, o un poco más allá de donde se acaba el blanco)
        return Triple(maxOf(e.c0 + r * 0.2f, end[0] - r * 0.3f), minOf(e.c1 - r * 0.2f, end[1] + r * 0.3f), shade)
    }

    /** 👁️ (entrega 946) Abertura, blanco, iris y párpado con las curvas reales [e]. */
    private fun realCut(pw: Int, ph: Int, xs: FloatArray, skin: Int, rx: Int, ry: Int, w: Int, h: Int, px: IntArray, lum: FloatArray, tl: FloatArray, bl: FloatArray, ex0: Float, ex1: Float,
                        a0: Int, a1: Int, cx0: Float, cy0: Float, r0: Float, u: Float, e: Edges, tight: Boolean, get: (Int, Int, Int, Int) -> IntArray): Cut? {
        val open = e.open; val close = e.close
        val o = trueCircle(w, h, blur(lum, w, h, maxOf(1, (r0 * 0.03f).toInt())), e, cx0, cy0, r0) ?: (if (tight) return null else floatArrayOf(cx0, cy0, r0)); val cx = o[0]; val cy = o[1]; val r = o[2]
        val fe = ((ex1 - ex0) * 0.008f).coerceIn(1f, 5f); val s1 = whiteTones(w, h, px, e, cx, cy, r, -1); val s2 = whiteTones(w, h, px, e, cx, cy, r, 1)
        val wl = s1 ?: s2 ?: return null; val wr = s2 ?: s1 ?: return null; val nb = wl.size
        val fill = IntArray(w * h); val iris = IntArray(w * h); val mask = IntArray(w * h); val skip = maxOf(1f, r * 0.05f)
        // (arriba, lo del iris que tapa el párpado se completa con la mitad de abajo, que no tiene brillo, a la misma luz)
        fun seen(x: Int, y: Float): Boolean = x in e.c0..e.c1 && y > open[x] + skip && y < close[x] - skip
        fun lumAt(x: Int, y: Int): Float = lum[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)]
        // (entrega 952) al girar más, se ve lo del iris que estaba debajo del párpado: con una luz pareja (el brillo no la sube) y nunca más claro que lo de abajo
        val lit = if (!EYE_NATURAL) null else { val o = FloatArray(w) { x -> val e0 = (open[x.coerceIn(e.c0, e.c1)] + skip + r * 0.12f).toInt() + 1; val m0 = (2 * cy - e0 - 1).toInt()
                if (e0 < cy && kotlin.math.abs(x + 0.5f - cx) < r) ((lumAt(x, e0 + 1) + lumAt(x, e0 + 2) + 6f) / (lumAt(x, m0 - 1) + lumAt(x, m0 - 2) + 6f)).coerceIn(0.45f, 1.05f) else -1f }
            val n = maxOf(2, (r * 0.45f).toInt()); FloatArray(w) { x -> val l = (maxOf(0, x - n)..minOf(w - 1, x + n)).map { o[it] }.filter { it > 0f }; if (l.isEmpty()) 0.92f else minOf(median(l), 0.92f) } }
        for (x in 0 until w) {
            val t = ((x + 0.5f - (cx - r * 1.1f)) / (2.2f * r)).coerceIn(0f, 1f); val g = maxOf(close[x] - open[x], 1f)
            for (y in 0 until h) { val i = y * w + x; val d = kotlin.math.hypot(x + 0.5f - cx, y + 0.5f - cy)
                val ap = if (x < e.c0 || x > e.c1) 0f else ((y + 0.5f - open[x]) / fe + 0.5f).coerceIn(0f, 1f) * ((close[x] + r * 0.025f - y - 0.5f) / fe + 0.5f).coerceIn(0f, 1f)
                mask[i] = argb(ap, 255f, 255f, 255f)
                val q = ((r * 1.46f - d) / (r * 0.34f)).coerceIn(0f, 1f); val hole = q * q * (3 - 2 * q)
                if (hole > 0f) { val f = ((y + 0.5f - open[x]) / g * nb - 0.5f).coerceIn(0f, nb - 1.001f); val b = f.toInt(); val z = f - b
                    fun ch(k: Int) = (wl[b][k] * (1 - z) + wl[b + 1][k] * z) * (1 - t) + (wr[b][k] * (1 - z) + wr[b + 1][k] * z) * t
                    fill[i] = argb(hole, ch(0), ch(1), ch(2)) }
                val al = ((r * 1.03f - d) / maxOf(1.2f, r * 0.07f)).coerceIn(0f, 1f)
                if (al > 0f) {
                    var xx = x; var yy = y; var k = 1f; val sure = ((y + 0.5f - open[x.coerceIn(e.c0, e.c1)] - skip) / (r * 0.16f)).coerceIn(0f, 1f); val own = seen(x, y + 0.5f) && (sure >= 1f || y > cy)
                    if (!own) {
                        val my = (2 * cy - y - 1).toInt()
                        if (y < cy && seen(x, my + 0.5f)) { yy = my
                            val e0 = (open[x.coerceIn(e.c0, e.c1)] + skip + r * 0.12f).toInt() + 1; val m0 = (2 * cy - e0 - 1).toInt()
                            if (e0 < cy) k = lit?.get(x) ?: ((lumAt(x, e0 + 1) + lumAt(x, e0 + 2) + 6f) / (lumAt(x, m0 - 1) + lumAt(x, m0 - 2) + 6f)).coerceIn(0.45f, 1.05f) }
                        else { xx = x.coerceIn(e.c0 + 1, e.c1 - 1); yy = y.coerceIn((open[xx] + skip).toInt() + 1, maxOf((close[xx] - skip).toInt() - 1, (open[xx] + skip).toInt() + 1)) }
                    }
                    val c = px[yy.coerceIn(0, h - 1) * w + xx]; val z = if (own) 1f else if (seen(x, y + 0.5f)) sure * sure * (3 - 2 * sure) else 0f; val c2 = px[i]
                    iris[i] = argb(al, rr(c) * k * (1 - z) + rr(c2) * z, gg(c) * k * (1 - z) + gg(c2) * z, bb(c) * k * (1 - z) + bb(c2) * z)
                } }
        }
        val lid = runCatching { lidOf(pw, ph, rx, ry, w, h, px, lum, tl, bl, ex0, ex1, open, e.lid, a0, a1, a0, a1, true, u, skin, get, true) }.getOrNull()
        val f2 = fill.copyOf(); val m2 = mask.copyOf(); val ne = if (EYE_NATURAL) runCatching { naturalEye(w, h, px, lum, e, cx, cy, r, fe, f2, m2) }.getOrNull() else null
        val sp = if (ne != null) runCatching { splitGlow(w, h, iris, cx, cy, r) }.getOrNull() else null
        if (ne != null) return Cut(rx, ry, w, h, f2, sp?.first ?: iris, m2, cx + rx, cy + ry, r, ne.first + rx, ne.second + rx, lid, ne.third, sp?.second)   // 👁️ (entregas 951 y 952)
        return Cut(rx, ry, w, h, fill, iris, mask, cx + rx, cy + ry, r, e.c0 + rx.toFloat(), e.c1 + rx.toFloat(), lid)
    }

    /** (marca por fuera, anime) Las dos curvas del ojo a partir de lo encontrado: borde de la pestaña y párpado de abajo. */
    private fun outerCurves(w: Int, h: Int, ry: Int, lum: FloatArray, tl: FloatArray, bl: FloatArray, a0: Int, a1: Int, tops: FloatArray, bots: FloatArray,
                            w0: Int, w1: Int, icx: Float, icy: Float, r: Float, u: Float): Pair<FloatArray, FloatArray> {
        val open = tops.copyOf(); val close = FloatArray(w) { bots[it] + 2f }
        val span = (a1 - a0).toFloat(); val ic = icx.toInt().coerceIn(a0 + 1, a1 - 1); val near0 = maxOf(1, (r * 0.3f).toInt())
        fun mid(v: FloatArray): Float = median((-near0..near0).map { v[(ic + it).coerceIn(a0, a1)] })
        val upY = mid(open); val lowY = mid(close).coerceIn(icy + r * 0.5f, icy + r * 1.12f)
        // las dos curvas del ojo: salen de las puntas de tu marca y pasan por arriba y por abajo del iris
        val yl = (tl[a0] + bl[a0]) / 2f - ry; val yr = (tl[a1] + bl[a1]) / 2f - ry
        fun arc(x: Int, y0: Float): Float { val left = x < ic; val e = if (left) yl else yr
            val t = kotlin.math.abs(x - ic).toFloat() / maxOf(if (left) ic - a0 else a1 - ic, 1)
            return e + (y0 - e) * (1f - Math.pow(t.toDouble(), 1.9).toFloat()) }
        val raw = FloatArray(w); val lowRaw = FloatArray(w)
        // (de qué lado es oscuro: la pestaña, comparada con la piel de esa misma columna)
        for (x in a0..a1) {
            val m0 = arc(x, upY); raw[x] = m0
            if (kotlin.math.abs(x - icx) < r * 0.9f) raw[x] = open[x].coerceIn(m0 - r * 0.25f, m0 + r * 0.25f)
            else {
                // el borde de abajo de lo más oscuro que haya cerca de la curva
                val y0 = (m0 - r * 0.45f).toInt().coerceIn(1, h - 2); val y1 = (m0 + r * 0.3f).toInt().coerceIn(y0 + 1, h - 1)
                var dk = y0; for (y in y0..y1) if (lum[y * w + x] < lum[dk * w + x]) dk = y
                val lo = lum[dk * w + x]; var hi = lo; for (y in dk..minOf(y1 + (r * 0.2f).toInt(), h - 1)) hi = maxOf(hi, lum[y * w + x])
                if (hi - lo > 30f) { var y = dk; while (y < y1 && lum[y * w + x] < lo + (hi - lo) * 0.45f) y++; raw[x] = y.toFloat() }
            }
            val m1 = arc(x, lowY); val bo = close[x]
            lowRaw[x] = if (x in w0..w1) maxOf(m1, minOf(bo, m1 + r * 0.12f)) else m1
        }
        val md = maxOf(2, (span * 0.05f).toInt())
        fun smooth(v: FloatArray): FloatArray {
            val a = FloatArray(w); val q = FloatArray(2 * md + 1)
            for (x in a0..a1) { for (d in -md..md) q[d + md] = v[(x + d).coerceIn(a0, a1)]; q.sort(); a[x] = q[md] }
            val b = FloatArray(w)
            for (x in a0..a1) { var t = 0f; for (d in -md..md) t += a[(x + d).coerceIn(a0, a1)]; b[x] = t / (2 * md + 1) }
            return b
        }
        val so = smooth(raw); val sc = smooth(lowRaw)
        for (x in a0..a1) { open[x] = so[x]; close[x] = maxOf(sc[x], so[x]) + 1.5f * u }
        for (x in 0 until a0) { open[x] = open[a0]; close[x] = open[a0] }
        for (x in a1 + 1 until w) { open[x] = open[a1]; close[x] = open[a1] }
        return open to close
    }

    /** Suaviza [v] con un cuadrado de radio [rad]. */
    private fun blur(v: FloatArray, w: Int, h: Int, rad: Int): FloatArray {
        val a = FloatArray(w * h); val o = FloatArray(w * h); val n = 2 * rad + 1
        for (y in 0 until h) { var t = 0f; for (d in -rad..rad) t += v[y * w + d.coerceIn(0, w - 1)]
            for (x in 0 until w) { a[y * w + x] = t / n; t += v[y * w + (x + rad + 1).coerceAtMost(w - 1)] - v[y * w + (x - rad).coerceAtLeast(0)] } }
        for (x in 0 until w) { var t = 0f; for (d in -rad..rad) t += a[d.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) { o[y * w + x] = t / n; t += a[(y + rad + 1).coerceAtMost(h - 1) * w + x] - a[(y - rad).coerceAtLeast(0) * w + x] } }
        return o
    }

    /** Resuelve n ecuaciones con n incógnitas (filas de n + 1). null = no se puede. */
    private fun solveN(a: Array<DoubleArray>): DoubleArray? {
        val n = a.size
        for (i in 0 until n) {
            var p = i; for (k in i + 1 until n) if (kotlin.math.abs(a[k][i]) > kotlin.math.abs(a[p][i])) p = k
            if (kotlin.math.abs(a[p][i]) < 1e-9) return null
            val t = a[i]; a[i] = a[p]; a[p] = t
            for (k in 0 until n) if (k != i) { val f = a[k][i] / a[i][i]; for (j in i..n) a[k][j] -= f * a[i][j] }
        }
        return DoubleArray(n) { a[it][n] / a[it][it] }
    }

    /**
     * [pw] × [ph] = tamaño de la imagen; [get] lee un rectángulo (x, y, ancho, alto) de ella. [xs], [top], [bot] = tu dibujo
     * por columnas. null = no se ve claro un iris rodeado de blanco (se usa lo de antes).
     */
    fun build(pw: Int, ph: Int, xs: FloatArray, top: FloatArray, bot: FloatArray, skin: Int,
              hint: FloatArray? = null, outer: Boolean = false, photo: Boolean = false, get: (Int, Int, Int, Int) -> IntArray): Cut? {
        val cols = xs.size
        if (cols < 3) return null
        if (OUTER_MARK && hint == null && !outer) runCatching { buildOuter(pw, ph, xs, top, bot, skin, photo, get) }.getOrNull()?.let { return it }
        // (946: la foto de una persona con la línea PEGADA al ojo: el iris se busca como siempre y después manda el borde de verdad)
        if (EYE_ANY_SHAPE && photo && hint == null && !outer) {
            val o = build(pw, ph, xs, top, bot, skin, null, false, false, get) ?: return null
            return runCatching { outerCut(pw, ph, xs, top, bot, skin, floatArrayOf(o.cx, o.cy, o.r), true, true, get) }.getOrNull() ?: o
        }
        val dc = (xs[cols - 1] - xs[0]) / (cols - 1)
        val ex0 = xs[0] - dc / 2; val ex1 = xs[cols - 1] + dc / 2
        val ew = ex1 - ex0
        var eh = 0f; var tMin = Float.MAX_VALUE; var bMax = -Float.MAX_VALUE
        for (q in 0 until cols) { eh = maxOf(eh, bot[q] - top[q]); tMin = minOf(tMin, top[q]); bMax = maxOf(bMax, bot[q]) }
        if (ew < 16f || eh < 6f) return null
        val u = (ew / 185f).coerceAtLeast(0.6f)          // (medidas pensadas para un ojo de 185 px de ancho)
        val run = maxOf(2, (3 * u).toInt())
        val rx = (ex0 - 3).toInt().coerceIn(0, pw - 1); val ry = (tMin - 3 - maxOf(eh * 0.3f, ew * 0.2f)).toInt().coerceIn(0, ph - 1)
        val w = (ex1 + 3).toInt().coerceIn(0, pw - 1) - rx + 1; val h = (bMax + 3 + eh * 0.15f).toInt().coerceIn(0, ph - 1) - ry + 1
        if (w < 12 || h < 6) return null
        val px = get(rx, ry, w, h)
        fun colAt(v: FloatArray, x: Float): Float {      // (tu línea en la columna x)
            val f = ((x - xs[0]) / dc).coerceIn(0f, cols - 1f); val i = f.toInt().coerceAtMost(cols - 2); val t = f - i
            return v[i] * (1 - t) + v[i + 1] * t
        }
        val gx = FloatArray(w) { rx + it + 0.5f }; val gy = FloatArray(h) { ry + it + 0.5f }
        val tl = FloatArray(w) { colAt(top, gx[it]) }; val bl = FloatArray(w) { colAt(bot, gx[it]) }
        val lum = FloatArray(w * h) { val c = px[it]; rr(c) * 0.3f + gg(c) * 0.59f + bb(c) * 0.11f }

        // ⚪ el blanco del ojo: lo claro y con menos color (la piel tiene mucho más rojo que azul)
        val val0 = FloatArray(w * h); val cand = ArrayList<Int>()
        val ins = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x; val c = px[i]
            if (gy[y] <= tl[x] || gy[y] >= bl[x] || gx[x] < ex0 || gx[x] > ex1 || (c ushr 24) < 200) continue
            ins[i] = true
            if (lum[i] <= 90f) continue
            val ch = maxOf(rr(c), gg(c), bb(c)) - minOf(rr(c), gg(c), bb(c))
            val0[i] = lum[i] - 1.6f * ch - 1.2f * maxOf(rr(c) - bb(c) - 25, 0)
            cand += i
        }
        if (cand.size < 30) return null
        val th = cand.map { val0[it] }.sorted()[(cand.size * 0.88f).toInt()]
        val whites = cand.filter { val0[it] >= th }
        val wr = median(whites.map { rr(px[it]).toFloat() }); val wg = median(whites.map { gg(px[it]).toFloat() })
        val wb = median(whites.map { bb(px[it]).toFloat() })
        // (qué tan distinto del blanco es cada punto; el límite se ajusta solo a cada imagen: en un dibujo de colores
        //  suaves o en una foto oscura el iris se parece más al blanco que en un anime de colores fuertes)
        val dist = FloatArray(w * h) { 999f }
        val hist = IntArray(131)
        for (i in 0 until w * h) if (ins[i]) {
            val c = px[i]; val a = rr(c) - wr; val b = gg(c) - wg; val d = bb(c) - wb
            dist[i] = kotlin.math.sqrt(a * a + b * b + d * d); hist[minOf(dist[i], 130f).toInt()]++
        }
        var limit = 75f
        run {
            val tot = hist.sum().toDouble(); val sum = hist.indices.sumOf { it * hist[it].toDouble() }
            var n = 0.0; var a = 0.0; var bestV = -1.0
            for (k in 0 until 130) {
                n += hist[k]; a += k * hist[k].toDouble()
                if (n <= 0 || n >= tot) continue
                val d = a / n - (sum - a) / (tot - n); val v = n * (tot - n) * d * d
                if (v > bestV) { bestV = v; limit = k + 0.5f }
            }
            limit = limit.coerceIn(38f, 75f)
        }
        val soft = limit * 0.27f
        // (el color de la piel justo debajo del ojo: sirve para no confundir el párpado con el iris)
        val under = run {
            val y0 = (bMax + eh * 0.12f).toInt().coerceIn(0, ph - 1); val hh = minOf((eh * 0.45f).toInt() + 2, ph - y0)
            val p = get(rx, y0, w, hh).filter { (it ushr 24) > 200 }
            if (p.size < 20) skin else argb(1f, median(p.map { rr(it).toFloat() }), median(p.map { gg(it).toFloat() }), median(p.map { bb(it).toFloat() }))
        }
        // (entrega 809: si marcaste el ojo por FUERA, adentro hay mucha piel: lo que se parece más a la piel que al blanco no es ojo)
        val su = floatArrayOf(rr(under).toFloat(), gg(under).toFloat(), bb(under).toFloat())
        val apart = kotlin.math.sqrt((su[0] - wr) * (su[0] - wr) + (su[1] - wg) * (su[1] - wg) + (su[2] - wb) * (su[2] - wb))
        val s = FloatArray(w * h) {
            var v = ((limit + soft - dist[it]) / (2 * soft)).coerceIn(0f, 1f)
            if (outer && v > 0f && apart > 45f) {
                val c = px[it]
                // (se compara el TONO, sin el brillo: así una sombra en el blanco sigue siendo blanco)
                val l = maxOf(lum[it], 1f); val lw = maxOf(wr * 0.3f + wg * 0.59f + wb * 0.11f, 1f); val ls = maxOf(su[0] * 0.3f + su[1] * 0.59f + su[2] * 0.11f, 1f)
                val r1 = rr(c) / l; val b1 = bb(c) / l
                val dw = kotlin.math.hypot(r1 - wr / lw, b1 - wb / lw); val ds = kotlin.math.hypot(r1 - su[0] / ls, b1 - su[2] / ls)
                v *= ((ds - dw) / 0.08f + 1f).coerceIn(0f, 1f)
            }
            v
        }
        val sb = FloatArray(w * h)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            var t = 0f
            for (dy in -1..1) for (dx in -1..1) t += s[(y + dy) * w + x + dx]
            sb[y * w + x] = t / 9f
        }

        // 🔎 el círculo del iris: afuera blanco, adentro no (los lados y abajo; arriba lo tapa el párpado)
        val nA = 33
        val ca = FloatArray(nA) { kotlin.math.cos(Math.toRadians(-40.0 + it * 8)).toFloat() }
        val sa = FloatArray(nA) { kotlin.math.sin(Math.toRadians(-40.0 + it * 8)).toFloat() }
        fun at(x: Float, y: Float): Float { val i = (x - rx).toInt(); val j = (y - ry).toInt()
            return if (x >= rx && y >= ry && i < w && j < h) sb[j * w + i] else 0f }
        fun score(x: Float, y: Float, r: Float): Float {
            var t = 0f
            for (k in 0 until nA) t += at(x + ca[k] * r * 1.13f, y + sa[k] * r * 1.13f) - 1.2f * at(x + ca[k] * r * 0.88f, y + sa[k] * r * 0.88f)
            return t / nA * kotlin.math.sqrt(maxOf(r, 0.1f) / ew * 5f)
        }
        val st = maxOf(1f, ew / 60f)
        var best = -9f; var cx = 0f; var cy = 0f; var r = 0f
        var xx = ex0 + ew * 0.2f
        if (hint != null) { cx = hint[0]; cy = hint[1]; r = hint[2]; best = 1f }   // (segunda vuelta: ya se sabe dónde está)
        while (hint == null && xx < ex1 - ew * 0.2f) {
            val t = colAt(top, xx); val b = colAt(bot, xx)
            var yy = t + (b - t) * 0.25f
            while (yy < b - (b - t) * 0.15f) {
                var q = ew * 0.13f
                while (q < ew * 0.30f) { val v = score(xx, yy, q); if (v > best) { best = v; cx = xx; cy = yy; r = q }; q += st }
                yy += st
            }
            xx += st
        }
        if (best < 0.2f) return null
        var q0 = st / 2
        while (hint == null && q0 >= 0.25f) {
            val bx = cx; val by = cy; val br = r
            for (dx in -1..1) for (dy in -1..1) for (dr in -1..1) {
                val v = score(bx + dx * q0, by + dy * q0, br + dr * q0)
                if (v > best) { best = v; cx = bx + dx * q0; cy = by + dy * q0; r = br + dr * q0 }
            }
            q0 /= 2
        }

        // ⚪ el blanco de verdad: el pedazo más grande y, si está al otro lado del iris, el que le sigue
        val (lab, pc) = pieces(BooleanArray(w * h) { s[it] > 0.5f }, w, h)
        if (pc.isEmpty()) return null
        val ord = pc.indices.sortedByDescending { pc[it][0] }
        val m0 = pc[ord[0]]
        val keep = BooleanArray(pc.size + 1); keep[ord[0] + 1] = true
        for (k in ord.drop(1).take(2)) {
            val p = pc[k]
            if (p[0] >= m0[0] * 0.2f && (p[1] + rx < cx) != (m0[1] + rx < cx) && kotlin.math.abs(p[2] - m0[2]) < r * 1.2f) keep[k + 1] = true
        }
        val main = BooleanArray(w * h) { lab[it] > 0 && keep[lab[it]] }
        val first = IntArray(w) { -1 }; val last = IntArray(w) { -1 }
        for (y in 0 until h) for (x in 0 until w) if (main[y * w + x]) { if (first[x] < 0) first[x] = y; last[x] = y }
        // (si el iris llega hasta la esquina y de ese lado no hay blanco, la abertura llega hasta donde llega el iris)
        val c0 = minOf(first.indexOfFirst { it >= 0 }, maxOf(cx - r * 1.3f, ex0 + 1).toInt() - rx).coerceIn(0, w - 1)
        val c1 = maxOf(first.indexOfLast { it >= 0 }, minOf(cx + r * 1.3f, ex1 - 1).toInt() - rx).coerceIn(0, w - 1)
        if (c1 - c0 < r * 1.5f) return null

        // ⌒ el borde de ARRIBA de la abertura (donde empieza la pestaña o el párpado)
        fun up(x: Int, y0: Int): Int {                   // (del blanco hacia arriba, pasando su sombra)
            var y = y0
            while (y > 1 && y0 - y < r * 0.7f && gy[y - 1] > tl[x] - r * 0.5f) {
                if (lum[(y - 1) * w + x] < 60f && lum[(y - 2) * w + x] < 60f) return y
                y--
            }
            return if (gy[y0] <= tl[x] + 1.5f) y0 else (tl[x] - ry + 0.5f).toInt().coerceIn(0, h - 1)
        }
        fun sideCol(x: Int): Boolean = first[x] >= 0 && kotlin.math.abs(gx[x] - cx) > r * 0.9f &&
            kotlin.math.hypot(gx[x] - cx, gy[first[x]] - cy) > r * 1.2f
        val ptX = ArrayList<Int>(); val ptY = ArrayList<Int>()
        var lx = -1; var ly = 0; var qx = -1; var qy = 0
        for (x in c0..c1) if (sideCol(x)) {
            val y = up(x, first[x]); ptX += x; ptY += y
            if (gx[x] < cx) { lx = x; ly = y } else if (qx < 0) { qx = x; qy = y }
        }
        val lim = r * (if (lx >= 0 && qx >= 0) 0.4f else 0.7f)
        for (x in c0..c1) {
            if (kotlin.math.abs(gx[x] - cx) >= r * 0.95f) continue
            val c = when {
                lx >= 0 && qx >= 0 -> ly + (qy - ly) * (x - lx).toFloat() / maxOf(qx - lx, 1)
                lx >= 0 -> ly.toFloat()
                qx >= 0 -> qy.toFloat()
                else -> cy - ry - r * 0.5f
            }
            val lo = maxOf(c - lim, 1f).toInt(); var n = 0; var b = -1
            for (y in maxOf(lo - run, 0) until minOf(c + lim, h - 1f).toInt()) {
                if (lum[y * w + x] < 55f) n++
                else { if (n >= run && y >= lo && (b < 0 || kotlin.math.abs(y - c) < kotlin.math.abs(b - c))) b = y; n = 0 }
            }
            if (b >= 0) { ptX += x; ptY += b }
        }
        if (ptX.size < 8) return null
        // (una curva que va por ARRIBA de los puntos: se sueltan los que quedan más abajo, como la pupila)
        val xm = ptX.average(); val sd = maxOf(kotlin.math.sqrt(ptX.sumOf { (it - xm) * (it - xm) } / ptX.size), 1.0)
        var use = BooleanArray(ptX.size) { true }; var co = doubleArrayOf(0.0, 0.0, 0.0)
        fun curve(x: Double): Double { val t = (x - xm) / sd; return co[0] + co[1] * t + co[2] * t * t }
        for (tol in floatArrayOf(8f, 5f, 3f, 2f, 1.5f, 1.5f, 1.5f, 1.5f)) {
            val a = Array(3) { DoubleArray(4) }
            for (k in ptX.indices) if (use[k]) {
                val t = (ptX[k] - xm) / sd; val p = doubleArrayOf(1.0, t, t * t)
                for (i in 0..2) { for (j in 0..2) a[i][j] += p[i] * p[j]; a[i][3] += p[i] * ptY[k] }
            }
            co = solve3(a) ?: return null
            val nx = BooleanArray(ptX.size) { val e = ptY[it] - curve(ptX[it].toDouble()); e <= tol * u && e >= -8 * u }
            if (nx.count { it } < 8) break
            use = nx
        }
        val tc = FloatArray(w) { curve(it.toDouble()).toFloat() }
        for (x in c0..c1) {
            if (kotlin.math.abs(gx[x] - cx) < r * 0.97f) {
                var n = 0; val from = maxOf((tc[x] - r * 0.2f).toInt() - run, 0)
                for (y in from until minOf((tc[x] + 1).toInt(), h)) {
                    if (lum[y * w + x] < 60f) n++
                    else { if (n >= run) { tc[x] = minOf(tc[x], y.toFloat()); break }; n = 0 }
                }
            } 
            if (sideCol(x)) tc[x] = up(x, first[x]).toFloat().coerceIn(tc[x] - 2.5f * u, tc[x] + 2.5f * u)
        }
        // (el párpado es un arco: sin baches)
        val hx = ArrayList<Int>()
        for (x in c0..c1) {
            while (hx.size >= 2) {
                val a = hx[hx.size - 2]; val b = hx[hx.size - 1]
                if ((tc[b] - tc[a]) * (x - a) >= (tc[x] - tc[a]) * (b - a)) hx.removeAt(hx.size - 1) else break
            }
            hx += x
        }
        val tops = tc.copyOf()
        for (k in 1 until hx.size) for (x in hx[k - 1]..hx[k])
            tops[x] = tc[hx[k - 1]] + (tc[hx[k]] - tc[hx[k - 1]]) * (x - hx[k - 1]).toFloat() / (hx[k] - hx[k - 1]) - 0.7f

        // (¿es piel? parecida a la de debajo del ojo y no al blanco del ojo)
        fun isSkin(i: Int): Boolean {
            val c = px[i]; val a = rr(c) - rr(under); val b = gg(c) - gg(under); val d = bb(c) - bb(under)
            val e = kotlin.math.sqrt((a * a + b * b + d * d).toFloat())
            return e < 80f && e < dist[i].coerceAtMost(200f) + 25f && s[i] < 0.5f
        }
        // (en fotos y dibujos suaves, sin línea negra: si arriba del iris quedó piel del párpado, el borde va debajo de ella)
        run {
            val raw = tops.copyOf()
            for (x in c0..c1) {
                val stop = minOf(cy - ry - r * 0.1f, h - 1f).toInt(); var y = maxOf(tops[x].toInt(), 0); var skip = 0; var lastSkin = -1
                while (y < stop && skip <= r * 0.08f) { if (isSkin(y * w + x)) { lastSkin = y; skip = 0 } else skip++; y++ }
                if (lastSkin >= 0) raw[x] = maxOf(raw[x], lastSkin + 1f)
            }
            val b = maxOf(1, (r * 0.08f).toInt())
            for (x in c0..c1) { var t = 0f; var n = 0
                for (d in -b..b) if (x + d in c0..c1) { t += raw[x + d]; n++ }
                tops[x] = if (raw[x] == tops[x] && t / n - raw[x] < 0.5f) raw[x] else t / n }
        }

        // ⌣ el borde de ABAJO: hasta donde llega el blanco
        val bots = FloatArray(w); run {
            val bx = ArrayList<Int>()
            for (x in c0..c1) if (last[x] >= 0 && (kotlin.math.abs(gx[x] - cx) > r || gy[last[x]] > cy)) bx += x
            if (bx.isEmpty()) return null
            val raw = FloatArray(w); var k = 0
            for (x in 0 until w) {
                while (k < bx.size - 1 && bx[k + 1] <= x) k++
                val a = bx[k]; val b = bx[minOf(k + 1, bx.size - 1)]
                val t = if (b == a || x <= a) 0f else (x - a).toFloat() / (b - a)
                raw[x] = last[a] + 1 + (last[b] - last[a]) * t
            }
            // (sin blanco debajo hasta la esquina: el borde es el del iris o el de tu línea)
            for (x in c0..c1) if (x < bx.first() || x > bx.last()) {
                val dx = gx[x] - cx; val low = if (kotlin.math.abs(dx) < r) cy + kotlin.math.sqrt(r * r - dx * dx) else cy
                val end = if (x < bx.first()) bx.first() else bx.last()
                val k2 = (kotlin.math.abs(x - end) / (3f * u)).coerceIn(0f, 1f)
                raw[x] = raw[end] * (1 - k2) + minOf(maxOf(low, bl[x] - r * 0.25f), bl[x]).minus(ry) * k2
            }
            // (si tu línea cortó el iris por abajo, se sigue hasta donde termina el iris)
            for (x in c0..c1) {
                val dx = gx[x] - cx
                if (kotlin.math.abs(dx) >= r || raw[x] + ry < bl[x] - 2.5f * u) continue
                val low = minOf(cy + kotlin.math.sqrt(r * r - dx * dx) - ry, raw[x] + r * 0.4f, h - 1f)
                var y = raw[x].toInt().coerceAtLeast(0)
                while (y < low && !isSkin(y * w + x) && dist[maxOf(y - 3, 0) * w + x] > limit) y++
                raw[x] = maxOf(raw[x], y.toFloat())
            }
            for (x in 0 until w) { var t = 0f; var n = 0
                for (d in -2..2) if (x + d in 0 until w) { t += raw[x + d]; n++ }
                bots[x] = t / n }
        }
        val fe = (ew * 0.008f).coerceIn(1f, 5f)            // (borde suave, según el tamaño)
        val ap = FloatArray(w * h)
        val w0 = first.indexOfFirst { it >= 0 }; val w1 = first.indexOfLast { it >= 0 }
        val fade = r * 0.3f                                // (del lado donde no hay blanco, la abertura se apaga de a poco)
        val full = FloatArray(w * h)                       // (la abertura sin ese apagado)
        for (y in 0 until h) for (x in c0..c1)
            full[y * w + x] = ((y + 0.5f - tops[x]) / fe).coerceIn(0f, 1f) * ((bots[x] - y) / fe).coerceIn(0f, 1f)
        for (y in 0 until h) for (x in c0..c1)
            ap[y * w + x] = full[y * w + x] * (if (c0 < w0) ((x - c0) / fade).coerceIn(0f, 1f) else 1f) * (if (c1 > w1) ((c1 - x) / fade).coerceIn(0f, 1f) else 1f)

        var first0 = floatArrayOf(cx, cy, r)
        // ⭕ el círculo EXACTO: se afina mirando solo lo que se ve del ojo (lo que tapan los párpados no cuenta)
        run {
            val nB = 72
            val cb = FloatArray(nB) { kotlin.math.cos(Math.toRadians(it * 5.0)).toFloat() }
            val sbn = FloatArray(nB) { kotlin.math.sin(Math.toRadians(it * 5.0)).toFloat() }
            fun see(x: Float, y: Float): Float { val i = (x - rx).toInt(); val j = (y - ry).toInt()
                return if (x >= rx && y >= ry && i < w && j < h && full[j * w + i] > 0.6f) sb[j * w + i] else -1f }
            // (y tiene que quedarse con casi todo lo que NO es blanco dentro del ojo: así no elige un pedacito)
            val dark = ArrayList<Int>()
            for (i in 0 until w * h) if (full[i] > 0.6f && s[i] < 0.5f) dark += i
            val jump = maxOf(1, dark.size / 700)
            fun missed(x: Float, y: Float, q: Float): Float {
                var n = 0; var out = 0; var i = 0
                while (i < dark.size) {
                    val dx = gx[dark[i] % w] - x; val dy = gy[dark[i] / w] - y; val dd = dx * dx + dy * dy
                    if (dd < 6.3f * r * r) { n++; if (dd > q * q * 1.08f) out++ }
                    i += jump
                }
                return if (n == 0) 1f else out.toFloat() / n
            }
            fun fit(x: Float, y: Float, q: Float): Float {
                val g = maxOf(1.5f * u, q * 0.08f); var t = 0f; var n = 0
                for (k in 0 until nB) {
                    val o = see(x + cb[k] * (q + g), y + sbn[k] * (q + g)); val i = see(x + cb[k] * (q - g), y + sbn[k] * (q - g))
                    if (o < 0f || i < 0f) continue
                    val o2 = see(x + cb[k] * (q + 2.5f * g), y + sbn[k] * (q + 2.5f * g)); val i2 = see(x + cb[k] * (q - 2.5f * g), y + sbn[k] * (q - 2.5f * g))
                    t += o - i + 0.35f * ((if (o2 < 0f) o else o2) - (if (i2 < 0f) i else i2)); n++
                }
                return if (n < 8) -9f else t / kotlin.math.sqrt(n.toFloat() + 6f) - 4f * missed(x, y, q)
            }
            val r00 = r; val x00 = cx; val y00 = cy
            first0 = floatArrayOf(cx, cy, r)
            var bv = -9f
            for (ir in -5..6) for (ix in -4..4) for (iy in -4..4) {
                val q = r00 * (1 + ir * 0.07f); val x = x00 + ix * r00 * 0.08f; val y = y00 + iy * r00 * 0.1f
                val v = fit(x, y, q)
                if (v > bv) { bv = v; cx = x; cy = y; r = q }
            }
            var d = r00 * 0.05f
            while (d >= 0.3f) {
                val bx = cx; val by = cy; val br = r
                for (dx in -1..1) for (dy in -1..1) for (dr in -1..1) {
                    val v = fit(bx + dx * d, by + dy * d, br + dr * d)
                    if (v > bv) { bv = v; cx = bx + dx * d; cy = by + dy * d; r = br + dr * d }
                }
                d /= 2
            }
            if (bv < 0.8f || missed(cx, cy, r) > 0.6f) return null   // (no quedó claro: se usa lo de antes)
        }

        // (si el iris resultó distinto de lo que se creyó al principio, se repite todo con el bueno: la pestaña y el párpado
        //  se buscan según dónde está el iris)
        if (hint == null && (kotlin.math.abs(r - first0[2]) > first0[2] * 0.12f || kotlin.math.hypot(cx - first0[0], cy - first0[1]) > first0[2] * 0.15f))
            build(pw, ph, xs, top, bot, skin, floatArrayOf(cx, cy, r), outer, false, get)?.let { return it }

        // ⚪ el blanco que va donde estaba el iris: fila por fila, el de cada lado (con su sombra)
        val near = r * 1.14f; val far = near + maxOf(9f * u, r * 0.25f)
        fun side(sg: Int): Array<FloatArray>? {
            val rows = arrayOfNulls<FloatArray>(h)
            for (y in 0 until h) {
                val v = ArrayList<Int>()
                for (x in 0 until w) {
                    val i = y * w + x
                    if (full[i] < 0.99f || lum[i] <= 60f || isSkin(i) || sg * (gx[x] - cx) <= 0f) continue
                    val d = kotlin.math.hypot(gx[x] - cx, gy[y] - cy)
                    if (d > near && d < far) v += px[i]
                }
                if (v.size >= 2) rows[y] = floatArrayOf(median(v.map { rr(it).toFloat() }), median(v.map { gg(it).toFloat() }), median(v.map { bb(it).toFloat() }))
            }
            val have = rows.indices.filter { rows[it] != null }
            if (have.isEmpty()) return null
            val full = Array(h) { y ->
                val a = have.lastOrNull { it <= y } ?: have.first(); val b = have.firstOrNull { it >= y } ?: have.last()
                val t = if (b == a) 0f else (y - a).toFloat() / (b - a)
                FloatArray(3) { rows[a]!![it] * (1 - t) + rows[b]!![it] * t }
            }
            val rad = maxOf(2, (4 * u).toInt())
            return Array(h) { y -> FloatArray(3) { k ->
                var t = 0f; var n = 0f
                for (d in -rad..rad) { val g = rad + 1f - kotlin.math.abs(d); t += full[(y + d).coerceIn(0, h - 1)][k] * g; n += g }
                t / n } }
        }
        val sl = side(-1); val sr = side(1)
        val a1 = sl ?: sr ?: return null; val a2 = sr ?: sl ?: return null
        val fill = IntArray(w * h); val iris = IntArray(w * h); val mask = IntArray(w * h)
        // (columnas donde se ve algo del ojo: las tapadas del todo copian a la más cercana)
        val see0 = IntArray(w) { -1 }; val see1 = IntArray(w) { -1 }
        for (y in 0 until h) for (x in 0 until w) if (full[y * w + x] >= 0.99f) { if (see0[x] < 0) see0[x] = y; see1[x] = y }
        val okCols = (0 until w).filter { see0[it] >= 0 && see1[it] - see0[it] >= 2 }
        if (okCols.isEmpty()) return null
        for (x in 0 until w) {
            val sx = okCols.minByOrNull { kotlin.math.abs(it - x) }!!
            val t = ((gx[x] - (cx - r * 1.1f)) / (2.2f * r)).coerceIn(0f, 1f)
            for (y in 0 until h) {
                val i = y * w + x; val d = kotlin.math.hypot(gx[x] - cx, gy[y] - cy)
                mask[i] = argb(ap[i], 255f, 255f, 255f)
                val hole = ((r * 1.2f + 1f - d) / (r * 0.1f)).coerceIn(0f, 1f)
                if (hole > 0f) fill[i] = argb(hole, a1[y][0] * (1 - t) + a2[y][0] * t, a1[y][1] * (1 - t) + a2[y][1] * t, a1[y][2] * (1 - t) + a2[y][2] * t)
                var al = ((r * 1.05f + 1f - d) / maxOf(1.2f, r * 0.04f)).coerceIn(0f, 1f)
                if (al > 0f) {
                    // (lo del iris que tapan los párpados se completa como un espejo de lo que se ve)
                    val t0 = see0[sx] + 1; val b0 = maxOf(see1[sx] - 1, t0)
                    val yy = when { y < t0 -> minOf(2 * t0 - y, b0); y > b0 -> b0; else -> y }.coerceIn(0, h - 1)
                    val c = px[yy * w + sx]
                    if (d > r * 0.9f) al = minOf(al, 1.15f - sb[yy * w + sx]).coerceIn(0f, 1f)   // (el blanco pegado al borde no se mueve con el iris)
                    iris[i] = argb(al, rr(c).toFloat(), gg(c).toFloat(), bb(c).toFloat())
                }
            }
        }
        // (donde el iris llega a la esquina sin blanco debajo, el párpado baja hasta tu línea: no queda iris asomado)
        val lb = FloatArray(w) { if (it in c0..c1 && (it < w0 || it > w1)) maxOf(bots[it], bl[it] - ry - 1f) else bots[it] }
        if (outer) {
            val a0 = (ex0 - rx).toInt().coerceIn(0, w - 1); val a1 = (ex1 - rx).toInt().coerceIn(0, w - 1)
            val (op, cl) = outerCurves(w, h, ry, lum, tl, bl, a0, a1, tops, lb, w0, w1, cx - rx, cy - ry, r, u)
            val lidO = runCatching { lidOf(pw, ph, rx, ry, w, h, px, lum, tl, bl, ex0, ex1, op, cl, a0, a1, a0, a1, true, u, skin, get) }.getOrNull()
            return Cut(rx, ry, w, h, fill, iris, mask, cx, cy, r, gx[c0], gx[c1], lidO)
        }
        val lid = runCatching { lidOf(pw, ph, rx, ry, w, h, px, lum, tl, bl, ex0, ex1, tops, lb, c0, c1, w0, w1, false, u, skin, get) }.getOrNull()
        return Cut(rx, ry, w, h, fill, iris, mask, cx, cy, r, gx[c0], gx[c1], lid)
    }

    /**
     * 👁️ (24-dic-2026, entrega 801) La pestaña de ARRIBA: lo oscuro que quedó dentro de tu línea, por encima de la abertura
     * del ojo (la de abajo no se toca). null = ese ojo no tiene pestaña (o tu línea no la tomó): baja solo el párpado.
     */
    private fun lidOf(pw: Int, ph: Int, rx: Int, ry: Int, w: Int, h: Int, px: IntArray, lum: FloatArray, tl: FloatArray, bl: FloatArray,
                      ex0: Float, ex1: Float, tops: FloatArray, bots: FloatArray, c0: Int, c1: Int, w0: Int, w1: Int, wide: Boolean, u: Float, base: Int,
                      get: (Int, Int, Int, Int) -> IntArray, photo: Boolean = false): Lid? {
        // la abertura, hasta las dos puntas de tu línea
        val a0 = (ex0 - rx).toInt().coerceIn(0, w - 1); val a1 = (ex1 - rx).toInt().coerceIn(0, w - 1)
        val open = tops.copyOf(); val close = FloatArray(w) { bots[it] + 2f }
        fun tip(end: Int, c: Int) {
            val m = (tl[end] + bl[end]) / 2f - ry
            val n = kotlin.math.abs(c - end)
            for (d in 1..n) { val x = if (end < c) c - d else c + d; val t = d.toFloat() / n
                open[x] = open[c] * (1 - t) + m * t; close[x] = close[c] * (1 - t) + m * t }
        }
        if (!wide) { tip(a0, c0); tip(a1, c1) }
        for (x in 0 until a0) { open[x] = open[a0]; close[x] = open[a0] }
        for (x in a1 + 1 until w) { open[x] = open[a1]; close[x] = open[a1] }
        // (cuánto baja cada columna: parejo, sin quiebres en las puntas)
        var go = FloatArray(w) { maxOf(close[it] - open[it], 0f) }
        val full = go
        val br = maxOf(2, ((ex1 - ex0) * 0.05f).toInt())
        for (pass in 0..2) { val g = go
            go = FloatArray(w) { x -> var t = 0f; for (d in -br..br) t += g.getOrElse(x + d) { 0f }; t / (2 * br + 1) } }
        // (y que tape la abertura entera: en el medio del ojo nunca baja menos de lo que hace falta)
        for (x in 0 until w) close[x] = open[x] + if (x in c0 + br / 2..c1 - br / 2) maxOf(go[x], full[x]) else go[x]
        if (photo) for (x in 0 until w) { val t = ((minOf(x - a0, a1 - x) - br * 0.3f) / (br * 2.5f)).coerceIn(0f, 1f); close[x] = open[x] + go[x] * (1 - t) + maxOf(go[x], full[x]) * t }   // (946: sin escalón en las puntas)

        // 🎨 la piel de alrededor del ojo (sin pestañas, ni ceja, ni blancos), con sus tonos
        val eh = (close.maxOrNull() ?: 0f) - (open.minOrNull() ?: 0f)
        val m = (eh * 0.6f).toInt() + 4
        val sx = maxOf(rx - m, 0); val sy = maxOf(ry - m, 0)
        val sw = minOf(rx + w + m, pw) - sx; val sh = minOf(ry + h + m, ph) - sy
        val big = get(sx, sy, sw, sh); val step = maxOf(2, (2.5f * u).toInt())
        val cand = ArrayList<Int>()
        for (y in 0 until sh step step) for (x in 0 until sw step step) {
            val i = x + sx - rx; val gy = y + sy + 0.5f
            if (i in a0..a1 && gy > tl[i] - 2 && gy < bl[i] + 2) continue
            if ((big[y * sw + x] ushr 24) > 200) cand += y * sw + x
        }
        fun lm(c: Int) = rr(c) * 0.3f + gg(c) * 0.59f + bb(c) * 0.11f
        var warm = cand.filter { val c = big[it]; lm(c) > 90f && rr(c) > bb(c) + 12 && maxOf(rr(c), gg(c), bb(c)) - minOf(rr(c), gg(c), bb(c)) > 25 }
        if (warm.size < cand.size / 8) warm = emptyList()
        val r0 = if (warm.isEmpty()) rr(base).toFloat() else median(warm.map { rr(big[it]).toFloat() })
        val g0 = if (warm.isEmpty()) gg(base).toFloat() else median(warm.map { gg(big[it]).toFloat() })
        val b0 = if (warm.isEmpty()) bb(base).toFloat() else median(warm.map { bb(big[it]).toFloat() })
        val good = (if (warm.isEmpty()) cand else warm).filter { val c = big[it]
            kotlin.math.abs(rr(c) - r0) + kotlin.math.abs(gg(c) - g0) + kotlin.math.abs(bb(c) - b0) < 110f }
        val gw = 9; val gh = 5; val sg = (ex1 - ex0) * 0.2f
        val grid = Array(gw * gh) { q ->
            val x = rx + w * (q % gw) / (gw - 1f); val y = ry + h * (q / gw) / (gh - 1f)
            var n = 0.5f; var a = r0 * n; var b = g0 * n; var d = b0 * n
            for (i in good) {
                val dx = (i % sw + sx - x) / sg; val dy = (i / sw + sy - y) / sg; val e = dx * dx + dy * dy
                if (e > 12f) continue
                val k = kotlin.math.exp(-e / 2); val c = big[i]
                n += k; a += rr(c) * k; b += gg(c) * k; d += bb(c) * k
            }
            floatArrayOf(a / n, b / n, d / n)
        }

        // 〰️ la pestaña: lo bastante más oscuro que la piel, por encima de la abertura
        val sl = r0 * 0.3f + g0 * 0.59f + b0 * 0.11f
        val edge0 = FloatArray(w) { tl[it] - ry }          // (el borde de arriba de la pestaña)
        val hide = edge0.copyOf()                          // (desde dónde se tapa lo oscuro que dejó la pestaña al bajar)
        val inkPx = px.copyOf()
        if (wide) {
            val b = FloatArray(w)
            for (x in a0..a1) {
                var y = open[x].toInt().coerceIn(0, h - 1); var miss = 0; var last = y
                while (y > 0 && y > edge0[x] && miss <= 2 * u) {
                    if ((sl * 0.62f - lum[y * w + x]) / (sl * 0.26f) > 0.3f) { last = y; miss = 0 } else miss++
                    y--
                }
                b[x] = open[x] - last                       // (alto de lo oscuro en esta columna)
            }
            val half = maxOf(3, ((ex1 - ex0) * 0.07f).toInt())
            for (x in a0..a1) {                             // (los pelitos son columnas sueltas más altas: no cuentan)
                val v = FloatArray(2 * half + 1) { b[(x - half + it).coerceIn(a0, a1)] }; v.sort()
                edge0[x] = maxOf(edge0[x], open[x] - v[(v.size * 0.4f).toInt()] - 1f)
                hide[x] = maxOf(tl[x] - ry, open[x] - v[(v.size * 0.8f).toInt()] - 1f)
            }
            for (arr in listOf(edge0, hide)) { val g = arr.copyOf()
                for (x in a0..a1) { var t = 0f; for (d in -half..half) t += g[(x + d).coerceIn(a0, a1)]; arr[x] = t / (2 * half + 1) } }
        }
        val grow = 1.5f * u                                // (un pelito fuera de tu línea: el borde suave de la pestaña)
        val al = FloatArray(w * h); var thick = 0
        for (x in a0..a1) {
            var n = 0f; var dark = 0f
            for (y in 0 until h) {
                if (y + 1 < edge0[x] - grow || y >= open[x]) continue
                val i = y * w + x
                val v = ((sl * 0.62f - lum[i]) / (sl * 0.26f)).coerceIn(0f, 1f) * (open[x] - y).coerceIn(0f, 1f) *
                    (y + 1 - edge0[x] + grow).coerceIn(0f, 1f)
                al[i] = v; n += v; dark = maxOf(dark, v)
            }
            if (x in c0..c1 && n >= 2.5f * u && dark >= 0.85f) thick++
        }
        val realLash = thick >= (c1 - c0 + 1) * (if (photo && LID_FROM_CREASE) 0.55f /* (947: que un ojo no quede con pestaña y el otro sin ella) */ else 0.72f)   // (una pestaña borrosa o a medias se vería rota: baja solo el párpado)
        val hasLash = realLash || wide
        if (wide && !realLash) {                           // (marca por fuera sin pestaña clara: baja el párpado con su bordecito)
            al.fill(0f)
            val th = maxOf(1.2f, (ex1 - ex0) * 0.018f)
            for (x in a0..a1) for (y in maxOf((open[x] - th - 1).toInt(), 0)..minOf(open[x].toInt(), h - 1))
                al[y * w + x] = 0.75f * (y + 1 - open[x] + th).coerceIn(0f, 1f) * (open[x] - y).coerceIn(0f, 1f)
        }

        if (wide && realLash) fillShine(w, h, a0, a1, px, inkPx, al, open, u, ex1 - ex0)

        // 🪮 (24-dic-2026, entrega 805) LOS PELITOS: rayitas finas y oscuras que salen hacia arriba de la pestaña, aunque hayan
        //    quedado fuera de tu línea. Se reconocen porque son angostas a lo LARGO de la pestaña (la ceja y el pliegue del
        //    párpado corren en la misma dirección que ella: son largos, y por eso no se toman).
        if (HAIRS && realLash) {
            val wide = maxOf(3f, (ex1 - ex0) * 0.05f); val tall = (ex1 - ex0) * 0.19f; val gap = maxOf(1, (1.6f * u).toInt())
            fun skinLum(x: Int, y: Int): Float {
                val fx = x * (gw - 1f) / w; val fy = y * (gh - 1f) / h
                val ix = fx.toInt().coerceIn(0, gw - 2); val iy = fy.toInt().coerceIn(0, gh - 2); val tx = fx - ix; val ty = fy - iy
                fun q(k: Int): Float { val g = grid[k]; return g[0] * 0.3f + g[1] * 0.59f + g[2] * 0.11f }
                return (q(iy * gw + ix) * (1 - tx) + q(iy * gw + ix + 1) * tx) * (1 - ty) + (q((iy + 1) * gw + ix) * (1 - tx) + q((iy + 1) * gw + ix + 1) * tx) * ty
            }
            val hair = FloatArray(w * h); val dk = FloatArray(w * h)
            fun line(x: Int): Float = edge0[x.coerceIn(a0, a1)]
            for (x in a0..a1) for (y in maxOf((line(x) - tall).toInt(), 0)..minOf((line(x) + 2).toInt(), h - 1)) {
                val sk = skinLum(x, y); dk[y * w + x] = (((sk - lum[y * w + x]) / sk - 0.12f) / 0.24f).coerceIn(0f, 1f)
            }
            val tan = FloatArray(w) { x -> val d = maxOf(3, (6 * u).toInt()); val p = (x - d).coerceIn(a0, a1); val q = (x + d).coerceIn(a0, a1)
                if (q > p) (line(q) - line(p)) / (q - p) else 0f }
            for (x in a0..a1) for (y in maxOf((line(x) - tall).toInt(), 0)..minOf((line(x) + 1).toInt(), h - 1)) {
                val i = y * w + x
                if (dk[i] >= 0.12f && runLen(dk, w, h, x, y, tan[x], wide) <= wide) hair[i] = dk[i]
            }
            // (un pelito de verdad está rodeado de piel: los pedacitos sueltos de la ceja, no)
            val raw = hair.copyOf(); val free = BooleanArray(w * h)
            run {
                val m = BooleanArray(w * h) { raw[it] > 0.2f }
                val (lab, ps) = pieces(m, w, h)
                val light = IntArray(ps.size + 1); val rim = IntArray(ps.size + 1); val low = IntArray(ps.size + 1) { -1 }; val high = IntArray(ps.size + 1) { h }
                for (i in 0 until w * h) if (lab[i] > 0) { low[lab[i]] = maxOf(low[lab[i]], i / w); high[lab[i]] = minOf(high[lab[i]], i / w) }
                for (i in 0 until w * h) {
                    val l = lab[i]; if (l == 0) continue
                    val x = i % w; val y = i / w
                    if (y > low[l] - (low[l] - high[l]) * 0.35f) continue      // (la raíz sí puede tocar algo oscuro)
                    for (d in 0..2) {
                        val xx = x + (if (d == 0) -2 else if (d == 1) 2 else 0); val yy = y - (if (d == 2) 2 else 0)
                        if (xx !in 0 until w || yy !in 0 until h) continue
                        val j = yy * w + xx
                        if (lab[j] == l) continue
                        rim[l]++; if (dk[j] < 0.35f) light[l]++
                    }
                }
                for (i in 0 until w * h) { val l = lab[i]
                    if (l > 0) free[i] = ps[l - 1][0] >= maxOf(5f, 9f * u * u) && low[l] - high[l] >= 3 * u && rim[l] > 0 && light[l] >= rim[l] * 0.7f
                    if (!free[i]) hair[i] = 0f }
            }
            // (el borde de la pestaña que quedó apenas por fuera de tu línea: si se termina enseguida, también es de ella)
            val edge = maxOf(3f, (ex1 - ex0) * 0.05f)
            val up = IntArray(w) { -1 }                    // (hasta qué fila llega ese borde en cada columna)
            for (x in a0..a1) {
                val y0 = (line(x) + 1).toInt().coerceIn(0, h - 1); var y = y0
                if (al[y0 * w + x] < 0.5f && al[minOf(y0 + 1, h - 1) * w + x] < 0.5f) continue
                while (y > 0 && y0 - y <= edge && dk[y * w + x] > 0.15f && hair[y * w + x] <= 0f) y--
                if (y0 - y <= edge) up[x] = y
            }
            for (x in a0..a1) {
                val v = (-3..3).mapNotNull { d -> up.getOrNull(x + d)?.takeIf { it >= 0 } }.sorted()
                if (v.size < 4) continue
                for (k in v[v.size / 2]..(line(x) + 1).toInt().coerceIn(0, h - 1)) hair[k * w + x] = maxOf(hair[k * w + x], dk[k * w + x])
            }
            // (pelitos cruzados por el pliegue del párpado: si por debajo sigue oscuro hasta la pestaña, se toman con su raíz)
            val reach = (ex1 - ex0) * 0.06f
            val root = hair.copyOf()
            for (i in root.indices) if (free[i]) root[i] = maxOf(root[i], raw[i])
            for (x in a0..a1) for (y in 0 until h - 1) {
                val i = y * w + x
                if (!free[i] || free[i + w]) continue
                var k = y + 1
                while (k < h && k - y <= reach && dk[k * w + x] > 0.12f && al[k * w + x] < 0.5f) k++
                if (k < h && al[k * w + x] >= 0.5f) for (q in y + 1 until k) root[q * w + x] = maxOf(root[q * w + x], dk[q * w + x])
            }
            for (i in hair.indices) hair[i] = root[i]
            // (solo los que nacen en la pestaña; se salta un huequito, por si el pliegue del párpado los cruza)
            val on = joined(al, hair, w, h, gap)
            for (i in 0 until w * h) if (on[i] && hair[i] > al[i]) al[i] = hair[i]
        }

        if (wide) ownSkin(w, h, ry, a0, a1, px, lum, tl, al, open, sl, u, ex1 - ex0, grid, gw, gh)

        val lash = IntArray(w * h); val skin = IntArray(w * h); val plain = IntArray(w * h)
        val rad = maxOf(1, (1.5f * u).toInt())
        val around = maxAround(al, w, h, rad)              // (lo más tapado que hay cerca de cada punto)
        var seed = 7
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (al[i] > 0f) {
                // (el borde de la pestaña trae mezcla de piel: se oscurece para que no deje un halo)
                val c = inkPx[i]; val k = 0.35f + 0.65f * al[i]
                lash[i] = argb(al[i], rr(c) * k, gg(c) * k, bb(c) * k)
            }
            val fx = x * (gw - 1f) / w; val fy = y * (gh - 1f) / h
            val ix = fx.toInt().coerceIn(0, gw - 2); val iy = fy.toInt().coerceIn(0, gh - 2); val tx = fx - ix; val ty = fy - iy
            seed = seed * 1103515245 + 12345
            val grain = ((seed ushr 16) and 7) - 3.5f      // (el granito de la imagen, para que no se vea plano)
            fun ch(q: Int): Float = (grid[iy * gw + ix][q] * (1 - tx) + grid[iy * gw + ix + 1][q] * tx) * (1 - ty) +
                (grid[(iy + 1) * gw + ix][q] * (1 - tx) + grid[(iy + 1) * gw + ix + 1][q] * tx) * ty + grain
            val kr = ch(0); val kg = ch(1); val kb = ch(2)
            plain[i] = argb(1f, kr, kg, kb)
            var near = 0f                                  // la piel tapa la abertura y el lugar de donde salió la pestaña
            if (y + 1 > (if (wide) hide[x] + 1f else open[x] - 1f)) near = (close[x] + 1f - y).coerceIn(0f, 1f)
            else near = around[i]
            if (near <= 0f || x !in a0..a1) continue
            var cover = (near * 1.6f).coerceAtMost(1f)
            if (x < w0 || x > w1 || y < open[x] - 1f) {   // (lo que ya es piel se deja tal cual: sin parches en las esquinas)
                val c = px[i]
                val e = kotlin.math.abs(rr(c) - kr) + kotlin.math.abs(gg(c) - kg) + kotlin.math.abs(bb(c) - kb)
                cover *= ((e - 30f) / 45f).coerceIn(0f, 1f)
            }
            skin[i] = argb(cover, kr, kg, kb)
        }
        // 👁️ (947) en la foto de una persona, el párpado nace en su línea de expresión
        val born = if (wide && photo && LID_FROM_CREASE) runCatching { creaseFold(pw, ph, rx, ry, w, h, px, lum, tl, bl, open, close, u, ex1 - ex0, a0, a1, grid, gw, gh, skin, plain, lash, inkPx, get) }.getOrNull() else null
        val fold = born ?: if (wide && LID_SMOOTH) smoothLid(w, h, ry, a0, a1, px, tl, close, u, ex1 - ex0, grid, gw, gh, skin, plain, lash, inkPx,
            if (LID_CLEAN) runCatching { faceTone(pw, ph, rx, ry, w, a0, a1, tl, bl, ex1 - ex0, get) }.getOrNull() else null)
            .let { runCatching { foldOf(w, h, ry, px, lum, tl, bl, open, close, u, ex1 - ex0, a0, a1, skin, plain, lash) }.getOrNull() }
            ?.also { d -> if (TIPS_TO_SKIN) d.tips = runCatching { outerTips(pw, ph, rx, ry, w, a0, a1, tl, bl, ex1 - ex0, u, get) }.getOrNull() } else null
        return Lid(lash, skin, open, close, hasLash, plain, fold)
    }

    /**
     * 👁️ (1-ene-2027, entrega 947) LID_FROM_CREASE: EL PÁRPADO NACE EN LA LÍNEA DE EXPRESIÓN. Arriba del ojo hay una rayita (el pliegue del
     * párpado) y debajo otra: al cerrar, la piel baja desde la de ARRIBA y se estira hasta el borde del ojo; la de abajo sube apenas desde la
     * suya. Las dos rayitas se buscan en cada foto, así sirve para cualquier párpado (almendrado, redondo, encapotado, hundido, caído,
     * prominente). En el párpado sin pliegue (monolid) no hay rayita: la piel baja lisa, sin ningún borde. Las pestañas bajan enteras con
     * él y en su lugar queda la piel que tapaban. false: como en la entrega 946.
     */
    private const val LID_FROM_CREASE = true

    /**
     * 🧽 (1-ene-2027, entrega 949) SKIN_ABOVE: al bajar el párpado, TODO lo de encima del pliegue es PIEL: de la pestaña de la foto no queda ni la
     * sombra de un pelito. Cada punto toma el tono de la piel que tiene a los lados siguiendo el pliegue (sin contar lo que es más oscuro que
     * ella) y se le pone el mismo granito. El pliegue se vuelve a pintar con su propio color y la ceja no se toca. false: como en la 948.
     */
    private const val SKIN_ABOVE = true

    private fun skinAbove(w: Int, h: Int, capH: Int, a0: Int, a1: Int, ew: Float, u: Float, px: IntArray, lum: FloatArray, soft1: FloatArray, filled: FloatArray, hairy: FloatArray, born: BooleanArray,
                          up: FloatArray, has: Boolean, cr: FloatArray, cg: FloatArray, cb: FloatArray, cap: IntArray) {
        fun px1(f: Float) = maxOf(1, (ew * f).toInt())
        fun soft(v: Float): Float { val q = v.coerceIn(0f, 1f); return q * q * (3 - 2 * q) }
        fun ch(v: FloatArray, x: Int, y: Float): Float { val yy = (y - 0.5f).coerceIn(0f, h - 1.01f); val q = yy.toInt(); val f = yy - q; return v[q * w + x] * (1 - f) + v[(q + 1) * w + x] * f }
        fun even(v: FloatArray, m: Int): FloatArray { var g = v; repeat(2) { val o = g; g = FloatArray(w) { x -> var t = 0f; for (d in -m..m) t += o[(x + d).coerceIn(0, w - 1)]; t / (2 * m + 1) } }; return g }
        fun most(v: FloatArray, m: Int, big: Boolean): FloatArray = FloatArray(w) { x -> var t = v[x]; for (d in -m..m) { val q = v[(x + d).coerceIn(0, w - 1)]; if (big == (q > t)) t = q }; t }
        // dónde está de verdad la rayita del pliegue, columna por columna (para volver a pintarla sin que se corra)
        val gk = maxOf(2, px1(0.022f)); val line = if (!has) up else { val off = FloatArray(w) { x -> var bk = 0; var bl = 9e9f; for (k in -gk..gk) { val l = ch(filled, x, up[x] + k) * (1f + 0.05f * kotlin.math.abs(k) / gk); if (l < bl) { bl = l; bk = k } }; bk.toFloat() }
            val m = px1(0.05f); val md = FloatArray(w) { x -> val s = FloatArray(2 * m + 1) { off[(x - m + it).coerceIn(0, w - 1)] }; s.sort(); s[m] }; val s = even(md, px1(0.035f)); FloatArray(w) { up[it] + s[it] } }
        // hasta dónde suben los pelitos de la foto
        val far = ew * 0.26f; val tips = FloatArray(w) { x -> var m = 0f; for (y in maxOf((line[x] - far).toInt(), 0)..(line[x] - ew * 0.01f).toInt().coerceIn(0, h - 1)) if (born[y * w + x] && hairy[y * w + x] > 0.25f) { m = line[x] - y; break }; m }
        val some = tips.filter { it > 0f }; if (some.size < (a1 - a0) * 0.06f) return
        val usual = median(some); val reach = even(most(tips, px1(0.07f), true), px1(0.04f))
        // la ceja: donde la piel se pone oscura de nuevo
        val brow = even(most(FloatArray(w) { x -> var mx = 0f; var d = ew * 0.04f; var hit = 9e5f; while (d < far) { val y = line[x] - d; if (y < 1f) break; val l = ch(cr, x, y) * 0.3f + ch(cg, x, y) * 0.59f + ch(cb, x, y) * 0.11f; if (l > mx) mx = l; if (l < mx * 0.84f) { hit = d; break }; d += 1f }; minOf(hit, far * 1.4f) }, px1(0.05f), false), px1(0.03f))
        val top = FloatArray(w) { minOf(maxOf(reach[it], usual * 0.8f) + ew * 0.055f, brow[it] - ew * 0.03f, far).coerceAtLeast(ew * 0.05f) }
        val low = ew * 0.034f; val n = 8; val q0 = IntArray(2 * n + 1); val lv = FloatArray(2 * n + 1); val wv = FloatArray(2 * n + 1)
        val sr = FloatArray(w * capH); val sg = FloatArray(w * capH); val sb = FloatArray(w * capH); val on = FloatArray(w * capH)
        for (x in 0 until w) for (y in maxOf((line[x] - top[x]).toInt() - 2, 0)..minOf((line[x] + low).toInt() + 1, capH - 1)) { val d = line[x] - (y + 0.5f)
            val half = ew * (0.05f + 0.045f * soft((kotlin.math.abs(d) - ew * 0.015f) / (ew * 0.03f))); val c0 = px[y * w + x]
            for (k in q0.indices) { val xx = (x + (k - n) * half / n + 0.5f).toInt().coerceIn(0, w - 1); val yy = (line[xx] - d).toInt().coerceIn(0, h - 1); val i = yy * w + xx; q0[k] = i; lv[k] = soft1[i]
                wv[k] = if (k != n && d > top[xx] + 1f) 0f else (1.03f - hairy[i]) * (1.1f - kotlin.math.abs(k - n) / (n + 1f)) }
            // (una recta a lo largo del pliegue: respeta la sombra que va cambiando; lo que queda más oscuro que ella es pestaña y no cuenta)
            val base = wv.copyOf(); var a = 0f; var b = 0f
            for (pass in 0..4) { var s0 = 0f; var s1 = 0f; var s2 = 0f; var t0 = 0f; var t1 = 0f
                for (k in wv.indices) { val z = (k - n) / n.toFloat(); val g = wv[k]; s0 += g; s1 += g * z; s2 += g * z * z; t0 += g * lv[k]; t1 += g * z * lv[k] }
                val det = s0 * s2 - s1 * s1 + 1e-3f * s0 * s0; b = (s0 * t1 - s1 * t0) / maxOf(det, 1e-6f); a = (t0 - b * s1) / maxOf(s0, 1e-6f)
                if (pass < 4) { val tol = 2f + a.coerceAtLeast(0f) * (if (pass < 2) 0.05f else 0.025f); for (k in wv.indices) { val r = (lv[k] - a - b * (k - n) / n) / (if (lv[k] < a + b * (k - n) / n) tol else tol * 2.5f); wv[k] = base[k] * kotlin.math.exp(-r * r) + 1e-5f } } }
            var s0 = 0f; var s1 = 0f; var s2 = 0f; for (k in wv.indices) { val z = (k - n) / n.toFloat(); s0 += wv[k]; s1 += wv[k] * z; s2 += wv[k] * z * z }; val det = maxOf(s0 * s2 - s1 * s1 + 1e-3f * s0 * s0, 1e-6f)
            fun tone(f: (Int) -> Int): Float { var t0 = 0f; var t1 = 0f; for (k in wv.indices) { val z = (k - n) / n.toFloat(); val c = f(px[q0[k]]); t0 += wv[k] * c; t1 += wv[k] * z * c }; return (t0 - (s0 * t1 - s1 * t0) / det * s1) / maxOf(s0, 1e-6f) }
            val i = y * w + x; if ((c0 ushr 24) < 200) continue; sr[i] = tone { rr(it) }; sg[i] = tone { gg(it) }; sb[i] = tone { bb(it) }; on[i] = 1f }
        // (parejo también de arriba a abajo, menos en la rayita, que queda nítida)
        val rad = px1(0.012f); val no = blur(blur(on, w, capH, rad), w, capH, rad); val mr = blur(blur(sr, w, capH, rad), w, capH, rad); val mg = blur(blur(sg, w, capH, rad), w, capH, rad); val mb = blur(blur(sb, w, capH, rad), w, capH, rad)
        // el granito de ESTA piel
        val smooth = blur(lum, w, h, 2); val rough = ArrayList<Float>(); for (x in a0..a1 step 2) for (y in maxOf((line[x] - top[x]).toInt(), 0)..maxOf((line[x] - ew * 0.04f).toInt(), 0) step 2) { val i = y * w + x; if (hairy[i] <= 0f) rough += kotlin.math.abs(lum[i] - smooth[i]) }
        val grain = (if (rough.size < 20) 0f else median(rough) * 1.48f).coerceAtMost(7f); var seed = 21; val nz = blur(FloatArray(w * capH) { seed = seed * 1103515245 + 12345; ((seed ushr 16) and 0x7FFF) / 16383.5f - 1f }, w, capH, 1)
        for (y in 0 until capH) for (x in 0 until w) { val i = y * w + x; if (on[i] <= 0f) continue; val d = line[x] - (y + 0.5f)
            val side = maxOf(a0 - x, x - a1, 0); val al = soft((d + low) / (ew * 0.014f)) * soft((top[x] - d) / (ew * 0.05f)) * (1f - soft((side - ew * 0.08f) / (ew * 0.055f))); if (al < 0.01f) continue
            val z = soft((d - ew * 0.018f) / (ew * 0.02f)) * (if (no[i] > 0.05f) 1f else 0f); val g = nz[i] / 0.192f * grain * 0.85f; val q = maxOf(no[i], 0.05f)
            val r1 = sr[i] * (1 - z) + mr[i] / q * z + g; val g1 = sg[i] * (1 - z) + mg[i] / q * z + g; val b1 = sb[i] * (1 - z) + mb[i] / q * z + g
            val o = cap[i]; val oa = (o ushr 24) / 255f * (1 - al); val t = oa + al
            cap[i] = argb(1f - (1f - (o ushr 24) / 255f) * (1f - al), (rr(o) * oa + r1 * al) / t, (gg(o) * oa + g1 * al) / t, (bb(o) * oa + b1 * al) / t) }
    }

    /**
     * 🌫️ (1-ene-2027, entrega 954) CREASE_SOFT: la línea de expresión de arriba, MÁS TENUE con el ojo cerrado. Queda en el mismo lugar y con la misma forma;
     * solo se acerca al color de la piel que tiene encima y debajo. 0 = como en la foto (entrega 953) · 1 = sin línea.
     * (entrega 955) PAREJA en todo el largo y en los dos ojos: donde la foto la trae más oscura o más gruesa (la punta junto a la nariz), se atenúa más.
     */
    const val CREASE_SOFT = 0.5f

    /** El velo de [CREASE_SOFT]: el color parejo de la piel que rodea la línea [up], solo encima de ella. */
    private fun creaseVeil(w: Int, h: Int, capH: Int, a0: Int, a1: Int, ew: Float, px: IntArray, up: FloatArray, close: FloatArray, own: IntArray, h1: Int, smooth: IntArray, h2: Int, cap: IntArray, nose: Int): IntArray {
        fun soft(v: Float): Float { val q = v.coerceIn(0f, 1f); return q * q * (3 - 2 * q) }
        // cómo se ve ese punto con el ojo ya cerrado
        fun shut(x: Int, y: Int, o: FloatArray) { val i = y.coerceIn(0, h - 1) * w + x; var r = rr(px[i]).toFloat(); var g = gg(px[i]).toFloat(); var b = bb(px[i]).toFloat()
            fun over(c: Int) { val a = (c ushr 24) / 255f; r = r * (1 - a) + rr(c) * a; g = g * (1 - a) + gg(c) * a; b = b * (1 - a) + bb(c) * a }
            if (i < cap.size) over(cap[i])
            val t = (y + 0.5f - up[x]) / maxOf(close[x] - up[x], 1f); if (t in 0f..1f && x in a0..a1) { over(own[(t * h1).toInt().coerceIn(0, h1 - 1) * w + x]); over(smooth[(t * h2).toInt().coerceIn(0, h2 - 1) * w + x]) }
            o[0] = r; o[1] = g; o[2] = b }
        fun box(p: FloatArray, m: Int): FloatArray { var g = p; repeat(2) { val q = g; g = FloatArray(w) { x -> var t = 0f; for (d in -m..m) t += q[(x + d).coerceIn(0, w - 1)]; t / (2 * m + 1) } }; return g }
        fun calm(p: FloatArray, m: Int) = FloatArray(w) { x -> val s = FloatArray(2 * m + 1) { p[(x - m + it).coerceIn(0, w - 1)] }; s.sort(); s[m] }
        fun px1(f: Float) = maxOf(1, (ew * f).toInt())
        val o = FloatArray(3); fun lit(x: Int, y: Int): Float { shut(x, y, o); return o[0] * 0.3f + o[1] * 0.59f + o[2] * 0.11f }
        // (donde la línea baja inclinada hacia la esquina, en vertical es más gruesa)
        val tilt = px1(0.05f).let { m -> box(FloatArray(w) { x -> val s = (up[(x + m).coerceAtMost(w - 1)] - up[(x - m).coerceAtLeast(0)]) / (2f * m); kotlin.math.sqrt(1f + s * s).coerceAtMost(1.7f) }, px1(0.02f)) }
        // 1) por dónde va de verdad lo más oscuro de la línea
        val off = box(calm(FloatArray(w) { x -> val n = (ew * 0.045f * tilt[x]).toInt().coerceAtLeast(1); var bk = 0; var bl = 9e9f
            for (k in -n..n) { val l = lit(x, (up[x] + k).toInt()) * (1f + 0.05f * kotlin.math.abs(k) / n); if (l < bl) { bl = l; bk = k } }; bk.toFloat() }, px1(0.05f)), px1(0.03f))
        val line = FloatArray(w) { up[it] + off[it] }
        // 2) la piel de encima y la de debajo (cerca de la esquina, si ahí abajo ya está la pestaña, solo la de encima)
        val skin = Array(2) { Array(3) { FloatArray(w) } }
        for (x in 0 until w) for (sd in 0..1) { val sg = if (sd == 0) -1 else 1; var n = 0
            for (k in 0..3) { val y = line[x] + sg * ew * (0.058f + 0.010f * k) * tilt[x]; if (sd == 1 && x in a0..a1 && y > close[x] - ew * 0.045f) continue; shut(x, y.toInt(), o); for (q in 0..2) skin[sd][q][x] += o[q]; n++ }
            for (q in 0..2) skin[sd][q][x] = if (n > 0) skin[sd][q][x] / n else skin[0][q][x] }
        for (sd in 0..1) for (q in 0..2) skin[sd][q] = box(skin[sd][q], px1(0.02f))
        fun lum3(s: Array<FloatArray>, x: Int) = s[0][x] * 0.3f + s[1][x] * 0.59f + s[2][x] * 0.11f
        // 3) cuánto más oscura que la piel es la línea en cada columna, y cuánto mide de alto
        val dark = FloatArray(w); val tall = FloatArray(w)
        for (x in 0 until w) { val b = maxOf((lum3(skin[0], x) + lum3(skin[1], x)) / 2f, 1f); val y0 = line[x].toInt(); val l = (lit(x, y0 - 1) + lit(x, y0) * 2f + lit(x, y0 + 1)) / 4f; val d = (1f - l / b).coerceIn(0f, 0.9f); dark[x] = d
            val cut = b * (1f - d * 0.35f); var n = 0; for (sg in intArrayOf(-1, 1)) { var k = 1; while (k < ew * 0.075f * tilt[x] && lit(x, y0 + sg * k) < cut) k++; n = maxOf(n, k) }; tall[x] = if (d > 0.03f) n.toFloat() else 0f }
        val dk = box(calm(dark, px1(0.02f)), px1(0.012f)); val hi = box(calm(tall, px1(0.03f)), px1(0.02f))
        // 4) PAREJA: lo que queda de la línea es lo mismo en todo el largo; donde la foto la trae más marcada, se atenúa más
        val span = a1 - a0; val usual = median(((a0 + span * 22 / 100)..(a1 - span * 22 / 100)).map { dk[it] }); val keep = minOf(usual * (1f - CREASE_SOFT), 0.12f)
        // (y hacia la nariz se va perdiendo, como en una persona: ahí la foto trae el borde oscuro del ojo abierto)
        fun left(x: Int): Float { if (nose == 0) return keep; val n = (if (nose == 1) a1 - x else x - a0).toFloat() / maxOf(span, 1); return keep * (1f - 0.65f * soft((0.34f - n) / 0.30f)) }
        val out = IntArray(w * capH)
        for (x in 0 until w) { val away = maxOf(a0 - x, x - a1, 0); val e = 1f - soft((away - ew * 0.06f) / (ew * 0.08f)); if (e <= 0f) continue
            val much = (if (dk[x] > 0.01f) 1f - left(x) / dk[x] else 0f).coerceIn(CREASE_SOFT, 0.94f); val full = maxOf(hi[x], ew * 0.028f * tilt[x]) + ew * 0.006f; val fade = ew * 0.022f * tilt[x]
            for (y in maxOf((line[x] - full - fade).toInt(), 0)..minOf((line[x] + full + fade).toInt() + 1, capH - 1)) { val d = y + 0.5f - line[x]
                val a = much * e * soft((full + fade - kotlin.math.abs(d)) / fade); if (a <= 0.004f) continue
                val t = soft((d / (ew * 0.058f * tilt[x]) + 1f) / 2f); fun c(q: Int) = skin[0][q][x] * (1 - t) + skin[1][q][x] * t
                out[y * w + x] = argb(a, c(0), c(1), c(2)) } }
        return out
    }

    private fun creaseFold(pw: Int, ph: Int, rx: Int, ry: Int, w: Int, h: Int, px: IntArray, lum: FloatArray, tl: FloatArray, bl: FloatArray, open: FloatArray, close: FloatArray, u: Float,
                           ew: Float, a0: Int, a1: Int, grid: Array<FloatArray>, gw: Int, gh: Int, skin: IntArray, plain: IntArray, lash: IntArray, ink: IntArray,
                           get: (Int, Int, Int, Int) -> IntArray): Fold? {
        smoothLid(w, h, ry, a0, a1, px, tl, close, u, ew, grid, gw, gh, skin, plain, lash, ink, runCatching { faceTone(pw, ph, rx, ry, w, a0, a1, tl, bl, ew, get) }.getOrNull())
        val n = FOLD_N; fun at(v: FloatArray, i: Int): Float = v[(w * i / n).coerceIn(0, w - 1)]
        fun px1(f: Float) = maxOf(1, (ew * f).toInt())
        fun even(v: FloatArray, m: Int): FloatArray { var g = v; repeat(2) { val o = g; g = FloatArray(w) { x -> var t = 0f; for (d in -m..m) t += o[(x + d).coerceIn(0, w - 1)]; t / (2 * m + 1) } }; return g }
        fun calm(v: FloatArray, m: Int, q: Float): FloatArray = FloatArray(w) { x -> val s = FloatArray(2 * m + 1) { v[(x - m + it).coerceIn(0, w - 1)] }; s.sort(); s[((s.size - 1) * q).toInt()] }
        fun lu(x: Int, y: Float): Float { val yy = (y - 0.5f).coerceIn(0f, h - 1.01f); val q = yy.toInt(); val f = yy - q; val xx = x.coerceIn(0, w - 1); return lum[q * w + xx] * (1 - f) + lum[(q + 1) * w + xx] * f }
        /** La luz siguiendo la curva [base] (a [k] de distancia, hacia arriba con [dir] = -1), sin los pelitos: entre vecinos manda la piel, que es lo claro. */
        fun along(base: FloatArray, dir: Int, tall: Int, half: Int): FloatArray {
            val st = maxOf(1, half / 6); val out = FloatArray(w * (tall + 1)); val s = FloatArray(2 * (half / st) + 1)
            for (k in 0..tall) for (x in 0 until w) { var mx = 0f
                for (q in s.indices) { val xx = (x + (q - half / st) * st).coerceIn(0, w - 1); s[q] = lu(xx, base[xx] + dir * k); if (s[q] > mx) mx = s[q] }
                val tau = 5f + mx * 0.03f; var a = 0f; var b = 0f; for (e in s) { val g = kotlin.math.exp((e - mx) / tau); a += g; b += g * e }
                out[k * w + x] = b / a }
            return out
        }
        /** La rayita (más oscura que lo de arriba y lo de abajo) que corre a lo largo de la curva: su distancia por columna y qué tan segura es. */
        fun line(c: FloatArray, tall: Int, d: Int, from: FloatArray, upTo: Int, tone: FloatArray, far: Float): Pair<FloatArray, FloatArray> {
            val sum = FloatArray(w * (tall + 2)); for (x in 0 until w) for (k in 0..tall) sum[(k + 1) * w + x] = sum[k * w + x] + c[k * w + x]
            fun mean(x: Int, p: Int, q: Int): Float { val i = p.coerceIn(0, tall); val j = q.coerceIn(i, tall); return (sum[(j + 1) * w + x] - sum[i * w + x]) / (j - i + 1) }
            val v = FloatArray(w * (tall + 1)) { -0.05f }; val hd = maxOf(1, d / 2)
            for (x in a0..a1) { val lo = (from[x] + ew * 0.012f).toInt()
                for (k in maxOf(lo, 1)..minOf(upTo, tall - 1)) { val a = mean(x, k + hd, k + hd + d); val p = maxOf(k - hd - d, lo); val b = if (k - hd - p >= maxOf(1, d / 3)) mean(x, p, k - hd) else c[k * w + x]
                    v[k * w + x] = (minOf(a, b) - c[k * w + x]) / maxOf(tone[x], 20f) - far * k / ew } }
            val e0 = a0 + px1(0.05f); val e1 = a1 - px1(0.05f); val s = FloatArray(w * (tall + 1)); val fr = ByteArray(w * (tall + 1))
            for (k in 0..tall) s[k * w + e0] = v[k * w + e0]
            for (x in e0 + 1..e1) for (k in 0..tall) { var b = -9e9f; var bq = 0; for (q in -2..2) { if (k + q !in 0..tall) continue; val z = s[(k + q) * w + x - 1] - 0.005f * kotlin.math.abs(q); if (z > b) { b = z; bq = q } }
                s[k * w + x] = b + v[k * w + x]; fr[k * w + x] = bq.toByte() }
            var k = (0..tall).maxByOrNull { s[it * w + e1] }!!; val off = FloatArray(w); val sure = FloatArray(w)
            for (x in e1 downTo e0) { off[x] = k.toFloat(); sure[x] = v[k * w + x] + far * k / ew; k = (k + fr[k * w + x]).coerceIn(0, tall) }
            for (x in 0 until e0) off[x] = off[e0]; for (x in e1 + 1 until w) off[x] = off[e1]
            return off to sure
        }
        val lid = even(open, px1(0.02f)); val tall = px1(0.32f)
        val cu = along(lid, -1, tall, px1(0.03f))
        val tone = even(FloatArray(w) { x -> val s = (px1(0.05f)..tall step 2).map { cu[it * w + x] }.sorted(); s[(s.size * 0.65f).toInt()] }, px1(0.08f))
        // (lo macizo de la pestaña, pegado al borde del ojo)
        fun solid(q: Float) = even(calm(FloatArray(w) { x -> if (x !in a0..a1) 0f else { var k = 0; var last = 0; var miss = 0; while (k <= ew * 0.17f && (miss <= 2 * u + 1 || (last == 0 && k < ew * 0.045f))) { if (cu[k.coerceAtMost(tall) * w + x] < tone[x] * 0.66f * q) { last = k; miss = 0 } else miss++; k++ }; last.toFloat() } }, px1(0.05f), 0.5f), px1(0.03f))
        val thick0 = solid(1f)
        // (en una piel oscura, o con sombra, el mismo párpado parece pestaña: si no aparece la rayita, se busca también más cerca del ojo)
        val m0 = a0 + ((a1 - a0) * 0.22f).toInt(); val m1 = a1 - ((a1 - a0) * 0.22f).toInt(); var ou = FloatArray(w); var su = FloatArray(w); var has = false
        for (q in floatArrayOf(1f, 0.75f, 0.55f)) { val (o, s) = line(cu, tall, px1(0.032f), if (q == 1f) thick0 else solid(q), px1(0.30f), tone, 0.03f); val z = (m0..m1).map { s[it] }
            val ok = z.count { it > 0.010f } > z.size * (if (q == 1f) 0.6f else 0.75f) && z.average() > (if (q == 1f) 0.016 else 0.03); if (q == 1f || ok) { ou = o; su = s }; if (ok) { has = true; break } }
        val sureU = (m0..m1).map { su[it] }
        // (sin pliegue: la piel empieza a bajar un poco más arriba de la pestaña, o en tu línea si la pusiste más arriba)
        val offU = if (has) settle(FloatArray(w) { median(ou.slice(m0..m1)) }, ou, FloatArray(w) { if (it in a0..a1) ((su[it] - 0.004f) / 0.05f).coerceIn(0f, 1f) else 0f }, a0, a1, Math.pow(ew * 0.05, 4.0), ew * 0.02f) else { val mine = even(FloatArray(w) { lid[it] - (tl[it.coerceIn(a0, a1)] - ry) }, px1(0.06f)); FloatArray(w) { maxOf(thick0[it] + ew * 0.13f, mine[it]).coerceAtMost(ew * 0.30f) } }
        val up = FloatArray(w) { (lid[it] - maxOf(offU[it], 1f)).coerceIn(1f, h - 3f) }
        // (un párpado maquillado oscuro no es pestaña: lo macizo se mide contra el tono del propio párpado)
        val tint = if (!has) 1f else { fun top(x: Int): Float { var m = 0f; for (k in (ew * 0.012f).toInt()..maxOf((offU[x] - ew * 0.02f).toInt(), (ew * 0.012f).toInt())) m = maxOf(m, cu[k.coerceIn(0, tall) * w + x]); return m }
            (median((m0..m1).map { top(it) }) / maxOf(median((m0..m1).map { tone[it] }), 1f)).coerceIn(0.4f, 1f) }
        val thick = if (tint < 0.9f) solid(tint) else thick0
        // la rayita de ABAJO del ojo
        val shut = even(close, px1(0.02f)); val deep = px1(0.33f); val cl2 = along(shut, 1, deep, px1(0.03f))
        val toneL = even(FloatArray(w) { x -> val s = (px1(0.05f)..deep step 2).map { cl2[it * w + x] }.sorted(); s[(s.size * 0.65f).toInt()] }, px1(0.08f))
        val (ol, sl) = line(cl2, deep, px1(0.05f), FloatArray(w) { ew * 0.06f }, px1(0.30f), toneL, 0.01f); val sureL = (m0..m1).map { sl[it] }
        val hasL = sureL.count { it > 0.005f } > sureL.size * 0.6f && sureL.average() > 0.008
        val offL = if (hasL) even(calm(ol, px1(0.04f), 0.5f), px1(0.04f)) else even(FloatArray(w) { maxOf(bl[it.coerceIn(a0, a1)] - ry - shut[it], ew * 0.08f) }, px1(0.03f))
        val lowY = FloatArray(w) { (shut[it] + offL[it]).coerceIn(1f, h - 1f) }

        // 🧽 la foto SIN pestañas encima del ojo. Un pelito es oscuro y ANGOSTO si se mira a lo largo del pliegue; el pliegue, las sombras y la
        //    ceja no. Donde hay un pelito va la piel de sus lados, siguiendo el pliegue (así el pliegue no se borra)
        fun ch(v: FloatArray, x: Int, y: Float): Float { val yy = (y - 0.5f).coerceIn(0f, h - 1.01f); val q = yy.toInt(); val f = yy - q; return v[q * w + x] * (1 - f) + v[(q + 1) * w + x] * f }
        fun road(x: Int, y: Float, xx: Int): Float { val s = (y - up[x]) / maxOf(open[x] - up[x], 1f); return if (s <= 0f) up[xx] + y - up[x] else up[xx] + s * maxOf(open[xx] - up[xx], 1f) }
        val zone = ew * 0.26f; fun rows(x: Int) = maxOf((up[x] - zone).toInt(), 0)..minOf(open[x].toInt() + 1, h - 1)
        val hw = maxOf(2, px1(0.018f)); val hj = maxOf(1, hw / 5); val hs = hw / hj; val calmL = if (u > 1.2f) blur(lum, w, h, 1) else lum
        fun pass(v: FloatArray, big: Boolean): FloatArray { val o = v.copyOf(); for (x in 0 until w) for (y in rows(x)) { var b = if (big) 0f else 999f
            for (k in -hs..hs) { val xx = (x + k * hj).coerceIn(0, w - 1); val e = ch(v, xx, road(x, y + 0.5f, xx)); if (big == (e > b)) b = e }; o[y * w + x] = b }; return o }
        val filled = pass(pass(calmL, true), false); val hairy = FloatArray(w * h) { ((filled[it] - calmL[it]) / maxOf(filled[it], 1f) - 0.06f).coerceAtLeast(0f) / 0.06f }; for (q in hairy.indices) hairy[q] = minOf(hairy[q], 1f)
        val cr = FloatArray(w * h); val cg = FloatArray(w * h); val cb = FloatArray(w * h); val half = px1(0.055f); val st = maxOf(1, half / 7); val k2 = half / st; val sp = IntArray(2 * k2 + 1); val sv = FloatArray(2 * k2 + 1)
        for (x in 0 until w) for (y in rows(x)) { val i = y * w + x; var mx = 0f
            for (q in sp.indices) { val xx = (x + (q - k2) * st).coerceIn(0, w - 1); sp[q] = (road(x, y + 0.5f, xx) - 0.5f + 0.5f).toInt().coerceIn(0, h - 1) * w + xx; sv[q] = calmL[sp[q]]; if (sv[q] > mx) mx = sv[q] }
            val tau = 8f + mx * 0.04f; var a = 0f; var b0 = 0f; var b1 = 0f; var b2 = 0f
            for (q in sp.indices) { val z = 1.02f - hairy[sp[q]]; val g = z * z * kotlin.math.exp((sv[q] - mx) / tau) * (1.1f - kotlin.math.abs(q - k2) / (k2 + 1f)); val c = px[sp[q]]; a += g; b0 += g * rr(c); b1 += g * gg(c); b2 += g * bb(c) }
            cr[i] = b0 / a; cg[i] = b1 / a; cb[i] = b2 / a }
        // 🎨 el color: el del párpado que se ve con el ojo abierto (con su maquillaje) y el de la piel de encima del pliegue
        val flat0 = FloatArray(w) { open[it] - thick[it] - ew * 0.014f }; val seen = FloatArray(w) { if (it in a0..a1) ((flat0[it] - up[it] - ew * 0.03f) / (ew * 0.03f)).coerceIn(0f, 1f) else 0f }
        fun col(x: Int, y0: Float, y1: Float, v: FloatArray): Float { var t = 0f; for (q in 0..5) t += ch(v, x, y0 + (y1 - y0) * (q + 0.5f) / 6f); return t / 6f }
        val rgb = arrayOf(cr, cg, cb); val face = Array(3) { q -> even(FloatArray(w) { col(it, up[it] - ew * 0.085f, up[it] - ew * 0.03f, rgb[q]) }, px1(0.05f)) }
        val wide = px1(0.09f); val wt = even(seen, wide)
        val plat = Array(3) { q -> val s = even(FloatArray(w) { if (seen[it] > 0f) seen[it] * col(it, up[it] + ew * 0.022f, flat0[it], rgb[q]) else 0f }, wide); FloatArray(w) { val t = (wt[it] / 0.25f).coerceIn(0f, 1f); (if (wt[it] > 0.01f) s[it] / wt[it] else 0f) * t + face[q][it] * (1 - t) } }
        fun soft(v: Float): Float { val q = v.coerceIn(0f, 1f); return q * q * (3 - 2 * q) }
        fun ends(x: Int): Float = soft((minOf(x - a0, a1 - x) + ew * 0.014f) / (ew * 0.026f))
        // (cerca de las dos puntas el color se va al de la piel que hay arriba y abajo de esa esquina: así no se nota dónde termina el párpado)
        val under = Array(3) { q -> even(FloatArray(w) { x -> var mx = 0f; var a = 0f; var b = 0f
            for (k in 0..7) { val y = (close[x] + ew * (0.035f + 0.01f * k)).toInt().coerceIn(0, h - 1); val c = px[y * w + x]; val l = lum[y * w + x]; if (l > mx) mx = l }
            for (k in 0..7) { val y = (close[x] + ew * (0.035f + 0.01f * k)).toInt().coerceIn(0, h - 1); val c = px[y * w + x]; val g = kotlin.math.exp((lum[y * w + x] - mx) / 12f); a += g; b += g * (if (q == 0) rr(c) else if (q == 1) gg(c) else bb(c)) }
            b / a }, px1(0.04f)) }
        // (y la foto sin la pestaña que se asoma hacia AFUERA de cada esquina: lo oscuro y angosto se rellena con la piel de arriba y de abajo)
        val fr = FloatArray(w * h) { rr(px[it]).toFloat() }; val fg = FloatArray(w * h) { gg(px[it]).toFloat() }; val fb = FloatArray(w * h) { bb(px[it]).toFloat() }; val poke = FloatArray(w * h); val lift = FloatArray(w) { 9e9f }; val hv = px1(0.05f); val n1 = px1(0.15f)
        for (x in 0 until w) { val k = maxOf(a0 - x, x - a1); if (k < -px1(0.10f) || k > n1) continue
            val y0 = (up[x] - ew * 0.10f).toInt().coerceIn(0, h - 1); val y1 = (close[x] + ew * 0.16f).toInt().coerceIn(y0, h - 1); val nn = y1 - y0 + 1; if (nn < 8) continue
            val l = FloatArray(nn) { calmL[(y0 + it) * w + x] }; val hi = FloatArray(nn) { q -> var m = 0f; for (d in -hv..hv) m = maxOf(m, l[(q + d).coerceIn(0, nn - 1)]); m }
            val cl = FloatArray(nn) { q -> var m = 999f; for (d in -hv..hv) m = minOf(m, hi[(q + d).coerceIn(0, nn - 1)]); m }
            val m = FloatArray(nn) { q -> (((cl[q] - l[q]) / maxOf(cl[q], 1f) - 0.045f) / 0.08f).coerceIn(0f, 1f) }; val g = maxOf(1, (1.4f * u).toInt()); val bad = BooleanArray(nn) { q -> (-g..g).any { m[(q + it).coerceIn(0, nn - 1)] > 0.05f } }
            var q = 0; while (q < nn) { if (!bad[q]) { q++; continue }; val s = q; while (q < nn && bad[q]) q++
                if (y0 + q > open[x] - thick[x] - ew * 0.03f && y0 + s < close[x] && lift[x] > 8e9f) lift[x] = y0 + s - 1f
                fun at(v: FloatArray, a: Int): Float { var z = 0f; for (d in 0..2) z += v[(y0 + (a + d).coerceIn(0, nn - 1)) * w + x]; return z / 3f }
                for (v in arrayOf(fr, fg, fb)) { val c1 = if (q < nn) at(v, q) else at(v, s - 3); val c0 = if (s > 0 && k >= 0) at(v, s - 3) else c1; for (z in s until q) { val f = (z - s + 1f) / (q - s + 1f); v[(y0 + z) * w + x] = c0 * (1 - f) + c1 * f } }
                for (z in s until q) poke[(y0 + z) * w + x] = soft((minOf(z, nn - 1 - z) + 0.5f) / (ew * 0.03f)) * (1f - soft((k - ew * 0.09f) / (ew * 0.06f))) *
                    (if (k >= 0) 1f else maxOf(soft(1f + k / (ew * 0.03f)), soft(1f + k / (ew * 0.10f)) * ((y0 + z + 1.5f - close[x]) / 2f).coerceIn(0f, 1f))) } }
        // (solo lo que sale de la esquina: el granito de la piel de más allá no se toca)
        run { val on = joined(FloatArray(w * h) { val x = it % w; val y = it / w; val k = maxOf(a0 - x, x - a1); if (kotlin.math.abs(k) <= ew * 0.03f && y > up[x] && y < close[x] + ew * 0.05f && poke[it] > 0.4f) 1f else 0f }, poke, w, h, 1); for (i in poke.indices) if (!on[i]) poke[i] = 0f }
        val rs = px1(0.013f); val gr = blur(fr, w, h, rs); val gn = blur(fg, w, h, rs); val gb = blur(fb, w, h, rs); val pk = blur(poke, w, h, maxOf(1, (1.2f * u).toInt()))
        // (la misma piel sin el ojo: encima de la pestaña queda la foto tal cual; donde estaba el ojo se pasa de la piel de arriba a la de abajo)
        val low0 = Array(3) { q -> val v = if (q == 0) fr else if (q == 1) fg else fb; even(FloatArray(w) { x -> val k = maxOf(a0 - x, x - a1) / ew; val z = soft((k + 0.13f) / 0.05f); if (z <= 0f) under[q][x] else { var s = 0f; for (n in 0..4) s += v[(close[x] + ew * (0.008f + 0.006f * n)).toInt().coerceIn(0, h - 1) * w + x]; s / 5f * z + under[q][x] * (1 - z) } }, px1(0.012f)) }
        val lid0 = even(FloatArray(w) { x -> var y = minOf(flat0[x], lift[x]); var n = 0; while (n < ew * 0.09f && y > up[x] + 1f && ch(calmL, x, y) < tone[x] * tint * 0.76f) { y -= 1f; n++ }; maxOf(y, up[x] + 0.5f) }, px1(0.008f))
        val above = Array(3) { q -> even(FloatArray(w) { x -> var mx = 0f; var a = 0f; var b = 0f; for (pass in 0..1) for (k in 0..7) { val y = lid0[x] - ew * (0.003f + 0.004f * k); val l = ch(cr, x, y) * 0.3f + ch(cg, x, y) * 0.59f + ch(cb, x, y) * 0.11f
            if (pass == 0) mx = maxOf(mx, l) else { val g = kotlin.math.exp((l - mx) / 10f); a += g; b += g * ch(rgb[q], x, y) } }; b / a }, px1(0.016f)) }
        fun ground(q: Int, x: Int, y: Float): Float { val s = soft((y - lid0[x]) / (ew * 0.03f) + 1f); val z = ((y - lid0[x]) / maxOf(close[x] - lid0[x], 1f)).coerceIn(0f, 1f); val b = above[q][x] * (1 - z) + low0[q][x] * z; return if (s >= 1f) b else ch(rgb[q], x, y) * (1 - s) + b * s }
        // (si afuera la piel es mucho más oscura que el párpado, por sombra o maquillaje, el paso de un tono al otro es más largo)
        fun side(x: Int) = if (x - a0 < a1 - x) 0 else 1
        val step = FloatArray(2) { sd -> val x = (if (sd == 0) a0 + 2 else a1 - 2).coerceIn(a0, a1); val x2 = (if (sd == 0) a0 + px1(0.15f) else a1 - px1(0.15f)).coerceIn(a0, a1); var v = 0f; val fl = maxOf(face[0][x2] * 0.3f + face[1][x2] * 0.59f + face[2][x2] * 0.11f, 1f)
            for (k in 0..5) { val y = up[x] + (close[x] - up[x]) * (k + 0.5f) / 6f; v += kotlin.math.abs(ground(0, x, y) * 0.3f + ground(1, x, y) * 0.59f + ground(2, x, y) * 0.11f - fl) / fl / 6f }; ((v - 0.06f) / 0.24f).coerceIn(0f, 1f) }
        val mid = FloatArray(w) { soft((minOf(it - a0, a1 - it) / ew - 0.01f) / (if (has) 0.12f + 0.18f * step[side(it)] else 0.26f + 0.06f * step[side(it)])) }

        // 1) el párpado con el ojo abierto: su piel de verdad, del pliegue a la pestaña
        var h1 = 2; var h2 = 2; for (x in a0..a1) { h1 = maxOf(h1, (open[x] - up[x] + 1.5f).toInt()); h2 = maxOf(h2, (close[x] - up[x] + 1.5f).toInt()) }
        val own = IntArray(w * h1); val smooth = IntArray(w * h2); val rise = if (has) 0.016f else 0.10f; var seed = 7
        for (x in a0..a1) { val e = ends(x); if (e <= 0f) continue; val r1 = maxOf(open[x] - up[x], 1f); val r2 = maxOf(close[x] - up[x], 1f)
            for (j in 0 until h1) { val d = (j + 0.5f) / h1 * r1; val y = minOf(up[x] + d, maxOf(flat0[x], up[x] + 0.5f)); val z = seen[x]; val a = soft(d / (ew * rise)) * e * ((h1 - j) / 1.3f).coerceIn(0f, 1f)
                fun c(q: Int) = ch(rgb[q], x, y) * z + plat[q][x] * (1 - z)
                own[j * w + x] = argb(a, c(0), c(1), c(2)) }
            // 2) y cerrado: la misma piel ya estirada, con la sombra suave del pliegue, un poco de luz al medio y otra sombra junto a la pestaña
            for (j in 0 until h2) { val t = (j + 0.5f) / h2; val d = t * r2; val a = soft(d / (ew * (if (has) 0.03f else 0.13f))) * e * ((h2 - j) / 1.3f).coerceIn(0f, 1f)
                val light = 1f - (if (has) 0.12f * kotlin.math.exp(-d / (ew * 0.03f)) else 0f) + 0.03f * kotlin.math.sin(3.1416f * t) - 0.06f * soft((t - 0.78f) / 0.22f); val k = 0.8f
                seed = seed * 1103515245 + 12345; val grain = (((seed ushr 16) and 7) - 3.5f) * 0.5f
                fun c(q: Int) = (plat[q][x] * (1 - k) + face[q][x] * k) * light * mid[x] + (if (mid[x] >= 1f) 0f else { val w2 = soft((minOf(x - a0, a1 - x) / ew - 0.015f) / 0.07f); ((if (w2 < 1f) ground(q, x, up[x] + d) * (1 - w2) else 0f) + (face[q][x] * (1 - t) + low0[q][x] * t) * w2) * (1 - mid[x]) }) + grain
                smooth[j * w + x] = argb(a, c(0), c(1), c(2)) } }
        // 3) la piel de abajo, entre el borde del ojo y su línea de expresión
        var h3 = 0; for (x in a0..a1) h3 = maxOf(h3, (lowY[x] - close[x] + 0.5f).toInt())
        val low = if (h3 < 4 * u) null else IntArray(w * h3).also { o -> val off = maxOf(1f, 1.2f * u)
            for (x in a0..a1) for (j in 0 until h3) { val z = (j + 0.5f) / h3; val y = (close[x] + off + maxOf(lowY[x] - close[x] - off, 0f) * z - 0.5f).coerceIn(0f, h - 1.01f); val q = y.toInt(); val f = y - q; val c = px[q * w + x]; val d = px[(q + 1) * w + x]
                val a = ((1f - z) / 0.35f).coerceIn(0f, 1f) * ((j + 0.7f) / 2.4f).coerceIn(0f, 1f) * ends(x)
                o[j * w + x] = argb(a, rr(c) * (1 - f) + rr(d) * f, gg(c) * (1 - f) + gg(d) * f, bb(c) * (1 - f) + bb(d) * f) } }
        // 4) la pestaña entera (también las puntas que pasan el pliegue) baja con el párpado; donde estaba, queda la piel limpia
        val mine = FloatArray(w) { minOf(tl[it.coerceIn(a0, a1)] - ry, up[it]) }
        val band = FloatArray(w); splitLash(w, h, a0, a1, open, ew, plain, lash, band, lum, FloatArray(w) { if (has) up[it] + ew * 0.022f else up[it] })
        for (x in a0..a1) { val e = soft((minOf(x - a0, a1 - x) + ew * 0.004f) / (ew * 0.05f)); if (e < 1f) for (y in 0 until h) { val i = y * w + x; lash[i] = (((lash[i] ushr 24) * e).toInt() shl 24) or (lash[i] and 0xFFFFFF) } }
        // (la pestaña entera: lo macizo pegado al ojo y los pelitos que nacen de ahí, cada uno tan oscuro como se ve en la foto)
        val hair = IntArray(w * h); val amt = FloatArray(w * h); val dk = ArrayList<Int>()
        for (x in a0..a1) for (y in maxOf((open[x] - maxOf(thick[x], band[x])).toInt(), 0)..minOf(open[x].toInt(), h - 1)) if ((x + y) % 3 == 0 && lum[y * w + x] < tone[x] * tint * 0.5f) dk += px[y * w + x]
        val ink = if (dk.size < 12) floatArrayOf(face[0][(a0 + a1) / 2] * 0.36f, face[1][(a0 + a1) / 2] * 0.30f, face[2][(a0 + a1) / 2] * 0.28f) else floatArrayOf(median(dk.map { rr(it).toFloat() }), median(dk.map { gg(it).toFloat() }), median(dk.map { bb(it).toFloat() }))
        // (hacia las dos puntas del ojo la pestaña se va afinando; del lado de la nariz, más)
        val nose = (rx + (a0 + a1) / 2f - pw / 2f).let { if (kotlin.math.abs(it) < ew * 0.3f) 0 else if (it < 0) 1 else -1 }
        fun tallest(x: Int): Float { val l = (x - a0) * (if (nose == 1) 1.1f else 0.5f); val q = (a1 - x) * (if (nose == -1) 1.1f else 0.5f); return ew * 0.008f + minOf(l, q) }
        val il = ink[0] * 0.3f + ink[1] * 0.59f + ink[2] * 0.11f
        for (x in a0..a1) { val tt = tone[x] * tint; val first = up[x] + (if (has) ew * 0.022f else 0f); val y0 = first.toInt().coerceIn(0, h - 1); val y1 = (open[x] + 0.5f).toInt().coerceIn(y0, h - 1); var y = y1; var miss = 0f; var got = false; val e = soft((minOf(x - a0, a1 - x) + ew * 0.004f) / (ew * 0.05f))
            while (y >= y0 && (miss <= 1.5f * u + 1f || (!got && open[x] - y < ew * 0.045f))) { val i = y * w + x; val s = ((tt * 0.68f - calmL[i]) / (tt * 0.2f)).coerceIn(0f, 1f); if (s < 0.1f) miss++ else { miss = 0f; got = true }; amt[i] = s; y-- }
            for (yy in y0..y1) { val i = yy * w + x; val hi = open[x] - yy - 0.5f
                // (sin huecos por un brillo · y lo macizo muy alto es maquillaje, no pestaña)
                var v = maxOf(amt[i], ((thick[x] * 0.9f - hi) / (1.5f * u + 0.5f)).coerceIn(0f, 1f)) * ((ew * 0.075f - hi) / (ew * 0.03f) + 1f).coerceIn(0f, 1f); if (hairy[i] > 0f) v = maxOf(v, ((filled[i] - calmL[i]) / maxOf(filled[i] - il, 20f)).coerceIn(0f, 1f) * 1.15f)
                if (hi < band[x] * 0.75f) v = maxOf(v, (lash[i] ushr 24) / 255f, if (hi > -0.6f && band[x] > 0.6f) (band[x] * 0.75f - hi).coerceIn(0f, 1f) else 0f)
                v *= ((tallest(x) - hi) / (ew * 0.014f) + 1f).coerceIn(0f, 1f)
                if (has && hi > thick[x]) v *= soft((yy + 0.5f - first) / (ew * 0.045f))
                amt[i] = (v * e * (open[x] + 0.6f - yy).coerceIn(0f, 1f)).coerceIn(0f, 1f) } }
        run { val on = joined(FloatArray(w * h) { val x = it % w; if (x in a0..a1 && open[x] - it / w < maxOf(band[x] * 0.75f, thick[x]) + 1f && amt[it] > 0.35f) 1f else 0f }, FloatArray(w * h) { if (amt[it] > 0.12f) 1f else 0f }, w, h, 1); val near = maxAround(FloatArray(w * h) { if (on[it]) 1f else 0f }, w, h, 1)
            for (i in hair.indices) if (near[i] > 0f && amt[i] > 0f) { val c = px[i]; val z = ((lum[i] - il) / 40f).coerceIn(0f, 1f); hair[i] = argb(amt[i], rr(c) * (1 - z) + ink[0] * z, gg(c) * (1 - z) + ink[1] * z, bb(c) * (1 - z) + ink[2] * z) } }
        val capH = ((0 until w).maxOf { maxOf(up[it], if (it in a0..a1) 0f else close[it]) } + ew * 0.17f).toInt().coerceIn(2, h)
        val born = joined(FloatArray(w * h) { val x = it % w; val y = it / w + 0.5f; if (x in a0..a1 && y > up[x] && y < open[x] && hairy[it] > 0.95f) 1f else 0f }, hairy, w, h, maxOf(1, (1.1f * u).toInt()))
        val hm = blur(maxAround(FloatArray(w * capH) { val x = it % w; val y = it / w; val d = up[x] - (y + 0.5f); if (d < -ew * 0.03f || !born[it]) 0f else hairy[it] * ((zone - d) / (ew * 0.05f)).coerceIn(0f, 1f) }, w, capH, maxOf(1, (1.2f * u).toInt())), w, capH, maxOf(1, (0.8f * u).toInt()))
        val cap = IntArray(w * capH) { val a = (hm[it] * 1.3f).coerceAtMost(1f); val b = pk[it]; if (a + b < 0.02f) 0 else { val z = b / (a + b)
            argb(maxOf(a, b), cr[it] * (1 - z) + gr[it] * z, cg[it] * (1 - z) + gn[it] * z, cb[it] * (1 - z) + gb[it] * z) } }
        if (SKIN_ABOVE) runCatching { skinAbove(w, h, capH, a0, a1, ew, u, px, lum, calmL, filled, hairy, born, up, has, cr, cg, cb, cap) }
        val f = Fold(own, h1, smooth, h2, low, h3, FloatArray(n + 1) { at(up, it) }, FloatArray(n + 1) { maxOf(at(open, it), at(up, it) + 1f) }, FloatArray(n + 1) { maxOf(at(close, it), at(open, it), at(up, it) + 1f) },
            FloatArray(n + 1) { maxOf(at(lowY, it), at(close, it) + 0.5f) }, hair, cap, capH, FloatArray(n + 1) { at(band, it) })
        if (has && CREASE_SOFT > 0f) f.veil = runCatching { creaseVeil(w, h, capH, a0, a1, ew, px, up, close, own, h1, smooth, h2, cap, nose) }.getOrNull()      // 🌫️ (entrega 954)
        // 🪮 (948) los pelitos al cerrar: más largos si en la foto la pestaña es larga, cortitos si casi no se ve
        if (LashHairs.ON) { val high = ((a0 + px1(0.12f))..(a1 - px1(0.08f))).map { x -> var m = 0f; for (y in maxOf(up[x].toInt(), 0)..minOf(open[x].toInt(), h - 1)) if ((hair[y * w + x] ushr 24) > 76) { m = open[x] - y; break }; m }.sorted()
            val tall2 = (if (high.isEmpty()) 0f else high[(high.size * 0.85f).toInt().coerceAtMost(high.size - 1)]) / ew
            f.brush = FloatArray(n + 8).also { b ->
                for (i in 0..n) { val x = (w * i / n).coerceIn(a0, a1); b[i] = ((minOf(thick[x] * 0.9f, ew * 0.09f, tallest(x)) - band[x] * 0.42f) * 0.8f).coerceAtLeast(0f) }
                b[n + 1] = ew * (0.045f + 0.45f * tall2).coerceIn(0.055f, 0.095f); b[n + 2] = if (nose != 0) -nose.toFloat() else if (close[a0] > close[a1]) 1f else -1f
                b[n + 3] = a0 + ew * 0.035f; b[n + 4] = a1 - ew * 0.025f; for (q in 0..2) b[n + 5 + q] = ink[q] * 0.85f } }
        // ✂️ con el ojo abierto siguen escondidas las puntas de afuera, pero la línea de expresión ya no se borra
        if (TIPS_TO_SKIN) f.tips = runCatching { outerTips(pw, ph, rx, ry, w, a0, a1, FloatArray(w) { mine[it] + ry }, bl, ew, u, get) }.getOrNull()?.let { o ->
            for (y in 0 until o.h) for (x in 0 until o.w) { val xx = x + o.x0 - rx; val yy = y + o.y0 - ry; val i = y * o.w + x; if (o.px[i] == 0 || xx !in 0 until w || yy !in 0 until capH) continue
                val k = soft((ew * 0.045f - kotlin.math.abs(yy + 0.5f - up[xx])) / (ew * 0.02f)); if (k <= 0f) continue; val c = o.px[i]; val j = yy * w + xx
                o.px[i] = argb((c ushr 24) / 255f * (1 - k + k * (hm[j] * 1.3f).coerceAtMost(1f)), rr(c) * (1 - k) + cr[j] * k, gg(c) * (1 - k) + cg[j] * k, bb(c) * (1 - k) + cb[j] * k) }
            Tips(o.px, o.x0, o.y0, o.w, o.h, IntArray(o.w * o.h)) }
        return f
    }

    /** El mayor valor de [v] en un cuadrado de radio [rad] alrededor de cada punto. */
    private fun maxAround(v: FloatArray, w: Int, h: Int, rad: Int): FloatArray {
        val a = FloatArray(w * h); val o = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) { var t = 0f
            for (xx in maxOf(x - rad, 0)..minOf(x + rad, w - 1)) { val q = v[y * w + xx]; if (q > t) t = q }; a[y * w + x] = t }
        for (y in 0 until h) for (x in 0 until w) { var t = 0f
            for (yy in maxOf(y - rad, 0)..minOf(y + rad, h - 1)) { val q = a[yy * w + x]; if (q > t) t = q }; o[y * w + x] = t }
        return o
    }

    /** Los pelitos de [hair] que nacen en la pestaña [al] (saltándose huequitos de hasta [gap]). */
    private fun joined(al: FloatArray, hair: FloatArray, w: Int, h: Int, gap: Int): BooleanArray {
        val on = BooleanArray(w * h); val st = IntArray(w * h); var sp = 0
        for (i in 0 until w * h) if (al[i] > 0.5f) { on[i] = true; st[sp++] = i }
        while (sp > 0) {
            val i = st[--sp]; val x = i % w; val y = i / w
            for (dy in -2 * gap..gap) for (dx in -gap..gap) {
                val xx = x + dx; val yy = y + dy
                if (xx !in 0 until w || yy !in 0 until h) continue
                val j = yy * w + xx
                if (!on[j] && hair[j] > 0f) { on[j] = true; st[sp++] = j }
            }
        }
        return on
    }

    /** (marca por fuera) El color de la piel del párpado, sacado del MISMO párpado: lo que se ve entre la rayita de arriba y la pestaña. */
    private fun ownSkin(w: Int, h: Int, ry: Int, a0: Int, a1: Int, px: IntArray, lum: FloatArray, tl: FloatArray, al: FloatArray, open: FloatArray,
                        sl: Float, u: Float, ew: Float, grid: Array<FloatArray>, gw: Int, gh: Int) {
        val step2 = maxOf(1, (1.5f * u).toInt()); val own = ArrayList<Int>()
        for (y in 0 until h step step2) for (x in a0..a1 step step2) {
            if (y + ry < tl[x] + 2 * u || y > open[x]) continue
            var hit = false
            for (dy in -1..1) for (dx in -1..1) { val xx = (x + dx * 2 * rad0(u)).coerceIn(0, w - 1); val yy = (y + dy * 2 * rad0(u)).coerceIn(0, h - 1)
                if (al[yy * w + xx] > 0.08f) hit = true }
            if (!hit && lum[y * w + x] > sl * 0.5f) own += y * w + x
        }
        if (own.size >= 40) {
            val sg2 = ew * 0.09f
            for (q in grid.indices) {
                val x = w * (q % gw) / (gw - 1f); val y = h * (q / gw) / (gh - 1f); val g = grid[q]
                var n = 0f; var a = 0f; var b = 0f; var d = 0f
                for (i in own) {
                    val dx = (i % w - x) / sg2; val dy = (i / w - y) / (sg2 * 2.2f); val e = dx * dx + dy * dy
                    val k = 1f / (1f + e * e); val c = px[i]        // (de lejos también cuenta, pero poquito)
                    n += k; a += rr(c) * k; b += gg(c) * k; d += bb(c) * k
                }
                if (n > 0f) { g[0] = a / n; g[1] = b / n; g[2] = d / n }
            }
        }
    }

    /** (marca por fuera) Un brillo del ojo o de la piel que corta la pestaña: se rellena, para que no quede un hueco al bajar. */
    private fun fillShine(w: Int, h: Int, a0: Int, a1: Int, px: IntArray, inkPx: IntArray, al: FloatArray, open: FloatArray, u: Float, ew: Float) {
        val cnt = FloatArray(w); for (x in a0..a1) for (y in 0 until h) cnt[x] += al[y * w + x]
        val dkPx = (0 until w * h).filter { al[it] > 0.9f }.map { px[it] }
        if (dkPx.size > 10) {
            val ink = argb(1f, median(dkPx.map { rr(it).toFloat() }), median(dkPx.map { gg(it).toFloat() }), median(dkPx.map { bb(it).toFloat() }))
            val hw = maxOf(4, (ew * 0.09f).toInt())
            for (x in a0 + hw..a1 - hw) {
                val l = (1..hw).maxOf { cnt[x - it] }; val q = (1..hw).maxOf { cnt[x + it] }; val want = minOf(l, q) * 0.8f
                if (want < 3 * u || cnt[x] > want * 0.55f) continue
                for (y in maxOf((open[x] - want).toInt(), 0)..minOf(open[x].toInt(), h - 1)) { val i = y * w + x
                    val v = (y + 1 - open[x] + want).coerceIn(0f, 1f) * (open[x] - y).coerceIn(0f, 1f)
                    if (v > al[i]) { al[i] = v; inkPx[i] = ink } }
            }
        }
    }

    /** Cuánto sigue lo oscuro en la dirección de la pestaña ([tan]); corta apenas se pasa de [wide] × 1.5 por lado. */
    private fun runLen(dk: FloatArray, w: Int, h: Int, x: Int, y: Int, tan: Float, wide: Float): Float {
        var len = 1f; val stepX = 1f / kotlin.math.sqrt(1f + tan * tan); val low = maxOf(0.12f, dk[y * w + x] * 0.45f)
        for (sg in intArrayOf(-1, 1)) { var k = 1
            while (k <= wide * 1.5f) {
                val xx = (x + sg * k * stepX + 0.5f).toInt(); val yy = (y + sg * k * stepX * tan + 0.5f).toInt()
                if (xx !in 0 until w || yy !in 0 until h || dk[yy * w + xx] < low) break
                len++; k++
            } }
        return len
    }

    /** 👁️ (25-dic-2026, entrega 810) LID_SMOOTH: en el ojo marcado por fuera, el párpado cerrado es piel LISA desde tu línea hasta la
     *  pestaña que bajó (sin rayitas ni restos de la pestaña arriba). false: como en la entrega 809. */
    private const val LID_SMOOTH = true

    private fun smoothLid(w: Int, h: Int, ry: Int, a0: Int, a1: Int, px: IntArray, tl: FloatArray, close: FloatArray, u: Float, ew: Float,
                          grid: Array<FloatArray>, gw: Int, gh: Int, skin: IntArray, plain: IntArray, lash: IntArray, ink: IntArray, tone: Array<FloatArray>?) {
        // el color de la piel que está justo por ENCIMA de tu línea, columna por columna y suavizado: así la unión no se nota
        val raw = Array(w) { FloatArray(3) }; val b0 = maxOf(1, (1.5f * u).toInt()); val b1 = b0 + maxOf(4, (ew * 0.035f).toInt())
        for (x in a0..a1) {
            val t = (tl[x] - ry).toInt(); val v = ArrayList<Int>()
            for (y in maxOf(t - b1, 0)..maxOf(t - b0, 0)) if (y < h) v += px[y * w + x]
            raw[x][0] = median(v.map { rr(it).toFloat() }); raw[x][1] = median(v.map { gg(it).toFloat() }); raw[x][2] = median(v.map { bb(it).toFloat() })
        }
        val md = maxOf(3, (ew * 0.06f).toInt()); val tops = Array(w) { FloatArray(3) }
        for (q in 0..2) {
            val a = FloatArray(w); for (x in a0..a1) a[x] = median((-md..md).map { raw[(x + it).coerceIn(a0, a1)][q] })
            for (x in a0..a1) { var t = 0f; for (d in -md..md) t += a[(x + d).coerceIn(a0, a1)]; tops[x][q] = t / (2 * md + 1) }
        }
        // (las puntas de pestaña que se salieron de tu línea hacia arriba)
        val near = blur(maxAround(FloatArray(w * h) { if ((lash[it] ushr 24) > 20 && it / w + 0.5f < tl[it % w] - ry) 1f else 0f }, w, h, maxOf(3, (5 * u).toInt())), w, h, maxOf(1, (2 * u).toInt()))
        val fe = maxOf(2f, ew * (if (tone != null) 0.022f else 0.03f)); var seed = 11
        for (x in a0..a1) {
            val y0 = tl[x] - ry; val span = maxOf(close[x] - y0, 1f)
            for (y in 0 until h) {
                val i = y * w + x; val e = ((y + 0.5f - y0) / fe).coerceIn(0f, 1f); val old = if (y + 0.5f < y0 + fe && !(tone != null && TIPS_TO_SKIN)) near[i] else 0f
                // (arriba de tu línea solo se tapa la punta de una pestaña que se haya salido)
                val cov = if (y + 0.5f < y0) old else maxOf(e * e * (3 - 2 * e), old) * (close[x] + 1f - y).coerceIn(0f, 1f)
                if (cov <= 0f) { skin[i] = 0; continue }
                val z = ((y - y0) / span).coerceIn(0f, 1f); val m = z * z * (3 - 2 * z) * 0.75f * ((minOf(x - a0, a1 - x)) / (ew * 0.2f)).coerceIn(0f, 1f)
                val fx = x * (gw - 1f) / w; val fy = y * (gh - 1f) / h
                val ix = fx.toInt().coerceIn(0, gw - 2); val iy = fy.toInt().coerceIn(0, gh - 2); val tx = fx - ix; val ty = fy - iy
                seed = seed * 1103515245 + 12345; val grain = (((seed ushr 16) and 7) - 3.5f) * 0.6f
                fun ch(q: Int): Float { val g = (grid[iy * gw + ix][q] * (1 - tx) + grid[iy * gw + ix + 1][q] * tx) * (1 - ty) +
                    (grid[(iy + 1) * gw + ix][q] * (1 - tx) + grid[(iy + 1) * gw + ix + 1][q] * tx) * ty
                    if (tone != null) {
                        // 🎨 (entrega 816) el color de la CARA; en las puntas se va al de la piel pegada a tu línea, y junto a la pestaña una sombra suave
                        val s = (minOf(x - a0, a1 - x) / (ew * 0.22f)).coerceIn(0f, 1f)
                        val v0 = ((y - y0) / (ew * 0.15f)).coerceIn(0f, 1f); val c = s * s * (3 - 2 * s) * v0 * v0 * (3 - 2 * v0) * 0.85f
                        return (tops[x][q] * (1 - c) + tone[x][q] * c) * (1f - 0.06f * z * z) + grain
                    }
                    return tops[x][q] * (1 - m) + g * m + grain }
                val r = ch(0); val g = ch(1); val b = ch(2)
                plain[i] = argb(1f, r, g, b); skin[i] = argb(cov, r, g, b)
            }
        }
        // la pestaña: baja solo lo OSCURO. Lo que era piel o sombra suave se va aclarando, para que no se vea un corte en las puntas
        val body = blur(FloatArray(w * h) { if ((lash[it] ushr 24) > 100) 1f else 0f }, w, h, maxOf(2, (ew * 0.035f).toInt()))
        for (x in a0..a1) for (y in 0 until h) {
            val i = y * w + x; val a = lash[i] ushr 24; if (a == 0) continue
            val p = plain[i]; val c = ink[i]; val sl = maxOf(rr(p) * 0.3f + gg(p) * 0.59f + bb(p) * 0.11f, 1f)
            val k = 1f - (rr(c) * 0.3f + gg(c) * 0.59f + bb(c) * 0.11f) / sl
            val strong = ((k - 0.45f) / 0.25f).coerceIn(0f, 1f); val inside = ((body[i] - 0.5f) * 2f).coerceIn(0f, 1f)
            val dark = ((k - 0.2f) / 0.35f).coerceIn(0f, 1f) * (strong + (1 - strong) * inside)
            val end = (minOf(x - a0, a1 - x) / (ew * 0.08f)).coerceIn(0f, 1f)
            lash[i] = ((a * dark * end).toInt() shl 24) or (lash[i] and 0xFFFFFF)
        }
    }

    /** Arma el [Fold]: la piel real del párpado (sin los pelitos de la pestaña) y la de abajo del ojo, planchadas. */
    private fun foldOf(w: Int, h: Int, ry: Int, px: IntArray, lum: FloatArray, tl: FloatArray, bl: FloatArray, open: FloatArray, close: FloatArray, u: Float, ew: Float,
                       a0: Int, a1: Int, skin: IntArray, plain: IntArray, lash: IntArray): Fold {
        val n = FOLD_N; fun at(v: FloatArray, i: Int): Float = v[(w * i / n).coerceIn(0, w - 1)]
        val mar = 5 * u                                    // (un poquito por encima de tu línea, por si se salió una punta de pestaña)
        val top = FloatArray(n + 1) { maxOf(at(tl, it) - ry - mar, 0f) }; val op = FloatArray(n + 1) { maxOf(at(open, it), top[it] + 1f) }
        val cl = FloatArray(n + 1) { maxOf(at(close, it), op[it]) }; val bo = FloatArray(n + 1) { maxOf(minOf(at(bl, it) - ry, h - 1f), cl[it] + 0.5f) }
        // 1) la piel del párpado SIN pestaña: lo que tapaban los pelitos se rellena con la piel de al lado
        val hairy = maxAround(FloatArray(w * h) { ((lash[it] ushr 24) / 90f).coerceAtMost(1f) }, w, h, maxOf(2, (3.2f * u).toInt()))
        val ok = FloatArray(w * h) { val c = px[it]; val y = it / w; val x = it % w; val p = plain[it]
            val l = rr(c) * 0.3f + gg(c) * 0.59f + bb(c) * 0.11f; val q = maxOf(rr(p) * 0.3f + gg(p) * 0.59f + bb(p) * 0.11f, 1f)
            if (y > open[x] + 1f) 0f else (1f - hairy[it]) * ((l / q - 0.78f) / 0.14f).coerceIn(0f, 1f) }
        val rad = maxOf(2, (ew * 0.03f).toInt()); val wt = blur(blur(ok, w, h, rad), w, h, rad)
        val sum = Array(3) { q -> blur(blur(FloatArray(w * h) { val c = px[it]; ok[it] * (if (q == 0) rr(c) else if (q == 1) gg(c) else bb(c)) }, w, h, rad), w, h, rad) }
        val clean = IntArray(w * h) { val c = px[it]; val p = plain[it]; val k = if (LID_CLEAN) 0f else ok[it]; val t = (wt[it] / 0.12f).coerceIn(0f, 1f); val d = maxOf(wt[it], 0.001f)
            fun ch(q: Int, a: Int, b: Int): Float = a * k + (1 - k) * (sum[q][it] / d * t + b * (1 - t))
            argb((skin[it] ushr 24) / 255f, ch(0, rr(c), rr(p)), ch(1, gg(c), gg(p)), ch(2, bb(c), bb(p))) }
        // 2) la piel de abajo del ojo, tal cual, con los bordes esfumados
        val under = IntArray(w * h) { val c = px[it]; val x = it % w; val y = it / w; val b = bl[x] - ry
            val a = ((b - y) / maxOf((b - close[x]) * 0.35f, 1f)).coerceIn(0f, 1f) * ((minOf(x, w - 1 - x) - 3f) / (ew * 0.1f)).coerceIn(0f, 1f)
            argb(a, rr(c).toFloat(), gg(c).toFloat(), bb(c).toFloat()) }
        fun flat(src: IntArray, a: FloatArray, b: FloatArray, off: Float, soft: Int = 0): Pair<IntArray, Int> {   // (soft: 1 = final suave, -1 = comienzo suave)
            var hh = 2; for (i in 0..n) hh = maxOf(hh, (b[i] - a[i] + 1.5f).toInt())
            val o = IntArray(w * hh)
            for (x in 0 until w) { val f = (x + 0.5f) * n / w; val i = f.toInt().coerceIn(0, n - 1); val t = f - i
                val y0 = a[i] * (1 - t) + a[i + 1] * t + off; val y1 = b[i] * (1 - t) + b[i + 1] * t
                for (j in 0 until hh) { val y = (y0 + (maxOf(y1, y0) - y0) * (j + 0.5f) / hh - 0.5f).coerceIn(0f, h - 1f); val q = y.toInt().coerceAtMost(h - 2); val v = y - q
                    val c = src[q * w + x]; val d = src[(q + 1) * w + x]; val ac = (c ushr 24) * (1 - v); val ad = (d ushr 24) * v; val m = ac + ad
                    val sf = if (!LID_CLEAN || soft == 0) 1f else (((if (soft > 0) hh - j else j + 1) - 0.3f) / 2.4f).coerceIn(0f, 1f)
                    if (m > 0.5f) o[j * w + x] = argb(m / 255f * sf, (rr(c) * ac + rr(d) * ad) / m, (gg(c) * ac + gg(d) * ad) / m, (bb(c) * ac + bb(d) * ad) / m) } }
            return o to hh
        }
        // (para que el borde no traiga nada del ojo: la piel pareja se saca un pelo más arriba del final)
        val solid = IntArray(w * h) { val x = it % w; val y = it / w; val c = plain[it]
            argb(if (y < close[x] - 1f) (skin[it] ushr 24) / 255f else 1f, rr(c).toFloat(), gg(c).toFloat(), bb(c).toFloat()) }
        val cl1 = FloatArray(n + 1) { maxOf(cl[it] - 1.5f, op[it]) }
        val (o1, h1) = flat(clean, top, FloatArray(n + 1) { maxOf(op[it] - (if (LID_CLEAN) 0f else 1f), top[it]) }, 0f, 1); val (o2, h2) = flat(solid, top, cl1, 0f, 1)
        var room = 0f; for (i in 0..n) room = maxOf(room, bo[i] - cl[i])
        val lo = if (room > 4 * u) flat(under, cl, bo, maxOf(1f, 1.2f * u), -1) else null
        val band = FloatArray(w); val hair = if (LID_CLEAN) splitLash(w, h, a0, a1, open, ew, plain, lash, band, lum, FloatArray(w) { if (TIPS_TO_SKIN) tl[it] - ry else -1f }) else null
        val capH = (0 until w).maxOf { tl[it] - ry }.toInt().coerceIn(2, h)
        val cap = if (LID_CLEAN && !TIPS_TO_SKIN) looseTips(w, capH, a0, a1, ry, px, lum, tl, u, ew) else null
        return Fold(o1, h1, o2, h2, lo?.first, lo?.second ?: 0, top, op, cl, bo, hair, cap, capH, FloatArray(n + 1) { at(band, it) })
    }

    /** Lee la imagen achicada [k] veces (promediando). */
    private fun small(pw: Int, ph: Int, k: Float, get: (Int, Int, Int, Int) -> IntArray): (Int, Int, Int, Int) -> IntArray = { x, y, w, h ->
        val xa = IntArray(w + 1) { ((x + it) * k).toInt().coerceIn(0, pw) }; val ya = IntArray(h + 1) { ((y + it) * k).toInt().coerceIn(0, ph) }
        val ww = maxOf(xa[w] - xa[0], 1); val x00 = minOf(xa[0], pw - ww); val out = IntArray(w * h)
        for (j in 0 until h) {
            val y0 = minOf(ya[j], ph - 1); val hh = maxOf(ya[j + 1] - y0, 1); val p = get(x00, y0, ww, hh)
            for (i in 0 until w) { val i0 = minOf(xa[i] - x00, ww - 1); val i1 = maxOf(xa[i + 1] - x00, i0 + 1); var a = 0; var r = 0; var g = 0; var b = 0; var n = 0
                for (yy in 0 until hh) for (xx in i0 until i1) { val c = p[yy * ww + xx]; a += c ushr 24; r += rr(c); g += gg(c); b += bb(c); n++ }
                out[j * w + i] = ((a / n) shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n) }
        }
        out
    }

    /** ✋ (25-dic-2026, entrega 812) ¿Este ojo se marcó por DENTRO? true = hay un iris con su blanco (ojo real o anime) y la línea va
     *  pegada al ojo o a la pestaña, sin tomar las líneas de expresión. Los ojos sin iris redondo (líneas rectas) dan false. */
    fun markedInside(pw: Int, ph: Int, xs: FloatArray, top: FloatArray, bot: FloatArray, skin: Int, get: (Int, Int, Int, Int) -> IntArray): Boolean {
        val k = maxOf((xs[xs.size - 1] - xs[0]) * xs.size / (xs.size - 1) / OUTER_SEARCH, 1f)
        val w = if (k == 1f) pw else (pw / k).toInt(); val h = if (k == 1f) ph else (ph / k).toInt(); val g = if (k == 1f) get else small(pw, ph, k, get)
        val x = FloatArray(xs.size) { xs[it] / k }; val t = FloatArray(xs.size) { top[it] / k }; val b = FloatArray(xs.size) { bot[it] / k }
        if (outerFind(w, h, x, t, b, skin, g) != null) return false
        val o = build(w, h, x, t, b, skin, null, false, false, g) ?: return false
        val i = x.indices.minByOrNull { kotlin.math.abs(x[it] - o.cx) } ?: return false
        if (b[i] - t[i] >= o.r * 2.35f) return false
        return skinUnder(w, h, x, t, b, o.r, g) < 0.4f
    }

    /** Qué parte (0 a 1) de la línea de arriba tiene PIEL justo debajo. [r] = radio del iris. */
    private fun skinUnder(w: Int, h: Int, x: FloatArray, t: FloatArray, b: FloatArray, r: Float, g: (Int, Int, Int, Int) -> IntArray): Float {
        // (ojo entrecerrado o iris grande: se mira la línea de arriba. Por FUERA, justo debajo de la línea hay PIEL y después viene
        //  la pestaña; por DENTRO, debajo de la línea ya está la pestaña, el blanco o el iris)
        val bx = minOf(maxOf((x[0] - 3).toInt(), 0), w - 2); val by = (t.minOrNull()!! - r).toInt().coerceIn(0, h - 2)
        val bw = (x[x.size - 1] + 3).toInt().coerceIn(bx + 1, w - 1) - bx + 1; val bh = (b.maxOrNull()!! + r).toInt().coerceIn(by + 1, h - 1) - by + 1
        val px = g(bx, by, bw, bh); fun at(xx: Float, yy: Float): Int = px[(yy.toInt() - by).coerceIn(0, bh - 1) * bw + (xx.toInt() - bx).coerceIn(0, bw - 1)]
        fun lm(c: Int): Float = maxOf(rr(c) * 0.3f + gg(c) * 0.59f + bb(c) * 0.11f, 1f)
        fun mid(v: List<Int>): Int = argb(1f, median(v.map { rr(it).toFloat() }), median(v.map { gg(it).toFloat() }), median(v.map { bb(it).toFloat() }))
        val mids = x.indices.filter { it >= x.size * 0.22f && it <= x.size * 0.78f }
        val under = mid(mids.flatMap { q -> listOf(0.25f, 0.4f, 0.55f).map { at(x[q], b[q] + it * r) } })
        fun skinLike(c: Int): Boolean { val l = lm(c); val m = lm(under)
            return l > m * 0.5f && l < m * 1.3f && kotlin.math.hypot(rr(c) / l - rr(under) / m, bb(c) / l - bb(under) / m) < 0.3f && l > 16f }
        var good = 0
        for (q in mids) { var n = 0; for (z in 1..5) if (skinLike(at(x[q], t[q] + z * 0.03f * r + 1f))) n++; if (n >= 4) good++ }
        return good / maxOf(mids.size, 1).toFloat()
    }

    /** 👁️ (25-dic-2026, entrega 816) LID_CLEAN: párpado limpio y del color de la CARA: sin rayitas de la pestaña, sin puntas encima (la
     *  pestaña baja como una franja pareja de punta a punta del ojo) y con los bordes suaves. false: como en la entrega 811. */
    private const val LID_CLEAN = true

    /** El color de la cara alrededor del ojo, por columnas: la piel iluminada entre la ceja y tu línea, y la de la mejilla bajo el ojo. */
    private fun faceTone(pw: Int, ph: Int, rx: Int, ry: Int, w: Int, a0: Int, a1: Int, tl: FloatArray, bl: FloatArray, ew: Float,
                         get: (Int, Int, Int, Int) -> IntArray): Array<FloatArray>? {
        val y0 = ((a0..a1).minOf { tl[it] } - ew * 0.32f).toInt().coerceIn(0, ph - 1); val y1 = ((a0..a1).maxOf { bl[it] } + ew * 0.42f).toInt().coerceIn(y0, ph - 1)
        val p = get(rx, y0, w, y1 - y0 + 1); val st = maxOf(1, (ew / 160f).toInt()); val nb = 24
        fun lm(c: Int) = maxOf(rr(c) * 0.3f + gg(c) * 0.59f + bb(c) * 0.11f, 1f)
        val up = Array(nb) { ArrayList<Int>() }; val dn = Array(nb) { ArrayList<Int>() }
        for (x in a0..a1 step st) { val b = ((x - a0) * nb / (a1 - a0 + 1)).coerceIn(0, nb - 1)
            for (y in y0..y1 step st) { val c = p[(y - y0) * w + x]; if ((c ushr 24) < 200) continue
                if (y > tl[x] - ew * 0.30f && y < tl[x] - ew * 0.05f) up[b] += c else if (y > bl[x] + ew * 0.06f && y < bl[x] + ew * 0.40f) dn[b] += c } }
        fun mid(v: List<Int>): FloatArray = floatArrayOf(median(v.map { rr(it).toFloat() }), median(v.map { gg(it).toFloat() }), median(v.map { bb(it).toFloat() }))
        fun lit(v: List<Int>, from: Double, to: Double): FloatArray { val o = v.sortedBy { lm(it) }; return mid(o.subList((o.size * from).toInt(), maxOf((o.size * to).toInt(), (o.size * from).toInt() + 1))) }
        val all = (nb / 6 until nb - nb / 6).flatMap { up[it] + dn[it] }; if (all.size < 60) return null
        val g = lit(all, 0.45, 0.8); val gl = maxOf(g[0] * 0.3f + g[1] * 0.59f + g[2] * 0.11f, 1f)
        fun skinOnly(v: List<Int>) = v.filter { val l = lm(it); l > gl * 0.42f && kotlin.math.hypot(rr(it) / l - g[0] / gl, bb(it) / l - g[2] / gl) < 0.32f }
        var loc = Array(nb) { b -> val a = skinOnly(up[b]).takeIf { it.size >= 8 }?.let { lit(it, 0.62, 0.98) }; val d = skinOnly(dn[b]).takeIf { it.size >= 8 }?.let { lit(it, 0.4, 0.9) }
            // (manda la piel de encima del ojo: la mejilla puede tener rubor)
            FloatArray(3) { q -> if (a != null && d != null) a[q] * 0.7f + d[q] * 0.3f else a?.get(q) ?: d?.get(q) ?: g[q] } }
        repeat(4) { val o = loc; loc = Array(nb) { b -> FloatArray(3) { q -> (o[maxOf(b - 1, 0)][q] + 2 * o[b][q] + o[minOf(b + 1, nb - 1)][q]) / 4f } } }
        return Array(w) { x -> val f = ((x - a0 + 0.5f) * nb / (a1 - a0 + 1) - 0.5f).coerceIn(0f, nb - 1.001f); val i = f.toInt(); val t = f - i
            FloatArray(3) { q -> (loc[i][q] * (1 - t) + loc[i + 1][q] * t) * 0.8f + g[q] * 0.2f } }
    }

    /** Deja en [lash] una franja pareja (la pestaña que baja con el párpado) y devuelve aparte las puntas que sobresalían. */
    private fun splitLash(w: Int, h: Int, a0: Int, a1: Int, open: FloatArray, ew: Float, plain: IntArray, lash: IntArray, band: FloatArray, lum: FloatArray, topLine: FloatArray): IntArray {
        val full = lash.copyOf(); val th = FloatArray(w); val dk = ArrayList<Int>()
        for (x in a0..a1) for (y in maxOf((open[x] - ew * 0.16f).toInt(), 0)..minOf(open[x].toInt() + 1, h - 1)) {
            val c = full[y * w + x]; val a = c ushr 24; th[x] += a / 255f; if (a > 225 && (x + y) % 5 == 0) dk += c }
        val m = maxOf(2, (ew * 0.045f).toInt()); fun at(v: FloatArray, x: Int) = v[x.coerceIn(a0, a1)]
        val md = FloatArray(w); for (x in a0..a1) md[x] = median((-m..m).map { at(th, x + it) })
        val cap = median((a0..a1).map { md[it] }.filter { it > ew * 0.012f }) * 1.3f
        val sm = FloatArray(w)
        for (x in a0..a1) { val e = ((minOf(x - a0, a1 - x) / ew - 0.09f) / 0.16f).coerceIn(0f, 1f)
            sm[x] = maxOf(if (cap > 0f) minOf(md[x], cap) else md[x], ew * 0.026f * e * (2 - e)) }
        var cur = sm
        repeat(3) { val o = FloatArray(w); for (x in a0..a1) { var t = 0f; for (d in -m..m) t += at(cur, x + d); o[x] = t / (2 * m + 1) }; cur = o }
        for (x in a0..a1) band[x] = cur[x] * ((minOf(x - a0, a1 - x) / ew - 0.03f) / 0.10f).coerceIn(0f, 1f)
        val ink = if (dk.size < 10) plain[(open[(a0 + a1) / 2].toInt() - 1).coerceIn(0, h - 1) * w + (a0 + a1) / 2].let { argb(1f, rr(it) * 0.36f, gg(it) * 0.30f, bb(it) * 0.28f) } else argb(1f, median(dk.map { rr(it).toFloat() }), median(dk.map { gg(it).toFloat() }), median(dk.map { bb(it).toFloat() }))
        val il = rr(ink) * 0.3f + gg(ink) * 0.59f + bb(ink) * 0.11f
        for (x in 0 until w) for (y in 0 until h) {
            val i = y * w + x; lash[i] = 0; if (x < a0 || x > a1 || band[x] < 0.6f) continue
            val t = ((y + 0.5f - (open[x] - band[x])) / band[x]); val top = (t / 0.55f).coerceIn(0f, 1f)
            val a = top * top * (3 - 2 * top) * (open[x] + 0.6f - y).coerceIn(0f, 1f)
            if (a <= 0f) continue
            // (donde la foto ya era pestaña se deja su textura; en los brillos y huecos, su mismo color)
            val c = full[i]; val k = ((c ushr 24) / 255f) * (1f - ((rr(c) * 0.3f + gg(c) * 0.59f + bb(c) * 0.11f) - il - 14f) / 30f).coerceIn(0f, 1f)
            lash[i] = argb(a, rr(c) * k + rr(ink) * (1 - k), gg(c) * k + gg(ink) * (1 - k), bb(c) * k + bb(ink) * (1 - k))
        }
        // (la pestaña original ENTERA, raíz y pelitos, de su color más oscuro: así las puntas finas no salen del color de la piel)
        for (x in 0 until w) for (y in 0 until h) {
            val i = y * w + x; val c = full[i]; var v = (c ushr 24) / 255f; val up = open[x] - (y + 0.5f)      // (alto sobre el borde del párpado)
            // (lo que estaba relleno sobre un brillo no es un pelito · y la raíz queda llena, para que no se abra un hueco en la unión)
            if (up > band[x] * 0.8f && lum[i] > il + 62f) v *= (1f - (lum[i] - il - 62f) / 30f).coerceIn(0f, 1f)
            if (x in a0..a1 && up < band[x] * 0.75f) v = maxOf(v, (lash[i] ushr 24) / 255f, if (up > -0.6f && band[x] > 0.6f) (band[x] * 0.75f - up).coerceIn(0f, 1f) else 0f)
            v *= (y + 1 - topLine[x]).coerceIn(0f, 1f)                       // (solo la pestaña que quedó DENTRO de tu línea)
            if (v <= 0f) { full[i] = 0; continue }
            val dk1 = ((rr(c) * 0.3f + gg(c) * 0.59f + bb(c) * 0.11f - il) / 40f).coerceIn(0f, 1f) * 0.85f; val e = if ((c ushr 24) < 20) 1f else dk1
            full[i] = argb((v * 1.25f).coerceAtMost(1f), rr(c) + (rr(ink) - rr(c)) * e, gg(c) + (gg(ink) - gg(c)) * e, bb(c) + (bb(ink) - bb(c)) * e)
        }
        return full
    }

    /** Las puntas de pestaña que quedan por ENCIMA de tu línea (rayitas finas y oscuras que nacen en ella): un parche con la piel de los lados. */
    private fun looseTips(w: Int, hh: Int, a0: Int, a1: Int, ry: Int, px: IntArray, lum: FloatArray, tl: FloatArray, u: Float, ew: Float): IntArray? {
        val mask = FloatArray(w * hh); val n0 = maxOf(2, (2.5f * u).toInt()); val n1 = n0 + maxOf(2, (3 * u).toInt()); var any = false
        for (x in a0 + n1..a1 - n1) {
            var y = (tl[x] - ry).toInt().coerceAtMost(hh - 1); val end = maxOf((tl[x] - ry - ew * 0.16f).toInt(), 0); var miss = 0; val run = ArrayList<Int>()
            while (y >= end && miss <= maxOf(2, (2 * u).toInt())) {
                var l = 0f; var r = 0f; for (d in n0..n1) { l += lum[y * w + x - d]; r += lum[y * w + x + d] }
                if (lum[y * w + x] < minOf(l, r) / (n1 - n0 + 1) * 0.92f) { run += y; miss = 0 } else miss++
                y--
            }
            if (run.size >= ew * 0.018f) { any = true; for (q in run) mask[q * w + x] = 1f }
        }
        if (!any) return null
        val g = maxAround(mask, w, hh, maxOf(1, (1.4f * u).toInt())); val a = blur(g, w, hh, maxOf(1, (0.8f * u).toInt())); val o = IntArray(w * hh)
        for (y in 0 until hh) { var x = 0
            while (x < w) { if (a[y * w + x] <= 0.01f) { x++; continue }
                val s = x; while (x < w && a[y * w + x] > 0.01f) x++
                val c0 = px[y * w + maxOf(s - 1, 0)]; val c1 = px[y * w + minOf(x, w - 1)]
                for (q in s until x) { val t = (q - s + 1f) / (x - s + 1f)
                    o[y * w + q] = argb((a[y * w + q] * 1.6f).coerceAtMost(1f), rr(c0) * (1 - t) + rr(c1) * t, gg(c0) * (1 - t) + gg(c1) * t, bb(c0) * (1 - t) + bb(c1) * t) } } }
        return o
    }

    /** ✂️ (25-dic-2026, entrega 819) TIPS_TO_SKIN: tu línea manda. La pestaña de adentro baja con el párpado; los pedazos que quedaron afuera
     *  (pestañas largas o postizas, arriba, abajo o a los lados) se pintan del color de la piel, también con el ojo abierto. false: como en la 818. */
    private const val TIPS_TO_SKIN = true

    private fun outerTips(pw: Int, ph: Int, rx: Int, ry: Int, w0: Int, a0: Int, a1: Int, tl: FloatArray, bl: FloatArray, ew: Float, u: Float,
                          get: (Int, Int, Int, Int) -> IntArray): Tips? {
        val far = ew * 0.42f; val pad = far.toInt() + 4
        val x0 = maxOf(rx + a0 - pad, 0); val y0 = maxOf(((a0..a1).minOf { tl[it] } - pad).toInt(), 0)
        val w = minOf(rx + a1 + pad, pw - 1) - x0 + 1; val h = minOf(((a0..a1).maxOf { bl[it] } + pad).toInt(), ph - 1) - y0 + 1
        if (w < 20 || h < 20) return null
        val p = get(x0, y0, w, h); val lum = FloatArray(w * h) { rr(p[it]) * 0.3f + gg(p[it]) * 0.59f + bb(p[it]) * 0.11f }
        // distancia a tu línea (0 adentro): por columnas y por filas alcanza
        val top = FloatArray(w) { val i = (it + x0 - rx).coerceIn(a0, a1); tl[i] - y0 }; val bot = FloatArray(w) { val i = (it + x0 - rx).coerceIn(a0, a1); bl[i] - y0 }
        val xa = (rx + a0 - x0).toFloat(); val xb = (rx + a1 - x0).toFloat()
        fun inside(x: Int, y: Int): Boolean = x >= xa && x <= xb && y + 0.5f > top[x] && y + 0.5f < bot[x]
        // 1) lo fino y oscuro (pelitos): lo que desaparece al «cerrar» la imagen con un cuadrado un poco más ancho que un pelo grueso
        val r = maxOf(3, (ew * 0.028f).toInt()); val mx = maxAround(lum, w, h, r); val cl = maxAround(FloatArray(w * h) { 255f - mx[it] }, w, h, r)
        val dk = FloatArray(w * h) { val c = 255f - cl[it]; ((c - lum[it]) / maxOf(c, 1f) - 0.07f) / 0.12f }
        // 2) la rayita del párpado (la línea de expresión) corre a lo LARGO de tu línea: esa se queda
        val long = maxOf(4f, ew * 0.055f); val dq = maxOf(3, (ew * 0.04f).toInt())
        fun tangent(x: Int, up: Boolean): Float { val v = if (up) top else bot; val l = (x - dq).coerceIn(xa.toInt(), xb.toInt()); val q = (x + dq).coerceIn(xa.toInt(), xb.toInt()); return if (q > l) (v[q] - v[l]) / (q - l) else 0f }
        val hair = BooleanArray(w * h)
        fun run(x: Int, y: Int, ang: Float, cap: Int = (ew * 0.09f).toInt().coerceAtLeast(6)): Int { val cx = kotlin.math.cos(ang); val cy = kotlin.math.sin(ang); val lim = maxOf(0.2f, dk[y * w + x] * 0.4f); var n = 1
            for (sg in intArrayOf(-1, 1)) { var k = 1; while (k <= cap) { val xx = (x + sg * k * cx + 0.5f).toInt(); val yy = (y + sg * k * cy + 0.5f).toInt()
                if (xx !in 0 until w || yy !in 0 until h || dk[yy * w + xx] < lim) break; n++; k++ } }
            return n }
        val tu = FloatArray(w) { kotlin.math.atan(tangent(it, true)) }; val td = FloatArray(w) { kotlin.math.atan(tangent(it, false)) }
        for (y in 0 until h) for (x in 0 until w) { val i = y * w + x; if (dk[i] < 0.35f || inside(x, y)) continue
            val a = if (y < (top[x] + bot[x]) / 2) tu[x] else td[x]
            // (a lo largo de tu línea va el pliegue del párpado; un pelito va más bien hacia afuera)
            var along = 0; for (q in -1..1) along = maxOf(along, run(x, y, a + q * 0.2f)); if (along > long) continue
            // (al lado del ojo, un pelo largo que cae derecho es cabello)
            if ((x < xa + ew * 0.04f || x > xb - ew * 0.04f)) { val cv = (ew * 0.10f).toInt(); var vert = 0; for (q in -2..2) vert = maxOf(vert, run(x, y, 1.5708f + q * 0.13f, cv)); if (vert > ew * 0.13f) continue }
            var out = 0; for (q in -3..3) out = maxOf(out, run(x, y, a + 1.5708f + q * 0.33f))
            if (out > along * 1.2f) hair[i] = true }
        // 3) solo lo que NACE en tu línea (la ceja y el cabello no). Si sigue de largo muy lejos, se toma solo lo de cerca
        val dist = FloatArray(w * h) { val x = it % w; val y = it / w; val ox = maxOf(xa - x, x - xb, 0f); val oy = maxOf(top[x] - y, y - bot[x], 0f); if (ox > 0f && oy > 0f) kotlin.math.hypot(ox, oy) else maxOf(ox, oy) }
        val seen = IntArray(w * h); val st = IntArray(w * h); val gap = maxOf(1, (1.3f * u).toInt()); var id = 0; val mask = FloatArray(w * h); var any = false
        for (i0 in 0 until w * h) {
            if (!hair[i0] || seen[i0] != 0) continue
            id++; var sp = 0; st[sp++] = i0; seen[i0] = id; val all = ArrayList<Int>(); var near = 9e9f; var reach = 0f
            while (sp > 0) { val i = st[--sp]; val x = i % w; val y = i / w; all += i; near = minOf(near, dist[i]); reach = maxOf(reach, dist[i])
                for (dy in -gap..gap) for (dx in -gap..gap) { val xx = x + dx; val yy = y + dy; if (xx !in 0 until w || yy !in 0 until h) continue
                    val j = yy * w + xx; if (hair[j] && seen[j] == 0) { seen[j] = id; st[sp++] = j } } }
            if (near > ew * 0.035f || all.size < 3 * u) continue
            // (una sombra suave o una arruguita no es pestaña: tiene que tener una parte de verdad oscura)
            val low = all.count { it / w > bot[it % w] } > all.size / 2   // (las de abajo son más claritas)
            val deep = all.count { dk[it] > (if (low) 0.85f else 1.55f) }; if (deep < maxOf(3f, all.size * 0.22f)) continue
            val lim = if (reach < far * 0.93f) 9e9f else ew * 0.20f
            any = true; for (i in all) if (dist[i] <= lim || i % w < xa || i % w > xb) mask[i] = 1f
        }
        // (el borde de adentro: al cerrar, el párpado se esfuma ahí y no puede asomar la pestaña original)
        val rimW = ew * 0.05f; val rimM = FloatArray(w * h) { val x = it % w; val y = it / w; if (inside(x, y) && y + 0.5f - top[x] < rimW && dk[it] > 0.12f) 1f else 0f }
        val rg = blur(maxAround(rimM, w, h, maxOf(1, (1.6f * u).toInt())), w, h, maxOf(1, (0.8f * u).toInt()))
        val g = blur(maxAround(mask, w, h, maxOf(1, (1.8f * u).toInt())), w, h, maxOf(1, (0.8f * u).toInt()))
        // 4) la piel de al lado: promedio de lo que no es pelito, por fuera de tu línea
        val ok = FloatArray(w * h) { val x = it % w; val y = it / w; if (g[it] > 0.02f || inside(x, y) || (p[it] ushr 24) < 200) 0f else (1f - dk[it] * 1.5f).coerceIn(0f, 1f) }
        val rad = maxOf(2, (ew * 0.016f).toInt()); val lv = intArrayOf(rad, rad * 3, rad * 9)
        fun soft(v: FloatArray, q: Int) = blur(blur(v, w, h, q), w, h, q)
        val nn = lv.map { soft(ok, it) }
        val cc = lv.map { r1 -> Array(3) { q -> soft(FloatArray(w * h) { val c = p[it]; ok[it] * (if (q == 0) rr(c) else if (q == 1) gg(c) else bb(c)) }, r1) } }
        val sum = ok.sum(); if (sum < 30f) return null
        val avg = FloatArray(3) { q -> var t = 0f; for (i in ok.indices) { val c = p[i]; t += ok[i] / sum * (if (q == 0) rr(c) else if (q == 1) gg(c) else bb(c)) }; t }
        var seed = 5; val rim = IntArray(w * h); val o = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) { val i = y * w + x; val out = !inside(x, y); if (out && g[i] <= 0.01f) continue; if (!out && (rg[i] <= 0.01f || y + 0.5f - top[x] > rimW * 1.3f)) continue
            seed = seed * 1103515245 + 12345; val gr = (((seed ushr 16) and 7) - 3.5f) * 0.5f
            // (de lo más lejano a lo más cercano: manda la piel de más cerca, si hay suficiente)
            fun ch(q: Int): Float { var v = avg[q]; for (z in 2 downTo 0) { val n = nn[z][i]; if (n > 0.02f) { val t = ((n - 0.02f) / 0.13f).coerceIn(0f, 1f); v = v * (1 - t) + cc[z][q][i] / n * t } }; return v + gr }
            if (out) o[i] = argb((g[i] * 1.5f).coerceAtMost(1f), ch(0), ch(1), ch(2)) else rim[i] = argb((rg[i] * 1.5f).coerceAtMost(1f), ch(0), ch(1), ch(2)) }
        return Tips(o, x0, y0, w, h, rim)
    }
}

/**
 * 🪮 (1-ene-2027, entrega 948) LOS PELITOS DE LA PESTAÑA, como los dibujó Paul: al bajar el párpado salen de la línea de la pestaña hacia
 * abajo, en abanico. Los del lado de la nariz son cortos y van un poco hacia ella, los del medio caen derechos, y los de afuera son largos y
 * se van hacia el costado. Cada pelito es curvo, más grueso donde nace y fino en la punta. Los usan los tres avatares. Sin clases de Android.
 */
internal object LashHairs {
    /** false: la pestaña cerrada queda como en la entrega 947 (sin pelitos). */
    const val ON = true
    /** [at] = dónde nace (0 = esquina de la nariz, 1 = la de afuera) · [len] = su largo (1 = el normal) · [dir] = hacia dónde va, en radianes
     *  (0 = derecho hacia abajo, + = hacia afuera) · [wide] = su grosor (1 = el normal). */
    class Hair(val at: Float, val len: Float, val dir: Float, val wide: Float)

    private const val STEPS = 6
    /** Puntos del contorno de un pelito. */
    const val PTS = (STEPS + 1) * 2
    // (de la nariz hacia afuera)
    private val LEN = floatArrayOf(0.50f, 0.62f, 0.74f, 0.84f, 0.95f, 1.10f, 1.24f, 1.22f, 0.95f)
    private val DIR = floatArrayOf(-0.42f, -0.18f, 0.05f, 0.28f, 0.50f, 0.72f, 0.92f, 1.12f, 1.30f)
    private fun mix(p: Float, v: FloatArray): Float { val f = p.coerceIn(0f, 1f) * (v.size - 1); val i = f.toInt().coerceAtMost(v.size - 2); return v[i] + (v[i + 1] - v[i]) * (f - i) }

    /** [n] pelitos repartidos a lo largo del párpado, un poco disparejos (siempre los mismos). */
    fun make(n: Int, seed: Int): Array<Hair> {
        var s = seed
        fun rnd(): Float { s = s * 1103515245 + 12345; return ((s ushr 16) and 0x7FFF) / 16383.5f - 1f }   // (de -1 a 1)
        return Array(n) { i -> val p = (i + 0.5f + rnd() * 0.30f) / n; Hair(p, mix(p, LEN) * (1f + rnd() * 0.13f), mix(p, DIR) + rnd() * 0.10f, 1f + rnd() * 0.18f) }
    }

    /** Deja en [o] el contorno (x, y seguidos) de un pelito que nace en ([x], [y]) y mide [len]. ([tx], [ty]) = el borde del párpado, hacia AFUERA (de largo 1). */
    fun outline(h: Hair, x: Float, y: Float, tx: Float, ty: Float, len: Float, wide: Float, o: FloatArray) {
        var nx = -ty; var ny = tx; if (ny < 0f) { nx = -nx; ny = -ny }                                    // (hacia abajo, derecho al borde)
        fun dirX(a: Float): Float = nx * kotlin.math.cos(a) + tx * kotlin.math.sin(a)
        fun dirY(a: Float): Float = ny * kotlin.math.cos(a) + ty * kotlin.math.sin(a)
        val a0 = h.dir * 0.45f; val a1 = h.dir * 1.35f                                                    // (nace más derecho y se va curvando)
        val x1 = x + dirX(a0) * len * 0.5f; val y1 = y + dirY(a0) * len * 0.5f; val x2 = x1 + dirX(a1) * len * 0.5f; val y2 = y1 + dirY(a1) * len * 0.5f
        for (k in 0..STEPS) { val t = k / STEPS.toFloat(); val s = 1f - t
            val px = s * s * x + 2 * s * t * x1 + t * t * x2; val py = s * s * y + 2 * s * t * y1 + t * t * y2
            var gx = s * (x1 - x) + t * (x2 - x1); var gy = s * (y1 - y) + t * (y2 - y1); val g = maxOf(kotlin.math.hypot(gx, gy), 1e-4f); gx /= g; gy /= g
            val q = wide * h.wide * 0.5f * (1f - 0.86f * t * (0.35f + 0.65f * t)); val e = (PTS - 1 - k) * 2
            o[k * 2] = px - gy * q; o[k * 2 + 1] = py + gx * q; o[e] = px + gy * q; o[e + 1] = py - gx * q }
    }

    /**
     * Los pelitos de un ojo de la foto. [edge] = altura del borde del párpado en cada punto a lo ancho ([w] = ancho del recorte), [b] = ver
     * [IrisCut.Fold.brush], [k] = cuánto han salido (0 a 1). Por cada uno deja el contorno en [o] y llama a [use] con el punto donde nace.
     */
    inline fun each(set: Array<Hair>, w: Int, edge: FloatArray, b: FloatArray, innerLeft: Boolean, len: Float, wide: Float, k: Float, o: FloatArray, use: (Float, Float) -> Unit) {
        val n = edge.size - 1; val x0 = b[n + 3]; val x1 = b[n + 4]; val side = if (innerLeft) 1f else -1f
        for (h in set) {
            val x = if (innerLeft) x0 + (x1 - x0) * h.at else x1 - (x1 - x0) * h.at
            val f = (x / w * n).coerceIn(0f, n - 0.001f); val i = f.toInt(); val t = f - i; val y = edge[i] + (edge[i + 1] - edge[i]) * t; val under = b[i] + (b[i + 1] - b[i]) * t
            val p = maxOf(i - 1, 0); val q = minOf(i + 2, n); val dx = (q - p) * w / n.toFloat(); val dy = edge[q] - edge[p]; val g = kotlin.math.hypot(dx, dy)
            val yy = y + under * 0.3f * k
            outline(h, x, yy, side * dx / g, side * dy / g, (len * h.len + under * 0.7f) * k, wide, o); use(x, yy)
        }
    }

    /** Lo mismo sobre la línea de un avatar dibujado: [px] y [py] dan el punto de la línea (0 = izquierda, 1 = derecha). */
    inline fun onCurve(set: Array<Hair>, innerLeft: Boolean, len: Float, wide: Float, k: Float, o: FloatArray, px: (Float) -> Float, py: (Float) -> Float, use: (Float, Float) -> Unit) {
        val side = if (innerLeft) 1f else -1f
        for (h in set) {
            val s = (if (innerLeft) h.at else 1f - h.at).coerceIn(0f, 1f); val a = maxOf(s - 0.03f, 0f); val b = minOf(s + 0.03f, 1f)
            val x = px(s); val y = py(s); val dx = px(b) - px(a); val dy = py(b) - py(a); val g = maxOf(kotlin.math.hypot(dx, dy), 1e-4f)
            outline(h, x, y, side * dx / g, side * dy / g, len * h.len * k, wide, o); use(x, y)
        }
    }
}

/**
 * 🎨 (1-ene-2027, entrega 950) EL COLOR DEL PELO de la persona de la foto, para que la pestaña salga del mismo color: negra, castaña, rubia,
 * colorina o canosa. Se sube por la frente hasta donde termina la piel y se mira el pelo que empieza ahí (en 13 partes de la frente). Si no se
 * ve pelo (calvo, gorro, casco), no es parejo o es de un color de fantasía (azul, verde, rosado), la pestaña queda como en la foto.
 * Sin clases de Android.
 */
internal object HairTone {
    /** false: la pestaña de siempre, del color que tiene en la foto (entrega 949). */
    const val ON = true
    private fun rr(c: Int) = (c shr 16) and 255
    private fun gg(c: Int) = (c shr 8) and 255
    private fun bb(c: Int) = c and 255
    private fun lm(c: Int) = rr(c) * 0.3f + gg(c) * 0.59f + bb(c) * 0.11f
    private fun rgb(r: Float, g: Float, b: Float): Int = (255 shl 24) or (r.toInt().coerceIn(0, 255) shl 16) or (g.toInt().coerceIn(0, 255) shl 8) or b.toInt().coerceIn(0, 255)
    private fun avg(v: List<Int>): Int = rgb(v.sumOf { rr(it) } / v.size.toFloat(), v.sumOf { gg(it) } / v.size.toFloat(), v.sumOf { bb(it) } / v.size.toFloat())
    private fun mid(v: List<Int>): Int { val s = v.sortedBy { lm(it) }; return avg(s.subList(s.size * 35 / 100, maxOf(s.size * 65 / 100, s.size * 35 / 100 + 1))) }
    // (pesa más el TONO que el brillo: un pelo rubio y una piel clara se parecen en brillo)
    private fun far(a: Int, b: Int): Float { val x = 2f * ((rr(a) - gg(a)) - (rr(b) - gg(b))); val y = 2f * ((gg(a) - bb(a)) - (gg(b) - bb(b))); val z = 0.6f * (lm(a) - lm(b)); return kotlin.math.sqrt(x * x + y * y + z * z) }

    /** El color del pelo, o 0 si no se puede saber. Los ojos y la boca, en puntos de la imagen; [at] = el color de la imagen en un punto. */
    fun find(e1x: Float, e1y: Float, e2x: Float, e2y: Float, mx: Float, my: Float, at: (Float, Float) -> Int): Int {
        val cx = (e1x + e2x) / 2; val cy = (e1y + e2y) / 2; val d = kotlin.math.hypot(e2x - e1x, e2y - e1y); val l = kotlin.math.hypot(cx - mx, cy - my); if (d < 12f || l < 6f) return 0
        val ux = (cx - mx) / l; val uy = (cy - my) / l
        // ([a] = hacia el lado, [b] = hacia arriba de la cara; 1 = la distancia entre los ojos. Sirve igual con la cabeza inclinada)
        fun p(a: Float, b: Float): Int = at(cx - uy * a * d + ux * b * d, cy + ux * a * d + uy * b * d)
        fun solid(c: Int) = (c ushr 24) > 200
        val cheek = ArrayList<Int>(); for (a in floatArrayOf(-0.6f, -0.45f, 0.45f, 0.6f)) for (b in floatArrayOf(-0.35f, -0.45f, -0.55f)) p(a, b).let { if (solid(it)) cheek += it }
        for (b in floatArrayOf(-0.25f, -0.4f)) p(0f, b).let { if (solid(it)) cheek += it }; if (cheek.size < 6) return 0
        val skin = mid(cheek); val hair = ArrayList<Int>(); val start = ArrayList<Float>()
        for (q in -6..6) { val a = q * 0.1f; var ref = skin; var run = 0; var b = 0.56f; var from = -1f
            while (b < 2.7f) { val c = p(a, b); if (!solid(c)) break
                if (far(c, ref) < 40f && far(c, skin) < 80f) { run = 0; ref = rgb(rr(ref) * 0.85f + rr(c) * 0.15f, gg(ref) * 0.85f + gg(c) * 0.15f, bb(ref) * 0.85f + bb(c) * 0.15f) } else if (++run == 4) { from = b - 0.12f; break }
                b += 0.04f }
            if (from < 0f) continue
            // (un poco más adentro del pelo: pegado a la frente viene mezclado con la piel · y se para donde el pelo termina)
            start += from; var last = 0; for (k in 0..8) { val c = p(a, from + 0.14f + k * 0.045f); if (!solid(c) || (last != 0 && far(c, last) > 62f)) break; hair += c; last = c } }
        if (start.size < 5 || hair.size < 25) return 0
        val line = start.sorted()[start.size / 2]; if (line > 1.75f) return 0                        // (la piel llega hasta arriba: calvo)
        val s = hair.sortedBy { lm(it) }; val t = avg(s.subList(s.size * 45 / 100, s.size * 88 / 100))
        // (frente muy alta: ¿eso es pelo, o ya es el fondo de la foto?)
        if (line > 1.42f) for ((a, b) in listOf(-1.9f to 1.9f, 1.9f to 1.9f, 0f to 2.9f, -1.5f to 2.5f, 1.5f to 2.5f)) { val c = p(a, b); if (solid(c) && far(c, t) < 26f) return 0 }
        val lt = maxOf(lm(t), 1f); val same = hair.count { val k = maxOf(lm(it), 12f); k < 40f || kotlin.math.hypot((rr(it) - gg(it)) / k - (rr(t) - gg(t)) / lt, (gg(it) - bb(it)) / k - (gg(t) - bb(t)) / lt) < 0.24f + 0.25f * kotlin.math.hypot((rr(t) - gg(t)) / lt, (gg(t) - bb(t)) / lt) }
        if (same < hair.size * 0.55f) return 0
        val hi = maxOf(rr(t), gg(t), bb(t)); val lo = minOf(rr(t), gg(t), bb(t)); val sat = (hi - lo) / maxOf(hi, 1).toFloat()
        if (lt < 46f || sat < 0.13f) return t                                                         // (negro, o canoso)
        val hue = (if (hi == rr(t)) 60f * (gg(t) - bb(t)) / (hi - lo) else if (hi == gg(t)) 120f + 60f * (bb(t) - rr(t)) / (hi - lo) else 240f + 60f * (rr(t) - gg(t)) / (hi - lo)).let { if (it < 0f) it + 360f else it }
        if ((hue < 10f || hue > 345f) && sat > 0.75f) return 0                                         // (rojo de gorro, no de pelo)
        return if (hue < 58f || hue > 345f) t else 0
    }

    /** El color de la pestaña de alguien con el pelo de color [hair]: el mismo, un poco más oscuro y vivo para que se note sobre la piel. 0 = la de la foto. */
    fun lash(hair: Int): Int {
        if (hair == 0) return 0
        val l = lm(hair); if (l < 62f) return 0                                                // (pelo negro: la pestaña negra de la foto)
        val f = 0.88f - 0.12f * ((l - 62f) / 120f).coerceIn(0f, 1f); val k = 1.2f
        fun c(v: Int) = (l + (v - l) * k) * f
        val r = c(rr(hair)) + 3f; var g = c(gg(hair)); val b = c(bb(hair)) - 4f
        // (el rubio, sobre la piel rosada, se ve verdoso: se lleva un poco hacia el dorado)
        if (r > b + 4f) { val z = (g - b) / (r - b); if (z > 0.5f) g = b + (r - b) * (0.5f + (z - 0.5f) * 0.25f) }
        return rgb(r, g, b)
    }
}

/**
 * 🦒 (25-dic-2026, entrega 822) LOS DOS CORDONES DEL CUELLO: al girar la cabeza hacia un lado, el músculo del cuello del lado CONTRARIO
 * se marca (sale hacia afuera) y el del mismo lado se esconde, como en una persona. Se calcula una vez por avatar: para cada lado, un
 * dibujo con el relieve (luz en el lomo y sombra al costado) y otro que alisa la piel. Solo sobre la PIEL del cuello: la ropa, el pelo y
 * los collares no se tocan. Sin clases de Android.
 */
internal object NeckRelief {
    /** [x0], [y0] = dónde va en la imagen · [k] = cuántos puntos de la imagen vale cada punto del dibujo. 0 = lado izquierdo de la pantalla. */
    class Out(val x0: Float, val y0: Float, val w: Int, val h: Int, val k: Float, val rise: Array<IntArray>, val flat: Array<IntArray>)

    private fun r(c: Int) = (c shr 16) and 255
    private fun g(c: Int) = (c shr 8) and 255
    private fun b(c: Int) = c and 255
    private fun argb(a: Float, r: Float, g: Float, b: Float): Int = ((a * 255f + 0.5f).toInt().coerceIn(0, 255) shl 24) or
        ((r + 0.5f).toInt().coerceIn(0, 255) shl 16) or ((g + 0.5f).toInt().coerceIn(0, 255) shl 8) or (b + 0.5f).toInt().coerceIn(0, 255)
    private fun mid(v: List<Float>): Float { val s = v.sorted(); return if (s.isEmpty()) 0f else s[s.size / 2] }
    private fun ease(v: Float): Float { val x = v.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }
    private fun blur1(v: FloatArray, w: Int, h: Int, q: Int): FloatArray {
        val a = FloatArray(w * h); val o = FloatArray(w * h)
        for (y in 0 until h) for (x in 0 until w) { var t = 0f; for (d in -q..q) t += v[y * w + (x + d).coerceIn(0, w - 1)]; a[y * w + x] = t / (2 * q + 1) }
        for (y in 0 until h) for (x in 0 until w) { var t = 0f; for (d in -q..q) t += a[(y + d).coerceIn(0, h - 1) * w + x]; o[y * w + x] = t / (2 * q + 1) }
        return o
    }
    private fun blur(v: FloatArray, w: Int, h: Int, q: Int) = blur1(blur1(v, w, h, q), w, h, q)

    /** [d] = distancia entre los ojos, ([cx], [my]) = centro de la cara a la altura de la boca. null = no se ve cuello. */
    fun build(pw: Int, ph: Int, cx: Float, my: Float, d: Float, photo: Boolean, get: (Int, Int, Int, Int) -> IntArray): Out? {
        if (d < 12f) return null
        val k = maxOf(1f, d / 110f); val e = d / k                          // (e = distancia entre ojos en el dibujo chico)
        val x0 = (cx - 1.05f * d).coerceAtLeast(0f); val y0 = (my + 0.20f * d).coerceAtLeast(0f)
        val w = ((minOf(cx + 1.05f * d, pw.toFloat()) - x0) / k).toInt(); val h = ((minOf(my + 1.95f * d, ph.toFloat()) - y0) / k).toInt()
        if (w < e || h < e * 0.5f) return null
        // la zona del cuello, achicada
        val px = IntArray(w * h)
        for (y in 0 until h) { val a = (y0 + y * k).toInt().coerceIn(0, ph - 1); val hh = maxOf(1, minOf(k.toInt(), ph - a)); val xx = x0.toInt(); val ww = minOf(pw - xx, (w * k).toInt() + 1); val row = get(xx, a, ww, hh)
            for (x in 0 until w) { var s = 0; var t = 0; var u = 0; var o = 0; var n = 0
                for (j in 0 until hh) for (i in (x * k).toInt()..minOf((x * k + k - 1f).toInt(), ww - 1)) { val c = row[j * ww + i]; o += c ushr 24; s += r(c); t += g(c); u += b(c); n++ }
                if (n > 0) px[y * w + x] = ((o / n) shl 24) or ((s / n) shl 16) or ((t / n) shl 8) or (u / n) } }
        val ox = (cx - x0) / k; val oy = (my - y0) / k                      // (la boca, en el dibujo chico: queda arriba, afuera)
        fun lm(c: Int) = maxOf(r(c) * 0.3f + g(c) * 0.59f + b(c) * 0.11f, 1f)
        // 1) la piel del cuello: su color, al medio, bajo la pera
        val seed = ArrayList<Int>()
        for (y in 0 until h) for (x in 0 until w) { val ux = (x - ox) / e; val uy = (y - oy) / e
            if (ux > -0.22f && ux < 0.22f && uy > 0.80f && uy < 1.30f && (px[y * w + x] ushr 24) > 200) seed += px[y * w + x] }
        if (seed.size < 30) return null
        val sr = mid(seed.map { r(it) / lm(it) }); val sb = mid(seed.map { b(it) / lm(it) }); val sl = mid(seed.map { lm(it) })
        fun like(c: Int): Float { if ((c ushr 24) < 200) return 0f; val l = lm(c); val q = kotlin.math.hypot(r(c) / l - sr, b(c) / l - sb)
            return (1f - (q - 0.17f) / 0.12f).coerceIn(0f, 1f) * ((l / sl - 0.28f) / 0.15f).coerceIn(0f, 1f) * ((1.75f - l / sl) / 0.2f).coerceIn(0f, 1f) }
        // (tiene que ser piel de verdad: si al medio hay una bufanda, un cuello alto o una barba, no se dibuja nada)
        if (seed.count { like(it) > 0.6f } < seed.size * 0.7f || sr < 1.02f || sb > 1.02f) return null
        val lk = FloatArray(w * h) { like(px[it]) }; val on = BooleanArray(w * h); val st = IntArray(w * h); var sp = 0
        for (y in 0 until h) for (x in 0 until w) { val ux = (x - ox) / e; val uy = (y - oy) / e; val i = y * w + x; if (ux > -0.1f && ux < 0.1f && uy > 0.9f && uy < 1.2f && lk[i] > 0.5f) { on[i] = true; st[sp++] = i } }
        while (sp > 0) { val i = st[--sp]; val x = i % w; val y = i / w
            for (q in 0..3) { val xx = x + (if (q == 0) 1 else if (q == 1) -1 else 0); val yy = y + (if (q == 2) 1 else if (q == 3) -1 else 0)
                if (xx in 0 until w && yy in 0 until h) { val j = yy * w + xx; if (!on[j] && lk[j] > 0.45f) { on[j] = true; st[sp++] = j } } } }
        val q1 = maxOf(1, (e * 0.018f).toInt()); val soft = blur1(FloatArray(w * h) { if (on[it]) 1f else 0f }, w, h, q1)
        // (el borde se mete un poquito para adentro: nunca pinta la ropa) · y nada sobre la cara: empieza bajo la mandíbula
        val mask = FloatArray(w * h) { val x = it % w; val y = it / w; val ux = (x - ox) / e; val uy = (y - oy) / e
            val jaw = 0.58f * kotlin.math.sqrt((1f - (ux / 0.80f) * (ux / 0.80f)).coerceIn(0f, 1f))
            ((soft[it] - 0.55f) / 0.4f).coerceIn(0f, 1f) * ease((uy - jaw - 0.03f) / 0.16f) }
        // 2) la piel suavizada (sin las sombras del cordón que ya trae la foto)
        val q2 = maxOf(2, (e * 0.12f).toInt()); val wt = FloatArray(w * h) { if (on[it]) lk[it] else 0f }; val nn = blur(wt, w, h, q2)
        val sm = Array(3) { q -> val v = blur(FloatArray(w * h) { wt[it] * (if (q == 0) r(px[it]) else if (q == 1) g(px[it]) else b(px[it])) }, w, h, q2); FloatArray(w * h) { v[it] / maxOf(nn[it], 0.02f) } }
        val pow = if (photo) 1f else 0.7f
        val rise = Array(2) { IntArray(w * h) }; val flat = Array(2) { IntArray(w * h) }
        for (s in 0..1) { val sg = if (s == 0) -1f else 1f
            // de detrás de la mandíbula (bajo la oreja) al centro de la clavícula, con una curva suave
            val ax = 0.60f; val ay = 0.30f; val bx = 0.10f; val by = 1.62f
            for (y in 0 until h) for (x in 0 until w) { val i = y * w + x; val m = mask[i]; if (m <= 0.01f) continue
                val ux = (x - ox) / e * sg; val uy = (y - oy) / e; val t = ((uy - ay) / (by - ay)); if (t < 0f || t > 1.05f) continue
                val lineX = ax + (bx - ax) * t + 0.045f * kotlin.math.sin(t.coerceIn(0f, 1f) * 3.1416f)
                val dist = (ux - lineX) * 0.935f                            // (+ hacia afuera, − hacia la garganta)
                val wd = 0.112f - 0.046f * t.coerceIn(0f, 1f); val z = dist / wd
                val along = ease((t - 0.10f) / 0.42f) * (1f - ease((t - 0.80f) / 0.22f)); if (along <= 0f) continue
                val top = kotlin.math.exp(-z * z * 0.9f); val inn = kotlin.math.exp(-(z + 1.75f) * (z + 1.75f) * (if (z < -1.75f) 0.45f else 0.9f)); val out = kotlin.math.exp(-(z - 1.8f) * (z - 1.8f) * 0.9f)
                val lr = sm[0][i]; val lg = sm[1][i]; val lb = sm[2][i]
                // luz en el lomo del cordón, sombra en el hueco de la garganta y una más suave por fuera
                val hi = 0.50f * top; val lo = 0.52f * inn + 0.18f * out; val a = (hi + lo).coerceAtMost(0.75f); if (a > 0.004f) {
                    val f = hi / (hi + lo); fun mix(v: Float, white: Float, dark: Float) = (v + minOf((white - v) * 0.34f, v * 0.30f)) * f + v * dark * (1 - f)
                    rise[s][i] = argb(a * m * along * pow, mix(lr, 255f, 0.64f), mix(lg, 234f, 0.53f), mix(lb, 214f, 0.48f)) }
                flat[s][i] = argb(0.92f * m * ease((t - 0.12f) / 0.25f) * (1f - ease((t - 0.82f) / 0.2f)) * kotlin.math.exp(-(z + 0.5f) * (z + 0.5f) * (z + 0.5f) * (z + 0.5f) * 0.012f), lr, lg, lb) }
        }
        return Out(x0, y0, w, h, k, rise, flat)
    }

    // ------------------------------------------------------------------------------------------------------------------
    // 🖌️ (25-dic-2026, entrega 823) DIBUJOS (anime, cómic): aquí las sombras son planas y de borde limpio.
    //    · Si el cuello ya trae los músculos dibujados (Vegeta…): las MISMAS líneas y sombras del lado contrario se engruesan, y las del
    //      mismo lado se borran con la piel de al lado.
    //    · Si trae el cuello liso: se dibuja el cordón con una sombra plana y una línea fina, con los colores del propio dibujo.
    // ------------------------------------------------------------------------------------------------------------------
    /** El punto más claro (o más oscuro) en un cuadrado de radio [q]: devuelve sus colores. */
    private fun pick(p: IntArray, w: Int, h: Int, q: Int, light: Boolean): IntArray {
        fun lm(c: Int): Int { val l = r(c) * 30 + g(c) * 59 + b(c) * 11; return if ((c ushr 24) < 200) (if (light) -1 else 99999) else l }
        val a = IntArray(w * h); val o = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) { var m = p[y * w + x]; for (xx in maxOf(x - q, 0)..minOf(x + q, w - 1)) { val c = p[y * w + xx]; if (if (light) lm(c) > lm(m) else lm(c) < lm(m)) m = c }; a[y * w + x] = m }
        for (y in 0 until h) for (x in 0 until w) { var m = a[y * w + x]; for (yy in maxOf(y - q, 0)..minOf(y + q, h - 1)) { val c = a[yy * w + x]; if (if (light) lm(c) > lm(m) else lm(c) < lm(m)) m = c }; o[y * w + x] = m }
        return o
    }

    /** Qué encontró la última vez (para las ventanas de desarrollador). */
    @Volatile var info = ""
    @Volatile var flat01 = 0f; @Volatile var line01 = 0f

    /** Igual que [build], para dibujos; null si no es un dibujo o no se le ve el cuello. ([ey] = altura de los ojos). */
    fun buildDrawn(pw: Int, ph: Int, cx: Float, ey: Float, my: Float, d: Float, get: (Int, Int, Int, Int) -> IntArray): Out? {
        for (res in floatArrayOf(58f, 74f, 48f, 92f)) { val o = drawnAt(res, pw, ph, cx, ey, my, d, get); if (o != null) return o; if (d <= 48f || (flat01 < 0.6f && line01 == 0f)) break }   // (varios niveles de detalle)
        return null
    }
    private fun drawnAt(res: Float, pw: Int, ph: Int, cx: Float, ey: Float, my: Float, d: Float, get: (Int, Int, Int, Int) -> IntArray): Out? {
        val em = my - ey; if (d < 12f || em < 8f) return null
        val k = maxOf(1f, d / res); val x0 = (cx - 1.7f * d).coerceAtLeast(0f); val y0 = (ey + em * 0.15f).coerceAtLeast(0f)
        val w = ((minOf(cx + 1.7f * d, pw.toFloat()) - x0) / k).toInt(); val h = ((minOf(my + em * 0.9f + 2.2f * d, ph.toFloat()) - y0) / k).toInt()
        if (w < 24 || h < 24) return null
        val px = IntArray(w * h)
        for (y in 0 until h) { val row = get(x0.toInt(), (y0 + y * k + k * 0.5f).toInt().coerceIn(0, ph - 1), minOf(pw - x0.toInt(), (w * k).toInt() + 1), 1)
            for (x in 0 until w) px[y * w + x] = row[(x * k + k * 0.5f).toInt().coerceIn(0, row.size - 1)] }
        if (k > 1.4f) { val n = minOf(k.toInt() + 1, 4)          // (imagen grande: cada punto es el promedio de los suyos, para no perder líneas finas)
            for (y in 0 until h) { val a = IntArray(w); val rr = IntArray(w); val gg = IntArray(w); val bb = IntArray(w); val c = IntArray(w)
                for (v in 0 until n) { val row = get(x0.toInt(), (y0 + (y + (v + 0.5f) / n) * k).toInt().coerceIn(0, ph - 1), minOf(pw - x0.toInt(), (w * k).toInt() + 1), 1)
                    for (x in 0 until w) for (u in 0 until n) { val p = row[((x + (u + 0.5f) / n) * k).toInt().coerceIn(0, row.size - 1)]; val al = p ushr 24; a[x] += al; c[x]++; if (al > 127) { rr[x] += r(p); gg[x] += g(p); bb[x] += b(p) } else c[x] += 1000 } }
                for (x in 0 until w) { val bad = c[x] / 1000; val good = c[x] % 1000 - bad; if (good > 0) px[y * w + x] = argb(a[x] / (n * n) / 255f, rr[x] / good.toFloat(), gg[x] / good.toFloat(), bb[x] / good.toFloat()) else px[y * w + x] = 0 } }
        }
        val ox = (cx - x0) / k; val om = (my - y0) / k; val e = d / k; val eem = em / k
        fun lm(c: Int) = maxOf(r(c) * 0.3f + g(c) * 0.59f + b(c) * 0.11f, 1f)
        fun far(a: Int, c: Int) = kotlin.math.abs(r(a) - r(c)) + kotlin.math.abs(g(a) - g(c)) + kotlin.math.abs(b(a) - b(c))
        info = ""; flat01 = -1f; line01 = 0f
        // 1) sin líneas finas (se rellenan con el color de al lado)
        val q1 = maxOf(1, (e * 0.045f + 0.5f).toInt()); val noLine = pick(pick(px, w, h, q1, true), w, h, q1, false)
        // 2) los tonos de piel de ESTA cara: los más repetidos entre los ojos y la boca (luz y sombra)
        val tones = ArrayList<IntArray>()          // (color, cuántos)
        for (y in 0 until (om).toInt().coerceIn(1, h)) for (x in 0 until w) { val ux = (x - ox) / e; if (ux < -0.75f || ux > 0.75f) continue; val c = noLine[y * w + x]; if ((c ushr 24) < 200) continue
            val t = tones.firstOrNull { far(it[0], c) < 54 }; if (t != null) t[1]++ else if (tones.size < 60) tones += intArrayOf(c, 1) }
        val tot = tones.sumOf { it[1] }; if (tot < 40) return null
        val skin = tones.filter { it[1] > tot * 0.045f && lm(it[0]) > 46f && r(it[0]) >= b(it[0]) - 8 }.sortedByDescending { it[1] }.map { it[0] }; if (skin.isEmpty()) return null
        val base = skin[0]
        // (la sombra bajo la pera casi nunca está en la cara: es el mismo tono, más oscuro y algo más rojizo)
        fun shade(c: Int): Boolean { val rr = r(c) / maxOf(r(base), 1).toFloat(); val gg = g(c) / maxOf(g(base), 1).toFloat(); val bb = b(c) / maxOf(b(base), 1).toFloat()
            return rr in 0.55f..1.03f && gg in rr * 0.62f..rr * 1.04f && bb in rr * 0.58f..rr * 1.10f && r(c) >= b(c) }
        fun isSkin(c: Int) = (c ushr 24) >= 200 && (skin.any { far(it, c) < 66 } || shade(c))
        // 3) la pera: la primera línea oscura bajo la boca
        var chin = om + eem * 0.5f
        run { var y = (om + eem * 0.12f).toInt(); val end = (om + eem * 0.95f).toInt().coerceAtMost(h - 1)
            while (y <= end) { var n = 0; var a = 0; for (x in (ox - e * 0.14f).toInt()..(ox + e * 0.14f).toInt()) if (x in 0 until w) { a++; if (lm(noLine[y * w + x]) - lm(px[y * w + x]) > 45f) n++ }
                if (a > 0 && n > a * 0.55f) { chin = y.toFloat(); line01 = n / a.toFloat(); break }; y++ } }
        // ¿es un dibujo de colores planos, o una imagen realista (pintada, con la piel que cambia de a poco)?
        run { val q = maxOf(2, (e * 0.09f).toInt()); var n = 0; var a = 0
            for (y in 0 until om.toInt().coerceIn(1, h - q)) for (x in (ox - e * 0.75f).toInt()..(ox + e * 0.75f).toInt()) if (x in 0 until w - q) { val i = y * w + x; val c = noLine[i]; if (!isSkin(c)) continue; a++
                if (far(c, noLine[i + q]) + far(c, noLine[i + q * w]) < 12) n++ }
            flat01 = if (a > 0) n / a.toFloat() else 0f }
        if (flat01 < 0.6f && line01 < 0.55f) return null                       // (imagen realista: le toca [build])
        // (cuello tapado: bajo la pera tiene que haber piel, no un cuello alto)
        run { var n = 0; var a = 0; for (y in (chin + eem * 0.10f).toInt()..(chin + eem * 0.55f).toInt()) for (x in (ox - e * 0.20f).toInt()..(ox + e * 0.20f).toInt()) if (x in 0 until w && y in 0 until h) { a++; if (isSkin(noLine[y * w + x])) n++ }
            if (a < 12 || n < a * 0.70f) return null }
        // 4) la piel unida del cuello y su ancho
        val on = BooleanArray(w * h); val st = IntArray(w * h); var sp = 0
        for (y in (chin + eem * 0.10f).toInt()..(chin + eem * 0.40f).toInt()) for (x in (ox - e * 0.12f).toInt()..(ox + e * 0.12f).toInt()) if (x in 0 until w && y in 0 until h) { val i = y * w + x; if (isSkin(noLine[i]) && !on[i]) { on[i] = true; st[sp++] = i } }
        if (sp < 12) return null                                              // (cuello tapado)
        val seedN = ((eem * 0.30f) * (e * 0.24f)); if (sp < seedN * 0.45f) return null
        while (sp > 0) { val i = st[--sp]; val x = i % w; val y = i / w; if (y < chin - eem * 0.7f) continue
            for (q in 0..3) { val xx = x + (if (q == 0) 1 else if (q == 1) -1 else 0); val yy = y + (if (q == 2) 1 else if (q == 3) -1 else 0)
                if (xx in 0 until w && yy in 0 until h) { val j = yy * w + xx; if (!on[j] && isSkin(noLine[j])) { on[j] = true; st[sp++] = j } } } }
        val gap = maxOf(2, (e * 0.11f).toInt()); val ws = ArrayList<Float>()          // (se saltan las líneas dibujadas)
        for (y in (chin + eem * 0.05f).toInt()..(chin + eem * 0.40f).toInt()) { if (y !in 0 until h) continue
            fun side(dr: Int): Int { var x = ox.toInt(); var last = x; while (x in 0 until w && kotlin.math.abs(x - last) <= gap) { if (on[y * w + x]) last = x; x += dr }; return last }
            val l = side(1) - side(-1); if (l > e * 0.4f) ws += l.toFloat() }
        if (ws.size < 3) return null
        ws.sort(); var nw = ws[ws.size / 4]
        nw = nw.coerceIn(e * 0.65f, e * 2.4f)
        var low = chin; run { var y = chin.toInt() + 1; while (y < h && y - low <= gap) { if ((0..4).count { val x = (ox + (it - 2) * e * 0.05f).toInt().coerceIn(0, w - 1); on[y * w + x] } >= 2) low = y.toFloat(); y++ } }
        var notch = minOf(chin + nw * 0.85f, low - nw * 0.04f); if (notch - chin < nw * 0.16f) return null    // (casi no se ve cuello)
        val inS = blur1(FloatArray(w * h) { if (on[it]) 1f else 0f }, w, h, maxOf(1, (e * 0.03f).toInt()))
        // la mitad del cuello de cada lado, entre la mandíbula y la clavícula
        fun jaw(ux: Float) = chin - eem * 0.55f * (1f - kotlin.math.sqrt((1f - (ux / 0.62f) * (ux / 0.62f)).coerceIn(0f, 1f)))
        fun zone(x: Int, y: Int, sg: Float): Float { val ux = (x - ox) / nw * sg; if (ux < 0.02f || ux > 0.62f) return 0f; val j = jaw(ux)
            return ease((ux - 0.02f) / 0.06f) * ease((0.62f - ux) / 0.08f) * ease((y - j - nw * 0.02f) / (nw * 0.05f)) * ease((notch + nw * 0.10f - y) / (nw * 0.12f)) }
        val fz = if (w * h < 60000) 4 else 3; val fw = w * fz; val fh = h * fz                 // (se analiza chico y se dibuja fino)
        val rise = Array(2) { IntArray(fw * fh) }; val flat = Array(2) { IntArray(fw * fh) }
        var lined = 0; val y1 = chin.toInt(); val nY = (minOf(chin + nw * 0.85f, h - 2f).toInt() - y1).coerceAtLeast(1)
        for (s in 0..1) { val sg = if (s == 0) -1f else 1f
            // 5) ¿ya trae el músculo dibujado? Se prueban las curvas suaves que van de detrás de la mandíbula a la horquilla, y se queda la que más línea lleva debajo.
            fun ink(u: Float, y: Int): Float { val x = (ox + sg * u + 0.5f).toInt(); if (x !in 0 until w || y !in 0 until h) return 0f; val i = y * w + x; return if (inS[i] < 0.75f) 0f else ((lm(noLine[i]) - lm(px[i])) / 55f).coerceIn(0f, 1f) }
            val near = maxOf(1, (nw * 0.012f + 0.5f).toInt()); val nU = (nw * 0.62f).toInt() + 2; val fatInk = Array(nY) { j -> FloatArray(nU) { u -> var m = 0f; for (q in -near..near) m = maxOf(m, ink((u + q).toFloat(), y1 + j)); m } }
            var bestS = 0f; var bU = 0f; var bE = 0f; var bY = 0; var bB = 0f
            for (yi in 0..26) { val len = nw * (0.24f + yi * 0.024f); if (len >= nY) break
                for (ui in 0..20) { val a0 = nw * (0.18f + ui * 0.013f); for (ei in 0..3) { val e0 = nw * (0.01f + ei * 0.02f); for (bi in -3..3) { val bow = nw * bi * 0.02f
                    var t = 0f; var worst = 1f; var run = 0f
                    for (z in 0..39) { val v = (z + 0.5f) / 40f; val u = a0 + (e0 - a0) * v + bow * 4f * v * (1 - v); val c = if (u < 0f || u >= nU - 1) 0f else fatInk[(v * len).toInt()][(u + 0.5f).toInt()]; t += c; run = if (c < 0.35f) run + 1f else 0f; if (run > 8f) worst = 0f }
                    val m = t / 40f * (if (worst == 0f) 0.5f else 1f) - 0.02f * kotlin.math.abs(bi) / 3f
                    if (m > bestS) { bestS = m; bU = a0; bE = e0; bY = len.toInt(); bB = bow } } } } }
            val has = bestS > 0.66f; if (has) lined++
            // el camino del cordón, en cada fila (distancia al centro)
            val path = FloatArray(h) { -1f }; val top: Float; val end: Float
            if (has) { val up = (nw * 0.13f).toInt(); var y0u = y1
                fun cur(y: Int): Float { val v = (y - y1) / bY.toFloat(); return if (v < 0f) bU + ((bE - bU) + 4f * bB) * v else bU + (bE - bU) * v + bB * 4f * v * (1 - v) }
                var miss = 0; for (y in y1 - 1 downTo maxOf(y1 - up, 1)) { if ((-2 * near..2 * near).maxOf { ink(cur(y) + it, y) } < 0.35f) { if (++miss > 2 + near) break } else { miss = 0; y0u = y } }
                top = y0u.toFloat(); end = (y1 + bY).toFloat().coerceAtMost(h - 1f)
                // (se acomoda al centro de la línea de verdad y se empareja)
                val raw = FloatArray(h); val rad = 2 * near
                for (y in y0u..end.toInt()) { var t = 0f; var n = 0f; val c = cur(y); for (q in -rad..rad) { val k2 = ink(c + q, y); t += k2 * q; n += k2 }; raw[y] = c + (if (n > 0.4f) t / n else 0f) }
                val win = maxOf(2, (nw * 0.035f).toInt()); for (y in y0u..end.toInt()) { var t = 0f; var n = 0f; for (q in -win..win) { val yy = y + q; if (yy >= y0u && yy <= end) { val g0 = win + 1f - kotlin.math.abs(q); t += (raw[maxOf(yy, y1 + 2 * near)] - cur(maxOf(yy, y1 + 2 * near))) * g0; n += g0 } }; path[y] = cur(y) + t / n } }
            else { top = chin - nw * 0.10f; end = notch
                for (y in maxOf(top.toInt(), 0)..minOf(end.toInt(), h - 1)) { val t = ((y - top) / (end - top)).coerceIn(0f, 1f); path[y] = (0.40f - 0.31f * t + 0.045f * kotlin.math.sin(t * 3.1416f)) * nw } }
            var lineC = argb(1f, r(base) * 0.30f, g(base) * 0.20f, b(base) * 0.20f)
            if (has) { val v = ArrayList<Int>(); for (y in top.toInt()..end.toInt()) { val x = (ox + sg * path[y]).toInt(); v += (-2..2).map { px[y * w + (x + it).coerceIn(0, w - 1)] }.minByOrNull { lm(it) }!! }; v.sortBy { lm(it) }; lineC = v[v.size / 3] }
            val pa = maxOf(top.toInt(), 0); val pz = minOf(end.toInt(), h - 1)
            for (fy in pa * fz until minOf((pz + 1) * fz, fh)) { val yy = ((fy + 0.5f) / fz - 0.5f).coerceIn(pa.toFloat(), pz.toFloat()); val y = yy.toInt().coerceIn(pa, pz); val y2 = minOf(y + 1, pz); if (path[y] < 0f || path[y2] < 0f) continue
                val pu = path[y] + (path[y2] - path[y]) * (yy - y); val t = ((yy - top) / (end - top)).coerceIn(0f, 1f)
                val body = kotlin.math.sin(t * 3.1416f).coerceAtLeast(0f); val ya = maxOf(y - 3, pa); val yb = minOf(y + 3, pz); val slope = if (yb > ya && path[ya] >= 0f && path[yb] >= 0f) (path[yb] - path[ya]) / (yb - ya) else -0.4f
                val nrm = 1f / kotlin.math.sqrt(1f + slope * slope)                                     // (grosor parejo aunque la línea vaya inclinada)
                val fat = nw * (if (has) 0.050f else 0.060f) * Math.pow(body.toDouble(), 0.7).toFloat()
                val half = if (has) maxOf(0.8f, nw * 0.012f) * (0.45f + 0.75f * body) else maxOf(0.4f, nw * 0.0075f) * (0.35f + 0.65f * body)
                val ends = if (has) ease(t / 0.06f) * ease((1f - t) / 0.05f) else ease((t - 0.10f) / 0.12f) * ease((1f - t) / 0.05f) * 0.9f
                for (fx in 0 until fw) { val xx = (fx + 0.5f) / fz - 0.5f; val u = ((xx - ox) * sg - pu) * nrm; if (u < -nw * 0.12f || u > nw * 0.12f) continue
                    val i = ((fy / fz).coerceIn(0, h - 1)) * w + (fx / fz).coerceIn(0, w - 1)
                    // (el color y el borde de la piel, mezclando los 4 puntos vecinos)
                    val xa = xx.coerceIn(0f, w - 1.001f); val xi = xa.toInt(); val fu = xa - xi; val yi = yy.coerceIn(0f, h - 1.001f).toInt(); val fv = yy.coerceIn(0f, h - 1.001f) - yi; val j = yi * w + xi
                    fun four(f: (Int) -> Float) = (f(j) * (1 - fu) + f(j + 1) * fu) * (1 - fv) + (f(j + w) * (1 - fu) + f(j + w + 1) * fu) * fv
                    val m = if (has) (if ((noLine[i] ushr 24) < 128) 0f else 1f) else ((four { inS[it] } - 0.45f) / 0.4f).coerceIn(0f, 1f) * ease((yy - jaw((xx - ox) / nw * sg) - nw * 0.03f) / (nw * 0.03f)); if (m <= 0.01f) continue
                    val sh = ((minOf(u + fat, -u)) * fz + 0.5f).coerceIn(0f, 1f) * (if (fat > 0.4f) 1f else 0f); val li = ((half - kotlin.math.abs(u)) * fz + 0.5f).coerceIn(0f, 1f) * ends
                    val aa = maxOf(sh, li); val fl = if (has) ((nw * 0.030f + 1.5f - kotlin.math.abs(u))).coerceIn(0f, 1f) * ends * m * 0.75f else 0f
                    if (aa <= 0.01f && fl <= 0.01f) continue
                    val tr = four { r(noLine[it]).toFloat() }; val tg = four { g(noLine[it]).toFloat() }; val tb = four { b(noLine[it]).toFloat() }; val o = fy * fw + fx
                    if (aa > 0.01f) { val q = li / aa; fun mx(v: Float, c: Int): Float { return v * (1 - q) + c * q }
                        rise[s][o] = argb(aa * m, mx(tr * 0.87f, r(lineC)), mx(tg * 0.77f, g(lineC)), mx(tb * 0.76f, b(lineC))) }
                    if (fl > 0.01f) flat[s][o] = argb(fl, tr, tg, tb) } }
            info = info + (if (s == 0) "" else " / ") + "%.2f".format(bestS) + (if (has) " trae línea" else " liso")
        }
        if (flat01 < 0.6f && lined < 2) return null                             // (pintado con degradados y sin los músculos dibujados)
        return Out(x0, y0, fw, fh, k / fz, rise, flat)
    }
}

/**
 * 💾 (25-dic-2026, entrega 834) GUARDA EL ANÁLISIS DE LOS OJOS: analizar los ojos de la foto es lo más pesado al abrir la app, y siempre da
 * lo mismo mientras no cambie la foto ni las líneas. Aquí se escribe y se lee ese resultado tal cual (ver [IrisCut.Cut]). Sin clases de Android.
 */
internal object EyeStore {
    private const val MAGIC = 0x43554D45; private const val VER = 1; private const val VER_CUT = 9 /* (946 a 949, 951, 952, 954 y 955: los ojos ya guardados se analizan de nuevo, una vez) */; private const val END = 0x0F1E2D3C
    /** Un ojo: [has] = existe · [cut] = lo que se armó (null = se analizó y no se pudo). */
    class Slot(val has: Boolean, val cut: IrisCut.Cut?)

    private class W(size: Int) {
        val b: java.nio.ByteBuffer = java.nio.ByteBuffer.allocate(size)
        fun i(v: Int) { b.putInt(v) }
        fun f(v: Float) { b.putFloat(v) }
        fun ia(a: IntArray?) { if (a == null) { i(-1); return }; i(a.size); b.asIntBuffer().put(a); b.position(b.position() + a.size * 4) }
        fun fa(a: FloatArray?) { if (a == null) { i(-1); return }; i(a.size); b.asFloatBuffer().put(a); b.position(b.position() + a.size * 4) }
    }
    private class R(val b: java.nio.ByteBuffer) {
        fun i(): Int = b.getInt()
        fun f(): Float = b.getFloat()
        private fun len(): Int { val n = i(); require(n >= -1 && n <= b.remaining() / 4) { "tamaño" }; return n }
        fun ian(): IntArray? { val n = len(); if (n < 0) return null; val a = IntArray(n); b.asIntBuffer().get(a); b.position(b.position() + n * 4); return a }
        fun fan(): FloatArray? { val n = len(); if (n < 0) return null; val a = FloatArray(n); b.asFloatBuffer().get(a); b.position(b.position() + n * 4); return a }
        fun ia(): IntArray = requireNotNull(ian())
        fun fa(): FloatArray = requireNotNull(fan())
    }
    private fun sz(a: IntArray?) = 4 + (a?.size ?: 0) * 4
    private fun sz(a: FloatArray?) = 4 + (a?.size ?: 0) * 4
    private fun size(c: IrisCut.Cut): Int {
        var n = 64 + sz(c.fill) + sz(c.iris) + sz(c.mask) + sz(c.shade) + sz(c.glow)
        c.lid?.let { l -> n += 16 + sz(l.lash) + sz(l.skin) + sz(l.open) + sz(l.close) + sz(l.plain)
            l.fold?.let { d -> n += 32 + sz(d.own) + sz(d.smooth) + sz(d.low) + sz(d.top) + sz(d.open) + sz(d.close) + sz(d.bot) + sz(d.hair) + sz(d.cap) + sz(d.thick) + sz(d.brush) + sz(d.veil)
                d.tips?.let { t -> n += 24 + sz(t.px) + sz(t.rim) } } }
        return n
    }

    fun toBytes(eyes: List<Slot>): ByteArray {
        val w = W(32 + eyes.sumOf { 8 + (it.cut?.let { c -> size(c) } ?: 0) })
        w.i(MAGIC); w.i(VER_CUT); w.i(eyes.size)
        for (e in eyes) {
            val c = e.cut; w.i(if (!e.has) 0 else if (c == null) 1 else 2); if (!e.has || c == null) continue
            w.i(c.x0); w.i(c.y0); w.i(c.w); w.i(c.h); w.ia(c.fill); w.ia(c.iris); w.ia(c.mask); w.ia(c.shade); w.ia(c.glow); w.f(c.cx); w.f(c.cy); w.f(c.r); w.f(c.left); w.f(c.right)
            val l = c.lid; w.i(if (l == null) 0 else 1); if (l == null) continue
            w.ia(l.lash); w.ia(l.skin); w.fa(l.open); w.fa(l.close); w.i(if (l.hasLash) 1 else 0); w.ia(l.plain)
            val d = l.fold; w.i(if (d == null) 0 else 1); if (d == null) continue
            w.ia(d.own); w.i(d.ownH); w.ia(d.smooth); w.i(d.smoothH); w.ia(d.low); w.i(d.lowH); w.fa(d.top); w.fa(d.open); w.fa(d.close); w.fa(d.bot); w.ia(d.hair); w.ia(d.cap); w.i(d.capH); w.fa(d.thick); w.fa(d.brush); w.ia(d.veil)
            val t = d.tips; w.i(if (t == null) 0 else 1); if (t == null) continue
            w.ia(t.px); w.i(t.x0); w.i(t.y0); w.i(t.w); w.i(t.h); w.ia(t.rim)
        }
        w.i(END); return w.b.array().copyOf(w.b.position())
    }

    /** null = el archivo no sirve (de otra versión o cortado): se analiza de nuevo. */
    fun fromBytes(a: ByteArray): List<Slot>? = runCatching {
        val q = R(java.nio.ByteBuffer.wrap(a)); require(q.i() == MAGIC && q.i() == VER_CUT)
        val n = q.i(); require(n in 1..8); val out = ArrayList<Slot>()
        repeat(n) {
            val st = q.i(); require(st in 0..2)
            if (st < 2) out += Slot(st == 1, null) else {
                val x0 = q.i(); val y0 = q.i(); val w = q.i(); val h = q.i(); require(w > 0 && h > 0 && w.toLong() * h < 50_000_000L)
                val fill = q.ia(); val iris = q.ia(); val mask = q.ia(); val shade = q.ian(); val glow = q.ian(); require((glow == null || glow.size >= w * h) && fill.size >= w * h && iris.size >= w * h && mask.size >= w * h && (shade == null || shade.size >= w * h))
                val cx = q.f(); val cy = q.f(); val r = q.f(); val le = q.f(); val ri = q.f()
                val lid = if (q.i() == 0) null else {
                    val lash = q.ia(); val skin = q.ia(); val open = q.fa(); val close = q.fa(); val hl = q.i() == 1; val plain = q.ia()
                    val fold = if (q.i() == 0) null else {
                        val own = q.ia(); val ownH = q.i(); val smooth = q.ia(); val smoothH = q.i(); val low = q.ian(); val lowH = q.i(); val top = q.fa(); val op = q.fa(); val cl = q.fa(); val bot = q.fa()
                        val hair = q.ian(); val cap = q.ian(); val capH = q.i(); val thick = q.fan(); val brush = q.fan(); val veil = q.ian()
                        val tips = if (q.i() == 0) null else { val px = q.ia(); val tx = q.i(); val ty = q.i(); val tw = q.i(); val th = q.i(); IrisCut.Tips(px, tx, ty, tw, th, q.ia()) }
                        IrisCut.Fold(own, ownH, smooth, smoothH, low, lowH, top, op, cl, bot, hair, cap, capH, thick, tips, brush, veil)
                    }
                    IrisCut.Lid(lash, skin, open, close, hl, plain, fold)
                }
                out += Slot(true, IrisCut.Cut(x0, y0, w, h, fill, iris, mask, cx, cy, r, le, ri, lid, shade, glow))
            }
        }
        require(q.i() == END); out
    }.getOrNull()

    // ------------------------------------------------------------------------------------------------------------------
    // 💾 (25-dic-2026, entrega 835) LO DEMÁS DE LA CARA: color de los puntitos, iris de cada ojo, cuello, cejas y arruguitas.
    // ------------------------------------------------------------------------------------------------------------------
    /** Lo que se midió de un ojo al armar la cara. [iris] y [hole] miden [iw] × [ih] y [hw] × [hh] (null = no se encontró iris). */
    class Eye(val skin: Int, val line: Int, val iris: IntArray?, val iw: Int, val ih: Int, val hole: IntArray?, val hw: Int, val hh: Int,
              val x: Float, val y: Float, val dy: Float, val slope: Float, val mx: Float, val my: Float, val clip: Float)
    /** [eyes]: izquierdo, derecho y los dos marcados con un toque. [box] = el pedazo de la foto con las cejas (x, y, ancho, alto). */
    class Keep(val dot: Int, val eyes: List<Eye?>, val neck: NeckRelief.Out?, val brows: Array<BrowLine.Brow>?, val box: IntArray?, val frown: FrownLines.Out?)
    private const val MAGIC2 = 0x43554D46

    fun keepToBytes(k: Keep): ByteArray {
        var n = 256
        for (e in k.eyes) n += 80 + sz(e?.iris) + sz(e?.hole)
        k.neck?.let { o -> for (a in o.rise) n += sz(a); for (a in o.flat) n += sz(a) }
        k.brows?.forEach { n += 80 + sz(it.top) + sz(it.bot) + sz(it.lid) }
        k.frown?.let { n += 40 + sz(it.px) + sz(it.share) }
        val w = W(n); w.i(MAGIC2); w.i(VER); w.i(k.dot); w.i(k.eyes.size)
        for (e in k.eyes) { w.i(if (e == null) 0 else 1); if (e == null) continue
            w.i(e.skin); w.i(e.line); w.ia(e.iris); w.i(e.iw); w.i(e.ih); w.ia(e.hole); w.i(e.hw); w.i(e.hh); w.f(e.x); w.f(e.y); w.f(e.dy); w.f(e.slope); w.f(e.mx); w.f(e.my); w.f(e.clip) }
        val o = k.neck; w.i(if (o == null) 0 else 1)
        if (o != null) { w.f(o.x0); w.f(o.y0); w.i(o.w); w.i(o.h); w.f(o.k); for (s in 0..1) { w.ia(o.rise[s]); w.ia(o.flat[s]) } }
        val b = k.brows; w.i(if (b == null || k.box == null) 0 else 1)
        if (b != null && k.box != null) { w.ia(k.box); for (e in 0..1) { val q = b[e]; w.f(q.ex); w.f(q.ey); w.f(q.d); w.f(q.side); w.fa(q.top); w.fa(q.bot); w.fa(q.lid); w.f(q.uIn); w.f(q.uOut)
            w.i(if (q.found) 1 else 0); w.f(q.tip); w.f(q.tipH); w.f(q.tc); w.f(q.ts); w.f(q.px); w.f(q.py) } }
        val f = k.frown; w.i(if (f == null) 0 else 1)
        if (f != null) { w.ia(f.px); w.i(f.w); w.i(f.h); w.f(f.x0); w.f(f.y0); w.f(f.k); w.fa(f.share) }
        w.i(END); return w.b.array().copyOf(w.b.position())
    }

    /** null = no sirve: la cara se mide de nuevo. */
    fun keepFromBytes(a: ByteArray): Keep? = runCatching {
        val q = R(java.nio.ByteBuffer.wrap(a)); require(q.i() == MAGIC2 && q.i() == VER)
        val dot = q.i(); val n = q.i(); require(n == 4); val eyes = ArrayList<Eye?>()
        repeat(n) { if (q.i() == 0) eyes += null else {
            val skin = q.i(); val line = q.i(); val iris = q.ian(); val iw = q.i(); val ih = q.i(); val hole = q.ian(); val hw = q.i(); val hh = q.i()
            require(iris == null || (iw > 0 && ih > 0 && iris.size >= iw.toLong() * ih)); require(hole == null || (hw > 0 && hh > 0 && hole.size >= hw.toLong() * hh))
            eyes += Eye(skin, line, iris, iw, ih, hole, hw, hh, q.f(), q.f(), q.f(), q.f(), q.f(), q.f(), q.f()) } }
        val neck = if (q.i() == 0) null else { val x = q.f(); val y = q.f(); val w = q.i(); val h = q.i(); val k = q.f(); val rise = arrayOfNulls<IntArray>(2); val flat = arrayOfNulls<IntArray>(2)
            for (s in 0..1) { rise[s] = q.ia(); flat[s] = q.ia(); require(w > 0 && h > 0 && rise[s]!!.size >= w.toLong() * h && flat[s]!!.size >= w.toLong() * h) }
            NeckRelief.Out(x, y, w, h, k, arrayOf(rise[0]!!, rise[1]!!), arrayOf(flat[0]!!, flat[1]!!)) }
        var box: IntArray? = null
        val brows = if (q.i() == 0) null else { box = q.ia(); require(box!!.size == 4)
            fun one(): BrowLine.Brow { val ex = q.f(); val ey = q.f(); val d = q.f(); val side = q.f(); val top = q.fa(); val bot = q.fa(); val lid = q.fa(); require(top.size == bot.size && lid.size == top.size && top.size > 2)
                val ui = q.f(); val uo = q.f(); val found = q.i() == 1; val tip = q.f(); val tipH = q.f()
                val b = BrowLine.Brow(ex, ey, d, side, top, bot, lid, ui, uo, found, tip, tipH); b.tc = q.f(); b.ts = q.f(); b.px = q.f(); b.py = q.f(); return b }
            val l = one(); arrayOf(l, one()) }
        val frown = if (q.i() == 0) null else { val px = q.ia(); val w = q.i(); val h = q.i(); require(w > 0 && h > 0 && px.size >= w.toLong() * h); val x = q.f(); val y = q.f(); val k = q.f(); FrownLines.Out(px, w, h, x, y, k, q.fa()) }
        require(q.i() == END); Keep(dot, eyes, neck, brows, box, frown)
    }.getOrNull()
}

/**
 * 🤨 (25-dic-2026, entrega 824) LA CEJA SE MUEVE ENTERA: busca dónde está cada ceja en la imagen (su borde de arriba y de abajo, de punta a
 * punta). Así, al levantarla o fruncirla, toda la ceja se mueve como UNA pieza y conserva su línea; solo se estira la piel de alrededor.
 * Se calcula una vez por avatar. Sin clases de Android.
 */
internal object BrowLine {
    private fun abs(v: Float) = kotlin.math.abs(v)
    private const val N = 48
    /** Una ceja. [side] = +1 si la nariz queda a la derecha de este ojo. Todo en puntos de la imagen; u = distancia al ojo en «d», + hacia la nariz. */
    class Brow(val ex: Float, val ey: Float, val d: Float, val side: Float, val top: FloatArray, val bot: FloatArray, val lid: FloatArray,
               val uIn: Float, val uOut: Float, val found: Boolean, val tip: Float = 0.30f, val tipH: Float = 0.18f) {     // tip, tipH = la punta de la nariz: distancia al ojo y altura
        private fun at(a: FloatArray, u: Float): Float { val q = ((u + SPAN) / (2 * SPAN) * N).coerceIn(0f, N - 0.001f); val i = q.toInt(); return a[i] + (a[i + 1] - a[i]) * (q - i) }
        /** ↻ (entrega 828) cabeza inclinada: [tc], [ts] = coseno y seno de la inclinación, alrededor de ([px], [py]). Lo demás va en la cara enderezada. */
        var tc = 1f; var ts = 0f; var px = 0f; var py = 0f
        fun lx(x: Float, y: Float) = if (ts == 0f) x else px + (x - px) * tc + (y - py) * ts
        fun ly(x: Float, y: Float) = if (ts == 0f) y else py - (x - px) * ts + (y - py) * tc
        fun weightAt(x: Float, y: Float) = weight(lx(x, y), ly(x, y))
        /** Cuánto acompaña el punto a la ceja: 1 en toda la ceja, y se apaga de a poco en la piel de alrededor. */
        fun weight(x: Float, y: Float): Float {
            val u = (x - ex) / d * side; val h = if (u > uIn) 1f - ease((u - uIn) / 0.18f) else if (u < uOut) 1f - ease((uOut - u) / 0.20f) else 1f
            if (h <= 0f) return 0f
            val c = u.coerceIn(uOut, uIn); val t = at(top, c); val b = at(bot, c)
            val v = if (y < t) 1f - ease((t - y) / (0.36f * d)) else if (y > b) 1f - ease((y - b) / maxOf(at(lid, u) - b, 0.06f * d)) else 1f
            return h * v
        }
        /** Cuánto se mueve (en «d», + = sube) si la punta de la nariz sube [a] y la de afuera [b]: pareja de punta a punta, sin quebrarse. */
        fun lift(x: Float, a: Float, b: Float): Float { val u = ((x - ex) / d * side).coerceIn(uOut, uIn); return b + (a - b) * (u - uOut) / (uIn - uOut) }
        /** Cuánto se acerca a la otra ceja (+ = hacia la derecha de la imagen): la punta de la nariz [p] y la de afuera la mitad, parejo entre medio. */
        fun pinch(x: Float, p: Float): Float { val u = ((x - ex) / d * side).coerceIn(uOut, uIn); return side * p * (0.45f + 0.55f * (u - uOut) / (uIn - uOut)) }
        /** Cuánto puede moverse sin aplastar ni estirar de más el párpado (1 = todo lo pedido). */
        fun room(a: Float, b: Float): Float {
            var k = 1f
            for (i in 0..6) { val u = uOut + (uIn - uOut) * i / 6f; val s = b + (a - b) * i / 6f; if (abs(s) > 0.001f) k = minOf(k, (if (s < 0f) 0.55f else 1.05f) * maxOf((at(lid, u) - at(bot, u)) / d, 0.06f) / abs(s)) }
            return k
        }
    }
    const val SPAN = 0.72f
    private fun ease(v: Float): Float { val t = v.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }

    /** Lo que se ve sobre un ojo: cuánto más oscuro que la piel es cada punto ([dark]) y hasta dónde llega el ojo ([lid]). */
    private class Zone(val ex: Float, val ey: Float, val side: Float, val lid: FloatArray, val dark: Array<FloatArray>, val skin: Float)
    private const val ST = 0.0125f; private const val ROWS = 60                      // (hasta 0,75 d sobre el ojo)
    private fun uOf(i: Int) = -SPAN + 2 * SPAN * i / N

    private fun look(pw: Int, ph: Int, ex: Float, ey: Float, d: Float, side: Float, lidTop: (Float) -> Float, get: (Int, Int, Int, Int) -> IntArray): Zone {
        val lid = FloatArray(N + 1) { i -> lidTop(ex + side * uOf(i) * d) }; val any = lid.any { !it.isNaN() }
        for (i in 0..N) if (lid[i].isNaN()) { val u = uOf(i); lid[i] = if (!any && abs(u) < 0.26f) ey - 0.19f * d else if (u < 0f && u > -0.45f) ey - 0.06f * d else ey + 0.06f * d }
        run { val c = lid.copyOf(); for (i in 0..N) { var t = 0f; var n = 0; for (q in -2..2) if (i + q in 0..N) { t += c[i + q]; n++ }; lid[i] = minOf(t / n, c[i]) } }
        val y0 = ey - ROWS * ST * d; val lum = Array(N + 1) { FloatArray(ROWS) }; val cnt = Array(N + 1) { IntArray(ROWS) }; val dark = Array(N + 1) { FloatArray(ROWS) }
        val a0 = (ex - SPAN * d).toInt().coerceIn(0, pw - 1); val a1 = (ex + SPAN * d).toInt().coerceIn(0, pw - 1); if (a1 - a0 < 12) return Zone(ex, ey, side, lid, dark, 0f)
        val cw = 2 * SPAN * d / N
        for (j in 0 until ROWS) for (v in 0..2) { val y = (y0 + (j + (v + 0.5f) / 3) * ST * d).toInt(); if (y !in 0 until ph) continue
            val row = get(a0, y, a1 - a0 + 1, 1)
            for (i in 0..N) for (w in 0..2) { val x = (ex + side * (-SPAN * d + i * cw) + ((w + 0.5f) / 3 - 0.5f) * cw).toInt() - a0; if (x !in row.indices) continue
                val p = row[x]; if ((p ushr 24) < 128) continue; lum[i][j] += ((p shr 16) and 255) * 0.30f + ((p shr 8) and 255) * 0.45f + (p and 255) * 0.25f; cnt[i][j]++ } }
        for (i in 0..N) for (j in 0 until ROWS) if (cnt[i][j] > 0) lum[i][j] = lum[i][j] / cnt[i][j]
        // cuánto más oscuro que la piel de arriba y de abajo
        val r = (0.13f / ST).toInt()
        for (i in 0..N) { val c = lum[i]; val mx = FloatArray(ROWS) { j -> var m = 0f; for (q in maxOf(0, j - r)..minOf(ROWS - 1, j + r)) m = maxOf(m, c[q]); m }
            for (j in 0 until ROWS) { var m = 999f; for (q in maxOf(0, j - r)..minOf(ROWS - 1, j + r)) m = minOf(m, mx[q]); dark[i][j] = maxOf(m - c[j], 0f) } }
        val sk = (N / 3..N * 2 / 3).map { i -> lum[i].maxOrNull() ?: 0f }.sorted()
        return Zone(ex, ey, side, lid, dark, sk[sk.size / 2])
    }

    /** La curva de una ceja: altura sobre el ojo (en «d») = h − s·u − c·(u + 0,1)²  (s: cuánto sube hacia afuera; c: cuánto se arquea). */
    private class Arc(val h: Float, val s: Float, val c: Float) { fun at(u: Float): Float { val v = u.coerceIn(-0.52f, 0.38f); return h - s * v - c * (v + 0.1f) * (v + 0.1f) } }

    /** Cuánta ceja hay bajo la curva (0 a 1). */
    private fun score(z: Zone, a: Arc, d: Float): Float {
        if (z.skin < 8f) return 0f
        var t = 0f; var n = 0f; val cap = z.skin * 0.20f
        var i = 0
        while (i <= N) { val u = uOf(i); i++; if (u < -0.40f || u > 0.30f) continue
            val w = if (u < -0.30f || u > 0.22f) 0.5f else 1f; n += w; val hh = a.at(u); val over = hh - (z.ey - z.lid[i - 1]) / d
            if (over < 0.045f) continue
            val j = ROWS - (hh / ST).toInt(); var m = 0f; for (q in -1..1) if (j + q in 0 until ROWS) m += z.dark[i - 1][j + q] / 3f
            t += w * minOf(m / cap, 1f) * (1f - 0.7f * ((over - 0.24f) / 0.25f).coerceIn(0f, 1f)) }                 // (manda la más cercana al ojo)
        return t / n
    }
    @Volatile var info = ""

    /** Las dos cejas. [ex], [ey] = los ojos (0 = izquierda de la pantalla, 1 = derecha) · [lidTop] (ojo, x) = su borde de arriba (NaN si no se sabe). */
    fun find(pw: Int, ph: Int, ex: FloatArray, ey: FloatArray, d: Float, lidTop: (Int, Float) -> Float, get: (Int, Int, Int, Int) -> IntArray): Array<Brow> {
        val z = Array(2) { look(pw, ph, ex[it], ey[it], d, if (ex[1 - it] > ex[it]) 1f else -1f, { x -> lidTop(it, x) }, get) }
        // 1) la misma curva para las dos (la cara es pareja) · 2) cada una se acomoda un poquito a la suya
        var best = Arc(0.29f, 0.22f, 0.25f); var bs = 0f
        for (hi in 0..19) for (si in -2..10) for (ci in 0..4) { val a = Arc(0.12f + hi * 0.02f, si * 0.08f, ci * 0.3f); val v = score(z[0], a, d) + score(z[1], a, d) - abs(a.s - 0.25f) * 0.12f; if (v > bs) { bs = v; best = a } }
        val ok = bs > 0.62f; if (!ok) best = Arc(0.29f, 0.22f, 0.25f)
        val arcs = Array(2) { e -> var b = best; var v0 = score(z[e], best, d); if (ok) for (hi in -8..8) for (si in -5..5) for (ci in -2..2) {
            val a = Arc(best.h + hi * 0.01f, best.s + si * 0.05f, (best.c + ci * 0.15f).coerceAtLeast(0f)); val v = score(z[e], a, d) - (abs(hi.toFloat()) * 0.004f + abs(si.toFloat()) * 0.006f + abs(ci.toFloat()) * 0.006f); if (v > v0) { v0 = v; b = a } }; b }
        // el grosor (hacia arriba y hacia abajo de la curva)
        val up = FloatArray(2) { 0.05f }; val dn = FloatArray(2) { 0.05f }
        if (ok) for (e in 0..1) { val us = ArrayList<Float>(); val ds = ArrayList<Float>()
            for (i in 0..N) { val u = uOf(i); if (u < -0.36f || u > 0.24f) continue; val j = ROWS - (arcs[e].at(u) / ST).toInt(); if (j !in 1 until ROWS) continue
                var p = 0f; for (q in -2..2) if (j + q in 0 until ROWS) p = maxOf(p, z[e].dark[i][j + q]); if (p < z[e].skin * 0.07f) continue
                var t = j; var b = j; while (t > 0 && z[e].dark[i][t - 1] > p * 0.35f) t--; while (b < ROWS - 1 && z[e].dark[i][b + 1] > p * 0.35f) b++
                us += (j - t) * ST; ds += (b - j) * ST }
            if (us.size > 4) { us.sort(); ds.sort(); up[e] = us[us.size * 3 / 4].coerceIn(0.02f, 0.13f); dn[e] = ds[ds.size * 3 / 4].coerceIn(0.02f, 0.11f) } }
        // dónde termina cada ceja del lado de la nariz
        val tips = FloatArray(2) { e -> val v = FloatArray(N + 1) { i -> val j = ROWS - (arcs[e].at(uOf(i)) / ST).toInt(); var m = 0f; for (q in -3..3) if (j + q in 0 until ROWS) m = maxOf(m, z[e].dark[i][j + q]); m }
            val mid = (0..N).filter { uOf(it) > -0.25f && uOf(it) < 0.15f }.map { v[it] }.sorted().let { it[it.size / 2] }; var t = 0.18f; var miss = 0
            for (i in 0..N) { val u = uOf(i); if (u < 0.10f || u > 0.42f) continue; if (v[i] > mid * 0.5f) { t = maxOf(t, u); miss = 0 } else if (++miss > 1) break }
            if (ok) t else 0.30f }
        info = "%.2f %s h=%.2f s=%.2f c=%.2f".format(bs, ok, best.h, best.s, best.c)
        return Array(2) { e -> val q = z[e]
            fun edge(o: Float, max: Float) = FloatArray(N + 1) { i -> minOf(q.ey - (arcs[e].at(uOf(i)) + o) * d, q.lid[i] - max * d) }
            Brow(q.ex, q.ey, d, q.side, edge(up[e] + 0.035f, 0.05f), edge(-dn[e] - 0.02f, 0.01f), q.lid, 0.36f, -0.50f, ok, tips[e], arcs[e].at(tips[e])) }
    }
}

/**
 * 😠 (25-dic-2026, entrega 826) LAS TRES ARRUGUITAS DEL ENOJO: dos rayitas de pie junto a la punta de cada ceja y una acostada sobre la
 * nariz, como cuando una persona frunce el ceño. Van con el color de la PIEL de ese lugar (un poco más oscura en el pliegue y un poco más
 * clara al lado). Se arman una vez por avatar. Sin clases de Android.
 */
internal object FrownLines {
    private fun abs(v: Float) = kotlin.math.abs(v)
    /** [share] = cuánto se acerca cada ceja (1 = lo normal): la que está más lejos de la nariz, más; así quedan parejas (entrega 827). */
    class Out(val px: IntArray, val w: Int, val h: Int, val x0: Float, val y0: Float, val k: Float, val share: FloatArray)
    private fun ease(v: Float): Float { val t = v.coerceIn(0f, 1f); return t * t * (3f - 2f * t) }
    @Volatile var info = ""
    /** 👃 (entrega 827) El centro de la nariz (x): el brillo de la punta, si se ve; si no, el medio entre los ojos. [my] = altura de la boca. */
    private fun noseX(pw: Int, ph: Int, b: Array<BrowLine.Brow>, my: Float, get: (Int, Int, Int, Int) -> IntArray): Float {
        val d = b[0].d; val cx = (b[0].ex + b[1].ex) / 2; val ey = (b[0].ey + b[1].ey) / 2; val st = maxOf(0.0125f * d, 1f)
        val x0 = cx - 0.32f * d; val y0 = ey + 0.14f * d; val w = (0.64f * d / st).toInt(); val h = ((ey + (my - ey) * 0.74f - y0) / st).toInt(); if (w < 12 || h < 8) return cx
        val l = Array(h) { FloatArray(w) }
        for (j in 0 until h) { val y = (y0 + (j + 0.5f) * st).toInt().coerceIn(0, ph - 1); val a = x0.toInt().coerceIn(0, pw - 1); val row = get(a, y, minOf(pw - a, (0.64f * d).toInt() + 2), 1)
            for (i in 0 until w) { val p = row[((i + 0.5f) * st).toInt().coerceIn(0, row.size - 1)]; l[j][i] = ((p shr 16) and 255) * 0.30f + ((p shr 8) and 255) * 0.59f + (p and 255) * 0.11f } }
        var best = 0f; var bx = cx; var by = 0f; val r = maxOf(3, (0.065f * d / st).toInt()); val q = r * 7 / 10
        for (j in r until h - r) for (i in r until w - r) { val c = (l[j][i] * 2 + l[j][i - 1] + l[j][i + 1] + l[j - 1][i] + l[j + 1][i]) / 6f
            // (tiene que ser más claro que TODO su alrededor: es un punto de brillo, no una mejilla)
            val m = maxOf(maxOf(maxOf(l[j][i - r], l[j][i + r]), maxOf(l[j - r][i], l[j + r][i])), maxOf(maxOf(l[j - q][i - q], l[j - q][i + q]), maxOf(l[j + q][i - q], l[j + q][i + q])))
            val x = x0 + (i + 0.5f) * st; val v = (c - m) / maxOf(c, 1f) * (1f - 1.6f * abs(x - cx) / d); if (v > best) { best = v; bx = x; by = y0 + (j + 0.5f) * st } }
        val ok = best > 0.035f
        info = "nariz=%.0f,%.0f brillo=%.3f ojos=%.0f".format(bx, by, best, cx) + " puntas " + b.joinToString { "%.2f".format(it.tip) }
        // (el brillo suele ir un poco al lado de donde viene la luz: una diferencia chica no cuenta)
        val off = (bx - cx) / d; return if (ok) cx + (if (off > 0f) maxOf(off - 0.04f, 0f) else minOf(off + 0.04f, 0f)).coerceIn(-0.14f, 0.14f) * d else cx
    }
    fun build(pw: Int, ph: Int, b: Array<BrowLine.Brow>, pinch: Float, my: Float, get: (Int, Int, Int, Int) -> IntArray): Out? {
        val d = b[0].d; if (d < 24f) return null
        // a qué altura quedan las puntas de las cejas ya fruncidas
        var yc = 0f; val mid = noseX(pw, ph, b, my, get)                    // 👃 (entrega 827) centradas en la nariz
        val far = FloatArray(2) { abs(b[it].ex + b[it].side * b[it].tip * d - mid) / d }
        val share = FloatArray(2) { (1f + (far[it] - far[1 - it]) / (2f * pinch)).coerceIn(0.10f, 1.5f) }
        for (e in 0..1) { val q = b[e]; val r = q.room(-0.12f, 0.03f); yc += (q.ey - (q.tipH - 0.10f * r) * d) / 2f }
        // 🖍️ (entrega 828) la forma y el lugar EXACTOS que marcó el usuario: las dos de pie nacen juntas arriba y se abren hacia los ojos;
        //    la acostada, cortita, justo entre las puntas de abajo. (Medidas en «d», desde el centro de la nariz y la altura de las cejas.)
        val xl = mid - 0.09f * d; val xr = mid + 0.09f * d
        val x0 = mid - 0.21f * d; val y0 = yc - 0.20f * d; val fw = 0.42f * d; val fh = 0.34f * d
        val k = maxOf(fw / 300f, 0.20f); val w = (fw / k).toInt(); val h = (fh / k).toInt(); if (w < 8 || h < 8) return null
        // el color de la piel junto a cada rayita (sin los pelitos de la ceja: se toma la parte clara)
        fun skin(cx: Float, cy: Float): FloatArray? { val r = 0.055f * d; val a = (cx - r).toInt().coerceIn(0, pw - 1); val c = (cx + r).toInt().coerceIn(a, pw - 1); val v = ArrayList<Int>()
            var y = cy - r * 1.6f; while (y <= cy + r * 1.6f) { if (y.toInt() in 0 until ph) for (p in get(a, y.toInt(), c - a + 1, 1)) if ((p ushr 24) > 200) v += p; y += maxOf(1f, r / 8f) }
            if (v.size < 6) return null
            v.sortBy { ((it shr 16) and 255) * 3 + ((it shr 8) and 255) * 6 + (it and 255) }; val o = FloatArray(3); var n = 0
            for (i in v.size / 2 until v.size * 9 / 10 + 1) if (i < v.size) { o[0] += ((v[i] shr 16) and 255).toFloat(); o[1] += ((v[i] shr 8) and 255).toFloat(); o[2] += (v[i] and 255).toFloat(); n++ }
            for (q in 0..2) o[q] /= n.toFloat(); return o }
        val sl = skin(xl, yc) ?: return null; val sr = skin(xr, yc) ?: return null
        val px = IntArray(w * h)
        // (en pieles oscuras el pliegue va un poco más marcado, para que se note igual que en las claras)
        val lum = ((sl[0] + sr[0]) * 0.30f + (sl[1] + sr[1]) * 0.59f + (sl[2] + sr[2]) * 0.11f) / 2f; val night = ((115f - lum) / 60f).coerceIn(0f, 1f)
        for (j in 0 until h) for (i in 0 until w) { val x = x0 + (i + 0.5f) * k; val y = y0 + (j + 0.5f) * k
            var core = 0f; var soft = 0f; var lite = 0f
            fun add(dist: Float, t: Float, thick: Float, power: Float) {          // dist: + = hacia el lado que queda en luz
                if (t <= 0f || t >= 1f) return
                val tp = Math.pow(kotlin.math.sin(t * 3.1416f).toDouble(), 0.45).toFloat(); val s = thick * d * (0.35f + 0.65f * tp); val a = dist / s
                core = maxOf(core, kotlin.math.exp(-a * a) * tp * power); val c = dist / (s * 3.2f); soft = maxOf(soft, kotlin.math.exp(-c * c) * tp * power)
                val m = (dist - s * 2.3f) / (s * 1.3f); lite = maxOf(lite, kotlin.math.exp(-m * m) * tp * power) }
            for (g in 0..1) { val sg = if (g == 0) -1f else 1f; val top = yc - 0.146f * d; val bot = yc + 0.060f * d; val t = (y - top) / (bot - top); val tt = t.coerceIn(0f, 1f)
                val open = 0.062f + 0.083f * Math.pow(tt.toDouble(), 1.7).toFloat(); val slope = 0.083f * 1.7f * Math.pow(tt.toDouble(), 0.7).toFloat() / 0.206f
                add(-(x - (mid + sg * open * d)) * sg / kotlin.math.sqrt(1f + slope * slope), t, 0.0100f, 1f) }
            run { val a = mid - 0.082f * d; val c = mid + 0.082f * d; val t = (x - a) / (c - a); val v = 2 * t - 1; val cy = yc + (0.077f - 0.018f * (1f - v * v)) * d; add(y - cy, t, 0.0090f, 0.95f) }
            val dk = 1f - (1f - core * (0.72f + 0.16f * night)) * (1f - soft * 0.26f); val li = lite * (0.34f + 0.14f * night) * (1f - core); val a = 1f - (1f - dk) * (1f - li); if (a < 0.008f) continue
            val m = ease((x - xl) / (xr - xl)); val q = dk / (dk + li * (1f - dk))
            fun ch(c: Int, f: Float): Int { val sk = sl[c] + (sr[c] - sl[c]) * m; return (sk * f * q + minOf(sk * (1.10f + 0.22f * night) + 6f, 255f) * (1f - q)).toInt().coerceIn(0, 255) }
            px[j * w + i] = ((a * 255f + 0.5f).toInt().coerceIn(0, 255) shl 24) or (ch(0, 0.62f - 0.20f * night) shl 16) or (ch(1, 0.46f - 0.14f * night) shl 8) or ch(2, 0.40f - 0.12f * night) }
        return Out(px, w, h, x0, y0, k, share)
    }
}

/**
 * 🖼️ Imagen propia del avatar (un personaje, una foto…): la cara se anima igual que el avatar original —
 * parpadea, mueve la boca al compás de la voz y pone los 24 gestos — deformando la imagen con una malla.
 * [points] = ojo izquierdo (x, y), ojo derecho (x, y) y centro de la boca (x, y), de 0 a 1 sobre la imagen.
 */
object AvatarCustom {
    /**
     * ✏️ Ojo dibujado con el dedo (su contorno): para cada columna se guarda el borde de arriba y el de abajo,
     * y el color de la piel que lo rodea (para pintar el párpado con esa forma exacta).
     */
    class EyeShape(val poly: FloatArray, val xs: FloatArray, val top: FloatArray, val bot: FloatArray, val skin: Int, val line: Int) {
        /** 👁️ (entrega 946) es el ojo de la FOTO de una persona (no un dibujo): se sigue el borde verdadero de sus párpados */
        var photo = false
        /**
         * 👁️ El IRIS que se mueve (como el avatar original): [iris] = solo el iris/pupila del personaje, [hole] = el
         * mismo lugar pintado del color del blanco del ojo (para que al moverse el iris no quede repetido).
         * Ambos empiezan en ([irisX], [irisY]) de la imagen. null = no se encontró un iris (el ojo queda quieto).
         */
        var iris: android.graphics.Bitmap? = null
        var hole: android.graphics.Bitmap? = null
        var irisX = 0f; var irisY = 0f
        /** El iris completo empieza un poco más arriba que el hueco (cuando se completó la parte tapada). */
        var irisDy = 0f
        /**
         * Inclinación del ojo (cuánto baja su línea del medio por cada píxel hacia la derecha). Al mirar a un lado el iris
         * sigue esa línea, como en el anime: los dos ojos miran parejo al mismo lado (antes, en ojos inclinados como los
         * de Vegeta, uno parecía mirar arriba y el otro abajo).
         */
        var slope = 0f
        /** Cuánto puede moverse el iris (en píxeles de la imagen) a los lados y arriba/abajo. */
        var moveX = 0f; var moveY = 0f
        /** Dónde se corta el ojo por arriba (parte del alto del ojo): 0,06 normal; más si el iris venía «pegado arriba». */
        var clipTop = 0.06f

        // 🧑 (23-nov-2026) PERSONA REAL: el iris redondo de la foto (para moverlo) y el ojo SIN iris (el blanco del ojo
        //    real en su lugar). Se arman la primera vez que se dibujan. (Solo fotos reales: el anime no los usa.)
        var realTried = false
        // 👁️ (entrega 800) el iris completo y la abertura del ojo (ver IrisCut)
        var cutTried = false
        var realRoomL = Float.MAX_VALUE; var realRoomR = Float.MAX_VALUE   // (entrega 804: cuánto puede moverse a cada lado)
        internal var cut: IrisCut.Cut? = null
        var cutFill: android.graphics.Bitmap? = null
        var cutIris: android.graphics.Bitmap? = null
        var cutMask: android.graphics.Bitmap? = null
        var cutShade: android.graphics.Bitmap? = null      // (entrega 951: la sombra de los lados del ojo, para el iris)
        var cutGlow: android.graphics.Bitmap? = null       // (entrega 952: el brillo del ojo, aparte)
        // 〰️ (entrega 801) la pestaña de arriba y la piel que queda en su lugar (null = ojo sin pestaña)
        var lashBmp: android.graphics.Bitmap? = null
        var lidSkinBmp: android.graphics.Bitmap? = null
        // 👁️ (entrega 811) el párpado de verdad, planchado para estirarse: abierto, cerrado (liso) y el de abajo
        var foldOwn: android.graphics.Bitmap? = null
        var foldSmooth: android.graphics.Bitmap? = null
        var foldLow: android.graphics.Bitmap? = null
        var foldHair: android.graphics.Bitmap? = null   // (entrega 816: puntas de la pestaña · parche de las que se salen de la línea)
        var foldCap: android.graphics.Bitmap? = null
        var foldVeil: android.graphics.Bitmap? = null      // (entrega 954: la línea de expresión, más tenue al cerrar)
        var foldTips: android.graphics.Bitmap? = null   // (entrega 819: piel sobre los pedazos de pestaña de afuera · borde de adentro)
        var foldRim: android.graphics.Bitmap? = null
        var lidPlainShader: android.graphics.BitmapShader? = null
        var lidPlainBmp: android.graphics.Bitmap? = null   // (entrega 804: la piel del párpado sin pestaña)
        var realBase: android.graphics.Bitmap? = null
        var realIris: android.graphics.Bitmap? = null
        var realX = 0f; var realY = 0f      // (dónde empiezan los dos en la imagen)
        var realR = 0f                      // (radio del iris)
        var realCx = 0f                     // (centro del iris, de lado a lado: para que al moverse no se salga del ojo)
        var realCy = 0f                     // (centro del iris, de arriba a abajo)
        // 👁️ el color del párpado para el parpadeo: la piel clara de alrededor del ojo (sin pestañas, ceja ni sombras)
        var lidTried = false
        var lidOk = false
        var lidColor = 0
    }
    /** ✏️ Boca dibujada (la línea entre los labios), en píxeles de la imagen, ordenada de izquierda a derecha. */
    class MouthLine(val pts: FloatArray)

    /** Lee «x,y x,y …» (de 0 a 1) a píxeles de la imagen. */
    private fun parsePts(t: String, w: Int, h: Int): FloatArray? {
        val out = ArrayList<Float>()
        for (pair in t.trim().split(' ')) {
            val xy = pair.split(',')
            if (xy.size != 2) continue
            val x = xy[0].toFloatOrNull() ?: continue; val y = xy[1].toFloatOrNull() ?: continue
            out += x * w; out += y * h
        }
        return if (out.size >= 6) out.toFloatArray() else null
    }

    private fun lum(c: Int) = Color.red(c) * 0.3f + Color.green(c) * 0.59f + Color.blue(c) * 0.11f

    /**
     * 🎨 El color que más destaca del personaje: se miran los colores FUERA de la cara (cabello, ropa, accesorios),
     * se agrupan por tono y gana el que más se ve, dando más peso a los colores vivos y brillantes.
     * Después se aviva un poco para que los puntitos brillen en el fondo oscuro.
     */
    private fun standoutColor(bmp: android.graphics.Bitmap, pts: FloatArray): Int {
        val w = bmp.width; val h = bmp.height
        val fx = (pts[0] + pts[2] + pts[4]) / 3f * w; val fy = (pts[1] + pts[3] + pts[5]) / 3f * h
        val d = kotlin.math.hypot(((pts[2] - pts[0]) * w).toDouble(), ((pts[3] - pts[1]) * h).toDouble()).toFloat().coerceAtLeast(4f)
        val bins = 24
        val weight = FloatArray(bins); val sumR = FloatArray(bins); val sumG = FloatArray(bins); val sumB = FloatArray(bins)
        val hsv = FloatArray(3)
        val step = maxOf(1, maxOf(w, h) / 160)
        for (y in 0 until h step step) for (x in 0 until w step step) {
            val c = bmp.getPixel(x, y)
            if (Color.alpha(c) < 200) continue
            // (la cara no cuenta: es piel)
            val ex = (x - fx) / (d * 1.15f); val ey = (y - fy) / (d * 1.35f)
            if (ex * ex + ey * ey < 1f) continue
            Color.colorToHSV(c, hsv)
            if (hsv[2] < 0.25f || hsv[1] < 0.18f) continue          // (negro, gris y blanco no destacan)
            val b = ((hsv[0] / 360f) * bins).toInt().coerceIn(0, bins - 1)
            val wgt = hsv[1] * hsv[2]
            weight[b] += wgt; sumR[b] += Color.red(c) * wgt; sumG[b] += Color.green(c) * wgt; sumB[b] += Color.blue(c) * wgt
        }
        // (el tono ganador y sus vecinos, para no partir un color justo en el borde de un grupo)
        var best = -1; var bestW = 0f
        for (i in 0 until bins) {
            val tw = weight[i] + 0.5f * (weight[(i + 1) % bins] + weight[(i + bins - 1) % bins])
            if (tw > bestW) { bestW = tw; best = i }
        }
        if (best < 0 || weight[best] <= 0f) return Color.rgb(70, 150, 255)
        val base = Color.rgb((sumR[best] / weight[best]).toInt().coerceIn(0, 255), (sumG[best] / weight[best]).toInt().coerceIn(0, 255),
            (sumB[best] / weight[best]).toInt().coerceIn(0, 255))
        Color.colorToHSV(base, hsv)
        hsv[1] = max(hsv[1], 0.55f); hsv[2] = max(hsv[2], 0.92f)
        return Color.HSVToColor(hsv)
    }

    /** ✋ (25-dic-2026, entrega 812) ¿La línea [norm] (de 0 a 1 sobre la imagen) marca el ojo por DENTRO? Ver [IrisCut.markedInside]. */
    fun eyeMarkedInside(bmp: android.graphics.Bitmap, norm: FloatArray): Boolean = runCatching {
        val n = norm.size / 2
        if (n < 4 || bmp.isRecycled) return@runCatching false
        val p = FloatArray(n * 2) { norm[it] * (if (it % 2 == 0) bmp.width else bmp.height) }
        var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE
        for (i in 0 until n) { x0 = min(x0, p[i * 2]); x1 = max(x1, p[i * 2]) }
        if (x1 - x0 < 20f) return@runCatching false
        val cols = 32; val xs = FloatArray(cols); val top = FloatArray(cols); val bot = FloatArray(cols)
        for (c in 0 until cols) {
            val x = x0 + (x1 - x0) * (c + 0.5f) / cols; var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
            for (i in 0 until n) { val j = (i + 1) % n; val ax = p[i * 2]; val bx = p[j * 2]
                if ((x - ax) * (x - bx) <= 0f && ax != bx) { val y = p[i * 2 + 1] + (p[j * 2 + 1] - p[i * 2 + 1]) * (x - ax) / (bx - ax); lo = min(lo, y); hi = max(hi, y) } }
            if (lo == Float.MAX_VALUE) return@runCatching false
            xs[c] = x; top[c] = lo; bot[c] = hi
        }
        IrisCut.markedInside(bmp.width, bmp.height, xs, top, bot, Color.rgb(200, 170, 150)) { x, y, w, h ->
            IntArray(w * h).also { bmp.getPixels(it, 0, w, x, y, w, h) }
        }
    }.getOrDefault(false)

    /** Arma el ojo dibujado: bordes de arriba/abajo por columnas y el color de la piel de alrededor. */
    private fun buildEye(bmp: android.graphics.Bitmap, poly: FloatArray, kept: EyeStore.Eye? = null): EyeShape? {
        val n = poly.size / 2
        var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        for (i in 0 until n) { x0 = min(x0, poly[i * 2]); x1 = max(x1, poly[i * 2]); y0 = min(y0, poly[i * 2 + 1]); y1 = max(y1, poly[i * 2 + 1]) }
        if (x1 - x0 < 3f || y1 - y0 < 2f) return null
        val cols = 32
        val xs = FloatArray(cols); val top = FloatArray(cols); val bot = FloatArray(cols)
        for (c in 0 until cols) {
            val x = x0 + (x1 - x0) * (c + 0.5f) / cols
            var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
            for (i in 0 until n) {
                val ax = poly[i * 2]; val ay = poly[i * 2 + 1]
                val bx = poly[((i + 1) % n) * 2]; val by = poly[((i + 1) % n) * 2 + 1]
                if ((x - ax) * (x - bx) <= 0f && ax != bx) {
                    val y = ay + (by - ay) * (x - ax) / (bx - ax)
                    lo = min(lo, y); hi = max(hi, y)
                }
            }
            if (lo == Float.MAX_VALUE) { lo = (y0 + y1) / 2; hi = lo }
            xs[c] = x; top[c] = lo; bot[c] = hi
        }
        // 💾 (entrega 835) ¿ya se midió este ojo? Se usa lo guardado.
        if (kept != null) return EyeShape(poly, xs, top, bot, kept.skin, kept.line).also { es ->
            val cfg = android.graphics.Bitmap.Config.ARGB_8888
            kept.iris?.let { es.iris = android.graphics.Bitmap.createBitmap(it, kept.iw, kept.ih, cfg) }
            kept.hole?.let { es.hole = android.graphics.Bitmap.createBitmap(it, kept.hw, kept.hh, cfg) }
            es.irisX = kept.x; es.irisY = kept.y; es.irisDy = kept.dy; es.slope = kept.slope; es.moveX = kept.mx; es.moveY = kept.my; es.clipTop = kept.clip
        }
        // piel de alrededor: muestras arriba y abajo del ojo; se usa la del medio por brillo (evita cejas y pestañas)
        val eh = y1 - y0
        val samples = ArrayList<Int>()
        for (c in 0 until cols step 3) for (k in 0..2) {
            val x = xs[c].toInt().coerceIn(0, bmp.width - 1)
            val ya = (top[c] - eh * (0.25f + k * 0.12f)).toInt().coerceIn(0, bmp.height - 1)
            val yb = (bot[c] + eh * (0.25f + k * 0.12f)).toInt().coerceIn(0, bmp.height - 1)
            samples += bmp.getPixel(x, ya); samples += bmp.getPixel(x, yb)
        }
        val sorted = samples.filter { Color.alpha(it) > 128 }.sortedBy { lum(it) }
        var skin = sorted.getOrNull((sorted.size * 0.7f).toInt()) ?: Color.rgb(200, 170, 150)
        // 🧑 PERSONA REAL (foto): la piel no es de un solo color (sombras, pestañas, ojeras), así que el color de arriba
        //    sale mal. Si la piel alrededor del ojo NO es pareja (en anime sí lo es y queda igual que antes), el párpado
        //    toma el color de la PIEL de la persona: lo de color piel del párpado y de la mejilla, el tono del medio.
        val flat = sorted.count {
            abs(Color.red(it) - Color.red(skin)) + abs(Color.green(it) - Color.green(skin)) + abs(Color.blue(it) - Color.blue(skin)) <= 24
        } >= sorted.size * 0.5f
        if (!flat) runCatching { realSkin(bmp, xs, top, bot, x1 - x0) }.getOrNull()?.let { skin = it }
        // la línea de las pestañas: lo más oscuro del borde del ojo (en anime, el trazo negro)
        val edge = ArrayList<Int>()
        for (i in 0 until n) edge += bmp.getPixel(poly[i * 2].toInt().coerceIn(0, bmp.width - 1), poly[i * 2 + 1].toInt().coerceIn(0, bmp.height - 1))
        val line = edge.minByOrNull { lum(it) }?.let { if (lum(it) < 90) it else Color.rgb(30, 20, 24) } ?: Color.rgb(30, 20, 24)
        return EyeShape(poly, xs, top, bot, Color.rgb(Color.red(skin), Color.green(skin), Color.blue(skin)), line).also {
            runCatching { findIris(bmp, it, x0, x1) }
        }
    }

    /**
     * 🧑 Color de la piel de una persona real (foto) para el párpado: se miran el párpado (entre el ojo y la ceja, sin
     * llegar a la ceja) y la mejilla (bajo la ojera), se dejan solo los puntos con color de piel (ni cejas ni pestañas
     * oscuras, ni brillos blancos, ni el blanco del ojo) y se promedia el tono del medio. null = no hay suficiente piel.
     */
    private fun realSkin(bmp: android.graphics.Bitmap, xs: FloatArray, top: FloatArray, bot: FloatArray, ew: Float): Int? {
        val cols = xs.size
        val hsv = FloatArray(3)
        val pts = ArrayList<Int>()
        for (c in 2 until cols - 2 step 2) {
            val x = xs[c].toInt().coerceIn(0, bmp.width - 1)
            for (k in 0..3) {
                val yLid = (top[c] - ew * (0.10f + k * 0.04f)).toInt().coerceIn(0, bmp.height - 1)      // párpado
                val yCheek = (bot[c] + ew * (0.35f + k * 0.08f)).toInt().coerceIn(0, bmp.height - 1)   // mejilla
                pts += bmp.getPixel(x, yLid); pts += bmp.getPixel(x, yCheek)
            }
        }
        val skinLike = pts.filter { p ->
            if (Color.alpha(p) <= 128) return@filter false
            Color.colorToHSV(p, hsv)
            (hsv[0] <= 50f || hsv[0] >= 340f) && hsv[1] in 0.08f..0.75f && hsv[2] >= 0.22f && hsv[2] <= 0.98f
        }.sortedBy { lum(it) }
        if (skinLike.size < 8) return null
        // (el tono del medio: ni lo más oscuro, que es sombra, ni lo más claro, que es brillo)
        val mid = skinLike.subList((skinLike.size * 0.35f).toInt(), (skinLike.size * 0.75f).toInt().coerceAtLeast((skinLike.size * 0.35f).toInt() + 1))
        var r = 0; var g = 0; var b = 0
        for (p in mid) { r += Color.red(p); g += Color.green(p); b += Color.blue(p) }
        return Color.rgb(r / mid.size, g / mid.size, b / mid.size)
    }

    /**
     * 👁️ Busca el iris dentro del ojo dibujado: lo oscuro (o de color) que hay en el blanco del ojo, sin tocar el trazo
     * del borde. Arma el iris suelto (para moverlo) y su «hueco» pintado de blanco del ojo.
     */
    private fun findIris(bmp: android.graphics.Bitmap, es: EyeShape, x0: Float, x1: Float) {
        val cols = es.xs.size
        val bx0 = x0.toInt().coerceIn(0, bmp.width - 1); val bx1 = kotlin.math.ceil(x1).toInt().coerceIn(0, bmp.width - 1)
        var ty0 = Float.MAX_VALUE; var ty1 = -Float.MAX_VALUE
        for (q in 0 until cols) { ty0 = min(ty0, es.top[q]); ty1 = max(ty1, es.bot[q]) }
        val by0 = ty0.toInt().coerceIn(0, bmp.height - 1); val by1 = kotlin.math.ceil(ty1).toInt().coerceIn(0, bmp.height - 1)
        val bw = bx1 - bx0 + 1; val bh = by1 - by0 + 1
        if (bw < 6 || bh < 3) return
        val px = IntArray(bw * bh); bmp.getPixels(px, 0, bw, bx0, by0, bw, bh)
        // ¿está (x, y) dentro del ojo, lejos del trazo del borde? (margen = 14% del alto del ojo en esa columna)
        fun inside(x: Int, y: Int, margin: Float): Boolean {
            val fx = (bx0 + x + 0.5f - x0) / (x1 - x0) * cols - 0.5f
            val q = fx.toInt().coerceIn(0, cols - 1)
            val top = es.top[q]; val bot = es.bot[q]; val m = (bot - top) * margin
            val yy = by0 + y + 0.5f
            return yy > top + m && yy < bot - m
        }
        // el blanco del ojo: lo más claro de adentro
        val ins = ArrayList<Int>()
        for (y in 0 until bh) for (x in 0 until bw) if (inside(x, y, 0.1f) && Color.alpha(px[y * bw + x]) > 200) ins += px[y * bw + x]
        if (ins.size < 12) return
        val byLum = ins.sortedBy { lum(it) }
        val sclera = byLum[(byLum.size * 0.85f).toInt().coerceAtMost(byLum.size - 1)]
        val sl = lum(sclera)
        if (sl < 110f) return          // (ojo todo oscuro: no hay blanco donde mover el iris)
        fun far(c: Int): Boolean {
            val dr = Color.red(c) - Color.red(sclera); val dg = Color.green(c) - Color.green(sclera); val db = Color.blue(c) - Color.blue(sclera)
            return lum(c) < sl * 0.7f || (dr * dr + dg * dg + db * db) > 80 * 80
        }
        val mask = BooleanArray(bw * bh)
        var n = 0; var sx = 0f; var sy = 0f; var ix0 = bw; var ix1 = -1; var iy0 = bh; var iy1 = -1
        for (y in 0 until bh) for (x in 0 until bw) {
            val c = px[y * bw + x]
            if (Color.alpha(c) > 200 && inside(x, y, 0.08f) && far(c)) {
                mask[y * bw + x] = true; n++; sx += x; sy += y
                ix0 = min(ix0, x); ix1 = max(ix1, x); iy0 = min(iy0, y); iy1 = max(iy1, y)
            }
        }
        // 🧹 Limpieza: el trazo del borde del ojo (sobre todo en ojos inclinados, como los de Vegeta) dejaba franjas
        //    finitas a lo largo del borde que se unían al iris. Se «adelgaza» todo (las franjas finas desaparecen y el
        //    iris, que es grueso, queda), se toma el pedazo más grande (el iris) y se le devuelve su tamaño.
        val rawMask = mask.copyOf()
        run {
            val hs = FloatArray(cols) { es.bot[it] - es.top[it] }.sorted()
            val r = max(1, kotlin.math.round(hs[cols / 2] * 0.1f).toInt())
            // suma acumulada para contar rápido cuántos píxeles marcados hay en un cuadrado
            fun integral(m: BooleanArray): IntArray {
                val ii = IntArray((bw + 1) * (bh + 1))
                for (y in 0 until bh) { var row = 0
                    for (x in 0 until bw) { if (m[y * bw + x]) row++; ii[(y + 1) * (bw + 1) + x + 1] = ii[y * (bw + 1) + x + 1] + row } }
                return ii
            }
            fun boxSum(ii: IntArray, x: Int, y: Int, rr: Int): Int {
                val ax = max(0, x - rr); val ay = max(0, y - rr); val bx = min(bw, x + rr + 1); val by = min(bh, y + rr + 1)
                return ii[by * (bw + 1) + bx] - ii[ay * (bw + 1) + bx] - ii[by * (bw + 1) + ax] + ii[ay * (bw + 1) + ax]
            }
            val im = integral(mask)
            val full = (2 * r + 1) * (2 * r + 1)
            val ero = BooleanArray(bw * bh) { i -> mask[i] && boxSum(im, i % bw, i / bw, r) == full }
            // el pedazo más grande que quedó
            val lab = IntArray(bw * bh); var best = 0; var bestN = 0; var cur = 0
            val stack = IntArray(bw * bh)
            for (i0 in 0 until bw * bh) if (ero[i0] && lab[i0] == 0) {
                cur++; var sp = 0; stack[sp++] = i0; lab[i0] = cur; var cnt = 0
                while (sp > 0) {
                    val i = stack[--sp]; cnt++
                    val x = i % bw; val y = i / bw
                    if (x > 0 && ero[i - 1] && lab[i - 1] == 0) { lab[i - 1] = cur; stack[sp++] = i - 1 }
                    if (x < bw - 1 && ero[i + 1] && lab[i + 1] == 0) { lab[i + 1] = cur; stack[sp++] = i + 1 }
                    if (y > 0 && ero[i - bw] && lab[i - bw] == 0) { lab[i - bw] = cur; stack[sp++] = i - bw }
                    if (y < bh - 1 && ero[i + bw] && lab[i + bw] == 0) { lab[i + bw] = cur; stack[sp++] = i + bw }
                }
                if (cnt > bestN) { bestN = cnt; best = cur }
            }
            if (best == 0) { n = 0; return@run }
            val comp = BooleanArray(bw * bh) { lab[it] == best }
            val ic = integral(comp)
            n = 0; sx = 0f; sy = 0f; ix0 = bw; ix1 = -1; iy0 = bh; iy1 = -1
            for (i in 0 until bw * bh) {
                val keep = mask[i] && boxSum(ic, i % bw, i / bw, r + 1) > 0
                mask[i] = keep
                if (keep) { val x = i % bw; val y = i / bw; n++; sx += x; sy += y
                    ix0 = min(ix0, x); ix1 = max(ix1, x); iy0 = min(iy0, y); iy1 = max(iy1, y) }
            }
        }
        // 👁️ Ojos de anime distintos: si no quedó un iris razonable (por ejemplo una PUPILA CHIQUITA, un puntito negro
        //    en el ojo blanco, que el adelgazado borra), se busca entre los pedazos originales el más «redondito» y
        //    bien adentro del ojo (lejos del borde), que no sea tan ancho como el ojo.
        if (n < 4 || (ix1 - ix0 + 1) > (x1 - x0) * 0.62f) {
            val lab = IntArray(bw * bh); var cur = 0
            val stack = IntArray(bw * bh)
            var bestScore = 0f; var best = 0
            for (i0 in 0 until bw * bh) if (rawMask[i0] && lab[i0] == 0) {
                cur++; var sp = 0; stack[sp++] = i0; lab[i0] = cur
                var cnt = 0; var deep = 0; var cx0 = bw; var cx1 = -1; var cy0 = bh; var cy1 = -1
                while (sp > 0) {
                    val i = stack[--sp]; cnt++
                    val x = i % bw; val y = i / bw
                    if (inside(x, y, 0.2f)) deep++
                    cx0 = min(cx0, x); cx1 = max(cx1, x); cy0 = min(cy0, y); cy1 = max(cy1, y)
                    if (x > 0 && rawMask[i - 1] && lab[i - 1] == 0) { lab[i - 1] = cur; stack[sp++] = i - 1 }
                    if (x < bw - 1 && rawMask[i + 1] && lab[i + 1] == 0) { lab[i + 1] = cur; stack[sp++] = i + 1 }
                    if (y > 0 && rawMask[i - bw] && lab[i - bw] == 0) { lab[i - bw] = cur; stack[sp++] = i - bw }
                    if (y < bh - 1 && rawMask[i + bw] && lab[i + bw] == 0) { lab[i + bw] = cur; stack[sp++] = i + bw }
                }
                val cw = cx1 - cx0 + 1; val chh = cy1 - cy0 + 1
                val deepFrac = deep.toFloat() / cnt
                if (cnt < 3 || cw > (x1 - x0) * 0.5f || deepFrac < 0.5f) continue
                val compact = cnt.toFloat() / (cw * chh)
                val score = cnt * deepFrac * compact
                if (score > bestScore) { bestScore = score; best = cur }
            }
            if (best == 0) return
            n = 0; sx = 0f; sy = 0f; ix0 = bw; ix1 = -1; iy0 = bh; iy1 = -1
            for (i in 0 until bw * bh) {
                val keep = lab[i] == best
                mask[i] = keep
                if (keep) { val x = i % bw; val y = i / bw; n++; sx += x; sy += y
                    ix0 = min(ix0, x); ix1 = max(ix1, x); iy0 = min(iy0, y); iy1 = max(iy1, y) }
            }
        }
        // (muy poco = no hay iris; casi todo = el ojo no tiene blanco)
        if (n < 3 || n > ins.size * 0.85f) return
        // (un «iris» casi tan ancho como el ojo es el trazo del borde, no el iris: no se mueve)
        if ((ix1 - ix0 + 1) > (x1 - x0) * 0.62f) return
        // un borde de 1 píxel alrededor del iris también se mueve (para que no quede un halo)
        val grown = mask.copyOf()
        for (y in 0 until bh) for (x in 0 until bw) if (mask[y * bw + x]) {
            for (dy in -1..1) for (dx in -1..1) {
                val xx = x + dx; val yy = y + dy
                if (xx in 0 until bw && yy in 0 until bh && inside(xx, yy, 0.08f)) grown[yy * bw + xx] = true
            }
        }
        // 👁️ IRIS PEGADO ARRIBA (medio iris tapado por el párpado, como Vegeta): se completa la parte escondida (como
        //    un espejo de lo que se ve), así al moverse el ojo aparece ENTERO; y al volver a su lugar esa parte queda otra
        //    vez tapada por el párpado y se ve como al inicio, a la mitad.
        var extra = 0
        var colTop = IntArray(0); var colBot = IntArray(0)
        run {
            colTop = IntArray(bw) { -1 }; colBot = IntArray(bw) { -1 }
            var cut = 0; var withIris = 0
            for (x in 0 until bw) {
                var t = -1; var b = -1
                for (y in 0 until bh) if (mask[y * bw + x]) { if (t < 0) t = y; b = y }
                if (t < 0) continue
                colTop[x] = t; colBot[x] = b; withIris++
                // ¿lo de arriba del iris toca el borde de arriba del ojo en esta columna?
                val fx = (bx0 + x + 0.5f - x0) / (x1 - x0) * cols - 0.5f
                val q = fx.toInt().coerceIn(0, cols - 1)
                val edge = es.top[q] + (es.bot[q] - es.top[q]) * 0.14f
                if (by0 + t + 0.5f <= edge) cut++
            }
            if (withIris >= 2 && cut * 2 >= withIris) {
                for (x in 0 until bw) if (colTop[x] >= 0) extra = max(extra, colBot[x] - colTop[x] + 1)
            } else extra = 0
        }
        val fh = bh + extra
        val irisPx = IntArray(bw * fh); val holePx = IntArray(bw * bh)
        for (i in 0 until bw * bh) if (grown[i]) { irisPx[i + extra * bw] = px[i] or (0xFF shl 24); holePx[i] = sclera or (0xFF shl 24) }
        if (extra > 0) {
            // espejo hacia arriba de cada columna: lo que se ve del iris se refleja sobre su borde de arriba
            for (x in 0 until bw) {
                val t = colTop[x]; val b = colBot[x]
                if (t < 0) continue
                for (k in 1..(b - t + 1)) {
                    val src = t + k - 1; val dst = t - k + extra
                    if (dst < 0 || src > b) break
                    if (mask[src * bw + x]) irisPx[dst * bw + x] = px[src * bw + x] or (0xFF shl 24)
                }
            }
            es.clipTop = 0.12f    // (el párpado tapa un poquito más: al quedar quieto se ve igual que antes)
        }
        es.iris = android.graphics.Bitmap.createBitmap(irisPx, bw, fh, android.graphics.Bitmap.Config.ARGB_8888)
        es.hole = android.graphics.Bitmap.createBitmap(holePx, bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
        es.irisX = bx0.toFloat(); es.irisY = by0.toFloat()
        es.irisDy = -extra.toFloat()
        // línea del medio del ojo: recta que mejor pasa por el centro de cada columna
        run {
            var sxx = 0.0; var sx1 = 0.0; var sy1 = 0.0; var sxy = 0.0
            for (q in 0 until cols) {
                val xq = es.xs[q].toDouble(); val yq = ((es.top[q] + es.bot[q]) / 2f).toDouble()
                sx1 += xq; sy1 += yq; sxx += xq * xq; sxy += xq * yq
            }
            val den = cols * sxx - sx1 * sx1
            es.slope = if (den > 1e-6) ((cols * sxy - sx1 * sy1) / den).toFloat().coerceIn(-1.5f, 1.5f) else 0f
        }
        // cuánto se puede mover: lo que queda de blanco a cada lado (sin pasarse del ojo)
        val ew = x1 - x0; val iw = (ix1 - ix0 + 1).toFloat(); val ih = (iy1 - iy0 + 1).toFloat()
        es.moveX = ((ew - iw) * 0.5f).coerceIn(0f, ew * 0.3f)
        es.moveY = ((ty1 - ty0 - ih) * 0.45f).coerceIn(0f, (ty1 - ty0) * 0.22f)
    }

    /**
     * 🧑 (23-nov-2026) PERSONA REAL: arma el IRIS que se mueve y el ojo SIN iris.
     *  • Busca el iris EXACTO: el círculo cuyo borde (la aureola) separa mejor el iris del blanco del ojo.
     *  • El iris: ese círculo de la foto con toda su aureola, con el borde suave.
     *  • El ojo sin iris: donde estaba el iris se pone el BLANCO DEL OJO de verdad, fila por fila, tomado de los dos lados
     *    del iris en esa misma fila (así tiene sus sombras y su tono). Nada de mancha gris.
     * Se llama una sola vez por ojo. Si no se puede, el ojo queda como estaba.
     */
    fun buildRealIris(bmp: android.graphics.Bitmap, es: EyeShape) {
        if (es.realTried) return
        es.realTried = true
        runCatching {
            if (bmp.isRecycled) return
            val cols = es.xs.size
            if (cols < 3) return
            var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var ty0 = Float.MAX_VALUE; var ty1 = -Float.MAX_VALUE
            for (q in 0 until cols) { x0 = min(x0, es.xs[q]); x1 = max(x1, es.xs[q]); ty0 = min(ty0, es.top[q]); ty1 = max(ty1, es.bot[q]) }
            val ew = x1 - x0; val eh = ty1 - ty0
            if (ew < 8f || eh < 3f) return
            val rMin = ew * 0.15f; val rMax = ew * 0.27f   // (un iris humano mide entre el 30% y el 54% del ancho del ojo)
            val mg = rMax * 1.5f + 2f
            val rx0 = (x0 - mg).toInt().coerceIn(0, bmp.width - 1)
            val rx1 = kotlin.math.ceil(x1 + mg).toInt().coerceIn(0, bmp.width - 1)
            val ry0 = (ty0 - mg).toInt().coerceIn(0, bmp.height - 1)
            val ry1 = kotlin.math.ceil(ty1 + mg).toInt().coerceIn(0, bmp.height - 1)
            val bw = rx1 - rx0 + 1; val bh = ry1 - ry0 + 1
            if (bw < 6 || bh < 4) return
            val px = IntArray(bw * bh); bmp.getPixels(px, 0, bw, rx0, ry0, bw, bh)
            // ¿(x, y) de la imagen está dentro del ojo? (margin = parte del alto que se deja en el borde)
            fun colOf(x: Float): Int = ((x - x0) / ew * cols - 0.5f).toInt().coerceIn(0, cols - 1)
            fun inside(x: Float, y: Float, margin: Float): Boolean {
                if (x < x0 || x > x1) return false
                val q = colOf(x); val m = (es.bot[q] - es.top[q]) * margin
                return y > es.top[q] + m && y < es.bot[q] - m
            }
            fun at(x: Int, y: Int): Int = px[(y - ry0).coerceIn(0, bh - 1) * bw + (x - rx0).coerceIn(0, bw - 1)]
            fun lumAt(x: Float, y: Float): Float = lum(at(x.toInt(), y.toInt()))
            // (dentro del ojo, y abajo un poquito más allá del borde: junto al párpado de abajo quedaban pedacitos del iris)
            fun insideLow(x: Float, y: Float): Boolean {
                if (x < x0 || x > x1) return false
                val q = colOf(x)
                return y > es.top[q] && y < es.bot[q] + (es.bot[q] - es.top[q]) * 0.1f
            }
            // el blanco del ojo en general (por si en alguna fila no hay de dónde tomarlo): entre lo de MENOS color
            // (no piel ni lagrimal) lo más claro
            val insPx = ArrayList<Int>()
            for (y in ry0..ry1) for (x in rx0..rx1) if (inside(x + 0.5f, y + 0.5f, 0.1f)) insPx += at(x, y)
            if (insPx.size < 12) return
            fun chromaOf(cc: Int): Int = max(Color.red(cc), max(Color.green(cc), Color.blue(cc))) - min(Color.red(cc), min(Color.green(cc), Color.blue(cc)))
            val chs = insPx.map { chromaOf(it) }.sorted()
            val chT = chs[(chs.size * 0.4f).toInt().coerceAtMost(chs.size - 1)]
            val lowC = insPx.filter { chromaOf(it) <= chT }.ifEmpty { insPx }
            val sortedW = lowC.sortedBy { lum(it) }
            val sclera = sortedW[(sortedW.size * 0.85f).toInt().coerceAtMost(sortedW.size - 1)]
            val scleraL = lum(sclera)
            if (scleraL < 80f) return   // (ojo muy oscuro: no hay blanco)
            // 🔎 EL IRIS EXACTO: el círculo cuyo BORDE (la aureola) separa mejor lo oscuro de adentro de lo blanco de afuera.
            //    Se mira solo el borde de los lados (arriba y abajo lo tapan los párpados). Así el círculo calza con el iris
            //    de verdad: al moverse se ve COMPLETO, con toda su aureola, y no queda ningún pedazo atrás.
            val angC = FloatArray(42); val angS = FloatArray(42)
            run {
                var k = 0
                for (side in 0..1) for (a in -70..70 step 7) {
                    val rad = Math.toRadians((a + side * 180).toDouble())
                    angC[k] = kotlin.math.cos(rad).toFloat(); angS[k] = kotlin.math.sin(rad).toFloat(); k++
                }
            }
            val st = max(1f, (ew / 60f).toInt().toFloat())
            var best = -1e9f; var bcx = (x0 + x1) / 2f; var bcy = (ty0 + ty1) / 2f; var r = ew * 0.215f
            var cx = x0 + ew * 0.2f
            while (cx <= x1 - ew * 0.2f) {
                val q = colOf(cx); val mid = (es.top[q] + es.bot[q]) / 2f
                var cy = mid - eh * 0.2f
                while (cy <= mid + eh * 0.2f) {
                    var rr = rMin
                    while (rr <= rMax) {
                        var s = 0f; var n = 0
                        for (k in 0 until 42) {
                            val xo = cx + angC[k] * rr * 1.1f; val yo = cy + angS[k] * rr * 1.1f
                            val xi = cx + angC[k] * rr * 0.9f; val yi = cy + angS[k] * rr * 0.9f
                            if (inside(xo, yo, 0.05f) && inside(xi, yi, 0.05f)) { s += lumAt(xo, yo) - lumAt(xi, yi); n++ }
                        }
                        if (n >= 8) { val sc = s / n; if (sc > best) { best = sc; bcx = cx; bcy = cy; r = rr } }
                        rr += st
                    }
                    cy += st
                }
                cx += st
            }
            if (best <= 0f) return   // (no se encontró un iris claro: el ojo queda como estaba)
            val rH = r * 1.22f        // (el hueco: el iris con toda su aureola, sin dejar pedacitos de ella atrás)
            // ⚪ el blanco del ojo de cada fila, JUSTO afuera del hueco, a cada lado (lo claro, sin pestañas), suavizado
            //    con las filas vecinas: el relleno calza con el blanco de al lado, sin rayas ni bordes
            val rawL = arrayOfNulls<Int>(bh); val rawR = arrayOfNulls<Int>(bh)
            for (y in 0 until bh) {
                val iy = ry0 + y + 0.5f; val dy = iy - bcy
                if (abs(dy) >= rH) continue
                val half = kotlin.math.sqrt(rH * rH - dy * dy)
                for (side in intArrayOf(-1, 1)) {
                    val vals = ArrayList<Int>()
                    for (k in 2..7) {
                        val sx = bcx + side * (half + k)
                        if (inside(sx, iy, 0f)) { val cc = at(sx.toInt(), ry0 + y); if (lum(cc) >= scleraL * 0.5f) vals += cc }
                    }
                    if (vals.isNotEmpty()) {
                        val v = vals.sortedBy { lum(it) }[vals.size * 2 / 3]
                        if (side < 0) rawL[y] = v else rawR[y] = v
                    }
                }
            }
            fun smooth(raw: Array<Int?>): IntArray? {
                val out = IntArray(bh); val has = BooleanArray(bh)
                for (y in 0 until bh) {
                    var sr = 0; var sg = 0; var sb = 0; var n = 0
                    for (yy in (y - 4)..(y + 4)) {
                        val cc = raw.getOrNull(yy) ?: continue
                        sr += Color.red(cc); sg += Color.green(cc); sb += Color.blue(cc); n++
                    }
                    if (n > 0) { out[y] = Color.rgb(sr / n, sg / n, sb / n); has[y] = true }
                }
                if (has.none { it }) return null
                for (y in 0 until bh) if (!has[y]) {   // (filas sin muestra: la fila con muestra más cercana)
                    var dBest = Int.MAX_VALUE
                    for (yy in 0 until bh) if (has[yy] && abs(yy - y) < dBest) { dBest = abs(yy - y); out[y] = out[yy] }
                }
                return out
            }
            val sLeft = smooth(rawL); val sRight = smooth(rawR)
            val base = px.copyOf()
            val iris = IntArray(bw * bh)
            for (y in 0 until bh) {
                val iy = ry0 + y + 0.5f; val dy = iy - bcy
                val sl = sLeft?.get(y); val sr = sRight?.get(y)
                val half = kotlin.math.sqrt(max(rH * rH - dy * dy, 0f))
                val xl = bcx - half; val xr = bcx + half
                for (x in 0 until bw) {
                    val ix = rx0 + x + 0.5f
                    val dd = kotlin.math.sqrt((ix - bcx) * (ix - bcx) + dy * dy)
                    val i = y * bw + x
                    val c0 = px[i]
                    // el ojo sin iris: el blanco del ojo en su lugar (dentro del ojo y, abajo, un poquito más allá de su
                    // borde, para que no quede ningún pedacito del iris viejo junto al párpado de abajo)
                    val fillHere = dd < rH && insideLow(ix, iy)
                    // el iris que se mueve: el iris con su aureola y un borde suave; cubre TODO lo que se cambió por blanco
                    // (así, mirando al frente, el ojo queda igual a la foto)
                    if ((dd < rH + r * 0.1f && inside(ix, iy, -0.04f)) || fillHere) {
                        val a = if (fillHere) 1f else ((rH + r * 0.1f - dd) / (r * 0.1f)).coerceIn(0f, 1f)
                        iris[i] = Color.argb((a * 255).toInt(), Color.red(c0), Color.green(c0), Color.blue(c0))
                    }
                    if (fillHere) {
                        val fillC = when {
                            sl != null && sr != null -> {
                                val t = ((ix - xl) / max(xr - xl, 1f)).coerceIn(0f, 1f)
                                Color.rgb((Color.red(sl) + (Color.red(sr) - Color.red(sl)) * t).toInt(),
                                    (Color.green(sl) + (Color.green(sr) - Color.green(sl)) * t).toInt(),
                                    (Color.blue(sl) + (Color.blue(sr) - Color.blue(sl)) * t).toInt())
                            }
                            sl != null -> sl
                            sr != null -> sr
                            else -> sclera
                        }
                        val w = ((rH - dd) / (r * 0.1f)).coerceIn(0f, 1f)
                        base[i] = Color.rgb((Color.red(c0) + (Color.red(fillC) - Color.red(c0)) * w).toInt(),
                            (Color.green(c0) + (Color.green(fillC) - Color.green(c0)) * w).toInt(),
                            (Color.blue(c0) + (Color.blue(fillC) - Color.blue(c0)) * w).toInt())
                    }
                }
            }
            es.realCx = bcx; es.realCy = bcy
            es.realBase = android.graphics.Bitmap.createBitmap(base, bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
            es.realIris = android.graphics.Bitmap.createBitmap(iris, bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
            es.realX = rx0.toFloat(); es.realY = ry0.toFloat(); es.realR = r
        }
    }

    /** 🖌️ (25-dic-2026, entrega 823) NECK_ANIME: los músculos del cuello con estilo de dibujo en los avatares de anime. false: como en la 822. */
    private const val NECK_ANIME = true

    /** 🦒 (entrega 822) Arma el relieve de los dos cordones del cuello (una vez por avatar). Sin cuello a la vista: queda en null. */
    private fun buildNeck(f: Face) {
        val bmp = f.bitmap; if (!f.cutout || bmp.isRecycled) return
        val p = f.points; val w = bmp.width; val h = bmp.height
        val ex = (p[0] + p[2]) / 2f * w; val mx = p[4] * w; val my = p[5] * h
        val d = kotlin.math.hypot((p[2] - p[0]) * w, (p[3] - p[1]) * h)
        val px = { x: Int, y: Int, ww: Int, hh: Int -> IntArray(ww * hh).also { bmp.getPixels(it, 0, ww, x, y, ww, hh) } }
        // 🖌️ (entrega 823) si es un DIBUJO (anime, cómic), los músculos van con su estilo: línea y sombra plana. Si no, como siempre.
        val drawn = if (NECK_ANIME && !f.real) runCatching { NeckRelief.buildDrawn(w, h, (ex + mx) / 2f, (p[1] + p[3]) / 2f * h, my, d, px) }.getOrNull() else null
        val o = drawn ?: NeckRelief.build(w, h, (ex + mx) / 2f, my, d, f.real, px) ?: return
        putNeck(f, o)
    }
    private fun putNeck(f: Face, o: NeckRelief.Out) {
        val cfg = android.graphics.Bitmap.Config.ARGB_8888
        for (s in 0..1) {
            f.neckFlat[s] = android.graphics.Bitmap.createBitmap(o.flat[s], o.w, o.h, cfg)
            f.neckRise[s] = android.graphics.Bitmap.createBitmap(o.rise[s], o.w, o.h, cfg)
        }
        f.neck = o
    }

    /** 🤨 (entrega 824) Busca las cejas (una vez por avatar). Si algo falla, quedan en null y se mueven como antes. */
    private fun buildBrows(f: Face) {
        val bmp = f.bitmap; if (bmp.isRecycled) return
        val p = f.points; val w = bmp.width; val h = bmp.height
        val ex = floatArrayOf(p[0] * w, p[2] * w); val ey = floatArrayOf(p[1] * h, p[3] * h)
        val d = kotlin.math.hypot(ex[1] - ex[0], ey[1] - ey[0]); if (d < 24f) return
        val cx = (ex[0] + ex[1]) / 2; val cy = (ey[0] + ey[1]) / 2
        // ↻ (entrega 828) ¿cabeza inclinada? (la línea de los ojos). Hasta 4 grados se toma como derecha.
        val ang = kotlin.math.atan2((ey[1] - ey[0]) * (if (ex[1] < ex[0]) -1f else 1f), abs(ex[1] - ex[0])); val lean = abs(ang) > 0.07f && abs(ang) < 1.2f
        val tc = if (lean) cos(ang) else 1f; val ts = if (lean) sin(ang) else 0f
        fun sx(x: Float, y: Float) = cx + (x - cx) * tc + (y - cy) * ts
        fun sy(x: Float, y: Float) = cy - (x - cx) * ts + (y - cy) * tc      // de la foto a la cara enderezada
        val exs = FloatArray(2) { if (lean) sx(ex[it], ey[it]) else ex[it] }; val eys = FloatArray(2) { if (lean) sy(ex[it], ey[it]) else ey[it] }
        // (el borde de arriba del ojo: el que marcaste)
        val lidTop = { e: Int, x: Float ->
            val es = f.eyes[e]; var y = Float.NaN
            if (es != null) for (q in 0 until es.xs.size - 1) {
                val xa = if (lean) sx(es.xs[q], es.top[q]) else es.xs[q]; val xb = if (lean) sx(es.xs[q + 1], es.top[q + 1]) else es.xs[q + 1]
                if (x >= xa && x <= xb) { val t = (x - xa) / max(xb - xa, 0.001f); val ya = if (lean) sy(es.xs[q], es.top[q]) else es.top[q]; val yb = if (lean) sy(es.xs[q + 1], es.top[q + 1]) else es.top[q + 1]; y = ya + (yb - ya) * t; break } }
            y }
        // los puntos de la imagen, vistos con la cara enderezada
        val area = if (!lean) null else { val r = (2.1f * d).toInt(); val ax = (cx.toInt() - r).coerceIn(0, w - 1); val ay = (cy.toInt() - r).coerceIn(0, h - 1); val aw = min(2 * r, w - ax); val ah = min(2 * r, h - ay)
            if (aw < 8 || ah < 8 || aw.toLong() * ah > 6_000_000L) return
            val a = IntArray(aw * ah); bmp.getPixels(a, 0, aw, ax, ay, aw, ah); intArrayOf(ax, ay, aw, ah) to a }
        val px = { x: Int, y: Int, ww: Int, hh: Int ->
            if (area == null) IntArray(ww * hh).also { bmp.getPixels(it, 0, ww, x, y, ww, hh) }
            else IntArray(ww * hh) { q -> val vx = x + q % ww - cx; val vy = y + q / ww - cy; val ix = (cx + vx * tc - vy * ts).toInt() - area.first[0]; val iy = (cy + vx * ts + vy * tc).toInt() - area.first[1]
                if (ix in 0 until area.first[2] && iy in 0 until area.first[3]) area.second[iy * area.first[2] + ix] else 0 } }
        val b = BrowLine.find(w, h, exs, eys, d, lidTop, px)
        for (q in b) { q.tc = tc; q.ts = ts; q.px = cx; q.py = cy }
        val more = abs(ts) * 1.25f
        val x0 = (cx - 1.25f * d).toInt().coerceIn(0, w - 1); val x1 = (cx + 1.25f * d).toInt().coerceIn(x0 + 1, w)
        val y0 = (cy - (0.95f + more) * d).toInt().coerceIn(0, h - 1); val y1 = (cy + (0.18f + more) * d).toInt().coerceIn(y0 + 1, h)
        if (x1 - x0 < 16 || y1 - y0 < 16) return
        putBrows(f, b, intArrayOf(x0, y0, x1 - x0, y1 - y0))
        if (!f.hidden[0] && !f.hidden[1]) runCatching {     // 😠 (entrega 826) · (entrega 828: de perfil, con un ojo saltado, no van)
            val o = FrownLines.build(w, h, b, 0.065f, if (lean) sy(p[4] * w, p[5] * h) else p[5] * h, px)
            if (o != null) putFrown(f, o)
        }
    }
    private fun putBrows(f: Face, b: Array<BrowLine.Brow>, box: IntArray) {
        f.browBmp = android.graphics.Bitmap.createBitmap(f.bitmap, box[0], box[1], box[2], box[3]); f.browX = box[0].toFloat(); f.browY = box[1].toFloat()
        f.browBox = box
        f.brows = b
    }
    private fun putFrown(f: Face, o: FrownLines.Out) {
        f.frownBmp = android.graphics.Bitmap.createBitmap(o.px, o.w, o.h, android.graphics.Bitmap.Config.ARGB_8888); f.frown = o
    }

    /** 🎨 (entrega 950) El color de la pestaña según el pelo que se ve en la foto. */
    private fun lashToneOf(f: Face): Int {
        val b = f.bitmap; val w = b.width; val h = b.height; val q = f.points; if (b.isRecycled || w < 20 || h < 20) return 0
        val m = (kotlin.math.hypot((q[2] - q[0]) * w, (q[3] - q[1]) * h) * 0.012f).toInt().coerceIn(1, 6); val n = 2 * m + 1; val px = IntArray(n * n)
        return HairTone.lash(HairTone.find(q[0] * w, q[1] * h, q[2] * w, q[3] * h, q[4] * w, q[5] * h) { x, y ->
            // (el promedio de un cuadradito: el pelo tiene hebras claras y oscuras)
            val x0 = x.toInt() - m; val y0 = y.toInt() - m
            if (x0 < 0 || y0 < 0 || x0 + n > w || y0 + n > h) 0 else { b.getPixels(px, 0, n, x0, y0, n, n); var a = 0; var r = 0; var g = 0; var u = 0
                for (c in px) { a += Color.alpha(c); r += Color.red(c); g += Color.green(c); u += Color.blue(c) }; val k = n * n; Color.argb(a / k, r / k, g / k, u / k) } })
    }

    /** 👁️ (entrega 800) Arma el iris completo del ojo (una sola vez por ojo). Si no se puede, [EyeShape.cut] queda en null. */
    internal fun buildCut(bmp: android.graphics.Bitmap, es: EyeShape, saved: EyeStore.Slot? = null) {
        if (es.cutTried) return
        es.cutTried = true
        if (saved != null && saved.cut == null) return      // 💾 (ya se sabe que en este ojo no se puede)
        runCatching {
            if (bmp.isRecycled) return
            val k = saved?.cut ?: IrisCut.build(bmp.width, bmp.height, es.xs, es.top, es.bot, es.skin, null, false, es.photo) { x, y, w, h ->
                IntArray(w * h).also { bmp.getPixels(it, 0, w, x, y, w, h) }
            } ?: return
            val cfg = android.graphics.Bitmap.Config.ARGB_8888
            es.cutFill = android.graphics.Bitmap.createBitmap(k.fill, k.w, k.h, cfg)
            es.cutIris = android.graphics.Bitmap.createBitmap(k.iris, k.w, k.h, cfg)
            es.cutMask = android.graphics.Bitmap.createBitmap(k.mask, k.w, k.h, cfg)
            es.cutShade = k.shade?.let { android.graphics.Bitmap.createBitmap(it, k.w, k.h, cfg) }
            es.cutGlow = k.glow?.let { android.graphics.Bitmap.createBitmap(it, k.w, k.h, cfg) }
            k.lid?.let {
                if (it.hasLash) {
                    es.lashBmp = android.graphics.Bitmap.createBitmap(it.lash, k.w, k.h, cfg)
                    es.lidSkinBmp = android.graphics.Bitmap.createBitmap(it.skin, k.w, k.h, cfg)
                }
                es.lidPlainBmp = android.graphics.Bitmap.createBitmap(it.plain, k.w, k.h, cfg)
                it.fold?.let { d ->
                    es.foldSmooth = android.graphics.Bitmap.createBitmap(d.smooth, k.w, d.smoothH, cfg)
                    d.low?.let { t -> es.foldLow = android.graphics.Bitmap.createBitmap(t, k.w, d.lowH, cfg) }
                    d.hair?.let { t -> es.foldHair = android.graphics.Bitmap.createBitmap(t, k.w, k.h, cfg) }
                    d.tips?.let { t -> es.foldTips = android.graphics.Bitmap.createBitmap(t.px, t.w, t.h, cfg); es.foldRim = android.graphics.Bitmap.createBitmap(t.rim, t.w, t.h, cfg) }
                    d.cap?.let { t -> es.foldCap = android.graphics.Bitmap.createBitmap(t, k.w, d.capH, cfg) }
                    d.veil?.let { t -> es.foldVeil = android.graphics.Bitmap.createBitmap(t, k.w, d.capH, cfg) }
                    es.foldOwn = android.graphics.Bitmap.createBitmap(d.own, k.w, d.ownH, cfg)
                }
            }
            es.cut = k
        }
    }

    /**
     * 👁️ (23-nov-2026) PERSONA REAL: el color del PÁRPADO para el parpadeo. Se mira la piel de ALREDEDOR del ojo (entre el
     * ojo y la ceja, y debajo del ojo), se dejan solo los puntos con color de piel (nada de ceja, pestañas ni el blanco
     * del ojo) y se toma la parte CLARA (sin sombras): así el párpado cerrado tiene el mismo tono que la piel que lo rodea,
     * sea cual sea la piel de la persona. Una vez por ojo.
     */
    fun findLidSource(bmp: android.graphics.Bitmap, es: EyeShape) {
        if (es.lidTried) return
        es.lidTried = true
        runCatching {
            if (bmp.isRecycled) return
            val cols = es.xs.size
            if (cols < 3) return
            var x0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var minTop = Float.MAX_VALUE; var maxBot = -Float.MAX_VALUE; var eh = 1f
            for (q in 0 until cols) {
                x0 = min(x0, es.xs[q]); x1 = max(x1, es.xs[q]); minTop = min(minTop, es.top[q]); maxBot = max(maxBot, es.bot[q])
                eh = max(eh, es.bot[q] - es.top[q])
            }
            val hsv = FloatArray(3)
            val ring = ArrayList<Int>()
            val step = max(1, ((x1 - x0) / 60f).toInt())
            fun take(ya: Float, yb: Float) {
                var y = ya.toInt().coerceIn(0, bmp.height - 1)
                val yEnd = yb.toInt().coerceIn(0, bmp.height - 1)
                while (y <= yEnd) {
                    var x = x0.toInt().coerceIn(0, bmp.width - 1)
                    val xEnd = x1.toInt().coerceIn(0, bmp.width - 1)
                    while (x <= xEnd) {
                        val p = bmp.getPixel(x, y)
                        if (Color.alpha(p) > 128) {
                            Color.colorToHSV(p, hsv)
                            if ((hsv[0] <= 50f || hsv[0] >= 330f) && hsv[1] in 0.04f..0.6f && hsv[2] >= 0.35f) ring += p
                        }
                        x += step
                    }
                    y += step
                }
            }
            take(minTop - eh * 0.9f, minTop - eh * 0.1f)   // (entre el ojo y la ceja)
            take(maxBot + eh * 0.1f, maxBot + eh * 0.7f)   // (debajo del ojo)
            if (ring.size < 12) return
            val sorted = ring.sortedBy { lum(it) }
            val from = (sorted.size * 0.8f).toInt(); val to = (sorted.size * 0.97f).toInt().coerceAtLeast(from + 1).coerceAtMost(sorted.size)
            var r = 0; var g = 0; var b = 0
            for (k in from until to) { r += Color.red(sorted[k]); g += Color.green(sorted[k]); b += Color.blue(sorted[k]) }
            val m = to - from
            es.lidColor = Color.rgb(r / m, g / m, b / m)
            es.lidOk = true
        }
    }

    class Face internal constructor(val bitmap: android.graphics.Bitmap, val points: FloatArray, val cutout: Boolean = false, shapes: String? = null,
               /** 🧑 (22-nov-2026) foto de una PERSONA REAL (no anime): sin aura, sin cabello que flamea y ojos que miran sin cortar el iris */
               val real: Boolean = false,
               /** 💾 (entrega 835) lo que ya se midió de esta cara la vez anterior (null = se mide ahora) */
               kept: EyeStore.Keep? = null) {
        /** ✏️ Ojos dibujados (null = marcado con un toque) y boca dibujada. */
        val eyes = arrayOfNulls<EyeShape>(2)
        /** 👀 Ojos marcados con un TOQUE: solo su iris (para moverlo); el parpadeo sigue como antes. */
        val tapEyes = arrayOfNulls<EyeShape>(2)
        var mouthLine: MouthLine? = null
        // 🦒 (entrega 822) los dos cordones del cuello (ver NeckRelief): 0 = izquierda de la pantalla, 1 = derecha
        @Volatile internal var neck: NeckRelief.Out? = null
        val neckRise = arrayOfNulls<android.graphics.Bitmap>(2)
        val neckFlat = arrayOfNulls<android.graphics.Bitmap>(2)
        // 🤨 (entrega 824) dónde está cada ceja (ver BrowLine) y el pedazo de la imagen que las contiene, para moverlas con más detalle
        @Volatile internal var brows: Array<BrowLine.Brow>? = null
        var browBmp: android.graphics.Bitmap? = null; var browX = 0f; var browY = 0f
        var browBox: IntArray? = null      // (entrega 835: qué pedazo es)
        // 😠 (entrega 826) las tres arruguitas del enojo (ver FrownLines)
        @Volatile internal var frown: FrownLines.Out? = null; var frownBmp: android.graphics.Bitmap? = null
        /** 🎨 (entrega 950) el color de la pestaña según el pelo de la persona (0 = el que tiene en la foto). Ver [HairTone]. */
        @Volatile var lashTone = 0
        /** (entrega 829) cuántos análisis siguen leyendo la imagen en segundo plano (mientras haya, no se suelta a la fuerza). */
        val busy = java.util.concurrent.atomic.AtomicInteger(0)
        /** 🧊 (2-dic-2026) Relieve 3D: grilla [com.paulrj.cumulusia.ai.AvatarDepth.GRID]² de 0 (lejos) a 1 (cerca), o null.
         *  [depthRef] = la profundidad de la cara (el plano que no se mueve al girar). [path] = de qué archivo es. */
        @Volatile var depth: FloatArray? = null
        @Volatile var depthRef = 0.5f
        @Volatile var path: String? = null
        fun applyDepth(g: FloatArray?) {
            if (g == null) { depth = null; return }
            val n = com.paulrj.cumulusia.ai.AvatarDepth.GRID
            // (el plano de referencia: la profundidad promedio alrededor de los ojos y la boca)
            var sum = 0f; var cnt = 0
            for (k in 0..2) {
                val gx = (points[k * 2] * n).toInt().coerceIn(0, n - 1); val gy = (points[k * 2 + 1] * n).toInt().coerceIn(0, n - 1)
                sum += g[gy * n + gx]; cnt++
            }
            depthRef = if (cnt > 0) sum / cnt else 0.5f
            depth = g
        }
        /** ⏭️ (1-dic-2026) Partes SALTADAS al marcar (ojo izq., ojo der., boca): el personaje no las tiene (casco, bozal…)
         *  y el avatar no las anima. Vienen en las formas como «skip=0,2». */
        val hidden = BooleanArray(3).also { h ->
            shapes?.split(';')?.firstOrNull { it.startsWith("skip=") }?.substringAfter('=')?.split(',')
                ?.mapNotNull { it.trim().toIntOrNull() }?.forEach { if (it in 0..2) h[it] = true }
        }
        // color de la piel bajo cada ojo (para dibujar el párpado al parpadear)
        val lidColor = IntArray(2)
        /** 🎨 El color que más destaca del personaje (cabello o ropa): lo toman los puntitos del fondo. */
        val dotColor: Int = kept?.dot ?: runCatching { standoutColor(bitmap, points) }.getOrDefault(Color.rgb(70, 150, 255))
        init {
            val w = bitmap.width; val h = bitmap.height
            val d = kotlin.math.hypot((points[2] - points[0]) * w, (points[3] - points[1]) * h)
            for (k in 0..1) {
                var r = 0; var g = 0; var b = 0; var n = 0
                val ex = points[k * 2] * w; val ey = points[k * 2 + 1] * h
                for (dx in -2..2) for (dyk in 0..2) {
                    val px = (ex + dx * d * 0.04f).toInt().coerceIn(0, w - 1)
                    val py = (ey + d * (0.24f + dyk * 0.04f)).toInt().coerceIn(0, h - 1)
                    val c = bitmap.getPixel(px, py)
                    r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++
                }
                lidColor[k] = Color.rgb(r / n, g / n, b / n)
            }
            // ✏️ formas dibujadas: «e1=x,y x,y…;e2=…;m=…»
            shapes?.split(';')?.forEach { part ->
                val kv = part.split('=', limit = 2)
                if (kv.size != 2) return@forEach
                val pts = parsePts(kv[1], w, h) ?: return@forEach
                when (kv[0]) {
                    "e1" -> eyes[0] = runCatching { buildEye(bitmap, pts, kept?.eyes?.get(0)) }.getOrNull()?.also { it.photo = real }
                    "e2" -> eyes[1] = runCatching { buildEye(bitmap, pts, kept?.eyes?.get(1)) }.getOrNull()?.also { it.photo = real }
                    "m" -> {
                        // de izquierda a derecha
                        val idx = (0 until pts.size / 2).sortedBy { pts[it * 2] }
                        mouthLine = MouthLine(FloatArray(pts.size) { i -> pts[idx[i / 2] * 2 + (i % 2)] })
                    }
                }
            }
            // 👀 ojos marcados con un toque: se busca el iris en un óvalo alrededor del punto
            for (k in 0..1) if (eyes[k] == null && !hidden[k] && (kept == null || kept.eyes[2 + k] != null)) runCatching {
                val ex = points[k * 2] * w; val ey = points[k * 2 + 1] * h
                val n = 24
                val poly = FloatArray(n * 2) { i ->
                    val a = (i / 2) * (2.0 * Math.PI / n)
                    if (i % 2 == 0) (ex + kotlin.math.cos(a) * d * 0.16).toFloat() else (ey + kotlin.math.sin(a) * d * 0.06).toFloat()
                }
                tapEyes[k] = buildEye(bitmap, poly, kept?.eyes?.get(2 + k))?.takeIf { it.iris != null }
            }
        }
    }
    @Volatile var face: Face? = null

    private const val PREFS = "CumulusAvatar"

    /** true mientras el avatar está en pantalla (solo entonces la imagen ocupa RAM). */
    @Volatile var active = false

    /** Lee la imagen guardada (si hay). Se llama cuando el avatar aparece en pantalla y al cambiar la imagen. */
    @Synchronized fun load(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val path = p.getString("avatar_image_path", null)
        val pts = p.getString("avatar_points", null)?.split(",")?.mapNotNull { it.toFloatOrNull() }
        if (path == null || pts == null || pts.size != 6) { face = null; loadFailed = path != null; return }
        val tm = AvatarTiming().also { timing = it }      // ⏱️ (entrega 834)
        val cut = p.getBoolean("avatar_cutout", false)
        val shapes = p.getString("avatar_shapes", null)
        val real = p.getStringSet("avatar_real_paths", null)?.contains(path) == true   // 🧑 ¿persona real?
        // 💾 (entrega 835) lo guardado de esta cara se va leyendo AL MISMO TIEMPO que la foto
        val file = if (FAST_LOAD && EYE_STORE) eyeFile(context, path, p.getString("avatar_points", null), "$shapes|$cut", real) else null
        var saved: List<EyeStore.Slot>? = null; var kept: EyeStore.Keep? = null
        val reader = if (file == null) null else Thread {
            tm.part("leer lo guardado") {
                saved = runCatching { if (file.isFile) EyeStore.fromBytes(file.readBytes()) else null }.getOrNull()
                if (FACE_STORE) kept = runCatching { faceFile(file).let { if (it.isFile) EyeStore.keepFromBytes(it.readBytes()) else null } }.getOrNull()
            }
        }.also { it.start() }
        val bmp = tm.part("leer la foto") { runCatching { android.graphics.BitmapFactory.decodeFile(path) }.getOrNull() }
        tm.size = if (bmp != null) "${bmp.width}×${bmp.height}" else "no se pudo leer"
        reader?.join()
        val keep = kept
        val newFace = if (bmp != null) tm.part(if (keep != null) "armar la cara (guardada)" else "MEDIR la cara") {
            (if (keep != null) runCatching { Face(bmp, pts.toFloatArray(), cut, shapes, real, keep) }.getOrNull() else null)
                ?: runCatching { Face(bmp, pts.toFloatArray(), cut, shapes, real) }.getOrNull()
        } else null
        tm.faceSaved = keep != null
        loadFailed = newFace == null   // (imagen dañada o borrada: se usa la cara de IA)
        // 🧊 (2-dic-2026) Relieve 3D: el guardado de este avatar; si no tiene y el interruptor está prendido, se calcula
        if (newFace != null) {
            newFace.path = path
            if (real && HairTone.ON) newFace.lashTone = tm.part("color del pelo") { runCatching { lashToneOf(newFace) }.getOrDefault(0) }   // 🎨 (entrega 950)
            // 🖼️ (entrega 807) imágenes grandes: nítidas al achicarse en pantalla, y los ojos se analizan AQUÍ (en segundo
            //    plano), para que el avatar no se trabe al aparecer
            if (FAST_LOAD) {
                // ⚡ (entrega 829) todo a la vez en vez de uno por uno, y el avatar aparece apenas están listos los OJOS; el cuello
                //    y las cejas (que solo se usan al girar o hacer gestos) terminan solos un instante después.
                runCatching { if (maxOf(newFace.bitmap.width, newFace.bitmap.height) > 1400) newFace.bitmap.setHasMipMap(true) }
                fun side(job: () -> Unit): Thread {
                    newFace.busy.incrementAndGet()
                    return Thread { try { job() } catch (e: Throwable) { android.util.Log.w("AvatarCustom", "análisis del avatar", e) } finally { newFace.busy.decrementAndGet() } }.also { it.start() }
                }
                // 💾 (entrega 834) ¿ya se analizaron los ojos de esta foto con estas líneas? Entonces solo se leen.
                val four = listOf(newFace.eyes[0], newFace.eyes[1], newFace.tapEyes[0], newFace.tapEyes[1])
                saved = saved?.takeIf { l -> l.size == 4 && l.indices.all { l[it].has == (four[it] != null) } }
                val ready = saved
                tm.eyesSaved = ready != null
                val eyesJobs = four.withIndex().mapNotNull { (i, es) -> if (es == null) null else side { tm.part(if (ready != null) "armar el ojo ${i + 1}" else "ANALIZAR el ojo ${i + 1}") { buildCut(newFace.bitmap, es, ready?.get(i)) } } }
                if (keep != null) {
                    // (el cuello, las cejas y las arruguitas ya medidos: solo se ponen en su lugar, junto con los ojos)
                    val j1 = side { tm.part("cuello, cejas y arruguitas (guardados)") {
                        keep.neck?.let { putNeck(newFace, it) }
                        val bx = keep.box; if (keep.brows != null && bx != null) { putBrows(newFace, keep.brows, bx); keep.frown?.let { putFrown(newFace, it) } }
                    } }
                    for (j in eyesJobs) j.join(); j1.join()
                } else {
                    val seen = if (file != null && FACE_STORE) runCatching { four.map { es -> es?.let { eyeKeep(it) } } }.getOrNull() else null      // (antes de que empiece a moverse)
                    val rest = listOf(side { tm.part("cuello") { buildNeck(newFace) } }, side { tm.part("cejas y arruguitas") { buildBrows(newFace) } })
                    for (j in eyesJobs) j.join()
                    if (file != null && seen != null) side {
                        for (j in rest) j.join()
                        if (!newFace.bitmap.isRecycled) tm.part("guardar la cara") {
                            saveBytes(faceFile(file), EyeStore.keepToBytes(EyeStore.Keep(newFace.dotColor, seen, newFace.neck, newFace.brows, newFace.browBox, newFace.frown)))
                        }
                    }
                }
                if (file != null && ready == null && !newFace.bitmap.isRecycled) side { tm.part("guardar los ojos") { saveEyes(file, four) } }
            } else {
            runCatching {
                if (maxOf(newFace.bitmap.width, newFace.bitmap.height) > 1400) newFace.bitmap.setHasMipMap(true)
                for (es in listOfNotNull(newFace.eyes[0], newFace.eyes[1], newFace.tapEyes[0], newFace.tapEyes[1])) buildCut(newFace.bitmap, es)
            }
            runCatching { buildNeck(newFace) }   // 🦒
            runCatching { buildBrows(newFace) }  // 🤨 (entrega 824)
            }
            newFace.applyDepth(com.paulrj.cumulusia.ai.AvatarDepth.load(path))
            if (newFace.depth == null && AvatarEffects.depth3d) requestDepth(context, path)
        }
        // (si el avatar se apagó mientras se leía, no se deja en RAM)
        if (!active) { newFace?.let { if (it.busy.get() == 0) it.bitmap.recycle() }; return }
        face = newFace
        tm.ready = android.os.SystemClock.uptimeMillis()
    }

    // 💾 (25-dic-2026, entrega 834) EYE_STORE: el análisis de los ojos se hace UNA vez por avatar y queda guardado en el teléfono. Si cambia
    //    la foto, las líneas o se instala otra versión de la app, se hace de nuevo solo. false: se analiza cada vez, como antes.
    private const val EYE_STORE = true

    /** El archivo donde va el análisis de ESTA foto con ESTAS líneas (el nombre cambia si algo de eso cambia). */
    private fun eyeFile(context: Context, path: String, pts: String?, shapes: String?, real: Boolean): java.io.File? = runCatching {
        val img = java.io.File(path)
        val app = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val key = listOf(path, img.length(), img.lastModified(), pts, shapes, real, app).joinToString("|")
        val name = java.security.MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
        java.io.File(java.io.File(context.filesDir, "avatar_eyes"), "$name.eyes")
    }.getOrNull()

    /** 💾 (25-dic-2026, entrega 835) FACE_STORE: además de los ojos, se guarda lo demás que se mide de la cara (colores, iris, cuello, cejas y
     *  arruguitas), para que el avatar esté listo antes que el chat. false: eso se mide en cada apertura, como en la 834. */
    private const val FACE_STORE = true
    private fun faceFile(eyes: java.io.File) = java.io.File(eyes.parentFile, eyes.name.removeSuffix(".eyes") + ".face")

    private fun eyeKeep(es: EyeShape): EyeStore.Eye {
        fun px(b: android.graphics.Bitmap?) = b?.let { q -> IntArray(q.width * q.height).also { q.getPixels(it, 0, q.width, 0, 0, q.width, q.height) } }
        val i = es.iris; val h = es.hole
        return EyeStore.Eye(es.skin, es.line, px(i), i?.width ?: 0, i?.height ?: 0, px(h), h?.width ?: 0, h?.height ?: 0,
            es.irisX, es.irisY, es.irisDy, es.slope, es.moveX, es.moveY, es.clipTop)
    }

    private fun saveEyes(file: java.io.File, eyes: List<EyeShape?>) = saveBytes(file, EyeStore.toBytes(eyes.map { EyeStore.Slot(it != null, it?.cut) }))

    private fun saveBytes(file: java.io.File, data: ByteArray) {
        val dir = file.parentFile ?: return; dir.mkdirs()
        val tmp = java.io.File(dir, file.name + ".tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(file)) { tmp.delete(); return }
        // (se guardan los 6 últimos avatares, con sus dos archivos: los demás se borran para no llenar la memoria)
        dir.listFiles()?.filter { !it.name.endsWith(".tmp") }?.groupBy { it.name.substringBeforeLast('.') }?.values
            ?.sortedByDescending { g -> g.maxOf { it.lastModified() } }?.drop(6)?.forEach { g -> g.forEach { it.delete() } }
    }

    /** ⏱️ (entrega 834) Cuánto tardó cada parte la última vez que se cargó el avatar (para «diagnóstico del avatar», en modo desarrollador). */
    class AvatarTiming {
        class Part(val name: String, val from: Long, val ms: Long)
        val start = android.os.SystemClock.uptimeMillis()
        val parts = java.util.concurrent.ConcurrentLinkedQueue<Part>()
        @Volatile var ready = 0L; @Volatile var drawn = 0L
        @Volatile var size = ""; @Volatile var eyesSaved = false; @Volatile var faceSaved = false
        inline fun <T> part(name: String, job: () -> T): T {
            val a = android.os.SystemClock.uptimeMillis()
            try { return job() } finally { parts.add(Part(name, a, android.os.SystemClock.uptimeMillis() - a)) }
        }
    }
    @Volatile var timing: AvatarTiming? = null

    // ⚡ (25-dic-2026, entrega 829) FAST_LOAD: el avatar aparece junto con el chat al abrir la app. Antes se empezaba a leer recién con el
    //    chat ya en pantalla, y se analizaba de a una cosa: quedaba más de un segundo vacío. false: como antes.
    private const val FAST_LOAD = true
    @Volatile private var preloaded = false

    /** ⚡ Se llama apenas se abre la app: va leyendo el avatar mientras se arma la pantalla (o mientras pones la huella). */
    @Synchronized fun preload(context: Context) {
        if (!FAST_LOAD || face != null) return
        if (context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("avatar_image_path", null) == null) return
        active = true
        load(context)
        preloaded = face != null
    }

    /** Al poner el avatar en pantalla: si ya se leyó al abrir la app, no se lee dos veces. */
    @Synchronized fun loadForScreen(context: Context) {
        val f = face; val ready = preloaded; preloaded = false
        if (ready && f != null && !f.bitmap.isRecycled &&
            f.path == context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("avatar_image_path", null)) {
            if (f.depth == null && AvatarEffects.depth3d) f.path?.let { requestDepth(context, it) }   // 🧊 (al abrir, el interruptor todavía no estaba leído)
            return
        }
        load(context)
    }

    /** 🧊 Avisa a la pantalla de chat del relieve (para mostrar «calculando…» / «listo en X s»). */
    @Volatile var onDepthStatus: ((String) -> Unit)? = null
    @Volatile private var depthBusy: String? = null

    /** 🧊 Calcula (en segundo plano) el relieve 3D del avatar [path] y se lo pone si sigue en pantalla. */
    fun requestDepth(context: Context, path: String) {
        if (depthBusy == path) return
        depthBusy = path
        val app = context.applicationContext
        Thread {
            try {
                val had = com.paulrj.cumulusia.ai.AvatarDepth.load(path) != null
                if (!had) onDepthStatus?.invoke("🧊 Calculando el relieve 3D del avatar…")
                val r = com.paulrj.cumulusia.ai.AvatarDepth.ensureFor(app, path) { msg -> onDepthStatus?.invoke(msg) }
                face?.takeIf { it.path == path }?.applyDepth(r?.grid)
                if (!had) onDepthStatus?.invoke(
                    if (r == null) "⚠️ No pude calcular el relieve 3D" +
                        com.paulrj.cumulusia.ai.AvatarDepth.lastError.takeIf { it.isNotEmpty() }?.let { " ($it)" }.orEmpty()
                    else "✅ Relieve 3D listo (la IA tardó %.1f s en la %s)".format(java.util.Locale.US, r.ms / 1000f, r.where))
            } finally { depthBusy = null }
        }.start()
    }

    /** true si la imagen guardada no se pudo leer (entonces se muestra la cara de IA por defecto). */
    @Volatile var loadFailed = false

    /**
     * ⏳ ¿Hay una imagen elegida que todavía se está leyendo? (al abrir la app tarda un instante)
     * Mientras tanto NO se muestra la cara de IA por defecto: antes aparecía un momento y al tiro cambiaba a tu imagen.
     */
    fun waitingForImage(context: Context): Boolean {
        if (face != null || loadFailed || !active) return false
        val path = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("avatar_image_path", null) ?: return false
        return java.io.File(path).exists()
    }

    /** 🧹 Suelta la imagen de la RAM (cuando el avatar se quita de la pantalla). */
    /** ⚡ (897) Igual que [unload], pero la pantalla no espera: si el avatar todavía se estaba cargando, se suelta apenas termine.
     *  (La foto se recicla en el hilo de la pantalla, para no quitársela a un cuadro que se está dibujando.) */
    fun unloadSoon(context: Context) {
        val app = context.applicationContext
        Thread {
            runCatching {
                val old = synchronized(this) {
                    val f = face
                    val now = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("avatar_image_path", null)
                    // (si mientras tanto lo volviste a prender, o elegiste otro avatar, no se toca)
                    if (f == null || (active && f.path == now)) null else { face = null; f }
                }
                if (old != null) android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (face !== old && old.busy.get() == 0) runCatching { old.bitmap.recycle() }
                }
            }.onFailure { android.util.Log.w("AvatarCustom", "soltar el avatar", it) }
        }.start()
    }

    @Synchronized fun unload() {
        val f = face ?: return
        face = null
        if (f.busy.get() == 0) runCatching { f.bitmap.recycle() }   // (si todavía se analiza, la suelta Android solo)
    }

    /**
     * 🧑 (22-nov-2026) Anota si la imagen [path] es la foto de una PERSONA REAL (ML Kit encontró una cara humana al abrirla).
     * Persona real: sin aura y sin cabello que se mueve. Anime o póster: con aura y cabello (como siempre).
     * (se guarda aparte por imagen, así también vale al volver a USAR un avatar guardado)
     */
    fun markReal(context: Context, path: String, real: Boolean) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val set = HashSet<String>(p.getStringSet("avatar_real_paths", emptySet<String>()) ?: emptySet<String>())
        if (real) set.add(path) else set.remove(path)
        p.edit().putStringSet("avatar_real_paths", set).apply()
    }

    /** [cutout] = la imagen ya viene recortada (solo cabeza, cabello, orejas y cuello, sin fondo). */
    /** [shapes] = ojos y boca dibujados con el dedo («e1=x,y x,y…;e2=…;m=…», de 0 a 1), o null si se marcaron con toques. */
    fun save(context: Context, path: String, pts: FloatArray, cutout: Boolean = false, shapes: String? = null) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("avatar_image_path", path).putString("avatar_points", pts.joinToString(","))
            .putBoolean("avatar_cutout", cutout).putString("avatar_shapes", shapes).apply()
        // solo se carga si el avatar está en pantalla; si no, se lee cuando aparezca.
        // ⚠️ Aquí NO se suelta la imagen anterior: esto corre en segundo plano y la pantalla todavía la puede estar
        //    dibujando (el avatar ahora se ve siempre) → «imagen ya liberada» y la app se cerraba al tocar GUARDAR.
        //    La imagen nueva simplemente reemplaza a la anterior, y Android libera la vieja solo.
        if (active) load(context)
    }

    /** Vuelve al avatar original (la cara de IA dibujada). */
    fun reset(context: Context) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // (si la imagen está en «Avatares guardados» NO se borra: sigue guardada ahí para volver a usarla)
        p.getString("avatar_image_path", null)?.let { if (!isInLibrary(context, it)) runCatching { java.io.File(it).delete() } }
        p.edit().remove("avatar_image_path").remove("avatar_points").remove("avatar_cutout").remove("avatar_shapes").apply()
        unloadSoon(context)   // ⚡ (897)
    }

    // ========================================================================
    // 🗂️ AVATARES GUARDADOS: hasta 10 avatares personalizados (imagen + ojos y boca marcados o dibujados).
    //    Cada vez que guardas un avatar nuevo se agrega aquí; desde la ventana se pueden USAR o BORRAR.
    // ========================================================================
    const val LIB_MAX = 10
    /**
     * ✏️ (1-dic-2026) Para EDITAR: [orig] = la imagen ORIGINAL (antes de quitar el fondo), con sus marcas sobre ella
     * ([origPoints], [origShapes]). Los avatares guardados antes de esto no la tienen (se editan sobre la imagen ya recortada).
     */
    class SavedAvatar(val file: String, val points: FloatArray, val cutout: Boolean, val shapes: String?, val at: Long,
                      val orig: String? = null, val origPoints: FloatArray? = null, val origShapes: String? = null)

    fun libDir(context: Context) = java.io.File(context.filesDir, "avatar_lib").apply { mkdirs() }

    fun isInLibrary(context: Context, path: String): Boolean =
        runCatching { java.io.File(path).parentFile?.canonicalPath == libDir(context).canonicalPath }.getOrDefault(false)

    /** Los avatares guardados (los más nuevos primero). Los que ya no tienen su imagen se omiten. */
    fun libList(context: Context): List<SavedAvatar> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("avatar_lib", null) ?: return emptyList()
        val arr = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: return emptyList()
                val out = ArrayList<SavedAvatar>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val file = o.optString("file"); if (file.isEmpty() || !java.io.File(file).exists()) continue
            val pts = o.optString("points").split(",").mapNotNull { it.toFloatOrNull() }
            if (pts.size != 6) continue
            // ✏️ la original (si se guardó y sigue estando)
            val orig = o.optString("orig").ifEmpty { null }?.takeIf { java.io.File(it).exists() }
            val op = o.optString("origPoints").split(",").mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 6 }?.toFloatArray()
            out += SavedAvatar(file, pts.toFloatArray(), o.optBoolean("cutout"), o.optString("shapes").ifEmpty { null }, o.optLong("at"),
                if (op != null) orig else null, if (orig != null) op else null, if (orig != null && op != null) o.optString("origShapes").ifEmpty { null } else null)
        }
        return out.sortedByDescending { it.at }
    }

    private fun libWrite(context: Context, list: List<SavedAvatar>) {
        val arr = org.json.JSONArray()
        for (a in list) arr.put(org.json.JSONObject().apply {
            put("file", a.file); put("points", a.points.joinToString(",")); put("cutout", a.cutout)
            put("shapes", a.shapes ?: ""); put("at", a.at)
            if (a.orig != null && a.origPoints != null) {
                put("orig", a.orig); put("origPoints", a.origPoints.joinToString(",")); put("origShapes", a.origShapes ?: "")
            }
        })
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("avatar_lib", arr.toString()).apply()
    }

    /** Agrega un avatar a «Avatares guardados». false si ya hay 10. */
    @Synchronized fun libAdd(context: Context, file: String, pts: FloatArray, cutout: Boolean, shapes: String?,
                             orig: String? = null, origPoints: FloatArray? = null, origShapes: String? = null): Boolean {
        val list = libList(context)
        if (list.size >= LIB_MAX) return false
        libWrite(context, list + SavedAvatar(file, pts, cutout, shapes, System.currentTimeMillis(), orig, origPoints, origShapes))
        return true
    }

    /**
     * ✏️ (1-dic-2026) EDITAR: el avatar [oldFile] se reemplaza por el corregido, en el MISMO lugar de la lista.
     * Se borran la imagen vieja (y su original vieja si cambió).
     */
    @Synchronized fun libReplace(context: Context, oldFile: String, file: String, pts: FloatArray, cutout: Boolean, shapes: String?,
                                 orig: String?, origPoints: FloatArray?, origShapes: String?) {
        val list = libList(context)
        val old = list.firstOrNull { it.file == oldFile }
        val neu = SavedAvatar(file, pts, cutout, shapes, old?.at ?: System.currentTimeMillis(), orig, origPoints, origShapes)
        libWrite(context, if (old == null) list + neu else list.map { if (it.file == oldFile) neu else it })
        if (oldFile != file) { runCatching { java.io.File(oldFile).delete() }; runCatching { java.io.File("$oldFile.depth").delete() } }
        old?.orig?.let { if (it != orig) runCatching { java.io.File(it).delete() } }
    }

    /** 🧑 ¿Esta imagen es la foto de una persona real? (lo anotado con [markReal]) */
    fun isReal(context: Context, path: String): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("avatar_real_paths", null)?.contains(path) == true

    /** Borra un avatar guardado (su imagen también). Si era el que estabas usando, vuelve la cara de IA. */
    @Synchronized fun libRemove(context: Context, file: String) {
        val wasActive = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("avatar_image_path", null) == file
        val old = libList(context).firstOrNull { it.file == file }
        libWrite(context, libList(context).filter { it.file != file })
        if (wasActive) reset(context)
        runCatching { java.io.File(file).delete() }
        runCatching { java.io.File("$file.depth").delete() }   // 🧊 (y su relieve 3D)
        old?.orig?.let { runCatching { java.io.File(it).delete() } }   // ✏️ (y su original)
    }

    /** USAR: este avatar guardado pasa a ser el de la cara (con sus ojos y boca). */
    fun libUse(context: Context, a: SavedAvatar) = save(context, a.file, a.points, a.cutout, a.shapes)

    /** ¿Es el avatar que se está usando ahora? */
    fun isActivePath(context: Context, file: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("avatar_image_path", null) == file
}

/**
 * 👀 (29-dic-2026, entrega 917) HACIA DÓNDE MIRA «POR SU CUENTA», en orden y sin repetirse como robot:
 *  • Te mira de frente 2 s, después 4 s, después 6 s, y otra vez 2, 4, 6… Entre medio mira a un lado.
 *  • Los vistazos se turnan: derecha y pasa de largo a la izquierda · derecha · izquierda y pasa de largo a la derecha · izquierda.
 *    Al terminar cada uno vuelve al frente.
 * [yaw]: −1 izquierda … +1 derecha (como se ve en la pantalla). [away] = está mirando a un lado.
 */
internal class LookAround(private val rnd: java.util.Random = java.util.Random(), six: Boolean = true) {
    private val looks = if (six) SIX else SIDES
    var yaw = 0f; private set
    /** 🙆 (1-ene-2027, entrega 961) también baja la cabeza (−), la sube (+) y la inclina a un lado (− izquierda, + derecha) mirándote de frente. */
    var pitch = 0f; private set
    var tilt = 0f; private set
    var away = false; private set
    private var gap = 0          // cuál de los tiempos de frente toca
    private var look = 0         // cuál vistazo toca
    private var part = 0         // 0 = de frente · 1 = primer lado · 2 = pasó al otro lado
    private var until = 0L

    /** [free] = false: ahora le toca mirarte (está hablando, hace un gesto, le pidieron otra cosa, baila…).
     *  [restart]: (921) al quedar libre otra vez parte de nuevo con 2 s de frente (luego 4 y 6).
     *  [hold]: (921) está asintiendo: no empieza un vistazo justo ahí, espera a terminar. */
    fun step(now: Long, free: Boolean, restart: Boolean = false, hold: Boolean = false) {
        if (!free) { if (part != 0) look = (look + 1) % looks.size; if (restart) gap = 0; front(now); return }
        if (until == 0L) front(now)
        if (now < until || (hold && part == 0)) return
        val (first, sweep, other) = looks[look]
        when {
            part == 0 && other != 0 -> { part = 1; away = true; if (other == UPDOWN) pitch = first * size() else tilt = first
                until = now + (if (other == UPDOWN) 1200L else 2100L) + rnd.nextInt(600) }   // (961)
            part == 0 -> { part = 1; away = true; yaw = first * size(); until = now + 1000L + rnd.nextInt(350) }
            part == 1 && sweep -> { part = 2; yaw = -first * size(); until = now + 1300L + rnd.nextInt(350) }   // (sin parar al centro)
            else -> { look = (look + 1) % looks.size; gap = (gap + 1) % FRONT_MS.size; front(now) }
        }
    }

    private fun front(now: Long) { part = 0; away = false; yaw = 0f; pitch = 0f; tilt = 0f; until = now + FRONT_MS[gap] }
    private fun size() = 0.58f + rnd.nextFloat() * 0.12f

    private companion object {
        val FRONT_MS = longArrayOf(2000L, 4000L, 6000L)
        const val UPDOWN = 1; const val TILT = 2
        val SIDES = listOf(Triple(1f, true, 0), Triple(1f, false, 0), Triple(-1f, true, 0), Triple(-1f, false, 0))   // (primer lado, ¿pasa al otro?)
        /** (961) los mismos vistazos a los lados, y entre medio: abajo, arriba e inclinada a cada lado. */
        val SIX = listOf(SIDES[0], Triple(-1f, false, UPDOWN), Triple(1f, false, TILT), SIDES[1], Triple(1f, false, UPDOWN), SIDES[2], Triple(-1f, false, TILT), SIDES[3])
    }
}

/**
 * 🧑‍🚀 Avatar de la conversación por voz: un rostro de IA original, dibujado por la app (sin fotos ni licencias).
 * Piel azulada con sombras, ojos azules que parpadean solos y miran a los lados, circuitos en la frente y el cuello
 * que se encienden al hablar, anillos con puntos alrededor y una boca que se abre al ritmo de la voz.
 */
class AvatarView(context: Context) : View(context) {

    private val rnd = Random(7)
    // (antes de cada degradado se pone fill.color opaco: en Android la transparencia del color anterior también
    //  se aplica al degradado, y la cabeza quedaba transparente — se veía el cuello a través de la pera)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val head = Path()
    private val neck = Path()
    private val tmp = RectF()

    // ---- estado de la animación ----
    private var nextBlink = SystemClock.uptimeMillis() + 1500
    private var blinkStart = -1L
    private var doubleBlink = false
    private var gazeX = 0f; private var gazeY = 0f
    private var gazeTX = 0f; private var gazeTY = 0f
    private var nextGaze = 0L
    private var mouth = 0f
    private var glow = 0f
    // 😉 gestos a pedido (suavizados): ojo cerrado y cejas de cada lado
    private var gWinkL = 0f; private var gWinkR = 0f; private var gBrowL = 0f; private var gBrowR = 0f
    private var lastFrame = 0L
    private var isSpeakingNow = false
    private var slowLevel = 0f   // (volumen promedio de la voz en el último medio segundo)
    private var peakLevel = 0f   // (lo más fuerte que sonó hace poco: una «pausa» es cuando baja mucho de eso)
    private var speakStartAt = 0L   // (cuándo empezó a hablar esta vez)
    // 👀 giro de la cara (solo cuando se lo pides)
    private var lookX = 0f; private var lookY = 0f
    private val NOD_SOFT = true   // 🙂 (5-dic-2026) asentir más suave
    // 👂 (27-nov-2026) reacciones mientras tú hablas: asentir con la cabeza, levantar las cejas
    private var lookYBase = 0f; private var nodStart = -1L; private var nextNod = 0L; private var listenBrowUntil = 0L
    // 👀 (14-dic-2026) Mirada curiosa: cuándo toca la próxima mirada, hasta cuándo dura y hacia dónde
    private val CURIOUS_WORDS_ONLY = true
    private var nextCurious = 0L; private var curiousUntil = 0L; private var curiousYaw = 0f; private var curiousPitch = 0f
    /** 🧑‍🚀🤓👤 (30-dic-2026, entrega 932) LOOK_ALL_AVATARS: los cuatro cambios de la mirada (917/918, 920, 921 y 922) valen para los TRES:
     *  Cumulus, Emo y los avatares personalizados. false = solo los personalizados (como la 922). */
    private val LOOK_ALL_AVATARS = true
    private fun newLook() = LOOK_ALL_AVATARS || AvatarCustom.face != null
    /** 👁️ (29-dic-2026, entrega 920) CALM_EYES: en los avatares personalizados, los gestos de la conversación (contenta, seria,
     *  divertida…) mueven cejas y boca, pero no bajan el párpado: ojos normales, y se cierran solo al pestañear, guiñar o cuando
     *  corresponde. Si TÚ le pides «sonríeme» o «ríete», ese va completo unos 4 s. false = como la 919. */
    private val CALM_EYES = true
    /** 👀 (29-dic-2026, entrega 917) LOOK_ALIVE: la «Mirada curiosa» de los avatares personalizados va seguida y en orden (ver
     *  [LookAround]); desde la 921, solo cuando está callada. Desde la 932, también Cumulus y Emo. false = como la 916. */
    private val LOOK_ALIVE = true
    /** 👀 (29-dic-2026, entrega 921) TALK_FACE_FRONT: en los avatares personalizados, mientras ella HABLA, sonríe o hace un gesto mira
     *  de frente. Los vistazos a los lados son solo cuando está callada (también mientras hablas tú). false = como la 920. */
    private val TALK_FACE_FRONT = true
    /** 👁️ (30-dic-2026, entrega 922) LOOK_ONLY_FACING: con la Avatar visión prendida, los vistazos a los lados (2, 4 y 6 s) son solo
     *  mientras te tiene DE FRENTE. Si giras la cámara o te corres, corta el vistazo y te sigue con la mirada; cuando quedas de
     *  frente otra vez, vuelve a contar desde 2 s. Con la visión apagada no sabe dónde estás: sigue como en la 921. false = como la 921. */
    private val LOOK_ONLY_FACING = true
    private var facingYou = false
    /** 🙆 (1-ene-2027, entrega 961) HEAD_MOVES: LOS 6 MOVIMIENTOS DE LA CABEZA, en los tres avatares: girar a cada lado, bajarla y subirla (la mirada y la
     *  cabeza juntas) e inclinarla a cada lado mirándote de frente, como cuando algo da pena. Los hace si se lo pides, cuando algo le da pena (inclinarse)
     *  y por su cuenta entre vistazo y vistazo. false = como en la 960. */
    private val HEAD_MOVES = true
    /** Cuánto más baja y sube la cabeza con la mirada (1 = como en la 960: casi no se movía) · cuánto se inclina (radianes: 0.16 = 9 grados). */
    private val HEAD_PITCH_MORE = 1.9f
    private val HEAD_TILT = 0.16f
    /** 🦒 (1-ene-2027, entrega 961) NECK_FOLLOW: EL CUELLO SIGUE A LA CABEZA, de la pera hasta las clavículas: se dobla como un cuello de verdad y los
     *  hombros quedan quietos. Antes se apagaba a media altura y el cuello parecía clavado. En los tres avatares. false = como en la 960. */
    private val NECK_FOLLOW = true
    /** 🦒 (1-ene-2027, entrega 962) NECK_MUSCLE: AL GIRAR la cabeza a un lado, el contorno del cuello se queda QUIETO y lo que se mueve son los músculos y
     *  surcos: el del lado CONTRARIO se marca, desde detrás de la mandíbula hasta el centro de las clavículas. Personalizados: la piel de adelante
     *  gira como un cilindro (el borde no) con sus dos cordones; Cumulus: se le dibuja el músculo con su surco, por la línea que marcó el señor; Emo: no
     *  tiene cuello a la vista (se lo tapa la chaqueta), así que su ropa queda quieta. Al inclinar, bajar o subir la cabeza el cuello la sigue, como
     *  en la 961. false = como en la 961 (al girar se corría el cuello entero). */
    private val NECK_MUSCLE = true
    private var headTilt = 0f; private var tiltMid = 0f                                   // la inclinación de este cuadro (radianes; sin el baile)
    private var penaSide = 0f; private var penaLast = -1f; private var penaNext = 0L      // (con pena: a un lado y después al otro)
    private val lookAround = LookAround(six = HEAD_MOVES)
    // 🎵 (14-dic-2026) Cuánto baila (0 = quieto, 1 = bailando): sube y baja suave al empezar o parar la música
    private var danceAmp = 0f
    /** 💃 (1-ene-2027, entrega 960) DANCE_HEAD: Cumulus y los avatares personalizados mueven MÁS la cabeza al bailar, para que se note: se ladea y
     *  gira de un lado a otro, y baja en cada golpe. Los hombros quedan quietos. Emo no cambia (baila en su escenario).
     *  1 = así; 1.3 = más; 0.7 = menos; 0 = como en la 959 (casi no se veía). */
    private val DANCE_HEAD = 1f
    private var danceTurn = 0f; private var danceTilt = 0f; private var danceNod = 0f   // en este cuadro: giro · ladeo (radianes) · cuánto baja (0 a 1)
    private var danceSoft = 1f                                                          // (mientras habla se mueve un poco menos; cambia suave)
    private var dancePh = 0f                                                            // por dónde va el vaivén (0 a 1): si para y sigue, no da un salto
    private var danceSway = false; private val danceM = android.graphics.Matrix()       // (Cumulus) la cabeza ladeada
    private var lookXBase = 0f                                                          // (el giro sin el baile)
    // 😌 (14-dic-2026) Ojos cerrados disfrutando la música: 2 veces por canción (3 s cada una, 10 s entre una y otra)
    private var danceSessionAt = 0L; private var danceEyesDone = 0; private var danceEyesNext = 0L; private var danceEyesUntil = 0L
    private var danceEyes = 0f
    // 🎭 gesto actual (se acerca suave al gesto pedido)
    private var eBIn = 0f; private var eBOut = 0f; private var eLid = 0f; private var eLow = 0f; private var eSmile = 0f
    private var eMw = 1f; private var eOpen = 0f; private var eTeeth = 0f; private var eFore = 0f; private var eNose = 0f
    private var isListeningNow = false

    // ---- partículas y circuitos (fijos, generados una vez) ----
    private class Dot(var a: Float, val r: Float, val speed: Float, val size: Float)
    private val ringDots = List(46) { Dot(rnd.nextFloat() * 6.283f, 0.46f + rnd.nextFloat() * 0.16f, (rnd.nextFloat() - 0.5f) * 0.25f, 1.2f + rnd.nextFloat() * 2.2f) }
    private class Floater(var x: Float, var y: Float, val vy: Float, val size: Float, val tw: Float)
    private val floaters = List(40) { Floater(rnd.nextFloat(), rnd.nextFloat(), 0.008f + rnd.nextFloat() * 0.02f, 0.8f + rnd.nextFloat() * 1.8f, rnd.nextFloat() * 6.28f) }
    /** Trazos de circuito en la frente / cuello: listas de puntos (x, y en unidades de la cara, centro = 0). */
    private val traces: List<FloatArray> = buildList {
        repeat(14) {
            var x = (rnd.nextFloat() - 0.5f) * 0.42f
            var y = -0.40f + rnd.nextFloat() * 0.06f
            val pts = ArrayList<Float>(); pts += x; pts += y
            repeat(3 + rnd.nextInt(3)) {
                if (rnd.nextBoolean()) y += 0.03f + rnd.nextFloat() * 0.07f else x += (rnd.nextFloat() - 0.5f) * 0.10f
                pts += x; pts += y.coerceAtMost(-0.12f)
            }
            add(pts.toFloatArray())
        }
        repeat(8) {
            var x = (rnd.nextFloat() - 0.5f) * 0.22f
            var y = 0.52f + rnd.nextFloat() * 0.05f
            val pts = ArrayList<Float>(); pts += x; pts += y
            repeat(2 + rnd.nextInt(2)) {
                if (rnd.nextBoolean()) y += 0.05f + rnd.nextFloat() * 0.06f else x += (rnd.nextFloat() - 0.5f) * 0.10f
                pts += x; pts += y
            }
            add(pts.toFloatArray())
        }
    }


    /** 🔵 Circuitos que pediste en la cara (sienes, pómulos, junto a la boca) y en el cuello y los hombros. */
    private val faceTraces: List<FloatArray> = listOf(
        floatArrayOf(-0.206f, -0.231f, -0.206f, -0.153f, -0.252f, -0.148f),
        floatArrayOf(0.146f, -0.287f, 0.146f, -0.199f, 0.19f, -0.194f),
        floatArrayOf(0.218f, -0.259f, 0.218f, -0.144f),
        floatArrayOf(-0.252f, -0.083f, -0.238f, 0.028f, -0.181f, 0.028f),
        floatArrayOf(0.241f, -0.074f, 0.231f, 0.005f, 0.185f, 0.028f),
        floatArrayOf(-0.125f, 0.046f, -0.125f, 0.12f, -0.171f, 0.12f),
        floatArrayOf(-0.208f, 0.079f, -0.194f, 0.157f, -0.157f, 0.162f),
        floatArrayOf(-0.122f, 0.176f, -0.12f, 0.222f, -0.153f, 0.222f),
        floatArrayOf(0.076f, 0.032f, 0.083f, 0.088f, 0.119f, 0.088f),
        floatArrayOf(0.157f, 0.023f, 0.153f, 0.116f, 0.111f, 0.13f),
        floatArrayOf(0.218f, 0.079f, 0.199f, 0.162f, 0.148f, 0.176f),
        floatArrayOf(0.122f, 0.162f, 0.13f, 0.222f, 0.181f, 0.218f))
    private val neckTraces: List<FloatArray> = listOf(
        floatArrayOf(-0.125f, 0.37f, -0.134f, 0.463f, -0.176f, 0.472f),
        floatArrayOf(-0.065f, 0.421f, -0.079f, 0.574f),
        floatArrayOf(-0.009f, 0.417f, -0.009f, 0.481f),
        floatArrayOf(0.056f, 0.391f, 0.06f, 0.493f),
        floatArrayOf(0.148f, 0.37f, 0.093f, 0.375f, 0.097f, 0.505f),
        floatArrayOf(0.097f, 0.426f, 0.162f, 0.426f, 0.157f, 0.509f),
        floatArrayOf(-0.093f, 0.528f, -0.162f, 0.537f, -0.145f, 0.662f),
        floatArrayOf(-0.329f, 0.63f, -0.352f, 0.694f),
        floatArrayOf(-0.273f, 0.634f, -0.292f, 0.699f),
        floatArrayOf(-0.222f, 0.583f, -0.227f, 0.681f),
        floatArrayOf(0.153f, 0.597f, 0.167f, 0.681f),
        floatArrayOf(0.227f, 0.574f, 0.264f, 0.681f),
        floatArrayOf(0.31f, 0.611f, 0.329f, 0.69f))

    /** Para dibujarlo como fondo del chat (sin estar en la pantalla como vista). */
    var drawOnly = false
    fun render(c: Canvas) = onDraw(c)

    // 🖥️ (23-nov-2026) El próximo cuadro del avatar. Con «Avatar estándar a 60 Hz», en una pantalla de 120 Hz se dibuja
    //    un refresco sí y otro no (60 cuadros por segundo): la mitad de trabajo para la GPU y la pantalla puede bajar a
    //    60. Con «Avatar adaptable a 120 Hz» (o si la pantalla ya está en 60) se dibuja en cada refresco, como antes.
    //    El movimiento va según el tiempo: se ve igual de rápido, solo cambia cuántos cuadros por segundo.
    private val frameTick = Runnable { invalidate() }
    // 😴 (23-nov-2026) MODO DESCANSO: si por 4 segundos no pasa nada (la IA no habla ni te escucha, la visión no te está
    //    siguiendo, no tocas la pantalla y no hay explosión del aura, relámpagos ni fuego), el avatar baja a 30 cuadros
    //    por segundo: sigue respirando y parpadeando, pero la GPU descansa. Vuelve AL INSTANTE a 60 (o 120) apenas pasa
    //    algo. Vale para las dos opciones de «Frecuencia del avatar».
    private var lastActiveAt = 0L
    // 🔥👁️ (2-dic-2026) VISIÓN MÁS LIVIANA: antes, con la cámara prendida el avatar NUNCA descansaba (60 cuadros/s todo
    //    el rato, aunque estuvieras quieto). Ahora, con la visión prendida, descansa a 30 si tu cara no se mueve, y vuelve
    //    a 60 AL INSTANTE apenas te mueves (o habla, escucha, lo tocas…). Te sigue mirando igual, solo que más tranquilo.
    //    Interruptor: VISION_REST = false lo deja como antes.
    private val VISION_REST = true
    private var restYaw = 0f
    private var restPitch = 0f
    private fun avatarBusy(now: Long): Boolean {
        if (AvatarVoice.isSpeaking() || AvatarVoice.isListening()) return true
        if (AvatarLook.until > now) return true                                            // 👁️ «mira a…»
        if (AvatarLook.followUntil > now) {                                                // 👁️ visión: te sigue
            if (!VISION_REST) return true
            val fy = AvatarLook.followYaw; val fp = AvatarLook.followPitch
            if (kotlin.math.abs(fy - restYaw) + kotlin.math.abs(fp - restPitch) > 0.04f) {   // (te moviste)
                restYaw = fy; restPitch = fp; return true
            }
        }
        if (!VISION_REST && runCatching { AvatarEffects.visionSource?.invoke() }.getOrNull() == true) return true   // 👁️ cámara prendida
        if (now - AvatarEffects.touchAt < 4000L) return true                               // 👆 tocaste la pantalla
        if (auraBurstAt != 0L && now - auraBurstAt < 1800L) return true                   // 💥 explosión del aura
        val fx = AvatarEffects.auraFx
        if (AvatarEffects.aura && (fx == "lightning" || fx == "fire") && AvatarCustom.face?.cutout == true) return true   // ⚡🔥
        return false
    }

    // 🌡️ (26-nov-2026) CALOR: si la batería llega a 42 °C, el avatar baja a 30 cuadros por segundo (la GPU trabaja la
    //    mitad) y vuelve a 60 (o 120) cuando baja de 41 °C. La temperatura se lee cada 5 segundos.
    private var hotCheckedAt = 0L
    private var hot = false
    private fun tooHot(now: Long): Boolean {
        if (hotCheckedAt != 0L && now - hotCheckedAt < 5000L) return hot
        hotCheckedAt = now
        val t = runCatching {
            context.applicationContext.registerReceiver(null,
                android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                ?.takeIf { it != Int.MIN_VALUE }?.let { it / 10f }
        }.getOrNull()
        if (t != null) hot = if (hot) t >= 41f else t >= 42f
        return hot
    }

    /** Cuántos cuadros por segundo toca ahora: 30 en descanso o con calor (42 °C); si no, 60 o 120 según «Frecuencia del avatar». */
    fun currentFps(): Int {
        val now = SystemClock.uptimeMillis()
        if (lastActiveAt == 0L || avatarBusy(now)) lastActiveAt = now
        // 🔥 (3-dic-2026) El avatar se dibuja SIEMPRE a 30 cuadros por segundo (como en la prueba de la versión anterior:
        //    menos trabajo para la GPU y menos calor). Interruptor: AVATAR_FPS_30 = false vuelve a 60 cuando está activo.
        if (AVATAR_FPS_30) return 30
        if (tooHot(now)) return 30
        // 🖥️ (26-nov-2026) Con «Avatar adaptable a 120 Hz» la APP va a 120, pero el avatar se dibuja como máximo a 60
        //    (menos trabajo para la GPU y menos calor). Interruptor: avatarMax60 = false vuelve a dibujarlo a 120.
        val top = if (avatarMax60) AvatarEffects.maxFps.coerceAtMost(60) else AvatarEffects.maxFps
        return if (now - lastActiveAt > 4000L) 30 else top
    }
    private val avatarMax60 = true
    private val AVATAR_FPS_30 = true

    /** Cuánto esperar para pedir el próximo cuadro (así cae justo en el refresco de pantalla que toca). */
    fun frameDelayMs(hz: Float): Long {
        val fps = currentFps()
        val h = if (hz > 1f) hz else 60f
        return (1000f / fps - 500f / h).toLong().coerceAtLeast(1L)
    }

    private fun nextFrame() {
        val hz = runCatching { display?.refreshRate }.getOrNull() ?: 60f
        if (currentFps() >= 120 || hz <= currentFps() + 5f) { postInvalidateOnAnimation(); return }
        removeCallbacks(frameTick)
        postOnAnimationDelayed(frameTick, frameDelayMs(hz))
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); lastFrame = SystemClock.uptimeMillis(); postInvalidateOnAnimation() }

    /**
     * 🎞️ (24-nov-2026) Hora exacta del refresco de pantalla que dibuja este cuadro (la pone el AvatarDrawable).
     * Así todo se mueve en pasos parejos aunque el dibujo se atrase un poquito. 0 = se usa el reloj de siempre.
     */
    var frameClockMs = 0L

    override fun onDraw(c: Canvas) {
        val now = if (frameClockMs > 0L) frameClockMs.also { frameClockMs = 0L } else SystemClock.uptimeMillis()
        val dt = ((now - lastFrame).coerceIn(0, 100)) / 1000f
        lastFrame = now
        val t = now / 1000f
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        update(now, t, dt)

        // ---- fondo: azul noche con un halo (más oscuro que antes: antes 16,34,72 · 6,12,30 · 2,4,12) ----
        // ⚫⚪ (23-nov-2026) Fondo NEGRO en modo oscuro y BLANCO en modo claro (avatar de Cumulus y personalizado).
        //    Solo el fondo: puntitos, círculos, efectos y auras quedan igual.
        fill.shader = null
        fill.color = if (com.paulrj.cumulusia.manager.StarText.light) Color.WHITE else Color.BLACK
        c.drawRect(0f, 0f, w, h, fill)

        val s = min(w, h * 0.82f)                      // tamaño de la cara
        val cx = w / 2 + sin(t * 0.7f) * s * 0.004f    // (se mueve un poquito, como respirando)
        val cy = h * 0.47f + sin(t * 0.9f) * s * 0.006f

        // 🖼️ Imagen propia del avatar: se anima igual (parpadeo, boca, gestos) y no se dibuja la cara de IA
        val custom = AvatarCustom.face
        // ⏳ tu imagen se está leyendo (al abrir la app): solo el fondo, sin mostrar antes la cara por defecto
        if (custom == null && AvatarCustom.waitingForImage(context)) {
            drawFloaters(c, w, h, t, dt)
            if (!drawOnly) nextFrame()
            return
        }
        if (custom != null) {
            if (custom.cutout) drawRings(c, w / 2, h * 0.47f, s, t, dt)   // (sin fondo: se ven los anillos de atrás)
            drawCustom(c, custom, w, h, s, t)
            drawFloaters(c, w, h, t, dt)
            if (!drawOnly) nextFrame()
            return
        }
        // 🤓 (27-nov-2026) «Avatar 2 (intelectual)» elegido en «Avatar de Cumulus»
        if (AvatarEffects.style == 2) {
            drawIntellectual(c, w, h, s, cx, cy, t, dt)
            if (!drawOnly) nextFrame()
            return
        }
        drawFloaters(c, w, h, t, dt)
        drawRings(c, cx, cy, s, t, dt)
        // 👀 giro: los rasgos se corren hacia donde mira (la nariz un poco más, porque sobresale), la cabeza un poquito,
        //    y las orejas al revés (como si la cabeza girara de verdad)
        val fx = lookX.coerceIn(-1.15f, 1.15f) * s * 0.06f; val fy = -lookY * s * 0.045f     // (953: hasta donde los ojos caben en la cara)
        val lean = danceTilt + headTilt
        danceSway = lean != 0f || danceNod != 0f   // 💃 (960) bailando o inclinada (961): se ladea la cabeza y el cuello la sigue; los hombros, quietos
        if (danceSway) { danceM.setRotate(Math.toDegrees(lean.toDouble()).toFloat(), cx, cy + s * (if (NECK_FOLLOW) 0.46f else 0.33f)); danceM.postTranslate(0f, danceNod * s * 0.012f) }
        if (NECK_FOLLOW) { neckTurn = if (NECK_MUSCLE) 0f else fx * 0.30f; neckTilt = lean * s; neckDrop = fy * 0.25f + danceNod * s * 0.012f }   // 🦒 (961)
        drawNeck(c, cx, cy, s)
        val tilted = c.save(); if (danceSway) c.concat(danceM)
        drawEars(c, cx - lookX * s * 0.02f, cy + fy * 0.3f, s)
        drawHead(c, cx + fx * 0.25f, cy + fy * 0.25f, s)
        c.restoreToCount(tilted); if (danceSway) head.transform(danceM)
        shadeSkin(c, cx - lookX * s * 0.02f, cy + fy * 0.3f, s)   // 🌑 piel más oscura (las letras del chat se leen mejor)
        drawNeckMuscle(c, cx, cy, s)   // 🦒 (962)
        // 🔵 (entrega 795) CIRCUITS_ON_SKIN: los circuitos van pegados a la piel: en la cara se mueven igual que la
        //    cabeza y en el cuello se quedan con el cuello (antes se corrían más y parecían una máscara aparte)
        // 🔵 (entrega 796) CIRCUITS_FOLLOW_FACE: cada punto del circuito gira con la cara (arriba, abajo y a los lados)
        circTurnX = if (CIRCUITS_FOLLOW_FACE) fx else 0f
        circTurnY = if (CIRCUITS_FOLLOW_FACE) fy else 0f
        if (CIRCUITS_FOLLOW_FACE) drawCircuits(c, cx, cy, s, t)
        else if (CIRCUITS_ON_SKIN) drawCircuits(c, cx + fx * 0.25f, cy + fy * 0.25f, s, t, cx, cy)
        else drawCircuits(c, cx + fx * 0.6f, cy + fy * 0.6f, s, t)
        val face = c.save(); if (danceSway) c.concat(danceM)   // 💃 (960)
        drawBrows(c, cx + fx, cy + fy, s)
        drawEye(c, cx - s * 0.115f + fx * (if (lookX > 0) 0.85f else 1.1f), cy - s * 0.035f + fy, s, false)
        drawEye(c, cx + s * 0.115f + fx * (if (lookX < 0) 0.85f else 1.1f), cy - s * 0.035f + fy, s, true)
        drawNose(c, cx + fx * 1.3f, cy + fy * 1.1f, s)
        drawMouth(c, cx + fx * 1.05f, cy + s * 0.215f + fy * 0.9f, s)
        c.restoreToCount(face)

        if (!drawOnly) nextFrame()
    }

    // ------------------------------------------------------------------ 🖼️ imagen propia
    // ======================================================================
    // ✨ AURA DE ENERGÍA (solo avatar personalizado recortado): la silueta del personaje, difuminada y del color que
    //    más destaca de él (el mismo de los puntitos), crece y palpita detrás como llamas, con chispas que suben.
    // ======================================================================
    private var hairEnergy = 1f
    private var auraFor: AvatarCustom.Face? = null
    private var auraColorFor = ""   // (el color con que se armó el aura: si cambia, se vuelve a armar)
    private var auraBmp: android.graphics.Bitmap? = null
    private val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val auraRect = RectF()
    private class Spark(var x: Float, var y: Float, val vy: Float, val size: Float, val ph: Float)
    private val sparks = List(22) { Spark(rnd.nextFloat(), rnd.nextFloat(), 0.10f + rnd.nextFloat() * 0.16f, 0.6f + rnd.nextFloat() * 1.2f, rnd.nextFloat() * 6.28f) }

    /** La silueta del personaje, difuminada y pintada del color del aura (se hace una vez por imagen). */
    /** ✨ Color del aura y sus chispas: dorado (antes tomaba el color del personaje y salía anaranjado). */
    private val AURA_GOLD = Color.rgb(255, 214, 90)
    /** Margen vacío alrededor del aura (en píxeles de la imagen chica) y cuánto es de la imagen, a cada lado. */
    private val AURA_PAD = 10
    private var auraPadX = 0f; private var auraPadY = 0f

    private fun auraBitmap(f: AvatarCustom.Face): android.graphics.Bitmap? {
        if (auraFor === f && auraColorFor == AvatarEffects.auraColor) return auraBmp
        auraFor = f; auraColorFor = AvatarEffects.auraColor
        auraBmp?.recycle(); auraBmp = null
        auraBmp = runCatching {
            val src = f.bitmap
            // (achicar mucho y volver a agrandar con filtro = un difuminado suave y barato)
            val sw = (src.width / 10).coerceAtLeast(8); val sh = (src.height / 10).coerceAtLeast(8)
            val small = android.graphics.Bitmap.createScaledBitmap(src, sw, sh, true)
            val px = IntArray(sw * sh); small.getPixels(px, 0, sw, 0, 0, sw, sh)
            val col = AvatarEffects.rgb(AvatarEffects.auraColor)   // 🎨 (el color elegido en Efectos especiales)
            // 🖼️ Con margen alrededor: el aura RODEA todo el personaje. Si el cabello o los lados tocan el borde de la imagen
            //    (vienen cortados), la silueta se continúa hacia afuera y se apaga de a poco: brillo redondeado, sin franjas
            //    rectas. Abajo (hombros / pecho cortados) se apaga suave en el borde, sin brillar hacia abajo.
            val pw = sw + AURA_PAD * 2; val ph = sh + AURA_PAD * 2
            val out = IntArray(pw * ph)
            val fade = (sh * 0.10f).coerceAtLeast(2f)
            for (y in 0 until ph) for (x in 0 until pw) {
                val ix = x - AURA_PAD; val iy = y - AURA_PAD
                if (iy >= sh) continue                                   // (debajo de la imagen: nada)
                val cx = ix.coerceIn(0, sw - 1); val cy = iy.coerceIn(0, sh - 1)
                // fuera de la imagen (arriba o a los lados): se aleja del borde y se apaga
                val dOut = kotlin.math.hypot((ix - cx).toFloat(), (iy - cy).toFloat())
                val kOut = (1f - dOut / AURA_PAD).coerceIn(0f, 1f).let { it * it }
                // abajo (pecho / hombros cortados): se apaga suave hacia el borde de abajo
                val kBot = ((sh - 1 - cy) / fade).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
                val a = (Color.alpha(px[cy * sw + cx]) * kOut * kBot).toInt()
                if (a > 0) out[y * pw + x] = Color.argb(a, Color.red(col), Color.green(col), Color.blue(col))
            }
            val tinted = android.graphics.Bitmap.createBitmap(out, pw, ph, android.graphics.Bitmap.Config.ARGB_8888)
            if (small !== src) small.recycle()
            val tiny = android.graphics.Bitmap.createScaledBitmap(tinted, (pw / 3).coerceAtLeast(4), (ph / 3).coerceAtLeast(4), true)
            tinted.recycle()
            // (se agranda en dos pasos: el brillo queda redondeado y sin bordes en escalones)
            val mid = android.graphics.Bitmap.createScaledBitmap(tiny, pw, ph, true)
            tiny.recycle()
            auraPadX = AURA_PAD.toFloat() / sw; auraPadY = AURA_PAD.toFloat() / sh
            val soft = android.graphics.Bitmap.createScaledBitmap(mid, pw * 2, ph * 2, true)
            if (mid !== soft) mid.recycle()
            soft
        }.getOrNull()
        return auraBmp
    }

    // 💥 (19-nov-2026) Al ENOJARSE, el aura explota (crece de golpe, brilla y lanza chispas) y en 1–2 s vuelve a lo normal;
    //    si sigue enojado queda un poco más intensa y pulsando. Con furia, la explosión es más grande.
    private var auraAngryWas = false
    private var auraBurstAt = 0L
    private var auraBurstRage = false

    /** Dibuja el aura (3 capas que crecen y palpitan hacia arriba) y las chispas, en coordenadas de la imagen. */
    /** 🔥 (7-dic-2026) Aura también a los LADOS del personaje (desde la mitad del cabello hasta los hombros), en TODAS
     *  las auras (normal, relámpago, destello, latente y fuego): un brillo más ancho a los lados y, en la de fuego, llamas
     *  que salen más hacia afuera. false = como antes (solo arriba). */
    private val FIRE_SIDES = true

    private fun drawAura(c: Canvas, f: AvatarCustom.Face, bw: Float, bh: Float, px: Float, py: Float, d: Float, t: Float) {
        val aura = auraBitmap(f) ?: return
        // 💥 ¿se acaba de enojar?
        val nowMs = SystemClock.uptimeMillis()
        val mood = if (nowMs < AvatarMood.until) AvatarMood.current else AvatarMood.NEUTRAL
        val angry = mood == AvatarMood.ANGER || mood == AvatarMood.RAGE
        if (angry && !auraAngryWas) {
            auraBurstAt = nowMs; auraBurstRage = mood == AvatarMood.RAGE
            runCatching { PowerSound.play(auraBurstRage) }   // 🔊 (si «Sonido de poder» está prendido)
            runCatching { ThunderSound.play(auraBurstRage) }   // ⛈️ (si «Sonido de trueno» está prendido)
            runCatching { ElectricSound.play(auraBurstRage) }  // ⚡ (si «Sonido de electricidad» está prendido)
        }
        auraAngryWas = angry
        val since = (nowMs - auraBurstAt).toFloat()
        // explosión: sube en 0,15 s y baja suave en ~1,6 s
        val burst = when {
            auraBurstAt == 0L || since > 1800f -> 0f
            since < 150f -> since / 150f
            else -> exp(-(since - 150f) / 520f)
        } * (if (auraBurstRage) 1.3f else 1f)
        val sustain = if (angry) 0.25f * (0.6f + 0.4f * sin(t * 9f)) else 0f   // (sigue enojado: pulsa)
        // ⚡🔥 (23-nov-2026) efecto del aura elegido en Efectos especiales
        //    ✨ destello: prende y apaga, prende y apaga · 💓 latente: late como un corazón (pum-pum… pum-pum…)
        //    🔥 de fuego: el brillo queda más suave y encima arden las llamas
        val fx = AvatarEffects.auraFx
        var fxA = 1f      // (cuánto brilla)
        var fxG = 0f      // (cuánto crece)
        when (fx) {
            "flash" -> {
                val ph = (nowMs % 800L) / 800f
                fxA = when {
                    ph < 0.06f -> ph / 0.06f                    // prende (rápido)
                    ph < 0.44f -> 1.15f                         // encendida
                    ph < 0.52f -> 1.15f * (1f - (ph - 0.44f) / 0.08f)   // apaga (rápido)
                    else -> 0f                                  // apagada
                }
                fxA = max(fxA, burst.coerceAtMost(1f))          // (si explota al enojarse, igual se ve)
            }
            "pulse" -> {
                val ph = (nowMs % 1050L) / 1050f
                fun beat(c0: Float, wd: Float): Float { val z = (ph - c0) / wd; return exp(-z * z) }
                val hb = max(beat(0.07f, 0.05f), 0.75f * beat(0.29f, 0.055f))   // pum (fuerte) · pum (más suave) · descanso
                fxA = 0.30f + 0.95f * hb
                fxG = 0.11f * hb
            }
            "fire" -> fxA = 0.55f
        }
        for (layer in 0..2) {
            val flick = 0.5f + 0.5f * sin(t * (7f + layer * 1.7f) + layer * 2.1f)
            val grow = 1.05f + layer * 0.055f + 0.02f * flick * hairEnergy +   // (un poco más grande: rodea todo el personaje)
                (0.30f + layer * 0.12f) * burst + 0.06f * sustain +               // 💥 explosión / enojo
                fxG * (1f + layer * 0.35f)                                        // 💓 (latente: crece en cada latido)
            val lift = -bh * (0.012f + layer * 0.016f) * (0.6f + 0.4f * flick)
            auraPaint.alpha = ((150 - layer * 40) * (0.75f + 0.25f * flick) * hairEnergy.coerceAtMost(1.3f) / 1.3f *
                (1f + 0.9f * burst + 0.35f * sustain) * fxA).toInt().coerceIn(0, 255)
            val save = c.save()
            c.scale(grow, grow * 1.04f, px, py)
            c.translate(0f, lift)
            auraRect.set(-bw * auraPadX, -bh * auraPadY, bw * (1f + auraPadX), bh * (1f + auraPadY))
            c.drawBitmap(aura, null, auraRect, auraPaint)
            c.restoreToCount(save)
        }
        // 🔥 (7-dic-2026) Aura de fuego a los lados: el brillo de arriba crecía hacia arriba y abajo quedaba escondido
        //    detrás del personaje. Esta capa se ensancha solo hacia los lados (sin subir), así rodea también la cara,
        //    el cabello de los lados y llega hasta los hombros.
        //    (7-dic-2026) En TODAS las auras, cada una a su manera: el destello también prende y apaga a los lados,
        //    el latente late a los lados, y la de fuego, la normal y la relámpago titilan.
        if (FIRE_SIDES) {
            val flick = 0.5f + 0.5f * sin(t * 6.1f + 1.3f)
            val sideA = if (fx == "fire") 1f else fxA                      // ✨ destello / 💓 latente: igual que arriba
            val gx = 1.11f + 0.03f * flick + 0.20f * burst + 0.04f * sustain + fxG * 1.2f   // 💓 (crece en cada latido)
            auraPaint.alpha = (125f * (0.75f + 0.25f * flick) * hairEnergy.coerceAtMost(1.3f) / 1.3f *
                (1f + 0.9f * burst + 0.35f * sustain) * sideA).toInt().coerceIn(0, 255)
            val save = c.save()
            c.scale(gx, 1.02f, px, py)
            auraRect.set(-bw * auraPadX, -bh * auraPadY, bw * (1f + auraPadX), bh * (1f + auraPadY))
            c.drawBitmap(aura, null, auraRect, auraPaint)
            c.restoreToCount(save)
        }
        // 🔥 (23-nov-2026) Aura de fuego: llamas que nacen de todo el borde del personaje y suben ardiendo con fuerza
        if (fx == "fire") drawFire(c, f, bw, bh, d, burst)
        // chispas que suben desde el cabello (del mismo color del aura)
        val col = AvatarEffects.rgb(AvatarEffects.auraColor)
        val sparkK = if (fx == "flash") fxA.coerceAtMost(1f) else 1f   // (destello: las chispas también prenden y apagan)
        for (sp in sparks) {
            sp.y -= sp.vy * 0.016f
            if (sp.y < 0f) { sp.y = 1f; sp.x = rnd.nextFloat() }
            val sx = px + (sp.x - 0.5f) * 3.2f * d + sin(t * 2f + sp.ph) * 0.08f * d
            val sy = py - 1.2f * d - (1f - sp.y) * 3.4f * d
            val a = (200 * sp.y * (0.6f + 0.4f * sin(t * 6f + sp.ph)) * sparkK).toInt().coerceIn(0, 255)
            fill.color = Color.argb(a, Color.red(col), Color.green(col), Color.blue(col))
            c.drawCircle(sx, sy, sp.size * 0.035f * d, fill)
        }
        // 💥 ráfaga de chispas hacia afuera al explotar
        if (burst > 0.02f) {
            val prog = (since / 1800f).coerceIn(0f, 1f)
            val cy = py - 0.6f * d
            for (k in 0 until 28) {
                val ang = k * (2f * PI.toFloat() / 28f) + (k % 3) * 0.17f
                val r = d * (0.6f + 3.4f * prog * (0.8f + 0.4f * ((k * 37) % 10) / 10f))
                val a = (230 * (1f - prog) * burst.coerceAtMost(1f)).toInt().coerceIn(0, 255)
                fill.color = Color.argb(a, Color.red(col), Color.green(col), Color.blue(col))
                c.drawCircle(px + cos(ang) * r, cy + sin(ang) * r * 0.9f, (0.05f + 0.03f * (k % 3)) * d, fill)
            }
        }
    }

    // ======================================================================
    // 🔥 (23-nov-2026) AURA DE FUEGO: llamas (del color del aura) que nacen pegadas al borde del personaje —cabello,
    //    lados y hombros— y suben ardiendo con fuerza: se mueven, se estiran, se achican y se apagan, y nacen otras.
    //    Van DETRÁS del personaje (no tapan la cara).
    // ======================================================================
    private class Flame {
        var on = false
        var x = 0f; var y = 0f; var vx = 0f; var vy = 0f
        var age = 0f; var life = 1f; var size = 0f; var ph = 0f
    }
    private val flames = List(170) { Flame() }
    private var fireLastMs = 0L
    private var fireCarry = 0f
    private var fireFor: AvatarCustom.Face? = null
    private var fireEdge = FloatArray(0)   // (x, y, lado) · lado: −1 izquierda · 0 arriba · +1 derecha · en fracción de la imagen
    private var fireSpriteBmp: android.graphics.Bitmap? = null
    private var fireSpriteColor = ""
    private val firePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.ADD)   // (las llamas se suman y brillan)
    }
    private val fireRect = RectF()

    /** El borde del personaje (arriba y a los lados), de donde nacen las llamas. Se calcula una vez por imagen. */
    private fun fireEdges(f: AvatarCustom.Face): FloatArray {
        if (fireFor === f) return fireEdge
        fireFor = f
        fireEdge = runCatching {
            val src = f.bitmap
            val sw = (src.width / 8).coerceAtLeast(8); val sh = (src.height / 8).coerceAtLeast(8)
            val small = android.graphics.Bitmap.createScaledBitmap(src, sw, sh, true)
            val px = IntArray(sw * sh); small.getPixels(px, 0, sw, 0, 0, sw, sh)
            if (small !== src) small.recycle()
            val yMax = (sh * 0.85f).toInt().coerceAtLeast(1)   // (abajo, el pecho cortado: de ahí no salen llamas)
            fun on(x: Int, y: Int): Boolean = Color.alpha(px[y * sw + x]) > 120
            val out = ArrayList<Float>()
            for (x in 0 until sw) for (y in 0 until yMax) if (on(x, y)) {   // arriba (cabello)
                out.add((x + 0.5f) / sw); out.add((y + 0.5f) / sh); out.add(0f); break
            }
            for (y in 0 until yMax) {                                         // a los lados
                var l = -1; var r = -1
                for (x in 0 until sw) if (on(x, y)) { if (l < 0) l = x; r = x }
                if (l >= 0) {
                    out.add((l + 0.5f) / sw); out.add((y + 0.5f) / sh); out.add(-1f)
                    out.add((r + 0.5f) / sw); out.add((y + 0.5f) / sh); out.add(1f)
                }
            }
            out.toFloatArray()
        }.getOrDefault(FloatArray(0))
        return fireEdge
    }

    /** Una llama: centro casi blanco, luego el color del aura y el borde más oscuro (dorada → anaranjado de fuego). */
    private fun fireSprite(): android.graphics.Bitmap? {
        val key = AvatarEffects.auraColor
        if (fireSpriteBmp != null && fireSpriteColor == key) return fireSpriteBmp
        fireSpriteBmp?.recycle(); fireSpriteBmp = null
        fireSpriteColor = key
        fireSpriteBmp = runCatching {
            val n = 64
            val bmp = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888)
            val col = AvatarEffects.rgb(key)
            val r = Color.red(col); val g = Color.green(col); val b = Color.blue(col)
            val hot = Color.argb(255, r + (255 - r) * 3 / 4, g + (255 - g) * 3 / 4, b + (255 - b) * 3 / 4)
            val mid = Color.argb(210, r, g, b)
            val deep = if (key == "gold") Color.argb(95, 255, 110, 30) else Color.argb(95, r * 7 / 10, g * 7 / 10, b * 7 / 10)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(n / 2f, n / 2f, n / 2f, intArrayOf(hot, mid, deep, Color.TRANSPARENT),
                    floatArrayOf(0f, 0.3f, 0.65f, 1f), Shader.TileMode.CLAMP)
            }
            Canvas(bmp).drawCircle(n / 2f, n / 2f, n / 2f, p)
            bmp
        }.getOrNull()
        return fireSpriteBmp
    }

    /** Hace nacer, mueve y dibuja las llamas (en coordenadas de la imagen). */
    private fun drawFire(c: Canvas, f: AvatarCustom.Face, bw: Float, bh: Float, d: Float, burst: Float) {
        val edge = fireEdges(f)
        if (edge.size < 3) return
        val spr = fireSprite() ?: return
        val now = SystemClock.uptimeMillis()
        val dt = if (fireLastMs == 0L) 0.016f else ((now - fireLastMs).coerceIn(0L, 100L)) / 1000f
        fireLastMs = now
        val t = (now % 100000L) / 1000f
        // nacen llamas nuevas (más al enojarse)
        fireCarry = (fireCarry + dt * 125f * (1f + 1.5f * burst.coerceAtMost(1.3f))).coerceAtMost(6f)
        while (fireCarry >= 1f) {
            fireCarry -= 1f
            val fl = flames.firstOrNull { !it.on } ?: break
            val i = rnd.nextInt(edge.size / 3) * 3
            val side = edge[i + 2]
            fl.on = true; fl.age = 0f
            fl.life = 0.45f + rnd.nextFloat() * 0.45f
            fl.x = edge[i] * bw + (rnd.nextFloat() - 0.5f) * 0.15f * d - side * 0.10f * d   // (pegada al borde)
            fl.y = edge[i + 1] * bh + 0.10f * d
            fl.vx = side * (0.25f + rnd.nextFloat() * 0.35f) * d + (rnd.nextFloat() - 0.5f) * 0.3f * d
            fl.vy = -(1.3f + rnd.nextFloat() * 1.4f) * d
            // 🔥 (7-dic-2026) Las de los lados nacían pegadas y subían rápido: quedaban escondidas detrás del cabello
            //    (más ancho arriba). Ahora nacen un poco más afuera, se abren hacia afuera y suben más lento: se ven
            //    a los lados de la cara y del cabello, hasta los hombros.
            if (FIRE_SIDES && side != 0f) {
                fl.x = edge[i] * bw + (rnd.nextFloat() - 0.5f) * 0.12f * d + side * 0.22f * d
                fl.vx = side * (0.55f + rnd.nextFloat() * 0.45f) * d + (rnd.nextFloat() - 0.5f) * 0.2f * d
                fl.vy = -(0.7f + rnd.nextFloat() * 0.8f) * d
            }
            fl.size = (0.30f + rnd.nextFloat() * 0.35f) * d
            fl.ph = rnd.nextFloat() * 6.28f
        }
        for (fl in flames) {
            if (!fl.on) continue
            fl.age += dt
            if (fl.age >= fl.life) { fl.on = false; continue }
            fl.vy -= 1.2f * d * dt                                       // (suben cada vez más rápido)
            fl.x += (fl.vx + sin(t * 11f + fl.ph) * 0.55f * d) * dt      // (se mecen como fuego)
            fl.y += fl.vy * dt
            val pr = fl.age / fl.life
            val a = (190f * min(1f, pr * 7f) * (1f - pr)).toInt().coerceIn(0, 255)
            if (a <= 0) continue
            val wd = fl.size * (1f - 0.55f * pr) * (0.85f + 0.15f * sin(t * 23f + fl.ph))   // (se achica y titila)
            val ht = wd * (1.6f + 0.9f * pr)                                                   // (y se estira hacia arriba)
            firePaint.alpha = a
            fireRect.set(fl.x - wd / 2f, fl.y - ht * 0.7f, fl.x + wd / 2f, fl.y + ht * 0.3f)
            c.drawBitmap(spr, null, fireRect, firePaint)
        }
    }

    // ======================================================================
    // ⚡ (23-nov-2026) AURA RELÁMPAGO: rayos a los lados del personaje (por todo el cuadro, como los dibujó Pablo),
    //    que aparecen y desaparecen como un relámpago: destellan, parpadean y se van; luego caen otros en otro lugar.
    //    Del color del aura, con el centro casi blanco. Van DETRÁS del personaje.
    // ======================================================================
    private class Bolt(val main: Path, val branches: List<Path>, val born: Long, val life: Long)
    private val bolts = ArrayList<Bolt>()
    private var nextBoltAt = 0L
    private val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    /** Puntos de un rayo en zigzag entre dos puntos (se parte en mitades y cada mitad se corre al azar). */
    private fun boltPoints(x0: Float, y0: Float, x1: Float, y1: Float, rough: Float): FloatArray {
        var pts = floatArrayOf(x0, y0, x1, y1)
        var disp = rough
        repeat(5) {
            val n = pts.size / 2
            val out = FloatArray((n * 2 - 1) * 2)
            for (i in 0 until n - 1) {
                val ax = pts[i * 2]; val ay = pts[i * 2 + 1]; val bx = pts[i * 2 + 2]; val by = pts[i * 2 + 3]
                val len = kotlin.math.hypot(bx - ax, by - ay).coerceAtLeast(1f)
                val nx = -(by - ay) / len; val ny = (bx - ax) / len
                val off = (rnd.nextFloat() * 2f - 1f) * disp
                out[i * 4] = ax; out[i * 4 + 1] = ay
                out[i * 4 + 2] = (ax + bx) / 2f + nx * off; out[i * 4 + 3] = (ay + by) / 2f + ny * off
            }
            out[out.size - 2] = pts[pts.size - 2]; out[out.size - 1] = pts[pts.size - 1]
            pts = out
            disp *= 0.55f
        }
        return pts
    }

    private fun pathOf(pts: FloatArray): Path = Path().apply {
        moveTo(pts[0], pts[1])
        var i = 2
        while (i < pts.size) { lineTo(pts[i], pts[i + 1]); i += 2 }
    }

    /** Un rayo nuevo, a la izquierda o a la derecha: desde el personaje hacia el borde del cuadro, con 1 a 3 ramas. */
    private fun spawnBolt(now: Long, w: Float, h: Float, charL: Float, charR: Float, left: Boolean) {
        val ya = h * (0.10f + rnd.nextFloat() * 0.75f)
        val xa = if (left) (charL + 0.03f * w).coerceIn(0.22f * w, 0.45f * w) else (charR - 0.03f * w).coerceIn(0.55f * w, 0.78f * w)
        val xb = if (left) w * (0.02f + rnd.nextFloat() * 0.12f) else w * (0.86f + rnd.nextFloat() * 0.12f)
        val yb = (ya + (rnd.nextFloat() * 2f - 1f) * 0.32f * h).coerceIn(0.04f * h, 0.96f * h)
        val len = kotlin.math.hypot(xb - xa, yb - ya)
        val pts = boltPoints(xa, ya, xb, yb, len * 0.22f)
        val branches = ArrayList<Path>()
        repeat(1 + rnd.nextInt(3)) {
            val k = (pts.size / 2) * (2 + rnd.nextInt(6)) / 10            // (de algún punto del rayo, entre el 20% y el 70%)
            val sx = pts[k * 2]; val sy = pts[k * 2 + 1]
            val ang = kotlin.math.atan2(yb - ya, xb - xa) + (if (rnd.nextBoolean()) 1f else -1f) * (0.45f + rnd.nextFloat() * 0.6f)
            val bl = len * (0.22f + rnd.nextFloat() * 0.28f)
            branches += pathOf(boltPoints(sx, sy, sx + cos(ang) * bl, sy + sin(ang) * bl, bl * 0.25f))
        }
        bolts += Bolt(pathOf(pts), branches, now, 260L + rnd.nextInt(180))
        while (bolts.size > 6) bolts.removeAt(0)
    }

    /** Dibuja los rayos (en coordenadas del cuadro): destellan, parpadean y se apagan. */
    private fun drawLightning(c: Canvas, w: Float, h: Float, charL: Float, charR: Float, s: Float) {
        val now = SystemClock.uptimeMillis()
        if (now >= nextBoltAt) {
            val left = rnd.nextBoolean()
            spawnBolt(now, w, h, charL, charR, left)
            if (rnd.nextFloat() < 0.35f) spawnBolt(now, w, h, charL, charR, !left)   // (a veces caen dos a la vez)
            nextBoltAt = now + 180L + rnd.nextInt(770)
        }
        val col = AvatarEffects.rgb(AvatarEffects.auraColor)
        val r = Color.red(col); val g = Color.green(col); val b = Color.blue(col)
        val core = Color.rgb(r + (255 - r) * 7 / 10, g + (255 - g) * 7 / 10, b + (255 - b) * 7 / 10)
        // ⚡ destella · se apaga · vuelve a destellar · se va apagando
        fun bright(bt: Bolt): Float {
            val age = now - bt.born
            return when {
                age < 50L -> 1f
                age < 90L -> 0.15f
                age < 150L -> 1f
                age < 185L -> 0.35f
                else -> 1f - ((age - 185f) / (bt.life - 185f)).coerceIn(0f, 1f)
            }
        }
        bolts.removeAll { now - it.born > it.life }
        var flash = 0f
        for (bt in bolts) flash = max(flash, bright(bt))
        if (flash > 0.02f) {   // (el cuadro se ilumina un poquito con cada rayo)
            fill.shader = null
            fill.color = Color.argb((22 * flash).toInt().coerceIn(0, 255), r, g, b)
            c.drawRect(0f, 0f, w, h, fill)
        }
        fun stroke(p: Path, a: Float, wk: Float) {
            boltPaint.strokeWidth = s * 0.022f * wk; boltPaint.color = Color.argb((70 * a).toInt().coerceIn(0, 255), r, g, b)
            c.drawPath(p, boltPaint)
            boltPaint.strokeWidth = s * 0.009f * wk; boltPaint.color = Color.argb((210 * a).toInt().coerceIn(0, 255), r, g, b)
            c.drawPath(p, boltPaint)
            boltPaint.strokeWidth = s * 0.0035f * wk; boltPaint.color = Color.argb((255 * a).toInt().coerceIn(0, 255), Color.red(core), Color.green(core), Color.blue(core))
            c.drawPath(p, boltPaint)
        }
        for (bt in bolts) {
            val a = bright(bt)
            if (a <= 0.01f) continue
            stroke(bt.main, a, 1f)
            for (br in bt.branches) stroke(br, a * 0.8f, 0.6f)
        }
    }

    private val MESH = 64
    private val meshVerts = FloatArray((MESH + 1) * (MESH + 1) * 2)

    private val realMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
    }
    private val realBounds = android.graphics.RectF()
    private var realBlurR = -1f

    /** 👁️ (24-dic-2026, entrega 800) IRIS_FULL_CUT: el iris se mueve ENTERO (sin dejar pedazos atrás), por debajo de la
     *  pestaña. false: como antes. */
    private val IRIS_FULL_CUT = true
    /** 👁️ (24-dic-2026, entrega 803) IRIS_CUT_ALL: los personajes dibujados también usan el iris completo (antes, en ojos
     *  claros como los celestes, se movía solo la pupila). Si un ojo no se pudo separar, los dos usan lo de antes. */
    private val IRIS_CUT_ALL = true
    private fun cutBoth(bmp: android.graphics.Bitmap, es: AvatarCustom.EyeShape): Boolean {
        if (!IRIS_CUT_ALL || !IRIS_FULL_CUT) return false
        AvatarCustom.buildCut(bmp, es)
        val o = otherEye(es) ?: return es.cut != null
        AvatarCustom.buildCut(bmp, o)
        return es.cut != null || o.cut != null   // (entrega 804: con uno alcanza, el otro lo sigue)
    }
    /** 👀 (entrega 800) IRIS_TOGETHER: los dos iris se mueven la MISMA distancia (la del ojo con menos espacio). Con el
     *  iris completo, además en el mismo ángulo. false: como antes. */
    private val IRIS_TOGETHER = true
    private val cutFillPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)      // (entrega 951)
    private val cutShadePaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_ATOP) }
    private val cutMaskPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
    }

    /** El otro ojo (dibujado o marcado con un toque); null = no hay. */
    private fun otherEye(es: AvatarCustom.EyeShape): AvatarCustom.EyeShape? {
        val f = cf ?: return null
        val a = f.eyes[0] ?: f.tapEyes[0]; val b = f.eyes[1] ?: f.tapEyes[1]
        return if (a === es) b else if (b === es) a else null
    }
    /** Personajes: cuánto se mueve el iris, igual en los dos ojos (el del ojo con menos espacio). */
    private fun pairMove(es: AvatarCustom.EyeShape, vertical: Boolean): Float {
        val a = if (vertical) es.moveY else es.moveX
        val o = (if (IRIS_TOGETHER) otherEye(es) else null) ?: return a
        if (o.iris == null) return 0f   // (entrega 804: si uno no se puede mover, el otro tampoco: nunca miran distinto)
        return min(a, if (vertical) o.moveY else o.moveX)
    }
    /**
     * 🔄 (1-ene-2027, entrega 952) EYE_TURN: cuánto gira el ojo mirando bien al lado, en radios del iris. Medido en fotos reales de una persona mirando a los
     * dos lados: el centro del iris se corre cerca de 1 radio y su borde casi llega a la esquina (antes se corría 0,4: parecía mirar derecho).
     */
    private val EYE_TURN = 0.9f
    /**
     * 👇👁️ (2-ene-2027, entrega 968) GLANCE_EYES: cuando baja la cara a mirar el chat, bajan también el IRIS y los PÁRPADOS de arriba, como alguien que lee algo
     * más abajo; al levantarla, suben y te mira de frente. Pestañea igual que siempre. Mirando de frente y a los lados, los ojos quedan como estaban.
     * false = como la 967 (el iris casi no se movía: parecía que te seguía mirando).
     */
    private val GLANCE_EYES = true
    private var gazeDown = 0f                                                        // 0 = de frente · 1 = mirando el chat
    private val DOWN_IRIS = 0.75f; private val DOWN_LID = 0.5f                       // (fotos: cuánto baja el iris, en radios · cuánto baja el párpado)
    private fun eyeH(es: AvatarCustom.EyeShape): Float { var h = 1f; for (q in es.xs.indices) h = max(h, es.bot[q] - es.top[q]); return h }
    /** Cuánto baja el iris en un ojo que no se pudo separar entero (igual en los dos ojos). */
    private fun downDrop(es: AvatarCustom.EyeShape): Float = if (gazeDown == 0f) 0f else gazeDown * 0.22f * (otherEye(es)?.let { min(eyeH(es), eyeH(it)) } ?: eyeH(es))
    /** Hasta dónde puede correrse el iris de [k] hacia ese lado, sin meterse en la esquina del ojo. */
    private fun cutRoom(k: IrisCut.Cut, toLeft: Boolean): Float =
        if (k.shade != null) ((if (toLeft) k.cx - k.left else k.right - k.cx) - k.r * 0.9f).coerceIn(0f, k.r * EYE_TURN)
        else ((if (toLeft) k.cx - k.r - k.left else k.right - k.cx - k.r) + k.r * 0.25f).coerceIn(0f, (k.right - k.left) * 0.15f)

    private fun eyeW(es: AvatarCustom.EyeShape): Float = abs(es.xs[es.xs.size - 1] - es.xs[0]).coerceAtLeast(1f)

    /** ➖ (29-dic-2026, entrega 919) IRIS_NO_EDGE: sin la rayita oscura bajo la ceja. Al mover el iris con la cabeza girada, por el borde
     *  del recorte del ojo asomaba un pedacito de la foto original: con la ceja levantada o enojada, se veía el borde de la ceja en
     *  su lugar de antes. false = como la 918. */
    private val IRIS_NO_EDGE = true
    /** 👁️ (1-ene-2027, entrega 951) Emo: el iris no se sale del ojo al mirar a los lados. false = como antes. */
    private val IRIS_INSIDE = true

    /** Dibuja el iris completo mirando a donde mira el avatar. false = este ojo no se pudo separar (se usa lo de antes). */
    private fun drawCutGaze(c: Canvas, bmp: android.graphics.Bitmap, es: AvatarCustom.EyeShape, ox: Float, oy: Float): Boolean {
        if (!IRIS_FULL_CUT) return false
        AvatarCustom.buildCut(bmp, es)
        val oe = if (IRIS_TOGETHER) otherEye(es) else null
        if (oe != null) AvatarCustom.buildCut(bmp, oe)
        val k = es.cut ?: run {
            // (entrega 804) a ESTE ojo no se le pudo separar el iris pero al otro sí: se desliza entero, con el mismo movimiento
            val ok = oe?.cut ?: return false
            val left = gazeX < 0f
            slideEye(c, bmp, es, ox, oy, (gazeX * 1.6f).coerceIn(-1f, 1f) * min(cutRoom(ok, left), eyeW(es) * 0.07f),
                (gazeY * 1.6f).coerceIn(-1f, 1f) * min(ok.r * 0.12f, eyeW(es) * 0.03f) * (1f - gazeDown) + downDrop(es))   // 👇👁️ (968)
            return true
        }
        val fl = es.cutFill ?: return false; val ir = es.cutIris ?: return false; val mk = es.cutMask ?: return false
        if (fl.isRecycled || ir.isRecycled || mk.isRecycled) return false
        val gx = (gazeX * 1.6f).coerceIn(-1f, 1f); val gy = (gazeY * 1.6f).coerceIn(-1f, 1f)
        var room = cutRoom(k, gx < 0f); var roomY = k.r * 0.12f
        if (oe != null) {
            val o = oe.cut
            if (o != null) { room = if (k.shade != null && o.shade != null) min(room / k.r, cutRoom(o, gx < 0f) / o.r) * k.r /* (952: los dos giran lo mismo, cada uno a su tamaño) */ else min(room, cutRoom(o, gx < 0f)); roomY = min(roomY, o.r * 0.12f) }
            else { room = min(room, eyeW(oe) * 0.07f); roomY = min(roomY, eyeW(oe) * 0.03f) }   // (el otro se desliza entero)
        }
        val mvx = gx * room
        val mvy = if (gazeDown == 0f) gy * roomY else gy * roomY * (1f - gazeDown) + (if (oe != null && oe.cut == null) min(downDrop(es), gazeDown * DOWN_IRIS * k.r) else gazeDown * DOWN_IRIS * k.r)   // 👇👁️ (968)
        if (abs(mvx) < 0.25f && abs(mvy) < 0.25f) return true   // (mirando al frente: la imagen tal cual)
        val x = k.x0 + ox; val y = k.y0 + oy
        realBounds.set(x + 2f, y + 2f, x + k.w - 2f, y + k.h - 2f)   // (por dentro del borde vacío: sin marco)
        val sl = c.saveLayer(realBounds, null)
        if (IRIS_NO_EDGE) {
            // (solo el pedazo de la foto que la máscara alcanza a tapar: con la cabeza girada, la capa es más grande que el recorte)
            realSrc.set(k.x0 + 2, k.y0 + 2, k.x0 + k.w - 2, k.y0 + k.h - 2)
            c.drawBitmap(bmp, realSrc, realBounds, bmpPaint)
        } else c.drawBitmap(bmp, ox, oy, bmpPaint)
        val sh = es.cutShade?.takeIf { !it.isRecycled }
        if (sh == null) { c.drawBitmap(fl, x, y, bmpPaint); c.drawBitmap(ir, x + mvx, y + mvy, bmpPaint) }
        else {
            // 👁️ (1-ene-2027, entrega 951) el blanco natural entra de a poco (sin saltos) y el iris toma la sombra que ya hay en ese lado del ojo
            cutFillPaint.alpha = (255f * min(1f, kotlin.math.hypot(mvx, mvy) / (k.r * 0.06f))).toInt(); c.drawBitmap(fl, x, y, cutFillPaint)
            val s2 = c.saveLayer(realBounds, null)
            // 🔄 (entrega 952) el ojo es una esfera: al girar, el iris se ve un poco más angosto; y el brillo de la luz se queda atrás, hacia el centro
            val ball = k.r * 2.05f; val px = k.cx - k.x0; val py = k.cy - k.y0
            c.save(); c.translate(x + px + mvx, y + py + mvy); c.scale(kotlin.math.sqrt(max(0.5f, 1f - mvx * mvx / (ball * ball))), kotlin.math.sqrt(max(0.5f, 1f - mvy * mvy / (ball * ball))))
            c.drawBitmap(ir, -px, -py, bmpPaint); c.restore()
            es.cutGlow?.takeIf { !it.isRecycled }?.let { cutShadePaint.alpha = 255; c.drawBitmap(it, x + mvx * 0.68f, y + mvy * 0.68f, cutShadePaint) }
            cutShadePaint.alpha = (255f * min(1f, abs(mvx) / (k.r * 0.25f))).toInt(); c.drawBitmap(sh, x, y, cutShadePaint); c.restoreToCount(s2)
        }
        c.drawBitmap(mk, x, y, cutMaskPaint)
        c.restoreToCount(sl)
        return true
    }

    /**
     * 👀 (22-nov-2026) PERSONA REAL: la vista se mueve deslizando SUAVE todo el interior del ojo (iris y blanco juntos),
     * con el borde difuminado. Antes se recortaba el iris y se tapaba su lugar con «blanco del ojo»: en anime calza,
     * pero en una foto real el corte se notaba (la vista se veía «separada»). Así parece que el ojo gira, sin costuras.
     */
    private fun drawRealGaze(c: Canvas, bmp: android.graphics.Bitmap, es: AvatarCustom.EyeShape, ox: Float, oy: Float) {
        if (bmp.isRecycled) return
        val cols = es.xs.size
        if (cols < 3) return
        if (drawCutGaze(c, bmp, es, ox, oy)) return   // 👁️ (entrega 800) el iris completo
        // 👀 (23-nov-2026) Se mueve EL IRIS de verdad (antes se corría todo el ojo apenas un 7% y no se notaba)
        AvatarCustom.buildRealIris(bmp, es)
        if (drawRealIris(c, es, ox, oy)) return
        var eh = 1f
        for (q in 0 until cols) eh = max(eh, es.bot[q] - es.top[q])
        val ew = abs(es.xs[cols - 1] - es.xs[0]).coerceAtLeast(1f)
        val mvx = (gazeX * 1.6f).coerceIn(-1f, 1f) * ew * 0.07f
        val mvy = (gazeY * 1.6f).coerceIn(-1f, 1f) * eh * 0.10f * (1f - gazeDown) + downDrop(es) + mvx * es.slope   // 👇👁️ (968)
        slideEye(c, bmp, es, ox, oy, mvx, mvy)
    }

    /** Desliza suave todo el interior del ojo (iris y blanco juntos), con el borde difuminado. */
    private fun slideEye(c: Canvas, bmp: android.graphics.Bitmap, es: AvatarCustom.EyeShape, ox: Float, oy: Float, mvx: Float, mvy: Float) {
        if (abs(mvx) < 0.25f && abs(mvy) < 0.25f) return   // (mirando al frente: el ojo queda tal cual la foto)
        val cols = es.xs.size
        var eh = 1f
        for (q in 0 until cols) eh = max(eh, es.bot[q] - es.top[q])
        path.reset()
        for (q in 0 until cols) { val y = es.top[q] + (es.bot[q] - es.top[q]) * 0.16f; if (q == 0) path.moveTo(es.xs[q] + ox, y + oy) else path.lineTo(es.xs[q] + ox, y + oy) }
        for (q in cols - 1 downTo 0) path.lineTo(es.xs[q] + ox, es.bot[q] - (es.bot[q] - es.top[q]) * 0.14f + oy)
        path.close()
        path.computeBounds(realBounds, true)
        val pad = eh * 0.5f + abs(mvx) + abs(mvy)
        realBounds.inset(-pad, -pad)
        val sl = c.saveLayer(realBounds, null)
        c.drawBitmap(bmp, ox + mvx, oy + mvy, bmpPaint)
        val br = max(1f, eh * 0.18f)
        if (abs(br - realBlurR) > 0.5f) {   // (el difuminado se arma una sola vez por tamaño de ojo)
            realBlurR = br
            realMaskPaint.maskFilter = android.graphics.BlurMaskFilter(br, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        c.drawPath(path, realMaskPaint)
        c.restoreToCount(sl)
    }

    // 🧑 (23-nov-2026) para el iris real: el borde del ojo, apenas suave
    private val realEyeMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
    }
    private var realEyeBlurR = -1f

    /**
     * 👀 (23-nov-2026) PERSONA REAL: el ojo SIN iris (con su blanco de verdad) y encima el iris de la foto, corrido hacia
     * donde mira el avatar (a los lados, arriba y abajo). Todo queda dentro del ojo: los párpados tapan el iris como en un
     * ojo de verdad. Mirando al frente, el ojo queda tal cual la foto. false = no se pudo armar el iris (se usa lo de antes).
     */
    private fun drawRealIris(c: Canvas, es: AvatarCustom.EyeShape, ox: Float, oy: Float): Boolean {
        val base = es.realBase ?: return false
        val iris = es.realIris ?: return false
        if (base.isRecycled || iris.isRecycled) return false
        val cols = es.xs.size
        var eh = 1f
        for (q in 0 until cols) eh = max(eh, es.bot[q] - es.top[q])
        val ew = abs(es.xs[cols - 1] - es.xs[0]).coerceAtLeast(1f)
        // cuánto se mueve: a los lados hasta casi tocar la esquina del ojo; arriba/abajo, un poco
        // (sin salirse del ojo: hasta donde el iris llega a la esquina, de cada lado)
        val ex0 = min(es.xs[0], es.xs[cols - 1]); val ex1 = max(es.xs[0], es.xs[cols - 1])
        val gx = (gazeX * 1.6f).coerceIn(-1f, 1f)
        var lim = if (gx < 0f) es.realCx - ex0 - es.realR else ex1 - es.realCx - es.realR
        // (y no se mete en la esquina angosta del ojo, donde quedaría cortado: llega solo hasta donde el ojo todavía es
        //  bien abierto para el iris)
        run {
            var qc = 0
            for (q in 0 until cols) if (abs(es.xs[q] - es.realCx) < abs(es.xs[qc] - es.realCx)) qc = q
            val dir = if ((gx < 0f) == (es.xs[cols - 1] > es.xs[0])) -1 else 1
            var xe = es.xs[qc]
            var q = qc
            while (q in 0 until cols && es.bot[q] - es.top[q] >= es.realR * 1.3f) { xe = es.xs[q]; q += dir }
            lim = min(lim, abs(xe - es.realCx) - es.realR * 0.25f)
        }
        var maxX = lim.coerceIn(0f, ew * 0.18f)
        // (entrega 804: los dos ojos la misma distancia, la del que tiene menos espacio hacia ese lado)
        if (gx < 0f) es.realRoomL = maxX else es.realRoomR = maxX
        if (IRIS_TOGETHER) otherEye(es)?.let { maxX = min(maxX, if (gx < 0f) it.realRoomL else it.realRoomR) }
        val mvx = gx * maxX
        // (al mirar a un lado, si el párpado de ABAJO tapa el borde del iris más que mirando al frente, el iris sube lo
        //  justo para que su aureola se vea completa abajo; arriba lo puede tapar un poco más el párpado, como en un ojo
        //  de verdad)
        var lift = 0f
        if (abs(mvx) > 0.25f) {
            val r = es.realR
            fun colOf(x: Float): Int = ((x - ex0) / ew * cols - 0.5f).toInt().coerceIn(0, cols - 1)
            var eb = 0f; var et = 0f
            var u = -r * 0.95f
            while (u <= r * 0.95f) {
                val x = es.realCx + mvx + u
                if (x >= ex0 && x <= ex1) {
                    val qn = colOf(x); val qf = colOf(es.realCx + u)
                    val half = kotlin.math.sqrt(max(r * r - u * u, 0f))
                    val cb = es.realCy + half; val ct = es.realCy - half
                    eb = max(eb, max(0f, cb - es.bot[qn]) - max(0f, cb - es.bot[qf]))
                    et = max(et, max(0f, es.top[qn] - ct) - max(0f, es.top[qf] - ct))
                }
                u += 1f
            }
            lift = min(eb, max(0f, r * 0.35f - et))
        }
        val mvy = (gazeY * 1.6f).coerceIn(-1f, 1f) * eh * 0.14f * (1f - gazeDown) + gazeDown * 0.6f * es.realR + mvx * es.slope - lift   // 👇👁️ (968)
        if (abs(mvx) < 0.25f && abs(mvy) < 0.25f) return true   // (mirando al frente: el ojo queda tal cual la foto)
        path.reset()
        for (q in 0 until cols) { if (q == 0) path.moveTo(es.xs[q] + ox, es.top[q] + oy) else path.lineTo(es.xs[q] + ox, es.top[q] + oy) }
        for (q in cols - 1 downTo 0) path.lineTo(es.xs[q] + ox, es.bot[q] + oy)
        path.close()
        path.computeBounds(realBounds, true)
        realBounds.inset(-eh * 0.4f, -eh * 0.4f)
        val sl = c.saveLayer(realBounds, null)
        c.drawBitmap(base, es.realX + ox, es.realY + oy, bmpPaint)
        c.drawBitmap(iris, es.realX + ox + mvx, es.realY + oy + mvy, bmpPaint)
        val br = max(1f, eh * 0.04f)
        if (abs(br - realEyeBlurR) > 0.5f) {
            realEyeBlurR = br
            realEyeMaskPaint.maskFilter = android.graphics.BlurMaskFilter(br, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        // (el ojo y un borde finito alrededor: ahí va el blanco nuevo, que tapa los pedacitos del iris viejo junto al
        //  párpado; el iris que se mueve no pasa del ojo, así que no se sale)
        realEyeMaskPaint.strokeWidth = eh * 0.12f
        c.drawPath(path, realEyeMaskPaint)
        c.restoreToCount(sl)
        return true
    }

    private val realSrc = android.graphics.Rect()
    private val realDst = android.graphics.RectF()
    /** ✏️ (24-dic-2026, entrega 798) LID_INSIDE_LINE: en los ojos dibujados, el párpado (y su línea negra) queda recortado
     *  por la línea EXACTA que marcaste: no sube a la ceja ni se pasa por abajo o por los lados. false: como antes. */
    private val LID_INSIDE_LINE = true
    /** ✏️ (24-dic-2026, entrega 799) LID_INSIDE_LINE_REAL: lo mismo en los avatares guardados como «persona real» (ahí el
     *  párpado se armaba con franjas difuminadas: quedaba medio transparente y con una curva propia, no la tuya).
     *  Ahora es sólido y con tu línea. false: como antes. */
    private val LID_INSIDE_LINE_REAL = true
    private val lidInPoly = Path()
    private val lidInArea = Path()
    /** Agrega el punto (x, y) de la imagen, corrido igual que la cara en ese punto. */
    private fun lidInTo(p: Path, x: Float, y: Float, first: Boolean) {
        disp(x, y)
        if (first) p.moveTo(x + dOut[0], y + dOut[1]) else p.lineTo(x + dOut[0], y + dOut[1])
    }
    /** Rellena de piel lo que hay en [lidInArea], pero solo dentro de tu línea. */
    private fun lidInFill(c: Canvas) {
        if (lidInArea.op(lidInPoly, Path.Op.INTERSECT)) c.drawPath(lidInArea, fill)
        else { c.save(); c.clipPath(lidInPoly); c.drawPath(lidInArea, fill); c.restore() }
    }
    /** 👁️ (24-dic-2026, entrega 802) ONLY_UPPER_LID: en las imágenes propias solo se mueve el párpado de ARRIBA. Antes, con
     *  algunas expresiones (sonrisa, enojo…), subía también uno de piel desde abajo. false: como antes. */
    private val ONLY_UPPER_LID = true
    /** 〰️ (24-dic-2026, entrega 801) LID_WITH_LASH: la pestaña de ARRIBA que quedó dentro de tu línea baja junto con el
     *  párpado (la de abajo no se toca). Los ojos sin pestaña siguen solo con el párpado. false: como antes. */
    private val LID_WITH_LASH = true
    private val LM_X = 24                                  // cuadritos de la malla (a lo ancho y a lo alto)
    private val LM_Y = 4
    private val lashV = FloatArray((LM_X + 1) * 2 * 2)
    private val lidSkinV = FloatArray((LM_X + 1) * (LM_Y + 1) * 2)
    /** 👁️ (25-dic-2026, entrega 811) LID_FROM_LINE: en el ojo marcado por fuera se mueve el párpado de VERDAD: la piel que hay entre
     *  tu línea de arriba y la pestaña se estira hacia abajo desde esa línea (y al abrir vuelve), y la piel entre el ojo y tu línea
     *  de abajo sube un poquito al cerrar y con los gestos (sonrisa…). false: como en la entrega 810. */
    private val LID_FROM_LINE = true
    private val foldV = FloatArray((IrisCut.FOLD_N + 1) * 4 * 2)
    private val foldA = FloatArray(IrisCut.FOLD_N + 1)
    private val foldB = FloatArray(IrisCut.FOLD_N + 1)
    private val foldEdge = FloatArray(IrisCut.FOLD_N + 1)
    private val foldRise = FloatArray(IrisCut.FOLD_N + 1)
    private val foldPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    /** Estira [b] entre las alturas [foldA] y [foldB] (medidas de la imagen), siguiendo el movimiento de la cara. */
    private fun foldStrip(c: Canvas, k: IrisCut.Cut, b: android.graphics.Bitmap, alpha: Float) {
        val n = IrisCut.FOLD_N; var q = 0
        for (j in 0..3) for (i in 0..n) {
            val x = k.x0 + k.w * i / n.toFloat(); val y = k.y0 + foldA[i] + (max(foldB[i], foldA[i]) - foldA[i]) * j / 3f
            disp(x, y); foldV[q++] = x + dOut[0]; foldV[q++] = y + dOut[1]
        }
        foldPaint.alpha = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
        c.drawBitmapMesh(b, n, 3, foldV, 0, null, 0, foldPaint)
    }
    /** ✂️ (25-dic-2026, entrega 819) Dibuja un parche de piel [b] del ojo [d] en su lugar, siguiendo el movimiento de la cara. */
    private fun drawTips(c: Canvas, d: IrisCut.Tips, b: android.graphics.Bitmap, alpha: Float) {
        if (b.isRecycled || alpha <= 0f) return
        var q = 0
        for (j in 0..8) for (i in 0..12) {
            val x = d.x0 + d.w * i / 12f; val y = d.y0 + d.h * j / 8f
            disp(x, y); foldV[q++] = x + dOut[0]; foldV[q++] = y + dOut[1]
        }
        foldPaint.alpha = (alpha * 255f + 0.5f).toInt().coerceIn(0, 255)
        c.drawBitmapMesh(b, 12, 8, foldV, 0, null, 0, foldPaint)
    }
    /** Los pedazos de pestaña que quedaron FUERA de tu línea se ven como piel (siempre, también con el ojo abierto). */
    private fun drawOuterTips(c: Canvas, bmp: android.graphics.Bitmap, es: AvatarCustom.EyeShape) {
        if (!LID_FROM_LINE || !LID_WITH_LASH) return
        AvatarCustom.buildCut(bmp, es)
        val d = es.cut?.lid?.fold?.tips ?: return; val b = es.foldTips ?: return
        drawTips(c, d, b, 1f)
    }
    /** 👁️ (25-dic-2026, entrega 818) LASH_FOLD: baja la pestaña original completa, con sus pelitos. false: la franja lisa de la 817. */
    private val LASH_FOLD = true
    /** Dibuja la pestaña [b]: [yOf] dice a qué altura (de la imagen) va cada altura del dibujo, en cada punto a lo ancho. */
    private inline fun lashMesh(c: Canvas, k: IrisCut.Cut, b: android.graphics.Bitmap, n: Int, paint: Paint = bmpPaint, yOf: (Int, Float) -> Float) {
        var q = 0
        for (j in 0..3) for (i in 0..n) {
            val x = k.x0 + k.w * i / n.toFloat(); disp(x, k.y0 + foldEdge[i])
            foldV[q++] = x + dOut[0]; foldV[q++] = k.y0 + yOf(i, k.h * j / 3f) + dOut[1]
        }
        c.drawBitmapMesh(b, n, 3, foldV, 0, null, 0, paint)
    }
    // 🪮 (1-ene-2027, entrega 948) LOS PELITOS DE LA PESTAÑA al cerrar el ojo (ver [LashHairs]), en los tres avatares
    private val hairSet = LashHairs.make(36, 11); private val hairSetFine = LashHairs.make(30, 77)
    private val hairSetBlue = LashHairs.make(24, 11); private val hairSetEmo = LashHairs.make(7, 5); private val hairSetTap = LashHairs.make(18, 11)
    private val hairPath = Path(); private val hairPts = FloatArray(LashHairs.PTS * 2)
    private val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    // 🎨 (entrega 950) la pestaña de la foto se va tiñendo del color del pelo apenas empieza a bajar (de a poco, para que no salte el color)
    private val tonePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private var toneKey = -1
    private fun lashPaint(v: Float): Paint {
        val tone = cf?.lashTone ?: 0; if (tone == 0) return bmpPaint
        val a = (ease01((v - 0.03f) / 0.27f) * 20f + 0.5f).toInt(); val key = (tone and 0xFFFFFF) * 32 + a
        if (key != toneKey) { toneKey = key; val dk = darker(tone, 0.84f); tonePaint.colorFilter = if (a == 0) null else
            android.graphics.PorterDuffColorFilter(Color.argb(a * 47 / 4, Color.red(dk), Color.green(dk), Color.blue(dk)), android.graphics.PorterDuff.Mode.SRC_ATOP) }
        return tonePaint
    }
    private fun hairAdd(dx: Float, dy: Float) {
        for (q in 0 until LashHairs.PTS) { val x = hairPts[q * 2] + dx; val y = hairPts[q * 2 + 1] + dy; if (q == 0) hairPath.moveTo(x, y) else hairPath.lineTo(x, y) }
        hairPath.close()
    }
    /** Pelitos sobre una línea dibujada ([px], [py]: de 0 = izquierda a 1 = derecha). [lid] = cuánto bajó el párpado. */
    private inline fun drawCurveHairs(c: Canvas, set: Array<LashHairs.Hair>, innerLeft: Boolean, len: Float, wide: Float, lid: Float, color: Int, face: Boolean, px: (Float) -> Float, py: (Float) -> Float) {
        val t = ease01((lid - 0.2f) / 0.55f); if (!LashHairs.ON || t < 0.05f) return
        hairPath.reset()
        LashHairs.onCurve(set, innerLeft, len, wide, t, hairPts, px, py) { x, y -> if (face) { disp(x, y); hairAdd(dOut[0], dOut[1]) } else hairAdd(0f, 0f) }
        hairPaint.color = Color.argb((Color.alpha(color) * min(1f, t * 3f)).toInt(), Color.red(color), Color.green(color), Color.blue(color))
        c.drawPath(hairPath, hairPaint)
    }
    private fun drawFoldHairs(c: Canvas, k: IrisCut.Cut, d: IrisCut.Fold, es: AvatarCustom.EyeShape, v: Float) {
        val b = d.brush ?: return; val n = IrisCut.FOLD_N; val t = ease01((v - 0.2f) / 0.55f)
        if (!LashHairs.ON || t < 0.05f || b.size < n + 8) return
        // (los dos ojos con pelitos del mismo largo; la nariz está del lado del otro ojo)
        val o = otherEye(es)?.cut; val ob = o?.lid?.fold?.brush; val len = if (o != null && ob != null && ob.size == b.size) (b[n + 1] / k.w + ob[n + 1] / o.w) / 2f * k.w else b[n + 1]
        val innerLeft = if (o != null) o.cx < k.cx else b[n + 2] > 0f; val wide = (b[n + 4] - b[n + 3]) * 0.0135f
        for (layer in 0..1) {
            hairPath.reset()
            LashHairs.each(if (layer == 0) hairSetFine else hairSet, k.w, foldEdge, b, innerLeft, len * (if (layer == 0) 0.78f else 1f), wide * (if (layer == 0) 0.62f else 1f), t, hairPts) { x, y ->
                disp(k.x0 + x, k.y0 + y); hairAdd(k.x0 + dOut[0], k.y0 + dOut[1]) }
            val tone = (cf?.lashTone ?: 0).let { if (it != 0 && layer == 0) darker(it, 0.76f) else it }; val al = (min(1f, t * 3f) * (if (layer == 0) 190f else 255f)).toInt()
            hairPaint.color = if (tone != 0) Color.argb(al, Color.red(tone), Color.green(tone), Color.blue(tone)) else Color.argb(al, b[n + 5].toInt().coerceIn(0, 255), b[n + 6].toInt().coerceIn(0, 255), b[n + 7].toInt().coerceIn(0, 255))
            c.drawPath(hairPath, hairPaint)
        }
    }
    /** Dibuja el párpado de verdad. false = este ojo no se marcó por fuera (sigue el dibujo de siempre). */
    private fun drawLidFold(c: Canvas, bmp: android.graphics.Bitmap, es: AvatarCustom.EyeShape, lid: Float, gesture: Float): Boolean {
        if (!LID_FROM_LINE || !LID_WITH_LASH) return false
        AvatarCustom.buildCut(bmp, es)
        val k = es.cut ?: return false; val d = k.lid?.fold ?: return false
        // (los dos ojos iguales: si uno no se marcó por fuera, los dos con el dibujo de siempre)
        otherEye(es)?.let { o -> AvatarCustom.buildCut(bmp, o); if (o.foldOwn == null) return false }
        val own = es.foldOwn ?: return false; val smooth = es.foldSmooth ?: return false; val lash = es.lashBmp ?: return false
        if (own.isRecycled || smooth.isRecycled || lash.isRecycled) return false
        val low = es.foldLow?.takeIf { !it.isRecycled }
        val n = IrisCut.FOLD_N; val v = if (lid > 0.02f) lid.coerceIn(0f, 1f) else 0f; val g = gesture.coerceIn(0f, 1f)
        for (i in 0..n) {
            foldRise[i] = if (low == null) 0f else min((d.close[i] - d.open[i]) * (0.07f * v + 0.2f * g), (d.bot[i] - d.close[i]) * 0.6f)
            foldEdge[i] = d.open[i] + (d.close[i] - foldRise[i] - d.open[i]) * v
        }
        // 1) la piel de abajo, desde tu línea de abajo hacia el ojo
        if (low != null && (v > 0f || g > 0.02f)) {
            for (i in 0..n) { foldA[i] = d.close[i] - foldRise[i]; foldB[i] = d.bot[i] }
            foldStrip(c, k, low, 1f)
        }
        if (v <= 0f) return true
        // 2) el párpado de arriba, estirado desde tu línea hasta la pestaña; al cerrarse va quedando liso
        // (entrega 816: las puntas de la pestaña se esconden apenas empieza a bajar, y las que se salían de tu línea se tapan)
        val clean = es.foldHair?.takeIf { !it.isRecycled }; val gone = ((v - 0.02f) / 0.04f).coerceIn(0f, 1f)
        es.foldRim?.let { rim -> d.tips?.let { drawTips(c, it, rim, gone) } }
        es.foldCap?.takeIf { !it.isRecycled }?.let { cap ->
            for (i in 0..n) { foldA[i] = 0f; foldB[i] = d.capH.toFloat() }
            foldStrip(c, k, cap, if (es.photo) ease01((v - 0.02f) / 0.10f) else gone)
        }
        for (i in 0..n) { foldA[i] = d.top[i]; foldB[i] = foldEdge[i] - (if (clean != null) 0f else 1f) }
        foldStrip(c, k, own, 1f)
        val z = (if (clean != null) (v - 0.02f) / 0.1f else (v - 0.03f) / 0.4f).coerceIn(0f, 1f)
        if (z > 0f) foldStrip(c, k, smooth, z * z * (3f - 2f * z))
        // 🌫️ (1-ene-2027, entrega 954) la línea de expresión de arriba se va poniendo más tenue a medida que se cierra
        es.foldVeil?.takeIf { !it.isRecycled }?.let { veil ->
            for (i in 0..n) { foldA[i] = 0f; foldB[i] = d.capH.toFloat() }
            foldStrip(c, k, veil, ease01((v - 0.05f) / 0.6f))
        }
        // 3) su pestaña, pegada al borde del párpado
        val th = d.thick; val turn = LASH_FOLD && clean != null && th != null
        if (turn && clean != null && th != null) {
            // 👁️ (entrega 818) la pestaña ORIGINAL entera baja con el párpado y se va doblando: abierta apunta hacia arriba y, al
            //    cerrar, los mismos pelitos quedan hacia abajo (como en una persona). Encima del párpado no queda ninguno.
            val sf = if (v < 0.2f) 1f - ease01(v / 0.2f) else -0.8f * ease01((v - 0.2f) / 0.55f)
            val pt = lashPaint(v)                                // 🎨 (entrega 950) del color del pelo de la persona
            if (pt !== bmpPaint) pt.alpha = (255f * (1f - 0.34f * ((lumOf(cf?.lashTone ?: 0) - 60f) / 80f).coerceIn(0f, 1f) * ease01((v - 0.2f) / 0.4f))).toInt()      // (rubia: lo macizo más suave, mandan los pelitos)
            if (abs(sf) > 0.03f) lashMesh(c, k, clean, n, pt) { i, y ->
                if (sf > 0f) foldEdge[i] - (d.open[i] - y) * sf
                else foldEdge[i] - 1.2f + (d.open[i] - th[i] * 0.42f * (-sf / 0.8f) - y) * -sf
            }
            val bs = 1f - 0.7f * ease01((v - 0.12f) / 0.4f)      // (la raíz se afina: lo grueso ya va en la pestaña que baja)
            if (pt !== bmpPaint) pt.alpha = 255
            lashMesh(c, k, lash, n, pt) { i, y -> foldEdge[i] - (d.open[i] - y) * bs }
            drawFoldHairs(c, k, d, es, v)
        } else {
            if (clean != null && gone < 1f) { foldPaint.alpha = ((1f - gone) * 255f).toInt(); lashMesh(c, k, clean, n, foldPaint) { i, y -> foldEdge[i] - d.open[i] + y } }
            lashMesh(c, k, lash, n) { i, y -> foldEdge[i] - d.open[i] + y }
        }
        return true
    }

    /** Dibuja el párpado bajando con su pestaña. false = este ojo no tiene pestaña (o tu línea no la tomó). */
    private fun drawLidLash(c: Canvas, bmp: android.graphics.Bitmap, es: AvatarCustom.EyeShape, lid: Float): Boolean {
        if (!LID_WITH_LASH) return false
        AvatarCustom.buildCut(bmp, es)
        val k = es.cut ?: return false; val l = k.lid?.takeIf { it.hasLash } ?: return false
        // (los dos ojos iguales: si solo a uno se le encontró pestaña, ninguno la usa)
        otherEye(es)?.let { o -> AvatarCustom.buildCut(bmp, o); if (o.cut?.lid?.hasLash != true) return false }
        val lash = es.lashBmp ?: return false; val skin = es.lidSkinBmp ?: return false
        if (lash.isRecycled || skin.isRecycled) return false
        val v = lid.coerceIn(0f, 1f)
        fun col(i: Int): Int = (k.w * i / LM_X).coerceIn(0, k.w - 1)
        // 1) la piel, desde arriba hasta donde va el párpado
        lidInArea.reset()
        lidInTo(lidInArea, k.x0.toFloat(), k.y0.toFloat(), true)
        lidInTo(lidInArea, (k.x0 + k.w).toFloat(), k.y0.toFloat(), false)
        for (i in LM_X downTo 0) {
            val q = col(i)
            lidInTo(lidInArea, k.x0 + k.w * i / LM_X.toFloat(), k.y0 + l.open[q] + (l.close[q] - l.open[q]) * v - 2.2f, false)
        }
        lidInArea.close()
        var n = 0
        for (j in 0..LM_Y) for (i in 0..LM_X) {
            val x = k.x0 + k.w * i / LM_X.toFloat(); val y = k.y0 + k.h * j / LM_Y.toFloat()
            disp(x, y); lidSkinV[n++] = x + dOut[0]; lidSkinV[n++] = y + dOut[1]
        }
        c.save(); c.clipPath(lidInArea)
        c.drawBitmapMesh(skin, LM_X, LM_Y, lidSkinV, 0, null, 0, bmpPaint)
        c.restore()
        // 2) su pestaña, corrida hacia abajo junto con el borde del párpado
        n = 0
        for (j in 0..1) for (i in 0..LM_X) {
            val q = col(i); val x = k.x0 + k.w * i / LM_X.toFloat()
            val y = k.y0 + k.h * j + (l.close[q] - l.open[q]) * v
            disp(x, k.y0 + l.open[q] + (l.close[q] - l.open[q]) * v)
            lashV[n++] = x + dOut[0]; lashV[n++] = y + dOut[1]
        }
        c.drawBitmapMesh(lash, LM_X, 1, lashV, 0, null, 0, bmpPaint)
        return true
    }

    /** 👁️ (24-dic-2026, entrega 804) LID_SKIN_AROUND: el párpado SIN pestaña se pinta con los tonos de la piel de alrededor de
     *  ese ojo (cualquier piel, foto o dibujo), con la forma exacta de tu línea. false: el color parejo de antes. */
    private val LID_SKIN_AROUND = true
    private val lidShaderM = android.graphics.Matrix()
    /** Prepara la piel de alrededor como «pintura» del párpado. null = no se pudo (color parejo). */
    private fun lidSkinShader(bmp: android.graphics.Bitmap, es: AvatarCustom.EyeShape): Shader? {
        if (!LID_SKIN_AROUND) return null
        AvatarCustom.buildCut(bmp, es)
        val k = es.cut ?: return null; val b = es.lidPlainBmp ?: return null
        if (b.isRecycled) return null
        // (los dos ojos iguales: si al otro no se le pudo sacar la piel, los dos con el color parejo)
        otherEye(es)?.let { o -> AvatarCustom.buildCut(bmp, o); if (o.lidPlainBmp == null) return null }
        val sh = es.lidPlainShader ?: android.graphics.BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also { es.lidPlainShader = it }
        disp(k.cx, k.cy)
        lidShaderM.setTranslate(k.x0 + dOut[0], k.y0 + dOut[1])
        val lean = if (kHeadOnly) danceTilt + headTilt else 0f
        if (lean != 0f) lidShaderM.postRotate(Math.toDegrees(lean.toDouble()).toFloat(), k.cx + dOut[0], k.cy + dOut[1])   // 🙆 (961)
        sh.setLocalMatrix(lidShaderM)
        return sh
    }

    private fun drawLidInside(c: Canvas, es: AvatarCustom.EyeShape, lid: Float, low: Float, eh: Float, pad: Float,
                              real: Boolean, bmp: android.graphics.Bitmap) {
        drawOuterTips(c, bmp, es)                                // ✂️ (entrega 819)
        if ((lid > 0.02f || eLow > 0.02f) && drawLidFold(c, bmp, es, lid, eLow)) return   // 👁️ (entrega 811) el párpado de verdad
        if (lid <= 0.02f && low <= 0.02f) return
        val withLash = lid > 0.02f && drawLidLash(c, bmp, es, lid)   // 〰️ (entrega 801) el párpado con su propia pestaña
        if (withLash && low <= 0.02f) return
        // (persona real: el mismo color de piel que ya usaba su párpado)
        if (real) AvatarCustom.findLidSource(bmp, es)
        val skin = if (real && es.lidOk) es.lidColor else es.skin
        val cols = es.xs.size; val last = cols - 1
        // tu línea, tal cual la dibujaste
        lidInPoly.reset()
        for (i in 0 until es.poly.size / 2) lidInTo(lidInPoly, es.poly[i * 2], es.poly[i * 2 + 1], i == 0)
        lidInPoly.close()
        val x0 = es.xs[0] - pad; val x1 = es.xs[last] + pad   // (de sobra a los lados: lo corta tu línea)
        if (lid > 0.02f && !withLash) {
            // (al cerrarse del todo baja un poco de más, para tapar hasta el borde; lo que sobra lo corta tu línea)
            val extra = pad * ((lid - 0.85f) / 0.15f).coerceIn(0f, 1f)
            var yTop = Float.MAX_VALUE; var yBot = -Float.MAX_VALUE
            for (q in 0 until cols) { yTop = min(yTop, es.top[q]); yBot = max(yBot, es.bot[q]) }
            lidInArea.reset()
            lidInTo(lidInArea, x0, es.top[0] - pad, true)
            for (q in 0 until cols) lidInTo(lidInArea, es.xs[q], es.top[q] - pad, false)
            lidInTo(lidInArea, x1, es.top[last] - pad, false)
            lidInTo(lidInArea, x1, es.top[last] + (es.bot[last] - es.top[last]) * lid + extra, false)
            for (q in last downTo 0) lidInTo(lidInArea, es.xs[q], es.top[q] + (es.bot[q] - es.top[q]) * lid + extra, false)
            lidInTo(lidInArea, x0, es.top[0] + (es.bot[0] - es.top[0]) * lid + extra, false)
            lidInArea.close()
            fill.color = Color.BLACK
            fill.shader = lidSkinShader(bmp, es) ?: LinearGradient(0f, yTop, 0f, yBot, skin, darker(skin, if (real) 0.9f else 0.88f), Shader.TileMode.CLAMP)
            lidInFill(c); fill.shader = null
            // pestañas: la línea negra, apoyada por DENTRO de tu línea
            val tone = if (real) cf?.lashTone ?: 0 else 0            // 🎨 (entrega 950)
            if (real) { val dk = if (tone != 0) darker(tone, 0.84f) else darker(es.skin, 0.45f); stroke.color = Color.argb(if (tone != 0) 200 else 140, Color.red(dk), Color.green(dk), Color.blue(dk)); stroke.strokeWidth = max(1f, eh * 0.05f) }
            else { stroke.color = es.line; stroke.strokeWidth = max(1.5f, eh * 0.12f) }
            val up = stroke.strokeWidth * 0.5f
            lidInArea.reset()
            for (q in 0 until cols) lidInTo(lidInArea, es.xs[q], es.top[q] + (es.bot[q] - es.top[q]) * lid - up, q == 0)
            c.save(); c.clipPath(lidInPoly); c.drawPath(lidInArea, stroke); c.restore()
            if (real) { val wd = es.xs[last] - es.xs[0]; val dk = if (tone != 0) tone else darker(es.skin, 0.28f)           // 🪮 (948)
                drawCurveHairs(c, hairSetTap, otherEye(es)?.let { it.xs[0] < es.xs[0] } ?: (es.xs[0] > bmp.width * 0.5f), wd * 0.07f, wd * 0.013f, lid, Color.argb(215, Color.red(dk), Color.green(dk), Color.blue(dk)), true,
                    { q -> es.xs[0] + wd * q }, { q -> val f = q * last; val i = f.toInt().coerceAtMost(last - 1); val z = f - i; val a = es.top[i] + (es.top[i + 1] - es.top[i]) * z; val e = es.bot[i] + (es.bot[i + 1] - es.bot[i]) * z; a + (e - a) * lid - up }) }
        }
        if (low > 0.02f) {
            // párpado de abajo que sube (sonrisa)
            lidInArea.reset()
            lidInTo(lidInArea, x0, es.bot[0] - (es.bot[0] - es.top[0]) * low, true)
            for (q in 0 until cols) lidInTo(lidInArea, es.xs[q], es.bot[q] - (es.bot[q] - es.top[q]) * low, false)
            lidInTo(lidInArea, x1, es.bot[last] - (es.bot[last] - es.top[last]) * low, false)
            lidInTo(lidInArea, x1, es.bot[last] + pad, false)
            for (q in last downTo 0) lidInTo(lidInArea, es.xs[q], es.bot[q] + pad, false)
            lidInTo(lidInArea, x0, es.bot[0] + pad, false)
            lidInArea.close()
            fill.color = skin; lidInFill(c)
        }
    }

    // (el párpado de persona real: primero su forma, después el color solo adentro de la forma —SRC_IN—; antes se
    //  usaba DST_IN, que no borra lo de afuera de la forma, y el párpado salía CUADRADO)
    private val realLidMaskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val realLidFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
    }
    private var realLidBlurR = -1f

    /**
     * 👁️ (22-nov-2026) PERSONA REAL: el párpado (ya armado en [path]) se rellena con la PIEL DE VERDAD de la foto: la que
     * está justo arriba del ojo (sin llegar a las pestañas), estirada hacia abajo hasta donde baja el párpado. Así tiene
     * el mismo tono, sombras y textura de la persona, sea cual sea su piel. Encima, una sombra suave hacia las pestañas.
     * false = no se pudo (muy cerca del borde de la imagen): se usa el color parejo de antes.
     */
    private fun drawRealLid(c: Canvas, bmp: android.graphics.Bitmap, es: AvatarCustom.EyeShape, lid: Float, pad: Float,
                            eh: Float, ox: Float, oy: Float): Boolean {
        if (bmp.isRecycled) return false
        val cols = es.xs.size
        if (cols < 3) return false
        var minTop = Float.MAX_VALUE; var lidBot = -Float.MAX_VALUE
        for (q in 0 until cols) {
            minTop = min(minTop, es.top[q])
            lidBot = max(lidBot, es.top[q] + (es.bot[q] - es.top[q]) * lid)
        }
        if (lid > 0.9f) lidBot += pad * 0.5f
        val x0 = min(es.xs[0], es.xs[cols - 1]) - pad * 0.3f
        val x1 = max(es.xs[0], es.xs[cols - 1]) + pad * 0.3f
        // 👁️ (23-nov-2026) el párpado cerrado: con forma de PÁRPADO (no cuadrado). Sube un poco por encima del ojo en el
        //    medio y se junta en las puntas; arriba se funde SUAVE con la piel (tapa las pestañas de arriba) y abajo
        //    termina en la línea de las pestañas. Del color de la piel clara de alrededor, un poquito más oscuro abajo.
        AvatarCustom.findLidSource(bmp, es)
        if (!es.lidOk) return false
        val colN = es.xs.size
        val dxc = abs(es.xs[colN - 1] - es.xs[0]) / colN
        val up = eh * 0.45f * (lid / 0.6f).coerceIn(0f, 1f)   // (al cerrarse del todo tapa las pestañas de arriba)
        var bTop = Float.MAX_VALUE; var bBot = -Float.MAX_VALUE
        val te = FloatArray(colN); val le = FloatArray(colN)
        for (q in 0 until colN) {
            val sq = Math.pow(sin(PI.toFloat() * (q + 0.5f) / colN).toDouble(), 0.8).toFloat()
            te[q] = es.top[q] - up * sq
            le[q] = es.top[q] + (es.bot[q] - es.top[q]) * lid + (if (lid > 0.9f) pad * 0.5f else 0f)
            bTop = min(bTop, te[q]); bBot = max(bBot, le[q])
        }
        val blur = max(1f, eh * 0.04f)
        realBounds.set(min(es.xs[0], es.xs[colN - 1]) - dxc * 2f + ox, bTop - blur * 3f + oy,
            max(es.xs[0], es.xs[colN - 1]) + dxc * 2f + ox, bBot + blur * 3f + oy)
        val sl = c.saveLayer(realBounds, null)
        // 1) la forma: columna por columna, transparente arriba (se funde con la piel) y entera más abajo
        if (abs(blur - realLidBlurR) > 0.5f) {
            realLidBlurR = blur
            realLidMaskPaint.maskFilter = android.graphics.BlurMaskFilter(blur, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        for (q in 0 until colN) {
            if (le[q] - te[q] < 0.5f) continue
            val fade = max(1f, min((le[q] - te[q]) * 0.5f, up * 0.7f))
            realLidMaskPaint.shader = LinearGradient(0f, te[q] + oy, 0f, te[q] + fade + oy, Color.TRANSPARENT, Color.WHITE, Shader.TileMode.CLAMP)
            c.drawRect(es.xs[q] - dxc / 2f - 0.5f + ox, te[q] + oy, es.xs[q] + dxc / 2f + 0.5f + ox, le[q] + oy, realLidMaskPaint)
        }
        realLidMaskPaint.shader = null
        // 2) el color de la piel, solo dentro de esa forma (un poquito más oscuro hacia las pestañas)
        realLidFillPaint.shader = LinearGradient(0f, bTop + oy, 0f, bBot + oy, es.lidColor, darker(es.lidColor, 0.9f), Shader.TileMode.CLAMP)
        c.drawRect(realBounds, realLidFillPaint)
        realLidFillPaint.shader = null
        c.restoreToCount(sl)
        return true
    }

    // 🔥 ¿Qué puntos de la malla son CABELLO? (1 = cabello, 0 = piel: frente, cara). Se calcula una vez por avatar.
    private var hairFor: AvatarCustom.Face? = null
    private var hairW: FloatArray? = null

    /**
     * Compara cada punto de la malla con los colores de la piel del personaje (mejillas y nariz, de los dos lados:
     * Vegeta tiene un lado claro y otro con sombra). Lo que se parece a la piel no flamea; el cabello sí.
     */
    private fun hairMask(f: AvatarCustom.Face, e1x: Float, e1y: Float, e2x: Float, e2y: Float, mx: Float, my: Float, d: Float): FloatArray? {
        if (hairFor === f) return hairW
        hairFor = f; hairW = null
        val bmp = f.bitmap
        if (bmp.isRecycled) return null
        val bw = bmp.width; val bh = bmp.height
        fun px(x: Float, y: Float): Int = bmp.getPixel(x.toInt().coerceIn(0, bw - 1), y.toInt().coerceIn(0, bh - 1))
        // colores de piel: mejillas (bajo cada ojo) y nariz, más la frente justo encima de cada ojo
        val skin = ArrayList<Int>()
        val ecx = (e1x + e2x) / 2; val ecy = (e1y + e2y) / 2
        for ((ex, ey) in listOf(e1x to e1y, e2x to e2y)) {
            for (k in 0..2) skin += px(ex + (k - 1) * 0.08f * d, ey + 0.30f * d + k * 0.05f * d)
            skin += px(ex, ey - 0.42f * d)
        }
        skin += px(ecx, (ecy + my) / 2); skin += px(ecx, ecy - 0.5f * d)
        val sk = skin.filter { Color.alpha(it) > 200 && lumOf(it) > 45f }
        if (sk.isEmpty()) return null
        // distancia que se fija más en el TONO que en el brillo (el pelo claro de Vegeta y su piel clara se parecen en brillo)
        fun dist(a: Int, b: Int): Float {
            val ar = Color.red(a); val ag = Color.green(a); val ab = Color.blue(a)
            val br = Color.red(b); val bg = Color.green(b); val bb = Color.blue(b)
            val d1: Float = 2f * ((ar - ag) - (br - bg)).toFloat(); val d2: Float = 2f * ((ag - ab) - (bg - bb)).toFloat()
            val d3: Float = 0.6f * (lumOf(a) - lumOf(b))
            return kotlin.math.sqrt((d1 * d1 + d2 * d2 + d3 * d3).toDouble()).toFloat()
        }
        val n = MESH + 1
        val raw = FloatArray(n * n)
        val cell = max(bw, bh).toFloat() / MESH
        for (j in 0 until n) for (i in 0 until n) {
            val x = bw.toFloat() * i / MESH; val y = bh.toFloat() * j / MESH
            var skinVotes = 0; var tot = 0
            for (sy in -1..1) for (sx in -1..1) {
                val c = px(x + sx * cell * 0.33f, y + sy * cell * 0.33f)
                if (Color.alpha(c) < 100) continue
                tot++
                if (lumOf(c) < 60f) continue          // (las líneas negras no cuentan)
                if (sk.any { dist(c, it) < 48f }) skinVotes++
            }
            raw[j * n + i] = if (tot == 0) 1f else if (skinVotes * 3 >= tot) 0f else 1f
        }
        // al lado de la piel el pelo se mueve menos (para que el borde de la frente no se deforme)
        val out = FloatArray(n * n)
        for (j in 0 until n) for (i in 0 until n) {
            var v = raw[j * n + i]
            if (v > 0f) for (dj in -1..1) for (di in -1..1) {
                val ii = i + di; val jj = j + dj
                if (ii in 0 until n && jj in 0 until n && raw[jj * n + ii] == 0f) v = min(v, 0.35f)
            }
            out[j * n + i] = v
        }
        hairW = out
        return out
    }

    private fun lumOf(c: Int) = Color.red(c) * 0.3f + Color.green(c) * 0.59f + Color.blue(c) * 0.11f

    // 🎨 (23-nov-2026) EL COLOR DEL CABELLO del anime (para los puntitos y las líneas circulares cuando no hay aura).
    //    Se mira la parte de ARRIBA de la cabeza (donde empieza el dibujo), se dejan afuera las líneas negras y los
    //    brillos, y se toma el tono del medio. Si el cabello es NEGRO (o muy oscuro), queda el AZUL de siempre.
    //    Solo anime (las fotos de personas reales siguen como antes). Una vez por avatar.
    private var hairColorFor: AvatarCustom.Face? = null
    private var hairColorVal: Int? = null
    private fun hairColorOf(f: AvatarCustom.Face, e1x: Float, e1y: Float, e2x: Float, e2y: Float, d: Float) {
        if (hairColorFor === f) return
        hairColorFor = f; hairColorVal = null
        if (f.real || !f.cutout) return   // (solo anime recortado: con fondo, lo de arriba sería el fondo, no el pelo)
        hairColorVal = runCatching {
            val bmp = f.bitmap
            if (bmp.isRecycled) return@runCatching null
            val bw = bmp.width; val bh = bmp.height
            fun px(x: Float, y: Float): Int = bmp.getPixel(x.toInt().coerceIn(0, bw - 1), y.toInt().coerceIn(0, bh - 1))
            val ecy = (e1y + e2y) / 2
            // la parte de ARRIBA de la cabeza (en un anime, eso es cabello): desde donde empieza el dibujo hasta un
            // tercio del camino a los ojos (así no entra la frente, que en algunos personajes es del mismo tono del pelo)
            val x0 = min(e1x, e2x) - 1.6f * d; val x1 = max(e1x, e2x) + 1.6f * d
            val stepX = max(1f, (x1 - x0) / 40f)
            var yTop = -1f
            run {
                var y = 0f
                while (y < ecy && yTop < 0f) {
                    var x = x0
                    while (x < x1) { if (Color.alpha(px(x, y)) > 200) { yTop = y; break }; x += stepX }
                    y += max(1f, ecy / 200f)
                }
            }
            if (yTop < 0f) return@runCatching null
            val yBot = yTop + (ecy - yTop) * 0.35f
            if (yBot <= yTop + 2f) return@runCatching null
            val stepY = max(1f, (yBot - yTop) / 30f)
            val hair = ArrayList<Int>()
            var y = yTop
            while (y < yBot) {
                var x = x0
                while (x < x1) {
                    val c = px(x, y)
                    if (Color.alpha(c) > 200) hair += c
                    x += stepX
                }
                y += stepY
            }
            if (hair.size < 20) return@runCatching null
            // sin las líneas negras del dibujo (lo más oscuro) y sin los brillos (lo más claro): el tono del medio
            val sorted = hair.sortedBy { lumOf(it) }
            val mid = sorted.subList(sorted.size * 35 / 100, max(sorted.size * 85 / 100, sorted.size * 35 / 100 + 1))
            var r = 0; var g = 0; var b = 0
            for (c in mid) { r += Color.red(c); g += Color.green(c); b += Color.blue(c) }
            val col = Color.rgb(r / mid.size, g / mid.size, b / mid.size)
            // cabello negro o casi negro → el azul de siempre
            if (lumOf(col) < 60f) Color.rgb(70, 150, 255) else col
        }.getOrNull()
    }

    /** El color del cabello del anime en uso (null = no hay, o es foto real). */
    private fun hairTint(): Int? {
        val f = AvatarCustom.face ?: return null
        return if (hairColorFor === f) hairColorVal else null
    }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    // 🔥 (2-dic-2026) AVATAR PERSONALIZADO MÁS LIVIANO (el Monitor de calor mostró 7–9 ms por cuadro con relieve 3D):
    //    1) lo que queda lejos de un rasgo (más de 4 «anchos» de distancia) ya no calcula la curva: su efecto es menor
    //       que una millonésima de píxel, así que se ve IGUAL.
    //    2) los movimientos que en este cuadro valen cero (cejas quietas, boca cerrada, sin sonrisa) no se calculan.
    //    3) el relieve 3D de cada punto de la malla se calcula una sola vez por avatar (no en cada cuadro).
    //    Interruptor: FAST_MESH = false lo deja como antes.
    private val FAST_MESH = true
    private fun gauss(x: Float, y: Float, cx: Float, cy: Float, rx: Float, ry: Float): Float {
        val a = (x - cx) / rx; val b = (y - cy) / ry
        val q = a * a + b * b
        if (FAST_MESH && q > 16f) return 0f   // (exp(-16) ≈ 0,0000001: no se nota)
        return exp(-q)
    }

    // ---- datos de la cara de este cuadro (los usa disp(), que mueve cada punto de la imagen) ----
    private var cf: AvatarCustom.Face? = null
    private var kD = 1f; private var kE1x = 0f; private var kE1y = 0f; private var kE2x = 0f; private var kE2y = 0f
    private var kMx = 0f; private var kMy = 0f; private var kEcx = 0f; private var kEcy = 0f
    private var kOpen = 0f; private var kWide = 0f; private var kLid = 0f
    private var kLx = 0f; private var kLy = 0f; private var kRx = 0f; private var kRy = 0f   // (puntas de la boca)
    private val dOut = FloatArray(2)

    /** ✏️ Altura de la línea de la boca dibujada en la columna x (fuera de la línea: la punta más cercana). */
    private fun mouthYAt(m: AvatarCustom.MouthLine, x: Float): Float {
        val p = m.pts; val n = p.size / 2
        if (x <= p[0]) return p[1]
        if (x >= p[(n - 1) * 2]) return p[(n - 1) * 2 + 1]
        for (i in 0 until n - 1) {
            val ax = p[i * 2]; val bx = p[(i + 1) * 2]
            if (x in ax..bx) { val f = if (bx > ax) (x - ax) / (bx - ax) else 0f; return p[i * 2 + 1] + (p[(i + 1) * 2 + 1] - p[i * 2 + 1]) * f }
        }
        return p[(n - 1) * 2 + 1]
    }

    /** 🦷👅 (25-dic-2026, entrega 815) TEETH_REAL: en el avatar personalizado los dientes son de la BOCA, no del labio: van parejitos, en
     *  una fila derecha (sin copiar las curvas de los labios), arriba y abajo. Los de arriba quedan quietos con la cara y los de
     *  abajo bajan con la mandíbula; los labios solo los tapan. La lengua se asoma al abrir mucho la boca o reír fuerte.
     *  false: como antes (una franja pegada al labio de arriba). */
    private val TEETH_REAL = true
    /** 🦷 (25-dic-2026, entrega 830) TEETH_FIXED: los dientes de ARRIBA quedan fijos a la cara: no suben, no bajan ni cambian de largo al
     *  hablar (solo giran con la cabeza). Los de ABAJO se mueven con el labio de abajo. Los labios los tapan o los destapan. false: como antes. */
    private val TEETH_FIXED = true
    /** 🌑 (25-dic-2026, entrega 831) TEETH_CORNERS_DARK: las dos esquinas de la boca van OSCURAS, en diagonal, como las dibujó el usuario: se ven
     *  8 dientes arriba y 8 abajo (3 enteros y uno a medias por lado) y lo demás se pierde en la sombra. false: la sombra suave de la 830. */
    private val TEETH_CORNERS_DARK = true
    // (cuántos dientes por lado se dibujan con las esquinas oscuras)
    private val TEETH_SIDE = 5       // (el quinto queda dentro de la sombra: así nunca se ve un corte)
    /** 🌑 (entrega 830) La sombra en las dos esquinas de los dientes de arriba (0 = sin esa sombra, 1 = lo normal). */
    private val TEETH_CORNER = 1f
    // (el labio de arriba con la boca CERRADA y sin sonreír, en la posición de la cabeza de este cuadro: ahí se fijan los dientes)
    private val restX = FloatArray(25); private val restY = FloatArray(25)
    private val toothPath = Path()
    private val tapTx = FloatArray(25); private val tapTy = FloatArray(25); private val tapBy = FloatArray(25)
    private val mouthTv = FloatArray(25); private val mouthBv = FloatArray(25)
    // (ancho de cada diente desde el centro hacia el lado, en partes del ancho de la boca: los de más atrás se ven más angostos)
    private val TEETH_UP = floatArrayOf(0.138f, 0.106f, 0.100f, 0.078f, 0.056f, 0.036f)
    private val TEETH_LOW = floatArrayOf(0.084f, 0.086f, 0.090f, 0.080f, 0.066f, 0.048f)
    private fun ease01(v: Float): Float { val x = v.coerceIn(0f, 1f); return x * x * (3f - 2f * x) }

    /** Dibuja dientes y lengua dentro de la abertura [hole] (labio de arriba [topX]/[topY], labio de abajo [botX]/[botY], de punta a punta).
     *  [open] = cuánto abre la boca · [smile] = sonrisa · [photo] = foto de persona (dientes con más volumen que en un dibujo). */
    private fun drawTeeth(c: Canvas, hole: Path, topX: FloatArray, topY: FloatArray, botX: FloatArray, botY: FloatArray,
                          open: Float, smile: Float, photo: Boolean) {
        val n = topX.size - 1; val fix = TEETH_FIXED && n == restX.size - 1
        val lx = if (fix) restX[0] else topX[0]; val ly = if (fix) restY[0] else (topY[0] + botY[0]) / 2f
        val rx = if (fix) restX[n] else topX[n]; val ry = if (fix) restY[n] else (topY[n] + botY[n]) / 2f
        val w = kotlin.math.hypot(rx - lx, ry - ly); if (w < 6f) return
        val ox = (lx + rx) / 2f; val oy = (ly + ry) / 2f; val co = (rx - lx) / w; val si = (ry - ly) / w
        // (alturas medidas sobre la línea que une las dos puntas de la boca: así la fila sale derecha aunque la cara esté inclinada)
        var up = 0f; var lo = 0f; var m = 0; var still = 0f
        for (q in 0..n) {
            mouthTv[q] = -(topX[q] - ox) * si + (topY[q] - oy) * co; mouthBv[q] = -(botX[q] - ox) * si + (botY[q] - oy) * co
            if (q in (n * 0.3f).toInt()..(n * 0.7f).toInt()) { up += mouthTv[q]; lo += mouthBv[q]; m++; if (fix) still += -(restX[q] - ox) * si + (restY[q] - oy) * co }
        }
        up /= m; lo /= m; still /= m
        val gap = lo - up; val show = ease01((gap / w - 0.02f) / 0.04f); if (show <= 0f) return
        val laugh = smile.coerceIn(0f, 1f)
        val uh = if (fix) w * 0.080f else min(w * (0.092f + 0.03f * laugh), gap * 0.50f)      // (lo que se asoman los de arriba: fijo)
        // 👅 (cuánto se asoma la lengua: abriendo mucho la boca, o en una risa fuerte)
        val tongue = max(ease01((open - 0.70f) / 0.40f), if (laugh > 0.55f) ease01((open - 0.42f) / 0.35f) else 0f)
        val lh = if (fix) w * (0.050f - 0.010f * tongue) else min(w * (0.062f - 0.016f * tongue), gap * 0.34f)    // (y los de abajo)
        val edgeUp = (if (fix) still else up) + uh; val edgeLow = lo - lh
        c.save(); c.clipPath(hole)
        c.translate(ox, oy); c.rotate(Math.toDegrees(kotlin.math.atan2(si.toDouble(), co.toDouble())).toFloat())

        // 👅 la lengua: al fondo, detrás de los dientes de abajo
        if (tongue > 0.02f) {
            val tw = w * (0.25f + 0.05f * tongue); val tt = edgeLow - gap * 0.42f * tongue; val tb = lo + w * 0.10f
            fill.color = Color.BLACK
            fill.shader = LinearGradient(0f, tt, 0f, lo, intArrayOf(Color.rgb(150, 66, 74), Color.rgb(206, 104, 108), Color.rgb(170, 76, 84)),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            tmp.set(-tw, tt, tw, tb + (tb - tt) * 0.5f); c.drawOval(tmp, fill); fill.shader = null
            // (la rayita del medio y un brillo suave: está húmeda)
            stroke.strokeWidth = max(1f, w * 0.010f); stroke.color = Color.argb((95 * tongue).toInt(), 96, 30, 42)
            c.drawLine(0f, tt + (edgeLow - tt) * 0.30f, 0f, lo, stroke)
            fill.color = Color.argb((46 * tongue).toInt(), 255, 226, 222)
            tmp.set(-tw * 0.62f, tt + (edgeLow - tt) * 0.18f, -tw * 0.14f, tt + (edgeLow - tt) * 0.62f); c.drawOval(tmp, fill)
        }
        // 🦷 abajo primero (al juntarse, los de arriba quedan por delante)
        teethRow(c, w, edgeLow, lo + w * 0.22f, false, photo, show)
        shadeBand(c, w, edgeLow, lo + w * 0.02f, if (photo) 96 else 60, 30, show)
        if (fix) shadeBand(c, w, edgeUp, edgeUp + w * 0.055f, if (photo) 190 else 150, 0, show)   // (la sombra que los de arriba les hacen a los de abajo: se ven separados)
        teethRow(c, w, edgeUp, (if (fix) min(up, still) else up) - w * 0.24f, true, photo, show)
        shadeBand(c, w, (if (fix) still else up) - w * 0.05f, edgeUp, if (photo) 120 else 78, 0, show)   // (la sombra del labio de arriba)
        // 🌑 (entrega 830) la sombra de las dos esquinas, solo en los dientes de arriba: se van perdiendo hacia el fondo de la boca
        if (fix && TEETH_CORNERS_DARK) {
            // (medidas del dibujo del usuario, en partes del ancho de la boca y desde el centro)
            fun sh(a: Int) = Color.argb((a * show).toInt().coerceIn(0, 255), 26, 9, 13)
            fill.color = Color.BLACK      // (los dientes del lado, un poco más grises mientras más atrás)
            fill.shader = LinearGradient(-w / 2f, 0f, w / 2f, 0f, intArrayOf(sh(120), sh(82), sh(30), sh(0), sh(0), sh(30), sh(82), sh(120)), floatArrayOf(0.09f, 0.17f, 0.26f, 0.36f, 0.64f, 0.74f, 0.83f, 0.91f), Shader.TileMode.CLAMP)
            c.drawRect(-w * 0.6f, edgeUp - w * 0.45f, w * 0.6f, edgeUp + w * 0.004f, fill); fill.shader = null
            for (sd in intArrayOf(-1, 1)) {
                cornerDark(c, sd, w, edgeUp - w * 0.046f, 0.405f, edgeUp, 0.348f, edgeUp - w * 0.046f, edgeUp + w * 0.004f, show)                                   // arriba
                cornerDark(c, sd, w, edgeUp - w * 0.45f, 0.409f, edgeUp - w * 0.046f, 0.409f, edgeUp - w * 0.45f, edgeUp - w * 0.046f, show)                          // (y más arriba, al sonreír: derecho)
                cornerDark(c, sd, w, edgeLow + w * 0.004f, 0.267f, edgeLow + w * 0.032f, 0.352f, max(edgeLow - w * 0.004f, edgeUp + w * 0.004f), lo + w * 0.30f, show)   // abajo
            }
        } else if (fix && TEETH_CORNER > 0f) {
            fun sh(a: Int) = Color.argb((a * TEETH_CORNER * show).toInt().coerceIn(0, 255), 26, 9, 13)
            fill.color = Color.BLACK
            fill.shader = LinearGradient(-w / 2f, 0f, w / 2f, 0f, intArrayOf(sh(215), sh(158), sh(82), sh(28), sh(0), sh(0), sh(28), sh(82), sh(158), sh(215)),
                floatArrayOf(0.02f, 0.09f, 0.17f, 0.26f, 0.36f, 0.64f, 0.74f, 0.83f, 0.91f, 0.98f), Shader.TileMode.CLAMP)
            c.drawRect(-w * 0.6f, edgeUp - w * 0.45f, w * 0.6f, edgeUp + w * 0.004f, fill); fill.shader = null
        }
        // (hacia las esquinas la boca es más oscura)
        fill.color = Color.BLACK
        fill.shader = LinearGradient(-w / 2f, 0f, w / 2f, 0f, intArrayOf(Color.argb(165, 22, 8, 12), Color.argb(48, 22, 8, 12), Color.argb(0, 22, 8, 12),
            Color.argb(0, 22, 8, 12), Color.argb(48, 22, 8, 12), Color.argb(165, 22, 8, 12)), floatArrayOf(0.02f, 0.15f, 0.32f, 0.68f, 0.85f, 0.98f), Shader.TileMode.CLAMP)
        c.drawRect(-w * 0.6f, up - w * 0.3f, w * 0.6f, lo + w * 0.3f, fill); fill.shader = null
        c.restore()
        // (entrega 816) el borde de adentro de los labios, suave: sin escalones donde el labio tapa los dientes
        stroke.color = Color.argb((150 * show).toInt(), 58, 20, 26); stroke.strokeWidth = max(1.2f, w * 0.011f)
        c.drawPath(hole, stroke)
    }

    /** 🌑 (entrega 831) Oscurece la esquina del lado [sd] (−1 izquierda, 1 derecha) entre las alturas [t] y [b]. El borde es la diagonal que pasa por
     *  ([xa], [ya]) y ([xb], [yb]), con xa y xb en partes de [w]; se funde en un tramo cortito, para que parezca sombra y no un parche. */
    private fun cornerDark(c: Canvas, sd: Int, w: Float, ya: Float, xa: Float, yb: Float, xb: Float, t: Float, b: Float, show: Float) {
        if (b <= t) return
                val ax = sd * xa * w; val bx = sd * xb * w; val ex = bx - ax; val ey = yb - ya; val l = kotlin.math.hypot(ex, ey); if (l < 0.01f) return
        var nx = -ey / l; var ny = ex / l; if (nx * sd < 0f) { nx = -nx; ny = -ny }          // (hacia la esquina)
        val soft = w * 0.022f; val a = (250 * show).toInt().coerceIn(0, 255)
        fill.color = Color.BLACK
        fill.shader = LinearGradient(ax - nx * soft * 0.6f, ya - ny * soft * 0.6f, ax + nx * soft, ya + ny * soft,
            intArrayOf(Color.argb(0, 27, 13, 17), Color.argb((a * 0.62f).toInt(), 27, 13, 17), Color.argb(a, 27, 13, 17)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(if (sd < 0) -w * 0.62f else 0f, t, if (sd < 0) 0f else w * 0.62f, b, fill); fill.shader = null
    }

    /** Sombra pareja de [y0] (oscuridad [a0]) a [y1] ([a1]). */
    private fun shadeBand(c: Canvas, w: Float, y0: Float, y1: Float, a0: Int, a1: Int, show: Float) {
        if (y1 <= y0) return
        fill.color = Color.BLACK
        fill.shader = LinearGradient(0f, y0, 0f, y1, Color.argb((a0 * show).toInt(), 30, 10, 14), Color.argb((a1 * show).toInt(), 30, 10, 14), Shader.TileMode.CLAMP)
        c.drawRect(-w * 0.52f, if (a1 == 0) y0 - w * 0.4f else y0, w * 0.52f, y1, fill); fill.shader = null   // (más arriba, la misma sombra: sin escalón)
    }

    /** Una fila de dientes derecha: el filo en [edge] y la raíz en [root] (la tapa el labio). */
    private fun teethRow(c: Canvas, w: Float, edge: Float, root: Float, upper: Boolean, photo: Boolean, show: Float) {
        val sizes = if (upper) TEETH_UP else TEETH_LOW
        val a = (255 * show).toInt().coerceIn(0, 255)
        val count = if (TEETH_FIXED && TEETH_CORNERS_DARK) min(TEETH_SIDE, sizes.size) else sizes.size
        var half = 0f; for (i in 0 until count) half += sizes[i] * w
        val dir = if (upper) -1f else 1f                             // (hacia dónde está la raíz)
        // (el color entre diente y diente: una rayita suave, no negra)
        fill.color = if (photo) Color.argb(a, 176, 150, 136) else Color.argb(a, 196, 178, 176)
        val r0 = edge + dir * w * 0.012f
        c.drawRect(-half, min(r0, root), half, max(r0, root), fill)
        for (side in intArrayOf(-1, 1)) {
            var x = 0f
            for (i in 0 until count) {
                val tw = sizes[i] * w; val g = tw * 0.030f + w * 0.0012f; val x0 = x + g; val x1 = x + tw - g; x += tw
                val mid = (x0 + x1) / 2f / (w * 0.5f); val k = (if (upper) 1f else 0.93f) * (1f - (if (photo) 0.30f else 0.16f) * mid * mid)
                fill.color = if (photo) Color.argb(a, (243 * k).toInt(), (236 * k).toInt(), (224 * k).toInt())
                    else Color.argb(a, (252 * k).toInt(), (250 * k).toInt(), (248 * k).toInt())
                val rr = (x1 - x0) * (if (upper) (if (i == 0) 0.20f else 0.28f) else 0.24f); val rv = min(rr, w * 0.022f)
                val l = side * x0; val r = side * x1
                toothPath.reset()
                toothPath.moveTo(l, root); toothPath.lineTo(l, edge + dir * rv)
                toothPath.quadTo(l, edge, l + side * rr, edge); toothPath.lineTo(r - side * rr, edge)
                toothPath.quadTo(r, edge, r, edge + dir * rv); toothPath.lineTo(r, root); toothPath.close()
                c.drawPath(toothPath, fill)
            }
        }
    }

    /** El borde de abajo de la abertura, redondeado: si la línea que dibujaste tiene curvas o un piquito, la boca abierta no copia el piquito. */
    private fun roundJaw(topX: FloatArray, topY: FloatArray, botY: FloatArray) {
        val n = topX.size - 1; var deep = 0f
        for (q in 0..n) { val base = topY[0] + (topY[n] - topY[0]) * q / n; deep = max(deep, botY[q] - base) }
        if (deep <= 0f) return
        for (q in 1 until n) {
            val base = topY[0] + (topY[n] - topY[0]) * q / n
            val arc = base + deep * Math.pow(sin(q * PI.toFloat() / n).toDouble(), 0.62).toFloat()
            if (arc > botY[q]) botY[q] += (arc - botY[q]) * 0.85f
        }
    }

    /** Cuánto se abre la boca en esa columna (0 en las puntas, 1 al medio): así abre con la forma de la línea. */
    private fun mouthProfile(x: Float): Float {
        if (kRx <= kLx) return 1f
        val u = (x - kLx) / (kRx - kLx)
        if (u <= 0f || u >= 1f) return 0f
        return Math.pow(sin(u * PI.toFloat()).toDouble(), 0.6).toFloat()
    }

    /**
     * Cuánto se mueve el punto (x, y) de la imagen en este cuadro (resultado en dOut): giro de la cara, mandíbula,
     * comisuras, cejas, ojos. La malla y los dibujos de encima (párpados y boca dibujados) usan lo MISMO, así calzan.
     */
    /**
     * 👀 Al mirar a un lado (o seguirte con la cámara) TODA la cabeza se corre un poco hacia allá, como el avatar
     * original: cabello, frente y cara juntos; el cuello casi no se mueve (de la pera para abajo se va quedando quieto).
     * Los rasgos (ojos, nariz, boca) se corren un poco más encima de esto (en [disp]), como si la cabeza girara.
     */
    private val hsOut = FloatArray(2)
    /** true = el personaje recortado se mueve ENTERO al mirar a los lados (como el avatar original): sin torcer el cuello. */
    private var kWhole = false
    // 🧊 (2-dic-2026) relieve 3D de este cuadro
    private var kBw = 1f; private var kBh = 1f; private var kDepth: FloatArray? = null; private var kDepthRef = 0.5f
    private val dsOut = FloatArray(2)
    /** 🧊 Cuánto se corre el punto (x, y) de la imagen al girar, según su profundidad (lo cercano más que lo lejano). */
    // 🔥 relieve de cada punto de la malla, calculado una vez por avatar (FAST_MESH)
    private var meshZ: FloatArray? = null
    private var meshZFor: FloatArray? = null
    private var meshZBw = 0f; private var meshZBh = 0f
    private var zNow = Float.NaN   // (si no es NaN: el relieve de este punto ya está calculado)
    private fun depthShift(x: Float, y: Float) {
        val g = kDepth
        if (g == null || (lookX == 0f && lookY == 0f)) { dsOut[0] = 0f; dsOut[1] = 0f; return }
        if (!zNow.isNaN()) {
            val rel = zNow - kDepthRef
            dsOut[0] = lookX * kBw * DEPTH_K * rel
            dsOut[1] = -lookY.coerceIn(-1.1f, 1.1f) * kBh * DEPTH_K * 0.7f * rel
            return
        }
        val n = com.paulrj.cumulusia.ai.AvatarDepth.GRID
        val fx = (x / kBw * n - 0.5f).coerceIn(0f, n - 1f); val fy = (y / kBh * n - 0.5f).coerceIn(0f, n - 1f)
        val x0 = fx.toInt(); val y0 = fy.toInt(); val x1 = min(x0 + 1, n - 1); val y1 = min(y0 + 1, n - 1)
        val ax = fx - x0; val ay = fy - y0
        val z = (g[y0 * n + x0] * (1 - ax) + g[y0 * n + x1] * ax) * (1 - ay) + (g[y1 * n + x0] * (1 - ax) + g[y1 * n + x1] * ax) * ay
        val rel = z - kDepthRef
        dsOut[0] = lookX * kBw * DEPTH_K * rel
        dsOut[1] = -lookY.coerceIn(-1.1f, 1.1f) * kBh * DEPTH_K * 0.7f * rel
    }
    /** 🧊 Fuerza del relieve al girar (más = más volumen). */
    private val DEPTH_K = 0.11f
    private fun headShift(y: Float) {
        if (kWhole) { hsOut[0] = 0f; hsOut[1] = 0f; return }
        val d = kD
        val r = if (NECK_FOLLOW) ((y - kMy) / d - 0.50f) / 1.3f else ((y - kMy) / d - 0.42f) / 1.0f   // 🦒 (961)
        val wgt = if (r <= 0f) 1f else if (r >= 1f) 0.1f else 1f - 0.9f * (r * r * (3f - 2f * r))
        hsOut[0] = lookX * d * 0.12f * wgt
        hsOut[1] = -lookY * d * 0.09f * wgt
    }

    /** 🔄 (25-dic-2026, entrega 821) HEAD_ONLY_TURN: el avatar personalizado recortado gira SOLO la cabeza (cara, ojos, orejas, aros y pelo),
     *  como una persona que mira hacia un lado. Los hombros, los brazos y lo que tenga delante quedan totalmente quietos; el cuello une las
     *  dos partes. false: como antes (se corría y se inclinaba la imagen entera). */
    private val HEAD_ONLY_TURN = true
    /** 🔄 (1-ene-2027, entrega 953) Cuánto más gira la cabeza al mirar a la izquierda o a la derecha, en los tres avatares. 1 = como en la 952. */
    private val HEAD_TURN_MORE = 1.28f
    private var kHeadOnly = false
    private var kRoll = 0f                                 // (balanceo de reposo, solo de la cabeza)
    private var kNod = 0f
    private val htOut = FloatArray(3)
    /** Cuánto se corre el punto (x, y) al girar la cabeza: htOut = (x, y, cuánto pertenece a la cabeza: 1 cara, 0 cuerpo). */
    private fun headTurn(x: Float, y: Float) {
        val d = kD; val cx = (kEcx + kMx) / 2f; val ux = (x - cx) / d
        val wgt: Float; val arm: Float      // (arm: cuánto se corre hacia el lado al inclinar la cabeza, en d por radián)
        var turnW = -1f                     // 🦒 (962) cuánto sigue al GIRO (−1 = lo mismo que al resto)
        if (NECK_FOLLOW) {
            // 🦒 (961) la cabeza entera hasta la pera; el cuello la sigue doblándose hasta su base; los hombros (a los lados), quietos
            val side = ease01((abs(ux) - 0.85f) / 0.75f); val wide = ease01((abs(ux) - 1.5f) / 0.8f)      // (wide: más afuera ya son hombros anchos o una armadura)
            val from = 0.50f - 0.20f * side - 0.50f * wide; val to = kNeckTo - (kNeckTo - max(0.95f, kNeckTo - 0.45f)) * side - 0.35f * wide
            val v = (y - kMy) / d; val q = ((to - v) / (to - from)).coerceIn(0f, 1f); val p = (0.50f + kNeckTo) / 2f - from
            wgt = q * q * (3f - 2f * q)
            val k = (to - from) / p; arm = p * q * q * (3f - k + (k - 2f) * q) + max(0f, from - v)
            if (NECK_MUSCLE) {
                // 🦒 (962) al girar: adelante, los músculos y surcos siguen a la cabeza hasta las clavículas; hacia los bordes se apaga apenas pasa la
                //    mandíbula, así el contorno del cuello queda quieto (como un cilindro que gira)
                val a = abs(ux); val mid = 1f - ease01((a - 0.05f) / 0.85f); val jaw = 0.63f - 0.48f * ease01((a - 0.15f) / 0.85f)
                val front = ease01((kNeckTo - v) / (kNeckTo - 0.50f)); val edge = ease01((jaw + 0.90f - v) / 0.90f)
                turnW = edge + (front - edge) * mid
                turnW += (wgt - turnW) * ease01((a - 0.95f) / 0.40f)   // (más afuera ya no es cuello: el pelo sigue a la cabeza, como siempre)
            }
        } else {
        // de la pera para abajo se va quedando quieto (a los lados antes, para no arrastrar los hombros)
        val side = ease01((abs(ux) - 0.6f) / 0.8f); val from = 0.40f - 0.10f * side; val to = 1.35f - 0.45f * side
        wgt = 1f - ease01(((y - kMy) / d - from) / (to - from)); arm = ((kMy + 0.9f * d) - y) / d * wgt
        }
        htOut[2] = wgt
        if (wgt <= 0f && turnW <= 0f) { htOut[0] = 0f; htOut[1] = 0f; return }
        val lx = lookX.coerceIn(-1.3f, 1.3f); val ly = if (HEAD_MOVES) lookY.coerceIn(-2.2f, 2.2f) else lookY.coerceIn(-1.1f, 1.1f)
        var dx = 0f; var dy = kNod; var tx = 0f   // (tx: lo del giro a los lados)
        if (lx != 0f || ly != 0f) {
            // la cabeza como un cuerpo redondo: el centro de la cara se corre más y los bordes casi nada, así parece que gira
            val uy = ((if (NECK_FOLLOW) min(y, kMy + 0.50f * d) else y) - (kEcy + 0.25f * d)) / (2.1f * d)   // (961: el cuello parte moviéndose lo mismo que la pera)
            val z = (1f - (ux / 1.55f) * (ux / 1.55f)).coerceIn(0f, 1f) * (0.45f + 0.55f * (1f - uy * uy).coerceIn(0f, 1f)) * (if (kDepth != null) 0.55f else 1f)
            val nose = gauss(x, y, cx, kEcy * 0.4f + kMy * 0.6f, 0.33f * d, 0.36f * d)
            tx = lx * d * (0.045f + 0.21f * z + 0.045f * nose) - ux.coerceIn(-1.55f, 1.55f) * d * 0.034f * lx * lx
            dy -= ly * d * (0.03f + 0.12f * z + 0.03f * nose)
            // 🙇 (961) al bajar la cabeza la frente queda más cerca y la pera más lejos (y al subirla, al revés): así se ve que se inclina de verdad
            if (HEAD_MOVES) dx += ux.coerceIn(-1.55f, 1.55f) * d * 0.022f * ly * abs(ly) * uy.coerceIn(-1f, 1f)
        }
        val roll = kRoll + lx * 0.012f
        dy += roll * (x - cx)
        htOut[0] = tx * (if (turnW >= 0f) turnW else wgt) + dx * wgt + roll * arm * d; htOut[1] = dy * wgt
    }

    /** 🦒 (961) Dónde termina el cuello de ESTE avatar (en d, bajo la boca): donde llegan sus dos cordones, cerca de las clavículas. Si no se le ve el
     *  cuello (bufanda, barba, armadura), un poco antes, para no arrastrar la ropa. */
    private var kNeckTo = 1.5f
    private var neckToFor: AvatarCustom.Face? = null; private var neckToOut: NeckRelief.Out? = null
    private fun neckBase(f: AvatarCustom.Face, my: Float, d: Float) {
        val o = f.neck
        if (neckToFor === f && neckToOut === o) return
        neckToFor = f; neckToOut = o; kNeckTo = 1.5f
        if (o == null) return
        var low = -1
        for (a in o.rise) { var j = o.h - 1; while (j > low) { val at = j * o.w; if ((0 until o.w).any { (a[at + it] ushr 24) > 24 }) low = j; j-- } }
        if (low >= 0) kNeckTo = ((o.y0 + low * o.k - my) / d + 0.18f).coerceIn(1.25f, 2f)
    }

    /** 🦒 (25-dic-2026, entrega 822) NECK_CORDS: al girar la cabeza se marca el cordón (músculo) del cuello del lado CONTRARIO y se
     *  esconde el del mismo lado, como en una persona. Solo en el avatar personalizado recortado, si se le ve el cuello. false: sin eso. */
    private val NECK_CORDS = true
    private val neckV = FloatArray(9 * 9 * 2)
    private fun drawNeck(c: Canvas, f: AvatarCustom.Face) {
        val o = f.neck ?: return
        if (!NECK_CORDS || !kHeadOnly) return
        val turn = lookX - danceTurn                       // 💃 (960) (el baile no marca los cordones del cuello)
        val k = ease01(abs(turn) / 0.85f); if (k < 0.02f) return
        val same = if (turn > 0f) 1 else 0                // (mira a la derecha de la pantalla: se esconde el derecho y sale el izquierdo)
        val hide = f.neckFlat[same] ?: return; val rise = f.neckRise[1 - same] ?: return
        if (hide.isRecycled || rise.isRecycled) return
        var q = 0
        for (j in 0..8) for (i in 0..8) {
            val x = o.x0 + o.w * o.k * i / 8f; val y = o.y0 + o.h * o.k * j / 8f
            disp(x, y); neckV[q++] = x + dOut[0]; neckV[q++] = y + dOut[1]
        }
        foldPaint.alpha = (k * 217f).toInt(); c.drawBitmapMesh(hide, 8, 8, neckV, 0, null, 0, foldPaint)
        foldPaint.alpha = (k * 255f).toInt(); c.drawBitmapMesh(rise, 8, 8, neckV, 0, null, 0, foldPaint)
    }

    private val eyeTurnM = android.graphics.Matrix(); private val eyeTurnV = FloatArray(9)
    /** El ojo (iris y blanco) se dibuja aparte: aquí toma el mismo angostamiento e inclinación que la cara girada tiene en ese lugar. */
    private fun eyeTurn(c: Canvas, es: AvatarCustom.EyeShape, ox: Float, oy: Float) {
        if (!kHeadOnly) return
        val q = es.xs.size / 2; val x = es.xs[q]; val y = (es.top[q] + es.bot[q]) / 2f; val e = 0.12f * kD
        headTurn(x + e, y); val ax = htOut[0]; val ay = htOut[1]; headTurn(x - e, y); val a = 1f + (ax - htOut[0]) / (2 * e); val b = (ay - htOut[1]) / (2 * e)
        headTurn(x, y + e); val gx = htOut[0]; val gy = htOut[1]; headTurn(x, y - e); val g = (gx - htOut[0]) / (2 * e); val h = 1f + (gy - htOut[1]) / (2 * e)
        val px = x + ox; val py = y + oy
        eyeTurnV[0] = a; eyeTurnV[1] = g; eyeTurnV[2] = px - a * px - g * py
        eyeTurnV[3] = b; eyeTurnV[4] = h; eyeTurnV[5] = py - b * px - h * py
        eyeTurnV[6] = 0f; eyeTurnV[7] = 0f; eyeTurnV[8] = 1f
        eyeTurnM.setValues(eyeTurnV); c.concat(eyeTurnM)
    }

    // 🤨 (25-dic-2026, entrega 824) BROW_KEEP: al levantar, fruncir o mover las cejas, la ceja va ENTERA, como una sola pieza, y conserva su
    //    línea (antes se empujaban solo unos puntos y se quebraba en forma de «M»). Solo en el avatar personalizado. false: como antes.
    private val BROW_KEEP = true
    private var kBrows: Array<BrowLine.Brow>? = null
    private var kBrowPlain = false                                   // (true mientras se calcula la malla grande: las cejas van aparte)
    private val kBrowIn = FloatArray(2); private val kBrowOut = FloatArray(2)     // cuánto sube cada punta en este cuadro
    /** 😠 (25-dic-2026, entrega 825) BROW_PINCH: al enojarse o fruncir, las dos cejas además se JUNTAN hacia el centro, enteras. En «d»
     *  (distancia entre los ojos), lo que se corre cada una en el enojo. 0f: sin juntarse, como en la 824. */
    private val BROW_PINCH = 0.065f
    private val kBrowPinch = FloatArray(2)
    /** 😠 (25-dic-2026, entrega 826) FROWN_LINES: al enojarse aparecen de a poco tres arruguitas entre las cejas, del color de la piel. false: sin ellas. */
    private val FROWN_LINES = true
    private var kFrown = 0f                                          // cuánto se ven en este cuadro (0 a 1)
    private val frownV = FloatArray(7 * 7 * 2)
    private fun drawFrown(c: Canvas, f: AvatarCustom.Face) {
        val o = f.frown ?: return; val b = f.frownBmp ?: return
        if (!FROWN_LINES || kFrown < 0.02f || b.isRecycled) return
        var q = 0; kBrowPlain = true                                 // (siguen a la cara, no a las cejas)
        for (j in 0..6) for (i in 0..6) { var x = o.x0 + o.w * o.k * i / 6f; var y = o.y0 + o.h * o.k * j / 6f
            f.brows?.get(0)?.let { b -> if (b.ts != 0f) { val vx = x - b.px; val vy = y - b.py; x = b.px + vx * b.tc - vy * b.ts; y = b.py + vx * b.ts + vy * b.tc } }     // ↻ (cabeza inclinada)
            disp(x, y); frownV[q++] = x + dOut[0]; frownV[q++] = y + dOut[1] }
        kBrowPlain = false
        foldPaint.alpha = (kFrown * 255f).toInt(); c.drawBitmapMesh(b, 6, 6, frownV, 0, null, 0, foldPaint)
    }
    private val BROW_NX = 44; private val BROW_NY = 26
    private val browV = FloatArray((BROW_NX + 1) * (BROW_NY + 1) * 2)
    /** Prepara las cejas de este cuadro. Devuelve true si hay algo que mover. */
    private fun browFrame(f: AvatarCustom.Face): Boolean {
        val b = f.brows; val bmp = f.browBmp
        kBrows = if (BROW_KEEP && b != null && bmp != null && !bmp.isRecycled) b else null
        kFrown = 0f
        val k = kBrows ?: return false
        var any = kWide > 0.001f || ((f.eyes[0] == null || f.eyes[1] == null) && (eLid > 0.001f || kLid > 0.01f || gWinkL > 0.01f || gWinkR > 0.01f))
        for (e in 0..1) {
            val g = (if ((if (e == 0) kE1x else kE2x) > kEcx) gBrowR else gBrowL) * 0.07f
            val a = eBIn * 5f + g; val o = eBOut * 5f + g; val r = k[e].room(a, o)
            kBrowIn[e] = a * r; kBrowOut[e] = o * r
            val mad = (-eBIn / 0.024f).coerceIn(0f, 1.15f); val frown = (min(-gBrowL, -gBrowR) / 0.6f).coerceIn(0f, 1f) * 0.6f   // (😤 ceño: las dos abajo)
            if (e == 0) kFrown = ease01((max(mad, frown) - 0.2f) / 0.6f)      // 😠 (entrega 826)
            kBrowPinch[e] = BROW_PINCH * (f.frown?.share?.get(e) ?: 1f) * max(mad, frown) * min(1f, r * 1.6f)
            if (abs(a) > 0.0008f || abs(o) > 0.0008f) any = true
        }
        return any
    }
    /** Dibuja la zona de las cejas con una malla fina, siguiendo a la malla grande ([meshVerts]). */
    private fun drawBrowPatch(c: Canvas, f: AvatarCustom.Face, bw: Float, bh: Float) {
        val b = kBrows ?: return; val bmp = f.browBmp ?: return
        if (bmp.isRecycled) return
        var q = 0; val row = (MESH + 1) * 2
        for (j in 0..BROW_NY) for (i in 0..BROW_NX) {
            val x = f.browX + bmp.width * i / BROW_NX.toFloat(); val y = f.browY + bmp.height * j / BROW_NY.toFloat()
            // dónde quedó este punto en la malla grande
            val gx = (x / bw * MESH).coerceIn(0f, MESH - 0.0001f); val gy = (y / bh * MESH).coerceIn(0f, MESH - 0.0001f)
            val ix = gx.toInt(); val iy = gy.toInt(); val fx = gx - ix; val fy = gy - iy; val o = iy * row + ix * 2
            var vx = (meshVerts[o] * (1 - fx) + meshVerts[o + 2] * fx) * (1 - fy) + (meshVerts[o + row] * (1 - fx) + meshVerts[o + row + 2] * fx) * fy
            var vy = (meshVerts[o + 1] * (1 - fx) + meshVerts[o + 3] * fx) * (1 - fy) + (meshVerts[o + row + 1] * (1 - fx) + meshVerts[o + row + 3] * fx) * fy
            if (i in 1 until BROW_NX && j in 1 until BROW_NY && (b[0].weightAt(x, y) > 0f || b[1].weightAt(x, y) > 0f)) {
                disp(x, y); val ax = dOut[0]; val ay = dOut[1]
                kBrowPlain = true; disp(x, y); kBrowPlain = false
                vx += ax - dOut[0]; vy += ay - dOut[1]
            }
            browV[q++] = vx; browV[q++] = vy
        }
        c.drawBitmapMesh(bmp, BROW_NX, BROW_NY, browV, 0, null, 0, bmpPaint)
    }

    /** 💃 (entrega 960) 🙆 (961) La boca y los ojos marcados con un toque se dibujan en un punto fijo: van con la cabeza. */
    private fun headCarry(c: Canvas, x: Float, y: Float) {
        if (kHeadOnly) {
            headTurn(x, y); c.translate(htOut[0], htOut[1])
            val lean = danceTilt + headTilt; if (lean != 0f) c.rotate(Math.toDegrees(lean.toDouble()).toFloat(), x, y)
        } else if (lookX != 0f || lookY != 0f) { headShift(y); c.translate(hsOut[0] + lookX * kD * 0.07f, hsOut[1] - lookY * kD * 0.05f) }
    }

    private fun disp(x: Float, y: Float) {
        val f = cf!!; val d = kD
        var dx = 0f; var dy = 0f
        // 👀 giro de la cara (solo si se lo pides): los rasgos se corren hacia donde mira, los bordes quedan quietos
        if (kHeadOnly) { headTurn(x, y); dx += htOut[0]; dy += htOut[1] }   // 🔄 (entrega 821) solo la cabeza
        else if (lookX != 0f || lookY != 0f) {
            val fcx = (kEcx + kMx) / 2; val fcy = (kEcy + kMy) / 2
            val gf = gauss(x, y, fcx, fcy, 0.95f * d, 1.15f * d)
            val gn = gauss(x, y, fcx, (kEcy * 0.4f + kMy * 0.6f), 0.35f * d, 0.35f * d)   // (la nariz sobresale: se corre más)
            dx += lookX * d * (0.08f * gf + 0.04f * gn)   // (poquito: antes estiraba la nariz)
            dy -= lookY * d * (0.06f * gf + 0.03f * gn)
            headShift(y); dx += hsOut[0]; dy += hsOut[1]
        }
        // mandíbula / labio de abajo: baja al hablar y en los gestos con boca abierta
        // 🦴 SOLO la mandíbula: de la pera para abajo (el cuello) ya no se mueve (antes el cuello bajaba al hablar)
        val chin = run {
            val r = ((y - kMy) / d - 0.42f) / 0.26f
            if (r <= 0f) 1f else if (r >= 1f) 0f else 1f - r * r * (3f - 2f * r)
        }
        val ml = f.mouthLine
        if (chin <= 0f || f.hidden[2]) {
            // (el cuello: quieto) · ⏭️ (sin boca: la mandíbula no se mueve)
        } else if (ml == null) {
            if (!FAST_MESH || kOpen != 0f) {
            val below = 1f / (1f + exp(-(y - kMy) / (0.035f * d)))
            dy += kOpen * 0.16f * d * below * chin * gauss(x, y, kMx, kMy + 0.3f * d, 0.6f * d, 0.5f * d)
            }
        } else if (kOpen > 0f) {
            // ✏️ boca dibujada: lo de abajo de TU línea baja; en las puntas no se abre (abre con la forma de la línea)
            val ly = mouthYAt(ml, x)
            val rel = y - ly
            val below = 1f / (1f + exp(-rel / (0.012f * d)))
            val prof = mouthProfile(x)
            val deep = (rel / (0.15f * d)).coerceIn(0f, 1f)
            val band = prof + (1f - prof) * deep
            val halfW = max(0.6f * d, (kRx - kLx) * 0.65f)
            dy += kOpen * 0.16f * d * below * band * chin * gauss(x, y, kMx, kMy + 0.3f * d, halfW, 0.5f * d)
        }
        // comisuras: sonrisa (arriba) o tristeza (abajo), boca más ancha o más chica
        val cornersMove = !FAST_MESH || eSmile != 0f || (ml == null && eMw != 1f)
        if (!f.hidden[2] && cornersMove) for (side in intArrayOf(-1, 1)) {   // ⏭️ (sin boca: sin comisuras)
            val cx = if (ml != null) (if (side < 0) kLx else kRx) else kMx + side * 0.27f * d
            val cy = if (ml != null) (if (side < 0) kLy else kRy) else kMy
            val g = gauss(x, y, cx, cy, 0.16f * d, 0.13f * d)
            dy -= eSmile * 0.07f * d * g
            dx += side * (eSmile * 0.03f + (if (ml != null) 0f else (eMw - 1f) * 0.25f)) * d * g
        }
        // cejas (lado de la nariz y lado de afuera) y ojos
        for (e in 0..1) {
            if (f.hidden[e]) continue   // ⏭️ (ese ojo no está: no se mueve ni parpadea)
            val ex = if (e == 0) kE1x else kE2x; val ey = if (e == 0) kE1y else kE2y
            val inSide = if (kEcx > ex) 1f else -1f
            val kb = kBrows; val keep = if (kb == null || kBrowPlain) 0f else kb[e].weightAt(x, y); val free = 1f - keep   // 🤨 (entrega 824) 1 = es la ceja: solo se mueve entera
            if (kb != null) { if (keep > 0f) { val q = kb[e]; val lx = q.lx(x, y); val vy = -keep * q.lift(lx, kBrowIn[e], kBrowOut[e]) * d; val vx = keep * q.pinch(lx, kBrowPinch[e]) * d; dx += vx * q.tc - vy * q.ts; dy += vx * q.ts + vy * q.tc } }
            else {
            if (!FAST_MESH || eBIn != 0f) dy -= eBIn * 5f * d * gauss(x, y, ex + inSide * 0.17f * d, ey - 0.33f * d, 0.15f * d, 0.13f * d)
            if (!FAST_MESH || eBOut != 0f) dy -= eBOut * 5f * d * gauss(x, y, ex - inSide * 0.17f * d, ey - 0.30f * d, 0.15f * d, 0.13f * d)
            // 😉 ceja levantada a pedido (de ese lado)
            val gbE = if (ex > kEcx) gBrowR else gBrowL
            if (gbE != 0f) dy -= gbE * 0.07f * d * gauss(x, y, ex, ey - 0.30f * d, 0.22f * d, 0.14f * d)
            }
            if (kWide > 0f) dy += free * (y - ey) * kWide * 0.35f * gauss(x, y, ex, ey, 0.28f * d, 0.17f * d)
            if (f.eyes[e] != null) continue   // ✏️ ojo dibujado: el párpado se pinta encima con su forma
            // ojos entrecerrados (el párpado de arriba baja) y párpado de abajo que sube (sonrisa)
            val sq = eLid.coerceAtLeast(0f)
            if (sq > 0f) dy += free * sq * 0.07f * d * gauss(x, y, ex, ey - 0.09f * d, 0.24f * d, 0.07f * d)
            if (eLow > 0f) dy -= eLow * 0.06f * d * gauss(x, y, ex, ey + 0.10f * d, 0.24f * d, 0.07f * d)
            val lidE = max(kLid, if (ex > kEcx) gWinkR else gWinkL)   // 😉 (+ guiño a pedido de ese lado)
            if (lidE > 0.01f) {
                // todo el ojo se junta en una línea (el párpado de arriba baja mucho y el de abajo sube un poquito)
                val closeY = ey + 0.06f * d
                val up = if (y < closeY) 1f else 0.85f
                dy += free * (closeY - y) * lidE * up * min(1f, 1.7f * gauss(x, y, ex, ey, 0.27f * d, if (y < closeY) 0.22f * d else 0.12f * d))
            }
        }
        if (kDepth != null) { depthShift(x, y); val q = if (kHeadOnly) htOut[2] else 1f; dx += dsOut[0] * q; dy += dsOut[1] * q }   // 🧊 relieve 3D
        dOut[0] = dx; dOut[1] = dy
    }

    /**
     * Dibuja la imagen con la cara centrada y la deforma con una malla: la mandíbula baja al hablar, las comisuras
     * suben o bajan, las cejas se mueven, los ojos se abren; encima van los párpados (parpadeo) y el interior de la boca.
     * ✏️ Si dibujaste los ojos y la boca, el párpado y la boca toman EXACTAMENTE esa forma.
     */
    /** 🔄 (2-dic-2026) true = el avatar personalizado (recortado) gira con todo el cuerpo al mirar a los lados. */
    private val CUSTOM_BODY_TURN = true
    private val turnMatrix = android.graphics.Matrix()
    private val turnSrc = FloatArray(8); private val turnDst = FloatArray(8)

    private fun drawCustom(c: Canvas, f: AvatarCustom.Face, w: Float, h: Float, s: Float, t: Float) {
        AvatarCustom.timing?.let { if (it.drawn == 0L && it.ready > 0L) it.drawn = android.os.SystemClock.uptimeMillis() }   // ⏱️ (entrega 834)
        val bmp = f.bitmap; val bw = bmp.width.toFloat(); val bh = bmp.height.toFloat()
        val p = f.points
        val e1x = p[0] * bw; val e1y = p[1] * bh; val e2x = p[2] * bw; val e2y = p[3] * bh
        val mx = p[4] * bw; val my = p[5] * bh
        val d = kotlin.math.hypot(e2x - e1x, e2y - e1y).coerceAtLeast(4f)
        val ecx = (e1x + e2x) / 2; val ecy = (e1y + e2y) / 2
        val sc: Float; var tx: Float; var ty: Float
        if (f.cutout) {
            // ✂️ Recortada (cabeza, cabello, orejas y cuello): margen que se adapta — entra COMPLETA, centrada,
            //    sea una cara angosta y calva o una ancha con mucho pelo (Vegeta)
            sc = min(w * 0.9f / bw, h * 0.86f / bh)
            tx = (w - bw * sc) / 2
            ty = (h - bh * sc) / 2 - h * 0.02f + sin(t * 0.9f) * s * 0.004f
            // 👀 Al mirar a los lados (o seguirte con la cámara) se mueve el personaje COMPLETO, cabeza y cuerpo juntos,
            //    como el avatar original (antes se movía solo la cabeza y el cuello se torcía)
            if (HEAD_ONLY_TURN) ty = (h - bh * sc) / 2 - h * 0.02f       // 🔄 (entrega 821) el cuerpo no se mueve: gira solo la cabeza
            else {
            tx += lookX * s * (if (CUSTOM_BODY_TURN) 0.07f else 0.05f)   // 🔄 (un poco más, junto con el giro)
            ty -= lookY * s * 0.035f
            }
        } else {
            // Sin recortar (no se pudo quitar el fondo): la cara grande como el avatar original, sin bordes vacíos
            sc = max(0.26f * s / d, max(w / bw, h / bh))
            tx = (w / 2 - ecx * sc).coerceIn(w - bw * sc, 0f)
            ty = (h * 0.40f - ecy * sc + sin(t * 0.9f) * s * 0.004f).coerceIn(h - bh * sc, 0f)
        }

        // ---- datos de este cuadro ----
        kWhole = f.cutout
        kHeadOnly = HEAD_ONLY_TURN && f.cutout
        kRoll = if (kHeadOnly) sin(t * 0.45f) * 0.012f + danceTilt + headTilt else 0f; kNod = if (kHeadOnly) sin(t * 0.9f) * 0.012f * d + danceNod * 0.03f * d else 0f   // 💃 (960)
        kBw = bw; kBh = bh
        kDepth = if (AvatarEffects.depth3d) f.depth else null; kDepthRef = f.depthRef   // 🧊
        neckBase(f, my, d)   // 🦒 (961)
        cf = f; kD = d; kE1x = e1x; kE1y = e1y; kE2x = e2x; kE2y = e2y; kMx = mx; kMy = my; kEcx = ecx; kEcy = ecy
        kOpen = (eOpen * 1.15f + mouth * (1f - eOpen * 0.5f)).coerceIn(0f, 1.4f)
        kWide = (-eLid).coerceAtLeast(0f)
        // 👁️ parpadeo (en ojos marcados con un toque: el ojo se cierra estirando la piel del párpado hacia abajo)
        kLid = max(blinkAmount(SystemClock.uptimeMillis()), (eLid - 0.35f).coerceAtLeast(0f) * 1.2f).coerceIn(0f, 1f)
        if (gazeDown > 0f) kLid = max(kLid, gazeDown * DOWN_LID)   // 👇👁️ (968) (aquí el ojo entero baja y se entrecierra)
        f.mouthLine?.pts?.let { mp -> kLx = mp[0]; kLy = mp[1]; kRx = mp[mp.size - 2]; kRy = mp[mp.size - 1] }

        // ---- malla deformada (solo se calcula cerca de la cara: más rápido) ----
        val fx0 = min(e1x, mx) - 2.2f * d; val fx1 = max(e2x, mx) + 2.2f * d
        val fy0 = min(e1y, e2y) - 2.0f * d; val fy1 = my + 2.2f * d
        // 🔥 Cabello que FLAMEA (solo imágenes recortadas, sin fondo): de las cejas para arriba la imagen ondula como
        //    llamas; las raíces casi no se mueven y las puntas mucho. Al hablar flamea más fuerte.
        // ✨ (22-nov-2026) cabello que se mueve: según el interruptor «Movimiento del cabello» (Efectos especiales)
        val flame = f.cutout && AvatarEffects.hair
        val hairLine = min(e1y, e2y) - 0.75f * d
        hairEnergy += ((0.8f + 0.7f * mouth.coerceIn(0f, 1f) + (if (isSpeakingNow) 0.25f else 0f)) - hairEnergy) * 0.08f
        val amp = 0.11f * d * hairEnergy
        val hw = if (flame) hairMask(f, e1x, e1y, e2x, e2y, mx, my, d) else null
        hairColorOf(f, e1x, e1y, e2x, e2y, d)   // 🎨 (23-nov-2026) el color del cabello (una vez por avatar)
        var k = 0
        // 🔥 el relieve de cada punto de la malla (una vez por avatar)
        val mz = if (FAST_MESH && kDepth != null) {
            if (meshZ == null || meshZFor !== kDepth || meshZBw != bw || meshZBh != bh) {
                val z = FloatArray((MESH + 1) * (MESH + 1))
                val g = kDepth!!; val n = com.paulrj.cumulusia.ai.AvatarDepth.GRID
                for (jj in 0..MESH) for (ii in 0..MESH) {
                    val x = bw * ii / MESH; val y = bh * jj / MESH
                    val fx = (x / bw * n - 0.5f).coerceIn(0f, n - 1f); val fy = (y / bh * n - 0.5f).coerceIn(0f, n - 1f)
                    val x0 = fx.toInt(); val y0 = fy.toInt(); val x1 = min(x0 + 1, n - 1); val y1 = min(y0 + 1, n - 1)
                    val ax = fx - x0; val ay = fy - y0
                    z[jj * (MESH + 1) + ii] = (g[y0 * n + x0] * (1 - ax) + g[y0 * n + x1] * ax) * (1 - ay) +
                        (g[y1 * n + x0] * (1 - ax) + g[y1 * n + x1] * ax) * ay
                }
                meshZ = z; meshZFor = kDepth; meshZBw = bw; meshZBh = bh
            }
            meshZ
        } else null
        val browOn = browFrame(f); kBrowPlain = browOn   // 🤨 (entrega 824) las cejas van aparte, con más detalle
        for (j in 0..MESH) for (i in 0..MESH) {
            val x = bw * i / MESH; val y = bh * j / MESH
            if (mz != null) zNow = mz[k / 2]
            var vx = x; var vy = y
            if (!(x < fx0 || x > fx1 || y < fy0 || y > fy1)) { disp(x, y); vx += dOut[0]; vy += dOut[1] }
            else if (kHeadOnly) {
                headTurn(x, y); vx += htOut[0]; vy += htOut[1]
                if (kDepth != null) { depthShift(x, y); vx += dsOut[0] * htOut[2]; vy += dsOut[1] * htOut[2] }   // 🧊
            } else if (lookX != 0f || lookY != 0f) {
                headShift(y); vx += hsOut[0]; vy += hsOut[1]   // (el resto de la cabeza también)
                if (kDepth != null) { depthShift(x, y); vx += dsOut[0]; vy += dsOut[1] }   // 🧊
            }
            if (flame && hw != null && hw[k / 2] > 0f && y < my) {
                // (× hw: solo el CABELLO flamea; la frente y la piel quedan quietas)
                // arriba: más fuerte mientras más alto (las raíces casi no se mueven, las puntas mucho)
                val wTop = if (y < hairLine) ((hairLine - y) / (1.6f * d)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) } else 0f
                // 🔥 a los lados (las puntas que salen junto a las orejas y la cara): más fuerte mientras más lejos de la cara
                val wSide = ((abs(x - ecx) - 0.85f * d) / (1.1f * d)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) } *
                    ((my - y) / (0.5f * d)).coerceIn(0f, 1f)
                val wgt = max(wTop, wSide) * hw[k / 2]
                if (wgt > 0f) {
                    val ph = y / d * 1.9f + x / d * 0.6f
                    // (más rápido que antes: ×1,5)
                    vx += amp * wgt * (sin(t * 4.7f + ph) * 0.75f + sin(t * 8.0f + ph * 1.7f) * 0.25f)
                    vy += -amp * 0.45f * wgt * (0.55f + 0.45f * sin(t * 6.3f + ph * 1.3f))   // (las puntas suben como llamas)
                }
            }
            meshVerts[k++] = vx; meshVerts[k++] = vy
        }
        kBrowPlain = false
        zNow = Float.NaN   // (los demás dibujos —boca, párpados— calculan su relieve como siempre)
        // ⚡ (23-nov-2026) Aura relámpago: los rayos van en todo el cuadro, a los lados y DETRÁS del personaje
        if (f.cutout && AvatarEffects.aura && AvatarEffects.auraFx == "lightning") drawLightning(c, w, h, tx, tx + bw * sc, s)
        val save = c.save()
        c.translate(tx, ty); c.scale(sc, sc)
        // 🔄 (2-dic-2026) GIRA CON TODO EL CUERPO al mirar a los lados (o seguirte con la cámara), como el avatar por
        //    defecto: la imagen recortada se gira en perspectiva — el lado que se acerca queda un poco más grande y el
        //    que se aleja más angosto y más bajo. Solo en imágenes recortadas (sin fondo). CUSTOM_BODY_TURN = false: como antes.
        // (con «Relieve 3D» encendido el giro lo hace la profundidad: no se inclina la imagen entera)
        if (CUSTOM_BODY_TURN && !kHeadOnly && f.cutout && kDepth == null && kotlin.math.abs(lookX) > 0.01f) {
            val yaw = lookX.coerceIn(-1f, 1f); val a = kotlin.math.abs(yaw)
            // (2-dic-2026) SIN adelgazar: el ancho total queda IGUAL (el lado que se acerca crece lo mismo que se achica el
            //    que se aleja); antes se angostaba todo y la cara se veía más flaca al girar
            val halfNear = bw / 2 * (1f + 0.07f * a); val halfFar = bw / 2 * (1f - 0.07f * a)
            val tall = 1f + 0.045f * a; val low = 1f - 0.045f * a
            val (hl, hr) = if (yaw > 0f) halfNear to halfFar else halfFar to halfNear
            val (sl, sr) = if (yaw > 0f) tall to low else low to tall
            val xl = bw / 2 - hl; val xr = bw / 2 + hr; val my2 = bh / 2
            turnSrc[0] = 0f; turnSrc[1] = 0f; turnSrc[2] = bw; turnSrc[3] = 0f; turnSrc[4] = bw; turnSrc[5] = bh; turnSrc[6] = 0f; turnSrc[7] = bh
            turnDst[0] = xl; turnDst[1] = my2 - my2 * sl; turnDst[2] = xr; turnDst[3] = my2 - my2 * sr
            turnDst[4] = xr; turnDst[5] = my2 + my2 * sr; turnDst[6] = xl; turnDst[7] = my2 + my2 * sl
            if (turnMatrix.setPolyToPoly(turnSrc, 0, turnDst, 0, 4)) c.concat(turnMatrix)
        }
        if (!kHeadOnly) c.rotate(sin(t * 0.45f) * 0.8f, ecx, ecy + 0.5f * d)   // (la cabeza se mueve un poquito)
        // ✨ aura de energía DETRÁS del personaje: según el interruptor «Aura» (Efectos especiales)
        if (f.cutout && AvatarEffects.aura) {
            val au = c.save(); val lean = danceTilt + headTilt
            if (lean != 0f) c.rotate(Math.toDegrees(lean.toDouble()).toFloat() * 0.7f, ecx, my + 1.1f * d)   // 💃 (960) 🙆 (961) (acompaña a la cabeza)
            drawAura(c, f, bw, bh, ecx, my + 1.2f * d, d, t); c.restoreToCount(au)
        }
        c.drawBitmapMesh(bmp, MESH, MESH, meshVerts, 0, null, 0, bmpPaint)
        if (browOn) { drawBrowPatch(c, f, bw, bh); drawFrown(c, f) }     // 🤨 (entrega 824) · 😠 (entrega 826)
        drawNeck(c, f)                                         // 🦒 (entrega 822)

        // ---- interior de la boca (oscuro, con dientes) ----
        val ml = f.mouthLine
        if (!f.hidden[2] && kOpen > 0.03f && ml != null) {   // ⏭️ (sin boca: no se dibuja el interior)
            // ✏️ boca dibujada: el hueco va entre el labio de arriba (quieto) y el de abajo (que bajó), con TU forma
            val cell = max(bw, bh) / MESH
            val n = 24
            val topX = FloatArray(n + 1); val topY = FloatArray(n + 1); val botX = FloatArray(n + 1); val botY = FloatArray(n + 1)
            var maxGap = 0f
            for (q in 0..n) {
                val x = kLx + (kRx - kLx) * q / n
                val ly = mouthYAt(ml, x)
                disp(x, ly - cell); topX[q] = x + dOut[0]; topY[q] = ly - cell * 0.2f + dOut[1]
                disp(x, ly + cell); botX[q] = x + dOut[0]; botY[q] = ly + cell * 0.2f + dOut[1]
                // (en las puntas los labios se juntan: el hueco termina en punta, con la forma de tu línea)
                val pr = mouthProfile(x)
                botY[q] = topY[q] + (botY[q] - topY[q]) * Math.pow(pr.toDouble(), 0.35).toFloat()
                maxGap = max(maxGap, botY[q] - topY[q])
            }
            val realTeeth = TEETH_REAL && !AvatarEffects.darkMouth      // 🦷 (entrega 815)
            if (realTeeth) roundJaw(topX, topY, botY)
            if (realTeeth && TEETH_FIXED) {   // 🦷 (entrega 830) dónde está el labio de arriba con la boca cerrada: ahí van fijos los dientes
                val o0 = kOpen; val s0 = eSmile; kOpen = 0f; eSmile = 0f
                for (q in 0..n) { val x = kLx + (kRx - kLx) * q / n; val ly = mouthYAt(ml, x); disp(x, ly - cell); restX[q] = x + dOut[0]; restY[q] = ly - cell * 0.2f + dOut[1] }
                kOpen = o0; eSmile = s0
            }
            if (maxGap > 1.5f) {
                path.reset(); path.moveTo(topX[0], topY[0])
                for (q in 1..n) path.lineTo(topX[q], topY[q])
                for (q in n downTo 0) path.lineTo(botX[q], botY[q])
                path.close()
                fill.color = if (AvatarEffects.darkMouth) Color.argb(245, 0, 0, 0) else Color.argb(238, 30, 10, 18); c.drawPath(path, fill)
                if (realTeeth) drawTeeth(c, path, topX, topY, botX, botY, kOpen, eSmile, f.real)
                else if (!AvatarEffects.darkMouth && (kOpen > 0.22f || eTeeth > 0.3f)) {   // 🦷 (negra: sin dientes blancos)
                    // dientes de arriba: una franja clara pegada al labio de arriba
                    c.save(); c.clipPath(path)
                    path.reset(); path.moveTo(topX[0], topY[0])
                    for (q in 1..n) path.lineTo(topX[q], topY[q])
                    for (q in n downTo 0) path.lineTo(topX[q], topY[q] + (botY[q] - topY[q]) * 0.33f)
                    path.close()
                    fill.color = Color.argb(205, 238, 238, 242); c.drawPath(path, fill)
                    c.restore()
                }
            }
        } else if (!f.hidden[2] && kOpen > 0.03f) {
            val carried = c.save(); headCarry(c, mx, my)   // 💃 (960)
            val hw = 0.16f * d * eMw * (0.8f + 0.2f * kOpen)
            val hh = kOpen * 0.075f * d
            val oy = my + kOpen * 0.07f * d - eSmile * 0.02f * d
            tmp.set(mx - hw, oy - hh, mx + hw, oy + hh)
            path.reset(); path.addOval(tmp, Path.Direction.CW)
            fill.color = Color.BLACK
            fill.shader = if (AvatarEffects.darkMouth) RadialGradient(mx, oy, hw, intArrayOf(Color.argb(250, 0, 0, 0), Color.argb(240, 0, 0, 0), Color.argb(170, 0, 0, 0)),
                floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
            else RadialGradient(mx, oy, hw, intArrayOf(Color.argb(240, 26, 8, 16), Color.argb(230, 40, 14, 24), Color.argb(150, 60, 24, 34)),
                floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
            c.drawPath(path, fill); fill.shader = null
            if (TEETH_REAL && !AvatarEffects.darkMouth) {   // 🦷👅 (entrega 815) boca marcada con un toque: la misma fila derecha
                for (q in 0..24) {
                    val u = q / 12f - 1f; val e = hh * kotlin.math.sqrt(max(0f, 1f - u * u))
                    tapTx[q] = mx + hw * u; tapTy[q] = oy - e; tapBy[q] = oy + e
                    restX[q] = mx + 0.15f * d * u; restY[q] = my - 0.004f * d   // 🦷 (entrega 830) fijos
                }
                drawTeeth(c, path, tapTx, tapTy, tapTx, tapBy, kOpen, eSmile, f.real)
            } else if (!AvatarEffects.darkMouth && (kOpen > 0.22f || eTeeth > 0.3f)) {   // 🦷
                c.save(); c.clipPath(path)
                fill.color = Color.argb(200, 235, 235, 240)
                tmp.set(mx - hw * 0.8f, oy - hh * 1.2f, mx + hw * 0.8f, oy - hh * 0.45f); c.drawOval(tmp, fill)
                c.restore()
            }
            c.restoreToCount(carried)
        }

        // ---- ✏️ ojos dibujados: el párpado baja con la forma EXACTA que trazaste, del color de la piel de alrededor ----
        val blinkNow = blinkAmount(SystemClock.uptimeMillis())
        // 👀 ojos marcados con un toque: el iris también mira (se esconde al parpadear o entrecerrar)
        if (kLid < 0.2f && eLid < 0.3f) for (e in 0..1) {
            if (f.eyes[e] != null) continue
            val es = f.tapEyes[e] ?: continue
            if (!AvatarEffects.eyeMove) continue   // 👁️ ojos quietos: queda el ojo de la imagen tal cual
            val ir = es.iris; val ho = es.hole
            if (!f.real && (ir == null || ho == null || ir.isRecycled || ho.isRecycled)) continue
            val cols = es.xs.size
            if ((if (es.xs[cols / 2] > kEcx) gWinkR else gWinkL) > 0.2f) continue   // 😉 (ese ojo cerrado)
            disp(es.xs[cols / 2], (es.top[cols / 2] + es.bot[cols / 2]) / 2)
            val ox = dOut[0]; val oy = dOut[1]
            if (f.real) { val st = c.save(); eyeTurn(c, es, ox, oy); drawRealGaze(c, f.bitmap, es, ox, oy); c.restoreToCount(st); continue }   // 🧑 persona real: sin cortar el iris
            if (ir == null || ho == null) continue
            val mvx = (gazeX * 1.6f).coerceIn(-1f, 1f) * pairMove(es, false)
            val mvy = (gazeY * 1.6f).coerceIn(-1f, 1f) * pairMove(es, true) * (1f - gazeDown) + (if (otherEye(es)?.let { it.iris == null } == true) 0f else downDrop(es)) + mvx * es.slope   // (sigue la inclinación del ojo) 👇👁️ (968)
            // (iris pegado arriba: al moverse baja un poco y se ve ENTERO; quieto vuelve arriba y se ve a la mitad)
            val drop = if (es.irisDy < 0f) (kotlin.math.hypot(gazeX, gazeY) * 2.2f).coerceIn(0f, 1f) * (-es.irisDy) * 0.55f else 0f
            path.reset()
            for (q in 0 until cols) { val y = es.top[q] + (es.bot[q] - es.top[q]) * es.clipTop; if (q == 0) path.moveTo(es.xs[q] + ox, y + oy) else path.lineTo(es.xs[q] + ox, y + oy) }
            for (q in cols - 1 downTo 0) path.lineTo(es.xs[q] + ox, es.bot[q] - (es.bot[q] - es.top[q]) * 0.06f + oy)
            path.close()
            c.save(); eyeTurn(c, es, ox, oy); c.clipPath(path)
            c.drawBitmap(ho, es.irisX + ox, es.irisY + oy, bmpPaint)
            c.drawBitmap(ir, es.irisX + ox + mvx, es.irisY + es.irisDy + oy + mvy + drop, bmpPaint)
            c.restore()
        }
        for (e in 0..1) {
            val es = f.eyes[e] ?: continue
            val cols = es.xs.size
            val lid = max(max(max(blinkNow, eLid.coerceAtLeast(0f) * 0.6f), gazeDown * DOWN_LID),   // 👇👁️ (968: mirando el chat, a la mitad)
                if (es.xs[cols / 2] > kEcx) gWinkR else gWinkL).coerceIn(0f, 1f)   // 😉 (+ guiño a pedido)
            val low = if (ONLY_UPPER_LID) 0f else (eLow * 0.5f).coerceIn(0f, 0.5f)   // (entrega 802: sin párpado de abajo)
            var eh = 1f
            for (q in 0 until cols) eh = max(eh, es.bot[q] - es.top[q])
            val pad = eh * 0.18f
            val midY = (es.top[cols / 2] + es.bot[cols / 2]) / 2
            disp(es.xs[cols / 2], midY)          // (el ojo se mueve junto con la cara: cejas, giro…)
            val ox = dOut[0]; val oy = dOut[1]
            // 👀 el iris mira para donde mira el avatar (te sigue con la mirada, mira a los lados…), como el original
            val ir = es.iris; val ho = es.hole
            val turned = c.save(); eyeTurn(c, es, ox, oy)      // 🔄 (entrega 821) el iris gira junto con la cara
            if (!AvatarEffects.eyeMove) { /* 👁️ ojos quietos: el ojo de la imagen tal cual (el parpadeo sigue) */ }
            else if (f.real && lid < 0.97f) drawRealGaze(c, f.bitmap, es, ox, oy)   // 🧑 persona real: sin cortar el iris
            else if (lid < 0.97f && cutBoth(f.bitmap, es) && drawCutGaze(c, f.bitmap, es, ox, oy)) { /* 👁️ (entrega 803) el iris completo, también en personajes */ }
            else if (ir == null && lid < 0.97f) drawCutGaze(c, f.bitmap, es, ox, oy)   // 👁️ (entrega 800: tu línea tomó las pestañas)
            else if (ir != null && ho != null && !ir.isRecycled && !ho.isRecycled && lid < 0.97f) {
                val mvx = (gazeX * 1.6f).coerceIn(-1f, 1f) * pairMove(es, false)
            val mvy = (gazeY * 1.6f).coerceIn(-1f, 1f) * pairMove(es, true) * (1f - gazeDown) + (if (otherEye(es)?.let { it.iris == null } == true) 0f else downDrop(es)) + mvx * es.slope   // (sigue la inclinación del ojo) 👇👁️ (968)
            // (iris pegado arriba: al moverse baja un poco y se ve ENTERO; quieto vuelve arriba y se ve a la mitad)
            val drop = if (es.irisDy < 0f) (kotlin.math.hypot(gazeX, gazeY) * 2.2f).coerceIn(0f, 1f) * (-es.irisDy) * 0.55f else 0f
                path.reset()
                for (q in 0 until cols) { val y = es.top[q] + (es.bot[q] - es.top[q]) * es.clipTop; if (q == 0) path.moveTo(es.xs[q] + ox, y + oy) else path.lineTo(es.xs[q] + ox, y + oy) }
                for (q in cols - 1 downTo 0) path.lineTo(es.xs[q] + ox, es.bot[q] - (es.bot[q] - es.top[q]) * 0.06f + oy)
                path.close()
                c.save(); c.clipPath(path)
                c.drawBitmap(ho, es.irisX + ox, es.irisY + oy, bmpPaint)
                c.drawBitmap(ir, es.irisX + ox + mvx, es.irisY + es.irisDy + oy + mvy + drop, bmpPaint)
                c.restore()
            }
            c.restoreToCount(turned)
            // ✏️ (entrega 798) el párpado SOLO dentro de tu línea (799: también en persona real, y sólido)
            val inside = if (f.real) LID_INSIDE_LINE_REAL else LID_INSIDE_LINE
            if (inside) drawLidInside(c, es, lid, low, eh, pad, f.real, f.bitmap)
            if (!inside && lid > 0.02f) {
                path.reset()
                path.moveTo(es.xs[0] + ox - pad * 0.3f, es.top[0] - pad + oy)
                for (q in 0 until cols) path.lineTo(es.xs[q] + ox, es.top[q] - pad + oy)
                path.lineTo(es.xs[cols - 1] + ox + pad * 0.3f, es.top[cols - 1] - pad + oy)
                for (q in cols - 1 downTo 0) {
                    val ey = es.top[q] + (es.bot[q] - es.top[q]) * lid
                    path.lineTo(es.xs[q] + ox, ey + oy + (if (lid > 0.9f) pad * 0.5f else 0f))
                }
                path.close()
                // 🧑 (22-nov-2026) PERSONA REAL: el párpado se hace con la PIEL DE VERDAD de la foto (la de justo arriba del
                //    ojo, estirada hacia abajo al cerrarlo) → mismo tono, sombras y textura de cada persona (piel blanca,
                //    trigueña, morena, canela, amarilla o negra), y encima una sombra suave hacia las pestañas.
                //    (anime: igual que antes, el color parejo de la piel)
                if (!(f.real && drawRealLid(c, f.bitmap, es, lid, pad, eh, ox, oy))) {
                    fill.color = Color.BLACK; fill.shader = LinearGradient(0f, es.top[0] - pad + oy, 0f, midY + eh * 0.5f + oy,
                        es.skin, darker(es.skin, 0.88f), Shader.TileMode.CLAMP)
                    c.drawPath(path, fill); fill.shader = null
                }
                // pestañas: el borde del párpado con el color del trazo del ojo (en anime, la línea negra)
                path.reset()
                for (q in 0 until cols) {
                    val ey = es.top[q] + (es.bot[q] - es.top[q]) * lid
                    if (q == 0) path.moveTo(es.xs[q] + ox, ey + oy) else path.lineTo(es.xs[q] + ox, ey + oy)
                }
                // (persona real: pestañas más finas y del tono oscuro de su propia piel, no una raya negra marcada)
                // (23-nov-2026: más suave y fina todavía: antes se veía como una raya marcada alrededor del ojo cerrado)
                if (f.real) { val dk = darker(es.skin, 0.45f); stroke.color = Color.argb(140, Color.red(dk), Color.green(dk), Color.blue(dk)); stroke.strokeWidth = max(1f, eh * 0.05f) }
                else { stroke.color = es.line; stroke.strokeWidth = max(1.5f, eh * 0.12f) }
                c.drawPath(path, stroke)
            }
            if (!inside && low > 0.02f) {
                path.reset()
                for (q in 0 until cols) {
                    val ey = es.bot[q] - (es.bot[q] - es.top[q]) * low
                    if (q == 0) path.moveTo(es.xs[q] + ox, ey + oy) else path.lineTo(es.xs[q] + ox, ey + oy)
                }
                for (q in cols - 1 downTo 0) path.lineTo(es.xs[q] + ox, es.bot[q] + pad * 0.6f + oy)
                path.close()
                fill.color = es.skin; c.drawPath(path, fill)
            }
        }

        // ---- pestañas de los ojos marcados con un toque: cuando el ojo está cerrado se marca una línea oscura suave ----
        run {
            for (e in 0..1) {
                if (f.eyes[e] != null || f.hidden[e]) continue   // ⏭️
                val ex = if (e == 0) e1x else e2x; val ey = if (e == 0) e1y else e2y
                val lidE = max(kLid, if (ex > kEcx) gWinkR else gWinkL)   // 😉 (+ guiño a pedido)
                if (lidE <= 0.55f) continue
                val carried = c.save(); headCarry(c, ex, ey)   // 💃 (960)
                stroke.color = Color.argb(((lidE - 0.55f) * 300).toInt().coerceIn(0, 140), 20, 14, 18); stroke.strokeWidth = 0.02f * d
                path.reset(); path.moveTo(ex - 0.2f * d, ey + 0.03f * d); path.quadTo(ex, ey + 0.08f * d, ex + 0.2f * d, ey + 0.03f * d)
                c.drawPath(path, stroke)
                if (f.real) drawCurveHairs(c, hairSetTap, ex > kEcx, 0.03f * d, 0.0052f * d, lidE, (if (f.lashTone != 0) f.lashTone else Color.rgb(20, 14, 18)).let { Color.argb(Color.alpha(stroke.color), Color.red(it), Color.green(it), Color.blue(it)) }, false,   // 🪮 (948) 🎨 (950)
                    { q -> ex - 0.2f * d + 0.4f * d * q }, { q -> ey + 0.03f * d + 0.1f * d * q * (1f - q) })
                c.restoreToCount(carried)
            }
        }
        c.restoreToCount(save)

        // brillo azul suave en los bordes (para que siga pareciendo un holograma de IA)
        if (f.cutout) return
        fill.color = Color.BLACK; fill.shader = RadialGradient(w / 2, h * 0.45f, max(w, h) * 0.75f,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, accent((50 + glow * 70).toInt())), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, fill); fill.shader = null
    }

    private fun darker(c: Int, f: Float) = Color.rgb((Color.red(c) * f).toInt(), (Color.green(c) * f).toInt(), (Color.blue(c) * f).toInt())

    // ------------------------------------------------------------------ animación
    private fun update(now: Long, t: Float, dt: Float) {
        // 👁️ Parpadeo: solo, cada 2 a 5 segundos (a veces dos seguidos)
        if (blinkStart < 0 && now >= nextBlink) { blinkStart = now; doubleBlink = rnd.nextFloat() < 0.18f }
        if (blinkStart >= 0 && now - blinkStart > (if (doubleBlink) 480 else 220)) {
            blinkStart = -1; nextBlink = now + 2000 + rnd.nextInt(3000)
        }
        // 👀 La mirada cambia de punto cada tanto
        if (now >= nextGaze) {
            gazeTX = (rnd.nextFloat() - 0.5f) * 0.9f; gazeTY = (rnd.nextFloat() - 0.5f) * 0.5f
            if (rnd.nextFloat() < 0.45f) { gazeTX = 0f; gazeTY = 0f }   // (casi siempre te mira a ti)
            nextGaze = now + 1200 + rnd.nextInt(2600)
        }
        // 👀 «mira arriba / abajo / a la izquierda / a la derecha»: la cara gira y los ojos miran hacia allá
        // (921: si está hablando, la cara de pensar o un vistazo suyo que siguiera en curso se corta; lo que le pides TÚ se cumple)
        val talksNow = AvatarVoice.isSpeaking()
        val faceFront = TALK_FACE_FRONT && newLook()
        if (faceFront && talksNow && now < AvatarLook.until && now >= AvatarLook.askedUntil) AvatarLook.until = 0L
        val looking = now < AvatarLook.until
        // 👁️ (Avatar visión) te sigue con la mirada: la cara gira un poco hacia donde estás
        val following = !looking && now < AvatarLook.followUntil
        // 😤 (27-nov-2026) pose orgullosa: la cara se gira a un lado y el mentón sube
        val proud = now < AvatarGesture.proudUntil
        // 👀 (14-dic-2026) MIRADA CURIOSA: cada 8 a 20 s, si nadie está hablando, gira la cara por su cuenta hacia un
        //    lado (o un poco arriba / abajo) entre 1,2 y 2,6 s, como alguien que echa un vistazo, y vuelve a mirarte.
        //    No lo hace mientras habla, mientras tú hablas, ni cuando la IA le pidió mirar a un lado.
        // 🎵 (14-dic-2026) Baila solo mientras suena la música: si la apagas, para (aunque el botón siga encendido)
        val dancingNow = AvatarDance.dancingNow(now)
        danceAmp += ((if (dancingNow && !proud && !looking) 1f else 0f) - danceAmp) * (1f - exp(-dt * (if (dancingNow) 1.7f else 3f)))
        if (danceAmp < 0.01f) danceAmp = 0f
        // 👀 (15-dic-2026) CURIOUS_WORDS_ONLY: «hablando» = el micrófono entendió palabras (antes contaba también el
        //    ruido de la pieza y por eso casi nunca echaba el vistazo). false: como antes.
        val calm = !looking && !proud && danceAmp == 0f && !AvatarVoice.isSpeaking() &&
            now - (if (CURIOUS_WORDS_ONLY) AvatarVoice.userWordsAt else AvatarVoice.userTalkAt) > 2500L
        // 👀 (917) avatares personalizados: en orden, y también mientras ella habla. Cuando hablas TÚ, te mira a ti (con Gemini Live
        //    se sabe por el micrófono: ahí el reconocimiento de voz del teléfono no se usa)
        val alive = LOOK_ALIVE && newLook()
        if (alive) {
            val live = com.paulrj.cumulusia.ai.GeminiLive
            val youTalk = !faceFront && !AvatarVoice.isSpeaking() && (now - AvatarVoice.userWordsAt < 2500L || live.userVoice() || live.replyComing())
            val free = AvatarEffects.curiousLook && !looking && !proud && danceAmp == 0f && !youTalk &&
                !(faceFront && (talksNow || gestureNow(now))) && !(LOOK_ONLY_FACING && !facingNow(following))
            lookAround.step(now, free, restart = faceFront, hold = faceFront && (nodStart >= 0 || now < listenBrowUntil))
            curiousYaw = lookAround.yaw; curiousPitch = lookAround.pitch
        } else if (!AvatarEffects.curiousLook || !calm) {
            if (!calm) curiousUntil = 0L
            if (nextCurious < now + 4000L) nextCurious = now + 4000L + rnd.nextInt(6000)
        } else if (now >= nextCurious && now >= curiousUntil) {
            val side = if (rnd.nextBoolean()) 1f else -1f
            curiousYaw = side * (0.35f + rnd.nextFloat() * 0.35f)
            curiousPitch = (rnd.nextFloat() - 0.4f) * 0.35f
            if (rnd.nextFloat() < 0.2f) { curiousYaw *= 0.3f; curiousPitch = if (rnd.nextBoolean()) 0.32f else -0.22f }   // (a veces arriba o abajo)
            curiousUntil = now + 1200L + rnd.nextInt(1400)
            nextCurious = now + 8000L + rnd.nextInt(12000)
        }
        val curious = if (alive) lookAround.away else AvatarEffects.curiousLook && calm && now < curiousUntil
        // 🎵 (14-dic-2026) BAILANDO (botón 🎵): la cabeza baja en cada golpe de la música y se balancea de lado a lado
        //    cada dos golpes, sonriendo. Entra suave (0,6 s). Mientras habla, baila más despacito.
        var danceX = 0f; var danceY = 0f
        danceTurn = 0f; danceTilt = 0f; danceNod = 0f
        danceSoft += ((if (AvatarVoice.isSpeaking()) 0.65f else 1f) - danceSoft) * (1f - exp(-dt * 4f))
        // 💃 (960) Cumulus y personalizados: en cada golpe la cabeza llega a un lado y baja; entre golpe y golpe pasa por el centro y sube
        val groove = DANCE_HEAD > 0f && danceAmp > 0f && (AvatarCustom.face != null || AvatarEffects.style != 2)
        if (groove) {
            dancePh = (dancePh + dt * 1000f / (2f * AvatarDance.periodMs.coerceIn(300L, 1100L))) % 1f
            val side = kotlin.math.cos(dancePh * 2f * PI.toFloat())
            // (con fondo, la imagen no se puede ladear sin mostrar el borde: ahí gira y baja un poco más)
            val a = danceAmp * danceSoft * DANCE_HEAD; val flat = AvatarCustom.face?.cutout == false
            danceTurn = side * a * (if (flat) 0.50f else 0.32f)
            danceTilt = if (flat) 0f else side * a * 0.040f
            danceNod = side * side * a * (if (flat) 1.5f else 1f)
        } else dancePh = 0f
        if (danceAmp > 0f && !proud && !looking) {
            val per = AvatarDance.periodMs.coerceIn(300L, 1100L)
            val ref = if (AvatarDance.lastBeat > 0L && now - AvatarDance.lastBeat < per * 3) AvatarDance.lastBeat else AvatarDance.startedAt
            val ph = ((now - ref).coerceAtLeast(0L) % per) / per.toFloat()
            val ramp = danceAmp * (if (AvatarVoice.isSpeaking()) 0.45f else 1f)
            if (!groove) {   // (Emo)
                danceY = (0.5f + 0.5f * kotlin.math.cos(ph * 2f * PI.toFloat())) * ramp
                danceX = sin(((now - AvatarDance.startedAt) / (2f * per)) * 2f * PI.toFloat()) * 0.22f * ramp
            }
            // (😄 la alegría de cuando vuelve la música se respeta mientras dura)
            if (dancingNow && (now >= AvatarMood.until || AvatarMood.current != AvatarMood.SATISFACTION &&
                    AvatarMood.current != AvatarMood.AMUSEMENT && AvatarMood.current != AvatarMood.JOY))
                AvatarMood.set(if ((now / 4000L) % 3L == 0L) AvatarMood.AMUSEMENT else AvatarMood.SATISFACTION, 1500L)
        }
        // 😌 (14-dic-2026) BAILANDO CON LOS OJOS CERRADOS: a los 4 s de empezar a bailar cierra los ojos 3 s (sigue
        //    moviendo la cabeza) y los abre; 10 s después lo hace otra vez, y ya no más en esa canción. Si apagas la
        //    música y la vuelves a poner, vuelve a hacerlo 2 veces. Si justo está hablando, espera a que termine.
        if (dancingNow) {
            if (danceSessionAt == 0L) { danceSessionAt = now; danceEyesDone = 0; danceEyesNext = now + 4000L; danceEyesUntil = 0L }
            if (danceEyesUntil == 0L && danceEyesDone < 2 && now >= danceEyesNext && !AvatarVoice.isSpeaking()) {
                danceEyesUntil = now + 3000L; danceEyesDone++
            }
        } else if (danceAmp == 0f) { danceSessionAt = 0L; danceEyesUntil = 0L }
        if (danceEyesUntil > 0L && (now >= danceEyesUntil || !dancingNow)) { danceEyesUntil = 0L; danceEyesNext = now + 10_000L }
        danceEyes += ((if (danceEyesUntil > 0L) 1f else 0f) - danceEyes) * (1f - exp(-dt * 6f))
        if (danceEyes < 0.01f) danceEyes = 0f
        if (danceEyes > 0f) { blinkStart = -1; nextBlink = now + 1500L }   // (no parpadea mientras los tiene cerrados)
        val lx = if (proud) 0.75f else if (looking) AvatarLook.yaw else if (danceAmp > 0f) danceX else if (curious) curiousYaw else if (following) AvatarLook.followYaw else 0f
        val ly = if (proud) 0.3f else if (looking) AvatarLook.pitch else if (curious) curiousPitch else if (following) AvatarLook.followPitch else 0f
        // (921: si justo miraba a un lado y le toca hablar, vuelve al frente al doble de rápido)
        val backQuick = faceFront && talksNow && !looking && !following && !proud && danceAmp == 0f && now >= AvatarLook.glanceUntil + 900L   // (966: del vistazo al chat vuelve suave)
        val kl = 1f - exp(-dt * (if (backQuick) 8f else 4f))
        // 🔄 (1-ene-2027, entrega 953) la cabeza gira un poquito más hacia los dos lados (los ojos, el baile y la pose orgullosa: igual que antes)
        val hx = if (proud || (!looking && danceAmp > 0f)) lx else (lx * HEAD_TURN_MORE).coerceIn(-1.28f, 1.28f)
        // 🙇 (961) hacia abajo y hacia arriba la cabeza acompaña a la mirada (seguirte con la cámara y la pose orgullosa: igual que antes)
        val hy = if (HEAD_MOVES && !proud && (looking || curious)) ly * HEAD_PITCH_MORE else ly
        lookXBase += (hx - lookXBase) * kl; lookYBase += (hy - lookYBase) * kl
        lookX = lookXBase + danceTurn   // 💃 (960)
        if (looking || following || proud || curious) { gazeTX = lx * 0.95f; gazeTY = -ly * 0.9f; nextGaze = now + 800 }
        else if (now < AvatarLook.glanceUntil + 1500L) { gazeTX = 0f; gazeTY = 0f; nextGaze = now + 800 }   // 👇👁️ (968) al levantar la cara, te mira a ti
        // 👁️ (918) y cuando la cabeza vuelve al frente, los ojos vuelven CON ella (antes se quedaban hasta 0,8 s mirando al lado) y te miran
        else if (alive && AvatarEffects.curiousLook && danceAmp == 0f) { gazeTX = 0f; gazeTY = 0f; nextGaze = now + 800 }
        // 👂 (27-nov-2026) MIENTRAS TÚ HABLAS (Cumulus, Emo y avatares personalizados): te mira, asiente con la cabeza
        //    cada 2 a 3,5 s, a veces levanta las cejas y sonríe un poquito; al callarte vuelve a lo normal
        val userTalking = !proud && !AvatarVoice.isSpeaking() && now - AvatarVoice.userTalkAt < 900L
        if (userTalking) {
            val aside = faceFront && curious   // (921: está mirando a un lado: los ojos van con la cara y no asiente hasta volver)
            if (!looking && !following && !aside) { gazeTX = 0f; gazeTY = 0f; nextGaze = now + 800 }
            if (nextNod == 0L) nextNod = now + 400 + rnd.nextInt(600)
            if (now >= nextNod && nodStart < 0 && !aside) {
                nodStart = now; nextNod = now + 2000 + rnd.nextInt(1500)
                if (rnd.nextFloat() < 0.35f) listenBrowUntil = now + 800
            }
        } else nextNod = 0L
        var nod = 0f
        // 🙂 (5-dic-2026) ASENTIR MÁS SUAVE: baja la cabeza menos de la mitad que antes (0,13 en vez de 0,32) y un poco
        //    más lento (0,7 s en vez de 0,56 s). Interruptor: NOD_SOFT = false lo deja como antes.
        val nodMs = if (NOD_SOFT) 700f else 560f
        if (nodStart >= 0) {
            val e = (now - nodStart) / nodMs
            if (e >= 1f) nodStart = -1 else nod = sin(e * PI.toFloat()) * (if (e < 0.5f) 1f else 0.85f)
        }
        lookY = lookYBase - nod * (if (NOD_SOFT) 0.13f else 0.32f) - danceY * 0.11f - danceNod * 0.24f   // (la cara baja un poquito y vuelve: un «ajá») · 🎵 al ritmo
        val k = 1f - exp(-dt * 14f)
        gazeX += (gazeTX - gazeX) * k; gazeY += (gazeTY - gazeY) * k
        // 👇👁️ (968) los ojos bajan junto con la cara cuando mira el chat, y suben cuando la levanta
        val downTo = if (GLANCE_EYES && looking && !proud && now < AvatarLook.glanceUntil) 1f else 0f
        gazeDown += (downTo - gazeDown) * (1f - exp(-dt * (if (downTo == 1f) 13f else 10f)))
        if (downTo == 0f && gazeDown < 0.01f) gazeDown = 0f

        // 👄 Boca: con la voz real si llega; si no, un ritmo de sílabas mientras habla
        AvatarVoice.tick(now)
        var target = 0f
        val speaking = AvatarVoice.isSpeaking()
        val listening = !speaking && AvatarVoice.isListening()
        if (speaking) {
            if (!isSpeakingNow) speakStartAt = now
            val age = (now - AvatarVoice.levelAt).toFloat()
            // 🗣️ sílabas suaves (~4 por segundo, como una persona), sin saltos bruscos
            val ph = t * 2f * PI.toFloat() * 3.8f
            val syl = 0.5f - 0.5f * cos(ph + 0.6f * sin(t * 1.7f))
            val synthetic = 0.12f + 0.5f * syl * (0.75f + 0.25f * sin(t * 0.9f))
            // 😠 Abre harto la boca SOLO si está enojada (te insultaron o te dijeron algo feo); hablando normal, como al principio
            val boost = if (AvatarMood.current in 0..3) 1.7f else 1f
            val fast = if (age < 220f) AvatarVoice.level else 0f
            slowLevel += (fast - slowLevel) * (1f - exp(-dt * 2.5f))
            peakLevel = maxOf(fast, peakLevel * exp(-dt * 0.4f))
            // 👇📰 (966) empieza a leer la noticia 1, la 2, la 3…: mira el chat
            if (!com.paulrj.cumulusia.ai.GeminiLive.active && AvatarMood.telling) AvatarLook.tellUntil = now + 1200L   // 🙆 (968)
            if (!com.paulrj.cumulusia.ai.GeminiLive.active && AvatarMood.partStarts(now, AvatarVoice.source == 1 && fast < maxOf(0.05f, peakLevel * 0.18f))) AvatarLook.glance()
            target = when (AvatarVoice.source) {
                // volumen real: cuando suena, la boca ABRE Y CIERRA por sílabas (~4 por segundo) — antes quedaba
                // casi abierta y solo «tiritaba»; en cada pausa de la voz se cierra
                // (pausa = la voz baja mucho de lo que venía sonando: no solo silencio total, así se ven las pausas cortas)
                1 -> if (fast < maxOf(0.05f, peakLevel * 0.18f)) 0f else {
                    val amp = (0.22f + slowLevel * 1.2f).coerceAtMost(0.55f)
                    val dip = (fast / (slowLevel * 0.8f + 0.02f)).coerceIn(0f, 1f)   // (baja la voz → cierra)
                    amp * (0.02f + 0.98f * syl) * dip * boost
                }
                2 -> when {                                                                   // aviso por palabra
                    // mientras suena la palabra: abre y cierra por sílabas
                    now < AvatarVoice.wordUntil -> AvatarVoice.level * (0.45f + 0.55f * syl) * 0.75f * boost
                    // pausa entre palabras o frases: la boca se CIERRA (antes seguía moviéndose ~0,5 s y tapaba la pausa)
                    age < 1600f || AvatarVoice.levelAt >= speakStartAt -> 0f
                    else -> synthetic * boost                                                 // (el teléfono no avisa: sílabas)
                }
                else -> synthetic * boost
            }
        }
        isSpeakingNow = speaking; isListeningNow = listening
        // (abre y cierra con suavidad, como los labios de verdad: antes 30 / 16 y se veía tiritando)
        // (abre y cierra rápido pero sin saltos: así se ve que la boca cierra entre sílabas; antes 13 / 9 y no alcanzaba a cerrar)
        val attack = if (target > mouth) 1f - exp(-dt * 18f) else 1f - exp(-dt * 15f)
        mouth += (target.coerceIn(0f, 1f) - mouth) * attack
        // 🎭 gesto: el que pidió la frase (mientras dure) o neutro; escuchando = un poquito atento
        val nowMs = SystemClock.uptimeMillis()
        // (mientras habla: el gesto de la frase que va diciendo, al compás de la voz)
        val moodId = if (speaking) AvatarMood.moodWhileSpeaking(nowMs) else AvatarMood.current
        val active = moodId >= 0 && (nowMs < AvatarMood.until || speaking)
        val ex = if (active) AvatarMood.EXPRS[moodId] else if (listening) AvatarMood.EXPRS[AvatarMood.ALERTNESS] else AvatarMood.NEUTRAL_EXPR
        val w = if (!active && listening) 0.5f else 1f
        val ke = 1f - exp(-dt * 5f)
        eBIn += (ex.bIn * w - eBIn) * ke; eBOut += (ex.bOut * w - eBOut) * ke
        // 👁️ (920) avatares personalizados: al conversar los ojos quedan como en la imagen (los gestos ya no los entrecierran)
        val calmEyes = CALM_EYES && newLook() && nowMs >= AvatarMood.askedUntil
        eLid += ((if (calmEyes) min(ex.lid, 0f) else ex.lid) * w - eLid) * ke
        val listenSmile = if (!speaking && now - AvatarVoice.userTalkAt < 900L && !(faceFront && curious)) 0.12f else 0f   // 👂 (sonrisita al escucharte)
        eLow += ((if (calmEyes) 0f else ex.low) * w - eLow) * ke; eSmile += (ex.smile * w + listenSmile + (if (proud) -0.25f else 0f) - eSmile) * ke; eMw += ((1f + (ex.mw - 1f) * w) - eMw) * ke
        eOpen += (ex.open * w - eOpen) * ke; eTeeth += (ex.teeth * w - eTeeth) * ke; eFore += (ex.fore * w - eFore) * ke
        eNose += (ex.nose * w - eNose) * ke
        // 🙆 (1-ene-2027, entrega 961) LA CABEZA INCLINADA hacia un hombro, mirándote de frente: si se lo pides; cuando algo le da pena (lento, a un lado y
        //    después al otro); y a veces por su cuenta
        val sad = HEAD_MOVES && active && moodId in AvatarMood.DEJECTION..AvatarMood.GRIEF && danceAmp == 0f && !looking && !proud && now >= AvatarLook.tellUntil   // (968: relatando, no)
        if (!sad) { if (penaSide != 0f) { penaLast = penaSide; penaSide = 0f } }
        else if (penaSide == 0f || now >= penaNext) { penaSide = if (penaSide == 0f) -penaLast else -penaSide; penaNext = now + 3600L + rnd.nextInt(1200) }
        val tiltTo = HEAD_TILT * when {
            now < AvatarLook.tiltUntil && !proud -> AvatarLook.tilt
            sad -> penaSide * (if (moodId == AvatarMood.DEJECTION) 0.6f else if (moodId == AvatarMood.MELANCHOLY) 0.8f else 1f)
            alive && curious && !proud -> lookAround.tilt * 0.7f
            else -> 0f
        }
        val kt = 1f - exp(-dt * (if (sad) 3.4f else 5f))
        tiltMid += (tiltTo - tiltMid) * kt; headTilt += (tiltMid - headTilt) * kt   // (parte y llega suave)
        if (tiltTo == 0f && abs(headTilt) < 0.0004f && abs(tiltMid) < 0.0004f) { headTilt = 0f; tiltMid = 0f }
        // 😉 gestos a pedido («guíñame», «levanta una ceja»…)
        val kg = 1f - exp(-dt * 14f)
        val winkOn = now < AvatarGesture.winkUntil
        val wsd = AvatarGesture.winkSide
        gWinkL += ((if ((winkOn && wsd <= 0) || proud) 1f else 0f) - gWinkL) * kg   // (😤 orgulloso: los dos ojos cerrados)
        gWinkR += ((if ((winkOn && wsd >= 0) || proud) 1f else 0f) - gWinkR) * kg
        val browOn = now < AvatarGesture.browUntil
        val lb = if (now < listenBrowUntil) 0.45f else 0f   // 👂 (cejas un poquito arriba: «¿ah, sí?»)
        val bL = if (proud) -0.6f else if (!browOn) lb else if (!AvatarGesture.browOne) 1f else if (AvatarGesture.browSide < 0) 1f else -0.6f   // (😤 ceño)
        val bR = if (proud) -0.6f else if (!browOn) lb else if (!AvatarGesture.browOne) 1f else if (AvatarGesture.browSide > 0) 1f else -0.6f
        gBrowL += (bL - gBrowL) * (1f - exp(-dt * 9f)); gBrowR += (bR - gBrowR) * (1f - exp(-dt * 9f))
        val gTarget = if (speaking) 0.55f + mouth * 0.45f else if (listening) 0.35f else 0.18f
        glow += (gTarget - glow) * (1f - exp(-dt * 6f))
    }

    /**
     * 👁️ (922) ¿Te tiene de frente? Con la visión apagada: siempre sí. Con la visión prendida: tu cara está cerca del centro de lo que
     * ve la cámara. Tiene dos medidas (entrar y salir) para que no cambie a cada rato si estás justo en el borde.
     * (Cuando la cámara dejó de verte, MainActivity la deja mirando al frente con 0 y 0 exactos: eso NO es tenerte de frente.)
     */
    private fun facingNow(following: Boolean): Boolean {
        if (runCatching { AvatarEffects.visionSource?.invoke() }.getOrNull() != true) { facingYou = false; return true }
        val y = abs(AvatarLook.followYaw); val p = abs(AvatarLook.followPitch)
        val seen = following && (y != 0f || p != 0f)
        facingYou = seen && y < (if (facingYou) 0.28f else 0.20f) && p < (if (facingYou) 0.38f else 0.30f)
        return facingYou
    }

    /** 🎭 (921) ¿Está haciendo un gesto? (sonrisa, risa, tristeza, guiño, cejas, saludo…): lo hace mirando de frente. */
    private fun gestureNow(now: Long): Boolean =
        (AvatarMood.current != AvatarMood.NEUTRAL && now < AvatarMood.until) ||
            now < AvatarGesture.winkUntil || now < AvatarGesture.browUntil || now < AvatarGesture.waveUntil

    private fun blinkAmount(now: Long): Float {
        if (danceEyes > 0f) return max(danceEyes, blinkAmountNormal(now))   // 😌 ojos cerrados bailando
        return blinkAmountNormal(now)
    }

    private fun blinkAmountNormal(now: Long): Float {
        if (blinkStart < 0) return 0f
        val e = (now - blinkStart).toFloat()
        // (cierra rápido, queda cerrado un instante y abre: así se ve el ojo cerrado de verdad)
        fun one(x: Float) = when { x < 0f -> 0f; x < 60f -> x / 60f; x < 130f -> 1f; x < 220f -> 1f - (x - 130f) / 90f; else -> 0f }
        return if (doubleBlink) max(one(e), one(e - 260f)) else one(e)
    }

    // ------------------------------------------------------------------ dibujo
    private fun accent(a: Int): Int = if (isListeningNow && !isSpeakingNow)
        Color.argb(a, 90, 230, 255) else Color.argb(a, 70, 150, 255)

    /**
     * 🎨 (23-nov-2026) Con un AURA prendida (avatar personalizado recortado, como el aura misma): los puntitos del
     * fondo y las líneas circulares toman el COLOR DE ESA AURA (dorada, azul, roja…). Sin aura: como antes.
     */
    private fun auraTint(): Int? {
        val f = AvatarCustom.face ?: return null
        if (!f.cutout || !AvatarEffects.aura) return null
        return AvatarEffects.rgb(AvatarEffects.auraColor)
    }

    /** 🎨 Color de los puntitos del fondo: con aura, su color; si no, en un anime, el de su cabello (negro → azul);
     *  con una foto real, el color que más destaca de ella; si no hay imagen, el de siempre. */
    private fun dotColor(a: Int): Int {
        val c = auraTint() ?: hairTint() ?: AvatarCustom.face?.dotColor ?: return accent(a)
        return Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
    }

    private fun drawFloaters(c: Canvas, w: Float, h: Float, t: Float, dt: Float) {
        if (!AvatarEffects.bgDots) return   // ✨ (9-dic-2026) apagado en Efectos especiales: sin puntitos
        for (f in floaters) {
            f.y -= f.vy * dt; if (f.y < -0.02f) { f.y = 1.02f; f.x = rnd.nextFloat() }
            val a = (90 + 80 * sin(t * 2f + f.tw)).toInt().coerceIn(20, 200)
            fill.color = dotColor(a)
            c.drawCircle(f.x * w, f.y * h, f.size * resources.displayMetrics.density * 0.8f, fill)
        }
    }

    private fun drawRings(c: Canvas, cx: Float, cy: Float, s: Float, t: Float, dt: Float) {
        if (!AvatarEffects.bgDots) return   // ✨ (9-dic-2026) apagado en Efectos especiales: sin corona
        stroke.strokeWidth = s * 0.0025f
        for (i in 0 until 3) {
            val r = s * (0.50f + i * 0.07f)
            val ringA = (40 + glow * 90).toInt() - i * 8
            // (con aura: la línea circular del color del aura · sin aura: como antes)
            // (sin aura, en un anime: del color de su cabello; cabello negro → azul)
            stroke.color = (auraTint() ?: hairTint())?.let { Color.argb(ringA.coerceIn(0, 255), Color.red(it), Color.green(it), Color.blue(it)) } ?: accent(ringA)
            val start = (t * (8f + i * 5f) * (if (i % 2 == 0) 1 else -1)) % 360f
            tmp.set(cx - r, cy - r, cx + r, cy + r)
            c.drawArc(tmp, start, 250f - i * 40f, false, stroke)
        }
        for (d in ringDots) {
            d.a += d.speed * dt
            val r = s * d.r
            fill.color = dotColor((90 + glow * 140).toInt().coerceAtMost(240))
            c.drawCircle(cx + cos(d.a) * r, cy + sin(d.a) * r * 0.98f, d.size * s * 0.0022f, fill)
        }
    }

    private fun skinShader(cx: Float, cy: Float, s: Float): Shader = RadialGradient(cx - s * 0.03f, cy - s * 0.10f, s * 0.42f,
        intArrayOf(Color.rgb(226, 236, 248), Color.rgb(190, 208, 232), Color.rgb(118, 146, 186), Color.rgb(58, 82, 124)),
        floatArrayOf(0f, 0.45f, 0.82f, 1f), Shader.TileMode.CLAMP)

    // 🦒 (1-ene-2027, entrega 961) (Cumulus) cuánto sigue el cuello a la cabeza en este cuadro: girada, inclinada y cuánto baja (en píxeles)
    private var neckTurn = 0f; private var neckTilt = 0f; private var neckDrop = 0f
    /** Cuánto se corre hacia el lado el cuello a la altura [y] (en la cara: 0,30 bajo la mandíbula = todo … 0,62 en los hombros = nada). */
    private fun neckLean(y: Float): Float {
        val q = ((0.62f - y) / 0.32f).coerceIn(0f, 1f)
        return neckTurn * q * q * (3f - 2f * q) + neckTilt * (0.16f * q * q + max(0f, 0.30f - y))
    }
    /** Y cuánto baja (o sube) ahí, a [x] del centro. */
    private fun neckLift(x: Float, y: Float): Float { val q = ((0.62f - y) / 0.32f).coerceIn(0f, 1f); return (neckDrop + neckTilt * x) * q * q * (3f - 2f * q) }

    private fun drawNeck(c: Canvas, cx0: Float, cy0: Float, s: Float) {
        fun px(x: Float, y: Float) = cx0 + s * x + neckLean(y)
        fun py(x: Float, y: Float) = cy0 + s * y + neckLift(x, y)
        path.reset()
        path.moveTo(px(-0.165f, 0.24f), py(-0.165f, 0.24f))
        path.cubicTo(px(-0.175f, 0.42f), py(-0.175f, 0.42f), px(-0.205f, 0.52f), py(-0.205f, 0.52f), px(-0.40f, 0.64f), py(-0.40f, 0.64f))
        path.lineTo(cx0 - s * 0.48f, cy0 + s * 0.95f)
        path.lineTo(cx0 + s * 0.48f, cy0 + s * 0.95f)
        path.lineTo(px(0.40f, 0.64f), py(0.40f, 0.64f))
        path.cubicTo(px(0.205f, 0.52f), py(0.205f, 0.52f), px(0.175f, 0.42f), py(0.175f, 0.42f), px(0.165f, 0.24f), py(0.165f, 0.24f))
        path.close()
        val cx = cx0 + neckLean(0.42f); val cy = cy0 + neckLift(0f, 0.30f)   // (la luz y la sombra de la mandíbula también lo siguen)
        fill.color = Color.BLACK; fill.shader = LinearGradient(cx - s * 0.24f, 0f, cx + s * 0.24f, 0f,
            intArrayOf(Color.rgb(44, 64, 102), Color.rgb(132, 158, 198), Color.rgb(44, 64, 102)), null, Shader.TileMode.CLAMP)
        c.drawPath(path, fill)
        // sombra bajo la mandíbula
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, cy + s * 0.28f, 0f, cy + s * 0.38f, Color.argb(150, 10, 20, 45), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawPath(path, fill)
        // los hombros se pierden en la oscuridad
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, cy0 + s * 0.55f, 0f, cy0 + s * 0.85f, Color.TRANSPARENT, Color.rgb(3, 6, 16), Shader.TileMode.CLAMP)
        c.drawPath(path, fill); fill.shader = null
        neck.reset(); neck.addPath(path)
    }

    private val muscleX = FloatArray(17); private val muscleY = FloatArray(17)
    /** 🦒 (1-ene-2027, entrega 962) (Cumulus) EL MÚSCULO DEL CUELLO al girar: se marca el del lado CONTRARIO (surco oscuro hacia la garganta, lomo con luz y
     *  una sombra suave por fuera) y se va corriendo hacia adelante mientras gira. De frente no se dibuja nada. */
    private fun drawNeckMuscle(c: Canvas, cx: Float, cy: Float, s: Float) {
        val turn = lookX - danceTurn; val k = ease01(abs(turn) / 0.85f)
        if (!NECK_MUSCLE || k < 0.02f) return
        val sg = if (turn < 0f) 1f else -1f   // (gira hacia la izquierda de la pantalla: se marca el de la derecha)
        // por dónde va: de detrás de la mandíbula al centro de las clavículas (la línea que marcó el señor)
        for (i in 0..16) {
            val t = i / 16f; val u = 1f - t
            muscleX[i] = u * u * (0.150f - 0.032f * k) + 2f * u * t * (0.115f - 0.025f * k) + t * t * 0.012f
            muscleY[i] = u * u * 0.27f + 2f * u * t * 0.43f + t * t * 0.605f
        }
        // una franja suave a lo largo del músculo ([off]: + hacia afuera, − hacia la garganta), más fina en la punta de abajo
        fun band(off: Float, half: Float, r: Int, g: Int, b: Int, a: Float) {
            fill.shader = null; fill.color = Color.argb((255f * a * k / 4f).toInt().coerceIn(0, 255), r, g, b)
            for (l in 0 until 4) {
                val h = half * (1f - l * 0.24f)
                path.reset()
                for (i in 0..33) {
                    val j = if (i <= 16) i else 33 - i; val w = (0.55f + 0.45f * ease01(j / 6f)) * ease01((16.6f - j) / 5f)
                    val x = sg * (muscleX[j] + (off + (if (i <= 16) h else -h)) * w); val y = muscleY[j]
                    val px = cx + x * s + neckLean(y); val py = cy + y * s + neckLift(x, y)
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close(); c.drawPath(path, fill)
            }
        }
        c.save(); c.clipPath(neck); c.clipOutPath(head)
        band(0.040f, 0.016f, 6, 12, 30, 0.30f)        // sombra suave por fuera
        band(0.019f, 0.013f, 150, 180, 218, 0.34f)    // la luz en el lomo
        band(0.000f, 0.010f, 4, 9, 24, 0.80f)         // el surco
        c.restore()
    }

    private fun drawEars(c: Canvas, cx: Float, cy: Float, s: Float) {
        for (side in intArrayOf(-1, 1)) {
            val ex = cx + side * s * 0.265f; val ey = cy - s * 0.01f
            tmp.set(ex - s * 0.04f, ey - s * 0.075f, ex + s * 0.04f, ey + s * 0.075f)
            fill.color = Color.BLACK; fill.shader = RadialGradient(ex, ey, s * 0.07f, Color.rgb(150, 172, 206), Color.rgb(60, 84, 126), Shader.TileMode.CLAMP)
            c.drawOval(tmp, fill); fill.shader = null
            stroke.color = Color.argb(110, 30, 50, 90); stroke.strokeWidth = s * 0.004f
            tmp.inset(s * 0.012f, s * 0.02f); c.drawArc(tmp, if (side < 0) 100f else -80f, 160f, false, stroke)
        }
    }

    /**
     * 🌑 Oscurece un poco la piel (cabeza, cuello y orejas) con una capa azul noche semitransparente, encima de la piel
     *  y DEBAJO de los circuitos, ojos, cejas, nariz y boca: así las letras del chat se leen mejor sobre la cara y los
     *  circuitos siguen igual de luminosos. Se pinta de una sola vez (unidas) para que donde se juntan no quede más oscuro.
     */
    private val skinShadeArea = Path()
    private val earOval = Path()
    private fun shadeSkin(c: Canvas, earCx: Float, earCy: Float, s: Float) {
        skinShadeArea.reset()
        skinShadeArea.op(head, neck, Path.Op.UNION)
        for (side in intArrayOf(-1, 1)) {
            val ex = earCx + side * s * 0.265f; val ey = earCy - s * 0.01f
            earOval.reset(); earOval.addOval(ex - s * 0.04f, ey - s * 0.075f, ex + s * 0.04f, ey + s * 0.075f, Path.Direction.CW)
            if (danceSway) earOval.transform(danceM)   // 💃 (960)
            skinShadeArea.op(earOval, Path.Op.UNION)
        }
        fill.shader = null
        fill.color = Color.argb(SKIN_SHADE_A, 4, 10, 28)   // (antes 90: un 30 % más oscura)
        c.drawPath(skinShadeArea, fill)
    }

    /** Cuánto oscurece la capa de la piel (0..255). Los párpados usan lo mismo para quedar del color de la cara. */
    private val SKIN_SHADE_A = 140

    /**
     * 🎨 Un color de piel con el MISMO oscurecido que shadeSkin le pone a la cara. Los párpados se dibujan ENCIMA de esa
     * capa (con los ojos), así que sin esto salían más claros que la piel (18-nov-2026: se veían de otro color).
     */
    private fun skinShaded(r: Int, g: Int, b: Int): Int {
        val a = SKIN_SHADE_A / 255f
        return Color.rgb((r * (1 - a) + 4 * a).toInt(), (g * (1 - a) + 10 * a).toInt(), (b * (1 - a) + 28 * a).toInt())
    }

    private fun drawHead(c: Canvas, cx: Float, cy: Float, s: Float) {
        head.reset()
        val top = cy - s * 0.43f; val chin = cy + s * 0.34f
        head.moveTo(cx, top)
        // cráneo (más angosto arriba, no de huevo)
        head.cubicTo(cx + s * 0.17f, top, cx + s * 0.265f, cy - s * 0.30f, cx + s * 0.27f, cy - s * 0.10f)
        // pómulo
        head.cubicTo(cx + s * 0.275f, cy - s * 0.02f, cx + s * 0.27f, cy + s * 0.06f, cx + s * 0.255f, cy + s * 0.12f)
        // ángulo de la mandíbula (marcado)
        head.cubicTo(cx + s * 0.245f, cy + s * 0.17f, cx + s * 0.235f, cy + s * 0.205f, cx + s * 0.205f, cy + s * 0.235f)
        // línea de la mandíbula, recta hacia el mentón
        head.lineTo(cx + s * 0.078f, cy + s * 0.358f)
        // mentón cuadrado (la pera, un poco más larga)
        head.cubicTo(cx + s * 0.06f, cy + s * 0.385f, cx - s * 0.06f, cy + s * 0.385f, cx - s * 0.078f, cy + s * 0.358f)
        head.lineTo(cx - s * 0.205f, cy + s * 0.235f)
        head.cubicTo(cx - s * 0.235f, cy + s * 0.205f, cx - s * 0.245f, cy + s * 0.17f, cx - s * 0.255f, cy + s * 0.12f)
        head.cubicTo(cx - s * 0.27f, cy + s * 0.06f, cx - s * 0.275f, cy - s * 0.02f, cx - s * 0.27f, cy - s * 0.10f)
        head.cubicTo(cx - s * 0.265f, cy - s * 0.30f, cx - s * 0.17f, top, cx, top)
        head.close()
        fill.color = Color.BLACK; fill.shader = skinShader(cx, cy, s); c.drawPath(head, fill)
        // volumen: sombras a los costados y bajo los pómulos
        fill.color = Color.BLACK; fill.shader = LinearGradient(cx - s * 0.28f, 0f, cx + s * 0.28f, 0f,
            intArrayOf(Color.argb(120, 20, 36, 70), Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(120, 20, 36, 70)),
            floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(head, fill)
        for (side in intArrayOf(-1, 1)) {
            fill.color = Color.BLACK; fill.shader = RadialGradient(cx + side * s * 0.17f, cy + s * 0.12f, s * 0.09f, Color.argb(70, 30, 50, 95), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawPath(head, fill)
        }
        // 🙂 pómulos: una luz alargada sobre el hueso (inclinada hacia la oreja) y debajo un hundido con sombra
        c.save(); c.clipPath(head)
        for (side in intArrayOf(-1, 1)) {
            // hundido bajo el pómulo
            c.save()
            c.translate(cx + side * s * 0.195f, cy + s * 0.125f); c.rotate(side * -30f); c.scale(1f, 0.5f)
            fill.color = Color.BLACK; fill.shader = RadialGradient(0f, 0f, s * 0.10f, Color.argb(48, 20, 36, 75), Color.argb(0, 20, 36, 75), Shader.TileMode.CLAMP)
            c.drawCircle(0f, 0f, s * 0.10f, fill)
            c.restore()
            // luz sobre el hueso del pómulo
            c.save()
            c.translate(cx + side * s * 0.165f, cy + s * 0.045f); c.rotate(side * -22f); c.scale(1f, 0.40f)
            fill.color = Color.BLACK; fill.shader = RadialGradient(0f, 0f, s * 0.08f, Color.argb(80, 245, 250, 255), Color.argb(0, 245, 250, 255), Shader.TileMode.CLAMP)
            c.drawCircle(0f, 0f, s * 0.08f, fill)
            c.restore()
        }
        fill.shader = null
        c.restore()
        // mandíbula marcada: sombra a lo largo de la línea de la mandíbula y luz en el mentón
        c.save(); c.clipPath(head)
        stroke.color = Color.argb(45, 20, 34, 70); stroke.strokeWidth = s * 0.06f
        path.reset()
        path.moveTo(cx - s * 0.27f, cy + s * 0.10f); path.lineTo(cx - s * 0.215f, cy + s * 0.25f); path.lineTo(cx - s * 0.078f, cy + s * 0.38f)
        path.lineTo(cx + s * 0.078f, cy + s * 0.38f); path.lineTo(cx + s * 0.215f, cy + s * 0.25f); path.lineTo(cx + s * 0.27f, cy + s * 0.10f)
        c.drawPath(path, stroke)
        c.restore()
        // 🧔 silueta de la pera: luz en el centro de la pera y un borde de sombra suave alrededor
        c.save(); c.clipPath(head)
        fill.color = Color.BLACK; fill.shader = RadialGradient(cx, cy + s * 0.325f, s * 0.07f,
            intArrayOf(Color.argb(65, 255, 255, 255), Color.TRANSPARENT, Color.argb(45, 20, 34, 70), Color.TRANSPARENT),
            floatArrayOf(0f, 0.55f, 0.85f, 1f), Shader.TileMode.CLAMP)
        tmp.set(cx - s * 0.08f, cy + s * 0.255f, cx + s * 0.08f, cy + s * 0.40f); c.drawOval(tmp, fill); fill.shader = null
        c.restore()
        // brillo en la frente (más suave: antes 110 y la frente se veía casi blanca al lado del pecho)
        fill.color = Color.BLACK; fill.shader = RadialGradient(cx - s * 0.04f, cy - s * 0.27f, s * 0.14f, Color.argb(40, 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawPath(head, fill); fill.shader = null
        // 🌑 la frente y la parte de arriba de la cabeza un poco más oscuras (se va aclarando hasta los ojos),
        //    así quedan del mismo tono que las mejillas, el cuello y el pecho
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, cy - s * 0.43f, 0f, cy - s * 0.04f,
            Color.argb(85, 20, 36, 70), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawPath(head, fill); fill.shader = null
        // contorno con brillo azul (más fuerte cuando habla)
        stroke.strokeWidth = s * 0.006f; stroke.color = accent((60 + glow * 150).toInt())
        c.drawPath(head, stroke)
    }

    /**
     * 💡 Brillo de los circuitos: SIEMPRE el mismo, en el chat y en voz a voz (como se ven al escucharte).
     *  Antes cada trazo se prendía y apagaba (pulso) y además brillaban más o menos según si hablaba o escuchaba.
     */
    private val CIRCUIT_GLOW = 0.45f
    /** Color de los circuitos: siempre el celeste luminoso de voz a voz (antes cambiaba de azul a celeste según escuchara o no). */
    private fun circuit(a: Int): Int = Color.argb(a.coerceIn(0, 255), 90, 230, 255)

    /** 🔵 (22-dic-2026, entrega 795) CIRCUITS_ON_SKIN: los circuitos del avatar de Cumulus se mueven con la piel (cabeza y
     *  cuello). false: como antes (se corrían 0,6 del giro). */
    private val CIRCUITS_ON_SKIN = true

    /** 🔵 (22-dic-2026, entrega 796) CIRCUITS_FOLLOW_FACE: los circuitos siguen el giro de la cara como pintados en una
     *  cabeza redonda: al centro se mueven igual que la nariz y los ojos, en el borde igual que el contorno; en el cuello
     *  giran un poco bajo el mentón y en los hombros quedan firmes. false: como en la 795. */
    private val CIRCUITS_FOLLOW_FACE = true
    private var circTurnX = 0f; private var circTurnY = 0f   // cuánto está girada la cara en este cuadro

    /** Cuánto se corre el punto (x, y) del circuito (en unidades de la cara) según el giro. neck = cuello y hombros. */
    private fun circShift(x: Float, y: Float, neck: Boolean): Float {
        if (neck) return 0.45f * ((0.75f - y) / 0.40f).coerceIn(0f, 1f)
        val nx = x / 0.27f; val ny = (y + 0.045f) / 0.385f
        val depth = (1f - 0.8f * nx * nx - 0.35f * ny * ny).coerceIn(0f, 1f)
        return 0.25f + 0.9f * depth
    }

    private fun drawCircuits(c: Canvas, cx: Float, cy: Float, s: Float, t: Float, neckX: Float = cx, neckY: Float = cy) {
        c.save(); c.clipPath(head); if (danceSway) c.concat(danceM)   // 💃 (960)
        stroke.strokeWidth = s * 0.0035f
        traces.forEachIndexed { i, p ->
            if (p[1] > 0.4f) return@forEachIndexed   // (los del cuello van fuera de la cabeza)
            val pulse = 1f   // 💡 brillo fijo (antes subía y bajaba)
            stroke.color = circuit((50 + CIRCUIT_GLOW * 120 * pulse).toInt())
            path.reset(); path.moveTo(cx + p[0] * s + circTurnX * circShift(p[0], p[1], false), cy + p[1] * s + circTurnY * circShift(p[0], p[1], false))
            var j = 2; while (j < p.size) { path.lineTo(cx + p[j] * s + circTurnX * circShift(p[j], p[j + 1], false), cy + p[j + 1] * s + circTurnY * circShift(p[j], p[j + 1], false)); j += 2 }
            c.drawPath(path, stroke)
            fill.color = circuit((90 + CIRCUIT_GLOW * 150 * pulse).toInt().coerceAtMost(255))
            c.drawCircle(cx + p[p.size - 2] * s + circTurnX * circShift(p[p.size - 2], p[p.size - 1], false), cy + p[p.size - 1] * s + circTurnY * circShift(p[p.size - 2], p[p.size - 1], false), s * 0.006f, fill)
        }
        c.restore()
        c.save(); c.clipPath(neck)
        traces.forEachIndexed { i, p ->
            if (p[1] <= 0.4f) return@forEachIndexed
            val pulse = 1f   // 💡 brillo fijo (antes subía y bajaba)
            stroke.color = circuit((60 + CIRCUIT_GLOW * 140 * pulse).toInt())
            path.reset(); path.moveTo(neckX + p[0] * s + circTurnX * circShift(p[0], p[1], true) + neckLean(p[1]), neckY + p[1] * s + circTurnY * circShift(p[0], p[1], true) + neckLift(p[0], p[1]))
            var j = 2; while (j < p.size) { path.lineTo(neckX + p[j] * s + circTurnX * circShift(p[j], p[j + 1], true) + neckLean(p[j + 1]), neckY + p[j + 1] * s + circTurnY * circShift(p[j], p[j + 1], true) + neckLift(p[j], p[j + 1])); j += 2 }
            c.drawPath(path, stroke)
            fill.color = circuit((100 + CIRCUIT_GLOW * 150 * pulse).toInt().coerceAtMost(255))
            c.drawCircle(neckX + p[p.size - 2] * s + circTurnX * circShift(p[p.size - 2], p[p.size - 1], true) + neckLean(p[p.size - 1]), neckY + p[p.size - 1] * s + circTurnY * circShift(p[p.size - 2], p[p.size - 1], true) + neckLift(p[p.size - 2], p[p.size - 1]), s * 0.006f, fill)
        }
        c.restore()
        // 🔵 los circuitos marcados: cara (dentro de la cabeza) y cuello/hombros (dentro del cuello)
        c.save(); c.clipPath(head); if (danceSway) c.concat(danceM); drawTraceList(c, cx, cy, s, t, faceTraces, 5); c.restore()
        c.save(); c.clipPath(neck); drawTraceList(c, neckX, neckY, s, t, neckTraces, 11, true); c.restore()
    }

    private fun drawTraceList(c: Canvas, cx: Float, cy: Float, s: Float, t: Float, list: List<FloatArray>, phase: Int, neck: Boolean = false) {
        list.forEachIndexed { i, p ->
            val pulse = 1f   // 💡 brillo fijo (antes subía y bajaba)
            stroke.strokeWidth = s * 0.0035f
            stroke.color = circuit((70 + CIRCUIT_GLOW * 140 * pulse).toInt().coerceAtMost(255))
            path.reset(); path.moveTo(cx + p[0] * s + circTurnX * circShift(p[0], p[1], neck) + (if (neck) neckLean(p[1]) else 0f), cy + p[1] * s + circTurnY * circShift(p[0], p[1], neck) + (if (neck) neckLift(p[0], p[1]) else 0f))
            var j = 2; while (j < p.size) { path.lineTo(cx + p[j] * s + circTurnX * circShift(p[j], p[j + 1], neck) + (if (neck) neckLean(p[j + 1]) else 0f), cy + p[j + 1] * s + circTurnY * circShift(p[j], p[j + 1], neck) + (if (neck) neckLift(p[j], p[j + 1]) else 0f)); j += 2 }
            c.drawPath(path, stroke)
            fill.color = circuit((110 + CIRCUIT_GLOW * 140 * pulse).toInt().coerceAtMost(255))
            c.drawCircle(cx + p[p.size - 2] * s + circTurnX * circShift(p[p.size - 2], p[p.size - 1], neck) + (if (neck) neckLean(p[p.size - 1]) else 0f), cy + p[p.size - 1] * s + circTurnY * circShift(p[p.size - 2], p[p.size - 1], neck) + (if (neck) neckLift(p[p.size - 2], p[p.size - 1]) else 0f), s * 0.006f, fill)
            fill.color = circuit((80 + CIRCUIT_GLOW * 100 * pulse).toInt().coerceAtMost(255))
            c.drawCircle(cx + p[0] * s + circTurnX * circShift(p[0], p[1], neck) + (if (neck) neckLean(p[1]) else 0f), cy + p[1] * s + circTurnY * circShift(p[0], p[1], neck) + (if (neck) neckLift(p[0], p[1]) else 0f), s * 0.0035f, fill)
        }
    }

    private fun drawBrows(c: Canvas, cx: Float, cy: Float, s: Float) {
        val lift = mouth * s * 0.006f
        for (side in intArrayOf(-1, 1)) {
            path.reset()
            val x0 = cx + side * s * 0.045f; val x1 = cx + side * s * 0.19f
            val y = cy - s * 0.10f - lift
            // 🎭 lado de la nariz (eBIn) y lado de afuera (eBOut) se mueven por separado
            val mb = (if (side < 0) gBrowL else gBrowR) * s * 0.032f   // 😉 (ceja levantada a pedido)
            val yi = y + s * 0.006f - eBIn * s * 1.8f - mb * 0.8f; val yo = y + s * 0.012f - eBOut * s * 1.8f - mb
            path.moveTo(x0, yi)
            path.quadTo(cx + side * s * 0.12f, y - s * 0.03f - (eBIn + eBOut) * 0.9f * s - mb, x1, yo)
            stroke.color = Color.rgb(10, 10, 14); stroke.strokeWidth = s * 0.013f   // ⚫ cejas negras (antes azul grisáceo 54, 76, 116)
            c.drawPath(path, stroke)
        }
        // 🎭 arrugas de la frente (sorpresa, miedo, tristeza)
        if (eFore > 0.05f) {
            stroke.strokeWidth = s * 0.004f
            for (k in 0 until 3) {
                stroke.color = Color.argb((eFore * (70 - k * 15)).toInt().coerceIn(0, 255), 40, 60, 100)
                val wy = cy - s * (0.17f + k * 0.035f)
                path.reset(); path.moveTo(cx - s * (0.13f - k * 0.015f), wy + s * 0.008f)
                path.quadTo(cx, wy - s * 0.012f * (if (eBIn > 0.015f) 1.6f else 1f), cx + s * (0.13f - k * 0.015f), wy + s * 0.008f)
                c.drawPath(path, stroke)
            }
        }
        // 🎭 entrecejo fruncido (enojo, asco)
        if (eBIn < -0.006f) {
            stroke.strokeWidth = s * 0.004f; stroke.color = Color.argb((-eBIn * 3500).toInt().coerceIn(0, 110), 40, 60, 100)
            for (side in intArrayOf(-1, 1)) {
                path.reset(); path.moveTo(cx + side * s * 0.012f, cy - s * 0.115f); path.lineTo(cx + side * s * 0.02f, cy - s * 0.075f)
                c.drawPath(path, stroke)
            }
        }
        // 🎭 nariz arrugada (asco)
        if (eNose > 0.05f) {
            stroke.strokeWidth = s * 0.0035f; stroke.color = Color.argb((eNose * 90).toInt().coerceIn(0, 255), 40, 60, 100)
            for (side in intArrayOf(-1, 1)) for (k in 0 until 2) {
                path.reset()
                val yy = cy - s * (0.02f - k * 0.02f)
                path.moveTo(cx + side * s * 0.018f, yy); path.quadTo(cx + side * s * 0.035f, yy - s * 0.008f, cx + side * s * 0.05f, yy + s * 0.004f)
                c.drawPath(path, stroke)
            }
        }
    }

    private fun drawEye(c: Canvas, ex: Float, ey: Float, s: Float, right: Boolean) {
        val ew = s * 0.085f; val eh = s * 0.034f * (1f + (-eLid).coerceAtLeast(0f) * 0.55f)   // 🎭 (ojos más abiertos)
        // cuenca (sombra)
        fill.color = Color.BLACK; fill.shader = RadialGradient(ex, ey - eh * 0.2f, ew * 1.5f, Color.argb(110, 30, 50, 95), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(ex, ey, ew * 1.5f, fill); fill.shader = null
        // forma de almendra
        path.reset()
        val inner = if (right) -1 else 1   // (lagrimal hacia la nariz)
        path.moveTo(ex - ew, ey + inner * 0f)
        path.cubicTo(ex - ew * 0.5f, ey - eh * 1.25f, ex + ew * 0.5f, ey - eh * 1.25f, ex + ew, ey)
        path.cubicTo(ex + ew * 0.5f, ey + eh * 0.95f, ex - ew * 0.5f, ey + eh * 0.95f, ex - ew, ey)
        path.close()
        c.save(); c.clipPath(path)
        fill.color = Color.rgb(236, 242, 250); c.drawRect(ex - ew, ey - eh * 1.3f, ex + ew, ey + eh, fill)
        // iris y pupila (miran hacia gazeX/gazeY)
        // 🔄 (entrega 952: gira lo mismo que los avatares de foto)
        val ir = eh * 1.02f; val turn = (gazeX * 1.6f).coerceIn(-1f, 1f) * ir * EYE_TURN
        val ix = ex + turn; val iy = ey + gazeY * eh * 0.3f + gazeDown * eh * 0.35f   // 👇👁️ (968)
        fill.color = Color.BLACK; fill.shader = RadialGradient(ix, iy, ir, intArrayOf(Color.rgb(170, 220, 255), Color.rgb(60, 140, 230), Color.rgb(16, 52, 112)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(ix, iy, ir, fill); fill.shader = null
        fill.color = Color.rgb(6, 12, 26); c.drawCircle(ix, iy, ir * 0.42f, fill)
        fill.color = Color.argb(230, 255, 255, 255); c.drawCircle(ix - ir * 0.32f - turn * 0.32f, iy - ir * 0.34f, ir * 0.18f, fill)
        fill.color = Color.argb(140, 255, 255, 255); c.drawCircle(ix + ir * 0.28f - turn * 0.32f, iy + ir * 0.25f, ir * 0.08f, fill)
        // sombra del párpado sobre el ojo
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, ey - eh * 1.2f, 0f, ey - eh * 0.2f, Color.argb(120, 20, 35, 70), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawRect(ex - ew, ey - eh * 1.3f, ex + ew, ey, fill); fill.shader = null
        // 👁️ párpado que baja al parpadear
        //    El borde del párpado ES la línea de pestañas (antes era un rectángulo y en el medio del parpadeo
        //    quedaba un pedazo de ojo a la vista). Al parpadear, el de abajo también sube y se juntan: el ojo no se ve.
        val bl = max(blinkAmount(SystemClock.uptimeMillis()), if (right) gWinkR else gWinkL)   // 😉 (+ guiño a pedido)
        val b = max(max(bl, eLid.coerceAtLeast(0f) * 0.75f), gazeDown * 0.5f)   // 🎭 (entrecerrado) 👇👁️ (968)
        val lyU = ey - eh * 1.25f + eh * 1.72f * b          // (curva del párpado de arriba)
        val lyL = ey + eh * 0.95f - eh * 0.48f * bl         // (curva del párpado de abajo)
        if (b > 0.01f) {
            path.reset()
            path.moveTo(ex - ew, ey - eh * 2f); path.lineTo(ex + ew, ey - eh * 2f); path.lineTo(ex + ew, ey)
            path.cubicTo(ex + ew * 0.5f, lyU, ex - ew * 0.5f, lyU, ex - ew, ey); path.close()
            fill.color = Color.BLACK; fill.shader = LinearGradient(0f, ey - eh * 1.3f, 0f, ey + eh * 0.5f, skinShaded(176, 194, 222), skinShaded(132, 154, 192), Shader.TileMode.CLAMP)
            c.drawPath(path, fill); fill.shader = null
        }
        if (bl > 0.01f) {
            path.reset()
            path.moveTo(ex - ew, ey + eh * 2f); path.lineTo(ex + ew, ey + eh * 2f); path.lineTo(ex + ew, ey)
            path.cubicTo(ex + ew * 0.5f, lyL, ex - ew * 0.5f, lyL, ex - ew, ey); path.close()
            fill.color = skinShaded(150, 170, 206); c.drawPath(path, fill)
        }
        // 🎭 párpado de abajo que sube (sonrisa, asco, risa)
        if (eLow > 0.01f) {
            fill.color = Color.BLACK; fill.shader = LinearGradient(0f, ey, 0f, ey + eh, skinShaded(150, 170, 206), skinShaded(176, 194, 222), Shader.TileMode.CLAMP)
            c.drawRect(ex - ew, ey + eh - eh * 1.4f * eLow, ex + ew, ey + eh * 1.2f, fill); fill.shader = null
        }
        c.restore()
        // línea de pestañas (sigue al párpado)
        path.reset()
        val ly = lyU
        path.moveTo(ex - ew, ey)
        path.cubicTo(ex - ew * 0.5f, ly, ex + ew * 0.5f, ly, ex + ew, ey)
        stroke.color = Color.rgb(18, 30, 58); stroke.strokeWidth = s * 0.006f
        c.drawPath(path, stroke)
        // 🪮 (948) sus pelitos, al cerrar
        drawCurveHairs(c, hairSetBlue, right, s * 0.0165f, s * 0.0025f, b, Color.rgb(18, 30, 58), false,
            { q -> val p = 1f - q; ex + ew * (q * q * q - p * p * p + 1.5f * p * q * (q - p)) }, { q -> val p = 1f - q; ey * (p * p * p + q * q * q) + ly * 3f * p * q })
        // pliegue del párpado
        path.reset()
        path.moveTo(ex - ew * 0.85f, ey - eh * 0.9f)
        path.quadTo(ex, ey - eh * 2.0f, ex + ew * 0.85f, ey - eh * 0.9f)
        stroke.color = Color.argb((90f * (1f - IrisCut.CREASE_SOFT * ease01((b - 0.05f) / 0.6f))).toInt(), 40, 60, 100); stroke.strokeWidth = s * 0.004f      // (entrega 954: más tenue al cerrar)
        c.drawPath(path, stroke)
    }

    private fun drawNose(c: Canvas, cx: Float, cy: Float, s: Float) {
        // puente con brillo
        fill.color = Color.BLACK; fill.shader = LinearGradient(cx - s * 0.025f, 0f, cx + s * 0.03f, 0f,
            intArrayOf(Color.TRANSPARENT, Color.argb(60, 255, 255, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        tmp.set(cx - s * 0.025f, cy - s * 0.03f, cx + s * 0.03f, cy + s * 0.11f); c.drawOval(tmp, fill)
        // sombra de la punta y aletas
        fill.color = Color.BLACK; fill.shader = RadialGradient(cx, cy + s * 0.125f, s * 0.06f, Color.argb(110, 25, 42, 80), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy + s * 0.125f, s * 0.06f, fill); fill.shader = null
        stroke.color = Color.argb(140, 40, 60, 100); stroke.strokeWidth = s * 0.005f
        for (side in intArrayOf(-1, 1)) {
            path.reset()
            path.moveTo(cx + side * s * 0.022f, cy + s * 0.07f)
            path.quadTo(cx + side * s * 0.055f, cy + s * 0.11f, cx + side * s * 0.03f, cy + s * 0.135f)
            c.drawPath(path, stroke)
            fill.color = Color.argb(150, 16, 26, 52)
            tmp.set(cx + side * s * 0.024f - s * 0.011f, cy + s * 0.128f, cx + side * s * 0.024f + s * 0.011f, cy + s * 0.14f)
            c.drawOval(tmp, fill)
        }
    }

    private fun drawMouth(c: Canvas, mx: Float, my: Float, s: Float) {
        val mw = s * 0.085f * eMw                                   // 🎭 (más ancha al sonreír, más chica al asombrarse)
        // 🎭 boca: lo que pide el gesto + lo que se abre al hablar
        val opening = (eOpen * 1.15f + mouth * (1f - eOpen * 0.5f)).coerceIn(0f, 1.4f)
        val open = opening * s * (0.045f + eOpen * 0.02f)   // (👄 como al principio; abre harto solo en los gestos fuertes)
        val cd = -eSmile * s * 0.028f                                // comisuras: arriba al sonreír, abajo al estar triste
        val lx = mx - mw; val rx = mx + mw; val ky = my + cd
        // boca abierta (oscura, con dientes y lengua)
        if (open > s * 0.002f) {
            path.reset()
            path.moveTo(mx - mw * 0.92f, ky)
            path.cubicTo(mx - mw * 0.5f, my - open * 0.25f + cd * 0.2f, mx + mw * 0.5f, my - open * 0.25f + cd * 0.2f, mx + mw * 0.92f, ky)
            path.cubicTo(mx + mw * 0.5f, my + open * 1.1f - cd * 0.6f, mx - mw * 0.5f, my + open * 1.1f - cd * 0.6f, mx - mw * 0.92f, ky)
            path.close()
            fill.color = Color.rgb(20, 12, 30); c.drawPath(path, fill)
            // 🦷 Dientes ARRIBA y ABAJO (una fila curva pegada a cada labio) y la LENGUA al medio, con su rayita al centro.
            //    Antes había solo un óvalo gris arriba (y abajo solo en algunos gestos).
            c.save(); c.clipPath(path)
            val tongueY = my + open * 0.45f
            // 👅 lengua (va primero: los dientes de abajo le tapan la parte de abajo)
            fill.color = Color.BLACK
            fill.shader = RadialGradient(mx, tongueY - open * 0.08f, mw * 0.6f, Color.rgb(176, 92, 122), Color.rgb(118, 52, 82), Shader.TileMode.CLAMP)
            tmp.set(mx - mw * 0.55f, tongueY - open * 0.26f, mx + mw * 0.55f, tongueY + open * 0.42f); c.drawOval(tmp, fill)
            fill.shader = null
            stroke.color = Color.argb(150, 70, 26, 48); stroke.strokeWidth = s * 0.003f
            c.drawLine(mx, tongueY - open * 0.16f, mx, tongueY + open * 0.14f, stroke)
            // 🦷 dientes de arriba: desde el labio de arriba hasta una curva un poco más abajo
            val far = s * 0.2f
            path.reset()
            path.moveTo(mx - mw - far, my - far); path.lineTo(mx + mw + far, my - far)
            path.lineTo(mx + mw * 0.92f, ky + open * 0.06f)
            path.cubicTo(mx + mw * 0.45f, my + open * 0.17f + cd * 0.2f, mx - mw * 0.45f, my + open * 0.17f + cd * 0.2f, mx - mw * 0.92f, ky + open * 0.06f)
            path.close()
            fill.color = Color.BLACK
            fill.shader = LinearGradient(0f, my - open * 0.3f, 0f, my + open * 0.15f, Color.rgb(242, 245, 251), Color.rgb(204, 211, 228), Shader.TileMode.CLAMP)
            c.drawPath(path, fill)
            // 🦷 dientes de abajo: desde el labio de abajo hasta una curva un poco más arriba
            path.reset()
            path.moveTo(mx - mw - far, my + open * 2f + far); path.lineTo(mx + mw + far, my + open * 2f + far)
            path.lineTo(mx + mw * 0.92f, ky + open * 0.12f)
            path.cubicTo(mx + mw * 0.45f, my + open * 0.7f - cd * 0.6f, mx - mw * 0.45f, my + open * 0.7f - cd * 0.6f, mx - mw * 0.92f, ky + open * 0.12f)
            path.close()
            fill.shader = LinearGradient(0f, my + open * 0.5f, 0f, my + open * 0.95f, Color.rgb(222, 227, 240), Color.rgb(188, 196, 216), Shader.TileMode.CLAMP)
            c.drawPath(path, fill)
            fill.shader = null
            c.restore()
        }
        // labio de arriba (con el arco de cupido)
        path.reset()
        path.moveTo(lx, ky)
        path.cubicTo(mx - mw * 0.6f, my - s * 0.016f + cd * 0.5f, mx - mw * 0.25f, my - s * 0.026f, mx, my - s * 0.016f)
        path.cubicTo(mx + mw * 0.25f, my - s * 0.026f, mx + mw * 0.6f, my - s * 0.016f + cd * 0.5f, rx, ky)
        path.cubicTo(mx + mw * 0.5f, my - open * 0.25f + s * 0.002f + cd * 0.2f, mx - mw * 0.5f, my - open * 0.25f + s * 0.002f + cd * 0.2f, lx, ky)
        path.close()
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, my - s * 0.026f, 0f, my, Color.rgb(120, 130, 172), Color.rgb(78, 86, 128), Shader.TileMode.CLAMP)
        c.drawPath(path, fill)
        // labio de abajo (más lleno, baja con la mandíbula)
        val ly = my + open - cd * 0.5f
        path.reset()
        path.moveTo(mx - mw * 0.95f, ky + open * 0.05f)
        path.cubicTo(mx - mw * 0.5f, ly + open * 0.1f, mx + mw * 0.5f, ly + open * 0.1f, mx + mw * 0.95f, ky + open * 0.05f)
        path.cubicTo(mx + mw * 0.55f, ly + s * 0.03f, mx - mw * 0.55f, ly + s * 0.03f, mx - mw * 0.95f, ky + open * 0.05f)
        path.close()
        fill.color = Color.BLACK; fill.shader = LinearGradient(0f, ly, 0f, ly + s * 0.03f, Color.rgb(132, 140, 186), Color.rgb(84, 92, 136), Shader.TileMode.CLAMP)
        c.drawPath(path, fill); fill.shader = null
        // brillo (rayita gris clara): antes iba pegado bajo el labio de abajo; ahora está en el MENTÓN, un poco curvo
        //    (18-nov-2026). Si la boca se abre mucho, baja con el labio para no quedar encima.
        val lipBot = 0.25f * (ky + open * 0.05f) + 0.75f * (ly + s * 0.03f)   // (parte de abajo del labio, al centro)
        val chinY = max(my + s * 0.075f, lipBot + s * 0.02f)
        val oldCap = stroke.strokeCap
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.color = Color.argb(70, 255, 255, 255); stroke.strokeWidth = s * 0.007f
        path.reset()
        path.moveTo(mx - s * 0.03f, chinY + s * 0.005f)
        path.quadTo(mx, chinY - s * 0.006f, mx + s * 0.03f, chinY + s * 0.005f)
        c.drawPath(path, stroke)
        stroke.strokeCap = oldCap
        // comisuras
        stroke.color = Color.argb(120, 30, 40, 70); stroke.strokeWidth = s * 0.004f
        c.drawPoint(lx, ky, stroke); c.drawPoint(rx, ky, stroke)
        // 🎭 pliegues de la sonrisa (mejillas) o de la tristeza (comisuras hacia abajo)
        if (abs(eSmile) > 0.15f) {
            stroke.strokeWidth = s * 0.004f
            stroke.color = Color.argb(((abs(eSmile) - 0.15f) * 140).toInt().coerceIn(0, 110), 40, 60, 100)
            for (side in intArrayOf(-1, 1)) {
                path.reset()
                val px = mx + side * mw
                if (eSmile > 0) { path.moveTo(px + side * s * 0.01f, ky - s * 0.07f); path.quadTo(px + side * s * 0.035f, ky - s * 0.02f, px + side * s * 0.012f, ky + s * 0.015f) }
                else { path.moveTo(px, ky + s * 0.004f); path.quadTo(px + side * s * 0.01f, ky + s * 0.02f, px + side * s * 0.004f, ky + s * 0.04f) }
                c.drawPath(path, stroke)
            }
        }
        // sombra bajo el labio (el mentón)
        tmp.set(mx - s * 0.045f, ly + s * 0.022f, mx + s * 0.045f, ly + s * 0.045f)
        fill.color = Color.BLACK; fill.shader = RadialGradient(mx, ly + s * 0.033f, s * 0.04f, Color.argb(40, 25, 40, 80), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawOval(tmp, fill); fill.shader = null
    }

    // ======================================================================
    // 🤓 (27-nov-2026) AVATAR 2 · INTELECTUAL: cabeza amarilla redonda, lentes cuadrados unidos por un puente en arco,
    //    hombros y bracitos gorditos, con volumen (3D). Hace los mismos gestos que el avatar 1: parpadea, mira a los
    //    lados, mueve la boca con la voz, pone los 24 gestos, guiña, levanta las cejas y gira la cara. Además tiene 3 poses:
    //      • Normal: los brazos cruzados.
    //      • Pensando 🤔 (mientras piensa lo que le pediste): el dedo en el mentón.
    //      • Saludando 👋 (cuando lo saludas o te despides): levanta el brazo y mueve la mano.
    //    Lo que no se mueve (cuerpo, brazos, cabeza y lentes) se dibuja UNA vez en imágenes y después solo se pegan en
    //    cada cuadro: así gasta casi lo mismo que el avatar 1. Las medidas son las de la muestra aprobada (0 a 500).
    // ======================================================================
    private fun a2c(v: Long): Int = v.toInt()
    private val a2Paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val a2F = Paint(Paint.ANTI_ALIAS_FLAG)
    private val a2S = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val a2Dst = RectF()
    private val a2R = RectF()
    private val a2Eye = Path()
    private val a2Clip = Path()
    private var a2K = 0f
    private val a2Back = arrayOfNulls<android.graphics.Bitmap>(3)
    private val a2Front = arrayOfNulls<android.graphics.Bitmap>(3)
    private var a2HeadBmp: android.graphics.Bitmap? = null
    private var a2GlassBmp: android.graphics.Bitmap? = null
    private var a2ShadowBmp: android.graphics.Bitmap? = null
    private var a2Pose = 0; private var a2PrevPose = 0; private var a2PoseAt = 0L
    private var a2Think = 0f; private var a2Wave = 0f; private var a2WaveStart = 0L

    // 🎨 colores con volumen (los mismos de la muestra)
    // 🎨 (27-nov-2026) cuerpo, brazos y manos con los MISMOS colores de la cabeza (antes: FFE760 · FFCC2E · E8930A)
    private val A2_BODY_COLS = intArrayOf(a2c(0xFFFFF27A), a2c(0xFFFFD43B), a2c(0xFFF5A80F), a2c(0xFFD98A00))
    private val A2_BODY_POS = floatArrayOf(0f, 0.45f, 0.85f, 1f)
    private fun a2SkinUNew(): Shader = RadialGradient(150f, 360f, 235f, A2_BODY_COLS, A2_BODY_POS, Shader.TileMode.CLAMP)
    private fun a2TorsoShadeNew(): Shader = RadialGradient(175f, 360f, 210f, intArrayOf(a2c(0x00A85E00), a2c(0x00A85E00), a2c(0x80A05400)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    private val a2SkinU: Shader by lazy { a2SkinUNew() }
    /** 🎨 (27-nov-2026) Franja del pecho y los hombros (debajo de la cabeza) con el mismo amarillo oscuro que tiene la
     *  cabeza abajo (#E39A0E); se aclara de a poco hacia los brazos. */
    private fun a2ChestBandNew(): Shader = RadialGradient(0f, 0f, 1f, intArrayOf(a2c(0xE6E39A0E), a2c(0xB3E8A010), a2c(0x00E8A010)),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP).apply {
        // (óvalo ancho debajo de la cabeza: cubre el pecho y los hombros, no el brazo levantado)
        setLocalMatrix(android.graphics.Matrix().apply { setScale(190f, 80f); postTranslate(200f, 348f) })
    }
    private val a2ChestBand: Shader by lazy { a2ChestBandNew() }
    private val a2TorsoShade: Shader by lazy { RadialGradient(175f, 360f, 210f, intArrayOf(a2c(0x00A85E00), a2c(0x00A85E00), a2c(0x80A05400)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP) }
    private val a2HeadSkin: Shader by lazy { RadialGradient(164f, 150f, 225f, intArrayOf(a2c(0xFFFFF27A), a2c(0xFFFFD43B), a2c(0xFFF5A80F), a2c(0xFFD98A00)), floatArrayOf(0f, 0.45f, 0.85f, 1f), Shader.TileMode.CLAMP) }
    private val a2HeadShade: Shader by lazy { RadialGradient(158f, 144f, 234f, intArrayOf(a2c(0x00C06A00), a2c(0x00C06A00), a2c(0x52B86400), a2c(0x998A4600)), floatArrayOf(0f, 0.55f, 0.85f, 1f), Shader.TileMode.CLAMP) }
    private val a2Cheek: Shader by lazy {
        // 😊 (entrega 781) EMO_STYLE_3D: rubor un poco más visible y rosado-anaranjado, como en la imagen 3D
        if (EMO_STYLE_3D) RadialGradient(0f, 0f, 30f, a2c(0x99FF7A58), a2c(0x00FF7A58), Shader.TileMode.CLAMP)
        else RadialGradient(0f, 0f, 30f, a2c(0x73FF8A5B), a2c(0x00FF8A5B), Shader.TileMode.CLAMP)
    }
    private val a2Lens: Shader by lazy { LinearGradient(0f, 148f, 0f, 256f, a2c(0x47FFFFFF), a2c(0x1A9FD8FF), Shader.TileMode.CLAMP) }
    private val a2EyeWhite: Shader by lazy { RadialGradient(-1.6f, -6.4f, 42f, intArrayOf(a2c(0xFFFFFFFF), a2c(0xFFF7F9FC), a2c(0xFFCBD3DE)), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP) }
    private val a2Iris: Shader by lazy { RadialGradient(0f, -1.9f, 20.9f, intArrayOf(a2c(0xFF7A4A1A), a2c(0xFF4A2A0C), a2c(0xFF2A1606)), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP) }

    /** Una parte de la mano (palma, dedo, pulgar…) con su propio brillo, como en la muestra. */
    private class A2Part(val path: Path, val shader: Shader)
    private fun a2PartOf(p: Path, box: RectF, rot: Float, px: Float, py: Float): A2Part {
        val g = RadialGradient(0.35f, 0.30f, 0.80f, a2c(0xFFFFE45C), a2c(0xFFE89A06), Shader.TileMode.CLAMP)
        val m = android.graphics.Matrix(); m.setScale(box.width(), box.height()); m.postTranslate(box.left, box.top)
        if (rot != 0f) { val r = android.graphics.Matrix(); r.setRotate(rot, px, py); p.transform(r); m.postConcat(r) }
        g.setLocalMatrix(m)
        return A2Part(p, g)
    }
    private fun a2Rect(x: Float, y: Float, w: Float, h: Float, r: Float, rot: Float = 0f, px: Float = 0f, py: Float = 0f): A2Part {
        val box = RectF(x, y, x + w, y + h)
        val p = Path(); p.addRoundRect(box, r, r, Path.Direction.CW)
        return a2PartOf(p, box, rot, px, py)
    }
    private fun a2Shape(d: String): A2Part { val p = A2Svg.path(d); val b = RectF(); p.computeBounds(b, true); return a2PartOf(p, b, 0f, 0f, 0f) }
    private class A2Hand(val parts: List<A2Part>, val lines: List<Triple<Path, Float, Int>>)
    // ✋ mano abierta (saluda) · ✊ puño · ☝️ puño con el índice arriba (pensando). Origen = la muñeca.
    private val a2HandOpen: A2Hand by lazy { A2Hand(listOf(
        a2Shape("M-22 -6 C -26 -26, -24 -44, -14 -50 L 16 -50 C 26 -44, 26 -24, 22 -6 C 18 6, -18 6, -22 -6 Z"),
        a2Rect(-21f, -86f, 11f, 40f, 5.5f, -10f, -15f, -50f),
        a2Rect(-9f, -96f, 11.5f, 48f, 5.75f, -3f, -3f, -50f),
        a2Rect(3.5f, -93f, 11.5f, 45f, 5.75f, 4f, 9f, -50f),
        a2Rect(15f, -80f, 10f, 34f, 5f, 12f, 20f, -48f),
        a2Rect(-40f, -40f, 12f, 34f, 6f, -48f, -28f, -14f)),
        listOf(Triple(A2Svg.path("M-12 -30 Q 0 -22 12 -30"), 2f, a2c(0x8CC98200)),
               Triple(A2Svg.path("M-14 -16 Q -2 -10 10 -18"), 2f, a2c(0x66C98200)))) }
    private val a2Fist: A2Hand by lazy { A2Hand(listOf(
        a2Rect(-24f, -26f, 48f, 42f, 18f)),
        listOf(Triple(A2Svg.path("M-14 -26 L -14 -14 M -2 -27 L -2 -14 M 10 -26 L 10 -14"), 2f, a2c(0x99C98200)))) }
    private val a2FistThumb: A2Part by lazy { a2Rect(-26f, -8f, 34f, 12f, 6f) }
    private val a2Point: A2Hand by lazy { A2Hand(listOf(
        a2Rect(-22f, -24f, 44f, 40f, 17f)),
        listOf(Triple(A2Svg.path("M-4 -24 L -4 -12 M 8 -23 L 8 -12"), 2f, a2c(0x99C98200)))) }
    private val a2PointFinger: A2Part by lazy { a2Rect(-21f, -68f, 12.5f, 50f, 6.25f) }
    private val a2PointThumb: A2Part by lazy { a2Rect(-24f, -6f, 30f, 12f, 6f) }

    private fun a2Blur(sigma: Float) = android.graphics.BlurMaskFilter((sigma * 1.73f).coerceAtLeast(0.5f), android.graphics.BlurMaskFilter.Blur.NORMAL)
    private fun a2Stroke(c: Canvas, p: Path, w: Float, color: Int, shader: Shader? = null, blur: Float = 0f) {
        a2S.strokeWidth = w; a2S.color = color; a2S.shader = shader; a2S.maskFilter = if (blur > 0f) a2Blur(blur) else null
        c.drawPath(p, a2S); a2S.shader = null; a2S.maskFilter = null
    }
    private fun a2Fill(c: Canvas, p: Path, color: Int, shader: Shader? = null) {
        a2F.color = color; a2F.shader = shader; c.drawPath(p, a2F); a2F.shader = null
    }
    private fun a2DrawPart(c: Canvas, part: A2Part) {
        a2F.color = Color.BLACK; a2F.shader = part.shader; c.drawPath(part.path, a2F); a2F.shader = null
        a2Stroke(c, part.path, 2f, a2c(0xFFC98200))
    }
    private fun a2DrawHand(c: Canvas, kind: Int, tx: Float, ty: Float, rot: Float, mirror: Boolean) {
        c.save(); c.translate(tx, ty); c.rotate(rot); c.scale(1.25f, 1.25f); if (mirror) c.scale(-1f, 1f)
        when (kind) {
            0 -> { a2HandOpen.parts.forEach { a2DrawPart(c, it) }; a2HandOpen.lines.forEach { a2Stroke(c, it.first, it.second, it.third) } }
            1 -> { a2Fist.parts.forEach { a2DrawPart(c, it) }; a2Fist.lines.forEach { a2Stroke(c, it.first, it.second, it.third) }; a2DrawPart(c, a2FistThumb) }
            else -> {
                a2Point.parts.forEach { a2DrawPart(c, it) }; a2Point.lines.forEach { a2Stroke(c, it.first, it.second, it.third) }
                a2DrawPart(c, a2PointFinger)
                a2Stroke(c, A2Svg.path("M-20 -48 Q -14.75 -45 -9.5 -48"), 1.6f, a2c(0x99C98200))
                a2DrawPart(c, a2PointThumb)
            }
        }
        c.restore()
    }

    /** Un brazo gordito: contorno (sin el pedazo del hombro), del mismo color que el cuerpo, y con volumen de tubo
     *  (luz arriba a la izquierda, sombra abajo) que se pierde suave al llegar al hombro. */
    // ======================================================================
    // 🧥 (16-dic-2026) EMO_JACKET_CLOSEUP: Emo de cerca (conversando) usa la MISMA chaqueta azul marino abierta que en
    //    el escenario: cuerpo y mangas azul marino, la guata amarilla al medio con sus solapas, y las manos amarillas.
    //    Así no cambia de ropa al ir a bailar. false: Emo de cerca todo amarillo, como antes.
    // ======================================================================
    private val EMO_JACKET_CLOSEUP = true
    // ======================================================================
    // 🍑 (16-dic-2026) EMO_BACK_PLAIN: de espaldas (y mientras se da vuelta) la nuca queda TODA AMARILLA, del mismo
    //    color de la cabeza: sin las dos mejillas rosadas (parecían dos ojos) ni la sombrita naranja del cuello (parecía
    //    una boca). Al girar, las mejillas se van con la cara hacia el borde y se desvanecen con ella.
    //    false: como en la 707 (la nuca con mejillas y sombrita).
    // ======================================================================
    private val EMO_BACK_PLAIN = true
    private var a2NapeBmp: android.graphics.Bitmap? = null
    /** Las dos mejillas rosadas (las mismas de la cabeza), para dibujarlas aparte, junto con la cara. */
    private fun a2DrawCheeks(c: Canvas) {
        for (x in floatArrayOf(128f, 272f)) {
            c.save(); c.translate(x, 258f); c.scale(1f, 0.6f)
            a2F.color = Color.BLACK; a2F.shader = a2Cheek; c.drawCircle(0f, 0f, 30f, a2F); a2F.shader = null
            c.restore()
        }
    }
    private val a2JacketCU: Shader by lazy {
        // 👕 (21-dic-2026, entrega 782) EMO_SAME_CLOTHES: de frente conversando, el MISMO azul claro de cuando baila
        if (EMO_SAME_CLOTHES && EMO_STYLE_3D) RadialGradient(150f, 380f, 260f, intArrayOf(a2c(0xFF6A9BE6), a2c(0xFF3A6CC4), a2c(0xFF1E3F86)), floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP)
        else RadialGradient(150f, 380f, 260f, intArrayOf(a2c(0xFF3A4F94), a2c(0xFF1E2F6E), a2c(0xFF111C47)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
    }
    private val a2JkOpenCU: Path by lazy { A2Svg.path("M175 326 Q 165 410 160 480 L 240 480 Q 235 410 225 326 Z") }
    private val a2JkEdgeL: Path by lazy { A2Svg.path("M175 326 Q 165 410 160 480") }
    private val a2JkEdgeR: Path by lazy { A2Svg.path("M225 326 Q 235 410 240 480") }
    private val a2JkLapL: Path by lazy { A2Svg.path("M172 334 L150 392 L166 398") }
    private val a2JkLapR: Path by lazy { A2Svg.path("M228 334 L250 392 L234 398") }
    /** Color de las rayitas de los brazos (café sin chaqueta · azul muy oscuro con chaqueta). */
    private fun a2LineC(): Int = if (EMO_JACKET_CLOSEUP) a2c(0xFF0A1235) else a2c(0xFFD18A00)

    private fun a2DrawArm(c: Canvas, d: String, cutHard: (Canvas, Paint) -> Unit, cutSoft: (Canvas, Paint) -> Unit, extra: ((Canvas) -> Unit)? = null) {
        val p = A2Svg.path(d)
        val erase = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_OUT); color = Color.BLACK
        }
        if (EMO_JACKET_CLOSEUP) {   // 🧥 manga azul marino (mismo corte y volumen que el brazo amarillo)
            c.saveLayer(null, null)
            c.save(); c.translate(0f, 4f); a2Stroke(c, p, 52f, a2c(0x59000000)); c.restore()
            a2Stroke(c, p, 50f, a2c(0xFF0A1235))
            cutHard(c, erase)
            c.restore()
            a2Stroke(c, p, 46f, Color.BLACK, a2JacketCU)
            extra?.invoke(c)
            val clipJ = Path(); a2S.strokeWidth = 46f; a2S.maskFilter = null
            @Suppress("DEPRECATION") a2S.getFillPath(p, clipJ)
            c.saveLayer(null, null)
            c.clipPath(clipJ)
            a2Stroke(c, p, 46f, a2c(0x50000820))
            c.save(); c.translate(-5f, -7f); a2Stroke(c, p, 38f, Color.BLACK, a2JacketCU, 3.5f); c.restore()
            c.save(); c.translate(-11f, -14f); a2Stroke(c, p, 9f, a2c(0x40B0C4FF), null, 3.5f); c.restore()
            erase.maskFilter = a2Blur(6f); cutSoft(c, erase)
            c.restore()
            return
        }
        c.saveLayer(null, null)
        c.save(); c.translate(0f, 4f); a2Stroke(c, p, 52f, a2c(0x59B87300)); c.restore()
        a2Stroke(c, p, 50f, a2c(0xFFD18A00))
        cutHard(c, erase)
        c.restore()
        a2Stroke(c, p, 46f, Color.BLACK, a2SkinU)
        a2Stroke(c, p, 46f, Color.BLACK, a2TorsoShade)
        a2Stroke(c, p, 46f, Color.BLACK, a2ChestBand)   // 🎨 (27-nov-2026) hombros: mismo amarillo oscuro del pecho
        extra?.invoke(c)
        val clip = Path(); a2S.strokeWidth = 46f; a2S.maskFilter = null
        @Suppress("DEPRECATION") a2S.getFillPath(p, clip)
        c.saveLayer(null, null)
        c.clipPath(clip)
        a2Stroke(c, p, 46f, a2c(0x80A85E00))
        c.save(); c.translate(-5f, -7f); a2Stroke(c, p, 38f, Color.BLACK, a2SkinU, 3.5f); c.restore()
        a2Stroke(c, p, 46f, Color.BLACK, a2ChestBand)
        c.save(); c.translate(-11f, -14f); a2Stroke(c, p, 9f, a2c(0x99FFF6B0), null, 3.5f); c.restore()
        erase.maskFilter = a2Blur(6f); cutSoft(c, erase)
        c.restore()
    }

    // ======================================================================
    // ✋ (27-nov-2026) MANOS DE EMO dibujadas por ti: mano abierta (saluda), puño (brazos cruzados, con las rayitas de
    //    los nudillos y el pulgar doblado) y puño con el índice arriba (pensando). Las líneas café siguen del brazo a
    //    la mano sin cortarse, la muñeca pasa de a poco al color del brazo, y tienen el mismo 3D de los brazos
    //    (brillo del lado de la luz, arriba a la izquierda, y sombra del otro lado).
    //    (Las manos anteriores quedan en el código sin usarse.)
    // ======================================================================
    private class A2HandStyle(val fill: Path, val line: Path, val extras: List<Path>, val skin: Shader, val tube: Shader)
    private fun a2HandStyle(fillD: String, lineD: String, extras: List<String>, skinCols: IntArray, skinPos: FloatArray,
                            tubeHalf: Float, tubeCols: IntArray, tubePos: FloatArray, lowH: Float, yScale: Float = 1f): A2HandStyle {
        val fill = A2Svg.path(fillD); val line = A2Svg.path(lineD)
        // (yScale < 1 = la mano más corta desde la muñeca, sin cambiar su ancho)
        val sq = android.graphics.Matrix().apply { setScale(1f, yScale) }
        if (yScale != 1f) { fill.transform(sq); line.transform(sq) }
        val b = RectF(); fill.computeBounds(b, true)
        val rg = RadialGradient(0.35f, 0.30f, 0.85f, skinCols, skinPos, Shader.TileMode.CLAMP)
        val m = android.graphics.Matrix(); m.setScale(b.width(), b.height()); m.postTranslate(b.left, b.top); rg.setLocalMatrix(m)
        // (abajo, en la muñeca, la mano se desvanece para que se vea el brazo de debajo)
        fun bot() = LinearGradient(0f, -1f, 0f, 9f, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        val skin = android.graphics.ComposeShader(rg, bot(), android.graphics.PorterDuff.Mode.DST_IN)
        val across = LinearGradient(-tubeHalf, 0f, tubeHalf, 0f, tubeCols, tubePos, Shader.TileMode.CLAMP)
        val low = LinearGradient(0f, 0f, 0f, -lowH, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        val tube = android.graphics.ComposeShader(android.graphics.ComposeShader(across, low, android.graphics.PorterDuff.Mode.DST_IN),
            bot(), android.graphics.PorterDuff.Mode.DST_IN)
        return A2HandStyle(fill, line, extras.map { A2Svg.path(it).also { p -> if (yScale != 1f) p.transform(sq) } }, skin, tube)
    }
    private val a2TubeCols = intArrayOf(a2c(0x80FFF27A), a2c(0x4DFFE45A), a2c(0x00FFD43B), a2c(0x40C77800), a2c(0x73A85E00))
    private val a2TubePos = floatArrayOf(0f, 0.35f, 0.65f, 0.85f, 1f)
    private val a2FistStyle: A2HandStyle by lazy { a2HandStyle(A2Svg.HAND_FIST_FILL, A2Svg.HAND_FIST_LINE, listOf(A2Svg.HAND_FIST_DASH, A2Svg.HAND_FIST_THUMB),
        intArrayOf(a2c(0xFFFFE760), a2c(0xFFFFCC2E), a2c(0xFFE8930A)), floatArrayOf(0f, 0.55f, 1f), 17.5f, a2TubeCols, a2TubePos, 12f,
        yScale = 0.8f) }   // ✊ (27-nov-2026) puño 20 % más corto (no se ve tan larga la mano empuñada)
    private val a2PointStyle: A2HandStyle by lazy { a2HandStyle(A2Svg.HAND_POINT_FILL, A2Svg.HAND_POINT_LINE, emptyList(),
        intArrayOf(a2c(0xFFFFEC70), a2c(0xFFFFD640)), floatArrayOf(0f, 1f), 17.5f, a2TubeCols, a2TubePos, 24f) }
    private val a2OpenStyle: A2HandStyle by lazy { a2HandStyle(A2Svg.HAND_OPEN_FILL, A2Svg.HAND_OPEN_LINE, emptyList(),
        intArrayOf(a2c(0xFFFFE15A), a2c(0xFFFAD050), a2c(0xFFF0A818)), floatArrayOf(0f, 0.6f, 1f), 20f,
        a2TubeCols, a2TubePos, 24f) }
    /** Lo que ocupa la mano abierta (para su imagen). */
    private val a2WaveBox: RectF by lazy { val b = RectF(); a2OpenStyle.fill.computeBounds(b, true); b.inset(-8f, -8f); b }
    private var a2WaveHandBmp: android.graphics.Bitmap? = null

    /** Una mano en su lugar: (tx, ty) = la muñeca, rot = giro, sc = tamaño, mirror = la otra mano. */
    private fun a2DrawHand2(c: Canvas, st: A2HandStyle, tx: Float, ty: Float, rot: Float, sc: Float, mirror: Boolean) {
        c.save(); c.translate(tx, ty); c.rotate(rot); c.scale(sc, sc); if (mirror) c.scale(-1f, 1f)
        val toWorld = android.graphics.Matrix().apply { setTranslate(tx, ty); preRotate(rot); preScale(sc, sc); if (mirror) preScale(-1f, 1f) }
        a2HandBody(c, st, rot, mirror, toWorld)
        c.restore()
    }
    private fun a2HandBody(c: Canvas, st: A2HandStyle, rot: Float, mirror: Boolean, toWorld: android.graphics.Matrix) {
        // 🎨 (27-nov-2026) la mano toma el color EXACTO del cuerpo y del brazo en ese mismo lugar (el mismo degradado)
        val inv = android.graphics.Matrix(); toWorld.invert(inv)
        fun bot() = LinearGradient(0f, -1f, 0f, 9f, Color.WHITE, Color.TRANSPARENT, Shader.TileMode.CLAMP)
        // 🫱 (14-dic-2026) con el cuerpo fusionado del escenario, el degradado viene estirado (a2HandShaderM)
        val hm = a2HandShaderM
        fun toHand(base: android.graphics.Matrix?): android.graphics.Matrix = android.graphics.Matrix().apply {
            if (base != null) set(base); if (hm != null) postConcat(hm); postConcat(inv)
        }
        val skin = a2SkinUNew().apply { setLocalMatrix(toHand(null)) }
        val shade = a2TorsoShadeNew().apply { setLocalMatrix(toHand(null)) }
        a2F.color = Color.BLACK
        a2F.shader = android.graphics.ComposeShader(skin, bot(), android.graphics.PorterDuff.Mode.DST_IN); c.drawPath(st.fill, a2F)
        a2F.shader = android.graphics.ComposeShader(shade, bot(), android.graphics.PorterDuff.Mode.DST_IN); c.drawPath(st.fill, a2F)
        val chest = a2ChestBandNew(); val cm = android.graphics.Matrix(); chest.getLocalMatrix(cm); chest.setLocalMatrix(toHand(cm))
        a2F.shader = android.graphics.ComposeShader(chest, bot(), android.graphics.PorterDuff.Mode.DST_IN); c.drawPath(st.fill, a2F)
        a2F.shader = st.tube; c.drawPath(st.fill, a2F); a2F.shader = null
        // 3D: la luz viene de arriba a la izquierda; se pasa a las medidas de esta mano (girada y/o al espejo)
        val r = Math.toRadians(-rot.toDouble()); val gx = 1.0 / 1.562; val gy = 1.2 / 1.562
        var vx = (gx * kotlin.math.cos(r) - gy * kotlin.math.sin(r)).toFloat()
        val vy = (gx * kotlin.math.sin(r) + gy * kotlin.math.cos(r)).toFloat()
        if (mirror) vx = -vx
        c.save(); c.clipPath(st.fill); c.clipRect(-200f, -200f, 200f, -1f)
        c.save(); c.translate(-3.2f * vx, -3.2f * vy); a2Stroke(c, st.line, 7f, a2c(0x80A85E00), null, 1.4f); c.restore()
        c.save(); c.translate(3.2f * vx, 3.2f * vy); a2Stroke(c, st.line, 3.2f, a2c(0xBFFFF6B0), null, 1.4f); c.restore()
        c.restore()
        a2Stroke(c, st.line, 2.4f, a2c(0xFFD18A00))
        for (e in st.extras) a2Stroke(c, e, 2.2f, a2c(0xCCD18A00))
    }

    // 🩹 (27-nov-2026) la línea del hombro y su relleno, recalculados para la curva nueva del brazo que saluda
    //    (terminan justo en el borde de arriba del brazo: sin escalón ni pedacito de fondo)
    /** ⌚ (27-nov-2026) Reloj negro (correa alrededor del brazo y esfera redonda), en medidas de la mano: y = 0 es la muñeca. */
    private fun a2DrawWatch(c: Canvas) {
        val cy = 9f
        // correa: rodea el brazo, más clara a la izquierda (luz) y más oscura a la derecha
        a2R.set(-18.6f, cy - 4f, 18.6f, cy + 4f)
        a2F.color = Color.BLACK
        a2F.shader = LinearGradient(-18.6f, 0f, 18.6f, 0f, intArrayOf(a2c(0xFF3A3A40), a2c(0xFF1A1A1E), a2c(0xFF050506)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(a2R, 3.5f, 3.5f, a2F); a2F.shader = null
        a2S.strokeWidth = 0.8f; a2S.color = a2c(0x40FFFFFF); c.drawLine(-16f, cy - 2.9f, 16f, cy - 2.9f, a2S)
        // esfera: bisel negro, fondo gris muy oscuro, dos agujas y un brillo
        a2F.color = a2c(0xFF0A0A0C); c.drawCircle(0f, cy, 7.6f, a2F)
        a2F.shader = RadialGradient(-2f, cy - 2.5f, 7f, a2c(0xFF34343A), a2c(0xFF141417), Shader.TileMode.CLAMP)
        c.drawCircle(0f, cy, 5.8f, a2F); a2F.shader = null
        a2S.strokeWidth = 0.9f; a2S.color = a2c(0xFF6E6E76); c.drawCircle(0f, cy, 6.7f, a2S)
        a2S.strokeWidth = 1.1f; a2S.color = a2c(0xFFD8D8DE)
        c.drawLine(0f, cy, 0f, cy - 4f, a2S); c.drawLine(0f, cy, 2.8f, cy + 1.2f, a2S)
        a2F.color = a2c(0xFFD8D8DE); c.drawCircle(0f, cy, 0.9f, a2F)
        a2S.strokeWidth = 1.2f; a2S.color = a2c(0x66FFFFFF)
        a2R.set(-5.2f, cy - 5.2f, 5.2f, cy + 5.2f); c.drawArc(a2R, 200f, 70f, false, a2S)
    }

    private val A2_PATCH = "M276.5 334.3 C 300 344, 321.6 350.9, 343.2 347.0 L 344 362 L 270 362 Z"

    /** Brazos de cada pose (lo que va delante de la cabeza). */
    private fun a2BuildFront(c: Canvas, pose: Int) {
        val capL: (Canvas, Paint) -> Unit = { cv, pt -> cv.drawCircle(97f, 395f, 25f, pt) }
        val capR: (Canvas, Paint) -> Unit = { cv, pt -> cv.drawCircle(303f, 395f, 25f, pt) }
        val lineL = "M117 394 Q 113 412 107 430"; val lineR = "M283 394 Q 287 412 293 430"
        when (pose) {
            0 -> {
                // ✋ (27-nov-2026) puños dibujados por ti, seguidos del antebrazo (sin raya en la muñeca)
                a2DrawArm(c, "M92 404 Q 50 480 214.5 442.1", capL, capL)
                a2DrawHand2(c, a2FistStyle, 214.5f, 442.1f, 77f, 1.25f, false)
                a2DrawArm(c, "M308 404 Q 350 480 185 442", capR, capR)
                a2DrawHand2(c, a2FistStyle, 185f, 442f, -77f, 1.25f, true)
                a2Stroke(c, A2Svg.path(lineL), 3.5f, a2LineC())
                a2Stroke(c, A2Svg.path(lineR), 3.5f, a2LineC())
            }
            1 -> {
                a2DrawArm(c, "M308 404 Q 352 482 201 446.1", capR, capR)
                a2DrawHand2(c, a2FistStyle, 201f, 446.1f, -76.6f, 1.25f, true)
                val capL2: (Canvas, Paint) -> Unit = { cv, pt -> cv.drawCircle(92f, 394f, 25f, pt) }
                // ☝️ (27-nov-2026) el brazo termina justo en la muñeca y apunta igual que la mano
                a2DrawArm(c, "M92 404 C 88 486, 156.4 396.7, 162.5 327", capL2, capL2)
                a2DrawHand2(c, a2PointStyle, 162.5f, 327f, 5f, 1.32f, false)
                // ⌚ (27-nov-2026) reloj negro en la muñeca de la mano que piensa
                c.save(); c.translate(162.5f, 327f); c.rotate(5f); c.scale(1.32f, 1.32f); a2DrawWatch(c); c.restore()
                a2Stroke(c, A2Svg.path(lineR), 3.5f, a2LineC())
            }
            else -> {
                a2DrawArm(c, "M92 404 Q 46 484 206.5 446.2", capL, capL)
                a2DrawHand2(c, a2FistStyle, 206.5f, 446.2f, 76.7f, 1.25f, false)
                val patch = A2Svg.path(A2_PATCH)
                val hard: (Canvas, Paint) -> Unit = { cv, pt -> cv.drawCircle(271f, 378f, 37f, pt); cv.drawRect(268f, 337f, 342f, 353f, pt) }
                val soft: (Canvas, Paint) -> Unit = { cv, pt -> hard(cv, pt); cv.drawPath(patch, pt) }
                a2DrawArm(c, "M278 370 Q 420.1 391.9 391.6 285.6", hard, soft) { cv ->
                    if (EMO_JACKET_CLOSEUP) a2Fill(cv, patch, Color.BLACK, a2JacketCU)   // 🧥
                    else {
                    a2Fill(cv, patch, Color.BLACK, a2SkinU); a2Fill(cv, patch, Color.BLACK, a2TorsoShade)
                    a2Fill(cv, patch, Color.BLACK, a2ChestBand)
                    }
                }
                a2Stroke(c, A2Svg.path("M276.5 334.3 C 300 344, 321.6 350.9, 343.2 347.0"), 3.2f, a2LineC())
                a2Stroke(c, A2Svg.path(lineL), 3.5f, a2LineC())
                // (la mano que saluda se dibuja en vivo: se mueve)
            }
        }
    }

    /** Cuerpo de cada pose (va detrás de la cabeza) con su sombra en el suelo. */
    private fun a2BuildBack(c: Canvas, pose: Int) {
        a2F.color = a2c(0x38000000); a2F.maskFilter = a2Blur(6f)
        a2R.set(40f, 473f, 360f, 495f); c.drawOval(a2R, a2F); a2F.maskFilter = null
        val t = A2Svg.path(A2Svg.TORSO[pose.coerceIn(0, 2)])
        if (EMO_JACKET_CLOSEUP) {   // 🧥 chaqueta abierta: azul marino, la guata amarilla al medio y las solapas
            a2Fill(c, t, Color.BLACK, a2JacketCU)
            c.save(); c.clipPath(t)
            // 👕 (entrega 782) EMO_SAME_CLOTHES: la misma POLERA NEGRA que cuando baila (antes aquí era amarilla)
            if (EMO_SAME_CLOTHES && EMO_BLACK_SHIRT) { a2Fill(c, a2JkOpenCU, a2c(0xFF16171D)) }
            else {
            a2Fill(c, a2JkOpenCU, Color.BLACK, a2SkinU); a2Fill(c, a2JkOpenCU, Color.BLACK, a2TorsoShade)
            a2Fill(c, a2JkOpenCU, Color.BLACK, a2ChestBand)
            }
            a2Stroke(c, a2JkEdgeL, 5f, a2c(0xFF0A1235)); a2Stroke(c, a2JkEdgeR, 5f, a2c(0xFF0A1235))
            c.restore()
            if (EMO_SAME_CLOTHES && EMO_STYLE_3D) a2DrawCollar3D(c, a2JacketCU)   // 🧥 (el mismo cuello acolchado)
            a2Stroke(c, a2JkLapL, 4f, a2c(0xFF0A1235)); a2Stroke(c, a2JkLapR, 4f, a2c(0xFF0A1235))
            return
        }
        a2Fill(c, t, Color.BLACK, a2SkinU); a2Fill(c, t, Color.BLACK, a2TorsoShade)
        a2Fill(c, t, Color.BLACK, a2ChestBand)   // 🎨 (27-nov-2026) pecho y hombros: el amarillo oscuro de abajo de la cabeza
    }

    /** 🧥 (entrega 781/782) EMO_STYLE_3D: el cuello alto acolchado (el MISMO de frente conversando y bailando). */
    private fun a2DrawCollar3D(c: Canvas, fill: Shader) {
        val navyLine = a2c(0xFF0A1235)
        for (side in floatArrayOf(-1f, 1f)) {
            val cp = Path()
            val x0 = 200f + side * 58f; val x1 = 200f + side * 104f
            cp.moveTo(x0, 330f); cp.quadTo(200f + side * 92f, 318f, x1, 334f)
            cp.quadTo(200f + side * 112f, 352f, 200f + side * 100f, 366f)
            cp.quadTo(200f + side * 80f, 372f, x0, 360f); cp.close()
            a2Fill(c, cp, Color.BLACK, fill)
            c.save(); c.clipPath(cp); c.translate(-side * 4f, -5f); a2Stroke(c, cp, 10f, a2c(0x33CFE0FF), null, 5f); c.restore()   // (brillo del acolchado)
            a2Stroke(c, cp, 4f, navyLine)
        }
    }

    /** La cabeza: esfera amarilla con sombra en el borde, reflejo abajo, mejillas y brillo arriba. */
    private fun a2BuildHead(c: Canvas, cheeks: Boolean = true) {
        a2F.color = Color.BLACK; a2F.shader = a2HeadSkin; c.drawCircle(200f, 204f, 150f, a2F)
        a2F.shader = a2HeadShade; c.drawCircle(200f, 204f, 150f, a2F); a2F.shader = null
        a2S.strokeWidth = 10f; a2S.color = a2c(0x66FFE27A); a2S.maskFilter = a2Blur(3.5f)
        a2R.set(58f, 62f, 342f, 346f); c.drawArc(a2R, 15f, 60f, false, a2S); a2S.maskFilter = null
        if (cheeks) for (x in floatArrayOf(128f, 272f)) {
            c.save(); c.translate(x, 258f); c.scale(1f, 0.6f)
            a2F.color = Color.BLACK; a2F.shader = a2Cheek; c.drawCircle(0f, 0f, 30f, a2F); a2F.shader = null
            c.restore()
        }
        c.save(); c.rotate(-25f, 148f, 110f)
        a2F.color = a2c(0x80FFFFFF); a2F.maskFilter = a2Blur(6f); a2R.set(94f, 84f, 202f, 136f); c.drawOval(a2R, a2F)
        c.restore()
        c.save(); c.rotate(-30f, 122f, 98f)
        a2F.color = a2c(0xD9FFFFFF); a2F.maskFilter = a2Blur(2f); a2R.set(110f, 91f, 134f, 105f); c.drawOval(a2R, a2F)
        c.restore()
        a2F.maskFilter = null
    }

    /** 👓 Los lentes: marco azul marino con grosor, puente en arco, patitas, vidrio con reflejos. */
    private fun a2BuildGlasses(c: Canvas) {
        if (EMO_STYLE_3D) { a2BuildGlasses3D(c); return }   // 👓 (entrega 781)
        val navy = a2c(0xFF1C2440)
        a2Stroke(c, A2Svg.path("M182 188 Q200 160 220 188"), 9f, a2c(0xFF080C1C))
        for (x in floatArrayOf(94f, 218f)) {
            a2R.set(x, 152f, x + 88f, 260f); a2S.strokeWidth = 11f; a2S.color = a2c(0xCC080C1C); c.drawRoundRect(a2R, 26f, 26f, a2S)
        }
        for (x in floatArrayOf(94f, 218f)) {
            a2R.set(x, 148f, x + 88f, 256f)
            a2F.color = Color.BLACK; a2F.shader = a2Lens; c.drawRoundRect(a2R, 26f, 26f, a2F); a2F.shader = null
            a2S.strokeWidth = 11f; a2S.color = navy; c.drawRoundRect(a2R, 26f, 26f, a2S)
        }
        a2Stroke(c, A2Svg.path("M180 184 Q200 154 220 184"), 9f, navy)
        a2Stroke(c, A2Svg.path("M96 184 L 58 174"), 10f, navy)
        a2Stroke(c, A2Svg.path("M304 184 L 342 174"), 10f, navy)
        a2Stroke(c, A2Svg.path("M110 170 Q124 160 142 160"), 5f, a2c(0x8CFFFFFF))
        a2Stroke(c, A2Svg.path("M226 170 Q240 160 258 160"), 5f, a2c(0x8CFFFFFF))
        for (x in floatArrayOf(94f, 218f)) {
            a2R.set(x, 148f, x + 88f, 256f)
            a2S.strokeWidth = 3f; a2S.color = Color.BLACK
            a2S.shader = LinearGradient(x, 148f, x + 88f, 256f, intArrayOf(a2c(0xF29DB0E6), a2c(0x009DB0E6)), floatArrayOf(0f, 0.45f), Shader.TileMode.CLAMP)
            c.drawRoundRect(a2R, 26f, 26f, a2S); a2S.shader = null
            val dx = x - 94f
            a2Stroke(c, A2Svg.path("M${118f + dx} 244 L ${166f + dx} 166"), 10f, a2c(0x21FFFFFF))
            a2Stroke(c, A2Svg.path("M${140f + dx} 248 L ${172f + dx} 196"), 4f, a2c(0x21FFFFFF))
        }
    }

    /** 👓 (21-dic-2026, entrega 781) EMO_STYLE_3D · lentes como la imagen 3D: marco NEGRO GRUESO de plástico (no azul),
     *  cristales más grandes y cuadrados, puente grueso, y un brillo suave arriba del marco (plástico brillante). */
    private fun a2BuildGlasses3D(c: Canvas) {
        val frame = a2c(0xFF141416)
        // sombra del marco sobre la cara
        for (x in floatArrayOf(88f, 212f)) {
            a2R.set(x, 152f, x + 100f, 262f); a2S.strokeWidth = 15f; a2S.color = a2c(0x99080808); c.drawRoundRect(a2R, 24f, 24f, a2S)
        }
        a2Stroke(c, A2Svg.path("M182 190 Q200 166 218 190"), 13f, a2c(0x99080808))
        for (x in floatArrayOf(88f, 212f)) {
            a2R.set(x, 147f, x + 100f, 257f)
            a2F.color = Color.BLACK; a2F.shader = a2Lens; c.drawRoundRect(a2R, 24f, 24f, a2F); a2F.shader = null
            a2S.strokeWidth = 15f; a2S.color = frame; c.drawRoundRect(a2R, 24f, 24f, a2S)
        }
        a2Stroke(c, A2Svg.path("M182 186 Q200 160 218 186"), 13f, frame)          // puente grueso
        a2Stroke(c, A2Svg.path("M90 182 L 56 174"), 13f, frame)                   // patillas
        a2Stroke(c, A2Svg.path("M310 182 L 344 174"), 13f, frame)
        // ✨ brillo del plástico: arriba del marco y del puente
        for (x in floatArrayOf(88f, 212f)) {
            a2Stroke(c, A2Svg.path("M${x + 18f} 146 Q${x + 50f} 140 ${x + 82f} 146"), 3.5f, a2c(0x59FFFFFF))
        }
        a2Stroke(c, A2Svg.path("M186 180 Q200 162 214 180"), 3f, a2c(0x40FFFFFF))
        // reflejos del cristal (como antes)
        for (x in floatArrayOf(88f, 212f)) {
            a2R.set(x + 6f, 153f, x + 94f, 251f)
            a2S.strokeWidth = 3f; a2S.color = Color.BLACK
            a2S.shader = LinearGradient(x, 147f, x + 100f, 257f, intArrayOf(a2c(0x66FFFFFF), a2c(0x00FFFFFF)), floatArrayOf(0f, 0.45f), Shader.TileMode.CLAMP)
            c.drawRoundRect(a2R, 19f, 19f, a2S); a2S.shader = null
            val dx = x - 88f
            a2Stroke(c, A2Svg.path("M${116f + dx} 246 L ${168f + dx} 164"), 10f, a2c(0x1FFFFFFF))
            a2Stroke(c, A2Svg.path("M${140f + dx} 250 L ${176f + dx} 194"), 4f, a2c(0x1FFFFFFF))
        }
    }

    /** La sombra que hace la cabeza sobre el pecho y los brazos. */
    private fun a2BuildShadow(c: Canvas) {
        a2F.color = a2c(0x668A4A00); a2F.maskFilter = a2Blur(6f)
        a2R.set(90f, 326f, 310f, 374f); c.drawOval(a2R, a2F); a2F.maskFilter = null
    }

    /** El brazo que piensa (la sombra de la cabeza no lo tapa: está delante). */
    private val a2ThinkArm: Path by lazy {
        val out = Path(); val pt = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 48f }
        @Suppress("DEPRECATION") pt.getFillPath(A2Svg.path("M92 404 C 88 486, 156.4 396.7, 162.5 327"), out)
        out.addCircle(168f, 280f, 50f, Path.Direction.CW); out
    }

    /** Hace una imagen de esa parte del avatar al tamaño de la pantalla (una sola vez). */
    private fun a2Make(x0: Float, y0: Float, x1: Float, y1: Float, k: Float, draw: (Canvas) -> Unit): android.graphics.Bitmap? = runCatching {
        val bw = kotlin.math.ceil((x1 - x0) * k).toInt().coerceAtLeast(1)
        val bh = kotlin.math.ceil((y1 - y0) * k).toInt().coerceAtLeast(1)
        val b = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = Canvas(b); cv.scale(k, k); cv.translate(-x0, -y0); draw(cv); b
    }.getOrNull()

    private fun a2Put(c: Canvas, b: android.graphics.Bitmap?, x0: Float, y0: Float, alpha: Int) {
        if (b == null || alpha <= 0 || a2K <= 0f) return
        a2Paint.alpha = alpha.coerceAtMost(255)
        a2Dst.set(x0, y0, x0 + b.width / a2K, y0 + b.height / a2K)
        c.drawBitmap(b, null, a2Dst, a2Paint)
    }

    private fun a2Ensure(pose: Int) {
        if (a2Back[pose] == null) a2Back[pose] = a2Make(20f, 300f, 380f, 515f, a2K) { a2BuildBack(it, pose) }
        if (a2Front[pose] == null) a2Front[pose] = a2Make(20f, 196f, 445f, 500f, a2K) { a2BuildFront(it, pose) }
    }

    /** Ojos, cejas y boca (se mueven en cada cuadro). */
    /** 😄 (29-nov-2026) Emo: la boca de la risa abre la mitad (true) o como antes (false). */
    private val EMO_LAUGH_HALF = true

    private fun a2Face(c: Canvas, fx: Float, fy: Float, now: Long) {
        c.save(); c.translate(fx, fy)
        // 🤨 cejas: gestos (lado de la nariz y de afuera por separado), ceja levantada a pedido y al hablar
        val lift = mouth * 3f
        val wv = a2Wave * 4f
        for (side in intArrayOf(-1, 1)) {
            val mb = (if (side < 0) gBrowL else gBrowR) * 16f
            val inX = if (side < 0) 172f else 228f; val outX = if (side < 0) 110f else 290f
            val inY = 128f - lift - eBIn * 900f - mb * 0.8f - wv
            val outY = 132f - lift - eBOut * 900f - mb - wv
            val cX = if (side < 0) 140f else 260f
            val cY = 116f - lift - (eBIn + eBOut) * 450f - mb - wv
            // 🤔 (27-nov-2026) pensando: las cejas toman la forma de la muestra aprobada (la izquierda bien arqueada
            //    arriba, la derecha baja y casi recta), como el emoji 🤔
            val th = a2Think
            val tOutX = if (side < 0) 108f else 292f; val tOutY = if (side < 0) 118f else 142f
            val tCX = if (side < 0) 140f else 260f;  val tCY = if (side < 0) 94f else 132f
            val tInX = if (side < 0) 174f else 228f; val tInY = if (side < 0) 112f else 138f
            path.reset()
            path.moveTo(outX + (tOutX - outX) * th, outY + (tOutY - outY) * th)
            path.quadTo(cX + (tCX - cX) * th, cY + (tCY - cY) * th, inX + (tInX - inX) * th, inY + (tInY - inY) * th)
            if (EMO_STYLE_3D) a2Stroke(c, path, 12f, a2c(0xFF16110C))   // ⚫ (entrega 781) cejas negras más definidas
            else a2Stroke(c, path, 10f, a2c(0xFF6B3B10))
        }
        // 🎭 arrugas de la frente (sorpresa, miedo, tristeza) y entrecejo fruncido (enojo, asco)
        if (eFore > 0.05f) for (k in 0 until 3) {
            val wy = 96f - k * 14f
            path.reset(); path.moveTo(160f + k * 6f, wy + 3f); path.quadTo(200f, wy - 5f, 240f - k * 6f, wy + 3f)
            a2Stroke(c, path, 3f, Color.argb((eFore * (110 - k * 25)).toInt().coerceIn(0, 255), 160, 90, 10))
        }
        if (eBIn < -0.006f) {
            val a = (-eBIn * 5000f).toInt().coerceIn(0, 150)
            path.reset(); path.moveTo(194f, 118f); path.lineTo(197f, 136f); path.moveTo(206f, 118f); path.lineTo(203f, 136f)
            a2Stroke(c, path, 3f, Color.argb(a, 120, 60, 8))
        }
        // 👁️ ojos: miran (gazeX/gazeY), parpadean, guiñan, se entrecierran o se abren más
        for (side in intArrayOf(-1, 1)) {
            val ex = if (side < 0) 138f else 262f; val ey = 202f
            val rx = 32f; val ry = 36f * (1f + (-eLid).coerceAtLeast(0f) * 0.3f)
            a2Eye.reset(); a2Eye.addOval(ex - rx, ey - ry, ex + rx, ey + ry, Path.Direction.CW)
            c.save(); c.clipPath(a2Eye)
            c.save(); c.translate(ex, ey); a2F.color = Color.BLACK; a2F.shader = a2EyeWhite; c.drawCircle(0f, 0f, ry + 4f, a2F); a2F.shader = null; c.restore()
            // 👁️ (1-ene-2027, entrega 951) IRIS_INSIDE: el iris siempre entero dentro del ojo (mirando muy al lado, se salía la mitad)
            val gx = -side * 4f + gazeX * 30f; val gy = 4f + gazeY * 26f; val gf = kotlin.math.hypot(gx / 14f, gy / 18f)
            val gk = if (IRIS_INSIDE) 1f / Math.cbrt(1.0 + gf * gf * gf).toFloat() else 1f
            val ix = ex + gx * gk; val iy = ey + gy * gk + gazeDown * 6f   // 👇👁️ (968)
            c.save(); c.translate(ix, iy)
            a2F.color = Color.BLACK; a2F.shader = a2Iris; c.drawCircle(0f, 0f, 19f, a2F); a2F.shader = null
            a2F.color = a2c(0xFF120802); c.drawCircle(0f, 0f, 9f, a2F)
            val lag = (ix - ex + side * 4f) * 0.32f; a2F.color = Color.WHITE; c.drawCircle(6f - lag, -7f, 5f, a2F)      // (entrega 952: el brillo se queda atrás)
            a2F.color = a2c(0xCCFFFFFF); c.drawCircle(-5f - lag, 8f, 2.6f, a2F)
            c.restore()
            val bl = max(blinkAmount(now), if (side > 0) gWinkR else gWinkL)
            val b = max(max(bl, eLid.coerceAtLeast(0f) * 0.75f), gazeDown * 0.62f)   // 👇👁️ (968)
            val ly = ey - ry + 2f * ry * 0.86f * b
            if (b > 0.01f) {
                path.reset(); path.moveTo(ex - rx - 2f, ey - ry - 2f); path.lineTo(ex + rx + 2f, ey - ry - 2f); path.lineTo(ex + rx + 2f, ly)
                path.quadTo(ex, ly + 8f * b, ex - rx - 2f, ly); path.close()
                a2Fill(c, path, Color.BLACK, a2HeadSkin)
            }
            val low = 0.22f * bl + eLow.coerceAtLeast(0f) * 0.35f
            if (low > 0.01f) {
                val ly2 = ey + ry - 2f * ry * low
                path.reset(); path.moveTo(ex - rx - 2f, ey + ry + 2f); path.lineTo(ex + rx + 2f, ey + ry + 2f); path.lineTo(ex + rx + 2f, ly2)
                path.quadTo(ex, ly2 - 6f, ex - rx - 2f, ly2); path.close()
                a2Fill(c, path, Color.BLACK, a2HeadSkin)
            }
            c.restore()
            // línea de pestañas (sigue al párpado)
            if (b > 0.03f) {
                val e = ((ly + 4f * b - ey) / ry).coerceIn(-1f, 1f)
                val hw = rx * kotlin.math.sqrt(max(0.05f, 1f - e * e))
                path.reset(); path.moveTo(ex - hw, ly + 2f * b); path.quadTo(ex, ly + 10f * b, ex + hw, ly + 2f * b)
                a2Stroke(c, path, 3.5f, Color.argb((min(1f, b * 4f) * 255).toInt(), 0x6B, 0x3B, 0x10))
                // 🪮 (948) sus pelitos, al cerrar
                drawCurveHairs(c, hairSetEmo, side > 0, 9f, 2.6f, b, Color.rgb(0x6B, 0x3B, 0x10), false, { q -> ex - hw + 2f * hw * q }, { q -> ly + 2f * b + 16f * b * q * (1f - q) })
            }
        }
        // 👄 boca: sonrisa, tristeza, abierta al hablar (lengua y, en los gestos que los enseñan, dientes)
        val mx = 200f + 16f * a2Think
        val opening = (eOpen * 1.15f + mouth * (1f - eOpen * 0.5f)).coerceIn(0f, 1.4f)
        // 😄 (29-nov-2026) A pedido: al reírse / sonreír con la boca abierta, Emo abre la boca la MITAD que antes
        //    (al hablar normal queda igual). EMO_LAUGH_HALF = false: como antes.
        val laughK = if (EMO_LAUGH_HALF) 1f - 0.5f * eOpen.coerceIn(0f, 1f) else 1f
        val open = max(opening * (44f + eOpen * 12f) * laughK, a2Wave * 24f)
        val mw = 24f * eMw + 16f * a2Wave - 4f * a2Think + opening * 6f
        val curve = (10f + eSmile * 20f) * (1f - a2Think) - 6f * a2Think
        val cy0 = 284f - eSmile * 7f - 12f * a2Wave + 4f * a2Think
        if (open < 1.5f) {
            path.reset(); path.moveTo(mx - mw, cy0); path.quadTo(mx, cy0 + curve, mx + mw, cy0)
            a2Stroke(c, path, 8f, a2c(0xFF7A3A08))
        } else {
            val topC = cy0 + curve * 0.35f * (1f - a2Wave)
            val botC = cy0 + max(curve, 0f) * (1f - a2Wave) + open * 2f
            path.reset(); path.moveTo(mx - mw, cy0); path.quadTo(mx, topC, mx + mw, cy0); path.quadTo(mx, botC, mx - mw, cy0); path.close()
            a2Fill(c, path, a2c(0xFF7A3A08))
            c.save(); c.clipPath(path)
            val topV = (cy0 + topC) / 2f; val botV = (cy0 + botC) / 2f
            if (eTeeth > 0.05f) {
                a2F.color = Color.argb((eTeeth.coerceIn(0f, 1f) * 235).toInt(), 255, 255, 255)
                c.drawRect(mx - mw, topV - 20f, mx + mw, topV + min(7f, (botV - topV) * 0.28f), a2F)
            }
            a2F.color = a2c(0xFFFF7A7A)
            a2R.set(mx - mw * 0.55f, botV - (botV - topV) * 0.45f, mx + mw * 0.55f, botV + 6f); c.drawOval(a2R, a2F)
            c.restore()
            a2Stroke(c, path, (8f - min(open, 8f) * 0.625f).coerceAtLeast(3f), a2c(0xFF7A3A08))
        }
        // 👅 (14-dic-2026) lengua afuera (bailando de zombi 😜): sale de la boca hacia abajo, un poco a un lado
        if (a2Tongue > 0.02f && open < 1.5f) {
            val tl = 36f * a2Tongue; val tx = mx + 10f; val ty = cy0 + curve * 0.45f
            path.reset(); path.moveTo(tx - 14f, ty - 2f); path.lineTo(tx - 14f, ty + tl - 12f)
            path.quadTo(tx - 14f, ty + tl + 2f, tx, ty + tl + 2f); path.quadTo(tx + 14f, ty + tl + 2f, tx + 14f, ty + tl - 12f)
            path.lineTo(tx + 14f, ty - 2f); path.close()
            a2Fill(c, path, a2c(0xFFE8607A)); a2Stroke(c, path, 3f, a2c(0xFF9A2A44))
            path.reset(); path.moveTo(tx, ty + 4f); path.lineTo(tx, ty + tl * 0.6f)
            a2Stroke(c, path, 2.5f, a2c(0xAA9A2A44))
            // (la línea de la boca va encima de la lengua)
            path.reset(); path.moveTo(mx - mw, cy0); path.quadTo(mx, cy0 + curve, mx + mw, cy0)
            a2Stroke(c, path, 8f, a2c(0xFF7A3A08))
        }
        c.restore()
    }

    // ======================================================================
    // 🕺 (14-dic-2026) EMO EN EL ESCENARIO (parte 1): con el botón 🎵 encendido y música sonando, Emo se va hacia atrás
    //    a un escenario y se ve de CUERPO ENTERO (cabeza, cuerpo, brazos y piernas con zapatos) bailando al ritmo:
    //    baja en cada golpe doblando las rodillas, se mece de lado a lado cada dos golpes, sube un brazo y después el
    //    otro, y marca el ritmo con un pie. Si apagas la música vuelve adelante (con la cara de enojado que ya pone) y
    //    si la vuelves a poner, se va otra vez al escenario. Solo Emo (avatar 2).
    //    EMO_STAGE_ON = false: como antes (baila de cerca, solo con la cabeza).
    // ======================================================================
    private val EMO_STAGE_ON = true
    private var a2StageT = 0f
    private val a2LegL = Path(); private val a2LegR = Path(); private val a2ArmL = Path(); private val a2ArmR = Path()
    private var a2TorsoLive: Path? = null
    private val a2StageP = Paint(Paint.ANTI_ALIAS_FLAG)
    private val a2StagePath = Path()
    private var a2StageS = -1f; private var a2StageLight = false
    private var a2StageGlow: Shader? = null; private var a2StageBeam: Shader? = null; private var a2StageTop: Shader? = null
    /** Piernas: el mismo amarillo del cuerpo, con el centro de luz más abajo. */
    private val a2LegSkin: Shader by lazy { RadialGradient(150f, 470f, 230f, A2_BODY_COLS, A2_BODY_POS, Shader.TileMode.CLAMP) }
    /** Sombra de Emo en el suelo del escenario. */
    private val a2FloorShadow: Shader by lazy {
        RadialGradient(0f, 0f, 1f, intArrayOf(a2c(0x73000000), a2c(0x40000000), 0), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(android.graphics.Matrix().apply { setScale(140f, 16f); postTranslate(200f, 662f) })
        }
    }

    /** El escenario (en la pantalla): luz de fondo, foco de arriba y la tarima con su borde que brilla. */
    private fun a2DrawStage(c: Canvas, x: Float, y: Float, s: Float, e: Float, beat: Float) {
        val light = com.paulrj.cumulusia.manager.StarText.light
        if (a2StageGlow == null || a2StageS != s || a2StageLight != light) {
            a2StageS = s; a2StageLight = light
            val g0 = if (light) a2c(0x50B388FF) else a2c(0x6A7C4DFF)
            val g1 = if (light) a2c(0x1EB388FF) else a2c(0x2A3D1F8A)
            a2StageGlow = RadialGradient(0f, -s * 0.36f, s * 0.62f, intArrayOf(g0, g1, 0), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
            val b0 = if (light) a2c(0x48FFC83D) else a2c(0x40FFF3C4)
            val b1 = if (light) a2c(0x12FFC83D) else a2c(0x14FFF3C4)
            a2StageBeam = LinearGradient(0f, -s * 1.1f, 0f, 0f, b0, b1, Shader.TileMode.CLAMP)
            val t0 = if (light) a2c(0xFFF6F0FF) else a2c(0xFF46327A)
            val t1 = if (light) a2c(0xFFDCCBF7) else a2c(0xFF1B1233)
            a2StageTop = RadialGradient(0f, 0f, s * 0.44f, t0, t1, Shader.TileMode.CLAMP)
        }
        val a = (e * 255f).toInt().coerceIn(0, 255)
        if (a <= 0) return
        val p = a2StageP; p.style = Paint.Style.FILL; p.maskFilter = null
        c.save(); c.translate(x, y)
        // 🌌 luz de fondo detrás de Emo
        p.shader = a2StageGlow; p.color = Color.BLACK; p.alpha = a
        c.drawCircle(0f, -s * 0.36f, s * 0.62f, p)
        // 🔦 foco de arriba (late un poquito con la música)
        a2StagePath.reset()
        a2StagePath.moveTo(-s * 0.07f, -s * 1.1f); a2StagePath.lineTo(s * 0.07f, -s * 1.1f)
        a2StagePath.lineTo(s * 0.30f, 0f); a2StagePath.lineTo(-s * 0.30f, 0f); a2StagePath.close()
        p.shader = a2StageBeam; p.color = Color.BLACK; p.alpha = (a * (0.7f + 0.3f * beat)).toInt().coerceIn(0, 255)
        c.drawPath(a2StagePath, p)
        p.shader = null
        // 🟣 la tarima: el costado (grosor), arriba y el borde que brilla
        val rx = s * 0.44f; val ry = s * 0.065f; val th = s * 0.035f
        p.color = if (light) a2c(0xFFB9A2E0) else a2c(0xFF120B24); p.alpha = a
        a2R.set(-rx, -ry + th, rx, ry + th); c.drawOval(a2R, p)
        c.drawRect(-rx, 0f, rx, th, p)
        p.shader = a2StageTop; p.color = Color.BLACK; p.alpha = a
        a2R.set(-rx, -ry, rx, ry); c.drawOval(a2R, p)
        p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.006f
        p.color = if (light) a2c(0xFF8C5CE0) else a2c(0xFFB388FF); p.alpha = (a * (0.55f + 0.45f * beat)).toInt().coerceIn(0, 255)
        c.drawOval(a2R, p)
        p.style = Paint.Style.FILL
        c.restore()
    }

    /** El borde café de un brazo o pierna (va detrás del cuerpo: así no queda una raya en el hombro). */
    private fun a2LimbLine(c: Canvas, p: Path, w: Float) {
        c.save(); c.translate(0f, 4f); a2Stroke(c, p, w + 6f, a2c(0x59B87300)); c.restore()
        a2Stroke(c, p, w + 4f, a2c(0xFFD18A00))
    }
    /** El relleno amarillo con volumen de un brazo o pierna. */
    private fun a2LimbSkin(c: Canvas, p: Path, w: Float, skin: Shader, shade: Shader?) {
        a2Stroke(c, p, w, Color.BLACK, skin)
        if (shade != null) a2Stroke(c, p, w, Color.BLACK, shade)
        c.save(); c.translate(-w * 0.16f, -w * 0.12f); a2Stroke(c, p, w * 0.2f, a2c(0x59FFF6B0)); c.restore()
    }
    /** 👟 Un zapato azul marino (el color de los lentes); dir = -1 izquierda · 1 derecha (la punta hacia afuera). */
    private fun a2Shoe(c: Canvas, fx: Float, fy: Float, dir: Float) {
        val ox = fx + dir * 10f
        a2F.shader = null
        a2F.color = a2c(0xFF0B1022); a2R.set(ox - 35f, fy - 7f, ox + 35f, fy + 27f); c.drawRoundRect(a2R, 17f, 17f, a2F)
        a2F.color = a2c(0xFF1C2440); a2R.inset(3f, 3f); c.drawRoundRect(a2R, 14f, 14f, a2F)
        a2F.color = a2c(0xFF3A4570); a2R.set(ox - 31f, fy + 18f, ox + 31f, fy + 23f); c.drawRoundRect(a2R, 3f, 3f, a2F)
        a2F.color = a2c(0x45FFFFFF); a2R.set(ox - 22f, fy - 1f, ox + 16f, fy + 6f); c.drawRoundRect(a2R, 4f, 4f, a2F)
    }
    /** Un brazo del baile: 0 = abajo, al costado · 1 = arriba, al lado de la cabeza (mirror = el brazo derecho). */
    private fun a2StageArmPath(p: Path, raise: Float, pump: Float, mirror: Boolean): FloatArray {
        fun xx(v: Float) = if (mirror) 400f - v else v
        val r = raise.coerceIn(0f, 1f)
        val hx = xx(64f + (32f - 64f) * r); val hy = 528f + (262f - 528f) * r - pump
        val ex = xx(66f + (8f - 66f) * r); val ey = 470f + (378f - 470f) * r
        p.reset(); p.moveTo(xx(100f), 402f); p.quadTo(ex, ey, hx, hy)
        val ang = Math.toDegrees(kotlin.math.atan2((hx - ex).toDouble(), (-(hy - ey)).toDouble())).toFloat()
        return floatArrayOf(hx, hy, ang)
    }

    /** Emo de cuerpo entero (en sus medidas de siempre, 0 a 500, con las piernas hasta 666): todo menos la cabeza. */
    private fun a2DrawStageBody(c: Canvas, bx: Float, by: Float, tilt: Float, side: Float, bounce: Float, amp: Float) {
        // 👣 sombra en el suelo
        c.save(); c.translate(bx * 0.6f, 0f)
        a2F.color = Color.BLACK; a2F.shader = a2FloorShadow; a2R.set(56f, 644f, 344f, 680f); c.drawOval(a2R, a2F); a2F.shader = null
        c.restore()
        // 🦵 piernas: de la cadera (se mueve con el baile) a los pies (quedan en el suelo; uno marca el ritmo)
        val liftL = 16f * amp * max(0f, -side) * (1f - bounce)
        val liftR = 16f * amp * max(0f, side) * (1f - bounce)
        val bend = 6f + by * 1.6f
        val hlx = 158f + bx; val hrx = 242f + bx; val hy = 452f + by
        val flx = 140f; val frx = 260f; val fly = 640f - liftL; val fry = 640f - liftR
        a2LegL.reset(); a2LegL.moveTo(hlx, hy); a2LegL.quadTo((hlx + flx) / 2f - bend * 2f, (hy + fly) / 2f, flx, fly)
        a2LegR.reset(); a2LegR.moveTo(hrx, hy); a2LegR.quadTo((hrx + frx) / 2f + bend * 2f, (hy + fry) / 2f, frx, fry)
        a2LimbLine(c, a2LegL, 46f); a2LimbLine(c, a2LegR, 46f)
        a2LimbSkin(c, a2LegL, 46f, a2LegSkin, null); a2LimbSkin(c, a2LegR, 46f, a2LegSkin, null)
        a2Shoe(c, flx, fly, -1f); a2Shoe(c, frx, fry, 1f)
        // 🧍 cuerpo y brazos (se mecen con el baile)
        c.save(); c.translate(bx, by); c.rotate(tilt, 200f, 470f)
        val raiseL = amp * (0.5f + 0.5f * side); val raiseR = amp * (0.5f - 0.5f * side)
        val hl = a2StageArmPath(a2ArmL, raiseL, 12f * bounce * raiseL, false)
        val hr = a2StageArmPath(a2ArmR, raiseR, 12f * bounce * raiseR, true)
        a2LimbLine(c, a2ArmL, 44f); a2LimbLine(c, a2ArmR, 44f)
        val tp = a2TorsoLive ?: A2Svg.path(A2Svg.TORSO[0]).also { a2TorsoLive = it }
        a2Fill(c, tp, Color.BLACK, a2SkinU); a2Fill(c, tp, Color.BLACK, a2TorsoShade); a2Fill(c, tp, Color.BLACK, a2ChestBand)
        a2Put(c, a2ShadowBmp, 60f, 300f, 255)   // (la sombra de la cabeza sobre el pecho)
        a2LimbSkin(c, a2ArmL, 44f, a2SkinU, a2TorsoShade); a2LimbSkin(c, a2ArmR, 44f, a2SkinU, a2TorsoShade)
        a2DrawHand2(c, a2FistStyle, hl[0], hl[1], hl[2], 1.2f, false)
        a2DrawHand2(c, a2FistStyle, hr[0], hr[1], hr[2], 1.2f, true)
        c.restore()
    }

    // ======================================================================
    // 🕺👖 (14-dic-2026) EMO DE CUERPO ENTERO · versión 2 (tu dibujo): cuerpo con guata redonda, pantalón AZUL que
    //    empieza justo donde termina la guata (del mismo ancho) y se angosta hacia las piernas, BOTOTOS NEGROS con la
    //    punta hacia afuera, y brazos gorditos al costado de la guata con sus puños. Es más alto que la versión 1
    //    (la cabeza es más o menos un tercio del cuerpo, como en tu dibujo).
    //    EMO_STAGE_BODY2 = false: el cuerpo de la versión 1 (piernas amarillas y zapatitos).
    // ======================================================================
    private val EMO_STAGE_BODY2 = true
    private val a2Pants = Path()
    private val a2Pants2 = Path(); private val a2Pants3 = Path()
    private val a2TorsoB2: Path by lazy {
        Path().apply {
            moveTo(114f, 338f)
            cubicTo(60f, 358f, 22f, 420f, 16f, 491f)
            cubicTo(10f, 560f, 12f, 620f, 18f, 667f)
            quadTo(200f, 692f, 382f, 667f)
            cubicTo(388f, 620f, 390f, 560f, 384f, 491f)
            cubicTo(378f, 420f, 340f, 358f, 286f, 338f)
            close()
        }
    }
    private val a2SkinB2: Shader by lazy { RadialGradient(140f, 470f, 270f, A2_BODY_COLS, A2_BODY_POS, Shader.TileMode.CLAMP) }
    private val a2ShadeB2: Shader by lazy {
        RadialGradient(180f, 500f, 250f, intArrayOf(a2c(0x00A85E00), a2c(0x00A85E00), a2c(0x70A05400)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
    }
    private val a2ArmSkinB2: Shader by lazy { RadialGradient(60f, 470f, 300f, A2_BODY_COLS, A2_BODY_POS, Shader.TileMode.CLAMP) }
    private val a2PantsFill: Shader by lazy {
        RadialGradient(150f, 720f, 330f, intArrayOf(a2c(0xFF5A86F5), a2c(0xFF2F5BD8), a2c(0xFF1C3C9E)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }
    private val a2BootFill: Shader by lazy {
        LinearGradient(0f, -8f, 0f, 171f, intArrayOf(a2c(0xFF34343C), a2c(0xFF16161A), a2c(0xFF070709)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    }
    /** 🥾 Un bototo (en sus medidas: y = 0 es el tobillo; la punta hacia +x = hacia afuera). */
    private val a2Boot: Path by lazy {
        Path().apply {
            moveTo(-36f, -8f); lineTo(36f, -8f); lineTo(36f, 66f)
            quadTo(40f, 72f, 70f, 74f)
            cubicTo(100f, 76f, 106f, 100f, 104f, 130f)
            cubicTo(102f, 160f, 90f, 171f, 70f, 171f)
            lineTo(-30f, 171f); quadTo(-40f, 171f, -40f, 160f); lineTo(-38f, 66f); close()
        }
    }
    private val a2FloorShadowB2: Shader by lazy {
        RadialGradient(0f, 0f, 1f, intArrayOf(a2c(0x73000000), a2c(0x40000000), 0), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(android.graphics.Matrix().apply { setScale(200f, 22f); postTranslate(200f, 1086f) })
        }
    }

    private fun a2DrawBoot(c: Canvas, ax: Float, ay: Float, m: Float) {
        c.save(); c.translate(ax, ay); c.scale(m, 1f)
        a2F.color = Color.BLACK; a2F.shader = a2BootFill; c.drawPath(a2Boot, a2F); a2F.shader = null
        a2F.color = a2c(0xFF050506); a2R.set(-40f, 158f, 104f, 171f)
        c.save(); c.clipPath(a2Boot); c.drawRect(a2R, a2F); c.restore()                      // suela
        a2Stroke(c, a2Boot, 2.5f, a2c(0x40FFFFFF))                                          // borde (se ve en fondo oscuro)
        a2S.strokeWidth = 3f; a2S.color = a2c(0xFF4A4A54); c.drawLine(-36f, 66f, 36f, 66f, a2S)   // donde termina la caña
        a2F.color = a2c(0x30FFFFFF); a2R.set(56f, 88f, 92f, 108f); c.drawOval(a2R, a2F)       // brillo de la punta
        c.restore()
    }

    /** Un brazo de la versión 2: 0 = abajo, al costado de la guata · 1 = arriba, al lado de la cabeza. */
    private fun a2StageArmPathB2(p: Path, raise: Float, pump: Float, mirror: Boolean): FloatArray {
        fun xx(v: Float) = if (mirror) 400f - v else v
        val r = raise.coerceIn(0f, 1f)
        val hx = xx(-25f + (-40f + 25f) * r); val hy = 700f + (290f - 700f) * r - pump
        val ex = xx(-20f + (-90f + 20f) * r); val ey = 590f + (430f - 590f) * r
        p.reset(); p.moveTo(xx(32f), 478f); p.quadTo(ex, ey, hx, hy)
        val ang = Math.toDegrees(kotlin.math.atan2((hx - ex).toDouble(), (-(hy - ey)).toDouble())).toFloat()
        return floatArrayOf(hx, hy, ang)
    }

    /** Emo de cuerpo entero versión 2 (medidas 0 a 500 de siempre; los pies llegan a 1091). Todo menos la cabeza. */
    private fun a2DrawStageBodyB2(c: Canvas, bx: Float, by: Float, tilt: Float, side: Float, bounce: Float, amp: Float) {
        // 👣 sombra en el suelo
        c.save(); c.translate(bx * 0.5f, 0f)
        a2F.color = Color.BLACK; a2F.shader = a2FloorShadowB2; a2R.set(0f, 1062f, 400f, 1110f); c.drawOval(a2R, a2F); a2F.shader = null
        c.restore()
        // 👖 pantalón: arriba sigue a la guata (mismo ancho), abajo los tobillos quedan en el suelo; las rodillas se
        //    abren un poquito al bajar y un pie marca el ritmo
        val liftL = 22f * amp * max(0f, -side) * (1f - bounce)
        val liftR = 22f * amp * max(0f, side) * (1f - bounce)
        val kb = 6f + by * 1.4f
        val wy = 655f + by
        val cxp = 200f + bx * 0.8f; val cyp = 791f + by * 0.8f
        val ayL = 920f - liftL; val ayR = 920f - liftR
        val p = a2Pants
        p.reset()
        p.moveTo(22f + bx, wy)
        p.cubicTo(48f + bx, 737f + by, 100f - kb + bx * 0.5f, 820f + by * 0.6f, 100f, ayL)
        p.lineTo(170f, ayL)
        p.quadTo((cxp + 170f) / 2f - kb, (cyp + ayL) / 2f, cxp, cyp)
        p.quadTo((cxp + 230f) / 2f + kb, (cyp + ayR) / 2f, 230f, ayR)
        p.lineTo(300f, ayR)
        p.cubicTo(300f + kb + bx * 0.5f, 820f + by * 0.6f, 352f + bx, 737f + by, 378f + bx, wy)
        p.close()
        a2F.color = Color.BLACK; a2F.shader = a2PantsFill; c.drawPath(p, a2F); a2F.shader = null
        // (brillo de la tela del lado de la luz y el borde azul oscuro)
        c.save(); c.clipPath(p); c.translate(-10f, -6f); a2Stroke(c, p, 10f, a2c(0x26FFFFFF), null, 3f); c.restore()
        a2Stroke(c, p, 4f, a2c(0xFF12276B))
        // 🥾 bototos negros
        a2DrawBoot(c, 135f, ayL, -1f); a2DrawBoot(c, 265f, ayR, 1f)
        // 🧍 guata y brazos (se mecen con el baile)
        c.save(); c.translate(bx, by); c.rotate(tilt, 200f, 667f)
        val raiseL = amp * (0.5f + 0.5f * side); val raiseR = amp * (0.5f - 0.5f * side)
        val hl = a2StageArmPathB2(a2ArmL, raiseL, 16f * bounce * raiseL, false)
        val hr = a2StageArmPathB2(a2ArmR, raiseR, 16f * bounce * raiseR, true)
        a2LimbLine(c, a2ArmL, 64f); a2LimbLine(c, a2ArmR, 64f)
        val tp = a2TorsoB2
        a2Fill(c, tp, Color.BLACK, a2SkinB2); a2Fill(c, tp, Color.BLACK, a2ShadeB2); a2Fill(c, tp, Color.BLACK, a2ChestBand)
        a2Stroke(c, tp, 4f, a2c(0xFFD18A00))
        a2Put(c, a2ShadowBmp, 60f, 300f, 255)   // (la sombra de la cabeza sobre el pecho)
        a2LimbSkin(c, a2ArmL, 64f, a2ArmSkinB2, null); a2LimbSkin(c, a2ArmR, 64f, a2ArmSkinB2, null)
        a2DrawHand2(c, a2FistStyle, hl[0], hl[1], hl[2], 1.5f, false)
        a2DrawHand2(c, a2FistStyle, hr[0], hr[1], hr[2], 1.5f, true)
        c.restore()
    }

    // ======================================================================
    // 🕺👖 (14-dic-2026) EMO DE CUERPO ENTERO · versión 3 (tu dibujo, bien entendido): la CABEZA es la misma de
    //    siempre (igual que de cerca), y desde el cuello hacia abajo: los HOMBROS salen justo bajo la cabeza y los
    //    brazos parten de ahí y bajan al costado de la guata (los puños llegan a la cintura); la guata redonda termina
    //    en la cintura, donde empieza el pantalón azul del mismo ancho, que se angosta hasta los bototos negros.
    //    EMO_STAGE_BODY3 = false: la versión 2 (brazos más abajo, cuerpo más largo).
    // ======================================================================
    private val EMO_STAGE_BODY3 = true
    private val EMO_PANTS_MATCH = true
    private val a2TorsoB3: Path by lazy {
        Path().apply {
            moveTo(110f, 330f)
            cubicTo(70f, 345f, 40f, 365f, 32f, 398f)
            cubicTo(26f, 425f, 30f, 470f, 44f, 505f)
            cubicTo(52f, 525f, 52f, 540f, 50f, 548f)
            quadTo(200f, 575f, 350f, 548f)
            cubicTo(348f, 540f, 348f, 525f, 356f, 505f)
            cubicTo(370f, 470f, 374f, 425f, 368f, 398f)
            cubicTo(360f, 365f, 330f, 345f, 290f, 330f)
            close()
        }
    }
    private val a2SkinB3: Shader by lazy { RadialGradient(140f, 420f, 230f, A2_BODY_COLS, A2_BODY_POS, Shader.TileMode.CLAMP) }
    private val a2ShadeB3: Shader by lazy {
        RadialGradient(180f, 450f, 200f, intArrayOf(a2c(0x00A85E00), a2c(0x00A85E00), a2c(0x70A05400)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
    }
    private val a2ArmSkinB3: Shader by lazy { RadialGradient(70f, 420f, 230f, A2_BODY_COLS, A2_BODY_POS, Shader.TileMode.CLAMP) }
    private val a2PantsFillB3: Shader by lazy {
        RadialGradient(150f, 620f, 250f, intArrayOf(a2c(0xFF5A86F5), a2c(0xFF2F5BD8), a2c(0xFF1C3C9E)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }
    private val a2BootFillB3: Shader by lazy {
        LinearGradient(0f, -8f, 0f, 138f, intArrayOf(a2c(0xFF34343C), a2c(0xFF16161A), a2c(0xFF070709)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
    }
    /** 🥾 Bototo de la versión 3 (y = 0 es el tobillo; la punta hacia +x = hacia afuera). */
    private val a2BootB3: Path by lazy {
        Path().apply {
            moveTo(-36f, -8f); lineTo(36f, -8f); lineTo(36f, 46f)
            quadTo(40f, 52f, 62f, 54f)
            cubicTo(88f, 56f, 94f, 76f, 92f, 100f)
            cubicTo(90f, 126f, 80f, 138f, 62f, 138f)
            lineTo(-30f, 138f); quadTo(-40f, 138f, -40f, 128f); lineTo(-38f, 46f); close()
        }
    }
    private val a2FloorShadowB3: Shader by lazy {
        RadialGradient(0f, 0f, 1f, intArrayOf(a2c(0x73000000), a2c(0x40000000), 0), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(android.graphics.Matrix().apply { setScale(175f, 18f); postTranslate(200f, 884f) })
        }
    }

    private fun a2DrawBootB3(c: Canvas, ax: Float, ay: Float, m: Float) {
        c.save(); c.translate(ax, ay); c.scale(m, 1f)
        a2F.color = Color.BLACK; a2F.shader = a2BootFillB3; c.drawPath(a2BootB3, a2F); a2F.shader = null
        a2F.color = a2c(0xFF050506); a2R.set(-40f, 126f, 92f, 138f)
        c.save(); c.clipPath(a2BootB3); c.drawRect(a2R, a2F); c.restore()                    // suela
        a2Stroke(c, a2BootB3, 2.5f, a2c(0x40FFFFFF))                                        // borde (se ve en fondo oscuro)
        a2S.strokeWidth = 3f; a2S.color = a2c(0xFF4A4A54); c.drawLine(-36f, 46f, 36f, 46f, a2S)   // donde termina la caña
        a2F.color = a2c(0x30FFFFFF); a2R.set(48f, 66f, 80f, 84f); c.drawOval(a2R, a2F)        // brillo de la punta
        c.restore()
    }

    /** Brazo de la versión 3: parte del HOMBRO (justo bajo la cabeza). 0 = abajo, al costado de la guata (el puño
     *  llega a la cintura) · 1 = arriba, al lado de la cabeza. */
    private fun a2StageArmPathB3(p: Path, raise: Float, pump: Float, mirror: Boolean): FloatArray {
        fun xx(v: Float) = if (mirror) 400f - v else v
        val r = raise.coerceIn(0f, 1f)
        val hx = xx(-8f + (-14f + 8f) * r); val hy = 566f + (250f - 566f) * r - pump
        val ex = xx(-8f + (-46f + 8f) * r); val ey = 452f + (335f - 452f) * r
        p.reset(); p.moveTo(xx(58f), 402f); p.quadTo(ex, ey, hx, hy)
        val ang = Math.toDegrees(kotlin.math.atan2((hx - ex).toDouble(), (-(hy - ey)).toDouble())).toFloat()
        return floatArrayOf(hx, hy, ang)
    }

    /** Emo de cuerpo entero versión 3 (medidas 0 a 500 de siempre; los bototos llegan a 889). Todo menos la cabeza. */
    private fun a2DrawStageBodyB3(c: Canvas, bx: Float, by: Float, tilt: Float, side: Float, bounce: Float, amp: Float) {
        // 👣 sombra en el suelo
        c.save(); c.translate(bx * 0.5f, 0f)
        a2F.color = Color.BLACK; a2F.shader = a2FloorShadowB3; a2R.set(25f, 864f, 375f, 904f); c.drawOval(a2R, a2F); a2F.shader = null
        c.restore()
        // 👖 pantalón: arriba sigue a la guata (mismo ancho en la cintura), abajo los tobillos quedan en el suelo
        var liftL = 18f * amp * max(0f, -side) * (1f - bounce)
        var liftR = 18f * amp * max(0f, side) * (1f - bounce)
        var kb = 5f + by * 1.3f
        var fdx = 0f   // 💃 (los pies se mueven de lado con el paso)
        if (a2DMovesOn) { liftL = a2DP[5]; liftR = a2DP[6]; kb += a2DP[7]; fdx = a2DGx }
        // 🦵 cada pie también puede salir de lado por su cuenta (patadas, tijeras, pasos)
        val fdxL0 = fdx + (if (a2DMovesOn && EMO_LEGS_ENERGY) a2DP[16] else 0f)
        val fdxR0 = fdx + (if (a2DMovesOn && EMO_LEGS_ENERGY) a2DP[17] else 0f)
        // 🔄 al girar, las piernas se juntan (se ven de lado)
        val legIn = if (a2TurnOn()) 32f * (1f - kotlin.math.abs(a2TurnC)) else 0f
        val fdxL = fdxL0 + legIn; val fdxR = fdxR0 - legIn
        val wy = 535f + by
        val cxp = 200f + bx * 0.8f; val cyp = 628f + by * 0.8f
        val ayL = 751f - liftL; val ayR = 751f - liftR
        val p = a2Pants
        p.reset()
        // 👖 (14-dic-2026) EMO_PANTS_MATCH: el pantalón empieza con el MISMO ancho de la guata (sigue su borde hacia
        //    abajo, sin que la guata sobresalga por los lados) y se angosta hacia los bototos. false: como en la 670.
        if (EMO_PANTS_MATCH) {
            p.moveTo(46f + bx, wy)
            p.cubicTo(52f + bx, 600f + by, 98f - kb + bx * 0.5f, 655f + by * 0.6f, 104f + fdxL, ayL)
        } else {
            p.moveTo(54f + bx, wy)
            p.cubicTo(60f + bx, 590f + by, 100f - kb + bx * 0.5f, 640f + by * 0.6f, 104f + fdxL, ayL)
        }
        p.lineTo(170f + fdxL, ayL)
        p.quadTo((cxp + 170f + fdxL) / 2f - kb, (cyp + ayL) / 2f, cxp, cyp)
        p.quadTo((cxp + 230f + fdxR) / 2f + kb, (cyp + ayR) / 2f, 230f + fdxR, ayR)
        p.lineTo(296f + fdxR, ayR)
        if (EMO_PANTS_MATCH) p.cubicTo(302f + kb + bx * 0.5f, 655f + by * 0.6f, 348f + bx, 600f + by, 354f + bx, wy)
        else p.cubicTo(300f + kb + bx * 0.5f, 640f + by * 0.6f, 340f + bx, 590f + by, 346f + bx, wy)
        p.close()
        a2F.color = Color.BLACK; a2F.shader = a2PantsFillB3; c.drawPath(p, a2F); a2F.shader = null
        c.save(); c.clipPath(p); c.translate(-8f, -5f); a2Stroke(c, p, 9f, a2c(0x26FFFFFF), null, 3f); c.restore()
        a2Stroke(c, p, 4f, a2c(0xFF12276B))
        if (a2BackView) {   // 🍑 de espaldas: la costura del medio, el potito y los bolsillos de atrás
            val dk = a2c(0xFF12276B)
            a2Pants2.reset(); a2Pants2.moveTo(200f + bx, wy + 10f); a2Pants2.lineTo(cxp, cyp)
            a2Pants2.moveTo(cxp - 4f, cyp - 6f); a2Pants2.quadTo(cxp - 60f, cyp + 12f, 70f + bx, cyp - 42f)
            a2Pants2.moveTo(cxp + 4f, cyp - 6f); a2Pants2.quadTo(cxp + 60f, cyp + 12f, 330f + bx, cyp - 42f)
            a2Stroke(c, a2Pants2, 3.5f, dk)
            a2R.set(98f + bx, 580f + by, 152f + bx, 622f + by); a2S.strokeWidth = 3f; a2S.color = dk; a2S.shader = null
            c.drawRoundRect(a2R, 8f, 8f, a2S)
            a2R.set(248f + bx, 580f + by, 302f + bx, 622f + by); c.drawRoundRect(a2R, 8f, 8f, a2S)
        } else if (EMO_PANTS_POCKETS) {   // 👖 los bolsillos de adelante (la abertura curva a cada lado)
            a2Pants2.reset()
            a2Pants2.moveTo(128f + bx, wy + 4f); a2Pants2.quadTo(96f + bx, wy + 14f, 58f + bx, wy + 62f)
            a2Pants2.moveTo(272f + bx, wy + 4f); a2Pants2.quadTo(304f + bx, wy + 14f, 342f + bx, wy + 62f)
            c.save(); c.clipPath(p)
            c.save(); c.translate(0f, 4f); a2Stroke(c, a2Pants2, 6f, a2c(0x33000000)); c.restore()   // (sombra: la abertura tiene fondo)
            a2Stroke(c, a2Pants2, 3.5f, a2c(0xFF12276B))
            c.restore()
        }
        // 🥾 bototos negros
        // 🔄 a la mitad del giro los dos bototos se ponen de perfil (las puntas hacia el mismo lado)
        val prof = a2TurnOn() && kotlin.math.abs(a2TurnC) < 0.45f
        val pDir = if (EMO_REAL_TURN) a2TurnDir else if (a2BackView) -1f else 1f   // 🔄 (de perfil hacia donde gira)
        a2DrawBootB3(c, 137f + fdxL, ayL, if (prof) pDir else -1f); a2DrawBootB3(c, 263f + fdxR, ayR, if (prof) pDir else 1f)
        // 🧍 guata y brazos (se mecen con el baile)
        c.save(); c.translate(bx, by); c.rotate(tilt, 200f, 550f)
        if (EMO_ARMS_FUSED) { a2DrawFusedBody(c, side, bounce, amp); c.restore(); return }
        val raiseL = amp * (0.5f + 0.5f * side); val raiseR = amp * (0.5f - 0.5f * side)
        val hl = a2StageArmPathB3(a2ArmL, raiseL, 14f * bounce * raiseL, false)
        val hr = a2StageArmPathB3(a2ArmR, raiseR, 14f * bounce * raiseR, true)
        a2LimbLine(c, a2ArmL, 48f); a2LimbLine(c, a2ArmR, 48f)
        val tp = a2TorsoB3
        a2Fill(c, tp, Color.BLACK, a2SkinB3); a2Fill(c, tp, Color.BLACK, a2ShadeB3); a2Fill(c, tp, Color.BLACK, a2ChestBand)
        a2Stroke(c, tp, 4f, a2c(0xFFD18A00))
        a2Put(c, a2ShadowBmp, 60f, 300f, 255)   // (la sombra de la cabeza sobre el pecho)
        a2LimbSkin(c, a2ArmL, 48f, a2ArmSkinB3, null); a2LimbSkin(c, a2ArmR, 48f, a2ArmSkinB3, null)
        if (a2ClawNow()) { a2DrawClaw(c, hl, false); a2DrawClaw(c, hr, true) }   // 🧟 (entrega 771) dedos de zombi
        else {
        a2DrawHand2(c, a2FistStyle, hl[0], hl[1], hl[2], 1.25f, false)
        a2DrawHand2(c, a2FistStyle, hr[0], hr[1], hr[2], 1.25f, true)
        }
        c.restore()
    }

    // ======================================================================
    // 🫱 (14-dic-2026) BRAZOS FUSIONADOS (versión 3, tu dibujo): los brazos son PARTE DEL CUERPO. Salen del hombro
    //    justo bajo la cabeza, y cuerpo + brazos son UNA sola figura con UN solo color y degradado (el mismo amarillo
    //    con volumen de Emo de cerca) y un solo borde por fuera: sin borde ni cambio de color donde se juntan. Solo queda
    //    la rayita de la axila hacia abajo (como en tu dibujo), que separa el brazo de la guata. Los puños toman el
    //    mismo degradado del cuerpo.
    //    EMO_ARMS_FUSED = false: los brazos de la entrega 670 (pegados al cuerpo).
    // ======================================================================
    private val EMO_ARMS_FUSED = true
    private val a2ArmFillL = Path(); private val a2ArmFillR = Path(); private val a2Sil = Path()
    /** El degradado de Emo de cerca, estirado para el cuerpo entero (más alto). */
    private val a2SilM: android.graphics.Matrix by lazy { android.graphics.Matrix().apply { setScale(1.3f, 1.45f, 200f, 330f) } }
    private val a2SilSkin: Shader by lazy { a2SkinUNew().apply { setLocalMatrix(a2SilM) } }
    private val a2SilShade: Shader by lazy { a2TorsoShadeNew().apply { setLocalMatrix(a2SilM) } }
    private val a2SilChest: Shader by lazy {
        a2ChestBandNew().apply { val cm = android.graphics.Matrix(); getLocalMatrix(cm); cm.postConcat(a2SilM); setLocalMatrix(cm) }
    }
    /** Mientras se dibujan los puños del cuerpo fusionado: la mano toma el mismo degradado estirado del cuerpo. */
    private var a2HandShaderM: android.graphics.Matrix? = null

    /** Brazo fusionado: parte del hombro (justo bajo la cabeza). 0 = abajo, al costado de la guata · 1 = arriba. */
    private fun a2StageArmPathF(p: Path, raise: Float, pump: Float, mirror: Boolean): FloatArray {
        fun xx(v: Float) = if (mirror) 400f - v else v
        val r = raise.coerceIn(0f, 1f)
        val hx = xx(-6f + (-14f + 6f) * r); val hy = 566f + (250f - 566f) * r - pump
        val ex = xx(0f + (-40f - 0f) * r); val ey = 430f + (330f - 430f) * r
        p.reset(); p.moveTo(xx(80f), 386f); p.quadTo(ex, ey, hx, hy)
        val ang = Math.toDegrees(kotlin.math.atan2((hx - ex).toDouble(), (-(hy - ey)).toDouble())).toFloat()
        return floatArrayOf(hx, hy, ang)
    }

    // ======================================================================
    // 🫱 (14-dic-2026) BRAZOS QUE NACEN DEL HOMBRO (tu dibujo 2): el brazo ya no es un «tubo» redondo pegado al
    //    costado. Nace junto al cuello, ancho en el hombro y más delgado en la muñeca, así el borde de afuera es UNA
    //    sola curva: del cuello baja por el hombro y sigue por el brazo hasta el puño. La raya de adentro (la axila)
    //    empieza abierta, sin tapa, como en tu dibujo.
    //    EMO_ARMS_SHOULDER = false: los brazos fusionados de la entrega 671.
    // ======================================================================
    private val EMO_ARMS_SHOULDER = true
    private val EMO_ARM_ROOT_HIDDEN = false   // (675: apagado; los hombros quedaban muy caídos)
    /** 🩹 (14-dic-2026) Hombros como en la 673 (el brazo nace bajo el mentón), pero la esquina donde nace el brazo se
     *  esconde detrás de la cabeza y del cuello: así no asoma el triangulito. false: como en la 673. */
    private val EMO_ARM_ROOT_CAP = true
    private val a2CreaseL = Path(); private val a2CreaseR = Path()
    private val a2StripPts = FloatArray(4 * 15)
    /** Arma el brazo (ancho en el hombro, angosto en la muñeca): [fill] = la figura, [crease] = la raya de adentro,
     *  [center] = la línea del medio (para el brillo). 0 = abajo, al costado de la guata · 1 = arriba. */
    private fun a2ArmStrip(fill: Path, crease: Path, center: Path, raise: Float, pump: Float, mirror: Boolean): FloatArray {
        fun xx(v: Float) = if (mirror) 400f - v else v
        val r = raise.coerceIn(0f, 1f)
        // 🩹 (14-dic-2026) EMO_ARM_ROOT_HIDDEN: el brazo nace ESCONDIDO detrás de la cabeza (antes nacía bajo el mentón y
        //    su esquina asomaba como un triangulito junto al cuello). false: como en la 673.
        val x0 = xx(if (EMO_ARM_ROOT_HIDDEN) 150f else 118f); val y0 = if (EMO_ARM_ROOT_HIDDEN) 290f else 352f
        var hx = xx(-4f + (-14f + 4f) * r); var hy = 566f + (250f - 566f) * r - pump
        var ex = xx(24f + (-30f - 24f) * r); var ey = 392f + (320f - 392f) * r
        if (a2DMovesOn) {   // 💃 el brazo va donde lo pide el paso de baile
            val o = if (mirror) 12 else 8
            ex = xx(a2DP[o]); ey = a2DP[o + 1]; hx = xx(a2DP[o + 2]); hy = a2DP[o + 3]
        }
        center.reset(); center.moveTo(x0, y0); center.quadTo(ex, ey, hx, hy)
        val n = 14
        val pts = a2StripPts
        for (i in 0..n) {
            val t = i / n.toFloat(); val u = 1f - t
            val px = u * u * x0 + 2f * u * t * ex + t * t * hx
            val py = u * u * y0 + 2f * u * t * ey + t * t * hy
            var tx = 2f * u * (ex - x0) + 2f * t * (hx - ex)
            var ty = 2f * u * (ey - y0) + 2f * t * (hy - ey)
            val l = kotlin.math.sqrt(tx * tx + ty * ty).coerceAtLeast(0.001f); tx /= l; ty /= l
            var nx = -ty; var ny = tx
            if ((if (mirror) -nx else nx) < 0f) { nx = -nx; ny = -ny }   // (n apunta hacia la guata)
            val hw = (80f + (50f - 80f) * Math.pow(t.toDouble(), 0.7).toFloat()) / 2f
            pts[i * 4] = px - nx * hw; pts[i * 4 + 1] = py - ny * hw
            pts[i * 4 + 2] = px + nx * hw; pts[i * 4 + 3] = py + ny * hw
        }
        fill.reset()
        if (EMO_ARM_ROOT_CAP) {
            // (empieza escondido detrás de la cabeza y termina escondido en el cuello)
            fill.moveTo(xx(125f), 292f)
            for (i in 0..n) fill.lineTo(pts[i * 4], pts[i * 4 + 1])
            for (i in n downTo 0) fill.lineTo(pts[i * 4 + 2], pts[i * 4 + 3])
            fill.lineTo(xx(150f), 340f)
        } else {
            fill.moveTo(pts[0], pts[1])
            for (i in 1..n) fill.lineTo(pts[i * 4], pts[i * 4 + 1])
            for (i in n downTo 0) fill.lineTo(pts[i * 4 + 2], pts[i * 4 + 3])
        }
        fill.close()
        crease.reset(); crease.moveTo(pts[4 * 4 + 2], pts[4 * 4 + 3])
        for (i in 5..n) crease.lineTo(pts[i * 4 + 2], pts[i * 4 + 3])
        val ang = Math.toDegrees(kotlin.math.atan2((hx - ex).toDouble(), (-(hy - ey)).toDouble())).toFloat()
        return floatArrayOf(hx, hy, ang)
    }

    // ======================================================================
    // 🧥 (14-dic-2026) CHAQUETA AZUL MARINO ABIERTA (Emo en el escenario): cubre los hombros, los brazos hasta la
    //    muñeca y los costados; al medio queda abierta y se ve la guata amarilla. Tiene solapas y brillo de tela, y
    //    SIN rayas en los brazos (solo el borde de afuera). Combina con los lentes (azul marino) y los bototos.
    //    EMO_JACKET_ON = false: sin chaqueta (como en la 675).
    // ======================================================================
    private val EMO_JACKET_ON = true
    private val EMO_JACKET_CREASE = true
    private val a2JacketFill: Shader by lazy {
        // 🧥 (entrega 781) EMO_STYLE_3D: azul más claro y vivo (como la chaqueta acolchada de la imagen), con más volumen
        if (EMO_STYLE_3D) RadialGradient(140f, 400f, 330f, intArrayOf(a2c(0xFF6A9BE6), a2c(0xFF3A6CC4), a2c(0xFF1E3F86)), floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP)
        else RadialGradient(140f, 400f, 330f, intArrayOf(a2c(0xFF3A4F94), a2c(0xFF1E2F6E), a2c(0xFF111C47)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
    }
    /** La abertura del medio (se ve la guata). */
    private val a2JacketOpen: Path by lazy { A2Svg.path("M175 345 Q160 450 152 556 Q200 566 248 556 Q240 450 225 345 Z") }
    private val a2JacketEdgeL: Path by lazy { A2Svg.path("M175 345 Q160 450 152 556") }
    private val a2JacketEdgeR: Path by lazy { A2Svg.path("M225 345 Q240 450 248 556") }
    private val a2LapelL: Path by lazy { A2Svg.path("M170 350 L140 420 L160 425") }
    private val a2LapelR: Path by lazy { A2Svg.path("M230 350 L260 420 L240 425") }
    /** Sombra de la cabeza sobre la chaqueta (oscura, no café). */
    private val a2JacketHeadShadow: Shader by lazy {
        RadialGradient(0f, 0f, 1f, intArrayOf(a2c(0x66000000), a2c(0x33000000), 0), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(android.graphics.Matrix().apply { setScale(120f, 30f); postTranslate(200f, 352f) })
        }
    }

    /** Dibuja el cuerpo con la chaqueta puesta ([a2Sil] = cuerpo + brazos ya unidos). */
    private fun a2DrawJacket(c: Canvas) {
        val navyLine = a2c(0xFF0A1235)
        a2Fill(c, a2Sil, Color.BLACK, a2JacketFill)
        if (a2BackView) {   // 🍑 la espalda de la chaqueta: cerrada, con la costura del medio y la abertura de abajo
            a2S.strokeWidth = 4f; a2S.color = navyLine; a2S.shader = null
            // 🔄 (al girar, la costura llega desde el borde)
            val sx0 = if (a2TurnOn()) -a2TurnS * 65f * (if (EMO_REAL_TURN) a2TurnDir else 1f) else 0f
            if (a2TurnOn()) { c.save(); c.clipPath(a2Sil); a2S.alpha = (255 * kotlin.math.abs(a2TurnC)).toInt().coerceIn(0, 255) }
            c.drawLine(200f + sx0, 345f, 200f + sx0, 520f, a2S)
            c.drawLine(200f + sx0, 520f, 188f + sx0, 560f, a2S); c.drawLine(200f + sx0, 520f, 212f + sx0, 560f, a2S)
            if (a2TurnOn()) { c.restore(); a2S.alpha = 255 }
            a2TurnShade(c)
            for (pair in arrayOf(a2ArmFillL to a2ArmL, a2ArmFillR to a2ArmR)) {
                c.save(); c.clipPath(pair.first); c.translate(-8f, -6f); a2Stroke(c, pair.second, 12f, a2c(0x2EB0C4FF), null, 5f); c.restore()
            }
            if (EMO_JACKET_CREASE && EMO_ARMS_SHOULDER) { a2Stroke(c, a2CreaseL, 4f, Color.BLACK); a2Stroke(c, a2CreaseR, 4f, Color.BLACK) }
            a2Stroke(c, a2Sil, 4f, navyLine)
            return
        }
        // la guata que se ve por la abertura (mismo amarillo del cuerpo), sin pasarse de la cintura
        // 🔄 al girar, lo de adelante se corre hacia el borde y se desvanece
        val turnF = a2TurnOn()
        if (turnF) { c.save(); c.clipPath(a2Sil); c.saveLayerAlpha(null, (255 * a2TurnC.coerceIn(0f, 1f)).toInt()); c.translate(a2TurnS * 65f * (if (EMO_REAL_TURN) a2TurnDir else 1f), 0f) }
        c.save(); c.clipPath(a2TorsoB3)
        // 🖤 (20-dic-2026, entrega 778) EMO_BLACK_SHIRT: por la abertura de la chaqueta ya no se ve la guata AMARILLA (parecía
        //    una corbata): se ve una POLERA NEGRA debajo de la chaqueta azul, con la misma sombra (3D) de antes.
        //    false: amarillo, como en la 777.
        if (EMO_BLACK_SHIRT) { a2Fill(c, a2JacketOpen, a2c(0xFF16171D)); a2Fill(c, a2JacketOpen, Color.BLACK, a2SilShade) }
        else { a2Fill(c, a2JacketOpen, Color.BLACK, a2SilSkin); a2Fill(c, a2JacketOpen, Color.BLACK, a2SilShade) }
        a2Stroke(c, a2JacketEdgeL, 5f, navyLine); a2Stroke(c, a2JacketEdgeR, 5f, navyLine)
        c.restore()
        if (turnF) { a2Stroke(c, a2LapelL, 4f, navyLine); a2Stroke(c, a2LapelR, 4f, navyLine); c.restore(); c.restore() }
        // sombra de la cabeza
        a2F.color = Color.BLACK; a2F.shader = a2JacketHeadShadow; a2R.set(80f, 322f, 320f, 382f); c.drawOval(a2R, a2F); a2F.shader = null
        // 🧥 (entrega 781) EMO_STYLE_3D: cuello alto ACOLCHADO alrededor del cuello (se asoma a los lados de la cabeza)
        if (EMO_STYLE_3D && !turnF) a2DrawCollar3D(c, a2JacketFill)
        // solapas
        if (!turnF) { a2Stroke(c, a2LapelL, 4f, navyLine); a2Stroke(c, a2LapelR, 4f, navyLine) }
        // brillo suave de la tela en los brazos (sin rayas)
        for (pair in arrayOf(a2ArmFillL to a2ArmL, a2ArmFillR to a2ArmR)) {
            c.save(); c.clipPath(pair.first); c.translate(-8f, -6f); a2Stroke(c, pair.second, 12f, a2c(0x2EB0C4FF), null, 5f); c.restore()
        }
        // 🖊️ (14-dic-2026) la rayita negra de la axila hacia abajo: separa el brazo de la chaqueta del cuerpo (así se
        //    entiende que el brazo es aparte y se puede mover al bailar). EMO_JACKET_CREASE = false: sin rayita (676).
        if (EMO_JACKET_CREASE && EMO_ARMS_SHOULDER) {
            a2Stroke(c, a2CreaseL, 4f, Color.BLACK); a2Stroke(c, a2CreaseR, 4f, Color.BLACK)
        }
        a2TurnShade(c)   // 🔄
        // un solo borde por fuera
        a2Stroke(c, a2Sil, 4f, navyLine)
    }

    /** Cuerpo + brazos en una sola figura (ya dentro del movimiento del baile). */
    private fun a2DrawFusedBody(c: Canvas, side: Float, bounce: Float, amp: Float) {
        val raiseL = amp * (0.5f + 0.5f * side); val raiseR = amp * (0.5f - 0.5f * side)
        val hl: FloatArray; val hr: FloatArray
        if (EMO_ARMS_SHOULDER) {
            hl = a2ArmStrip(a2ArmFillL, a2CreaseL, a2ArmL, raiseL, 14f * bounce * raiseL, false)
            hr = a2ArmStrip(a2ArmFillR, a2CreaseR, a2ArmR, raiseR, 14f * bounce * raiseR, true)
        } else {
            hl = a2StageArmPathF(a2ArmL, raiseL, 14f * bounce * raiseL, false)
            hr = a2StageArmPathF(a2ArmR, raiseR, 14f * bounce * raiseR, true)
            a2S.strokeWidth = 50f; a2S.maskFilter = null; a2S.shader = null
            a2ArmFillL.reset(); a2ArmFillR.reset()
            @Suppress("DEPRECATION") a2S.getFillPath(a2ArmL, a2ArmFillL)
            @Suppress("DEPRECATION") a2S.getFillPath(a2ArmR, a2ArmFillR)
        }
        a2Sil.set(a2TorsoB3)
        a2Sil.op(a2ArmFillL, Path.Op.UNION); a2Sil.op(a2ArmFillR, Path.Op.UNION)
        if (EMO_JACKET_ON) {
            a2DrawJacket(c)   // 🧥
            a2HandShaderM = a2SilM
            a2Fist(c, hl, false); a2Fist(c, hr, true)
            a2HandShaderM = null
            return
        }
        // una sola figura, un solo color
        a2Fill(c, a2Sil, Color.BLACK, a2SilSkin); a2Fill(c, a2Sil, Color.BLACK, a2SilShade); a2Fill(c, a2Sil, Color.BLACK, a2SilChest)
        a2Put(c, a2ShadowBmp, 60f, 300f, 255)   // (la sombra de la cabeza sobre el pecho)
        // volumen de los brazos: brillo suave del lado de la luz (dentro del brazo)
        for (pair in arrayOf(a2ArmFillL to a2ArmL, a2ArmFillR to a2ArmR)) {
            c.save(); c.clipPath(pair.first); c.translate(-8f, -6f)
            a2Stroke(c, pair.second, 10f, if (EMO_ARMS_SHOULDER) a2c(0x33FFF6B0) else a2c(0x4DFFF6B0), null, 3.5f); c.restore()
        }
        // la rayita de la axila hacia abajo (el borde del brazo que queda sobre la guata)
        if (EMO_ARMS_SHOULDER) {
            // (abierta arriba: empieza en la axila y baja hasta el puño)
            a2Stroke(c, a2CreaseL, 3f, a2c(0xCCD18A00)); a2Stroke(c, a2CreaseR, 3f, a2c(0xCCD18A00))
        } else {
            c.save(); c.clipPath(a2TorsoB3); c.clipRect(-200f, 418f, 600f, 700f)
            a2Stroke(c, a2ArmFillL, 3f, a2c(0xCCD18A00)); a2Stroke(c, a2ArmFillR, 3f, a2c(0xCCD18A00))
            c.restore()
        }
        // un solo borde por fuera
        a2Stroke(c, a2Sil, 4f, a2c(0xFFD18A00))
        a2HandShaderM = a2SilM
        a2Fist(c, hl, false); a2Fist(c, hr, true)
        a2HandShaderM = null
    }

    // 🧍➡️ Emo DE PERFIL (mirando hacia +x; quien lo llama lo da vuelta si mira al otro lado). Mismas medidas del
    //    cuerpo entero: la cabeza va aparte (centro 200,204), cintura ~535, tobillos 751, suelo 889.
    private val a2PrTorso: Path by lazy { A2Svg.path("M142 336 C118 382 110 462 120 556 L282 556 C294 500 300 440 288 396 C280 364 264 344 248 332 Z") }
    private val a2PrBelly: Path by lazy { A2Svg.path("M250 340 C270 360 284 382 290 410 C298 450 292 500 282 556 L262 556 C270 492 272 430 262 392 C256 370 248 354 240 344 Z") }
    private val a2PrBellyEdge: Path by lazy { A2Svg.path("M240 344 C248 354 256 370 262 392 C272 430 270 492 262 556") }
    private val a2PrPants = Path(); private val a2PrArm = Path(); private val a2PrArmFill = Path()
    /** 🌙 Las piernas del moonwalk (de perfil, mirando a +x): un pie PLANO se arrastra hacia atrás mientras el otro
     *  está EN PUNTAS (talón arriba); en cada golpe se turnan (el de puntas baja y se arrastra, el otro sube el talón
     *  y pasa adelante). Las piernas van con el cuerpo que se desliza (bx). */
    private val a2MoonLeg = Path(); private val a2MoonLegFill = Path()
    private fun a2MoonLegs(c: Canvas, bx: Float, by: Float) {
        fun sm(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        val ph = a2MoonPh
        // pie que se arrastra: baja el talón al empezar y va de +20 a -30 · pie en puntas: pasa de -30 a +20 subiendo el talón
        val slideX = 20f - 50f * ph; val slideA = 22f * (1f - sm(ph / 0.2f))
        val toeX = -30f + 50f * sm(ph / 0.3f); val toeA = 22f * sm(ph / 0.3f)
        // (el de adelante en la pantalla es la pierna «cercana»; se turnan según el golpe)
        val nearSlides = a2MoonS > 0f
        val hipY = 600f + by * 0.6f
        val hip = floatArrayOf(200f + bx, hipY)
        // 👖 la parte de arriba del pantalón (cadera), hasta donde se separan las piernas
        val pp = a2PrPants; pp.reset()
        pp.moveTo(122f + bx, 535f + by); pp.cubicTo(118f + bx, 580f + by, 132f + bx, 620f + by * 0.6f, 150f + bx, 640f + by * 0.6f)
        pp.lineTo(252f + bx, 640f + by * 0.6f); pp.cubicTo(272f + bx, 620f + by * 0.6f, 290f + bx, 580f + by, 282f + bx, 535f + by); pp.close()
        fun leg(ax0: Float, ang: Float, far: Boolean) {
            // el bototo gira en la punta (80,138); el tobillo queda donde lo deja el giro
            val px = ax0 + 80f; val py = 751f + 138f
            val r = Math.toRadians(ang.toDouble()); val cs = cos(r).toFloat(); val sn = sin(r).toFloat()
            val ankX = px + (-80f * cs + 138f * sn); val ankY = py + (-80f * sn - 138f * cs)
            a2MoonLeg.reset(); a2MoonLeg.moveTo(hip[0] + (if (far) -8f else 6f), hip[1])
            a2MoonLeg.quadTo((hip[0] + ankX) / 2f + 10f, (hip[1] + ankY) / 2f, ankX, ankY - 4f)
            a2S.strokeWidth = 74f; a2S.maskFilter = null; a2S.shader = null; a2S.color = Color.BLACK
            a2MoonLegFill.reset(); @Suppress("DEPRECATION") a2S.getFillPath(a2MoonLeg, a2MoonLegFill)
            a2F.color = Color.BLACK; a2F.shader = a2PantsFillB3; c.drawPath(a2MoonLegFill, a2F); a2F.shader = null
            if (far) a2Fill(c, a2MoonLegFill, a2c(0x40000000))
            // 👖 (entrega 775) EMO_MOON_ONE_PANTS: la pierna de adelante NO marca su borde dentro de la cadera (sigue de una)
            if (EMO_MOON_ONE_PANTS && !far) { c.save(); c.clipOutPath(pp); a2Stroke(c, a2MoonLegFill, 4f, a2c(0xFF12276B)); c.restore() }
            else a2Stroke(c, a2MoonLegFill, 4f, a2c(0xFF12276B))
            c.save(); c.rotate(ang, px, py); a2DrawBootB3(c, ax0, 751f, 1f)
            if (far) { c.translate(ax0, 751f); a2Fill(c, a2BootB3, a2c(0x66000000)) }
            c.restore()
        }
        // la pierna de atrás (más oscura) y después la de adelante
        val baseX = 160f + bx
        if (nearSlides) { leg(baseX + toeX, toeA, true); a2Fill(c, pp, Color.BLACK, a2PantsFillB3); leg(baseX + slideX, slideA, false) }
        else { leg(baseX + slideX, slideA, true); a2Fill(c, pp, Color.BLACK, a2PantsFillB3); leg(baseX + toeX, toeA, false) }
        if (EMO_MOON_ONE_PANTS) {
            // 👖 (20-dic-2026, entrega 775) sin la RAYA de abajo de la cadera (parecía una falda corta sobre el pantalón):
            //    el borde de la cadera se dibuja solo por los costados y arriba; la cadera y las piernas se ven como UN
            //    solo pantalón. false: con la raya, como en la 774.
            c.save(); c.clipOutRect(153f + bx, 635f + by * 0.6f, 249f + bx, 664f + by * 0.6f)
            a2Stroke(c, pp, 4f, a2c(0xFF12276B)); c.restore()
        } else a2Stroke(c, pp, 4f, a2c(0xFF12276B))
    }
    private val EMO_MOON_ONE_PANTS = true
    private val EMO_PROFILE_TEMPLE = true
    private val EMO_PROFILE_POCKET_FLIP = true
    private val EMO_BLACK_SHIRT = true
    private val EMO_BACK_ONCE = true   // 🔂 (entrega 779) de espaldas una sola vez por canción   // 🖤 (entrega 778) polera negra debajo de la chaqueta   // 👖 (entrega 777) bolsillo de lado como en tu dibujo   // 👓 (entrega 776) la patilla de los lentes de perfil
    /** ✨ (21-dic-2026, entrega 781) EMO_STYLE_3D: Emo más parecido a la imagen 3D: lentes negros gruesos con brillo,
     *  cejas negras, rubor más visible, chaqueta azul más clara y cuello alto acolchado. false: como en la 780. */
    private val EMO_STYLE_3D = true
    /** 👕 (21-dic-2026, entrega 782) EMO_SAME_CLOTHES: Emo de frente (conversando) con la MISMA ropa que cuando baila:
     *  chaqueta del mismo azul claro, polera negra (no amarilla) y el mismo cuello acolchado. false: como en la 781. */
    private val EMO_SAME_CLOTHES = true
    /** 🙂 (21-dic-2026, entrega 783) EMO_STAGE_SMALL_HEAD: bailando, la cabeza un poco más chica (STAGE_HEAD_K = 0,88:
     *  12 % más chica). false: del tamaño de antes. */
    private val EMO_STAGE_SMALL_HEAD = true
    private val STAGE_HEAD_K = 0.95f   // (entrega 787: 5 % más chica; 783–784: 0.88 · 785: 0.90 · 786: 0.92)
    /** 🙂 (21-dic-2026, entrega 784) EMO_FRONT_SMALL_HEAD: de frente (conversando) la cabeza también 12 % más chica
     *  (FRONT_HEAD_K = 0,88), achicada desde el mentón. false: de frente del tamaño de antes. */
    private val EMO_FRONT_SMALL_HEAD = true
    private val FRONT_HEAD_K = 0.95f   // (entrega 787: 5 % más chica; 784: 0.88 · 785: 0.90 · 786: 0.92)

    private fun a2DrawProfileB3(c: Canvas, bx: Float, by: Float, bounce: Float, moon: Boolean = false) {
        val navyLine = a2c(0xFF0A1235)
        // 👣 sombra en el suelo (más angosta: de lado)
        a2F.color = Color.BLACK; a2F.shader = a2FloorShadowB3
        c.save(); c.scale(0.55f, 1f, 200f, 884f); c.translate(bx * 0.5f, 0f); a2R.set(25f, 864f, 375f, 904f); c.drawOval(a2R, a2F); c.restore()
        a2F.shader = null
        if (moon && !(EMO_MJ_LEAN && a2LeanMove)) { a2MoonLegs(c, bx, by) } else {   // (🕴️ inclinándose: pies quietos)
        // 🥾 el bototo de atrás (un poquito corrido y más oscuro: se ve que son dos piernas)
        val step = 10f * (bounce - 0.5f)
        a2DrawBootB3(c, 176f + step, 751f, 1f)
        c.save(); c.translate(176f + step, 751f); a2Fill(c, a2BootB3, a2c(0x66000000)); c.restore()
        // 👖 el pantalón de lado (arriba sigue a la guata, abajo llega a los tobillos)
        val pp = a2PrPants; pp.reset()
        pp.moveTo(122f + bx, 535f + by)
        pp.cubicTo(116f + bx, 610f + by * 0.6f, 150f, 690f, 162f, 751f)
        pp.lineTo(238f - step * 0.5f, 751f)
        pp.cubicTo(250f, 690f, 290f + bx, 610f + by * 0.6f, 282f + bx, 535f + by)
        pp.close()
        a2F.color = Color.BLACK; a2F.shader = a2PantsFillB3; c.drawPath(pp, a2F); a2F.shader = null
        c.save(); c.clipPath(pp); c.translate(-8f, -5f); a2Stroke(c, pp, 9f, a2c(0x26FFFFFF), null, 3f); c.restore()
        a2Stroke(c, pp, 4f, a2c(0xFF12276B))
        // (la pierna de atrás: una costura suave)
        a2S.strokeWidth = 3f; a2S.color = a2c(0x9912276B); a2S.shader = null
        c.drawLine(196f + bx * 0.6f, 640f + by * 0.5f, 188f + step, 748f, a2S)
        // 🥾 el bototo de adelante, con la punta hacia donde mira
        a2DrawBootB3(c, 196f - step * 0.5f, 751f, 1f)
        }
        // 🧥 la guata de lado con la chaqueta (gordita, con volumen)
        c.save(); c.translate(bx, by)
        a2Fill(c, a2PrTorso, Color.BLACK, a2JacketFill)
        c.save(); c.clipPath(a2PrTorso)
        if (EMO_BLACK_SHIRT) a2Fill(c, a2PrBelly, a2c(0xFF16171D))         // 🖤 (entrega 778) de lado también: la polera negra
        else a2Fill(c, a2PrBelly, Color.BLACK, a2SkinB3)                  // un poquito de guata amarilla adelante
        a2Stroke(c, a2PrBellyEdge, 5f, navyLine)                          // el borde de la chaqueta abierta
        // volumen: sombra en la espalda y brillo de tela en el pecho
        a2F.color = Color.BLACK
        a2F.shader = LinearGradient(110f, 0f, 300f, 0f, intArrayOf(a2c(0x66000000), 0, 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(100f, 320f, 310f, 570f, a2F); a2F.shader = null
        a2F.color = Color.BLACK
        a2F.shader = RadialGradient(170f, 470f, 260f, intArrayOf(0, 0, a2c(0x40000000)), floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(100f, 320f, 310f, 570f, a2F); a2F.shader = null
        a2F.color = Color.BLACK; a2F.shader = a2JacketHeadShadow; a2R.set(110f, 322f, 300f, 382f); c.drawOval(a2R, a2F); a2F.shader = null
        c.restore()
        a2Stroke(c, a2PrTorso, 4f, navyLine)
        if (moon && EMO_PANTS_POCKETS) {   // 🌙👖 la mano ENTRA en el bolsillo: se ve la muñeca, el bolsillo tapa el resto
            a2PrArm.reset(); a2PrArm.moveTo(196f, 366f); a2PrArm.quadTo(194f, 450f, 208f, 528f)
            a2S.strokeWidth = 50f; a2S.maskFilter = null; a2S.shader = null; a2S.color = Color.BLACK
            a2PrArmFill.reset(); @Suppress("DEPRECATION") a2S.getFillPath(a2PrArm, a2PrArmFill)
            c.save(); c.translate(7f, 4f); a2Fill(c, a2PrArmFill, a2c(0x59000000)); c.restore()
            // ✊ la mano (bajando hacia el bolsillo)
            a2HandShaderM = a2SilM
            a2DrawHand2(c, a2FistStyle, 210f, 534f, 172f, 1.25f, false)
            a2HandShaderM = null
            a2Fill(c, a2PrArmFill, Color.BLACK, a2JacketFill)
            c.save(); c.clipPath(a2PrArmFill); c.translate(-8f, -6f); a2Stroke(c, a2PrArm, 12f, a2c(0x2EB0C4FF), null, 5f); c.restore()
            a2Stroke(c, a2PrArmFill, 4f, navyLine)
            c.restore()
            // 👖 el bolsillo: la tela de adelante del bolsillo tapa la mano (solo se ve hasta la muñeca)
            val pk = a2Pants2; pk.reset()
            if (EMO_PROFILE_POCKET_FLIP) {
                // 👖 (20-dic-2026, entrega 777) EMO_PROFILE_POCKET_FLIP: de lado, la abertura del bolsillo va como en tu
                //    dibujo: ARRIBA ADELANTE (en la pretina, hacia donde mira) y baja curvándose hacia ATRÁS («/» y no
                //    «\»). La tela de abajo/adelante de esa línea tapa la mano. false: al revés, como en la 776.
                pk.moveTo(184f + bx, 600f + by); pk.quadTo(234f + bx, 606f + by, 248f + bx, 540f + by)
                pk.lineTo(320f + bx, 540f + by); pk.lineTo(320f + bx, 700f); pk.lineTo(150f + bx, 700f); pk.lineTo(150f + bx, 600f + by); pk.close()
            } else {
            pk.moveTo(176f + bx, 540f + by); pk.quadTo(196f + bx, 586f + by, 246f + bx, 604f + by)
            pk.lineTo(320f + bx, 604f + by); pk.lineTo(320f + bx, 700f); pk.lineTo(150f + bx, 700f); pk.lineTo(150f + bx, 540f + by); pk.close()
            }
            c.save(); c.clipPath(a2PrPants); c.clipPath(pk)
            a2F.color = Color.BLACK; a2F.shader = a2PantsFillB3; c.drawPaint(a2F); a2F.shader = null
            c.restore()
            a2Pants3.reset()
            if (EMO_PROFILE_POCKET_FLIP) { a2Pants3.moveTo(184f + bx, 600f + by); a2Pants3.quadTo(234f + bx, 606f + by, 248f + bx, 540f + by) }
            else { a2Pants3.moveTo(176f + bx, 540f + by); a2Pants3.quadTo(196f + bx, 586f + by, 246f + bx, 604f + by) }
            c.save(); c.clipPath(a2PrPants)
            c.save(); c.translate(0f, 4f); a2Stroke(c, a2Pants3, 7f, a2c(0x40000000)); c.restore()   // (sombra adentro del bolsillo)
            a2Stroke(c, a2Pants3, 4f, a2c(0xFF12276B))                                             // (borde del bolsillo)
            c.restore()
            return
        }
        if (moon) {   // 🌙 la mano metida en el bolsillo: el brazo baja recto y la mano se esconde en el pantalón
            a2PrArm.reset(); a2PrArm.moveTo(196f, 366f); a2PrArm.quadTo(194f, 456f, 210f, 532f)
            a2S.strokeWidth = 50f; a2S.maskFilter = null; a2S.shader = null; a2S.color = Color.BLACK
            a2PrArmFill.reset(); @Suppress("DEPRECATION") a2S.getFillPath(a2PrArm, a2PrArmFill)
            c.save(); c.translate(7f, 4f); a2Fill(c, a2PrArmFill, a2c(0x59000000)); c.restore()
            a2Fill(c, a2PrArmFill, Color.BLACK, a2JacketFill)
            c.save(); c.clipPath(a2PrArmFill); c.translate(-8f, -6f); a2Stroke(c, a2PrArm, 12f, a2c(0x2EB0C4FF), null, 5f); c.restore()
            a2Stroke(c, a2PrArmFill, 4f, navyLine)
            // (el puño de la manga y el borde del bolsillo donde entra la mano)
            a2S.strokeWidth = 5f; a2S.color = navyLine; c.drawLine(186f, 536f, 234f, 532f, a2S)
            a2S.strokeWidth = 4f; a2S.color = a2c(0xFF12276B); c.drawLine(190f, 548f, 236f, 546f, a2S)
            c.restore()
            return
        }
        // 💪 el brazo del lado que se ve: parte del hombro, cuelga al costado y se mece con el baile
        val sw = 16f * (bounce - 0.5f)
        val sx = 196f; val sy = 366f
        val ex = 200f + sw * 0.6f; val ey = 456f
        val hx = 214f + sw * 1.4f; val hy = 548f
        a2PrArm.reset(); a2PrArm.moveTo(sx, sy); a2PrArm.quadTo(ex, ey, hx, hy)
        a2S.strokeWidth = 50f; a2S.maskFilter = null; a2S.shader = null; a2S.color = Color.BLACK
        a2PrArmFill.reset(); @Suppress("DEPRECATION") a2S.getFillPath(a2PrArm, a2PrArmFill)
        c.save(); c.translate(7f, 4f); a2Fill(c, a2PrArmFill, a2c(0x59000000)); c.restore()   // sombra del brazo sobre la guata
        a2Fill(c, a2PrArmFill, Color.BLACK, a2JacketFill)
        c.save(); c.clipPath(a2PrArmFill); c.translate(-8f, -6f); a2Stroke(c, a2PrArm, 12f, a2c(0x2EB0C4FF), null, 5f); c.restore()
        a2Stroke(c, a2PrArmFill, 4f, navyLine)
        // ✊ la mano
        val ang = Math.toDegrees(kotlin.math.atan2((hx - ex).toDouble(), (-(hy - ey)).toDouble())).toFloat()
        a2HandShaderM = a2SilM
        a2DrawHand2(c, a2FistStyle, hx, hy, ang, 1.25f, false)
        a2HandShaderM = null
        c.restore()
    }

    // ======================================================================
    // 💃🕺 (14-dic-2026) PASOS DE BAILE (Emo en el escenario, parte 2). Emo cambia de estilo cada 16 golpes y de paso
    //    cada 4 golpes, siempre al ritmo de la música (empieza por un estilo al azar en cada canción):
    //      • POP: deslizarse de lado (tipo «moonwalk» de lado), apuntar arriba con la mano en la cadera, patadita.
    //      • ZOMBI (tipo Halloween): brazos de zombi hacia adelante, garras con pasos de lado, sacudidas de hombros.
    //      • REGUETÓN: rebote marcado con puño, mano arriba saludando, pasos de lado con los puños.
    //      • K-POP: brazos marcados de un lado a otro, corazón arriba / brazos cruzados, ola con los brazos, saltitos.
    //    Todo pasa suave de un paso al otro. EMO_DANCE_MOVES = false: el baile simple de antes (mecerse y subir brazos).
    // ======================================================================
    private val EMO_DANCE_MOVES = true
    /** 🦵 (15-dic-2026) piernas con más energía (16 pie izq de lado · 17 pie der de lado) */
    private val EMO_LEGS_ENERGY = true
    /** 🍑 (15-dic-2026) SE DA VUELTA Y MUEVE EL POTITO: baila de frente ~4 s, se da vuelta (se ve de espaldas: la
     *  nuca, la espalda de la chaqueta y los bolsillos del pantalón), mueve el potito ~3 s y se da vuelta otra vez
     *  para quedar de frente. Se repite hasta que para la música. EMO_TURN_SHAKE = false: siempre de frente. */
    private val EMO_TURN_SHAKE = true
    private var a2Turn = 0f            // 0 = de frente · 1 = de espaldas
    private var a2BackView = false
    private var a2TurnSx = 1f
    /** 🔄 (15-dic-2026) VUELTA CON VOLUMEN (no de papel): la cabeza es una pelota, así que al girar NO se aplasta:
     *  la cara y los lentes se corren hacia el borde y se desvanecen (como si se fueran por el otro lado de la
     *  pelota), y el cuerpo solo se angosta hasta la mitad (tiene grosor). EMO_TURN_3D = false: como en la 685. */
    private val EMO_TURN_3D = true
    /** 🔄 (15-dic-2026) VUELTA 2.5D (todo el cuerpo con volumen, no de papel): el cuerpo es como un barril y casi no
     *  se angosta; lo de adelante de la chaqueta (abertura, solapas) se corre hacia el borde y se pierde, y por el otro
     *  lado aparece la espalda; una sombra recorre el cuerpo del lado que se aleja; las piernas se juntan y los
     *  bototos se ponen de perfil a la mitad del giro. EMO_TURN_25D = false: como en la 691. */
    private val EMO_TURN_25D = true
    /** 🔄 (16-dic-2026) EMO_REAL_TURN: SE DA VUELTA DE VERDAD (una vuelta completa, siempre hacia el mismo lado).
     *  La cara, las mejillas y los lentes NO se borran: giran con la pelota de la cabeza (se corren hacia el borde y
     *  se van poniendo de perfil, cada vez más angostos, hasta perderse por detrás). Al volver de frente sigue girando
     *  hacia el MISMO lado, así que la cara aparece por el otro borde (no vuelve por donde se fue, como un video al revés).
     *  Lo mismo el cuerpo: la abertura de la chaqueta, la costura de atrás, la sombra y los bototos de perfil siguen ese
     *  mismo giro. false: como en la 708. */
    private val EMO_REAL_TURN = true
    private var a2TurnDir = 1f   // +1 = ida (de frente → de espaldas) · −1 = vuelta (de espaldas → de frente)
    /** 🧍➡️ (16-dic-2026) EMO_PROFILE_TURN: A LA MITAD DE LA VUELTA SE VE DE PERFIL CON CUERPO (como tu dibujo): la
     *  cabeza redonda con la cara en el borde, la guata gordita de lado (con la chaqueta y un poquito de guata amarilla
     *  adelante), el brazo del lado que se ve colgando con su mano, el pantalón y el bototo con la punta hacia donde mira.
     *  Para que se alcance a ver, cada vuelta dura 0,7 s (antes 0,45 s) y se queda un ratito de perfil a la mitad.
     *  false: como en la 709 (sin perfil, vuelta de 0,45 s). */
    private val EMO_PROFILE_TURN = true
    private val TURN_MS = if (EMO_PROFILE_TURN) 700L else 450L
    private var a2TurnFront = 1f   // 1 = la cara se ve entera · 0 = no se ve (durante la vuelta)
    /** Avance de la vuelta (u de 0 a 1) → giro (0 = de frente, 0,5 = de perfil). Con perfil: se queda en 0,5 un rato. */
    private fun a2TurnCurve(u: Float): Float {
        if (!EMO_PROFILE_TURN) return u
        fun sm(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        return when { u < 0.3f -> 0.5f * sm(u / 0.3f); u < 0.7f -> 0.5f; else -> 0.5f + 0.5f * sm((u - 0.7f) / 0.3f) }
    }
    /** Cuánto se ve el perfil (0 = nada · 1 = todo): cerca de la mitad de la vuelta. */
    private fun a2ProfileW(): Float = if (EMO_PROFILE_TURN && a2DMovesOn && a2TurnS > 0.02f)
        ((0.42f - kotlin.math.abs(a2TurnC)) / 0.2f).coerceIn(0f, 1f) else 0f
    private val EMO_SLIM = true
    private val SLIM_SX = 0.66f   // (qué tan delgadito: 1 = ancho de antes)
    private var a2TurnS = 0f; private var a2TurnC = 1f
    private fun a2TurnOn() = EMO_TURN_25D && EMO_TURN_SHAKE && a2DMovesOn && a2TurnS > 0.02f
    /** La sombra que recorre el cuerpo al girar (del lado que se aleja). */
    private fun a2TurnShade(c: Canvas) {
        if (!a2TurnOn()) return
        val a = (0x78 * a2TurnS).toInt().coerceIn(0, 255)
        val dark = Color.argb(a, 0, 0, 0)
        val shFront = if (EMO_REAL_TURN && a2TurnDir < 0f) a2BackView else !a2BackView   // 🔄 (el lado que se aleja)
        val sh = if (shFront) LinearGradient(90f, 0f, 340f, 0f, intArrayOf(0, 0, dark), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
                 else LinearGradient(60f, 0f, 310f, 0f, intArrayOf(dark, 0, 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.save(); c.clipPath(a2Sil); a2F.color = Color.BLACK; a2F.shader = sh; c.drawRect(-200f, 200f, 600f, 700f, a2F); a2F.shader = null; c.restore()
    }
    // (pose: 0 bx · 1 by · 2 tilt · 3 hTilt · 4 gx (todo el cuerpo de lado) · 5 liftL · 6 liftR · 7 rodillas ·
    //  8..11 brazo izq (codo x,y · mano x,y) · 12..15 brazo der (en medidas del brazo izquierdo, se refleja))
    private val a2DT = FloatArray(21)   // la pose que pide el paso
    private val a2DC = FloatArray(21)   // la pose actual (suave)
    private val a2DP = FloatArray(21)   // la pose que se dibuja (con la entrada/salida del baile)
    private var a2DMovesOn = false
    private var a2DStartAt = 0L; private var a2DTempoStyle = -1
    /** 👅 la lengua afuera (0 a 1) */
    private var a2Tongue = 0f
    private var a2DBeat = 0; private var a2DPrevPh = 0f; private var a2DStyle0 = 0; private var a2DWasOn = false
    @Volatile var danceStyleName = ""   // (para el diagnóstico)
    // brazos (codo x, codo y, mano x, mano y), en medidas del brazo izquierdo; el hombro está en (118, 352)
    private val ARM_DOWN = floatArrayOf(24f, 392f, -4f, 566f)
    private val ARM_UP = floatArrayOf(-30f, 320f, -14f, 250f)
    private val ARM_OUT = floatArrayOf(-10f, 380f, -120f, 400f)
    private val ARM_OUTLOW = floatArrayOf(0f, 420f, -90f, 500f)
    private val ARM_FWD = floatArrayOf(40f, 430f, 95f, 455f)
    private val ARM_CLAW = floatArrayOf(-50f, 450f, -40f, 330f)
    private val ARM_HIP = floatArrayOf(-60f, 460f, 40f, 545f)
    private val ARM_POINT = floatArrayOf(-60f, 300f, -110f, 200f)
    private val ARM_PUMP = floatArrayOf(-40f, 470f, 0f, 385f)
    private val ARM_CROSS = floatArrayOf(60f, 440f, 250f, 420f)
    private val ARM_HEART = floatArrayOf(-60f, 180f, 170f, 35f)
    private val ARM_HEAD0 = floatArrayOf(-70f, 210f, 112f, 78f)   // 🙌 manos sobre la cabeza (hasta la 773)
    /** 🙌 (20-dic-2026, entrega 774) EMO_HEAD_ARMS_WIDE: con las manos sobre la cabeza, los brazos van MÁS ABIERTOS y no
     *  tan pegados a la cabeza: el codo más afuera y más abajo, y la mano apoyada en el costado de arriba de la cabeza
     *  (no encima del centro). false: como en la 773. */
    private val EMO_HEAD_ARMS_WIDE = true
    private val ARM_HEAD = if (EMO_HEAD_ARMS_WIDE) floatArrayOf(-100f, 225f, 70f, 100f) else ARM_HEAD0
    /** 🧟 (16-dic-2026) EMO_THRILLER_ARMS: el paso del zombi (el que guiña el ojo y saca la lengua) con los brazos
     *  como en tu foto: los codos abiertos hacia los lados a la altura del pecho y los antebrazos caídos, con las manos
     *  colgando como garras; un brazo sube y el otro baja con cada paso. Camina levantando un pie y después el otro
     *  (bien marcado, como caminando en su lugar). false: brazos hacia adelante, como en la 710. */
    private val EMO_THRILLER_ARMS = true
    private val ARM_THRILLER = floatArrayOf(-48f, 402f, -14f, 478f)
    /** 🧟 (20-dic-2026, entrega 770) EMO_THRILLER_HIGH: en el paso del zombi los brazos van MÁS ARRIBA: codos abiertos a la
     *  altura del pecho y las manos-garra subidas hasta la altura del CUELLO (no colgando a la cintura). Siguen subiendo
     *  y bajando un poco con cada paso. false: como en la 718. */
    private val EMO_THRILLER_HIGH = true
    private val ARM_THRILLER_HIGH = floatArrayOf(-55f, 388f, 5f, 352f)
    /** 👁️ (entrega 770) EMO_PROFILE_ONE_EYE · ✋ EMO_LATE_HAND_FIX (ver más abajo, donde se dibujan). */
    private val EMO_PROFILE_ONE_EYE = true
    private val EMO_LATE_HAND_FIX = false   // (entrega 774: lo reemplaza EMO_LATE_HAND_FIX2)
    // 🕺 brazos de Michael Jackson
    private val ARM_HAT = floatArrayOf(-62f, 250f, 64f, 118f)       // la mano en el sombrero (al lado de arriba de la cabeza)
    private val ARM_DOWNOUT = floatArrayOf(4f, 440f, -70f, 548f)    // estirado hacia abajo y afuera
    private val ARM_BELT = floatArrayOf(-40f, 470f, 178f, 532f)     // 🧤 (entrega 789) la mano al centro del cinturón, el codo afuera
    private val ARM_BENT = floatArrayOf(-34f, 470f, 34f, 470f)      // doblado al costado, el puño adelante (moonwalk)
    private val ARM_FIST_FWD = floatArrayOf(-30f, 430f, 40f, 400f)  // puño adelante a la altura del pecho (Beat It)
    /** 🌙 (16-dic-2026) EMO_MOONWALK: el MOONWALK DE VERDAD (estilo Michael Jackson): se pone de perfil con las MANOS EN
     *  LOS BOLSILLOS y se desliza hacia ATRÁS como patinando: un pie plano se arrastra hacia atrás mientras el otro
     *  queda en puntas (talón arriba), y se turnan en cada golpe. Cruza el escenario hacia atrás, se pone un instante
     *  de frente y vuelve hacia el otro lado (otra vez hacia atrás). Mientras lo hace no se da vuelta de espaldas.
     *  false: el moonwalk de lado de frente, como en la 713. */
    private val EMO_MOONWALK = true
    /** 🧟🕺 (16-dic-2026) EMO_ZOMBIE_MJ: con THRILLER (estilo zombi), entre un zombi y el siguiente también hace los
     *  pasos de Michael Jackson (Billie Jean, moonwalk, Beat It y la pose en puntas), además de las garras, las
     *  sacudidas y los otros pasos de siempre. false: con Thriller solo pasos de zombi y los de siempre (715). */
    private val EMO_ZOMBIE_MJ = true
    /** 🕺 (16-dic-2026) EMO_POP_MJ: el micrófono casi nunca entiende la letra en inglés, así que el POP (el estilo que
     *  elige por el ritmo) también rota los pasos de Michael Jackson (Billie Jean, moonwalk, Beat It, la pose en puntas)
     *  y el zombi de Thriller (con guiño y lengua). Así se ven aunque no entienda la letra. false: pop como en la 716. */
    private val EMO_POP_MJ = true
    /** 🕺 (16-dic-2026) EMO_KPOP_MJ: lo mismo en el K-POP, porque por el ritmo las canciones de Michael Jackson
     *  (Thriller ~118, Billie Jean ~117, Smooth Criminal ~118, Beat It ~139 por minuto) caen en el rango del k-pop
     *  (115-140). false: k-pop como en la 717. */
    private val EMO_KPOP_MJ = true
    /** 🕺⭐ (entrega 772) EMO_MJ_PRIMARY: los pasos de Michael Jackson como pasos principales (ver a2DanceStep). */
    private val EMO_MJ_PRIMARY = true
    /** 🕺🔒 (20-dic-2026, entrega 773) EMO_MJ_NO_TURN: durante CUALQUIER paso de Michael Jackson (Billie Jean, Beat It,
     *  la pose en puntas, igual que el moonwalk) Emo NO se da vuelta de espaldas: se queda de frente los 4,5 a 5 s del
     *  paso, así se ve completo. La vuelta de espaldas viene en los otros pasos. false: como en la 772. */
    private val EMO_MJ_NO_TURN = true
    @Volatile private var a2MjStep = false
    /** ✋ (entrega 774) EMO_LATE_HAND_FIX2 (reemplaza al arreglo de la 770, que se deja apagado) */
    private val EMO_LATE_HAND_FIX2 = true
    private var a2LateSx = 1f
    /** 👖 (16-dic-2026) EMO_PANTS_POCKETS: el pantalón tiene BOLSILLOS adelante (la abertura curva a cada lado de la
     *  cadera) y en el moonwalk la mano ENTRA en el bolsillo: se ve la muñeca y el borde del bolsillo tapa el resto de
     *  la mano. false: sin bolsillos, como en la 714. */
    private val EMO_PANTS_POCKETS = true
    private val ARM_POCKET = floatArrayOf(30f, 430f, 44f, 540f)     // (de frente, por si acaso: mano en el bolsillo)
    private var a2MoonWant = 0f; private var a2MoonDirT = 1f; private var a2MoonDir = 1f; private var a2MoonW = 0f
    private var a2MoonPh = 0f; private var a2MoonS = 1f; private var a2TurnHold = 0L; private var a2MoonMove = false
    /** 🕴️ (21-dic-2026, entrega 788) EMO_MJ_LEAN: 5.º paso de Michael Jackson, la inclinación de «Smooth Criminal»:
     *  de perfil, con las manos en los bolsillos, TODO Emo (pies, cuerpo y cabeza) se inclina recto hacia adelante
     *  hasta MJ_LEAN_DEG (45°) desde los talones, que quedan anclados en la tarima; se queda un momento y vuelve.
     *  Al empezar se corre un poco hacia atrás para que la cabeza no se salga de la pantalla. Sale en el POP y el K-POP,
     *  por turnos con los otros 4 pasos de Michael Jackson. false: como en la 787 (4 pasos). */
    private val EMO_MJ_LEAN = true
    private val MJ_LEAN_DEG = 45f
    /** 🧤 (21-dic-2026, entrega 789) EMO_MJ_BELT: 6.º paso de Michael Jackson (tu foto): de frente, una mano al centro del
     *  cinturón con el codo afuera, el otro brazo estirado abajo y afuera, la rodilla doblada hacia adentro y en puntas.
     *  Sale en el POP y el K-POP, por turnos con los otros. false: como en la 788. */
    private val EMO_MJ_BELT = true
    private var a2LeanMove = false; private var a2LeanT = 0f; private var a2LeanK = 0f; private var a2LeanBack = 0f
    /** 🙌 (15-dic-2026) MANOS EN LA CINTURA → MANOS EN LA CABEZA, moviendo la cadera (de frente) o el potito (de
     *  espaldas). De frente es un paso más que aparece entre los otros; de espaldas: la primera mitad con las manos en
     *  la cintura y la segunda con las manos en la cabeza. Las manos sobre la cabeza se dibujan ENCIMA de la cabeza.
     *  EMO_HIPS_MOVE = false: como en la 685. */
    private val EMO_HIPS_MOVE = true
    private val MV_HIPS = 9
    /** 🫡 (15-dic-2026) UNA MANO EN LA CABEZA Y EL OTRO BRAZO ESTIRADO, mirando siempre el brazo estirado; cada
     *  ~2 s cambia de lado (la mano estirada pasa a la cabeza y la otra se estira). Es un paso más entre los otros.
     *  EMO_REACH_MOVE = false: sin este paso. (pose 18 = hacia dónde mira la cara: -1 izquierda · 1 derecha) */
    private val EMO_REACH_MOVE = true
    private val MV_REACH = 10
    /** 😏 (15-dic-2026) DE LADO, MIRÁNDOTE, CON LOS BRAZOS CRUZADOS Y DICIENDO «SÍ, SÍ, SÍ» con la cabeza (una vez por
     *  golpe). El cuerpo se pone de lado (más angosto) y la cara te mira. Es un paso más entre los otros.
     *  EMO_SIDE_NOD = false: sin este paso. (pose 19 = cuánto de lado (0 a 1) · 20 = cabeceo) */
    private val EMO_SIDE_NOD = true
    private val MV_SIDE = 11
    /** 🏋️ (15-dic-2026) ese mismo paso, AGACHADO y rebotando (rodillas dobladas y abiertas). false: de pie (687). */
    private val EMO_REACH_CROUCH = true
    private val ARM_REACH = floatArrayOf(-20f, 360f, -130f, 330f)
    private var a2LateL: FloatArray? = null; private var a2LateR: FloatArray? = null
    /** Dibuja el puño; si está sobre la cabeza, lo deja para después (encima de la cabeza). */
    private fun a2Fist(c: Canvas, h: FloatArray, mirror: Boolean) {
        if (EMO_HIPS_MOVE && a2DMovesOn && h[1] < 230f) { if (mirror) a2LateR = h else a2LateL = h; return }
        if (a2ClawNow()) { a2DrawClaw(c, h, mirror); return }   // 🧟 (entrega 771) mano de zombi con los dedos
        a2DrawHand2(c, a2FistStyle, h[0], h[1], h[2], 1.25f, mirror)
    }

    /** 🧟✋ (20-dic-2026, entrega 771) EMO_ZOMBIE_OPEN_HANDS: en el paso del zombi las manos NO van en puño: van ABIERTAS
     *  mostrando los dedos, colgando hacia abajo desde la muñeca, con los dedos un poco separados (como garras, igual que
     *  en tu foto). Se usa la misma mano abierta del saludo, dada vuelta. false: puños cerrados, como en la 770. */
    private val EMO_ZOMBIE_OPEN_HANDS = true
    @Volatile private var a2ClawAt = 0L
    private fun a2ClawNow() = EMO_ZOMBIE_OPEN_HANDS && a2DMovesOn && android.os.SystemClock.uptimeMillis() - a2ClawAt < 900L
    private fun a2DrawClaw(c: Canvas, h: FloatArray, mirror: Boolean) {
        // (dedos hacia abajo y un poquito hacia afuera; la muñeca queda donde iba el puño)
        val rot = 180f + (if (mirror) -14f else 14f)
        a2DrawHand2(c, a2OpenStyle, h[0], h[1] - 6f, rot, 1.1f, mirror)
    }

    private fun a2Arm(o: Int, a: FloatArray, dx: Float = 0f, dy: Float = 0f) {
        a2DT[o] = a[0]; a2DT[o + 1] = a[1]; a2DT[o + 2] = a[2] + dx; a2DT[o + 3] = a[3] + dy
    }

    /** Calcula el paso de baile de este momento (b = golpe, ph = 0..1 dentro del golpe). */
    private fun a2DanceTarget(b: Int, ph: Float, style: Int, mv: Int) {
        val T = a2DT
        for (i in 0 until 8) T[i] = 0f
        T[16] = 0f; T[17] = 0f; T[18] = 0f; T[19] = 0f; T[20] = 0f
        a2MoonWant = 0f; a2MoonMove = false
        a2LeanMove = false; a2LeanT = 0f   // 🕴️ (entrega 788)
        a2Arm(8, ARM_DOWN); a2Arm(12, ARM_DOWN)
        val pi = PI.toFloat()
        val bc = b + ph
        val s = if (b % 2 == 0) 1f else -1f
        val s2 = if ((b / 2) % 2 == 0) 1f else -1f
        val hit = exp(-ph * 5f)
        val bounce = 0.5f + 0.5f * cos(ph * 2f * pi)
        val up = sin(ph * pi)
        // 🦵 (15-dic-2026) EMO_LEGS_ENERGY: piernas con más energía y pasos distintos (patadas, pasos de lado, tijeras,
        //    golpes de talón, rodillas). false: las piernas suaves de la 682/683.
        val E = EMO_LEGS_ENERGY
        if (mv == MV_SIDE) {   // 😏 de lado, brazos cruzados, mirándote y diciendo que sí
            a2Arm(8, ARM_CROSS); a2Arm(12, ARM_CROSS)
            val sd = if ((b / 8) % 2 == 0) 1f else -1f   // (cada ~4 s se pone del otro lado)
            T[19] = 1f; T[20] = sin(2f * pi * ph)
            T[18] = 0.25f * sd; T[0] = 6f * sd; T[3] = 4f * sd; T[1] = 4f * bounce; T[7] = 4f
            return
        }
        if (mv == MV_REACH) {   // 🫡 una mano en la cabeza, el otro brazo estirado, mirándolo
            val leftOut = (b / 4) % 2 == 0
            if (leftOut) { a2Arm(8, ARM_REACH, dy = -8f * hit); a2Arm(12, ARM_HEAD); T[18] = -1f }
            else { a2Arm(12, ARM_REACH, dy = -8f * hit); a2Arm(8, ARM_HEAD); T[18] = 1f }
            val side = if (leftOut) -1f else 1f
            T[3] = 8f * side; T[2] = 4f * side; T[0] = 8f * side; T[1] = 8f * bounce; T[7] = 8f
            if (EMO_REACH_CROUCH) {   // 🏋️ agachado, con las piernas abiertas, rebotando en cada golpe
                T[1] = 26f + 12f * bounce; T[7] = 22f; T[16] = -12f; T[17] = 12f
            } else if (s > 0f) T[5] = 10f * up else T[6] = 10f * up
            return
        }
        if (mv == MV_HIPS) {   // 🙌 manos en la cintura moviendo la cadera, después manos en la cabeza
            val onHead = (b / 2) % 2 == 1
            if (onHead) { a2Arm(8, ARM_HEAD); a2Arm(12, ARM_HEAD) } else { a2Arm(8, ARM_HIP); a2Arm(12, ARM_HIP) }
            T[0] = 16f * sin(2f * pi * ph); T[2] = 4f * sin(2f * pi * ph); T[1] = 6f * bounce; T[7] = 10f
            if (sin(2f * pi * ph) > 0f) T[6] = 8f * up else T[5] = 8f * up
            return
        }
        when (style) {
            0 -> { danceStyleName = "pop"
                when (mv) {
                    0 -> {   // deslizarse de lado: un pie se desliza y el otro levanta el talón (tijera)
                        T[4] = 40f * sin(2f * pi * bc / 8f); T[2] = -6f * cos(2f * pi * bc / 8f); T[1] = 4f * bounce
                        if (s > 0f) T[5] = (if (E) 26f else 16f) * up else T[6] = (if (E) 26f else 16f) * up
                        if (E) { T[16] = -16f * sin(pi * bc); T[17] = 16f * sin(pi * bc); T[1] = 10f * bounce; T[7] = 6f }
                        a2Arm(8, ARM_OUTLOW, dy = 30f); a2Arm(12, ARM_OUTLOW, dy = 30f)
                    }
                    1 -> {   // apuntar arriba con la otra mano en la cadera (y golpe de rodilla)
                        if (s2 > 0f) { a2Arm(12, ARM_POINT); a2Arm(8, ARM_HIP) } else { a2Arm(8, ARM_POINT); a2Arm(12, ARM_HIP) }
                        T[2] = 6f * s2; T[3] = 10f * s2; T[1] = 8f * hit; T[7] = 6f
                        if (E) { if (s2 > 0f) { T[6] = 30f * hit; T[17] = 14f * hit } else { T[5] = 30f * hit; T[16] = -14f * hit }; T[7] = 12f }
                    }
                    else -> {   // patada de lado con los brazos abiertos
                        if (s > 0f) T[6] = (if (E) 44f else 26f) * hit else T[5] = (if (E) 44f else 26f) * hit
                        if (E) { if (s > 0f) T[17] = 34f * hit else T[16] = -34f * hit; T[2] = -6f * s * hit }
                        a2Arm(8, ARM_OUT, dy = -15f * hit); a2Arm(12, ARM_OUT, dy = -15f * hit)
                        T[1] = (if (E) 12f else 6f) * bounce; T[3] = -6f * s
                    }
                }
            }
            1 -> { danceStyleName = "zombi"
                when (mv) {
                    0 -> {   // brazos de zombi hacia adelante, caminando y arrastrando los pies
                        if (EMO_THRILLER_ARMS) {   // 🧟 codos abiertos, manos colgando como garras (sube uno, baja el otro)
                            val sw = 12f * sin(pi * bc)
                            val ta = if (EMO_THRILLER_HIGH) ARM_THRILLER_HIGH else ARM_THRILLER   // 🧟 (entrega 770) a la altura del cuello
                            a2ClawAt = android.os.SystemClock.uptimeMillis()   // 🧟✋ (entrega 771) manos abiertas con los dedos
                            a2Arm(8, ta, dx = -sw * 0.5f, dy = -sw); a2Arm(12, ta, dx = sw * 0.5f, dy = sw)
                        } else {
                        a2Arm(8, ARM_FWD, dy = 10f * sin(pi * bc)); a2Arm(12, ARM_FWD, dy = -10f * sin(pi * bc))
                        }
                        T[3] = 14f * s2; T[2] = 5f * s; T[0] = 12f * s; T[1] = 5f * bounce
                        // 🧟 (14-dic-2026) camina como zombi: levanta bien un pie y el otro, arrastrándolos
                        val lift = if (E) 30f else if (AvatarDance.DANCE_BY_SONG) 18f else 10f
                        if (s > 0f) T[5] = lift * up else T[6] = lift * up
                        if (AvatarDance.DANCE_BY_SONG) T[4] = 10f * sin(pi * bc / 2f)
                        if (E) { T[16] = -10f * sin(pi * bc); T[17] = -10f * sin(pi * bc); T[1] = 9f * bounce; T[7] = 8f }
                        if (EMO_THRILLER_ARMS) {   // 🚶 un pie arriba, después el otro (caminando en su lugar, sin arrastrar)
                            T[5] = 0f; T[6] = 0f; T[16] = 0f; T[17] = 0f
                            if (s > 0f) T[5] = 38f * up else T[6] = 38f * up
                            T[0] = 8f * s; T[2] = 4f * s; T[1] = 8f * up; T[7] = 10f
                        }
                    }
                    1 -> {   // garras y pasos de lado (un pie sale, el otro lo sigue)
                        a2Arm(8, ARM_CLAW); a2Arm(12, ARM_CLAW)
                        T[4] = 28f * s2; T[3] = -10f * s2; T[1] = 10f * hit
                        if (s2 > 0f) T[6] = (if (E) 28f else 14f) * hit else T[5] = (if (E) 28f else 14f) * hit
                        if (E) { if (s2 > 0f) T[17] = 26f * hit else T[16] = -26f * hit; T[7] = 10f }
                    }
                    else -> {   // sacudidas de hombros y cabeza, con las rodillas
                        T[2] = 9f * s * hit; T[3] = 16f * s * hit; T[1] = 6f * hit
                        if (E) { T[1] = 14f * hit; T[7] = 16f * hit; if (s > 0f) T[5] = 16f * hit else T[6] = 16f * hit }
                        a2Arm(8, ARM_DOWN, dx = -10f); a2Arm(12, ARM_DOWN, dx = -10f)
                    }
                }
            }
            2 -> { danceStyleName = "reguetón"
                when (mv) {
                    0 -> {   // rebote marcado con el puño (rodillas dobladas, un pie marca)
                        T[1] = (if (E) 22f else 16f) * bounce; T[0] = 18f * sin(pi * bc); T[2] = 5f * s; T[7] = if (E) 14f * bounce + 4f else 6f
                        if (E) { if (s > 0f) { T[5] = 16f * hit; T[16] = -12f * hit } else { T[6] = 16f * hit; T[17] = 12f * hit } }
                        if (s > 0f) { a2Arm(8, ARM_PUMP, dy = -10f * hit); a2Arm(12, ARM_OUTLOW) } else { a2Arm(12, ARM_PUMP, dy = -10f * hit); a2Arm(8, ARM_OUTLOW) }
                    }
                    1 -> {   // una mano arriba saludando, la otra en la cadera (paso y toque)
                        a2Arm(12, ARM_UP, dx = 28f * sin(2f * pi * ph)); a2Arm(8, ARM_HIP)
                        T[1] = 12f * bounce; T[0] = 10f * sin(pi * bc); T[7] = 4f
                        if (E) { T[4] = 14f * s; if (s > 0f) { T[6] = 22f * up; T[17] = 18f * up } else { T[5] = 22f * up; T[16] = -18f * up } }
                    }
                    else -> {   // pasos de lado con los dos puños
                        a2Arm(8, ARM_PUMP, dy = -8f * hit); a2Arm(12, ARM_PUMP, dy = -8f * hit)
                        T[4] = 20f * s2; T[1] = 10f * bounce
                        if (s2 > 0f) T[5] = (if (E) 26f else 14f) * hit else T[6] = (if (E) 26f else 14f) * hit
                        if (E) { T[7] = 12f; if (s2 > 0f) T[16] = -20f * hit else T[17] = 20f * hit }
                    }
                }
            }
            4 -> { danceStyleName = "michael jackson"
                when (mv) {
                    0 -> {   // 🎩 Billie Jean: una mano al sombrero, la otra estirada abajo, rodilla adentro y en puntas
                        val sd = if ((b / 4) % 2 == 0) 1f else -1f   // (cada 4 golpes cambia de lado)
                        if (sd > 0f) { a2Arm(12, ARM_HAT, dy = -6f * hit); a2Arm(8, ARM_DOWNOUT) }
                        else { a2Arm(8, ARM_HAT, dy = -6f * hit); a2Arm(12, ARM_DOWNOUT) }
                        val kick = if (s > 0f) hit else 0f   // (la rodilla sube hacia adentro en un golpe, en el otro se para en puntas)
                        if (sd > 0f) { T[6] = 34f * kick; T[17] = -22f * kick } else { T[5] = 34f * kick; T[16] = 22f * kick }
                        T[1] = if (s > 0f) 6f * bounce else -12f * hit   // (en puntas: sube)
                        T[3] = -8f * sd; T[2] = 3f * sd; T[7] = 4f
                    }
                    1 -> if (EMO_MOONWALK) {   // 🌙 el moonwalk de verdad (de perfil, manos en los bolsillos)
                        val q = (bc / 16f) % 1f
                        val tri = if (q < 0.5f) 4f * q - 1f else 3f - 4f * q   // (-1 → 1 → -1)
                        T[4] = -55f * tri                                      // (se desliza hacia atrás)
                        a2MoonDirT = if (q < 0.5f) 1f else -1f                 // (mira al lado contrario de donde va)
                        a2MoonWant = if (kotlin.math.abs(tri) > 0.88f) 0f else 1f   // (en la orilla se pone un instante de frente)
                        a2MoonPh = ph; a2MoonS = s; a2MoonMove = true
                        a2Arm(8, ARM_POCKET); a2Arm(12, ARM_POCKET)
                        T[1] = 3f * bounce; T[7] = 2f
                    } else {   // 🌙 moonwalk de lado: se desliza mientras levanta un talón y después el otro
                        T[4] = 46f * sin(2f * pi * bc / 8f)
                        val half = sin(2f * pi * bc) > 0f
                        if (half) { T[5] = 16f; T[16] = -6f } else { T[6] = 16f; T[17] = 6f }
                        a2Arm(8, ARM_BENT, dy = 6f * sin(2f * pi * bc)); a2Arm(12, ARM_BENT, dy = -6f * sin(2f * pi * bc))
                        T[2] = -4f * cos(2f * pi * bc / 8f); T[1] = 4f; T[7] = 6f
                    }
                    2 -> {   // 👊 Beat It: puños adelante que golpean al ritmo, hombros y cabeza marcados, rodillas
                        if (s > 0f) { a2Arm(8, ARM_FIST_FWD, dy = -12f * hit); a2Arm(12, ARM_DOWN, dx = -8f) }
                        else { a2Arm(12, ARM_FIST_FWD, dy = -12f * hit); a2Arm(8, ARM_DOWN, dx = -8f) }
                        T[3] = 10f * s * hit; T[2] = 5f * s * hit; T[0] = 10f * s; T[1] = 12f * hit; T[7] = 12f * hit
                        if (E) { if (s > 0f) { T[16] = -18f * hit } else { T[17] = 18f * hit } }
                    }
                    4 -> {   // 🕴️ (entrega 788) Smooth Criminal: de perfil, manos en los bolsillos, se inclina RECTO hacia adelante
                        //    hasta 45° con los pies anclados en la tarima, se queda y vuelve a subir (cada 8 golpes)
                        val q = (bc / 8f) % 1f
                        fun smL(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
                        a2LeanT = if (q < 0.12f) 0f else if (q < 0.42f) smL((q - 0.12f) / 0.30f)
                            else if (q < 0.72f) 1f else if (q < 0.92f) 1f - smL((q - 0.72f) / 0.20f) else 0f
                        a2MoonDirT = 1f; a2MoonWant = 1f; a2LeanMove = true
                        a2Arm(8, ARM_POCKET); a2Arm(12, ARM_POCKET)
                    }
                    5 -> {   // 🧤 (entrega 789) la pose con la mano en el cinturón: una mano al centro de la cintura, el otro
                        //    brazo estirado abajo y afuera, la rodilla doblada hacia adentro y en puntas (cambia de lado cada 4 golpes)
                        val sd = if ((b / 4) % 2 == 0) 1f else -1f
                        if (sd > 0f) { a2Arm(12, ARM_BELT, dy = -4f * hit); a2Arm(8, ARM_DOWNOUT, dx = -10f) }
                        else { a2Arm(8, ARM_BELT, dy = -4f * hit); a2Arm(12, ARM_DOWNOUT, dx = -10f) }
                        if (sd > 0f) { T[6] = 28f + 8f * hit; T[17] = -20f } else { T[5] = 28f + 8f * hit; T[16] = 20f }
                        T[1] = -10f * (1f - 0.5f * hit); T[3] = -6f * sd; T[2] = 2f * sd; T[7] = 4f
                    }
                    else -> {   // ⭐ la pose en puntas: un brazo apunta arriba, el otro abajo; sube en puntas y se queda
                        val sd = if ((b / 2) % 2 == 0) 1f else -1f
                        if (sd > 0f) { a2Arm(12, ARM_POINT); a2Arm(8, ARM_DOWNOUT) } else { a2Arm(8, ARM_POINT); a2Arm(12, ARM_DOWNOUT) }
                        T[1] = -16f * (1f - 0.4f * hit); T[16] = -10f; T[17] = 10f
                        T[3] = 10f * sd; T[2] = 4f * sd
                    }
                }
            }
            else -> { danceStyleName = "k-pop"
                when (mv) {
                    0 -> {   // brazos marcados de un lado al otro (paso de lado con toque)
                        if (s > 0f) { a2Arm(8, ARM_OUT); a2Arm(12, ARM_DOWN) } else { a2Arm(12, ARM_OUT); a2Arm(8, ARM_DOWN) }
                        T[3] = 12f * s; T[1] = 6f * hit; T[0] = 8f * s
                        if (E) { T[4] = 16f * s; if (s > 0f) { T[6] = 24f * up; T[17] = 22f * up } else { T[5] = 24f * up; T[16] = -22f * up }; T[1] = 10f * hit }
                    }
                    1 -> {   // corazón arriba / brazos cruzados (rebote de rodillas)
                        if (s2 > 0f) { a2Arm(8, ARM_HEART); a2Arm(12, ARM_HEART) } else { a2Arm(8, ARM_CROSS); a2Arm(12, ARM_CROSS) }
                        T[0] = 12f * sin(pi * bc / 2f); T[1] = 6f * bounce
                        if (E) { T[1] = 14f * bounce; T[7] = 12f * bounce; if (s > 0f) T[5] = 14f * up else T[6] = 14f * up }
                    }
                    2 -> {   // ola con los brazos (tijera con los pies)
                        a2Arm(8, ARM_OUT, dy = 40f * sin(pi * bc)); a2Arm(12, ARM_OUT, dy = -40f * sin(pi * bc))
                        T[2] = 4f * sin(pi * bc); T[1] = 5f * bounce
                        if (s > 0f) T[5] = (if (E) 24f else 8f) * up else T[6] = (if (E) 24f else 8f) * up
                        if (E) { T[16] = -18f * sin(pi * bc); T[17] = -18f * sin(pi * bc); T[1] = 10f * bounce }
                    }
                    else -> {   // saltitos (abre y cierra las piernas)
                        if (s2 > 0f) {
                            T[1] = (if (E) -32f else -24f) * up; T[5] = (if (E) 28f else 18f) * up; T[6] = (if (E) 28f else 18f) * up
                            a2Arm(8, ARM_UP); a2Arm(12, ARM_UP)
                            if (E) { T[16] = -16f * up; T[17] = 16f * up }
                        } else { T[1] = 8f * bounce; a2Arm(8, ARM_OUT); a2Arm(12, ARM_OUT); if (E) T[7] = 12f * bounce }
                    }
                }
            }
        }
    }

    /** Avanza el baile un cuadro: cuenta los golpes, pide el paso y lo sigue suave. amp = cuánto baila (0 a 1). */
    private fun a2DanceStep(ph: Float, dt: Float, amp: Float, now: Long) {
        if (amp <= 0.01f) { a2DWasOn = false; a2DMovesOn = false; a2Tongue = 0f; a2Turn = 0f; a2MoonW = 0f; a2MoonWant = 0f; a2LeanK = 0f; a2LeanBack = 0f; a2LeanMove = false; return }
        if (!a2DWasOn) {   // canción nueva: empieza por un estilo al azar
            a2DWasOn = true; a2DBeat = 0; a2DPrevPh = ph; a2DStyle0 = rnd.nextInt(4); a2DStartAt = now; a2DTempoStyle = -1; a2TurnHold = 0L
            for (i in 0 until 8) a2DC[i] = 0f
            a2DC[16] = 0f; a2DC[17] = 0f; a2DC[18] = 0f; a2DC[19] = 0f; a2DC[20] = 0f
            for (i in 0 until 4) { a2DC[8 + i] = ARM_DOWN[i]; a2DC[12 + i] = ARM_DOWN[i] }
        }
        if (ph < a2DPrevPh - 0.5f) a2DBeat++   // (empezó otro golpe)
        a2DPrevPh = ph
        val b = a2DBeat
        var style: Int; var mv: Int
        if (AvatarDance.DANCE_BY_SONG) {
            // 🎧 el estilo de ESTA canción (por la letra; si no, por el ritmo)
            if (AvatarDance.songStyle >= 0) style = AvatarDance.songStyle
            else {
                if (a2DTempoStyle < 0 && b >= 6) {
                    val bpm = 60000f / AvatarDance.periodMs.coerceAtLeast(1L)
                    a2DTempoStyle = when { bpm in 85f..105f -> 2; bpm in 115f..140f -> 3; else -> 0 }
                    AvatarDance.ev("🎧 estilo " + AvatarDance.styleName(a2DTempoStyle) + " (por el ritmo: ~" + bpm.toInt() + " por minuto)")
                }
                style = if (a2DTempoStyle >= 0) a2DTempoStyle else 0
            }
            // ⏱️ su paso típico ~4,5 s, después otro paso ~5 s, y vuelve al típico
            val el = now - a2DStartAt
            val nMoves = if (style == 3 || style == 4) 4 else 3
            // 🕺⭐ (20-dic-2026, entrega 772) EMO_MJ_PRIMARY: los 4 pasos de Michael Jackson (Billie Jean, moonwalk, Beat It y
            //    la pose en puntas) pasan a ser los PRINCIPALES, por turnos, para que salgan TODOS seguido:
            //    • pop y k-pop: el paso principal de cada vuelta (4,5 s) es un paso de MJ, y la mitad de los otros también;
            //    • Thriller (zombi): el zombi sigue de principal, y uno de cada dos «otros pasos» es de MJ.
            //    Antes cada paso de MJ salía una vez cada ~1,5 minutos (casi solo se veían el zombi y el moonwalk).
            //    false: como en la 771.
            val mjOn = EMO_MJ_PRIMARY && ((EMO_ZOMBIE_MJ && style == 1) || (EMO_POP_MJ && style == 0) || (EMO_KPOP_MJ && style == 3))
            val slot = (el / 9500L).toInt()
            // 🕴️ (entrega 788) EMO_MJ_LEAN: en el pop y el k-pop son 5 pasos de MJ (+ la inclinación de Smooth Criminal)
            // 🧤 (entrega 789) EMO_MJ_BELT: y la pose con la mano en el cinturón (6.º paso)
            val mjList = intArrayOf(100, 101, 102, 103).toMutableList()
            if (EMO_MJ_LEAN && style != 1) mjList.add(104)
            if (EMO_MJ_BELT && style != 1) mjList.add(105)
            val nMj = mjList.size
            mv = if (mjOn) {
                if (el % 9500L < 4500L) { if (style == 1) 0 else mjList[slot % nMj] }
                else if (slot % 2 == 0) mjList[(slot / 2 + (if (style == 1) 0 else 2)) % nMj]
                else {
                    val other = ArrayList<Int>()
                    for (k in 1 until nMoves) other.add(k)
                    if (style != 1) other.add(200)   // (el zombi de Thriller dentro del pop / k-pop)
                    if (EMO_HIPS_MOVE) other.add(MV_HIPS)
                    if (EMO_REACH_MOVE) other.add(MV_REACH)
                    if (EMO_SIDE_NOD) other.add(MV_SIDE)
                    other[(slot / 2) % other.size]
                }
            }
            else if (el % 9500L < 4500L) 0
                else if (EMO_HIPS_MOVE || EMO_REACH_MOVE || EMO_SIDE_NOD) {
                    // (los otros pasos del estilo + cintura→cabeza + brazo estirado, por turnos)
                    val extra = ArrayList<Int>()
                    for (k in 1 until nMoves) extra.add(k)
                    // 🧟🕺 (EMO_ZOMBIE_MJ) con Thriller también hace los pasos de Michael Jackson (100 + paso de MJ)
                    if (EMO_ZOMBIE_MJ && style == 1) for (k in 0 until 4) extra.add(100 + k)
                    // 🕺 (EMO_POP_MJ) en el POP también: los 4 pasos de Michael Jackson y el zombi de Thriller (200)
                    if (EMO_POP_MJ && style == 0) { for (k in 0 until 4) extra.add(100 + k); extra.add(200) }
                    // 🕺 (EMO_KPOP_MJ) y en el K-POP: las canciones de Michael Jackson (~117-139 por minuto) caen ahí por el ritmo
                    if (EMO_KPOP_MJ && style == 3) { for (k in 0 until 4) extra.add(100 + k); extra.add(200) }
                    if (EMO_HIPS_MOVE) extra.add(MV_HIPS)
                    if (EMO_REACH_MOVE) extra.add(MV_REACH)
                    if (EMO_SIDE_NOD) extra.add(MV_SIDE)
                    extra[(el / 9500L).toInt() % extra.size]
                }
                else 1 + ((el / 9500L).toInt() % (nMoves - 1))
            AvatarDance.styleNow = AvatarDance.styleName(style) + (if (AvatarDance.songStyle >= 0) " (" + AvatarDance.songStyleWhy + ")"
                else if (a2DTempoStyle >= 0) " (por el ritmo)" else " (todavía escuchando)")
        } else {
            style = (a2DStyle0 + b / 16) % 4
            mv = (b / 4) % (if (style == 3) 4 else 3)
        }
        // 🕺🔒 (entrega 773) ¿este paso es de Michael Jackson? (para no darse vuelta en medio)
        a2MjStep = EMO_MJ_NO_TURN && ((mv in 100..105) || style == 4)
        if (mv == 200) a2DanceTarget(b, ph, 1, 0)          // 🧟 (el zombi de Thriller dentro del pop)
        else if (mv >= 100) a2DanceTarget(b, ph, 4, mv - 100)   // 🕺 (un paso de Michael Jackson dentro del zombi)
        else a2DanceTarget(b, ph, style, mv)
        // 🍑 de frente 4 s → vuelta (0,45 s) → de espaldas moviendo el potito 3 s → vuelta (0,45 s) → de frente…
        if (EMO_TURN_SHAKE) {
            val tMs = TURN_MS; val backEnd = 4000L + tMs + 3000L; val cycLen = backEnd + tMs
            // 🌙 (EMO_MOONWALK) mientras hace el moonwalk no se da vuelta de espaldas: el reloj de la vuelta se queda quieto
            run {
                val c0 = (now - a2DStartAt - a2TurnHold) % cycLen
                if (EMO_MOONWALK && a2MoonMove && c0 in 3000L until 4000L) a2TurnHold += (dt * 1000f).toLong().coerceIn(0L, 100L)
                // 🕺🔒 (EMO_MJ_NO_TURN) con cualquier paso de Michael Jackson tampoco se da vuelta: se queda de frente
                //    todo el paso; la vuelta de espaldas viene después, en otro paso
                else if (a2MjStep && c0 in 3000L until 4000L) a2TurnHold += (dt * 1000f).toLong().coerceIn(0L, 100L)
                // 🔂 (20-dic-2026, entrega 779) EMO_BACK_ONCE: la vuelta de ESPALDAS (manos en los bolsillos de atrás y
                //    después los brazos arriba) una sola vez por canción: terminada esa vuelta, se queda de frente el resto
                //    de la canción (el reloj de la vuelta se queda en «de frente»). Con la canción siguiente, otra vez una.
                //    false: cada ~8 s, como en la 778.
                if (EMO_BACK_ONCE && now - a2DStartAt - a2TurnHold >= cycLen) a2TurnHold = now - a2DStartAt - cycLen
            }
            val cyc = (now - a2DStartAt - a2TurnHold) % cycLen
            a2TurnDir = if (EMO_REAL_TURN && cyc >= backEnd) -1f else 1f
            a2Turn = when {
                cyc < 4000L -> 0f
                cyc < 4000L + tMs -> a2TurnCurve((cyc - 4000L) / tMs.toFloat())
                cyc < backEnd -> 1f
                else -> 1f - a2TurnCurve((cyc - backEnd) / tMs.toFloat())
            }
            // 👀 la cara: se ve hasta el final del ratito de perfil (ida) / aparece al empezar el perfil (vuelta)
            a2TurnFront = when {
                !EMO_PROFILE_TURN -> 1f
                cyc in 4000L until 4000L + tMs -> ((0.7f - (cyc - 4000L) / tMs.toFloat()) / 0.1f).coerceIn(0f, 1f)
                cyc >= backEnd -> (((cyc - backEnd) / tMs.toFloat() - 0.3f) / 0.1f).coerceIn(0f, 1f)
                else -> 1f
            }
            if (a2Turn > 0.5f) {   // de espaldas: el potito para un lado y para el otro, dos veces por golpe
                val pi2 = PI.toFloat() * 2f
                val T = a2DT
                T[0] = 18f * sin(pi2 * ph * 2f); T[2] = 5f * sin(pi2 * ph * 2f); T[1] = 6f * (0.5f + 0.5f * cos(pi2 * ph))
                T[3] = 6f * sin(pi2 * ph); T[4] = 0f; T[5] = 0f; T[6] = 0f; T[7] = 14f; T[16] = -6f; T[17] = 6f
                if (EMO_HIPS_MOVE) {   // 🙌 primera mitad: manos en la cintura · segunda mitad: manos en la cabeza
                    if (cyc < 4000L + TURN_MS + 1500L) { a2Arm(8, ARM_HIP); a2Arm(12, ARM_HIP) } else { a2Arm(8, ARM_HEAD); a2Arm(12, ARM_HEAD) }
                } else { a2Arm(8, ARM_OUTLOW, dy = 10f * sin(pi2 * ph)); a2Arm(12, ARM_OUTLOW, dy = -10f * sin(pi2 * ph)) }
            }
        } else a2Turn = 0f
        // 🌙 el moonwalk: de perfil solo si está de frente (no en medio de una vuelta)
        val moonOn = EMO_MOONWALK && a2MoonWant > 0f && a2Turn == 0f
        a2MoonW += ((if (moonOn) 1f else 0f) - a2MoonW) * (1f - exp(-dt * 10f))
        if (a2MoonW < 0.15f) a2MoonDir = a2MoonDirT   // (cambia de lado solo cuando está de frente)
        if (a2MoonW < 0.001f) a2MoonW = 0f
        // 🕴️ (entrega 788) la inclinación: solo cuando ya está de perfil; suave al bajar y al subir
        val leanOn = EMO_MJ_LEAN && a2LeanMove
        a2LeanK += ((if (leanOn) a2LeanT * a2MoonW else 0f) - a2LeanK) * (1f - exp(-dt * 8f))
        a2LeanBack += ((if (leanOn) a2MoonW else 0f) - a2LeanBack) * (1f - exp(-dt * 3f))
        if (a2LeanK < 0.001f) a2LeanK = 0f
        if (a2LeanBack < 0.001f) a2LeanBack = 0f
        // 😜 zombi: guiña un ojo y saca la lengua mientras camina con los brazos adelante
        val silly = AvatarDance.DANCE_BY_SONG && ((style == 1 && mv == 0) || mv == 200) && amp > 0.5f && a2Turn < 0.5f
        if (silly) { AvatarGesture.winkSide = 1; AvatarGesture.winkUntil = now + 300L }
        a2Tongue += ((if (silly) 1f else 0f) - a2Tongue) * (1f - exp(-dt * 8f))
        if (a2Tongue < 0.01f) a2Tongue = 0f
        val k = 1f - exp(-dt * 14f)
        for (i in 0 until 21) {
            a2DC[i] += (a2DT[i] - a2DC[i]) * k
            val rest = if (i in 8..15) ARM_DOWN[(i - 8) % 4] else 0f
            a2DP[i] = rest + (a2DC[i] - rest) * amp
        }
        a2DMovesOn = true
    }

    private var a2DGx = 0f

    // ======================================================================
    // ✂️ (16-dic-2026) EMO_WAVE_TRIM: cuando Emo levanta la mano para saludar, bajo el brazo levantado sobresalía un
    //    pedacito del cuerpo (como guata para afuera). Ahora el cuerpo se corta en la línea que marcaste: baja derecho
    //    desde debajo del brazo, con un borde suave. El brazo y la mano no se tocan. false: como antes.
    // ======================================================================
    private val EMO_WAVE_TRIM = true
    private val a2WaveTrim: Path by lazy {
        Path().apply { moveTo(302f, 396f); lineTo(470f, 396f); lineTo(470f, 560f); lineTo(290f, 560f); lineTo(294f, 482f); close() }
    }
    private val a2WaveEdge: Path by lazy { Path().apply { moveTo(302f, 400f); quadTo(296f, 440f, 294f, 482f) } }
    /** ✂️ (16-dic-2026) EMO_TRIM_BOTH_SIDES: el mismo corte en los DOS lados (izquierdo en espejo) y en TODAS las
     *  poses: el cuerpo ya no sale para afuera como tazón; baja derecho desde la axila. false: solo el lado derecho en
     *  la pose de saludar (como en la 705). */
    private val EMO_TRIM_BOTH_SIDES = true
    private val a2TrimLeft: Path by lazy {
        Path().apply { moveTo(98f, 396f); lineTo(-70f, 396f); lineTo(-70f, 560f); lineTo(110f, 560f); lineTo(106f, 482f); close() }
    }
    private val a2EdgeLeft: Path by lazy { Path().apply { moveTo(98f, 400f); quadTo(104f, 440f, 106f, 482f) } }
    /** 🦒 (1-ene-2027, entrega 961) (Emo) cuánto se corre y se ladea el cuello acolchado siguiendo a la cabeza. 0 = el cuerpo tal cual. */
    private var a2LeanX = 0f; private var a2LeanR = 0f; private var a2LeanY = 0f
    private val a2LeanM = android.graphics.Matrix(); private val a2LeanV = FloatArray(9 * 21 * 2)
    private fun a2PutLean(c: Canvas, b: android.graphics.Bitmap?, x0: Float, y0: Float, alpha: Int) {
        if (b == null || alpha <= 0 || a2K <= 0f) return
        if (a2LeanX == 0f && a2LeanR == 0f && a2LeanY == 0f) { a2Put(c, b, x0, y0, alpha); return }
        a2Paint.alpha = alpha.coerceAtMost(255)
        val w = b.width / a2K; val h = b.height / a2K; var n = 0
        for (j in 0..20) for (i in 0..8) {
            val x = x0 + w * i / 8f; val y = y0 + h * j / 20f; val g = ease01((396f - y) / 62f)   // (arriba del cuello, todo; en los hombros, nada)
            a2LeanV[n++] = x + a2LeanX * g; a2LeanV[n++] = y + (a2LeanY + a2LeanR * (x - 200f)) * g
        }
        c.drawBitmapMesh(b, 8, 20, a2LeanV, 0, null, 0, a2Paint)
    }
    /** El cuerpo de atrás de una pose (en la de saludar, recortado bajo el brazo levantado). */
    private fun a2PutBack(c: Canvas, pose: Int, alpha: Int) {
        if (EMO_WAVE_TRIM && EMO_TRIM_BOTH_SIDES) {   // ✂️ los dos lados, en todas las poses
            c.save(); c.clipOutPath(a2WaveTrim); c.clipOutPath(a2TrimLeft)
            a2PutLean(c, a2Back[pose], 20f, 300f, alpha)
            c.restore()
            if (alpha > 8) {
                val ec = if (EMO_JACKET_CLOSEUP) Color.argb((alpha * 0.8f).toInt(), 0x0A, 0x12, 0x35)   // 🧥 (borde de la chaqueta)
                         else Color.argb((alpha * 0.55f).toInt(), 0xB8, 0x73, 0x00)
                a2Stroke(c, a2WaveEdge, 4f, ec, null, 1.5f); a2Stroke(c, a2EdgeLeft, 4f, ec, null, 1.5f)
            }
        } else if (EMO_WAVE_TRIM && pose == 2) {
            c.save(); c.clipOutPath(a2WaveTrim)
            a2PutLean(c, a2Back[pose], 20f, 300f, alpha)
            c.restore()
            // (borde suave del corte, del mismo tono que la orilla del cuerpo)
            if (alpha > 8) a2Stroke(c, a2WaveEdge, 4f, Color.argb((alpha * 0.55f).toInt(), 0xB8, 0x73, 0x00), null, 1.5f)
        } else a2PutLean(c, a2Back[pose], 20f, 300f, alpha)
    }

    private fun drawIntellectual(c: Canvas, w: Float, h: Float, s: Float, cx: Float, cy: Float, t: Float, dt: Float) {
        val now = SystemClock.uptimeMillis()
        val k = s / 520f
        if (k <= 0f) return
        // (si cambia el tamaño de la pantalla, las imágenes se vuelven a hacer a ese tamaño)
        if (a2K == 0f || abs(k - a2K) > a2K * 0.01f) {
            a2K = k
            for (i in 0 until 3) { a2Back[i] = null; a2Front[i] = null }
            a2HeadBmp = null; a2NapeBmp = null; a2GlassBmp = null; a2ShadowBmp = null; a2WaveHandBmp = null
        }
        // 🧍 pose: saludando (3 s al saludarlo) · pensando (mientras piensa) · normal. Cambia con un fundido suave.
        // (😤 orgulloso: brazos cruzados, que es su pose normal)
        val pose = when { now < AvatarGesture.proudUntil -> 0; now < AvatarGesture.waveUntil -> 2; now < AvatarLook.thinkUntil -> 1; else -> 0 }
        if (pose != a2Pose) { a2PrevPose = a2Pose; a2Pose = pose; a2PoseAt = now; if (pose == 2) a2WaveStart = now }
        val f = if (a2PrevPose == a2Pose) 1f else ((now - a2PoseAt) / 350f).coerceIn(0f, 1f)
        val kw = 1f - exp(-dt * 7f)
        a2Think += ((if (pose == 1) 1f else 0f) - a2Think) * kw
        a2Wave += ((if (pose == 2) 1f else 0f) - a2Wave) * kw
        a2Ensure(a2Pose); if (f < 1f) a2Ensure(a2PrevPose)
        if (a2HeadBmp == null) a2HeadBmp = a2Make(40f, 44f, 360f, 364f, a2K) { a2BuildHead(it) }
        if (EMO_BACK_PLAIN && EMO_TURN_SHAKE && a2NapeBmp == null) a2NapeBmp = a2Make(40f, 44f, 360f, 364f, a2K) { a2BuildHead(it, false) }
        if (a2GlassBmp == null) a2GlassBmp = a2Make(46f, 136f, 354f, 268f, a2K) { a2BuildGlasses(it) }
        if (a2ShadowBmp == null) a2ShadowBmp = a2Make(60f, 300f, 340f, 400f, a2K) { a2BuildShadow(it) }

        // 🕺 (14-dic-2026) ESCENARIO: con música se aleja (0,9 s) a cuerpo entero; sin música vuelve adelante
        val stageTarget = if (EMO_STAGE_ON && danceAmp > 0.3f) 1f else 0f
        a2StageT = if (a2StageT < stageTarget) min(stageTarget, a2StageT + dt / 0.9f) else max(stageTarget, a2StageT - dt / 0.9f)
        val e = a2StageT * a2StageT * (3f - 2f * a2StageT)
        val ce = 1f - e
        var bx = 0f; var by = 0f; var tilt = 0f; var hTilt = 0f; var side = 0f; var bounce = 0f
        val amp = danceAmp
        if (e > 0f) {
            val per = AvatarDance.periodMs.coerceIn(300L, 1100L)
            val ref = if (AvatarDance.lastBeat > 0L && now - AvatarDance.lastBeat < per * 3) AvatarDance.lastBeat else AvatarDance.startedAt
            val ph = ((now - ref).coerceAtLeast(0L) % per) / per.toFloat()
            bounce = 0.5f + 0.5f * cos(ph * 2f * PI.toFloat())
            side = sin(((now - AvatarDance.startedAt) / (2f * per)) * 2f * PI.toFloat())
            // (👖 versión 2: el cuerpo es más alto, así que se mueve un poco más)
            val mv = if (EMO_STAGE_BODY3) 1.2f else if (EMO_STAGE_BODY2) 1.45f else 1f
            by = 14f * mv * bounce * amp * e; bx = 22f * mv * side * amp * e; tilt = (if (EMO_STAGE_BODY2) 3f else 4f) * side * amp * e; hTilt = 6f * side * amp * e
            // 💃 pasos de baile (pop · zombi · reguetón · k-pop)
            if (EMO_DANCE_MOVES && EMO_STAGE_BODY3 && EMO_ARMS_FUSED && EMO_ARMS_SHOULDER) {
                a2DanceStep(ph, dt, amp, now)
                if (a2DMovesOn) {
                    a2DGx = a2DP[4] * e
                    bx = (a2DP[0] + a2DP[4]) * e; by = a2DP[1] * e; tilt = a2DP[2] * e; hTilt = a2DP[3] * e
                }
            }
        }
        if (e <= 0f) { a2DMovesOn = false; a2DWasOn = false; a2DGx = 0f; a2Tongue = 0f; a2Turn = 0f; a2MoonW = 0f; a2MoonWant = 0f; a2LeanK = 0f; a2LeanBack = 0f; a2LeanMove = false }
        // 🍑 la vuelta: se angosta de lado (como girando) y a la mitad cambia a de espaldas
        a2BackView = EMO_TURN_SHAKE && e > 0.5f && a2DMovesOn && a2Turn > 0.5f
        a2TurnS = if (EMO_TURN_SHAKE && e > 0f && a2DMovesOn) sin(PI.toFloat() * a2Turn) else 0f
        a2TurnC = if (EMO_TURN_SHAKE && e > 0f && a2DMovesOn) cos(PI.toFloat() * a2Turn) else 1f
        a2TurnSx = if (EMO_TURN_25D && EMO_TURN_SHAKE && e > 0f && a2DMovesOn) 0.72f + 0.28f * kotlin.math.abs(a2TurnC)
        else if (EMO_TURN_SHAKE && e > 0f && a2DMovesOn)
            (if (EMO_TURN_3D) 0.55f + 0.45f * kotlin.math.abs(cos(PI.toFloat() * a2Turn)) else max(0.06f, kotlin.math.abs(cos(PI.toFloat() * a2Turn)))) else 1f

        drawFloaters(c, w, h, t, dt)
        if (ce > 0f) {
            if (e > 0f) c.saveLayerAlpha(null, (ce * 255f).toInt())
            drawRings(c, cx, cy - 16f * k, s, t, dt)
            if (e > 0f) c.restore()
        }
        val floorY = cy + s * 0.36f
        if (e > 0f) a2DrawStage(c, cx, floorY, s, e, bounce)
        // 👀 giro de la cara: los ojos, cejas, boca y lentes se corren hacia donde mira; la cabeza un poquito
        // 🫡 (la cara mira el brazo estirado cuando el paso lo pide)
        val fx = (lookX + (if (EMO_REACH_MOVE && a2DMovesOn) a2DP[18] * e else 0f)).coerceIn(-1.3f, 1.3f) * 30f
        val fy = -lookY * 22.5f + (if (EMO_SIDE_NOD && a2DMovesOn) 10f * a2DP[20] * e else 0f)   // 😏 (cabeceo)
        // 🙆🦒 (961) de frente, conversando: la cabeza se inclina sobre el cuello y el cuello acolchado la sigue (en el escenario: igual que siempre)
        val lean = headTilt * ce; val leanDeg = Math.toDegrees(lean.toDouble()).toFloat()
        a2LeanX = if (NECK_FOLLOW) (if (NECK_MUSCLE) 0f else fx * 0.14f * ce) + lean * 40f else 0f; a2LeanR = if (NECK_FOLLOW) lean * 0.55f else 0f
        a2LeanY = if (NECK_FOLLOW) fy * 0.25f * ce else 0f   // (y sube o baja con ella: no asoma un hueco)
        val aNew0 = (f * 255f).toInt(); val aNew = (aNew0 * ce).toInt(); val aOld = ((255 - aNew0) * ce).toInt()
        // (versión 2: más alto → más chico en la pantalla, con los bototos en la tarima)
        val stK = if (EMO_STAGE_BODY3) 0.473f else if (EMO_STAGE_BODY2) 0.38f else 0.56f
        val stY = if (EMO_STAGE_BODY3) 893f else if (EMO_STAGE_BODY2) 1095f else 672f
        val sc = k + (k * stK - k) * e
        c.save(); c.translate(cx, cy + (floorY - cy) * e); c.scale(sc, sc); c.translate(-200f, -(220f + (stY - 220f) * e))
        if (a2TurnSx < 1f && !EMO_TURN_3D) c.scale(a2TurnSx, 1f, 200f + bx, 0f)   // 🍑 girando
        // 🕴️ (entrega 788) EMO_MJ_LEAN: Emo entero (pies, cuerpo y cabeza) se inclina recto desde los talones
        if (EMO_MJ_LEAN && e > 0f && (a2LeanK > 0f || a2LeanBack > 0f)) {
            c.translate(-a2MoonDir * 170f * a2LeanBack * e, 0f)                       // (un poco atrás: que la cabeza quepa)
            c.rotate(a2MoonDir * MJ_LEAN_DEG * a2LeanK * e, 200f - 12f * a2MoonDir, 884f)   // (pivote: el talón, en la tarima)
        }
        if (e > 0f) {
            if (e < 1f) c.saveLayerAlpha(null, (e * e * 255f).toInt())   // (las piernas aparecen más al final del viaje)
            // 😏 de lado: el cuerpo se angosta (la cabeza no, porque te mira)
            // 🧍 (16-dic-2026) EMO_SLIM: en el escenario el cuerpo es siempre DELGADITO (como en tus fotos: ocupa menos
            //    pantalla); la cabeza queda igual. De lado se angosta un poco más (menos que antes, para que no quede
            //    como un palito). false: el cuerpo ancho de antes.
            val slim = if (EMO_SLIM) 1f + (SLIM_SX - 1f) * e else 1f
            val sideK = if (EMO_SLIM) 0.15f else 0.38f
            val sideSx = (if (EMO_SIDE_NOD && a2DMovesOn) 1f - sideK * a2DP[19].coerceIn(0f, 1f) * e else 1f) *
                (if (EMO_TURN_3D) a2TurnSx else 1f) * slim   // 🔄 (al girar, solo el cuerpo se angosta)
            // 🧍➡️ (EMO_PROFILE_TURN) a la mitad de la vuelta: el cuerpo de frente se funde con el cuerpo de perfil
            val pwTurn = if (EMO_STAGE_BODY3) a2ProfileW() else 0f
            // 🌙 (EMO_MOONWALK) de perfil también durante el moonwalk
            val pwMoon = if (EMO_STAGE_BODY3 && EMO_MOONWALK && a2DMovesOn) a2MoonW.let { it * it * (3f - 2f * it) } else 0f
            val pw = max(pwTurn, pwMoon)
            val prDir = if (pwMoon > pwTurn) a2MoonDir else a2TurnDir
            if (pw < 1f) {
            if (pw > 0f) c.saveLayerAlpha(null, ((1f - pw) * 255f).toInt().coerceIn(0, 255))
            a2LateSx = if (sideSx < 0.999f) sideSx else 1f   // ✋ (entrega 774) para que la mano sobre la cabeza siga al brazo
            if (sideSx < 0.999f) { c.save(); c.scale(sideSx, 1f, 200f + bx, 0f) }
            if (EMO_STAGE_BODY3) a2DrawStageBodyB3(c, bx, by, tilt, side, bounce, amp)
            else if (EMO_STAGE_BODY2) a2DrawStageBodyB2(c, bx, by, tilt, side, bounce, amp) else a2DrawStageBody(c, bx, by, tilt, side, bounce, amp)
            if (sideSx < 0.999f) c.restore()
            if (pw > 0f) c.restore()
            }
            if (pw > 0f) {
                if (pw > 0.5f) { a2LateL = null; a2LateR = null }   // (las manos sobre la cabeza no, de perfil)
                if (pw < 1f) c.saveLayerAlpha(null, (pw * 255f).toInt().coerceIn(0, 255))
                c.save(); c.scale(prDir, 1f, 200f, 0f)   // (mira hacia donde gira)
                a2DrawProfileB3(c, bx * prDir, by, bounce, pwMoon > pwTurn && a2MoonW > 0.5f)
                c.restore()
                if (pw < 1f) c.restore()
            }
            if (e < 1f) c.restore()
        }
        c.save(); if (e > 0f) { c.translate(bx, by); c.rotate(tilt, 200f, if (EMO_STAGE_BODY3) 550f else if (EMO_STAGE_BODY2) 667f else 470f) }
        if (f < 1f) a2PutBack(c, a2PrevPose, (255f * ce).toInt())
        a2PutBack(c, a2Pose, aNew)
        c.save(); if (e > 0f) c.rotate(hTilt, 200f, 340f); if (leanDeg != 0f) c.rotate(leanDeg, 200f, 362f)
        // 🙂 (21-dic-2026, entrega 783) EMO_STAGE_SMALL_HEAD: bailando, la cabeza un poco más CHICA (achicada desde el
        //    mentón, así sigue pegada al cuello). Lentes, cara y nuca se achican con ella. De cerca no cambia.
        // 🙂 (entrega 784) EMO_FRONT_SMALL_HEAD: de frente (conversando) también un 12 % más chica (FRONT_HEAD_K)
        val hk0 = if (EMO_FRONT_SMALL_HEAD) FRONT_HEAD_K else 1f
        val hk1 = if (EMO_STAGE_SMALL_HEAD) STAGE_HEAD_K else 1f
        val hk = hk0 + (hk1 - hk0) * e
        if (hk < 0.999f || hk > 1.001f) c.scale(hk, hk, 200f, 354f)
        if (EMO_SIDE_NOD && a2DMovesOn) c.translate(0f, 7f * a2DP[20] * e)   // 😏 «sí, sí, sí»
        if (a2BackView) {
            // 🍑 de espaldas: la nuca (sin cara ni lentes) con una sombrita en el cuello
            if (EMO_BACK_PLAIN && a2NapeBmp != null) a2Put(c, a2NapeBmp, 40f, 44f, 255)   // 🍑 nuca toda amarilla
            else {
                a2Put(c, a2HeadBmp, 40f, 44f, 255)
                a2F.color = a2c(0x2E8A4A00); a2R.set(120f, 300f, 280f, 352f); c.drawOval(a2R, a2F)
            }
        } else {
        // 🔄 girando: la cara y los lentes se van hacia el borde de la cabeza y se desvanecen
        val tfTurn = if (EMO_TURN_3D && EMO_TURN_SHAKE && a2DMovesOn) a2Turn.coerceIn(0f, 0.5f) else 0f
        // 🌙 (EMO_MOONWALK) de perfil en el moonwalk: la cara también se pone de perfil, mirando hacia donde mira
        val tfMoon = if (EMO_MOONWALK && EMO_REAL_TURN && a2DMovesOn) 0.5f * a2MoonW else 0f
        val moonFace = tfMoon > tfTurn
        val tf = max(tfTurn, tfMoon)
        val fDir = if (moonFace) a2MoonDir else a2TurnDir
        // 🔄 (EMO_REAL_TURN) la cara gira con la pelota: se corre hacia el borde y se pone de perfil (más angosta)
        val rt = EMO_REAL_TURN && tf > 0f
        // 🧍➡️ (EMO_PROFILE_TURN) de perfil la cara queda en el borde (no se pierde del todo): giro máximo de la cara 0,40
        val tfF = if (EMO_PROFILE_TURN) min(tf, 0.40f) else tf
        val rtSx = if (rt) max(0.02f, cos(PI.toFloat() * tfF)) else 1f
        val fxT = if (rt) fx + fDir * sin(PI.toFloat() * tfF) * 120f else fx + sin(PI.toFloat() * tf) * 95f
        // 👁️ (20-dic-2026, entrega 770) EMO_PROFILE_ONE_EYE: de perfil (moonwalk o a la mitad de la vuelta) se ve UN SOLO
        //    OJO (el del lado hacia donde mira); el otro queda «detrás» de la cara. Se va escondiendo de a poco mientras
        //    gira. false: los dos ojos apretados en el borde, como en la 718.
        val oneEyeK = if (EMO_PROFILE_ONE_EYE && rt) ((tfF - 0.22f) / 0.16f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) } else 0f
        val faceCx = 200f + fxT
        val hideInner: (Canvas) -> Unit = { cv ->
            if (oneEyeK > 0f) {
                // (borde de lo que se ve: empieza lejos y llega al centro de la cara; se tapa la mitad de adentro)
                val edge = faceCx - fDir * 160f * (1f - oneEyeK)
                if (fDir > 0f) cv.clipRect(edge, -2000f, 4000f, 4000f) else cv.clipRect(-4000f, -2000f, edge, 4000f)
            }
        }
        val fa = if (rt && moonFace) 1f else if (rt && EMO_PROFILE_TURN) a2TurnFront
            else if (rt) (cos(PI.toFloat() * tf) / 0.18f).coerceIn(0f, 1f) else cos(PI.toFloat() * tf)
        // 🍑 (EMO_BACK_PLAIN) girando: la cabeza sin mejillas; las mejillas van con la cara hacia el borde
        val plainTurn = EMO_BACK_PLAIN && tf > 0f && a2NapeBmp != null
        c.save(); c.translate(fx * 0.25f, fy * 0.25f); a2Put(c, if (plainTurn) a2NapeBmp else a2HeadBmp, 40f, 44f, 255); c.restore()
        if (fa < 0.99f) c.saveLayerAlpha(null, (fa * 255f).toInt().coerceIn(0, 255))
        if (tf > 0f) {   // (que la cara no se salga de la pelota al irse al borde)
            c.save(); a2Clip.reset(); a2Clip.addCircle(200f + fx * 0.25f, 204f + fy * 0.25f, 150f, Path.Direction.CW); c.clipPath(a2Clip)
            hideInner(c)   // 👁️ (EMO_PROFILE_ONE_EYE)
            if (rt) c.scale(rtSx, 1f, 200f + fxT, 204f + fy)   // (de perfil: más angosta)
            if (plainTurn) { c.save(); c.translate(fx * 0.25f + (fxT - fx), fy * 0.25f); a2DrawCheeks(c); c.restore() }
            a2Face(c, fxT, fy, now); c.restore()
        } else a2Face(c, fxT, fy, now)
        // (las patitas de los lentes no se salen de la cabeza al girar: quedan «detrás»)
        c.save()
        a2Clip.reset(); a2Clip.addCircle(200f + fx * 0.25f, 204f + fy * 0.25f, 150f, Path.Direction.CW); c.clipPath(a2Clip)
        hideInner(c)   // 👁️ (EMO_PROFILE_ONE_EYE: de los lentes, solo el del ojo que se ve)
        if (rt) c.scale(rtSx, 1f, 200f + fxT, 204f + fy)   // 🔄 (los lentes también de perfil)
        c.translate(fxT, fy); a2Put(c, a2GlassBmp, 46f, 136f, 255)
        c.restore()
        // 👓 (20-dic-2026, entrega 776) EMO_PROFILE_TEMPLE: de perfil se ve la PATILLA del lente: sale del borde del lente
        //    hacia ATRÁS por el costado de la cabeza, a la altura de los ojos, bajando un poquito hasta la oreja (como en
        //    tu dibujo). Aparece de a poco mientras se pone de perfil. false: sin patilla, como en la 775.
        if (EMO_PROFILE_TEMPLE && oneEyeK > 0.02f) {
            c.save()
            a2Clip.reset(); a2Clip.addCircle(200f + fx * 0.25f, 204f + fy * 0.25f, 148f, Path.Direction.CW); c.clipPath(a2Clip)
            val hx = 200f + fx * 0.25f
            val x0 = faceCx - fDir * 2f                  // (sale del borde del lente)
            val x1 = hx - fDir * 30f                     // (llega más atrás del centro de la cabeza: hacia la oreja)
            val y0 = 176f + fy; val y1 = 186f + fy
            val tp = Path().apply {
                moveTo(x0, y0)
                cubicTo(x0 - fDir * 50f, y0 - 1f, x1 + fDir * 40f, y1 - 3f, x1, y1)
                quadTo(x1 - fDir * 10f, y1 + 2f, x1 - fDir * 14f, y1 + 10f)   // (la puntita baja detrás de la oreja)
            }
            val al = (oneEyeK * 255f).toInt().coerceIn(0, 255)
            val oCap = a2S.strokeCap; val oJoin = a2S.strokeJoin
            a2S.maskFilter = null; a2S.shader = null; a2S.strokeCap = Paint.Cap.ROUND; a2S.strokeJoin = Paint.Join.ROUND
            a2S.strokeWidth = if (EMO_STYLE_3D) 10f else 8f; a2S.color = if (EMO_STYLE_3D) a2c(0xFF141416) else a2c(0xFF1C2754); a2S.alpha = al; c.drawPath(tp, a2S)
            a2S.strokeWidth = 2.5f; a2S.color = a2c(0x66FFFFFF); a2S.alpha = (al * 0.4f).toInt()
            c.save(); c.translate(0f, -2f); c.drawPath(tp, a2S); c.restore()   // (un brillito arriba, como el marco)
            a2S.alpha = 255; a2S.strokeCap = oCap; a2S.strokeJoin = oJoin
            c.restore()
        }
        if (fa < 0.99f) c.restore()
        }
        c.restore()
        // 🙌 las manos que están sobre la cabeza van encima de ella
        if (a2LateL != null || a2LateR != null) {
            // ✋ (20-dic-2026, entrega 770) EMO_LATE_HAND_FIX: el cuerpo se dibuja corrido medio paso más hacia el lado
            //    (bx · 0,5) que la cabeza; la mano que va sobre la cabeza ahora se corre igual, así queda PEGADA al brazo
            //    (antes salía separada). false: como en la 718.
            val lateFix = (EMO_LATE_HAND_FIX || EMO_LATE_HAND_FIX2) && e > 0f
            if (lateFix && EMO_LATE_HAND_FIX2) {
                // ✋ (20-dic-2026, entrega 774) EMO_LATE_HAND_FIX2: la mano que va sobre la cabeza se dibuja EXACTAMENTE con
                //    lo mismo que el brazo: el cuerpo del escenario está ANGOSTADO (delgadito, EMO_SLIM) y corrido medio
                //    paso; la cabeza no. Se deshace lo de la cabeza y se pone lo del cuerpo → la mano queda en la punta
                //    del brazo (donde vaya el brazo, va la mano).
                val pv = if (EMO_STAGE_BODY3) 550f else if (EMO_STAGE_BODY2) 667f else 470f
                c.save()
                c.rotate(-tilt, 200f, pv); c.translate(-bx, -by)                 // (fuera lo de la cabeza)
                if (a2LateSx < 0.999f) c.scale(a2LateSx, 1f, 200f + bx, 0f)       // (el cuerpo angostado)
                c.translate(bx * 0.5f, 0f); c.translate(bx, by); c.rotate(tilt, 200f, 550f)   // (lo del cuerpo)
            } else if (lateFix) {
                val tr = Math.toRadians(tilt.toDouble())
                c.save(); c.translate((0.5f * bx * cos(tr)).toFloat(), (-0.5f * bx * sin(tr)).toFloat())
            }
            a2HandShaderM = a2SilM
            a2LateL?.let { a2DrawHand2(c, a2FistStyle, it[0], it[1], it[2], 1.25f, false) }
            a2LateR?.let { a2DrawHand2(c, a2FistStyle, it[0], it[1], it[2], 1.25f, true) }
            a2HandShaderM = null; a2LateL = null; a2LateR = null
            if (lateFix) c.restore()
        }
        if (f < 1f) a2Put(c, a2Front[a2PrevPose], 20f, 196f, aOld)
        a2Put(c, a2Front[a2Pose], 20f, 196f, aNew)
        // 🌑 sombra de la cabeza sobre el pecho y los brazos (no sobre la cabeza ni sobre el brazo que piensa)
        if (ce > 0f) {
        c.save()
        a2Clip.reset(); a2Clip.addCircle(200f + fx * 0.25f, 204f + fy * 0.25f, 150f, Path.Direction.CW)
        if (leanDeg != 0f) { a2LeanM.setRotate(leanDeg, 200f, 362f); a2Clip.transform(a2LeanM) }   // 🙆 (961)
        c.clipOutPath(a2Clip)
        if (a2Pose == 1 || (a2PrevPose == 1 && f < 1f)) c.clipOutPath(a2ThinkArm)
        a2Put(c, a2ShadowBmp, 60f, 300f, (255f * ce).toInt())
        c.restore()
        }
        // 👋 la mano que saluda (de un lado a otro)
        val handA = when { a2Pose == 2 -> aNew; a2PrevPose == 2 && f < 1f -> aOld; else -> 0 }
        if (handA > 0) {
            val ang = -15f + 14f * sin((now - a2WaveStart) / 1000f * 2f * PI.toFloat() * 1.8f)
            if (handA < 255) c.saveLayerAlpha(null, handA)
            // ✋ (27-nov-2026) tu mano abierta (con su 3D), ya dibujada en una imagen: aquí solo se gira en la muñeca
            if (a2WaveHandBmp == null) a2WaveHandBmp = a2Make(a2WaveBox.left, a2WaveBox.top, a2WaveBox.right, a2WaveBox.bottom, a2K * 1.15f) {
                a2HandBody(it, a2OpenStyle, -15f, false,
                    android.graphics.Matrix().apply { setTranslate(391.6f, 285.6f); preRotate(-15f); preScale(1.15f, 1.15f) })
            }
            val wb = a2WaveHandBmp
            if (wb != null) {
                c.save(); c.translate(391.6f, 285.6f); c.rotate(ang); c.scale(1.15f, 1.15f)
                a2Paint.alpha = 255
                a2Dst.set(a2WaveBox.left, a2WaveBox.top, a2WaveBox.left + wb.width / (a2K * 1.15f), a2WaveBox.top + wb.height / (a2K * 1.15f))
                c.drawBitmap(wb, null, a2Dst, a2Paint)
                c.restore()
            }
            if (handA < 255) c.restore()
        }
        c.restore()   // (cuerpo que se mece en el escenario)
        c.restore()
    }
}

/**
 * 🧑‍🚀 El avatar como FONDO del chat: queda detrás de los mensajes, botones y menús laterales,
 * así todo lo que está encima se puede tocar y deslizar normal. Se redibuja solo: 60 o 120 por segundo según
 * «Frecuencia del avatar», y 30 en el modo descanso (23-nov-2026).
 */
class AvatarDrawable(context: Context) : android.graphics.drawable.Drawable() {
    private val face = AvatarView(context).apply { drawOnly = true }
    /** Fracción del alto que usa la cara (1 = todo el chat, 0.45 = mitad de arriba con «Chat en pantalla»). */
    var heightFraction = 1f
        set(v) { field = v; invalidateSelf() }
    /** Alto fijo de la cara en píxeles (la franja de arriba del chat). 0 = se usa [heightFraction]. */
    var heightPx = 0
        set(v) { field = v; invalidateSelf() }
    /** 📱↔️ Teléfono de lado: la cara va en un cuadro a la DERECHA de este ancho (todo el alto). 0 = arriba, como siempre. */
    var sideWidthPx = 0
        set(v) { field = v; invalidateSelf() }
    private val tick = Runnable { invalidateSelf() }
    private var lastFps = -1
    private val appContext = context.applicationContext
    /** Los Hz que tiene la pantalla ahora (cambia con la frecuencia adaptable). */
    private fun displayHz(): Float = runCatching {
        (appContext.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager)
            .getDisplay(android.view.Display.DEFAULT_DISPLAY).refreshRate
    }.getOrDefault(60f)
    private val roundClip = Path()
    private val density = context.resources.displayMetrics.density

    override fun draw(canvas: Canvas) {
        // 🔥🧪 (2-dic-2026) Monitor de calor → «Prueba sin avatar»: 30 s sin dibujarlo (para medir cuánto calienta).
        //    Al terminar, la pantalla de chat lo vuelve a pedir (invalidateSelf).
        if (com.paulrj.cumulusia.manager.HeatMonitor.avatarPaused) {
            unscheduleSelf(tick); unscheduleSelf(keepAlive); return
        }
        val b = bounds
        val side = sideWidthPx.coerceIn(0, b.width())
        val w = if (side > 0) side else b.width()
        val h = if (side > 0) b.height() else if (heightPx > 0) minOf(heightPx, b.height()) else (b.height() * heightFraction).toInt()
        if (w <= 0 || h <= 0) return
        if (face.width != w || face.height != h) face.layout(0, 0, w, h)
        val save = canvas.save()
        canvas.translate((if (side > 0) b.right - side else b.left).toFloat(), b.top.toFloat())
        // 🔲 El fondo del avatar tiene las esquinas redondeadas: en la franja de arriba, en el cuadro de la derecha
        //    (de lado) y también grande en el voz a voz
        val r = 16f * density
        roundClip.reset(); roundClip.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), r, r, Path.Direction.CW)
        canvas.clipPath(roundClip)
        val t0 = System.nanoTime()
        face.render(canvas)
        com.paulrj.cumulusia.manager.HeatMonitor.avatarFrame(System.nanoTime() - t0)   // 🔥 (solo cuenta si el monitor está encendido)
        canvas.restoreToCount(save)
        // 🖥️ (23-nov-2026) si el avatar pasó a descanso (30) o volvió a estar activo (60/120), se avisa una sola vez
        val fps = face.currentFps()
        if (fps != lastFps) { lastFps = fps; runCatching { AvatarEffects.onFpsChange?.invoke(fps) } }
        unscheduleSelf(tick)
        unscheduleSelf(keepAlive)   // (sí se dibujó: el seguro no hace falta)
        // 🖥️😴 (23-nov-2026) el próximo cuadro según «Frecuencia del avatar» (60 o 120) y el modo descanso (30)
        // 🎞️ (24-nov-2026) ahora pegado al refresco de la pantalla (Choreographer), no a un reloj aparte: cada cuadro
        //    cae justo en su turno (antes, a veces uno duraba 25 ms en vez de 16 y se sentía un tironcito)
        postVsync()
    }

    // ---- 🎞️ (24-nov-2026) Cuadros pegados al refresco de la pantalla ----
    private val choreographer = runCatching { android.view.Choreographer.getInstance() }.getOrNull()
    private var vsyncPosted = false
    private var lastDrawVsyncNs = 0L
    private var hzCache = 60f
    private var hzCheckedNs = 0L
    private val vsync = android.view.Choreographer.FrameCallback { ns ->
        vsyncPosted = false
        if (ns - hzCheckedNs > 1_000_000_000L) { hzCheckedNs = ns; hzCache = displayHz().let { if (it > 1f) it else 60f } }
        val period = 1_000_000_000.0 / hzCache
        val want = 1_000_000_000.0 / face.currentFps().coerceAtLeast(1)
        // (toca dibujar si ya pasó el tiempo de un cuadro, con medio refresco de margen: 60 en 120 Hz = uno sí y uno no)
        if (lastDrawVsyncNs == 0L || ns - lastDrawVsyncNs >= want - period * 0.5 || ns - lastDrawVsyncNs < 0L) {
            lastDrawVsyncNs = ns
            face.frameClockMs = ns / 1_000_000L
            invalidateSelf()
            // 🛟 (25-nov-2026) Seguro: si este pedido de dibujo se pierde (la vista del avatar se movió o se rearmó
            //    mientras la IA responde), el avatar quedaba congelado para siempre. Si en 0,3 s no se dibujó, se pide
            //    de nuevo (y cada 0,5 s hasta que vuelva a dibujarse).
            unscheduleSelf(keepAlive)
            scheduleSelf(keepAlive, SystemClock.uptimeMillis() + 300)
        } else postVsync()
    }
    private val keepAlive: Runnable = object : Runnable {
        override fun run() {
            vsyncPosted = false   // (por si el aviso de la pantalla también se perdió)
            invalidateSelf()
            scheduleSelf(this, SystemClock.uptimeMillis() + 500)
        }
    }
    private fun postVsync() {
        val ch = choreographer
        if (ch == null) { scheduleSelf(tick, SystemClock.uptimeMillis() + face.frameDelayMs(displayHz())); return }
        if (!vsyncPosted) { vsyncPosted = true; ch.postFrameCallback(vsync) }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}

/** 🤓 (27-nov-2026) Avatar 2: lee los trazos (M, L, C, Q, Z) de la muestra aprobada y guarda el cuerpo de cada pose. */
private object A2Svg {
    private val TOK = Regex("[MLCQZmlcqz]|-?\\d*\\.?\\d+")
    fun path(d: String): Path {
        val p = Path()
        val tok = TOK.findAll(d).map { it.value }.toList()
        var i = 0; var cmd = 'M'
        fun n(): Float = tok[i++].toFloat()
        while (i < tok.size) {
            val t = tok[i]
            if (t.length == 1 && t[0].isLetter()) {
                cmd = t[0].uppercaseChar(); i++
                if (cmd == 'Z') { p.close() }
                continue
            }
            when (cmd) {
                'M' -> { p.moveTo(n(), n()); cmd = 'L' }
                'L' -> p.lineTo(n(), n())
                'C' -> p.cubicTo(n(), n(), n(), n(), n(), n())
                'Q' -> p.quadTo(n(), n(), n(), n())
                else -> i++
            }
        }
        return p
    }
    // ✋ (27-nov-2026) Manos dibujadas por ti (origen = la muñeca; los dedos hacia arriba)
    //    (pensando: los 3 dedos doblados se ven como nudillos en una línea ondulada que baja hacia el meñique)
    const val HAND_OPEN_FILL = "M20.9 9.0 C24.3 8.2 20.9 5.6 20.9 4.0 C20.8 2.4 20.6 0.8 20.4 -0.5 C20.3 -1.8 19.9 -1.7 20.0 -4.0 C20.1 -6.2 20.6 -10.4 21.1 -13.9 C21.6 -17.5 22.0 -21.8 23.0 -25.2 C24.0 -28.6 25.4 -30.0 27.1 -34.3 C28.9 -38.6 32.0 -47.4 33.4 -50.9 C34.8 -54.4 35.0 -54.0 35.5 -55.2 C36.0 -56.4 36.2 -57.2 36.3 -58.0 C36.5 -58.8 36.5 -59.3 36.4 -59.9 C36.3 -60.4 36.1 -60.9 35.8 -61.3 C35.5 -61.7 35.1 -62.0 34.6 -62.2 C34.2 -62.4 33.7 -62.6 33.2 -62.6 C32.7 -62.6 32.2 -62.5 31.5 -62.2 C30.9 -61.9 30.5 -62.2 29.3 -60.7 C28.2 -59.3 25.9 -54.8 24.6 -53.4 C23.3 -51.9 22.1 -52.1 21.4 -51.9 C20.7 -51.7 20.6 -52.0 20.3 -52.2 C20.0 -52.4 19.7 -52.5 19.6 -52.9 C19.4 -53.4 19.2 -53.0 19.3 -55.0 C19.4 -57.1 19.8 -62.6 20.2 -65.4 C20.6 -68.3 21.4 -70.0 21.8 -72.1 C22.2 -74.2 22.3 -76.5 22.7 -78.2 C23.0 -79.9 23.6 -80.9 23.8 -82.2 C24.1 -83.5 24.1 -84.9 24.1 -85.8 C24.1 -86.6 24.1 -87.0 24.0 -87.5 C23.8 -88.0 23.6 -88.4 23.3 -88.7 C23.0 -89.1 22.6 -89.4 22.1 -89.6 C21.7 -89.8 21.2 -90.0 20.6 -89.9 C19.9 -89.8 19.1 -89.6 18.4 -89.1 C17.8 -88.5 18.3 -90.5 16.8 -86.5 C15.2 -82.4 10.7 -69.0 9.2 -64.7 C7.6 -60.4 8.0 -61.9 7.4 -60.9 C6.9 -59.9 6.3 -59.2 5.9 -58.8 C5.5 -58.5 5.3 -58.6 5.0 -58.7 C4.8 -58.7 4.4 -58.8 4.1 -59.1 C3.8 -59.4 3.6 -59.5 3.4 -60.3 C3.2 -61.1 2.9 -61.5 2.8 -63.7 C2.8 -66.0 3.0 -71.6 3.1 -73.8 C3.2 -76.0 3.5 -74.5 3.6 -76.9 C3.7 -79.4 3.7 -86.3 3.6 -88.5 C3.5 -90.6 3.4 -89.6 3.1 -90.0 C2.9 -90.5 2.6 -90.9 2.2 -91.2 C1.8 -91.5 1.3 -91.8 0.8 -91.9 C0.3 -92.0 -0.2 -92.1 -0.8 -91.9 C-1.4 -91.7 -2.3 -91.4 -2.9 -90.6 C-3.5 -89.8 -3.8 -89.5 -4.3 -86.9 C-4.8 -84.3 -4.9 -79.2 -5.7 -74.8 C-6.6 -70.4 -8.8 -62.9 -9.6 -60.3 C-10.4 -57.8 -10.1 -59.6 -10.6 -59.4 C-11.1 -59.3 -11.9 -59.1 -12.4 -59.3 C-12.9 -59.6 -13.2 -59.2 -13.5 -60.9 C-13.9 -62.5 -14.1 -66.5 -14.5 -69.3 C-14.9 -72.1 -15.5 -75.4 -16.0 -77.7 C-16.5 -79.9 -17.1 -81.6 -17.6 -82.6 C-18.0 -83.7 -18.2 -83.5 -18.7 -83.8 C-19.2 -84.1 -20.0 -84.4 -20.7 -84.3 C-21.4 -84.3 -22.2 -84.1 -22.7 -83.7 C-23.2 -83.4 -23.6 -83.1 -23.9 -82.2 C-24.2 -81.3 -24.5 -83.4 -24.4 -78.2 C-24.3 -73.1 -23.3 -57.6 -23.1 -51.3 C-22.9 -45.1 -23.1 -43.0 -23.3 -41.0 C-23.5 -38.9 -23.7 -39.7 -24.1 -39.3 C-24.4 -38.8 -24.8 -38.5 -25.2 -38.5 C-25.7 -38.4 -25.6 -37.8 -26.6 -38.8 C-27.6 -39.8 -29.7 -43.0 -31.2 -44.6 C-32.7 -46.2 -34.4 -47.5 -35.5 -48.3 C-36.5 -49.1 -36.8 -49.2 -37.5 -49.4 C-38.2 -49.6 -39.0 -49.7 -39.8 -49.7 C-40.5 -49.6 -41.2 -49.2 -41.7 -48.8 C-42.2 -48.4 -42.6 -47.8 -42.7 -47.2 C-42.9 -46.6 -43.1 -46.1 -42.8 -45.1 C-42.5 -44.1 -42.3 -43.4 -40.9 -41.1 C-39.4 -38.8 -36.0 -34.3 -34.1 -31.1 C-32.2 -28.0 -31.0 -25.1 -29.3 -22.2 C-27.7 -19.2 -26.0 -16.3 -24.4 -13.4 C-22.8 -10.4 -20.4 -6.1 -19.5 -4.4 C-18.6 -2.7 -19.1 -3.9 -19.2 -3.3 C-19.2 -2.6 -19.7 -1.7 -20.0 -0.5 C-20.3 0.7 -20.7 2.4 -20.9 4.0 C-21.0 5.6 -24.3 8.2 -20.9 9.0 C-17.4 9.8 -7.0 9.0 0.0 9.0 C7.0 9.0 17.4 9.8 20.9 9.0 Z"
    const val HAND_OPEN_LINE = "M20.9 9.0 C20.9 8.2 20.9 5.6 20.9 4.0 C20.8 2.4 20.6 0.8 20.4 -0.5 C20.3 -1.8 19.9 -1.7 20.0 -4.0 C20.1 -6.2 20.6 -10.4 21.1 -13.9 C21.6 -17.5 22.0 -21.8 23.0 -25.2 C24.0 -28.6 25.4 -30.0 27.1 -34.3 C28.9 -38.6 32.0 -47.4 33.4 -50.9 C34.8 -54.4 35.0 -54.0 35.5 -55.2 C36.0 -56.4 36.2 -57.2 36.3 -58.0 C36.5 -58.8 36.5 -59.3 36.4 -59.9 C36.3 -60.4 36.1 -60.9 35.8 -61.3 C35.5 -61.7 35.1 -62.0 34.6 -62.2 C34.2 -62.4 33.7 -62.6 33.2 -62.6 C32.7 -62.6 32.2 -62.5 31.5 -62.2 C30.9 -61.9 30.5 -62.2 29.3 -60.7 C28.2 -59.3 25.9 -54.8 24.6 -53.4 C23.3 -51.9 22.1 -52.1 21.4 -51.9 C20.7 -51.7 20.6 -52.0 20.3 -52.2 C20.0 -52.4 19.7 -52.5 19.6 -52.9 C19.4 -53.4 19.2 -53.0 19.3 -55.0 C19.4 -57.1 19.8 -62.6 20.2 -65.4 C20.6 -68.3 21.4 -70.0 21.8 -72.1 C22.2 -74.2 22.3 -76.5 22.7 -78.2 C23.0 -79.9 23.6 -80.9 23.8 -82.2 C24.1 -83.5 24.1 -84.9 24.1 -85.8 C24.1 -86.6 24.1 -87.0 24.0 -87.5 C23.8 -88.0 23.6 -88.4 23.3 -88.7 C23.0 -89.1 22.6 -89.4 22.1 -89.6 C21.7 -89.8 21.2 -90.0 20.6 -89.9 C19.9 -89.8 19.1 -89.6 18.4 -89.1 C17.8 -88.5 18.3 -90.5 16.8 -86.5 C15.2 -82.4 10.7 -69.0 9.2 -64.7 C7.6 -60.4 8.0 -61.9 7.4 -60.9 C6.9 -59.9 6.3 -59.2 5.9 -58.8 C5.5 -58.5 5.3 -58.6 5.0 -58.7 C4.8 -58.7 4.4 -58.8 4.1 -59.1 C3.8 -59.4 3.6 -59.5 3.4 -60.3 C3.2 -61.1 2.9 -61.5 2.8 -63.7 C2.8 -66.0 3.0 -71.6 3.1 -73.8 C3.2 -76.0 3.5 -74.5 3.6 -76.9 C3.7 -79.4 3.7 -86.3 3.6 -88.5 C3.5 -90.6 3.4 -89.6 3.1 -90.0 C2.9 -90.5 2.6 -90.9 2.2 -91.2 C1.8 -91.5 1.3 -91.8 0.8 -91.9 C0.3 -92.0 -0.2 -92.1 -0.8 -91.9 C-1.4 -91.7 -2.3 -91.4 -2.9 -90.6 C-3.5 -89.8 -3.8 -89.5 -4.3 -86.9 C-4.8 -84.3 -4.9 -79.2 -5.7 -74.8 C-6.6 -70.4 -8.8 -62.9 -9.6 -60.3 C-10.4 -57.8 -10.1 -59.6 -10.6 -59.4 C-11.1 -59.3 -11.9 -59.1 -12.4 -59.3 C-12.9 -59.6 -13.2 -59.2 -13.5 -60.9 C-13.9 -62.5 -14.1 -66.5 -14.5 -69.3 C-14.9 -72.1 -15.5 -75.4 -16.0 -77.7 C-16.5 -79.9 -17.1 -81.6 -17.6 -82.6 C-18.0 -83.7 -18.2 -83.5 -18.7 -83.8 C-19.2 -84.1 -20.0 -84.4 -20.7 -84.3 C-21.4 -84.3 -22.2 -84.1 -22.7 -83.7 C-23.2 -83.4 -23.6 -83.1 -23.9 -82.2 C-24.2 -81.3 -24.5 -83.4 -24.4 -78.2 C-24.3 -73.1 -23.3 -57.6 -23.1 -51.3 C-22.9 -45.1 -23.1 -43.0 -23.3 -41.0 C-23.5 -38.9 -23.7 -39.7 -24.1 -39.3 C-24.4 -38.8 -24.8 -38.5 -25.2 -38.5 C-25.7 -38.4 -25.6 -37.8 -26.6 -38.8 C-27.6 -39.8 -29.7 -43.0 -31.2 -44.6 C-32.7 -46.2 -34.4 -47.5 -35.5 -48.3 C-36.5 -49.1 -36.8 -49.2 -37.5 -49.4 C-38.2 -49.6 -39.0 -49.7 -39.8 -49.7 C-40.5 -49.6 -41.2 -49.2 -41.7 -48.8 C-42.2 -48.4 -42.6 -47.8 -42.7 -47.2 C-42.9 -46.6 -43.1 -46.1 -42.8 -45.1 C-42.5 -44.1 -42.3 -43.4 -40.9 -41.1 C-39.4 -38.8 -36.0 -34.3 -34.1 -31.1 C-32.2 -28.0 -31.0 -25.1 -29.3 -22.2 C-27.7 -19.2 -26.0 -16.3 -24.4 -13.4 C-22.8 -10.4 -20.4 -6.1 -19.5 -4.4 C-18.6 -2.7 -19.1 -3.9 -19.2 -3.3 C-19.2 -2.6 -19.7 -1.7 -20.0 -0.5 C-20.3 0.7 -20.7 2.4 -20.9 4.0 C-21.0 5.6 -20.9 8.2 -20.9 9.0"
    const val HAND_POINT_FILL = "M18.2 9.0 C21.2 8.2 18.1 5.6 18.2 4.0 C18.3 2.4 18.6 2.5 18.8 -0.5 C19.0 -3.5 18.6 -9.8 19.3 -13.9 C20.1 -18.1 21.8 -22.1 23.1 -25.5 C24.4 -28.8 25.7 -30.9 27.1 -34.3 C28.6 -37.6 30.9 -43.4 31.6 -45.7 C32.4 -47.9 31.8 -46.5 31.7 -47.5 C31.5 -48.5 31.1 -50.4 30.6 -51.5 C30.2 -52.6 29.6 -53.6 28.9 -54.3 C28.3 -54.9 27.5 -55.1 26.7 -55.1 C25.9 -55.2 24.9 -54.9 24.1 -54.4 C23.3 -53.9 22.6 -52.5 22.0 -52.2 C21.4 -51.8 20.8 -52.0 20.4 -52.2 C20.0 -52.3 19.7 -52.4 19.4 -53.3 C19.1 -54.2 18.9 -56.5 18.5 -57.5 C18.1 -58.4 17.7 -58.5 17.1 -58.8 C16.6 -59.2 16.2 -59.4 15.4 -59.6 C14.7 -59.7 13.5 -59.9 12.7 -59.9 C11.9 -59.9 11.6 -59.9 10.6 -59.5 C9.6 -59.1 7.8 -57.8 6.8 -57.5 C5.7 -57.3 4.9 -57.8 4.3 -58.0 C3.8 -58.2 3.6 -58.2 3.5 -58.6 C3.3 -59.1 3.4 -59.9 3.2 -60.4 C3.0 -61.0 2.7 -61.3 2.3 -61.7 C1.9 -62.1 1.4 -62.4 0.8 -62.7 C0.2 -62.9 -0.5 -63.2 -1.2 -63.3 C-1.9 -63.4 -2.4 -63.5 -3.2 -63.4 C-4.0 -63.4 -5.0 -63.2 -5.8 -63.0 C-6.5 -62.8 -7.0 -62.6 -7.8 -62.0 C-8.5 -61.4 -9.7 -59.9 -10.5 -59.5 C-11.3 -59.1 -12.1 -59.3 -12.6 -59.4 C-13.0 -59.5 -13.1 -59.8 -13.3 -60.2 C-13.5 -60.5 -13.5 -60.1 -13.7 -61.7 C-14.0 -63.3 -14.2 -67.2 -14.6 -69.8 C-14.9 -72.5 -15.5 -75.6 -16.0 -77.7 C-16.5 -79.7 -17.1 -81.4 -17.4 -82.3 C-17.8 -83.3 -17.9 -83.1 -18.2 -83.4 C-18.5 -83.7 -18.9 -83.9 -19.3 -84.1 C-19.7 -84.3 -20.2 -84.4 -20.7 -84.3 C-21.2 -84.3 -21.6 -84.3 -22.1 -84.0 C-22.6 -83.8 -23.3 -83.3 -23.7 -82.6 C-24.1 -82.0 -24.5 -84.9 -24.4 -80.1 C-24.3 -75.3 -23.3 -60.3 -23.1 -53.9 C-22.9 -47.5 -23.2 -43.9 -23.3 -41.5 C-23.3 -39.2 -23.3 -40.5 -23.6 -40.0 C-23.9 -39.5 -24.5 -38.8 -25.0 -38.6 C-25.4 -38.4 -25.5 -37.7 -26.5 -38.7 C-27.5 -39.7 -29.7 -43.0 -31.2 -44.6 C-32.8 -46.3 -34.6 -47.7 -35.8 -48.5 C-37.0 -49.4 -37.6 -49.5 -38.5 -49.6 C-39.3 -49.8 -40.1 -49.6 -40.7 -49.4 C-41.4 -49.2 -41.9 -48.7 -42.3 -48.2 C-42.6 -47.7 -42.9 -46.9 -42.9 -46.2 C-42.9 -45.5 -44.8 -48.0 -42.4 -43.9 C-40.0 -39.9 -32.0 -27.3 -28.7 -22.2 C-25.3 -17.1 -24.3 -16.3 -22.3 -13.4 C-20.3 -10.4 -17.7 -6.1 -16.7 -4.4 C-15.7 -2.7 -16.2 -3.9 -16.3 -3.3 C-16.4 -2.6 -16.9 -1.7 -17.2 -0.5 C-17.6 0.7 -18.0 2.4 -18.2 4.0 C-18.3 5.6 -21.2 8.2 -18.2 9.0 C-15.2 9.8 -6.1 9.0 0.0 9.0 C6.1 9.0 15.2 9.8 18.2 9.0 Z"
    const val HAND_POINT_LINE = "M18.2 9.0 C18.2 8.2 18.1 5.6 18.2 4.0 C18.3 2.4 18.6 2.5 18.8 -0.5 C19.0 -3.5 18.6 -9.8 19.3 -13.9 C20.1 -18.1 21.8 -22.1 23.1 -25.5 C24.4 -28.8 25.7 -30.9 27.1 -34.3 C28.6 -37.6 30.9 -43.4 31.6 -45.7 C32.4 -47.9 31.8 -46.5 31.7 -47.5 C31.5 -48.5 31.1 -50.4 30.6 -51.5 C30.2 -52.6 29.6 -53.6 28.9 -54.3 C28.3 -54.9 27.5 -55.1 26.7 -55.1 C25.9 -55.2 24.9 -54.9 24.1 -54.4 C23.3 -53.9 22.6 -52.5 22.0 -52.2 C21.4 -51.8 20.8 -52.0 20.4 -52.2 C20.0 -52.3 19.7 -52.4 19.4 -53.3 C19.1 -54.2 18.9 -56.5 18.5 -57.5 C18.1 -58.4 17.7 -58.5 17.1 -58.8 C16.6 -59.2 16.2 -59.4 15.4 -59.6 C14.7 -59.7 13.5 -59.9 12.7 -59.9 C11.9 -59.9 11.6 -59.9 10.6 -59.5 C9.6 -59.1 7.8 -57.8 6.8 -57.5 C5.7 -57.3 4.9 -57.8 4.3 -58.0 C3.8 -58.2 3.6 -58.2 3.5 -58.6 C3.3 -59.1 3.4 -59.9 3.2 -60.4 C3.0 -61.0 2.7 -61.3 2.3 -61.7 C1.9 -62.1 1.4 -62.4 0.8 -62.7 C0.2 -62.9 -0.5 -63.2 -1.2 -63.3 C-1.9 -63.4 -2.4 -63.5 -3.2 -63.4 C-4.0 -63.4 -5.0 -63.2 -5.8 -63.0 C-6.5 -62.8 -7.0 -62.6 -7.8 -62.0 C-8.5 -61.4 -9.7 -59.9 -10.5 -59.5 C-11.3 -59.1 -12.1 -59.3 -12.6 -59.4 C-13.0 -59.5 -13.1 -59.8 -13.3 -60.2 C-13.5 -60.5 -13.5 -60.1 -13.7 -61.7 C-14.0 -63.3 -14.2 -67.2 -14.6 -69.8 C-14.9 -72.5 -15.5 -75.6 -16.0 -77.7 C-16.5 -79.7 -17.1 -81.4 -17.4 -82.3 C-17.8 -83.3 -17.9 -83.1 -18.2 -83.4 C-18.5 -83.7 -18.9 -83.9 -19.3 -84.1 C-19.7 -84.3 -20.2 -84.4 -20.7 -84.3 C-21.2 -84.3 -21.6 -84.3 -22.1 -84.0 C-22.6 -83.8 -23.3 -83.3 -23.7 -82.6 C-24.1 -82.0 -24.5 -84.9 -24.4 -80.1 C-24.3 -75.3 -23.3 -60.3 -23.1 -53.9 C-22.9 -47.5 -23.2 -43.9 -23.3 -41.5 C-23.3 -39.2 -23.3 -40.5 -23.6 -40.0 C-23.9 -39.5 -24.5 -38.8 -25.0 -38.6 C-25.4 -38.4 -25.5 -37.7 -26.5 -38.7 C-27.5 -39.7 -29.7 -43.0 -31.2 -44.6 C-32.8 -46.3 -34.6 -47.7 -35.8 -48.5 C-37.0 -49.4 -37.6 -49.5 -38.5 -49.6 C-39.3 -49.8 -40.1 -49.6 -40.7 -49.4 C-41.4 -49.2 -41.9 -48.7 -42.3 -48.2 C-42.6 -47.7 -42.9 -46.9 -42.9 -46.2 C-42.9 -45.5 -44.8 -48.0 -42.4 -43.9 C-40.0 -39.9 -32.0 -27.3 -28.7 -22.2 C-25.3 -17.1 -24.3 -16.3 -22.3 -13.4 C-20.3 -10.4 -17.7 -6.1 -16.7 -4.4 C-15.7 -2.7 -16.2 -3.9 -16.3 -3.3 C-16.4 -2.6 -16.9 -1.7 -17.2 -0.5 C-17.6 0.7 -18.0 2.4 -18.2 4.0 C-18.3 5.6 -18.2 8.2 -18.2 9.0"
    const val HAND_FIST_FILL = "M19.2 9.0 C22.4 8.2 19.2 5.6 19.2 4.0 C19.2 2.4 19.2 0.8 19.2 -0.5 C19.2 -1.8 19.0 -1.7 19.3 -3.7 C19.5 -5.6 20.1 -9.0 20.9 -12.1 C21.6 -15.1 21.9 -17.0 23.6 -22.0 C25.4 -26.9 29.9 -37.9 31.2 -41.8 C32.6 -45.6 31.6 -44.2 31.6 -45.1 C31.6 -46.0 31.5 -46.4 31.0 -47.1 C30.5 -47.8 29.9 -48.9 28.9 -49.4 C27.8 -50.0 25.6 -50.0 24.6 -50.5 C23.6 -51.0 23.8 -51.7 22.6 -52.5 C21.5 -53.2 20.1 -54.0 17.9 -54.8 C15.6 -55.7 12.7 -56.7 9.1 -57.5 C5.4 -58.2 -0.3 -59.0 -4.1 -59.2 C-8.0 -59.4 -12.0 -58.9 -14.0 -58.8 C-16.0 -58.6 -15.6 -58.5 -16.2 -58.2 C-16.8 -57.9 -16.9 -58.0 -17.4 -57.2 C-18.0 -56.3 -19.3 -55.4 -19.8 -53.1 C-20.2 -50.9 -19.5 -45.4 -20.1 -43.5 C-20.7 -41.5 -22.4 -42.7 -23.3 -41.4 C-24.1 -40.1 -24.7 -37.3 -25.0 -35.5 C-25.3 -33.8 -25.5 -34.8 -25.0 -30.8 C-24.4 -26.8 -22.5 -16.8 -21.8 -11.7 C-21.0 -6.7 -20.9 -3.1 -20.5 -0.5 C-20.1 2.1 -19.4 2.4 -19.2 4.0 C-19.0 5.6 -22.4 8.2 -19.2 9.0 C-16.0 9.8 -6.4 9.0 0.0 9.0 C6.4 9.0 16.0 9.8 19.2 9.0 Z"
    const val HAND_FIST_LINE = "M19.2 9.0 C19.2 8.2 19.2 5.6 19.2 4.0 C19.2 2.4 19.2 0.8 19.2 -0.5 C19.2 -1.8 19.0 -1.7 19.3 -3.7 C19.5 -5.6 20.1 -9.0 20.9 -12.1 C21.6 -15.1 21.9 -17.0 23.6 -22.0 C25.4 -26.9 29.9 -37.9 31.2 -41.8 C32.6 -45.6 31.6 -44.2 31.6 -45.1 C31.6 -46.0 31.5 -46.4 31.0 -47.1 C30.5 -47.8 29.9 -48.9 28.9 -49.4 C27.8 -50.0 25.6 -50.0 24.6 -50.5 C23.6 -51.0 23.8 -51.7 22.6 -52.5 C21.5 -53.2 20.1 -54.0 17.9 -54.8 C15.6 -55.7 12.7 -56.7 9.1 -57.5 C5.4 -58.2 -0.3 -59.0 -4.1 -59.2 C-8.0 -59.4 -12.0 -58.9 -14.0 -58.8 C-16.0 -58.6 -15.6 -58.5 -16.2 -58.2 C-16.8 -57.9 -16.9 -58.0 -17.4 -57.2 C-18.0 -56.3 -19.3 -55.4 -19.8 -53.1 C-20.2 -50.9 -19.5 -45.4 -20.1 -43.5 C-20.7 -41.5 -22.4 -42.7 -23.3 -41.4 C-24.1 -40.1 -24.7 -37.3 -25.0 -35.5 C-25.3 -33.8 -25.5 -34.8 -25.0 -30.8 C-24.4 -26.8 -22.5 -16.8 -21.8 -11.7 C-21.0 -6.7 -20.9 -3.1 -20.5 -0.5 C-20.1 2.1 -19.4 2.4 -19.2 4.0 C-19.0 5.6 -19.2 8.2 -19.2 9.0"
    const val HAND_FIST_DASH = "M-14.4 -54.1 L-14.3 -48.2 M-3.2 -53.9 L-3.9 -49.5 M10.7 -51.9 L9.8 -47.6 M21.2 -46.7 L20.1 -42.9"
    const val HAND_FIST_THUMB = "M-19.0 -48.6 Q-18.6 -41.2 -19.3 -34.5"
    /** Cuerpo: 0 normal · 1 pensando · 2 saludando. */
    val TORSO = arrayOf(
        "M150 326 C 118 332, 84 358, 70.1 391.9 L68.2 395.5 L66.4 399.1 L64.8 402.7 L63.4 406.3 L62.1 410.0 L61.0 413.6 L60.1 417.4 L59.4 421.2 L58.9 425.1 L58.8 429.1 L58.9 433.2 L59.4 437.3 L60.3 441.4 L61.6 445.5 L63.3 449.5 L65.4 453.3 L67.9 456.9 L70.7 460.2 L73.7 463.1 L76.9 465.7 L80.2 468.0 L83.7 470.0 L87.2 471.7 L90.8 473.2 L94.5 474.4 L98.2 475.5 L101.9 476.3 L105.8 477.1 L109.7 477.6 L113.7 478.1 L117.7 478.4 L121.9 478.7 L126.2 478.8 L130.6 478.8 L135.1 478.7 L139.7 478.5 L144.5 478.2 L149.4 477.8 L154.4 477.4 L159.6 476.8 L 240.4 476.8 L245.6 477.4 L250.6 477.8 L255.5 478.2 L260.3 478.5 L264.9 478.7 L269.4 478.8 L273.8 478.8 L278.1 478.7 L282.3 478.4 L286.3 478.1 L290.3 477.6 L294.2 477.1 L298.1 476.3 L301.8 475.5 L305.5 474.4 L309.2 473.2 L312.8 471.7 L316.3 470.0 L319.8 468.0 L323.1 465.7 L326.3 463.1 L329.3 460.2 L332.1 456.9 L334.6 453.3 L336.7 449.5 L338.4 445.5 L339.7 441.4 L340.6 437.3 L341.1 433.2 L341.2 429.1 L341.1 425.1 L340.6 421.2 L339.9 417.4 L339.0 413.6 L337.9 410.0 L336.6 406.3 L335.2 402.7 L333.6 399.1 L331.8 395.5 L329.9 391.9 C 316 358, 282 332, 250 326 Z",
        "M150 326 C 118 332, 84 358, 70.1 391.9 L68.2 395.5 L66.4 399.1 L64.8 402.7 L63.4 406.3 L62.1 410.0 L61.0 413.6 L60.1 417.4 L59.4 421.2 L58.9 425.1 L58.8 429.1 L58.9 433.2 L59.4 437.3 L66.0 452.0 L82.0 466.0 L110.0 474.0 L150.0 478.0 L199.0 478.0 L 240.4 476.8 L245.6 477.4 L250.6 477.8 L255.5 478.2 L260.3 478.5 L264.9 478.7 L269.4 478.8 L273.8 478.8 L278.1 478.7 L282.3 478.4 L286.3 478.1 L290.3 477.6 L294.2 477.1 L298.1 476.3 L301.8 475.5 L305.5 474.4 L309.2 473.2 L312.8 471.7 L316.3 470.0 L319.8 468.0 L323.1 465.7 L326.3 463.1 L329.3 460.2 L332.1 456.9 L334.6 453.3 L336.7 449.5 L338.4 445.5 L339.7 441.4 L340.6 437.3 L341.1 433.2 L341.2 429.1 L341.1 425.1 L340.6 421.2 L339.9 417.4 L339.0 413.6 L337.9 410.0 L336.6 406.3 L335.2 402.7 L333.6 399.1 L331.8 395.5 L329.9 391.9 C 316 358, 282 332, 250 326 Z",
        "M150 326 C 118 332, 84 358, 70.1 391.9 L68.2 395.5 L66.4 399.1 L64.8 402.7 L63.4 406.3 L62.1 410.0 L61.0 413.6 L60.1 417.4 L59.4 421.2 L58.9 425.1 L58.8 429.1 L58.9 433.2 L59.4 437.3 L60.3 441.4 L61.6 445.5 L63.3 449.5 L65.4 453.3 L67.9 456.9 L70.7 460.2 L73.7 463.1 L76.9 465.7 L80.2 468.0 L83.7 470.0 L87.2 471.7 L90.8 473.2 L94.5 474.4 L98.2 475.5 L101.9 476.3 L105.8 477.1 L109.7 477.6 L113.7 478.1 L117.7 478.4 L121.9 478.7 L126.2 478.8 L130.6 478.8 L135.1 478.7 L139.7 478.5 L144.5 478.2 L149.4 477.8 L154.4 477.4 L159.6 476.8 L 201.0 478.0 L250.0 478.0 L290.0 474.0 L318.0 466.0 L334.0 452.0 L340.6 437.3 L341.1 433.2 L341.2 429.1 L341.1 425.1 L340.6 421.2 L339.9 417.4 L339.0 413.6 L337.9 410.0 L336.6 406.3 L335.2 402.7 L333.6 399.1 L331.8 395.5 L329.9 391.9 C 316 358, 282 332, 250 326 Z"
    )
}
