package com.guet.netplanllm.algorithm.plan;

import com.guet.netplanllm.algorithm.acl.Acl;
import com.guet.netplanllm.algorithm.topology.Link;

import java.util.List;

public record PlanSkeleton(String designNotes, List<Acl> securityAcls, List<Link> linkProposals) {

    public PlanSkeleton {
        securityAcls = List.copyOf(securityAcls);
        linkProposals = List.copyOf(linkProposals);
    }

    public static PlanSkeleton empty() {
        return new PlanSkeleton(null, List.of(), List.of());
    }
}