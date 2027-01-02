package com.guet.netplanllm.service.llm;

import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.requirement.Department;
import com.guet.netplanllm.algorithm.requirement.InterconnectRule;
import com.guet.netplanllm.algorithm.requirement.IsolationRule;
import com.guet.netplanllm.algorithm.requirement.NetworkConstraints;
import com.guet.netplanllm.algorithm.requirement.PortSpec;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;

import java.util.List;

public final class PromptFormatter {

    private static final String LINE_BREAK = "\n";

    private PromptFormatter() {
    }

    public static String requirementSummary(RequirementSpec spec) {
        StringBuilder text = new StringBuilder();
        text.append("部门清单：").append(LINE_BREAK);
        for (Department department : spec.departments()) {
            text.append("- ").append(department.name())
                    .append("：主机 ").append(department.hostCount()).append(" 台，")
                    .append(department.internetAccess() ? "需要访问互联网" : "不需要访问互联网")
                    .append(LINE_BREAK);
        }
        text.append(LINE_BREAK).append("部门互联需求：").append(LINE_BREAK);
        if (spec.interconnects().isEmpty()) {
            text.append("- 无").append(LINE_BREAK);
        }
        for (InterconnectRule rule : spec.interconnects()) {
            text.append("- ").append(rule.from()).append(" → ").append(rule.to())
                    .append("：声明带宽 ").append(rule.bandwidthMbps())
                    .append(" Mbps（0 表示由系统按主机数推导），放行端口 ")
                    .append(portList(rule.ports()))
                    .append(LINE_BREAK);
        }
        text.append(LINE_BREAK).append("部门隔离需求：").append(LINE_BREAK);
        if (spec.isolations().isEmpty()) {
            text.append("- 无").append(LINE_BREAK);
        }
        for (IsolationRule rule : spec.isolations()) {
            text.append("- ").append(rule.from()).append(" → ").append(rule.to())
                    .append("：").append(rule.level())
                    .append("，放行端口 ").append(portList(rule.ports()))
                    .append(LINE_BREAK);
        }
        NetworkConstraints constraints = spec.constraints();
        text.append(LINE_BREAK).append("约束：").append(LINE_BREAK);
        text.append("- 地址池：").append(constraints.addressPool()).append(LINE_BREAK);
        text.append("- 子网上限：").append(constraints.maxSubnets()).append(LINE_BREAK);
        text.append("- 冗余模式：").append(constraints.redundancy()).append(LINE_BREAK);
        text.append("- 时延上限：").append(constraints.maxLatencyMs()).append(" ms（0 表示需求未声明）").append(LINE_BREAK);
        text.append("- 链路带宽余量系数：").append(constraints.linkProvisioningFactor()).append(LINE_BREAK);
        return text.toString();
    }

    public static String subnetTable(List<SubnetAllocation> subnets) {
        StringBuilder text = new StringBuilder();
        text.append("部门名 | 子网ID | CIDR | 网关 | VLAN").append(LINE_BREAK);
        for (SubnetAllocation subnet : subnets) {
            text.append(subnet.deptName()).append(" | ")
                    .append(subnet.subnetId()).append(" | ")
                    .append(subnet.networkAddress()).append('/').append(subnet.prefixLength()).append(" | ")
                    .append(subnet.gatewayIp()).append(" | ")
                    .append(subnet.vlanId()).append(LINE_BREAK);
        }
        return text.toString();
    }

    private static String portList(List<PortSpec> ports) {
        if (ports.isEmpty()) {
            return "无";
        }
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < ports.size(); i++) {
            if (i > 0) {
                text.append("、");
            }
            PortSpec port = ports.get(i);
            text.append(port.protocol()).append(':').append(port.dstPortRange());
        }
        return text.toString();
    }
}