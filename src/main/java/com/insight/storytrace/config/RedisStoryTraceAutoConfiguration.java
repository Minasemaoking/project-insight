package com.insight.storytrace.config;

import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.interceptor.RedisCommandInterceptor;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import io.lettuce.core.AbstractRedisClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

/**
 * Redis Story Trace 自動配置（Lettuce command listener path）
 */
@AutoConfiguration
@AutoConfigureAfter(RedisAutoConfiguration.class)
@ConditionalOnClass(name = "io.lettuce.core.event.command.CommandListener")
@ConditionalOnProperty(prefix = "story-trace", name = "enabled", havingValue = "true")
public class RedisStoryTraceAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(RedisStoryTraceAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean
    public RedisCommandInterceptor redisCommandInterceptor(
            TraceSessionManager sessionManager,
            DataSummarizer dataSummarizer,
            StoryTraceProperties properties,
            SourceLocationResolver sourceLocationResolver) {

        log.info("RedisCommandInterceptor created");
        return new RedisCommandInterceptor(
                sessionManager, dataSummarizer, properties, sourceLocationResolver
        );
    }

    /**
     * Optional registration. When RedisConnectionFactory is proxied as interface,
     * LettuceConnectionFactory concrete bean may not be injectable.
     */
    @Bean
    public SmartInitializingSingleton registerRedisCommandListener(
            ObjectProvider<LettuceConnectionFactory> lettuceFactoryProvider,
            RedisCommandInterceptor interceptor) {

        return () -> {
            LettuceConnectionFactory connectionFactory = lettuceFactoryProvider.getIfAvailable();
            if (connectionFactory == null) {
                log.info("Skip native Lettuce listener registration: LettuceConnectionFactory not directly available");
                return;
            }

            try {
                AbstractRedisClient client = connectionFactory.getRequiredNativeClient();
                client.addListener(interceptor);
                log.info("✅ Registered CommandListener on {} (ID: {}), factory ID: {}",
                        client.getClass().getSimpleName(),
                        System.identityHashCode(client),
                        System.identityHashCode(connectionFactory));

                connectionFactory.resetConnection();
                log.info("✅ Reset Lettuce shared connection after listener registration");
            } catch (Exception e) {
                log.warn("Failed to register Redis CommandListener: {}", e.getMessage());
            }
        };
    }
}
