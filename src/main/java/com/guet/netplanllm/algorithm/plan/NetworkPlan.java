package com.guet.netplanllm.algorithm.plan;

import com.guet.netplanllm.algorithm.acl.AclPlan;
import com.guet.netplanllm.algorithm.addressing.AddressPlan;
import com.guet.netplanllm.algorithm.routing.RoutingPlan;
import com.guet.netplanllm.algorithm.topology.TopologyPlan;

public record NetworkPlan(AddressPlan addressPlan, TopologyPlan topologyPlan,
                          RoutingPlan routingPlan, AclPlan aclPlan, String designNotes) {
}