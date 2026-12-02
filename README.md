<p align="center">
  <img src="https://img.shields.io/badge/drift-0.6.0-FF7A45?style=for-the-badge" alt="drift 0.6.0" />
</p>

<h1 align="center">drift</h1>

<p align="center">
  <strong>The local music player that learns from habit.</strong><br />
  Your files, on your device. No streaming, no account, no cloud —<br />
  just a shuffle that gets better the more you listen.
</p>

<p align="center">
  <a href="https://github.com/yadavankur/drift/actions/workflows/build.yml"><img src="https://github.com/yadavankur/drift/actions/workflows/build.yml/badge.svg" alt="Build APK" /></a>
  <img src="https://img.shields.io/badge/Kotlin-2.0.20-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.0.20" />
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0 and up" />
  <img src="https://img.shields.io/badge/Media3-1.4.1-FF7A45" alt="Media3 1.4.1" />
  <img src="https://img.shields.io/badge/Compose-Material_3-6FE3D0" alt="Jetpack Compose Material 3" />
</p>

<p align="center">
  <a href="#what-it-does">What it does</a> ·
  <a href="#how-it-learns">How it learns</a> ·
  <a href="#get-drift">Get Drift</a> ·
  <a href="#inside-the-app">Inside the app</a>
</p>

---

## What it does

| | |
|---|---|
| 🎵 **Local library** | Plays the music already on your phone, scanned from a base folder you choose. Built on Media3 / ExoPlayer. |
| 🧠 **Learning shuffle** | Shuffle that learns from skips, full plays and context — in real play order, not a reshuffled deck. |
| 💾 **Playlists that survive** | Playlists, favourites and play counts are keyed to each track, so they survive rescans and reinstalls. |
| 🚗 **Android Auto** | Browse, search, voice, resume and car buttons — with album art — right from the car. |
| ⏭️ **Up next, done right** | A proper queue view, smart back (the 5-second rule), skip exits repeat-one, and ±10-second controls. |
| ✨ **Auto playlists** | Most-played and recent listening, plus saved searches scoped to a folder. |
| 🌙 **Dark by design** | A dark now-playing screen with embedded album art and generated colour-tile collages where art is missing. |

## How it learns

No server, no profile, no tracking — the learning lives in a small file on your phone.

1. **A play counts after 20 seconds** of real listening — a skip doesn't count.
2. **Plays are remembered by track**, not by file path, so a rescan or reinstall doesn't wipe them.
3. **Most-played means 3+ plays in the last 30 days**, most-played first — so old favourites fade and current habits surface.
4. **Recent history keeps your last 50 tracks**, feeding resume, recents and auto playlists.

The more you listen — and skip — the more Drift drifts toward what you actually want to hear.

## Get Drift

### From CI

Every push to `main` builds an APK. Grab the latest from the
[**Build APK** run](https://github.com/yadavankur/drift/actions/workflows/build.yml)
(`drift-apk` artifact, or `drift-debug-apk` if the release build fails), then
sideload it on your phone.

### Build it yourself

1. Open the project in Android Studio.
2. Run the `app` configuration on a device or emulator.
3. Pick a base folder, grant audio permission, and press play.

| Requirement | Version |
|---|---|
| Android | 8.0+ (API 26) |
| Kotlin | 2.0.20 |
| Jetpack Compose | Material 3, BOM 2024.09.00 |
| Media3 | 1.4.1 (ExoPlayer + session) |
| Java | 17 |

## Inside the app

| Area | Where to look |
|---|---|
| UI, now playing, queue & playlists | `app/src/main/java/app/drift/App.kt`, `NowPlaying.kt`, `PlaylistsUi.kt` |
| Playback & learning | `PlaybackService.kt`, `PlayStats.kt` |
| Library & car | `Library.kt`, `Catalog.kt`, `CarLibrary.kt` |
| Art | `Art.kt`, `ArtProvider.kt` |
| Theme | `Theme.kt` — Ink `#0B0D12`, Coral `#FF7A45`, Foam `#6FE3D0`, Amber `#FFC069` |

---

<p align="center">
  <sub>drift · v0.6.0 · Kotlin + Compose + Media3 · <a href="https://github.com/yadavankur/drift/issues">Issues</a></sub>
</p>
