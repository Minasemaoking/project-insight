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
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * RedisTemplate AOP 攔截器
 * 攔截 RedisTemplate 的所有操作
 */
@Aspect
@Component
@ConditionalOnClass(RedisTemplate.class)
@RequiredArgsConstructor
public class RedisTemplateAspect {

    private static final Logger log = LoggerFactory.getLogger(RedisTemplateAspect.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;
    private final SourceLocationResolver sourceLocationResolver;

    /**
     * 攔截 RedisTemplate 的 execute 方法（底層方法，所有操作都會調用）
     */
    @Around("execution(* org.springframework.data.redis.core.RedisTemplate+.execute*(..))")
    public Object aroundExecute(ProceedingJoinPoint joinPoint) throws Throwable {
        log.info("🟢 [AOP] RedisTemplate method intercepted: {}", joinPoint.getSignature());
        return recordRedisOperation(joinPoint);
    }

    private Object recordRedisOperation(ProceedingJoinPoint joinPoint) throws Throwable {
        log.info("🟢 [AOP] Recording Redis operation, isTracing: {}", sessionManager.isTracing());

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
            result = joinPoint.proceed();
            return result;
        } catch (Throwable e) {
            error = e;
            throw e;
        } finally {
            long duration = System.currentTimeMillis() - startTime;
            recordEvent(methodName, args, result, error, duration, startTime);
        }
    }

    private void recordEvent(String methodName, Object[] args, Object result,
                            Throwable error, long duration, long startTime) {
        try {
            EventType eventType = isWriteOperation(methodName) ? EventType.REDIS_UPDATE : EventType.REDIS_QUERY;

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("operation", methodName);
            data.put("durationMs", duration);

            Map<String, Object> details = new LinkedHashMap<>();

            // 提取 key
            if (args != null && args.length > 0) {
                Object key = args[0];
                if (key != null) {
                    details.put("key", dataSummarizer.summarize(key.toString()));
                }
                
                // 提取 value（對於 set 操作）
                if (args.length > 1 && args[1] != null) {
                    details.put("value", dataSummarizer.summarize(args[1]));
                }
            }

            // 處理結果
            if (error != null) {
                data.put("error", error.getClass().getSimpleName());
                details.put("errorMessage", error.getMessage());
            } else if (result != null) {
                details.put("result", dataSummarizer.summarize(result));
            }

            // 添加源碼位置
            addCallerSourceLocation(details);

            boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();

            String summary = String.format("%s (%dms)%s%s",
                    methodName,
                    duration,
                    isSlow ? " [SLOW]" : "",
                    error != null ? " [ERROR]" : ""
            );

            StoryEvent event = StoryEvent.builder()
                    .type(eventType)
                    .title(eventType == EventType.REDIS_QUERY ? "Redis Query" : "Redis Update")
                    .summary(summary)
                    .timestamp(Instant.ofEpochMilli(startTime))
                    .durationMs(duration)
                    .data(data)
                    .details(details)
                    .error(error != null)
                    .build();

            sessionManager.addEvent(event);

            log.info("✅ Recorded Redis {} operation: {}", eventType, methodName);

        } catch (Exception e) {
            log.warn("Failed to record Redis event", e);
        }
    }

    private boolean isWriteOperation(String methodName) {
        return methodName.startsWith("set") || 
               methodName.startsWith("put") || 
               methodName.equals("delete") ||
               methodName.contains("incr") || 
               methodName.contains("decr");
    }

    private void addCallerSourceLocation(Map<String, Object> details) {
        try {
            StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();

            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();

                // 跳過 Story Trace 和 Spring/Redis 內部類
                if (className.startsWith("com.insight.storytrace") ||
                    className.startsWith("org.springframework.data.redis") ||
                    className.startsWith("org.springframework.aop") ||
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
}
