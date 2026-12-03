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
- **A queue you can trust.** "Up next" shows exactly what's coming, even on shuffle.
- **Android Auto.** Browse your music, playlists and folders from the car, with album art and voice control.
- **Easy on the eyes.** A dark design, real album art where your songs have it, and a soft glow that moves with the music. Animations can be switched off.
- **Tidy titles.** Messy file names like `what_s_up_official_video.mp3` show up as "What's Up".

## Getting it

Drift isn't on the Play Store. Each update is built automatically on GitHub:

1. Open the latest [**Build APK**](https://github.com/yadavankur/drift/actions/workflows/build.yml) run.
2. Download **drift-apk**, unzip it and open the file to install.
3. New versions install over the old one. Your playlists and listening history are kept.

## Using it in the car

Android Auto hides apps that don't come from the Play Store, so you need to allow it once:

1. On your phone, go to **Settings → Android Auto** and tap **Version** about 10 times until developer settings are unlocked.
2. Open the **⋮** menu → **Developer settings** and turn on **Unknown sources**.
3. Make sure Drift is ticked under **Customise launcher**.

Browsing in the car never interrupts what's playing. Pick **Shuffle all** at the top of any list, or tap a song to play from there.

## Little things worth knowing

- Swipe the album art left or right to skip.
- Long-press a song title to copy it.
- Pressing back within the first few seconds goes to the previous song. After that it restarts the current one.
- **⋮** on any song shows its details, including how much the shuffle currently likes it.
- Double-tap the **drift** logo for a surprise.

---

<details>
<summary><strong>For the curious: how the shuffle decides</strong></summary>

<br />

Every song has a weight. Shuffle puts the whole queue in order using those weights, so heavier songs tend to come earlier. Every song still plays once per shuffle.

- **Listening:** starts at 1.0. Playing a song to the end nudges it up (+0.1). Skipping in the first 20% nudges it down (−0.1). It never goes below 0.1 or above 1.9. Going back to a song you just skipped undoes the skip. Pausing or switching the car off never counts against a song.
- **Missed you:** a song you haven't heard gains a little each day you use Drift (+0.01), up to +1.5 after about five months.
- **Favourite:** +4. **In one of your playlists:** +1.
- **Lucky picks:** now and then, a song you enjoyed the first time it came up gets moved near the top of the next day's shuffle.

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
| Learning | `Scores.kt` (weights), `PlayStats.kt` (play counts and history) |
| Library | `Library.kt`, `Names.kt` (title clean-up), `Playlists.kt`, `Catalog.kt` |
| Car and art | `CarLibrary.kt`, `ArtProvider.kt`, `Art.kt` |

Build it yourself with Android Studio (JDK 17), or run `gradle assembleRelease`. Screenshots are redrawn by the **Screenshots** workflow from `app/src/test/java/app/drift/Screens.kt`.

</details>
