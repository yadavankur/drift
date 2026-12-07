package app.drift

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The queue as it was: its exact order (shuffled or not), where you were, shuffle and repeat,
 * and which list it came from. "Pick up where you left off" and plugging into the car restore
 * this, rather than rebuilding from the whole library.
 */
object LastQueue {
    data class Saved(
        val ids: List<String>,
        val index: Int,
        val positionMs: Long,
        val shuffle: Boolean,
        val repeat: Int,
        val source: String?,
    ) {
        val currentId: String? get() = ids.getOrNull(index)
    }

    private fun file(context: Context) = File(context.filesDir, "queue.json")

    /** The list that's playing now, for Now Playing's "Drifting in …" (null: no particular list). */
    val playing = androidx.compose.runtime.mutableStateOf<String?>(null)
    private var loaded = false

    /** Loads the last list's name once, so the label is right after a restart. */
    fun init(context: Context) {
        if (loaded) return
        loaded = true
        playing.value = source(context)
    }

    /** Which list the next queue comes from, set when you start playing a list. */
    fun setSource(context: Context, name: String?) {
        loaded = true
        playing.value = name
        context.getSharedPreferences("drift", Context.MODE_PRIVATE).edit().putString("last_source", name).apply()
    }

    private fun source(context: Context) =
        context.getSharedPreferences("drift", Context.MODE_PRIVATE).getString("last_source", null)

    fun save(context: Context, ids: List<String>, index: Int, positionMs: Long, shuffle: Boolean, repeat: Int) {
        // Songs opened from another app aren't part of the library, so they aren't remembered.
        val keep = ids.filter { !it.startsWith("uri:") }
        if (keep.isEmpty()) return
        val cur = ids.getOrNull(index)
        val i = keep.indexOf(cur).coerceAtLeast(0)
        val o = JSONObject()
            .put("ids", JSONArray(keep)).put("index", i).put("pos", if (keep.getOrNull(i) == cur) positionMs else 0L)
            .put("shuffle", shuffle).put("repeat", repeat)
        source(context)?.let { o.put("source", it) }
        // Each list also remembers its own spot, for "Continue" (#13).
        source(context)?.let { name -> keep.getOrNull(i)?.let { remember(context, name, it, o.optLong("pos")) } }
        runCatching {
            val f = file(context)
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(o.toString())
            tmp.renameTo(f)
        }
    }

    fun load(context: Context): Saved? = runCatching {
        val o = JSONObject(file(context).readText())
        val a = o.getJSONArray("ids")
        Saved(
            (0 until a.length()).map { a.getString(it) },
            o.optInt("index"), o.optLong("pos"), o.optBoolean("shuffle"), o.optInt("repeat"),
            o.optString("source").ifEmpty { null },
        )
    }.getOrNull()?.takeIf { it.ids.isNotEmpty() }

    // ---- Each list's own spot: the song and position when you last played it (#13). ----

    data class Spot(val id: String, val positionMs: Long)

    private var spots: MutableMap<String, Spot>? = null
    private fun spotsFile(context: Context) = File(context.filesDir, "spots.json")

    private fun spots(context: Context): MutableMap<String, Spot> = spots ?: runCatching {
        val o = JSONObject(spotsFile(context).readText())
        o.keys().asSequence().associateWith { k ->
            val e = o.getJSONObject(k)
            Spot(e.getString("id"), e.optLong("pos"))
        }.toMutableMap()
    }.getOrElse { mutableMapOf() }.also { spots = it }

    private fun remember(context: Context, list: String, id: String, positionMs: Long) {
        val m = spots(context)
        if (m[list] == Spot(id, positionMs)) return
        m[list] = Spot(id, positionMs)
        val o = JSONObject()
        m.forEach { (k, v) -> o.put(k, JSONObject().put("id", v.id).put("pos", v.positionMs)) }
        runCatching {
            val f = spotsFile(context)
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(o.toString())
            tmp.renameTo(f)
        }
    }

    /** Where you were in [list] last time, if anywhere. */
    fun spot(context: Context, list: String): Spot? = spots(context)[list]
}
