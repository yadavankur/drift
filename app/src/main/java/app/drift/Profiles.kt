package app.drift

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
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
    /** Everyone you can switch to: three listeners and Guest. */
    const val COUNT = 4
    /** The listeners with their own memory (Guest borrows the first listener's, read-only). */
    const val LISTENERS = 3
    const val GUEST = 3
    private val defaults = listOf("Me", "Kid", "Spouse", "Guest")
    private const val PREFS = "drift"

    /** Who's listening now (0, 1, 2, or 3 = Guest). Observable by the UI. */
    val current = mutableIntStateOf(0)
    val names = mutableStateListOf<String>().apply { addAll(defaults) }

    /** "Just me" (#46): only the first listener shows. The others' data stays, just hidden. */
    val solo = mutableStateOf(false)

    /** False until the first-launch setup has been answered (#46). Observable by the UI. */
    val setupDone = mutableStateOf(true)

    private var loaded = false
    private val listeners = mutableListOf<() -> Unit>()

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        current.intValue = p.getInt("profile", 0).coerceIn(0, COUNT - 1)
        solo.value = p.getBoolean("solo", false)
        // Installs from before #46 already have a history or saw the tour: they skip setup.
        val old = p.getBoolean("tour_seen", false) || java.io.File(context.filesDir, "scores.json").exists()
        if (old && !p.contains("setup_done")) p.edit().putBoolean("setup_done", true).apply()
        setupDone.value = old || p.getBoolean("setup_done", false)
        p.getString("profile_names", null)?.let { raw ->
            runCatching {
                val a = JSONArray(raw)
                for (i in 0 until minOf(LISTENERS, a.length())) names[i] = a.getString(i)
            }
        }
    }

    /**
     * Guest (#43) listens and can open every list, but learns nothing: it plays with the first
     * listener's shuffle and Favourites, and nothing it does is saved.
     */
    fun isGuest(): Boolean = current.intValue == GUEST

    fun name(i: Int = current.intValue): String = if (i == GUEST) "Guest" else names.getOrElse(i) { defaults[0] }

    /** The name as shown, with Guest's ghost. */
    fun label(i: Int = current.intValue): String = if (i == GUEST) "👻 Guest" else name(i)

    /** The ♥ Favourites list a listener uses (Guest sees the first listener's). */
    fun favId(i: Int = current.intValue): String = if (i == 0 || i == GUEST) PlaylistStore.FAV else "${PlaylistStore.FAV}:$i"

    fun isFavId(id: String): Boolean = id == PlaylistStore.FAV || id.startsWith("${PlaylistStore.FAV}:")

    fun indexOfFav(id: String): Int = if (id == PlaylistStore.FAV) 0 else id.substringAfter(':').toIntOrNull() ?: -1

    /** File-name suffix for per-profile files ("" for profile 0, so existing data stays put). */
    fun suffix(i: Int = current.intValue): String = if (i == 0 || i == GUEST) "" else "_p$i"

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

    fun next(context: Context) { if (!solo.value) switchTo(context, (current.intValue + 1) % COUNT) }

    /** Everyone you can switch to from here, apart from the one listening (none in "Just me"). */
    fun others(): List<Int> = if (solo.value) emptyList() else (0 until COUNT).filter { it != current.intValue }

    /** Who shows up at all: everyone, or just the first listener. */
    fun visible(): List<Int> = if (solo.value) listOf(0) else (0 until COUNT).toList()

    fun setSolo(context: Context, on: Boolean) {
        init(context)
        solo.value = on
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("solo", on).apply()
        if (on) switchTo(context, 0)
        listeners.toList().forEach { it() }
    }

    /** The answer to the first-launch question: just me, or a family with these names. */
    fun finishSetup(context: Context, family: Boolean, given: List<String>) {
        init(context)
        if (family) given.take(LISTENERS).forEachIndexed { i, n -> if (n.isNotBlank()) rename(context, i, n) }
        else given.firstOrNull()?.takeIf { it.isNotBlank() }?.let { rename(context, 0, it) }
        setSolo(context, !family)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("setup_done", true).apply()
        setupDone.value = true
    }

    fun rename(context: Context, i: Int, name: String) {
        val n = name.trim().take(24)
        if (n.isEmpty() || i !in 0 until LISTENERS) return
        names[i] = n
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("profile_names", JSONArray(names.toList().take(LISTENERS)).toString()).apply()
        PlaylistStore.get(context).profileChanged()
        listeners.toList().forEach { it() }
    }

    /** Runs [block] once for every profile other than the current one (used when a file is renamed). */
    fun forEachOther(context: Context, block: () -> Unit) {
        val home = current.intValue
        for (i in 0 until LISTENERS) {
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
