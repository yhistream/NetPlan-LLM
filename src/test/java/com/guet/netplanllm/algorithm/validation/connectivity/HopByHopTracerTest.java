package com.guet.netplanllm.algorithm.validation.connectivity;

import com.guet.netplanllm.algorithm.acl.Acl;
import com.guet.netplanllm.algorithm.acl.AclAction;
import com.guet.netplanllm.algorithm.acl.AclPlan;
import com.guet.netplanllm.algorithm.acl.AclPurpose;
import com.guet.netplanllm.algorithm.acl.AclRule;
import com.guet.netplanllm.algorithm.acl.AclEvaluator;
import com.guet.netplanllm.algorithm.acl.Direction;
import com.guet.netplanllm.algorithm.addressing.AddressPlan;
import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.addressing.VlsmAllocator;
import com.guet.netplanllm.algorithm.plan.NetworkPlan;
import com.guet.netplanllm.algorithm.plan.PlanAssembler;
import com.guet.netplanllm.algorithm.plan.PlanSkeleton;
import com.guet.netplanllm.algorithm.requirement.Department;
import com.guet.netplanllm.algorithm.requirement.InterconnectRule;
import com.guet.netplanllm.algorithm.requirement.IsolationLevel;
import com.guet.netplanllm.algorithm.requirement.IsolationRule;
import com.guet.netplanllm.algorithm.requirement.NetworkConstraints;
import com.guet.netplanllm.algorithm.requirement.PortSpec;
import com.guet.netplanllm.algorithm.requirement.Redundancy;
import com.guet.netplanllm.algorithm.requirement.RequirementSpec;
import com.guet.netplanllm.algorithm.routing.RouteEntry;
import com.guet.netplanllm.algorithm.routing.RouteProtocol;
import com.guet.netplanllm.algorithm.routing.RouteSource;
import com.guet.netplanllm.algorithm.routing.RouteTable;
import com.guet.netplanllm.algorithm.routing.RoutingPlan;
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
import com.guet.netplanllm.algorithm.topology.TopologyPlan;
import com.guet.netplanllm.algorithm.validation.IssueCategory;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HopByHopTracerTest {

    private static final String CASE_ID = "TC-01";

    private static final String DEV_IP = "10.0.0.2";

    private static final String FIN_IP = "10.0.0.130";

    private static final String DEPT_DEV = "研发部";

    private static final String DEPT_FIN = "财务部";

    private record Fixture(NetworkPlan plan, TopologyIndex index) {

        TraceOutcome trace(String srcIp, String dstIp) {
            return trace(srcIp, dstIp, "tcp", 443);
        }

        TraceOutcome trace(String srcIp, String dstIp, String protocol, int dstPort) {
            return HopByHopTracer.trace(plan, index, CASE_ID, srcIp, dstIp, protocol, dstPort);
        }
    }

    private static RequirementSpec spec(boolean internetAccess, List<IsolationRule> isolations) {
        return new RequirementSpec("测试需求",
                List.of(new Department(DEPT_DEV, 100, internetAccess), new Department(DEPT_FIN, 50, false)),
                List.of(new InterconnectRule(DEPT_DEV, DEPT_FIN, List.of(), 80)),
                isolations,
                new NetworkConstraints("10.0.0.0/16", 5, Redundancy.NONE, 0, 1.25));
    }

    private static List<SubnetAllocation> subnets(RequirementSpec spec) {
        return VlsmAllocator.allocate(spec.constraints().addressPool(), spec.departments(),
                spec.constraints().maxSubnets());
    }

    private static Fixture fixture(RequirementSpec spec, PlanSkeleton skeleton) {
        List<SubnetAllocation> subnets = subnets(spec);
        NetworkPlan plan = PlanAssembler.assemble(spec, subnets, skeleton);
        return new Fixture(plan, TopologyIndex.build(plan.topologyPlan(), subnets));
    }

    private static Fixture fixture(RequirementSpec spec) {
        return fixture(spec, PlanSkeleton.empty());
    }

    private static NetworkPlan withTable(NetworkPlan plan, String deviceId, List<RouteEntry> entries) {
        List<RouteTable> tables = plan.routingPlan().routeTables().stream()
                .map(table -> table.deviceId().equals(deviceId) ? new RouteTable(deviceId, entries) : table)
                .toList();
        return new NetworkPlan(plan.addressPlan(), plan.topologyPlan(),
                new RoutingPlan(tables, plan.routingPlan().protocol(), plan.routingPlan().summaries()),
                plan.aclPlan(), plan.designNotes());
    }

    private static NetworkPlan withEgress(NetworkPlan plan, String deviceId, String dest, int prefixLength,
                                          String egress) {
        List<RouteEntry> entries = routeTable(plan, deviceId).entries().stream()
                .map(entry -> entry.dest().equals(dest) && entry.prefixLength() == prefixLength
                        ? new RouteEntry(entry.dest(), entry.prefixLength(), entry.nextHop(), egress,
                        entry.metric(), entry.source(), entry.areaId())
                        : entry)
                .toList();
        return withTable(plan, deviceId, entries);
    }

    private static NetworkPlan withLinkDown(NetworkPlan plan, String linkId) {
        List<Link> links = plan.topologyPlan().links().stream()
                .map(link -> link.linkId().equals(linkId)
                        ? new Link(link.linkId(), link.fromDevice(), link.fromIf(), link.toDevice(), link.toIf(),
                        link.bandwidthMbps(), link.queueCapacityPackets(), link.propagationDelayMs(), false)
                        : link)
                .toList();
        return new NetworkPlan(plan.addressPlan(),
                new TopologyPlan(plan.topologyPlan().devices(), links, plan.topologyPlan().topologyType()),
                plan.routingPlan(), plan.aclPlan(), plan.designNotes());
    }

    private static RouteTable routeTable(NetworkPlan plan, String deviceId) {
        return plan.routingPlan().routeTables().stream()
                .filter(table -> table.deviceId().equals(deviceId))
                .findFirst()
                .orElseThrow();
    }

    private static SubnetAllocation exitSubnet(NetworkPlan plan) {
        return plan.addressPlan().subnets().stream()
                .filter(subnet -> VlsmAllocator.EXIT_SUBNET_ID.equals(subnet.subnetId()))
                .findFirst()
                .orElseThrow();
    }

    private static String exitIp(NetworkPlan plan) {
        return exitSubnet(plan).firstHostIp();
    }

    private static List<HopAction> actions(TraceOutcome outcome) {
        return outcome.connectivity().path().stream().map(HopTrace::action).toList();
    }

    private static HopTrace lastHop(TraceOutcome outcome) {
        List<HopTrace> path = outcome.connectivity().path();
        return path.get(path.size() - 1);
    }

    @Test
    void deliversDirectlyWhenSourceAndDestinationShareSubnet() {
        TraceOutcome outcome = fixture(spec(false, List.of())).trace(DEV_IP, "10.0.0.5");

        assertTrue(outcome.connectivity().reachable());
        assertNull(outcome.dropReason());
        assertEquals(List.of(HopAction.DELIVER), actions(outcome));
        assertEquals("ACC-100", lastHop(outcome).device());
        assertEquals("GE0/0/1", lastHop(outcome).ingressIf());
        assertNull(outcome.connectivity().failureReason());
    }

    @Test
    void bridgesUpThenRoutesThenDeliversAcrossSubnets() {
        Fixture fixture = fixture(spec(false, List.of()));
        TraceOutcome outcome = fixture.trace(DEV_IP, FIN_IP);

        assertTrue(outcome.connectivity().reachable());
        assertEquals(List.of(HopAction.BRIDGE_UP, HopAction.ROUTE, HopAction.DELIVER), actions(outcome));

        HopTrace bridge = outcome.connectivity().path().get(0);
        assertEquals("ACC-100", bridge.device());
        assertEquals("GE0/0/1", bridge.ingressIf());
        assertEquals("GE0/0/2", bridge.egressIf());
        assertEquals("CORE-1", bridge.nextHop());
        assertNull(bridge.matchedRoute());

        HopTrace route = outcome.connectivity().path().get(1);
        assertEquals("CORE-1", route.device());
        assertTrue(route.matchedRoute().contains("10.0.0.128/26"));
        assertNull(route.matchedAclRule());
        assertEquals(fixture.index().trunkIf("CORE-1", "10.0.0.128/26"), route.egressIf());
        assertEquals("ACC-101", route.nextHop());

        HopTrace deliver = outcome.connectivity().path().get(2);
        assertEquals("ACC-101", deliver.device());
        assertEquals(fixture.index().trunkIf("CORE-1", "10.0.0.128/26"), deliver.ingressIf());
        assertNull(deliver.egressIf());
    }

    @Test
    void routesToExitDeviceForInternetDestination() {
        Fixture fixture = fixture(spec(true, List.of()));
        TraceOutcome outcome = fixture.trace(DEV_IP, exitIp(fixture.plan()));

        assertTrue(outcome.connectivity().reachable());
        assertEquals(List.of(HopAction.BRIDGE_UP, HopAction.ROUTE, HopAction.DELIVER), actions(outcome));
        HopTrace route = outcome.connectivity().path().get(1);
        assertTrue(route.matchedRoute().contains(exitSubnet(fixture.plan()).networkAddress()
                + "/" + VlsmAllocator.EXIT_PREFIX_LENGTH));
        assertEquals(TopologyDesigner.EXIT_DEVICE_ID, route.nextHop());
        assertEquals(TopologyDesigner.EXIT_DEVICE_ID, lastHop(outcome).device());
    }

    @Test
    void deniesCrossDepartmentTrafficByIsolationAcl() {
        Fixture fixture = fixture(spec(false,
                List.of(new IsolationRule(DEPT_DEV, DEPT_FIN, IsolationLevel.DENY, List.of()))));
        TraceOutcome outcome = fixture.trace(DEV_IP, FIN_IP);

        assertFalse(outcome.connectivity().reachable());
        assertEquals(DropReason.VLAN_ISOLATION, outcome.dropReason());
        assertEquals(IssueCategory.ACL, IssueCategory.of(outcome.dropReason()));
        assertEquals(List.of(HopAction.BRIDGE_UP, HopAction.DROP), actions(outcome));

        HopTrace drop = lastHop(outcome);
        assertEquals("CORE-1", drop.device());
        assertEquals("ISO-研发部-财务部#10", drop.matchedAclRule());
        assertTrue(drop.matchedRoute().contains("10.0.0.128/26"));
        assertNull(drop.egressIf());
        assertTrue(outcome.connectivity().failureReason().startsWith("VLAN_ISOLATION"));
    }

    @Test
    void permitsRestrictedPortAndDeniesTheRest() {
        Fixture fixture = fixture(spec(false,
                List.of(new IsolationRule(DEPT_DEV, DEPT_FIN, IsolationLevel.RESTRICTED,
                        List.of(new PortSpec("tcp", "443"))))));

        TraceOutcome allowed = fixture.trace(DEV_IP, FIN_IP, "tcp", 443);
        assertTrue(allowed.connectivity().reachable());
        assertNull(allowed.dropReason());
        assertEquals("ISO-研发部-财务部#10", allowed.connectivity().path().get(1).matchedAclRule());

        TraceOutcome denied = fixture.trace(DEV_IP, FIN_IP, "tcp", 80);
        assertFalse(denied.connectivity().reachable());
        assertEquals(DropReason.VLAN_ISOLATION, denied.dropReason());
        assertEquals("ISO-研发部-财务部#20", lastHop(denied).matchedAclRule());
    }

    @Test
    void reportsSecurityAclDenyAsAclDeny() {
        Acl security = new Acl("SEC-1", TopologyDesigner.PRIMARY_CORE_ID, TopologyDesigner.sviName("100"),
                Direction.IN, AclPurpose.SECURITY,
                List.of(new AclRule(10, AclAction.DENY, "tcp", AclEvaluator.ANY_CIDR,
                        AclEvaluator.ANY_CIDR, "80", "禁 HTTP")));
        Fixture fixture = fixture(spec(false, List.of()),
                new PlanSkeleton(null, List.of(security), List.of()));

        TraceOutcome denied = fixture.trace(DEV_IP, FIN_IP, "tcp", 80);
        assertEquals(DropReason.ACL_DENY, denied.dropReason());
        assertEquals(IssueCategory.ACL, IssueCategory.of(denied.dropReason()));
        assertEquals("SEC-1#10", lastHop(denied).matchedAclRule());

        assertTrue(fixture.trace(DEV_IP, FIN_IP, "tcp", 443).connectivity().reachable());
    }

    @Test
    void dropsWithNoRouteWhenCoreTableLacksDestination() {
        Fixture fixture = fixture(spec(false, List.of()));
        NetworkPlan plan = withTable(fixture.plan(), TopologyDesigner.PRIMARY_CORE_ID, List.of());
        TopologyIndex index = TopologyIndex.build(plan.topologyPlan(), plan.addressPlan().subnets());

        TraceOutcome outcome = HopByHopTracer.trace(plan, index, CASE_ID, DEV_IP, FIN_IP, "tcp", 443);

        assertFalse(outcome.connectivity().reachable());
        assertEquals(DropReason.NO_ROUTE, outcome.dropReason());
        assertEquals(IssueCategory.CONNECTIVITY, IssueCategory.of(outcome.dropReason()));
        assertEquals(List.of(HopAction.BRIDGE_UP, HopAction.DROP), actions(outcome));
        assertEquals("CORE-1", lastHop(outcome).device());
        assertNull(lastHop(outcome).matchedRoute());
        assertTrue(outcome.connectivity().failureReason().startsWith("NO_ROUTE"));
    }

    @Test
    void dropsWithLinkDownWhenAccessUplinkIsDown() {
        Fixture fixture = fixture(spec(false, List.of()));
        NetworkPlan plan = withLinkDown(fixture.plan(), "ACC-100:GE0/0/2->CORE-1:GE0/0/1");
        TopologyIndex index = TopologyIndex.build(plan.topologyPlan(), plan.addressPlan().subnets());

        TraceOutcome outcome = HopByHopTracer.trace(plan, index, CASE_ID, DEV_IP, FIN_IP, "tcp", 443);

        assertFalse(outcome.connectivity().reachable());
        assertEquals(DropReason.LINK_DOWN, outcome.dropReason());
        assertEquals(IssueCategory.TOPOLOGY, IssueCategory.of(outcome.dropReason()));
        assertEquals(List.of(HopAction.DROP), actions(outcome));
        assertEquals("ACC-100", lastHop(outcome).device());
        assertTrue(outcome.connectivity().failureReason().contains("ACC-100:GE0/0/2->CORE-1:GE0/0/1"));
    }

    @Test
    void dropsWithNoRouteWhenAccessDoesNotCarryDestinationVlan() {
        Fixture fixture = fixture(spec(false, List.of()));
        NetworkPlan plan = withEgress(fixture.plan(), TopologyDesigner.PRIMARY_CORE_ID,
                "10.0.0.128", 26, "GE0/0/1");
        TopologyIndex index = TopologyIndex.build(plan.topologyPlan(), plan.addressPlan().subnets());

        TraceOutcome outcome = HopByHopTracer.trace(plan, index, CASE_ID, DEV_IP, FIN_IP, "tcp", 443);

        assertFalse(outcome.connectivity().reachable());
        assertEquals(DropReason.NO_ROUTE, outcome.dropReason());
        assertEquals(List.of(HopAction.BRIDGE_UP, HopAction.ROUTE, HopAction.DROP), actions(outcome));
        assertEquals("ACC-100", lastHop(outcome).device());
        assertTrue(outcome.connectivity().failureReason().contains("101"));
    }

    @Test
    void decrementsTtlOnlyOnCoreHopsAndExpiresAfterSixtyFour() {
        List<SubnetAllocation> subnets = VlsmAllocator.allocate("10.0.0.0/16",
                List.of(new Department(DEPT_DEV, 100, false), new Department(DEPT_FIN, 50, false)), 5);
        NetworkPlan plan = loopPlan(subnets);
        TopologyIndex index = loopIndex(plan);

        TraceOutcome outcome = HopByHopTracer.trace(plan, index, CASE_ID, DEV_IP, FIN_IP, "tcp", 443);

        assertFalse(outcome.connectivity().reachable());
        assertEquals(DropReason.TTL_EXPIRED, outcome.dropReason());
        assertEquals(IssueCategory.ROUTING, IssueCategory.of(outcome.dropReason()));
        assertEquals(SimulationConstants.DEFAULT_TTL + 1, outcome.connectivity().path().size());
        assertEquals(SimulationConstants.DEFAULT_TTL - 1,
                actions(outcome).stream().filter(action -> action == HopAction.ROUTE).count());
        assertEquals(List.of(HopAction.BRIDGE_UP, HopAction.ROUTE), actions(outcome).subList(0, 2));
        assertEquals(HopAction.DROP, lastHop(outcome).action());
    }

    @Test
    void rejectsUnknownSourceAddress() {
        Fixture fixture = fixture(spec(false, List.of()));

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> fixture.trace("192.168.1.1", FIN_IP));

        assertTrue(error.getMessage().contains("192.168.1.1"));
    }

    private static NetworkPlan loopPlan(List<SubnetAllocation> subnets) {
        List<Interface> accessIfs = List.of(
                new Interface("GE0/0/1", null, null, "100", InterfaceRole.HOST_PORT, null, null),
                new Interface("GE0/0/2", null, null, null, InterfaceRole.PHYSICAL_UPLINK, "CORE-1", "GE0/0/1"));
        List<Interface> core1Ifs = List.of(
                new Interface("SVI100", "10.0.0.1", "255.255.255.128", "100", InterfaceRole.SVI, null, null),
                new Interface("GE0/0/1", null, null, null, InterfaceRole.PHYSICAL_UPLINK, "ACC-100", "GE0/0/2"),
                new Interface("GE0/0/9", null, null, null, InterfaceRole.PHYSICAL_UPLINK, "CORE-2", "GE0/0/9"));
        List<Interface> core2Ifs = List.of(
                new Interface("SVI100", "10.0.0.1", "255.255.255.128", "100", InterfaceRole.SVI, null, null),
                new Interface("GE0/0/9", null, null, null, InterfaceRole.PHYSICAL_UPLINK, "CORE-1", "GE0/0/9"));
        List<Device> devices = List.of(
                new Device("ACC-100", DeviceType.ACCESS_SWITCH, "接入交换机-研发部", accessIfs),
                new Device("CORE-1", DeviceType.CORE, "核心交换机-CORE-1", core1Ifs),
                new Device("CORE-2", DeviceType.CORE, "核心交换机-CORE-2", core2Ifs));
        List<Link> links = List.of(
                link("ACC-100", "GE0/0/2", "CORE-1", "GE0/0/1"),
                link("CORE-1", "GE0/0/1", "ACC-100", "GE0/0/2"),
                link("CORE-1", "GE0/0/9", "CORE-2", "GE0/0/9"),
                link("CORE-2", "GE0/0/9", "CORE-1", "GE0/0/9"));
        RouteEntry loop = new RouteEntry("10.0.0.128", 26, "0.0.0.0", "GE0/0/9", 0, RouteSource.STATIC, 0);
        List<RouteTable> tables = List.of(new RouteTable("CORE-1", List.of(loop)),
                new RouteTable("CORE-2", List.of(loop)));
        return new NetworkPlan(new AddressPlan(subnets, "10.0.0.0/16", subnets.size()),
                new TopologyPlan(devices, links, TopologyDesigner.TOPOLOGY_TYPE),
                new RoutingPlan(tables, RouteProtocol.STATIC, List.of()),
                new AclPlan(List.of()), "手工构造的双核心环路场景");
    }

    private static TopologyIndex loopIndex(NetworkPlan plan) {
        Map<String, Link> byFromDeviceAndIf = new LinkedHashMap<>();
        for (Link link : plan.topologyPlan().links()) {
            byFromDeviceAndIf.put(link.fromDevice() + "|" + link.fromIf(), link);
        }
        return new TopologyIndex(Map.of("10.0.0.0/25", "ACC-100"), Map.of("10.0.0.0/25", "CORE-1"),
                Map.of("CORE-1|10.0.0.0/25", "GE0/0/1"), Map.of(), byFromDeviceAndIf);
    }

    private static Link link(String fromDevice, String fromIf, String toDevice, String toIf) {
        return new Link(TopologyDesigner.linkId(fromDevice, fromIf, toDevice, toIf), fromDevice, fromIf,
                toDevice, toIf, 100, SimulationConstants.QUEUE_CAPACITY_PACKETS,
                SimulationConstants.DEFAULT_PROPAGATION_DELAY_MS, true);
    }
}