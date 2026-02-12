package com.insight.storytrace.core;

import lombok.Data;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 追蹤會話（一個 HTTP 請求對應一個 Session）
 */
@Data
public class TraceSession {
    /**
     * Trace ID（唯一識別）
     */
    private final String traceId;

    /**
     * 請求路徑
     */
    private String requestPath;

    /**
     * HTTP 方法
     */
    private String httpMethod;

    /**
     * HTTP 狀態碼
     */
    private Integer httpStatus;

    /**
     * 開始時間
     */
    private final Instant startTime;

    /**
     * 結束時間
     */
    private Instant endTime;

    /**
     * 總耗時（毫秒）
     */
    private Long totalDurationMs;

    /**
     * 事件列表（有序）
     */
    private final List<StoryEvent> events;

    /**
     * 是否失敗
     */
    private boolean failed = false;

    /**
     * 當前章節層級
     */
    private int currentLevel = 0;

    /**
     * 最大事件數量限制
     */
    private int maxEvents = 2000;

    public TraceSession(String traceId) {
        this.traceId = traceId;
        this.startTime = Instant.now();
        this.events = new CopyOnWriteArrayList<>(); // 線程安全
    }

    /**
     * 添加事件
     */
    public void addEvent(StoryEvent event) {
        if (events.size() >= maxEvents) {
            // 達到上限，停止記錄（可改為拋異常或記錄警告）
            return;
        }
        event.setTraceId(this.traceId);
        event.setLevel(this.currentLevel);
        events.add(event);
    }

    /**
     * 在開頭添加事件（用於 HTTP_IN 等需要在最前面的事件）
     */
    public void addEventAtBeginning(StoryEvent event) {
        if (events.size() >= maxEvents) {
            return;
        }
        event.setTraceId(this.traceId);
        event.setLevel(0); // HTTP_IN 總是在最外層
        events.add(0, event);
    }

    /**
     * 進入章節（增加層級）
     */
    public void enterChapter() {
        currentLevel++;
    }

    /**
     * 離開章節（減少層級）
     */
    public void exitChapter() {
        if (currentLevel > 0) {
            currentLevel--;
        }
    }

    /**
     * 標記失敗
     */
    public void markFailed() {
        this.failed = true;
    }

    /**
     * 完成追蹤
     */
    public void complete() {
        this.endTime = Instant.now();
        this.totalDurationMs = endTime.toEpochMilli() - startTime.toEpochMilli();
    }

    /**
     * 獲取事件數量
     */
    public int getEventCount() {
        return events.size();
    }

    /**
     * 是否為空
     */
    public boolean isEmpty() {
        return events.isEmpty();
    }
}
