package com.starksky16.mistake_print.render

import android.content.res.AssetManager
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.starksky16.mistake_print.domain.Token
import com.starksky16.mistake_print.domain.TokenKind
import com.starksky16.mistake_print.domain.tokenize
import com.starksky16.mistake_print.profiles.OversizeStrategy
import com.starksky16.mistake_print.profiles.PaperProfile
import io.ratex.DisplayList
import io.ratex.RaTeXEngine
import io.ratex.RaTeXFontLoader
import io.ratex.RaTeXRenderer
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * 题干 → 固定点阵宽度的布局结果。
 *
 * 一切尺寸以「打印机点」为单位；宽度严格等于 [PaperProfile.printableDotsWidth]。
 * 正文由 Paint.breakText 按点阵宽度折行，公式由 [MathBreak] 按真实宽度断行/缩放，
 * 断不开时给出告警而不静默裁切。
 */
object DocumentLayout {
    data class Run(
        val text: String? = null,
        val latex: String? = null,
        val displayList: DisplayList? = null,
        val x: Float,
        val y: Float,
        val fontSizePx: Float,
        val scale: Float = 1f,
    )

    data class Result(
        val widthDots: Int,
        val heightDots: Int,
        val runs: List<Run>,
        val warnings: List<String>,
    )

    /** 热敏纸白底；离屏树必须自带白底，否则二值化后整张图变全黑。 */
    const val PAPER_WHITE: Int = Color.WHITE
    const val INK: Int = Color.BLACK
    const val BODY_FONT = "NotoSansSC"
    const val SYMBOL_FONT = "STIXTwoMath"

