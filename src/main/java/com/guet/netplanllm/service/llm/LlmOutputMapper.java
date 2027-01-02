package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.algorithm.acl.Acl;
import com.guet.netplanllm.algorithm.acl.AclAction;
import com.guet.netplanllm.algorithm.acl.AclEvaluator;
import com.guet.netplanllm.algorithm.acl.AclPurpose;
import com.guet.netplanllm.algorithm.acl.AclRule;
import com.guet.netplanllm.algorithm.acl.Direction;
import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.ip.Ipv4;
import com.guet.netplanllm.algorithm.plan.PlanSkeleton;
import com.guet.netplanllm.algorithm.requirement.Department;
import com.guet.netplanllm.algorithm.requirement.InterconnectRule;
import com.guet.netplanllm.algorithm.requirement.IsolationLevel;
import com.guet.netplanllm.algorithm.requirement.IsolationRule;
import com.guet.netplanllm.algorithm.requirement.NetworkConstraints;
import com.guet.netplanllm.algorithm.requirement.PortSpec;
import com.guet.netplanllm.algorithm.requirement.Redundancy;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;
import com.guet.netplanllm.algorithm.topology.Link;
import com.guet.netplanllm.algorithm.topology.TopologyDesigner;
import com.guet.netplanllm.service.llm.dto.PlanSkeletonDto;
import com.guet.netplanllm.service.llm.dto.RequirementSpecDto;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class LlmOutputMapper {

    private static final String ANY_DEPT = "ANY";

    private static final int DEFAULT_MAX_SUBNETS = 5;

    private static final int ACL_SEQ_START = 10;

    private static final int ACL_SEQ_STEP = 10;

    private static final String ACL_NAME_PREFIX = "SEC-";

    private static final String LINK_PROPOSAL_ID_PREFIX = "LLM-PROPOSAL-";

    private static final String PROPOSAL_UNSET = "-";

    private static final int MAX_PREFIX_LENGTH = 32;

    private LlmOutputMapper() {
    }

    public static RequirementSpec toRequirementSpec(String rawText, RequirementSpecDto dto) {
        Objects.requireNonNull(rawText, "rawText");
        Objects.requireNonNull(dto, "dto");
        return new RequirementSpec(rawText,
                departments(dto.departments()),
                interconnects(dto.interconnects()),
                isolations(dto.isolations()),
                constraints(dto.constraints()));
    }

    public static PlanSkeleton toPlanSkeleton(PlanSkeletonDto dto, List<SubnetAllocation> subnets) {
        Objects.requireNonNull(dto, "dto");
        Objects.requireNonNull(subnets, "subnets");
        return new PlanSkeleton(designNotes(dto.designNotes()),
                securityAcls(dto.securityAcls(), subnets),
                linkProposals(dto.linkProposals()));
    }

    private static List<Department> departments(List<RequirementSpecDto.DepartmentDto> items) {
        List<Department> result = new ArrayList<>();
        for (RequirementSpecDto.DepartmentDto item : nullSafe(items)) {
            String name = requireText(item.name(), "departments[].name");
            int hostCount = requirePositive(item.hostCount(), "departments[" + name + "].hostCount");
            result.add(new Department(name, hostCount, Boolean.TRUE.equals(item.internetAccess())));
        }
        if (result.isEmpty()) {
            throw new LlmOutputException("LLM 未解析出任何部门");
        }
        return List.copyOf(result);
    }

    private static List<InterconnectRule> interconnects(List<RequirementSpecDto.InterconnectDto> items) {
        List<InterconnectRule> result = new ArrayList<>();
        for (RequirementSpecDto.InterconnectDto item : nullSafe(items)) {
            result.add(new InterconnectRule(
                    requireText(item.from(), "interconnects[].from"),
                    requireText(item.to(), "interconnects[].to"),
                    ports(item.ports()),
                    item.bandwidthMbps() == null ? 0 : Math.max(0, item.bandwidthMbps())));
        }
        return List.copyOf(result);
    }

    private static List<IsolationRule> isolations(List<RequirementSpecDto.IsolationDto> items) {
        List<IsolationRule> result = new ArrayList<>();
        for (RequirementSpecDto.IsolationDto item : nullSafe(items)) {
            result.add(new IsolationRule(
                    requireText(item.from(), "isolations[].from"),
                    requireText(item.to(), "isolations[].to"),
                    parseEnum(IsolationLevel.class, item.level(), "isolations[].level"),
                    ports(item.ports())));
        }
        return List.copyOf(result);
    }

    private static List<PortSpec> ports(List<RequirementSpecDto.PortDto> items) {
        List<PortSpec> result = new ArrayList<>();
        for (RequirementSpecDto.PortDto item : nullSafe(items)) {
            result.add(new PortSpec(
                    requireText(item.protocol(), "ports[].protocol").toUpperCase(Locale.ROOT),
                    item.dstPortRange() == null || item.dstPortRange().isBlank()
                            ? "0-65535" : item.dstPortRange().trim()));
        }
        return List.copyOf(result);
    }

    private static NetworkConstraints constraints(RequirementSpecDto.ConstraintsDto dto) {
        if (dto == null) {
            throw new LlmOutputException("LLM 未给出 constraints");
        }
        return new NetworkConstraints(
                requireAddressPool(dto.addressPool()),
                dto.maxSubnets() == null ? DEFAULT_MAX_SUBNETS : dto.maxSubnets(),
                dto.redundancy() == null
                        ? Redundancy.NONE
                        : parseEnum(Redundancy.class, dto.redundancy(), "constraints.redundancy"),
                dto.maxLatencyMs() == null ? 0 : dto.maxLatencyMs(),
                dto.linkProvisioningFactor() == null
                        ? NetworkConstraints.DEFAULT_LINK_PROVISIONING_FACTOR
                        : dto.linkProvisioningFactor());
    }

    private static String requireAddressPool(String addressPool) {
        String value = requireText(addressPool, "constraints.addressPool");
        int slash = value.indexOf('/');
        if (slash < 0) {
            throw new LlmOutputException("LLM 给出的地址池不是 CIDR 形式: " + value);
        }
        try {
            Ipv4.parse(value.substring(0, slash));
            int prefixLength = Integer.parseInt(value.substring(slash + 1));
            if (prefixLength < 0 || prefixLength > MAX_PREFIX_LENGTH) {
                throw new LlmOutputException("LLM 给出的地址池前缀长度非法: " + value);
            }
        } catch (IllegalArgumentException e) {
            throw new LlmOutputException("LLM 给出的地址池非法: " + value, e);
        }
        return value;
    }

    private static String designNotes(String designNotes) {
        if (designNotes == null || designNotes.isBlank()) {
            throw new LlmOutputException("LLM 未给出 designNotes");
        }
        return designNotes.trim();
    }

    private static List<Acl> securityAcls(List<PlanSkeletonDto.SecurityAclDto> items,
                                          List<SubnetAllocation> subnets) {
        List<Acl> result = new ArrayList<>();
        for (PlanSkeletonDto.SecurityAclDto item : nullSafe(items)) {
            String deptName = requireText(item.deptName(), "securityAcls[].deptName");
            SubnetAllocation subnet = requireSubnet(deptName, subnets);
            String aclName = item.name() == null || item.name().isBlank()
                    ? ACL_NAME_PREFIX + deptName
                    : item.name().trim();
            result.add(new Acl(aclName, TopologyDesigner.PRIMARY_CORE_ID,
                    TopologyDesigner.sviName(subnet),
                    direction(item.direction()),
                    AclPurpose.SECURITY,
                    rules(aclName, item.rules(), subnets)));
        }
        return List.copyOf(result);
    }

    private static List<AclRule> rules(String aclName, List<PlanSkeletonDto.AclRuleDto> items,
                                       List<SubnetAllocation> subnets) {
        List<AclRule> result = new ArrayList<>();
        int seq = ACL_SEQ_START;
        for (PlanSkeletonDto.AclRuleDto item : nullSafe(items)) {
            result.add(new AclRule(seq,
                    parseEnum(AclAction.class, item.action(), "securityAcls[].rules[].action"),
                    protocol(item.protocol()),
                    cidrOf(item.srcDept(), subnets),
                    cidrOf(item.dstDept(), subnets),
                    portRange(item.dstPortRange()),
                    item.description() == null ? "" : item.description().trim()));
            seq += ACL_SEQ_STEP;
        }
        if (result.isEmpty()) {
            throw new LlmOutputException("LLM 给出的安全 ACL " + aclName + " 未包含任何规则");
        }
        return List.copyOf(result);
    }

    private static Direction direction(String value) {
        if (value == null || value.isBlank()) {
            return Direction.IN;
        }
        return parseEnum(Direction.class, value, "securityAcls[].direction");
    }

    private static String protocol(String value) {
        if (value == null || value.isBlank()) {
            return AclEvaluator.ANY_PROTOCOL;
        }
        String protocol = value.trim();
        return AclEvaluator.ANY_PROTOCOL.equalsIgnoreCase(protocol)
                ? AclEvaluator.ANY_PROTOCOL
                : protocol.toUpperCase(Locale.ROOT);
    }

    private static String portRange(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static String cidrOf(String deptName, List<SubnetAllocation> subnets) {
        if (deptName == null || deptName.isBlank() || ANY_DEPT.equalsIgnoreCase(deptName.trim())) {
            return AclEvaluator.ANY_CIDR;
        }
        SubnetAllocation subnet = requireSubnet(deptName.trim(), subnets);
        return subnet.networkAddress() + "/" + subnet.prefixLength();
    }

    private static SubnetAllocation requireSubnet(String deptName, List<SubnetAllocation> subnets) {
        for (SubnetAllocation subnet : subnets) {
            if (deptName.equals(subnet.deptName())) {
                return subnet;
            }
        }
        throw new LlmOutputException("LLM 引用了不存在的部门: " + deptName);
    }

    private static List<Link> linkProposals(List<PlanSkeletonDto.LinkProposalDto> items) {
        List<Link> result = new ArrayList<>();
        int index = 0;
        for (PlanSkeletonDto.LinkProposalDto item : nullSafe(items)) {
            index++;
            result.add(new Link(LINK_PROPOSAL_ID_PREFIX + index,
                    requireText(item.fromDept(), "linkProposals[].fromDept"),
                    PROPOSAL_UNSET,
                    requireText(item.toDept(), "linkProposals[].toDept"),
                    PROPOSAL_UNSET,
                    item.bandwidthMbps() == null ? 0 : Math.max(0, item.bandwidthMbps()),
                    0, 0, true));
        }
        return List.copyOf(result);
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new LlmOutputException("LLM 未给出字段 " + field);
        }
        return value.trim();
    }

    private static int requirePositive(Integer value, String field) {
        if (value == null || value <= 0) {
            throw new LlmOutputException("LLM 给出的字段 " + field + " 必须为正整数，实际为 " + value);
        }
        return value;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field) {
        if (value == null || value.isBlank()) {
            throw new LlmOutputException("LLM 未给出字段 " + field);
        }
        try {
            return Enum.valueOf(type, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new LlmOutputException("LLM 给出的字段 " + field + " 取值非法: " + value, e);
        }
    }

    private static <T> List<T> nullSafe(List<T> items) {
        return items == null ? List.of() : items;
    }
}