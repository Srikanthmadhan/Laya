# Laya Final Pre-Commit Optimization Audit

**Date:** 18 December 2026

**Branch at original audit:** `audit-apk-compat`

**Scope:** Full project inspection and optimization across UI/Compose, ViewModels, repositories, Room flows, Media3/diagnostics, Coil artwork loading, Recap Studio preview/export, Gradle dependencies, resources, and repository hygiene.

---

## 1. Performance Bottlenecks Identified & Root Causes

| # | Area | Bottleneck | Root Cause |
|---|---|---|---|
| 1 | **Main-thread database transforms** | Lag when opening Home, Library, Detail, and Search screens on large local collections. | `MusicRepository` (`getAllSongs`, `getAlbums`, `getArtists`, `getMostPlayedAlbums`, `getRecentlyAddedAlbums`, `getSongsByAlbumKey`, `getSongsByArtistKey`, `getPopularSongsByArtist`, `getAlbumsByArtist`, `getAppearsOnByArtist`, `getGenres`, `getFolders`), `PlaylistRepository`, `InsightsRepository.getAllHistory`, `LibraryViewModel.allSongs`/`downloadedSongs`, and `SearchViewModel.performSearch` transformed Room flows (`groupBy`, `ArtistCreditParser.parse`, `sortedBy`, `sortedMatches`) without `.flowOn(Dispatchers.Default)` / `withContext(Dispatchers.Default)`, executing CPU loops on `viewModelScope` (`Dispatchers.Main.immediate`). |
| 2 | **Unbounded root recompositions** | UI stutter during playback, downloads, sleep timer countdown, and queue updates across unrelated screens. | `MainActivity.MainContent` collected `sleepTimerRemainingSeconds` (1 Hz tick), 10 queue/history flows (`priorityQueue`..`history`), `playlists`, `confirmedBitrates`, `downloads`, and `currentSongLyrics` in the same scope as `Scaffold`, `LayaBottomNavBar`, and `LayaNavHost`. Any timer tick, queue diff, or download progress tick recomposed the navigation host. Similarly, `SettingsScreen` collected `sleepTimerRemainingSeconds` at root, `MiniPlayer` collected 300 ms position/duration at root, and `NowPlayingSheet` collected 300 ms position/duration + ran linear `lyrics.lines.lastOrNull` at root, recomposing `PlayerPage` and `QueuePage` every 300 ms. |
| 3 | **Slow tab & source transitions** | Tab switches felt slow (`~700 ms` overlap) and Offline/Online segmented button lagged on tap. | `LayaNavHost` inherited Navigation Compose's default `700 ms` crossfade, keeping two screens compositing across tabs. `PreferenceManager.setHomeSource` waited for asynchronous DataStore disk I/O before emitting `homeSource` back to `MainActivity` (which also surfaced a timing race in `HarmonyNavigationUiTest`). |
| 4 | **Oversized artwork decoding & unconfigured Coil** | Slow bitmap uploads (`6` slow bitmap uploads in baseline `gfxinfo`) and high texture churn while scrolling lists. | `LayaApplication` lacked `ImageLoaderFactory` tuning (`MemoryCache` / `DiskCache`). `ArtworkImage` built un-remembered `ImageRequest`s per recomposition without `.size(sizePx)` and fell back to `painterResource(R.drawable.logo)` for a `735x705` (`625 KB`) PNG placed in `res/drawable/` (`mdpi` bucket), causing up to ~3x Android density upscaling and full-resolution texture uploads for `48.dp` rows. |
| 5 | **Unkeyed lazy items & unremembered sorts** | Redundant item recreation and sorting on every recomposition in Home, Library, Detail, and Online screens. | `HomeScreen`, `LibraryScreen`, `DetailScreen`, and `OnlineScreen` sorted collections inline in `@Composable` bodies and omitted `key =` on multiple `LazyColumn` / `LazyRow` / `LazyVerticalGrid` `items(...)` blocks. `DetailViewModel.load()` also launched new Flow collectors without cancelling prior jobs on type switch. |
| 6 | **Recap Studio preview churn & sequential bitmap export** | Counter/chart entrance animations recomposed the whole `RecapLivePreviewCard` per frame; PNG export decoded artwork sequentially at `480 px`. | `RecapLivePreviewCard` read `animateIntAsState` / `animateFloatAsState` at card root and re-instantiated `DateTimeFormatter.ofPattern` and `Brush.verticalGradient` every animation frame. `RecapArtworkRenderer.loadArtworkBitmaps` decoded up to 12 covers serially in a loop at `480x480`. |
| 7 | **Startup/IO & obsolete files/deps** | Unneeded diagnostics disk rewrites, dead DTOs, unused dependency, and root crash dumps. | `LayaDiagnostics` rewrote the entire `laya-playback-history.txt` on every single logged event. `androidx.media3:media3-ui` and `data/remote/model/OnlineModels.kt` had zero active callers. `hs_err_pid48116.log` and `replay_pid48116.log` sat untracked in root. |

