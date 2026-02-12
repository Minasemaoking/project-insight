package com.insight.storytrace.interceptor;

import com.insight.storytrace.config.StoryTraceProperties;
import com.insight.storytrace.core.EventType;
import com.insight.storytrace.core.StoryEvent;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.util.DataSummarizer;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * WebClient Story Trace Filter
 * 攔截 WebClient 的 HTTP 請求
 */
@Component
@ConditionalOnClass(name = "org.springframework.web.reactive.function.client.WebClient")
@RequiredArgsConstructor
public class WebClientStoryTraceFilter implements ExchangeFilterFunction {

    private static final Logger log = LoggerFactory.getLogger(WebClientStoryTraceFilter.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;

    @Override
    public Mono<ClientResponse> filter(ClientRequest request, ExchangeFunction next) {
        // 檢查是否正在追蹤
        if (!sessionManager.isTracing()) {
            return next.exchange(request);
        }

        long startTime = System.currentTimeMillis();

        return next.exchange(request)
            .doOnSuccess(response -> {
                long duration = System.currentTimeMillis() - startTime;
                recordHttpCall(request, response, null, duration);
            })
            .doOnError(error -> {
                long duration = System.currentTimeMillis() - startTime;
                recordHttpCall(request, null, error, duration);
            });
    }

    /**
     * 記錄 HTTP 呼叫事件
     */
    private void recordHttpCall(ClientRequest request, ClientResponse response,
                               Throwable error, long duration) {
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("method", request.method().name());
            data.put("url", request.url().toString());
            data.put("durationMs", duration);

            if (response != null) {
                data.put("status", response.statusCode().value());
            }

            if (error != null) {
                data.put("error", error.getClass().getSimpleName());
            }

            Map<String, Object> details = new LinkedHashMap<>();

            // Request headers
            if (!request.headers().isEmpty()) {
                details.put("requestHeaders", request.headers().toSingleValueMap());
            }

            // Response headers
            if (response != null && !response.headers().asHttpHeaders().isEmpty()) {
                details.put("responseHeaders", response.headers().asHttpHeaders().toSingleValueMap());
            }

            if (error != null) {
                details.put("errorMessage", error.getMessage());
            }

            boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();

            String summary = request.method().name() + " " + request.url() +
                           " (" + duration + "ms)" +
                           (isSlow ? " [SLOW]" : "") +
                           (error != null ? " [ERROR]" : "");

            StoryEvent event = StoryEvent.builder()
                .type(EventType.HTTP_CALL)
                .title("External HTTP Call (WebClient)")
                .summary(summary)
                .durationMs(duration)
                .data(data)
                .details(details)
                .error(error != null)
                .build();

            sessionManager.addEvent(event);

        } catch (Exception e) {
            log.warn("Failed to record WebClient HTTP call event", e);
        }
    }
}
