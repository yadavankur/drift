package app.drift

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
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
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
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
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tab { Playlists, Recent, Fav, Popular }

/** Which track the ⋮ menu is open for, and the playlist it was opened from (if any). */
/** A rule playlist being made (id null) or edited. */
data class RuleEdit(val id: String?, val name: String, val group: Smart.Group, val fromTemplate: Boolean = false, val ai: Boolean = false)

data class MenuTarget(val track: Track, val playlistId: String?, val queueIndex: Int? = null)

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
    val store = remember { PlaylistStore.get(context) }
    remember { PlayStats.init(context); true }
    val statsVersion = PlayStats.version.intValue
    remember { Scores.init(context); true }
    val scoreVersion = Scores.version.intValue
    // Plain random now lives with the other shuffle rules (carry over the old switch once).
    remember {
        if (prefs.getBoolean("plain_shuffle", false) && !Scores.rules.plain) Scores.setRules(Scores.rules.copy(plain = true))
        prefs.edit().remove("plain_shuffle").apply()
        true
    }
    val plainShuffle = remember(scoreVersion) { Scores.rules.plain }
    var braveName by remember { mutableStateOf(BraveName.roll()) }
    var showTuning by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var animations by remember { mutableStateOf(prefs.getBoolean("animations", true)) }
    // The logo always starts as the wordmark (#9); a double-tap swaps it for this session only.
    var logoIcon by remember { mutableStateOf(false) }
    var rewind by remember { mutableStateOf<RewindCard?>(null) }
    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    var granted by remember { mutableStateOf(hasAudioPermission(context)) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted = hasAudioPermission(context) }
    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(neededPermissions())
    }

    var scanKey by remember { mutableIntStateOf(0) }
    var scanned by remember { mutableStateOf(false) }
    var allTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    LaunchedEffect(granted, scanKey, Remote.version.intValue) {
        if (granted) {
            allTracks = withContext(Dispatchers.IO) { Library.scan(context) }
            if (allTracks.isNotEmpty()) Scores.librarySize = allTracks.size
            scanned = true
        }
    }
    var baseFolder by remember { mutableStateOf(prefs.getString("base_folder", null)) }
    val tracks = remember(allTracks, baseFolder) {
        val b = baseFolder
        if (b == null) allTracks else allTracks.filter { it.isRemote || it.folder.startsWith(b, ignoreCase = true) }
    }
    val byId = remember(allTracks) { allTracks.associateBy { it.id.toString() } }
    val byLongId = remember(allTracks) { allTracks.associateBy { it.id } }
    val byKey = remember(allTracks) { allTracks.associateBy { it.key } }

    var currentId by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var shuffleOn by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var showNow by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(Tab.Recent) }
    var query by remember { mutableStateOf("") }
    // What a list is called when you start playing it, for "pick up where you left off".
    val tabSource = if (query.isNotBlank()) "\"${query.trim()}\"" else when (tab) {
        Tab.Recent -> "Recent"
        Tab.Fav -> "Favourites"
        Tab.Popular -> "Popular"
        Tab.Playlists -> null
    }
    var resumeDismissed by remember { mutableStateOf(false) }

    var openPlaylist by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<MenuTarget?>(null) }
    var pickPlaylistFor by remember { mutableStateOf<List<Track>?>(null) }
    var newPlaylistWith by remember { mutableStateOf<List<Track>?>(null) }
    // The last curated list you added a song to, for the one-tap "Add to <list>" (#49).
    // Each listener has their own.
    val listOwner = Profiles.current.intValue
    var lastListId by remember(listOwner) { mutableStateOf(prefs.getString("last_list_$listOwner", null)) }
    fun rememberList(id: String) { lastListId = id; prefs.edit().putString("last_list_$listOwner", id).apply() }
    var editPlaylist by remember { mutableStateOf<Playlist?>(null) }
    var infoFor by remember { mutableStateOf<Track?>(null) }
    var showFolders by remember { mutableStateOf(false) }
    var renameFor by remember { mutableStateOf<Track?>(null) }
    var tagsFor by remember { mutableStateOf<List<Track>?>(null) }
    var listSearch by remember { mutableStateOf(false) }
    var trimFor by remember { mutableStateOf<Track?>(null) }
    var pendingEdit by remember { mutableStateOf<Pair<List<Track>, Pair<String, suspend (Track) -> Long>>?>(null) }
    var pendingRename by remember { mutableStateOf<Pair<Track, String>?>(null) }
    var showQueue by remember { mutableStateOf(false) }
    var renameProfile by remember { mutableStateOf(false) }
    var showWhatsNew by remember { mutableStateOf(false) }
    var ruleEdit by remember { mutableStateOf<RuleEdit?>(null) }
    var showTemplates by remember { mutableStateOf(false) }
    var queueVersion by remember { mutableIntStateOf(0) }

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

                override fun onRepeatModeChanged(mode: Int) {
                    repeatMode = mode
                }

                override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                    queueVersion++
                }
            }
            c.addListener(listener)
            isPlaying = c.isPlaying
            currentId = c.currentMediaItem?.mediaId
            shuffleOn = c.shuffleModeEnabled
            repeatMode = c.repeatMode
            onDispose { c.removeListener(listener) }
        }
    }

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

    val favKeys = store.favouriteKeys()
    val listKeys = store.playlistKeys()
    val visible = remember(tracks, tab, query, scoreVersion, favKeys, listKeys) {
        val q = query.trim().lowercase()
        val f = if (q.isEmpty()) tracks else tracks.filter { it.search.contains(q) }
        when (tab) {
            Tab.Recent -> f.sortedByDescending { it.addedSec }
            Tab.Fav -> f.filter { it.key in favKeys }
            Tab.Popular -> f.filter { Scores.listening(it.key) > 1.0001 }
                .sortedWith(compareByDescending<Track> { Scores.listening(it.key) }.thenByDescending { PlayStats.totalPlays(it.key) })
            else -> f
        }
    }

    // The queue in the order it will actually play (respects shuffle).
    val queue = remember(controller, queueVersion, shuffleOn, currentId, byId) {
        val c = controller ?: return@remember emptyList<QueueEntry>()
        val tl = c.currentTimeline
        if (tl.isEmpty) return@remember emptyList<QueueEntry>()
        val out = mutableListOf<QueueEntry>()
        var i = tl.getFirstWindowIndex(c.shuffleModeEnabled)
        while (i != C.INDEX_UNSET && out.size < tl.windowCount) {
            out += QueueEntry(i, byId[c.getMediaItemAt(i).mediaId])
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
        }
        out
    }
    val queuePos = queue.indexOfFirst { it.index == (controller?.currentMediaItemIndex ?: -1) }
    val upNext = when {
        queuePos < 0 -> null
        repeatMode == Player.REPEAT_MODE_ONE -> queue[queuePos].track
        queuePos + 1 < queue.size -> queue[queuePos + 1].track
        repeatMode == Player.REPEAT_MODE_ALL -> queue.firstOrNull()?.track
        else -> null
    }

    val sparkleAt = remember(tracks, scoreVersion, favKeys, listKeys) {
        val earned = tracks.map { Scores.earned(it.key, it.key in favKeys, it.key in listKeys) }.sortedDescending()
        if (earned.isEmpty()) Double.MAX_VALUE else maxOf(1.0001, earned[(earned.size / 20).coerceAtMost(earned.size - 1)])
    }

    val searchCount = remember(tracks, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) 0 else tracks.count { it.search.contains(q) }
    }

    /** The songs of an open list that match the search box (all of them when it's empty). */
    fun searched(list: List<Track>): List<Track> {
        val q = query.trim().lowercase()
        return if (q.isEmpty()) list else list.filter { it.search.contains(q) }
    }

    fun trackForKey(k: String): Track? = byKey[k] ?: k.toLongOrNull()?.let { byLongId[it] }

    val flagsVersion = Flags.version.intValue
    val autos = remember(tracks, byKey, statsVersion, scoreVersion, flagsVersion) {
        listOf(
            AutoList("auto:recent", "Recently added", AutoKind.Recent,
                tracks.sortedByDescending { it.addedSec }.take(15), "newest 15"),
            AutoList("auto:top", "Most played", AutoKind.Top,
                PlayStats.mostPlayedMonth().mapNotNull { trackForKey(it.first) }.distinctBy { it.id }, "3+ plays in 30 days"),
            AutoList("auto:history", "History", AutoKind.History,
                PlayStats.history().mapNotNull { trackForKey(it) }.distinctBy { it.id }, "last 50"),
            AutoList("auto:rare", "Rarely enjoyed", AutoKind.Rare,
                tracks.filter { Scores.rarelyEnjoyed(it.key) }.sortedWith(compareByDescending<Track> { Scores.skipCount(it.key) - Scores.finishes(it.key) }.thenBy { Scores.listening(it.key) }), "delete candidates"),
            AutoList("auto:flagged", "Flagged", AutoKind.Flagged,
                Flags.list(context).mapNotNull { trackForKey(it) }.distinctBy { it.id }, "for later"),
        )
    }

    fun playFrom(list: List<Track>, index: Int, startMs: Long = 0L, shuffle: Boolean = false, source: String? = null, keepStart: Boolean = false) {
        val c = controller ?: return
        if (list.isEmpty()) return
        LastQueue.setSource(context, source) // so "pick up where you left off" knows the list
        c.shuffleModeEnabled = shuffle
        // Shuffle: let the learned weights choose the first song too (unless continuing from a song).
        if (shuffle && !keepStart) c.setMediaItems(list.map { it.toMediaItem() }, true)
        else c.setMediaItems(list.map { it.toMediaItem() }, index, startMs)
        c.prepare()
        c.play()
    }

    /** Tapping a song: it plays first, then the rest follow the current shuffle setting (only 🔀 changes that). */
    fun playTapped(list: List<Track>, index: Int, source: String?) {
        val c = controller ?: return
        playFrom(list, index, shuffle = c.shuffleModeEnabled, source = source, keepStart = true)
    }

    /** "Continue" for a list: its remembered song, if it's still in the list and the list isn't already playing. */
    fun continueSpot(name: String, list: List<Track>): Pair<Int, Long>? {
        if (currentId != null && LastQueue.playing.value == name) return null
        val s = LastQueue.spot(context, name) ?: return null
        val i = list.indexOfFirst { it.id.toString() == s.id }
        return if (i >= 0) i to s.positionMs else null
    }

    fun playNext(t: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) playFrom(listOf(t), 0)
        else c.addMediaItem(c.currentMediaItemIndex + 1, t.toMediaItem())
        toast("Playing next")
    }

    fun addToQueue(t: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) playFrom(listOf(t), 0) else c.addMediaItem(t.toMediaItem())
        toast("Added to queue")
    }

    // The song being deleted, so it can also leave the queue once the system confirms.
    var deleting by remember { mutableStateOf<String?>(null) }
    fun dropFromQueue(id: String?) {
        val c = controller ?: return
        if (id == null) return
        for (i in c.mediaItemCount - 1 downTo 0) if (c.getMediaItemAt(i).mediaId == id) c.removeMediaItem(i)
    }

    // Back up / restore everything Drift knows (not the music itself).
    var restoreFrom by remember { mutableStateOf<Pair<android.net.Uri, Backup.Summary>?>(null) }
    var offerRestore by remember { mutableStateOf(Backup.freshInstall) }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.openOutputStream(uri, "wt")?.use { Backup.write(context, it) } }
                .onSuccess { toast("Backed up. Keep that file somewhere safe.") }
                .onFailure { toast("Couldn't save the backup: ${it.message}") }
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { Backup.summary(context, uri) }
                .onSuccess { restoreFrom = uri to it }
                .onFailure { toast(it.message ?: "Couldn't read that file") }
        }
    }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            dropFromQueue(deleting)
            Catalog.invalidate()
            scanKey++
            toast("Deleted")
        }
        deleting = null
    }

    fun requestDelete(t: Track) {
        if (t.isRemote) { toast("That song lives on a music server: Drift can't delete it"); return }
        deleting = t.id.toString()
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val pi = MediaStore.createDeleteRequest(context.contentResolver, listOf(t.uri))
                deleteLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } else {
                context.contentResolver.delete(t.uri, null, null)
                dropFromQueue(deleting)
                Catalog.invalidate()
                scanKey++
                toast("Deleted")
            }
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= 29 && e is RecoverableSecurityException) {
                deleteLauncher.launch(
                    IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build()
                )
            } else {
                toast("Couldn't delete this file")
            }
        } catch (e: Exception) {
            toast("Couldn't delete this file")
        }
    }

    // Reread on every reconnect: the player saves this the moment a song changes or pauses.
    // ---- Rename the actual file, carrying scores, plays and playlists across ----
    fun applyRename(t: Track, newBase: String) {
        val ext = t.fileName.substringAfterLast('.', "").let { if (it.isEmpty() || it == t.fileName) "" else ".$it" }
        val newFile = newBase.trim() + ext
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, newFile)
            put(MediaStore.Audio.Media.TITLE, newBase.trim())
        }
        if (context.contentResolver.update(t.uri, values, null, null) > 0) {
            val newKey = "${newFile.lowercase()}|${t.durationMs / 1000}"
            Scores.renameKey(t.key, newKey)
            PlayStats.renameKey(t.key, newKey)
            Profiles.forEachOther(context) {
                Scores.renameKey(t.key, newKey)
                PlayStats.renameKey(t.key, newKey)
            }
            store.renameKey(t.key, newKey)
            Flags.renameKey(context, t.key, newKey)
            KeyAliases.add(t.key, newKey)
            Catalog.invalidate()
            scanKey++
            toast("Renamed to $newFile")
        } else {
            toast("Couldn't rename this file")
        }
    }

    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val p = pendingRename
        pendingRename = null
        if (result.resultCode == Activity.RESULT_OK && p != null) {
            runCatching { applyRename(p.first, p.second) }.onFailure { toast("Couldn't rename this file") }
        }
    }

    fun requestRename(t: Track, newBase: String) {
        if (t.isRemote) { toast("That song lives on a music server: rename it there"); return }
        val base = newBase.trim()
        val ext = t.fileName.substringAfterLast('.', "").let { if (it.isEmpty() || it == t.fileName) "" else ".$it" }
        val newFile = base + ext
        when {
            base.isEmpty() -> { toast("Name can't be empty"); return }
            base.contains('/') -> { toast("Name can't contain /"); return }
            newFile == t.fileName -> return
            allTracks.any { it.id != t.id && it.folder.equals(t.folder, true) && it.fileName.equals(newFile, true) } -> {
                toast("A file called $newFile is already in that folder"); return
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                pendingRename = t to base
                val pi = MediaStore.createWriteRequest(context.contentResolver, listOf(t.uri))
                writeLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } else {
                applyRename(t, base)
            }
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= 29 && e is RecoverableSecurityException) {
                pendingRename = t to base
                writeLauncher.launch(IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build())
            } else {
                toast("Couldn't rename this file")
            }
        } catch (e: Exception) {
            toast("Couldn't rename this file")
        }
    }

    // ---- Changing the files themselves: tags (#22) and trim (#17) ----
    val editScope = rememberCoroutineScope()

    /** Moves scores, plays, playlists and history from one fingerprint to another. */
    fun migrateKey(old: String, new: String) {
        if (old == new) return
        Scores.renameKey(old, new)
        PlayStats.renameKey(old, new)
        Profiles.forEachOther(context) {
            Scores.renameKey(old, new)
            PlayStats.renameKey(old, new)
        }
        store.renameKey(old, new)
        Flags.renameKey(context, old, new)
        KeyAliases.add(old, new)
    }

    fun runEdit(list: List<Track>, label: String, job: suspend (Track) -> Long) {
        toast(label)
        editScope.launch {
            var failed = 0
            val shifts = HashMap<Long, Long>()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                list.forEach { t ->
                    runCatching { shifts[t.id] = job(t) }.onFailure { failed++ }
                }
                FileEdit.rescan(context, list.map { it.uri })
            }
            // A new length means a new fingerprint: carry everything across.
            list.forEach { t ->
                val d = FileEdit.durationOf(context, t.uri) ?: return@forEach
                migrateKey(t.key, "${t.fileName.lowercase()}|${d / 1000}")
            }
            Catalog.invalidate()
            scanKey++
            // The song playing was rewritten under the player: reload it at the same spot.
            list.firstOrNull { it.id.toString() == currentId }?.let { t ->
                val args = android.os.Bundle().apply {
                    putString("id", t.id.toString()); putLong("shift", shifts[t.id] ?: 0L)
                }
                controller?.sendCustomCommand(androidx.media3.session.SessionCommand("drift.RELOAD", android.os.Bundle.EMPTY), args)
            }
            val ok = list.size - failed
            toast(when {
                failed == 0 -> if (list.size == 1) "Done" else "Done: $ok songs"
                ok == 0 -> "Couldn't change ${if (list.size == 1) "this file" else "these files"}"
                else -> "Done: $ok songs, $failed couldn't be changed"
            })
        }
    }

    val editLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val p = pendingEdit
        pendingEdit = null
        if (result.resultCode == Activity.RESULT_OK && p != null) runEdit(p.first, p.second.first, p.second.second)
    }

    /** Asks Android once for permission to change these files, then runs [job] on each. */
    fun editFiles(list: List<Track>, label: String, job: suspend (Track) -> Long) {
        if (list.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                pendingEdit = list to (label to job)
                val pi = MediaStore.createWriteRequest(context.contentResolver, list.map { it.uri })
                editLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
            } catch (e: Exception) {
                pendingEdit = null
                toast("Couldn't ask to change these files")
            }
        } else runEdit(list, label, job)
    }

    // The exact queue you had (order, shuffle, which list), not just the last song.
    val lastQueue = remember(controller) { LastQueue.load(context) }
    val resumeTrack = lastQueue?.currentId?.let { byId[it] }
    val current = currentId?.let { id ->
        byId[id] ?: if (id.startsWith("uri:")) {
            val md = controller?.currentMediaItem?.mediaMetadata
            val t = md?.title?.toString() ?: "Opened file"
            Track(
                id = -1L, title = t, subtitle = "Opened file", search = t.lowercase(), durationMs = 0L,
                addedSec = 0L, uri = android.net.Uri.parse(id.removePrefix("uri:")), folder = "",
                fileName = t, sizeBytes = 0L, mime = "audio/*", key = id,
            )
        } else null
    }
    val showResume = !resumeDismissed && current == null && resumeTrack != null && controller != null

    BackHandler(enabled = openPlaylist != null) { openPlaylist = null }
    BackHandler(enabled = showNow) { showNow = false }
    BackHandler(enabled = showTuning && !showStats) { showTuning = false }
    BackHandler(enabled = showStats) { showStats = false }
    // Once the music is found, the tutorial shows (just once). Back always ends it.
    // First-launch setup (#46) comes first; the tour waits for it.
    val setupDone = Profiles.setupDone.value
    LaunchedEffect(granted, scanned, setupDone) { if (granted && scanned && setupDone && !Tour.seen(context)) Tour.start(context) }
    BackHandler(enabled = Tour.active && !showNow && !showTuning) { Tour.finish() }

    Box(Modifier.fillMaxSize().background(Ink)) {
        Column(Modifier.fillMaxSize()) {
            Header(
                count = tracks.size,
                folderLabel = baseFolder?.trimEnd('/')?.substringAfterLast('/') ?: "All folders",
                onFolders = { showFolders = true },
                plainShuffle = plainShuffle,
                animations = animations,
                onToggleAnimations = {
                    animations = !animations
                    prefs.edit().putBoolean("animations", animations).apply()
                },
                logoIcon = logoIcon,
                onLogoDoubleTap = {
                    logoIcon = true
                },
                onIconLongPress = {
                    logoIcon = false
                },
                profileNames = (0 until Profiles.COUNT).map { Profiles.label(it) },
                currentProfile = Profiles.current.intValue,
                onSwitchProfile = { i ->
                    Profiles.switchTo(context, i)
                    toast("Listening as ${Profiles.label()}")
                },
                onRenameProfile = { renameProfile = true },
                onIconDoubleTap = {
                    braveName = BraveName.roll()
                    rewind = Rewind.pick(allTracks, store, rewind)
                },
                onBackup = { backupLauncher.launch(Backup.suggestedName()) },
                onRestore = { restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed")) },
                onRescan = {
                    // Files copied in by other apps (e.g. Termux) aren't in Android's media index
                    // until something asks for them to be scanned.
                    val base = (baseFolder ?: "Music/").trimEnd('/')
                    val dir = java.io.File(android.os.Environment.getExternalStorageDirectory(), base)
                    val paths = buildList {
                        add(dir.absolutePath)
                        // Only files Drift doesn't already know, so a big library rescans fast.
                        val root = android.os.Environment.getExternalStorageDirectory()
                        val known = allTracks.map { (it.folder + it.fileName).lowercase() }.toHashSet()
                        runCatching {
                            dir.walkTopDown().filter { it.isFile }
                                .filter { it.relativeTo(root).path.lowercase() !in known }
                                .forEach { add(it.absolutePath) }
                        }
                    }.toTypedArray()
                    toast("Rescanning ${base}…")
                    var left = paths.size
                    val main = android.os.Handler(android.os.Looper.getMainLooper())
                    android.media.MediaScannerConnection.scanFile(context, paths, null) { _, _ ->
                        main.post {
                            left--
                            if (left == 0) {
                                Catalog.invalidate()
                                scanKey++
                                toast("Library rescanned")
                            }
                        }
                    }
                },
                onTogglePlain = {
                    Scores.setRules(Scores.rules.copy(plain = !plainShuffle))
                    toast(if (!plainShuffle) "Shuffle: plain random" else "Shuffle: learns from you")
                },
            )
            // Search is everywhere (#34). On the Lists screen itself it hides behind a floating 🔍 (#52)
            // and comes back up here, focused, when you tap it.
            if (tab != Tab.Playlists || openPlaylist != null) SearchField(query) { query = it }
            else if (listSearch || query.isNotBlank()) {
                val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                LaunchedEffect(Unit) { if (listSearch) runCatching { focus.requestFocus() } }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).focusRequester(focus)) { SearchField(query) { query = it } }
                    IconButton(onClick = { query = ""; listSearch = false }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close search", tint = Mist)
                    }
                }
            }
            if (tab != Tab.Playlists) {
                if (query.trim().length >= 3 && searchCount > 0) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                // Saving a search opens the rule builder with what was typed as the first rule.
                                val q = query.trim()
                                ruleEdit = RuleEdit(null, q, Smart.Group(true, listOf(Smart.Rule(Smart.Field.TITLE, Smart.Op.CONTAINS, listOf(q)))))
                            }
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = Foam, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Save \"${query.trim()}\" as a playlist · $searchCount tracks",
                            color = Foam,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Pill("Lists", tab == Tab.Playlists, icon = Icons.Rounded.Menu, modifier = Modifier.tourTarget("lists")) {
                    tab = Tab.Playlists
                    Tour.tapped("lists")
                }
                Pill("Recent", tab == Tab.Recent) { tab = Tab.Recent }
                Pill(null, tab == Tab.Fav, icon = Icons.Rounded.Favorite) { tab = Tab.Fav }
                Pill("Popular", tab == Tab.Popular) { tab = Tab.Popular }
            }
            Box(Modifier.weight(1f)) {
                val openAuto = openPlaylist?.let { id -> autos.firstOrNull { it.id == id } }
                val open = openPlaylist?.let { store.get(it) }
                when {
                    !granted -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Button(
                            onClick = { launcher.launch(neededPermissions()) },
                            colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
                        ) { Text("Allow access to music") }
                    }
                    !scanned -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Looking for music…", color = Mist)
                    }
                    tab == Tab.Playlists && openAuto != null -> {
                        val list = searched(openAuto.tracks)
                        PlaylistDetail(
                            title = openAuto.name,
                            subtitle = "${list.size} tracks · ${openAuto.hint}",
                            art = { AutoArt(openAuto.kind, 56.dp) },
                            tracks = list,
                            currentId = currentId,
                            isPlaying = isPlaying,
                            onBack = { openPlaylist = null },
                            onEdit = null,
                            onPlay = { i -> playTapped(list, i, openAuto.name) },
                            onShuffle = { if (list.isNotEmpty()) playFrom(list, list.indices.random(), shuffle = true, source = openAuto.name) },
                            onContinue = continueSpot(openAuto.name, list)?.let { (i, pos) ->
                                { playFrom(list, i, pos, shuffle = true, source = openAuto.name, keepStart = true) }
                            },
                            onMenu = { t -> menuFor = MenuTarget(t, null) },
                            groupOf = if (openAuto.kind == AutoKind.History) ({ t -> historyGroup(PlayStats.lastPlayedAt(t.key)) }) else null,
                            subtitleOf = if (openAuto.kind == AutoKind.History) ({ t ->
                                PlayStats.lastPlayedAt(t.key)?.let { "${t.subtitle} • ${clockTime(it)}" } ?: t.subtitle
                            }) else null,
                            emptyText = when (openAuto.kind) {
                                AutoKind.Recent -> "No music found."
                                AutoKind.Top -> "Songs you play 3 or more times in 30 days show up here. A play counts after 20 seconds."
                                AutoKind.History -> "Songs you play for 20 seconds or more show up here."
                                AutoKind.Rare -> "Songs you keep skipping (6 or more skips beyond full plays) show up here. Candidates to delete."
                                AutoKind.Flagged -> "Flag a song from its ⋮ menu (or in the car) to deal with it later."
                            },
                        )
                    }
                    tab == Tab.Playlists && open != null -> {
                        val list = searched(store.resolve(open, byLongId, byKey, tracks))
                        PlaylistDetail(
                            title = open.name,
                            subtitle = open.ruleGroup?.let { "${Smart.format(it)} · ${list.size} tracks" } ?: "${list.size} tracks",
                            art = { PlaylistArt(open, 56.dp) },
                            tracks = list,
                            currentId = currentId,
                            isPlaying = isPlaying,
                            onBack = { openPlaylist = null },
                            onEdit = if (open.isFavourites) null else ({ editPlaylist = open }),
                            onPlay = { i -> playTapped(list, i, open.name) },
                            onShuffle = { if (list.isNotEmpty()) playFrom(list, list.indices.random(), shuffle = true, source = open.name) },
                            onContinue = continueSpot(open.name, list)?.let { (i, pos) ->
                                { playFrom(list, i, pos, shuffle = true, source = open.name, keepStart = true) }
                            },
                            onMenu = { t -> menuFor = MenuTarget(t, if (open.isSearch) null else open.id) },
                            emptyText = if (open.isSearch) "Nothing matches this search right now."
                            else "Nothing here yet. Tap ⋮ on any track and choose Add to playlist.",
                        )
                    }
                    // Searching on Lists: the songs that match, like any other tab, with matching lists on top.
                    tab == Tab.Playlists && query.isNotBlank() -> {
                        val q = query.trim().lowercase()
                        val autoHits = autos.filter { it.name.lowercase().contains(q) }
                        val listHits = store.playlists.filter { it.name.lowercase().contains(q) }
                        TrackList(
                            list = visible,
                            grouped = false,
                            currentId = currentId,
                            isPlaying = isPlaying,
                            onPlay = { i -> playTapped(visible, i, "\u201C${query.trim()}\u201D") },
                            onMenu = { t -> menuFor = MenuTarget(t, null) },
                            header = {
                                if (autoHits.isNotEmpty() || listHits.isNotEmpty()) {
                                    item(key = "h-lists") { SectionLabel("Lists") }
                                    items(autoHits, key = { "h-" + it.id }) { a ->
                                        ListRow({ AutoArt(a.kind, 52.dp) }, a.name, "${a.tracks.size} tracks", { openPlaylist = a.id }, null)
                                    }
                                    items(listHits, key = { "h-" + it.id }) { p ->
                                        ListRow({ PlaylistArt(p, 52.dp) }, p.name, "${store.resolve(p, byLongId, byKey, tracks).size} tracks",
                                            { openPlaylist = p.id }, { editPlaylist = p })
                                    }
                                }
                                item(key = "h-songs") {
                                    SectionLabel(if (visible.isEmpty()) "No songs match" else "Songs · ${visible.size}")
                                }
                            },
                        )
                    }
                    tab == Tab.Playlists -> PlaylistList(
                        query = query,
                        songMatches = searchCount,
                        onSongs = { tab = Tab.Recent },
                        playlists = store.playlists,
                        autos = autos,
                        countOf = { p -> store.resolve(p, byLongId, byKey, tracks).size },
                        onOpen = { id -> openPlaylist = id },
                        onEdit = { p -> editPlaylist = p },
                        onNew = { newPlaylistWith = emptyList() },
                        onNewRules = { ruleEdit = RuleEdit(null, "", Smart.Group(true, listOf(Smart.Rule()))) },
                        onShuffleMine = {
                            // Your ♥ list and every list you own, rule lists too, as one shuffle.
                            val all = store.playlists.filter { it.isMine }
                                .flatMap { store.resolve(it, byLongId, byKey, tracks) }
                                .distinctBy { it.key }
                            if (all.isEmpty()) toast("Your playlists are empty")
                            else playFrom(all, all.indices.random(), shuffle = true, source = "All my playlists")
                        },
                    )
                    tracks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No music in this folder", color = Mist)
                    }
                    query.isNotBlank() && visible.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                            Text("Nothing here matches \"${query.trim()}\".", color = Mist)
                            TextButton(onClick = { query = "" }) {
                                Text("Clear search", color = Coral, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    tab == Tab.Popular && visible.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Songs you finish more often than you skip show up here.", color = Mist,
                            modifier = Modifier.padding(32.dp))
                    }
                    tab == Tab.Fav && visible.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("No favourites yet. Tap ♥ on Now Playing or in a song's ⋮ menu.", color = Mist,
                            modifier = Modifier.padding(32.dp))
                    }
                    else -> TrackList(
                        list = visible,
                        grouped = tab == Tab.Recent,
                        subtitleOf = if (tab == Tab.Popular) ({ t ->
                            val n = PlayStats.totalPlays(t.key)
                            "${t.subtitle} • $n ${if (n == 1) "play" else "plays"}"
                        }) else null,
                        currentId = currentId,
                        isPlaying = isPlaying,
                        onPlay = { i -> playTapped(visible, i, tabSource) },
                        onMenu = { t -> menuFor = MenuTarget(t, null) },
                    )
                }
            }
            if (showResume && resumeTrack != null) {
                ResumeBanner(
                    track = resumeTrack,
                    source = lastQueue?.source,
                    onPlay = {
                        controller?.sendCustomCommand(
                            androidx.media3.session.SessionCommand("drift.RESUME", android.os.Bundle.EMPTY), android.os.Bundle.EMPTY,
                        )
                        resumeDismissed = true
                    },
                    onDismiss = { resumeDismissed = true },
                )
            }
            if (current != null) {
                val frac = if (durationMs > 0) positionMs.toFloat() / durationMs else 0f
                Box(Modifier.tourTarget("mini")) { MiniPlayer(
                    track = current,
                    isPlaying = isPlaying,
                    progress = frac,
                    onOpen = { showNow = true; Tour.tapped("mini") },
                    onToggle = { controller?.let { if (it.isPlaying) it.pause() else it.play() } },
                    onNext = { controller?.seekToNext() },
                    onPrevTrack = { controller?.seekToPreviousMediaItem() },
                ) }
            }
            Spacer(Modifier.navigationBarsPadding())
        }

        // Shuffle what you're looking at: the open playlist, or the current tab (and search).
        val openList: List<Track>? = if (tab == Tab.Playlists) {
            openPlaylist?.let { id ->
                autos.firstOrNull { it.id == id }?.tracks
                    ?: store.get(id)?.let { store.resolve(it, byLongId, byKey, tracks) }
            }
        } else null
        // On the Lists screen: a floating 🔍 that brings the search bar back at the top (#52).
        if (tab == Tab.Playlists && openList == null) {
            val fabBottom = if (current != null || showResume) 100.dp else 24.dp
            if (!listSearch && query.isBlank()) {
                SearchFab(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 20.dp, bottom = fabBottom)
                ) { listSearch = true }
            }
        }
        if (tab != Tab.Playlists || openList != null) {
            ShuffleFab(
                Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 20.dp, bottom = if (current != null || showResume) 100.dp else 24.dp)
                    .tourTarget("shuffle")
            ) {
                Tour.tapped("shuffle")
                val list = openList ?: visible
                val src = if (openList != null) openPlaylist?.let { id -> autos.firstOrNull { it.id == id }?.name ?: store.get(id)?.name } else tabSource
                if (list.isNotEmpty()) playFrom(list, list.indices.random(), shuffle = true, source = src)
            }
        }

        AnimatedVisibility(
            visible = showTuning,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            TuningScreen(
                name = braveName,
                rules = remember(scoreVersion) { Scores.rules },
                librarySize = allTracks.size,
                preview = { r ->
                    val ws = tracks.map { Scores.weight(it.key, it.key in favKeys, it.key in listKeys, r) }
                    val total = ws.sum().coerceAtLeast(1e-9)
                    val favShare = tracks.indices.filter { tracks[it].key in favKeys }.sumOf { ws[it] } / total
                    buildList {
                        add("Rarely enjoyed" to "${tracks.count { Scores.rarelyEnjoyed(it.key, r) }} songs")
                        add("♥ songs" to when {
                            favKeys.isEmpty() -> "no favourites yet"
                            favShare >= 0.5 -> "${(favShare * 100).roundToInt()}% of plays"
                            else -> "about 1 in ${(1 / favShare).roundToInt().coerceAtLeast(1)} plays"
                        })
                        if (ws.isNotEmpty()) add("Most vs least likely song" to "${(ws.max() / ws.min()).roundToInt()}×")
                        if (r.plain) add("Shuffle" to "plain random")
                    }
                },
                onChange = { Scores.setRules(it) },
                onClose = { showTuning = false },
                onReplayTour = {
                    showTuning = false
                    openPlaylist = null
                    if (tab == Tab.Playlists) tab = Tab.Recent
                    Tour.start(context)
                },
                onStats = { showStats = true },
            )
        }

        // Stats for nerds (#69), over the settings for the bold.
        AnimatedVisibility(
            visible = showStats,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            StatsScreen(tracks = allTracks, onClose = { showStats = false })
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
                    repeatMode = repeatMode,
                    isFavourite = store.isFavourite(current),
                    onClose = { showNow = false },
                    onToggle = { controller?.let { if (it.isPlaying) it.pause() else it.play() } },
                    onPrev = { controller?.seekToPrevious() },
                    onNext = { controller?.seekToNext() },
                    onSeek = { controller?.seekTo(it) },
                    onShuffle = { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } },
                    onRepeat = {
                        controller?.let {
                            it.repeatMode = when (it.repeatMode) {
                                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                else -> Player.REPEAT_MODE_OFF
                            }
                        }
                    },
                    onFavourite = { store.toggleFavourite(current) },
                    onAddToPlaylist = { pickPlaylistFor = listOf(current) },
                    onPrevTrack = { controller?.seekToPreviousMediaItem() },
                    listener = Profiles.current.intValue,
                    source = LastQueue.playing.value,
                    inLists = store.playlistNamesFor(current.key),
                    animations = animations,
                    sparkle = Scores.earned(current.key, current.key in favKeys, current.key in listKeys) >= sparkleAt,
                    upNext = upNext,
                    onQueue = { showQueue = true },
                    onSeekBy = { by ->
                        controller?.let { c ->
                            val d = c.duration
                            val to = c.currentPosition + by
                            c.seekTo(if (d > 0) to.coerceAtMost(d - 1000) else to)
                        }
                    },
                    onInfo = { infoFor = current },
                )
            }
        }

        // The launch tutorial (#64), over everything, and out of the way while a full screen is open.
        if (Tour.active && !showNow && !showTuning) TourOverlay()
        // Just me or family (#46), once, over everything.
        if (granted && !setupDone) SetupScreen()
    }

    // ---------- sheets & dialogs ----------
    menuFor?.let { target ->
        val t = target.track
        val fromPlaylist = target.playlistId?.let { store.get(it) }
        TrackMenu(
            track = t,
            isFavourite = store.isFavourite(t),
            fromPlaylist = fromPlaylist,
            onDismiss = { menuFor = null },
            onPlayNext = {
                val qi = target.queueIndex
                val c = controller
                if (qi != null && c != null) {
                    // Already in the queue: move it up rather than adding it twice.
                    val cur = c.currentMediaItemIndex
                    if (qi != cur) c.moveMediaItem(qi, if (qi < cur) cur else cur + 1)
                    toast("Playing next")
                } else playNext(t)
            },
            onAddToQueue = { addToQueue(t) },
            onRemoveFromQueue = target.queueIndex?.let { qi -> { controller?.removeMediaItem(qi); Unit } },
            onAddToPlaylist = { pickPlaylistFor = listOf(t) },
            quickList = lastListId?.let { store.get(it) }?.takeIf { it.rules == null }?.let { q ->
                q.name to q.entries.any { it.key == t.key }
            },
            onQuickList = {
                val q = lastListId?.let { store.get(it) }
                // Already in it: nothing to do (a song can be in many lists; removing lives elsewhere).
                if (q != null && q.entries.none { it.key == t.key }) {
                    store.add(q.id, listOf(t)); toast("Added to ${q.name}")
                }
            },
            onFavourite = {
                val fav = store.toggleFavourite(t)
                toast(if (fav) "Added to Favourites" else "Removed from Favourites")
            },
            onInfo = { infoFor = t },
            onRemoveFromPlaylist = { fromPlaylist?.let { store.remove(it.id, t) } },
            onDelete = { requestDelete(t) },
            nudge = remember(scoreVersion) { Scores.nudgeOf(t.key) },
            onNudge = { Scores.nudge(t.key, it) },
            score = remember(scoreVersion, favKeys, listKeys) { Scores.weight(t.key, t.key in favKeys, t.key in listKeys) },
            onRename = { renameFor = t },
            onEditTags = if (FileEdit.canTag(t)) ({ tagsFor = listOf(t) }) else null,
            onTrim = if (FileEdit.canTrim(t)) ({ trimFor = t }) else null,
            flagged = remember(flagsVersion, t.key) { Flags.isFlagged(context, t.key) },
            onFlag = { toast(if (Flags.toggle(context, t.key)) "Flagged for later" else "Unflagged") },
        )
    }

    tagsFor?.let { list ->
        TagDialog(
            tracks = list,
            onSave = { changes ->
                tagsFor = null
                editFiles(list, "Saving tags…") { t ->
                    FileEdit.writeTags(context, t, changes)
                    0L
                }
            },
            onDismiss = { tagsFor = null },
        )
    }

    trimFor?.let { t ->
        TrimDialog(
            track = t,
            isCurrent = currentId == t.id.toString(),
            positionMs = positionMs,
            hasOriginal = remember(t.id) { FileEdit.hasOriginal(context, t) },
            onSeek = { ms -> controller?.let { it.seekTo(ms); it.play() } },
            onTrim = { s, e ->
                trimFor = null
                editFiles(listOf(t), "Trimming…") { tr ->
                    FileEdit.trim(context, tr, s, e)
                    s
                }
            },
            onRestore = {
                trimFor = null
                editFiles(listOf(t), "Restoring…") { tr ->
                    FileEdit.restoreOriginal(context, tr)
                    0L
                }
            },
            onDismiss = { trimFor = null },
        )
    }

    pickPlaylistFor?.let { picked ->
        PlaylistPicker(
            playlists = store.playlists,
            onPick = { p ->
                val n = store.add(p.id, picked)
                if (!p.isFavourites && p.rules == null) rememberList(p.id)
                toast(if (n == 0) "Already in ${p.name}" else "Added to ${p.name}")
                pickPlaylistFor = null
            },
            onNew = {
                newPlaylistWith = picked
                pickPlaylistFor = null
            },
            onDismiss = { pickPlaylistFor = null },
        )
    }

    newPlaylistWith?.let { with ->
        NameDialog(
            title = "New curated playlist",
            initial = "",
            confirmLabel = "Create",
            onConfirm = { name ->
                val p = store.create(name)
                rememberList(p.id) // a new list is the one you're filling now
                if (with.isNotEmpty()) {
                    store.add(p.id, with)
                    toast("Added to ${p.name}")
                }
                newPlaylistWith = null
            },
            onDismiss = { newPlaylistWith = null },
        )
    }

    editPlaylist?.let { p ->
        PlaylistOptions(
            playlist = p,
            onRename = { name -> store.rename(p.id, name) },
            onEditRules = p.ruleGroup?.let { g -> { ruleEdit = RuleEdit(p.id, p.name, g) } },
            onDelete = {
                store.delete(p.id)
                if (openPlaylist == p.id) openPlaylist = null
            },
            onDismiss = { editPlaylist = null },
            onSleep = { minutes ->
                val args = android.os.Bundle().apply {
                    putString("list", "pl:${p.id}"); putString("name", p.name); putInt("minutes", minutes)
                }
                controller?.sendCustomCommand(androidx.media3.session.SessionCommand(Timers.SLEEP_CMD, android.os.Bundle.EMPTY), args)
                toast(when (minutes) {
                    Timers.CANCEL -> "Sleep timer off"
                    Timers.AFTER_SONG -> "Drifting in ${p.name}, stopping after this song"
                    else -> "Drifting in ${p.name} for $minutes min"
                })
            },
            onWake = { h, m, days ->
                Timers.setWake(context, Timers.Wake("pl:${p.id}", p.name, h, m, days))
                toast("Wake-up set: ${Timers.clock(h, m)}, ${days.label.lowercase()}")
            },
            onClearWake = {
                Timers.clearWake(context)
                toast("Wake-up removed")
            },
            onSetOwner = { o ->
                store.setOwner(p.id, o)
                toast(if (o == null) "${p.name} belongs to no one" else "${p.name} is ${Profiles.name(o)}'s now")
            },
            onEditTags = {
                val songs = store.resolve(p, byLongId, byKey, tracks).filter { FileEdit.canTag(it) }
                if (songs.isEmpty()) toast("No songs here can have their tags edited") else tagsFor = songs
            },
        )
    }

    if (renameProfile) {
        NameDialog(
            title = "Rename listener",
            initial = Profiles.name(),
            confirmLabel = "Save",
            onConfirm = { name ->
                Profiles.rename(context, Profiles.current.intValue, name)
                renameProfile = false
            },
            onDismiss = { renameProfile = false },
            placeholder = "Name",
        )
    }

    if (showWhatsNew) WhatsNewDialog(context) { showWhatsNew = false }

    restoreFrom?.let { (uri, s) ->
        val date = java.text.SimpleDateFormat("d MMM yyyy, h:mm a", java.util.Locale.getDefault()).format(java.util.Date(s.date))
        AlertDialog(
            onDismissRequest = { restoreFrom = null },
            containerColor = Deep,
            title = { Text("Restore this backup?", color = TextHi) },
            text = {
                Text(
                    "From $date (Drift ${s.version}): ${s.playlists} playlists, listeners ${s.listeners.joinToString(", ")}.\n\n" +
                        "It replaces everything in Drift now: playlists, hearts, scores, history and settings. Your music files aren't touched. Drift will restart.",
                    color = Mist,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { Backup.restore(context, uri) }
                        .onSuccess { Backup.restart(context) }
                        .onFailure { toast("Couldn't restore: ${it.message}"); restoreFrom = null }
                }) { Text("Restore", color = Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { restoreFrom = null }) { Text("Cancel", color = Mist) } },
        )
    }

    if (offerRestore) {
        AlertDialog(
            onDismissRequest = { offerRestore = false },
            containerColor = Deep,
            title = { Text("Welcome to Drift", color = TextHi) },
            text = {
                Text(
                    "Reinstalled? If you had Drift before, it may have left a daily backup in Download/Drift. " +
                        "Restore it to get your playlists, hearts and history back.",
                    color = Mist,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    offerRestore = false
                    restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream", "application/x-zip-compressed"))
                }) { Text("Restore a backup…", color = Coral, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { offerRestore = false }) { Text("Start fresh", color = Mist) } },
        )
    }

    rewind?.let { card ->
        RewindDialog(
            card,
            onHistory = {
                rewind = null
                WhatsNew.markSeen(context)
                showWhatsNew = true
            },
            historyDot = WhatsNew.unseen(context),
            onDismiss = { rewind = null },
            braveName = braveName,
            onBrave = {
                rewind = null
                showTuning = true
            },
        )
    }

    renameFor?.let { t ->
        NameDialog(
            title = "Rename file",
            initial = t.fileName.substringBeforeLast('.'),
            confirmLabel = "Rename",
            placeholder = "File name",
            onConfirm = { name ->
                renameFor = null
                requestRename(t, name)
            },
            onDismiss = { renameFor = null },
        )
    }

    infoFor?.let { t ->
        val k = t.key
        val fav = k in favKeys
        val inList = k in listKeys
        val bd = Scores.breakdown(k, fav, inList)
        fun m(d: Double) = "×" + "%.2f".format(d).trimEnd('0').trimEnd('.')
        val parts = buildList {
            add("listening ${m(bd.listening)}")
            if (bd.missed > 1.0001) add("missed you ${m(bd.missed)}")
            if (fav) add("♥ ${m(bd.fav)}")
            if (inList) add("playlist ${m(bd.playlist)}")
        }
        val rows = buildList {
            add("Shuffle weight" to "%.2f".format(bd.total) + (if (Scores.rules.plain) "  (plain random is on)" else ""))
            add("Made of" to parts.joinToString(" · "))
            add("Listening" to buildString {
                append("${Scores.finishes(k)} finished · ${Scores.skipCount(k)} skipped")
                if (bd.nudges != 0) append(" · nudged ${if (bd.nudges > 0) "+" else ""}${bd.nudges}")
            })
            if (Scores.isLucky(k)) add("Lucky pick" to "In the top 10 of your next shuffle")
            add("Plays (20 s or more)" to PlayStats.totalPlays(k).toString())
            add("Last came up" to (Scores.playsSince(k)?.let { n ->
                val d = Scores.daysAgo(k) ?: 0
                "${"%,d".format(n)} plays ago" + if (d == 0) " (today)" else " ($d Drift ${if (d == 1) "day" else "days"})"
            } ?: "Not yet"))
        }
        InfoDialog(
            t, rows,
            onDelete = if (t.id >= 0) ({ infoFor = null; requestDelete(t) }) else null,
            onShowFolder = if (t.id >= 0) ({ showFolder(context, t) }) else null,
        ) { infoFor = null }
    }

    if (showQueue && controller != null) {
        QueueSheet(
            entries = queue,
            currentPos = queuePos,
            isPlaying = isPlaying,
            onJump = { i ->
                controller.seekToDefaultPosition(i)
                controller.play()
            },
            onRemove = { i -> controller.removeMediaItem(i) },
            onMenu = { i, t -> menuFor = MenuTarget(t, null, queueIndex = i) },
            onPlayNext = { i ->
                val cur = controller.currentMediaItemIndex
                if (i != cur) {
                    controller.moveMediaItem(i, if (i < cur) cur else cur + 1)
                    toast("Playing next")
                }
            },
            onDismiss = { showQueue = false },
        )
    }

    if (showTemplates) {
        TemplatesScreen(
            countOf = { g -> g.run(tracks, store).size },
            onPick = { t ->
                showTemplates = false
                ruleEdit = if (t == null) RuleEdit(null, "", Smart.Group(true, listOf(Smart.Rule())))
                else RuleEdit(null, t.name, t.group, fromTemplate = true)
            },
            onDismiss = { showTemplates = false },
            onAi = {
                showTemplates = false
                ruleEdit = RuleEdit(null, "", Smart.Group(true, listOf(Smart.Rule())), ai = true)
            },
        )
    }

    ruleEdit?.let { e -> key(e) {
        RuleBuilderDialog(
            title = if (e.id == null) "New rule playlist" else "Edit rules",
            initialName = e.name,
            initial = e.group,
            preview = { g ->
                val hits = g.run(tracks, store)
                hits.size to hits.take(5).map { it.title }
            },
            onSave = { name, g ->
                if (e.id == null) {
                    store.createRules(name, g)
                    toast("Saved. It updates as your music changes.")
                } else {
                    store.setRules(e.id, g, name)
                    toast("Rules updated")
                }
                ruleEdit = null
            },
            onDismiss = { ruleEdit = null },
            saveLabel = if (e.fromTemplate) "Save as" else "Save",
            withTemplates = e.id == null,
            startWithAi = e.ai,
        )
    } }

    if (showFolders) {
        FolderDialog(
            folders = remember(allTracks) { Library.folders(allTracks) },
            selected = baseFolder,
            total = allTracks.size,
            onPick = { f ->
                baseFolder = f
                prefs.edit().putString("base_folder", f).apply()
                showFolders = false
            },
            onDismiss = { showFolders = false },
        )
    }
}

