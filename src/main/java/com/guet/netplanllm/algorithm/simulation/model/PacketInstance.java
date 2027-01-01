package com.guet.netplanllm.algorithm.simulation.model;

import java.util.Objects;

public record PacketInstance(String packetId, String flowId, int seq, double sendTimeMs,
                             int sizeBytes, int ttl, String srcIp, String dstIp,
                             String protocol, int dstPort) {

    private static final int MAX_PORT = 65535;

    public PacketInstance {
        Objects.requireNonNull(packetId, "packetId");
        Objects.requireNonNull(flowId, "flowId");
        Objects.requireNonNull(srcIp, "srcIp");
        Objects.requireNonNull(dstIp, "dstIp");
        Objects.requireNonNull(protocol, "protocol");
        if (seq < 0) {
            throw new IllegalArgumentException("包序号必须为非负: " + seq);
        }
        if (!Double.isFinite(sendTimeMs) || sendTimeMs < 0) {
            throw new IllegalArgumentException("发送时刻必须为非负有限值: " + sendTimeMs);
        }
        if (sizeBytes < 1) {
            throw new IllegalArgumentException("包长必须为正: " + sizeBytes);
        }
        if (ttl < 1) {
            throw new IllegalArgumentException("TTL 必须为正（递减到 0 即丢弃，不再构造报文）: " + ttl);
        }
        if (dstPort < 0 || dstPort > MAX_PORT) {
            throw new IllegalArgumentException("目的端口必须落在 [0, 65535]: " + dstPort);
        }
    }
}