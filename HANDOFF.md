# CI Retry and Version Policy — Effective 2026-12-20

- **A red X / failed CI does not by itself justify increasing app versions.** Do not bump `versionName` or `versionCode` just to distinguish another CI attempt.
- Fix the failing code/test/workflow and push the repair while keeping the same intended mobile/TV candidate versions. Re-run CI until the exact current source SHA passes.
- Increment versions only when deliberately cutting the next app/TV candidate or release for a new intended product/source revision—not because the prior validation attempt failed. Keep mobile and TV version tracks independent, and bump each only when that deliverable is intentionally advanced.
- **Never publish a formal Release while its exact-SHA CI or signing/package validation is red.** A failed build must not cause a tag or APK release.
- The older log entries below record what happened at the time; any historical statement that every CI fix must bump versions is superseded by this policy.

---

## 2026-12-20 — Home-feed RAM body prewarm and first-frame smoothness

- Mobile candidate: 0.1.45 / versionCode 46; TV candidate: 0.1.41 / versionCode 42. These version bumps represent the intended playback/prefetch revision, not a CI retry.
- Default Playback Lab enables a bounded 256 MiB RAM byte cache with two upcoming home-feed body targets and a 4 MiB prefix cap per target; the RAM cache itself stays off disk for CENC media.
- Protected-feed body warming is serialized through the shared proxy mutex. It may borrow the Core proxy only when the current protected episode's complete resource is already resident in RAM (or the foreground resource is clear HTTPS). Cancellation closes the in-flight RAM-prefetch DataSource and performs proxy cleanup under NonCancellable so a cancelled native start cannot leave a proxy session orphaned.
- Content-Range totals are retained by the RAM data source, so a bounded 206 prefix warm preserves the full media length for later reads. Prewarmed variants remain reusable for four minutes to improve reverse swipes.
- Startup lookahead waits until the selected feed card has a real first frame or has failed. Danmaku fetches are delayed until 800 ms after the feed first frame, and the loading spinner is debounced by 350 ms while the cover remains opaque until first frame.
- The diagnostics now retain HOME_FEED_* and HOME_COLD_START_* milestones, including the CENC/clear body-warm byte count and elapsed time, plus the full-RAM proxy-release milestone. Core provenance is embedded in formal release assets.
- Unit tests cover Content-Range total-length parsing, warmed-work accounting and default RAM/body-depth settings. Exact-source Android CI and signed Release checks must pass for the candidate SHA; physical-device acceptance remains pending until a fresh detailed log shows CENC warm bytes and `proxy_deferred; cachedStartBytes=true`.

---

## 2026-12-20 — Mask-safe launcher icon release

