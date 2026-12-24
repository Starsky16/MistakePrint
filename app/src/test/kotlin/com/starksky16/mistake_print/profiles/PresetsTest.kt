package com.starksky16.mistake_print.profiles

import com.starksky16.mistake_print.render.raster.kAggressiveThreshold
import com.starksky16.mistake_print.render.raster.kStrictThreshold
import com.starksky16.mistake_print.render.raster.kStructureRunLength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

// P3 档位映射测试（计划 P3 实施笔记 §3 提交 3）。
//
// 锁死「档位 ↔ 裸参数」只有一处真相：表里的每一档反查得回自己，表外的组合一律
// 判为自定义，且展开档位不动档位以外的任何字段。
class PresetsTest {
    @Test
    fun 每个档位都在表里且展开后能反查回自己() {
        for (preset in ThinLinePreset.entries) {
            assertTrue(
                "档位 $preset 缺少裸参数，界面会展开成空操作",
                kThinLinePresetTable.containsKey(preset),
            )
            assertEquals(
                preset,
                detectThinLinePreset(applyThinLinePreset(kPaperangP1Default, preset)),
            )
        }
    }

    @Test
    fun 三档的裸参数两两不同反查结果才唯一() {
        // 用集合去重：若任意两档展开成同一组裸参数，反查就会出现歧义。
        val signatures = mutableSetOf<String>()
        for (preset in ThinLinePreset.entries) {
            val p = kThinLinePresetTable.getValue(preset)
            signatures.add(
                "${p.threshold}|${p.protectStructureLines}|${p.structureRunLength}" +
                    "|${p.promoteSubDotStrokes}",
            )
        }
        assertEquals(ThinLinePreset.entries.size, signatures.size)
    }

    @Test
    fun 关闭档既不保护结构线也不做提升标准档两项都做激进档再抬严格阈值() {
        val off = kThinLinePresetTable.getValue(ThinLinePreset.OFF)
        val standard = kThinLinePresetTable.getValue(ThinLinePreset.STANDARD)
        val aggressive = kThinLinePresetTable.getValue(ThinLinePreset.AGGRESSIVE)

        assertFalse(off.protectStructureLines)
        assertFalse(off.promoteSubDotStrokes)
        assertEquals(kStrictThreshold, off.threshold)

        assertTrue(standard.protectStructureLines)
        assertTrue(standard.promoteSubDotStrokes)
        assertEquals(kStrictThreshold, standard.threshold)

        // 激进档救的是灰度 164 的细竖画（计划 §5.3），阈值必须过 164。
        assertTrue(aggressive.protectStructureLines)
        assertTrue(aggressive.promoteSubDotStrokes)
        assertEquals(kAggressiveThreshold, aggressive.threshold)
        assertTrue(aggressive.threshold > 164)
    }

    @Test
    fun 出厂默认档案就是标准档() {
        assertEquals(ThinLinePreset.STANDARD, detectThinLinePreset(kPaperangP1Default))
    }

    @Test
    fun 展开档位只动档位管的那几个裸参数() {
        val base = kPaperangP1Default.copyWith(
            printableDotsWidth = 372,
            bodyFontPx = 22.0,
            minFontPx = 22.0,
            writePhys = false,
            isCalibrated = true,
        )
        val applied = applyThinLinePreset(base, ThinLinePreset.AGGRESSIVE)

        assertEquals(kAggressiveThreshold, applied.threshold)
        assertTrue(applied.promoteSubDotStrokes)
        assertEquals(base.id, applied.id)
        assertEquals(base.name, applied.name)
        assertEquals(372, applied.printableDotsWidth)
        assertEquals(22.0, applied.bodyFontPx, 0.0)
        assertEquals(base.mathFontPx, applied.mathFontPx, 0.0)
        assertFalse(applied.writePhys)
        assertTrue(applied.isCalibrated)
        assertEquals(base.oversizeStrategy, applied.oversizeStrategy)
    }

    @Test
    fun 开发者改过裸参数后反查为null界面显示自定义改回一整档仍能认出() {
        assertNull(detectThinLinePreset(kPaperangP1Default.copyWith(threshold = 200)))
        assertNull(detectThinLinePreset(kPaperangP1Default.copyWith(structureRunLength = 4)))
        // 只关保护、仍开着提升，不属于任何档位（关闭档两项都不做）
        assertNull(
            detectThinLinePreset(kPaperangP1Default.copyWith(protectStructureLines = false)),
        )
        // 保护与提升都关掉正好落回「关闭」档，应当被认出来
        assertEquals(
            ThinLinePreset.OFF,
            detectThinLinePreset(
                kPaperangP1Default.copyWith(
                    protectStructureLines = false,
                    promoteSubDotStrokes = false,
                ),
            ),
        )
    }

