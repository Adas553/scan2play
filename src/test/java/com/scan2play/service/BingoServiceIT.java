package com.scan2play.service;

import com.scan2play.PostgresIntegrationTest;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.repository.PartySettingsRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * "Bingo muzyczne" (V88) on a real PostgreSQL: one game of a party runs at a time, under two starts at once too; a field is ticked by
 * the night's set, a request marked played and the DJ's "✔" — only since the start; a full card wins one code, under two looks at
 * once too, and guests winning at once get different codes; the cards are counted once each; the games go with the party and the
 * purge.
 */
class BingoServiceIT extends PostgresIntegrationTest {

    @Autowired BingoService bingo;
    @Autowired PartySettingsRepository parties;
    @Autowired JdbcTemplate jdbc;

    private static final List<String> ARTISTS = List.of("Wilki", "Dżem", "Perfect", "Lady Pank", "Kygo & Selena Gomez", "Dua Lipa",
            "Sanah", "Daft Punk", "ABBA", "The Beatles", "Queen", "Shakira", "Bajm", "Maryla Rodowicz");

    private String party() {
        String code = newPartyCode('B');
        parties.saveAndFlush(PartySettingsEntity.builder().partyCode(code).ownerId("bingo-" + code).active(true).build());
        return code;
    }

    private BingoService.Game started(String party) {
        assertThat(bingo.start(party, ARTISTS)).isEqualTo(BingoService.Started.STARTED);
        bingo.forgetCaches();
        return bingo.running(party).orElseThrow();
    }

    private void played(String party, String artist, String title, Instant at) {
        com.scan2play.util.LibraryKey key = com.scan2play.util.LibraryKey.of(artist, title);
        jdbc.update("INSERT INTO deck_play (party_code, started_at, artist, title, title_key, artists_key, program) VALUES (?, ?, ?, ?, ?, ?, ?)",
                party, Timestamp.from(at), artist, title, key.title(), key.artists(), "VirtualDJ");
    }

    @Test
    void oneGameRuns_aNewOneEndsTheOneBefore_andTwoStartsAtOnceLeaveOne() throws Exception {
        String party = party();
        BingoService.Game first = started(party);
        BingoService.Game second = started(party);
        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(bingo.game(party, first.id()).orElseThrow().running()).isFalse();
        List<BingoService.Started> both = atOnce(2, n -> bingo.start(party, ARTISTS));
        assertThat(both).containsOnly(BingoService.Started.STARTED);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM party_bingo WHERE party_code = ? AND ended_at IS NULL", Integer.class, party))
                .isEqualTo(1);
        assertThat(bingo.end(party, second.id())).isTrue();
        assertThat(bingo.start("NOPE9", ARTISTS)).isEqualTo(BingoService.Started.NO_PARTY);
    }

    @Test
    void aField_isTicked_byTheSet_aPlayedRequest_andTheDjsMark_onlySinceTheStart() {
        String party = party();
        played(party, "Wilki", "Baśka", Instant.now().minus(Duration.ofHours(1)));   // the warm-up: before the game
        BingoService.Game game = started(party);
        Instant now = Instant.now().plusSeconds(1);
        played(party, "Wilki", "Bohema", now);
        played(party, "Selena Gomez", "Lose You", now);   // one of "Kygo & Selena Gomez"
        played(party, "Beatles", "Help!", now);           // "The Beatles"
        jdbc.update("INSERT INTO song_requests (party_code, song_name, decision, requested_at, played_at)"
                + " VALUES (?, 'Dżem - Wehikuł czasu', 'PLAY', ?, ?)",
                party, Timestamp.from(now), Timestamp.from(now));
        assertThat(bingo.mark(party, game.id(), ARTISTS.indexOf("Queen"), true)).isTrue();
        bingo.forgetCaches();
        var plays = bingo.plays(game);
        assertThat(plays.keySet()).containsExactlyInAnyOrder(ARTISTS.indexOf("Wilki"), ARTISTS.indexOf("Kygo & Selena Gomez"),
                ARTISTS.indexOf("The Beatles"), ARTISTS.indexOf("Dżem"), ARTISTS.indexOf("Queen"));
        assertThat(plays.get(ARTISTS.indexOf("Dżem")).source()).isEqualTo(BingoService.Source.REQUEST);
        assertThat(plays.get(ARTISTS.indexOf("Queen")).source()).isEqualTo(BingoService.Source.DJ);
        assertThat(bingo.mark(party, game.id(), ARTISTS.indexOf("Queen"), false)).isTrue();
        bingo.forgetCaches();
        assertThat(bingo.plays(game)).doesNotContainKey(ARTISTS.indexOf("Queen"));
        assertThat(bingo.mark(party, game.id(), 99, true)).as("no such artist").isFalse();
        bingo.end(party, game.id());
        assertThat(bingo.mark(party, game.id(), 0, true)).as("ended").isFalse();
    }

