package com.doublez.pocketmindserver.ai.model;

import org.jspecify.annotations.NonNull;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.Ordered;
import reactor.core.publisher.Flux;

/**
 * 把请求的 model 字段强制纠正为这个 ChatClient 绑定的模型。
 *
 * spring-ai-openai 2.0.0 里，只要调用方自己 new 了一个 OpenAiChatOptions（哪怕只是为了带
 * responseFormat），没显式设置 .model(...) 的话，其构造函数会把 model 字段默认填成
 * "gpt-5-mini"（SDK 内置常量），而不是留 null。这个非 null 的值在跟 ChatModel 的默认配置
 * 合并时会覆盖掉 AiChatModelFactory 为这个 provider 配的真实模型。
 */
class ModelPinningAdvisor implements CallAdvisor, StreamAdvisor {

    private final String modelId;

    ModelPinningAdvisor(String modelId) {
        this.modelId = modelId;
    }

    @Override
    public String getName() {
        return "ModelPinningAdvisor";
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest chatClientRequest, CallAdvisorChain chain) {
        return chain.nextCall(pin(chatClientRequest));
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(@NonNull ChatClientRequest chatClientRequest, StreamAdvisorChain chain) {
        return chain.nextStream(pin(chatClientRequest));
    }

    private ChatClientRequest pin(ChatClientRequest request) {
        ChatOptions options = request.prompt().getOptions();
        if (options == null || modelId.equals(options.getModel())) {
            return request;
        }
        ChatOptions pinned = options.mutate().model(modelId).build();
        Prompt prompt = request.prompt().mutate().chatOptions(pinned).build();
        return request.mutate().prompt(prompt).build();
    }
}
