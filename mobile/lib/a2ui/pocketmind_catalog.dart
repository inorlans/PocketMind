import 'package:genui/genui.dart';
import 'package:go_router/go_router.dart';
import 'package:json_schema_builder/json_schema_builder.dart';
import 'package:pocketmind/a2ui/pocket_choice_card.dart';
import 'package:pocketmind/a2ui/pocket_info_card.dart';
import 'package:pocketmind/a2ui/pocket_note_action_list.dart';
import 'package:pocketmind/a2ui/pocket_primitives.dart';
import 'package:pocketmind/model/note.dart';
import 'package:pocketmind/router/app_router.dart';
import 'package:pocketmind/router/route_paths.dart';

/// PocketMind 自定义 A2UI Catalog 的稳定标识。
const pocketMindA2uiCatalogId =
    'https://pocketmind.app/a2ui/catalogs/pocketmind/v1.json';

/// PocketMind 注册到自定义 Catalog 的本地函数。
class PocketMindClientFunctions {
  /// 打开笔记详情页。
  static const openNote = OpenNoteFunction();

  /// 所有本地函数。
  static List<ClientFunction> get all => [openNote];
}

/// 选择卡片的 A2UI CatalogItem。
final pocketChoiceCardCatalogItem = CatalogItem(
  name: 'PocketChoiceCard',
  dataSchema: S.object(
    description: 'PocketMind 自定义选择卡片。',
    properties: {
      'title': S.string(description: '卡片标题。'),
      'items': S.list(
        description: '候选项列表。',
        items: S.object(
          properties: {
            'value': S.string(description: '提交给后端的稳定值。'),
            'title': S.string(description: '候选项标题。'),
            'description': S.string(description: '候选项说明。'),
          },
          required: ['value', 'title', 'description'],
        ),
      ),
      'submitAction': S.string(description: '确认按钮事件名。'),
      'regenerateAction': S.string(description: '换一批按钮事件名。'),
    },
    required: ['title', 'items'],
  ),
  widgetBuilder: (itemContext) {
    final data = itemContext.data as JsonMap;
    final title = data['title'] as String? ?? '';
    final options = _parseChoiceOptions(data['items']);
    final submitAction = data['submitAction'] as String? ?? 'submit_choice';
    final regenerateAction =
        data['regenerateAction'] as String? ?? 'regenerate_choices';

    return BoundObject(
      dataContext: itemContext.dataContext,
      value: {'path': '/choice/selected'},
      builder: (context, selected) {
        final selectedValue = _firstSelectedValue(selected);
        return PocketChoiceCard(
          title: title,
          options: options,
          selectedValue: selectedValue,
          onOptionSelected: (value) {
            itemContext.dataContext.update(DataPath('/choice/selected'), [
              value,
            ]);
          },
          onRegenerate: () {
            itemContext.dispatchEvent(
              UserActionEvent(
                name: regenerateAction,
                sourceComponentId: itemContext.id,
              ),
            );
          },
          onSubmit: selectedValue == null
              ? null
              : () {
                  itemContext.dispatchEvent(
                    UserActionEvent(
                      name: submitAction,
                      sourceComponentId: itemContext.id,
                      context: {
                        'selected': [selectedValue],
                      },
                    ),
                  );
                },
        );
      },
    );
  },
);

List<PocketChoiceOption> _parseChoiceOptions(Object? raw) {
  if (raw is! List) return const [];
  return raw
      .whereType<Map>()
      .map((item) {
        return PocketChoiceOption(
          value: item['value'] as String? ?? '',
          title: item['title'] as String? ?? '',
          description: item['description'] as String? ?? '',
        );
      })
      .toList(growable: false);
}

String? _firstSelectedValue(Object? raw) {
  if (raw is String && raw.isNotEmpty) return raw;
  if (raw is List) {
    for (final value in raw) {
      if (value is String && value.isNotEmpty) return value;
    }
  }
  return null;
}

