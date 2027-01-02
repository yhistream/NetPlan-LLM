package com.guet.netplanllm.algorithm.simulation.metrics;

import java.util.Objects;

public record Bottleneck(String linkId, BottleneckReason reason, double utilization,
                         int droppedPackets, double p95QueueDelayMs) {

    public Bottleneck {
        Objects.requireNonNull(linkId, "linkId");
        Objects.requireNonNull(reason, "reason");
        if (!Double.isFinite(utilization) || utilization < 0) {
            throw new IllegalArgumentException("链路利用率必须为非负有限值: " + utilization);
        }
        if (droppedPackets < 0) {
            throw new IllegalArgumentException("丢包数不能为负: " + droppedPackets);
        }
        if (!Double.isFinite(p95QueueDelayMs) || p95QueueDelayMs < 0) {
            throw new IllegalArgumentException("p95 排队时延必须为非负有限值: " + p95QueueDelayMs);
        }
    }
}