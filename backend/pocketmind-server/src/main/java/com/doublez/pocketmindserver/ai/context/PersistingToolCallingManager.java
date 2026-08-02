package com.doublez.pocketmindserver.ai.context;

import com.doublez.pocketmindserver.agui.AgUiEvent;
import com.doublez.pocketmindserver.chat.domain.message.ChatMessageEntity;
import com.doublez.pocketmindserver.chat.domain.message.ChatMessageRepository;
import com.doublez.pocketmindserver.chat.domain.message.ChatRole;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.DefaultToolExecutionResult;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.definition.ToolDefinition;
import reactor.core.publisher.Sinks;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 工具调用落库装饰器：在工具真正执行完成的那一刻，把这一轮的「调用前旁白文本 +
 * tool_call + tool_result」按生成顺序落库，并（若调用方挂了事件 sink）推送对应的
 * AG-UI 事件供 SSE 转发。
 *
 * <p><b>为什么挂在 ToolCallingManager 这一层</b>：「工具调用产生了结果」是执行完成那一刻
 * 就成立的事实，跟框架接下来要不要把结果续问给模型没有因果关系。之前这套逻辑挂在 advisor
 * 链上，靠观察「下一次模型请求的 instructions 增量」反推上一轮发生了什么——等于把业务事实
 * 绑在了控制流细节上：一旦某轮不再续问（{@code @Tool(returnDirect = true)} 就是这种正常
 * 控制流），落库和推送会被静默跳过。挂在这里则无条件触发，因为 executeToolCalls 的调用
 * 位置在框架判断 returnDirect 之前。
 *
 * <p><b>为什么不挂在 ToolCallback 这一层</b>：那一层拿不到 toolCallId（
 * {@code call(String, ToolContext)} 的签名里没有），而 OpenAI 兼容协议要求 tool 消息的
 * tool_call_id 必须与模型分配的 tool_calls[].id 严格对应，伪造的 id 会被网关拒。这里的
 * 入参 chatResponse 带着模型分配的真实 tool_calls，返回值里带着配对的响应，两侧都是真值。
 *
 * <p>调用方必须通过 toolContext 传入 {@link #CTX_CONVERSATION_KEY}/{@link #CTX_USER_ID}/
 * {@link #CTX_SESSION_UUID}，否则视为无需落库的场景（没有会话上下文的一次性调用），
 * 原样放行不做任何事。用 toolContext 而不是 advisor param，是因为这一层只拿得到 Prompt，
 * 拿不到 ChatClientRequest。
 *
 * <p>事件粒度上的已知取舍：工具执行本身没有流式 API（{@code ToolCallback.call} 返回 String，
 * {@code executeToolCalls} 返回 ToolExecutionResult，都没有 Flux/异步变体），所以「一次工具
 * 调用」在这一层是原子的，TOOL_CALL_START/END 背靠背发出、不发 TOOL_CALL_ARGS。
 *
 * <p>注意这不代表参数级的流式信息不存在：模型吐 tool_call 的 arguments 本来就是分片的，
 * 而 MessageAggregator 是纯 passthrough（doOnNext 累积 + doOnComplete 交出聚合结果），每个
 * chunk 都照原样流向下游。这一层看不到它们，只是因为按设计收到的是【已聚合】的 ChatResponse。
 * 所以以后真要做参数级进度条，不必放弃框架托管的执行循环，加一个观察 Flux&lt;ChatClientResponse&gt;
 * 的 StreamAdvisor 就够。
 */
@Slf4j
public class PersistingToolCallingManager implements ToolCallingManager {

    public static final String CTX_CONVERSATION_KEY = "pm.persist.conversationKey";
    public static final String CTX_USER_ID = "pm.persist.userId";
    public static final String CTX_SESSION_UUID = "pm.persist.sessionUuid";
    public static final String CTX_PARENT_UUID = "pm.persist.parentUuid";
    public static final String CTX_EVENT_SINK = "pm.persist.eventSink";

    private static final int MAX_TRACKED_CONVERSATIONS = 200;

    /** A2UI 消息里"恰好一个"的顶层动作键，跟 genui 客户端做的强制校验对齐。 */
    private static final Set<String> A2UI_ACTION_KEYS =
            Set.of("createSurface", "updateComponents", "updateDataModel", "deleteSurface");

    private final ToolCallingManager delegate;
    private final ChatMessageRepository chatMessageRepository;
    private final ObjectMapper objectMapper;

    /** conversationKey -> 已落库的消息链尾 uuid。 */
    private final ConcurrentMap<String, UUID> tailParentUuids = new ConcurrentHashMap<>();
    /**
     * conversationKey -> 这轮已作为独立 TEXT 消息落库的"工具调用前文本"拼接。
     * 终态落 assistant 收尾文本时，从整轮全文里剥掉这部分前缀，避免同一段文本落两遍。
     */
    private final ConcurrentMap<String, StringBuilder> persistedInterleavedText = new ConcurrentHashMap<>();

    public PersistingToolCallingManager(ToolCallingManager delegate,
                                        ChatMessageRepository chatMessageRepository,
                                        ObjectMapper objectMapper) {
        this.delegate = delegate;
        this.chatMessageRepository = chatMessageRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    public List<ToolDefinition> resolveToolDefinitions(ToolCallingChatOptions chatOptions) {
        return delegate.resolveToolDefinitions(chatOptions);
    }

    @Override
    public ToolExecutionResult executeToolCalls(Prompt prompt, ChatResponse chatResponse) {
        ToolExecutionResult result = delegate.executeToolCalls(prompt, chatResponse);
        Set<String> cardToolCallIds = new java.util.HashSet<>();
        try {
            persist(prompt, chatResponse, result, cardToolCallIds);
        } catch (Exception e) {
            // 落库失败不能影响这一轮工具调用本身的结果，否则一次落库异常会整轮对话失败。
            log.warn("[tool-persist] 工具调用落库失败，跳过本轮落库: error={}", e.getMessage(), e);
        }
        return suppressCardTextWhenReturningDirect(result, cardToolCallIds);
    }

    /**
     * returnDirect 的工具，框架会把它的返回值当成这一轮的最终回答文本
     * （{@code ToolExecutionResult.buildGenerations} 对每个 tool response 做
     * {@code new AssistantMessage(responseData)}）。卡片工具的返回值是一大段 A2UI JSON，
     * 直接当文本流给用户就是满屏裸 JSON。
     *
     * <p>卡片这一轮已经通过 ACTIVITY_SNAPSHOT 事件推给客户端、也已经落库，文本通道不该再送
     * 第二遍，所以把卡片那几条响应的 responseData 清空，让最终回答文本为空。只清返回给框架的
     * 这份内存副本：库里存的是完整 JSON，跨轮历史从库里重建，不受影响；而 returnDirect 这一轮
     * 不会再有模型调用，这份副本也不会被喂给任何模型。
     */
    private ToolExecutionResult suppressCardTextWhenReturningDirect(ToolExecutionResult result,
                                                                   Set<String> cardToolCallIds) {
        if (result == null || !result.returnDirect() || cardToolCallIds.isEmpty()) {
            return result;
        }
        List<Message> rewritten = new ArrayList<>();
        for (Message message : result.conversationHistory()) {
            if (message instanceof ToolResponseMessage toolResponseMessage) {
                List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>();
                for (ToolResponseMessage.ToolResponse resp : toolResponseMessage.getResponses()) {
                    responses.add(cardToolCallIds.contains(resp.id())
                            ? new ToolResponseMessage.ToolResponse(resp.id(), resp.name(), "")
                            : resp);
                }
                rewritten.add(ToolResponseMessage.builder().responses(responses).build());
            } else {
                rewritten.add(message);
            }
        }
        return DefaultToolExecutionResult.builder()
                .conversationHistory(rewritten)
                .returnDirect(true)
                .build();
    }

    private void persist(Prompt prompt, ChatResponse chatResponse, ToolExecutionResult result,
                         Set<String> cardToolCallIds) {
        Map<String, Object> ctx = toolContextOf(prompt);
        String conversationKey = (String) ctx.get(CTX_CONVERSATION_KEY);
        Object rawUserId = ctx.get(CTX_USER_ID);
        Object rawSessionUuid = ctx.get(CTX_SESSION_UUID);
        if (conversationKey == null || rawUserId == null || rawSessionUuid == null) {
            return;
        }
        long userId = (Long) rawUserId;
        UUID sessionUuid = (UUID) rawSessionUuid;

        UUID parentUuid = tailParentUuids.get(conversationKey);
        if (parentUuid == null) {
            parentUuid = (UUID) ctx.get(CTX_PARENT_UUID);
        }

        @SuppressWarnings("unchecked")
        Sinks.Many<AgUiEvent> eventSink = (Sinks.Many<AgUiEvent>) ctx.get(CTX_EVENT_SINK);

        List<AssistantMessage.ToolCall> toolCalls = toolCallsOf(chatResponse);
        if (toolCalls.isEmpty()) {
            return;
        }

        // 一条带 toolCalls 的 AssistantMessage 上，模型可能同时输出了"调用工具前想说的话"
        // (OpenAI 兼容 API 里 content 和 tool_calls 同条)。这段文本按生成顺序在工具【之前】，
        // 先把它落成一条独立 ASSISTANT TEXT 消息(时间戳早于紧接着的 TOOL_CALL，reload 时排在
        // 工具前)，否则它会被并进流末尾的整轮全文、跑到卡片后面。文本的流式呈现由
        // SseReplyService 的 TEXT_MESSAGE_CONTENT 事件负责，这里只落库、不重复发事件。
        String interleavedText = interleavedTextOf(chatResponse);
        if (interleavedText != null && !interleavedText.isBlank()) {
            UUID textUuid = UUID.randomUUID();
            chatMessageRepository.save(ChatMessageEntity.create(
                    textUuid, userId, sessionUuid, parentUuid, ChatRole.ASSISTANT, interleavedText, List.of()));
            parentUuid = textUuid;
            persistedInterleavedText
                    .computeIfAbsent(conversationKey, k -> new StringBuilder())
                    .append(interleavedText);
        }

        for (AssistantMessage.ToolCall call : toolCalls) {
            UUID uuid = UUID.randomUUID();
            chatMessageRepository.save(ChatMessageEntity.createTool(
                    uuid, userId, sessionUuid, parentUuid, "TOOL_CALL", ChatRole.TOOL_CALL, toToolCallJson(call)));
            parentUuid = uuid;
            emit(eventSink, new AgUiEvent.ToolCallStart(call.id(), call.name()));
            emit(eventSink, new AgUiEvent.ToolCallEnd(call.id()));
        }

        for (ToolResponseMessage.ToolResponse resp : toolResponsesOf(result, toolCalls)) {
            UUID uuid = UUID.randomUUID();
            // 落库内容跟事件类型无关：不管这次结果要不要发 ACTIVITY_SNAPSHOT，
            // 都只存这一条 TOOL_RESULT，content 是工具的完整原始返回值。
            chatMessageRepository.save(ChatMessageEntity.createTool(
                    uuid, userId, sessionUuid, parentUuid, "TOOL_RESULT", ChatRole.TOOL_RESULT, toToolResultJson(resp)));
            parentUuid = uuid;

            Object a2uiEnvelope = tryParseA2uiEnvelope(resp.responseData());
            if (a2uiEnvelope != null) {
                cardToolCallIds.add(resp.id());
                emit(eventSink, new AgUiEvent.ActivitySnapshot(uuid.toString(), "a2ui-surface", a2uiEnvelope));
            } else {
                emit(eventSink, new AgUiEvent.ToolCallResult(uuid.toString(), resp.id(), toContentString(resp.responseData())));
            }
        }

        tailParentUuids.put(conversationKey, parentUuid);
        evictWhenTooManyConversations();
    }

    private Map<String, Object> toolContextOf(Prompt prompt) {
        if (prompt.getOptions() instanceof ToolCallingChatOptions options && options.getToolContext() != null) {
            return options.getToolContext();
        }
        return Map.of();
    }

    private List<AssistantMessage.ToolCall> toolCallsOf(ChatResponse chatResponse) {
        List<AssistantMessage.ToolCall> calls = new ArrayList<>();
        if (chatResponse == null || chatResponse.getResults() == null) {
            return calls;
        }
        for (Generation generation : chatResponse.getResults()) {
            AssistantMessage output = generation == null ? null : generation.getOutput();
            if (output != null && output.getToolCalls() != null) {
                calls.addAll(output.getToolCalls());
            }
        }
        return calls;
    }

    private String interleavedTextOf(ChatResponse chatResponse) {
        if (chatResponse == null || chatResponse.getResults() == null) {
            return null;
        }
        StringBuilder text = new StringBuilder();
        for (Generation generation : chatResponse.getResults()) {
            AssistantMessage output = generation == null ? null : generation.getOutput();
            if (output != null && output.getText() != null) {
                text.append(output.getText());
            }
        }
        return text.toString();
    }

    /**
     * 从这轮的执行结果里挑出本轮 tool_call 对应的响应。
     *
     * <p>conversationHistory 是"完整历史 + 本轮新增"，跨轮读回的历史工具响应也在里面；
     * 按本轮 toolCallId 过滤，既拿到该落的，又天然不会把历史的重复落一遍。
     */
    private List<ToolResponseMessage.ToolResponse> toolResponsesOf(ToolExecutionResult result,
                                                                   List<AssistantMessage.ToolCall> toolCalls) {
        List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>();
        if (result == null || result.conversationHistory() == null) {
            return responses;
        }
        Set<String> currentIds = new java.util.HashSet<>();
        for (AssistantMessage.ToolCall call : toolCalls) {
            currentIds.add(call.id());
        }
        for (Message message : result.conversationHistory()) {
            if (message instanceof ToolResponseMessage toolResponseMessage) {
                for (ToolResponseMessage.ToolResponse resp : toolResponseMessage.getResponses()) {
                    if (currentIds.contains(resp.id())) {
                        responses.add(resp);
                    }
                }
            }
        }
        return responses;
    }

    private void evictWhenTooManyConversations() {
        if (tailParentUuids.size() <= MAX_TRACKED_CONVERSATIONS) {
            return;
        }
        // 简单淘汰：移除一个任意 key
        String anyKey = tailParentUuids.keySet().stream().findFirst().orElse(null);
        if (anyKey != null) {
            tailParentUuids.remove(anyKey);
            persistedInterleavedText.remove(anyKey);
        }
    }

    private void emit(Sinks.Many<AgUiEvent> eventSink, AgUiEvent event) {
        if (eventSink != null) {
            eventSink.tryEmitNext(event);
        }
    }

    private String toContentString(Object responseData) {
        if (responseData instanceof String s) {
            return s;
        }
        return writeJson(responseData);
    }

    /**
     * 判断工具的原始返回值是不是一张 A2UI 卡片（而非普通工具的文本结果）。
     * 只做轻量校验：能解析成 JSON，且每条消息都带 version=v0.9 和恰好一个
     * 顶层动作键——这是 genui 客户端严格校验的最小子集，够用来区分卡片工具
     * 和普通工具，不需要照抄客户端完整的组件 schema 校验。
     *
     * <p>兼容单条消息（Map）和多条消息组成的数组（List）两种落地形状：
     * 一张完整卡片通常要 createSurface + updateComponents 两条消息才能显示
     * 内容，卡片工具会把它们打包成数组一起返回。
     */
    private Object tryParseA2uiEnvelope(String responseData) {
        if (responseData == null || responseData.isBlank()) {
            return null;
        }
        Object json;
        try {
            json = objectMapper.readValue(responseData, Object.class);
        } catch (Exception e) {
            return null;
        }
        if (json instanceof List<?> messages) {
            if (!messages.isEmpty() && messages.stream().allMatch(this::isA2uiMessage)) {
                return json;
            }
            return null;
        }
        return isA2uiMessage(json) ? json : null;
    }

    private boolean isA2uiMessage(Object json) {
        if (!(json instanceof Map<?, ?> map)) {
            return false;
        }
        if (!"v0.9".equals(map.get("version"))) {
            return false;
        }
        long actionKeyCount = map.keySet().stream()
                .filter(A2UI_ACTION_KEYS::contains)
                .count();
        return actionKeyCount == 1;
    }

    private String toToolCallJson(AssistantMessage.ToolCall call) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("toolCallId", call.id());
        map.put("type", call.type());
        map.put("name", call.name());
        map.put("arguments", call.arguments());
        return writeJson(map);
    }

    private String toToolResultJson(ToolResponseMessage.ToolResponse resp) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("toolCallId", resp.id());
        map.put("name", resp.name());
        map.put("result", resp.responseData());
        return writeJson(map);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            log.warn("tool payload json serialize failed: {}", e.getMessage());
            return "{}";
        }
    }

    /**
     * 取某次会话当前已落库的消息链尾 uuid，供调用方（SseReplyService/AiAnalysePollingService）
     * 作为紧接着要落库的 assistant 回复的 parentUuid。
     */
    public UUID getCurrentParentUuid(String conversationKey) {
        return conversationKey == null ? null : tailParentUuids.get(conversationKey);
    }

    /**
     * 取这轮已作为独立 TEXT 消息落库的"工具调用前文本"拼接（见 {@link #persist}）。
     * 调用方落终态 assistant 回复时，从整轮全文里剥掉这段前缀，避免重复落库。
     * 没有工具前文本时返回空串。
     */
    public String getPersistedInterleavedText(String conversationKey) {
        if (conversationKey == null) {
            return "";
        }
        StringBuilder sb = persistedInterleavedText.get(conversationKey);
        return sb == null ? "" : sb.toString();
    }
}
