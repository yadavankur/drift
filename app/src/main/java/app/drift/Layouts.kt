package app.drift

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.unit.em
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.basicMarquee
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import kotlin.math.atan2
import kotlin.math.PI

// Skins can pick one of these Now Playing layouts (#24). They're code, so a file can't add or
// hide controls: every layout offers all of PlayerActions (close, add to list, Cast, play/pause,
// previous/next, swipe for previous/next, ±10/30 s taps, seek, shuffle, repeat, heart, queue,
// song info), using the shared slots where it can.

/** A plain transport button. */
@Composable
private fun RowScope.Key(icon: ImageVector, label: String, tint: Color, size: Dp = 24.dp, onClick: () -> Unit) {
    IconButton(onClick = onClick) { Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(size)) }
}

private fun repeatIcon(mode: Int) = if (mode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat

@Composable
private fun repeatTint(mode: Int) = if (mode == Player.REPEAT_MODE_OFF) Mist else Coral

@Composable
private fun LayoutColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

// ---------- Tape deck ----------

/** A cassette with turning reels (they fill and empty with the song) and chunky deck keys. */
@Composable
fun TapeLayout(state: PlayerState, actions: PlayerActions, motion: Motion) {
    val decor = LocalSkin.current.decor
    val accents = BandColors
    SkinStage(state, motion) { _ ->
        LayoutColumn {
            NowHeader(state, actions)
            Spacer(Modifier.weight(1f))
            Cassette(state, actions, motion)
            Spacer(Modifier.weight(1f))
            NowTitle(state, actions, motion)
            Spacer(Modifier.height(14.dp))
            Meters(motion)
            Spacer(Modifier.height(10.dp))
            NowSeek(state, actions, motion)
            Spacer(Modifier.height(10.dp))
            DeckKeys(state, actions, motion, decor, accents)
            Spacer(Modifier.height(10.dp))
            NowUpNext(state, actions)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Cassette(state: PlayerState, actions: PlayerActions, motion: Motion) {
    val touch = rememberCoverTouch()
    val body = Deep
    val label = Amber
    val ink = Ink
    val hi = TextHi
    val lo = Mist
    val frac = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1.58f)
            .coverGestures(state.track, actions, touch)
            .graphicsLayer { translationX = touch.swipe * 0.6f; rotationZ = touch.swipe * 0.015f },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            val r = w * 0.05f
            // Shell.
            drawRoundRect(body, size = size, cornerRadius = CornerRadius(r))
            drawRoundRect(hi.copy(alpha = 0.18f), size = size, cornerRadius = CornerRadius(r), style = Stroke(w * 0.006f))
            for (p in listOf(Offset(w * 0.04f, h * 0.06f), Offset(w * 0.96f, h * 0.06f), Offset(w * 0.04f, h * 0.94f), Offset(w * 0.96f, h * 0.94f))) {
                drawCircle(ink, w * 0.012f, p)
            }
            // Label.
            drawRoundRect(label, topLeft = Offset(w * 0.07f, h * 0.08f), size = Size(w * 0.86f, h * 0.6f), cornerRadius = CornerRadius(r * 0.6f))
            drawRect(ink.copy(alpha = 0.25f), topLeft = Offset(w * 0.07f, h * 0.17f), size = Size(w * 0.86f, h * 0.012f))
            // Window with the two reels.
            val win = Rect(w * 0.22f, h * 0.3f, w * 0.78f, h * 0.58f)
            drawRoundRect(ink, topLeft = win.topLeft, size = win.size, cornerRadius = CornerRadius(win.height / 2))
            val cy = win.center.y
            val maxR = win.height * 0.62f
            val minR = win.height * 0.24f
            val spin = motion.time * 140f
            for ((i, cx) in listOf(w * 0.33f, w * 0.67f).withIndex()) {
                // Tape moves from the left reel to the right one as the song plays.
                val packed = if (i == 0) 1f - frac else frac
                val rr = minR + (maxR - minR) * packed
                clipRect(win.left, win.top, win.right, win.bottom) {
                    drawCircle(Color(0xFF3A2A22), rr, Offset(cx, cy))
                }
                drawCircle(hi.copy(alpha = 0.9f), minR * 0.9f, Offset(cx, cy))
                rotate(spin + i * 30f, Offset(cx, cy)) {
                    for (k in 0 until 6) {
                        val a = (k * PI / 3).toFloat()
                        drawLine(ink, Offset(cx + cos(a) * minR * 0.25f, cy + sin(a) * minR * 0.25f), Offset(cx + cos(a) * minR * 0.7f, cy + sin(a) * minR * 0.7f), strokeWidth = minR * 0.16f, cap = StrokeCap.Round)
                    }
                }
                drawCircle(ink, minR * 0.22f, Offset(cx, cy))
            }
            // Head opening at the bottom.
            val path = Path().apply {
                moveTo(w * 0.2f, h); lineTo(w * 0.26f, h * 0.78f); lineTo(w * 0.74f, h * 0.78f); lineTo(w * 0.8f, h); close()
            }
            drawPath(path, ink.copy(alpha = 0.55f))
            for (x in listOf(0.34f, 0.5f, 0.66f)) drawCircle(body, w * 0.018f, Offset(w * x, h * 0.9f))
            drawLine(lo.copy(alpha = 0.4f), Offset(w * 0.07f, h * 0.72f), Offset(w * 0.93f, h * 0.72f), strokeWidth = w * 0.003f)
        }
        // The song's art on the label, like a hand-made sticker.
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopStart) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val s = maxHeight * 0.15f
                TrackArt(
                    state.track.title, s, corner = 4.dp, art = state.track.art,
                    modifier = Modifier.offset(x = maxWidth * 0.1f, y = maxHeight * 0.115f),
                )
                Text(
                    "SIDE A",
                    color = Ink,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = -(maxWidth * 0.1f), y = maxHeight * 0.12f),
                )
            }
        }
        JumpHint(touch)
    }
}

