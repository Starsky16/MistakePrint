import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_svg/flutter_svg.dart';

import '../figures/figure_spec.dart';
import '../figures/figure_store.dart';
import '../figures/svg_bounds.dart';

/// 给 AI 的提示词：把它复制过去，拿回来的就是能直接用的 SVG。
///
/// 这几条不是随便列的，每一条都对应一个渲染器的真实限制：
/// - 只说「画个图」时 AI 常给 TikZ / Python，我们渲染不了；
/// - `<text>` 不写 `font-family` 会变成方块（虽然入口会兜底补，但明示更稳）；
/// - `<style>` 和外部资源在离屏管线里不生效；
/// - 线宽超过 2 点在 203dpi 热敏纸上会糊成一坨。
const String kSvgPrompt = '''
请用 SVG 画这道题的图，严格遵守：
1. 只用这些图元：line、polyline、polygon、circle、ellipse、path、rect、text
2. 所有 <text> 必须带 font-family="NotoSansSC"
3. 根元素写 viewBox，宽度 300 左右；图形不要超出 viewBox
4. 颜色只用 black，stroke-width 用 1 或 1.5
5. 虚线用 stroke-dasharray="6,4"
6. 不要写 <style>、不要引用外部资源、不要用 <image>
7. 直接输出完整 SVG 代码，不要加解释''';

/// 打开「粘贴 SVG 图」弹窗；添加成功返回新题图 id，取消返回 null。
Future<String?> showSvgFigureDialog(
  BuildContext context, {
  required FigureStore store,
}) => showModalBottomSheet<String>(
  context: context,
  isScrollControlled: true,
  builder: (BuildContext context) => _SvgFigureDialog(store: store),
);

class _SvgFigureDialog extends StatefulWidget {
  const _SvgFigureDialog({required this.store});

  final FigureStore store;

  @override
  State<_SvgFigureDialog> createState() => _SvgFigureDialogState();
}

class _SvgFigureDialogState extends State<_SvgFigureDialog> {
  final TextEditingController _source = TextEditingController();
  final TextEditingController _name = TextEditingController();
  String? _error;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    _source.addListener(_refresh);
  }

  @override
  void dispose() {
    _source.dispose();
    _name.dispose();
    super.dispose();
  }

  void _refresh() => setState(() => _error = null);

  /// 当前输入是否像一段 SVG。宽松判断：只要出现 `<svg` 就试渲染。
  bool get _looksLikeSvg =>
      _source.text.toLowerCase().contains('<svg');

  /// 常见「不是 SVG」的输入，给出可照做的提示。
  String? get _formatHint {
    final String text = _source.text;
    if (text.trim().isEmpty) return null;
    if (_looksLikeSvg) return null;
    if (text.contains('tikzpicture')) {
      return '这是 LaTeX/TikZ 格式。请让 AI 改成 SVG：直接说「用 SVG 画，不要用 TikZ」';
    }
    if (text.contains('matplotlib') || text.contains('plt.')) {
      return '这是 Python 绘图代码。请让 AI 直接给出 SVG 代码';
    }
    if (text.contains('```') && !_looksLikeSvg) {
      return '这段代码里没有 <svg>。请让 AI 重新生成，确保输出的是 SVG';
    }
    return '没有找到 <svg>。请让 AI 输出 SVG 代码';
  }

  Future<void> _add() async {
    final String source = _source.text.trim();
    if (!_looksLikeSvg) {
      setState(() => _error = '请先粘贴一段 SVG 代码（要以 <svg 开头）');
      return;
    }
    setState(() => _busy = true);
    try {
      final String id = nextFigureId(await widget.store.list());
      // 入库前先归一化：扩完 viewBox 再读尺寸，否则存的宽高比和实际画的不一致。
      final String normalized = normalizeSvgViewBox(
        ensureSvgFontFamily(source),
      );
      final (int width, int height) = svgViewBoxSize(normalized);
      final String name = _name.text.trim().isEmpty
          ? '图 $id'
          : _name.text.trim();
      await widget.store.save(
        FigureEntry(
          id: id,
          name: name,
          spec: SvgSpec(
            source: normalized,
            width: width,
            height: height,
          ),
        ),
      );
      if (!mounted) return;
      Navigator.of(context).pop(id);
    } on Exception catch (error) {
      if (!mounted) return;
      setState(() {
        _busy = false;
        _error = '保存失败：$error';
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final String? hint = _formatHint;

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
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Row(
              children: <Widget>[
                Text('粘贴 SVG 图', style: theme.textTheme.titleMedium),
                const Spacer(),
                TextButton.icon(
                  onPressed: () async {
                    await Clipboard.setData(
                      const ClipboardData(text: kSvgPrompt),
                    );
                    if (!context.mounted) return;
                    ScaffoldMessenger.of(context).showSnackBar(
                      const SnackBar(content: Text('提示词已复制，发给 AI 要图')),
                    );
                  },
                  icon: const Icon(Icons.copy_all, size: 18),
                  label: const Text('复制提示词'),
                ),
              ],
            ),
            const SizedBox(height: 4),
            Text(
              '让 AI 按提示词画图，把返回的 SVG 代码粘到这里。',
              style: theme.textTheme.bodySmall,
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _source,
              maxLines: 8,
              minLines: 4,
              style: const TextStyle(fontFamily: 'monospace', fontSize: 12),
              decoration: const InputDecoration(
                border: OutlineInputBorder(),
                labelText: 'SVG 代码',
                hintText: '<svg xmlns="..." viewBox="0 0 300 200">…</svg>',
              ),
            ),
            const SizedBox(height: 8),
            TextField(
              controller: _name,
              decoration: const InputDecoration(
                border: OutlineInputBorder(),
                labelText: '名称（可选）',
              ),
            ),
            if (hint != null) ...<Widget>[
              const SizedBox(height: 8),
              Text(
                hint,
                style: theme.textTheme.bodySmall?.copyWith(
                  color: theme.colorScheme.error,
                ),
              ),
            ],
            if (_looksLikeSvg) ...<Widget>[
              const SizedBox(height: 12),
              Container(
                color: Colors.white,
                padding: const EdgeInsets.all(8),
                width: double.infinity,
                height: 180,
                child: SvgPicture.string(
                  ensureSvgFontFamily(_source.text),
                  fit: BoxFit.contain,
                ),
              ),
            ],
            const SizedBox(height: 12),
            Row(
              children: <Widget>[
                Expanded(
                  child: OutlinedButton(
                    onPressed: _busy
                        ? null
                        : () => Navigator.of(context).pop(),
                    child: const Text('取消'),
                  ),
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: FilledButton(
                    onPressed: (_busy || !_looksLikeSvg) ? null : _add,
                    child: Text(_busy ? '保存中…' : '添加'),
                  ),
                ),
              ],
            ),
            if (_error != null) ...<Widget>[
              const SizedBox(height: 8),
              Text(
                _error!,
                style: theme.textTheme.bodySmall?.copyWith(
                  color: theme.colorScheme.error,
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}
