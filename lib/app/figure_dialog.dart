import 'dart:typed_data';

import 'package:flutter/material.dart';

import '../figures/figure_renderer.dart';
import '../figures/figure_store.dart';
import '../figures/function_spec.dart';
import '../figures/js_figure_host.dart';
import '../profiles/paper_profile.dart';

/// 插入函数图像后返回给输入页的结果。
class FigureInsertResult {
  const FigureInsertResult({required this.id, required this.png});

  final String id;
  final Uint8List png;
}

/// 打开「插入函数图像」底部弹窗；用户确认插入时返回新图形，取消返回 null。
Future<FigureInsertResult?> showFigureDialog(
  BuildContext context, {
  required FigureStore store,
  required PaperProfile profile,
}) =>
    showModalBottomSheet<FigureInsertResult>(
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
  final JsFigureHost _host = JsFigureHost();
  final TextEditingController _expressions =
      TextEditingController(text: 'x^2-2');
  final TextEditingController _name = TextEditingController();
  final TextEditingController _xMin = TextEditingController(text: '-6');
  final TextEditingController _xMax = TextEditingController(text: '6');

  Uint8List? _png;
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

  Future<void> _generate() async {
    setState(() {
      _busy = true;
      _error = null;
      _info = null;
      _png = null;
    });
    try {
      final double xMin = double.tryParse(_xMin.text.trim()) ?? -6;
      final double xMax = double.tryParse(_xMax.text.trim()) ?? 6;
      final FunctionSpec spec = buildFunctionSpec(
        expressions: _lines,
        xMin: xMin,
        xMax: xMax,
      );
      final FigureRenderResult result = await _host.render(
        jessieCode: spec.jessieCode,
        widthPx: widget.profile.figureDisplayWidthPx,
        boundingBox: spec.boundingbox,
      );
      if (!mounted) return;
      setState(() {
        _busy = false;
        if (result.ok) {
          _png = result.png;
          _info = '栅格化完成 · ${result.elapsedMs}ms · '
              '${widget.profile.figureDisplayWidthPx} 点宽';
        } else {
          _error = result.error;
        }
      });
    } catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        // 表达式校验失败走这里：ArgumentError 的文案是中文，直接显示。
        _error = error is ArgumentError ? '${error.message}' : '$error';
      });
    }
  }

  Future<void> _insert() async {
    final Uint8List? png = _png;
    if (png == null) return;
    setState(() => _busy = true);
    try {
      final String id = nextFigureId(await widget.store.list());
      final List<String> lines = _lines;
      final String name = _name.text.trim().isEmpty
          ? (lines.length == 1 ? 'y=${lines.first}' : '${lines.length} 条曲线')
          : _name.text.trim();
      final double xMin = double.tryParse(_xMin.text.trim()) ?? -6;
      final double xMax = double.tryParse(_xMax.text.trim()) ?? 6;
      final FunctionSpec spec =
          buildFunctionSpec(expressions: lines, xMin: xMin, xMax: xMax);
      await widget.store.save(
        FigureEntry(
          id: id,
          name: name,
          kind: 'function',
          boundingbox: spec.boundingbox,
          jessieCode: spec.jessieCode,
          png: png,
        ),
      );
      if (!mounted) return;
      Navigator.of(context).pop(FigureInsertResult(id: id, png: png));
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
                    onPressed: (_busy || _png == null) ? null : _insert,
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
                style: theme.textTheme.bodySmall
                    ?.copyWith(color: theme.colorScheme.error),
              ),
            ],
            if (_png != null) ...<Widget>[
              const SizedBox(height: 12),
              Container(
                color: Colors.grey.shade100,
                padding: const EdgeInsets.all(8),
                child: Image.memory(_png!, fit: BoxFit.contain),
              ),
            ],
          ],
        ),
      ),
    );
  }
}
