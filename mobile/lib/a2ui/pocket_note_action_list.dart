import 'package:flutter/material.dart';
import 'package:pocketmind/util/theme_data.dart';

/// 打开笔记组件中的一条笔记数据。
@immutable
class PocketNoteAction {
  /// 创建笔记数据。
  const PocketNoteAction({
    required this.noteUuid,
    required this.title,
    required this.content,
  });

  /// 笔记 uuid。
  final String noteUuid;

  /// 笔记标题。
  final String title;

  /// 笔记正文。
  final String content;
}

/// PocketMind 自定义笔记操作列表。
class PocketNoteActionList extends StatelessWidget {
  /// 创建笔记操作列表。
  const PocketNoteActionList({
    super.key,
    required this.title,
    required this.notes,
    required this.onOpen,
  });

  /// 列表标题。
  final String title;

  /// 可打开的笔记。
  final List<PocketNoteAction> notes;

  /// 点击笔记时回调。
  final ValueChanged<PocketNoteAction> onOpen;

  @override
  Widget build(BuildContext context) {
    final tokens = context.a2uiTokens;
    final textTheme = context.textTheme;
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(16),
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
            style: (textTheme.titleLarge ?? textTheme.titleMedium)?.copyWith(
              color: tokens.primaryText,
              fontWeight: FontWeight.w700,
            ),
          ),
          const SizedBox(height: 12),
          for (var index = 0; index < notes.length; index++) ...[
            if (index > 0) SizedBox(height: tokens.componentGap),
            _NoteActionTile(
              note: notes[index],
              onTap: () => onOpen(notes[index]),
            ),
          ],
        ],
      ),
    );
  }
}

class _NoteActionTile extends StatelessWidget {
  const _NoteActionTile({required this.note, required this.onTap});

  final PocketNoteAction note;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final tokens = context.a2uiTokens;
    final textTheme = context.textTheme;
    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(tokens.optionRadius),
        child: Ink(
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 11),
          decoration: BoxDecoration(
            color: tokens.surfaceRaised,
            border: Border.all(color: tokens.border),
            borderRadius: BorderRadius.circular(tokens.optionRadius),
          ),
          child: Row(
            children: [
              Expanded(
                child: Text(
                  note.title,
                  style: textTheme.titleSmall?.copyWith(
                    color: tokens.primaryText,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
              Text(
                '打开《${note.title}》',
                style: textTheme.bodySmall?.copyWith(
                  color: tokens.secondaryText,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
