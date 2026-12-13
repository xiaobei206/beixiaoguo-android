# 开发接力说明（持续更新）

## 项目目的

在全新的 beixiaoguo-android 仓库里开发独立的 Android 手机和 TV 客户端。正式 Release Core pin 仍为 v1.0.0；当前 Android Debug 测试分支额外用 Core PR #17 的固定源码 SHA 构建测试 AAR。旧版开心果继续独立维护。

## 当前结构

- core-ffi：官方 Core AAR、HTTP Host callback、单例 Core client
- core-domain：Core 目录适配、作品身份、本地收藏/追更/历史/进度、榜单与新剧元数据
- core-player：Media3 播放器、解码能力快照、错误码分类、取消代次、有限重试、URL 安全策略和原始 DEBUG 诊断
- app-mobile：单状态机竖向信息流、带游标加载更多、搜索/联想/热搜、榜单、新剧、我的和播放设置
- app-tv：独立遥控器布局、自动隐藏控制栏、快捷 seek、解码诊断弹窗、精选/榜单/新剧预览

## 强约束

- 正式 Android Release pin：v1.0.0，AAR SHA-256 `15deee2ac5867ef2c8094ca83f94c5bc2348e3ddb99a6944055b8609eaad0cc5`；
- Debug 测试 pin：Core PR #17，源码 SHA `d620fa71552f673dfcc761b68631672db0c4652f`；Android CI 从该固定源码编译 AAR，脚本为 `scripts/fetch-core-pr17-aar.sh`；
- Mobile/TV 当前测试版本为 0.1.4 / versionCode 5（Build 5）；正式 Release workflow 仍调用原 v1.0.0 下载脚本。
- 最低 Android API 24，打包 ABI 仅 arm64-v8a 和 x86_64。
- 不同时嵌入 Go Core。Core 通过 AAR 提供 Rust runtime。
- lvguo-core 标注 GPL-3.0；本仓库只参考公开的高层架构思路，不复制其 Java/Kotlin 源文件。
- DEBUG TXT 对签名参数、身份标识、Cookie、token 和密钥必须脱敏。媒体 Range/206 日志保留 Host、路径哈希、Range、状态、字节数、Content-Range、缓存状态和时延；大详情 JSON 只记录字节数与 SHA-256，禁止输出原始详情 JSON。
- 不将标题软去重用作收藏、历史或剧集进度主键。
- Core v1.0.0 代理只支持其文档声明的部分 ISO CENC `cenc` 布局，不能宣称支持所有 DRM/加密视频。
- 外部明文 HTTP 视频 URL 默认拒绝；仅允许 HTTPS 媒体与本机 loopback 代理，不要为了兼容 CDN 全局开启 cleartext。

## 已完成的审计修复（以 main 当前源码为准）

- 修复 Kotlin 正则双转义造成的日志字符破坏与清晰度匹配失败；诊断测试确认原始 URL、query、Header 文本和换行均原样保留。
- 播放器不再二次排序覆盖 Core 的 selected_stream；通过回归测试固定 selected stream 优先级。
- 以活动 Job、Core.cancel/Host cancelAll 和任务代次保护处理快滑/切集/切画质；网络 ResolvePlayback 不再占用代理互斥区。
- 恢复进度在首帧确认前保持，防止解码降级重播时回到 00:00。
- 根据 Media3 PlaybackException.errorCode 区间分类网络、容器/解密、解码和输出错误；外部 HTTP 明文给出明确安全策略提示。
- 解码能力报告记录横屏 1920×1080 和竖屏 1080×1920；Core 优先编码列表按硬件解码器生成。
- 手机点播统一经 pending pin + VerticalPager 状态机，视频 TextureView 按视频宽高比布局。
- TV 控制栏 5 秒无操作自动隐藏、遥控器焦点有明确请求，动作按钮使用 LazyRow，诊断文本用 AlertDialog。
- 手机和 TV 在各自 Activity 的 ON_STOP 暂停并写入当前进度；LocalLibraryStore 使用有界内存缓存。
- 手机 ForYou 使用 cursor 翻页；榜单收藏不再是空回调；Canvas 弹幕按倍速推进并按时间范围裁剪绘制。
- 追更比较优先使用 Core 声明的总集数，不只看当前解析出的可播集数。
- CI 与本地文档统一使用 Gradle Wrapper；README 与本提示文件路径已核验为仓库实际文件。

## 当前仍未完成

1. 实际媒体持久化磁盘缓存、Rust/FFI 批量 DataSource 和真实 1080p 预热下载。
2. 多源独立适配器、跨源身份映射与推荐曝光/跳过/完播反馈闭环。
3. 弹幕偏好持久化、导入导出和跨设备观看进度同步。
4. Release 签名配置；release workflow 产物目前是 unsigned APK，不能称为正式签名发行包。
5. 华为电视 ABI、旧版失败媒体样本、竖屏 1080p、HEVC 10-bit、CENC Range/Seek、20 集连播与手机 50 条快速滑动的实机验收。

## 下一步

