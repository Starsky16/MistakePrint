// 盒式降采样与超采样限流的单测（计划 §5.4a）。
//
// 用合成 RGBA 断言，不依赖渲染环境：降采样的取整与边界规则、限流公式的档位
// 边界都是明确常量，合成数据能把它们钉死。

package com.starksky16.mistake_print.render.raster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** 用灰度矩阵构造 RGBA：R=G=B=灰度值、A=255。 */
private fun grayRgba(gray: List<List<Int>>): ByteArray {
    val h = gray.size
    val w = gray.first().size
    val rgba = ByteArray(w * h * 4)
    for (y in 0 until h) {
        for (x in 0 until w) {
            val v = gray[y][x]
            val i = (y * w + x) * 4
            rgba[i] = v.toByte()
            rgba[i + 1] = v.toByte()
            rgba[i + 2] = v.toByte()
            rgba[i + 3] = 255.toByte()
        }
    }
    return rgba
}

private fun grayAt(rgba: ByteArray, w: Int, x: Int, y: Int): Int =
    rgba[(y * w + x) * 4].toInt() and 0xFF

class DownsampleTest {
    @Test
    fun `factor 为 1 时原样返回 不做拷贝`() {
        val src = grayRgba(listOf(listOf(0, 255), listOf(255, 0)))
        assertSame(src, boxDownsampleRgba(src, 2, 2, 1))
    }

    @Test
    fun `factor 为 2 时取 2 乘 2 块算术平均`() {
        val src = grayRgba(
            listOf(
                listOf(0, 0, 255, 255),
                listOf(0, 0, 255, 255),
                listOf(255, 255, 0, 0),
                listOf(255, 255, 0, 0),
            ),
        )
        val dst = boxDownsampleRgba(src, 4, 4, 2)

        assertEquals(0, grayAt(dst, 2, 0, 0))
        assertEquals(255, grayAt(dst, 2, 1, 0))
        assertEquals(255, grayAt(dst, 2, 0, 1))
        assertEquals(0, grayAt(dst, 2, 1, 1))
    }

    @Test
    fun `平均值四舍五入 1 与 2 的平均取 2`() {
        val src = grayRgba(listOf(listOf(1, 2), listOf(1, 2)))
        assertEquals(2, grayAt(boxDownsampleRgba(src, 2, 2, 2), 1, 0, 0))
    }

    @Test
    fun `尺寸不能整除时右下边缘按实际像素数取平均`() {
        // 3×3 输入、factor 2 → 2×2 输出，右下块只有 1 个像素。
        val src = grayRgba(
            listOf(
                listOf(10, 20, 30),
                listOf(40, 50, 60),
                listOf(70, 80, 90),
            ),
        )
        val dst = boxDownsampleRgba(src, 3, 3, 2)

        assertEquals(30, grayAt(dst, 2, 0, 0))
        assertEquals(45, grayAt(dst, 2, 1, 0))
        assertEquals(75, grayAt(dst, 2, 0, 1))
        assertEquals(90, grayAt(dst, 2, 1, 1))
    }

    @Test
    fun `alpha 与颜色通道一起取平均`() {
        // 2×1 的两点：alpha 0 与 255 → 平均 128。
        val src = byteArrayOf(
            0, 0, 0, 0,
            255.toByte(), 255.toByte(), 255.toByte(), 255.toByte(),
        )
        val dst = boxDownsampleRgba(src, 2, 1, 2)
        assertEquals(128, dst[3].toInt() and 0xFF)
    }

    @Test
    fun `RawCapture 版按同一取整规则收缩尺寸`() {
        val cap = RawCapture(
            grayRgba(
                listOf(
                    listOf(0, 0, 0, 0, 0),
                    listOf(0, 0, 0, 0, 0),
                    listOf(0, 0, 0, 0, 0),
                ),
            ),
            5,
            3,
        )
        val out = boxDownsample(cap, 2)
        assertEquals(3, out.width)
        assertEquals(2, out.height)
        assertEquals(3 * 2 * 4, out.rgba.size)
    }

    @Test
    fun `档位边界 纯像素预算 纹理放开`() {
        // 传超大纹理放开约束，隔离出预算公式的档位边界；默认兜底 4096 的纹理
        // 行为由下面几条专项用例覆盖。
        val tex = 1 shl 30
        assertEquals(3, supersampleFactor(384, 3472, tex))
        assertEquals(2, supersampleFactor(384, 3473, tex))
        assertEquals(2, supersampleFactor(384, 7812, tex))
        assertEquals(1, supersampleFactor(384, 7813, tex))
        assertEquals(1, supersampleFactor(384, 12000, tex))
    }

    @Test
    fun `短内容恒取上限 3 倍 不越界`() {
        assertEquals(3, supersampleFactor(384, 1))
        assertEquals(3, supersampleFactor(384, 100))
    }

    @Test
    fun `宽高非正时回落到 1 不抛异常`() {
        assertEquals(1, supersampleFactor(0, 100))
        assertEquals(1, supersampleFactor(384, 0))
    }

    @Test
    fun `纹理上限收紧档位 1732 点高在 4096 上限下从 3 倍降到 2 倍`() {
        // 真机 bug 复算：1732 点高按预算给 3×，物理高 5196 超过纹理上限 4096，
        // 引擎静默等比缩小（1152→908）炸出图断言；现在档位必须先被收紧。
        assertEquals(2, supersampleFactor(384, 1732, 4096))
    }

    @Test
    fun `1 倍也放不下纹理时返回 1 由调用方给出拆题报错`() {
        assertEquals(1, supersampleFactor(384, 5000, 4096))
    }

    @Test
    fun `不传纹理上限时用兜底常数 4096 约束`() {
        // 4200 点高兜底下只能 1×（物理高 4200 仍超限，报错交给调用方）。
        assertEquals(1, supersampleFactor(384, 4200))
        // 1732 点高兜底下与真值 4096 相同，取 2×。
        assertEquals(2, supersampleFactor(384, 1732))
    }

    @Test
    fun `宽度也受纹理约束 但不越过像素预算档`() {
        // 宽度约束：2048 点宽在 4096 上限下最多 2×。
        assertEquals(2, supersampleFactor(2048, 100, 4096))
        // 大纹理不放大档位：预算给 2× 时即便上限 8192 也仍是 2×。
        assertEquals(2, supersampleFactor(384, 3473, 8192))
    }
}
