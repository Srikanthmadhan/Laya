# Laya v1.3.1

A substantial update to the offline and online music experience, listening insights, lyrics, playback controls and application maintenance. Build 7 supports Android 8.0 and later.

## Home, navigation and playlist experience

- Recommendation artwork and song titles open the corresponding album using its local or provider identity, with the selected track highlighted. A circular play button starts the recording directly.
- Long-press recommendation artwork for play now, play next, queue, favourite, playlist, album, artist, supported radio and recommendation feedback actions. Eligible online recordings can be downloaded.
- One-tap Home and Search navigation returns to the root screen. Search retains its query and results, while Home retains its selected mode and recommendation state.
- Redesigned personal playlists in both modes with large square artwork, compact playback controls, collapsing titles, search, ordering and context actions.
- Stable playlist opening frames, artwork placeholders and gradients, along with corrected global top spacing and refined artist profile navigation.
- Improved alphabetical library fast-scroll and configurable swipe actions for Play Next and Add to Queue.

## Unified Insights, Memories and Rewind

- A unified analytics dashboard for online, offline and combined listening, with source-aware listening time, qualified plays, expandable artist/album/track rankings and date filters.
- Laya Memories calendar with daily listening details, source-stacked activity and heatmap/artwork PNG exports.
- Redesigned Laya Rewind and Recap Studio with configurable story templates, ranking pages, artwork and individual or complete PNG exports.
- More accurate listening attribution and history tracking, with a preserving Room migration for existing data. Historical data that lacks transport measurements retains its unknown classification.

## Lyrics and player

- Prioritize accurately matched synchronized LRCLIB lyrics, preview alternative matches and preserve manually selected or imported lyrics. Plain lyrics remain available as a fallback.
- Focus mode uses measured previous-block anchoring, configurable opacity and blur across relative line positions, while Classic mode retains readable relative opacity.
- The mini lyrics preview appears only when valid synchronized lyrics exist.
- Refined the wavy playback progress renderer with independent played, buffered and remaining sections.
- Smoother player expansion/collapse, consistent artwork-derived foreground contrast, and measured mini-player transitions.
- Improved queue ordering and stable entry identities, duplicate prevention for automatically generated recommendations, reordering, promotion, batch removal and undo.

## Resonance and settings

- Adaptive on-device recommendation ranking uses qualified listening, playlist membership, feedback, session context and bounded graph propagation. Exposure cooldown and recording identity improve diversity.
- Categorized and searchable settings, including lyric appearance controls and existing audio, playback and library preferences.
- Software Update in **Settings > About Laya** checks stable GitHub releases. Optional background downloads use Wi-Fi constraints and APK checksum, package, version, compatibility and signing verification before Android installation.

## Technical details

| Item | Details |
|---|---|
| Version | 1.3.1 (build 7) |
| Android | Minimum API 26, target API 37 |
| Native ABIs | arm64-v8a, armeabi-v7a, x86_64, x86 |
| Application | Kotlin, Jetpack Compose, Media3, Hilt, Room, DataStore, WorkManager |
| Main Kotlin source | 169 files, 40,118 physical lines |
| JVM test source | 37 files, 4,905 physical lines |
| Android test source | 34 files, 3,872 physical lines |
| Total Kotlin source and test code | 240 files, 48,895 physical lines |
| Database | Room schema version 8 |
| Application diff since v1.2.2 | 128 files, 8,579 insertions, 2,243 deletions |
| Signed universal APK | 20,202,715 bytes (19.27 MiB) |

Line counts include blank lines and comments, and exclude generated code and dependencies.

## Install

Download **Laya-v1.3.1.apk** below and open it using Android's installer. Existing compatible installations can be updated in place. The SHA-256 checksum and machine-readable updater metadata are included as separate assets. Catalogue availability, streaming and download eligibility depend on provider availability and recording restrictions.

## Verification

- All 175 JVM tests passed. Debug and release APKs built, and lint reported zero errors.
- Device checks passed for recommendation card actions, album identities, Search root restoration, large-playlist scrolling, Media3 queue projection, live online streaming and seeking, and APK checksum/version rejection.
- Existing signing certificate matches the previous public APK. The release package and its SHA-256 checksum were verified.
- Offline MediaStore smoke test timed out. Further phone tests were stopped at the user's request. Final signed APK installation and post-install log inspection are pending.
