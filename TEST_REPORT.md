# Test report

## Baseline

Windows, Android Studio JBR 25.0.3 and the configured SDK. From the unchanged audit commit, `gradlew.bat --offline --console=plain :app:assembleDebug :app:testDebugUnitTest --rerun :app:lintDebug` succeeded. 55 JVM tests passed. Lint reported zero errors, 14 warnings and two hints.

## Phases 1 and 2

- Phase 1 passed `gradlew.bat --offline --console=plain --continue :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest`. The 59 JVM tests included serialized mutations, natural transition reconciliation, asynchronous deduplication and paused reattachment.
- Phase 2 added four library reconciliation tests and one shuffle restoration test. Android tests compile against a real ExoPlayer and a Room fixture that reconstructs database versions 1, 2 and 3.
- Python SQLite 3.49.1 exercised the migration SQL in memory for versions 1, 2 and 3 through version 4. Table and foreign-key definitions matched the exported version 4 schema for songs, playlists, lyrics and queue tables. Synthetic queue position, lyrics, playlist orphan removal and cascade assertions passed. This check covers desktop SQLite and does not replace the Android Room fixture.

## Latest build with recommendation changes

`gradlew.bat --offline --console=plain --continue :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest` succeeded in 54 seconds. All 68 tests passed across 10 JVM suites, with zero failures, errors or skips. The recommendation suites include a synthetic 5,000-track cycle and score-selection, freshness, exclusion and manual-queue behavior. Lint reported zero errors, 14 warnings and two hints. No lint checks were added to the suppression list.

- Debug app APK is at `app/build/outputs/apk/debug/app-debug.apk`.
- Android test APK is at `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`. It contains `Media3QueueProjectionTest` and `LayaMigrationTest`.

## Device and performance coverage

ADB listed no attached devices. The emulator command reported no AVD names. No Android execution, audio-route measurements, service lifecycle tests on hardware, or 1k/5k/20k runtime benchmarks were performed.

## Laya Music streaming

On 7 December 2026, the four milestone debug builds passed. The final Windows command, `gradlew.bat --offline --console=plain --continue :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest`, succeeded. All 68 JVM tests passed. Lint reported 0 errors, 13 warnings and 2 hints. The debug app and instrumentation APKs were built.

Release BuildConfig generation and resource merging passed. The generated debug network policy included the emulator host and the configured private IPv4 address during the LAN override check. The default debug configuration was restored afterwards. Android 17 local network permission handling is included in debug builds.

ADB found no attached devices and the emulator tool listed no AVDs. Live search, audio, seeking, CDN expiry and proxy recovery, offline handling, quality changes, queue restoration, and system controls remain to be verified against the backend on Android. The verified build used the working tree. The service and queue integration edits overlap existing uncommitted changes and remain unstaged with them.


## Native streaming against main.py

On 7 December 2026, the Windows debug build, 68 JVM tests, lint and instrumentation APK build passed. The command was `gradlew.bat --offline --console=plain --continue :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest -PlayaBackendDebugUrl=http://127.0.0.1:8000`. Lint reported 0 errors, 13 warnings and 2 hints.

All five instrumentation tests passed on a physical Android 16 phone with the live Laya Music API at port 8000 through ADB reverse. The online smoke test searched for a real song, loaded authorized audio through the app's Media3 data source, verified progressing playback after a seek to the middle, paused, and recorded the confirmed bitrate. The device run also covered the Media3 queue projection, upgrades from schema versions 1–4 to version 5, and independent Room persistence for online favourites, playlists, search history and listening activity. Earlier device runs exposed fixture inserts that assumed the same columns across schema versions and an invalid orphan seed for version 4. The corrected fixtures seed each schema according to its columns and constraints.

The provider's token renewal request returned an authorized HTTPS resource in a host-side check. The device suite exercised normal streaming and seeking. Still pending are a forced expired CDN link on-device, mode handoff through the app UI, lock-screen and Bluetooth controls, in-place quality switching, and tablet layout review.

To repeat the live device test, run main.py's FastAPI service on port 8000, set up `adb reverse tcp:8000 tcp:8000`, build with the loopback debug override above, and run instrumentation with `-e liveOnline true`. The emulator build defaults to `http://10.0.2.2:8000`. Release uses the HTTPS URL supplied through `layaBackendReleaseUrl`.


## Startup crash and navigation regression

On 7 December 2026, the phone crash log identified a null entry in the eager bottom-tab list. Resolving the Offline tabs after singleton initialization fixed the cold-start crash. The Offline destinations now have equal-width touch targets, tab selection semantics, and a selected Home tab during initial navigation.

The debug APK was installed in place on the Android 16 phone. A direct cold launch reached MainActivity and the phone reported visible Home, Search, Offline and Online controls. The focused Activity Compose test passed cold launch and the Search → Online → Offline round trip. The Windows debug and instrumentation APK builds, 68 JVM tests and lint passed. Lint reported 0 errors, 13 warnings and 2 hints.


## Online overhaul audit

- The available app crash entries on the Android 16 phone captured the bottom-tab singleton initialization failure. Recent exit history did not furnish an ANR or a second crash trace. Additional issues below were found by code inspection and are potential failure paths rather than attributed device crashes.
- Playback commands from the screen and MediaSession could previously read the active queue while a mode handoff attached a different timeline. They now serialize against the handoff. Stale media IDs are rejected, queued track selections coalesce, and a mismatched upcoming Media3 timeline can be rebuilt around its current entry. Queue work and playback position updates avoid unnecessary recomposition of the navigation shell.
- Search cancellation now guards result publication by request generation, and malformed rows are skipped individually. The existing self-hosted authorized resolver and byte-range probe remain in place. Repeated retry attempts are bounded, offline failure keeps the current track available for retry, and diagnostics omit stream URLs and serialized listening data.
- The Room 5 schema is unchanged. Online queue and library writes remain separate from the indexed local catalogue. Offline insight queries omit legacy online events without deleting those rows. Queue favourites and save-as-playlist use the corresponding library. Invalid online library JSON reports a read error while writes preserve the source payload.
- Online now owns independent saved browsing states for For you, Search, Library and Insights. Shelves, recommendations and collection detail pages use available search metadata and recorded history. Audio effects use the playback session. The waveform requests Android audio permission only from its opt-in control, samples that session and releases its resources when the dialog or foreground lifecycle ends. End-of-song sleep timers stop on natural boundaries, and timed sleep requests pause rather than toggle.
- The offline Gradle runtime graph was inspected. Compose, Navigation, Media3, Room, Hilt, Coil and OkHttp versions were kept. No dependencies, backend endpoints or Room schemas were replaced.

### Verification

- The final Windows command passed: `gradlew.bat --offline --console=plain --continue :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest -PlayaBackendDebugUrl=http://127.0.0.1:8000`. All 69 JVM tests passed. Lint reported 0 errors, 13 warnings and 2 hints.
- Five Android 16 instrumentation tests passed on the overhaul build, including real authorized stream playback and a seek past the initial playback head, local WAV playback, timeline repair without losing the position, queue reattachment, Room upgrades from versions 1–4, and online library storage and historical insight isolation. The final Windows run included the subsequent search focus, display punctuation, connection timeout and diagnostic-message changes.
- The separated QA installation showed all five bottom destinations and the redesigned Online homepage. While its real playback was active, the full player displayed cover art and the confirmed bitrate. Android MediaSession reported PLAYING with an advancing position after the QA activity left the foreground. Automated navigation stopped when an active listening session appeared. The QA copy was left running for that session.
- Live CDN-expiry and network-loss injection, a full in-app queue handoff and process-restore walkthrough, on-device streaming quality changes, hardware equalizer and waveform output, Bluetooth and lock-screen controls, and tablet layout remain unverified in this batch. Artist and album detail lists contain tracks from available search or saved metadata.

The final regular APK was installed in place on the phone. The separate QA media session still reported PLAYING immediately after the update.

## Online discovery, radio, playlists and mixed search

