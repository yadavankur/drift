package app.drift

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * What's new, newest first. Add one entry per release, with no more than three short highlights.
 */
object WhatsNew {
    data class Release(val version: String, val highlights: List<String>)

    val releases = listOf(
        Release("0.57.1", listOf("🩹 Fixed: opening History could crash Drift when a song was listed twice")),
        Release("0.57", listOf("📶 Share on Wi-Fi: pick who's listening, and the web page takes their skin colours and fonts", "Shuffle there plays the way Drift would for them, with the next 3 songs on show", "Still read-only: nothing played in the browser changes anything on the phone")),
        Release("0.56.1", listOf("🕘 Recently played now shows every song that played, even ones you skipped straight away", "Plays still only count for the shuffle and stats after 20 seconds")),
        Release("0.56", listOf("👋 Welcome back: a quick hello in your colour when Drift starts, with the day's emoji", "Start your name with an emoji (like 🐼 Trisha) to get an emoji circle, like Guest's 👻", "Animations off turns the splashes off too")),
        Release("0.55.1", listOf("The listener sheet scrolls, so its last rows are reachable with big text or display size")),
        Release("0.55", listOf("🥧 Fun days: Pi, e, Tau, Mole, Fibonacci, MAR10, May the Fourth and Towel Day, with little surprises at just the right second", "🏴‍☠️ On 19 September, song titles talk like a pirate", "🪔 Lights & Spirits when Diwali and Halloween meet")),
        Release("0.54", listOf("☀️ Light skins: try Daylight and Paper in Choose a skin", "🚗 In the car, the heart button gets a little festive mark during seasonal looks", "Optional: the skin's emblem on real album covers in the car (tap your circle)")),
        Release("0.53", listOf("📊 Stats for nerds, in the settings for the bold: play curve, top and bottom 10, finishes week by week, shuffle scores, never played, and when you listen")),
        Release("0.52", listOf("🏠 Home-screen widgets: Now Playing (play, skip, ♥; resize it) and a one-tap Shuffle", "Long-press the Shuffle widget → Reconfigure to make it shuffle one of your lists")),
        Release("0.51", listOf("🎨 Choose a skin: try Drift's own skins with one tap (tap your circle)", "🤖 Make your own skin with any AI chat: copy the prompt, describe the look, paste the answer", "Drift checks every skin and lets you try it before keeping it")),
        Release("0.50", listOf("📲 Get songs: copy songs from a paired Drift phone that you don't have yet", "Music servers → the phone → Get songs. Pick what you want; copies go to Music/Drift, Wi-Fi only")),
        Release("0.49", listOf("📱 Remote control: pair your phones once, then control the one that's playing from another", "Play, pause, skip, seek, ♥, volume and lists; works over Wi-Fi, or anywhere with Tailscale", "Off until you switch it on in the settings for the bold")),
        Release("0.48", listOf("👤 First launch asks: just me, or family? Names your listeners before the tour", "\"Just me\" hides the other listeners, in the app and the car; switch back in the settings for the bold")),
        Release("0.47", listOf("📼 Skins can pick a Now Playing layout: Tape deck, Glass, Orbit or Brutal", "🔤 Skins can use three new fonts: Orbitron, Cinzel and Bebas Neue", "Sample skins for each layout")),
        Release("0.46", listOf("❓ Help pages inside Drift: tap your circle → Help", "Short guides to shuffle, lists, the car, music servers, sharing and skins")),
        Release("0.45", listOf("👋 A short tour on first launch: shuffle, Lists, the listener circle and Now Playing, one at a time", "Skip it any time; replay it from the settings for the bold")),
        Release("0.44", listOf("📶 Sharing on Wi-Fi has a clearer notification: its own icon, address, code, who's listening, when it stops, and Stop", "☁ Songs streamed from a music server say so on the lock screen, notification and car")),
        Release("0.43", listOf("🎃 Seasonal looks now use emoji: diyas, lanterns, pumpkins, mooncakes…", "🚗 In the car, Drift's own cover tiles carry the season's emoji (real covers stay as they are)", "Skin files can use emoji shapes and an \"emblem\"")),
        Release("0.42", listOf("🎉 Seasonal looks: small decorations for Christmas, New Year, Halloween, Easter, Diwali, Holi, Eid, Lunar New Year and Mid-Autumn", "Each listener can switch them off; your own skin always wins", "Dates are worked out on the phone, no internet needed")),
        Release("0.41", listOf("Drift to Drift: add a sharing phone under Music servers → Drift phone", "Share window: QR code and Copy buttons", "Sharing phones are found on the Wi-Fi automatically")),
        Release("0.40", listOf("Music servers: play from Navidrome / Subsonic on your PC or NAS", "Logins encrypted on the phone, HTTPS only, never in backups", "Recently played server songs keep playing offline", "♥ server songs kept on the phone (Wi-Fi), with proper fades", "Server covers; song lists refresh daily; unplayable songs are skipped", "Jellyfin servers too", "Stream on mobile data switch; server copies of phone songs hidden", "Share on Wi-Fi: others listen in a browser with a code", "Both live in the settings for the bold, off until you switch them on")),
        Release("0.39", listOf("🎨 Skins can carry pictures: background, top, bottom, corners, around the cover, behind ▶", "Light-on-black pictures blend in (black turns see-through)", "Sample skin: Winter Frost")),
        Release("0.38.1", listOf("Each listener has their own Balanced or Strict shuffle (you: Balanced, the others: Strict)", "Gentle is gone: it barely changed anything")),
        Release("0.38", listOf("Skins can draw shapes: snow, embers, petals, stars, mandalas, halos", "Shapes move with the music and calm down when Animations is off", "Sample skins: Winter Solstice and Diwali")),
        Release("0.37", listOf("🎨 Skins: load a skin file for your profile (colours for now)", "Try a skin before keeping it; Back to Drift any time", "Backups include skins and handle damaged files safely")),
        Release("0.36", listOf("Now Playing rebuilt underneath, ready for skins; it looks the same")),
        Release("0.35", listOf("Groundwork for skins: Drift looks exactly the same for now")),
        Release("0.34", listOf("Car: Profiles first, tiles and tab icons; switching keeps the song playing", "Car: ☰ after a song's title when it's in one of your lists", "Song menu no longer shows the album twice")),
        Release("0.33", listOf("Tapping a song never turns shuffle off: only 🔀 does", "Car: three tabs, For you, Lists and Profiles", "Profiles: switch listener in one tap; everyone else's lists live there")),
        Release("0.32", listOf("Lists have owners: yours, and others' playlists", "New Lists screen: tiles, Shuffle all, floating search", "🚩 Flag a song for later, on the phone or in the car")),
        Release("0.31", listOf("Your circle in the corner: listeners and settings in one sheet", "Swipe in the queue: left removes, right plays next", "\u201CAdd to <your last list>\u201D in a song's menu")),
        Release("0.30", listOf("Edit tags: one song from its ⋮, or every song in a playlist", "Trim a song's start or end in the file itself (MP3, M4A), with Restore", "Set trim points by ear while the song plays")),
        Release("0.29", listOf("🌙 Sleep timer and ⏰ wake-up, from a playlist's ⋮", "Sleep and wake-up plays don't teach your shuffle", "Smoother listener tab")),
        Release("0.28", listOf("Now Playing shows who's listening and which list is drifting", "Continue a list where you left it", "Search in ☰ Lists and inside any list")),
        Release("0.27", listOf("See who's listening: colours, a name tab and a badge on the car's cover art", "👻 Guest: listens without changing anyone's shuffle")),
        Release("0.26", listOf("Replay count on the play button", "Songs you play 10 times in a month get hearted", "Dragging to the end no longer counts as a finish", "Tap the track count for tips")),
        Release("0.25", listOf("Album (in brackets) or folder (/like this/) under every song", "Album next to the title in Now Playing")),
        Release("0.24", listOf("Pick up where you left off restores the whole queue and its list", "Playlists are now Lists", "Templates folded into the rule editor")),
        Release("0.23", listOf("Back up and restore all your Drift data", "Automatic daily backup in Download/Drift")),
        Release("0.22", listOf("Build it with AI: describe a list in your own words to any AI chat app")),
        Release("0.21", listOf("Rule playlists can use plays, skips, dates, length and hearts", "Sort and limit any rule playlist", "Templates to start from")),
        Release("0.20", listOf("Rule playlists: combine searches with any/all", "Delete a song or show its folder from Information", "This history")),
        Release("0.19", listOf("Cast to Chromecast")),
        Release("0.18", listOf("Sweet fades never cut a song: the next one starts under the ending", "Song score shown next to Nudge")),
        Release("0.17", listOf("Open any audio file with Drift", "Rescan music folder")),
        Release("0.16", listOf("Three listeners, each with their own shuffle and Favourites")),
        Release("0.15", listOf("Double-tap the cover to jump ahead, long-press for details", "Long-press a song in the queue", "Fuller app icon")),
        Release("0.14", listOf("Next song starts under a quiet ending", "Fade log in the brave settings")),
        Release("0.13", listOf("Sweet fades: silent starts skipped, soft next", "Finished means 90% played")),
        Release("0.12", listOf("Waveform seek bar coloured by bass, mids and highs", "Live waves behind the controls")),
        Release("0.11", listOf("New learning shuffle you can tune", "Nudge songs up or down", "Settings for the brave")),
        Release("0.10 and earlier", listOf("Playlists that never forget", "Android Auto with a shuffle that learns", "Saved searches, history and Rewind")),
    )

    private fun current(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

    /** True when this version's notes haven't been opened yet (for the dot on History). */
    fun unseen(context: Context): Boolean =
        context.getSharedPreferences("drift", Context.MODE_PRIVATE).getString("whats_new_seen", null) != releases.first().version

    fun markSeen(context: Context) {
        context.getSharedPreferences("drift", Context.MODE_PRIVATE).edit().putString("whats_new_seen", releases.first().version).apply()
    }

    fun isCurrent(context: Context, r: Release) = current(context).startsWith(r.version + ".") || current(context) == r.version
}

@Composable
fun WhatsNewDialog(context: Context, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text("What's new", color = TextHi, fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
                items(WhatsNew.releases) { r ->
                    val now = WhatsNew.isCurrent(context, r)
                    Column(Modifier.padding(vertical = 8.dp)) {
                        Text(
                            "v${r.version}" + if (now) "  · you're on this" else "",
                            color = if (now) Coral else Amber,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(2.dp))
                        r.highlights.take(3).forEach { h ->
                            Text("• $h", color = TextHi, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = Mist) } },
    )
}
