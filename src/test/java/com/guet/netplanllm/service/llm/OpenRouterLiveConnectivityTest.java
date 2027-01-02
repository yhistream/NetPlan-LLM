package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.addressing.VlsmAllocator;
import com.guet.netplanllm.algorithm.plan.PlanSkeleton;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;
import com.guet.netplanllm.service.LlmClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "OPENROUTER_API_KEY", matches = ".+")
@EnabledIfSystemProperty(named = "netplan.llm.live", matches = "true")
class OpenRouterLiveConnectivityTest {

    private static final String REQUIREMENT = "公司有研发部 100 台主机需要上网，财务部 50 台主机不需要上网。";

    @Autowired
    private LlmClient llmClient;

    @Test
    @Timeout(300)
    @DisplayName("真实供应商完成需求解析与规划生成的结构化输出往返")
    void roundTripsRequirementParsingAndPlanGenerationAgainstLiveProvider() {
        LlmResult<RequirementSpec> parsed = llmClient.parseRequirement(REQUIREMENT);
        RequirementSpec spec = parsed.content();
        assertNotNull(spec);
        assertFalse(spec.departments().isEmpty());
        assertNotNull(parsed.meta().model());

        List<SubnetAllocation> allocations = VlsmAllocator.allocate(
                spec.constraints().addressPool(), spec.departments(), spec.constraints().maxSubnets());
        assertEquals(spec.departments().size() + 1, allocations.size());

        LlmResult<PlanSkeleton> planned = llmClient.generatePlan(spec, allocations);
        assertNotNull(planned.content());
        assertFalse(planned.content().securityAcls().isEmpty());
        assertNotNull(planned.meta().responseDigest());
    }
}