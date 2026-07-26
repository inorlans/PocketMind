package com.doublez.pocketmindserver.ai.model;

import com.doublez.pocketmind.common.web.ApiCode;
import com.doublez.pocketmind.common.web.BusinessException;
import com.doublez.pocketmindserver.ai.config.AiProperties.Capability;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * 按模型能力和优先级执行调用,在安全边界内自动降级。
 */
@Slf4j
@Component
public class AiFailoverRouter {

    private final AiModelRegistry registry;

    AiFailoverRouter(AiModelRegistry registry) {
        this.registry = registry;
    }

    public <T> T executeChat(String purpose, Function<ChatClient, T> call) {
        return execute(purpose, registry.resolve(Set.of(Capability.TEXT)), call);
    }

    public Flux<String> executeToolChatStream(
            String purpose,
            BiFunction<ChatClient, Runnable, Flux<String>> call) {
        return executeStream(
                purpose,
                registry.resolve(Set.of(Capability.TEXT, Capability.TOOL_CALLING)),
                call
        );
    }

    public <T> T executeVision(String purpose, Function<ChatClient, T> call) {
        return execute(purpose, registry.resolve(Set.of(Capability.VISION)), call);
    }

    private <T> T execute(
            String purpose,
            List<RegisteredModel> models,
            Function<ChatClient, T> call) {
        RuntimeException last = null;
        for (int index = 0; index < models.size(); index++) {
            RegisteredModel model = models.get(index);
            try {
                return call.apply(model.chatClient());
            } catch (RuntimeException exception) {
                last = exception;
                log.warn("AI 调用失败,准备降级: purpose={}, model={}, tier={}, error={}",
                        purpose, model.identity(), index, exception.getClass().getSimpleName());
            }
        }
        throw failure(purpose, last);
    }

    private Flux<String> executeStream(
            String purpose,
            List<RegisteredModel> models,
            BiFunction<ChatClient, Runnable, Flux<String>> call) {
        if (models.isEmpty()) {
            return Flux.error(failure(purpose, null));
        }
        return executeStream(purpose, models, 0, call);
    }

    private Flux<String> executeStream(
            String purpose,
            List<RegisteredModel> models,
            int index,
            BiFunction<ChatClient, Runnable, Flux<String>> call) {
        RegisteredModel model = models.get(index);
        return Flux.defer(() -> {
            AtomicBoolean outputStarted = new AtomicBoolean();
            AtomicBoolean toolExecutionStarted = new AtomicBoolean();
            return call.apply(model.chatClient(), () -> toolExecutionStarted.set(true))
                    .doOnNext(ignored -> outputStarted.set(true))
                    .onErrorResume(exception -> {
                        if (outputStarted.get() || toolExecutionStarted.get()) {
                            return Flux.error(exception);
                        }
                        int nextIndex = index + 1;
                        if (nextIndex >= models.size()) {
                            return Flux.error(failure(purpose, exception));
                        }
                        RegisteredModel next = models.get(nextIndex);
                        log.warn("AI 流式调用在首个输出前失败,准备降级: purpose={}, model={}, nextModel={}, error={}",
                                purpose, model.identity(), next.identity(), exception.getClass().getSimpleName());
                        return executeStream(purpose, models, nextIndex, call);
                    });
        });
    }

    private BusinessException failure(String purpose, Throwable cause) {
        String lastError = cause == null ? "none" : cause.getClass().getSimpleName();
        BusinessException exception = new BusinessException(
                ApiCode.AI_RESPONSE_ERROR,
                HttpStatus.INTERNAL_SERVER_ERROR,
                "AI 调用失败: purpose=" + purpose + ", lastError=" + lastError
        );
        if (cause != null) {
            exception.initCause(cause);
        }
        return exception;
    }
}
