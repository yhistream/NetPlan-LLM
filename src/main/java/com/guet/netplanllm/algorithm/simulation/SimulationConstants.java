package com.guet.netplanllm.algorithm.simulation;

public final class SimulationConstants {

    public static final int QUEUE_CAPACITY_PACKETS = 500;

    public static final int DEFAULT_PROPAGATION_DELAY_MS = 1;

    public static final int DEFAULT_TTL = 64;

    public static final int DEFAULT_PER_HOST_MBPS = 1;

    public static final double CAPACITY_TOLERANCE = 1.0;

    public static final double UTILIZATION_WARN_THRESHOLD = 0.8;

    public static final double CONGESTION_WINDOW_GAP_MS = 10.0;

    public static final double P95_PERCENTILE = 0.95;

    public static final String NO_BOTTLENECK_LINK_ID = "NONE";

    private SimulationConstants() {
    }
}