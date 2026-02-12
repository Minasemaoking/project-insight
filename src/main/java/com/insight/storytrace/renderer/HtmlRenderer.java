package com.insight.storytrace.renderer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.insight.storytrace.config.StoryTraceProperties;
import com.insight.storytrace.core.TraceSession;
import freemarker.template.Configuration;
import freemarker.template.Template;
import freemarker.template.TemplateException;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * HTML 渲染器（使用 Freemarker）
 */
@Component
@RequiredArgsConstructor
public class HtmlRenderer {

    private static final Logger log = LoggerFactory.getLogger(HtmlRenderer.class);

    private final Configuration freemarkerConfig;
    private final StoryTraceProperties properties;
    private final ObjectMapper objectMapper;

    private static final DateTimeFormatter FILE_NAME_FORMATTER =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault());

    private static final DateTimeFormatter DISPLAY_FORMATTER =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    /**
     * 渲染追蹤會話為 HTML
     */
    public void render(TraceSession session) {
        try {
            // 確保輸出目錄存在
            Path outputDir = ensureOutputDirectory();

            // 生成 trace HTML
            String traceFileName = generateTraceHtml(session, outputDir);

            // 更新 index HTML
            updateIndexHtml(session, traceFileName, outputDir);

            // 清理舊文件
            cleanupOldTraces(outputDir);

            log.info("Rendered trace report: {}/{}", outputDir, traceFileName);

        } catch (Exception e) {
            log.error("Failed to render HTML report", e);
        }
    }

    /**
     * 生成 trace HTML 文件
     */
    private String generateTraceHtml(TraceSession session, Path outputDir)
        throws IOException, TemplateException {

        String fileName = "trace-" + session.getTraceId() + ".html";
        File outputFile = outputDir.resolve(fileName).toFile();

        // 預處理：將所有事件中的複雜對象轉成 JSON 字符串
        preprocessEvents(session);

        // 計算時間線數據（用於可視化）
        List<TimelineEvent> timelineEvents = buildTimelineData(session);

        Map<String, Object> model = new HashMap<>();
        model.put("session", session);
        model.put("timelineEvents", timelineEvents);
        model.put("objectMapper", objectMapper);
        model.put("displayFormatter", DISPLAY_FORMATTER);
        model.put("generatedAt", Instant.now());

        Template template = freemarkerConfig.getTemplate("trace.ftl");
        try (Writer writer = new FileWriter(outputFile)) {
            template.process(model, writer);
        }

        return fileName;
    }

    /**
     * 預處理事件：將 Map/List 等複雜對象轉成 JSON 字符串
     */
    private void preprocessEvents(TraceSession session) {
        session.getEvents().forEach(event -> {
            if (event.getData() != null) {
                event.setData(convertComplexToString(event.getData()));
            }
            if (event.getDetails() != null) {
                event.setDetails(convertComplexToString(event.getDetails()));
            }
        });
    }

    /**
     * 將 Map 中的複雜值轉成字符串
     */
    private Map<String, Object> convertComplexToString(Map<String, Object> map) {
        Map<String, Object> result = new HashMap<>();
        map.forEach((key, value) -> {
            if (value == null) {
                result.put(key, null);
            } else if (isSimpleType(value)) {
                result.put(key, value);
            } else if ("sourceLocation".equals(key) && value instanceof Map) {
                // ⭐ sourceLocation 保持為 Map，不要轉成 JSON 字符串（方便模板渲染）
                result.put(key, value);
            } else {
                // 複雜對象轉 JSON
                try {
                    result.put(key, objectMapper.writeValueAsString(value));
                } catch (Exception e) {
                    result.put(key, "[Complex Object: " + value.getClass().getSimpleName() + "]");
                }
            }
        });
        return result;
    }

    /**
     * 判斷是否為簡單類型
     */
    private boolean isSimpleType(Object value) {
        return value instanceof String
            || value instanceof Number
            || value instanceof Boolean
            || value instanceof Character;
    }

    /**
     * 更新 index HTML
     */
    private void updateIndexHtml(TraceSession session, String traceFileName, Path outputDir)
        throws IOException, TemplateException {

        File indexFile = outputDir.resolve("index.html").toFile();

        // 讀取現有 trace 列表
        List<TraceMetadata> traces = loadTraceMetadata(outputDir);

        // 添加新 trace
        TraceMetadata newTrace = TraceMetadata.builder()
            .traceId(session.getTraceId())
            .fileName(traceFileName)
            .timestamp(session.getStartTime())
            .path(session.getRequestPath())
            .method(session.getHttpMethod())
            .status(session.getHttpStatus())
            .durationMs(session.getTotalDurationMs())
            .eventCount(session.getEventCount())
            .failed(session.isFailed())
            .build();

        traces.add(0, newTrace); // 最新的在前面

        // 限制數量
        if (traces.size() > properties.getOutput().getMaxTraces()) {
            traces = traces.subList(0, properties.getOutput().getMaxTraces());
        }

        // 渲染 index
        Map<String, Object> model = new HashMap<>();
        model.put("traces", traces);
        model.put("displayFormatter", DISPLAY_FORMATTER);
        model.put("generatedAt", Instant.now());

        Template template = freemarkerConfig.getTemplate("index.ftl");
        try (Writer writer = new FileWriter(indexFile)) {
            template.process(model, writer);
        }
    }

    /**
     * 載入 trace metadata（從現有 HTML 檔案推斷）
     */
    private List<TraceMetadata> loadTraceMetadata(Path outputDir) throws IOException {
        List<TraceMetadata> metadataList = new ArrayList<>();

        File[] files = outputDir.toFile().listFiles((dir, name) ->
            name.startsWith("trace-") && name.endsWith(".html"));

        if (files != null) {
            for (File file : files) {
                // 簡化：從檔名提取 traceId
                String fileName = file.getName();
                String traceId = fileName.substring(6, fileName.length() - 5); // "trace-" = 6, ".html" = 5

                TraceMetadata metadata = TraceMetadata.builder()
                    .traceId(traceId)
                    .fileName(fileName)
                    .timestamp(Instant.ofEpochMilli(file.lastModified()))
                    .build();

                metadataList.add(metadata);
            }
        }

        // 按時間排序（最新在前）
        metadataList.sort(Comparator.comparing(TraceMetadata::getTimestamp).reversed());

        return metadataList;
    }

    /**
     * 清理舊 trace 文件
     */
    private void cleanupOldTraces(Path outputDir) throws IOException {
        File[] files = outputDir.toFile().listFiles((dir, name) ->
            name.startsWith("trace-") && name.endsWith(".html"));

        if (files != null && files.length > properties.getOutput().getMaxTraces()) {
            // 按修改時間排序
            Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());

            // 刪除超過限制的文件
            for (int i = properties.getOutput().getMaxTraces(); i < files.length; i++) {
                boolean deleted = files[i].delete();
                if (deleted) {
                    log.debug("Deleted old trace file: {}", files[i].getName());
                }
            }
        }
    }

    /**
     * 構建時間線數據（用於瀑布圖可視化）
     */
    private List<TimelineEvent> buildTimelineData(TraceSession session) {
        List<TimelineEvent> timeline = new ArrayList<>();

        if (session.getEvents().isEmpty()) {
            return timeline;
        }

        // 獲取 session 開始時間
        Instant sessionStart = session.getStartTime();

        for (int i = 0; i < session.getEvents().size(); i++) {
            var event = session.getEvents().get(i);

            long durationMs = event.getDurationMs() != null ? event.getDurationMs() : 0;
            long eventTimestampMs = event.getTimestamp().toEpochMilli() - sessionStart.toEpochMilli();

            // 計算實際開始時間
            // 對於 Exit 事件，timestamp 是退出時刻，需要減去 durationMs 得到開始時刻
            // 對於其他事件（Enter, SQL, HTTP_CALL 等），timestamp 就是開始時刻
            long startTimeMs;
            boolean isExitEvent = event.getSummary() != null && event.getSummary().startsWith("Exit ");

            if (isExitEvent && durationMs > 0) {
                // Exit 事件：實際開始時間 = 退出時間 - 持續時間
                startTimeMs = eventTimestampMs - durationMs;
            } else {
                // Enter 事件和其他事件：timestamp 就是開始時間
                startTimeMs = eventTimestampMs;
            }

            // 提取源碼位置（如果有）
            String sourceFilePath = null;
            Integer lineNumber = null;
            if (event.getDetails() != null && event.getDetails().get("sourceLocation") instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> loc = (Map<String, Object>) event.getDetails().get("sourceLocation");
                sourceFilePath = (String) loc.get("sourceFilePath");
                lineNumber = (Integer) loc.get("lineNumber");
            }

            TimelineEvent te = TimelineEvent.builder()
                .index(i)
                .type(event.getType().name())
                .title(event.getTitle())
                .summary(event.getSummary())
                .level(event.getLevel())
                .startTimeMs(startTimeMs)
                .durationMs(durationMs)
                .error(event.isError())
                .sourceFilePath(sourceFilePath)
                .lineNumber(lineNumber)
                .build();

            timeline.add(te);
        }

        return timeline;
    }

    /**
     * 確保輸出目錄存在
     */
    private Path ensureOutputDirectory() throws IOException {
        Path outputDir = Paths.get(properties.getOutput().getDir());
        if (!Files.exists(outputDir)) {
            Files.createDirectories(outputDir);
            log.info("Created output directory: {}", outputDir);
        }
        return outputDir;
    }

    /**
     * Trace Metadata（用於 index 頁面）
     */
    @lombok.Data
    @lombok.Builder
    public static class TraceMetadata {
        private String traceId;
        private String fileName;
        private Instant timestamp;
        private String path;
        private String method;
        private Integer status;
        private Long durationMs;
        private Integer eventCount;
        private boolean failed;
    }

    /**
     * Timeline Event（用於瀑布圖可視化）
     */
    @lombok.Data
    @lombok.Builder
    public static class TimelineEvent {
        private int index;              // 事件索引
        private String type;            // 事件類型
        private String title;           // 標題
        private String summary;         // 摘要
        private int level;              // 嵌套層級
        private long startTimeMs;       // 相對開始時間（毫秒）
        private long durationMs;        // 持續時間（毫秒）
        private boolean error;          // 是否錯誤
        private String sourceFilePath;  // 源碼文件路徑
        private Integer lineNumber;     // 源碼行號
    }
}
