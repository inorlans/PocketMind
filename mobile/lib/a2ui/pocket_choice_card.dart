import 'package:flutter/material.dart';
import 'package:pocketmind/util/theme_data.dart';

/// 选择卡片中的一个候选项。
@immutable
class PocketChoiceOption {
  /// 创建候选项。
  const PocketChoiceOption({
    required this.value,
    required this.title,
    required this.description,
  });

  /// 提交给后端的稳定值。
  final String value;

  /// 展示标题。
  final String title;

  /// 展示说明。
  final String description;
}

/// PocketMind 自定义选择卡片。
///
/// 组件结构和视觉样式由 Flutter 固定，外部只提供标题、候选项和交互回调。
class PocketChoiceCard extends StatelessWidget {
  /// 创建选择卡片。
  const PocketChoiceCard({
    super.key,
    required this.title,
    required this.options,
    required this.selectedValue,
    required this.onOptionSelected,
    required this.onRegenerate,
    required this.onSubmit,
  });

  /// 卡片标题。
  final String title;

  /// 候选项。
  final List<PocketChoiceOption> options;

  /// 当前选中的候选值。
  final String? selectedValue;

  /// 选择候选项时回调。
  final ValueChanged<String> onOptionSelected;

  /// 点击换一批时回调。
  final VoidCallback onRegenerate;

  /// 点击确认时回调。没有选择时传入 null，按钮会被禁用。
  final VoidCallback? onSubmit;

  @override
  Widget build(BuildContext context) {
    final tokens = context.a2uiTokens;
    final textTheme = context.textTheme;

    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(20),
      decoration: BoxDecoration(
        color: tokens.surface,
        border: Border.all(color: tokens.border),
        borderRadius: BorderRadius.circular(tokens.cardRadius),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            title,
            style: (textTheme.headlineSmall ?? textTheme.titleLarge)?.copyWith(
              color: tokens.primaryText,
              fontWeight: FontWeight.w700,
              letterSpacing: -0.4,
            ),
          ),
          const SizedBox(height: 8),
          Text(
            '请选择一个方向，我会继续展开相关内容。',
            style: (textTheme.bodyMedium ?? textTheme.bodySmall)?.copyWith(
              color: tokens.secondaryText,
            ),
          ),
          const SizedBox(height: 18),
          for (var index = 0; index < options.length; index++) ...[
            if (index > 0) SizedBox(height: tokens.componentGap),
            _ChoiceOptionTile(
              option: options[index],
              index: index,
              selected: options[index].value == selectedValue,
              onTap: () => onOptionSelected(options[index].value),
            ),
          ],
          const SizedBox(height: 18),
          Divider(height: 1, color: tokens.border),
          const SizedBox(height: 14),
          Row(
            mainAxisAlignment: MainAxisAlignment.end,
            children: [
              _ChoiceActionButton(
                label: '换一批',
                onPressed: onRegenerate,
                primary: false,
              ),
              const SizedBox(width: 8),
              _ChoiceActionButton(
                label: '确认选择',
                onPressed: onSubmit,
                primary: true,
              ),
            ],
          ),
        ],
      ),
    );
  }
}

class _ChoiceOptionTile extends StatelessWidget {
  const _ChoiceOptionTile({
    required this.option,
    required this.index,
    required this.selected,
    required this.onTap,
  });

  final PocketChoiceOption option;
  final int index;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final tokens = context.a2uiTokens;
    final textTheme = context.textTheme;
    final foreground = selected ? tokens.selectedText : tokens.primaryText;
    final secondary = selected ? tokens.selectedText : tokens.secondaryText;

    return Semantics(
      button: true,
      selected: selected,
      label: '${option.title}，${option.description}',
      child: Material(
        color: Colors.transparent,
        child: InkWell(
          onTap: onTap,
          borderRadius: BorderRadius.circular(tokens.optionRadius),
          child: Ink(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 11),
            decoration: BoxDecoration(
              color: selected ? tokens.selectedSurface : tokens.surfaceRaised,
              border: Border.all(
                color: selected ? tokens.selectedSurface : tokens.border,
              ),
              borderRadius: BorderRadius.circular(tokens.optionRadius),
            ),
            child: Row(
              children: [
                Container(
                  width: 28,
                  height: 28,
                  alignment: Alignment.center,
                  decoration: BoxDecoration(
                    border: Border.all(color: foreground),
                    shape: BoxShape.circle,
                  ),
                  child: Text(
                    '${index + 1}',
                    style: textTheme.labelSmall?.copyWith(color: foreground),
                  ),
                ),
                const SizedBox(width: 11),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        option.title,
                        style: textTheme.titleSmall?.copyWith(
                          color: foreground,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      const SizedBox(height: 3),
                      Text(
                        option.description,
                        style: textTheme.bodySmall?.copyWith(color: secondary),
                      ),
                    ],
                  ),
                ),
                const SizedBox(width: 8),
                Text(
                  '›',
                  style: textTheme.titleMedium?.copyWith(color: secondary),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _ChoiceActionButton extends StatelessWidget {
  const _ChoiceActionButton({
    required this.label,
    required this.onPressed,
    required this.primary,
  });

  final String label;
  final VoidCallback? onPressed;
  final bool primary;

  @override
  Widget build(BuildContext context) {
    final tokens = context.a2uiTokens;
    final enabled = onPressed != null;
    final foreground = primary ? tokens.selectedText : tokens.primaryText;
    final background = primary ? tokens.selectedSurface : tokens.surfaceRaised;

    return Semantics(
      button: true,
      enabled: enabled,
      label: label,
      child: Material(
        color: background,
        borderRadius: BorderRadius.circular(999),
        child: InkWell(
          onTap: onPressed,
          borderRadius: BorderRadius.circular(999),
          child: Ink(
            height: 38,
            padding: const EdgeInsets.symmetric(horizontal: 16),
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
                  color: enabled ? foreground : tokens.secondaryText,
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
