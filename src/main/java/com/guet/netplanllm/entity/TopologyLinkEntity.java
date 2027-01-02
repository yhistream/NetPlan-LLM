package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("topology_link")
public class TopologyLinkEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roundId;

    private String linkId;

    private String fromDevice;

    private String fromIf;

    private String toDevice;

    private String toIf;

    private Integer bandwidthMbps;

    private Integer queueCapacity;

    private Integer propDelayMs;

    @TableField("`up`")
    private Boolean up;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}