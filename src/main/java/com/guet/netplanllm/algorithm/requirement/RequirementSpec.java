package com.guet.netplanllm.algorithm.requirement;

import java.util.List;
import java.util.Objects;

public record RequirementSpec(String rawText, List<Department> departments,
                              List<InterconnectRule> interconnects, List<IsolationRule> isolations,
                              NetworkConstraints constraints) {

    public RequirementSpec {
        Objects.requireNonNull(rawText, "rawText");
        Objects.requireNonNull(constraints, "constraints");
        departments = List.copyOf(departments);
        interconnects = List.copyOf(interconnects);
        isolations = List.copyOf(isolations);
    }
}