@OptIn(ExperimentalTextApi::class)
@Composable
internal fun Header(
    count: Int,
    folderLabel: String,
    onFolders: () -> Unit,
    plainShuffle: Boolean,
    onTogglePlain: () -> Unit,
    onRescan: () -> Unit = {},
    onBackup: () -> Unit = {},
    onRestore: () -> Unit = {},
    animations: Boolean = true,
    onToggleAnimations: () -> Unit = {},
    logoIcon: Boolean = false,
    onLogoDoubleTap: () -> Unit = {},
    onIconLongPress: () -> Unit = {},
    onIconDoubleTap: () -> Unit = {},
    profileNames: List<String> = listOf("Me"),
    currentProfile: Int = 0,
    onSwitchProfile: (Int) -> Unit = {},
    onRenameProfile: () -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
    }
    // Tapping the name cycles: track count → version → a tip (a different one each time) (#31).
    val tipPrefs = LocalContext.current.getSharedPreferences("drift", Context.MODE_PRIVATE)
    var headerMode by remember { mutableStateOf(0) }
    var tipIndex by remember { mutableStateOf(tipPrefs.getInt("tip_index", 0)) }
    val nextHeader = {
        headerMode = (headerMode + 1) % 3
        if (headerMode == 2) {
            tipIndex = (tipIndex + 1) % Tips.all.size
            tipPrefs.edit().putInt("tip_index", tipIndex).apply()
        }
    }
    Box {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (logoIcon) {
            // Double-tap the icon for a Rewind card; long-press to go back to the wordmark.
            Box(
                Modifier
                    .padding(bottom = 2.dp)
                    .size(50.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Deep)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { nextHeader() },
                            onDoubleTap = { onIconDoubleTap() },
                            onLongPress = { onIconLongPress() },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = "drift",
                    tint = Color.Unspecified,
                    modifier = Modifier.size(76.dp),
                )
            }
        } else {
            Text(
                "drift",
                style = TextStyle(
                    brush = Brush.linearGradient(listOf(Coral, Amber, Foam)),
                    fontSize = 42.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-1.5).sp,
                ),
                modifier = Modifier.pointerInput(Unit) {
                    detectTapGestures(onTap = { nextHeader() }, onDoubleTap = { onLogoDoubleTap() })
                },
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            when (headerMode) {
                1 -> "v$version"
                2 -> Tips.all[tipIndex % Tips.all.size]
                else -> "$count tracks"
            },
            color = if (headerMode == 2) Foam else Mist,
            style = if (headerMode == 2) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            maxLines = 2,
            lineHeight = if (headerMode == 2) 14.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
            modifier = Modifier
                .padding(bottom = if (headerMode == 2) 4.dp else 9.dp)
                .weight(1f, fill = false)
                .pointerInput(Unit) { detectTapGestures(onTap = { nextHeader() }) },
        )
        Spacer(Modifier.weight(1f))
        Row(
            Modifier
                .padding(bottom = 4.dp)
                .clip(RoundedCornerShape(50))
                .background(Deep)
                .clickable(onClick = onFolders)
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                folderLabel,
                color = TextHi,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 2.dp),
            )
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Choose folder", tint = Mist, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        // Who's listening, in the corner (#48): tap for listeners and settings.
        Box(Modifier.padding(bottom = 2.dp).tourTarget("listener")) { ListenerAvatar(onClick = { menu = true; Tour.tapped("listener") }) }
    }
    // Over the header: the band with the listener's name after a switch.
    ListenerStrip()
    }
    var servers by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    var remoteScreen by remember { mutableStateOf(false) }
    if (menu) {
        ListenerSheet(
            names = profileNames,
            current = currentProfile,
            onSwitch = { onSwitchProfile(it); menu = false },
            onRename = { onRenameProfile(); menu = false },
            onBackup = { onBackup(); menu = false },
            onRestore = { onRestore(); menu = false },
            onRescan = { onRescan(); menu = false },
            plainShuffle = plainShuffle,
            onTogglePlain = onTogglePlain,
            animations = animations,
            onToggleAnimations = onToggleAnimations,
            onDismiss = { menu = false },
            // Music servers (#56): shared, so Guest can't see or change them.
            onServers = if (currentProfile != Profiles.GUEST && Features.servers.value) ({ menu = false; servers = true }) else null,
            // Sharing this phone's music on Wi-Fi (bold setting); not for Guest either.
            onShare = if (currentProfile != Profiles.GUEST && Features.share.value) ({ menu = false; sharing = true }) else null,
            onHelp = { menu = false; help = true },
            // Remote control (#67): bold setting; not for Guest.
            onRemote = if (currentProfile != Profiles.GUEST && Features.remote.value) ({ menu = false; remoteScreen = true }) else null,
        )
    }
    if (help) HelpScreen(onClose = { help = false })
    if (remoteScreen) RemoteScreen(onClose = { remoteScreen = false })
    if (servers) ServersDialog(onChanged = { Catalog.invalidate(); onRescan() }, onDismiss = { servers = false })
    if (sharing) ShareDialog(onDismiss = { sharing = false })
}

