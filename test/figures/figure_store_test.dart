// 题图库存储测试。
//
// 现在库里存的是表达式而不是 PNG，所以重点变成：图形规格能不能原样往返、
// 旧格式（第一期存 PNG 的记录）怎么降级、索引坏了会不会带崩整个库。

import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:mistake_print/figures/figure_store.dart';
import 'package:mistake_print/figures/function_spec.dart';

FunctionFigure figureOf({String expr = 'x^2-2', double xMin = -6, double xMax = 6}) =>
    buildFunctionFigure(expressions: <String>[expr], xMin: xMin, xMax: xMax);

FigureEntry entryOf(String id, {String expr = 'x^2-2'}) => FigureEntry(
  id: id,
  name: '图 $id',
  kind: 'function',
  figure: figureOf(expr: expr),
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

  test('保存后能按 id 取回表达式与范围', () async {
    await store.save(entryOf('fig1'));
    final FigureEntry? got = await store.find('fig1');
    expect(got, isNotNull);
    expect(got!.name, '图 fig1');
    expect(got.figure.expressions, <String>['x^2-2']);
    expect(got.figure.xMin, -6);
    expect(got.figure.xMax, 6);
    expect(got.reference, '[[fig1]]');
    expect(await store.list(), <String>['fig1']);
  });

  test('同 id 重复保存是覆盖，不是追加索引', () async {
    await store.save(entryOf('fig1', expr: 'x'));
    await store.save(entryOf('fig1', expr: 'x^3'));
    expect(await store.list(), <String>['fig1']);
    expect((await store.find('fig1'))!.figure.expressions, <String>['x^3']);
  });

  test('删除只删索引项，不影响别的图', () async {
    await store.save(entryOf('fig1'));
    await store.save(entryOf('fig2', expr: 'x'));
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

  test('索引缺失时当空库', () async {
    expect(await store.list(), isEmpty);
    expect(await store.listAll(), isEmpty);
    expect(await store.load(<String>['fig1']), isEmpty);
  });

  test('第一期旧记录（只有 jessieCode 与 boundingbox）还原不出图形', () async {
    // 手工写一份旧格式索引：第一期存的是 PNG 路径 + jessieCode，没有 figure 字段。
    final Directory dir = Directory('${root.path}/figures')
      ..createSync(recursive: true);
    File('${dir.path}/index.json').writeAsStringSync(
      '[{"id":"fig1","name":"旧图","kind":"function",'
      '"boundingbox":"-6,6,6,-6","jessieCode":"f1 = functiongraph(x);"}]',
    );
    // id 还在（题干里的引用不会突然断），但内容还原不出来 ⇒ 当作找不到，版式层画占位框。
    expect(await store.list(), <String>['fig1']);
    expect(await store.find('fig1'), isNull);
    expect(await store.listAll(), isEmpty);
    expect(await store.load(<String>['fig1']), isEmpty);
  });

  test('load 只取被引用的 id，并跳过缺失项', () async {
    await store.save(entryOf('fig1', expr: 'x'));
    await store.save(entryOf('fig2', expr: 'x^2'));
    final Map<String, FigureEntry> loaded = await store.load(<String>[
      'fig1',
      'fig2',
      'fig9',
    ]);
    expect(loaded.keys, <String>['fig1', 'fig2']);
    expect(loaded['fig2']!.figure.expressions, <String>['x^2']);
  });

  test('load 传空集合直接返回空表', () async {
    await store.save(entryOf('fig1'));
    expect(await store.load(<String>[]), isEmpty);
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