/** Two LED level meters: bass and highs, moving with the music. */
@Composable
private fun Meters(motion: Motion) {
    val off = Mist.copy(alpha = 0.15f)
    val low = Foam; val mid = Amber; val high = Coral
    Canvas(Modifier.fillMaxWidth().height(22.dp)) {
        val n = 24
        val gap = size.width * 0.006f
        val segW = (size.width - gap * (n - 1)) / n
        val rowH = size.height * 0.42f
        for ((row, level) in listOf(motion.bass, motion.highs).withIndex()) {
            val lit = (level * n).toInt()
            for (i in 0 until n) {
                val c = when {
                    i >= lit -> off
                    i > n * 0.8f -> high
                    i > n * 0.55f -> mid
                    else -> low
                }
                drawRoundRect(c, topLeft = Offset(i * (segW + gap), row * (size.height - rowH)), size = Size(segW, rowH), cornerRadius = CornerRadius(rowH * 0.25f))
            }
        }
    }
}

/** Piano-style deck keys; the play key stays pressed in while playing. */
@Composable
private fun DeckKeys(state: PlayerState, actions: PlayerActions, motion: Motion, decor: Decor, accents: List<Color>) {
    Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        @Composable
        fun RowScope.DeckKey(icon: ImageVector, label: String, lit: Boolean, main: Boolean = false, onClick: () -> Unit) {
            Box(
                Modifier
                    .weight(if (main) 1.4f else 1f)
                    .fillMaxSize()
                    .padding(top = if (lit) 4.dp else 0.dp)
                    .clip(RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp, topStart = 4.dp, topEnd = 4.dp))
                    .background(if (main) Brush.verticalGradient(listOf(Coral, Amber)) else Brush.verticalGradient(listOf(Deep, Ink)))
                    .border(1.dp, TextHi.copy(alpha = 0.15f), RoundedCornerShape(bottomStart = 10.dp, bottomEnd = 10.dp, topStart = 4.dp, topEnd = 4.dp))
                    .clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                if (main) PlayDecor(48.dp, motion, decor, accents)
                Icon(icon, contentDescription = label, tint = if (main) Ink else if (lit) Coral else TextHi, modifier = Modifier.size(if (main) 34.dp else 24.dp))
            }
        }
        DeckKey(Icons.Rounded.Shuffle, "Shuffle", state.shuffleOn, onClick = actions.shuffle)
        DeckKey(Icons.Rounded.SkipPrevious, "Previous", false, onClick = actions.prev)
        DeckKey(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", state.isPlaying, main = true, onClick = actions.toggle)
        DeckKey(Icons.Rounded.SkipNext, "Next", false, onClick = actions.next)
        DeckKey(repeatIcon(state.repeatMode), "Repeat", state.repeatMode != Player.REPEAT_MODE_OFF, onClick = actions.repeat)
    }
}

