package com.doublez.pocketmindserver.ai.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class AiPropertiesTest {

    @Test
    void shouldApplyCompactionDefaults() {
        AiProperties properties = new AiProperties(Map.of(), null);

        assertFalse(properties.compaction().enabled());
        assertEquals(16_384, properties.compaction().reserveTokens());
        assertEquals(20_000, properties.compaction().keepRecentTokens());
    }

    @Test
    void shouldKeepModelMetadata() {
        AiProperties.ModelConfig model = new AiProperties.ModelConfig(
                "claude-sonnet",
                Set.of(AiProperties.Capability.TEXT, AiProperties.Capability.TOOL_CALLING),
                10,
                200_000,
                16_384
        );
        AiProperties properties = new AiProperties(
                Map.of("anthropic", new AiProperties.ProviderConfig(
                        AiProperties.Api.ANTHROPIC_MESSAGES,
                        "https://api.anthropic.com",
                        "key",
                        List.of(model)
                )),
                new AiProperties.CompactionConfig(false, 8_192, 10_000)
        );

        assertEquals(model, properties.providers().get("anthropic").models().getFirst());
        assertEquals(8_192, properties.compaction().reserveTokens());
    }

    @Test
    void shouldBindPiStyleProviderConfiguration() {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test", Map.ofEntries(
                Map.entry("pocketmind.ai.providers.deepseek.api", "openai-completions"),
                Map.entry("pocketmind.ai.providers.deepseek.base-url", "https://api.deepseek.com"),
                Map.entry("pocketmind.ai.providers.deepseek.api-key", "key"),
                Map.entry("pocketmind.ai.providers.deepseek.models[0].id", "deepseek-chat"),
                Map.entry("pocketmind.ai.providers.deepseek.models[0].capabilities[0]", "TEXT"),
                Map.entry("pocketmind.ai.providers.deepseek.models[0].priority", "10"),
                Map.entry("pocketmind.ai.providers.deepseek.models[0].context-window", "65536"),
                Map.entry("pocketmind.ai.providers.deepseek.models[0].max-output-tokens", "8192")
        )));

        AiProperties properties = Binder.get(environment)
                .bind("pocketmind.ai", Bindable.of(AiProperties.class))
                .get();

        assertEquals(AiProperties.Api.OPENAI_COMPLETIONS, properties.providers().get("deepseek").api());
        assertEquals("deepseek-chat", properties.providers().get("deepseek").models().getFirst().id());
    }
}
