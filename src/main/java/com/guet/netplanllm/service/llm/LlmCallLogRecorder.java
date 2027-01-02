package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.entity.LlmCallLogEntity;
import com.guet.netplanllm.mapper.LlmCallLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class LlmCallLogRecorder {

    private static final Logger log = LoggerFactory.getLogger(LlmCallLogRecorder.class);

    private static final int ERROR_MAX_LENGTH = 255;

    private static final String ABSENT_DIGEST = "-";

    private final LlmCallLogMapper llmCallLogMapper;

    public LlmCallLogRecorder(LlmCallLogMapper llmCallLogMapper) {
        this.llmCallLogMapper = llmCallLogMapper;
    }

    public void recordSuccess(long sessionId, LlmCallMeta meta) {
        LlmCallLogEntity entity = new LlmCallLogEntity();
        entity.setSessionId(sessionId);
        entity.setStage(meta.stage());
        entity.setPromptDigest(meta.promptDigest());
        entity.setResponseDigest(meta.responseDigest());
        entity.setTokens(meta.totalTokens());
        entity.setLatencyMs(meta.latencyMs());
        persist(entity);
    }

    public void recordFailure(long sessionId, LlmCallException failure) {
        LlmCallLogEntity entity = new LlmCallLogEntity();
        entity.setSessionId(sessionId);
        entity.setStage(failure.stage());
        entity.setPromptDigest(failure.promptDigest());
        entity.setResponseDigest(ABSENT_DIGEST);
        entity.setTokens(0);
        entity.setLatencyMs(0L);
        entity.setError(truncate(failure.getMessage()));
        persist(entity);
    }

    private void persist(LlmCallLogEntity entity) {
        try {
            llmCallLogMapper.insert(entity);
        } catch (RuntimeException e) {
            log.warn("LLM 调用日志落库失败（会话 {}，阶段 {}）：{}", entity.getSessionId(), entity.getStage(),
                    e.getMessage());
        }
    }

    private static String truncate(String error) {
        String text = error == null || error.isBlank() ? "未知失败原因" : error;
        return text.length() <= ERROR_MAX_LENGTH ? text : text.substring(0, ERROR_MAX_LENGTH);
    }
}