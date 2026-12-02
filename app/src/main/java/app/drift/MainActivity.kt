package app.drift

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val controllerState = mutableStateOf<MediaController?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    DriftApp(controllerState.value)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            try {
                controllerState.value = future.get()
            } catch (e: Exception) {
                controllerState.value = null
            }
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controllerState.value = null
        super.onStop()
    }
}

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

    var nowTitle by remember { mutableStateOf("") }
    var isPlaying by remember { mutableStateOf(false) }
    DisposableEffect(controller) {
        val c = controller
        if (c == null) {
            onDispose { }
        } else {
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                    nowTitle = mediaMetadata.title?.toString() ?: ""
                }
            }
            c.addListener(listener)
            isPlaying = c.isPlaying
            nowTitle = c.mediaMetadata.title?.toString() ?: ""
            onDispose { c.removeListener(listener) }
        }
    }

    fun playFrom(index: Int, shuffle: Boolean) {
        val c = controller ?: return
        val items = tracks.map { t ->
            MediaItem.Builder()
                .setMediaId(t.id.toString())
                .setUri(t.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).build()
                )
                .build()
        }
        c.shuffleModeEnabled = shuffle
        c.setMediaItems(items, index, 0L)
        c.prepare()
        c.play()
    }

    Scaffold(
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = nowTitle.ifEmpty { "Nothing playing" },
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = { controller?.seekToPreviousMediaItem() }) { Text("Prev") }
                    Button(onClick = {
                        controller?.let { if (it.isPlaying) it.pause() else it.play() }
                    }) { Text(if (isPlaying) "Pause" else "Play") }
                    TextButton(onClick = { controller?.seekToNextMediaItem() }) { Text("Next") }
                }
            }
        }
    ) { inner ->
        Column(Modifier.padding(inner)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("drift", style = MaterialTheme.typography.headlineMedium)
                Button(
                    enabled = tracks.isNotEmpty() && controller != null,
                    onClick = { playFrom((tracks.indices).random(), shuffle = true) },
                ) { Text("Shuffle all") }
            }
            when {
                !granted -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Button(onClick = { launcher.launch(neededPermissions()) }) {
                        Text("Allow access to music")
                    }
                }
                tracks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No music found")
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { playFrom(i, shuffle = false) }
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                t.artist,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
