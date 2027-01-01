package com.guet.netplanllm.algorithm.routing;

import com.guet.netplanllm.algorithm.ip.Ipv4;
import com.guet.netplanllm.algorithm.ip.SubnetMath;

import java.util.Comparator;
import java.util.Objects;
import java.util.Optional;

public final class LongestPrefixMatch {

    private static final Comparator<RouteEntry> PRECEDENCE = Comparator
            .comparingInt(RouteEntry::prefixLength).reversed()
            .thenComparingInt(RouteEntry::metric)
            .thenComparing(RouteEntry::nextHop)
            .thenComparing(RouteEntry::dest);

    private LongestPrefixMatch() {
    }

    public static Optional<RouteEntry> lookup(RouteTable table, String dstIp) {
        Objects.requireNonNull(table, "table");
        int destination = Ipv4.parse(dstIp).value();
        return table.entries().stream()
                .filter(entry -> matches(entry, destination))
                .min(PRECEDENCE);
    }

    private static boolean matches(RouteEntry entry, int destination) {
        return SubnetMath.contains(Ipv4.parse(entry.dest()).value(), entry.prefixLength(), destination);
    }
}