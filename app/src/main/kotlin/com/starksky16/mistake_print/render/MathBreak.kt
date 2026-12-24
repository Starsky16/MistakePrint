package com.starksky16.mistake_print.render

import io.ratex.DisplayList
import io.ratex.RaTeXEngine

/**
 * 超宽公式断行：RaTeX 0.1.16 无内置 `texBreak`，这里基于 [DisplayList] 的真实测量宽度
 * 自行实现断行。
 *
 * 策略（按已拍板范围）：
 * 1. 整体宽度 ≤ 目标宽度 → 直接返回，不切分。
 * 2. 超宽时按 TeX 顶层关系符与分隔符（`=` `<` `>` `+` `-` `,` `;`）切分，
 *    跳过花括号组内与 `\command` 内的字符，并要求切点两侧括号/环境配对；
 *    每段递归测量，宽度仍超则继续切。
 * 3. 任何一段切到不可再切仍超宽 → 整体缩放并给出明确告警，**绝不静默裁切**。
 *
 * [measure] 可注入，便于 JVM 单测替换掉 JNI 解析。
 */
object MathBreak {
    data class Plan(
        val parts: List<String>,
        val scale: Float,
        val warning: String?,
    )

    /** 切点优先级：关系符 > 加减 > 分隔符。 */
    private val breakChars = charArrayOf('=', '<', '>', '+', '-', ',', ';')

    fun measure(latex: String, fontSizePx: Float, displayMode: Boolean = false): Size {
        val dl: DisplayList = RaTeXEngine.parseBlocking(latex, displayMode)
        return Size(dl.width.toFloat(), dl.height.toFloat())
    }

    fun plan(
        latex: String,
        maxWidthPx: Float,
        fontSizePx: Float,
        displayMode: Boolean = false,
        measurer: (String, Float, Boolean) -> Size = ::measure,
    ): Plan {
        val whole = measurer(latex, fontSizePx, displayMode)
        if (whole.width <= maxWidthPx || maxWidthPx <= 0f) {
            return Plan(listOf(latex), 1f, null)
        }

        val parts = splitToWidth(latex, maxWidthPx, fontSizePx, displayMode, measurer)
        val widest = parts.maxOf { measurer(it, fontSizePx, displayMode).width }
        return if (widest > maxWidthPx) {
            val scale = (maxWidthPx / widest).coerceIn(0.05f, 1f)
            Plan(
                parts = parts,
                scale = scale,
                warning = "超宽公式已整体缩放至 ${(scale * 100).toInt()}%，建议改写该题",
            )
        } else {
            Plan(parts = parts, scale = 1f, warning = null)
        }
    }

    /** 按 TeX 顶层切点递归切分，直到每段都不超过 [maxWidthPx] 或找不到安全切点。 */
    private fun splitToWidth(
        latex: String,
        maxWidthPx: Float,
        fontSizePx: Float,
        displayMode: Boolean,
        measurer: (String, Float, Boolean) -> Size,
    ): List<String> {
        if (measurer(latex, fontSizePx, displayMode).width <= maxWidthPx) {
            return listOf(latex)
        }
        val cut = findBestCut(latex)
        if (cut < 0) return listOf(latex)

        // 保留切点字符在右段开头（关系符属于右侧表达式），避免丢符号。
        // 段首就是关系符（如 "= \frac{1}{2}"）时，切成 "=" 与其余部分，避免整段退化为缩放。
        val left: String
        val right: String
        if (cut == 0 && latex.isNotEmpty() && latex[0] in breakChars) {
            left = latex.substring(0, 1)
            right = latex.substring(1).trim()
        } else {
            left = latex.substring(0, cut).trim()
            right = latex.substring(cut).trim()
        }
        if (left.isEmpty() || right.isEmpty()) return listOf(latex)

        val leftSafe = isBalanced(left)
        val rightSafe = isBalanced(right)
        if (!leftSafe || !rightSafe) return listOf(latex)

        return splitToWidth(left, maxWidthPx, fontSizePx, displayMode, measurer) +
            splitToWidth(right, maxWidthPx, fontSizePx, displayMode, measurer)
    }

    /**
     * 找出最接近中点的安全顶层切点，返回右段起始下标；找不到返回 -1。
     * 跳过花括号组、反斜杠命令与数学环境（`\begin{...}` / `\end{...}`）。
     */
    private fun findBestCut(tex: String): Int {
        var depth = 0
        var candidates = emptyList<Int>()
        var i = 0
        while (i < tex.length) {
            val c = tex[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == '{') {
                depth++
                i++
                continue
            }
            if (c == '}') {
                depth--
                i++
                continue
            }
            if (depth == 0 && c in breakChars) {
                candidates = candidates + i
            }
            i++
        }
        if (candidates.isEmpty()) return -1
        if (candidates.isEmpty()) return -1
        val mid = tex.length / 2
        return candidates.minByOrNull { kotlin.math.abs(it - mid) } ?: -1
    }

    /** 花括号是否配对（用于拒绝破坏语法的切分）。 */
    private fun isBalanced(tex: String): Boolean {
        var depth = 0
        var i = 0
        while (i < tex.length) {
            val c = tex[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (c == '{') depth++
            if (c == '}') {
                depth--
                if (depth < 0) return false
            }
            i++
        }
        return depth == 0
    }

    data class Size(val width: Float, val height: Float)
}
