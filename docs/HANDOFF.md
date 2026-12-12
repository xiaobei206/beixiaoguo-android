# 开发接力说明（持续更新）

## 项目目的

在全新的 beixiaoguo-android 仓库里，以 beixiaoguo-core-rust v1.0.0 为唯一 Rust Core，开发独立的 Android 手机和 TV 客户端。旧版开心果继续独立维护。

## 当前结构

- core-ffi：官方 Core AAR、HTTP Host callback、单例 Core client
- core-domain：Core 目录适配、作品身份、本地收藏/追更/历史/进度、榜单与新剧元数据
- core-player：Media3 播放器、解码能力快照、错误码分类、取消代次、有限重试、URL 安全策略和脱敏诊断
- app-mobile：单状态机竖向信息流、带游标加载更多、搜索/联想/热搜、榜单、新剧、我的和播放设置
- app-tv：独立遥控器布局、自动隐藏控制栏、快捷 seek、解码诊断弹窗、精选/榜单/新剧预览

## 强约束

- Core 发布 pin：v1.0.0，AAR SHA-256 `15deee2ac5867ef2c8094ca83f94c5bc2348e3ddb99a6944055b8609eaad0cc5`。
- 最低 Android API 24，打包 ABI 仅 arm64-v8a 和 x86_64。
- 不同时嵌入 Go Core。Core 通过 AAR 提供 Rust runtime。
- lvguo-core 标注 GPL-3.0；本仓库只参考公开的高层架构思路，不复制其 Java/Kotlin 源文件。
- 不在日志输出认证 URL、Cookie、Token、Authorization Bearer、密钥或 X-BXG-Capability。
- 不将标题软去重用作收藏、历史或剧集进度主键。
- Core v1.0.0 代理只支持其文档声明的部分 ISO CENC `cenc` 布局，不能宣称支持所有 DRM/加密视频。
- 外部明文 HTTP 视频 URL 默认拒绝；仅允许 HTTPS 媒体与本机 loopback 代理，不要为了兼容 CDN 全局开启 cleartext。

## 已完成的审计修复（以 main 当前源码为准）

- 修复 Kotlin 正则双转义造成的日志字符破坏与清晰度匹配失败；补充敏感 URL、Cookie、Authorization Bearer、capability 脱敏测试。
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
2. 按 `docs/P0_DEVICE_VALIDATION.md` 在真实目标设备做验收，保存脱敏日志与设备 ABI 输出。
3. P0 真机通过后，再开始上面列出的多源、缓存、反馈闭环和同步项目。
4. Gemini 审核时提供当前 HEAD SHA、最新 CI run URL、完整差异与 Core AAR SHA；不要把较早的成功 run 当作当前 HEAD，也不要让模型推测实机结果。

## Gemini 复审入口

复审提示已放在 `docs/GEMINI_REVIEW_PROMPT.md`。审计应重点核对 Core JSON 契约、HTTP callback 取消、播放任务代次、selected_stream 顺序、URL/日志安全、手机和 TV 生命周期、Gradle 实际运行结果及 P0 真机清单。

不要将“CI 成功”描述成“所有视频和电视型号已经播放通过”。
