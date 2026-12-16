<div align="center">

<!-- Custom, repository-hosted animated typography. No JavaScript or external font service. -->
<a href="https://github.com/Srikanthmadhan/Laya">
  <img src="docs/assets/laya-hero.gif" width="100%" alt="Laya — Your music. Your rhythm. Local library, online discovery, playlist migration and listening insights." />
</a>

<h3>One library experience. Two ways to listen.</h3>

<p><strong>A native Android music player for offline listening, online discovery,<br />intelligent playlist migration and personal music analytics.</strong></p>

<p>
  <a href="https://github.com/Srikanthmadhan/Laya/releases"><img src="https://img.shields.io/badge/GET_LAYA-Download_APK-F4F2ED?style=for-the-badge&amp;logo=android&amp;logoColor=111113&amp;labelColor=222326" alt="Download Laya APK" /></a>
  <a href="https://github.com/Srikanthmadhan/Laya/releases"><img src="https://img.shields.io/github/v/release/Srikanthmadhan/Laya?style=for-the-badge&amp;label=RELEASE&amp;color=303236&amp;labelColor=17181A" alt="Latest release" /></a>
</p>

<p>
  <a href="https://kotlinlang.org/"><img src="https://img.shields.io/badge/Kotlin-202124?style=flat-square&amp;logo=kotlin&amp;logoColor=white" alt="Kotlin" /></a>
  <a href="https://developer.android.com/compose"><img src="https://img.shields.io/badge/Jetpack_Compose-202124?style=flat-square&amp;logo=jetpackcompose&amp;logoColor=white" alt="Jetpack Compose" /></a>
  <a href="https://developer.android.com/media/media3"><img src="https://img.shields.io/badge/Media3-202124?style=flat-square&amp;logoColor=white" alt="Media3" /></a>
  <a href="https://developer.android.com/"><img src="https://img.shields.io/badge/Android-8.0%2B-202124?style=flat-square&amp;logo=android&amp;logoColor=white" alt="Android 8.0 and later" /></a>
</p>

