<h1 align="center">drift</h1>

<p align="center">
  <strong>The local music player whose shuffle learns from you.</strong><br />
  Your files, on your phone. No streaming, no account, no cloud.
</p>

<p align="center">
  <a href="https://github.com/yadavankur/drift/actions/workflows/build.yml"><img src="https://github.com/yadavankur/drift/actions/workflows/build.yml/badge.svg" alt="Build APK" /></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0 and up" />
  <img src="https://img.shields.io/badge/Android_Auto-supported-FF7A45" alt="Android Auto supported" />
  <img src="https://img.shields.io/badge/Kotlin-Compose_%2B_Media3-6FE3D0?logo=kotlin&logoColor=white" alt="Kotlin, Jetpack Compose and Media3" />
</p>

<p align="center">
  <a href="#what-it-does">What it does</a> ·
  <a href="#how-the-shuffle-learns">How the shuffle learns</a> ·
  <a href="#install">Install</a> ·
  <a href="#android-auto">Android Auto</a> ·
  <a href="#inside-the-code">Inside the code</a>
</p>

<p align="center">
  <img src="docs/screenshots/library.png" width="250" alt="Library: Recent tab grouped by week, with mini player and shuffle button" />
  &nbsp;
  <img src="docs/screenshots/nowplaying.png" width="250" alt="Now playing: cover, seek bar, shuffle, repeat and Up next" />
  &nbsp;
  <img src="docs/screenshots/playlists.png" width="250" alt="Playlists: Made for you and your own playlists" />
</p>

<p align="center"><sub>Rendered from the app's real screens with an invented demo library (<code>app/src/test/.../Screens.kt</code>). Re-render with the <b>Screenshots</b> workflow.</sub></p>

---

## What it does

| | |
|---|---|
| 🎵 **Your library** | Plays the music already on your phone. Pick a base folder (e.g. `Music/`) and everything (lists, search, car) stays inside it. Messy filenames are cleaned up for display. |
| 🧠 **Learning shuffle** | Finishes, early skips, favourites, playlists and how long a song has been neglected all shape what comes next. [Details below.](#how-the-shuffle-learns) |
| ⏭️ **A real queue** | Shuffle reorders the actual queue, so *Up next* (phone and car) shows the true play order. Back restarts after 5 s, goes to the previous song before that. Skipping leaves repeat-one. ±10 s on the lock screen. |
| 💾 **Playlists that stick** | Your own playlists, ♥ Favourites and saved searches. Songs are remembered by filename + length, so rescans don't break them. |
| ✨ **Made for you** | Recently added · Most played (3+ plays in 30 days) · History (last 50) · Rarely enjoyed (songs you keep skipping: delete candidates). |
| 🚗 **Android Auto** | For you / Playlists / Recent / Folders tabs, album art and folder collages, ♥, shuffle, repeat and ±10 s buttons, voice and search. |
| 🌙 **Dark by design** | Embedded album art where it exists, generated colour tiles where it doesn't. |

Tabs on the phone: **Recent · ♥ · Popular · A–Z · Playlists**. Popular ranks songs by what they've *earned* (base score + ♥ + playlist), not by neglect.

## How the shuffle learns

Every song has a **weight**. Shuffle orders the whole queue by weight. Heavier songs tend to come first, nothing repeats in a pass.

```
weight = base + not-played bonus + ♥ + playlist
```

| Part | Rule |
|---|---|
| **Base** | Starts at **1.0**, stays within **0.1–1.9**. Played to the end: **+0.1**. Next pressed before 20%: **−0.1**. |
| **Skips are forward-only** | Back is never a skip. Going straight back to a song you just skipped refunds its −0.1. Pausing, stopping or the car switching off changes nothing. Repeat-one counts every loop. |
| **Not-played bonus** | **+0.01 per Drift day** since the song last came up (played *or* skipped), capped at **+1.5** after 150 days. A genuine second chance for songs you've drifted away from. |
| **♥ Favourite** | **+4** |
| **In any of your playlists** | **+1** (once, however many playlists) |
| **Lucky picks** | Each day, up to 2 songs you finished on their first play (or first play in 150 days) are slotted into the **top 10** of the next day's first shuffle. Finish it again: **+0.2** instead of +0.1. |

A *Drift day* is a calendar date on which Drift played something, so a holiday away from the app doesn't inflate anything.

To see it working: **⋮ → Information** on any song shows its weight and breakdown (e.g. `5.42 = base 1.30 + not played +0.12 + ♥ +4`), plays, finishes and skips, and when it last played. Prefer pure randomness? **⋮ → Plain random shuffle**.

Everything is stored in small JSON files in the app's private storage. Nothing leaves the phone.

## Install

There are no store releases. Every push to `main` builds a signed APK:

1. Open the latest [**Build APK** run](https://github.com/yadavankur/drift/actions/workflows/build.yml).
2. Download the **`drift-apk`** artifact (a small release build), unzip, and install it.
3. Builds share one signing key, so each new APK installs over the last one and keeps your playlists and scores.

To build it yourself: open the project in Android Studio (JDK 17) and run `app`, or run `gradle assembleRelease`.

## Android Auto

Sideloaded apps are hidden in Android Auto until you allow them (one-off):

1. On the phone: **Settings → Android Auto**, scroll to the bottom, tap **Version** ~10 times and allow developer settings.
2. **⋮ → Developer settings → Unknown sources:** on.
3. **Customise launcher:** make sure Drift is ticked.

In the car, opening a list never interrupts what's playing. Each list starts with **Shuffle all**, and tapping a song plays the list in order from there.

## Inside the code

| Area | Files (`app/src/main/java/app/drift/`) |
|---|---|
| Screens | `App.kt` (library, tabs, queue), `NowPlaying.kt`, `PlaylistsUi.kt`, `Dialogs.kt` |
| Playback | `PlaybackService.kt` (session, car callbacks, `LoopAwarePlayer`: real-order shuffle, smart back) |
| Learning | `Scores.kt` (weights, skips, lucky picks), `PlayStats.kt` (20-second play counts, history) |
| Library | `Library.kt` (MediaStore scan), `Names.kt` (title clean-up), `Playlists.kt`, `Catalog.kt` |
| Car & art | `CarLibrary.kt` (browse tree), `ArtProvider.kt` (embedded art, collages, tiles), `Art.kt` |
| Look | `Theme.kt`: Ink `#0B0D12` · Coral `#FF7A45` · Amber `#FFC069` · Foam `#6FE3D0` |

---

<p align="center"><sub>drift · Kotlin · Jetpack Compose · Media3</sub></p>
