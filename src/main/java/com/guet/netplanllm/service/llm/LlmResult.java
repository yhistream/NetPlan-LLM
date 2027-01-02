package com.guet.netplanllm.service.llm;

public record LlmResult<T>(T content, LlmCallMeta meta) {
}