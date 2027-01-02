package com.scan2play.service;

import com.scan2play.PostgresIntegrationTest;
import com.scan2play.entity.SongRequestEntity;
import com.scan2play.model.GuestTheme;
import com.scan2play.service.SongRequestCommandService.WishesAdded;
import com.scan2play.service.WishService.Wish;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** "Dodaj życzenia do kolejki" (V92) on a real PostgreSQL: the votes carried over once, two clicks at once, a guest asking meanwhile. */
class WishQueueIT extends PostgresIntegrationTest {

    private static final int ROUNDS = 20;

    @Autowired SongRequestCommandService commands;
    @Autowired WishService wishes;
    @Autowired EveningSummaryService summaries;
    @Autowired DjService dj;
    @Autowired SongRequestRetentionService retention;
    @Autowired JdbcTemplate jdbc;

    private String newParty() {
        String party = newPartyCode();
        jdbc.update("INSERT INTO party_settings (party_code, owner_id, active, global_vibe, request_limit, cooldown_minutes,"
                + " duplicate_check_window) VALUES (?, ?, true, 'ANY', 2, 3, 15)", party, "owner-" + party);
        return party;
    }

    private static SongRequestEntity asked(String party, String name) {
        return SongRequestEntity.builder().partyCode(party).songName(name).style("ANY").decision("accepted").requestedAt(Instant.now())
                .build();
    }

    private static Wish wish(String name, int count) {
        return new Wish(name, count, 0, true);
    }

    /** The party's rows as "name decision votes", in the order the queue is read. */
    private List<String> rows(String party) {
        return jdbc.queryForList("SELECT song_name || ' ' || decision || ' ' || votes FROM song_requests WHERE party_code = ?"
                + " ORDER BY requested_at, id", String.class, party);
    }

    @Test
    void theWishes_waitWithTheirVotes_inTheirOrder_andASecondClickChangesNothing() {
        String party = newParty();
        commands.saveOrVote(asked(party, "Akcent - Gwiazda"), Set.of());
        List<Wish> picked = List.of(wish("Ich Troje - Zawsze z Tobą", 12), wish("AKCENT – Gwiazda", 9), wish("Enej - Skrzydlate ręce", 4));

        assertThat(commands.addWishes(party, picked, Instant.now())).isEqualTo(new WishesAdded(2, 1, 0, 0));
        List<String> after = List.of("Akcent - Gwiazda accepted 9", "Ich Troje - Zawsze z Tobą accepted 12",
                "Enej - Skrzydlate ręce accepted 4");
        assertThat(rows(party)).isEqualTo(after);
        assertThat(jdbc.queryForMap("SELECT added_by_dj, from_wishes, checked, request_number FROM song_requests WHERE party_code = ?"
                + " AND song_name LIKE 'Enej%'", party)).containsEntry("added_by_dj", true).containsEntry("from_wishes", true)
                .containsEntry("checked", true).containsEntry("request_number", 3);
        assertThat(jdbc.queryForObject("SELECT from_wishes FROM song_requests WHERE party_code = ? AND song_name LIKE 'Akcent%'",
                Boolean.class, party)).as("a guest's request stays a guest's").isFalse();

        assertThat(commands.addWishes(party, picked, Instant.now())).isEqualTo(new WishesAdded(0, 0, 3, 0));
        assertThat(rows(party)).isEqualTo(after);
        // a guest asks for one tonight: a vote on it
        assertThat(commands.saveOrVote(asked(party, "Enej - Skrzydlate ręce"), Set.of()).request().getVotes()).isEqualTo(5);
        assertThat(commands.addWishes(party, picked, Instant.now())).as("never lowered").isEqualTo(new WishesAdded(0, 0, 3, 0));
    }

