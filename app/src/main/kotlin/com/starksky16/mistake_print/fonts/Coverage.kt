package com.starksky16.mistake_print.fonts

import java.io.File

// 字形覆盖断言的计算层（计划 P4 第 3 条「cmap 覆盖断言」）。
//
// 与 `FontCmap.kt` 分工：`FontCmap.kt` 只解析单张字体的 cmap；本文件负责「多张字体
// 合起来的覆盖集合 / 缺失列表」，是一个**纯函数**（输入字体路径 + 文本，输出
// 覆盖集合与缺失码位），构建期脚本与单元测试都可直接调用，不依赖 Flutter。

/** 一张字体的覆盖结果。 */
data class FontCoverage(
    /** 字体文件路径（诊断输出用）。 */
    val path: String,
    /** 该字体覆盖的码位（只含能映射到非 0 字形的码位）。 */
    val covered: Set<Int>,
)

/** 多张字体合并后的覆盖报告。 */
data class CoverageReport(
    /** 全部字体合起来的覆盖集合。 */
    val covered: Set<Int>,
    /** 抽样文本里没有被任何字体覆盖的码位（升序、去重）。 */
    val missing: List<Int>,
) {
    val isComplete: Boolean get() = missing.isEmpty()

    /** 把缺失码位排成可读的一行（`U+2322` 这类），便于失败信息直接贴出来。 */
    fun describeMissing(): String = missing.joinToString("、") { cp ->
        "U+${cp.toString(16).uppercase().padStart(4, '0')}"
    }
}

/** 需要字形覆盖的码位判定：跳过控制字符、空白与代理区。
 *
 * 换行/制表/空格由排版引擎处理，不需要字形；代理区不是合法码位。
 */
fun needsGlyph(cp: Int): Boolean {
    if (cp < 0x20 || cp == 0x7F) return false // C0 控制字符 + DEL
    if (cp >= 0x80 && cp <= 0x9F) return false // C1 控制字符
    if (cp >= 0xD800 && cp <= 0xDFFF) return false // 代理区
    if (cp == 0x20 || cp == 0x3000 || cp == 0x00A0) return false // 空格类
    if (cp > 0x10FFFF) return false
    return true
}

/** 解析字体文件，返回合并覆盖集合。
 *
 * 输入是路径列表；只读文件，不缓存。
 */
fun coveredCodePoints(fontPaths: Iterable<String>): Set<Int> {
    val covered = mutableSetOf<Int>()
    for (path in fontPaths) {
        val cmap = parseFontCmapFromBytes(File(path).readBytes())
        covered.addAll(cmap.covered)
    }
    return covered
}

/** 计算 [text] 的码位覆盖情况并**在缺失时抛错**：缺失码位会逐个列在异常信息里。
 *
 * 这是给「构建期 / debug 期断言」用的入口；只想拿报告不想抛错时用
 * [checkCoverage]。
 */
fun assertFontCoverage(
    fontPaths: Iterable<String>,
    text: String,
    label: String? = null,
): CoverageReport {
    val report = checkCoverage(fontPaths = fontPaths, text = text)
    if (report.missing.isNotEmpty()) {
        throw FormatException(
            "${label ?: "文本"} 有 ${report.missing.size} 个码位没有任何内置字体覆盖：" +
                report.describeMissing(),
        )
    }
    return report
}

/** 计算 [text] 的码位覆盖情况：[fontPaths] 里任意一张字体覆盖到即算覆盖。
 *
 * 纯函数：只读字体文件，无全局状态、无 Flutter 依赖。
 */
fun checkCoverage(
    fontPaths: Iterable<String>,
    text: String,
): CoverageReport {
    val covered = coveredCodePoints(fontPaths)
    val missing = mutableSetOf<Int>()
    for (cp in text.codePoints()) {
        if (!needsGlyph(cp)) continue
        if (!covered.contains(cp)) missing.add(cp)
    }
    val ordered = missing.toList().sorted()
    return CoverageReport(covered = covered, missing = ordered)
}
