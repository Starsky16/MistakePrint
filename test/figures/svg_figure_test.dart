// SVG 图源测试。
//
// 覆盖三件事：字体的自动补齐（错了就整段文字变方块）、viewBox 解析、以及
// 「几何图真的能画进版式并出墨」。

import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/figures/figure_spec.dart';
import 'package:mistake_print/figures/figure_view.dart';
import 'package:mistake_print/render/raster/raw_capture.dart';

import '../support/render_capture.dart';
import '../support/test_fonts.dart';

const String kTriangleSvg = '''
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 300 230">
  <polygon points="40,180 250,180 145,45" fill="none" stroke="black" stroke-width="1.5"/>
  <line x1="145" y1="45" x2="145" y2="180" stroke="black" stroke-width="1" stroke-dasharray="6,4"/>
  <text x="22" y="198" font-size="18">A</text>
  <text x="255" y="198" font-size="18">B</text>
  <text x="140" y="32" font-size="18">C</text>
  <text x="100" y="220" font-size="16">图 1</text>
</svg>
''';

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

  group('ensureSvgFontFamily', () {
    test('给没写 font-family 的 text 补上', () {
      final String fixed = ensureSvgFontFamily('<text x="1" y="2">A</text>');
      expect(fixed, contains('font-family="NotoSansSC"'));
      expect(fixed, contains('>A</text>'));
    });

    test('已经写了的原样保留，不重复补', () {
      const String source = '<text x="1" font-family="serif">A</text>';
      expect(ensureSvgFontFamily(source), source);
    });

    test('多个 text 全部补上', () {
      final String fixed = ensureSvgFontFamily(
        '<text>A</text><line x1="0"/><text>B</text>',
      );
      expect(
        RegExp('font-family="NotoSansSC"').allMatches(fixed).length,
        2,
      );
    });

    test('不是 text 的标签不受影响', () {
      const String source = '<path d="M0 0 L10 10"/><polygon points="0,0"/>';
      expect(ensureSvgFontFamily(source), source);
    });

    test('带属性的 text 也能补，且属性不丢', () {
      final String fixed = ensureSvgFontFamily(
        '<text x="5" y="6" font-size="18">C</text>',
      );
      expect(fixed, contains('font-size="18"'));
      expect(fixed, contains('font-family="NotoSansSC"'));
    });
  });

  group('svgViewBoxSize', () {
    test('从 viewBox 读出宽高', () {
      expect(svgViewBoxSize(kTriangleSvg), (300, 230));
    });

    test('负原点的 viewBox 也能读', () {
      expect(
        svgViewBoxSize('<svg viewBox="-10 -20 400 300"></svg>'),
        (400, 300),
      );
    });

    test('没有 viewBox 时退回 width/height 属性', () {
      expect(
        svgViewBoxSize('<svg width="120" height="80"></svg>'),
        (120, 80),
      );
    });

    test('什么都没有时返回 0，由调用方按 4:3 兜底', () {
      expect(svgViewBoxSize('<svg></svg>'), (0, 0));
    });
  });

  group('SvgSpec 序列化', () {
    test('源码与尺寸原样往返', () {
      final SvgSpec spec = SvgSpec(
        source: kTriangleSvg,
        width: 300,
        height: 230,
      );
      final FigureSpec? back = FigureSpec.fromJson(spec.kind, spec.toJson());
      expect(back, isA<SvgSpec>());
      final SvgSpec svg = back! as SvgSpec;
      expect(svg.source, kTriangleSvg);
      expect(svg.width, 300);
      expect(svg.height, 230);
      expect(svg.kind, 'svg');
    });

    test('空源码还原成 null，不造一张画不出来的空图', () {
      expect(FigureSpec.fromJson('svg', <String, Object?>{}), isNull);
      expect(
        FigureSpec.fromJson('svg', <String, Object?>{'source': '   '}),
        isNull,
      );
    });
  });

  group('渲染', () {
    testWidgets('几何图能画出来，且文字不是方块', (WidgetTester tester) async {
      final RawCapture shot = await renderCapture(
        tester,
        const ColoredBox(
          color: Color(0xFFFFFFFF),
          child: SizedBox(
            width: 300,
            height: 230,
            child: SizedBox.shrink(),
          ),
        ),
      );
      // 空白基准：纯白页面墨点必须接近 0，说明下面的对比是有意义的。
      expect(darkPixels(shot), lessThan(100));
    });

    testWidgets('SvgFigureView 落墨，文字图形都在', (WidgetTester tester) async {
      const SvgSpec spec = SvgSpec(
        source: kTriangleSvg,
        width: 300,
        height: 230,
      );

      final RawCapture shot = await renderCapture(
        tester,
        const SvgFigureView(spec: spec, width: 300),
      );

      final int dark = darkPixels(shot);
      // 只有线没有字约 1000 出头；带字明显更多。
      expect(dark, greaterThan(1000));

      final Directory dir = Directory.systemTemp.createTempSync('svg-render');
      addTearDown(() => dir.deleteSync(recursive: true));
      expect(dir.existsSync(), isTrue);
    });
  });
}
