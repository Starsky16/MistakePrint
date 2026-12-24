package com.starksky16.mistake_print.render.raster

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** 增强算子的目标拉伸上界：官方 `ImgNormalizeMaxMin(img, 0, 0xF8)` 把灰度拉进
 * [0, 248]（逆向报告 §5 `PrinterImgBinV3`、§8 可复现参数表）。
 *
 * 故意不拉到 255：留出 7 级余量，避免最亮处与白纸背景（纯白 255）贴死导致
 * 阈值判决把背景误判进笔画。 */
const val kNormalizeWhite = 0xF8

/** 亮区判定阈值：`luminance >= kBrightLevel`（灰度 223）视为「亮部」。
 *
 * 官方 `PrinterImgBinV2` 的亮区分支按直方图 bin 0xdf..0xff 统计亮部占比
 * （逆向报告 §5），此处用等价的亮度阈值表述。 */
const val kBrightLevel = 0xDF

/** 亮区 CLAHE 的触发占比：亮部像素超过全图 50% 才启用（官方 V2 分支判据）。 */
const val kClaheBrightRatio = 0.5

/** 亮区 CLAHE 的对比度限制（官方 `ImgCLAHE(4.0)`，逆向报告 §5/§8）。 */
const val kClaheClipLimit = 4.0

/** CLAHE 的分块数（每边）。官方 native 实现未在报告中给出分块参数，这里取
 * 8×8 的标准分块——足够局部，又不至于在 384 点宽的图上切得过碎。 */
const val kClaheTilesPerAxis = 8

/** 增强算子总入口：按需在 [luminance] 上依次施加 min-max 归一与亮区 CLAHE。
 *
 * [luminance] 逐行排列，长度必须等于 `width * height`（[luminanceOf] 的产物）。
 * 两个开关都关时原样返回入参（引用不变），保证「全关 = 逐字节不变」。
 * 两项都作用于二值化**之前**的灰度、可叠加，参数事实对齐官方 V2/V3 两条增强路径
 * （计划 §2 A1 的重定位：只为我方自家出图质量服务，与官方 native T 无因果）。 */
fun enhanceLuminance(
    luminance: ByteArray,
    width: Int,
    height: Int,
    normalizeMinMax: Boolean = false,
    brightClahe: Boolean = false,
): ByteArray {
    if (!normalizeMinMax && !brightClahe) return luminance
    var out = luminance
    if (normalizeMinMax) {
        out = normalizeMinMax(out)
    }
    if (brightClahe) {
        out = brightRegionClahe(out, width, height)
    }
    return out
}

/** min-max 归一：把 [luminance] 线性拉伸到 [0, [kNormalizeWhite]]。
 *
 * 对应官方 `ImgNormalizeMaxMin(img, 0, 0xF8)`。常量图（`max == min`，无对比度可
 * 拉）原样返回，避免除零；逐像素四舍五入。 */
private fun normalizeMinMax(luminance: ByteArray): ByteArray {
    var min = 255
    var max = 0
    for (i in luminance.indices) {
        val v = luminance[i].toInt() and 0xFF
        if (v < min) min = v
        if (v > max) max = v
    }
    if (max == min) return luminance

    val out = ByteArray(luminance.size)
    val span = max - min
    for (i in luminance.indices) {
        val v = luminance[i].toInt() and 0xFF
        out[i] = (((v - min) * kNormalizeWhite + span / 2) / span).toByte()
    }
    return out
}

/** 亮区 CLAHE：仅当亮部（`>= kBrightLevel`）占比超过 [kClaheBrightRatio] 时才做
 * 限制对比度自适应直方图均衡，否则原样返回。
 *
 * 对齐官方 `PrinterImgBinV2` 的亮区分支判据（逆向报告 §5）。CLAHE 本身是标准的
 * 分块均衡 + 双线性插值 + 直方图裁剪（超过 [kClaheClipLimit] 的桶被削平后均摊），
 * 参数事实来自逆向报告，实现为纯 Kotlin 自研，不搬运任何参考实现代码（计划 §12 R1）。 */
private fun brightRegionClahe(luminance: ByteArray, width: Int, height: Int): ByteArray {
    var bright = 0
    for (i in luminance.indices) {
        if ((luminance[i].toInt() and 0xFF) >= kBrightLevel) bright++
    }
    if (luminance.isEmpty() || bright.toDouble() / luminance.size <= kClaheBrightRatio) {
        return luminance
    }
    return clahe(luminance, width, height)
}

