package app.drift

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** Every tunable number behind the shuffle. Changing these re-scores your whole history instantly. */
data class Rules(
    val finishBoost: Double = 0.10,      // ×1.10 per finish
    val skipPenalty: Double = 0.10,      // ×0.90 per early skip
    val limit: Double = 5.0,             // listening score stays within ÷5 … ×5
    val missedLibraries: Double = 1.0,   // "missed you" doubles after this many library-lengths of plays (0 = off)
    val missedCap: Double = 2.5,         // …and tops out at this multiplier
    val favMul: Double = 3.0,
    val playlistMul: Double = 1.5,
    val nudgeStep: Double = 0.25,        // ×1.25 per + nudge, ÷1.25 per − nudge
    val luckyPerDay: Int = 2,
    val rareMinSkips: Int = 3,
    val rareRatio: Double = 2.0,         // skips must be at least this many times the finishes
    val plain: Boolean = false,
    val fades: Boolean = true,           // sweet fades: skip silences, trim quiet endings, soft "next"
    val maxFadeSec: Double = 8.0,        // never cut more than this off the end of a song
    val overlapSec: Double = 4.0,        // (old trim-and-overlap, no longer used)
    val seamDb: Double = -50.0,          // the next song starts once this one stays under this level (dBFS)
    val maxOverlapSec: Double = 8.0,     // never overlap longer than this (0 = no overlap)
) {
    fun toJson(): JSONObject = JSONObject()
        .put("finishBoost", finishBoost).put("skipPenalty", skipPenalty).put("limit", limit)
        .put("missedLibraries", missedLibraries).put("missedCap", missedCap)
        .put("favMul", favMul).put("playlistMul", playlistMul).put("nudgeStep", nudgeStep)
        .put("luckyPerDay", luckyPerDay).put("rareMinSkips", rareMinSkips).put("rareRatio", rareRatio)
        .put("plain", plain)
        .put("fades", fades).put("maxFadeSec", maxFadeSec).put("overlapSec", overlapSec).put("seamDb", seamDb).put("maxOverlapSec", maxOverlapSec)

    companion object {
        val Balanced = Rules()
        val Strict = Rules(finishBoost = 0.15, skipPenalty = 0.20, limit = 8.0, missedLibraries = 1.5,
            missedCap = 2.0, favMul = 4.0, playlistMul = 2.0)

        fun fromJson(o: JSONObject, d: Rules = Rules()) = Rules(
            finishBoost = o.optDouble("finishBoost", d.finishBoost),
            skipPenalty = o.optDouble("skipPenalty", d.skipPenalty),
            limit = o.optDouble("limit", d.limit),
            missedLibraries = o.optDouble("missedLibraries", d.missedLibraries),
            missedCap = o.optDouble("missedCap", d.missedCap),
            favMul = o.optDouble("favMul", d.favMul),
            playlistMul = o.optDouble("playlistMul", d.playlistMul),
            nudgeStep = o.optDouble("nudgeStep", d.nudgeStep),
            luckyPerDay = o.optInt("luckyPerDay", d.luckyPerDay),
            rareMinSkips = o.optInt("rareMinSkips", d.rareMinSkips),
            rareRatio = o.optDouble("rareRatio", d.rareRatio),
            plain = o.optBoolean("plain", d.plain),
            fades = o.optBoolean("fades", d.fades),
            maxFadeSec = o.optDouble("maxFadeSec", d.maxFadeSec),
            overlapSec = o.optDouble("overlapSec", d.overlapSec),
            seamDb = o.optDouble("seamDb", d.seamDb),
            maxOverlapSec = o.optDouble("maxOverlapSec", d.maxOverlapSec),
        )
    }
}

/** One song's weight, part by part (for the Information screen). */
data class Breakdown(
    val listening: Double,
    val missed: Double,
    val fav: Double,
    val playlist: Double,
    val nudges: Int,
) {
    val total get() = listening * missed * fav * playlist
}

/**
 * The shuffle's memory. Stores what happened to each song (finishes, early skips,
 * nudges, and how many plays ago it last came up) and works out its weight fresh
 * from the current [Rules]:
 *
 *   weight = listening × missed-you × ♥ × playlist
 *   listening = (1 + finishBoost)^finishes × (1 − skipPenalty)^skips × (1 + nudgeStep)^nudges, kept within ÷limit … ×limit
 *   missed-you = 1 + (plays since it last came up ÷ library size ÷ missedLibraries), capped at missedCap
 *
 * Lucky picks: up to [Rules.luckyPerDay] songs finished on their first play (or first
 * in 150 Drift days) are slotted into the top 10 of the next day's shuffle; finishing
 * one again counts double. A "Drift day" is a date on which Drift played something.
 */
