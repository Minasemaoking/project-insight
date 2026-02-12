package com.insight.storytrace.interceptor;

import com.insight.storytrace.config.StoryTraceProperties;
import com.insight.storytrace.core.EventType;
import com.insight.storytrace.core.StoryEvent;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import feign.Client;
import feign.Request;
import feign.Response;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/**
 * Feign Client Story Trace Wrapper
 * 使用裝飾器模式包裝 Feign Client，零侵入地追踪所有 Feign 調用
 */
@RequiredArgsConstructor
public class FeignClientStoryTraceWrapper implements Client {

    private static final Logger log = LoggerFactory.getLogger(FeignClientStoryTraceWrapper.class);

    private final Client delegate;  // 原有的 Feign Client
    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;
    private final SourceLocationResolver sourceLocationResolver;

    @Override
    public Response execute(Request request, Request.Options options) throws IOException {
        // 檢查是否正在追蹤
        if (!sessionManager.isTracing()) {
            return delegate.execute(request, options);
        }

        long startTime = System.currentTimeMillis();
        Response response = null;
        Exception error = null;

        try {
            // 執行實際的 Feign 調用
            response = delegate.execute(request, options);
            return response;

        } catch (Exception e) {
            error = e;
            throw e;

        } finally {
            recordFeignCall(request, response, error, startTime);
        }
    }

    /**
     * 記錄 Feign 調用事件
     */
    private void recordFeignCall(Request request, Response response, Exception error, long startTime) {
        try {
            long duration = System.currentTimeMillis() - startTime;

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("method", request.httpMethod().name());
            data.put("url", request.url());
            data.put("durationMs", duration);

            // 解析 URL
            try {
                java.net.URL url = new java.net.URL(request.url());
                data.put("host", url.getHost());
                data.put("path", url.getPath());
            } catch (Exception e) {
                log.debug("Failed to parse URL: {}", request.url());
            }

            Map<String, Object> details = new LinkedHashMap<>();

            // 請求 headers
            if (request.headers() != null && !request.headers().isEmpty()) {
                Map<String, Object> headers = new LinkedHashMap<>();
                request.headers().forEach((key, values) -> {
                    if (values.size() == 1) {
                        headers.put(key, values.iterator().next());
                    } else {
                        headers.put(key, values);
                    }
                });
                details.put("requestHeaders", dataSummarizer.summarize(headers));
            }

            // 請求 body
            if (request.body() != null && request.body().length > 0) {
                String bodyStr = new String(request.body(), request.charset() != null ?
                    request.charset() : StandardCharsets.UTF_8);
                details.put("requestBody", dataSummarizer.summarize(bodyStr));
            }

            // 響應信息
            if (response != null) {
                data.put("status", response.status());

                // 響應 headers
                if (response.headers() != null && !response.headers().isEmpty()) {
                    Map<String, Object> respHeaders = new LinkedHashMap<>();
                    response.headers().forEach((key, values) -> {
                        if (values.size() == 1) {
                            respHeaders.put(key, values.iterator().next());
                        } else {
                            respHeaders.put(key, values);
                        }
                    });
                    details.put("responseHeaders", dataSummarizer.summarize(respHeaders));
                }

                // 響應 body（如果可讀）
                if (response.body() != null) {
                    try {
                        String bodyStr = new String(
                            response.body().asInputStream().readAllBytes(),
                            response.charset() != null ? response.charset() : StandardCharsets.UTF_8
                        );
                        if (!bodyStr.isEmpty()) {
                            details.put("responseBody", dataSummarizer.summarize(bodyStr));
                        }
                    } catch (Exception e) {
                        log.debug("Failed to read response body", e);
                    }
                }
            }

            // 錯誤信息
            if (error != null) {
                data.put("error", error.getClass().getSimpleName());
                details.put("errorMessage", error.getMessage());
            }

            // ⭐ 添加源碼位置（調用 FeignClient 的業務方法）
            addCallerSourceLocation(details);

            boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();

            String summary = String.format("%s %s → %s (%dms)%s%s",
                request.httpMethod().name(),
                request.url(),
                response != null ? response.status() : "ERROR",
                duration,
                isSlow ? " [SLOW]" : "",
                error != null ? " [ERROR]" : ""
            );

            StoryEvent event = StoryEvent.builder()
                .type(EventType.HTTP_CALL)
                .title("Feign Client Call")
                .summary(summary)
                .timestamp(Instant.ofEpochMilli(startTime))
                .durationMs(duration)
                .data(data)
                .details(details)
                .error(error != null)
                .build();

            sessionManager.addEvent(event);

        } catch (Exception e) {
            log.warn("Failed to record Feign call event", e);
        }
    }

    /**
     * 添加調用者的源碼位置
     * 分析 stack trace 找到第一個業務方法（在 packageInclude 範圍內）
     */
    private void addCallerSourceLocation(Map<String, Object> details) {
        try {
            StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();

            // 遍歷 stack trace，找到第一個在 packageInclude 範圍內的方法
            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();

                // 跳過 Story Trace 自己的類
                if (className.startsWith("com.insight.storytrace")) {
                    continue;
                }

                // 跳過 Spring、Feign 和 Java 內部類
                if (className.startsWith("org.springframework") ||
                    className.startsWith("feign.") ||
                    className.startsWith("com.sun.proxy") ||
                    className.startsWith("jdk.proxy") ||
                    className.startsWith("java.") ||
                    className.startsWith("jdk.") ||
                    className.startsWith("sun.")) {
                    continue;
                }

                // 跳過動態代理類
                if (className.contains("$$") || className.contains("$Proxy")) {
                    continue;
                }

                // 檢查是否在 packageInclude 範圍內
                if (!properties.getPackageInclude().isEmpty()) {
                    boolean matched = false;
                    for (String pkg : properties.getPackageInclude()) {
                        if (className.startsWith(pkg)) {
                            matched = true;
                            break;
                        }
                    }
                    if (!matched) {
                        continue;
                    }
                }

                // 找到了業務方法，提取源碼位置
                String methodName = element.getMethodName();
                String sourceFile = className.replace('.', '/') + ".java";

                // ⭐ 使用 stack trace element 的行號（實際調用發生的行號）
                int lineNumber = element.getLineNumber();
                String sourceFilePath = sourceLocationResolver.getSourceFilePath(className);

                Map<String, Object> sourceLocation = new LinkedHashMap<>();
                sourceLocation.put("className", className);
                sourceLocation.put("methodName", methodName);
                sourceLocation.put("sourceFile", sourceFile);

                if (sourceFilePath != null) {
                    sourceLocation.put("sourceFilePath", sourceFilePath);
                }

                if (lineNumber > 0) {
                    sourceLocation.put("lineNumber", lineNumber);
                }

                details.put("sourceLocation", sourceLocation);

                log.debug("Found Feign caller source location: {}.{} at line {}",
                         className, methodName, lineNumber);
                break;
            }

        } catch (Exception e) {
            log.debug("Failed to add caller source location", e);
        }
    }
}
