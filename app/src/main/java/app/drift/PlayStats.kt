package app.drift

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.mutableIntStateOf
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Play counts, keyed by the track fingerprint (filename + length), so they
 * survive rescans and reinstalls. Shared by the playback service and the UI.
 */
object PlayStats {
    private const val MONTH_MS = 30L * 24 * 3600 * 1000
    private const val HISTORY_MAX = 50

    private var file: File? = null
    private val total = HashMap<String, Int>()
    private val recent = HashMap<String, MutableList<Long>>()
    private val history = ArrayList<String>()
    private val lastPlayed = HashMap<String, Long>()   // ms, kept forever (recent only keeps 30 days)

    /** Bumped on every change so the UI refreshes. */
    val version = mutableIntStateOf(0)

    fun init(context: Context) {
        if (file != null) return
        Profiles.init(context)
        file = File(context.applicationContext.filesDir, "plays${Profiles.suffix()}.json")
        load()
    }

    /** Switch to the current profile's plays and history. */
    fun reload(context: Context) {
        total.clear(); recent.clear(); history.clear(); lastPlayed.clear()
        file = File(context.applicationContext.filesDir, "plays${Profiles.suffix()}.json")
        load()
        version.intValue++
    }

    fun record(key: String) {
        if (Profiles.isGuest()) return
        if (key.startsWith("uri:")) return // opened from another app, not in the library
        val now = System.currentTimeMillis()
        total[key] = (total[key] ?: 0) + 1
        recent.getOrPut(key) { mutableListOf() }.add(now)
        lastPlayed[key] = now
        prune(now)
        history.remove(key)
        history.add(0, key)
        while (history.size > HISTORY_MAX) history.removeAt(history.size - 1)
        save()
        version.intValue++
    }

    /**
     * A song started playing: it goes to the top of Recently played straight away, even if it's
     * skipped a second later. It only counts as a play (stats, shuffle) after 20 seconds.
     */
    fun seen(key: String) {
        if (Profiles.isGuest()) return
        if (key.startsWith("uri:")) return
        if (history.firstOrNull() == key) return
        history.remove(key)
        history.add(0, key)
        while (history.size > HISTORY_MAX) history.removeAt(history.size - 1)
        save()
        version.intValue++
    }

    fun totalPlays(key: String): Int = total[key] ?: 0

    /** Plays in the last 30 days that started before [ms] (so the play in progress isn't counted). */
    fun plays30Before(key: String, ms: Long): Int {
        val cut = System.currentTimeMillis() - MONTH_MS
        return recent[key]?.count { it in cut until ms } ?: 0
    }

    /** Plays in the last 30 days. */
    fun plays30(key: String): Int {
        val cut = System.currentTimeMillis() - MONTH_MS
        return recent[key]?.count { it >= cut } ?: 0
    }

    /** When this song last played, at any time (ms); 0 if it played before this was tracked; null if never. */
    fun lastPlayedEver(key: String): Long? = lastPlayed[key] ?: if ((total[key] ?: 0) > 0) 0L else null

    /** When this song last played (20 s or more), if within the last 30 days. */
    fun lastPlayedAt(key: String): Long? = recent[key]?.maxOrNull()

    /** A file was renamed: carry its plays and history to the new fingerprint. */
    fun renameKey(old: String, new: String) {
        total.remove(old)?.let { total[new] = (total[new] ?: 0) + it }
        recent.remove(old)?.let { recent[new] = it }
        lastPlayed.remove(old)?.let { lastPlayed[new] = maxOf(it, lastPlayed[new] ?: 0L) }
        val i = history.indexOf(old)
        if (i >= 0) history[i] = new
        save()
        version.intValue++
    }

    /** Keys played 3+ times in the last 30 days, most played first. */
    fun mostPlayedMonth(): List<Pair<String, Int>> {
        prune(System.currentTimeMillis())
        return recent.map { it.key to it.value.size }
            .filter { it.second >= 3 }
            .sortedByDescending { it.second }
    }