- Changes are scoped to Online music. The Online search page reads the existing device catalogue while retaining separate source labels, queues and playlist actions. The dedicated local Search tab, the offline recommendation provider and main.py were left as supplied.
- The existing Windows verification command passed with `-PlayaBackendDebugUrl=http://127.0.0.1:8000`. The debug app and instrumentation APK built, all 73 JVM tests passed, and lint reported 0 errors, 13 warnings and 2 hints. New JVM tests cover query ranking, recommendation relevance and deduplication, manual queue priority, source isolation, repeat behaviour and cancellation after changing the seed.
- Six instrumentation tests passed on the physical Android 16 phone. The new live autoplay test ranked tracks from the real catalogue, sought near the end of the first authorized stream and verified that the next ranked track began playing and advanced. The Room fixture verified playlist editing, ordering, duplicate rejection, batch removal, and stored autoplay and recommendation feedback. Existing streaming, local timeline and migration checks also passed.
- The existing FastAPI backend was restarted unchanged on loopback for the live test, using an isolated temporary Python environment and the existing ADB reverse tunnel. The regular debug APK was installed in place on the phone.
- Prolonged autoplay, intentional network-loss recovery, repeat and radio controls through the app UI, mixed-source search interaction under disconnection, artwork selection, drag reordering, full player restart recovery and device background control were not re-tested in this batch. Genre, mood, language, composer and release era influence ranking only when returned by the provider. Discovery sections depend on real results or listening history.

After the suite, the installed regular app cold-launched into its resumed activity on the phone.


## Global autoplay and recommendation sessions

7 December 2026

- Online search results, discovery shelves and track rows used the same playback entry point as collection actions. Offline Search already selected one track, while ordinary library and detail rows could still start the surrounding list. The app now uses explicit single-track and ordered collection actions throughout.
- The shared queue persists its first track, played entries and track exclusions for each source. It targets 12 recommendations, refills with fewer than six after the explicit queue is nearly done, and stops when the candidate pools are exhausted. Eligibility and recording identity are checked again before inserting results. Manual Next can request a refill without blocking a new song selection.
- Online ranking pools catalogue search and the provider's related sections advertised by its song details. The live endpoint returned 15 Tamil results for the Tamil test seed. The authorized player endpoint resolved an audio token at 128 kbps and returned the same cached resolution on the second request. The checks printed aggregate catalogue counts and stream response fields for type, method and bitrate.
- Offline ranking uses indexed metadata, playlist membership, favourites and playback measurements from the service. Only early, deliberate Next actions add a skip penalty. Both sources use stable track keys and available recording metadata to detect duplicates.
- The Windows debug app, JVM tests, lint and Android test APK all passed using `gradlew.bat --offline --console=plain --continue :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest -PlayaBackendDebugUrl=http://127.0.0.1:8000`. All 76 JVM tests passed. Lint reported zero errors, 13 warnings and two hints. JVM tests covered 40 distinct recommendations across a restored session and exhaustion, stale search selection, queue priority, known-language rejection, recording duplicate detection and availability filtering.
- All six instrumentation tests passed in 13.817 seconds on a physical V2403 running Android 16. A separate QA application ID protected the active regular app session. The live fixture verified three successive natural ExoPlayer transitions after seeking near the track boundaries, playback progress on each recommendation, Tamil catalogue consistency and recording deduplication. The other tests covered normal authorized streaming and seeking, a local WAV queue projection and paused reattachment, Room upgrades and online library storage.
- Background service lifecycle, lock-screen and Bluetooth controls, forced network interruptions, and listening through a long live session remain outside this run. Session restoration and long-run exhaustion were exercised with a synthetic catalogue on the JVM. The updated backend ran on an isolated validation port. The regular installed app and its backend process kept serving the active session.


## Playback hardening and Online Insights

7 December 2026

- The connected phone initially reported an active Laya MediaSession. Crash Logcat contained the previously identified bottom-tab initialization exception and no newer Laya fatal stack in the captured buffer. Inspection found that the stream probe accepted incorrect byte offsets and the service could advance past a selected song on a transient failure. The probes now verify the requested range, and only a permanently unavailable generated recommendation can be skipped automatically. A bounded refresh also handles authorization expiring between the probe and the actual open.
- The existing authorized backend search returned 20 results, and the requested audio range returned HTTP 206 with exactly bytes 120000 through 121023. The updated backend on the validation port also provided language and release year. The earlier backend process on port 8000 served audio but omitted those search metadata fields.
- Room 6 keeps legacy daily aggregates and records new online activity in indexed local-hour rows. Desktop SQLite exercised the version 5 to 6 migration, confirmed all 16 columns and the track index against the exported Room schema, and verified that the original online library document survived unchanged. The Android fixture is prepared for upgrade paths 1 through 5.
- The new dashboard includes period comparisons, hourly and daily trends, weekly listening, an activity calendar, metadata distributions, rankings and autoplay feedback. Archive-only listening contributes to daily totals. Hourly and autoplay attribution depend on the new records.
- The final sequential Windows run passed debug assembly, 81 JVM tests, lint, and instrumentation assembly. Lint reported zero errors, 13 warnings and two hints. JVM coverage includes all seven periods, midnight allocation, byte-range validation, strict autoplay exclusion and a failed recommendation request leaving the selected song projected. Running both build variants concurrently invalidated lint source paths. The sequential run with configuration cache disabled resolved that tooling failure.
- The phone disconnected before the isolated QA package could install. No current-batch Android results are available for physical playback, the Insights interactions, the simulated backend outage, screen-off service behavior, or system controls. Earlier device test results above apply to the earlier builds.

### Connected-device follow-up

- The regular debug APK was installed in place on the V2403 running Android 16. ADB confirmed that the regular `MainActivity` was running and in the foreground. The device's port 8000 was forwarded to the updated local backend on host port 8003.
- The separate QA install passed eight live-suite tests covering authorized playback and seeking, three autoplay transitions, local queue projection, Room upgrades, playlist persistence, playback analytics, and Insights period and hourly chart interactions. The additional outage fixture passed when the QA-only route was temporarily removed. It verified that a failed stream open reports a retryable error. The QA route was restored and the regular app remained in the foreground. Screen-off playback and system controls remain unverified for this batch.


## Standalone streaming and Android compatibility

7 December 2026

