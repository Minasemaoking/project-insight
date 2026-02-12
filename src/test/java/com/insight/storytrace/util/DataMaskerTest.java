package com.insight.storytrace.util;

import com.insight.storytrace.config.StoryTraceProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DataMaskerTest {

    private DataMasker dataMasker;
    private StoryTraceProperties properties;

    @BeforeEach
    void setUp() {
        properties = new StoryTraceProperties();
        dataMasker = new DataMasker(properties);
    }

    @Test
    void shouldMaskSensitiveKeys() {
        Map<String, Object> data = new HashMap<>();
        data.put("username", "john");
        data.put("password", "secret123");
        data.put("token", "abc-xyz");

        Map<String, Object> masked = dataMasker.maskMap(data);

        assertEquals("john", masked.get("username"));
        assertEquals("***", masked.get("password"));
        assertEquals("***", masked.get("token"));
    }

    @Test
    void shouldMaskNestedMaps() {
        Map<String, Object> data = new HashMap<>();
        Map<String, Object> nested = new HashMap<>();
        nested.put("apiKey", "secret-key");
        nested.put("value", "normal");
        data.put("config", nested);

        Map<String, Object> masked = dataMasker.maskMap(data);

        @SuppressWarnings("unchecked")
        Map<String, Object> maskedNested = (Map<String, Object>) masked.get("config");
        assertEquals("***", maskedNested.get("apiKey"));
        assertEquals("normal", maskedNested.get("value"));
    }

    @Test
    void shouldHandleNullValues() {
        assertNull(dataMasker.mask(null));
        assertTrue(dataMasker.maskMap(null).isEmpty());
    }
}
