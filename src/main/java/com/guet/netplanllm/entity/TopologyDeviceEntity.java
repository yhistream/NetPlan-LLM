package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.guet.netplanllm.algorithm.topology.DeviceType;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("topology_device")
public class TopologyDeviceEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roundId;

    private String deviceId;

    private DeviceType type;

    private String name;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}