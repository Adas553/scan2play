package com.scan2play.service;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "Bingo muzyczne" (V88) without a database: the card drawn from the guest's token — the same at every look, nine different artists,
 * another for another guest —, the fields ticked from the plays since the card counts (a late card from its making), the lines, the
 * list as kept, the codes.
 */
class BingoServiceTest {

    private static final Instant START = Instant.parse("2026-11-29T20:00:00Z");

    private static BingoService.Game game(long id, int artists) {
        return new BingoService.Game(id, "PARTY", IntStream.range(0, artists).mapToObj(i -> "Artist " + i).toList(), START, null, 0);
    }

    @Test
    void theCard_isTheSameAtEveryLook_nineDifferentArtists_andAnotherForAnotherGuestOrGame() {
        BingoService.Game game = game(7, 25);
        int[] card = BingoService.cellsOf(game, "voter-a");
        assertThat(card).hasSize(BingoService.CELLS).isEqualTo(BingoService.cellsOf(game, "voter-a"));
        assertThat(Arrays.stream(card).boxed().collect(Collectors.toSet())).hasSize(BingoService.CELLS);
        assertThat(Arrays.stream(card).boxed().toList()).allMatch(cell -> cell >= 0 && cell < 25);
        assertThat(BingoService.cellsOf(game, "voter-b")).isNotEqualTo(card);
        assertThat(BingoService.cellsOf(game(8, 25), "voter-a")).isNotEqualTo(card);
        // over many guests every artist of the list turns up: the draw is not stuck on the list's start
        Set<Integer> seen = new HashSet<>();
        IntStream.range(0, 200).forEach(i -> Arrays.stream(BingoService.cellsOf(game, "v" + i)).forEach(seen::add));
        assertThat(seen).hasSize(25);
    }

    @Test
    void noCard_ofTheShortestList_hasAnArtistTwice_andEachArtistIsDrawnAsOften() {
        BingoService.Game game = game(9, BingoService.MIN_ARTISTS);
        int[] drawn = new int[BingoService.MIN_ARTISTS];
        for (int i = 0; i < 12_000; i++) {
            int[] card = BingoService.cellsOf(game, "guest-" + i);
            assertThat(Arrays.stream(card).distinct().count()).as("card of guest-%d", i).isEqualTo(BingoService.CELLS);
            Arrays.stream(card).forEach(cell -> drawn[cell]++);
        }
        // 12 000 cards × 9 fields over 12 artists: 9 000 each; a draw leaning to some places would be far off
        assertThat(Arrays.stream(drawn).boxed().toList()).allMatch(count -> count > 8_600 && count < 9_400);
    }

    @Test
    void aField_isTicked_byAPlaySinceTheStart_andALateCard_countsOnlyFromItsMaking() {
        BingoService.Game game = game(1, 12);
        int[] cells = {0, 1, 2, 3, 4, 5, 6, 7, 8};
        Map<Integer, BingoService.Play> plays = Map.of(
                0, new BingoService.Play(START.plusSeconds(60), BingoService.Source.SET),
                1, new BingoService.Play(START.plus(Duration.ofMinutes(40)), BingoService.Source.REQUEST),
                2, new BingoService.Play(START.plus(Duration.ofMinutes(50)), BingoService.Source.DJ),
                9, new BingoService.Play(START.plusSeconds(90), BingoService.Source.SET));
        BingoService.Card early = BingoService.cardOf(game, cells, START.plus(Duration.ofMinutes(10)), plays);
        assertThat(early.ticked()).as("made within the first quarter: counts from the start").isEqualTo(3);
        assertThat(early.lines()).as("0 · 1 · 2: the first row").isEqualTo(1);
        assertThat(early.fields()).extracting(BingoService.Field::ticked).containsExactly(true, true, true, false, false, false, false,
                false, false);
        assertThat(early.won()).isFalse();
        BingoService.Card late = BingoService.cardOf(game, cells, START.plus(Duration.ofMinutes(30)), plays);
        assertThat(late.ticked()).as("made after half an hour: the song of the first minute is not its").isEqualTo(2);
        assertThat(late.lines()).isZero();
    }

    /** Plays read while the game ran stay in memory a few seconds: one after "Zakończ grę" ticks nothing. */
    @Test
    void aPlayAfterTheGamesEnd_ticksNothing() {
        BingoService.Game base = game(1, 12);
        BingoService.Game ended = new BingoService.Game(1, "PARTY", base.artists(), START, START.plus(Duration.ofMinutes(30)), 0);
        int[] cells = {0, 1, 2, 3, 4, 5, 6, 7, 8};
        Map<Integer, BingoService.Play> plays = Map.of(
                0, new BingoService.Play(START.plusSeconds(60), BingoService.Source.SET),
                1, new BingoService.Play(START.plus(Duration.ofMinutes(31)), BingoService.Source.SET));
        assertThat(BingoService.cardOf(ended, cells, START, plays).fields()).extracting(BingoService.Field::ticked)
                .startsWith(true, false);
    }

