package com.guet.netplanllm.algorithm.simulation;

import com.guet.netplanllm.algorithm.acl.AclEvaluator;
import com.guet.netplanllm.algorithm.acl.AclPurpose;
import com.guet.netplanllm.algorithm.acl.AclVerdict;
import com.guet.netplanllm.algorithm.acl.Direction;
import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.ip.Ipv4;
import com.guet.netplanllm.algorithm.ip.SubnetMath;
import com.guet.netplanllm.algorithm.plan.NetworkPlan;
import com.guet.netplanllm.algorithm.routing.LongestPrefixMatch;
import com.guet.netplanllm.algorithm.routing.RouteEntry;
import com.guet.netplanllm.algorithm.routing.RouteTable;
import com.guet.netplanllm.algorithm.simulation.event.FlowStart;
import com.guet.netplanllm.algorithm.simulation.event.PacketArrive;
import com.guet.netplanllm.algorithm.simulation.event.ScheduledEvent;
import com.guet.netplanllm.algorithm.simulation.event.SimEvent;
import com.guet.netplanllm.algorithm.simulation.metrics.Bottleneck;
import com.guet.netplanllm.algorithm.simulation.metrics.BottleneckReason;
import com.guet.netplanllm.algorithm.simulation.metrics.CongestionEvent;
import com.guet.netplanllm.algorithm.simulation.metrics.LatencyStats;
import com.guet.netplanllm.algorithm.simulation.metrics.LinkUtilization;
import com.guet.netplanllm.algorithm.simulation.metrics.MetricsCollector;
import com.guet.netplanllm.algorithm.simulation.metrics.SimulationReport;
import com.guet.netplanllm.algorithm.simulation.model.Flow;
import com.guet.netplanllm.algorithm.simulation.model.ForwardingResult;
import com.guet.netplanllm.algorithm.simulation.model.LinkQueue;
import com.guet.netplanllm.algorithm.simulation.model.PacketInstance;
import com.guet.netplanllm.algorithm.simulation.model.TimedHop;
import com.guet.netplanllm.algorithm.simulation.testcase.Expectation;
import com.guet.netplanllm.algorithm.simulation.testcase.TestCase;
import com.guet.netplanllm.algorithm.simulation.traffic.TrafficGenerator;
import com.guet.netplanllm.algorithm.topology.Device;
import com.guet.netplanllm.algorithm.topology.DropReason;
import com.guet.netplanllm.algorithm.topology.HopAction;
import com.guet.netplanllm.algorithm.topology.Interface;
import com.guet.netplanllm.algorithm.topology.InterfaceRole;
import com.guet.netplanllm.algorithm.topology.Link;
import com.guet.netplanllm.algorithm.topology.TopologyDesigner;
import com.guet.netplanllm.algorithm.topology.TopologyIndex;
import com.guet.netplanllm.algorithm.validation.IssueCategory;
import com.guet.netplanllm.algorithm.validation.IssueSource;
import com.guet.netplanllm.algorithm.validation.Severity;
import com.guet.netplanllm.algorithm.validation.ValidationIssue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;

public final class SimulationEngine {

    private static final String FLOW_ID_SEPARATOR = "-F";

    private static final String PACKET_ID_SEPARATOR = "#";

    private static final String ROUTE_LABEL_SEPARATOR = " via ";

    private static final String REASON_SEPARATOR = "：";

    private final NetworkPlan plan;

    private final TopologyIndex index;

    private final TestCase testCase;

    private final SimulationSettings settings;

    private final Map<String, Device> deviceById;

    private final Map<String, Link> linkById;

    private final Map<String, LinkQueue> queues = new LinkedHashMap<>();

    private final Map<String, Flow> flows = new LinkedHashMap<>();

    private final Map<String, Long> flowSeeds = new LinkedHashMap<>();

    private final Map<String, PacketRuntime> runtime = new LinkedHashMap<>();

    private final Map<String, Deque<TimedHop>> hopsByPacket = new LinkedHashMap<>();

