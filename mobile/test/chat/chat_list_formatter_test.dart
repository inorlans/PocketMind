import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:pocketmind/a2ui/pocketmind_catalog.dart';
import 'package:pocketmind/model/chat_message.dart';
import 'package:pocketmind/page/chat/chat_list/chat_list_formatter.dart';
import 'package:pocketmind/page/chat/chat_list/chat_list_item.dart';
import 'package:pocketmind/providers/chat_providers.dart';

ChatMessage _msg(String uuid, String role, {String messageType = 'TEXT'}) {
  return ChatMessage()
    ..uuid = uuid
    ..sessionUuid = 's-1'
    ..role = role
    ..messageType = messageType
    ..content = uuid;
}

const String _customCatalogId = pocketMindA2uiCatalogId;

ChatMessage _cardMsg(String uuid, String surfaceId) {
  return ChatMessage()
    ..uuid = uuid
    ..sessionUuid = 's-1'
    ..role = 'TOOL_RESULT'
    ..messageType = 'TOOL_RESULT'
    ..content = jsonEncode({
      'version': 'v0.9',
      'createSurface': {'surfaceId': surfaceId, 'catalogId': _customCatalogId},
    });
}

ChatMessage _submissionMsg(
  String uuid,
  String surfaceId,
  Map<String, dynamic> dataModel,
) {
  return ChatMessage()
    ..uuid = uuid
    ..sessionUuid = 's-1'
    ..role = 'USER'
    ..messageType = 'TEXT'
    ..content = jsonEncode({'surfaceId': surfaceId, 'dataModel': dataModel});
}

/// 后端真实落库形状:卡片的 A2UI envelope 藏在工具结果包装的 `result` 字符串里。
ChatMessage _wrappedCardMsg(String uuid, String toolCallId, String surfaceId) {
  return ChatMessage()
    ..uuid = uuid
    ..sessionUuid = 's-1'
    ..role = 'TOOL_RESULT'
    ..messageType = 'TOOL_RESULT'
    ..content = jsonEncode({
      'toolCallId': toolCallId,
      'name': 'renderChoiceCard',
      'result': jsonEncode({
        'version': 'v0.9',
        'createSurface': {
          'surfaceId': surfaceId,
          'catalogId': _customCatalogId,
        },
      }),
    });
}

ChatMessage _toolCallMsg(
  String uuid,
  String toolCallId, {
  String name = 'searchMemory',
  String arguments = '{"query":"x"}',
}) {
  return ChatMessage()
    ..uuid = uuid
    ..sessionUuid = 's-1'
    ..role = 'TOOL_CALL'
    ..messageType = 'TOOL_CALL'
    ..content = jsonEncode({
      'toolCallId': toolCallId,
      'name': name,
      'arguments': arguments,
    });
}

ChatMessage _toolResultMsg(
  String uuid,
  String toolCallId, {
  String name = 'searchMemory',
  String result = '命中 3 条相关记忆',
}) {
  return ChatMessage()
    ..uuid = uuid
    ..sessionUuid = 's-1'
    ..role = 'TOOL_RESULT'
    ..messageType = 'TOOL_RESULT'
    ..content = jsonEncode({
      'toolCallId': toolCallId,
      'name': name,
      'result': result,
    });
}

List<ChatListMessageItem> _messageItems(List<ChatMessage> messages) {
  return buildChatListItems(
    messages: messages,
    sendState: const ChatSendState.idle(),
  ).whereType<ChatListMessageItem>().toList();
}

