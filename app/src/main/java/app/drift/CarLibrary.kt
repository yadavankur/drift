package app.drift

import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/**
 * The browse tree Android Auto shows. Ids:
 *  root → tab:foryou | tab:playlists | tab:recent | tab:folders
 *  playable lists: all, pl:<id>, auto:recent|top|history, bucket:<label>, folder:<path>, search:<query>
 *  shuffle:<listId>   – plays that list shuffled
 *  <listId>::<trackId> – a track, played in the context of its list
 */
class CarLibrary(private val context: Context) {
    private val store get() = PlaylistStore.get(context)

    fun root(): MediaItem = node("root", "Drift", null, playable = false, type = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)

    fun children(parentId: String): List<MediaItem> = when {
        // Three tabs with icons (#55): Profiles first, For you, Lists.
        parentId == "root" -> buildList {
            // "Just me" (#46) has no one to switch to, so no Profiles tab.
            if (!Profiles.solo.value) add(tab("tab:profiles", "Profiles", R.drawable.ic_tab_profiles))
            add(tab("tab:foryou", "For you", R.drawable.ic_tab_foryou))
            add(tab("tab:playlists", "Lists", R.drawable.ic_tab_lists))
        }
        // One tile per listener. Opening one switches to them (the song keeps playing) and shows their lists.
        parentId == "tab:profiles" -> Profiles.visible().map { profileNode(it) }
        parentId.startsWith("profile:") -> {
            val i = parentId.removePrefix("profile:").toIntOrNull()?.takeIf { it in 0 until Profiles.COUNT }
            if (i != null && i != Profiles.current.intValue) Profiles.switchTo(context, i)
            buildList {
                if (!Profiles.isGuest()) add(shuffleItem("mine", "Shuffle all my lists"))
                store.playlists.filter { it.isMine }.forEach { add(listNode("pl:${it.id}", it.name)) }
            }
        }
        parentId == "tab:foryou" -> buildList {
            add(shuffleItem("all", "Shuffle all"))
            add(listNode("pl:${Profiles.favId()}", "Favourites"))
            add(listNode("auto:recent", "Recently added"))
            add(listNode("auto:top", "Most played"))
            add(listNode("auto:history", "History"))
            if (Flags.list(context).isNotEmpty()) add(listNode("auto:flagged", "Flagged"))
        }
        // Yours, with one shuffle across all of them, then everyone else's (#55).
        parentId == "tab:playlists" -> buildList {
            if (!Profiles.isGuest()) add(shuffleItem("mine", "Shuffle all my lists"))
            store.playlists.filter { it.isMine && !it.isFavourites }.forEach { add(grouped(listNode("pl:${it.id}", it.name), "My lists")) }
            store.playlists.filter { !it.isMine && !it.isFavourites }.forEach { p ->
                val who = p.ownerIndex?.let { Profiles.name(it) } ?: "No owner"
                add(grouped(listNode("pl:${p.id}", p.name, who), "Others' lists"))
            }
        }
        parentId == "others" ->
            store.playlists.filter { !it.isMine && !it.isFavourites }.map { listNode("pl:${it.id}", it.name) }
        parentId == "tab:recent" -> {
            val now = System.currentTimeMillis() / 1000
            Catalog.base(context).sortedByDescending { it.addedSec }
                .map { bucketFor(it.addedSec, now) }.distinct()
                .map { listNode("bucket:$it", it) }
        }
        parentId == "tab:folders" -> folderChildren(Catalog.baseFolder(context) ?: "")
        parentId.startsWith("folder:") -> {
            val path = parentId.removePrefix("folder:")
            listOf(shuffleItem(parentId, "Shuffle this folder")) + folderChildren(path)
        }
        else -> {
            val list = tracksFor(parentId)
            if (list.isEmpty()) emptyList()
            else listOf(shuffleItem(parentId, "Shuffle all")) + list.take(500).map { trackItem(parentId, it) }
        }
    }

