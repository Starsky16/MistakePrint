package com.starksky16.mistake_print.fonts

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

// TrueType/OpenType `cmap` 解析（计划 P4 第 3 条「cmap 覆盖断言」）。
//
// 设计约束（见 `d:\code\dev\plans\2026-09-23-mistake-print-p4-impl.md` §7 第 3 条）：
// - **零新依赖**：只用 `java.nio`，不引 `fontTools` 之类的工具；
// - **纯函数**：输入 TTF 字节或路径，输出覆盖集合（`Set<Int>`，Unicode 码位）；
// - 需要处理 **format 4**（BMP，platform 3 encoding 1 / platform 0）与
//   **format 12**（UCS-4，含增补平面，platform 3 encoding 10）子表。
//
// 覆盖判定按「码位能映射到非 0 字形」：TrueType 约定 glyph 0 是 `.notdef`，
// cmap 查到 0 即等于该字体没有这个字符（渲染出来是豆腐块）。
//
// 测试环境与构建期脚本都可直接调用，不依赖 Flutter。

/** 字体解析失败（Dart 版 FormatException 的 Kotlin 对应）。 */
class FormatException(message: String) : IllegalArgumentException(message)

/** 一张字体的 cmap 解析结果：码位 → 字形索引。
 *
 * 只保留能映射到**非 0** 字形（.notdef）的码位；其余视为缺失。
 */
class FontCmap(val glyphIds: Map<Int, Int>) {
    /** 覆盖的码位集合。 */
    val covered: Set<Int> get() = glyphIds.keys
}

/** 解析 TTF/OTF 字节里的 `cmap`，返回覆盖集合。
 *
 * 文件里同时存在 format 4 与 format 12 时以 format 12 为准（超集）。
 * 找不到可用的 cmap 子表时抛 [FormatException]。
 */
fun parseFontCmapFromBytes(bytes: ByteArray): FontCmap {
    val data = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)

    val tables = readTableDirectory(data)
    val cmapOffset = tables["cmap"] ?: throw FormatException("字体缺少 cmap 表")

    checkBounds(data, cmapOffset, 4, "cmap 头")
    val numTables = getUint16(data, cmapOffset + 2)
    checkBounds(data, cmapOffset + 4, numTables * 8, "cmap 编码记录")

    // 选出最佳子表：format 12 优先（覆盖增补平面），其次 format 4。
    var subtableOffset: Int? = null
    var bestFormat = -1
    for (i in 0 until numTables) {
        val record = cmapOffset + 4 + i * 8
        val platformId = getUint16(data, record)
        val encodingId = getUint16(data, record + 2)
        val offset = getUint32(data, record + 4)
        val sub = cmapOffset + offset.toInt()
        checkBounds(data, sub, 2, "cmap 子表头")
        val format = getUint16(data, sub)

        // Unicode 子表：platform 0（Unicode）；platform 3 只认 encoding 1/10。
        val isUnicode = platformId == 0 ||
            (platformId == 3 && (encodingId == 1 || encodingId == 10))
        if (!isUnicode) continue
        if (format != 4 && format != 12) continue
        if (format > bestFormat) {
            bestFormat = format
            subtableOffset = sub
        }
    }

    val chosenOffset = subtableOffset
        ?: throw FormatException("cmap 里没有可用的 format 4 / 12 Unicode 子表")

    val glyphIds = if (bestFormat == 12) {
        parseFormat12(data, chosenOffset)
    } else {
        parseFormat4(data, chosenOffset)
    }
    return FontCmap(glyphIds)
}

/** 解析字体文件（路径）。 */
fun parseFontCmapFromFile(path: String): FontCmap =
    parseFontCmapFromBytes(File(path).readBytes())

/** 读取 sfnt 表目录：tag → 表偏移。 */
private fun readTableDirectory(data: ByteBuffer): Map<String, Int> {
    checkBounds(data, 0, 12, "sfnt 头")
    val version = getUint32(data, 0)
    // 0x00010000 = TrueType，0x74727565 ('true')，0x4F54544F ('OTTO')。
    if (version != 0x00010000L && version != 0x74727565L && version != 0x4F54544FL) {
        throw FormatException("不是可识别的 sfnt 字体（version=0x${version.toString(16)}）")
    }
    val numTables = getUint16(data, 4)
    checkBounds(data, 12, numTables * 16, "sfnt 表目录")
    val tables = mutableMapOf<String, Int>()
    for (i in 0 until numTables) {
        val record = 12 + i * 16
        val tag = CharArray(4) { j -> data.get(record + j).toInt().toChar() }.concatToString()
        tables[tag] = getUint32(data, record + 8).toInt()
    }
    return tables
}

