package com.guet.netplanllm.algorithm.simulation.event;

import java.util.Objects;

public record ScheduledEvent(double timeMs, long seq, SimEvent event) implements Comparable<ScheduledEvent> {

    public ScheduledEvent {
        Objects.requireNonNull(event, "event");
        if (!Double.isFinite(timeMs) || timeMs < 0) {
            throw new IllegalArgumentException("事件时刻必须为非负有限值: " + timeMs);
        }
        if (seq < 0) {
            throw new IllegalArgumentException("事件序号必须为非负: " + seq);
        }
    }

    @Override
    public int compareTo(ScheduledEvent other) {
        int byTime = Double.compare(timeMs, other.timeMs);
        return byTime != 0 ? byTime : Long.compare(seq, other.seq);
    }
}