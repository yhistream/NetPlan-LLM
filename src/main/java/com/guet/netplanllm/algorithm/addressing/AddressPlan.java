package com.guet.netplanllm.algorithm.addressing;

import java.util.List;
import java.util.Objects;

public record AddressPlan(List<SubnetAllocation> subnets, String addressPool, int totalSubnets) {

    public AddressPlan {
        Objects.requireNonNull(addressPool, "addressPool");
        subnets = List.copyOf(subnets);
    }
}