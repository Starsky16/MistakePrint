/// 函数图的 Dart 绘制：坐标轴、刻度、标签、曲线（纯 Flutter，无 WebView）。
///
/// 之所以自己画而不是继续用 JSXGraph：出图要在 `flutter test` 里就能看到结果，
/// WebView 跑不了单测，每改一次都得装 APK 上真机看，迭代成本太高。
///
/// 绘制坐标系约定：所有尺寸以「打印点」为单位，1 单位 = 1 像素，与离屏管线的
/// `RawCapture` 对齐（`toImage(pixelRatio: S)` 后再降采样回点阵）。
library;

import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';

import '../render/text/text_styles.dart';
import 'expression.dart';
import 'function_spec.dart';

/// 题图的绘制参数。
class FigurePlotStyle {
  const FigurePlotStyle({
    this.axisWidth = 1,
    this.curveWidth = 2,
    this.tickLength = 4,
    this.labelFontSize = 11,
    this.arrowSize = 5,
    this.margin = 6,
  });

  /// 坐标轴与刻度的线宽（点）。
  final double axisWidth;

  /// 曲线线宽（点）。
  final double curveWidth;

  /// 刻度短线长度（点）。
  final double tickLength;

  /// 刻度数字字号（点）。
  final double labelFontSize;

  /// 坐标轴箭头长度（点）。
  final double arrowSize;

  /// 图内四周留白，给箭头与刻度数字腾地方。
  final double margin;
}

/// 题图的默认绘制参数。
const FigurePlotStyle kFigurePlotStyle = FigurePlotStyle();

/// 把一张函数图排成 widget：给定宽度，按值域比例算出高度。
///
/// [figure] 为空时返回占位框（调用方另有告警文案），不让整题渲染失败。
class FunctionPlotView extends StatelessWidget {
  const FunctionPlotView({
    super.key,
    required this.figure,
    required this.width,
    this.style = kFigurePlotStyle,
  });

  final FunctionFigure? figure;

  /// 显示宽（打印点）。
  final double width;

  final FigurePlotStyle style;

  @override
  Widget build(BuildContext context) {
    final FunctionFigure? fig = figure;
    if (fig == null) {
      return SizedBox(
        width: width,
        height: width * 0.25,
        child: DecoratedBox(
          decoration: BoxDecoration(
            border: Border.all(color: kInk, width: style.axisWidth),
          ),
        ),
      );
    }
    final double height = plotHeight(fig, width);
    // ⚠️ `CustomPaint` 的 `size` 默认是 `Size.zero`，**不会**自动填满父级：
    // 不显式给 size 时 painter 拿到的是一块错误尺寸的画布（实测拿到过整屏
    // 800×600），于是坐标换算全错、笔画画到图块外面，真机上表现为整行全黑的
    // 大块，黑点率从 2.5% 涨到 23.66%。
    return SizedBox(
      width: width,
      height: height,
      child: CustomPaint(
        size: Size(width, height),
        painter: FunctionPlotPainter(figure: fig, style: style),
        isComplex: false,
      ),
    );
  }
}

/// 题图高度的下限（相对显示宽的倍数）。
///
/// 太扁的图（如 `y∈[-0.05,0.05]` 配 `x∈[-6,6]`）会被压成一条几点的横条，
/// 曲线与刻度全挤在一起，读不出形状。
const double kFigureMinHeightRatio = 0.35;

/// 题图高度的上限（相对显示宽的倍数）。
///
/// 太瘦的图（如 `x∈[-0.1,0.1]` 配 `y∈[-6,6]`）会变成一根竖条，一屏放不下还
/// 挤掉正文。2.0 意味着图最高是宽度的两倍，再极端就按上限截断。
const double kFigureMaxHeightRatio = 2.0;

/// 题图高度相对显示宽的**绝对**可接受区间（打印点）。
///
/// 与上面的倍数限制是两道独立的闸：倍数管「形状别太怪」，绝对值管「别小到看不清、
/// 别大到一屏塞不下」。32 点约 4mm，低于此曲线与刻度糊成一团；420 点约 52mm，
/// 是 P1 版心宽度（384 点）的 1.09 倍，再高就该让用户分两页或缩小值域。
const double kFigureMinHeightDots = 32;

/// 见 [kFigureMinHeightDots]。
const double kFigureMaxHeightDots = 420;

