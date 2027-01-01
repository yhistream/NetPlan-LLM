package com.guet.netplanllm.algorithm.simulation.traffic;

import com.guet.netplanllm.algorithm.simulation.TrafficPattern;
import com.guet.netplanllm.algorithm.simulation.model.Flow;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrafficGeneratorTest {

    private static final long SEED = 20260101L;

    private static final double TOLERANCE = 1e-9;

    private static Flow flow(TrafficPattern pattern, int packetCount, double startTimeMs,
                             double intervalMs, double burstIntensity) {
        return new Flow("C1#0", "C1", "10.10.1.1", "10.10.4.254", "tcp", 80,
                packetCount, 1000, startTimeMs, intervalMs, pattern, burstIntensity);
    }

    @Test
    void generatesExactlyPacketCountTimestampsForEveryPattern() {
        for (TrafficPattern pattern : TrafficPattern.values()) {
            List<Double> sendTimes = TrafficGenerator.generate(flow(pattern, 12, 3, 0.4, 0.25), SEED);

            assertEquals(12, sendTimes.size());
        }
    }

    @Test
    void constantRateIsStrictlyEquidistant() {
        List<Double> sendTimes = TrafficGenerator.generate(flow(TrafficPattern.CONSTANT_RATE, 5, 10, 0.4, 0), SEED);

        for (int i = 0; i < sendTimes.size(); i++) {
            assertEquals(10 + i * 0.4, sendTimes.get(i), TOLERANCE);
        }
    }

    @Test
    void constantRateIgnoresSeed() {
        Flow flow = flow(TrafficPattern.CONSTANT_RATE, 5, 10, 0.4, 0);

        assertEquals(TrafficGenerator.generate(flow, SEED), TrafficGenerator.generate(flow, SEED + 7));
    }

    @Test
    void poissonIsReproducibleWithFixedSeed() {
        Flow flow = flow(TrafficPattern.POISSON, 50, 1, 0.4, 0);

        assertEquals(TrafficGenerator.generate(flow, SEED), TrafficGenerator.generate(flow, SEED));
    }

    @Test
    void poissonDiffersWhenSeedDiffers() {
        Flow flow = flow(TrafficPattern.POISSON, 50, 1, 0.4, 0);

        assertNotEquals(TrafficGenerator.generate(flow, SEED), TrafficGenerator.generate(flow, SEED + 1));
    }

    @Test
    void poissonKeepsFirstPacketAtStartTimeAndNeverRepeatsTime() {
        List<Double> sendTimes = TrafficGenerator.generate(flow(TrafficPattern.POISSON, 200, 7, 0.4, 0), SEED);

        assertEquals(7, sendTimes.get(0), TOLERANCE);
        for (int i = 1; i < sendTimes.size(); i++) {
            assertTrue(sendTimes.get(i) > sendTimes.get(i - 1),
                    "POISSON 间隔必须恒为正，第 " + i + " 个包时刻不大于前一个");
        }
    }

    @Test
    void poissonAverageIntervalEqualsConfiguredInterval() {
        int packetCount = 200_000;
        double intervalMs = 1.0;
        List<Double> sendTimes = TrafficGenerator.generate(
                flow(TrafficPattern.POISSON, packetCount, 0, intervalMs, 0), SEED);

        double averageIntervalMs = (sendTimes.get(packetCount - 1) - sendTimes.get(0)) / (packetCount - 1);

        assertEquals(intervalMs, averageIntervalMs, intervalMs * 0.01);
    }

    @Test
    void burstPacksPacketsBackToBackWithinCluster() {
        List<Double> sendTimes = TrafficGenerator.generate(flow(TrafficPattern.BURST, 10, 0, 1, 0.2), SEED);

        assertEquals(0, sendTimes.get(0), TOLERANCE);
        assertEquals(0, sendTimes.get(1), TOLERANCE);
        assertEquals(2, sendTimes.get(2), TOLERANCE);
        assertEquals(2, sendTimes.get(3), TOLERANCE);
        assertEquals(8, sendTimes.get(8), TOLERANCE);
        assertEquals(8, sendTimes.get(9), TOLERANCE);
    }

    @Test
    void burstClusterPeriodKeepsAverageRateEqualToConstantRate() {
        int packetCount = 2000;
        double intervalMs = 0.4;
        List<Double> sendTimes = TrafficGenerator.generate(
                flow(TrafficPattern.BURST, packetCount, 0, intervalMs, 0.2), SEED);

        int burstSize = 400;
        assertEquals(burstSize * intervalMs, sendTimes.get(burstSize) - sendTimes.get(0), TOLERANCE);
        assertEquals(4 * burstSize * intervalMs, sendTimes.get(4 * burstSize) - sendTimes.get(0), TOLERANCE);
    }

    @Test
    void burstSizeRoundsUpAndLastClusterMayBePartial() {
        List<Double> sendTimes = TrafficGenerator.generate(flow(TrafficPattern.BURST, 7, 0, 1, 0.2), SEED);

        assertEquals(0, sendTimes.get(0), TOLERANCE);
        assertEquals(0, sendTimes.get(1), TOLERANCE);
        assertEquals(2, sendTimes.get(2), TOLERANCE);
        assertEquals(4, sendTimes.get(4), TOLERANCE);
        assertEquals(6, sendTimes.get(6), TOLERANCE);
    }

    @Test
    void parallelFlowsRejectBurstPattern() {
        assertThrows(IllegalArgumentException.class,
                () -> TrafficGenerator.assertParallelFlowsCompatible(TrafficPattern.BURST, 2));
    }

    @Test
    void parallelFlowsAllowConstantRateAndPoisson() {
        TrafficGenerator.assertParallelFlowsCompatible(TrafficPattern.CONSTANT_RATE, 2);
        TrafficGenerator.assertParallelFlowsCompatible(TrafficPattern.POISSON, 2);
        TrafficGenerator.assertParallelFlowsCompatible(TrafficPattern.BURST, 1);
    }

    @Test
    void parallelFlowsRejectNonPositiveFlowCount() {
        assertThrows(IllegalArgumentException.class,
                () -> TrafficGenerator.assertParallelFlowsCompatible(TrafficPattern.CONSTANT_RATE, 0));
    }

    @Test
    void flowRejectsBurstIntensityOutOfRange() {
        assertThrows(IllegalArgumentException.class,
                () -> flow(TrafficPattern.BURST, 10, 0, 1, 0));
        assertThrows(IllegalArgumentException.class,
                () -> flow(TrafficPattern.BURST, 10, 0, 1, 1.5));
    }

    @Test
    void flowRejectsNonPositiveIntervalAndPacketCount() {
        assertThrows(IllegalArgumentException.class,
                () -> flow(TrafficPattern.CONSTANT_RATE, 10, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> flow(TrafficPattern.CONSTANT_RATE, 0, 0, 1, 0));
    }
}