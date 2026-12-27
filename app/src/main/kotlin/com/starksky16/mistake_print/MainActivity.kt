package com.starksky16.mistake_print

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import io.ratex.RaTeXFontLoader
import com.starksky16.mistake_print.native.GalleryStore
import com.starksky16.mistake_print.native.MmjDirectPrinter
import com.starksky16.mistake_print.state.ProfileController
import com.starksky16.mistake_print.ui.MistakePrintApp
import java.io.File

/**
 * 应用入口：Compose 宿主 + 原生权限/分享回调转发。
 *
 * 旧 Flutter 版 `MainActivity` 的相册/分享逻辑已抽到 `GalleryStore` 与 `ShareService`；
 * 选图沿用 `ACTION_OPEN_DOCUMENT` + `onActivityResult`（requestCode=201），
 * 不引入 `androidx.activity:activity-ktx` 的 `registerForActivityResult`。
 *
 * 入站分享图片（ACTION_SEND 且 MIME 为 image 通配）暂存在 [pendingSharedUri]，
 * 由 `HomeShellPage` 在冷启动或 onNewIntent 后取走并导入题图库。
 */
class MainActivity : ComponentActivity() {
    companion object {
        /** 与旧版一致，避免与 Flutter 插件 requestCode 冲突。 */
        const val REQ_PICK_IMAGE = 201
        const val REQ_WRITE = 101
        /** 选图大小上限 32 MB，与 Flutter 版 MAX_PICK_BYTES 一致。 */
        const val MAX_PICK_BYTES = 32L * 1024 * 1024
    }

    lateinit var galleryStore: GalleryStore
        private set

    lateinit var mmjDirectPrinter: MmjDirectPrinter
        private set

    lateinit var profileController: ProfileController
        private set

    /** 选图回调：由 UI 层设置，收到 content:// uri 时触发。 */
    var onImagePicked: ((Uri) -> Unit)? = null

    /** 别的 App 分享进来的图片；等 UI 层来取（冷/热启动均适用）。 */
    var pendingSharedUri: Uri? = null
        private set

    /** 分享图片到达回调：热启动 onNewIntent 时触发，UI 层据此取走 [pendingSharedUri]。 */
    var onSharedImageArrived: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // AAR 把 KaTeX 字体合并进 assets/fonts，需先加载；否则
        // RaTeXFontLoader.getTypeface 在未加载时返回 null，公式整段画不出来
        // （真机表现为「识别到 1 处公式」但出图全白）。
        RaTeXFontLoader.loadFromAssets(this, "fonts")
        galleryStore = GalleryStore(this)
        mmjDirectPrinter = MmjDirectPrinter(this)
        profileController = ProfileController(
            File(filesDir, "profile.json"),
            File(filesDir, "prefs.json"),
        )
        captureSharedIntent(intent, notify = false)
        setContent { MistakePrintApp(activity = this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureSharedIntent(intent, notify = true)
    }

    /** 冷启动/热启动都抓取 ACTION_SEND 的 EXTRA_STREAM；热启动额外通知 UI 层。 */
    private fun captureSharedIntent(intent: Intent?, notify: Boolean) {
        if (intent?.action != Intent.ACTION_SEND) return
        @Suppress("DEPRECATION")
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return
        pendingSharedUri = uri
        if (notify) onSharedImageArrived?.invoke()
    }

    /** UI 层取走分享图片；返回后清空暂存，防止重复导入。 */
    fun consumeSharedImage(): Uri? {
        val uri = pendingSharedUri
        pendingSharedUri = null
        return uri
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_WRITE || requestCode == GalleryStore.REQ_READ) {
            galleryStore.onRequestPermissionsResult(requestCode, grantResults)
        }
        if (requestCode == MmjDirectPrinter.REQ_BT_CONNECT) {
            mmjDirectPrinter.onRequestPermissionsResult(grantResults)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_IMAGE && resultCode == Activity.RESULT_OK) {
            val uri = data?.data ?: return
            val size = try {
                contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            } catch (_: Exception) {
                -1L
            }
            if (size > MAX_PICK_BYTES) {
                onPickError?.invoke("这张图 ${size / 1024 / 1024} MB，超过 32 MB 上限")
                return
            }
            onImagePicked?.invoke(uri)
        }
    }

    /** 选图失败（超限/读取失败）时由 UI 层展示提示。 */
    var onPickError: ((String) -> Unit)? = null
}
