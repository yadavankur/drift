package app.drift

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Sweet fades, step 1 (no overlap yet):
 *  - skip silence at the start of a song;
 *  - when a song's ending turns quiet for good, fade the last of it out and move on,
 *    cutting at most [Rules.maxFadeSec] and never before 90% of the song;
 *  - (pressing next fades for half a second: see LoopAwarePlayer).
 * Uses the same one-off measurement as the waveform.
 */
class SweetFades(private val context: Context, private val exo: ExoPlayer) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var currentId: String? = null
    private var wave: Wave? = null
    private var fading = false

    private val tick = object : Runnable {
        override fun run() {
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
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        exo.volume = 1f
        fading = false
        val id = mediaItem?.mediaId
        currentId = id
        wave = null
        measure(id) { w ->
            if (currentId != id || w == null) return@measure
            wave = w
            // Jump over a silent start (not when a song repeats on itself).
            if (Scores.rules.fades && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT &&
                w.introMs >= 300 && exo.currentPosition < w.introMs - 200
            ) {
                exo.seekTo(w.introMs - 100L)
            }
        }
        // Measure the next song ahead of time so its start is ready.
        val next = exo.nextMediaItemIndex
        if (next != C.INDEX_UNSET) measure(exo.getMediaItemAt(next).mediaId) { }
    }

    private fun step() {
        if (!Scores.rules.fades || fading) return
        val w = wave ?: return
        if (w.quietMs < 0 || exo.repeatMode == Player.REPEAT_MODE_ONE || !exo.hasNextMediaItem()) return
        val dur = exo.duration
        if (dur <= 0) return
        val cut = maxOf(w.quietMs.toLong(), dur - (Scores.rules.maxFadeSec * 1000).toLong(), (dur * 0.9).toLong())
        if (cut >= dur - 300) return
        val pos = exo.currentPosition
        val ramp = 1500L
        if (pos >= cut - ramp) {
            fading = true
            val length = (cut - pos).coerceIn(200L, ramp)
            val start = SystemClock.uptimeMillis()
            val v0 = exo.volume
            handler.post(object : Runnable {
                override fun run() {
                    if (currentId != exo.currentMediaItem?.mediaId) return
                    val f = ((SystemClock.uptimeMillis() - start).toFloat() / length).coerceIn(0f, 1f)
                    exo.volume = v0 * (1 - f)
                    if (f >= 1f) exo.seekToNextMediaItem() else handler.postDelayed(this, 25)
                }
            })
        }
    }
}
