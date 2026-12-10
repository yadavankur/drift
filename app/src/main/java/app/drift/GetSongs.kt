package app.drift

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Get songs (#66): copy songs from a paired Drift phone that this phone doesn't have yet.
 * One way only: this phone pulls, nothing is ever written to the other one. Songs only (no lists
 * or ♥: listeners differ between phones). Wi-Fi only. Copies land in Music/Drift.
 */
object GetSongs {
    const val FOLDER = "Music/Drift/"

    /** Same rule as the library merge: same title and artist, length within 2 s. */
    fun matchKey(title: String, artist: String) = title.lowercase() + "|" + artist.lowercase()

    fun isHere(title: String, artist: String, durationMs: Long, here: Map<String, List<Long>>): Boolean =
        here[matchKey(title, artist)].orEmpty().any { kotlin.math.abs(it - durationMs) <= 2000 }

    /** A safe file name: "Artist - Title.ext", nothing that could leave the folder. */
    fun safeName(artist: String, title: String, ext: String): String {
        fun clean(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trimStart('.').trim()
        val base = listOf(clean(artist), clean(title)).filter { it.isNotEmpty() }.joinToString(" - ").ifEmpty { "Song" }.take(120)
        val e = ext.lowercase().filter { it.isLetterOrDigit() }.take(5).ifEmpty { "mp3" }
        return "$base.$e"
    }

    /** The other phone's songs that aren't on this phone. */
    fun missing(context: Context, s: Remote.Server): List<Track> {
        val here = Catalog.all(context).filter { !it.isRemote }
            .groupBy({ matchKey(it.title, it.artist) }, { it.durationMs })
        return Remote.tracks(context).filter { it.key.startsWith("srv:${s.id}:") }
            .filter { !isHere(it.title, it.artist, it.durationMs, here) }
            .sortedBy { it.title.lowercase() }
    }

    // ---------- Copying ----------

    val running = mutableStateOf(false)
    val done = mutableStateOf(0)
    val total = mutableStateOf(0)
    val failed = mutableStateOf(0)
    val note = mutableStateOf<String?>(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun start(context: Context, songs: List<Track>, onFinished: () -> Unit) {
        if (running.value || songs.isEmpty()) return
        val app = context.applicationContext
        running.value = true; done.value = 0; failed.value = 0; total.value = songs.size; note.value = null
        job = scope.launch {
            for (t in songs) {
                if (!isActive) break
                if (!Offline.unmetered(app)) { note.value = "Stopped: not on Wi-Fi"; break }
                if (runCatching { copy(app, t) }.isSuccess) done.value++ else failed.value++
            }
            running.value = false
            withContext(Dispatchers.Main) { onFinished() }
        }
    }

    /** A fresh start for the picker, unless a copy is still going. */
    fun reset() { if (!running.value) { done.value = 0; failed.value = 0; total.value = 0; note.value = null } }

    fun stop() { job?.cancel(); running.value = false; note.value = "Stopped" }

    private fun copy(context: Context, t: Track) {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        val ext = t.fileName.substringAfterLast('.', "").takeIf { '.' in t.fileName } ?: "mp3"
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, safeName(t.artist, t.title, ext))
            put(MediaStore.Audio.Media.MIME_TYPE, t.mime.takeIf { it.startsWith("audio/") } ?: "audio/mpeg")
            put(MediaStore.Audio.Media.RELATIVE_PATH, FOLDER)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val cr = context.contentResolver
        val dest = cr.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IllegalStateException("Couldn't make the file")
        try {
            val (url, headers) = Remote.streamRequest(context, t.uri)
            val req = Request.Builder().url(url.toString()).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
            Trust.client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
                val type = r.header("Content-Type").orEmpty()
                if (type.isNotEmpty() && !type.startsWith("audio/") && !type.startsWith("application/octet-stream")) {
                    throw IllegalStateException("Not audio")
                }
                val out = cr.openOutputStream(dest) ?: throw IllegalStateException("Couldn't write")
                r.body!!.byteStream().use { input -> out.use { input.copyTo(it) } }
            }
            cr.update(dest, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            runCatching { cr.delete(dest, null, null) }
            throw e
        }
    }
}

/** Pick songs from a paired Drift phone to copy here (#66). */
@Composable
fun GetSongsDialog(server: Remote.Server, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var songs by remember { mutableStateOf<List<Track>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val picked = remember { mutableStateListOf<String>() }
    val running = GetSongs.running.value

    LaunchedEffect(server.id) {
        GetSongs.reset()
        // Fresh list from the other phone first, then what's missing here.
        val r = withContext(Dispatchers.IO) {
            runCatching { Remote.refresh(context, server); Catalog.invalidate(); GetSongs.missing(context, server) }
        }
        r.onSuccess { songs = it }.onFailure { error = it.message ?: "Couldn't reach ${server.name}" }
    }

    val list = songs.orEmpty()
    val bytes = list.filter { it.key in picked }.sumOf { it.sizeBytes }
    val base = context.getSharedPreferences("drift", Context.MODE_PRIVATE).getString("base_folder", null)
    val hidden = base != null && !GetSongs.FOLDER.startsWith(base)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text("Get songs from ${server.name}", color = TextHi) },
        text = {
            Column {
                when {
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ->
                        Text("Needs Android 10 or newer.", color = Mist)
                    error != null -> Text(error!!, color = Danger)
                    songs == null -> Text("Comparing…", color = Mist)
                    running || GetSongs.total.value > 0 && GetSongs.done.value + GetSongs.failed.value > 0 -> {
                        val t = GetSongs.total.value.coerceAtLeast(1)
                        val n = GetSongs.done.value + GetSongs.failed.value
                        Text(if (running) "Copying $n of $t…" else "Copied ${GetSongs.done.value} of $t", color = TextHi)
                        LinearProgressIndicator(progress = { n / t.toFloat() }, color = Coral,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        if (GetSongs.failed.value > 0) Text("${GetSongs.failed.value} couldn't be copied", color = Amber)
                        GetSongs.note.value?.let { Text(it, color = Amber) }
                        Text("Into ${GetSongs.FOLDER}. Keep Drift open until it's done.", color = Mist,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    list.isEmpty() -> Text("You already have all of ${server.name}'s songs.", color = Mist)
                    else -> {
                        Text("${list.size} songs on ${server.name} aren't on this phone.", color = Mist)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                if (picked.size == list.size) picked.clear() else { picked.clear(); picked.addAll(list.map { it.key }) }
                            }) { Text(if (picked.size == list.size) "Select none" else "Select all", color = Foam) }
                        }
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                            items(list, key = { it.key }) { t ->
                                val on = t.key in picked
                                Row(
                                    Modifier.fillMaxWidth().clickable { if (on) picked.remove(t.key) else picked.add(t.key) },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked = on, onCheckedChange = null,
                                        colors = CheckboxDefaults.colors(checkedColor = Coral, checkmarkColor = Ink, uncheckedColor = Mist))
                                    Column(Modifier.weight(1f).padding(start = 8.dp, top = 4.dp, bottom = 4.dp)) {
                                        Text(t.title, color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(t.artist.ifEmpty { "Unknown artist" }, color = Mist, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        Text("Copies go to ${GetSongs.FOLDER}. Wi-Fi only.", color = Mist, style = MaterialTheme.typography.bodySmall)
                        if (hidden) Text("Drift is set to one folder, so these won't show until you pick All folders.",
                            color = Amber, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            when {
                running -> TextButton(onClick = { GetSongs.stop() }) { Text("Stop", color = Danger) }
                picked.isNotEmpty() && GetSongs.done.value + GetSongs.failed.value == 0 -> TextButton(onClick = {
                    if (!Offline.unmetered(context)) { error = "Connect to Wi-Fi first"; return@TextButton }
                    GetSongs.start(context, list.filter { it.key in picked }) { Catalog.invalidate(); onChanged() }
                }) { Text("Get ${picked.size} (${bytes / (1024 * 1024)} MB)", color = Coral) }
                else -> {}
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (running) "Hide" else "Close", color = Mist) } },
    )
}

private val Danger = androidx.compose.ui.graphics.Color(0xFFE5484D)
