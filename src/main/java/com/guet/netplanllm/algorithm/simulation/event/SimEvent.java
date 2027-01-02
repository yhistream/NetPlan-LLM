package com.guet.netplanllm.algorithm.simulation.event;

public sealed interface SimEvent permits FlowStart, PacketArrive {

    double timeMs();
}