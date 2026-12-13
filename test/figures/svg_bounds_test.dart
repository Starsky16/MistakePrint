// SVG 自动扩框（viewBox 归一化）测试。
//
// 要解决的真实问题：AI 生成的 SVG 经常「viewBox 写小了、图形坐标超出去」，
// 而 SVG 根元素会按 viewBox 裁掉超出部分，用户看到的就是「题图被裁了一块」。

import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/figures/figure_spec.dart';
import 'package:mistake_print/figures/figure_view.dart';
import 'package:mistake_print/figures/svg_bounds.dart';
import 'package:mistake_print/render/raster/raw_capture.dart';

import '../support/render_capture.dart';
import '../support/test_fonts.dart';

int darkPixelsIn(RawCapture c, int w, int h) {
  int n = 0;
  for (int y = 0; y < h && y < c.height; y++) {
    for (int x = 0; x < w && x < c.width; x++) {
      if (c.rgba[(y * c.width + x) * 4] < 128) n++;
    }
  }
  return n;
}

/// viewBox 只有 100×100，线却画到 (300,300)——必然被裁。
const String kOverflowSvg =
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">'
    '<line x1="0" y1="0" x2="300" y2="300" stroke="black" stroke-width="2"/>'
    '</svg>';

/// 正常图：内容正好在框内。
const String kFitsSvg =
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">'
    '<line x1="10" y1="10" x2="90" y2="90" stroke="black" stroke-width="2"/>'
    '</svg>';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  setUpAll(loadTestFonts);

  group('normalizeSvgViewBox', () {
    test('内容超出时把 viewBox 扩出去', () {
      final String fixed = normalizeSvgViewBox(kOverflowSvg);
      final (double x, double y, double w, double h) = svgViewBoxRect(fixed);
      expect(w, greaterThan(290));
      expect(h, greaterThan(290));
      expect(x, lessThan(0));
      expect(y, lessThan(0));
    });

    test('内容本来就在框内时原样不动', () {
      expect(normalizeSvgViewBox(kFitsSvg), kFitsSvg);
    });

    test('负原点也能被正确扩展', () {
      const String svg =
          '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">'
          '<line x1="-50" y1="-50" x2="50" y2="50" stroke="black"/>'
          '</svg>';
      final (double x, double y, double w, double h) =
          svgViewBoxRect(normalizeSvgViewBox(svg));
      expect(x, lessThanOrEqualTo(-50));
      expect(y, lessThanOrEqualTo(-50));
      expect(w, greaterThan(100));
    });

    test('圆和矩形也参与包围盒', () {
      const String svg =
          '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 50 50">'
          '<circle cx="200" cy="200" r="40" stroke="black"/>'
          '</svg>';
      final (double _, double _, double w, double _) =
          svgViewBoxRect(normalizeSvgViewBox(svg));
      expect(w, greaterThan(200));
    });

    test('不是 svg 的输入原样返回', () {
      expect(normalizeSvgViewBox('hello'), 'hello');
    });
  });

  group('渲染效果', () {
    /// 框外画一个整圆：不扩框时**一个像素都看不到**，扩框后才出现。
    const String outsideCircle =
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100">'
        '<circle cx="400" cy="400" r="40" stroke="black" stroke-width="3" fill="none"/>'
        '</svg>';

    // 注意：flutter_svg **不裁剪**超框内容——它是把内容画到图块范围之外，再被
    // 画布边缘或相邻内容截断。所以「被裁」在图块内看起来只是「少了一块」。
    // 这里只验扩框后的正向结果：原来完全落在框外的图形，扩框后完整可见。
    testWidgets('框外图形扩框后完整画进图块', (WidgetTester tester) async {
      final String fixed = normalizeSvgViewBox(outsideCircle);
      final (double _, double _, double w, double h) = svgViewBoxRect(fixed);
      expect(w, greaterThan(400));

      final RawCapture whole = await renderCapture(
        tester,
        SvgFigureView(
          spec: SvgSpec(source: fixed, width: w.round(), height: h.round()),
          width: 260,
        ),
      );
      // 一个直径 80 的圆缩到 260 宽后仍有可观墨量。
      expect(darkPixelsIn(whole, 260, 260), greaterThan(100));
    });
  });
}