/** format 4：BMP 区间查表（segment mapping to delta values）。 */
private fun parseFormat4(data: ByteBuffer, table: Int): Map<Int, Int> {
    checkBounds(data, table, 16, "format 4 头")
    val length = getUint16(data, table + 2)
    checkBounds(data, table, length, "format 4 表体")
    val segCountX2 = getUint16(data, table + 6)
    val segCount = segCountX2 / 2
    if (segCount == 0) return emptyMap()

    val endBase = table + 14
    val startBase = endBase + segCountX2 + 2 // 跳过 endCode[] 后的 reservedPad
    val deltaBase = startBase + segCountX2
    val rangeBase = deltaBase + segCountX2

    checkBounds(data, endBase, segCountX2 * 4 + 2, "format 4 映射数组")

    val result = mutableMapOf<Int, Int>()
    for (i in 0 until segCount) {
        val end = getUint16(data, endBase + i * 2)
        val start = getUint16(data, startBase + i * 2)
        val delta = getUint16(data, deltaBase + i * 2)
        val rangeOffset = getUint16(data, rangeBase + i * 2)
        if (start > end || start == 0xFFFF) continue
        // 0xFFFF 是格式 4 的哨兵段，跳过（end == 0xFFFF 且 start == 0xFFFF）。
        for (code in start..end) {
            if (code > 0xFFFF) break
            // 代理区不是有效码位。
            if (code >= 0xD800 && code <= 0xDFFF) continue
            val glyph = glyphForFormat4(
                data,
                code = code,
                start = start,
                delta = delta,
                rangeOffset = rangeOffset,
                rangeBase = rangeBase,
                i = i,
            )
            if (glyph > 0) result[code] = glyph
        }
    }
    return result
}

private fun glyphForFormat4(
    data: ByteBuffer,
    code: Int,
    start: Int,
    delta: Int,
    rangeOffset: Int,
    rangeBase: Int,
    i: Int,
): Int {
    if (rangeOffset == 0) {
        return (code + delta) and 0xFFFF
    }
    // rangeOffset 是相对 rangeOffset 数组本元素的字节偏移；glyphIdArray 以
    // (code - start) 为下标，所以还要减去起始码位的 2 字节/码位偏移。
    val address = rangeBase + i * 2 + rangeOffset + (code - start) * 2
    if (address + 2 > data.limit()) return 0
    val glyph = getUint16(data, address)
    if (glyph == 0) return 0
    return (glyph + delta) and 0xFFFF
}

/** format 12：UCS-4 分组区间（segmented coverage）。 */
private fun parseFormat12(data: ByteBuffer, table: Int): Map<Int, Int> {
    checkBounds(data, table, 16, "format 12 头")
    val length = getUint32(data, table + 4)
    if (length > 0) checkBounds(data, table, length.toInt(), "format 12 表体")
    val numGroups = getUint32(data, table + 12)
    checkBounds(data, table + 16, numGroups.toInt() * 12, "format 12 分组")

    val result = mutableMapOf<Int, Int>()
    for (i in 0 until numGroups.toInt()) {
        val group = table + 16 + i * 12
        val start = getUint32(data, group)
        val end = getUint32(data, group + 4)
        val startGlyph = getUint32(data, group + 8)
        if (start > end) continue
        // 超出 Unicode 范围直接截断，避免异常数据造成死循环。
        val last = if (end > 0x10FFFFL) 0x10FFFFL else end
        var code = start
        while (code <= last) {
            if (code < 0xD800L || code > 0xDFFFL) {
                val glyph = startGlyph + (code - start)
                if (glyph > 0) result[code.toInt()] = glyph.toInt()
            }
            code++
        }
    }
    return result
}

private fun getUint16(data: ByteBuffer, offset: Int): Int =
    data.getShort(offset).toInt() and 0xFFFF

private fun getUint32(data: ByteBuffer, offset: Int): Long =
    data.getInt(offset).toLong() and 0xFFFFFFFFL

private fun checkBounds(data: ByteBuffer, offset: Int, length: Int, what: String) {
    if (offset < 0 || length < 0 || offset.toLong() + length > data.limit().toLong()) {
        throw FormatException("$what 越界（offset=$offset length=$length total=${data.limit()}）")
    }
}
