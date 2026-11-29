import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/share/mmj_protocol.dart';

/// 期望值由 Python `zlib.crc32(payload, 0x35769521)` 独立算出，
/// 用来锁死帧头/长度/CRC 字节序（协议错一位打印机就不动）。
void main() {
  group('帧格式', () {
    test('浓度 95 帧字节完全一致', () {
      expect(
        MmjProtocol.densityPacket(MmjProtocol.densityDeep).toList(),
        <int>[0x02, 0x19, 0x00, 0x01, 0x00, 0x5F, 0x23, 0xC5, 0x8A, 0x65, 0x03],
      );
    });

    test('走纸 300 行帧字节完全一致', () {
      expect(
        MmjProtocol.feedLinePacket(300).toList(),
        <int>[0x02, 0x1A, 0x00, 0x02, 0x00, 0x2C, 0x01, 0x99, 0x0E, 0x15, 0x03, 0x03],
      );
    });

    test('发图帧：长度字段与 CRC 正确（2 行 = 96 字节）', () {
      final Uint8List rows = Uint8List(96)
        ..fillRange(0, 48, 0xAA)
        ..fillRange(48, 96, 0xFF);
      final Uint8List pkt = MmjProtocol.imagePacket(rows);
      expect(pkt.length, 10 + 96);
      expect(pkt.sublist(0, 5).toList(), <int>[0x02, 0x00, 0x00, 0x60, 0x00]);
      // crc = 0x2B888A81 → LE: 81 8A 88 2B
      expect(pkt.sublist(101, 105).toList(), <int>[0x81, 0x8A, 0x88, 0x2B]);
      expect(pkt.last, 0x03);
    });
  });

  group('位流打包', () {
    test('全黑行 = 48 字节 0xFF', () {
      final Uint8List packed = MmjProtocol.packRows(<List<bool>>[
        List<bool>.filled(384, true),
      ]);
      expect(packed.length, 48);
      expect(packed.every((int b) => b == 0xFF), isTrue);
    });

    test('左数第一个点置最高位', () {
      final row = List<bool>.filled(384, false);
      row[0] = true;
      final Uint8List packed = MmjProtocol.packRows(<List<bool>>[row]);
      expect(packed[0], 0x80);
      expect(packed.skip(1).every((int b) => b == 0), isTrue);
    });

    test('第 9 个点落到第二字节最高位', () {
      final row = List<bool>.filled(384, false);
      row[8] = true;
      final Uint8List packed = MmjProtocol.packRows(<List<bool>>[row]);
      expect(packed[1], 0x80);
    });
  });

  test('分片：5000 字节按 1008 切（4×1008 + 968）', () {
    final List<Uint8List> chunks = MmjProtocol.chunk(Uint8List(5000));
    expect(chunks.map((Uint8List c) => c.length).toList(),
        <int>[1008, 1008, 1008, 1008, 968]);
  });

  test('测试图宽度恒为 384 且有足够墨迹', () {
    final List<List<bool>> rows = MmjProtocol.testPattern();
    expect(rows, isNotEmpty);
    expect(rows.every((List<bool> r) => r.length == 384), isTrue);
    final int ink = rows.expand((List<bool> r) => r).where((bool b) => b).length;
    expect(ink, greaterThan(1000));
  });

  test('测试图帧序列：第三字节是剩余包数（递减到 0）', () {
    final List<Uint8List> packets = MmjProtocol.testPrintPackets();
    // 首两条是 paperType / density，各 1 帧且 seq=0
    expect(packets[0][1], MmjProtocol.cmdSetPaperType);
    expect(packets[0][2], 0);
    expect(packets[1][1], MmjProtocol.cmdSetDensity);
    expect(packets[1][2], 0);
    expect(packets[2][1], MmjProtocol.cmdFeedLine);
    // 中间是图像分片，remain 由 n-1 递减到 0
    // 结构：paperType / density / feed(50) / 图像分片... / feed(300)
    final int imageCount = packets.length - 4;
    for (int i = 0; i < imageCount; i++) {
      expect(packets[3 + i][1], MmjProtocol.cmdPrintData);
      expect(packets[3 + i][2], imageCount - 1 - i);
    }
    // 最后一帧走纸，seq 仍是 0
    expect(packets.last[1], MmjProtocol.cmdFeedLine);
    expect(packets.last[2], 0);
  });
}
