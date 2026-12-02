package app.drift

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A playlist entry remembers both the MediaStore id and a fingerprint, so it survives rescans. */
data class Entry(val trackId: Long, val key: String)

data class Playlist(val id: String, val name: String, val entries: List<Entry>) {
    val isFavourites get() = id == PlaylistStore.FAV
}

class PlaylistStore(context: Context) {
    companion object {
        const val FAV = "favourites"
    }

    private val file = File(context.filesDir, "playlists.json")
    val playlists = mutableStateListOf<Playlist>()

    init {
        load()
        if (playlists.none { it.id == FAV }) {
            playlists.add(0, Playlist(FAV, "Favourites", emptyList()))
            save()
        }
    }

    fun get(id: String): Playlist? = playlists.firstOrNull { it.id == id }

    fun create(name: String): Playlist {
        val p = Playlist(UUID.randomUUID().toString(), name.trim().ifEmpty { "New playlist" }, emptyList())
        playlists.add(p)
        save()
        return p
    }

    fun rename(id: String, name: String) = update(id) { it.copy(name = name.trim().ifEmpty { it.name }) }

    fun delete(id: String) {
        if (id == FAV) return
        playlists.removeAll { it.id == id }
        save()
    }

    /** Adds tracks, skipping ones already in the playlist. Returns how many were added. */
    fun add(id: String, tracks: List<Track>): Int {
        var added = 0
        update(id) { p ->
            val keys = p.entries.map { it.key }.toMutableSet()
            val fresh = tracks.filter { keys.add(it.key) }.map { Entry(it.id, it.key) }
            added = fresh.size
            p.copy(entries = p.entries + fresh)
        }
        return added
    }

    fun remove(id: String, track: Track) =
        update(id) { p -> p.copy(entries = p.entries.filterNot { it.key == track.key || it.trackId == track.id }) }

    fun isFavourite(track: Track): Boolean =
        get(FAV)?.entries?.any { it.key == track.key || it.trackId == track.id } == true

    fun toggleFavourite(track: Track): Boolean {
        val now = !isFavourite(track)
        if (now) add(FAV, listOf(track)) else remove(FAV, track)
        return now
    }

    /** Turns saved entries back into tracks that exist right now, in playlist order. */
    fun resolve(p: Playlist, byId: Map<Long, Track>, byKey: Map<String, Track>): List<Track> =
        p.entries.mapNotNull { e -> byKey[e.key] ?: byId[e.trackId] }

    private fun update(id: String, f: (Playlist) -> Playlist) {
        val i = playlists.indexOfFirst { it.id == id }
        if (i < 0) return
        playlists[i] = f(playlists[i])
        save()
    }

    private fun load() {
        if (!file.exists()) return
        try {
            val arr = JSONArray(file.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val es = o.getJSONArray("entries")
                val entries = (0 until es.length()).map {
                    val e = es.getJSONObject(it)
                    Entry(e.optLong("id"), e.optString("key"))
                }
                playlists.add(Playlist(o.getString("id"), o.getString("name"), entries))
            }
        } catch (e: Exception) {
            // Keep the broken file aside rather than losing it.
            file.copyTo(File(file.parentFile, "playlists.broken.json"), overwrite = true)
        }
    }

    private fun save() {
        val arr = JSONArray()
        playlists.forEach { p ->
            val es = JSONArray()
            p.entries.forEach { es.put(JSONObject().put("id", it.trackId).put("key", it.key)) }
            arr.put(JSONObject().put("id", p.id).put("name", p.name).put("entries", es))
        }
        val tmp = File(file.parentFile, "playlists.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
    }
}
