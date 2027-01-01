package com.guet.netplanllm.algorithm.acl;

import java.util.List;

public record AclPlan(List<Acl> acls) {

    public AclPlan {
        acls = List.copyOf(acls);
    }
}