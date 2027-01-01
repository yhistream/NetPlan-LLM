package com.guet.netplanllm.algorithm.acl;

import java.util.List;
import java.util.Objects;

public record Acl(String name, String deviceId, String interfaceName, Direction direction,
                  AclPurpose purpose, List<AclRule> rules) {

    public Acl {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(deviceId, "deviceId");
        Objects.requireNonNull(interfaceName, "interfaceName");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(purpose, "purpose");
        rules = List.copyOf(rules);
    }
}