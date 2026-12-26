/// SVG 包围盒换算：把 viewBox 扩到能装下全部图元。
///
/// 解决什么问题：AI 生成的 SVG 经常「viewBox 写得很小、图形坐标却超出去」，
/// 而 SVG 根元素按规范**把 viewBox 外的内容裁掉**（实测：viewBox 100×100 里画一条
/// 到 (300,300) 的线，渲染结果只剩左上那一截）。用户看到的就是「题图被裁掉了」。
///
/// 做法：扫一遍所有图元的坐标，算出真实包围盒，和原 viewBox 取并集，再留一点
/// 内边距。只扩不缩——没有超出时原样返回，避免把本来正常的图弄小。
library;

import 'dart:math' as math;

import 'figure_spec.dart';

/// 把 [source] 的 `viewBox` 扩到能容纳全部图元；不需要扩时原样返回。
///
/// [padding] 是相对新包围盒的内边距比例，默认 4%——线宽和文字外框都在包围盒外缘，
/// 一点余量能防止最外那条边被切掉半个线宽。
String normalizeSvgViewBox(String source, {double padding = 0.04}) {
  if (!RegExp(r'<svg', caseSensitive: false).hasMatch(source)) return source;
  final (double vx, double vy, double vw, double vh) = svgViewBoxRect(source);
  if (vw <= 0 || vh <= 0) return source;

  final _Bounds? content = _svgContentBounds(source);
  if (content == null) return source;

  final double left = math.min(vx, content.left);
  final double top = math.min(vy, content.top);
  final double right = math.max(vx + vw, content.right);
  final double bottom = math.max(vy + vh, content.bottom);

  // 没超出（容差半个单位）：不动，省得无谓改变原图。
  const double eps = 0.5;
  if ((left - vx).abs() < eps &&
      (top - vy).abs() < eps &&
      (right - (vx + vw)).abs() < eps &&
      (bottom - (vy + vh)).abs() < eps) {
    return source;
  }

  final double padX = (right - left) * padding;
  final double padY = (bottom - top) * padding;
  final double nx = left - padX;
  final double ny = top - padY;
  final double nw = right - left + padX * 2;
  final double nh = bottom - top + padY * 2;

  return source.replaceFirst(
    RegExp(
      r'viewBox\s*=\s*[\x22\x27][^\x22\x27]*[\x22\x27]',
      caseSensitive: false,
    ),
    'viewBox="${_num(nx)} ${_num(ny)} ${_num(nw)} ${_num(nh)}"',
  );
}

/// 所有图元的真实包围盒；一个都解析不出来时返回 null。
_Bounds? _svgContentBounds(String source) {
  _Bounds? box;
  void take(double x, double y) {
    if (!x.isFinite || !y.isFinite) return;
    box = (box == null) ? _Bounds(x, y, x, y) : box!.expand(x, y);
  }

  final RegExp element = RegExp(
    r'<(line|rect|circle|ellipse|polygon|polyline|text|path)\b([^>]*)>',
    caseSensitive: false,
  );

  for (final RegExpMatch match in element.allMatches(source)) {
    final String tag = match.group(1)!.toLowerCase();
    final Map<String, double> a = _attrs(match.group(2)!);
    double get(String key, [double fallback = 0]) => a[key] ?? fallback;

    switch (tag) {
      case 'line':
        take(get('x1'), get('y1'));
        take(get('x2'), get('y2'));
      case 'rect':
        final double x = get('x');
        final double y = get('y');
        take(x, y);
        take(x + get('width'), y + get('height'));
      case 'circle':
        final double r = get('r');
        take(get('cx') - r, get('cy') - r);
        take(get('cx') + r, get('cy') + r);
      case 'ellipse':
        take(get('cx') - get('rx'), get('cy') - get('ry'));
        take(get('cx') + get('rx'), get('cy') + get('ry'));
      case 'polygon':
      case 'polyline':
        for (final (double, double) point in _pairs(
          match.group(2)!,
          'points',
        )) {
          take(point.$1, point.$2);
        }
      case 'text':
        // 文字位置是基线起点，宽度按字号粗估：宁可框大一点也别切掉字尾。
        final double size = a['font-size'] ?? 16;
        final double x = get('x');
        final double y = get('y');
        take(x, y - size);
        take(x + size * 6, y + size * 0.4);
      case 'path':
        for (final (double, double) point in _pathPoints(
          match.group(2)!,
        )) {
          take(point.$1, point.$2);
        }
    }
  }
  return box;
}

