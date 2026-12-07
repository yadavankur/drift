<h1 align="center">drift</h1>

<p align="center">
  <strong>A music player for the songs already on your phone, with a shuffle that gets to know you.</strong><br />
  No streaming, no account, nothing leaves your phone.
</p>

<p align="center">
  <img src="docs/screenshots/library.png" width="250" alt="Your library, newest songs first" />
  &nbsp;
  <img src="docs/screenshots/nowplaying.png" width="250" alt="Now playing" />
  &nbsp;
  <img src="docs/screenshots/playlists.png" width="250" alt="Playlists" />
</p>

<p align="center"><sub>Screenshots use a made-up library.</sub></p>

---

## Why drift?

Most music players shuffle at random. Drift pays attention instead. Songs you play to the end come up more often, songs you keep skipping fade into the background, and songs you haven't heard in a while slowly work their way back. There's nothing to set up or rate. Just listen.

## What you get

- **A shuffle that learns.** The more you listen, the more it plays what you actually like.
- **Favourites and playlists that stay put.** Moving or rescanning your music won't break them.
- **Playlists made for you.** Recently added, your most played, your listening history, and songs you keep skipping (in case you want to clear them out).
- **Saved searches.** Search for something like "OST" and save it as a playlist that keeps itself up to date.
- **Sweet fades.** Songs always play to their natural end - nothing is cut. Once a song's ending has faded under -50 dB, the next one starts underneath it (at most 8 s of overlap; both adjustable). Silent starts are skipped, and pressing next fades softly.
- **A queue you can trust.** "Up next" shows exactly what's coming, even on shuffle.
- **Android Auto.** Browse your music, playlists and folders from the car, with album art and voice control.
- **Easy on the eyes.** A dark design, real album art where your songs have it, and a soft glow that moves with the music. Animations can be switched off.
- **Tidy titles.** Messy file names like `what_s_up_official_video.mp3` show up as "What's Up".

## Getting it

Drift isn't on the Play Store. Each update is built automatically on GitHub:

1. Open the latest [**Build APK**](https://github.com/yadavankur/drift/actions/workflows/build.yml) run.
2. Download the newest **drift-…** file (named by version, date and time), unzip it and open the file to install.
3. New versions install over the old one. Your playlists and listening history are kept.

## Using it in the car

Android Auto hides apps that don't come from the Play Store, so you need to allow it once:

1. On your phone, go to **Settings → Android Auto** and tap **Version** about 10 times until developer settings are unlocked.
2. Open the **⋮** menu → **Developer settings** and turn on **Unknown sources**.
3. Make sure Drift is ticked under **Customise launcher**.

Browsing in the car never interrupts what's playing. Pick **Shuffle all** at the top of any list, or tap a song to play from there.

## Little things worth knowing

- Swipe the album art left or right to skip. Double-tap it to jump ahead 10 seconds, triple-tap for 30, long-press for the song's details.
- Long-press a song in the queue to move it up next, remove it, add it to a playlist and more.
- **Rule playlists.** Lists that build themselves: by name (*title contains Zelda, Kirby, Pikmin*), by your listening (*played 3+ times this month*, *not played in 6 months*, *hearted but not lately*), by length or date added, with sort and limit. Start from a ready-made **template**, or search and tap Save. They keep up as your music and listening change, and work in the car. Or tap **Build it with AI**: copy a prompt into ChatGPT, Gemini, Claude or any AI chat, describe the list in your own words, and paste back its answer ([guide for AIs](https://yadavankur.github.io/drift/ai.html)).
- **Cast to your TV.** Tap the Cast button on Now Playing, or pick your Chromecast in Android's output switcher. Songs stream from your phone over Wi-Fi; stop casting and the music carries on from the phone where it left off.
- **Back up and restore.** ⋮ → Back up my Drift data saves playlists, hearts, every listener's scores and history and your settings to one file (not the music). Drift also refreshes a backup in Download/Drift once a day, so even an uninstall can be undone: ⋮ → Restore from a backup.
- **Open with Drift**: any audio file in Files or another app can be played in Drift (it doesn't count towards your shuffle). **Rescan music folder** in the ⋮ menu picks up files copied in by other apps without a restart.
- **Three listeners and a guest.** Each listener has a colour (coral, amber, teal) and their own shuffle, history and ♥ Favourites; everyone else's Favourites show up as playlists named after them. 👻 **Guest** listens with the first listener's shuffle but changes nothing. Who's listening shows as a name tab at the top (it shrinks after 5 seconds), a line on the mini player, and a corner badge on the cover art in the car. Switch from the name tab, the ⋮ menu, or the person button in the car.
- Long-press a song title to copy it.
- Pressing back within the first few seconds goes to the previous song. After that it restarts the current one.
- **⋮** on any song shows its details, including how much the shuffle currently likes it.
- Double-tap the **drift** logo for a surprise.

## Coming next

Soon: skins, a sleep timer, podcast mode (skip silences, speed up talk), playlists that remember where you were, tap to skip ahead, and trimming the endings off songs.

Later: Drift's own TV screen, rule-based smart playlists, a tag editor, and "sounds like this" radio.

Everything planned is on the [issues page](https://github.com/yadavankur/drift/issues).

---

<details>
<summary><strong>For the curious: how the shuffle decides</strong></summary>

<br />

Every song has a weight. Shuffle puts the whole queue in order using those weights, so heavier songs tend to come earlier. Every song still plays once per shuffle.

Drift remembers what happened to each song (finishes, early skips, your nudges, and how many plays ago it last came up) and works its weight out fresh, so changing a setting re-scores your whole history at once.

- **Listening:** each finish (90% or more played) makes a song 10% more likely, each skip in the first 20% makes it 10% less likely. It can't go beyond 5× either way. Going back to a song you just skipped undoes the skip. Pausing or switching the car off never counts against a song.
- **Missed you:** the longer since a song last came up, the more likely it gets. It doubles once you've heard a whole library's worth of songs since, and tops out at 2.5×. So it scales with your library and with how much you listen, not with the calendar.
- **Favourite:** ×3. **In one of your playlists:** ×1.5. **Your nudges:** +/− on any song, 25% each.
- **Lucky picks:** now and then, a song you enjoyed the first time it came up gets moved near the top of the next day's shuffle.

Every one of these numbers can be changed, along with presets and a plain random option, on a hidden screen. It's behind the logo, if you're brave.

Prefer pure randomness? Choose **⋮ → Plain random shuffle** at the top of the app.

</details>

<details>
<summary><strong>For developers</strong></summary>

<br />

Built with Kotlin, Jetpack Compose and Media3. Everything is stored in small files in the app's private storage.

| Area | Files (`app/src/main/java/app/drift/`) |
|---|---|
| Screens | `App.kt`, `NowPlaying.kt`, `PlaylistsUi.kt`, `Dialogs.kt`, `Rewind.kt` |
| Playback | `PlaybackService.kt` (playback, car, shuffle order, back/skip rules) |
| Learning | `Scores.kt` (rules and weights), `Tuning.kt` (the hidden settings), `PlayStats.kt` (play counts and history) |
| Library | `Library.kt`, `Names.kt` (title clean-up), `Playlists.kt`, `Catalog.kt` |
| Car and art | `CarLibrary.kt`, `ArtProvider.kt`, `Art.kt` |

Build it yourself with Android Studio (JDK 17), or run `gradle assembleRelease`. Screenshots are redrawn by the **Screenshots** workflow from `app/src/test/java/app/drift/Screens.kt`.

</details>
