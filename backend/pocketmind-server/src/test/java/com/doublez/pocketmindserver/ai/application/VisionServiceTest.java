package com.doublez.pocketmindserver.ai.application;

import com.doublez.pocketmindserver.ai.model.AiFailoverRouter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Answers;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.core.io.ByteArrayResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * VisionService 单元测试。
 */
class VisionServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void analyzeImage_shouldReturnErrorWhenFileMissing() {
        AiFailoverRouter router = Mockito.mock(AiFailoverRouter.class);
        VisionService service = new VisionService(
                router,
                new ByteArrayResource("sys".getBytes()),
                new ByteArrayResource("user".getBytes())
        );

        String resp = service.analyzeImage(tempDir.resolve("missing.png").toString());
        assertTrue(resp.contains("文件不存在"));
        Mockito.verifyNoInteractions(router);
    }

    @Test
    void analyzeImage_shouldCallChatClientAndReturnContent() throws Exception {
        ChatClient vision = Mockito.mock(ChatClient.class, Answers.RETURNS_DEEP_STUBS);
        AiFailoverRouter router = Mockito.mock(AiFailoverRouter.class);
        Mockito.when(router.executeVision(Mockito.anyString(), Mockito.any())).thenAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Function<ChatClient, String> call = invocation.getArgument(1);
            return call.apply(vision);
        });

        // 明确匹配 Consumer 重载，避免与 system(Resource)/user(Resource) 冲突。
        Mockito.when(vision.prompt()
            .system(ArgumentMatchers.<Consumer<ChatClient.PromptSystemSpec>>any())
            .user(ArgumentMatchers.<Consumer<ChatClient.PromptUserSpec>>any())
            .call()
            .content())
                .thenReturn("OK");

        // 深度 stub 的 when(...) 会触发一次 prompt() 调用；这里清理掉，避免影响后续 verify。
        Mockito.clearInvocations(vision);

        VisionService service = new VisionService(
            router,
                new ByteArrayResource("system-prompt".getBytes()),
                new ByteArrayResource("user-prompt".getBytes())
        );

        Path img = tempDir.resolve("img.png");
        Files.write(img, new byte[]{0x1, 0x2, 0x3});

        String resp = service.analyzeImage(img.toString());
        assertEquals("OK", resp);
        Mockito.verify(vision, Mockito.times(1)).prompt();
    }
}
