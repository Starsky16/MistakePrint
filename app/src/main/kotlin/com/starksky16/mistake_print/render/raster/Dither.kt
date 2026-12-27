package com.starksky16.mistake_print.render.raster

/** Stucki 误差扩散抖动：把灰度图转成黑白点阵，逐行对齐 Dart 版 `dither.dart`。
 *
 * 照片直接按阈值二值化会丢掉层次；抖动把「每个像素该多黑」换成「周围多少个点
 * 该是黑的」，用疏密表达层次，这是热敏打印照片唯一可行的做法。
 *
 * 参数与官方 App 一致：Stucki 矩阵、除数 42、量化阈值 128，算术平均灰度
 * （与官方二值灰度路径一致，不用 BT.601）。
 */
object Dither {
    private val matrix = arrayOf(
        intArrayOf(0, 0, 0, 8, 4),
        intArrayOf(2, 4, 8, 4, 2),
        intArrayOf(1, 2, 4, 2, 1),
    )
    private const val divisor = 42
    private const val centerX = 2
    private const val threshold = 128

    /** [rgba] 为 w*h*4 的 RGBA 字节；返回逐行布尔点阵（true=黑）。 */
    fun stuckiDither(cap: RawCapture): List<BooleanArray> =
        stuckiDither(cap.rgba, cap.width, cap.height)

    fun stuckiDither(rgba: ByteArray, w: Int, h: Int): List<BooleanArray> {
        require(rgba.size == w * h * 4) { "Stucki 需要 RGBA 输入：期望 ${w * h * 4} 字节，实际 ${rgba.size}" }
        if (w <= 0 || h <= 0) return emptyList()

        // 用浮点缓冲累积误差：整数累积会把误差截断，暗部会出现条带。
        val buffer = Array(h) { y ->
            DoubleArray(w) { x ->
                val i = (y * w + x) * 4
                ((rgba[i].toInt() and 0xFF) + (rgba[i + 1].toInt() and 0xFF) + (rgba[i + 2].toInt() and 0xFF)) / 3.0
            }
        }
        val black = List(h) { BooleanArray(w) }

        for (y in 0 until h) {
            for (x in 0 until w) {
                val old = buffer[y][x]
                val isBlack = old < threshold
                black[y][x] = isBlack
                val error = old - (if (isBlack) 0.0 else 255.0)
                if (error == 0.0) continue
                for (dy in 0 until 3) {
                    val ny = y + dy
                    if (ny >= h) break
                    for (dx in 0 until 5) {
                        val weight = matrix[dy][dx]
                        if (weight == 0) continue
                        val nx = x + dx - centerX
                        if (nx < 0 || nx >= w) continue
                        buffer[ny][nx] += error * weight / divisor
                    }
                }
            }
        }
        return black
    }
}
