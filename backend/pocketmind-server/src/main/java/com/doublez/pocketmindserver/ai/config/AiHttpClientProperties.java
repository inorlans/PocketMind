package com.doublez.pocketmindserver.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI Provider SDK 的 HTTP 配置。
 */
@ConfigurationProperties(prefix = "pocketmind.ai.http")
public record AiHttpClientProperties(
        int connectTimeoutMs,
        int readTimeoutMs,
        int maxRetries
) {

    public AiHttpClientProperties {
        if (connectTimeoutMs <= 0) {
            connectTimeoutMs = 30_000;
        }
        if (readTimeoutMs <= 0) {
            // 视觉场景图片转 Base64 后 payload 较大，给更宽松的默认值。
            readTimeoutMs = 180_000;
        }
        if (maxRetries <= 0) {
            maxRetries = 2;
        }
    }
}
