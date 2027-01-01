package com.guet.netplanllm.algorithm.routing;

public record SummaryRoute(String deviceId, String dest, int prefixLength, String coversSubnets) {
}