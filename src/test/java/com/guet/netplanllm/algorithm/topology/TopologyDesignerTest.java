package com.guet.netplanllm.algorithm.topology;

import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.addressing.VlsmAllocator;
import com.guet.netplanllm.algorithm.requirement.Department;
import com.guet.netplanllm.algorithm.requirement.Redundancy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopologyDesignerTest {

    private static Department dept(String name, int hosts, boolean internet) {
        return new Department(name, hosts, internet);
    }

    private static Device device(TopologyPlan plan, String id) {
        return plan.devices().stream()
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

    private static Set<String> linkIds(TopologyPlan plan) {
        return plan.links().stream().map(Link::linkId).collect(Collectors.toSet());
    }

    @Test
    void designsSingleCoreTopology() {
        List<SubnetAllocation> subnets = VlsmAllocator.allocate("10.0.0.0/16",
                List.of(dept("研发部", 100, true), dept("财务部", 50, false)), 5);

        TopologyPlan plan = TopologyDesigner.design(subnets, Redundancy.NONE);

        assertEquals(TopologyDesigner.TOPOLOGY_TYPE, plan.topologyType());
        assertEquals(4, plan.devices().size());
        assertEquals(6, plan.links().size());
        assertTrue(plan.links().stream().allMatch(Link::up));
        assertTrue(plan.links().stream().allMatch(link -> link.bandwidthMbps() == 0));

        Device core = device(plan, TopologyDesigner.PRIMARY_CORE_ID);
        assertEquals(DeviceType.CORE, core.type());
        assertEquals("10.0.0.1", iface(core, "SVI100").ip());
        assertEquals("255.255.255.128", iface(core, "SVI100").mask());
        assertEquals(InterfaceRole.SVI, iface(core, "SVI100").role());
        assertEquals("100", iface(core, "SVI100").vlan());
        assertEquals("10.0.0.129", iface(core, "SVI101").ip());
        assertEquals("255.255.255.192", iface(core, "SVI101").mask());
        assertEquals("10.0.0.193", iface(core, "GE0/0/99").ip());
        assertEquals(InterfaceRole.EXIT_LINK, iface(core, "GE0/0/99").role());
        assertNull(iface(core, "GE0/0/1").ip());
        assertEquals(InterfaceRole.PHYSICAL_UPLINK, iface(core, "GE0/0/1").role());

        Device access = device(plan, TopologyDesigner.accessId(subnets.get(0)));
        assertEquals(DeviceType.ACCESS_SWITCH, access.type());
        assertEquals("100", iface(access, "GE0/0/1").vlan());
        assertEquals(InterfaceRole.HOST_PORT, iface(access, "GE0/0/1").role());
        assertNull(iface(access, "GE0/0/1").ip());

        Device exit = device(plan, TopologyDesigner.EXIT_DEVICE_ID);
        assertEquals(DeviceType.EXIT, exit.type());
        assertEquals("10.0.0.194", iface(exit, "GE0/0/1").ip());
        assertEquals(InterfaceRole.EXIT_LINK, iface(exit, "GE0/0/1").role());

        assertTrue(linkIds(plan).contains("CORE-1:GE0/0/1->ACC-100:GE0/0/2"));
        assertTrue(linkIds(plan).contains("ACC-100:GE0/0/2->CORE-1:GE0/0/1"));
        assertTrue(linkIds(plan).contains("CORE-1:GE0/0/2->ACC-101:GE0/0/2"));
        assertTrue(linkIds(plan).contains("CORE-1:GE0/0/99->EXIT-1:GE0/0/1"));
    }

    @Test
    void designsDualCoreWithDualUplinkPerAccess() {
        List<SubnetAllocation> subnets = VlsmAllocator.allocate("10.0.0.0/16",
                List.of(dept("研发部", 100, false), dept("财务部", 50, false)), 5);

        TopologyPlan plan = TopologyDesigner.design(subnets, Redundancy.DUAL_CORE);

        assertEquals(4, plan.devices().size());
        assertEquals(8, plan.links().size());

        Device primary = device(plan, TopologyDesigner.PRIMARY_CORE_ID);
        Device secondary = device(plan, TopologyDesigner.SECONDARY_CORE_ID);
        assertEquals(DeviceType.CORE, secondary.type());
        assertEquals("10.0.0.1", iface(primary, "SVI100").ip());
        assertEquals("10.0.0.1", iface(secondary, "SVI100").ip());

        Device access = device(plan, TopologyDesigner.accessId(subnets.get(0)));
        assertEquals(2, access.interfaces().stream()
                .filter(iface -> iface.role() == InterfaceRole.PHYSICAL_UPLINK)
                .count());
        assertTrue(linkIds(plan).contains("ACC-100:GE0/0/2->CORE-1:GE0/0/1"));
        assertTrue(linkIds(plan).contains("ACC-100:GE0/0/3->CORE-2:GE0/0/1"));
        assertFalse(linkIds(plan).contains("ACC-100:GE0/0/3->CORE-1:GE0/0/1"));
    }

    @Test
    void exitLinkExistsOnlyOnPrimaryCore() {
        List<SubnetAllocation> subnets = VlsmAllocator.allocate("10.0.0.0/16",
                List.of(dept("研发部", 100, true)), 5);

        TopologyPlan plan = TopologyDesigner.design(subnets, Redundancy.DUAL_CORE);

        assertEquals(6, plan.links().size());
        Device primary = device(plan, TopologyDesigner.PRIMARY_CORE_ID);
        Device secondary = device(plan, TopologyDesigner.SECONDARY_CORE_ID);
        assertTrue(primary.interfaces().stream().anyMatch(iface -> iface.role() == InterfaceRole.EXIT_LINK));
        assertTrue(secondary.interfaces().stream().noneMatch(iface -> iface.role() == InterfaceRole.EXIT_LINK));
        assertTrue(linkIds(plan).contains("CORE-1:GE0/0/99->EXIT-1:GE0/0/1"));
        assertTrue(linkIds(plan).contains("EXIT-1:GE0/0/1->CORE-1:GE0/0/99"));
    }

    @Test
    void skipsExitDeviceWithoutInternetAccess() {
        List<SubnetAllocation> subnets = VlsmAllocator.allocate("10.0.0.0/16",
                List.of(dept("研发部", 100, false), dept("财务部", 50, false)), 5);

        TopologyPlan plan = TopologyDesigner.design(subnets, Redundancy.NONE);

        assertEquals(3, plan.devices().size());
        assertEquals(4, plan.links().size());
        assertTrue(plan.devices().stream().noneMatch(device -> device.type() == DeviceType.EXIT));
        assertTrue(plan.devices().stream()
                .flatMap(device -> device.interfaces().stream())
                .noneMatch(iface -> iface.role() == InterfaceRole.EXIT_LINK));
    }

    @Test
    void designIsDeterministic() {
        List<SubnetAllocation> subnets = VlsmAllocator.allocate("10.0.0.0/16",
                List.of(dept("研发部", 300, true), dept("财务部", 50, false), dept("人事部", 20, false)), 5);

        TopologyPlan first = TopologyDesigner.design(subnets, Redundancy.DUAL_CORE);
        TopologyPlan second = TopologyDesigner.design(subnets, Redundancy.DUAL_CORE);

        assertEquals(first, second);
        assertEquals(linkIds(first), linkIds(second));
    }

    @Test
    void rejectsDuplicateDepartmentVlan() {
        List<SubnetAllocation> subnets = List.of(
                new SubnetAllocation("研发部", "100", "研发部", 25, "10.0.0.0", "10.0.0.127",
                        "10.0.0.1", "10.0.0.2", "10.0.0.126", 126, 100, 100 / 125.0),
                new SubnetAllocation("财务部", "100", "财务部", 26, "10.0.0.128", "10.0.0.191",
                        "10.0.0.129", "10.0.0.130", "10.0.0.190", 62, 50, 50 / 61.0));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> TopologyDesigner.design(subnets, Redundancy.NONE));

        assertTrue(error.getMessage().contains("VLAN 重复"));
    }

    @Test
    void rejectsEmptyDepartmentSubnets() {
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> TopologyDesigner.design(List.of(), Redundancy.NONE));

        assertTrue(error.getMessage().contains("至少需要一个部门子网"));
    }
}