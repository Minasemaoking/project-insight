package com.insight.storytrace.core;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * 故事事件模型
 */
@Data
@Builder
public class StoryEvent {
    /**
     * Trace ID
     */
    private String traceId;

    /**
     * 事件時間戳
     */
    @Builder.Default
    private Instant timestamp = Instant.now();

    /**
     * 事件耗時（毫秒），可選
     */
    private Long durationMs;

    /**
     * 事件類型
     */
    private EventType type;

    /**
     * 章節標題（如「查詢庫存」「寫入訂單」）
     */
    private String title;

    /**
     * 一句話摘要（人類可讀）
     */
    private String summary;

    /**
     * 已摘要化/已遮罩的關鍵數據
     */
    @Builder.Default
    private Map<String, Object> data = new HashMap<>();

    /**
     * 可折疊的詳細資訊（SQL 模板、參數、堆棧追蹤等）
     */
    @Builder.Default
    private Map<String, Object> details = new HashMap<>();

    /**
     * 是否為錯誤事件
     */
    @Builder.Default
    private boolean error = false;

    /**
     * 層級（用於章節嵌套顯示）
     */
    @Builder.Default
    private int level = 0;

    /**
     * 添加數據項
     */
    public void addData(String key, Object value) {
        this.data.put(key, value);
    }

    /**
     * 添加詳細資訊
     */
    public void addDetail(String key, Object value) {
        this.details.put(key, value);
    }
}