object Scores {
    const val WINDOW = 150

    private var file: File? = null
    private var rulesFile: File? = null
    private var dayCount = 0
    private var today = ""
    private var plays = 0L                                // every song that has come up, ever
    private val last = HashMap<String, Int>()            // Drift day it last came up
    private val lastAt = HashMap<String, Long>()         // play number it last came up
    private val seenAt = HashMap<String, Long>()         // play number it was first seen in the library
    private val fin = HashMap<String, Int>()
    private val bonus = HashMap<String, Int>()           // extra finishes from lucky picks
    private val skips = HashMap<String, Int>()
    private val nudges = HashMap<String, Int>()
    private val candidates = LinkedHashSet<String>()
    private val lucky = LinkedHashSet<String>()

    @Volatile var librarySize = 1000
    var rules = Rules()
        private set

    val version = mutableIntStateOf(0)

    data class Presented(val firstTime: Boolean, val wasLucky: Boolean)

    fun init(context: Context) {
        if (file != null) return
        val dir = context.applicationContext.filesDir
        Profiles.init(context)
        file = File(dir, "scores${Profiles.suffix()}.json")
        rulesFile = File(dir, "rules.json")
        load()
        loadRules()
    }

    // ---- Each listener has their own learning settings; transitions (fades) are shared. ----
    // The first listener (and Guest) use rules.json; the others rules_pN.json, starting as Strict.

    private fun profileRulesFile(): File? =
        Profiles.suffix().takeIf { it.isNotEmpty() }?.let { sfx -> rulesFile?.let { File(it.parentFile, "rules$sfx.json") } }

    private fun readRules(f: File?): Rules? =
        f?.takeIf { it.exists() }?.let { runCatching { Rules.fromJson(JSONObject(it.readText())) }.getOrNull() }

    private fun withFadesOf(r: Rules, g: Rules) =
        r.copy(fades = g.fades, maxFadeSec = g.maxFadeSec, overlapSec = g.overlapSec, seamDb = g.seamDb, maxOverlapSec = g.maxOverlapSec)

    private fun loadRules() {
        val shared = readRules(rulesFile) ?: Rules.Balanced
        val own = profileRulesFile()
        rules = if (own == null) shared else withFadesOf(readRules(own) ?: Rules.Strict, shared)
    }

