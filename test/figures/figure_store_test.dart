// 题图库存储测试。
//
// 索引与 PNG 分文件存，所以重点在「文件坏了怎么办」：索引缺失/损坏时当空库、
// PNG 缺失的条目从列表里消失、删除只删自己的东西。

import 'dart:io';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/figures/figure_store.dart';

Uint8List bytesOf(String marker) =>
    Uint8List.fromList(<int>[0x89, 0x50, 0x4E, 0x47, ...marker.codeUnits]);

FigureEntry entryOf(String id, {String marker = 'a'}) => FigureEntry(
      id: id,
      name: '图 $id',
      kind: 'function',
      boundingbox: '-6,6,6,-6',
      jessieCode: 'f1 = functiongraph(x^2);',
      png: bytesOf(marker),
    );

void main() {
  late Directory root;
  late FigureStore store;

  setUp(() {
    root = Directory.systemTemp.createTempSync('figures');
    store = FigureStore(root: root);
  });

  tearDown(() {
    if (root.existsSync()) root.deleteSync(recursive: true);
  });

  test('保存后能按 id 取回 PNG 与名称', () async {
    await store.save(entryOf('fig1', marker: 'one'));
    final FigureEntry? got = await store.find('fig1');
    expect(got, isNotNull);
    expect(got!.name, '图 fig1');
    expect(got.png, bytesOf('one'));
    expect(got.boundingbox, '-6,6,6,-6');
    expect(await store.list(), <String>['fig1']);
  });

  test('同 id 重复保存是覆盖，不是追加索引', () async {
    await store.save(entryOf('fig1', marker: 'old'));
    await store.save(entryOf('fig1', marker: 'new'));
    expect(await store.list(), <String>['fig1']);
    expect((await store.find('fig1'))!.png, bytesOf('new'));
  });

  test('删除只删文件与索引项，不影响别的图', () async {
    await store.save(entryOf('fig1'));
    await store.save(entryOf('fig2', marker: 'b'));
    await store.delete('fig1');
    expect(await store.find('fig1'), isNull);
    expect(await store.list(), <String>['fig2']);
  });

  test('索引坏掉时当空库，不抛', () async {
    await store.save(entryOf('fig1'));
    File('${root.path}/figures/index.json').writeAsStringSync('{ 半截');
    expect(await store.list(), isEmpty);
    expect(await store.find('fig1'), isNull);
  });

  test('PNG 文件被外部删掉时，索引项不生效', () async {
    await store.save(entryOf('fig1'));
    File('${root.path}/figures/fig1.png').deleteSync();
    expect(await store.find('fig1'), isNull);
    expect(await store.listMeta(), isEmpty);
  });

  test('loadPngs 跳过缺失的 id', () async {
    await store.save(entryOf('fig1', marker: 'a'));
    await store.save(entryOf('fig2', marker: 'b'));
    final Map<String, Uint8List> loaded =
        await store.loadPngs(<String>['fig1', 'fig2', 'fig9']);
    expect(loaded.keys, <String>['fig1', 'fig2']);
    expect(loaded['fig2'], bytesOf('b'));
  });

  group('nextFigureId', () {
    test('空库从 fig1 开始', () {
      expect(nextFigureId(<String>[]), 'fig1');
    });

    test('取最大编号加一，不复用空洞', () {
      expect(nextFigureId(<String>['fig1', 'fig3']), 'fig4');
      expect(nextFigureId(<String>['fig2']), 'fig3');
    });

    test('不认识的名字不影响计数', () {
      expect(nextFigureId(<String>['chart', 'figA', 'fig02']), 'fig3');
    });
  });
}
