package com.insight.storytrace.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 追蹤會話管理器（基於 ThreadLocal）
 */
@Component
public class TraceSessionManager {

    private static final Logger log = LoggerFactory.getLogger(TraceSessionManager.class);

    private static final ThreadLocal<TraceSession> SESSION_HOLDER = new ThreadLocal<>();

    /**
     * 開始追蹤會話
     */
    public TraceSession startSession(String traceId) {
        TraceSession session = new TraceSession(traceId);
        SESSION_HOLDER.set(session);
        log.debug("Started trace session: {}", traceId);
        return session;
    }

    /**
     * 獲取當前會話
     */
    public TraceSession getCurrentSession() {
        return SESSION_HOLDER.get();
    }

    /**
     * 檢查是否正在追蹤
     */
    public boolean isTracing() {
        return SESSION_HOLDER.get() != null;
    }

    /**
     * 添加事件到當前會話
     */
    public void addEvent(StoryEvent event) {
        TraceSession session = getCurrentSession();
        if (session != null) {
            session.addEvent(event);
        }
    }

    /**
     * 進入章節
     */
    public void enterChapter() {
        TraceSession session = getCurrentSession();
        if (session != null) {
            session.enterChapter();
        }
    }

    /**
     * 離開章節
     */
    public void exitChapter() {
        TraceSession session = getCurrentSession();
        if (session != null) {
            session.exitChapter();
        }
    }

    /**
     * 標記失敗
     */
    public void markFailed() {
        TraceSession session = getCurrentSession();
        if (session != null) {
            session.markFailed();
        }
    }

    /**
     * 結束會話並返回
     */
    public TraceSession endSession() {
        TraceSession session = SESSION_HOLDER.get();
        if (session != null) {
            session.complete();
            SESSION_HOLDER.remove();
            log.debug("Ended trace session: {} with {} events",
                session.getTraceId(), session.getEventCount());
        }
        return session;
    }

    /**
     * 清理會話（用於異常處理）
     */
    public void clearSession() {
        SESSION_HOLDER.remove();
    }
}
