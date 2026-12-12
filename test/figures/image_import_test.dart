// 图片导入测试。
//
// 这里验的是「相册里那张照片能不能变成可打印的黑白题图」：层次要保住（不能整片
// 白或整片黑）、尺寸要被限住、坏文件要能优雅失败。

import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:image/image.dart' as img;
import 'package:mistake_print/figures/figure_spec.dart';
import 'package:mistake_print/figures/image_import.dart';
import 'package:mistake_print/render/raster/dither.dart';

/// 造一张灰度渐变图（左黑右白）。
Uint8List gradientPng({int width = 64, int height = 32}) {
  final img.Image canvas = img.Image(width: width, height: height);
  for (int y = 0; y < height; y++) {
    for (int x = 0; x < width; x++) {
      final int v = (x * 255 / (width - 1)).round();
      canvas.setPixelRgba(x, y, v, v, v, 255);
    }
  }
  return Uint8List.fromList(img.encodePng(canvas));
}

Uint8List solidPng(int v, {int width = 8, int height = 8}) {
  final img.Image canvas = img.Image(width: width, height: height);
  for (int y = 0; y < height; y++) {
    for (int x = 0; x < width; x++) {
      canvas.setPixelRgba(x, y, v, v, v, 255);
    }
  }
  return Uint8List.fromList(img.encodePng(canvas));
}

/// 数一张 1-bit PNG 里的黑点数。
///
/// 注意：1 位色深下「白」解码回来是 1、「黑」是 0，不能按 128 分界。
int darkCount(Uint8List png) {
  final img.Image decoded = img.decodeImage(png)!;
  int count = 0;
  for (int y = 0; y < decoded.height; y++) {
    for (int x = 0; x < decoded.width; x++) {
      if (decoded.getPixel(x, y).r == 0) count++;
    }
  }
  return count;
}

void main() {
  group('stuckiDither', () {
    test('纯白图全白，纯黑图全黑', () {
      final List<List<bool>> white = stuckiDither(img.decodeImage(solidPng(255))!);
      expect(white.expand((List<bool> row) => row).where((bool b) => b), isEmpty);

      final List<List<bool>> black = stuckiDither(img.decodeImage(solidPng(0))!);
      expect(
        black.expand((List<bool> row) => row).every((bool b) => b),
        isTrue,
      );
    });

    test('中灰被抖成黑白混合，而不是整片翻成一边', () {
      final List<List<bool>> result = stuckiDither(
        img.decodeImage(solidPng(128))!,
      );
      final int total = result.length * result.first.length;
      final int dark = result.expand((List<bool> row) => row).where((bool b) => b).length;
      // 128 灰约一半落墨，容差放宽到 35%~65%：抖动图案不该依赖具体实现细节。
      expect(dark / total, greaterThan(0.35));
      expect(dark / total, lessThan(0.65));
    });

    test('渐变图的墨量从左到右递减', () {
      final List<List<bool>> result = stuckiDither(
        img.decodeImage(gradientPng(width: 64, height: 32))!,
      );
      int leftDark = 0;
      int rightDark = 0;
      for (int y = 0; y < result.length; y++) {
        for (int x = 0; x < result.first.length; x++) {
          if (!result[y][x]) continue;
          if (x < result.first.length ~/ 4) leftDark++;
          if (x >= result.first.length * 3 ~/ 4) rightDark++;
        }
      }
      expect(leftDark, greaterThan(rightDark));
    });
  });

  group('importFigureImage', () {
    test('正常图片能产出规格与可解码的黑白 PNG', () {
      final ImportedFigure? imported = importFigureImage(
        gradientPng(),
        id: 'fig3',
      );

      expect(imported, isNotNull);
      expect(imported!.spec.file, 'fig3.png');
      expect(imported.spec.width, 64);
      expect(imported.spec.height, 32);
      expect(imported.spec.kind, 'raster');
      // 产物必须是真能解码的 PNG，且黑白都有。
      final int dark = darkCount(imported.png);
      expect(dark, greaterThan(0));
      expect(dark, lessThan(64 * 32));
    });

    test('超大图被缩到最长边上限以内', () {
      final ImportedFigure? imported = importFigureImage(
        solidPng(128, width: 3000, height: 1500),
        id: 'fig4',
      );

      expect(imported, isNotNull);
      expect(imported!.spec.width, kImportMaxSidePx);
      expect(imported.spec.height, kImportMaxSidePx ~/ 2);
    });

    test('小图不被放大', () {
      final ImportedFigure? imported = importFigureImage(
        solidPng(128, width: 40, height: 20),
        id: 'fig5',
      );
      expect(imported!.spec.width, 40);
      expect(imported.spec.height, 20);
    });

    test('坏字节返回 null，不抛异常', () {
      expect(
        importFigureImage(Uint8List.fromList(<int>[1, 2, 3, 4]), id: 'fig6'),
        isNull,
      );
    });

    test('规格能被 FigureSpec 原样还原', () {
      final ImportedFigure imported = importFigureImage(
        gradientPng(),
        id: 'fig7',
      )!;
      final FigureSpec? back = FigureSpec.fromJson(
        imported.spec.kind,
        imported.spec.toJson(),
      );
      expect(back, isA<RasterSpec>());
      expect((back! as RasterSpec).file, 'fig7.png');
    });
  });
}
