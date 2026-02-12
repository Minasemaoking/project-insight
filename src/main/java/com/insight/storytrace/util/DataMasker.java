package com.insight.storytrace.util;

import com.insight.storytrace.config.StoryTraceProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.regex.Pattern;

/**
 * 數據遮罩工具
 */
@Component
@RequiredArgsConstructor
public class DataMasker {

    private final StoryTraceProperties properties;

    // 緩存編譯好的正則表達式
    private volatile List<Pattern> compiledPatterns;

    /**
     * 遮罩敏感數據
     */
    public Object mask(Object value) {
        if (value == null) {
            return null;
        }

        if (value instanceof Map) {
            return maskMap((Map<?, ?>) value);
        } else if (value instanceof Collection) {
            return maskCollection((Collection<?>) value);
        } else if (value instanceof String) {
            return value; // 字串不遮罩（由 key 決定）
        } else {
            return value;
        }
    }

    /**
     * 遮罩 Map
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> maskMap(Map<?, ?> map) {
        if (map == null || map.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String key = String.valueOf(entry.getKey());
            Object value = entry.getValue();

            if (shouldMask(key)) {
                result.put(key, properties.getMask().getMaskChar());
            } else if (value instanceof Map) {
                result.put(key, maskMap((Map<?, ?>) value));
            } else if (value instanceof Collection) {
                result.put(key, maskCollection((Collection<?>) value));
            } else {
                result.put(key, value);
            }
        }
        return result;
    }

    /**
     * 遮罩集合
     */
    public Collection<Object> maskCollection(Collection<?> collection) {
        if (collection == null || collection.isEmpty()) {
            return Collections.emptyList();
        }

        List<Object> result = new ArrayList<>();
        for (Object item : collection) {
            if (item instanceof Map) {
                result.add(maskMap((Map<?, ?>) item));
            } else if (item instanceof Collection) {
                result.add(maskCollection((Collection<?>) item));
            } else {
                result.add(item);
            }
        }
        return result;
    }

    /**
     * 判斷 key 是否需要遮罩
     */
    public boolean shouldMask(String key) {
        if (key == null) {
            return false;
        }

        String lowerKey = key.toLowerCase();

        // 精確匹配
        for (String maskKey : properties.getMask().getKeys()) {
            if (lowerKey.equals(maskKey.toLowerCase())) {
                return true;
            }
        }

        // 正則匹配
        for (Pattern pattern : getCompiledPatterns()) {
            if (pattern.matcher(lowerKey).matches()) {
                return true;
            }
        }

        return false;
    }

    /**
     * 獲取編譯好的正則表達式（懶加載 + 緩存）
     */
    private List<Pattern> getCompiledPatterns() {
        if (compiledPatterns == null) {
            synchronized (this) {
                if (compiledPatterns == null) {
                    List<Pattern> patterns = new ArrayList<>();
                    for (String regex : properties.getMask().getRegex()) {
                        try {
                            patterns.add(Pattern.compile(regex, Pattern.CASE_INSENSITIVE));
                        } catch (Exception e) {
                            // 忽略錯誤的正則表達式
                        }
                    }
                    compiledPatterns = patterns;
                }
            }
        }
        return compiledPatterns;
    }

    /**
     * 遮罩字串（用於直接遮罩敏感字串）
     */
    public String maskString(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        return properties.getMask().getMaskChar();
    }
}
