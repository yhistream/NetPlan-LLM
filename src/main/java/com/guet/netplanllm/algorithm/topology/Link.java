package com.guet.netplanllm.algorithm.topology;

public record Link(String linkId, String fromDevice, String fromIf, String toDevice, String toIf,
                   int bandwidthMbps, int queueCapacityPackets, int propagationDelayMs, boolean up) {
}