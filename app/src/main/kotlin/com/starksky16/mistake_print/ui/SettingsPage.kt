package com.starksky16.mistake_print.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.starksky16.mistake_print.profiles.ThinLinePreset
import com.starksky16.mistake_print.profiles.builtInProfileById
import com.starksky16.mistake_print.profiles.detectThinLinePreset
import com.starksky16.mistake_print.profiles.kBuiltInProfiles
import com.starksky16.mistake_print.render.raster.kAggressiveThreshold
import com.starksky16.mistake_print.render.raster.kStrictThreshold
import com.starksky16.mistake_print.state.ProfileController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private val modelLabels = mapOf(
    "paperang-p1" to "喵喵机 P1",
    "paperang-p2" to "喵喵机 P2",
    "paperang-p2s" to "喵喵机 P2S",
)

/** 设置页：机型、细线增强档位、正文字号、输出图片管理与关于。 */
@Composable
fun SettingsPage(
    controller: ProfileController,
    onBack: () -> Unit,
    onOpenImageStore: () -> Unit,
    onOpenFigureStore: () -> Unit,
    onOpenBtSelfTest: () -> Unit,
    onOpenDeveloper: () -> Unit,
    embedded: Boolean = false,
) {
    val profile = rememberProfile(controller)
    var showModelDialog by remember { mutableStateOf(false) }
    var showAddModelDialog by remember { mutableStateOf(false) }
    var aboutTaps by remember { mutableIntStateOf(0) }

    Scaffold(topBar = if (embedded) (@Composable {}) else (@Composable { AppBar("设置", onBack = onBack) })) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
        ) {
            SectionHeader("机型")
            SettingsRow(
                title = "机型",
                subtitle = if (builtInProfileById(profile.id) == null) {
                    "当前 ${profile.name}（自定义）"
                } else {
                    "选择打印机型号"
                },
                onClick = { showModelDialog = true },
            )
            SettingsRow(
                title = "添加机型…",
                subtitle = "自定义机型将在后续版本提供",
                onClick = { showAddModelDialog = true },
            )

            SectionHeader("细线增强")
            val preset = detectThinLinePreset(profile)
            ThinLinePreset.entries.forEach { option ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clickable { CoroutineScope(Dispatchers.Main).launch { controller.setThinLinePreset(option) } }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = preset == option, onClick = {
                        CoroutineScope(Dispatchers.Main).launch { controller.setThinLinePreset(option) }
                    })
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(option.label)
                        Text(thinLineDescription(option), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            if (preset == null) {
                Text(
                    "当前参数由开发者模式自定义，不属于任何一个档位。",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            SectionHeader("正文字号")
            val fontOptions = listOf(16.0, 18.0, 20.0, 22.0, 24.0)
                .map { (it * profile.dpi / 203.0).roundToInt().toDouble() }
            val minMathPx = (24.0 * profile.dpi / 203.0).roundToInt().toDouble()
            val isPreset = fontOptions.contains(profile.bodyFontPx)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("正文字号")
                    Text(
                        if (isPreset) "正文字体大小" else "当前 ${profile.bodyFontPx.toInt()} 点（开发者自定义）",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                var expanded by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { expanded = true }) {
                        Text("${profile.bodyFontPx.toInt()} 点")
                    }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        fontOptions.forEach { option ->
                            DropdownMenuItem(
                                text = { Text("${option.toInt()} 点") },
                                onClick = {
                                    expanded = false
                                    val mathScale = profile.mathFontPx / profile.bodyFontPx
                                    val nextMinFont = minOf(profile.minFontPx, option)
                                    val nextMath = maxOf(minMathPx, mathScale * option)
                                    CoroutineScope(Dispatchers.Main).launch {
                                        controller.update(profile.copyWith(
                                            bodyFontPx = option,
                                            minFontPx = nextMinFont,
                                            mathFontPx = nextMath,
                                        ))
                                    }
                                },
                            )
                        }
                    }
                }
            }

            SectionHeader("题图与直连打印")
            SettingsRow(
                title = "题图库",
                subtitle = "函数图 / SVG / 相册导入，复制 [[figN]] 插入题干",
                onClick = onOpenFigureStore,
            )
            SettingsRow(
                title = "蓝牙直连自检（E3）",
                subtitle = "SPP 帧诊断与细线测试图",
                onClick = onOpenBtSelfTest,
            )

            SectionHeader("输出")
            SettingsRow(
                title = "输出图片管理",
                subtitle = "查看并清理历史出图",
                onClick = onOpenImageStore,
            )

            SectionHeader("关于")
            SettingsRow(
                title = APP_NAME,
                subtitle = "版本 $APP_VERSION · 再点 ${maxOf(0, 7 - aboutTaps)} 次进入开发者模式",
                onClick = {
                    aboutTaps++
                    if (aboutTaps >= 7) {
                        aboutTaps = 0
                        onOpenDeveloper()
                    }
                },
            )
        }
    }

    if (showModelDialog) {
        AlertDialog(
            onDismissRequest = { showModelDialog = false },
            title = { Text("机型") },
            text = {
                Column {
                    kBuiltInProfiles.forEach { option ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    CoroutineScope(Dispatchers.Main).launch {
                                        controller.update(option)
                                    }
                                    showModelDialog = false
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = profile.id == option.id, onClick = {
                                CoroutineScope(Dispatchers.Main).launch { controller.update(option) }
                                showModelDialog = false
                            })
                            Spacer(Modifier.width(8.dp))
                            Text(modelLabels[option.id] ?: option.name)
                        }
                    }
                    Text(
                        "添加机型…",
                        modifier = Modifier.clickable {
                            showModelDialog = false
                            showAddModelDialog = true
                        }.padding(vertical = 8.dp),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showModelDialog = false }) { Text("取消") } },
        )
    }

    if (showAddModelDialog) {
        AlertDialog(
            onDismissRequest = { showAddModelDialog = false },
            title = { Text("添加机型") },
            text = {
                Text("自定义机型将在后续版本提供。如需适配你的机型，欢迎到 GitHub 仓库提交「机型适配征集」issue。")
            },
            confirmButton = { TextButton(onClick = { showAddModelDialog = false }) { Text("知道了") } },
        )
    }
}

private fun thinLineDescription(preset: ThinLinePreset): String = when (preset) {
    ThinLinePreset.OFF -> "只做阈值判定：整张图最干净，但分数线可能被二值化抹掉、发丝笔画会断。"
    ThinLinePreset.STANDARD -> "严格阈值 $kStrictThreshold + 长水平游程保护 + 亚点笔画提升：分数线的横线与不完全占满一个点的细竖画都会被还原成 1 点宽的实线"
    ThinLinePreset.AGGRESSIVE -> "再把严格阈值抬到 $kAggressiveThreshold：墨更重，细线更实，代价是小字的内白可能糊在一起。"
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
    )
    HorizontalDivider()
}

@Composable
private fun SettingsRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
    ) {
        Text(title)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall)
    }
}
