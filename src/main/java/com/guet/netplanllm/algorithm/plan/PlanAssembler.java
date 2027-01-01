package com.guet.netplanllm.algorithm.plan;

import com.guet.netplanllm.algorithm.acl.Acl;
import com.guet.netplanllm.algorithm.acl.AclAction;
import com.guet.netplanllm.algorithm.acl.AclEvaluator;
import com.guet.netplanllm.algorithm.acl.AclPlan;
import com.guet.netplanllm.algorithm.acl.AclPurpose;
import com.guet.netplanllm.algorithm.acl.AclRule;
import com.guet.netplanllm.algorithm.acl.Direction;
import com.guet.netplanllm.algorithm.addressing.AddressPlan;
import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.addressing.VlsmAllocator;
import com.guet.netplanllm.algorithm.ip.Ipv4;
import com.guet.netplanllm.algorithm.ip.SubnetMath;
import com.guet.netplanllm.algorithm.requirement.Department;
import com.guet.netplanllm.algorithm.requirement.InterconnectRule;
import com.guet.netplanllm.algorithm.requirement.IsolationLevel;
import com.guet.netplanllm.algorithm.requirement.IsolationRule;
import com.guet.netplanllm.algorithm.requirement.NetworkConstraints;
import com.guet.netplanllm.algorithm.requirement.PortSpec;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;
import com.guet.netplanllm.algorithm.routing.RouteEntry;
import com.guet.netplanllm.algorithm.routing.RouteProtocol;
import com.guet.netplanllm.algorithm.routing.RouteSource;
import com.guet.netplanllm.algorithm.routing.RouteTable;
import com.guet.netplanllm.algorithm.routing.RoutingPlan;
import com.guet.netplanllm.algorithm.routing.SummaryRoute;
import com.guet.netplanllm.algorithm.simulation.SimulationConstants;
import com.guet.netplanllm.algorithm.topology.Device;
import com.guet.netplanllm.algorithm.topology.DeviceType;
import com.guet.netplanllm.algorithm.topology.Interface;
import com.guet.netplanllm.algorithm.topology.InterfaceRole;
import com.guet.netplanllm.algorithm.topology.Link;
import com.guet.netplanllm.algorithm.topology.TopologyDesigner;
import com.guet.netplanllm.algorithm.topology.TopologyPlan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

public final class PlanAssembler {

    public static final int MIN_TRUNK_MBPS = 100;

    public static final int CORE_EXIT_MBPS = 100;

    public static final String BANDWIDTH_NOTE = "链路带宽由系统按需求推导";

    public static final String AREA_NOTE = "方案规模不超过 5 子网，OSPF 采用单区域（areaId 全为 0），"
            + "区域划分体现为核心层骨干区与接入网段汇总";

    private static final int[] LADDER_MBPS = {10, 25, 50, 100, 250, 500, 1000, 2500, 5000, 10000};

    private static final String LOCAL_NEXT_HOP = "0.0.0.0";

    private static final String DEFAULT_ROUTE_DEST = "0.0.0.0";

    private static final int DEFAULT_ROUTE_PREFIX = 0;

    private static final int MAIN_AREA_ID = 0;

    private static final int CONNECTED_METRIC = 0;

    private static final int ACL_SEQ_START = 10;

    private static final int ACL_SEQ_STEP = 10;

    private static final String ACL_NAME_PREFIX = "ISO-";

    private static final String NOTE_SEPARATOR = "；";

    private static final String LINK_KEY_SEPARATOR = "|";

    private PlanAssembler() {
    }

    public static NetworkPlan assemble(RequirementSpec spec, List<SubnetAllocation> subnets, PlanSkeleton skeleton) {
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(subnets, "subnets");
        Objects.requireNonNull(skeleton, "skeleton");
        NetworkConstraints constraints = spec.constraints();
        List<SubnetAllocation> deptSubnets = deptSubnets(subnets);
        Optional<SubnetAllocation> exitSubnet = exitSubnet(subnets);

        TopologyPlan designed = TopologyDesigner.design(subnets, constraints.redundancy());
        List<Link> links = deriveLinks(designed, deptSubnets, spec, constraints);
        TopologyPlan topology = new TopologyPlan(backfillPeers(designed.devices(), links), links,
                designed.topologyType());

        return new NetworkPlan(new AddressPlan(subnets, constraints.addressPool(), subnets.size()), topology,
                buildRouting(topology, deptSubnets, exitSubnet, constraints.addressPool()),
                buildAcls(spec, deptSubnets, skeleton),
                designNotes(skeleton));
    }

    public static List<SubnetAllocation> deptSubnets(List<SubnetAllocation> subnets) {
        return subnets.stream()
                .filter(subnet -> !VlsmAllocator.EXIT_SUBNET_ID.equals(subnet.subnetId()))
                .toList();
    }

