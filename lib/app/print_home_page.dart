import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:path_provider/path_provider.dart';

import '../figures/figure_import_service.dart';
import '../figures/figure_store.dart';
import '../profiles/paper_profile.dart';
import '../render/offscreen/print_renderer.dart';
import '../share/gallery_store.dart';
import '../share/media_picker.dart';
import '../state/app_prefs.dart';
import '../state/profile_controller.dart';
import 'app_version.dart';
import 'figure_dialog.dart';
import 'input_page.dart';

/// 首页最多显示几张「最近生成」。
const int kRecentPreviewCount = 6;

/// 打印 tab：先告诉用户「能打什么」，而不是直接甩一个空输入框。
///
/// 主路径是「粘贴题干 → 出图 → 分享」，所以它占最大一块；题图与相册是补充入口，
/// 生成过的图在下面横滑回看，点「查看全部」跳到图库 tab。
class PrintHomePage extends StatefulWidget {
  const PrintHomePage({
    super.key,
    required this.onOpenGallery,
    this.renderer = const PrintRenderer(),
    this.prefsStore = const AppPrefsStore(),
    this.galleryStore = const GalleryStore(),
    this.figureStoreProvider,
    this.pickImage = pickImageBytes,
  });

  /// 切到图库 tab（由外壳注入，避免首页自己管导航）。
  final VoidCallback onOpenGallery;

  final PrintRenderer renderer;
  final AppPrefsStore prefsStore;
  final GalleryStore galleryStore;
  final Future<FigureStore> Function()? figureStoreProvider;

  /// 选图实现，测试注入假实现。
  final Future<Uint8List?> Function() pickImage;

  @override
  State<PrintHomePage> createState() => _PrintHomePageState();
}

class _PrintHomePageState extends State<PrintHomePage> {
  List<GalleryImage> _recent = const <GalleryImage>[];
  Map<String, Uint8List> _thumbs = const <String, Uint8List>{};
  bool _loading = true;
  FigureStore? _figures;

  @override
  void initState() {
    super.initState();
    _refreshRecent();
  }

  Future<void> _refreshRecent() async {
    try {
      final List<GalleryImage> all = await widget.galleryStore.list();
      final List<GalleryImage> recent = all.take(kRecentPreviewCount).toList();
      final Map<String, Uint8List> thumbs = <String, Uint8List>{};
      for (final GalleryImage image in recent) {
        try {
          thumbs[image.uri] = await widget.galleryStore.readBytes(image.uri);
        } on Exception {
          // 单张读不出来就不显示缩略图，不影响列表本身。
        }
      }
      if (!mounted) return;
      setState(() {
        _recent = recent;
        _thumbs = thumbs;
        _loading = false;
      });
    } on Exception {
      if (!mounted) return;
      setState(() => _loading = false);
    }
  }

  Future<FigureStore> _figureStore() async {
    final FigureStore? cached = _figures;
    if (cached != null) return cached;
    final FigureStore store = widget.figureStoreProvider != null
        ? await widget.figureStoreProvider!()
        : FigureStore(root: await getApplicationSupportDirectory());
    _figures = store;
    return store;
  }