/// 给定显示宽，算出一张图该占多高：按 y/x 的值域比例缩放，并夹在可读区间内。
///
/// 夹紧是为了防止用户填出极端值域比例——那样图会变成一条几点的细线或一根竖条，
/// 两种都不可读，还会挤掉正文。区间同时受「相对宽度的倍数」与「绝对点数」两道
/// 约束，取两者的交集。
double plotHeight(FunctionFigure figure, double width) {
  final double ratio = figure.ySpan / figure.xSpan;
  final double raw = width * ratio;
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
  return raw.clamp(minHeight, maxHeight);
}

/// 函数图的画笔。
///
/// 只做同步绘制：离屏管线「排版 → 绘制 → toImage」全程同步，任何异步等待都会让
/// 首帧拿到空白（与 E6 根号缺失同类问题）。曲线用折线近似，采样密度按像素走。
class FunctionPlotPainter extends CustomPainter {
  FunctionPlotPainter({required this.figure, this.style = kFigurePlotStyle});

  final FunctionFigure figure;
  final FigurePlotStyle style;

  @override
  void paint(Canvas canvas, Size size) {
    final _Projector project = _Projector(
      figure: figure,
      size: size,
      margin: style.margin,
    );
    // 必须裁剪：曲线在值域外会映射到图块之外很远的位置（`x^2-2` 配默认值域
    // y∈[-6,6] 时，|x|>2.83 的部分溢出到图块上方数百点），而 CustomPaint 默认
    // **不裁剪**，这些笔画会直接画到相邻的正文或下一张图上。真机实测：两个带
    // 默认公式的 fig 一起出图时，黑点率从 2.5% 涨到 23.66%，纸上出现整行全黑
    // 的大块。
    canvas.save();
    canvas.clipRect(Offset.zero & size);
    _paintAxes(canvas, project);
    _paintCurves(canvas, project);
    canvas.restore();
  }

  void _paintAxes(Canvas canvas, _Projector project) {
    final Paint paint = Paint()
      ..color = kInk
      ..strokeWidth = style.axisWidth
      ..style = PaintingStyle.stroke
      ..strokeCap = StrokeCap.butt;

    final double axisY = project.toDy(0);
    final double axisX = project.toDx(0);
    // 值域不含 0 时坐标轴落在框外：此时只画边框，不画贴边的假轴。
    final bool hasXAxis = axisY >= 0 && axisY <= project.size.height;
    final bool hasYAxis = axisX >= 0 && axisX <= project.size.width;

    if (hasXAxis) {
      canvas.drawLine(
        Offset(0, axisY),
        Offset(project.size.width, axisY),
        paint,
      );
      _paintArrow(canvas, paint, Offset(project.size.width, axisY), 1, 0);
    }
    if (hasYAxis) {
      canvas.drawLine(Offset(axisX, 0), Offset(axisX, project.size.height), paint);
      _paintArrow(canvas, paint, Offset(axisX, 0), 0, -1);
    }

    _paintTicks(canvas, project, paint, axisY, axisX, hasXAxis, hasYAxis);
  }

  /// 坐标轴箭头：两条短线在端点处张开。
  void _paintArrow(
    Canvas canvas,
    Paint paint,
    Offset tip,
    double dirX,
    double dirY,
  ) {
    final double s = style.arrowSize;
    if (dirX != 0) {
      canvas.drawLine(tip, Offset(tip.dx - s, tip.dy - s * 0.6), paint);
      canvas.drawLine(tip, Offset(tip.dx - s, tip.dy + s * 0.6), paint);
    } else {
      canvas.drawLine(tip, Offset(tip.dx - s * 0.6, tip.dy + s), paint);
      canvas.drawLine(tip, Offset(tip.dx + s * 0.6, tip.dy + s), paint);
    }
  }

