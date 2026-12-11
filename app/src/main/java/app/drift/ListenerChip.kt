package app.drift

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay

/**
 * Who's listening (#43, #48). A circle in the corner in the listener's colour, with tiny crescents
 * of the others peeking from behind it; tap it for the listener sheet (switch, rename, settings).
 * After a switch (and when Drift opens) a band in the listener's colour shows their full name
 * under the status bar for a couple of seconds, then fades away.
 */
object ListenerChipState {
    /** True while the coloured band with the name is showing. */
    val expanded = mutableStateOf(true)
    /** Bump to show the band again (after the welcome splash, #70). */
    val replay = androidx.compose.runtime.mutableIntStateOf(0)
}

internal fun bg(i: Int): Color = if (i == Profiles.GUEST) Color.Black else listenerColor(i)
/** Text on a listener's badge: fixed like the badge colour, so skins never change who's who. */
internal fun fg(i: Int): Color = if (i == Profiles.GUEST) Color.White else Skin.Base.colors.background
/** Guest's crescent is white: black wouldn't show on the dark header. */
private fun edge(i: Int): Color = if (i == Profiles.GUEST) Color.White else listenerColor(i)

internal fun initial(i: Int): String =
    if (i == Profiles.GUEST) "👻" else leadingEmoji(Profiles.name(i)) ?: Profiles.name(i).trim().let { n ->
        if (n.isEmpty()) "?" else String(Character.toChars(n.codePointAt(0))).uppercase()
    }

/** A listener whose name starts with an emoji ("🐼 Trisha") gets it as their avatar, like Guest's 👻. */
internal fun emojiAvatar(i: Int): String? = if (i == Profiles.GUEST) "👻" else leadingEmoji(Profiles.name(i))

/** The emoji a name starts with (with its joiners, skin tones and variation marks), if it does. */
internal fun leadingEmoji(name: String): String? {
    val t = name.trim()
    var end = 0
    var i = 0
    while (i < t.length && i < 16) {
        val cp = t.codePointAt(i)
        val next = i + Character.charCount(cp)
        val part = cp == 0x200D || cp == 0xFE0F || cp == 0xFE0E || cp == 0x20E3 || cp in 0x1F3FB..0x1F3FF ||
            cp in 0x1F1E6..0x1F1FF || cp in 0xE0020..0xE007F || Character.getType(cp) == Character.OTHER_SYMBOL.toInt()
        if (!part) break
        end = next
        i = next
    }
    if (end == 0) return null
    return EmojiText.clean(t.substring(0, end))
}

/** The band in the listener's colour with their full name, for a couple of seconds after a switch. */
@Composable
fun ListenerStrip() {
    val cur = Profiles.current.intValue
    var expanded by ListenerChipState.expanded
    LaunchedEffect(cur, ListenerChipState.replay.intValue) {
        expanded = true
        delay(2_500)
        expanded = false
    }
    val alpha by androidx.compose.animation.core.animateFloatAsState(if (expanded) 1f else 0f, tween(500), label = "band")
    val view = LocalView.current
    SideEffect {
        // Dark status-bar icons on the light colours; light ones otherwise.
        (view.context as? Activity)?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).isAppearanceLightStatusBars = expanded && cur != Profiles.GUEST
        }
    }
    if (alpha > 0f) {
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { this.alpha = alpha }
                .background(bg(cur))
                .statusBarsPadding()
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                Profiles.label(cur),
                color = fg(cur),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
    }
}

/**
 * A listener's circle: their colour and initial. With an emoji (Guest's 👻, or a name that starts
 * with one), a ring in their colour around the emoji on black, readable on any skin.
 */
@Composable
fun ListenerCircle(i: Int, size: Dp, modifier: Modifier = Modifier) {
    val emoji = emojiAvatar(i)
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (emoji != null) Color.Black else bg(i))
            .then(if (emoji != null) Modifier.border(1.5.dp, edge(i), CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initial(i),
            color = fg(i),
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.45f).sp,
        )
    }
}

/** The corner circle with the others' crescents peeking out on its left. */
@Composable
fun ListenerAvatar(onClick: () -> Unit) {
    val cur = Profiles.current.intValue
    val others = if (Profiles.solo.value) emptyList() else (0 until Profiles.COUNT).filter { it != cur }
    val size = 34.dp
    val peek = 4.dp
    val ink = Ink
    Box(
        Modifier
            .size(width = size + peek * others.size, height = size)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .drawBehind {
                val r = size.toPx() / 2
                val cy = this.size.height / 2
                val right = this.size.width - r
                // Farthest first; each sits a little further left, so only a thin crescent shows.
                others.reversed().forEachIndexed { k, i ->
                    val n = others.size - k
                    drawCircle(edge(i), radius = r - 1.dp.toPx(), center = Offset(right - peek.toPx() * n, cy))
                    drawCircle(ink, radius = r, center = Offset(right - peek.toPx() * (n - 1), cy))
                }
            },
        contentAlignment = Alignment.CenterEnd,
    ) {
        ListenerCircle(cur, size)
    }
}

