package app.drift

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos

/**
 * The player contract (#24): everything a Now Playing layout may show ([PlayerState]) and do
 * ([PlayerActions]). Skins pick a layout and decorate it; they never reach past this contract,
 * so a skin can change how the player looks but never what it does.
 */
@Immutable
data class PlayerState(
    val track: Track,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val shuffleOn: Boolean,
    val repeatMode: Int,
    val isFavourite: Boolean,
    val upNext: Track?,
    /** Who's listening (0, 1, 2 or [Profiles.GUEST]). */
    val listener: Int,
    /** The list that's playing, if any. */
    val source: String?,
    /** Names of your lists this song is in. */
    val inLists: List<String>,
    /** One of your best-scored songs (#45 sparkle). */
    val sparkle: Boolean,
    /** Plays in the last 30 days, not counting this one (0 when hearted). */
    val replays: Int,
)

/** Every control a layout must offer somewhere. */
@Stable
class PlayerActions(
    val close: () -> Unit,
    val toggle: () -> Unit,
    /** Previous: restarts the song first if it's been playing a while. */
    val prev: () -> Unit,
    val next: () -> Unit,
    /** Straight to the previous song (swipe on the cover). */
    val prevTrack: () -> Unit,
    val seek: (Long) -> Unit,
    val seekBy: (Long) -> Unit,
    val shuffle: () -> Unit,
    val repeat: () -> Unit,
    val favourite: () -> Unit,
    val addToPlaylist: () -> Unit,
    val queue: () -> Unit,
    val info: () -> Unit,
)

/**
 * The music as something to draw with: loudness overall and per band (quick to rise, slow to
 * fall, each band scaled to its own recent peak), a running clock, and the song's measured shape.
 * Reads are snapshot state, so reading them inside draw lambdas redraws without recomposing.
 */
@Stable
class Motion internal constructor(
    /** False when Animations is off: everything should sit still. */
    val on: Boolean,
    private val waveState: State<Wave?>,
) {
    var pulse by mutableFloatStateOf(0f)
        internal set
    var bass by mutableFloatStateOf(0f)
        internal set
    var mids by mutableFloatStateOf(0f)
        internal set
    var highs by mutableFloatStateOf(0f)
        internal set
    /** Seconds, for things that move on their own. */
    var time by mutableFloatStateOf(0f)
        internal set
    /** The song's shape (loudness and band per column), once measured. */
    val wave: Wave? get() = waveState.value
}

@Composable
fun rememberMotion(context: Context, track: Track, upNext: Track?, isPlaying: Boolean, animations: Boolean): Motion {
    // The song's shape, measured once and remembered; the next song is measured ahead of time.
    val wave = produceState<Wave?>(null, track.key) {
        // A song can be waiting behind others being measured; try again rather than giving up for good.
        repeat(4) {
            value = WaveStore.get(context, track)
            if (value != null) return@produceState
            kotlinx.coroutines.delay(5_000)
        }
    }
    LaunchedEffect(upNext?.key) { upNext?.let { WaveStore.get(context, it) } }

    val m = remember(animations, wave) { Motion(animations, wave) }
    // The glow follows the music's loudness: quick to rise, slow to fall.
    LaunchedEffect(m, isPlaying) {
        if (!(isPlaying && animations)) {
            m.pulse = 0f; m.bass = 0f; m.mids = 0f; m.highs = 0f
            return@LaunchedEffect
        }
        var env = 0f
        // Each band is scaled against its own recent peak, so quiet and loud songs both move.
        var peakB = 0.02f; var peakM = 0.02f; var peakH = 0.005f
        fun follow(cur: Float, target: Float) = cur + (target - cur) * (if (target > cur) 0.35f else 0.06f)
        while (true) {
            val nanos = withFrameNanos { it }
            m.time = (nanos / 1_000_000_000.0 % 10_000).toFloat()
            val target = (Loudness.level * 3.2f).coerceIn(0f, 1f)
            env += (target - env) * (if (target > env) 0.45f else 0.07f)
            m.pulse = env
            val b = Loudness.bass; val md = Loudness.mids; val h = Loudness.highs
            peakB = maxOf(peakB * 0.997f, b, 0.02f); peakM = maxOf(peakM * 0.997f, md, 0.02f); peakH = maxOf(peakH * 0.997f, h, 0.005f)
            m.bass = follow(m.bass, (b / peakB).coerceIn(0f, 1f))
            m.mids = follow(m.mids, (md / peakM).coerceIn(0f, 1f))
            m.highs = follow(m.highs, (h / peakH).coerceIn(0f, 1f))
        }
    }
    return m
}
