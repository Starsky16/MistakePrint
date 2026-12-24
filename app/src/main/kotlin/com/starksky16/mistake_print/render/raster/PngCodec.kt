package com.starksky16.mistake_print.render.raster

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/** PNG 文件签名。 */
private val kPngSignature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

/** 单个 IDAT 块最多承载的压缩后字节数，与 Dart `image` 包的 `PngEncoder` 一致。 */
private const val kMaxDataChunkSize = 0x10000

/** pHYs 里 dpi 换算成「点/米」的系数，与 Dart `image` 包 `PngPhysicalPixelDimensions` 一致。 */
private const val kInchesPerMeter = 39.3701

/** 压缩缓冲；作为 IDAT 块上限，与 Dart `PngEncoder` 一致。 */
private val kDeflateBuffer = ByteArray(kMaxDataChunkSize)

/** 把黑点矩阵编码成 1-bit 灰度 PNG（bitDepth=1 / colorType=0）。
 *
 * [dpi] 来自机型档案（P1=203、P2=300），写入 pHYs 块；官方 App 与系统按它
 * 解释物理尺寸，写错会导致打印件整体放大或缩小。 */
fun encodeBitmap(
    black: List<BooleanArray>,
    withPhys: Boolean,
    dpi: Int,
): ByteArray {
    val h = black.size
    val w = black.first().size
    // PNG 1-bit 灰度规范：bit=0 为黑、bit=1 为白；每行按 MSB 在前打包成 ceil(w/8) 字节。
    val rowBytes = (w + 7) / 8
    val raw = ByteArray(h * rowBytes)
    for (y in 0 until h) {
        for (x in 0 until w) {
            if (!black[y][x]) {
                val idx = y * rowBytes + x / 8
                raw[idx] = (raw[idx].toInt() or (0x80 ushr (x % 8))).toByte()
            }
        }
    }
    val dark = countDark(black)
    println("[矩阵] ${w}x$h black=$dark (${"%.2f".format(dark * 100.0 / (w * h))}%)")
    return encodePng(w, h, bitDepth = 1, colorType = 0, raw = raw, withPhys = withPhys, dpi = dpi)
}

/** 把捕获结果编码成 8-bit 灰度 PNG，用于观察 App 是否做抖动。 */
fun encodeGray(
    cap: RawCapture,
    withPhys: Boolean,
    dpi: Int,
): ByteArray {
    val lum = luminanceOf(cap)
    return encodePng(
        cap.width,
        cap.height,
        bitDepth = 8,
        colorType = 0,
        raw = lum,
        withPhys = withPhys,
        dpi = dpi,
    )
}

/** 按 PNG 规范自写编码：filter=none、zlib 压缩级别 6、零第三方依赖。 */
private fun encodePng(
    width: Int,
    height: Int,
    bitDepth: Int,
    colorType: Int,
    raw: ByteArray,
    withPhys: Boolean,
    dpi: Int,
): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(kPngSignature)

    // IHDR：宽、高、位深、颜色类型、压缩方式、滤波方式、隔行方式。
    val ihdr = ByteArray(13)
    writeUint32(ihdr, 0, width)
    writeUint32(ihdr, 4, height)
    ihdr[8] = bitDepth.toByte()
    ihdr[9] = colorType.toByte()
    ihdr[10] = 0
    ihdr[11] = 0
    ihdr[12] = 0
    writeChunk(out, "IHDR", ihdr)

    if (withPhys) {
        val phys = ByteArray(9)
        val ppm = (dpi * kInchesPerMeter + 0.5).toInt()
        writeUint32(phys, 0, ppm)
        writeUint32(phys, 4, ppm)
        phys[8] = 1 // unitMeter
        writeChunk(out, "pHYs", phys)
    }

    val rowBytes = (width * bitDepth + 7) / 8
    val row = ByteArray(rowBytes + 1)
    row[0] = 0 // PngFilter.none
    val deflater = Deflater(6)
    val compressed = ByteArrayOutputStream()
    try {
        for (y in 0 until height) {
            System.arraycopy(raw, y * rowBytes, row, 1, rowBytes)
            deflater.setInput(row)
            while (!deflater.needsInput()) {
                deflateStep(deflater, compressed, out)
            }
        }
        deflater.finish()
        while (!deflater.finished()) {
            deflateStep(deflater, compressed, out)
        }
    } finally {
        deflater.end()
    }
    flushCompressed(compressed, out)

    writeChunk(out, "IEND", ByteArray(0))
    return out.toByteArray()
}

/** 把 [deflater] 每次吐出的压缩字节累积起来，按 64KiB 切成 IDAT 块。 */
private fun deflateStep(
    deflater: Deflater,
    compressed: ByteArrayOutputStream,
    out: ByteArrayOutputStream,
) {
    val n = deflater.deflate(kDeflateBuffer)
    if (n > 0) {
        compressed.write(kDeflateBuffer, 0, n)
        flushCompressed(compressed, out)
    }
}

/** 把累积的压缩字节按 [kMaxDataChunkSize] 切块输出，避免一次性写超大 IDAT。 */
private fun flushCompressed(compressed: ByteArrayOutputStream, out: ByteArrayOutputStream) {
    val bytes = compressed.toByteArray()
    var offset = 0
    while (offset < bytes.size) {
        val n = minOf(bytes.size - offset, kMaxDataChunkSize)
        writeChunk(out, "IDAT", bytes.copyOfRange(offset, offset + n))
        offset += n
    }
    compressed.reset()
}

/** 写一个 PNG chunk：长度(4) + 类型(4) + 数据 + CRC32(4)。 */
private fun writeChunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
    val header = ByteArray(8)
    writeUint32(header, 0, data.size)
    for (i in 0 until 4) {
        header[4 + i] = type[i].code.toByte()
    }
    out.write(header)
    out.write(data)
    val crc = CRC32()
    crc.update(header, 4, 4)
    crc.update(data)
    val crcBytes = ByteArray(4)
    writeUint32(crcBytes, 0, crc.value.toInt())
    out.write(crcBytes)
}

/** 大端 uint32 写入。 */
private fun writeUint32(target: ByteArray, offset: Int, value: Int) {
    target[offset] = (value ushr 24).toByte()
    target[offset + 1] = (value ushr 16).toByte()
    target[offset + 2] = (value ushr 8).toByte()
    target[offset + 3] = value.toByte()
}
