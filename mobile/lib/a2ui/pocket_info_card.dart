import 'package:flutter/material.dart';
import 'package:pocketmind/util/theme_data.dart';

/// PocketMind 自定义信息卡片。
class PocketInfoCard extends StatelessWidget {
  /// 创建信息卡片。
  const PocketInfoCard({super.key, required this.title, required this.body});

  /// 卡片标题。
  final String title;

  /// 卡片正文。
  final String body;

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
            style: (textTheme.titleLarge ?? textTheme.titleMedium)?.copyWith(
              color: tokens.primaryText,
              fontWeight: FontWeight.w700,
            ),
          ),
          const SizedBox(height: 8),
          Text(
            body,
            style: (textTheme.bodyMedium ?? textTheme.bodySmall)?.copyWith(
              color: tokens.secondaryText,
            ),
          ),
        ],
      ),
    );
  }
}
