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
import androidx.compose.runtime.Stable
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random


/** "/Nintendo//OST/" with any emoji drawn larger. */
internal fun playlistText(label: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < label.length) {
        val cp = label.codePointAt(i)
        val n = Character.charCount(cp)
        val s = label.substring(i, i + n)
        if (isEmoji(cp)) withStyle(SpanStyle(fontSize = 18.sp)) { append(s) } else append(s)
        i += n
    }
}

/** Now Playing: gathers the [PlayerState] and [PlayerActions], then draws the skin's layout. */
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
    // #45: plays in the last 30 days (not counting this one), unless it's already hearted.
    val startedAt = remember(track.id) { System.currentTimeMillis() }
    val replays = remember(track.key, PlayStats.version.intValue, isFavourite) {
        if (isFavourite) 0 else PlayStats.plays30Before(track.key, startedAt)
    }
    val state = PlayerState(
        track = track, isPlaying = isPlaying, positionMs = positionMs, durationMs = durationMs,
        shuffleOn = shuffleOn, repeatMode = repeatMode, isFavourite = isFavourite, upNext = upNext,
        listener = listener, source = source, inLists = inLists, sparkle = sparkle, replays = replays,
    )
    val actions = remember(
        onClose, onToggle, onPrev, onNext, onPrevTrack, onSeek, onSeekBy,
        onShuffle, onRepeat, onFavourite, onAddToPlaylist, onQueue, onInfo,
    ) {
        PlayerActions(
            close = onClose, toggle = onToggle, prev = onPrev, next = onNext, prevTrack = onPrevTrack,
            seek = onSeek, seekBy = onSeekBy, shuffle = onShuffle, repeat = onRepeat,
            favourite = onFavourite, addToPlaylist = onAddToPlaylist, queue = onQueue, info = onInfo,
        )
    }
    val motion = rememberMotion(context, track, upNext, isPlaying, animations)
    // The skin picks a layout (#24); all of them offer every control in PlayerActions.
    when (LocalSkin.current.layout) {
        PlayerLayout.Drift -> DriftLayout(state, actions, motion)
        PlayerLayout.Tape -> TapeLayout(state, actions, motion)
        PlayerLayout.Glass -> GlassLayout(state, actions, motion)
        PlayerLayout.Orbit -> OrbitLayout(state, actions, motion)
        PlayerLayout.Brutal -> BrutalLayout(state, actions, motion)
    }
}

/**
 * Drift's own Now Playing layout, built from slots: header, cover, title, seek, transport, Up Next.
 * Other layouts arrange (or redraw) the same slots and must offer every [PlayerActions] control.
 */
@Composable
fun DriftLayout(state: PlayerState, actions: PlayerActions, motion: Motion) {
    val decor = LocalSkin.current.decor
    val accents = BandColors
    val tr = rememberInfiniteTransition(label = "cover")
    val orbit = tr.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing)),
        label = "orbit",
    )
    val breathe = tr.animateFloat(
        initialValue = 0.98f,
        targetValue = 1.02f,
        animationSpec = infiniteRepeatable(tween(4000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "breathe",
    )
    // Fun days (#59): a 2–3 second moment when the song reaches its time, and a few all-day touches.
    val fest = LocalFestival.current
    val hit = if (state.isPlaying || androidx.compose.ui.platform.LocalInspectionMode.current) Moments.at(fest, state.positionMs) else null
    val moment = hit?.second
    val momentKey = hit?.let { "${state.track.id}-${it.first}" }
    val seekFun = when {
        fest == Festival.Mar10 -> SeekFun(dancer = "⭐", walker = (moment as? Moment.Walk)?.emoji, key = momentKey)
        fest == Festival.MayFourth -> SeekFun(neon = Color(0xFF4FC3FF))
        else -> null
    }
    SkinStage(state, motion) { glowA ->
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            NowHeader(state, actions)
            Spacer(Modifier.weight(1f))
            NowCover(state, actions, motion, glowA, orbit, breathe, decor, accents)
            Spacer(Modifier.weight(1f))
            NowTitle(state, actions, motion)
            Spacer(Modifier.height(24.dp))
            NowSeek(state, actions, motion, seekFun)
            Spacer(Modifier.height(12.dp))
            NowTransport(state, actions, motion, decor, accents, burst = (moment as? Moment.Burst)?.symbol, burstKey = momentKey)
            Spacer(Modifier.height(8.dp))
            NowUpNext(state, actions)
            Spacer(Modifier.height(8.dp))
        }
        (moment as? Moment.Banner)?.let { b -> MomentBanner(b.text, momentKey ?: "") }
    }
}

