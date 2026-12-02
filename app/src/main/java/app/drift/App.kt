package app.drift

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private fun neededPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

private fun hasAudioPermission(context: Context): Boolean {
    val p = if (Build.VERSION.SDK_INT >= 33) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
}

@Composable
fun DriftApp(controller: MediaController?) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("drift", Context.MODE_PRIVATE) }

    var granted by remember { mutableStateOf(hasAudioPermission(context)) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted = hasAudioPermission(context) }
    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(neededPermissions())
    }

    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    LaunchedEffect(granted) {
        if (granted) tracks = withContext(Dispatchers.IO) { Library.scan(context) }
    }
    val byId = remember(tracks) { tracks.associateBy { it.id.toString() } }

    var currentId by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var shuffleOn by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var showNow by remember { mutableStateOf(false) }
    var sortRecent by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var resumeDismissed by remember { mutableStateOf(false) }

    DisposableEffect(controller) {
        val c = controller
        if (c == null) {
            onDispose { }
        } else {
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    currentId = mediaItem?.mediaId
                }

                override fun onShuffleModeEnabledChanged(enabled: Boolean) {
                    shuffleOn = enabled
                }
            }
            c.addListener(listener)
            isPlaying = c.isPlaying
            currentId = c.currentMediaItem?.mediaId
            shuffleOn = c.shuffleModeEnabled
            onDispose { c.removeListener(listener) }
        }
    }

    // Progress ticker; also remembers where you were for "resume".
    LaunchedEffect(controller) {
        val c = controller ?: return@LaunchedEffect
        var tick = 0
        while (true) {
            positionMs = c.currentPosition
            durationMs = c.duration.coerceAtLeast(0L)
            tick++
            if (tick % 10 == 0) {
                val id = c.currentMediaItem?.mediaId
                if (id != null) {
                    prefs.edit().putString("last_id", id).putLong("last_pos", c.currentPosition).apply()
                }
            }
            delay(500)
        }
    }

    val visible = remember(tracks, sortRecent, query) {
        val q = query.trim().lowercase()
        val f = if (q.isEmpty()) tracks else tracks.filter { it.search.contains(q) }
        if (sortRecent) f.sortedByDescending { it.addedSec } else f
    }

    fun playFrom(list: List<Track>, index: Int, startMs: Long = 0L, shuffle: Boolean = false) {
        val c = controller ?: return
        if (list.isEmpty()) return
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(list.map { it.toMediaItem() }, index, startMs)
        c.prepare()
        c.play()
    }

    val lastId = remember { prefs.getString("last_id", null) }
    val resumeTrack = lastId?.let { byId[it] }
    val current = currentId?.let { byId[it] }
    val showResume = !resumeDismissed && current == null && resumeTrack != null && controller != null

    BackHandler(enabled = showNow) { showNow = false }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize()) {
            Header(tracks.size)
            SearchField(query) { query = it }
            Row(
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Pill("Recent", sortRecent) { sortRecent = true }
                Pill("A–Z", !sortRecent) { sortRecent = false }
            }
            Box(Modifier.weight(1f)) {
                when {
                    !granted -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Button(
                            onClick = { launcher.launch(neededPermissions()) },
                            colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
                        ) { Text("Allow access to music") }
                    }
                    tracks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Looking for music…", color = Mist)
                    }
                    else -> TrackList(visible, sortRecent, currentId, isPlaying) { i -> playFrom(visible, i) }
                }
            }
            if (showResume && resumeTrack != null) {
                ResumeBanner(
                    track = resumeTrack,
                    onPlay = {
                        val list = if (visible.any { it.id == resumeTrack.id }) visible else tracks
                        val i = list.indexOfFirst { it.id == resumeTrack.id }.coerceAtLeast(0)
                        playFrom(list, i, prefs.getLong("last_pos", 0L))
                        resumeDismissed = true
                    },
                    onDismiss = { resumeDismissed = true },
                )
            }
            if (current != null) {
                val frac = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f
                MiniPlayer(
                    track = current,
                    isPlaying = isPlaying,
                    progress = frac,
                    onOpen = { showNow = true },
                    onToggle = { controller?.let { if (it.isPlaying) it.pause() else it.play() } },
                    onNext = { controller?.seekToNextMediaItem() },
                )
            }
            Spacer(Modifier.navigationBarsPadding())
        }

        ShuffleFab(
            Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 20.dp, bottom = if (current != null || showResume) 100.dp else 24.dp)
        ) {
            if (visible.isNotEmpty()) playFrom(visible, visible.indices.random(), shuffle = true)
        }

        AnimatedVisibility(
            visible = showNow && current != null,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            if (current != null) {
                NowPlaying(
                    track = current,
                    isPlaying = isPlaying,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    shuffleOn = shuffleOn,
                    onClose = { showNow = false },
                    onToggle = { controller?.let { if (it.isPlaying) it.pause() else it.play() } },
                    onPrev = { controller?.seekToPreviousMediaItem() },
                    onNext = { controller?.seekToNextMediaItem() },
                    onSeek = { controller?.seekTo(it) },
                    onShuffle = { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } },
                )
            }
        }
    }
}

