<div align="center">
  <img src="app/src/main/res/drawable-nodpi/logo.png" width="112" alt="Laya app logo" />
  <h1>Laya</h1>
  <p>An Android music player for your local library and online discovery.</p>
</div>

[Download the APK](https://github.com/Srikanthmadhan/Laya/releases) · [Features](#features) · [Import playlists](#import-playlists) · [Build from source](#build-from-source)

## Install

1. Download the APK from [GitHub Releases](https://github.com/Srikanthmadhan/Laya/releases) on a device running **Android 8.0 (API 26) or later**. Version 1.2.2 requires Android 8.0 or later.
2. Open the APK and follow Android's installation prompts.
3. Open Laya and grant access to audio files to index music stored on your device. Open **Online** to search the streaming catalogue.

Android may require permission to install apps from the source you used to open the APK. Updates must use the same signing key as the installed build.

## Features

- **Offline library.** Browse songs, albums, artists, and folders. Search your device library, save favourites and bookmarks, and manage playlists without an internet connection.
- **Online discovery.** Search the catalogue, browse expanded artist profiles and complete album tracklists, and find related tracks with autoplay. The published Android build connects directly to the catalogue over HTTPS. Streaming availability depends on the provider, region, and recording.
- **Playback and queue.** Shuffle, repeat, add tracks with **Play Next**, and restore your queue and recent position. Use Android's notification and lock-screen controls during background playback.
- **Audio and lyrics.** Adjust the equalizer, bass boost, and loudness on supported devices. Import your own TXT or LRC lyrics, including line and word timing where the file provides it.
- **Resonance.** On-device metadata ranking combines qualified listening, context, favourites, playlist membership and feedback. Autoplay queues eligible tracks after manual and album/playlist entries.
- **Recap Studio.** Export custom online, offline or combined listening analytics as HTML, JSON or CSV, with embedded artwork in visual reports and shareable recap artwork.
- **Playlists and insights.** Create and reorder playlists, export them as CSV, JSON, or TXT, and explore listening history and playlist composition. Laya tracks online and offline listening separately.

## Import playlists

Laya reads exported track metadata and searches its online catalogue for matching recordings. No Spotify sign-in is required in Laya.

1. Export a playlist with [Exportify](https://exportify.app/) or prepare a CSV, JSON, ZIP, or TXT file. For TXT, use one song per line, optionally written as **Artist - Title**.
2. In Laya, open **Online → Library → Playlists → Add playlist → Import playlist**.
3. Choose the file, preview the tracks, and name the playlist.
4. Import the matched recordings, then review or retry unresolved tracks.

Imports preserve playlist order and intentional duplicates. Matching uses recording identifiers and available metadata such as title, artist, duration, album, and version. Imported entries are playable when Laya finds an available recording in its catalogue.

## Build from source

Use Android Studio with Android SDK Platform 37, Android SDK Platform Tools, and the bundled JDK.

```bash
git clone https://github.com/Srikanthmadhan/Laya.git
cd Laya
```

**Windows PowerShell**

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

**macOS or Linux**

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

With a device or emulator connected, install the APK with:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows, build instrumentation tests with `.\gradlew.bat :app:assembleDebugAndroidTest` and run them with `.\gradlew.bat :app:connectedDebugAndroidTest`. Use `-Pandroid.testInstrumentationRunnerArguments.liveOnline=true` to opt into live provider smoke tests.

## Architecture and verification

Laya uses Kotlin and Jetpack Compose with Hilt. A Media3 service owns ExoPlayer and serves both local and online playback. Android MediaStore indexes local audio, Room stores library and playback data, and DataStore stores preferences. OkHttp handles catalogue requests.

See [Recommendation and autoplay audit](RECOMMENDATION_AUDIT.md), [Test report](TEST_REPORT.md) and [Changelog](CHANGELOG.md) for verification and release changes.

## Privacy and services

Laya uses Android's audio library permission to index and play local files. Online search, streaming, and playlist matching send relevant requests to the online catalogue. The online integration uses an unofficial JioSaavn catalogue interface. Laya is independent of JioSaavn and Spotify.

Developed by [Srikanth Madhan](https://github.com/Srikanthmadhan). [Report an issue](https://github.com/Srikanthmadhan/Laya/issues).
