package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.guet.netplanllm.algorithm.routing.RouteSource;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("routing_entry")
public class RoutingEntryEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roundId;

    private String deviceId;

    private String dest;

    private Integer prefixLen;

    private String nextHop;

    private String outInterface;

    private Integer metric;

    private RouteSource source;

    private Integer areaId;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}