- Mobile v0.1.44 / versionCode 45; TV v0.1.40 / versionCode 41.
- The adaptive launcher foreground uses a 16dp inset on all four sides; legacy launcher icons use 6dp. Phone and TV share the corrected resources.
- Android CI validates the adaptive/legacy resource references and inset values. The pre-release icon fix passed exact-source CI on SHA `0621d849ad10c757c205b7d666c7d2030d446441` ([run](https://github.com/xiaobei206/beixiaoguo-android/actions/runs/50623478909)).
- Formal publishing now waits for Android CI to complete successfully for the exact source SHA, then separately verifies signed APKs and package signatures before creating a Release.

---

## 2026-12-20 — In-app updater and signed-install fallback

- Mobile 0.1.41 / versionCode 42; TV 0.1.37 / versionCode 38.
- Added stable numeric Release selection and per-release update JSON validation; incomplete Releases without metadata are skipped.
- The updater downloads the mobile APK from h.henhei.win first, falls back to the official Release asset, reuses only SHA-256-verified cache entries, enforces the 200 MiB ceiling, and installs via PackageInstaller with explicit user action on Android 12+.
- Added unknown-source permission continuation on resume, persisted install state/confirmation intents, status broadcasts, and verified-APK/system-installer/browser fallbacks.
- Release workflow now emits and uploads `beixiaoguo-android-v<version>-update.json` containing both app version codes and each APK SHA-256.
- Manual update checks show feedback; a one-time startup check stays silent unless an update exists. Player More also exposes “检查更新”.
- Do not mark the updater verified until current SHA CI passes and the signed release pipeline uploads metadata.

---

## 2026-12-20 — RAM cache regressions and Playback Lab schema v9

- Mobile 0.1.37 / versionCode 38; TV 0.1.33 / versionCode 34.
- Fixed PlaybackMediaCache.wrap() to use playbackResourceKey() for every protected loopback request regardless of ramOnly.
- Preserved configured forward RAM cache windows on transitions and configuration changes; the default derives from resource depth plus enabled media-prefetch depth.
- RamCachingDataSource no longer lets bounded-range EOF or an EOF before a recorded total shrink cached resource length.
- Playback Lab JSON/store schema is v9, migrates v7/v8, expands RAM to 64–8192 MiB and resource depth to 1–20, and adds the home-feed/cold-start parameters. Preset media-prefetch depths are no longer hardcoded to zero.
- Tests cover stable CENC keys, expanded bounds, v9 roundtrip, and preset values. Release remains blocked until exact-SHA CI is green.

---

## 2026-12-20 — CI test syntax fix

- Mobile 0.1.36 / versionCode 37; TV 0.1.32 / versionCode 33.
- Fixed the missing closing parenthesis in `RamByteCacheTest.directBuffersAndExactCoverage`. The adjacent-range assertion remains 8 bytes.
- Launcher icon is now layered: transparent object foreground + light circuit background, with Android adaptive icon and legacy fallback resources. About dialog renders the layers separately.
- CI artifact: `beixiaoguo-android-mobile-v0.1.36-TV-v0.1.32-ci`. Release remains blocked until CI is green.

---

## 2026-12-20 — Launcher icon correction and RAM interval test

- Mobile 0.1.35 / versionCode 36; TV 0.1.31 / versionCode 32.
- v0.1.32 used a single full-square bitmap as both icon and roundIcon; Android inset/masked the image a second time, shrinking the subject and showing an extra white frame.
- Added separate transparent foreground and pale circuit background, with proper adaptive-icon resources for Android 8+ and two-layer fallback resources for older Android.
- About/Program Information draws the two layers directly; it no longer displays the launcher bitmap as a nested icon.
- Fixed the adjacent-range unit assertion: [4,8) + [8,12) merges; reading 8 bytes from offset 4 yields 8 bytes.
- CI artifact: `beixiaoguo-android-mobile-v0.1.35-TV-v0.1.31-ci`. Do not publish before exact-SHA CI and signing checks pass.

---

## 2026-12-20 — CI repair: PlaybackLabStats RAM device fields

- Mobile 0.1.34 / versionCode 35; TV 0.1.30 / versionCode 31.
- Fixed the compile contract: `PlaybackMediaCache.snapshot()` reports physical total and available memory, so `PlaybackLabStats` must declare both `deviceTotalMemoryBytes` and `deviceAvailableMemoryBytes`.
- CI artifact: `beixiaoguo-android-mobile-v0.1.39-TV-v0.1.35-ci`.
- Historical note: this entry reflects the prior per-fix versioning approach. It is superseded by the CI Retry and Version Policy at the top; a red X does not trigger another version bump.

---

## 2026-12-20 — Mobile v0.1.33 / TV v0.1.29 — off-heap RAM and adaptive memory budget

- Mobile 0.1.33 / versionCode 34; TV 0.1.29 / versionCode 30.
- RAM media bytes use 512 KiB DirectByteBuffer chunks. Per-chunk coverage is represented by sorted merged byte intervals, so a cache hit only returns contiguous, explicitly-covered bytes; holes go to upstream.
- RAM cap is derived from ActivityManager.MemoryInfo: devices up to 6 GiB use min(target, total×12%, available/4, 384 MiB); larger devices use min(target, total/4, available/2). UI-hidden alone is ignored; actual trim events reduce budgets in stages.
- Playback Lab schema 9 and expanded preset values retain older mobile/Wi-Fi profiles and migration behavior. Further home-feed UI and cold-start changes must advance the versions again before release.
- Asset naming remains project/target/version-specific; CI artifact must be beixiaoguo-android-mobile-v0.1.33-TV-v0.1.29-ci.
- Every source/config change advances affected versions; Gemini's “keep version” text does not override this.

---

## 2026-12-20 — Mobile v0.1.32 / TV v0.1.28 — branded app icon

- Mobile `0.1.32` / `versionCode 33`; TV `0.1.28` / `versionCode 29`.
- Use the supplied light-background cybernetic fruit/play emblem as `mipmap-nodpi/ic_launcher.webp` in both apps. It is uniformly scaled and centered on a 256×256 light canvas, with no cropping and enough margin for launcher masks.
- Both manifests set `android:icon` and `android:roundIcon` to `@mipmap/ic_launcher`, so the launcher, recent-apps task header, and Android Settings app-info icon share the new artwork. The in-app About dialog also uses this resource instead of the former gold star.
- Publish after exact-source Android CI passes.

---

## 2026-12-20 — Mobile v0.1.31 / TV v0.1.27 — versioned release asset names

- **Versions:** mobile `0.1.31` / `versionCode 32`; TV `0.1.27` / `versionCode 28`.
- **Release asset naming:** signed APKs use `beixiaoguo-android-mobile-v<mobile-version>.apk` and `beixiaoguo-android-TV-v<tv-version>.apk`; checksum assets carry the same project/target/version identity. CI debug APKs use the same names plus `-debug`. Never publish generic Gradle output names as final assets.
- **Historical release asset refresh:** a main-branch commit message containing `refresh-release-vX.Y.Z` makes Release check out that exact existing tag, remove previous generic APK/checksum asset names, then upload the same tag source under descriptive filenames. It does not alter the historical tag or app version.
- **Cross-project naming:** names include the project slug, implementation lineage if product labels overlap, platform/target, and that target’s own version. Avoid collisions with siblings based on OpenHongGuo.
- **CI:** artifact name is `beixiaoguo-android-mobile-v0.1.31-TV-v0.1.27-ci`. Verify the version-bumped source CI before creating `v0.1.31`.
- **Version policy (superseded):** the prior rule to bump on every source/config/workflow modification is retired. Follow the CI Retry and Version Policy at the top: fix and retry the same intended app versions after a failed CI.

---
## 2026-12-20 — Mobile v0.1.29 / TV v0.1.25 release candidate

- **Versions:** mobile `0.1.29` / `versionCode 30`; TV `0.1.25` / `versionCode 26`.
- **Historical release/version rule (superseded):** the previous blanket version-bump rule is retired. Failed CI attempts and their fixes do not alone advance app version numbers; follow the CI Retry and Version Policy at the top. Deliberate product revisions/releases still use monotonically increasing versions.
- **Core pin alignment:** Debug CI now builds the same official Core v1.0.1 source SHA (`463e4e5fb2c41b5df91c77cb6618d85177f4add4`) as the formal release workflow instead of the older PR #20 candidate SHA.
- **This revision:** four short-drama feed channels only, restored unsupported channels normalize to `推荐`, CENC RAM keys are stable across random loopback ports, transition queue cancellation is limited to teardown paths (not ordinary pause/prewarm callbacks), and release workflow supports manual dispatch, keystore type auto-detection, existing-asset refresh, and temporary-keystore cleanup.
- **Validation:** CI for prior source commit `d787956583ff7a8d94105f4a9b93ac6637041c13` passed. The version-bumped/Core-pin-aligned revision must pass its own CI before publishing v0.1.29.

---

## 2026-12-20 — Mobile v0.1.28 / TV v0.1.24 playback and UX candidate

- **Versions:** mobile `0.1.28` / `versionCode 29`; TV `0.1.24` / `versionCode 25`. This is a `main` debug candidate, not a formal release tag. The formal Android Release workflow pins Core v1.0.1 via `scripts/fetch-core-aar.sh` and verifies the release's `SHA256SUMS.txt`; debug CI remains on its separate immutable Core candidate SHA.
- **Mine menu:** reduced to nine short entries; backup export/import now share one dialog. Anonymous-device replacement is confirmed and explicitly preserves local favorites, follows, viewing history and progress. Decoder details and full DEBUG TXT export live in Diagnostics Center.
- **Player menu:** playback-only entries, with inline subpages for speed, quality and sleep timer. Receiver/inbox/reset/system actions were removed from the player menu. Playback-error overlay has shortcuts to Diagnostics Center and confirmed anonymous-device replacement. Clock/battery is in the top row; the old floating clock badge and detached legacy stats panel were removed.
- **Playback Lab schema v8:** persists transition mode and queue/prefetch knobs; legacy config defaults to classic transitions. UI exposes RAM budget, back-cache window 0–50 episodes, media prefetch toggle/depth 0–50, per-episode cap and runtime status. Stats for nerds includes transition status, switch-to-first-frame latency, RAM cached episode count/bytes and actual body-prefetch byte count.
- **Protected-media boundary:** CENC/Core loopback media may be tee-cached in process RAM only. Protected bytes never use Media3 `SimpleCache`/disk, and `X-BXG-Capability` is never persisted or intentionally logged. Cache keys include episode/variant scope; memory pressure calls evict RAM chunks (normal `UI_HIDDEN` alone does not wipe the cache). `largeHeap=true` adds heap headroom but does not bypass bounded RAM budget enforcement.
- **Media prefetch:** body prefetch only runs for HTTPS variants with no authorization/cookie/proxy-authorization/`X-BXG-Capability`/`X-API-Key` headers and skips protected streams; its byte counter reflects bytes actually read. Full-body mode caps unknown-length resources at 1 GiB. This is not offline episode downloading.
- **Episode transition modes:** classic remains the default. Queue mode can put a prepared clear, direct HTTPS next episode into the same ExoPlayer timeline. CENC/proxy or credential-bearing streams fall back to safe single-proxy pre-resolution and classic switching. The `DUAL_RELAY` setting is currently a truthful single-player fallback/status mode, **not** a second ExoPlayer or true dual-render/handoff implementation. Cross-season queue pre-arrangement is not implemented; existing cross-season resolution remains in charge.
- **Cold-start feed:** last successful channel feed cards (up to 24 metadata-only entries) are stored locally and painted before background refresh. The cache does not store episode URLs, stream headers or credentials and does not promise offline playback/details.
- **Codec fallback and switch timing:** remembers a manually selected quality, prefers same-resolution AVC/H.264 when decoder recovery is needed, and does not overwrite user quality preference during temporary fallback. Switch-to-first-frame timing is exposed in the player snapshot and diagnostics UI.
- **LAN relay hardening:** NSD discovery holds a `MulticastLock`, releases it on stop, advances past stalled `resolveService` after 4 seconds, rejects stale callbacks after timeout, and TCP-probes old TVs missing TXT metadata with a bounded 2-second `device_info` request. Common iPhone 11–17 hardware identifiers are mapped to readable model names. TV diagnostics use `BuildConfig.VERSION_NAME`; duplicate Wi-Fi permission declarations were removed.
- **Tests added/updated:** Playback Lab schema-v8 migration/bounds, RAM LRU memory-pressure trim/episode variant scope, AVC fallback order and iPhone hardware-name mappings. CI on prior commit `660cc4e944615e806ad8dc35c0643b6e0899fc5e` passed unit tests and both APK builds; CI for the latest queue-ordering commit and this HANDOFF update must be checked separately before treating the final candidate as green.
- **Acceptance still required:** install the final mobile/TV APKs on the target phones/TVs, verify real CENC seek/replay RAM hits without any disk writes, observe queue fallback/first-frame metrics, and test old-TV NSD/TCP probing on actual hardware. No physical-device run is claimed here.

---

---

## 2026-12-19 — v0.1.26 diagnostic center / Build 19 candidate

- Mobile: `0.1.26` / `versionCode 27`; TV: `0.1.22` / `versionCode 23`.
- Fixed feed surface churn: repeated Compose updates now no-op for the same `TextureView`; external PlayerView takeover invalidates the cached surface reference.
- Diagnostics now tracks Coil cover load source/errors, catalog cover URL scheme/HEIC distribution, home feed play/surface milestones, bounded auto-findings, and a six-step active health probe.
- Compact reports are capped at 48 KiB; detailed reports at 512 KiB; session rotation is capped at 512 KiB × 4. Fast successful 206 responses fold into host/path-hash counters; failures, non-206 and slow responses stay in event logs.
- Mobile UI entry points include the feed, empty feed state, Mine menu and player tools. TV has a compact self-check panel and LAN sender to the phone diagnostic inbox service.
- LAN protocol uses existing `_kaixinguo-diagnostic._tcp.` receiver protocol v1. No extra runtime dependency was added.
- This is a Debug candidate. Formal Android Release remains pinned to Core `v1.0.0`; physical-device playback/image acceptance remains pending until reports are collected from real devices.

---

## 2026-12-18 — v0.1.24 protocol-v1 playback acknowledgement

- Align phone receiver with protocol v1 `device_info/device_info_ack` and `play/play_ack` metadata; device-info checks do not trigger playback.
- Do not report success when a request is merely accepted. The receiver waits for the local playback engine to enter `playing`, and returns failure/timeout for unresolved playback; duplicate transfer IDs return `accepted=false`, `state=duplicate`.
- Sender validates `play_ack`, transfer ID and device ID, and treats non-`playing` state as failure even if an old peer incorrectly sets `accepted=true`.

---

## 2026-12-19 — v0.1.25 audit remediation and Core candidate

- Mobile: `0.1.25` / `versionCode 26`; TV: `0.1.21` / `versionCode 22`.
- Debug CI rebuilds the Rust Core AAR from exact SHA `5fc3cd6f21a714df792ed417899502f2b732c705`. Rust Fast CI passed after the legacy clear-metadata regression test.
- Formal Android release remains pinned to Core `v1.0.0` and its immutable AAR/NOTICE hashes until an authorized Core release artifact is produced; a Debug candidate is not a formal Core release.
- Changes: feed resolve cancellation avoids aborting unrelated catalogue requests; foreground playback outranks prewarm; feed uses TextureView with retry; null/cursor parsing and search continuation are bounded; search history can be cleared; phone offers local-library backup; speed/autoplay settings persist; handoff includes sender metadata, pauses local playback, filters self-discovery and avoids resuming on an unknown outcome; TV diagnostics and resume bounds.
- CI does not prove playback on physical devices; no physical-device pass is claimed.

# HANDOFF — Beixiaoguo Android

这是下一次 GPT 对话的根目录接力入口。新对话先读本文件，再读 docs/HANDOFF.md；必须从当前 main HEAD 和匹配的 CI 重新确认状态，不要依赖旧对话中的代码包或推测。

## 仓库与执行约定

- 仓库：https://github.com/xiaobei206/beixiaoguo-android
- 主分支：main。每个任务先读取实际 HEAD SHA 和同一 SHA 对应的最新 Actions run。
- 用户希望直接完成源码修改、回归测试和构建验证，不要只写规划，不要要求重复提供已经给出的日志。
- 所有代码修改后核对 Unit tests、Build mobile and TV APKs、Upload debug APKs。当前 SHA 的 CI 未绿不得称构建通过；旧 SHA 绿灯不能代替新 SHA。
- CI 通过不等于真机通过；Xiaomi / Huawei 设备结果必须有真实设备操作或诊断记录支持。

## Core 固定项

- 当前 Android 集成 beixiaoguo-core-rust v1.0.0。
- Android AAR SHA-256：15deee2ac5867ef2c8094ca83f94c5bc2348e3ddb99a6944055b8609eaad0cc5。
- 下载和校验脚本：scripts/fetch-core-aar.sh。
- 构建使用仓库 Gradle Wrapper：./gradlew --no-daemon testDebugUnitTest，以及 ./gradlew --no-daemon :app-mobile:assembleDebug :app-tv:assembleDebug。
- 外部明文 HTTP 视频默认拒绝，只允许 HTTPS 媒体与 Core loopback 代理；不可全局打开 cleartext。
- 不将旧 Go Core 与 Rust Core 同时打包。Core 版本/Tag/AAR 都按不可变版本处理。

## 必读源码与文档

1. core-domain/src/main/java/com/beixiaoguo/domain/CoreCatalog.kt — 推荐/榜单/新剧目录 JSON 解析、分集解析、本地收藏。
2. core-player/src/main/java/com/beixiaoguo/player/CorePlaybackEngine.kt — ResolvePlayback、流地址、代理、Media3 起播和诊断。
3. app-mobile/src/main/java/com/beixiaoguo/mobile/MainActivity.kt — 推荐 VerticalPager、榜单、新剧与单一播放入口。
4. app-tv/src/main/java/com/beixiaoguo/tv/TvActivity.kt — 电视端焦点、控制栏与播放宿主。
5. docs/CORE_INTEGRATION.md、docs/FEATURE_MATRIX.md、docs/P0_DEVICE_VALIDATION.md、docs/HANDOFF.md。
6. docs/GEMINI_REVIEW_PROMPT.md — Gemini 必须审查当前源码与当前 HEAD 对应 CI。

## 当前 P0 实机故障

设备 Xiaomi 24122RKC7C，Android API 37；APK 显示 Core v1.0.0 / ABI 1。

- 推荐页打开后为空，显示重新加载。
- 榜单报 beixiaoguo:catalog.rank_groups.tress:protocol，且 UI 还显示暂无榜单内容。
- 新剧页能显示条目但点击播放失败。
- 旧诊断只有 Terminal failure、layer=UNKNOWN、errorType=IllegalStateException；旧包没有足够的阶段信息。

## 榜单根因线索（已检查固定 Core v1.0.0 源码）

xiaobei206/beixiaoguo-core-rust 的 v1.0.0 中 crates/core-protocol/src/catalog.rs 的 preflight_rank_groups_tree 对整个响应 JSON 树设 512 个节点预算，超限映射 catalog.rank_groups.tree protocol error。Android 对该已知错误暂时回退到 Core v1.0.0 接受的数值默认 cell_id 7224069876808155173，并显示“经典榜（临时入口）”。golden fixtures 里的 book_rank_week / 2 是 rank_algo，不是 row 请求需要的数值 cell_id，不能原样复用。不要把临时 fallback 写成永久 Core 修复，也不要把网络失败都回退成静态榜单。Core PR #17 已针对该限制提高预检节点预算至 16,384、深度至 32，并保持 8 MiB 响应上限和 100 项分类输出上限。当前 Debug 测试分支会直接编译该 PR 的固定 SHA；正式 Release 仍保持 v1.0.0。必须以真实上游榜单响应和设备结果确认是否消除 fallback，不能把 CI 合成测试当作真机通过。

## 代码修复目标与诊断要求

- 首次没有已看记录时，推荐过滤器返回空不能抹掉有效原始推荐列表；首屏无条目但有游标时最多尝试 3 页；加载中不提前展示重新加载。
- 榜单错误与“暂无榜单内容”不可同时展示。fallback 状态须可见，榜单内容仍由 Core 查询。
- WorkDetail.diagnosticSummary 只记录详情 JSON 字节数和 SHA-256；不得将千集详情 JSON 再打印进 play_start 事件。
- 播放日志需保留 Stage=play_start、resolve_playback、parse_variants、proxy、media_source 和 exo_prepare；Terminal failure 要含 stage、异常类和有界错误 message。
- DEBUG TXT 必须脱敏签名参数、身份标识、Cookie、token 和密钥；媒体 Range/206 请求保留 host、path 哈希、Range、状态、字节数、Content-Range、缓存状态和时延，但不再重复打印长签名 URL 与完整 CDN 响应 Header。
- 详情数组/分集 ID、stream URL、proxy URL 要兼容 Core 常见字段；明确处理 success=false / ok=false。

## 新对话的操作步骤

1. 读取当前 main HEAD SHA、最新 Actions run URL、每个关键 step 结论。
2. 查完上述源码后，安装当前 SHA 对应 run 的 Debug APK 到 Xiaomi 设备复验推荐、榜单、新剧和播放。
3. 仍失败时使用最新完整 DEBUG 诊断（原始 URL、Core JSON、异常消息均未脱敏），按最后的 Stage 确定失败点；不要凭一行 IllegalStateException 就判定解码问题。
4. 修复期间补回归测试，并确认最新 SHA 的 CI 三个关键步骤全绿；提供准确 run URL 和 APK artifact 入口。
5. Core 永久修复只能走新的不可变 Core 发行版本；不要覆盖 v1.0.0。

## 尚未完成/不得宣称已验收

真实媒体磁盘缓存、自定义 FFI DataSource、实际 1080p 预热下载、多源独立适配器、跨设备观看进度同步、正式签名 Release，以及 Xiaomi/Huawei 真机兼容性仍需另行实现或验收。

## Core PR #17 Android 临时测试接入（2026-12-12）

- Core PR #17：https://github.com/xiaobei206/beixiaoguo-core-rust/pull/17
- 精确源码 SHA：d620fa71552f673dfcc761b68631672db0c4652f
- Core 精确源码 Release SDK CI：https://github.com/xiaobei206/beixiaoguo-core-rust/actions/runs/48987795583
- Debug CI 用 scripts/fetch-core-pr17-aar.sh 从该 SHA 重新编译 AAR，拒绝分支漂移；并生成同 SHA 的 Cargo license/NOTICE 清单。
- 每次 APK 内嵌 CORE_BUILD_PROVENANCE.txt；Mobile 启动时把它写入完整 DEBUG TXT，包含 Core 源码 SHA、实际 AAR SHA-256、NDK 与工具链信息。
- Mobile/TV 当前测试版本为 0.1.4 / versionCode 5（Build 5）。线程测试的断言已改为接受 coroutine debug 后缀；Android 正式 Release workflow 继续使用原 v1.0.0 下载脚本，不受本次 Debug 测试 pin 影响。
- 尚未完成：PR17 AAR 在 Android CI 下的实际重编译、APK 安装与真实上游榜单/播放真机验证。

## 2026-12-12 DEBUG 导出线程修复

- 已定位：SettingsPage 在 `withContext(Dispatchers.IO)` 内求值 `engine.diagnosticsSnapshot()`，而该函数读取 ExoPlayer 的 `player.playbackState/currentPosition/currentTracks` 等主线程对象，触发 Player accessed on the wrong thread。
- 修复：先通过 `Dispatchers.Main.immediate` 捕获完整 Player/Tracks 快照，再把纯字符串交给 `PlaybackDiagnostics.exportToDownloads`；文件写入由该函数内部的 Dispatchers.IO 完成。
- `CorePlaybackEngine.diagnosticsSnapshot()` 标注 `@MainThread`；新增独立 dispatcher 回归测试验证快照采集与后台导出分属两个线程。
- Mobile/TV 测试版本升级到 0.1.3 / versionCode 4；Core PR #17 的固定 SHA 和正式 Release v1.0.0 路径保持不变。


## 2026-12-13 Build 9 — superseded candidate (do not use for P0 validation)

- Android test branch: `fix/spade-openhongguo-build9-20261213`; app version `0.1.8`, versionCode `9` for both mobile and TV.
- Superseded: an APK was built from the pre-final Clippy-clean Core pin `23acc11c34fe3859392fe355bb26d2f761dc6240`; do not use that artifact for P0 playback validation.
- Core validation PR: [#20](https://github.com/xiaobei206/beixiaoguo-core-rust/pull/20), exact source SHA `23acc11c34fe3859392fe355bb26d2f761dc6240`, source branch `fix/spade-openhongguo-parity-diagnostics-20261213`. The Android CI fetches this immutable SHA and embeds it in `CORE_BUILD_PROVENANCE.txt`.
- The Core patch adds the live Spade regression vector from `xiaobei206/openhongguo/internal/drm/spade_test.go`, aligns Base64 behavior with that SDK, and logs only failure-stage codes and encoded/derived character counts. It never logs wrapped Spade material or derived key contents.
- Build 9 also makes diagnostic redaction idempotent: placeholders no longer acquire extra closing brackets, and URL sanitization preserves semicolon-separated fields such as `timeoutMs=15000`.
- Build 8's fail-closed behavior remains in place. Build 9 is not considered playback-fixed until an authorized stream yields `cenc_proxy_decryption_armed=true`, `cenc_registered_url_count > 0`, and the player renders its first frame.
- Official Android Release remains pinned to Core `v1.0.0`; this is a debug-only test APK. Do not infer real-device success from CI.


## 2026-12-13 Build 10 — Openhongguo Spade arithmetic fix + diagnostics (superseded by Build 11)

- Android app version: `0.1.9`, versionCode `10` for both mobile and TV. The Android branch keeps its historical name `fix/spade-openhongguo-build9-20261213`; the uploaded artifact is Build 10.
- Exact Core source pin: [Core PR #20](https://github.com/xiaobei206/beixiaoguo-core-rust/pull/20), SHA `94346ae598d6dd9cae32d4a6b4c53cff14a5660c`, branch `fix/spade-openhongguo-parity-diagnostics-20261213`. Android CI fetches this immutable SHA and embeds it in `CORE_BUILD_PROVENANCE.txt`.
- Confirmed P0 fix: Rust now calculates Spade output length using `raw.len() + 0x2f - marker` with checked addition/subtraction, matching the expression in our maintained `xiaobei206/openhongguo/internal/drm/spade.go`. The prior Rust order tried `raw.len() - marker` first and underflowed for the live vector (`37 - 50 + 47 = 34`).
- Live regression vector matches the openhongguo expectation: derived hex `1be760855c48a8c86000eeb8c5bb1010`, version `1`, AES-128 length 16 bytes. Core Rust Fast CI and Rust 1.85 MSRV build/tests passed for this exact source. The mobile-bindings build and release-package verifiers are still tracked separately.
- Safe diagnostics distinguish Spade decoding/marker/output failures from final AES-128 length mismatch; only failure-stage labels and encoded/derived character counts are logged. Wrapped key material and derived key contents are never logged.
- Build 10 includes the repeat-redaction fix and semicolon-preserving URL sanitization tests. Official Android Release remains pinned to Core `v1.0.0`; this is a debug-only test package.
- Device acceptance remains pending: require `cenc_proxy_decryption_armed=true`, `cenc_registered_url_count > 0`, proxy Range activity, and a rendered first frame. CI success alone does not prove a live stream plays.


## 2026-12-13 Build 11 — compact DEBUG TXT without losing media diagnostics (current candidate)

- Mobile and TV version: `0.1.10`, `versionCode=11`; artifact: `beixiaoguo-android-build11-debug-test-build`. Core remains pinned to exact Rust Spade candidate SHA `94346ae598d6dd9cae32d4a6b4c53cff14a5660c`; this is a diagnostic-output-only app change, not a Core or release-pin change.
- The uploaded Build 10 TXT is 2,584,619 bytes with 1,492 lines. It has 632 `HTTP_REQUEST` and 632 `HTTP_RESPONSE` lines; 603 request/response pairs are media transfer. Those media response rows alone occupy about 1.72 MB because each small Range fetch repeats full CDN response headers.
- Build 11 logs media requests as compact structured events: method/host/path hash/requested Range on request; status/elapsed/content type/Content-Length/Content-Range/Accept-Ranges/cache state/received bytes on response. Full response headers and long signed media URLs remain in the actual response used by Core, but are not duplicated into TXT.
- `Stage=play_start` records detail payload size and SHA-256 rather than raw detail JSON. The separately exported PlaybackSnapshot passes through URL/credential sanitization, including Variant URLs.
- Regression tests cover compact media classification, Range metadata, absence of raw detail JSON in play-start diagnostics, and redaction of signed Variant URLs. **Exact-source CI passed** on SHA `e5aaafdd5f5184fa246c29587443f192cd85a58f`: [Android CI run #49101510252](https://github.com/xiaobei206/beixiaoguo-android/actions/runs/49101510252), including Core AAR build, unit tests, mobile+TV APKs and artifact upload. The first attempt #49101057292 failed at Kotlin compilation due to a duplicate local variable; this was corrected by renaming the response-scoped variable before the successful run.

- **Verified Build 11 artifacts:** Actions artifact #16671440595, `beixiaoguo-android-build11-debug-test-build.zip`, 47,635,426 bytes, ZIP SHA-256 `1b0cc2b80a23f84646b9dd83a5ff8a5d4f11b7ae68c2ec8d97602d7f3cbe50e0`. Mobile APK 25,541,925 bytes, SHA-256 `f0b6c4b134af31cfc14f0957bb5a4fc69200e54870e3504eaf2662e5ba7806f8`; TV APK 26,292,192 bytes, SHA-256 `caf7a7dab246fa91045c03c0cf73faaac82edb25903647888a319decf1a1c660`. Embedded Core SHA remains `94346ae598d6dd9cae32d4a6b4c53cff14a5660c`; AAR SHA-256 `0c936ea910fa1b067ea5f6dc2873fd5969e03d12cff63cd6757b0405be44aa7d`.
- **Acceptance boundary:** this CI proves build and deterministic tests only. Compact output size has not been measured on a new live session yet; install Build 11 and export another TXT to compare. Real encrypted-stream playback still needs separate device validation.
