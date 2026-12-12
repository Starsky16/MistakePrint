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

/// 取走「别的 App 分享进来」的图片字节；没有待处理分享时返回 null。
///
/// 安卓侧把分享的图先存着，等这里来取：冷启动时 Dart 还没准备好，主动推过去会丢。
Future<Uint8List?> consumeSharedImage() async {
  try {
    return await kMediaChannel.invokeMethod<Uint8List>('consumeSharedImage');
  } on PlatformException catch (error) {
    throw MediaPickException(error.message ?? '读取分享的图片失败');
  } on MissingPluginException {
    return null;
  }
}

/// 监听「有新分享图到了」（应用已在运行时被再次分享）。会覆盖之前的处理器。
void listenSharedImages(void Function() onArrived) {
  kMediaChannel.setMethodCallHandler((MethodCall call) async {
    if (call.method == 'sharedImageArrived') onArrived();
    return null;
  });
}