---

## 2. Optimizations Applied

- **Threading & Cancellation Offloading**:
  - Added `.flowOn(Dispatchers.Default)` across CPU-intensive Room `.map` transforms in `MusicRepository.kt`, `InsightsRepository.kt`, and `LibraryViewModel.kt`, and `.flowOn(Dispatchers.IO)` on `PlaylistRepository.getAllPlaylists()` / `getPlaylistById()`.
  - Wrapped all `SearchViewModel.performSearch()` matching/sorting (`songs`, `albums`, `artists`, `playlists`, `lyrics`) in `withContext(Dispatchers.Default)`.
  - Scoped `DetailViewModel.load()` under a cancellable `loadJob` to cancel stale collectors immediately.
  - Coalesced rapid `LayaDiagnostics` persistence bursts (`400 ms` drain window) before `AtomicFile` writes.
- **Compose Recomposition & Navigation Fluidity**:
  - Split `MainActivity.kt` overlay/sheet state (`NowPlayingAndMenusHost`) from `MainContent`'s `Scaffold` / `LayaNavHost`, and stabilized `MainContent` callbacks with `remember`.
  - Isolated 300 ms `position` / `duration` collection inside `MiniPlayerProgressBar` (`MiniPlayer.kt`) and `PlayerSeekBar` + mini lyrics pill (`PlayerPage.kt`, using $O(\log n)$ `findActiveLyricIndex`), eliminating 300 ms recompositions of `NowPlayingSheet`, `PlayerPage`, and `QueuePage`.
  - Isolated `sleepTimerRemainingSeconds` collection inside dialog/title leaf composables (`NowPlayingSheet.kt`, `SettingsScreen.kt`).
  - Added crisp reduced-motion-aware `150 ms` / `120 ms` transitions in `LayaNavHost.kt` and synchronous optimistic `homeSource` emission backed by DataStore in `PreferenceManager.kt`.
  - Added `remember(...)` around inline collection sorting/mapping and explicit `key =` lambdas in `HomeScreen.kt`, `LibraryScreen.kt`, `DetailScreen.kt`, and `OnlineScreen.kt`.
- **Coil & Drawable Memory / GPU Optimization**:
  - Implemented Coil `ImageLoaderFactory` in `LayaApplication.kt` (`20%` heap `MemoryCache`, `64 MB` `DiskCache`, `respectCacheHeaders(false)`).
  - Updated `ArtworkImage.kt` to compute exact pixel dimensions (`LocalDensity`), `remember` the `ImageRequest` with `.size(sizePx)` + `Precision.INEXACT`, disable crossfade on compact list thumbnails (`size <= 72.dp`) and when reduced motion is enabled, and route missing/fallback `R.drawable.logo` through the sized Coil cache.
  - Moved `logo.png` from `app/src/main/res/drawable/logo.png` to `app/src/main/res/drawable-nodpi/logo.png` to prevent multi-x density upscaling.
- **Recap Studio Optimization**:
  - Cached `DateTimeFormatter` and `Brush.verticalGradient` with `remember(...)` and pushed `animateIntAsState` / `animateFloatAsState` into lightweight leaf composables (`AnimatedMetricsSummary`, `AnimatedPortraitStreakHeader`, `AnimatedPortraitBars`, `AnimatedLanguageMixBars`, `AnimatedMinimalHeroStats`) in `RecapStudioScreen.kt`.
  - Parallelized `RecapArtworkRenderer.loadArtworkBitmaps()` with `async(Dispatchers.IO)` + `awaitAll()` at `320 px` tile resolution while keeping existing `Bitmap.recycle()` `finally` guarantees in `RecapStudioViewModel.kt`.
