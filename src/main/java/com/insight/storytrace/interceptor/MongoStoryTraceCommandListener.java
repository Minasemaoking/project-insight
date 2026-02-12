package com.insight.storytrace.interceptor;

import com.insight.storytrace.config.StoryTraceProperties;
import com.insight.storytrace.core.EventType;
import com.insight.storytrace.core.StoryEvent;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import com.mongodb.event.CommandFailedEvent;
import com.mongodb.event.CommandListener;
import com.mongodb.event.CommandStartedEvent;
import com.mongodb.event.CommandSucceededEvent;
import lombok.RequiredArgsConstructor;
import org.bson.BsonDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MongoDB Command Listener for Story Trace
 *
 * 攔截所有 MongoDB 命令執行（比 AOP 更可靠）
 * 在 MongoDB Driver 層面攔截，不受 Spring AOP 限制
 */
@RequiredArgsConstructor
public class MongoStoryTraceCommandListener implements CommandListener {

    private static final Logger log = LoggerFactory.getLogger(MongoStoryTraceCommandListener.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;
    private final SourceLocationResolver sourceLocationResolver;

    // 記錄每個請求的開始時間（key: requestId）
    private final Map<Integer, Long> commandStartTimes = new ConcurrentHashMap<>();
    private final Map<Integer, String> commandNames = new ConcurrentHashMap<>();
    private final Map<Integer, String> collectionNames = new ConcurrentHashMap<>();

    @Override
    public void commandStarted(CommandStartedEvent event) {
        if (!sessionManager.isTracing()) {
            return;
        }

        try {
            int requestId = event.getRequestId();
            commandStartTimes.put(requestId, System.currentTimeMillis());
            commandNames.put(requestId, event.getCommandName());

            // 提取集合名稱
            String collectionName = extractCollectionName(event);
            if (collectionName != null) {
                collectionNames.put(requestId, collectionName);
            }

        } catch (Exception e) {
            log.debug("Failed to handle MongoDB command started event", e);
        }
    }

    @Override
    public void commandSucceeded(CommandSucceededEvent event) {
        if (!sessionManager.isTracing()) {
            return;
        }

        try {
            int requestId = event.getRequestId();
            Long startTime = commandStartTimes.remove(requestId);
            String commandName = commandNames.remove(requestId);
            String collectionName = collectionNames.remove(requestId);

            if (startTime == null) {
                return;
            }

            long duration = System.currentTimeMillis() - startTime;

            recordMongoCommand(
                    commandName,
                    collectionName,
                    event.getResponse(),
                    null,
                    startTime,
                    duration
            );

        } catch (Exception e) {
            log.debug("Failed to handle MongoDB command succeeded event", e);
        }
    }

    @Override
    public void commandFailed(CommandFailedEvent event) {
        if (!sessionManager.isTracing()) {
            return;
        }

        try {
            int requestId = event.getRequestId();
            Long startTime = commandStartTimes.remove(requestId);
            String commandName = commandNames.remove(requestId);
            String collectionName = collectionNames.remove(requestId);

            if (startTime == null) {
                return;
            }

            long duration = System.currentTimeMillis() - startTime;

            recordMongoCommand(
                    commandName,
                    collectionName,
                    null,
                    event.getThrowable(),
                    startTime,
                    duration
            );

        } catch (Exception e) {
            log.debug("Failed to handle MongoDB command failed event", e);
        }
    }

    /**
     * 記錄 MongoDB 命令事件
     */
    private void recordMongoCommand(
            String commandName,
            String collectionName,
            BsonDocument response,
            Throwable error,
            long startTime,
            long duration) {

        try {
            EventType eventType = determineEventType(commandName);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("operation", commandName);
            data.put("durationMs", duration);

            if (collectionName != null) {
                data.put("collection", collectionName);
            }

            Map<String, Object> details = new LinkedHashMap<>();

            // 響應信息
            if (response != null) {
                // 提取結果計數
                if (response.containsKey("n")) {
                    data.put("resultCount", response.getNumber("n").intValue());
                }

                // 提取修改計數
                if (response.containsKey("nModified")) {
                    data.put("modifiedCount", response.getNumber("nModified").intValue());
                }

                // 完整響應（簡化摘要）
                details.put("response", dataSummarizer.summarize(response.toJson()));
            }

            // 錯誤信息
            if (error != null) {
                data.put("error", error.getClass().getSimpleName());
                details.put("errorMessage", error.getMessage());
            }

            // 添加調用者的源碼位置和 Repository 識別
            addCallerSourceLocation(details);

            boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();

            String summary = String.format("%s on %s (%dms)%s%s",
                    commandName,
                    collectionName != null ? collectionName : "?",
                    duration,
                    isSlow ? " [SLOW]" : "",
                    error != null ? " [ERROR]" : ""
            );

            StoryEvent event = StoryEvent.builder()
                    .type(eventType)
                    .title(eventType == EventType.MONGO_QUERY ? "MongoDB Query" : "MongoDB Update")
                    .summary(summary)
                    .timestamp(Instant.ofEpochMilli(startTime))
                    .durationMs(duration)
                    .data(data)
                    .details(details)
                    .error(error != null)
                    .build();

            sessionManager.addEvent(event);

        } catch (Exception e) {
            log.warn("Failed to record MongoDB command event", e);
        }
    }

    /**
     * 提取集合名稱
     */
    private String extractCollectionName(CommandStartedEvent event) {
        try {
            BsonDocument command = event.getCommand();

            // 大多數命令的集合名稱在命令本身中
            // 例如: { "find": "users", ... } 或 { "insert": "users", ... }
            String commandName = event.getCommandName();

            if (command.containsKey(commandName) && command.get(commandName).isString()) {
                return command.getString(commandName).getValue();
            }

            // 某些命令使用不同的字段
            if (command.containsKey("collection")) {
                return command.getString("collection").getValue();
            }

        } catch (Exception e) {
            log.debug("Failed to extract collection name from MongoDB command", e);
        }

        return null;
    }

    /**
     * 判斷事件類型
     */
    private EventType determineEventType(String commandName) {
        if (commandName == null) {
            return EventType.MONGO_QUERY;
        }

        String lowerCommand = commandName.toLowerCase();

        // 查詢操作
        if (lowerCommand.equals("find") ||
            lowerCommand.equals("count") ||
            lowerCommand.equals("distinct") ||
            lowerCommand.equals("aggregate")) {
            return EventType.MONGO_QUERY;
        }

        // 更新操作
        return EventType.MONGO_UPDATE;
    }

    /**
     * 添加調用者的源碼位置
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

                // 跳過內部類
                if (className.startsWith("com.insight.storytrace") ||
                    className.startsWith("org.springframework") ||
                    className.startsWith("org.mongodb") ||
                    className.startsWith("com.mongodb") ||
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
     * 從 stack trace 中找到 Repository 類名
     */
    private String findRepositoryInStackTrace(StackTraceElement[] stackTrace) {
        for (StackTraceElement element : stackTrace) {
            String className = element.getClassName();

            // 跳過內部類
            if (className.startsWith("org.springframework") ||
                className.startsWith("com.insight.storytrace") ||
                className.startsWith("org.mongodb") ||
                className.startsWith("com.mongodb") ||
                className.startsWith("java.") ||
                className.contains("$$") ||
                className.contains("$Proxy")) {
                continue;
            }

            // 檢查是否是 Repository 接口
            if (className.endsWith("Dao") || className.endsWith("Repository")) {
                return className;
            }
        }
        return null;
    }
}
