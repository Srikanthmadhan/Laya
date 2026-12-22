# Changelog

## 1.3.1

- Recommendation artwork/title opens the corresponding album with the selected track highlighted. Dedicated play buttons and long-press song actions are available across online and offline recommendation shelves.
- Home and Search return to their root screens in one tap while preserving mode, recommendation state and search results.
- Stabilized playlist opening transitions, placeholder artwork and header gradients.

- Immersive playlist detail headers for local and online collections, artwork, readable duration, search and sorting.
- Prefer accurately matched synchronized LRCLIB lyrics, preview alternative results and preserve manual selections. Hide the mini lyrics preview when synchronized lyrics are unavailable.
- Check public GitHub releases from About Laya, with optional background downloading and SHA-256, package, version and signing checks before Android installation.

## 1.2.3

- Corrected duplicated status-bar spacing across navigation destinations.
- Redesigned Unified Insights, Laya Memories and Rewind with source-aware analytics and PNG exports.
- Added customizable relative Focus lyric opacity and blur, measured previous-block anchoring and Classic lyric opacity.
- Refined the shared wavy progress renderer and reorganized Settings into searchable categories.
- Improved individual artist profiles, player transitions, swipe queue actions, alphabetical navigation and player foreground colors.
- Added data-preserving listening-history migration and playback measurement improvements.

## 1.2.2

- Complete online album tracklists and expanded artist profiles, including catalogue identifiers and legacy lookup.
- Recap Studio and customizable global listening analytics exports with cover artwork, date/source/content filters and selectable report sections.
- Center-pinned synchronized lyrics, Sound Studio improvements and targeted playback, navigation and artwork performance fixes.
- Preserve actual listening context after queue jumps, exclude failed and interrupted outcomes from recommendation learning, and use real playlist membership for graph relationships.
- Rank duplicate recordings before selection, preserve negative exclusions in fallback and respect the personalization switch.
- Catalogue streaming, download eligibility and metadata availability depend on the provider.

## 1.2 — Playlist Experience & Insights Update

- Redesigned the online playlist library with artwork grids, a list view, contextual actions and compact smart playlists.
- Added an artwork-led creation sheet and clearer import progress and coverage.
- Moved Playlist Insights into a dedicated screen with artist shares, album artwork, duration charts, listening activity and import details.
- Preserved deterministic recording matching and playlist order, including intentional duplicate entries.

## 1.1 — Playlist Experience Update

- Added a playlist creation and import sheet with artwork-led previews, real progress and a completion summary.
- Added catalogue matching for Exportify CSV, generic CSV and JSON, Spotify playlist JSON, TXT and ZIP imports. Valid recordings are ranked on unrounded similarity and ties keep catalogue order.
- Added resumable matching, manual review, repeat-import controls, and CSV, JSON and TXT export.
- Added Playlist Insights for playlist metadata, general listening activity and import coverage.

## Unreleased

- Serialized queue mutations and moved autoplay candidate generation outside the mutation lock.
- Added a Media3 queue projection that implements range removal, insertion, item movement and restoration. Automatic track transitions reconcile by queue-entry ID without a second seek.
- Added paused queue restoration with playback-position checkpoints. The service detaches its player projection and cancels its jobs at teardown.
- Added controller connection state, retry feedback and tighter external command permissions. Favorite actions capture the current Media3 item.
- Added JVM queue regressions and an Android instrumentation test against a real ExoPlayer timeline.
- Added Room schema 4 and migration fixtures, including a preserving migration for version 1 queue entries. Persisted shuffle context and original upcoming order for new saves.
- Changed MediaStore rescans to keep stable keys and user fields, and to mark unavailable tracks only for successfully scanned volumes. Added a playlist cascade for deleted owners and removed the worker's second database.
- Added recommendation refresh, clear, and persistent song and artist exclusions. Preserved the deck across catalogue refreshes, added diversity and recency ranking, and kept recommendations separate from manual queue entries.

## 1.2.1 audio and playback refinement

- Synced lyrics center the first, middle and last verses by their measured heights, with bold active text and a manual-scroll override.
- Sound Studio uses a clipped stage, adaptive widening, damped room reflections and measured SADIE II binaural processing on eligible headphone profiles.
- DSP settings crossfade at buffer boundaries. The same playback service handles preloading, authorized URL prewarming and explicit recent-task removal.
- Resonance filters canonical recording aliases across the queue and recent history and records More like this feedback.
- Catalog offline downloads require a provider offline entitlement. Temporary streaming URLs are excluded from the download worker.
