import 'dart:typed_data';

import 'package:image/image.dart' as img;

import '../render/raster/dither.dart';
import '../render/raster/png_encode.dart';
import 'figure_spec.dart';

/// 导入图片的最长边上限（像素）。
///
/// 题图在纸上最宽也就 512 点，留到 1024 像素已经够 2 倍余量；再大只会让库文件和
/// 解码都变慢，而纸上一点也看不出来。
const int kImportMaxSidePx = 1024;

/// 导入结果：一份可入库的规格 + 已经抖动好的 1-bit PNG。
class ImportedFigure {
  const ImportedFigure({required this.spec, required this.png});

  final RasterSpec spec;

  /// 1-bit 黑白 PNG，直接落进 `figures/<id>.png`。
  final Uint8List png;
}

/// 把任意格式的图片字节处理成可直接入库的黑白题图。
///
/// 步骤：解码 → 等比缩到最长边 ≤ [kImportMaxSidePx] → Stucki 抖动 → 1-bit PNG。
///
/// **抖动必须在缩放之后做**：先抖动再缩放会插值出灰阶，等于白抖一遍；而最终出图
/// 那一层的阈值二值化又会把这些灰阶重新切坏，照片就成片糊掉。
///
/// 解码不出来（格式不支持、文件截断）返回 null，由调用方提示用户换一张。
ImportedFigure? importFigureImage(Uint8List bytes, {required String id}) {
  final img.Image? decoded;
  try {
    decoded = img.decodeImage(bytes);
  } catch (_) {
    // 解码器遇到截断/不认识的数据会抛（不总是返回 null），一律当作「这张不行」。
    return null;
  }
  if (decoded == null) return null;
  final img.Image fitted = _fitLongestSide(decoded, kImportMaxSidePx);
  final List<List<bool>> black = stuckiDither(fitted);
  if (black.isEmpty) return null;
  return ImportedFigure(
    spec: RasterSpec(
      file: '$id.png',
      width: fitted.width,
      height: fitted.height,
    ),
    png: encodeBitmap(black, withPhys: false, dpi: 203),
  );
}

/// 等比缩放到最长边不超过 [limit]；已经够小就原样返回（不放大）。
img.Image _fitLongestSide(img.Image source, int limit) {
  final int longest = source.width > source.height
      ? source.width
      : source.height;
  if (longest <= limit) return source;
  final double scale = limit / longest;
  final int width = (source.width * scale).round().clamp(1, limit);
  final int height = (source.height * scale).round().clamp(1, limit);
  return img.copyResize(
    source,
    width: width,
    height: height,
    // 面积平均比最近邻稳：缩小时不会把细线整根丢掉。
    interpolation: img.Interpolation.average,
  );
}
