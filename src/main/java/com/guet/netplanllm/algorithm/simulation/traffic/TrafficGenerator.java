package com.guet.netplanllm.algorithm.simulation.traffic;

import com.guet.netplanllm.algorithm.simulation.TrafficPattern;
import com.guet.netplanllm.algorithm.simulation.model.Flow;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;

public final class TrafficGenerator {

    private TrafficGenerator() {
    }

    public static List<Double> generate(Flow flow, long seed) {
        Objects.requireNonNull(flow, "flow");
        return switch (flow.pattern()) {
            case CONSTANT_RATE -> constantRate(flow);
            case POISSON -> poisson(flow, seed);
            case BURST -> burst(flow);
        };
    }

    public static void assertParallelFlowsCompatible(TrafficPattern pattern, int parallelFlows) {
        Objects.requireNonNull(pattern, "pattern");
        if (parallelFlows < 1) {
            throw new IllegalArgumentException("并发流数必须至少为 1: " + parallelFlows);
        }
        if (pattern == TrafficPattern.BURST && parallelFlows > 1) {
            throw new IllegalArgumentException("多流并发只允许 CONSTANT_RATE / POISSON，禁止 BURST，"
                    + "否则簇叠加会退化为队列溢出场景: parallelFlows=" + parallelFlows);
        }
    }

    private static int burstSize(Flow flow) {
        return (int) Math.ceil(flow.packetCount() * flow.burstIntensity());
    }

    private static List<Double> constantRate(Flow flow) {
        List<Double> sendTimesMs = new ArrayList<>(flow.packetCount());
        for (int i = 0; i < flow.packetCount(); i++) {
            sendTimesMs.add(flow.startTimeMs() + i * flow.intervalMs());
        }
        return List.copyOf(sendTimesMs);
    }

    private static List<Double> poisson(Flow flow, long seed) {
        Random random = new Random(seed);
        List<Double> sendTimesMs = new ArrayList<>(flow.packetCount());
        double sendTimeMs = flow.startTimeMs();
        for (int i = 0; i < flow.packetCount(); i++) {
            sendTimesMs.add(sendTimeMs);
            double uniform = 1.0 - random.nextDouble();
            sendTimeMs += -Math.log(uniform) * flow.intervalMs();
        }
        return List.copyOf(sendTimesMs);
    }

    private static List<Double> burst(Flow flow) {
        int burstSize = burstSize(flow);
        double clusterPeriodMs = burstSize * flow.intervalMs();
        List<Double> sendTimesMs = new ArrayList<>(flow.packetCount());
        for (int i = 0; i < flow.packetCount(); i++) {
            sendTimesMs.add(flow.startTimeMs() + (i / burstSize) * clusterPeriodMs);
        }
        return List.copyOf(sendTimesMs);
    }
}