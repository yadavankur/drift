package app.drift

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A playlist entry remembers both the MediaStore id and a fingerprint, so it survives rescans. */
data class Entry(val trackId: Long, val key: String)

/** A playlist is either a list of entries, or (when [rules] is set) a rule playlist that updates itself. */
data class Playlist(
    val id: String,
    val name: String,
    val entries: List<Entry>,
    val query: String? = null,
    val wholeWord: Boolean = false,
    val rules: Smart.Group? = null,
    /** The listener who made it (#52); null for lists from before owners, or made as Guest. */
    val owner: Int? = null,
) {
    /** Who it belongs to: a ♥ list belongs to its listener. */
    val ownerIndex: Int? get() = if (Profiles.isFavId(id)) Profiles.indexOfFav(id).takeIf { it >= 0 } else owner
    /** Belongs to the listener on now. */
    val isMine: Boolean get() = ownerIndex == Profiles.current.intValue
    /** The rules behind a saved search (old one-phrase searches count as one rule). */
    val ruleGroup: Smart.Group? get() = rules ?: query?.let { Smart.fromQuery(it, wholeWord) }
    /** The current listener's ♥ list. (Other listeners' ♥ lists act as ordinary playlists.) */
    val isFavourites get() = id == Profiles.favId()
    /** Anyone's ♥ list (can't be deleted; renaming it renames that listener). */
    val isAnyFavourites get() = Profiles.isFavId(id)
    val isSearch get() = query != null || rules != null
}

class PlaylistStore private constructor(context: Context) {
    companion object {
        const val FAV = "favourites"

        @Volatile private var instance: PlaylistStore? = null

        /** The store if it's already loaded (no context needed). */
        fun peek(): PlaylistStore? = instance

        /** One shared store for the app screen and the car, so changes show up in both. */
        fun get(context: Context): PlaylistStore =
            instance ?: synchronized(this) {
                instance ?: PlaylistStore(context.applicationContext).also { instance = it }
            }
    }

    /** Called after every change (the playback service uses it to refresh the car's heart button). */
    var onChange: (() -> Unit)? = null

    private val file = File(context.filesDir, "playlists.json")
    val playlists = mutableStateListOf<Playlist>()

    private val appContext = context.applicationContext

    init {
        Profiles.init(context)
        load()
        ensureFavourites()
    }

    /** One ♥ list per listener: the current one is called "Favourites", the others carry the listener's name. */
    private fun ensureFavourites() {
        var changed = false
        for (i in 0 until Profiles.LISTENERS) {
            val id = Profiles.favId(i)
            val want = if (id == Profiles.favId()) "Favourites" else Profiles.name(i)
            val at = playlists.indexOfFirst { it.id == id }
            if (at < 0) {
                playlists.add(Playlist(id, want, emptyList()))
                changed = true
            } else if (playlists[at].name != want) {
                playlists[at] = playlists[at].copy(name = want)
                changed = true
            }
        }
        // Keep the current listener's Favourites first.
        val cur = playlists.indexOfFirst { it.id == Profiles.favId() }
        if (cur > 0) {
            playlists.add(0, playlists.removeAt(cur))
            changed = true
        }
        if (changed) save()
    }

    /** Called when the listener changes or is renamed. */
    fun profileChanged() {
        ensureFavourites()
        onChange?.invoke()
    }

    fun get(id: String): Playlist? = playlists.firstOrNull { it.id == id }

    /** New lists belong to whoever is listening (Guest's belong to nobody). */
    private fun newOwner(): Int? = Profiles.current.intValue.takeIf { !Profiles.isGuest() }

    fun setOwner(id: String, owner: Int?) {
        if (Profiles.isFavId(id)) return
        update(id) { it.copy(owner = owner) }
    }

    fun create(name: String): Playlist {
        val p = Playlist(UUID.randomUUID().toString(), name.trim().ifEmpty { "New playlist" }, emptyList(), owner = newOwner())
        playlists.add(p)
        save()
        return p
    }

    fun createRules(name: String, rules: Smart.Group): Playlist {
        val p = Playlist(UUID.randomUUID().toString(), name.trim().ifEmpty { Smart.format(rules).take(40) }, emptyList(), rules = rules, owner = newOwner())
        playlists.add(p)
        save()
        onChange?.invoke()
        return p
    }

