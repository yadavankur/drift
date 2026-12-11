package app.drift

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** "⚡ Knobs for the Caffeinated ☕": every word brings its own emoji. */
object BraveName {
    private val things = listOf(
        "Levers" to "🎚️", "Knobs" to "🎛️", "Gears" to "⚙️", "Dials" to "⏲️", "Wires" to "🔌",
        "Spells" to "🪄", "Alchemy" to "⚗️", "Loadout" to "🎒", "Cheat codes" to "🎮", "Toggles" to "🔀",
        "Plumbing" to "🔧", "Guts" to "🫀", "Variables" to "🔣", "Parameters" to "📐",
        "Manual override" to "🕹️", "Black magic" to "🔮",
    )
    private val crowds = listOf(
        "Reckless" to "🤪", "Curious" to "🧐", "Tinkerers" to "🛠️", "Wizards" to "🧙", "Mad scientists" to "🧪",
        "Control freaks" to "😤", "Overthinkers" to "🤔", "Chaos gremlins" to "😈", "Feral" to "🐺",
        "Button-pushers" to "🔘", "Unbothered" to "😌", "Danger-seekers" to "🧨", "Architects" to "🏗️",
        "Initiated" to "🗝️", "Bold" to "🦁", "Fearless" to "🦖", "Caffeinated" to "☕", "Unwise" to "🙈",
    )

    fun roll(): String {
        val (t, te) = things.random()
        val (c, ce) = crowds.random()
        return "$te $t for the $c $ce"
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        color = Coral,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 26.dp, bottom = 4.dp),
    )
}

@Composable
private fun Dial(
    label: String,
    value: String,
    v: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    help: String? = null,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = TextHi, modifier = Modifier.weight(1f))
            Text(value, color = Amber, fontWeight = FontWeight.Bold)
        }
        if (help != null) Text(help, color = Mist, style = MaterialTheme.typography.bodySmall)
        Slider(
            value = v.coerceIn(range.start, range.endInclusive),
            onValueChange = { onChange((it / step).roundToInt() * step) },
            valueRange = range,
            steps = (((range.endInclusive - range.start) / step).roundToInt() - 1).coerceAtLeast(0),
            colors = SliderDefaults.colors(
                thumbColor = Coral,
                activeTrackColor = Coral,
                inactiveTrackColor = Veil.copy(alpha = 0.12f),
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
    }
}

