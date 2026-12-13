# Rust Core integration

## Official Android release path

- The existing formal Android Release workflow remains pinned to the published Core v1.0.0.
- Its existing downloader and checksum guard remain unchanged: scripts/fetch-core-aar.sh.
- Core v1.0.0 AAR SHA-256: 15deee2ac5867ef2c8094ca83f94c5bc2348e3ddb99a6944055b8609eaad0cc5.
- Do not overwrite or mutate the v1.0.0 artifact.

## Temporary Android Debug test path — Core PR #17

The Android CI workflow for the current test branch builds Core directly from the exact, unmerged PR source. It does not download a mutable branch artifact and does not require Core PR #17 to be merged or released.

- Core PR: https://github.com/xiaobei206/beixiaoguo-core-rust/pull/17
- Fixed source ref: fix/catalog-rank-groups-tree-budget-20261212
- Required source SHA: d620fa71552f673dfcc761b68631672db0c4652f
- Upstream exact-source SDK CI: https://github.com/xiaobei206/beixiaoguo-core-rust/actions/runs/48987795583
- Debug-only build script: scripts/fetch-core-pr17-aar.sh
- Android NDK: 27.2.12479018
- Packaged ABIs: arm64-v8a and x86_64

The script clones the pinned ref, rejects any SHA mismatch, runs bindings/android/build-aar.sh, verifies both JNI/native libraries for both ABIs, generates the Core license/NOTICE inventory from the same source SHA, and records the resulting AAR and NOTICE SHA-256 values in .build/core-build-provenance.txt. The provenance file is also embedded in both app APKs; the Mobile DEBUG TXT exporter records it at app startup.

The debug APK CI artifact contains the Mobile and TV APKs, the built AAR and the build provenance. The Mobile test version is 0.1.2 (versionCode 3); TV is also version 0.1.2 (versionCode 3).

This is a temporary test-only pin. The Android formal Release workflow is deliberately not switched to PR #17. No Core PR merge, Core tag, Core Release, or Android Release is performed by this path. Do not describe CI build success as physical-device or live-upstream acceptance.

## Host callback

AndroidHttpHostCallbacks only implements the low-level HTTP exchange contract of the Core Host API:

- Supports HTTP/HTTPS and does not automatically follow redirects.
- Passes Core-provided method, headers, body and timeout through.
- Applies a hard response-body limit; response status, headers and body are returned to Core for business interpretation.
- sign() and registrationEncode() return null, selecting the built-in Rust V103 implementation.
- cancelAll() attempts to disconnect active HTTP requests; close() closes the adapter and cancels active connections.

Host callbacks must support concurrent calls from multiple native workers. Do not rewrite signatures, registration responses, catalog results or playback resolution results inside callbacks.

## Integrated Core API

- discoverCatalog(channel, cursor)
- searchCatalog(query, cursor, pageSize)
- searchSuggestions(prefix)
- mergeSearchSuggestions(requestJSON)
- filterForYouFeed(requestJSON)
- getSeriesDetail(seriesID)
- resolvePlayback(episodeID, optionsJSON)
- startMediaProxy(url) / stopMediaProxy()

JNI/Core blocking calls must run on an IO dispatcher, not the Compose main thread.

## Protected media proxy

- Only resources returned by Core with protected=true may attempt to start the proxy; the app must not guess or forge X-BXG-Capability.
- The capability returned by startMediaProxy() stays only in an in-memory request header. Do not write it to logs, preferences or analytics events.
- Call stopMediaProxy() when switching episodes/sources or ending a session.
- Unsupported encrypted layouts must fail explicitly in Core; the app must not report an unsupported layout as successfully handled clear media.

## Client constructor profile argument

The second argument of BeixiaoguoClient.newClient(deviceJSON, profileJSON, hostCallbacks) is an optional initial profile JSON string, not a local file path. An empty string selects the Core default initial profile. Do not pass context.filesDir. Core persistence must follow the actual Rust Core storage contract; do not guess a path.
