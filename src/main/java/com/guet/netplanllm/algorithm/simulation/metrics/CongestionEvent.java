package com.guet.netplanllm.algorithm.simulation.metrics;

import java.util.Objects;

public record CongestionEvent(String linkId, double startMs, double endMs, int droppedInWindow) {

    public CongestionEvent {
        Objects.requireNonNull(linkId, "linkId");
        if (!Double.isFinite(startMs) || startMs < 0) {
            throw new IllegalArgumentException("拥塞窗口起点必须为非负有限值: " + startMs);
        }
        if (!Double.isFinite(endMs) || endMs < startMs) {
            throw new IllegalArgumentException("拥塞窗口终点不能早于起点: " + endMs + " < " + startMs);
        }
        if (droppedInWindow <= 0) {
            throw new IllegalArgumentException("拥塞窗口内丢包数必须为正: " + droppedInWindow);
        }
    }
}