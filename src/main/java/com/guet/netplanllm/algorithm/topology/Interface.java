package com.guet.netplanllm.algorithm.topology;

public record Interface(String name, String ip, String mask, String vlan, InterfaceRole role,
                        String peerDevice, String peerInterface) {
}