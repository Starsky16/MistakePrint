package com.starksky16.mistake_print.native

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.OutputStream
import java.util.UUID

/**
 * 喵喵机 P1 直连打印（E3 实验）。
 *
 * 只做一件事：把 Dart 侧拼好的字节帧按顺序写进经典蓝牙 SPP。协议细节全在
 * `lib/share/mmj_protocol.dart`（可在纯 Dart 单测里锁死），这里不重复实现。
 */
class MmjPrinter {

    companion object {
        /** SPP（Serial Port Profile）标准 UUID。 */
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

        /** 已配对设备名的候选关键字（大小写无关）。 */
        private val NAME_HINTS = listOf("paperang", "mmj", "miaomiao", "喵喵")
    }

    /** 在已配对设备里找喵喵机；找不到就退回第一个已配对设备。 */
    @SuppressLint("MissingPermission")
    fun findPrinter(): BluetoothDevice? {
        val adapter: BluetoothAdapter = BluetoothAdapter.getDefaultAdapter() ?: return null
        if (!adapter.isEnabled) return null
        val bonded: Set<BluetoothDevice> = adapter.bondedDevices ?: return null
        if (bonded.isEmpty()) return null
        val hit = bonded.firstOrNull { d ->
            val name = (d.name ?: "").lowercase()
            NAME_HINTS.any { name.contains(it) }
        }
        return hit ?: bonded.first()
    }

    /** 已配对设备名列表，供 UI 显示与排错。 */
    @SuppressLint("MissingPermission")
    fun bondedNames(): String {
        val adapter: BluetoothAdapter = BluetoothAdapter.getDefaultAdapter() ?: return "无蓝牙"
        if (!adapter.isEnabled) return "蓝牙未开启"
        val bonded = adapter.bondedDevices ?: return "无已配对设备"
        if (bonded.isEmpty()) return "无已配对设备"
        return bonded.joinToString("；") { "${it.name} (${it.address})" }
    }

