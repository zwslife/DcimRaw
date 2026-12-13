package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LightingColorFilter
import android.graphics.Matrix
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.geometry.Rect
import androidx.core.graphics.PathParser
import com.dcimgallery.raw.core.media.videoTime
import com.dcimgallery.raw.data.db.isVideo
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

private fun mediaBottom(top: Float, height: Float, fold: Float) =
    top + (height - top) * (.81f + .19f * fold) - 46.5f + 7.5f * fold

// All motion is relative to the untransformed ticket. Match the v6 optical center,
// allowing space for the lower pile (0.971 ticket widths from photo center).
internal data class TicketLayout(val width: Float, val height: Float, val controls: Float) {
    val w = min(width * .89f, (height * .555f - controls) / .971f).coerceAtLeast(1f)
    val h = w / .675f
    val top = height * .445f - h * .405f
    val peek = min(top * .58f, width * .30f)
    val travel = top + h - peek
    // One aperture for the poster, the live TextureView and hit testing.
    val media = Rect((width - w) / 2 + .039f * w, top + .039f * w,
        (width + w) / 2 - .039f * w, top + mediaBottom(39f, 1000f / .675f, 0f) * w / 1000)
    val radius = .033f * w
}

private val ticketDate = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ROOT)
internal class TicketLabel(ticket: Ticket, total: Int, capture: String) {
    val video = ticket.photo.isVideo
    val settings = if (video) {
        ticket.photo.videoDurationMs?.takeIf { it > 0 }?.let { "视频  ·  ${videoTime(it)}" } ?: "视频"
    } else capture
    val id = ticket.number - 1
    val name = ticket.photo.displayName
    val date = ticketDate.format(Instant.ofEpochMilli(ticket.photo.captureTimeMillis ?: ticket.photo.takenAt)
        .atZone(ZoneId.systemDefault()))
    val number = String.format(Locale.ROOT, "%02d / %02d", ticket.number, total)
}

internal data class VisibleTicket(val index: Int, val label: TicketLabel, val image: TicketImage?,
    val flight: FlyingTicket? = null)

private fun smooth(value: Float): Float {
    val t = value.coerceIn(0f,1f)
    return t * t * (3 - 2 * t)
}
private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

/** Render in a 1000-unit wide coordinate system so type, perforations and the
 * folded edge stay registered as the photo rotates and changes scale. */
