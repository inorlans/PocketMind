package com.doublez.pocketmindserver.ai.model;

import com.doublez.pocketmindserver.ai.config.AiHttpClientProperties;
import com.doublez.pocketmindserver.ai.config.AiProperties;
import com.doublez.pocketmindserver.ai.context.PersistingToolCallingManager;
import com.doublez.pocketmindserver.ai.observability.AiObservabilityProperties;
import com.doublez.pocketmindserver.ai.observability.langfuse.AiHttpBodyCaptureInterceptor;
import com.doublez.pocketmindserver.ai.observability.langfuse.LangfuseChatObservationAdvisor;
import com.fasterxml.jackson.databind.json.JsonMapper;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
class AiChatModelFactory {

    private final AiHttpClientProperties httpProperties;
    private final AiObservabilityProperties observabilityProperties;
    private final ObservationRegistry observationRegistry;
    private final JsonMapper jsonMapper;
    private final PersistingToolCallingManager persistingToolCallingManager;

    AiChatModelFactory(
            AiHttpClientProperties httpProperties,
            AiObservabilityProperties observabilityProperties,
            ObservationRegistry observationRegistry,
            JsonMapper jsonMapper,
            PersistingToolCallingManager persistingToolCallingManager) {
        this.httpProperties = httpProperties;
        this.observabilityProperties = observabilityProperties;
        this.observationRegistry = observationRegistry;
        this.jsonMapper = jsonMapper;
        this.persistingToolCallingManager = persistingToolCallingManager;
    }

    RegisteredModel create(
            String providerId,
            AiProperties.ProviderConfig provider,
            AiProperties.ModelConfig model) {
        ChatModel chatModel = switch (provider.api()) {
            case OPENAI_COMPLETIONS -> createOpenAi(provider, model);
            case ANTHROPIC_MESSAGES -> createAnthropic(provider, model);
        };

        return new RegisteredModel(
                providerId,
                model.id(),
                model.capabilities(),
                model.priority(),
                model.contextWindow(),
                model.maxOutputTokens(),
                chatModel,
                createChatClient(chatModel, model.id())
        );
    }

    private ChatModel createOpenAi(
            AiProperties.ProviderConfig provider,
            AiProperties.ModelConfig model) {
        Duration connectTimeout = Duration.ofMillis(httpProperties.connectTimeoutMs());
        Duration readTimeout = Duration.ofMillis(httpProperties.readTimeoutMs());
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .baseUrl(provider.baseUrl())
                .apiKey(provider.apiKey())
                .model(model.id())
                .timeout(readTimeout)
                .maxRetries(httpProperties.maxRetries())
                .build();

        OpenAiChatModel.Builder builder = OpenAiChatModel.builder()
                .options(options)
                .observationRegistry(observationRegistry)
                .httpClientBuilderCustomizer(http -> http.timeout(com.openai.core.Timeout.builder()
                        .connect(connectTimeout)
                        .read(readTimeout)
                        .write(readTimeout)
                        .request(readTimeout)
                        .build()));
        configureBodyCapture(builder);
        return builder.build();
    }

    private ChatModel createAnthropic(
            AiProperties.ProviderConfig provider,
            AiProperties.ModelConfig model) {
        Duration connectTimeout = Duration.ofMillis(httpProperties.connectTimeoutMs());
        Duration readTimeout = Duration.ofMillis(httpProperties.readTimeoutMs());
        AnthropicChatOptions options = AnthropicChatOptions.builder()
                .baseUrl(provider.baseUrl())
                .apiKey(provider.apiKey())
                .model(model.id())
                .timeout(readTimeout)
                .maxRetries(httpProperties.maxRetries())
                .build();

        AnthropicChatModel.Builder builder = AnthropicChatModel.builder()
                .options(options)
                .observationRegistry(observationRegistry)
                .httpClientBuilderCustomizer(http -> http.timeout(com.anthropic.core.Timeout.builder()
                        .connect(connectTimeout)
                        .read(readTimeout)
                        .write(readTimeout)
                        .request(readTimeout)
                        .build()));
        configureBodyCapture(builder);
        return builder.build();
    }

    private ChatClient createChatClient(ChatModel chatModel, String modelId) {
        // 用 5 参重载把自定义 ToolCallingManager 注进框架的工具调用循环。框架自己在这个
        // builder 上也只设 .toolCallingManager(...) 一项(见 DefaultChatClientBuilder)，
        // 其余开关留默认值，所以这里只设同一项即等价配置，不会顺带改变工具历史行为。
        ChatClient.Builder builder = ChatClient.builder(
                        chatModel,
                        observationRegistry,
                        null,
                        null,
                        ToolCallingAdvisor.builder().toolCallingManager(persistingToolCallingManager))
                .defaultAdvisors(new ModelPinningAdvisor(modelId));
        if (observabilityProperties.langfuse().enabled()) {
            builder.defaultAdvisors(new LangfuseChatObservationAdvisor(jsonMapper));
        }
        if (observabilityProperties.chat().simpleLoggerEnabled()) {
            builder.defaultAdvisors(new SimpleLoggerAdvisor());
        }
        return builder.build();
    }

    private void configureBodyCapture(OpenAiChatModel.Builder builder) {
        if (bodyCaptureEnabled()) {
            builder.httpClientBuilderCustomizer(http -> http.interceptor(bodyCaptureInterceptor()));
        }
    }

    private void configureBodyCapture(AnthropicChatModel.Builder builder) {
        if (bodyCaptureEnabled()) {
            builder.httpClientBuilderCustomizer(http -> http.interceptor(bodyCaptureInterceptor()));
        }
    }

    private boolean bodyCaptureEnabled() {
        return observabilityProperties.langfuse().enabled()
                && observabilityProperties.langfuse().httpBodyCaptureEnabled();
    }

    private AiHttpBodyCaptureInterceptor bodyCaptureInterceptor() {
        return new AiHttpBodyCaptureInterceptor(
                observabilityProperties.langfuse().logFullPayload(),
                observabilityProperties.langfuse().maxPayloadLength()
        );
    }
}
