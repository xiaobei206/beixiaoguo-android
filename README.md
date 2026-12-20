# 贝小果 Android

## 0.1.28 · 正式发布（Core Rust v1.0.1）

- 手机 APK：versionName `0.1.28` / versionCode `29`。
- 电视 APK：versionName `0.1.24` / versionCode `25`。
- 正式构建固定使用 Core Rust `v1.0.1`；构建前从 Core Release 下载 AAR 与许可声明，并按照同一 Release 的 `SHA256SUMS.txt` 校验。
- 本次发布包含当前 main 的手机/电视客户端源码；正式 Release 工作流执行单元测试、构建两个 APK、生成 SHA-256 校验文件后发布。

## 0.1.23 · 接力设备名称改为真实机型

- 手机接力广播优先读取小米/Redmi 的系统市场名称，取不到时映射已知型号代码，最后回退到系统型号。
- 接力设备列表兼容旧版设备名称；手机名称已显示机型时，下面只保留原有编号。设备 ID、编号、接力协议和播放行为不变。
- 修正既有播放核心任务取消方法名，恢复当前主线 Kotlin 编译。


以 `beixiaoguo-core-rust` 正式 Release AAR 为唯一核心运行时的新 Android 手机/电视应用。正式版本固定在 `scripts/fetch-core-aar.sh`，并使用同一 Release 附带的 `SHA256SUMS.txt` 校验 AAR 与第三方许可声明。独立于旧版开心果 Android；参考其功能清单，但不迁移旧架构。

## 目标

- 官方 Core v1.0.0 Android AAR，通过固定 SHA-256 下载并校验。
- 手机端：竖向短剧信息流、搜索、榜单、新剧日历、收藏/追更/历史。
- TV 端：遥控器友好的精选、继续观看、榜单/新剧预览和独立播放控制。
- Media3 解码渲染，受支持的受保护 MP4 由 Core loopback Range 代理处理。
- 有界重试、解码能力探测、脱敏诊断、来源内作品身份和完整开发接力文档。

## 构建

需要 JDK 17、Android SDK Platform 35 和 Gradle 8.9。

```bash
bash scripts/fetch-core-aar.sh
./gradlew --no-daemon testDebugUnitTest
./gradlew --no-daemon :app-mobile:assembleDebug :app-tv:assembleDebug
```

GitHub Actions 使用仓库内 Gradle Wrapper，下载并校验固定版本的 Core AAR 与 NOTICE，运行单元测试、构建两个 Debug APK 并上传产物。

## 重要文档

新对话接手先读仓库根目录 `HANDOFF.md`，再读 `docs/HANDOFF.md`、`docs/ARCHITECTURE.md`、`docs/CORE_INTEGRATION.md`、`docs/FEATURE_MATRIX.md`、`docs/P0_DEVICE_VALIDATION.md`。交给 Gemini 复审时使用 `docs/GEMINI_REVIEW_PROMPT.md`。CI 通过不等于华为电视实机验收。

## 许可边界

应用新增代码采用 MIT。Core AAR 按 Core v1.0.0 发布的许可证与 NOTICE 条款使用。lvguo-core 标注 GPL-3.0，本仓库只参考其高层架构思路，不直接复制其 Java/Kotlin 源文件。第三方依赖按其各自许可证处理。
