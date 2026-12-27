package com.starksky16.mistake_print.native

/** 喵喵机 P1 经典蓝牙（SPP）指令帧构造。
 *
 * 协议事实来源：抓官方 App 的 HCI 日志 + 反编译 APK 实证，帧结构为
 * `[0x02][cmd][分包序号][len u16 LE][payload][crc32 u32 LE][0x03]`。
 *
 * 硬事实：
 * - 第三个字节是**分包序号**（0、1、2…），同一条指令内从 0 开始；不是「剩余帧数」。
 * - CRC 是标准 zlib CRC32（poly 0xEDB88320），种子按命令分：`cmd == 0x18` 用固定
 *   [kCrcSeed]，其余命令用会话密钥（P1L 实测退化成 0，即 [kCrcSeedSession]）。
 * - 点阵不压缩：SPP 直连发的是原始 1 位点阵。
 * - 官方每包切 **960 字节 = 48 × 20 行**（[kChunkBytes]）。
 *
 * 本文件只做纯字节拼装，不涉及蓝牙，便于单测。
 */
object MmjProtocol {
    /** `cmd == 0x18` 专用 CRC32 种子。 */
    const val kCrcSeed: Int = 0x35769521

    /** 会话 CRC32 种子；P1L 实测就是 0。 */
    const val kCrcSeedSession: Int = 0

    /** 需要固定种子的命令号，目前只见 0x18。 */
    const val cmdCrcStandard: Int = 0x18

    /** 每行字节数：384 点 / 8。 */
    const val kRowBytes: Int = 48
    /** 每包行数；与打印机行缓冲对齐。 */
    const val kRowsPerChunk: Int = 20
    /** 每包字节数 = 48 × 20 行。 */
    const val kChunkBytes: Int = kRowBytes * kRowsPerChunk

    const val cmdPrintData: Int = 0
    const val cmdSetDensity: Int = 25
    const val cmdFeedLine: Int = 26
    const val cmdSetPaperType: Int = 44

    /** 浓度档位字节值（官方 PrintDensityManager：0→55、1→75、2→95）。 */
    const val densityLight: Int = 55
    const val densityModerate: Int = 75
    const val densityDeep: Int = 95

    /** 组装一帧。帧长 = 5 + payload + 4 + 1。 */
    fun packet(cmd: Int, index: Int, payload: ByteArray): ByteArray {
        val len = payload.size
        val out = ByteArray(10 + len)
        out[0] = 0x02
        out[1] = (cmd and 0xFF).toByte()
        out[2] = (index and 0xFF).toByte()
        out[3] = (len and 0xFF).toByte()
        out[4] = ((len ushr 8) and 0xFF).toByte()
        payload.copyInto(out, 5)
        val crc = crc32(payload, crcSeedFor(cmd))
        out[5 + len] = (crc and 0xFF).toByte()
        out[6 + len] = ((crc ushr 8) and 0xFF).toByte()
        out[7 + len] = ((crc ushr 16) and 0xFF).toByte()
        out[8 + len] = ((crc ushr 24) and 0xFF).toByte()
        out[9 + len] = 0x03
        return out
    }

    /** 按命令选 CRC 种子：只有 [cmdCrcStandard]（0x18）用固定种子。 */
    fun crcSeedFor(cmd: Int): Int = if ((cmd and 0xFF) == cmdCrcStandard) kCrcSeed else kCrcSeedSession

    /** zlib 语义的 CRC32（初始 0xFFFFFFFF、末尾取反），种子为 [seed]。 */
    fun crc32(data: ByteArray, seed: Int): Int {
        var crc = (seed.toLong() xor 0xFFFFFFFFL) and 0xFFFFFFFFL
        for (b in data) {
            val idx = ((crc xor (b.toLong() and 0xFF)) and 0xFFL).toInt()
            crc = (table[idx].toLong() xor (crc ushr 8)) and 0xFFFFFFFFL
        }
        return (crc xor 0xFFFFFFFFL).toInt()
    }

