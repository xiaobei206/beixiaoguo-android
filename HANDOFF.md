## 2026-12-20 — v0.1.28 / TV v0.1.24 UI cleanup candidate

- Mobile candidate: `0.1.28` / `versionCode 29`; TV candidate: `0.1.24` / `versionCode 25`. This is a main-branch debug candidate; no formal release tag is moved here.
- Mine menu is reduced to nine short entries. Backup export/import is one dialog; anonymous-device replacement requires confirmation and explains that local favorites, follow-ups, history, and progress are retained.
- Player menu is playback-focused, with a menu-internal sleep-timer page. System diagnostics receiver/inbox and anonymous-device actions are removed from that menu; the failure overlay offers diagnostic and reset shortcuts. Clock/battery is inline with the top row.
- Decoder details and full debug export are consolidated in Diagnostics Center. The unused detached clock badge and legacy stats panel are removed. Duplicate TV Wi-Fi permissions are removed and TV diagnostic sends use `BuildConfig.VERSION_NAME`.
- `largeHeap=true` provides heap headroom but does not override the runtime RAM-cache budget. CI is the acceptance gate for this candidate.

## 2026-12-19 — v0.1.27 feed deadlock, diagnostic and search protocol fixes

- Mobile: `0.1.27` / `versionCode 28`; TV: `0.1.23` / `versionCode 24`.
- **Home feed P0 fixed:** moved `scrollToPage(0)` out of the empty-list refresh effect. The page reset is now hosted by `FeedScreen` only while the non-empty `VerticalPager` is composed. First non-empty catalog page is published immediately; only an empty first page may trigger one retry. `HomeFeedRefreshPolicyTest` covers both cases.
- **Core search protocol P0 fixed:** `catalog.search.video_detail` no longer aborts an otherwise usable search page for a single malformed ad/topic/novel card. Parser accepts `video_detail` as an object or JSON-encoded object, supports both object and array `video_data`, and skips malformed individual cards while preserving valid neighbours. Two Rust regression tests cover mixed and nested cards.
- **Diagnostics P1 fixed:** per-stage self-check budgets are network 3s, Core activation 8s, catalog 12s, image 10s, detail/playback/proxy 15s and search 10s. The playback probe temporarily starts a loopback proxy only when none is active, performs a `Range: bytes=0-1023` check, then stops only a proxy created by the check.
- Playback starts/first frames, feed-specific milestones, catalog protocol errors, HTTP errors and media 206 counts are tracked separately. Range fields require an actual field boundary so `rangeRequest=bytes=...` cannot shadow the real response `bytes=` field. Detailed TXT exports append a bounded persisted log tail without duplicating the in-memory event stream.
- Core HTTP logs omit noisy CDN trace headers only from diagnostics; the HTTP header payload passed back to Rust remains unchanged. Mobile and TV Coil loaders register Android `ImageDecoder` support for HEIC/HEIF/AVIF on API 28+.
- **Debug Core source SHA:** `388c06b4d6b3b84fc134f65cffb80860170061c9`. Full Rust CI passed on this SHA: format, Clippy, build, tests, Go registration/heartbeat parity, M8 fixture provenance, package contract, license/advisory gates, and Rust 1.85 MSRV build/tests. Android Build 20 is rebuilding this exact SHA for the debug candidate.
- Formal Android Release remains pinned to Core `v1.0.0`; no formal release tag was moved by this diagnostic/debug repair. Real-device acceptance still depends on installing the final Build 20 APKs and running the self-check on device.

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
