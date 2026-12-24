# MistakePrint 纯 Kotlin 迁移说明（待 IPA 验证）

> 本分支 `dev-kotlin` 为纯代码移植，**尚未执行任何构建或测试**。
> 所有编译、单测、真机出图与打印验收待主开发机完成；`main` 冻结 Flutter 版随时可发版/回退。

## 决策与范围

- 决策与实施方案记录于维护者私有工作区，本文件给出自包含摘要。
- 完全去 Flutter/Dart，Jetpack Compose Material 3 + RaTeX AAR `io.github.erweixin:ratex-android:0.1.16`（MIT）。
- 保留 `com.starksky16.mistake_print`、`minSdk=24`、分 ABI `1000 × ABI 序号` 偏移；`baseVersionCode=2007` 严格大于 `v1.2.0` 三 ABI 最大值 2006。
- 超宽公式基于 `DisplayList` 真实宽度自实现断行，断不开时整体缩放并告警，绝不静默裁切；语料改为现场编写典型题样例 + `kTextbookSymbols` 码位清单。

## 工程布局变更

- `android/` 提升为仓库根 Gradle 工程（`settings.gradle.kts`、`build.gradle.kts`、`gradle.properties`、`gradle/`、`gradlew`、`app/`）。
- 签名文件仍读 `android/key.properties`（gitignored，与旧版路径一致）；CI 写入同路径。
- 字体与 OFL 许可证复制到 `app/src/main/assets/fonts/`；图标资源随 `app/` 原样保留。
- 三个 workflow 切 `./gradlew`，保留 `HAS_KEYSTORE` 门控与 `apksigner verify --print-certs` 的 `CN=MistakePrint` 校验。

## 需要在 IPA 上重点验证的点

1. `./gradlew :app:testDebugUnitTest` 全绿；若 JVM 单测缺 `org.json`，已加 `testImplementation("org.json:json:20250517")`。
2. `./gradlew :app:assembleDebug` 与 `DEV_BUILD=true ./gradlew :app:assembleRelease` 出包；核对三 ABI `versionCode` 为 2007 / 3007 / 4007。
3. RaTeX 解析 `\frac`、`\sqrt`、`\begin{aligned}`、`\text{中文}`、`\ce{}` 与教材符号，无豆腐块；`MathBreak` 超宽断行与缩放告警生效，无静默裁切。
4. 与 `main` 版同题出图对比宽度、黑点占比与细线质量；打印校准条确认 1:1 尺寸（`bitDepth=1 / colorType=0`、pHYs 按机型 dpi）。
5. 相册保存/列表/删除、系统分享 chooser、机型切换、开发者模式重置、连点版本号入口。
6. 16 KB 页对齐复核：`verify_android_elf.py` 已在本机对 RaTeX 0.1.16 AAR 实测 PASS；APK 侧再跑 `zipalign -c -P 16`。
