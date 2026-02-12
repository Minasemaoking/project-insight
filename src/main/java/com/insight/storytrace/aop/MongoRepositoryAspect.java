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
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MongoDB Repository 追蹤 Aspect
 *
 * 自動追蹤所有 Spring Data MongoDB Repository 的方法調用
 * 攔截 SimpleMongoRepository（Spring Data MongoDB 的默認實現類）
 */
@Aspect
@RequiredArgsConstructor
public class MongoRepositoryAspect {

    private static final Logger log = LoggerFactory.getLogger(MongoRepositoryAspect.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;
    private final SourceLocationResolver sourceLocationResolver;

    /**
     * 攔截 Spring Data MongoDB 的底層實現類 SimpleMongoRepository
     *
     * Spring Data MongoDB 使用 SimpleMongoRepository 作為所有 MongoRepository 的默認實現
     * 攔截這個類的方法可以捕獲所有 MongoDB Repository 調用
     */
    @Around("execution(* org.springframework.data.repository.Repository+.*(..))")
    public Object recordRepository(ProceedingJoinPoint joinPoint) throws Throwable {
        // 檢查是否正在追蹤
        if (!sessionManager.isTracing()) {
            return joinPoint.proceed();
        }

        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        if (!MongoRepository.class.isAssignableFrom(signature.getMethod().getDeclaringClass())) {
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
                log.warn("Failed to record MongoDB Repository call", e);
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

        String methodName = signature.getName();
        Object[] args = joinPoint.getArgs();

        // 從 stack trace 中找到實際的 Repository 接口和方法
        RepositoryInfo repoInfo = findActualRepository();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("repository", repoInfo != null ? repoInfo.repositoryInterface : "MongoRepository");
        data.put("method", repoInfo != null ? repoInfo.methodName : methodName);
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

        // 根據方法名判斷事件類型
        EventType eventType = determineEventType(repoInfo != null ? repoInfo.methodName : methodName);

        String summary = String.format("%s.%s() → %s (%dms)%s%s",
                getSimpleClassName(data.get("repository").toString()),
                data.get("method"),
                error != null ? "ERROR" : getResultSummary(result),
                duration,
                isSlow ? " [SLOW]" : "",
                error != null ? " [ERROR]" : ""
        );

        StoryEvent event = StoryEvent.builder()
                .type(eventType)
                .title("MongoDB Repository")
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
     * 從 stack trace 中找到實際調用的 Repository 接口和方法
     */
    private static class RepositoryInfo {
        String repositoryInterface;
        String methodName;
    }

    private RepositoryInfo findActualRepository() {
        try {
            StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();

            for (int i = 0; i < stackTrace.length; i++) {
                StackTraceElement element = stackTrace[i];
                String className = element.getClassName();

                // 跳過 Story Trace 和 Spring Data 內部類
                if (className.startsWith("com.insight.storytrace") ||
                    className.startsWith("org.springframework.data") ||
                    className.startsWith("org.springframework.aop") ||
                    className.startsWith("java.") ||
                    className.startsWith("jdk.") ||
                    className.startsWith("sun.")) {
                    continue;
                }

                // 找到調用 Repository 的位置
                // 檢查下一個 stack frame 是否是 Repository 接口調用
                if (i + 1 < stackTrace.length) {
                    String nextClassName = stackTrace[i + 1].getClassName();

                    // 如果下一個是 Spring Data 的代理，當前這個就是實際的 Repository 接口
                    if (nextClassName.contains("$Proxy") ||
                        nextClassName.startsWith("com.sun.proxy") ||
                        nextClassName.contains("EnhancerBy")) {

                        RepositoryInfo info = new RepositoryInfo();
                        info.repositoryInterface = className;
                        info.methodName = element.getMethodName();
                        return info;
                    }
                }
            }

        } catch (Exception e) {
            log.debug("Failed to find actual repository", e);
        }
        return null;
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
            return EventType.MONGO_UPDATE;
        }

        // 查詢操作（預設）
        return EventType.MONGO_QUERY;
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
