package app.drift

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay

/**
 * Who's listening (#43). For 5 seconds after Drift opens (or after switching), a tab with the
 * listener's name hangs from a status-bar strip in their colour; then it shrinks to stacked
 * circles, the current listener in front. Tap either to switch.
 */
object ListenerChipState {
    /** True while the full name and colour strip are showing. */
    val expanded = mutableStateOf(true)
    val chipTop = mutableIntStateOf(0)
}

private fun bg(i: Int): Color = if (i == Profiles.GUEST) Color.Black else listenerColor(i)
private fun fg(i: Int): Color = if (i == Profiles.GUEST) Color.White else Ink

private fun initial(i: Int): String =
    if (i == Profiles.GUEST) "👻" else Profiles.name(i).trim().let { n ->
        if (n.isEmpty()) "?" else String(Character.toChars(n.codePointAt(0))).uppercase()
    }

/** The coloured strip behind the status bar, while the full chip is showing. */
@Composable
fun ListenerStrip() {
    val cur = Profiles.current.intValue
    val expanded by ListenerChipState.expanded
    val color by animateColorAsState(if (expanded) bg(cur) else Color.Transparent, tween(400), label = "strip")
    val view = LocalView.current
    SideEffect {
        // Dark status-bar icons on the light colours; light ones otherwise.
        (view.context as? Activity)?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).isAppearanceLightStatusBars = expanded && cur != Profiles.GUEST
        }
    }
    Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(color))
}

@Composable
fun ListenerChip(onClick: () -> Unit) {
    val cur = Profiles.current.intValue
    var expanded by ListenerChipState.expanded
    LaunchedEffect(cur) {
        expanded = true
        delay(5_000)
        expanded = false
    }
    val density = LocalDensity.current
    val stripBottom = WindowInsets.statusBars.getTop(density)
    var top by remember { mutableIntStateOf(0) }
    if (expanded) {
        val color = bg(cur)
        val name = Profiles.label(cur).let { if (it.length > 8) it.take(7) + "…" else it }
        Row(
            Modifier
                .onGloballyPositioned { top = it.positionInRoot().y.toInt() }
                // Reach up to the strip so the chip hangs from it like a tab, its sides flaring
                // out in smooth curves where they meet the strip (Ankur's sketch, 7 Dec).
                .drawBehind {
                    val gap = (top - stripBottom).coerceAtLeast(0).toFloat()
                    val w = size.width
                    val h = size.height
                    val r = maxOf(gap, 16.dp.toPx())
                    val br = 14.dp.toPx()
                    val path = Path().apply {
                        moveTo(-r, -gap)
                        quadraticBezierTo(0f, -gap, 0f, -gap + r)
                        lineTo(0f, h - br)
                        quadraticBezierTo(0f, h, br, h)
                        lineTo(w - br, h)
                        quadraticBezierTo(w, h, w, h - br)
                        lineTo(w, -gap + r)
                        quadraticBezierTo(w, -gap, w + r, -gap)
                        close()
                    }
                    drawPath(path, color)
                }
                .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
                .clickable(onClick = onClick)
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, color = fg(cur), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Switch listener", tint = fg(cur), modifier = Modifier.size(18.dp))
        }
    } else {
        // Stacked: the others peek out from behind, the current listener in front.
        val others = (0 until Profiles.COUNT).filter { it != cur }.reversed()
        val size = 30.dp
        val step = 9.dp
        Box(
            Modifier
                .padding(bottom = 2.dp)
                .width(size + step * others.size)
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onClick),
        ) {
            (others + cur).forEachIndexed { k, i ->
                Box(
                    Modifier
                        .offset(x = step * k)
                        .size(size)
                        .clip(CircleShape)
                        .background(bg(i))
                        .border(2.dp, Ink, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (i == cur) Text(initial(i), color = fg(i), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
