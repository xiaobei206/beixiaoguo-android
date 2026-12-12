# 贝小果 Android

以 \`beixiaoguo-core-rust v1.0.0\` 为唯一核心运行时的新 Android 手机/电视应用。独立于旧版开心果 Android；参考其功能清单，但不迁移旧架构。

## 目标

- 官方 Core v1.0.0 Android AAR，通过固定 SHA-256 下载并校验。
- 手机端：竖向短剧信息流、搜索、收藏/追更/历史。
- TV 端：遥控器友好的精选/继续观看入口和独立播放控制界面。
- Media3 解码渲染，支持的受保护 MP4 由 Core loopback Range 代理处理。
- 有限重试、解码能力探测、脱敏诊断和接力文档。

## 构建

需要 JDK 17、Android SDK Platform 35 和 Gradle 8.9。

\`\`\`bash
bash scripts/fetch-core-aar.sh
./gradlew --no-daemon :app-mobile:assembleDebug :app-tv:assembleDebug
gradle --no-daemon testDebugUnitTest
\`\`\`

GitHub Actions 自动下载并校验 Core AAR，构建两个 APK，运行单元测试并上传产物。

## 重要文档

先读 \`docs/ARCHITECTURE.md\`、\`docs/CORE_INTEGRATION.md\`、\`docs/P0_DEVICE_VALIDATION.md\`、\`docs/HANDOFF.md\`。CI 通过不等于华为电视实机验收。

## 许可边界

应用新增代码采用 MIT。Core AAR 按 Core v1.0.0 发布的许可证与 NOTICE 条款使用。lvguo-core 标注 GPL-3.0，本仓库只参考其高层架构思路，不直接复制其 Java/Kotlin 源文件。第三方依赖按其各自许可证处理。
