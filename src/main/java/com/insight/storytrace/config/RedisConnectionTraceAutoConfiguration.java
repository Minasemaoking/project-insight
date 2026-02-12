package com.insight.storytrace.config;

import com.insight.storytrace.core.EventType;
import com.insight.storytrace.core.StoryEvent;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Redis tracing via RedisConnectionFactory proxy.
 *
 * This avoids ThreadLocal loss on Lettuce event loop callbacks.
 */
@AutoConfiguration
@ConditionalOnClass(RedisConnectionFactory.class)
@ConditionalOnProperty(prefix = "story-trace", name = "enabled", havingValue = "true")
public class RedisConnectionTraceAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(RedisConnectionTraceAutoConfiguration.class);

    @Bean
    public BeanPostProcessor redisConnectionFactoryTracingBeanPostProcessor(
            TraceSessionManager sessionManager,
            DataSummarizer dataSummarizer,
            StoryTraceProperties properties,
            SourceLocationResolver sourceLocationResolver) {

        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (!(bean instanceof RedisConnectionFactory)) {
                    return bean;
                }
                if (Proxy.isProxyClass(bean.getClass())) {
                    return bean;
                }

                RedisConnectionFactory target = (RedisConnectionFactory) bean;
                Object proxied = createProxy(
                        target,
                        new RedisConnectionFactoryHandler(
                                target,
                                sessionManager,
                                dataSummarizer,
                                properties,
                                sourceLocationResolver
                        )
                );

                if (proxied != target) {
                    log.info("RedisConnectionFactory proxy enabled for bean: {} ({})",
                            beanName, target.getClass().getSimpleName());
                }

                return proxied;
            }
        };
    }

    private static Object createProxy(Object target, InvocationHandler handler) {
        Class<?>[] interfaces = getAllInterfaces(target.getClass());
        if (interfaces.length == 0) {
            return target;
        }
        return Proxy.newProxyInstance(target.getClass().getClassLoader(), interfaces, handler);
    }

    private static Class<?>[] getAllInterfaces(Class<?> type) {
        Set<Class<?>> interfaces = new LinkedHashSet<>();
        Class<?> current = type;
        while (current != null) {
            for (Class<?> i : current.getInterfaces()) {
                interfaces.add(i);
            }
            current = current.getSuperclass();
        }
        return interfaces.toArray(new Class<?>[0]);
    }

    private static final class RedisConnectionFactoryHandler implements InvocationHandler {

        private final RedisConnectionFactory target;
        private final TraceSessionManager sessionManager;
        private final DataSummarizer dataSummarizer;
        private final StoryTraceProperties properties;
        private final SourceLocationResolver sourceLocationResolver;

        private RedisConnectionFactoryHandler(
                RedisConnectionFactory target,
                TraceSessionManager sessionManager,
                DataSummarizer dataSummarizer,
                StoryTraceProperties properties,
                SourceLocationResolver sourceLocationResolver) {
            this.target = target;
            this.sessionManager = sessionManager;
            this.dataSummarizer = dataSummarizer;
            this.properties = properties;
            this.sourceLocationResolver = sourceLocationResolver;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return method.invoke(target, args);
            }

            Object result;
            try {
                result = method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getTargetException();
            }

            String name = method.getName();
            if (("getConnection".equals(name) || "getClusterConnection".equals(name) || "getSentinelConnection".equals(name))
                    && result != null) {
                return wrapRedisObject(result, sessionManager, dataSummarizer, properties, sourceLocationResolver);
            }

            return result;
        }
    }

    private static Object wrapRedisObject(
            Object target,
            TraceSessionManager sessionManager,
            DataSummarizer dataSummarizer,
            StoryTraceProperties properties,
            SourceLocationResolver sourceLocationResolver) {

        if (target == null || Proxy.isProxyClass(target.getClass())) {
            return target;
        }

        Class<?>[] allInterfaces = getAllInterfaces(target.getClass());
        List<Class<?>> redisInterfaces = new ArrayList<>();
        for (Class<?> i : allInterfaces) {
            String name = i.getName();
            if (name.startsWith("org.springframework.data.redis.connection")) {
                redisInterfaces.add(i);
            }
        }

        if (redisInterfaces.isEmpty()) {
            return target;
        }

        InvocationHandler handler = new RedisOperationHandler(
                target, sessionManager, dataSummarizer, properties, sourceLocationResolver
        );
        return Proxy.newProxyInstance(
                target.getClass().getClassLoader(),
                redisInterfaces.toArray(new Class<?>[0]),
                handler
        );
    }

    private static final class RedisOperationHandler implements InvocationHandler {

        private final Object target;
        private final TraceSessionManager sessionManager;
        private final DataSummarizer dataSummarizer;
        private final StoryTraceProperties properties;
        private final SourceLocationResolver sourceLocationResolver;

        private RedisOperationHandler(
                Object target,
                TraceSessionManager sessionManager,
                DataSummarizer dataSummarizer,
                StoryTraceProperties properties,
                SourceLocationResolver sourceLocationResolver) {
            this.target = target;
            this.sessionManager = sessionManager;
            this.dataSummarizer = dataSummarizer;
            this.properties = properties;
            this.sourceLocationResolver = sourceLocationResolver;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return method.invoke(target, args);
            }

            long start = System.currentTimeMillis();
            Object result = null;
            Throwable error = null;

            try {
                result = method.invoke(target, args);
                return wrapRedisObject(result, sessionManager, dataSummarizer, properties, sourceLocationResolver);
            } catch (InvocationTargetException e) {
                error = e.getTargetException();
                throw error;
            } finally {
                if (sessionManager.isTracing() && shouldRecord(method.getName())) {
                    long duration = System.currentTimeMillis() - start;
                    recordEvent(method.getName(), args, result, error, duration, start,
                            sessionManager, dataSummarizer, properties, sourceLocationResolver);
                }
            }
        }

        private boolean shouldRecord(String methodName) {
            return !("close".equals(methodName)
                    || "isClosed".equals(methodName)
                    || "getNativeConnection".equals(methodName)
                    || "openPipeline".equals(methodName)
                    || "closePipeline".equals(methodName)
                    || "isQueueing".equals(methodName)
                    || "isPipelined".equals(methodName));
        }
    }

    private static void recordEvent(
            String methodName,
            Object[] args,
            Object result,
            Throwable error,
            long duration,
            long startTime,
            TraceSessionManager sessionManager,
            DataSummarizer dataSummarizer,
            StoryTraceProperties properties,
            SourceLocationResolver sourceLocationResolver) {

        EventType eventType = isWrite(methodName) ? EventType.REDIS_UPDATE : EventType.REDIS_QUERY;

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("operation", methodName);
        data.put("durationMs", duration);

        Map<String, Object> details = new LinkedHashMap<>();

        Object keySummary = null;
        Object valueSummary = null;
        Object argsSummary = null;

        if (args != null && args.length > 0) {
            Object key = decodeRedisValue(args[0]);
            if (key != null) {
                keySummary = dataSummarizer.summarize(key);
            }

            if (args.length > 1) {
                Object value = decodeRedisValue(args[1]);
                if (value != null) {
                    valueSummary = dataSummarizer.summarize(value);
                }
            }

            argsSummary = summarizeArgs(args, dataSummarizer);
        }

        Object responseSummary = null;
        if (error != null) {
            data.put("error", error.getClass().getSimpleName());
            details.put("errorMessage", error.getMessage());
        } else if (result != null && !Proxy.isProxyClass(result.getClass())) {
            Object decoded = decodeRedisValue(result);
            responseSummary = dataSummarizer.summarize(decoded);
        }

        // Keep key/value/response at top for easier scan in UI
        if (keySummary != null) {
            details.put("key", keySummary);
        }
        if (valueSummary != null) {
            details.put("value", valueSummary);
        }
        if (responseSummary != null) {
            details.put("response", responseSummary);
        }
        if (argsSummary != null) {
            details.put("args", argsSummary);
        }

        addCallerSourceLocation(details, properties, sourceLocationResolver);

        boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();
        String summary = String.format("%s (%dms)%s%s",
                methodName,
                duration,
                isSlow ? " [SLOW]" : "",
                error != null ? " [ERROR]" : "");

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
    }

    private static Object summarizeArgs(Object[] args, DataSummarizer dataSummarizer) {
        List<Object> decoded = new ArrayList<>();
        for (Object arg : args) {
            decoded.add(decodeRedisValue(arg));
        }
        return dataSummarizer.summarize(decoded);
    }

    private static Object decodeRedisValue(Object value) {
        if (value == null) {
            return null;
        }

        if (value instanceof byte[] bytes) {
            return decodeBytes(bytes);
        }

        if (value instanceof ByteBuffer byteBuffer) {
            ByteBuffer duplicate = byteBuffer.duplicate();
            byte[] bytes = new byte[duplicate.remaining()];
            duplicate.get(bytes);
            return decodeBytes(bytes);
        }

        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> decoded = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                decoded.put(decodeRedisValue(entry.getKey()), decodeRedisValue(entry.getValue()));
            }
            return decoded;
        }

        if (value instanceof Iterable<?> iterable) {
            List<Object> decoded = new ArrayList<>();
            for (Object item : iterable) {
                decoded.add(decodeRedisValue(item));
            }
            return decoded;
        }

        if (value.getClass().isArray()) {
            int len = java.lang.reflect.Array.getLength(value);
            List<Object> decoded = new ArrayList<>(len);
            for (int i = 0; i < len; i++) {
                decoded.add(decodeRedisValue(java.lang.reflect.Array.get(value, i)));
            }
            return decoded;
        }

        return value;
    }

    private static String decodeBytes(byte[] bytes) {
        if (bytes.length == 0) {
            return "";
        }

        String utf8 = new String(bytes, StandardCharsets.UTF_8);
        if (isMostlyPrintable(utf8)) {
            return utf8;
        }

        return "base64:" + Base64.getEncoder().encodeToString(bytes);
    }

    private static boolean isMostlyPrintable(String text) {
        if (text == null || text.isEmpty()) {
            return true;
        }

        int printable = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isISOControl(c) || Character.isWhitespace(c)) {
                printable++;
            }
        }
        return printable >= (int) (text.length() * 0.9);
    }

    private static boolean isWrite(String methodName) {
        String n = methodName.toLowerCase();
        return n.startsWith("set")
                || n.startsWith("add")
                || n.startsWith("put")
                || n.startsWith("del")
                || n.startsWith("rem")
                || n.contains("incr")
                || n.contains("decr")
                || n.contains("expire");
    }

    private static void addCallerSourceLocation(
            Map<String, Object> details,
            StoryTraceProperties properties,
            SourceLocationResolver sourceLocationResolver) {

        try {
            StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();
            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();
                if (className.startsWith("com.insight.storytrace")
                        || className.startsWith("org.springframework.data.redis")
                        || className.startsWith("org.springframework.aop")
                        || className.startsWith("java.")
                        || className.startsWith("jdk.")
                        || className.startsWith("sun.")
                        || className.contains("$$")
                        || className.contains("$Proxy")) {
                    continue;
                }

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

                Map<String, Object> sourceLocation = new LinkedHashMap<>();
                sourceLocation.put("className", className);
                sourceLocation.put("methodName", element.getMethodName());
                sourceLocation.put("sourceFile", className.replace('.', '/') + ".java");

                String sourceFilePath = sourceLocationResolver.getSourceFilePath(className);
                if (sourceFilePath != null) {
                    sourceLocation.put("sourceFilePath", sourceFilePath);
                }
                if (element.getLineNumber() > 0) {
                    sourceLocation.put("lineNumber", element.getLineNumber());
                }

                details.put("sourceLocation", sourceLocation);
                break;
            }
        } catch (Exception ignored) {
            // diagnostics only
        }
    }
}
