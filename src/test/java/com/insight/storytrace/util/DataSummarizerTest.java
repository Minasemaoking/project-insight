package com.insight.storytrace.util;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.insight.storytrace.config.StoryTraceProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class DataSummarizerTest {

    private DataSummarizer dataSummarizer;
    private StoryTraceProperties properties;

    @BeforeEach
    void setUp() {
        properties = new StoryTraceProperties();
        DataMasker dataMasker = new DataMasker(properties);
        ObjectMapper objectMapper = new ObjectMapper();
        dataSummarizer = new DataSummarizer(properties, dataMasker, objectMapper);
    }

    @Test
    void shouldTruncateLongStrings() {
        properties.getLimits().setMaxStringLen(10);
        String longString = "This is a very long string that should be truncated";

        Object result = dataSummarizer.summarize(longString);

        assertTrue(result.toString().contains("..."));
        assertTrue(result.toString().contains("chars"));
    }

    @Test
    void shouldLimitCollectionSize() {
        properties.getLimits().setMaxCollectionItems(3);

        List<Integer> list = Arrays.asList(1, 2, 3, 4, 5, 6, 7, 8);

        @SuppressWarnings("unchecked")
        List<Object> result = (List<Object>) dataSummarizer.summarize(list);

        assertTrue(result.size() <= 4); // 3 items + truncation message
        assertTrue(result.toString().contains("truncated") || result.size() == 3);
    }

    @Test
    void shouldHandleCircularReferences() {
        Map<String, Object> map = new HashMap<>();
        map.put("self", map); // 循環引用

        Object result = dataSummarizer.summarize(map);

        assertNotNull(result);
        assertTrue(result.toString().contains("circular") ||
                  result instanceof Map);
    }

    @Test
    void shouldSummarizeSqlParams() {
        Object[] params = {"user1", 123, true, "value4", "value5"};

        List<Object> result = dataSummarizer.summarizeSqlParams(params);

        assertEquals(5, result.size());
        assertEquals("user1", result.get(0));
        assertEquals(123, result.get(1));
        assertEquals(true, result.get(2));
    }
}
