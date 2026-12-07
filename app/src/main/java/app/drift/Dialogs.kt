package app.drift

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

private val Danger = Color(0xFFFF6B6B)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackMenu(
    track: Track,
    isFavourite: Boolean,
    fromPlaylist: Playlist?,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onFavourite: () -> Unit,
    onInfo: () -> Unit,
    onRemoveFromPlaylist: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit = {},
    nudge: Int = 0,
    onNudge: (Int) -> Unit = {},
    score: Double? = null,
    onRemoveFromQueue: (() -> Unit)? = null,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Deep) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TrackArt(track.title, 44.dp, corner = 10.dp, art = track.art)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(track.title, color = TextHi, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.subtitle, color = Mist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // The full details: every artist, the album tag and the folder.
                    val more = listOfNotNull(
                        track.artist.takeIf { it.isNotBlank() && it != track.subtitle.substringBefore(" (").substringBefore(" /") }?.let { "Artists: $it" },
                        track.album.takeIf { it.isNotBlank() }?.let { "Album: $it" },
                        track.folder.trim('/').takeIf { it.isNotBlank() }?.let { "Folder: $it" },
                    )
                    more.forEach { Text(it, color = Mist.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            MenuItem(Icons.Rounded.QueuePlayNext, "Play next") { onPlayNext(); onDismiss() }
            if (onRemoveFromQueue == null) MenuItem(Icons.Rounded.QueueMusic, "Add to queue") { onAddToQueue(); onDismiss() }
            MenuItem(Icons.Rounded.PlaylistAdd, "Add to playlist…") { onDismiss(); onAddToPlaylist() }
            MenuItem(
                if (isFavourite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (isFavourite) "Remove from Favourites" else "Add to Favourites",
                tint = if (isFavourite) Coral else TextHi,
            ) { onFavourite(); onDismiss() }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 12.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Tune, contentDescription = null, tint = TextHi)
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f)) {
                    Text("Nudge", color = TextHi, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        score?.let { "Score ×${"%.2f".format(it)} · push it up or down" } ?: "Push it up or down in shuffle",
                        color = Mist, style = MaterialTheme.typography.bodySmall,
                    )
                }
                IconButton(onClick = { onNudge(-1) }) { Icon(Icons.Rounded.Remove, contentDescription = "Nudge down", tint = TextHi) }
                Text(
                    if (nudge > 0) "+$nudge" else "$nudge",
                    color = if (nudge == 0) Mist else Amber,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(onClick = { onNudge(1) }) { Icon(Icons.Rounded.Add, contentDescription = "Nudge up", tint = TextHi) }
            }
            MenuItem(Icons.Rounded.Info, "Information") { onDismiss(); onInfo() }
            MenuItem(Icons.Rounded.Edit, "Rename file…") { onDismiss(); onRename() }
            if (onRemoveFromQueue != null) {
                MenuItem(Icons.Rounded.RemoveCircleOutline, "Remove from queue") { onRemoveFromQueue(); onDismiss() }
            }
            if (fromPlaylist != null) {
                MenuItem(Icons.Rounded.RemoveCircleOutline, "Remove from ${fromPlaylist.name}") {
                    onRemoveFromPlaylist(); onDismiss()
                }
            }
            MenuItem(Icons.Rounded.Delete, "Delete from phone", tint = Danger) { confirmDelete = true }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = Deep,
            title = { Text("Delete this file?", color = TextHi) },
            text = { Text("\"${track.fileName}\" will be removed from your phone.", color = Mist) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDismiss()
                    onDelete()
                }) { Text("Delete", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = Mist) } },
        )
    }
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, tint: Color = TextHi, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Spacer(Modifier.width(20.dp))
        Text(label, color = tint, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun PlaylistPicker(
    playlists: List<Playlist>,
    onPick: (Playlist) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text("Add to playlist", color = TextHi) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(playlists.filter { !it.isSearch }, key = { it.id }) { p ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onPick(p) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlaylistArt(p, 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(p.name, color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onNew) { Text("New playlist", color = Coral, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mist) } },
    )
}

@Composable
fun NameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    placeholder: String = "Playlist name",
) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text(title, color = TextHi) },
        text = {
            TextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text(placeholder, color = Mist) },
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
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) {
                Text(confirmLabel, color = if (name.isNotBlank()) Coral else Mist, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mist) } },
    )
}