    @Test
    fun P2预设字段值() {
        // 576 点 / 300 dpi，字号按 300/203 比例取整
        assertEquals("paperang-p2", kPaperangP2Default.id)
        assertEquals("喵喵机 P2（出厂默认）", kPaperangP2Default.name)
        assertEquals(300, kPaperangP2Default.dpi)
        assertEquals(57.0, kPaperangP2Default.paperWidthMm, 0.0)
        assertEquals(576, kPaperangP2Default.printableDotsWidth)
        assertEquals(21.0, kPaperangP2Default.minFontPx, 0.0)
        assertEquals(27.0, kPaperangP2Default.bodyFontPx, 0.0)
        assertEquals(35.0, kPaperangP2Default.mathFontPx, 0.0)
        assertEquals(1.3, kPaperangP2Default.lineHeight, 0.0)
        assertEquals(kStrictThreshold, kPaperangP2Default.threshold)
        assertTrue(kPaperangP2Default.protectStructureLines)
        // 档位表唯一真相约束：偏离表值会让细线增强对 P2 失效
        assertEquals(kStructureRunLength, kPaperangP2Default.structureRunLength)
        assertTrue(kPaperangP2Default.promoteSubDotStrokes)
        assertFalse(kPaperangP2Default.enhanceMinMax)
        assertFalse(kPaperangP2Default.enhanceClahe)
        assertEquals(1, kPaperangP2Default.minLineWidthPx)
        assertTrue(kPaperangP2Default.writePhys)
        assertEquals(OversizeStrategy.LINE_BREAK, kPaperangP2Default.oversizeStrategy)
        assertEquals(1, kPaperangP2Default.columns)
        assertFalse(kPaperangP2Default.isCalibrated)
    }

    @Test
    fun P2S与P2除idname外逐字段一致() {
        // 同硬件两代，数值单源
        assertEquals("paperang-p2s", kPaperangP2SDefault.id)
        assertEquals("喵喵机 P2S（出厂默认）", kPaperangP2SDefault.name)
        assertEquals(kPaperangP2Default.dpi, kPaperangP2SDefault.dpi)
        assertEquals(kPaperangP2Default.paperWidthMm, kPaperangP2SDefault.paperWidthMm, 0.0)
        assertEquals(kPaperangP2Default.printableDotsWidth, kPaperangP2SDefault.printableDotsWidth)
        assertEquals(kPaperangP2Default.minFontPx, kPaperangP2SDefault.minFontPx, 0.0)
        assertEquals(kPaperangP2Default.bodyFontPx, kPaperangP2SDefault.bodyFontPx, 0.0)
        assertEquals(kPaperangP2Default.mathFontPx, kPaperangP2SDefault.mathFontPx, 0.0)
        assertEquals(kPaperangP2Default.lineHeight, kPaperangP2SDefault.lineHeight, 0.0)
        assertEquals(kPaperangP2Default.threshold, kPaperangP2SDefault.threshold)
        assertEquals(kPaperangP2Default.protectStructureLines, kPaperangP2SDefault.protectStructureLines)
        assertEquals(kPaperangP2Default.structureRunLength, kPaperangP2SDefault.structureRunLength)
        assertEquals(kPaperangP2Default.promoteSubDotStrokes, kPaperangP2SDefault.promoteSubDotStrokes)
        assertEquals(kPaperangP2Default.enhanceMinMax, kPaperangP2SDefault.enhanceMinMax)
        assertEquals(kPaperangP2Default.enhanceClahe, kPaperangP2SDefault.enhanceClahe)
        assertEquals(kPaperangP2Default.minLineWidthPx, kPaperangP2SDefault.minLineWidthPx)
        assertEquals(kPaperangP2Default.writePhys, kPaperangP2SDefault.writePhys)
        assertEquals(kPaperangP2Default.oversizeStrategy, kPaperangP2SDefault.oversizeStrategy)
        assertEquals(kPaperangP2Default.columns, kPaperangP2SDefault.columns)
        assertEquals(kPaperangP2Default.isCalibrated, kPaperangP2SDefault.isCalibrated)
    }

    @Test
    fun 两张P2预设也都落在标准细线档() {
        // 设置页分段按钮正常点亮
        assertEquals(ThinLinePreset.STANDARD, detectThinLinePreset(kPaperangP2Default))
        assertEquals(ThinLinePreset.STANDARD, detectThinLinePreset(kPaperangP2SDefault))
    }

    @Test
    fun 内置机型表按P1P2P2S排列按id查表命中未知id返回null() {
        assertEquals(
            listOf("paperang-p1", "paperang-p2", "paperang-p2s"),
            kBuiltInProfiles.map { it.id },
        )
        assertSame(kPaperangP2Default, builtInProfileById("paperang-p2"))
        assertSame(kPaperangP2SDefault, builtInProfileById("paperang-p2s"))
        assertNull(builtInProfileById("custom-xxx"))
    }
}
