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
 * JPA EntityManager 追蹤 Aspect
 *
 * 攔截 EntityManager 的查詢方法，捕獲所有 JPA 查詢（包括派生查詢）
 */
@Aspect
@RequiredArgsConstructor
public class JpaEntityManagerAspect {

    private static final Logger log = LoggerFactory.getLogger(JpaEntityManagerAspect.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;
    private final SourceLocationResolver sourceLocationResolver;

    /**
     * 攔截 Query.getResultList() - 查詢多個結果
     */
    @Around("execution(* jakarta.persistence.Query+.getResultList(..))")
    public Object aroundGetResultList(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordJpaOperation(joinPoint, "Query List", EventType.SQL_QUERY);
    }

    /**
     * 攔截 Query.getSingleResult() - 查詢單個結果
     */
    @Around("execution(* jakarta.persistence.Query+.getSingleResult(..))")
    public Object aroundGetSingleResult(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordJpaOperation(joinPoint, "Query Single", EventType.SQL_QUERY);
    }

    /**
     * 攔截 Query.executeUpdate() - 執行更新
     */
    @Around("execution(* jakarta.persistence.Query+.executeUpdate(..))")
    public Object aroundExecuteUpdate(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordJpaOperation(joinPoint, "Execute Update", EventType.SQL_UPDATE);
    }

    /**
     * 攔截 EntityManager.find() - 按 ID 查詢
     */
    @Around("execution(* jakarta.persistence.EntityManager+.find(..))")
    public Object aroundFind(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordJpaOperation(joinPoint, "Find by ID", EventType.SQL_QUERY);
    }

    /**
     * 攔截 EntityManager.persist() - 插入
     */
    @Around("execution(* jakarta.persistence.EntityManager+.persist(..))")
    public Object aroundPersist(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordJpaOperation(joinPoint, "Persist", EventType.SQL_UPDATE);
    }

    /**
     * 攔截 EntityManager.merge() - 更新
     */
    @Around("execution(* jakarta.persistence.EntityManager+.merge(..))")
    public Object aroundMerge(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordJpaOperation(joinPoint, "Merge", EventType.SQL_UPDATE);
    }

    /**
     * 攔截 EntityManager.remove() - 刪除
     */
    @Around("execution(* jakarta.persistence.EntityManager+.remove(..))")
    public Object aroundRemove(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordJpaOperation(joinPoint, "Remove", EventType.SQL_UPDATE);
    }

    /**
     * 記錄 JPA 操作
     */
    private Object recordJpaOperation(ProceedingJoinPoint joinPoint, String operationType, EventType eventType) throws Throwable {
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
                recordEvent(joinPoint, operationType, eventType, result, error, startTime);
            } catch (Exception e) {
                log.warn("Failed to record JPA operation", e);
            }
        }
    }

    /**
     * 記錄事件
     */
    private void recordEvent(
            ProceedingJoinPoint joinPoint,
            String operationType,
            EventType eventType,
            Object result,
            Exception error,
            long startTime) {

        long duration = System.currentTimeMillis() - startTime;
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Object[] args = joinPoint.getArgs();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("operation", operationType);
        data.put("durationMs", duration);

        Map<String, Object> details = new LinkedHashMap<>();

        // 提取查詢信息
        if (args != null && args.length > 0) {
            Object firstArg = args[0];

            // JPQL 或 Native SQL 字串
            if (firstArg instanceof String) {
                String query = (String) firstArg;
                details.put("query", dataSummarizer.summarize(query));
                data.put("queryType", operationType);
            }
            // Entity Class (for find/persist/merge/remove)
            else if (firstArg instanceof Class) {
                data.put("entityType", ((Class<?>) firstArg).getSimpleName());
            }
            // Entity Instance
            else if (firstArg != null && !isPrimitiveOrWrapper(firstArg)) {
                data.put("entityType", firstArg.getClass().getSimpleName());
                details.put("entity", dataSummarizer.summarize(firstArg));
            }

            // 其他參數
            if (args.length > 1) {
                Object[] otherArgs = new Object[args.length - 1];
                System.arraycopy(args, 1, otherArgs, 0, args.length - 1);
                details.put("parameters", dataSummarizer.summarize(otherArgs));
            }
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

        // 添加調用者的源碼位置和 Repository 識別
        addCallerSourceLocation(details);

        boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();

        String summary = String.format("%s (%dms)%s%s",
                operationType,
                duration,
                isSlow ? " [SLOW]" : "",
                error != null ? " [ERROR]" : ""
        );

        StoryEvent event = StoryEvent.builder()
                .type(eventType)
                .title("JPA " + (eventType == EventType.SQL_QUERY ? "Query" : "Update"))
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
     * 同時識別是否從 Repository 調用
     */
    private void addCallerSourceLocation(Map<String, Object> details) {
        try {
            StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();

            // 先嘗試找到 Repository 調用
            String repositoryName = findRepositoryInStackTrace(stackTrace);
            if (repositoryName != null) {
                details.put("repository", repositoryName);
            }

            // 遍歷 stack trace，找到第一個在 packageInclude 範圍內的方法
            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();

                // 跳過 Story Trace 和 Spring Data 內部類
                if (className.startsWith("com.insight.storytrace") ||
                    className.startsWith("org.springframework.data") ||
                    className.startsWith("org.springframework.aop") ||
                    className.startsWith("jakarta.persistence") ||
                    className.startsWith("org.hibernate") ||
                    className.startsWith("java.") ||
                    className.startsWith("jdk.") ||
                    className.startsWith("sun.")) {
                    continue;
                }

                // 跳過代理類
                if (className.contains("$$") || className.contains("$Proxy") || className.contains("EnhancerBy")) {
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
     * 從 stack trace 中找到 Repository 類名
     */
    private String findRepositoryInStackTrace(StackTraceElement[] stackTrace) {
        for (StackTraceElement element : stackTrace) {
            String className = element.getClassName();

            // 跳過內部類和代理類
            if (className.startsWith("org.springframework") ||
                className.startsWith("com.insight.storytrace") ||
                className.startsWith("jakarta.") ||
                className.startsWith("org.hibernate") ||
                className.startsWith("java.") ||
                className.contains("$$") ||
                className.contains("$Proxy")) {
                continue;
            }

            // 檢查是否是 Repository 接口（通常以 Repo 或 Repository 結尾）
            if (className.endsWith("Repo") || className.endsWith("Repository")) {
                return className;
            }
        }
        return null;
    }

    /**
     * 判斷是否為基本類型或包裝類
     */
    private boolean isPrimitiveOrWrapper(Object obj) {
        return obj instanceof Number ||
               obj instanceof Boolean ||
               obj instanceof Character ||
               obj instanceof String;
    }
}
