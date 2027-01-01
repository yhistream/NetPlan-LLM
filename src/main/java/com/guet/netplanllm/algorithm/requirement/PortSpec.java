package com.guet.netplanllm.algorithm.requirement;

import java.util.Objects;

public record PortSpec(String protocol, String dstPortRange) {

    public PortSpec {
        Objects.requireNonNull(protocol, "protocol");
        Objects.requireNonNull(dstPortRange, "dstPortRange");
    }
}