  void _paintTicks(
    Canvas canvas,
    _Projector project,
    Paint paint,
    double axisY,
    double axisX,
    bool hasXAxis,
    bool hasYAxis,
  ) {
    // 刻度数量按图宽给，宽图多几格，窄图少几格。
    final int targetX = (project.size.width / 60).clamp(3, 9).toInt();
    final int targetY = (project.size.height / 50).clamp(3, 8).toInt();
    final double stepX = niceStep(figure.xSpan, targetX);
    final double stepY = niceStep(figure.ySpan, targetY);
    final double half = style.tickLength / 2;

    // x 轴刻度与数字：数字放在轴下方；轴贴底时改放上方，避免被裁掉。
    for (double v = (figure.xMin / stepX).ceilToDouble() * stepX;
        v <= figure.xMax + 1e-9;
        v += stepX) {
      if (v.abs() < 1e-9) continue; // 原点留给 y 轴
      final double dx = project.toDx(v);
      if (dx < 0 || dx > project.size.width) continue;
      if (hasXAxis) {
        canvas.drawLine(Offset(dx, axisY - half), Offset(dx, axisY + half), paint);
        final bool below = axisY + half + style.labelFontSize + 2 <= project.size.height;
        _paintLabel(
          canvas,
          tickLabel(v),
          Offset(dx, below ? axisY + half + 1 : axisY - half - style.labelFontSize - 1),
          centerX: true,
          below: below,
        );
      }
    }

    // y 轴刻度与数字：数字放在轴左侧；轴贴左时改放右侧。
    for (double v = (figure.yMin / stepY).ceilToDouble() * stepY;
        v <= figure.yMax + 1e-9;
        v += stepY) {
      if (v.abs() < 1e-9) continue;
      final double dy = project.toDy(v);
      if (dy < 0 || dy > project.size.height) continue;
      if (hasYAxis) {
        canvas.drawLine(Offset(axisX - half, dy), Offset(axisX + half, dy), paint);
        final bool left = axisX - half - 2 > style.labelFontSize * 2;
        _paintLabel(
          canvas,
          tickLabel(v),
          Offset(left ? axisX - half - 2 : axisX + half + 2, dy),
          centerX: false,
          below: false,
          alignRight: left,
        );
      }
    }

    // 原点标 0（两条轴都在框内时才画，否则会和轴标签重叠）。
    if (hasXAxis && hasYAxis) {
      _paintLabel(
        canvas,
        '0',
        Offset(axisX - half - 2, axisY + half + 1),
        centerX: false,
        below: true,
        alignRight: true,
      );
    }
  }

  /// 画一个刻度数字。[centerX] 为真时以 [at] 的水平位置居中，否则按 [alignRight] 对齐。
  void _paintLabel(
    Canvas canvas,
    String text,
    Offset at, {
    required bool centerX,
    required bool below,
    bool alignRight = false,
  }) {
    final TextPainter painter = TextPainter(
      text: TextSpan(
        text: text,
        style: bodyStyle(style.labelFontSize).copyWith(height: 1),
      ),
      textDirection: TextDirection.ltr,
    )..layout();
    double dx = at.dx;
    if (centerX) dx -= painter.width / 2;
    if (alignRight) dx -= painter.width;
    final double dy = below ? at.dy : at.dy - painter.height / 2;
    painter.paint(canvas, Offset(dx, dy));
    // ⚠️ **不要在这里 dispose**：`paint` 只是把文字记进 canvas 的 Picture，
    // 真正光栅化发生在之后的 `toImage()`。提前释放 Paragraph 的原生资源会让
    // 光栅化读到已释放内存，画出垃圾像素——表现为「同一输入时好时坏」：
    // 真机实测 6 次里 2 次 2.04%、4 次 19~22%（异常值还分几档，正是读到不同
    // 残留数据的样子）。交给 GC 回收即可，TextPainter 本身没有必须显式释放的
    // 外部资源。
  }

  void _paintCurves(Canvas canvas, _Projector project) {
    final Paint paint = Paint()
      ..color = kInk
      ..strokeWidth = style.curveWidth
      ..style = PaintingStyle.stroke
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round;

    final List<CompiledExpression> curves = figure.compile();
    for (int i = 0; i < curves.length; i++) {
      // 第一条实线，其余虚线：黑白打印没有颜色可用，线型是唯一的区分手段。
      final Paint curvePaint = i == 0
          ? paint
          : (Paint()
              ..color = kInk
              ..strokeWidth = style.curveWidth
              ..style = PaintingStyle.stroke
              ..strokeCap = StrokeCap.butt);
      _paintCurve(
        canvas,
        project,
        curves[i],
        curvePaint,
        dashed: i > 0,
      );
    }
  }

