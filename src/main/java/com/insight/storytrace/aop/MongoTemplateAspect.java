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
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MongoTemplate AOP 攔截器
 * 攔截 MongoTemplate 的查詢和更新操作
 */
@Aspect
@Component
@ConditionalOnClass(MongoTemplate.class)
@RequiredArgsConstructor
public class MongoTemplateAspect {

    private static final Logger log = LoggerFactory.getLogger(MongoTemplateAspect.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;
    private final SourceLocationResolver sourceLocationResolver;

    /**
     * 攔截 find* 方法（查詢）
     *
     * ⭐ 使用 within() 攔截 MongoTemplate 類內的所有方法調用
     * 同時使用 execution() 匹配方法簽名，覆蓋接口代理和具體類代理
     */
    @Around("(execution(* org.springframework.data.mongodb.core.MongoOperations+.find*(..)) || " +
            "execution(* org.springframework.data.mongodb.core.MongoOperations+.exists(..)) || " +
            "execution(* org.springframework.data.mongodb.core.MongoOperations+.count(..)))")
    public Object aroundQuery(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordMongoOperation(joinPoint, EventType.MONGO_QUERY, false);
    }

    /**
     * 攔截 insert/save 方法
     */
    @Around("(execution(* org.springframework.data.mongodb.core.MongoOperations+.insert*(..)) || " +
            "execution(* org.springframework.data.mongodb.core.MongoOperations+.save(..)))")
    public Object aroundInsert(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordMongoOperation(joinPoint, EventType.MONGO_UPDATE, true);
    }

    /**
     * 攔截 update* 方法
     */
    @Around("(execution(* org.springframework.data.mongodb.core.MongoOperations+.update*(..)) || " +
            "execution(* org.springframework.data.mongodb.core.MongoOperations+.upsert(..)))")
    public Object aroundUpdate(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordMongoOperation(joinPoint, EventType.MONGO_UPDATE, true);
    }

    /**
     * 攔截 remove/delete 方法
     */
    @Around("(execution(* org.springframework.data.mongodb.core.MongoOperations+.remove(..)) || " +
            "execution(* org.springframework.data.mongodb.core.MongoOperations+.delete(..)))")
    public Object aroundDelete(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordMongoOperation(joinPoint, EventType.MONGO_UPDATE, true);
    }

    /**
     * 攔截 aggregate 方法
     */
    @Around("execution(* org.springframework.data.mongodb.core.MongoOperations+.aggregate(..))")
    public Object aroundAggregate(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordMongoOperation(joinPoint, EventType.MONGO_QUERY, false);
    }

    /**
     * 記錄 Mongo 操作
     */
    private Object recordMongoOperation(ProceedingJoinPoint joinPoint, EventType eventType,
                                       boolean isWrite) throws Throwable {
        // 檢查是否正在追蹤
        if (!sessionManager.isTracing()) {
            return joinPoint.proceed();
        }

        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        String methodName = signature.getName();
        Object[] args = joinPoint.getArgs();

        long startTime = System.currentTimeMillis();
        Object result = null;
        Throwable error = null;

        try {
            // 執行操作
            result = joinPoint.proceed();
            return result;

        } catch (Throwable e) {
            error = e;
            throw e;

        } finally {
            long duration = System.currentTimeMillis() - startTime;

            // 記錄事件
            recordEvent(methodName, args, result, error, duration, eventType, isWrite, startTime);
        }
    }

    /**
     * 記錄事件
     */
    private void recordEvent(String methodName, Object[] args, Object result,
                            Throwable error, long duration, EventType eventType,
                            boolean isWrite, long startTime) {
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("operation", methodName);
            data.put("durationMs", duration);

            Map<String, Object> details = new LinkedHashMap<>();

            // 提取 collection 名稱
            String collectionName = extractCollectionName(args);
            if (collectionName != null) {
                data.put("collection", collectionName);
            }

            // 提取查詢條件
            Query query = extractQuery(args);
            if (query != null) {
                try {
                    details.put("query", dataSummarizer.summarize(query.getQueryObject().toJson()));
                } catch (Exception e) {
                    // 如果 toJson() 失敗，使用 toString() 作為備選
                    log.debug("Failed to convert query to JSON, using toString()", e);
                    details.put("query", dataSummarizer.summarize(query.getQueryObject().toString()));
                }
                if (query.getLimit() > 0) {
                    details.put("limit", query.getLimit());
                }
                if (query.getSkip() > 0) {
                    details.put("skip", query.getSkip());
                }
            }

            // 提取更新內容
            Update update = extractUpdate(args);
            if (update != null) {
                try {
                    details.put("update", dataSummarizer.summarize(update.getUpdateObject().toJson()));
                } catch (Exception e) {
                    // 如果 toJson() 失敗（例如包含 java.time.Instant 等不支援的類型）
                    // 則使用 toString() 作為備選
                    log.debug("Failed to convert update to JSON, using toString()", e);
                    details.put("update", dataSummarizer.summarize(update.getUpdateObject().toString()));
                }
            }

            // 提取插入/保存的文檔
            if (methodName.startsWith("insert") || methodName.equals("save")) {
                for (Object arg : args) {
                    if (arg != null && !isPrimitiveOrWrapper(arg) &&
                        !(arg instanceof Query) && !(arg instanceof Update) &&
                        !(arg instanceof String)) {
                        details.put("document", dataSummarizer.summarize(arg));
                        break;
                    }
                }
            }

            // 處理結果
            if (error != null) {
                data.put("error", error.getClass().getSimpleName());
                details.put("errorMessage", error.getMessage());
            } else {
                processResult(result, data, details, methodName);
            }

            // ⭐ 添加源碼位置（調用 MongoDB 的業務方法）
            addCallerSourceLocation(details);

            boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();

            String summary = methodName + " on " + (collectionName != null ? collectionName : "?") +
                           " (" + duration + "ms)" +
                           (isSlow ? " [SLOW]" : "") +
                           (error != null ? " [ERROR]" : "");

            StoryEvent event = StoryEvent.builder()
                .type(eventType)
                .title(isWrite ? "MongoDB Update" : "MongoDB Query")
                .summary(summary)
                .timestamp(java.time.Instant.ofEpochMilli(startTime))  // ⭐ 使用 MongoDB 操作開始時間
                .durationMs(duration)
                .data(data)
                .details(details)
                .error(error != null)
                .build();

            sessionManager.addEvent(event);

        } catch (Exception e) {
            log.warn("Failed to record MongoDB event", e);
        }
    }

