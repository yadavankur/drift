package app.drift

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File

/**
 * Cover art for the app, lock screen and Android Auto:
 *  t/<trackId>/<title>  – the song's embedded art, else its colour tile
 *  l/<listId>/<title>   – two covers side by side from the list's songs, else a colour tile
 */
class ArtProvider : ContentProvider() {
    companion object {
        const val AUTHORITY = "app.drift.art"
        private const val TILE = 320
        private const val ART = 512

        /**
         * The emblem of the skin on show (a seasonal look's 🎄, or a skin's own), added to Drift's
         * generated tiles (#58). Part of the address, so the car fetches fresh tiles when it changes.
         */
        private fun Uri.Builder.emblem(): Uri.Builder {
            val e = runCatching { SkinStore.shown().emblem }.getOrDefault("")
            if (e.isNotEmpty()) appendQueryParameter("e", e)
            return this
        }

        fun uriFor(title: String): Uri =
            Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("x").appendPath(title).emblem().build()

        /** For the car's lists: like [uriForTrack], plus "emblem on real covers" when that's on. */
        fun uriForCarTrack(t: Track): Uri = uriForTrack(t).buildUpon().covers().build()

        /** Asks for the emblem on real album covers too, when the listener turned that on. */
        private fun Uri.Builder.covers(): Uri.Builder {
            if (runCatching { SkinStore.emblemCovers.value && SkinStore.shown().emblem.isNotEmpty() }.getOrDefault(false)) {
                appendQueryParameter("ec", "1")
            }
            return this
        }

        fun uriForTrack(t: Track): Uri =
            Uri.Builder().scheme("content").authority(AUTHORITY)
                .appendPath("t").appendPath(t.id.toString()).appendPath(t.title).emblem().build()

        /**
         * The art the car, lock screen and notification see: when someone other than the first
         * listener is listening, it carries their badge in the top-right corner (#43).
         */
        fun uriForPlayer(t: Track): Uri {
            val p = Profiles.current.intValue
            val b = Uri.Builder().scheme("content").authority(AUTHORITY)
                .appendPath("t").appendPath(t.id.toString()).appendPath(t.title).emblem().covers()
            if (p != 0) b.appendQueryParameter("p", p.toString()).appendQueryParameter("i", Profiles.label(p))
            return b.build()
        }

        fun uriForList(listId: String, title: String): Uri =
            Uri.Builder().scheme("content").authority(AUTHORITY)
                .appendPath("l").appendPath(listId).appendPath(title).emblem().build()
    }

    override fun onCreate() = true