    private fun write(f: File, r: Rules) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(r.toJson().toString())
        tmp.renameTo(f)
    }

    /** Switch to the current profile's memory and learning settings. */
    fun reload(context: Context) {
        dayCount = 0; today = ""; plays = 0L
        last.clear(); lastAt.clear(); seenAt.clear(); fin.clear(); bonus.clear(); skips.clear(); nudges.clear()
        candidates.clear(); lucky.clear()
        file = File(context.applicationContext.filesDir, "scores${Profiles.suffix()}.json")
        load()
        loadRules()
        version.intValue++
    }

    /** Learning settings go to this listener; transitions go to everyone. */
    fun setRules(r: Rules) {
        rules = r
        val shared = rulesFile ?: return run { version.intValue++ }
        val own = profileRulesFile()
        if (own == null) write(shared, r)
        else {
            write(own, r)
            write(shared, withFadesOf(readRules(shared) ?: Rules.Balanced, r))
        }
        version.intValue++
    }

    /** Starts a new Drift day the first time something plays on a new date (never goes backwards). */
    private fun touch() {
        val d = LocalDate.now().toString()
        if (d == today || (today.isNotEmpty() && LocalDate.parse(d) < LocalDate.parse(today))) return
        if (today.isNotEmpty()) {
            dayCount++
            val picks = candidates.shuffled().take(rules.luckyPerDay.coerceAtLeast(0))
            if (picks.isNotEmpty()) {
                lucky.clear()
                lucky.addAll(picks)
            }
        }
        candidates.clear()
        today = d
    }

    // ---------- weights ----------

    fun listening(k: String, r: Rules = rules): Double {
        val f = (fin[k] ?: 0) + (bonus[k] ?: 0)
        val s = skips[k] ?: 0
        val n = nudges[k] ?: 0
        val raw = Math.pow(1 + r.finishBoost, f.toDouble()) *
            Math.pow((1 - r.skipPenalty).coerceAtLeast(0.01), s.toDouble()) *
            Math.pow(1 + r.nudgeStep, n.toDouble())
        return raw.coerceIn(1 / r.limit, r.limit)
    }

    fun missed(k: String, r: Rules = rules): Double {
        if (r.missedLibraries <= 0) return 1.0
        val ref = lastAt[k] ?: seenAt.getOrPut(k) { plays }
        val libs = (plays - ref).toDouble() / librarySize.coerceAtLeast(1) / r.missedLibraries
        return (1 + libs).coerceIn(1.0, r.missedCap.coerceAtLeast(1.0))
    }

    fun breakdown(k: String, fav: Boolean, inPlaylist: Boolean, r: Rules = rules) = Breakdown(
        listening = listening(k, r),
        missed = missed(k, r),
        fav = if (fav) r.favMul else 1.0,
        playlist = if (inPlaylist) r.playlistMul else 1.0,
        nudges = nudges[k] ?: 0,
    )

    fun weight(k: String, fav: Boolean, inPlaylist: Boolean, r: Rules = rules): Double =
        breakdown(k, fav, inPlaylist, r).total

    /**
     * One listener's shuffle weights, read from their saved files (#71, the web player). Read-only:
     * what's loaded for the phone stays as it is, and nothing is written. Same sums as [weight].
     */
    fun peekWeights(context: Context, profile: Int, keys: Collection<String>, fav: Set<String>, inList: Set<String>): Map<String, Double> {
        val dir = context.applicationContext.filesDir
        val p = profile.coerceIn(0, Profiles.COUNT - 1)
        val sfx = Profiles.suffix(p)
        val shared = readRules(File(dir, "rules.json")) ?: Rules.Balanced
        val r = if (sfx.isEmpty()) shared else readRules(File(dir, "rules$sfx.json")) ?: Rules.Strict
        if (r.plain) return keys.associateWith { 1.0 }
        val o = runCatching { JSONObject(File(dir, "scores$sfx.json").readText()) }.getOrElse { JSONObject() }
        fun ints(name: String) = HashMap<String, Int>().also { m -> o.optJSONObject(name)?.let { j -> j.keys().forEach { m[it] = j.optInt(it) } } }
        fun longs(name: String) = HashMap<String, Long>().also { m -> o.optJSONObject(name)?.let { j -> j.keys().forEach { m[it] = j.optLong(it) } } }
        val f = ints("fin"); val b = ints("bonus"); val s = ints("skips"); val n = ints("nudges")
        val at = longs("lastAt"); val seen = longs("seenAt")
        val total = o.optLong("plays")
        return keys.associateWith { k ->
            val raw = Math.pow(1 + r.finishBoost, ((f[k] ?: 0) + (b[k] ?: 0)).toDouble()) *
                Math.pow((1 - r.skipPenalty).coerceAtLeast(0.01), (s[k] ?: 0).toDouble()) *
                Math.pow(1 + r.nudgeStep, (n[k] ?: 0).toDouble())
            val missed = if (r.missedLibraries <= 0) 1.0 else {
                val libs = (total - (at[k] ?: seen[k] ?: total)).toDouble() / librarySize.coerceAtLeast(1) / r.missedLibraries
                (1 + libs).coerceIn(1.0, r.missedCap.coerceAtLeast(1.0))
            }
            raw.coerceIn(1 / r.limit, r.limit) * missed *
                (if (k in fav) r.favMul else 1.0) * (if (k in inList) r.playlistMul else 1.0)
        }
    }

    /** What a song has earned (no missed-you, no lucky boost): used for sparkles. */
    fun earned(k: String, fav: Boolean, inPlaylist: Boolean, r: Rules = rules): Double =
        listening(k, r) * (if (fav) r.favMul else 1.0) * (if (inPlaylist) r.playlistMul else 1.0)

    /** Kept skipping: at least [Rules.rareMinSkips] early skips, and skips ≥ ratio × finishes. */
    fun rarelyEnjoyed(k: String, r: Rules = rules): Boolean {
        val s = skipCount(k)
        return s >= r.rareMinSkips && s >= r.rareRatio * finishes(k)
    }

    fun isLucky(k: String) = k in lucky
    fun luckyKeys(): Set<String> = lucky.toSet()
    fun finishes(k: String) = fin[k] ?: 0
    fun skipCount(k: String) = skips[k] ?: 0
    fun nudgeOf(k: String) = nudges[k] ?: 0
    fun daysAgo(k: String): Int? = last[k]?.let { dayCount - it }
    fun playsSince(k: String): Long? = lastAt[k]?.let { plays - it }

    fun driftDays() = dayCount + 1
    fun totalFinishes() = fin.values.sum()
    fun totalSkips() = skips.values.sum()
    fun mostFinished(): Pair<String, Int>? = fin.maxByOrNull { it.value }?.toPair()
    fun mostSkipped(): Pair<String, Int>? = skips.maxByOrNull { it.value }?.toPair()

    // ---------- events ----------

    /** A song started playing: resets its missed-you bonus and uses up any lucky boost. */
    /** A file opened from another app, not part of the library: nothing is learned from it. */
    private fun outside(k: String) = k.startsWith("uri:")

    fun presented(k: String): Presented {
        if (outside(k)) return Presented(firstTime = false, wasLucky = false)
        touch()
        val prev = last[k]
        val first = prev == null || dayCount - prev >= WINDOW
        last[k] = dayCount
        lastAt[k] = plays
        plays++
        val wasLucky = lucky.remove(k)
        changed()
        return Presented(first, wasLucky)
    }

    fun finished(k: String, wasLucky: Boolean, firstTime: Boolean) {
        if (outside(k)) return
        fin[k] = finishes(k) + 1
        if (wasLucky) bonus[k] = (bonus[k] ?: 0) + 1
        if (firstTime) candidates.add(k)
        Weekly.finished(file?.parentFile)
        changed()
    }

    fun skipped(k: String) {
        if (outside(k)) return
        skips[k] = skipCount(k) + 1
        Weekly.skipped(file?.parentFile)
        changed()
    }

    /** Went straight back to a song just skipped: undo that skip. */
    fun refund(k: String) {
        if (outside(k)) return
        skips[k] = (skipCount(k) - 1).coerceAtLeast(0)
        Weekly.refunded(file?.parentFile)
        changed()
    }

    /** Your own push up (+1) or down (−1). */
    fun nudge(k: String, by: Int) {
        val n = nudgeOf(k) + by
        if (n == 0) nudges.remove(k) else nudges[k] = n
        changed()
    }

    /** A file was renamed: carry its whole history to the new fingerprint. */
    fun renameKey(old: String, new: String) {
        fun <V> move(m: HashMap<String, V>) { m.remove(old)?.let { m[new] = it } }
        move(last); move(lastAt); move(seenAt); move(fin); move(bonus); move(skips); move(nudges)
        if (candidates.remove(old)) candidates.add(new)
        if (lucky.remove(old)) lucky.add(new)
        changed()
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
            plays = o.optLong("plays")
            fun ints(name: String, into: HashMap<String, Int>) =
                o.optJSONObject(name)?.let { j -> j.keys().forEach { into[it] = j.getInt(it) } }
            fun longs(name: String, into: HashMap<String, Long>) =
                o.optJSONObject(name)?.let { j -> j.keys().forEach { into[it] = j.getLong(it) } }
            ints("last", last); ints("fin", fin); ints("bonus", bonus); ints("skips", skips); ints("nudges", nudges)
            longs("lastAt", lastAt); longs("seenAt", seenAt)
            o.optJSONArray("cand")?.let { a -> (0 until a.length()).forEach { candidates.add(a.getString(it)) } }
            o.optJSONArray("lucky")?.let { a -> (0 until a.length()).forEach { lucky.add(a.getString(it)) } }
            // From the first engine: its separate "base" score is retired (the counts carry on),
            // and its day-based "seen" becomes "seen at play 0".
            if (!o.has("plays")) {
                o.optJSONObject("seen")?.keys()?.forEach { seenAt[it] = 0L }
            }
        } catch (e: Exception) {
            f.copyTo(File(f.parentFile, f.name.removeSuffix(".json") + ".broken.json"), overwrite = true)
        }
    }

    private fun save() {
        if (Profiles.isGuest()) return // Guest learns nothing
        val f = file ?: return
        fun obj(m: Map<String, Number>) = JSONObject().also { j -> m.forEach { (k, v) -> j.put(k, v) } }
        val o = JSONObject()
            .put("version", 2).put("dayCount", dayCount).put("today", today).put("plays", plays)
            .put("last", obj(last)).put("lastAt", obj(lastAt)).put("seenAt", obj(seenAt))
            .put("fin", obj(fin)).put("bonus", obj(bonus)).put("skips", obj(skips)).put("nudges", obj(nudges))
            .put("cand", JSONArray(candidates.toList())).put("lucky", JSONArray(lucky.toList()))
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(f)
    }
}

