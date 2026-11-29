/// 函数表达式 → JSXGraph JessieCode 语句（纯 Dart，可脱离 Flutter 单测）。
library;

/// 允许出现的函数名（JSXGraph 的 JessieCode 内置数学函数）。
const Set<String> _functionNames = <String>{
  'sin', 'cos', 'tan', 'cot', 'sec', 'csc',
  'arcsin', 'arccos', 'arctan', 'sinh', 'cosh', 'tanh',
  'sqrt', 'cbrt', 'abs', 'exp', 'log', 'ln', 'lg', 'floor', 'ceil', 'sign',
  'min', 'max', 'pow',
};

/// 允许出现的常量名。
const Set<String> _constantNames = <String>{'pi', 'PI', 'e'};

/// 表达式里唯一的自由变量。
const String _variable = 'x';

/// 合法字符白名单（保守：只认四则运算、乘方、括号、逗号与小数点）。
final RegExp _allowedChars = RegExp(r'^[0-9A-Za-z.+\-*/^(),\s]*$');

/// 生成好的一份函数图规格。
class FunctionSpec {
  const FunctionSpec({
    required this.boundingbox,
    required this.jessieCode,
    required this.expressions,
  });

  /// JSXGraph 的 `boundingbox`（`左,上,右,下`）。
  final String boundingbox;

  /// 交给 `board.jc.parse` 的 JessieCode 语句。
  final String jessieCode;

  /// 归一化后的表达式，按输入顺序。
  final List<String> expressions;

  /// 请求宿主页渲染时的板参数。
  Map<String, Object> toHostConfig({required int widthPx}) => <String, Object>{
        'boundingbox': boundingbox,
        'axis': true,
        'jessieCode': jessieCode,
        'widthPx': widthPx,
      };
}