  /// 进写题页；回来后刷新「最近生成」（可能刚出了一张）。
  Future<void> _openEditor() async {
    await Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (BuildContext context) => InputPage(
          renderer: widget.renderer,
          prefsStore: widget.prefsStore,
          galleryStore: widget.galleryStore,
          figureStoreProvider: widget.figureStoreProvider,
        ),
      ),
    );
    if (!mounted) return;
    await _refreshRecent();
  }

  /// 加一张函数图到题图库。
  ///
  /// 从首页进来时没有正文可插，所以只是入库；写题时用提示里的 `[[figN]]` 引用。
  Future<void> _addFunctionFigure() async {
    final PaperProfile profile = ProfileScope.of(context).profile;
    final FigureStore store = await _figureStore();
    if (!mounted) return;
    final FigureInsertResult? result = await showFigureDialog(
      context,
      store: store,
      profile: profile,
    );
    if (result == null || !mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text('已存进题图库 ${result.id}，写题时用 [[${result.id}]] 引用'),
      ),
    );
  }

  /// 从相册加一张图到题图库（首页快捷入口，不切 tab）。
  Future<void> _addFromGallery() async {
    try {
      final Uint8List? bytes = await widget.pickImage();
      if (!mounted || bytes == null) return;
      final ImportedFigureResult? result = await importImageToStore(
        await _figureStore(),
        bytes,
      );
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            result == null
                ? '这张图解码不出来，换一张试试'
                : '已加进题图库 ${result.id}，写题时用 [[${result.id}]] 引用',
          ),
        ),
      );
    } on MediaPickException catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('${error.message}')),
      );
    } on Exception catch (error) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('导入失败：$error')),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    return Scaffold(
      appBar: AppBar(title: const Text(kAppName)),
      body: RefreshIndicator(
        onRefresh: _refreshRecent,
        child: ListView(
          padding: const EdgeInsets.fromLTRB(16, 12, 16, 24),
          children: <Widget>[
            _PrimaryCard(
              icon: Icons.edit_note,
              title: '粘贴题干出图',
              subtitle: '支持 LaTeX 公式，出 1 位位图后分享给喵喵机',
              onTap: _openEditor,
            ),
            const SizedBox(height: 12),
            Row(
              children: <Widget>[
                Expanded(
                  child: _SecondaryCard(
                    icon: Icons.show_chart,
                    title: '函数图像',
                    subtitle: '表达式现画',
                    onTap: _addFunctionFigure,
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: _SecondaryCard(
                    icon: Icons.add_photo_alternate_outlined,
                    title: '从相册加图',
                    subtitle: '作为题图插入',
                    onTap: _addFromGallery,
                  ),
                ),
              ],
            ),
            const SizedBox(height: 24),
            Row(
              children: <Widget>[
                Text('最近生成', style: theme.textTheme.titleSmall),
                const Spacer(),
                if (_recent.isNotEmpty)
                  TextButton(
                    onPressed: widget.onOpenGallery,
                    child: const Text('查看全部'),
                  ),
              ],
            ),
            const SizedBox(height: 8),
            _recentSection(theme),
          ],
        ),
      ),
    );
  }

  Widget _recentSection(ThemeData theme) {
    if (_loading) {
      return const Padding(
        padding: EdgeInsets.symmetric(vertical: 24),
        child: Center(child: CircularProgressIndicator()),
      );
    }
    if (_recent.isEmpty) {
      return Padding(
        padding: const EdgeInsets.symmetric(vertical: 24),
        child: Center(
          child: Text(
            '还没有输出图片',
            style: theme.textTheme.bodySmall?.copyWith(
              color: theme.colorScheme.onSurfaceVariant,
            ),
          ),
        ),
      );
    }
    return SizedBox(
      height: 132,
      child: ListView.separated(
        scrollDirection: Axis.horizontal,
        itemCount: _recent.length,
        separatorBuilder: (_, _) => const SizedBox(width: 10),
        itemBuilder: (BuildContext context, int index) {
          final GalleryImage image = _recent[index];
          final Uint8List? bytes = _thumbs[image.uri];
          return InkWell(
            onTap: widget.onOpenGallery,
            borderRadius: BorderRadius.circular(10),
            child: SizedBox(
              width: 96,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Expanded(
                    child: Container(
                      width: double.infinity,
                      decoration: BoxDecoration(
                        color: Colors.white,
                        border: Border.all(color: theme.dividerColor),
                        borderRadius: BorderRadius.circular(10),
                      ),
                      padding: const EdgeInsets.all(4),
                      child: bytes == null
                          ? const Icon(Icons.image_not_supported_outlined)
                          : Image.memory(
                              bytes,
                              fit: BoxFit.contain,
                              filterQuality: FilterQuality.none,
                            ),
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(
                    image.name,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: theme.textTheme.labelSmall,
                  ),
                ],
              ),
            ),
          );
        },
      ),
    );
  }
}

/// 主入口卡片：整块可点。
class _PrimaryCard extends StatelessWidget {
  const _PrimaryCard({
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.onTap,
  });

  final IconData icon;
  final String title;
  final String subtitle;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    return Card(
      margin: EdgeInsets.zero,
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.all(18),
          child: Row(
            children: <Widget>[
              Icon(icon, size: 36, color: theme.colorScheme.primary),
              const SizedBox(width: 16),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(title, style: theme.textTheme.titleMedium),
                    const SizedBox(height: 4),
                    Text(subtitle, style: theme.textTheme.bodySmall),
                  ],
                ),
              ),
              const Icon(Icons.chevron_right),
            ],
          ),
        ),
      ),
    );
  }
}

/// 补充入口卡片：图标 + 标题，点不了时变灰。
class _SecondaryCard extends StatelessWidget {
  const _SecondaryCard({
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.onTap,
  });

  final IconData icon;
  final String title;
  final String subtitle;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final bool enabled = onTap != null;
    return Card(
      margin: EdgeInsets.zero,
      clipBehavior: Clip.antiAlias,
      child: InkWell(
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.all(14),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Icon(
                icon,
                size: 26,
                color: enabled
                    ? theme.colorScheme.primary
                    : theme.disabledColor,
              ),
              const SizedBox(height: 10),
              Text(
                title,
                style: theme.textTheme.titleSmall?.copyWith(
                  color: enabled ? null : theme.disabledColor,
                ),
              ),
              const SizedBox(height: 2),
              Text(subtitle, style: theme.textTheme.labelSmall),
            ],
          ),
        ),
      ),
    );
  }
}
