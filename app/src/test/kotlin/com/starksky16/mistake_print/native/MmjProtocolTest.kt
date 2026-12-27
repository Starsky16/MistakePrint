package com.starksky16.mistake_print.native

import org.junit.Assert.*
import org.junit.Test

/** 期望值由 zlib.crc32 独立算出并与官方 App HCI 真帧逐字节比对，锁死帧头/长度/序号/CRC 字节序。 */
class MmjProtocolTest {
    private fun hex(bytes: ByteArray): String = bytes.joinToString(" ") { "%02X".format(it) }

    @Test
    fun 浓度95帧与官方抓包逐字节一致() {
        assertEquals(
            "02 19 00 01 00 5F E8 A3 D6 29 03",
            hex(MmjProtocol.densityPacket(MmjProtocol.densityDeep)),
        )
    }

    @Test
    fun 固定种子帧与官方抓包逐字节一致() {
        assertEquals(
            "02 18 00 04 00 21 95 76 35 1C DF 44 21 03",
            hex(MmjProtocol.packet(0x18, 0, byteArrayOf(0x21.toByte(), 0x95.toByte(), 0x76.toByte(), 0x35.toByte()))),
        )
    }

    @Test
    fun CRC种子按命令分() {
        assertEquals(MmjProtocol.kCrcSeed, MmjProtocol.crcSeedFor(0x18))
        for (cmd in listOf(MmjProtocol.cmdPrintData, MmjProtocol.cmdSetDensity, MmjProtocol.cmdFeedLine, MmjProtocol.cmdSetPaperType, 0x1B)) {
            assertEquals(MmjProtocol.kCrcSeedSession, MmjProtocol.crcSeedFor(cmd))
        }
    }

    @Test
    fun 走纸300行帧字节完全一致() {
        assertEquals(
            "02 1A 00 02 00 2C 01 C7 49 EF 0F 03",
            hex(MmjProtocol.feedLinePacket(300)),
        )
    }

    @Test
    fun 发图帧长度序号与CRC正确() {
        val rows = ByteArray(96)
        rows.fill(0xAA.toByte(), 0, 48)
        rows.fill(0xFF.toByte(), 48, 96)
        val pkt = MmjProtocol.imagePacket(rows)
        assertEquals(10 + 96, pkt.size)
        assertEquals("02 00 00 60 00", hex(pkt.copyOfRange(0, 5)))
        assertEquals("C3 57 B2 1E", hex(pkt.copyOfRange(101, 105)))
        assertEquals(0x03.toByte(), pkt.last())
    }

    @Test
    fun 序号写进第三字节() {
        val rows = ByteArray(96)
        assertEquals(0.toByte(), MmjProtocol.imagePacket(rows, 0)[2])
        assertEquals(7.toByte(), MmjProtocol.imagePacket(rows, 7)[2])
        assertEquals(3.toByte(), MmjProtocol.densityPacket(80, 3)[2])
    }

    @Test
    fun 全黑行等于48字节0xFF() {
        val packed = MmjProtocol.packRows(listOf(List(384) { true }))
        assertEquals(48, packed.size)
        assertTrue(packed.all { it == 0xFF.toByte() })
    }

    @Test
    fun 位序MSB在左() {
        val row0 = MutableList(384) { false }.also { it[0] = true }
        val packed0 = MmjProtocol.packRows(listOf(row0))
        assertEquals(0x80.toByte(), packed0[0])
        assertTrue(packed0.copyOfRange(1, 48).all { it == 0.toByte() })

        val row8 = MutableList(384) { false }.also { it[8] = true }
        assertEquals(0x80.toByte(), MmjProtocol.packRows(listOf(row8))[1])
    }

    @Test
    fun 分片按960字节整行对齐() {
        val chunks = MmjProtocol.chunk(ByteArray(5000))
        assertEquals(listOf(960, 960, 960, 960, 960, 200), chunks.map { it.size })
        assertEquals(MmjProtocol.kRowBytes * MmjProtocol.kRowsPerChunk, MmjProtocol.kChunkBytes)
    }

    @Test
    fun 测试图宽度恒定且有足够墨迹() {
        val rows = MmjProtocol.testPattern()
        assertTrue(rows.isNotEmpty())
        assertTrue(rows.all { it.size == 384 })
        val ink = rows.sumOf { row -> row.count { it } }
        assertTrue(ink > 1000)
    }

    @Test
    fun 测试图帧序列分包序号递增() {
        val packets = MmjProtocol.testPrintPackets()
        assertEquals(MmjProtocol.cmdSetPaperType.toByte(), packets[0][1])
        assertEquals(0.toByte(), packets[0][2])
        assertEquals(MmjProtocol.cmdSetDensity.toByte(), packets[1][1])
        assertEquals(0.toByte(), packets[1][2])
        assertEquals(MmjProtocol.cmdFeedLine.toByte(), packets[2][1])
        val imageCount = packets.size - 4
        for (i in 0 until imageCount) {
            assertEquals(MmjProtocol.cmdPrintData.toByte(), packets[3 + i][1])
            assertEquals(i.toByte(), packets[3 + i][2])
        }
        assertEquals(MmjProtocol.cmdFeedLine.toByte(), packets.last()[1])
        assertEquals(0.toByte(), packets.last()[2])
    }
}
