package com.starksky16.mistake_print.native

import android.Manifest
import kotlin.coroutines.resume
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.starksky16.mistake_print.native.MmjProtocol.kRowBytes

/** E3（直连打印）通道：把 [MmjProtocol] 拼好的帧交给 [MmjPrinter] 写进经典蓝牙 SPP。
 *
 * 与 Flutter 版 `MmjDirectPrinter` 职责一致：协议字节在 [MmjProtocol]（可单测），
 * 蓝牙 I/O 在 [MmjPrinter]，这里只做权限与自检命令编排。
 */
class MmjDirectPrinter(private val activity: Activity) {
    companion object {
        const val REQ_BT_CONNECT = 103
    }

    private val printer = MmjPrinter()

    private var pendingPermission: kotlin.coroutines.Continuation<Boolean>? = null
    private var lastResultText: String = ""

    /** 提前申请蓝牙权限（API 31+ 为运行时权限）；等待授权结果后再返回。 */
    suspend fun ensurePermission(): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
        ) return true
        return kotlin.coroutines.suspendCoroutine { cont ->
            pendingPermission = cont
            activity.requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_BT_CONNECT)
        }
    }

    /** 由 MainActivity.onRequestPermissionsResult 转发授权结果。 */
    fun onRequestPermissionsResult(grantResults: IntArray) {
        val cont = pendingPermission ?: return
        pendingPermission = null
        cont.resume(grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED)
    }

    /** 上一次 E3 自检/打印现场，跨操作保留便于排错。 */
    fun lastResult(): String = lastResultText

    /** 通用命令自检：发一条任意命令帧并读回包。 */
    fun probeCommand(cmd: Int, payload: ByteArray): String {
        val out = printer.probe(listOf(MmjProtocol.packet(cmd, 0, payload)))
        lastResultText = out
        return out
    }

    /** 已配对设备名列表（排错用）。 */
    fun bondedNames(): String = printer.bondedNames()

    /** 打印内置测试图（1 点/2 点线、实心块、棋盘格、斜线）。 */
    fun printTestPattern(density: Int = MmjProtocol.densityDeep): String =
        printer.write(MmjProtocol.testPrintPackets(density = density), gapMs = 24)

    /** 最小实验 A：只发一行全黑（48 字节）+ 走纸，不带任何前置命令。 */
    fun printSingleBlackLine(): String {
        val row = ByteArray(kRowBytes) { 0xFF.toByte() }
        return printer.write(
            listOf(MmjProtocol.imagePacket(row), MmjProtocol.feedLinePacket(120)),
            gapMs = 40,
        )
    }

    /** 最小实验 B：只发图像（不加纸张类型/浓度前置）。 */
    fun printImageOnly(density: Int): String {
        val packed = MmjProtocol.packRows(MmjProtocol.testPattern())
        val packets = MmjProtocol.chunk(packed).mapIndexed { i, c -> MmjProtocol.imagePacket(c, i) } +
            MmjProtocol.feedLinePacket(300)
        return printer.write(packets, gapMs = 40)
    }

    /** 连通性自检：发「查询电量」帧并读回包。 */
    fun probeBattery(): String =
        printer.probe(listOf(MmjProtocol.packet(16, 0, byteArrayOf(1))))

    /** 诊断序列：纸张类型 → 浓度 → 走纸 → 单行点阵，逐条读回包。 */
    fun diagnose(): String {
        val row = ByteArray(kRowBytes) { 0xFF.toByte() }
        return printer.probeSequence(
            steps = listOf(
                MmjProtocol.paperTypePacket(),
                MmjProtocol.densityPacket(MmjProtocol.densityDeep),
                MmjProtocol.feedLinePacket(50),
                MmjProtocol.imagePacket(row),
                MmjProtocol.feedLinePacket(50),
            ),
            labels = listOf("纸张类型", "浓度95", "走纸50", "单行点阵", "再走纸50"),
        )
    }

    /** 扫描 RFCOMM 通道 1..8：各发一条查询电量帧，记录连接与回包。 */
    fun scanChannels(): String =
        printer.scanChannels(MmjProtocol.packet(16, 0, byteArrayOf(1)))

    /** 固定种子自检帧（0x18），供真机核对 CRC 是否被固件接受。 */
    fun probeStandardCrc(): String = printer.probe(
        listOf(MmjProtocol.packet(0x18, 0, byteArrayOf(0x21.toByte(), 0x95.toByte(), 0x76.toByte(), 0x35.toByte()))),
    )
}