    /**
     * 提取 collection 名稱
     */
    private String extractCollectionName(Object[] args) {
        // 通常是第一個或第二個參數
        for (Object arg : args) {
            if (arg instanceof String) {
                return (String) arg;
            } else if (arg instanceof Class) {
                // 從 entity class 提取（簡化版）
                return ((Class<?>) arg).getSimpleName().toLowerCase();
            }
        }
        return null;
    }

    /**
     * 提取 Query 對象
     */
    private Query extractQuery(Object[] args) {
        for (Object arg : args) {
            if (arg instanceof Query) {
                return (Query) arg;
            }
        }
        return null;
    }

    /**
     * 提取 Update 對象
     */
    private Update extractUpdate(Object[] args) {
        for (Object arg : args) {
            if (arg instanceof Update) {
                return (Update) arg;
            }
        }
        return null;
    }

    /**
     * 處理結果
     */
    private void processResult(Object result, Map<String, Object> data,
                              Map<String, Object> details, String methodName) {
        if (result == null) {
            return;
        }

        if (result instanceof List) {
            List<?> list = (List<?>) result;
            data.put("resultCount", list.size());

            // 採樣前幾筆
            if (!list.isEmpty()) {
                int sampleSize = Math.min(3, list.size());
                List<Object> samples = new ArrayList<>(list.subList(0, sampleSize));
                details.put("sampleResults", dataSummarizer.summarize(samples));
            }

        } else if (result instanceof Long) {
            data.put("count", result);

        } else if (result instanceof Boolean) {
            data.put("exists", result);

        } else if (methodName.startsWith("update") || methodName.startsWith("delete") ||
                   methodName.startsWith("remove")) {
            // UpdateResult, DeleteResult 等
            data.put("result", result.toString());

        } else {
            // 單一文檔結果
            details.put("result", dataSummarizer.summarize(result));
        }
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

    /**
     * 從 stack trace 中找到 Repository 類名（如果調用來自 Repository）
     */
    private String findRepositoryInStackTrace(StackTraceElement[] stackTrace) {
        for (StackTraceElement element : stackTrace) {
            String className = element.getClassName();

            // 跳過內部類和代理類
            if (className.startsWith("org.springframework") ||
                className.startsWith("com.insight.storytrace") ||
                className.startsWith("java.") ||
                className.startsWith("com.mongodb") ||
                className.contains("$$") ||
                className.contains("$Proxy")) {
                continue;
            }

            // 檢查是否是 Repository 接口（通常以 Dao 或 Repository 結尾）
            if (className.endsWith("Dao") || className.endsWith("Repository")) {
                return className;
            }
        }
        return null;
    }

    /**
     * 添加調用者的源碼位置
     * 分析 stack trace 找到第一個業務方法（在 packageInclude 範圍內）
     * 同時識別是否從 Repository 調用
     */
    private void addCallerSourceLocation(Map<String, Object> details) {
        try {
            StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();

            // 先嘗試找到 Repository 調用（如果有的話）
            String repositoryName = findRepositoryInStackTrace(stackTrace);
            if (repositoryName != null) {
                details.put("repository", repositoryName);
            }

            // 遍歷 stack trace，找到第一個在 packageInclude 範圍內的方法
            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();

                // 跳過 Story Trace 自己的類
                if (className.startsWith("com.insight.storytrace")) {
                    continue;
                }

                // 跳過 Spring Data 和 MongoDB 內部類
                if (className.startsWith("org.springframework.data") ||
                    className.startsWith("org.springframework.aop") ||
                    className.startsWith("com.mongodb") ||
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

                // 找到了業務方法，提取源碼位置
                String methodName = element.getMethodName();
                String sourceFile = className.replace('.', '/') + ".java";

                // ⭐ 使用 stack trace element 的實際行號，而不是方法定義行號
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

                log.debug("Found caller source location: {}.{} at line {}",
                         className, methodName, lineNumber);
                break;
            }

        } catch (Exception e) {
            log.debug("Failed to add caller source location", e);
        }
    }
}
