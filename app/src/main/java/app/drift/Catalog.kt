package app.drift

import android.content.Context
import android.os.SystemClock

/** Library snapshot shared with the playback service (the car), refreshed at most once a minute. */
object Catalog {
    private var all: List<Track> = emptyList()
    private var byId: Map<Long, Track> = emptyMap()
    private var byKey: Map<String, Track> = emptyMap()
    private var at = 0L

    @Synchronized
    private fun ensure(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (all.isNotEmpty() && now - at < 60_000) return
        all = try {
            Library.scan(context)
        } catch (e: SecurityException) {
            emptyList()
        }
        byId = all.associateBy { it.id }
        byKey = all.associateBy { it.key }
        if (all.isNotEmpty()) Scores.librarySize = all.size
        at = now
    }

    fun invalidate() {
        at = 0
    }

    fun all(context: Context): List<Track> {
        ensure(context); return all
    }

    fun byId(context: Context): Map<Long, Track> {
        ensure(context); return byId
    }

    fun byKey(context: Context): Map<String, Track> {
        ensure(context); return byKey
    }

    fun baseFolder(context: Context): String? =
        context.getSharedPreferences("drift", Context.MODE_PRIVATE).getString("base_folder", null)

    /** Tracks in the base folder chosen in the app (and its subfolders). */
    fun base(context: Context): List<Track> {
        val b = baseFolder(context) ?: return all(context)
        return all(context).filter { it.isRemote || it.folder.startsWith(b, ignoreCase = true) }
    }

    fun trackForKey(context: Context, k: String): Track? =
        byKey(context)[k] ?: k.toLongOrNull()?.let { byId(context)[it] }
}
