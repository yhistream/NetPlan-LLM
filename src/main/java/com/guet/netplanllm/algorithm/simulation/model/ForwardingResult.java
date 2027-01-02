package com.guet.netplanllm.algorithm.simulation.model;

import com.guet.netplanllm.algorithm.topology.DropReason;

import java.util.List;
import java.util.Objects;

public record ForwardingResult(PacketInstance packet, boolean delivered,
                               String droppedAtDevice, DropReason dropReason,
                               double dropTimeMs, List<TimedHop> hops) {

    public ForwardingResult {
        Objects.requireNonNull(packet, "packet");
        hops = List.copyOf(hops);
        if (!Double.isFinite(dropTimeMs) || dropTimeMs < 0) {
            throw new IllegalArgumentException("丢包时刻必须为非负有限值: " + dropTimeMs);
        }
        if (delivered && dropReason != null) {
            throw new IllegalArgumentException("送达的报文不能同时带丢包原因: " + dropReason);
        }
        if (!delivered && dropReason == null) {
            throw new IllegalArgumentException("未送达的报文必须给出丢包原因");
        }
    }
}