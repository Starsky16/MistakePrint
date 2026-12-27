package com.starksky16.mistake_print.profiles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

// P3 Profile 序列化测试（计划 P3 实施笔记 §3 提交 3）。
//
// 存档来自用户手机，可能被截断或被手工改过，所以这里的重点不是「能读回来」，
// 而是「读不回来时绝不抛」。

/** 一份每个字段都偏离默认值的档案：往返测试只有在这种数据上才有意义。 */
private fun calibratedProfile(): PaperProfile = kPaperangP1Default.copyWith(
    id = "paperang-p2",
    name = "喵喵机 P2（已校准）",
    dpi = 300,
    paperWidthMm = 53.5,
    printableDotsWidth = 372,
    minFontPx = 22.0,
    bodyFontPx = 24.0,
    mathFontPx = 28.0,
    lineHeight = 1.45,
    threshold = 170,
    protectStructureLines = false,
    structureRunLength = 6,
    minLineWidthPx = 2,
    enhanceMinMax = true,
    enhanceClahe = true,
    writePhys = false,
    oversizeStrategy = OversizeStrategy.SCALE,
    columns = 2,
    isCalibrated = true,
)

class ProfileCodecTest {
    @Test
    fun 往返一致每个字段都原样回来() {
        val source = calibratedProfile()
        val restored = decodeProfileJson(encodeProfileJson(source))

        assertNotNull(restored)
        val p = restored!!
        assertEquals(source.id, p.id)
        assertEquals(source.name, p.name)
        assertEquals(source.dpi, p.dpi)
        assertEquals(source.paperWidthMm, p.paperWidthMm, 0.0)
        assertEquals(source.printableDotsWidth, p.printableDotsWidth)
        assertEquals(source.minFontPx, p.minFontPx, 0.0)
        assertEquals(source.bodyFontPx, p.bodyFontPx, 0.0)
        assertEquals(source.mathFontPx, p.mathFontPx, 0.0)
        assertEquals(source.lineHeight, p.lineHeight, 0.0)
        assertEquals(source.threshold, p.threshold)
        assertEquals(source.protectStructureLines, p.protectStructureLines)
        assertEquals(source.structureRunLength, p.structureRunLength)
        assertEquals(source.minLineWidthPx, p.minLineWidthPx)
        assertEquals(source.enhanceMinMax, p.enhanceMinMax)
        assertEquals(source.enhanceClahe, p.enhanceClahe)
        assertEquals(source.writePhys, p.writePhys)
        assertEquals(source.oversizeStrategy, p.oversizeStrategy)
        assertEquals(source.columns, p.columns)
        assertEquals(source.isCalibrated, p.isCalibrated)
    }

    @Test
    fun 默认档案往返同样一致() {
        val restored = decodeProfileJson(encodeProfileJson(kPaperangP1Default))
        assertNotNull(restored)
        assertEquals(kPaperangP1Default.printableDotsWidth, restored!!.printableDotsWidth)
        assertEquals(kPaperangP1Default.threshold, restored.threshold)
        assertFalse(restored.isCalibrated)
    }

    @Test
    fun 不是JSON不是对象版本不符一律返回null而不抛() {
        assertNull(decodeProfileJson(""))
        assertNull(decodeProfileJson(":"))
        assertNull(decodeProfileJson("{\"version\":1")) // 被截断的存档
        assertNull(decodeProfileJson("[]"))
        assertNull(decodeProfileJson("\"paperang-p1\""))
        // 别的版本写的存档不能按本版规则解释
        assertNull(decodeProfileJson("{\"version\":99}"))
        assertNull(decodeProfileJson("null"))
    }

    @Test
    fun 字段缺失或类型不对时逐字段回落到默认值() {
        val restored = decodeProfileJson(
            """{"version":$kProfileFormatVersion,"printableDotsWidth":"372","bodyFontPx":24}""",
        )

        assertNotNull(restored) // 缺字段不算整份不可用
        assertEquals(kPaperangP1Default.printableDotsWidth, restored!!.printableDotsWidth)
        assertEquals(24.0, restored.bodyFontPx, 0.0)
        assertEquals(kPaperangP1Default.id, restored.id)
    }

    @Test
    fun 整数写成浮点也能读() {
        // JSON 不区分 int/double
        val restored = decodeProfileJson(
            """{"version":$kProfileFormatVersion,"printableDotsWidth":372.0,"threshold":170.0,"columns":1.0}""",
        )

        assertEquals(372, restored!!.printableDotsWidth)
        assertEquals(170, restored.threshold)
        assertEquals(1, restored.columns)
    }

    @Test
    fun 不认识的oversizeStrategy名回落到默认策略() {
        val restored = decodeProfileJson(
            """{"version":$kProfileFormatVersion,"oversizeStrategy":"warp"}""",
        )

        assertEquals(kPaperangP1Default.oversizeStrategy, restored!!.oversizeStrategy)
    }

    @Test
    fun 已知策略名照原样读回() {
        val restored = decodeProfileJson(
            """{"version":$kProfileFormatVersion,"oversizeStrategy":"scale"}""",
        )

        assertEquals(OversizeStrategy.SCALE, restored!!.oversizeStrategy)
    }

    @Test
    fun 题图显示宽度往返与脏值夹紧() {
        val custom = kPaperangP1Default.copyWith(figureDisplayWidthPx = 300)
        assertEquals(300, decodeProfileJson(encodeProfileJson(custom))!!.figureDisplayWidthPx)
        // 旧档案缺字段时回落默认 260
        assertEquals(kDefaultFigureDisplayWidthPx, decodeProfileJson("""{"version":$kProfileFormatVersion}""")!!.figureDisplayWidthPx)
        // 手改坏档被夹进 [64, 512]
        assertEquals(64, decodeProfileJson("""{"version":$kProfileFormatVersion,"figureDisplayWidthPx":-5}""")!!.figureDisplayWidthPx)
        assertEquals(512, decodeProfileJson("""{"version":$kProfileFormatVersion,"figureDisplayWidthPx":100000}""")!!.figureDisplayWidthPx)
    }

    @Test
    fun P2P2S预设往返一致() {
        // 宽度 576、dpi 300、字号 27/35 不被回落
        for (preset in listOf(kPaperangP2Default, kPaperangP2SDefault)) {
            val restored = decodeProfileJson(encodeProfileJson(preset))
            assertNotNull(restored)
            assertEquals(preset.id, restored!!.id)
            assertEquals(300, restored.dpi)
            assertEquals(576, restored.printableDotsWidth)
            assertEquals(21.0, restored.minFontPx, 0.0)
            assertEquals(27.0, restored.bodyFontPx, 0.0)
            assertEquals(35.0, restored.mathFontPx, 0.0)
            assertEquals(kPaperangP1Default.threshold, restored.threshold)
        }
    }
}
