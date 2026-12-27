package com.starksky16.mistake_print.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.starksky16.mistake_print.MainActivity
import com.starksky16.mistake_print.profiles.PaperProfile
import com.starksky16.mistake_print.state.ProfileController

/** 应用显示名（首页标题与「关于」共用一处）。 */
const val APP_NAME = "MistakePrint"

/** 应用版本号，与 `app/build.gradle.kts` 的 baseVersionName 一致。 */
const val APP_VERSION = "1.3.0"

/** 应用根：持有唯一一份 ProfileController，并把当前档案共享给整棵树。 */
@Composable
fun MistakePrintApp(activity: MainActivity) {
    val controller = activity.profileController
    // 启动时读一次存档（与 Flutter 版 main.dart 的 initState 对齐）；之后
    // SettingsPage 不再重复 load，避免每次进设置都把手改的参数刷回存档值。
    LaunchedEffect(Unit) { controller.load() }
    // 对齐 Flutter 版 ColorScheme.fromSeed(0xFF2E6B4F)：整套色板由绿色种子派生，
    // 不混入 M3 默认紫色。
    MaterialTheme(colorScheme = MpLightColorScheme) {
        // 对齐 Flutter 版 HomeShell：底部三 tab（打印/图库/设置）。
        HomeShellPage(activity = activity)
    }
}

/**
 * 订阅 [ProfileController] 的档案变化。
 *
 * Flutter 版用 `ProfileScope`（InheritedNotifier）触发整棵树下依赖页重建；
 * Compose 版用「监听 → mutableStateOf」做同一件事，页面读这个返回值即可
 * 在切换机型/改档位后立刻刷新，而不用额外引状态库。
 */
@Composable
fun rememberProfile(controller: ProfileController): PaperProfile {
    val state = remember(controller) { mutableStateOf(controller.profile) }
    DisposableEffect(controller) {
        val listener: () -> Unit = { state.value = controller.profile }
        controller.addListener(listener)
        onDispose { controller.removeListener(listener) }
    }
    return state.value
}

/** 统一页眉：返回键 + 标题 + 可选右侧操作。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppBar(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable (() -> Unit)? = null,
) {
    TopAppBar(
        title = { Text(title) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                }
            }
        },
        actions = { if (actions != null) actions() },
    )
}

@Composable
fun SettingsIconButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(Icons.Outlined.Settings, contentDescription = "设置")
    }
}
