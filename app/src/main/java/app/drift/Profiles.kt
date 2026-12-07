package app.drift

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray

/**
 * Three listeners sharing one phone and one library (e.g. you, your kid, your partner).
 * Each one learns separately: finishes, skips, nudges, lucky picks, history, Rewind, and ♥ Favourites.
 * Playlists stay shared. The others' Favourites show up as ordinary playlists named after them,
 * so they get the normal playlist boost; your own ♥ gets the full favourite boost.
 *
 * Profile 0 keeps the original files (scores.json, plays.json, "favourites"), so nothing moves.
 */
object Profiles {
    const val COUNT = 3
    private val defaults = listOf("Me", "Kid", "Spouse")
    private const val PREFS = "drift"

    /** Who's listening now (0, 1 or 2). Observable by the UI. */
    val current = mutableIntStateOf(0)
    val names = mutableStateListOf<String>().apply { addAll(defaults) }

    private var loaded = false
    private val listeners = mutableListOf<() -> Unit>()

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        current.intValue = p.getInt("profile", 0).coerceIn(0, COUNT - 1)
        p.getString("profile_names", null)?.let { raw ->
            runCatching {
                val a = JSONArray(raw)
                for (i in 0 until minOf(COUNT, a.length())) names[i] = a.getString(i)
            }
        }
    }

    /** Guest listens without teaching the shuffle (see #43); not added yet. */
    fun isGuest(): Boolean = false

    fun name(i: Int = current.intValue): String = names.getOrElse(i) { defaults[0] }

    /** The id of profile [i]'s ♥ Favourites list. */
    fun favId(i: Int = current.intValue): String = if (i == 0) PlaylistStore.FAV else "${PlaylistStore.FAV}:$i"

    fun isFavId(id: String): Boolean = id == PlaylistStore.FAV || id.startsWith("${PlaylistStore.FAV}:")

    fun indexOfFav(id: String): Int = if (id == PlaylistStore.FAV) 0 else id.substringAfter(':').toIntOrNull() ?: -1

    /** File-name suffix for per-profile files ("" for profile 0, so existing data stays put). */
    fun suffix(i: Int = current.intValue): String = if (i == 0) "" else "_p$i"

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    fun switchTo(context: Context, i: Int) {
        init(context)
        val to = i.coerceIn(0, COUNT - 1)
        if (to == current.intValue) return
        current.intValue = to
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("profile", to).apply()
        Scores.reload(context)
        PlayStats.reload(context)
        PlaylistStore.get(context).profileChanged()
        listeners.toList().forEach { it() }
    }

    fun next(context: Context) = switchTo(context, (current.intValue + 1) % COUNT)

    fun rename(context: Context, i: Int, name: String) {
        val n = name.trim().take(24)
        if (n.isEmpty() || i !in 0 until COUNT) return
        names[i] = n
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("profile_names", JSONArray(names.toList()).toString()).apply()
        PlaylistStore.get(context).profileChanged()
        listeners.toList().forEach { it() }
    }

    /** Runs [block] once for every profile other than the current one (used when a file is renamed). */
    fun forEachOther(context: Context, block: () -> Unit) {
        val home = current.intValue
        for (i in 0 until COUNT) {
            if (i == home) continue
            current.intValue = i
            Scores.reload(context)
            PlayStats.reload(context)
            runCatching { block() }
        }
        current.intValue = home
        Scores.reload(context)
        PlayStats.reload(context)
    }
}
