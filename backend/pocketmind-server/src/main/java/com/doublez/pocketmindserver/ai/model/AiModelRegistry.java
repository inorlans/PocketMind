package com.doublez.pocketmindserver.ai.model;

import com.doublez.pocketmindserver.ai.config.AiProperties;
import com.doublez.pocketmindserver.ai.config.AiProperties.Capability;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
class AiModelRegistry {

    private static final Comparator<RegisteredModel> ORDER = Comparator
            .comparingInt(RegisteredModel::priority)
            .thenComparing(RegisteredModel::providerId)
            .thenComparing(RegisteredModel::modelId);

    private final List<RegisteredModel> models;

    @Autowired
    AiModelRegistry(AiProperties properties, AiChatModelFactory factory) {
        validateProperties(properties);
        this.models = properties.providers().entrySet().stream()
                .flatMap(entry -> entry.getValue().models().stream()
                        .map(model -> factory.create(entry.getKey(), entry.getValue(), model)))
                .sorted(ORDER)
                .toList();
        requireCapability(Capability.TEXT);
        requireCapability(Capability.VISION);
    }

    AiModelRegistry(List<RegisteredModel> models) {
        this.models = List.copyOf(models);
        validateIdentities(this.models);
    }

    List<RegisteredModel> resolve(Set<Capability> requiredCapabilities) {
        return models.stream()
                .filter(model -> model.supports(requiredCapabilities))
                .sorted(ORDER)
                .toList();
    }

    private void requireCapability(Capability capability) {
        if (resolve(Set.of(capability)).isEmpty()) {
            throw new IllegalStateException("至少需要一个支持 " + capability + " 的 AI 模型");
        }
    }

    private static void validateProperties(AiProperties properties) {
        if (properties.providers().isEmpty()) {
            throw new IllegalStateException("pocketmind.ai.providers 不能为空");
        }

        for (Map.Entry<String, AiProperties.ProviderConfig> entry : properties.providers().entrySet()) {
            String providerId = entry.getKey();
            AiProperties.ProviderConfig provider = entry.getValue();
            requireText(providerId, "provider id");
            if (provider == null || provider.api() == null) {
                throw new IllegalStateException("provider.api 不能为空: " + providerId);
            }
            requireText(provider.baseUrl(), providerId + ".base-url");
            requireText(provider.apiKey(), providerId + ".api-key");
            if (provider.models().isEmpty()) {
                throw new IllegalStateException("provider.models 不能为空: " + providerId);
            }
            for (AiProperties.ModelConfig model : provider.models()) {
                validateModel(providerId, model);
            }
        }
        validateIdentities(properties.providers().entrySet().stream()
                .flatMap(entry -> entry.getValue().models().stream()
                        .map(model -> entry.getKey() + "/" + model.id()))
                .toList());

        AiProperties.CompactionConfig compaction = properties.compaction();
        if (compaction.reserveTokens() <= 0 || compaction.keepRecentTokens() <= 0) {
            throw new IllegalStateException("compaction token 配置必须大于 0");
        }
    }

    private static void validateModel(String providerId, AiProperties.ModelConfig model) {
        if (model == null) {
            throw new IllegalStateException("provider.models 不能包含 null: " + providerId);
        }
        requireText(model.id(), providerId + ".models.id");
        if (model.capabilities().isEmpty()) {
            throw new IllegalStateException("model.capabilities 不能为空: " + providerId + "/" + model.id());
        }
        if (model.priority() < 0) {
            throw new IllegalStateException("model.priority 不能小于 0: " + providerId + "/" + model.id());
        }
        if (model.contextWindow() <= 0) {
            throw new IllegalStateException("model.context-window 必须大于 0: " + providerId + "/" + model.id());
        }
        if (model.maxOutputTokens() <= 0 || model.maxOutputTokens() >= model.contextWindow()) {
            throw new IllegalStateException(
                    "model.max-output-tokens 必须大于 0 且小于 context-window: " + providerId + "/" + model.id());
        }
    }

    private static void validateIdentities(List<RegisteredModel> models) {
        validateIdentities(models.stream().map(RegisteredModel::identity).toList());
    }

    private static void validateIdentities(Iterable<String> identities) {
        Set<String> seen = new HashSet<>();
        for (String identity : identities) {
            if (!seen.add(identity)) {
                throw new IllegalStateException("AI 模型重复配置: " + identity);
            }
        }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(field + " 不能为空");
        }
    }
}