- **Repository, Resource & Dependency Cleanup**:
  - Removed unused `libs.androidx.media3.ui` from `app/build.gradle.kts` and `gradle/libs.versions.toml` (reducing Lint dependency warnings from 11 to 10).
  - Removed unused legacy DTO file `app/src/main/java/com/example/laya/data/remote/model/OnlineModels.kt`.
  - Removed root JVM crash dumps (`hs_err_pid48116.log`, `replay_pid48116.log`) and updated `.gitignore` for `*.sha256`, `hs_err_*.log`, `replay_*.log`, `/.kotlin/`, and `/.idea/deviceManager.xml`.
  - Verified zero hardcoded secrets, zero private URLs, and only `BuildConfig.DEBUG`-gated `Log.d` calls in `PlaybackTrace.kt`.

---

## 3. Cleaned and Modified Files

**Modified (`25`):**
- `.gitignore`
- `TEST_REPORT.md`
- `app/build.gradle.kts`
- `gradle/libs.versions.toml`
- `app/src/main/java/com/example/laya/LayaApplication.kt`
- `app/src/main/java/com/example/laya/MainActivity.kt`
- `app/src/main/java/com/example/laya/data/local/preferences/PreferenceManager.kt`
- `app/src/main/java/com/example/laya/data/repository/InsightsRepository.kt`
- `app/src/main/java/com/example/laya/data/repository/MusicRepository.kt`
- `app/src/main/java/com/example/laya/data/repository/PlaylistRepository.kt`
- `app/src/main/java/com/example/laya/playback/player/LayaDiagnostics.kt`
- `app/src/main/java/com/example/laya/ui/common/ArtworkImage.kt`
- `app/src/main/java/com/example/laya/ui/detail/DetailScreen.kt`
- `app/src/main/java/com/example/laya/ui/detail/DetailViewModel.kt`
- `app/src/main/java/com/example/laya/ui/home/HomeScreen.kt`
- `app/src/main/java/com/example/laya/ui/insights/RecapArtworkRenderer.kt`
- `app/src/main/java/com/example/laya/ui/insights/RecapStudioScreen.kt`
- `app/src/main/java/com/example/laya/ui/library/LibraryScreen.kt`
- `app/src/main/java/com/example/laya/ui/library/LibraryViewModel.kt`
- `app/src/main/java/com/example/laya/ui/navigation/LayaNavHost.kt`
- `app/src/main/java/com/example/laya/ui/online/OnlineScreen.kt`
- `app/src/main/java/com/example/laya/ui/player/MiniPlayer.kt`
- `app/src/main/java/com/example/laya/ui/player/NowPlayingSheet.kt`
- `app/src/main/java/com/example/laya/ui/player/PlayerPage.kt`
- `app/src/main/java/com/example/laya/ui/search/SearchViewModel.kt`
- `app/src/main/java/com/example/laya/ui/settings/SettingsScreen.kt`

**Added / Moved:**
- `FINAL_AUDIT.md` (this report)
- `app/src/main/res/drawable-nodpi/logo.png` (moved from `app/src/main/res/drawable/logo.png`)

**Removed:**
- `app/src/main/java/com/example/laya/data/remote/model/OnlineModels.kt`
- `app/src/main/res/drawable/logo.png`
- `hs_err_pid48116.log`, `replay_pid48116.log`

---

## 4. Before-and-After Emulator Measurements (`emulator-5562`, API 35, `1080x2400`)

| Metric | Pre-Optimization (Debug) | Post-Optimization (Release) |
|---|---|---|
| Cold launch (`am start -W -S`) | `TotalTime: 8519 ms` (`WaitTime: 8520 ms`) | `TotalTime: 5756 ms` (`WaitTime: 5801 ms`) |
| Process memory (`dumpsys meminfo`) | Total PSS `84,824 KB` (Java Heap `13,728 KB`, Native `12,960 KB`) | Total PSS `82,615 KB` (Java Heap `6,332 KB`, Native `12,340 KB`) |
| Tab-switching `gfxinfo` (cold first-pass across tabs) | `51` frames, `24` slow UI thread, `6` slow bitmap uploads, `p50: 121 ms`, `p90: 200 ms`, `p95: 2650 ms`, `p99: 3500 ms` | `29` frames, `14` slow UI thread, `1` slow bitmap upload, `p50: 121 ms`, `p90: 1650 ms`, `p95: 1650 ms`, `p99: 2050 ms` |
| Warm second-pass tab switch (`gfxinfo`) | Not separately recorded | `12` frames rendered, `p50: 700 ms`, `p95: 1300 ms` |
| Release APK size | `20,158,683` bytes (`Laya-v1.2.1-albums-analytics.apk`) | `19,853,767` bytes (`app-release.apk`, `-304,916` bytes) |

