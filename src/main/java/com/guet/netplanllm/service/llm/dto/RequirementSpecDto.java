package com.guet.netplanllm.service.llm.dto;

import java.util.List;

public record RequirementSpecDto(List<DepartmentDto> departments,
                                 List<InterconnectDto> interconnects,
                                 List<IsolationDto> isolations,
                                 ConstraintsDto constraints) {

    public record DepartmentDto(String name, Integer hostCount, Boolean internetAccess) {
    }

    public record PortDto(String protocol, String dstPortRange) {
    }

    public record InterconnectDto(String from, String to, List<PortDto> ports, Integer bandwidthMbps) {
    }

    public record IsolationDto(String from, String to, String level, List<PortDto> ports) {
    }

    public record ConstraintsDto(String addressPool, Integer maxSubnets, String redundancy,
                                 Integer maxLatencyMs, Double linkProvisioningFactor) {
    }
}