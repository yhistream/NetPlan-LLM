package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.common.LlmStage;

public class LlmCallException extends RuntimeException {

    private final LlmStage stage;

    private final String promptDigest;

    public LlmCallException(String message, Throwable cause, LlmStage stage, String promptDigest) {
        super(message, cause);
        this.stage = stage;
        this.promptDigest = promptDigest;
    }

    public LlmStage stage() {
        return stage;
    }

    public String promptDigest() {
        return promptDigest;
    }
}