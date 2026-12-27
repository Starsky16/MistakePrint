# MistakePrint

把**含 LaTeX 的错题题干**（纯文本）渲染成**宽度精确匹配热敏打印机点阵**的 1-bit 位图，再由用户手动分享给「喵喵机」官方 App 打印。

- 面向场景：作业帮等 App 的错题打印，题干里混有中文、数学公式与教材符号。
- 内置机型：**喵喵机 P1**（203 dpi / 384 点，已实机验证）、**喵喵机 P2 / P2S**（300 dpi / 576 点，按 dpi 比例推导、未经实机验证）。设置页可切换机型；更多机型见下文「机型适配」。
- 平台：Android 手机端，Kotlin + Jetpack Compose Material 3（`dev-kotlin` 分支；`main` 仍为 Flutter 版）。

## 功能范围

- **题图支持三种来源**：函数图（表达式现画）、SVG 矢量图（AI 生成后粘贴）、相册位图导入；均通过 `[[figN]]` 引用插入正文，独立成块居中排版。
- **蓝牙直连打印处于实验阶段（E3）**：设置页「蓝牙直连自检」可直接向已配对的喵喵机 SPP 发送协议帧，不作正式打印通道；不生成 ESC/POS、CPCL、TSPL 等通用指令，不接入喵喵机 SDK、不自动化其官方 App。

## 非目标（明确不做，避免范围漂移）

- 不做 OCR，不做题库管理，不做错题本业务。
- 化学式（mhchem `\ce{}`）为后续增量，不阻塞首期。

终点是「输出图片并交给用户分享」，打印由官方 App 完成。

## 用法

1. 打开 App，首页就是一个大输入框。把 AI 生成的错题解答**整段粘**进去即可：
   **裸 LaTeX**（没有 `$` 包裹的 `\frac`、`\log` 之类）会自动识别成公式，不需要手动补定界符；
   输入时输入框下方会实时显示「识别到 N 处公式」。
   需要题图时，在设置页「题图库」添加函数图（每行 `y=f(x)`，最多 4 条，支持
   `sin/cos/tan/sqrt/abs/exp/log/ln`，变量只能用 `x`）、粘贴 AI 生成的 SVG、
   或从相册导入位图；点「复制引用」后在题干里粘贴 `[[fig1]]`，图会独立成块居中排版。
2. 顶部切换输出模式：**「只打印题干」**或**「题干 + 解答」**（默认后者，选择会被记住）。
3. 点「生成图片」，进入预览页。这一页会给出尺寸（点数）、黑点占比、排版轮数与耗时，
   以及预处理与降级提示（识别情况、未闭合的公式等）。
4. 点「分享 / 发送图片」，在系统分享面板里选喵喵机 App（或任何能接收图片的应用）打印。

图片会自动保存进系统相册 `Pictures/MistakePrint/`，文件名形如
`mistake_20260927-123428-384x1234.png`——分享面板没起来或没找到目标 App 时，
可以直接从相册取图，再用喵喵机 App 内的「导入图片」打印。

两点注意：

- 出图宽度**严格等于**机型档案的点阵宽度（默认 384 点，1:1 不做缩放）。
  导入喵喵机 App 时请**关掉自动裁剪与图像增强**，否则细线会被糊掉、内容可能被裁。
- 单次输入上限 **12000 字**，出图高度上限 **12000 点**，超了会提示拆题后再打。

## 机型适配

内置机型档位（设置页 →「机型」切换，出图宽度与字号随之切换）：

| 机型 | 纸宽 | 分辨率 | 点阵宽度 | 状态 |
|---|---|---|---|---|
| 喵喵机 P1 | 57 mm | 203 dpi | 384 点 | 实机验证 |
| 喵喵机 P2 / P2S | 57 mm | 300 dpi | 576 点 | 按 dpi 比例推导，未实机验证 |