/**
 * What every layout stands on: the skin's background (colour, gradient), the breathing glow,
 * pictures and shapes, all behind [content]. [content] gets the glow colour (for the cover's shadow).
 */
@Composable
fun SkinStage(state: PlayerState, motion: Motion, content: @Composable BoxScope.(glow: Color) -> Unit) {
    val decor = LocalSkin.current.decor
    val pictures = LocalSkin.current.pictures
    val art = LocalSkinArt.current
    val backdrop = decor.backdrop
    val h = hueFor(state.track.title)
    val glowA = when (backdrop.glow) {
        Glow.Fixed -> backdrop.glowColors.getOrNull(0) ?: Coral
        else -> Color.hsv(h, 0.6f, 0.8f)
    }
    val glowB = when (backdrop.glow) {
        Glow.Fixed -> backdrop.glowColors.getOrNull(1) ?: Foam
        else -> Color.hsv((h + 60f) % 360f, 0.7f, 0.6f)
    }
    val accents = BandColors

    // Slowly drifting colour glow behind everything.
    val tr = rememberInfiniteTransition(label = "bg")
    val t by tr.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse),
        label = "drift",
    )

    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (backdrop.gradient.size >= 2) Modifier.background(Brush.verticalGradient(backdrop.gradient))
                else Modifier.background(backdrop.gradient.firstOrNull() ?: Ink)
            )
            .drawBehind {
                if (backdrop.glow == Glow.Off) return@drawBehind
                val p = motion.pulse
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
        if (!pictures.isEmpty && art.isNotEmpty()) {
            // Skin pictures (#24): background, top, bottom, corners. Behind every control.
            val bg = Ink
            Canvas(Modifier.matchParentSize()) { drawScreenPictures(pictures, art, bg) }
        }
        if (decor.hasBackLayer) {
            // Skin shapes: particles, hangings, corner clusters (#24). Behind every control.
            Canvas(Modifier.matchParentSize()) { drawBackLayer(decor, accents, decorClock(decor, motion)) }
        }
        content(glowA)
    }
}

/** Close, who's listening and the list that's playing, Cast, add to a list. */
@Composable
fun NowHeader(state: PlayerState, actions: PlayerActions) {
    val listener = state.listener
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = actions.close) {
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
                if (state.source != null) playlistText("Drifting in “${state.source}”") else AnnotatedString("Now drifting"),
                color = Mist,
                style = MaterialTheme.typography.labelMedium,
                letterSpacing = 1.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CastButton()
        IconButton(onClick = actions.addToPlaylist) {
            Icon(Icons.Rounded.PlaylistAdd, contentDescription = "Add to playlist", tint = TextHi)
        }
    }
}

/**
 * The cover: swipe left for next, right for the previous song; double-tap +10 s, triple-tap +30 s,
 * long-press for the song's information. Breathes while playing; best songs get orbiting sparkles.
 */