    @Test
    void aSongPlayedOrSkippedThisEvening_doesNotComeBack_andOneFromTheEveningBeforeDoes() {
        String party = newParty();
        Long played = commands.saveOrVote(asked(party, "Akcent - Gwiazda"), Set.of()).request().getId();
        Long skipped = commands.saveOrVote(asked(party, "Weekend - Ona tańczy dla mnie"), Set.of()).request().getId();
        Long before = commands.saveOrVote(asked(party, "Boys - Wolność"), Set.of()).request().getId();
        dj.markSongAsPlayed(played, party);
        dj.dismissSong(skipped, party);
        dj.markSongAsPlayed(before, party);
        jdbc.update("UPDATE song_requests SET requested_at = requested_at - interval '2 days', played_at = played_at - interval '2 days'"
                + " WHERE id = ?", before);

        assertThat(commands.addWishes(party, List.of(wish("Akcent - Gwiazda", 5), wish("Weekend - Ona tańczy dla mnie", 4),
                wish("Boys - Wolność", 3)), Instant.now())).isEqualTo(new WishesAdded(1, 0, 2, 0));
        assertThat(rows(party)).last().isEqualTo("Boys - Wolność accepted 3");
    }

    /** The evening begins at 6:00, and a song belongs to the one it played or was skipped in, not the one it was asked for in. */
    @Test
    void aSongAskedForBeforeSix_andPlayedAfter_isThisEveningsSong() {
        String party = newParty();
        Instant six = EveningSummaryService.startOf(EveningSummaryService.eveningOf(Instant.now()));
        Long late = commands.saveOrVote(asked(party, "Akcent - Gwiazda"), Set.of()).request().getId();
        Long early = commands.saveOrVote(asked(party, "Boys - Wolność"), Set.of()).request().getId();
        String played = "UPDATE song_requests SET decision = 'played', requested_at = ?, played_at = ? WHERE id = ?";
        jdbc.update(played, Timestamp.from(six.minusSeconds(60)), Timestamp.from(six.plusSeconds(600)), late);
        jdbc.update(played, Timestamp.from(six.minusSeconds(600)), Timestamp.from(six.minusSeconds(1)), early);

        WishQueue queue = commands.wishQueue(party, six.plusSeconds(3600));
        assertThat(queue.find("Akcent - Gwiazda").map(WishQueue.Song::place)).contains(WishQueue.Place.OVER);
        assertThat(queue.find("Boys - Wolność")).as("played in the evening before").isEmpty();
    }

