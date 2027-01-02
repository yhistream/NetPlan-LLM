package com.guet.netplanllm.service;

import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.plan.PlanSkeleton;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;
import com.guet.netplanllm.service.llm.LlmResult;

import java.util.List;

public interface LlmClient {

    LlmResult<RequirementSpec> parseRequirement(String rawText);

    LlmResult<PlanSkeleton> generatePlan(RequirementSpec requirement, List<SubnetAllocation> subnets);
}