@Composable
fun PlaylistOptions(
    playlist: Playlist,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    onEditRules: (() -> Unit)? = null,
) {
    var mode by remember { mutableStateOf("menu") }
    when (mode) {
        "rename" -> NameDialog(
            title = if (playlist.isAnyFavourites) "Rename listener" else "Rename playlist",
            initial = playlist.name,
            confirmLabel = "Save",
            onConfirm = { onRename(it); onDismiss() },
            onDismiss = onDismiss,
        )
        "delete" -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = Deep,
            title = { Text("Delete \"${playlist.name}\"?", color = TextHi) },
            text = { Text("The playlist goes, your music files stay.", color = Mist) },
            confirmButton = { TextButton(onClick = { onDelete(); onDismiss() }) { Text("Delete", color = Danger) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mist) } },
        )
        else -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = Deep,
            title = { Text(playlist.name, color = TextHi) },
            text = {
                Column {
                    Text(
                        (playlist.ruleGroup?.let { Smart.format(it) } ?: "${playlist.entries.size} tracks") +
                            if (playlist.isAnyFavourites) "\n${playlist.name}'s ♥ Favourites. Renaming it renames ${playlist.name}." else "",
                        color = Mist,
                    )
                    if (onEditRules != null) TextButton(onClick = { onDismiss(); onEditRules() }) { Text("Edit rules", color = Foam) }
                }
            },
            confirmButton = { TextButton(onClick = { mode = "rename" }) { Text("Rename", color = Coral) } },
            dismissButton = {
                if (!playlist.isAnyFavourites) TextButton(onClick = { mode = "delete" }) { Text("Delete", color = Danger) }
            },
        )
    }
}

