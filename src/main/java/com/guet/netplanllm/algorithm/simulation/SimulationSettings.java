package com.guet.netplanllm.algorithm.simulation;

public record SimulationSettings(int maxSimTimeMs, int maxFailureDetails, int maxLatencyMs) {

    public SimulationSettings {
        if (maxSimTimeMs <= 0) {
            throw new IllegalArgumentException("仿真时长上限必须为正: " + maxSimTimeMs);
        }
        if (maxFailureDetails < 0) {
            throw new IllegalArgumentException("失败明细上限不能为负: " + maxFailureDetails);
        }
        if (maxLatencyMs < 0) {
            throw new IllegalArgumentException("时延 SLA 不能为负: " + maxLatencyMs);
        }
    }
}