    private val table: IntArray = buildTable()

    private fun buildTable(): IntArray = IntArray(256) { i ->
        var c = i
        repeat(8) { c = if ((c and 1) != 0) (0xEDB88320.toInt() xor (c ushr 1)) else (c ushr 1) }
        c
    }

    fun densityPacket(density: Int, index: Int = 0): ByteArray =
        packet(cmdSetDensity, index, byteArrayOf((density and 0xFF).toByte()))

    fun paperTypePacket(paperType: Int = 0, index: Int = 0): ByteArray =
        packet(cmdSetPaperType, index, byteArrayOf((paperType and 0xFF).toByte()))

    fun feedLinePacket(lines: Int, index: Int = 0): ByteArray = packet(
        cmdFeedLine,
        index,
        byteArrayOf((lines and 0xFF).toByte(), ((lines ushr 8) and 0xFF).toByte()),
    )

    /** 把「每行 384 个布尔（true=黑）」压成打印机要的位流：逐行、MSB 在左。 */
    fun packRows(rows: List<List<Boolean>>): ByteArray {
        val out = ByteArray(rows.size * kRowBytes)
        for (r in rows.indices) {
            val row = rows[r]
            for (x in row.indices) {
                if (row[x]) out[r * kRowBytes + (x ushr 3)] = (out[r * kRowBytes + (x ushr 3)].toInt() or (0x80 ushr (x and 7))).toByte()
            }
        }
        return out
    }

    fun imagePacket(packed: ByteArray, index: Int = 0): ByteArray =
        packet(cmdPrintData, index, packed)

    /** 按 [kChunkBytes]（960 字节 = 20 行）切片，与官方 App 一致。 */
    fun chunk(data: ByteArray, max: Int = kChunkBytes): List<ByteArray> {
        val out = mutableListOf<ByteArray>()
        var i = 0
        while (i < data.size) {
            val end = minOf(i + max, data.size)
            out.add(data.copyOfRange(i, end))
            i = end
        }
        return out
    }

    /** 测试图：1 点细线、2 点粗线、实心块、棋盘格、斜线——用于真机判断细线存活。 */
    fun testPattern(width: Int = 384, height: Int = 120): List<List<Boolean>> {
        val rows = List(height) { MutableList(width) { false } }
        fun line(y: Int, x0: Int, x1: Int, thickness: Int) {
            for (t in 0 until thickness) {
                val yy = y + t
                if (yy < 0 || yy >= height) continue
                for (x in maxOf(0, x0) until minOf(x1, width)) rows[yy][x] = true
            }
        }
        for (i in 0 until 5) line(4 + i * 6, 8, 180, 1)
        for (i in 0 until 5) line(4 + i * 6, 196, 368, 2)
        for (i in 0 until 24) {
            val x = 8 + i * 16
            val th = if (i % 2 == 0) 1 else 2
            for (t in 0 until th) {
                for (y in 40 until 88) if (x + t < width) rows[y][x + t] = true
            }
        }
        for (y in 40 until 88) for (x in 200 until 260) rows[y][x] = true
        for (y in 40 until 88) for (x in 280 until 360) if (((x + y) and 1) == 0) rows[y][x] = true
        for (i in 0 until 60) {
            val y = 92 + (i * 24 / 60)
            val x = 8 + i * 6
            if (y < height && x < width) rows[y][x] = true
        }
        return rows
    }

    /** 测试图的完整帧序列（paperType → density → 图像分片 → 走纸）。 */
    fun testPrintPackets(density: Int = densityDeep, feedLines: Int = 300): List<ByteArray> {
        val packed = packRows(testPattern())
        val chunks = chunk(packed)
        return buildList {
            add(paperTypePacket())
            add(densityPacket(density))
            add(feedLinePacket(50))
            chunks.forEachIndexed { i, c -> add(imagePacket(c, i)) }
            add(feedLinePacket(feedLines))
        }
    }
}
