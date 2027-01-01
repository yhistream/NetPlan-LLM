package com.guet.netplanllm.algorithm.validation.connectivity;

import com.guet.netplanllm.algorithm.topology.DropReason;

import java.util.Objects;

public record TraceOutcome(ConnectivityResult connectivity, DropReason dropReason) {

    public TraceOutcome {
        Objects.requireNonNull(connectivity, "connectivity");
        if (connectivity.reachable() == (dropReason != null)) {
            throw new IllegalArgumentException("可达用例不得携带丢弃原因，不可达用例必须携带丢弃原因: "
                    + connectivity.caseId());
        }
    }
}