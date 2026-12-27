package com.starksky16.mistake_print.render

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.starksky16.mistake_print.figures.FigureEntry
import com.starksky16.mistake_print.native.GalleryStore
import com.starksky16.mistake_print.profiles.PaperProfile
import com.starksky16.mistake_print.render.raster.RawCapture
import com.starksky16.mistake_print.render.raster.binarize
import com.starksky16.mistake_print.render.raster.encodeBitmap
import com.starksky16.mistake_print.render.raster.supersampleFactor
import com.starksky16.mistake_print.render.raster.boxDownsampleRgba

/** 出图高度的硬上限（点），与 `lib/render/offscreen/offscreen_canvas.dart` 一致。 */
const val MAX_OUTPUT_HEIGHT_DOTS = 12000

/** 单次输入字符数上限，与 `lib/render/offscreen/print_renderer.dart` 一致。 */
const val MAX_INPUT_CHARS = 12000

class OffscreenRenderException(message: String) : Exception(message)

data class RenderProgress(val progress: Double, val stage: String)

data class PrintImage(
    val png: ByteArray,
    val width: Int,
    val height: Int,
    val blackDots: Int,
    val elapsedMs: Long,
    val warnings: List<String>,
) {
    val blackRatio: Double get() = if (width * height == 0) 0.0 else blackDots.toDouble() / (width * height)
}

/**
 * 离屏 1-bit 出图管线（对应 `OffscreenCanvas` + `PrintRenderer`）。
 *
 * 纯 Kotlin 后不再走 Flutter 的 `PipelineOwner` / `RenderRepaintBoundary.toImage()`，
 * 直接用 `Bitmap` + `Canvas` 超采样光栅化，再盒式降采样回「1 像素 = 1 打印点」，
 * 最后二值化并编码为 1-bit PNG（bitDepth=1 / colorType=0）。
 * 整个方法为纯 CPU 计算，调用方应在 Dispatchers.Default / IO 后台线程执行。
 */
class OffscreenRenderer(
    private val assets: AssetManager,
    private val galleryStore: GalleryStore? = null,
) {
    fun render(
        text: String,
        profile: PaperProfile,
        figures: Map<String, FigureEntry> = emptyMap(),
        rasterBytes: Map<String, ByteArray> = emptyMap(),
        onProgress: ((RenderProgress) -> Unit)? = null,
    ): PrintImage {
        require(text.length <= MAX_INPUT_CHARS) {
            "输入 ${text.length} 字，超过单次上限 $MAX_INPUT_CHARS 字，请拆成多道题再打印"
        }
        val started = System.currentTimeMillis()
        onProgress?.invoke(RenderProgress(0.05, "准备"))

        onProgress?.invoke(RenderProgress(0.10, "排版"))
        val layout = DocumentLayout.layout(text, profile, assets, figures, rasterBytes)
        if (layout.heightDots > MAX_OUTPUT_HEIGHT_DOTS) {
            throw OffscreenRenderException(
                "内容高度 ${layout.heightDots} 点超过上限 $MAX_OUTPUT_HEIGHT_DOTS 点，请拆分题目"
            )
        }

        // 纯 Bitmap 路径不经过 GPU 纹理上传，保留总像素预算防 OOM；
        // 纹理上限约束（原 EGL 查询）在本路径不再需要。
        val maxTextureSize = galleryStore?.queryMaxTextureSize()
        val factor = supersampleFactor(
            widthDots = layout.widthDots,
            heightDots = layout.heightDots,
            maxTextureSize = maxTextureSize,
        )
        onProgress?.invoke(
            RenderProgress(0.60, if (factor > 1) "光栅化（$factor× 超采样）" else "光栅化")
        )

        val bitmap = Bitmap.createBitmap(
            layout.widthDots * factor,
            layout.heightDots * factor,
            Bitmap.Config.ARGB_8888,
        )
        val rgba = try {
            val canvas = Canvas(bitmap)
            canvas.scale(factor.toFloat(), factor.toFloat())
            DocumentLayout.draw(canvas, layout, assets)
            extractRgba(bitmap)
        } finally {
            bitmap.recycle()
        }

        onProgress?.invoke(RenderProgress(0.90, "降采样与二值化"))
        val raw = boxDownsampleRgba(rgba, layout.widthDots * factor, layout.heightDots * factor, factor)
        require(raw.size == layout.widthDots * layout.heightDots * 4) {
            "降采样后尺寸与布局不一致"
        }
        // 二值化入参必须是 RGBA：binarize 内部会用 luminanceOf 按 rgba[i*4] 重新取亮度
        // 并在同一入口做 min-max / CLAHE 增强（与 Dart 版一致）。此前这里先算灰度、
        // 再把灰度数组当 RGBA 传进去，任何输入都会在 luminanceOf 里越界。
        val black = binarize(
            RawCapture(
                raw,
                layout.widthDots,
                layout.heightDots,
            ),
            protectStructureLines = profile.protectStructureLines,
            strictThreshold = profile.threshold,
            structureRunLength = profile.structureRunLength,
            promoteSubDotStrokes = profile.promoteSubDotStrokes,
            enhanceMinMax = profile.enhanceMinMax,
            enhanceClahe = profile.enhanceClahe,
        )
        val png = encodeBitmap(
            black,
            withPhys = profile.writePhys,
            dpi = profile.dpi,
        )
        val blackDots = black.sumOf { row -> row.count { it } }
        onProgress?.invoke(RenderProgress(1.0, "完成"))
        return PrintImage(
            png = png,
            width = layout.widthDots,
            height = layout.heightDots,
            blackDots = blackDots,
            elapsedMs = System.currentTimeMillis() - started,
            warnings = layout.warnings,
        )
    }

    /** 从 ARGB_8888 Bitmap 提取逐行 RGBA 字节。 */
    private fun extractRgba(bitmap: Bitmap): ByteArray {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = ByteArray(w * h * 4)
        var i = 0
        for (argb in pixels) {
            out[i++] = ((argb ushr 16) and 0xFF).toByte()
            out[i++] = ((argb ushr 8) and 0xFF).toByte()
            out[i++] = (argb and 0xFF).toByte()
            out[i++] = ((argb ushr 24) and 0xFF).toByte()
        }
        return out
    }
}
