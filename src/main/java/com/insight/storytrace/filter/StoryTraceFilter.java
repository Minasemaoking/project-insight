package com.insight.storytrace.filter;

import com.insight.storytrace.config.StoryTraceProperties;
import com.insight.storytrace.core.EventType;
import com.insight.storytrace.core.StoryEvent;
import com.insight.storytrace.core.TraceSession;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.renderer.HtmlRenderer;
import com.insight.storytrace.util.DataSummarizer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StreamUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingRequestWrapper;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/**
 * Story Trace HTTP Filter
 * 攔截 HTTP 請求，生成 traceId，記錄 HTTP_IN/HTTP_OUT 事件
 */
@RequiredArgsConstructor
public class StoryTraceFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(StoryTraceFilter.class);

    private final StoryTraceProperties properties;
    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final HtmlRenderer htmlRenderer;

    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                     HttpServletResponse response,
                                     FilterChain filterChain) throws ServletException, IOException {

        // 判斷是否應該追蹤此請求
        if (!shouldTrace(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        // 生成 traceId
        String traceId = UUID.randomUUID().toString();
        MDC.put("traceId", traceId);

        // 包裝 request 和 response（用於讀取 body）
        ContentCachingRequestWrapper wrappedRequest = new ContentCachingRequestWrapper(request);
        ContentCachingResponseWrapper wrappedResponse = new ContentCachingResponseWrapper(response);

        // 開始追蹤會話
        TraceSession session = sessionManager.startSession(traceId);
        session.setRequestPath(request.getRequestURI());
        session.setHttpMethod(request.getMethod());

        Instant startTime = Instant.now();

        try {
            // 執行請求
            filterChain.doFilter(wrappedRequest, wrappedResponse);

        } catch (Exception e) {
            // 記錄錯誤事件
            recordError(e, session);
            session.markFailed();
            throw e;

        } finally {
            try {
                // 記錄 HTTP_IN 事件（在 filter chain 之後，request body 才會被緩存）
                recordHttpIn(wrappedRequest, session, startTime);

                // 記錄 HTTP_OUT 事件
                long duration = System.currentTimeMillis() - startTime.toEpochMilli();
                session.setHttpStatus(wrappedResponse.getStatus());
                recordHttpOut(wrappedRequest, wrappedResponse, duration, session, startTime);

                // 結束會話
                TraceSession completedSession = sessionManager.endSession();

                // 渲染 HTML 報告
                if (completedSession != null && !completedSession.isEmpty()) {
                    htmlRenderer.render(completedSession);
                }

                // 複製 response body（重要！）
                wrappedResponse.copyBodyToResponse();

            } finally {
                // 清理 MDC
                MDC.remove("traceId");
            }
        }
    }

    /**
     * 判斷是否應該追蹤此請求
     */
    private boolean shouldTrace(HttpServletRequest request) {
        String path = request.getRequestURI();

        // 檢查黑名單
        for (String excludePath : properties.getTrigger().getPathExclude()) {
            if (pathMatcher.match(excludePath, path)) {
                return false;
            }
        }

        // ⭐ 如果配置了 always-on，直接追踪（不需要 header）
        if (properties.getTrigger().isAlwaysOn()) {
            // 檢查白名單路徑
            if (!properties.getTrigger().getPathInclude().isEmpty()) {
                for (String includePath : properties.getTrigger().getPathInclude()) {
                    if (pathMatcher.match(includePath, path)) {
                        return true;
                    }
                }
                return false;
            }
            return true;
        }

        // 檢查 header 觸發
        String headerValue = request.getHeader(properties.getTrigger().getHeaderName());
        if (properties.getTrigger().getHeaderValue().equalsIgnoreCase(headerValue)) {
            return true;
        }

        // 檢查白名單路徑
        if (!properties.getTrigger().getPathInclude().isEmpty()) {
            for (String includePath : properties.getTrigger().getPathInclude()) {
                if (pathMatcher.match(includePath, path)) {
                    return true;
                }
            }
            return false;
        }

        return false;
    }

    /**
     * 記錄 HTTP_IN 事件
     */
    private void recordHttpIn(ContentCachingRequestWrapper request, TraceSession session, Instant startTime) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("method", request.getMethod());
        data.put("path", request.getRequestURI());
        data.put("query", request.getQueryString());

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("headers", extractHeaders(request));
        details.put("remoteAddr", request.getRemoteAddr());

        // Request body（可選）
        if (!properties.getMask().isMaskRequestBody()) {
            String body = getRequestBody(request);
            if (body != null && !body.isEmpty()) {
                details.put("body", dataSummarizer.summarize(body));
            }
        }

        StoryEvent event = StoryEvent.builder()
            .type(EventType.HTTP_IN)
            .title("HTTP Request")
            .summary(request.getMethod() + " " + request.getRequestURI())
            .timestamp(startTime)  // ⭐ 使用請求開始時間
            .data(data)
            .details(details)
            .build();

        // 插入到事件列表開頭，確保 HTTP_IN 總是第一個事件
        session.addEventAtBeginning(event);
    }

    /**
     * 記錄 HTTP_OUT 事件
     */
    private void recordHttpOut(ContentCachingRequestWrapper request,
                               ContentCachingResponseWrapper response,
                               long duration,
                               TraceSession session,
                               Instant startTime) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", response.getStatus());
        data.put("durationMs", duration);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("headers", extractResponseHeaders(response));

        // Response body（可選）
        if (!properties.getMask().isMaskResponseBody()) {
            String body = getResponseBody(response);
            if (body != null && !body.isEmpty()) {
                details.put("body", dataSummarizer.summarize(body));
            }
        }

        boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();

        StoryEvent event = StoryEvent.builder()
            .type(EventType.HTTP_OUT)
            .title("HTTP Response")
            .summary("Status: " + response.getStatus() + ", Duration: " + duration + "ms" +
                     (isSlow ? " [SLOW]" : ""))
            .timestamp(startTime)  // ⭐ 使用請求開始時間，表示整個請求的生命週期
            .durationMs(duration)
            .data(data)
            .details(details)
            .build();

        session.addEvent(event);
    }

    /**
     * 記錄錯誤事件
     */
    private void recordError(Exception e, TraceSession session) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("exception", e.getClass().getSimpleName());
        data.put("message", e.getMessage());

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("stackTrace", Arrays.toString(Arrays.copyOf(e.getStackTrace(), 10)));

        StoryEvent event = StoryEvent.builder()
            .type(EventType.ERROR)
            .title("Exception Occurred")
            .summary(e.getClass().getSimpleName() + ": " + e.getMessage())
            .data(data)
            .details(details)
            .error(true)
            .build();

        session.addEvent(event);
    }

    /**
     * 提取請求 headers
     */
    private Map<String, String> extractHeaders(HttpServletRequest request) {
        Map<String, String> headers = new LinkedHashMap<>();
        Enumeration<String> headerNames = request.getHeaderNames();
        while (headerNames.hasMoreElements()) {
            String name = headerNames.nextElement();
            headers.put(name, request.getHeader(name));
        }
        return headers;
    }

    /**
     * 提取響應 headers
     */
    private Map<String, String> extractResponseHeaders(HttpServletResponse response) {
        Map<String, String> headers = new LinkedHashMap<>();
        for (String name : response.getHeaderNames()) {
            headers.put(name, response.getHeader(name));
        }
        return headers;
    }

    /**
     * 獲取請求 body
     */
    private String getRequestBody(ContentCachingRequestWrapper request) {
        try {
            byte[] content = request.getContentAsByteArray();
            if (content.length > 0) {
                return new String(content, StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            log.debug("Failed to read request body", e);
        }
        return null;
    }

    /**
     * 獲取響應 body
     */
    private String getResponseBody(ContentCachingResponseWrapper response) {
        try {
            byte[] content = response.getContentAsByteArray();
            if (content.length > 0) {
                return new String(content, StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            log.debug("Failed to read response body", e);
        }
        return null;
    }
}
