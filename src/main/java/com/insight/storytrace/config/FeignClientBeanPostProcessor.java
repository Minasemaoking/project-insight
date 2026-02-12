package com.insight.storytrace.config;

import com.insight.storytrace.interceptor.FeignClientStoryTraceWrapper;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;

/**
 * Feign Client BeanPostProcessor
 * 自動為所有 feign.Client bean 添加 Story Trace 包裝器
 *
 * 這樣用戶可以零侵入地使用 FeignClient：
 * <pre>
 * @FeignClient(name = "user-service")
 * public interface UserClient {
 *     @GetMapping("/users/{id}")
 *     User getUser(@PathVariable Long id);  // 自動追踪
 * }
 * </pre>
 */
public class FeignClientBeanPostProcessor implements BeanPostProcessor {

    private static final Logger log = LoggerFactory.getLogger(FeignClientBeanPostProcessor.class);

    private final TraceSessionManager sessionManager;
    private final DataSummarizer dataSummarizer;
    private final StoryTraceProperties properties;
    private final SourceLocationResolver sourceLocationResolver;

    public FeignClientBeanPostProcessor(
        TraceSessionManager sessionManager,
        DataSummarizer dataSummarizer,
        StoryTraceProperties properties,
        SourceLocationResolver sourceLocationResolver) {

        this.sessionManager = sessionManager;
        this.dataSummarizer = dataSummarizer;
        this.properties = properties;
        this.sourceLocationResolver = sourceLocationResolver;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        // 檢查是否為 feign.Client
        if (isFeignClient(bean)) {
            // 避免重複包裝
            if (bean instanceof FeignClientStoryTraceWrapper) {
                return bean;
            }

            try {
                feign.Client feignClient = (feign.Client) bean;
                FeignClientStoryTraceWrapper wrapper = new FeignClientStoryTraceWrapper(
                    feignClient, sessionManager, dataSummarizer, properties, sourceLocationResolver
                );

                log.debug("✅ Story Trace wrapper added to Feign Client bean: {}", beanName);
                return wrapper;

            } catch (Exception e) {
                log.warn("Failed to add Story Trace wrapper to Feign Client bean: {}", beanName, e);
                return bean;
            }
        }

        return bean;
    }

    /**
     * 檢查 bean 是否為 feign.Client
     * 使用反射避免在沒有 Feign 依賴時編譯錯誤
     */
    private boolean isFeignClient(Object bean) {
        try {
            Class<?> clientClass = Class.forName("feign.Client");
            return clientClass.isInstance(bean);
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