    @Test
    void aSwappedField_countsOnlyTheSongsFromItsSwap_theOthersAsTheCardDoes() {
        BingoService.Game game = game(1, 12);
        int[] cells = {9, 1, 2, 3, 4, 5, 6, 7, 8};   // the first field swapped for the list's 10th artist
        Instant[] swapped = new Instant[9];
        swapped[0] = START.plus(Duration.ofMinutes(20));
        Map<Integer, BingoService.Play> before = Map.of(
                9, new BingoService.Play(START.plus(Duration.ofMinutes(5)), BingoService.Source.SET),
                1, new BingoService.Play(START.plus(Duration.ofMinutes(5)), BingoService.Source.SET));
        BingoService.Card card = BingoService.cardOf(game, cells, START, swapped, before);
        assertThat(card.fields()).extracting(BingoService.Field::ticked).startsWith(false, true);
        assertThat(card.fields().getFirst().swappedAt()).isEqualTo(swapped[0]);
        assertThat(card.fields().get(1).swappedAt()).isNull();
        assertThat(card.holds(9)).isTrue();
        assertThat(card.holds(0)).as("swapped out").isFalse();
        // the song the room hears at the swap, marked "Zagrane" by the DJ a few minutes later: within the margin, nothing
        Map<Integer, BingoService.Play> marked = Map.of(9, new BingoService.Play(START.plus(Duration.ofMinutes(24)), BingoService.Source.REQUEST));
        assertThat(BingoService.cardOf(game, cells, START, swapped, marked).fields().getFirst().ticked()).as("within SWAP_GRACE").isFalse();
        Map<Integer, BingoService.Play> after = Map.of(9, new BingoService.Play(START.plus(Duration.ofMinutes(25)), BingoService.Source.SET));
        BingoService.Card ticked = BingoService.cardOf(game, cells, START, swapped, after);
        assertThat(ticked.fields().getFirst().ticked()).as("from SWAP_GRACE after the swap").isTrue();
        assertThat(ticked.fields().getFirst().countsFrom()).isEqualTo(swapped[0].plus(BingoService.SWAP_GRACE));
        assertThat(ticked.fields().get(1).countsFrom()).isNull();
    }

    @Test
    void aFullCard_hasEveryLine() {
        BingoService.Game game = game(1, 12);
        int[] cells = {0, 1, 2, 3, 4, 5, 6, 7, 8};
        Map<Integer, BingoService.Play> all = IntStream.range(0, 9).boxed().collect(Collectors.toMap(i -> i,
                i -> new BingoService.Play(START.plusSeconds(i + 1), BingoService.Source.SET)));
        BingoService.Card full = BingoService.cardOf(game, cells, START, all);
        assertThat(full.ticked()).isEqualTo(9);
        assertThat(full.lines()).isEqualTo(8);
    }

    @Test
    void theList_isOneArtistALine_withoutRepeats_atMostSixty_andNeedsTwelve() {
        String twelve = IntStream.range(0, 12).mapToObj(i -> "Artist " + (char) ('A' + i)).collect(Collectors.joining("\n"));
        assertThat(BingoService.tidyArtists(twelve)).hasSize(12).startsWith("Artist A");
        assertThat(BingoService.tidyArtists(twelve + "\nthe artist a\n  \nArtist  B ;Dżem"))
                .as("a repeat by the queue's keys (\"The\", the case), an empty line; \";\" parts too").hasSize(13).endsWith("Dżem");
        assertThat(BingoService.tidyArtists(IntStream.range(0, 11).mapToObj(i -> "Artist " + (char) ('A' + i))
                .collect(Collectors.joining("\n")))).isNull();
        assertThat(BingoService.tidyArtists(IntStream.range(0, 80).mapToObj(i -> "Artist " + i).collect(Collectors.joining("\n"))))
                .hasSize(BingoService.MAX_ARTISTS);
        assertThat(BingoService.tidyArtists("x".repeat(100) + "\n" + twelve).getFirst()).hasSize(BingoService.ARTIST_MAX);
        assertThat(BingoService.tidyArtists("!!!\n" + twelve)).as("no letters to match by").hasSize(12);
        assertThat(BingoService.tidyArtists(null)).isNull();
    }

    @Test
    void anArtistOfTheList_isEveryArtistTyped_asTheQueueComparesThem() {
        assertThat(BingoService.artistKeys("Kygo & Selena Gomez")).hasSize(2);
        assertThat(BingoService.artistKeys("The Beatles")).isEqualTo(BingoService.artistKeys("beatles"));
        assertThat(BingoService.artistKeys("Dżem")).isEqualTo(BingoService.artistKeys("DZEM"));
    }

    @Test
    void aCode_isThreeCharactersNoOneMistakes_andNotOneTaken() {
        BingoService service = new BingoService(null, null);
        String code = service.freeCode(Set.of());
        assertThat(code).hasSize(3).matches("[" + BingoService.CODE_CHARS + "]{3}").doesNotContain("0", "O", "1", "I");
        Set<String> taken = new HashSet<>(List.of(code));
        assertThat(service.freeCode(taken)).isNotIn(taken);
    }

    @Test
    void theLengthOfAGame_followsTheSimulation() {
        assertThat(BingoService.songsToFullCard(20)).isEqualTo(14);
        assertThat(BingoService.songsToFullCard(30)).isEqualTo(21);
        assertThat(BingoService.songsToFullCard(40)).isEqualTo(28);
        assertThat(BingoService.songsToFullCard(12)).isEqualTo(9);
    }

    @Test
    void aGame_runningTooLong_hasEnded() {
        Instant now = START.plus(BingoService.RUNS_FOR).plusSeconds(60);
        assertThat(BingoService.endOf(START, null, now)).isEqualTo(START.plus(BingoService.RUNS_FOR));
        assertThat(BingoService.endOf(START, null, START.plusSeconds(60))).isNull();
    }
}
