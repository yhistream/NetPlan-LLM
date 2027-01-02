package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.guet.netplanllm.algorithm.validation.IssueCategory;
import com.guet.netplanllm.algorithm.validation.IssueSource;
import com.guet.netplanllm.algorithm.validation.Severity;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("validation_issue")
public class ValidationIssueEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roundId;

    private IssueSource source;

    private IssueCategory category;

    private Severity severity;

    private String caseId;

    private String location;

    private String message;

    private String evidence;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}