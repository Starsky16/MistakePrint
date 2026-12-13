import 'dart:typed_data';

/// 喵喵机 P1 经典蓝牙（SPP）指令帧构造。
///
/// 协议事实来源：2026-12-13 抓官方 App 的 HCI 日志 + 反编译 APK
/// （`com.paperang.libprinter.utils.CommUtil.packData_02`）实证，帧结构为
/// `[0x02][cmd][分包序号][len u16 LE][payload][crc32 u32 LE][0x03]`。
///
/// 与打印机交互的硬事实（每条都对着抓包里的真帧验证过）：
/// - 第三个字节是**分包序号**（0、1、2…），同一条指令内从 0 开始；不是「剩余帧数」。
/// - CRC 是标准 zlib CRC32（poly 0xEDB88320），但**种子按命令分**：`cmd == 0x18`
///   用固定 [kCrcSeed]（0x35769521），其余命令用会话密钥；官方 `initCrc32Key()`
///   从 `CRC32TAB[random]` 里取，而 `T[0] == 0`，P1L 实测退化成 0，故用 [kCrcSeedSession]。
/// - 点阵不压缩：SPP 直连发的是原始 1 位点阵（`MMJ_PrinterImgBinData` 只做缩放 + 误差扩散）。
/// - 官方每包切 **960 字节 = 48 × 20 行**，见 [kChunkBytes]。
///
/// 本文件只做纯字节拼装，不涉及蓝牙，便于单测。
class MmjProtocol {
  MmjProtocol._();

  /// `cmd == 0x18` 专用 CRC32 种子。其它命令用它只会被固件静默丢弃或忽略。
  static const int kCrcSeed = 0x35769521;

  /// 会话 CRC32 种子。官方 `initCrc32Key()` 取 `CRC32TAB[random]`，`T[0] == 0`，
  /// P1L 实测就是 0（抓包里 0x0A/0x19/0x2C/0x30/0x42 等帧逐帧验过）。
  static const int kCrcSeedSession = 0;

  /// 需要固定种子的命令号（官方 `crc32_standard`），目前只见 0x18。
  static const int cmdCrcStandard = 0x18;

  /// 每行字节数：384 点 / 8。
  static const int kRowBytes = 48;

  /// 每包字节数 = 48 × 20 行。官方 App 就按这个切，行数与打印机行缓冲对齐。
  static const int kChunkBytes = kRowBytes * kRowsPerChunk;

  /// 每包行数。
  static const int kRowsPerChunk = 20;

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
  /// [index] 是**同一条指令内的分包序号**（官方 `packPerBytes(list, cmd, index)`
  /// 直接把 index 写进第三字节）。⚠️ 旧实现把它当「剩余帧数」并配合全局递增序号，
  /// 那是错的——2026-12-13 抓包逐帧比对官方数据后更正。
  static Uint8List packet(int cmd, int index, List<int> payload) {
    final int len = payload.length;
    final Uint8List out = Uint8List(10 + len);
    out[0] = 0x02;
    out[1] = cmd & 0xFF;
    out[2] = index & 0xFF;
    out[3] = len & 0xFF;
    out[4] = (len >> 8) & 0xFF;
    out.setRange(5, 5 + len, payload);
    final int crc = crc32(payload, crcSeedFor(cmd));
    out[5 + len] = crc & 0xFF;
    out[6 + len] = (crc >> 8) & 0xFF;
    out[7 + len] = (crc >> 16) & 0xFF;
    out[8 + len] = (crc >> 24) & 0xFF;
    out[9 + len] = 0x03;
    return out;
  }

  /// 按命令选 CRC 种子：只有 [cmdCrcStandard]（0x18）用固定种子，其余用会话种子。
  static int crcSeedFor(int cmd) =>
      (cmd & 0xFF) == cmdCrcStandard ? kCrcSeed : kCrcSeedSession;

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
  static Uint8List densityPacket(int density, {int index = 0}) =>
      packet(cmdSetDensity, index, <int>[density & 0xFF]);

  /// 纸张类型帧（payload 单字节，0 = 普通纸）。
  static Uint8List paperTypePacket({int paperType = 0, int index = 0}) =>
      packet(cmdSetPaperType, index, <int>[paperType & 0xFF]);

  /// 走纸帧（payload 为 u16 LE 行数）。
  static Uint8List feedLinePacket(int lines, {int index = 0}) => packet(
        cmdFeedLine,
        index,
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

  /// 发图帧：整幅点阵一次下发（调用方负责按 [kChunkBytes] 分片）。
  static Uint8List imagePacket(Uint8List packed, {int index = 0}) =>
      packet(cmdPrintData, index, packed);

  /// 按 [kChunkBytes]（960 字节 = 20 行）切片，与官方 App 一致。
  ///
  /// 行数和打印机行缓冲对齐是硬要求：切 1008（21 行）会让每包跨行错位。
  static List<Uint8List> chunk(Uint8List data, {int max = kChunkBytes}) {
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
  /// 图像分片按官方语义带上**分包序号** `0..n-1`（第三字节），其余指令序号恒为 0。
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
        imagePacket(chunks[i], index: i),
      feedLinePacket(feedLines),
    ];
  }
}
