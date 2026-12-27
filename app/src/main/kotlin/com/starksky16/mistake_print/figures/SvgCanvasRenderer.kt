package com.starksky16.mistake_print.figures

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import kotlin.math.*

/** 轻量 SVG 题图渲染器（只支持 [kSvgPrompt] 白名单图元，无外部依赖）。
 *
 * 出图走的是 Android Canvas 同步绘制链路，不能异步等待；覆盖提示词里的
 * line / polyline / polygon / circle / ellipse / path / rect / text，
 * 以及 transform 中的 translate / scale / matrix，足够 AI 生成的平面几何、电路图。
 */
object SvgCanvasRenderer {
    private val elementRegex = Regex("<(line|polyline|polygon|circle|ellipse|path|rect|text|g)\\b([^>]*?)(/?)>", RegexOption.IGNORE_CASE)
    private val attrRegex = Regex("([\\w:-]+)\\s*=\\s*[\"']([^\"']*)[\"']")
    private val numRegex = Regex("[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?")

    fun draw(
        canvas: Canvas,
        source: String,
        width: Float,
        height: Float,
        assets: android.content.res.AssetManager,
    ) {
        val normalized = normalizeSvgViewBox(ensureSvgFontFamily(source))
        val rect = svgViewBoxRect(normalized)
        val vx = rect[0]; val vy = rect[1]; val vw = rect[2]; val vh = rect[3]
        if (vw <= 0 || vh <= 0) return

        val saved = canvas.save()
        try {
            canvas.clipRect(0f, 0f, width, height)
            canvas.drawColor(Color.WHITE)
            val scale = minOf(width / vw, height / vh).toFloat()
            val tx = (width - (vw * scale).toFloat()) / 2f - (vx * scale).toFloat()
            val ty = (height - (vh * scale).toFloat()) / 2f - (vy * scale).toFloat()
            canvas.translate(tx, ty)
            canvas.scale(scale, scale)

            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 16f
                typeface = Typeface.createFromAsset(assets, "fonts/NotoSansSC-VariableFont_wght.ttf")
            }
            renderElements(canvas, normalized, paint, textPaint, inheritedDash = null)
        } finally {
            canvas.restoreToCount(saved)
        }
    }

    private fun renderElements(
        canvas: Canvas,
        source: String,
        paint: Paint,
        textPaint: Paint,
        inheritedDash: FloatArray?,
    ) {
        for (m in elementRegex.findAll(source)) {
            val tag = m.groupValues[1].lowercase()
            val attrs = parseAttrs(m.groupValues[2])
            val dash = attrs["stroke-dasharray"]?.let(::parseDash) ?: inheritedDash
            val saved = canvas.save()
            try {
                attrs["transform"]?.let { applyTransform(canvas, it) }
                val strokeW = attrs["stroke-width"]?.toDoubleOrNull()?.toFloat()
                val strokeColor = attrs["stroke"]?.let(::parseColor)
                val fillColor = attrs["fill"]?.let(::parseColor)
                val effectiveDash = dash?.let { DashPathEffect(it, 0f) }

                fun strokePaint(): Paint = paint.apply {
                    strokeWidth = strokeW ?: 1.5f
                    color = strokeColor ?: Color.BLACK
                    pathEffect = effectiveDash
                    style = Paint.Style.STROKE
                }

                when (tag) {
                    "g" -> Unit // 分组只继承 transform 与 dash，子元素由主循环继续处理
                    "line" -> {
                        val x1 = attrs.num("x1"); val y1 = attrs.num("y1")
                        val x2 = attrs.num("x2"); val y2 = attrs.num("y2")
                        canvas.drawLine(x1, y1, x2, y2, strokePaint())
                    }
                    "rect" -> {
                        val x = attrs.num("x"); val y = attrs.num("y")
                        val w = attrs.num("width"); val h = attrs.num("height")
                        if (fillColor != null && fillColor != Color.TRANSPARENT) {
                            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor; style = Paint.Style.FILL }
                            canvas.drawRect(x, y, x + w, y + h, p)
                        }
                        canvas.drawRect(x, y, x + w, y + h, strokePaint())
                    }
                    "circle" -> {
                        val cx = attrs.num("cx"); val cy = attrs.num("cy"); val r = attrs.num("r")
                        if (fillColor != null && fillColor != Color.TRANSPARENT) {
                            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor; style = Paint.Style.FILL }
                            canvas.drawCircle(cx, cy, r, p)
                        }
                        canvas.drawCircle(cx, cy, r, strokePaint())
                    }
                    "ellipse" -> {
                        val cx = attrs.num("cx"); val cy = attrs.num("cy")
                        val rx = attrs.num("rx"); val ry = attrs.num("ry")
                        val p = strokePaint()
                        if (fillColor != null && fillColor != Color.TRANSPARENT) {
                            p.style = Paint.Style.FILL_AND_STROKE
                            p.color = fillColor
                        }
                        canvas.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, p)
                    }
                    "polyline", "polygon" -> {
                        val pts = parseNumbers(attrs["points"] ?: "")
                        if (pts.size >= 4) {
                            val path = Path().apply {
                                moveTo(pts[0], pts[1])
                                for (i in 2 until pts.size - 1 step 2) lineTo(pts[i], pts[i + 1])
                                if (tag == "polygon") close()
                            }
                            val p = strokePaint()
                            if (tag == "polygon" && fillColor != null && fillColor != Color.TRANSPARENT) {
                                p.style = Paint.Style.FILL_AND_STROKE
                                p.color = fillColor
                            }
                            canvas.drawPath(path, p)
                        }
                    }
                    "path" -> drawPathData(canvas, attrs["d"] ?: "", strokePaint(), fillColor)
                    "text" -> {
                        val body = stripTags(source.substring(m.range.last + 1))
                        val size = attrs["font-size"]?.toDoubleOrNull()?.toFloat()
                        val p = Paint(textPaint).apply {
                            if (size != null) textSize = size
                            color = strokeColor ?: Color.BLACK
                        }
                        val x = attrs.num("x"); val y = attrs.num("y")
                        when (attrs["text-anchor"]) {
                            "middle" -> canvas.drawText(body, x - p.measureText(body) / 2f, y, p)
                            "end" -> canvas.drawText(body, x - p.measureText(body), y, p)
                            else -> canvas.drawText(body, x, y, p)
                        }
                    }
                }
            } finally {
                canvas.restoreToCount(saved)
            }
        }
    }

    private fun drawPathData(canvas: Canvas, d: String, paint: Paint, fillColor: Int?) {
        val tokens = Regex("[MmLlHhVvCcSsQqTtAaZz]|[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?")
            .findAll(d).map { it.value }.toList()
        val path = Path()
        var i = 0
        var cx = 0f; var cy = 0f; var sx = 0f; var sy = 0f
        var cmd = ""
        val nums: () -> Float = { tokens.getOrNull(i++)?.toFloatOrNull() ?: 0f }
        while (i < tokens.size) {
            val t = tokens[i]
            if (t.first().isLetter()) {
                cmd = t
                i++
                if (cmd == "Z" || cmd == "z") {
                    path.close()
                    cx = sx; cy = sy
                    continue
                }
            }
            when (cmd) {
                "M", "m" -> {
                    val x = nums(); val y = nums()
                    if (cmd == "m") { cx += x; cy += y } else { cx = x; cy = y }
                    path.moveTo(cx, cy); sx = cx; sy = cy
                    cmd = if (cmd == "m") "l" else "L"
                }
                "L", "l" -> {
                    val x = nums(); val y = nums()
                    if (cmd == "l") { cx += x; cy += y } else { cx = x; cy = y }
                    path.lineTo(cx, cy)
                }
                "H", "h" -> {
                    val x = nums(); cx = if (cmd == "h") cx + x else x
                    path.lineTo(cx, cy)
                }
                "V", "v" -> {
                    val y = nums(); cy = if (cmd == "v") cy + y else y
                    path.lineTo(cx, cy)
                }
                "C", "c" -> {
                    val x1 = nums(); val y1 = nums(); val x2 = nums(); val y2 = nums(); val x = nums(); val y = nums()
                    if (cmd == "c") {
                        path.cubicTo(cx + x1, cy + y1, cx + x2, cy + y2, cx + x, cy + y)
                        cx += x; cy += y
                    } else {
                        path.cubicTo(x1, y1, x2, y2, x, y); cx = x; cy = y
                    }
                }
                "Q", "q" -> {
                    val x1 = nums(); val y1 = nums(); val x = nums(); val y = nums()
                    if (cmd == "q") {
                        path.quadTo(cx + x1, cy + y1, cx + x, cy + y)
                        cx += x; cy += y
                    } else {
                        path.quadTo(x1, y1, x, y); cx = x; cy = y
                    }
                }
                else -> i++ // 不支持的命令（如 A 弧）跳过其参数，不阻塞整图
            }
        }
        val p = Paint(paint)
        if (fillColor != null && fillColor != Color.TRANSPARENT) {
            p.style = Paint.Style.FILL_AND_STROKE
            p.color = fillColor
        }
        canvas.drawPath(path, p)
    }

    private fun applyTransform(canvas: Canvas, raw: String) {
        for (m in Regex("(translate|scale|rotate|matrix)\\s*\\(([^)]*)\\)").findAll(raw)) {
            val v = parseNumbers(m.groupValues[2])
            when (m.groupValues[1]) {
                "translate" -> if (v.size >= 2) canvas.translate(v[0], v[1])
                "scale" -> if (v.isNotEmpty()) canvas.scale(v[0], v.getOrNull(1) ?: v[0])
                "rotate" -> if (v.isNotEmpty()) canvas.rotate(v[0])
                "matrix" -> if (v.size >= 6) {
                    canvas.concat(android.graphics.Matrix().apply {
                        setValues(floatArrayOf(v[0], v[2], v[4], v[1], v[3], v[5], 0f, 0f, 1f))
                    })
                }
            }
        }
    }

    private fun parseAttrs(raw: String): Map<String, String> =
        attrRegex.findAll(raw).associate { it.groupValues[1].lowercase() to it.groupValues[2] }

    private fun Map<String, String>.num(key: String): Float = this[key]?.toDoubleOrNull()?.toFloat() ?: 0f

    private fun parseNumbers(s: String): List<Float> = numRegex.findAll(s).mapNotNull { it.value.toFloatOrNull() }.toList()

    private fun parseDash(s: String): FloatArray? {
        val v = parseNumbers(s)
        return if (v.isEmpty()) null else v.toFloatArray()
    }

    private fun parseColor(s: String): Int? = when {
        s.equals("none", ignoreCase = true) -> Color.TRANSPARENT
        s.startsWith("#") -> {
            val hex = s.substring(1)
            runCatching {
                when (hex.length) {
                    3 -> Color.rgb(
                        hex[0].toString().repeat(2).toInt(16),
                        hex[1].toString().repeat(2).toInt(16),
                        hex[2].toString().repeat(2).toInt(16),
                    )
                    6 -> Color.parseColor("#$hex")
                    else -> null
                }
            }.getOrNull()
        }
        s.equals("black", ignoreCase = true) -> Color.BLACK
        s.equals("white", ignoreCase = true) -> Color.WHITE
        else -> null
    }

    /** 取 <text> 到闭合标签之间的纯文本。 */
    private fun stripTags(s: String): String {
        val end = s.indexOf('<')
        val body = if (end >= 0) s.substring(0, end) else s
        return body.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
    }
}
