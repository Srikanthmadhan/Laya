# Laya

Laya is an offline-first Android music player with a monochrome Jetpack Compose interface. It indexes device audio through MediaStore and plays it through a Media3 media session. The Online tab adds search, discovery, playlists and autoplay over the internet.

## Features

- Device library browsing by song, artist, album and folder, with local search, favourites and playlists.
- Background playback, a persistent queue, shuffle, repeat, Play Next and autoplay. Room checkpoints restore the queue and a recent playback position after reopening.
- User-imported TXT and LRC lyrics with line and enhanced word timing, a manual offset and lyrics search.
- Audio-session equalizer, bass boost, loudness and visualization controls on supported devices. The visualizer requires Android audio recording permission.
- Listening history and insights built from actual playback events. Local and online listening use separate reporting.
- JSON export and restore for device playlists, favourites, imported lyrics and song bookmarks. Import favourites after the device library has indexed the matching tracks.

## Architecture

Kotlin, Compose and Material 3 provide the UI. Hilt wires ViewModels, repositories and the Media3 service. Room stores the indexed library and user relationships, while DataStore stores preferences. OkHttp handles the normal streaming integration, Coil loads artwork, and WorkManager runs downloads.

```mermaid
flowchart LR
    UI["Compose screens"] --> VM["ViewModels"]
    VM --> Repositories["Library, lyrics and insights repositories"]
    MS["Android MediaStore"] --> Repositories
    Repositories <--> Room["Shared Room database"]
    VM <--> Prefs["DataStore preferences"]
    VM --> Controller["Media3 controller"]
    Controller <--> Service["Media3 library service"]
    Queue["Serialized queue engine"] <--> Service
    Queue --> Room
    Service --> Player["Service-owned ExoPlayer"]
    Player --> Meter["Playback meters"]
    Meter --> Room
    VM --> Online["Online catalogue and resolver"]
    Player --> Online
    Online --> Provider["Catalogue and authorized audio"]
```

## Playlist migration and insights

Open **Online → Library → Playlists → Add playlist → Import playlist**. Choose an Exportify CSV, generic CSV or JSON, Spotify playlist JSON, TXT song list, or ZIP archive. Preview and rename the playlist before import. Laya uses the online catalogue to match recordings and preserves the original playlist order and duplicate entries. Use **Review unmatched** to resolve entries the catalogue could not match.

Open **Playlist insights** from an online playlist to explore artists, albums, release decades, playlist additions and listening activity. Online and offline playlists can export to CSV, JSON or TXT.

## Install

Download the debug APK from [GitHub Releases](https://github.com/Srikanthmadhan/Laya/releases). Open it on an Android device running Android 8.0 or later.

## Build from source

Install Android Studio, Android SDK Platform 37 and Platform Tools. Use Android Studio's bundled JDK. The app supports Android API 26 and newer. Let Gradle resolve dependencies on a first build. Gradle offline mode works with a populated cache.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Open the app and grant audio library access to scan the device. To run instrumentation with a device attached, use `gradlew.bat :app:connectedDebugAndroidTest`. Add `-Pandroid.testInstrumentationRunnerArguments.liveOnline=true` to exercise live streaming.

## Online playback

Open **Online**, search for a track and tap it to play. Laya uses the unofficial JioSaavn catalogue and requests a signed audio URL for each recording. Media3 uses HTTP range requests for streaming and seeking. Stream URLs stay in memory. The provider controls availability by recording, region and access rights.

The local library plays files indexed by Android MediaStore. Grant audio access to see your music. It works independently of the online catalogue.

## Release packaging

Run `gradlew.bat :app:assembleRelease` to create `app/build/outputs/apk/release/app-release-unsigned.apk`. Use Android Studio's **Generate Signed Bundle / APK** with your own signing key to prepare a distributable artifact. Keep the keystore, passwords and machine-specific paths outside Git. Verify the signed release on a device before distributing it.

See [verification notes](VERIFICATION.md) for the device tested and the remaining checks. Third-party streaming depends on upstream availability and access. Crossfade and the app-controlled gapless setting are unfinished. Playback routes, audio effects and display behavior require physical-device checks.

## Résumé description

Built an offline-first Android music player with Kotlin, Jetpack Compose and Media3. Implemented a persistent playback queue, MediaStore indexing, synchronized user-imported lyrics and listening insights backed by Room.
