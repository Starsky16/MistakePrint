/// 题图规格的联合类型：一张图「怎么来的」。
///
/// 这里是**生图与插入的解耦点**：图块（正文里的 `[[figN]]`）只知道「有个图，id 是
/// X」，完全不知道这张图是函数算出来的、还是相册里选的。渲染端按 [kind] 分发，
/// 加一种新图源 = 加一个子类 + 一个分支，`switch` 的穷尽检查会在编译期拦住漏实现。
///
/// 关键收益：某一种图源画得不稳（例如函数图在部分机型上出黑块），不影响其它图源
/// 照常工作，也不会让整条题图链路一起坏。
library;

import 'function_spec.dart';

/// 一张图的绘制规格。
sealed class FigureSpec {
  const FigureSpec();

  /// 稳定的类型标识，落盘用；不要用运行时的类名。
  String get kind;

  /// 序列化：只存「怎么画」，不存像素。
  Map<String, Object?> toJson();

  /// 从落盘数据还原。
  ///
  /// 认不出、或缺关键字段时返回 null —— 调用方当作「找不到这张图」处理（版式层画
  /// 占位框并告警），而不是让整次出图崩掉。
  static FigureSpec? fromJson(Object? kind, Map<String, Object?> json) {
    switch ('$kind') {
      case FunctionSpec.kindName:
        return FunctionSpec(FunctionFigure.fromJson(json));
      case RasterSpec.kindName:
        final Object? file = json['file'];
        if (file is! String || file.isEmpty) return null;
        return RasterSpec(
          file: file,
          width: _readInt(json['width'], 0),
          height: _readInt(json['height'], 0),
        );
      default:
        return null;
    }
  }
}

/// 函数图：由表达式现场算出来画。
///
/// 库里只存表达式与值域，换机型或改显示宽都按新宽度重画，不会糊。
///
/// 曾经在真机 release 下偶发整条黑块，一度被判定为画笔实现的问题（试过画布尺寸、
/// 裁剪、TextPainter 释放三个方向都没治好）。真实根因与画法无关：Impeller 的离屏
/// readback 会偶发返回全黑缓冲，位图图源同样中招；`AndroidManifest.xml` 里关掉
/// Impeller 回落 Skia 后，同一内容连测 6 次黑点率完全一致。
class FunctionSpec extends FigureSpec {
  const FunctionSpec(this.figure);

  static const String kindName = 'function';

  final FunctionFigure figure;

  @override
  String get kind => kindName;

  @override
  Map<String, Object?> toJson() => figure.toJson();
}

/// 位图：相册选入、或从别的 App 分享进来的图片。
///
/// 像素落在 `<root>/figures/<file>`，本规格只记文件名与原始尺寸。位图在**导入时**
/// 就已经抖动成纯黑白，所以后面统一走阈值二值化也不会再被破坏。
class RasterSpec extends FigureSpec {
  const RasterSpec({
    required this.file,
    required this.width,
    required this.height,
  });

  static const String kindName = 'raster';

  /// 相对 `figures/` 目录的文件名，例如 `fig3.png`。
  final String file;

  /// 原始像素尺寸，用于在排版时按比例算高度。
  final int width;
  final int height;

  @override
  String get kind => kindName;

  @override
  Map<String, Object?> toJson() => <String, Object?>{
    'file': file,
    'width': width,
    'height': height,
  };
}

int _readInt(Object? value, int fallback) {
  if (value is int) return value;
  if (value is num) return value.toInt();
  if (value is String) return int.tryParse(value) ?? fallback;
  return fallback;
}
