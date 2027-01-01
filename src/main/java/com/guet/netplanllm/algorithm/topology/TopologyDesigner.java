package com.guet.netplanllm.algorithm.topology;

import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.addressing.VlsmAllocator;
import com.guet.netplanllm.algorithm.ip.Ipv4;
import com.guet.netplanllm.algorithm.ip.SubnetMath;
import com.guet.netplanllm.algorithm.requirement.Redundancy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public final class TopologyDesigner {

    public static final String TOPOLOGY_TYPE = "COLLAPSED_CORE";
    public static final String PRIMARY_CORE_ID = "CORE-1";
    public static final String SECONDARY_CORE_ID = "CORE-2";
    public static final String EXIT_DEVICE_ID = "EXIT-1";
    public static final String ACCESS_ID_PREFIX = "ACC-";

    private static final String PORT_FORMAT = "GE0/0/%d";
    private static final String HOST_PORT_NAME = "GE0/0/1";
    private static final String PRIMARY_UPLINK_NAME = "GE0/0/2";
    private static final String SECONDARY_UPLINK_NAME = "GE0/0/3";
    private static final String EXIT_DEVICE_PORT_NAME = "GE0/0/1";
    private static final String EXIT_CORE_PORT_NAME = "GE0/0/99";
    private static final String SVI_NAME_PREFIX = "SVI";

    private TopologyDesigner() {
    }

    public static TopologyPlan design(List<SubnetAllocation> subnets, Redundancy redundancy) {
        Objects.requireNonNull(subnets, "subnets");
        Objects.requireNonNull(redundancy, "redundancy");
        List<SubnetAllocation> deptSubnets = subnets.stream()
                .filter(subnet -> !VlsmAllocator.EXIT_SUBNET_ID.equals(subnet.subnetId()))
                .toList();
        Optional<SubnetAllocation> exitSubnet = subnets.stream()
                .filter(subnet -> VlsmAllocator.EXIT_SUBNET_ID.equals(subnet.subnetId()))
                .findFirst();
        checkSubnets(deptSubnets, subnets);

        List<String> coreIds = redundancy == Redundancy.DUAL_CORE
                ? List.of(PRIMARY_CORE_ID, SECONDARY_CORE_ID)
                : List.of(PRIMARY_CORE_ID);

        List<Device> devices = new ArrayList<>();
        devices.addAll(cores(coreIds, deptSubnets, exitSubnet));
        devices.addAll(accessSwitches(deptSubnets, coreIds.size()));
        exitSubnet.ifPresent(subnet -> devices.add(exitDevice(subnet)));

        List<Link> links = new ArrayList<>();
        for (int i = 0; i < deptSubnets.size(); i++) {
            String accessId = accessId(deptSubnets.get(i));
            for (int c = 0; c < coreIds.size(); c++) {
                String accessPort = c == 0 ? PRIMARY_UPLINK_NAME : SECONDARY_UPLINK_NAME;
                links.addAll(biDirectional(coreIds.get(c), PORT_FORMAT.formatted(i + 1), accessId, accessPort));
            }
        }
        if (exitSubnet.isPresent()) {
            links.addAll(biDirectional(PRIMARY_CORE_ID, EXIT_CORE_PORT_NAME, EXIT_DEVICE_ID, EXIT_DEVICE_PORT_NAME));
        }
        return new TopologyPlan(devices, links, TOPOLOGY_TYPE);
    }

    public static String accessId(SubnetAllocation subnet) {
        return ACCESS_ID_PREFIX + subnet.vlanId();
    }

    public static String sviName(SubnetAllocation subnet) {
        return sviName(subnet.vlanId());
    }

    public static String sviName(String vlanId) {
        return SVI_NAME_PREFIX + vlanId;
    }

    public static String linkId(String fromDevice, String fromIf, String toDevice, String toIf) {
        return fromDevice + ":" + fromIf + "->" + toDevice + ":" + toIf;
    }

    private static List<Device> cores(List<String> coreIds, List<SubnetAllocation> deptSubnets,
                                      Optional<SubnetAllocation> exitSubnet) {
        List<Device> cores = new ArrayList<>(coreIds.size());
        for (int c = 0; c < coreIds.size(); c++) {
            String coreId = coreIds.get(c);
            List<Interface> interfaces = new ArrayList<>();
            for (SubnetAllocation subnet : deptSubnets) {
                interfaces.add(new Interface(sviName(subnet), subnet.gatewayIp(),
                        maskText(subnet.prefixLength()), subnet.vlanId(), InterfaceRole.SVI, null, null));
            }
            for (int i = 0; i < deptSubnets.size(); i++) {
                interfaces.add(new Interface(PORT_FORMAT.formatted(i + 1), null, null, null,
                        InterfaceRole.PHYSICAL_UPLINK, null, null));
            }
            if (c == 0 && exitSubnet.isPresent()) {
                SubnetAllocation exit = exitSubnet.get();
                interfaces.add(new Interface(EXIT_CORE_PORT_NAME, exit.gatewayIp(), maskText(exit.prefixLength()),
                        null, InterfaceRole.EXIT_LINK, null, null));
            }
            cores.add(new Device(coreId, DeviceType.CORE, "核心交换机-" + coreId, interfaces));
        }
        return cores;
    }

    private static List<Device> accessSwitches(List<SubnetAllocation> deptSubnets, int uplinkCount) {
        List<Device> accesses = new ArrayList<>(deptSubnets.size());
        for (SubnetAllocation subnet : deptSubnets) {
            List<Interface> interfaces = new ArrayList<>();
            interfaces.add(new Interface(HOST_PORT_NAME, null, null, subnet.vlanId(),
                    InterfaceRole.HOST_PORT, null, null));
            for (int c = 0; c < uplinkCount; c++) {
                String portName = c == 0 ? PRIMARY_UPLINK_NAME : SECONDARY_UPLINK_NAME;
                interfaces.add(new Interface(portName, null, null, null,
                        InterfaceRole.PHYSICAL_UPLINK, null, null));
            }
            accesses.add(new Device(accessId(subnet), DeviceType.ACCESS_SWITCH,
                    "接入交换机-" + subnet.deptName(), interfaces));
        }
        return accesses;
    }

    private static Device exitDevice(SubnetAllocation exitSubnet) {
        Interface exitPort = new Interface(EXIT_DEVICE_PORT_NAME, exitSubnet.firstHostIp(),
                maskText(exitSubnet.prefixLength()), null, InterfaceRole.EXIT_LINK, null, null);
        return new Device(EXIT_DEVICE_ID, DeviceType.EXIT, "出口设备", List.of(exitPort));
    }

    private static List<Link> biDirectional(String fromDevice, String fromIf, String toDevice, String toIf) {
        return List.of(link(fromDevice, fromIf, toDevice, toIf), link(toDevice, toIf, fromDevice, fromIf));
    }

    private static Link link(String fromDevice, String fromIf, String toDevice, String toIf) {
        return new Link(linkId(fromDevice, fromIf, toDevice, toIf), fromDevice, fromIf, toDevice, toIf,
                0, 0, 0, true);
    }

    private static String maskText(int prefixLength) {
        return Ipv4.of(Integer.toUnsignedLong(SubnetMath.mask(prefixLength))).toString();
    }

    private static void checkSubnets(List<SubnetAllocation> deptSubnets, List<SubnetAllocation> allSubnets) {
        if (deptSubnets.isEmpty()) {
            throw new IllegalArgumentException("拓扑设计至少需要一个部门子网");
        }
        Set<String> vlanIds = new HashSet<>();
        for (SubnetAllocation subnet : deptSubnets) {
            if (!vlanIds.add(subnet.vlanId())) {
                throw new IllegalArgumentException("部门 VLAN 重复: " + subnet.vlanId());
            }
            if (VlsmAllocator.EXIT_VLAN_ID.equals(subnet.vlanId())) {
                throw new IllegalArgumentException("部门子网不能占用出口段 VLAN: " + subnet.deptName());
            }
        }
        long exitCount = allSubnets.stream()
                .filter(subnet -> VlsmAllocator.EXIT_SUBNET_ID.equals(subnet.subnetId()))
                .count();
        if (exitCount > 1) {
            throw new IllegalArgumentException("出口段最多一个，实际 " + exitCount + " 个");
        }
    }
}