    /** Tracks for a playable list id, in play order. */
    fun tracksFor(id: String): List<Track> {
        val base = Catalog.base(context)
        val byId = Catalog.byId(context)
        val byKey = Catalog.byKey(context)
        return when {
            id == "all" -> base
            id == "mine" -> store.playlists.filter { it.isMine }
                .flatMap { store.resolve(it, byId, byKey, base) }.distinctBy { it.key }
            id.startsWith("pl:") -> store.get(id.removePrefix("pl:"))?.let { store.resolve(it, byId, byKey, base) }.orEmpty()
            id == "auto:recent" -> base.sortedByDescending { it.addedSec }.take(15)
            id == "auto:top" -> PlayStats.mostPlayedMonth().mapNotNull { Catalog.trackForKey(context, it.first) }
            id == "auto:history" -> PlayStats.history().mapNotNull { Catalog.trackForKey(context, it) }.distinctBy { it.id }
            id == "auto:flagged" -> Flags.list(context).mapNotNull { Catalog.trackForKey(context, it) }
            id.startsWith("bucket:") -> {
                val label = id.removePrefix("bucket:")
                val now = System.currentTimeMillis() / 1000
                base.sortedByDescending { it.addedSec }.filter { bucketFor(it.addedSec, now) == label }
            }
            id.startsWith("folder:") -> {
                val p = id.removePrefix("folder:")
                base.filter { it.folder.equals(p, ignoreCase = true) }
            }
            id.startsWith("search:") -> search(id.removePrefix("search:"))
            else -> emptyList()
        }
    }

    /** Songs whose covers represent a list (folders include their subfolders). */
    fun tracksForArt(id: String): List<Track> =
        if (id.startsWith("folder:")) deepFolder(id.removePrefix("folder:")) else tracksFor(id)

    /** Everything under a folder, subfolders included (for "Shuffle this folder"). */
    private fun deepFolder(path: String): List<Track> =
        Catalog.base(context).filter { it.folder.startsWith(path, ignoreCase = true) }

