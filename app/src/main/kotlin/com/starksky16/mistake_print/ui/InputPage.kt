package com.starksky16.mistake_print.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import android.content.res.AssetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.starksky16.mistake_print.domain.OutputMode
import com.starksky16.mistake_print.figures.FigureStore
import com.starksky16.mistake_print.domain.preprocess
import com.starksky16.mistake_print.domain.tokenize
import com.starksky16.mistake_print.render.OffscreenRenderException
import com.starksky16.mistake_print.render.OffscreenRenderer
import com.starksky16.mistake_print.render.PrintImage
import com.starksky16.mistake_print.state.AppPrefs
import com.starksky16.mistake_print.state.AppPrefsStore
import com.starksky16.mistake_print.state.ProfileController
import java.io.File

/** 出错时展示给用户的兜底样例（点一下就能出图，省得对着空输入框发呆）。 */
const val SAMPLE_TEXT =
    """错题 1：已知 △ABC ≌ △DEF，∠A = 30°，AB // DE。求 ${'$'}\frac{AB}{DE}${'$'} 的值。"""

/** 首页：粘贴题干 → 出图 → 进预览页分享。 */
@Composable
fun InputPage(
    controller: ProfileController,
    prefsStore: AppPrefsStore,
    assets: AssetManager,
    onNavigateSettings: () -> Unit,
    onImageReady: (PrintImage, List<String>) -> Unit,
    initialText: String = "",
    onBack: (() -> Unit)? = null,
    figureStore: FigureStore,
) {
    var text by remember { mutableStateOf(initialText) }
    var prefs by remember { mutableStateOf(AppPrefs()) }
    var rendering by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0.0) }
    var stage by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        prefs = prefsStore.load()
    }

    val trimmed = text.trim()
    val summary = if (trimmed.isEmpty()) "" else preprocess(trimmed, prefs.outputMode).report.summaryLine
    val profile = rememberProfile(controller)

    suspend fun setMode(mode: OutputMode) {
        if (mode == prefs.outputMode) return
        val next = prefs.copyWith(outputMode = mode)
        prefs = next
        prefsStore.save(next)
    }

    suspend fun doRender() {
        if (trimmed.isEmpty() || rendering) return
        val prepared = preprocess(trimmed, prefs.outputMode)
        val tokens = tokenize(prepared.text)
        val referenced = tokens.filter { it.kind == com.starksky16.mistake_print.domain.TokenKind.figure }.map { it.value }
        val figures = figureStore.load(referenced)
        val missing = referenced.filter { !figures.containsKey(it) }
        val notices = prepared.report.notices +
            tokens.mapNotNull { it.warning } +
            missing.map { "找不到题图 $it，已用占位框代替" }
        rendering = true
        error = null
        progress = 0.0
        stage = "准备"
        try {
            val image = withContext(Dispatchers.Default) {
                val rasterBytes = figureStore.loadRasterBytes(figures)
                val renderer = OffscreenRenderer(assets)
                renderer.render(prepared.text, profile, figures, rasterBytes) { p ->
                    progress = p.progress
                    stage = p.stage
                }
            }
            rendering = false
            onImageReady(image, notices)
        } catch (e: OffscreenRenderException) {
            error = e.message
            rendering = false
        } catch (e: Exception) {
            error = e.message ?: "出图失败"
            rendering = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(APP_NAME) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onNavigateSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "设置")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                OutputMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = mode == prefs.outputMode,
                        onClick = { scope.launch { setMode(mode) } },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = OutputMode.entries.size),
                        label = { Text(mode.label) },
                    )
                }
            }

            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp),
                enabled = !rendering,
                label = { Text("题干（直接粘贴 AI 解答即可，裸 LaTeX 会自动识别）") },
                placeholder = { Text(SAMPLE_TEXT, maxLines = 4) },
                trailingIcon = {
                    IconButton(enabled = !rendering, onClick = { text = SAMPLE_TEXT }) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = "填入样例")
                    }
                },
                textStyle = TextStyle.Default,
            )

            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (rendering) {
                    LinearProgressIndicator(
                        progress = { if (progress == 0.0) 0f else progress.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text("${(progress * 100).toInt()}% · $stage", style = MaterialTheme.typography.bodySmall)
                } else if (error != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    if (summary.isNotEmpty()) {
                        Text(summary, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        "输出宽度 ${profile.printableDotsWidth} 点（1:1，不做缩放）",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Button(
                enabled = !rendering && trimmed.isNotEmpty(),
                onClick = { scope.launch { doRender() } },
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) {
                Icon(Icons.Outlined.Print, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (rendering) "正在出图…" else "生成图片")
            }
        }
    }
}
