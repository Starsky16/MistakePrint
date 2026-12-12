import 'dart:typed_data';

import 'package:flutter/material.dart';

import '../figures/figure_store.dart';
import '../render/offscreen/print_renderer.dart';
import '../share/gallery_store.dart';
import '../share/media_picker.dart';
import '../state/app_prefs.dart';
import 'library_page.dart';
import 'print_home_page.dart';
import 'settings_page.dart';

/// 应用外壳：底部三个 tab —— 打印 / 图库 / 设置。
///
/// 为什么要有它：以前一打开就是一个大输入框，等于假设用户已经知道该干什么。
/// 现在先给「打什么」（首页入口），再给「打过的」（图库），最后才是参数（设置）。
///
/// 三个页面各自带 `Scaffold`，外壳只提供底部导航与状态保持（`IndexedStack`），
/// 切 tab 不会丢掉输入框里的内容。
class HomeShell extends StatefulWidget {
  const HomeShell({
    super.key,
    this.renderer = const PrintRenderer(),
    this.prefsStore = const AppPrefsStore(),
    this.galleryStore = const GalleryStore(),
    this.figureStoreProvider,
    this.pickImage = pickImageBytes,
  });

  final PrintRenderer renderer;
  final AppPrefsStore prefsStore;
  final GalleryStore galleryStore;
  /// 题图库来源；默认走应用支持目录，测试注入临时目录。
  final Future<FigureStore> Function()? figureStoreProvider;

  /// 选图实现，测试注入假实现以免碰平台通道。
  final Future<Uint8List?> Function() pickImage;

  @override
  State<HomeShell> createState() => _HomeShellState();
}

class _HomeShellState extends State<HomeShell> {
  int _index = 0;

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: IndexedStack(
        index: _index,
        children: <Widget>[
          PrintHomePage(
            renderer: widget.renderer,
            prefsStore: widget.prefsStore,
            galleryStore: widget.galleryStore,
            figureStoreProvider: widget.figureStoreProvider,
            pickImage: widget.pickImage,
            onOpenGallery: () => setState(() => _index = 1),
          ),
          LibraryPage(
            galleryStore: widget.galleryStore,
            figureStoreProvider: widget.figureStoreProvider,
            pickImage: widget.pickImage,
          ),
          const SettingsPage(),
        ],
      ),
      bottomNavigationBar: NavigationBar(
        selectedIndex: _index,
        onDestinationSelected: (int value) => setState(() => _index = value),
        destinations: const <NavigationDestination>[
          NavigationDestination(
            icon: Icon(Icons.edit_note_outlined),
            selectedIcon: Icon(Icons.edit_note),
            label: '打印',
          ),
          NavigationDestination(
            icon: Icon(Icons.photo_library_outlined),
            selectedIcon: Icon(Icons.photo_library),
            label: '图库',
          ),
          NavigationDestination(
            icon: Icon(Icons.tune_outlined),
            selectedIcon: Icon(Icons.tune),
            label: '设置',
          ),
        ],
      ),
    );
  }
}
