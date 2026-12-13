// P3 离屏出图管线测试（计划 §5.4(d)、P3 任务第 1~2 条）。
//
// 与 P2 的出图测试一样属于开发期离线自检：产物写到仓库外的 D:\code\temp，不入库。
// 「真机上的长图内存与分享链路」无法在这里验证，见计划 §6 的待验收清单。

// 打 offline tag：产物写到仓库外的 D:\code\temp，CI 里跳过，见 dart_test.yaml。
@Tags(<String>['offline'])
library;

import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/foundation.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/figures/figure_spec.dart';
import 'package:image/image.dart' as img;
import 'package:mistake_print/figures/figure_images.dart';
import 'package:mistake_print/figures/figure_store.dart';
import 'package:mistake_print/figures/image_import.dart';
import 'package:mistake_print/figures/function_spec.dart';
import 'package:mistake_print/profiles/paper_profile.dart';
import 'package:mistake_print/render/document_view.dart';
import 'package:mistake_print/render/offscreen/offscreen_canvas.dart';
import 'package:mistake_print/render/offscreen/print_renderer.dart';
import 'package:mistake_print/render/raster/downsample.dart';
import 'package:mistake_print/render/raster/raw_capture.dart';

import '../support/png_file.dart';
import '../support/render_capture.dart';
import '../support/test_fonts.dart';

/// 输出目录（仓库外，不入库）。
final String kOutDir = devTempRoot('p3-offscreen');

/// 含行内公式与块级公式的样例。
const String kSample = r'''
已知函数 $f(x)=x^2+2x+1$，求 $f(x)$ 的最小值。

$$\frac{a+b}{2}\geq\sqrt{ab}$$

设 $x$ 为正数，则 $\frac{x}{2}+\frac{1}{x}$ 的最小值为？
''';

/// 极端超宽公式：会走 texBreak 断行，是最容易不收敛的形态。
const String kOversize =
    r'$$a_{1}+a_{2}+a_{3}+a_{4}+a_{5}+a_{6}+a_{7}+a_{8}+a_{9}+a_{10}+a_{11}+a_{12}+a_{13}+a_{14}=S$$';

/// 一道完整的错题（题干 + 三步解答，约 360 字、20 个公式），量「单题出图」耗时用。
const String kFullSolution = r'''
错题 3：已知函数 $f(x)=\log_2(x^2-2x-3)$，求 $f(x)$ 的单调递增区间。

解：

第一步：确定定义域

由 $x^2-2x-3>0$ 得 $(x-3)(x+1)>0$，所以 $x<-1$ 或 $x>3$。

第二步：分解复合函数

令 $u=x^2-2x-3$，则 $f(x)=\log_2 u$。

因为 $y=\log_2 u$ 在 $(0,+\infty)$ 上单调递增，所以 $f(x)$ 的单调性与 $u$ 一致。

第三步：求 $u$ 的单调区间

$u=x^2-2x-3$ 的对称轴为 $x=1$，开口向上。

所以 $u$ 在 $(-\infty,-1)$ 上单调递减，在 $(3,+\infty)$ 上单调递增。

答：$f(x)$ 的单调递增区间是 $(3,+\infty)$。
''';

