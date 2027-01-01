package com.guet.netplanllm.algorithm.acl;

public record AclVerdict(Acl acl, AclRule rule) {

    public static final AclVerdict NO_MATCH = new AclVerdict(null, null);

    public AclVerdict {
        if ((acl == null) != (rule == null)) {
            throw new IllegalArgumentException("命中的 ACL 与规则必须同时存在或同时为空");
        }
    }

    public boolean matched() {
        return rule != null;
    }

    public boolean permitted() {
        return rule == null || rule.action() == AclAction.PERMIT;
    }

    public AclPurpose purpose() {
        if (acl == null) {
            throw new IllegalStateException("未命中任何 ACL 规则，没有 purpose");
        }
        return acl.purpose();
    }

    public String ruleLabel() {
        if (rule == null) {
            throw new IllegalStateException("未命中任何 ACL 规则，没有规则标识");
        }
        return acl.name() + "#" + rule.seq();
    }
}