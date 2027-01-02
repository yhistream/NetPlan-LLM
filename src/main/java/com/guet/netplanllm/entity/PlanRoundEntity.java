package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.Jackson3TypeHandler;
import com.guet.netplanllm.algorithm.plan.NetworkPlan;
import com.guet.netplanllm.common.RoundOutcome;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName(value = "plan_round", autoResultMap = true)
public class PlanRoundEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long sessionId;

    private Integer roundNo;

    @TableField(value = "plan_json", typeHandler = Jackson3TypeHandler.class)
    private NetworkPlan planJson;

    private RoundOutcome outcome;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}