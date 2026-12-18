# Recommendation and autoplay audit

18 December 2026. Scope is the existing Android recommendation pipeline, queue lifecycle, and qualified playback feedback. The release candidate is 1.2.2 (version code 5). The previous local APK was 1.2.1 (code 4), and the published 1.1 preview was code 2.

## Pipeline and integration

| Stage | Active implementation |
| --- | --- |
| Listening | Media3 service samples elapsed time only while playing and ready. OfflinePlaybackMeter and OnlinePlaybackMeter emit qualified playback, completion and explicit skip events. Room stores activity and Resonance outcomes. |
| Features | ResonanceTrack extracts artist credits, album, language when supplied, genre, year, duration, favourites, playlist membership and play count. ResonanceFeatureSpace encodes metadata and weights historical vectors by reward, actual active time and 30-day exponential decay. |
| Candidate retrieval | LayaAutoplayProvider reads the available local library. OnlineDiscovery requests provider related songs and searches artist, album, composer and available language/genre terms, with bounded timeouts and at most three pages, supplemented by familiar catalogue tracks. |
| Ranking | ResonanceRanker combines taste (30%), session (25%), two-hop graph (15%), context (10%), novelty (10%) and chronological transitions (10%), renormalizing absent signals. A 16-dimensional LinUCB model provides bounded exploration. Skip, recency and alternate-version penalties apply. The online baseline has explicit metadata relevance and history scoring; the local baseline uses artist, album, genre and nearby year. |
| Filtering | Stable recording identity uses valid ISRC or normalized title, credited artists and duration tolerance. Version markers keep alternate recordings distinct. Queue entries use unique IDs and retain intentional manual duplicates. Hidden tracks, excluded artists and recent recordings are filtered. Known incompatible languages are excluded for a seeded ranking. Diversity reranking reduces artist/album concentration and can relax caps for a small candidate pool. |
| Delivery | QueueEngine prefetches when no more than two manual/context tracks remain and fewer than six autoplay entries remain, targeting twelve upcoming entries. It appends suggestions and rechecks revision, current entry, source, availability and identity under serialized mutation. Repeat all/one and disable suppress refill; disable removes upcoming autoplay entries. Explicit manual queue entries are preserved. |
| Feedback | The playback service records outcomes; favourites, playlist adds, more-like-this and not-interested actions write explicit feedback. Only recommended outcomes and explicit feedback with a stored recommendation context update the bandit. |

## Active versus disconnected

ResonanceRepository is injected into the production local provider and OnlineDiscovery, and HomeViewModel invokes offline shelves. OnlineDiscovery builds online shelves. AutoplayDeckEngine is a standalone older deck used by JVM tests and the evaluation baseline; production autoplay uses QueueEngine plus the two providers. Online discovery has a deterministic fallback if Resonance is disabled or returns no result. There is no audio embedding or trained heavyweight model. Tempo, energy, mood and composer only contribute to the online baseline when provider metadata exists; the main ranker uses metadata, not measured audio characteristics. A language filter cannot infer the language of an untagged file. The bandit values are a deterministic exploration bonus and the logged softmax propensity is an approximation, not a randomized draw probability.

## Confirmed corrections

- Queue jump context previously contained unplayed intermediate items. Refill now uses actual played-entry IDs plus the current track.
- Failed and interrupted outcomes could contribute listening duration to taste and session graph. New failed/interrupted/zero-active-time observations are rejected and historical failure/interruption/pause observations do not contribute to taste and co-listening/transition edges. Transition edges also require matching sessions within 45 minutes.
- Local playlist graph previously connected every playlist member to a single synthetic local playlist. The existing cross-reference table now provides actual membership IDs, without a schema change.
- Recording deduplication occupied a recording slot before ranking, allowing input order to choose the representative. Eligible versions are now scored first, and deduplicated in descending rank order.
- Baseline online fallback ignored persisted negative track/artist exclusions and personalization disable still used positive history. Fallback now uses persisted exclusions, includes aliases of known excluded recordings, and strips history/favourite/playlist positive signals when disabled. Offline baseline omits positive history/favourite/playlist signals when disabled. Personalized online shelves are gated by the setting.

## Controlled tests and evidence

The first post-fix JVM checkout passed all 148 tests (zero failures, errors or skips). New controlled fixtures rank twenty distinct same-language tracks for Tamil and English seeds with no history, limited history and multilingual feedback, excluding known recent and negative tracks. The queue jump fixture proves A -> G sends only A and G in session context. Existing global autoplay tests cover ordered album context, manual insertion, bounded refill, restoration, exhaustion and catalogue failure. Existing meter tests distinguish buffering, active elapsed time and queue jumps. Existing Resonance tests exercise graph, explicit feedback, recording identities and ranking. The chronological synthetic benchmark measured precision@10 0.50, recall@10 0.167, NDCG@10 0.649, five distinct artists and zero repeats. The older deck baseline measured 0.10, 0.033, 0.073, nine distinct artists and zero repeats. Ranking 5,000 synthetic candidates measured p50 17.3714 ms and p95 63.1299 ms on the host. These are fixture measurements, not population-level relevance or production network latency.

