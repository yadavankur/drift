package app.drift

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** The shown skin's decoded pictures, by file name. */
val LocalSkinArt = staticCompositionLocalOf<Map<String, ImageBitmap>> { emptyMap() }

/**
 * A checked skin with its pictures decoded (#24). [skin] already uses Drift's own picture names;
 * [pngs] are Drift's re-saved images (empty when loading Drift's own stored copy).
 */
class PreparedSkin(
    val skin: Skin,
    val notes: List<String>,
    val art: Map<String, ImageBitmap>,
    val pngs: Map<String, ByteArray>,
)

object SkinArt {
    /**
     * Decodes each picture once, shrunk to its slot's size, and (when [encode]) re-saves it as a
     * PNG of Drift's own making, so the stored skin never holds bytes Drift didn't write.
     * A picture that can't be read is left out, with a note; the rest of the skin still works.
     */
    fun prepare(r: SkinFile.Result.Ok, encode: Boolean = true): PreparedSkin {
        val notes = r.notes.toMutableList()
        val slots = LinkedHashMap<PictureSlot, Picture>()
        val art = HashMap<String, ImageBitmap>()
        val pngs = HashMap<String, ByteArray>()
        for ((slot, pic) in r.skin.pictures.slots) {
            val bytes = r.files[pic.file] ?: continue
            val bmp = try { decode(bytes, slot.maxSide) } catch (t: Throwable) { null }
            if (bmp == null) { notes += "images.${slot.id}: ${pic.file} couldn't be read, so it was left out"; continue }
            val name = SkinPictures.canonicalName(slot)
            if (encode) {
                val out = ByteArrayOutputStream()
                if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) { notes += "images.${slot.id} couldn't be saved"; continue }
                pngs[name] = out.toByteArray()
            }
            slots[slot] = pic.copy(file = name)
            art[name] = bmp.asImageBitmap()
        }
        return PreparedSkin(r.skin.copy(pictures = SkinPictures(slots)), notes, art, pngs)
    }

    /** Decodes within limits; null if the decoder and the header disagree, or it fails. */
    fun decode(bytes: ByteArray, maxSide: Int): Bitmap? {
        val (_, w, h) = PictureCheck.header(bytes) ?: return null
        if (PictureCheck.problem(bytes) != null) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth != w || bounds.outHeight != h) return null
        var sample = 1
        while (max(w, h) / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val longest = max(b.width, b.height)
        if (longest <= maxSide) return b
        val k = maxSide.toFloat() / longest
        val scaled = Bitmap.createScaledBitmap(b, (b.width * k).roundToInt().coerceAtLeast(1), (b.height * k).roundToInt().coerceAtLeast(1), true)
        if (scaled !== b) b.recycle()
        return scaled
    }
}

private fun Blend.mode(): BlendMode = when (this) {
    Blend.Normal -> BlendMode.SrcOver
    Blend.Screen -> BlendMode.Screen
    Blend.Add -> BlendMode.Plus
}

/** Draws [img] into [dst]; [cover] crops to fill, otherwise it's fitted. Mirrors when asked. */
internal fun DrawScope.drawPicture(img: ImageBitmap, pic: Picture, dst: Rect, cover: Boolean = false, flipX: Boolean = false, flipY: Boolean = false) {
    if (dst.width < 1f || dst.height < 1f) return
    val iw = img.width.toFloat(); val ih = img.height.toFloat()
    var src = Rect(0f, 0f, iw, ih)
    var out = dst
    if (cover) {
        val k = max(dst.width / iw, dst.height / ih)
        val sw = dst.width / k; val sh = dst.height / k
        src = Rect((iw - sw) / 2, (ih - sh) / 2, (iw + sw) / 2, (ih + sh) / 2)
    } else {
        val k = minOf(dst.width / iw, dst.height / ih)
        val w = iw * k; val h = ih * k
        out = Rect(dst.center.x - w / 2, dst.center.y - h / 2, dst.center.x + w / 2, dst.center.y + h / 2)
    }
    scale(if (flipX) -1f else 1f, if (flipY) -1f else 1f, pivot = out.center) {
        drawImage(
            img,
            srcOffset = IntOffset(src.left.roundToInt(), src.top.roundToInt()),
            srcSize = IntSize(src.width.roundToInt().coerceAtLeast(1), src.height.roundToInt().coerceAtLeast(1)),
            dstOffset = IntOffset(out.left.roundToInt(), out.top.roundToInt()),
            dstSize = IntSize(out.width.roundToInt(), out.height.roundToInt()),
            alpha = pic.opacity,
            blendMode = pic.blend.mode(),
        )
    }
}

