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
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class AutoKind { Recent, Top, History, Rare }

/** Playlists the app builds by itself; not editable. */
data class AutoList(val id: String, val name: String, val kind: AutoKind, val tracks: List<Track>, val hint: String)

@Composable
fun IconTile(icon: ImageVector, colors: List<Color>, size: Dp) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(colors)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Ink, modifier = Modifier.size(size * 0.45f))
    }
}

@Composable
fun PlaylistArt(p: Playlist, size: Dp) = when {
    p.isFavourites -> IconTile(Icons.Rounded.Favorite, listOf(Coral, Amber), size)
    p.isAnyFavourites -> IconTile(Icons.Rounded.Favorite, listOf(Foam, Color(0xFF8E7CFF)), size)
    p.isSearch -> IconTile(Icons.Rounded.Search, listOf(Foam, Color(0xFF4A90E2)), size)
    else -> TrackArt(p.name, size)
}

@Composable
fun AutoArt(kind: AutoKind, size: Dp) = when (kind) {
    AutoKind.Recent -> IconTile(Icons.Rounded.NewReleases, listOf(Foam, Amber), size)
    AutoKind.Top -> IconTile(Icons.Rounded.TrendingUp, listOf(Color(0xFFB388FF), Coral), size)
    AutoKind.History -> IconTile(Icons.Rounded.History, listOf(Color(0xFF8A93A8), Foam), size)
    AutoKind.Rare -> IconTile(Icons.Rounded.ThumbDown, listOf(Color(0xFF6B7280), Color(0xFFFF6B6B)), size)
}

@Composable
private fun ListRow(
    art: @Composable () -> Unit,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onMore: (() -> Unit)?,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 20.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        art()
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = TextHi, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Mist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onMore != null) {
            IconButton(onClick = onMore) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "Options", tint = Mist)
            }
        } else {
            Spacer(Modifier.width(48.dp))
        }
    }
}

private fun count(n: Int) = if (n == 1) "1 track" else "$n tracks"

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        color = Coral,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
fun PlaylistList(
    playlists: List<Playlist>,
    autos: List<AutoList>,
    countOf: (Playlist) -> Int,
    onOpen: (String) -> Unit,
    onEdit: (Playlist) -> Unit,
    onNew: () -> Unit,
    onNewRules: () -> Unit = {},
    query: String = "",
    songMatches: Int = 0,
    onSongs: () -> Unit = {},
) {
    // The search box filters the lists by name; songs that match are one tap away (#34).
    val q = query.trim().lowercase()
    fun hit(name: String) = q.isEmpty() || name.lowercase().contains(q)
    val fav = playlists.firstOrNull { it.isFavourites }?.takeIf { hit(it.name) }
    val mine = playlists.filter { !it.isFavourites && hit(it.name) }
    val autos = autos.filter { hit(it.name) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        if (q.isNotEmpty()) {
            item(key = "songs") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onSongs)
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = Foam, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (songMatches == 0) "No songs match \"${query.trim()}\""
                        else "Songs matching \"${query.trim()}\" · $songMatches",
                        color = Foam,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (q.isEmpty() || fav != null || autos.isNotEmpty()) item(key = "smart") { SectionLabel("Made for you") }
        if (fav != null) {
            item(key = fav.id) {
                ListRow({ PlaylistArt(fav, 52.dp) }, fav.name, count(countOf(fav)), { onOpen(fav.id) }, null)
            }
        }
        items(autos, key = { it.id }) { a ->
            ListRow({ AutoArt(a.kind, 52.dp) }, a.name, "${count(a.tracks.size)} · ${a.hint}", { onOpen(a.id) }, null)
        }
        item(key = "mine") { SectionLabel("Your playlists") }
        if (q.isEmpty()) item(key = "new") {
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
                Column {
                    Text("New curated playlist", color = Coral, fontWeight = FontWeight.SemiBold)
                    Text("You pick the songs", color = Mist, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (q.isEmpty()) item(key = "new-rules") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onNewRules)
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
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = Foam, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("New rule playlist", color = Foam, fontWeight = FontWeight.SemiBold)
                    Text("Builds itself from rules, by hand, from a template or with AI", color = Mist, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        items(mine, key = { it.id }) { p ->
            val sub = p.ruleGroup?.let { "${Smart.format(it)} · ${count(countOf(p))}" } ?: count(countOf(p))
            ListRow({ PlaylistArt(p, 52.dp) }, p.name, sub, { onOpen(p.id) }, { onEdit(p) })
        }
    }
}

@Composable
fun PlaylistDetail(
    title: String,
    subtitle: String,
    art: @Composable () -> Unit,
    tracks: List<Track>,
    currentId: String?,
    isPlaying: Boolean,
    onBack: () -> Unit,
    onEdit: (() -> Unit)?,
    onPlay: (Int) -> Unit,
    onShuffle: () -> Unit,
    onMenu: (Track) -> Unit,
    emptyText: String,
    onContinue: (() -> Unit)? = null,
    groupOf: ((Track) -> String)? = null,
    subtitleOf: ((Track) -> String)? = null,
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
            art()
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = TextHi,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(subtitle, color = Mist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (onEdit != null) {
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
                onClick = { onPlay(0) },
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
            // Pick up this list where you left it: same song, same spot, then shuffle on (#13).
            if (onContinue != null) {
                TextButton(onClick = onContinue) {
                    Text("Continue", color = Foam, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (tracks.isEmpty()) {
            Text(emptyText, color = Mist, modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp))
        } else {
            TrackList(
                tracks, grouped = false, currentId = currentId, isPlaying = isPlaying,
                onPlay = onPlay, onMenu = onMenu, groupOf = groupOf, subtitleOf = subtitleOf,
            )
        }
    }
}
