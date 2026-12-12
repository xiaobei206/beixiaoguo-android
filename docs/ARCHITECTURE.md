# 贝小果 Android 架构基线

## 原则

- 手机与 TV 是同仓库、独立 applicationId 的宿主；不增量改造旧版开心果。
- beixiaoguo-core-rust v1.0.0 是业务核心唯一事实源；不把 Go Core 与 Rust Core 同时打入新 APK。
- Core Kotlin SDK 负责目录和播放业务；应用负责呈现、生命周期、遥控器/触摸适配以及 Android 网络回调。
- Media3/ExoPlayer 负责媒体提取、解码与渲染。Core 在已支持的受保护 MP4 范围内提供 loopback CENC Range 代理。
- 每个宿主进程只有一个 Core client。第一版每个宿主只创建一个活动 ExoPlayer；TV 不创建第二个后台解码实例。
- 观看历史、收藏、追更与进度使用来源内硬身份；标题规范化只服务信息流展示去重，不能作为历史/进度主键。
- 诊断日志不得输出带签名参数的播放 URL、Cookie、Token、密钥或代理能力头。

## 模块

- core-ffi：官方 Core AAR、平台 HTTP callback 与单例 Core client 适配。
- core-domain：作品/剧集 DTO、本地收藏/追更/历史、Core 目录适配与保守去重。
- core-player：Media3 播放器、解码器能力快照、有限恢复策略与脱敏诊断。
- app-mobile：竖向内容发现流、搜索、选集、收藏/追更、历史与设置。
- app-tv：大屏精选/继续观看、遥控器焦点、选集和播放控制。

## 播放路径

1. 应用请求 GetSeriesDetail / ResolvePlayback，Core 构建并验证业务请求。
2. Host callback 只执行 Core 交付的原始 HTTP method、URL、headers 和 body，不自行拼装最终业务结果。
3. 未保护的 HTTP(S) 流交给 Media3 HTTP DataSource。支持范围内的受保护 MP4 由 Core loopback proxy 输出，并通过内存中的 X-BXG-Capability header 访问。
4. 播放状态和错误由 Media3 回调驱动；网络和解码错误分开分类，有限恢复后展示终态错误。
5. 切集/销毁会使旧播放请求失效，关闭/停止 Core 代理。诊断只保留错误类别、阶段和耗时，不保留鉴权材料。

## 已知边界

- Core AAR 当前 contract 是 minSdk 24 和 arm64-v8a / x86_64。不生成 armeabi-v7a APK。
- Core 代理只承诺已实现布局的 ISO CENC AES-CTR cenc；cbcs/cens、seig overrides、constant IV 等必须 fail closed。
- MediaCodecList 能力声明不是播放保证。竖屏 1080×1920、HEVC 10-bit 和旧版失败视频需要在目标华为电视上实测。
- 第一阶段暂不启用 Media3 SimpleCache，避免重复媒体磁盘缓存；当前没有实现持久化媒体缓存。
- CI 合成测试、构建通过和单一设备成功均不能证明所有来源、视频或 Android 厂商 ROM 都兼容。
