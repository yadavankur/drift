package app.drift

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Home-screen widgets (#68): Now Playing (resizable: small, wide, big) and a one-tap Shuffle
 * (everything, or a list you pick). Built with Glance, so on Android 12+ (Pixel) they get the
 * system's rounded corners, resize smoothly, and show a preview in the widget picker.
 *
 * The playback service writes a small snapshot (what's playing) and asks the widgets to redraw.
 * Taps go back to the service through a MediaController, the same way the app and car do, so a
 * skip from the widget teaches the shuffle like any other skip.
 */
object Widgets {
    data class Snap(
        val active: Boolean,
        val title: String,
        val sub: String,
        val playing: Boolean,
        val fav: Boolean,
        val art: String,
        val listener: String,
    )

    private const val PREFS = "widget"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pending: Job? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun read(context: Context): Snap {
        val p = prefs(context)
        return Snap(
            p.getBoolean("active", false), p.getString("title", null).orEmpty(), p.getString("sub", null).orEmpty(),
            p.getBoolean("playing", false), p.getBoolean("fav", false), p.getString("art", null).orEmpty(),
            p.getString("listener", null).orEmpty(),
        )
    }

    /** Saves what's playing and redraws the Now Playing widgets (once, after changes settle). */
    fun publish(context: Context, s: Snap) {
        val app = context.applicationContext
        if (s == read(app)) return
        prefs(app).edit()
            .putBoolean("active", s.active).putString("title", s.title).putString("sub", s.sub)
            .putBoolean("playing", s.playing).putBoolean("fav", s.fav).putString("art", s.art)
            .putString("listener", s.listener)
            .apply()
        pending?.cancel()
        pending = scope.launch {
            delay(300)
            runCatching { NowPlayingWidget().updateAll(app) }
        }
    }

    /** Redraws the Shuffle widgets (a skin or list name changed). */
    fun refreshShuffle(context: Context) {
        val app = context.applicationContext
        scope.launch { runCatching { ShuffleWidget().updateAll(app) } }
    }

    // ---------- Shuffle widget choices ----------

    fun listFor(context: Context, appWidgetId: Int): Pair<String, String> {
        val p = prefs(context)
        return (p.getString("list_$appWidgetId", null) ?: "shuffle:all") to (p.getString("name_$appWidgetId", null) ?: "Shuffle")
    }

    fun setList(context: Context, appWidgetId: Int, id: String, name: String) {
        prefs(context).edit().putString("list_$appWidgetId", id).putString("name_$appWidgetId", name).apply()
    }

    fun forget(context: Context, ids: IntArray) {
        val e = prefs(context).edit()
        ids.forEach { e.remove("list_$it").remove("name_$it") }
        e.apply()
    }

    // ---------- Look ----------

    data class Look(val ink: Color, val deep: Color, val accent: Color, val text: Color, val mist: Color)

    /** The listener's skin colours (Drift's own look if anything is off). */
    fun look(context: Context): Look = runCatching {
        SkinStore.init(context)
        val c = SkinStore.current.value.colors
        Look(c.background, c.surface, c.accent, c.textHi, c.textLo)
    }.getOrElse {
        val c = Skin.Base.colors
        Look(c.background, c.surface, c.accent, c.textHi, c.textLo)
    }

    /** The cover, small enough for a widget; only Drift's own art provider is read. */
    fun art(context: Context, uri: String): Bitmap? {
        if (uri.isBlank()) return null
        val u = Uri.parse(uri)
        if (u.scheme != "content" || u.authority != ArtProvider.AUTHORITY) return null
        return runCatching {
            val bytes = context.contentResolver.openInputStream(u)?.use { it.readBytes() } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 300 && bounds.outHeight / (sample * 2) >= 300) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
    }

    // ---------- Talking to the player ----------

    /** Connects to Drift's player, does [block] on the main thread, then lets go. */
    suspend fun withPlayer(context: Context, block: (MediaController) -> Unit): Unit = withContext(Dispatchers.Main) {
        val app = context.applicationContext
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        val controller = suspendCancellableCoroutine<MediaController?> { cont ->
            future.addListener({ cont.resume(runCatching { future.get() }.getOrNull()) }, ContextCompat.getMainExecutor(app))
            cont.invokeOnCancellation { future.cancel(true) }
        } ?: return@withContext
        try {
            block(controller)
            delay(800) // let the commands arrive before hanging up
        } finally {
            controller.release()
        }
    }

    /** Play or pause; with nothing loaded, carry on with the saved queue. */
    fun toggle(c: MediaController) {
        when {
            c.isPlaying -> c.pause()
            c.mediaItemCount == 0 -> c.sendCustomCommand(SessionCommand("drift.RESUME", Bundle.EMPTY), Bundle.EMPTY)
            else -> {
                if (c.playbackState == androidx.media3.common.Player.STATE_IDLE) c.prepare()
                c.play()
            }
        }
    }

    /** Plays a car id such as "shuffle:all" or "shuffle:pl:<id>" (the service turns it into songs). */
    fun shuffle(c: MediaController, id: String) {
        c.setMediaItem(MediaItem.Builder().setMediaId(id).build())
        c.prepare()
        c.play()
    }

    fun radius(): GlanceModifier =
        if (Build.VERSION.SDK_INT >= 31) GlanceModifier.cornerRadius(android.R.dimen.system_app_widget_background_radius)
        else GlanceModifier.cornerRadius(24.dp)
}

// ---------- Actions ----------

class WidgetToggle : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        Widgets.withPlayer(context) { Widgets.toggle(it) }
}

class WidgetNext : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        Widgets.withPlayer(context) { it.seekToNext() }
}

