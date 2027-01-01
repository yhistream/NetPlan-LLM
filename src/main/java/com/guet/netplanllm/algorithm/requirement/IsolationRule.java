package com.guet.netplanllm.algorithm.requirement;

import java.util.List;
import java.util.Objects;

public record IsolationRule(String from, String to, IsolationLevel level, List<PortSpec> ports) {

    public IsolationRule {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(level, "level");
        ports = List.copyOf(ports);
    }
}