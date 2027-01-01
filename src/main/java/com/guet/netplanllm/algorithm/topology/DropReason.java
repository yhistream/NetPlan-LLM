package com.guet.netplanllm.algorithm.topology;

public enum DropReason {

    NO_ROUTE,

    ACL_DENY,

    VLAN_ISOLATION,

    TTL_EXPIRED,

    LINK_DOWN,

    QUEUE_OVERFLOW
}