@OptIn(ExperimentalTextApi::class)
@Composable
private fun Header(count: Int) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            "drift",
            style = TextStyle(
                brush = Brush.linearGradient(listOf(Coral, Amber, Foam)),
                fontSize = 42.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-1.5).sp,
            ),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            "$count tracks",
            color = Mist,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(bottom = 9.dp),
        )
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text("Search your music", color = Mist) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Mist) },
        shape = RoundedCornerShape(16.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Deep,
            unfocusedContainerColor = Deep,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            cursorColor = Coral,
            focusedTextColor = TextHi,
            unfocusedTextColor = TextHi,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun Pill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Coral.copy(alpha = 0.18f) else Deep)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp)
    ) {
        Text(
            label,
            color = if (selected) Coral else Mist,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        )
    }
}

@Composable
private fun TrackList(
    list: List<Track>,
    grouped: Boolean,
    currentId: String?,
    isPlaying: Boolean,
    onPlay: (Int) -> Unit,
) {
    val nowSec = remember { System.currentTimeMillis() / 1000 }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        var lastBucket: String? = null
        list.forEachIndexed { i, t ->
            if (grouped) {
                val b = bucketFor(t.addedSec, nowSec)
                if (b != lastBucket) {
                    lastBucket = b
                    item(key = "h_$b") { SectionHeader(b) }
                }
            }
            item(key = t.id) {
                TrackRow(t, t.id.toString() == currentId, isPlaying) { onPlay(i) }
            }
        }
    }
}

@Composable
private fun SectionHeader(label: String) {
    Text(
        label,
        color = Coral,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp),
    )
}

@Composable
private fun TrackRow(t: Track, current: Boolean, isPlaying: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (current) Coral.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArt(t.title, 48.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.title,
                color = if (current) Coral else TextHi,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                t.subtitle,
                color = Mist,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        if (current) {
            Equalizer(Coral, isPlaying)
        } else {
            Text(formatTime(t.durationMs), color = Mist, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun ResumeBanner(track: Track, onPlay: () -> Unit, onDismiss: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Deep)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArt(track.title, 40.dp, corner = 10.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Pick up where you left off", color = Mist, style = MaterialTheme.typography.labelMedium)
            Text(track.title, color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onDismiss) { Text("Later", color = Mist) }
        TextButton(onClick = onPlay) { Text("PLAY", color = Coral, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun MiniPlayer(
    track: Track,
    isPlaying: Boolean,
    progress: Float,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Deep)
            .clickable(onClick = onOpen)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArt(track.title, 44.dp, corner = 10.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    color = TextHi,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track.subtitle,
                    color = Mist,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onToggle) {
                Icon(
                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = TextHi,
                    modifier = Modifier.size(30.dp),
                )
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = TextHi)
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(Color.White.copy(alpha = 0.07f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(Coral, Amber)))
            )
        }
    }
}

@Composable
private fun ShuffleFab(modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .size(64.dp)
            .shadow(18.dp, CircleShape, ambientColor = Coral, spotColor = Coral)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Coral, Amber)))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", tint = Ink, modifier = Modifier.size(30.dp))
    }
}
