package com.insight.storytrace.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 源码位置解析器 - 通过解析源文件获取方法行号
 */
public class SourceLocationResolver {

    private static final Logger log = LoggerFactory.getLogger(SourceLocationResolver.class);

    private final String projectPath;

    public SourceLocationResolver(String projectPath) {
        this.projectPath = projectPath;
    }

    /**
     * 获取方法的行号
     *
     * @param className  完整类名 (如 ai.omnichat.controller.FacebookController)
     * @param methodName 方法名
     * @return 行号，如果找不到返回 null
     */
    public Integer getMethodLineNumber(String className, String methodName) {
        if (projectPath == null || projectPath.isEmpty()) {
            return null;
        }

        try {
            // 构建源文件路径
            String relativeFilePath = className.replace('.', '/') + ".java";
            File sourceFile = new File(projectPath, "src/main/java/" + relativeFilePath);

            if (!sourceFile.exists()) {
                log.debug("Source file not found: {}", sourceFile.getAbsolutePath());
                return null;
            }

            return findMethodLineNumber(sourceFile, methodName);

        } catch (Exception e) {
            log.debug("Failed to get method line number for {}.{}", className, methodName, e);
            return null;
        }
    }

    /**
     * 在源文件中查找方法定义的行号
     */
    private Integer findMethodLineNumber(File sourceFile, String methodName) throws Exception {
        // 正则匹配方法定义：
        // public/private/protected/static/final等修饰符 + 返回类型 + 方法名 + (
        Pattern methodPattern = Pattern.compile(
            "^\\s*(public|private|protected|static|final|synchronized|native|abstract|strictfp|\\s)*" + // 修饰符
            "\\s+\\S+\\s+" +  // 返回类型
            Pattern.quote(methodName) + "\\s*\\(",  // 方法名 + (
            Pattern.MULTILINE
        );

        try (BufferedReader reader = new BufferedReader(new FileReader(sourceFile))) {
            String line;
            int lineNumber = 0;

            while ((line = reader.readLine()) != null) {
                lineNumber++;

                Matcher matcher = methodPattern.matcher(line);
                if (matcher.find()) {
                    log.debug("Found method {} at line {} in {}", methodName, lineNumber, sourceFile.getName());
                    return lineNumber;
                }
            }
        }

        log.debug("Method {} not found in {}", methodName, sourceFile.getName());
        return null;
    }

    /**
     * 获取完整的源文件路径
     */
    public String getSourceFilePath(String className) {
        if (projectPath == null || projectPath.isEmpty()) {
            return null;
        }

        String relativeFilePath = className.replace('.', '/') + ".java";
        File sourceFile = new File(projectPath, "src/main/java/" + relativeFilePath);

        if (sourceFile.exists()) {
            return sourceFile.getAbsolutePath();
        }

        return null;
    }
}
