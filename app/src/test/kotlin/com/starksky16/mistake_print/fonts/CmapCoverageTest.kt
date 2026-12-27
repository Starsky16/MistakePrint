package com.starksky16.mistake_print.fonts

import com.starksky16.mistake_print.domain.OutputMode
import com.starksky16.mistake_print.domain.preprocess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

// cmap 覆盖断言（计划 2026-09-19 §4 P4 第 3 条 / 成功标准 3）。
//
// 自写 TTF cmap 解析器（format 4 与 12，见 FontCmap.kt），零新依赖。
// 断言两件事：
// 1. 解析器本身正确：能读出两张内置字体的 cmap，且能识别缺失码位；
// 2. 内置字体**实际覆盖**了「教材符号清单」，缺失就失败并列出缺失码位（U+XXXX）。
//
// 边界：语料原文永不入库（在仓库外 `d:\code\temp\mistake-corpus\`），目录不存在时
// 语料那条自动跳过；但**教材符号清单**与解析器自检是仓库内固定输入，CI 里永远跑。

/** 内置正文/符号字体（与 app/src/main/assets/fonts/ 的捆绑文件一致）。
 *
 * Gradle 单测的工作目录可能是仓库根或 `app/` 模块目录，这里按候选路径探测，
 * 保证两种工作目录下都能找到字体文件。 */
private fun locateFixture(relativeToRepoRoot: String): String =
    listOf(relativeToRepoRoot, "../$relativeToRepoRoot", "app/$relativeToRepoRoot", "../../$relativeToRepoRoot")
        .firstOrNull { java.io.File(it).exists() } ?: relativeToRepoRoot

val kNotoSansScPath: String get() = locateFixture("app/src/main/assets/fonts/NotoSansSC-VariableFont_wght.ttf")

/** 内置数学兜底字体。 */
val kStixTwoMathPath: String get() = locateFixture("app/src/main/assets/fonts/STIXTwoMath-Regular.ttf")

val kBundledFonts: List<String>
    get() = listOf(kNotoSansScPath, kStixTwoMathPath)

/** 计划 §6.4「图 D：Unicode 覆盖表」点名的教材符号清单，逐组列出。
 *
 * 这些字符目前**没有做兜底转换**（那是 1.0 之后的独立任务），但它们必须至少
 * 「有字形」——有字形才谈得上后续把渲染通道接过去；缺失会在打印时变豆腐块。
 */
val kTextbookSymbols: Map<String, String> = linkedMapOf(
    "几何与关系" to "▱ ▭ △ ▲ ⊙ ≌ ∽ ⌢ ∠ ⊥ ∥",
    "序号" to "① ② ③ ④ ⑤ ⑩ ⑴ ⒈",
    "罗马数字" to "Ⅰ Ⅱ Ⅲ Ⅳ Ⅴ",
    "单位" to "℃ Ω µ Å ℉ %",
    "分数与上下标" to "½ ⅓ ² ³ ₁ ₂ ⁻¹",
    "箭头" to "→ ← ↑ ↓ ⇌ ⟶ ⇒",
    "希腊" to "α β γ θ π Δ Σ ω",
    "中文标点" to "《》 「」 …… ～ 、；：",
)

/** 一个**预期必然缺失**的码位：Unicode 非字符 U+FFFE（两张内置字体都不可能映射它）。
 *
 * 用来验证「缺失列表真的能报出来」。注意不能用 PUA 0xE000：
 * STIX Two Math 实测对 0xE000 有字形（测试环境加载时不能假设 PUA 必缺）。
 */
const val kAlwaysMissingCodePoint = 0xFFFE
const val kAlwaysMissingLabel = "U+FFFE"

class CmapCoverageTest {
    @Test
    fun 两张内置字体都能解析出cmap且覆盖数非空() {
        for (path in kBundledFonts) {
            val cmap = parseFontCmapFromFile(path)
            assertTrue("$path 应解析出非空 cmap", cmap.covered.isNotEmpty())
            // 所有覆盖码位必须映射到非 0 字形（glyph 0 是 .notdef）。
            assertTrue(
                "$path 的覆盖集合里不应出现 glyph 0（.notdef）",
                cmap.glyphIds.values.all { it > 0 },
            )
        }
    }

