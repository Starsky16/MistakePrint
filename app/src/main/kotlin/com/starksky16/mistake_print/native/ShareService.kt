package com.starksky16.mistake_print.native

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 系统分享（由旧 MainActivity 的 share 原生能力平移而来）：
 * 通用 ACTION_SEND + 系统 chooser，不 setPackage，保持通用；
 * Android 11+ package visibility 已由 AndroidManifest.xml 的 `<queries>` 覆盖。
 */
object ShareService {

    private const val MIME_PNG = "image/png"

    /**
     * 发起图片分享，返回 "shared"（已拉起 chooser）或 "unavailable"（无接收应用）。
     * 异常直接抛出，由上层捕获并展示错误信息。
     */
    fun shareImage(
        context: Context,
        uriStr: String,
        mime: String = MIME_PNG,
    ): String {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, Uri.parse(uriStr))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        // 没有任何应用能接收就早退，给上层明确的 unavailable（而非空面板）。
        if (context.packageManager.queryIntentActivities(send, 0).isEmpty()) {
            return "unavailable"
        }
        val chooser = Intent.createChooser(send, "分享 / 发送图片").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(chooser)
        return "shared"
    }
}
