package com.starksky16.mistake_print.profiles

import org.json.JSONObject

/** Profile JSON 的格式版本。
 *
 * 这是一份落在用户手机上的持久化数据，版本号必须显式写进文件，否则以后加字段
 * 就没法区分「老版本缺字段」与「内容被改坏」。不匹配时一律当作不可用，
 * 由调用方回落到默认档案。
 */
const val kProfileFormatVersion = 1

/** 档案 → JSON 文本。 */
fun encodeProfileJson(profile: PaperProfile): String {
    val obj = JSONObject()
    obj.put("version", kProfileFormatVersion)
    obj.put("id", profile.id)
    obj.put("name", profile.name)
    obj.put("dpi", profile.dpi)
    obj.put("paperWidthMm", profile.paperWidthMm)
    obj.put("printableDotsWidth", profile.printableDotsWidth)
    obj.put("minFontPx", profile.minFontPx)
    obj.put("bodyFontPx", profile.bodyFontPx)
    obj.put("mathFontPx", profile.mathFontPx)
    obj.put("lineHeight", profile.lineHeight)
    obj.put("threshold", profile.threshold)
    obj.put("protectStructureLines", profile.protectStructureLines)
    obj.put("structureRunLength", profile.structureRunLength)
    obj.put("promoteSubDotStrokes", profile.promoteSubDotStrokes)
    obj.put("enhanceMinMax", profile.enhanceMinMax)
    obj.put("enhanceClahe", profile.enhanceClahe)
    obj.put("minLineWidthPx", profile.minLineWidthPx)
    obj.put("writePhys", profile.writePhys)
    obj.put("oversizeStrategy", strategyName(profile.oversizeStrategy))
    obj.put("columns", profile.columns)
    obj.put("isCalibrated", profile.isCalibrated)
    obj.put("figureDisplayWidthPx", profile.figureDisplayWidthPx)
    return obj.toString()
}

/** Dart `OversizeStrategy.name` 的驼峰字符串，键名与旧版 profile.json 逐字一致。 */
private fun strategyName(strategy: OversizeStrategy): String = when (strategy) {
    OversizeStrategy.LINE_BREAK -> "lineBreak"
    OversizeStrategy.SCALE -> "scale"
}

/** JSON 文本 → 档案；内容不可用时返回 null，**任何情况下都不抛**。
 *
 * 存档来自用户手机，可能被截断、被手工改过、或是别的版本写的，所以这里对
 * 「字段缺失 / 类型不对 / 枚举名不认识」一律取默认档案的值，只有三种情况算整份
 * 不可用：不是 JSON、不是对象、版本号不是 [kProfileFormatVersion]。
 */
fun decodeProfileJson(source: String): PaperProfile? {
    val raw: JSONObject
    try {
        // JSONObject 只接受对象文本，而且会把 "null" 解析成 JSONObject.NULL，
        // Dart 的 jsonDecode('null') 是 null、非对象也不是对象档案。
        val trimmed = source.trim()
        if (trimmed == "null" || !trimmed.startsWith("{")) return null
        raw = JSONObject(source)
    } catch (_: Exception) {
        return null
    }
    // JSONObject(String) 只接受对象，因此这里必然是对象；版本号判断按 Dart 的 `==` 语义。
    val rawVersion = rawField(raw, "version")
    if (rawVersion !is Number || rawVersion.toLong() != kProfileFormatVersion.toLong() ||
        rawVersion.toDouble() != kProfileFormatVersion.toDouble()
    ) {
        return null
    }

    val fallback = kPaperangP1Default
    return PaperProfile(
        id = stringField(raw, "id", fallback.id),
        name = stringField(raw, "name", fallback.name),
        dpi = intField(raw, "dpi", fallback.dpi),
        paperWidthMm = doubleField(raw, "paperWidthMm", fallback.paperWidthMm),
        printableDotsWidth = intField(raw, "printableDotsWidth", fallback.printableDotsWidth),
        minFontPx = doubleField(raw, "minFontPx", fallback.minFontPx),
        bodyFontPx = doubleField(raw, "bodyFontPx", fallback.bodyFontPx),
        mathFontPx = doubleField(raw, "mathFontPx", fallback.mathFontPx),
        lineHeight = doubleField(raw, "lineHeight", fallback.lineHeight),
        threshold = intField(raw, "threshold", fallback.threshold),
        protectStructureLines = boolField(raw, "protectStructureLines", fallback.protectStructureLines),
        structureRunLength = intField(raw, "structureRunLength", fallback.structureRunLength),
        promoteSubDotStrokes = boolField(raw, "promoteSubDotStrokes", fallback.promoteSubDotStrokes),
        enhanceMinMax = boolField(raw, "enhanceMinMax", fallback.enhanceMinMax),
        enhanceClahe = boolField(raw, "enhanceClahe", fallback.enhanceClahe),
        minLineWidthPx = intField(raw, "minLineWidthPx", fallback.minLineWidthPx),
        writePhys = boolField(raw, "writePhys", fallback.writePhys),
        oversizeStrategy = oversizeStrategyField(raw, "oversizeStrategy", fallback),
        columns = intField(raw, "columns", fallback.columns),
        isCalibrated = boolField(raw, "isCalibrated", fallback.isCalibrated),
        figureDisplayWidthPx = intField(raw, "figureDisplayWidthPx", fallback.figureDisplayWidthPx)
            .coerceIn(kMinFigureDisplayWidthPx, kMaxFigureDisplayWidthPx),
    )
}

/** 取出 JSONObject 的原始值；JSONObject.NULL 视作缺失（对应 Dart 的 null）。 */
private fun rawField(obj: JSONObject, key: String): Any? {
    val value = obj.opt(key) ?: return null
    return if (value === JSONObject.NULL) null else value
}

private fun stringField(obj: JSONObject, key: String, fallback: String): String =
    rawField(obj, key) as? String ?: fallback

/** 兼容 JSON 里把整数写成浮点（`128.0`）的情况。 */
private fun intField(obj: JSONObject, key: String, fallback: Int): Int {
    val value = rawField(obj, key)
    return if (value is Number) value.toInt() else fallback
}

private fun doubleField(obj: JSONObject, key: String, fallback: Double): Double {
    val value = rawField(obj, key)
    return if (value is Number) value.toDouble() else fallback
}

private fun boolField(obj: JSONObject, key: String, fallback: Boolean): Boolean =
    rawField(obj, key) as? Boolean ?: fallback

private fun oversizeStrategyField(
    obj: JSONObject,
    key: String,
    fallback: PaperProfile,
): OversizeStrategy {
    val value = rawField(obj, key)
    for (strategy in OversizeStrategy.entries) {
        if (strategyName(strategy) == value) return strategy
    }
    return fallback.oversizeStrategy
}
