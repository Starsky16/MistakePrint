import 'dart:typed_data';

/// 喵喵机 P1 经典蓝牙（SPP）指令帧构造。
///
/// 协议事实来源：官方 App 逆向（`0207` 子命令 25 = 浓度）+ 社区实现公开的帧结构
/// （`[0x02][cmd][seq][len u16][payload][crc32 u32][0x03]`，CRC 种子 0x35769521）。
/// 本文件只做纯字节拼装，不涉及蓝牙，便于单测。
class MmjProtocol {
  MmjProtocol._();

  /// CRC32 种子（社区实现与官方一致；改 key 需先下发 PRT_SET_CRC_KEY）。
  static const int kCrcSeed = 0x35769521;

  /// 每行字节数：384 点 / 8。
  static const int kRowBytes = 48;

  /// 指令号（与 `BtCommandByte` 一致）。
  static const int cmdPrintData = 0;
  static const int cmdSetDensity = 25;
  static const int cmdFeedLine = 26;
  static const int cmdSetPaperType = 44;

  /// 浓度档位字节值（官方 `PrintDensityManager`：0→55、1→75、2→95）。
  static const int densityLight = 55;
  static const int densityModerate = 75;
  static const int densityDeep = 95;

  /// 组装一帧。帧长 = 5 + payload + 4 + 1。
  ///
  /// 第三个字节是 **packet_remain**（本帧之后还剩几帧），不是自增序号：
  /// 2026-11-29 真机证实，按序号发送会被 P1L 固件整串丢弃。
  static Uint8List packet(int cmd, int packetRemain, List<int> payload) {
    final int len = payload.length;
    final Uint8List out = Uint8List(10 + len);
    out[0] = 0x02;
    out[1] = cmd & 0xFF;
    out[2] = packetRemain & 0xFF;
    out[3] = len & 0xFF;
    out[4] = (len >> 8) & 0xFF;
    out.setRange(5, 5 + len, payload);
    final int crc = crc32(payload, kCrcSeed);
    out[5 + len] = crc & 0xFF;
    out[6 + len] = (crc >> 8) & 0xFF;
    out[7 + len] = (crc >> 16) & 0xFF;
    out[8 + len] = (crc >> 24) & 0xFF;
    out[9 + len] = 0x03;
    return out;
  }

  /// zlib 语义的 CRC32（初始 0xFFFFFFFF、末尾取反），种子为 [seed]。
  static int crc32(List<int> data, int seed) {
    int crc = seed ^ 0xFFFFFFFF;
    for (final int b in data) {
      crc = (_table[(crc ^ b) & 0xFF] ^ (crc >> 8)) & 0xFFFFFFFF;
    }
    return crc ^ 0xFFFFFFFF;
  }

  static final List<int> _table = _buildTable();

  static List<int> _buildTable() {
    final List<int> table = List<int>.filled(256, 0);
    for (int i = 0; i < 256; i++) {
      int c = i;
      for (int k = 0; k < 8; k++) {
        c = (c & 1) != 0 ? (0xEDB88320 ^ (c >> 1)) : (c >> 1);
      }
      table[i] = c & 0xFFFFFFFF;
    }
    return table;
  }

  /// 浓度帧（payload 单字节）。
  static Uint8List densityPacket(int density, {int remain = 0}) =>
      packet(cmdSetDensity, remain, <int>[density & 0xFF]);

  /// 纸张类型帧（payload 单字节，0 = 普通纸）。
  static Uint8List paperTypePacket({int paperType = 0, int remain = 0}) =>
      packet(cmdSetPaperType, remain, <int>[paperType & 0xFF]);

  /// 走纸帧（payload 为 u16 LE 行数）。
  static Uint8List feedLinePacket(int lines, {int remain = 0}) => packet(
        cmdFeedLine,
        remain,
        <int>[lines & 0xFF, (lines >> 8) & 0xFF],
      );