    public static Optional<SubnetAllocation> exitSubnet(List<SubnetAllocation> subnets) {
        return subnets.stream()
                .filter(subnet -> VlsmAllocator.EXIT_SUBNET_ID.equals(subnet.subnetId()))
                .findFirst();
    }

    public static int ladder(long requiredMbps) {
        for (int step : LADDER_MBPS) {
            if (step >= requiredMbps) {
                return step;
            }
        }
        throw new IllegalArgumentException("带宽需求 " + requiredMbps + " Mbps 超出标准档位上限 "
                + LADDER_MBPS[LADDER_MBPS.length - 1]);
    }

    private static List<Link> deriveLinks(TopologyPlan designed, List<SubnetAllocation> deptSubnets,
                                          RequirementSpec spec, NetworkConstraints constraints) {
        Map<String, Device> devices = indexDevices(designed.devices());
        Map<String, String> deptByAccessId = new LinkedHashMap<>();
        for (SubnetAllocation subnet : deptSubnets) {
            deptByAccessId.put(TopologyDesigner.accessId(subnet), subnet.deptName());
        }
        List<Link> links = new ArrayList<>(designed.links().size());
        for (Link link : designed.links()) {
            int bandwidth = directionBandwidth(requireDevice(devices, link.fromDevice()),
                    requireDevice(devices, link.toDevice()), deptByAccessId, spec, constraints);
            links.add(new Link(link.linkId(), link.fromDevice(), link.fromIf(), link.toDevice(), link.toIf(),
                    bandwidth, SimulationConstants.QUEUE_CAPACITY_PACKETS,
                    SimulationConstants.DEFAULT_PROPAGATION_DELAY_MS, link.up()));
        }
        return List.copyOf(links);
    }

    private static int directionBandwidth(Device from, Device to, Map<String, String> deptByAccessId,
                                          RequirementSpec spec, NetworkConstraints constraints) {
        if (from.type() == DeviceType.ACCESS_SWITCH && to.type() == DeviceType.CORE) {
            return bandwidth(demandOut(requireDeptName(deptByAccessId, from.id()), spec),
                    constraints.linkProvisioningFactor());
        }
        if (from.type() == DeviceType.CORE && to.type() == DeviceType.ACCESS_SWITCH) {
            return bandwidth(demandIn(requireDeptName(deptByAccessId, to.id()), spec),
                    constraints.linkProvisioningFactor());
        }
        if (from.type() == DeviceType.EXIT || to.type() == DeviceType.EXIT) {
            return CORE_EXIT_MBPS;
        }
        throw new IllegalStateException("无法推导链路方向带宽: " + from.id() + " -> " + to.id());
    }

    private static int bandwidth(int demandMbps, double linkProvisioningFactor) {
        long required = (long) Math.ceil(demandMbps * linkProvisioningFactor);
        return Math.max(MIN_TRUNK_MBPS, ladder(required));
    }

    private static int demandOut(String deptName, RequirementSpec spec) {
        int declared = 0;
        for (InterconnectRule rule : spec.interconnects()) {
            if (deptName.equals(rule.from())) {
                declared += ruleRate(rule, spec);
            }
        }
        return declared > 0 ? declared : hostCount(deptName, spec) * SimulationConstants.DEFAULT_PER_HOST_MBPS;
    }

    private static int demandIn(String deptName, RequirementSpec spec) {
        int declared = 0;
        for (InterconnectRule rule : spec.interconnects()) {
            if (deptName.equals(rule.to())) {
                declared += ruleRate(rule, spec);
            }
        }
        return declared > 0 ? declared : hostCount(deptName, spec) * SimulationConstants.DEFAULT_PER_HOST_MBPS;
    }

    private static int ruleRate(InterconnectRule rule, RequirementSpec spec) {
        return rule.bandwidthMbps() > 0
                ? rule.bandwidthMbps()
                : hostCount(rule.from(), spec) * SimulationConstants.DEFAULT_PER_HOST_MBPS;
    }

