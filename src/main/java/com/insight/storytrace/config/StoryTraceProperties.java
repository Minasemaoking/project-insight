package com.insight.storytrace.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Story Trace 配置屬性
 */
@Data
@ConfigurationProperties(prefix = "story-trace")
public class StoryTraceProperties {

    /**
     * 總開關（預設關閉）
     */
    private boolean enabled = false;

    /**
     * 觸發條件配置
     */
    private Trigger trigger = new Trigger();

    /**
     * 輸出配置
     */
    private Output output = new Output();

    /**
     * 限制配置
     */
    private Limits limits = new Limits();

    /**
     * 遮罩配置
     */
    private Mask mask = new Mask();

    /**
     * 包含的包路徑（用於 AOP 攔截）
     * 默認為空，表示追踪所有包
     * 建議配置為你的業務包路徑以提升性能，例如：["com.yourcompany"]
     */
    private List<String> packageInclude = new ArrayList<>();

    /**
     * 環境限制（只允許特定環境啟用）
     */
    private List<String> allowedEnvironments = new ArrayList<>(Arrays.asList("dev", "staging", "local"));

    /**
     * 觸發條件配置
     */
    @Data
    public static class Trigger {
        /**
         * 總是追蹤（不需要 header）
         * 默認為 true，適合開發環境使用
         * 如果只想追踪特定請求，可設為 false，然後通過 header 觸發
         */
        private boolean alwaysOn = true;

        /**
         * Header 名稱
         */
        private String headerName = "X-Story-Trace";

        /**
         * Header 值
         */
        private String headerValue = "on";

        /**
         * 白名單路徑（支援萬用字元）
         * 默認為 ["/**"]，表示追踪所有路徑（除了 exclude 中的）
         */
        private List<String> pathInclude = new ArrayList<>(Arrays.asList("/**"));

        /**
         * 黑名單路徑
         */
        private List<String> pathExclude = new ArrayList<>(Arrays.asList("/actuator/**", "/health", "/metrics"));
    }

    /**
     * 輸出配置
     */
    @Data
    public static class Output {
        /**
         * 輸出目錄
         */
        private String dir = "build/story-trace";

        /**
         * 是否自動打開瀏覽器
         */
        private boolean autoOpen = false;

        /**
         * 保留最近 N 個 trace
         */
        private int maxTraces = 100;

        /**
         * 是否輸出 JSON（除了 HTML）
         */
        private boolean jsonEnabled = false;

        /**
         * 項目根路徑（用於生成 IDE 跳轉鏈接）
         * 例如：/Users/Timothy/IdeaProjects/gemini
         */
        private String projectPath;
    }

    /**
     * 限制配置
     */
    @Data
    public static class Limits {
        /**
         * 每個 trace 最大事件數
         */
        private int maxEventsPerTrace = 2000;

        /**
         * 字串最大長度
         */
        private int maxStringLen = 500;

        /**
         * 集合最大元素數
         */
        private int maxCollectionItems = 20;

        /**
         * JSON 最大深度
         */
        private int maxJsonDepth = 5;

        /**
         * SQL 參數最大數量
         */
        private int maxSqlParams = 50;

        /**
         * 慢事件閾值（毫秒）
         */
        private long slowEventThresholdMs = 1000;
    }

    /**
     * 遮罩配置
     */
    @Data
    public static class Mask {
        /**
         * 需要遮罩的 key（精確匹配）
         */
        private List<String> keys = new ArrayList<>(Arrays.asList(
            "password", "token", "authorization", "secret",
            "cardNo", "idNumber", "creditCard", "apiKey"
        ));

        /**
         * 需要遮罩的正則表達式
         */
        private List<String> regex = new ArrayList<>(Arrays.asList(
            ".*(pass|pwd|token|auth|secret|card|ssn).*"
        ));

        /**
         * 遮罩字符
         */
        private String maskChar = "***";

        /**
         * 是否遮罩 request body
         */
        private boolean maskRequestBody = false;

        /**
         * 是否遮罩 response body
         */
        private boolean maskResponseBody = false;
    }
}
