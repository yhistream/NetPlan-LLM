package com.guet.netplanllm.algorithm.requirement;

import java.util.Objects;

public record NetworkConstraints(String addressPool, int maxSubnets, Redundancy redundancy,
                                 int maxLatencyMs, double linkProvisioningFactor) {

    public static final double DEFAULT_LINK_PROVISIONING_FACTOR = 1.25;

    public NetworkConstraints {
        Objects.requireNonNull(addressPool, "addressPool");
        Objects.requireNonNull(redundancy, "redundancy");
        if (maxSubnets < 1) {
            throw new IllegalArgumentException("子网上限必须为正: " + maxSubnets);
        }
        if (maxLatencyMs < 0) {
            throw new IllegalArgumentException("时延 SLA 不能为负: " + maxLatencyMs);
        }
        if (!(linkProvisioningFactor > 0)) {
            throw new IllegalArgumentException("链路余量系数必须为正: " + linkProvisioningFactor);
        }
    }
}