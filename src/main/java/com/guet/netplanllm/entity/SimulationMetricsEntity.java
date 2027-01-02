package com.guet.netplanllm.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.Jackson3TypeHandler;
import com.guet.netplanllm.algorithm.simulation.metrics.Bottleneck;
import com.guet.netplanllm.algorithm.simulation.metrics.CongestionEvent;
import com.guet.netplanllm.algorithm.simulation.metrics.LinkUtilization;
import com.guet.netplanllm.algorithm.simulation.model.TimedHop;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
@TableName(value = "simulation_metrics", autoResultMap = true)
public class SimulationMetricsEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long roundId;

    private String caseId;

    private Boolean passed;

    private Integer totalSent;

    private Integer delivered;

    private Integer dropped;

    private Integer inFlight;

    private Double deliveryRate;

    private Double latencyMinMs;

    private Double latencyAvgMs;

    private Double latencyP95Ms;

    private Double latencyMaxMs;

    private Boolean failureDetailsTruncated;

    @TableField(value = "representative_path_json", typeHandler = Jackson3TypeHandler.class)
    private List<TimedHop> representativePathJson;

    @TableField(value = "link_utilization_json", typeHandler = Jackson3TypeHandler.class)
    private List<LinkUtilization> linkUtilizationJson;

    @TableField(value = "congestion_events_json", typeHandler = Jackson3TypeHandler.class)
    private List<CongestionEvent> congestionEventsJson;

    @TableField(value = "bottlenecks_json", typeHandler = Jackson3TypeHandler.class)
    private List<Bottleneck> bottlenecksJson;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}