Device tests and final build are in progress. Live catalogue test measures Tamil and English retrieval, language metadata coverage, artist/album diversity, unique recording rate and latency. The existing natural transition test uses actual Media3 streaming; migration fixtures cover database versions 1 through 6 upgrading to 7. Results will be appended after execution.

## Limitations

Candidate quality is bounded by provider metadata and catalogue availability. Explicit alternate versions are distinguished and penalized, but may appear when relevant and permitted. Recent exclusions are bounded rather than a lifetime ban. A small offline library may exhaust all eligible recordings and stop rather than loop. The score is a heuristic, and synthetic relevance is only a proxy for user judgement. The Android debug certificate used by earlier public preview APKs matches the local continuity key; a separate secure production signing key is not configured. No signing secrets belong in Git.

The initial concurrent Gradle gate on version 1.2.2 recorded one failure: the 5k rank latency fixture reached p95 134.5849 ms while release compilation and lint were active. Its relevance metrics were unchanged. The isolated JVM gate is rerunning without competing build tasks; the 100 ms threshold has not been changed.

The isolated version 1.2.2 JVM rerun passed all 148 tests in 41 seconds. Its 5,000-candidate p50 was 8.0372 ms and p95 was 16.5996 ms. The strict 100 ms limit passed without changing the test.

### Live catalogue metrics (API 35 emulator)

| Seed | Count | Known matching language | Unknown language | Distinct artist credits | Distinct albums | Retrieval + ranking |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Tamil, Vaseegara | 20 | 20 | 0 | 19 | 11 | 2,567 ms |
| English, Shape of You | 20 | 17 | 3 | 15 | 16 | 2,048 ms |

Both live Resonance cases passed, with zero duplicate recording identities and zero known incompatible-language tracks. Artist counts are distinct credited strings. The separate Media3 live catalogue test passed its natural-end autoplay transition and matching-language checks. The live English case had three missing language tags, so English language coverage was 85%; a listening-based relevance judgement was not collected. The final release assembly and lint passed in 3m 42s with zero errors, ten warnings and two hints. The release candidate has version code 5, min SDK 26, target SDK 37, and native libraries for arm64-v8a, armeabi-v7a, x86, x86_64. APK v2 signature and 16 KiB alignment passed. SHA-256: 5420224b5ab9801f0e132dc2b7b5fd4dfb6ce4bbf2fdcc6ae3fa6c008bf7dcf9.

The focused API 35 emulator run passed all seven tests in 336.901 seconds: both online autoplay checks, live service screen-off playback, database migration fixtures for versions 1–6, real Media3 queue projection, measured online playback analytics and offline MediaStore playback. No failures or skips. The network-outage run follows.

The airplane-mode checkout passed all three cases in 115.713 seconds: retryable stream failure, unified search retaining local results with visible retry, and actual offline MediaStore playback. Emulator airplane mode, Wi-Fi and mobile data were restored to their original state. The remaining instrumentation suite is running.

### Final regression polish

The remaining 34-case suite initially completed twelve tests and then exposed a duplicate artist row and a crash when a previous in-memory download test closed its database with a live download-manager observer. The artist merge now reconciles a name-only credit to a unique matching provider ID while preserving different provider IDs for genuine same-name artists. The download test shuts down its manager's coroutine before closing its temporary database. A dedicated JVM regression covers both unique and ambiguous artist names. All 149 JVM tests passed after this polish, with p95 16.3422 ms at 5,000 candidates. The final build and remaining device rerun are in progress.

The post-polish debug, AndroidTest, release assembly and lint gate passed in 7m 16s. Final release APK SHA-256 1780a43839ad87059d1b0e55691876fa6e6d399ef8386eaf4811ac808b47b2c4 supersedes the pre-polish hash above. Signature, compatibility and 16 KiB alignment were verified again; all four ABIs remain present.

The 23-case post-polish rerun passed 22 cases, including the corrected artist search, downloaded-track test, embedded artwork, multilingual live streaming, playlist persistence, Sound Studio, task removal and Recap PNG rendering. The remaining Recap navigation fixture asserted preview visibility before its asynchronous telemetry load finished. It was corrected to wait for the visible preview and enabled Save PNG action. The focused retry passed in 69.912 seconds. The instrumentation APK assembly passed in 1m 6s. Across the focused, outage, broad and corrected runs, all 43 distinct Android instrumentation test cases passed. The final production source was unchanged by the last fixture timing adjustment. The final 149 JVM tests and lint (0 errors, 10 warnings, 2 hints) passed. No physical-device test was executed in this checkout.

The staged public source tree was scanned for common private key and token patterns and forbidden credential/build artifact paths. No matches were found. The local unrelated HTML/Python scratch files and local-only checkpoint history were excluded from the publication tree. The public branch is based on the existing GitHub main history.

Final signed release installed in place on API 35 emulator. Cold launch Status: ok, MainActivity focused, 8393 ms. Installed package version code 5 / 1.2.2 and package flags confirm debugging is disabled.
