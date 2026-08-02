package com.doublez.pocketmindserver.ai.model;

import com.doublez.pocketmindserver.ai.config.AiHttpClientProperties;
import com.doublez.pocketmindserver.ai.config.AiProperties;
import com.doublez.pocketmindserver.ai.context.PersistingToolCallingManager;
import com.doublez.pocketmindserver.ai.observability.AiObservabilityProperties;
import com.doublez.pocketmindserver.chat.domain.message.ChatMessageRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.openai.OpenAiChatModel;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.mockito.Mockito.mock;

class AiChatModelFactoryTest {

    private final AiChatModelFactory factory = new AiChatModelFactory(
            new AiHttpClientProperties(1_000, 2_000, 2),
            new AiObservabilityProperties(null, null, null),
            ObservationRegistry.NOOP,
            JsonMapper.builder().build(),
            new PersistingToolCallingManager(mock(org.springframework.ai.model.tool.ToolCallingManager.class), mock(ChatMessageRepository.class), new ObjectMapper())
    );

    @Test
    void shouldCreateOpenAiModelForOpenAiProtocol() {
        RegisteredModel model = factory.create(
                "deepseek",
                provider(AiProperties.Api.OPENAI_COMPLETIONS),
                model()
        );

        assertInstanceOf(OpenAiChatModel.class, model.chatModel());
    }

    @Test
    void shouldCreateAnthropicModelForAnthropicProtocol() {
        RegisteredModel model = factory.create(
                "anthropic",
                provider(AiProperties.Api.ANTHROPIC_MESSAGES),
                model()
        );

        assertInstanceOf(AnthropicChatModel.class, model.chatModel());
    }

    private AiProperties.ProviderConfig provider(AiProperties.Api api) {
        return new AiProperties.ProviderConfig(api, "https://example.com", "key", List.of(model()));
    }

    private AiProperties.ModelConfig model() {
        return new AiProperties.ModelConfig(
                "model",
                Set.of(AiProperties.Capability.TEXT),
                10,
                128_000,
                8_192
        );
    }
}