1. 先看 GitHub Actions 的最新 HEAD SHA 对应 run，确认单测、手机/TV APK 和 artifact 上传均通过。
2. 按 `docs/P0_DEVICE_VALIDATION.md` 在真实目标设备做验收，保存完整 DEBUG 日志与设备 ABI 输出。
3. P0 真机通过后，再开始上面列出的多源、缓存、反馈闭环和同步项目。
4. Gemini 审核时提供当前 HEAD SHA、最新 CI run URL、完整差异与 Core AAR SHA；不要把较早的成功 run 当作当前 HEAD，也不要让模型推测实机结果。

## Gemini 复审入口

复审提示已放在 `docs/GEMINI_REVIEW_PROMPT.md`。审计应重点核对 Core JSON 契约、HTTP callback 取消、播放任务代次、selected_stream 顺序、URL/日志安全、手机和 TV 生命周期、Gradle 实际运行结果及 P0 真机清单。

不要将“CI 成功”描述成“所有视频和电视型号已经播放通过”。


## 2026-12-12 手机实机故障接力（P0）

### 设备与症状

用户设备 Xiaomi 24122RKC7C，Android API 37，APK 显示 Core beixiaoguo-core-rust v1.0.0 / ABI 1。推荐页显示空页/重新加载；榜单报 beixiaoguo:catalog.rank_groups.tress:protocol 并同时显示暂无榜单内容；新剧列表可见，但点播失败。旧播放诊断只有 Terminal failure、layer=UNKNOWN 与 IllegalStateException，无法定位阶段。

### 已证实的榜单原因

固定 Core v1.0.0 的 crates/core-protocol/src/catalog.rs 中 preflight_rank_groups_tree 对整个榜单分组 JSON 树有 512 个节点预算；超预算映射为 catalog.rank_groups.tree protocol error。Android 的临时回退仅匹配该特定已知错误，回退到 Core v1.0.0 接受的数值默认 cell_id 7224069876808155173，并显示为单一“经典榜（临时入口）”。Golden fixtures 中的 book_rank_week / 2 是 rank_algo，不是榜单内容请求所需的数值 cell_id，不能直接拿来请求榜单行。它不是 Core 永久修复。若 rank rows 仍报错，须在 Rust Core 中修复有界解析、补回归测试并发行新的不可变版本，再更新 Android AAR pin 和 SHA。

### 本次 Android 改动目标

- 推荐：首次无已看历史时，过滤器结果为空不能清空有效原始推荐页；首屏空且有新游标时最多连续读取 3 页；加载期间不提前显示重新加载。
- 榜单：只对已知 rank_groups tree/tress protocol 错误使用内置分组回退；普通网络错误不回退；真实加载错误不再同时显示暂无内容。
- 播放：诊断包含 play_start、resolve_playback、parse_variants、proxy、media-source 与 ExoPlayer prepare 等阶段；末尾错误有 stage、异常类和原始 message。
- 目录与播放器 JSON 适配：兼容常见 episode ID/数组、stream URL 和 proxy URL 字段；显式 success=false / ok=false 要转为清晰错误。
- DEBUG 诊断不做任何脱敏，保留完整 URL（包含路径和 query）、Core 原始 JSON 与完整异常消息。

### 接手后必须完成的验证

1. 从最新 main HEAD 找到完全匹配 SHA 的最新 Android Actions run，核对 Unit tests、Build mobile and TV APKs、Upload debug APKs 三步，不得使用旧 SHA 的成功结果代替。
2. 安装对应 run 的最新 mobile Debug APK 到上述 Xiaomi 设备，实测推荐页、周榜、高分榜、新剧并至少播放一集。
3. 若播放仍失败，复制完整原始 DEBUG 诊断，重点读取 Terminal failure 的 stage 和之前最后一条 Stage；不要猜是解码器故障。
4. 当前 Android 临时补丁若仍失败，要沿 Core v1.0.0 固定契约继续定位；任何 Core 修复必须产生新不可变版本，禁止覆盖 v1.0.0。

实机验收仍未完成前，不得称所有播放故障已修复。

## 2026-12-12 Core PR #17 Android Debug test build

- Core PR #17 source SHA: `d620fa71552f673dfcc761b68631672db0c4652f`.
- Android Debug CI compiles the AAR from that exact source and fails closed if the PR branch no longer points to the pinned SHA.
- The APK embeds `CORE_BUILD_PROVENANCE.txt`; Mobile startup records it in the persistent full DEBUG TXT, including the built AAR SHA-256.
- Core PR #17 remains unmerged/unreleased. Android formal Release stays on Core v1.0.0.
- Do not claim the parser fix is accepted until the APK is installed and live upstream ranking categories/rows are checked on the target device.


## 2026-12-12 DEBUG 导出 Player 线程修复

导出失败 `Player is accessed on the wrong thread` 的根因是 UI 导出回调先切到 `Dispatchers.IO`，然后才求值 `engine.diagnosticsSnapshot()`；该函数访问 Media3 Player 与 TrackGroup，必须运行在应用主线程。

