// 题图回执解析（纯 Dart）测试。
//
// 回执来自 WebView，可能被浏览器改造、可能半截、可能根本不是我们约定的形状，
// 所以重点与 profile_codec 一致：**任何输入都不抛**，失败一律转成中文错误。

import 'dart:convert';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/figures/figure_renderer.dart';

/// 只满足魔数的最小「PNG」：解析层只验魔数，不解码。
final Uint8List kFakePng = Uint8List.fromList(<int>[
  0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x00,
]);

String dataUrl(Uint8List bytes) => 'data:image/png;base64,${base64Encode(bytes)}';

void main() {
  group('解析回执', () {
    test('成功回执取回 PNG 与 SVG 统计', () {
      final String raw = jsonEncode(<String, Object>{
        'token': 'fig0',
        'ok': true,
        'png': dataUrl(kFakePng),
        'stat': <String, Object>{
          'path': 7,
          'text': 12,
          'polygon': 0,
          'line': 5,
          'bytes': 17203,
        },
      });
      final FigureHostReply reply = parseHostReply(raw);
      expect(reply.ok, isTrue);
      expect(reply.png, kFakePng);
      expect(reply.stat!.hasText, isTrue);
      expect(reply.stat!.text, 12);
      expect(reply.stat!.summary, contains('path 7'));
    });

    test('失败回执透出中文错误', () {
      final FigureHostReply reply = parseHostReply(jsonEncode(<String, Object>{
        'ok': false,
        'error': 'JS: boundingbox 不合法',
      }));
      expect(reply.ok, isFalse);
      expect(reply.error, contains('boundingbox 不合法'));
    });

    test('失败回执没带 error 时给兜底文案', () {
      final FigureHostReply reply = parseHostReply('{"ok":false}');
      expect(reply.error, '题图渲染失败');
    });

    test('非法 JSON 不抛，回落为可读错误', () {
      expect(parseHostReply('not json').error, kReplyDecodeError);
      expect(parseHostReply('[1,2]').error, kReplyDecodeError);
    });

    test('回执说成功却没带图', () {
      expect(parseHostReply('{"ok":true}').error, kReplyNoImage);
      expect(parseHostReply('{"ok":true,"png":""}').error, kReplyNoImage);
    });

    test('base64 解出来不是 PNG（魔数不符）', () {
      final String raw = jsonEncode(<String, Object>{
        'ok': true,
        'png': 'data:image/png;base64,${base64Encode(utf8.encode('hello world'))}',
      });
      expect(parseHostReply(raw).error, kReplyNotPng);
    });
  });

  group('decodePngDataUrl', () {
    test('接受 data URL 与裸 base64', () {
      expect(decodePngDataUrl(dataUrl(kFakePng)), kFakePng);
      expect(decodePngDataUrl(base64Encode(kFakePng)), kFakePng);
    });

    test('空串与非法 base64 返回 null', () {
      expect(decodePngDataUrl(''), isNull);
      expect(decodePngDataUrl('!!!not-base64!!!'), isNull);
    });
  });

  group('SvgStat', () {
    test('缺字段按 0 处理，形状不对返回 null', () {
      expect(SvgStat.fromJson(<String, Object>{})!.text, 0);
      expect(SvgStat.fromJson('nope'), isNull);
      expect(SvgStat.fromJson(null), isNull);
    });
  });
}
