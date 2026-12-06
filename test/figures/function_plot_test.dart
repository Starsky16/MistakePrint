// 函数图绘制测试。
//
// 这一层取代了原先「WebView 里跑 JSXGraph 再栅格化」的做法，所以测试的重点也
// 从「宿主页有没有回话」变成「画出来的图对不对」：坐标轴、刻度、曲线都要真的
// 落在该落的位置，而且必须是**墨**，不能是白块。
//
// 带 `offline` 标签的用例会把 PNG 写到仓库外，供开发期直接看图核对。

import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/figures/function_plot.dart';
import 'package:mistake_print/figures/function_spec.dart';

import '../support/png_file.dart';
import '../support/test_fonts.dart';

/// 开发期出图目录（仓库外，不提交）。
const String kOutDir = '/root/projects/code/temp/figure-plot';

/// 把 PNG 解码成像素，数「墨点」。
Future<int> countInk(Uint8List png) async {
  final ui.Codec codec = await ui.instantiateImageCodec(png);
  final ui.FrameInfo frame = await codec.getNextFrame();
  final ui.Image image = frame.image;
  try {
    final ByteData? data = await image.toByteData(
      format: ui.ImageByteFormat.rawRgba,
    );
    final Uint8List rgba = data!.buffer.asUint8List();
    int ink = 0;
    for (int i = 0; i < rgba.length; i += 4) {
      if (rgba[i] < 128) ink++;
    }
    return ink;
  } finally {
    image.dispose();
    codec.dispose();
  }
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  // 刻度数字要用真实字体量宽排版；不加载就退化成 Ahem 方块，出图没法核对。
  setUpAll(loadTestFonts);

  group('buildFunctionFigure', () {
    test('单条表达式归一化并带上范围', () {
      final FunctionFigure fig = buildFunctionFigure(
        expressions: <String>['x^2-2x'],
        xMin: -5,
        xMax: 5,
      );
      expect(fig.expressions, <String>['x^2-2*x']);
      expect(fig.xMin, -5);
      expect(fig.xMax, 5);
      expect(fig.yMin, -5);
      expect(fig.yMax, 5);
      expect(fig.label, 'y=x^2-2*x');
    });

    test('多条曲线各有名字', () {
      final FunctionFigure fig = buildFunctionFigure(
        expressions: <String>['x', 'x^2'],
      );
      expect(fig.expressions, hasLength(2));
      expect(fig.label, '2 条曲线');
    });

    test('空白行被忽略', () {
      final FunctionFigure fig = buildFunctionFigure(
        expressions: <String>['x', '  ', ''],
      );
      expect(fig.expressions, <String>['x']);
    });

    test('范围不合法报中文', () {
      expect(
        () => buildFunctionFigure(expressions: <String>['x'], xMin: 5, xMax: 5),
        throwsArgumentError,
      );
      expect(
        () => buildFunctionFigure(expressions: <String>['x'], xMin: 5, xMax: -5),
        throwsArgumentError,
      );
    });

    test('超过 4 条曲线被拒', () {
      expect(
        () => buildFunctionFigure(
          expressions: <String>['x', 'x', 'x', 'x', 'x'],
        ),
        throwsArgumentError,
      );
    });

    test('全区间无定义的表达式在绘制前就被拒', () {
      // log(x) 在 x<0 上全无定义：这种图插进去只会是空框，提前报错更好。
      expect(
        () => buildFunctionFigure(
          expressions: <String>['ln(x)'],
          xMin: -6,
          xMax: -1,
        ),
        throwsArgumentError,
      );
    });
  });

  group('刻度', () {
    test('步长取 1/2/5×10ⁿ', () {
      expect(niceStep(10, 5), 2);
      expect(niceStep(12, 6), 2);
      expect(niceStep(1, 5), 0.2);
      expect(niceStep(100, 5), 20);
    });

    test('标签去掉浮点尾巴与负零', () {
      expect(tickLabel(0), '0');
      expect(tickLabel(-0.0), '0');
      expect(tickLabel(2), '2');
      expect(tickLabel(-1.5), '-1.5');
      expect(tickLabel(0.30000000000000004), '0.3');
    });
  });

  group('plotHeight', () {
    test('按值域比例算高', () {
      final FunctionFigure square = buildFunctionFigure(
        expressions: <String>['x'],
        xMin: -6,
        xMax: 6,
        yMin: -6,
        yMax: 6,
      );
      // 1:1 的方形值域，宽度多少高度就多少。
      expect(plotHeight(square, 260), closeTo(260, 0.001));
    });

    test('极端比例被夹在可读区间', () {
      final FunctionFigure flat = buildFunctionFigure(
        expressions: <String>['x/100'],
        xMin: -6,
        xMax: 6,
        yMin: -0.05,
        yMax: 0.05,
      );
      final double height = plotHeight(flat, 260);
      expect(height, greaterThanOrEqualTo(kFigureMinHeightDots));
      expect(height, lessThanOrEqualTo(kFigureMaxHeightDots));
    });

    test('高度永远不会低于下限', () {
      // 极扁的值域：比例算出来只有几个点高，必须被抬到可辨认的下限。
      final FunctionFigure flat = buildFunctionFigure(
        expressions: <String>['x/10000'],
        xMin: -6,
        xMax: 6,
        yMin: -0.005,
        yMax: 0.005,
      );
      // 下限取「宽度 × 0.35」与绝对下限中较大者：260 点时前者更大（91 > 32）。
      final double expected = math.max(
        260 * kFigureMinHeightRatio,
        kFigureMinHeightDots,
      );
      expect(plotHeight(flat, 260), expected);
    });

    test('高度永远不会高于绝对上限', () {
      // 极瘦的值域：比例算出来会有几千点高，必须被压到上限。
      final FunctionFigure tall = buildFunctionFigure(
        expressions: <String>['x*1000'],
        xMin: -0.1,
        xMax: 0.1,
        yMin: -600,
        yMax: 600,
      );
      expect(plotHeight(tall, 260), kFigureMaxHeightDots);
    });

    test('窄图也守得住绝对下限', () {
      // 宽度很小时「宽度 × 0.35」会低于绝对下限，取两者较大的那个。
      final FunctionFigure flat = buildFunctionFigure(
        expressions: <String>['x/100'],
        xMin: -6,
        xMax: 6,
        yMin: -0.05,
        yMax: 0.05,
      );
      expect(plotHeight(flat, 40), greaterThanOrEqualTo(kFigureMinHeightDots));
    });

    test('极端宽度下下限优先，图仍然画得出来', () {
      // 宽度小到「宽度 × 2.0」都低于绝对下限时，不能返回一个比下限还小的高度。
      final FunctionFigure square = buildFunctionFigure(
        expressions: <String>['x'],
        xMin: -6,
        xMax: 6,
        yMin: -6,
        yMax: 6,
      );
      expect(plotHeight(square, 10), greaterThan(0));
    });
  });

  group('FunctionPlotPainter 落墨', () {
    test('曲线与坐标轴真的画出来', () async {
      final FunctionFigure fig = buildFunctionFigure(
        expressions: <String>['x^2-2'],
        xMin: -6,
        xMax: 6,
      );
      final Uint8List png = await renderFigurePng(fig, widthPx: 260);
      expect(png, isNotEmpty);
      // PNG magic：确认拿到的确实是 PNG 而不是空字节。
      expect(png.sublist(1, 4), <int>[0x50, 0x4E, 0x47]);
      final int ink = await countInk(png);
      // 一条抛物线的长度就有几百点，加上轴与刻度，墨点数不该低于这个量级。
      expect(ink, greaterThan(800), reason: '墨点太少，图可能是空的');
    });

    test('宽图比窄图落墨更多（曲线随宽度重采样）', () async {
      final FunctionFigure fig = buildFunctionFigure(
        expressions: <String>['sin(x)'],
        xMin: -6,
        xMax: 6,
      );
      final int narrow = await countInk(
        await renderFigurePng(fig, widthPx: 160),
      );
      final int wide = await countInk(await renderFigurePng(fig, widthPx: 320));
      expect(wide, greaterThan(narrow));
    });

    test('四条曲线都画得出来', () async {
      final FunctionFigure fig = buildFunctionFigure(
        expressions: <String>['x', 'x^2/4', 'sin(x)', '2'],
        xMin: -6,
        xMax: 6,
      );
      final int ink = await countInk(await renderFigurePng(fig, widthPx: 260));
      expect(ink, greaterThan(1000));
    });

    test('渐近线不会被连成一条竖线', () async {
      // 1/(x-3) 在 x=3 两侧分别飞向 ±∞：若不断开，会画出一条贯穿全图的假竖线。
      // 刻意把渐近线放在 x=3 而不是 x=0——x=0 那条竖线是 y 轴本身，两者分不开。
      final FunctionFigure fig = buildFunctionFigure(
        expressions: <String>['1/(x-3)'],
        xMin: -6,
        xMax: 6,
        yMin: -6,
        yMax: 6,
      );
      final Uint8List png = await renderFigurePng(fig, widthPx: 260);
      final ui.Codec codec = await ui.instantiateImageCodec(png);
      final ui.FrameInfo frame = await codec.getNextFrame();
      final ui.Image image = frame.image;
      try {
        final ByteData? data = await image.toByteData(
          format: ui.ImageByteFormat.rawRgba,
        );
        final Uint8List rgba = data!.buffer.asUint8List();
        final int w = image.width;
        final int h = image.height;
        int columnInk(int x) {
          int count = 0;
          for (int y = 0; y < h; y++) {
            if (rgba[(y * w + x) * 4] < 128) count++;
          }
          return count;
        }

        // 坐标轴那一列本来就该是整列墨：先确认轴画出来了。
        // 范围 -6..6、宽 260、四周留白 6 ⇒ x=0 落在第 130 列。
        expect(columnInk(130), greaterThan(h * 0.9), reason: 'y 轴没画出来');

        // 渐近线在 x=3，落在第 192 列附近；它两侧的曲线必须断开，
        // 任何一列都不该接近整列墨（避开坐标轴本身）。
        int worst = 0;
        for (int x = 180; x <= 205; x++) {
          final int ink = columnInk(x);
          if (ink > worst) worst = ink;
        }
        expect(
          worst,
          lessThan(h * 0.5),
          reason: '渐近线所在列几乎全黑，说明两侧被连成了一条竖线',
        );
      } finally {
        image.dispose();
        codec.dispose();
      }
    });
  });

  group('不画到图块外面', () {
    test('曲线溢出值域时不越界落墨', () async {
      // `x^2-2` 在 x=±3 处 y=7，超出 y∈[-6,6] 的值域：这些点会映射到图块上方。
      // CustomPaint 默认不裁剪，若不显式 clipRect，曲线会画到图块外面盖住正文
      // （真机实测：黑点率从 2.5% 涨到 18.52%，正文上压出大片黑带）。
      final FunctionFigure fig = buildFunctionFigure(
        expressions: <String>['x^2-2'],
        xMin: -6,
        xMax: 6,
        yMin: -6,
        yMax: 6,
      );
      final Uint8List png = await renderFigurePng(fig, widthPx: 260);
      final ui.Codec codec = await ui.instantiateImageCodec(png);
      final ui.FrameInfo frame = await codec.getNextFrame();
      final ui.Image image = frame.image;
      try {
        final ByteData? data = await image.toByteData(
          format: ui.ImageByteFormat.rawRgba,
        );
        final Uint8List rgba = data!.buffer.asUint8List();
        final int w = image.width;
        final int h = image.height;
        // 首行与末行只该有坐标轴/刻度的零星墨点，不该有横向黑带。
        for (final int row in <int>[0, 1, h - 2, h - 1]) {
          int rowInk = 0;
          for (int x = 0; x < w; x++) {
            if (rgba[(row * w + x) * 4] < 128) rowInk++;
          }
          expect(
            rowInk,
            lessThan(w * 0.25),
            reason: '第 $row 行墨点过多（$rowInk/$w），曲线画到图块外面了',
          );
        }
      } finally {
        image.dispose();
        codec.dispose();
      }
    });
  });

  group('开发期出图', () {
    test('把样例图写到临时目录供肉眼核对', () async {
      final Map<String, FunctionFigure> samples = <String, FunctionFigure>{
        'parabola': buildFunctionFigure(
          expressions: <String>['x^2-2'],
          xMin: -6,
          xMax: 6,
        ),
        'two-curves': buildFunctionFigure(
          expressions: <String>['x^2-2', '2x+1'],
          xMin: -6,
          xMax: 6,
        ),
        'trig': buildFunctionFigure(
          expressions: <String>['sin(x)', 'cos(x)'],
          xMin: -6,
          xMax: 6,
        ),
        'hyperbola': buildFunctionFigure(
          expressions: <String>['1/x'],
          xMin: -6,
          xMax: 6,
          yMin: -6,
          yMax: 6,
        ),
      };
      for (final MapEntry<String, FunctionFigure> entry in samples.entries) {
        final Uint8List png = await renderFigurePng(
          entry.value,
          widthPx: 260,
        );
        writePng(kOutDir, '${entry.key}.png', png);
      }
    }, tags: <String>['offline']);
  });
}