现在先用 `Dispatchers.Main.immediate` 捕获快照字符串，再调用负责 IO 文件写入的 `PlaybackDiagnostics.exportToDownloads`。`CorePlaybackEngine.diagnosticsSnapshot()` 有 `@MainThread` 标注，新增 dispatcher 边界单元测试。Mobile/TV 测试包版本升级到 0.1.3 / versionCode 4。真机导出仍需用本次 APK 实测。


## 2026-12-13 Build 9 — superseded candidate (do not use for P0 validation)

- Android test branch: `fix/spade-openhongguo-build9-20261213`; app version `0.1.8`, versionCode `9` for both mobile and TV.
- Superseded: an APK was built from the pre-final Clippy-clean Core pin `23acc11c34fe3859392fe355bb26d2f761dc6240`; do not use that artifact for P0 playback validation.
- Core validation PR: [#20](https://github.com/xiaobei206/beixiaoguo-core-rust/pull/20), exact source SHA `23acc11c34fe3859392fe355bb26d2f761dc6240`, source branch `fix/spade-openhongguo-parity-diagnostics-20261213`. The Android CI fetches this immutable SHA and embeds it in `CORE_BUILD_PROVENANCE.txt`.
- The Core patch adds the live Spade regression vector from `xiaobei206/openhongguo/internal/drm/spade_test.go`, aligns Base64 behavior with that SDK, and logs only failure-stage codes and encoded/derived character counts. It never logs wrapped Spade material or derived key contents.
- Build 9 also makes diagnostic redaction idempotent: placeholders no longer acquire extra closing brackets, and URL sanitization preserves semicolon-separated fields such as `timeoutMs=15000`.
- Build 8's fail-closed behavior remains in place. Build 9 is not considered playback-fixed until an authorized stream yields `cenc_proxy_decryption_armed=true`, `cenc_registered_url_count > 0`, and the player renders its first frame.
- Official Android Release remains pinned to Core `v1.0.0`; this is a debug-only test APK. Do not infer real-device success from CI.


## 2026-12-13 Build 10 — Openhongguo Spade arithmetic fix + diagnostics (current candidate)

- Android app version: `0.1.9`, versionCode `10` for both mobile and TV. The Android branch keeps its historical name `fix/spade-openhongguo-build9-20261213`; the uploaded artifact is Build 10.
- Exact Core source pin: [Core PR #20](https://github.com/xiaobei206/beixiaoguo-core-rust/pull/20), SHA `94346ae598d6dd9cae32d4a6b4c53cff14a5660c`, branch `fix/spade-openhongguo-parity-diagnostics-20261213`. Android CI fetches this immutable SHA and embeds it in `CORE_BUILD_PROVENANCE.txt`.
- Confirmed P0 fix: Rust now calculates Spade output length using `raw.len() + 0x2f - marker` with checked addition/subtraction, matching the expression in our maintained `xiaobei206/openhongguo/internal/drm/spade.go`. The prior Rust order tried `raw.len() - marker` first and underflowed for the live vector (`37 - 50 + 47 = 34`).
- Live regression vector matches the openhongguo expectation: derived hex `1be760855c48a8c86000eeb8c5bb1010`, version `1`, AES-128 length 16 bytes. Core Rust Fast CI and Rust 1.85 MSRV build/tests passed for this exact source. The mobile-bindings build and release-package verifiers are still tracked separately.
- Safe diagnostics distinguish Spade decoding/marker/output failures from final AES-128 length mismatch; only failure-stage labels and encoded/derived character counts are logged. Wrapped key material and derived key contents are never logged.
- Build 10 includes the repeat-redaction fix and semicolon-preserving URL sanitization tests. Official Android Release remains pinned to Core `v1.0.0`; this is a debug-only test package.
- Device acceptance remains pending: require `cenc_proxy_decryption_armed=true`, `cenc_registered_url_count > 0`, proxy Range activity, and a rendered first frame. CI success alone does not prove a live stream plays.


## 2026-12-13 Build 11 — compact DEBUG TXT (candidate)

- App mobile/TV version `0.1.10 / versionCode 11`; debug CI artifact name `beixiaoguo-android-build11-debug-test-build`.
- Keeps the same pinned Rust Core candidate SHA `94346ae598d6dd9cae32d4a6b4c53cff14a5660c`; official Release remains pinned to Core v1.0.0.
- Media HTTP diagnostics now avoid repeating signed URLs and full CDN response header arrays for each Range request, while recording Range/status/content-length/content-range/elapsed/cache/received-byte evidence. PlaybackSnapshot Variant URLs are sanitized, and play-start logs store detail JSON size+digest only.
- Exact-source CI passed on SHA `e5aaafdd5f5184fa246c29587443f192cd85a58f`: [Android CI run #49101510252](https://github.com/xiaobei206/beixiaoguo-android/actions/runs/49101510252). The Core AAR build, unit tests, mobile/TV APK builds and artifact upload all succeeded. Artifact #16671440595 SHA-256 is `1b0cc2b80a23f84646b9dd83a5ff8a5d4f11b7ae68c2ec8d97602d7f3cbe50e0`. Live playback and a new TXT size comparison remain pending.
