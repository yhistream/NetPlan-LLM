package com.guet.netplanllm.algorithm.addressing;

import com.guet.netplanllm.algorithm.requirement.Department;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VlsmAllocatorTest {

    private static Department dept(String name, int hosts, boolean internet) {
        return new Department(name, hosts, internet);
    }

    @Test
    void allocatesByDescendingHostCountWithAlignment() {
        List<SubnetAllocation> result = VlsmAllocator.allocate("10.0.0.0/16",
                List.of(dept("研发部", 200, false), dept("财务部", 50, false)), 5);

        assertEquals(2, result.size());

        SubnetAllocation big = result.get(0);
        assertEquals("研发部", big.subnetId());
        assertEquals(24, big.prefixLength());
        assertEquals("10.0.0.0", big.networkAddress());
        assertEquals("10.0.0.255", big.broadcastAddress());
        assertEquals("10.0.0.1", big.gatewayIp());
        assertEquals("10.0.0.2", big.firstHostIp());
        assertEquals("10.0.0.254", big.lastHostIp());
        assertEquals(254, big.capacity());
        assertEquals(200, big.requiredHosts());
        assertEquals(200 / 253.0, big.utilization(), 1e-9);

        SubnetAllocation small = result.get(1);
        assertEquals("财务部", small.subnetId());
        assertEquals(26, small.prefixLength());
        assertEquals("10.0.1.0", small.networkAddress());
        assertEquals("10.0.1.63", small.broadcastAddress());
        assertEquals("10.0.1.1", small.gatewayIp());
        assertEquals("10.0.1.2", small.firstHostIp());
        assertEquals("10.0.1.62", small.lastHostIp());
        assertEquals(62, small.capacity());
        assertEquals(50 / 61.0, small.utilization(), 1e-9);
    }

    @Test
    void vlanIdsFollowCanonicalOrder() {
        List<SubnetAllocation> result = VlsmAllocator.allocate("10.0.0.0/16",
                List.of(dept("小部门", 10, false), dept("大部门", 300, false), dept("中部门", 100, false)), 5);

        assertEquals("大部门", result.get(0).deptName());
        assertEquals("100", result.get(0).vlanId());
        assertEquals("中部门", result.get(1).deptName());
        assertEquals("101", result.get(1).vlanId());
        assertEquals("小部门", result.get(2).deptName());
        assertEquals("102", result.get(2).vlanId());
    }

    @Test
    void exitSubnetIsAlwaysLastAndSlash30() {
        List<SubnetAllocation> result = VlsmAllocator.allocate("10.0.0.0/16",
                List.of(dept("研发部", 200, true)), 5);

        assertEquals(2, result.size());
        SubnetAllocation exit = result.get(1);
        assertEquals("EXIT", exit.subnetId());
        assertEquals("EXIT", exit.deptName());
        assertEquals("0", exit.vlanId());
        assertEquals(30, exit.prefixLength());
        assertEquals("10.0.1.0", exit.networkAddress());
        assertEquals("10.0.1.3", exit.broadcastAddress());
        assertEquals("10.0.1.1", exit.gatewayIp());
        assertEquals("10.0.1.2", exit.firstHostIp());
        assertEquals("10.0.1.2", exit.lastHostIp());
        assertEquals(2, exit.capacity());
        assertEquals(1, exit.requiredHosts());
        assertEquals(1.0, exit.utilization(), 1e-9);
    }

    @Test
    void countsExitSubnetAgainstBudget() {
        List<Department> fourDepts = List.of(dept("A", 10, false), dept("B", 10, false),
                dept("C", 10, false), dept("D", 10, true));

        assertEquals(5, VlsmAllocator.allocate("10.0.0.0/16", fourDepts, 5).size());

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> VlsmAllocator.allocate("10.0.0.0/16", fourDepts, 4));
        assertTrue(ex.getMessage().contains("总编址段数 5"));
    }

    @Test
    void countsBudgetWithoutExitSubnet() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> VlsmAllocator.allocate("10.0.0.0/16",
                        List.of(dept("A", 10, false), dept("B", 10, false)), 1));
        assertTrue(ex.getMessage().contains("总编址段数 2"));
        assertTrue(ex.getMessage().contains("出口 0"));
    }

    @Test
    void rejectsCapacityBeyondIntRange() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> VlsmAllocator.allocate("0.0.0.0/0",
                        List.of(dept("A", Integer.MAX_VALUE, false)), 5));
        assertTrue(ex.getMessage().contains("超出 int 范围"));
    }

    @Test
    void rejectsWhenPoolIsExhausted() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> VlsmAllocator.allocate("10.0.0.0/24",
                        List.of(dept("A", 100, false), dept("B", 100, false), dept("C", 100, false)), 5));
        assertTrue(ex.getMessage().contains("容量不足"));
        assertTrue(ex.getMessage().contains("C"));
    }

    @Test
    void rejectsInvalidDepartments() {
        assertThrows(IllegalArgumentException.class,
                () -> VlsmAllocator.allocate("10.0.0.0/16", List.of(), 5));
        assertThrows(IllegalArgumentException.class,
                () -> VlsmAllocator.allocate("10.0.0.0/16", List.of(dept("", 10, false)), 5));
        assertThrows(IllegalArgumentException.class,
                () -> VlsmAllocator.allocate("10.0.0.0/16", List.of(dept(null, 10, false)), 5));
        assertThrows(IllegalArgumentException.class,
                () -> VlsmAllocator.allocate("10.0.0.0/16", List.of(dept("A", 10, false), dept("A", 20, false)), 5));
        assertThrows(IllegalArgumentException.class,
                () -> VlsmAllocator.allocate("10.0.0.0/16", List.of(dept("A", 0, false)), 5));
        assertThrows(IllegalArgumentException.class,
                () -> VlsmAllocator.allocate("10.0.0.0/16", List.of(dept("A", -1, false)), 5));
    }

    @Test
    void rejectsMalformedOrMisalignedPool() {
        List<Department> depts = List.of(dept("A", 10, false));
        assertThrows(IllegalArgumentException.class, () -> VlsmAllocator.allocate("10.0.0.0", depts, 5));
        assertThrows(IllegalArgumentException.class, () -> VlsmAllocator.allocate("10.0.0.0/", depts, 5));
        assertThrows(IllegalArgumentException.class, () -> VlsmAllocator.allocate("/16", depts, 5));
        assertThrows(IllegalArgumentException.class, () -> VlsmAllocator.allocate("10.0.0.0/33", depts, 5));
        assertThrows(IllegalArgumentException.class, () -> VlsmAllocator.allocate("10.0.0.0/x", depts, 5));
        assertThrows(IllegalArgumentException.class, () -> VlsmAllocator.allocate("10.0.0.1/16", depts, 5));
    }

    @Test
    void sameInputProducesSameOutput() {
        List<Department> depts = List.of(dept("研发部", 200, true), dept("财务部", 50, false));
        assertEquals(VlsmAllocator.allocate("10.0.0.0/16", depts, 5),
                VlsmAllocator.allocate("10.0.0.0/16", depts, 5));
    }

    @Test
    void inputOrderDoesNotAffectResult() {
        List<Department> ascending = List.of(dept("A", 10, false), dept("B", 300, false), dept("C", 60, false));
        List<Department> shuffled = List.of(dept("C", 60, false), dept("A", 10, false), dept("B", 300, false));
        assertEquals(VlsmAllocator.allocate("10.0.0.0/16", ascending, 5),
                VlsmAllocator.allocate("10.0.0.0/16", shuffled, 5));
    }

    @Test
    void equalHostCountBreaksTieByDepartmentName() {
        List<SubnetAllocation> result = VlsmAllocator.allocate("10.0.0.0/16",
                List.of(dept("B", 50, false), dept("A", 50, false)), 5);

        assertEquals("A", result.get(0).deptName());
        assertEquals("10.0.0.0", result.get(0).networkAddress());
        assertEquals("B", result.get(1).deptName());
        assertEquals("10.0.0.64", result.get(1).networkAddress());
    }
}