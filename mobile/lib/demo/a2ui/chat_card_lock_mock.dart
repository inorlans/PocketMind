import 'dart:convert';

import 'package:pocketmind/a2ui/pocketmind_catalog.dart';
import 'package:pocketmind/model/chat_message.dart';

/// 卡片交互 + 提交锁定的固定 mock 场景,供 debug 预览页验证:
/// - 卡片一已经有对应的"提交交互"消息,reload 后应该锁定、定格显示。
/// - 卡片二没有,reload 后应该仍可交互。
/// 两张卡片都带三种交互(选方向写本地 dataModel、"查看文档"走本地
/// functionCall、"提交选择"走 event 往返),用来验证这三种交互方式都不
/// 出问题——只有 event 往返才会经 [ChatSendState] 之外的挂点触发提交。

const String _customCatalogId = pocketMindA2uiCatalogId;

List<ChatMessage> buildChatCardLockMockMessages(String sessionUuid) {
  final messages = <ChatMessage>[
    _textMessage(sessionUuid, 'lock-u1', 'USER', '有什么方向可以深入讲讲?'),
    _textMessage(sessionUuid, 'lock-a1', 'ASSISTANT', '给你一张卡片,选一个方向。'),
    _interactiveCardMessage(
      sessionUuid,
      'lock-card-locked',
      'lock-demo-locked',
    ),
    _submissionMessage(
      sessionUuid,
      'lock-sub-1',
      surfaceId: 'lock-demo-locked',
      dataModel: {
        'choice': {
          'selected': ['hotfix'],
        },
      },
    ),
    _textMessage(sessionUuid, 'lock-a2', 'ASSISTANT', '收到,已经记下你的选择。再给你一张新的。'),
    _interactiveCardMessage(sessionUuid, 'lock-card-open', 'lock-demo-open'),
  ];

  String? previousUuid;
  for (final message in messages) {
    message.parentUuid = previousUuid;
    previousUuid = message.uuid;
  }
  return messages;
}

ChatMessage _textMessage(
  String sessionUuid,
  String uuid,
  String role,
  String content,
) {
  return ChatMessage()
    ..uuid = uuid
    ..sessionUuid = sessionUuid
    ..role = role
    ..messageType = 'TEXT'
    ..content = content;
}

/// 一张可交互的 PocketMind 自定义选择卡片。
ChatMessage _interactiveCardMessage(
  String sessionUuid,
  String uuid,
  String surfaceId,
) {
  final operations = [
    {
      'version': 'v0.9',
      'createSurface': {'surfaceId': surfaceId, 'catalogId': _customCatalogId},
    },
    {
      'version': 'v0.9',
      'updateComponents': {
        'surfaceId': surfaceId,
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
  return ChatMessage()
    ..uuid = uuid
    ..sessionUuid = sessionUuid
    ..role = 'TOOL_RESULT'
    ..messageType = 'TOOL_RESULT'
    ..content = jsonEncode(operations);
}

/// "提交交互"消息(D15):一条 USER 侧 TEXT 消息,content 存
/// `{"surfaceId": ..., "dataModel": ...}`,是卡片锁定与否的唯一判据。
ChatMessage _submissionMessage(
  String sessionUuid,
  String uuid, {
  required String surfaceId,
  required Map<String, dynamic> dataModel,
}) {
  return ChatMessage()
    ..uuid = uuid
    ..sessionUuid = sessionUuid
    ..role = 'USER'
    ..messageType = 'TEXT'
    ..content = jsonEncode({'surfaceId': surfaceId, 'dataModel': dataModel});
}
