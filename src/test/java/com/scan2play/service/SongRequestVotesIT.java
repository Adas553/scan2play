package com.scan2play.service;

import com.scan2play.PostgresIntegrationTest;
import com.scan2play.entity.SongRequestEntity;
import com.scan2play.repository.SongRequestRepository;
import com.scan2play.service.SongRequestCommandService.Outcome;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Votes on a real PostgreSQL ({@link SongRequestCommandService}): the same song asked for while it waits is one row with more votes
 * — also when many guests ask at the same moment, which only the advisory lock keeps from becoming several rows.
 */
class SongRequestVotesIT extends PostgresIntegrationTest {

    private static final int GUESTS = 16;
    private static final int ROUNDS = 20;
    private static final String LINK = "https://www.youtube.com/results?search_query=Wilki+-+Ba%C5%9Bka";

    @Autowired SongRequestCommandService commands;
    @Autowired JdbcTemplate jdbc;
    @Autowired SongRequestRepository requests;
    @Autowired DjService dj;
    @Autowired PlatformTransactionManager transactions;

    private static SongRequestEntity request(String party, String name, String decision, String trackUrl) {
        return SongRequestEntity.builder().partyCode(party).songName(name).style("ANY").decision(decision).trackUrl(trackUrl)
                .requestedAt(Instant.now()).build();
    }

    /** The party's played songs, as the AI's duplicate rule reads them (SongRequestRepository.findRecentlyPlayed: decision 'played'). */
    private List<String> played(String party) {
        return jdbc.queryForList("SELECT song_name FROM song_requests WHERE party_code = ? AND decision = 'played' ORDER BY id", String.class, party);
    }

    private List<Map<String, Object>> rows(String party) {
        return jdbc.queryForList("SELECT song_name, decision, votes FROM song_requests WHERE party_code = ? ORDER BY id", party);
    }

    /**
     * A busy night, more than 100 requests waiting (the DJ marks nothing played): a song asked for again is still a vote, not a
     * second row — the queue read for the match was the 100 oldest until 2026-10-08, and the 110th song came back as a new row. The
     * DJ's queue and the guests' list hold it too.
     */
    @Test
    void withMoreThanAHundredWaiting_aSongAskedForAgainIsStillAVote() {
        String party = newParty();
        for (int i = 1; i <= 120; i++) {
            SongRequestEntity song = request(party, "Song " + i, "accepted", LINK);
            song.setRequestedAt(Instant.now().minusSeconds(1000 - i));   // oldest first, "Song 110" the 110th
            requests.save(song);
        }

        SongRequestCommandService.Saved again = commands.saveOrVote(request(party, "song 110", "accepted", LINK), Set.of());

        assertThat(again.outcome()).isEqualTo(Outcome.VOTE);
        assertThat(again.request().getSongName()).isEqualTo("Song 110");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM song_requests WHERE party_code = ?", Integer.class, party)).isEqualTo(120);
        assertThat(dj.getDashboardQueue(party)).as("the DJ's queue: every one of them").hasSize(120);
    }

    @Test
    void manyGuestsAskingForTheSameSongAtOnce_makeOneRowWithAllTheirVotes() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(GUESTS);
        try {
            // a few rounds, each a new party: one round alone may happen to run in turns even without the lock
            for (int round = 0; round < ROUNDS; round++) {
                String party = newParty();
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Outcome>> asks = new ArrayList<>();
                for (int i = 0; i < GUESTS; i++) {
                    asks.add(pool.submit(() -> {
                        start.await();
                        return commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).outcome();
                    }));
                }
                start.countDown();
                List<Outcome> outcomes = new ArrayList<>();
                for (Future<Outcome> ask : asks) {
                    outcomes.add(ask.get(30, TimeUnit.SECONDS));
                }
                assertThat(rows(party)).as("round " + round).hasSize(1);
                assertThat(rows(party).getFirst()).containsEntry("votes", GUESTS);
                assertThat(outcomes).containsOnlyOnce(Outcome.NEW).filteredOn(o -> o == Outcome.VOTE).hasSize(GUESTS - 1);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void theSameSongByName_isAVote_evenRejectedThisTime_theGuestsOwn_andAPlayedOne_areNot() {
        String party = newParty();
        SongRequestEntity first = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request();

        // the same name written another way (case, accents, punctuation), and the same name without a link
        assertThat(commands.saveOrVote(request(party, "WILKI – Baśka!", "accepted", LINK), Set.of()).outcome())
                .isEqualTo(Outcome.VOTE);
        assertThat(commands.saveOrVote(request(party, "wilki baśka", "accepted", null), Set.of()).outcome()).isEqualTo(Outcome.VOTE);
        // the guest who asked first asks again: nothing changes
        SongRequestCommandService.Saved own = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of(first.getId()));
        assertThat(own.outcome()).isEqualTo(Outcome.ALREADY_YOURS);
        assertThat(own.request().getVotes()).isEqualTo(3);
        // the AI rejected it this time (it does not judge a song the same way every time): the party took the song already — a vote
        assertThat(commands.saveOrVote(request(party, "Wilki - Baśka", "rejected", null), Set.of()).outcome()).isEqualTo(Outcome.VOTE);
        // a rejected request for a song that does not wait is a row of its own (the history shows it)
        assertThat(commands.saveOrVote(request(party, "Kult - Arahja", "rejected", null), Set.of()).outcome()).isEqualTo(Outcome.NEW);
        // played: the next request for it is a new row
        jdbc.update("UPDATE song_requests SET decision = 'played' WHERE id = ?", first.getId());
        assertThat(commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).outcome()).isEqualTo(Outcome.NEW);

