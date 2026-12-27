package com.starksky16.mistake_print.figures

import kotlin.math.*

/** SVG 包围盒换算：把 viewBox 扩到能装下全部图元。
 *
 * AI 生成的 SVG 经常「viewBox 写得很小、图形坐标却超出去」，而 SVG 根元素按规范
 * 把 viewBox 外的内容裁掉。做法：扫一遍所有图元的坐标，算出真实包围盒，和原 viewBox
 * 取并集，再留一点内边距。只扩不缩——没有超出时原样返回。
 */
fun normalizeSvgViewBox(source: String, padding: Double = 0.04): String {
    if (!Regex("<svg", RegexOption.IGNORE_CASE).containsMatchIn(source)) return source
    val rect = svgViewBoxRect(source)
    val vx = rect[0]; val vy = rect[1]; val vw = rect[2]; val vh = rect[3]
    if (vw <= 0 || vh <= 0) return source

    val content = svgContentBounds(source) ?: return source
    val left = min(vx, content[0])
    val top = min(vy, content[1])
    val right = max(vx + vw, content[2])
    val bottom = max(vy + vh, content[3])

    // 没超出（容差半个单位）：不动，省得无谓改变原图。
    val eps = 0.5
    if (abs(left - vx) < eps && abs(top - vy) < eps &&
        abs(right - (vx + vw)) < eps && abs(bottom - (vy + vh)) < eps
    ) {
        return source
    }

    val padX = (right - left) * padding
    val padY = (bottom - top) * padding
    val nx = left - padX
    val ny = top - padY
    val nw = right - left + padX * 2
    val nh = bottom - top + padY * 2

    return Regex(
        "viewBox\\s*=\\s*[\"'][^\"']*[\"']",
        RegexOption.IGNORE_CASE,
    ).replaceFirst(source, "viewBox=\"${fmtSvgNum(nx)} ${fmtSvgNum(ny)} ${fmtSvgNum(nw)} ${fmtSvgNum(nh)}\"")
}

/** 所有图元的真实包围盒；一个都解析不出来时返回 null。 */
private fun svgContentBounds(source: String): DoubleArray? {
    var box: DoubleArray? = null
    fun take(x: Double, y: Double) {
        if (!x.isFinite() || !y.isFinite()) return
        val b = box
        box = if (b == null) {
            doubleArrayOf(x, y, x, y)
        } else {
            b[0] = min(b[0], x); b[1] = min(b[1], y)
            b[2] = max(b[2], x); b[3] = max(b[3], y)
            b
        }
    }

    val element = Regex(
        "<(line|rect|circle|ellipse|polygon|polyline|text|path)\\b([^>]*)>",
        RegexOption.IGNORE_CASE,
    )
    for (match in element.findAll(source)) {
        val tag = match.groupValues[1].lowercase()
        val rawAttrs = match.groupValues[2]
        val a = attrs(rawAttrs)
        fun get(key: String, fallback: Double = 0.0): Double = a[key] ?: fallback

        when (tag) {
            "line" -> {
                take(get("x1"), get("y1"))
                take(get("x2"), get("y2"))
            }
            "rect" -> {
                val x = get("x"); val y = get("y")
                take(x, y)
                take(x + get("width"), y + get("height"))
            }
            "circle" -> {
                val r = get("r")
                take(get("cx") - r, get("cy") - r)
                take(get("cx") + r, get("cy") + r)
            }
            "ellipse" -> {
                take(get("cx") - get("rx"), get("cy") - get("ry"))
                take(get("cx") + get("rx"), get("cy") + get("ry"))
            }
            "polygon", "polyline" -> {
                for ((x, y) in pairs(rawAttrs, "points")) take(x, y)
            }
            "text" -> {
                // 文字位置是基线起点，宽度按字号粗估：宁可框大一点也别切掉字尾。
                val size = a["font-size"] ?: 16.0
                val x = get("x"); val y = get("y")
                take(x, y - size)
                take(x + size * 6, y + size * 0.4)
            }
            "path" -> {
                for ((x, y) in pathPoints(rawAttrs)) take(x, y)
            }
        }
    }
    return box
}

/** 从属性串里取 `<名>="<数值>"`，只保留能解析成数字的。 */
private fun attrs(raw: String): Map<String, Double> {
    val result = mutableMapOf<String, Double>()
    for (m in Regex("([\\w-]+)\\s*=\\s*[\"']([-\\d.]+)").findAll(raw)) {
        val value = m.groupValues[2].toDoubleOrNull() ?: continue
        result[m.groupValues[1].lowercase()] = value
    }
    // font-size 可能带单位（16px），单独兜一下。
    val fs = Regex("font-size\\s*=\\s*[\"']([-\\d.]+)", RegexOption.IGNORE_CASE)
        .find(raw)?.groupValues?.get(1)?.toDoubleOrNull()
    if (fs != null) result["font-size"] = fs
    return result
}

/** 解析 `points="10,20 30,40"` 这种数对序列。 */
private fun pairs(raw: String, attr: String): List<Pair<Double, Double>> {
    val m = Regex("$attr\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
        .find(raw) ?: return emptyList()
    return numberPairs(m.groupValues[1])
}

/** 从路径 `d` 里粗略提取坐标点。
 *
 * 不区分绝对/相对命令——相对坐标按原值参与包围盒会偏，但作为「图被裁了，扩一点」
 * 的兜底足够：宁可框大一圈，也不要切掉图形。
 */
private fun pathPoints(raw: String): List<Pair<Double, Double>> {
    val m = Regex("\\bd\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
        .find(raw) ?: return emptyList()
    return numberPairs(m.groupValues[1])
}

private fun numberPairs(s: String): List<Pair<Double, Double>> {
    val nums = Regex("[-\\d.]+").findAll(s).mapNotNull { it.value.toDoubleOrNull() }.toList()
    val out = mutableListOf<Pair<Double, Double>>()
    var i = 0
    while (i + 1 < nums.size) {
        out.add(nums[i] to nums[i + 1])
        i += 2
    }
    return out
}

private fun fmtSvgNum(v: Double): String {
    if (v == floor(v)) return v.toInt().toString()
    return "%.1f".format(v).trimEnd('0').trimEnd('.')
}