/// 从属性串里取 `<名>="<数值>"`，只保留能解析成数字的。
Map<String, double> _attrs(String raw) {
  final Map<String, double> result = <String, double>{};
  for (final RegExpMatch m
      in RegExp(r'([\w-]+)\s*=\s*[\x22\x27]([-\d.]+)').allMatches(raw)) {
    final double? value = double.tryParse(m.group(2)!);
    if (value != null) result[m.group(1)!.toLowerCase()] = value;
  }
  // font-size 可能带单位（16px），单独兜一下。
  final RegExpMatch? fs = RegExp(
    r'font-size\s*=\s*[\x22\x27]([-\d.]+)',
    caseSensitive: false,
  ).firstMatch(raw);
  if (fs != null) {
    final double? value = double.tryParse(fs.group(1)!);
    if (value != null) result['font-size'] = value;
  }
  return result;
}

/// 解析 `points="10,20 30,40"` 这种数对序列。
List<(double, double)> _pairs(String raw, String attr) {
  final RegExpMatch? m = RegExp(
    '$attr\\s*=\\s*[\x22\x27]([^\x22\x27]*)[\x22\x27]',
    caseSensitive: false,
  ).firstMatch(raw);
  if (m == null) return const <(double, double)>[];
  final List<double> nums = <double>[];
  for (final RegExpMatch n in RegExp(r'[-\d.]+').allMatches(m.group(1)!)) {
    final double? v = double.tryParse(n.group(0)!);
    if (v != null) nums.add(v);
  }
  final List<(double, double)> out = <(double, double)>[];
  for (int i = 0; i + 1 < nums.length; i += 2) {
    out.add((nums[i], nums[i + 1]));
  }
  return out;
}

/// 从路径 `d` 里粗略提取坐标点。
///
/// 不区分绝对/相对命令——相对坐标按原值参与包围盒会偏，但作为「图被裁了，扩一点」
/// 的兜底足够：宁可框大一圈，也不要切掉图形。
List<(double, double)> _pathPoints(String raw) {
  final RegExpMatch? m = RegExp(
    r'\bd\s*=\s*[\x22\x27]([^\x22\x27]*)[\x22\x27]',
    caseSensitive: false,
  ).firstMatch(raw);
  if (m == null) return const <(double, double)>[];
  final List<double> nums = <double>[];
  for (final RegExpMatch n in RegExp(r'[-\d.]+').allMatches(m.group(1)!)) {
    final double? v = double.tryParse(n.group(0)!);
    if (v != null) nums.add(v);
  }
  final List<(double, double)> out = <(double, double)>[];
  for (int i = 0; i + 1 < nums.length; i += 2) {
    out.add((nums[i], nums[i + 1]));
  }
  return out;
}

String _num(double v) {
  if (v == v.roundToDouble()) return v.toInt().toString();
  return v.toStringAsFixed(1).replaceFirst(RegExp(r'\.0$'), '');
}

class _Bounds {
  _Bounds(this.left, this.top, this.right, this.bottom);

  double left;
  double top;
  double right;
  double bottom;

  _Bounds expand(double x, double y) {
    if (x < left) left = x;
    if (x > right) right = x;
    if (y < top) top = y;
    if (y > bottom) bottom = y;
    return this;
  }
}
