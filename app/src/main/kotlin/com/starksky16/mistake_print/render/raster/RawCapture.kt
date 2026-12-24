package com.starksky16.mistake_print.render.raster

/**
 * 一次离屏渲染捕获到的原始 RGBA 像素。
 *
 * [rgba] 逐行排列，长度 = `width × height × 4`；空白处为不透明白。
 */
data class RawCapture(val rgba: ByteArray, val width: Int, val height: Int)

/** 逐像素计算亮度（0 黑 ~ 255 白），权重按 ITU-R BT.601。 */
fun luminanceOf(cap: RawCapture): ByteArray {
    val lum = ByteArray(cap.width * cap.height)
    for (i in lum.indices) {
        val r = cap.rgba[i * 4].toInt() and 0xFF
        val g = cap.rgba[i * 4 + 1].toInt() and 0xFF
        val b = cap.rgba[i * 4 + 2].toInt() and 0xFF
        lum[i] = ((r * 299 + g * 587 + b * 114) / 1000).toByte()
    }
    return lum
}
