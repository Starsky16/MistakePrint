import 'package:flutter/material.dart';

import '../figures/figure_spec.dart';
import '../figures/figure_store.dart';
import '../figures/function_plot.dart';
import '../figures/function_spec.dart';
import '../profiles/paper_profile.dart';

/// 插入函数图像后返回给输入页的结果。
class FigureInsertResult {
  const FigureInsertResult({required this.id});

  final String id;
}

/// 打开「插入函数图像」底部弹窗；用户确认插入时返回新图形 id，取消返回 null。
Future<FigureInsertResult?> showFigureDialog(
  BuildContext context, {
  required FigureStore store,
  required PaperProfile profile,
}) => showModalBottomSheet<FigureInsertResult>(
  context: context,
  isScrollControlled: true,
  builder: (BuildContext context) =>
      _FigureDialog(store: store, profile: profile),
);

class _FigureDialog extends StatefulWidget {
  const _FigureDialog({required this.store, required this.profile});

  final FigureStore store;
  final PaperProfile profile;

  @override
  State<_FigureDialog> createState() => _FigureDialogState();
}

class _FigureDialogState extends State<_FigureDialog> {
  final TextEditingController _expressions = TextEditingController(
    text: 'x^2-2',
  );
  final TextEditingController _name = TextEditingController();
  final TextEditingController _xMin = TextEditingController(text: '-6');
  final TextEditingController _xMax = TextEditingController(text: '6');

  /// 当前预览用的规格；空表示还没生成或输入有错。
  FunctionFigure? _figure;
  String? _error;
  String? _info;
  bool _busy = false;

  @override
  void dispose() {
    _expressions.dispose();
    _name.dispose();
    _xMin.dispose();
    _xMax.dispose();
    super.dispose();
  }

  List<String> get _lines => _expressions.text
      .split('\n')
      .map((String line) => line.trim())
      .where((String line) => line.isNotEmpty)
      .toList();

  /// 预览：纯 Dart 现画，不联网、不进 WebView，因此点一下就能出结果。
  void _generate() {
    setState(() {
      _busy = true;
      _error = null;
      _info = null;
      _figure = null;
    });
    try {
      final FunctionFigure figure = buildFunctionFigure(
        expressions: _lines,
        xMin: double.tryParse(_xMin.text.trim()) ?? -6,
        xMax: double.tryParse(_xMax.text.trim()) ?? 6,
      );
      setState(() {
        _busy = false;
        _figure = figure;
        _info = '绘制完成 · ${widget.profile.figureDisplayWidthPx} 点宽';
      });
    } catch (error) {
      setState(() {
        _busy = false;
        // 表达式校验失败走这里：ArgumentError 的文案是中文，直接显示。
        _error = error is ArgumentError ? '${error.message}' : '$error';
      });
    }
  }

  Future<void> _insert() async {
    final FunctionFigure? figure = _figure;
    if (figure == null) return;
    setState(() => _busy = true);
    try {
      final String id = nextFigureId(await widget.store.list());
      final String name = _name.text.trim().isEmpty
          ? figure.label
          : _name.text.trim();
      await widget.store.save(
        FigureEntry(id: id, name: name, spec: FunctionSpec(figure)),
      );
      if (!mounted) return;
      Navigator.of(context).pop(FigureInsertResult(id: id));
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = '$error';
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final FunctionFigure? figure = _figure;
    return Padding(
      padding: EdgeInsets.only(
        left: 16,
        right: 16,
        top: 16,
        bottom: MediaQuery.of(context).viewInsets.bottom + 16,
      ),
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: <Widget>[
            Text('插入函数图像', style: theme.textTheme.titleMedium),
            const SizedBox(height: 8),
            Text(
              '每行一条 y=f(x)，最多 4 条（第一条实线，其余虚线）。'
              '支持 sin/cos/tan/sqrt/abs/exp/log/ln，变量只能用 x。',
              style: theme.textTheme.bodySmall,
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _expressions,
              maxLines: 3,
              minLines: 2,
              decoration: const InputDecoration(
                border: OutlineInputBorder(),
                labelText: '表达式',
                hintText: 'x^2-2\n2x+1',
              ),
            ),
            const SizedBox(height: 8),
            Row(
              children: <Widget>[
                Expanded(
                  child: TextField(
                    controller: _xMin,
                    keyboardType: TextInputType.number,
                    decoration: const InputDecoration(
                      border: OutlineInputBorder(),
                      labelText: 'x 最小',
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: TextField(
                    controller: _xMax,
                    keyboardType: TextInputType.number,
                    decoration: const InputDecoration(
                      border: OutlineInputBorder(),
                      labelText: 'x 最大',
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 8),
            TextField(
              controller: _name,
              decoration: const InputDecoration(
                border: OutlineInputBorder(),
                labelText: '名称（可选，列表里显示）',
              ),
            ),
            const SizedBox(height: 12),
            Row(
              children: <Widget>[
                Expanded(
                  child: OutlinedButton(
                    onPressed: _busy ? null : _generate,
                    child: Text(_busy ? '处理中…' : '生成预览'),
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: FilledButton(
                    onPressed: (_busy || figure == null) ? null : _insert,
                    child: const Text('插入'),
                  ),
                ),
              ],
            ),
            if (_info != null) ...<Widget>[
              const SizedBox(height: 8),
              Text(_info!, style: theme.textTheme.bodySmall),
            ],
            if (_error != null) ...<Widget>[
              const SizedBox(height: 8),
              Text(
                _error!,
                style: theme.textTheme.bodySmall?.copyWith(
                  color: theme.colorScheme.error,
                ),
              ),
            ],
            if (figure != null) ...<Widget>[
              const SizedBox(height: 12),
              Container(
                color: Colors.grey.shade100,
                padding: const EdgeInsets.all(8),
                child: Center(
                  child: FunctionPlotView(
                    figure: figure,
                    width: widget.profile.figureDisplayWidthPx.toDouble(),
                  ),
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}