@Composable
fun NowCover(
    state: PlayerState,
    actions: PlayerActions,
    motion: Motion,
    glow: Color,
    orbitState: State<Float>,
    breatheState: State<Float>,
    decor: Decor = Decor(),
    accents: List<Color> = emptyList(),
) {
    val track = state.track
    val animations = motion.on
    val isPlaying = state.isPlaying
    val orbit by orbitState
    val breathe by breatheState
    val touch = rememberCoverTouch()
    Box(
        Modifier
            .size(330.dp)
            .coverGestures(track, actions, touch),
        contentAlignment = Alignment.Center,
    ) {
        decor.frame?.let { f ->
            Canvas(Modifier.size(330.dp)) { drawFrame(f, accents, decorClock(decor, motion), half = 145.dp.toPx()) }
        }
        val art = LocalSkinArt.current
        LocalSkin.current.pictures[PictureSlot.Frame]?.let { pic ->
            if (pic.file in art) Canvas(Modifier.size(330.dp)) { drawCentredPicture(pic, art, across = 290.dp.toPx() * pic.scale) }
        }
        if (state.sparkle && animations) {
            // A few slow white dots orbiting your best-scored songs.
            val dot = Veil
            Canvas(Modifier.size(330.dp)) {
                val c = Offset(size.width / 2, size.height / 2)
                for (i in 0 until 7) {
                    val a = orbit * (if (i % 2 == 0) 1f else -0.7f) + i * 0.9f
                    val r = size.minDimension * (0.47f + 0.025f * sin(orbit * 3 + i))
                    val alpha = 0.35f + 0.35f * ((sin(orbit * 2 + i * 1.7f) + 1f) / 2f)
                    drawCircle(
                        dot.copy(alpha = alpha),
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
                .offset { IntOffset((touch.swipe * 0.6f).roundToInt(), 0) }
                .graphicsLayer {
                    val s = if (isPlaying && animations) breathe else 1f
                    scaleX = s
                    scaleY = s
                    rotationZ = touch.swipe * 0.02f
                }
                .shadow(40.dp, RoundedCornerShape(32.dp), ambientColor = glow, spotColor = glow),
        )
        JumpHint(touch)
    }
}

/** What the cover is doing under a finger: how far it's been swiped, and a "+10 s" hint. */
@Stable
class CoverTouch internal constructor(internal val scope: kotlinx.coroutines.CoroutineScope) {
    var swipe by mutableFloatStateOf(0f)
    var hint by mutableStateOf<String?>(null)
    internal var taps = 0
    internal var tapJob: kotlinx.coroutines.Job? = null
}

@Composable
fun rememberCoverTouch(): CoverTouch {
    val scope = rememberCoroutineScope()
    return remember(scope) { CoverTouch(scope) }
}

/**
 * The cover's gestures, the same in every layout: swipe left for next, right for the previous
 * song; double-tap +10 s, triple-tap +30 s; long-press for the song's information.
 */
fun Modifier.coverGestures(track: Track, actions: PlayerActions, touch: CoverTouch): Modifier = this
    .pointerInput(track.id) {
        detectTapGestures(
            onTap = {
                touch.taps++
                touch.tapJob?.cancel()
                touch.tapJob = touch.scope.launch {
                    kotlinx.coroutines.delay(300)
                    val n = touch.taps
                    touch.taps = 0
                    val by = when {
                        n >= 3 -> 30_000L
                        n == 2 -> 10_000L
                        else -> 0L
                    }
                    if (by > 0) {
                        actions.seekBy(by)
                        touch.hint = "+${by / 1000} s"
                        kotlinx.coroutines.delay(700)
                        touch.hint = null
                    }
                }
            },
            onLongPress = { actions.info() },
        )
    }
    .pointerInput(Unit) {
        detectHorizontalDragGestures(
            onDragEnd = {
                when {
                    touch.swipe < -110f -> actions.next()
                    touch.swipe > 110f -> actions.prevTrack()
                }
                touch.swipe = 0f
            },
            onDragCancel = { touch.swipe = 0f },
        ) { change, dx ->
            change.consume()
            touch.swipe += dx
        }
    }

/** The "+10 s" bubble after a double tap on the cover. */
@Composable
fun JumpHint(touch: CoverTouch) {
    touch.hint?.let { h ->
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(Ink.copy(alpha = 0.7f))
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) { Text(h, color = TextHi, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
    }
}

/**
 * Title (album in brackets, smaller and lighter; scrolls past once if it doesn't fit, then "…"),
 * a lists icon when the song is in any of your lists, the folder underneath, and the heart.
 * Long-press the title to copy it.
 */
@Composable
fun NowTitle(state: PlayerState, actions: PlayerActions, motion: Motion) {
    val track = state.track
    val inLists = state.inLists
    val isFavourite = state.isFavourite
    val animations = motion.on
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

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

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            val inAnyList = inLists.isNotEmpty()
            val albumColor = TextHi.copy(alpha = 0.72f)
            val title = shownTitle(track.title)
            val heading = remember(track.id, inAnyList, albumColor, title) {
                androidx.compose.ui.text.buildAnnotatedString {
                    append(title)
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
                actions.favourite()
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
}

/** The song's shape as a dotted seek bar (a plain slider until it's measured), and the times. */
@Composable
fun NowSeek(state: PlayerState, actions: PlayerActions, motion: Motion, fun_: SeekFun? = null) {
    val durationMs = state.durationMs
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val frac = if (durationMs > 0) (state.positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val shape = motion.wave
    @Composable
    fun Bar() {
        if (shape != null) {
            WaveSeek(
                wave = shape,
                progress = if (dragging) dragValue else frac,
                pulse = motion.pulse,
                onScrub = {
                    dragging = true
                    dragValue = it
                },
                onSeek = {
                    actions.seek((it * durationMs).toLong())
                    dragValue = it
                    dragging = false
                },
                tint = fun_?.neon,
            )
        } else Slider(
            value = if (dragging) dragValue else frac,
            onValueChange = {
                dragging = true
                dragValue = it
            },
            onValueChangeFinished = {
                actions.seek((dragValue * durationMs).toLong())
                dragging = false
            },
            colors = SliderDefaults.colors(
                thumbColor = fun_?.neon ?: Coral,
                activeTrackColor = fun_?.neon ?: Coral,
                inactiveTrackColor = Veil.copy(alpha = 0.15f),
            ),
        )
    }
    if (fun_ != null) {
        // A fun day's touches on the seek bar: a ⭐ dancing at the playhead, a 🍄 walking, a neon beam.
        Box(Modifier.fillMaxWidth()) {
            Bar()
            SeekFunLayer(fun_, if (dragging) dragValue else frac, motion, Modifier.matchParentSize())
        }
    } else Bar()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val shown = if (dragging) (dragValue * durationMs).toLong() else state.positionMs
        Text(formatTime(shown), color = Mist, style = MaterialTheme.typography.labelMedium)
        Text(formatTime(durationMs), color = Mist, style = MaterialTheme.typography.labelMedium)
    }
}

/** Shuffle, previous, play/pause (with the replay count), next, repeat, over the live waves. */
@Composable
fun NowTransport(
    state: PlayerState,
    actions: PlayerActions,
    motion: Motion,
    decor: Decor = Decor(),
    accents: List<Color> = emptyList(),
    burst: String? = null,
    burstKey: String? = null,
) {
    Box(Modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) {
        if (motion.on) {
            LiveWaves(motion.time, motion.bass, motion.mids, motion.highs, Modifier.matchParentSize())
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = actions.shuffle) {
                Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", tint = if (state.shuffleOn) Coral else Mist)
            }
            IconButton(onClick = actions.prev, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = TextHi, modifier = Modifier.size(38.dp))
            }
            Box(contentAlignment = Alignment.TopEnd) {
                PlayDecor(78.dp, motion, decor, accents)
                Box(
                    Modifier
                        .size(78.dp)
                        .shadow(20.dp, CircleShape, ambientColor = Coral, spotColor = Coral)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(Coral, Amber)))
                        .clickable(onClick = actions.toggle),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        tint = Ink,
                        modifier = Modifier.size(42.dp),
                    )
                }
                if (burst != null && burstKey != null) {
                    Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) { SymbolBurst(burst, burstKey) }
                }
                if (state.replays > 0) {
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
                            "${state.replays}",
                            color = Ink,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            IconButton(onClick = actions.next, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = TextHi, modifier = Modifier.size(38.dp))
            }
            IconButton(onClick = actions.repeat) {
                Icon(
                    if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = "Repeat",
                    tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) Mist else Coral,
                )
            }
        }
    }
}

