package com.guet.netplanllm.algorithm.validation;

import com.guet.netplanllm.algorithm.topology.DropReason;

public enum IssueCategory {

    ADDRESS,

    CONNECTIVITY,

    ACL,

    BOTTLENECK,

    LATENCY,

    TOPOLOGY,

    ROUTING;

    public static IssueCategory of(DropReason dropReason) {
        return switch (dropReason) {
            case NO_ROUTE -> CONNECTIVITY;
            case ACL_DENY, VLAN_ISOLATION -> ACL;
            case TTL_EXPIRED -> ROUTING;
            case LINK_DOWN -> TOPOLOGY;
            case QUEUE_OVERFLOW -> BOTTLENECK;
        };
    }

    public boolean supports(IssueSource source) {
        return switch (this) {
            case BOTTLENECK -> true;
            case LATENCY -> source == IssueSource.SIMULATION;
            default -> source == IssueSource.LOGICAL;
        };
    }
}