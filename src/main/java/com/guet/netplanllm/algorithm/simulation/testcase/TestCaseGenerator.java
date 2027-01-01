package com.guet.netplanllm.algorithm.simulation.testcase;

import com.guet.netplanllm.algorithm.acl.AclEvaluator;
import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.plan.NetworkPlan;
import com.guet.netplanllm.algorithm.plan.PlanAssembler;
import com.guet.netplanllm.algorithm.requirement.Department;
import com.guet.netplanllm.algorithm.requirement.InterconnectRule;
import com.guet.netplanllm.algorithm.requirement.IsolationLevel;
import com.guet.netplanllm.algorithm.requirement.IsolationRule;
import com.guet.netplanllm.algorithm.requirement.PortSpec;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;
import com.guet.netplanllm.algorithm.simulation.SimulationConstants;
import com.guet.netplanllm.algorithm.simulation.TrafficPattern;
import com.guet.netplanllm.algorithm.topology.Link;
import com.guet.netplanllm.algorithm.topology.TopologyIndex;
import com.guet.netplanllm.algorithm.validation.connectivity.HopByHopTracer;
import com.guet.netplanllm.algorithm.validation.connectivity.HopTrace;
import com.guet.netplanllm.algorithm.validation.connectivity.TraceOutcome;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class TestCaseGenerator {

    private static final int FUNCTIONAL_PACKET_COUNT = 20;

    private static final int FUNCTIONAL_PACKET_SIZE_BYTES = 1000;

    private static final int CAPACITY_PACKET_SIZE_BYTES = 1000;

    private static final int OVERLOAD_PACKET_COUNT = 10000;

    private static final int BURST_PACKET_COUNT = 2000;

    private static final double BURST_INTENSITY = 0.2;

    private static final int MAX_PORT = 65535;

    private static final int MIN_PORT_RULE_COUNT = 2;

    private static final String KEY_SEPARATOR = "|";

    private static final String CASE_ID_SEPARATOR = "-";

    private static final String INTRA_PREFIX = "TC-INTRA";

    private static final String REACH_PREFIX = "TC-REACH";

    private static final String BLOCK_PREFIX = "TC-BLOCK";

    private static final String INTERNET_PREFIX = "TC-NET";

    private static final String OVERLOAD_PREFIX = "TC-CAP-CR";

    private static final String BURST_PREFIX = "TC-CAP-BURST";

    private static final String CAPACITY_PROBE_CASE_ID = "TC-CAP-PROBE";

    private static final String INTERNET_DEPT = "互联网";

    private static final String ANY_PORT_TEXT = "";

    private TestCaseGenerator() {
    }

    public static TestCaseSet generate(NetworkPlan plan, RequirementSpec spec) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(spec, "spec");
        List<SubnetAllocation> subnets = plan.addressPlan().subnets();
        Map<String, SubnetAllocation> deptSubnets = deptSubnets(subnets);
        TopologyIndex index = TopologyIndex.build(plan.topologyPlan(), subnets);
        List<String> notes = new ArrayList<>();

        List<TestCase> cases = new ArrayList<>(intraDeptCases(deptSubnets));
        cases.addAll(crossDeptCases(spec, deptSubnets, notes));
        cases.addAll(internetCases(spec, plan, deptSubnets));
        int functionalGenerated = cases.size();

        int portRuleCount = portRuleCount(spec);
        int limit = caseLimit(spec, portRuleCount);
        if (cases.size() > limit) {
            throw new IllegalStateException("功能用例 " + cases.size() + " 条超过规模上界 " + limit
                    + " 条（部门数² × 端口规则数），生成规则或端口规则计数已被破坏");
        }

        List<TestCase> capacityCases = capacityCases(spec, plan, index, deptSubnets, notes);
        cases.addAll(capacityCases);
        return new TestCaseSet(List.copyOf(cases),
                describe(spec, portRuleCount, limit, functionalGenerated, capacityCases, notes));
    }

    private static List<TestCase> intraDeptCases(Map<String, SubnetAllocation> deptSubnets) {
        List<TestCase> cases = new ArrayList<>();
        for (SubnetAllocation subnet : deptSubnets.values()) {
            cases.add(functionalCase(caseId(INTRA_PREFIX, subnet.deptName(), subnet.deptName()),
                    subnet.deptName(), subnet.deptName(), subnet.firstHostIp(), subnet.lastHostIp(),
                    AclEvaluator.ANY_PROTOCOL, 0, Expectation.SHOULD_REACH,
                    "部门内 VLAN 可达性：" + subnet.deptName() + " 最小主机 " + subnet.firstHostIp()
                            + " → 最大主机 " + subnet.lastHostIp()));
        }
        return cases;
    }

    private static List<TestCase> crossDeptCases(RequirementSpec spec, Map<String, SubnetAllocation> deptSubnets,
                                                 List<String> notes) {
        List<TestCase> cases = new ArrayList<>();
        for (Department from : spec.departments()) {
            for (Department to : spec.departments()) {
                if (from.name().equals(to.name())) {
                    continue;
                }
                SubnetAllocation src = requireDept(deptSubnets, from.name());
                SubnetAllocation dst = requireDept(deptSubnets, to.name());
                List<PortSpec> interconnectPorts = interconnectPorts(spec, from.name(), to.name());
                Optional<IsolationRule> isolation = isolationRule(spec, from.name(), to.name());
                IsolationLevel level = isolation.map(IsolationRule::level).orElse(IsolationLevel.ALLOW);
                if (level == IsolationLevel.DENY) {
                    appendDenyCases(cases, from.name(), to.name(), src, dst, interconnectPorts);
                } else if (level == IsolationLevel.RESTRICTED) {
                    appendRestrictedCases(cases, from.name(), to.name(), src, dst,
                            isolation.map(IsolationRule::ports).orElse(List.of()), notes);
                } else {
                    List<PortSpec> allowPorts = new ArrayList<>(interconnectPorts);
                    isolation.ifPresent(rule -> allowPorts.addAll(rule.ports()));
                    appendAllowCases(cases, from.name(), to.name(), src, dst, allowPorts);
                }
            }
        }
        return cases;
    }

    private static void appendDenyCases(List<TestCase> cases, String from, String to,
                                        SubnetAllocation src, SubnetAllocation dst,
                                        List<PortSpec> interconnectPorts) {
        List<PortSpec> probes = interconnectPorts.isEmpty() ? List.of(anyPort()) : interconnectPorts;
        for (PortSpec probe : distinctProbes(probes)) {
            String protocol = protocolOf(probe);
            int dstPort = probePort(probe);
            cases.add(functionalCase(caseId(BLOCK_PREFIX, from, to, protocol, dstPort), from, to,
                    src.firstHostIp(), dst.firstHostIp(), protocol, dstPort, Expectation.SHOULD_BLOCK,
                    "跨部门隔离（DENY）：" + from + " → " + to + " 的 " + protocol + "/" + dstPort
                            + " 应被拦截"));
        }
    }

    private static void appendRestrictedCases(List<TestCase> cases, String from, String to,
                                              SubnetAllocation src, SubnetAllocation dst,
                                              List<PortSpec> permitted, List<String> notes) {
        for (PortSpec port : distinctProbes(permitted)) {
            String protocol = protocolOf(port);
            int dstPort = probePort(port);
            cases.add(functionalCase(caseId(REACH_PREFIX, from, to, protocol, dstPort), from, to,
                    src.firstHostIp(), dst.firstHostIp(), protocol, dstPort, Expectation.SHOULD_REACH,
                    "跨部门受限放行（RESTRICTED）：" + from + " → " + to + " 的 " + protocol + "/" + dstPort
                            + " 应可达"));
        }
        Optional<PortSpec> forbidden = forbiddenPort(permitted);
        if (forbidden.isEmpty()) {
            notes.add("部门对 " + from + " → " + to + " 的 RESTRICTED 放行端口已覆盖全部端口，"
                    + "无封禁端口可探测，未生成封禁用例");
            return;
        }
        PortSpec probe = forbidden.get();
        String protocol = protocolOf(probe);
        int dstPort = probePort(probe);
        cases.add(functionalCase(caseId(BLOCK_PREFIX, from, to, protocol, dstPort), from, to,
                src.firstHostIp(), dst.firstHostIp(), protocol, dstPort, Expectation.SHOULD_BLOCK,
                "跨部门受限隔离（RESTRICTED）：" + from + " → " + to + " 未放行的 " + protocol + "/" + dstPort
                        + " 应被拦截"));
    }

    private static void appendAllowCases(List<TestCase> cases, String from, String to,
                                         SubnetAllocation src, SubnetAllocation dst,
                                         List<PortSpec> interconnectPorts) {
        if (interconnectPorts.isEmpty()) {
            return;
        }
        for (PortSpec port : distinctProbes(interconnectPorts)) {
            String protocol = protocolOf(port);
            int dstPort = probePort(port);
            cases.add(functionalCase(caseId(REACH_PREFIX, from, to, protocol, dstPort), from, to,
                    src.firstHostIp(), dst.firstHostIp(), protocol, dstPort, Expectation.SHOULD_REACH,
                    "跨部门互联（Interconnect）：" + from + " → " + to + " 的 " + protocol + "/" + dstPort
                            + " 应可达"));
        }
    }

    private static List<TestCase> internetCases(RequirementSpec spec, NetworkPlan plan,
                                                Map<String, SubnetAllocation> deptSubnets) {
        List<Department> online = spec.departments().stream().filter(Department::internetAccess).toList();
        if (online.isEmpty()) {
            return List.of();
        }
        SubnetAllocation exit = PlanAssembler.exitSubnet(plan.addressPlan().subnets())
                .orElseThrow(() -> new IllegalStateException("需求声明了互联网访问，但编址结果中没有出口子网"));
        List<TestCase> cases = new ArrayList<>();
        for (Department dept : online) {
            SubnetAllocation src = requireDept(deptSubnets, dept.name());
            cases.add(functionalCase(caseId(INTERNET_PREFIX, dept.name(), INTERNET_DEPT),
                    dept.name(), INTERNET_DEPT, src.firstHostIp(), exit.firstHostIp(),
                    AclEvaluator.ANY_PROTOCOL, 0, Expectation.SHOULD_REACH,
                    "互联网访问：" + dept.name() + " 代表主机 " + src.firstHostIp() + " → 出口设备 "
                            + exit.firstHostIp()));
        }
        return cases;
    }

    private static List<TestCase> capacityCases(RequirementSpec spec, NetworkPlan plan, TopologyIndex index,
                                                Map<String, SubnetAllocation> deptSubnets, List<String> notes) {
        List<Demand> demands = interconnectDemands(spec, plan, index, deptSubnets, notes);
        if (demands.isEmpty()) {
            return List.of();
        }
        Map<String, Link> linkById = linkById(plan);
        List<TestCase> cases = new ArrayList<>();
        int overloadCount = 0;
        int burstCount = 0;
        for (Map.Entry<String, List<Demand>> entry : demandsByLink(demands).entrySet()) {
            String linkId = entry.getKey();
            List<Demand> onLink = entry.getValue();
            Link link = linkById.get(linkId);
            if (link == null) {
                throw new IllegalStateException("拓扑中不存在有向链路: " + linkId);
            }
            int aggregateMbps = onLink.stream().mapToInt(Demand::rateMbps).sum();
            if (aggregateMbps > link.bandwidthMbps()) {
                List<Demand> group = largestGroup(onLink);
                int groupMbps = group.stream().mapToInt(Demand::rateMbps).sum();
                if (groupMbps > link.bandwidthMbps()) {
                    assertSameDirectedPath(group, linkId);
                    overloadCount++;
                    cases.add(overloadCase(caseId(OVERLOAD_PREFIX, overloadCount),
                            link, group, aggregateMbps));
                } else {
                    notes.add("有向链路 " + linkId + " 同向合计 " + aggregateMbps + " Mbps 超过带宽 "
                            + link.bandwidthMbps() + " Mbps，但由 " + distinctFlowCount(onLink)
                            + " 组无法在同一用例内并发的需求（不同五元组或不同速率）共同造成，未生成容量用例");
                }
                continue;
            }
            Optional<TestCase> burstCase = burstCase(caseId(BURST_PREFIX, burstCount + 1),
                    link, largestGroup(onLink), spec.constraints().maxLatencyMs(), notes);
            if (burstCase.isPresent()) {
                burstCount++;
                cases.add(burstCase.get());
            }
        }
        return cases;
    }

    private static TestCase overloadCase(String caseId, Link link, List<Demand> group, int aggregateMbps) {
        Demand demand = group.getFirst();
        int totalMbps = demand.rateMbps() * group.size();
        return new TestCase(caseId, demand.from(), demand.to(), demand.srcIp(), demand.dstIp(),
                demand.protocol(), demand.dstPort(), OVERLOAD_PACKET_COUNT, CAPACITY_PACKET_SIZE_BYTES,
                0.0, intervalMs(demand.rateMbps(), CAPACITY_PACKET_SIZE_BYTES),
                TrafficPattern.CONSTANT_RATE, 0.0, group.size(), Expectation.SHOULD_REACH,
                "容量场景（持续过载）：有向链路 " + link.linkId() + " 上 " + group.size() + " 条 "
                        + demand.rateMbps() + " Mbps 同向流叠加 " + totalMbps + " Mbps > 带宽 "
                        + link.bandwidthMbps() + " Mbps（链路同向合计 " + aggregateMbps
                        + " Mbps），应触发队列溢出");
    }

    private static Optional<TestCase> burstCase(String caseId, Link link, List<Demand> group,
                                                int maxLatencyMs, List<String> notes) {
        int burstSize = burstSize();
        if (maxLatencyMs <= 0) {
            notes.add("有向链路 " + link.linkId() + " 未声明时延 SLA（maxLatencyMs = 0），"
                    + "无法判定突发劣化，未生成突发用例");
            return Optional.empty();
        }
        if (burstSize > link.queueCapacityPackets()) {
            notes.add("有向链路 " + link.linkId() + " 队列容量 " + link.queueCapacityPackets()
                    + " 包小于突发簇 " + burstSize + " 包，突发会退化成队列溢出，未生成突发劣化用例");
            return Optional.empty();
        }
        double queueDelayMs = burstSize * serviceTimeMs(CAPACITY_PACKET_SIZE_BYTES, link.bandwidthMbps());
        if (queueDelayMs <= maxLatencyMs) {
            return Optional.empty();
        }
        Demand demand = group.getFirst();
        return Optional.of(new TestCase(caseId, demand.from(), demand.to(), demand.srcIp(), demand.dstIp(),
                demand.protocol(), demand.dstPort(), BURST_PACKET_COUNT, CAPACITY_PACKET_SIZE_BYTES,
                0.0, intervalMs(demand.rateMbps(), CAPACITY_PACKET_SIZE_BYTES),
                TrafficPattern.BURST, BURST_INTENSITY, 1, Expectation.SHOULD_REACH,
                "容量场景（突发劣化）：有向链路 " + link.linkId() + " 上 " + demand.rateMbps()
                        + " Mbps 单流突发（每簇 " + burstSize + " 包），排队时延约 " + Math.round(queueDelayMs)
                        + " ms > SLA " + maxLatencyMs + " ms"));
    }

    private static List<Demand> interconnectDemands(RequirementSpec spec, NetworkPlan plan, TopologyIndex index,
                                                    Map<String, SubnetAllocation> deptSubnets, List<String> notes) {
        List<Demand> demands = new ArrayList<>();
        for (InterconnectRule rule : spec.interconnects()) {
            SubnetAllocation src = requireDept(deptSubnets, rule.from());
            SubnetAllocation dst = requireDept(deptSubnets, rule.to());
            int rateMbps = PlanAssembler.ruleRate(rule, spec);
            List<PortSpec> probes = distinctProbes(rule.ports());
            Optional<Demand> demand = Optional.empty();
            for (PortSpec port : probes.isEmpty() ? List.of(anyPort()) : probes) {
                String protocol = protocolOf(port);
                int dstPort = probePort(port);
                List<String> linkIds = linkPath(plan, index, src.firstHostIp(), dst.firstHostIp(),
                        protocol, dstPort);
                if (linkIds.isEmpty()) {
                    continue;
                }
                demand = Optional.of(new Demand(rule.from(), rule.to(), src.firstHostIp(), dst.firstHostIp(),
                        protocol, dstPort, rateMbps, linkIds));
                break;
            }
            if (demand.isEmpty()) {
                notes.add("互联需求 " + rule.from() + " → " + rule.to() + " 的声明端口在当前方案下均不可达"
                        + "（路由或 ACL 阻断），未参与容量核算");
                continue;
            }
            demands.add(demand.get());
        }
        return demands;
    }

    private static Map<String, List<Demand>> demandsByLink(List<Demand> demands) {
        Map<String, List<Demand>> byLink = new LinkedHashMap<>();
        for (Demand demand : demands) {
            for (String linkId : demand.linkIds()) {
                byLink.computeIfAbsent(linkId, key -> new ArrayList<>()).add(demand);
            }
        }
        return byLink;
    }

    private static List<Demand> largestGroup(List<Demand> demands) {
        Map<String, List<Demand>> groups = new LinkedHashMap<>();
        for (Demand demand : demands) {
            groups.computeIfAbsent(demand.flowKey(), key -> new ArrayList<>()).add(demand);
        }
        List<Demand> largest = List.of();
        int largestMbps = -1;
        for (List<Demand> group : groups.values()) {
            int groupMbps = group.stream().mapToInt(Demand::rateMbps).sum();
            if (groupMbps > largestMbps) {
                largestMbps = groupMbps;
                largest = group;
            }
        }
        return largest;
    }

    private static int distinctFlowCount(List<Demand> demands) {
        return (int) demands.stream().map(Demand::flowKey).distinct().count();
    }

    private static void assertSameDirectedPath(List<Demand> group, String linkId) {
        List<String> expected = group.getFirst().linkIds();
        for (Demand demand : group) {
            if (!demand.linkIds().equals(expected)) {
                throw new IllegalStateException("同源同宿并发流未落在同一有向链路序列，容量场景失效: "
                        + demand.flowKey());
            }
        }
        if (!expected.contains(linkId)) {
            throw new IllegalStateException("并发流未穿过瓶颈链路 " + linkId + "，容量场景失效");
        }
    }

    private static List<String> linkPath(NetworkPlan plan, TopologyIndex index, String srcIp, String dstIp,
                                         String protocol, int dstPort) {
        TraceOutcome outcome = HopByHopTracer.trace(plan, index, CAPACITY_PROBE_CASE_ID, srcIp, dstIp,
                protocol, dstPort);
        if (!outcome.connectivity().reachable()) {
            return List.of();
        }
        List<String> linkIds = new ArrayList<>();
        for (HopTrace hop : outcome.connectivity().path()) {
            if (hop.egressIf() == null) {
                continue;
            }
            Link link = index.outboundLink(hop.device(), hop.egressIf())
                    .orElseThrow(() -> new IllegalStateException("设备 " + hop.device() + " 的接口 "
                            + hop.egressIf() + " 没有出向链路"));
            linkIds.add(link.linkId());
        }
        return List.copyOf(linkIds);
    }

    private static Map<String, Link> linkById(NetworkPlan plan) {
        Map<String, Link> links = new LinkedHashMap<>();
        for (Link link : plan.topologyPlan().links()) {
            links.put(link.linkId(), link);
        }
        return links;
    }

    private static TestCase functionalCase(String caseId, String srcDept, String dstDept,
                                           String srcIp, String dstIp, String protocol, int dstPort,
                                           Expectation expectation, String purpose) {
        return new TestCase(caseId, srcDept, dstDept, srcIp, dstIp, protocol, dstPort,
                FUNCTIONAL_PACKET_COUNT, FUNCTIONAL_PACKET_SIZE_BYTES, 0.0,
                intervalMs(SimulationConstants.DEFAULT_PER_HOST_MBPS, FUNCTIONAL_PACKET_SIZE_BYTES),
                TrafficPattern.CONSTANT_RATE, 0.0, 1, expectation, purpose);
    }

    private static double intervalMs(int targetMbps, int packetSizeBytes) {
        if (targetMbps <= 0) {
            throw new IllegalArgumentException("目标速率必须为正: " + targetMbps);
        }
        return packetSizeBytes * 8.0 / (targetMbps * 1e6) * 1000;
    }

    private static double serviceTimeMs(int packetSizeBytes, int bandwidthMbps) {
        if (bandwidthMbps <= 0) {
            throw new IllegalArgumentException("链路带宽必须为正: " + bandwidthMbps);
        }
        return packetSizeBytes * 8.0 / (bandwidthMbps * 1000.0);
    }

    private static int burstSize() {
        return (int) Math.ceil(BURST_PACKET_COUNT * BURST_INTENSITY);
    }

    private static List<PortSpec> interconnectPorts(RequirementSpec spec, String from, String to) {
        List<PortSpec> ports = new ArrayList<>();
        for (InterconnectRule rule : spec.interconnects()) {
            if (rule.from().equals(from) && rule.to().equals(to)) {
                ports.addAll(rule.ports());
            }
        }
        return ports;
    }

    private static Optional<IsolationRule> isolationRule(RequirementSpec spec, String from, String to) {
        return spec.isolations().stream()
                .filter(rule -> rule.from().equals(from) && rule.to().equals(to))
                .findFirst();
    }

    private static List<PortSpec> distinctProbes(List<PortSpec> ports) {
        Map<String, PortSpec> unique = new LinkedHashMap<>();
        for (PortSpec port : ports) {
            unique.putIfAbsent(protocolOf(port) + KEY_SEPARATOR + probePort(port), port);
        }
        return List.copyOf(unique.values());
    }

    private static PortSpec anyPort() {
        return new PortSpec(AclEvaluator.ANY_PROTOCOL, ANY_PORT_TEXT);
    }

    private static Optional<PortSpec> forbiddenPort(List<PortSpec> permitted) {
        for (int candidate = 1; candidate <= MAX_PORT; candidate++) {
            final int dstPort = candidate;
            boolean allowed = permitted.stream()
                    .anyMatch(spec -> AclEvaluator.portMatches(spec.dstPortRange(), dstPort));
            if (!allowed) {
                return Optional.of(new PortSpec(AclEvaluator.ANY_PROTOCOL, Integer.toString(candidate)));
            }
        }
        return Optional.empty();
    }

    private static int probePort(PortSpec port) {
        for (int candidate = 0; candidate <= MAX_PORT; candidate++) {
            if (AclEvaluator.portMatches(port.dstPortRange(), candidate)) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("端口范围不含任何可用端口: " + port.dstPortRange());
    }

    private static String protocolOf(PortSpec port) {
        String protocol = port.protocol().trim();
        return protocol.isEmpty() ? AclEvaluator.ANY_PROTOCOL : protocol.toLowerCase(Locale.ROOT);
    }

    private static String caseId(String prefix, String from, String to) {
        return prefix + CASE_ID_SEPARATOR + from + CASE_ID_SEPARATOR + to;
    }

    private static String caseId(String prefix, String from, String to, String protocol, int dstPort) {
        return caseId(prefix, from, to) + CASE_ID_SEPARATOR + protocol + CASE_ID_SEPARATOR + dstPort;
    }

    private static String caseId(String prefix, int index) {
        return prefix + CASE_ID_SEPARATOR + index;
    }

    private static Map<String, SubnetAllocation> deptSubnets(List<SubnetAllocation> subnets) {
        Map<String, SubnetAllocation> map = new LinkedHashMap<>();
        for (SubnetAllocation subnet : PlanAssembler.deptSubnets(subnets)) {
            map.put(subnet.deptName(), subnet);
        }
        return map;
    }

    private static SubnetAllocation requireDept(Map<String, SubnetAllocation> deptSubnets, String deptName) {
        SubnetAllocation subnet = deptSubnets.get(deptName);
        if (subnet == null) {
            throw new IllegalArgumentException("部门未分配子网: " + deptName);
        }
        return subnet;
    }

    private static int portRuleCount(RequirementSpec spec) {
        int count = 0;
        for (InterconnectRule rule : spec.interconnects()) {
            count += Math.max(1, rule.ports().size());
        }
        for (IsolationRule rule : spec.isolations()) {
            count += Math.max(1, rule.ports().size());
        }
        return Math.max(MIN_PORT_RULE_COUNT, count);
    }

    private static int caseLimit(RequirementSpec spec, int portRuleCount) {
        int deptCount = spec.departments().size();
        return deptCount * deptCount * portRuleCount;
    }

    private static String describe(RequirementSpec spec, int portRuleCount, int limit, int functionalGenerated,
                                   List<TestCase> capacityCases, List<String> notes) {
        StringBuilder text = new StringBuilder()
                .append("需求：部门 ").append(spec.departments().size())
                .append(" 个，互联规则 ").append(spec.interconnects().size())
                .append(" 条，隔离规则 ").append(spec.isolations().size())
                .append(" 条；端口规则 ").append(portRuleCount)
                .append(" 条；用例规模上界 = 部门数² × 端口规则数 = ")
                .append(spec.departments().size()).append("² × ").append(portRuleCount)
                .append(" = ").append(limit)
                .append("；功能用例 ").append(functionalGenerated).append(" 条 ≤ 上界，完整保留")
                .append("；容量用例 ").append(capacityCases.size()).append(" 条");
        for (String note : notes) {
            text.append("；").append(note);
        }
        return text.toString();
    }

    private record Demand(String from, String to, String srcIp, String dstIp, String protocol,
                          int dstPort, int rateMbps, List<String> linkIds) {

        Demand {
            linkIds = List.copyOf(linkIds);
        }

        String flowKey() {
            return from + KEY_SEPARATOR + to + KEY_SEPARATOR + srcIp + KEY_SEPARATOR + dstIp
                    + KEY_SEPARATOR + protocol + KEY_SEPARATOR + dstPort + KEY_SEPARATOR + rateMbps;
        }
    }
}