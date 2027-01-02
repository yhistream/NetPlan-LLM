package com.guet.netplanllm.algorithm.simulation.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LinkQueueTest {

    private static final double TOLERANCE = 1e-9;

    private static final int PACKET_SIZE_BYTES = 1000;

    private static final double TRANSMISSION_MS = 0.08;

    private static LinkQueue queue(int capacity) {
        return new LinkQueue("L-CORE-1-GE0/0/1", 100, capacity);
    }

    @Test
    void firstPacketOnIdleLinkDepartsAfterTransmissionOnly() {
        LinkQueue.EnqueueResult result = queue(500).enqueue(0, PACKET_SIZE_BYTES);

        assertFalse(result.dropped());
        assertEquals(TRANSMISSION_MS, result.departTimeMs(), TOLERANCE);
        assertEquals(0, result.queueLengthAtArrival());
        assertEquals(0.0, result.queueingDelayMs(), TOLERANCE);
    }

    @Test
    void backToBackPacketsQueueSequentially() {
        LinkQueue queue = queue(500);

        LinkQueue.EnqueueResult first = queue.enqueue(0, PACKET_SIZE_BYTES);
        LinkQueue.EnqueueResult second = queue.enqueue(0, PACKET_SIZE_BYTES);
        LinkQueue.EnqueueResult third = queue.enqueue(0, PACKET_SIZE_BYTES);

        assertEquals(TRANSMISSION_MS, first.departTimeMs(), TOLERANCE);
        assertEquals(2 * TRANSMISSION_MS, second.departTimeMs(), TOLERANCE);
        assertEquals(3 * TRANSMISSION_MS, third.departTimeMs(), TOLERANCE);
        assertEquals(0, first.queueLengthAtArrival());
        assertEquals(1, second.queueLengthAtArrival());
        assertEquals(2, third.queueLengthAtArrival());
        assertEquals(0.0, first.queueingDelayMs(), TOLERANCE);
        assertEquals(TRANSMISSION_MS, second.queueingDelayMs(), TOLERANCE);
        assertEquals(2 * TRANSMISSION_MS, third.queueingDelayMs(), TOLERANCE);
        assertEquals(2, queue.maxQueueLength());
        assertEquals(3 * TRANSMISSION_MS, queue.busyTimeMs(), TOLERANCE);
        assertEquals(3, queue.pendingPackets());
    }

    @Test
    void packetArrivingAfterIdleLinkSeesNoQueueingDelay() {
        LinkQueue queue = queue(500);
        queue.enqueue(0, PACKET_SIZE_BYTES);

        LinkQueue.EnqueueResult result = queue.enqueue(5, PACKET_SIZE_BYTES);

        assertEquals(5 + TRANSMISSION_MS, result.departTimeMs(), TOLERANCE);
        assertEquals(0, result.queueLengthAtArrival());
        assertEquals(0.0, result.queueingDelayMs(), TOLERANCE);
        assertEquals(TRANSMISSION_MS, result.departTimeMs() - 5, TOLERANCE);
    }

    @Test
    void fullQueueDropsPacketWithoutOccupyingLink() {
        LinkQueue queue = queue(2);

        LinkQueue.EnqueueResult first = queue.enqueue(0, PACKET_SIZE_BYTES);
        LinkQueue.EnqueueResult second = queue.enqueue(0, PACKET_SIZE_BYTES);
        LinkQueue.EnqueueResult dropped = queue.enqueue(0, PACKET_SIZE_BYTES);

        assertFalse(first.dropped());
        assertFalse(second.dropped());
        assertTrue(dropped.dropped());
        assertEquals(0, dropped.departTimeMs(), TOLERANCE);
        assertEquals(2, dropped.queueLengthAtArrival());
        assertEquals(1, queue.droppedPackets());
        assertEquals(2 * TRANSMISSION_MS, queue.busyTimeMs(), TOLERANCE);
        assertEquals(2, queue.pendingPackets());
        assertEquals(2, queue.maxQueueLength());
    }

    @Test
    void packetAcceptedRightAfterQueueFreesUp() {
        LinkQueue queue = queue(1);

        assertFalse(queue.enqueue(0, PACKET_SIZE_BYTES).dropped());
        assertTrue(queue.enqueue(0, PACKET_SIZE_BYTES).dropped());
        LinkQueue.EnqueueResult afterFree = queue.enqueue(1, PACKET_SIZE_BYTES);

        assertFalse(afterFree.dropped());
        assertEquals(1 + TRANSMISSION_MS, afterFree.departTimeMs(), TOLERANCE);
    }

    @Test
    void pruneRemovesPacketsThatAlreadyLeftTheLink() {
        LinkQueue queue = queue(500);
        queue.enqueue(0, PACKET_SIZE_BYTES);
        queue.enqueue(0, PACKET_SIZE_BYTES);
        assertEquals(2, queue.pendingPackets());

        queue.pruneUntil(TRANSMISSION_MS);
        assertEquals(1, queue.pendingPackets());

        queue.pruneUntil(2 * TRANSMISSION_MS);
        assertEquals(0, queue.pendingPackets());
    }

    @Test
    void maxQueueLengthTracksArrivalQueueLengthBeforeDropping() {
        LinkQueue queue = queue(3);

        queue.enqueue(0, PACKET_SIZE_BYTES);
        queue.enqueue(0, PACKET_SIZE_BYTES);
        queue.enqueue(0, PACKET_SIZE_BYTES);
        LinkQueue.EnqueueResult dropped = queue.enqueue(0, PACKET_SIZE_BYTES);

        assertTrue(dropped.dropped());
        assertEquals(3, queue.maxQueueLength());
        assertEquals(1, queue.droppedPackets());
    }

    @Test
    void transmissionDelayScalesWithBandwidth() {
        LinkQueue queue = new LinkQueue("L-CORE-1-GE0/0/1", 10, 500);

        LinkQueue.EnqueueResult result = queue.enqueue(0, PACKET_SIZE_BYTES);

        assertEquals(0.8, result.departTimeMs(), TOLERANCE);
    }

    @Test
    void constructorRejectsUnresolvedZeroValues() {
        assertThrows(IllegalArgumentException.class,
                () -> new LinkQueue("L-CORE-1-GE0/0/1", 0, 500));
        assertThrows(IllegalArgumentException.class,
                () -> new LinkQueue("L-CORE-1-GE0/0/1", 100, 0));
    }

    @Test
    void enqueueRejectsNonPositivePacketSize() {
        assertThrows(IllegalArgumentException.class,
                () -> queue(500).enqueue(0, 0));
    }
}