@Composable
private fun Preset(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Coral.copy(alpha = 0.18f) else Deep)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(label, color = if (selected) Coral else Mist, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

private fun x(d: Double) = if (d % 1.0 == 0.0) "×${d.toInt()}" else "×%.2f".format(d).trimEnd('0').trimEnd('.')
private fun pct(d: Double) = "${(d * 100).roundToInt()}%"

/**
 * Every dial behind the shuffle. Each change applies at once and re-scores your whole history.
 * [preview] says what the current settings would do to your library.
 */
@Composable
fun TuningScreen(
    name: String,
    rules: Rules,
    librarySize: Int,
    preview: (Rules) -> List<Pair<String, String>>,
    onChange: (Rules) -> Unit,
    onClose: () -> Unit,
    onReplayTour: () -> Unit = {},
    onStats: () -> Unit = {},
) {
    val rows = remember(rules) { preview(rules) }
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
            Text(
                name,
                style = TextStyle(
                    brush = Brush.linearGradient(listOf(Coral, Amber, Foam)),
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = 36.sp,
                ),
            )
            Spacer(Modifier.height(6.dp))
            Text("Every dial behind the shuffle. Changes apply at once and re-score your whole history.", color = Mist)

            // Stats for nerds (#69): proof the shuffle is learning.
            Row(
                Modifier
                    .padding(top = 18.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Deep)
                    .clickable(onClick = onStats)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("📊 Stats for nerds", color = TextHi, fontWeight = FontWeight.SemiBold)
                    Text("Play curve, finishes week by week, when you listen", color = Mist,
                        style = MaterialTheme.typography.bodySmall)
                }
                Text("Open", color = Coral, fontWeight = FontWeight.Bold)
            }

            // What these settings do to your library, live.
            Column(
                Modifier
                    .padding(top = 18.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Deep)
                    .padding(16.dp)
            ) {
                Text("WITH THESE SETTINGS", color = Mist, style = MaterialTheme.typography.labelSmall, letterSpacing = 2.sp)
                rows.forEach { (k, v) ->
                    Row(Modifier.padding(top = 8.dp)) {
                        Text(k, color = Mist, modifier = Modifier.weight(1f))
                        Text(v, color = TextHi, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Presets only set the learning; this listener's transitions stay as they are.
                fun learn(p: Rules) = p.copy(plain = rules.plain, fades = rules.fades, maxFadeSec = rules.maxFadeSec,
                    overlapSec = rules.overlapSec, seamDb = rules.seamDb, maxOverlapSec = rules.maxOverlapSec)
                Preset("Balanced", rules == learn(Rules.Balanced)) { onChange(learn(Rules.Balanced)) }
                Preset("Strict", rules == learn(Rules.Strict)) { onChange(learn(Rules.Strict)) }
            }
            Text(
                "Learning settings are ${Profiles.label()}'s own. Transitions below are shared by everyone.",
                color = Mist, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp),
            )

            Section("Listening")
            Dial("Finish boost", "+${pct(rules.finishBoost)} per finish", (rules.finishBoost * 100).toFloat(), 0f..25f, 1f,
                "Playing a song to the end") { onChange(rules.copy(finishBoost = it / 100.0)) }
            Dial("Skip penalty", "−${pct(rules.skipPenalty)} per skip", (rules.skipPenalty * 100).toFloat(), 0f..30f, 1f,
                "Pressing next in the first 20%") { onChange(rules.copy(skipPenalty = it / 100.0)) }
            Dial("Limits", "up to ${x(rules.limit)} either way", rules.limit.toFloat(), 2f..10f, 0.5f,
                "How far listening alone can push a song") { onChange(rules.copy(limit = it.toDouble())) }

            Section("Missed you")
            val libs = rules.missedLibraries
            Dial(
                "Comes back",
                if (libs <= 0) "Off" else "doubles after ~${"%,d".format((librarySize * libs).roundToInt())} plays",
                libs.toFloat(), 0f..3f, 0.25f,
                "Songs you haven't heard in a while grow more likely. 1 = one library's worth of listening.",
            ) { onChange(rules.copy(missedLibraries = it.toDouble())) }
            Dial("Up to", x(rules.missedCap), rules.missedCap.toFloat(), 1.5f..4f, 0.25f) {
                onChange(rules.copy(missedCap = it.toDouble()))
            }

            Section("Boosts")
            Dial("♥ Favourites", x(rules.favMul), rules.favMul.toFloat(), 1f..6f, 0.5f) { onChange(rules.copy(favMul = it.toDouble())) }
            Dial("In one of your playlists", x(rules.playlistMul), rules.playlistMul.toFloat(), 1f..3f, 0.25f) {
                onChange(rules.copy(playlistMul = it.toDouble()))
            }
            Dial("Each + / − nudge", "${pct(rules.nudgeStep)} per nudge", (rules.nudgeStep * 100).toFloat(), 5f..100f, 5f) {
                onChange(rules.copy(nudgeStep = it / 100.0))
            }

            Section("Lucky picks")
            Dial(
                "Per day",
                if (rules.luckyPerDay == 0) "Off" else "${rules.luckyPerDay}",
                rules.luckyPerDay.toFloat(), 0f..5f, 1f,
                "Songs you finished the first time they came up, moved into the top 10 the next day",
            ) { onChange(rules.copy(luckyPerDay = it.roundToInt())) }

            Section("Rarely enjoyed")
            Dial("At least", "${rules.rareMinSkips} skips", rules.rareMinSkips.toFloat(), 1f..10f, 1f) {
                onChange(rules.copy(rareMinSkips = it.roundToInt()))
            }
            Dial("And skips are", "${x(rules.rareRatio)} the finishes", rules.rareRatio.toFloat(), 1f..5f, 0.5f) {
                onChange(rules.copy(rareRatio = it.toDouble()))
            }

            Section("Or…")
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Plain random shuffle", color = TextHi)
                    Text("Ignore the learning above. Your history keeps counting.", color = Mist, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = rules.plain,
                    onCheckedChange = { onChange(rules.copy(plain = it)) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ink),
                )
            }

            Section("Transitions")
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Sweet fades", color = TextHi)
                    Text("Songs always play to the end. The next one starts underneath a quiet ending, silent starts are skipped, and pressing next fades softly.",
                        color = Mist, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = rules.fades,
                    onCheckedChange = { onChange(rules.copy(fades = it)) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ink),
                )
            }
            Dial("Start the next song once this one is under", "${rules.seamDb.roundToInt()} dB",
                rules.seamDb.toFloat(), -65f..-35f, 1f,
                "Plain loudness. Lower waits for the ending to fade further before the next song comes in.") {
                onChange(rules.copy(seamDb = it.toDouble()))
            }
            Dial("Overlap at most", if (rules.maxOverlapSec < 0.5) "off" else "${rules.maxOverlapSec.roundToInt()} s",
                rules.maxOverlapSec.toFloat(), 0f..12f, 1f,
                "The longest the two songs ever play together. Off plays every song to the end, then the next.") {
                onChange(rules.copy(maxOverlapSec = it.toDouble()))
            }

            val ctx = androidx.compose.ui.platform.LocalContext.current
            Section("Listeners")
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Family listeners", color = TextHi)
                    Text("Up to three listeners and a Guest, each with their own shuffle. Off is \"Just me\": the others are hidden, not deleted.",
                        color = Mist, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = !Profiles.solo.value,
                    onCheckedChange = { Profiles.setSolo(ctx, !it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ink),
                )
            }

            Section("Network")
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Music servers", color = TextHi)
                    Text("Listen to Navidrome, Subsonic or Jellyfin on your PC or NAS. Adds \"Music servers\" to the listener sheet.",
                        color = Mist, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = Features.servers.value,
                    onCheckedChange = { Features.setServers(ctx, it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ink),
                )
            }
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Share on Wi-Fi", color = TextHi)
                    Text("Let others on your Wi-Fi listen to this phone's songs in a browser, with a code. Adds \"Share on Wi-Fi\" to the listener sheet.",
                        color = Mist, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = Features.share.value,
                    onCheckedChange = { Features.setShare(ctx, it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ink),
                )
            }
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Remote control", color = TextHi)
                    Text("Pair your phones once, then use one to control what another is playing (on the same Wi-Fi, or over Tailscale). Adds \"Remote control\" to the listener sheet.",
                        color = Mist, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = Features.remote.value,
                    onCheckedChange = { Features.setRemote(ctx, it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ink),
                )
            }

            Section("Test date")
            TestDate()

            Section("Tour")
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onReplayTour)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Show the tour again", color = TextHi)
                    Text("The first-run walk through shuffle, Lists, the listener circle and Now Playing.",
                        color = Mist, style = MaterialTheme.typography.bodySmall)
                }
                Text("Start", color = Coral, fontWeight = FontWeight.Bold)
            }

            Section("Fade log")
            val context = LocalContext.current
            val log = remember { FadeLog.entries(context) }
            if (log.isEmpty()) {
                Text("Play a few songs and the last three decisions show up here.", color = Mist,
                    style = MaterialTheme.typography.bodySmall)
            } else {
                log.forEach { e ->
                    Text(e, color = TextHi, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 6.dp))
                }
                TextButton(onClick = {
                    val ver = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: ""
                    val settings = "Settings: sweet fades ${if (rules.fades) "on" else "off"} · next song under ${rules.seamDb.roundToInt()} dB · " +
                        "overlap at most ${if (rules.maxOverlapSec < 0.5) "off" else "${rules.maxOverlapSec.roundToInt()} s"}"
                    val text = "Drift $ver fade log\n$settings\n\n" + log.joinToString("\n\n")
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                        .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
                    context.startActivity(android.content.Intent.createChooser(send, "Share fade log"))
                }) { Text("Share", color = Coral) }
            }

            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onChange(Rules.Balanced) }
                    .padding(horizontal = 4.dp, vertical = 8.dp)
            ) { Text("Reset to defaults", color = Mist) }
            Spacer(Modifier.height(32.dp))
        }
    }
}