/** What plays next; tap for the queue. */
@Composable
fun NowUpNext(state: PlayerState, actions: PlayerActions) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Veil.copy(alpha = 0.06f))
            .clickable(onClick = actions.queue)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("UP NEXT", color = Mist, style = MaterialTheme.typography.labelSmall, letterSpacing = 2.sp)
        Spacer(Modifier.size(12.dp))
        Text(
            state.upNext?.title?.let { shownTitle(it) } ?: "End of queue",
            color = TextHi,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(Icons.Rounded.QueueMusic, contentDescription = "Show queue", tint = Mist)
    }
}

/** The decorations' clock: the music's time and loudness, scaled by the skin's motion level. */
internal fun decorClock(decor: Decor, motion: Motion): DecorClock {
    val f = decor.motion.factor
    val react = if (f > 0f) 1f else 0f
    return DecorClock(time = motion.time * f, pulse = motion.pulse * react, bass = motion.bass * react)
}

/** The skin's centrepiece picture and halo of shapes around a play button [across] wide. */
@Composable
fun PlayDecor(across: androidx.compose.ui.unit.Dp, motion: Motion, decor: Decor, accents: List<Color>) {
    val art = LocalSkinArt.current
    LocalSkin.current.pictures[PictureSlot.Centrepiece]?.let { pic ->
        if (pic.file in art) Canvas(Modifier.size(across)) { drawCentredPicture(pic, art, across = size.minDimension * pic.scale) }
    }
    decor.halo?.let { halo ->
        Canvas(Modifier.size(across)) { drawHalo(halo, accents, decorClock(decor, motion), radius = size.minDimension / 2) }
    }
}

// ---------- fun days (#59) ----------

