/// 函数表达式：校验、归一化、解析与求值（纯 Dart，可脱离 Flutter 单测）。
///
/// 这一层取代了原先「表达式丢进 WebView 交给 JessieCode」的做法：题图改由 Dart
/// 直接绘制，表达式必须能在本地解析成可求值的形式，才能进 `flutter test` 出图核对。
library;

import 'dart:math' as math;

/// 单参数数学函数。
const Set<String> _unaryFunctions = <String>{
  'sin',
  'cos',
  'tan',
  'cot',
  'sec',
  'csc',
  'arcsin',
  'arccos',
  'arctan',
  'sinh',
  'cosh',
  'tanh',
  'sqrt',
  'cbrt',
  'abs',
  'exp',
  'log',
  'ln',
  'lg',
  'floor',
  'ceil',
  'sign',
};

/// 允许出现的多参数函数名。
const Set<String> _variadicFunctions = <String>{'min', 'max'};

/// 允许出现的常量名。
const Set<String> _constantNames = <String>{'pi', 'PI', 'e'};

/// 表达式里唯一的自由变量。
const String kVariable = 'x';

/// 全部被认可的函数名（校验与提示用）。
final Set<String> kFunctionNames = <String>{
  ..._unaryFunctions,
  ..._variadicFunctions,
  'pow',
};

/// 合法字符白名单（保守：只认四则运算、乘方、括号、逗号与小数点）。
final RegExp _allowedChars = RegExp(r'^[0-9A-Za-z.+\-*/^(),\s]*$');