/**
 * Test date (#59): makes seasonal looks, fun-day moments and splashes act as if it were another day,
 * until cleared. Nothing else in Drift reads it (not shuffle, history, timers or backups).
 */
@Composable
private fun TestDate() {
    val context = LocalContext.current
    val date = SkinStore.testDate.value
    val today = SkinStore.today()
    val what = SkinStore.festival?.let { "${it.emoji} ${it.title}" }
        ?: if (Seasonal.isPirateDay(today)) "🏴‍☠️ Talk Like a Pirate Day" else "no festival"
    Text(
        if (date == null) "Off: Drift uses today ($today, $what)." else "On: Drift thinks it's $date ($what) until you clear it.",
        color = if (date == null) Mist else Amber,
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        "Looks only. Your own skin still wins, and Seasonal looks must be on.",
        color = Mist,
        style = MaterialTheme.typography.bodySmall,
    )
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Preset("Pick a date…", false) {
            val d = date ?: java.time.LocalDate.now()
            android.app.DatePickerDialog(context, { _, y, m, day ->
                SkinStore.setTestDate(context, java.time.LocalDate.of(y, m + 1, day))
            }, d.year, d.monthValue - 1, d.dayOfMonth).show()
        }
        if (date != null) Preset("Clear", false) { SkinStore.setTestDate(context, null) }
    }
    // Jump straight to the next of each special day.
    val now = java.time.LocalDate.now()
    fun next(f: Festival): java.time.LocalDate {
        val d = Seasonal.day(f, now.year)
        return if (d < now) Seasonal.day(f, now.year + 1) else d
    }
    val jumps = Festival.entries.filter { it != Festival.LightsSpirits }.map { "${it.emoji} ${it.title}" to next(it) } +
        listOf("🏴‍☠️ Pirate" to java.time.LocalDate.of(if (java.time.LocalDate.of(now.year, 9, 19) < now) now.year + 1 else now.year, 9, 19))
    Row(
        Modifier
            .padding(top = 8.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for ((label, d) in jumps) Preset(label, date == d) { SkinStore.setTestDate(context, d) }
    }
}
