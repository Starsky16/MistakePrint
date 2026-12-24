package com.starksky16.mistake_print.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.starksky16.mistake_print.MainActivity
import com.starksky16.mistake_print.render.PrintImage
import com.starksky16.mistake_print.state.AppPrefsStore

/** 应用显示名（首页标题与「关于」共用一处）。 */
const val APP_NAME = "MistakePrint"

/** 应用版本号，与 `app/build.gradle.kts` 的 baseVersionName 一致。 */
const val APP_VERSION = "1.3.0"

private val SeedGreen = Color(0xFF2E6B4F)

/** 应用根：持有唯一一份 ProfileController，并把当前档案共享给整棵树。 */
@Composable
fun MistakePrintApp(activity: MainActivity) {
    val controller = activity.profileController
    MaterialTheme(colorScheme = lightColorScheme(primary = SeedGreen)) {
        var screen by remember { mutableStateOf<Screen>(Screen.Input) }
        var pendingImage by remember { mutableStateOf<PrintImage?>(null) }
        var pendingNotices by remember { mutableStateOf<List<String>>(emptyList()) }

        when (val current = screen) {
            Screen.Input -> InputPage(
                controller = controller,
                prefsStore = AppPrefsStore { java.io.File(activity.filesDir, "prefs.json") },
                assets = activity.assets,
                onNavigateSettings = { screen = Screen.Settings },
                onImageReady = { image, notices ->
                    pendingImage = image
                    pendingNotices = notices
                    screen = Screen.Preview
                },
            )

            Screen.Preview -> {
                val image = pendingImage
                if (image == null) {
                    screen = Screen.Input
                } else {
                    PreviewPage(
                        image = image,
                        notices = pendingNotices,
                        galleryStore = activity.galleryStore,
                        activity = activity,
                        onBack = { screen = Screen.Input },
                    )
                }
            }

            Screen.Settings -> SettingsPage(
                controller = controller,
                onBack = { screen = Screen.Input },
                onOpenImageStore = { screen = Screen.ImageStore },
                onOpenDeveloper = { screen = Screen.DeveloperSettings },
            )

            Screen.DeveloperSettings -> DeveloperSettingsPage(
                controller = controller,
                onBack = { screen = Screen.Settings },
            )

            Screen.ImageStore -> ImageStorePage(
                galleryStore = activity.galleryStore,
                onBack = { screen = Screen.Settings },
            )
        }
    }
}

private sealed class Screen {
    object Input : Screen()
    object Preview : Screen()
    object Settings : Screen()
    object DeveloperSettings : Screen()
    object ImageStore : Screen()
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
