package app.drift

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import kotlin.math.roundToInt

/**
 * Sweet fades, v3 (from Ankur's listening tests, Dec 2026):
 *  - nothing is ever trimmed or turned down: every song plays to its natural end;
 *  - the next song starts *underneath* the end of this one, once this one stays under
 *    [Rules.seamDb] dBFS (default -50) until its end, for at most [Rules.maxOverlapSec];
 *  - silence at the start of a song is skipped (unless it's coming in under the last song);
 *  - pressing next still fades out over half a second (see LoopAwarePlayer).
 * The trick: a second "ghost" player keeps playing the old song's tail, at full volume, while the
 * real player (the one the car and lock screen see) has already moved on to the next song.
 * Every song's decision goes into [FadeLog] (last 3 songs), shareable from the brave settings.
 */
class SweetFades(private val context: Context, private val exo: ExoPlayer) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var currentId: String? = null
    private var wave: Wave? = null

    private var ghost: ExoPlayer? = null
    private var ghostReadyFor: String? = null
    private var crossing = false          // the old song's tail is still playing on the ghost
    private var ownTransition = false     // the transition we're about to cause ourselves

    // For the log.
    private var title = ""
    private var lastPos = 0L
    private var lastDur = 0L
    private var introSkipped = 0
    private var outcome: String? = null

    private val tick = object : Runnable {
        override fun run() {
            if (exo.duration > 0) lastDur = exo.duration
            lastPos = exo.currentPosition
            step()
            if (exo.isPlaying) handler.postDelayed(this, 100)
        }
    }

    init {
        exo.addListener(this)
    }

    private fun trackOf(id: String?): Track? = id?.toLongOrNull()?.let { Catalog.byId(context)[it] }

    private fun measure(id: String?, then: (Wave?) -> Unit) {
        val t = trackOf(id) ?: return then(null)
        scope.launch { then(WaveStore.get(context, t)) }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        handler.removeCallbacks(tick)
        if (isPlaying) handler.post(tick)
        // Pause and resume the old song's tail together with the new song.
        if (crossing) ghost?.let { if (isPlaying) it.play() else if (exo.playbackState != Player.STATE_BUFFERING) it.pause() }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        logPrevious(reason)
        val ours = ownTransition
        ownTransition = false
        if (!ours && crossing) endCrossing() // next, back or a new pick: drop the old tail
        exo.volume = 1f
        val id = mediaItem?.mediaId
        currentId = id
        wave = null
        title = trackOf(id)?.title ?: mediaItem?.mediaMetadata?.title?.toString() ?: "?"
        lastPos = 0
        lastDur = 0
        introSkipped = 0
        outcome = null
        if (ghostReadyFor != null && !crossing) dropGhost()
        measure(id) { w ->
            if (currentId != id || w == null) return@measure
            wave = w
            // Jump over a silent start, but not when this song is coming in under the last one,
            // or when a song repeats on itself.
            if (Scores.rules.fades && !ours && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT &&
                w.introMs >= 300 && exo.currentPosition < w.introMs - 200
            ) {
                introSkipped = w.introMs - 100
                exo.seekTo(w.introMs - 100L)
            }
        }
        // Measure the next song ahead of time.
        val next = exo.nextMediaItemIndex
        if (next != C.INDEX_UNSET) measure(exo.getMediaItemAt(next).mediaId) { }
    }

    /** When (ms into this song) the next song should start, or null with the reason in [why]. */
    private fun handOver(w: Wave, dur: Long, why: (String) -> Unit = {}): Long? {
        val r = Scores.rules
        if (!r.fades) return null.also { why("sweet fades are off") }
        if (exo.repeatMode == Player.REPEAT_MODE_ONE) return null.also { why("repeat one is on") }
        val cap = (r.maxOverlapSec * 1000).toLong()
        if (cap < 500) return null.also { why("overlap is off") }
        if (w.tail.isEmpty()) return null.also { why("couldn't hear the ending") }
        val db = r.seamDb.roundToInt()
        val fall = w.fallMs(db).toLong().coerceAtMost(dur)
        val at = maxOf(fall, dur - cap)
        if (dur - at < 500) return null.also { why("stays above $db dB until its last ${sec((dur - fall).toInt())}") }
        return at
    }

    private fun step() {
        if (crossing) return
        val w = wave ?: return
        if (!exo.hasNextMediaItem()) return
        val dur = exo.duration
        if (dur <= 0) return
        val at = handOver(w, dur) ?: return
        val pos = exo.currentPosition
        if (pos >= at - 10_000 && ghostReadyFor != currentId) prepareGhost(at)
        if (pos >= at - 50 && pos < at + 1000) {
            val g = ghost
            if (g != null && ghostReadyFor == currentId && g.playbackState == Player.STATE_READY) crossOver(g, at, dur, w)
        }
    }

    private fun prepareGhost(at: Long) {
        val uri: Uri = trackOf(currentId)?.uri ?: return
        val g = ghost ?: ExoPlayer.Builder(context)
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(Streams.factory(context)))
            .setAudioAttributes(
                AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(),
                false, // the real player owns audio focus
            )
            .build().also { gp ->
                ghost = gp
                gp.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED && crossing) endCrossing()
                    }
                })
            }
        g.playWhenReady = false
        g.setMediaItem(MediaItem.fromUri(uri))
        g.prepare()
        g.seekTo(at)
        ghostReadyFor = currentId
    }

    private fun crossOver(g: ExoPlayer, at: Long, dur: Long, w: Wave) {
        crossing = true
        val pos = exo.currentPosition
        if (kotlin.math.abs(g.currentPosition - pos) > 120) g.seekTo(pos)
        g.volume = 1f
        g.play()
        val db = Scores.rules.seamDb.roundToInt()
        val now = w.dbAt(at.toInt())?.let { " (it was at $it dB)" } ?: ""
        outcome = "next song came in at ${clock(at)}, ${sec((dur - at).toInt())} before the end$now; nothing cut"
        if (at > w.fallMs(db)) outcome += " · overlap capped at ${Scores.rules.maxOverlapSec.roundToInt()} s"
        ScoreTracker.handoff = true // the old song will play to its end, so it counts as finished
        ownTransition = true
        exo.seekToNextMediaItem()
    }

    private fun endCrossing() {
        crossing = false
        dropGhost()
    }

    private fun dropGhost() {
        ghost?.let { it.stop(); it.clearMediaItems() }
        ghostReadyFor = null
    }

    // ---- log ----

    private fun logPrevious(reason: Int) {
        val id = currentId ?: return
        val w = wave
        val dur = if (lastDur > 0) lastDur else (w?.endMs?.toLong() ?: 0L)
        val lines = mutableListOf<String>()
        lines += "$title (${clock(dur)})"
        if (w == null) {
            val key = trackOf(id)?.key
            lines += "not measured: " + (key?.let { WaveStore.problems[it] } ?: "still measuring when it ended")
        } else {
            val db = Scores.rules.seamDb.roundToInt()
            lines += buildString {
                append(if (introSkipped > 0) "skipped ${sec(introSkipped)} of silence at the start" else "music starts straight away")
                append(" · under $db dB for its last ${sec((w.endMs - w.fallMs(db)).coerceAtLeast(0))}")
                if (w.tail.size >= 40) append(" · last 10 s: " + (w.tail.size - 40 until w.tail.size step 4).joinToString(" ") { w.tail[it].toString() })
            }
        }
        lines += when {
            outcome != null -> outcome!!
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> {
                var why = "played to the end, then the next song"
                if (w != null && dur > 0) {
                    val at = handOver(w, dur) { why = "played to the end: $it" }
                    if (at != null) why = "played to the end: the next song wasn't ready in time"
                }
                why
            }
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> "repeated"
            else -> "moved on at ${clock(lastPos)} (next, back or a new pick)"
        }
        FadeLog.add(context, id, lines.joinToString("\n"))
    }

    private fun clock(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }

    private fun sec(ms: Int): String = "%.1f s".format(ms / 1000.0)
}

/** The last three songs' sweet-fade decisions, in plain words. */
object FadeLog {
    private const val KEY = "fade_log"

    fun add(context: Context, id: String, text: String) {
        val prefs = context.getSharedPreferences("drift", Context.MODE_PRIVATE)
        val old = entries(context)
        val now = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        val next = (listOf("$now · $text") + old).take(3)
        prefs.edit().putString(KEY, JSONArray(next).toString()).apply()
    }

    fun entries(context: Context): List<String> {
        val raw = context.getSharedPreferences("drift", Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyList()
        return runCatching { JSONArray(raw).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())
    }
}
