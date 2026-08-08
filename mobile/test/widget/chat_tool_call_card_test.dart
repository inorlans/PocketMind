import 'package:flutter/material.dart';
import 'package:flutter_screenutil/flutter_screenutil.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:pocketmind/model/chat_message.dart';
import 'package:pocketmind/page/chat/widgets/chat_message_widgets.dart';
import 'package:pocketmind/util/theme_data.dart';

ChatMessage _message(String messageType, String content) {
  return ChatMessage()
    ..uuid = 'm-1'
    ..sessionUuid = 's-1'
    ..role = messageType
    ..messageType = messageType
    ..content = content;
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
  group('ChatToolCallCard', () {
    testWidgets('孤儿 TOOL_CALL 显示"调用了 {工具名}",详情里结果为空', (tester) async {
      final message = _message(
        'TOOL_CALL',
        '{"toolCallId":"call_1","name":"searchMemory","arguments":"{\\"query\\":\\"x\\"}"}',
      );
      await tester.pumpWidget(_wrap(ChatToolCallCard(message: message)));

      expect(find.text('调用了 searchMemory'), findsOneWidget);

      await tester.tap(find.byIcon(Icons.chevron_right));
      await tester.pumpAndSettle();

      // 参数按 JSON 缩进美化后展示,结果一栏兜底文案。
      expect(find.textContaining('"query": "x"'), findsOneWidget);
      expect(find.text('无结果'), findsOneWidget);
    });

    testWidgets('TOOL_RESULT 显示"{工具名} 已完成",点击弹窗显示配对的参数和结果', (
      tester,
    ) async {
      final message = _message(
        'TOOL_RESULT',
        '{"toolCallId":"call_1","name":"searchMemory","result":"命中 3 条相关记忆"}',
      );
      await tester.pumpWidget(
        _wrap(
          ChatToolCallCard(
            message: message,
            toolArguments: '{"query":"上次讨论的方案"}',
          ),
        ),
      );

      expect(find.text('searchMemory 已完成'), findsOneWidget);
      expect(find.text('命中 3 条相关记忆'), findsNothing);

      await tester.tap(find.byIcon(Icons.chevron_right));
      await tester.pumpAndSettle();

      expect(find.text('命中 3 条相关记忆'), findsOneWidget);
      expect(find.textContaining('"query": "上次讨论的方案"'), findsOneWidget);
    });

    testWidgets('content 不是合法 JSON 时优雅降级,不崩溃', (tester) async {
      final message = _message('TOOL_RESULT', '不是 JSON 的纯文本');
      await tester.pumpWidget(_wrap(ChatToolCallCard(message: message)));

      expect(tester.takeException(), isNull);
      expect(find.text('工具 已完成'), findsOneWidget);
    });
  });
}
