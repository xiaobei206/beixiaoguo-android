# Gemini 独立审查提示

请对当前 `main` 分支做一次独立源码审计。不要修改仓库，也不要根据以前的对话/旧源码包作结论；必须读取当前源文件和最新 GitHub Actions run。先读：

- `README.md`
- `docs/ARCHITECTURE.md`
- `docs/CORE_INTEGRATION.md`
- `docs/FEATURE_MATRIX.md`
- `docs/P0_DEVICE_VALIDATION.md`
- `docs/HANDOFF.md`

## 核心约束

- Core 只能固定使用 `beixiaoguo-core-rust v1.0.0` AAR；校验 SHA-256：`15deee2ac5867ef2c8094ca83f94c5bc2348e3ddb99a6944055b8609eaad0cc5`。
- 新 Android 项目不把旧版 Go Core 和 Rust Core 一起打包。
- lvguo-core 是 GPL-3.0，本项目只引用高层架构想法，不复制其 Java/Kotlin 源码。
- 不在日志、持久化、诊断导出中泄漏签名 URL、Cookie、Authorization Bearer、Token、密钥或 `X-BXG-Capability`。
- 外部 HTTP 明文媒体默认拒绝，仅允许 HTTPS 与 loopback 代理；不要建议全局开放明文流量作为修复。

## P0 复查

1. `PlaybackDiagnostics`：正则必须正确处理换行、含 query 的 URL、Cookie、多 Cookie 值和 Authorization Bearer；检查实际替换结果是否保留了任何秘密片段。
2. `PlaybackVariant.shortSide`：确认没有双重转义，缺宽高的 1080p/720p title 能正确解析。
3. `parseVariants` / `PlaybackVariantSelector` / `play()`：Rust Core 选出的 `selected_stream` 必须保持第一优先级，`play()` 不得再次排序覆盖该选择。
4. 手机 `playWork` 和 `VerticalPager`：从搜索、榜单、新剧、我的点击同名/当前 Feed 项时，不能被推荐流首条劫持；整个应用只有单一选中作品播放入口。
5. TV `TvWorkTile` 与播放控制：检查是否有重复焦点节点，确认控制栏可隐藏/呼出、按钮可横向滚动、诊断文本可关闭。
6. 手机画面比例：确认视频尺寸变化后布局会更新，竖屏视频不会被拉伸。
7. `CorePlaybackEngine`：阻塞的 native ResolvePlayback 不得持有代理互斥锁；取消应调用 Core cancel/Host cancelAll，并以 generation 和 job epoch 防止旧请求/旧 finally 覆盖新会话。
8. 断点续播：在首帧确认前保留 pending position，检查 decoder fallback 不会从 00:00 重新开始。
9. Lifecycle：Activity 的 `ON_STOP` 必须暂停播放器并写入最新进度；恢复后应从保存的集数/位置继续。
10. URL policy、Host callbacks 与 Core profile：确认 HTTP 安全策略、loopback proxy 例外，以及 `newClient(deviceJSON, profileJSON, callbacks)` 的第二个参数是 profile JSON 而不是路径。

## P1 复查

- 用 Media3 原生 `PlaybackException.errorCode` 分类网络/解析/解码/音频或视频输出/DRM，不只匹配英文异常子串。
- 编码偏好应以硬件解码器为主，并输出横屏 1920×1080 与竖屏 1080×1920 能力信息。
- Canvas 弹幕播放头应乘以播放速度，绘制仅扫描当前可见时间区间；所有播放宿主必须传入 `playback.speed`。
- 进度轮询应在播放状态下更新；收藏/追更/历史列表读取不能在每次重组时反序列化全部 SharedPreferences JSON。
- 榜单收藏必须执行真实 toggle；推荐流需要 cursor 翻页；弹幕层应位于渐变遮罩上方、控制按钮下方。
- 追更扫描需要节流、失败后重试，并优先使用 Core 报告的总集数，不只统计已加载的剧集对象。

## 实际构建与设备验证

- 获取当前 HEAD SHA，找到 `https://github.com/xiaobei206/beixiaoguo-android/actions` 中匹配该 SHA 的最新 run。
- 列出该 run 的准确 URL，以及 Unit tests、Build mobile and TV APKs、Upload debug APKs 每一步结论。
- 如果当前 SHA 对应的 run 仍在执行或失败，明确标为 pending/failure，不能借用之前 SHA 的绿灯。
- CI 不能证明华为电视解码成功。检查 `docs/P0_DEVICE_VALIDATION.md` 并列出仍需真实设备执行的测试。
- 不要宣称本项目已经实现实际媒体磁盘缓存、自定义 FFI DataSource、后台预热下载、多源独立适配器、跨设备同步或正式签名 Release，除非源码与构建配置已真正实现。

## 报告格式

按 P0、P1、P2 分组。每个发现提供：
- 文件路径和符号名；
- 可复现触发条件；
- 具体代码证据；
- 建议改法；
- 是否已有自动化测试覆盖；
- 最新 CI 的 HEAD SHA、run URL 和每个关键 step 的结论。

优先报告确实可由当前源码证实的问题。不要将猜测列为已确认 Bug，也不要把 CI 绿灯等同于真机验收通过。
