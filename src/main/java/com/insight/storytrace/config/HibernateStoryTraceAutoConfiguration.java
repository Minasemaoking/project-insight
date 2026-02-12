package com.insight.storytrace.config;

import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.interceptor.HibernateStoryTraceStatementInspector;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;

/**
 * Hibernate Story Trace 自動配置
 *
 * 使用 Hibernate StatementInspector 攔截所有 SQL 執行
 * 比 AOP 更可靠，直接在 JDBC 層面攔截
 */
@AutoConfiguration
@AutoConfigureAfter(StoryTraceAutoConfiguration.class)
@ConditionalOnClass(name = "org.hibernate.resource.jdbc.spi.StatementInspector")
@ConditionalOnProperty(prefix = "story-trace", name = "enabled", havingValue = "true")
public class HibernateStoryTraceAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(HibernateStoryTraceAutoConfiguration.class);

    /**
     * 創建 Hibernate StatementInspector
     */
    @Bean
    public HibernateStoryTraceStatementInspector hibernateStoryTraceStatementInspector(
            TraceSessionManager sessionManager,
            DataSummarizer dataSummarizer,
            StoryTraceProperties properties,
            SourceLocationResolver sourceLocationResolver) {

        log.info("✅ Hibernate StatementInspector registered (intercepts all JPA queries)");
        return new HibernateStoryTraceStatementInspector(
                sessionManager, dataSummarizer, properties, sourceLocationResolver
        );
    }

    /**
     * 註冊 StatementInspector 到 Hibernate
     *
     * 使用 HibernatePropertiesCustomizer 自動將 StatementInspector 添加到 Hibernate 配置中
     */
    @Bean
    public HibernatePropertiesCustomizer hibernateStoryTracePropertiesCustomizer(
            HibernateStoryTraceStatementInspector statementInspector) {

        return hibernateProperties -> {
            hibernateProperties.put(
                    "hibernate.session_factory.statement_inspector",
                    statementInspector
            );
            log.debug("Hibernate StatementInspector configured");
        };
    }
}
