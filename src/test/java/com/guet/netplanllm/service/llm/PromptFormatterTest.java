package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.requirement.Department;
import com.guet.netplanllm.algorithm.requirement.InterconnectRule;
import com.guet.netplanllm.algorithm.requirement.IsolationLevel;
import com.guet.netplanllm.algorithm.requirement.IsolationRule;
import com.guet.netplanllm.algorithm.requirement.NetworkConstraints;
import com.guet.netplanllm.algorithm.requirement.PortSpec;
import com.guet.netplanllm.algorithm.requirement.Redundancy;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PromptFormatterTest {

    private static final RequirementSpec SPEC = new RequirementSpec("研发部与财务部需互通",
            List.of(new Department("研发部", 100, true), new Department("财务部", 50, false)),
            List.of(new InterconnectRule("研发部", "财务部",
                    List.of(new PortSpec("TCP", "80"), new PortSpec("UDP", "5000-5100")), 0)),
            List.of(new IsolationRule("财务部", "研发部", IsolationLevel.RESTRICTED,
                    List.of(new PortSpec("TCP", "443")))),
            new NetworkConstraints("10.0.0.0/16", 5, Redundancy.DUAL_CORE, 20, 1.25));

    @Test
    @DisplayName("需求摘要覆盖部门互联隔离与约束")
    void requirementSummaryCoversDepartmentsInterconnectIsolationAndConstraints() {
        String summary = PromptFormatter.requirementSummary(SPEC);

        assertTrue(summary.contains("研发部：主机 100 台，需要访问互联网"));
        assertTrue(summary.contains("财务部：主机 50 台，不需要访问互联网"));
        assertTrue(summary.contains("研发部 → 财务部"));
        assertTrue(summary.contains("TCP:80、UDP:5000-5100"));
        assertTrue(summary.contains("财务部 → 研发部：RESTRICTED"));
        assertTrue(summary.contains("地址池：10.0.0.0/16"));
        assertTrue(summary.contains("冗余模式：DUAL_CORE"));
        assertTrue(summary.contains("时延上限：20 ms"));
    }

    @Test
    @DisplayName("无互联与隔离需求时摘要标注无")
    void requirementSummaryMarksNoneWhenNoInterconnectOrIsolation() {
        RequirementSpec empty = new RequirementSpec("仅一个部门",
                List.of(new Department("运维部", 10, false)), List.of(), List.of(),
                new NetworkConstraints("192.168.0.0/24", 5, Redundancy.NONE, 0, 1.25));

        String summary = PromptFormatter.requirementSummary(empty);

        assertTrue(summary.contains("部门互联需求：\n- 无"));
        assertTrue(summary.contains("部门隔离需求：\n- 无"));
        assertTrue(summary.contains("时延上限：0 ms（0 表示需求未声明）"));
    }

    @Test
    @DisplayName("子网表只输出编址事实不输出带宽")
    void subnetTableEmitsAddressingFactsOnlyWithoutBandwidth() {
        String table = PromptFormatter.subnetTable(List.of(subnet("研发部", "VLAN10", "10.0.0.0", 25)));

        assertTrue(table.startsWith("部门名 | 子网ID | CIDR | 网关 | VLAN"));
        assertTrue(table.contains("研发部 | SUBNET-VLAN10 | 10.0.0.0/25 | 10.0.0.1 | VLAN10"));
        assertFalse(table.contains("Mbps"));
    }

    private static SubnetAllocation subnet(String dept, String vlanId, String networkAddress, int prefixLength) {
        return new SubnetAllocation(dept, vlanId, "SUBNET-" + vlanId, prefixLength, networkAddress,
                networkAddress, "10.0.0.1", "10.0.0.2", "10.0.0.126", 126, 100, 0.79);
    }
}