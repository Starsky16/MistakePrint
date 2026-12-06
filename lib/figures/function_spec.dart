/// 函数图规格：表达式 + 值域范围（纯 Dart，可脱离 Flutter 单测）。
///
/// 一期题图只支持 `y=f(x)`：图上的一切（坐标轴、刻度、曲线）都由
/// `function_plot.dart` 用 Dart 直接画，不再经过 WebView 与 JSXGraph。
library;

import 'dart:math' as math;

import 'expression.dart';

/// 一张函数图的数据规格。
///
/// 只存表达式与范围，**不存像素**：插入时按当时的显示宽画一遍给用户看，真正出图时
/// 再按纸张的点宽重画。这样换机型/改显示宽都不糊，库里也只占几百字节。
class FunctionFigure {
  const FunctionFigure({
    required this.expressions,
    required this.xMin,
    required this.xMax,
    required this.yMin,
    required this.yMax,
  });

  /// 归一化后的表达式（含显式乘号），按输入顺序。
  final List<String> expressions;

  final double xMin;
  final double xMax;
  final double yMin;
  final double yMax;

  /// x 轴跨度。
  double get xSpan => xMax - xMin;

  /// y 轴跨度。
  double get ySpan => yMax - yMin;

  /// 单条曲线的默认名（列表里显示）。
  String get label => expressions.length == 1
      ? 'y=${expressions.first}'
      : '${expressions.length} 条曲线';

  /// 编译成可求值的曲线；表达式在构造期已校验，这里理论上不会抛。
  List<CompiledExpression> compile() => <CompiledExpression>[
    for (final String expr in expressions) CompiledExpression.parse(expr),
  ];

  Map<String, Object?> toJson() => <String, Object?>{
    'expressions': expressions,
    'xMin': xMin,
    'xMax': xMax,
    'yMin': yMin,
    'yMax': yMax,
  };

  /// 从 JSON 还原；字段缺失或类型不对时按默认值兜底（库文件坏了不该崩）。
  static FunctionFigure fromJson(Map<String, Object?> json) {
    final Object? rawExprs = json['expressions'];
    final List<String> exprs = rawExprs is List
        ? <String>[for (final Object? e in rawExprs) '$e']
        : <String>['x'];
    double read(String key, double fallback) {
      final Object? v = json[key];
      if (v is num) return v.toDouble();
      if (v is String) return double.tryParse(v) ?? fallback;
      return fallback;
    }

    return FunctionFigure(
      expressions: exprs.isEmpty ? <String>['x'] : exprs,
      xMin: read('xMin', -6),
      xMax: read('xMax', 6),
      yMin: read('yMin', -6),
      yMax: read('yMax', 6),
    );
  }

  FunctionFigure copyWith({
    List<String>? expressions,
    double? xMin,
    double? xMax,
    double? yMin,
    double? yMax,
  }) => FunctionFigure(
    expressions: expressions ?? this.expressions,
    xMin: xMin ?? this.xMin,
    xMax: xMax ?? this.xMax,
    yMin: yMin ?? this.yMin,
    yMax: yMax ?? this.yMax,
  );
}

/// 把用户输入的一到多条 `y=f(x)` 表达式编译成一份函数图规格。
///
/// 校验从严（[ArgumentError] 带中文说明）：表达式空、`xMin >= xMax`、
/// `yMin >= yMax`、出现白名单外的字符或未知函数名，都在**绘制之前**失败，
/// 避免把脏字符串一路带到出图阶段才炸。
FunctionFigure buildFunctionFigure({
  required List<String> expressions,
  double xMin = -6,
  double xMax = 6,
  double? yMin,
  double? yMax,
}) {
  if (!xMin.isFinite || !xMax.isFinite) {
    throw ArgumentError('x 轴范围必须是有限的数字');
  }
  if (!(xMin < xMax)) {
    throw ArgumentError('x 轴范围不合法：最小值 ${_num(xMin)} 必须小于最大值 ${_num(xMax)}');
  }
  final double low = yMin ?? xMin;
  final double high = yMax ?? xMax;
  if (!low.isFinite || !high.isFinite) {
    throw ArgumentError('y 轴范围必须是有限的数字');
  }
  if (!(low < high)) {
    throw ArgumentError('y 轴范围不合法：最小值 ${_num(low)} 必须小于最大值 ${_num(high)}');
  }

  final List<String> trimmed = <String>[
    for (final String raw in expressions)
      if (raw.trim().isNotEmpty) raw.trim(),
  ];
  if (trimmed.isEmpty) {
    throw ArgumentError('至少填写一条函数表达式，例如 x^2-2');
  }
  if (trimmed.length > 4) {
    throw ArgumentError('一张图最多画 4 条曲线');
  }

  final List<String> normalized = <String>[
    for (final String expr in trimmed) normalizeExpression(expr),
  ];
  // 归一化只保证语法正确，能求值才说明表达式有意义（例如 log(x) 全区间无定义）。
  for (final String expr in normalized) {
    final CompiledExpression compiled = CompiledExpression.parse(expr);
    bool any = false;
    for (int i = 0; i <= 64; i++) {
      final double x = xMin + (xMax - xMin) * i / 64;
      if (compiled.eval(x) != null) {
        any = true;
        break;
      }
    }
    if (!any) {
      throw ArgumentError('表达式 $expr 在 x∈[${_num(xMin)}, ${_num(xMax)}] 上没有定义');
    }
  }

  return FunctionFigure(
    expressions: List<String>.unmodifiable(normalized),
    xMin: xMin,
    xMax: xMax,
    yMin: low,
    yMax: high,
  );
}

/// 数字格式化：整数不带 `.0`，其余最多保留 4 位小数并去掉尾零。
String _num(double value) {
  if (value == value.roundToDouble()) return value.toInt().toString();
  return value
      .toStringAsFixed(4)
      .replaceFirst(RegExp(r'0+$'), '')
      .replaceFirst(RegExp(r'\.$'), '');
}

/// 刻度步长：在 1/2/5×10ⁿ 里取最接近 `span / target` 的那个。
///
/// 只用这三个系数，刻度值才会是 0.5、2、5 这类好读的数，不会出现 0.3333。
double niceStep(double span, int target) {
  if (span <= 0 || target <= 0) return 1;
  final double raw = span / target;
  final double magnitude = math
      .pow(10, (math.log(raw) / math.ln10).floor())
      .toDouble();
  final double normalized = raw / magnitude;
  final double factor;
  if (normalized <= 1) {
    factor = 1;
  } else if (normalized <= 2) {
    factor = 2;
  } else if (normalized <= 5) {
    factor = 5;
  } else {
    factor = 10;
  }
  return factor * magnitude;
}

/// 刻度值的显示文本（去掉浮点尾巴，`-0` 显示成 `0`）。
String tickLabel(double value) {
  if (value.abs() < 1e-9) return '0';
  final String text = value
      .toStringAsFixed(4)
      .replaceFirst(RegExp(r'0+$'), '')
      .replaceFirst(RegExp(r'\.$'), '');
  return text == '-0' ? '0' : text;
}