@Composable
internal fun SearchField(query: String, onChange: (String) -> Unit) {
    TextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        placeholder = { Text("Search your music", color = Mist) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = Mist) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = Mist)
                }
            }
        },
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
internal fun Pill(label: String?, selected: Boolean, icon: ImageVector? = null, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Coral.copy(alpha = 0.18f) else Deep)
            .clickable(onClick = onClick)
            .padding(horizontal = if (label == null) 12.dp else 16.dp, vertical = 7.dp)
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, contentDescription = label ?: "Favourites", tint = if (selected) Coral else Mist, modifier = Modifier.size(20.dp))
            if (label != null) Spacer(Modifier.width(6.dp))
        }
        if (label != null) {
            Text(
                label,
                color = if (selected) Coral else Mist,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            )
        }
      }
    }
}

@Composable
fun TrackList(
    list: List<Track>,
    grouped: Boolean,
    currentId: String?,
    isPlaying: Boolean,
    onPlay: (Int) -> Unit,
    onMenu: (Track) -> Unit,
    groupOf: ((Track) -> String)? = null,
    subtitleOf: ((Track) -> String)? = null,
    header: (androidx.compose.foundation.lazy.LazyListScope.() -> Unit)? = null,
) {
    val nowSec = remember { System.currentTimeMillis() / 1000 }
    val group: ((Track) -> String)? = groupOf ?: if (grouped) ({ t -> bucketFor(t.addedSec, nowSec) }) else null
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        header?.invoke(this)
        var lastBucket: String? = null
        val usedKeys = HashSet<Long>() // a song listed twice must not crash the list
        list.forEachIndexed { i, t ->
            if (group != null) {
                val b = group(t)
                if (b != lastBucket) {
                    lastBucket = b
                    item(key = "h_$b") { SectionHeader(b) }
                }
            }
            item(key = if (usedKeys.add(t.id)) t.id else "dup-$i") {
                TrackRow(
                    t, t.id.toString() == currentId, isPlaying,
                    subtitle = subtitleOf?.invoke(t) ?: t.subtitle,
                    onClick = { onPlay(i) }, onMenu = { onMenu(t) },
                )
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrackRow(
    t: Track,
    current: Boolean,
    isPlaying: Boolean,
    subtitle: String = t.subtitle,
    onClick: () -> Unit,
    onMenu: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (current) Coral.copy(alpha = 0.08f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onMenu)
            .padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArt(t.title, 48.dp, art = t.art)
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
                subtitle,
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
        IconButton(onClick = onMenu) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "More", tint = Mist)
        }
    }
}

