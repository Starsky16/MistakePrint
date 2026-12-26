// 表达式引擎测试：归一化、解析、求值、定义域。
//
// 这一层取代了原先「表达式丢进 WebView 交给 JessieCode」的做法，是「用户手打
// 字符串」与「画布上的曲线」之间的唯一闸口：白名单外的一切都必须在这里失败。

import 'dart:math' as math;

import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/figures/expression.dart';

/// 求值断言：允许浮点误差。
Matcher closeToValue(double expected, [double epsilon = 1e-9]) =>
    closeTo(expected, epsilon);

void main() {
  group('normalizeExpression', () {
    test('原样保留已合规的表达式', () {
      expect(normalizeExpression('x^2-2'), 'x^2-2');
      expect(normalizeExpression('sin(x)'), 'sin(x)');
      expect(normalizeExpression(' (x+1) '), '(x+1)');
    });

    test('补上隐式乘号', () {
      expect(normalizeExpression('2x'), '2*x');
      expect(normalizeExpression('x(x+1)'), 'x*(x+1)');
      expect(normalizeExpression('2sin(x)'), '2*sin(x)');
      expect(normalizeExpression('3x^2'), '3*x^2');
      expect(normalizeExpression('(x+1)(x-1)'), '(x+1)*(x-1)');
    });

    test('函数名紧跟括号时不补乘号', () {
      expect(normalizeExpression('sin(x)cos(x)'), 'sin(x)*cos(x)');
      expect(normalizeExpression('sin(x)'), 'sin(x)');
    });

    test('拒绝白名单外的字符', () {
      expect(() => normalizeExpression('x&2'), throwsArgumentError);
      expect(() => normalizeExpression('x[0]'), throwsArgumentError);
      expect(() => normalizeExpression('x;y'), throwsArgumentError);
    });

    test('拒绝未知函数名与非法变量', () {
      expect(() => normalizeExpression('foo(x)'), throwsArgumentError);
      expect(() => normalizeExpression('y+1'), throwsArgumentError);
    });

    test('拒绝空表达式', () {
      expect(() => normalizeExpression('   '), throwsArgumentError);
    });
  });

  group('CompiledExpression 求值', () {
    test('四则运算与优先级', () {
      expect(CompiledExpression.parse('1+2*3').eval(0), closeToValue(7));
      expect(CompiledExpression.parse('(1+2)*3').eval(0), closeToValue(9));
      expect(CompiledExpression.parse('8/4/2').eval(0), closeToValue(1));
      expect(CompiledExpression.parse('1-2-3').eval(0), closeToValue(-4));
    });

    test('乘方右结合且支持一元负号', () {
      expect(CompiledExpression.parse('2^3^2').eval(0), closeToValue(512));
      expect(CompiledExpression.parse('2^-1').eval(0), closeToValue(0.5));
      expect(CompiledExpression.parse('-x^2').eval(3), closeToValue(-9));
    });

    test('变量与常量', () {
      expect(CompiledExpression.parse('2x+1').eval(3), closeToValue(7));
      expect(CompiledExpression.parse('pi').eval(0), closeToValue(math.pi));
      expect(CompiledExpression.parse('e').eval(0), closeToValue(math.e));
    });

    test('一元函数', () {
      expect(CompiledExpression.parse('sin(0)').eval(0), closeToValue(0));
      expect(CompiledExpression.parse('cos(0)').eval(0), closeToValue(1));
      expect(CompiledExpression.parse('sqrt(9)').eval(0), closeToValue(3));
      expect(CompiledExpression.parse('abs(-3)').eval(0), closeToValue(3));
      expect(CompiledExpression.parse('ln(e)').eval(0), closeToValue(1));
      // 中学约定：lg / log 都是常用对数。
      expect(CompiledExpression.parse('lg(100)').eval(0), closeToValue(2));
      expect(CompiledExpression.parse('log(1000)').eval(0), closeToValue(3));
      expect(CompiledExpression.parse('floor(2.7)').eval(0), closeToValue(2));
      expect(CompiledExpression.parse('ceil(2.1)').eval(0), closeToValue(3));
      expect(CompiledExpression.parse('sign(-5)').eval(0), closeToValue(-1));
    });

    test('多参数函数', () {
      expect(CompiledExpression.parse('pow(2,10)').eval(0), closeToValue(1024));
      expect(CompiledExpression.parse('min(3,1,2)').eval(0), closeToValue(1));
      expect(CompiledExpression.parse('max(3,1,2)').eval(0), closeToValue(3));
    });

    test('定义域外返回 null 而不是 NaN', () {
      expect(CompiledExpression.parse('sqrt(x)').eval(-1), isNull);
      expect(CompiledExpression.parse('ln(x)').eval(0), isNull);
      expect(CompiledExpression.parse('ln(x)').eval(-1), isNull);
      expect(CompiledExpression.parse('1/x').eval(0), isNull);
      expect(CompiledExpression.parse('arcsin(x)').eval(2), isNull);
      expect(CompiledExpression.parse('arccos(x)').eval(-2), isNull);
    });

    test('负底数的非整数次幂算作无定义', () {
      expect(CompiledExpression.parse('x^0.5').eval(-4), isNull);
      expect(CompiledExpression.parse('x^2').eval(-4), closeToValue(16));
    });

    test('语法错误报中文', () {
      expect(() => CompiledExpression.parse('x+'), throwsArgumentError);
      expect(() => CompiledExpression.parse('(x+1'), throwsArgumentError);
      expect(() => CompiledExpression.parse('sin'), throwsArgumentError);
      expect(() => CompiledExpression.parse('pow(2)'), throwsArgumentError);
    });
  });
}
