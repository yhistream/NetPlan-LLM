package com.guet.netplanllm.algorithm.validation.connectivity;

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
import com.guet.netplanllm.algorithm.simulation.SimulationConstants;
import com.guet.netplanllm.algorithm.topology.Device;
import com.guet.netplanllm.algorithm.topology.DeviceType;
import com.guet.netplanllm.algorithm.topology.DropReason;
import com.guet.netplanllm.algorithm.topology.HopAction;
import com.guet.netplanllm.algorithm.topology.Interface;
import com.guet.netplanllm.algorithm.topology.InterfaceRole;
import com.guet.netplanllm.algorithm.topology.Link;
import com.guet.netplanllm.algorithm.topology.TopologyDesigner;
import com.guet.netplanllm.algorithm.topology.TopologyIndex;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class HopByHopTracer {

    private static final String ROUTE_LABEL_SEPARATOR = " via ";

    private static final String REASON_SEPARATOR = "：";

    private HopByHopTracer() {
    }

    public static TraceOutcome trace(NetworkPlan plan, TopologyIndex index, String caseId,
                                     String srcIp, String dstIp, String protocol, int dstPort) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(index, "index");
        Objects.requireNonNull(caseId, "caseId");
        Objects.requireNonNull(srcIp, "srcIp");
        Objects.requireNonNull(dstIp, "dstIp");

        List<HopTrace> path = new ArrayList<>();
        String vlan = requireSubnet(plan, srcIp, "源地址").vlanId();
        String currentDevice = index.accessDeviceForHostIp(srcIp);
        String ingressIf = hostPort(requireDevice(plan, currentDevice), vlan);
        int ttl = SimulationConstants.DEFAULT_TTL;

        while (true) {
            if (index.isDeliveryTarget(currentDevice, dstIp)) {
                path.add(new HopTrace(currentDevice, ingressIf, null, null, null, null, HopAction.DELIVER));
                return delivered(caseId, srcIp, dstIp, path);
            }
            Device device = requireDevice(plan, currentDevice);
            if (device.type() == DeviceType.ACCESS_SWITCH) {
                if (!carriesVlan(device, vlan)) {
                    path.add(dropHop(currentDevice, ingressIf, null, null));
                    return dropped(caseId, srcIp, dstIp, path, DropReason.NO_ROUTE,
                            "接入设备 " + currentDevice + " 不承载 VLAN " + vlan);
                }
                String uplinkIf = uplinkInterface(device);
                Link link = requireOutboundLink(index, currentDevice, uplinkIf);
                if (!link.up()) {
                    path.add(dropHop(currentDevice, ingressIf, null, null));
                    return dropped(caseId, srcIp, dstIp, path, DropReason.LINK_DOWN,
                            "链路 " + link.linkId() + " 已断开");
                }
                path.add(new HopTrace(currentDevice, ingressIf, null, null, uplinkIf,
                        link.toDevice(), HopAction.BRIDGE_UP));
                currentDevice = link.toDevice();
                ingressIf = link.toIf();
                continue;
            }
            if (device.type() == DeviceType.CORE) {
                RouteEntry entry = LongestPrefixMatch.lookup(routeTable(plan, currentDevice), dstIp).orElse(null);
                if (entry == null) {
                    path.add(dropHop(currentDevice, ingressIf, null, null));
                    return dropped(caseId, srcIp, dstIp, path, DropReason.NO_ROUTE,
                            "核心 " + currentDevice + " 路由表无匹配 " + dstIp + " 的条目");
                }
                String routeLabel = routeLabel(entry);
                AclVerdict verdict = AclEvaluator.evaluate(plan.aclPlan().acls(), currentDevice,
                        aclInterface(ingressIf, vlan), Direction.IN, srcIp, dstIp, protocol, dstPort);
                if (!verdict.permitted()) {
                    path.add(new HopTrace(currentDevice, ingressIf, routeLabel, verdict.ruleLabel(),
                            null, null, HopAction.DROP));
                    return dropped(caseId, srcIp, dstIp, path, isolationOrSecurity(verdict.purpose()),
                            "命中 " + verdict.ruleLabel() + REASON_SEPARATOR + verdict.rule().description());
                }
                Link link = requireOutboundLink(index, currentDevice, entry.outInterface());
                if (!link.up()) {
                    path.add(dropHop(currentDevice, ingressIf, routeLabel, null));
                    return dropped(caseId, srcIp, dstIp, path, DropReason.LINK_DOWN,
                            "链路 " + link.linkId() + " 已断开");
                }
                int nextTtl = ttl - 1;
                if (nextTtl <= 0) {
                    path.add(dropHop(currentDevice, ingressIf, routeLabel, null));
                    return dropped(caseId, srcIp, dstIp, path, DropReason.TTL_EXPIRED,
                            "第 " + SimulationConstants.DEFAULT_TTL + " 次三层转发后 TTL 归零");
                }
                path.add(new HopTrace(currentDevice, ingressIf, routeLabel,
                        verdict.matched() ? verdict.ruleLabel() : null,
                        entry.outInterface(), link.toDevice(), HopAction.ROUTE));
                currentDevice = link.toDevice();
                ingressIf = link.toIf();
                vlan = vlanOfDestination(plan, dstIp, vlan);
                ttl = nextTtl;
                continue;
            }
            path.add(dropHop(currentDevice, ingressIf, null, null));
            return dropped(caseId, srcIp, dstIp, path, DropReason.NO_ROUTE,
                    "出口设备 " + currentDevice + " 不是 " + dstIp + " 的终点，流量已离开规划域");
        }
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

    private static String uplinkInterface(Device access) {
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

    private static String vlanOfDestination(NetworkPlan plan, String dstIp, String currentVlan) {
        return subnetContaining(plan, dstIp).map(SubnetAllocation::vlanId).orElse(currentVlan);
    }

    private static SubnetAllocation requireSubnet(NetworkPlan plan, String ip, String role) {
        return subnetContaining(plan, ip)
                .orElseThrow(() -> new IllegalStateException(role + " " + ip + " 不属于任何子网"));
    }

    private static Optional<SubnetAllocation> subnetContaining(NetworkPlan plan, String ip) {
        Ipv4 address = Ipv4.parse(ip);
        return plan.addressPlan().subnets().stream()
                .filter(subnet -> SubnetMath.contains(Ipv4.parse(subnet.networkAddress()).value(),
                        subnet.prefixLength(), address.value()))
                .findFirst();
    }

    private static Device requireDevice(NetworkPlan plan, String deviceId) {
        return plan.topologyPlan().devices().stream()
                .filter(device -> device.id().equals(deviceId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("拓扑中不存在设备 " + deviceId));
    }

    private static RouteTable routeTable(NetworkPlan plan, String deviceId) {
        return plan.routingPlan().routeTables().stream()
                .filter(table -> table.deviceId().equals(deviceId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("设备 " + deviceId + " 没有路由表"));
    }

    private static Link requireOutboundLink(TopologyIndex index, String deviceId, String ifName) {
        return index.outboundLink(deviceId, ifName)
                .orElseThrow(() -> new IllegalStateException("设备 " + deviceId + " 的接口 "
                        + ifName + " 没有出向链路"));
    }

    private static HopTrace dropHop(String device, String ingressIf, String matchedRoute,
                                    String matchedAclRule) {
        return new HopTrace(device, ingressIf, matchedRoute, matchedAclRule, null, null, HopAction.DROP);
    }

    private static TraceOutcome delivered(String caseId, String srcIp, String dstIp, List<HopTrace> path) {
        return new TraceOutcome(new ConnectivityResult(caseId, srcIp, dstIp, true, path, null), null);
    }

    private static TraceOutcome dropped(String caseId, String srcIp, String dstIp, List<HopTrace> path,
                                        DropReason reason, String detail) {
        return new TraceOutcome(new ConnectivityResult(caseId, srcIp, dstIp, false, path,
                reason.name() + REASON_SEPARATOR + detail), reason);
    }
}