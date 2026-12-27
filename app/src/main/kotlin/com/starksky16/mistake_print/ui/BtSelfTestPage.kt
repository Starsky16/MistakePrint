package com.starksky16.mistake_print.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.starksky16.mistake_print.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** E3 蓝牙直连打印自检页：配对设备、最小实验、诊断序列与通道扫描。 */
@Composable
fun BtSelfTestPage(activity: MainActivity, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf("尚未执行自检") }
    var busy by remember { mutableStateOf(false) }

    fun run(block: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                result = withContext(Dispatchers.IO) { block() }
            } catch (e: Exception) {
                result = "异常：${e.message}"
            } finally {
                busy = false
            }
        }
    }

    Scaffold(topBar = { AppBar("蓝牙直连自检（E3）", onBack = onBack) }) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val printer = remember { activity.mmjDirectPrinter }
            Text("先在系统设置里配对喵喵机，再点下方按钮；未授权时会弹出 BLUETOOTH_CONNECT 权限申请。", style = MaterialTheme.typography.bodySmall)
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                run {
                    if (!printer.ensurePermission()) "请授予蓝牙连接权限后重试" else printer.bondedNames()
                }
            }) { Text("查看已配对设备") }
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                run { if (!printer.ensurePermission()) "请授予蓝牙连接权限后重试" else printer.probeBattery() }
            }) { Text("查询电量（连通性自检）") }
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                run { if (!printer.ensurePermission()) "请授予蓝牙连接权限后重试" else printer.diagnose() }
            }) { Text("诊断序列（逐条读回包）") }
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                run { if (!printer.ensurePermission()) "请授予蓝牙连接权限后重试" else printer.printSingleBlackLine() }
            }) { Text("最小实验 A：单行全黑 + 走纸") }
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                run { if (!printer.ensurePermission()) "请授予蓝牙连接权限后重试" else printer.printImageOnly(95) }
            }) { Text("最小实验 B：只发测试图") }
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                run { if (!printer.ensurePermission()) "请授予蓝牙连接权限后重试" else printer.printTestPattern() }
            }) { Text("打印完整测试图（浓度 95）") }
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                run { if (!printer.ensurePermission()) "请授予蓝牙连接权限后重试" else printer.scanChannels() }
            }) { Text("扫描 RFCOMM 通道 1–8") }
            HorizontalDivider()
            Text("结果：", style = MaterialTheme.typography.titleSmall)
            Text(result, style = MaterialTheme.typography.bodySmall)
        }
    }
}
