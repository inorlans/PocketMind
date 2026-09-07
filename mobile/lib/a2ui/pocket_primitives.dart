import 'package:flutter/material.dart';
import 'package:flutter_streaming_text_markdown/flutter_streaming_text_markdown.dart';
import 'package:genui/genui.dart';
import 'package:json_schema_builder/json_schema_builder.dart';
import 'package:pocketmind/util/theme_data.dart';

/// PocketMind 自定义纵向布局。
class PocketColumn extends StatelessWidget {
  /// 创建纵向布局。
  const PocketColumn({super.key, required this.children});

  /// 子组件。
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    final tokens = context.a2uiTokens;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        for (var index = 0; index < children.length; index++) ...[
          if (index > 0) SizedBox(height: tokens.componentGap),
          children[index],
        ],
      ],
    );
  }
}

/// PocketMind 自定义文本组件。
class PocketText extends StatelessWidget {
  /// 创建文本组件。
  const PocketText({super.key, required this.text, this.variant});

  /// 文本内容。
  final String text;

  /// 文本层级。
  final String? variant;

  @override
  Widget build(BuildContext context) {
    final tokens = context.a2uiTokens;
    final textTheme = context.textTheme;
    final style = switch (variant) {
      'h1' => textTheme.headlineLarge,
      'h2' => textTheme.headlineMedium,
      'h3' => textTheme.headlineSmall,
      'h4' => textTheme.titleLarge,
      'h5' => textTheme.titleMedium,
      'caption' => textTheme.bodySmall,
      _ => textTheme.bodyMedium,
    };
    final textStyle = style?.copyWith(
      color: variant == 'caption' ? tokens.secondaryText : tokens.primaryText,
    );
    return StreamingTextMarkdown.chatGPT(
      text: text,
      markdownEnabled: true,
      animationsEnabled: false,
      isLoading: false,
      padding: EdgeInsets.zero,
      styleSheet: textStyle,
    );
  }
}

/// PocketMind 自定义按钮组件。
class PocketButton extends StatelessWidget {
  /// 创建按钮。
  const PocketButton({
    super.key,
    required this.label,
    required this.primary,
    required this.onPressed,
  });

  /// 按钮文字。
  final String label;

  /// 是否为主要操作。
  final bool primary;

  /// 点击回调。
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    final tokens = context.a2uiTokens;
    final background = primary ? tokens.selectedSurface : tokens.surfaceRaised;
    final foreground = primary ? tokens.selectedText : tokens.primaryText;
    return Semantics(
      button: true,
      label: label,
      child: Material(
        color: background,
        borderRadius: BorderRadius.circular(999),
        child: InkWell(
          onTap: onPressed,
          borderRadius: BorderRadius.circular(999),
          child: Ink(
            height: 40,
            padding: const EdgeInsets.symmetric(horizontal: 18),
            decoration: BoxDecoration(
              color: background,
              border: Border.all(
                color: primary ? tokens.selectedSurface : tokens.border,
              ),
              borderRadius: BorderRadius.circular(999),
            ),
            child: Center(
              child: Text(
                label,
                style: context.textTheme.labelLarge?.copyWith(
                  color: foreground,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// PocketColumn 的 CatalogItem。
final pocketColumnCatalogItem = CatalogItem(
  name: 'PocketColumn',
  dataSchema: S.object(
    description: 'PocketMind 自定义纵向布局。',
    properties: {'children': S.list(items: S.string())},
    required: ['children'],
  ),
  widgetBuilder: (itemContext) {
    final data = itemContext.data as JsonMap;
    final childIds =
        (data['children'] as List?)?.whereType<String>() ?? const [];
    return PocketColumn(
      children: [
        for (final childId in childIds) itemContext.buildChild(childId),
      ],
    );
  },
);

/// PocketText 的 CatalogItem。
final pocketTextCatalogItem = CatalogItem(
  name: 'PocketText',
  dataSchema: S.object(
    description: 'PocketMind 自定义文本。',
    properties: {
      'text': A2uiSchemas.stringReference(),
      'variant': S.string(
        enumValues: ['h1', 'h2', 'h3', 'h4', 'h5', 'caption', 'body'],
      ),
    },
    required: ['text'],
  ),
  widgetBuilder: (itemContext) {
    final data = itemContext.data as JsonMap;
    return BoundString(
      dataContext: itemContext.dataContext,
      value: data['text'],
      builder: (context, text) =>
          PocketText(text: text ?? '', variant: data['variant'] as String?),
    );
  },
);

/// PocketButton 的 CatalogItem。
final pocketButtonCatalogItem = CatalogItem(
  name: 'PocketButton',
  dataSchema: S.object(
    description: 'PocketMind 自定义按钮。',
    properties: {
      'label': S.string(),
      'actionName': S.string(),
      'primary': S.boolean(),
    },
    required: ['label', 'actionName'],
  ),
  widgetBuilder: (itemContext) {
    final data = itemContext.data as JsonMap;
    return PocketButton(
      label: data['label'] as String? ?? '',
      primary: data['primary'] as bool? ?? true,
      onPressed: () {
        itemContext.dispatchEvent(
          UserActionEvent(
            name: data['actionName'] as String? ?? 'button_pressed',
            sourceComponentId: itemContext.id,
          ),
        );
      },
    );
  },
);
