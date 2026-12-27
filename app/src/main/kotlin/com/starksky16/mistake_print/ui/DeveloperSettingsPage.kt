package com.starksky16.mistake_print.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.starksky16.mistake_print.profiles.OversizeStrategy
import com.starksky16.mistake_print.profiles.detectThinLinePreset
import com.starksky16.mistake_print.state.ProfileController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 开发者模式：裸参数、开关、超宽策略与一键重置。 */
@Composable
fun DeveloperSettingsPage(
    controller: ProfileController,
    onBack: () -> Unit,
) {
    val profile = rememberProfile(controller)
    val preset = detectThinLinePreset(profile)
    val scope = CoroutineScope(Dispatchers.Main)

    Scaffold(
        topBar = {
            AppBar(
                "开发者模式",
                onBack = onBack,
                actions = {
                    IconButton(onClick = { scope.launch { controller.resetToDefault() } }) {
                        Icon(Icons.Outlined.RestartAlt, contentDescription = "重置为默认值")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
        ) {
            DevHeader("当前档位")
            Text(
                preset?.label ?: "自定义",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            DevHeader("档案")
            Text(
                "${profile.id} · ${profile.name}",
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            DevHeader("版式")
            DevSlider("最小可读字号", profile.minFontPx.toFloat(), 10f..30f, "点") {
                scope.launch { controller.update(profile.copy(minFontPx = it.toDouble())) }
            }
            DevSlider("公式字号", profile.mathFontPx.toFloat(), 18f..48f, "点") {
                scope.launch { controller.update(profile.copy(mathFontPx = it.toDouble())) }
            }
            DevSlider("行高倍数", profile.lineHeight.toFloat(), 1.0f..2.0f, "×", decimals = 1) {
                scope.launch { controller.update(profile.copy(lineHeight = it.toDouble())) }
            }

            DevHeader("二值化")
            DevSwitch(
                title = "亚点笔画提升",
                subtitle = "把覆盖率不足一个点的窄灰带规则化成 1 点宽的实线",
                checked = profile.promoteSubDotStrokes,
            ) { scope.launch { controller.update(profile.copy(promoteSubDotStrokes = it)) } }
            DevSlider("严格阈值", profile.threshold.toFloat(), 100f..210f, "") {
                scope.launch { controller.update(profile.copy(threshold = it.toInt())) }
            }
            DevSwitch(
                title = "水平长游程结构线保护",
                subtitle = "救回被抗锯齿抹掉的分数线与根号横线",
                checked = profile.protectStructureLines,
            ) { scope.launch { controller.update(profile.copy(protectStructureLines = it)) } }
            DevSlider("结构线最小游程", profile.structureRunLength.toFloat(), 2f..12f, "点") {
                scope.launch { controller.update(profile.copy(structureRunLength = it.toInt())) }
            }
            DevSlider("最小线宽", profile.minLineWidthPx.toFloat(), 1f..3f, "点") {
                scope.launch { controller.update(profile.copy(minLineWidthPx = it.toInt())) }
            }
            DevSwitch(
                title = "min-max 灰度归一",
                subtitle = "二值化前把灰度拉伸到 [0,248]，对齐官方出图",
                checked = profile.enhanceMinMax,
            ) { scope.launch { controller.update(profile.copy(enhanceMinMax = it)) } }
            DevSwitch(
                title = "亮区 CLAHE",
                subtitle = "亮部占比过半时对亮区做限制对比度增强",
                checked = profile.enhanceClahe,
            ) { scope.launch { controller.update(profile.copy(enhanceClahe = it)) } }

            DevHeader("输出")
            DevSwitch(
                title = "写入 pHYs（打印机分辨率）",
                subtitle = "按机型档案写入 dpi（P1=203 / P2=300）",
                checked = profile.writePhys,
            ) { scope.launch { controller.update(profile.copy(writePhys = it)) } }

            DevHeader("超宽公式策略")
            OversizeStrategy.entries.forEach { option ->
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .clickable { scope.launch { controller.update(profile.copy(oversizeStrategy = option)) } }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = profile.oversizeStrategy == option, onClick = {
                        scope.launch { controller.update(profile.copy(oversizeStrategy = option)) }
                    })
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when (option) {
                            OversizeStrategy.LINE_BREAK -> "先按 TeX 规则断行，仍超宽才整体缩放"
                            OversizeStrategy.SCALE -> "不尝试断行，直接整体缩放"
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DevHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
    )
    HorizontalDivider()
}

@Composable
private fun DevSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun DevSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    decimals: Int = 0,
    onChange: (Float) -> Unit,
) {
    var current by remember(label) { mutableFloatStateOf(value) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f))
            // 行高这类小数值不能截成整数（1.3 → “1 ×” 看着像坏了）。
            val shown = if (decimals > 0) "%.${decimals}f".format(current) else current.toInt().toString()
            Text("$shown $unit")
        }
        Slider(
            value = current.coerceIn(range),
            valueRange = range,
            onValueChange = { current = it },
            onValueChangeFinished = { onChange(current) },
        )
    }
}
