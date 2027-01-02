package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.common.LlmStage;
import com.guet.netplanllm.entity.LlmCallLogEntity;
import com.guet.netplanllm.mapper.LlmCallLogMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LlmCallLogRecorderTest {

    @Test
    @DisplayName("成功调用落库字段与元信息一致")
    void persistsSuccessCallWithFieldsMatchingMeta() {
        LlmCallLogMapper mapper = mock(LlmCallLogMapper.class);
        LlmCallLogRecorder recorder = new LlmCallLogRecorder(mapper);
        LlmCallMeta meta = new LlmCallMeta(LlmStage.PLANNING, "test-model", 11, 7, 18, 123L,
                "a".repeat(64), "b".repeat(64));

        recorder.recordSuccess(42L, meta);

        LlmCallLogEntity saved = capture(mapper);
        assertEquals(42L, saved.getSessionId());
        assertEquals(LlmStage.PLANNING, saved.getStage());
        assertEquals("a".repeat(64), saved.getPromptDigest());
        assertEquals("b".repeat(64), saved.getResponseDigest());
        assertEquals(18, saved.getTokens());
        assertEquals(123L, saved.getLatencyMs());
        assertNull(saved.getError());
    }

    @Test
    @DisplayName("失败调用记录原因并截断到列宽")
    void recordsFailureReasonTruncatedToColumnWidth() {
        LlmCallLogMapper mapper = mock(LlmCallLogMapper.class);
        LlmCallLogRecorder recorder = new LlmCallLogRecorder(mapper);
        String reason = "解析失败：" + "x".repeat(400);
        LlmCallException failure = new LlmCallException(reason, null, LlmStage.REFLECTING, "c".repeat(64));

        recorder.recordFailure(7L, failure);

        LlmCallLogEntity saved = capture(mapper);
        assertEquals(7L, saved.getSessionId());
        assertEquals(LlmStage.REFLECTING, saved.getStage());
        assertEquals("c".repeat(64), saved.getPromptDigest());
        assertEquals("-", saved.getResponseDigest());
        assertEquals(0, saved.getTokens());
        assertEquals(255, saved.getError().length());
        assertEquals(reason.substring(0, 255), saved.getError());
    }

    @Test
    @DisplayName("落库异常不向调用方抛出")
    void persistenceFailureDoesNotPropagateToCaller() {
        LlmCallLogMapper mapper = mock(LlmCallLogMapper.class);
        when(mapper.insert(any(LlmCallLogEntity.class))).thenThrow(new IllegalStateException("数据库不可用"));
        LlmCallLogRecorder recorder = new LlmCallLogRecorder(mapper);
        LlmCallMeta meta = new LlmCallMeta(LlmStage.PARSING, "test-model", 1, 1, 2, 10L,
                "d".repeat(64), "e".repeat(64));

        assertDoesNotThrow(() -> recorder.recordSuccess(1L, meta));
    }

    private static LlmCallLogEntity capture(LlmCallLogMapper mapper) {
        ArgumentCaptor<LlmCallLogEntity> captor = ArgumentCaptor.forClass(LlmCallLogEntity.class);
        verify(mapper).insert(captor.capture());
        return captor.getValue();
    }
}