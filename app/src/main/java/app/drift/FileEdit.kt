package app.drift

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import java.io.File
import java.nio.ByteBuffer
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.coroutines.resume

/**
 * Changing the music files themselves: tags (#22) and trimming (#17).
 * Android only lets an app write a song through its content URI, so each edit copies the file
 * into Drift's cache, changes the copy, writes it back over the original and asks Android to
 * rescan it. Call everything here off the main thread.
 */
object FileEdit {
    init {
        TagOptionSingleton.getInstance().isAndroid = true
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
    }

    private val tagTypes = setOf("mp3", "m4a", "mp4", "flac", "ogg")
    private val trimTypes = setOf("mp3", "m4a", "mp4")

    fun ext(t: Track) = t.fileName.substringAfterLast('.', "").lowercase()
    fun canTag(t: Track) = t.id >= 0 && ext(t) in tagTypes
    fun canTrim(t: Track) = t.id >= 0 && ext(t) in trimTypes

    /** The tag fields Drift edits. */
    enum class Field(val label: String, val key: FieldKey) {
        TITLE("Title", FieldKey.TITLE),
        ARTIST("Artist", FieldKey.ARTIST),
        ALBUM("Album", FieldKey.ALBUM),
        YEAR("Year", FieldKey.YEAR),
        GENRE("Genre", FieldKey.GENRE),
        TRACK("Track number", FieldKey.TRACK),
    }

    private fun work(context: Context, t: Track, name: String = "edit") =
        File(context.cacheDir, "fileedit").apply { mkdirs() }.let { File(it, "$name.${ext(t)}") }

    private fun copyIn(context: Context, uri: Uri, dest: File) {
        context.contentResolver.openInputStream(uri)!!.use { i -> dest.outputStream().use { i.copyTo(it) } }
    }

    private fun writeBack(context: Context, uri: Uri, src: File) {
        context.contentResolver.openOutputStream(uri, "wt")!!.use { o -> src.inputStream().use { it.copyTo(o) } }
    }

    /** The song's current tags (missing fields are ""). */
    fun readTags(context: Context, t: Track): Map<Field, String> {
        val f = work(context, t, "read")
        return try {
            copyIn(context, t.uri, f)
            val tag = AudioFileIO.read(f).tag
            Field.values().associateWith { k -> runCatching { tag?.getFirst(k.key) }.getOrNull().orEmpty() }
        } finally { f.delete() }
    }

    /** Writes [changes] into the song's file; an empty value removes that field. */
    fun writeTags(context: Context, t: Track, changes: Map<Field, String>) {
        if (changes.isEmpty()) return
        val f = work(context, t)
        try {
            copyIn(context, t.uri, f)
            val af = AudioFileIO.read(f)
            val tag = af.tagOrCreateAndSetDefault
            changes.forEach { (k, v) ->
                if (v.isBlank()) runCatching { tag.deleteField(k.key) } else tag.setField(k.key, v.trim())
            }
            af.commit()
            writeBack(context, t.uri, f)
        } finally { f.delete() }
    }

    // ---------- Trim (#17) ----------

    /** Cuts the song's file to [startMs, endMs), keeping its tags and cover. Keeps the original for "Restore". */
    fun trim(context: Context, t: Track, startMs: Long, endMs: Long) {
        val src = work(context, t, "src")
        val out = work(context, t, "out")
        try {
            copyIn(context, t.uri, src)
            when (ext(t)) {
                "mp3" -> out.writeBytes(Mp3Trim.trim(src.readBytes(), startMs, endMs))
                else -> {
                    trimMp4(src, out, startMs, endMs)
                    // The muxer writes no tags: carry the original's (title, artist, cover…) across.
                    runCatching {
                        val tag = AudioFileIO.read(src).tag
                        if (tag != null) {
                            val af = AudioFileIO.read(out)
                            af.tag = tag
                            af.commit()
                        }
                    }
                }
            }
            keepOriginal(context, t, src)
            writeBack(context, t.uri, out)
        } finally {
            src.delete(); out.delete()
        }
    }

    private fun trimMp4(input: File, output: File, startMs: Long, endMs: Long) {
        val ex = MediaExtractor()
        ex.setDataSource(input.path)
        val ti = (0 until ex.trackCount).firstOrNull {
            ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: error("No audio track")
        val fmt = ex.getTrackFormat(ti)
        ex.selectTrack(ti)
        val mux = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            val track = mux.addTrack(fmt)
            mux.start()
            val startUs = startMs * 1000
            val endUs = endMs * 1000
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val size = if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0
            val buf = ByteBuffer.allocate(maxOf(size, 256 * 1024))
            val info = MediaCodec.BufferInfo()
            var first = -1L
            var wrote = 0
            while (true) {
                val n = ex.readSampleData(buf, 0)
                if (n < 0) break
                val time = ex.sampleTime
                if (time >= endUs) break
                if (time >= startUs) {
                    if (first < 0) first = time
                    val flags = if (ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    info.set(0, n, time - first, flags)
                    mux.writeSampleData(track, buf, info)
                    wrote++
                }
                ex.advance()
            }
            require(wrote > 0) { "Nothing left after the cut" }
            mux.stop()
        } finally {
            runCatching { mux.release() }
            ex.release()
        }
    }

    // ---------- Originals, so a trim can be undone ----------

    private fun originals(context: Context) = File(context.getExternalFilesDir(null) ?: context.filesDir, "originals").apply { mkdirs() }

    private fun originalFile(context: Context, t: Track) = File(originals(context), "${t.id}.${ext(t)}")

    private fun keepOriginal(context: Context, t: Track, src: File) {
        val dest = originalFile(context, t)
        if (!dest.exists()) src.copyTo(dest) // trimming again keeps the very first original
        // Keep the 30 newest originals.
        originals(context).listFiles()?.sortedByDescending { it.lastModified() }?.drop(30)?.forEach { it.delete() }
    }

    fun hasOriginal(context: Context, t: Track) = originalFile(context, t).exists()

    /** Puts the untrimmed file back. */
    fun restoreOriginal(context: Context, t: Track) {
        val f = originalFile(context, t)
        writeBack(context, t.uri, f)
        f.delete()
    }

    // ---------- After writing ----------

    private fun pathOf(context: Context, uri: Uri): String? = runCatching {
        @Suppress("DEPRECATION")
        context.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    /** Asks Android to re-read the files (new tags, new length); waits up to 10 s. */
    suspend fun rescan(context: Context, uris: List<Uri>) {
        val paths = uris.mapNotNull { pathOf(context, it) }
        if (paths.isEmpty()) return
        withTimeoutOrNull(10_000L) {
            suspendCancellableCoroutine<Unit> { cont ->
                var left = paths.size
                MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { _, _ ->
                    synchronized(this@FileEdit) {
                        left--
                        if (left == 0 && cont.isActive) cont.resume(Unit)
                    }
                }
            }
        }
    }

    /** Android's length for the song (ms), after a rescan. */
    fun durationOf(context: Context, uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DURATION), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) else null
        }
    }.getOrNull()
}
