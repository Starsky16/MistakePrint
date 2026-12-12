import 'dart:async';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:path_provider/path_provider.dart';

import '../domain/input_preprocess.dart';
import '../domain/token.dart';
import '../domain/tokenizer.dart';
import '../figures/figure_images.dart';
import '../figures/figure_store.dart';
import '../profiles/paper_profile.dart';
import '../render/offscreen/offscreen_canvas.dart';
import '../render/offscreen/print_renderer.dart';
import '../share/gallery_store.dart';
import '../state/app_prefs.dart';
import '../state/profile_controller.dart';
import 'app_version.dart';
import 'figure_dialog.dart';
import 'preview_page.dart';
import 'settings_page.dart';

/// 出错时展示给用户的兜底样例（点一下就能出图，省得对着空输入框发呆）。
const String kSampleText =
    r'错题 1：已知 △ABC ≌ △DEF，∠A = 30°，AB // DE。'
    r'求 $\frac{AB}{DE}$ 的值。';

/// 首页：粘贴题干 → 出图 → 进预览页分享。
///
/// 默认参数就能直接出图；字号与细线在设置页调。
class InputPage extends StatefulWidget {
  const InputPage({
    super.key,
    this.renderer = const PrintRenderer(),
    this.prefsStore = const AppPrefsStore(),
    this.galleryStore = const GalleryStore(),
    this.figureStoreProvider,
  });

  /// 出图器，测试注入假实现以免真的跑离屏渲染。
  final PrintRenderer renderer;

  final AppPrefsStore prefsStore;

  /// 相册存储，测试注入假实现以免碰平台通道。
  final GalleryStore galleryStore;

  /// 题图库来源。默认走 path_provider 的应用支持目录；测试注入临时目录。
  final Future<FigureStore> Function()? figureStoreProvider;

  @override
  State<InputPage> createState() => _InputPageState();
}

class _InputPageState extends State<InputPage> {
  final TextEditingController _text = TextEditingController();

  bool _rendering = false;
  double _progress = 0;
  String _stage = '';
  String? _error;

  /// 界面偏好：提示条开关与输出模式，改哪一项都整份写回。
  AppPrefs _prefs = const AppPrefs();

  /// 输入框里是否有内容（只关心「空↔非空」这一次翻转，不必每次按键都重建）。
  bool _hasText = false;

  /// 预处理小结（「识别到 N 处公式」）。只在文字真的变了时才重建页面。
  String _summary = '';

  /// 题图库，懒加载一次。
  FigureStore? _figures;

  @override
  void initState() {
    super.initState();
    _text.addListener(_refreshSummary);
    unawaited(_loadPrefs());
  }

  @override
  void dispose() {
    _text.dispose();
    super.dispose();
  }

  /// 重算预处理小结；小结文字没变就不重建。
  void _refreshSummary() {
    final String text = _text.text.trim();
    final bool hasText = text.isNotEmpty;
    final String summary = hasText
        ? preprocess(text, mode: _prefs.outputMode).report.summaryLine
        : '';
    if (hasText == _hasText && summary == _summary) return;
    setState(() {
      _hasText = hasText;
      _summary = summary;
    });
  }

  Future<void> _loadPrefs() async {
    final AppPrefs prefs = await widget.prefsStore.load();
    if (!mounted) return;
    setState(() => _prefs = prefs);
    _refreshSummary();
  }

  /// 偏好只有一个来源：本页。
  Future<void> _savePrefs(AppPrefs next) async {
    setState(() => _prefs = next);
    await widget.prefsStore.save(next);
  }

