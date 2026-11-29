/// 题图宿主回执的解析层（纯 Dart，不碰平台通道，可脱离 Flutter 单测）。
///
/// 回执是宿主页发来的 JSON：`{"ok":true,"png":"data:image/png;base64,…","stat":{…}}`
/// 或 `{"ok":false,"error":"…"}`。这里只做「字符串 → 数据」的翻译，任何异常都转成
/// 可读中文，绝不向 UI 抛。
library;

import 'dart:convert';
import 'dart:typed_data';

/// PNG 文件头，用来挡掉「base64 解得出来但不是 PNG」的脏数据。
const List<int> _pngMagic = <int>[0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A];

/// 宿主页对 SVG 结构的统计（探针用）。
///
/// 原本由 Dart 侧正则扫 SVG 文本得到，现在改由宿主页统计后随回执带回：
/// 管线走 PNG 之后 Dart 侧不再持有 SVG 文本，统计也省掉一次大字符串传输。
class SvgStat {
  const SvgStat({
    this.path = 0,
    this.text = 0,
    this.polygon = 0,
    this.line = 0,
    this.bytes = 0,
  });

  final int path;
  final int text;
  final int polygon;
  final int line;

  /// SVG 文本字节数。
  final int bytes;

  /// SVG 里是否残留 `<text>`（有则说明 flutter_svg 这类库会丢字）。
  bool get hasText => text > 0;

  String get summary =>
      '${hasText ? "含 <text>（$text 个）" : "无 <text>"} · path $path'
      ' · polygon $polygon · line $line'
      ' · ${(bytes / 1024).toStringAsFixed(1)}KB';

  /// 解析宿主页带回的统计对象；形状不对时返回 null（统计只用于诊断，不阻断渲染）。
  static SvgStat? fromJson(Object? raw) {
    if (raw is! Map) return null;
    int read(String key) {
      final Object? value = raw[key];
      return value is num ? value.toInt() : 0;
    }

    return SvgStat(
      path: read('path'),
      text: read('text'),
      polygon: read('polygon'),
      line: read('line'),
      bytes: read('bytes'),
    );
  }
}

/// 一次题图渲染的回执。
class FigureHostReply {
  const FigureHostReply({this.png, this.error, this.stat});

  /// 栅格化后的 PNG（宽度等于请求里给的目标点宽，1 像素 = 1 打印点）。
  final Uint8List? png;

  /// 失败原因（中文）。
  final String? error;

  /// SVG 结构统计，仅诊断用。
  final SvgStat? stat;

  bool get ok => png != null;
}

/// 回执是合法 JSON、但不是我们约定的形状。
const String kReplyDecodeError = '题图回执无法解析';

/// 回执说成功但没带图像。
const String kReplyNoImage = '题图未返回图像';

/// 回执里的 base64 不是 PNG。
const String kReplyNotPng = '题图数据不是合法的 PNG';

/// 一次题图渲染的结果（回执 + 宿主侧耗时）。
class FigureRenderResult {
  const FigureRenderResult({this.png, this.error, this.elapsedMs, this.stat});

  /// 栅格化后的 PNG（1 像素 = 1 打印点）。
  final Uint8List? png;

  /// 失败原因（中文）；成功时为 null。
  final String? error;

  /// 从调用到取回 PNG 的耗时（毫秒）。
  final int? elapsedMs;

  /// SVG 结构统计，仅诊断用。
  final SvgStat? stat;

  bool get ok => png != null;
}

/// 解析宿主页回执。**任何输入都不抛异常**。
FigureHostReply parseHostReply(String raw) {
  final Object? decoded;
  try {
    decoded = jsonDecode(raw);
  } on FormatException {
    return const FigureHostReply(error: kReplyDecodeError);
  }
  if (decoded is! Map) return const FigureHostReply(error: kReplyDecodeError);

  if (decoded['ok'] != true) {
    final Object? error = decoded['error'];
    return FigureHostReply(
      error: error is String && error.trim().isNotEmpty ? error : '题图渲染失败',
    );
  }

  final Object? png = decoded['png'];
  if (png is! String || png.isEmpty) {
    return const FigureHostReply(error: kReplyNoImage);
  }
  final Uint8List? bytes = decodePngDataUrl(png);
  if (bytes == null) return const FigureHostReply(error: kReplyNotPng);
  return FigureHostReply(png: bytes, stat: SvgStat.fromJson(decoded['stat']));
}

/// `data:image/png;base64,…` → 字节；也接受裸 base64。
///
/// 返回 null 表示不是合法 base64，或解出来不是 PNG（魔数不符）。
Uint8List? decodePngDataUrl(String source) {
  String body = source.trim();
  if (body.isEmpty) return null;
  final int comma = body.indexOf(',');
  if (body.startsWith('data:') && comma > 0) {
    body = body.substring(comma + 1);
  }
  final Uint8List bytes;
  try {
    bytes = base64Decode(body);
  } on FormatException {
    return null;
  }
  if (bytes.length <= _pngMagic.length) return null;
  for (int i = 0; i < _pngMagic.length; i++) {
    if (bytes[i] != _pngMagic[i]) return null;
  }
  return bytes;
}
