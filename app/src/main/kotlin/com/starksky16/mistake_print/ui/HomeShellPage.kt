package com.starksky16.mistake_print.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.starksky16.mistake_print.MainActivity
import com.starksky16.mistake_print.figures.*
import com.starksky16.mistake_print.native.GalleryStore
import com.starksky16.mistake_print.render.PrintImage
import com.starksky16.mistake_print.state.AppPrefsStore
import java.io.File

/** 应用外壳：底部三 tab —— 打印 / 图库 / 设置，对齐 Flutter 版 HomeShell。
 *
 * 切 tab 不重建各页内容（输入页状态由 rememberSaveable 之外的方式维持在 shell 层）。
 */
@Composable
fun HomeShellPage(activity: MainActivity) {
    var tab by remember { mutableIntStateOf(0) }
    var libraryEpoch by remember { mutableIntStateOf(0) }
    var editorText by remember { mutableStateOf("") }
    var pendingImage by remember { mutableStateOf<Pair<PrintImage, List<String>>?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var subPage by remember { mutableStateOf<String?>(null) }
    val figureStore = remember { FigureStore(java.io.File(activity.filesDir, "figures")) }
    var toast by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun drainSharedImage() {
        val uri = activity.consumeSharedImage() ?: return
        val bytes = try {
            activity.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Exception) {
            toast = "无法读取分享的图片：${e.message}"
            return
        }
        if (bytes == null) { toast = "无法读取分享的图片"; return }
        val id = withContext(Dispatchers.IO) { nextFigureId(figureStore.list()) }
        val imported = withContext(Dispatchers.IO) { importFigureImage(bytes, id)?.let { imported -> figureStore.save(FigureEntry(id, "图片 $id", imported.spec), imported.png); imported.spec } }
        toast = if (imported != null) "已从分享导入 $id" else "分享的这张图解码不出来"
        tab = 1
        libraryEpoch++
    }

    LaunchedEffect(Unit) { drainSharedImage() }
    DisposableEffect(activity) {
        val listener: () -> Unit = { scope.launch { drainSharedImage() } }
        activity.onSharedImageArrived = listener
        onDispose { if (activity.onSharedImageArrived === listener) activity.onSharedImageArrived = null }
    }
    LaunchedEffect(Unit) {
        activity.onPickError = { toast = it }
    }

    Scaffold(
        bottomBar = if (showEditor || pendingImage != null || subPage != null) (@Composable {}) else {
            {
            NavigationBar {
                NavigationBarItem(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    icon = { Icon(Icons.Outlined.EditNote, contentDescription = null) },
                    label = { Text("打印") },
                )
                NavigationBarItem(
                    selected = tab == 1,
                    onClick = { tab = 1; libraryEpoch++ },
                    icon = { Icon(Icons.Outlined.PhotoLibrary, contentDescription = null) },
                    label = { Text("图库") },
                )
                NavigationBarItem(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    icon = { Icon(Icons.Outlined.Tune, contentDescription = null) },
                    label = { Text("设置") },
                )
            }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                0 -> PrintHomePage(
                    activity = activity,
                    figureStore = figureStore,
                    onOpenGallery = { tab = 1; libraryEpoch++ },
                    onOpenEditor = { showEditor = true },
                )
                1 -> LibraryPage(
                    key = libraryEpoch,
                    activity = activity,
                    figureStore = figureStore,
                    onEditorText = { text -> editorText = text; showEditor = true },
                )
                2 -> SettingsPage(
                    controller = activity.profileController,
                    onBack = {},
                    onOpenImageStore = { subPage = "imageStore" },
                    onOpenFigureStore = { subPage = "figureStore" },
                    onOpenBtSelfTest = { subPage = "btSelfTest" },
                    onOpenDeveloper = { subPage = "developer" },
                    embedded = true,
                )
            }
            if (showEditor) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    InputPage(
                        controller = activity.profileController,
                        prefsStore = AppPrefsStore { File(activity.filesDir, "prefs.json") },
                        assets = activity.assets,
                        initialText = editorText,
                        onNavigateSettings = { showEditor = false; tab = 2 },
                        onImageReady = { image, notices ->
                            pendingImage = image to notices
                        },
                        onBack = { showEditor = false },
                        figureStore = figureStore,
                    )
                }
            }
            when (subPage) {
                "imageStore" -> ImageStorePage(
                    galleryStore = activity.galleryStore,
                    activity = activity,
                    onBack = { subPage = null },
                )
                "figureStore" -> FigureStorePage(
                    activity = activity,
                    onBack = { subPage = null },
                )
                "btSelfTest" -> BtSelfTestPage(activity = activity, onBack = { subPage = null })
                "developer" -> DeveloperSettingsPage(
                    controller = activity.profileController,
                    onBack = { subPage = null },
                )
            }
            if (toast != null) {
                androidx.compose.material3.Snackbar(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                    action = { TextButton(onClick = { toast = null }) { Text("知道了") } },
                ) { Text(toast!!) }
            }
            pendingImage?.let { (image, notices) ->
                PreviewPage(
                    image = image,
                    notices = notices,
                    galleryStore = activity.galleryStore,
                    activity = activity,
                    onBack = { pendingImage = null },
                )
            }
        }
    }
}

