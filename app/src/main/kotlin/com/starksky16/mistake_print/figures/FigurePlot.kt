package com.starksky16.mistake_print.figures

import android.content.res.AssetManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.starksky16.mistake_print.profiles.kMaxFigureDisplayWidthPx
import com.starksky16.mistake_print.profiles.kMinFigureDisplayWidthPx
import kotlin.math.*

/** 题图绘制参数（打印点）。 */
data class FigurePlotStyle(
    val axisWidth: Float = 1f,
    val curveWidth: Float = 2f,
    val tickLength: Float = 4f,
    val labelFontSize: Float = 11f,
    val arrowSize: Float = 5f,
    val margin: Float = 6f,
)

val kFigurePlotStyle = FigurePlotStyle()

/** 题图高度的下限（相对显示宽的倍数）。 */
const val kFigureMinHeightRatio: Double = 0.35
/** 题图高度的上限（相对显示宽的倍数）。 */
const val kFigureMaxHeightRatio: Double = 2.0
/** 题图高度的绝对下限（打印点）。 */
const val kFigureMinHeightDots: Double = 32.0
/** 题图高度的绝对上限（打印点）。 */
const val kFigureMaxHeightDots: Double = 420.0

/** 给定显示宽，按值域比例算出题图高度，并夹在可读区间内。 */
fun plotHeight(figure: FunctionFigure, width: Double): Double {
    val ratio = figure.ySpan / figure.xSpan
    val raw = width * ratio
    val minHeight = max(width * kFigureMinHeightRatio, kFigureMinHeightDots)
    val maxHeight = min(width * kFigureMaxHeightRatio, kFigureMaxHeightDots)
    return if (minHeight >= maxHeight) minHeight else raw.coerceIn(minHeight, maxHeight)
}

/** 图块高度：按原始纵横比算，再夹进与函数图共用的可读区间。 */
fun clampFigureHeight(width: Double, rawHeight: Double): Double {
    val minHeight = max(width * kFigureMinHeightRatio, kFigureMinHeightDots)
    val maxHeight = min(width * kFigureMaxHeightRatio, kFigureMaxHeightDots)
    return if (minHeight >= maxHeight) minHeight else rawHeight.coerceIn(minHeight, maxHeight)
}

/** 题图显示宽：夹在档案绝对区间与版心宽度以内（两道闸取交集）。 */
fun figureDisplayWidth(profile: com.starksky16.mistake_print.profiles.PaperProfile): Int {
    val upper = min(profile.printableDotsWidth, kMaxFigureDisplayWidthPx)
    return profile.figureDisplayWidthPx.coerceIn(
        kMinFigureDisplayWidthPx,
        if (upper > 0) upper else profile.printableDotsWidth,
    )
}

/** 数据坐标 ↔ 画布坐标换算。 */
private class Projector(
    val figure: FunctionFigure,
    val width: Float,
    val height: Float,
    margin: Float,
) {
    val left = margin
    val top = margin
    val right = max(margin + 1f, width - margin)
    val bottom = max(margin + 1f, height - margin)

    fun toDx(x: Double): Float = (left + (x - figure.xMin) / figure.xSpan * (right - left)).toFloat()
    fun toDy(y: Double): Float = (bottom - (y - figure.yMin) / figure.ySpan * (bottom - top)).toFloat()
}

/** 函数图绘制：坐标轴、刻度、标签、曲线，全部同步绘制在 Canvas 上。 */
fun drawFunctionPlot(
    canvas: Canvas,
    figure: FunctionFigure,
    width: Float,
    height: Float,
    assets: AssetManager,
    style: FigurePlotStyle = kFigurePlotStyle,
) {
    val project = Projector(figure, width, height, style.margin)
    // 必须裁剪：曲线在值域外会映射到图块之外很远的位置，不裁剪会画到相邻正文。
    val saved = canvas.save()
    try {
        canvas.clipRect(0f, 0f, width, height)
        val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            strokeWidth = style.axisWidth
            setStyle(Paint.Style.STROKE)
            strokeCap = Paint.Cap.BUTT
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = style.labelFontSize
            typeface = Typeface.createFromAsset(assets, "fonts/NotoSansSC-VariableFont_wght.ttf")
        }

        val axisY = project.toDy(0.0)
        val axisX = project.toDx(0.0)
        val hasXAxis = axisY >= 0f && axisY <= height
        val hasYAxis = axisX >= 0f && axisX <= width

        if (hasXAxis) {
            canvas.drawLine(0f, axisY, width, axisY, inkPaint)
            drawArrow(canvas, inkPaint, width, axisY, 1, 0, style.arrowSize)
        }
        if (hasYAxis) {
            canvas.drawLine(axisX, 0f, axisX, height, inkPaint)
            drawArrow(canvas, inkPaint, axisX, 0f, 0, -1, style.arrowSize)
        }
        drawTicks(canvas, figure, project, inkPaint, labelPaint, axisY, axisX, hasXAxis, hasYAxis, style)

        // 第一条实线，其余虚线：黑白打印没有颜色可用，线型是唯一区分手段。
        val curves = figure.compile()
        for (i in curves.indices) {
            val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                strokeWidth = style.curveWidth
                setStyle(Paint.Style.STROKE)
                strokeCap = if (i == 0) Paint.Cap.ROUND else Paint.Cap.BUTT
                if (i > 0) pathEffect = DashPathEffect(floatArrayOf(7f, 4f), 0f)
            }
            drawCurve(canvas, figure, project, curves[i], curvePaint, i > 0)
        }
    } finally {
        canvas.restoreToCount(saved)
    }
}

