package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.guet.netplanllm.common.LlmStage;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("llm_call_log")
public class LlmCallLogEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long sessionId;

    private LlmStage stage;

    private String promptDigest;

    private String responseDigest;

    private Integer tokens;

    private Long latencyMs;

    private String error;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}