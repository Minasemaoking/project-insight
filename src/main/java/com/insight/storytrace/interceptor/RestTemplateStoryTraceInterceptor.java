package com.insight.storytrace.interceptor;

import com.insight.storytrace.config.StoryTraceProperties;
import com.insight.storytrace.core.EventType;
import com.insight.storytrace.core.StoryEvent;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.util.DataSummarizer;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * RestTemplate Story Trace Interceptor
 * 攔截 RestTemplate 的 HTTP 請求
 */
@RequiredArgsConstructor
public class RestTemplateStoryTraceInterceptor implements ClientHttpRequestInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RestTemplateStoryTraceInterceptor.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body,
                                       ClientHttpRequestExecution execution) throws IOException {
        // 檢查是否正在追蹤
        if (!sessionManager.isTracing()) {
            return execution.execute(request, body);
        }

        long startTime = System.currentTimeMillis();
        ClientHttpResponse response = null;
        Throwable error = null;

        try {
            // 執行請求
            response = execution.execute(request, body);
            return response;

        } catch (IOException e) {
            error = e;
            throw e;

        } finally {
            long duration = System.currentTimeMillis() - startTime;

            // 記錄事件
            recordHttpCall(request, body, response, error, duration, startTime);
        }
    }

    /**
     * 記錄 HTTP 呼叫事件
     */
    private void recordHttpCall(HttpRequest request, byte[] requestBody,
                               ClientHttpResponse response, Throwable error, long duration, long startTime) {
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("method", request.getMethod().name());
            data.put("url", request.getURI().toString());
            data.put("durationMs", duration);

            if (response != null) {
                data.put("status", response.getStatusCode().value());
            }

            if (error != null) {
                data.put("error", error.getClass().getSimpleName());
            }

            Map<String, Object> details = new LinkedHashMap<>();

            // Request headers
            if (!request.getHeaders().isEmpty()) {
                details.put("requestHeaders", request.getHeaders().toSingleValueMap());
            }

            // Request body
            if (requestBody != null && requestBody.length > 0) {
                String body = new String(requestBody, StandardCharsets.UTF_8);
                details.put("requestBody", dataSummarizer.summarize(body));
            }

            // Response
            if (response != null) {
                // Response headers
                if (!response.getHeaders().isEmpty()) {
                    details.put("responseHeaders", response.getHeaders().toSingleValueMap());
                }

                // Response body（注意：讀取會消耗 stream，需謹慎）
                // 為避免影響業務，這裡不讀取 response body
                // 如需要，可使用 BufferingClientHttpRequestFactory
            }

            if (error != null) {
                details.put("errorMessage", error.getMessage());
            }

            boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();

            String summary = request.getMethod().name() + " " + request.getURI() +
                           " (" + duration + "ms)" +
                           (isSlow ? " [SLOW]" : "") +
                           (error != null ? " [ERROR]" : "");

            StoryEvent event = StoryEvent.builder()
                .type(EventType.HTTP_CALL)
                .title("External HTTP Call")
                .summary(summary)
                .timestamp(java.time.Instant.ofEpochMilli(startTime))  // ⭐ 使用 HTTP 呼叫開始時間
                .durationMs(duration)
                .data(data)
                .details(details)
                .error(error != null)
                .build();

            sessionManager.addEvent(event);

        } catch (Exception e) {
            log.warn("Failed to record HTTP call event", e);
        }
    }
}