/** The fun day whose look is showing (provided at the top of the app), for moments and touches. */
val LocalFestival = androidx.compose.runtime.staticCompositionLocalOf<Festival?> { null }
/** For screenshots: draw moments at this point of their animation (0 to 1) instead of animating. */
val LocalMomentFrame = androidx.compose.runtime.staticCompositionLocalOf<Float?> { null }
/** Talk Like a Pirate Day is on for this listener. */
val LocalPirate = androidx.compose.runtime.staticCompositionLocalOf { false }

/** A song title as shown on screen: on Talk Like a Pirate Day, its r's roll. */
@Composable
fun shownTitle(title: String): String = if (LocalPirate.current) Seasonal.pirate(title) else title

/** All-day and moment touches for the seek bar. */
class SeekFun(val dancer: String? = null, val walker: String? = null, val neon: Color? = null, val key: String? = null)

@Composable
private fun SeekFunLayer(f: SeekFun, progress: Float, motion: Motion, modifier: Modifier) {
    val walk = remember(f.key) { Animatable(0f) }
    LaunchedEffect(f.key) {
        if (f.walker != null && f.key != null) walk.animateTo(1f, tween(Moments.LENGTH_MS.toInt(), easing = LinearEasing))
    }
    val frame = LocalMomentFrame.current
    Canvas(modifier) {
        val px = progress * size.width
        f.dancer?.let { e ->
            // Bounces on top of the waveform at the playhead, with the beat.
            EmojiSprites.get(e)?.let { img ->
                val s = 18.dp.toPx()
                val hop = (6f + 12f * motion.pulse) * density + kotlin.math.abs(sin(motion.time * 5f)) * 4f * density
                drawImage(img, dstOffset = IntOffset((px - s / 2).roundToInt(), (-s / 2 - hop).roundToInt()), dstSize = IntSize(s.roundToInt(), s.roundToInt()))
            }
        }
        val w = f.walker
        val wp = frame ?: walk.value
        if (w != null && f.key != null && wp < 1f) {
            // Pops out at the playhead, then walks along the bar with a little waddle.
            EmojiSprites.get(w)?.let { img ->
                val p = wp
                val s = 22.dp.toPx() * (if (p < 0.1f) p / 0.1f else 1f)
                val x = (px + p * size.width * 0.35f).coerceAtMost(size.width - s / 2)
                val bob = kotlin.math.abs(sin(p * 28f)) * 3f * density
                drawImage(img, dstOffset = IntOffset((x - s / 2).roundToInt(), (-s - bob).roundToInt()), dstSize = IntSize(s.roundToInt().coerceAtLeast(1), s.roundToInt().coerceAtLeast(1)))
            }
        }
    }
}

/** A glowing symbol (π, e, τ…) that swells out of the play button and fades, in about 2 seconds. */
@Composable
fun SymbolBurst(symbol: String, key: String) {
    val p = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { p.animateTo(1f, tween(2200, easing = FastOutSlowInEasing)) }
    val frame = LocalMomentFrame.current
    if ((frame ?: p.value) >= 1f) return
    // A bright core with a warm glow, so it shows over the play button too.
    val glow = Amber
    Text(
        symbol,
        color = TextHi,
        fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.displaySmall.copy(
            shadow = androidx.compose.ui.graphics.Shadow(glow, blurRadius = 36f),
        ),
        modifier = Modifier.graphicsLayer {
            val v = frame ?: p.value
            val s = 0.8f + 1.4f * v
            scaleX = s
            scaleY = s
            translationY = -(30.dp.toPx() + 70.dp.toPx() * v)
            alpha = if (v < 0.15f) v / 0.15f else 1f - (v - 0.15f) / 0.85f
        },
    )
}

/** A few words fading in and out at the top ("Don't Panic"). */
@Composable
private fun BoxScope.MomentBanner(text: String, key: String) {
    val p = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { p.animateTo(1f, tween(Moments.LENGTH_MS.toInt(), easing = LinearEasing)) }
    val frame = LocalMomentFrame.current
    if ((frame ?: p.value) >= 1f) return
    Text(
        text,
        color = Amber,
        fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.headlineMedium.copy(
            shadow = androidx.compose.ui.graphics.Shadow(Amber.copy(alpha = 0.6f), blurRadius = 24f),
        ),
        modifier = Modifier
            .align(Alignment.TopCenter)
            .statusBarsPadding()
            .padding(top = 64.dp)
            .graphicsLayer {
                val v = frame ?: p.value
                alpha = when {
                    v < 0.15f -> v / 0.15f
                    v > 0.8f -> (1f - v) / 0.2f
                    else -> 1f
                }
            },
    )
}