/// 合成一份约 3000 点高的长内容（每行 20 点正文 × 1.3 行高 ≈ 26 点）。
String longText({int lines = 120}) {
  const String body = r'已知 $f(x)=x^2+2x+1$，求 $\frac{x}{2}+\frac{1}{x}$ 的最小值。';
  return List<String>.generate(
    lines,
    (int i) => '错题 ${i + 1}：$body',
  ).join('\n');
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  setUpAll(() async {
    await loadTestFonts();
  });

  testWidgets('离屏出图宽度精确，且与可见树捕获逐像素一致', (WidgetTester tester) async {
    late OffscreenCapture shot;
    await tester.runAsync(() async {
      shot = await const OffscreenCanvas().capture(
        child: renderDocument(kSample, kPaperangP1Default),
        widthDots: kPaperangP1Default.printableDotsWidth,
      );
    });
    debugPrint('[离屏] 画面 ${shot.raw.width}x${shot.raw.height}，'
        '排版 ${shot.layoutPasses} 轮');

    // 宽度精确是硬指标：紧约束 + 超采样后再降采样，回到 384 点。
    expect(shot.raw.width, kPaperangP1Default.printableDotsWidth);

    // 离屏管线内部按 S× 超采样 + 盒式降采样（计划 §5.4a），所以可见树侧要复现同一条
    // 路径才谈得上逐像素比对：同样以 pixelRatio = S 捕获，再过同一个降采样核。
    final int factor = supersampleFactor(
      widthDots: kPaperangP1Default.printableDotsWidth,
      heightDots: shot.raw.height,
    );
    final RawCapture visible = boxDownsample(
      await renderCapture(
        tester,
        renderDocument(kSample, kPaperangP1Default),
        pixelRatio: factor.toDouble(),
      ),
      factor,
    );
    expect(shot.raw.height, visible.height, reason: '离屏与可见树的内容高度应一致');
    expect(
      listEquals(shot.raw.rgba, visible.rgba),
      isTrue,
      reason: '离屏管线必须与可见树渲染出同一张图，否则预览与打印不符',
    );
  });

  testWidgets('出图为 1-bit 灰度 PNG，且同一输入连跑两次字节级一致', (WidgetTester tester) async {
    late PrintImage first;
    late PrintImage second;
    await tester.runAsync(() async {
      const PrintRenderer renderer = PrintRenderer();
      first = await renderer.render(kSample, kPaperangP1Default);
      second = await renderer.render(kSample, kPaperangP1Default);
    });
    debugPrint('[离屏] 出图 ${first.width}x${first.height} 黑点 ${first.blackDots} '
        '(${(first.blackRatio * 100).toStringAsFixed(2)}%) '
        '耗时 ${first.elapsed.inMilliseconds}ms');

    writePng(kOutDir, 'p3-sample-1bit.png', first.png);

    final ByteData ihdr = ByteData.sublistView(first.png);
    expect(ihdr.getUint32(16), kPaperangP1Default.printableDotsWidth,
        reason: 'PNG 宽度应为 printableDotsWidth');
    expect(ihdr.getUint32(20), first.height);
    expect(ihdr.getUint8(24), 1, reason: 'bitDepth 必须为 1');
    expect(ihdr.getUint8(25), 0, reason: 'colorType 必须为 0（灰度）');

    expect(first.blackDots, greaterThan(0), reason: '样例不应出白图');
    expect(listEquals(first.png, second.png), isTrue,
        reason: '同输入的两次出图应逐字节相同');
  });

  testWidgets('超宽公式（走 texBreak）也能收敛，轮数不超过 3', (WidgetTester tester) async {
    final List<String> logs = <String>[];
    final DebugPrintCallback original = debugPrint;
    debugPrint = (String? message, {int? wrapWidth}) {
      if (message != null) logs.add(message);
    };

    late PrintImage image;
    try {
      await tester.runAsync(() async {
        image = await const PrintRenderer().render(kOversize, kPaperangP1Default);
      });
    } finally {
      debugPrint = original;
    }
    debugPrint('[离屏] 超宽样例 ${image.width}x${image.height}，排版 ${image.layoutPasses} 轮');

    expect(logs.any((String m) => m.contains('公式超宽')), isTrue,
        reason: '应走 texBreak 断行路径');
    expect(
      logs.any((String m) => m.contains('仍未收敛')),
      isFalse,
      reason: '断行后的二次测量也必须在轮数上限内收敛',
    );
    expect(image.layoutPasses, lessThanOrEqualTo(3));
    expect(image.width, kPaperangP1Default.printableDotsWidth);
    expect(image.height, greaterThan(40), reason: '断行后应占不止一行');
  });

  testWidgets('约 3000 点高的长图能出图，且内存增量受控', (WidgetTester tester) async {
    // 测试环境没有原生通道，纹理上限会回落到保守的 4096（见
    // `kFallbackMaxTextureSize`），而这份样例内容高约 7500 点，1× 都放不下，
    // 会先在光栅化前被「请拆分题目」拦掉。这里显式模拟一台现代 GPU 的真机
    // （GL_MAX_TEXTURE_SIZE = 16384），让用例验的是「长图能不能出」而不是
    // 「兜底常数够不够大」。用完复原，避免污染同文件后续用例。
    final int? savedTexLimit = OffscreenCanvas.maxTextureSizeCache;
    OffscreenCanvas.maxTextureSizeCache = 16384;
    addTearDown(() => OffscreenCanvas.maxTextureSizeCache = savedTexLimit);

    final int rssBefore = ProcessInfo.currentRss;

    late PrintImage image;
    await tester.runAsync(() async {
      image = await const PrintRenderer().render(longText(), kPaperangP1Default);
    });

    final int rssDelta = ProcessInfo.currentRss - rssBefore;
    debugPrint('[离屏] 长图 ${image.width}x${image.height} 黑点 ${image.blackDots} '
        '耗时 ${image.elapsed.inMilliseconds}ms '
        '排版 ${image.layoutPasses} 轮 RSS 增量 ${rssDelta ~/ 1048576}MB');
    writePng(kOutDir, 'p3-long-1bit.png', image.png);

    expect(image.height, greaterThanOrEqualTo(3000), reason: '样例应达到长图量级');
    expect(image.width, kPaperangP1Default.printableDotsWidth);
    // 只是内存失控的代理指标，不代表真机表现（真机项见计划 §6）。
    expect(rssDelta, lessThan(256 * 1024 * 1024), reason: '长图不应出现数量级的内存膨胀');
  });

  testWidgets('单题出图耗时在 3s 以内', (WidgetTester tester) async {
    late PrintImage image;
    await tester.runAsync(() async {
      image =
          await const PrintRenderer().render(kFullSolution, kPaperangP1Default);
    });
    debugPrint('[离屏] 单题出图 ${image.width}x${image.height} '
        '耗时 ${image.elapsed.inMilliseconds}ms 排版 ${image.layoutPasses} 轮');

    // 计划 §4 P5 的目标是「中端机 < 3s」。这里跑的是 debug JIT，数字只作守卫用：
    // 真机是 AOT，两者不可直接换算（同 §1.5 的告诫），真机数字要等 §3.1 v0.3.0
    // 那一步的实机结论回填。守卫线的意义是抓灾难性回退——当前实测约 0.2~0.6s，
    // 留了 5 倍以上余量。
    expect(image.elapsed, lessThan(const Duration(seconds: 3)));
  });

  testWidgets('超过字符上限的输入在排版之前就被拒绝', (WidgetTester tester) async {
    final String huge = List<String>.filled(kMaxInputChars + 1, 'a').join();

    await tester.runAsync(() async {
      await expectLater(
        const PrintRenderer().render(huge, kPaperangP1Default),
        throwsA(
          isA<OffscreenRenderException>().having(
            (OffscreenRenderException e) => e.message,
            'message',
            contains('$kMaxInputChars'),
          ),
        ),
      );
    });
  });

  testWidgets('带题图的题目走完整离屏管线，出 1-bit 图', (WidgetTester tester) async {
    // 题图现在是 Dart 现画，整条链路（版式 → 光栅化 → 二值化 → 1-bit 编码）都能在
    // 这里跑完，不必装 APK 上真机看。这条用例是「题图真能打印出来」的本地证据。
    const String text = r'''
已知函数 $f(x)=x^2-2$。

[[fig1]]

求 $f(x)$ 的最小值。

[[fig2]]
''';
    final Map<String, FigureEntry> figures = <String, FigureEntry>{
      'fig1': FigureEntry(
        id: 'fig1',
        name: '抛物线',
        spec: FunctionSpec(buildFunctionFigure(expressions: <String>['x^2-2'])),
      ),
      'fig2': FigureEntry(
        id: 'fig2',
        name: '两条线',
        spec: FunctionSpec(buildFunctionFigure(expressions: <String>['2x+1', 'sin(x)'])),
      ),
    };

    late PrintImage image;
    await tester.runAsync(() async {
      image = await const PrintRenderer().render(
        text,
        kPaperangP1Default,
        figures: figures,
      );
    });
    debugPrint(
      '[离屏] 含题图出图 ${image.width}x${image.height} '
      '黑点 ${image.blackDots} (${(image.blackRatio * 100).toStringAsFixed(2)}%) '
      '耗时 ${image.elapsed.inMilliseconds}ms',
    );

    writePng(kOutDir, 'p3-figures-1bit.png', image.png);

    final ByteData ihdr = ByteData.sublistView(image.png);
    expect(ihdr.getUint32(16), kPaperangP1Default.printableDotsWidth);
    expect(ihdr.getUint8(24), 1, reason: 'bitDepth 必须为 1');
    expect(ihdr.getUint8(25), 0, reason: 'colorType 必须为 0（灰度）');
    // 正文 + 两张图：墨量必须明显高于纯文字题，否则说明图没画进去。
    expect(image.blackDots, greaterThan(2000));
  });

  testWidgets('同一题连续出图墨量必须完全一致（真机时好时坏的回归）', (WidgetTester tester) async {
    // ⭐ 真机 bug（2026-12-06）：两个带默认公式的 fig 一起出图，**时好时坏**——
    // 6 次里 2 次 2.04%、4 次 19~22%，异常值还分好几档。根因是 `_paintLabel`
    // 在 `paint()` 里调 `TextPainter.dispose()`：paint 只把文字记进 canvas 的
    // Picture，真正光栅化在之后的 `toImage()`，提前释放 Paragraph 原生资源会让
    // 光栅化读到已释放内存，画出垃圾像素。GC 时机不确定 ⇒ 结果随机。
    //
    // 这条用例连跑多次，断言墨量完全相同，锁死非确定性。
    FigureEntry make(String id) => FigureEntry(
      id: id,
      name: 'y=x^2-2',
      spec: FunctionSpec(buildFunctionFigure(expressions: <String>['x^2-2'])),
    );
    final Set<int> inks = <int>{};
    for (int i = 0; i < 5; i++) {
      late PrintImage image;
      await tester.runAsync(() async {
        image = await const PrintRenderer().render(
          '[[fig1]]\n\n[[fig2]]',
          kPaperangP1Default,
          figures: <String, FigureEntry>{
            'fig1': make('fig1'),
            'fig2': make('fig2'),
          },
        );
      });
      inks.add(image.blackDots);
    }
    debugPrint('[稳定] 连续 5 次黑点 $inks');
    expect(
      inks,
      hasLength(1),
      reason: '同一输入应产出完全一致的墨量，实际出现 ${inks.length} 种：$inks',
    );
    expect(
      inks.single / (kPaperangP1Default.printableDotsWidth * 529),
      lessThan(0.08),
      reason: '墨量过高，曲线溢出到图块外面了',
    );
  });

  testWidgets('两个带默认公式的题图不会画出黑块（真机回归）', (WidgetTester tester) async {
    // ⭐ 真机 bug（2026-12-06）：两个都带默认公式 `x^2-2` 的 fig 一起出图，
    // 黑点率从 2.5% 涨到 23.66%，纸上出现整行全黑的大块。根因是曲线在值域外
    // 溢出到图块之外很远的位置，而 `CustomPaint` 默认不裁剪。
    //
    // 这条用例锁死墨量：正常两张图应在 3% 上下，出黑块必然远超阈值。
    FigureEntry make(String id) => FigureEntry(
      id: id,
      name: 'y=x^2-2',
      spec: FunctionSpec(buildFunctionFigure(expressions: <String>['x^2-2'])),
    );
    late PrintImage image;
    await tester.runAsync(() async {
      image = await const PrintRenderer().render(
        '[[fig1]]\n\n[[fig2]]',
        kPaperangP1Default,
        figures: <String, FigureEntry>{
          'fig1': make('fig1'),
          'fig2': make('fig2'),
        },
      );
    });
    final double ratio = image.blackRatio;
    debugPrint('[回归] 两图 ${image.width}x${image.height} '
        '黑点 ${image.blackDots} (${(ratio * 100).toStringAsFixed(2)}%)');
    writePng(kOutDir, 'p3-two-default-figs.png', image.png);

    expect(
      ratio,
      lessThan(0.08),
      reason: '黑点率 ${(ratio * 100).toStringAsFixed(2)}% 过高，'
          '曲线溢出到图块外面了（真机曾出现 23.66%）',
    );
  });

  testWidgets('缺图的题目仍然能出图，只是少一张图', (WidgetTester tester) async {
    // 引用了一张库里没有的图：版式层画占位框，出图不能失败。
    late PrintImage image;
    await tester.runAsync(() async {
      image = await const PrintRenderer().render(
        '题干\n\n[[fig9]]\n\n结尾',
        kPaperangP1Default,
      );
    });
    expect(image.png, isNotEmpty);
    expect(image.width, kPaperangP1Default.printableDotsWidth);
  });

  testWidgets('每个 job 恰好释放一次 ui.Image', (WidgetTester tester) async {
    final List<ui.Image> images = <ui.Image>[];
    await tester.runAsync(() async {
      await OffscreenCanvas(debugOnImage: images.add).capture(
        child: renderDocument(kSample, kPaperangP1Default),
        widthDots: kPaperangP1Default.printableDotsWidth,
      );
    });

    expect(images, hasLength(1));
    expect(images.single.debugDisposed, isTrue, reason: '捕获用图必须立即释放');
  });

  testWidgets('位图题图走完整出图管线：落盘 → 读回 → 解码 → 出图', (WidgetTester tester) async {
    final Directory root = Directory.systemTemp.createTempSync('fig-e2e');
    addTearDown(() {
      if (root.existsSync()) root.deleteSync(recursive: true);
    });
    final FigureStore store = FigureStore(root: root);

    late Map<String, FigureEntry> loaded;
    late Map<String, ui.Image> images;
    // 落盘与解码都是真实 IO / 真实异步，fake async 里不会自己完成。
    await tester.runAsync(() async {
      final ImportedFigure imported = importFigureImage(
        solidPng(0, width: 64, height: 32),
        id: 'fig1',
      )!;
      await store.save(
        FigureEntry(id: 'fig1', name: '纯黑块', spec: imported.spec),
        rasterPng: imported.png,
      );
      loaded = await store.load(<String>['fig1']);
      images = await decodeRasterFigures(store, loaded);
    });

    expect(loaded.keys, <String>['fig1']);
    expect(images.keys, <String>['fig1']);

    final RawCapture shot = await renderCapture(
      tester,
      renderDocument(
        '[[fig1]]',
        kPaperangP1Default,
        figures: loaded,
        figureImages: images,
      ),
    );

    // 整块黑图排到 260 点宽、约 130 点高，墨量必然远超文字级别的几千点。
    int dark = 0;
    for (int i = 0; i < shot.rgba.length; i += 4) {
      if (shot.rgba[i] < 128) dark++;
    }
    expect(dark, greaterThan(5000));
  });

  testWidgets('SVG 题图走完整出图管线', (WidgetTester tester) async {
    const String svg = '''
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 300 200">
  <polygon points="30,170 270,170 150,30" fill="none" stroke="black" stroke-width="2"/>
  <text x="20" y="190" font-size="18">A</text>
  <text x="275" y="190" font-size="18">B</text>
  <text x="145" y="22" font-size="18">C</text>
</svg>
''';

    final Map<String, FigureEntry> figures = <String, FigureEntry>{
      'fig1': FigureEntry(
        id: 'fig1',
        name: '三角形',
        spec: const SvgSpec(source: svg, width: 300, height: 200),
      ),
    };

    final RawCapture shot = await renderCapture(
      tester,
      renderDocument('看图：\n[[fig1]]\n求这个三角形的周长。', kPaperangP1Default, figures: figures),
    );

    int dark = 0;
    for (int i = 0; i < shot.rgba.length; i += 4) {
      if (shot.rgba[i] < 128) dark++;
    }
    // 图形 + 正文都在，墨量必须远超空白页。
    expect(dark, greaterThan(800));
  });
}

/// 造一张纯色 PNG。

Uint8List solidPng(int v, {required int width, required int height}) {
  final img.Image canvas = img.Image(width: width, height: height);
  for (int y = 0; y < height; y++) {
    for (int x = 0; x < width; x++) {
      canvas.setPixelRgba(x, y, v, v, v, 255);
    }
  }
  return Uint8List.fromList(img.encodePng(canvas));
}
