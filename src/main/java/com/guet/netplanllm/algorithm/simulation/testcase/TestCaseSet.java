package com.guet.netplanllm.algorithm.simulation.testcase;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record TestCaseSet(List<TestCase> cases, String generatedFrom) {

    public TestCaseSet {
        Objects.requireNonNull(generatedFrom, "generatedFrom");
        cases = List.copyOf(cases);
        Set<String> caseIds = new LinkedHashSet<>();
        for (TestCase testCase : cases) {
            if (!caseIds.add(testCase.caseId())) {
                throw new IllegalArgumentException("用例编号重复: " + testCase.caseId());
            }
        }
    }
}