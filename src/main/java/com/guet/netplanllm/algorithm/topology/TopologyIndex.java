package com.guet.netplanllm.algorithm.topology;

import com.guet.netplanllm.algorithm.addressing.SubnetAllocation;
import com.guet.netplanllm.algorithm.addressing.VlsmAllocator;
import com.guet.netplanllm.algorithm.ip.Ipv4;
import com.guet.netplanllm.algorithm.ip.SubnetMath;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public record TopologyIndex(Map<String, String> accessDeviceBySubnetPrefix,
                            Map<String, String> gatewayDeviceBySubnetPrefix,
                            Map<String, String> trunkIfByCoreAndSubnet,
                            Map<String, String> deviceByExactIp,
                            Map<String, Link> linkByFromDeviceAndIf) {

    private static final String KEY_SEPARATOR = "|";

    public TopologyIndex {
        accessDeviceBySubnetPrefix = Collections.unmodifiableMap(new LinkedHashMap<>(accessDeviceBySubnetPrefix));
        gatewayDeviceBySubnetPrefix = Collections.unmodifiableMap(new LinkedHashMap<>(gatewayDeviceBySubnetPrefix));
        trunkIfByCoreAndSubnet = Collections.unmodifiableMap(new LinkedHashMap<>(trunkIfByCoreAndSubnet));
        deviceByExactIp = Collections.unmodifiableMap(new LinkedHashMap<>(deviceByExactIp));
        linkByFromDeviceAndIf = Collections.unmodifiableMap(new LinkedHashMap<>(linkByFromDeviceAndIf));
    }

    public static TopologyIndex build(TopologyPlan plan, List<SubnetAllocation> subnets) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(subnets, "subnets");
        Map<String, Device> devices = indexDevices(plan.devices());
        Map<String, Link> links = indexLinks(plan.links(), devices);
        List<SubnetAllocation> deptSubnets = subnets.stream()
                .filter(subnet -> !VlsmAllocator.EXIT_SUBNET_ID.equals(subnet.subnetId()))
                .toList();

        Map<String, String> accessBySubnet = new LinkedHashMap<>();
        Map<String, String> gatewayBySubnet = new LinkedHashMap<>();
        Map<String, String> trunkByCore = new LinkedHashMap<>();
        for (SubnetAllocation subnet : deptSubnets) {
            String subnetPrefix = subnetPrefix(subnet);
            Device access = uniqueAccessDevice(devices, subnet);
            accessBySubnet.put(subnetPrefix, access.id());
            List<Device> gateways = gatewayDevices(devices, subnet);
            Device primaryGateway = primaryGateway(gateways);
            gatewayBySubnet.put(subnetPrefix, primaryGateway.id());
            for (Device gateway : gateways) {
                trunkByCore.put(deviceAndSubnet(gateway.id(), subnetPrefix),
                        uniqueTrunkIf(gateway, access, links, subnet));
            }
        }
        return new TopologyIndex(accessBySubnet, gatewayBySubnet, trunkByCore,
                exactIpIndex(devices), links);
    }

    public static String subnetPrefix(SubnetAllocation subnet) {
        return subnet.networkAddress() + "/" + subnet.prefixLength();
    }

    public String accessDeviceForHostIp(String hostIp) {
        String subnetPrefix = subnetPrefixOfHostIp(hostIp)
                .orElseThrow(() -> new IllegalStateException("主机地址不属于任何部门子网: " + hostIp));
        return accessDeviceBySubnetPrefix.get(subnetPrefix);
    }

    public String gatewayDeviceForHostIp(String hostIp) {
        String subnetPrefix = subnetPrefixOfHostIp(hostIp)
                .orElseThrow(() -> new IllegalStateException("主机地址不属于任何部门子网: " + hostIp));
        return gatewayDeviceBySubnetPrefix.get(subnetPrefix);
    }

    public String trunkIf(String coreDeviceId, String subnetPrefix) {
        String trunkIf = trunkIfByCoreAndSubnet.get(deviceAndSubnet(coreDeviceId, subnetPrefix));
        if (trunkIf == null) {
            throw new IllegalStateException("核心 " + coreDeviceId + " 没有通往子网 " + subnetPrefix + " 的 trunk 接口");
        }
        return trunkIf;
    }

    public Optional<Link> outboundLink(String deviceId, String ifName) {
        return Optional.ofNullable(linkByFromDeviceAndIf.get(deviceAndIf(deviceId, ifName)));
    }

    public boolean isDeliveryTarget(String currentDeviceId, String dstIp) {
        String exitDevice = deviceByExactIp.get(dstIp);
        if (exitDevice != null) {
            return exitDevice.equals(currentDeviceId);
        }
        return subnetPrefixOfHostIp(dstIp)
                .map(accessDeviceBySubnetPrefix::get)
                .map(currentDeviceId::equals)
                .orElse(false);
    }

    private Optional<String> subnetPrefixOfHostIp(String hostIp) {
        Ipv4 address = Ipv4.parse(hostIp);
        for (String subnetPrefix : accessDeviceBySubnetPrefix.keySet()) {
            if (containsHost(subnetPrefix, address)) {
                return Optional.of(subnetPrefix);
            }
        }
        return Optional.empty();
    }

    private static boolean containsHost(String subnetPrefix, Ipv4 address) {
        int slash = subnetPrefix.indexOf('/');
        Ipv4 network = Ipv4.parse(subnetPrefix.substring(0, slash));
        int prefixLength = Integer.parseInt(subnetPrefix.substring(slash + 1));
        return SubnetMath.contains(network.value(), prefixLength, address.value());
    }

    private static Map<String, Device> indexDevices(List<Device> devices) {
        Map<String, Device> byId = new LinkedHashMap<>();
        for (Device device : devices) {
            if (byId.putIfAbsent(device.id(), device) != null) {
                throw new IllegalStateException("设备 id 重复: " + device.id());
            }
        }
        return byId;
    }

    private static Map<String, Link> indexLinks(List<Link> links, Map<String, Device> devices) {
        Map<String, Link> byFromDeviceAndIf = new LinkedHashMap<>();
        for (Link link : links) {
            Device from = requireDevice(devices, link.fromDevice());
            Device to = requireDevice(devices, link.toDevice());
            Interface fromIf = requireInterface(from, link.fromIf());
            requireInterface(to, link.toIf());
            checkPeerBackfill(fromIf, link);
            String key = deviceAndIf(link.fromDevice(), link.fromIf());
            if (byFromDeviceAndIf.putIfAbsent(key, link) != null) {
                throw new IllegalStateException("出接口唯一性被破坏: " + key + " 上有两条出向链路");
            }
        }
        return byFromDeviceAndIf;
    }

    private static void checkPeerBackfill(Interface fromIf, Link link) {
        if (fromIf.peerDevice() == null && fromIf.peerInterface() == null) {
            return;
        }
        if (!link.toDevice().equals(fromIf.peerDevice()) || !link.toIf().equals(fromIf.peerInterface())) {
            throw new IllegalStateException("接口 peer 回填与链路不一致: " + link.linkId()
                    + "（peer=" + fromIf.peerDevice() + ":" + fromIf.peerInterface() + "）");
        }
    }

    private static Device requireDevice(Map<String, Device> devices, String deviceId) {
        Device device = devices.get(deviceId);
        if (device == null) {
            throw new IllegalStateException("链路引用了不存在的设备: " + deviceId);
        }
        return device;
    }

    private static Interface requireInterface(Device device, String ifName) {
        return device.interfaces().stream()
                .filter(iface -> iface.name().equals(ifName))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("设备 " + device.id() + " 不存在接口 " + ifName));
    }

    private static Device uniqueAccessDevice(Map<String, Device> devices, SubnetAllocation subnet) {
        List<Device> candidates = new ArrayList<>();
        for (Device device : devices.values()) {
            if (device.type() != DeviceType.ACCESS_SWITCH) {
                continue;
            }
            boolean carriesVlan = device.interfaces().stream()
                    .anyMatch(iface -> iface.role() == InterfaceRole.HOST_PORT
                            && subnet.vlanId().equals(iface.vlan()));
            if (carriesVlan) {
                candidates.add(device);
            }
        }
        if (candidates.size() != 1) {
            throw new IllegalStateException("子网 " + subnetPrefix(subnet) + "（VLAN " + subnet.vlanId()
                    + "）匹配到 " + candidates.size() + " 台接入设备，必须恰好 1 台");
        }
        return candidates.get(0);
    }

    private static List<Device> gatewayDevices(Map<String, Device> devices, SubnetAllocation subnet) {
        List<Device> candidates = new ArrayList<>();
        for (Device device : devices.values()) {
            if (device.type() != DeviceType.CORE) {
                continue;
            }
            boolean holdsSvi = device.interfaces().stream()
                    .anyMatch(iface -> iface.role() == InterfaceRole.SVI
                            && subnet.vlanId().equals(iface.vlan()));
            if (holdsSvi) {
                candidates.add(device);
            }
        }
        if (candidates.isEmpty()) {
            throw new IllegalStateException("子网 " + subnetPrefix(subnet) + "（VLAN " + subnet.vlanId()
                    + "）没有任何核心设备持 SVI");
        }
        return candidates;
    }

    private static Device primaryGateway(List<Device> gateways) {
        // 主用网关固定为 CORE-1，不模拟 VRRP 主备切换
        return gateways.stream()
                .filter(device -> TopologyDesigner.PRIMARY_CORE_ID.equals(device.id()))
                .findFirst()
                .orElseGet(() -> gateways.stream()
                        .min(Comparator.comparing(Device::id))
                        .orElseThrow());
    }

    private static String uniqueTrunkIf(Device gateway, Device access, Map<String, Link> linksByFromDeviceAndIf,
                                        SubnetAllocation subnet) {
        List<Link> candidates = new ArrayList<>();
        for (Link link : linksByFromDeviceAndIf.values()) {
            if (gateway.id().equals(link.fromDevice()) && access.id().equals(link.toDevice())) {
                candidates.add(link);
            }
        }
        if (candidates.size() != 1) {
            throw new IllegalStateException("核心 " + gateway.id() + " 通往接入设备 " + access.id()
                    + " 的出接口不唯一（" + candidates.size() + " 条），子网 " + subnetPrefix(subnet));
        }
        return candidates.get(0).fromIf();
    }

    private static Map<String, String> exactIpIndex(Map<String, Device> devices) {
        Map<String, String> byIp = new LinkedHashMap<>();
        for (Device device : devices.values()) {
            if (device.type() != DeviceType.EXIT) {
                continue;
            }
            for (Interface iface : device.interfaces()) {
                if (iface.role() == InterfaceRole.EXIT_LINK && iface.ip() != null
                        && byIp.putIfAbsent(iface.ip(), device.id()) != null) {
                    throw new IllegalStateException("出口段接口地址重复: " + iface.ip());
                }
            }
        }
        return byIp;
    }

    private static String deviceAndIf(String deviceId, String ifName) {
        return deviceId + KEY_SEPARATOR + ifName;
    }

    private static String deviceAndSubnet(String deviceId, String subnetPrefix) {
        return deviceId + KEY_SEPARATOR + subnetPrefix;
    }
}