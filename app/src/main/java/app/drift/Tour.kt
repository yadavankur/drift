package app.drift

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * The launch tutorial (#64): a dark overlay with one control cut out, a line on what it does,
 * and what to tap. Shown once, skippable, replayable from the settings for the bold.
 *
 * It never traps you: Skip and Back always end it, the cut-out control works as normal,
 * and it never touches playback.
 */
object Tour {
    data class Step(val key: String, val title: String, val text: String, val missing: String)

    val steps = listOf(
        Step("shuffle", "🔀 Shuffle",
            "Plays what you're looking at in a mix that learns: songs you finish come up more, songs you skip less. Tap 🔀 to start.",
            "Open a tab or a list and tap the round 🔀 button to shuffle it."),
        Step("lists", "☰ Lists",
            "Your playlists, ♥ favourites and the lists Drift keeps for you: recent, top, history. Tap Lists to open them.",
            "Tap Lists, under the search bar, for your playlists."),
        Step("listener", "Who's listening",
            "Each listener has their own shuffle, lists and look. Tap the circle to switch listener, back up, or find settings.",
            "Tap the circle at the top right to switch listener or find settings."),
        Step("mini", "Now Playing",
            "Tap the bar to open Now Playing: cover, seek, ♥ and the queue. Swipe it left or right to skip.",
            "When a song plays, a bar shows at the bottom. Tap it to open Now Playing."),
    )

    private const val PREF = "tour_seen"

    /** The step showing, or -1 when the tour is off. */
    var step by mutableIntStateOf(-1)
        private set

    val active: Boolean get() = step in steps.indices

    /** Where each control is on screen, measured live (never hard-coded). */
    val targets = mutableStateMapOf<String, Rect>()

    fun seen(context: Context): Boolean =
        context.getSharedPreferences("drift", Context.MODE_PRIVATE).getBoolean(PREF, false)

    /** Marked seen as soon as it starts, so it can never come back by itself, even after a crash. */
    fun start(context: Context) {
        context.getSharedPreferences("drift", Context.MODE_PRIVATE).edit().putBoolean(PREF, true).apply()
        step = 0
    }

    fun next() {
        step = if (step + 1 in steps.indices) step + 1 else -1
    }

    fun finish() {
        step = -1
    }

    /** The real control was tapped: if it's the one in the spotlight, move on. */
    fun tapped(key: String) {
        if (active && steps[step].key == key) next()
    }
}

/** Lets the tour find this control. */
fun Modifier.tourTarget(key: String): Modifier = composed {
    DisposableEffect(key) { onDispose { Tour.targets.remove(key) } }
    onGloballyPositioned { c ->
        val r = c.boundsInRoot()
        if (r.width > 0f && r.height > 0f) Tour.targets[key] = r else Tour.targets.remove(key)
    }
}

/** Swallows every touch on this area, so only the spotlit control can be used. */
private fun Modifier.blockTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent().changes.forEach { it.consume() }
    }
}

@Composable
fun TourOverlay(modifier: Modifier = Modifier) {
    val i = Tour.step
    val step = Tour.steps.getOrNull(i) ?: return
    val density = LocalDensity.current
    var origin by remember { mutableStateOf(Offset.Zero) }
    val pad = with(density) { 8.dp.toPx() }
    val hole: Rect? = Tour.targets[step.key]?.let {
        Rect(it.left - pad - origin.x, it.top - pad - origin.y, it.right + pad - origin.x, it.bottom + pad - origin.y)
    }
    val dim = Ink.copy(alpha = 0.88f)
    val ring = Coral

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.boundsInRoot().topLeft }
    ) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()

        // The dark layer with the control cut out (drawing only: it takes no touches itself).
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawRect(dim)
            if (hole != null) {
                val r = CornerRadius(minOf(hole.width, hole.height) / 2f)
                drawRoundRect(color = dim, topLeft = hole.topLeft, size = hole.size, cornerRadius = r, blendMode = BlendMode.Clear)
                drawRoundRect(color = ring, topLeft = hole.topLeft, size = hole.size, cornerRadius = r,
                    style = Stroke(width = 2.dp.toPx()))
            }
        }

        // Touch blockers around the cut-out (or over everything when there's nothing to show).
        val blocks: List<Rect> = if (hole == null) listOf(Rect(0f, 0f, w, h)) else {
            val l = hole.left.coerceIn(0f, w); val t = hole.top.coerceIn(0f, h)
            val r = hole.right.coerceIn(0f, w); val b = hole.bottom.coerceIn(0f, h)
            listOf(Rect(0f, 0f, w, t), Rect(0f, b, w, h), Rect(0f, t, l, b), Rect(r, t, w, b))
        }
        blocks.filter { it.width > 0f && it.height > 0f }.forEach { r ->
            Box(
                Modifier
                    .offset { IntOffset(r.left.roundToInt(), r.top.roundToInt()) }
                    .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() })
                    .blockTouches()
            )
        }

        // The card: above the control when it's low on screen, below it when it's high.
        val gap = with(density) { 16.dp.toPx() }
        val cardMod = when {
            hole == null -> Modifier.align(Alignment.Center)
            hole.center.y > h / 2f -> Modifier.align(Alignment.BottomCenter)
                .padding(bottom = with(density) { (h - hole.top + gap).coerceAtLeast(0f).toDp() })
            else -> Modifier.align(Alignment.TopCenter)
                .padding(top = with(density) { (hole.bottom + gap).coerceAtLeast(0f).toDp() })
        }
        Column(
            cardMod
                .padding(horizontal = 24.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Deep)
                .blockTouches()
                .padding(start = 18.dp, end = 10.dp, top = 16.dp, bottom = 6.dp)
        ) {
            Text(step.title, color = TextHi, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.size(6.dp))
            Text(if (hole != null) step.text else step.missing, color = Mist, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(end = 8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                Text("${i + 1} of ${Tour.steps.size}", color = Mist, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f))
                if (i < Tour.steps.lastIndex) TextButton(onClick = { Tour.finish() }) { Text("Skip", color = Mist) }
                TextButton(onClick = { Tour.next() }) {
                    Text(if (i < Tour.steps.lastIndex) "Next" else "Done", color = Coral, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
