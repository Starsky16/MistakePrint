package com.starksky16.mistake_print.ui

import android.graphics.BitmapFactory
import android.app.Activity
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.starksky16.mistake_print.native.GalleryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 输出图片页：列出本应用写入相册的图片，支持单张删除与全部清空。 */
@Composable
fun ImageStorePage(
    galleryStore: GalleryStore,
    activity: Activity,
    onBack: () -> Unit,
    embedded: Boolean = false,
) {
    var images by remember { mutableStateOf<List<Map<String, Any?>>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var showClearAll by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun refresh() {
        try {
            galleryStore.ensureReadPermission(activity)
            images = withContext(Dispatchers.IO) { galleryStore.listImages() }
            error = null
        } catch (e: Exception) {
            error = "读取失败：${e.message}"
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Scaffold(
        topBar = if (embedded) (@Composable {}) else (@Composable {
            AppBar(
                "输出图片",
                onBack = onBack,
                actions = {
                    TextButton(enabled = images.isNotEmpty(), onClick = { showClearAll = true }) {
                        Text("全部清空")
                    }
                },
            )
        }),
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (error != null) {
                Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
            }
            if (images.isEmpty()) {
                Text("还没有输出图片", modifier = Modifier.padding(16.dp))
            } else {
                Text(
                    "共 ${images.size} 张 · 占用 ${formatBytes(images.sumOf { (it["size"] as? Number)?.toLong() ?: 0L })}",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
                LazyColumn {
                    items(images, key = { it["uri"].toString() }) { item ->
                        val uri = item["uri"]?.toString() ?: return@items
                        val name = item["name"]?.toString() ?: ""
                        val size = (item["size"] as? Number)?.toLong() ?: 0L
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // 别在 composition 里同步读盘：缩略图走 produceState 在 IO 线程读，
                            // 主线程只拿结果重建。
                            val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
                                initialValue = null,
                                key1 = uri,
                            ) {
                                value = withContext(Dispatchers.IO) {
                                    try {
                                        val bytes = galleryStore.readBytes(uri)
                                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                    } catch (_: Exception) {
                                        null
                                    }
                                }
                            }
                            val currentBitmap = bitmap
                            if (currentBitmap != null) {
                                Image(
                                    bitmap = currentBitmap,
                                    contentDescription = name,
                                    modifier = Modifier.width(72.dp).height(72.dp),
                                    contentScale = ContentScale.Fit,
                                )
                            } else {
                                Spacer(Modifier.width(72.dp).height(72.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(name)
                                Text(formatBytes(size), style = MaterialTheme.typography.bodySmall)
                            }
                            TextButton(onClick = { pendingDelete = item }) { Text("删除") }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }

    pendingDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这张图") },
            confirmButton = {
                TextButton(onClick = {
                    val uri = item["uri"]?.toString()
                    pendingDelete = null
                    if (uri != null) {
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { galleryStore.deleteImage(uri) }
                                refresh()
                            } catch (e: Exception) {
                                error = "删除失败：${e.message}"
                            }
                        }
                    }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }

    if (showClearAll) {
        AlertDialog(
            onDismissRequest = { showClearAll = false },
            title = { Text("清空全部输出图片") },
            text = { Text("共 ${images.size} 张将从相册中删除，无法恢复。继续？") },
            confirmButton = {
                TextButton(onClick = {
                    showClearAll = false
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { galleryStore.deleteAllImages() }
                            refresh()
                        } catch (e: Exception) {
                            error = "清空失败：${e.message}"
                        }
                    }
                }) { Text("清空") }
            },
            dismissButton = { TextButton(onClick = { showClearAll = false }) { Text("取消") } },
        )
    }
}

/** 字节数格式化（与 Dart 版 `formatBytes` 一致）。 */
private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
}
