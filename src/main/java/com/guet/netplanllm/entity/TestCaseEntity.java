package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.guet.netplanllm.algorithm.simulation.TrafficPattern;
import com.guet.netplanllm.algorithm.simulation.testcase.Expectation;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("test_case")
public class TestCaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roundId;

    private String caseId;

    private String srcDept;

    private String dstDept;

    private String srcIp;

    private String dstIp;

    private String protocol;

    private Integer dstPort;

    private Integer packetCount;

    private Integer packetSize;

    private Double startTimeMs;

    private Double intervalMs;

    private TrafficPattern trafficPattern;

    private Double burstIntensity;

    private Integer parallelFlows;

    private Expectation expectation;

    private String purpose;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}