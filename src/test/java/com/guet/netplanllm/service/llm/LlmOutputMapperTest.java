package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.algorithm.acl.Acl;
import com.guet.netplanllm.algorithm.acl.AclAction;
import com.guet.netplanllm.algorithm.acl.AclEvaluator;
import com.guet.netplanllm.algorithm.acl.AclPurpose;
import com.guet.netplanllm.algorithm.acl.AclRule;
import com.guet.netplanllm.algorithm.acl.Direction;
import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.plan.PlanSkeleton;
import com.guet.netplanllm.algorithm.requirement.Department;
import com.guet.netplanllm.algorithm.requirement.IsolationLevel;
import com.guet.netplanllm.algorithm.requirement.NetworkConstraints;
import com.guet.netplanllm.algorithm.requirement.PortSpec;
import com.guet.netplanllm.algorithm.requirement.Redundancy;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;
import com.guet.netplanllm.algorithm.topology.Link;
import com.guet.netplanllm.algorithm.topology.TopologyDesigner;
import com.guet.netplanllm.service.llm.dto.PlanSkeletonDto;
import com.guet.netplanllm.service.llm.dto.RequirementSpecDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmOutputMapperTest {

    private static final List<SubnetAllocation> SUBNETS = List.of(
            subnet("研发部", "VLAN10", "10.0.0.0", 25),
            subnet("财务部", "VLAN20", "10.0.0.128", 26));

    @Test
    @DisplayName("需求解析按默认值补齐约束字段")
    void fillsConstraintDefaultsWhenParsingRequirement() {
        RequirementSpecDto dto = new RequirementSpecDto(
                List.of(new RequirementSpecDto.DepartmentDto("研发部", 100, true),
                        new RequirementSpecDto.DepartmentDto("财务部", 50, null)),
                List.of(new RequirementSpecDto.InterconnectDto("研发部", "财务部",
                        List.of(new RequirementSpecDto.PortDto("tcp", "80")), null)),
                List.of(new RequirementSpecDto.IsolationDto("财务部", "研发部", "restricted",
                        List.of(new RequirementSpecDto.PortDto("TCP", null)))),
                new RequirementSpecDto.ConstraintsDto("10.0.0.0/16", null, null, null, null));

        RequirementSpec spec = LlmOutputMapper.toRequirementSpec("原始需求", dto);

        assertEquals("原始需求", spec.rawText());
        assertEquals(2, spec.departments().size());
        assertEquals(new Department("财务部", 50, false), spec.departments().get(1));
        assertEquals(0, spec.interconnects().get(0).bandwidthMbps());
        assertEquals("TCP", spec.interconnects().get(0).ports().get(0).protocol());
        assertEquals(new PortSpec("TCP", "0-65535"), spec.isolations().get(0).ports().get(0));
        assertEquals(IsolationLevel.RESTRICTED, spec.isolations().get(0).level());
        assertEquals(5, spec.constraints().maxSubnets());
        assertEquals(Redundancy.NONE, spec.constraints().redundancy());
        assertEquals(0, spec.constraints().maxLatencyMs());
        assertEquals(NetworkConstraints.DEFAULT_LINK_PROVISIONING_FACTOR,
                spec.constraints().linkProvisioningFactor());
    }

    @Test
    @DisplayName("需求解析拒绝空部门列表")
    void rejectsEmptyDepartmentListWhenParsingRequirement() {
        RequirementSpecDto dto = new RequirementSpecDto(List.of(), List.of(), List.of(),
                new RequirementSpecDto.ConstraintsDto("10.0.0.0/16", 5, "NONE", 0, 1.25));

        LlmOutputException error = assertThrows(LlmOutputException.class,
                () -> LlmOutputMapper.toRequirementSpec("原始需求", dto));

        assertTrue(error.getMessage().contains("部门"));
    }

    @Test
    @DisplayName("需求解析拒绝非法地址池")
    void rejectsInvalidAddressPoolWhenParsingRequirement() {
        RequirementSpecDto dto = new RequirementSpecDto(
                List.of(new RequirementSpecDto.DepartmentDto("研发部", 10, false)),
                List.of(), List.of(),
                new RequirementSpecDto.ConstraintsDto("10.0.0.0", 5, "NONE", 0, 1.25));

        assertThrows(LlmOutputException.class, () -> LlmOutputMapper.toRequirementSpec("原始需求", dto));
    }

    @Test
    @DisplayName("规划骨架把部门名映射为核心SVI上的入向ACL")
    void mapsDepartmentNameToInboundAclOnCoreSvi() {
        PlanSkeletonDto dto = new PlanSkeletonDto("按最小权限开放研发到财务的 80 端口",
                List.of(new PlanSkeletonDto.SecurityAclDto("SEC-研发部", "研发部", "IN",
                        List.of(new PlanSkeletonDto.AclRuleDto("PERMIT", "tcp", "研发部", "财务部", "80", "开放 Web"),
                                new PlanSkeletonDto.AclRuleDto("DENY", "ip", "ANY", "ANY", null, "兜底拒绝"))),
                        new PlanSkeletonDto.SecurityAclDto(null, "财务部", null,
                                List.of(new PlanSkeletonDto.AclRuleDto("DENY", "ip", "ANY", "ANY", null, "财务部默认拒绝")))),
                List.of(new PlanSkeletonDto.LinkProposalDto("研发部", "财务部", 1000)));

        PlanSkeleton skeleton = LlmOutputMapper.toPlanSkeleton(dto, SUBNETS);

        Acl research = skeleton.securityAcls().get(0);
        assertEquals("SEC-研发部", research.name());
        assertEquals(TopologyDesigner.PRIMARY_CORE_ID, research.deviceId());
        assertEquals("SVI" + "VLAN10", research.interfaceName());
        assertEquals(Direction.IN, research.direction());
        assertEquals(AclPurpose.SECURITY, research.purpose());
        assertEquals(10, research.rules().get(0).seq());
        assertEquals(20, research.rules().get(1).seq());
        assertEquals(AclAction.PERMIT, research.rules().get(0).action());
        assertEquals("10.0.0.0/25", research.rules().get(0).srcCidr());
        assertEquals("10.0.0.128/26", research.rules().get(0).dstCidr());
        assertEquals("80", research.rules().get(0).dstPortRange());
        assertEquals(AclEvaluator.ANY_CIDR, research.rules().get(1).srcCidr());
        assertEquals(AclEvaluator.ANY_PROTOCOL, research.rules().get(1).protocol());
        assertEquals("SEC-财务部", skeleton.securityAcls().get(1).name());
        assertEquals("按最小权限开放研发到财务的 80 端口", skeleton.designNotes());
        assertEquals(1, skeleton.linkProposals().size());
    }

    @Test
    @DisplayName("规划骨架拒绝引用不存在的部门")
    void rejectsAclReferencingUnknownDepartment() {
        PlanSkeletonDto dto = new PlanSkeletonDto("说明",
                List.of(new PlanSkeletonDto.SecurityAclDto("SEC-人事部", "人事部", "IN",
                        List.of(new PlanSkeletonDto.AclRuleDto("DENY", "ip", "ANY", "ANY", null, "默认拒绝")))),
                List.of());

        LlmOutputException error = assertThrows(LlmOutputException.class,
                () -> LlmOutputMapper.toPlanSkeleton(dto, SUBNETS));

        assertTrue(error.getMessage().contains("人事部"));
    }

    @Test
    @DisplayName("规划骨架拒绝空规则ACL与缺失设计说明")
    void rejectsAclWithEmptyRulesAndMissingDesignNotes() {
        PlanSkeletonDto emptyRules = new PlanSkeletonDto("说明",
                List.of(new PlanSkeletonDto.SecurityAclDto("SEC-研发部", "研发部", "IN", List.of())), List.of());
        PlanSkeletonDto noNotes = new PlanSkeletonDto("  ",
                List.of(), List.of(new PlanSkeletonDto.LinkProposalDto("研发部", "财务部", 0)));

        assertThrows(LlmOutputException.class, () -> LlmOutputMapper.toPlanSkeleton(emptyRules, SUBNETS));
        assertThrows(LlmOutputException.class, () -> LlmOutputMapper.toPlanSkeleton(noNotes, SUBNETS));
    }

    @Test
    @DisplayName("链路建议只作为参考记录")
    void keepsLinkProposalAsReferenceOnly() {
        PlanSkeleton skeleton = LlmOutputMapper.toPlanSkeleton(
                new PlanSkeletonDto("说明", List.of(),
                        List.of(new PlanSkeletonDto.LinkProposalDto("研发部", "财务部", 1000))), SUBNETS);

        Link proposal = skeleton.linkProposals().get(0);
        assertEquals("LLM-PROPOSAL-1", proposal.linkId());
        assertEquals("研发部", proposal.fromDevice());
        assertEquals("财务部", proposal.toDevice());
        assertEquals(1000, proposal.bandwidthMbps());
    }

    private static SubnetAllocation subnet(String dept, String vlanId, String networkAddress, int prefixLength) {
        return new SubnetAllocation(dept, vlanId, "SUBNET-" + vlanId, prefixLength, networkAddress,
                networkAddress, networkAddress, networkAddress, networkAddress, 126, 100, 0.79);
    }
}