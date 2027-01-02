package com.guet.netplanllm.algorithm.simulation.event;

import java.util.Objects;

public record PacketArrive(String packetId, String deviceId, double timeMs) implements SimEvent {

    public PacketArrive {
        Objects.requireNonNull(packetId, "packetId");
        Objects.requireNonNull(deviceId, "deviceId");
        if (!Double.isFinite(timeMs) || timeMs < 0) {
            throw new IllegalArgumentException("事件时刻必须为非负有限值: " + timeMs);
        }
    }
}