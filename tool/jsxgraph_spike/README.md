# 题图管线 Task 0 技术验证结论（JSXGraph 探针）

> ⚠️ **已废弃（2026-12-06）**：题图最终没有走 JSXGraph + WebView，改成了纯 Dart 绘制
> （`lib/figures/expression.dart` 求值 + `lib/figures/function_plot.dart` 画布绘制）。
> 直接原因是「每改一次都要装 APK 上真机看」的迭代成本太高——WebView 跑不进
> `flutter test`，而纯 Dart 绘制可以在单测里直接出 PNG 核对。本文件保留作选型记录，
> **其中的方案 A/B/C 均已不再实施**；文中提到的 `assets/jsxgraph/`、
> `webview_flutter` 与开发者模式里的探针入口都已从仓库移除。

> 执行：2026-11-29 · 环境：Android 16 设备（虚拟屏 3096×2064，densityDpi 400）· `.dev` 包（正式签名，commit `eec4e65`）
> 探针入口：设置 → 连点版本行 7 次进开发者模式 → 「题图管线（实验）→ JSXGraph 探针」

## 探针用例

```
A = point(-2,0); B = point(2,0); C = point(0,3);
seg1 = segment(A,B); seg2 = segment(B,C); seg3 = segment(C,A);
c1 = circle(A,B);
f = functiongraph(x^2/2-1);
t1 = text(-3.4,3.4,'抛物线'); t2 = text(1.2,2.2,'C');
```

板参数 `boundingbox: -4,4,4,-4`，`renderer: 'svg'`，`axis: true`。

## 四条结论

| # | 问题 | 结论 |
|---|---|---|
| 1 | SVG 是否成功返回 | ✅ 成功。`<svg>` 的 `outerHTML` ≈ **16.8 KB** |
| 2 | 标注是 `<text>` 还是 `<path>` | ❌ **仍是 `<text>`**：`path 7 · text 12 · polygon 0 · line 5` |
| 3 | 冷启动 + 单图耗时 | ✅ **377 ms**（首帧，含 WebView 创建 + 1 MB 脚本解析 + 建板 + 取 SVG），远低于 3 s 目标 |
| 4 | 离线是否仍可渲染 | ✅ 断网（`Active default network: none`）后冷启动同样出图，**396 ms**、同样的 SVG 指纹 |

补充：asset `assets/jsxgraph/jsxgraphcore.js` = 996,214 B，`sha256 3b256219…84ee43`，`md5 d8562b19…a9aa`。

## 结论 2 的后果：flutter_svg 渲染该 SVG 会丢字

`flutter_svg 2.3.0` **不渲染 `<text>`**（无字体度量与排版能力）。实机预览截图确认：曲线、圆、三角形、坐标轴线都正常，**而轴刻度数字、`抛物线`／`C` 两处标注全部缺失**。

即：原计划的「SVG → `SvgPicture.string` → 离屏 1-bit 管线」这条路**不能直接用**，必须改道。

## 改道方案（三选一，待拍板）

### 方案 A：WebView 内栅格化为 PNG（推荐）

`host.html` 里把 `<svg>` 序列化成 `data:image/svg+xml;base64,…` → `new Image()` → 画到 `<canvas>`（尺寸由 Dart 侧指定，如目标 384 点 × 3 倍超采样 = 1152 px）→ `toDataURL('image/png')` → 经 `FlutterHost` 通道回传 base64。

- **优点**：文字、虚线、`<marker>` 箭头、旋转标注全部由浏览器 SVG 光栅化器处理，一次解决所有「flutter_svg 不支持」的元素；后续几何／电路／3D 同一条通道就够；不存在字体嵌入问题（用 WebView 系统字体，中文与希腊字母均覆盖）。
- **代价**：图形从矢量变成位图。但**本应用的文字本来就是 Canvas → PNG → 二值化**，图表走同一条路反而一致；384 点宽 + 3 倍超采样后二值化，线宽仍能可控在 1–2 点。
- **改动量**：`host.html` 加异步栅格化（返回值改走 `FlutterHost.postMessage`，因为 Chrome 的 `evaluateJavascript` 不等待 Promise）；`js_figure_host.dart` 用 `Completer` + 通道收结果；`figure_store` 存 PNG 而非 SVG；显示层用 `Image.memory`。约等于把原计划的「SVG 管道」换成「PNG 管道」，任务数量不变。

### 方案 B：SVG 只负责几何，文字由 Flutter 叠加

解析 SVG 里 `<text x= y= font-size= transform=>内容`，用 `TextPainter` 重绘到同位置。

- **优点**：线条保持矢量，绝对锐利。
- **代价**：位置／旋转／字体度量／上下标全得自己对齐，中文与数学符号字体未必匹配，轴刻度小字极易错位；后续每加一种元素都要补解析。属于持续负债，不建议。

### 方案 C：改用 JSXGraph 的 canvas 渲染器，直接 `canvas.toDataURL()`

- **优点**：最省事，浏览器已经把所有元素（含旋转文字）画进 canvas。
- **代价**：分辨率被容器 CSS 尺寸 × 设备 `devicePixelRatio` 锁死，**无法指定目标像素宽**（真机 dpr 各异，384 点的目标宽度做不到确定性）；`freeBoard` / 重建时 canvas 复用行为也要额外验证。**不推荐**。

## 待办

- [ ] 拍板改道方案 → 按拍板结果重写 Task 1／2／5 的文件契约（方案 A 需把 `svg` 字段全面换成 `png`）
- [ ] 拍板前不要继续 Task 1 之后的实现
