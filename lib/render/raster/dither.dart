import 'package:image/image.dart' as img;

/// Stucki 误差扩散抖动：把灰度图转成黑白点阵。
///
/// 为什么需要它：照片直接按阈值二值化会丢掉层次——浅灰整片变白、深灰整片变黑，
/// 人脸和图表线条会糊成一团。抖动把「每个像素该多黑」换成「周围多少个点该是黑的」，
/// 用疏密表达层次，这是热敏打印照片唯一可行的做法。
///
/// 参数与官方 App 一致：Stucki 误差矩阵、除数 42、量化阈值 128。误差向右下扩散，
/// 所以从上往下逐行处理；越界的邻居直接丢弃（边缘不再扩散，可接受）。
List<List<bool>> stuckiDither(img.Image source) {
  final int width = source.width;
  final int height = source.height;
  if (width <= 0 || height <= 0) return <List<bool>>[];

  // 用浮点缓冲累积误差：整数累积会把误差截断，暗部会出现条带。
  final List<List<double>> buffer = List<List<double>>.generate(
    height,
    (int y) => List<double>.generate(width, (int x) {
      final img.Pixel pixel = source.getPixel(x, y);
      // 算术平均与官方二值灰度路径一致（灰度打印模式才用 BT.601，别混）。
      return (pixel.r + pixel.g + pixel.b) / 3;
    }),
  );

  final List<List<bool>> black = List<List<bool>>.generate(
    height,
    (_) => List<bool>.filled(width, false),
  );

  // Stucki 矩阵（×/42）：
  //         X  8  4
  //   2  4  8  4  2
  //   1  2  4  2  1
  const List<List<int>> matrix = <List<int>>[
    <int>[0, 0, 0, 8, 4],
    <int>[2, 4, 8, 4, 2],
    <int>[1, 2, 4, 2, 1],
  ];
  const int divisor = 42;
  const int centerX = 2;

  for (int y = 0; y < height; y++) {
    for (int x = 0; x < width; x++) {
      final double old = buffer[y][x];
      final bool isBlack = old < 128;
      black[y][x] = isBlack;
      final double error = old - (isBlack ? 0 : 255);
      if (error == 0) continue;
      for (int dy = 0; dy < 3; dy++) {
        final int ny = y + dy;
        if (ny >= height) break;
        for (int dx = 0; dx < 5; dx++) {
          final int weight = matrix[dy][dx];
          if (weight == 0) continue;
          final int nx = x + dx - centerX;
          if (nx < 0 || nx >= width) continue;
          buffer[ny][nx] += error * weight / divisor;
        }
      }
    }
  }
  return black;
}
