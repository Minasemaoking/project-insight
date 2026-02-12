package com.insight.storytrace.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.insight.storytrace.aop.ChapterAspect;
import com.insight.storytrace.aop.MongoTemplateAspect;
import com.insight.storytrace.core.TraceSessionManager;
import com.insight.storytrace.filter.StoryTraceFilter;
import com.insight.storytrace.interceptor.MyBatisStoryTraceInterceptor;
import com.insight.storytrace.interceptor.RestTemplateStoryTraceInterceptor;
// WebClient 配置已移至 WebClientStoryTraceAutoConfiguration
import com.insight.storytrace.renderer.HtmlRenderer;
import com.insight.storytrace.util.DataMasker;
import com.insight.storytrace.util.DataSummarizer;
import com.insight.storytrace.util.SourceLocationResolver;
import freemarker.template.Configuration;
import freemarker.template.TemplateExceptionHandler;
import org.apache.ibatis.session.SqlSessionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.freemarker.FreeMarkerAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.EnableAspectJAutoProxy;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.web.client.RestTemplate;
// WebClient 导入已移除（现在在单独的配置类中）

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.util.Arrays;

/**
 * Story Trace 自動配置
 *
 * @AutoConfigureAfter 確保在 Jackson 自動配置之後執行
 * 這樣可以避免影響應用程式的 ObjectMapper 配置
 */
