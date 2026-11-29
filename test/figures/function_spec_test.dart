// 函数表达式 → JessieCode 测试。
//
// 这一层是「用户手打字符串」与「WebView 里 eval 的代码」之间的唯一闸口：
// 白名单外的一切都必须在渲染之前失败，绝不把脏字符串丢给 JS。

import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/figures/function_spec.dart';

void main() {
  group('buildFunctionSpec', () {
    test('单条表达式生成 functiongraph 与板框', () {
      final FunctionSpec spec = buildFunctionSpec(
        expressions: <String>['x^2-2x'],
        xMin: -5,
        xMax: 5,
      );
      expect(spec.boundingbox, '-5,5,5,-5');
      expect(spec.jessieCode, contains('functiongraph'));
      // 手打的 `2x` 被补成 `2*x`：JessieCode 不认隐式乘法。
      expect(spec.jessieCode, contains('x^2-2*x'));
      expect(spec.expressions, <String>['x^2-2*x']);
    });

    test('多条曲线：第一条实线，其余加 dash', () {
      final FunctionSpec spec =
          buildFunctionSpec(expressions: <String>['x', 'x^2']);
      expect(spec.jessieCode, contains('dash'));
      expect(spec.jessieCode.split('\n'), hasLength(2));
    });

    test('x 轴范围决定板框，y 轴范围可独立给', () {
      final FunctionSpec spec = buildFunctionSpec(
        expressions: <String>['x'],
        xMin: -3,
        xMax: 4,
        yMin: -1,
        yMax: 2,
      );
      expect(spec.boundingbox, '-3,2,4,-1');
    });

    test('空表达式报中文 ArgumentError', () {
      expect(
        () => buildFunctionSpec(expressions: <String>[]),
        throwsA(isA<ArgumentError>()),
      );
      expect(
        () => buildFunctionSpec(expressions: <String>['  ', '\n']),
        throwsA(isA<ArgumentError>()),
      );
    });

    test('x 轴范围倒置或相等都拒绝', () {
      expect(
        () => buildFunctionSpec(expressions: <String>['x'], xMin: 3, xMax: 3),
        throwsA(isA<ArgumentError>()),
      );
      expect(
        () => buildFunctionSpec(expressions: <String>['x'], xMin: 4, xMax: 1),
        throwsA(isA<ArgumentError>()),
      );
    });

    test('超过 4 条曲线拒绝', () {
      expect(
        () => buildFunctionSpec(
          expressions: <String>['x', 'x^2', 'x^3', 'x^4', 'x^5'],
        ),
        throwsA(isA<ArgumentError>()),
      );
    });

    test('板框数字不带多余小数位', () {
      final FunctionSpec spec = buildFunctionSpec(
        expressions: <String>['x'],
        xMin: -2.5,
        xMax: 2.5,
      );
      expect(spec.boundingbox, '-2.5,2.5,2.5,-2.5');
    });

    test('toHostConfig 带上目标宽与板框', () {
      final FunctionSpec spec =
          buildFunctionSpec(expressions: <String>['x'], xMin: -1, xMax: 1);
      final Map<String, Object> config = spec.toHostConfig(widthPx: 260);
      expect(config['widthPx'], 260);
      expect(config['boundingbox'], '-1,1,1,-1');
      expect(config['axis'], isTrue);
    });
  });

  group('normalizeExpression', () {
    test('补隐式乘号', () {
      expect(normalizeExpression('2x'), '2*x');
      expect(normalizeExpression('x(x+1)'), 'x*(x+1)');
      expect(normalizeExpression('(x+1)(x-2)'), '(x+1)*(x-2)');
      expect(normalizeExpression('2sin(x)'), '2*sin(x)');
      expect(normalizeExpression('x x'), 'x*x');
    });

    test('函数名紧跟左括号不补乘号', () {
      expect(normalizeExpression('sin(x)'), 'sin(x)');
      expect(normalizeExpression('sqrt(x+1)'), 'sqrt(x+1)');
      expect(normalizeExpression('log(x)/log(10)'), 'log(x)/log(10)');
    });

    test('常规四则运算原样通过', () {
      expect(normalizeExpression('(x^2-1)/(x+1)'), '(x^2-1)/(x+1)');
      expect(normalizeExpression('-x^2+3.5x-1'), '-x^2+3.5*x-1');
      expect(normalizeExpression('abs(x)'), 'abs(x)');
    });

    test('白名单外字符、未知函数、别的变量都拒绝', () {
      expect(() => normalizeExpression('x&1'), throwsA(isA<ArgumentError>()));
      expect(() => normalizeExpression('y=x'), throwsA(isA<ArgumentError>()));
      expect(() => normalizeExpression('foo(x)'), throwsA(isA<ArgumentError>()));
      expect(() => normalizeExpression('x;alert(1)'),
          throwsA(isA<ArgumentError>()));
      expect(() => normalizeExpression(''), throwsA(isA<ArgumentError>()));
    });
  });
}
