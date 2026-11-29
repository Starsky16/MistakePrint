import 'dart:async';
import 'dart:convert';
import 'dart:ui' show Color;

import 'package:webview_flutter/webview_flutter.dart';

import 'figure_renderer.dart';

/// JSXGraph 宿主：在离屏 WebView 里建板、栅格化并把 PNG 取回来。
///
/// 设计要点：
/// - 页面与脚本全部来自随包资产，**不联网**；
/// - 与 Dart 的接口是 `window.renderFigure(config, token)`，结果经 `FlutterHost`
///   通道异步回到这里（不能用返回值：Chrome 的 `evaluateJavascript` 不等待 Promise）；
/// - 渲染失败一律转成中文错误，不抛给 UI。
class JsFigureHost {
  WebViewController? _controller;
  bool _ready = false;
  final Completer<void> _loadCompleter = Completer<void>();

  /// 等待中的请求：token → 结果回调。
  final Map<String, Completer<FigureHostReply>> _pending =
      <String, Completer<FigureHostReply>>{};

  int _seq = 0;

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
          onMessageReceived: _onHostMessage,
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
      final String text = _unwrap(raw);
      if (text.contains('ready') && !text.contains('not-ready')) {
        _ready = true;
        return;
      }
      await Future<void>.delayed(const Duration(milliseconds: 150));
    }
    throw StateError('JSXGraph 宿主页未就绪（hostReady 超时）');
  }

  /// 渲染一张函数图（或任意 JessieCode）并取回 PNG。
  ///
  /// [widthPx] 是目标打印点数（1 像素 = 1 打印点），[boundingBox] 形如 `-5,5,5,-5`。
  Future<FigureRenderResult> render({
    required String jessieCode,
    required int widthPx,
    String boundingBox = '-5,5,5,-5',
    bool axis = true,
    Duration timeout = const Duration(seconds: 20),
  }) async {
    final Stopwatch watch = Stopwatch()..start();
    String? token;
    try {
      await ensureLoaded();
      token = 'fig${_seq++}';
      final Completer<FigureHostReply> completer = Completer<FigureHostReply>();
      _pending[token] = completer;

      final String config = jsonEncode(<String, Object>{
        'boundingbox': boundingBox,
        'axis': axis,
        'jessieCode': jessieCode,
        'widthPx': widthPx,
      });
      // 参数是 JSON 字面量，token 是纯字母数字：直接内联，不引入转义风险。
      await _controller!.runJavaScript(
        'window.renderFigure($config, ${jsonEncode(token)});',
      );

      final FigureHostReply reply = await completer.future.timeout(
        timeout,
        onTimeout: () => const FigureHostReply(error: '题图渲染超时'),
      );
      watch.stop();
      if (!reply.ok) {
        return FigureRenderResult(
          error: reply.error,
          elapsedMs: watch.elapsedMilliseconds,
          stat: reply.stat,
        );
      }
      return FigureRenderResult(
        png: reply.png,
        elapsedMs: watch.elapsedMilliseconds,
        stat: reply.stat,
      );
    } catch (e) {
      watch.stop();
      return FigureRenderResult(error: '$e', elapsedMs: watch.elapsedMilliseconds);
    } finally {
      // 超时或抛异常时把没等到回执的请求摘掉，避免 Map 无限增长。
      if (token != null) _pending.remove(token);
    }
  }

  void _onHostMessage(JavaScriptMessage message) {
    final Object? decoded;
    try {
      decoded = jsonDecode(message.message);
    } on FormatException {
      return;
    }
    if (decoded is! Map) return;
    final Object? token = decoded['token'];
    if (token is! String) return;
    final Completer<FigureHostReply>? completer = _pending.remove(token);
    if (completer == null || completer.isCompleted) return;
    completer.complete(parseHostReply(message.message));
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
        } on FormatException {
          // 不是合法 JSON 字符串就按原样返回
        }
      }
      return raw;
    }
    return raw.toString();
  }
}
