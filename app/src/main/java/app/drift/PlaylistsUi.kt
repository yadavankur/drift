package app.drift

import androidx.compose.material.icons.rounded.Flag
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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

enum class AutoKind { Recent, Top, History, Rare, Flagged }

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
    AutoKind.Flagged -> IconTile(Icons.Rounded.Flag, listOf(Amber, Color(0xFFFF6B6B)), size)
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

/** One built-in list as a compact tile: icon left, name and count beside it (#52). */
@Composable
private fun ListTile(art: @Composable () -> Unit, title: String, subtitle: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Deep)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        art()
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, color = TextHi, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, color = Mist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private data class TileItem(val id: String, val title: String, val subtitle: String, val art: @Composable () -> Unit)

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
    onShuffleMine: () -> Unit = {},
) {
    // The search box filters the lists by name; songs that match are one tap away (#34).
    val q = query.trim().lowercase()
    fun hit(name: String) = q.isEmpty() || name.lowercase().contains(q)
    val fav = playlists.firstOrNull { it.isFavourites }
    // The built-in lists: four in a 2×2 grid, the rest hidden until the chevron flattens the grid (#52).
    val shown = setOf(AutoKind.Recent, AutoKind.Top, AutoKind.History)
    fun tileOf(a: AutoList) = TileItem(a.id, a.name, count(a.tracks.size)) { AutoArt(a.kind, 36.dp) }
    val primary = buildList {
        fav?.let { f -> add(TileItem(f.id, f.name, count(countOf(f))) { PlaylistArt(f, 36.dp) }) }
        autos.filter { it.kind in shown }.forEach { add(tileOf(it)) }
    }.filter { hit(it.title) }
    val hidden = autos.filter { it.kind !in shown }.map { tileOf(it) }.filter { hit(it.title) }
    var flat by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val mine = playlists.filter { it.isMine && !it.isFavourites && hit(it.name) }
    val others = playlists.filter { !it.isMine && !it.isFavourites && hit(it.name) }
    val ownerLabel = { p: Playlist ->
        when (val o = p.ownerIndex) {
            null -> "No owner"
            else -> Profiles.name(o)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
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
        if (primary.isNotEmpty() || hidden.isNotEmpty()) {
            item(key = "smart") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(end = 16.dp)) {
                    Box(Modifier.weight(1f)) { SectionLabel("Made for you") }
                    if (q.isEmpty() && autos.any { it.kind !in shown }) {
                        MoreChevron(flat, autos.count { it.kind !in shown }, Modifier.padding(top = 12.dp)) { flat = !flat }
                    }
                }
            }
            if (!flat && q.isEmpty()) {
                // 2×2 grid.
                primary.chunked(2).forEachIndexed { r, pair ->
                    item(key = "grid$r") {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            pair.forEachIndexed { k, t ->
                                if (k == 1) Spacer(Modifier.width(10.dp))
                                ListTile(t.art, t.title, t.subtitle, { onOpen(t.id) }, Modifier.weight(1f))
                            }
                            if (pair.size == 1) { Spacer(Modifier.width(10.dp)); Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            } else {
                // Flattened: one row you can scroll sideways, with the hidden lists showing too.
                item(key = "row") {
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 5.dp),
                    ) {
                        items(primary + hidden, key = { it.id }) { t ->
                            ListTile(t.art, t.title, t.subtitle, { onOpen(t.id) }, Modifier.width(170.dp))
                        }
                    }
                }
            }
        }
        item(key = "mine") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(end = 12.dp)) {
                Box(Modifier.weight(1f)) { SectionLabel("Your playlists") }
                if (!Profiles.isGuest()) {
                    TextButton(onClick = onShuffleMine, modifier = Modifier.padding(top = 12.dp)) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = Coral, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Shuffle all", color = Coral, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        if (q.isEmpty()) item(key = "new") {
            // Two small buttons instead of two big rows: more room for your lists.
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NewChip("Curated", Coral, Modifier.weight(1f), onNew)
                NewChip("Rule", Foam, Modifier.weight(1f), onNewRules)
            }
        }
        items(mine, key = { it.id }) { p ->
            val sub = p.ruleGroup?.let { "${Smart.format(it)} · ${count(countOf(p))}" } ?: count(countOf(p))
            ListRow({ PlaylistArt(p, 52.dp) }, p.name, sub, { onOpen(p.id) }, { onEdit(p) })
        }
        if (others.isNotEmpty()) {
            item(key = "others") { SectionLabel("Others' playlists") }
            items(others, key = { it.id }) { p ->
                val c = count(countOf(p))
                val sub = if (p.isAnyFavourites) "${Profiles.name(p.ownerIndex ?: 0)}'s favourites · $c" else "${ownerLabel(p)} · $c"
                ListRow({ PlaylistArt(p, 52.dp) }, p.name, sub, { onOpen(p.id) }, { onEdit(p) })
            }
        }
    }
}

@Composable
private fun NewRow(title: String, subtitle: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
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
            Icon(Icons.Rounded.Add, contentDescription = null, tint = color, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, color = color, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Mist, style = MaterialTheme.typography.bodySmall)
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
            // No "Play in order" button: Drift shuffles (only the 🔀 button changes that).
            Button(
                onClick = onShuffle,
                enabled = tracks.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
            ) {
                Icon(Icons.Rounded.Shuffle, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Shuffle", fontWeight = FontWeight.Bold)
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

@Composable
private fun NewChip(label: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .background(Deep)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.Add, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text("New $label", color = color, fontWeight = FontWeight.SemiBold)
    }
}

/** The chevron that flattens the grid, with a bubble counting the hidden lists. */
@Composable
private fun MoreChevron(flat: Boolean, hidden: Int, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 2.dp),
    ) {
        Icon(
            if (flat) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
            contentDescription = if (flat) "Back to the grid" else "Show more lists",
            tint = Mist,
            modifier = Modifier.size(28.dp),
        )
        if (!flat) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 8.dp, y = (-4).dp)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Coral),
                contentAlignment = Alignment.Center,
            ) {
                Text("$hidden", color = Ink, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        }
    }
}
