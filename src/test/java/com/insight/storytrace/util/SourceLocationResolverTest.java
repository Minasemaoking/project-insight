package com.insight.storytrace.util;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 测试 SourceLocationResolver
 */
class SourceLocationResolverTest {

    @Test
    void testGetMethodLineNumber() {
        // 使用实际的项目路径测试
        String projectPath = "/Users/Timothy/IdeaProjects/gemini";
        SourceLocationResolver resolver = new SourceLocationResolver(projectPath);

        // 测试 FacebookController.createMessageCampaign 方法
        Integer lineNumber = resolver.getMethodLineNumber(
            "ai.omnichat.controller.FacebookController",
            "createMessageCampaign"
        );

        assertNotNull(lineNumber, "Should find method line number");
        assertTrue(lineNumber > 0, "Line number should be positive");
        System.out.println("Found createMessageCampaign at line: " + lineNumber);
    }

    @Test
    void testGetSourceFilePath() {
        String projectPath = "/Users/Timothy/IdeaProjects/gemini";
        SourceLocationResolver resolver = new SourceLocationResolver(projectPath);

        String filePath = resolver.getSourceFilePath("ai.omnichat.controller.FacebookController");

        assertNotNull(filePath, "Should find source file path");
        assertTrue(filePath.contains("FacebookController.java"), "Path should contain file name");
        System.out.println("Source file path: " + filePath);
    }

    @Test
    void testMethodNotFound() {
        String projectPath = "/Users/Timothy/IdeaProjects/gemini";
        SourceLocationResolver resolver = new SourceLocationResolver(projectPath);

        Integer lineNumber = resolver.getMethodLineNumber(
            "ai.omnichat.controller.FacebookController",
            "nonExistentMethod"
        );

        assertNull(lineNumber, "Should return null for non-existent method");
    }

    @Test
    void testNullProjectPath() {
        SourceLocationResolver resolver = new SourceLocationResolver(null);

        Integer lineNumber = resolver.getMethodLineNumber(
            "ai.omnichat.controller.FacebookController",
            "createMessageCampaign"
        );

        assertNull(lineNumber, "Should return null when project path is null");
    }
}
