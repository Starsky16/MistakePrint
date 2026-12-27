package com.starksky16.mistake_print.figures

/** 给 AI 要 SVG 题图时复制的提示词，逐字对齐 Dart 版 kSvgPrompt。 */
val kSvgPrompt: String = """
请用 SVG 画这道题的图，严格遵守：
1. 只用这些图元：line、polyline、polygon、circle、ellipse、path、rect、text
2. 所有 <text> 必须带 font-family="NotoSansSC"
3. 根元素写 viewBox，宽度 300 左右；图形不要超出 viewBox
4. 颜色只用 black，stroke-width 用 1 或 1.5
5. 虚线用 stroke-dasharray="6,4"
6. 不要写 <style>、不要引用外部资源、不要用 <image>
7. 直接输出完整 SVG 代码，不要加解释
""".trimIndent()