    override fun getType(uri: Uri) = "image/png"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context!!
        val dir = File(ctx.cacheDir, "art").apply { mkdirs() }
        val seg = uri.pathSegments
        // Anyone can ask this provider for art, so the emblem is checked like any skin text.
        val emblem = uri.getQueryParameter("e")?.let { EmojiText.clean(it) }
        val file = when (seg.firstOrNull()) {
            "t" -> {
                var base = trackArt(ctx, dir, seg.getOrNull(1)?.toLongOrNull(), seg.getOrNull(2) ?: "♪", emblem)
                // Real covers get the emblem only when asked ("ec"), and only if there is one.
                if (emblem != null && uri.getQueryParameter("ec") == "1" && !base.name.startsWith("v1_")) base = emblemed(dir, base, emblem)
                val p = uri.getQueryParameter("p")?.toIntOrNull()
                if (p == null || p == 0) base else badged(dir, base, p, uri.getQueryParameter("i") ?: "")
            }
            "l" -> listArt(ctx, dir, seg.getOrNull(1) ?: "", seg.getOrNull(2) ?: "♪", emblem)
            else -> tile(dir, seg.getOrNull(1) ?: "♪", emblem)
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    // ---------- songs ----------

    /** The cached embedded cover for a song, or null if it has none. */
    private fun embeddedFile(ctx: Context, dir: File, id: Long): File? {
        val f = File(dir, "e_$id.png")
        if (f.exists()) return f
        val none = File(dir, "e_$id.none")
        if (none.exists()) return null
        val bmp = if (id < 0) {
            // A server song (#56): its cover comes from the server. A network failure isn't remembered.
            val bytes = try { Remote.cover(ctx, id) } catch (e: Exception) { return null }
            bytes?.let { decodeBounded(it) }
        } else extract(ctx, id)
        if (bmp == null) {
            none.createNewFile()
            return null
        }
        save(square(bmp, ART), f)
        return f
    }

    /** A song's own cover (never changed), or Drift's tile for it (which can carry an emblem). */
    private fun trackArt(ctx: Context, dir: File, id: Long?, title: String, emblem: String? = null): File =
        id?.let { embeddedFile(ctx, dir, it) } ?: tile(dir, title, emblem)

    private fun decodeBounded(bytes: ByteArray): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth > 8000 || bounds.outHeight > 8000) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= ART && bounds.outHeight / (sample * 2) >= ART) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    private fun extract(ctx: Context, id: Long): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id))
            val bytes = r.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= ART && bounds.outHeight / (sample * 2) >= ART) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (e: Exception) {
            null
        } finally {
            try { r.release() } catch (e: Exception) { }
        }
    }

    /** A quarter-circle in the listener's colour in the top-right corner, with their initial (or a ghost). */
    private fun badged(dir: File, base: File, p: Int, name: String): File {
        val out = File(dir, "b_${p}_${Integer.toHexString(name.hashCode())}_${base.name}")
        if (out.exists() && out.lastModified() >= base.lastModified()) return out
        val src = BitmapFactory.decodeFile(base.path) ?: return base
        val size = maxOf(src.width, src.height)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawBitmap(src, ((size - src.width) / 2f), ((size - src.height) / 2f), null)
        val r = size * 0.34f
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = listenerArgb(p) }
        c.drawCircle(size.toFloat(), 0f, r, fill)
        val guest = p == Profiles.GUEST
        val text = if (guest) "👻" else name.trim().let { n ->
            if (n.isEmpty()) "?" else String(Character.toChars(n.codePointAt(0))).uppercase()
        }
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (guest) android.graphics.Color.WHITE else 0xFF0B0D12.toInt()
            textSize = r * 0.62f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val cx = size - r * 0.40f
        val cy = r * 0.40f - (tp.descent() + tp.ascent()) / 2
        c.drawText(text, cx, cy, tp)
        save(bmp, out)
        return out
    }

    /** A copy of a real cover with the emblem in the bottom-left corner (#58). */
    private fun emblemed(dir: File, base: File, emblem: String): File {
        val out = File(dir, "e_${Integer.toHexString(emblem.hashCode())}_${base.name}")
        if (out.exists() && out.lastModified() >= base.lastModified()) return out
        val src = BitmapFactory.decodeFile(base.path) ?: return base
        val size = maxOf(src.width, src.height)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawBitmap(src, ((size - src.width) / 2f), ((size - src.height) / 2f), null)
        val r = size * 0.15f
        val cx = r * 1.25f
        val cy = size - r * 1.25f
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(120, 0, 0, 0) })
        EmojiSprites.render(emblem, (r * 1.7f).toInt())?.let { e -> c.drawBitmap(e, cx - e.width / 2f, cy - e.height / 2f, null) }
        save(bmp, out)
        return out
    }

    // ---------- lists & folders ----------

    private fun listArt(ctx: Context, dir: File, listId: String, title: String, emblem: String? = null): File {
        val tracks = try { CarLibrary(ctx).tracksForArt(listId) } catch (e: Exception) { emptyList() }
        val sample = tracks.take(12)
        val sig = Integer.toHexString((listId + sample.joinToString { it.id.toString() }).hashCode())
        val out = File(dir, "l_$sig.png")
        if (out.exists()) return out
        val covers = sample.mapNotNull { embeddedFile(ctx, dir, it.id) }.take(2)
        return when (covers.size) {
            0 -> tile(dir, title, emblem)
            1 -> covers[0]
            else -> {
                val a = BitmapFactory.decodeFile(covers[0].path)
                val b = BitmapFactory.decodeFile(covers[1].path)
                if (a == null || b == null) return covers[0]
                val bmp = Bitmap.createBitmap(ART, ART, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                val half = ART / 2
                val q = ART / 4
                // Middle strip of each cover, side by side.
                c.drawBitmap(a, Rect(q, 0, q + half, ART), Rect(0, 0, half, ART), null)
                c.drawBitmap(b, Rect(q, 0, q + half, ART), Rect(half, 0, ART, ART), null)
                c.drawRect(half - 2f, 0f, half + 2f, ART.toFloat(), Paint().apply { color = 0xFF0B0D12.toInt() })
                save(bmp, out)
                out
            }
        }
    }

    // ---------- helpers ----------

    private fun square(src: Bitmap, size: Int): Bitmap {
        val s = minOf(src.width, src.height)
        val cropped = Bitmap.createBitmap(src, (src.width - s) / 2, (src.height - s) / 2, s, s)
        return Bitmap.createScaledBitmap(cropped, size, size, true)
    }

    private fun save(bmp: Bitmap, file: File) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(file)
    }

    private fun tile(dir: File, title: String, emblem: String? = null): File {
        val tag = if (emblem.isNullOrEmpty()) "" else "_" + Integer.toHexString(emblem.hashCode())
        val file = File(dir, "v1_" + Integer.toHexString(title.hashCode()) + tag + ".png")
        if (file.exists()) return file
        val bmp = Bitmap.createBitmap(TILE, TILE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val h = hueFor(title)
        val c1 = android.graphics.Color.HSVToColor(floatArrayOf(h, 0.55f, 0.92f))
        val c2 = android.graphics.Color.HSVToColor(floatArrayOf((h + 55f) % 360f, 0.75f, 0.45f))
        val bg = Paint().apply {
            shader = LinearGradient(0f, 0f, TILE.toFloat(), TILE.toFloat(), c1, c2, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, TILE.toFloat(), TILE.toFloat(), bg)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(235, 255, 255, 255)
            textSize = TILE * 0.32f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val y = TILE / 2f - (text.ascent() + text.descent()) / 2f
        canvas.drawText(initials(title), TILE / 2f, y, text)
        if (!emblem.isNullOrEmpty()) {
            // The season's or skin's emblem in the bottom-left corner, on a soft dark disc.
            val r = TILE * 0.17f
            val cx = r * 1.25f
            val cy = TILE - r * 1.25f
            canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.argb(110, 0, 0, 0) })
            EmojiSprites.render(emblem, (r * 1.7f).toInt())?.let { e ->
                canvas.drawBitmap(e, cx - e.width / 2f, cy - e.height / 2f, null)
            }
        }
        save(bmp, file)
        return file
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
}
