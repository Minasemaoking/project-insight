package com.insight.storytrace.config;

import com.insight.storytrace.aop.RedisTemplateAspect;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.RedisTemplate;

/**
 * Redis AOP 追蹤自動配置
 * 使用 AOP 攔截 RedisTemplate 操作（替代 Lettuce EventBus 方案）
 */
@AutoConfiguration
@ConditionalOnClass(RedisTemplate.class)
@ConditionalOnProperty(prefix = "story-trace", name = "enabled", havingValue = "true")
public class RedisTemplateAspectAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(RedisTemplateAspectAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean
    public RedisTemplateAspect redisTemplateAspect(
            TraceSessionManager sessionManager,
            DataSummarizer dataSummarizer,
            StoryTraceProperties properties,
            SourceLocationResolver sourceLocationResolver) {

        log.info("✅ RedisTemplate AOP Aspect registered (intercepts Redis operations)");
        return new RedisTemplateAspect(sessionManager, dataSummarizer, properties, sourceLocationResolver);
    }
}
