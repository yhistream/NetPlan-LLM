package com.guet.netplanllm.algorithm.simulation.event;

import java.util.Objects;

public record FlowStart(String flowId, double timeMs) implements SimEvent {

    public FlowStart {
        Objects.requireNonNull(flowId, "flowId");
        if (!Double.isFinite(timeMs) || timeMs < 0) {
            throw new IllegalArgumentException("事件时刻必须为非负有限值: " + timeMs);
        }
    }
}