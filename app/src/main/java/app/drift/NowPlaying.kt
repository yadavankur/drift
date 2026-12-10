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

/** "/Nintendo//OST/" with any emoji drawn larger. */
private fun playlistText(label: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < label.length) {
        val cp = label.codePointAt(i)
        val n = Character.charCount(cp)
        val s = label.substring(i, i + n)
        if (isEmoji(cp)) withStyle(SpanStyle(fontSize = 18.sp)) { append(s) } else append(s)
        i += n
    }
}

@Composable
fun NowPlaying(
    track: Track,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    shuffleOn: Boolean,
    repeatMode: Int,
    isFavourite: Boolean,
    onClose: () -> Unit,
    onToggle: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onFavourite: () -> Unit,
    onAddToPlaylist: () -> Unit,
    upNext: Track?,
    onQueue: () -> Unit,
    onPrevTrack: () -> Unit = onPrev,
    onSeekBy: (Long) -> Unit = {},
    onInfo: () -> Unit = {},
    listener: Int = 0,
    source: String? = null,
    inLists: List<String> = emptyList(),
    animations: Boolean = true,
    sparkle: Boolean = false,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    // Cover taps: double = +10 s, triple = +30 s (decided once the taps stop).
    var taps by remember { mutableStateOf(0) }
    var tapJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var jumpHint by remember { mutableStateOf<String?>(null) }
    val h = hueFor(track.title)
    val glowA = Color.hsv(h, 0.6f, 0.8f)
    val glowB = Color.hsv((h + 60f) % 360f, 0.7f, 0.6f)

    // Slowly drifting colour glow behind everything.
    val tr = rememberInfiniteTransition(label = "bg")
    val t by tr.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse),
        label = "drift",
    )
    val orbit by tr.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing)),
        label = "orbit",
    )
    val breathe by tr.animateFloat(
        initialValue = 0.98f,
        targetValue = 1.02f,
        animationSpec = infiniteRepeatable(tween(4000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathe",
    )

    // The glow follows the music's loudness: quick to rise, slow to fall.
    var pulse by remember { mutableFloatStateOf(0f) }
    var waveTime by remember { mutableFloatStateOf(0f) }
    var bassEnv by remember { mutableFloatStateOf(0f) }
    var midsEnv by remember { mutableFloatStateOf(0f) }
    var highsEnv by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, animations) {
        if (!(isPlaying && animations)) {
            pulse = 0f; bassEnv = 0f; midsEnv = 0f; highsEnv = 0f
            return@LaunchedEffect
        }
        var env = 0f
        // Each band is scaled against its own recent peak, so quiet and loud songs both move.
        var peakB = 0.02f; var peakM = 0.02f; var peakH = 0.005f
        fun follow(cur: Float, target: Float) = cur + (target - cur) * (if (target > cur) 0.35f else 0.06f)
        while (true) {
            val nanos = withFrameNanos { it }
            waveTime = (nanos / 1_000_000_000.0 % 10_000).toFloat()
            val target = (Loudness.level * 3.2f).coerceIn(0f, 1f)
            env += (target - env) * (if (target > env) 0.45f else 0.07f)
            pulse = env
            val b = Loudness.bass; val m = Loudness.mids; val h = Loudness.highs
            peakB = maxOf(peakB * 0.997f, b, 0.02f); peakM = maxOf(peakM * 0.997f, m, 0.02f); peakH = maxOf(peakH * 0.997f, h, 0.005f)
            bassEnv = follow(bassEnv, (b / peakB).coerceIn(0f, 1f))
            midsEnv = follow(midsEnv, (m / peakM).coerceIn(0f, 1f))
            highsEnv = follow(highsEnv, (h / peakH).coerceIn(0f, 1f))
        }
    }

    // The song's shape, measured once and remembered; the next song is measured ahead of time.
    val wave by produceState<Wave?>(null, track.key) {
        // A song can be waiting behind others being measured; try again rather than giving up for good.
        repeat(4) {
            value = WaveStore.get(context, track)
            if (value != null) return@produceState
            kotlinx.coroutines.delay(5_000)
        }
    }
    LaunchedEffect(upNext?.key) { upNext?.let { WaveStore.get(context, it) } }

    // Little heart burst: always when you ♥ a song, sometimes when a favourite starts.
    val pop = remember { Animatable(1f) }
    var popSeed by remember { mutableIntStateOf(0) }
    fun burst() {
        if (!animations) return
        popSeed++
        scope.launch {
            pop.snapTo(0f)
            pop.animateTo(1f, tween(1100, easing = LinearEasing))
        }
    }
    LaunchedEffect(track.id) {
        if (isFavourite && Random.nextInt(3) == 0) burst()
    }

    var swipe by remember { mutableFloatStateOf(0f) }
    var copyMenu by remember { mutableStateOf(false) }
    var copyCustom by remember { mutableStateOf(false) }
    var copyText by remember { mutableStateOf(TextFieldValue("")) }
    if (copyCustom) {
        // Edit or select just the part you want; Copy takes the selection (or everything left).
        AlertDialog(
            onDismissRequest = { copyCustom = false },
            containerColor = Deep,
            title = { Text("Copy custom", color = TextHi) },
            text = {
                TextField(
                    value = copyText,
                    onValueChange = { copyText = it },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Ink,
                        unfocusedContainerColor = Ink,
                        cursorColor = Coral,
                        focusedIndicatorColor = Coral,
                        focusedTextColor = TextHi,
                        unfocusedTextColor = TextHi,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val sel = copyText.selection
                    val out = if (sel.collapsed) copyText.text else copyText.text.substring(sel.min, sel.max)
                    clipboard.setText(AnnotatedString(out.trim()))
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                    copyCustom = false
                }) { Text("Copy", color = Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { copyCustom = false }) { Text("Cancel", color = Mist) } },
        )
    }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val frac = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    Box(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .drawBehind {
                val p = pulse
                // Breathes outward, a little more sideways than up and down.
                scale(1f + 0.28f * p, 1f + 0.14f * p, pivot = Offset(size.width / 2, size.height * 0.4f)) {
                    drawRect(
                        Brush.radialGradient(
                            listOf(glowA.copy(alpha = 0.55f + 0.3f * p), Color.Transparent),
                            center = Offset(size.width * (0.15f + 0.7f * t), size.height * 0.28f),
                            radius = size.width * 0.95f,
                        )
                    )
                    drawRect(
                        Brush.radialGradient(
                            listOf(glowB.copy(alpha = 0.40f + 0.25f * p), Color.Transparent),
                            center = Offset(size.width * (0.85f - 0.7f * t), size.height * 0.75f),
                            radius = size.width,
                        )
                    )
                }
            }
            // Swallow taps so they don't reach the list underneath.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Close", tint = TextHi, modifier = Modifier.size(32.dp))
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    // Who's listening, in their colour; below it, the list that's playing.
                    Text(
                        Profiles.label(listener),
                        color = if (listener == Profiles.GUEST) TextHi else listenerColor(listener),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (source != null) playlistText("Drifting in \u201C$source\u201D") else AnnotatedString("Now drifting"),
                        color = Mist,
                        style = MaterialTheme.typography.labelMedium,
                        letterSpacing = 1.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                CastButton()
                IconButton(onClick = onAddToPlaylist) {
                    Icon(Icons.Rounded.PlaylistAdd, contentDescription = "Add to playlist", tint = TextHi)
                }
            }

            Spacer(Modifier.weight(1f))

            // Cover: swipe left for next, right for the previous song; double-tap +10 s, triple-tap +30 s,
            // long-press for the song's information.
            Box(
                Modifier
                    .size(330.dp)
                    .pointerInput(track.id) {
                        detectTapGestures(
                            onTap = {
                                taps++
                                tapJob?.cancel()
                                tapJob = scope.launch {
                                    kotlinx.coroutines.delay(300)
                                    val n = taps
                                    taps = 0
                                    val by = when {
                                        n >= 3 -> 30_000L
                                        n == 2 -> 10_000L
                                        else -> 0L
                                    }
                                    if (by > 0) {
                                        onSeekBy(by)
                                        jumpHint = "+${by / 1000} s"
                                        kotlinx.coroutines.delay(700)
                                        jumpHint = null
                                    }
                                }
                            },
                            onLongPress = { onInfo() },
                        )
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                when {
                                    swipe < -110f -> onNext()
                                    swipe > 110f -> onPrevTrack()
                                }
                                swipe = 0f
                            },
                            onDragCancel = { swipe = 0f },
                        ) { change, dx ->
                            change.consume()
                            swipe += dx
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (sparkle && animations) {
                    // A few slow white dots orbiting your best-scored songs.
                    Canvas(Modifier.size(330.dp)) {
                        val c = Offset(size.width / 2, size.height / 2)
                        for (i in 0 until 7) {
                            val a = orbit * (if (i % 2 == 0) 1f else -0.7f) + i * 0.9f
                            val r = size.minDimension * (0.47f + 0.025f * sin(orbit * 3 + i))
                            val alpha = 0.35f + 0.35f * ((sin(orbit * 2 + i * 1.7f) + 1f) / 2f)
                            drawCircle(
                                Color.White.copy(alpha = alpha),
                                radius = (2.5f + (i % 3)) * density,
                                center = Offset(c.x + r * cos(a), c.y + r * sin(a)),
                            )
                        }
                    }
                }
                TrackArt(
                    track.title,
                    290.dp,
                    corner = 32.dp,
                    art = track.art,
                    modifier = Modifier
                        .offset { IntOffset((swipe * 0.6f).roundToInt(), 0) }
                        .graphicsLayer {
                            val s = if (isPlaying && animations) breathe else 1f
                            scaleX = s
                            scaleY = s
                            rotationZ = swipe * 0.02f
                        }
                        .shadow(40.dp, RoundedCornerShape(32.dp), ambientColor = glowA, spotColor = glowA),
                )
                jumpHint?.let { h ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Ink.copy(alpha = 0.7f))
                            .padding(horizontal = 18.dp, vertical = 8.dp)
                    ) { Text(h, color = TextHi, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                }
            }

            Spacer(Modifier.weight(1f))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    // Title, then the album in brackets (smaller, lighter). If it doesn't fit,
                    // it scrolls past once and then settles with "…".
                    val inAnyList = inLists.isNotEmpty()
                    val albumColor = TextHi.copy(alpha = 0.72f)
                    val heading = remember(track.id, inAnyList, albumColor) {
                        androidx.compose.ui.text.buildAnnotatedString {
                            append(track.title)
                            if (track.albumShown.isNotEmpty()) {
                                pushStyle(
                                    androidx.compose.ui.text.SpanStyle(
                                        fontWeight = FontWeight.Normal,
                                        fontSize = androidx.compose.ui.unit.TextUnit(0.72f, androidx.compose.ui.unit.TextUnitType.Em),
                                        color = albumColor,
                                    )
                                )
                                append("  (${track.albumShown})")
                                pop()
                            }
                            // A small lists icon when the song is in any of your lists; tap it to see which.
                            if (inAnyList) {
                                append(" ")
                                appendInlineContent("lists", "[lists]")
                            }
                        }
                    }
                    var showLists by remember(track.id) { mutableStateOf(false) }
                    val listsIcon = mapOf(
                        "lists" to androidx.compose.foundation.text.InlineTextContent(
                            androidx.compose.ui.text.Placeholder(
                                0.9.em, 0.9.em,
                                androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter,
                            ),
                        ) {
                            Icon(
                                Icons.Rounded.QueueMusic,
                                contentDescription = "In your lists",
                                tint = Mist,
                                modifier = Modifier.fillMaxSize().clickable { showLists = true },
                            )
                        },
                    )
                    var overflows by remember(track.id) { mutableStateOf(false) }
                    var scrolled by remember(track.id) { mutableStateOf(false) }
                    LaunchedEffect(track.id, overflows) {
                        if (overflows && !scrolled) {
                            kotlinx.coroutines.delay(1200L + heading.length * 160L)
                            scrolled = true
                        }
                    }
                    val copyPress = Modifier.pointerInput(track.id) {
                        // Long-press the title to copy it.
                        detectTapGestures(onLongPress = { copyMenu = true })
                    }
                    if (overflows && !scrolled) {
                        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
                        Text(
                            heading,
                            color = TextHi,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            inlineContent = listsIcon,
                            modifier = copyPress.basicMarquee(iterations = 1, initialDelayMillis = 900),
                        )
                    } else {
                        Text(
                            heading,
                            color = TextHi,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = { if (!scrolled && it.hasVisualOverflow) overflows = true },
                            inlineContent = listsIcon,
                            modifier = copyPress,
                        )
                    }
                    DropdownMenu(expanded = showLists, onDismissRequest = { showLists = false }, containerColor = Deep) {
                        Text(
                            "In your lists",
                            color = Mist,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                        inLists.forEach { name ->
                            DropdownMenuItem(text = { Text(playlistText(name), color = TextHi) }, onClick = { showLists = false })
                        }
                    }
                    DropdownMenu(expanded = copyMenu, onDismissRequest = { copyMenu = false }, containerColor = Deep) {
                        DropdownMenuItem(
                            text = { Text("Copy full name", color = TextHi) },
                            onClick = {
                                copyMenu = false
                                clipboard.setText(AnnotatedString(track.title))
                                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Copy custom…", color = TextHi) },
                            onClick = {
                                copyMenu = false
                                copyText = TextFieldValue(track.title, TextRange(0, track.title.length))
                                copyCustom = true
                            },
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(track.underTitle, color = Mist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(contentAlignment = Alignment.Center) {
                    IconButton(onClick = {
                        if (!isFavourite) burst()
                        onFavourite()
                    }) {
                        Icon(
                            if (isFavourite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Favourite",
                            tint = if (isFavourite) Coral else TextHi,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                    if (pop.value < 1f) {
                        val rnd = remember(popSeed) { Random(popSeed) }
                        val drifts = remember(popSeed) { List(5) { rnd.nextFloat() * 2f - 1f } }
                        drifts.forEachIndexed { i, dx ->
                            val p = (pop.value * 1.15f - i * 0.04f).coerceIn(0f, 1f)
                            Icon(
                                Icons.Rounded.Favorite,
                                contentDescription = null,
                                tint = Coral,
                                modifier = Modifier
                                    .offset { IntOffset((dx * 26 * density * p).roundToInt(), (-60 * density * p).roundToInt()) }
                                    .size((10 + i * 2).dp)
                                    .alpha((1f - p).coerceIn(0f, 1f)),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))

            val shape = wave
            if (shape != null) {
                WaveSeek(
                    wave = shape,
                    progress = if (dragging) dragValue else frac,
                    pulse = pulse,
                    onScrub = {
                        dragging = true
                        dragValue = it
                    },
                    onSeek = {
                        onSeek((it * durationMs).toLong())
                        dragValue = it
                        dragging = false
                    },
                )
            } else Slider(
                value = if (dragging) dragValue else frac,
                onValueChange = {
                    dragging = true
                    dragValue = it
                },
                onValueChangeFinished = {
                    onSeek((dragValue * durationMs).toLong())
                    dragging = false
                },
                colors = SliderDefaults.colors(
                    thumbColor = Coral,
                    activeTrackColor = Coral,
                    inactiveTrackColor = Color.White.copy(alpha = 0.15f),
                ),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val shown = if (dragging) (dragValue * durationMs).toLong() else positionMs
                Text(formatTime(shown), color = Mist, style = MaterialTheme.typography.labelMedium)
                Text(formatTime(durationMs), color = Mist, style = MaterialTheme.typography.labelMedium)
            }

            Spacer(Modifier.height(12.dp))

            Box(Modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) {
            if (animations) {
                LiveWaves(waveTime, bassEnv, midsEnv, highsEnv, Modifier.matchParentSize())
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onShuffle) {
                    Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", tint = if (shuffleOn) Coral else Mist)
                }
                IconButton(onClick = onPrev, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = TextHi, modifier = Modifier.size(38.dp))
                }
                // #45: plays in the last 30 days (not counting this one), unless it's already hearted.
                val startedAt = remember(track.id) { System.currentTimeMillis() }
                val replays = remember(track.key, PlayStats.version.intValue, isFavourite) {
                    if (isFavourite) 0 else PlayStats.plays30Before(track.key, startedAt)
                }
                Box(contentAlignment = Alignment.TopEnd) {
                    Box(
                        Modifier
                            .size(78.dp)
                            .shadow(20.dp, CircleShape, ambientColor = Coral, spotColor = Coral)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Coral, Amber)))
                            .clickable(onClick = onToggle),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Ink,
                            modifier = Modifier.size(42.dp),
                        )
                    }
                    if (replays > 0) {
                        Box(
                            Modifier
                                .offset(x = 6.dp, y = (-4).dp)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Amber)
                                .border(2.dp, Ink, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "$replays",
                                color = Ink,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
                IconButton(onClick = onNext, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = TextHi, modifier = Modifier.size(38.dp))
                }
                IconButton(onClick = onRepeat) {
                    Icon(
                        if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = "Repeat",
                        tint = if (repeatMode == Player.REPEAT_MODE_OFF) Mist else Coral,
                    )
                }
            }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .clickable(onClick = onQueue)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("UP NEXT", color = Mist, style = MaterialTheme.typography.labelSmall, letterSpacing = 2.sp)
                Spacer(Modifier.size(12.dp))
                Text(
                    upNext?.title ?: "End of queue",
                    color = TextHi,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(Icons.Rounded.QueueMusic, contentDescription = "Show queue", tint = Mist)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