/** 打印 tab：主入口卡 + 两张补充卡 + 最近生成横滑，对齐 Flutter 版 PrintHomePage。 */
@Composable
private fun PrintHomePage(
    activity: MainActivity,
    figureStore: FigureStore,
    onOpenGallery: () -> Unit,
    onOpenEditor: () -> Unit,
) {
    val galleryStore = activity.galleryStore
    val scope = rememberCoroutineScope()
    var showFunctionDialog by remember { mutableStateOf(false) }
    var figureEpoch by remember { mutableIntStateOf(0) }
    var recent by remember { mutableStateOf<List<Map<String, Any?>>>(emptyList()) }
    var thumbs by remember { mutableStateOf<Map<String, androidx.compose.ui.graphics.ImageBitmap>>(emptyMap()) }
    var message by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        try {
            galleryStore.ensureReadPermission(activity)
            val items = withContext(Dispatchers.IO) { galleryStore.listImages() }.take(6)
            recent = items
            val map = mutableMapOf<String, androidx.compose.ui.graphics.ImageBitmap>()
            for (item in items) {
                val uri = item["uri"]?.toString() ?: continue
                val bmp = withContext(Dispatchers.IO) {
                    try {
                        val bytes = galleryStore.readBytes(uri)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    } catch (_: Exception) { null }
                }
                if (bmp != null) map[uri] = bmp
            }
            thumbs = map
        } catch (_: Exception) { }
    }

    LaunchedEffect(Unit) { refresh() }

    Scaffold(topBar = { TopAppBar(title = { Text(APP_NAME) }) }) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            PrimaryCard(
                icon = Icons.Outlined.EditNote,
                title = "粘贴题干出图",
                subtitle = "支持 LaTeX 公式，出 1 位位图后分享给喵喵机",
                onClick = onOpenEditor,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SecondaryCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Outlined.ShowChart,
                    title = "函数图像",
                    subtitle = "表达式现画",
                    onClick = { showFunctionDialog = true },
                )
                SecondaryCard(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Outlined.AddPhotoAlternate,
                    title = "从相册加图",
                    subtitle = "作为题图插入",
                    onClick = {
                        activity.onImagePicked = { uri ->
                            scope.launch(Dispatchers.IO) {
                                try {
                                    val bytes = activity.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                        ?: error("无法读取选中的图片")
                                    val id = nextFigureId(figureStore.list())
                                    val imported = importFigureImage(bytes, id)?.let { imported -> figureStore.save(FigureEntry(id, "图片 $id", imported.spec), imported.png); imported.spec }
                                    message = if (imported != null) "已加进题图库 $id，写题时用 [[$id]] 引用" else "这张图解码不出来，换一张试试"
                                } catch (e: Exception) {
                                    message = "导入失败：${e.message}"
                                } finally {
                                    activity.onImagePicked = null
                                }
                            }
                        }
                        activity.startActivityForResult(
                            android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
                                type = "image/*"
                                addCategory(android.content.Intent.CATEGORY_OPENABLE)
                            },
                            MainActivity.REQ_PICK_IMAGE,
                        )
                    },
                )
            }
            if (message != null) {
                Spacer(Modifier.height(8.dp))
                Text(message!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.height(24.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("最近生成", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.weight(1f))
                if (recent.isNotEmpty()) TextButton(onClick = onOpenGallery) { Text("查看全部") }
            }
            Spacer(Modifier.height(8.dp))
            if (recent.isEmpty()) {
                Text("还没有输出图片", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 24.dp))
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(recent, key = { it["uri"].toString() }) { item ->
                        val uri = item["uri"].toString()
                        Column(modifier = Modifier.width(96.dp).clickable(onClick = onOpenGallery)) {
                            Box(
                                modifier = Modifier.fillMaxWidth().height(100.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                    .padding(4.dp),
                            ) {
                                val bmp = thumbs[uri]
                                if (bmp != null && bmp.width > 1) {
                                    Image(bmp, contentDescription = null, contentScale = ContentScale.Fit)
                                } else {
                                    Icon(Icons.Outlined.ImageNotSupported, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(item["name"]?.toString() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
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
                val id = nextFigureId(figureStore.list())
                figureStore.save(FigureEntry(id, figure.label, FunctionSpec(figure)))
                showFunctionDialog = false
                figureEpoch++
                message = "已存进题图库 $id，写题时用 [[$id]] 引用"
            },
        )
    }
}

@Composable
private fun PrimaryCard(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(modifier = Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null)
        }
    }
}

@Composable
private fun SecondaryCard(
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Card(modifier = modifier.clickable(onClick = onClick)) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** 图库 tab：两段 —— 题图（素材）/ 输出（成品），对齐 Flutter 版 LibraryPage。 */
@Composable
private fun LibraryPage(
    key: Int,
    activity: MainActivity,
    figureStore: FigureStore,
    onEditorText: (String) -> Unit,
) {
    var subTab by remember(key) { mutableIntStateOf(0) }
    Scaffold(topBar = { TopAppBar(title = { Text("图库") }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            PrimaryTabRow(selectedTabIndex = subTab) {
                Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("题图") })
                Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("输出") })
            }
            when (subTab) {
                0 -> FigureStorePage(
                    activity = activity,
                    onBack = {},
                    embedded = true,
                    store = figureStore,
                    onInsertText = onEditorText,
                )
                1 -> ImageStorePage(
                    galleryStore = activity.galleryStore,
                    activity = activity,
                    onBack = {},
                    embedded = true,
                )
            }
        }
    }
}
