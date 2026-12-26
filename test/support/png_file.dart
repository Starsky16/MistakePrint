import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:flutter_test/flutter_test.dart';

/// 开发期出图根目录：一律落在仓库外的 `temp/` 下，不入库。
///
/// 以前这里写死 Windows 绝对路径 `D:\code\temp`，在 Linux 上要么创建出带盘符的
/// 垃圾目录、要么整个测试文件早退跳过——后者让「本机能验证的离线自检」白白失效。
/// 改成按平台推：Windows 仍用 `D:\code\temp`，其余平台用仓库上两级的 `temp`。
String devTempRoot([String name = '']) {
  final String root;
  if (Platform.isWindows) {
    root = r'D:\code\temp';
  } else {
    // `flutter test` 的工作目录就是仓库根（`Platform.script` 指向临时目录，不可用），
    // 仓库根的上一级就是 `temp`。
    root = '${Directory.current.parent.path}${Platform.pathSeparator}temp';
  }
  return name.isEmpty ? root : '$root${Platform.pathSeparator}$name';
}

/// 把 PNG 写到 [dir] 下并打印 IHDR 关键字段，供开发期离线自检。
void writePng(String dir, String name, Uint8List bytes) {
  final Directory outDir = Directory(dir)..createSync(recursive: true);
  File('${outDir.path}${Platform.pathSeparator}$name').writeAsBytesSync(bytes);
  final _PngHeader h = _parseIhdr(bytes);
  debugPrint(
    '[输出] $name  ${bytes.length} B  '
    '${h.width}x${h.height} bitDepth=${h.bitDepth} colorType=${h.colorType} '
    'pHYs=${_hasPhys(bytes)}',
  );

  // 1-bit 图必须是 bitDepth=1 / colorType=0，否则说明编码路径走偏了。
  if (h.bitDepth == 1) {
    expect(h.colorType, 0, reason: '$name 应为灰度 colorType=0');
  }
}

/// PNG IHDR 关键字段。
class _PngHeader {
  const _PngHeader(this.width, this.height, this.bitDepth, this.colorType);

  final int width;
  final int height;
  final int bitDepth;
  final int colorType;
}

_PngHeader _parseIhdr(Uint8List png) {
  final ByteData bd = ByteData.sublistView(png);
  return _PngHeader(
    bd.getUint32(16),
    bd.getUint32(20),
    bd.getUint8(24),
    bd.getUint8(25),
  );
}

/// 扫描 PNG 块，判断是否存在 pHYs。
bool _hasPhys(Uint8List png) {
  for (int i = 8; i + 8 <= png.length;) {
    final ByteData bd = ByteData.sublistView(png);
    final int length = bd.getUint32(i);
    final String type = String.fromCharCodes(png.sublist(i + 4, i + 8));
    if (type == 'pHYs') {
      return true;
    }
    if (type == 'IEND') {
      return false;
    }
    i += 12 + length;
  }
  return false;
}