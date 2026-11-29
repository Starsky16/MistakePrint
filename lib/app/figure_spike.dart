import 'dart:typed_data';

import 'package:flutter/material.dart';

import '../figures/figure_renderer.dart';
import '../figures/function_spec.dart';
import '../figures/js_figure_host.dart';
import '../profiles/paper_profile.dart';
import '../render/offscreen/print_renderer.dart';
import '../state/profile_controller.dart';

/// 题图管线探针页：一次性验证「表达式 → JessieCode → WebView 栅格化 PNG →
/// 离屏 1-bit 出图」整条链路，结论直接显示在页面上，便于截图存档。
///
/// 只在开发者模式出现。第一期的 Task 0 结论（SVG 里是 `<text>`、flutter_svg 丢字）
/// 见 `tool/jsxgraph_spike/README.md`；这一页验证的是改道后的 PNG 管线。
Future<void> showFigureSpike(BuildContext context) async {
  await Navigator.of(context).push<void>(
    MaterialPageRoute<void>(builder: (_) => const FigureSpikePage()),
  );
}

class FigureSpikePage extends StatefulWidget {
  const FigureSpikePage({super.key});

  @override
  State<FigureSpikePage> createState() => _FigureSpikePageState();
}

class _FigureSpikePageState extends State<FigureSpikePage> {
  final JsFigureHost _host = JsFigureHost();

  /// 三条曲线 + 一条虚线，覆盖「多函数 / 隐式乘号 / 虚线区分」。
  static const List<String> _expressions = <String>['x^2/2-1', '2x', 'sin(x)'];

  Uint8List? _figurePng;
  Uint8List? _printPng;
  String? _error;
  final List<String> _lines = <String>[];

  bool _running = false;

  Future<void> _run() async {
    setState(() {
      _running = true;
      _error = null;
      _figurePng = null;
      _printPng = null;
      _lines.clear();
    });

    final PaperProfile profile = ProfileScope.of(context).profile;
    final int widthPx = profile.figureDisplayWidthPx;

    try {
      final FunctionSpec spec = buildFunctionSpec(
        expressions: _expressions,
        xMin: -6,
        xMax: 6,
      );
      _add('① 表达式编译完成：${spec.jessieCode.split('\n').length} 条曲线，'
          '板框 ${spec.boundingbox}');

      final FigureRenderResult result = await _host.render(
        jessieCode: spec.jessieCode,
        widthPx: widthPx,
        boundingBox: spec.boundingbox,
      );
      if (!mounted) return;
      if (!result.ok) {
        setState(() {
          _running = false;
          _error = '宿主渲染失败：${result.error}';
        });
        return;
      }
      final Uint8List png = result.png!;
      _add('② 宿主栅格化完成：${result.elapsedMs}ms · ${png.length} B（PNG）'
          ' · $widthPx 点宽');
      if (result.stat != null) _add('   SVG 结构：${result.stat!.summary}');

      // 第三步：直接喂给离屏管线，验证「题图块能出墨」且链路不依赖 flutter_svg。
      final Stopwatch watch = Stopwatch()..start();
      final PrintImage image = await const PrintRenderer().render(
        '如图 [[fig1]] 所示。',
        profile,
        figures: <String, Uint8List>{'fig1': png},
      );
      watch.stop();
      _add('③ 离屏出图完成：${image.width}×${image.height} · '
          '黑点 ${image.blackDots}（${(image.blackRatio * 100).toStringAsFixed(2)}%）'
          ' · 总耗时 ${watch.elapsedMilliseconds}ms');

      if (!mounted) return;
      setState(() {
        _running = false;
        _figurePng = png;
        _printPng = image.png;
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _running = false;
        _error = '$error';
      });
    }
  }

  void _add(String line) {
    if (!mounted) return;
    setState(() => _lines.add(line));
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('题图管线探针')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: <Widget>[
          FilledButton(
            onPressed: _running ? null : _run,
            child: Text(_running ? '运行中…' : '运行探针（表达式 → PNG → 1-bit）'),
          ),
          const SizedBox(height: 8),
          Text('表达式：${_expressions.join(' / ')}',
              style: Theme.of(context).textTheme.bodySmall),
          const SizedBox(height: 12),
          for (final String line in _lines)
            Padding(
              padding: const EdgeInsets.only(bottom: 4),
              child: Text(line, style: Theme.of(context).textTheme.bodySmall),
            ),
          if (_error != null)
            Text(
              _error!,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          if (_figurePng != null) ...<Widget>[
            const SizedBox(height: 16),
            Text('宿主栅格化结果（PNG，供预览）'),
            const SizedBox(height: 4),
            Container(
              color: Colors.grey.shade100,
              padding: const EdgeInsets.all(8),
              child: Image.memory(_figurePng!, fit: BoxFit.contain),
            ),
          ],
          if (_printPng != null) ...<Widget>[
            const SizedBox(height: 16),
            const Text('离屏 1-bit 出图（仿真打印结果）'),
            const SizedBox(height: 4),
            Container(
              color: Colors.grey.shade100,
              padding: const EdgeInsets.all(8),
              child: Image.memory(_printPng!, fit: BoxFit.contain),
            ),
          ],
        ],
      ),
    );
  }
}
