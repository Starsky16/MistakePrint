import 'package:flutter/material.dart';

import '../share/mmj_direct_printer.dart';
import '../share/mmj_protocol.dart';

/// E3（蓝牙直连 + 浓度指令）实验入口。
///
/// 目的：绕开喵喵机 App 的图像路径，把 1-bit 点阵原样发给打印机，
/// 用 55/75/95 三档浓度对照纸面效果。属实验功能，只在开发者模式里出现。
Future<void> showMmjSpikeDialog(BuildContext context) async {
  final MmjDirectPrinter printer = MmjDirectPrinter();
  String bonded = '';
  try {
    bonded = await printer.bondedNames();
  } catch (e) {
    bonded = '读取失败：$e';
  }
  if (!context.mounted) return;

  await showDialog<void>(
    context: context,
    builder: (BuildContext ctx) => AlertDialog(
      title: const Text('E3 直连打印（实验）'),
      content: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text('已配对：$bonded', style: const TextStyle(fontSize: 12)),
          const SizedBox(height: 12),
          const Text('打印内置测试图（384 点宽，含 1 点/2 点线、实心块、棋盘格、斜线）'),
          const SizedBox(height: 8),
          const Text('选浓度档：浅 55 / 中 75 / 深 95（官方 App 默认 95）',
              style: TextStyle(fontSize: 12)),
        ],
      ),
      actions: <Widget>[
        TextButton(
          onPressed: () => _run(ctx, printer, MmjProtocol.densityLight),
          child: const Text('浅 55'),
        ),
        TextButton(
          onPressed: () => _run(ctx, printer, MmjProtocol.densityModerate),
          child: const Text('中 75'),
        ),
        TextButton(
          onPressed: () => _run(ctx, printer, MmjProtocol.densityDeep),
          child: const Text('深 95'),
        ),
        TextButton(
          onPressed: () => Navigator.of(ctx).pop(),
          child: const Text('关闭'),
        ),
      ],
    ),
  );
}

Future<void> _run(
  BuildContext ctx,
  MmjDirectPrinter printer,
  int density,
) async {
  Navigator.of(ctx).pop();
  final ScaffoldMessengerState messenger = ScaffoldMessenger.of(ctx);
  messenger.showSnackBar(
    SnackBar(content: Text('正在直连打印（浓度 $density）…')),
  );
  try {
    await printer.printTestPattern(density: density);
    messenger.showSnackBar(
      SnackBar(content: Text('已发送（浓度 $density），看纸面效果')),
    );
  } catch (e) {
    messenger.showSnackBar(
      SnackBar(content: Text('失败：$e')),
    );
  }
}
