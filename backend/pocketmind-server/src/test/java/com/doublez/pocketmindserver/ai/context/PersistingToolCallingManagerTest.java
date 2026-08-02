package com.doublez.pocketmindserver.ai.context;

import com.doublez.pocketmindserver.agui.AgUiEvent;
import com.doublez.pocketmindserver.chat.domain.message.ChatMessageEntity;
import com.doublez.pocketmindserver.chat.domain.message.ChatMessageRepository;
import com.doublez.pocketmindserver.chat.domain.message.ChatRole;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.DefaultToolExecutionResult;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import reactor.core.publisher.Sinks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PersistingToolCallingManagerTest {

    private final ChatMessageRepository chatMessageRepository = Mockito.mock(ChatMessageRepository.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ToolCallingManager delegate = Mockito.mock(ToolCallingManager.class);
    private final PersistingToolCallingManager manager =
            new PersistingToolCallingManager(delegate, chatMessageRepository, objectMapper);

    /**
     * 这条是整次重构的核心判据：只调一次 executeToolCalls，之后【不发生任何后续模型请求】，
     * 落库和卡片推送就必须已经完成。旧实现靠观察下一轮请求的 instructions 增量，在这个
     * 场景下什么都不会做——所以这条断言在旧架构下必然失败。
     */
    @Test
    void persistsAtExecutionTime_withoutAnyFollowUpModelRequest() {
        List<AgUiEvent> emitted = new ArrayList<>();
        Sinks.Many<AgUiEvent> sink = Sinks.many().multicast().onBackpressureBuffer();
        sink.asFlux().subscribe(emitted::add);

        executeOnce(sink, "searchMemories", "未找到相关记忆。", "");

        // 一次执行就落了 TOOL_CALL + TOOL_RESULT，没有第二次请求参与。
        ArgumentCaptor<ChatMessageEntity> captor = ArgumentCaptor.forClass(ChatMessageEntity.class);
        Mockito.verify(chatMessageRepository, Mockito.times(2)).save(captor.capture());
        List<ChatMessageEntity> saved = captor.getAllValues();
        assertThat(saved.get(0).getRole()).isEqualTo(ChatRole.TOOL_CALL);
        assertThat(saved.get(1).getRole()).isEqualTo(ChatRole.TOOL_RESULT);
        // TOOL_RESULT 挂在 TOOL_CALL 之后，链尾游标随之推进。
        assertThat(saved.get(1).getParentUuid()).isEqualTo(saved.get(0).getUuid());
        assertThat(manager.getCurrentParentUuid("conv-1")).isEqualTo(saved.get(1).getUuid());

        assertThat(emitted).hasSize(3); // ToolCallStart + ToolCallEnd + ToolCallResult
        assertThat(emitted.get(2)).isInstanceOf(AgUiEvent.ToolCallResult.class);
        assertThat(((AgUiEvent.ToolCallResult) emitted.get(2)).content()).isEqualTo("未找到相关记忆。");
    }

    /**
     * 落库必须用模型分配的真实 toolCallId：OpenAI 兼容协议校验 tool_call_id 与
     * tool_calls[].id 必须对应，伪造的 id 会被网关拒。防止以后有人改成自生成。
     */
    @Test
    void persistsRealToolCallIdFromModel() {
        executeOnce(Sinks.many().multicast().onBackpressureBuffer(),
                "searchMemories", "结果", "");

        ArgumentCaptor<ChatMessageEntity> captor = ArgumentCaptor.forClass(ChatMessageEntity.class);
        Mockito.verify(chatMessageRepository, Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues())
                .allSatisfy(entity -> assertThat(entity.getContent()).contains("\"toolCallId\":\"call-1\""));
    }

    @Test
    void a2uiEnvelopeToolResult_emitsActivitySnapshotInsteadOfToolCallResult() {
        List<AgUiEvent> emitted = new ArrayList<>();
        Sinks.Many<AgUiEvent> sink = Sinks.many().multicast().onBackpressureBuffer();
        sink.asFlux().subscribe(emitted::add);

        String a2uiJson = """
                [
                  {"version":"v0.9","createSurface":{"surfaceId":"card-1","catalogId":"https://a2ui.org/specification/v0_9/basic_catalog.json"}},
                  {"version":"v0.9","updateComponents":{"surfaceId":"card-1","components":[]}}
                ]
                """;

        executeOnce(sink, "renderChoiceCard", a2uiJson, "");

        // 落库行为不变：不管发不发 ACTIVITY_SNAPSHOT，都只存一条 TOOL_RESULT
        ArgumentCaptor<ChatMessageEntity> captor = ArgumentCaptor.forClass(ChatMessageEntity.class);
        Mockito.verify(chatMessageRepository, Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues().stream().filter(e -> e.getRole() == ChatRole.TOOL_RESULT)).hasSize(1);

        assertThat(emitted).hasSize(3); // ToolCallStart + ToolCallEnd + ActivitySnapshot
        assertThat(emitted).noneMatch(e -> e instanceof AgUiEvent.ToolCallResult);
        var snapshot = (AgUiEvent.ActivitySnapshot) emitted.get(2);
        assertThat(snapshot.activityType()).isEqualTo("a2ui-surface");
        assertThat(snapshot.content()).isInstanceOf(List.class);
    }

    @Test
    void interleavedTextBeforeToolCall_persistedAsTextMessageBeforeToolCall() {
        List<AgUiEvent> emitted = new ArrayList<>();
        Sinks.Many<AgUiEvent> sink = Sinks.many().multicast().onBackpressureBuffer();
        sink.asFlux().subscribe(emitted::add);

        // 模型在调用工具前先说了一段话，且这段话和 toolCall 在同一条 AssistantMessage 上。
        executeOnce(sink, "renderChoiceCard", "[]", "让我先了解一下你的饮食偏好。");

        // 先落一条 ASSISTANT TEXT(工具前文本)，再落 TOOL_CALL，顺序保证 reload 时文本排在工具前。
        ArgumentCaptor<ChatMessageEntity> captor = ArgumentCaptor.forClass(ChatMessageEntity.class);
        Mockito.verify(chatMessageRepository, Mockito.times(3)).save(captor.capture());
        List<ChatMessageEntity> saved = captor.getAllValues();
        assertThat(saved.get(0).getRole()).isEqualTo(ChatRole.ASSISTANT);
        assertThat(saved.get(0).getMessageType()).isEqualTo("TEXT");
        assertThat(saved.get(0).getContent()).isEqualTo("让我先了解一下你的饮食偏好。");
        assertThat(saved.get(1).getRole()).isEqualTo(ChatRole.TOOL_CALL);
        // TOOL_CALL 的父节点是刚落的 TEXT 消息。
        assertThat(saved.get(1).getParentUuid()).isEqualTo(saved.get(0).getUuid());

        // 供终态去重用的"已落工具前文本"记录正确。
        assertThat(manager.getPersistedInterleavedText("conv-1"))
                .isEqualTo("让我先了解一下你的饮食偏好。");

        // 文本的流式呈现由 SseReplyService 的 TEXT_MESSAGE_CONTENT 负责，这里不重复发文本事件。
        assertThat(emitted).noneMatch(e -> e instanceof AgUiEvent.TextMessageContent);
    }

    @Test
    void blankInterleavedText_doesNotPersistEmptyTextMessage() {
        executeOnce(Sinks.many().multicast().onBackpressureBuffer(),
                "searchMemories", "未找到相关记忆。", "");

        ArgumentCaptor<ChatMessageEntity> captor = ArgumentCaptor.forClass(ChatMessageEntity.class);
        Mockito.verify(chatMessageRepository, Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues()).noneMatch(e -> e.getMessageType().equals("TEXT"));
        assertThat(manager.getPersistedInterleavedText("conv-1")).isEmpty();
    }

    /**
     * conversationHistory 里混着跨轮读回的历史工具响应，只该落本轮 tool_call 对应的那条，
     * 历史的不重复落库/重复发事件。
     */
    @Test
    void historicalToolResponsesInConversationHistory_areNotPersistedAgain() {
        List<AgUiEvent> emitted = new ArrayList<>();
        Sinks.Many<AgUiEvent> sink = Sinks.many().multicast().onBackpressureBuffer();
        sink.asFlux().subscribe(emitted::add);

        AssistantMessage currentCall = AssistantMessage.builder()
                .content("")
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-now", "function", "searchMemories", "{}")))
                .build();
        ChatResponse chatResponse = new ChatResponse(List.of(new Generation(currentCall)));

        // 历史里那条 call-old 已经在上一轮落过库了，这轮不该再落。
        List<Message> history = List.of(
                new UserMessage("刚才选的是哪个？"),
                ToolResponseMessage.builder()
                        .responses(List.of(new ToolResponseMessage.ToolResponse("call-old", "searchMemories", "上次的结果")))
                        .build(),
                ToolResponseMessage.builder()
                        .responses(List.of(new ToolResponseMessage.ToolResponse("call-now", "searchMemories", "这次的结果")))
                        .build());
        Mockito.when(delegate.executeToolCalls(Mockito.any(), Mockito.any()))
                .thenReturn(DefaultToolExecutionResult.builder().conversationHistory(history).build());

        manager.executeToolCalls(promptWithContext(sink), chatResponse);

        ArgumentCaptor<ChatMessageEntity> captor = ArgumentCaptor.forClass(ChatMessageEntity.class);
        Mockito.verify(chatMessageRepository, Mockito.times(2)).save(captor.capture());
        List<ChatMessageEntity> saved = captor.getAllValues();
        assertThat(saved.get(1).getRole()).isEqualTo(ChatRole.TOOL_RESULT);
        assertThat(saved.get(1).getContent()).contains("这次的结果").doesNotContain("上次的结果");
    }

    /** 没有会话上下文（一次性调用）时原样放行，不落库不发事件。 */
    @Test
    void withoutConversationContext_isNoOp() {
        AssistantMessage call = AssistantMessage.builder()
                .content("")
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "searchMemories", "{}")))
                .build();
        Mockito.when(delegate.executeToolCalls(Mockito.any(), Mockito.any()))
                .thenReturn(DefaultToolExecutionResult.builder().conversationHistory(List.of()).build());

        manager.executeToolCalls(new Prompt("hi"), new ChatResponse(List.of(new Generation(call))));

        Mockito.verify(chatMessageRepository, Mockito.never()).save(Mockito.any());
    }

    /**
     * returnDirect 的卡片工具：卡片已经通过 ACTIVITY_SNAPSHOT 推给客户端了，框架又会把
     * 工具返回值当最终回答文本(buildGenerations)，所以必须把返回给框架的那份 responseData
     * 清空，否则用户会看到满屏裸 JSON。库里存的仍是完整 JSON。
     */
    @Test
    void returnDirectCardTool_blanksTextChannelButPersistsFullJson() {
        String a2uiJson = """
                [{"version":"v0.9","createSurface":{"surfaceId":"card-1","catalogId":"x"}}]
                """;
        ToolExecutionResult returned = executeOnce(
                Sinks.many().multicast().onBackpressureBuffer(),
                "renderChoiceCard", a2uiJson, "给你找了几个方向。", true);

        // 返回给框架的副本里，卡片响应的文本被清空 → 最终回答文本为空，用户看不到 JSON。
        ToolResponseMessage toolResponse = (ToolResponseMessage) returned.conversationHistory().stream()
                .filter(ToolResponseMessage.class::isInstance)
                .reduce((a, b) -> b)
                .orElseThrow();
        assertThat(toolResponse.getResponses().get(0).responseData()).isEmpty();
        assertThat(returned.returnDirect()).isTrue();

        // 库里落的 TOOL_RESULT 仍是完整卡片 JSON。
        ArgumentCaptor<ChatMessageEntity> captor = ArgumentCaptor.forClass(ChatMessageEntity.class);
        Mockito.verify(chatMessageRepository, Mockito.atLeastOnce()).save(captor.capture());
        assertThat(captor.getAllValues())
                .filteredOn(e -> e.getRole() == ChatRole.TOOL_RESULT)
                .singleElement()
                .satisfies(e -> assertThat(e.getContent()).contains("createSurface"));

        // 卡片上方的引导语照旧作为独立 TEXT 落在卡片之前。
        assertThat(captor.getAllValues().get(0).getMessageType()).isEqualTo("TEXT");
        assertThat(captor.getAllValues().get(0).getContent()).isEqualTo("给你找了几个方向。");
    }

    /** returnDirect 但不是卡片的普通工具：返回值要原样保留，它就是给用户看的答案。 */
    @Test
    void returnDirectPlainTool_keepsResponseTextIntact() {
        ToolExecutionResult returned = executeOnce(
                Sinks.many().multicast().onBackpressureBuffer(),
                "searchMemories", "找到 3 条记忆。", "", true);

        ToolResponseMessage toolResponse = (ToolResponseMessage) returned.conversationHistory().stream()
                .filter(ToolResponseMessage.class::isInstance)
                .reduce((a, b) -> b)
                .orElseThrow();
        assertThat(toolResponse.getResponses().get(0).responseData()).isEqualTo("找到 3 条记忆。");
    }

    /** 非 returnDirect 时不做任何改写，卡片返回值原样交回框架续问模型。 */
    @Test
    void withoutReturnDirect_resultIsPassedThroughUnchanged() {
        String a2uiJson = """
                [{"version":"v0.9","createSurface":{"surfaceId":"card-1","catalogId":"x"}}]
                """;
        ToolExecutionResult returned = executeOnce(
                Sinks.many().multicast().onBackpressureBuffer(),
                "renderChoiceCard", a2uiJson, "", false);

        ToolResponseMessage toolResponse = (ToolResponseMessage) returned.conversationHistory().stream()
                .filter(ToolResponseMessage.class::isInstance)
                .reduce((a, b) -> b)
                .orElseThrow();
        assertThat(toolResponse.getResponses().get(0).responseData()).contains("createSurface");
    }

    // ─── 测试辅助 ──────────────────────────────────────────────

    private void executeOnce(Sinks.Many<AgUiEvent> sink, String toolName, String responseData, String interleavedText) {
        executeOnce(sink, toolName, responseData, interleavedText, false);
    }

    private ToolExecutionResult executeOnce(Sinks.Many<AgUiEvent> sink, String toolName, String responseData,
                                            String interleavedText, boolean returnDirect) {
        AssistantMessage assistantMessage = AssistantMessage.builder()
                .content(interleavedText)
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", toolName, "{}")))
                .build();
        ChatResponse chatResponse = new ChatResponse(List.of(new Generation(assistantMessage)));

        List<Message> history = List.of(
                new UserMessage("帮我推荐几个选项"),
                assistantMessage,
                ToolResponseMessage.builder()
                        .responses(List.of(new ToolResponseMessage.ToolResponse("call-1", toolName, responseData)))
                        .build());
        ToolExecutionResult result = DefaultToolExecutionResult.builder()
                .conversationHistory(history)
                .returnDirect(returnDirect)
                .build();
        Mockito.when(delegate.executeToolCalls(Mockito.any(), Mockito.any())).thenReturn(result);

        return manager.executeToolCalls(promptWithContext(sink), chatResponse);
    }

    private Prompt promptWithContext(Sinks.Many<AgUiEvent> sink) {
        ToolCallingChatOptions options = ToolCallingChatOptions.builder()
                .toolContext(Map.of(
                        PersistingToolCallingManager.CTX_CONVERSATION_KEY, "conv-1",
                        PersistingToolCallingManager.CTX_USER_ID, 42L,
                        PersistingToolCallingManager.CTX_SESSION_UUID, UUID.randomUUID(),
                        PersistingToolCallingManager.CTX_EVENT_SINK, sink))
                .build();
        return new Prompt(List.of(new UserMessage("帮我推荐几个选项")), options);
    }
}