    fun history(): List<String> = history.toList()

    /** Every play in the last 30 days (ms), for the stats page's heat strip (#69). */
    fun recentTimes(): List<Long> {
        prune(System.currentTimeMillis())
        return recent.values.flatten()
    }

    private fun prune(now: Long) {
        val it = recent.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            e.value.removeAll { t -> now - t > MONTH_MS }
            if (e.value.isEmpty()) it.remove()
        }
    }

    private fun load() {
        val f = file ?: return
        if (!f.exists()) return
        try {
            val o = JSONObject(f.readText())
            o.optJSONObject("total")?.let { t -> t.keys().forEach { k -> total[k] = t.getInt(k) } }
            o.optJSONObject("recent")?.let { r ->
                r.keys().forEach { k ->
                    val a = r.getJSONArray(k)
                    recent[k] = (0 until a.length()).map { a.getLong(it) }.toMutableList()
                }
            }
            o.optJSONArray("history")?.let { h -> (0 until h.length()).forEach { history.add(h.getString(it)) } }
            o.optJSONObject("lastPlayed")?.let { l -> l.keys().forEach { k -> lastPlayed[k] = l.getLong(k) } }
            // Older files: seed from the last 30 days.
            recent.forEach { (k, v) -> v.maxOrNull()?.let { m -> if ((lastPlayed[k] ?: 0L) < m) lastPlayed[k] = m } }
        } catch (e: Exception) {
            f.copyTo(File(f.parentFile, f.name.removeSuffix(".json") + ".broken.json"), overwrite = true)
        }
    }

    private fun save() {
        if (Profiles.isGuest()) return // Guest's plays aren't kept
        val f = file ?: return
        val t = JSONObject()
        total.forEach { (k, v) -> t.put(k, v) }
        val r = JSONObject()
        recent.forEach { (k, v) -> r.put(k, JSONArray(v)) }
        val l = JSONObject()
        lastPlayed.forEach { (k, v) -> l.put(k, v) }
        val o = JSONObject().put("total", t).put("recent", r).put("history", JSONArray(history)).put("lastPlayed", l)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(f)
    }
}

/** Counts a play once a track has had 20 seconds of real playing time. */
class PlayTracker(private val player: Player) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private var key: String? = null
    private var accMs = 0L
    private var since = 0L
    private var counted = false
    private var shown = false

    private val tick = object : Runnable {
        override fun run() {
            check()
            if (player.isPlaying && !counted) handler.postDelayed(this, 2000)
        }
    }

    private fun keyOf(item: MediaItem?): String? =
        item?.mediaMetadata?.extras?.getString("key") ?: item?.mediaId

    private fun playedMs(): Long =
        accMs + if (since > 0) SystemClock.elapsedRealtime() - since else 0

    private fun check() {
        val k = key ?: return
        if (!counted && playedMs() >= 20_000) {
            counted = true
            if (!Timers.quiet) PlayStats.record(k) // sleep/wake plays aren't counted
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        handler.removeCallbacks(tick)
        if (isPlaying) {
            if (key == null) key = keyOf(player.currentMediaItem)
            // Into Recently played as soon as it plays at all.
            if (!shown) { shown = true; key?.let { PlayStats.seen(it) } }
            since = SystemClock.elapsedRealtime()
            handler.postDelayed(tick, 2000)
        } else {
            if (since > 0) accMs += SystemClock.elapsedRealtime() - since
            since = 0
            check()
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        check()
        key = keyOf(mediaItem)
        accMs = 0
        counted = false
        shown = false
        if (player.isPlaying) { shown = true; key?.let { PlayStats.seen(it) } }
        since = if (player.isPlaying) SystemClock.elapsedRealtime() else 0
        handler.removeCallbacks(tick)
        if (player.isPlaying) handler.postDelayed(tick, 2000)
    }
}