    private final Map<String, List<Double>> queueDelayByLink = new LinkedHashMap<>();

    private final Map<String, List<Double>> dropTimesByLink = new LinkedHashMap<>();

    private final PriorityQueue<ScheduledEvent> events = new PriorityQueue<>();

    private final List<Double> latenciesMs = new ArrayList<>();

    private final List<ForwardingResult> failureDetails = new ArrayList<>();

    private List<TimedHop> representativePath;

    private long eventSeq;

    private double virtualClockMs;

    private int totalSent;

    private int injected;

    private int delivered;

    private int dropped;

    private DropReason firstDropReason;

    private String firstDropDevice;

    private String firstDropDetail;

    private boolean failureDetailsTruncated;

    private SimulationEngine(NetworkPlan plan, TopologyIndex index, TestCase testCase,
                             SimulationSettings settings) {
        this.plan = plan;
        this.index = index;
        this.testCase = testCase;
        this.settings = settings;

        Map<String, Device> devices = new LinkedHashMap<>();
        for (Device device : plan.topologyPlan().devices()) {
            devices.put(device.id(), device);
        }
        this.deviceById = devices;

        Map<String, Link> links = new LinkedHashMap<>();
        for (Link link : plan.topologyPlan().links()) {
            links.put(link.linkId(), link);
            queues.put(link.linkId(), new LinkQueue(link.linkId(), bandwidth(link), queueCapacity(link)));
        }
        this.linkById = links;
    }