  /// 把「每行 384 个布尔（true=黑）」压成打印机要的位流：逐行、MSB 在左。
  static Uint8List packRows(List<List<bool>> rows) {
    final Uint8List out = Uint8List(rows.length * kRowBytes);
    for (int r = 0; r < rows.length; r++) {
      final List<bool> row = rows[r];
      for (int x = 0; x < row.length; x++) {
        if (row[x]) {
          out[r * kRowBytes + (x >> 3)] |= 0x80 >> (x & 7);
        }
      }
    }
    return out;
  }

  /// 发图帧：整幅点阵一次下发（调用方负责按 2016 字节分片）。
  static Uint8List imagePacket(Uint8List packed, {int remain = 0}) =>
      packet(cmdPrintData, remain, packed);

  /// 按 1008 字节切片（固件单帧上限 1023，取 48 的整数倍 = 21 行）。
  static List<Uint8List> chunk(Uint8List data, {int max = 1008}) {
    final List<Uint8List> out = <Uint8List>[];
    for (int i = 0; i < data.length; i += max) {
      final int end = (i + max < data.length) ? i + max : data.length;
      out.add(Uint8List.sublistView(data, i, end));
    }
    return out;
  }

  /// 测试图：1 点细线、2 点粗线、实心块、棋盘格、斜线——用于真机判断细线存活。
  static List<List<bool>> testPattern({int width = 384, int height = 120}) {
    final List<List<bool>> rows = List<List<bool>>.generate(
      height,
      (_) => List<bool>.filled(width, false),
    );
    void line(int y, int x0, int x1, int thickness) {
      for (int t = 0; t < thickness; t++) {
        final int yy = y + t;
        if (yy < 0 || yy >= height) continue;
        for (int x = x0; x < x1 && x < width; x++) {
          if (x >= 0) rows[yy][x] = true;
        }
      }
    }

    // 5 条 1 点横线
    for (int i = 0; i < 5; i++) {
      line(4 + i * 6, 8, 180, 1);
    }
    // 5 条 2 点横线
    for (int i = 0; i < 5; i++) {
      line(4 + i * 6, 196, 368, 2);
    }
    // 竖线：1 点与 2 点交替
    for (int i = 0; i < 24; i++) {
      final int x = 8 + i * 16;
      final int th = (i % 2 == 0) ? 1 : 2;
      for (int t = 0; t < th; t++) {
        for (int y = 40; y < 88; y++) {
          if (x + t < width) rows[y][x + t] = true;
        }
      }
    }
    // 实心块
    for (int y = 40; y < 88; y++) {
      for (int x = 200; x < 260; x++) {
        rows[y][x] = true;
      }
    }
    // 棋盘格（1 点间隔）
    for (int y = 40; y < 88; y++) {
      for (int x = 280; x < 360; x++) {
        if (((x + y) & 1) == 0) rows[y][x] = true;
      }
    }
    // 斜线（1 点步进）
    for (int i = 0; i < 60; i++) {
      final int y = 92 + (i * 24 ~/ 60);
      final int x = 8 + i * 6;
      if (y < height && x < width) rows[y][x] = true;
    }
    return rows;
  }

  /// 测试图的完整帧序列（paperType → density → 图像分片 → 走纸）。
  ///
  /// 注意 seq 的语义：它是**同一条指令内的分片序号**，每条指令都从 0 开始。
  /// 早期版本误用全局递增序号，打印机对整串数据静默丢弃（2026-11-29 真机定位）。
  static List<Uint8List> testPrintPackets({
    int density = densityDeep,
    int feedLines = 300,
  }) {
    final Uint8List packed = packRows(testPattern());
    final List<Uint8List> chunks = chunk(packed);
    return <Uint8List>[
      paperTypePacket(),
      densityPacket(density),
      feedLinePacket(50),
      for (int i = 0; i < chunks.length; i++)
        imagePacket(chunks[i], remain: chunks.length - 1 - i),
      feedLinePacket(feedLines),
    ];
  }
}