// ---------- Glass ----------

/** The cover blurred behind frosted glass panels. */
@Composable
fun GlassLayout(state: PlayerState, actions: PlayerActions, motion: Motion) {
    val decor = LocalSkin.current.decor
    val accents = BandColors
    SkinStage(state, motion) { glow ->
        // The song's art, huge and blurred, behind everything (blur needs Android 12; older phones skip it).
        if (android.os.Build.VERSION.SDK_INT >= 31) BoxWithConstraints(Modifier.matchParentSize()) {
            val big = maxOf(maxWidth, maxHeight)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                TrackArt(state.track.title, big, corner = 0.dp, art = state.track.art, modifier = Modifier.blur(48.dp).graphicsLayer { alpha = 0.55f })
            }
            Box(Modifier.fillMaxSize().background(Ink.copy(alpha = 0.35f)))
        }
        LayoutColumn {
            NowHeader(state, actions)
            Spacer(Modifier.weight(1f))
            val touch = rememberCoverTouch()
            Box(contentAlignment = Alignment.Center) {
                TrackArt(
                    state.track.title, 270.dp, corner = 40.dp, art = state.track.art,
                    modifier = Modifier
                        .coverGestures(state.track, actions, touch)
                        .graphicsLayer { translationX = touch.swipe * 0.6f; rotationZ = touch.swipe * 0.02f }
                        .shadow(36.dp, RoundedCornerShape(40.dp), ambientColor = glow, spotColor = glow)
                        .border(1.dp, Veil.copy(alpha = 0.25f), RoundedCornerShape(40.dp)),
                )
                JumpHint(touch)
            }
            Spacer(Modifier.weight(1f))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(Veil.copy(alpha = 0.08f))
                    .border(1.dp, Veil.copy(alpha = 0.16f), RoundedCornerShape(28.dp))
                    .padding(horizontal = 18.dp, vertical = 16.dp),
            ) {
                NowTitle(state, actions, motion)
                Spacer(Modifier.height(14.dp))
                NowSeek(state, actions, motion)
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    Key(Icons.Rounded.Shuffle, "Shuffle", if (state.shuffleOn) Coral else Mist, onClick = actions.shuffle)
                    Key(Icons.Rounded.SkipPrevious, "Previous", TextHi, 34.dp, onClick = actions.prev)
                    Box(contentAlignment = Alignment.Center) {
                        PlayDecor(68.dp, motion, decor, accents)
                        Box(
                            Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(Veil.copy(alpha = 0.18f))
                                .border(1.dp, Veil.copy(alpha = 0.35f), CircleShape)
                                .clickable(onClick = actions.toggle),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Play",
                                tint = TextHi,
                                modifier = Modifier.size(38.dp),
                            )
                        }
                    }
                    Key(Icons.Rounded.SkipNext, "Next", TextHi, 34.dp, onClick = actions.next)
                    Key(repeatIcon(state.repeatMode), "Repeat", repeatTint(state.repeatMode), onClick = actions.repeat)
                }
            }
            Spacer(Modifier.height(10.dp))
            NowUpNext(state, actions)
            Spacer(Modifier.height(8.dp))
        }
    }
}

// ---------- Orbit ----------

