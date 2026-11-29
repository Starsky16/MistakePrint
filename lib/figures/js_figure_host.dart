import 'dart:async';
import 'dart:convert';
import 'dart:ui' show Color;

import 'package:flutter/services.dart';
import 'package:webview_flutter/webview_flutter.dart';

/// 题图渲染结果。
class FigureRenderResult {
  const FigureRenderResult({this.svg, this.error, this.elapsedMs});

  final String? svg;
  final String? error;
  final int? elapsedMs;

  bool get ok => svg != null;
}

/// JSXGraph 宿主：在离屏 WebView 里建板并把 SVG 取回来。
///
/// 设计要点：
/// - 页面与脚本全部来自随包资产，**不联网**；
/// - 与 Dart 的接口只有 `window.renderFigure(cfg)`，返回值即 SVG 字符串；
/// - 渲染失败一律转成中文错误，不抛给 UI。
class JsFigureHost {
  WebViewController? _controller;
  bool _ready = false;
  final Completer<void> _loadCompleter = Completer<void>();

  bool get isReady => _ready;

  /// 首次使用时装载；重复调用直接返回。
  Future<void> ensureLoaded() async {
    if (_ready) return;
    if (_controller == null) {
      final WebViewController controller = WebViewController()
        ..setJavaScriptMode(JavaScriptMode.unrestricted)
        ..setBackgroundColor(const Color(0xFFFFFFFF))
        ..addJavaScriptChannel(
          'FlutterHost',
          onMessageReceived: (JavaScriptMessage message) {},
        );
      _controller = controller;
      unawaited(
        controller
            .loadFlutterAsset('assets/jsxgraph/host.html')
            .then((_) => _loadCompleter.complete())
            .catchError((Object error) {
          if (!_loadCompleter.isCompleted) {
            _loadCompleter.completeError(error);
          }
        }),
      );
    }
    await _loadCompleter.future;
    // loadFlutterAsset 只保证「导航已发起」，脚本 1MB 解析还要时间；
    // 轮询 hostReady()，避免拿着未定义的 window.renderFigure 去调用（会得到 null）。
    for (int i = 0; i < 40; i++) {
      final Object raw = await _controller!.runJavaScriptReturningResult(
        r'(typeof window.hostReady === "function") ? window.hostReady() : "not-ready"',
      );
      if (_unwrap(raw).contains('ready') && !_unwrap(raw).contains('not-ready')) {
        _ready = true;
        return;
      }
      await Future<void>.delayed(const Duration(milliseconds: 150));
    }
    throw StateError('JSXGraph 宿主页未就绪（hostReady 超时）');
  }

  /// 渲染一段 JessieCode。
  ///
  /// [jessieCode] 例：`A = point(0,0); c = circle(A,2);`
  /// [boundingBox] 形如 `-5,5,5,-5`（左,上,右,下）
  Future<FigureRenderResult> render({
    required String jessieCode,
    String boundingBox = '-5,5,5,-5',
    bool axis = true,
  }) async {
    final Stopwatch watch = Stopwatch()..start();
    try {
      await ensureLoaded();
      final WebViewController controller = _controller!;
      final String config = jsonEncode(<String, Object>{
        'boundingbox': boundingBox,
        'axis': axis,
        'jessieCode': jessieCode,
      });
      final Object raw =
          await controller.runJavaScriptReturningResult('window.renderFigure($config)');
      watch.stop();
      final String text = _unwrap(raw);
      if (text.isEmpty || text == 'null' || text == 'undefined') {
        return FigureRenderResult(
          error: '宿主返回空值（$text）——脚本可能未就绪',
          elapsedMs: watch.elapsedMilliseconds,
        );
      }
      if (text.startsWith('ERR:')) {
        return FigureRenderResult(
          error: text.substring(4),
          elapsedMs: watch.elapsedMilliseconds,
        );
      }
      return FigureRenderResult(svg: text, elapsedMs: watch.elapsedMilliseconds);
    } catch (e) {
      watch.stop();
      return FigureRenderResult(error: '$e', elapsedMs: watch.elapsedMilliseconds);
    }
  }

  /// runJavaScriptReturningResult 在 Android 上返回 JSON 编码后的值（带引号），
  /// 在 iOS/其他实现上可能已是裸字符串，这里统一还原。
  String _unwrap(Object raw) {
    if (raw is String) {
      final String trimmed = raw.trim();
      if (trimmed.length >= 2 && trimmed.startsWith('"') && trimmed.endsWith('"')) {
        try {
          final Object decoded = jsonDecode(trimmed);
          if (decoded is String) return decoded;
        } catch (_) {
          // 不是合法 JSON 字符串就按原样返回
        }
      }
      return raw;
    }
    return raw.toString();
  }

  /// 探针用：判断 SVG 里是否有 `<text>`（有则说明标注没转成 path）。
  static SvgTextProbe probeSvgText(String svg) {
    final bool hasText = RegExp(r'<text[\s>]').hasMatch(svg);
    final int pathCount = RegExp(r'<path[\s>]').allMatches(svg).length;
    final int textCount = RegExp(r'<text[\s>]').allMatches(svg).length;
    final int polygonCount = RegExp(r'<polygon[\s>]').allMatches(svg).length;
    final int lineCount = RegExp(r'<line[\s>]').allMatches(svg).length;
    return SvgTextProbe(
      hasText: hasText,
      pathCount: pathCount,
      textCount: textCount,
      polygonCount: polygonCount,
      lineCount: lineCount,
      bytes: svg.length,
    );
  }
}

/// SVG 结构探针结果。
class SvgTextProbe {
  const SvgTextProbe({
    required this.hasText,
    required this.pathCount,
    required this.textCount,
    required this.polygonCount,
    required this.lineCount,
    required this.bytes,
  });

  final bool hasText;
  final int pathCount;
  final int textCount;
  final int polygonCount;
  final int lineCount;
  final int bytes;

  String get summary =>
      '${hasText ? "含 <text>（文字未转 path）" : "无 <text>"}'
      ' · path $pathCount · text $textCount · polygon $polygonCount'
      ' · line $lineCount · ${(bytes / 1024).toStringAsFixed(1)}KB';
}
