package com.guet.netplanllm.algorithm.simulation.model;

import java.util.ArrayDeque;
import java.util.Deque;

public final class LinkQueue {

    private final String linkId;
    private final int bandwidthMbps;
    private final int queueCapacityPackets;
    private final Deque<Double> pending = new ArrayDeque<>();

    private double nextFreeTimeMs;
    private double busyTimeMs;
    private int droppedPackets;
    private int maxQueueLength;

    public LinkQueue(String linkId, int bandwidthMbps, int queueCapacityPackets) {
        if (linkId == null || linkId.isBlank()) {
            throw new IllegalArgumentException("链路标识不能为空");
        }
        if (bandwidthMbps <= 0) {
            throw new IllegalArgumentException("链路带宽必须为正，0 由引擎解析为常量: " + linkId);
        }
        if (queueCapacityPackets <= 0) {
            throw new IllegalArgumentException("队列容量必须为正，0 由引擎解析为常量: " + linkId);
        }
        this.linkId = linkId;
        this.bandwidthMbps = bandwidthMbps;
        this.queueCapacityPackets = queueCapacityPackets;
    }

    public EnqueueResult enqueue(double arriveTimeMs, int packetSizeBytes) {
        if (!Double.isFinite(arriveTimeMs) || arriveTimeMs < 0) {
            throw new IllegalArgumentException("到达时刻必须为非负有限值: " + arriveTimeMs);
        }
        if (packetSizeBytes < 1) {
            throw new IllegalArgumentException("包长必须为正: " + packetSizeBytes);
        }
        pruneUntil(arriveTimeMs);
        int queueLengthAtArrival = pending.size();
        maxQueueLength = Math.max(maxQueueLength, queueLengthAtArrival);
        if (queueLengthAtArrival >= queueCapacityPackets) {
            droppedPackets++;
            return new EnqueueResult(true, arriveTimeMs, queueLengthAtArrival, 0.0);
        }
        double transmissionMs = transmissionDelayMs(packetSizeBytes);
        double startTimeMs = Math.max(arriveTimeMs, nextFreeTimeMs);
        double departTimeMs = startTimeMs + transmissionMs;
        nextFreeTimeMs = departTimeMs;
        busyTimeMs += transmissionMs;
        pending.addLast(departTimeMs);
        return new EnqueueResult(false, departTimeMs, queueLengthAtArrival, startTimeMs - arriveTimeMs);
    }

    public void pruneUntil(double simTimeMs) {
        while (!pending.isEmpty() && pending.peekFirst() <= simTimeMs) {
            pending.pollFirst();
        }
    }

    public String linkId() {
        return linkId;
    }

    public int pendingPackets() {
        return pending.size();
    }

    public double busyTimeMs() {
        return busyTimeMs;
    }

    public int droppedPackets() {
        return droppedPackets;
    }

    public int maxQueueLength() {
        return maxQueueLength;
    }

    private double transmissionDelayMs(int packetSizeBytes) {
        return packetSizeBytes * 8.0 / (bandwidthMbps * 1000.0);
    }

    // 丢弃时 departTimeMs 取到达时刻，表示该包未占用链路、即刻被丢弃；
    // queueingDelayMs 只含排队等待（不含本包自身的传输时延），丢包时为 0
    public record EnqueueResult(boolean dropped, double departTimeMs, int queueLengthAtArrival,
                                double queueingDelayMs) {
    }
}