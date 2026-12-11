package app.drift

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

// FragmentActivity so the Cast button can show its device list.
class MainActivity : FragmentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val controllerState = mutableStateOf<MediaController?>(null)
    private var pending: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Backup.checkFresh(this) // before anything creates Drift's files
        LastQueue.init(this)
        SkinStore.init(this) // each listener's skin (#24); a broken one falls back to Drift's look
        if (savedInstanceState == null) SkinStore.welcome(this) // "Welcome back" on a fresh start (#70)
        Timers.schedule(this) // shows and re-arms any wake-up
        Features.load(this)
        // Music servers (#56): refresh song lists (daily, Wi-Fi) and the offline ♥ copies, in the background.
        val app = applicationContext
        Thread { runCatching { Remote.autoRefresh(app) } }.start()
        if (savedInstanceState == null) pending = viewUri(intent)
        setContent {
            val shownSkin = SkinStore.shown()
            // Light skins get dark status-bar and navigation icons (#24).
            val view = androidx.compose.ui.platform.LocalView.current
            androidx.compose.runtime.SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = shownSkin.isLight
                    isAppearanceLightNavigationBars = shownSkin.isLight
                }
            }
            DriftTheme(shownSkin, SkinStore.shownArt()) {
              androidx.compose.runtime.CompositionLocalProvider(
                LocalFestival provides SkinStore.liveFestival(),
                LocalPirate provides SkinStore.pirate(),
              ) {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                    DriftApp(controllerState.value)
                    SkinHost()
                }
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
                playPending()
            } catch (e: Exception) {
                controllerState.value = null
            }
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewUri(intent)?.let {
            pending = it
            playPending()
        }
    }

    private fun viewUri(i: Intent?): Uri? = if (i?.action == Intent.ACTION_VIEW) i.data else null

    /** Plays a file opened from another app on its own. It doesn't touch your library or what Drift learns. */
    private fun playPending() {
        val c = controllerState.value ?: return
        val uri = pending ?: return
        pending = null
        val name = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment ?: "Opened file"
        val item = MediaItem.Builder()
            .setMediaId("uri:$uri")
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(Names.clean(name))
                    .setArtist("Opened file")
                    .build()
            )
            .build()
        c.setMediaItem(item)
        c.prepare()
        c.play()
    }

    override fun onStop() {
        SkinStore.guard(this, on = false) // stopping normally: the skin on screen was fine
        // Once a day, refresh the automatic backup in Download/Drift (survives an uninstall).
        val app = applicationContext
        Thread { Backup.autoBackup(app) }.start()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controllerState.value = null
        super.onStop()
    }
}
