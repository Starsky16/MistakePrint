package com.starksky16.mistake_print.figures

import org.json.JSONObject
import kotlin.math.roundToInt

/** 题图规格的联合类型：一张图「怎么来的」。
 *
 * 这里是**生图与插入的解耦点**：图块（正文里的 `[[figN]]`）只知道「有个图，id 是
 * X」，完全不知道这张图是函数算出来的、还是相册里选的。渲染端按 [kind] 分发，
 * 加一种新图源 = 加一个子类 + 一个分支。
 */
sealed class FigureSpec {
    /** 稳定的类型标识，落盘用；不要用运行时的类名。 */
    abstract val kind: String

    /** 序列化：只存「怎么画」，不存像素。 */
    abstract fun toJson(): JSONObject

    companion object {
        /** 从落盘数据还原；认不出或缺关键字段时返回 null（版式层画占位框并告警）。 */
        fun fromJson(kind: String?, json: JSONObject): FigureSpec? = when (kind) {
            FunctionSpec.kindName -> FunctionSpec(FunctionFigure.fromJson(json))
            SvgSpec.kindName -> {
                val source = json.optString("source", "")
                if (source.isBlank()) null
                else SvgSpec(source, readInt(json, "width", 0), readInt(json, "height", 0))
            }
            RasterSpec.kindName -> {
                val file = json.optString("file", "")
                if (file.isEmpty()) null
                else RasterSpec(file, readInt(json, "width", 0), readInt(json, "height", 0))
            }
            else -> null
        }

        private fun readInt(json: JSONObject, key: String, fallback: Int): Int =
            when (val v = json.opt(key)) {
                is Number -> v.toInt()
                is String -> v.toIntOrNull() ?: fallback
                else -> fallback
            }
    }
}

/** 函数图：由表达式现场算出来画；库里只存表达式与值域，换机型或改显示宽都按新宽度重画。 */
data class FunctionSpec(val figure: FunctionFigure) : FigureSpec() {
    override val kind: String = kindName

    override fun toJson(): JSONObject = figure.toJson()

    companion object {
        const val kindName: String = "function"
    }
}

/** 位图：相册选入、或从别的 App 分享进来的图片。
 *
 * 像素落在 `<root>/figures/<file>`，本规格只记文件名与原始尺寸。位图在**导入时**
 * 就已经抖动成纯黑白，所以后面统一走阈值二值化也不会再被破坏。
 */
data class RasterSpec(
    val file: String,
    val width: Int,
    val height: Int,
) : FigureSpec() {
    override val kind: String = kindName

    override fun toJson(): JSONObject = JSONObject().apply {
        put("file", file)
        put("width", width)
        put("height", height)
    }

    companion object {
        const val kindName: String = "raster"
    }
}

/** 矢量图：AI 生成（或手写）的 SVG 源码。
 *
 * 覆盖平面几何、立体几何、电路图这类「用表达式描述不了、又不想拍照」的题图。
 * ⚠️ 唯一的硬要求是**文字必须带 `font-family`**，入口处会统一兜一层
 * [ensureSvgFontFamily] 把漏写的 `<text>` 补上。
 */
data class SvgSpec(
    val source: String,
    val width: Int,
    val height: Int,
) : FigureSpec() {
    override val kind: String = kindName

    override fun toJson(): JSONObject = JSONObject().apply {
        put("source", source)
        put("width", width)
        put("height", height)
    }

    companion object {
        const val kindName: String = "svg"
    }
}

/** 给所有没写 `font-family` 的 `<text>` 补上字体族。
 *
 * SVG 渲染器不会自动继承应用字体，缺省会落到不存在的族上，结果是文字变成方块。
 */
fun ensureSvgFontFamily(source: String, family: String = "NotoSansSC"): String {
    val textTag = Regex("<text\\b([^>]*)>", RegexOption.IGNORE_CASE)
    val hasFont = Regex("font-family\\s*=", RegexOption.IGNORE_CASE)
    return textTag.replace(source) { m ->
        val attrs = m.groupValues[1]
        if (hasFont.containsMatchIn(attrs)) m.value else "<text$attrs font-family=\"$family\">"
    }
}

/** 读出 viewBox 的完整矩形 `(x, y, w, h)`；没有 viewBox 时退回 width/height。 */
fun svgViewBoxRect(source: String): DoubleArray {
    val m = Regex(
        "viewBox\\s*=\\s*[\"']\\s*([-\\d.]+)[\\s,]+([-\\d.]+)[\\s,]+([\\d.]+)[\\s,]+([\\d.]+)",
        RegexOption.IGNORE_CASE,
    ).find(source)
    if (m != null) {
        return doubleArrayOf(
            m.groupValues[1].toDoubleOrNull() ?: 0.0,
            m.groupValues[2].toDoubleOrNull() ?: 0.0,
            m.groupValues[3].toDoubleOrNull() ?: 0.0,
            m.groupValues[4].toDoubleOrNull() ?: 0.0,
        )
    }
    val (w, h) = svgViewBoxSize(source)
    return doubleArrayOf(0.0, 0.0, w.toDouble(), h.toDouble())
}

/** 从 SVG 源码里读 viewBox 的宽高；读不出来返回 (0, 0)。 */
fun svgViewBoxSize(source: String): Pair<Int, Int> {
    val box = Regex(
        "viewBox\\s*=\\s*[\"']\\s*[-\\d.]+[\\s,]+[-\\d.]+[\\s,]+([\\d.]+)[\\s,]+([\\d.]+)",
        RegexOption.IGNORE_CASE,
    ).find(source)
    if (box != null) {
        return (box.groupValues[1].toDoubleOrNull()?.roundToInt() ?: 0) to
            (box.groupValues[2].toDoubleOrNull()?.roundToInt() ?: 0)
    }
    val w = Regex("\\bwidth\\s*=\\s*[\"']([\\d.]+)", RegexOption.IGNORE_CASE)
        .find(source)?.groupValues?.get(1)
    val h = Regex("\\bheight\\s*=\\s*[\"']([\\d.]+)", RegexOption.IGNORE_CASE)
        .find(source)?.groupValues?.get(1)
    return (w?.toDoubleOrNull()?.roundToInt() ?: 0) to (h?.toDoubleOrNull()?.roundToInt() ?: 0)
}