[Overview](#overview) &nbsp;·&nbsp; [Features](#features) &nbsp;·&nbsp; [Migration](#playlist-migration) &nbsp;·&nbsp; [Insights](#listening--playlist-insights) &nbsp;·&nbsp; [Architecture](#architecture) &nbsp;·&nbsp; [Install](#installation)

</div>

---

## Overview

**Laya** brings local music and internet-based music discovery into a single native Android application. Built with **Kotlin**, **Jetpack Compose**, and **Media3**, it combines a minimal, artwork-led interface with persistent playback, audio effects, playlist management, and data-driven insights.

The offline library remains completely independent of the online catalogue. Laya's online player resolves authorized media on demand, directly from the device—without requiring a desktop application, manually configured server, or LAN connection.

<table>
  <tr>
    <td width="33%" valign="top">
      <p><code>01</code> &nbsp;<strong>Offline-first</strong></p>
      <sub>Browse and play music stored on your device, even without an internet connection.</sub>
    </td>
    <td width="33%" valign="top">
      <p><code>02</code> &nbsp;<strong>Online discovery</strong></p>
      <sub>Search, discover, and stream available recordings through the integrated catalogue.</sub>
    </td>
    <td width="33%" valign="top">
      <p><code>03</code> &nbsp;<strong>Playlist migration</strong></p>
      <sub>Bring existing playlists into Laya using exported metadata files—no Spotify credentials inside Laya.</sub>
    </td>
  </tr>
  <tr>
    <td width="33%" valign="top">
      <p><code>04</code> &nbsp;<strong>Audio control</strong></p>
      <sub>Tune playback with equalization, bass boost, loudness enhancement, and visualization.</sub>
    </td>
    <td width="33%" valign="top">
      <p><code>05</code> &nbsp;<strong>Listening insights</strong></p>
      <sub>Explore listening activity, artist diversity, release decades, and playlist composition.</sub>
    </td>
    <td width="33%" valign="top">
      <p><code>06</code> &nbsp;<strong>Native Android</strong></p>
      <sub>Compose UI, background media service, persistent queue state, and system media controls.</sub>
    </td>
  </tr>
</table>

<br />

---

## Features

<table>
  <tr>
    <td width="50%" valign="top">
      <h3><code>01</code> &nbsp;Offline Music Library</h3>
      <ul>
        <li>Automatic audio indexing via <strong>Android MediaStore</strong>.</li>
        <li>Browse by songs, albums, artists, and folders; instant local search.</li>
        <li>Favourites, user-created playlists, and smart collections.</li>
        <li>Album artwork, track metadata, and song bookmarks.</li>
        <li>Independent local playback without an internet connection.</li>
        <li><strong>JSON backup &amp; restore</strong> for local playlists, favourites, imported lyrics, and bookmarks.</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3><code>02</code> &nbsp;Online Music &amp; Discovery</h3>
      <ul>
        <li>Dedicated online experience, cleanly separated from the local library.</li>
        <li>Online search, discovery, artist &amp; album browsing, favourites, and listening history.</li>
        <li>On-demand resolution of authorized audio URLs and incremental HTTP streaming.</li>
        <li>Related-track discovery and autoplay powered by the existing catalogue.</li>
        <li>Stable recording identifiers, bounded in-memory caches, and signed-URL refresh handling.</li>
        <li>Zero manual IP setup, server pairing, local proxy, or external Python process.</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3><code>03</code> &nbsp;Audio &amp; Lyrics</h3>
      <ul>
        <li>Audio-session <strong>equalizer</strong>, <strong>bass boost</strong>, and <strong>loudness</strong> controls on supported hardware.</li>
        <li>Real-time audio visualization (subject to device support and required permissions).</li>
        <li>User-imported <code>TXT</code> and <code>LRC</code> lyrics support.</li>
        <li>Line-synchronized and enhanced word-timed lyrics where timing is provided.</li>
        <li>Manual lyrics timing offset and in-app lyrics search.</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3><code>04</code> &nbsp;Playlists &amp; Smart Collections</h3>
      <ul>
        <li>Create, rename, edit, and organize playlists effortlessly.</li>
        <li>Add tracks, reorder entries, and customize artwork or descriptions.</li>
        <li>Dedicated online and offline playlist management.</li>
        <li>Smart collections: <em>most replayed</em>, <em>played to the end</em>, and <em>recently played</em> mixes.</li>
        <li>Export playlists to <code>CSV</code>, <code>JSON</code>, and <code>TXT</code>.</li>
        <li>Playlist-specific analytics and import coverage tracking.</li>
      </ul>
    </td>
  </tr>
</table>

### `05` &nbsp;Playback Experience

Playback is powered by a service-owned **Media3 ExoPlayer**. Local and online tracks share the same established playback engine while preserving strict library boundaries.

| Playback Controls | System Integration |
| :--- | :--- |
| Play, pause, seek, and skip | Background media service |
| Shuffle and repeat modes | Notification media controls |
| **Play Next** and persistent queue | Lock-screen playback controls |
| Queue management and autoplay | Android `MediaSession` integration |
| Queue and recent-position restoration | Mini-player and full-screen player |

<br />

---

## Playlist Migration

> [!IMPORTANT]
> **Bring your playlists, not your streaming credentials.** Laya imports track metadata from files, identifies equivalent recordings in its own catalogue, and creates a native Laya playlist. Your original source playlist remains completely untouched.

### Supported Formats

| Format | Intended Use |
| :--- | :--- |
| <kbd>CSV</kbd> | [Exportify](https://exportify.app/) exports and generic playlist spreadsheets |
| <kbd>JSON</kbd> | Spotify account playlist exports and generic structured playlists |
| <kbd>ZIP</kbd> | Archives containing multiple supported playlist files |
| <kbd>TXT</kbd> | Plain-text song lists |

### Import in Four Steps

1. Export a Spotify playlist via [**Exportify**](https://exportify.app/) or prepare any supported playlist file.
2. Navigate to <kbd>Online</kbd> → <kbd>Library</kbd> → <kbd>Playlists</kbd> → <kbd>Add playlist</kbd> → <kbd>Import playlist</kbd> in Laya.
3. Select the file, preview its parsed tracks, and choose a playlist name.
4. Import matched recordings, then review or retry any unresolved entries as needed.

### Intelligent Recording Matching

Laya combines metadata normalization with deterministic record linkage to pinpoint specific recordings rather than relying on song titles alone.

| Matching Signal | Distribution | Weight |
| :--- | :--- | ---: |
| **Track title** | `███████░░░░░░░░░░░░░` | **35%** |
| **Credited artists** | `█████░░░░░░░░░░░░░░░` | **25%** |
| **Duration** | `████░░░░░░░░░░░░░░░░` | **20%** |
| **Album** | `██░░░░░░░░░░░░░░░░░░` | **10%** |
| **Recording version** | `█░░░░░░░░░░░░░░░░░░░` | **5%** |
| **Release-year compatibility** | `█░░░░░░░░░░░░░░░░░░░` | **5%** |

The matcher leverages **ISRC** where available, alongside **Unicode normalization**, **Jaro–Winkler similarity**, **Levenshtein distance**, **token overlap**, and **artist-set comparison**. An eligible exact ISRC match takes priority over fuzzy scoring. The highest-scoring eligible candidate meeting the automatic-match threshold of 90 is selected automatically, with stable first-result ordering for equal underlying scores; low-confidence or conflicting recordings are held for manual review instead of being silently swapped.

> [!NOTE]
> - Original playlist order and intentional duplicate entries are preserved.
> - Unresolved entries remain accessible for manual review and retry.
> - Imported metadata stays strictly separate from playable catalogue identifiers.
> - Spotify preview URLs are never used as playback sources.
> - Match scores are **heuristic rankings**, not measured accuracy probabilities.

```mermaid
%%{init: {'theme': 'neutral', 'themeVariables': {'fontFamily': 'Inter, system-ui, sans-serif', 'lineColor': '#71717A'}}}%%
flowchart LR
    classDef surface fill:#18181B,stroke:#3F3F46,color:#F4F4F5,stroke-width:1.2px
    classDef accent fill:#27272A,stroke:#A1A1AA,color:#FAFAFA,stroke-width:1.5px
    classDef review fill:#1F1F23,stroke:#71717A,color:#E4E4E7,stroke-dasharray:4 3

    A["CSV / JSON / ZIP / TXT"]:::surface --> B["Parse & Normalize"]:::surface
    B --> C["Catalogue Search"]:::surface
    C --> D{"Recording Matching"}:::accent
    D -->|"Eligible match"| E["Native Playlist"]:::accent
    D -->|"Uncertain / unavailable"| F["Review Unmatched"]:::review
    F --> E
    E --> G["Media3 Playback Engine"]:::surface
    E --> H["Playlist Insights"]:::surface
```

## Listening & playlist insights

> **See the music behind your playlists.** Explore what you collect, what you replay, and how your library changes over time.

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

The interface is designed for Android phones and tablets; device-specific behaviour requires testing. The playlist experience continues to be refined, including artwork-led library presentation and clearer visual analytics.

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
