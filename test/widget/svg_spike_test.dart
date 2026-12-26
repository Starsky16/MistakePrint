// SVG 几何图可行性验证（开发期自检，产物写到仓库外供肉眼核对）。
//
// 要回答的问题：几何/立体/电路这类题图，能不能靠「AI 生成 SVG → 我们渲染」
// 覆盖。关键风险是 flutter_svg 对 `<text>` 的支持——几何题必须标 A/B/C、∠1。

@Tags(<String>['offline'])
library;

import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_svg/flutter_svg.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/render/raster/png_encode.dart';
import 'package:mistake_print/render/raster/raw_capture.dart';

import '../support/png_file.dart';
import '../support/render_capture.dart';
import '../support/test_fonts.dart';

/// 一道典型的高二平面几何题图：三角形、高、直角符号、顶点大写字母、中文图注。
const String kGeometrySvg = '''
<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 300 230">
  <polygon points="40,180 250,180 145,45" fill="none" stroke="black" stroke-width="1.5"/>
  <line x1="145" y1="45" x2="145" y2="180" stroke="black" stroke-width="1" stroke-dasharray="6,4"/>
  <polyline points="145,164 161,164 161,180" fill="none" stroke="black" stroke-width="1.2"/>
  <circle cx="145" cy="112" r="30" fill="none" stroke="black" stroke-width="1"/>
  <text x="22" y="198" font-size="18" font-family="NotoSansSC">A</text>
  <text x="255" y="198" font-size="18" font-family="NotoSansSC">B</text>
  <text x="140" y="32" font-size="18" font-family="NotoSansSC">C</text>
  <text x="152" y="170" font-size="16" font-family="NotoSansSC">D</text>
  <text x="100" y="220" font-size="16" font-family="NotoSansSC">图 1 三角形的高</text>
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

  testWidgets('SVG 几何图能在离屏树里画出来', (WidgetTester tester) async {
    final RawCapture shot = await renderCapture(
      tester,
      // 必须自带白底：离屏树默认透明，真实管线里 DocumentView 自己铺白。
      const ColoredBox(
        color: Color(0xFFFFFFFF),
        child: SizedBox(
          width: 300,
          height: 230,
          child: SvgPicture(
            SvgStringLoader(kGeometrySvg),
            fit: BoxFit.contain,
          ),
        ),
      ),
    );

    final int dark = darkPixels(shot);
    // 只画了几条线的话墨量会远低于这个量；有字和图形应该明显更多。
    expect(dark, greaterThan(300));

    final Directory dir = Directory(devTempRoot('svg-spike'))
      ..createSync(recursive: true);
    final File out = File('${dir.path}/geometry.png');
    out.writeAsBytesSync(
      encodeGray(shot, withPhys: false, dpi: 203),
      flush: true,
    );
    // ignore: avoid_print
    print('[输出] ${out.path}  墨点 $dark');
  });
}
