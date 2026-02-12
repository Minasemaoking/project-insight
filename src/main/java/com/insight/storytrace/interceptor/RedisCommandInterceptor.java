package com.insight.storytrace.interceptor;

import com.insight.storytrace.config.StoryTraceProperties;
import com.insight.storytrace.core.EventType;
import com.insight.storytrace.core.StoryEvent;
import com.insight.storytrace.core.TraceSession;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import io.lettuce.core.event.command.CommandFailedEvent;
import io.lettuce.core.event.command.CommandListener;
import io.lettuce.core.event.command.CommandStartedEvent;
import io.lettuce.core.event.command.CommandSucceededEvent;
import io.lettuce.core.protocol.RedisCommand;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Redis command interceptor for Story Trace.
 */
@RequiredArgsConstructor
public class RedisCommandInterceptor implements CommandListener {

    private static final Logger log = LoggerFactory.getLogger(RedisCommandInterceptor.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;
    private final SourceLocationResolver sourceLocationResolver;

    private final Map<Integer, Long> commandStartTimes = new ConcurrentHashMap<>();
    private final Map<Integer, StackTraceElement[]> commandStackTraces = new ConcurrentHashMap<>();
    private final Map<Integer, TraceSession> commandSessions = new ConcurrentHashMap<>();

    @Override
    public void commandStarted(CommandStartedEvent event) {
        try {
            RedisCommand<?, ?, ?> command = event.getCommand();
            int commandKey = System.identityHashCode(command);

            TraceSession session = sessionManager.getCurrentSession();
            if (session == null) {
                log.info("Redis command started but no trace session: {} cmdId={}", command.getType(), commandKey);
                return;
            }

            log.info("Redis command started: {} cmdId={} traceId={}",
                    command.getType(), commandKey, session.getTraceId());

            commandStartTimes.put(commandKey, System.currentTimeMillis());
            commandStackTraces.put(commandKey, Thread.currentThread().getStackTrace());
            commandSessions.put(commandKey, session);
        } catch (Exception e) {
            log.debug("Failed to handle Redis commandStarted", e);
        }
    }

    @Override
    public void commandSucceeded(CommandSucceededEvent event) {
        try {
            RedisCommand<?, ?, ?> command = event.getCommand();
            int commandKey = System.identityHashCode(command);

            Long startTime = commandStartTimes.remove(commandKey);
            StackTraceElement[] stackTrace = commandStackTraces.remove(commandKey);
            TraceSession session = commandSessions.remove(commandKey);

            if (startTime == null) {
                log.info("Redis command succeeded without start record: {} cmdId={}", command.getType(), commandKey);
                return;
            }

            if (session == null) {
                session = sessionManager.getCurrentSession();
                if (session != null) {
                    log.info("Redis command recovered session from ThreadLocal: {} cmdId={} traceId={}",
                            command.getType(), commandKey, session.getTraceId());
                } else {
                    log.info("Redis command succeeded but no trace session: {} cmdId={}", command.getType(), commandKey);
                    return;
                }
            }

            long duration = System.currentTimeMillis() - startTime;
            log.info("Redis command succeeded: {} ({}ms) cmdId={} traceId={}",
                    command.getType(), duration, commandKey, session.getTraceId());

            recordRedisCommand(session, command, null, duration, startTime, stackTrace);
        } catch (Exception e) {
            log.debug("Failed to handle Redis commandSucceeded", e);
        }
    }

    @Override
    public void commandFailed(CommandFailedEvent event) {
        try {
            RedisCommand<?, ?, ?> command = event.getCommand();
            int commandKey = System.identityHashCode(command);

            Long startTime = commandStartTimes.remove(commandKey);
            StackTraceElement[] stackTrace = commandStackTraces.remove(commandKey);
            TraceSession session = commandSessions.remove(commandKey);

            if (startTime == null) {
                log.info("Redis command failed without start record: {} cmdId={}", command.getType(), commandKey);
                return;
            }

            if (session == null) {
                session = sessionManager.getCurrentSession();
                if (session != null) {
                    log.info("Redis failed command recovered session from ThreadLocal: {} cmdId={} traceId={}",
                            command.getType(), commandKey, session.getTraceId());
                } else {
                    log.info("Redis command failed but no trace session: {} cmdId={}", command.getType(), commandKey);
                    return;
                }
            }

            long duration = System.currentTimeMillis() - startTime;
            log.info("Redis command failed: {} ({}ms) cmdId={} traceId={}",
                    command.getType(), duration, commandKey, session.getTraceId());

            recordRedisCommand(session, command, event.getCause(), duration, startTime, stackTrace);
        } catch (Exception e) {
            log.debug("Failed to handle Redis commandFailed", e);
        }
    }

    private void recordRedisCommand(
            TraceSession session,
            RedisCommand<?, ?, ?> command,
            Throwable error,
            long duration,
            long startTime,
            StackTraceElement[] stackTrace) {

        try {
            String commandType = extractCommandType(command);
            EventType eventType = determineEventType(commandType);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("command", commandType);
            data.put("durationMs", duration);

            Map<String, Object> details = new LinkedHashMap<>();

            String args = extractCommandArgs(command);
            if (args != null && !args.isEmpty()) {
                details.put("args", dataSummarizer.summarize(args));
            }

            if (error == null && command.getOutput() != null) {
                String output = extractCommandOutput(command);
                if (output != null && !output.isEmpty()) {
                    details.put("response", dataSummarizer.summarize(output));
                }
            }

            if (error != null) {
                data.put("error", error.getClass().getSimpleName());
                details.put("errorMessage", error.getMessage());
            }

            if (stackTrace != null) {
                addCallerSourceLocation(details, stackTrace);
            }

            boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();
            String summary = String.format("%s (%dms)%s%s",
                    commandType,
                    duration,
                    isSlow ? " [SLOW]" : "",
                    error != null ? " [ERROR]" : "");

            StoryEvent event = StoryEvent.builder()
                    .type(eventType)
                    .title("Redis " + (eventType == EventType.REDIS_QUERY ? "Query" : "Update"))
                    .summary(summary)
                    .timestamp(Instant.ofEpochMilli(startTime))
                    .durationMs(duration)
                    .data(data)
                    .details(details)
                    .error(error != null)
                    .build();

            session.addEvent(event);
        } catch (Exception e) {
            log.warn("Failed to record Redis command event", e);
        }
    }

    private String extractCommandType(RedisCommand<?, ?, ?> command) {
        try {
            return command.getType().name();
        } catch (Exception e) {
            return "UNKNOWN";
        }
    }

    private String extractCommandArgs(RedisCommand<?, ?, ?> command) {
        try {
            return command.getArgs() == null ? null : command.getArgs().toString();
        } catch (Exception e) {
            return null;
        }
    }

    private String extractCommandOutput(RedisCommand<?, ?, ?> command) {
        try {
            if (command.getOutput() == null) {
                return null;
            }
            Object value = command.getOutput().get();
            return value == null ? null : value.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private EventType determineEventType(String commandType) {
        if (commandType == null) {
            return EventType.REDIS_QUERY;
        }

        String upperCommand = commandType.toUpperCase();
        if (upperCommand.startsWith("SET") ||
            upperCommand.startsWith("DEL") ||
            upperCommand.startsWith("HDEL") ||
            upperCommand.startsWith("HSET") ||
            upperCommand.startsWith("LPUSH") ||
            upperCommand.startsWith("RPUSH") ||
            upperCommand.startsWith("LPOP") ||
            upperCommand.startsWith("RPOP") ||
            upperCommand.startsWith("SADD") ||
            upperCommand.startsWith("SREM") ||
            upperCommand.startsWith("ZADD") ||
            upperCommand.startsWith("ZREM") ||
            upperCommand.contains("INCR") ||
            upperCommand.contains("DECR") ||
            upperCommand.equals("EXPIRE") ||
            upperCommand.equals("EXPIREAT") ||
            upperCommand.equals("PERSIST")) {
            return EventType.REDIS_UPDATE;
        }

        return EventType.REDIS_QUERY;
    }

    private void addCallerSourceLocation(Map<String, Object> details, StackTraceElement[] stackTrace) {
        try {
            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();

                if (className.startsWith("com.insight.storytrace") ||
                    className.startsWith("org.springframework.data.redis") ||
                    className.startsWith("io.lettuce.core") ||
                    className.startsWith("java.") ||
                    className.startsWith("jdk.") ||
                    className.startsWith("sun.") ||
                    className.contains("$$") ||
                    className.contains("$Proxy")) {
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

                String sourceFilePath = sourceLocationResolver.getSourceFilePath(className);
                Map<String, Object> sourceLocation = new LinkedHashMap<>();
                sourceLocation.put("className", className);
                sourceLocation.put("methodName", element.getMethodName());
                sourceLocation.put("sourceFile", className.replace('.', '/') + ".java");
                if (sourceFilePath != null) {
                    sourceLocation.put("sourceFilePath", sourceFilePath);
                }
                if (element.getLineNumber() > 0) {
                    sourceLocation.put("lineNumber", element.getLineNumber());
                }

                details.put("sourceLocation", sourceLocation);
                break;
            }
        } catch (Exception e) {
            log.debug("Failed to add caller source location", e);
        }
    }
}
