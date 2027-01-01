package com.guet.netplanllm.algorithm.simulation.testcase;

import com.guet.netplanllm.algorithm.simulation.TrafficPattern;

import java.util.Objects;

public record TestCase(String caseId, String srcDept, String dstDept, String srcIp, String dstIp,
                       String protocol, int dstPort, int packetCount, int packetSizeBytes,
                       double startTimeMs, double intervalMs, TrafficPattern pattern,
                       double burstIntensity, int parallelFlows, Expectation expectation, String purpose) {

    private static final int MAX_PORT = 65535;

    public TestCase {
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(srcDept, "srcDept");
        Objects.requireNonNull(dstDept, "dstDept");
        Objects.requireNonNull(srcIp, "srcIp");
        Objects.requireNonNull(dstIp, "dstIp");
        Objects.requireNonNull(protocol, "protocol");
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(expectation, "expectation");
        Objects.requireNonNull(purpose, "purpose");
        if (caseId.isBlank()) {
            throw new IllegalArgumentException("用例编号不能为空");
        }
        if (protocol.isBlank()) {
            throw new IllegalArgumentException("协议不能为空: " + caseId);
        }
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
        if (parallelFlows < 1) {
            throw new IllegalArgumentException("并发流数必须为正: " + parallelFlows);
        }
        if (pattern == TrafficPattern.BURST) {
            if (!Double.isFinite(burstIntensity) || burstIntensity <= 0 || burstIntensity > 1) {
                throw new IllegalArgumentException("BURST 的突发强度必须落在 (0, 1]: " + burstIntensity);
            }
            if (parallelFlows > 1) {
                throw new IllegalArgumentException("并发流数大于 1 的用例禁止 BURST（簇叠加会退化成队列溢出）: "
                        + caseId);
            }
        }
    }
}