/**
 * Turns what you do into score changes:
 *  - a song finishing (or looping on repeat-one) = finished;
 *  - playing 90% or more of a song = finished, however you leave it;
 *  - pressing next before 20% = skip; pressing back is never a skip;
 *  - going back to the song you just skipped refunds that skip;
 *  - pausing, stopping, or the car turning off changes nothing.
 */
class ScoreTracker(private val player: LoopAwarePlayer, private val context: android.content.Context? = null) : Player.Listener {
    companion object {
        /** Set by sweet fades when it hands a trimmed ending over to the next song: the song counts as finished. */
        var handoff = false
    }
    private var key: String? = null
    private var presentedKey: String? = null
    private var firstTime = false
    private var wasLucky = false
    private var lastSkipped: String? = null
    private var lastFrac = 0.0
    // Real listening time for this song (#36): dragging to the end isn't a finish.
    private var heardMs = 0L
    private var lastTick = 0L
    private var lastDur = 0L
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val track = object : Runnable {
        override fun run() {
            noteProgress()
            if (player.isPlaying) handler.postDelayed(this, 500)
        }
    }

    private fun tick() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastTick > 0) heardMs += (now - lastTick).coerceIn(0, 2_000)
        lastTick = if (player.isPlaying) now else 0L
    }

    private fun noteProgress() {
        tick()
        val d = player.duration
        if (d > 0) {
            lastDur = d
            lastFrac = player.currentPosition.toDouble() / d
        }
    }

    /** Heard at least half of it, or two minutes, for real. */
    private fun heardEnough(): Boolean = lastDur <= 0 || heardMs >= minOf(lastDur / 2, 120_000L)

    private fun present() {
        val k = key ?: return
        if (presentedKey == k) return
        if (Timers.quiet) { presentedKey = k; firstTime = false; wasLucky = false; return } // sleep/wake plays don't teach
        presentedKey = k
        val p = Scores.presented(k)
        firstTime = p.firstTime
        wasLucky = p.wasLucky
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (key == null) key = player.currentMediaItem?.driftKey()
        handler.removeCallbacks(track)
        if (!isPlaying && lastTick > 0) {
            heardMs += (android.os.SystemClock.elapsedRealtime() - lastTick).coerceIn(0, 2_000)
            lastTick = 0L
        }
        noteProgress()
        if (isPlaying) {
            present()
            handler.postDelayed(track, 500)
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val (nav, fraction) = player.takeNav()
        val prev = presentedKey
        val newKey = mediaItem?.driftKey()
        var skippedNow: String? = null
        val leftAt = if (handoff) 1.0 else if (nav != Nav.NONE) fraction else lastFrac
        handoff = false
        tick()
        val heard = heardEnough()
        if (prev != null && !Timers.quiet) {
            when {
                // Reached the end, but mostly by dragging the seek bar: neither a finish nor a skip.
                (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ||
                    leftAt >= 0.9) && !heard -> {}
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT ||
                    leftAt >= 0.9 -> {
                    Scores.finished(prev, wasLucky, firstTime)
                    autoHeart(prev)
                }
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK && nav == Nav.NEXT && fraction < 0.2 -> {
                    Scores.skipped(prev)
                    skippedNow = prev
                }
            }
        }
        if (nav == Nav.PREV && newKey != null && newKey == lastSkipped && !Timers.quiet) Scores.refund(newKey)
        lastSkipped = skippedNow
        key = newKey
        presentedKey = null
        firstTime = false
        wasLucky = false
        lastFrac = 0.0
        heardMs = 0L
        lastDur = 0L
        lastTick = if (player.isPlaying) android.os.SystemClock.elapsedRealtime() else 0L
        if (player.isPlaying) present()
    }

    /**
     * #45: a song that finishes with 10+ plays in the last 30 days is hearted for this listener.
     * Unhearting isn't remembered: it's hearted again the next time it finishes at 10+.
     */
    private fun autoHeart(k: String) {
        val ctx = context ?: return
        if (Profiles.isGuest()) return
        if (PlayStats.plays30(k) < AUTO_HEART_PLAYS) return
        val store = PlaylistStore.peek() ?: return
        if (k in store.favouriteKeys()) return
        val t = Catalog.trackForKey(ctx, k) ?: return
        store.add(Profiles.favId(), listOf(t))
    }
}

const val AUTO_HEART_PLAYS = 10
