package com.doublez.pocketmindserver.ai.model;

import com.doublez.pocketmindserver.ai.config.AiProperties.Capability;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;

import java.util.Set;

record RegisteredModel(
        String providerId,
        String modelId,
        Set<Capability> capabilities,
        int priority,
        int contextWindow,
        int maxOutputTokens,
        ChatModel chatModel,
        ChatClient chatClient
) {

    RegisteredModel {
        capabilities = Set.copyOf(capabilities);
    }

    String identity() {
        return providerId + "/" + modelId;
    }

    boolean supports(Set<Capability> requiredCapabilities) {
        return capabilities.containsAll(requiredCapabilities);
    }
}
