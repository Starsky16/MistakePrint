import 'dart:typed_data';

import 'package:flutter/material.dart';

import '../figures/figure_store.dart';
import '../share/gallery_store.dart';
import '../share/media_picker.dart';
import 'figure_library_tab.dart';
import 'image_store_page.dart';

/// 图库 tab：两段 —— 题图（能插进正文的素材）与输出（打过的成品）。
///
/// 分两段是因为它们回答的是不同问题：「我要往题里插图」和「我上次打的那张在哪」。
/// 混在一列里会让两件事都难找。
class LibraryPage extends StatefulWidget {
  const LibraryPage({
    super.key,
    this.galleryStore = const GalleryStore(),
    this.figureStoreProvider,
    this.pickImage = pickImageBytes,
  });

  final GalleryStore galleryStore;
  final Future<FigureStore> Function()? figureStoreProvider;

  /// 选图实现，测试注入假实现。
  final Future<Uint8List?> Function() pickImage;

  @override
  State<LibraryPage> createState() => _LibraryPageState();
}

class _LibraryPageState extends State<LibraryPage> {
  @override
  Widget build(BuildContext context) {
    return DefaultTabController(
      length: 2,
      child: Scaffold(
        appBar: AppBar(
          title: const Text('图库'),
          bottom: const TabBar(
            tabs: <Widget>[
              Tab(text: '题图'),
              Tab(text: '输出'),
            ],
          ),
        ),
        body: TabBarView(
          children: <Widget>[
            FigureLibraryTab(
              storeProvider: widget.figureStoreProvider,
              pickImage: widget.pickImage,
            ),
            ImageStorePage(store: widget.galleryStore, embedded: true),
          ],
        ),
      ),
    );
  }
}
