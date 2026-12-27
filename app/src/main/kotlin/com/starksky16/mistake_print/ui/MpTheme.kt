package com.starksky16.mistake_print.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.*

/** 对齐 Flutter 版 `ColorScheme.fromSeed(seedColor: Color(0xFF2E6B4F))` 的配色。
 *
 * Compose 1.5.0 尚未提供 `lightColorSchemeFromSeed`，只设 primary 会让
 * secondary/tertiary/primaryContainer 等角色落回 M3 默认紫色，出现绿紫混用。
 * 这里用同一个种子色派生整套绿色系（HCT 色调 ≈ 156°，与 Flutter 的 fromSeed 同色相），
 * 保证所有角色都来自同一色相，不再混入默认紫。
 */
private val SeedGreen = Color(0xFF2E6B4F)

/** HSL 调整色相/饱和度/亮度，用于从种子色派生同色系角色。 */
private fun hslColor(hue: Float, sat: Float, light: Float): Color {
    val c = (1f - abs(2f * light - 1f)) * sat
    val x = c * (1f - abs((hue / 60f) % 2f - 1f))
    val m = light - c / 2f
    val (r, g, b) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return Color(
        ((r + m) * 255).roundToInt().coerceIn(0, 255),
        ((g + m) * 255).roundToInt().coerceIn(0, 255),
        ((b + m) * 255).roundToInt().coerceIn(0, 255),
    )
}

/** 种子色 0xFF2E6B4F 的 HSL 色相约 156°，从种子色计算而非硬编码。 */
private val kSeedHue: Float = run {
    val r = (SeedGreen.red * 255).roundToInt() / 255f
    val g = (SeedGreen.green * 255).roundToInt() / 255f
    val b = (SeedGreen.blue * 255).roundToInt() / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val d = max - min
    when (max) {
        r -> ((g - b) / d) % 6f * 60f
        g -> ((b - r) / d + 2f) * 60f
        else -> ((r - g) / d + 4f) * 60f
    }.let { if (it < 0) it + 360f else it }
}

val MpLightColorScheme: ColorScheme = lightColorScheme(
    primary = SeedGreen,
    onPrimary = Color.White,
    primaryContainer = hslColor(kSeedHue, 0.34f, 0.86f),
    onPrimaryContainer = hslColor(kSeedHue, 0.60f, 0.16f),
    secondary = hslColor(kSeedHue, 0.22f, 0.40f),
    onSecondary = Color.White,
    secondaryContainer = hslColor(kSeedHue, 0.24f, 0.89f),
    onSecondaryContainer = hslColor(kSeedHue, 0.40f, 0.20f),
    tertiary = hslColor(170f, 0.28f, 0.38f),
    onTertiary = Color.White,
    tertiaryContainer = hslColor(170f, 0.28f, 0.88f),
    onTertiaryContainer = hslColor(170f, 0.45f, 0.18f),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = hslColor(kSeedHue, 0.12f, 0.98f),
    onBackground = hslColor(kSeedHue, 0.16f, 0.14f),
    surface = hslColor(kSeedHue, 0.12f, 0.98f),
    onSurface = hslColor(kSeedHue, 0.16f, 0.14f),
    surfaceVariant = hslColor(kSeedHue, 0.14f, 0.92f),
    onSurfaceVariant = hslColor(kSeedHue, 0.14f, 0.34f),
    outline = hslColor(kSeedHue, 0.12f, 0.52f),
    outlineVariant = hslColor(kSeedHue, 0.12f, 0.80f),
    scrim = Color.Black,
    inverseSurface = hslColor(kSeedHue, 0.14f, 0.20f),
    inverseOnSurface = hslColor(kSeedHue, 0.10f, 0.94f),
    inversePrimary = hslColor(kSeedHue, 0.40f, 0.72f),
    surfaceDim = hslColor(kSeedHue, 0.12f, 0.89f),
    surfaceBright = hslColor(kSeedHue, 0.12f, 0.98f),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = hslColor(kSeedHue, 0.12f, 0.96f),
    surfaceContainer = hslColor(kSeedHue, 0.12f, 0.94f),
    surfaceContainerHigh = hslColor(kSeedHue, 0.12f, 0.91f),
    surfaceContainerHighest = hslColor(kSeedHue, 0.12f, 0.88f),
)

/** 供调试核对用：返回种子色 ARGB。 */
internal val MpSeedArgb: Int get() = SeedGreen.toArgb()
