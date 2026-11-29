import 'package:flutter/material.dart';
import 'package:flutter_svg/flutter_svg.dart';

import '../figures/js_figure_host.dart';

/// 题图管线 Task 0 探针：验证 JSXGraph 能否在 Android WebView 里出图、
/// 导出的 SVG 是否含 `<text>`、flutter_svg 能否渲染它。
///
/// 只在开发者模式出现；结论直接显示在页面上，便于截图存档。
Future<void> showFigureSpike(BuildContext context) async {
  await Navigator.of(context).push<void>(
    MaterialPageRoute<void>(builder: (_) => const _FigureSpikePage()),
  );
}

class _FigureSpikePage extends StatefulWidget {
  const _FigureSpikePage();

  @override
  State<_FigureSpikePage> createState() => _FigureSpikePageState();
}

class _FigureSpikePageState extends State<_FigureSpikePage> {
  final JsFigureHost _host = JsFigureHost();
  FigureRenderResult? _result;
  SvgTextProbe? _probe;
  String? _status;
  bool _running = false;

  /// 一个覆盖“曲线 + 几何 + 文本标注”的最小用例。
  static const String _jessie = '''
A = point(-2,0);
B = point(2,0);
C = point(0,3);
seg1 = segment(A,B);
seg2 = segment(B,C);
seg3 = segment(C,A);
c1 = circle(A,B);
f = functiongraph(x^2/2-1);
t1 = text(-3.4,3.4,'抛物线');
t2 = text(1.2,2.2,'C');
''';

  Future<void> _run() async {
    setState(() {
      _running = true;
      _status = '渲染中…';
      _result = null;
      _probe = null;
    });
    final FigureRenderResult result =
        await _host.render(jessieCode: _jessie, boundingBox: '-4,4,4,-4');
    if (!mounted) return;
    setState(() {
      _running = false;
      _result = result;
      if (result.ok) {
        _probe = JsFigureHost.probeSvgText(result.svg!);
        _status = '完成（${result.elapsedMs}ms）';
      } else {
        _status = '失败：${result.error}';
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final FigureRenderResult? result = _result;
    final SvgTextProbe? probe = _probe;
    return Scaffold(
      appBar: AppBar(title: const Text('题图管线探针')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: <Widget>[
          FilledButton(
            onPressed: _running ? null : _run,
            child: Text(_running ? '运行中…' : '运行探针（JSXGraph → SVG）'),
          ),
          const SizedBox(height: 12),
          if (_status != null) Text(_status!),
          if (probe != null) ...<Widget>[
            const SizedBox(height: 8),
            Text(probe.summary),
            const SizedBox(height: 4),
            Text(
              probe.hasText
                  ? '⚠️ 标注仍是 <text>：flutter_svg 渲染会缺字，需改由 Flutter 叠加标注'
                  : '✅ 标注已转 path：可直接交给 flutter_svg',
              style: TextStyle(
                color: probe.hasText ? Colors.orange.shade800 : Colors.green.shade800,
              ),
            ),
          ],
          const SizedBox(height: 16),
          if (result?.ok == true)
            Container(
              color: Colors.grey.shade100,
              padding: const EdgeInsets.all(8),
              child: SizedBox(
                height: 320,
                child: SvgPicture.string(
                  result!.svg!,
                  fit: BoxFit.contain,
                ),
              ),
            ),
          if (result != null && !result.ok)
            Text('SVG 生成失败：${result.error}'),
        ],
      ),
    );
  }
}
