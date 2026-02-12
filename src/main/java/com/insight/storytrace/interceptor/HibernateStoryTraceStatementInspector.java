package com.insight.storytrace.interceptor;

import com.insight.storytrace.config.StoryTraceProperties;
import com.insight.storytrace.core.EventType;
import com.insight.storytrace.core.StoryEvent;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import lombok.RequiredArgsConstructor;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Hibernate Statement Inspector for Story Trace
 *
 * 攔截所有 SQL 執行（包括 JPA Repository 的派生查詢）
 * 比 AOP 更可靠，因為直接在 JDBC 層面攔截
 */
@RequiredArgsConstructor
public class HibernateStoryTraceStatementInspector implements StatementInspector {

    private static final Logger log = LoggerFactory.getLogger(HibernateStoryTraceStatementInspector.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;
    private final SourceLocationResolver sourceLocationResolver;

    // ThreadLocal 用於追踪 SQL 執行時間
    private static final ThreadLocal<Long> SQL_START_TIME = new ThreadLocal<>();

    @Override
    public String inspect(String sql) {
        // 檢查是否正在追蹤
        if (!sessionManager.isTracing()) {
            return sql;
        }

        // 記錄 SQL 開始時間（在實際執行前）
        SQL_START_TIME.set(System.currentTimeMillis());

        // 異步記錄事件（避免阻塞 SQL 執行）
        recordSqlEvent(sql);

        return sql; // 返回原始 SQL
    }

    /**
     * 記錄 SQL 事件
     */
    private void recordSqlEvent(String sql) {
        try {
            Long startTime = SQL_START_TIME.get();
            if (startTime == null) {
                startTime = System.currentTimeMillis();
            }

            // 判斷 SQL 類型
            EventType eventType = determineSqlType(sql);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("sql", dataSummarizer.summarize(sql));
            data.put("sqlType", getSqlOperation(sql));

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("fullSql", sql);

            // 添加調用者的源碼位置和 Repository 識別
            addCallerSourceLocation(details);

            // 提取表名
            String tableName = extractTableName(sql);
            if (tableName != null) {
                data.put("table", tableName);
            }

            String summary = String.format("%s on %s",
                    getSqlOperation(sql),
                    tableName != null ? tableName : "?"
            );

            StoryEvent event = StoryEvent.builder()
                    .type(eventType)
                    .title("JPA " + (eventType == EventType.SQL_QUERY ? "Query" : "Update"))
                    .summary(summary)
                    .timestamp(Instant.ofEpochMilli(startTime))
                    .durationMs(0L) // 無法精確測量（因為是在執行前攔截）
                    .data(data)
                    .details(details)
                    .error(false)
                    .build();

            sessionManager.addEvent(event);

        } catch (Exception e) {
            log.debug("Failed to record SQL event", e);
        } finally {
            SQL_START_TIME.remove();
        }
    }

    /**
     * 判斷 SQL 類型
     */
    private EventType determineSqlType(String sql) {
        String upperSql = sql.trim().toUpperCase();

        if (upperSql.startsWith("SELECT") ||
            upperSql.startsWith("SHOW") ||
            upperSql.startsWith("DESCRIBE") ||
            upperSql.startsWith("EXPLAIN")) {
            return EventType.SQL_QUERY;
        }

        return EventType.SQL_UPDATE;
    }

    /**
     * 獲取 SQL 操作類型
     */
    private String getSqlOperation(String sql) {
        String upperSql = sql.trim().toUpperCase();

        if (upperSql.startsWith("SELECT")) return "SELECT";
        if (upperSql.startsWith("INSERT")) return "INSERT";
        if (upperSql.startsWith("UPDATE")) return "UPDATE";
        if (upperSql.startsWith("DELETE")) return "DELETE";
        if (upperSql.startsWith("MERGE")) return "MERGE";

        return "SQL";
    }

    /**
     * 提取表名（簡化版）
     */
    private String extractTableName(String sql) {
        try {
            String upperSql = sql.trim().toUpperCase();

            // SELECT ... FROM table_name
            if (upperSql.startsWith("SELECT")) {
                int fromIndex = upperSql.indexOf(" FROM ");
                if (fromIndex > 0) {
                    String afterFrom = sql.substring(fromIndex + 6).trim();
                    return afterFrom.split("\\s+")[0].replaceAll("[`'\"]", "");
                }
            }

            // INSERT INTO table_name
            if (upperSql.startsWith("INSERT")) {
                int intoIndex = upperSql.indexOf(" INTO ");
                if (intoIndex > 0) {
                    String afterInto = sql.substring(intoIndex + 6).trim();
                    return afterInto.split("\\s+")[0].replaceAll("[`'\"]", "");
                }
            }

            // UPDATE table_name
            if (upperSql.startsWith("UPDATE")) {
                String afterUpdate = sql.substring(6).trim();
                return afterUpdate.split("\\s+")[0].replaceAll("[`'\"]", "");
            }

            // DELETE FROM table_name
            if (upperSql.startsWith("DELETE")) {
                int fromIndex = upperSql.indexOf(" FROM ");
                if (fromIndex > 0) {
                    String afterFrom = sql.substring(fromIndex + 6).trim();
                    return afterFrom.split("\\s+")[0].replaceAll("[`'\"]", "");
                }
            }

        } catch (Exception e) {
            log.debug("Failed to extract table name from SQL", e);
        }

        return null;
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

                // 跳過內部類
                if (className.startsWith("com.insight.storytrace") ||
                    className.startsWith("org.springframework") ||
                    className.startsWith("org.hibernate") ||
                    className.startsWith("jakarta.persistence") ||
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
                className.startsWith("org.hibernate") ||
                className.startsWith("jakarta.") ||
                className.startsWith("java.") ||
                className.contains("$$") ||
                className.contains("$Proxy")) {
                continue;
            }

            // 檢查是否是 Repository 接口
            if (className.endsWith("Repo") || className.endsWith("Repository")) {
                return className;
            }
        }
        return null;
    }
}