    @Test
    void aFullCard_winsOneCode_underTwoLooksAtOnce_andWinnersAtOnceGetDifferentCodes() throws Exception {
        String party = party();
        BingoService.Game game = started(party);
        List<String> voters = IntStream.range(0, 8).mapToObj(i -> "voter-" + i).toList();
        voters.forEach(voter -> assertThat(bingo.card(game, voter, true)).isPresent());
        assertThat(bingo.card(game, "voter-0", true)).isPresent();
        assertThat(bingo.running(party).orElseThrow().cardCount()).as("a card counted once").isEqualTo(8);
        assertThat(bingo.card(game, "never-looked", false)).as("not made without make").isEmpty();

        Instant now = Instant.now().plusSeconds(1);
        ARTISTS.forEach(artist -> played(party, artist, "Hit", now));
        bingo.forgetCaches();
        List<String> codes = atOnce(voters.size() * 2, n -> bingo.card(game, voters.get(n % voters.size()), true).orElseThrow().code());
        assertThat(codes).doesNotContainNull();
        assertThat(codes.stream().distinct().count()).as("one code a card, though each looked twice at once").isEqualTo(voters.size());
        assertThat(bingo.wins(game.id())).hasSize(voters.size());
        bingo.forgetCaches();
        assertThat(bingo.codesOnTv(game)).hasSize(BingoService.TV_CODES);

        String code = codes.getFirst();
        assertThat(bingo.give(party, game.id(), code.toLowerCase())).isTrue();
        assertThat(bingo.give(party, game.id(), "ZZZ")).isFalse();
        assertThat(bingo.give("NOPE9", game.id(), code)).as("another party's").isFalse();
        bingo.forgetCaches();
        assertThat(bingo.codesOnTv(game)).doesNotContain(code);
    }

    @Test
    void aLateCard_isNoFullCardAtOnce() {
        String party = party();
        BingoService.Game game = started(party);
        jdbc.update("UPDATE party_bingo SET started_at = now() - interval '1 hour' WHERE id = ?", game.id());
        Instant early = Instant.now().minus(Duration.ofMinutes(50));
        ARTISTS.forEach(artist -> played(party, artist, "Hit", early));
        bingo.forgetCaches();
        BingoService.Game moved = bingo.running(party).orElseThrow();
        BingoService.Card card = bingo.card(moved, "late-guest", true).orElseThrow();
        assertThat(card.ticked()).as("the songs before the card was made are not its").isZero();
        assertThat(card.won()).isFalse();
    }

    @Test
    void theColumns_refuseAShortList_andAGameGoesWithTheParty_andThePurge() {
        String party = party();
        assertThatThrownBy(() -> jdbc.update("INSERT INTO party_bingo (party_code, artists) VALUES (?, ?)", party,
                new String[]{"A", "B"})).isInstanceOf(DataIntegrityViolationException.class);
        BingoService.Game game = started(party);
        bingo.card(game, "voter", true);
        jdbc.update("UPDATE party_bingo SET started_at = ? WHERE id = ?", Timestamp.from(Instant.now().minus(91, ChronoUnit.DAYS)), game.id());
        BingoService.Game fresh = started(party);
        assertThat(bingo.purgeBefore(Instant.now().minus(BingoService.KEPT_DAYS, ChronoUnit.DAYS))).isGreaterThanOrEqualTo(1);
        assertThat(bingo.game(party, game.id())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM party_bingo_card WHERE bingo_id = ?", Integer.class, game.id())).isZero();
        assertThat(bingo.game(party, fresh.id())).isPresent();
        assertThat(bingo.playedBetween(party, Instant.now().minus(Duration.ofHours(1)), Instant.now().plusSeconds(60))).hasSize(1);
        jdbc.update("DELETE FROM party_settings WHERE party_code = ?", party);
        assertThat(bingo.gamesOf(party)).isEmpty();
    }

    @Test
    void theLibrarysArtists_mostSongsFirst_singleArtistsOnly() {
        String party = party();
        jdbc.update("INSERT INTO dj_library (party_code, track_count, format, uploaded_at) VALUES (?, 4, 'REKORDBOX', now())", party);
        for (String[] track : new String[][]{{"wilki", "Wilki", "baska"}, {"wilki", "Wilki", "bohema"}, {"dzem", "Dżem", "wehikul"},
                {"kygo+selena gomez", "Kygo & Selena Gomez", "it aint me"}}) {
            jdbc.update("INSERT INTO dj_library_track (party_code, title_key, artists, artist_name) VALUES (?, ?, ?, ?)", party, track[2],
                    track[0], track[1]);
        }
        assertThat(bingo.libraryArtists(party)).containsExactly("Wilki", "Dżem");
        assertThat(bingo.libraryArtists(party())).isEmpty();
    }

    private interface Numbered<T> {
        T call(int n) throws Exception;
    }

    private static <T> List<T> atOnce(int threads, Numbered<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int n = i;
                Callable<T> callable = () -> {
                    start.await();
                    return task.call(n);
                };
                futures.add(pool.submit(callable));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
