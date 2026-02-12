package com.insight.storytrace.config;

import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.interceptor.FeignClientStoryTraceWrapper;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import feign.Client;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Spring Cloud OpenFeign 專用的 Story Trace 配置
 *
 * Spring Cloud OpenFeign 為每個 @FeignClient 創建獨立的子 ApplicationContext
 * 普通的 BeanPostProcessor 無法攔截這些 bean
 *
 * 解決方案：提供一個 @Primary 的 Client bean，Spring Cloud OpenFeign 會自動使用它
 */
@AutoConfiguration
@AutoConfigureAfter(StoryTraceAutoConfiguration.class)
@ConditionalOnClass(name = "org.springframework.cloud.openfeign.FeignClient")
@ConditionalOnProperty(prefix = "story-trace", name = "enabled", havingValue = "true")
public class SpringCloudOpenFeignAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SpringCloudOpenFeignAutoConfiguration.class);

    /**
     * 為 Spring Cloud OpenFeign 提供自定義的 Client
     *
     * @Primary 確保 Spring Cloud OpenFeign 優先使用這個 Client
     * Spring Cloud OpenFeign 會自動注入這個 Client 到所有 @FeignClient
     *
     * 直接創建 Default Client 實例，避免循環依賴
     */
    @Bean
    @Primary
    public Client storyTraceFeignClient(
            TraceSessionManager sessionManager,
            DataSummarizer dataSummarizer,
            StoryTraceProperties properties,
            SourceLocationResolver sourceLocationResolver) {

        // 直接創建 Default Client，避免循環依賴
        Client.Default defaultClient = new Client.Default(null, null);

        FeignClientStoryTraceWrapper wrapper = new FeignClientStoryTraceWrapper(
                defaultClient, sessionManager, dataSummarizer, properties, sourceLocationResolver
        );

        log.info("✅ Spring Cloud OpenFeign Story Trace Client configured (wraps all @FeignClient)");
        return wrapper;
    }
}
