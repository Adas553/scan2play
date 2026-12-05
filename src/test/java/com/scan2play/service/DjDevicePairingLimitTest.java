package com.scan2play.service;

import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "Połącz komputer"'s code as made and as typed, and its limits: a client's wrong codes, an IPv6 client by its /64 (every address of a connection is one
 * client), and all clients' together. A wrong code never reaches the database, so none is needed here.
 */
class DjDevicePairingLimitTest {

    private static final Instant NOW = Instant.parse("2026-12-05T20:00:00Z");
    private final DjDeviceService devices = new DjDeviceService(null);

    @Test
    void anIpv6Client_isItsSlash64_notEachAddress() {
        for (int i = 0; i < DjDeviceService.PAIR_TRIES_PER_CLIENT; i++) {
            assertThat(devices.pair("00000000", "x", "2001:db8:5:6::" + Integer.toHexString(i + 1), NOW).refusal())
                    .isEqualTo(DjDeviceService.PairRefusal.WRONG_CODE);
        }
        assertThat(devices.pair("00000000", "x", "2001:db8:5:6:ffff::1", NOW).refusal()).as("another address of the same /64")
                .isEqualTo(DjDeviceService.PairRefusal.TOO_MANY_TRIES);
        assertThat(devices.pair("00000000", "x", "2001:db8:5:7::1", NOW).refusal()).as("another /64")
                .isEqualTo(DjDeviceService.PairRefusal.WRONG_CODE);
    }

    @Test
    void everyClientsWrongCodesTogether_stopThePairing() {
        for (int i = 0; i < DjDeviceService.PAIR_FAILURES; i++) {
            devices.pair("00000000", "x", "198.51." + (i / 256) + "." + (i % 256), NOW);
        }
        assertThat(devices.pair("00000000", "x", "203.0.113.7", NOW).refusal()).isEqualTo(DjDeviceService.PairRefusal.TOO_MANY_TRIES);
    }

    @Test
    void aNewCode_isEightCharactersOfTheAlphabet_andAPartyHasOneAtATime() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String code = devices.newCode("P" + i);
            assertThat(code).hasSize(DjDeviceService.CODE_LENGTH).matches("[0-9A-HJKMNP-TV-Z]{8}");
            assertThat(DjDeviceService.plainCode(code)).isEqualTo(code);
            seen.add(code);
        }
        assertThat(seen).as("200 codes, each of 2^40").hasSize(200);
    }

    @Test
    void theCodeAsTyped_isReadAsMeant() {
        assertThat(DjDeviceService.plainCode("K7RM-4XQP")).isEqualTo("K7RM4XQP");
        assertThat(DjDeviceService.plainCode(" k7rm 4xqp ")).isEqualTo("K7RM4XQP");
        assertThat(DjDeviceService.plainCode("K7RM\u00a04XQP")).as("a no-break space of a copy").isEqualTo("K7RM4XQP");
        assertThat(DjDeviceService.plainCode("oOiIlL00")).as("O as 0, I and L as 1").isEqualTo("00111100");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"123456", "K7RM4XQ", "K7RM4XQPZ", "K7RM4XQU", "K7RM_4XQP", "K7RM4XQ\u00c9"})
    void noCode_isRefusedBeforeTheCodesAreLookedAt(String typed) {
        assertThat(DjDeviceService.plainCode(typed)).isNull();
    }
}
