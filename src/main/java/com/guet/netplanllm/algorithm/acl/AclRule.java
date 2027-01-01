package com.guet.netplanllm.algorithm.acl;

public record AclRule(int seq, AclAction action, String protocol, String srcCidr,
                      String dstCidr, String dstPortRange, String description) {
}