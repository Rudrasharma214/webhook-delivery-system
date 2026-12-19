package com.webhookdelivery.util;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;

/** Tells public internet addresses apart from private and local ones, to stop webhooks reaching internal hosts. */
public final class NetworkAddresses {

    private NetworkAddresses() {}

    /** True if any address of the host is private or local. */
    public static boolean isPrivateHost(String host) throws UnknownHostException {
        return Arrays.stream(InetAddress.getAllByName(host)).anyMatch(NetworkAddresses::isPrivate);
    }

    static boolean isPrivate(InetAddress address) {
        return address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()
                || isReserved(address.getAddress());
    }

    // Ranges the InetAddress methods do not cover.
    private static boolean isReserved(byte[] bytes) {
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        if (bytes.length == 4) {
            return first == 0
                    || first >= 240
                    || (first == 100 && (second & 0xc0) == 64) // 100.64/10, carrier-grade NAT
                    || (first == 192 && second == 0 && bytes[2] == 0) // 192.0.0/24
                    || (first == 198 && (second & 0xfe) == 18); // 198.18/15, benchmarking
        }
        return (first & 0xfe) == 0xfc // fc00::/7, unique local
                || (first == 0x20 && second == 0x02) // 2002::/16, 6to4 wraps an IPv4 address
                || (first == 0x00 && second == 0x64 && (bytes[2] & 0xff) == 0xff); // 64:ff9b::/96, NAT64
    }
}
