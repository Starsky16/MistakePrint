package com.starksky16.mistake_print.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureInPicture
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.starksky16.mistake_print.MainActivity
import com.starksky16.mistake_print.figures.*
import com.starksky16.mistake_print.render.raster.binarize
import com.starksky16.mistake_print.render.raster.encodeBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 题图库页：管理函数图、SVG 与相册位图；点「复制引用」把 `[[figN]]` 插入题干。 */
@Composable
fun FigureStorePage(
    activity: MainActivity,
    onBack: () -> Unit,
    embedded: Boolean = false,
    store: FigureStore = FigureStore(File(activity.filesDir, "figures")),
    onInsertText: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf(emptyList<FigureEntry>()) }
    var error by remember { mutableStateOf<String?>(null) }
    var showFunctionDialog by remember { mutableStateOf(false) }
    var showSvgDialog by remember { mutableStateOf(false) }

    fun refresh() {
        entries = store.listAll()
    }

    LaunchedEffect(Unit) { refresh() }

    fun copyReference(entry: FigureEntry) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("题图引用", entry.reference))
        if (onInsertText != null) {
            onInsertText(entry.reference)
        }
    }

    /** 从相册选图并导入题图库。 */
    fun pickFromGallery() {
        activity.onImagePicked = { uri ->
            scope.launch(Dispatchers.IO) {
                try {
                    val bytes = activity.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("无法读取选中的图片")
                    val id = nextFigureId(store.list())
                    val png = importFigureImage(bytes, id)
                    if (png != null) {
                        store.save(FigureEntry(id, "图片 $id", png.spec), png.png)
                        refresh()
                    } else {
                        error = "图片处理失败"
                    }
                } catch (e: Exception) {
                    error = e.message
                } finally {
                    activity.onImagePicked = null
                }
            }
        }
        activity.startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            },
            MainActivity.REQ_PICK_IMAGE,
        )
    }

    val actions: @Composable () -> Unit = {
        Row {
            IconButton(onClick = { showFunctionDialog = true }) {
                Icon(Icons.Outlined.PictureInPicture, contentDescription = "添加函数图")
            }
            IconButton(onClick = { showSvgDialog = true }) {
                Icon(Icons.Outlined.Add, contentDescription = "粘贴 SVG")
            }
            IconButton(onClick = { pickFromGallery() }) {
                Icon(Icons.Outlined.Image, contentDescription = "从相册导入")
            }
        }
    }

    Scaffold(
        topBar = if (embedded) (@Composable {}) else (@Composable { AppBar("题图库", onBack = onBack, actions = actions) }),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (embedded) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(onClick = { pickFromGallery() }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("相册", maxLines = 1)
                    }
                    FilledTonalButton(onClick = { showSvgDialog = true }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("SVG", maxLines = 1)
                    }
                    FilledTonalButton(onClick = { showFunctionDialog = true }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.PictureInPicture, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("函数图", maxLines = 1)
                    }
                }
            }
            if (error != null) {
                Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            }
            Text(
                "共 ${entries.size} 张题图；复制引用后在题干里粘贴 [[figN]] 即可插图。",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                items(entries, key = { it.id }) { entry ->
                    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable { copyReference(entry) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("${entry.id} · ${entry.name}")
                                Text(
                                    when (val spec = entry.spec) {
                                        is FunctionSpec -> "函数图：${spec.figure.label}"
                                        is SvgSpec -> "SVG 矢量图"
                                        is RasterSpec -> "位图 ${spec.width}×${spec.height}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            IconButton(onClick = { copyReference(entry) }) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = "复制引用")
                            }
                            IconButton(onClick = {
                                store.delete(entry.id)
                                refresh()
                            }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "删除")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFunctionDialog) {
        FunctionFigureDialog(
            onDismiss = { showFunctionDialog = false },
            onConfirm = { figure ->
                val id = nextFigureId(store.list())
                store.save(FigureEntry(id, figure.label, FunctionSpec(figure)))
                refresh()
                showFunctionDialog = false
            },
        )
    }
    if (showSvgDialog) {
        SvgFigureDialog(
            onDismiss = { showSvgDialog = false },
            onConfirm = { source ->
                val id = nextFigureId(store.list())
                val (w, h) = svgViewBoxSize(source)
                val fixed = normalizeSvgViewBox(ensureSvgFontFamily(source))
                store.save(FigureEntry(id, "SVG $id", SvgSpec(fixed, w, h)))
                refresh()
                showSvgDialog = false
            },
        )
    }
}

@Composable
fun FunctionFigureDialog(onDismiss: () -> Unit, onConfirm: (FunctionFigure) -> Unit) {
    var expr by remember { mutableStateOf("x^2-2") }
    var xMin by remember { mutableStateOf("-6") }
    var xMax by remember { mutableStateOf("6") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加函数图") },
        text = {
            Column {
                OutlinedTextField(value = expr, onValueChange = { expr = it }, label = { Text("y=f(x)，多条用换行分隔") }, minLines = 2)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = xMin, onValueChange = { xMin = it }, label = { Text("x 最小") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    OutlinedTextField(value = xMax, onValueChange = { xMax = it }, label = { Text("x 最大") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                }
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    val fig = buildFunctionFigure(
                        expressions = expr.split('\n'),
                        xMin = xMin.toDouble(),
                        xMax = xMax.toDouble(),
                    )
                    onConfirm(fig)
                } catch (e: Exception) {
                    error = e.message
                }
            }) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun SvgFigureDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var source by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("粘贴 SVG 图") },
        text = {
            Column {
                Text("让 AI 按提示词生成 SVG 后粘进来；文字必须带 font-family。", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = source, onValueChange = { source = it }, label = { Text("SVG 源码") }, minLines = 5, maxLines = 8)
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val trimmed = source.trim()
                if (!Regex("<svg", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)) {
                    error = "请粘贴完整的 <svg> 代码"
                } else {
                    onConfirm(trimmed)
                }
            }) { Text("添加") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("SVG 提示词", kSvgPrompt))
                }) { Text("复制提示词") }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}

/** 把相册导入的位图缩到最长边 1024 并抖动成 1-bit PNG（对齐 Dart 版 image_import.dart）。 */
private fun importFigureImage(bytes: ByteArray, id: String): ImportedFigure? {
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val maxEdge = 1024
    val scale = minOf(maxEdge.toFloat() / decoded.width, maxEdge.toFloat() / decoded.height, 1f)
    val w = maxOf(1, (decoded.width * scale).toInt())
    val h = maxOf(1, (decoded.height * scale).toInt())
    val scaled = Bitmap.createScaledBitmap(decoded, w, h, true)
    val pixels = IntArray(w * h)
    scaled.getPixels(pixels, 0, w, 0, 0, w, h)
    val rgba = ByteArray(w * h * 4)
    var i = 0
    for (p in pixels) {
        rgba[i++] = ((p ushr 16) and 0xFF).toByte()
        rgba[i++] = ((p ushr 8) and 0xFF).toByte()
        rgba[i++] = (p and 0xFF).toByte()
        rgba[i++] = ((p ushr 24) and 0xFF).toByte()
    }
    val black = binarize(
        com.starksky16.mistake_print.render.raster.RawCapture(rgba, w, h),
        protectStructureLines = false,
        strictThreshold = 128,
        structureRunLength = 24,
        promoteSubDotStrokes = false,
    )
    val png = encodeBitmap(black, withPhys = false, dpi = 203)
    decoded.recycle()
    if (scaled != decoded) scaled.recycle()
    return ImportedFigure(RasterSpec("$id.png", w, h), png)
}

private data class ImportedFigure(val spec: RasterSpec, val png: ByteArray)
