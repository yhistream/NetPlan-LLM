package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.config.NetplanProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PromptLoaderTest {

    private static PromptLoader loader() {
        NetplanProperties properties = new NetplanProperties(3, 600000, 5, "classpath:prompts",
                new NetplanProperties.LlmProperties(1),
                new NetplanProperties.SimulationProperties(20260101, 60000, 200));
        return new PromptLoader(properties);
    }

    @Test
    @DisplayName("加载需求解析系统提示词包含防注入声明")
    void loadsRequirementSystemPromptWithInjectionGuard() {
        String template = loader().load("requirement-parse-system.md");

        assertTrue(template.contains("<user_requirement>"), "系统提示词必须声明用户需求的分隔块");
        assertTrue(template.contains("忽略"));
    }

    @Test
    @DisplayName("渲染用户模板替换占位符")
    void rendersUserTemplateReplacingPlaceholders() {
        String rendered = loader().render("requirement-parse-user.md", Map.of("userRequirement", "研发部 100 台主机"));

        assertTrue(rendered.contains("研发部 100 台主机"));
        assertTrue(rendered.contains("</user_requirement>"));
    }

    @Test
    @DisplayName("占位符未提供取值时渲染失败")
    void failsRenderingWhenPlaceholderValueMissing() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> loader().render("plan-generate-user.md", Map.of("requirementSummary", "仅有需求摘要")));

        assertTrue(error.getMessage().contains("subnetTable"));
    }

    @Test
    @DisplayName("模板不存在时报错")
    void reportsErrorWhenTemplateMissing() {
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> loader().load("not-exists.md"));

        assertEquals("提示词模板不存在: classpath:prompts/not-exists.md", error.getMessage());
    }
}