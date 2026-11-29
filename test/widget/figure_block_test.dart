// 版式层题图块测试（第一期 Task 5）。
//
// 目的有两个，都不依赖 JSXGraph：
// ① 图块确实按档案的显示宽排版、位置居中；
// ② 图能真的落墨（出图不是白块）。
//
// ⚠️ 这里刻意走「已解码的 ui.Image」而不是 Image.memory：离屏管线「排版 → 绘制 →
// toImage」全程同步不排帧，异步解码的图首帧只会画出空白（与 E6 根号缺失同类）。
// 所以测试也按生产路径传入解码后的图。

import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/domain/token.dart';
import 'package:mistake_print/profiles/paper_profile.dart';
import 'package:mistake_print/render/document_view.dart';
import 'package:mistake_print/render/raster/raw_capture.dart';

import '../support/render_capture.dart';

/// 造一张纯色位图（测试里替代宿主页栅格化的产物）。
Future<ui.Image> solidImage(WidgetTester tester, int width, int height,
    Color color) async {
  late ui.Image image;
  await tester.runAsync(() async {
    final ui.PictureRecorder recorder = ui.PictureRecorder();
    final Canvas canvas = Canvas(recorder);
    canvas.drawRect(
      Rect.fromLTWH(0, 0, width.toDouble(), height.toDouble()),
      Paint()..color = color,
    );
    final ui.Picture picture = recorder.endRecording();
    image = await picture.toImage(width, height);
    picture.dispose();
  });
  return image;
}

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

  testWidgets('题图块按显示宽排版且真的出墨', (WidgetTester tester) async {
    final ui.Image figure = await solidImage(tester, 20, 10, Colors.black);
    addTearDown(figure.dispose);

    const PaperProfile profile = kPaperangP1Default;
    final RawCapture shot = await renderCapture(
      tester,
      renderDocument(
        '[[fig1]]',
        profile,
        figures: <String, ui.Image>{'fig1': figure},
      ),
    );

    // 显示宽 260、纵横比 2:1 → 高 130。
    final Size size = tester.getSize(find.byType(RawImage));
    expect(size.width, profile.figureDisplayWidthPx.toDouble());
    expect(size.height, profile.figureDisplayWidthPx / 2);
    expect(tester.getSize(find.byType(RawImage)).width,
        lessThanOrEqualTo(profile.printableDotsWidth.toDouble()));

    // 260×130 = 33800 像素应全落墨（黑底整块）。
    expect(darkPixels(shot), greaterThan(20000));
  });

  testWidgets('图块独占一行、居中放', (WidgetTester tester) async {
    final ui.Image figure = await solidImage(tester, 10, 10, Colors.black);
    addTearDown(figure.dispose);

    await tester.pumpWidget(
      Directionality(
        textDirection: TextDirection.ltr,
        child: Align(
          alignment: Alignment.topLeft,
          child: renderDocument(
            '[[fig1]]',
            kPaperangP1Default,
            figures: <String, ui.Image>{'fig1': figure},
          ),
        ),
      ),
    );

    expect(find.byType(Center), findsWidgets);
    final Size size = tester.getSize(find.byType(RawImage));
    expect(size.width, size.height, reason: '正方形图应渲染成正方形');
  });

  testWidgets('缺图时画占位框且不出墨，不抛异常', (WidgetTester tester) async {
    final RawCapture shot = await renderCapture(
      tester,
      renderDocument('[[fig1]]', kPaperangP1Default),
    );

    // 占位框只有 1 点边框，墨量远小于实心图。
    expect(darkPixels(shot), lessThan(2000));
    expect(find.byType(RawImage), findsNothing);
  });

  testWidgets('显示宽被夹在版心宽度以内', (WidgetTester tester) async {
    final ui.Image figure = await solidImage(tester, 10, 10, Colors.black);
    addTearDown(figure.dispose);

    final PaperProfile tooWide =
        kPaperangP1Default.copyWith(figureDisplayWidthPx: 1000);
    await tester.pumpWidget(
      Directionality(
        textDirection: TextDirection.ltr,
        child: Align(
          alignment: Alignment.topLeft,
          child: renderDocument(
            '[[fig1]]',
            tooWide,
            figures: <String, ui.Image>{'fig1': figure},
          ),
        ),
      ),
    );

    expect(tester.getSize(find.byType(RawImage)).width,
        tooWide.printableDotsWidth.toDouble());
  });

  test('题图 token 不被公式通道吞掉', () {
    const Token figure = Token(TokenKind.figure, 'fig1');
    expect(figure.isMath, isFalse);
  });
}
