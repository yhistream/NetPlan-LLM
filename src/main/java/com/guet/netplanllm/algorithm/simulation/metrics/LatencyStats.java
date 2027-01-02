package com.guet.netplanllm.algorithm.simulation.metrics;

public record LatencyStats(double minMs, double avgMs, double p95Ms, double maxMs) {

    public LatencyStats {
        requireNonNegative(minMs, "最小时延");
        requireNonNegative(avgMs, "平均时延");
        requireNonNegative(p95Ms, "p95 时延");
        requireNonNegative(maxMs, "最大时延");
    }

    public static LatencyStats empty() {
        return new LatencyStats(0.0, 0.0, 0.0, 0.0);
    }

    private static void requireNonNegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0) {
            throw new IllegalArgumentException(name + "必须为非负有限值: " + value);
        }
    }
}