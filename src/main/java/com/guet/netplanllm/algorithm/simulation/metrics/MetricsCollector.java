package com.guet.netplanllm.algorithm.simulation.metrics;

import com.guet.netplanllm.algorithm.simulation.SimulationConstants;
import com.guet.netplanllm.algorithm.simulation.model.LinkQueue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class MetricsCollector {

    private MetricsCollector() {
    }

    public static LatencyStats latencyStats(List<Double> latenciesMs) {
        Objects.requireNonNull(latenciesMs, "latenciesMs");
        if (latenciesMs.isEmpty()) {
            return LatencyStats.empty();
        }
        List<Double> sorted = sortedCopy(latenciesMs);
        double sum = 0.0;
        for (double latency : sorted) {
            sum += latency;
        }
        return new LatencyStats(sorted.getFirst(), sum / sorted.size(),
                p95(sorted), sorted.getLast());
    }

    public static double p95(List<Double> samplesMs) {
        Objects.requireNonNull(samplesMs, "samplesMs");
        if (samplesMs.isEmpty()) {
            return 0.0;
        }
        List<Double> sorted = sortedCopy(samplesMs);
        int rank = (int) Math.ceil(SimulationConstants.P95_PERCENTILE * sorted.size());
        return sorted.get(Math.max(rank - 1, 0));
    }

    public static List<LinkUtilization> linkUtilizations(List<LinkQueue> queues, double simDurationMs) {
        Objects.requireNonNull(queues, "queues");
        if (!Double.isFinite(simDurationMs) || simDurationMs < 0) {
            throw new IllegalArgumentException("仿真时长必须为非负有限值: " + simDurationMs);
        }
        List<LinkQueue> ordered = new ArrayList<>(queues);
        ordered.sort(Comparator.comparing(LinkQueue::linkId));
        List<LinkUtilization> utilizations = new ArrayList<>(ordered.size());
        for (LinkQueue queue : ordered) {
            double utilization = simDurationMs > 0 ? queue.busyTimeMs() / simDurationMs : 0.0;
            utilizations.add(new LinkUtilization(queue.linkId(), utilization,
                    queue.maxQueueLength(), queue.droppedPackets()));
        }
        return List.copyOf(utilizations);
    }

    public static List<CongestionEvent> congestionEvents(Map<String, List<Double>> dropTimesByLink) {
        Objects.requireNonNull(dropTimesByLink, "dropTimesByLink");
        List<CongestionEvent> events = new ArrayList<>();
        for (String linkId : sortedKeys(dropTimesByLink)) {
            List<Double> dropTimes = sortedCopy(dropTimesByLink.get(linkId));
            if (dropTimes.isEmpty()) {
                continue;
            }
            double windowStart = dropTimes.getFirst();
            double windowEnd = windowStart;
            int droppedInWindow = 1;
            for (int i = 1; i < dropTimes.size(); i++) {
                double dropTime = dropTimes.get(i);
                if (dropTime - windowEnd <= SimulationConstants.CONGESTION_WINDOW_GAP_MS) {
                    windowEnd = dropTime;
                    droppedInWindow++;
                } else {
                    events.add(new CongestionEvent(linkId, windowStart, windowEnd, droppedInWindow));
                    windowStart = dropTime;
                    windowEnd = dropTime;
                    droppedInWindow = 1;
                }
            }
            events.add(new CongestionEvent(linkId, windowStart, windowEnd, droppedInWindow));
        }
        return List.copyOf(events);
    }

    public static List<Bottleneck> bottlenecks(List<LinkUtilization> utilizations,
                                               Map<String, Double> p95QueueDelayByLink,
                                               double endToEndP95Ms, int maxLatencyMs) {
        Objects.requireNonNull(utilizations, "utilizations");
        Objects.requireNonNull(p95QueueDelayByLink, "p95QueueDelayByLink");
        List<Bottleneck> overflow = new ArrayList<>();
        List<Bottleneck> highUtilization = new ArrayList<>();
        for (LinkUtilization utilization : utilizations) {
            double p95QueueDelayMs = p95QueueDelayByLink.getOrDefault(utilization.linkId(), 0.0);
            if (utilization.droppedPackets() > 0) {
                overflow.add(new Bottleneck(utilization.linkId(), BottleneckReason.QUEUE_OVERFLOW,
                        utilization.utilization(), utilization.droppedPackets(), p95QueueDelayMs));
            } else if (utilization.utilization() > SimulationConstants.UTILIZATION_WARN_THRESHOLD) {
                highUtilization.add(new Bottleneck(utilization.linkId(), BottleneckReason.HIGH_UTILIZATION,
                        utilization.utilization(), 0, p95QueueDelayMs));
            }
        }
        List<Bottleneck> bottlenecks = new ArrayList<>(overflow);
        if (maxLatencyMs > 0 && endToEndP95Ms > maxLatencyMs) {
            bottlenecks.add(latencyBottleneck(utilizations, p95QueueDelayByLink));
        }
        bottlenecks.addAll(highUtilization);
        return List.copyOf(bottlenecks);
    }

    private static Bottleneck latencyBottleneck(List<LinkUtilization> utilizations,
                                                Map<String, Double> p95QueueDelayByLink) {
        LinkUtilization worst = null;
        double worstQueueDelayMs = 0.0;
        for (LinkUtilization utilization : utilizations) {
            double p95QueueDelayMs = p95QueueDelayByLink.getOrDefault(utilization.linkId(), 0.0);
            if (worst == null || p95QueueDelayMs > worstQueueDelayMs) {
                worst = utilization;
                worstQueueDelayMs = p95QueueDelayMs;
            }
        }
        if (worst == null || worstQueueDelayMs <= 0) {
            return new Bottleneck(SimulationConstants.NO_BOTTLENECK_LINK_ID, BottleneckReason.LATENCY_SLA,
                    0.0, 0, 0.0);
        }
        return new Bottleneck(worst.linkId(), BottleneckReason.LATENCY_SLA,
                worst.utilization(), worst.droppedPackets(), worstQueueDelayMs);
    }

    private static List<Double> sortedCopy(List<Double> values) {
        List<Double> copy = new ArrayList<>(values);
        Collections.sort(copy);
        return copy;
    }

    private static List<String> sortedKeys(Map<String, List<Double>> map) {
        List<String> keys = new ArrayList<>(map.keySet());
        Collections.sort(keys);
        return keys;
    }
}