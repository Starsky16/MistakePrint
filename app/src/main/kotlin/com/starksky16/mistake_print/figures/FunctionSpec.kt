package com.starksky16.mistake_print.figures

import org.json.JSONObject
import kotlin.math.*

/** 一张函数图的数据规格：只存表达式与范围，不存像素。
 *
 * 插入时按当时的显示宽画一遍给用户看，真正出图时再按纸张的点宽重画，
 * 这样换机型/改显示宽都不糊，库里也只占几百字节。
 */
data class FunctionFigure(
    val expressions: List<String>,
    val xMin: Double,
    val xMax: Double,
    val yMin: Double,
    val yMax: Double,
) {
    val xSpan: Double get() = xMax - xMin
    val ySpan: Double get() = yMax - yMin

    /** 单条曲线的默认名（列表里显示）。 */
    val label: String
        get() = if (expressions.size == 1) "y=${expressions.first()}" else "${expressions.size} 条曲线"

    /** 编译成可求值的曲线；表达式在构造期已校验，这里理论上不会抛。 */
    fun compile(): List<CompiledExpression> = expressions.map { CompiledExpression.parse(it) }

    fun toJson(): JSONObject = JSONObject().apply {
        put("expressions", org.json.JSONArray(expressions))
        put("xMin", xMin)
        put("xMax", xMax)
        put("yMin", yMin)
        put("yMax", yMax)
    }

    companion object {
        /** 从 JSON 还原；字段缺失或类型不对时按默认值兜底（库文件坏了不该崩）。 */
        fun fromJson(json: JSONObject): FunctionFigure {
            val exprs = mutableListOf<String>()
            val raw = json.optJSONArray("expressions")
            if (raw != null) {
                for (i in 0 until raw.length()) exprs.add("${raw.get(i)}")
            } else {
                exprs.add("x")
            }
            fun read(key: String, fallback: Double): Double =
                when (val v = json.opt(key)) {
                    is Number -> v.toDouble()
                    is String -> v.toDoubleOrNull() ?: fallback
                    else -> fallback
                }
            return FunctionFigure(
                expressions = if (exprs.isEmpty()) listOf("x") else exprs.toList(),
                xMin = read("xMin", -6.0),
                xMax = read("xMax", 6.0),
                yMin = read("yMin", -6.0),
                yMax = read("yMax", 6.0),
            )
        }
    }
}

/** 把用户输入的一到多条 `y=f(x)` 表达式编译成一份函数图规格。
 *
 * 校验从严（[IllegalArgumentException] 带中文说明）：表达式空、`xMin >= xMax`、
 * `yMin >= yMax`、出现白名单外的字符或未知函数名，都在**绘制之前**失败，
 * 避免把脏字符串一路带到出图阶段才炸。
 */
fun buildFunctionFigure(
    expressions: List<String>,
    xMin: Double = -6.0,
    xMax: Double = 6.0,
    yMin: Double? = null,
    yMax: Double? = null,
): FunctionFigure {
    if (!xMin.isFinite() || !xMax.isFinite()) {
        throw IllegalArgumentException("x 轴范围必须是有限的数字")
    }
    if (!(xMin < xMax)) {
        throw IllegalArgumentException("x 轴范围不合法：最小值 ${formatNum(xMin)} 必须小于最大值 ${formatNum(xMax)}")
    }
    val low = yMin ?: xMin
    val high = yMax ?: xMax
    if (!low.isFinite() || !high.isFinite()) {
        throw IllegalArgumentException("y 轴范围必须是有限的数字")
    }
    if (!(low < high)) {
        throw IllegalArgumentException("y 轴范围不合法：最小值 ${formatNum(low)} 必须小于最大值 ${formatNum(high)}")
    }
    val trimmed = expressions.map { it.trim() }.filter { it.isNotEmpty() }
    if (trimmed.isEmpty()) {
        throw IllegalArgumentException("至少填写一条函数表达式，例如 x^2-2")
    }
    if (trimmed.size > 4) {
        throw IllegalArgumentException("一张图最多画 4 条曲线")
    }
    val normalized = trimmed.map { normalizeExpression(it) }
    // 归一化只保证语法正确，能求值才说明表达式有意义（例如 log(x) 全区间无定义）。
    for (expr in normalized) {
        val compiled = CompiledExpression.parse(expr)
        var any = false
        for (i in 0..64) {
            val x = xMin + (xMax - xMin) * i / 64
            if (compiled.eval(x) != null) {
                any = true
                break
            }
        }
        if (!any) {
            throw IllegalArgumentException("表达式 $expr 在 x∈[${formatNum(xMin)}, ${formatNum(xMax)}] 上没有定义")
        }
    }
    return FunctionFigure(normalized.toList(), xMin, xMax, low, high)
}

/** 数字格式化：整数不带 `.0`，其余最多保留 4 位小数并去掉尾零。 */
private fun formatNum(value: Double): String {
    if (value == floor(value)) return value.toInt().toString()
    return "%.4f".format(value).trimEnd('0').trimEnd('.')
}

/** 刻度步长：在 1/2/5×10ⁿ 里取最接近 `span / target` 的那个。
 *
 * 只用这三个系数，刻度值才会是 0.5、2、5 这类好读的数，不会出现 0.3333。
 */
fun niceStep(span: Double, target: Int): Double {
    if (span <= 0 || target <= 0) return 1.0
    val raw = span / target
    val magnitude = 10.0.pow(floor(log10(raw)))
    val normalized = raw / magnitude
    val factor = when {
        normalized <= 1 -> 1.0
        normalized <= 2 -> 2.0
        normalized <= 5 -> 5.0
        else -> 10.0
    }
    return factor * magnitude
}

/** 刻度值的显示文本（去掉浮点尾巴，`-0` 显示成 `0`）。 */
fun tickLabel(value: Double): String {
    if (abs(value) < 1e-9) return "0"
    val text = "%.4f".format(value).trimEnd('0').trimEnd('.')
    return if (text == "-0") "0" else text
}
