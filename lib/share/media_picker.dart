import 'dart:typed_data';

import 'package:flutter/services.dart';

/// 选图通道名（Android MainActivity 里同名 MethodChannel）。
const MethodChannel kMediaChannel = MethodChannel('mistake_print/media');

/// 选图失败（通道异常、读不到文件等），message 为可直接展示的中文。
class MediaPickException implements Exception {
  const MediaPickException(this.message);

  final String message;

  @override
  String toString() => message;
}

/// 打开系统相册让用户挑一张图，返回原始字节；**用户取消返回 null**。
///
/// Android 侧走 `PickVisualMedia`：Android 13 起是系统照片选择器，低版本自动回落
/// 到系统文件选择器，两种情况都不需要申请存储权限。
Future<Uint8List?> pickImageBytes() async {
  try {
    return await kMediaChannel.invokeMethod<Uint8List>('pickImage');
  } on PlatformException catch (error) {
    throw MediaPickException(error.message ?? '选图失败');
  } on MissingPluginException {
    throw const MediaPickException('当前平台不支持选图');
  }
}
