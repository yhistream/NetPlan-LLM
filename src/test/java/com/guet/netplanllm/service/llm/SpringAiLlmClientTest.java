package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.plan.PlanSkeleton;
import com.guet.netplanllm.algorithm.requirement.Department;
import com.guet.netplanllm.algorithm.requirement.NetworkConstraints;
import com.guet.netplanllm.algorithm.requirement.Redundancy;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;
import com.guet.netplanllm.common.LlmStage;
import com.guet.netplanllm.config.NetplanProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpringAiLlmClientTest {

    private static final String VALID_REQUIREMENT_JSON = """
            {
              "departments": [{"name": "研发部", "hostCount": 100, "internetAccess": true}],
              "interconnects": [],
              "isolations": [],
              "constraints": {"addressPool": "10.0.0.0/16", "maxSubnets": 5,
                              "redundancy": "NONE", "maxLatencyMs": 0, "linkProvisioningFactor": 1.25}
            }
            """;

    private static final String VALID_PLAN_JSON = """
            {
              "designNotes": "研发部默认拒绝",
              "securityAcls": [{"name": "SEC-研发部", "deptName": "研发部", "direction": "IN",
                                "rules": [{"action": "DENY", "protocol": "ip", "srcDept": "研发部",
                                           "dstDept": "ANY", "description": "默认拒绝"}]}],
              "linkProposals": []
            }
            """;

    @Test
    @DisplayName("需求解析成功时返回映射结果与调用元信息")
    void parsesRequirementIntoSpecWithCallMeta() {
        ScriptedChatModel model = new ScriptedChatModel(List.of(VALID_REQUIREMENT_JSON));
        SpringAiLlmClient client = client(model, 1);

        var result = client.parseRequirement("研发部 100 台主机，需要上网");

        RequirementSpec spec = result.content();
        assertEquals("研发部 100 台主机，需要上网", spec.rawText());
        assertEquals(new Department("研发部", 100, true), spec.departments().get(0));
        assertEquals(Redundancy.NONE, spec.constraints().redundancy());
        LlmCallMeta meta = result.meta();
        assertEquals(LlmStage.PARSING, meta.stage());
        assertEquals("test-model", meta.model());
        assertEquals(11, meta.promptTokens());
        assertEquals(7, meta.completionTokens());
        assertEquals(18, meta.totalTokens());
        assertEquals(64, meta.promptDigest().length());
        assertEquals(64, meta.responseDigest().length());
        assertTrue(meta.latencyMs() >= 0);
        assertEquals(1, model.callCount());
    }

    @Test
    @DisplayName("首次输出不可解析时重试并附带错误提示")
    void retriesWithErrorHintWhenFirstOutputUnparsable() {
        ScriptedChatModel model = new ScriptedChatModel(List.of("这不是 JSON", VALID_REQUIREMENT_JSON));
        SpringAiLlmClient client = client(model, 1);

        var result = client.parseRequirement("研发部 100 台主机");

        assertEquals(1, result.content().departments().size());
        assertEquals(2, model.callCount());
        assertTrue(model.lastPrompt().contains("上一次输出未能按约定解析"));
    }

    @Test
    @DisplayName("重试后仍不可解析时抛出调用异常")
    void throwsCallExceptionWhenRetryStillUnparsable() {
        ScriptedChatModel model = new ScriptedChatModel(List.of("坏输出", "还是坏输出"));
        SpringAiLlmClient client = client(model, 1);

        LlmCallException error = assertThrows(LlmCallException.class,
                () -> client.parseRequirement("研发部 100 台主机"));

        assertTrue(error.getMessage().contains("PARSING"));
        assertEquals(LlmStage.PARSING, error.stage());
        assertEquals(64, error.promptDigest().length());
        assertEquals(2, model.callCount());
    }

    @Test
    @DisplayName("空需求原文直接拒绝且不调用模型")
    void rejectsBlankRawTextWithoutCallingModel() {
        ScriptedChatModel model = new ScriptedChatModel(List.of(VALID_REQUIREMENT_JSON));
        SpringAiLlmClient client = client(model, 1);

        assertThrows(IllegalArgumentException.class, () -> client.parseRequirement("  "));
        assertEquals(0, model.callCount());
    }

    @Test
    @DisplayName("规划生成把部门名解析为子网CIDR")
    void resolvesDepartmentNameToSubnetCidrInPlan() {
        ScriptedChatModel model = new ScriptedChatModel(List.of(VALID_PLAN_JSON));
        SpringAiLlmClient client = client(model, 1);
        RequirementSpec spec = new RequirementSpec("研发部 100 台主机",
                List.of(new Department("研发部", 100, false)), List.of(), List.of(),
                new NetworkConstraints("10.0.0.0/16", 5, Redundancy.NONE, 0, 1.25));

        PlanSkeleton skeleton = client.generatePlan(spec, List.of(subnet())).content();

        assertEquals("研发部默认拒绝", skeleton.designNotes());
        assertEquals("10.0.0.0/25", skeleton.securityAcls().get(0).rules().get(0).srcCidr());
        assertEquals(0, skeleton.linkProposals().size());
        assertTrue(model.lastPrompt().contains("研发部 | SUBNET-VLAN10 | 10.0.0.0/25"));
    }

    @Test
    @DisplayName("缺少ChatModel时给出明确异常")
    void reportsExplicitFailureWhenChatModelMissing() {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        SpringAiLlmClient client = new SpringAiLlmClient(beanFactory.getBeanProvider(ChatModel.class),
                loader(), properties(1));

        LlmCallException error = assertThrows(LlmCallException.class,
                () -> client.parseRequirement("研发部 100 台主机"));

        assertTrue(error.getMessage().contains("ChatModel"));
        assertEquals(LlmStage.PARSING, error.stage());
    }

    private static SpringAiLlmClient client(ChatModel model, int maxRetries) {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        beanFactory.registerSingleton("chatModel", model);
        return new SpringAiLlmClient(beanFactory.getBeanProvider(ChatModel.class),
                loader(), properties(maxRetries));
    }

    private static PromptLoader loader() {
        return new PromptLoader(properties(1));
    }

    private static NetplanProperties properties(int maxRetries) {
        return new NetplanProperties(3, 600000, 5, "classpath:prompts",
                new NetplanProperties.LlmProperties(maxRetries),
                new NetplanProperties.SimulationProperties(20260101, 60000, 200));
    }

    private static SubnetAllocation subnet() {
        return new SubnetAllocation("研发部", "VLAN10", "SUBNET-VLAN10", 25, "10.0.0.0",
                "10.0.0.127", "10.0.0.1", "10.0.0.2", "10.0.0.126", 126, 100, 0.79);
    }

    private static final class ScriptedChatModel implements ChatModel {

        private final List<String> scripts;

        private final List<String> prompts = new ArrayList<>();

        private int calls;

        private ScriptedChatModel(List<String> scripts) {
            this.scripts = List.copyOf(scripts);
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt.getContents());
            int index = Math.min(calls, scripts.size() - 1);
            calls++;
            ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                    .model("test-model")
                    .usage(new DefaultUsage(11, 7))
                    .build();
            return new ChatResponse(List.of(new Generation(new AssistantMessage(scripts.get(index)))), metadata);
        }

        @Override
        public ChatOptions getDefaultOptions() {
            return ChatOptions.builder().build();
        }

        private int callCount() {
            return calls;
        }

        private String lastPrompt() {
            return prompts.get(prompts.size() - 1);
        }
    }
}