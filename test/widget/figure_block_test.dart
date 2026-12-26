// 版式层题图块测试。
//
// 目的有两个：
// ① 图块确实按档案的显示宽排版、位置居中；
// ② 图能真的落墨（出图不是白块）。
//
// 题图现在由 Dart 现画（`FunctionPlotView`），不再是贴一张位图，所以这里既可以
// 断言尺寸，也能直接数墨点——整条链路不依赖 WebView，`flutter test` 里就能验。

import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:image/image.dart' as img;
import 'package:mistake_print/domain/token.dart';
import 'package:mistake_print/domain/tokenizer.dart';
import 'package:mistake_print/figures/figure_images.dart';
import 'package:mistake_print/figures/figure_spec.dart';
import 'package:mistake_print/figures/figure_view.dart';
import 'package:mistake_print/figures/figure_store.dart';
import 'package:mistake_print/figures/function_plot.dart';
import 'package:mistake_print/figures/function_spec.dart';
import 'package:mistake_print/profiles/paper_profile.dart';
import 'package:mistake_print/render/document_view.dart';
import 'package:mistake_print/render/raster/raw_capture.dart';

import '../support/render_capture.dart';
import '../support/test_fonts.dart';

/// 造一条测试用的图形。
FigureEntry entryOf({String expr = 'x^2-2', String id = 'fig1'}) => FigureEntry(
  id: id,
  name: '图 $id',
  spec: FunctionSpec(buildFunctionFigure(expressions: <String>[expr])),
);

