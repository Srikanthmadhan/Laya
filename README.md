<div align="center">

<!-- HERO BANNER -->
<img src="https://capsule-render.vercel.app/api?type=waving&color=0:0B0B0D,50:1C1C22,100:0B0B0D&height=230&section=header&text=L%20A%20Y%20A&fontSize=74&fontColor=F5F5F7&fontAlignY=40&desc=YOUR%20MUSIC.%20YOUR%20LIBRARY.%20YOUR%20RHYTHM.&descSize=14&descAlignY=63&fontFamily=Syne&animation=fadeIn" width="100%" alt="L A Y A — Your music. Your library. Your rhythm." />

<br />

<!-- DYNAMIC TYPOGRAPHY TAGLINE -->
<a href="https://github.com/Srikanthmadhan/Laya">
  <img src="https://readme-typing-svg.demolab.com?font=Plus+Jakarta+Sans&weight=500&size=17&duration=3200&pause=1400&color=A1A1AA&center=true&vCenter=true&width=680&height=36&letterSpacing=0.04em&lines=Offline-first+local+playback.+On-demand+online+discovery.;Bring+your+playlists%2C+not+your+streaming+credentials.;Personalized+listening+insights+%26+fine-grained+audio+control." alt="Laya highlights" />
</a>

<br />

<p>
  <strong>An offline-first Android music player with online streaming, intelligent playlist migration,<br />personalized listening insights, and fine-grained audio controls.</strong>
</p>

<!-- PRIMARY CTA & TECH BADGES -->
<p>
  <a href="https://github.com/Srikanthmadhan/Laya/releases">
    <img src="https://img.shields.io/badge/DOWNLOAD_APK-LATEST_RELEASE-F5F5F7?style=for-the-badge&logo=android&logoColor=0B0B0D" alt="Download APK" />
  </a>
  <a href="https://github.com/Srikanthmadhan/Laya/releases">
    <img src="https://img.shields.io/github/v/release/Srikanthmadhan/Laya?style=for-the-badge&label=VERSION&labelColor=141418&color=27272E" alt="Latest Release" />
  </a>
</p>

<p>
  <a href="https://developer.android.com/"><img src="https://img.shields.io/badge/ANDROID-8.0%2B-18181C?style=for-the-badge&logo=android&logoColor=E4E4E7&labelColor=111114" alt="Android 8.0+" /></a>
  <a href="https://kotlinlang.org/"><img src="https://img.shields.io/badge/KOTLIN-NATIVE-18181C?style=for-the-badge&logo=kotlin&logoColor=E4E4E7&labelColor=111114" alt="Kotlin Native" /></a>
  <a href="https://developer.android.com/compose"><img src="https://img.shields.io/badge/JETPACK-COMPOSE-18181C?style=for-the-badge&logo=jetpackcompose&logoColor=E4E4E7&labelColor=111114" alt="Jetpack Compose" /></a>
  <a href="https://developer.android.com/media/media3"><img src="https://img.shields.io/badge/MEDIA3-EXOPLAYER-18181C?style=for-the-badge&logo=googleplay&logoColor=E4E4E7&labelColor=111114" alt="Media3 ExoPlayer" /></a>
</p>

<br />

<!-- NAVIGATION PILLS -->
<p>
  <a href="#overview"><kbd>&nbsp;Overview&nbsp;</kbd></a>
  &nbsp;·&nbsp;
  <a href="#features"><kbd>&nbsp;Features&nbsp;</kbd></a>
  &nbsp;·&nbsp;
  <a href="#playlist-migration"><kbd>&nbsp;Playlist Migration&nbsp;</kbd></a>
  &nbsp;·&nbsp;
  <a href="#listening--playlist-insights"><kbd>&nbsp;Insights&nbsp;</kbd></a>
  &nbsp;·&nbsp;
  <a href="#architecture"><kbd>&nbsp;Architecture&nbsp;</kbd></a>
  &nbsp;·&nbsp;
  <a href="#installation"><kbd>&nbsp;Install&nbsp;</kbd></a>
  &nbsp;·&nbsp;
  <a href="#build-from-source"><kbd>&nbsp;Build&nbsp;</kbd></a>
</p>

</div>

<br />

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
      <sub>Bring existing playlists into Laya using exported metadata files—no credentials needed.</sub>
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
      <h3><code>04</code> &nbsp;Audio &amp; Lyrics</h3>
      <ul>
        <li>Audio-session <strong>equalizer</strong>, <strong>bass boost</strong>, and <strong>loudness</strong> controls on supported hardware.</li>
        <li>Real-time audio visualization (subject to device support and required permissions).</li>
        <li>User-imported <code>TXT</code> and <code>LRC</code> lyrics support.</li>
        <li>Line-synchronized and enhanced word-timed lyrics where timing is provided.</li>
        <li>Manual lyrics timing offset and in-app lyrics search.</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3><code>05</code> &nbsp;Playlists &amp; Smart Collections</h3>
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

### `03` &nbsp;Playback Experience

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

The matcher leverages **ISRC** where available, alongside **Unicode normalization**, **Jaro–Winkler similarity**, **Levenshtein distance**, **token overlap**, and **artist-set comparison**. Strong identifier matches take priority over fuzzy scoring. The highest-scoring eligible candidate is selected automatically, with stable first-result ordering for ties; low-confidence or conflicting recordings are held for manual review instead of being silently swapped.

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
