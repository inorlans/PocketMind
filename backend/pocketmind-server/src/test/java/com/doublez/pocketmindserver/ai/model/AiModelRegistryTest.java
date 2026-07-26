package com.doublez.pocketmindserver.ai.model;

import com.doublez.pocketmindserver.ai.config.AiProperties;
import com.doublez.pocketmindserver.ai.config.AiProperties.Capability;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class AiModelRegistryTest {

    @Test
    void resolveShouldFilterCapabilitiesAndSortDeterministically() {
        RegisteredModel textOnly = model("z-provider", "text", 10, Set.of(Capability.TEXT));
        RegisteredModel firstToolModel = model(
                "a-provider", "tool-a", 20, Set.of(Capability.TEXT, Capability.TOOL_CALLING));
        RegisteredModel secondToolModel = model(
                "b-provider", "tool-b", 20, Set.of(Capability.TEXT, Capability.TOOL_CALLING));
        AiModelRegistry registry = new AiModelRegistry(List.of(secondToolModel, textOnly, firstToolModel));

        List<RegisteredModel> resolved = registry.resolve(Set.of(Capability.TEXT, Capability.TOOL_CALLING));

        assertEquals(List.of(firstToolModel, secondToolModel), resolved);
    }

    @Test
    void shouldRejectDuplicateProviderAndModelIdentity() {
        RegisteredModel first = model("provider", "model", 10, Set.of(Capability.TEXT));
        RegisteredModel duplicate = model("provider", "model", 20, Set.of(Capability.TEXT));

        assertThrows(IllegalStateException.class, () -> new AiModelRegistry(List.of(first, duplicate)));
    }

    @Test
    void shouldRejectInvalidModelWindow() {
        AiProperties.ModelConfig invalid = new AiProperties.ModelConfig(
                "model",
                Set.of(Capability.TEXT, Capability.VISION),
                10,
                8_192,
                8_192
        );
        AiProperties properties = new AiProperties(
                Map.of("provider", new AiProperties.ProviderConfig(
                        AiProperties.Api.OPENAI_COMPLETIONS,
                        "https://example.com",
                        "key",
                        List.of(invalid)
                )),
                null
        );

        assertThrows(
                IllegalStateException.class,
                () -> new AiModelRegistry(properties, mock(AiChatModelFactory.class))
        );
    }

    private RegisteredModel model(
            String providerId,
            String modelId,
            int priority,
            Set<Capability> capabilities) {
        ChatClient client = (ChatClient) Proxy.newProxyInstance(
                ChatClient.class.getClassLoader(),
                new Class<?>[]{ChatClient.class},
                (proxy, method, args) -> {
                    throw new UnsupportedOperationException(method.getName());
                }
        );
        return new RegisteredModel(
                providerId,
                modelId,
                capabilities,
                priority,
                128_000,
                8_192,
                null,
                client
        );
    }
}
