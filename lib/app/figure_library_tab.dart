import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:path_provider/path_provider.dart';

import '../figures/figure_import_service.dart';
import '../figures/figure_spec.dart';
import '../figures/figure_store.dart';
import '../profiles/paper_profile.dart';
import '../share/media_picker.dart';
import '../state/profile_controller.dart';
import 'figure_dialog.dart';
import 'svg_dialog.dart';

/// 题图库 tab：管理「能插进正文的图」。
///
/// 两类图源并列：相册选来的位图、表达式现画的函数图。条目点一下复制引用文本，
/// 写题时粘到正文里就行。
class FigureLibraryTab extends StatefulWidget {
  const FigureLibraryTab({
    super.key,
    this.storeProvider,
    this.pickImage = pickImageBytes,
  });

  /// 题图库来源；默认走应用支持目录，测试注入临时目录。
  final Future<FigureStore> Function()? storeProvider;

  /// 选图实现，测试注入假实现以免碰平台通道。
  final Future<Uint8List?> Function() pickImage;

  @override
  State<FigureLibraryTab> createState() => _FigureLibraryTabState();
}

class _FigureLibraryTabState extends State<FigureLibraryTab> {
  FigureStore? _store;
  List<FigureEntry> _entries = const <FigureEntry>[];
  bool _loading = true;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    _refresh();
  }

  Future<FigureStore> _figureStore() async {
    final FigureStore? cached = _store;
    if (cached != null) return cached;
    final FigureStore store = widget.storeProvider != null
        ? await widget.storeProvider!()
        : FigureStore(root: await getApplicationSupportDirectory());
    _store = store;
    return store;
  }

  Future<void> _refresh() async {
    try {
      final List<FigureEntry> entries = await (await _figureStore()).listAll();
      if (!mounted) return;
      setState(() {
        _entries = entries;
        _loading = false;
      });
    } on Exception {
      if (!mounted) return;
      setState(() => _loading = false);
    }
  }

  void _toast(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> _addFromGallery() async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      final Uint8List? bytes = await widget.pickImage();
      if (!mounted) return;
      if (bytes == null) {
        // 用户取消：不是错误，安静退回去。
        setState(() => _busy = false);
        return;
      }
      final ImportedFigureResult? result = await importImageToStore(
        await _figureStore(),
        bytes,
      );
      if (!mounted) return;
      setState(() => _busy = false);
      if (result == null) {
        _toast('这张图解码不出来，换一张试试');
        return;
      }
      _toast('已加进题图库 ${result.id}，写题时用 [[${result.id}]] 引用');
      await _refresh();
    } on MediaPickException catch (error) {
      if (!mounted) return;
      setState(() => _busy = false);
      _toast('${error.message}');
    } on Exception catch (error) {
      if (!mounted) return;
      setState(() => _busy = false);
      _toast('导入失败：$error');
    }
  }

  Future<void> _addFunction() async {
    if (_busy) return;
    final PaperProfile profile = ProfileScope.of(context).profile;
    final FigureStore store = await _figureStore();
    if (!mounted) return;
    final FigureInsertResult? result = await showFigureDialog(
      context,
      store: store,
      profile: profile,
    );
    if (result == null || !mounted) return;
    _toast('已加进题图库 ${result.id}，写题时用 [[${result.id}]] 引用');
    await _refresh();
  }

  /// 粘贴 AI 生成的 SVG 几何图入库。
  Future<void> _addSvg() async {
    if (_busy) return;
    final FigureStore store = await _figureStore();
    if (!mounted) return;
    final String? id = await showSvgFigureDialog(context, store: store);
    if (id == null || !mounted) return;
    _toast('已加进题图库 $id，写题时用 [[$id]] 引用');
    await _refresh();
  }

  Future<void> _delete(FigureEntry entry) async {
    final bool? ok = await showDialog<bool>(
      context: context,
      builder: (BuildContext context) => AlertDialog(
        title: const Text('删除这张题图'),
        content: Text('正文里对 ${entry.reference} 的引用会变成占位框。'),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.of(context).pop(false),
            child: const Text('取消'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(context).pop(true),
            child: const Text('删除'),
          ),
        ],
      ),
    );
    if (ok != true || !mounted) return;
    await (await _figureStore()).delete(entry.id);
    await _refresh();
  }

  Future<void> _copyReference(FigureEntry entry) async {
    await Clipboard.setData(ClipboardData(text: entry.reference));
    _toast('已复制 ${entry.reference}，粘到题干里就能插图');
  }

  @override
  Widget build(BuildContext context) {
    return Column(
      children: <Widget>[
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 12, 16, 8),
          // 用 Wrap 而不是 Row：三个按钮在窄屏上会自动折行，不必压字号。
          child: Wrap(
            spacing: 8,
            runSpacing: 8,
            children: <Widget>[
              FilledButton.tonalIcon(
                onPressed: _busy ? null : _addFromGallery,
                icon: const Icon(Icons.photo_library_outlined),
                label: const Text('从相册加图'),
              ),
              FilledButton.tonalIcon(
                onPressed: _busy ? null : _addSvg,
                icon: const Icon(Icons.polyline),
                label: const Text('粘贴 SVG'),
              ),
              FilledButton.tonalIcon(
                onPressed: _busy ? null : _addFunction,
                icon: const Icon(Icons.show_chart),
                label: const Text('函数图像'),
              ),
            ],
          ),
        ),
        if (_busy) const LinearProgressIndicator(),
        Expanded(child: _body()),
      ],
    );
  }

  Widget _body() {
    if (_loading) return const Center(child: CircularProgressIndicator());
    if (_entries.isEmpty) {
      return const Center(child: Text('还没有题图素材'));
    }
    return ListView.builder(
      itemCount: _entries.length,
      itemBuilder: (BuildContext context, int index) {
        final FigureEntry entry = _entries[index];
        final IconData icon = switch (entry.spec) {
          RasterSpec() => Icons.image_outlined,
          SvgSpec() => Icons.polyline,
          FunctionSpec() => Icons.show_chart,
        };
        return ListTile(
          leading: Icon(icon),
          title: Text(entry.name),
          subtitle: Text('${entry.reference}  ·  点击复制引用'),
          trailing: IconButton(
            icon: const Icon(Icons.delete_outline),
            tooltip: '删除',
            onPressed: () => _delete(entry),
          ),
          onTap: () => _copyReference(entry),
        );
      },
    );
  }
}