「添加机型…」入口是后续版本（自测条向导）的占位。在那之前，如果你的机型不在
上表里（例如喵喵机 P3 或其他品牌），欢迎
[提交「机型适配征集」issue](https://github.com/Starsky16/MistakePrint/issues/new?template=model-adaptation.yml)，
附上官方规格或试印照片，我们会据此增加内置档位。

## 公式支持边界

计划把下面这些**明确推到 1.0 之后**，当前版本不保证表现，强依赖它们的题目请先自行试印：

- `\text{中文}` 里的中文会以公式字体渲染，不走正文通道。
- 教材符号（`▱ ≌ ∽ ⌢ ①②③` 等）未做完整的字体覆盖断言，可能出现**豆腐块（方框）**。
- 化学式（`\ce{}`）暂不支持。
- `aligned` / `cases` / `\dfrac` 等环境未专门适配，只会走公式库自带的兜底行为。

**超宽公式**不是边界：它会走 `texBreak` 断行，断不动的片段再整体缩小并给出告警，不会静默裁切。

## 故障排查

| 现象 | 处理 |
|---|---|
| 出现方框（豆腐块） | 该字符没被字体覆盖，见上节「公式支持边界」 |
| 分数线、细竖线断成虚线或消失 | 设置 → 细线增强 调「标准」（默认）或「激进」 |
| 打出来整体偏大或偏小 | 设置 → 关于 → 连点版本号进开发者模式 → 切换「写入 pHYs（打印机分辨率）」 |
| 右边被裁掉，或右边留白边 | 确认 设置 → 机型 选的是当前打印机型号；仍不对请提交机型适配 issue |
| 分享面板里没有喵喵机 App | 图片已保存进相册 `Pictures/MistakePrint/`，直接从相册取图，再用喵喵机 App 内的「导入图片」打印 |
| 提示「输入 N 字，超过单次上限 12000 字」或「内容高度 N 点超过上限 12000 点」 | 拆成多道题分别出图 |
| 某段没排成公式、被当纯文本了 | 预览页会列出降级提示（如「未闭合的公式定界符」）。补上配对的 `$`；若 `$` 被当成货币符号，改用 `\(...\)` 显式包裹 |
| 出图偏慢 | 内容越长，超采样倍率会自动降低，长图更慢属于预期；单题（约 400 字、20 个公式）离线实测远低于 3 秒 |

## 构建与检查

`dev-kotlin` 分支（纯 Kotlin + Compose）：

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
DEV_BUILD=true ./gradlew :app:assembleRelease
```

`main` 分支（Flutter 版，冻结）：`flutter pub get` / `flutter analyze` / `flutter test` / `flutter build apk --debug`。

release 签名从 `android/key.properties` 引用（不入库、不含口令，指向仓库外的 keystore）；
构建后用 `apksigner verify --print-certs` 确认签名 DN 是 `CN=MistakePrint`，回落成
`CN=Android Debug` 说明取不到 release keystore。

## 第三方资源

| 资源 | 用途 | 许可证 |
|---|---|---|
| [RaTeX](https://github.com/erweixin/RaTeX) 0.1.16（仅 `dev-kotlin`） | Kotlin/Canvas 原生公式排版（自带 KaTeX 字体） | MIT |
| [Jetpack Compose](https://developer.android.com/compose)（仅 `dev-kotlin`） | 声明式 UI | Apache-2.0 |
| [flutter_math_fork](https://pub.dev/packages/flutter_math_fork) 0.7.4（仅 `main`） | 公式排版（自带 KaTeX 字体） | Apache-2.0 |
| [image](https://pub.dev/packages/image) 4.9.1（仅 `main`） | 二值化与 1-bit PNG 编码 | MIT |
| [Noto Sans SC](https://github.com/google/fonts/tree/main/ofl/notosanssc) | 正文中文 | OFL-1.1 |
| [STIX Two Math](https://github.com/google/fonts/tree/main/ofl/stixtwomath) | 数学符号兜底 | OFL-1.1 |

`assets/fonts/` 下的字体各自附有原始 `OFL.txt`。

## AI 辅助声明

本项目在开发过程中使用了 AI 辅助生成。

## 许可证

[MIT](LICENSE)