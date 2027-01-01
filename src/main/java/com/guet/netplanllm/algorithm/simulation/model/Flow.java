package com.guet.netplanllm.algorithm.simulation.model;

import com.guet.netplanllm.algorithm.simulation.TrafficPattern;

import java.util.Objects;

public record Flow(String flowId, String caseId, String srcIp, String dstIp,
                   String protocol, int dstPort, int packetCount, int packetSizeBytes,
                   double startTimeMs, double intervalMs, TrafficPattern pattern,
                   double burstIntensity) {

    private static final int MAX_PORT = 65535;

    public Flow {
        Objects.requireNonNull(flowId, "flowId");
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(srcIp, "srcIp");
        Objects.requireNonNull(dstIp, "dstIp");
        Objects.requireNonNull(protocol, "protocol");
        Objects.requireNonNull(pattern, "pattern");
        if (dstPort < 0 || dstPort > MAX_PORT) {
            throw new IllegalArgumentException("目的端口必须落在 [0, 65535]: " + dstPort);
        }
        if (packetCount < 1) {
            throw new IllegalArgumentException("发包数必须为正: " + packetCount);
        }
        if (packetSizeBytes < 1) {
            throw new IllegalArgumentException("包长必须为正: " + packetSizeBytes);
        }
        if (!Double.isFinite(startTimeMs) || startTimeMs < 0) {
            throw new IllegalArgumentException("起始时刻必须为非负有限值: " + startTimeMs);
        }
        if (!Double.isFinite(intervalMs) || intervalMs <= 0) {
            throw new IllegalArgumentException("包间隔必须为正有限值: " + intervalMs);
        }
        if (pattern == TrafficPattern.BURST
                && (!Double.isFinite(burstIntensity) || burstIntensity <= 0 || burstIntensity > 1)) {
            throw new IllegalArgumentException("BURST 的突发强度必须落在 (0, 1]: " + burstIntensity);
        }
    }
}