package com.guet.netplanllm.algorithm.topology;

import java.util.List;
import java.util.Objects;

public record Device(String id, DeviceType type, String name, List<Interface> interfaces) {

    public Device {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        interfaces = List.copyOf(interfaces);
    }
}