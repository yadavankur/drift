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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.OutlinedFlag
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.PlaylistAddCheck
import androidx.compose.material.icons.rounded.VolumeUp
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
    onEditTags: (() -> Unit)? = null,
    onTrim: (() -> Unit)? = null,
    quickList: Pair<String, Boolean>? = null,
    onQuickList: () -> Unit = {},
    flagged: Boolean? = null,
    onFlag: () -> Unit = {},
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
                        // Not again if the line above already shows it.
                        track.album.takeIf { it.isNotBlank() && !track.subtitle.contains("($it)") }?.let { "Album: $it" },
                        track.folder.trim('/').takeIf { it.isNotBlank() && !track.subtitle.contains("/${it.substringAfterLast('/')}/") }?.let { "Folder: $it" },
                    )
                    more.forEach { Text(it, color = Mist.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            MenuItem(Icons.Rounded.QueuePlayNext, "Play next") { onPlayNext(); onDismiss() }
            if (onRemoveFromQueue == null) MenuItem(Icons.Rounded.QueueMusic, "Add to queue") { onAddToQueue(); onDismiss() }
            // One tap for the list you last added to (#49). Already there: it just says so.
            quickList?.let { (name, inIt) ->
                MenuItem(
                    if (inIt) Icons.Rounded.PlaylistAddCheck else Icons.Rounded.PlaylistAdd,
                    if (inIt) "In $name" else "Add to $name",
                    tint = if (inIt) Foam else TextHi,
                ) { onQuickList(); onDismiss() }
            }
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
            if (onEditTags != null) MenuItem(Icons.Rounded.Edit, "Edit tags…") { onDismiss(); onEditTags() }
            if (onTrim != null) MenuItem(Icons.Rounded.ContentCut, "Trim…") { onDismiss(); onTrim() }
            // Flag it to deal with later (#54).
            if (flagged != null) MenuItem(
                if (flagged) Icons.Rounded.Flag else Icons.Rounded.OutlinedFlag,
                if (flagged) "Unflag" else "Flag for later",
                tint = if (flagged) Amber else TextHi,
            ) { onFlag(); onDismiss() }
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
    onSleep: ((Int) -> Unit)? = null,
    onWake: ((Int, Int, Timers.Days) -> Unit)? = null,
    onClearWake: () -> Unit = {},
    onEditTags: (() -> Unit)? = null,
    onSetOwner: ((Int?) -> Unit)? = null,
) {
    var mode by remember { mutableStateOf("menu") }
    when (mode) {
        "owner" -> AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = Deep,
            title = { Text("Whose list is \u201C${playlist.name}\u201D?", color = TextHi) },
            text = {
                Column {
                    (0 until Profiles.LISTENERS).forEach { i ->
                        TextButton(onClick = { onSetOwner?.invoke(i); onDismiss() }) {
                            Text(Profiles.name(i), color = if (playlist.owner == i) Coral else TextHi)
                        }
                    }
                    TextButton(onClick = { onSetOwner?.invoke(null); onDismiss() }) {
                        Text("No one", color = if (playlist.owner == null) Coral else Mist)
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mist) } },
        )
        "sleep" -> SleepDialog(playlist.name, onSleep = { onSleep?.invoke(it); onDismiss() }, onDismiss = onDismiss)
        "wake" -> WakeDialog(
            playlist.name,
            onSet = { h, m, d -> onWake?.invoke(h, m, d); onDismiss() },
            onClear = { onClearWake(); onDismiss() },
            onDismiss = onDismiss,
        )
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
                    if (onSetOwner != null && !playlist.isAnyFavourites) TextButton(onClick = { mode = "owner" }) {
                        Text("👤  Owner: ${playlist.owner?.let { Profiles.name(it) } ?: "no one"}", color = Foam)
                    }
                    if (onEditRules != null) TextButton(onClick = { onDismiss(); onEditRules() }) { Text("Edit rules", color = Foam) }
                    if (onEditTags != null) TextButton(onClick = { onDismiss(); onEditTags() }) { Text("✎  Edit tags of all songs", color = Foam) }
                    if (onSleep != null) TextButton(onClick = { mode = "sleep" }) { Text("🌙  Sleep timer", color = Foam) }
                    if (onWake != null) TextButton(onClick = { mode = "wake" }) {
                        val w = Timers.wake.value
                        Text(
                            if (w != null && w.listName == playlist.name) "⏰  Wake-up: ${Timers.clock(w.hour, w.minute)}" else "⏰  Wake up to this",
                            color = Foam,
                        )
                    }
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
    onPlayNext: (Int) -> Unit = {},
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
                // Swipe left: take it out of the queue. Swipe right: play it next (#47). Never touches playlists.
                val swipe = androidx.compose.material3.rememberSwipeToDismissBoxState(
                    confirmValueChange = { v ->
                        when (v) {
                            androidx.compose.material3.SwipeToDismissBoxValue.EndToStart -> onRemove(e.index)
                            androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd -> onPlayNext(e.index)
                            else -> {}
                        }
                        false // the list itself updates; snap the row back
                    },
                )
                androidx.compose.material3.SwipeToDismissBox(
                    state = swipe,
                    enableDismissFromStartToEnd = !isCurrent && pos != currentPos + 1,
                    enableDismissFromEndToStart = !isCurrent,
                    backgroundContent = {
                        val toLeft = swipe.dismissDirection == androidx.compose.material3.SwipeToDismissBoxValue.EndToStart
                        val toRight = swipe.dismissDirection == androidx.compose.material3.SwipeToDismissBoxValue.StartToEnd
                        Row(
                            Modifier
                                .fillMaxSize()
                                .background(
                                    when {
                                        toLeft -> Danger.copy(alpha = 0.25f)
                                        toRight -> Foam.copy(alpha = 0.20f)
                                        else -> Color.Transparent
                                    },
                                )
                                .padding(horizontal = 24.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = if (toLeft) Arrangement.End else Arrangement.Start,
                        ) {
                            if (toRight) Text("Play next", color = Foam, fontWeight = FontWeight.Bold)
                            if (toLeft) Text("Remove", color = Danger, fontWeight = FontWeight.Bold)
                        }
                    },
                ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Deep)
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

/** Sleep timer (#14): shuffle this list, fade out and stop. */
@Composable
fun SleepDialog(name: String, onSleep: (Int) -> Unit, onDismiss: () -> Unit) {
    val ends = Timers.sleepEnds.value
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text("🌙  Sleep timer", color = TextHi) },
        text = {
            Column {
                Text(
                    "Shuffles \u201C$name\u201D, then fades out and stops. These plays don't teach your shuffle.",
                    color = Mist,
                )
                if (ends != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (ends == Timers.AFTER_SONG.toLong()) "On: stops after this song"
                        else "On: stops at ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(ends))}",
                        color = Amber,
                    )
                }
                Spacer(Modifier.height(8.dp))
                listOf(15, 30, 45, 60).forEach { m ->
                    TextButton(onClick = { onSleep(m) }) { Text("$m minutes", color = TextHi) }
                }
                TextButton(onClick = { onSleep(Timers.AFTER_SONG) }) { Text("After one song", color = TextHi) }
            }
        },
        confirmButton = {
            if (ends != null) TextButton(onClick = { onSleep(Timers.CANCEL) }) { Text("Turn off", color = Coral) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mist) } },
    )
}

