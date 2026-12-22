<div align="center">
  <img src="app/src/main/res/drawable-nodpi/logo.png" width="112" alt="Laya app logo" />
  <h1>Laya</h1>
  <p>An Android music player for your local library and online discovery.</p>
</div>

[Download the APK](https://github.com/Srikanthmadhan/Laya/releases) · [Features](#features) · [Import playlists](#import-playlists) · [Build from source](#build-from-source)

## Install

1. Download the APK from [GitHub Releases](https://github.com/Srikanthmadhan/Laya/releases) on a device running **Android 8.0 (API 26) or later**. Version 1.3.1 requires Android 8.0 or later.
2. Open the APK and follow Android's installation prompts.
3. Open Laya and grant access to audio files to index music stored on your device. Open **Online** to search the streaming catalogue.

Android may require permission to install apps from the source you used to open the APK. Updates must use the same signing key as the installed build.

In Laya, open **Settings > About Laya > Software Update** to check public GitHub releases. The updater verifies the APK checksum, package, version and signer before opening Android's installer. Automatic checks and downloads are configurable.

## Features

- **Offline library.** Browse songs, albums, artists, and folders. Search your device library, save favourites and bookmarks, and manage playlists without an internet connection.
- **Online discovery.** Search the catalogue, browse expanded artist profiles and complete album tracklists, and find related tracks with autoplay. The published Android build connects directly to the catalogue over HTTPS. Streaming availability depends on the provider, region, and recording.
- **Recommendation interactions.** Open an album from song artwork or title, play directly with the circular button, or long-press for song actions. Home and Search return to their respective root screens with one tap.
- **Playback and queue.** Shuffle, repeat, add tracks with **Play Next**, and restore your queue and recent position. Use Android's notification and lock-screen controls during background playback.
- **Audio and lyrics.** Adjust the equalizer, bass boost, and loudness on supported devices. Import your own TXT or LRC lyrics, including line and word timing where the file provides it.
- **Resonance.** On-device metadata ranking combines qualified listening, context, favourites, playlist membership and feedback. Autoplay queues eligible tracks after manual and album/playlist entries.
- **Unified Insights, Memories and Rewind.** Explore online, offline or combined listening with daily calendars, ranking breakdowns, custom filters and shareable PNG recap artwork.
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

## Codebase Analysis: Identified Errors and UI Failures

A comprehensive analysis of the Laya codebase identified key errors, crashes, UI failures, and performance bottlenecks, along with their root causes and verified resolutions:

### 1. Build & Unit Test Errors
- **Unmocked `android.graphics.Color.colorToHSV` Exception**:
  - *Symptom:* Unit tests (`:app:testDebugUnitTest`) failed with `java.lang.RuntimeException: Method colorToHSV in android.graphics.Color not mocked` in `StabilizationRegressionTest`.
  - *Root Cause:* `PlayerArtworkSurface.kt` directly invoked static Android framework methods (`Color.colorToHSV` / `Color.HSVToColor`), which are unmocked in host JVM test environments.
  - *Fix:* Replaced framework static calls with pure Kotlin HSV conversion helpers (`colorToHsv` and `hsvToColor`). All 158 JVM unit tests pass cleanly.

### 2. Android Runtime Crashes & Lifecycle Issues
- **Cold Start Crash (Bottom Navigation NullPointerException)**:
  - *Symptom:* App crashed immediately upon launch on cold start.
  - *Root Cause:* Eager initialization of bottom tab arrays in `MainActivity` before singleton dependencies were fully initialized.
  - *Fix:* Deferred bottom navigation tab array resolution until post-singleton initialization.
- **WorkManager Download Crash (`InvalidForegroundServiceTypeException`)**:
  - *Symptom:* Track downloads crashed on Android 14+ (API 34+) when starting `DownloadWorker`.
  - *Root Cause:* Missing `android.permission.FOREGROUND_SERVICE_DATA_SYNC` permission and `android:foregroundServiceType="dataSync"` declaration on WorkManager's `SystemForegroundService` in `AndroidManifest.xml`.
  - *Fix:* Declared `dataSync` service type and permission in `AndroidManifest.xml` and supplied `FOREGROUND_SERVICE_TYPE_DATA_SYNC` on API 29+.
- **ExoPlayer Thread Affinity Exception**:
  - *Symptom:* Random background crashes during rapid playback skips or queue updates.
  - *Root Cause:* Asynchronous queue operations attempting to mutate ExoPlayer state from background thread pools instead of the application looper.
  - *Fix:* Enforced application looper serialization for all queue mutations and Media3 timeline projections.

### 3. UI / UX Failures & Layout Defects
- **Synced Lyrics Misalignment & Manual Scroll Lock**:
  - *Symptom:* Synced lyrics drifted off-center, and automatic scrolling locked into manual mode unexpectedly.
  - *Root Cause:* Unclamped scroll offsets and misinterpreting layout animation frames as user gestures.
  - *Fix:* Implemented three-phase clamped center-anchoring (`computeClampedCenterScrollDelta`) and isolated drag interactions from programmatic scrolling with a 3-second post-fling resume.
- **Online Track Context Menu & Navigation Gating**:
  - *Symptom:* Context menu (3-dot) was disabled for online tracks (`jiosaavn:`), "Go to Artist" queried local MediaStore (returning empty results), and "Toggle Favourites" failed silently.
  - *Root Cause:* `MainActivity` and `TrackMenuSheet` gated menu items exclusively on local `SongEntity` instances.
  - *Fix:* Updated `MainActivity` and `TrackMenuSheet` to support online routes (`NavRoute.OnlineCollection`) and online favourites persistence via `OnlineLibraryRepository`.
- **NowPlayingSheet Overlay Stays Open During Navigation**:
  - *Symptom:* Navigating to artist or album details from `NowPlayingSheet` left the full player overlay expanded, hiding the target screen.
  - *Fix:* Bound collection navigation callbacks to set `isNowPlayingExpanded = false`.
- **Soundstage Equalizer Canvas Distortion**:
  - *Symptom:* Visualizer canvas stretched and distorted nodes on wide aspect ratio screens.
  - *Root Cause:* Radius calculations used raw screen width instead of `min(width, height)`.
  - *Fix:* Clamped canvas radius and marker positions to minimum measured canvas dimension.
- **Recap Studio Preview Recomposition Stutter**:
  - *Symptom:* Severe frame drops during entrance animations in `RecapStudioScreen`.
  - *Root Cause:* Root-level reads of `animateIntAsState` / `animateFloatAsState` triggered full card recomposition per frame, alongside un-remembered formatters and gradients.
  - *Fix:* Isolated animated states into leaf composables and cached formatters and gradients with `remember`.
- **Tab Switching Lag (~700ms)**:
  - *Symptom:* Switching bottom navigation tabs felt sluggish.
  - *Root Cause:* 700ms crossfade duration in `LayaNavHost` combined with blocking DataStore disk writes for home source changes.
  - *Fix:* Reduced crossfade duration to 150ms/120ms and added optimistic UI state for preference toggles.
- **Unkeyed Lazy Lists & Inline Sorting**:
  - *Symptom:* Jittery scrolling on Home, Library, Detail, and Online screens.
  - *Root Cause:* Omission of explicit `key` parameters in `items(...)` and sorting arrays inline in Composable bodies.
  - *Fix:* Added explicit `key` parameters and wrapped list sorting inside `remember(...)` blocks.
- **Coil Unconfigured Image Loader & Texture Upload Spikes**:
  - *Symptom:* 6 slow bitmap upload frame spikes in `gfxinfo` when scrolling lists.
  - *Root Cause:* Fallback `logo.png` resource was in `res/drawable/` (mdpi bucket), causing 3x upscaling on high-density displays, and Coil lacked an explicit `ImageLoaderFactory`.
  - *Fix:* Configured Coil `ImageLoaderFactory` in `LayaApplication` with a 20% heap memory cache and moved `logo.png` to `res/drawable-nodpi/`.

### 4. Playback Engine & Analytics Inconsistencies
- **Shuffle & Repeat Timeline Divergence**:
  - *Symptom:* Playback order diverged from visual queue when shuffle or repeat was enabled.
  - *Root Cause:* `QueueEngine.toggleShuffle()` emitted clear/add events that were unhandled by `LayaPlaybackService`.
  - *Fix:* Reconciled Media3 timeline projections directly with `QueueEngine` state diffs.
- **False Listening Duration & Count Inflation**:
  - *Symptom:* Rapid seeks and skipped tracks inflated total listening time and play counts in Insights.
  - *Root Cause:* `PlaybackMeter` recorded transitions on raw index changes without checking playing state.
  - *Fix:* Verified `exo.isPlaying && exo.playbackState == STATE_READY` prior to committing play events.
- **Task Removal Foreground Service Leak**:
  - *Symptom:* Swiping away the app task from Recents left the foreground service running indefinitely.
  - *Fix:* Added `onTaskRemoved()` handler to checkpoint state, cancel coroutine scopes, and release the player cleanly.

### 5. Networking & Offline Storage Issues
- **Loopback Network Address Failure (`127.0.0.1` / `10.0.2.2`)**:
  - *Symptom:* Stream resolution failed on physical Wi-Fi devices.
  - *Root Cause:* Hardcoded loopback addresses in debug build configuration.
  - *Fix:* Added dynamic LAN IP resolution (`192.168.x.x`) and user-configurable HTTPS backend endpoint options in Settings.
- **Duplicate Database Rows on Track Download**:
  - *Symptom:* Downloading online tracks inserted duplicate `SongEntity` records into the local `songs` table with `genre = "Downloaded"`.
  - *Root Cause:* Lack of separation between local MediaStore index and online downloads.
  - *Fix:* Stored online downloads in a dedicated `OnlineDownloadStore` backed by `OnlineStateDao`.
- **Unsupervised Coroutine Scope Cancellation**:
  - *Symptom:* Artwork loading stopped working permanently after a single network error.
  - *Root Cause:* `ArtworkRepository` used `CoroutineScope(Dispatchers.IO)` without `SupervisorJob()`, causing child errors to cancel the parent scope.
  - *Fix:* Switched to `SupervisorJob() + Dispatchers.IO` and explicitly re-threw `CancellationException`.

## Privacy and services

Laya uses Android's audio library permission to index and play local files. Online search, streaming, and playlist matching send relevant requests to the online catalogue. The online integration uses an unofficial JioSaavn catalogue interface. Laya is independent of JioSaavn and Spotify.

Developed by [Srikanth Madhan](https://github.com/Srikanthmadhan). [Report an issue](https://github.com/Srikanthmadhan/Laya/issues).
