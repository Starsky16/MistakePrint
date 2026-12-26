import 'dart:typed_data';

import 'figure_store.dart';
import 'image_import.dart';

/// 把一张图片字节导入题图库，返回新条目的 id；处理不出图时返回 null。
///
/// 三件事绑在一起做，是为了让「选图 → 入库」是一次原子操作：任何一步失败都不在
/// 库里留下半条记录（`FigureStore.save` 会先落像素再写索引）。
class ImportedFigureResult {
  const ImportedFigureResult({required this.id, required this.name});

  final String id;
  final String name;
}

Future<ImportedFigureResult?> importImageToStore(
  FigureStore store,
  Uint8List bytes, {
  String? name,
}) async {
  final String id = nextFigureId(await store.list());
  final ImportedFigure? imported = importFigureImage(bytes, id: id);
  if (imported == null) return null;
  final String label = (name == null || name.trim().isEmpty)
      ? '图片 $id'
      : name.trim();
  await store.save(
    FigureEntry(id: id, name: label, spec: imported.spec),
    rasterPng: imported.png,
  );
  return ImportedFigureResult(id: id, name: label);
}
