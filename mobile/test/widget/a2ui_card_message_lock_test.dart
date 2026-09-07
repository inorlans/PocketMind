import 'dart:convert';

import 'package:flutter/material.dart';
import 'package:flutter_screenutil/flutter_screenutil.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:genui/genui.dart' show A2uiMessage;
import 'package:pocketmind/a2ui/pocketmind_catalog.dart';
import 'package:pocketmind/page/chat/widgets/chat_message_widgets.dart';
import 'package:pocketmind/util/a2ui_card_util.dart';
import 'package:pocketmind/util/theme_data.dart';

const String _surfaceId = 'lock-widget-test';
const String _customCatalogId = pocketMindA2uiCatalogId;

List<A2uiMessage> _cardOperations() {
  final raw = [
    {
      'version': 'v0.9',
      'createSurface': {'surfaceId': _surfaceId, 'catalogId': _customCatalogId},
    },
    {
      'version': 'v0.9',
      'updateComponents': {
        'surfaceId': _surfaceId,
        'components': [
          {
            'id': 'root',
            'component': 'PocketChoiceCard',
            'title': '想深入哪个方向?',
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
    },
  ];
  return tryParseA2uiCard(jsonEncode(raw))!;
}

Widget _wrap(Widget child) {
  return ScreenUtilInit(
    designSize: const Size(375, 812),
    builder: (_, __) => MaterialApp(
      theme: ThemeData(
        extensions: const <ThemeExtension<dynamic>>[lightChatBubbleColors],
      ),
      home: Scaffold(body: child),
    ),
  );
}

void main() {
  group('A2uiCardMessage 卡片交互 + 提交锁定', () {
    testWidgets('未锁定:选方向只写入本地 dataModel,不触发提交', (tester) async {
      var submittedCount = 0;
      await tester.pumpWidget(
        _wrap(
          A2uiCardMessage(
            operations: _cardOperations(),
            onSubmitted: (_, _, _, _) => submittedCount++,
          ),
        ),
      );

      expect(find.byKey(const Key('a2ui-card-lock-barrier')), findsNothing);

      await tester.tap(find.text('热修复原理'));
      await tester.pump();
      expect(tester.takeException(), isNull);
      expect(submittedCount, 0);
    });

    testWidgets(
      '未锁定:选方向后点提交(event),触发 onSubmitted 并带上 actionName/actionContext/完整 dataModel',
      (tester) async {
        String? gotSurfaceId;
        String? gotActionName;
        Map<String, dynamic>? gotActionContext;
        Map<String, dynamic>? gotDataModel;
        await tester.pumpWidget(
          _wrap(
            A2uiCardMessage(
              operations: _cardOperations(),
              onSubmitted: (surfaceId, actionName, actionContext, dataModel) {
                gotSurfaceId = surfaceId;
                gotActionName = actionName;
                gotActionContext = actionContext;
                gotDataModel = dataModel;
              },
            ),
          ),
        );

        await tester.tap(find.text('自定义 ClassLoader'));
        await tester.pump();
        await tester.tap(find.text('确认选择'));
        await tester.pump();

        expect(tester.takeException(), isNull);
        expect(gotSurfaceId, _surfaceId);
        expect(gotActionName, 'submit_choice');
        expect(gotActionContext, {
          'selected': ['class-loader'],
        });
        expect(gotDataModel, isNotNull);
        expect(gotDataModel!['choice'], {
          'selected': ['class-loader'],
        });
      },
    );

    testWidgets('已锁定:整体包一层 AbsorbPointer 拦截触摸,并按 lockedDataModel 定格显示', (
      tester,
    ) async {
      var submittedCount = 0;
      await tester.pumpWidget(
        _wrap(
          A2uiCardMessage(
            operations: _cardOperations(),
            lockedDataModel: {
              'choice': {
                'selected': ['hotfix'],
              },
            },
            onSubmitted: (_, _, _, _) => submittedCount++,
          ),
        ),
      );

      expect(find.byKey(const Key('a2ui-card-lock-barrier')), findsOneWidget);

      // AbsorbPointer 拦截了触摸,点提交按钮不应该触发任何提交回调。
      await tester.tap(find.text('确认选择'), warnIfMissed: false);
      await tester.pump();
      expect(tester.takeException(), isNull);
      expect(submittedCount, 0);
    });
  });
}
