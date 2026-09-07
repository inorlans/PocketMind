package com.doublez.pocketmindserver.ai.application.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A2UI 选择卡片渲染工具——把模型给出的候选项渲染成一张可点击单选的卡片。
 *
 * <p>组件怎么摆放、如何交互以及具体视觉样式完全写死在移动端的
 * {@code PocketChoiceCard} 中，模型调用时只传业务数据（标题 + 候选项列表），
 * 不会接触任何组件 schema。
 * 这样既不占用模型上下文，也不会因为模型拼错组件结构而产出前端无法渲染的卡片。
 *
 * <p>卡片渲染本身不需要按用户维度查数据，但为了跟同类请求级工具集（记忆/资源）保持
 * 同样的接入方式，仍然走 Factory + 按请求创建实例这一套，方便调用方统一处理。
 */
@Slf4j
public class A2uiChoiceCardToolSet {

    /** PocketMind 自定义 Catalog 的稳定标识，必须和移动端保持一致。 */
    private static final String POCKETMIND_CATALOG_ID =
            "https://pocketmind.app/a2ui/catalogs/pocketmind/v1.json";

    private final ObjectMapper objectMapper;

    public A2uiChoiceCardToolSet(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * returnDirect：卡片渲染出来之后这一轮就该结束，等用户在卡片上做选择，不需要再让模型
     * 追加一句"我已经为你生成了卡片"之类的话。想说的话应该在【调用本工具之前】说，那段文本
     * 会作为独立消息落在卡片上方。
     *
     * <p>卡片本身不会因此丢失：它由 PersistingToolCallingManager 在工具执行完成时落库并通过
     * ACTIVITY_SNAPSHOT 推给客户端，跟"要不要再问一次模型"无关。
     */
    @Tool(returnDirect = true,
            description = "生成一张选择卡片，把若干候选项（如推荐的笔记、资源或方向）渲染成可点击的" +
            "单选列表展示给用户，用户选择后会提交确认。调用前请先想好具体的候选内容（标题+一句话说明），" +
            "本工具只负责按固定样式渲染卡片，不会自己检索或生成候选内容。适合“给我推荐几个选项让我选”" +
            "这类需要用户从多个选项里做单选决定的场景。卡片上还带一个“换一批”按钮：用户点击后你会收到" +
            "一条 actionName 为 regenerate_choices 的消息（不带用户的选择数据），此时应换一批不同的" +
            "候选内容重新调用本工具，而不是重复上一批。" +
            "注意：调用本工具后这一轮对话就结束了，会直接等用户在卡片上操作，你不会再有机会补充说明——" +
            "所以要说的引导语（比如“给你找了几个方向，看看哪个感兴趣”）必须在调用本工具【之前】说完。")
    public String renderChoiceCard(
            @ToolParam(description = "卡片标题，一句话说明这次要选什么") String title,
            @ToolParam(description = "候选项列表，建议 2-6 条，每条包含标题和一句话说明") List<ChoiceCardItem> items) {
        if (items == null || items.isEmpty()) {
            return "候选项不能为空，请至少提供一个选项。";
        }

        String surfaceId = "choice-card-" + UUID.randomUUID();
        List<Map<String, Object>> operations = List.of(
                createSurfaceMessage(surfaceId),
                updateComponentsMessage(surfaceId, title, items));

        try {
            return objectMapper.writeValueAsString(operations);
        } catch (Exception e) {
            log.warn("[a2ui-tool] 选择卡片序列化失败: {}", e.getMessage());
            return "卡片生成失败。";
        }
    }

    private Map<String, Object> createSurfaceMessage(String surfaceId) {
        Map<String, Object> createSurface = new LinkedHashMap<>();
        createSurface.put("surfaceId", surfaceId);
        createSurface.put("catalogId", POCKETMIND_CATALOG_ID);

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("version", "v0.9");
        message.put("createSurface", createSurface);
        return message;
    }

    /**
     * 只用 createSurface 开不出实际界面（它只声明 surfaceId/catalogId），
     * 真正的组件树要靠紧跟着的 updateComponents 一起发，两条消息合起来才是
     * 一张能渲染出内容的卡片——这也是前端 mock 场景里验证过的写法。
     */
    private Map<String, Object> updateComponentsMessage(String surfaceId, String title, List<ChoiceCardItem> items) {
        List<Map<String, Object>> components = new ArrayList<>();
        List<Map<String, Object>> options = new ArrayList<>();
        for (ChoiceCardItem item : items) {
            Map<String, Object> option = new LinkedHashMap<>();
            // value 使用业务标题，提交后模型可以直接理解用户选中了哪一项。
            option.put("value", item.title());
            option.put("title", item.title());
            option.put("description", item.description() == null ? "" : item.description());
            options.add(option);
        }

        Map<String, Object> cardProperties = new LinkedHashMap<>();
        cardProperties.put("title", title);
        cardProperties.put("items", options);
        components.add(component("root", "PocketChoiceCard", cardProperties));

        Map<String, Object> updateComponents = new LinkedHashMap<>();
        updateComponents.put("surfaceId", surfaceId);
        updateComponents.put("components", components);

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("version", "v0.9");
        message.put("updateComponents", updateComponents);
        return message;
    }

    private Map<String, Object> component(String id, String type, Map<String, Object> props) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("component", type);
        map.putAll(props);
        return map;
    }

    /** 一个候选项：标题 + 一句话说明。组件布局不受此结构影响，模型只填业务内容。 */
    public record ChoiceCardItem(String title, String description) {
    }

    public ToolCallback[] toToolCallbacks() {
        return ToolCallbacks.from(this);
    }

    @Component
    public static class A2uiChoiceCardToolSetFactory {

        private final ObjectMapper objectMapper;

        public A2uiChoiceCardToolSetFactory(ObjectMapper objectMapper) {
            this.objectMapper = objectMapper;
        }

        /**
         * userId 目前不参与卡片渲染逻辑，保留这个参数只是为了跟其它请求级
         * 工具集（记忆/资源）用同一种创建方式，方便调用方统一处理。
         */
        public A2uiChoiceCardToolSet createForUser(long userId) {
            return new A2uiChoiceCardToolSet(objectMapper);
        }
    }
}