/// 归一化一条表达式：校验字符与函数名，并补上被省略的乘号。
///
/// 补乘号是为了照顾手写习惯（`2x`、`x(x+1)`、`2sin(x)`）：解析器只认显式乘法。
/// 规则只看相邻两个记号，`sin(` 这类「函数名紧跟左括号」的组合不补，否则会把
/// `sin(x)` 变成 `sin*(x)`。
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
          !kFunctionNames.contains(name) &&
          !_constantNames.contains(name)) {
        throw ArgumentError('不认识的函数或变量：$name');
      }
      if (name.length == 1 &&
          name != kVariable &&
          !_constantNames.contains(name)) {
        throw ArgumentError('只能用 $kVariable 作变量，不支持 "$name"（$source）');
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

enum _Kind { number, identifier, operator }

class _Piece {
  _Piece(this.kind, String source, this.start, this.end)
    : text = source.substring(start, end);

  final _Kind kind;
  final String text;
  final int start;
  final int end;

  /// 能否作为「左侧因子」——数字、变量/常量、或右括号。
  bool get isValueLike {
    if (kind == _Kind.number) return true;
    if (kind == _Kind.identifier) {
      return _constantNames.contains(text) || text == kVariable;
    }
    return text == ')';
  }
}

/// 一个已编译的求值节点：给定 x 返回 y；无定义处返回 null。
typedef _Node = double? Function(double x);

/// 一条编译好的 `y=f(x)`。
///
/// 求值失败（定义域外、除零、发散）统一返回 null，由绘图层把曲线断开——这样
/// `sqrt(x)` 在 x<0、`1/x` 在 x=0 都不会画出跨区间的假线。
class CompiledExpression {
  const CompiledExpression._(this.source, this._node);

  /// 归一化后的表达式文本（含显式乘号），存库与排错用。
  final String source;

  final _Node _node;

  /// 编译一条表达式；[raw] 可以先归一化也可以直接给归一化后的结果。
  factory CompiledExpression.parse(String raw) {
    final String normalized = normalizeExpression(raw);
    return _Parser(normalized).parseFull();
  }

  /// 求值；无定义或结果非有限数时返回 null。
  double? eval(double x) {
    final double? value = _node(x);
    if (value == null || value.isNaN || value.isInfinite) return null;
    return value;
  }
}

/// 递归下降解析器：优先级从低到高为 `+ -`、`* /`、一元负号、`^`（右结合）、原子。
class _Parser {
  _Parser(this.src);

  final String src;
  int _i = 0;

  CompiledExpression parseFull() {
    final _Node node = _parseExpr();
    _skipSpace();
    if (_i < src.length) {
      throw ArgumentError('表达式无法解析：位置 ${_i + 1} 处多了 "${src.substring(_i)}"');
    }
    return CompiledExpression._(src, node);
  }

  bool get _eof => _i >= src.length;

  void _skipSpace() {
    while (!_eof && _isSpace(src[_i])) {
      _i++;
    }
  }

  _Node _parseExpr() {
    _Node left = _parseTerm();
    while (true) {
      _skipSpace();
      if (_eof) return left;
      final String c = src[_i];
      if (c != '+' && c != '-') return left;
      _i++;
      final _Node l = left;
      final _Node r = _parseTerm();
      left = c == '+'
          ? (double x) {
              final double? a = l(x);
              if (a == null) return null;
              final double? b = r(x);
              if (b == null) return null;
              return a + b;
            }
          : (double x) {
              final double? a = l(x);
              if (a == null) return null;
              final double? b = r(x);
              if (b == null) return null;
              return a - b;
            };
    }
  }

  _Node _parseTerm() {
    _Node left = _parseUnary();
    while (true) {
      _skipSpace();
      if (_eof) return left;
      final String c = src[_i];
      if (c != '*' && c != '/') return left;
      _i++;
      final _Node l = left;
      final _Node r = _parseUnary();
      left = c == '*'
          ? (double x) {
              final double? a = l(x);
              if (a == null) return null;
              final double? b = r(x);
              if (b == null) return null;
              return a * b;
            }
          : (double x) {
              final double? a = l(x);
              if (a == null) return null;
              final double? b = r(x);
              if (b == null || b == 0) return null;
              return a / b;
            };
    }
  }

  _Node _parseUnary() {
    _skipSpace();
    if (!_eof) {
      final String c = src[_i];
      if (c == '-') {
        _i++;
        final _Node inner = _parseUnary();
        return (double x) {
          final double? v = inner(x);
          return v == null ? null : -v;
        };
      }
      if (c == '+') {
        _i++;
        return _parseUnary();
      }
    }
    return _parsePower();
  }

  /// `^` 右结合：`2^3^2` = 2^(3^2)；指数位置允许一元负号（`2^-1`）。
  _Node _parsePower() {
    final _Node base = _parseAtom();
    _skipSpace();
    if (_eof || src[_i] != '^') return base;
    _i++;
    final _Node exponent = _parseUnary();
    return (double x) {
      final double? a = base(x);
      if (a == null) return null;
      final double? b = exponent(x);
      if (b == null) return null;
      // 负底数的非整数次幂在实数范围内无定义，pow 会返回 NaN，交给上层过滤。
      return math.pow(a, b).toDouble();
    };
  }

  _Node _parseAtom() {
    _skipSpace();
    if (_eof) throw ArgumentError('表达式不完整：$src');
    final String c = src[_i];

    if (c == '(') {
      _i++;
      final _Node inner = _parseExpr();
      _skipSpace();
      if (_eof || src[_i] != ')') throw ArgumentError('括号没有闭合：$src');
      _i++;
      return inner;
    }

    if (_isDigit(c) || c == '.') return _parseNumber();

    if (_isLetter(c)) {
      final int start = _i;
      while (!_eof && _isLetter(src[_i])) {
        _i++;
      }
      final String name = src.substring(start, _i);
      _skipSpace();
      final bool call = !_eof && src[_i] == '(';
      if (call) {
        _i++;
        final List<_Node> args = <_Node>[_parseExpr()];
        _skipSpace();
        while (!_eof && src[_i] == ',') {
          _i++;
          args.add(_parseExpr());
          _skipSpace();
        }
        if (_eof || src[_i] != ')') throw ArgumentError('$name( 的参数没有闭合：$src');
        _i++;
        return _applyFunction(name, args);
      }
      return _atomValue(name);
    }

    throw ArgumentError('表达式无法解析：位置 ${_i + 1} 处是 "$c"（$src）');
  }

  _Node _parseNumber() {
    final int start = _i;
    bool seenDot = false;
    while (!_eof) {
      final String c = src[_i];
      if (_isDigit(c)) {
        _i++;
        continue;
      }
      if (c == '.' && !seenDot) {
        seenDot = true;
        _i++;
        continue;
      }
      break;
    }
    final String text = src.substring(start, _i);
    final double? value = double.tryParse(text);
    if (value == null) throw ArgumentError('不是合法数字：$text');
    return (double x) => value;
  }

  _Node _atomValue(String name) {
    if (name == kVariable) return (double x) => x;
    if (name == 'pi' || name == 'PI') return (double x) => math.pi;
    if (name == 'e') return (double x) => math.e;
    // 只有函数名却没跟括号：`sin` 单独出现没有意义。
    if (kFunctionNames.contains(name)) {
      throw ArgumentError('函数 $name 后面缺少括号：$src');
    }
    throw ArgumentError('不认识的函数或变量：$name');
  }

  _Node _applyFunction(String name, List<_Node> args) {
    if (name == 'pow') {
      if (args.length != 2) throw ArgumentError('pow 需要 2 个参数：$src');
      final _Node a = args[0];
      final _Node b = args[1];
      return (double x) {
        final double? base = a(x);
        if (base == null) return null;
        final double? exp = b(x);
        if (exp == null) return null;
        return math.pow(base, exp).toDouble();
      };
    }

    if (_variadicFunctions.contains(name)) {
      if (args.isEmpty) throw ArgumentError('$name 至少需要 1 个参数：$src');
      return (double x) {
        double best = name == 'min' ? double.infinity : double.negativeInfinity;
        for (final _Node arg in args) {
          final double? v = arg(x);
          if (v == null) return null;
          best = name == 'min'
              ? (v < best ? v : best)
              : (v > best ? v : best);
        }
        return best;
      };
    }

    if (!_unaryFunctions.contains(name)) {
      throw ArgumentError('不认识的函数：$name');
    }
    if (args.length != 1) throw ArgumentError('$name 只需要 1 个参数：$src');
    final _Node arg = args[0];
    final double? Function(double) impl = _unaryImpl(name);
    return (double x) {
      final double? v = arg(x);
      return v == null ? null : impl(v);
    };
  }
}

/// 一元函数的实现；定义域外返回 null。未识别的函数名直接抛错。
double? Function(double) _unaryImpl(String name) {
  switch (name) {
    case 'sin':
      return math.sin;
    case 'cos':
      return math.cos;
    case 'tan':
      return math.tan;
    case 'cot':
      return (double v) {
        final double t = math.tan(v);
        return t == 0 ? null : 1 / t;
      };
    case 'sec':
      return (double v) {
        final double c = math.cos(v);
        return c == 0 ? null : 1 / c;
      };
    case 'csc':
      return (double v) {
        final double s = math.sin(v);
        return s == 0 ? null : 1 / s;
      };
    case 'arcsin':
      return (double v) => v < -1 || v > 1 ? null : math.asin(v);
    case 'arccos':
      return (double v) => v < -1 || v > 1 ? null : math.acos(v);
    case 'arctan':
      return math.atan;
    case 'sinh':
      return (double v) => (math.exp(v) - math.exp(-v)) / 2;
    case 'cosh':
      return (double v) => (math.exp(v) + math.exp(-v)) / 2;
    case 'tanh':
      return (double v) {
        final double a = math.exp(v);
        final double b = math.exp(-v);
        return (a - b) / (a + b);
      };
    case 'sqrt':
      return (double v) => v < 0 ? null : math.sqrt(v);
    case 'cbrt':
      return (double v) =>
          v < 0 ? -math.pow(-v, 1 / 3).toDouble() : math.pow(v, 1 / 3).toDouble();
    case 'abs':
      return (double v) => v.abs();
    case 'exp':
      return math.exp;
    case 'ln':
      return (double v) => v <= 0 ? null : math.log(v);
    // 中学教材约定：lg / log 都是常用对数（底 10），自然对数写 ln。
    case 'lg':
    case 'log':
      return (double v) => v <= 0 ? null : math.log(v) / math.ln10;
    case 'floor':
      return (double v) => v.floorToDouble();
    case 'ceil':
      return (double v) => v.ceilToDouble();
    case 'sign':
      return (double v) => v == 0 ? 0 : (v > 0 ? 1 : -1);
  }
  throw ArgumentError('不认识的函数：$name');
}
