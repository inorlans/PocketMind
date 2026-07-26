package com.doublez.pocketmindserver.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AI Provider 与模型目录配置。
 */
@ConfigurationProperties(prefix = "pocketmind.ai")
public record AiProperties(
        Map<String, ProviderConfig> providers,
        CompactionConfig compaction
) {

    public AiProperties {
        providers = providers == null ? Map.of() : Map.copyOf(providers);
        compaction = compaction == null ? new CompactionConfig(false, 16_384, 20_000) : compaction;
    }

    public enum Api {
        OPENAI_COMPLETIONS,
        ANTHROPIC_MESSAGES
    }

    public enum Capability {
        TEXT,
        VISION,
        TOOL_CALLING
    }

    public record ProviderConfig(
            Api api,
            String baseUrl,
            String apiKey,
            List<ModelConfig> models
    ) {

        public ProviderConfig {
            models = models == null ? List.of() : List.copyOf(models);
        }
    }

    public record ModelConfig(
            String id,
            Set<Capability> capabilities,
            int priority,
            int contextWindow,
            int maxOutputTokens
    ) {

        public ModelConfig {
            capabilities = capabilities == null ? Set.of() : Set.copyOf(capabilities);
        }
    }

    public record CompactionConfig(
            boolean enabled,
            int reserveTokens,
            int keepRecentTokens
    ) {

        public CompactionConfig {
            if (reserveTokens <= 0) {
                reserveTokens = 16_384;
            }
            if (keepRecentTokens <= 0) {
                keepRecentTokens = 20_000;
            }
        }
    }
}
