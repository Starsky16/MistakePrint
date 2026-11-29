import 'package:flutter/services.dart';

import 'mmj_protocol.dart';

/// E3（直连打印）实验通道：把拼好的帧交给原生层，由它写进经典蓝牙 SPP。
///
/// 与相册通道同理，只做一层薄封装；协议字节在 [MmjProtocol] 里，可单测。
class MmjDirectPrinter {
  static const MethodChannel _channel = MethodChannel('mistake_print/mmj');

  /// 提前申请蓝牙权限（API 31+ 为运行时权限）。
  Future<bool> ensurePermission() async {
    final bool? ok = await _channel.invokeMethod<bool>('ensureBtPermission');
    return ok ?? false;
  }

  /// 已配对设备名列表（排错用）。
  Future<String> bondedNames() async {
    final String? text = await _channel.invokeMethod<String>('bondedNames');
    return text ?? '';
  }

  /// 打印内置测试图（1 点/2 点线、实心块、棋盘格、斜线）。
  ///
  /// [density] 取 55 / 75 / 95（浅/中/深），对应官方 App 的浓度档。
  Future<void> printTestPattern({int density = MmjProtocol.densityDeep}) async {
    final Uint8List packed =
        MmjProtocol.packRows(MmjProtocol.testPattern());
    final List<Uint8List> chunks = MmjProtocol.chunk(packed);

    final List<Uint8List> packets = <Uint8List>[
      MmjProtocol.paperTypePacket(),
      MmjProtocol.densityPacket(density, seq: 1),
      for (int i = 0; i < chunks.length; i++)
        MmjProtocol.imagePacket(chunks[i], seq: 2 + i),
      MmjProtocol.feedLinePacket(300, seq: 200),
    ];

    await _channel.invokeMethod<void>('printPackets', <String, Object>{
      'packets': packets,
      'gapMs': 24,
      'density': density,
    });
  }

  /// 连通性自检：发「查询电量」帧并读回包。
  Future<String> probeBattery() async {
    final List<int> payload = <int>[1];
    final List<Uint8List> packets = <Uint8List>[
      MmjProtocol.packet(16, 0, payload),
    ];
    final String? text = await _channel
        .invokeMethod<String>('probe', <String, Object>{'packets': packets});
    return text ?? '';
  }

  /// 上一次 E3 打印的现场（跨崩溃保留）。
  Future<String> lastResult() async {
    final String? text = await _channel.invokeMethod<String>('lastResult');
    return text ?? '';
  }
}