/**
 * Full-screen pictures: background (cropped to fill, darkened by its dim), top and bottom (full
 * width), corners (mirrored to fit each). Over any of these, a soft shade behind the header and
 * the controls keeps them readable whatever the picture is.
 */
internal fun DrawScope.drawScreenPictures(p: SkinPictures, art: Map<String, ImageBitmap>, background: Color) {
    p[PictureSlot.Background]?.let { pic ->
        art[pic.file]?.let { img ->
            drawPicture(img, pic, Rect(Offset.Zero, size), cover = true)
            if (pic.dim > 0f) drawRect(Color.Black.copy(alpha = pic.dim))
        }
    }
    p[PictureSlot.Top]?.let { pic ->
        art[pic.file]?.let { img ->
            val h = size.width * img.height / img.width
            drawPicture(img, pic, Rect(0f, 0f, size.width, h))
        }
    }
    p[PictureSlot.Bottom]?.let { pic ->
        art[pic.file]?.let { img ->
            val h = size.width * img.height / img.width
            drawPicture(img, pic, Rect(0f, size.height - h, size.width, size.height))
        }
    }
    p[PictureSlot.Corner]?.let { pic ->
        art[pic.file]?.let { img ->
            val w = size.width * pic.scale
            val h = w * img.height / img.width
            for (c in pic.where) {
                val right = c == Corner.TopRight || c == Corner.BottomRight
                val bottom = c == Corner.BottomLeft || c == Corner.BottomRight
                val x = if (right) size.width - w else 0f
                val y = if (bottom) size.height - h else 0f
                drawPicture(img, pic, Rect(x, y, x + w, y + h), flipX = right, flipY = bottom)
            }
        }
    }
    if (p[PictureSlot.Background] != null || p[PictureSlot.Corner] != null || p[PictureSlot.Top] != null || p[PictureSlot.Bottom] != null) {
        val shade = background.copy(alpha = 0.65f)
        drawRect(Brush.verticalGradient(listOf(shade, Color.Transparent), 0f, size.height * 0.12f), size = size.copy(height = size.height * 0.12f))
        val top = size.height * 0.55f
        drawRect(
            Brush.verticalGradient(listOf(Color.Transparent, shade), top, size.height),
            topLeft = Offset(0f, top),
            size = size.copy(height = size.height - top),
        )
    }
}

/** A picture centred in this canvas, [across] px wide (square slots: frame, centrepiece). */
internal fun DrawScope.drawCentredPicture(pic: Picture, art: Map<String, ImageBitmap>, across: Float) {
    val img = art[pic.file] ?: return
    val c = center
    drawPicture(img, pic, Rect(c.x - across / 2, c.y - across / 2, c.x + across / 2, c.y + across / 2))
}

/** Emoji drawn once into small pictures, then reused every frame (#62). */
internal object EmojiSprites {
    private const val SIZE = 96
    private val cache = HashMap<String, ImageBitmap?>()

    fun get(emoji: String): ImageBitmap? = synchronized(cache) {
        cache.getOrPut(emoji) { render(emoji, SIZE)?.asImageBitmap() }
    }

    /** [emoji] centred in a [size] px square bitmap (for the car's tiles too). */
    fun render(emoji: String, size: Int): Bitmap? = try {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size * 0.8f
            textAlign = android.graphics.Paint.Align.CENTER
        }
        val y = size / 2f - (p.ascent() + p.descent()) / 2f
        c.drawText(emoji, size / 2f, y, p)
        bmp
    } catch (e: Throwable) {
        null
    }
}
