package com.guet.netplanllm.algorithm.addressing;

import com.guet.netplanllm.algorithm.ip.Ipv4;
import com.guet.netplanllm.algorithm.ip.SubnetMath;
import com.guet.netplanllm.algorithm.requirement.Department;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class VlsmAllocator {

    public static final String EXIT_SUBNET_ID = "EXIT";
    public static final String EXIT_VLAN_ID = "0";
    public static final int EXIT_PREFIX_LENGTH = 30;
    public static final int EXIT_REQUIRED_HOSTS = 1;

    private static final int VLAN_ID_BASE = 100;

    private VlsmAllocator() {
    }

    public static List<SubnetAllocation> allocate(String addressPool, List<Department> departments,
                                                  int effectiveMaxSubnets) {
        Objects.requireNonNull(addressPool, "addressPool");
        Objects.requireNonNull(departments, "departments");
        Pool pool = parsePool(addressPool);
        checkDepartments(departments);

        boolean hasExit = departments.stream().anyMatch(Department::internetAccess);
        int totalSubnets = departments.size() + (hasExit ? 1 : 0);
        if (totalSubnets > effectiveMaxSubnets) {
            throw new IllegalArgumentException("总编址段数 " + totalSubnets
                    + " 超出上限 " + effectiveMaxSubnets + "（部门 " + departments.size()
                    + " + 出口 " + (hasExit ? 1 : 0) + "）");
        }

        List<Department> ordered = DepartmentOrder.sorted(departments);
        List<SubnetAllocation> allocations = new ArrayList<>(totalSubnets);
        long nextFree = pool.network();
        for (int i = 0; i < ordered.size(); i++) {
            Department department = ordered.get(i);
            int prefixLength = SubnetMath.prefixForHosts(department.hostCount());
            long blockSize = SubnetMath.blockSize(prefixLength);
            long network = takeBlock(pool, nextFree, blockSize, prefixLength, department.name());
            allocations.add(build(network, blockSize, prefixLength, department.name(), department.name(),
                    String.valueOf(VLAN_ID_BASE + i), department.hostCount()));
            nextFree = network + blockSize;
        }
        if (hasExit) {
            long blockSize = SubnetMath.blockSize(EXIT_PREFIX_LENGTH);
            long network = takeBlock(pool, nextFree, blockSize, EXIT_PREFIX_LENGTH, EXIT_SUBNET_ID);
            allocations.add(build(network, blockSize, EXIT_PREFIX_LENGTH, EXIT_SUBNET_ID, EXIT_SUBNET_ID,
                    EXIT_VLAN_ID, EXIT_REQUIRED_HOSTS));
        }
        return List.copyOf(allocations);
    }

    private static SubnetAllocation build(long network, long blockSize, int prefixLength,
                                          String deptName, String subnetId, String vlanId, int requiredHosts) {
        long capacity = SubnetMath.capacity(prefixLength);
        if (capacity > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("子网 /" + prefixLength + " 容量 " + capacity + " 超出 int 范围");
        }
        long hostCapacity = SubnetMath.hostCapacity(prefixLength);
        double utilization = requiredHosts / (double) Math.max(1L, hostCapacity);
        return new SubnetAllocation(deptName, vlanId, subnetId, prefixLength,
                Ipv4.of(network).toString(),
                Ipv4.of(network + blockSize - 1).toString(),
                Ipv4.of(network + 1).toString(),
                Ipv4.of(network + 2).toString(),
                Ipv4.of(network + blockSize - 2).toString(),
                (int) capacity, requiredHosts, utilization);
    }

    private static long takeBlock(Pool pool, long nextFree, long blockSize, int prefixLength, String label) {
        long network = SubnetMath.alignUp(nextFree, blockSize);
        if (network + blockSize - 1 > pool.broadcast()) {
            throw new IllegalArgumentException("地址池 " + pool.text() + " 容量不足: 无法为 " + label
                    + " 分配 /" + prefixLength + "（需 " + blockSize + " 个地址）");
        }
        return network;
    }

    private static void checkDepartments(List<Department> departments) {
        if (departments.isEmpty()) {
            throw new IllegalArgumentException("需求中至少需要一个部门");
        }
        Set<String> names = new HashSet<>();
        for (Department department : departments) {
            if (department.name() == null || department.name().isBlank()) {
                throw new IllegalArgumentException("部门名不能为空");
            }
            if (!names.add(department.name())) {
                throw new IllegalArgumentException("部门名重复: " + department.name());
            }
            if (department.hostCount() <= 0) {
                throw new IllegalArgumentException("部门主机数必须为正: " + department.name()
                        + " = " + department.hostCount());
            }
        }
    }

    private static Pool parsePool(String addressPool) {
        int slash = addressPool.indexOf('/');
        if (slash <= 0 || slash == addressPool.length() - 1) {
            throw new IllegalArgumentException("地址池格式应为 network/prefix: " + addressPool);
        }
        Ipv4 networkIp = Ipv4.parse(addressPool.substring(0, slash));
        int prefixLength;
        try {
            prefixLength = Integer.parseInt(addressPool.substring(slash + 1));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("地址池前缀非法: " + addressPool, e);
        }
        long network = networkIp.longValue();
        if (SubnetMath.networkAddress((int) network, prefixLength) != (int) network) {
            throw new IllegalArgumentException("地址池必须对齐到网络地址: " + addressPool);
        }
        long blockSize = SubnetMath.blockSize(prefixLength);
        return new Pool(network, network + blockSize - 1, addressPool);
    }

    private record Pool(long network, long broadcast, String text) {
    }
}