@Composable
private fun ResumeBanner(track: Track, onPlay: () -> Unit, onDismiss: () -> Unit, source: String? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Deep)
            .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TrackArt(track.title, 40.dp, corner = 10.dp, art = track.art)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "Pick up where you left off" + (source?.let { " · $it" } ?: ""),
                color = Mist, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(shownTitle(track.title), color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onDismiss) { Text("Later", color = Mist) }
        TextButton(onClick = onPlay) { Text("PLAY", color = Coral, fontWeight = FontWeight.Bold) }
    }
}

@Composable
internal fun MiniPlayer(
    track: Track,
    isPlaying: Boolean,
    progress: Float,
    onOpen: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevTrack: () -> Unit = {},
) {
    var swipe by remember { mutableFloatStateOf(0f) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .offset { IntOffset((swipe * 0.5f).roundToInt(), 0) }
            .clip(RoundedCornerShape(18.dp))
            .background(Deep)
            // Swipe left for next, right for the previous song.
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
            }
            .clickable(onClick = onOpen)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackArt(track.title, 44.dp, corner = 10.dp, art = track.art)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(shownTitle(track.title), color = TextHi, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                .background(Veil.copy(alpha = 0.07f))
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
internal fun SearchFab(modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .size(64.dp)
            .shadow(18.dp, CircleShape, ambientColor = Foam, spotColor = Foam)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(Foam, Amber)))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Search, contentDescription = "Search", tint = Ink, modifier = Modifier.size(30.dp))
    }
}

@Composable
internal fun ShuffleFab(modifier: Modifier, onClick: () -> Unit) {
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
