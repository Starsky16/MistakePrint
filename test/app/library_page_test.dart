// 图库页（题图 / 输出两段）测试。
//
// 全部用内存实现：题图库换成内存版、选图走注入的函数、相册是空的。这样整条
// 交互链在 fake async 下就能跑完，不必等真实文件 IO。

import 'dart:io';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:image/image.dart' as img;
import 'package:mistake_print/app/library_page.dart';
import 'package:mistake_print/figures/figure_store.dart';
import 'package:mistake_print/share/gallery_store.dart';

/// 空相册：图库的「输出」段什么都不显示，也不碰原生。
class EmptyGalleryStore extends GalleryStore {
  const EmptyGalleryStore();

  @override
  Future<List<GalleryImage>> list() async => const <GalleryImage>[];

  @override
  Future<int> totalSize() async => 0;
}

/// 内存版题图库：绕开真实文件 IO（fake async 里不会完成）。
class MemoryFigureStore extends FigureStore {
  MemoryFigureStore() : super(root: Directory('/tmp/figlib-memory'));

  final Map<String, FigureEntry> entries = <String, FigureEntry>{};

  @override
  Future<List<String>> list() async => entries.keys.toList();

  @override
  Future<List<FigureEntry>> listAll() async => entries.values.toList();

  @override
  Future<FigureEntry?> find(String id) async => entries[id];

  @override
  Future<void> save(FigureEntry entry, {Uint8List? rasterPng}) async {
    entries[entry.id] = entry;
  }

  @override
  Future<void> delete(String id) async {
    entries.remove(id);
  }
}

Uint8List tinyPng({int width = 32, int height = 16}) {
  final img.Image canvas = img.Image(width: width, height: height);
  for (int y = 0; y < height; y++) {
    for (int x = 0; x < width; x++) {
      final int v = (x * 255 / (width - 1)).round();
      canvas.setPixelRgba(x, y, v, v, v, 255);
    }
  }
  return Uint8List.fromList(img.encodePng(canvas));
}

void main() {
  late MemoryFigureStore store;

  setUp(() {
    store = MemoryFigureStore();
  });

  Widget page({bool cancel = false}) => MaterialApp(
    home: LibraryPage(
      galleryStore: const EmptyGalleryStore(),
      figureStoreProvider: () async => store,
      pickImage: () async => cancel ? null : tinyPng(),
    ),
  );

  testWidgets('图库分题图与输出两段', (WidgetTester tester) async {
    await tester.pumpWidget(page());
    await tester.pumpAndSettle();

    expect(find.text('题图'), findsOneWidget);
    expect(find.text('输出'), findsOneWidget);
  });

  testWidgets('题图库为空时给出空态', (WidgetTester tester) async {
    await tester.pumpWidget(page());
    await tester.pumpAndSettle();

    expect(find.text('还没有题图素材'), findsOneWidget);
  });

  testWidgets('从相册加图后出现在题图列表', (WidgetTester tester) async {
    await tester.pumpWidget(page());
    await tester.pumpAndSettle();

    await tester.tap(find.text('从相册加图'));
    await tester.pumpAndSettle();

    // 列表项 + SnackBar 提示都会带 [[fig1]]，这里精确找列表项那条。
    expect(find.text('[[fig1]]  ·  点击复制引用'), findsOneWidget);
    expect(find.text('还没有题图素材'), findsNothing);
    expect(store.entries.keys, <String>['fig1']);
    expect(store.entries['fig1']!.raster, isNotNull);
  });

  testWidgets('用户取消选图时什么都不发生', (WidgetTester tester) async {
    await tester.pumpWidget(page(cancel: true));
    await tester.pumpAndSettle();

    await tester.tap(find.text('从相册加图'));
    await tester.pumpAndSettle();

    expect(find.text('还没有题图素材'), findsOneWidget);
    expect(store.entries, isEmpty);
  });

  testWidgets('删除题图后列表回空态', (WidgetTester tester) async {
    await tester.pumpWidget(page());
    await tester.pumpAndSettle();
    await tester.tap(find.text('从相册加图'));
    await tester.pumpAndSettle();

    await tester.tap(find.byIcon(Icons.delete_outline));
    await tester.pumpAndSettle();

    await tester.tap(find.text('删除'));
    await tester.pumpAndSettle();

    expect(find.text('还没有题图素材'), findsOneWidget);
    expect(store.entries, isEmpty);
  });
}
