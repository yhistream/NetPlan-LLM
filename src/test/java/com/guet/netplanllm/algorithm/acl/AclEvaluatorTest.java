package com.guet.netplanllm.algorithm.acl;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AclEvaluatorTest {

    private static final String SRC_IP = "10.0.0.10";

    private static final String DST_IP = "10.0.0.130";

    private static AclRule deny(int seq, String protocol, String srcCidr, String dstCidr, String portRange) {
        return new AclRule(seq, AclAction.DENY, protocol, srcCidr, dstCidr, portRange, "拒绝 " + seq);
    }

    private static AclRule permit(int seq, String protocol, String portRange) {
        return new AclRule(seq, AclAction.PERMIT, protocol, AclEvaluator.ANY_CIDR, AclEvaluator.ANY_CIDR,
                portRange, "放通 " + seq);
    }

    private static Acl acl(String name, String interfaceName, Direction direction, AclPurpose purpose,
                          List<AclRule> rules) {
        return new Acl(name, "CORE-1", interfaceName, direction, purpose, rules);
    }

    private static AclVerdict evaluate(List<Acl> acls, String protocol, int dstPort) {
        return AclEvaluator.evaluate(acls, "CORE-1", "SVI100", Direction.IN, SRC_IP, DST_IP, protocol, dstPort);
    }

    @Test
    void permitsWhenNoAclIsAttached() {
        AclVerdict verdict = evaluate(List.of(), "tcp", 443);

        assertFalse(verdict.matched());
        assertTrue(verdict.permitted());
        assertEquals(AclVerdict.NO_MATCH, verdict);
    }

    @Test
    void matchesFirstRuleAndStopsAtDeny() {
        Acl acl = acl("ISO-研发部-财务部", "SVI100", Direction.IN, AclPurpose.ISOLATION,
                List.of(deny(10, AclEvaluator.ANY_PROTOCOL, "10.0.0.0/25", "10.0.0.128/26", null),
                        permit(20, "tcp", "443")));

        AclVerdict verdict = evaluate(List.of(acl), "tcp", 443);

        assertTrue(verdict.matched());
        assertFalse(verdict.permitted());
        assertEquals("ISO-研发部-财务部#10", verdict.ruleLabel());
        assertEquals(AclPurpose.ISOLATION, verdict.purpose());
    }

    @Test
    void restrictedPermitMatchesBeforeTrailingDeny() {
        Acl acl = acl("ISO-研发部-财务部", "SVI100", Direction.IN, AclPurpose.ISOLATION,
                List.of(permit(10, "tcp", "443"),
                        deny(20, AclEvaluator.ANY_PROTOCOL, "10.0.0.0/25", "10.0.0.128/26", null)));

        AclVerdict allowed = evaluate(List.of(acl), "tcp", 443);
        AclVerdict denied = evaluate(List.of(acl), "tcp", 80);

        assertTrue(allowed.permitted());
        assertEquals("ISO-研发部-财务部#10", allowed.ruleLabel());
        assertFalse(denied.permitted());
        assertEquals("ISO-研发部-财务部#20", denied.ruleLabel());
    }

    @Test
    void skipsAclOnOtherInterfaceDeviceOrDirection() {
        List<Acl> acls = List.of(
                acl("ISO-其他接口", "SVI101", Direction.IN, AclPurpose.ISOLATION,
                        List.of(deny(10, AclEvaluator.ANY_PROTOCOL, null, null, null))),
                acl("ISO-出方向", "SVI100", Direction.OUT, AclPurpose.ISOLATION,
                        List.of(deny(10, AclEvaluator.ANY_PROTOCOL, null, null, null))),
                new Acl("SEC-其他设备", "CORE-2", "SVI100", Direction.IN, AclPurpose.SECURITY,
                        List.of(deny(10, AclEvaluator.ANY_PROTOCOL, null, null, null))));

        AclVerdict verdict = evaluate(acls, "udp", 137);

        assertFalse(verdict.matched());
        assertTrue(verdict.permitted());
    }

    @Test
    void ignoresRuleWhoseAddressOrProtocolDoesNotMatch() {
        Acl acl = acl("SEC-1", "SVI100", Direction.IN, AclPurpose.SECURITY,
                List.of(deny(10, "udp", null, null, null),
                        deny(20, AclEvaluator.ANY_PROTOCOL, "10.0.0.64/26", null, null),
                        deny(30, AclEvaluator.ANY_PROTOCOL, null, "10.0.0.192/26", null)));

        AclVerdict verdict = evaluate(List.of(acl), "tcp", 80);

        assertFalse(verdict.matched());
        assertTrue(verdict.permitted());
    }

    @Test
    void matchesDestinationPortRange() {
        Acl acl = acl("SEC-1", "SVI100", Direction.IN, AclPurpose.SECURITY,
                List.of(deny(10, "tcp", null, null, "8000-8080")));

        assertFalse(evaluate(List.of(acl), "tcp", 8043).permitted());
        assertTrue(evaluate(List.of(acl), "tcp", 8081).permitted());
        assertTrue(evaluate(List.of(acl), "udp", 8043).permitted());
    }

    @Test
    void securityPurposeYieldsSecurityVerdict() {
        Acl acl = acl("SEC-1", "SVI100", Direction.IN, AclPurpose.SECURITY,
                List.of(deny(10, "udp", null, null, "137")));

        AclVerdict verdict = evaluate(List.of(acl), "udp", 137);

        assertEquals(AclPurpose.SECURITY, verdict.purpose());
        assertEquals("SEC-1#10", verdict.ruleLabel());
    }

    @Test
    void rejectsMalformedPortRange() {
        Acl acl = acl("SEC-1", "SVI100", Direction.IN, AclPurpose.SECURITY,
                List.of(deny(10, "tcp", null, null, "80-abc")));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> evaluate(List.of(acl), "tcp", 80));

        assertTrue(error.getMessage().contains("端口"));
    }

    @Test
    void noMatchVerdictHasNoPurposeOrLabel() {
        assertThrows(IllegalStateException.class, () -> AclVerdict.NO_MATCH.purpose());
        assertThrows(IllegalStateException.class, () -> AclVerdict.NO_MATCH.ruleLabel());
    }
}