void main() {
  group('buildChatListItems isLastOfTurn', () {
    test('单轮纯文本对话:USER 不是 turn 结尾,ASSISTANT 回复是', () {
      final items = _messageItems([
        _msg('u1', 'USER'),
        _msg('a1', 'ASSISTANT'),
      ]);
      expect(items.map((e) => e.message.uuid), ['u1', 'a1']);
      expect(items[0].isLastOfTurn, isFalse);
      expect(items[1].isLastOfTurn, isTrue);
    });

    test('一轮回复拆成文本+工具调用+文本+卡片:只有最后一块 isLastOfTurn=true', () {
      final items = _messageItems([
        _msg('u1', 'USER'),
        _msg('a1', 'ASSISTANT'),
        _msg('call1', 'TOOL_CALL', messageType: 'TOOL_CALL'),
        _msg('result1', 'TOOL_RESULT', messageType: 'TOOL_RESULT'),
        _msg('a2', 'ASSISTANT'),
      ]);
      final byUuid = {for (final item in items) item.message.uuid: item};
      expect(byUuid['u1']!.isLastOfTurn, isFalse);
      expect(byUuid['a1']!.isLastOfTurn, isFalse);
      expect(byUuid['call1']!.isLastOfTurn, isFalse);
      expect(byUuid['result1']!.isLastOfTurn, isFalse);
      expect(byUuid['a2']!.isLastOfTurn, isTrue);
    });

    test('两轮对话:每一轮各自的最后一块都是 isLastOfTurn=true', () {
      final items = _messageItems([
        _msg('u1', 'USER'),
        _msg('a1', 'ASSISTANT'),
        _msg('u2', 'USER'),
        _msg('call2', 'TOOL_CALL', messageType: 'TOOL_CALL'),
        _msg('a2', 'ASSISTANT'),
      ]);
      final byUuid = {for (final item in items) item.message.uuid: item};
      expect(byUuid['a1']!.isLastOfTurn, isTrue);
      expect(byUuid['call2']!.isLastOfTurn, isFalse);
      expect(byUuid['a2']!.isLastOfTurn, isTrue);
      expect(byUuid['u1']!.isLastOfTurn, isFalse);
      expect(byUuid['u2']!.isLastOfTurn, isFalse);
    });

    test('一轮以卡片(TOOL_RESULT)结束:卡片本身 isLastOfTurn=true', () {
      final items = _messageItems([
        _msg('u1', 'USER'),
        _msg('a1', 'ASSISTANT'),
        _msg('card1', 'TOOL_RESULT', messageType: 'TOOL_RESULT'),
      ]);
      final byUuid = {for (final item in items) item.message.uuid: item};
      expect(byUuid['a1']!.isLastOfTurn, isFalse);
      expect(byUuid['card1']!.isLastOfTurn, isTrue);
    });
  });

  group('buildChatListItems 卡片提交锁定(D15)', () {
    test('卡片后面有对应 surfaceId 的提交交互消息 → lockedDataModel 非空', () {
      final items = _messageItems([
        _msg('u1', 'USER'),
        _cardMsg('card1', 'surface-a'),
        _submissionMsg('sub1', 'surface-a', {
          'choice': {'topic': 'B'},
        }),
      ]);
      final byUuid = {for (final item in items) item.message.uuid: item};
      expect(byUuid['card1']!.lockedDataModel, {
        'choice': {'topic': 'B'},
      });
    });

    test('卡片没有对应的提交交互消息 → lockedDataModel 为 null', () {
      final items = _messageItems([
        _msg('u1', 'USER'),
        _cardMsg('card1', 'surface-a'),
      ]);
      final byUuid = {for (final item in items) item.message.uuid: item};
      expect(byUuid['card1']!.lockedDataModel, isNull);
    });

    test('两张卡片各自 surfaceId 独立:只有匹配的那张锁定', () {
      final items = _messageItems([
        _cardMsg('card1', 'surface-a'),
        _cardMsg('card2', 'surface-b'),
        _submissionMsg('sub1', 'surface-a', {'x': 1}),
      ]);
      final byUuid = {for (final item in items) item.message.uuid: item};
      expect(byUuid['card1']!.lockedDataModel, {'x': 1});
      expect(byUuid['card2']!.lockedDataModel, isNull);
    });

    test('普通文本消息不受影响,lockedDataModel 始终为 null', () {
      final items = _messageItems([
        _msg('u1', 'USER'),
        _msg('a1', 'ASSISTANT'),
      ]);
      final byUuid = {for (final item in items) item.message.uuid: item};
      expect(byUuid['u1']!.lockedDataModel, isNull);
      expect(byUuid['a1']!.lockedDataModel, isNull);
    });

    test('提交交互消息不渲染成气泡,只驱动锁定态', () {
      final items = _messageItems([
        _msg('u1', 'USER'),
        _cardMsg('card1', 'surface-a'),
        _submissionMsg('sub1', 'surface-a', {'x': 1}),
      ]);
      final uuids = items.map((e) => e.message.uuid).toList();
      expect(uuids, isNot(contains('sub1')));
      expect(uuids, containsAll(['u1', 'card1']));
      final byUuid = {for (final item in items) item.message.uuid: item};
      expect(byUuid['card1']!.lockedDataModel, {'x': 1});
    });

    test('提交消息不抢占 isLastUserMsg / isLastOfTurn', () {
      final items = _messageItems([
        _msg('u1', 'USER'),
        _cardMsg('card1', 'surface-a'),
        _submissionMsg('sub1', 'surface-a', {'x': 1}),
      ]);
      final byUuid = {for (final item in items) item.message.uuid: item};
      // u1 仍是最后一条可编辑 USER 消息(提交消息不算)
      expect(byUuid['u1']!.isLastUserMsg, isTrue);
      // 卡片是这一轮最后一块可见消息(后面只剩被隐藏的提交消息)
      expect(byUuid['card1']!.isLastOfTurn, isTrue);
    });
  });

  group('buildChatListItems 工具调用合并', () {
    test('TOOL_CALL 配到 TOOL_RESULT → 不单独成块,参数挂到 TOOL_RESULT 上', () {
      final items = _messageItems([
        _msg('u1', 'USER'),
        _toolCallMsg('call1', 'tc-1'),
        _toolResultMsg('result1', 'tc-1'),
      ]);
      expect(items.map((e) => e.message.uuid), ['u1', 'result1']);
      final byUuid = {for (final item in items) item.message.uuid: item};
      expect(byUuid['result1']!.toolArguments, '{"query":"x"}');
    });

    test('没有结果的孤儿 TOOL_CALL 仍单独成块', () {
      final items = _messageItems([
        _msg('u1', 'USER'),
        _toolCallMsg('call1', 'tc-1'),
      ]);
      expect(items.map((e) => e.message.uuid), ['u1', 'call1']);
      // 参数在孤儿自己的 content 里,不需要从别处带过来
      expect(items.last.toolArguments, isNull);
    });

    test('多次工具调用按 toolCallId 各自配对,不会串味', () {
      final items = _messageItems([
        _toolCallMsg('call1', 'tc-1', arguments: '{"query":"a"}'),
        _toolCallMsg('call2', 'tc-2', arguments: '{"query":"b"}'),
        _toolResultMsg('result2', 'tc-2'),
        _toolResultMsg('result1', 'tc-1'),
      ]);
      expect(items.map((e) => e.message.uuid), ['result2', 'result1']);
      final byUuid = {for (final item in items) item.message.uuid: item};
      expect(byUuid['result1']!.toolArguments, '{"query":"a"}');
      expect(byUuid['result2']!.toolArguments, '{"query":"b"}');
    });

    test('卡片工具:TOOL_CALL 不成块,只剩卡片本身,锁定态照常推导', () {
      final items = _messageItems([
        _msg('u1', 'USER'),
        _toolCallMsg('call1', 'tc-1', name: 'renderChoiceCard'),
        _wrappedCardMsg('card1', 'tc-1', 'surface-a'),
        _submissionMsg('sub1', 'surface-a', {'x': 1}),
      ]);
      expect(items.map((e) => e.message.uuid), ['u1', 'card1']);
      expect(items.last.lockedDataModel, {'x': 1});
    });
  });
}
