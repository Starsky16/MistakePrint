import 'dart:ui' as ui;

import 'package:flutter/material.dart';

import '../domain/token.dart';
import '../domain/tokenizer.dart';
import '../figures/figure_store.dart';
import '../figures/figure_view.dart';
import '../profiles/paper_profile.dart';
import 'layout/math_metrics.dart';
import 'math/flutter_math_renderer.dart';
import 'math/math_renderer.dart';
import 'text/text_styles.dart';

/// 纸张底色（打印目标永远是白纸黑字）。
const Color _paperWhite = Color(0xFFFFFFFF);

/// 版式调试测量回调：一次上报一个**公式片段**（整段公式或断行后的第 i 段）的渲染宽度。
///
/// 公式片段是唯一可能突破目标宽度的一类内容（正文由 `softWrap` 折行约束住），
/// 所以水平溢出的核心断言就落在它身上：`label` 说明是 `whole` 还是 `part i/N`，
/// `oversize` 标记整段是否走过超宽路径，`degraded` 标记走到了整体缩放的兜底。
typedef DocumentFormulaMeasure = void Function(
  String tex,
  String label,
  double widthDots,
  bool oversize,
  bool degraded,
);

/// 库入口（计划 §5.6）：题干文本 + 机型档案 → 一份宽度精确等于
/// `profile.printableDotsWidth` 的排版结果。
Widget renderDocument(
  String text,
  PaperProfile profile, {
  MathRenderer renderer = const FlutterMathRenderer(),
  Map<String, FigureEntry> figures = const <String, FigureEntry>{},
  Map<String, ui.Image> figureImages = const <String, ui.Image>{},
}) =>
    DocumentView(
      tokens: tokenize(text),
      profile: profile,
      renderer: renderer,
      figures: figures,
      figureImages: figureImages,
    );

/// 把分词结果按 [profile] 的约束排成固定点阵宽度的列。
///
/// 版式规则（计划 §5.5）：
/// - 一切尺寸以「点」为单位，宽度唯一真相是 `profile.printableDotsWidth`；
/// - 行内公式与文本按基线对齐（由 `WidgetSpan` 的 baseline 对齐保证）；
/// - 公式放不下时先按 TeX 规则断行（`texBreak`），断出的片段仍超宽才整体缩放并告警；
/// - 正文换行由文本引擎按 384 点宽自动折行，不人工切字。
///
/// 实现说明：公式宽度必须先量后断行，因此首帧对未知宽度的公式出零尺寸占位并挂上
/// [MathMetricsProbe]，帧末拿到宽度后重建一次。离屏出图时需至少 pump 两帧。
class DocumentView extends StatefulWidget {
  const DocumentView({
    super.key,
    required this.tokens,
    required this.profile,
    this.renderer = const FlutterMathRenderer(),
    this.figures = const <String, FigureEntry>{},
    this.figureImages = const <String, ui.Image>{},
    this.debugFormulaSink,
  });

  final List<Token> tokens;
  final PaperProfile profile;
  final MathRenderer renderer;

  /// 题图 id → 图形规格（怎么画）。
  ///
  /// 只描述「怎么画」，不含像素：函数图按当时的宽度现算，位图按已解码的
  /// [figureImages] 贴上去。两种图源在这层完全同构，正文里的 `[[figN]]` 不必
  /// 关心它是什么。
  final Map<String, FigureEntry> figures;

  /// 题图 id → 已解码的位图，只有位图图源需要。
  ///
  /// **必须是已解码的 `ui.Image`**：`Image.memory` 的解码是异步的，而离屏管线的
  /// 「排版 → 绘制 → toImage」全程同步不排帧，异步解码的图首帧只会画出空白占位
  /// （与 E6 的根号缺失同一类问题）。解码交给调用方在开拍之前完成。
  final Map<String, ui.Image> figureImages;

  /// 非空时每个渲染出的公式片段都会上报一次宽度；生产路径恒为 null。
  @visibleForTesting
  final DocumentFormulaMeasure? debugFormulaSink;

  @override
  State<DocumentView> createState() => _DocumentViewState();
}

class _DocumentViewState extends State<DocumentView> {
  /// 本视图内已量到的公式宽度。
  ///
  /// 键里含字号与风格，所以换档案后旧值依然有效，不需要失效清理。
  final MathMetrics _metrics = MathMetrics();

  /// 本帧需要探测的公式：缓存键 → 待测 widget。
  final Map<String, Widget> _pending = <String, Widget>{};