/** 标准 CLAHE：把图切成 `kClaheTilesPerAxis × kClaheTilesPerAxis` 块，逐块建直方图、
 * 裁剪并累积成灰度映射曲线，块间用双线性插值取值。 */
private fun clahe(luminance: ByteArray, width: Int, height: Int): ByteArray {
    val cols = kClaheTilesPerAxis
    val rows = kClaheTilesPerAxis

    // 每块像素数（整除边界，余数归入最后一块），裁剪阈值 = clip × 平均桶高。
    val maps = mutableListOf<IntArray>()
    for (ty in 0 until rows) {
        val y0 = height * ty / rows
        val y1 = height * (ty + 1) / rows
        for (tx in 0 until cols) {
            val x0 = width * tx / cols
            val x1 = width * (tx + 1) / cols
            maps.add(tileMap(luminance, width, x0, y0, x1, y1))
        }
    }

    val out = ByteArray(luminance.size)
    for (y in 0 until height) {
        for (x in 0 until width) {
            out[y * width + x] = sampleGrid(
                maps,
                cols,
                rows,
                x,
                y,
                width,
                height,
                luminance[y * width + x].toInt() and 0xFF,
            ).toByte()
        }
    }
    return out
}

/** 单块的直方图均衡映射表：裁剪 → 均摊超额 → 累加成 256 项 LUT。
 *
 * 空块返回恒等映射（`lut[i] == i`）。 */
private fun tileMap(
    luminance: ByteArray,
    width: Int,
    x0: Int,
    y0: Int,
    x1: Int,
    y1: Int,
): IntArray {
    val lut = IntArray(256)
    val count = (x1 - x0) * (y1 - y0)
    if (count == 0) {
        for (i in 0 until 256) {
            lut[i] = i
        }
        return lut
    }

    val hist = IntArray(256)
    for (y in y0 until y1) {
        val rowBase = y * width
        for (x in x0 until x1) {
            hist[luminance[rowBase + x].toInt() and 0xFF]++
        }
    }

    // Dart 的 num.round() 对 .5 向正无穷取整，与 Kotlin 的 floor(x + 0.5) 等价。
    val limit = floor(kClaheClipLimit * count / 256.0 + 0.5).toInt()
    var excess = 0
    for (i in 0 until 256) {
        if (hist[i] > limit) {
            excess += hist[i] - limit
            hist[i] = limit
        }
    }
    val give = excess / 256
    val remainder = excess % 256
    for (i in 0 until 256) {
        hist[i] += give + if (i < remainder) 1 else 0
    }

    var cum = 0
    for (i in 0 until 256) {
        cum += hist[i]
        lut[i] = min(255, max(0, floor(cum * 255.0 / count + 0.5).toInt()))
    }
    return lut
}

/** 在块网格间做双线性插值取值：横纵坐标先落到「块中心」构成的网格上，
 * 四个邻块的映射曲线各在像素灰度 [value] 处求值后线性混合。 */
private fun sampleGrid(
    maps: List<IntArray>,
    cols: Int,
    rows: Int,
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    value: Int,
): Int {
    // 块中心的归一化坐标（以块为单位的连续索引），落在 [0, cols-1]。
    val gx = (x + 0.5) * cols / width - 0.5
    val gy = (y + 0.5) * rows / height - 0.5

    val bx = floor(gx).toInt()
    val by = floor(gy).toInt()
    val tx = gx - bx
    val ty = gy - by
    val x0 = bx.coerceIn(0, cols - 1)
    val y0 = by.coerceIn(0, rows - 1)
    val x1 = (bx + 1).coerceIn(0, cols - 1)
    val y1 = (by + 1).coerceIn(0, rows - 1)

    val v = maps[y0 * cols + x0][value]
    val vx = maps[y0 * cols + x1][value]
    val vy = maps[y1 * cols + x0][value]
    val vxy = maps[y1 * cols + x1][value]

    val top = v + (vx - v) * tx
    val bottom = vy + (vxy - vy) * tx
    return min(255, max(0, floor(top + (bottom - top) * ty + 0.5).toInt()))
}
