package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.config.NetplanProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class PromptLoader {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([A-Za-z]+)}}");

    private static final String CLASSPATH_PREFIX = "classpath:";

    private final NetplanProperties properties;

    private final ConcurrentMap<String, String> templateCache = new ConcurrentHashMap<>();

    public PromptLoader(NetplanProperties properties) {
        this.properties = properties;
    }

    public String load(String templateName) {
        return templateCache.computeIfAbsent(templateName, this::readTemplate);
    }

    public String render(String templateName, Map<String, String> variables) {
        String template = load(templateName);
        requireAllPlaceholdersBound(templateName, template, variables);
        String rendered = template;
        for (Map.Entry<String, String> variable : variables.entrySet()) {
            rendered = rendered.replace("{{" + variable.getKey() + "}}", variable.getValue());
        }
        return rendered;
    }

    private String readTemplate(String templateName) {
        String path = templatePath(templateName);
        ClassPathResource resource = new ClassPathResource(path);
        if (!resource.exists()) {
            throw new IllegalStateException("提示词模板不存在: classpath:" + path);
        }
        try (InputStream input = resource.getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("提示词模板读取失败: classpath:" + path, e);
        }
    }

    private String templatePath(String templateName) {
        String directory = properties.promptDir();
        if (directory.startsWith(CLASSPATH_PREFIX)) {
            directory = directory.substring(CLASSPATH_PREFIX.length());
        }
        while (directory.endsWith("/")) {
            directory = directory.substring(0, directory.length() - 1);
        }
        return directory + "/" + templateName;
    }

    private void requireAllPlaceholdersBound(String templateName, String template, Map<String, String> variables) {
        Matcher matcher = PLACEHOLDER.matcher(template);
        while (matcher.find()) {
            String placeholder = matcher.group(1);
            if (!variables.containsKey(placeholder)) {
                throw new IllegalStateException("提示词模板 " + templateName + " 的占位符 " + placeholder + " 未提供取值");
            }
        }
    }
}