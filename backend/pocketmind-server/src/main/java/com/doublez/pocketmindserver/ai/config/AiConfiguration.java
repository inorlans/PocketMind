package com.doublez.pocketmindserver.ai.config;

import com.doublez.pocketmindserver.ai.context.PersistingToolCallingManager;
import com.doublez.pocketmindserver.chat.domain.message.ChatMessageRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.Objects;

/**
 * AI 公共 Bean 配置。
 */
@Configuration
public class AiConfiguration {

    private final ChatMessageRepository chatMessageRepository;
    private final ObjectMapper objectMapper;

    public AiConfiguration(ChatMessageRepository chatMessageRepository, ObjectMapper objectMapper) {
        this.chatMessageRepository = chatMessageRepository;
        this.objectMapper = objectMapper;
    }

    @Bean(AiBeanNames.EMBEDDING_MODEL)
    @ConditionalOnProperty(prefix = "pocketmind.ai.embedding", name = "provider")
    public OpenAiEmbeddingModel embeddingModel(
            AiProperties properties,
            EmbeddingProperties embeddingProperties,
            AiHttpClientProperties httpProperties,
            ObservationRegistry observationRegistry) {
        AiProperties.ProviderConfig provider = properties.providers().get(embeddingProperties.provider());
        Objects.requireNonNull(
                provider,
                "embedding.provider='" + embeddingProperties.provider() + "' 在 pocketmind.ai.providers 中不存在"
        );
        if (provider.api() != AiProperties.Api.OPENAI_COMPLETIONS) {
            throw new IllegalStateException("embedding.provider 必须使用 openai-completions 协议");
        }

        Duration connectTimeout = Duration.ofMillis(httpProperties.connectTimeoutMs());
        Duration readTimeout = Duration.ofMillis(httpProperties.readTimeoutMs());
        OpenAiEmbeddingOptions options = OpenAiEmbeddingOptions.builder()
                .model(embeddingProperties.model())
                .dimensions(embeddingProperties.dimensions())
                .baseUrl(provider.baseUrl())
                .apiKey(provider.apiKey())
                .timeout(readTimeout)
                .maxRetries(httpProperties.maxRetries())
                .build();

        return OpenAiEmbeddingModel.builder()
                .metadataMode(MetadataMode.EMBED)
                .options(options)
                .observationRegistry(observationRegistry)
                .httpClientBuilderCustomizer(http -> http.timeout(com.openai.core.Timeout.builder()
                        .connect(connectTimeout)
                        .read(readTimeout)
                        .write(readTimeout)
                        .request(readTimeout)
                        .build()))
                .build();
    }

    /**
     * 工具落库装饰器。委托对象照 Spring AI 自己在 ChatClient.builder(...) 里构造默认
     * manager 的方式建（只设 observationRegistry，其余留框架默认值），保证包一层之后
     * 除了多出落库这件事，行为与框架默认完全一致。
     */
    @Bean
    public PersistingToolCallingManager persistingToolCallingManager(ObservationRegistry observationRegistry) {
        ToolCallingManager delegate = ToolCallingManager.builder()
                .observationRegistry(observationRegistry)
                .build();
        return new PersistingToolCallingManager(delegate, chatMessageRepository, objectMapper);
    }
}
