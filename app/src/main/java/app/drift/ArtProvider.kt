package app.drift

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/** Draws each track's colour tile as a PNG so Android Auto and the lock screen can show it. */
class ArtProvider : ContentProvider() {
    companion object {
        private const val AUTHORITY = "app.drift.art"
        private const val SIZE = 320

        fun uriFor(title: String): Uri =
            Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("t").appendPath(title).build()
    }

    override fun onCreate() = true

    override fun getType(uri: Uri) = "image/png"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val title = uri.lastPathSegment ?: "♪"
        val dir = File(context!!.cacheDir, "art").apply { mkdirs() }
        val file = File(dir, "v1_" + Integer.toHexString(title.hashCode()) + ".png")
        if (!file.exists()) render(title, file)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun render(title: String, file: File) {
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val h = hueFor(title)
        val c1 = android.graphics.Color.HSVToColor(floatArrayOf(h, 0.55f, 0.92f))
        val c2 = android.graphics.Color.HSVToColor(floatArrayOf((h + 55f) % 360f, 0.75f, 0.45f))
        val bg = Paint().apply {
            shader = LinearGradient(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), c1, c2, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), bg)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(235, 255, 255, 255)
            textSize = SIZE * 0.32f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val y = SIZE / 2f - (text.ascent() + text.descent()) / 2f
        canvas.drawText(initials(title), SIZE / 2f, y, text)
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(file)
        bmp.recycle()
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?) = 0
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
}
