package com.paulrj.cumulusia.adapter

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.paulrj.cumulusia.AiActivity
import com.paulrj.cumulusia.R
import com.paulrj.cumulusia.SparkleDrawable
import com.paulrj.cumulusia.BrainDrawable
import com.paulrj.cumulusia.StarsDrawable
import com.paulrj.cumulusia.StarName
import com.paulrj.cumulusia.model.ChatMessage
import com.paulrj.cumulusia.ai.ContentReport

class ChatAdapter(
    private val messages: List<ChatMessage>,
    private val getAiAvatarUri: () -> Uri? = { null },
    private val getAiName: () -> String = { "Cumulus IA" },  // nombre elegido para la IA
    private val getUserName: () -> String = { "Tú" }          // nombre elegido por el usuario
) :
    RecyclerView.Adapter<ChatAdapter.ChatViewHolder>() {

    /** 🚩 Tocar la banderita de una respuesta de la IA: (mensaje, la pregunta que la originó, posición). Lo abre MainActivity. */
    var onReport: ((ChatMessage, String, Int) -> Unit)? = null

    // ⚡ Lo que ya se armó una vez se guarda: al subir y bajar por el chat no se vuelve a armar cada burbuja
    //    (el texto con formato, los colores del código, las fotos y la foto de la IA). Antes se rehacía todo cada vez
    //    y con muchos mensajes el chat se pegaba (más en el modo Ingeniero, con código largo y capturas).
    private val textCache = android.util.LruCache<String, CharSequence>(300)
    private val codeColorCache = android.util.LruCache<String, CharSequence>(80)
    private val bmpCache = object : android.util.LruCache<String, android.graphics.Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt().coerceAtLeast(8 * 1024)) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = (value.byteCount / 1024).coerceAtLeast(1)
    }
    private var avatarCache: Pair<String, android.graphics.Bitmap?>? = null
    private fun keyOf(s: String) = "${s.length}:${s.hashCode()}"

    /** Texto con formato y enlaces (guardado: no se vuelve a armar al deslizar). */
    private fun cachedText(text: String, markdown: Boolean): CharSequence {
        val k = (if (markdown) "m" else "u") + keyOf(text)
        textCache.get(k)?.let { return it }
        return withLinks(if (markdown) renderMarkdown(text) else text).also { textCache.put(k, it) }
    }

    /** 🔄 La foto DERECHA, según cómo se sacó (el dato de giro EXIF que guarda la cámara). Sin esto, las fotos sacadas con
     *  el teléfono vertical se veían de lado en la barra del chat y en el chat. */
    private fun rotateByExif(path: String, bmp: android.graphics.Bitmap?): android.graphics.Bitmap? {
        bmp ?: return null
        val rot = runCatching {
            when (android.media.ExifInterface(path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (rot == 0f) return bmp
        val r = runCatching {
            android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(rot) }, true)
        }.getOrNull() ?: return bmp
        if (r !== bmp) bmp.recycle()
        return r
    }

    /** Foto achicada (guardada): [max] = el lado más largo en píxeles. */
    private fun cachedBitmap(path: String, max: Int): android.graphics.Bitmap? {
        val f = java.io.File(path)
        val k = "$path|$max|${f.lastModified()}"
        bmpCache.get(k)?.let { return it }
        val bmp = runCatching {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(path, o)
            var sample = 1
            while (o.outWidth / sample > max || o.outHeight / sample > max * 2) sample *= 2
            rotateByExif(path, android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }))
        }.getOrNull() ?: return null
        bmpCache.put(k, bmp)
        return bmp
    }

    /** Miniatura de un video (guardada). */
    private fun cachedVideoThumb(file: java.io.File, size: Int): android.graphics.Bitmap? {
        val k = "v|${file.path}|$size|${file.lastModified()}"
        bmpCache.get(k)?.let { return it }
        val bmp = runCatching { android.media.ThumbnailUtils.createVideoThumbnail(file, android.util.Size(size, size), null) }.getOrNull() ?: return null
        bmpCache.put(k, bmp)
        return bmp
    }

    /** 🖼️ Tocar una foto del chat: se abre en grande con la ✕ y el lápiz (la ventana de MainActivity). */
    private fun openChatImage(context: Context, path: String) {
        var c: Context? = context
        while (c is android.content.ContextWrapper && c !is com.paulrj.cumulusia.MainActivity) c = c.baseContext
        val act = c as? com.paulrj.cumulusia.MainActivity
        if (act != null) runCatching { act.openChatImage(path) }.onFailure { showFullImage(context, path) }
        else showFullImage(context, path)
    }

    /** 🚩 Banderita dibujada (gris = sin reportar · roja y rellena = ya reportada). */
    private class FlagDrawable(private val color: Int, private val filled: Boolean) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = this@FlagDrawable.color
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
        }
        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            val s = minOf(b.width(), b.height()) * 0.58f
            val left = b.left + (b.width() - s) / 2f
            val top = b.top + (b.height() - s) / 2f
            paint.strokeWidth = s * 0.1f
            paint.style = android.graphics.Paint.Style.STROKE
            canvas.drawLine(left + s * 0.18f, top + s * 0.06f, left + s * 0.18f, top + s * 0.96f, paint)
            val path = android.graphics.Path().apply {
                moveTo(left + s * 0.18f, top + s * 0.1f)
                lineTo(left + s * 0.9f, top + s * 0.1f)
                lineTo(left + s * 0.72f, top + s * 0.32f)
                lineTo(left + s * 0.9f, top + s * 0.56f)
                lineTo(left + s * 0.18f, top + s * 0.56f)
                close()
            }
            paint.style = if (filled) android.graphics.Paint.Style.FILL_AND_STROKE else android.graphics.Paint.Style.STROKE
            canvas.drawPath(path, paint)
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** La pregunta del usuario que originó la respuesta de la posición [position]. */
    private fun questionBefore(position: Int): String {
        var i = position - 1
        while (i >= 0) { messages.getOrNull(i)?.let { if (it.isUser) return it.text }; i-- }
        return ""
    }

    class ChatViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvSender: TextView = view.findViewById(R.id.tvSender)
        val tvContent: TextView = view.findViewById(R.id.tvMessageContent)
        val tvTokenInfo: TextView = view.findViewById(R.id.tvTokenInfo)
        val container: LinearLayout = view.findViewById(R.id.messageContainer)
        val ivAiAvatar: ImageView = view.findViewById(R.id.iv_ai_avatar)

        init {
            // Avatar redondo (recorta la imagen en círculo)
            ivAiAvatar.clipToOutline = true
            ivAiAvatar.background = null   // sin el círculo azul de fondo
            ivAiAvatar.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, outline: android.graphics.Outline) {
                    // Cuadrada con esquinas curvas (igual que la imagen de arriba)
                    outline.setRoundRect(0, 0, v.width, v.height, 14 * v.resources.displayMetrics.density)
                }
            }
        }
        /** 💬 (890) La burbuja: el texto y, debajo, «Mostrar más / Mostrar menos» (solo en tus mensajes largos). */
        val bubble: LinearLayout = LinearLayout(view.context).apply { orientation = LinearLayout.VERTICAL }
        val btnMore: TextView = TextView(view.context).apply {
            textSize = 15f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#B0B0B0"))
            visibility = View.GONE
        }
        init {
            val at = container.indexOfChild(tvContent)
            if (at >= 0) {
                container.removeView(tvContent)
                bubble.addView(tvContent)
                bubble.addView(btnMore, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                container.addView(bubble, at, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            }
        }
        val spaceBetween: Space = view.findViewById(R.id.space_between)
        val codeActions: LinearLayout = view.findViewById(R.id.codeActions)
        val messageActions: LinearLayout = view.findViewById(R.id.messageActions)
        val btnCopy: View = view.findViewById(R.id.btnCopyMessage)
        val btnShare: View = view.findViewById(R.id.btnShareMessage)
        val attachmentsScroll: View = view.findViewById(R.id.messageAttachmentsScroll)
        val attachmentsRow: LinearLayout = view.findViewById(R.id.messageAttachments)
    }

    // Tarjeta de un archivo creado por la IA: tocar = abrir · mantener presionado = compartir
    private fun addDeliveredCard(holder: ChatViewHolder, spec: String) {
        val parts = spec.split("|")
        if (parts.size < 4) return
        val thumb = parts[0]; val uri = Uri.parse(parts[1]); val mime = parts[2]; val name = parts[3]
        val context = holder.itemView.context
        val dp = context.resources.displayMetrics.density
        val open = {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                })
            }.onFailure { Unit /* 🔕 aviso quitado */ }
        }
        val share = {
            runCatching {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }, "Compartir").apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            }
            true
        }
        val isVideo = mime.startsWith("video/"); val isImage = mime.startsWith("image/")
        val bmp = if (thumb.isNotEmpty()) cachedBitmap(thumb, 1400) else null

        val inViewer = isImage && java.io.File(thumb).exists()   // (883)
        if ((isVideo || isImage) && bmp != null) {
            val screenW = context.resources.displayMetrics.widthPixels
            val w = (screenW * 0.78f).toInt()
            val h = (w * bmp.height.toFloat() / bmp.width).toInt().coerceIn((120 * dp).toInt(), (520 * dp).toInt())
            val frame = android.widget.FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(w, h).apply { marginEnd = (8 * dp).toInt(); if (PHOTOS_DOWN) bottomMargin = (10 * dp).toInt() }
                background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 16 * dp; setColor(Color.parseColor("#2C2C2E")) }
                clipToOutline = true
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                // 🖼️ (883) una imagen creada por la IA se abre en el visor de Cumulus (con doble toque para agrandar); un video, como siempre
                setOnClickListener { if (inViewer) openChatImage(context, thumb) else open() }
                setOnLongClickListener { share() }
            }
            frame.addView(ImageView(context).apply {
                setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = android.widget.FrameLayout.LayoutParams(-1, -1)
            })
            if (isVideo) frame.addView(TextView(context).apply {
                text = "▶"; textSize = 26f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
                background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Color.parseColor("#99000000")) }
                layoutParams = android.widget.FrameLayout.LayoutParams((60 * dp).toInt(), (60 * dp).toInt(), Gravity.CENTER)
            })
            holder.attachmentsRow.addView(frame)
            return
        }
        // Documento (Word, PDF, texto...) u otro archivo: tarjeta con ícono y nombre
        val icon = when {
            mime.contains("word") -> "📝"; mime.contains("pdf") -> "📕"; isVideo -> "🎬"; isImage -> "🖼️"; else -> "📄"
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * dp).toInt(), (12 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams((context.resources.displayMetrics.widthPixels * 0.78f).toInt(), -2)
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 16 * dp; setColor(Color.parseColor("#1C1C1E")); setStroke((1.2f * dp).toInt(), Color.parseColor("#3D5AFE"))
            }
            setOnClickListener { open() }
            setOnLongClickListener { share() }
        }
        card.addView(TextView(context).apply { text = icon; textSize = 30f })
        card.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((12 * dp).toInt(), 0, 0, 0)
            addView(TextView(context).apply { text = name; textSize = 14f; setTextColor(Color.WHITE); maxLines = 2 })
            addView(TextView(context).apply {
                text = "Toca para abrir · mantén presionado para compartir"; textSize = 11f; setTextColor(Color.parseColor("#8E8E93"))
            })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        holder.attachmentsRow.addView(card)
    }

    // Imagen grande en la respuesta de la IA (carrusel horizontal si hay varias)
    private fun addLargeAiImage(holder: ChatViewHolder, path: String) {
        val context = holder.itemView.context
        val dp = context.resources.displayMetrics.density
        val bmp = cachedBitmap(path, 1400) ?: return
        val screenW = context.resources.displayMetrics.widthPixels
        val w = (screenW * 0.78f).toInt()
        val h = (w * bmp.height.toFloat() / bmp.width).toInt().coerceIn((120 * dp).toInt(), (560 * dp).toInt())
        val iv = ImageView(context).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(w, h).apply { marginEnd = (8 * dp).toInt(); if (PHOTOS_DOWN) bottomMargin = (10 * dp).toInt() }
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 16 * dp; setColor(Color.parseColor("#2C2C2E")) }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            setOnClickListener { openChatImage(context, path) }   // 🖼️ grande, con ✕ y lápiz
        }
        holder.attachmentsRow.addView(iv)
    }

    private fun showFullImage(context: Context, path: String) {
        // (se abre achicada a 2048 px como mucho: una imagen 8K entera no se puede dibujar en pantalla)
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
        val bmp = rotateByExif(path, android.graphics.BitmapFactory.decodeFile(path,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })) ?: return
        val dialog = android.app.Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.setContentView(ImageView(context).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.BLACK)
            setOnClickListener { dialog.dismiss() }
        })
        dialog.show()
    }

    /** (940) Las fotos que ya van junto a su resultado. */
    private fun rowPhotos(message: ChatMessage): Set<String> {
        if (findCodeBlocks(message.text).isNotEmpty() || message.attachments.any { it.startsWith(CODE_FILE) }) return emptySet()
        val parts = linkParts(message.text, message.attachments)
        return (if (parts != null) parts.mapNotNull { it.photo } else newsRows(message.text, message.attachments)?.mapNotNull { it.first }).orEmpty().toSet()
    }

    // 📎 Miniaturas de los adjuntos enviados en el mensaje
    private fun bindAttachments(holder: ChatViewHolder, message: ChatMessage) {
        holder.attachmentsRow.removeAllViews()
        if (message.attachments.isEmpty()) {
            holder.attachmentsScroll.visibility = View.GONE
            return
        }
        // 📰 (882) las fotos que van con su noticia no se repiten arriba
        val inRows = if (message.isUser) emptySet() else rowPhotos(message)
        val onTop = message.attachments.filter { it !in inRows && !it.startsWith(CODE_FILE) }   // (912) los archivos de una app van debajo del texto
        if (onTop.isEmpty()) {
            holder.attachmentsScroll.visibility = View.GONE
            return
        }
        holder.attachmentsScroll.visibility = View.VISIBLE
        holder.attachmentsRow.orientation = if (PHOTOS_DOWN && !message.isUser) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL   // (940)
        val context = holder.itemView.context
        val dp = context.resources.displayMetrics.density
        val size = (72 * dp).toInt()
        onTop.forEach { path ->
            // 📦 Archivo entregado por la IA (video, imagen o documento): tarjeta para abrir / compartir
            if (path.startsWith("deliver:")) {
                addDeliveredCard(holder, path.removePrefix("deliver:"))
                return@forEach
            }
            val file = java.io.File(path)
            val ext = file.extension.lowercase()
            val isImage = ext in setOf("jpg", "jpeg", "jpe", "jfif", "pjpeg", "png", "webp", "bmp", "gif", "heic", "heif", "avif", "ico", "wbmp", "dng", "cr2", "nef", "arw", "raf", "orf", "rw2")
            // 🖼️ Imágenes de la IA (noticias, clima, imágenes creadas): grandes y se abren al tocarlas
            if (!message.isUser && isImage) {
                addLargeAiImage(holder, path)
                return@forEach
            }
            val isVideo = ext in setOf("mp4", "mkv", "webm", "3gp", "mov", "avi")
            val isAudio = ext in setOf("wav", "mp3", "flac", "m4a", "ogg", "aac", "opus")
            val frame = android.widget.FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = (6 * dp).toInt() }
                background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 12 * dp
                    setColor(Color.parseColor("#2C2C2E"))
                }
                clipToOutline = true
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            }
            val bmp = when {
                isImage -> cachedBitmap(path, size * 2)
                isVideo -> cachedVideoThumb(file, size)
                else -> null
            }
            // 🖼️ Tocar tu foto la abre en grande (✕ a la izquierda, lápiz a la derecha para marcarla)
            if (isImage) frame.setOnClickListener { openChatImage(context, path) }
            if (bmp != null) {
                frame.addView(ImageView(context).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = android.widget.FrameLayout.LayoutParams(size, size)
                })
            } else {
                frame.addView(TextView(context).apply {
                    text = (if (isAudio) "🎵" else "📄") + "\n" + file.extension.uppercase().take(5)
                    gravity = Gravity.CENTER
                    textSize = 12f
                    setTextColor(Color.WHITE)
                    layoutParams = android.widget.FrameLayout.LayoutParams(size, size)
                })
            }
            if (isVideo) {
                frame.addView(ImageView(context).apply {
                    setImageResource(android.R.drawable.ic_media_play)
                    setColorFilter(Color.WHITE)
                    layoutParams = android.widget.FrameLayout.LayoutParams(
                        (26 * dp).toInt(), (26 * dp).toInt(), Gravity.CENTER
                    )
                })
            }
            holder.attachmentsRow.addView(frame)
        }
    }

    private data class CodeBlock(val language: String, val code: String)

    // Convierte el formato de la IA (**negrita**, *cursiva*, # títulos, `código`, viñetas)
    // en texto con estilo, sin mostrar los asteriscos
    // ========================================================================
    // 🔗 ENLACES TOCABLES: https://… en las respuestas (YouTube, fuentes, ofertas…) se abren al tocarlos.
    //    Se abren en la app que corresponde (un enlace de YouTube abre la app de YouTube) y el texto
    //    se puede seguir seleccionando y copiando con un toque largo, como antes.
    // ========================================================================
    private class OpenLinkSpan(val url: String) : android.text.style.ClickableSpan() {
        override fun onClick(widget: View) {
            val ctx = widget.context
            // ▶️ (17-dic-2026, YtMiniPlayer.YT_IN_APP) un video de YouTube se ve DENTRO de Cumulus, en una miniatura
            //    (los demás enlaces —búsquedas, transporte, vuelos, fuentes…— se abren como siempre)
            var c: android.content.Context? = ctx
            while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
            val act = c as? android.app.Activity
            if (act != null && runCatching { com.paulrj.cumulusia.ui.YtMiniPlayer.tryOpen(act, url) }.getOrDefault(false)) return
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (t: Throwable) {
                Toast.makeText(ctx, "No hay una app para abrir este enlace", Toast.LENGTH_SHORT).show()
            }
        }

        override fun updateDrawState(ds: android.text.TextPaint) {
            // 🔗 Celeste, como la «C» de Cumulus. (Se quita el degradado de colores del texto —el que pone StarText
            //    en la letra de todo el mensaje— solo en el enlace: antes lo tapaba y salían del mismo magenta)
            ds.shader = null
            ds.color = LINK_COLOR
            ds.isUnderlineText = true
        }

        // (el mismo celeste de las letras de la app, medido en tus capturas: #26D2FF)
        companion object { val LINK_COLOR: Int = Color.parseColor("#26D2FF") }
    }

    /** Tocar un enlace lo abre; tocar el resto del texto o mantenerlo presionado sigue seleccionando, como siempre. */
    private object LinkSelectMovement : android.text.method.ArrowKeyMovementMethod() {
        override fun onTouchEvent(widget: TextView, buffer: android.text.Spannable, event: android.view.MotionEvent): Boolean {
            if (event.action == android.view.MotionEvent.ACTION_UP && widget.selectionStart == widget.selectionEnd) {
                val layout = widget.layout
                if (layout != null) {
                    val x = event.x - widget.totalPaddingLeft + widget.scrollX
                    val y = event.y.toInt() - widget.totalPaddingTop + widget.scrollY
                    val line = layout.getLineForVertical(y)
                    if (x >= layout.getLineLeft(line) && x <= layout.getLineRight(line)) {
                        val off = layout.getOffsetForHorizontal(line, x)
                        val link = buffer.getSpans(off, off, OpenLinkSpan::class.java).firstOrNull()
                        if (link != null) {
                            link.onClick(widget)
                            return true
                        }
                    }
                }
            }
            return super.onTouchEvent(widget, buffer, event)
        }
    }

    private val urlRegex = Regex("https?://[^\\s<>\"«»]+")

    /** 📞 Teléfonos de los locales: «📞 +56 2 2345 6789» se toca para llamar */
    private val phoneRegex = Regex("📞\\s*(\\+?\\d[\\d ()./-]{5,}\\d)")

    /** Marca cada https://… del texto como enlace tocable, y cada 📞 teléfono para llamar. */
    /** (892) Sin la puntuación del final; el «)» se queda si es del enlace («…/wiki/Mercurio_(planeta)»). */
    private fun trimUrl(raw: String): String {
        var u = raw
        while (u.isNotEmpty()) {
            val c = u.last()
            if (c == ')' && u.count { it == '(' } >= u.count { it == ')' }) break
            if (c !in ".,;:)!?»\"'") break
            u = u.dropLast(1)
        }
        return u
    }

    private fun withLinks(text: CharSequence): CharSequence {
        if (!text.contains("http") && !text.contains("📞")) return text
        val out = android.text.SpannableStringBuilder(text)
        for (m in urlRegex.findAll(text)) {
            val url = trimUrl(m.value)
            if (url.length < 12) continue
            out.setSpan(OpenLinkSpan(url), m.range.first, m.range.first + url.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        for (m in phoneRegex.findAll(text)) {
            val g = m.groups[1] ?: continue
            val digits = g.value.filter { it.isDigit() || it == '+' }
            if (digits.count { it.isDigit() } < 7) continue
            // Abre el teléfono con el número listo (no llama solo: tú tocas llamar)
            out.setSpan(OpenLinkSpan("tel:$digits"), g.range.first, g.range.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return out
    }

    /** El texto se puede seleccionar Y sus enlaces se pueden tocar. */
    private fun enableLinks(tv: TextView) {
        tv.setTextIsSelectable(true)
        tv.movementMethod = LinkSelectMovement
    }

    private fun renderMarkdown(raw: String, fullLinks: Boolean = false): CharSequence {   // (893) fullLinks: al copiar, compartir o descargar va la dirección completa
        // 🎭 las etiquetas de emoción del avatar ([alegria], [mirar:arriba]…) no se muestran, copian ni descargan
        val text = com.paulrj.cumulusia.ui.AvatarMood.stripTags(raw)
        val out = android.text.SpannableStringBuilder()
        val codeRegex = Regex("```[\\w+#.-]*[ \\t]*\\r?\\n?(.*?)```", RegexOption.DOT_MATCHES_ALL)
        var last = 0
        for (m in codeRegex.findAll(text)) {
            appendInlineBlock(out, text.substring(last, m.range.first), fullLinks)
            val start = out.length
            out.append(m.groupValues[1].trimEnd())
            out.setSpan(android.text.style.TypefaceSpan("monospace"), start, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            out.setSpan(android.text.style.ForegroundColorSpan(Color.parseColor("#8C9EFF")), start, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            out.append("\n")
            last = m.range.last + 1
        }
        appendInlineBlock(out, text.substring(last), fullLinks)
        while (out.isNotEmpty() && out[out.length - 1] == '\n') out.delete(out.length - 1, out.length)
        return out
    }

    private fun appendInlineBlock(out: android.text.SpannableStringBuilder, block: String, fullLinks: Boolean = false) {
        val lines = block.split("\n")
        lines.forEachIndexed { idx, raw ->
            var line = raw
            var header = 0
            Regex("^\\s*(#{1,6})\\s+").find(line)?.let { header = it.groupValues[1].length; line = line.substring(it.range.last + 1) }
            Regex("^(\\s*)[-*+]\\s+").find(line)?.let { line = it.groupValues[1] + "• " + line.substring(it.range.last + 1) }
            val lineStart = out.length
            // 🔗 (893) el enlace de una noticia: se ve «🔗 Leer la noticia» y al tocarlo se abre en el diario
            val news = com.paulrj.cumulusia.ai.NewsPhotos.readLink(line)
            if (news != null && fullLinks) out.append("🔗 ").append(news.first).append(": ").append(news.second)
            else if (news != null) {
                out.append("🔗 ").append(news.first)
                out.setSpan(OpenLinkSpan(news.second), lineStart, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else appendInline(out, line)
            if (header > 0) {
                out.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), lineStart, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(android.text.style.RelativeSizeSpan(if (header <= 2) 1.2f else 1.1f), lineStart, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (idx < lines.lastIndex) out.append("\n")
        }
    }

    private fun appendInline(out: android.text.SpannableStringBuilder, line: String) {
        val token = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__|`([^`]+)`|(?<![\\w*])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![\\w*])|(?<!\\w)_(?!\\s)(.+?)(?<!\\s)_(?!\\w)")
        var last = 0
        for (m in token.findAll(line)) {
            out.append(line.substring(last, m.range.first).replace("**", ""))
            val g = m.groupValues
            val start = out.length
            when {
                g[1].isNotEmpty() || g[2].isNotEmpty() -> {
                    out.append(g[1].ifEmpty { g[2] })
                    out.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                g[3].isNotEmpty() -> {
                    out.append(g[3])
                    out.setSpan(android.text.style.TypefaceSpan("monospace"), start, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                else -> {
                    out.append(g[4].ifEmpty { g[5] })
                    out.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.ITALIC), start, out.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            last = m.range.last + 1
        }
        out.append(line.substring(last).replace("**", ""))   // asteriscos sueltos sin pareja
    }

    // Encuentra los bloques ```lenguaje ... ``` que escribió la IA
    private fun findCodeBlocks(text: String): List<CodeBlock> =
        Regex("```([\\w+#.-]*)[ \\t]*(?:[^\\n`]*)\\r?\\n(.*?)```", RegexOption.DOT_MATCHES_ALL)   // (con o sin nombre de archivo al lado)
            .findAll(text)
            .map { CodeBlock(it.groupValues[1].trim(), it.groupValues[2].trimEnd()) }
            .filter { it.code.isNotBlank() }
            .toList()

    private fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        Unit /* 🔕 aviso quitado */
    }

    private fun shareText(context: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(send, "Compartir respuesta").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    // ================= ⬇️ DESCARGAS =================
    private fun saveToDownloads(context: Context, name: String, mime: String, bytes: ByteArray): Boolean =
        saveStreamToDownloads(context, name, mime) { it.write(bytes) }

    // Imágenes → Pictures/CumulusIA (galería) · Videos → Movies/CumulusIA (galería) · lo demás → Descargas/CumulusIA
    private fun saveStreamToDownloads(context: Context, name: String, mime: String, write: (java.io.OutputStream) -> Unit): Boolean = runCatching {
        val (collection, folder) = when {
            mime.startsWith("image/") -> android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI to android.os.Environment.DIRECTORY_PICTURES
            mime.startsWith("video/") -> android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI to android.os.Environment.DIRECTORY_MOVIES
            else -> android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI to android.os.Environment.DIRECTORY_DOWNLOADS
        }
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime)
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "$folder/CumulusIA")
        }
        val uri = context.contentResolver.insert(collection, values) ?: return@runCatching false
        context.contentResolver.openOutputStream(uri)?.use { write(it) } ?: return@runCatching false
        // 🔔 Aviso en la barra de notificaciones (tocarlo abre el archivo)
        com.paulrj.cumulusia.manager.SavedFileNotifier.notify(context, uri, name, mime)
        true
    }.getOrDefault(false)

    private fun folderLabel(mime: String) = when {
        mime.startsWith("image/") -> "tu galería (Pictures/CumulusIA)"
        mime.startsWith("video/") -> "tu galería (Movies/CumulusIA)"
        else -> "Descargas/CumulusIA"
    }

    private fun codeExtension(language: String): String = when (language.lowercase()) {
        "kotlin", "kt" -> "kt"; "java" -> "java"; "python", "py" -> "py"; "javascript", "js" -> "js"; "typescript", "ts" -> "ts"
        "html" -> "html"; "css" -> "css"; "json" -> "json"; "xml" -> "xml"; "c" -> "c"; "cpp", "c++" -> "cpp"; "csharp", "cs", "c#" -> "cs"
        "go" -> "go"; "rust", "rs" -> "rs"; "swift" -> "swift"; "dart" -> "dart"; "php" -> "php"; "ruby", "rb" -> "rb"
        "bash", "sh", "shell" -> "sh"; "sql" -> "sql"; "yaml", "yml" -> "yml"; "gradle", "groovy" -> "gradle"; "markdown", "md" -> "md"
        else -> "txt"
    }

    /** Descarga lo que entregó la IA: sus archivos (video, imagen, documento) o, si es solo texto, el texto como .txt */
    private fun downloadMessage(context: Context, message: ChatMessage, cleanText: String) {
        var saved = 0; var already = 0; val where = linkedSetOf<String>()
        message.attachments.forEach { a ->
            if (a.startsWith("deliver:")) {
                val parts = a.removePrefix("deliver:").split("|")
                if (parts.size < 4) return@forEach
                val uri = Uri.parse(parts[1]); val mime = parts[2]; val name = parts[3]
                // Archivos antiguos que ya estaban guardados en el teléfono
                if (uri.authority?.startsWith("media") == true) { already++; return@forEach }
                val ok = saveStreamToDownloads(context, name, mime) { out ->
                    context.contentResolver.openInputStream(uri)?.use { it.copyTo(out) }
                }
                if (ok) { saved++; where += folderLabel(mime) }
            } else {
                val f = java.io.File(a)
                if (!f.exists()) return@forEach
                val ext = f.extension.lowercase()
                val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
                if (saveStreamToDownloads(context, f.name, mime) { out -> f.inputStream().use { it.copyTo(out) } }) { saved++; where += folderLabel(mime) }
            }
        }
        if (saved == 0 && already == 0) {
            val name = "respuesta_" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date()) + ".txt"
            if (saveToDownloads(context, name, "text/plain", cleanText.toByteArray(Charsets.UTF_8))) { saved++; where += folderLabel("text/plain") }
        }
        val msg = when {
            saved > 0 -> "⬇️ Guardado en " + where.joinToString(" y ") + (if (saved > 1) " ($saved archivos)" else "")
            already > 0 -> "✅ Ya estaba guardado en tu teléfono"
            else -> "No se pudo descargar"
        }
        Unit /* 🔕 aviso quitado */
    }

    private fun bindActions(holder: ChatViewHolder, message: ChatMessage, position: Int = -1) {
        val context = holder.itemView.context
        val isFinalAiReply = !message.isUser && message.text.isNotBlank() &&
            message.text != "Pensando" && !message.text.startsWith("Pensando")

        // 🖼️ Respuesta de la IA que es solo una imagen o archivo: igual se puede reportar
        val aiMediaOnly = !message.isUser && message.text.isBlank() && message.attachments.isNotEmpty()

        holder.codeActions.removeAllViews()
        if (!isFinalAiReply && !aiMediaOnly) {
            holder.messageActions.visibility = View.GONE
            holder.codeActions.visibility = View.GONE
            return
        }

        holder.messageActions.visibility = View.VISIBLE
        // Copiar, compartir y descargar solo cuando hay texto (se vuelven a mostrar al reciclar la fila)
        val textActions = if (aiMediaOnly) View.GONE else View.VISIBLE
        holder.btnCopy.visibility = textActions
        holder.btnShare.visibility = textActions
        (holder.btnShare.parent as? LinearLayout)?.findViewWithTag<View>("btn_download")?.visibility = textActions
        // Se copia/comparte sin los asteriscos del formato
        val cleanText by lazy { renderMarkdown(message.text, fullLinks = true).toString() }   // (solo se arma si tocas copiar, compartir o descargar)
        holder.btnCopy.setOnClickListener { copyToClipboard(context, "Cumulus IA", cleanText) }
        holder.btnShare.setOnClickListener { shareText(context, cleanText) }
        // ⬇️ Botón de descarga (gris, mismo estilo que copiar y compartir)
        val actionsRow = holder.btnShare.parent as? LinearLayout
        var btnDownload = actionsRow?.findViewWithTag<View>("btn_download")
        if (actionsRow != null && btnDownload == null) {
            btnDownload = android.widget.ImageButton(context).apply {
                tag = "btn_download"
                setImageResource(R.drawable.ic_action_download)
                contentDescription = "Descargar"
                scaleType = ImageView.ScaleType.CENTER
                imageTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#9A9A9A"))
                val ta = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
                background = ta.getDrawable(0); ta.recycle()
                val d = context.resources.displayMetrics.density
                layoutParams = LinearLayout.LayoutParams((36 * d).toInt(), (36 * d).toInt()).apply { marginStart = (6 * d).toInt() }
            }
            actionsRow.addView(btnDownload)
        }
        btnDownload?.setOnClickListener { downloadMessage(context, message, cleanText) }
        btnDownload?.visibility = textActions

        // 🚩 Reportar esta respuesta (Google Play: contenido generado por IA): roja si ya la reportaste
        var btnReport = actionsRow?.findViewWithTag<android.widget.ImageButton>("btn_report")
        if (actionsRow != null && btnReport == null) {
            btnReport = android.widget.ImageButton(context).apply {
                tag = "btn_report"
                contentDescription = "Reportar respuesta"
                scaleType = ImageView.ScaleType.CENTER
                val ta = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
                background = ta.getDrawable(0); ta.recycle()
                val d = context.resources.displayMetrics.density
                layoutParams = LinearLayout.LayoutParams((36 * d).toInt(), (36 * d).toInt()).apply { marginStart = (6 * d).toInt() }
            }
            actionsRow.addView(btnReport)
        }
        val reported = ContentReport.isReported(context, ContentReport.key(message.timestamp, message.text))
        btnReport?.setImageDrawable(FlagDrawable(Color.parseColor(if (reported) "#FF453A" else "#9A9A9A"), reported))
        btnReport?.contentDescription = if (reported) "Respuesta reportada" else "Reportar respuesta"
        btnReport?.setOnClickListener {
            val pos = holder.bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION } ?: position
            onReport?.invoke(message, questionBefore(pos), pos)
        }
        if (aiMediaOnly) { holder.codeActions.visibility = View.GONE; return }

        // Si la respuesta trae código, se arma por partes: texto normal + cuadros de código
        val blocks = findCodeBlocks(message.text)
        // 📰 (882) noticias: imagen, noticia, imagen, noticia…
        // 🔘 (898) cada canción, noticia, local o enlace con SUS botones de copiar, compartir y descargar
        val files = if (message.isUser) emptyList() else message.attachments.filter { it.startsWith(CODE_FILE) }   // 🧭 (912)
        val parts = if (blocks.isEmpty() && files.isEmpty()) linkParts(message.text, message.attachments) else null
        if (parts != null) {
            holder.tvContent.visibility = View.GONE
            holder.codeActions.visibility = View.VISIBLE
            holder.codeActions.setPadding(0, 0, 0, 0)
            addParts(holder.codeActions, lastWithoutButtons(parts), context.resources.displayMetrics.density)
            return
        }
        val news = if (blocks.isEmpty() && files.isEmpty()) newsRows(message.text, message.attachments) else null
        if (news != null) {
            holder.tvContent.visibility = View.GONE
            holder.codeActions.visibility = View.VISIBLE
            holder.codeActions.setPadding(0, 0, 0, 0)
            val dens = context.resources.displayMetrics.density
            news.forEach { (photo, line) ->
                if (photo != null) addNewsPhoto(holder.codeActions, photo, dens)
                addTextSegment(holder.codeActions, line, dens)
            }
            return
        }
        if (blocks.isEmpty() && files.isEmpty()) {
            holder.codeActions.visibility = View.GONE
            return
        }
        holder.tvContent.visibility = View.GONE
        holder.codeActions.visibility = View.VISIBLE
        holder.codeActions.setPadding(0, 0, 0, 0)
        val density = context.resources.displayMetrics.density
        // 🗂️ (```kotlin MainActivity.kt → lenguaje y nombre del archivo; el código va en la tarjeta)
        val codeRegex = Regex("```([\\w+#.-]*)[ \\t]*([^\\n`]*)\\r?\\n?(.*?)```", RegexOption.DOT_MATCHES_ALL)
        var last = 0
        for (m in codeRegex.findAll(message.text)) {
            val before = message.text.substring(last, m.range.first)
            addLinkedText(holder.codeActions, before, density)
            val rest = m.groupValues[2].trim()
            val nameAfterLang = rest.takeIf { fileNameRx.matches(it) }
            // (si lo que venía al lado del lenguaje no era un nombre de archivo, es parte del código)
            val code = (if (nameAfterLang == null && rest.isNotEmpty()) rest + "\n" + m.groupValues[3] else m.groupValues[3]).trimEnd()
            if (code.isNotBlank()) {
                val lang = m.groupValues[1].trim()
                val name = codeFileName(lang, nameAfterLang, before)
                holder.codeActions.addView(buildCodeFileCard(context, lang, code, name, density))
            }
            last = m.range.last + 1
        }
        addLinkedText(holder.codeActions, message.text.substring(last), density, end = true)
        files.forEach { addProjectFile(holder.codeActions, it.removePrefix(CODE_FILE), density) }   // 🧭 (912)
    }

    /** 🧭 (912) Un archivo de la app que hizo la nube («dónde está|su ruta en el proyecto|N, R o Z»): tarjeta con su carpeta. */
    private fun addProjectFile(container: LinearLayout, spec: String, density: Float) {
        val parts = spec.split("|")
        if (parts.size < 3) return
        if (parts[2] == "V") { addPreviewCard(container, parts[1], density); return }   // 📱 (914)
        val f = java.io.File(parts[0])
        if (!f.isFile) return
        val context = container.context
        val name = parts[1].substringAfterLast('/')
        if (parts[2] == "Z") {
            // el .zip con todo: al tocarlo, Descargar o Compartir
            container.addView(buildCodeFileCard(context, "zip", "", name, density, place = tr(context, "Todos los archivos, cada uno en su carpeta"),
                onTap = { v -> showFileMenu(context, v, f, name, "application/zip") }))
            return
        }
        val folder = parts[1].substringBeforeLast('/', "").ifEmpty { "/" }
        val what = tr(context, if (parts[2] == "N") "Nuevo" else "Reemplazar")
        val count = parts.getOrNull(3)?.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()   // (913) líneas agregadas y quitadas
        // 🔬 (913) un archivo muy grande (miles de líneas) no se abre en pantalla ni se copia (el teléfono se pega): Descargar o Compartir
        if (f.length() > BIG_FILE) {
            container.addView(buildCodeFileCard(context, name.substringAfterLast('.', ""), "", name, density, place = "$what · 📁 $folder$count",
                onTap = { v -> showFileMenu(context, v, f, name, "text/plain") }))
            return
        }
        container.addView(buildCodeFileCard(context, name.substringAfterLast('.', ""), "", name, density, place = "$what · 📁 $folder$count",
            read = { runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("") }))
    }

    /** 📱 (914) «Ver maqueta» / «Ver la página»: el botón para ver la app que hizo la nube, sin escribir nada. */
    private fun addPreviewCard(container: LinearLayout, kind: String, density: Float) {
        val context = container.context
        val dp = { v: Int -> (v * density).toInt() }
        val g = com.paulrj.cumulusia.ai.AppGuide
        val app = kind == "app"
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(16), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 18 * density
                setColor(Color.parseColor("#1C1C1E"))
                setStroke(dp(2), Color.parseColor("#E040FB"))
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(6); bottomMargin = dp(6); marginStart = dp(4); marginEnd = dp(4) }
            contentDescription = tr(context, if (app) g.SEE_APP else g.SEE_WEB)
        }
        card.addView(TextView(context).apply { text = if (app) "📱" else "🖥️"; textSize = 30f; gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(dp(54), dp(54)) })
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        texts.addView(TextView(context).apply {
            text = tr(context, if (app) g.SEE_APP else g.SEE_WEB)
            textSize = 19f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#E040FB"))
        })
        texts.addView(TextView(context).apply {
            text = tr(context, if (app) g.SEE_APP_HINT else g.SEE_WEB_HINT)
            textSize = 13f
            setTextColor(Color.parseColor("#C8C8C8"))
            setPadding(0, dp(4), 0, 0)
        })
        card.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val ta = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        card.foreground = ta.getDrawable(0); ta.recycle()
        card.setOnClickListener { runCatching { com.paulrj.cumulusia.AiActivity.onOpenPreview?.invoke("nube_$kind") } }
        container.addView(card)
    }

    private fun showFileMenu(context: Context, anchor: View, f: java.io.File, name: String, mime: String) {
        val menu = android.widget.PopupMenu(context, anchor)
        menu.menu.add(0, 1, 0, tr(context, "Descargar"))
        menu.menu.add(0, 2, 1, tr(context, "Compartir"))
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> saveStreamToDownloads(context, name, if (mime == "text/plain" && !name.endsWith(".txt")) "application/octet-stream" else mime) { out -> f.inputStream().use { it.copyTo(out) } }
                2 -> runCatching {
                    val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = mime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }, null).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
                }
            }
            true
        }
        menu.show()
    }

    // ---------- 🔘 (898) BOTONES DE CADA RESULTADO (copiar · compartir · descargar solo ESE) ----------
    private fun addLinkedText(container: LinearLayout, raw: String, density: Float, end: Boolean = false) {
        val parts = linkParts(raw, emptyList())
        if (parts == null) addTextSegment(container, raw, density) else addParts(container, if (end) lastWithoutButtons(parts) else parts, density)
    }

    private fun addParts(container: LinearLayout, parts: List<LinkPart>, density: Float) {
        parts.forEach { p ->
            if (p.photo != null) addNewsPhoto(container, p.photo, density)
            addTextSegment(container, p.text, density)
            if (p.item) addItemButtons(container, p, density)
        }
    }

    /** Los mismos tres botones grises de abajo, pero de un solo resultado. */
    private fun addItemButtons(container: LinearLayout, part: LinkPart, density: Float) {
        val context = container.context
        val ripple = android.util.TypedValue().also {
            context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true)
        }.resourceId
        val gray = android.content.res.ColorStateList.valueOf(Color.parseColor("#9A9A9A"))
        val clean by lazy { itemText(renderMarkdown(part.text, fullLinks = true).toString()) }   // (con la dirección completa del enlace)
        fun button(icon: Int, name: String, first: Boolean, action: () -> Unit) = ImageView(context).apply {
            setImageResource(icon)
            contentDescription = tr(context, name)
            scaleType = ImageView.ScaleType.CENTER
            imageTintList = gray
            if (ripple != 0) setBackgroundResource(ripple)
            layoutParams = LinearLayout.LayoutParams((36 * density).toInt(), (36 * density).toInt()).apply { if (!first) marginStart = (6 * density).toInt() }
            setOnClickListener { action() }
        }
        container.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = (6 * density).toInt() }
            addView(button(R.drawable.ic_action_copy, "Copiar", true) { copyToClipboard(context, "Cumulus IA", clean) })
            addView(button(R.drawable.ic_action_share, "Compartir", false) { shareText(context, clean) })
            addView(button(R.drawable.ic_action_download, "Descargar", false) { downloadItem(context, part.save, clean) })
        })
    }

    /** ⬇️ Guarda ese resultado: su foto o carátula en la galería y su texto con el enlace en Descargas (.txt). */
    private fun downloadItem(context: Context, photo: String?, clean: String) {
        Thread {
            runCatching {
                val name = itemFileName(clean)
                val f = photo?.let { java.io.File(it) }?.takeIf { it.exists() }
                if (f != null) {
                    val ext = f.extension.lowercase()
                    val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "image/jpeg"
                    saveStreamToDownloads(context, "$name.$ext", mime) { out -> f.inputStream().use { it.copyTo(out) } }
                }
                saveToDownloads(context, "$name.txt", "text/plain", clean.toByteArray(Charsets.UTF_8))
            }.onFailure { android.util.Log.e("ChatAdapter", "No se pudo descargar el resultado", it) }
        }.start()
    }

    private val photoPool = java.util.concurrent.ThreadPoolExecutor(2, 2, 10L, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue<Runnable>()).apply { allowCoreThreadTimeOut(true) }

    /** (892) Pone la foto en [iv]: al tiro si ya estaba abierta; si no, la abre fuera del hilo de la pantalla. */
    private fun loadPhoto(iv: ImageView, path: String, max: Int) {
        bmpCache.get("$path|$max|${java.io.File(path).lastModified()}")?.let { iv.setImageBitmap(it); return }
        photoPool.execute {
            val bmp = runCatching { cachedBitmap(path, max) }.getOrNull() ?: return@execute
            iv.post { iv.setImageBitmap(bmp) }
        }
    }

    /** 🖼️ (882) La foto de una noticia, a todo el ancho, justo encima de su texto. Tocarla la abre en grande. */
    private fun addNewsPhoto(container: LinearLayout, path: String, density: Float) {
        val context = container.context
        // (892) aquí solo se mide; la foto se abre aparte (abrir 15 seguidas daba un tirón al mostrar las noticias)
        val size = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { android.graphics.BitmapFactory.decodeFile(path, size) }
        if (size.outWidth <= 0 || size.outHeight <= 0) return
        val side = (4 * density).toInt()
        val w = context.resources.displayMetrics.widthPixels - 4 * side
        val h = (w * size.outHeight.toFloat() / size.outWidth).toInt().coerceIn((120 * density).toInt(), (420 * density).toInt())
        container.addView(ImageView(context).apply {
            loadPhoto(this, path, 1000)
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h).apply {
                topMargin = (14 * density).toInt(); marginStart = side; marginEnd = side
            }
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 16 * density; setColor(Color.parseColor("#2C2C2E")) }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            setOnClickListener { openChatImage(context, path) }
        })
    }

    private fun addTextSegment(container: LinearLayout, raw: String, density: Float) {
        if (raw.isBlank()) return
        container.addView(TextView(container.context).apply {
            text = cachedText(raw.trim('\n'), true)
            textSize = 16f
            setTextColor(Color.WHITE)
            setLineSpacing(4 * density, 1f)
            setPadding((2 * density).toInt(), (6 * density).toInt(), (2 * density).toInt(), (6 * density).toInt())
            enableLinks(this)   // 🔗 seleccionable y con enlaces tocables
        })
    }

    // ========================================================================
    // 🗂️ TARJETA DE ARCHIVO: cada código (o archivo de texto) que entrega la IA —la del teléfono o la de la nube—
    //    sale como una tarjeta: ícono </> en degradado, el nombre del archivo y «Código · KT».
    //    Al tocarla se abre en grande: ✕ a la izquierda, el nombre al medio y ⋮ a la derecha
    //    (Copiar · Descargar · Compartir, y «Ver» para páginas web, imágenes SVG y tablas CSV).
    //    Mantener presionada la tarjeta abre el mismo menú.
    // ========================================================================
    private val fileNameRx = Regex("^[\\w./-]{1,100}\\.[A-Za-z0-9]{1,8}$")
    private val fileNameInTextRx = Regex(
        "[\\w-]+\\.(kt|kts|java|py|js|mjs|cjs|ts|tsx|jsx|html|htm|css|scss|json|xml|yml|yaml|toml|ini|gradle|sh|bat|ps1|" +
            "c|cc|cpp|h|hpp|cs|go|rs|swift|dart|php|rb|lua|sql|md|txt|csv|svg|vue|r)\\b", RegexOption.IGNORE_CASE)

    /** Qué tipo de archivo es (la palabra que va antes de la extensión: «Código · KT», «Tabla · CSV»…). */
    private fun fileKind(ext: String): String = when (ext.lowercase()) {
        "json", "xml", "yml", "yaml", "toml", "ini", "properties" -> "Datos"
        "csv", "tsv" -> "Tabla"
        "html", "htm" -> "Página web"
        "md", "txt" -> "Texto"
        "sh", "bat", "ps1", "cmd" -> "Comandos"
        "svg" -> "Imagen SVG"
        else -> "Código"
    }

    private fun tr(context: Context, es: String): String =
        runCatching { com.paulrj.cumulusia.manager.LanguageManager.text(context, es) }.getOrDefault(es)

    /** El nombre del archivo del bloque: el que puso la IA junto al lenguaje, o el que nombró justo antes. */
    private fun codeFileName(language: String, nameAfterLang: String?, textBefore: String): String {
        val ext = codeExtension(language).takeIf { it != "txt" || language.lowercase() in setOf("txt", "text", "plain") }
        nameAfterLang?.let { return it.substringAfterLast('/') }
        val lastLine = textBefore.trimEnd().lines().lastOrNull().orEmpty()
        fileNameInTextRx.findAll(lastLine).lastOrNull()?.value?.let { found ->
            // (solo si la extensión calza con el lenguaje del bloque, o si el bloque no dice lenguaje)
            if (ext == null || found.substringAfterLast('.').equals(ext, true) || language.isBlank()) return found
        }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
        return "codigo_$stamp." + (ext ?: codeExtension(language))
    }

    private fun buildCodeFileCard(context: Context, language: String, code: String, fileName: String, density: Float,
                                  place: String? = null, read: (() -> String)? = null, onTap: ((View) -> Unit)? = null): View {   // (912) place: su carpeta
        val dp = { v: Int -> (v * density).toInt() }
        val ext = fileName.substringAfterLast('.', codeExtension(language)).lowercase()
        val title = fileName.substringBeforeLast('.').ifBlank { fileName }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(16), dp(14))
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 18 * density
                setColor(Color.parseColor("#1C1C1E"))
                setStroke(dp(1), Color.parseColor("#3A3A3C"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6); bottomMargin = dp(6); marginStart = dp(4); marginEnd = dp(4) }
            contentDescription = fileName
        }
        // Ícono </> en degradado celeste → magenta
        card.addView(TextView(context).apply {
            text = "</>"
            textSize = 18f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#1C1C1E"))
            gravity = Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#22D3EE"), Color.parseColor("#E040FB"))
            ).apply { cornerRadius = 14 * density }
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
        })
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        // Nombre del archivo en degradado celeste → magenta (como la tarjeta de siempre)
        texts.addView(TextView(context).apply {
            text = title
            textSize = 19f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#E040FB"))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            addOnLayoutChangeListener { v, l, _, r, _, _, _, _, _ ->
                val w = (r - l).toFloat().coerceAtLeast(1f)
                val tv = v as TextView
                val textW = tv.paint.measureText(tv.text.toString()).coerceIn(1f, w)
                // (el color del pincel también afecta al degradado: queda opaco)
                tv.paint.shader = android.graphics.LinearGradient(0f, 0f, textW, 0f,
                    Color.parseColor("#22D3EE"), Color.parseColor("#E040FB"), android.graphics.Shader.TileMode.CLAMP)
                tv.invalidate()
            }
        })
        texts.addView(TextView(context).apply {
            text = tr(context, fileKind(ext)) + " · " + ext.uppercase(java.util.Locale.ROOT)
            textSize = 15f
            setTextColor(Color.parseColor("#C8C8C8"))
            setPadding(0, dp(4), 0, 0)
        })
        // 📁 (912) si es nuevo o reemplaza a otro, y en qué carpeta va
        if (place != null) texts.addView(TextView(context).apply {
            text = place
            textSize = 13f
            setTextColor(Color.parseColor("#9AA0A6"))
            setPadding(0, dp(3), 0, 0)
        })
        card.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val ta = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        card.foreground = ta.getDrawable(0); ta.recycle()
        card.setOnClickListener { v -> if (onTap != null) onTap(v) else openCodeViewer(context, language, read?.invoke() ?: code, fileName) }
        card.setOnLongClickListener { v -> if (onTap != null) onTap(v) else showCodeMenu(context, v, language, read?.invoke() ?: code, fileName); true }
        return card
    }

    /** ⋮ Copiar · Descargar · Compartir (y «Ver» para páginas web, SVG y tablas CSV). */
    private fun showCodeMenu(context: Context, anchor: View, language: String, code: String, fileName: String) {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val viewLabel = when (ext) {
            "html", "htm" -> "Ver página"
            "svg" -> "Ver imagen"
            "csv", "tsv" -> "Ver tabla"
            else -> null
        }
        val menu = android.widget.PopupMenu(context, anchor)
        if (viewLabel != null) menu.menu.add(0, 4, 0, tr(context, viewLabel))
        menu.menu.add(0, 1, 1, tr(context, "Copiar"))
        menu.menu.add(0, 2, 2, tr(context, "Descargar"))
        menu.menu.add(0, 3, 3, tr(context, "Compartir"))
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> copyToClipboard(context, fileName, code)
                2 -> saveToDownloads(context, fileName, codeMime(ext), code.toByteArray(Charsets.UTF_8))
                3 -> shareCodeFile(context, fileName, ext, code)
                4 -> showRendered(context, fileName, ext, code)
            }
            true
        }
        menu.show()
    }

    private fun codeMime(ext: String): String = when (ext) {
        "html", "htm" -> "text/html"; "css" -> "text/css"; "js", "mjs", "cjs" -> "text/javascript"; "json" -> "application/json"
        "xml" -> "text/xml"; "csv" -> "text/csv"; "md" -> "text/markdown"; "svg" -> "image/svg+xml"
        else -> "text/plain"
    }

    /** Compartir: el archivo con su nombre (si el teléfono no deja, el texto). */
    private fun shareCodeFile(context: Context, fileName: String, ext: String, code: String) {
        val ok = runCatching {
            // (en «entregas/»: la carpeta que la app ya deja compartir con otras apps)
            val dir = java.io.File(context.filesDir, "entregas/codigo").apply { mkdirs() }
            val f = java.io.File(dir, fileName.replace(Regex("[^\\w.-]"), "_"))
            f.writeText(code, Charsets.UTF_8)
            val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = codeMime(ext)
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, fileName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, tr(context, "Compartir")).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
        }.isSuccess
        if (!ok) shareText(context, code)
    }

    /** 👁️ Página web, imagen SVG o tabla CSV, vista como se ve de verdad. */
    private fun showRendered(context: Context, fileName: String, ext: String, code: String) {
        val html = when (ext) {
            "csv", "tsv" -> {
                val sep = if (ext == "tsv") '\t' else if (code.lineSequence().firstOrNull()?.count { it == ';' } ?: 0 >
                    (code.lineSequence().firstOrNull()?.count { it == ',' } ?: 0)) ';' else ','
                fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                val rows = code.lines().filter { it.isNotBlank() }.map { line -> line.split(sep).map { esc(it.trim().trim('"')) } }
                val sb = StringBuilder("<html><head><meta name='viewport' content='width=device-width,initial-scale=1'>" +
                    "<style>body{margin:0;background:#111;color:#eee;font-family:sans-serif}table{border-collapse:collapse;margin:12px}" +
                    "td,th{border:1px solid #444;padding:6px 10px;white-space:nowrap}th{background:#2a2a2e;color:#E040FB}</style></head><body><table>")
                rows.forEachIndexed { i, cells ->
                    sb.append("<tr>"); cells.forEach { c -> sb.append(if (i == 0) "<th>$c</th>" else "<td>$c</td>") }; sb.append("</tr>")
                }
                sb.append("</table></body></html>").toString()
            }
            "svg" -> "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'><style>body{margin:0;background:#fff;" +
                "display:flex;align-items:center;justify-content:center;min-height:100vh}svg{max-width:100%;height:auto}</style></head><body>$code</body></html>"
            else -> code
        }
        val dialog = android.app.Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#0F0F12")) }
        root.addView(viewerBar(context, fileName, onClose = { dialog.dismiss() }, onMenu = null))
        val web = android.webkit.WebView(context).apply {
            settings.javaScriptEnabled = ext == "html" || ext == "htm"
            settings.allowFileAccess = false
            webViewClient = object : android.webkit.WebViewClient() {
                // 🛡️ (892) si el navegador de la ventana se cae (falta de memoria), se cierra solo la ventana y Cumulus sigue
                override fun onRenderProcessGone(view: android.webkit.WebView?, detail: android.webkit.RenderProcessGoneDetail?): Boolean {
                    post { runCatching { dialog.dismiss() } }
                    return true
                }
                // (los enlaces se abren en tu navegador, como antes)
                override fun shouldOverrideUrlLoading(view: android.webkit.WebView?, req: android.webkit.WebResourceRequest?): Boolean {
                    val u = req?.url ?: return false
                    if (!req.isForMainFrame || u.scheme !in setOf("http", "https", "mailto", "tel")) return false
                    runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, u).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    return true
                }
            }
            loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
        }
        root.addView(web, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        dialog.setContentView(root)
        dialog.setOnDismissListener { runCatching { web.destroy() } }
        dialog.show()
    }

    /** Barra de arriba de la ventana: ✕ a la izquierda · nombre al medio · ⋮ a la derecha. */
    private fun viewerBar(context: Context, fileName: String, onClose: () -> Unit, onMenu: ((View) -> Unit)?): View {
        val d = context.resources.displayMetrics.density
        val dp = { v: Int -> (v * d).toInt() }
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(6), dp(4), dp(6))
            setBackgroundColor(Color.parseColor("#17171A"))
        }
        fun iconText(t: String, desc: String, size: Float) = TextView(context).apply {
            text = t; textSize = size; gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = desc
            val ta = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
            background = ta.getDrawable(0); ta.recycle()
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        }
        bar.addView(iconText("✕", "Cerrar", 22f).apply { setOnClickListener { onClose() } })
        bar.addView(TextView(context).apply {
            text = fileName
            textSize = 17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (onMenu != null) {
            bar.addView(iconText("⋮", "Opciones", 26f).apply { setOnClickListener { v -> onMenu(v) } })
        } else bar.addView(View(context), LinearLayout.LayoutParams(dp(48), dp(48)))   // (el nombre queda centrado igual)
        return bar
    }

    /** 🖥️ El código en grande: ✕ · nombre · ⋮, y el código con colores (se desliza hacia abajo y a los lados). */
    private fun openCodeViewer(context: Context, language: String, code: String, fileName: String) {
        val d = context.resources.displayMetrics.density
        val dp = { v: Int -> (v * d).toInt() }
        val dialog = android.app.Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.parseColor("#0F0F12")) }
        root.addView(viewerBar(context, fileName, onClose = { dialog.dismiss() },
            onMenu = { anchor -> showCodeMenu(context, anchor, language, code, fileName) }))
        val ext = fileName.substringAfterLast('.', codeExtension(language))
        val vertical = android.widget.ScrollView(context).apply { isFillViewport = true }
        val horizontal = android.widget.HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutDirection = View.LAYOUT_DIRECTION_LTR   // ↔️ el código siempre de izquierda a derecha (también en árabe)
        }
        horizontal.addView(TextView(context).apply {
            textDirection = View.TEXT_DIRECTION_LTR
            // 🎨 (892) código largo: se ve al tiro sin colores y los colores llegan enseguida (en las primeras ~1.000 líneas:
            //    más colores que eso dejaban la pantalla pegada). El texto está siempre completo.
            if (code.length <= COLOR_NOW) text = highlightCode(code, language.ifBlank { ext })
            else {
                text = code
                val tv = this
                Thread {
                    val cut = if (code.length <= COLOR_MAX) code.length else code.lastIndexOf('\n', COLOR_MAX).coerceAtLeast(1)
                    val painted = runCatching { android.text.SpannableStringBuilder(colorize(code.substring(0, cut), language.ifBlank { ext })).append(code.substring(cut)) }.getOrNull()
                    if (painted != null) tv.post { if (dialog.isShowing && !tv.hasSelection()) tv.text = painted }
                }.start()
            }
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = 13f
            setTextColor(Color.parseColor("#ABB2BF"))
            setLineSpacing(2 * d, 1f)
            setPadding(dp(14), dp(12), dp(14), dp(24))
            setTextIsSelectable(true)
        })
        vertical.addView(horizontal)
        root.addView(vertical, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        dialog.setContentView(root)
        dialog.show()
    }

    private val COLOR_NOW = 12_000
    private val COLOR_MAX = 45_000

    // 🎨 Colores del código (estilo oscuro): palabras clave, textos, comentarios, números, etiquetas XML
    private fun highlightCode(code: String, language: String): CharSequence {
        val k = language.lowercase() + "|" + keyOf(code)
        codeColorCache.get(k)?.let { return it }
        return colorize(code, language).also { codeColorCache.put(k, it) }
    }

    companion object {
    // 📰 (27-dic-2026, entrega 882) NOTICIAS EN FILA: imagen, noticia, imagen, noticia… de arriba hacia abajo.
    //    La lista marca con 📸 cada noticia que trae foto, y las fotos vienen en ese mismo orden.
    //    NEWS_PHOTO_ROWS = false: como antes (todas las fotos juntas arriba, para deslizar hacia el lado).
    const val NEWS_PHOTO_ROWS = true
    private val newsPhotoLineRx = Regex("^\\s*(\\d{1,2}\\.)\\s+📸\\s*")
    private val newsLineRx = Regex("^\\s*\\d{1,2}\\.\\s")
    private val newsImageExt = setOf("jpg", "jpeg", "png", "webp")

    /** Las fotos de noticias del mensaje (sin contar archivos entregados). */
    fun newsPhotos(attachments: List<String>): List<String> =
        attachments.filter { !it.startsWith("deliver:") && it.substringAfterLast('.', "").lowercase() in newsImageExt }

    /** Una fila por noticia: (su foto o null, su texto). null = el mensaje no es una lista de noticias con fotos. */
    fun newsRows(text: String, attachments: List<String>): List<Pair<String?, String>>? {
        if (!NEWS_PHOTO_ROWS || !text.contains("📸")) return null
        val lines = text.lines()
        // 🎵 (892) también la música y los videos de YouTube: carátula, canción, enlace (sus carátulas se llaman «youtube_…»)
        val all = newsPhotos(attachments)
        // 🍽️ (940) y todo lo demás que marque con 📸 cada una de sus fotos (películas, cartelera…)
        val photos = if (text.contains("📰") || (PHOTOS_DOWN && all.size == lines.count { newsPhotoLineRx.containsMatchIn(it) })) all
            else newsPhotos(attachments).filter { it.substringAfterLast('/').startsWith("youtube_") }
        val marked = lines.count { newsPhotoLineRx.containsMatchIn(it) }
        if (marked == 0 || photos.size < marked) return null
        val rows = mutableListOf<Pair<String?, String>>()
        val other = StringBuilder()   // (título, secciones, resumen, enlace a YouTube…)
        fun flush() { if (other.isNotBlank()) rows += null to other.toString().trim('\n', ' '); other.setLength(0) }
        var next = 0
        var open = false   // (892) lo que sigue pegado a una fila (canal, duración, enlace) es de esa fila, hasta una línea en blanco
        for (ln in lines) when {
            newsPhotoLineRx.containsMatchIn(ln) -> { flush(); rows += photos[next++] to newsPhotoLineRx.replace(ln, "$1 "); open = true }
            newsLineRx.containsMatchIn(ln) -> { flush(); rows += null to ln; open = true }
            open && ln.isNotBlank() -> rows[rows.lastIndex] = rows.last().let { (p, t) -> p to t + "\n" + ln.trim() }
            else -> { open = false; other.append(ln).append('\n') }
        }
        flush()
        return rows
    }

    // 🔘 (898) BOTONES EN CADA RESULTADO: canciones, noticias, locales, avisos, páginas… todo lo que trae un enlace lleva sus propios
    //    botones de copiar, compartir y descargar. ITEM_BUTTONS = false: solo los de abajo (los de la respuesta completa), como antes.
    const val ITEM_BUTTONS = true
    // 🔘 (900) El ÚLTIMO resultado no lleva botones propios: justo debajo ya están los de siempre (se veían repetidos).
    //    true: también el último, como en la 898.
    const val LAST_ITEM_BUTTONS = false
    /** Un pedazo de la respuesta: [item] = lleva botones; [photo] = la foto que va encima; [save] = la foto que se descarga con él. */
    data class LinkPart(val photo: String?, val text: String, val item: Boolean, val save: String? = photo)

    private val anyUrlRx = Regex("https?://[^\\s<>\"«»]{4,}")
    private val numberRx = Regex("^\\s*(?:#{1,6}\\s+)?(?:\\*\\*)?\\d{1,2}[.)]\\s")
    private val bulletRx = Regex("^\\s*[•*+-]\\s+\\S")
    private val photoNumberRx = Regex("🖼️?\\s*[^\\n\\d]{0,20}(\\d{1,2})")

    /** 🍽️ (31-dic-2026, entrega 940) PHOTOS_DOWN: comida, locales, avisos, casas, vacaciones… cada foto va JUNTO a su resultado, de arriba hacia
     *  abajo, como las noticias y la música. Las fotos que no son de ningún resultado también van una debajo de la otra. false = como antes
     *  (todas juntas arriba, para deslizar hacia el lado). */
    const val PHOTOS_DOWN = true
    private fun photoRefRx(n: Int) = Regex("[ \\t]*·?[ \\t]*🖼️?[ \\t]*[^\\n\\d·]{0,20}$n[ \\t]*[(（][^)）\\n]{1,30}[)）](?:[ \\t]*[:：][ \\t]*[^\\n·]+)?")
    /** «… 🖼️ Foto 2 (arriba): su carta» → la foto 2 encima de ese resultado, y sin ese aviso (ya está a la vista). */
    private fun withPhoto(p: LinkPart, photos: List<String>, used: MutableSet<String>): LinkPart {
        if (!PHOTOS_DOWN || p.photo != null) return p
        val n = photoNumberRx.find(p.text)?.groupValues?.get(1)?.toIntOrNull() ?: return p
        val ref = photoRefRx(n)
        val photo = photos.getOrNull(n - 1) ?: return p
        if (!ref.containsMatchIn(p.text) || !used.add(photo)) return p
        val clean = ref.replaceFirst(p.text, "").lines().filter { it.isNotBlank() }.joinToString("\n")
        return if (clean.isBlank()) p else p.copy(photo = photo, text = clean, save = photo)
    }

    /** La respuesta en pedazos, con un juego de botones por resultado. null = no trae enlaces, o es un solo enlace sin nada más
     *  (ahí bastan los botones de abajo). */
    fun linkParts(text: String, attachments: List<String>): List<LinkPart>? {
        if (!ITEM_BUTTONS || text.contains("```")) return null
        val rows = newsRows(text, attachments)
        val news = text.contains("📰")
        if (rows == null && !anyUrlRx.containsMatchIn(text)) return null
        val out = ArrayList<LinkPart>()
        if (rows == null) splitItems(text, news, out)
        else rows.forEach { (photo, t) ->
            if (photo != null || (news && newsLineRx.containsMatchIn(t))) out += LinkPart(photo, t, true) else splitItems(t, news, out)
        }
        val placed = rows?.mapNotNull { it.first }?.toMutableSet() ?: mutableSetOf()
        for (i in out.indices) if (out[i].item) out[i] = withPhoto(out[i], newsPhotos(attachments), placed)
        if (out.none { it.item } || (out.size == 1 && out[0].photo == null)) return null
        // Los que dicen «🖼️ Foto 2 (arriba)»: al descargarlos va también esa foto
        val photos = newsPhotos(attachments)
        return out.map { p ->
            if (!p.item || p.photo != null) p
            else p.copy(save = photoNumberRx.find(p.text)?.groupValues?.get(1)?.toIntOrNull()?.let { photos.getOrNull(it - 1) })
        }
    }

    /** (900) Los mismos pedazos, pero sin botones propios en el último enlace, solo si la respuesta TERMINA en él
     *  (901: si después viene más texto, no quedan pegados a los de abajo y los conserva). */
    fun lastWithoutButtons(parts: List<LinkPart>): List<LinkPart> {
        val i = if (LAST_ITEM_BUTTONS || parts.lastOrNull()?.item != true) -1 else parts.lastIndex
        return if (i < 0) parts else parts.mapIndexed { k, p -> if (k == i) p.copy(item = false) else p }
    }

    /** Separa el texto: cada punto de una lista con enlace, y cada línea con enlace, es un resultado; lo demás queda junto como estaba. */
    private fun splitItems(text: String, news: Boolean, out: MutableList<LinkPart>) {
        val plain = StringBuilder()                 // lo que no lleva botones
        val cur = ArrayList<String>()               // lo que se está juntando
        var numbered = false; var marker = false    // ¿empezó con «1.» o con «•»?
        fun flushPlain() { if (plain.isNotBlank()) out += LinkPart(null, plain.toString().trim('\n'), false); plain.setLength(0) }
        fun flush() {
            if (cur.isEmpty()) return
            val t = cur.joinToString("\n")
            if (anyUrlRx.containsMatchIn(t) || (news && numbered)) { flushPlain(); out += LinkPart(null, t, true) }
            else plain.append(t).append('\n')
            cur.clear(); numbered = false; marker = false
        }
        for (ln in text.lines()) {
            val indented = ln.startsWith("  ") || ln.startsWith("\t")
            when {
                ln.isBlank() -> { flush(); plain.append('\n') }
                numberRx.containsMatchIn(ln) -> { flush(); cur += ln; numbered = true; marker = true }
                bulletRx.containsMatchIn(ln) && !(numbered && indented) -> { flush(); cur += ln; marker = true }
                marker -> cur += ln
                !anyUrlRx.containsMatchIn(ln) -> cur += ln
                else -> {
                    // «🔗 Cinemark: https…» es un resultado por sí solo; «   🔗 https…» es el enlace de lo que va justo antes
                    val named = anyUrlRx.replace(ln, "").any { it.isLetter() }
                    if (named && !indented) flush()
                    cur += ln
                    flush()
                }
            }
        }
        flush(); flushPlain()
    }

    /** El resultado listo para copiar, compartir o guardar: sin su número ni la referencia a la foto de arriba. */
    fun itemText(rendered: String): String = rendered.lines()
        .map { it.trim().replace(Regex("\\s*·?\\s*🖼️?\\s*[^\\n\\d·]{0,20}\\d{1,2}\\s*[(（][^)）]{1,30}[)）][^·]*$"), "") }
        .filter { it.isNotEmpty() }.joinToString("\n")
        .replace(Regex("^(?:\\d{1,2}[.)]|•)\\s+"), "").replace(Regex("^📸\\s*"), "")

    /** Nombre del archivo: el título del resultado («Top Hits 2026 …» → Top_Hits_2026) */
    fun itemFileName(clean: String): String = anyUrlRx.replace(clean.lineSequence().firstOrNull().orEmpty(), "").replace(Regex("[\\uFE00-\\uFE0F]"), "")   // (la marca invisible de los emojis)
        .replace(Regex("[^\\p{L}\\p{M}\\p{N}]+"), "_").trim('_').take(48).trimEnd('_').ifEmpty { "enlace" }

    /**
     * 🎙️ Lo que dijiste por voz con «Chat en pantalla»: queda en el chat (así la IA recuerda la conversación y
     * entiende «el 1», «sí», «el de la derecha»…) pero NO se ve: para ti es solo voz.
     */
    const val VOICE_HIDDEN_SENDER = "🎙️voz"

    /** 🧭 (912) Un archivo de la app que hizo la nube: va como tarjeta debajo del texto. */
    const val CODE_FILE = "codefile:"
    private const val BIG_FILE = 300_000L

    /** 🎨 Pone los colores al código (también lo usa la ventana «en vivo» mientras la IA escribe). */
    fun colorize(code: String, language: String): CharSequence {
        val out = android.text.SpannableString(code)
        val lang = language.lowercase()
        val isMarkup = lang in setOf("xml", "html", "htm", "svg", "vue")
        val hashComments = lang in setOf("py", "python", "sh", "bash", "yaml", "yml", "rb", "ruby", "toml", "cmake", "r", "pl")
        val taken = BooleanArray(code.length)
        fun paint(regex: Regex, color: String, group: Int = 0) {
            val c = Color.parseColor(color)
            for (m in regex.findAll(code)) {
                val r = m.groups[group]?.range ?: continue
                if (r.isEmpty() || (r.first until r.last + 1).any { taken[it] }) continue
                out.setSpan(android.text.style.ForegroundColorSpan(c), r.first, r.last + 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                for (p in r) taken[p] = true
            }
        }
        // Comentarios primero (tienen prioridad)
        paint(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "#7F848E")
        if (!isMarkup) {
            paint(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "#7F848E")
            paint(Regex("(?m)//.*$"), "#7F848E")
            if (hashComments) paint(Regex("(?m)#.*$"), "#7F848E")
        }
        // Textos entre comillas
        paint(Regex("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|`[^`]*`"), "#98C379")
        if (isMarkup) {
            paint(Regex("<\\?\\w+|\\?>"), "#61AFEF")
            paint(Regex("</?[\\w:.-]+|/?>"), "#E06C75")
            paint(Regex("([\\w:.-]+)(?==)"), "#D19A66", 1)
        } else {
            paint(Regex("@[\\w.]+"), "#E5C07B")
            val keywords = listOf(
                "fun", "val", "var", "class", "object", "interface", "data", "sealed", "enum", "override", "private",
                "public", "protected", "internal", "open", "abstract", "final", "static", "void", "int", "long", "float",
                "double", "boolean", "char", "byte", "short", "string", "if", "else", "when", "for", "while", "do",
                "return", "break", "continue", "try", "catch", "finally", "throw", "throws", "new", "this", "super",
                "import", "package", "from", "as", "is", "in", "def", "lambda", "pass", "with", "yield", "async",
                "await", "function", "const", "let", "export", "default", "extends", "implements", "true", "false",
                "null", "None", "True", "False", "nil", "self", "struct", "impl", "pub", "mod", "use", "match",
                "switch", "case", "typedef", "include", "define", "namespace", "using", "template", "auto", "func",
                "go", "defer", "select", "SELECT", "FROM", "WHERE", "INSERT", "UPDATE", "DELETE", "CREATE", "TABLE",
                "and", "or", "not", "elif", "except", "raise", "global", "echo", "then", "fi", "done", "esac"
            ).joinToString("|")
            paint(Regex("\\b($keywords)\\b"), "#C678DD")
            paint(Regex("\\b[A-Z][A-Za-z0-9_]*\\b"), "#E5C07B")
            paint(Regex("\\b([a-zA-Z_][\\w]*)(?=\\s*\\()"), "#61AFEF", 1)
        }
        paint(Regex("\\b\\d+(?:\\.\\d+)?[fFLd]?\\b"), "#D19A66")
        return out
    }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChatViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_chat_message, parent, false)
        return ChatViewHolder(view)
    }

    override fun onBindViewHolder(holder: ChatViewHolder, position: Int) {
        val message = messages[position]
        // 🎙️ Tu mensaje dicho por voz (Chat en pantalla): está, pero no se ve
        val hiddenVoice = message.isUser && message.sender == VOICE_HIDDEN_SENDER
        holder.itemView.visibility = if (hiddenVoice) View.GONE else View.VISIBLE
        holder.itemView.layoutParams?.let { lp ->
            val h = if (hiddenVoice) 0 else ViewGroup.LayoutParams.WRAP_CONTENT
            if (lp.height != h) { lp.height = h; holder.itemView.layoutParams = lp }
        }
        if (hiddenVoice) return

        // Las respuestas de la IA se muestran con formato (sin asteriscos)
        holder.tvContent.text = cachedText(message.text, !message.isUser)
        // Si solo enviaste adjuntos sin texto, no se muestra una burbuja vacía
        holder.tvContent.visibility = if (message.text.isBlank() && message.attachments.isNotEmpty()) View.GONE else View.VISIBLE
        bindAttachments(holder, message)
        unfold(holder)   // 💬 (890) (la fila pudo mostrar antes otro mensaje doblado)
        // Mantén presionado para seleccionar una parte y copiarla · 🔗 toca un enlace para abrirlo
        enableLinks(holder.tvContent)
        bindActions(holder, message, position)
        holder.tvSender.text = if (message.isUser) getUserName() else StarName.styled(getAiName())   // ✨ mitad blanco, mitad colores de las estrellas

        // Mostrar los tokens solo si existen en el mensaje de la IA
        if (!message.isUser && message.tokens.isNotEmpty()) {
            holder.tvTokenInfo.text = message.tokens
            holder.tvTokenInfo.visibility = View.VISIBLE
        } else {
            holder.tvTokenInfo.visibility = View.GONE
        }

        // 📐 Ancho: la IA usa toda la pantalla; tu burbuja hasta el 80 %
        val dm = holder.itemView.context.resources.displayMetrics
        val d = dm.density
        if (message.isUser) {
            holder.tvContent.maxWidth = (dm.widthPixels * 0.8f).toInt()
            holder.tvContent.setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
        } else {
            holder.tvContent.maxWidth = Int.MAX_VALUE
            holder.tvContent.setPadding((2 * d).toInt(), (4 * d).toInt(), (2 * d).toInt(), (4 * d).toInt())
        }

        if (message.isUser) {
            // Mensaje del usuario: Burbuja redondeada, alineado a la derecha, SIN imagen
            holder.container.gravity = Gravity.END
            holder.ivAiAvatar.visibility = View.GONE
            holder.spaceBetween.visibility = View.GONE
            holder.bubble.background = holder.itemView.context.getDrawable(R.drawable.bg_user_message)   // (890: antes en el texto)
            holder.tvContent.setTextColor(Color.WHITE)
            holder.tvSender.gravity = Gravity.END
            holder.tvSender.setTextColor(Color.parseColor("#888888"))
            bindFold(holder, message)   // 💬 (890) «Mostrar más / Mostrar menos»
        } else {
            // Mensaje de la IA: Texto plano, alineado a la izquierda, CON imagen
            holder.container.gravity = Gravity.START
            holder.ivAiAvatar.visibility = View.VISIBLE
            holder.spaceBetween.visibility = View.VISIBLE
            val customAvatarUri = getAiAvatarUri()
            if (customAvatarUri != null) {
                // ⚡ La foto de la IA se lee UNA vez (chica) y se reusa en todas las burbujas (antes se leía entera en cada una)
                //  (si cambias la foto, aunque quede en el mismo archivo, se vuelve a leer)
                val avKey = customAvatarUri.toString() + "|" + (customAvatarUri.path?.takeIf { customAvatarUri.scheme == "file" }
                    ?.let { java.io.File(it).lastModified() } ?: 0L)
                if (avatarCache?.first != avKey) avatarCache = avKey to runCatching {
                    val cr = holder.itemView.context.contentResolver
                    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    cr.openInputStream(customAvatarUri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
                    var sample = 1
                    while (o.outWidth / sample > 256 || o.outHeight / sample > 256) sample *= 2
                    cr.openInputStream(customAvatarUri)?.use {
                        android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
                    }
                }.getOrNull()
                val av = avatarCache?.second
                if (av != null) holder.ivAiAvatar.setImageBitmap(av)
                else try {
                    holder.ivAiAvatar.setImageURI(customAvatarUri)
                    if (holder.ivAiAvatar.drawable == null) {
                        holder.ivAiAvatar.setImageResource(R.drawable.cumulus_icon)
                    }
                } catch (e: Exception) {
                    holder.ivAiAvatar.setImageResource(R.drawable.cumulus_icon)
                }
            } else {
                holder.ivAiAvatar.setImageResource(R.drawable.cumulus_icon)
            }
            holder.bubble.background = null // Quitar fondo para que sea texto plano
            holder.tvContent.setTextColor(Color.WHITE)
            holder.tvSender.gravity = Gravity.START
            holder.tvSender.setTextColor(Color.parseColor("#808080"))
            holder.tvTokenInfo.gravity = Gravity.START
            holder.tvTokenInfo.setTextColor(Color.parseColor("#606060"))
        }
        // ✦ Mientras la IA trabaja: estrella morada girando + «Pensando...» / «Analizando...» + ›
        bindWorking(holder, message, position)
    }

    /**
     * ✦ Burbuja de «trabajando»: estrella morada que gira, «Pensando...» o «Analizando...»,
     * lo que está haciendo ahora (en chico) y la flecha › que abre la ventana con cada paso.
     */
    private fun bindWorking(holder: ChatViewHolder, message: ChatMessage, position: Int) {
        val working = !message.isUser && AiActivity.isWorking(position)
        var row = holder.container.findViewWithTag<LinearLayout>("ai_working_row")
        if (!working) {
            if (row != null) holder.container.removeView(row)
            return
        }
        val context = holder.itemView.context
        val d = context.resources.displayMetrics.density
        if (row == null) {
            row = buildWorkingRow(context, d)
            // Justo debajo del avatar y el nombre de la IA
            holder.container.addView(row, minOf(1, holder.container.childCount))
        }
        // Mientras trabaja no se muestra el texto «Pensando» ni los botones de copiar/compartir
        holder.tvContent.visibility = View.GONE
        holder.codeActions.visibility = View.GONE
        holder.messageActions.visibility = View.GONE
        holder.tvTokenInfo.visibility = View.GONE
        row.findViewWithTag<TextView>("ai_working_label")?.text = AiActivity.label
        // Lo que está haciendo ahora (el último paso); si no hay, el aviso de la burbuja
        val status = AiActivity.lastStep()?.takeIf { it.isNotBlank() }
            ?: message.text.trim().takeIf { it.isNotEmpty() && !it.startsWith("Pensando") }.orEmpty()
        // ⚙️ PROCESO EN CURSO: lo que ya hizo (resumido, ej. «Buscó en internet · 3») y lo que está haciendo
        //    ahora con puntitos animados (ej. «Leyendo 3 páginas»). Si todavía no hay pasos, el aviso de antes.
        val steps = AiActivity.stepsSnapshot()
        val stepsBox = row.findViewWithTag<LinearLayout>("ai_working_steps")
        if (stepsBox != null && steps.isNotEmpty()) {
            bindProcess(stepsBox, steps, d)
            stepsBox.visibility = View.VISIBLE
            row.findViewWithTag<TextView>("ai_working_status")?.visibility = View.GONE
        } else {
            stepsBox?.visibility = View.GONE
            row.findViewWithTag<TextView>("ai_working_status")?.apply {
                text = status
                visibility = if (status.isBlank()) View.GONE else View.VISIBLE
            }
        }
        row.setOnClickListener { AiActivity.showPanel(context) }
    }

    private fun buildWorkingRow(context: Context, d: Float): LinearLayout {
        val dp = { v: Int -> (v * d).toInt() }
        val box = LinearLayout(context).apply {
            tag = "ai_working_row"
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(6), dp(2), dp(6))
            val ta = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
            foreground = ta.getDrawable(0); ta.recycle()
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val line = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // 🧠 Cerebro azul que gira en círculo: más rápido cuando la IA piensa rápido, más lento cuando piensa lento
        line.addView(ImageView(context).apply {
            setImageDrawable(StarsDrawable(AiActivity.LIGHT_BLUE) { AiActivity.running })   // ✨ estrellas (antes cerebro)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(10) }
        })
        line.addView(TextView(context).apply {
            tag = "ai_working_label"
            textSize = 18f
            setTextColor(Color.parseColor("#9A9A9A"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        // › Abre la ventana con lo que está haciendo (búsquedas, páginas, motor, comandos...)
        line.addView(TextView(context).apply {
            text = arrowForward(context)
            textSize = 26f
            setTextColor(Color.parseColor("#8E8E93"))
            setPadding(dp(12), 0, dp(6), dp(3))
        })
        box.addView(line)
        box.addView(TextView(context).apply {
            tag = "ai_working_status"
            textSize = 12.5f
            setTextColor(Color.parseColor("#6E6E73"))
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(42), dp(2), dp(8), 0)   // alineado con «Pensando...» (cerebro de 32 + 10)
        })
        // ⚙️ Proceso en curso (pasos hechos + el paso actual con puntitos animados)
        box.addView(LinearLayout(context).apply {
            tag = "ai_working_steps"
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(6), dp(8), 0)
            visibility = View.GONE
        })
        return box
    }

    /** › hacia adelante: en árabe (de derecha a izquierda) apunta al otro lado ‹ */
    private fun arrowForward(context: Context): String =
        if (context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) "‹" else "›"

    // ======================== ⚙️ PROCESO EN CURSO ========================

    /** Tipo de paso: para juntar los que son iguales en una sola línea («Buscó en internet · 3»). */
    private fun stepKind(text: String): String {
        val t = text.lowercase()
        return when {
            Regex("actualizando la ia|versiones de hoy|versiones y la documentaci").containsMatchIn(t) -> "update"
            Regex("leyendo .*p[aá]gina|le[ií] .*p[aá]gina|wikipedia|medlineplus|abriendo").containsMatchIn(t) -> "read"
            Regex("buscando|busco |me pediste buscar|consultando").containsMatchIn(t) -> "search"
            Regex("escribiendo|archivo|planificando|base de la (app|p[aá]gina)|l[oó]gica|maqueta|programarlo|se cort[oó]").containsMatchIn(t) -> "code"
            Regex("descargando|mirando|foto|miniatura|afiche|portada|cuadros del video").containsMatchIn(t) -> "media"
            Regex("motor|modo .*pensamiento|contexto|reintento|repar").containsMatchIn(t) -> "engine"
            else -> "other"
        }
    }

    /** Cómo se dice en pasado lo que ya terminó (null = se muestra el paso tal cual). */
    private fun pastLabel(kind: String, n: Int): String? = when (kind) {
        "search" -> if (n == 1) "Buscó en internet" else "Hizo $n búsquedas"
        "read" -> if (n == 1) "Leyó páginas de internet" else "Leyó páginas de internet · $n pasos"
        "code" -> if (n == 1) "Trabajó en el código" else "Trabajó en el código · $n pasos"
        "media" -> if (n == 1) "Reunió fotos e imágenes" else "Reunió fotos e imágenes · $n pasos"
        "engine" -> if (n == 1) "Preparó el motor" else "Preparó el motor · $n pasos"
        "update" -> "Actualizó la IA con internet"
        else -> null
    }

    /** Quita el emoji del comienzo («🔎 Buscando…» → «Buscando…»): el ícono lo pone la línea. */
    private fun plainStep(text: String): String =
        text.replace(Regex("^[^\\p{L}\\p{N}«¿¡\"(]+"), "").trim().ifEmpty { text.trim() }

    private fun bindProcess(box: LinearLayout, steps: List<AiActivity.Step>, d: Float) {
        val context = box.context
        val dp = { v: Int -> (v * d).toInt() }
        box.removeAllViews()
        // Lo que ya terminó: los pasos seguidos del mismo tipo van juntos en una línea
        val done = steps.dropLast(1)
        val groups = mutableListOf<Pair<String, MutableList<String>>>()
        done.forEach { s ->
            val k = stepKind(s.text)
            if (k != "other" && groups.lastOrNull()?.first == k) groups.last().second.add(s.text)
            else groups.add(k to mutableListOf(s.text))
        }
        val shown = groups.takeLast(4)
        if (groups.size > shown.size) box.addView(TextView(context).apply {
            text = "… y ${groups.size - shown.size} paso(s) antes"
            textSize = 12.5f
            setTextColor(Color.parseColor("#5E5E63"))
            setPadding(dp(30), 0, 0, dp(4))
        })
        shown.forEach { (kind, texts) ->
            val label = pastLabel(kind, texts.size) ?: plainStep(texts.last())
            box.addView(processLine(context, d, null, label, current = false))
        }
        // Lo que está haciendo AHORA: puntitos animados + texto con brillo que pasa
        steps.lastOrNull()?.let { box.addView(processLine(context, d, ProcessDots(), plainStep(it.text), current = true)) }
    }

    private fun processLine(context: Context, d: Float, dots: android.graphics.drawable.Drawable?, label: String, current: Boolean): View {
        val dp = { v: Int -> (v * d).toInt() }
        val line = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }
        if (dots != null) line.addView(ImageView(context).apply { setImageDrawable(dots) },
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) })
        else line.addView(TextView(context).apply {
            text = "✓"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#6E6E73"))
        }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) })
        val tv: TextView = if (current) ShimmerTextView(context) else TextView(context)
        tv.apply {
            text = label
            textSize = if (current) 16f else 14.5f
            setTextColor(Color.parseColor(if (current) "#9A9A9A" else "#7A7A7F"))
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        line.addView(tv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        line.addView(TextView(context).apply {
            text = arrowForward(context)
            textSize = 18f
            setTextColor(Color.parseColor("#6E6E73"))
            setPadding(dp(8), 0, dp(4), dp(2))
        })
        return line
    }

    /**
     * ⁘ Cuatro puntitos que laten uno tras otro mientras la IA trabaja, con los colores de las letras de «Cumulus»:
     * degradado celeste → magenta (en modo claro, oscuros como las letras). Antes eran naranjos.
     */
    private class ProcessDots : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private var shaderFor = android.graphics.Rect()
        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            val s = minOf(b.width(), b.height()).toFloat()
            if (s <= 0f) return
            if (com.paulrj.cumulusia.manager.StarText.light) {
                paint.shader = null; paint.color = Color.parseColor("#1C1C1E"); shaderFor = android.graphics.Rect()
            } else if (shaderFor != b || paint.shader == null) {
                shaderFor = android.graphics.Rect(b)
                paint.color = Color.WHITE
                paint.shader = android.graphics.LinearGradient(b.left.toFloat(), b.top.toFloat(), b.left + s, b.top + s,
                    com.paulrj.cumulusia.manager.StarText.C1, com.paulrj.cumulusia.manager.StarText.C2,
                    android.graphics.Shader.TileMode.CLAMP)
            }
            val r = s * 0.13f
            val t = (android.os.SystemClock.uptimeMillis() % 1200L) / 1200f
            val pos = listOf(0.3f to 0.3f, 0.7f to 0.3f, 0.7f to 0.7f, 0.3f to 0.7f)   // en círculo
            pos.forEachIndexed { i, (x, y) ->
                val ph = ((t - i * 0.25f) % 1f + 1f) % 1f
                paint.alpha = (90 + 165 * (1f - ph)).toInt().coerceIn(60, 255)
                canvas.drawCircle(b.left + s * x, b.top + s * y, r, paint)
            }
            if (AiActivity.running) invalidateSelf()
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    /**
     * ✨ Texto con un brillo SUAVE que lo recorre despacio (como «Ejecutando un comando»).
     *  Antes iba de gris oscuro a blanco cada 1,8 s y se veía como un parpadeo continuo: ahora el gris es más claro,
     *  el brillo no llega a blanco puro y pasa cada 3 s, así el texto se lee tranquilo.
     */
    private class ShimmerTextView(context: Context) : TextView(context) {
        override fun onDraw(canvas: android.graphics.Canvas) {
            val w = width.toFloat().coerceAtLeast(1f)
            val t = (android.os.SystemClock.uptimeMillis() % 3000L) / 3000f
            val x = -0.8f * w + t * 2.6f * w
            paint.shader = android.graphics.LinearGradient(
                x, 0f, x + 0.8f * w, 0f,
                intArrayOf(Color.parseColor("#B4B4B9"), Color.parseColor("#E6E6EA"), Color.parseColor("#B4B4B9")),
                floatArrayOf(0f, 0.5f, 1f), android.graphics.Shader.TileMode.CLAMP
            )
            super.onDraw(canvas)
            if (AiActivity.running && isAttachedToWindow) postInvalidateOnAnimation()
        }
    }

    // ========================================================================
    // 💬 (27-dic-2026, entrega 890) TUS MENSAJES LARGOS, DOBLADOS: se ven las primeras líneas, las últimas se van borrando, y
    //    abajo dice «Mostrar más». Al tocar el mensaje (o esas palabras) se ve completo, con «Mostrar menos» para volver a doblarlo.
    //    Solo TUS mensajes; las respuestas de la IA no cambian. FOLD_MY_MESSAGES = false: siempre completos, como antes.
    // ========================================================================
    private val FOLD_MY_MESSAGES = true
    private val FOLD_LINES = 9
    /** Mensajes que abriste (los demás largos se ven doblados). */
    private val opened = HashSet<String>()
    private val longCache = android.util.LruCache<String, Boolean>(300)
    private fun foldKey(m: ChatMessage) = "${m.timestamp}:${keyOf(m.text)}"

    /** ¿No cabe en [FOLD_LINES] líneas? (tienen que quedar al menos 2 escondidas: por una sola no vale la pena) */
    private fun isLong(tv: TextView, message: ChatMessage): Boolean {
        val text = message.text.trim()
        if (text.length < 120 && text.count { it == '\n' } <= FOLD_LINES) return false
        val dm = tv.resources.displayMetrics
        val width = (dm.widthPixels * 0.8f - 24 * dm.density).toInt().coerceAtLeast(1)
        val k = foldKey(message) + "|" + width + "|" + tv.textSize
        longCache.get(k)?.let { return it }
        val part = text.take(3000)   // (con esto basta para saberlo, aunque hayas pegado un texto enorme)
        val lines = runCatching {
            android.text.StaticLayout.Builder.obtain(part, 0, part.length, tv.paint, width)
                .setBreakStrategy(tv.breakStrategy).setHyphenationFrequency(tv.hyphenationFrequency).build().lineCount
        }.getOrDefault(0)
        return (lines > FOLD_LINES + 1).also { longCache.put(k, it) }
    }

    /** Deja el texto completo y normal. */
    private fun unfold(holder: ChatViewHolder) {
        val tv = holder.tvContent
        tv.maxLines = Int.MAX_VALUE
        tv.isVerticalFadingEdgeEnabled = false
        tv.setOnClickListener(null)
        holder.btnMore.visibility = View.GONE
        holder.btnMore.setOnClickListener(null)
    }

    private fun bindFold(holder: ChatViewHolder, message: ChatMessage) {
        if (!FOLD_MY_MESSAGES || message.text.isBlank() || !isLong(holder.tvContent, message)) return
        val d = holder.itemView.resources.displayMetrics.density
        val pad = (12 * d).toInt()
        holder.btnMore.setTextColor(Color.parseColor("#B0B0B0"))
        holder.btnMore.setPadding(pad, (6 * d).toInt(), pad, pad)
        holder.tvContent.setPadding(pad, pad, pad, 0)
        holder.btnMore.visibility = View.VISIBLE
        showFold(holder, message)
    }

    private fun showFold(holder: ChatViewHolder, message: ChatMessage) {
        val tv = holder.tvContent
        val key = foldKey(message)
        val open = key in opened
        val toggle = View.OnClickListener {
            if (!opened.remove(key)) opened.add(key)
            showFold(holder, message)
            // (al doblarlo, si el comienzo quedó arriba de la pantalla, el chat vuelve a ese mensaje)
            val pos = holder.bindingAdapterPosition
            if (key !in opened && holder.itemView.top < 0 && pos != RecyclerView.NO_POSITION)
                (holder.itemView.parent as? RecyclerView)?.let { rv -> rv.post { rv.scrollToPosition(pos) } }
        }
        if (open) {
            tv.maxLines = Int.MAX_VALUE
            tv.isVerticalFadingEdgeEnabled = false
            tv.setOnClickListener(null)
            enableLinks(tv)   // (abierto: se puede seleccionar, copiar y tocar enlaces, como siempre)
        } else {
            // (doblado no se selecciona: así un toque en cualquier parte lo abre, y el texto no se desliza por dentro)
            tv.setTextIsSelectable(false)
            tv.movementMethod = null
            tv.maxLines = FOLD_LINES
            tv.scrollTo(0, 0)
            tv.isVerticalFadingEdgeEnabled = true
            tv.setFadingEdgeLength((56 * tv.resources.displayMetrics.density).toInt())
            tv.setOnClickListener(toggle)
        }
        holder.btnMore.text = tr(tv.context, if (open) "Mostrar menos" else "Mostrar más")
        holder.btnMore.setOnClickListener(toggle)
    }

    override fun getItemCount(): Int = messages.size
    }