class WidgetPrev : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        Widgets.withPlayer(context) { it.seekToPrevious() }
}

class WidgetFav : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) =
        Widgets.withPlayer(context) { it.sendCustomCommand(SessionCommand("drift.FAV", Bundle.EMPTY), Bundle.EMPTY) }
}

class WidgetShuffle : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[LIST]?.takeIf { it.startsWith("shuffle:") } ?: "shuffle:all"
        Widgets.withPlayer(context) { Widgets.shuffle(it, id) }
    }

    companion object { val LIST = ActionParameters.Key<String>("list") }
}

// ---------- Now Playing ----------

class NowPlayingWidget : GlanceAppWidget() {
    companion object {
        private val SMALL = DpSize(110.dp, 48.dp)
        private val WIDE = DpSize(250.dp, 48.dp)
        private val BIG = DpSize(250.dp, 110.dp)
    }

    override val sizeMode = SizeMode.Responsive(setOf(SMALL, WIDE, BIG))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = Widgets.read(context)
        val look = Widgets.look(context)
        val cover = withContext(Dispatchers.IO) { Widgets.art(context, snap.art) }
        provideContent { NowPlaying(snap, look, cover) }
    }
}

@androidx.compose.runtime.Composable
private fun IconTap(res: Int, label: String, tint: Color, size: Int, onTap: androidx.glance.action.Action) {
    Box(GlanceModifier.size((size + 12).dp).clickable(onTap), contentAlignment = Alignment.Center) {
        Image(ImageProvider(res), contentDescription = label, colorFilter = ColorFilter.tint(ColorProvider(tint)),
            modifier = GlanceModifier.size(size.dp))
    }
}

@androidx.compose.runtime.Composable
private fun PlayButton(s: Widgets.Snap, look: Widgets.Look, size: Int) {
    Box(
        GlanceModifier.size(size.dp).cornerRadius((size / 2).dp).background(ColorProvider(look.accent))
            .clickable(actionRunCallback<WidgetToggle>()),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            ImageProvider(if (s.playing) R.drawable.ic_w_pause else R.drawable.ic_w_play),
            contentDescription = if (s.playing) "Pause" else "Play",
            colorFilter = ColorFilter.tint(ColorProvider(look.ink)),
            modifier = GlanceModifier.size((size * 0.55f).toInt().dp),
        )
    }
}