    public static SimulationReport simulate(NetworkPlan plan, TopologyIndex index, TestCase testCase,
                                            long seed, SimulationSettings settings) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(index, "index");
        Objects.requireNonNull(testCase, "testCase");
        Objects.requireNonNull(settings, "settings");
        TrafficGenerator.assertParallelFlowsCompatible(testCase.pattern(), testCase.parallelFlows());
        return new SimulationEngine(plan, index, testCase, settings).run(seed);
    }

    private SimulationReport run(long seed) {
        scheduleFlows(seed);
        advanceClock();
        return report();
    }

    private void scheduleFlows(long seed) {
        for (int i = 0; i < testCase.parallelFlows(); i++) {
            Flow flow = flowOf(i);
            flows.put(flow.flowId(), flow);
            // 每条流独立的种子偏移，保证多流场景在 POISSON 下可复现且互不重复
            flowSeeds.put(flow.flowId(), seed + i);
            schedule(new FlowStart(flow.flowId(), flow.startTimeMs()), flow.startTimeMs());
        }
        totalSent = testCase.packetCount() * testCase.parallelFlows();
    }

    private Flow flowOf(int flowIndex) {
        return new Flow(testCase.caseId() + FLOW_ID_SEPARATOR + flowIndex, testCase.caseId(),
                testCase.srcIp(), testCase.dstIp(), testCase.protocol(), testCase.dstPort(),
                testCase.packetCount(), testCase.packetSizeBytes(), testCase.startTimeMs(),
                testCase.intervalMs(), testCase.pattern(), testCase.burstIntensity());
    }

    private void advanceClock() {
        while (!events.isEmpty()) {
            ScheduledEvent next = events.peek();
            if (next.timeMs() > settings.maxSimTimeMs()) {
                return;
            }
            events.poll();
            virtualClockMs = next.timeMs();
            dispatch(next.event());
        }
    }

    private void dispatch(SimEvent event) {
        if (event instanceof FlowStart flowStart) {
            injectPackets(flowStart);
        } else if (event instanceof PacketArrive arrive) {
            forward(arrive);
        }
    }

    private void injectPackets(FlowStart flowStart) {
        Flow flow = flows.get(flowStart.flowId());
        if (flow == null) {
            throw new IllegalStateException("FlowStart 引用了不存在的流: " + flowStart.flowId());
        }
        List<Double> sendTimesMs = TrafficGenerator.generate(flow, flowSeeds.get(flow.flowId()));
        String sourceDevice = index.accessDeviceForHostIp(flow.srcIp());
        String vlan = requireSubnet(flow.srcIp(), "源地址").vlanId();
        String hostPort = hostPort(requireDevice(sourceDevice), vlan);
        for (int seq = 0; seq < sendTimesMs.size(); seq++) {
            PacketInstance packet = new PacketInstance(
                    flow.flowId() + PACKET_ID_SEPARATOR + seq, flow.flowId(), seq,
                    sendTimesMs.get(seq), flow.packetSizeBytes(), SimulationConstants.DEFAULT_TTL,
                    flow.srcIp(), flow.dstIp(), flow.protocol(), flow.dstPort());
            runtime.put(packet.packetId(), new PacketRuntime(packet, hostPort, vlan));
            hopsByPacket.put(packet.packetId(), new ArrayDeque<>());
            injected++;
            schedule(new PacketArrive(packet.packetId(), sourceDevice, packet.sendTimeMs()),
                    packet.sendTimeMs());
        }
    }

    private void forward(PacketArrive arrive) {
        PacketRuntime state = runtime.get(arrive.packetId());
        if (state == null) {
            throw new IllegalStateException("报文未登记在仿真运行态: " + arrive.packetId());
        }
        PacketInstance packet = state.packet();
        double arriveTimeMs = arrive.timeMs();
        String deviceId = arrive.deviceId();

        if (index.isDeliveryTarget(deviceId, packet.dstIp())) {
            recordDelivery(state, deviceId, arriveTimeMs);
            return;
        }
        Device device = requireDevice(deviceId);
        switch (device.type()) {
            case ACCESS_SWITCH -> bridge(state, device, arriveTimeMs);
            case CORE -> route(state, device, arriveTimeMs);
            case EXIT -> drop(state, device, arriveTimeMs, DropReason.NO_ROUTE, null, null,
                    "出口设备 " + deviceId + " 不是 " + packet.dstIp() + " 的终点，流量已离开规划域");
        }
    }

    private void recordDelivery(PacketRuntime state, String deviceId, double arriveTimeMs) {
        PacketInstance packet = state.packet();
        hopsOf(packet).addLast(new TimedHop(deviceId, state.ingressIf(), arriveTimeMs,
                null, null, null, null, arriveTimeMs, 0, HopAction.DELIVER));
        delivered++;
        latenciesMs.add(arriveTimeMs - packet.sendTimeMs());
        if (representativePath == null) {
            representativePath = List.copyOf(hopsOf(packet));
        }
        release(packet.packetId());
    }

    private void bridge(PacketRuntime state, Device device, double arriveTimeMs) {
        String vlan = state.vlan();
        if (!carriesVlan(device, vlan)) {
            drop(state, device, arriveTimeMs, DropReason.NO_ROUTE, null, null,
                    "接入设备 " + device.id() + " 不承载 VLAN " + vlan);
            return;
        }
        String uplinkIf = uplinkInterface(device);
        Link link = requireOutboundLink(device.id(), uplinkIf);
        if (!link.up()) {
            drop(state, device, arriveTimeMs, DropReason.LINK_DOWN, null, null,
                    "链路 " + link.linkId() + " 已断开");
            return;
        }
        transmit(state, device, arriveTimeMs, link, uplinkIf, null, null, HopAction.BRIDGE_UP,
                state.packet(), state.vlan());
    }

    private void route(PacketRuntime state, Device device, double arriveTimeMs) {
        PacketInstance packet = state.packet();
        RouteEntry entry = LongestPrefixMatch.lookup(routeTable(device.id()), packet.dstIp()).orElse(null);
        if (entry == null) {
            drop(state, device, arriveTimeMs, DropReason.NO_ROUTE, null, null,
                    "核心 " + device.id() + " 路由表无匹配 " + packet.dstIp() + " 的条目");
            return;
        }
        String routeLabel = routeLabel(entry);
        AclVerdict verdict = AclEvaluator.evaluate(plan.aclPlan().acls(), device.id(),
                aclInterface(state.ingressIf(), state.vlan()), Direction.IN,
                packet.srcIp(), packet.dstIp(), packet.protocol(), packet.dstPort());
        if (!verdict.permitted()) {
            drop(state, device, arriveTimeMs, isolationOrSecurity(verdict.purpose()), routeLabel,
                    verdict.ruleLabel(), "命中 " + verdict.ruleLabel() + REASON_SEPARATOR
                            + verdict.rule().description());
            return;
        }
        Link link = requireOutboundLink(device.id(), entry.outInterface());
        if (!link.up()) {
            drop(state, device, arriveTimeMs, DropReason.LINK_DOWN, routeLabel, null,
                    "链路 " + link.linkId() + " 已断开");
            return;
        }
        int nextTtl = packet.ttl() - 1;
        if (nextTtl <= 0) {
            drop(state, device, arriveTimeMs, DropReason.TTL_EXPIRED, routeLabel, null,
                    "第 " + SimulationConstants.DEFAULT_TTL + " 次三层转发后 TTL 归零");
            return;
        }
        PacketInstance nextPacket = new PacketInstance(packet.packetId(), packet.flowId(), packet.seq(),
                packet.sendTimeMs(), packet.sizeBytes(), nextTtl, packet.srcIp(), packet.dstIp(),
                packet.protocol(), packet.dstPort());
        transmit(state, device, arriveTimeMs, link, entry.outInterface(), routeLabel,
                verdict.matched() ? verdict.ruleLabel() : null, HopAction.ROUTE,
                nextPacket, vlanOfDestination(packet.dstIp(), state.vlan()));
    }

    private void transmit(PacketRuntime state, Device device, double arriveTimeMs, Link link,
                          String egressIf, String matchedRoute, String matchedAclRule, HopAction action,
                          PacketInstance nextPacket, String nextVlan) {
        PacketInstance packet = state.packet();
        Deque<TimedHop> hops = hopsOf(packet);
        LinkQueue queue = queues.get(link.linkId());
        if (queue == null) {
            throw new IllegalStateException("链路没有队列: " + link.linkId());
        }
        LinkQueue.EnqueueResult enqueue = queue.enqueue(arriveTimeMs, packet.sizeBytes());
        if (enqueue.dropped()) {
            dropTimesByLink.computeIfAbsent(link.linkId(), key -> new ArrayList<>()).add(arriveTimeMs);
            hops.addLast(new TimedHop(device.id(), state.ingressIf(), arriveTimeMs, matchedRoute,
                    matchedAclRule, egressIf, link.toDevice(), arriveTimeMs,
                    enqueue.queueLengthAtArrival(), HopAction.DROP));
            recordFailure(packet, device.id(), DropReason.QUEUE_OVERFLOW, arriveTimeMs,
                    "链路 " + link.linkId() + " 队列已满（容量 " + queueCapacity(link) + " 包）");
            return;
        }
        queueDelayByLink.computeIfAbsent(link.linkId(), key -> new ArrayList<>())
                .add(enqueue.queueingDelayMs());
        hops.addLast(new TimedHop(device.id(), state.ingressIf(), arriveTimeMs, matchedRoute,
                matchedAclRule, egressIf, link.toDevice(), enqueue.departTimeMs(),
                enqueue.queueLengthAtArrival(), action));
        runtime.put(packet.packetId(), new PacketRuntime(nextPacket, link.toIf(), nextVlan));
        double nextArriveTimeMs = enqueue.departTimeMs() + propagationDelayMs(link);
        schedule(new PacketArrive(packet.packetId(), link.toDevice(), nextArriveTimeMs),
                nextArriveTimeMs);
    }

    private void drop(PacketRuntime state, Device device, double arriveTimeMs, DropReason reason,
                      String matchedRoute, String matchedAclRule, String detail) {
        PacketInstance packet = state.packet();
        hopsOf(packet).addLast(new TimedHop(device.id(), state.ingressIf(), arriveTimeMs, matchedRoute,
                matchedAclRule, null, null, arriveTimeMs, 0, HopAction.DROP));
        recordFailure(packet, device.id(), reason, arriveTimeMs, detail);
    }

    private void recordFailure(PacketInstance packet, String deviceId, DropReason reason,
                               double dropTimeMs, String detail) {
        dropped++;
        if (firstDropReason == null) {
            firstDropReason = reason;
            firstDropDevice = deviceId;
            firstDropDetail = detail;
        }
        if (failureDetails.size() < settings.maxFailureDetails()) {
            failureDetails.add(new ForwardingResult(packet, false, deviceId, reason, dropTimeMs,
                    List.copyOf(hopsOf(packet))));
        } else {
            failureDetailsTruncated = true;
        }
        release(packet.packetId());
    }

    private void release(String packetId) {
        runtime.remove(packetId);
        hopsByPacket.remove(packetId);
    }

    private Deque<TimedHop> hopsOf(PacketInstance packet) {
        Deque<TimedHop> hops = hopsByPacket.get(packet.packetId());
        if (hops == null) {
            throw new IllegalStateException("报文没有跳迹容器: " + packet.packetId());
        }
        return hops;
    }

    private void schedule(SimEvent event, double timeMs) {
        events.add(new ScheduledEvent(timeMs, eventSeq++, event));
    }

    private SimulationReport report() {
        int inFlight = runtime.size() + (totalSent - injected);
        if (delivered + dropped + inFlight != totalSent) {
            throw new IllegalStateException("仿真不变式被破坏: delivered=" + delivered
                    + " + dropped=" + dropped + " + inFlight=" + inFlight + " != totalSent=" + totalSent);
        }
        double deliveryRate = totalSent == 0 ? 0.0 : (double) delivered / totalSent;
        LatencyStats latency = MetricsCollector.latencyStats(latenciesMs);
        List<LinkUtilization> utilizations = MetricsCollector.linkUtilizations(
                new ArrayList<>(queues.values()), virtualClockMs);
        List<CongestionEvent> congestionEvents = MetricsCollector.congestionEvents(dropTimesByLink);
        List<Bottleneck> bottlenecks = MetricsCollector.bottlenecks(utilizations, p95QueueDelayByLink(),
                latency.p95Ms(), settings.maxLatencyMs());
        List<ValidationIssue> issues = issues(latency, bottlenecks, inFlight);
        return new SimulationReport(0, testCase.caseId(), representativePath, failureDetails,
                failureDetailsTruncated, totalSent, delivered, dropped, inFlight, deliveryRate,
                latency, utilizations, congestionEvents, bottlenecks,
                passed(latency), issues);
    }

    private Map<String, Double> p95QueueDelayByLink() {
        Map<String, Double> p95ByLink = new LinkedHashMap<>();
        for (Map.Entry<String, List<Double>> entry : queueDelayByLink.entrySet()) {
            p95ByLink.put(entry.getKey(), MetricsCollector.p95(entry.getValue()));
        }
        return p95ByLink;
    }

    private List<ValidationIssue> issues(LatencyStats latency, List<Bottleneck> bottlenecks, int inFlight) {
        List<ValidationIssue> issues = new ArrayList<>();
        if (testCase.expectation() == Expectation.SHOULD_BLOCK) {
            if (delivered > 0) {
                issues.add(new ValidationIssue(IssueSource.SIMULATION, Severity.ERROR, IssueCategory.ACL,
                        testCase.caseId(), null, "隔离用例送达 " + delivered + " 个包，隔离规则未生效",
                        "delivered=" + delivered + "/" + totalSent));
            }
            return List.copyOf(issues);
        }
        if (dropped > 0 && firstDropReason != DropReason.QUEUE_OVERFLOW) {
            issues.add(new ValidationIssue(IssueSource.SIMULATION, Severity.ERROR,
                    IssueCategory.of(firstDropReason), testCase.caseId(), firstDropDevice,
                    "首个丢包发生在 " + firstDropDevice + "（" + firstDropReason + "）"
                            + REASON_SEPARATOR + firstDropDetail,
                    "dropped=" + dropped + "/" + totalSent));
        }
        for (Bottleneck bottleneck : bottlenecks) {
            issues.add(bottleneckIssue(bottleneck, latency));
        }
        if (settings.maxLatencyMs() == 0 && delivered > 0) {
            issues.add(new ValidationIssue(IssueSource.SIMULATION, Severity.WARNING, IssueCategory.LATENCY,
                    testCase.caseId(), null, "需求未声明时延 SLA，实测端到端 p95 " + msText(latency.p95Ms())
                            + " ms，未做时延判定", null));
        }
        if (inFlight > 0) {
            issues.add(new ValidationIssue(IssueSource.SIMULATION, Severity.WARNING, IssueCategory.TOPOLOGY,
                    testCase.caseId(), null, "仿真结束仍有 " + inFlight + " 个包在途，用例未跑完，结论需放宽",
                    "inFlight=" + inFlight + "/" + totalSent));
        }
        return List.copyOf(issues);
    }

    private ValidationIssue bottleneckIssue(Bottleneck bottleneck, LatencyStats latency) {
        return switch (bottleneck.reason()) {
            case QUEUE_OVERFLOW -> new ValidationIssue(IssueSource.SIMULATION, Severity.ERROR,
                    IssueCategory.BOTTLENECK, testCase.caseId(), bottleneck.linkId(),
                    "链路 " + bottleneck.linkId() + " 队列溢出，丢包 " + bottleneck.droppedPackets()
                            + " 个，利用率 " + percentText(bottleneck.utilization())
                            + "，p95 排队 " + msText(bottleneck.p95QueueDelayMs()) + " ms",
                    bottleneckEvidence(bottleneck));
            case LATENCY_SLA -> new ValidationIssue(IssueSource.SIMULATION, Severity.ERROR,
                    IssueCategory.LATENCY, testCase.caseId(), bottleneck.linkId(),
                    "端到端 p95 " + msText(latency.p95Ms()) + " ms 超过 SLA "
                            + settings.maxLatencyMs() + " ms，瓶颈链路 " + bottleneck.linkId()
                            + "（p95 排队 " + msText(bottleneck.p95QueueDelayMs()) + " ms）",
                    bottleneckEvidence(bottleneck));
            case HIGH_UTILIZATION -> new ValidationIssue(IssueSource.SIMULATION, Severity.WARNING,
                    IssueCategory.BOTTLENECK, testCase.caseId(), bottleneck.linkId(),
                    "链路 " + bottleneck.linkId() + " 利用率 " + percentText(bottleneck.utilization())
                            + " 超过告警阈值 "
                            + percentText(SimulationConstants.UTILIZATION_WARN_THRESHOLD) + "，余量不足",
                    bottleneckEvidence(bottleneck));
        };
    }

    private static String bottleneckEvidence(Bottleneck bottleneck) {
        return "reason=" + bottleneck.reason() + ", utilization=" + bottleneck.utilization()
                + ", dropped=" + bottleneck.droppedPackets()
                + ", p95QueueDelayMs=" + bottleneck.p95QueueDelayMs();
    }

    private boolean passed(LatencyStats latency) {
        if (testCase.expectation() == Expectation.SHOULD_BLOCK) {
            return delivered == 0;
        }
        boolean reachable = delivered == totalSent;
        boolean latencyOk = settings.maxLatencyMs() == 0 || latency.p95Ms() <= settings.maxLatencyMs();
        return reachable && latencyOk;
    }

    private static String msText(double value) {
        return String.valueOf(Math.round(value * 100.0) / 100.0);
    }

    private static String percentText(double ratio) {
        return Math.round(ratio * 1000.0) / 10.0 + "%";
    }

    private static DropReason isolationOrSecurity(AclPurpose purpose) {
        return purpose == AclPurpose.ISOLATION ? DropReason.VLAN_ISOLATION : DropReason.ACL_DENY;
    }

    private static String aclInterface(String ingressIf, String vlan) {
        // ACL 挂在 CORE 的部门 SVI 入方向（见 3.2），物理入接口是 trunk，故按入方向 VLAN 换算成 SVI
        return vlan == null ? ingressIf : TopologyDesigner.sviName(vlan);
    }

    private static String routeLabel(RouteEntry entry) {
        return entry.dest() + "/" + entry.prefixLength() + ROUTE_LABEL_SEPARATOR
                + entry.nextHop() + " " + entry.source();
    }

    private static int bandwidth(Link link) {
        if (link.bandwidthMbps() <= 0) {
            throw new IllegalStateException("链路带宽未推导，无法仿真: " + link.linkId());
        }
        return link.bandwidthMbps();
    }

    private static int queueCapacity(Link link) {
        return link.queueCapacityPackets() > 0
                ? link.queueCapacityPackets()
                : SimulationConstants.QUEUE_CAPACITY_PACKETS;
    }

    private static double propagationDelayMs(Link link) {
        return link.propagationDelayMs() > 0
                ? link.propagationDelayMs()
                : SimulationConstants.DEFAULT_PROPAGATION_DELAY_MS;
    }

    private String uplinkInterface(Device access) {
        List<Interface> uplinks = access.interfaces().stream()
                .filter(iface -> iface.role() == InterfaceRole.PHYSICAL_UPLINK)
                .toList();
        if (uplinks.isEmpty()) {
            throw new IllegalStateException("接入设备 " + access.id() + " 没有上行 trunk");
        }
        return uplinks.stream()
                .filter(iface -> TopologyDesigner.PRIMARY_CORE_ID.equals(iface.peerDevice()))
                .map(Interface::name)
                .findFirst()
                .orElseGet(() -> uplinks.stream()
                        .map(Interface::name)
                        .min(Comparator.naturalOrder())
                        .orElseThrow());
    }

    private static boolean carriesVlan(Device access, String vlan) {
        return access.interfaces().stream()
                .anyMatch(iface -> iface.role() == InterfaceRole.HOST_PORT && vlan.equals(iface.vlan()));
    }

    private static String hostPort(Device access, String vlan) {
        return access.interfaces().stream()
                .filter(iface -> iface.role() == InterfaceRole.HOST_PORT && vlan.equals(iface.vlan()))
                .map(Interface::name)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("接入设备 " + access.id()
                        + " 没有承载 VLAN " + vlan + " 的主机端口"));
    }

    private String vlanOfDestination(String dstIp, String currentVlan) {
        return subnetContaining(dstIp).map(SubnetAllocation::vlanId).orElse(currentVlan);
    }

    private SubnetAllocation requireSubnet(String ip, String role) {
        return subnetContaining(ip).orElseThrow(() ->
                new IllegalStateException(role + " " + ip + " 不属于任何子网"));
    }

    private Optional<SubnetAllocation> subnetContaining(String ip) {
        Ipv4 address = Ipv4.parse(ip);
        return plan.addressPlan().subnets().stream()
                .filter(subnet -> SubnetMath.contains(Ipv4.parse(subnet.networkAddress()).value(),
                        subnet.prefixLength(), address.value()))
                .findFirst();
    }

    private Device requireDevice(String deviceId) {
        Device device = deviceById.get(deviceId);
        if (device == null) {
            throw new IllegalStateException("拓扑中不存在设备 " + deviceId);
        }
        return device;
    }

    private RouteTable routeTable(String deviceId) {
        return plan.routingPlan().routeTables().stream()
                .filter(table -> table.deviceId().equals(deviceId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("设备 " + deviceId + " 没有路由表"));
    }

    private Link requireOutboundLink(String deviceId, String ifName) {
        return index.outboundLink(deviceId, ifName)
                .orElseThrow(() -> new IllegalStateException("设备 " + deviceId + " 的接口 "
                        + ifName + " 没有出向链路"));
    }

    private record PacketRuntime(PacketInstance packet, String ingressIf, String vlan) {
    }
}