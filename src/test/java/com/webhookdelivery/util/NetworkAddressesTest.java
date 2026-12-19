package com.webhookdelivery.util;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

// Only literal addresses, so the test needs no network.
class NetworkAddressesTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "127.0.0.1",
                "0.0.0.0",
                "10.1.2.3",
                "172.16.0.1",
                "192.168.1.1",
                "169.254.169.254",
                "100.64.0.1",
                "::1",
                "[::1]",
                "fd00::1",
                "fe80::1",
                "::ffff:127.0.0.1"
            })
    void privateAndLocalAddressesAreRecognised(String host) throws Exception {
        assertTrue(NetworkAddresses.isPrivateHost(host));
    }

    @ParameterizedTest
    @ValueSource(strings = {"8.8.8.8", "93.184.216.34", "172.32.0.1", "100.128.0.1", "2606:4700:4700::1111"})
    void publicAddressesAreAllowed(String host) throws Exception {
        assertFalse(NetworkAddresses.isPrivateHost(host));
    }
}
