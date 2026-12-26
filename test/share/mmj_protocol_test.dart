import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/share/mmj_protocol.dart';

/// 期望值由 Python `zlib.crc32(payload, seed)` 独立算出，并与 2026-12-13 抓到的
/// 官方 App HCI 真帧逐字节比对，用来锁死帧头/长度/序号/CRC 字节序。
void main() {
  group('帧格式', () {
    test('浓度 95 帧与官方抓包逐字节一致', () {
      expect(
        MmjProtocol.densityPacket(MmjProtocol.densityDeep).toList(),
        // 官方抓包原帧：02 19 00 01 00 5f e8 a3 d6 29 03
        <int>[0x02, 0x19, 0x00, 0x01, 0x00, 0x5F, 0xE8, 0xA3, 0xD6, 0x29, 0x03],
      );
    });

    test('0x18 帧用固定种子 0x35769521，与官方抓包逐字节一致', () {
      expect(
        MmjProtocol.packet(0x18, 0, <int>[0x21, 0x95, 0x76, 0x35]).toList(),
        // 官方抓包原帧：02 18 00 04 00 21 95 76 35 1c df 44 21 03
        <int>[
          0x02, 0x18, 0x00, 0x04, 0x00, //
          0x21, 0x95, 0x76, 0x35, //
          0x1C, 0xDF, 0x44, 0x21, 0x03,
        ],
      );
    });

    test('CRC 种子按命令分：只有 0x18 用标准种子', () {
      expect(MmjProtocol.crcSeedFor(0x18), MmjProtocol.kCrcSeed);
      for (final int cmd in <int>[
        MmjProtocol.cmdPrintData,
        MmjProtocol.cmdSetDensity,
        MmjProtocol.cmdFeedLine,
        MmjProtocol.cmdSetPaperType,
        0x1B,
      ]) {
        expect(MmjProtocol.crcSeedFor(cmd), MmjProtocol.kCrcSeedSession);
      }
    });

    test('走纸 300 行帧字节完全一致', () {
      expect(
        MmjProtocol.feedLinePacket(300).toList(),
        <int>[0x02, 0x1A, 0x00, 0x02, 0x00, 0x2C, 0x01, 0xC7, 0x49, 0xEF, 0x0F, 0x03],
      );
    });

    test('发图帧：长度字段、序号与 CRC 正确（2 行 = 96 字节）', () {
      final Uint8List rows = Uint8List(96)
        ..fillRange(0, 48, 0xAA)
        ..fillRange(48, 96, 0xFF);
      final Uint8List pkt = MmjProtocol.imagePacket(rows);
      expect(pkt.length, 10 + 96);
      expect(pkt.sublist(0, 5).toList(), <int>[0x02, 0x00, 0x00, 0x60, 0x00]);
      // crc = 0x1EB257C3 → LE: C3 57 B2 1E
      expect(pkt.sublist(101, 105).toList(), <int>[0xC3, 0x57, 0xB2, 0x1E]);
      expect(pkt.last, 0x03);
    });

    test('序号写进第三字节', () {
      final Uint8List rows = Uint8List(96);
      expect(MmjProtocol.imagePacket(rows, index: 0)[2], 0);
      expect(MmjProtocol.imagePacket(rows, index: 7)[2], 7);
      expect(MmjProtocol.densityPacket(80, index: 3)[2], 3);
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

  test('分片：5000 字节按 960 切（5×960 + 200），每片整行对齐', () {
    final List<Uint8List> chunks = MmjProtocol.chunk(Uint8List(5000));
    expect(chunks.map((Uint8List c) => c.length).toList(),
        <int>[960, 960, 960, 960, 960, 200]);
    expect(MmjProtocol.kChunkBytes, MmjProtocol.kRowBytes * MmjProtocol.kRowsPerChunk);
  });

  test('测试图宽度恒为 384 且有足够墨迹', () {
    final List<List<bool>> rows = MmjProtocol.testPattern();
    expect(rows, isNotEmpty);
    expect(rows.every((List<bool> r) => r.length == 384), isTrue);
    final int ink = rows.expand((List<bool> r) => r).where((bool b) => b).length;
    expect(ink, greaterThan(1000));
  });

  test('测试图帧序列：图像分包序号从 0 递增到 n-1', () {
    final List<Uint8List> packets = MmjProtocol.testPrintPackets();
    // 首两条是 paperType / density，各 1 帧且序号=0
    expect(packets[0][1], MmjProtocol.cmdSetPaperType);
    expect(packets[0][2], 0);
    expect(packets[1][1], MmjProtocol.cmdSetDensity);
    expect(packets[1][2], 0);
    expect(packets[2][1], MmjProtocol.cmdFeedLine);
    // 中间是图像分片，序号 0 → n-1 递增
    // 结构：paperType / density / feed(50) / 图像分片... / feed(300)
    final int imageCount = packets.length - 4;
    for (int i = 0; i < imageCount; i++) {
      expect(packets[3 + i][1], MmjProtocol.cmdPrintData);
      expect(packets[3 + i][2], i);
    }
    // 最后一帧走纸，序号仍是 0
    expect(packets.last[1], MmjProtocol.cmdFeedLine);
    expect(packets.last[2], 0);
  });
}