    @Test
    fun 解析器同时处理format4与12能用真实字体判定单个码位() {
        val noto = parseFontCmapFromFile(kNotoSansScPath)
        val stix = parseFontCmapFromFile(kStixTwoMathPath)

        // 中日文与序号：Noto Sans SC 有；数学几何符号：STIX Two Math 有。
        assertTrue("Noto 应覆盖「中」", noto.glyphIds.containsKey(0x4E2D))
        assertTrue("Noto 应覆盖「①」", noto.glyphIds.containsKey(0x2460))
        assertTrue("STIX 应覆盖「⌢」", stix.glyphIds.containsKey(0x2322))
        assertTrue("STIX 应覆盖「≌」", stix.glyphIds.containsKey(0x224C))

        // 反例：STIX 没有 CJK，Noto 没有「⌢」——缺失判定必须为真。
        assertFalse("STIX 不应覆盖「中」", stix.glyphIds.containsKey(0x4E2D))
        assertFalse("Noto 不应覆盖「⌢」", noto.glyphIds.containsKey(0x2322))
    }

    @Test
    fun format4的idRangeOffset分支按code减start定位glyphIdArray() {
        // 真实内置字体同时带 format 4/12，解析器优先 format 12，因此 format 4 的
        // idRangeOffset 路径不会被真实字体覆盖；这里用一张手工构造的 format 4
        // 字体把该路径钉死（含 start != 0 的 rangeOffset 段）。
        val cmap = parseFontCmapFromBytes(fakeFontWithFormat4())
        assertEquals("'@' 应映射到 glyph 5", 5, cmap.glyphIds[0x0040])
        assertEquals("'A' 应映射到 glyph 7", 7, cmap.glyphIds[0x0041])
        assertFalse("'B' 不在任何段里，必须判为缺失", cmap.glyphIds.containsKey(0x0042))
    }

    @Test
    fun 非字体字节与截断字体都会抛FormatException不静默返回空集() {
        try {
            parseFontCmapFromBytes(ByteArray(64) { 0x41 })
            fail("垃圾字节必须报错，不能当成「零覆盖」")
        } catch (_: FormatException) {
            // 预期
        }
        // 合法 sfnt 头 + 合法表目录，但 cmap 表被截断。
        try {
            parseFontCmapFromBytes(fakeFontWithTruncatedCmap())
            fail("截断 cmap 必须报错")
        } catch (_: FormatException) {
            // 预期
        }
    }

    @Test
    fun `计划点名的教材符号清单在内置字体里100%有字形`() {
        val allSymbols = kTextbookSymbols.values.joinToString("")
        val report = checkCoverage(fontPaths = kBundledFonts, text = allSymbols)

        assertTrue("教材符号清单有缺失码位：${report.describeMissing()}", report.missing.isEmpty())
        // 顺带确认清单本身不是空串（防止断言被写空）。
        assertTrue(allSymbols.replace(" ", "").length > 50)
    }

    @Test
    fun 逐组报告覆盖来源缺失时列出码位() {
        for (entry in kTextbookSymbols.entries) {
            val report = checkCoverage(fontPaths = kBundledFonts, text = entry.value)
            assertTrue(
                "「${entry.key}」组有缺失码位：${report.describeMissing()}",
                report.missing.isEmpty(),
            )
        }
    }

    @Test
    fun 缺失列表真的能报出码位非字符必须缺失() {
        val probe = "教材符号 ${String(Character.toChars(kAlwaysMissingCodePoint))}"
        val report = checkCoverage(fontPaths = kBundledFonts, text = probe)
        assertTrue(kAlwaysMissingCodePoint in report.missing)
        assertFalse(report.isComplete)
        // 缺失码位应以 U+XXXX 形式列出
        assertEquals(kAlwaysMissingLabel, report.describeMissing())
    }

    @Test
    fun assertFontCoverage缺失时抛FormatException信息里带码位() {
        val probe = String(Character.toChars(kAlwaysMissingCodePoint))
        try {
            assertFontCoverage(
                fontPaths = kBundledFonts,
                text = probe,
                label = "单元测试样例",
            )
            fail("assertFontCoverage 应抛 FormatException")
        } catch (e: FormatException) {
            assertTrue(kAlwaysMissingLabel in e.message!!)
            assertTrue("单元测试样例" in e.message!!)
        }
    }

    @Test
    fun 控制字符与空白不需要字形不应计入缺失() {
        val report = checkCoverage(
            fontPaths = kBundledFonts,
            text = "中 文\n\t\r\u3000\u00a0",
        )
        assertTrue("空白/控制字符不该被当成缺字", report.missing.isEmpty())
    }