    /**
     * 连接并顺序写出所有帧。
     *
     * @param packets 每项是一整帧（含帧头与 CRС），按顺序写出
     * @param gapMs   帧间停顿；打印点阵时给设备留出缓冲时间
     * @return 空串表示成功，否则是中文错误说明
     */
    @SuppressLint("MissingPermission")
    fun write(packets: List<ByteArray>, gapMs: Long, onStage: (String) -> Unit = {}): String {
        val device = findPrinter() ?: return "未找到已配对的喵喵机（请先在系统设置里配对）"
        onStage("选中设备：${device.name ?: "?"} (${device.address})")
        var socket: BluetoothSocket? = null
        return try {
            // 先按标准 SPP 建链；部分廉价模块不实现服务记录查找，回落到 channel 1。
            onStage("开始建链…")
            socket = try {
                device.createRfcommSocketToServiceRecord(SPP_UUID).also { it.connect() }
            } catch (primary: Exception) {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
                val fallback = device.javaClass
                    .getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    .invoke(device, 1) as BluetoothSocket
                onStage("标准 SPP 失败，回落 channel 1")
                fallback.connect()
                fallback
            }
            onStage("已连接，开始写入 ${packets.size} 帧")
            val out: OutputStream = socket.outputStream
            for (packet in packets) {
                out.write(packet)
                out.flush()
                if (gapMs > 0) Thread.sleep(gapMs)
            }
            ""
        } catch (e: Exception) {
            "发送失败：${e.javaClass.simpleName} ${e.message ?: ""}"
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * 连通性自检：连上后发送给定帧，并尝试读一次回包（最多等 [readTimeoutMs]）。
     * 回包能说明帧头/CRC 被设备接受；超时说明帧被静默丢弃。
     */
    @SuppressLint("MissingPermission")
    fun probe(packets: List<ByteArray>, readTimeoutMs: Int = 3000): String {
        val device = findPrinter() ?: return "未找到已配对的喵喵机"
        var socket: BluetoothSocket? = null
        return try {
            socket = try {
                device.createRfcommSocketToServiceRecord(SPP_UUID).also { it.connect() }
            } catch (primary: Exception) {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
                val fallback = device.javaClass
                    .getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    .invoke(device, 1) as BluetoothSocket
                fallback.connect()
                fallback
            }
            val sock: BluetoothSocket = socket ?: return "未建立连接"
            val out: OutputStream = sock.outputStream
            for (p in packets) {
                out.write(p)
                out.flush()
            }
            // BluetoothSocket 没有可用的读超时 API：用独立读线程 + join 限时。
            val holder = arrayOfNulls<String>(1)
            val reader = Thread {
                try {
                    val buf = ByteArray(512)
                    val n = sock.inputStream.read(buf)
                    if (n > 0) {
                        holder[0] = buf.take(n).joinToString(" ") { "%02X".format(it) }
                    }
                } catch (_: Throwable) {
                    // 关闭 socket 会让读线程抛异常退出，属预期
                }
            }
            reader.start()
            reader.join(readTimeoutMs.toLong())
            val data = holder[0]
            if (data == null) {
                "${device.name ?: "?"}：无回包（${readTimeoutMs}ms）——帧可能被丢弃，或设备在睡眠"
            } else {
                "${device.name ?: "?"}：回包 ${data.split(" ").size} 字节 $data"
            }
        } catch (e: Throwable) {
            "自检失败：${e.javaClass.simpleName} ${e.message ?: ""}"
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * 诊断序列：逐条发送并读回包，聚合为可读文本。
     * 用来判断设备到底执行/应答了哪些命令（对比"是否出纸"）。
     */
    @SuppressLint("MissingPermission")
    fun probeSequence(
        steps: List<ByteArray>,
        labels: List<String>,
        gapMs: Long = 350,
        readTimeoutMs: Int = 700,
    ): String {
        val device = findPrinter() ?: return "未找到已配对的喵喵机"
        var socket: BluetoothSocket? = null
        val sb = StringBuilder()
        return try {
            socket = try {
                device.createRfcommSocketToServiceRecord(SPP_UUID).also { it.connect() }
            } catch (primary: Exception) {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
                val fallback = device.javaClass
                    .getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    .invoke(device, 1) as BluetoothSocket
                fallback.connect()
                fallback
            }
            val sock: BluetoothSocket = socket ?: return "未建立连接"
            val out: OutputStream = sock.outputStream
            for (i in steps.indices) {
                out.write(steps[i])
                out.flush()
                Thread.sleep(gapMs)
                val holder = arrayOfNulls<String>(1)
                val reader = Thread {
                    try {
                        val buf = ByteArray(512)
                        val n = sock.inputStream.read(buf)
                        if (n > 0) holder[0] = buf.take(n).joinToString(" ") { "%02X".format(it) }
                    } catch (_: Throwable) {
                    }
                }
                reader.start()
                reader.join(readTimeoutMs.toLong())
                sb.append(labels.getOrElse(i) { "步骤${i + 1}" })
                    .append("：")
                    .append(holder[0] ?: "无回包")
                    .append("\n")
            }
            sb.toString()
        } catch (e: Throwable) {
            "诊断失败：${e.javaClass.simpleName} ${e.message ?: ""}"
        } finally {
            try {
                socket?.close()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * 通道扫描：依次尝试 RFCOMM channel 1..[maxChannel]，各发一条查询帧，
     * 记录连接结果与是否收到回包。用于确认"打印数据通道"是否与"控制通道"不同。
     */
    @SuppressLint("MissingPermission")
    fun scanChannels(probe: ByteArray, maxChannel: Int = 8, readTimeoutMs: Int = 600): String {
        val device = findPrinter() ?: return "未找到已配对的喵喵机"
        val sb = StringBuilder()
        for (ch in 1..maxChannel) {
            var socket: BluetoothSocket? = null
            try {
                socket = device.javaClass
                    .getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    .invoke(device, ch) as BluetoothSocket
                socket.connect()
                socket.outputStream.write(probe)
                socket.outputStream.flush()
                val holder = arrayOfNulls<String>(1)
                val reader = Thread {
                    try {
                        val buf = ByteArray(256)
                        val n = socket.inputStream.read(buf)
                        if (n > 0) holder[0] = buf.take(n).joinToString(" ") { "%02X".format(it) }
                    } catch (_: Throwable) {
                    }
                }
                reader.start()
                reader.join(readTimeoutMs.toLong())
                sb.append("ch$ch：连接成功，")
                    .append(holder[0] ?: "无回包")
                    .append("\n")
            } catch (e: Throwable) {
                sb.append("ch$ch：连接失败（${e.javaClass.simpleName}）\n")
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
                Thread.sleep(200)
            }
        }
        return sb.toString()
    }
}
