package com.insight.storytrace.config;

import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.interceptor.MongoStoryTraceCommandListener;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureBefore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.boot.autoconfigure.mongo.MongoClientSettingsBuilderCustomizer;
import org.springframework.boot.autoconfigure.mongo.MongoProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;

/**
 * MongoDB Story Trace 自動配置
 *
 * 使用 MongoDB CommandListener 攔截所有 MongoDB 命令
 * 比 AOP 更可靠，直接在驅動層面攔截
 */
@AutoConfiguration
@AutoConfigureBefore(MongoAutoConfiguration.class)
@ConditionalOnClass(name = "com.mongodb.event.CommandListener")
@ConditionalOnProperty(prefix = "story-trace", name = "enabled", havingValue = "true")
public class MongoStoryTraceAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(MongoStoryTraceAutoConfiguration.class);

    /**
     * 創建 MongoDB CommandListener
     */
    @Bean
    public MongoStoryTraceCommandListener mongoStoryTraceCommandListener(
            TraceSessionManager sessionManager,
            DataSummarizer dataSummarizer,
            StoryTraceProperties properties,
            SourceLocationResolver sourceLocationResolver) {

        log.info("✅ MongoDB CommandListener registered (intercepts all MongoDB commands)");
        return new MongoStoryTraceCommandListener(
                sessionManager, dataSummarizer, properties, sourceLocationResolver
        );
    }

    /**
     * 註冊 CommandListener 到 MongoDB 客戶端
     *
     * 使用 MongoClientSettingsBuilderCustomizer 自動將 CommandListener 添加到 MongoDB 配置中
     */
    @Bean
    public MongoClientSettingsBuilderCustomizer mongoStoryTraceClientSettingsCustomizer(
            MongoStoryTraceCommandListener commandListener) {

        return clientSettingsBuilder -> {
            clientSettingsBuilder.addCommandListener(commandListener);
            log.debug("MongoDB CommandListener configured");
        };
    }
}
