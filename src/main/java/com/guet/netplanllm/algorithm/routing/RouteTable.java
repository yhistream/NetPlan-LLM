package com.guet.netplanllm.algorithm.routing;

import java.util.List;
import java.util.Objects;

public record RouteTable(String deviceId, List<RouteEntry> entries) {

    public RouteTable {
        Objects.requireNonNull(deviceId, "deviceId");
        entries = List.copyOf(entries);
    }
}