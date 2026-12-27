// 二值化与长游程线宽保护的单测（计划 §5.3）。
//
// 用合成灰度图断言，不依赖渲染环境：保护机制的阈值与游程长度都是明确常量，
// 合成图能把「救回 / 不救回」的边界钉死。

package com.starksky16.mistake_print.render.raster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 用灰度矩阵构造一次「捕获结果」：R=G=B=灰度值，A=255。 */
private fun grayCapture(gray: List<List<Int>>): RawCapture {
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
    return RawCapture(rgba, w, h)
}

/** 单行全白打底，[start, end) 区间填 [value]。 */
private fun oneRow(
    width: Int,
    value: Int,
    start: Int,
    end: Int,
): List<List<Int>> {
    val row = MutableList(width) { 255 }
    for (x in start until end) {
        row[x] = value
    }
    return listOf(row)
}

class BinarizeTest {
    @Test
    fun `严格阈值 150 低于它才是黑`() {
        assertTrue(
            binarize(grayCapture(oneRow(10, kStrictThreshold - 1, 0, 10)))
                .single().all { it },
        )
        assertFalse(
            binarize(grayCapture(oneRow(10, kStrictThreshold, 0, 10)))
                .single().any { it },
        )
    }

    @Test
    fun `strictThreshold 可调 抬高后原灰度值直接入黑`() {
        val cap = grayCapture(oneRow(10, 150, 0, 10))
        assertEquals(0, countDark(binarize(cap)))
        assertEquals(10, countDark(binarize(cap, strictThreshold = 160)))
    }

    @Test
    fun `未开保护时浅灰不参与判定`() {
        val cap = grayCapture(oneRow(20, 180, 2, 12))
        assertEquals(0, countDark(binarize(cap)))
    }

    @Test
    fun `长度不小于结构线阈值的浅灰游程被整段救回 游程外不受影响`() {
        val cap = grayCapture(oneRow(20, 180, 2, 12))
        val protectedBlack = binarize(cap, protectStructureLines = true)

        assertEquals(10, countDark(protectedBlack))
        assertEquals(10, longestDarkRun(protectedBlack))
        assertFalse(protectedBlack.single()[0])
        assertFalse(protectedBlack.single()[19])
    }

    @Test
    fun `长度不足结构线阈值的浅灰游程不救回 避免糊字`() {
        val shortRun = kStructureRunLength - 1
        val cap = grayCapture(oneRow(20, 180, 2, 2 + shortRun))
        assertEquals(0, countDark(binarize(cap, protectStructureLines = true)))
    }

    @Test
    fun `长度恰为结构线阈值是边界 应被救回`() {
        val cap = grayCapture(oneRow(20, 180, 2, 2 + kStructureRunLength))
        assertEquals(
            kStructureRunLength,
            countDark(binarize(cap, protectStructureLines = true)),
        )
    }

    @Test
    fun `宽松阈值 210 209 入选 210 及以上不入选`() {
        val inside = grayCapture(oneRow(20, 209, 2, 20))
        assertEquals(18, countDark(binarize(inside, protectStructureLines = true)))

        val outside = grayCapture(oneRow(20, 210, 2, 20))
        assertEquals(0, countDark(binarize(outside, protectStructureLines = true)))
    }

    @Test
    fun `纯黑点会打断游程判定 不会把整行连成一片`() {
        val row = MutableList(20) { 255 }
        row[0] = 0
        for (x in 1 until 6) {
            row[x] = 180
        }
        val black = binarize(grayCapture(listOf(row)), protectStructureLines = true)

        assertEquals(1, countDark(black))
        assertEquals(1, longestDarkRun(black))
    }

    @Test
    fun `已黑的核心加一侧浅灰长边缘 保护后整段连通`() {
        // 模拟分数线：中间是实心黑线，右侧是抗锯齿拖尾。
        val row = MutableList(40) { 255 }
        for (x in 3 until 8) {
            row[x] = 190 // 左边缘 5 点，短于阈值，不救回
        }
        for (x in 8 until 28) {
            row[x] = 100 // 核心 20 点，本来就黑
        }
        for (x in 28 until 38) {
            row[x] = 190 // 右边缘 10 点，救回后与核心连成 30 点
        }

        val black = binarize(grayCapture(listOf(row)), protectStructureLines = true)

        assertEquals(30, longestDarkRun(black))
        assertFalse(black.single()[7])
        assertTrue(black.single()[37])
        assertFalse(black.single()[38])
    }

