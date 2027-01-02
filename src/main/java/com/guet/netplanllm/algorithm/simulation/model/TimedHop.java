package com.guet.netplanllm.algorithm.simulation.model;

import com.guet.netplanllm.algorithm.topology.HopAction;

import java.util.Objects;

public record TimedHop(String device, String ingressIf, double arriveTimeMs,
                       String matchedRoute, String matchedAclRule,
                       String egressIf, String nextHop, double departTimeMs,
                       int queueLengthAtArrival, HopAction action) {

    public TimedHop {
        Objects.requireNonNull(device, "device");
        Objects.requireNonNull(action, "action");
        requireNonNegative(arriveTimeMs, "到达时刻");
        requireNonNegative(departTimeMs, "离开时刻");
        if (departTimeMs < arriveTimeMs) {
            throw new IllegalArgumentException("离开时刻不能早于到达时刻: " + departTimeMs + " < " + arriveTimeMs);
        }
        if (queueLengthAtArrival < 0) {
            throw new IllegalArgumentException("到达时队列长度不能为负: " + queueLengthAtArrival);
        }
    }

    private static void requireNonNegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0) {
            throw new IllegalArgumentException(name + "必须为非负有限值: " + value);
        }
    }
}