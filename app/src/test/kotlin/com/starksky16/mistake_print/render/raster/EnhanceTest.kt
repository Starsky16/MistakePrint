// 增强算子（min-max 归一 + 亮区 CLAHE）的单测（计划 §2 A1）。
//
// 纯 Kotlin、逐像素，用已知灰度数组断言输出区间与分布，不依赖渲染环境。
// 两项的「参数事实」来自官方逆向报告（§5 V2/V3），实现为自研，见 Enhance.kt 注释。

package com.starksky16.mistake_print.render.raster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 用灰度数组构造亮度图（与 [luminanceOf] 的输出同形）。 */
private fun lum(values: List<Int>): ByteArray =
    ByteArray(values.size) { values[it].toByte() }

private fun ByteArray.toUnsignedList(): List<Int> = map { it.toInt() and 0xFF }

class EnhanceTest {
    @Test
    fun `两个开关都关时原样返回同一引用 逐字节一致的前提`() {
        val src = lum(listOf(0, 50, 100, 200, 255))
        val out = enhanceLuminance(src, 5, 1)
        assertSame(src, out)
    }

    @Test
    fun `线性拉伸到 0 到 248`() {
        val out = enhanceLuminance(lum(listOf(10, 20, 30, 40)), 4, 1, normalizeMinMax = true)
        assertContentEquals(listOf(0, 83, 165, 248), out.toUnsignedList())
    }

    @Test
    fun `常量图无对比度可拉 原样返回`() {
        val src = lum(listOf(128, 128, 128, 128))
        val out = enhanceLuminance(src, 4, 1, normalizeMinMax = true)
        assertSame(src, out)
    }

    @Test
    fun `亮部占比不超过一半时不触发`() {
        // 全 100：亮部（≥223）占比 0。
        val src = ByteArray(16) { 100.toByte() }
        val out = enhanceLuminance(src, 4, 4, brightClahe = true)
        assertSame(src, out)
    }

    @Test
    fun `亮部占比过半时触发 输出长度不变且逐像素落在 0 到 255`() {
        // 64×64：80% 为 240（亮部），20% 为 200（较暗）。
        val values = List(64 * 64) { i -> if (i < 64 * 64 * 8 / 10) 240 else 200 }
        val src = lum(values)
        val out = enhanceLuminance(src, 64, 64, brightClahe = true)

        assertNotEquals(src, out)
        assertEquals(src.size, out.size)
        assertFalse(out.any { (it.toInt() and 0xFF) !in 0..255 })
        assertFalse(out.contentEquals(src))
    }

    @Test
    fun `归一加 CLAHE 依次施加 接口稳定且结果合法`() {
        val values = List(64 * 64) { i -> if (i < 64 * 64 * 8 / 10) 220 else 30 }
        val out = enhanceLuminance(
            lum(values),
            64,
            64,
            normalizeMinMax = true,
            brightClahe = true,
        )
        assertEquals(values.size, out.size)
        assertFalse(out.any { (it.toInt() and 0xFF) !in 0..255 })
    }
}
