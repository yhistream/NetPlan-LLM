package com.guet.netplanllm.algorithm.ip;

import java.util.Objects;

public record Ipv4(int value) implements Comparable<Ipv4> {

    private static final long MAX_UNSIGNED = 0xFFFF_FFFFL;

    public static Ipv4 of(long value) {
        if (value < 0 || value > MAX_UNSIGNED) {
            throw new IllegalArgumentException("IPv4 地址超出 32 位范围: " + value);
        }
        return new Ipv4((int) value);
    }

    public static Ipv4 parse(String text) {
        Objects.requireNonNull(text, "text");
        String[] parts = text.split("\\.", -1);
        if (parts.length != 4) {
            throw new IllegalArgumentException("IPv4 地址格式非法: " + text);
        }
        long result = 0;
        for (String part : parts) {
            if (part.isEmpty() || !isAsciiDigits(part)) {
                throw new IllegalArgumentException("IPv4 地址格式非法: " + text);
            }
            long octet;
            try {
                octet = Long.parseLong(part);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("IPv4 地址格式非法: " + text, e);
            }
            if (octet > 255) {
                throw new IllegalArgumentException("IPv4 地址段超出 0-255: " + text);
            }
            result = (result << 8) | octet;
        }
        return new Ipv4((int) result);
    }

    public long longValue() {
        return (long) value & MAX_UNSIGNED;
    }

    public Ipv4 plus(long delta) {
        return of(longValue() + delta);
    }

    public Ipv4 minus(long delta) {
        return of(longValue() - delta);
    }

    public boolean isZero() {
        return value == 0;
    }

    @Override
    public int compareTo(Ipv4 other) {
        return Integer.compareUnsigned(value, other.value);
    }

    @Override
    public String toString() {
        return ((value >>> 24) & 0xFF) + "."
                + ((value >>> 16) & 0xFF) + "."
                + ((value >>> 8) & 0xFF) + "."
                + (value & 0xFF);
    }

    private static boolean isAsciiDigits(String text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}