  @override
  Widget build(BuildContext context) {
    _pending.clear();
    final List<Widget> children = _buildBlocks();
    if (_pending.isNotEmpty) {
      children.add(
        MathMetricsProbe(
          keys: _pending.keys.toList(growable: false),
          items: _pending.values.toList(growable: false),
          onMeasured: _onMeasured,
        ),
      );
    }

    return SizedBox(
      width: widget.profile.printableDotsWidth.toDouble(),
      // 热敏纸是白底：出图必须自带白背景，否则离屏捕获拿到的是透明像素，
      // 二值化后整张图会变成全黑。
      child: ColoredBox(
        color: _paperWhite,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          mainAxisSize: MainAxisSize.min,
          children: children,
        ),
      ),
    );
  }

  void _onMeasured(Map<String, double> widths) {
    bool changed = false;
    widths.forEach((String key, double width) {
      if (_metrics.record(key, width)) changed = true;
    });
    if (changed && mounted) {
      setState(() {});
    }
  }

  // -------------------------------------------------------------------------
  // 分块：段落与块级公式
  // -------------------------------------------------------------------------

  List<Widget> _buildBlocks() {
    final List<Widget> blocks = <Widget>[];
    List<InlineSpan> paragraph = <InlineSpan>[];

    void flush() {
      if (paragraph.isEmpty) return;
      blocks.add(_paragraph(paragraph));
      paragraph = <InlineSpan>[];
    }

    for (final Token token in widget.tokens) {
      switch (token.kind) {
        case TokenKind.blockMath:
          flush();
          blocks.add(_paragraph(_mathSpans(token.value, display: true), align: TextAlign.center));
        case TokenKind.inlineMath:
          paragraph.addAll(_mathSpans(token.value, display: false));
        case TokenKind.figure:
          // 题图独立成块：与正文不共行，避免图被折行逻辑切开。
          flush();
          blocks.add(_figureBlock(token.value));
        case TokenKind.text:
          final List<String> lines = token.value.split('\n');
          for (int i = 0; i < lines.length; i++) {
            // 空行只起到分段作用，不额外占高度（段间距已由 gap 提供）。
            if (i > 0) flush();
            if (lines[i].isNotEmpty) {
              paragraph.add(_textSpan(lines[i]));
            }
          }
      }
    }
    flush();
    return _withGaps(blocks);
  }

  /// 题图块：按档案的显示宽居中，高由图源自己决定（函数图按值域，位图按纵横比）。
  ///
  /// 图块本身不关心图源类型：分发由 [buildFigureView] 按 `kind` 完成。函数图是
  /// **现画**的（换档案宽度会按新宽度重绘，203 dpi 下不会被拉伸糊掉）；位图是导入
  /// 时已抖动成纯黑白的像素，这里只做缩放。图缺失时画一个细边框占位（并留一条
  /// 告警），不让整题渲染失败；告警文案由调用方（输入页）另行汇总进提示条。
  Widget _figureBlock(String id) {
    final double width = _figureWidth();
    final FigureEntry? entry = widget.figures[id];
    if (entry == null) {
      debugPrint('[版式] 缺少题图 $id，已用占位框代替');
    }
    return Center(
      child: buildFigureView(
        id: id,
        entry: entry,
        width: width,
        rasterImage: widget.figureImages[id],
      ),
    );
  }

  /// 题图显示宽：先夹在档案的绝对区间内，再夹到版心宽度以内。
  ///
  /// 两道闸各管一件事：绝对区间挡住 0/负数与「填个十万」这类脏值（画不出图或把
  /// 出图撑爆），版心宽度保证图不会冲出纸面。上限取三者最小值，所以任何一份被
  /// 改坏的档案都不可能让图超出版心。
  double _figureWidth() {
    final int configured = widget.profile.figureDisplayWidthPx;
    final int maxWidth = widget.profile.printableDotsWidth;
    final int upper = maxWidth < kMaxFigureDisplayWidthPx
        ? maxWidth
        : kMaxFigureDisplayWidthPx;
    final int effective = configured
        .clamp(kMinFigureDisplayWidthPx, upper > 0 ? upper : maxWidth);
    return effective.toDouble();
  }

  /// 段间距：半个正文行高，取整以避免亚像素错位。
  List<Widget> _withGaps(List<Widget> blocks) {
    if (blocks.length < 2) return blocks;
    final double gap = (widget.profile.bodyFontPx * 0.5).roundToDouble();
    final List<Widget> result = <Widget>[];
    for (int i = 0; i < blocks.length; i++) {
      if (i > 0) result.add(SizedBox(height: gap));
      result.add(blocks[i]);
    }
    return result;
  }

  // -------------------------------------------------------------------------
  // 行内元素
  // -------------------------------------------------------------------------

  InlineSpan _textSpan(String text) => TextSpan(
        text: text,
        style: bodyStyle(
          widget.profile.bodyFontPx,
          height: widget.profile.lineHeight,
        ),
      );

  /// 公式 → 若干行内 span。
  List<InlineSpan> _mathSpans(String tex, {required bool display}) {
    final PaperProfile profile = widget.profile;
    final double fontSize = profile.mathFontPx;
    final double maxWidth = profile.printableDotsWidth.toDouble();

    final String wholeKey =
        mathMetricsKey(tex, fontSize: fontSize, display: display);
    final double? wholeWidth = _metrics.widthOf(wholeKey);
    final Widget whole = widget.renderer.render(
      tex,
      fontSize: fontSize,
      color: kInk,
      display: display,
    );

    if (wholeWidth == null) {
      _pending[wholeKey] = whole;
      return <InlineSpan>[_placeholder];
    }

    final bool needBreak = wholeWidth > maxWidth &&
        profile.oversizeStrategy == OversizeStrategy.lineBreak;
    if (!needBreak) {
      _reportFormula(
        tex,
        label: 'whole',
        width: wholeWidth,
        oversize: wholeWidth > maxWidth,
        degraded: wholeWidth > maxWidth,
      );
      return <InlineSpan>[
        _mathSpan(whole, measuredWidth: wholeWidth, maxWidth: maxWidth),
      ];
    }

    // 超宽：在公式单元之间/顶层关系符处断开，让文本引擎在片段之间自然折行。
    final MathBreakResult broken = widget.renderer.breakLine(
      tex,
      fontSize: fontSize,
      color: kInk,
      display: display,
    );
    debugPrint(
      '[版式] 公式超宽（${wholeWidth.toStringAsFixed(1)} > ${maxWidth.toInt()}），'
      '按 TeX 规则断为 ${broken.parts.length} 段：$tex',
    );

    final List<InlineSpan> spans = <InlineSpan>[];
    for (int i = 0; i < broken.parts.length; i++) {
      final Widget part = broken.parts[i];
      final String key = mathMetricsKey(
        tex,
        fontSize: fontSize,
        display: display,
        partIndex: i,
      );
      final double? width = _metrics.widthOf(key);
      if (width == null) {
        _pending[key] = part;
        spans.add(_placeholder);
        continue;
      }
      _reportFormula(
        tex,
        label: 'part ${i + 1}/${broken.parts.length}',
        width: width,
        oversize: true,
        degraded: width > maxWidth,
      );
      spans.add(_mathSpan(part, measuredWidth: width, maxWidth: maxWidth));
    }
    return spans;
  }

  /// 上报一个公式片段的渲染宽度（仅当 [DocumentView.debugFormulaSink] 非空）。
  void _reportFormula(
    String tex, {
    required String label,
    required double width,
    required bool oversize,
    required bool degraded,
  }) {
    final DocumentFormulaMeasure? sink = widget.debugFormulaSink;
    if (sink == null) return;
    sink(tex, label, width, oversize, degraded);
  }

  InlineSpan _mathSpan(
    Widget math, {
    required double measuredWidth,
    required double maxWidth,
  }) {
    if (measuredWidth > maxWidth) {
      // Q9 的兜底：断行也放不下时整体缩放，并明确告警（不做静默裁切）。
      debugPrint(
        '[版式] 公式片段仍超宽（${measuredWidth.toStringAsFixed(1)} > '
        '${maxWidth.toInt()}），已整体缩放，建议改写该题',
      );
      return WidgetSpan(
        alignment: PlaceholderAlignment.baseline,
        baseline: TextBaseline.alphabetic,
        child: SizedBox(
          width: maxWidth,
          // 用 FittedBox 而不是 Transform.scale：它会给公式无界宽度布局，
          // 公式按自然尺寸成形后再缩到 384 内，不会触发 RenderLine 溢出。
          child: FittedBox(
            fit: BoxFit.scaleDown,
            alignment: Alignment.centerLeft,
            child: math,
          ),
        ),
      );
    }
    return WidgetSpan(
      alignment: PlaceholderAlignment.baseline,
      baseline: TextBaseline.alphabetic,
      child: math,
    );
  }

  /// 宽度未测出时的零尺寸占位。
  InlineSpan get _placeholder => const WidgetSpan(
        alignment: PlaceholderAlignment.baseline,
        baseline: TextBaseline.alphabetic,
        child: SizedBox.shrink(),
      );

  Widget _paragraph(List<InlineSpan> spans, {TextAlign align = TextAlign.start}) =>
      Text.rich(
        TextSpan(children: spans),
        style: bodyStyle(
          widget.profile.bodyFontPx,
          height: widget.profile.lineHeight,
        ),
        strutStyle: StrutStyle(
          fontFamily: kBodyFont,
          fontSize: widget.profile.bodyFontPx,
          height: widget.profile.lineHeight,
        ),
        textAlign: align,
        // 版式必须可复现：不受系统字号缩放影响。
        textScaler: TextScaler.noScaling,
        softWrap: true,
      );
}
