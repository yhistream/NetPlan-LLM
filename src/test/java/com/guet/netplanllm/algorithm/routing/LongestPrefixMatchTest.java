package com.guet.netplanllm.algorithm.routing;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LongestPrefixMatchTest {

    private static RouteEntry entry(String dest, int prefixLength, String nextHop, int metric) {
        return new RouteEntry(dest, prefixLength, nextHop, "GE0/0/1", metric, RouteSource.STATIC, 0);
    }

    private static RouteTable table(RouteEntry... entries) {
        return new RouteTable("CORE-1", List.of(entries));
    }

    @Test
    void picksLongestPrefixOverShorterAndDefault() {
        RouteTable table = table(
                entry("0.0.0.0", 0, "10.0.0.254", 0),
                entry("10.0.0.0", 16, "10.0.0.254", 0),
                entry("10.0.0.128", 26, "10.0.0.129", 0));

        RouteEntry matched = LongestPrefixMatch.lookup(table, "10.0.0.130").orElseThrow();

        assertEquals("10.0.0.128", matched.dest());
        assertEquals(26, matched.prefixLength());
    }

    @Test
    void fallsBackToDefaultRouteWhenNothingMoreSpecific() {
        RouteTable table = table(
                entry("0.0.0.0", 0, "10.0.0.254", 0),
                entry("10.0.0.0", 25, "10.0.0.1", 0));

        RouteEntry matched = LongestPrefixMatch.lookup(table, "8.8.8.8").orElseThrow();

        assertEquals(0, matched.prefixLength());
        assertEquals("10.0.0.254", matched.nextHop());
    }

    @Test
    void breaksPrefixTieByLowerMetric() {
        RouteTable table = table(
                entry("10.0.0.128", 26, "10.0.0.253", 20),
                entry("10.0.0.128", 26, "10.0.0.129", 10));

        RouteEntry matched = LongestPrefixMatch.lookup(table, "10.0.0.190").orElseThrow();

        assertEquals("10.0.0.129", matched.nextHop());
        assertEquals(10, matched.metric());
    }

    @Test
    void breaksMetricTieByNextHopLexicographically() {
        RouteTable table = table(
                entry("10.0.0.128", 26, "10.0.0.200", 10),
                entry("10.0.0.128", 26, "10.0.0.100", 10));

        RouteEntry matched = LongestPrefixMatch.lookup(table, "10.0.0.190").orElseThrow();

        assertEquals("10.0.0.100", matched.nextHop());
    }

    @Test
    void returnsEmptyWhenNoEntryCoversDestination() {
        RouteTable table = table(entry("10.0.0.0", 25, "10.0.0.1", 0));

        assertTrue(LongestPrefixMatch.lookup(table, "10.0.0.130").isEmpty());
        assertTrue(LongestPrefixMatch.lookup(new RouteTable("CORE-1", List.of()), "10.0.0.1").isEmpty());
    }

    @Test
    void treatsSlash32EntryAsExactHostRoute() {
        RouteTable table = table(
                entry("10.0.0.0", 25, "10.0.0.1", 0),
                entry("10.0.0.10", 32, "10.0.0.99", 0));

        assertEquals("10.0.0.99", LongestPrefixMatch.lookup(table, "10.0.0.10").orElseThrow().nextHop());
        assertEquals(25, LongestPrefixMatch.lookup(table, "10.0.0.11").orElseThrow().prefixLength());
    }

    @Test
    void ignoresEntryWhoseNetworkBitsAreNotMasked() {
        RouteTable table = table(entry("10.0.0.128", 26, "10.0.0.129", 0));

        assertTrue(LongestPrefixMatch.lookup(table, "10.0.0.64").isEmpty());
    }
}