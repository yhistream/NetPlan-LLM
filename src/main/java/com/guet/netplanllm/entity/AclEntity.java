package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.guet.netplanllm.algorithm.acl.AclPurpose;
import com.guet.netplanllm.algorithm.acl.Direction;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("acl")
public class AclEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roundId;

    private String name;

    private String device;

    private String iface;

    private Direction direction;

    private AclPurpose purpose;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}