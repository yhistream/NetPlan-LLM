package com.guet.netplanllm.algorithm.simulation.metrics;

import com.guet.netplanllm.algorithm.simulation.model.ForwardingResult;
import com.guet.netplanllm.algorithm.simulation.model.TimedHop;
import com.guet.netplanllm.algorithm.validation.ValidationIssue;

import java.util.List;
import java.util.Objects;

public record SimulationReport(int roundNo, String caseId,
                               List<TimedHop> representativePath,
                               List<ForwardingResult> failureDetails,
                               boolean failureDetailsTruncated,
                               int totalSent, int delivered, int dropped, int inFlight, double deliveryRate,
                               LatencyStats latency, List<LinkUtilization> linkUtilizations,
                               List<CongestionEvent> congestionEvents, List<Bottleneck> bottlenecks,
                               boolean passed, List<ValidationIssue> issues) {

    public SimulationReport {
        Objects.requireNonNull(caseId, "caseId");
        representativePath = representativePath == null ? null : List.copyOf(representativePath);
        failureDetails = List.copyOf(failureDetails);
        linkUtilizations = List.copyOf(linkUtilizations);
        congestionEvents = List.copyOf(congestionEvents);
        bottlenecks = List.copyOf(bottlenecks);
        issues = List.copyOf(issues);
        Objects.requireNonNull(latency, "latency");
        if (totalSent < 0 || delivered < 0 || dropped < 0 || inFlight < 0) {
            throw new IllegalArgumentException("报文计数不能为负");
        }
        if (delivered + dropped + inFlight != totalSent) {
            throw new IllegalArgumentException("报文不变式被破坏: " + delivered + " + " + dropped + " + "
                    + inFlight + " != " + totalSent);
        }
        if (!Double.isFinite(deliveryRate) || deliveryRate < 0 || deliveryRate > 1) {
            throw new IllegalArgumentException("送达率必须落在 [0, 1]: " + deliveryRate);
        }
    }
}