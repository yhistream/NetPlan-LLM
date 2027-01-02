package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.guet.netplanllm.algorithm.acl.AclAction;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("acl_rule")
public class AclRuleEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long aclId;

    private Integer seq;

    private AclAction action;

    private String protocol;

    private String src;

    private String dst;

    private String port;

    private String description;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}