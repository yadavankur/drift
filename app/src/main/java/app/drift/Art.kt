package app.drift

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.ui.layout.ContentScale
import android.net.Uri
import coil.compose.AsyncImage

fun hueFor(key: String): Float = (((key.hashCode() % 360) + 360) % 360).toFloat()

fun initials(t: String): String =
    t.split(' ')
        .filter { it.firstOrNull()?.isLetterOrDigit() == true }
        .take(2)
        .joinToString("") { it.first().uppercase() }
        .ifEmpty { "♪" }

/** Generated cover: a gradient unique to each title, with its initials. */
@Composable
fun TrackArt(title: String, size: Dp, modifier: Modifier = Modifier, corner: Dp = 12.dp, art: Uri? = null) {
    val h = hueFor(title)
    val c1 = Color.hsv(h, 0.55f, 0.92f)
    val c2 = Color.hsv((h + 55f) % 360f, 0.75f, 0.45f)
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(Brush.linearGradient(listOf(c1, c2))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            initials(title),
            color = Color.White.copy(alpha = 0.92f),
            fontWeight = FontWeight.Black,
            fontSize = (size.value * 0.32f).sp,
        )
        if (art != null) {
            AsyncImage(
                model = art,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

/** Three bouncing bars shown on the playing track. */
@Composable
fun Equalizer(color: Color, playing: Boolean, modifier: Modifier = Modifier) {
    val tr = rememberInfiniteTransition(label = "eq")
    val bars = listOf(420, 300, 540).map { d ->
        tr.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(d, easing = LinearEasing), RepeatMode.Reverse),
            label = "bar",
        )
    }
    Row(
        modifier.height(18.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        bars.forEach { a ->
            Box(
                Modifier
                    .width(3.dp)
                    .fillMaxHeight(if (playing) a.value else 0.3f)
                    .clip(RoundedCornerShape(1.dp))
                    .background(color)
            )
        }
    }
}
