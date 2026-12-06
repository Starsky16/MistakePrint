import 'dart:convert';
import 'dart:io';

import 'function_spec.dart';

/// 题图库中的一项。
///
/// 只存**表达式与值域**，不存像素：绘制在排版时由 `function_plot.dart` 现画，
/// 所以换机型、改显示宽都不会糊，库里一条只占几百字节。
class FigureEntry {
  const FigureEntry({
    required this.id,
    required this.name,
    required this.kind,
    required this.figure,
  });

  /// 引用 id（`[[figN]]` 里的 `figN`）。
  final String id;

  /// 用户起的名字，列表里显示。
  final String name;

  /// 图类型；第一期只有 `function`。
  final String kind;

  /// 图形规格（表达式 + 范围）。
  final FunctionFigure figure;

  /// 引用文本：题干里写这个就能插到此处。
  String get reference => '[[$id]]';

  Map<String, Object?> toMeta() => <String, Object?>{
    'id': id,
    'name': name,
    'kind': kind,
    'figure': figure.toJson(),
    'updatedAt': DateTime.now().toIso8601String(),
  };

  /// 从索引项还原。
  ///
  /// 兼容第一期落下的旧记录：那时候只有 `boundingbox` 与 `jessieCode`，没有
  /// `figure`。这类记录还原不出表达式，返回 null，由调用方当作「找不到」处理
  /// （版式层会画占位框并告警），而不是让整次出图崩掉。
  static FigureEntry? fromMeta(Map<String, Object?> meta) {
    final Object? raw = meta['figure'];
    if (raw is! Map) return null;
    final Map<String, Object?> figure = raw.map(
      (Object? k, Object? v) => MapEntry<String, Object?>('$k', v),
    );
    final String id = '${meta['id']}';
    return FigureEntry(
      id: id,
      name: meta['name'] is String ? meta['name']! as String : id,
      kind: meta['kind'] is String ? meta['kind']! as String : 'function',
      figure: FunctionFigure.fromJson(figure),
    );
  }
}

/// 题图库：`<root>/figures/index.json`。
///
/// 与 `ProfileStore` 同一条思路：结构化数据落 JSON 文件，不引数据库。因为存的是
/// 表达式而不是图片，整个库就是一个文件，读列表与读内容不必分开。
class FigureStore {
  FigureStore({required Directory root})
    : _dir = Directory('${root.path}${Platform.pathSeparator}figures');

  final Directory _dir;

  File get _index => File('${_dir.path}${Platform.pathSeparator}index.json');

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
  Future<void> save(FigureEntry entry) async {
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

  /// 全部条目（不含像素，本来就没有）。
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

  /// 删除：只删索引项。**被引用时要不要拦，由调用方决定。**
  Future<void> delete(String id) async {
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
