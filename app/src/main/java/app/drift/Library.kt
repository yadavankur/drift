package app.drift

import android.content.ContentUris
import android.content.Context
import android.net.Uri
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
)

fun Track.toMediaItem(): MediaItem =
    MediaItem.Builder()
        .setMediaId(id.toString())
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setArtist(subtitle).build()
        )
        .build()

object Library {
    private fun known(s: String?): String? =
        s?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown>" }

    fun scan(context: Context): List<Track> {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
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
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val raw = c.getString(titleCol) ?: "Unknown"
                val title = Names.clean(raw)
                val subtitle = known(c.getString(artistCol))
                    ?: known(c.getString(albumCol))
                    ?: "Unknown artist"
                out += Track(
                    id = id,
                    title = title,
                    subtitle = subtitle,
                    search = "$title $subtitle $raw".lowercase(),
                    durationMs = c.getLong(durCol),
                    addedSec = c.getLong(addedCol),
                    uri = ContentUris.withAppendedId(collection, id),
                )
            }
        }
        return out.sortedBy { it.title.lowercase() }
    }
}

fun bucketFor(addedSec: Long, nowSec: Long): String {
    val days = (nowSec - addedSec) / 86_400
    return when {
        days < 7 -> "This week"
        days < 14 -> "Last week"
        days < 31 -> "This month"
        days < 365 -> "This year"
        else -> "Older"
    }
}

fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}
