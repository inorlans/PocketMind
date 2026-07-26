package com.doublez.pocketmindserver.ai.config;

import org.springaicommunity.agent.tools.FileSystemTools;
import org.springaicommunity.agent.tools.ShellTools;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 交互式聊天可按请求启用的静态工具。
 */
@Configuration
public class AiToolsConfiguration {

    @Bean(AiBeanNames.STATIC_TOOL_CALLBACKS)
    public List<ToolCallback> staticToolCallbacks(AiToolsProperties properties) {
        if (!properties.enabled()) {
            return List.of();
        }

        List<ToolCallback> callbacks = new ArrayList<>();
        callbacks.addAll(Arrays.asList(toCallbacks(FileSystemTools.builder().build())));
        callbacks.addAll(Arrays.asList(toCallbacks(ShellTools.builder().build())));
        return List.copyOf(callbacks);
    }

    private ToolCallback[] toCallbacks(Object source) {
        if (source instanceof ToolCallback callback) {
            return new ToolCallback[]{callback};
        }
        if (source instanceof ToolCallback[] callbacks) {
            return callbacks;
        }
        return ToolCallbacks.from(source);
    }
}