private fun drawArrow(
    canvas: Canvas, paint: Paint, tipX: Float, tipY: Float,
    dirX: Int, dirY: Int, size: Float,
) {
    if (dirX != 0) {
        canvas.drawLine(tipX, tipY, tipX - size, tipY - size * 0.6f, paint)
        canvas.drawLine(tipX, tipY, tipX - size, tipY + size * 0.6f, paint)
    } else {
        canvas.drawLine(tipX, tipY, tipX - size * 0.6f, tipY + size, paint)
        canvas.drawLine(tipX, tipY, tipX + size * 0.6f, tipY + size, paint)
    }
}

private fun drawTicks(
    canvas: Canvas,
    figure: FunctionFigure,
    project: Projector,
    paint: Paint,
    labelPaint: Paint,
    axisY: Float,
    axisX: Float,
    hasXAxis: Boolean,
    hasYAxis: Boolean,
    style: FigurePlotStyle,
) {
    val width = project.right + style.margin
    val height = project.bottom + style.margin
    val targetX = (width / 60).roundToInt().coerceIn(3, 9)
    val targetY = (height / 50).roundToInt().coerceIn(3, 8)
    val stepX = niceStep(figure.xSpan, targetX)
    val stepY = niceStep(figure.ySpan, targetY)
    val half = style.tickLength / 2f

    var vx = ceil(figure.xMin / stepX) * stepX
    var guard = 0
    while (vx <= figure.xMax + 1e-9 && guard++ < 200) {
        if (abs(vx) >= 1e-9 && hasXAxis) {
            val dx = project.toDx(vx)
            if (dx >= 0f && dx <= width) {
                canvas.drawLine(dx, axisY - half, dx, axisY + half, paint)
                val below = axisY + half + style.labelFontSize + 2 <= height
                val text = tickLabel(vx)
                val tw = labelPaint.measureText(text)
                val dy = if (below) axisY + half + 1 + style.labelFontSize else axisY - half - 1
                canvas.drawText(text, dx - tw / 2f, dy, labelPaint)
            }
        }
        vx += stepX
    }

    var vy = ceil(figure.yMin / stepY) * stepY
    guard = 0
    while (vy <= figure.yMax + 1e-9 && guard++ < 200) {
        if (abs(vy) >= 1e-9 && hasYAxis) {
            val dy = project.toDy(vy)
            if (dy >= 0f && dy <= height) {
                canvas.drawLine(axisX - half, dy, axisX + half, dy, paint)
                val left = axisX - half - 2 > style.labelFontSize * 2
                val text = tickLabel(vy)
                val tw = labelPaint.measureText(text)
                val dx = if (left) axisX - half - 2 - tw else axisX + half + 2
                canvas.drawText(text, dx, dy, labelPaint)
            }
        }
        vy += stepY
    }

    if (hasXAxis && hasYAxis) {
        canvas.drawText("0", axisX - half - 2 - labelPaint.measureText("0"), axisY + half + 1 + style.labelFontSize, labelPaint)
    }
}

private fun drawCurve(
    canvas: Canvas,
    figure: FunctionFigure,
    project: Projector,
    curve: CompiledExpression,
    paint: Paint,
    dashed: Boolean,
) {
    val samples = (project.right - project.left).roundToInt().coerceIn(64, 1200)
    val points = mutableListOf<Pair<Float, Float>>()
    val breakPx = (project.bottom - project.top) * 0.5f
    val height = project.bottom + kFigurePlotStyle.margin

    fun flush() {
        if (points.size >= 2) {
            val path = Path()
            path.moveTo(points.first().first, points.first().second)
            for (i in 1 until points.size) path.lineTo(points[i].first, points[i].second)
            canvas.drawPath(path, paint)
        }
        points.clear()
    }

    var lastY: Float? = null
    for (i in 0..samples) {
        val x = figure.xMin + figure.xSpan * i / samples
        val y = curve.eval(x)
        if (y == null) {
            flush()
            lastY = null
            continue
        }
        val dy = project.toDy(y)
        if (dy < -height || dy > height * 2) {
            flush()
            lastY = null
            continue
        }
        if (lastY != null && abs(dy - lastY) > breakPx) flush()
        points.add(project.toDx(x) to dy)
        lastY = dy
    }
    flush()
}
