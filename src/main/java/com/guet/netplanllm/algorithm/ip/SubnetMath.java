package com.guet.netplanllm.algorithm.ip;

public final class SubnetMath {

    private SubnetMath() {
    }

    public static int mask(int prefixLength) {
        checkPrefix(prefixLength);
        if (prefixLength == 0) {
            return 0;
        }
        return (int) (0xFFFF_FFFFL << (32 - prefixLength));
    }

    public static int networkAddress(int address, int prefixLength) {
        return address & mask(prefixLength);
    }

    public static int broadcastAddress(int address, int prefixLength) {
        return networkAddress(address, prefixLength) | ~mask(prefixLength);
    }

    public static long blockSize(int prefixLength) {
        checkPrefix(prefixLength);
        return 1L << (32 - prefixLength);
    }

    public static long capacity(int prefixLength) {
        return Math.max(0, blockSize(prefixLength) - 2);
    }

    public static long hostCapacity(int prefixLength) {
        return Math.max(0, capacity(prefixLength) - 1);
    }

    public static int gatewayAddress(int networkAddress, int prefixLength) {
        requireHosts(prefixLength);
        return networkAddress + 1;
    }

    public static int firstHostAddress(int networkAddress, int prefixLength) {
        requireHosts(prefixLength);
        return networkAddress + 2;
    }

    public static int lastHostAddress(int networkAddress, int prefixLength) {
        requireHosts(prefixLength);
        return broadcastAddress(networkAddress, prefixLength) - 1;
    }

    public static boolean contains(int networkAddress, int prefixLength, int address) {
        return networkAddress(address, prefixLength) == networkAddress;
    }

    public static long alignUp(long value, long blockSize) {
        if (blockSize <= 0) {
            throw new IllegalArgumentException("块大小必须为正: " + blockSize);
        }
        return (value + blockSize - 1) / blockSize * blockSize;
    }

    public static int prefixForHosts(long requiredHosts) {
        if (requiredHosts <= 0) {
            throw new IllegalArgumentException("所需主机数必须为正: " + requiredHosts);
        }
        for (int prefix = 32; prefix >= 0; prefix--) {
            if (hostCapacity(prefix) >= requiredHosts) {
                return prefix;
            }
        }
        throw new IllegalArgumentException("所需主机数超出可分配范围: " + requiredHosts);
    }

    private static void checkPrefix(int prefixLength) {
        if (prefixLength < 0 || prefixLength > 32) {
            throw new IllegalArgumentException("前缀长度超出 0-32: " + prefixLength);
        }
    }

    private static void requireHosts(int prefixLength) {
        checkPrefix(prefixLength);
        if (hostCapacity(prefixLength) < 1) {
            throw new IllegalArgumentException("该前缀无可用主机地址: /" + prefixLength);
        }
    }
}