@AutoConfiguration
@AutoConfigureAfter({JacksonAutoConfiguration.class, FreeMarkerAutoConfiguration.class})
@EnableConfigurationProperties(StoryTraceProperties.class)
@EnableAspectJAutoProxy
@ConditionalOnProperty(prefix = "story-trace", name = "enabled", havingValue = "true")
public class StoryTraceAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(StoryTraceAutoConfiguration.class);

    private final StoryTraceProperties properties;
    private final Environment environment;

    public StoryTraceAutoConfiguration(StoryTraceProperties properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
    }

    @PostConstruct
    public void init() {
        // 自動檢測項目路徑（如果未配置）
        if (properties.getOutput().getProjectPath() == null || properties.getOutput().getProjectPath().isEmpty()) {
            String autoDetectedPath = System.getProperty("user.dir");
            properties.getOutput().setProjectPath(autoDetectedPath);
            log.info("Auto-detected project path: {}", autoDetectedPath);
        }

        // 檢查環境限制
        String[] activeProfiles = environment.getActiveProfiles();
        if (!properties.getAllowedEnvironments().isEmpty()) {
            boolean allowed = Arrays.stream(activeProfiles)
                .anyMatch(profile -> properties.getAllowedEnvironments().contains(profile));

            if (!allowed && activeProfiles.length > 0) {
                log.warn("Story Trace is enabled but current profile '{}' is not in allowed environments: {}",
                    Arrays.toString(activeProfiles), properties.getAllowedEnvironments());
            }
        }

        log.info("Story Trace enabled with trigger: header={}:{}, paths={}",
            properties.getTrigger().getHeaderName(),
            properties.getTrigger().getHeaderValue(),
            properties.getTrigger().getPathInclude());
        log.info("Story Trace project path: {}", properties.getOutput().getProjectPath());
        log.info("Story Trace package filter: {}",
            properties.getPackageInclude().isEmpty() ? "ALL packages" : properties.getPackageInclude());
    }

    // ========== Core Components ==========

    @Bean
    @ConditionalOnMissingBean
    public TraceSessionManager traceSessionManager() {
        return new TraceSessionManager();
    }

    /**
     * Story Trace 內部專用的 ObjectMapper（後備方案）
     * 只在應用程式沒有 ObjectMapper 時才創建
     * 這樣可以避免影響應用程式的主 ObjectMapper 配置
     */
    @Bean(name = "storyTraceObjectMapper")
    @ConditionalOnMissingBean(ObjectMapper.class)
    public ObjectMapper storyTraceObjectMapper() {
        return new ObjectMapper();
    }

    @Bean
    @ConditionalOnMissingBean
    public DataMasker dataMasker(StoryTraceProperties properties) {
        return new DataMasker(properties);
    }

    /**
     * 優先使用應用程式的 ObjectMapper（如果有的話）
     * 如果沒有，則使用 Story Trace 自己創建的 ObjectMapper
     */
    @Bean
    @ConditionalOnMissingBean
    public DataSummarizer dataSummarizer(StoryTraceProperties properties,
                                        DataMasker dataMasker,
                                        ObjectMapper objectMapper) {
        return new DataSummarizer(properties, dataMasker, objectMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    public SourceLocationResolver sourceLocationResolver(StoryTraceProperties properties) {
        String projectPath = properties.getOutput().getProjectPath();
        return new SourceLocationResolver(projectPath);
    }

    // ========== Freemarker Configuration ==========
    @Bean(name = "storyTraceFreemarkerConfig", autowireCandidate = false)
    public Configuration storyTraceFreemarkerConfig() throws IOException {
        Configuration config = new Configuration(Configuration.VERSION_2_3_32);
        config.setClassForTemplateLoading(this.getClass(), "/templates");
        config.setDefaultEncoding("UTF-8");
        config.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        config.setLogTemplateExceptions(false);
        config.setWrapUncheckedExceptions(true);
        return config;
    }
    
    
    @Bean
    @ConditionalOnMissingBean
    public HtmlRenderer htmlRenderer(
            StoryTraceProperties properties,
            ObjectMapper objectMapper) throws IOException {
        return new HtmlRenderer(storyTraceFreemarkerConfig(), properties, objectMapper);
    }

    // ========== HTTP Filter ==========

    @Bean
    public FilterRegistrationBean<StoryTraceFilter> storyTraceFilter(
        TraceSessionManager sessionManager,
        DataSummarizer dataSummarizer,
        HtmlRenderer htmlRenderer,
        StoryTraceProperties properties) {

        StoryTraceFilter filter = new StoryTraceFilter(
            properties, sessionManager, dataSummarizer, htmlRenderer
        );

        FilterRegistrationBean<StoryTraceFilter> registration = new FilterRegistrationBean<>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10); // 盡早執行
        registration.addUrlPatterns("/*");

        return registration;
    }

    // ========== AOP Aspects ==========

    @Bean
    @ConditionalOnMissingBean
    public ChapterAspect chapterAspect(TraceSessionManager sessionManager,
                                      DataSummarizer dataSummarizer,
                                      StoryTraceProperties properties,
                                      SourceLocationResolver sourceLocationResolver) {
        return new ChapterAspect(sessionManager, dataSummarizer, properties, sourceLocationResolver);
    }

    @Bean
    @ConditionalOnClass(name = "org.springframework.data.jpa.repository.support.SimpleJpaRepository")
    @ConditionalOnMissingBean
    public com.insight.storytrace.aop.JpaRepositoryAspect jpaRepositoryAspect(
            TraceSessionManager sessionManager,
            DataSummarizer dataSummarizer,
            StoryTraceProperties properties,
            SourceLocationResolver sourceLocationResolver) {
        log.info("✅ JPA Repository Aspect registered (includes custom query methods)");
        return new com.insight.storytrace.aop.JpaRepositoryAspect(
                sessionManager, dataSummarizer, properties, sourceLocationResolver
        );
    }

    @Bean
    @ConditionalOnClass(name = "org.springframework.data.mongodb.core.MongoTemplate")
    @ConditionalOnMissingBean
    public MongoTemplateAspect mongoTemplateAspect(
            TraceSessionManager sessionManager,
            DataSummarizer dataSummarizer,
            StoryTraceProperties properties,
            SourceLocationResolver sourceLocationResolver) {
        log.info("✅ MongoDB Template Aspect registered");
        return new MongoTemplateAspect(sessionManager, dataSummarizer, properties, sourceLocationResolver);
    }

    @Bean
    @ConditionalOnClass(name = "org.springframework.data.mongodb.repository.MongoRepository")
    @ConditionalOnMissingBean
    public com.insight.storytrace.aop.MongoRepositoryAspect mongoRepositoryAspect(
            TraceSessionManager sessionManager,
            DataSummarizer dataSummarizer,
            StoryTraceProperties properties,
            SourceLocationResolver sourceLocationResolver) {
        log.info("✅ MongoDB Repository Aspect registered");
        return new com.insight.storytrace.aop.MongoRepositoryAspect(
                sessionManager, dataSummarizer, properties, sourceLocationResolver
        );
    }

    // ========== MyBatis Interceptor ==========

    @Bean
    @ConditionalOnClass(name = "org.apache.ibatis.session.SqlSessionFactory")
    @ConditionalOnMissingBean(name = "myBatisStoryTraceInterceptor")
    public Object myBatisStoryTraceInterceptor(
        TraceSessionManager sessionManager,
        DataSummarizer dataSummarizer,
        StoryTraceProperties properties,
        SourceLocationResolver sourceLocationResolver,
        Object sqlSessionFactory) {

        try {
            Object interceptor = new MyBatisStoryTraceInterceptor(
                sessionManager, dataSummarizer, properties, sourceLocationResolver
            );

            // 使用反射註冊到 MyBatis，避免直接引用 MyBatis 類
            Object configuration = sqlSessionFactory.getClass().getMethod("getConfiguration").invoke(sqlSessionFactory);
            configuration.getClass().getMethod("addInterceptor", Class.forName("org.apache.ibatis.plugin.Interceptor"))
                .invoke(configuration, interceptor);

            log.info("✅ MyBatis Story Trace Interceptor registered");
            return interceptor;

        } catch (Exception e) {
            log.warn("Failed to register MyBatis Story Trace Interceptor", e);
            return null;
        }
    }

    // ========== RestTemplate Interceptor ==========

    @Bean
    @ConditionalOnClass(RestTemplate.class)
    @ConditionalOnMissingBean(RestTemplateStoryTraceInterceptor.class)
    public RestTemplateStoryTraceInterceptor restTemplateStoryTraceInterceptor(
        TraceSessionManager sessionManager,
        DataSummarizer dataSummarizer,
        StoryTraceProperties properties) {

        return new RestTemplateStoryTraceInterceptor(sessionManager, dataSummarizer, properties);
    }

    // ========== RestClient Interceptor ==========

    @Bean
    @ConditionalOnClass(name = "org.springframework.web.client.RestClient")
    @ConditionalOnMissingBean(com.insight.storytrace.interceptor.RestClientStoryTraceInterceptor.class)
    public com.insight.storytrace.interceptor.RestClientStoryTraceInterceptor restClientStoryTraceInterceptor(
        TraceSessionManager sessionManager,
        DataSummarizer dataSummarizer,
        StoryTraceProperties properties) {

        return new com.insight.storytrace.interceptor.RestClientStoryTraceInterceptor(sessionManager, dataSummarizer, properties);
    }

    /**
     * RestClient.Builder BeanPostProcessor
     * 自動為所有 RestClient.Builder bean 添加 Story Trace 攔截器
     *
     * ⭐ 零侵入使用方式：
     * <pre>
     * @Autowired
     * private RestClient.Builder restClientBuilder;  // Spring Boot 提供的 bean 會自動包含攔截器
     *
     * @PostConstruct
     * public void init() {
     *     this.restClient = restClientBuilder
     *         .baseUrl("https://api.example.com")
     *         .build();
     * }
     * </pre>
     */
    @Bean
    @ConditionalOnClass(name = "org.springframework.web.client.RestClient")
    @ConditionalOnMissingBean(RestClientBuilderBeanPostProcessor.class)
    public RestClientBuilderBeanPostProcessor restClientBuilderBeanPostProcessor(
        com.insight.storytrace.interceptor.RestClientStoryTraceInterceptor interceptor) {

        log.info("✅ RestClient.Builder BeanPostProcessor registered (auto-adds Story Trace interceptor)");
        return new RestClientBuilderBeanPostProcessor(interceptor);
    }

    // ========== Feign Client Wrapper ==========

    /**
     * Feign Client Story Trace Wrapper
     * 使用裝飾器模式包裝 Feign Client，零侵入地追踪所有 Feign 調用
     *
     * ⭐ 完全零侵入：
     * - 自動應用到所有 @FeignClient
     * - 不需要修改任何業務代碼
     * - 記錄完整的請求/響應信息和耗時
     * - 自動捕獲調用者的源碼位置
     */
    /**
     * Feign Client BeanPostProcessor
     * 自動為 Feign Client bean 添加 Story Trace 包裝器
     *
     * 使用 BeanPostProcessor 方式避免 bean 衝突
     */
    @Bean
    @ConditionalOnClass(name = "feign.Client")
    @ConditionalOnMissingBean(com.insight.storytrace.config.FeignClientBeanPostProcessor.class)
    public com.insight.storytrace.config.FeignClientBeanPostProcessor feignClientBeanPostProcessor(
        TraceSessionManager sessionManager,
        DataSummarizer dataSummarizer,
        StoryTraceProperties properties,
        SourceLocationResolver sourceLocationResolver) {

        log.info("✅ Feign Client BeanPostProcessor registered (auto-wraps all FeignClients)");
        return new com.insight.storytrace.config.FeignClientBeanPostProcessor(
            sessionManager, dataSummarizer, properties, sourceLocationResolver
        );
    }

    // ========== WebClient Filter ==========
    // WebClient 配置已移至 WebClientStoryTraceAutoConfiguration（避免類加載問題）
}
