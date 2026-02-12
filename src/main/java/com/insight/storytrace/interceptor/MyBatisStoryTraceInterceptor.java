package com.insight.storytrace.interceptor;

import com.insight.storytrace.config.StoryTraceProperties;
import com.insight.storytrace.core.EventType;
import com.insight.storytrace.core.StoryEvent;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import lombok.RequiredArgsConstructor;
import org.apache.ibatis.executor.Executor;
import org.apache.ibatis.mapping.BoundSql;
import org.apache.ibatis.mapping.MappedStatement;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.plugin.*;
import org.apache.ibatis.reflection.MetaObject;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.ResultHandler;
import org.apache.ibatis.session.RowBounds;
import org.apache.ibatis.type.TypeHandlerRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;

/**
 * MyBatis Story Trace Interceptor
 * 攔截 Executor 的 query 和 update 方法，記錄 SQL 事件
 */
@Intercepts({
    @Signature(
        type = Executor.class,
        method = "query",
        args = {MappedStatement.class, Object.class, RowBounds.class, ResultHandler.class}
    ),
    @Signature(
        type = Executor.class,
        method = "update",
        args = {MappedStatement.class, Object.class}
    )
})
@RequiredArgsConstructor
public class MyBatisStoryTraceInterceptor implements Interceptor {

