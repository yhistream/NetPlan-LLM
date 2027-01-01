package com.guet.netplanllm.algorithm.validation;

import java.util.Objects;

public record ValidationIssue(IssueSource source, Severity severity, IssueCategory category,
                              String caseId, String location, String message, String evidence) {

    public ValidationIssue {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(message, "message");
        if (!category.supports(source)) {
            throw new IllegalArgumentException("问题类别 " + category + " 不允许来自 " + source);
        }
    }
}