@Composable
fun InfoDialog(
    track: Track,
    extra: List<Pair<String, String>> = emptyList(),
    onDelete: (() -> Unit)? = null,
    onShowFolder: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    val added = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(track.addedSec * 1000))
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text(track.title, color = TextHi, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                InfoRow("File", track.fileName)
                InfoRow("Folder", track.folder.ifEmpty { "/" })
                InfoRow("Length", formatTime(track.durationMs))
                InfoRow("Size", formatSize(track.sizeBytes))
                InfoRow("Format", track.mime.substringAfter('/').uppercase())
                InfoRow("Added", added)
                extra.forEach { (k, v) -> InfoRow(k, v) }
                if (onShowFolder != null || onDelete != null) {
                    Row(Modifier.padding(top = 8.dp)) {
                        if (onShowFolder != null) TextButton(onClick = onShowFolder) { Text("Show in folder", color = Foam) }
                        if (onDelete != null) TextButton(onClick = {
                            // Android 11+ shows its own confirmation; older phones get ours.
                            if (android.os.Build.VERSION.SDK_INT >= 30) onDelete() else confirm = true
                        }) { Text("Delete file…", color = Danger) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done", color = Coral) } },
    )
    if (confirm && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = Deep,
            title = { Text("Delete this file?", color = TextHi) },
            text = { Text("${track.fileName} will be removed from your phone, not just from Drift.", color = Mist) },
            confirmButton = { TextButton(onClick = { confirm = false; onDelete() }) { Text("Delete", color = Danger) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel", color = Mist) } },
        )
    }
}

/** Opens the song's folder in the phone's file manager, where one understands the request. */
fun showFolder(context: android.content.Context, t: Track) {
    val path = t.folder.trimEnd('/')
    val doc = android.provider.DocumentsContract.buildDocumentUri(
        "com.android.externalstorage.documents", "primary:$path",
    )
    val tries = listOf(
        android.content.Intent(android.content.Intent.ACTION_VIEW)
            .setDataAndType(doc, android.provider.DocumentsContract.Document.MIME_TYPE_DIR),
        android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(doc, "resource/folder"),
    )
    for (i in tries) {
        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (runCatching { context.startActivity(i) }.isSuccess) return
    }
    android.widget.Toast.makeText(context, "No file manager could open ${t.folder}", android.widget.Toast.LENGTH_SHORT).show()
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(Modifier.padding(vertical = 5.dp)) {
        Text(label, color = Mist, style = MaterialTheme.typography.labelMedium)
        Text(value, color = TextHi)
    }
}

@Composable
fun FolderDialog(
    folders: List<Pair<String, Int>>,
    selected: String?,
    total: Int,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text("Base folder", color = TextHi) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item(key = "__all") { FolderRow("All folders", total, 0, selected == null) { onPick(null) } }
                items(folders, key = { it.first }) { (f, n) ->
                    val depth = f.trimEnd('/').count { it == '/' }
                    val name = f.trimEnd('/').substringAfterLast('/')
                    FolderRow(name, n, depth, selected.equals(f, ignoreCase = true)) { onPick(f) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = Mist) } },
    )
}

@Composable
private fun FolderRow(name: String, count: Int, depth: Int, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Coral.copy(alpha = 0.15f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = (8 + depth * 16).dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            name,
            color = if (selected) Coral else TextHi,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text("$count", color = Mist, style = MaterialTheme.typography.labelMedium)
    }
}


/** One row of the play queue: its index in the player, and the track (if still on the phone). */
data class QueueEntry(val index: Int, val track: Track?)

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun QueueSheet(
    entries: List<QueueEntry>,
    currentPos: Int,
    isPlaying: Boolean,
    onJump: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMenu: (Int, Track) -> Unit = { _, _ -> },
    onDismiss: () -> Unit,
) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (currentPos - 2).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Deep) {
        Text(
            "Queue · ${entries.size} tracks",
            color = TextHi,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        LazyColumn(state = state, modifier = Modifier.navigationBarsPadding()) {
            itemsIndexed(entries, key = { _, e -> e.index }) { pos, e ->
                val isCurrent = pos == currentPos
                val title = e.track?.title ?: "Missing track"
                Row(
                    Modifier
                        .fillMaxWidth()
                        .alpha(if (pos < currentPos) 0.5f else 1f)
                        .background(if (isCurrent) Coral.copy(alpha = 0.10f) else Color.Transparent)
                        .combinedClickable(
                            onClick = { onJump(e.index) },
                            onLongClick = { e.track?.let { onMenu(e.index, it) } },
                        )
                        .padding(start = 20.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrackArt(title, 40.dp, corner = 10.dp, art = e.track?.art)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            title,
                            color = if (isCurrent) Coral else TextHi,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            when {
                                isCurrent -> "Now playing"
                                pos == currentPos + 1 -> "Up next"
                                pos < currentPos -> "Played"
                                else -> e.track?.subtitle ?: ""
                            },
                            color = Mist,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                        )
                    }
                    if (isCurrent) {
                        Equalizer(Coral, isPlaying, Modifier.padding(horizontal = 15.dp))
                    } else {
                        IconButton(onClick = { onRemove(e.index) }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove from queue", tint = Mist)
                        }
                    }
                }
            }
        }
    }
}


@Composable
fun SaveSearchDialog(
    query: String,
    countFor: (Boolean) -> Int,
    onSave: (String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(query) }
    var whole by remember { mutableStateOf(false) }
    val count = countFor(whole)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text("Save search as playlist", color = TextHi) },
        text = {
            Column {
                TextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    placeholder = { Text("Playlist name", color = Mist) },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Ink,
                        unfocusedContainerColor = Ink,
                        cursorColor = Coral,
                        focusedIndicatorColor = Coral,
                        focusedTextColor = TextHi,
                        unfocusedTextColor = TextHi,
                    ),
                )
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Whole word only", color = TextHi)
                        Text(
                            "\"$query\" won't match inside other words",
                            color = Mist,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Switch(
                        checked = whole,
                        onCheckedChange = { whole = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ink),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(if (count == 1) "1 track matches" else "$count tracks match", color = Foam)
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name, whole) }, enabled = name.isNotBlank()) {
                Text("Save", color = if (name.isNotBlank()) Coral else Mist, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mist) } },
    )
}
