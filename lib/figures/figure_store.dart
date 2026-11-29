import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

/// 题图库中的一项。
///
/// 第一期只存**栅格化后的 PNG**：JSXGraph 导出的 SVG 里标注是 `<text>`，`flutter_svg`
/// 不渲染 `<text>`，所以图形统一在 WebView 里栅格化后以位图形态进入离屏管线
/// （结论与备选方案见 `tool/jsxgraph_spike/README.md`）。
class FigureEntry {
  const FigureEntry({
    required this.id,
    required this.name,
    required this.kind,
    required this.boundingbox,
    required this.jessieCode,
    required this.png,
  });

  /// 引用 id（`[[figN]]` 里的 `figN`）。
  final String id;

  /// 用户起的名字，列表里显示。
  final String name;

  /// 图类型；第一期只有 `function`。
  final String kind;

  /// JSXGraph 的 `boundingbox`（`左,上,右,下`），重绘时要用。
  final String boundingbox;

  /// 生成用的 JessieCode，保留以便将来换分辨率重绘。
  final String jessieCode;

  /// 1 像素 = 1 打印点的 PNG。
  final Uint8List png;

  Map<String, Object?> toMeta() => <String, Object?>{
        'id': id,
        'name': name,
        'kind': kind,
        'boundingbox': boundingbox,
        'jessieCode': jessieCode,
        'updatedAt': DateTime.now().toIso8601String(),
      };

  static FigureEntry fromMeta(Map<String, Object?> meta, Uint8List png) =>
      FigureEntry(
        id: '${meta['id']}',
        name: meta['name'] is String ? meta['name']! as String : '${meta['id']}',
        kind: meta['kind'] is String ? meta['kind']! as String : 'function',
        boundingbox: meta['boundingbox'] is String
            ? meta['boundingbox']! as String
            : '-5,5,5,-5',
        jessieCode:
            meta['jessieCode'] is String ? meta['jessieCode']! as String : '',
        png: png,
      );
}

/// 题图库：`<root>/figures/<id>.png` + `<root>/figures/index.json`。
///
/// 与 `ProfileStore` 同一条思路：结构化数据落 JSON 文件，不引数据库；索引与图片
/// 分开存，列表页不必把每张图都读出来。
class FigureStore {
  FigureStore({required Directory root})
      : _dir = Directory('${root.path}${Platform.pathSeparator}figures');

  final Directory _dir;

  File get _index => File('${_dir.path}${Platform.pathSeparator}index.json');

  File _pngFile(String id) =>
      File('${_dir.path}${Platform.pathSeparator}$id.png');

  /// 读索引；文件缺失或内容坏掉时返回空表（图形库坏了就当空库重来，不中断启动）。
  Future<List<Map<String, Object?>>> _readIndex() async {
    if (!await _index.exists()) return <Map<String, Object?>>[];
    final String raw = await _index.readAsString();
    if (raw.trim().isEmpty) return <Map<String, Object?>>[];
    try {
      final Object? decoded = jsonDecode(raw);
      if (decoded is! List) return <Map<String, Object?>>[];
      return decoded
          .whereType<Map<Object?, Object?>>()
          .map((Map<Object?, Object?> m) => m.map(
                (Object? k, Object? v) => MapEntry<String, Object?>('$k', v),
              ))
          .toList();
    } on FormatException {
      return <Map<String, Object?>>[];
    }
  }

  Future<void> _writeIndex(List<Map<String, Object?>> items) async {
    await _dir.create(recursive: true);
    // 原子替换：先写临时文件再改名，避免中途被杀留下半截索引。
    final File tmp = File('${_index.path}.tmp');
    await tmp.writeAsString(jsonEncode(items), flush: true);
    await tmp.rename(_index.path);
  }

  /// 保存（同 id 覆盖）。
  Future<void> save(FigureEntry entry) async {
    await _dir.create(recursive: true);
    final File tmp = File('${_pngFile(entry.id).path}.tmp');
    await tmp.writeAsBytes(entry.png, flush: true);
    await tmp.rename(_pngFile(entry.id).path);

    final List<Map<String, Object?>> items = await _readIndex()
      ..removeWhere((Map<String, Object?> m) => m['id'] == entry.id);
    items.add(entry.toMeta());
    await _writeIndex(items);
  }

  /// 按 id 取回；索引里没有、或 PNG 文件缺失都返回 null。
  Future<FigureEntry?> find(String id) async {
    Map<String, Object?>? meta;
    for (final Map<String, Object?> m in await _readIndex()) {
      if (m['id'] == id) {
        meta = m;
        break;
      }
    }
    if (meta == null) return null;
    final File png = _pngFile(id);
    if (!await png.exists()) return null;
    return FigureEntry.fromMeta(meta, await png.readAsBytes());
  }

  /// 全部 id（按索引顺序，即保存顺序）。
  Future<List<String>> list() async => (await _readIndex())
      .map((Map<String, Object?> m) => '${m['id']}')
      .toList(growable: false);

  /// 全部条目的元信息（不含 PNG，列表页用）。
  Future<List<FigureEntry>> listMeta() async {
    final List<FigureEntry> result = <FigureEntry>[];
    for (final Map<String, Object?> meta in await _readIndex()) {
      final String id = '${meta['id']}';
      final File png = _pngFile(id);
      if (!await png.exists()) continue;
      result.add(FigureEntry.fromMeta(meta, Uint8List(0)));
    }
    return result;
  }

  /// 批量读 PNG 字节，给离屏渲染用；缺失的 id 直接跳过。
  Future<Map<String, Uint8List>> loadPngs(Iterable<String> ids) async {
    final Map<String, Uint8List> result = <String, Uint8List>{};
    for (final String id in ids) {
      final File file = _pngFile(id);
      if (!await file.exists()) continue;
      result[id] = await file.readAsBytes();
    }
    return result;
  }

  /// 删除：只删文件与索引。**被引用时要不要拦，由调用方决定。**
  Future<void> delete(String id) async {
    final File png = _pngFile(id);
    if (await png.exists()) await png.delete();
    final List<Map<String, Object?>> items = await _readIndex()
      ..removeWhere((Map<String, Object?> m) => m['id'] == id);
    await _writeIndex(items);
  }
}

/// 下一个可用的题图 id：取已有 `figN` 的最大 N 加一。
///
/// 不复用空洞（删掉 fig2 后新图仍是 fig4）：题干里可能还留着旧引用，
/// 复用 id 会让旧引用突然指向一张完全不同的图。
String nextFigureId(Iterable<String> existing) {
  final RegExp pattern = RegExp(r'^fig(\d+)$');
  int max = 0;
  for (final String id in existing) {
    final Match? match = pattern.firstMatch(id);
    if (match == null) continue;
    final int value = int.parse(match.group(1)!);
    if (value > max) max = value;
  }
  return 'fig${max + 1}';
}