    @Test
    fun `窄灰带墨量够时被提升成 1 点宽的实线`() {
        // 灰度 160 比严格阈值浅，只靠阈值一个黑点都没有。
        val cap = grayCapture(oneRow(20, 160, 5, 7))
        assertEquals(0, countDark(binarize(cap)))

        val promoted = binarize(cap, promoteSubDotStrokes = true)
        assertEquals(1, countDark(promoted))
        assertEquals(1, longestDarkRun(promoted))
    }

    @Test
    fun `游程超过最大提升游程的灰带不提升 交给长游程保护那条路`() {
        val cap = grayCapture(oneRow(20, 160, 5, 5 + kPromoteMaxRunLength + 1))
        assertEquals(0, countDark(binarize(cap, promoteSubDotStrokes = true)))
    }

    @Test
    fun `墨量不足最小提升墨量的浅灰点不提升 避免把噪声变黑点`() {
        // 灰度 205 的 1 点墨量 0.196，低于 0.28。
        val cap = grayCapture(oneRow(20, 205, 5, 6))
        assertEquals(0, countDark(binarize(cap, promoteSubDotStrokes = true)))
    }

    @Test
    fun `提升落在游程里最深的那一个像素上`() {
        val row = MutableList(20) { 255 }
        row[5] = 205
        row[6] = 170 // 更深，应被选中
        val promoted = binarize(grayCapture(listOf(row)), promoteSubDotStrokes = true)

        assertTrue(promoted.single()[6])
        assertFalse(promoted.single()[5])
        assertEquals(1, countDark(promoted))
    }

    @Test
    fun `增强开关全关时输出与不带增强参数一致 逐点一致`() {
        val cap = grayCapture(oneRow(20, 100, 2, 12))
        val base = binarize(cap)
        val off = binarize(cap, enhanceMinMax = false, enhanceClahe = false)

        assertEquals(base.size, off.size)
        for (y in base.indices) {
            assertTrue(base[y].contentEquals(off[y]))
        }
    }

    @Test
    fun `min-max 灰度归一会把接近阈值的灰阶拉进黑区`() {
        // 灰度跨度 100..200：归一后 160→148、100→0，都落到严格阈值 150 之下。
        val row = MutableList(20) { 200 }
        row[0] = 100
        row[1] = 160
        row[2] = 160
        val cap = grayCapture(listOf(row))

        assertEquals(1, countDark(binarize(cap)))
        assertEquals(3, countDark(binarize(cap, enhanceMinMax = true)))
    }

    @Test
    fun `countDark 与 longestDarkRun 在多行上取值正确`() {
        val gray = listOf(
            listOf(0, 0, 255, 0),
            listOf(255, 255, 255, 255),
            listOf(0, 0, 0, 0),
        )
        val black = binarize(grayCapture(gray))

        assertEquals(7, countDark(black))
        assertEquals(4, longestDarkRun(black))
    }

    @Test
    fun `把灰度数组当 RGBA 传入时立刻报契约错误 而不是越界崩溃`() {
        // 回归：dev-kotlin 曾把 luminanceOf 的灰度数组（w*h 字节）包成 RawCapture
        // 传给 binarize，内部按 rgba[i*4] 取亮度，任何输入都抛
        // ArrayIndexOutOfBoundsException（真机表现为出图直接报错，9216 字节越界）。
        val w = 384
        val h = 24
        val error = assertThrows(IllegalArgumentException::class.java) {
            binarize(RawCapture(ByteArray(w * h), w, h))
        }
        assertTrue(error.message.orEmpty().contains("RGBA"))
        assertTrue(error.message.orEmpty().contains("${w * h * 4}"))
    }
}
