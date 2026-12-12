import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';

import 'figure_spec.dart';
import 'function_spec.dart';

/// 题图库中的一项。
///
/// 只存**规格**（表达式与值域，或位图文件名），不存像素意义上的「成品图」：
/// - 函数图在排版时按当时的宽度现画，换机型、改显示宽都不糊，库里一条几百字节；
/// - 位图的像素单独落在 `figures/` 下，条目里只记文件名与原始尺寸。
class FigureEntry {
  const FigureEntry({
    required this.id,
    required this.name,
    required this.spec,
  });

  /// 引用 id（`[[figN]]` 里的 `figN`）。
  final String id;

  /// 用户起的名字，列表里显示。
  final String name;

  /// 图形规格；具体是哪种由 `spec.kind` 决定。
  final FigureSpec spec;

  /// 引用文本：题干里写这个就能插到此处。
  String get reference => '[[$id]]';

  /// 函数图时返回规格，否则返回 null。
  FunctionFigure? get function => switch (spec) {
    FunctionSpec(:final figure) => figure,
    _ => null,
  };

  /// 位图时返回规格，否则返回 null。
  RasterSpec? get raster => switch (spec) {
    final RasterSpec r => r,
    _ => null,
  };

  Map<String, Object?> toMeta() => <String, Object?>{
    'id': id,
    'name': name,
    'kind': spec.kind,
    // 统一叫 `figure`：旧记录（第一期只有函数图）本来就是这个名字，
    // 不必为新增图源引入第二套键，读的时候按 kind 分派即可。
    'figure': spec.toJson(),
    'updatedAt': DateTime.now().toIso8601String(),
  };

  /// 从索引项还原。
  ///
  /// 兼容第一期落下的旧记录：那时候只有 `boundingbox` 与 `jessieCode`，没有
  /// `figure`。这类记录还原不出规格，返回 null，由调用方当作「找不到」处理
  /// （版式层会画占位框并告警），而不是让整次出图崩掉。
  static FigureEntry? fromMeta(Map<String, Object?> meta) {
    final Object? raw = meta['figure'];
    if (raw is! Map) return null;
    final Map<String, Object?> figure = raw.map(
      (Object? k, Object? v) => MapEntry<String, Object?>('$k', v),
    );
    // 旧记录没有 kind 字段，那时候唯一的类型就是函数图。
    final String kind = meta['kind'] is String
        ? meta['kind']! as String
        : FunctionSpec.kindName;
    final FigureSpec? spec = FigureSpec.fromJson(kind, figure);
    if (spec == null) return null;
    final String id = '${meta['id']}';
    return FigureEntry(
      id: id,
      name: meta['name'] is String ? meta['name']! as String : id,
      spec: spec,
    );
  }
}

/// 题图库：`<root>/figures/index.json` + 位图文件。
///
/// 与 `ProfileStore` 同一条思路：结构化数据落 JSON 文件，不引数据库。函数图只存
/// 表达式，所以一整个库通常就是一个小文件；位图的像素另存同名 PNG。
class FigureStore {
  FigureStore({required Directory root})
    : _dir = Directory('${root.path}${Platform.pathSeparator}figures');

  final Directory _dir;

  /// 图形文件所在目录（测试与导入逻辑需要直接落盘）。
  Directory get directory => _dir;

  File get _index => File('${_dir.path}${Platform.pathSeparator}index.json');

  File rasterFile(RasterSpec spec) =>
      File('${_dir.path}${Platform.pathSeparator}${spec.file}');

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
          .map(
            (Map<Object?, Object?> m) => m.map(
              (Object? k, Object? v) => MapEntry<String, Object?>('$k', v),
            ),
          )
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
  ///
  /// 位图图源要把像素一起交进来（[rasterPng]），先落盘再写索引：反过来的话中途
  /// 失败会留下「索引说有图、文件却没有」的坏记录。
  Future<void> save(FigureEntry entry, {Uint8List? rasterPng}) async {
    final RasterSpec? spec = entry.raster;
    if (spec != null) {
      if (rasterPng == null) {
        final File file = rasterFile(spec);
        if (!await file.exists()) {
          throw ArgumentError('位图 ${spec.file} 还没有像素数据');
        }
      } else {
        await _dir.create(recursive: true);
        await rasterFile(spec).writeAsBytes(rasterPng, flush: true);
      }
    }
    final List<Map<String, Object?>> items = await _readIndex()
      ..removeWhere((Map<String, Object?> m) => m['id'] == entry.id);
    items.add(entry.toMeta());
    await _writeIndex(items);
  }

  /// 按 id 取回；索引里没有、或记录是旧格式还原不出来都返回 null。
  Future<FigureEntry?> find(String id) async {
    for (final Map<String, Object?> meta in await _readIndex()) {
      if (meta['id'] == id) return FigureEntry.fromMeta(meta);
    }
    return null;
  }

  /// 全部 id（按索引顺序，即保存顺序）。
  Future<List<String>> list() async => (await _readIndex())
      .map((Map<String, Object?> m) => '${m['id']}')
      .toList(growable: false);

  /// 全部条目（不含像素）。
  Future<List<FigureEntry>> listAll() async => <FigureEntry>[
    for (final Map<String, Object?> meta in await _readIndex())
      if (FigureEntry.fromMeta(meta) case final FigureEntry entry) entry,
  ];

  /// 批量取图形，给出图用；缺失或旧格式的 id 直接跳过。
  Future<Map<String, FigureEntry>> load(Iterable<String> ids) async {
    final Set<String> wanted = ids.toSet();
    if (wanted.isEmpty) return <String, FigureEntry>{};
    final Map<String, FigureEntry> result = <String, FigureEntry>{};
    for (final Map<String, Object?> meta in await _readIndex()) {
      final String id = '${meta['id']}';
      if (!wanted.contains(id)) continue;
      final FigureEntry? entry = FigureEntry.fromMeta(meta);
      if (entry != null) result[id] = entry;
    }
    return result;
  }

  /// 读一张位图的原始字节；文件缺失返回 null（不抛，交给版式画占位）。
  Future<Uint8List?> readRaster(RasterSpec spec) async {
    final File file = rasterFile(spec);
    if (!await file.exists()) return null;
    return file.readAsBytes();
  }

  /// 批量读位图字节，key 是题图 id。
  Future<Map<String, Uint8List>> loadRasterBytes(
    Map<String, FigureEntry> entries,
  ) async {
    final Map<String, Uint8List> result = <String, Uint8List>{};
    for (final MapEntry<String, FigureEntry> e in entries.entries) {
      final RasterSpec? spec = e.value.raster;
      if (spec == null) continue;
      final Uint8List? bytes = await readRaster(spec);
      if (bytes != null) result[e.key] = bytes;
    }
    return result;
  }

  /// 删除：删索引项，位图的像素文件一并删掉。
  Future<void> delete(String id) async {
    final List<Map<String, Object?>> items = await _readIndex();
    for (final Map<String, Object?> meta in items) {
      if (meta['id'] != id) continue;
      final FigureEntry? entry = FigureEntry.fromMeta(meta);
      final RasterSpec? spec = entry?.raster;
      if (spec != null) {
        final File file = rasterFile(spec);
        // 文件已不在也算删成功：索引才是事实源，孤儿文件不该阻塞删除。
        if (await file.exists()) await file.delete();
      }
      break;
    }
    items.removeWhere((Map<String, Object?> m) => m['id'] == id);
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