    fun search(query: String): List<Track> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val words = q.split(' ').filter { it.isNotBlank() }
        return Catalog.base(context).filter { t -> words.all { t.search.contains(it) } }
    }

    fun searchItems(query: String): List<MediaItem> =
        search(query).take(100).map { trackItem("search:$query", it) }

    /** What to play when the car asks for [id]: tracks, start index, and whether to shuffle. */
    data class Plan(val tracks: List<Track>, val start: Int, val shuffle: Boolean?, val name: String? = null)

    private fun nameOf(listId: String): String? = runCatching { item(listId)?.mediaMetadata?.title?.toString() }.getOrNull()

    fun plan(id: String): Plan? {
        if (id.startsWith("profile:")) {
            // Switch listener, then shuffle everything for them.
            id.removePrefix("profile:").toIntOrNull()?.let { Profiles.switchTo(context, it) }
            val list = Catalog.base(context)
            if (list.isEmpty()) return null
            return Plan(list, list.indices.random(), shuffle = true, name = "Everything")
        }
        if (id.startsWith("shuffle:")) {
            val listId = id.removePrefix("shuffle:")
            val list = if (listId.startsWith("folder:")) deepFolder(listId.removePrefix("folder:")) else tracksFor(listId)
            if (list.isEmpty()) return null
            return Plan(list, list.indices.random(), shuffle = true, name = if (listId == "all") "Everything" else nameOf(listId))
        }
        val sep = id.lastIndexOf("::")
        if (sep > 0) {
            val parent = id.substring(0, sep)
            val tid = id.substring(sep + 2).toLongOrNull() ?: return null
            val list = tracksFor(parent).ifEmpty { listOfNotNull(Catalog.byId(context)[tid]) }
            val i = list.indexOfFirst { it.id == tid }
            if (i < 0) return null
            return Plan(list, i, shuffle = null, name = nameOf(parent)) // the song first, then your setting
        }
        val list = tracksFor(id)
        return if (list.isEmpty()) null else Plan(list, -1, shuffle = null, name = nameOf(id))
    }

    fun item(id: String): MediaItem? {
        if (id == "root") return root()
        if (id == "mine") return node("mine", "All my playlists", null, playable = false, type = MediaMetadata.MEDIA_TYPE_PLAYLIST)
        if (id == "others") return node("others", "Others' lists", null, playable = false, type = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
        if (id == "profiles") return node("profiles", "Listening: ${Profiles.label()}", "Tap to switch", playable = false,
            type = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
        if (id.startsWith("profile:")) return id.removePrefix("profile:").toIntOrNull()?.takeIf { it in 0 until Profiles.COUNT }?.let { profileNode(it) }
        val sep = id.lastIndexOf("::")
        if (sep > 0) {
            val t = id.substring(sep + 2).toLongOrNull()?.let { Catalog.byId(context)[it] } ?: return null
            return trackItem(id.substring(0, sep), t)
        }
        id.toLongOrNull()?.let { tid -> return Catalog.byId(context)[tid]?.toMediaItem() }
        return listNode(id, id.substringAfter(':'))
    }

    private fun folderChildren(path: String): List<MediaItem> {
        val base = Catalog.base(context)
        val depth = path.count { it == '/' }
        val subs = Library.folders(base)
            .filter { (f, _) -> f.startsWith(path, ignoreCase = true) && f.count { it == '/' } == depth + 1 }
            .map { (f, n) ->
                node("folder:$f", f.trimEnd('/').substringAfterLast('/'), "$n tracks",
                    playable = false, type = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            }
        val direct = base.filter { it.folder.equals(path, ignoreCase = true) }
            .take(500).map { trackItem("folder:$path", it) }
        return subs + direct
    }

    private fun listNode(id: String, title: String, who: String? = null): MediaItem =
        // Browsable only: opening a list never interrupts what's playing. No track counts (#55).
        node(id, title, who, playable = false, type = MediaMetadata.MEDIA_TYPE_PLAYLIST)

    /** A top tab: its icon, and tiles (not rows) for Profiles and For you. */
    private fun tab(id: String, title: String, icon: Int): MediaItem {
        val extras = Bundle()
        if (id != "tab:playlists") {
            extras.putInt(androidx.media3.session.MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                androidx.media3.session.MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
            extras.putInt(androidx.media3.session.MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                androidx.media3.session.MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setArtworkUri(android.net.Uri.parse("android.resource://${context.packageName}/$icon"))
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    /** A listener tile: browsable, so opening it never touches what's playing. */
    private fun profileNode(i: Int): MediaItem =
        MediaItem.Builder()
            .setMediaId("profile:$i")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(Profiles.label(i) + if (i == Profiles.current.intValue) " ✓" else "")
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
                    .setArtworkUri(ArtProvider.uriFor(Profiles.name(i)))
                    .build()
            )
            .build()

    /** Puts an item under a heading in the car's list (items with the same heading must be together). */
    private fun grouped(item: MediaItem, heading: String): MediaItem {
        val extras = Bundle(item.mediaMetadata.extras ?: Bundle()).apply {
            putString(androidx.media3.session.MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, heading)
        }
        return item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build()).build()
    }

    private fun shuffleItem(listId: String, title: String): MediaItem =
        MediaItem.Builder()
            .setMediaId("shuffle:$listId")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                    .setArtworkUri(ArtProvider.uriForList(listId, "Shuffle"))
                    .build()
            )
            .build()

    private fun profileItem(i: Int): MediaItem =
        MediaItem.Builder()
            .setMediaId("profile:$i")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(Profiles.label(i))
                    .setArtist(if (i == Profiles.current.intValue) "Listening now · tap to shuffle" else "Switch and shuffle")
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                    .setArtworkUri(ArtProvider.uriFor(Profiles.name(i)))
                    .build()
            )
            .build()

    private fun trackItem(parent: String, t: Track): MediaItem =
        MediaItem.Builder()
            .setMediaId("$parent::${t.id}")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(t.title)
                    .setArtist(t.carSubtitle())
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .setArtworkUri(ArtProvider.uriForCarTrack(t))
                    .build()
            )
            .build()

    private fun node(id: String, title: String, subtitle: String?, playable: Boolean, type: Int): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(true)
                    .setIsPlayable(playable)
                    .setMediaType(type)
                    .setArtworkUri(if (id.startsWith("tab:") || id == "root") ArtProvider.uriFor(title) else ArtProvider.uriForList(id, title))
                    .build()
            )
            .build()

    companion object {
        /** Lists of playlists show as a grid, lists of songs as a list. */
        fun rootExtras(): Bundle = Bundle().apply {
            putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 2)
            putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 1)
            putBoolean("android.media.browse.SEARCH_SUPPORTED", true)
        }
    }
}