/**
 * The listener sheet (#48), like Google's account sheet: who's listening (✎ to rename), everyone else
 * one tap away, then Drift's settings.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ListenerSheet(
    names: List<String>,
    current: Int,
    onSwitch: (Int) -> Unit,
    onRename: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onRescan: () -> Unit,
    plainShuffle: Boolean,
    onTogglePlain: () -> Unit,
    animations: Boolean,
    onToggleAnimations: () -> Unit,
    onDismiss: () -> Unit,
    onServers: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onHelp: (() -> Unit)? = null,
    onRemote: (() -> Unit)? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // Always in Drift's own look, so no skin can hide the way back (#24).
    DriftTheme(Skin.Base) {
    androidx.compose.material3.ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Deep) {
        // Scrolls, so every row is reachable on small screens or with big text and display size.
        Column(
            Modifier
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            // The current listener.
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Ink)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    ListenerCircle(current, 64.dp)
                    if (current != Profiles.GUEST) {
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .offset(x = 4.dp, y = 4.dp)
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Deep)
                                .border(2.dp, Ink, CircleShape)
                                .clickable(onClick = onRename),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Rename", tint = TextHi, modifier = Modifier.size(14.dp))
                        }
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        names.getOrElse(current) { "" },
                        color = TextHi,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (current == Profiles.GUEST) "Listening, not learning" else "Listening now",
                        color = Mist,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            // Everyone else (nobody in "Just me", #46).
            if (!Profiles.solo.value) Spacer(Modifier.height(12.dp))
            if (!Profiles.solo.value) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ink)) {
                names.indices.filter { it != current }.forEach { i ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSwitch(i) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ListenerCircle(i, 36.dp)
                        Spacer(Modifier.width(16.dp))
                        Text(names[i], color = TextHi, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Text("Switch", color = Mist, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            // Settings.
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ink)) {
                SheetRow(Icons.Rounded.Backup, "Back up my Drift data…", onClick = onBackup)
                SheetRow(Icons.Rounded.Restore, "Restore from a backup…", onClick = onRestore)
                SheetRow(Icons.Rounded.Refresh, "Rescan music folder", onClick = onRescan)
                if (onServers != null) SheetRow(Icons.Rounded.Cloud, "Music servers", onClick = onServers)
                if (onRemote != null) SheetRow(Icons.Rounded.SettingsRemote, "Remote control", onClick = onRemote)
                if (onShare != null) SheetRow(Icons.Rounded.Wifi,
                    if (ShareServer.state.value != null) "Sharing on Wi-Fi (on)" else "Share on Wi-Fi", onClick = onShare)
                SheetRow(Icons.Rounded.Shuffle, "Plain random shuffle", checked = plainShuffle, onClick = onTogglePlain)
                SheetRow(Icons.Rounded.AutoAwesome, "Animations", checked = animations, onClick = onToggleAnimations)
                // Help pages bundled with Drift (#65).
                if (onHelp != null) SheetRow(Icons.AutoMirrored.Rounded.HelpOutline, "Help", onClick = onHelp)
            }
            Spacer(Modifier.height(12.dp))
            // Skins (#24): each listener's own look. Guest shows the first listener's.
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ink)) {
                val skin = SkinStore.current.value
                if (current == Profiles.GUEST) {
                    SheetRow(Icons.Rounded.Palette, "Guest uses ${Profiles.name(0)}'s skin (\u201C${skin.name}\u201D)") {}
                } else {
                    // Seasonal looks (#59): small built-in decorations around a few festivals.
                    val fest = SkinStore.festival
                    val label = when {
                        fest == null -> "Seasonal looks"
                        skin != Skin.Base -> "Seasonal looks (${fest.title}: your skin wins)"
                        else -> "Seasonal looks (${fest.emoji} ${fest.title} now)"
                    }
                    SheetRow(Icons.Rounded.Celebration, label, checked = SkinStore.seasonalOn.value) {
                        SkinStore.setSeasonal(context, !SkinStore.seasonalOn.value)
                    }
                    // In the car, the skin's emblem can go on real album covers too (#58).
                    SheetRow(Icons.Rounded.DirectionsCar, "Emblem on album covers in the car", checked = SkinStore.emblemCovers.value) {
                        SkinStore.setEmblemCovers(context, !SkinStore.emblemCovers.value)
                    }
                    SheetRow(Icons.Rounded.Palette, "Choose a skin…") {
                        SkinStore.request.value = SkinStore.Request.Gallery
                        onDismiss()
                    }
                    SheetRow(Icons.Rounded.FolderOpen, "Load a skin file…") {
                        SkinStore.request.value = SkinStore.Request.Load
                        onDismiss()
                    }
                    if (skin != Skin.Base) {
                        SheetRow(Icons.Rounded.Close, "Back to Drift (now \u201C${skin.name}\u201D)") {
                            SkinStore.reset(context)
                            onDismiss()
                        }
                    }
                    SheetRow(Icons.Rounded.Save, "Save this skin as a file…") {
                        SkinStore.request.value = SkinStore.Request.Save
                        onDismiss()
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun SheetRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, checked: Boolean? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Mist)
        Spacer(Modifier.width(16.dp))
        Text(label, color = TextHi, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (checked != null) {
            androidx.compose.material3.Switch(
                checked = checked,
                onCheckedChange = { onClick() },
                colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ink),
            )
        }
    }
}
