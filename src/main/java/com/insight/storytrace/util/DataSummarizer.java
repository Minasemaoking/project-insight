package com.insight.storytrace.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.insight.storytrace.config.StoryTraceProperties;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * 數據摘要工具
 */
@Component
@RequiredArgsConstructor
public class DataSummarizer {

    private static final Logger log = LoggerFactory.getLogger(DataSummarizer.class);

    private final StoryTraceProperties properties;
    private final DataMasker dataMasker;
    private final ObjectMapper objectMapper;

    // 防止循環引用的追蹤集合
    private static final ThreadLocal<Set<Integer>> VISITED = ThreadLocal.withInitial(HashSet::new);

    /**
     * 摘要任意對象
     */
    public Object summarize(Object value) {
        try {
            VISITED.get().clear();
            return summarizeInternal(value, 0);
        } finally {
            VISITED.remove();
        }
    }

    /**
     * 內部摘要方法（遞歸）
     */
    private Object summarizeInternal(Object value, int depth) {
        if (value == null) {
            return null;
        }

        // 深度限制
        if (depth > properties.getLimits().getMaxJsonDepth()) {
            return "<max-depth-reached>";
        }

        // 基本類型和包裝類（不需要循環引用檢測）
        if (isPrimitive(value)) {
            return value; // 直接返回，不轉字串
        }

        // 字串
        if (value instanceof String) {
            return summarizeString((String) value);
        }

        // 循環引用檢測（只對複雜對象）
        int identityHash = System.identityHashCode(value);
        if (VISITED.get().contains(identityHash)) {
            return "<circular-reference>";
        }
        VISITED.get().add(identityHash);

        try {
            // Map
            if (value instanceof Map) {
                return summarizeMap((Map<?, ?>) value, depth);
            }

            // Collection
            if (value instanceof Collection) {
                return summarizeCollection((Collection<?>) value, depth);
            }

            // 陣列
            if (value.getClass().isArray()) {
                return summarizeArray(value, depth);
            }

            // 其他對象 -> 嘗試轉 JSON
            return summarizeObject(value);

        } finally {
            VISITED.get().remove(identityHash);
        }
    }

    /**
     * 摘要字串
     */
    private String summarizeString(String value) {
        if (value == null) {
            return null;
        }
        int maxLen = properties.getLimits().getMaxStringLen();
        if (value.length() > maxLen) {
            return value.substring(0, maxLen) + "... (" + value.length() + " chars)";
        }
        return value;
    }

    /**
     * 摘要 Map
     */
    private Map<String, Object> summarizeMap(Map<?, ?> map, int depth) {
        if (map == null || map.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<String, Object> result = new LinkedHashMap<>();
        int count = 0;
        int maxItems = properties.getLimits().getMaxCollectionItems();

        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (count >= maxItems) {
                result.put("<truncated>", "... " + (map.size() - count) + " more items");
                break;
            }

            String key = String.valueOf(entry.getKey());
            Object value = entry.getValue();

            // 檢查 key 是否需要遮罩（只檢查 key，不遞歸處理 value）
            if (shouldMaskKey(key)) {
                result.put(key, properties.getMask().getMaskChar());
            } else {
                result.put(key, summarizeInternal(value, depth + 1));
            }

            count++;
        }

        return result;
    }

    /**
     * 摘要集合
     */
    private List<Object> summarizeCollection(Collection<?> collection, int depth) {
        if (collection == null || collection.isEmpty()) {
            return Collections.emptyList();
        }

        List<Object> result = new ArrayList<>();
        int count = 0;
        int maxItems = properties.getLimits().getMaxCollectionItems();

        for (Object item : collection) {
            if (count >= maxItems) {
                result.add("<truncated: ... " + (collection.size() - count) + " more items>");
                break;
            }
            result.add(summarizeInternal(item, depth + 1));
            count++;
        }

        return result;
    }

    /**
     * 摘要陣列
     */
    private List<Object> summarizeArray(Object array, int depth) {
        List<Object> list = new ArrayList<>();
        if (array instanceof Object[]) {
            list = Arrays.asList((Object[]) array);
        } else if (array instanceof int[]) {
            for (int val : (int[]) array) list.add(val);
        } else if (array instanceof long[]) {
            for (long val : (long[]) array) list.add(val);
        } else if (array instanceof double[]) {
            for (double val : (double[]) array) list.add(val);
        } else if (array instanceof boolean[]) {
            for (boolean val : (boolean[]) array) list.add(val);
        }
        // 其他基本類型陣列可類似處理

        return summarizeCollection(list, depth);
    }

    /**
     * 摘要一般對象（嘗試序列化為 JSON）
     */
    private Object summarizeObject(Object value) {
        try {
            String json = objectMapper.writeValueAsString(value);
            return summarizeString(json);
        } catch (JsonProcessingException e) {
            // 無法序列化，返回 toString
            return summarizeString(value.toString());
        }
    }

    /**
     * 判斷是否為基本類型
     */
    private boolean isPrimitive(Object value) {
        return value instanceof Number ||
               value instanceof Boolean ||
               value instanceof Character;
    }

    /**
     * 判斷 key 是否需要遮罩
     */
    private boolean shouldMaskKey(String key) {
        return dataMasker.shouldMask(key);
    }

    /**
     * 摘要 SQL 參數
     */
    public List<Object> summarizeSqlParams(Object[] params) {
        if (params == null || params.length == 0) {
            return Collections.emptyList();
        }

        List<Object> result = new ArrayList<>();
        int maxParams = properties.getLimits().getMaxSqlParams();

        for (int i = 0; i < Math.min(params.length, maxParams); i++) {
            result.add(summarize(params[i]));
        }

        if (params.length > maxParams) {
            result.add("<truncated: ... " + (params.length - maxParams) + " more params>");
        }

        return result;
    }
}
