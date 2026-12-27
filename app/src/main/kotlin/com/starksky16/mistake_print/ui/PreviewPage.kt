package com.starksky16.mistake_print.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.starksky16.mistake_print.MainActivity
import com.starksky16.mistake_print.native.GalleryStore
import com.starksky16.mistake_print.native.ShareService
import com.starksky16.mistake_print.render.PrintImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 预览页：尺寸/黑点占比/耗时/降级提示 + 保存相册 + 系统分享。 */
@Composable
fun PreviewPage(
    image: PrintImage,
    notices: List<String>,
    galleryStore: GalleryStore,
    activity: MainActivity,
    onBack: () -> Unit,
) {
    var saveState by remember { mutableStateOf<SaveState>(SaveState.Saving) }
    var shareMessage by remember { mutableStateOf<String?>(null) }
    var retryEpoch by remember { mutableStateOf(0) }
    val bitmap = remember(image.png) { BitmapFactory.decodeByteArray(image.png, 0, image.png.size)?.asImageBitmap() }

    LaunchedEffect(image.png, retryEpoch) {
        saveState = SaveState.Saving
        val name = "mistake_" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) +
            "-${image.width}x${image.height}.png"
        try {
            // requestPermissions 必须在主线程发起，不能包进 Dispatchers.IO；
            // 只有写文件的真实 IO 才切后台。
            galleryStore.ensureWritePermission(activity)
            val saved = withContext(Dispatchers.IO) {
                @Suppress("UNCHECKED_CAST")
                galleryStore.save(name, image.png) as Map<String, Any?>
            }
            saveState = SaveState.Saved(saved["uri"]?.toString() ?: name)
        } catch (e: Exception) {
            saveState = SaveState.Failed(e.message ?: "保存到相册失败")
        }
    }

    Scaffold(topBar = { AppBar("预览", onBack = onBack) }) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = "出图预览",
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    contentScale = ContentScale.Fit,
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.None,
                )
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Text("尺寸：${image.width} × ${image.height} 点")
                Text("黑点占比：${"%.2f".format(image.blackRatio * 100)}%")
                Text("耗时：${image.elapsedMs} ms")
                if (notices.isNotEmpty() || image.warnings.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("预处理与降级提示：", style = MaterialTheme.typography.titleSmall)
                    (notices + image.warnings).forEach { Text("· $it", style = MaterialTheme.typography.bodySmall) }
                }
                Spacer(Modifier.height(8.dp))
                when (val s = saveState) {
                    SaveState.Saving -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.width(18.dp).height(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("正在写入相册…")
                    }
                    is SaveState.Saved -> Text("已保存到相册 · ${s.uri}", style = MaterialTheme.typography.bodySmall)
                    is SaveState.Failed -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("保存到相册失败：${s.message}", color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                        androidx.compose.material3.TextButton(onClick = { retryEpoch++ }) { Text("重试") }
                    }
                }
                if (shareMessage != null) {
                    Text(shareMessage!!, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    enabled = saveState is SaveState.Saved,
                    onClick = {
                        val uri = (saveState as? SaveState.Saved)?.uri ?: return@Button
                        try {
                            val outcome = ShareService.shareImage(activity, uri, "image/png")
                            shareMessage = when (outcome) {
                                "shared" -> "已交给系统分享面板"
                                "unavailable" -> "没有应用可以接收这张图片"
                                else -> "拉起分享面板失败：$outcome"
                            }
                        } catch (e: Exception) {
                            shareMessage = "拉起分享面板失败：${e.message}"
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("分享 / 发送图片")
                }
            }
        }
    }
}

private sealed class SaveState {
    object Saving : SaveState()
    data class Saved(val uri: String) : SaveState()
    data class Failed(val message: String) : SaveState()
}
