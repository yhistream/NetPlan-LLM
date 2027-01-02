package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.Jackson3TypeHandler;
import com.guet.netplanllm.algorithm.simulation.model.TimedHop;
import com.guet.netplanllm.algorithm.topology.DropReason;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@TableName(value = "simulation_result", autoResultMap = true)
public class SimulationResultEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roundId;

    private String caseId;

    private String packetId;

    private Integer seq;

    private DropReason dropReason;

    private String dropDevice;

    private Double dropTimeMs;

    @TableField(value = "hops_json", typeHandler = Jackson3TypeHandler.class)
    private List<TimedHop> hopsJson;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}