package com.scan2play.repository;

import com.scan2play.PostgresIntegrationTest;
import com.scan2play.service.PartySettingsCommandService;
import com.scan2play.service.PartySettingsQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.security.SecureRandom;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "Wpisz kod imprezy" with an older code copied by eye — O read for 0, I for 1 — on a real PostgreSQL: the one query of the code's
 * other readings ({@code PartySettingsRepository.findExistingCodes}) finds the party it was meant to be, and only that one.
 */
class PartyCodeLookalikeIT extends PostgresIntegrationTest {

    private static final SecureRandom RANDOM = new SecureRandom();

    @Autowired PartySettingsRepository parties;
    @Autowired PartySettingsCommandService commands;
    @Autowired PartySettingsQueryService queries;
    @Autowired JdbcTemplate jdbc;

    /** A party with an older code: O, 0, I or 1 in it, as codes were given before the new alphabet. */
    private String partyWithOlderCode() {
        String code = "1O" + randomLetters(3);
        String made = commands.getOrCreatePartyForDj("lookalike-" + System.nanoTime()).getPartyCode();
        jdbc.update("UPDATE party_settings SET party_code = ? WHERE party_code = ?", code, made);
        return code;
    }

    private static String randomLetters(int count) {
        String letters = "ABCDEFGHJKMNPQRSTUVWXYZ";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < count; i++) {
            sb.append(letters.charAt(RANDOM.nextInt(letters.length())));
        }
        return sb.toString();
    }

    @Test
    void aCodeReadTheOtherWayRound_findsItsParty_andNothingElse() {
        String code = partyWithOlderCode();
        String misread = "I0" + code.substring(2);   // both characters read for their lookalikes

        assertThat(parties.findExistingCodes(List.of(misread, code, "ZZZZZ"))).containsExactly(code);
        assertThat(queries.lookalikeParty(misread)).contains(code);
        assertThat(queries.lookalikeParty("I0234")).as("no party of any reading (digits: never one of these codes)").isEmpty();
    }
}
