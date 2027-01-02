package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.guet.netplanllm.common.SessionStatus;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("planning_session")
public class PlanningSessionEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String rawText;

    private SessionStatus status;

    @Version
    private Integer version;

    private Integer maxRounds;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}