    private static int hostCount(String deptName, RequirementSpec spec) {
        return spec.departments().stream()
                .filter(department -> department.name().equals(deptName))
                .map(Department::hostCount)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("互联/隔离规则引用了不存在的部门: " + deptName));
    }

    private static List<Device> backfillPeers(List<Device> devices, List<Link> links) {
        Map<String, Link> outbound = new LinkedHashMap<>();
        for (Link link : links) {
            outbound.put(link.fromDevice() + LINK_KEY_SEPARATOR + link.fromIf(), link);
        }
        List<Device> result = new ArrayList<>(devices.size());
        for (Device device : devices) {
            List<Interface> interfaces = new ArrayList<>(device.interfaces().size());
            for (Interface iface : device.interfaces()) {
                Link link = outbound.get(device.id() + LINK_KEY_SEPARATOR + iface.name());
                interfaces.add(link == null
                        ? iface
                        : new Interface(iface.name(), iface.ip(), iface.mask(), iface.vlan(), iface.role(),
                        link.toDevice(), link.toIf()));
            }
            result.add(new Device(device.id(), device.type(), device.name(), interfaces));
        }
        return List.copyOf(result);
    }

    private static RoutingPlan buildRouting(TopologyPlan topology, List<SubnetAllocation> deptSubnets,
                                            Optional<SubnetAllocation> exitSubnet, String addressPool) {
        RouteProtocol protocol = exitSubnet.isPresent() ? RouteProtocol.OSPF : RouteProtocol.STATIC;
        List<RouteTable> tables = new ArrayList<>();
        List<SummaryRoute> summaries = new ArrayList<>();
        for (Device device : topology.devices()) {
            if (device.type() == DeviceType.CORE) {
                tables.add(coreRouteTable(device, deptSubnets, exitSubnet, topology));
            }
        }
        if (exitSubnet.isPresent()) {
            Device exit = exitDevice(topology);
            tables.add(exitRouteTable(exit, exitSubnet.get(), addressPool));
            summaries.add(summaryRoute(exit, addressPool, deptSubnets));
        }
        return new RoutingPlan(tables, protocol, summaries);
    }

    private static RouteTable coreRouteTable(Device core, List<SubnetAllocation> deptSubnets,
                                             Optional<SubnetAllocation> exitSubnet, TopologyPlan topology) {
        List<RouteEntry> entries = new ArrayList<>();
        for (SubnetAllocation subnet : deptSubnets) {
            entries.add(new RouteEntry(subnet.networkAddress(), subnet.prefixLength(), LOCAL_NEXT_HOP,
                    trunkIf(core.id(), TopologyDesigner.accessId(subnet), topology),
                    CONNECTED_METRIC, RouteSource.CONNECTED, MAIN_AREA_ID));
        }
        // 出口段与默认路由只在主用 CORE-1 生成（/30 仅两个可用地址，备核心无法与 EXIT 同段）
        if (TopologyDesigner.PRIMARY_CORE_ID.equals(core.id()) && exitSubnet.isPresent()) {
            SubnetAllocation exit = exitSubnet.get();
            String exitLinkIf = exitLinkInterface(core);
            entries.add(new RouteEntry(exit.networkAddress(), exit.prefixLength(), LOCAL_NEXT_HOP,
                    exitLinkIf, CONNECTED_METRIC, RouteSource.CONNECTED, MAIN_AREA_ID));
            entries.add(new RouteEntry(DEFAULT_ROUTE_DEST, DEFAULT_ROUTE_PREFIX, exit.firstHostIp(),
                    exitLinkIf, CONNECTED_METRIC, RouteSource.STATIC, MAIN_AREA_ID));
        }
        return new RouteTable(core.id(), entries);
    }

    private static RouteTable exitRouteTable(Device exit, SubnetAllocation exitSubnet, String addressPool) {
        Pool pool = parsePool(addressPool);
        String exitIf = exitLinkInterface(exit);
        List<RouteEntry> entries = new ArrayList<>();
        entries.add(new RouteEntry(exitSubnet.networkAddress(), exitSubnet.prefixLength(), LOCAL_NEXT_HOP,
                exitIf, CONNECTED_METRIC, RouteSource.CONNECTED, MAIN_AREA_ID));
        entries.add(new RouteEntry(pool.network(), pool.prefixLength(), exitSubnet.gatewayIp(),
                exitIf, CONNECTED_METRIC, RouteSource.OSPF, MAIN_AREA_ID));
        return new RouteTable(exit.id(), entries);
    }

    private static SummaryRoute summaryRoute(Device exit, String addressPool, List<SubnetAllocation> deptSubnets) {
        Pool pool = parsePool(addressPool);
        String covers = deptSubnets.stream()
                .map(SubnetAllocation::subnetId)
                .collect(Collectors.joining(","));
        return new SummaryRoute(exit.id(), pool.network(), pool.prefixLength(), covers);
    }

    private static AclPlan buildAcls(RequirementSpec spec, List<SubnetAllocation> deptSubnets,
                                     PlanSkeleton skeleton) {
        List<Acl> acls = new ArrayList<>();
        for (IsolationRule rule : spec.isolations()) {
            Acl acl = isolationAcl(rule, deptSubnets);
            if (acl != null) {
                acls.add(acl);
            }
        }
        acls.addAll(skeleton.securityAcls());
        return new AclPlan(acls);
    }

    private static Acl isolationAcl(IsolationRule rule, List<SubnetAllocation> deptSubnets) {
        if (rule.level() == IsolationLevel.ALLOW) {
            return null;
        }
        SubnetAllocation source = requireDeptSubnet(rule.from(), deptSubnets);
        SubnetAllocation target = requireDeptSubnet(rule.to(), deptSubnets);
        List<AclRule> rules = new ArrayList<>();
        int seq = ACL_SEQ_START;
        if (rule.level() == IsolationLevel.RESTRICTED) {
            for (PortSpec port : rule.ports()) {
                rules.add(new AclRule(seq, AclAction.PERMIT, port.protocol(), cidr(source), cidr(target),
                        port.dstPortRange(), "放行 " + rule.from() + " 到 " + rule.to() + " 的 "
                        + port.protocol() + " " + port.dstPortRange()));
                seq += ACL_SEQ_STEP;
            }
        }
        rules.add(new AclRule(seq, AclAction.DENY, AclEvaluator.ANY_PROTOCOL, cidr(source), cidr(target), null,
                "隔离 " + rule.from() + " 到 " + rule.to()));
        return new Acl(ACL_NAME_PREFIX + rule.from() + "-" + rule.to(), TopologyDesigner.PRIMARY_CORE_ID,
                TopologyDesigner.sviName(source), Direction.IN, AclPurpose.ISOLATION, rules);
    }

    private static SubnetAllocation requireDeptSubnet(String deptName, List<SubnetAllocation> deptSubnets) {
        return deptSubnets.stream()
                .filter(subnet -> subnet.deptName().equals(deptName))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("隔离规则引用了不存在的部门: " + deptName));
    }

    private static String cidr(SubnetAllocation subnet) {
        return subnet.networkAddress() + "/" + subnet.prefixLength();
    }

    private static String trunkIf(String coreId, String accessId, TopologyPlan topology) {
        return topology.links().stream()
                .filter(link -> link.fromDevice().equals(coreId) && link.toDevice().equals(accessId))
                .map(Link::fromIf)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("核心 " + coreId + " 到接入 " + accessId
                        + " 的 trunk 链路不存在"));
    }

    private static String exitLinkInterface(Device device) {
        return device.interfaces().stream()
                .filter(iface -> iface.role() == InterfaceRole.EXIT_LINK)
                .map(Interface::name)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("设备 " + device.id() + " 没有 EXIT_LINK 接口"));
    }

    private static Device exitDevice(TopologyPlan topology) {
        return topology.devices().stream()
                .filter(device -> device.type() == DeviceType.EXIT)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("方案声明了出口段但拓扑中没有 EXIT 设备"));
    }

    private static String requireDeptName(Map<String, String> deptByAccessId, String accessId) {
        String deptName = deptByAccessId.get(accessId);
        if (deptName == null) {
            throw new IllegalStateException("接入设备 " + accessId + " 没有对应的部门子网");
        }
        return deptName;
    }

    private static Device requireDevice(Map<String, Device> devices, String deviceId) {
        Device device = devices.get(deviceId);
        if (device == null) {
            throw new IllegalStateException("链路引用了不存在的设备: " + deviceId);
        }
        return device;
    }

    private static Map<String, Device> indexDevices(List<Device> devices) {
        Map<String, Device> byId = new LinkedHashMap<>();
        for (Device device : devices) {
            byId.put(device.id(), device);
        }
        return byId;
    }

    private static String designNotes(PlanSkeleton skeleton) {
        StringBuilder notes = new StringBuilder();
        String llmNotes = skeleton.designNotes();
        if (llmNotes != null && !llmNotes.isBlank()) {
            notes.append(llmNotes.trim());
        }
        appendNote(notes, BANDWIDTH_NOTE);
        if (!skeleton.linkProposals().isEmpty()) {
            appendNote(notes, "已忽略 LLM 提供的 " + skeleton.linkProposals().size()
                    + " 条链路带宽提案，带宽一律按需求推导");
        }
        appendNote(notes, AREA_NOTE);
        return notes.toString();
    }

    private static void appendNote(StringBuilder notes, String note) {
        if (!notes.isEmpty()) {
            notes.append(NOTE_SEPARATOR);
        }
        notes.append(note);
    }

    private static Pool parsePool(String addressPool) {
        int slash = addressPool.indexOf('/');
        if (slash <= 0 || slash == addressPool.length() - 1) {
            throw new IllegalArgumentException("地址池格式应为 network/prefix: " + addressPool);
        }
        Ipv4 address = Ipv4.parse(addressPool.substring(0, slash));
        int prefixLength;
        try {
            prefixLength = Integer.parseInt(addressPool.substring(slash + 1));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("地址池前缀非法: " + addressPool, e);
        }
        long network = address.longValue();
        if (SubnetMath.networkAddress((int) network, prefixLength) != (int) network) {
            throw new IllegalArgumentException("地址池必须对齐到网络地址: " + addressPool);
        }
        return new Pool(Ipv4.of(network).toString(), prefixLength);
    }

    private record Pool(String network, int prefixLength) {
    }
}