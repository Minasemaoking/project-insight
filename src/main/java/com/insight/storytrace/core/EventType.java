package com.insight.storytrace.core;

/**
 * 事件類型枚舉
 */
public enum EventType {
    /**
     * HTTP 請求進入
     */
    HTTP_IN,

    /**
     * HTTP 請求離開
     */
    HTTP_OUT,

    /**
     * 章節邊界（Controller/Service 方法）
     */
    CHAPTER,

    /**
     * SQL 查詢事件
     */
    SQL_QUERY,

    /**
     * SQL 更新事件
     */
    SQL_UPDATE,

    /**
     * MongoDB 查詢事件
     */
    MONGO_QUERY,

    /**
     * MongoDB 更新事件
     */
    MONGO_UPDATE,

    /**
     * Redis 查詢事件
     */
    REDIS_QUERY,

    /**
     * Redis 更新事件
     */
    REDIS_UPDATE,

    /**
     * 外部 HTTP 呼叫
     */
    HTTP_CALL,

    /**
     * 錯誤事件
     */
    ERROR,

    /**
     * 註記事件
     */
    NOTE
}
