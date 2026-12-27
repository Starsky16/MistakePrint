package com.starksky16.mistake_print.figures

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.starksky16.mistake_print.render.raster.Dither
import com.starksky16.mistake_print.render.raster.RawCapture
import com.starksky16.mistake_print.render.raster.encodeBitmap
import kotlin.math.min

/** 导入图片的最长边上限（像素），与 Dart 版 kImportMaxSidePx 一致。 */
const val kImportMaxSidePx = 1024

/** 导入结果：一份可入库的规格 + 已经抖动好的 1-bit PNG。 */
data class ImportedFigure(val spec: RasterSpec, val png: ByteArray)

/** 把任意格式的图片字节处理成可直接入库的黑白题图。
 *
 * 步骤：解码 → 等比缩到最长边 ≤ [kImportMaxSidePx] → Stucki 抖动 → 1-bit PNG。
 * **抖动必须在缩放之后做**：先抖再缩会插值出灰阶，等于白抖一遍。
 * 缩放用区域平均（ARGB_8888 的 Bitmap.createScaledBitmap 在缩小路径上即面积平均），
 * 抖动用算术平均灰度，与官方二值灰度路径一致。
 */
fun importFigureImage(bytes: ByteArray, id: String): ImportedFigure? {
    val decoded = try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (_: Exception) {
        return null
    } ?: return null
    val fitted = fitLongestSide(decoded, kImportMaxSidePx)
    val w = fitted.width
    val h = fitted.height
    val pixels = IntArray(w * h)
    fitted.getPixels(pixels, 0, w, 0, 0, w, h)
    val rgba = ByteArray(w * h * 4)
    var i = 0
    for (p in pixels) {
        rgba[i++] = ((p ushr 16) and 0xFF).toByte()
        rgba[i++] = ((p ushr 8) and 0xFF).toByte()
        rgba[i++] = (p and 0xFF).toByte()
        rgba[i++] = ((p ushr 24) and 0xFF).toByte()
    }
    val black = Dither.stuckiDither(RawCapture(rgba, w, h))
    if (black.isEmpty()) return null
    val png = encodeBitmap(black, withPhys = false, dpi = 203)
    return ImportedFigure(RasterSpec("$id.png", w, h), png)
}

/** 等比缩放到最长边不超过 [limit]；已经够小就原样返回（不放大）。 */
private fun fitLongestSide(source: Bitmap, limit: Int): Bitmap {
    val longest = maxOf(source.width, source.height)
    if (longest <= limit) return source
    val scale = limit.toDouble() / longest
    val width = (source.width * scale).toInt().coerceIn(1, limit)
    val height = (source.height * scale).toInt().coerceIn(1, limit)
    return Bitmap.createScaledBitmap(source, width, height, true)
}
