package com.starksky16.mistake_print.profiles

import com.starksky16.mistake_print.render.raster.kStrictThreshold
import com.starksky16.mistake_print.render.raster.kStructureRunLength

/** 题图显示宽度的出厂默认值（打印点）：384 点版心的约 2/3。 */
const val kDefaultFigureDisplayWidthPx: Int = 260

/** 题图显示宽度的绝对下限（打印点）；挡住手改坏档。 */
const val kMinFigureDisplayWidthPx: Int = 64

/** 题图显示宽度的绝对上限（打印点）；覆盖 P2 版心的大部分，但不让图铺满整行。 */
const val kMaxFigureDisplayWidthPx: Int = 512

/** 超宽公式的处理策略（计划 §5.5 / Q9）。 */
enum class OversizeStrategy {
    /** 先用 TeX 规则断行，仍超宽才整体缩放。 */
    LINE_BREAK,

    /** 不尝试断行，直接整体缩放到点阵宽度以内。 */
    SCALE,
}

/**
 * 机型档案：宽度与阈值相关的**唯一真相**。
 *
 * 所有长度以「打印机点」为单位，不用 mm、不用逻辑像素。
 * 新增机型 = 新增档案，不改代码。
 */
data class PaperProfile(
    val id: String,
    val name: String,
    /** 打印机物理分辨率（喵喵机 P1 = 203）。 */
    val dpi: Int,
    /** 纸张标称宽度（mm）。 */
    val paperWidthMm: Double,
    /** 有效打印点阵宽度：版式与输出图的宽度都必须精确等于它。 */
    val printableDotsWidth: Int,
    /** 最小可读字号下限。默认 14，开发者模式可调。 */
    val minFontPx: Double,
    /** 正文 CJK 字号。 */
    val bodyFontPx: Double,
    /** 公式基准字号（不得低于 24，见计划 §5.3：小字号分数线会被二值化抹掉）。 */
    val mathFontPx: Double,
    /** 行高倍数。 */
    val lineHeight: Double,
    /** 二值化严格阈值。 */
    val threshold: Int,
    /** 是否启用水平长游程结构线保护，用于救回被抗锯齿抹掉的分数线（计划 §5.3）。 */
    val protectStructureLines: Boolean,
    /** 结构线保护的最小水平游程（点）。 */
    val structureRunLength: Int,
    /**
     * 是否做亚点笔画提升：把覆盖率不足一个点的窄灰带规则化成 1 点宽的实线
     * （计划 §5.4a，超采样之后细竖画只剩这一条救法）。
     */
    val promoteSubDotStrokes: Boolean,
    /**
     * 是否做 min-max 灰度归一：二值化前把亮度线性拉伸到 [0,248]（计划 §2 A1，
     * 对齐官方 `ImgNormalizeMaxMin`）。默认关，真机对比后定去留。
     */
    val enhanceMinMax: Boolean,
    /**
     * 是否做亮区 CLAHE：二值化前对亮部占比过半的图做限制对比度自适应直方图均衡
     * （计划 §2 A1，对齐官方 `PrinterImgBinV2` 亮区分支）。默认关，真机对比后定去留。
     */
    val enhanceClahe: Boolean,
    /** 结构线最小线宽（点）。 */
    val minLineWidthPx: Int,
    /** 是否在 PNG 里写 pHYs 块。 */
    val writePhys: Boolean,
    val oversizeStrategy: OversizeStrategy,
    /** 选项排布列数（首期恒为 1，含公式时必然单列）。 */
    val columns: Int,
    /** 历史字段：校准向导已移除，保留仅为兼容旧档案，不再有写入路径。 */
    val isCalibrated: Boolean,
    /** 题图显示宽度（打印点）。图在版式里独立成块，宽度不得超 printableDotsWidth。 */
    val figureDisplayWidthPx: Int = kDefaultFigureDisplayWidthPx,
) {
    /** 逐字段派生一份新档案（设置页写回与档位展开都靠它落地）。 */
    fun copyWith(
        id: String? = null,
        name: String? = null,
        dpi: Int? = null,
        paperWidthMm: Double? = null,
        printableDotsWidth: Int? = null,
        minFontPx: Double? = null,
        bodyFontPx: Double? = null,
        mathFontPx: Double? = null,
        lineHeight: Double? = null,
        threshold: Int? = null,
        protectStructureLines: Boolean? = null,
        structureRunLength: Int? = null,
        promoteSubDotStrokes: Boolean? = null,
        enhanceMinMax: Boolean? = null,
        enhanceClahe: Boolean? = null,
        minLineWidthPx: Int? = null,
        writePhys: Boolean? = null,
        oversizeStrategy: OversizeStrategy? = null,
        columns: Int? = null,
        isCalibrated: Boolean? = null,
        figureDisplayWidthPx: Int? = null,
    ): PaperProfile = PaperProfile(
        id = id ?: this.id,
        name = name ?: this.name,
        dpi = dpi ?: this.dpi,
        paperWidthMm = paperWidthMm ?: this.paperWidthMm,
        printableDotsWidth = printableDotsWidth ?: this.printableDotsWidth,
        minFontPx = minFontPx ?: this.minFontPx,
        bodyFontPx = bodyFontPx ?: this.bodyFontPx,
        mathFontPx = mathFontPx ?: this.mathFontPx,
        lineHeight = lineHeight ?: this.lineHeight,
        threshold = threshold ?: this.threshold,
        protectStructureLines = protectStructureLines ?: this.protectStructureLines,
        structureRunLength = structureRunLength ?: this.structureRunLength,
        promoteSubDotStrokes = promoteSubDotStrokes ?: this.promoteSubDotStrokes,
        enhanceMinMax = enhanceMinMax ?: this.enhanceMinMax,
        enhanceClahe = enhanceClahe ?: this.enhanceClahe,
        minLineWidthPx = minLineWidthPx ?: this.minLineWidthPx,
        writePhys = writePhys ?: this.writePhys,
        oversizeStrategy = oversizeStrategy ?: this.oversizeStrategy,
        columns = columns ?: this.columns,
        isCalibrated = isCalibrated ?: this.isCalibrated,
        figureDisplayWidthPx = figureDisplayWidthPx ?: this.figureDisplayWidthPx,
    )
}