    private static final Logger log = LoggerFactory.getLogger(MyBatisStoryTraceInterceptor.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;
    private final SourceLocationResolver sourceLocationResolver;

    @Override
    public Object intercept(Invocation invocation) throws Throwable {
        // 檢查是否正在追蹤
        if (!sessionManager.isTracing()) {
            return invocation.proceed();
        }

        MappedStatement mappedStatement = (MappedStatement) invocation.getArgs()[0];
        Object parameter = invocation.getArgs()[1];

        String statementId = mappedStatement.getId();
        boolean isQuery = "query".equals(invocation.getMethod().getName());

        long startTime = System.currentTimeMillis();
        Object result = null;
        Throwable error = null;

        try {
            // 執行 SQL
            result = invocation.proceed();
            return result;

        } catch (Throwable e) {
            error = e;
            throw e;

        } finally {
            long duration = System.currentTimeMillis() - startTime;

            // 記錄事件
            recordSqlEvent(mappedStatement, parameter, result, error, duration, isQuery, startTime);
        }
    }

    /**
     * 記錄 SQL 事件
     */
    private void recordSqlEvent(MappedStatement mappedStatement, Object parameter,
                               Object result, Throwable error, long duration, boolean isQuery, long startTime) {
        try {
            BoundSql boundSql = mappedStatement.getBoundSql(parameter);
            String sql = boundSql.getSql();
            String statementId = mappedStatement.getId();

            EventType eventType = isQuery ? EventType.SQL_QUERY : EventType.SQL_UPDATE;

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("statementId", statementId);
            data.put("durationMs", duration);

            if (error != null) {
                data.put("error", error.getClass().getSimpleName());
            } else if (isQuery && result != null) {
                int rowCount = getRowCount(result);
                data.put("rowCount", rowCount);
            } else if (!isQuery && result != null) {
                data.put("affectedRows", result);
            }

            Map<String, Object> details = new LinkedHashMap<>();
            details.put("sql", formatSql(sql));

            // 提取參數
            List<Object> params = extractParameters(boundSql, parameter, mappedStatement.getConfiguration());
            if (!params.isEmpty()) {
                details.put("parameters", dataSummarizer.summarizeSqlParams(params.toArray()));
            }

            // 結果摘要（對於查詢）
            if (isQuery && result != null && result instanceof List) {
                List<?> resultList = (List<?>) result;
                if (!resultList.isEmpty()) {
                    List<Object> sampleRows = new ArrayList<>();
                    int sampleSize = Math.min(3, resultList.size());
                    for (int i = 0; i < sampleSize; i++) {
                        sampleRows.add(dataSummarizer.summarize(resultList.get(i)));
                    }
                    details.put("sampleRows", sampleRows);
                }
            }

            if (error != null) {
                details.put("errorMessage", error.getMessage());
            }

            // ⭐ 添加源碼位置（調用 SQL 的業務方法）
            addCallerSourceLocation(details);

            boolean isSlow = duration > properties.getLimits().getSlowEventThresholdMs();

            String summary = statementId +
                           " (" + duration + "ms)" +
                           (isSlow ? " [SLOW]" : "") +
                           (error != null ? " [ERROR]" : "");

            StoryEvent event = StoryEvent.builder()
                .type(eventType)
                .title(isQuery ? "SQL Query" : "SQL Update")
                .summary(summary)
                .timestamp(java.time.Instant.ofEpochMilli(startTime))  // ⭐ 使用 SQL 開始時間
                .durationMs(duration)
                .data(data)
                .details(details)
                .error(error != null)
                .build();

            sessionManager.addEvent(event);

        } catch (Exception e) {
            log.warn("Failed to record SQL event", e);
        }
    }

    /**
     * 提取 SQL 參數
     */
    private List<Object> extractParameters(BoundSql boundSql, Object parameterObject,
                                          Configuration configuration) {
        List<Object> params = new ArrayList<>();

        List<ParameterMapping> parameterMappings = boundSql.getParameterMappings();
        if (parameterMappings != null && !parameterMappings.isEmpty()) {
            TypeHandlerRegistry typeHandlerRegistry = configuration.getTypeHandlerRegistry();

            if (typeHandlerRegistry.hasTypeHandler(parameterObject.getClass())) {
                params.add(parameterObject);
            } else {
                MetaObject metaObject = configuration.newMetaObject(parameterObject);
                for (ParameterMapping parameterMapping : parameterMappings) {
                    String propertyName = parameterMapping.getProperty();
                    if (metaObject.hasGetter(propertyName)) {
                        Object value = metaObject.getValue(propertyName);
                        params.add(value);
                    } else if (boundSql.hasAdditionalParameter(propertyName)) {
                        Object value = boundSql.getAdditionalParameter(propertyName);
                        params.add(value);
                    }
                }
            }
        }

        return params;
    }

    /**
     * 獲取結果行數
     */
    private int getRowCount(Object result) {
        if (result instanceof List) {
            return ((List<?>) result).size();
        }
        return 0;
    }

    /**
     * 格式化 SQL（移除多餘空白）
     */
    private String formatSql(String sql) {
        if (sql == null) {
            return "";
        }
        return sql.replaceAll("\\s+", " ").trim();
    }

    /**
     * 添加調用者的源碼位置
     * 分析 stack trace 找到第一個業務方法（在 packageInclude 範圍內）
     */
    private void addCallerSourceLocation(Map<String, Object> details) {
        try {
            StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();

            // 遍歷 stack trace，找到第一個在 packageInclude 範圍內的方法
            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();

                // 跳過 Story Trace 自己的類
                if (className.startsWith("com.insight.storytrace")) {
                    continue;
                }

                // 跳過 Spring、MyBatis 和 Java 內部類
                if (className.startsWith("org.springframework") ||
                    className.startsWith("org.apache.ibatis") ||
                    className.startsWith("java.") ||
                    className.startsWith("jdk.") ||
                    className.startsWith("sun.")) {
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

                Integer lineNumber = sourceLocationResolver.getMethodLineNumber(className, methodName);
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

                log.debug("Found caller source location: {}.{} at line {}",
                         className, methodName, lineNumber);
                break;
            }

        } catch (Exception e) {
            log.debug("Failed to add caller source location", e);
        }
    }

    @Override
    public Object plugin(Object target) {
        return Plugin.wrap(target, this);
    }

    @Override
    public void setProperties(Properties properties) {
        // 無需設定
    }
}