    @Test
    void atMostFiftyAtOnce_theMostWishedFirst() {
        String party = newParty();
        List<Wish> many = IntStream.rangeClosed(1, 60).mapToObj(i -> wish("Artist " + i + " - Title " + i, 61 - i)).toList();
        assertThat(commands.addWishes(party, many, Instant.now()).added()).isEqualTo(SongRequestCommandService.WISHES_AT_ONCE);
        // the queue is read by the moment alone: the rows of one click are a microsecond apart
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT requested_at) FROM song_requests WHERE party_code = ?", Integer.class, party))
                .isEqualTo(SongRequestCommandService.WISHES_AT_ONCE);
        assertThat(rows(party).subList(0, 3)).containsExactly("Artist 1 - Title 1 accepted 60", "Artist 2 - Title 2 accepted 59",
                "Artist 3 - Title 3 accepted 58");
    }

    /** The queue reads so many songs at most: one past them would be on no list. What does not fit is counted, not dropped in silence. */
    @Test
    void aFullQueue_takesWhatFits_andSaysTheRest() {
        String party = newParty();
        jdbc.update("INSERT INTO song_requests (party_code, song_name, decision, requested_at) SELECT ?, 'Guest ' || i || ' - Song ' || i,"
                + " 'accepted', now() - interval '1 hour' FROM generate_series(1, ?) i", party, SongRequestCommandService.QUEUE_READ - 2);
        List<Wish> picked = List.of(wish("Wilki - Baśka", 9), wish("Guest 7 - Song 7", 8), wish("Kult - Arahja", 7),
                wish("Dżem - Whisky", 6), wish("Boys - Wolność", 5));

        assertThat(commands.addWishes(party, picked, Instant.now())).isEqualTo(new WishesAdded(2, 1, 0, 2));
        assertThat(rows(party)).hasSize(SongRequestCommandService.QUEUE_READ).endsWith("Wilki - Baśka accepted 9", "Kult - Arahja accepted 7");
    }

    /**
     * "Zagrane" takes no lock of the guests' requests: a song that waited when the wishes were read and has been played since must not
     * come back as a new row. A long evening behind it makes the reads slow enough to meet.
     */
    @Test
    void aSongPlayedWhileTheWishesAreAdded_doesNotComeBack() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                String party = newParty();
                jdbc.update("INSERT INTO song_requests (party_code, song_name, decision, requested_at, played_at) SELECT ?, 'Old ' || i"
                        + " || ' - Song ' || i, 'played', now(), now() FROM generate_series(1, 1500) i", party);
                jdbc.update("INSERT INTO song_requests (party_code, song_name, decision, requested_at) SELECT ?, 'Guest ' || i || ' - Song '"
                        + " || i, 'accepted', now() FROM generate_series(1, 50) i", party);
                List<Long> ids = jdbc.queryForList("SELECT id FROM song_requests WHERE party_code = ? AND decision = 'accepted' ORDER BY id",
                        Long.class, party);
                List<Wish> picked = IntStream.rangeClosed(1, 50).mapToObj(i -> wish("Guest " + i + " - Song " + i, 5)).toList();
                CountDownLatch start = new CountDownLatch(1);
                Future<?> adding = pool.submit(() -> {
                    start.await();
                    return commands.addWishes(party, picked, Instant.now());
                });
                Future<?> playing = pool.submit(() -> {
                    start.await();
                    ids.forEach(id -> dj.markSongAsPlayed(id, party));
                    return null;
                });
                start.countDown();
                adding.get(30, TimeUnit.SECONDS);
                playing.get(30, TimeUnit.SECONDS);
                assertThat(jdbc.queryForList("SELECT song_name FROM song_requests WHERE party_code = ? GROUP BY song_name HAVING count(*) > 1",
                        String.class, party)).as("round " + round).isEmpty();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * "Wyczyść kolejkę" and "Dodaj zaznaczone" at the same moment, both writing the songs that wait: one after the other, neither fails.
     * Without the party's lock in both they take those rows in two orders, and PostgreSQL ends one of them as a deadlock.
     */
    @Test
    void theQueueClearedWhileTheWishesAreAdded_failsNeither() throws Exception {
        whileTheWishesAreAdded("0 days", party -> dj.clearQueue(party));
    }

    /**
     * The same with the night's clearing (04:40, and after every start) of a party quiet for two days: it is over every party's
     * rows, under no party's lock, so it takes only the ones nobody is writing.
     */
    @Test
    void theNightsClearingWhileTheWishesAreAdded_failsNeither() throws Exception {
        whileTheWishesAreAdded("3 days", party -> retention.clearOldWaitingRequests());
    }

    /** {@value #ROUNDS} times: 300 songs waiting for {@code age}, the votes of 50 raised by "Dodaj zaznaczone", and {@code clearing} amid it. */
    private void whileTheWishesAreAdded(String age, Consumer<String> clearing) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                String party = newParty();
                jdbc.update("INSERT INTO song_requests (party_code, song_name, decision, requested_at) SELECT ?, 'Guest ' || i || ' - Song '"
                        + " || i, 'accepted', now() - ?::interval FROM generate_series(1, 300) i", party, age);
                // the votes of the last rows raised first, while the clearing goes from the first row on
                List<Wish> picked = IntStream.rangeClosed(1, 50).mapToObj(i -> wish("Guest " + (301 - i) + " - Song " + (301 - i), 5)).toList();
                CountDownLatch start = new CountDownLatch(1);
                int later = round % 10;
                Future<?> adding = pool.submit(() -> {
                    start.await();
                    return commands.addWishes(party, picked, Instant.now());
                });
                Future<?> cleared = pool.submit(() -> {
                    start.await();
                    Thread.sleep(3L * later);   // into the middle of the adding, wherever that is on this machine
                    clearing.accept(party);
                    return null;
                });
                start.countDown();
                adding.get(30, TimeUnit.SECONDS);
                cleared.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** The panel's queue is kept in memory between its polls: the wishes added, and the votes raised, are in the next one. */
    @Test
    void theWishesAdded_areInThePanelsQueueAtOnce() {
        String party = newParty();
        commands.saveOrVote(asked(party, "Akcent - Gwiazda"), Set.of());
        assertThat(dj.getDashboardQueue(party)).hasSize(1);

        commands.addWishes(party, List.of(wish("Akcent - Gwiazda", 9), wish("Kult - Arahja", 7)), Instant.now());
        assertThat(dj.getDashboardQueue(party)).extracting(song -> song.getSongName() + " " + song.getVotes())
                .containsExactly("Akcent - Gwiazda 9", "Kult - Arahja 7");

        commands.addWishes(party, List.of(wish("Akcent - Gwiazda", 12)), Instant.now());
        assertThat(dj.getDashboardQueue(party).getFirst().getVotes()).as("only votes raised, no song added").isEqualTo(12);
    }

    /** Tried in the afternoon, the queue cleared, added again for the party: the same guests' votes once, also with the history cleared. */
    @Test
    void wishesClearedWithTheQueue_andAddedAgain_countTheirVotesOnce() {
        String party = newParty();
        Instant now = Instant.now();
        List<Wish> picked = List.of(wish("Wilki - Baśka", 10), wish("Kult - Arahja", 7));
        commands.addWishes(party, picked, now);
        Long baska = jdbc.queryForObject("SELECT id FROM song_requests WHERE party_code = ? AND song_name LIKE 'Wilki%'", Long.class, party);
        commands.saveOrVote(asked(party, "Wilki - Baśka"), Set.of());   // a guest's vote of tonight: 11

        dj.clearQueue(party);
        assertThat(commands.addWishes(party, picked, now)).isEqualTo(new WishesAdded(2, 0, 0, 0));
        assertThat(rows(party)).as("the rows they were, tonight's vote with them")
                .containsExactly("Wilki - Baśka accepted 11", "Kult - Arahja accepted 7");
        assertThat(jdbc.queryForObject("SELECT id FROM song_requests WHERE party_code = ? AND cleared_at IS NULL AND song_name LIKE 'Wilki%'",
                Long.class, party)).isEqualTo(baska);
        assertThat(summaries.summarize(party, EveningSummaryService.eveningOf(now)).votes()).isEqualTo(18);

        dj.clearQueue(party);
        dj.clearHistory(party);
        assertThat(commands.addWishes(party, picked, now)).isEqualTo(new WishesAdded(2, 0, 0, 0));
        EveningSummaryService.Summary summary = summaries.summarize(party, EveningSummaryService.eveningOf(now));
        assertThat(List.of(summary.votes(), summary.fromWishes(), summary.cleared())).containsExactly(17, 2, 0);
    }

    /** A wedding on Friday, another on Saturday: what waited from the first is cleared at the second, and stays the first evening's. */
    @Test
    void theEveningBeforesWishes_clearedTonight_areNotTakenBack() {
        String party = newParty();
        Instant now = Instant.now();
        commands.addWishes(party, List.of(wish("Wilki - Baśka", 10)), now);
        jdbc.update("UPDATE song_requests SET requested_at = requested_at - interval '1 day' WHERE party_code = ?", party);
        dj.clearQueue(party);

        assertThat(commands.wishQueue(party, now).find("Wilki - Baśka")).as("a new song on the card").isEmpty();
        assertThat(commands.addWishes(party, List.of(wish("Wilki - Baśka", 4)), now)).isEqualTo(new WishesAdded(1, 0, 0, 0));
        assertThat(rows(party)).containsExactly("Wilki - Baśka rejected 10", "Wilki - Baśka accepted 4");
        LocalDate evening = EveningSummaryService.eveningOf(now);
        assertThat(summaries.summarize(party, evening).votes()).isEqualTo(4);
        assertThat(summaries.summarize(party, evening.minusDays(1)).votes()).isEqualTo(10);
    }

    /** What a guest asked for tonight is no wish: cleared with the queue, it stays cleared, and the wish is a row of its own. */
    @Test
    void aGuestsRequestClearedWithTheQueue_isNotTakenBackAsAWish() {
        String party = newParty();
        commands.saveOrVote(asked(party, "Wilki - Baśka"), Set.of());
        dj.clearQueue(party);

        assertThat(commands.addWishes(party, List.of(wish("Wilki - Baśka", 5)), Instant.now())).isEqualTo(new WishesAdded(1, 0, 0, 0));
        assertThat(rows(party)).containsExactly("Wilki - Baśka rejected 1", "Wilki - Baśka accepted 5");
    }

    /** Played, the history cleared, the same wish added once more: it did play, and its guests voted once. */
    @Test
    void aWishPlayed_andAddedAgainAfterTheHistoryIsCleared_countsItsVotesOnce() {
        String party = newParty();
        Instant now = Instant.now();
        List<Wish> picked = List.of(wish("Wilki - Baśka", 10));
        commands.addWishes(party, picked, now);
        commands.saveOrVote(asked(party, "Wilki - Baśka"), Set.of());   // a guest's vote of tonight: 11
        dj.markSongAsPlayed(jdbc.queryForObject("SELECT id FROM song_requests WHERE party_code = ?", Long.class, party), party);
        dj.clearHistory(party);

        assertThat(commands.addWishes(party, picked, now)).isEqualTo(new WishesAdded(1, 0, 0, 0));
        EveningSummaryService.Summary summary = summaries.summarize(party, EveningSummaryService.eveningOf(now));
        assertThat(List.of(summary.votes(), summary.played(), summary.waiting())).containsExactly(11, 1, 1);
    }

    /** Of what the summary keeps only this party's wishes of this evening change; the rest is another evening's, a guest's, another party's. */
    @Test
    void ofTheSummarysRows_onlyThisEveningsWishesOfTheParty_change() {
        String party = newParty();
        String other = newParty();
        Instant now = Instant.now();
        kept(party, "tonight's wish, cleared", now, "CLEARED", true);
        kept(party, "tonight's wish, played", now, "PLAYED", true);
        kept(party, "the evening before, cleared", now.minus(1, ChronoUnit.DAYS), "CLEARED", true);
        kept(party, "the evening before, played", now.minus(1, ChronoUnit.DAYS), "PLAYED", true);
        kept(party, "a guest's, cleared", now, "CLEARED", false);
        kept(party, "a guest's, played", now, "PLAYED", false);
        kept(other, "another party's", now, "CLEARED", true);

        commands.addWishes(party, List.of(wish("Wilki - Baśka", 5)), now);
        assertThat(jdbc.queryForList("SELECT status || ' ' || votes || ' ' || from_wishes || ' ' || (requested_at < now() - interval '20 hours')"
                + " FROM evening_song WHERE party_code IN (?, ?) ORDER BY 1", String.class, party, other)).containsExactly(
                "CLEARED 7 false false", "CLEARED 7 true false", "CLEARED 7 true true", "PLAYED 2 true false", "PLAYED 7 false false", "PLAYED 7 true true");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evening_song WHERE party_code = ?", Integer.class, other)).isEqualTo(1);
    }

    /** A row the summary keeps of a deleted request for "Wilki - Baśka" with 7 votes; {@code what} is for the reader only. */
    private void kept(String party, String what, Instant at, String status, boolean fromWishes) {
        jdbc.update("INSERT INTO evening_song (song_request_id, party_code, song_name, requested_at, played_at, status, votes, tips,"
                        + " dedications, added_by_dj, via_kiosk, from_wishes) VALUES (nextval('song_requests_id_seq'), ?, 'Wilki - Baśka',"
                        + " ?, ?, ?, 7, 0, 0, ?, false, ?)", party, Timestamp.from(at), "PLAYED".equals(status) ? Timestamp.from(at) : null,
                status, fromWishes, fromWishes);
    }

    /** Two windows of the DJ and guests, all at one moment: one row a song, no vote counted twice or lost. */
    @Test
    void twoClicksAndGuestsAtOnce_makeOneRowASong() throws Exception {
        int guests = 6;
        ExecutorService pool = Executors.newFixedThreadPool(guests + 2);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                String party = newParty();
                List<Wish> picked = List.of(wish("Wilki - Baśka", 10), wish("Kult - Arahja", 7));
                CountDownLatch start = new CountDownLatch(1);
                List<Callable<Object>> work = new ArrayList<>();
                work.add(() -> commands.addWishes(party, picked, Instant.now()));
                work.add(() -> commands.addWishes(party, picked, Instant.now()));
                for (int i = 0; i < guests; i++) {
                    work.add(() -> commands.saveOrVote(asked(party, "wilki baśka"), Set.of()));
                }
                List<Future<Object>> running = new ArrayList<>();
                for (Callable<Object> one : work) {
                    running.add(pool.submit(() -> {
                        start.await();
                        return one.call();
                    }));
                }
                start.countDown();
                for (Future<Object> one : running) {
                    one.get(30, TimeUnit.SECONDS);
                }
                assertThat(jdbc.queryForList("SELECT votes FROM song_requests WHERE party_code = ? AND song_name LIKE 'Kult%'",
                        Integer.class, party)).as("round " + round).containsExactly(7);
                // 10 wishes and up to 6 guests of tonight: the ones who asked before the click are within the raised 10
                assertThat(jdbc.queryForList("SELECT votes FROM song_requests WHERE party_code = ? AND lower(song_name) LIKE 'wilki%'",
                        Integer.class, party)).as("round " + round).singleElement().satisfies(v -> assertThat(v).isBetween(10, 10 + guests));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** Every vote of a wish is a guest's, the click is no half-hour of requests — also once the requests are deleted. */
    @Test
    void theSummaryCountsTheirVotes_notTheClick_andTheSameAfterTheHistoryIsCleared() {
        String party = newParty();
        Instant now = Instant.now();
        commands.addWishes(party, List.of(wish("Wilki - Baśka", 10), wish("Kult - Arahja", 7)), now);
        commands.addByTheDj(party, "Dżem - Whisky");
        jdbc.queryForList("SELECT id FROM song_requests WHERE party_code = ?", Long.class, party)
                .forEach(id -> dj.markSongAsPlayed(id, party));

        for (int i = 0; i < 2; i++) {
            EveningSummaryService.Summary summary = summaries.summarize(party, EveningSummaryService.eveningOf(now));
            assertThat(List.of(summary.votes(), summary.addedByDj(), summary.fromWishes(), summary.played())).containsExactly(17, 3, 2, 3);
            assertThat(summary.slots().stream().mapToLong(EveningSummaryService.TimeSlot::requests).sum()).isEqualTo(1);
            assertThat(summary.firstWanted().getSongName()).isEqualTo("Dżem - Whisky");
            assertThat(summaries.evenings(party).getFirst().votes()).isEqualTo(17);
            if (i == 0) {
                assertThat(dj.clearHistory(party)).isEqualTo(3);
            }
        }
    }

    /** The wishes' moment is the DJ's click: no request waited since it, and the evening did not begin with it. */
    @Test
    void theClickIsNoWait_norTheEveningsFirstOrLastRequest() {
        String party = newParty();
        Instant six = EveningSummaryService.startOf(EveningSummaryService.eveningOf(Instant.now()));
        commands.addWishes(party, List.of(wish("Wilki - Baśka", 10), wish("Kult - Arahja", 7)), six);
        commands.saveOrVote(asked(party, "Dżem - Whisky"), Set.of());
        String played = "UPDATE song_requests SET decision = 'played', requested_at = ?, played_at = ? WHERE party_code = ? AND song_name = ?";
        jdbc.update(played, at(six, 1), at(six, 9), party, "Wilki - Baśka");
        jdbc.update(played, at(six, 8), at(six, 9), party, "Kult - Arahja");
        jdbc.update(played, at(six, 4), Timestamp.from(six.plusSeconds(4 * 3600 + 600)), party, "Dżem - Whisky");

        EveningSummaryService.Summary summary = summaries.summarize(party, EveningSummaryService.eveningOf(six));
        assertThat(List.of(summary.averageWaitMinutes(), summary.longestWaitMinutes())).containsExactly(10L, 10L);
        EveningSummaryService.Evening evening = summaries.evenings(party).getFirst();
        assertThat(List.of(evening.first(), evening.last())).containsOnly(at(six, 4).toInstant());
    }

    private static Timestamp at(Instant from, int hours) {
        return Timestamp.from(from.plusSeconds(hours * 3600L));
    }

    /** The card counts the songs it can list: the named ones, the 500 most wished — the ones to check take none of their places. */
    @Test
    void theNamedWishes_areTheMostWished_andTheCardCountsAsMany() {
        String party = newParty();
        WishService.Event event = wishes.create(party, "Bal", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
        jdbc.update("UPDATE wish_event SET event_date = ? WHERE id = ?", Date.valueOf(EveningSummaryService.eveningOf(Instant.now())), event.id());
        jdbc.update("INSERT INTO guest_wish (event_id, wish_key, song_name, wishes, votes) SELECT ?, 'title' || i || '|artist' || i,"
                + " 'Artist ' || i || ' - Title ' || i, 1, 699 - i FROM generate_series(1, 600) i", event.id());
        jdbc.update("INSERT INTO guest_wish (event_id, wish_key, song_name, wishes) VALUES (?, '?cos', 'coś od zenka', 999)", event.id());

        List<Wish> named = wishes.namedWishes(event.id());
        assertThat(named).hasSize(WishService.LIST_MAX).startsWith(new Wish("Artist 1 - Title 1", 1, 698, true)).allMatch(Wish::named);
        assertThat(wishes.tonight(party, Instant.now())).containsExactly(new WishService.Tonight(event.id(), "Bal"));
    }

    @Test
    void tonight_isTheEventOfThisEvening_closedToo_withItsNamedSongs() {
        String party = newParty();
        Instant now = Instant.now();
        WishService.Event event = wishes.create(party, "Sylwester", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
        WishService.Event later = wishes.create(party, "Wesele", WishService.today().plusDays(5), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
        WishService.Event empty = wishes.create(party, "Pusta", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
        for (String song : List.of("Wilki - Baśka", "Kult - Arahja", "wilki – baśka", "coś od zenka")) {
            wishes.add(event.token(), song, com.scan2play.model.WishVisibility.DJ_ONLY, java.util.UUID.randomUUID().toString().replace("-", ""));
            wishes.add(later.token(), song, com.scan2play.model.WishVisibility.DJ_ONLY, java.util.UUID.randomUUID().toString().replace("-", ""));
        }
        wishes.add(empty.token(), "coś od zenka", com.scan2play.model.WishVisibility.DJ_ONLY, java.util.UUID.randomUUID().toString().replace("-", ""));
        wishes.close(party, event.id());
        // between midnight and 6:00 the evening is still the day before
        jdbc.update("UPDATE wish_event SET event_date = ? WHERE id IN (?, ?)", Date.valueOf(EveningSummaryService.eveningOf(now)),
                event.id(), empty.id());

        assertThat(wishes.tonight(party, now)).containsExactly(new WishService.Tonight(event.id(), "Sylwester"));
    }
}
