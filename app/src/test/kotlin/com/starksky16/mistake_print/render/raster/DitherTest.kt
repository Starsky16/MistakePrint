package com.starksky16.mistake_print.render.raster

import org.junit.Assert.*
import org.junit.Test

class DitherTest {
    private fun grayRgba(w: Int, h: Int, value: (Int, Int) -> Int): ByteArray {
        val out = ByteArray(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) {
            val i = (y * w + x) * 4
            val v = value(x, y).coerceIn(0, 255)
            out[i] = v.toByte(); out[i + 1] = v.toByte(); out[i + 2] = v.toByte(); out[i + 3] = -1
        }
        return out
    }

    @Test
    fun 纯白无黑点() {
        val rows = Dither.stuckiDither(grayRgba(8, 8) { _, _ -> 255 }, 8, 8)
        assertEquals(8, rows.size)
        assertTrue(rows.all { row -> row.all { !it } })
    }

    @Test
    fun 纯黑全黑() {
        val rows = Dither.stuckiDither(grayRgba(8, 8) { _, _ -> 0 }, 8, 8)
        assertTrue(rows.all { row -> row.all { it } })
    }

    @Test
    fun 中灰靠误差扩散产生疏密点阵而非整片白() {
        val rows = Dither.stuckiDither(grayRgba(16, 16) { _, _ -> 128 }, 16, 16)
        val ink = rows.sumOf { row -> row.count { it } }
        assertTrue("中灰应产生扩散黑点，实际 $ink", ink > 20)
        assertTrue("中灰不应全黑，实际 $ink", ink < 16 * 16)
    }

    @Test
    fun 尺寸不符抛契约错误() {
        assertThrows(IllegalArgumentException::class.java) {
            Dither.stuckiDither(ByteArray(8 * 8), 8, 8)
        }
    }
}
