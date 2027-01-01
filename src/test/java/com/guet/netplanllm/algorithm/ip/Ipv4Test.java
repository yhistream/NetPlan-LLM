package com.guet.netplanllm.algorithm.ip;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class Ipv4Test {

    @Test
    void parseAndFormat() {
        Ipv4 ip = Ipv4.parse("10.0.0.1");
        assertEquals(0x0A000001L, ip.longValue());
        assertEquals("10.0.0.1", ip.toString());
        assertEquals(0L, Ipv4.parse("0.0.0.0").longValue());
        assertEquals(4294967295L, Ipv4.parse("255.255.255.255").longValue());
        assertEquals("255.255.255.255", Ipv4.parse("255.255.255.255").toString());
        assertEquals(Ipv4.of(0x0A000001L), ip);
    }

    @Test
    void parseRejectsInvalidText() {
        assertThrows(IllegalArgumentException.class, () -> Ipv4.parse("10.0.0"));
        assertThrows(IllegalArgumentException.class, () -> Ipv4.parse("10.0.0.1.2"));
        assertThrows(IllegalArgumentException.class, () -> Ipv4.parse("10..0.1"));
        assertThrows(IllegalArgumentException.class, () -> Ipv4.parse("10.0.0."));
        assertThrows(IllegalArgumentException.class, () -> Ipv4.parse(""));
        assertThrows(IllegalArgumentException.class, () -> Ipv4.parse("10.0.0.256"));
        assertThrows(IllegalArgumentException.class, () -> Ipv4.parse("10.0.0.-1"));
        assertThrows(IllegalArgumentException.class, () -> Ipv4.parse("10.0.0.a"));
        assertThrows(IllegalArgumentException.class, () -> Ipv4.parse("10.0.0. 1"));
        assertThrows(IllegalArgumentException.class, () -> Ipv4.parse("10.0.0.99999999999999999999"));
    }

    @Test
    void plusAndMinusAcrossOctetBoundary() {
        assertEquals("10.0.1.0", Ipv4.parse("10.0.0.255").plus(1).toString());
        assertEquals("10.0.0.255", Ipv4.parse("10.0.1.0").minus(1).toString());
        assertThrows(IllegalArgumentException.class, () -> Ipv4.parse("255.255.255.255").plus(1));
        assertThrows(IllegalArgumentException.class, () -> Ipv4.parse("0.0.0.0").minus(1));
    }

    @Test
    void compareUsesUnsignedOrder() {
        Ipv4 low = Ipv4.parse("127.255.255.255");
        Ipv4 high = Ipv4.parse("128.0.0.0");
        Ipv4 min = Ipv4.parse("0.0.0.0");
        Ipv4 max = Ipv4.parse("255.255.255.255");
        assertEquals(-1, low.compareTo(high));
        assertEquals(1, high.compareTo(low));
        assertEquals(-1, min.compareTo(max));
        assertEquals(1, max.compareTo(min));
        assertEquals(0, min.compareTo(Ipv4.parse("0.0.0.0")));
    }

    @Test
    void ofRejectsOutOfRange() {
        assertEquals("255.255.255.255", Ipv4.of(4294967295L).toString());
        assertEquals("0.0.0.0", Ipv4.of(0).toString());
        assertThrows(IllegalArgumentException.class, () -> Ipv4.of(-1));
        assertThrows(IllegalArgumentException.class, () -> Ipv4.of(4294967296L));
    }

    @Test
    void isZero() {
        assertEquals(true, Ipv4.parse("0.0.0.0").isZero());
        assertEquals(false, Ipv4.parse("0.0.0.1").isZero());
    }
}