    @Test
    fun 语料码点覆盖() {
        val dir = File(corpusDirPath())
        if (!dir.exists()) {
            println("[cmap] 目录 ${dir.path} 不存在，跳过语料码点覆盖断言")
            return
        }

        val files = (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.path.lowercase().endsWith(".txt") }
            .sortedBy { it.path }

        val allMissing = mutableSetOf<Int>()
        var totalRunes = 0
        for (file in files) {
            // 走真实预处理（同渲染管线），保证断言的是「实际会送去渲染的文本」。
            val prepared = preprocess(file.readText(), OutputMode.fullText)
            totalRunes += prepared.text.codePointCount(0, prepared.text.length)
            val report = checkCoverage(fontPaths = kBundledFonts, text = prepared.text)
            allMissing.addAll(report.missing)
        }

        val ordered = allMissing.toList().sorted()
        val listed = ordered.joinToString("、") { cp ->
            "U+${cp.toString(16).uppercase().padStart(4, '0')}"
        }
        println(
            "[cmap] 语料 ${files.size} 条 / $totalRunes 个码位，" +
                "缺失 ${ordered.size} 个${if (ordered.isEmpty()) "" else "：$listed"}",
        )
        assertTrue("语料码位有内置字体无法覆盖的：$listed", ordered.isEmpty())
    }
}

/** 造一份「sfnt 头合法、表目录合法、cmap 长度字段指向表外」的字体字节。 */
private fun fakeFontWithTruncatedCmap(): ByteArray {
    val bytes = ByteArray(12 + 16 + 12)
    val data = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
    data.putInt(0, 0x00010000) // TrueType sfnt version
    data.putShort(4, 1) // numTables = 1
    // 表目录记录：tag='cmap'，checksum=0，offset=28，length=8
    "cmap".toByteArray(StandardCharsets.US_ASCII).copyInto(bytes, 12)
    data.putInt(20, 28)
    data.putInt(24, 8)
    // cmap 表体：version=0，numTables=1，然后是一条指向表外的子表偏移。
    data.putShort(28, 0)
    data.putShort(30, 1)
    data.putShort(32, 3) // platformID
    data.putShort(34, 1) // encodingID
    data.putInt(36, 0xFFFF) // 子表偏移远超表尾 ⇒ 必须抛 FormatException
    return bytes
}

/** 造一张只含 format 4 子表的合法 TTF，专门覆盖 idRangeOffset 分支。
 *
 * 段 0：start=0x0040、end=0x0041（'@'、'A'），idDelta=0，idRangeOffset=4，
 * glyphIdArray=[5,7]；段 1 是 0xFFFF 哨兵。若实现漏掉 `2*(code - start)` 的
 * 减法，两个码位都会落到表外而查不到——正是这个测试要防的回归。
 */
private fun fakeFontWithFormat4(): ByteArray {
    // sfnt 头 12 + 表目录 16 + cmap 头 4 + 编码记录 8 + format 4 表体 36 = 76。
    val bytes = ByteArray(76)
    val d = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
    d.putInt(0, 0x00010000) // TrueType sfnt version
    d.putShort(4, 1) // numTables = 1
    "cmap".toByteArray(StandardCharsets.US_ASCII).copyInto(bytes, 12)
    d.putInt(20, 28) // cmap 表偏移
    d.putInt(24, 48) // cmap 表长度（解析器不校验）

    d.putShort(28, 0) // cmap version
    d.putShort(30, 1) // numTables
    d.putShort(32, 3) // platformID
    d.putShort(34, 1) // encodingID
    d.putInt(36, 12) // 子表偏移（相对 cmap 起点）

    val t = 40 // format 4 子表起点
    d.putShort(t, 4) // format
    d.putShort(t + 2, 36) // length
    d.putShort(t + 4, 0) // language
    d.putShort(t + 6, 4) // segCountX2 = 2 段
    d.putShort(t + 8, 4) // searchRange
    d.putShort(t + 10, 1) // entrySelector
    d.putShort(t + 12, 0) // rangeShift
    d.putShort(t + 14, 0x0041) // endCode[0]
    d.putShort(t + 16, 0xFFFF.toShort()) // endCode[1]
    d.putShort(t + 18, 0) // reservedPad
    d.putShort(t + 20, 0x0040) // startCode[0]
    d.putShort(t + 22, 0xFFFF.toShort()) // startCode[1]
    d.putShort(t + 24, 0) // idDelta[0]
    d.putShort(t + 26, 0) // idDelta[1]
    d.putShort(t + 28, 4) // idRangeOffset[0]：glyphIdArray 紧跟其后
    d.putShort(t + 30, 0) // idRangeOffset[1]
    d.putShort(t + 32, 5) // glyphIdArray[0] → '@'
    d.putShort(t + 34, 7) // glyphIdArray[1] → 'A'
    return bytes
}

/** 与 `test/support/document_measure.dart` 相同的语料目录约定。 */
private fun corpusDirPath(): String =
    System.getenv("MISTAKE_CORPUS_DIR") ?: """d:\code\temp\mistake-corpus"""
