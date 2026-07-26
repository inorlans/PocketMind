package com.doublez.pocketmindserver.ai.model;

import com.doublez.pocketmindserver.ai.config.AiProperties.Capability;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import reactor.core.publisher.Flux;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AiFailoverRouterTest {

    private final ChatClient primary = client("primary");
    private final ChatClient secondary = client("secondary");

    @Test
    void executeChatShouldFallbackToNextModel() {
        AiFailoverRouter router = router(
                registered("deepseek", "primary", 10, primary),
                registered("dashscope", "secondary", 20, secondary)
        );

        String result = router.executeChat("test", client -> {
            if (client == primary) {
                throw new RuntimeException("boom");
            }
            return "OK";
        });

        assertEquals("OK", result);
    }

    @Test
    void streamShouldFallbackBeforeFirstOutput() {
        AiFailoverRouter router = router(
                registered("deepseek", "primary", 10, primary),
                registered("dashscope", "secondary", 20, secondary)
        );

        Flux<String> result = router.executeToolChatStream("test", (client, ignored) ->
                client == primary ? Flux.error(new RuntimeException("boom")) : Flux.just("OK"));

        assertEquals(List.of("OK"), result.collectList().block());
    }

    @Test
    void streamShouldNotFallbackAfterFirstOutput() {
        AtomicInteger attempts = new AtomicInteger();
        AiFailoverRouter router = router(
                registered("deepseek", "primary", 10, primary),
                registered("dashscope", "secondary", 20, secondary)
        );

        Flux<String> result = router.executeToolChatStream("test", (client, ignored) -> {
            attempts.incrementAndGet();
            return Flux.concat(Flux.just("partial"), Flux.error(new RuntimeException("boom")));
        });

        List<String> emitted = new ArrayList<>();
        RuntimeException error = assertThrows(RuntimeException.class, () -> result.doOnNext(emitted::add).blockLast());

        assertEquals("boom", error.getMessage());
        assertEquals(List.of("partial"), emitted);
        assertEquals(1, attempts.get());
    }

    @Test
    void toolStreamShouldNotFallbackAfterToolExecutionStarts() {
        AtomicInteger attempts = new AtomicInteger();
        AiFailoverRouter router = router(
                registered("deepseek", "primary", 10, primary),
                registered("dashscope", "secondary", 20, secondary)
        );

        Flux<String> result = router.executeToolChatStream("test", (client, markToolExecutionStarted) -> {
            attempts.incrementAndGet();
            markToolExecutionStarted.run();
            return Flux.error(new RuntimeException("boom"));
        });

        RuntimeException error = assertThrows(RuntimeException.class, result::blockLast);

        assertEquals("boom", error.getMessage());
        assertEquals(1, attempts.get());
    }

    private AiFailoverRouter router(RegisteredModel... models) {
        return new AiFailoverRouter(new AiModelRegistry(List.of(models)));
    }

    private RegisteredModel registered(String providerId, String modelId, int priority, ChatClient client) {
        return new RegisteredModel(
                providerId,
                modelId,
                Set.of(Capability.TEXT, Capability.TOOL_CALLING),
                priority,
                128_000,
                8_192,
                null,
                client
        );
    }

    private ChatClient client(String name) {
        return (ChatClient) Proxy.newProxyInstance(
                ChatClient.class.getClassLoader(),
                new Class<?>[]{ChatClient.class},
                (proxy, method, args) -> {
                    if ("toString".equals(method.getName())) {
                        return name;
                    }
                    throw new UnsupportedOperationException(method.getName());
                }
        );
    }
}
