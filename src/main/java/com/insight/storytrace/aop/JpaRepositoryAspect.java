package com.insight.storytrace.aop;

import com.insight.storytrace.config.StoryTraceProperties;
import com.insight.storytrace.core.EventType;
import com.insight.storytrace.core.StoryEvent;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JPA Repository 追蹤 Aspect
 *
 * 自動追蹤所有 Spring Data JPA Repository 的方法調用
 * 記錄 Repository 方法、參數、返回值和執行時間
 */
@Aspect
@RequiredArgsConstructor
public class JpaRepositoryAspect {

    private static final Logger log = LoggerFactory.getLogger(JpaRepositoryAspect.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;
    private final SourceLocationResolver sourceLocationResolver;

    /**
     * 攔截 Spring Data JPA 的底層實現類 SimpleJpaRepository
     *
     * Spring Data JPA 使用 SimpleJpaRepository 作為所有 JpaRepository 的默認實現
     * ⭐ 同時攔截 QueryExecutorMethodInterceptor 來捕獲自定義查詢方法
     */
    @Around("execution(* org.springframework.data.jpa.repository.support.SimpleJpaRepository.*(..)) || " +
            "execution(* org.springframework.data.jpa.repository.query.AbstractJpaQuery.execute(..))")
    public Object recordRepository(ProceedingJoinPoint joinPoint) throws Throwable {
        // 檢查是否正在追蹤
        if (!sessionManager.isTracing()) {
            return joinPoint.proceed();
        }

        long startTime = System.currentTimeMillis();
        Object result = null;
        Exception error = null;

        try {
            result = joinPoint.proceed();
            return result;

        } catch (Exception e) {
            error = e;
            throw e;

        } finally {
            try {
                recordRepositoryCall(joinPoint, result, error, startTime);
            } catch (Exception e) {
                log.warn("Failed to record JPA Repository call", e);
            }
        }
    }

    /**
     * 記錄 Repository 方法調用事件
     */
    private void recordRepositoryCall(
            ProceedingJoinPoint joinPoint,
            Object result,
            Exception error,
            long startTime) {

        long duration = System.currentTimeMillis() - startTime;
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();

        String repositoryInterface = signature.getDeclaringType().getName();
        String methodName = signature.getName();
        Object[] args = joinPoint.getArgs();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("repository", repositoryInterface);
        data.put("method", methodName);
        data.put("durationMs", duration);

        Map<String, Object> details = new LinkedHashMap<>();

        // 參數
        if (args != null && args.length > 0) {
            details.put("arguments", dataSummarizer.summarize(args));
        }

        // 返回值
        if (result != null) {
            details.put("result", dataSummarizer.summarize(result));
        }

        // 錯誤信息
        if (error != null) {
            data.put("error", error.getClass().getSimpleName());
            details.put("errorMessage", error.getMessage());
        }

        // 添加調用者的源碼位置
        addCallerSourceLocation(details);

        boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();

        String summary = String.format("%s.%s() → %s (%dms)%s%s",
                getSimpleClassName(repositoryInterface),
                methodName,
                error != null ? "ERROR" : getResultSummary(result),
                duration,
                isSlow ? " [SLOW]" : "",
                error != null ? " [ERROR]" : ""
        );

        // 根據方法名判斷是查詢還是更新操作
        EventType eventType = determineEventType(methodName);

        StoryEvent event = StoryEvent.builder()
                .type(eventType)
                .title("JPA Repository")
                .summary(summary)
                .timestamp(Instant.ofEpochMilli(startTime))
                .durationMs(duration)
                .data(data)
                .details(details)
                .error(error != null)
                .build();

        sessionManager.addEvent(event);
    }

    /**
     * 添加調用者的源碼位置
     */
    private void addCallerSourceLocation(Map<String, Object> details) {
        try {
            StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();

            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();

                // 跳過 Story Trace 和 Spring 內部類
                if (className.startsWith("com.insight.storytrace") ||
                    className.startsWith("org.springframework") ||
                    className.startsWith("java.") ||
                    className.startsWith("jdk.") ||
                    className.startsWith("sun.") ||
                    className.contains("$$") ||
                    className.contains("$Proxy")) {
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

                // 找到業務方法
                String methodName = element.getMethodName();
                int lineNumber = element.getLineNumber();
                String sourceFile = className.replace('.', '/') + ".java";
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
                break;
            }

        } catch (Exception e) {
            log.debug("Failed to add caller source location", e);
        }
    }

    /**
     * 根據方法名判斷事件類型
     */
    private EventType determineEventType(String methodName) {
        String lowerMethodName = methodName.toLowerCase();

        // 更新操作
        if (lowerMethodName.startsWith("save") ||
            lowerMethodName.startsWith("insert") ||
            lowerMethodName.startsWith("update") ||
            lowerMethodName.startsWith("delete") ||
            lowerMethodName.startsWith("remove") ||
            lowerMethodName.contains("modify")) {
            return EventType.SQL_UPDATE;
        }

        // 查詢操作（預設）
        return EventType.SQL_QUERY;
    }

    /**
     * 獲取簡單類名（不包含包名）
     */
    private String getSimpleClassName(String fullClassName) {
        int lastDot = fullClassName.lastIndexOf('.');
        return lastDot >= 0 ? fullClassName.substring(lastDot + 1) : fullClassName;
    }

    /**
     * 獲取返回值摘要
     */
    private String getResultSummary(Object result) {
        if (result == null) {
            return "null";
        }

        if (result instanceof Iterable) {
            long count = 0;
            for (Object ignored : (Iterable<?>) result) {
                count++;
                if (count > 100) break; // 避免計數過大集合
            }
            return count + " records";
        }

        if (result instanceof java.util.Optional) {
            return ((java.util.Optional<?>) result).isPresent() ? "present" : "empty";
        }

        if (result instanceof Number || result instanceof Boolean) {
            return result.toString();
        }

        return result.getClass().getSimpleName();
    }
}
