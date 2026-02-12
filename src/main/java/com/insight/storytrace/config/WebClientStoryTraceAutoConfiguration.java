package com.insight.storytrace.config;

import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.interceptor.WebClientStoryTraceFilter;
import com.insight.storytrace.util.DataSummarizer;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * WebClient Story Trace 自動配置
 * 單獨的配置類避免在沒有 WebFlux 依賴時的類加載問題
 */
@AutoConfiguration
@ConditionalOnClass(WebClient.class)  // 類級別條件：只有當 WebClient 存在時才加載此配置
@ConditionalOnProperty(prefix = "story-trace", name = "enabled", havingValue = "true")
public class WebClientStoryTraceAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(WebClientStoryTraceFilter.class)
    public WebClientStoryTraceFilter webClientStoryTraceFilter(
        TraceSessionManager sessionManager,
        DataSummarizer dataSummarizer,
        StoryTraceProperties properties) {

        return new WebClientStoryTraceFilter(sessionManager, dataSummarizer, properties);
    }
}
