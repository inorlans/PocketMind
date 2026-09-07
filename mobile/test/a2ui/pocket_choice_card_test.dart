import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:genui/genui.dart';
import 'package:flutter_streaming_text_markdown/flutter_streaming_text_markdown.dart';
import 'package:pocketmind/a2ui/pocketmind_catalog.dart';
import 'package:pocketmind/a2ui/pocket_primitives.dart';

void main() {
  test('自定义 Catalog 暴露 PocketMind 业务组件', () {
    expect(pocketMindA2uiCatalog.catalogId, pocketMindA2uiCatalogId);
    expect(pocketMindA2uiCatalog.items.map((item) => item.name), [
      'PocketColumn',
      'PocketText',
      'PocketButton',
      'PocketChoiceCard',
      'PocketInfoCard',
      'PocketNoteActionList',
    ]);
  });

  testWidgets('PocketChoiceCard 渲染自定义样式并提交选中值', (tester) async {
    final controller = SurfaceController(catalogs: [pocketMindA2uiCatalog]);
    addTearDown(controller.dispose);

    const surfaceId = 'custom-choice-card-test';
    controller.handleMessage(
      A2uiMessage.fromJson({
        'version': 'v0.9',
        'createSurface': {
          'surfaceId': surfaceId,
          'catalogId': pocketMindA2uiCatalogId,
        },
      }),
    );
    controller.handleMessage(
      A2uiMessage.fromJson({
        'version': 'v0.9',
        'updateComponents': {
          'surfaceId': surfaceId,
          'components': [
            {
              'id': 'root',
              'component': 'PocketChoiceCard',
              'title': '请选择一个方向',
              'items': [
                {
                  'value': 'hotfix',
                  'title': '热修复原理',
                  'description': '了解运行时替换的基本机制',
                },
                {
                  'value': 'class-loader',
                  'title': '自定义 ClassLoader',
                  'description': '看看类加载边界如何设计',
                },
              ],
            },
          ],
        },
      }),
    );

    await tester.pumpWidget(
      MaterialApp(
        home: Scaffold(
          body: Surface(surfaceContext: controller.contextFor(surfaceId)),
        ),
      ),
    );
    await tester.pump();

    expect(find.text('请选择一个方向'), findsOneWidget);
    expect(find.text('热修复原理'), findsOneWidget);
    expect(find.text('自定义 ClassLoader'), findsOneWidget);

    await tester.tap(find.text('自定义 ClassLoader'));
    await tester.pump();
    expect(
      controller.store
          .getDataModel(surfaceId)
          .getValue<List<Object?>>(DataPath('/choice/selected')),
      ['class-loader'],
    );

    final submitted = controller.onSubmit.first;
    await tester.tap(find.text('确认选择'));
    final message = await submitted;
    final interaction = message.parts.uiInteractionParts.single.interaction;
    final action =
        (jsonDecode(interaction) as Map<String, dynamic>)['action']
            as Map<String, dynamic>;
    expect(action['name'], 'submit_choice');
    expect(action['context'], {
      'selected': ['class-loader'],
    });
  });

  testWidgets('PocketText 继续渲染 Markdown，而不是显示原始标记', (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(body: PocketText(text: '## 类加载器\n\n这是 **重点**。')),
      ),
    );

    expect(find.byType(StreamingTextMarkdown), findsOneWidget);
    expect(find.text('## 类加载器'), findsNothing);
  });
}
