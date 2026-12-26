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
    final bool granted = await printer.ensurePermission();
    bonded = granted ? await printer.bondedNames() : '未授予蓝牙权限';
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
          onPressed: () => _run(ctx, context, printer, MmjProtocol.densityLight),
          child: const Text('浅 55'),
        ),
        TextButton(
          onPressed: () => _run(ctx, context, printer, MmjProtocol.densityModerate),
          child: const Text('中 75'),
        ),
        TextButton(
          onPressed: () => _run(ctx, context, printer, MmjProtocol.densityDeep),
          child: const Text('深 95'),
        ),
        TextButton(
          onPressed: () => _probe(ctx, context, printer, '电量', 16, <int>[1]),
          child: const Text('查电量'),
        ),
        TextButton(
          onPressed: () => _probe(ctx, context, printer, '型号', 6, <int>[1]),
          child: const Text('查型号'),
        ),
        TextButton(
          onPressed: () => _probe(ctx, context, printer, '自测页', 27, <int>[0]),
          child: const Text('打印自测页'),
        ),
        TextButton(
          onPressed: () => _runImageTest(ctx, context, printer, true),
          child: const Text('实验A·单行'),
        ),
        TextButton(
          onPressed: () => _runImageTest(ctx, context, printer, false),
          child: const Text('实验B·仅图'),
        ),
        TextButton(
          onPressed: () => _diagnose(ctx, context, printer),
          child: const Text('诊断序列'),
        ),
        TextButton(
          onPressed: () => _scanChannels(ctx, context, printer),
          child: const Text('扫描通道'),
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
  BuildContext dialogCtx,
  BuildContext pageContext,
  MmjDirectPrinter printer,
  int density,
) async {
  // 关掉浓度选择对话框；后续一律用页面 context（对话框 context 在 pop 后即失效）。
  Navigator.of(dialogCtx).pop();
  final ScaffoldMessengerState messenger = ScaffoldMessenger.of(pageContext);
  messenger.showSnackBar(
    SnackBar(content: Text('正在直连打印（浓度 $density）…')),
  );

  String result;
  try {
    await printer.printTestPattern(density: density);
    result = '已发送完成（浓度 $density）。\n若打印机没有反应，多半是：'
        '① 喵喵机 App 仍占着连接（先强停它）；② 打印机睡眠；③ 设备选错。';
  } catch (e) {
    result = '发送失败（浓度 $density）：\n$e';
  }
  if (!pageContext.mounted) return;
  await showDialog<void>(
    context: pageContext,
    builder: (BuildContext c) => AlertDialog(
      title: Text('E3 结果（浓度 $density）'),
      content: SelectableText(result),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(c).pop(),
          child: const Text('知道了'),
        ),
      ],
    ),
  );
}

Future<void> _probe(
  BuildContext dialogCtx,
  BuildContext pageContext,
  MmjDirectPrinter printer,
  String title,
  int cmd,
  List<int> payload,
) async {
  Navigator.of(dialogCtx).pop();
  final ScaffoldMessengerState messenger = ScaffoldMessenger.of(pageContext);
  messenger.showSnackBar(SnackBar(content: Text('正在执行：$title…')));
  String text;
  try {
    text = await printer.probeCommand(cmd, payload);
  } catch (e) {
    text = '自检异常：$e';
  }
  if (!pageContext.mounted) return;
  await showDialog<void>(
    context: pageContext,
    builder: (BuildContext c) => AlertDialog(
      title: Text('E3 自检结果（$title）'),
      content: SelectableText(text),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(c).pop(),
          child: const Text('知道了'),
        ),
      ],
    ),
  );
}

Future<void> _runImageTest(
  BuildContext dialogCtx,
  BuildContext pageContext,
  MmjDirectPrinter printer,
  bool singleLine,
) async {
  Navigator.of(dialogCtx).pop();
  final String name = singleLine ? '实验A·单行全黑' : '实验B·只发图像';
  final ScaffoldMessengerState messenger = ScaffoldMessenger.of(pageContext);
  messenger.showSnackBar(SnackBar(content: Text('正在执行：$name…')));
  String text;
  try {
    if (singleLine) {
      await printer.printSingleBlackLine();
    } else {
      await printer.printImageOnly(MmjProtocol.densityDeep);
    }
    text = '$name：已发送完成。看出纸与点阵效果。';
  } catch (e) {
    text = '$name 失败：$e';
  }
  if (!pageContext.mounted) return;
  await showDialog<void>(
    context: pageContext,
    builder: (BuildContext c) => AlertDialog(
      title: Text('E3 $name'),
      content: SelectableText(text),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(c).pop(),
          child: const Text('知道了'),
        ),
      ],
    ),
  );
}

Future<void> _diagnose(
  BuildContext dialogCtx,
  BuildContext pageContext,
  MmjDirectPrinter printer,
) async {
  Navigator.of(dialogCtx).pop();
  final ScaffoldMessengerState messenger = ScaffoldMessenger.of(pageContext);
  messenger.showSnackBar(const SnackBar(content: Text('正在跑诊断序列…')));
  String text;
  try {
    text = await printer.diagnose();
  } catch (e) {
    text = '诊断异常：$e';
  }
  if (!pageContext.mounted) return;
  await showDialog<void>(
    context: pageContext,
    builder: (BuildContext c) => AlertDialog(
      title: const Text('E3 诊断序列结果'),
      content: SingleChildScrollView(child: SelectableText(text)),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(c).pop(),
          child: const Text('知道了'),
        ),
      ],
    ),
  );
}

Future<void> _scanChannels(
  BuildContext dialogCtx,
  BuildContext pageContext,
  MmjDirectPrinter printer,
) async {
  Navigator.of(dialogCtx).pop();
  final ScaffoldMessengerState messenger = ScaffoldMessenger.of(pageContext);
  messenger.showSnackBar(const SnackBar(content: Text('正在扫描 RFCOMM 通道…')));
  String text;
  try {
    text = await printer.scanChannels();
  } catch (e) {
    text = '扫描异常：$e';
  }
  if (!pageContext.mounted) return;
  await showDialog<void>(
    context: pageContext,
    builder: (BuildContext c) => AlertDialog(
      title: const Text('E3 通道扫描'),
      content: SingleChildScrollView(child: SelectableText(text)),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(c).pop(),
          child: const Text('知道了'),
        ),
      ],
    ),
  );
}
