# 贝小果 Android

以 `beixiaoguo-core-rust v1.0.0` 为唯一核心运行时的新 Android 手机/电视应用。

当前阶段：P0/P1 播放链路与基础产品 MVP。项目独立于旧版开心果 Android；可参考其功能清单，但不迁移旧架构。

## 目标

- Rust Core 通过官方 Android AAR 接入；AAR 下载后按 SHA-256 校验。
- 手机端以竖向短剧信息流、搜索、收藏/历史为主。
- TV 端提供适合遥控器的精选/继续观看入口和独立播放界面。
- Media3 负责解码和渲染；Core 提供目录/播放解析，支持时使用 Core 的 loopback CENC Range 代理。
- 有限重试、解码能力探测、脱敏诊断，以及可接力的开发文档。

## 构建

需要 JDK 17、Android SDK Platform 35 和 Gradle 8.9。

```bash
./scripts/fetch-core-aar.sh
gradle --no-daemon :app-mobile:assembleDebug :app-tv:assembleDebug
gradle --no-daemon testDebugUnitTest
```

GitHub Actions 会自动获取固定版本 AAR、校验摘要、构建两个 APK，并上传测试产物。

## 接力与验收

先阅读 `docs/ARCHITECTURE.md`、`docs/CORE_INTEGRATION.md`、`docs/P0_DEVICE_VALIDATION.md`、`docs/HANDOFF.md`。CI 通过不等于华为电视实机验收；真实播放、随机 Seek、快速取消和音画同步仍需在目标设备完成验证。

## 许可

应用新增代码采用 MIT。Rust Core AAR 按其 v1.0.0 发布包的许可证与 NOTICE 条款使用；构建时下载并校验发布资产，不复制或重分发 Core 源码。仅参考 GPL-3.0 的 lvguo-core 所公开的高层设计思路，不直接复制其 Java/Kotlin 源文件。第三方依赖保留各自许可证。
