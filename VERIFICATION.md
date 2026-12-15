# Verification

## What changed

Earlier builds reached the catalogue through a separate FastAPI process. Several debug builds pointed to emulator loopback or relied on an ADB reverse tunnel, so the catalogue could become unreachable as soon as the app moved to another device or the tunnel stopped.

The app now has one Kotlin catalogue and resolver backed by OkHttp. The resolver uses the provider-issued media reference and authorized bitrate request from the v3.1 reference. Media3 opens the signed HTTPS URL and reads audio incrementally. The loader checks response ranges, keeps the bitrate stable when resuming at a byte offset and attempts one signed URL refresh after a rejected media open. Search, media-reference and resolved-stream caches are bounded and expire in memory. The existing queue stores stable recording IDs.

The old configurable backend, local-network permission and connection UI were removed. Python, the local proxy and the embedded video path are absent from the Android build. The native implementation uses provider-issued authorization and contains no encrypted-media fallback.

## Live provider

On 15 December 2026, the host reference probe matched the requested title and artist for the following tracks. Search and authorization returned HTTP 200 for each. The signed audio returned HTTP 206 with the expected offset and an audio content type at byte 0 and byte 120,000.

| Language | Track | Artist match |
|---|---|---|
| Tamil | Vaseegara | Bombay Jayashri |
| Hindi | Tum Hi Ho | Arijit Singh |
| English | Blinding Lights | The Weeknd |

The probe read headers from authorized media responses. It did not record or distribute audio.

## Android coverage

The test APK includes live search, range validation for the three recordings, decoder playback, seeking, queue and autoplay tests, and a generated local WAV MediaStore fixture. The Android 16 phone disconnected before the separate QA APK could be installed. Audible playback, app-level stream recovery, mobile and Wi-Fi handoff, screen-lock playback, tablet behavior and airplane-mode playback remain unverified on this build.

## Build and package checks

The Windows offline Gradle build assembled the debug and instrumentation APKs. All 88 JVM tests passed. The installable APK passed Android v2 signature and 16 KB ZIP alignment verification. DEX and ZIP inspection found the direct resolver and no Python runtime or server setup screen.

The debug APK SHA-256 is `82af54240826ad2f5eb7fac6108636bffbeb9d13695d4b2847f720f242669200`.

Debug lint passed with 0 errors, 13 warnings, and 2 hints.
Unsigned release assembly also passed, and the release APK passed 16 KB ZIP alignment verification.
