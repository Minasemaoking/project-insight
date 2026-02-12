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
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 章節邊界 AOP 攔截器
 * 攔截 Controller 和 Service 的 public 方法，記錄章節事件
 */
@Aspect
@Component
@RequiredArgsConstructor
public class ChapterAspect {

    private static final Logger log = LoggerFactory.getLogger(ChapterAspect.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;
    private final SourceLocationResolver sourceLocationResolver;

    /**
     * 攔截 @RestController 的 public 方法
     */
    @Around("@within(org.springframework.web.bind.annotation.RestController) && " +
            "execution(public * *(..))")
    public Object aroundController(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordChapter(joinPoint, "Controller");
    }

    /**
     * 攔截 @Service 的 public 方法
     */
    @Around("@within(org.springframework.stereotype.Service) && " +
            "execution(public * *(..))")
    public Object aroundService(ProceedingJoinPoint joinPoint) throws Throwable {
        return recordChapter(joinPoint, "Service");
    }

    /**
     * 記錄章節
     */
    private Object recordChapter(ProceedingJoinPoint joinPoint, String layer) throws Throwable {
        // 檢查是否正在追蹤
        if (!sessionManager.isTracing()) {
            return joinPoint.proceed();
        }

        // 檢查包路徑過濾
        String className = joinPoint.getTarget().getClass().getName();
        if (!isIncludedPackage(className)) {
            return joinPoint.proceed();
        }

        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        String methodName = method.getName();
        String fullMethodName = className + "." + methodName;

        // 進入章節
        sessionManager.enterChapter();

        long startTime = System.currentTimeMillis();
        Object result = null;
        Throwable error = null;

        try {
            // 記錄進入事件
            recordEnter(joinPoint, layer, fullMethodName);

            // 執行方法
            result = joinPoint.proceed();

            return result;

        } catch (Throwable e) {
            error = e;
            throw e;

        } finally {
            long duration = System.currentTimeMillis() - startTime;

            // 記錄離開事件
            recordExit(fullMethodName, layer, joinPoint.getArgs(), result, error, duration);

            // 離開章節
            sessionManager.exitChapter();
        }
    }

    /**
     * 記錄進入事件
     */
    private void recordEnter(ProceedingJoinPoint joinPoint, String layer, String fullMethodName) {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        String[] paramNames = signature.getParameterNames();
        Object[] args = joinPoint.getArgs();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("layer", layer);
        data.put("method", fullMethodName);

        Map<String, Object> details = new LinkedHashMap<>();
        if (paramNames != null && args != null && args.length > 0) {
            Map<String, Object> params = new LinkedHashMap<>();
            for (int i = 0; i < Math.min(paramNames.length, args.length); i++) {
                params.put(paramNames[i], dataSummarizer.summarize(args[i]));
            }
            details.put("parameters", params);
        }

        // ⭐ 添加源码位置信息（用于 IDE 跳转）
        addSourceLocation(joinPoint, signature, details);

        StoryEvent event = StoryEvent.builder()
            .type(EventType.CHAPTER)
            .title(layer + " - " + signature.getMethod().getName())
            .summary("Enter " + fullMethodName)
            .data(data)
            .details(details)
            .build();

        sessionManager.addEvent(event);
    }

    /**
     * 添加源码位置信息
     */
    private void addSourceLocation(ProceedingJoinPoint joinPoint, MethodSignature signature, Map<String, Object> details) {
        try {
            Class<?> declaringType = signature.getDeclaringType();
            String className = declaringType.getName();
            String methodName = signature.getMethod().getName();

            // 获取源文件路径（相对于 src/main/java）
            String sourceFile = className.replace('.', '/') + ".java";

            // 使用 SourceLocationResolver 从源文件中解析行号
            Integer lineNumber = sourceLocationResolver.getMethodLineNumber(className, methodName);

            // 获取完整的源文件绝对路径（用于 IDE 跳转）
            String sourceFilePath = sourceLocationResolver.getSourceFilePath(className);

            Map<String, Object> sourceLocation = new LinkedHashMap<>();
            sourceLocation.put("className", className);
            sourceLocation.put("methodName", methodName);
            sourceLocation.put("sourceFile", sourceFile);
            if (sourceFilePath != null) {
                sourceLocation.put("sourceFilePath", sourceFilePath);
            }
            if (lineNumber != null && lineNumber > 0) {
                sourceLocation.put("lineNumber", lineNumber);
            }

            details.put("sourceLocation", sourceLocation);

        } catch (Exception e) {
            // 忽略错误，不影响主要功能
            log.debug("Failed to get source location", e);
        }
    }

    /**
     * 記錄離開事件
     */
    private void recordExit(String fullMethodName, String layer, Object[] args,
                           Object result, Throwable error, long duration) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("layer", layer);
        data.put("method", fullMethodName);
        data.put("durationMs", duration);

        Map<String, Object> details = new LinkedHashMap<>();

        if (error != null) {
            data.put("error", error.getClass().getSimpleName());
            details.put("errorMessage", error.getMessage());
            details.put("stackTrace", Arrays.toString(Arrays.copyOf(error.getStackTrace(), 5)));
        } else if (result != null) {
            details.put("returnValue", dataSummarizer.summarize(result));
        }

        boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();

        StoryEvent event = StoryEvent.builder()
            .type(EventType.CHAPTER)
            .title(layer + " - Exit")
            .summary("Exit " + fullMethodName + " (" + duration + "ms)" +
                     (isSlow ? " [SLOW]" : "") +
                     (error != null ? " [ERROR]" : ""))
            .durationMs(duration)
            .data(data)
            .details(details)
            .error(error != null)
            .build();

        sessionManager.addEvent(event);
    }

    /**
     * 檢查是否在包含的包路徑中
     */
    private boolean isIncludedPackage(String className) {
        if (properties.getPackageInclude().isEmpty()) {
            return true;
        }

        for (String packagePrefix : properties.getPackageInclude()) {
            if (className.startsWith(packagePrefix)) {
                return true;
            }
        }

        return false;
    }
}
