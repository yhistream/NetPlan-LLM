package com.guet.netplanllm.algorithm.acl;

import com.guet.netplanllm.algorithm.ip.Ipv4;
import com.guet.netplanllm.algorithm.ip.SubnetMath;

import java.util.List;
import java.util.Objects;

public final class AclEvaluator {

    public static final String ANY_PROTOCOL = "ip";

    public static final String ANY_CIDR = "0.0.0.0/0";

    private static final int FULL_PREFIX_LENGTH = 32;

    private static final int MAX_PORT = 65535;

    private AclEvaluator() {
    }

    public static AclVerdict evaluate(List<Acl> acls, String deviceId, String interfaceName,
                                      Direction direction, String srcIp, String dstIp,
                                      String protocol, int dstPort) {
        Objects.requireNonNull(acls, "acls");
        Objects.requireNonNull(deviceId, "deviceId");
        Objects.requireNonNull(interfaceName, "interfaceName");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(srcIp, "srcIp");
        Objects.requireNonNull(dstIp, "dstIp");
        for (Acl acl : acls) {
            if (!attachedTo(acl, deviceId, interfaceName, direction)) {
                continue;
            }
            for (AclRule rule : acl.rules()) {
                if (ruleMatches(rule, srcIp, dstIp, protocol, dstPort)) {
                    return new AclVerdict(acl, rule);
                }
            }
        }
        return AclVerdict.NO_MATCH;
    }

    private static boolean attachedTo(Acl acl, String deviceId, String interfaceName, Direction direction) {
        return acl.deviceId().equals(deviceId)
                && acl.direction() == direction
                && acl.interfaceName().equals(interfaceName);
    }

    private static boolean ruleMatches(AclRule rule, String srcIp, String dstIp, String protocol, int dstPort) {
        return protocolMatches(rule.protocol(), protocol)
                && cidrMatches(rule.srcCidr(), srcIp)
                && cidrMatches(rule.dstCidr(), dstIp)
                && portMatches(rule.dstPortRange(), dstPort);
    }

    private static boolean protocolMatches(String ruleProtocol, String protocol) {
        if (ruleProtocol == null || ruleProtocol.isBlank() || ANY_PROTOCOL.equalsIgnoreCase(ruleProtocol)) {
            return true;
        }
        return ruleProtocol.equalsIgnoreCase(protocol);
    }

    private static boolean cidrMatches(String cidr, String ip) {
        if (cidr == null || cidr.isBlank() || ANY_CIDR.equals(cidr)) {
            return true;
        }
        int slash = cidr.indexOf('/');
        String network = slash < 0 ? cidr : cidr.substring(0, slash);
        int prefixLength = slash < 0 ? FULL_PREFIX_LENGTH : prefixLength(cidr, slash);
        return SubnetMath.contains(Ipv4.parse(network).value(), prefixLength, Ipv4.parse(ip).value());
    }

    private static int prefixLength(String cidr, int slash) {
        try {
            return Integer.parseInt(cidr.substring(slash + 1));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("ACL 网段前缀长度非法: " + cidr, e);
        }
    }

    private static boolean portMatches(String dstPortRange, int dstPort) {
        if (dstPortRange == null || dstPortRange.isBlank()) {
            return true;
        }
        int dash = dstPortRange.indexOf('-');
        if (dash < 0) {
            return port(dstPortRange) == dstPort;
        }
        return dstPort >= port(dstPortRange.substring(0, dash))
                && dstPort <= port(dstPortRange.substring(dash + 1));
    }

    private static int port(String text) {
        int value;
        try {
            value = Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("ACL 端口格式非法: " + text, e);
        }
        if (value < 0 || value > MAX_PORT) {
            throw new IllegalArgumentException("ACL 端口超出 0-65535: " + text);
        }
        return value;
    }
}