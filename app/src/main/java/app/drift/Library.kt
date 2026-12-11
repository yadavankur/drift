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
    /** The album / folder as shown (empty when it adds nothing): see [SongLine]. */
    val albumShown: String = "",
    val folderShown: String = "",
    /** Under the title in Now Playing (artists, or artists /folder/ when there's no album). */
    val underTitle: String = "",
)

/** A song as rule playlists see it, with the current listener's stats. */
class TrackSong(private val t: Track, private val store: PlaylistStore?, private val fav: Set<String>, private val inLists: Set<String>) : Smart.Song {
    override val now: Long = System.currentTimeMillis()
    override fun text(f: Smart.Field): String = when (f) {
        Smart.Field.ANY -> t.search
        Smart.Field.TITLE -> t.title.lowercase()
        Smart.Field.ARTIST -> t.artist.lowercase()
        Smart.Field.ALBUM -> t.album.lowercase()
        Smart.Field.FOLDER -> t.folder.lowercase()
        Smart.Field.FILE -> t.fileName.lowercase()
        Smart.Field.PLAYLIST -> store?.playlistNamesFor(t.key)?.joinToString("\n")?.lowercase().orEmpty()
        else -> ""
    }
    override fun number(f: Smart.Field): Double = when (f) {
        Smart.Field.PLAYS30 -> PlayStats.plays30(t.key).toDouble()
        Smart.Field.PLAYS -> PlayStats.totalPlays(t.key).toDouble()
        Smart.Field.FINISHES -> Scores.finishes(t.key).toDouble()
        Smart.Field.SKIPS -> Scores.skipCount(t.key).toDouble()
        Smart.Field.LENGTH -> t.durationMs / 60_000.0
        Smart.Field.SCORE -> Scores.weight(t.key, t.key in fav, t.key in inLists)
        else -> 0.0
    }
    override fun date(f: Smart.Field): Long? = when (f) {
        Smart.Field.ADDED -> t.addedSec * 1000
        Smart.Field.PLAYED -> PlayStats.lastPlayedEver(t.key)
        else -> null
    }
    override fun flag(f: Smart.Field): Boolean = when (f) {
        Smart.Field.HEARTED -> t.key in fav
        Smart.Field.RARE -> Scores.rarelyEnjoyed(t.key)
        else -> false
    }
}

/** Runs a rule playlist over [tracks]: filter, sort and limit. */
fun Smart.Group.run(tracks: List<Track>, store: PlaylistStore?): List<Track> {
    val fav = store?.favouriteKeys().orEmpty()
    val inLists = store?.playlistKeys().orEmpty()
    return Smart.apply(this, tracks) { TrackSong(it, store, fav, inLists) }
}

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

/** The line under the song in the car and on the lock screen. (Which lists it's in no longer shows: #43.) */
fun Track.carSubtitle(): String = subtitle

val Track.art: Uri get() = ArtProvider.uriForTrack(this)

/**
 * The line under the title on the lock screen, media notification and car (#63): a server song
 * starts with "☁ <server>" so it's always clear when Drift is streaming. Phone songs are unchanged.
 */
fun Track.playerLine(): String = if (isRemote) Notices.serverLine(carSubtitle(), folder) else carSubtitle()

fun Track.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(uri)
        .setMediaMetadata(
            // ☰ after the title when the song is in any of your lists (#55): which ones doesn't matter here.
            // On Talk Like a Pirate Day the title rolls its r's, on screen only (#59).
            MediaMetadata.Builder().setTitle((if (SkinStore.pirate()) Seasonal.pirate(title) else title).let {
                if (PlaylistStore.peek()?.playlistNamesFor(key)?.isNotEmpty() == true) "$it  ☰" else it
            })
                .setArtist(playerLine())
                .setArtworkUri(ArtProvider.uriForPlayer(this))
                .setExtras(Bundle().apply { putString("key", key) })
                .build()
        )
        .build()

object Library {
    private fun known(s: String?): String? =
        s?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown>" }

    @Suppress("DEPRECATION")
    fun scan(context: Context): List<Track> {
        val base = context.getSharedPreferences("drift", Context.MODE_PRIVATE).getString("base_folder", null) ?: "Music/"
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
                val folderPath = normaliseFolder(c.getString(folderCol))
                val parts = SongLine.of(title, known(c.getString(artistCol)), known(c.getString(albumCol)), folderPath, base)
                val subtitle = parts.line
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
                    folder = folderPath,
                    fileName = fileName,
                    sizeBytes = c.getLong(sizeCol),
                    mime = c.getString(mimeCol) ?: "audio",
                    key = "${fileName.lowercase()}|${duration / 1000}",
                    artist = known(c.getString(artistCol)).orEmpty(),
                    album = SongLine.realAlbum(known(c.getString(albumCol)), folderPath),
                    albumShown = parts.album,
                    folderShown = parts.folder,
                    underTitle = parts.underTitle,
                )
            }
        }
        // Songs from music servers (#56), from their saved lists: no network needed.
        // A server copy of a song that's already on this phone is hidden: same title and artist, same length (±2 s).
        val here = out.groupBy { it.title.lowercase() + "|" + it.artist.lowercase() }
        val remote = if (Features.serversOn(context)) runCatching { Remote.tracks(context) }.getOrElse { emptyList() } else emptyList()
        out += remote.filter { r ->
            here[r.title.lowercase() + "|" + r.artist.lowercase()].orEmpty().none { kotlin.math.abs(it.durationMs - r.durationMs) <= 2000 }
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