/// 数「明显是墨」的像素：离屏树自带白底，未落墨处是纯白。
int darkPixels(RawCapture capture) {
  int count = 0;
  for (int i = 0; i < capture.rgba.length; i += 4) {
    if (capture.rgba[i] < 128) count++;
  }
  return count;
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  setUpAll(loadTestFonts);

  testWidgets('题图块按显示宽排版且真的出墨', (WidgetTester tester) async {
    const PaperProfile profile = kPaperangP1Default;
    final RawCapture shot = await renderCapture(
      tester,
      renderDocument(
        '[[fig1]]',
        profile,
        figures: <String, FigureEntry>{'fig1': entryOf()},
      ),
    );

    // 显示宽等于档案的题图宽度，高按值域比例算。
    final Size size = tester.getSize(find.byType(FunctionPlotView));
    expect(size.width, profile.figureDisplayWidthPx.toDouble());
    expect(size.width, lessThanOrEqualTo(profile.printableDotsWidth.toDouble()));

    // 抛物线 + 坐标轴 + 刻度，墨点数量级在千位；白块会是 0。
    expect(darkPixels(shot), greaterThan(500), reason: '图没有落墨');
  });

  testWidgets('图块独占一行、居中放', (WidgetTester tester) async {
    await tester.pumpWidget(
      Directionality(
        textDirection: TextDirection.ltr,
        child: Align(
          alignment: Alignment.topLeft,
          child: renderDocument(
            '[[fig1]]',
            kPaperangP1Default,
            figures: <String, FigureEntry>{'fig1': entryOf()},
          ),
        ),
      ),
    );

    expect(find.byType(Center), findsWidgets);
    final Size size = tester.getSize(find.byType(FunctionPlotView));
    // 值域 1:1 的图应渲染成正方形。
    expect(size.width, size.height);
  });

  testWidgets('缺图时画占位框且几乎不出墨，不抛异常', (WidgetTester tester) async {
    final RawCapture shot = await renderCapture(
      tester,
      renderDocument('[[fig1]]', kPaperangP1Default),
    );

    // 占位框只有 1 点边框，墨量远小于真图。
    expect(darkPixels(shot), lessThan(2000));
    // 占位框仍然占据同一块版位，不会把整题挤掉。
    expect(find.byType(FigurePlaceholder), findsOneWidget);
  });

  testWidgets('显示宽被夹在版心宽度以内', (WidgetTester tester) async {
    final PaperProfile tooWide = kPaperangP1Default.copyWith(
      figureDisplayWidthPx: 1000,
    );
    await tester.pumpWidget(
      Directionality(
        textDirection: TextDirection.ltr,
        child: Align(
          alignment: Alignment.topLeft,
          child: renderDocument(
            '[[fig1]]',
            tooWide,
            figures: <String, FigureEntry>{'fig1': entryOf()},
          ),
        ),
      ),
    );

    expect(
      tester.getSize(find.byType(FunctionPlotView)).width,
      tooWide.printableDotsWidth.toDouble(),
    );
  });

  testWidgets('换档案宽度时图按新宽度重画，不是拉伸', (WidgetTester tester) async {
    // 现画的意义就在这里：同一个 FigureEntry 在两个宽度下都清晰。
    final FigureEntry entry = entryOf(expr: 'sin(x)');
    for (final int width in <int>[180, 300]) {
      final PaperProfile profile = kPaperangP1Default.copyWith(
        figureDisplayWidthPx: width,
      );
      await tester.pumpWidget(
        Directionality(
          textDirection: TextDirection.ltr,
          child: Align(
            alignment: Alignment.topLeft,
            child: renderDocument(
              '[[fig1]]',
              profile,
              figures: <String, FigureEntry>{'fig1': entry},
            ),
          ),
        ),
      );
      expect(
        tester.getSize(find.byType(FunctionPlotView)).width,
        width.toDouble(),
      );
    }
  });

  testWidgets('脏档案（0 / 负数 / 超大）都被夹回可读宽度', (WidgetTester tester) async {
    // 档案 JSON 可以手改：这几种值以前会让图变成空白或冲出纸面。
    final List<(int, double)> cases = <(int, double)>[
      (0, kMinFigureDisplayWidthPx.toDouble()),
      (-50, kMinFigureDisplayWidthPx.toDouble()),
      (100000, kPaperangP1Default.printableDotsWidth.toDouble()),
    ];
    for (final (int configured, double expected) in cases) {
      final PaperProfile profile = kPaperangP1Default.copyWith(
        figureDisplayWidthPx: configured,
      );
      await tester.pumpWidget(
        Directionality(
          textDirection: TextDirection.ltr,
          child: Align(
            alignment: Alignment.topLeft,
            child: renderDocument(
              '[[fig1]]',
              profile,
              figures: <String, FigureEntry>{'fig1': entryOf()},
            ),
          ),
        ),
      );
      expect(
        tester.getSize(find.byType(FunctionPlotView)).width,
        expected,
        reason: '档案里的题图宽 $configured 应夹到 $expected',
      );
    }
  });

  testWidgets('图高被夹在绝对上下限之间', (WidgetTester tester) async {
    // 极扁与极瘦的值域各画一次，高度都必须落在可读区间里。
    final List<FunctionFigure> extremes = <FunctionFigure>[
      buildFunctionFigure(
        expressions: <String>['x/10000'],
        xMin: -6,
        xMax: 6,
        yMin: -0.005,
        yMax: 0.005,
      ),
      buildFunctionFigure(
        expressions: <String>['x*1000'],
        xMin: -0.1,
        xMax: 0.1,
        yMin: -600,
        yMax: 600,
      ),
    ];
    for (final FunctionFigure fig in extremes) {
      await tester.pumpWidget(
        Directionality(
          textDirection: TextDirection.ltr,
          child: Align(
            alignment: Alignment.topLeft,
            child: renderDocument(
              '[[fig1]]',
              kPaperangP1Default,
              figures: <String, FigureEntry>{
                'fig1': FigureEntry(
                  id: 'fig1',
                  name: '极端',
                  spec: FunctionSpec(fig),
                ),
              },
            ),
          ),
        ),
      );
      final Size size = tester.getSize(find.byType(FunctionPlotView));
      expect(size.height, greaterThanOrEqualTo(kFigureMinHeightDots));
      expect(size.height, lessThanOrEqualTo(kFigureMaxHeightDots));
    }
  });




  testWidgets('画笔拿到的画布尺寸等于图块尺寸', (WidgetTester tester) async {
    // ⭐ 真机 bug 的根因（2026-12-06，黑点率 2.5% → 23.66%）：
    // `CustomPaint` 的 `size` 默认是 `Size.zero`，**不会**自动填满父级。不显式
    // 给 size 时，painter 拿到的画布尺寸与 `SizedBox` 的约束不一致（实测拿到过
    // 整屏 800×600），坐标换算全错，笔画画到图块外面，纸上出现整行全黑的大块。
    //
    // 这里直接断言 painter 收到的尺寸 = 图块尺寸，比数墨点更贴近根因。
    const PaperProfile profile = kPaperangP1Default;
    await tester.pumpWidget(
      Directionality(
        textDirection: TextDirection.ltr,
        child: Align(
          alignment: Alignment.topLeft,
          child: renderDocument(
            '[[fig1]]',
            profile,
            figures: <String, FigureEntry>{'fig1': entryOf()},
          ),
        ),
      ),
    );

    final Size blockSize = tester.getSize(find.byType(FunctionPlotView));
    expect(blockSize.width, profile.figureDisplayWidthPx.toDouble());

    // 找到题图里的 CustomPaint，读它实际被赋予的尺寸。
    final Finder paintFinder = find.descendant(
      of: find.byType(FunctionPlotView),
      matching: find.byType(CustomPaint),
    );
    final Size paintSize = tester.getSize(paintFinder.first);
    expect(
      paintSize,
      blockSize,
      reason: 'CustomPaint 的尺寸必须等于图块尺寸，否则画笔会画到图块外面',
    );
  });

  test('题图 token 不被公式通道吞掉', () {
    const Token figure = Token(TokenKind.figure, 'fig1');
    expect(figure.isMath, isFalse);
  });

  group('位图图源', () {
    Map<String, FigureEntry> rasterEntry(int w, int h) => <String, FigureEntry>{
      'fig1': FigureEntry(
        id: 'fig1',
        name: '位图',
        spec: RasterSpec(file: 'fig1.png', width: w, height: h),
      ),
    };

    testWidgets('按原始纵横比排高度', (WidgetTester tester) async {
      final ui.Image image =
          (await tester.runAsync<ui.Image?>(() => decodeRasterBytes(blackPng(8, 4))))!;
      final Map<String, FigureEntry> figures = rasterEntry(8, 4);
      await tester.pumpWidget(
        Directionality(
          textDirection: TextDirection.ltr,
          child: Align(
            alignment: Alignment.topLeft,
            child: DocumentView(
              tokens: tokenize('[[fig1]]'),
              profile: kPaperangP1Default,
              figures: figures,
              figureImages: <String, ui.Image>{'fig1': image},
            ),
          ),
        ),
      );
      await tester.pump();

      final Size size = tester.getSize(find.byType(RasterFigureView));
      expect(size.width, kDefaultFigureDisplayWidthPx.toDouble());
      // 8:4 的图正好是宽的一半。
      expect(size.height, closeTo(size.width * 0.5, 0.001));
    });

    testWidgets('极端扁的图被夹到可读下限，不会压成一条线', (WidgetTester tester) async {
      final ui.Image image =
          (await tester.runAsync<ui.Image?>(() => decodeRasterBytes(blackPng(20, 1))))!;
      await tester.pumpWidget(
        Directionality(
          textDirection: TextDirection.ltr,
          child: Align(
            alignment: Alignment.topLeft,
            child: DocumentView(
              tokens: tokenize('[[fig1]]'),
              profile: kPaperangP1Default,
              figures: rasterEntry(20, 1),
              figureImages: <String, ui.Image>{'fig1': image},
            ),
          ),
        ),
      );
      await tester.pump();

      final Size size = tester.getSize(find.byType(RasterFigureView));
      expect(
        size.height,
        greaterThanOrEqualTo(size.width * kFigureMinHeightRatio - 0.001),
      );
    });

    testWidgets('像素缺失时画占位框，不抛异常', (WidgetTester tester) async {
      await tester.pumpWidget(
        Directionality(
          textDirection: TextDirection.ltr,
          child: Align(
            alignment: Alignment.topLeft,
            child: DocumentView(
              tokens: tokenize('[[fig1]]'),
              profile: kPaperangP1Default,
              figures: rasterEntry(8, 4),
            ),
          ),
        ),
      );
      await tester.pump();

      expect(find.byType(FigurePlaceholder), findsOneWidget);
      expect(find.byType(RasterFigureView), findsOneWidget);
    });

    testWidgets('位图能真的落墨（不是白块）', (WidgetTester tester) async {
      final ui.Image image =
          (await tester.runAsync<ui.Image?>(() => decodeRasterBytes(blackPng(8, 4))))!;
      final RawCapture shot = await renderCapture(
        tester,
        renderDocument(
          '[[fig1]]',
          kPaperangP1Default,
          figures: rasterEntry(8, 4),
          figureImages: <String, ui.Image>{'fig1': image},
        ),
      );
      // 整张图是黑的，图块面积约 260×130 点，墨量必然远大于坐标轴那种几千点。
      expect(darkPixels(shot), greaterThan(5000));
    });
  });
}

/// 造一张纯黑 PNG（宽:w 高:h）。
Uint8List blackPng(int w, int h) {
  final img.Image canvas = img.Image(width: w, height: h);
  for (int y = 0; y < h; y++) {
    for (int x = 0; x < w; x++) {
      canvas.setPixelRgba(x, y, 0, 0, 0, 255);
    }
  }
  return Uint8List.fromList(img.encodePng(canvas));
}
