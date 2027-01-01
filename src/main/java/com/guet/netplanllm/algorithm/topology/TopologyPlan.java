package com.guet.netplanllm.algorithm.topology;

import java.util.List;
import java.util.Objects;

public record TopologyPlan(List<Device> devices, List<Link> links, String topologyType) {

    public TopologyPlan {
        Objects.requireNonNull(topologyType, "topologyType");
        devices = List.copyOf(devices);
        links = List.copyOf(links);
    }
}