package com.doublez.pocketmindserver.ai.observability.langfuse;

import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 捕获 Provider SDK 的 HTTP 请求/响应 body,写入 Langfuse 展示字段。
 */
public class AiHttpBodyCaptureInterceptor implements Interceptor {

    private final boolean logFullPayload;
    private final int maxPayloadLength;

    public AiHttpBodyCaptureInterceptor(boolean logFullPayload, int maxPayloadLength) {
        this.logFullPayload = logFullPayload;
        this.maxPayloadLength = Math.max(0, maxPayloadLength);
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();

        LangfuseSpanWriter.trySetObservationInput(truncate(readRequestBody(request.body())));
        LangfuseSpanWriter.trySetMetadata("http_method", request.method());
        LangfuseSpanWriter.trySetMetadata("http_url", request.url().toString());

        Response response = chain.proceed(request);
        ResponseBody responseBody = response.body();
        if (responseBody == null) {
            LangfuseSpanWriter.trySetMetadata("http_status", response.code());
            return response;
        }

        MediaType contentType = responseBody.contentType();
        LangfuseSpanWriter.trySetMetadata("http_status", response.code());
        if (isEventStream(contentType)) {
            return response;
        }

        byte[] responseBytes = responseBody.bytes();
        String output = responseBytes.length == 0 ? "" : new String(responseBytes, StandardCharsets.UTF_8);
        LangfuseSpanWriter.trySetObservationOutput(truncate(output));

        return response.newBuilder()
                .body(ResponseBody.Companion.create(responseBytes, contentType))
                .build();
    }

    private String readRequestBody(RequestBody requestBody) throws IOException {
        if (requestBody == null || requestBody.isDuplex() || requestBody.isOneShot()) {
            return "";
        }
        Buffer buffer = new Buffer();
        requestBody.writeTo(buffer);
        return buffer.readString(StandardCharsets.UTF_8);
    }

    private boolean isEventStream(MediaType contentType) {
        return contentType != null
                && "text".equalsIgnoreCase(contentType.type())
                && "event-stream".equalsIgnoreCase(contentType.subtype());
    }

    private String truncate(String raw) {
        if (raw == null) {
            return "";
        }
        if (logFullPayload || maxPayloadLength <= 0 || raw.length() <= maxPayloadLength) {
            return raw;
        }
        return raw.substring(0, maxPayloadLength) + "...";
    }
}
