package com.insight.storytrace.interceptor;

import com.insight.storytrace.config.StoryTraceProperties;
import com.insight.storytrace.core.EventType;
import com.insight.storytrace.core.StoryEvent;
import com.insight.storytrace.core.TraceSession;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.util.DataSummarizer;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * RestClient 追蹤拦截器
 * Spring 6.1+ RestClient HTTP 调用追踪
 */
@RequiredArgsConstructor
public class RestClientStoryTraceInterceptor implements ClientHttpRequestInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RestClientStoryTraceInterceptor.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body,
                                       ClientHttpRequestExecution execution) throws IOException {

        TraceSession session = sessionManager.getCurrentSession();
        if (session == null) {
            return execution.execute(request, body);
        }

        Instant startTime = Instant.now();
        ClientHttpResponse response = null;
        Exception error = null;

        try {
            response = execution.execute(request, body);
            return response;

        } catch (Exception e) {
            error = e;
            throw e;

        } finally {
            recordHttpCall(request, body, response, error, startTime, session);
        }
    }

    private void recordHttpCall(HttpRequest request, byte[] body,
                               ClientHttpResponse response, Exception error,
                               Instant startTime, TraceSession session) {
        try {
            long duration = System.currentTimeMillis() - startTime.toEpochMilli();

            Map<String, Object> data = new HashMap<>();
            data.put("method", request.getMethod().name());
            data.put("url", request.getURI().toString());
            data.put("host", request.getURI().getHost());
            data.put("path", request.getURI().getPath());

            Map<String, Object> details = new HashMap<>();
            details.put("headers", dataSummarizer.summarize(request.getHeaders()));

            if (body != null && body.length > 0) {
                String bodyStr = new String(body);
                if (bodyStr.length() > properties.getLimits().getMaxStringLen()) {
                    bodyStr = bodyStr.substring(0, properties.getLimits().getMaxStringLen()) + "...";
                }
                details.put("requestBody", bodyStr);
            }

            if (response != null) {
                data.put("status", response.getStatusCode().value());
                details.put("responseHeaders", dataSummarizer.summarize(response.getHeaders()));
            }

            if (error != null) {
                data.put("error", error.getClass().getSimpleName());
                details.put("errorMessage", error.getMessage());
            }

            String title = String.format("HTTP %s %s",
                request.getMethod().name(),
                request.getURI().getHost() + request.getURI().getPath());

            StoryEvent event = StoryEvent.builder()
                .traceId(session.getTraceId())
                .timestamp(startTime)
                .durationMs(duration)
                .type(EventType.HTTP_CALL)
                .title(title)
                .summary(String.format("%s %s → %s",
                    request.getMethod().name(),
                    request.getURI(),
                    response != null ? response.getStatusCode().value() : "ERROR"))
                .data(data)
                .details(details)
                .error(error != null)
                .level(session.getCurrentLevel())
                .build();

            sessionManager.addEvent(event);

        } catch (Exception e) {
            log.error("Failed to record RestClient HTTP call", e);
        }
    }
}