    fun layout(
        text: String,
        profile: PaperProfile,
        assets: AssetManager,
    ): Result {
        val width = profile.printableDotsWidth.toFloat()
        val bodyPaint = bodyPaint(assets, profile.bodyFontPx.toFloat())
        val lineHeight = (profile.bodyFontPx * profile.lineHeight).toFloat()
        val gap = (profile.bodyFontPx * 0.5).roundToInt().toFloat()
        val warnings = mutableListOf<String>()
        val runs = mutableListOf<Run>()
        var y = 0f

        fun flushParagraph(paragraph: List<Token>, alignCenter: Boolean) {
            if (paragraph.isEmpty()) return
            val lineRuns = mutableListOf<Run>()
            var x = 0f
            var maxLineHeight = lineHeight

            fun newLine() {
                if (lineRuns.isNotEmpty()) {
                    val offset = if (alignCenter) (width - x) / 2f else 0f
                    for (r in lineRuns) {
                        runs.add(r.copy(x = r.x + offset.coerceAtLeast(0f), y = y))
                    }
                    y += maxLineHeight
                    lineRuns.clear()
                    x = 0f
                    maxLineHeight = lineHeight
                }
            }

            for (token in paragraph) {
                if (token.kind == TokenKind.text) {
                    val lines = token.value.split('\n')
                    for (i in lines.indices) {
                        if (i > 0) newLine()
                        val line = lines[i]
                        if (line.isEmpty()) continue
                        var pos = 0
                        while (pos < line.length) {
                            val avail = width - x
                            if (avail <= 0f) {
                                newLine()
                                continue
                            }
                            val count = bodyPaint.breakText(line, pos, line.length, true, avail, null)
                            if (count <= 0) {
                                // 单个字形比整行还宽：强制放一个字符，避免死循环。
                                val chunk = line.substring(pos, pos + 1)
                                lineRuns.add(Run(text = chunk, x = x, y = y, fontSizePx = profile.bodyFontPx.toFloat()))
                                x += bodyPaint.measureText(chunk)
                                newLine()
                                pos++
                                continue
                            }
                            val chunk = line.substring(pos, pos + count)
                            lineRuns.add(Run(text = chunk, x = x, y = y, fontSizePx = profile.bodyFontPx.toFloat()))
                            x += bodyPaint.measureText(chunk)
                            pos += count
                            if (pos < line.length) newLine()
                        }
                    }
                } else {
                    val displayMode = token.kind == TokenKind.blockMath
                    if (displayMode && lineRuns.isNotEmpty()) newLine()
                    val fontSize = profile.mathFontPx.toFloat()
                    val plan = MathBreak.plan(
                        latex = token.value,
                        maxWidthPx = width,
                        fontSizePx = fontSize,
                        displayMode = displayMode,
                    )
                    if (plan.warning != null) warnings.add(plan.warning)
                    for (part in plan.parts) {
                        val dl: DisplayList = RaTeXEngine.parseBlocking(part, displayMode)
                        val partWidth = MathBreak.measure(part, fontSize, displayMode).width * plan.scale
                        val partHeight = dl.height.toFloat() * plan.scale
                        if (x > 0f && x + partWidth > width) newLine()
                        lineRuns.add(
                            Run(
                                latex = part,
                                displayList = dl,
                                x = x,
                                y = y,
                                fontSizePx = fontSize,
                                scale = plan.scale,
                            )
                        )
                        x += partWidth
                        maxLineHeight = maxOf(maxLineHeight, partHeight)
                    }
                    if (displayMode) newLine()
                }
            }
            newLine()
        }

        val blocks = mutableListOf<List<Token>>()
        var paragraph = mutableListOf<Token>()
        for (token in tokenize(text)) {
            if (token.kind == TokenKind.blockMath) {
                if (paragraph.isNotEmpty()) {
                    blocks.add(paragraph)
                    paragraph = mutableListOf()
                }
                blocks.add(listOf(token))
            } else if (token.kind == TokenKind.text && token.value.contains('\n')) {
                val lines = token.value.split('\n')
                for (i in lines.indices) {
                    if (i > 0) {
                        blocks.add(paragraph)
                        paragraph = mutableListOf()
                    }
                    if (lines[i].isNotEmpty()) {
                        paragraph.add(Token(TokenKind.text, lines[i], token.warning))
                    }
                }
            } else {
                paragraph.add(token)
            }
        }
        if (paragraph.isNotEmpty()) blocks.add(paragraph)

        if (blocks.size > 1) y += gap * (blocks.size - 1)
        for (block in blocks) {
            val isBlockMath = block.size == 1 && block[0].kind == TokenKind.blockMath
            flushParagraph(block, alignCenter = isBlockMath)
            if (blocks.size > 1) y += gap
        }

        return Result(
            widthDots = profile.printableDotsWidth,
            heightDots = ceil(y.toDouble()).toInt().coerceAtLeast(1),
            runs = runs,
            warnings = warnings,
        )
    }

    /** 正文字体：显式 w400，避免可变字体取偏细实例加剧热敏纸断线。 */
    fun bodyPaint(assets: AssetManager, fontSizePx: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.createFromAsset(assets, "fonts/NotoSansSC-VariableFont_wght.ttf")
        textSize = fontSizePx
        color = INK
        // 固定字重 400，不随系统字体缩放设置漂移。
        letterSpacing = 0f
    }

    /** 在 Canvas 上绘制一份布局结果；超采样倍率由调用方通过 matrix 预先缩放。 */
    fun draw(
        canvas: android.graphics.Canvas,
        result: Result,
        assets: AssetManager,
    ) {
        canvas.drawColor(PAPER_WHITE)
        val bodyPaints = mutableMapOf<Float, Paint>()
        for (run in result.runs) {
            if (run.text != null) {
                val paint = bodyPaints.getOrPut(run.fontSizePx) {
                    bodyPaint(assets, run.fontSizePx)
                }
                canvas.drawText(run.text, run.x, run.y + run.fontSizePx * 0.9f, paint)
            } else if (run.displayList != null) {
                val renderer = RaTeXRenderer(
                    run.displayList,
                    run.fontSizePx,
                ) { RaTeXFontLoader.getTypeface(it) }
                val saved = canvas.save()
                try {
                    canvas.translate(run.x, run.y)
                    if (run.scale != 1f) canvas.scale(run.scale, run.scale)
                    renderer.draw(canvas)
                } finally {
                    canvas.restoreToCount(saved)
                }
            }
        }
    }
}
