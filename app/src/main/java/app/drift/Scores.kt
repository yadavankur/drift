package app.drift

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Ankur's shuffle scoring. Weight = base (0.1–1.9, +0.1 finish / −0.1 skip)
 *   + not-played bonus (0.01 per Drift day since last played, max 1.5 at 150 days)
 *   + 4 if ♥ + 1 if in any of your own playlists.
 * Lucky picks: up to 2 songs finished on their first play (or first in 150 Drift days)
 * get slotted into the top 10 of the next day's shuffle.
 * A "Drift day" is a calendar date on which Drift played something.
 */
object Scores {
    const val WINDOW = 150

    private var file: File? = null
    private var dayCount = 0
    private var today = ""
    private val base = HashMap<String, Double>()
    private val last = HashMap<String, Int>()
    private val seen = HashMap<String, Int>()
    private val fin = HashMap<String, Int>()
    private val skips = HashMap<String, Int>()
    private val candidates = LinkedHashSet<String>()
    private val lucky = LinkedHashSet<String>()

    val version = mutableIntStateOf(0)

    data class Presented(val firstTime: Boolean, val wasLucky: Boolean)

    fun init(context: Context) {
        if (file != null) return
        file = File(context.applicationContext.filesDir, "scores.json")
        load()
    }

    /** Starts a new Drift day the first time something plays on a new date. */
    private fun touch() {
        val d = LocalDate.now().toString()
        // Only move forward: flying west can show an earlier date; that's still the same Drift day.
        if (d == today || (today.isNotEmpty() && LocalDate.parse(d) < LocalDate.parse(today))) return
        if (today.isNotEmpty()) {
            dayCount++
            val picks = candidates.shuffled().take(2)
            if (picks.isNotEmpty()) {
                lucky.clear()
                lucky.addAll(picks)
            }
        }
        candidates.clear()
        today = d
    }

    fun baseOf(k: String): Double = base[k] ?: 1.0

    fun neglect(k: String): Double {
        val ref = last[k] ?: seen.getOrPut(k) { dayCount }
        return (dayCount - ref).coerceIn(0, WINDOW) * 0.01
    }

    fun weight(k: String, fav: Boolean, inPlaylist: Boolean): Double =
        baseOf(k) + neglect(k) + (if (fav) 4.0 else 0.0) + (if (inPlaylist) 1.0 else 0.0)

    /** What a song has earned (no not-played bonus, no lucky boost): used for Popular. */
    fun earned(k: String, fav: Boolean, inPlaylist: Boolean): Double =
        baseOf(k) + (if (fav) 4.0 else 0.0) + (if (inPlaylist) 1.0 else 0.0)

    fun driftDays() = dayCount + 1
    fun totalFinishes() = fin.values.sum()
    fun totalSkips() = skips.values.sum()
    fun mostFinished(): Pair<String, Int>? = fin.maxByOrNull { it.value }?.toPair()
    fun mostSkipped(): Pair<String, Int>? = skips.maxByOrNull { it.value }?.toPair()

    /** A file was renamed: carry its whole scoring history to the new fingerprint. */
    fun renameKey(old: String, new: String) {
        fun <V> move(m: HashMap<String, V>) { m.remove(old)?.let { m[new] = it } }
        move(base); move(last); move(seen); move(fin); move(skips)
        if (candidates.remove(old)) candidates.add(new)
        if (lucky.remove(old)) lucky.add(new)
        changed()
    }

    fun isLucky(k: String) = k in lucky
    fun luckyKeys(): Set<String> = lucky.toSet()
    fun finishes(k: String) = fin[k] ?: 0
    fun skipCount(k: String) = skips[k] ?: 0
    fun daysAgo(k: String): Int? = last[k]?.let { dayCount - it }

    /** Skipped down to 0.4 or less, with at least 6 more skips than full plays. */
    fun rarelyEnjoyed(k: String): Boolean = baseOf(k) <= 0.4001 && skipCount(k) - finishes(k) >= 6

