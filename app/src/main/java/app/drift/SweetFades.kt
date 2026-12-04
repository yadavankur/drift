package app.drift

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Sweet fades:
 *  - skip silence at the start of a song;
 *  - when a song's ending turns quiet for good, trim it (at most [Rules.maxFadeSec], never before 90%);
 *  - step 2: the next song starts *under* the trimmed ending and the two cross over for [Rules.overlapSec].
 *    The trick: a second, silent-to-the-system "ghost" player keeps playing the old song's tail while
 *    the real player (the one the car and lock screen see) has already moved on to the next song.
 *  - (pressing next fades for half a second: see LoopAwarePlayer).
 * Every song's decision goes into [FadeLog] (last 3 songs), shareable from the brave settings.
 */
class SweetFades(private val context: Context, private val exo: ExoPlayer) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var currentId: String? = null
    private var wave: Wave? = null
    private var fading = false

    // The ghost player that carries the old song's tail during an overlap.
    private var ghost: ExoPlayer? = null
    private var ghostReadyFor: String? = null
    private var crossing = false          // an overlap is running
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
        // Paused (or lost focus) in the middle of an overlap: drop the old tail and settle.
        if (!isPlaying && crossing && exo.playbackState != Player.STATE_BUFFERING) endCrossing()
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        logPrevious(reason)
        val ours = ownTransition
        ownTransition = false
        if (!ours) {
            if (crossing) endCrossing()
            exo.volume = 1f
        }
        fading = false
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
            // Jump over a silent start (not when a song repeats on itself).
            if (Scores.rules.fades && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT &&
                w.introMs >= 300 && exo.currentPosition < w.introMs - 200
            ) {
                introSkipped = w.introMs - 100
                exo.seekTo(w.introMs - 100L)
            }
        }
        // Measure the next song ahead of time so its start is ready.
        val next = exo.nextMediaItemIndex
        if (next != C.INDEX_UNSET) measure(exo.getMediaItemAt(next).mediaId) { }
    }

    /** Where this song's ending gets trimmed, or null (with the reason in [why]). */
    private fun cutPoint(w: Wave, dur: Long, why: (String) -> Unit = {}): Long? {
        val r = Scores.rules
        if (!r.fades) return null.also { why("sweet fades are off") }
        if (exo.repeatMode == Player.REPEAT_MODE_ONE) return null.also { why("repeat one is on") }
        if (w.loudEndMs < 0) return null.also { why("couldn't hear the song") }
        val quietFor = w.endMs - w.loudEndMs
        if (w.quietMs < 0) return null.also {
            why("ending stays loud — only ${sec(quietFor)} of quiet at the very end (needs 1 s)")
        }
        val cut = maxOf(w.quietMs.toLong(), dur - (r.maxFadeSec * 1000).toLong(), (dur * 0.9).toLong())
        if (cut >= dur - 300) return null.also {
            why("quiet ending of ${sec(quietFor)} falls inside the last 10% / ${r.maxFadeSec.toInt()} s limits, too little left to trim")
        }
        return cut
    }

    private fun step() {
        if (fading || crossing) return
        val w = wave ?: return
        if (!exo.hasNextMediaItem()) return
        val dur = exo.duration
        if (dur <= 0) return
        val cut = cutPoint(w, dur) ?: return
        val pos = exo.currentPosition
        val overlap = (Scores.rules.overlapSec * 1000).toLong()

        if (overlap >= 500) {
            val handAt = (cut - overlap).coerceAtLeast(pos)
            val length = cut - handAt
            // Get the ghost ready a few seconds early, parked where the hand-over happens.
            if (pos >= handAt - 10_000 && ghostReadyFor != currentId) prepareGhost(handAt)
            if (pos >= handAt - 150 && length >= 500) {
                val g = ghost
                if (g != null && ghostReadyFor == currentId && g.playbackState == Player.STATE_READY) {
                    crossOver(g, length, cut, planned = (cut - (cut - overlap).coerceAtLeast(0)))
                    return
                }
            }
            if (pos < cut - 1500) return // still time for the ghost to get ready
        }
        // Step 1 fallback: fade the ending out over 1.5 s, then move on.
        val ramp = 1500L
        if (pos >= cut - ramp) {
            fading = true
            outcome = "trimmed at ${clock(cut)} of ${clock(dur)} (faded, no overlap)"
            val length = (cut - pos).coerceIn(200L, ramp)
            val start = SystemClock.uptimeMillis()
            val v0 = exo.volume
            handler.post(object : Runnable {
                override fun run() {
                    if (currentId != exo.currentMediaItem?.mediaId) return
                    val f = ((SystemClock.uptimeMillis() - start).toFloat() / length).coerceIn(0f, 1f)
                    exo.volume = v0 * (1 - f)
                    if (f >= 1f) {
                        ScoreTracker.handoff = true
                        exo.seekToNextMediaItem()
                    } else handler.postDelayed(this, 25)
                }
            })
        }
    }

    private fun prepareGhost(at: Long) {
        val uri: Uri = trackOf(currentId)?.uri ?: return
        val g = ghost ?: ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build(),
                false, // the real player owns audio focus
            )
            .build().also { ghost = it }
        g.playWhenReady = false
        g.setMediaItem(MediaItem.fromUri(uri))
        g.prepare()
        g.seekTo(at)
        ghostReadyFor = currentId
    }

    private fun crossOver(g: ExoPlayer, length: Long, cut: Long, planned: Long) {
        crossing = true
        val dur = exo.duration
        outcome = "trimmed at ${clock(cut)} of ${clock(dur)}, next song came in ${sec((length).toInt())} early" +
            if (planned - length > 300) " (wanted ${sec(planned.toInt())}: started late)" else ""
        // Line the ghost up with where the song is right now, then hand over.
        val pos = exo.currentPosition
        if (abs(g.currentPosition - pos) > 120) g.seekTo(pos)
        val v0 = exo.volume
        g.volume = v0
        g.play()
        ScoreTracker.handoff = true
        ownTransition = true
        exo.volume = 0f
        exo.seekToNextMediaItem()
        val start = SystemClock.uptimeMillis()
        handler.post(object : Runnable {
            override fun run() {
                if (!crossing) return
                val f = ((SystemClock.uptimeMillis() - start).toFloat() / length).coerceIn(0f, 1f)
                // Equal-power curves: the total loudness stays steady through the overlap.
                g.volume = v0 * cos(f * PI / 2).toFloat()
                exo.volume = sin(f * PI / 2).toFloat()
                if (f >= 1f) endCrossing() else handler.postDelayed(this, 25)
            }
        })
    }

    private fun endCrossing() {
        crossing = false
        exo.volume = 1f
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
            lines += buildString {
                append(if (introSkipped > 0) "skipped ${sec(introSkipped)} of silence at the start" else "music starts straight away")
                append(" · loud until ${clock(w.loudEndMs.toLong())}")
                append(" · last 10 s at ${"%.0f".format(w.tailDb10 / 10.0)} dB")
            }
        }
        lines += when {
            outcome != null -> outcome!!
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> {
                var why = "played to the end"
                if (w != null && dur > 0) cutPoint(w, dur) { why = "played to the end: $it" }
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
