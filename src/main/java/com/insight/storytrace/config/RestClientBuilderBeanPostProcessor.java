package com.insight.storytrace.config;

import com.insight.storytrace.interceptor.RestClientStoryTraceInterceptor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;

/**
 * RestClient.Builder BeanPostProcessor
 * 自動為所有 RestClient.Builder bean 添加 Story Trace 攔截器
 *
 * 這樣用戶可以零侵入地使用 RestClient：
 * <pre>
 * @Autowired
 * private RestClient.Builder restClientBuilder;  // 自動包含 Story Trace 攔截器
 *
 * @PostConstruct
 * public void init() {
 *     this.restClient = restClientBuilder
 *         .baseUrl("https://api.example.com")
 *         .build();
 * }
 * </pre>
 */
public class RestClientBuilderBeanPostProcessor implements BeanPostProcessor {

    private static final Logger log = LoggerFactory.getLogger(RestClientBuilderBeanPostProcessor.class);

    private final RestClientStoryTraceInterceptor interceptor;

    public RestClientBuilderBeanPostProcessor(RestClientStoryTraceInterceptor interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        // 檢查是否為 RestClient.Builder
        if (isRestClientBuilder(bean)) {
            try {
                // 使用反射調用 requestInterceptor 方法
                Object enhancedBuilder = bean.getClass()
                    .getMethod("requestInterceptor",
                        org.springframework.http.client.ClientHttpRequestInterceptor.class)
                    .invoke(bean, interceptor);

                log.debug("✅ Story Trace interceptor added to RestClient.Builder bean: {}", beanName);
                return enhancedBuilder;

            } catch (Exception e) {
                log.warn("Failed to add Story Trace interceptor to RestClient.Builder bean: {}", beanName, e);
                return bean;
            }
        }

        return bean;
    }

    /**
     * 檢查 bean 是否為 RestClient.Builder
     * 使用反射避免在沒有 RestClient 依賴時編譯錯誤
     */
    private boolean isRestClientBuilder(Object bean) {
        try {
            Class<?> restClientClass = Class.forName("org.springframework.web.client.RestClient");
            Class<?> builderClass = Class.forName("org.springframework.web.client.RestClient$Builder");
            return builderClass.isInstance(bean);
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
