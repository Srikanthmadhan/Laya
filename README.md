<div align="center">

# L A Y A

### Your music. Your library. Your rhythm.

**An offline-first Android music player with online streaming, intelligent playlist migration, personalized listening insights and fine-grained audio controls.**

[![Android](https://img.shields.io/badge/Android-8.0%2B-242424?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-Native-242424?style=for-the-badge&logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Compose](https://img.shields.io/badge/Jetpack-Compose-242424?style=for-the-badge&logo=jetpackcompose&logoColor=white)](https://developer.android.com/compose)
[![Media3](https://img.shields.io/badge/Media3-ExoPlayer-242424?style=for-the-badge)](https://developer.android.com/media/media3)

[**Download APK**](https://github.com/Srikanthmadhan/Laya/releases) · [**Features**](#features) · [**Playlist migration**](#playlist-migration) · [**Architecture**](#architecture) · [**Build from source**](#build-from-source)

</div>

---

## Overview

Laya brings local music and internet-based music discovery into a single native Android application. Built with Kotlin, Jetpack Compose and Media3, it combines a minimal, artwork-led interface with persistent playback, audio effects, playlist management and data-driven insights.

The offline library is independent of the online catalogue. Laya's online player resolves authorized media on demand, directly from the device, without requiring a desktop application, manually configured server or LAN connection.

| **Offline-first** | **Online discovery** | **Playlist migration** |
| :--- | :--- | :--- |
| Browse and play music stored on your device, even without internet. | Search, discover and stream available recordings through the integrated catalogue. | Bring existing playlists into Laya using exported metadata files. |
| **Audio control** | **Listening insights** | **Native Android** |
| Tune playback using equalization, bass boost, loudness and visualization. | Explore listening activity, artist diversity and playlist composition. | Compose UI, background media service, persistent state and system media controls. |

## Features

### 01 / Offline music library

- Automatic audio indexing with Android MediaStore.
- Browse by songs, albums, artists and folders; search the local library.
- Favourites, user-created playlists and smart collections.
- Album artwork, track metadata and song bookmarks.
- Independent local playback without an internet connection.
- JSON backup and restore for local playlists, favourites, imported lyrics and bookmarks.

### 02 / Online music & discovery

- Dedicated online experience, separate from the local library.
- Online search, discovery, artist and album browsing, favourites and listening history.
- On-demand resolution of authorized audio URLs and incremental HTTP streaming.
- Related-track discovery and autoplay using the existing catalogue.
- Stable recording identifiers, bounded in-memory caches and signed-URL refresh handling.
- No manual IP configuration, server pairing, local proxy or external Python process.

### 03 / Playback experience

| Playback | System integration |
| :--- | :--- |
| Play, pause, seek and skip | Background media service |
| Shuffle and repeat | Notification media controls |
| Play Next and persistent queue | Lock-screen playback controls |
| Queue management and autoplay | Android MediaSession integration |
| Queue and recent-position restoration | Mini-player and full-screen player |

Playback is powered by a service-owned Media3 ExoPlayer. Local and online tracks use the same established media playback infrastructure while retaining their respective library boundaries.

### 04 / Audio & lyrics

- Audio-session equalizer, bass boost and loudness controls on supported hardware.
- Audio visualization, subject to device support and required permissions.
- User-imported TXT and LRC lyrics.
- Line-synchronized and enhanced word-timed lyrics where the imported file provides timing.
- Manual lyrics timing offset and lyrics search.

### 05 / Playlists & smart collections

- Create, rename, edit and organize playlists.
- Add tracks, reorder entries and manage artwork or descriptions.
- Online and offline playlist management.
- Smart collections such as most replayed, played to the end and recently played mixes.
- Playlist export to CSV, JSON and TXT.
- Playlist-specific analytics and import coverage.

## Playlist migration

**Bring your playlists, not your streaming credentials.** Laya imports track metadata from files, identifies equivalent recordings in its own catalogue and creates a native Laya playlist. The original source playlist remains unchanged.

| Format | Intended use |
| :--- | :--- |
| **CSV** | Exportify exports and generic playlist spreadsheets |
| **JSON** | Spotify account playlist exports and generic structured playlists |
| **ZIP** | Archives containing multiple supported playlist files |
| **TXT** | Plain-text song lists |

### Import in four steps

1. Export a Spotify playlist using [Exportify](https://exportify.app/) or obtain a supported playlist file.
2. Open **Online → Library → Playlists → Add playlist → Import playlist** in Laya.
3. Select the file, preview its contents and choose a playlist name.
4. Import the matched recordings; review or retry unresolved entries as needed.

### Intelligent recording matching

Laya combines metadata normalization and deterministic record linkage to distinguish specific recordings rather than relying on song titles alone.

| Matching signal | Weight |
| :--- | ---: |
| Track title | 35% |
| Credited artists | 25% |
| Duration | 20% |
| Album | 10% |
| Recording version | 5% |
| Release-year compatibility | 5% |

The matcher uses ISRC where available, Unicode normalization, Jaro–Winkler similarity, Levenshtein distance, token overlap and artist-set comparison. Strong identifier matches can take priority over fuzzy scoring. The highest-scoring eligible candidate is selected automatically, with stable first-result ordering for equal scores. Low-confidence or conflicting recordings are retained for review rather than silently replaced.

- Original playlist order and intentional duplicate entries are preserved.
- Unresolved entries remain available for review.
- Imported metadata is separate from playable catalogue identifiers.
- Spotify preview URLs are not used as playback sources.
- Match scores are heuristic rankings, not measured accuracy probabilities.

```mermaid
flowchart LR
    A[CSV / JSON / ZIP / TXT] --> B[Parse and normalize]
    B --> C[Catalogue search]
    C --> D[Recording matching]
    D -->|Eligible match| E[Native playlist]
    D -->|Uncertain or unavailable| F[Review unmatched]
    F --> E
    E --> G[Existing playback engine]
    E --> H[Playlist Insights]
```

## Listening & playlist insights

Laya turns available track metadata and recorded playback events into useful statistics. Online and local listening reports remain separate.

| **Music composition** | **Listening behaviour** |
| :--- | :--- |
| Track count, unique recordings and duplicates | Listening activity from recorded playback events |
| Known duration, average, median and duration distribution | Frequently played tracks and artists |
| Credited artists and top albums | Listening history and playback-based collections |
| Artist diversity and concentration | Playlist-specific activity when attribution is available |
| Album release years and decades | Progress and completion metrics where supported |
| Playlist addition timeline and import coverage | Separate online and offline reports |

Artist diversity uses Shannon entropy and normalized concentration measures. Collaborative recordings can contribute fractional artist credit. Missing metadata is treated as unknown; source popularity, release dates and playlist addition timestamps must not be confused with actual listening activity.

Imported playlists may contain more source entries than playable recordings. Insights distinguish the original collection, matched entries and known duration from actual playback availability.

## Design philosophy

- **Artwork first:** music and its associated artwork are the focus of the library.
- **Minimal visual language:** monochrome surfaces, clear typography and restrained accents.
- **Native interactions:** familiar Android navigation, system file selection and media controls.
- **Independent modules:** playlist migration and insights consume existing catalogue and library interfaces without introducing a second playback engine.

The current interface is designed for Android phones and tablets. The playlist experience continues to be refined, including artwork-led library presentation and clearer visual analytics.

## Architecture

```mermaid
flowchart TD
    UI[Jetpack Compose UI] --> VM[Hilt ViewModels]
    VM --> LOCAL[Local library and playlists]
    VM --> ONLINE[Online catalogue and resolver]
    VM --> MIG[Playlist migration and insights]
    MS[Android MediaStore] --> LOCAL
    LOCAL <--> DB[(Room database)]
    VM <--> PREF[DataStore preferences]
    MIG --> ONLINE
    MIG --> ONLINEPLAYLIST[Online playlist repository]
    MIG --> STATS[Metadata and listening statistics]
    VM --> CTRL[Media3 controller]
    CTRL <--> SERVICE[Media3 library service]
    SERVICE --> PLAYER[ExoPlayer]
    SERVICE <--> QUEUE[Persistent queue]
    QUEUE --> DB
    PLAYER --> ONLINE
    ONLINE --> PROVIDER[Authorized catalogue and audio]
    PLAYER --> EVENTS[Playback event recording]
    EVENTS --> DB
    DB --> STATS
```

### Technology stack

| Layer | Technology |
| :--- | :--- |
| Language | Kotlin |
| UI | Jetpack Compose, Material 3 |
| Playback | AndroidX Media3, ExoPlayer, MediaSession |
| Dependency injection | Hilt |
| Local music indexing | Android MediaStore |
| Persistence | Room, DataStore |
| Networking | OkHttp, HTTPS, HTTP Range requests |
| Artwork | Coil |
| Background tasks | WorkManager, Kotlin coroutines |
| Playlist matching | ISRC, fuzzy string similarity, metadata validation |
| Analytics | Kotlin aggregation, descriptive statistics, Shannon entropy |
| Build tooling | Gradle, Android Studio |

## Installation

1. Visit [GitHub Releases](https://github.com/Srikanthmadhan/Laya/releases) and download an available APK.
2. Install it on an Android device running **Android 8.0 (API 26) or later**.
3. Grant audio library permission to index music on your device.
4. Open Online for internet-based discovery and streaming.

Android may ask for permission to install an APK from the selected source. For an upgrade, use a build signed with the same key as the installed application.

## Build from source

**Requirements:** Android Studio, Android SDK Platform 37, Android Platform Tools and the JDK bundled with Android Studio.

```bash
git clone https://github.com/Srikanthmadhan/Laya.git
cd Laya
```

On Windows PowerShell:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On macOS or Linux:

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Instrumentation and release packaging

```powershell
.\gradlew.bat :app:assembleDebugAndroidTest
.\gradlew.bat :app:connectedDebugAndroidTest
.\gradlew.bat :app:assembleRelease
```

With a supported device connected, the live-online instrumentation option can be enabled using `-Pandroid.testInstr9yMnTm4NSzvG9rrwjM2ec8xZgh1cafXH8.liveOnline=true`.

The unsigned release APK is generated under `app/build/outputs/apk/release/`. Use Android Studio's **Generate Signed Bundle / APK** workflow and keep signing credentials outside version control.

## Verification & limitations

See [VERIFICATION.md](https://github.com/Srikanthmadhan/Laya/blob/main/VERIFICATION.md) for documented build checks, live provider probes and remaining device tests. Those results apply to the builds described there, not automatically to every later update.

- The online integration uses an unofficial JioSaavn catalogue interface and provider-issued authorization. Availability depends on region, recording, provider policies and access rights.
- Playlist migration uses exported metadata; it does not transfer Spotify audio or guarantee that every original recording exists in the destination catalogue.
- Audio effects, visualizer and media controls can vary by Android version and device hardware.
- Crossfade and the app-controlled gapless setting are unfinished according to the repository's verification notes.
- Playlist analytics depend on available metadata and actual recorded playback. Missing values and incomplete historical attribution limit some metrics.

## Privacy & third-party services

Local library access is used to discover and play device music. Online search and playback require network requests to the integrated catalogue; playlist matching also sends relevant search metadata to that catalogue. Playlist imports do not require Spotify credentials inside Laya. Keep private playlist exports, signed media URLs, access credentials and signing keys out of the public repository.

Laya is an independent application and is not affiliated with Spotify or JioSaavn. Music, artwork and third-party metadata remain subject to their respective rights and applicable terms. Use authorized sources and recordings.

## About the project

Developed by [Srikanth Madhan](https://github.com/Srikanthmadhan).

Laya demonstrates native Android software engineering, media playback infrastructure, information retrieval, cross-platform metadata migration and statistical listening analytics in a single application.

<div align="center">

---

**L A Y A** · Your music, your way.

[Source code](https://github.com/Srikanthmadhan/Laya) · [Releases](https://github.com/Srikanthmadhan/Laya/releases) · [Report an issue](https://github.com/Srikanthmadhan/Laya/issues)

</div>
