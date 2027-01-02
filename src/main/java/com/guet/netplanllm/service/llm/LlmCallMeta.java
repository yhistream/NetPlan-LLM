package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.common.LlmStage;

public record LlmCallMeta(LlmStage stage, String model, int promptTokens, int completionTokens,
                          int totalTokens, long latencyMs, String promptDigest, String responseDigest) {
}