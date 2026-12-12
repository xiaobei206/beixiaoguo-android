# 开发接力说明（持续更新）

## 项目目的

在全新的 beixiaoguo-android 仓库里，以 beixiaoguo-core-rust v1.0.0 为唯一 Rust Core，开发独立的 Android 手机和 TV 客户端。旧版开心果继续独立维护。

## 当前结构

- core-ffi：官方 Core AAR、HTTP Host callback、单例 Core client
- core-domain：Core 目录适配、作品身份、本地收藏/追更/历史/进度
- core-player：Media3 播放器、解码能力快照、故障分类、有限重试、脱敏诊断
- app-mobile：竖向信息流、搜索、选集、收藏、追更、历史、设置
- app-tv：电视精选/继续观看、遥控器焦点、搜索、选集与播放

## 强约束

- Core 发布 pin：v1.0.0，AAR SHA-256 15deee2ac5867ef2c8094ca83f94c5bc2348e3ddb99a6944055b8609eaad0cc5。
- 最低 Android API 24，打包 ABI 仅 arm64-v8a 和 x86_64。
- 不同时嵌入 Go Core。Core 通过 AAR 提供 Rust runtime。
- lvguo-core 标注 GPL-3.0；本仓库仅参考公开架构思想，不复制其 Java/Kotlin 源文件。
- 不在日志输出认证 URL、Cookie、Token、密钥或 X-BXG-Capability。
- 不将标题软去重用作收藏、历史或剧集进度主键。
- Core v1.0.0 代理只支持其文档声明的部分 ISO CENC cenc 布局，不能宣称支持所有 DRM/加密视频。

## 已经提交到 main 的内容

- 初始化多模块 Gradle 项目、README 和 MIT 应用代码许可。
- Core Host callback / CoreClientProvider。
- Core 目录、搜索建议、ForYou 去重和本地收藏/追更/历史/播放进度。
- Media3 播放器、受保护媒体 Core proxy 接入、能力枚举、错误分层和有限重试。
- 独立手机 Compose 信息流与五入口导航：推荐、榜单、新剧、我的、搜索；设置收在“我的”下。
- 独立 TV Compose 遥控器宿主：继续观看、精选、榜单预览、新剧预览、收藏/追更、搜索、播放控制。
- Canvas 弹幕渲染、有限分页加载与显示开关。
- 本地“不感兴趣”反馈与前台追更扫描（仅对比已登记作品集数变化）。
- 固定 Core AAR 下载与 SHA-256 验证脚本、Android CI 与 release workflow。
- 本目录中的架构、Core 接入、功能矩阵和 P0 真机验收文档。

## 下一步（先看 Actions）

1. 运行并检查 Android CI。若红灯，先修编译/依赖问题，再开始扩功能。
2. 重点审查 Kotlin/Gradle 编译、Core JSON 结构解析、Host 网络 callback 的取消和错误响应。
3. 目标华为电视与主力手机仍未完成云端实机验证，使用 P0_DEVICE_VALIDATION.md 逐条验收。
4. 当前仍未完成的下一阶段：多源独立适配器、下一条实际媒体预热/缓存、推荐曝光和跳过事件、更强的追更续季发现、弹幕偏好持久化、观看记录导出与设备同步契约。
5. Gemini 审核时提供当前 HEAD SHA、CI 运行链接、完整差异和 Core AAR SHA；不得要求审计模型推测本地实机结果。

## Gemini 交叉审查提示

审查重点：
- Core v1.0.0 AAR 调用契约与 Host callback JSON 是否一致；
- DiscoverCatalog、GetSeriesDetail、ResolvePlayback 的 JSON 解析能否覆盖真实响应；
- 受保护代理是否只用于 Core 标记 protected 的资源，capability 是否始终保密并在关闭时清理；
- Compose 主线程、播放器切集/销毁和旧会话回调；
- Media3 API 版本与 Kotlin 编译；
- TV DPAD 焦点与手机竖屏快速滑动；
- 日志脱敏、媒体 URL 不持久化、内容身份保守去重；
- CI 是否真正执行，APK 是否成功生成；
- 明确区分 CI 证据与华为电视实机证据。

不要将“CI 成功”描述成“所有视频和电视型号已经播放通过”。
