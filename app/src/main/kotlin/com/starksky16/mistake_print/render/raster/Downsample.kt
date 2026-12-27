package com.starksky16.mistake_print.render.raster

import kotlin.math.min
import kotlin.math.sqrt

/** 超采样倍率上限。
 *
 * 1:1 光栅化下笔画覆盖率只有 0.36，硬阈值只能「丢掉整列」或「把 1/3 灰的像素
 * 全算黑」二选一，两条路都到不了能用（计划 §5.4a）。3× 后笔画会变成覆盖率准确
 * 的灰带，再由判决规则规则化成 1 点宽的实线。 */
const val kSupersampleMaxFactor = 3

/** 超采样后的**物理像素总数**预算。
 *
 * 物理像素数 = `点阵宽 × 点阵高 × S²`，因此 `S ≤ sqrt(预算 / (宽 × 高))`。
 * 3× 配上 12000 点的最大高度时，`ui.Image`、`toByteData`、跨 isolate 拷贝、
 * 灰度缓冲与黑点矩阵逐项相加约 870MB，必然 OOM。按总像素数限流后峰值降到百 MB
 * 量级：384 点宽下 ≤3472 点取 3×、≤7812 点取 2×、更长取 1×。 */
const val kSupersamplePixelBudget = 12000000

/** 引擎光栅化纹理边长上限的兜底常数（点）。
 *
 * 引擎把离屏画面交给 GPU 的 `toImage`，任一边超过 `GL_MAX_TEXTURE_SIZE` 时会
 * **静默等比缩小**，出图尺寸断言必然炸。真值由原生侧 EGL 查询（见
 * `OffscreenCanvas.queryMaxTextureSize`），查询失败（旧系统/通道异常）时退回
 * 这个保守值——主流 Android GPU 的纹理上限至少 4096。 */
const val kFallbackMaxTextureSize = 4096

/** 按总像素预算与纹理上限推出本次出图的超采样倍率。
 *
 * 高内容自动降精度（计划 §5.4a 待拍板第 5 项），宁可细线质量回落也不 OOM；
 * 同时受 [maxTextureSize] 约束：`S ≤ 纹理上限 / max(宽, 高)`，物理边长
 * `S×宽`、`S×高` 都必须落在 GPU 能吃下的范围里。1× 仍超上限时本函数返回 1，
 * 由调用方（`offscreen_canvas.dart`）在光栅化前给出「请拆分题目」的明确报错。 */
fun supersampleFactor(
    widthDots: Int,
    heightDots: Int,
    maxTextureSize: Int? = null,
): Int {
    if (widthDots <= 0 || heightDots <= 0) return 1
    val raw = sqrt(kSupersamplePixelBudget.toDouble() / (widthDots.toDouble() * heightDots.toDouble()))
    val byBudget = floorToInt(raw).coerceIn(1, kSupersampleMaxFactor)
    val tex = maxTextureSize ?: kFallbackMaxTextureSize
    val byTexture = min(tex / widthDots, tex / heightDots).coerceIn(1, kSupersampleMaxFactor)
    return min(byBudget, byTexture)
}

/** [supersampleFactor] 的向下取整，与 Dart `double.floor()` 对齐（含负无穷侧）。 */
private fun floorToInt(value: Double): Int {
    val floored = kotlin.math.floor(value)
    return if (floored < Int.MIN_VALUE) Int.MIN_VALUE else floored.toInt()
}

/** 盒式降采样：把 `factor × factor` 的像素块取算术平均。
 *
 * 输入输出都是逐行 RGBA；输出尺寸为 `ceil(srcW/factor) × ceil(srcH/factor)`，
 * 右边缘与下边缘不足一个块时按实际像素数取平均。**盒式是唯一可用的核**：
 * `FilterQuality.high`（Catmull-Rom）有振铃与过冲，会在笔画两侧造出假灰边；
 * 高斯核会把 1 点宽线的覆盖率从 1.0 压到 0.44，等于自废超采样。
 *
 * [factor] ≤ 1 时原样返回，不做拷贝。 */
fun boxDownsampleRgba(src: ByteArray, srcW: Int, srcH: Int, factor: Int): ByteArray {
    if (factor <= 1) return src
    val dstW = (srcW + factor - 1) / factor
    val dstH = (srcH + factor - 1) / factor
    val dst = ByteArray(dstW * dstH * 4)

    for (dy in 0 until dstH) {
        val y0 = dy * factor
        val y1 = min(y0 + factor, srcH)
        for (dx in 0 until dstW) {
            val x0 = dx * factor
            val x1 = min(x0 + factor, srcW)
            var r = 0
            var g = 0
            var b = 0
            var a = 0
            for (y in y0 until y1) {
                var i = (y * srcW + x0) * 4
                for (x in x0 until x1) {
                    r += src[i].toInt() and 0xFF
                    g += src[i + 1].toInt() and 0xFF
                    b += src[i + 2].toInt() and 0xFF
                    a += src[i + 3].toInt() and 0xFF
                    i += 4
                }
            }
            val n = (y1 - y0) * (x1 - x0)
            val o = (dy * dstW + dx) * 4
            dst[o] = ((r + n / 2) / n).toByte()
            dst[o + 1] = ((g + n / 2) / n).toByte()
            dst[o + 2] = ((b + n / 2) / n).toByte()
            dst[o + 3] = ((a + n / 2) / n).toByte()
        }
    }
    return dst
}

/** [RawCapture] 版的盒式降采样，尺寸按上面的取整规则收缩。 */
fun boxDownsample(src: RawCapture, factor: Int): RawCapture {
    if (factor <= 1) return src
    val w = (src.width + factor - 1) / factor
    val h = (src.height + factor - 1) / factor
    return RawCapture(boxDownsampleRgba(src.rgba, src.width, src.height, factor), w, h)
}