internal class TicketPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val videoClip = Path()
    private val matrix = Matrix()
    private val rect = RectF()
    private val favorite = PathParser.createPathFromPathData("M12 21 3.5 12.3C-2 6.4 6.5-.8 12 5.5 17.5-.8 26 6.4 20.5 12.3Z")
    private val trash = PathParser.createPathFromPathData("M3 6h18M9 6V3h6v3M5 6l1 13q0 2 2 2h8q2 0 2-2l1-13M10 10v7m4-7v7")
    private val undo = PathParser.createPathFromPathData("M9 3 3 9l6 6M3 9h11a6 6 0 0 1 0 12")
    private val height = 1000f / .675f
    private val hintGradient = LinearGradient(0f, height - 500f, 0f, height - 39f,
        Color.TRANSPARENT, 0x77120E08, Shader.TileMode.CLAMP)
    private val tilts = floatArrayOf(-4.5f,5f,-3f,4f,-6f,3.5f,-4f,5.5f)
    private val ink = 0xFF211F1E.toInt()
    private val red = 0xFFDE4137.toInt()

    // Blur and perforate the stock only once. Rebuilding a path mask and
    // blurring it at screen resolution for every layer every frame is costly.
    private val openPaper = stock(true)
    private val foldedPaper = stock(false)
    private val shades = Array(129) { level ->
        val v = 127 + level
        LightingColorFilter(Color.rgb(v, v, v), 0)
    }

    private fun stock(perforated: Boolean): Bitmap {
        val paper = Bitmap.createBitmap(640, 841, Bitmap.Config.ARGB_8888)
        val c = Canvas(paper)
        c.scale(.5f, .5f)
        c.translate(140f, 80f)
        val path = Path()
        path.addRoundRect(0f, 0f, 1000f, height, 54f, 54f, Path.Direction.CW)
        if (perforated) {
            val holes = Path()
            holes.addCircle(0f, height * .81f, 23f, Path.Direction.CW)
            holes.addCircle(1000f, height * .81f, 23f, Path.Direction.CW)
            path.op(holes, Path.Op.DIFFERENCE)
        }
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            setShadowLayer(45f, 0f, 32f, 0x24251C11)
        }
        c.drawPath(path, white)
        return paper
    }

    private fun shade(light: Float) = if (light >= 1f) null else
        shades[((light * 255f).toInt() - 127).coerceIn(0, shades.lastIndex)]

    fun icon(canvas: Canvas, action: SortAction?, x: Float, y: Float, size: Float, tint: Int? = null) {
        canvas.save()
        canvas.translate(x - size / 2, y - size / 2)
        canvas.scale(size / 24f, size / 24f)
        paint.color = tint ?: when(action) {
            SortAction.Favorite -> ink
            SortAction.Delete -> red
            null -> 0xFF79746C.toInt()
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.8f
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeCap = Paint.Cap.ROUND
        val path = when (action) {
            SortAction.Favorite -> favorite
            SortAction.Delete -> trash
            null -> undo
        }
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        canvas.restore()
    }

    fun draw(canvas: Canvas, layout: TicketLayout, session: QuickSortSession, cards: List<VisibleTicket>,
        progress: Float) {
        val moving = progress < 1f
        var pending = 0f
        for (item in cards) {
            val flight = item.flight
            if (flight != null) {
                pending += flight.remaining
                continue
            }
            val depth = session.cursor - item.index + session.y
            if (depth >= 1 && depth < 4) {
                canvas.save()
                canvas.translate(0f, -layout.peek * 1.6f * (1 - progress))
                parked(canvas, layout, item, depth)
                canvas.restore()
            }
        }
        // While a print flies out, its uncompleted reveal still contributes to
        // every layer behind it. Re-keying the pile cannot reset its depth.
        for (i in cards.indices.reversed()) {
            val item = cards[i]
            if (item.flight != null) continue
            val depth = session.cursor - item.index + session.y
            when {
                depth >= 1 -> continue
                depth > 0 -> parked(canvas, layout, item, depth)
                depth == 0f && moving -> morph(canvas, layout, item, progress)
                depth == 0f -> printAt(canvas,layout,item,pending,session.x,session.lift)
                else -> {
                    val layer = -depth + pending - revealProgress(session.x)
                    if (layer >= 3f) continue
                    printAt(canvas, layout, item, layer, progress = progress)
                }
            }
        }
        for (i in cards.indices.reversed()) {
            val item = cards[i]
            val flight = item.flight ?: continue
            pending = (pending - flight.remaining).coerceAtLeast(0f)
            printAt(canvas, layout, item, pending, flight.x, flight.lift)
        }
    }

    private fun printAt(c: Canvas, l: TicketLayout, item: VisibleTicket, layer: Float,
        x: Float = 0f, lift: Float = 0f, progress: Float = 1f) {
        val level = layer.toInt() + smooth(layer % 1)
        val bottom = level.coerceIn(0f, 1f)
        val rear = (level - 1).coerceAtLeast(0f)
        val dy = .039f * bottom + .038f * rear + lift - .05f * x * x
        transform(c, l, x * .82f * l.w, dy * l.h, x.sign * min(29f,abs(x) * 26),
            1f - .087f * bottom - .08f * rear)
        paper(c, item, stub = 1f - bottom, light = 1 - .12f * bottom + .04f * rear,
            photoLight = 1f - .43f * bottom, alpha = (3f - level).coerceIn(0f,1f) * progress,
            swipe = x, edgeOnly = layer >= 1f && x == 0f)
        c.restore()
    }

    // The same shader stays on screen throughout the pinch. Interpolate its
    // clipping window from fit-center to the cropped opening in the paper.
    private fun morph(c: Canvas, l: TicketLayout, item: VisibleTicket, t: Float) {
        transform(c, l, 0f, 0f, 0f, 1f)
        paper(c, item, stub = t, alpha = t, stockOnly = true)
        c.restore()
        val image = item.image ?: return
        val w = image.frame.width * image.geometry.crop.width
        val h = image.frame.height * image.geometry.crop.height
        val fit = min(l.width / w, l.height / h)
        val dx = (l.width - w * fit) / 2
        val dy = (l.height - h * fit) / 2
        rect.set(mix(dx, l.media.left, t), mix(dy, l.media.top, t),
            mix(l.width - dx, l.media.right, t), mix(l.height - dy, l.media.bottom, t))
        drawImage(c, image, l.radius * t, 1f, item.label.video)
    }

    private fun transform(c: Canvas, l: TicketLayout, dx: Float, dy: Float, angle: Float, scale: Float) {
        c.save()
        c.translate(l.width / 2 + dx,l.top + .9f * l.h + dy)
        c.rotate(angle)
        val factor = l.w * scale / 1000
        c.scale(factor, factor)
        c.translate(-500f,-.9f * height)
    }

    private fun parked(c: Canvas, l: TicketLayout, item: VisibleTicket, depth: Float) {
        val id = item.label.id
        val side = if (item.index % 2 == 0) -1f else 1f
        val progress = min(1f,depth)
        val fold = smooth((progress - .12f) / .77f)
        val back = smooth(depth - 1)
        val far = smooth(depth - 2)
        val tilt = tilts[id % tilts.size]
        val angle = mix(tilt, side * (14 + id % 4 + 3 * far),back)
        val offset = mix(tilt * .004f,side * (.085f + .004f * (id % 3) + .009f * far),back)
        val scale = mix(1f, min(.75f,l.width * .385f / l.w) * (1 - .045f * back - .025f * far),fold)
        val dy = -l.travel * progress + .1f * l.h * (1 - scale) - l.peek * (.16f * back + .11f * far)
        transform(c, l, l.width * offset * smooth(progress), dy, angle * smooth(progress), scale)
        paper(c,item,fold = fold, stub = 1 - smooth(progress / .36f),
            hint = smooth((progress - .8f) / .2f) * (1 - back), light = 1 - .10f * back - .06f * far,
            alpha = 1 - smooth(depth - 3))
        c.restore()
    }

    private fun paper(c: Canvas, item: VisibleTicket, fold: Float = 0f, stub: Float = 1f,
        light: Float = 1f, photoLight: Float = 1f, hint: Float = 0f, alpha: Float = 1f, swipe: Float = 0f,
        edgeOnly: Boolean = false, stockOnly: Boolean = false) {
        if (alpha <= 0) return
        val top = height * .34f * fold
        val seam = height * .81f
        if (edgeOnly) c.clipRect(-140f, height * .89f, 1140f, height + 120f)
        val ratio = 1 - .34f * fold
        rect.set(-140f, top - 80f * ratio, 1140f, height + 120f * ratio)
        paint.color = Color.WHITE
        paint.alpha = (255 * alpha).toInt()
        paint.colorFilter = shade(light)
        c.drawBitmap(if (fold < .08f) openPaper else foldedPaper, null, rect, paint)
        paint.colorFilter = null
        if (edgeOnly) return
        if (stockOnly) {
            label(c, item.label, seam, stub)
            return
        }
        val imageTop = top + 39
        val imageBottom = mediaBottom(imageTop, height, fold)
        rect.set(39f,imageTop,961f,imageBottom)
        drawImage(c, item.image, 33f, light * photoLight, item.label.video && fold == 0f)
        if (hint > 0) {
            paint.shader = hintGradient
            paint.alpha = (255 * hint).toInt()
            c.drawRoundRect(rect, 33f, 33f, paint)
            paint.shader = null
            paint.color = Color.argb((255 * hint).toInt(),255,255,255)
            paint.strokeWidth = 16f
            paint.strokeCap = Paint.Cap.ROUND
            paint.setShadowLayer(15f,0f,5f,0xA0000000.toInt())
            c.drawLine(459f,imageBottom - 95,500f,imageBottom - 60,paint)
            c.drawLine(500f,imageBottom - 60,541f,imageBottom - 95,paint)
            paint.clearShadowLayer()
        }
        if (abs(swipe) > .025f) badge(c,swipe)
        if (stub > 0) label(c,item.label,seam,stub)
    }

    private fun drawImage(c: Canvas, image: TicketImage?, radius: Float, brightness: Float, fitVideo: Boolean) {
        if (fitVideo) {
            // Match GalleryVideoSurface's fit-center even for wide movies.
            paint.color = 0xFF161616.toInt()
            c.drawRoundRect(rect, radius, radius, paint)
            val bitmap = image?.bitmap?.takeUnless { it.isRecycled } ?: return
            videoClip.rewind()
            videoClip.addRoundRect(rect, radius, radius, Path.Direction.CW)
            val scale = min(rect.width() / bitmap.width, rect.height() / bitmap.height)
            matrix.setScale(scale, scale)
            matrix.postTranslate(rect.centerX() - bitmap.width * scale / 2,
                rect.centerY() - bitmap.height * scale / 2)
            c.save()
            c.clipPath(videoClip)
            paint.colorFilter = shade(brightness)
            c.drawBitmap(bitmap, matrix, paint)
            paint.colorFilter = null
            c.restore()
            return
        }
        if (image != null && !image.bitmap.isRecycled) {
            val bitmap = image.bitmap
            val geometry = image.geometry
            val frame = image.frame
            val zoom = maxOf(rect.width() / (frame.width * geometry.crop.width),
                rect.height() / (frame.height * geometry.crop.height))
            matrix.setTranslate(-bitmap.width / 2f, -bitmap.height / 2f)
            matrix.postRotate(geometry.rotation)
            matrix.postTranslate((.5f - geometry.crop.centerX) * frame.width,
                (.5f - geometry.crop.centerY) * frame.height)
            matrix.postScale(zoom, zoom)
            matrix.postTranslate(rect.centerX(), rect.centerY())
            image.shader.setLocalMatrix(matrix)
            // The stock fades independently. Never inherit its opacity on
            // the shared photo, including the very first and last pinch frame.
            paint.alpha = 255
            paint.shader = image.shader
            paint.colorFilter = shade(brightness)
            c.drawRoundRect(rect, radius, radius, paint)
            paint.colorFilter = null
            paint.shader = null
        } else {
            paint.color = 0xFFECEBE7.toInt()
            c.drawRoundRect(rect, radius, radius, paint)
        }
    }

    private fun label(c: Canvas, data: TicketLabel, seam: Float, opacity: Float) {
        paint.color = 0xFFD8D5CE.toInt()
        paint.alpha = (255 * opacity).toInt()
        paint.strokeWidth = 4f
        paint.strokeCap = Paint.Cap.BUTT
        for (x in 29..955 step 26) c.drawLine(x.toFloat(),seam,x + 13f,seam,paint)
        text.typeface = Typeface.SERIF
        text.color = ink
        text.alpha = paint.alpha
        text.textSize = 55f
        c.drawText(data.date,63f,seam + 109,text)
        text.typeface = Typeface.MONOSPACE
        text.textSize = 32f
        text.textAlign = Paint.Align.RIGHT
        text.color = 0xFF767470.toInt()
        text.alpha = paint.alpha
        c.drawText(data.number,937f,seam + 104,text)
        text.textAlign = Paint.Align.LEFT
        if (data.settings.isNotEmpty()) {
            text.typeface = Typeface.DEFAULT
            text.color = ink
            text.alpha = paint.alpha
            text.textSize = 40f
            val width = text.measureText(data.settings)
            if (width > 874f) text.textSize *= 874f / width
            c.drawText(data.settings,63f,seam + 171,text)
        }
        text.typeface = Typeface.MONOSPACE
        text.textSize = 32f
        text.color = 0xFF797875.toInt()
        text.alpha = paint.alpha
        c.drawText(TextUtils.ellipsize(data.name, text, 874f, TextUtils.TruncateAt.MIDDLE).toString(),
            63f,seam + if (data.settings.isEmpty()) 178 else 226,text)
    }

    private fun badge(c: Canvas, x: Float) {
        val keep = x < 0
        val left = if (keep) 686f else 89f
        val a = (255 * ((abs(x) - .025f) / .21f).coerceIn(0f,1f)).toInt()
        paint.color = if (keep) 0xFFFFDB55.toInt() else 0xFFDF4439.toInt()
        paint.alpha = a
        c.drawRoundRect(left,89f,left + 225,193f,23f,23f,paint)
        text.typeface = Typeface.DEFAULT_BOLD
        text.textSize = 50f
        text.color = if (keep) ink else Color.WHITE
        text.alpha = a
        c.drawText(if (keep) "收藏" else "删除",left + 95,159f,text)
        icon(c,if (keep) SortAction.Favorite else SortAction.Delete,left + 55,141f,50f,text.color)
    }
}
