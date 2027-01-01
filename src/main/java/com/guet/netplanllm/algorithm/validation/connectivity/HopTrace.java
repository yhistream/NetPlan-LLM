package com.guet.netplanllm.algorithm.validation.connectivity;

import com.guet.netplanllm.algorithm.topology.HopAction;

public record HopTrace(String device, String ingressIf, String matchedRoute,
                       String matchedAclRule, String egressIf, String nextHop, HopAction action) {
}