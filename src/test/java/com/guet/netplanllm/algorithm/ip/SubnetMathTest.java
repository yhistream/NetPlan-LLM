package com.guet.netplanllm.algorithm.ip;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SubnetMathTest {

    private static int addr(String text) {
        return (int) Ipv4.parse(text).longValue();
    }

    private static Ipv4 ip(int raw) {
        return Ipv4.of(Integer.toUnsignedLong(raw));
    }

    @Test
    void maskFollowsPrefixLength() {
        assertEquals("0.0.0.0", ip(SubnetMath.mask(0)).toString());
        assertEquals("255.0.0.0", ip(SubnetMath.mask(8)).toString());
        assertEquals("255.255.0.0", ip(SubnetMath.mask(16)).toString());
        assertEquals("255.255.255.0", ip(SubnetMath.mask(24)).toString());
        assertEquals("255.255.255.252", ip(SubnetMath.mask(30)).toString());
        assertEquals("255.255.255.255", ip(SubnetMath.mask(32)).toString());
        assertThrows(IllegalArgumentException.class, () -> SubnetMath.mask(-1));
        assertThrows(IllegalArgumentException.class, () -> SubnetMath.mask(33));
    }

    @Test
    void networkAndBroadcastAddress() {
        int a = addr("10.1.2.3");
        assertEquals("10.1.0.0", ip(SubnetMath.networkAddress(a, 16)).toString());
        assertEquals("10.1.255.255", ip(SubnetMath.broadcastAddress(a, 16)).toString());
        assertEquals("10.1.2.0", ip(SubnetMath.networkAddress(a, 24)).toString());
        assertEquals("10.1.2.255", ip(SubnetMath.broadcastAddress(a, 24)).toString());
        assertEquals("10.1.2.3", ip(SubnetMath.networkAddress(a, 32)).toString());
        assertEquals("10.1.2.3", ip(SubnetMath.broadcastAddress(a, 32)).toString());

        int edge = addr("10.0.0.5");
        assertEquals("10.0.0.4", ip(SubnetMath.networkAddress(edge, 30)).toString());
        assertEquals("10.0.0.7", ip(SubnetMath.broadcastAddress(edge, 30)).toString());
    }

    @Test
    void blockSizeAndCapacity() {
        assertEquals(4L, SubnetMath.blockSize(30));
        assertEquals(256L, SubnetMath.blockSize(24));
        assertEquals(65536L, SubnetMath.blockSize(16));
        assertEquals(4294967296L, SubnetMath.blockSize(0));

        assertEquals(2L, SubnetMath.capacity(30));
        assertEquals(254L, SubnetMath.capacity(24));
        assertEquals(65534L, SubnetMath.capacity(16));
        assertEquals(0L, SubnetMath.capacity(31));
        assertEquals(0L, SubnetMath.capacity(32));
        assertEquals(4294967294L, SubnetMath.capacity(0));

        assertEquals(1L, SubnetMath.hostCapacity(30));
        assertEquals(253L, SubnetMath.hostCapacity(24));
        assertEquals(0L, SubnetMath.hostCapacity(31));
        assertEquals(0L, SubnetMath.hostCapacity(32));
    }

    @Test
    void gatewayFirstAndLastHost() {
        int net24 = addr("10.0.0.0");
        assertEquals("10.0.0.1", ip(SubnetMath.gatewayAddress(net24, 24)).toString());
        assertEquals("10.0.0.2", ip(SubnetMath.firstHostAddress(net24, 24)).toString());
        assertEquals("10.0.0.254", ip(SubnetMath.lastHostAddress(net24, 24)).toString());

        int net30 = addr("10.0.0.4");
        assertEquals("10.0.0.5", ip(SubnetMath.gatewayAddress(net30, 30)).toString());
        assertEquals("10.0.0.6", ip(SubnetMath.firstHostAddress(net30, 30)).toString());
        assertEquals("10.0.0.6", ip(SubnetMath.lastHostAddress(net30, 30)).toString());

        assertThrows(IllegalArgumentException.class, () -> SubnetMath.gatewayAddress(net30, 31));
        assertThrows(IllegalArgumentException.class, () -> SubnetMath.firstHostAddress(net30, 32));
        assertThrows(IllegalArgumentException.class, () -> SubnetMath.lastHostAddress(net30, 31));
    }

    @Test
    void containsChecksMembership() {
        int net16 = addr("10.1.0.0");
        assertTrue(SubnetMath.contains(net16, 16, addr("10.1.2.3")));
        assertTrue(SubnetMath.contains(net16, 16, addr("10.1.255.255")));
        assertFalse(SubnetMath.contains(net16, 16, addr("10.2.0.1")));

        int net30 = addr("10.0.0.4");
        assertTrue(SubnetMath.contains(net30, 30, addr("10.0.0.4")));
        assertTrue(SubnetMath.contains(net30, 30, addr("10.0.0.7")));
        assertFalse(SubnetMath.contains(net30, 30, addr("10.0.0.8")));
    }

    @Test
    void alignUpToBlockBoundary() {
        assertEquals(0L, SubnetMath.alignUp(0L, 4L));
        assertEquals(4L, SubnetMath.alignUp(1L, 4L));
        assertEquals(4L, SubnetMath.alignUp(4L, 4L));
        assertEquals(8L, SubnetMath.alignUp(5L, 4L));
        assertEquals(0x0A000004L, SubnetMath.alignUp(0x0A000003L, 4L));
        assertThrows(IllegalArgumentException.class, () -> SubnetMath.alignUp(1L, 0L));
    }

    @Test
    void prefixForHostsPicksSmallestFittingBlock() {
        assertEquals(30, SubnetMath.prefixForHosts(1));
        assertEquals(29, SubnetMath.prefixForHosts(2));
        assertEquals(29, SubnetMath.prefixForHosts(5));
        assertEquals(28, SubnetMath.prefixForHosts(6));
        assertEquals(28, SubnetMath.prefixForHosts(13));
        assertEquals(27, SubnetMath.prefixForHosts(14));
        assertEquals(24, SubnetMath.prefixForHosts(253));
        assertEquals(23, SubnetMath.prefixForHosts(254));
        assertThrows(IllegalArgumentException.class, () -> SubnetMath.prefixForHosts(0));
        assertThrows(IllegalArgumentException.class, () -> SubnetMath.prefixForHosts(-1));
        assertThrows(IllegalArgumentException.class, () -> SubnetMath.prefixForHosts(Long.MAX_VALUE));
    }
}