    /** A song started playing: resets its not-played bonus and uses up any lucky boost. */
    fun presented(k: String): Presented {
        touch()
        val prev = last[k]
        val first = prev == null || dayCount - prev >= WINDOW
        last[k] = dayCount
        val wasLucky = lucky.remove(k)
        changed()
        return Presented(first, wasLucky)
    }

    fun finished(k: String, wasLucky: Boolean, firstTime: Boolean) {
        adjust(k, if (wasLucky) 0.2 else 0.1)
        fin[k] = finishes(k) + 1
        if (firstTime) candidates.add(k)
        changed()
    }

    fun skipped(k: String) {
        adjust(k, -0.1)
        skips[k] = skipCount(k) + 1
        changed()
    }

    /** Went straight back to a song just skipped: undo that skip. */
    fun refund(k: String) {
        adjust(k, 0.1)
        skips[k] = (skipCount(k) - 1).coerceAtLeast(0)
        changed()
    }

    private fun adjust(k: String, d: Double) {
        val v = ((baseOf(k) + d).coerceIn(0.1, 1.9) * 100).roundToInt() / 100.0
        base[k] = v
    }

    private fun changed() {
        save()
        version.intValue++
    }

    private fun load() {
        val f = file ?: return
        if (!f.exists()) return
        try {
            val o = JSONObject(f.readText())
            dayCount = o.optInt("dayCount")
            today = o.optString("today")
            fun ints(name: String, into: HashMap<String, Int>) =
                o.optJSONObject(name)?.let { j -> j.keys().forEach { into[it] = j.getInt(it) } }
            o.optJSONObject("base")?.let { j -> j.keys().forEach { base[it] = j.getDouble(it) } }
            ints("last", last); ints("seen", seen); ints("fin", fin); ints("skips", skips)
            o.optJSONArray("cand")?.let { a -> (0 until a.length()).forEach { candidates.add(a.getString(it)) } }
            o.optJSONArray("lucky")?.let { a -> (0 until a.length()).forEach { lucky.add(a.getString(it)) } }
        } catch (e: Exception) {
            f.copyTo(File(f.parentFile, "scores.broken.json"), overwrite = true)
        }
    }

    private fun save() {
        val f = file ?: return
        fun obj(m: Map<String, Number>) = JSONObject().also { j -> m.forEach { (k, v) -> j.put(k, v) } }
        val o = JSONObject()
            .put("dayCount", dayCount).put("today", today)
            .put("base", obj(base)).put("last", obj(last)).put("seen", obj(seen))
            .put("fin", obj(fin)).put("skips", obj(skips))
            .put("cand", JSONArray(candidates.toList())).put("lucky", JSONArray(lucky.toList()))
        val tmp = File(f.parentFile, "scores.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(f)
    }
}

/**
 * Turns what you do into score changes:
 *  - a song finishing (or looping on repeat-one) = finished;
 *  - pressing next before 20% = skip; pressing back is never a skip;
 *  - going back to the song you just skipped refunds that skip;
 *  - pausing, stopping, or the car turning off changes nothing.
 */
class ScoreTracker(private val player: LoopAwarePlayer) : Player.Listener {
    private var key: String? = null
    private var presentedKey: String? = null
    private var firstTime = false
    private var wasLucky = false
    private var lastSkipped: String? = null

    private fun present() {
        val k = key ?: return
        if (presentedKey == k) return
        presentedKey = k
        val p = Scores.presented(k)
        firstTime = p.firstTime
        wasLucky = p.wasLucky
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (key == null) key = player.currentMediaItem?.driftKey()
        if (isPlaying) present()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val (nav, fraction) = player.takeNav()
        val prev = presentedKey
        val newKey = mediaItem?.driftKey()
        var skippedNow: String? = null
        if (prev != null) {
            when {
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ->
                    Scores.finished(prev, wasLucky, firstTime)
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && nav == Nav.NEXT && fraction < 0.2 -> {
                    Scores.skipped(prev)
                    skippedNow = prev
                }
            }
        }
        if (nav == Nav.PREV && newKey != null && newKey == lastSkipped) Scores.refund(newKey)
        lastSkipped = skippedNow
        key = newKey
        presentedKey = null
        firstTime = false
        wasLucky = false
        if (player.isPlaying) present()
    }
}
