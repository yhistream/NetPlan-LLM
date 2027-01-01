package com.guet.netplanllm.algorithm.validation.connectivity;

import java.util.List;
import java.util.Objects;

public record ConnectivityResult(String caseId, String srcIp, String dstIp, boolean reachable,
                                 List<HopTrace> path, String failureReason) {

    public ConnectivityResult {
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(srcIp, "srcIp");
        Objects.requireNonNull(dstIp, "dstIp");
        if (reachable && failureReason != null) {
            throw new IllegalArgumentException("可达结论不得携带失败原因: " + caseId);
        }
        if (!reachable && failureReason == null) {
            throw new IllegalArgumentException("不可达结论必须给出失败原因: " + caseId);
        }
        path = List.copyOf(path);
    }
}