  /// 画一条曲线：按屏幕像素采样，纵向跳变过大处断开（渐近线不该连成竖线）。
  void _paintCurve(
    Canvas canvas,
    _Projector project,
    CompiledExpression curve,
    Paint paint, {
    required bool dashed,
  }) {
    final int samples = project.size.width.ceil().clamp(64, 1200);
    final List<Offset> points = <Offset>[];
    final double breakPx = project.size.height * 0.5;

    double? lastY;
    for (int i = 0; i <= samples; i++) {
      final double x = figure.xMin + figure.xSpan * i / samples;
      final double? y = curve.eval(x);
      if (y == null) {
        if (points.length >= 2) _strokePolyline(canvas, points, paint, dashed);
        points.clear();
        lastY = null;
        continue;
      }
      final double dy = project.toDy(y);
      // 超出画布太多就不画了（例如 exp(x) 在右端飞出），但仍然断开，避免连线。
      if (dy < -project.size.height || dy > project.size.height * 2) {
        if (points.length >= 2) _strokePolyline(canvas, points, paint, dashed);
        points.clear();
        lastY = null;
        continue;
      }
      if (lastY != null && (dy - lastY).abs() > breakPx) {
        if (points.length >= 2) _strokePolyline(canvas, points, paint, dashed);
        points.clear();
      }
      points.add(Offset(project.toDx(x), dy));
      lastY = dy;
    }
    if (points.length >= 2) _strokePolyline(canvas, points, paint, dashed);
  }

  /// 描一条折线；虚线按固定段长切分（热敏纸上短虚线容易被二值化吃掉，段长给足）。
  void _strokePolyline(
    Canvas canvas,
    List<Offset> points,
    Paint paint,
    bool dashed,
  ) {
    if (!dashed) {
      final Path path = Path()..moveTo(points.first.dx, points.first.dy);
      for (int i = 1; i < points.length; i++) {
        path.lineTo(points[i].dx, points[i].dy);
      }
      canvas.drawPath(path, paint);
      return;
    }

    const double dash = 7;
    const double gap = 4;
    double remaining = dash;
    bool drawing = true;
    for (int i = 1; i < points.length; i++) {
      Offset from = points[i - 1];
      final Offset to = points[i];
      double segment = (to - from).distance;
      while (segment > 0) {
        final double take = math.min(segment, remaining);
        final Offset next = from + (to - from) * (take / (to - from).distance);
        if (drawing) canvas.drawLine(from, next, paint);
        from = next;
        segment -= take;
        remaining -= take;
        if (remaining <= 1e-6) {
          drawing = !drawing;
          remaining = drawing ? dash : gap;
        }
      }
    }
  }

  @override
  bool shouldRepaint(FunctionPlotPainter oldDelegate) =>
      oldDelegate.figure != figure ||
      oldDelegate.style != style;
}

/// 数据坐标 ↔ 屏幕坐标的换算。
class _Projector {
  _Projector({
    required this.figure,
    required this.size,
    required double margin,
  }) : inner = Rect.fromLTRB(
         margin,
         margin,
         math.max(margin + 1, size.width - margin),
         math.max(margin + 1, size.height - margin),
       );

  final FunctionFigure figure;
  final Size size;

  /// 去掉四周留白后的绘图区。
  final Rect inner;

  double toDx(double x) =>
      inner.left + (x - figure.xMin) / figure.xSpan * inner.width;

  double toDy(double y) =>
      inner.bottom - (y - figure.yMin) / figure.ySpan * inner.height;
}

/// 把一张函数图直接画成 PNG（1 像素 = 1 打印点）。
///
/// 只给开发期自检与题图预览用：正式出图走离屏管线，曲线在那里由
/// [FunctionPlotView] 同步绘制，不经过这条路径。
Future<Uint8List> renderFigurePng(
  FunctionFigure figure, {
  required int widthPx,
  double pixelRatio = 1,
}) async {
  final double width = widthPx.toDouble();
  final double height = plotHeight(figure, width);
  final ui.PictureRecorder recorder = ui.PictureRecorder();
  final Canvas canvas = Canvas(
    recorder,
    Rect.fromLTWH(0, 0, width * pixelRatio, height * pixelRatio),
  );
  canvas.scale(pixelRatio);
  // 白底：离屏管线靠二值化阈值分墨，透明底会被当成白，但这里显式铺一层更保险。
  canvas.drawRect(
    Rect.fromLTWH(0, 0, width, height),
    Paint()..color = const Color(0xFFFFFFFF),
  );
  FunctionPlotPainter(figure: figure).paint(canvas, Size(width, height));
  final ui.Picture picture = recorder.endRecording();
  final ui.Image image = await picture.toImage(
    (width * pixelRatio).round(),
    (height * pixelRatio).round(),
  );
  try {
    final ByteData? data = await image.toByteData(
      format: ui.ImageByteFormat.png,
    );
    if (data == null) {
      throw StateError('题图 PNG 编码失败');
    }
    return data.buffer.asUint8List();
  } finally {
    image.dispose();
    picture.dispose();
  }
}
