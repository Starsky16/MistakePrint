import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/material.dart';

import 'figure_spec.dart';
import 'figure_store.dart';
import '../render/text/text_styles.dart';
import 'function_plot.dart';

/// 图块统一入口：按规格类型分发到具体画法。
///
/// **这是解耦的落点**：正文里的 `[[figN]]` 只交出 id，这里根据 `kind` 决定怎么画。
/// 加一种新图源只需要在 [FigureSpec] 加子类、在这里加分支，`switch` 对 sealed
/// 类型是穷尽的，漏实现会被分析器直接拦下。
///
/// 缺图（id 不存在、或旧格式还原不出来）时画一个细边框占位，不让整次出图失败。
Widget buildFigureView({
  required String id,
  required FigureEntry? entry,
  required double width,
  ui.Image? rasterImage,
}) {
  final FigureEntry? found = entry;
  if (found == null) return figurePlaceholder(width);
  return switch (found.spec) {
    FunctionSpec(:final figure) => FunctionPlotView(
      figure: figure,
      width: width,
    ),
    final RasterSpec spec => RasterFigureView(
      // 这里拿到 null 说明像素文件没了：仍画占位，而不是留一块空白。
      image: rasterImage,
      width: width,
      aspectRatio: spec.width > 0 && spec.height > 0
          ? spec.height / spec.width
          : 0.25,
    ),
  };
}

/// 缺图时占位：细边框矩形，高度取宽度的一小部分，不挤占正文。
Widget figurePlaceholder(double width) => FigurePlaceholder(width: width);

/// 缺图占位框（单独成类，方便测试按类型断言）。
class FigurePlaceholder extends StatelessWidget {
  const FigurePlaceholder({super.key, required this.width});

  final double width;

  @override
  Widget build(BuildContext context) => SizedBox(
    width: width,
    height: width * 0.25,
    child: DecoratedBox(
      decoration: BoxDecoration(
        border: Border.all(color: kInk, width: kFigurePlotStyle.axisWidth),
      ),
    ),
  );
}

/// 位图图块：把已解码的黑白图按目标宽等比画出来。
///
/// 像素在导入时就已经抖动成纯黑白，这里只做缩放。缩放用最近邻
/// （[FilterQuality.none]）：双线性插值会在黑白交界处造出灰边，虽然末端二值化能
/// 把灰边切掉，但切的位置不稳定，细笔画会时粗时细甚至断掉。
class RasterFigureView extends StatelessWidget {
  const RasterFigureView({
    super.key,
    required this.image,
    required this.width,
    required this.aspectRatio,
  });

  /// 已解码的图；null 表示像素缺失。
  final ui.Image? image;

  /// 显示宽（打印点）。
  final double width;

  /// 高 / 宽。
  final double aspectRatio;

  @override
  Widget build(BuildContext context) {
    final ui.Image? img = image;
    if (img == null) return figurePlaceholder(width);
    final double height = clampFigureHeight(
      width: width,
      rawHeight: width * aspectRatio,
    );
    return SizedBox(
      width: width,
      height: height,
      child: RawImage(
        image: img,
        width: width,
        height: height,
        fit: BoxFit.contain,
        filterQuality: FilterQuality.none,
      ),
    );
  }
}

/// 图块高度：按原始纵横比算，再夹进可读区间。
///
/// 区间同时受「相对宽度的倍数」与「绝对点数」两道约束（取交集），规则与函数图
/// 共用，避免两种图源各定一套、拼在一页上高低不齐。
double clampFigureHeight({required double width, required double rawHeight}) {
  final double minHeight = math.max(
    width * kFigureMinHeightRatio,
    kFigureMinHeightDots,
  );
  final double maxHeight = math.min(
    width * kFigureMaxHeightRatio,
    kFigureMaxHeightDots,
  );
  // 极端宽度下（例如宽度被压到很小）下限可能反超上限，此时以绝对下限为准，
  // 保证图永远画得出来、且不小于可辨认的最小高度。
  if (minHeight >= maxHeight) return minHeight;
  return rawHeight.clamp(minHeight, maxHeight);
}
