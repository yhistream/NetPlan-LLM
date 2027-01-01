package com.guet.netplanllm.algorithm.plan;

import com.guet.netplanllm.algorithm.acl.Acl;
import com.guet.netplanllm.algorithm.acl.AclAction;
import com.guet.netplanllm.algorithm.acl.AclPurpose;
import com.guet.netplanllm.algorithm.acl.AclRule;
import com.guet.netplanllm.algorithm.acl.Direction;
import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.addressing.VlsmAllocator;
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
import com.guet.netplanllm.algorithm.routing.SummaryRoute;
import com.guet.netplanllm.algorithm.simulation.SimulationConstants;
import com.guet.netplanllm.algorithm.topology.Device;
import com.guet.netplanllm.algorithm.topology.Interface;
import com.guet.netplanllm.algorithm.topology.InterfaceRole;
import com.guet.netplanllm.algorithm.topology.Link;
import com.guet.netplanllm.algorithm.topology.TopologyDesigner;
import com.guet.netplanllm.algorithm.topology.TopologyIndex;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanAssemblerTest {

    private static Department dept(String name, int hosts, boolean internet) {
        return new Department(name, hosts, internet);
    }

    private static InterconnectRule rule(String from, String to, int bandwidthMbps) {
        return new InterconnectRule(from, to, List.of(), bandwidthMbps);
    }

    private static RequirementSpec spec(List<Department> departments, List<InterconnectRule> rules,
                                        List<IsolationRule> isolations, double factor, Redundancy redundancy) {
        return new RequirementSpec("测试需求", departments, rules, isolations,
                new NetworkConstraints("10.0.0.0/16", 5, redundancy, 0, factor));
    }

    private static RequirementSpec c1Spec(double factor) {
        return spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(rule("研发部", "财务部", 80), rule("研发部", "财务部", 80)),
                List.of(), factor, Redundancy.NONE);
    }

    private static List<SubnetAllocation> subnets(RequirementSpec spec) {
        return VlsmAllocator.allocate(spec.constraints().addressPool(), spec.departments(),
                spec.constraints().maxSubnets());
    }

    private static NetworkPlan assemble(RequirementSpec spec, PlanSkeleton skeleton) {
        return PlanAssembler.assemble(spec, subnets(spec), skeleton);
    }

    private static Link link(NetworkPlan plan, String linkId) {
        return plan.topologyPlan().links().stream()
                .filter(link -> link.linkId().equals(linkId))
                .findFirst()
                .orElseThrow();
    }

    private static Device device(NetworkPlan plan, String id) {
        return plan.topologyPlan().devices().stream()
                .filter(device -> device.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static Interface iface(Device device, String name) {
        return device.interfaces().stream()
                .filter(iface -> iface.name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static RouteTable routeTable(NetworkPlan plan, String deviceId) {
        return plan.routingPlan().routeTables().stream()
                .filter(table -> table.deviceId().equals(deviceId))
                .findFirst()
                .orElseThrow();
    }

    private static RouteEntry entry(NetworkPlan plan, String deviceId, String dest, int prefixLength) {
        return routeTable(plan, deviceId).entries().stream()
                .filter(entry -> entry.dest().equals(dest) && entry.prefixLength() == prefixLength)
                .findFirst()
                .orElseThrow();
    }

    @Test
    void assemblesCompletePlan() {
        NetworkPlan plan = assemble(c1Spec(1.25), PlanSkeleton.empty());

        assertEquals(TopologyDesigner.TOPOLOGY_TYPE, plan.topologyPlan().topologyType());
        assertEquals("10.0.0.0/16", plan.addressPlan().addressPool());
        assertEquals(2, plan.addressPlan().totalSubnets());
        assertEquals(3, plan.topologyPlan().devices().size());
        assertEquals(4, plan.topologyPlan().links().size());
        assertEquals(RouteProtocol.STATIC, plan.routingPlan().protocol());
        assertTrue(plan.routingPlan().summaries().isEmpty());
        assertTrue(plan.aclPlan().acls().isEmpty());
        assertTrue(plan.designNotes().contains(PlanAssembler.BANDWIDTH_NOTE));
        assertTrue(plan.designNotes().contains(PlanAssembler.AREA_NOTE));
    }

    @Test
    void assembleIsByteStableAcrossTwoRuns() {
        RequirementSpec spec = c1Spec(1.25);

        NetworkPlan first = assemble(spec, PlanSkeleton.empty());
        NetworkPlan second = assemble(spec, PlanSkeleton.empty());

        assertEquals(first, second);
        assertEquals(first.toString(), second.toString());
    }

    @Test
    void ignoresLlmBandwidthProposals() {
        Link proposal = new Link("ACC-100:GE0/0/2->CORE-1:GE0/0/1", "ACC-100", "GE0/0/2",
                "CORE-1", "GE0/0/1", 10000, 999, 99, true);

        NetworkPlan plan = assemble(c1Spec(1.25), new PlanSkeleton("LLM 设计说明", List.of(), List.of(proposal)));

        Link derived = link(plan, "ACC-100:GE0/0/2->CORE-1:GE0/0/1");
        assertEquals(250, derived.bandwidthMbps());
        assertEquals(SimulationConstants.QUEUE_CAPACITY_PACKETS, derived.queueCapacityPackets());
        assertEquals(SimulationConstants.DEFAULT_PROPAGATION_DELAY_MS, derived.propagationDelayMs());
        assertTrue(plan.designNotes().startsWith("LLM 设计说明"));
        assertTrue(plan.designNotes().contains("已忽略 LLM 提供的 1 条链路带宽提案"));
    }

    @Test
    void derivesBandwidthSeparatelyPerDirection() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(rule("研发部", "财务部", 80), rule("研发部", "财务部", 80),
                        rule("财务部", "研发部", 40)),
                List.of(), 1.0, Redundancy.NONE);

        NetworkPlan plan = assemble(spec, PlanSkeleton.empty());

        assertEquals(250, link(plan, "ACC-100:GE0/0/2->CORE-1:GE0/0/1").bandwidthMbps());
        assertEquals(100, link(plan, "CORE-1:GE0/0/1->ACC-100:GE0/0/2").bandwidthMbps());
        assertEquals(100, link(plan, "ACC-101:GE0/0/2->CORE-1:GE0/0/2").bandwidthMbps());
        assertEquals(250, link(plan, "CORE-1:GE0/0/2->ACC-101:GE0/0/2").bandwidthMbps());
    }

    @Test
    void derivesUndersizedUplinkForC1Shape() {
        NetworkPlan tight = assemble(c1Spec(0.6), PlanSkeleton.empty());

        assertEquals(100, link(tight, "ACC-100:GE0/0/2->CORE-1:GE0/0/1").bandwidthMbps());
        assertEquals(100, PlanAssembler.ladder(96));
        assertEquals(250, PlanAssembler.ladder(200));
        assertEquals(10000, PlanAssembler.ladder(10000));
    }

    @Test
    void fillsQueueCapacityAndPropagationDelayOnEveryLink() {
        NetworkPlan plan = assemble(c1Spec(1.25), PlanSkeleton.empty());

        assertTrue(plan.topologyPlan().links().stream()
                .allMatch(link -> link.queueCapacityPackets() == SimulationConstants.QUEUE_CAPACITY_PACKETS));
        assertTrue(plan.topologyPlan().links().stream()
                .allMatch(link -> link.propagationDelayMs() == SimulationConstants.DEFAULT_PROPAGATION_DELAY_MS));
        assertTrue(plan.topologyPlan().links().stream().allMatch(Link::up));
    }

    @Test
    void backfillsPeerFromLinks() {
        NetworkPlan plan = assemble(c1Spec(1.25), PlanSkeleton.empty());

        Interface coreTrunk = iface(device(plan, TopologyDesigner.PRIMARY_CORE_ID), "GE0/0/1");
        assertEquals("ACC-100", coreTrunk.peerDevice());
        assertEquals("GE0/0/2", coreTrunk.peerInterface());

        Interface accessUplink = iface(device(plan, "ACC-100"), "GE0/0/2");
        assertEquals("CORE-1", accessUplink.peerDevice());
        assertEquals("GE0/0/1", accessUplink.peerInterface());

        Interface svi = iface(device(plan, TopologyDesigner.PRIMARY_CORE_ID), "SVI100");
        assertEquals(InterfaceRole.SVI, svi.role());
        assertEquals(null, svi.peerDevice());
    }

    @Test
    void buildsOspfSummaryRoutingWhenInternetAccessPresent() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, true), dept("财务部", 50, false)),
                List.of(), List.of(), 1.25, Redundancy.DUAL_CORE);

        NetworkPlan plan = assemble(spec, PlanSkeleton.empty());

        assertEquals(RouteProtocol.OSPF, plan.routingPlan().protocol());
        assertEquals(1, plan.routingPlan().summaries().size());
        SummaryRoute summary = plan.routingPlan().summaries().get(0);
        assertEquals("EXIT-1", summary.deviceId());
        assertEquals("10.0.0.0", summary.dest());
        assertEquals(16, summary.prefixLength());
        assertEquals("研发部,财务部", summary.coversSubnets());

        assertEquals(4, routeTable(plan, "CORE-1").entries().size());
        assertEquals(2, routeTable(plan, "CORE-2").entries().size());
        assertEquals(2, routeTable(plan, "EXIT-1").entries().size());

        RouteEntry deptConnected = entry(plan, "CORE-1", "10.0.0.0", 25);
        assertEquals("0.0.0.0", deptConnected.nextHop());
        assertEquals("GE0/0/1", deptConnected.outInterface());
        assertEquals(RouteSource.CONNECTED, deptConnected.source());

        RouteEntry exitConnected = entry(plan, "CORE-1", "10.0.0.192", 30);
        assertEquals("GE0/0/99", exitConnected.outInterface());

        RouteEntry defaultRoute = entry(plan, "CORE-1", "0.0.0.0", 0);
        assertEquals("10.0.0.194", defaultRoute.nextHop());
        assertEquals(RouteSource.STATIC, defaultRoute.source());

        RouteEntry exitSummary = entry(plan, "EXIT-1", "10.0.0.0", 16);
        assertEquals("10.0.0.193", exitSummary.nextHop());
        assertEquals(RouteSource.OSPF, exitSummary.source());

        assertTrue(plan.routingPlan().routeTables().stream()
                .flatMap(table -> table.entries().stream())
                .allMatch(entry -> entry.areaId() == 0));
        assertFalse(routeTable(plan, "CORE-2").entries().stream()
                .anyMatch(entry -> entry.prefixLength() == 0));
    }

    @Test
    void compilesIsolationDenyToAclOnSourceSvi() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(), List.of(new IsolationRule("研发部", "财务部", IsolationLevel.DENY, List.of())),
                1.25, Redundancy.NONE);

        NetworkPlan plan = assemble(spec, PlanSkeleton.empty());

        assertEquals(1, plan.aclPlan().acls().size());
        Acl acl = plan.aclPlan().acls().get(0);
        assertEquals("ISO-研发部-财务部", acl.name());
        assertEquals("CORE-1", acl.deviceId());
        assertEquals("SVI100", acl.interfaceName());
        assertEquals(Direction.IN, acl.direction());
        assertEquals(AclPurpose.ISOLATION, acl.purpose());
        assertEquals(1, acl.rules().size());
        AclRule deny = acl.rules().get(0);
        assertEquals(10, deny.seq());
        assertEquals(AclAction.DENY, deny.action());
        assertEquals("ip", deny.protocol());
        assertEquals("10.0.0.0/25", deny.srcCidr());
        assertEquals("10.0.0.128/26", deny.dstCidr());
    }

    @Test
    void compilesRestrictedIsolationAsPermitThenDeny() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(), List.of(new IsolationRule("研发部", "财务部", IsolationLevel.RESTRICTED,
                        List.of(new PortSpec("tcp", "443")))), 1.25, Redundancy.NONE);

        NetworkPlan plan = assemble(spec, PlanSkeleton.empty());

        Acl acl = plan.aclPlan().acls().get(0);
        assertEquals(2, acl.rules().size());
        AclRule permit = acl.rules().get(0);
        assertEquals(10, permit.seq());
        assertEquals(AclAction.PERMIT, permit.action());
        assertEquals("tcp", permit.protocol());
        assertEquals("443", permit.dstPortRange());
        AclRule deny = acl.rules().get(1);
        assertEquals(20, deny.seq());
        assertEquals(AclAction.DENY, deny.action());
    }

    @Test
    void skipsAclForAllowIsolation() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(), List.of(new IsolationRule("研发部", "财务部", IsolationLevel.ALLOW, List.of())),
                1.25, Redundancy.NONE);

        NetworkPlan plan = assemble(spec, PlanSkeleton.empty());

        assertTrue(plan.aclPlan().acls().isEmpty());
    }

    @Test
    void keepsLlmSecurityAclsAfterIsolationAcls() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(), List.of(new IsolationRule("研发部", "财务部", IsolationLevel.DENY, List.of())),
                1.25, Redundancy.NONE);
        Acl security = new Acl("SEC-1", "CORE-1", "GE0/0/99", Direction.OUT, AclPurpose.SECURITY,
                List.of(new AclRule(10, AclAction.DENY, "udp", "0.0.0.0/0", "0.0.0.0/0", "137", "禁 NetBIOS")));

        NetworkPlan plan = assemble(spec, new PlanSkeleton(null, List.of(security), List.of()));

        assertEquals(2, plan.aclPlan().acls().size());
        assertEquals(AclPurpose.ISOLATION, plan.aclPlan().acls().get(0).purpose());
        assertEquals(AclPurpose.SECURITY, plan.aclPlan().acls().get(1).purpose());
    }

    @Test
    void assembledTopologySatisfiesIndexAssertions() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, true), dept("财务部", 50, false)),
                List.of(), List.of(), 1.25, Redundancy.DUAL_CORE);

        NetworkPlan plan = assemble(spec, PlanSkeleton.empty());
        TopologyIndex index = TopologyIndex.build(plan.topologyPlan(), subnets(spec));

        assertEquals("ACC-100", index.accessDeviceForHostIp("10.0.0.3"));
        assertEquals("CORE-1", index.gatewayDeviceForHostIp("10.0.0.3"));
        assertEquals("GE0/0/1", index.trunkIf("CORE-1", "10.0.0.0/25"));
        assertEquals("GE0/0/1", index.trunkIf("CORE-2", "10.0.0.0/25"));
        assertEquals("CORE-2", iface(device(plan, "ACC-100"), "GE0/0/3").peerDevice());
        assertEquals("EXIT-1", index.deviceByExactIp().get("10.0.0.194"));
        assertTrue(index.isDeliveryTarget("ACC-101", "10.0.0.130"));
        assertFalse(index.isDeliveryTarget("CORE-1", "10.0.0.130"));

        assertEquals(index.trunkIf("CORE-1", "10.0.0.0/25"), entry(plan, "CORE-1", "10.0.0.0", 25).outInterface());
        assertEquals(index.trunkIf("CORE-1", "10.0.0.128/26"),
                entry(plan, "CORE-1", "10.0.0.128", 26).outInterface());
    }

    @Test
    void rejectsIsolationRuleForUnknownDepartment() {
        RequirementSpec spec = spec(List.of(dept("研发部", 100, false), dept("财务部", 50, false)),
                List.of(), List.of(new IsolationRule("研发部", "销售部", IsolationLevel.DENY, List.of())),
                1.25, Redundancy.NONE);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> assemble(spec, PlanSkeleton.empty()));

        assertTrue(error.getMessage().contains("销售部"));
    }

    @Test
    void rejectsBandwidthDemandBeyondLadderTop() {
        assertThrows(IllegalArgumentException.class, () -> PlanAssembler.ladder(10001));
    }
}