  Future<void> _setMode(OutputMode mode) async {
    if (mode == _prefs.outputMode) return;
    await _savePrefs(_prefs.copyWith(outputMode: mode));
    _refreshSummary();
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

  /// 打开插入函数图像弹窗，成功后把 `[[figN]]` 插到光标处。
  Future<void> _insertFigure() async {
    final FigureStore store = await _figureStore();
    if (!mounted) return;
    final PaperProfile profile = ProfileScope.of(context).profile;
    final FigureInsertResult? result = await showFigureDialog(
      context,
      store: store,
      profile: profile,
    );
    if (result == null || !mounted) return;
    final TextSelection selection = _text.selection;
    final int cursor = selection.isValid ? selection.start : _text.text.length;
    final String reference = '[[${result.id}]]';
    _text.value = TextEditingValue(
      text: _text.text.replaceRange(cursor, cursor, reference),
      selection: TextSelection.collapsed(offset: cursor + reference.length),
    );
  }

  Future<void> _render() async {
    final String text = _text.text.trim();
    if (text.isEmpty || _rendering) return;

    final PaperProfile profile = ProfileScope.of(context).profile;
    // 预处理层是「粘贴原文」与「分词器」之间唯一的一道转换，出图前先过它。
    final PreprocessResult prepared = preprocess(text, mode: _prefs.outputMode);
    // 分词器对未闭合定界符走 lenient 降级（整段当纯文本），告警不能只躺在 Token 里：
    // 它要跟预处理小结一起进预览页，用户才知道「这段为什么没排成公式」（计划 §5.7）。
    final List<Token> tokens = tokenize(prepared.text);
    final List<String> notices = <String>[
      ...prepared.report.notices,
      for (final Token token in tokens)
        if (token.warning != null) token.warning!,
    ];

    // 题图：先把被引用的图读出来，缺失的记一条告警（版式层会画占位框）。
    final List<String> figureIds = <String>[
      for (final Token token in tokens)
        if (token.kind == TokenKind.figure) token.value,
    ];
    final FigureStore store = await _figureStore();
    final Map<String, FigureEntry> figures = await store.load(figureIds);
    for (final String id in figureIds) {
      if (!figures.containsKey(id)) {
        notices.add('找不到题图 $id，已用占位框代替');
      }
    }
    // 位图图源要先解码好：离屏管线不排帧，异步解码的图只会画成空白。
    final Map<String, ui.Image> figureImages = await decodeRasterFigures(
      store,
      figures,
    );
    setState(() {
      _rendering = true;
      _error = null;
      _progress = 0;
      _stage = '准备';
    });

    try {
      final PrintImage image = await widget.renderer.render(
        prepared.text,
        profile,
        figures: figures,
        figureImages: figureImages,
        onProgress: (double progress, String stage) {
          if (!mounted) return;
          setState(() {
            _progress = progress;
            _stage = stage;
          });
        },
      );
      if (!mounted) return;
      setState(() => _rendering = false);
      await Navigator.of(context).push(
        MaterialPageRoute<void>(
          builder: (BuildContext context) => PreviewPage(
            image: image,
            notices: notices,
            galleryStore: widget.galleryStore,
          ),
        ),
      );
    } on OffscreenRenderException catch (error) {
      _fail(error.message);
    } catch (error) {
      _fail('$error');
    }
  }

  void _fail(String message) {
    if (!mounted) return;
    setState(() {
      _rendering = false;
      _error = message;
    });
  }

  @override
  Widget build(BuildContext context) {
    final ProfileController controller = ProfileScope.of(context);
    final PaperProfile profile = controller.profile;

    return Scaffold(
      appBar: AppBar(
        title: const Text(kAppName),
        actions: <Widget>[
          IconButton(
            onPressed: () => Navigator.of(context).push(
              MaterialPageRoute<void>(
                builder: (BuildContext context) => const SettingsPage(),
              ),
            ),
            icon: const Icon(Icons.settings_outlined),
            tooltip: '设置',
          ),
        ],
      ),
      body: Column(
        children: <Widget>[
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 12, 16, 0),
            child: SegmentedButton<OutputMode>(
              segments: OutputMode.values
                  .map(
                    (OutputMode mode) => ButtonSegment<OutputMode>(
                      value: mode,
                      label: Text(mode.label),
                    ),
                  )
                  .toList(),
              selected: <OutputMode>{_prefs.outputMode},
              showSelectedIcon: false,
              onSelectionChanged: (Set<OutputMode> selection) =>
                  unawaited(_setMode(selection.first)),
            ),
          ),
          Expanded(
            child: Padding(
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 0),
              child: TextField(
                controller: _text,
                // 题干是多行的，输入框撑满剩余空间比给个固定高度好用。
                maxLines: null,
                expands: true,
                textAlignVertical: TextAlignVertical.top,
                keyboardType: TextInputType.multiline,
                enabled: !_rendering,
                decoration: InputDecoration(
                  border: const OutlineInputBorder(),
                  alignLabelWithHint: true,
                  labelText: '题干（直接粘贴 AI 解答即可，裸 LaTeX 会自动识别）',
                  hintText: kSampleText,
                  suffixIcon: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: <Widget>[
                      IconButton(
                        onPressed: _rendering
                            ? null
                            : () => unawaited(_insertFigure()),
                        icon: const Icon(Icons.show_chart),
                        tooltip: '插入函数图像',
                      ),
                      IconButton(
                        onPressed:
                            _rendering ? null : () => _text.text = kSampleText,
                        icon: const Icon(Icons.auto_awesome_outlined),
                        tooltip: '填入样例',
                      ),
                    ],
                  ),
                ),
              ),
            ),
          ),
          _StatusPanel(
            rendering: _rendering,
            progress: _progress,
            stage: _stage,
            error: _error,
            summary: _summary,
            widthDots: profile.printableDotsWidth,
          ),
          SafeArea(
            top: false,
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: SizedBox(
                width: double.infinity,
                child: FilledButton.icon(
                  onPressed: _rendering || !_hasText
                      ? null
                      : () => unawaited(_render()),
                  icon: const Icon(Icons.print_outlined),
                  label: Text(_rendering ? '正在出图…' : '生成图片'),
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// 出图进度 / 错误 / 预处理小结 / 当前宽度。
class _StatusPanel extends StatelessWidget {
  const _StatusPanel({
    required this.rendering,
    required this.progress,
    required this.stage,
    required this.error,
    required this.summary,
    required this.widthDots,
  });

  final bool rendering;
  final double progress;
  final String stage;
  final String? error;

  /// 预处理小结，空串表示还没输入内容。
  final String summary;

  final int widthDots;

  @override
  Widget build(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 8, 16, 0),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: <Widget>[
          if (rendering) ...<Widget>[
            LinearProgressIndicator(value: progress == 0 ? null : progress),
            const SizedBox(height: 4),
            Text(
              '${(progress * 100).round()}% · $stage',
              style: theme.textTheme.bodySmall,
            ),
          ] else if (error != null)
            Row(
              children: <Widget>[
                Icon(Icons.error_outline, size: 18, color: theme.colorScheme.error),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    error!,
                    style: theme.textTheme.bodySmall
                        ?.copyWith(color: theme.colorScheme.error),
                  ),
                ),
              ],
            )
          else ...<Widget>[
            if (summary.isNotEmpty)
              Text(summary, style: theme.textTheme.bodySmall),
            Text(
              '输出宽度 $widthDots 点（1:1，不做缩放）',
              style: theme.textTheme.bodySmall,
            ),
          ],
        ],
      ),
    );
  }
}