/** A round cover turning like a record, with the song's progress as a ring you can drag. */
@Composable
fun OrbitLayout(state: PlayerState, actions: PlayerActions, motion: Motion) {
    val decor = LocalSkin.current.decor
    val accents = BandColors
    SkinStage(state, motion) { glow ->
        LayoutColumn {
            NowHeader(state, actions)
            Spacer(Modifier.weight(1f))
            OrbitDisc(state, actions, motion, glow)
            Spacer(Modifier.weight(1f))
            NowTitle(state, actions, motion)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                Key(Icons.Rounded.Shuffle, "Shuffle", if (state.shuffleOn) Coral else Mist, onClick = actions.shuffle)
                Key(Icons.Rounded.SkipPrevious, "Previous", TextHi, 36.dp, onClick = actions.prev)
                Box(contentAlignment = Alignment.Center) {
                    PlayDecor(74.dp, motion, decor, accents)
                    Box(
                        Modifier
                            .size(74.dp)
                            .border(3.dp, Brush.sweepGradient(listOf(Coral, Amber, Foam, Coral)), CircleShape)
                            .padding(7.dp)
                            .clip(CircleShape)
                            .background(Deep)
                            .clickable(onClick = actions.toggle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Pause" else "Play",
                            tint = TextHi,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
                Key(Icons.Rounded.SkipNext, "Next", TextHi, 36.dp, onClick = actions.next)
                Key(repeatIcon(state.repeatMode), "Repeat", repeatTint(state.repeatMode), onClick = actions.repeat)
            }
            Spacer(Modifier.height(10.dp))
            NowUpNext(state, actions)
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun OrbitDisc(state: PlayerState, actions: PlayerActions, motion: Motion, glow: Color) {
    val dur = state.durationMs
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    val frac = if (dragging) dragFrac else if (dur > 0) (state.positionMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
    val track = Mist.copy(alpha = 0.25f)
    val (c1, c2, c3) = BandColors
    val hi = TextHi
    val ink = Ink
    val touch = rememberCoverTouch()
    Box(
        Modifier
            .size(320.dp)
            // Drag on the ring (outside the cover) to seek.
            .pointerInput(dur) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val c = Offset(size.width / 2f, size.height / 2f)
                    if ((down.position - c).getDistance() < size.width * 0.39f || dur <= 0) return@awaitEachGesture
                    fun at(p: Offset): Float {
                        val a = atan2(p.y - c.y, p.x - c.x) + (PI / 2).toFloat()
                        return (((a / (2 * PI).toFloat()) % 1f) + 1f) % 1f
                    }
                    down.consume()
                    dragging = true
                    dragFrac = at(down.position)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull() ?: break
                        if (!ch.pressed) break
                        dragFrac = at(ch.position)
                        ch.consume()
                    }
                    actions.seek((dragFrac * dur).toLong())
                    dragging = false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2 - 14.dp.toPx()
            val w = 6.dp.toPx()
            drawCircle(track, r, style = Stroke(w))
            drawArc(
                Brush.sweepGradient(listOf(c1, c2, c3, c1)),
                startAngle = -90f, sweepAngle = 360f * frac, useCenter = false,
                topLeft = Offset(center.x - r, center.y - r), size = Size(r * 2, r * 2),
                style = Stroke(w, cap = StrokeCap.Round),
            )
            val a = (frac * 2 * PI - PI / 2).toFloat()
            drawCircle(hi, 9.dp.toPx(), Offset(center.x + r * cos(a), center.y + r * sin(a)))
            // Three moons orbiting, swelling with bass, mids and highs.
            for ((i, lvl) in listOf(motion.bass, motion.mids, motion.highs).withIndex()) {
                val oa = motion.time * (0.5f + i * 0.35f) + i * 2.1f
                val orr = r + (i - 1) * 5.dp.toPx()
                drawCircle(listOf(c1, c2, c3)[i].copy(alpha = 0.85f), (2.5f + 4f * lvl).dp.toPx(), Offset(center.x + orr * cos(oa), center.y + orr * sin(oa)))
            }
        }
        Box(
            Modifier
                .coverGestures(state.track, actions, touch)
                .graphicsLayer { translationX = touch.swipe * 0.6f },
            contentAlignment = Alignment.Center,
        ) {
            TrackArt(
                state.track.title, 236.dp, corner = 118.dp, art = state.track.art,
                modifier = Modifier
                    .shadow(30.dp, CircleShape, ambientColor = glow, spotColor = glow)
                    .graphicsLayer { rotationZ = if (motion.on) motion.time * 8f else 0f },
            )
            // The record's middle.
            Box(Modifier.size(26.dp).clip(CircleShape).background(ink).border(2.dp, hi.copy(alpha = 0.3f), CircleShape))
            JumpHint(touch)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.Center) {
        val shown = if (dragging) (dragFrac * dur).toLong() else state.positionMs
        Text("${formatTime(shown)}  /  ${formatTime(dur)}", color = Mist, style = MaterialTheme.typography.labelMedium)
    }
}

// ---------- Brutal ----------

/** Hard edges, thick borders, hazard stripes and huge type. */
@Composable
fun BrutalLayout(state: PlayerState, actions: PlayerActions, motion: Motion) {
    val decor = LocalSkin.current.decor
    val accents = BandColors
    val line = TextHi
    val t = MaterialTheme.typography
    SkinStage(state, motion) { _ ->
        Column(Modifier.fillMaxSize()) {
            Stripes(Modifier.fillMaxWidth().statusBarsPadding().height(12.dp))
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                NowHeader(state, actions)
                Spacer(Modifier.weight(1f))
                val touch = rememberCoverTouch()
                Box(Modifier.coverGestures(state.track, actions, touch).graphicsLayer { translationX = touch.swipe * 0.6f }) {
                    // A hard offset shadow block, then the square cover with a thick border.
                    Box(Modifier.offset(10.dp, 10.dp).size(280.dp).background(Coral))
                    TrackArt(state.track.title, 280.dp, corner = 0.dp, art = state.track.art, modifier = Modifier.border(3.dp, line))
                    Box(Modifier.size(280.dp), contentAlignment = Alignment.Center) { JumpHint(touch) }
                }
                Spacer(Modifier.weight(1f))
                // Bigger, bolder title.
                MaterialTheme(typography = t.copy(headlineSmall = t.headlineSmall.copy(fontSize = 38.sp, lineHeight = 40.sp))) {
                    NowTitle(state, actions, motion)
                }
                Spacer(Modifier.height(12.dp))
                NowSeek(state, actions, motion)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().height(60.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    @Composable
                    fun RowScope.Block(icon: ImageVector, label: String, tint: Color, fill: Color, w: Float = 1f, onClick: () -> Unit) {
                        Box(
                            Modifier.weight(w).fillMaxSize().background(fill).border(2.dp, line).clickable(onClick = onClick),
                            contentAlignment = Alignment.Center,
                        ) { Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(28.dp)) }
                    }
                    Block(Icons.Rounded.Shuffle, "Shuffle", if (state.shuffleOn) Ink else TextHi, if (state.shuffleOn) Amber else Ink, onClick = actions.shuffle)
                    Block(Icons.Rounded.SkipPrevious, "Previous", TextHi, Ink, onClick = actions.prev)
                    Box(Modifier.weight(1.5f).fillMaxSize(), contentAlignment = Alignment.Center) {
                        PlayDecor(56.dp, motion, decor, accents)
                        Box(
                            Modifier.fillMaxSize().background(Coral).border(2.dp, line).clickable(onClick = actions.toggle),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Play",
                                tint = Ink, modifier = Modifier.size(36.dp),
                            )
                        }
                    }
                    Block(Icons.Rounded.SkipNext, "Next", TextHi, Ink, onClick = actions.next)
                    Block(repeatIcon(state.repeatMode), "Repeat", if (state.repeatMode != Player.REPEAT_MODE_OFF) Ink else TextHi, if (state.repeatMode != Player.REPEAT_MODE_OFF) Amber else Ink, onClick = actions.repeat)
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth().background(Ink).border(2.dp, line).clickable(onClick = actions.queue).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("UP NEXT", color = Amber, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Spacer(Modifier.width(12.dp))
                    Text(state.upNext?.title?.let { shownTitle(it) } ?: "End of queue", color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.QueueMusic, contentDescription = "Show queue", tint = TextHi)
                }
            }
        }
    }
}

/** Diagonal hazard stripes in the skin's second accent. */
@Composable
private fun Stripes(modifier: Modifier) {
    val a = Amber
    // Black and yellow: the dark stripe is the background on a dark skin, the text on a light one.
    val b = if (LocalSkin.current.isLight) TextHi else Ink
    Canvas(modifier) {
        drawRect(b)
        val step = size.height * 2
        var x = -size.height
        while (x < size.width + size.height) {
            val p = Path().apply {
                moveTo(x, size.height); lineTo(x + size.height, 0f); lineTo(x + size.height + step / 2, 0f); lineTo(x + step / 2, size.height); close()
            }
            drawPath(p, a)
            x += step
        }
    }
}
