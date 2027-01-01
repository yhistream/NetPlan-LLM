package com.guet.netplanllm.algorithm.routing;

import java.util.List;
import java.util.Objects;

public record RoutingPlan(List<RouteTable> routeTables, RouteProtocol protocol, List<SummaryRoute> summaries) {

    public RoutingPlan {
        Objects.requireNonNull(protocol, "protocol");
        routeTables = List.copyOf(routeTables);
        summaries = List.copyOf(summaries);
    }
}