package com.guet.netplanllm.algorithm.requirement;

import java.util.List;
import java.util.Objects;

public record InterconnectRule(String from, String to, List<PortSpec> ports, int bandwidthMbps) {

    public InterconnectRule {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        ports = List.copyOf(ports);
    }
}