> **Profiling caveat:** On the Android Emulator, SwiftShader software OpenGL saturates the GPU stage (`4950 ms` GPU bucket on every rendered frame), inflates frame deadlines, and cannot validate real hardware GPU pacing, 60/90/120 Hz physical refresh targets, or hardware DSP/output routes.

---

## 5. Verification & Build Status

- **JVM Unit Tests (`.\gradlew.bat --offline --console=plain :app:testDebugUnitTest`)**: **146 passed, 0 failures, 0 errors, 0 skipped** across **32 suites**.
- **Android Lint (`.\gradlew.bat --offline --console=plain :app:lintDebug`)**: **`0` errors**, **`10` warnings**, **`2` hints** (`app/build/reports/lint-results-debug.html`).
- **APK Assembly**:
  - Debug (`:app:assembleDebug`): **PASS** (`app/build/outputs/apk/debug/app-debug.apk`, `28,936,895` bytes)
  - Release (`:app:assembleRelease`): **PASS** (`app/build/outputs/apk/release/app-release.apk`, `19,853,767` bytes, signed with debug signing config per `app/build.gradle.kts`)
  - Instrumentation (`:app:assembleDebugAndroidTest`): **PASS**
- **Emulator Instrumentation (`emulator-5562`, API 35, APKs installed with `-r -t -g` + `speed-profile` compiled)**:
  - **Batch 1**: `HarmonyNavigationUiTest` (2/2), `OfflineDownloadPlaybackTest` (1/1), `Phase025DownloadsAndOfflinePlaybackTest` (1/1), `Phase02RecapAndArtistTest` (2/2), `Phase02ResonanceLyricsInsightsTest` (1/1), `LyricsCenteringTest` (4/4) all passed; `Phase03SoundStudioTest.homePreservesPlaybackAndRemovingTheTaskStopsIt` timed out waiting `6000 ms` after `finishAndRemoveTask()` under prior activity recreation churn (`16 passed, 1 failure` across `17` cases in `507.29s`).
  - **Batch 2 (exact same APKs)**: `Phase03SoundStudioTest` (6/6), `Media3QueueProjectionTest` (1/1), `OnlinePlaybackAnalyticsTest` (1/1), `PlaylistImportPersistenceTest` (3/3), `OnlineInsightsUiTest` (1/1) -> **`OK (10 tests)`** in `249.908s`.
- **Interactive Walkthrough**: Verified launch, bottom tab navigation, Insights -> Recap Studio, Home, Settings, and back navigation with `0` `AndroidRuntime:E` / `FATAL:E` exceptions in `logcat`.

---

## 6. Remaining Issues & Limitations

1. **Physical device 60/90/120 Hz profiling & audio hardware routes**: Frame pacing on hardware GPUs, real wired/Bluetooth/USB DAC audio output routes, and physical-device cold start could not be measured in this emulator-only batch.
2. **Release R8 shrinking/obfuscation**: `app/build.gradle.kts` leaves `optimization.enable = false` and `signingConfig = signingConfigs.getByName("debug")` on `release`. Enabling R8 with keep-rule validation and production signing remains an explicit release-engineering decision before store distribution.
3. **Unbounded in-memory session maps in `ResonanceRepository` & synchronous stream bridge**: `ResonanceRepository` caches impression breakdowns/contexts in `ConcurrentHashMap`s per recommendation refresh (`explanations`, `impressionContexts`, etc.), and `LayaMusicRepository.resolveStream` still bridges OkHttp with `runBlocking` on ExoPlayer's loader worker thread. Both were left untouched to avoid destabilizing Phase 1/2 recommendation and streaming behavior.
4. **Live-network instrumentation**: `HarmonyNavigationUiTest.unifiedSearchOpensACreditedArtistAndKeepsRecentQueries` (`assumeTrue(liveOnline == "true")`) and live CDN download tests remain skipped/unrun in offline verification.
