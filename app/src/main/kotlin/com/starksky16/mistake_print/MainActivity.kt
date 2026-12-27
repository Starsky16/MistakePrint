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
 * 应用入口：Compose 宿主 + 原生权限回调转发。
 *
 * 旧 Flutter 版 `MainActivity` 的相册/分享逻辑已抽到 `GalleryStore` 与 `ShareService`；
 * 选图沿用 `ACTION_OPEN_DOCUMENT` + `onActivityResult`（requestCode=201），
 * 不引入 `androidx.activity:activity-ktx` 的 `registerForActivityResult`。
 */
class MainActivity : ComponentActivity() {
    companion object {
        /** 与旧版一致，避免与 Flutter 插件 requestCode 冲突。 */
        const val REQ_PICK_IMAGE = 201
        const val REQ_WRITE = 101
    }

    lateinit var galleryStore: GalleryStore
        private set

    lateinit var mmjDirectPrinter: MmjDirectPrinter
        private set

    lateinit var profileController: ProfileController
        private set

    /** 选图回调：由 UI 层设置，收到 content:// uri 时触发。 */
    var onImagePicked: ((Uri) -> Unit)? = null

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
        setContent { MistakePrintApp(activity = this) }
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
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_IMAGE && resultCode == Activity.RESULT_OK) {
            data?.data?.let { onImagePicked?.invoke(it) }
        }
    }
}
