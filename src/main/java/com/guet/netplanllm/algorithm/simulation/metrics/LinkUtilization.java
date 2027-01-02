package com.guet.netplanllm.algorithm.simulation.metrics;

import java.util.Objects;

public record LinkUtilization(String linkId, double utilization,
                              int maxQueueLength, int droppedPackets) {

    public LinkUtilization {
        Objects.requireNonNull(linkId, "linkId");
        if (!Double.isFinite(utilization) || utilization < 0) {
            throw new IllegalArgumentException("链路利用率必须为非负有限值: " + utilization);
        }
        if (maxQueueLength < 0) {
            throw new IllegalArgumentException("最大队列长度不能为负: " + maxQueueLength);
        }
        if (droppedPackets < 0) {
            throw new IllegalArgumentException("丢包数不能为负: " + droppedPackets);
        }
    }
}