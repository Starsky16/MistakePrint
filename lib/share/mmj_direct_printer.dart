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
    final List<Uint8List> packets =
        MmjProtocol.testPrintPackets(density: density);
    await _channel.invokeMethod<void>('printPackets', <String, Object>{
      'packets': packets,
      'gapMs': 24,
      'density': density,
    });
  }

  /// 通用自检：发一条指令帧并读回包（返回十六进制）。
  Future<String> probeCommand(int cmd, List<int> payload) async {
    final List<Uint8List> packets = <Uint8List>[
      MmjProtocol.packet(cmd, 0, payload),
    ];
    final String? text = await _channel
        .invokeMethod<String>('probe', <String, Object>{'packets': packets});
    return text ?? '';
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

  /// 诊断序列：纸张类型 → 浓度 → 走纸 → 单行点阵，逐条读回包。
  Future<String> diagnose() async {
    final Uint8List row = Uint8List(MmjProtocol.kRowBytes)
      ..fillRange(0, MmjProtocol.kRowBytes, 0xFF);
    final List<Uint8List> steps = <Uint8List>[
      MmjProtocol.paperTypePacket(),
      MmjProtocol.densityPacket(MmjProtocol.densityDeep),
      MmjProtocol.feedLinePacket(50),
      MmjProtocol.imagePacket(row),
      MmjProtocol.feedLinePacket(50),
    ];
    final List<String> labels = <String>[
      '纸张类型',
      '浓度95',
      '走纸50',
      '单行点阵',
      '再走纸50',
    ];
    final String? text = await _channel.invokeMethod<String>(
      'probeSequence',
      <String, Object>{'steps': steps, 'labels': labels},
    );
    return text ?? '';
  }

  /// 扫描 RFCOMM 通道 1..8：各发一条查询电量帧，记录连接与回包。
  Future<String> scanChannels() async {
    final Uint8List probe = MmjProtocol.packet(16, 0, <int>[1]);
    final String? text = await _channel.invokeMethod<String>(
      'scanChannels',
      <String, Object>{'probe': probe},
    );
    return text ?? '';
  }

  /// 上一次 E3 打印的现场（跨崩溃保留）。
  Future<String> lastResult() async {
    final String? text = await _channel.invokeMethod<String>('lastResult');
    return text ?? '';
  }

  /// 最小实验 A：只发一行全黑（48 字节）+ 走纸，不带任何前置命令。
  Future<void> printSingleBlackLine() async {
    final Uint8List row = Uint8List(MmjProtocol.kRowBytes)
      ..fillRange(0, MmjProtocol.kRowBytes, 0xFF);
    await _channel.invokeMethod<void>('printPackets', <String, Object>{
      'packets': <Uint8List>[
        MmjProtocol.imagePacket(row),
        MmjProtocol.feedLinePacket(120),
      ],
      'gapMs': 40,
      'density': 95,
    });
  }

  /// 最小实验 B：只发图像（不加纸张类型/浓度前置）。
  Future<void> printImageOnly(int density) async {
    final Uint8List packed =
        MmjProtocol.packRows(MmjProtocol.testPattern());
    final List<Uint8List> chunks = MmjProtocol.chunk(packed);
    await _channel.invokeMethod<void>('printPackets', <String, Object>{
      'packets': <Uint8List>[
        for (int i = 0; i < chunks.length; i++)
          MmjProtocol.imagePacket(chunks[i], remain: chunks.length - 1 - i),
        MmjProtocol.feedLinePacket(300),
      ],
      'gapMs': 40,
      'density': density,
    });
  }
}