/// 信息卡片的 A2UI CatalogItem。
final pocketInfoCardCatalogItem = CatalogItem(
  name: 'PocketInfoCard',
  dataSchema: S.object(
    description: 'PocketMind 自定义信息卡片。',
    properties: {
      'title': A2uiSchemas.stringReference(description: '卡片标题。'),
      'body': A2uiSchemas.stringReference(description: '卡片正文。'),
    },
    required: ['title', 'body'],
  ),
  widgetBuilder: (itemContext) {
    final data = itemContext.data as JsonMap;
    return BoundString(
      dataContext: itemContext.dataContext,
      value: data['title'],
      builder: (context, title) {
        return BoundString(
          dataContext: itemContext.dataContext,
          value: data['body'],
          builder: (context, body) {
            return PocketInfoCard(title: title ?? '', body: body ?? '');
          },
        );
      },
    );
  },
);

/// 笔记操作列表的 A2UI CatalogItem。
final pocketNoteActionListCatalogItem = CatalogItem(
  name: 'PocketNoteActionList',
  dataSchema: S.object(
    description: 'PocketMind 自定义笔记打开列表。',
    properties: {
      'title': S.string(description: '列表标题。'),
      'notes': S.list(
        description: '可打开的笔记列表。',
        items: S.object(
          properties: {
            'noteUuid': S.string(description: '笔记 uuid。'),
            'title': S.string(description: '笔记标题。'),
            'content': S.string(description: '笔记正文。'),
          },
          required: ['noteUuid', 'title', 'content'],
        ),
      ),
    },
    required: ['title', 'notes'],
  ),
  widgetBuilder: (itemContext) {
    final data = itemContext.data as JsonMap;
    final notes = _parseNoteActions(data['notes']);

    Future<void> openNote(PocketNoteAction note) async {
      try {
        await itemContext.dataContext.resolve({
          'call': 'openNote',
          'args': {
            'noteUuid': note.noteUuid,
            'title': note.title,
            'content': note.content,
          },
        }).first;
      } catch (error, stackTrace) {
        itemContext.reportError(error, stackTrace);
      }
    }

    return PocketNoteActionList(
      title: data['title'] as String? ?? '',
      notes: notes,
      onOpen: openNote,
    );
  },
);

List<PocketNoteAction> _parseNoteActions(Object? raw) {
  if (raw is! List) return const [];
  return raw
      .whereType<Map>()
      .map(
        (item) => PocketNoteAction(
          noteUuid: item['noteUuid'] as String? ?? '',
          title: item['title'] as String? ?? '',
          content: item['content'] as String? ?? '',
        ),
      )
      .toList(growable: false);
}

/// 本地打开笔记详情页的函数。
class OpenNoteFunction extends SynchronousClientFunction {
  /// 创建函数。
  const OpenNoteFunction();

  @override
  String get name => 'openNote';

  @override
  String get description => '本地打开笔记详情页,不往返后端。';

  @override
  ClientFunctionReturnType get returnType => ClientFunctionReturnType.empty;

  @override
  Schema get argumentSchema => S.object(
    properties: {
      'noteUuid': S.string(description: '笔记 uuid'),
      'title': S.string(description: '笔记标题'),
      'content': S.string(description: '笔记正文'),
    },
    required: ['noteUuid'],
  );

  @override
  Object? executeSync(JsonMap args, ExecutionContext context) {
    final navigationContext = appNavigatorKey.currentContext;
    if (navigationContext == null) return null;
    final note = Note()
      ..uuid = args['noteUuid'] as String?
      ..title = args['title'] as String?
      ..content = args['content'] as String?;
    navigationContext.go(RoutePaths.noteDetail, extra: note);
    return null;
  }
}

/// PocketMind 自定义 A2UI Catalog。
///
/// 这里不注册 Basic Catalog 的通用组件。A2UI 消息由后端工具固定生成，
/// 只允许使用 PocketMind 自己定义的业务组件。
final Catalog pocketMindA2uiCatalog = Catalog(
  [
    pocketColumnCatalogItem,
    pocketTextCatalogItem,
    pocketButtonCatalogItem,
    pocketChoiceCardCatalogItem,
    pocketInfoCardCatalogItem,
    pocketNoteActionListCatalogItem,
  ],
  functions: PocketMindClientFunctions.all,
  catalogId: pocketMindA2uiCatalogId,
);