/** Wake-up (#30): at the set time, this list shuffles, fading in. One wake-up at a time. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WakeDialog(name: String, onSet: (Int, Int, Timers.Days) -> Unit, onClear: () -> Unit, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val current = Timers.wake.value
    val state = androidx.compose.material3.rememberTimePickerState(
        initialHour = current?.hour ?: 7,
        initialMinute = current?.minute ?: 0,
        is24Hour = android.text.format.DateFormat.is24HourFormat(context),
    )
    var days by remember { mutableStateOf(current?.days ?: Timers.Days.WEEKDAYS) }
    val allowed = Timers.canWake(context)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text("⏰  Wake up to \u201C$name\u201D", color = TextHi) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (current != null) {
                    Text(
                        "Set: ${Timers.clock(current.hour, current.minute)}, ${current.days.label.lowercase()}, with \u201C${current.listName}\u201D." +
                            if (current.listName != name) " Setting it here moves it." else "",
                        color = Amber,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                androidx.compose.material3.TimeInput(state = state)
                Row {
                    Timers.Days.values().forEach { d ->
                        TextButton(onClick = { days = d }) {
                            Text(d.label, color = if (d == days) Coral else Mist, fontWeight = if (d == days) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
                Text("Fades in over 45 seconds. These plays don't teach your shuffle.", color = Mist)
                if (!allowed) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                    .setData(android.net.Uri.parse("package:${context.packageName}")),
                            )
                        }
                    }) { Text("Allow Drift to set alarms (needed to wake on time)", color = Coral) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSet(state.hour, state.minute, days) }) { Text("Set", color = Coral) } },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = onClear) { Text("Remove", color = Danger) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = Mist) }
            }
        },
    )
}

/**
 * Edit tags (#22) for one song (current values filled in) or many (values they share filled in;
 * only fields you change are written).
 */
