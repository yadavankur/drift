package app.drift

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

data class Track(
    val id: Long,
    val title: String,
    val subtitle: String,
    val search: String,
    val durationMs: Long,
    val addedSec: Long,
    val uri: Uri,
    /** Folder relative to storage root, always ending in "/", e.g. "Music/". */
    val folder: String,
    val fileName: String,
    val sizeBytes: Long,
    val mime: String,
    /** Survives rescans and reinstalls (MediaStore ids don't). */
    val key: String,
    val artist: String = "",
    val album: String = "",
)

/** A field's text for rule playlists (lowercase). "Anything" is what the search box matches. */
fun Track.smartText(f: Smart.Field): String = when (f) {
    Smart.Field.ANY -> search
    Smart.Field.TITLE -> title.lowercase()
    Smart.Field.ARTIST -> artist.lowercase()
    Smart.Field.ALBUM -> album.lowercase()
    Smart.Field.FOLDER -> folder.lowercase()
    Smart.Field.FILE -> fileName.lowercase()
}

fun Smart.Group.matches(t: Track): Boolean = Smart.matches(this) { t.smartText(it) }

/** The fingerprint a queue item carries (falls back to its id). */
fun MediaItem.driftKey(): String = KeyAliases.resolve(mediaMetadata.extras?.getString("key") ?: mediaId)

/** Old fingerprint → new one, after a rename, for songs already sitting in the queue. */
object KeyAliases {
    private val map = java.util.concurrent.ConcurrentHashMap<String, String>()
    fun add(old: String, new: String) { map[old] = new }
    fun resolve(k: String): String = map[k] ?: k
}

/** Search match; whole-word means letters/digits on either side don't count (so "OST" ≠ "Ghost"). */
fun matchesQuery(search: String, query: String, wholeWord: Boolean): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return false
    if (!wholeWord) return search.contains(q)
    return Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(q) + "(?![\\p{L}\\p{N}])").containsMatchIn(search)
}

/** "Music · /Nintendo//OST/" for the car and lock screen. */
fun Track.carSubtitle(): String {
    val label = PlaylistStore.peek()?.playlistNamesFor(key)?.let { playlistLabel(it) }
    return if (label != null) "$subtitle  ·  $label" else subtitle
}

val Track.art: Uri get() = ArtProvider.uriForTrack(this)

fun Track.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setArtist(carSubtitle())
                .setArtworkUri(ArtProvider.uriForTrack(this))
                .setExtras(Bundle().apply { putString("key", key) })
                .build()
        )
        .build()

object Library {
    private fun known(s: String?): String? =
        s?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown>" }

    @Suppress("DEPRECATION")
    fun scan(context: Context): List<Track> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val folderColumn =
            if (Build.VERSION.SDK_INT >= 29) MediaStore.Audio.Media.RELATIVE_PATH else MediaStore.Audio.Media.DATA
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.MIME_TYPE,
            folderColumn,
        )
        val selection =
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 30000"
        val out = mutableListOf<Track>()
        context.contentResolver.query(collection, projection, selection, null, null)?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val addedCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val mimeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
            val folderCol = c.getColumnIndexOrThrow(folderColumn)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val raw = c.getString(titleCol) ?: "Unknown"
                val title = Names.clean(raw)
                val subtitle = known(c.getString(artistCol))
                    ?: known(c.getString(albumCol))
                    ?: "Unknown artist"
                val duration = c.getLong(durCol)
                val fileName = c.getString(nameCol) ?: raw
                out += Track(
                    id = id,
                    title = title,
                    subtitle = subtitle,
                    search = "$title $subtitle $raw".lowercase(),
                    durationMs = duration,
                    addedSec = c.getLong(addedCol),
                    uri = ContentUris.withAppendedId(collection, id),
                    folder = normaliseFolder(c.getString(folderCol)),
                    fileName = fileName,
                    sizeBytes = c.getLong(sizeCol),
                    mime = c.getString(mimeCol) ?: "audio",
                    key = "${fileName.lowercase()}|${duration / 1000}",
                    artist = known(c.getString(artistCol)).orEmpty(),
                    album = known(c.getString(albumCol)).orEmpty(),
                )
            }
        }
        return out.sortedBy { it.title.lowercase() }
    }

    /** RELATIVE_PATH is already "Music/x/"; on old Android DATA is a full file path. */
    private fun normaliseFolder(raw: String?): String {
        if (raw == null) return ""
        if (!raw.startsWith("/")) return if (raw.endsWith("/")) raw else "$raw/"
        val dir = raw.substringBeforeLast('/')
        val rel = Regex("^/storage/(emulated/\\d+|[^/]+)/?").replace(dir, "")
        return if (rel.isEmpty()) "" else "$rel/"
    }

    /** Every folder and parent folder, with how many tracks sit under it. */
    fun folders(tracks: List<Track>): List<Pair<String, Int>> {
        val counts = sortedMapOf<String, Int>(String.CASE_INSENSITIVE_ORDER)
        tracks.forEach { t ->
            val parts = t.folder.trimEnd('/').split('/').filter { it.isNotEmpty() }
            for (i in 1..parts.size) {
                val f = parts.take(i).joinToString("/") + "/"
                counts[f] = (counts[f] ?: 0) + 1
            }
        }
        return counts.map { it.key to it.value }
    }
}

fun bucketFor(addedSec: Long, nowSec: Long): String {
    val days = (nowSec - addedSec) / 86_400
    return when {
        days < 7 -> "This week"
        days < 14 -> "Last week"
        days < 31 -> "This month"
        days < 92 -> "This quarter"
        days < 365 -> "This year"
        else -> "Older"
    }
}

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

fun formatSize(bytes: Long): String =
    if (bytes >= 1_048_576) "%.1f MB".format(bytes / 1_048_576.0) else "%d KB".format(bytes / 1024)