        assertThat(rows(party)).extracting(row -> row.get("decision") + " " + row.get("votes"))
                .containsExactly("played 4", "rejected 1", "accepted 1");
    }

    /**
     * "Dodaj piosenkę" (V44): the DJ's song waits as a guest's would — the party's next number, a guest's request for it a vote —,
     * marked; the DJ adding a song that waits is a vote on it, the row stays the guest's; a song the DJ skipped lately comes back
     * when the DJ adds it (guests still hear "not now").
     */
    @Test
    void aSongTheDjAdds_waitsWithANumber_takesVotes_andComesBackAfterASkip() {
        String party = newParty();
        SongRequestCommandService.Saved added = commands.addByTheDj(party, "  Wilki – Baśka ");
        assertThat(added.outcome()).isEqualTo(Outcome.NEW);
        assertThat(jdbc.queryForMap("SELECT song_name, decision, added_by_dj, request_number, guest_text, checked, track_url"
                + " FROM song_requests WHERE id = ?", added.request().getId()))
                .containsEntry("song_name", "Wilki - Baśka").containsEntry("decision", "accepted").containsEntry("added_by_dj", true)
                .containsEntry("request_number", 1).containsEntry("guest_text", null).containsEntry("checked", true)
                .containsEntry("track_url", LINK);
        assertThat(commands.saveOrVote(request(party, "wilki baśka", "accepted", LINK), Set.of()).outcome()).isEqualTo(Outcome.VOTE);

        SongRequestEntity guests = commands.saveOrVote(request(party, "Kult - Arahja", "accepted", null), Set.of()).request();
        assertThat(commands.addByTheDj(party, "Kult – Arahja").outcome()).isEqualTo(Outcome.VOTE);
        assertThat(jdbc.queryForMap("SELECT votes, added_by_dj FROM song_requests WHERE id = ?", guests.getId()))
                .containsEntry("votes", 2).containsEntry("added_by_dj", false);

        dj.dismissSong(guests.getId(), party);
        assertThat(commands.saveOrVote(request(party, "Kult - Arahja", "accepted", null), Set.of()).outcome())
                .as("a guest: the DJ skipped it lately").isEqualTo(Outcome.SKIPPED_BY_DJ);
        SongRequestCommandService.Saved back = commands.addByTheDj(party, "Kult - Arahja");
        assertThat(back.outcome()).as("the DJ: it comes back").isEqualTo(Outcome.NEW);
        assertThat(back.request().getRequestNumber()).isEqualTo(3);
        assertThat(rows(party)).extracting(row -> row.get("song_name") + " " + row.get("decision") + " " + row.get("votes"))
                .containsExactly("Wilki - Baśka accepted 2", "Kult - Arahja rejected 2", "Kult - Arahja accepted 1");
    }

    /** The DJ adds a song while guests ask for it: one row, every vote on it — the DJ's add takes the same lock. */
    @Test
    void theDjAddingASongWhileGuestsAskForIt_makesOneRow() throws Exception {
        int guests = 8;
        ExecutorService pool = Executors.newFixedThreadPool(guests + 1);
        try {
            for (int round = 0; round < ROUNDS; round++) {
                String party = newParty();
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Outcome>> asks = new ArrayList<>();
                asks.add(pool.submit(() -> {
                    start.await();
                    return commands.addByTheDj(party, "Wilki – Baśka").outcome();
                }));
                for (int i = 0; i < guests; i++) {
                    asks.add(pool.submit(() -> {
                        start.await();
                        return commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).outcome();
                    }));
                }
                start.countDown();
                for (Future<Outcome> ask : asks) {
                    ask.get(30, TimeUnit.SECONDS);
                }
                assertThat(rows(party)).as("round " + round).hasSize(1);
                assertThat(rows(party).getFirst()).containsEntry("votes", guests + 1);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** A party with a settings row, as every real one has: the count of its numbers is there (V28). */
    private String newParty() {
        String party = newPartyCode();
        jdbc.update("INSERT INTO party_settings (party_code, owner_id, active, global_vibe, request_limit, cooldown_minutes,"
                + " duplicate_check_window) VALUES (?, ?, true, 'ANY', 2, 3, 15)", party, "owner-" + party);
        return party;
    }

    /**
     * The songs' numbers (V28): many guests asking for different songs at once get different numbers, one after another — the
     * party's count is raised under the advisory lock; a vote keeps the song's number; a request the AI rejected gets none. After
     * "Wyczyść historię" the count goes back to the highest number left: past a song that still waits, to #1 with nothing left.
     */
    @Test
    void manyNewSongsAtOnce_getDifferentNumbers_aVoteKeepsTheSongsNumber_aRejectionGetsNone() throws Exception {
        String party = newParty();
        ExecutorService pool = Executors.newFixedThreadPool(GUESTS);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> asks = new ArrayList<>();
            for (int i = 0; i < GUESTS; i++) {
                String song = "Song " + i;
                asks.add(pool.submit(() -> {
                    start.await();
                    return commands.saveOrVote(request(party, song, "accepted", LINK), Set.of()).request().getRequestNumber();
                }));
            }
            start.countDown();
            List<Integer> numbers = new ArrayList<>();
            for (Future<Integer> ask : asks) {
                numbers.add(ask.get(30, TimeUnit.SECONDS));
            }
            assertThat(numbers).containsExactlyInAnyOrderElementsOf(java.util.stream.IntStream.rangeClosed(1, GUESTS).boxed().toList());
        } finally {
            pool.shutdownNow();
        }

        SongRequestCommandService.Saved vote = commands.saveOrVote(request(party, "song 3", "accepted", LINK), Set.of());
        assertThat(vote.outcome()).isEqualTo(Outcome.VOTE);
        assertThat(vote.request().getRequestNumber()).isEqualTo(
                jdbc.queryForObject("SELECT request_number FROM song_requests WHERE party_code = ? AND song_name = 'Song 3'",
                        Integer.class, party));
        assertThat(commands.saveOrVote(request(party, "Kult - Arahja", "rejected", null), Set.of()).request().getRequestNumber())
                .isNull();

        // the history cleared while "Song 5" still waits: the next number goes on past it, never one a song still has
        jdbc.update("UPDATE song_requests SET decision = 'played', played_at = now() WHERE party_code = ? AND song_name <> 'Song 5'",
                party);
        Integer waiting = jdbc.queryForObject("SELECT request_number FROM song_requests WHERE party_code = ? AND song_name = 'Song 5'",
                Integer.class, party);
        dj.clearHistory(party);
        assertThat(commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getRequestNumber())
                .isEqualTo(waiting + 1);
        // the queue emptied (played) and the history cleared: the numbers start again from #1
        jdbc.update("UPDATE song_requests SET decision = 'played', played_at = now() WHERE party_code = ?", party);
        dj.clearHistory(party);
        assertThat(jdbc.queryForObject("SELECT request_counter FROM party_settings WHERE party_code = ?", Integer.class, party))
                .isZero();
        assertThat(commands.saveOrVote(request(party, "Kult - Arahja", "accepted", LINK), Set.of()).request().getRequestNumber())
                .isEqualTo(1);
    }

    @Test
    void aVoteNeverWritesTheWholeRowBack() {
        String party = newParty();
        SongRequestEntity first = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request();

        SongRequestCommandService.Saved vote = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of());

        assertThat(vote.outcome()).isEqualTo(Outcome.VOTE);
        assertThat(vote.request().getId()).isEqualTo(first.getId());
        assertThat(vote.request().getVotes()).isEqualTo(2);
        assertThat(rows(party)).extracting(row -> row.get("decision") + " " + row.get("votes")).containsExactly("accepted 2");
    }

    /**
     * Option A: a song the DJ skipped ("Pomiń") within the last two hours is not saved again — another guest's request for it does
     * not put it back in the queue. Counted from the skip, not from the request: a song that waited three hours and was skipped now
     * stays out. A song only cleared with the whole queue, one skipped more than two hours ago, and one skipped at another party may
     * be asked for again.
     */
    @Test
    void aSongTheDjSkippedLately_isNotSavedAgain_aClearedOldOrOtherPartysOneIs() {
        String party = newParty();
        Long wilki = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getId();
        Long sanah = commands.saveOrVote(request(party, "sanah - Szampan", "accepted", LINK), Set.of()).request().getId();
        jdbc.update("UPDATE song_requests SET requested_at = now() - interval '3 hours' WHERE id = ?", wilki);
        dj.dismissSong(wilki, party);
        dj.dismissSong(sanah, party);
        jdbc.update("UPDATE song_requests SET skipped_at = now() - interval '3 hours' WHERE id = ?", sanah);   // skipped long ago
        commands.saveOrVote(request(party, "Kult - Arahja", "accepted", LINK), Set.of());
        dj.clearQueue(party);

        SongRequestCommandService.Saved again = commands.saveOrVote(request(party, "wilki baśka", "accepted", LINK), Set.of());
        assertThat(again.outcome()).isEqualTo(Outcome.SKIPPED_BY_DJ);
        assertThat(again.request().getId()).isEqualTo(wilki);
        assertThat(commands.saveOrVote(request(party, "Kult - Arahja", "accepted", LINK), Set.of()).outcome()).isEqualTo(Outcome.NEW);
        assertThat(commands.saveOrVote(request(party, "sanah - Szampan", "accepted", LINK), Set.of()).outcome()).isEqualTo(Outcome.NEW);
        assertThat(commands.saveOrVote(request(newParty(), "Wilki - Baśka", "accepted", LINK), Set.of()).outcome())
                .isEqualTo(Outcome.NEW);

        assertThat(rows(party)).extracting(row -> row.get("song_name") + " " + row.get("decision"))
                .containsExactly("Wilki - Baśka rejected", "sanah - Szampan rejected", "Kult - Arahja rejected",
                        "Kult - Arahja accepted", "sanah - Szampan accepted");
    }

    /**
     * "Cofnij" / "↩ Przywróć": a skipped request goes back to the queue, and the song is no longer kept out — the next guest's
     * request for it is a vote on it. Not another party's, and not when the same song waits already.
     */
    @Test
    void aSkippedRequestPutBack_waitsAgain_andTheNextRequestIsAVoteOnIt() {
        String party = newParty();
        Long wilki = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getId();
        dj.dismissSong(wilki, party);

        assertThat(dj.restoreSong(wilki, newPartyCode()).done()).as("another party's DJ").isFalse();
        assertThat(dj.restoreSong(wilki, party).done()).isTrue();
        assertThat(jdbc.queryForObject("SELECT decision || ' ' || (skipped_at IS NULL) FROM song_requests WHERE id = ?", String.class, wilki))
                .isEqualTo("accepted true");
        assertThat(commands.saveOrVote(request(party, "wilki baśka", "accepted", LINK), Set.of()).outcome()).isEqualTo(Outcome.VOTE);
        assertThat(dj.restoreSong(wilki, party).done()).as("waiting already: nothing to put back").isFalse();

        // the same song asked for again once the skip was forgotten, then the old skipped request: the song waits already
        Long sanah = commands.saveOrVote(request(party, "sanah - Szampan", "accepted", LINK), Set.of()).request().getId();
        dj.dismissSong(sanah, party);
        jdbc.update("UPDATE song_requests SET skipped_at = now() - interval '3 hours' WHERE id = ?", sanah);
        commands.saveOrVote(request(party, "sanah - Szampan", "accepted", LINK), Set.of());
        assertThat(dj.restoreSong(sanah, party).done()).isFalse();

        assertThat(rows(party)).extracting(row -> row.get("song_name") + " " + row.get("decision") + " " + row.get("votes"))
                .containsExactly("Wilki - Baśka accepted 2", "sanah - Szampan rejected 1", "sanah - Szampan accepted 1");
    }

    /**
     * A guest who asks three times for a song the AI rejects has one request, so "✓ Przyjmij" gives it one vote; another guest's is a
     * row of its own, and so is one the DJ has skipped or cleared since.
     */
    @Test
    void aGuestRejectedThreeTimes_hasOneRequest_andOneVoteOnceTheDjTakesIt() {
        String party = newParty();
        SongRequestEntity refused = request(party, "Łobuzy & Akcent - Mandacik", "rejected", null);
        refused.setChecked(true);
        Long first = commands.saveOrVote(refused, Set.of()).request().getId();
        for (int i = 0; i < 2; i++) {
            SongRequestCommandService.Saved again = commands.saveOrVote(request(party, "Akcent - Mandacik", "rejected", null), Set.of(first),
                    new SongRequestCommandService.Dedication("Dla Kasi", true));
            assertThat(again.outcome()).isEqualTo(Outcome.REJECTED_AGAIN);
            assertThat(again.request().getId()).isEqualTo(first);
            assertThat(again.dedicationAdded()).isTrue();
        }
        assertThat(commands.saveOrVote(request(party, "Wilki - Baśka", "rejected", null), Set.of(first)).outcome()).as("another song")
                .isEqualTo(Outcome.NEW);
        Long another = commands.saveOrVote(request(party, "Łobuzy - Mandacik", "rejected", null), Set.of()).request().getId();
        assertThat(another).as("another guest").isNotEqualTo(first);

        dj.restoreSong(first, party);
        dj.restoreSong(another, party);

        assertThat(jdbc.queryForMap("SELECT votes, dedications FROM song_requests WHERE id = ?", first).values()).containsExactly(2, 2);
        dj.clearQueue(party);
        assertThat(commands.saveOrVote(request(party, "Łobuzy - Mandacik", "rejected", null), Set.of(first)).outcome())
                .as("cleared from the queue: the DJ has dealt with that one").isEqualTo(Outcome.NEW);
    }

    /**
     * "✓ Przyjmij" in the history: a request the AI rejected waits in the queue, with the party's next number — and the next guest's
     * request for it, rejected by the AI again, is a vote on it and hears no refusal.
     */
    @Test
    void aRequestTheAiRejected_takenByTheDj_waitsWithANumber_andTheNextRequestIsAVoteOnIt() {
        String party = newParty();
        commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of());
        SongRequestEntity refused = request(party, "Łobuzy & Akcent - Mandacik", "rejected", null);
        refused.setDjComment("Nie dziś");
        refused.setRejectReason(com.scan2play.model.RejectReason.OFF_VIBE);
        Long mandacik = commands.saveOrVote(refused, Set.of()).request().getId();
        Long again = commands.saveOrVote(request(party, "Akcent - Mandacik", "rejected", null), Set.of()).request().getId();

        assertThat(dj.restoreSong(mandacik, newPartyCode()).done()).as("another party's DJ").isFalse();
        assertThat(dj.restoreSong(mandacik, party).done()).isTrue();
        assertThat(dj.restoreSong(again, party).done()).as("the same song, by one of its artists: it waits now").isFalse();

        assertThat(jdbc.queryForMap("SELECT decision, request_number, reject_reason, dj_comment, track_url IS NOT NULL AS link"
                + " FROM song_requests WHERE id = ?", mandacik).values()).containsExactly("accepted", 2, null, null, true);
        SongRequestCommandService.Saved vote = commands.saveOrVote(request(party, "Łobuzy - Mandacik", "rejected", null), Set.of());
        assertThat(vote.outcome()).isEqualTo(Outcome.VOTE);
        assertThat(vote.request().getId()).isEqualTo(mandacik);
        assertThat(commands.saveOrVote(request(party, "Kult - Arahja", "accepted", LINK), Set.of()).request().getRequestNumber())
                .as("the number is taken").isEqualTo(3);
    }

    /**
     * A duet by one of its artists and by both is one song: one row with everyone's votes, also when the guests ask at the same moment,
     * and skipped once it stays out under either name. The same title of another artist is a song of its own.
     */
    @Test
    void aDuetAskedForByEitherName_isOneRow_andStaysSkippedUnderBoth() throws Exception {
        String party = newParty();
        String[] names = {"Vito Bambino - Zabiorę Cię Tam", "Fukaj & Vito Bambino - Zabiorę Cię Tam"};
        ExecutorService pool = Executors.newFixedThreadPool(GUESTS);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Outcome>> asks = new ArrayList<>();
            for (int i = 0; i < GUESTS; i++) {
                String name = names[i % 2];
                asks.add(pool.submit(() -> {
                    start.await();
                    return commands.saveOrVote(request(party, name, "accepted", LINK), Set.of()).outcome();
                }));
            }
            start.countDown();
            for (Future<Outcome> ask : asks) {
                ask.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(rows(party)).singleElement().satisfies(row -> assertThat(row.get("votes")).isEqualTo(GUESTS));
        assertThat(commands.saveOrVote(request(party, "Kwiat Jabłoni - Zabiorę Cię Tam", "accepted", LINK), Set.of()).outcome())
                .as("another artist's song of that title").isEqualTo(Outcome.NEW);

        dj.dismissSong(jdbc.queryForObject("SELECT min(id) FROM song_requests WHERE party_code = ?", Long.class, party), party);
        for (String name : names) {
            assertThat(commands.saveOrVote(request(party, name, "accepted", LINK), Set.of()).outcome()).as(name).isEqualTo(Outcome.SKIPPED_BY_DJ);
        }
    }

    /** A remix is a vote on the song that waits, and the DJ reads which version the later guest asked for: once each, at most three. */
    @Test
    void anotherVersion_isAVote_andTheRowNamesIt() {
        String party = newParty();
        Long song = commands.saveOrVote(request(party, "Skaner - Lato w Kołobrzegu", "accepted", LINK), Set.of()).request().getId();
        for (String same : List.of("skaner – lato w kolobrzegu", "skaner lato w kołobrzegu", "Skaner & DJ X - Lato w Kołobrzegu",
                "Skaner - Lato w Kołobrzegu (feat. Ktoś)", "Skaner - Lato w Kołobrzegu (Extended Mix)", "Skaner - Lato w Kołobrzegu (Nad Morzem)")) {
            assertThat(commands.saveOrVote(request(party, same, "accepted", LINK), Set.of()).outcome()).as(same).isEqualTo(Outcome.VOTE);
        }
        assertThat(versionsOf(song)).as("the same version by another name").isNull();

        for (String version : List.of("Skaner - Lato w Kołobrzegu (Remix)", "SKANER - Lato w Kołobrzegu - remix", "Skaner - Lato w Kołobrzegu (Live)",
                "Skaner - Lato w Kołobrzegu (Karaoke)", "Skaner - Lato w Kołobrzegu (DJ X Edit)")) {
            assertThat(commands.saveOrVote(request(party, version, "accepted", LINK), Set.of()).outcome()).as(version).isEqualTo(Outcome.VOTE);
        }
        assertThat(versionsOf(song)).isEqualTo("Skaner - Lato w Kołobrzegu (Remix)\nSkaner - Lato w Kołobrzegu (Live)\nSkaner - Lato w Kołobrzegu (Karaoke)");

        Long remix = commands.saveOrVote(request(party, "Modjo - Lady (Remix)", "accepted", LINK), Set.of()).request().getId();
        commands.saveOrVote(request(party, "Modjo - Lady", "accepted", LINK), Set.of());
        assertThat(versionsOf(remix)).as("the original, where the remix waits").isEqualTo("Modjo - Lady");
    }

    /** Another version of the guest's own waiting song is no second vote, but the DJ reads it, in every window of the panel. */
    @Test
    void anotherVersionOfTheGuestsOwnSong_isNoVote_andTheRowNamesIt() {
        String party = newParty();
        Long song = commands.saveOrVote(request(party, "Kult - Arahja", "accepted", LINK), Set.of()).request().getId();
        String shown = dj.getQueueFingerprint(party);
        assertThat(dj.getDashboardQueue(party)).extracting(SongRequestEntity::getOtherVersions).containsOnlyNulls();   // in the cache now

        assertThat(commands.saveOrVote(request(party, "Kult - Arahja", "accepted", LINK), Set.of(song)).outcome()).isEqualTo(Outcome.ALREADY_YOURS);
        assertThat(dj.getQueueFingerprint(party)).as("nothing new").isEqualTo(shown);
        assertThat(commands.saveOrVote(request(party, "Kult - Arahja (Live)", "accepted", LINK), Set.of(song)).outcome()).isEqualTo(Outcome.ALREADY_YOURS);

        assertThat(versionsOf(song)).isEqualTo("Kult - Arahja (Live)");
        assertThat(jdbc.queryForObject("SELECT votes FROM song_requests WHERE id = ?", Integer.class, song)).isEqualTo(1);
        assertThat(dj.getQueueFingerprint(party)).isNotEqualTo(shown);
        assertThat(dj.getDashboardQueue(party)).as("read again, not from the cache").extracting(SongRequestEntity::getOtherVersions)
                .containsExactly("Kult - Arahja (Live)");
    }

    /** The AI may give a name longer than the column: the request goes through, cut. */
    @Test
    void aVersionWithAVeryLongName_isCut() {
        String party = newParty();
        Long song = commands.saveOrVote(request(party, "Kult - Arahja", "accepted", LINK), Set.of()).request().getId();
        for (String dj : List.of("A", "B", "C")) {
            assertThat(commands.saveOrVote(request(party, "Kult - Arahja (" + dj + " Remix " + "x".repeat(400) + ")", "accepted", LINK), Set.of()).outcome())
                    .isEqualTo(Outcome.VOTE);
        }
        assertThat(versionsOf(song).lines()).hasSize(3).allSatisfy(name -> assertThat(name).hasSize(255));
    }

    private String versionsOf(Long id) {
        return jdbc.queryForObject("SELECT other_versions FROM song_requests WHERE id = ?", String.class, id);
    }

    /**
     * A request the AI did not check (V39) has a guest's own words for a name: only a request of the same name is a vote on it and lets the
     * other guests see it. By the title alone ("Akcent - Gwiazda (…)") the AI's yes to a song would put words it never read on
     * every phone and the TV, and the DJ's "Pomiń" of them would keep the song itself out.
     */
    @Test
    void aRequestTheAiDidNotCheck_isJoinedOnlyByItsOwnName() {
        String party = newParty();
        SongRequestEntity ownWords = request(party, "Akcent - Gwiazda (pozdro dla Oli)", "accepted", LINK);
        ownWords.setChecked(false);
        Long unchecked = commands.saveOrVote(ownWords, Set.of()).request().getId();

        SongRequestCommandService.Saved song = commands.saveOrVote(request(party, "Akcent - Gwiazda", "accepted", LINK), Set.of());
        assertThat(song.outcome()).as("the song itself, the AI's own name").isEqualTo(Outcome.NEW);
        assertThat(song.request().getSongName()).isEqualTo("Akcent - Gwiazda");
        assertThat(jdbc.queryForObject("SELECT checked FROM song_requests WHERE id = ?", Boolean.class, unchecked)).isFalse();

        // the unchecked one the other way round: a vote on the song the AI named, under the AI's name
        SongRequestEntity another = request(party, "Akcent - Gwiazda (hej)", "accepted", LINK);
        another.setChecked(false);
        SongRequestCommandService.Saved vote = commands.saveOrVote(another, Set.of());
        assertThat(vote.outcome()).isEqualTo(Outcome.VOTE);
        assertThat(vote.request().getSongName()).isEqualTo("Akcent - Gwiazda");

        dj.dismissSong(unchecked, party);
        dj.markSongAsPlayed(song.request().getId(), party);
        assertThat(commands.saveOrVote(request(party, "Akcent - Gwiazda", "accepted", LINK), Set.of()).outcome())
                .as("the DJ skipped somebody's words, not the song").isEqualTo(Outcome.NEW);

        SongRequestEntity kult = request(party, "Kult - Arahja", "accepted", LINK);
        kult.setChecked(false);
        commands.saveOrVote(kult, Set.of());
        SongRequestCommandService.Saved same = commands.saveOrVote(request(party, "KULT - Arahja", "accepted", LINK), Set.of());
        assertThat(same.outcome()).isEqualTo(Outcome.VOTE);
        assertThat(same.request().isChecked()).as("the same name, let through by the AI").isTrue();
        assertThat(same.request().getSongName()).isEqualTo("KULT - Arahja");
        assertThat(jdbc.queryForObject("SELECT song_name FROM song_requests WHERE id = ?", String.class, same.request().getId()))
                .as("as the AI writes it, like every checked song").isEqualTo("KULT - Arahja");
    }

    /**
     * "Zagrane" by mistake (the owner, 2026-10-10), "Cofnij" / "↩ Przywróć" at any time: the request waits again, is no longer among
     * the played songs the AI's duplicate rule reads, and the next guest's request for it is a vote on it. Not when the same song was
     * asked for again meanwhile and waits; never a song cleared with the queue.
     */
    @Test
    void aPlayedRequestPutBack_waitsAgain_isNoLongerPlayed_andTheNextRequestIsAVoteOnIt() {
        String party = newParty();
        Long wilki = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getId();
        dj.markSongAsPlayed(wilki, party);
        jdbc.update("UPDATE song_requests SET played_at = now() - interval '5 hours' WHERE id = ?", wilki);   // no limit in time
        assertThat(played(party)).containsExactly("Wilki - Baśka");

        assertThat(dj.restoreSong(wilki, newPartyCode()).done()).as("another party's DJ").isFalse();
        assertThat(dj.restoreSong(wilki, party).done()).isTrue();
        assertThat(jdbc.queryForObject("SELECT decision || ' ' || (played_at IS NULL) FROM song_requests WHERE id = ?", String.class, wilki))
                .isEqualTo("accepted true");
        assertThat(played(party)).as("the AI no longer reads it as played").isEmpty();
        assertThat(commands.saveOrVote(request(party, "wilki baśka", "accepted", LINK), Set.of()).outcome()).isEqualTo(Outcome.VOTE);

        // played, then asked for again (a new request waits): the old one stays played
        Long sanah = commands.saveOrVote(request(party, "sanah - Szampan", "accepted", LINK), Set.of()).request().getId();
        dj.markSongAsPlayed(sanah, party);
        commands.saveOrVote(request(party, "sanah - Szampan", "accepted", LINK), Set.of());
        assertThat(dj.restoreSong(sanah, party).done()).as("the same song waits already").isFalse();

        Long kult = commands.saveOrVote(request(party, "Kult - Arahja", "accepted", LINK), Set.of()).request().getId();
        dj.clearQueue(party);
        assertThat(dj.restoreSong(kult, party).done()).as("cleared with the queue: not a mistake to put right").isFalse();

        assertThat(rows(party)).extracting(row -> row.get("song_name") + " " + row.get("decision") + " " + row.get("votes"))
                .containsExactly("Wilki - Baśka rejected 2", "sanah - Szampan played 1", "sanah - Szampan rejected 1",
                        "Kult - Arahja rejected 1");
    }

    /**
     * "Zagrane" from a window with an old list (review 2026-10-14 W5): only a waiting request becomes played — one the DJ skipped
     * meanwhile stays skipped (its two hours out of the queue kept), one cleared with the queue or rejected by the AI stays
     * rejected, another party's is not touched. A second "Zagrane" keeps the first moment it played.
     */
    @Test
    void zagrane_playsOnlyAWaitingRequest() {
        String party = newParty();
        Long skipped = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getId();
        Long cleared = commands.saveOrVote(request(party, "sanah - Szampan", "accepted", LINK), Set.of()).request().getId();
        dj.dismissSong(skipped, party);
        dj.clearQueue(party);
        Long byTheAi = commands.saveOrVote(request(party, "Kult - Arahja", "rejected", null), Set.of()).request().getId();
        Long waiting = commands.saveOrVote(request(party, "Dawid Podsiadło - Małomiasteczkowy", "accepted", LINK), Set.of())
                .request().getId();

        dj.markSongAsPlayed(skipped, party);
        dj.markSongAsPlayed(cleared, party);
        dj.markSongAsPlayed(byTheAi, party);
        dj.markSongAsPlayed(waiting, newPartyCode());
        assertThat(rows(party)).extracting(row -> row.get("song_name") + " " + row.get("decision"))
                .containsExactly("Wilki - Baśka rejected", "sanah - Szampan rejected", "Kult - Arahja rejected",
                        "Dawid Podsiadło - Małomiasteczkowy accepted");
        assertThat(jdbc.queryForObject("SELECT skipped_at IS NOT NULL FROM song_requests WHERE id = ?", Boolean.class, skipped))
                .as("the skip is remembered").isTrue();

        dj.markSongAsPlayed(waiting, party);
        jdbc.update("UPDATE song_requests SET played_at = now() - interval '5 minutes' WHERE id = ?", waiting);
        Instant first = jdbc.queryForObject("SELECT played_at FROM song_requests WHERE id = ?", java.sql.Timestamp.class, waiting)
                .toInstant();
        dj.markSongAsPlayed(waiting, party);
        assertThat(played(party)).containsExactly("Dawid Podsiadło - Małomiasteczkowy");
        assertThat(jdbc.queryForObject("SELECT played_at FROM song_requests WHERE id = ?", java.sql.Timestamp.class, waiting)
                .toInstant()).as("a second confirmation keeps the first moment").isEqualTo(first);
    }

    /**
     * The DJ skips a song (DjService.dismissSong: read the row, change it, save it — "Zagrane" did the same until review 2026-10-14
     * W5) while a guest's vote on it commits in between: the DJ's save writes only what it changed, so the vote stays — it once
     * wrote the whole row back, votes as read before the vote.
     */
    @Test
    void aVoteThatCommitsWhileTheDjSkipsTheSong_isKept() throws Exception {
        String party = newParty();
        Long id = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getId();
        ExecutorService guest = Executors.newSingleThreadExecutor();
        try {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                SongRequestEntity song = requests.findById(id).orElseThrow();   // the DJ's read: votes 1
                try {
                    Outcome vote = guest.submit(() ->
                            commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).outcome())
                            .get(30, TimeUnit.SECONDS);
                    assertThat(vote).isEqualTo(Outcome.VOTE);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                song.setDecision(DjService.DECISION_REJECTED);
                song.setSkippedAt(Instant.now());
                requests.save(song);
            });
        } finally {
            guest.shutdownNow();
        }

        assertThat(rows(party)).extracting(row -> row.get("decision") + " " + row.get("votes")).containsExactly("rejected 2");
    }

    /**
     * "Zagrane" in one window and "Pomiń" in another at the same moment, "Zagrane" first: the song stays played — not "rejected"
     * with the moment it played and a skip (which would also keep it out of the queue for two hours). Seen red while "Pomiń" read the
     * row, changed it and saved it: its write came after "Zagrane" had committed and turned the played song into a skipped one.
     * The test holds the row while both queue up behind it, "Zagrane" first.
     */
    @Test
    void pominRightAfterZagrane_leavesTheSongPlayed() throws Exception {
        String party = newParty();
        Long id = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getId();
        ExecutorService windows = Executors.newFixedThreadPool(2);
        List<Future<?>> clicks = new ArrayList<>();
        try {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                jdbc.queryForObject("SELECT id FROM song_requests WHERE id = ? FOR UPDATE", Long.class, id);
                clicks.add(windows.submit(() -> dj.markSongAsPlayed(id, party)));
                awaitLockWaiters(jdbc, 1);
                clicks.add(windows.submit(() -> dj.dismissSong(id, party)));
                awaitLockWaiters(jdbc, 2);
            });
            for (Future<?> click : clicks) {
                click.get(30, TimeUnit.SECONDS);
            }
        } finally {
            windows.shutdownNow();
        }

        assertThat(jdbc.queryForMap("SELECT decision, played_at IS NOT NULL AS played, skipped_at IS NULL AS not_skipped"
                + " FROM song_requests WHERE id = ?", id))
                .containsEntry("decision", "played").containsEntry("played", true).containsEntry("not_skipped", true);
    }

    /**
     * Two writers held behind the party's lock of the guests' requests ("S2PR") and let go in this order: each of them takes the lock
     * itself, so they run one after the other whatever the timing.
     */
    private void inTurnBehindTheRequestsLock(String party, Runnable first, Runnable second) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<?>> writers = new ArrayList<>();
        try {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                requests.lockRequests(SongRequestCommandService.lockKey(party));
                writers.add(pool.submit(first));
                awaitLockWaiters(jdbc, 1);
                writers.add(pool.submit(second));
                awaitLockWaiters(jdbc, 2);
            });
            for (Future<?> writer : writers) {
                writer.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** "↩ Przywróć" of a skipped song and a guest asking for it again at the same moment: one waiting row, not two. */
    @Test
    void aRestoreAndTheSameSongAskedAgain_atOnce_makeOneWaitingRow() throws Exception {
        String party = newParty();
        Long wilki = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getId();
        dj.dismissSong(wilki, party);
        jdbc.update("UPDATE song_requests SET skipped_at = now() - interval '3 hours' WHERE id = ?", wilki);   // its 2 hours over

        inTurnBehindTheRequestsLock(party, () -> dj.restoreSong(wilki, party),
                () -> commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()));

        assertThat(rows(party)).extracting(row -> row.get("decision") + " " + row.get("votes")).containsExactly("accepted 2");
    }

    /**
     * "Wyczyść historię" (the numbers start again from the highest one left) and a new song at the same moment: the numbers stay
     * distinct and the party's counter is the highest of them — the next song gets the next one.
     */
    @Test
    void clearingTheHistory_andANewSong_atOnce_keepTheNumbersDistinct() throws Exception {
        String party = newParty();
        commands.saveOrVote(request(party, "Waiting - One", "accepted", LINK), Set.of());
        Long two = commands.saveOrVote(request(party, "Played - Two", "accepted", LINK), Set.of()).request().getId();
        Long three = commands.saveOrVote(request(party, "Played - Three", "accepted", LINK), Set.of()).request().getId();
        dj.markSongAsPlayed(two, party);
        dj.markSongAsPlayed(three, party);

        inTurnBehindTheRequestsLock(party, () -> dj.clearHistory(party),
                () -> commands.saveOrVote(request(party, "New - Four", "accepted", LINK), Set.of()));

        assertThat(jdbc.queryForList("SELECT request_number FROM song_requests WHERE party_code = ? ORDER BY id", Integer.class, party))
                .containsExactly(1, 2);
        assertThat(jdbc.queryForObject("SELECT request_counter FROM party_settings WHERE party_code = ?", Integer.class, party))
                .isEqualTo(2);
    }

    /**
     * "Wyczyść kolejkę" and "Zagrane" / "Pomiń" of one of its songs at the same moment, in either order: the song is one thing —
     * played, or skipped, or cleared — never played and cleared at once. The writers queue behind the song's row.
     */
    @Test
    void clearingTheQueue_andZagraneOrPomin_atOnce_leaveTheSongOneThing() throws Exception {
        for (boolean clearFirst : new boolean[]{true, false}) {
            for (boolean play : new boolean[]{true, false}) {
                String party = newParty();
                Long id = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getId();
                Runnable clear = () -> dj.clearQueue(party);
                Runnable click = play ? () -> dj.markSongAsPlayed(id, party) : () -> dj.dismissSong(id, party);
                ExecutorService pool = Executors.newFixedThreadPool(2);
                List<Future<?>> writers = new ArrayList<>();
                try {
                    new TransactionTemplate(transactions).executeWithoutResult(status -> {
                        jdbc.queryForObject("SELECT id FROM song_requests WHERE id = ? FOR UPDATE", Long.class, id);
                        writers.add(pool.submit(clearFirst ? clear : click));
                        awaitLockWaiters(jdbc, 1);
                        writers.add(pool.submit(clearFirst ? click : clear));
                        awaitLockWaiters(jdbc, 2);
                    });
                    for (Future<?> writer : writers) {
                        writer.get(30, TimeUnit.SECONDS);
                    }
                } finally {
                    pool.shutdownNow();
                }

                Map<String, Object> song = jdbc.queryForMap("SELECT decision, played_at IS NOT NULL AS played,"
                        + " skipped_at IS NOT NULL AS skipped, cleared_at IS NOT NULL AS cleared FROM song_requests WHERE id = ?", id);
                String what = (clearFirst ? "cleared, then " : "first ") + (play ? "Zagrane" : "Pomiń");
                if (clearFirst) {
                    assertThat(song).as(what).containsEntry("decision", "rejected").containsEntry("cleared", true)
                            .containsEntry("played", false).containsEntry("skipped", false);
                } else if (play) {
                    assertThat(song).as(what).containsEntry("decision", "played").containsEntry("cleared", false);
                } else {
                    assertThat(song).as(what).containsEntry("decision", "rejected").containsEntry("skipped", true)
                            .containsEntry("cleared", false);
                }
            }
        }
    }

    /**
     * "↩ Przywróć wszystkie" at a day of the history: all that the app's cleanup cleared that day, and nothing else — not what the DJ
     * cleared, another day's, another party's. Each comes back with its votes and number; one asked for again meanwhile joins the song that
     * waits, whose votes are then all of them, once: a second click has nothing to add.
     */
    @Test
    void whatTheAppClearedOnADay_goesBackAtOnce() {
        String party = newParty();
        String other = newParty();
        java.time.LocalDate day = java.time.LocalDate.of(2026, 12, 30);
        Long wilki = clearedByTheApp(party, "Wilki - Baśka", 3, day);
        Long sanah = clearedByTheApp(party, "sanah - Szampan", 1, day);
        Long arahja = clearedByTheApp(party, "Kult - Arahja (Live)", 9, day);
        jdbc.update("UPDATE song_requests SET tips = 1, dedications = 1 WHERE id = ?", arahja);
        jdbc.update("INSERT INTO song_request_dedications (song_request_id, text, checked, created_at) VALUES (?, 'dla Ani', true, now())", arahja);
        Long waits = commands.saveOrVote(request(party, "KULT & Kazik - Arahja", "accepted", LINK), Set.of()).request().getId();   // asked for again
        Long dayBefore = clearedByTheApp(party, "Lady Pank - Mniej niż zero", 1, day.minusDays(1));
        Long byTheDj = clearedByTheApp(party, "Perfect - Autobiografia", 1, day);
        jdbc.update("UPDATE song_requests SET cleared_by_app = false WHERE id = ?", byTheDj);
        Long theirs = clearedByTheApp(other, "Ich Troje - Powiedz", 1, day);
        assertThat(requests.countClearedByTheApp(party)).extracting(SongRequestRepository.ClearedRun::getRequests).containsExactlyInAnyOrder(3L, 1L);

        assertThat(dj.restoreCleared(party, day)).isEqualTo(new DjService.RestoredDay(2, 1, 0));

        assertThat(dj.getWaiting(party)).extracting(SongRequestEntity::getSongName)
                .containsExactlyInAnyOrder("Wilki - Baśka", "sanah - Szampan", "KULT & Kazik - Arahja");
        assertThat(jdbc.queryForMap("SELECT votes, tips, dedications, other_versions FROM song_requests WHERE id = ?", waits))
                .containsEntry("votes", 10).containsEntry("tips", 1).containsEntry("dedications", 1)
                .containsEntry("other_versions", "Kult - Arahja (Live)");
        assertThat(jdbc.queryForList("SELECT text FROM song_request_dedications WHERE song_request_id = ?", String.class, waits)).containsExactly("dla Ani");
        assertThat(requests.existsById(arahja)).as("one row, so the summary counts the votes once").isFalse();
        assertThat(jdbc.queryForMap("SELECT votes, request_number, cleared_at, cleared_by_app, restored_at > now() - interval '1 minute' AS now"
                + " FROM song_requests WHERE id = ?", wilki)).containsEntry("votes", 3).containsEntry("request_number", wilki.intValue())
                .containsEntry("cleared_at", null).containsEntry("cleared_by_app", false).containsEntry("now", true);
        assertThat(jdbc.queryForList("SELECT id FROM song_requests WHERE decision = 'rejected' AND party_code IN (?, ?)", Long.class, party, other))
                .contains(dayBefore, byTheDj, theirs).doesNotContain(wilki, sanah);
        assertThat(dj.restoreCleared(party, day)).as("a second click").isEqualTo(new DjService.RestoredDay(0, 0, 0));
        assertThat(jdbc.queryForObject("SELECT votes FROM song_requests WHERE id = ?", Integer.class, waits)).isEqualTo(10);
    }

    /** One request put back alone ("↩ Przywróć", "✓ Przyjmij") joins the same song that waits, with its votes; a played one does not: they were served. */
    @Test
    void oneRequestPutBack_joinsTheSameSongThatWaits() {
        String party = newParty();
        Long cleared = clearedByTheApp(party, "Wilki - Baśka", 7, java.time.LocalDate.of(2026, 12, 30));
        Long rejected = commands.saveOrVote(request(party, "Wilki - Baśka", "rejected", null), Set.of(),
                new SongRequestCommandService.Dedication("dla Ani", true)).request().getId();
        Long played = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getId();
        dj.markSongAsPlayed(played, party);
        Long waits = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getId();

        assertThat(dj.restoreSong(cleared, party)).extracting(DjService.Restored::done, DjService.Restored::votes).containsExactly(false, 7);
        assertThat(dj.restoreSong(rejected, party)).extracting(DjService.Restored::done, DjService.Restored::votes).containsExactly(false, 1);
        assertThat(dj.restoreSong(played, party)).extracting(DjService.Restored::done, DjService.Restored::votes).containsExactly(false, 0);

        assertThat(jdbc.queryForMap("SELECT votes, dedications, dj_accepted_at IS NOT NULL AS taken FROM song_requests WHERE id = ?", waits))
                .containsEntry("votes", 9).containsEntry("dedications", 1).containsEntry("taken", true);
        assertThat(requests.existsById(cleared) || requests.existsById(rejected)).isFalse();
        assertThat(requests.existsById(played)).isTrue();
    }

    /** The wishes of one event put into the queue on two evenings are the same guests: as many votes as guests, not twice. */
    @Test
    void theSameWishesPutBack_areNotCountedTwice() {
        String party = newParty();
        java.time.LocalDate day = java.time.LocalDate.of(2026, 12, 30);
        Long cleared = clearedByTheApp(party, "Wilki - Baśka", 6, day);
        Long waits = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getId();
        jdbc.update("UPDATE song_requests SET added_by_dj = true, from_wishes = true WHERE id IN (?, ?)", cleared, waits);
        jdbc.update("UPDATE song_requests SET votes = 5 WHERE id = ?", waits);

        assertThat(dj.restoreCleared(party, day)).isEqualTo(new DjService.RestoredDay(0, 1, 0));
        assertThat(jdbc.queryForObject("SELECT votes FROM song_requests WHERE id = ?", Integer.class, waits)).isEqualTo(6);
    }

    /**
     * "Zostaw na kolejną dobę": what the coming night would take stays through it, and goes the night after; a fresh request, another party's
     * and one no longer waiting are not touched. The night's run right after has nothing of this party to take.
     */
    @Test
    void theQueueKeptForAnotherDay_livesThroughTheNight_andGoesTheNextOne() {
        String party = newParty();
        String other = newParty();
        Instant now = Instant.now();
        Instant night = QueueClearing.next(now);
        Long old = requests.save(request(party, "Wilki - Baśka", "accepted", LINK)).getId();
        Long fresh = requests.save(request(party, "sanah - Szampan", "accepted", LINK)).getId();
        Long theirs = requests.save(request(other, "Kult - Arahja", "accepted", LINK)).getId();
        Long rejected = requests.save(request(party, "Perfect - Autobiografia", "rejected", LINK)).getId();
        jdbc.update("UPDATE song_requests SET requested_at = now() - interval '30 hours' WHERE id IN (?, ?, ?)", old, theirs, rejected);
        jdbc.update("UPDATE song_requests SET requested_at = ? WHERE id = ?", java.sql.Timestamp.from(QueueClearing.cutoff(now).plusSeconds(60)), fresh);
        assertThat(QueueClearing.goingTonight(dj.getWaiting(party))).isEqualTo(1);
        String version = dj.getQueueFingerprint(party);

        assertThat(dj.keepWaiting(party)).isEqualTo(1);

        assertThat(QueueClearing.goingTonight(dj.getWaiting(party))).isZero();
        assertThat(dj.getQueueFingerprint(party)).as("the DJ's other windows get the rows anew").isNotEqualTo(version);
        assertThat(jdbc.queryForList("SELECT id FROM song_requests WHERE restored_at IS NOT NULL AND party_code IN (?, ?)", Long.class, party, other))
                .containsExactly(old);
        assertThat(QueueClearing.goingTonight(dj.getWaiting(party), night.plusSeconds(3600))).as("the next evening the panel says so again").isEqualTo(2);
        assertThat(dj.keepWaiting(party)).as("a second click").isZero();
    }

    /** The line above the queue in the morning: the latest night with something to put back, three days at most, its whole day. */
    @Test
    void theLastNightThatTookRequests_isToldUntilTheyAreBack() {
        String party = newParty();
        java.time.LocalDate today = java.time.LocalDate.now(com.scan2play.util.Times.DISPLAY_ZONE);
        assertThat(dj.lastCleared(party, null)).isEmpty();
        clearedByTheApp(party, "Kult - Arahja", 1, today.minusDays(4));
        assertThat(dj.lastCleared(party, null)).as("too long ago").isEmpty();
        clearedByTheApp(party, "Wilki - Baśka", 2, today.minusDays(2));
        clearedByTheApp(party, "sanah - Szampan", 2, today.minusDays(1));
        clearedByTheApp(party, "Perfect - Autobiografia", 2, today.minusDays(1));

        DjService.ClearedNight night = dj.lastCleared(party, null).orElseThrow();
        assertThat(com.scan2play.util.Times.dayKey(night.at())).isEqualTo(today.minusDays(1).toString());
        assertThat(night.requests()).isEqualTo(2);

        // "Zacznij nową imprezę" after that night: its requests are the last party's; one begun before the night changes nothing
        assertThat(dj.lastCleared(party, night.at().plusSeconds(60))).isEmpty();
        assertThat(dj.lastCleared(party, night.at().minusSeconds(60))).contains(night);

        dj.restoreCleared(party, today.minusDays(1));
        assertThat(dj.lastCleared(party, null)).map(before -> com.scan2play.util.Times.dayKey(before.at())).as("then the night before it")
                .contains(today.minusDays(2).toString());
        dj.restoreCleared(party, today.minusDays(2));
        assertThat(dj.lastCleared(party, null)).isEmpty();
    }

    /** "✓ Przyjmij" is remembered past "Zagrane" and the night, not past the DJ's own skip; undone, the skip is forgotten. */
    @Test
    void aSongTheDjTook_isRemembered_untilTheDjSkipsIt() {
        String party = newParty();
        Long song = commands.saveOrVote(request(party, "Łobuzy - Mandacik", "rejected", null), Set.of()).request().getId();
        Long plain = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of()).request().getId();
        assertThat(taken(party)).isEmpty();

        assertThat(dj.restoreSong(song, party).done()).isTrue();
        assertThat(taken(party)).containsExactly("Łobuzy - Mandacik");
        dj.markSongAsPlayed(song, party);
        dj.markSongAsPlayed(plain, party);
        assertThat(taken(party)).as("played").containsExactly("Łobuzy - Mandacik");
        dj.restoreSong(song, party);
        dj.dismissSong(song, party);
        assertThat(taken(party)).as("skipped").isEmpty();
        dj.restoreSong(song, party);
        assertThat(taken(party)).as("the skip undone").containsExactly("Łobuzy - Mandacik");
        assertThat(requests.findAcceptedByTheDj(party, Instant.now().plusSeconds(60), org.springframework.data.domain.PageRequest.of(0, 10))).isEmpty();
    }

    private List<String> taken(String party) {
        return requests.findAcceptedByTheDj(party, Instant.now().minusSeconds(3600), org.springframework.data.domain.PageRequest.of(0, 10)).stream()
                .map(SongRequestEntity::getSongName).toList();
    }

    /** A song past the 400 rows the panel shows is still the same song: asked for again, it gets a vote. */
    @Test
    void aSongPastWhatThePanelShows_stillGetsTheVote() {
        String party = newParty();
        Long first = requests.save(request(party, "Wilki - Baśka", "accepted", LINK)).getId();
        for (int i = 1; i <= PanelQueue.SHOWN; i++) {
            requests.save(request(party, "Song " + i, "accepted", LINK));
        }
        SongRequestCommandService.Saved again = commands.saveOrVote(request(party, "Wilki - Baśka", "accepted", LINK), Set.of());
        assertThat(again.outcome()).isEqualTo(Outcome.VOTE);
        assertThat(again.request().getId()).isEqualTo(first);
    }

    /** What the queue has no room for stays in the history; the most wanted go first. */
    @Test
    void aDayPutBack_takesOnlyTheRoomTheQueueHas() {
        String party = newParty();
        for (int i = 1; i <= SongRequestCommandService.QUEUE_READ - 1; i++) {
            requests.save(request(party, "Song " + i, "accepted", LINK));
        }
        java.time.LocalDate day = java.time.LocalDate.of(2026, 12, 30);
        clearedByTheApp(party, "Wilki - Baśka", 1, day);
        clearedByTheApp(party, "sanah - Szampan", 5, day);

        assertThat(dj.restoreCleared(party, day)).isEqualTo(new DjService.RestoredDay(1, 0, 1));
        assertThat(dj.getWaiting(party)).extracting(SongRequestEntity::getSongName).contains("sanah - Szampan").doesNotContain("Wilki - Baśka");
    }

    /** One song cleared twice on a day, by two of its names: it waits once again, by the one more guests asked for, with the votes of both. */
    @Test
    void aDayPutBack_hasEachSongOnce() {
        String party = newParty();
        java.time.LocalDate day = java.time.LocalDate.of(2026, 12, 30);
        clearedByTheApp(party, "Skaner - Lato w Kołobrzegu (DJ X Remix)", 2, day);
        clearedByTheApp(party, "Skaner - Lato w Kołobrzegu", 5, day);

        assertThat(dj.restoreCleared(party, day)).isEqualTo(new DjService.RestoredDay(1, 1, 0));
        assertThat(dj.getWaiting(party)).extracting(song -> song.getSongName() + " " + song.getVotes()).containsExactly("Skaner - Lato w Kołobrzegu 7");
    }

    /** More than one click takes: those past it are said to have stayed too. */
    @Test
    void aDayWithMoreThanTheQueueHolds_saysHowManyStayed() {
        String party = newParty();
        java.time.LocalDate day = java.time.LocalDate.of(2026, 12, 30);
        for (int i = 1; i <= SongRequestCommandService.QUEUE_READ + 3; i++) {
            clearedByTheApp(party, "Song " + i, 1, day);
        }

        assertThat(dj.restoreCleared(party, day)).isEqualTo(new DjService.RestoredDay(SongRequestCommandService.QUEUE_READ, 0, 3));
    }

    private Long clearedByTheApp(String party, String name, int votes, java.time.LocalDate day) {
        Instant night = day.atTime(4, 40).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant();
        SongRequestEntity song = request(party, name, "rejected", LINK);
        song.setRequestedAt(night.minusSeconds(100_000));
        song.setVotes(votes);
        song.setClearedAt(night);
        song.setClearedByApp(true);
        Long id = requests.save(song).getId();
        jdbc.update("UPDATE song_requests SET request_number = id WHERE id = ?", id);
        return id;
    }
}
