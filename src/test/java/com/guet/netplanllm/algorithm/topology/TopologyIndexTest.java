package com.guet.netplanllm.algorithm.topology;

import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.addressing.VlsmAllocator;
import com.guet.netplanllm.algorithm.requirement.Department;
import com.guet.netplanllm.algorithm.requirement.Redundancy;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopologyIndexTest {

    private static Department dept(String name, int hosts, boolean internet) {
        return new Department(name, hosts, internet);
    }

    private static List<SubnetAllocation> twoDepartmentSubnets() {
        return VlsmAllocator.allocate("10.0.0.0/16",
                List.of(dept("研发部", 100, true), dept("财务部", 50, false)), 5);
    }

    @Test
    void indexesAccessGatewayAndTrunkForEachDepartmentSubnet() {
        List<SubnetAllocation> subnets = twoDepartmentSubnets();
        TopologyPlan plan = TopologyDesigner.design(subnets, Redundancy.NONE);

        TopologyIndex index = TopologyIndex.build(plan, subnets);

        assertEquals("ACC-100", index.accessDeviceBySubnetPrefix().get("10.0.0.0/25"));
        assertEquals("ACC-101", index.accessDeviceBySubnetPrefix().get("10.0.0.128/26"));
        assertEquals("CORE-1", index.gatewayDeviceBySubnetPrefix().get("10.0.0.0/25"));
        assertEquals("CORE-1", index.gatewayDeviceBySubnetPrefix().get("10.0.0.128/26"));
        assertEquals("GE0/0/1", index.trunkIf("CORE-1", "10.0.0.0/25"));
        assertEquals("GE0/0/2", index.trunkIf("CORE-1", "10.0.0.128/26"));
        assertEquals("ACC-100", index.outboundLink("CORE-1", "GE0/0/1").orElseThrow().toDevice());
        assertEquals("GE0/0/2", index.outboundLink("CORE-1", "GE0/0/1").orElseThrow().toIf());
        assertTrue(index.outboundLink("CORE-1", "SVI100").isEmpty());
    }

    @Test
    void keepsPrimaryGatewayFixedOnDualCore() {
        List<SubnetAllocation> subnets = twoDepartmentSubnets();
        TopologyPlan plan = TopologyDesigner.design(subnets, Redundancy.DUAL_CORE);

        TopologyIndex index = TopologyIndex.build(plan, subnets);

        assertEquals("CORE-1", index.gatewayDeviceBySubnetPrefix().get("10.0.0.0/25"));
        assertEquals("CORE-1", index.gatewayDeviceBySubnetPrefix().get("10.0.0.128/26"));
        assertEquals("GE0/0/1", index.trunkIf("CORE-2", "10.0.0.0/25"));
        assertEquals("GE0/0/2", index.trunkIf("CORE-2", "10.0.0.128/26"));
        assertThrows(IllegalStateException.class, () -> index.trunkIf("CORE-3", "10.0.0.0/25"));
    }

    @Test
    void resolvesAccessAndGatewayDeviceFromHostIp() {
        List<SubnetAllocation> subnets = twoDepartmentSubnets();
        TopologyPlan plan = TopologyDesigner.design(subnets, Redundancy.NONE);
        TopologyIndex index = TopologyIndex.build(plan, subnets);

        assertEquals("ACC-100", index.accessDeviceForHostIp("10.0.0.5"));
        assertEquals("CORE-1", index.gatewayDeviceForHostIp("10.0.0.5"));
        assertEquals("ACC-101", index.accessDeviceForHostIp("10.0.0.130"));
        assertEquals("CORE-1", index.gatewayDeviceForHostIp("10.0.0.130"));
        assertThrows(IllegalStateException.class, () -> index.accessDeviceForHostIp("10.0.5.5"));
    }

    @Test
    void deliversOnlyAtAccessDeviceOfDestinationSubnet() {
        List<SubnetAllocation> subnets = twoDepartmentSubnets();
        TopologyPlan plan = TopologyDesigner.design(subnets, Redundancy.NONE);
        TopologyIndex index = TopologyIndex.build(plan, subnets);

        assertTrue(index.isDeliveryTarget("ACC-100", "10.0.0.5"));
        assertFalse(index.isDeliveryTarget("CORE-1", "10.0.0.5"));
        assertFalse(index.isDeliveryTarget("ACC-101", "10.0.0.5"));
        assertFalse(index.isDeliveryTarget("EXIT-1", "10.0.0.5"));
    }

    @Test
    void deliversOnlyAtExitDeviceOfExitSubnetAddress() {
        List<SubnetAllocation> subnets = twoDepartmentSubnets();
        TopologyPlan plan = TopologyDesigner.design(subnets, Redundancy.NONE);
        TopologyIndex index = TopologyIndex.build(plan, subnets);

        assertTrue(index.isDeliveryTarget("EXIT-1", "10.0.0.194"));
        assertFalse(index.isDeliveryTarget("CORE-1", "10.0.0.194"));
        assertFalse(index.isDeliveryTarget("ACC-100", "10.0.0.194"));
    }

    @Test
    void rejectsSubnetCarriedByTwoAccessDevices() {
        Device core = new Device("CORE-1", DeviceType.CORE, "核心交换机-CORE-1", List.of(
                new Interface("SVI100", "10.0.0.1", "255.255.255.128", "100", InterfaceRole.SVI, null, null),
                new Interface("GE0/0/1", null, null, null, InterfaceRole.PHYSICAL_UPLINK, null, null)));
        Device firstAccess = new Device("ACC-100", DeviceType.ACCESS_SWITCH, "接入交换机-研发部", List.of(
                new Interface("GE0/0/1", null, null, "100", InterfaceRole.HOST_PORT, null, null),
                new Interface("GE0/0/2", null, null, null, InterfaceRole.PHYSICAL_UPLINK, null, null)));
        Device secondAccess = new Device("ACC-200", DeviceType.ACCESS_SWITCH, "接入交换机-研发部备", List.of(
                new Interface("GE0/0/1", null, null, "100", InterfaceRole.HOST_PORT, null, null)));
        List<Link> links = List.of(
                new Link("CORE-1:GE0/0/1->ACC-100:GE0/0/2", "CORE-1", "GE0/0/1", "ACC-100", "GE0/0/2", 0, 0, 0, true),
                new Link("ACC-100:GE0/0/2->CORE-1:GE0/0/1", "ACC-100", "GE0/0/2", "CORE-1", "GE0/0/1", 0, 0, 0, true));
        TopologyPlan plan = new TopologyPlan(List.of(core, firstAccess, secondAccess), links,
                TopologyDesigner.TOPOLOGY_TYPE);
        List<SubnetAllocation> subnets = List.of(new SubnetAllocation("研发部", "100", "研发部", 25,
                "10.0.0.0", "10.0.0.127", "10.0.0.1", "10.0.0.2", "10.0.0.126", 126, 100, 100 / 125.0));

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> TopologyIndex.build(plan, subnets));

        assertTrue(error.getMessage().contains("接入设备"));
        assertTrue(error.getMessage().contains("2 台"));
    }

    @Test
    void rejectsDuplicateOutboundInterface() {
        Device core = new Device("CORE-1", DeviceType.CORE, "核心交换机-CORE-1", List.of(
                new Interface("GE0/0/1", null, null, null, InterfaceRole.PHYSICAL_UPLINK, null, null)));
        Device firstAccess = new Device("ACC-100", DeviceType.ACCESS_SWITCH, "接入交换机-研发部", List.of(
                new Interface("GE0/0/2", null, null, null, InterfaceRole.PHYSICAL_UPLINK, null, null)));
        Device secondAccess = new Device("ACC-200", DeviceType.ACCESS_SWITCH, "接入交换机-财务部", List.of(
                new Interface("GE0/0/2", null, null, null, InterfaceRole.PHYSICAL_UPLINK, null, null)));
        List<Link> links = List.of(
                new Link("CORE-1:GE0/0/1->ACC-100:GE0/0/2", "CORE-1", "GE0/0/1", "ACC-100", "GE0/0/2", 0, 0, 0, true),
                new Link("CORE-1:GE0/0/1->ACC-200:GE0/0/2", "CORE-1", "GE0/0/1", "ACC-200", "GE0/0/2", 0, 0, 0, true));
        TopologyPlan plan = new TopologyPlan(List.of(core, firstAccess, secondAccess), links,
                TopologyDesigner.TOPOLOGY_TYPE);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> TopologyIndex.build(plan, List.of()));

        assertTrue(error.getMessage().contains("出接口唯一性"));
    }

    @Test
    void rejectsPeerBackfillMismatch() {
        Device core = new Device("CORE-1", DeviceType.CORE, "核心交换机-CORE-1", List.of(
                new Interface("GE0/0/1", null, null, null, InterfaceRole.PHYSICAL_UPLINK, "ACC-999", "GE0/0/2")));
        Device access = new Device("ACC-100", DeviceType.ACCESS_SWITCH, "接入交换机-研发部", List.of(
                new Interface("GE0/0/2", null, null, null, InterfaceRole.PHYSICAL_UPLINK, null, null)));
        List<Link> links = List.of(
                new Link("CORE-1:GE0/0/1->ACC-100:GE0/0/2", "CORE-1", "GE0/0/1", "ACC-100", "GE0/0/2", 0, 0, 0, true));
        TopologyPlan plan = new TopologyPlan(List.of(core, access), links, TopologyDesigner.TOPOLOGY_TYPE);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> TopologyIndex.build(plan, List.of()));

        assertTrue(error.getMessage().contains("peer 回填"));
    }

    @Test
    void rejectsLinkReferencingMissingDevice() {
        Device core = new Device("CORE-1", DeviceType.CORE, "核心交换机-CORE-1", List.of(
                new Interface("GE0/0/1", null, null, null, InterfaceRole.PHYSICAL_UPLINK, null, null)));
        List<Link> links = List.of(
                new Link("CORE-1:GE0/0/1->ACC-100:GE0/0/2", "CORE-1", "GE0/0/1", "ACC-100", "GE0/0/2", 0, 0, 0, true));
        TopologyPlan plan = new TopologyPlan(List.of(core), links, TopologyDesigner.TOPOLOGY_TYPE);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> TopologyIndex.build(plan, List.of()));

        assertTrue(error.getMessage().contains("不存在的设备"));
    }
}