    fun setRules(id: String, rules: Smart.Group, name: String? = null) =
        update(id) { it.copy(rules = rules, query = null, name = name?.trim()?.ifEmpty { null } ?: it.name) }

    fun createSearch(name: String, query: String, wholeWord: Boolean = false): Playlist {
        val p = Playlist(UUID.randomUUID().toString(), name.trim().ifEmpty { query }, emptyList(), query.trim(), wholeWord, owner = newOwner())
        playlists.add(p)
        save()
        return p
    }

    fun rename(id: String, name: String) {
        if (Profiles.isFavId(id)) {
            // Renaming someone's ♥ list renames that listener (your own stays "Favourites").
            val i = Profiles.indexOfFav(id)
            if (i >= 0 && i != Profiles.current.intValue) Profiles.rename(appContext, i, name)
            return
        }
        update(id) { it.copy(name = name.trim().ifEmpty { it.name }) }
    }

    fun delete(id: String) {
        if (Profiles.isFavId(id)) return
        playlists.removeAll { it.id == id }
        save()
    }

    /** Adds tracks, skipping ones already in the playlist. Returns how many were added. */
    fun add(id: String, tracks: List<Track>): Int {
        var added = 0
        if (get(id)?.isSearch == true) return 0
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

    fun favouriteKeys(): Set<String> = get(Profiles.favId())?.entries?.map { it.key }?.toSet().orEmpty()

    /** Songs in any of your own playlists (not Favourites, not saved searches). */
    fun playlistKeys(): Set<String> =
        playlists.filter { !it.isFavourites && !it.isSearch }.flatMap { p -> p.entries.map { it.key } }.toSet()

    /** Your own playlists this song is in (smallest first), e.g. for "/Nintendo//OST/". */
    fun playlistNamesFor(key: String): List<String> =
        playlists.filter { p -> !p.isFavourites && !p.isSearch && p.entries.any { it.key == key } }
            .sortedBy { it.entries.size }
            .map { it.name }

    /** A file was renamed: point every entry at its new fingerprint. */
    fun renameKey(old: String, new: String) {
        var changed = false
        for (i in playlists.indices) {
            val p = playlists[i]
            if (p.entries.any { it.key == old }) {
                playlists[i] = p.copy(entries = p.entries.map { if (it.key == old) it.copy(key = new) else it })
                changed = true
            }
        }
        if (changed) save()
    }

    fun isFavourite(track: Track): Boolean =
        get(Profiles.favId())?.entries?.any { it.key == track.key || it.trackId == track.id } == true

    fun toggleFavourite(track: Track): Boolean {
        if (track.key.startsWith("uri:")) return false // opened file, not in the library
        if (Profiles.isGuest()) return isFavourite(track) // Guest can't change hearts
        val now = !isFavourite(track)
        if (now) add(Profiles.favId(), listOf(track)) else remove(Profiles.favId(), track)
        return now
    }

    /** Turns saved entries back into tracks that exist right now, in playlist order. */
    fun resolve(p: Playlist, byId: Map<Long, Track>, byKey: Map<String, Track>, all: List<Track>): List<Track> {
        val g = p.ruleGroup
        if (g != null) return g.run(all, this)
        return p.entries.mapNotNull { e -> byKey[e.key] ?: byId[e.trackId] }
    }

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
                val q = if (o.has("query")) o.getString("query") else null
                val rules = o.optJSONObject("rules")?.let { Smart.groupFromJson(it) }
                    // Old one-phrase saved searches become one-rule playlists.
                    ?: q?.let { Smart.fromQuery(it, o.optBoolean("wholeWord")) }
                val owner = if (o.has("owner")) o.getInt("owner") else null
                playlists.add(Playlist(o.getString("id"), o.getString("name"), entries, rules = rules, owner = owner))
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
            val o = JSONObject().put("id", p.id).put("name", p.name).put("entries", es)
            p.ruleGroup?.let { o.put("rules", Smart.toJson(it)) }
            p.owner?.let { o.put("owner", it) }
            arr.put(o)
        }
        val tmp = File(file.parentFile, "playlists.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(file)
        onChange?.invoke()
    }
}
