package com.insight.storytrace.util;

import com.insight.storytrace.config.StoryTraceProperties;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.interceptor.MongoStoryTraceCommandListener;
import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;

/**
 * MongoDB Client Helper for Story Trace
 *
 * 用於在自定義 MongoDB 配置中添加 Story Trace 支援
 *
 * ⭐ 使用方式：
 * <pre>
 * @Bean
 * public MongoDatabaseFactory primaryFactory(
 *         MongoProperties properties,
 *         MongoStoryTraceCommandListener commandListener) {
 *     return MongoClientHelper.createDatabaseFactory(properties.getUri(), commandListener);
 * }
 * </pre>
 */
public class MongoClientHelper {

    private static final Logger log = LoggerFactory.getLogger(MongoClientHelper.class);

    /**
     * 創建包含 Story Trace CommandListener 的 MongoClient
     *
     * @param connectionString MongoDB 連接字符串
     * @param commandListener Story Trace CommandListener
     * @return 配置好的 MongoClient
     */
    public static MongoClient createMongoClient(
            String connectionString,
            MongoStoryTraceCommandListener commandListener) {

        try {
            MongoClientSettings settings = MongoClientSettings.builder()
                    .applyConnectionString(new ConnectionString(connectionString))
                    .addCommandListener(commandListener)
                    .build();

            log.debug("Created MongoClient with Story Trace CommandListener");
            return MongoClients.create(settings);

        } catch (Exception e) {
            log.warn("Failed to create MongoClient with CommandListener, falling back to default", e);
            return MongoClients.create(connectionString);
        }
    }

    /**
     * 創建包含 Story Trace CommandListener 的 MongoDatabaseFactory
     *
     * @param connectionString MongoDB 連接字符串
     * @param commandListener Story Trace CommandListener
     * @return 配置好的 MongoDatabaseFactory
     */
    public static MongoDatabaseFactory createDatabaseFactory(
            String connectionString,
            MongoStoryTraceCommandListener commandListener) {

        MongoClient mongoClient = createMongoClient(connectionString, commandListener);
        return new SimpleMongoClientDatabaseFactory(mongoClient, extractDatabaseName(connectionString));
    }

    /**
     * 從連接字符串中提取數據庫名稱
     */
    private static String extractDatabaseName(String connectionString) {
        try {
            ConnectionString cs = new ConnectionString(connectionString);
            String database = cs.getDatabase();
            if (database != null && !database.isEmpty()) {
                return database;
            }
        } catch (Exception e) {
            log.debug("Failed to extract database name from connection string", e);
        }

        // 如果無法提取，返回預設值
        return "test";
    }
}
