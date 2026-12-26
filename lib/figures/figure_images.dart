import 'dart:typed_data';
import 'dart:ui' as ui;

import 'figure_store.dart';

/// 把题图里的位图图源解码成 `ui.Image`。
///
/// **必须在出图之前调用**：离屏管线的「排版 → 绘制 → toImage」全程同步不排帧，
/// 异步解码的图首帧只会画成空白（与根号缺失是同一类问题）。函数图不需要走这里，
/// 它在绘制时现算。
///
/// 解码失败（文件损坏、格式不认识）当作缺图处理：跳过，让版式画占位框，而不是让
/// 整次出图失败。
Future<Map<String, ui.Image>> decodeRasterFigures(
  FigureStore store,
  Map<String, FigureEntry> entries,
) async {
  final Map<String, Uint8List> bytes = await store.loadRasterBytes(entries);
  final Map<String, ui.Image> result = <String, ui.Image>{};
  for (final MapEntry<String, Uint8List> e in bytes.entries) {
    final ui.Image? image = await decodeRasterBytes(e.value);
    if (image != null) result[e.key] = image;
  }
  return result;
}

/// 把一张位图的字节解码成 `ui.Image`；失败返回 null。
Future<ui.Image?> decodeRasterBytes(Uint8List bytes) async {
  ui.Codec? codec;
  try {
    codec = await ui.instantiateImageCodec(bytes);
    final ui.FrameInfo frame = await codec.getNextFrame();
    return frame.image;
  } catch (_) {
    return null;
  } finally {
    codec?.dispose();
  }
}

/// 释放一批已解码的图（切换页面或重新出图时调用，避免长期占着 GPU 纹理）。
void disposeRasterImages(Map<String, ui.Image> images) {
  for (final ui.Image image in images.values) {
    image.dispose();
  }
  images.clear();
}
