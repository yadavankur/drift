package app.drift

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One very basic, random "Rewind" fact. */
data class RewindCard(val id: String, val emoji: String, val big: String, val line: String)

object Rewind {
    private fun cards(all: List<Track>, store: PlaylistStore): List<RewindCard> {
        val byKey = all.associateBy { it.key }
        val byId = all.associateBy { it.id }
        fun title(k: String): String? = byKey[k]?.title ?: k.toLongOrNull()?.let { byId[it]?.title }
        val out = mutableListOf<RewindCard>()
        Scores.totalFinishes().takeIf { it > 0 }?.let {
            out += RewindCard("fin", "🎧", "$it", "songs played all the way through")
        }
        Scores.mostFinished()?.let { (k, n) ->
            title(k)?.let { out += RewindCard("top", "🔁", it, "finished $n times, more than anything else") }
        }
        Scores.mostSkipped()?.let { (k, n) ->
            if (n >= 3) title(k)?.let { out += RewindCard("skip", "⏭️", it, "skipped $n times. Rarely enjoyed is waiting.") }
        }
        PlayStats.mostPlayedMonth().firstOrNull()?.let { (k, n) ->
            title(k)?.let { out += RewindCard("month", "🔥", it, "$n plays in the last 30 days") }
        }
        store.favouriteKeys().size.takeIf { it > 0 }?.let {
            out += RewindCard("fav", "♥", "$it", if (it == 1) "favourite so far" else "favourites so far")
        }
        Scores.totalSkips().takeIf { it > 0 }?.let {
            out += RewindCard("skips", "👋", "$it", "early skips. Picky is good.")
        }
        Scores.luckyKeys().firstOrNull()?.let { k ->
            title(k)?.let { out += RewindCard("lucky", "🍀", it, "is a lucky pick: top 10 of your next shuffle") }
        }
        out += RewindCard("days", "🌊", "Day ${Scores.driftDays()}", "of drifting through ${all.size} songs")
        return out
    }

    fun pick(all: List<Track>, store: PlaylistStore, previous: RewindCard?): RewindCard {
        val c = cards(all, store)
        return c.filter { it.id != previous?.id }.ifEmpty { c }.random()
    }
}

@Composable
fun RewindDialog(card: RewindCard, onHistory: () -> Unit, onDismiss: () -> Unit, braveName: String? = null, onBrave: () -> Unit = {}, historyDot: Boolean = false) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(card.emoji, fontSize = 52.sp)
                Spacer(Modifier.height(12.dp))
                Text(
                    card.big,
                    style = TextStyle(
                        brush = Brush.linearGradient(listOf(Coral, Amber, Foam)),
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(8.dp))
                Text(card.line, color = Mist, textAlign = TextAlign.Center)
                if (braveName != null) {
                    Spacer(Modifier.height(20.dp))
                    TextButton(onClick = onBrave) {
                        Text(braveName, color = Amber, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onHistory) {
                Text(if (historyDot) "History  •" else "History", color = Coral, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close", color = Mist) } },
    )
}
