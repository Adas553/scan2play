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
 * once too, and guests winning at once get different codes — a card full at the end of the game too, for a quarter of an hour; the
 * cards are counted once each, up to the ceiling; a game ends by itself after 12 hours; the games go with the party and the purge.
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

        // a guest in a title is one of the song's artists: a request's "(feat. Daft Punk)", the set's "ft. Sanah"
        jdbc.update("INSERT INTO song_requests (party_code, song_name, decision, requested_at, played_at)"
                + " VALUES (?, 'The Weeknd - I Feel It Coming (feat. Daft Punk)', 'PLAY', ?, ?)", party, Timestamp.from(now), Timestamp.from(now));
        played(party, "Kortez", "Dobrze, że jesteś ft. Sanah", now);
        bingo.forgetCaches();
        plays = bingo.plays(game);
        assertThat(plays.get(ARTISTS.indexOf("Daft Punk")).source()).isEqualTo(BingoService.Source.REQUEST);
        assertThat(plays.get(ARTISTS.indexOf("Sanah")).source()).isEqualTo(BingoService.Source.SET);
        // the DJ's list says which song and that the artist was its guest: the DJ played no Daft Punk of their own
        assertThat(plays.get(ARTISTS.indexOf("Daft Punk"))).extracting(BingoService.Play::song, BingoService.Play::guest)
                .containsExactly("The Weeknd - I Feel It Coming (feat. Daft Punk)", true);
        assertThat(plays.get(ARTISTS.indexOf("Sanah"))).extracting(BingoService.Play::song, BingoService.Play::guest)
                .containsExactly("Kortez - Dobrze, że jesteś ft. Sanah", true);
        assertThat(plays.get(ARTISTS.indexOf("Dżem"))).extracting(BingoService.Play::song, BingoService.Play::guest)
                .containsExactly("Dżem - Wehikuł czasu", false);
        assertThat(plays.get(ARTISTS.indexOf("Wilki")).guest()).isFalse();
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
        assertThat(bingo.winCounts(party)).containsEntry(game.id(), voters.size());
        // a win stays on the TV a quarter of an hour
        String older = codes.get(1);
        jdbc.update("UPDATE party_bingo_card SET won_at = now() - interval '20 minutes' WHERE bingo_id = ? AND code = ?", game.id(), older);
        assertThat(bingo.codesOnTv(game)).doesNotContain(older).contains(codes.get(2));
    }

    @Test
    void aGameRunningTwelveHours_hasEnded_inTheSqlToo_andAnEndedGameIsShownAQuarterOfAnHour() {
        String party = party();
        BingoService.Game game = started(party);
        jdbc.update("UPDATE party_bingo SET started_at = now() - interval '12 hours 5 minutes' WHERE id = ?", game.id());
        bingo.forgetCaches();
        assertThat(bingo.running(party)).as("past its 12 hours").isEmpty();
        assertThat(bingo.shown(party)).as("ended 5 minutes ago, by itself").isPresent().get()
                .satisfies(shown -> assertThat(shown.running()).isFalse());
        jdbc.update("UPDATE party_bingo SET started_at = now() - interval '12 hours 20 minutes' WHERE id = ?", game.id());
        bingo.forgetCaches();
        assertThat(bingo.shown(party)).as("ended 20 minutes ago").isEmpty();
        // "Zacznij grę" ends it at its 12 hours, not now
        started(party);
        assertThat(bingo.game(party, game.id()).orElseThrow().endedAt()).isBefore(Instant.now().minus(Duration.ofMinutes(15)));

        BingoService.Game other = started(party);
        bingo.end(party, other.id());
        jdbc.update("UPDATE party_bingo SET ended_at = now() - interval '5 minutes' WHERE id = ?", other.id());
        bingo.forgetCaches();
        assertThat(bingo.shown(party)).map(BingoService.Game::id).contains(other.id());
        jdbc.update("UPDATE party_bingo SET ended_at = now() - interval '20 minutes' WHERE party_code = ?", party);
        bingo.forgetCaches();
        assertThat(bingo.shown(party)).isEmpty();
    }

    @Test
    void aCardFullAtTheEnd_stillWins_aQuarterOfAnHour_butNoSongAfterTheEndCounts() {
        String party = party();
        BingoService.Game game = started(party);
        assertThat(bingo.card(game, "slow-guest", true)).isPresent();
        assertThat(bingo.card(game, "late-song-guest", true)).isPresent();
        Instant now = Instant.now().plusSeconds(1);
        ARTISTS.forEach(artist -> played(party, artist, "Hit", now));
        jdbc.update("UPDATE party_bingo SET ended_at = ? WHERE id = ?", Timestamp.from(now.plusSeconds(1)), game.id());
        bingo.forgetCaches();
        BingoService.Game ended = bingo.game(party, game.id()).orElseThrow();
        assertThat(ended.running()).isFalse();
        BingoService.Card won = bingo.card(ended, "slow-guest", false).orElseThrow();
        assertThat(won.won()).as("full at the end, looked after it").isTrue();

        // a game whose songs came after its end: nothing ticked
        String second = party();
        BingoService.Game next = started(second);
        assertThat(bingo.card(next, "late-song-guest", true)).isPresent();
        Instant end = Instant.now();
        jdbc.update("UPDATE party_bingo SET ended_at = ? WHERE id = ?", Timestamp.from(end), next.id());
        ARTISTS.forEach(artist -> played(second, artist, "After", end.plusSeconds(30)));
        bingo.forgetCaches();
        BingoService.Card after = bingo.card(bingo.game(second, next.id()).orElseThrow(), "late-song-guest", false).orElseThrow();
        assertThat(after.ticked()).isZero();
        assertThat(after.won()).isFalse();

        // "Zakończ grę" while the room's fields were in memory: a song after the end is not counted from there either
        String ending = party();
        BingoService.Game live = started(ending);
        assertThat(bingo.card(live, "in-the-room", true)).isPresent();
        ARTISTS.forEach(artist -> played(ending, artist, "Next", Instant.now().plusSeconds(30)));   // read a minute ahead
        bingo.forgetCaches();
        assertThat(bingo.plays(live)).hasSize(ARTISTS.size());   // now in memory
        assertThat(bingo.end(ending, live.id())).isTrue();
        BingoService.Card atTheEnd = bingo.card(bingo.game(ending, live.id()).orElseThrow(), "in-the-room", false).orElseThrow();
        assertThat(atTheEnd.ticked()).as("the songs after the end").isZero();

        // a quarter of an hour after the end: no more winners
        String last = party();
        BingoService.Game third = started(last);
        assertThat(bingo.card(third, "too-late", true)).isPresent();
        Instant during = Instant.now().plusSeconds(1);
        ARTISTS.forEach(artist -> played(last, artist, "Third", during));
        jdbc.update("UPDATE party_bingo SET started_at = now() - interval '2 hours', ended_at = now() - interval '20 minutes' WHERE id = ?",
                third.id());
        jdbc.update("UPDATE party_bingo_card SET seen_at = now() - interval '2 hours' WHERE bingo_id = ?", third.id());
        jdbc.update("UPDATE deck_play SET started_at = now() - interval '30 minutes' WHERE party_code = ?", last);
        bingo.forgetCaches();
        BingoService.Card tooLate = bingo.card(bingo.game(last, third.id()).orElseThrow(), "too-late", false).orElseThrow();
        assertThat(tooLate.ticked()).isEqualTo(BingoService.CELLS);
        assertThat(tooLate.won()).as("full, but looked at past the quarter of an hour").isFalse();
    }

    @Test
    void aSwappedField_isKept_andCountsFromSwapGraceAfterTheSwap_andASwapIsRefused_whenItCannotBe() {
        String party = party();
        BingoService.Game drawnGame = started(party);
        BingoService.Card drawn = bingo.card(drawnGame, "swapper", true).orElseThrow();
        int out = drawn.fields().get(4).cell();
        int in = IntStream.range(0, ARTISTS.size()).filter(cell -> !drawn.holds(cell)).findFirst().orElseThrow();
        assertThat(bingo.swap(drawnGame, "swapper", 4, in)).isEqualTo(BingoService.Swapped.SWAPPED);
        // an hour of the game behind: started and the card made an hour ago, the swap ten minutes ago
        BingoService.Game game = movedBack(party, drawnGame, "swapper", 4, Duration.ofMinutes(10));

        BingoService.Card swapped = bingo.card(game, "swapper", false).orElseThrow();
        assertThat(swapped.fields().get(4).cell()).isEqualTo(in);
        assertThat(swapped.fields().get(4).swappedAt()).isNotNull();
        assertThat(swapped.holds(out)).isFalse();
        assertThat(swapped.swapsLeft()).isEqualTo(BingoService.MAX_SWAPS - 1);
        assertThat(swapped.fields()).extracting(BingoService.Field::cell).as("the other eight stay where they were")
                .containsExactlyElementsOf(IntStream.range(0, BingoService.CELLS)
                        .mapToObj(i -> i == 4 ? in : drawn.fields().get(i).cell()).toList());

        played(party, ARTISTS.get(in), "Before", Instant.now().minus(Duration.ofMinutes(12)));
        bingo.forgetCaches();
        assertThat(bingo.card(game, "swapper", false).orElseThrow().fields().get(4).ticked()).as("played before the swap").isFalse();
        played(party, ARTISTS.get(in), "At the swap", Instant.now().minus(Duration.ofMinutes(7)));
        bingo.forgetCaches();
        assertThat(bingo.card(game, "swapper", false).orElseThrow().fields().get(4).ticked()).as("within SWAP_GRACE of it").isFalse();
        played(party, ARTISTS.get(in), "After", Instant.now());
        bingo.forgetCaches();
        assertThat(bingo.card(game, "swapper", false).orElseThrow().fields().get(4).ticked()).as("past SWAP_GRACE").isTrue();

        assertThat(bingo.swap(game, "swapper", 0, in)).as("on the card already").isEqualTo(BingoService.Swapped.INVALID);
        assertThat(bingo.swap(game, "swapper", 9, out)).as("no such field").isEqualTo(BingoService.Swapped.INVALID);
        assertThat(bingo.swap(game, "swapper", 0, ARTISTS.size())).as("no such artist").isEqualTo(BingoService.Swapped.INVALID);
        assertThat(bingo.swap(game, "swapper", 4, out)).as("a ticked field").isEqualTo(BingoService.Swapped.TICKED);
        assertThat(bingo.swap(game, "nobody", 0, out)).isEqualTo(BingoService.Swapped.NO_CARD);
        assertThatThrownBy(() -> jdbc.update("UPDATE party_bingo_card SET cells = '{1,2}' WHERE bingo_id = ? AND voter = 'swapper'",
                game.id())).as("nine places or none").isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE party_bingo_card SET cells = '{1,NULL,2,3,4,5,6,7,8}' WHERE bingo_id = ?"
                + " AND voter = 'swapper'", game.id())).as("no empty place").isInstanceOf(DataIntegrityViolationException.class);

        // the whole list played now: the card wins, and is swapped no more
        ARTISTS.forEach(artist -> played(party, artist, "All", Instant.now().plusSeconds(2)));
        bingo.forgetCaches();
        assertThat(bingo.card(game, "swapper", false).orElseThrow().won()).isTrue();
        assertThat(bingo.swap(game, "swapper", 0, out)).isEqualTo(BingoService.Swapped.WON);

        bingo.end(party, game.id());
        bingo.forgetCaches();
        assertThat(bingo.swap(bingo.game(party, game.id()).orElseThrow(), "swapper", 0, out)).isEqualTo(BingoService.Swapped.NOT_RUNNING);
    }

    /**
     * The game and the card moved an hour back (as if made then), the swap of {@code position} {@code swapAgo} back: songs can be
     * put before and after it — the plays read stop a minute ahead. The game read again.
     */
    private BingoService.Game movedBack(String party, BingoService.Game game, String voter, int position, Duration swapAgo) {
        jdbc.update("UPDATE party_bingo SET started_at = started_at - interval '1 hour' WHERE id = ?", game.id());
        jdbc.update("UPDATE party_bingo_card SET seen_at = seen_at - interval '1 hour', cells_from[?] = now() - make_interval(secs => ?)"
                + " WHERE bingo_id = ? AND voter = ?", position + 1, swapAgo.toSeconds(), game.id(), voter);
        bingo.forgetCaches();
        return bingo.game(party, game.id()).orElseThrow();
    }

    @Test
    void theSongPlayingAtTheSwap_doesNotTickTheSwappedField_whenTheDjMarksItAfter() {
        String party = party();
        BingoService.Game game = started(party);
        BingoService.Card drawn = bingo.card(game, "listener", true).orElseThrow();
        int in = IntStream.range(0, ARTISTS.size()).filter(cell -> !drawn.holds(cell)).findFirst().orElseThrow();
        played(party, ARTISTS.get(in), "Playing now", Instant.now());   // the song starts; the room hears it
        assertThat(bingo.swap(game, "listener", 4, in)).isEqualTo(BingoService.Swapped.SWAPPED);   // the guest swaps it in
        assertThat(bingo.mark(party, game.id(), in, true)).isTrue();   // the DJ's "✔ Zagrane" during the song or after it
        bingo.forgetCaches();
        assertThat(bingo.card(game, "listener", false).orElseThrow().fields().get(4).ticked()).as("the song of the swap").isFalse();

        // the same mark, the swap six minutes before it: a song played past SWAP_GRACE counts
        jdbc.update("UPDATE party_bingo_card SET cells_from[5] = now() - interval '6 minutes' WHERE bingo_id = ? AND voter = 'listener'",
                game.id());
        bingo.forgetCaches();
        assertThat(bingo.card(game, "listener", false).orElseThrow().fields().get(4).ticked()).isTrue();
    }

    @Test
    void aSwap_afterTheGameEnded_isRefused_evenWithTheGameAsThePagesMemoryHadIt() {
        String party = party();
        BingoService.Game game = started(party);
        BingoService.Card drawn = bingo.card(game, "late", true).orElseThrow();
        int in = IntStream.range(0, ARTISTS.size()).filter(cell -> !drawn.holds(cell)).findFirst().orElseThrow();
        bingo.end(party, game.id());
        assertThat(game.running()).as("the game as read before the end").isTrue();
        assertThat(bingo.swap(game, "late", 0, in)).isEqualTo(BingoService.Swapped.NOT_RUNNING);
        assertThat(jdbc.queryForObject("SELECT swaps FROM party_bingo_card WHERE bingo_id = ? AND voter = 'late'", Integer.class,
                game.id())).isZero();
    }

    @Test
    void aCard_hasThreeSwaps_oneFieldSwappedTwiceSpendsTwo() {
        String party = party();
        BingoService.Game game = started(party);
        BingoService.Card drawn = bingo.card(game, "chooser", true).orElseThrow();
        assertThat(drawn.swapsLeft()).isEqualTo(BingoService.MAX_SWAPS);
        List<Integer> others = IntStream.range(0, ARTISTS.size()).filter(cell -> !drawn.holds(cell)).boxed().toList();
        assertThat(bingo.swap(game, "chooser", 0, others.get(0))).isEqualTo(BingoService.Swapped.SWAPPED);
        assertThat(bingo.swap(game, "chooser", 0, others.get(1))).as("the same field again").isEqualTo(BingoService.Swapped.SWAPPED);
        assertThat(bingo.card(game, "chooser", false).orElseThrow().swapsLeft()).isEqualTo(1);
        assertThat(bingo.swap(game, "chooser", 5, others.get(2))).isEqualTo(BingoService.Swapped.SWAPPED);
        assertThat(bingo.swap(game, "chooser", 6, others.get(3))).as("a fourth").isEqualTo(BingoService.Swapped.NONE_LEFT);
        BingoService.Card card = bingo.card(game, "chooser", false).orElseThrow();
        assertThat(card.swapsLeft()).isZero();
        assertThat(card.holds(others.get(3))).isFalse();
        assertThat(jdbc.queryForObject("SELECT swaps FROM party_bingo_card WHERE bingo_id = ? AND voter = 'chooser'", Integer.class,
                game.id())).isEqualTo(BingoService.MAX_SWAPS);
        // two at once never pass the limit
        BingoService.Card other = bingo.card(game, "racer", true).orElseThrow();
        List<Integer> free = IntStream.range(0, ARTISTS.size()).filter(cell -> !other.holds(cell)).boxed().toList();
        bingo.swap(game, "racer", 0, free.get(0));
        bingo.swap(game, "racer", 1, free.get(1));
        try {
            List<BingoService.Swapped> both = atOnce(2, n -> bingo.swap(game, "racer", 2 + n, free.get(2 + n)));
            assertThat(both).containsExactlyInAnyOrder(BingoService.Swapped.SWAPPED, BingoService.Swapped.NONE_LEFT);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void aTickedField_isNotSwapped_andACardFullBeforeTheGuestLooked_winsInsteadOfLosingAField() {
        String party = party();
        BingoService.Game game = started(party);
        BingoService.Card drawn = bingo.card(game, "unlucky", true).orElseThrow();
        // the guest's screen still says 0 of 9; meanwhile every field played
        drawn.fields().forEach(field -> played(party, ARTISTS.get(field.cell()), "Hit", Instant.now().plusSeconds(1)));
        int in = IntStream.range(0, ARTISTS.size()).filter(cell -> !drawn.holds(cell)).findFirst().orElseThrow();
        assertThat(bingo.swap(game, "unlucky", 0, in)).as("a field that has played, though the screen says not")
                .isEqualTo(BingoService.Swapped.TICKED);
        BingoService.Card card = bingo.card(game, "unlucky", false).orElseThrow();
        assertThat(card.won()).isTrue();
        assertThat(card.holds(drawn.fields().getFirst().cell())).isTrue();
        assertThat(card.swapsLeft()).isEqualTo(BingoService.MAX_SWAPS);
    }

    @Test
    void theWin_isWrittenOnlyForTheCardAsItWasFoundFull_notAfterAFieldSwappedAwayAndBack() {
        String party = party();
        BingoService.Game game = started(party);
        BingoService.Card drawn = bingo.card(game, "aba", true).orElseThrow();
        int in = IntStream.range(0, ARTISTS.size()).filter(cell -> !drawn.holds(cell)).findFirst().orElseThrow();
        assertThat(bingo.swap(game, "aba", 0, in)).isEqualTo(BingoService.Swapped.SWAPPED);
        jdbc.update("UPDATE party_bingo_card SET cells_from[1] = now() - interval '10 minutes' WHERE bingo_id = ? AND voter = 'aba'",
                game.id());
        bingo.forgetCaches();
        BingoService.Card kept = bingo.card(game, "aba", false).orElseThrow();   // this row stays in the memory
        // meanwhile (another request, its row put in the memory after the swap's forgetting): the field swapped away and back —
        // the same nine places, the field counting from now
        jdbc.update("UPDATE party_bingo_card SET cells_from[1] = now(), swaps = swaps + 2 WHERE bingo_id = ? AND voter = 'aba'", game.id());
        kept.fields().forEach(field -> played(party, ARTISTS.get(field.cell()), "Hit", Instant.now().plusSeconds(1)));
        int elsewhere = IntStream.range(0, ARTISTS.size()).filter(cell -> !kept.holds(cell)).findFirst().orElseThrow();
        bingo.mark(party, game.id(), elsewhere, true);   // the plays read again, the card's row still the one kept
        BingoService.Card card = bingo.card(game, "aba", false).orElseThrow();
        assertThat(card.won()).as("full only by the row kept, not by the card as it is").isFalse();
        assertThat(card.fields().getFirst().ticked()).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM party_bingo_card WHERE bingo_id = ? AND code IS NOT NULL", Integer.class,
                game.id())).isZero();
    }

    @Test
    void aGame_drawsNoCardPastItsCeiling() {
        String party = party();
        BingoService.Game game = started(party);
        jdbc.update("UPDATE party_bingo SET card_count = ? WHERE id = ?", BingoService.MAX_CARDS, game.id());
        assertThat(bingo.card(game, "one-too-many", true)).isEmpty();
        jdbc.update("UPDATE party_bingo SET card_count = ? WHERE id = ?", BingoService.MAX_CARDS - 1, game.id());
        assertThat(bingo.card(game, "the-last-one", true)).isPresent();
        assertThat(bingo.card(game, "one-too-many", true)).isEmpty();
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

    @Test
    void theLibrarysArtists_areNotTheTitlesOfUntaggedNamesReadTheOtherWayRound() {
        String party = party();
        jdbc.update("INSERT INTO dj_library (party_code, track_count, format, uploaded_at) VALUES (?, 3, 'M3U', now())", party);
        // "Elektryczne Gitary - Kiler", "… - Co ty tutaj robisz", "… - Dzieci wybiegły": each kept as it is and the other way round
        for (String[] track : new String[][]{{"kiler", "Kiler"}, {"co ty tutaj robisz", "Co ty tutaj robisz"}, {"dzieci wybiegly", "Dzieci wybiegły"}}) {
            track(party, track[0], "elektryczne gitary", "Elektryczne Gitary", track[1], false);
            for (int copy = 0; copy < 3; copy++) {   // as many as the real artist's — and more: the order alone would not leave them out
                track(party, "elektryczne gitary " + copy, track[0], track[1], "Elektryczne Gitary", true);
            }
        }
        // a file named the other way round, "Przyjaciel wie - Elektryczne Gitary": as it is its "artist" is the title, its twin the
        // band with more songs
        track(party, "elektryczne gitary", "przyjaciel wie", "Przyjaciel wie", "Elektryczne Gitary", false);
        track(party, "przyjaciel wie", "elektryczne gitary", "Elektryczne Gitary", "Przyjaciel wie", true);
        // two files of one song, the names written in other capitals: "Dżem - Whisky" and "whisky - dżem" — the twins by their keys
        track(party, "whisky", "dzem", "Dżem", "Whisky", false);
        track(party, "ostatnie widzenie", "dzem", "Dżem", "Ostatnie widzenie", false);
        track(party, "dzem", "whisky", "whisky", "dżem", false);
        // one song of an artist named both ways round, no more of either: nothing tells which is the artist — both stay; the swapped
        // rows (a title's "artist") are no songs of theirs
        track(party, "baska", "wilki", "Wilki", "Baśka", false);
        track(party, "wilki", "baska", "Baśka", "Wilki", false);
        track(party, "wilki 2", "baska", "Baśka", "Wilki 2", true);
        assertThat(bingo.libraryArtists(party)).containsExactly("Elektryczne Gitary", "Dżem", "Baśka", "Wilki");
    }

    private void track(String party, String titleKey, String artists, String artistName, String titleName, boolean swapped) {
        jdbc.update("INSERT INTO dj_library_track (party_code, title_key, artists, artist_name, title_name, swapped) VALUES (?, ?, ?, ?, ?, ?)",
                party, titleKey, artists, artistName, titleName, swapped);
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
