package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("subnet_allocation")
public class SubnetAllocationEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roundId;

    private String subnetId;

    private String dept;

    private String vlan;

    private Integer prefixLen;

    private String network;

    private String broadcast;

    private String gatewayIp;

    private String firstHostIp;

    private String lastHostIp;

    private Integer capacity;

    private Integer requiredHosts;

    private Double utilization;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}