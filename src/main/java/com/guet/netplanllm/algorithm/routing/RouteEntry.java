package com.guet.netplanllm.algorithm.routing;

public record RouteEntry(String dest, int prefixLength, String nextHop,
                         String outInterface, int metric, RouteSource source, int areaId) {
}