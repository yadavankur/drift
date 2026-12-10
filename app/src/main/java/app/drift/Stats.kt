package app.drift

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * Finishes and skips per week (#69), so the stats can show whether the shuffle gets better.
 * One tiny file per listener; Guest keeps nothing. Only counts from the day it shipped.
 */
object Weekly {
    private const val KEEP = 52
    private var file: File? = null
    private val weeks = sortedMapOf<String, IntArray>()

    @Synchronized
    fun load(dir: File) {
        val f = File(dir, "weeks${Profiles.suffix()}.json")
        if (f == file) return
        file = f
        weeks.clear()
        runCatching {
            val o = JSONObject(f.readText())
            o.keys().forEach { k -> val a = o.getJSONArray(k); weeks[k] = intArrayOf(a.getInt(0), a.getInt(1)) }
        }
    }

    /** Monday-based week label that sorts as text, e.g. 2026-12-07. */
    fun weekOf(ms: Long): String {
        val c = Calendar.getInstance().apply {
            timeInMillis = ms
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            val back = (get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7
            add(Calendar.DAY_OF_MONTH, -back)
        }
        return "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    @Synchronized
    private fun bump(dir: File?, i: Int, by: Int) {
        if (Profiles.isGuest() || dir == null) return
        load(dir)
        val w = weeks.getOrPut(weekOf(System.currentTimeMillis())) { intArrayOf(0, 0) }
        w[i] = (w[i] + by).coerceAtLeast(0)
        while (weeks.size > KEEP) weeks.remove(weeks.firstKey())
        val o = JSONObject()
        weeks.forEach { (k, v) -> o.put(k, org.json.JSONArray().put(v[0]).put(v[1])) }
        runCatching { file?.writeText(o.toString()) }
    }

    fun finished(dir: File?) = bump(dir, 0, 1)
    fun skipped(dir: File?) = bump(dir, 1, 1)
    fun refunded(dir: File?) = bump(dir, 1, -1)

    @Synchronized
    fun all(context: Context): List<Pair<String, IntArray>> {
        load(context.applicationContext.filesDir)
        return weeks.map { it.key to it.value.copyOf() }
    }
}

/** Stats for nerds (#69): is the shuffle learning? Opened from the settings for the bold. */
@Composable
fun StatsScreen(tracks: List<Track>, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val local = remember(tracks) { tracks.filter { !it.isRemote } }
    val plays = remember(local) { local.map { it to PlayStats.totalPlays(it.key) }.sortedByDescending { it.second } }
    val totalPlays = plays.sumOf { it.second }
    val weeks = remember { Weekly.all(context) }
    val times = remember { PlayStats.recentTimes() }
    var showEnd by remember { mutableStateOf<Boolean?>(null) } // true = top, false = bottom

    Box(
        Modifier
            .fillMaxSize()
            .background(Ink)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = TextHi) }
            }
            Text("Stats for nerds", color = TextHi, fontSize = 30.sp, fontWeight = FontWeight.Black)
            Text("${Profiles.label()}'s listening, on this phone's songs.", color = Mist)

            // 1. The play curve.
            Card("PLAY CURVE") {
                if (totalPlays == 0) {
                    Text("Nothing played yet.", color = Mist)
                } else {
                    val max = plays.first().second.coerceAtLeast(1)
                    val coral = Coral; val mist = Mist
                    Canvas(Modifier.fillMaxWidth().height(120.dp).padding(top = 8.dp)) {
                        val n = plays.size
                        val w = size.width / n
                        plays.forEachIndexed { i, (_, p) ->
                            val h = if (p == 0) 1.dp.toPx() else size.height * p / max
                            drawRect(if (p == 0) mist.copy(alpha = 0.3f) else coral,
                                topLeft = Offset(i * w, size.height - h), size = Size(w.coerceAtLeast(1f), h))
                        }
                    }
                    val top = (plays.size / 10).coerceAtLeast(1)
                    val topShare = plays.take(top).sumOf { it.second } * 100 / totalPlays
                    Text("The top 10% of songs get $topShare% of plays. Even shuffling would give about 10%.",
                        color = Mist, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    Row {
                        TextButton(onClick = { showEnd = if (showEnd == true) null else true }) { Text("Top 10", color = Foam) }
                        TextButton(onClick = { showEnd = if (showEnd == false) null else false }) { Text("Bottom 10", color = Foam) }
                    }
                    showEnd?.let { topEnd ->
                        val rows = if (topEnd) plays.take(10)
                            else plays.filter { it.second > 0 }.takeLast(10).reversed()
                        rows.forEach { (t, p) -> SongRow(t.title, "$p") }
                        if (!topEnd) Text("Least played of the songs that have played at all.", color = Mist,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // 2. Finish vs skip, week by week.
            Card("FINISHED, WEEK BY WEEK") {
                val fin = Scores.totalFinishes(); val sk = Scores.totalSkips()
                if (fin + sk > 0) Text("All time: ${fin * 100 / (fin + sk)}% finished ($fin finished, $sk skipped)", color = TextHi)
                val shown = weeks.filter { it.second[0] + it.second[1] > 0 }.takeLast(12)
                if (shown.size < 2) {
                    Text("The weekly trend fills in from now on, one bar a week. If the shuffle is learning, the bars climb.",
                        color = Mist, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                } else {
                    val foam = Foam; val deep = Ink
                    Canvas(Modifier.fillMaxWidth().height(90.dp).padding(top = 10.dp)) {
                        val w = size.width / shown.size
                        shown.forEachIndexed { i, (_, v) ->
                            val share = v[0].toFloat() / (v[0] + v[1])
                            drawRoundRect(deep, Offset(i * w + 3, 0f), Size(w - 6, size.height), CornerRadius(6f))
                            drawRoundRect(foam, Offset(i * w + 3, size.height * (1 - share)), Size(w - 6, size.height * share), CornerRadius(6f))
                        }
                    }
                    val first = shown.first().second.let { it[0] * 100 / (it[0] + it[1]) }
                    val last = shown.last().second.let { it[0] * 100 / (it[0] + it[1]) }
                    Text("$first% → $last% finished, over ${shown.size} weeks", color = Mist,
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
            }

            // 3. What the shuffle thinks.
            Card("SHUFFLE SCORES") {
                val ls = local.map { Scores.listening(it.key) }
                val up = ls.count { it > 1.05 }; val down = ls.count { it < 0.95 }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    StatPill("Boosted", up, Foam, Modifier.weight(1f))
                    StatPill("Neutral", ls.size - up - down, Mist, Modifier.weight(1f))
                    StatPill("Held back", down, Amber, Modifier.weight(1f))
                }
            }

            // 4. Never played.
            Card("NEVER PLAYED") {
                val never = plays.count { it.second == 0 }
                val perDay = times.size / 30.0
                Text("$never of ${plays.size} songs (${if (plays.isEmpty()) 0 else never * 100 / plays.size}%)", color = TextHi)
                if (never > 0 && perDay >= 1) Text(
                    "You play about ${perDay.roundToInt()} songs a day. Missed-you lifts old and unplayed songs, so they keep surfacing.",
                    color = Mist, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
            }

            // 5. When you listen (last 30 days).
            Card("WHEN YOU LISTEN · LAST 30 DAYS") {
                if (times.isEmpty()) Text("Nothing in the last 30 days.", color = Mist) else {
                    val grid = Array(7) { IntArray(24) }
                    val c = Calendar.getInstance()
                    times.forEach { t ->
                        c.timeInMillis = t
                        grid[(c.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7][c.get(Calendar.HOUR_OF_DAY)]++
                    }
                    val max = grid.maxOf { it.max() }.coerceAtLeast(1)
                    val coral = Coral; val empty = Ink
                    val days = listOf("M", "T", "W", "T", "F", "S", "S")
                    Row(Modifier.padding(top = 8.dp)) {
                        Column(Modifier.width(16.dp)) {
                            days.forEach { Text(it, color = Mist, fontSize = 10.sp, modifier = Modifier.height(14.dp)) }
                        }
                        Canvas(Modifier.weight(1f).height(98.dp)) {
                            val cw = size.width / 24; val ch = size.height / 7
                            for (d in 0 until 7) for (h in 0 until 24) {
                                val v = grid[d][h]
                                drawRoundRect(if (v == 0) empty else coral.copy(alpha = 0.25f + 0.75f * v / max),
                                    Offset(h * cw + 1, d * ch + 1), Size(cw - 2, ch - 2), CornerRadius(3f))
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp)) {
                        listOf("12am", "6am", "12pm", "6pm").forEach {
                            Text(it, color = Mist, fontSize = 10.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier
            .padding(top = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Deep)
            .padding(16.dp)
    ) {
        Text(title, color = Mist, style = MaterialTheme.typography.labelSmall, letterSpacing = 2.sp)
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun SongRow(title: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(title, color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(value, color = Mist)
    }
}

@Composable
private fun StatPill(label: String, n: Int, color: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Ink).padding(10.dp)) {
        Text("$n", color = color, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Mist, style = MaterialTheme.typography.bodySmall)
    }
}
