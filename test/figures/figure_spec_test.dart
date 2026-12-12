// 题图规格联合类型的测试。
//
// 这一层是「生图与插入解耦」的地基：图块只认 FigureSpec，不认具体图源。所以
// 重点断言两件事——每种图源都能原样往返（库文件坏了不该崩），以及认不出的记录
// 降级成 null 而不是抛异常。

import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/figures/figure_spec.dart';
import 'package:mistake_print/figures/function_spec.dart';

void main() {
  group('FunctionSpec', () {
    test('往返 JSON 后表达式与范围不变', () {
      final FunctionSpec spec = FunctionSpec(
        buildFunctionFigure(
          expressions: <String>['x^2-2', '2x+1'],
          xMin: -4,
          xMax: 4,
          yMin: -3,
          yMax: 5,
        ),
      );

      final FigureSpec? back = FigureSpec.fromJson(
        spec.kind,
        spec.toJson(),
      );

      expect(back, isA<FunctionSpec>());
      final FunctionFigure figure = (back! as FunctionSpec).figure;
      expect(figure.expressions, <String>['x^2-2', '2*x+1']);
      expect(figure.xMin, -4);
      expect(figure.yMax, 5);
    });

    test('kind 是稳定字符串，不随类名变化', () {
      final FunctionSpec spec = FunctionSpec(
        buildFunctionFigure(expressions: <String>['x']),
      );
      expect(spec.kind, 'function');
    });
  });

  group('RasterSpec', () {
    test('往返 JSON 后文件名与尺寸不变', () {
      const RasterSpec spec = RasterSpec(
        file: 'fig7.png',
        width: 800,
        height: 600,
      );

      final FigureSpec? back = FigureSpec.fromJson(spec.kind, spec.toJson());

      expect(back, isA<RasterSpec>());
      final RasterSpec raster = back! as RasterSpec;
      expect(raster.file, 'fig7.png');
      expect(raster.width, 800);
      expect(raster.height, 600);
      expect(raster.kind, 'raster');
    });

    test('缺文件名时还原成 null，而不是造一个指向空文件的记录', () {
      expect(FigureSpec.fromJson('raster', <String, Object?>{}), isNull);
      expect(
        FigureSpec.fromJson('raster', <String, Object?>{'file': ''}),
        isNull,
      );
    });
  });

  group('未知类型', () {
    test('陌生的 kind 返回 null（由调用方画占位框）', () {
      expect(
        FigureSpec.fromJson('mermaid', <String, Object?>{'code': 'x'}),
        isNull,
      );
    });

    test('丢字段的旧记录仍能按函数图还原', () {
      // 第一期落盘的就是这种形状：只有表达式，没有多余字段。
      final FigureSpec? back = FigureSpec.fromJson(
        'function',
        <String, Object?>{'expressions': <String>['x^3']},
      );
      expect(back, isA<FunctionSpec>());
      expect((back! as FunctionSpec).figure.expressions, <String>['x^3']);
    });
  });
}
