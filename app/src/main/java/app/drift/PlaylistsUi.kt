package app.drift

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun PlaylistArt(p: Playlist, size: Dp) {
    if (p.isFavourites) {
        Box(
            Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(Coral, Amber))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Ink, modifier = Modifier.size(size * 0.45f))
        }
    } else {
        TrackArt(p.name, size)
    }
}

@Composable
fun PlaylistList(
    playlists: List<Playlist>,
    countOf: (Playlist) -> Int,
    onOpen: (Playlist) -> Unit,
    onEdit: (Playlist) -> Unit,
    onNew: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        item(key = "new") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onNew)
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Deep),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = Coral, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(14.dp))
                Text("New playlist", color = Coral, fontWeight = FontWeight.SemiBold)
            }
        }
        items(playlists, key = { it.id }) { p ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(p) }
                    .padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlaylistArt(p, 52.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, color = TextHi, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val n = countOf(p)
                    Text(if (n == 1) "1 track" else "$n tracks", color = Mist, style = MaterialTheme.typography.bodySmall)
                }
                if (!p.isFavourites) {
                    IconButton(onClick = { onEdit(p) }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "Playlist options", tint = Mist)
                    }
                }
            }
        }
    }
}

@Composable
fun PlaylistDetail(
    playlist: Playlist,
    tracks: List<Track>,
    currentId: String?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onPlay: (Int) -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onMenu: (Track) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = TextHi)
            }
            PlaylistArt(playlist, 56.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    playlist.name,
                    color = TextHi,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (tracks.size == 1) "1 track" else "${tracks.size} tracks",
                    color = Mist,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (!playlist.isFavourites) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Playlist options", tint = Mist)
                }
            }
        }
        Row(
            Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onPlayAll,
                enabled = tracks.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Play", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(onClick = onShuffle, enabled = tracks.isNotEmpty()) {
                Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = Coral)
                Spacer(Modifier.width(6.dp))
                Text("Shuffle", color = Coral)
            }
        }
        if (tracks.isEmpty()) {
            Text(
                "Nothing here yet. Tap ⋮ on any track and choose Add to playlist.",
                color = Mist,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
            )
        } else {
            TrackList(tracks, grouped = false, currentId = currentId, isPlaying = isPlaying, onPlay = onPlay, onMenu = onMenu)
        }
    }
}
