package com.guet.netplanllm.service.llm.dto;

import java.util.List;

public record PlanSkeletonDto(String designNotes,
                              List<SecurityAclDto> securityAcls,
                              List<LinkProposalDto> linkProposals) {

    public record SecurityAclDto(String name, String deptName, String direction, List<AclRuleDto> rules) {
    }

    public record AclRuleDto(String action, String protocol, String srcDept, String dstDept,
                             String dstPortRange, String description) {
    }

    public record LinkProposalDto(String fromDept, String toDept, Integer bandwidthMbps) {
    }
}