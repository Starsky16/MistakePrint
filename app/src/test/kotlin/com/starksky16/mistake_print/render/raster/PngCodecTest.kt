// pHYs 块的 dpi 必须来自机型档案：此前写死 P1 的 203，P2（300 dpi）出图会被
// 按 203 dpi 解释成错误的物理尺寸。这里直接按 PNG chunk 结构解析断言，
// 不依赖 image 包的解码回读（与 document_render_test 的 IHDR 断言同一口径）。

package com.starksky16.mistake_print.render.raster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.InflaterInputStream

/** 在 PNG 字节流里按 chunk 结构找 pHYs，返回 (xPPM, yPPM, unit)；没有则 null。 */
private data class PhysChunk(val x: Int, val y: Int, val unit: Int)

private fun physChunk(png: ByteArray): PhysChunk? {
    var offset = 8 // 跳过 8 字节文件签名
    while (offset + 8 <= png.size) {
        val length = readUint32(png, offset)
        val type = String(png, offset + 4, 4, Charsets.US_ASCII)
        if (type == "pHYs") {
            return PhysChunk(
                x = readUint32(png, offset + 8),
                y = readUint32(png, offset + 12),
                unit = png[offset + 16].toInt() and 0xFF,
            )
        }
        if (type == "IEND") return null
        offset += 12 + length // length(4) + type(4) + data + crc(4)
    }
    return null
}

private fun readUint32(data: ByteArray, offset: Int): Int =
    ((data[offset].toInt() and 0xFF) shl 24) or
        ((data[offset + 1].toInt() and 0xFF) shl 16) or
        ((data[offset + 2].toInt() and 0xFF) shl 8) or
        (data[offset + 3].toInt() and 0xFF)

/** 解析 IHDR，返回 (width, height, bitDepth, colorType)。 */
private fun ihdr(png: ByteArray): IntArray {
    assertEquals("IHDR", String(png, 12, 4, Charsets.US_ASCII))
    return intArrayOf(
        readUint32(png, 16),
        readUint32(png, 20),
        png[24].toInt() and 0xFF,
        png[25].toInt() and 0xFF,
    )
}

/** 解压所有 IDAT 数据并按 PNG 扫描行重组像素字节（filter=none）。 */
private fun decodeRawRows(png: ByteArray): List<ByteArray> {
    val idat = ByteArrayOutputStream()
    var offset = 8
    var width = 0
    var height = 0
    var bitDepth = 0
    while (offset + 8 <= png.size) {
        val length = readUint32(png, offset)
        val type = String(png, offset + 4, 4, Charsets.US_ASCII)
        val data = png.copyOfRange(offset + 8, offset + 8 + length)
        when (type) {
            "IHDR" -> {
                width = readUint32(data, 0)
                height = readUint32(data, 4)
                bitDepth = data[8].toInt() and 0xFF
            }
            "IDAT" -> idat.write(data)
            "IEND" -> break
        }
        offset += 12 + length
    }
    val rowBytes = (width * bitDepth + 7) / 8
    val inflated = InflaterInputStream(ByteArrayInputStream(idat.toByteArray())).use { it.readBytes() }
    val rows = mutableListOf<ByteArray>()
    for (y in 0 until height) {
        val start = y * (rowBytes + 1)
        assertEquals(0, inflated[start].toInt() and 0xFF, "PNG 滤波必须是 none")
        rows.add(inflated.copyOfRange(start + 1, start + 1 + rowBytes))
    }
    return rows
}

private fun bitmap(): List<BooleanArray> =
    List(4) { y -> BooleanArray(4) { x -> (x + y) % 2 == 0 } }

class PngCodecTest {
    @Test
    fun `pHYs 按传入 dpi 写入 300 dpi 约 11811 点每米`() {
        val png = encodeBitmap(bitmap(), withPhys = true, dpi = 300)
        val phys = physChunk(png)!!
        assertEquals(1, phys.unit)
        assertEquals(300 * 39.3701, phys.x.toDouble(), 2.0)
        assertEquals(phys.x, phys.y)
    }

    @Test
    fun `P1 的 203 dpi 同样按传入值写入 不再是写死常量`() {
        val png = encodeBitmap(bitmap(), withPhys = true, dpi = 203)
        val phys = physChunk(png)!!
        assertEquals(1, phys.unit)
        assertEquals(203 * 39.3701, phys.x.toDouble(), 2.0)
        assertEquals(phys.x, phys.y)
    }

    @Test
    fun `不写 pHYs 时没有该 chunk`() {
        assertNull(physChunk(encodeBitmap(bitmap(), withPhys = false, dpi = 300)))
    }

    @Test
    fun `encodeGray 同样透传 dpi`() {
        val png = encodeGray(
            RawCapture(ByteArray(32) { 255.toByte() }, 2, 2),
            withPhys = true,
            dpi = 300,
        )
        val phys = physChunk(png)!!
        assertEquals(300 * 39.3701, phys.x.toDouble(), 2.0)
        val header = ihdr(png)
        assertEquals(2, header[0])
        assertEquals(2, header[1])
        assertEquals(8, header[2])
        assertEquals(0, header[3])
    }

    @Test
    fun `1 位 PNG 的位深 颜色类型与黑白极性正确`() {
        val png = encodeBitmap(bitmap(), withPhys = false, dpi = 203)
        val header = ihdr(png)
        assertEquals(4, header[0])
        assertEquals(4, header[1])
        assertEquals(1, header[2])
        assertEquals(0, header[3])

        // Dart 版踩过的坑：1-bit PNG 解码后「白=1、黑=0」，所以黑点要用 == 0 判断。
        val rows = decodeRawRows(png)
        assertEquals(4, rows.size)
        for (y in 0 until 4) {
            for (x in 0 until 4) {
                val bit = (rows[y][x / 8].toInt() ushr (7 - (x % 8))) and 1
                val expectedDark = (x + y) % 2 == 0
                if (expectedDark) assertEquals(0, bit) else assertEquals(1, bit)
            }
        }
    }
}