/// 把用户输入的一到多条 `y=f(x)` 表达式编译成一份函数图规格。
///
/// 校验从严（[ArgumentError] 带中文说明）：表达式空、`xMin >= xMax`、出现白名单外
/// 的字符或未知函数名，都在**渲染之前**失败，避免把脏字符串丢进 WebView 里等它抛。
FunctionSpec buildFunctionSpec({
  required List<String> expressions,
  double xMin = -5,
  double xMax = 5,
  double? yMin,
  double? yMax,
}) {
  if (!(xMin < xMax)) {
    throw ArgumentError('x 轴范围不合法：最小值 $xMin 必须小于最大值 $xMax');
  }
  final double low = yMin ?? xMin;
  final double high = yMax ?? xMax;
  if (!(low < high)) {
    throw ArgumentError('y 轴范围不合法：最小值 $low 必须小于最大值 $high');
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

  final List<String> normalized = <String>[];
  final List<String> lines = <String>[];
  for (int i = 0; i < trimmed.length; i++) {
    final String expr = normalizeExpression(trimmed[i]);
    normalized.add(expr);
    // 第一条实线，其余用虚线区分（印刷时虚线也能稳定二值化）。
    final String attrs = i == 0
        ? "{strokeColor:'#000',strokeWidth:1}"
        : "{strokeColor:'#000',strokeWidth:1,dash:2}";
    lines.add('f${i + 1} = functiongraph($expr, $attrs);');
  }

  return FunctionSpec(
    boundingbox: '${_num(xMin)},${_num(high)},${_num(xMax)},${_num(low)}',
    jessieCode: lines.join('\n'),
    expressions: List<String>.unmodifiable(normalized),
  );
}

/// 归一化一条表达式：校验字符与函数名，并补上被省略的乘号。
///
/// 补乘号是为了照顾手写习惯（`2x`、`x(x+1)`、`2sin(x)`）：JessieCode 不认隐式乘法，
/// 直接丢给它会解析失败。规则只看相邻两个记号，`sin(` 这类「函数名紧跟左括号」的
/// 组合不补，否则会把 `sin(x)` 变成 `sin*(x)`。
String normalizeExpression(String raw) {
  final String source = raw.trim();
  if (source.isEmpty) {
    throw ArgumentError('函数表达式不能为空');
  }
  if (!_allowedChars.hasMatch(source)) {
    throw ArgumentError('函数表达式里有不认识的字符：$source');
  }

  final List<_Piece> pieces = _lex(source);
  final StringBuffer out = StringBuffer();
  for (int i = 0; i < pieces.length; i++) {
    if (i > 0 && _needsMultiply(pieces[i - 1], pieces[i])) out.write('*');
    out.write(source.substring(pieces[i].start, pieces[i].end));
  }
  final String result = out.toString();
  if (result.isEmpty) throw ArgumentError('函数表达式不能为空：$source');
  return result;
}

/// 两个相邻记号之间是否需要补乘号。
bool _needsMultiply(_Piece left, _Piece right) {
  if (!left.isValueLike) return false;
  if (right.kind == _Kind.operator) return right.text == '(';
  return true;
}

/// 把表达式切成记号；只做切分与最基本的合法性检查（未知函数名在这里报错）。
List<_Piece> _lex(String source) {
  final List<_Piece> pieces = <_Piece>[];
  int i = 0;
  while (i < source.length) {
    final String ch = source[i];
    if (_isSpace(ch)) {
      i++;
      continue;
    }
    final int start = i;
    if (_isDigit(ch)) {
      while (i < source.length && (_isDigit(source[i]) || source[i] == '.')) {
        i++;
      }
      pieces.add(_Piece(_Kind.number, source, start, i));
      continue;
    }
    if (_isLetter(ch)) {
      while (i < source.length && _isLetter(source[i])) {
        i++;
      }
      final _Piece piece = _Piece(_Kind.identifier, source, start, i);
      final String name = piece.text;
      if (name.length > 1 &&
          !_functionNames.contains(name) &&
          !_constantNames.contains(name)) {
        throw ArgumentError('不认识的函数或变量：$name');
      }
      if (name.length == 1 &&
          name != _variable &&
          !_constantNames.contains(name)) {
        throw ArgumentError('只能用 $_variable 作变量，不支持 "$name"（$source）');
      }
      pieces.add(piece);
      continue;
    }
    if ('+-*/^(),'.contains(ch)) {
      i++;
      pieces.add(_Piece(_Kind.operator, source, start, i));
      continue;
    }
    throw ArgumentError('函数表达式里有不认识的字符：$ch');
  }
  return pieces;
}

bool _isDigit(String ch) {
  final int c = ch.codeUnitAt(0);
  return c >= 0x30 && c <= 0x39;
}

bool _isSpace(String ch) {
  final int c = ch.codeUnitAt(0);
  return c == 0x20 || c == 0x09 || c == 0x0A || c == 0x0D || c == 0x0C;
}

bool _isLetter(String ch) {
  final int c = ch.codeUnitAt(0);
  return (c >= 0x41 && c <= 0x5A) || (c >= 0x61 && c <= 0x7A);
}

/// 数字格式化：整数不带 `.0`，其余最多保留 4 位小数并去掉尾零。
String _num(double value) {
  if (value == value.roundToDouble()) return value.toInt().toString();
  return value
      .toStringAsFixed(4)
      .replaceFirst(RegExp(r'0+$'), '')
      .replaceFirst(RegExp(r'\.$'), '');
}

enum _Kind { number, identifier, operator }

class _Piece {
  _Piece(this.kind, String source, this.start, this.end) : text = source.substring(start, end);

  final _Kind kind;
  final String text;
  final int start;
  final int end;

  /// 能否作为「左侧因子」——数字、变量/常量、或右括号。
  bool get isValueLike {
    if (kind == _Kind.number) return true;
    if (kind == _Kind.identifier) {
      return _constantNames.contains(text) || text == _variable;
    }
    return text == ')';
  }
}