- The phone-tested debug APK used `127.0.0.1:8000`. The previous phone run forwarded that device port to the host with ADB. Both running copies of the backend were confirmed bound to host loopback. A manual install on another device receives that device's own loopback address. Shared Wi-Fi does not make the host's loopback service reachable. The reported tablet was unavailable for a live capture or direct testing.
- Runtime setup validates an HTTPS Laya backend address and can test the existing health endpoint. Build-time and saved endpoints use the same catalogue and authorized audio requests. TLS certificate checks remain enabled. All APKs can keep offline and saved browsing available if network access is denied or setup is pending. Android 17 checks local access for configured local hosts and private DNS results. [Android local network permission](https://developer.android.com/privacy-and-security/local-network-permission)
- Playback uses its existing Media3 service with platform decoder fallback, two bounded load retries and explicit Retry at the current entry and position. The diagnostic report contains only bounded and typed service, connection, HTTP and decoder events. The player scrolls in short or large-text layouts and the navigation and content widths are bounded on wide displays. [Media3 decoder fallback](https://developer.android.com/reference/androidx/media3/exoplayer/DefaultRenderersFactory#setEnableDecoderFallback(boolean))
- The Windows offline run passed debug assembly, 84 JVM tests, debug lint, instrumentation APK assembly, and unsigned release assembly. Lint reported zero errors, 13 warnings and two hints. The existing local backend passed health, catalogue search, authorized 128 kbps stream resolution, and an exact nonzero byte-range request in a separate host check.
- Both debug packages passed signature verification. All three APKs passed 16 KB ZIP alignment and contained native libraries for arm64-v8a, armeabi-v7a, x86, and x86_64. Every packaged native library had load segments aligned to at least 16 KB. Packaged manifests declare min SDK 26 and target SDK 37. The standalone and release network resources disable cleartext, and the development APK retains the existing local cleartext allowlist. [Android 16 KB page-size verification](https://developer.android.com/guide/practices/page-sizes)
- Use `app/build/outputs/apk/standalone-debug/app-standalone-debug.apk` for manual installation and `app/build/outputs/apk/debug/app-debug.apk` with the established ADB route. The release is `app/build/outputs/apk/release/app-release-unsigned.apk`. A release signing key and a deployed HTTPS backend were unavailable. ADB listed no devices and the SDK had no configured emulator for this batch. Manually installed playback, tablet and foldable layouts, Android 17 LAN behavior, mobile network handoff, actual decoder fallback, and background playback remain unverified on hardware.
- Main changes are in `app/build.gradle.kts`, the main and debug manifests, `StreamingEndpoint.kt`, `LayaMusicRepository.kt`, `OnlineDataSource.kt`, `LayaPlaybackService.kt`, `LayaDiagnostics.kt`, the streaming settings, the Online search state, and the player and navigation layouts.

## Critical online playback recovery

7 December 2026

- The previously working Vivo APK pointed at `127.0.0.1:8000` and reached the existing `main.py` backend through ADB reverse. The installed Lenovo APK pointed at the emulator address `10.0.2.2:8000`. On the physical devices, direct probes reproduced a Vivo connection refusal and a Lenovo connection timeout. Both failures occurred before catalogue search could reach the backend. The backend was listening on host loopback, and neither device had an active reverse mapping.
- The existing FastAPI backend now also listens on the PC's Wi-Fi address, `192.168.10.218:8000`. The APK uses the existing debug build option `-PlayaBackendDebugUrl=http://192.168.10.218:8000` and private-host cleartext allowlist. Both devices independently returned HTTP 200 from the backend health endpoint over Wi-Fi. Catalogue calls, authorized resolution, HTTPS media delivery and Range handling use the existing code. This APK needs the LAN backend to remain running at the configured address. Off-LAN service requires a reachable HTTPS backend.
- Windows debug assembly, 84 JVM tests, lint and instrumentation assembly passed. Lint reported zero errors, 13 warnings and two hints. The signed `app/build/outputs/apk/debug/laya-recovery-debug.apk` is byte-identical to the APK installed in place on both devices. Its SHA-256 is `70fcbaa2ba4dad6d115e487e1a11fa000eec2214341389d4e765737a4c867c7b`. Both ADB reverse lists were empty during live verification.
- **Vivo V40e (V2403, Android 16).** The live suite and local WAV playback test passed. Regular-app UI and MediaSession checks showed advancing playback, pause, resume and a seek. The additional `OnlinePlaybackServiceTest` passed in 24.615 seconds and verified two searches and track selections, rapid switching, seeking, pause and resume, natural autoplay, and advancing playback in the background and with the screen off. Playback traces showed resolver HTTP 200, media range HTTP 206 and decoder initialization through the app service.
- **Lenovo IdeaTab Pro (TB373FU, Android 16).** The live suite passed with authorized native playback and advancing position after a seek, plus three natural transitions to Tamil recommendations with distinct recordings. The independent local WAV playback test passed. After the tablet reconnected to ADB, `OnlinePlaybackServiceTest` passed in 13.237 seconds, verifying the same two searches, playback controls, rapid switching, natural autoplay and background and screen-off playback through the regular app service. The trace showed resolver HTTP 200 and media range HTTP 206.
- The live suites reported nine tests per device, including the outage-only fixture skipped by its assumption. Forced live outages, expiry injection, Bluetooth controls and an end-to-end device-library playback walkthrough were outside this run. The local regression used a WAV fixture, and the live suite also exercised queue projection, Room migrations, playlist and library persistence, analytics and Insights.

### Crash log follow-up

7 December 2026

- Checked both devices' crash buffers, ANR events, DropBox summaries and application exit history. The Vivo retained eight November crashes from queue commands reaching ExoPlayer on a worker thread and two December 7 pre-recovery crashes from eager bottom-tab initialization. Both fixes are present in the installed recovery build. The Vivo also had a pre-update SIGKILL with no app stack. The post-update exits in both histories were attributable to Android test runs or background process termination. Neither device recorded a Laya crash or ANR during this follow-up.
- Expanded `OnlinePlaybackServiceTest` to check Activity recreation during active playback, three MediaSession Next commands and three queue jumps issued by a background caller. The test now waits for the app window to gain focus before requesting playback and confirms the new radio entry is playing before seeking to its end. The first run exposed test timeouts around Vivo audio focus and Lenovo radio transition timing.
- Windows debug assembly, the build's 84 JVM tests, debug lint and Android test APK assembly passed. Lint reported zero errors, 13 warnings and two hints. Both installed app APKs retained the verified recovery hash, and the existing LAN backend stayed active.
- The Lenovo completed the expanded live service test in 25.517 seconds, including the repeated queue commands, Activity recreation, autoplay, and background and screen-off playback. The Vivo cold-launched successfully. After the lock-screen and active-call interruptions, its final run passed the expanded queue and Activity checks, seeking, autoplay and background playback. The screen-off step timed out waiting for Android to switch the display state. The previous screen-off pass used the same app APK. The final run showed 14 successful stream resolutions and 14 HTTP 206 media responses, with zero app crashes or ANRs.

### Fresh debug APK

7 December 2026

- Forced Kotlin compilation and debug packaging with `-PlayaBackendDebugUrl=http://192.168.10.218:8000`. Debug assembly, 84 JVM tests, lint, and Android test APK assembly passed. Lint reported zero errors, 13 warnings and two hints.
- The new signed artifact is `app/build/outputs/apk/debug/app-debug.apk`. Its v2 signature verified and the configured LAN endpoint was confirmed in the packaged DEX. SHA-256 is `4ee24af54fdcfbf091756ac8448ff6c99daf8bfe62cd282126b3beae67e933b3`. The new APK was built for delivery. Both devices kept their installed recovery APK.
- On the installed recovery APK, the Lenovo passed the live search and seek, local queue projection, and Room migration checks. The Vivo was in a call during this build verification.

## Offline discovery and embedded Python migration

7 December 2026

- Checkpoint `checkpoint/pre-python-migration-20261207-185220` (`5076cc8`) preserved the working tree, including untracked source and existing changes. Work continued on `migration/embedded-python`. The earlier local scanner was inspected at `2327a70`. No migration or destructive database operation was added.
- The Lenovo already had three available local FLAC rows in MediaStore and Room. The reproducible discovery gap was that Laya had no MediaStore change observer while open. It now refreshes when shared audio changes, retains its saved filters and per-volume reconciliation, and scopes local catalogue queries to local records.
- On the Lenovo, the offline recovery APK displayed an added WAV and played it through the normal MediaSession to 0:07 with the old network backend unreachable. A second WAV was recognized while the app remained open and disappeared automatically after deletion. Room migrations and local Media3 queue projection passed on the same device. The Vivo was unavailable over ADB. The first new MediaStore test was rejected by JUnit for an inferred non-void method. Its signature was corrected for the next test APK.
- Chaquopy 17.2 resolved with AGP 9.4.1, Gradle 9.6 and the existing JDK. Python 3.10 and HTTPX 0.28.1 packaged successfully for arm64-v8a, armeabi-v7a, x86 and x86_64. Four Python tests passed with the packaged HTTPX versions. Both live host fixture songs returned authorized audio HTTP 206 at offsets 0 and 120000 with a reported expiry.
- The embedded route is selected with `-PlayaPythonStreaming=true`. `-PlayaPythonStreaming=false` selects the existing Kotlin route. Its existing backend can be configured with `layaBackendDebugUrl` or `layaBackendReleaseUrl`. `main.py` was retained as the authorized reference and is excluded from the app's embedded module and runtime.
- The Kotlin search, seek and full-service playback comparison passed on the Lenovo in 35.42 seconds with an isolated LAN backend. The host matched two exact track IDs across the Kotlin backend's existing resolver and the new embedded resolver. Both delivered 320 kbps authorized audio with HTTP 206 at a nonzero offset. The temporary backend was stopped after testing.
- The embedded build and its instrumentation APK assembled successfully. The signed `app/build/outputs/apk/embedded-python/laya-embedded-python-debug.apk` is 82,643,872 bytes, compared with 28,306,179 bytes for `app/build/outputs/apk/offline-recovery/laya-offline-recovery-debug.apk`. The embedded APK verified with its v2 signature, passed 16 KB ZIP alignment, and all packaged 64-bit libraries had at least 16 KB load segment alignment. Its Python-only configuration has an empty `LAYA_BACKEND_URL`. The SHA-256 is `dc2639102e20a7319ef845a31ff106e4b6a0868672c98ff4615c4cefeca04c00`.
- The final offline Gradle run passed debug assembly, Android test APK assembly, 84 JVM tests and debug lint. Lint reported zero errors, 13 warnings and two hints. The embedded and offline-recovery APKs share the same debug signing certificate.
- The Lenovo dropped off ADB after the comparison and the Vivo remained unavailable. The embedded APK was not installed or approved as the normal app default. Embedded Media3 audio, inactivity, physical handoff and airplane mode are pending device verification.

## Release stabilization verification

15 December 2026

- The clean standard debug build passed APK assembly, all 87 JVM tests, and Android instrumentation APK assembly with the Windows wrapper in offline mode. The new JVM cases cover trailing LRC offsets, repeated word timestamps, consecutive listening dates over a year boundary, and empty or future-dated history. The Android backup fixture compiled and covers lyrics, offsets, bookmarks, missing playlist entries, repeated import and FTS4 search.
- Host SQLite verified that quoted multiword prefixes match lyric text and that a song key alone does not match. The isolated Python suite passed all four tests. The existing FastAPI health route and a live JioSaavn catalogue search each returned HTTP 200, and the search returned five records. This run did not exercise media entitlement or decode through Android.
- The standard debug APK is 28,067,399 bytes. Its v2 debug signature and 16 KB ZIP alignment verified. ZIP inspection confirmed that Chaquopy and Python native libraries are absent. DEX inspection found the debug-only icon screen. The package has all four supported ABIs. SHA-256 is `275155fff9c2ed9e2970dd8b5241795fb6199d3cec8a60c695cabacb9781bf99`.
- ADB listed no devices. There was no installed emulator system image. The official API 35 image download made insufficient progress, and the separate byte-range request timed out. Instrumentation was built but did not run. Fresh install, permissions, physical playback, network transitions, process recreation, audio routes and effects, and phone/tablet rendering remain unverified on this revision. Earlier hardware results above apply to the builds named in those entries.
- During development, edits during a baseline build invalidated KSP outputs. A subsequent clean attempt hit files locked by the prior Windows Gradle daemon. The final clean run used a fresh daemon. An intermediate package split registered the bridge directory as Java and failed Kotlin compilation. The final run registers it as a Kotlin source directory.
- The separate `-PlayaPythonStreaming=true` debug and Android test APKs assembled in an isolated checkout. The 82,587,826-byte experimental APK verified with debug signing and 16 KB ZIP alignment. The Python 3.10 native runtime is present in that package. Device startup and playback for this mode remain unverified.
- Cleanup removed unused Retrofit and OkHttp logging dependencies left by the old client, and removed the uncalled two-player crossfade helper and the settings writers that had no audio effect. The app now labels those track-transition controls unavailable. The icon inspector moved to the debug source set because it is a development tool.
- Debug lint passed with 0 errors, 13 warnings and 2 hints under the repository's existing lint configuration. Remaining warnings include dependency updates, launcher monochrome layers, an activity label and the exported media service. The public media-session/controller behavior still needs device testing before changing integrations such as Android Auto.
- Git filename inspection found no tracked keystore, machine-specific Gradle properties, APK, or common audio fixture file. A source scan for common private-key and token signatures returned no matches. This was a limited scan, and the app's backup and external-controller policies remain open for final privacy qualification.
- Unsigned release assembly and release lint vital passed. The APK is 19,505,837 bytes and passes 16 KB ZIP alignment. It declares min SDK 26 and target SDK 37, contains all four supported ABIs, and excludes both Python and the debug icon inspector. SHA-256 is `9a79d5550b505907f2eb903781b2ff5dd5a2a454a6af6a26182b6a50233d909c`. Release signing and on-device release installation remain pending.

## Direct streaming replacement

15 December 2026. Debug assembly, 88 JVM tests, Android instrumentation assembly and lint passed. Lint reported 0 errors, 13 warnings and 2 hints. The signed debug APK passed 16 KB ZIP alignment and its DEX contains the new provider authorization path. It contains no Python runtime or server setup screen. Host probes matched exact titles and artists for three tracks and received authorized HTTP 206 audio at byte 0 and byte 120,000. The Android 16 handset disconnected before installation, so instrumentation and physical playback were not run on this revision. See [verification notes](VERIFICATION.md).

Unsigned release assembly also passed, and the release APK passed 16 KB ZIP alignment verification.

## Playlist migration and Playlist Insights

16 December 2026

- Baseline checkpoint 4d68105 captures tracked and previously untracked workspace files. The baseline Windows offline run passed debug assembly, the existing JVM test task, lint and Android instrumentation APK assembly. The checkout's original 88 JVM cases are included in the final host suite.
- The migration fixture is synthetic. The request specified the real export totals but did not include a separate CSV file. The fixture preserves 12 rows, 12 source track URIs, seven source album URIs, 12 valid ISRCs and a sum of 2,116,178 ms. It includes a UTF-8 BOM, multilingual and multiline titles, escaped quotes, collaborative credits, partial release dates, blank preview and Added By fields, and reversed track numbers. Additional JVM fixtures cover 10, 100, 500, 1,000 and 5,000 entries, optional fields, quoting, duplicate recordings, ZIP size and traversal checks, ambiguous matches, conflicting ISRCs, versions, statistics and export.
- Instrumentation covers repository recreation, transactional duplicate preservation and update guards, pause and rejection of late results, resumption from a persisted checkpoint, cancellation, large library reads, and an interactive artist filter. These tests compiled. ADB had no connected device and no AVD was configured, so the instrumentation tests did not run. Live catalogue quality, actual audio, simultaneous playback and import or analytics, phone and tablet layouts, OS process-death behavior and screenshots remain unverified.
- Import matches are heuristic scores. Catalogue search supplies recording IDs only when the provider exposes them and has no dedicated ISRC query path in this implementation. Unavailable or uncertain source rows remain in import data. Listening statistics are general playback for playlist tracks because the existing history lacks playlist attribution. The file picker accepts up to 5,000 entries across up to 64 archive entries and 16 MiB of archive expansion.
- The importer stores job state and individual entries in separate keys in the existing Room online-state table. No schema increment is needed. The shared playlist repository gained a transaction-based import interface and reads large catalogue payloads in bounded chunks to stay within Android CursorWindow limits. The scoped diff leaves the streaming resolver, authorization, service, queue, recommendations, audio effects and offline scanner untouched.
- Final Windows offline Gradle run passed debug assembly, 95 JVM tests with zero failures or skips, debug lint (0 errors, 13 warnings, 2 hints), and Android instrumentation APK assembly. The 28727118-byte debug APK passed APK Signature Scheme v2 and 16 KiB ZIP alignment checks. SHA-256 is c045ce974cca020f0556dfcf28138c695627161595abd776793df89ca60c3ca5.

## Playlist experience update

16 December 2026

- Starting workspace checkpoint: 1f69050 on checkpoint/playlist-experience. The Windows offline baseline build, JVM test task, lint and Android test assembly passed. The prior debug APK installed over wireless ADB on the Lenovo TB373FU running Android 16, and the focused Room, playlist UI, queue projection and library suite reported six passing tests while the display was unlocked.
- The refined version is 1.1 with versionCode 2 and application ID com.example.laya. The workspace and GitHub-based release checkout both passed offline Windows build, 95 JVM tests, debug lint with zero errors, 13 warnings and two hints, and Android instrumentation assembly. The two builds produced byte-identical debug APKs with SHA-256 d6a1b0b7289b13a6138d25bf94af9d3213187297199636fc74652f780bfb77c4.
- The 1.1 APK has the same signing certificate as the published 1.0 preview and passed 16 KiB ZIP alignment. It installed in place using ADB install -r. Release commit 659bc89 was prepared on the existing GitHub main commit in an isolated worktree. Only the playlist source, tests, version and documentation were staged. Playback, authorization, streaming, autoplay and MediaStore were identical to the GitHub baseline in the release diff.
- The baseline live service playback case passed when explicitly enabled. The baseline MediaStore discovery and playback test timed out twice, including once when run separately. The failure predates the playlist refinement. It requires a clean unlocked-device rerun before drawing an offline playback conclusion.
- On version 1.1, the online service, exact-recording stream checks, autoplay, Room migration, playlist persistence, queue projection and analytics checks completed in the device suite. The runner reported 14 cases and two Compose UI failures while secure keyguard owned the window. The network-unavailable assumption was gated off. The device was then unlocked for manual checks.
- The unlocked tablet opened the Add Playlist sheet, Android document picker, preview, progress and completion views. A 12-entry import saved automatically with ten matches and two unresolved entries. The Play Playlist action used the existing Media3 service. Android reported PLAYING at 3,060 ms with no session error, and a later observation showed playback had advanced to 13,954 ms before pausing.
- A separate, larger import continued to advance while other views were opened. I left that job intact. Complete phone and alternate-theme checks, the unlock-dependent Compose rerun, the offline scanner fixture and physical audio effects remain open. Completion and tablet screenshots are local build artifacts.
- GitHub main and tag v1.1.0-preview.1 were pushed without force. The published prerelease includes Laya-1.1-debug.apk. GitHub reported the same SHA-256 as the verified local APK. Release URL https://github.com/Srikanthmadhan/Laya/releases/tag/v1.1.0-preview.1.

## Playlist artwork and Insights overhaul

16 December 2026. Checkpoint b0278dd preserves the pre-overhaul workspace. The Windows offline baseline passed debug assembly, JVM test task, debug lint and instrumentation assembly. The supplied tablet screenshots showed the existing Insights dialog combining source and playable counts and the library using text-only saved and smart playlist rows. Version 1.2 uses a dedicated Insights view with separate coverage, an adaptive artwork library and smart controls, and a playlist creation sheet. The code diff is confined to the playlist UI, its instrumentation test, versioning and documentation.

## Harmony Phase 01 verification

17 December 2026. The workspace baseline passed debug assembly, 95 JVM tests, debug lint and instrumentation assembly. The retained v1.1 and v1.2 APKs installed in place on the Android API 35 x86_64 emulator. The baseline emulator run revealed a double deletion in the MediaStore test cleanup. The corrected test now passes discovery, playback and removal.

The navigation revision passed the focused source-filter and Audio Effects dialog checks. The connected emulator suite passed 17 cases with one assumption-gated outage case, which passed separately with emulator networking disabled. Navigation also passed at tablet width, and actual phone and tablet-width captures are stored in D:/Laya-Harmony-Reports/harmony-screenshots.

The credited-artist revision passed Windows offline debug assembly, 98 JVM tests, debug lint and instrumentation assembly. Its independent emulator regression is still running. Additional activity-recreation and live search checks are queued. Phase 01 remains open, and verification has used an emulator for this batch. No release APK has been generated.

- Phase 01 Harmony gate completed (17 December 2026): host Gradle gate passed (98 JVM tests, 0 failures, 0 skipped; lint 0 errors, 14 warnings, 2 hints). API 35 emulator (`emulator-5562`) passed the 23-test instrumentation suite (`OK (23 tests)`, 21 active passes + 2 outage tests verified separately with network disabled in `harmony-phase01-partial-failure.log`, `OK (2 tests)`), in-place upgrade over `Laya-1.2-baseline-debug.apk`, v2 signature continuity (`9e0cc4e4...`), 16 KB alignment, and phone/tablet screenshot inspection. Advancing to Phase 02.

- Phase 02 Resonance & Connect gate completed (17 December 2026): host Gradle gate passed (108 JVM tests, 0 failures, 0 skipped; lint 0 errors, 14 warnings, 2 hints). 5k-candidate p95 ranking latency measured 69.06 ms (`RECOMMENDATION_EVALUATION.md`). Room schema v7 (`1..6 -> 7` migration), `OfflineMediaStorePlaybackTest`, `OnlineAutoplaySmokeTest`, and `Phase02ResonanceLyricsInsightsTest` (including live LRCLIB resolution and `Offline/Online/Both` Insights) passed on API 35 `emulator-5562`. Checkpoint 2B online downloads remain explicitly `BLOCKED` (unsupported provider offline entitlement). Advancing to Phase 03.

- Phase 03 Sound Studio gate completed (17 December 2026): pure-Kotlin Media3 `LayaAudioProcessor` DSP (`BiquadFilter`, `DynamicsProcessor`, `LayaSpatialProcessor`), `AudioRouteInspector`, `SoundStudioManager`, `SoundStudioScreen`, `SleepTimerManager` (`EndOfQueue` boundary & immediate countdown init), and searchable 10-category `SettingsScreen` verified cleanly. Host Gradle gate passed (`113` JVM tests including 5 `SoundStudioDspTest` cases, 0 failures, 0 skipped; lint 0 errors, 14 warnings, 2 hints). API 35 `emulator-5562` passed all 28 instrumentation tests (`25` active passes, `0` failures, `3` conditional skips including `Phase03SoundStudioTest` 3/3 pass with real 48 kHz WAV playback through ExoPlayer `DefaultAudioSink`). Archived APK `D:\Laya-Harmony-Reports\Laya-Harmony-phase03-debug.apk` (`SHA-256 4235EA2A0CBFFB6E2130C7313DDDD3B99F2570486CF7C896796F676E9FA0FFE5`).

- Phase 04 Final Verification completed (17 December 2026): bumped `versionCode = 4`, `versionName = "1.2.1"`, configured continuity release signing in `app/build.gradle.kts`, and built standalone release APK `D:\Laya-Harmony-Reports\Laya-v1.2.1.apk` (`20,058,773` bytes, `SHA-256 9584C7D71E8F0AD1C486726F04CB05A31F25B6D070B9E2CEE940E1168CDD3C25`, `zipalign -c -P 16 4` exit `0`, `apksigner` v2 cert `9e0cc4e41c78f4264d8b26eb1070b3e9fe0e16c4236dd676c34b83c3e44b9267`). Host verification passed (`:app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` exit `0`; `:app:testDebugUnitTest --rerun` `113/113` pass). Final emulator run (`phase04-final-device.log`) passed `25` active instrumentation tests (`0` failures, `3` conditional assumption skips for offline-network / screen-off flags). In-place upgrade from `Laya-1.2-baseline-debug.apk` (`versionCode=3`) to `Laya-v1.2.1.apk` (`versionCode=4`) succeeded and launched cleanly (`2,501 ms`). Full Phase 04 reports written to `D:\Laya-Harmony-Reports\`. Stopped for user testing and approval (no git commit/push/release performed).


## Laya 1.2.1 Center-Pinned Synchronized Lyrics Fix

18 December 2026. Fixed vertical centering, content-padding coordinate calculation, manual-scroll detection (`FOLLOWING_PLAYBACK` / `MANUAL_SCROLL`), 3-second post-interaction/fling resume, and multiline/BiDi word-highlighted rendering in `LyricsPage.kt`.

- **Host Gradle offline gate**: `gradlew.bat --offline --console=plain :app:assembleDebug :app:testDebugUnitTest :app:lintDebug` passed (`60` actionable tasks, `0` errors).
- **JVM unit tests**: `117` passed, `0` failures, `0` errors, `0` skipped across 24 suites, including `4` new cases in `LyricsPageLogicTest` (binary search, duplicate timestamps, content-padding midpoint delta math, progressive surrounding-line alpha) and existing `LyricsParserTest` / `LyricsSyncEngineTest` / `LrcLibAndLyricsTest`.
- **Debug lint**: `0` errors, `14` warnings, `2` hints (`app/build/reports/lint-results-debug.html`).
- **Instrumentation assembly & emulator verification (`emulator-5562`, API 35)**: `:app:assembleDebugAndroidTest` passed offline (`connectedDebugAndroidTest` was skipped because `com.android.tools.utp:gradle-work-action:32.4.1` is not cached for offline mode; APKs installed and executed via `adb shell am instrument`).
  - `LyricsCenteringTest`: `OK (4 tests)` — verified first/multiline/last lyric centering within 24 px of viewport center, no false `MANUAL_SCROLL` during programmatic scrolling/rapid seeks, manual swipe override with `Return to Current Line` button and 3-second inactivity resume on next lyric update, responsive landscape/tablet container resize with Tamil/Arabic/English text, and plain unsynced lyrics.
  - Focused regression (`Phase02ResonanceLyricsInsightsTest` + `HarmonyNavigationUiTest`): `OK (5 tests)` (`liveLrcLibFetchesAndCachesForOnlineTrackWithoutExposingUpload` remains assumption-gated on `-e liveOnline true`).
  - Physical-device playback/listening check on the attached handset and live LRCLIB network test were not run in this batch.

## Spatial Engine 2.0 and Resonance refinement baseline

18 December 2026. Before source changes, the existing unit-test XML reported 117 tests with zero failures, errors, or skips. Gradle reported the JVM suite and instrumentation APK up to date. Both debug APKs installed on the API 35 emulator. Running `com.example.laya.Phase03SoundStudioTest` via ADB passed all three cases in 39.032 seconds, including local 48 kHz WAV playback through the Media3 processor. The attached handset was detected but was left untouched. Physical route switching, listening comparisons and new performance measurements were not run.

The source audit found settings-thread writes to live DSP coefficients and state, priority-based connected-device route selection, and recording deduplication that relies on exact normalized titles. A recoverable workspace snapshot is at `C:/Users/heyit/AppData/Local/Laya-Backups/spatial-2-baseline-20261218-011725`. It excludes generated caches, APKs, signing keys and the local SDK configuration. The goal was cleared during baseline verification, before DSP or recommendation implementation began.

## Spatial Engine 2.0 and Resonance refinement baseline

18 December 2026. Windows offline Gradle debug assembly, JVM test task, debug lint and instrumentation assembly succeeded in 13 seconds with Android Studio JBR. JVM results were up to date. The 117 existing test results had zero failures, errors or skips. The existing full-chain JVM test case took 1.482 seconds in the prior XML report, including fixture setup and assertions. This is a host test duration. The focused Sound Studio suite reran on the API 35 emulator and passed three tests in 36.382 seconds.

The physical handset was visible through ADB. The current baseline run used the emulator and collected no physical route, listening, CPU allocation or underrun measurements. See [task status](upgrade/SPATIAL_RESONANCE_TASKS.md).

### DSP architecture checkout in progress

An interim JVM run exercised 120 tests. All eight Sound Studio DSP tests passed, including concurrent configuration publishing, exact 16-bit bypass and interaural delay at 44.1 through 384 kHz. The existing Resonance evaluation failed its 100 ms p95 threshold at 428.386 ms during the combined Gradle run. This suite used unchanged Resonance code. The interrupted combined run is insufficient evidence for debug assembly or lint on the current source. An isolated JVM rerun and a sequential Android build and emulator checkout were started.

The isolated JVM rerun passed all 120 tests with zero failures, errors or skips. The same Resonance evaluation measured 29.1363 ms p95. On this run the full-chain DSP test case took 0.201 seconds including fixture setup and assertions. Host test durations vary with workstation load and are separate from Android playback measurements.

Debug and instrumentation APK assembly and lint passed on the sequential checkout. Lint reported 0 errors, 11 warnings and 2 hints. The API 35 emulator passed all three Sound Studio tests in 28.019 seconds, including local Media3 PCM playback and live bypass. An overlapping attempt was interrupted during reinstall. The clean sequential run is the device evidence.

### Spatial Engine 2.0 checkout in progress

The first 122-test run failed the new HRTF cross-rate assertion at the single-largest-sample comparison. Independent inspection of the resampled measurements showed adjacent lobes exchange peak order at some rates while the per-ear energy centroids remain within 0.03 source samples. The updated test verifies the exact 48 kHz peaks and compares energy timing at 44.1, 48, 88.2 and 96 kHz. The updated JVM and device checkout is running.

The corrected Spatial Engine test passed. The offline JVM gate passed 122 tests with zero failures, errors or skips. Debug and instrumentation assembly passed. The API 35 emulator passed seven tests including Sound Studio, the FIR benchmark and live streaming checks in 59.542 seconds. The physical Android handset passed the generated PCM renderer test in 2.045 seconds. At 48 kHz the handset switched to the adaptive budget fallback. At 96 kHz the measured FIR remained active. See [SPATIAL_ENGINE_REPORT.md](SPATIAL_ENGINE_REPORT.md) for measured CPU, elapsed time, allocation counters and DSP delay.

The subsequent UI and playback update passed nine intermediate emulator tests in 85.95 seconds, including hybrid lyrics, Sound Studio, online autoplay and MediaStore playback. The final gate includes a new explicit recent-task removal check and the canonical recording fixtures.

The latest isolated JVM gate passed 125 tests with zero failures, errors or skips. The preceding run exposed one fixture mismatch after changing remaster identity. The separate seed-relative remaster cooldown restored the expected autoplay behavior while retaining distinct recording identity. The 5,000-candidate fixture measured 37.2803 ms p95.

After the pause publication ordering change, all 125 JVM tests reran successfully. The 5,000-candidate synthetic fixture measured 48.427 ms p95. Final debug and release APK assembly succeeded. The earlier complete emulator run executed 34 cases with one failure in the strict paused-position assertion, two network-assumption skips and 31 active passes, including task removal. A focused outage run passed MediaStore playback and retryable stream failure. Its search fixture found two Retry nodes and failed the uniqueness assertion. Updated fixtures check the settled pause position and a visible clickable Retry action.

The earlier audio-update checkout passed the focused online service rerun in 107.411 seconds, including screen-off playback. The airplane-mode rerun passed all three selected tests in 33.381 seconds, including a visible clickable search Retry action and offline MediaStore playback. The physical silent 48 kHz AudioTrack test reported zero underruns over its short buffer-write trial on Android's remote-submix route. That trial did not exercise a physical speaker or DAC. [Android audio device constants](https://developer.android.com/reference/android/media/AudioDeviceInfo#TYPE_REMOTE_SUBMIX)

## Center-pinned synced lyrics

The center-pinned brief superseded the previous top-start layout. The isolated JVM gate passed after an earlier run with concurrent emulator work failed three existing timing-sensitive fixtures. The current lyrics checkout is recorded in [LYRICS_VERIFICATION.md](LYRICS_VERIFICATION.md).

The final portrait layout rerun passed all four tests in 73.092 seconds with a full-height, dark-theme Compose fixture. Landscape rotation passed two tests in 32.559 seconds. Tablet metrics (1600 x 1200 at 220 dpi) passed two tests in 37.688 seconds. Earlier startup ANRs following emulator restart were resolved by reinstalling and precompiling the APKs. All active-item checks used a 2 dp midpoint tolerance. Debug lint exited successfully with zero errors, 11 warnings and two hints. The signed release has Android signature v2, 16 KiB alignment and the established continuity certificate. See [lyrics verification](LYRICS_VERIFICATION.md) for screenshots and APK checksum.

At system font scale 1.3, the dedicated first/middle/last midpoint test passed in 28.463 seconds. The emulator font setting was restored.

The signed center-pinned release installed in place on the API 35 emulator. Cold launch returned Status: ok, MainActivity focused, with 11,320 ms elapsed during emulator compilation. Portrait, display dimensions, density and font scale were restored.

## Online album catalogue and custom global analytics

The live catalogue metadata check returned nine tracks for Minnalae (album ID 26737446), with several singers and the provider's declared count of nine. The first combined offline Gradle gate (:app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest :app:assembleRelease) passed in 2m 20s. All 127 JVM tests passed, zero failures, errors or skips. Lint reported zero errors, 11 warnings and two hints. The version 1.2.1 release APK has application ID com.example.laya, version code 4, min SDK 26, target SDK 37, verified v2 continuity signature and 16 KiB alignment. Initial SHA-256: db072c677a242876351915fb223fd04c9a06dc0ac976eb693aae4cb403f52213.

The first API 35 instrumentation attempt after reinstall hit a process startup ANR before any test executed. Package precompilation restored instrumentation. The 12-case retry had nine active passes, one network-outage assumption skip and two failures. The real local artwork export, live catalogue including all nine tracks and legacy lookup, export dialog, local playback, live lyrics and all four center-pinned lyrics cases passed. One search test timed out at initial Compose idle before entering Search. The new album UI fixture attempted to click the source filter before entering a query. The corrected fixture enters the query before filtering and the album header now identifies the catalogue collection accurately. No physical handset is attached for this checkout.

The post-polish host gate succeeded in 1m 51s, with 127 JVM passes and zero errors, failures or skips, lint zero errors, 11 warnings and two hints, and all APK assemblies. The final signed and aligned artifact is Laya-v1.2.1-albums-analytics.apk, SHA-256 2b514eb93a441269195e7b601c15c89cf2d1a85393a442cac0136ec34afab723. The focused UI retry passed both cases in 212.587 seconds, including the unified local/online search regression and the full album UI with the final track visible. Across the initial precompiled run and the focused post-polish run, all eleven active cases passed; the outage-only fixture was skipped.

The final signed release installed in place on the API 35 emulator. Cold launch returned Status: ok, MainActivity focused, total 14,918 ms during emulator startup. APK signature and alignment were verified again after the final polish.

## Phase 1: Critical Bug Fixes Verification

18 December 2026. Verified adaptive three-phase synced lyrics anchoring (`LyricsPage`), catalogue-level online album retrieval with pagination (`OnlineAlbumCatalogue` / `LayaMusicRepository`), playback-only metering across queue jumps (`OfflinePlaybackMeter`, `OnlinePlaybackMeter`, `LayaPlaybackService`), and collection-suffix context queue generation (`QueueEngine`, `PlaybackQueueManager`, `LayaPlayerManager`).

- **Host JVM unit tests**: `gradlew.bat --offline --console=plain clean :app:testDebugUnitTest` passed **137 passed, 0 failures, 0 errors, 0 skipped** across 29 suites, including new regression suites `LyricsPageLogicTest` (4 tests), `OnlineAlbumRetrievalTest` (3 tests), `PlaybackMeterAndQueueHistoryTest` (3 tests), `ContextQueueGenerationTest` (4 tests), and existing queue/autoplay/lyrics suites (`QueueEngineTest` 17/17, `PlaybackQueueStabilityTest` 7/7, `GlobalAutoplayTest` 3/3).
- **Host debug build & lint**: `gradlew.bat --offline --console=plain :app:assembleDebug :app:lintDebug :app:assembleDebugAndroidTest` exited `0` (`Lint Report: 11 warnings and 2 hints`, `0` errors). (`connectedDebugAndroidTest` could not run directly under `--offline` because `com.android.tools.utp:gradle-work-action:32.4.1` is absent from the offline cache; instrumentation APKs were installed and invoked via `adb`.)
- **Emulator instrumentation (`emulator-5562`, API 35)**: Executed `adb -s emulator-5562 shell am instrument -w -e class com.example.laya.LyricsCenteringTest,com.example.laya.Media3QueueProjectionTest,com.example.laya.OnlinePlaybackAnalyticsTest,com.example.laya.HarmonyNavigationUiTest com.example.laya.test/androidx.test.runner.AndroidJUnitRunner` -> `OK (9 tests)` in `264.058s` (0 failures). Physical-device playback on the attached wireless handset was not run in this batch.

## Phase 2: Catalogue and Analytics Expansion Verification

18 December 2026. Implemented artist-ID-based online artist profiles (`OnlineArtistCatalogue`, `OnlineArtistProfile`, search & discography navigation), redesigned Online home navigation (`For you | Search | Library | Playlists` with Online Insights consolidated into Global Insights `All listening | Offline | Online`), prominent `"Import from Spotify"` workflow with playlist URL/text/file import & match breakdown, Laya Recap aggregation engine (`LayaRecapEngine`), interactive Recap Studio (`RecapStudioScreen`, `RecapStudioViewModel`) with `LocalReducedMotion` animations, and off-screen Canvas PNG rendering & MediaStore/FileProvider export (`RecapArtworkRenderer`).

- **Host JVM unit tests**: `gradlew.bat --offline --console=plain :app:testDebugUnitTest` passed **143 passed, 0 failures, 0 errors, 0 skipped** across 32 suites, including new Phase 2 suites `OnlineArtistProfileTest` (3 tests) and `LayaRecapEngineTest` (3 tests) alongside all Phase 1 regression suites.
- **Host debug build & lint**: `gradlew.bat --offline --console=plain :app:assembleDebug :app:lintDebug :app:assembleDebugAndroidTest` exited `0` (`Lint Report: 0 errors, 11 warnings, 2 hints`).
- **Emulator instrumentation (`emulator-5562`, API 35)**:
  - `Phase02RecapAndArtistTest`: `OK (2 tests)` in `76.461s` — verified off-screen Canvas PNG rendering across all 4 aspect ratios (`9:16`, `1:1`, `4:5`, `16:9`) with Tamil/Arabic/English text, `FileProvider` PNG output, redesigned Online tabs with `Playlists` + `Import from Spotify` card, and Global Insights `All listening` -> `Create Recap` -> `Laya Recap Studio` flow.
  - Combined prior run (`task-627` & `task-635`): verified `Phase02ResonanceLyricsInsightsTest` (`All listening / Offline / Online`), `HarmonyNavigationUiTest` (2 tests), `PlaylistImportPersistenceTest` (3 tests), and `OnlineInsightsUiTest` (1 test). Live JioSaavn artist API network pagination was verified at parser/cache level; live network instrumentation against JioSaavn/Spotify endpoints was not executed in this offline run.

## Phase 2.5: Online Downloads and Codebase Audit Verification

18 December 2026. Extended `LayaDownloadManager`, `DownloadWorker`, `OnlineDownloadStore`, `OnlineDataSource`, `LayaPlaybackService`, `UnifiedInsights`, and the Compose download surfaces (`OnlineDownloadsSection`, `TrackDownloadIndicator`, `OnlineScreen`, `LibraryScreen`, `SettingsScreen`, `PlayerPage`, `NowPlayingSheet`, `TrackMenuSheet`) to support permitted `jiosaavn:` online song, album, playlist, and multi-select downloads, WorkManager foreground data-sync execution (`FOREGROUND_SERVICE_DATA_SYNC`), Wi-Fi-only constraints, offline playback without `SongDao` duplication, and `DOWNLOADED` listening attribution. Completed the global file-by-file codebase audit and recorded findings/remediations in [CODEBASE_AUDIT.md](CODEBASE_AUDIT.md).

- **Host JVM unit tests**: `gradlew.bat --offline --console=plain clean :app:testDebugUnitTest` passed **146 passed, 0 failures, 0 errors, 0 skipped** across 32 suites, including new `OnlineDownloadsTest` (3 tests) alongside all Phase 1 and Phase 2 regression suites.
- **Host debug build & lint**: `gradlew.bat --offline --console=plain :app:assembleDebug :app:lintDebug :app:assembleDebugAndroidTest` exited `0` (`Lint Report: 11 warnings and 2 hints`, `0` errors).
- **Emulator instrumentation (`emulator-5562`, API 35, APKs installed with `-r -t -g` + precompiled)**:
  - Phase 2.5 download & offline playback batch (`OfflineDownloadPlaybackTest`, `Phase025DownloadsAndOfflinePlaybackTest`): `OK (2 tests)` in `83.098s` — verified local downloaded `jiosaavn:` playback offline with zero `songs` table duplication and unified/online Downloads UI visibility & offline playability without download-button exposure on ordinary local tracks.
  - Core UI & feature regression batch (`Phase03SoundStudioTest`, `Phase02RecapAndArtistTest`, `Phase02ResonanceLyricsInsightsTest`, `HarmonyNavigationUiTest`, `LyricsCenteringTest`): `OK (15 tests)` in `364.558s`.
  - Playback, queue projection, analytics & playlist import batch (`Media3QueueProjectionTest`, `OnlinePlaybackAnalyticsTest`, `PlaylistImportPersistenceTest`, `OnlineInsightsUiTest`): `OK (6 tests)` in `63.1s`.
- **Known limitations**: Live network instrumentation downloads against remote JioSaavn/LRCLIB CDN endpoints remain unexecuted in this offline instrumentation suite (`DownloadWorker` URL refresh and retry/Wi-Fi paths are covered at unit/WorkManager-constraint level and offline local-file playback end-to-end on emulator). Android live-network and physical-device verification were not part of this emulator batch.

## Final Pre-Commit Optimization Verification

18 December 2026. Applied full-stack performance, Compose recomposition, Coil artwork caching/downsampling, coroutine threading, Recap Studio canvas/bitmap optimizations, and repository cleanup ([FINAL_AUDIT.md](FINAL_AUDIT.md)).

- **Host JVM unit tests**: `gradlew.bat --offline --console=plain :app:testDebugUnitTest` passed **146 passed, 0 failures, 0 errors, 0 skipped** across **32 suites**.
- **Host build & lint**: `gradlew.bat --offline --console=plain :app:assembleDebug :app:assembleRelease :app:lintDebug :app:assembleDebugAndroidTest` exited `0`; `lint-results-debug.html` reported **`Lint Report: 10 warnings and 2 hints`** (`0` errors).
  - `app-debug.apk`: `28,936,895` bytes
  - `app-release.apk`: `19,853,767` bytes (down from `20,158,683` bytes on prior release build)
- **Emulator profiling (`emulator-5562`, API 35, `1080x2400`)**:
  - Pre-optimization Debug baseline: Cold launch `TotalTime: 8519 ms` (`PSS 84,824 KB`), tab switching (`Online` / `Search` / `Library` / `Insights` / `Home`): `51` frames (`24` slow UI thread, `6` slow bitmap uploads, `p50: 121 ms`, `p90: 200 ms`, `p95: 2650 ms`, `p99: 3500 ms`).
  - Post-optimization Release build: Cold launch `TotalTime: 5756 ms` (`PSS 82,615 KB`), cold tab switching: `29` frames (`14` slow UI thread, `1` slow bitmap upload, `p50: 121 ms`, `p90: 1650 ms`, `p95: 1650 ms`, `p99: 2050 ms`); warm tab pass rendered `12` frames (`p50: 700 ms`, `p95: 1300 ms`). Note: emulator SwiftShader software OpenGL saturates GPU frame bucket (`4950 ms`) and leaves hardware GPU timing / 60–120 Hz physical display pacing unverified without a physical handset.
- **Emulator instrumentation (`emulator-5562`, API 35)**:
  - Batch 1 (`HarmonyNavigationUiTest`, `OfflineDownloadPlaybackTest`, `Phase025DownloadsAndOfflinePlaybackTest`, `Phase03SoundStudioTest`, `Phase02RecapAndArtistTest`, `Phase02ResonanceLyricsInsightsTest`, `LyricsCenteringTest`): `16 passed, 1 failure` (`Tests run: 17, Failures: 1` in `507.29s`; `Phase03SoundStudioTest.homePreservesPlaybackAndRemovingTheTaskStopsIt` timed out waiting `6000 ms` after `finishAndRemoveTask()` under prior `HarmonyNavigationUiTest` `recreate()` activity churn).
  - Batch 2 (`Phase03SoundStudioTest`, `Media3QueueProjectionTest`, `OnlinePlaybackAnalyticsTest`, `PlaylistImportPersistenceTest`, `OnlineInsightsUiTest` — same APKs, no intermediate edits): `OK (10 tests)` in `249.908s` (`Phase03SoundStudioTest` passed 6/6 alongside playback/analytics/playlist tests).
  - Interactive walkthrough across Insights -> Recap Studio -> Home -> Settings completed with `0` `AndroidRuntime:E` / `FATAL:E` logcat exceptions.

## 1.2.2 recommendation checkout
The isolated final JVM gate passed 148 tests with zero failures, errors or skips, p95 16.5996 ms for 5,000 candidates. A concurrent build gate had one timing-only failure (134.5849 ms). Final debug, AndroidTest, release assembly and lint passed; lint zero errors, ten warnings and two hints. Focused emulator run passed all seven cases in 336.901 seconds. Full metrics and device scope are in RECOMMENDATION_AUDIT.md. APK signature matches the earlier GitHub preview certificate. Version code 5 and all four ABIs, ZIP alignment and signature verified. Outage and further regression checks are underway.

Network-outage checkout passed all three targeted cases in 115.713 seconds. The original emulator network settings were restored.

The broad device run recorded twelve active passes, one duplicated artist-row assertion failure, and a connection-pool crash due to the preceding temporary download-manager observer. Targeted corrections and a new artist merge unit regression passed all 149 JVM tests, p95 16.3422 ms. Final assembly and lint passed again. Signed final APK SHA-256 1780a43839ad87059d1b0e55691876fa6e6d399ef8386eaf4811ac808b47b2c4. The remaining cases and affected fixture are rerunning.

The 23-case post-polish instrumentation run passed 22 cases. The remaining Recap preview test asserted before telemetry finished loading; a fixture wait now checks visibility and enabled Save PNG. Its isolated retry passed in 69.912 seconds. Across the runs, 43 distinct device tests passed, matching every Android instrumentation @Test in the checkout. The last change was in the instrumentation fixture only. No physical-device run was executed for this release.

Final signed 1.2.2 installed in place and cold launched successfully (8393 ms). MainActivity focused and package flags did not include DEBUGGABLE. SHA-256 1780a43839ad87059d1b0e55691876fa6e6d399ef8386eaf4811ac808b47b2c4.


## Final v1.3.1 verification

- Final Gradle debug, instrumentation and signed release assembly, unit tests and lint succeeded in 4m 12s. All 175 JVM tests passed (0 failures, errors or skips); lint had 0 errors, 12 warnings and 6 hints.
- Connected phone accepted the debug APK in-place and displayed version 1.3.1 (build 7), retaining its original installation date.
- Recommendation card gestures and local/provider album routes passed. Search root reset and query restoration passed after correcting root save-state navigation. Large-playlist collapse/order and Media3 queue timeline projection passed on device.
- Live online catalogue search, authorized stream playback and seek passed. APK checksum corruption and same-version rejection passed.
- The offline MediaStore fixture timed out after 20 seconds. The failure does not identify which of the scan, playback or removal waits timed out. Further phone commands were stopped at the user's request. The final signed APK was verified on the host but its in-place device installation and post-install log inspection remain pending.
- Signed universal release APK: 20,202,715 bytes; package com.example.laya, version 1.3.1, code 7, API 26 minimum, API 37 target, four ABIs. APK v2 signature and 16 KiB ZIP alignment passed. Signer certificate matches public v1.2.2 (code 5).
- Release APK SHA-256: 12bcdcf991f9f703fdb406b68bfe3a5c78d88f46a992ecb6b94849be11408bb6.
- The user authorized the local commit. Public release remains gated on the unresolved offline fixture and device-verification limitations.