@androidx.compose.runtime.Composable
private fun Cover(cover: Bitmap?, look: Widgets.Look, size: Int) {
    val open = actionStartActivity<MainActivity>()
    if (cover != null) {
        Image(ImageProvider(cover), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = GlanceModifier.size(size.dp).cornerRadius(12.dp).clickable(open))
    } else {
        Box(GlanceModifier.size(size.dp).cornerRadius(12.dp).background(ColorProvider(look.ink)).clickable(open),
            contentAlignment = Alignment.Center) {
            Image(ImageProvider(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = GlanceModifier.size(size.dp))
        }
    }
}

@androidx.compose.runtime.Composable
private fun Titles(s: Widgets.Snap, look: Widgets.Look, big: Boolean, modifier: GlanceModifier) {
    Column(modifier.clickable(actionStartActivity<MainActivity>())) {
        Text(
            if (s.active) s.title else "Drift",
            maxLines = if (big) 2 else 1,
            style = TextStyle(color = ColorProvider(look.text), fontSize = if (big) 16.sp else 14.sp, fontWeight = FontWeight.Bold),
        )
        Text(
            if (s.active) s.sub else "Tap ▶ to carry on",
            maxLines = 1,
            style = TextStyle(color = ColorProvider(look.mist), fontSize = 12.sp),
        )
        if (big && s.listener.isNotBlank()) {
            Text(s.listener, maxLines = 1, style = TextStyle(color = ColorProvider(look.mist), fontSize = 11.sp))
        }
    }
}

@androidx.compose.runtime.Composable
private fun NowPlaying(s: Widgets.Snap, look: Widgets.Look, cover: Bitmap?) {
    val size = LocalSize.current
    val root = GlanceModifier.fillMaxSize().appWidgetBackground().then(Widgets.radius()).background(ColorProvider(look.deep))
    when {
        size.height >= 110.dp -> Row(root.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val side = (size.height.value - 24f).coerceIn(64f, 140f).toInt()
            Cover(cover, look, side)
            Spacer(GlanceModifier.width(12.dp))
            Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
                Titles(s, look, big = true, modifier = GlanceModifier.fillMaxWidth().defaultWeight())
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconTap(R.drawable.ic_w_prev, "Previous", look.text, 24, actionRunCallback<WidgetPrev>())
                    PlayButton(s, look, 44)
                    IconTap(R.drawable.ic_w_next, "Next", look.text, 24, actionRunCallback<WidgetNext>())
                    if (s.active) IconTap(if (s.fav) R.drawable.ic_fav else R.drawable.ic_fav_border, "Favourite",
                        if (s.fav) look.accent else look.mist, 22, actionRunCallback<WidgetFav>())
                }
            }
        }
        size.width >= 250.dp -> Row(root.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(cover, look, 40)
            Spacer(GlanceModifier.width(10.dp))
            Titles(s, look, big = false, modifier = GlanceModifier.defaultWeight())
            IconTap(R.drawable.ic_w_prev, "Previous", look.text, 22, actionRunCallback<WidgetPrev>())
            PlayButton(s, look, 38)
            IconTap(R.drawable.ic_w_next, "Next", look.text, 22, actionRunCallback<WidgetNext>())
        }
        else -> Row(root.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PlayButton(s, look, 38)
            Spacer(GlanceModifier.width(4.dp))
            Titles(s, look, big = false, modifier = GlanceModifier.defaultWeight())
            IconTap(R.drawable.ic_w_next, "Next", look.text, 22, actionRunCallback<WidgetNext>())
        }
    }
}

class NowPlayingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NowPlayingWidget()
}

// ---------- Shuffle ----------

class ShuffleWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(48.dp, 48.dp), DpSize(120.dp, 48.dp), DpSize(48.dp, 100.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val widgetId = runCatching { GlanceAppWidgetManager(context).getAppWidgetId(id) }.getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)
        val (list, name) = Widgets.listFor(context, widgetId)
        val look = Widgets.look(context)
        provideContent { ShuffleTile(list, name, look) }
    }
}

@androidx.compose.runtime.Composable
private fun ShuffleTile(list: String, name: String, look: Widgets.Look) {
    val size = LocalSize.current
    val go = actionRunCallback<WidgetShuffle>(actionParametersOf(WidgetShuffle.LIST to list))
    val root = GlanceModifier.fillMaxSize().appWidgetBackground().then(Widgets.radius()).background(ColorProvider(look.deep)).clickable(go)
    val circle = @androidx.compose.runtime.Composable {
        Box(GlanceModifier.size(40.dp).cornerRadius(20.dp).background(ColorProvider(look.accent)), contentAlignment = Alignment.Center) {
            Image(ImageProvider(R.drawable.ic_shuffle_on), contentDescription = "Shuffle $name",
                colorFilter = ColorFilter.tint(ColorProvider(look.ink)), modifier = GlanceModifier.size(22.dp))
        }
    }
    val label = TextStyle(color = ColorProvider(look.text), fontSize = 13.sp, fontWeight = FontWeight.Bold)
    when {
        size.width >= 120.dp -> Row(root.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            circle()
            Spacer(GlanceModifier.width(8.dp))
            Text(name, maxLines = 2, style = label)
        }
        size.height >= 100.dp -> Column(root.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically) {
            circle()
            Spacer(GlanceModifier.height(6.dp))
            Text(name, maxLines = 2, style = label)
        }
        else -> Box(root, contentAlignment = Alignment.Center) { circle() }
    }
}

class ShuffleWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ShuffleWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        Widgets.forget(context, appWidgetIds)
    }
}
