package com.guet.netplanllm.algorithm.addressing;

public record SubnetAllocation(String deptName, String vlanId, String subnetId, int prefixLength,
                               String networkAddress, String broadcastAddress,
                               String gatewayIp, String firstHostIp, String lastHostIp,
                               int capacity, int requiredHosts, double utilization) {
}