@Composable
fun TagDialog(tracks: List<Track>, onSave: (Map<FileEdit.Field, String>) -> Unit, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val single = tracks.size == 1
    val values = remember { androidx.compose.runtime.mutableStateMapOf<FileEdit.Field, String>() }
    val dirty = remember { androidx.compose.runtime.mutableStateListOf<FileEdit.Field>() }
    var loading by remember { mutableStateOf(single) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (single) {
            val read = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { FileEdit.readTags(context, tracks[0]) }.getOrNull()
            }
            read?.forEach { (k, v) -> if (k !in dirty) values[k] = v }
            loading = false
        } else {
            tracks.map { it.artist }.distinct().singleOrNull()?.let { values[FileEdit.Field.ARTIST] = it }
            tracks.map { it.album }.distinct().singleOrNull()?.let { values[FileEdit.Field.ALBUM] = it }
        }
    }
    val fields = if (single) FileEdit.Field.values().toList()
    else FileEdit.Field.values().filter { it != FileEdit.Field.TITLE && it != FileEdit.Field.TRACK }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = {
            Text(if (single) "Edit tags" else "Edit tags of ${tracks.size} songs", color = TextHi)
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    if (single) tracks[0].fileName
                    else "Only the fields you change are written. Leave a field alone to keep each song's own.",
                    color = Mist,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (loading) Text("Reading tags…", color = Mist)
                fields.forEach { f ->
                    androidx.compose.material3.OutlinedTextField(
                        value = values[f].orEmpty(),
                        onValueChange = { values[f] = it; if (f !in dirty) dirty.add(f) },
                        label = { Text(f.label) },
                        singleLine = true,
                        keyboardOptions = if (f == FileEdit.Field.YEAR || f == FileEdit.Field.TRACK)
                            androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                        else androidx.compose.foundation.text.KeyboardOptions.Default,
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextHi, unfocusedTextColor = TextHi,
                            focusedBorderColor = Coral, focusedLabelColor = Coral, cursorColor = Coral,
                        ),
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = dirty.isNotEmpty(),
                onClick = { onSave(dirty.associateWith { values[it].orEmpty() }) },
            ) { Text("Save", color = if (dirty.isNotEmpty()) Coral else Mist) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mist) } },
    )
}

private fun clockMs(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d.%d".format(s / 60, s % 60, (ms % 1000) / 100)
}

/**
 * Trim the file itself (#17): pick where the song starts and ends. When it's the song playing,
 * "now" buttons take the current spot, and you can listen to each edge before saving.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrimDialog(
    track: Track,
    isCurrent: Boolean,
    positionMs: Long,
    hasOriginal: Boolean,
    onSeek: (Long) -> Unit,
    onTrim: (Long, Long) -> Unit,
    onRestore: () -> Unit,
    onDismiss: () -> Unit,
) {
    val dur = track.durationMs.coerceAtLeast(1L)
    var range by remember { mutableStateOf(0f..dur.toFloat()) }
    val start = range.start.toLong()
    val end = range.endInclusive.toLong()
    val changed = start > 0 || end < dur
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text("Trim", color = TextHi) },
        text = {
            Column {
                Text(track.title, color = Mist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.RangeSlider(
                    value = range,
                    onValueChange = { range = it },
                    valueRange = 0f..dur.toFloat(),
                    colors = androidx.compose.material3.SliderDefaults.colors(thumbColor = Coral, activeTrackColor = Coral),
                )
                Row {
                    Text("Start ${clockMs(start)}", color = TextHi, modifier = Modifier.weight(1f))
                    Text("End ${clockMs(end)}", color = TextHi)
                }
                Text("New length ${clockMs(end - start)} (was ${clockMs(dur)})", color = Mist, style = MaterialTheme.typography.bodySmall)
                if (isCurrent) {
                    Spacer(Modifier.height(4.dp))
                    Row {
                        TextButton(onClick = { range = minOf(positionMs, end - 1000).coerceAtLeast(0).toFloat()..range.endInclusive }) {
                            Text("Start = now", color = Foam)
                        }
                        TextButton(onClick = { range = range.start..maxOf(positionMs, start + 1000).coerceAtMost(dur).toFloat() }) {
                            Text("End = now", color = Foam)
                        }
                    }
                    Row {
                        // Listen to each edge before cutting (#51).
                        androidx.compose.material3.OutlinedButton(onClick = { onSeek(start) }) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = Foam, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Start", color = Foam)
                        }
                        Spacer(Modifier.width(8.dp))
                        androidx.compose.material3.OutlinedButton(onClick = { onSeek((end - 5000).coerceAtLeast(start)) }) {
                            Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = Foam, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("End", color = Foam)
                        }
                    }
                } else {
                    Spacer(Modifier.height(4.dp))
                    Text("Tip: play the song first to set the points by ear.", color = Mist, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "This changes the file itself. Drift keeps the original so you can restore it.",
                    color = Mist, style = MaterialTheme.typography.bodySmall,
                )
                if (hasOriginal) TextButton(onClick = onRestore) { Text("Restore the original", color = Amber) }
            }
        },
        confirmButton = {
            TextButton(enabled = changed && end - start >= 1000, onClick = { onTrim(start, end) }) {
                Text("Trim", color = if (changed) Coral else Mist)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mist) } },
    )
}
