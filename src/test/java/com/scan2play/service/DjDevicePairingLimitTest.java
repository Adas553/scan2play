package com.scan2play.service;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The limits of "Połącz komputer"'s code: a client's wrong codes, an IPv6 client by its /64 (every address of a connection is one
 * client), and all clients' together. A wrong code never reaches the database, so none is needed here.
 */
class DjDevicePairingLimitTest {

    private static final Instant NOW = Instant.parse("2026-12-05T20:00:00Z");
    private final DjDeviceService devices = new DjDeviceService(null);

    @Test
    void anIpv6Client_isItsSlash64_notEachAddress() {
        for (int i = 0; i < DjDeviceService.PAIR_TRIES_PER_CLIENT; i++) {
            assertThat(devices.pair("000000", "x", "2001:db8:5:6::" + Integer.toHexString(i + 1), NOW).refusal())
                    .isEqualTo(DjDeviceService.PairRefusal.WRONG_CODE);
        }
        assertThat(devices.pair("000000", "x", "2001:db8:5:6:ffff::1", NOW).refusal()).as("another address of the same /64")
                .isEqualTo(DjDeviceService.PairRefusal.TOO_MANY_TRIES);
        assertThat(devices.pair("000000", "x", "2001:db8:5:7::1", NOW).refusal()).as("another /64")
                .isEqualTo(DjDeviceService.PairRefusal.WRONG_CODE);
    }

    @Test
    void everyClientsWrongCodesTogether_stopThePairing() {
        for (int i = 0; i < DjDeviceService.PAIR_FAILURES; i++) {
            devices.pair("000000", "x", "198.51." + (i / 256) + "." + (i % 256), NOW);
        }
        assertThat(devices.pair("000000", "x", "203.0.113.7", NOW).refusal()).isEqualTo(DjDeviceService.PairRefusal.TOO_MANY_TRIES);
    }
}