/**
 * 喵喵机 P1 的出厂默认档案。
 *
 * 二值化相关的四项（`threshold` / `protectStructureLines` / `structureRunLength` /
 * `promoteSubDotStrokes`）取自「标准」档，依据是 **v0.1.0 实机结论**与 T1 离线量测；
 * 字号两项（`minFontPx` / `bodyFontPx`）依据 **v0.1.1 实机结论**（2026-09-27）：
 * 最小可读字号 14、正文 18。
 */
val kPaperangP1Default = PaperProfile(
    id = "paperang-p1",
    name = "喵喵机 P1（出厂默认）",
    dpi = 203,
    paperWidthMm = 57.0,
    printableDotsWidth = 384,
    minFontPx = 14.0,
    bodyFontPx = 18.0,
    mathFontPx = 24.0,
    lineHeight = 1.3,
    threshold = kStrictThreshold,
    protectStructureLines = true,
    structureRunLength = kStructureRunLength,
    promoteSubDotStrokes = true,
    enhanceMinMax = false,
    enhanceClahe = false,
    minLineWidthPx = 1,
    writePhys = true,
    oversizeStrategy = OversizeStrategy.LINE_BREAK,
    columns = 1,
    isCalibrated = false,
)

/**
 * 喵喵机 P2 的出厂默认档案。
 *
 * 硬事实（paperang-p2-lib，证据级「极高」）：57mm 纸、300 dpi、576 点。
 * 字号等长度默认值按 300/203 比例从 P1 出厂预设推导后取整：
 * 最小可读 14→21、正文 18→27、公式 24→35。
 * ⭐ `threshold` 与 `structureRunLength` **不**按比例缩放：前者是亮度域判决门限
 * 与 dpi 无关；后者受「细线档位表是唯一真相」约束（见 `Presets.kt` 的
 * `kThinLinePresetTable` 注释），偏离表值会让细线增强档位对 P2 失效。
 * 未经实机验证，待 P2 用户反馈后修订。
 */
val kPaperangP2Default = PaperProfile(
    id = "paperang-p2",
    name = "喵喵机 P2（出厂默认）",
    dpi = 300,
    paperWidthMm = 57.0,
    printableDotsWidth = 576,
    minFontPx = 21.0,
    bodyFontPx = 27.0,
    mathFontPx = 35.0,
    lineHeight = 1.3,
    threshold = kStrictThreshold,
    protectStructureLines = true,
    structureRunLength = kStructureRunLength,
    promoteSubDotStrokes = true,
    enhanceMinMax = false,
    enhanceClahe = false,
    minLineWidthPx = 1,
    writePhys = true,
    oversizeStrategy = OversizeStrategy.LINE_BREAK,
    columns = 1,
    isCalibrated = false,
)

/**
 * 喵喵机 P2S：与 P2 同硬件（57mm 纸、300 dpi、576 点），数值字段单源复用 P2，
 * 仅 id 与名称独立——机型下拉的选中态靠 id 持久化恢复，两代机型各自记住选择。
 */
val kPaperangP2SDefault = kPaperangP2Default.copyWith(
    id = "paperang-p2s",
    name = "喵喵机 P2S（出厂默认）",
)

/** 内置机型预设（设置页「机型」下拉的唯一来源，顺序即界面顺序）。 */
val kBuiltInProfiles: List<PaperProfile> = listOf(
    kPaperangP1Default,
    kPaperangP2Default,
    kPaperangP2SDefault,
)

/** 按机型 id 查内置预设；不属于任何内置机型（开发者改档、第二期自定义机型）返回 null，由调用方决定回落展示。 */
fun builtInProfileById(id: String): PaperProfile? {
    for (profile in kBuiltInProfiles) {
        if (profile.id == id) return profile
    }
    return null
}
