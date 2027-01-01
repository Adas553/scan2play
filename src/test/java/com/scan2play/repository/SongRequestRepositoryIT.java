package com.scan2play.repository;

import com.scan2play.PostgresIntegrationTest;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.entity.SongRequestEntity;
import com.scan2play.service.EveningSummaryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The guests' requests on a real PostgreSQL: the history's order by the moment of the event ({@code COALESCE} of the play, the
 * skip, the clearing and the request time), the queue's fingerprint and the batched retention purge.
 */
class SongRequestRepositoryIT extends PostgresIntegrationTest {

    @Autowired SongRequestRepository requests;
    @Autowired PartySettingsRepository parties;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    @Test
    void theHistoryIsOrderedByWhenTheEventHappened() {
        String party = newPartyCode();
        Instant t = Instant.now().minus(1, ChronoUnit.HOURS);
        save(party, "played late", "played", t, t.plus(30, ChronoUnit.MINUTES));
        save(party, "rejected", "rejected", t.plus(20, ChronoUnit.MINUTES), null);
        save(party, "played before V6", "played", t.plus(10, ChronoUnit.MINUTES), null);
        save(party, "still waiting", "accepted", t.plus(40, ChronoUnit.MINUTES), null);
        save(newPartyCode(), "another party", "played", t.plus(50, ChronoUnit.MINUTES), t.plus(50, ChronoUnit.MINUTES));

        assertThat(requests.findHistory(party, List.of("played", "rejected"), PageRequest.of(0, 10)))
                .extracting(SongRequestEntity::getSongName)
                .containsExactly("played late", "rejected", "played before V6");
        assertThat(requests.findHistory(party, List.of("played", "rejected"), PageRequest.of(0, 2))).hasSize(2);
    }

    /**
     * A skip and a cleared queue are the DJ's events as a "Zagrane" is: by when the DJ did them, not by when the guest asked (the
     * owner, 2026-10-12: a skip stood among the requests of its time, a "Zagrane" at the top).
     */
    @Test
    void theHistoryPutsASkipAndAClearedQueueAtTheirMoment() {
        String party = newPartyCode();
        Instant t = Instant.now().minus(2, ChronoUnit.HOURS);
        save(party, "asked first, skipped last", "rejected", t, null, t.plus(90, ChronoUnit.MINUTES));
        save(party, "played", "played", t.plus(10, ChronoUnit.MINUTES), t.plus(60, ChronoUnit.MINUTES));
        SongRequestEntity cleared = save(party, "cleared with the queue", "rejected", t.plus(20, ChronoUnit.MINUTES), null);
        cleared.setClearedAt(t.plus(70, ChronoUnit.MINUTES));
        requests.save(cleared);
        save(party, "rejected by the AI", "rejected", t.plus(30, ChronoUnit.MINUTES), null);

        assertThat(requests.findHistory(party, List.of("played", "rejected"), PageRequest.of(0, 10)))
                .extracting(SongRequestEntity::getSongName)
                .containsExactly("asked first, skipped last", "cleared with the queue", "played", "rejected by the AI");
    }

    /** The AI's duplicate rule: the songs that played last, by when they played — not by when a guest asked for them. */
    @Test
    void theRecentlyPlayedSongs_areTheLatestToPlay() {
        String party = newPartyCode();
        Instant t = Instant.now().minus(2, ChronoUnit.HOURS);
        save(party, "asked first, played last", "played", t, t.plus(90, ChronoUnit.MINUTES));
        save(party, "asked later, played early", "played", t.plus(10, ChronoUnit.MINUTES), t.plus(20, ChronoUnit.MINUTES));
        save(party, "played before V6", "played", t.plus(30, ChronoUnit.MINUTES), null);
        save(party, "waiting", "accepted", t.plus(100, ChronoUnit.MINUTES), null);
        save(party, "rejected", "rejected", t.plus(110, ChronoUnit.MINUTES), null);
        save(newPartyCode(), "another party", "played", t, t.plus(115, ChronoUnit.MINUTES));

        Instant since = t.minus(1, ChronoUnit.HOURS);
        assertThat(requests.findRecentlyPlayed(party, since, PageRequest.of(0, 10))).extracting(SongRequestEntity::getSongName)
                .containsExactly("asked first, played last", "played before V6", "asked later, played early");
        assertThat(requests.findRecentlyPlayed(party, since, PageRequest.of(0, 1))).extracting(SongRequestEntity::getSongName)
                .containsExactly("asked first, played last");
    }

    /** The party's earlier event is no repeat: only the songs played after {@code since} count, by when they played. */
    @Test
    void theRecentlyPlayedSongs_leaveOutTheEarlierEvents() {
        String party = newPartyCode();
        Instant lastWeek = Instant.now().minus(7, ChronoUnit.DAYS);
        Instant tonight = Instant.now().minus(1, ChronoUnit.HOURS);
        save(party, "last week's", "played", lastWeek, lastWeek.plus(30, ChronoUnit.MINUTES));
        save(party, "last week's, before V6", "played", lastWeek, null);
        save(party, "asked last week, played tonight", "played", lastWeek, tonight.plus(10, ChronoUnit.MINUTES));
        save(party, "tonight's", "played", tonight, tonight.plus(5, ChronoUnit.MINUTES));

        assertThat(requests.findRecentlyPlayed(party, Instant.now().minus(12, ChronoUnit.HOURS), PageRequest.of(0, 10)))
                .extracting(SongRequestEntity::getSongName)
                .containsExactly("asked last week, played tonight", "tonight's");
    }

    @Test
    void theFingerprintFollowsTheQueue() {
        String party = newPartyCode();
        String empty = requests.computeFingerprint(party, List.of("accepted"));
        assertThat(empty).startsWith("0-0-").isEqualTo(requests.computeFingerprint(newPartyCode(), List.of("accepted")));

        SongRequestEntity first = save(party, "one", "accepted", Instant.now(), null);
        String one = requests.computeFingerprint(party, List.of("accepted"));
        assertThat(one).startsWith("1-" + first.getId() + "-").isNotEqualTo(empty);
        assertThat(requests.computeFingerprint(party, List.of("accepted"))).as("the same queue, the same fingerprint").isEqualTo(one);

        SongRequestEntity second = save(party, "two", "accepted", Instant.now(), null);
        String two = requests.computeFingerprint(party, List.of("accepted"));
        assertThat(two).startsWith("2-" + second.getId() + "-");
        // a vote changes no row count and no id — the fingerprint still moves, so the DJ's page fetches the queue again
        assertThat(requests.addVote(first.getId())).isEqualTo(1);
        String voted = requests.computeFingerprint(party, List.of("accepted"));
        assertThat(voted).startsWith("2-" + second.getId() + "-").isNotEqualTo(two);
        // a tip the DJ counted (V28) moves it too: every window of the DJ shows the new count
        jdbc.update("UPDATE song_requests SET request_number = 1 WHERE id = ?", first.getId());
        assertThat(requests.addTip(first.getId(), party)).isEqualTo(1);
        assertThat(requests.computeFingerprint(party, List.of("accepted"))).isNotEqualTo(voted);
        assertThat(requests.findTop400ByPartyCodeAndDecisionInOrderByRequestedAtAsc(party, List.of("accepted")))
                .extracting(SongRequestEntity::getSongName).containsExactly("one", "two");
    }

    /** V39: a request is saved checked unless it says otherwise; one that went unchecked is checked by {@code markChecked}. */
    @Test
    void anUncheckedRequest_isCheckedByMarkChecked() {
        String party = newPartyCode();
        SongRequestEntity judged = save(party, "judged", "accepted", Instant.now(), null);
        SongRequestEntity unchecked = save(party, "unchecked", "accepted", Instant.now(), null);
        jdbc.update("UPDATE song_requests SET checked = false WHERE id = ?", unchecked.getId());

        assertThat(requests.markChecked(unchecked.getId())).isEqualTo(1);

        assertThat(jdbc.queryForList("SELECT checked FROM song_requests WHERE party_code = ? ORDER BY id", Boolean.class, party))
                .containsExactly(true, true);
        assertThat(judged.isChecked()).isTrue();
    }

    /**
     * Changes that cancel out in the counts and the sums (review 2026-10-14 W6): between two polls one song played and an older one
     * put back with the same votes, or a 👍 taken back from one song and given to another, or a 💸 moved. The fingerprint moved with
     * none of them, so the DJ's other windows (a poll of an unchanged queue) kept the old list.
     */
    @Test
    void theFingerprintMoves_whenChangesCancelOutInTheCounts() {
        String party = newPartyCode();
        SongRequestEntity older = save(party, "older", "played", Instant.now().minusSeconds(60), Instant.now());
        SongRequestEntity first = save(party, "first", "accepted", Instant.now(), null);
        SongRequestEntity last = save(party, "last", "accepted", Instant.now(), null);
        String before = requests.computeFingerprint(party, List.of("accepted"));

        // "Zagrane" on one, "↩ Przywróć" on an older one, both with one vote: as many waiting, the same newest id
        jdbc.update("UPDATE song_requests SET decision = 'played' WHERE id = ?", first.getId());
        jdbc.update("UPDATE song_requests SET decision = 'accepted' WHERE id = ?", older.getId());
        String swapped = requests.computeFingerprint(party, List.of("accepted"));
        assertThat(swapped).isNotEqualTo(before);

        // a 👍 taken back from one song and given to another
        jdbc.update("UPDATE song_requests SET votes = 2 WHERE id = ?", older.getId());
        String voted = requests.computeFingerprint(party, List.of("accepted"));
        jdbc.update("UPDATE song_requests SET votes = 1 WHERE id = ?", older.getId());
        jdbc.update("UPDATE song_requests SET votes = 2 WHERE id = ?", last.getId());
        String moved = requests.computeFingerprint(party, List.of("accepted"));
        assertThat(moved).isNotEqualTo(voted);

        // a tip counted on the wrong song and moved to the right one
        jdbc.update("UPDATE song_requests SET tips = 1 WHERE id = ?", older.getId());
        String tipped = requests.computeFingerprint(party, List.of("accepted"));
        jdbc.update("UPDATE song_requests SET tips = 0 WHERE id = ?", older.getId());
        jdbc.update("UPDATE song_requests SET tips = 1 WHERE id = ?", last.getId());
        assertThat(requests.computeFingerprint(party, List.of("accepted"))).isNotEqualTo(tipped);
    }

    @Test
    void clearingTheQueueRejectsOnlyThePartysWaitingRequests() {
        String party = newPartyCode();
        String other = newPartyCode();
        save(party, "waiting one", "accepted", Instant.now(), null);
        save(party, "waiting two", "accepted", Instant.now(), null);
        save(party, "played", "played", Instant.now(), Instant.now());
        save(party, "rejected by the AI", "rejected", Instant.now(), null);
        save(other, "another party's", "accepted", Instant.now(), null);

        jdbc.update("UPDATE song_requests SET dj_comment = song_name || '!' WHERE party_code = ?", party);   // the AI's comments
        Instant clearedAt = Instant.parse("2026-10-08T20:00:00Z");

        assertThat(requests.rejectWaiting(party, clearedAt)).isEqualTo(2);

        assertThat(requests.findTop400ByPartyCodeAndDecisionInOrderByRequestedAtAsc(party, List.of("accepted"))).isEmpty();
        // the AI's comment stays (V25: no note over it); only the cleared ones are marked
        assertThat(jdbc.queryForList("SELECT song_name || ':' || decision || ':' || coalesce(dj_comment, '') || ':' "
                + "|| coalesce(to_char(cleared_at AT TIME ZONE 'UTC', 'HH24:MI'), '-') FROM song_requests "
                + "WHERE party_code = ? ORDER BY song_name", String.class, party))
                .containsExactly("played:played:played!:-", "rejected by the AI:rejected:rejected by the AI!:-",
                        "waiting one:rejected:waiting one!:20:00", "waiting two:rejected:waiting two!:20:00");
        assertThat(requests.findTop400ByPartyCodeAndDecisionInOrderByRequestedAtAsc(other, List.of("accepted")))
                .as("another party's queue is untouched").hasSize(1);
        assertThat(requests.rejectWaiting(party, Instant.now())).as("nothing left to clear").isZero();
    }

    /** "Wyczyść historię": only the party's played and rejected requests; a waiting one and a skip that still blocks its song stay. */
    @Test
    void clearingTheHistoryDeletesOnlyThePartysPastRequests_notASkipThatStillKeepsItsSongOut() {
        String party = newPartyCode();
        String other = newPartyCode();
        Instant now = Instant.now();
        save(party, "played", "played", now.minus(3, ChronoUnit.HOURS), now.minus(2, ChronoUnit.HOURS));
        save(party, "rejected by the AI", "rejected", now.minus(1, ChronoUnit.HOURS), null);
        save(party, "skipped long ago", "rejected", now.minus(4, ChronoUnit.HOURS), null, now.minus(3, ChronoUnit.HOURS));
        save(party, "skipped just now", "rejected", now.minus(1, ChronoUnit.HOURS), null, now.minus(5, ChronoUnit.MINUTES));
        save(party, "waiting", "accepted", now, null);
        save(other, "another party's", "played", now, now);

        assertThat(requests.deleteHistory(party, now.minus(2, ChronoUnit.HOURS))).isEqualTo(3);

        assertThat(jdbc.queryForList("SELECT song_name FROM song_requests WHERE party_code = ?", String.class, party))
                .containsExactlyInAnyOrder("skipped just now", "waiting");
        assertThat(jdbc.queryForList("SELECT song_name FROM song_requests WHERE party_code = ?", String.class, other))
                .as("another party's history is untouched").containsExactly("another party's");
        assertThat(requests.deleteHistory(party, now.minus(2, ChronoUnit.HOURS))).as("nothing left to clear").isZero();
    }

    @Test
    void thePurgeDeletesOldRequestsInBatches() {
        String party = newPartyCode();
        // the cutoff long before any date another test writes (they share the database, and some write fixed dates, which a cutoff
        // of "now − 30 days" passes in time): so every deleted row is one of these
        Instant old = Instant.parse("2000-01-01T00:00:00Z");
        for (int i = 0; i < 5; i++) {
            save(party, "old " + i, "played", old, old);
        }
        save(party, "fresh", "played", Instant.now(), Instant.now());
        save(party, "no age", "accepted", null, null);
        Instant cutoff = Instant.parse("2000-06-01T00:00:00Z");

        assertThat(requests.deleteRequestedBefore(cutoff, 2)).isEqualTo(2);
        assertThat(requests.deleteRequestedBefore(cutoff, 2)).isEqualTo(2);
        assertThat(requests.deleteRequestedBefore(cutoff, 2)).isEqualTo(1);
        assertThat(requests.deleteRequestedBefore(cutoff, 2)).isZero();
        assertThat(jdbc.queryForList("SELECT song_name FROM song_requests WHERE party_code = ?", String.class, party))
                .containsExactlyInAnyOrder("fresh", "no age");
    }

    /** The cleanup as the service runs it at {@code now}: 48 h without a request, 200 of those waiting over a day. */
    private int clearQueues(Instant now) {
        return clearedByParty(now).values().stream().mapToInt(Long::intValue).sum();
    }

    private Map<String, Long> clearedByParty(Instant now) {
        return requests.clearQuietAndOverlongQueues(now.minus(48, ChronoUnit.HOURS), now.minus(24, ChronoUnit.HOURS), 200, now,
                        EveningSummaryService.eveningOf(now), 30).stream()
                .collect(Collectors.toMap(SongRequestRepository.ClearedQueue::getPartyCode, SongRequestRepository.ClearedQueue::getRequests));
    }

    /**
     * The queue of a party nobody asked at for two days goes, as "Wyczyść kolejkę" takes it: rejected with {@code cleared_at}, marked as
     * the app's. Only the waiting requests, of every such party: a played one, a skipped one and one without a time stay as they were.
     */
    @Test
    void aPartyQuietForTwoDays_losesWhatWaits_andNothingElse() {
        String party = newPartyCode();
        String other = newPartyCode();
        Instant lastWeek = Instant.now().minus(7, ChronoUnit.DAYS);
        save(party, "waited a week", "accepted", lastWeek, null);
        save(party, "the last one, 49 h ago", "accepted", Instant.now().minus(49, ChronoUnit.HOURS), null);
        save(other, "another party's, a week", "accepted", lastWeek, null);
        save(party, "played a week ago", "played", lastWeek, lastWeek);
        save(party, "skipped a week ago", "rejected", lastWeek, null, lastWeek);
        save(party, "no time", "accepted", null, null);

        assertThat(clearedByParty(Instant.now())).as("how many at each party, for the log").containsEntry(party, 2L).containsEntry(other, 1L);

        assertThat(jdbc.queryForList("SELECT song_name || ' ' || decision || ' ' || (cleared_at IS NOT NULL) || ' ' || cleared_by_app"
                + " FROM song_requests WHERE party_code IN (?, ?) ORDER BY id", String.class, party, other))
                .containsExactly("waited a week rejected true true", "the last one, 49 h ago rejected true true",
                        "another party's, a week rejected true true", "played a week ago played false false",
                        "skipped a week ago rejected false false", "no time accepted false false");
    }

    /**
     * A list collected for days before the party, as a DJ did before New Year's Eve: the cleanup of each night and of every deploy took
     * what had waited a day — 243 songs, the ones with the most votes first of all. While anyone asks, all of it stays; the party next to
     * it, quiet, is cleared all the same.
     */
    @Test
    void aListCollectedForDays_staysWhole_whateverTheNightsAndTheDeploys() {
        String collecting = newPartyCode();
        String quiet = newPartyCode();
        Instant start = Instant.now().minus(80, ChronoUnit.HOURS);
        save(quiet, "last week's party", "accepted", start, null);
        for (int hour = 0; hour <= 78; hour += 13) {   // a request every 13 h, the cleanup run after each
            Instant at = start.plus(hour, ChronoUnit.HOURS);
            save(collecting, "asked in hour " + hour, "accepted", at, null);
            clearQueues(at.plus(12, ChronoUnit.HOURS));
        }

        assertThat(waiting(collecting)).hasSize(7).contains("asked in hour 0", "asked in hour 78");
        assertThat(waiting(quiet)).isEmpty();
    }

    /** Not only a waiting request shows that the party goes on: one the AI rejected, one played or one the DJ added does too. */
    @Test
    void anyRequest_keepsThePartysQueue() {
        Instant old = Instant.now().minus(4, ChronoUnit.DAYS);
        Instant yesterday = Instant.now().minus(30, ChronoUnit.HOURS);
        for (String decision : List.of("rejected", "played")) {
            String party = newPartyCode();
            save(party, "old", "accepted", old, null);
            save(party, "yesterday's", decision, yesterday, null);
            clearQueues(Instant.now());
            assertThat(waiting(party)).as(decision).containsExactly("old");
        }
    }

    /**
     * The panel shows 400 waiting songs, the oldest: of a party that goes on, 200 of those waiting over a day stay — the most wanted, the
     * newest among equals —, so the evening's own have their place. The evening's are not counted, however many votes they have.
     */
    @Test
    void ofAListGrownTooLong_theMostWantedStay() {
        String party = newPartyCode();
        // 250 old songs: 1–50 with one vote, the rest with two; and 30 of tonight with one
        jdbc.update("INSERT INTO song_requests (party_code, song_name, decision, votes, requested_at) SELECT ?, 'old ' || i, 'accepted',"
                + " CASE WHEN i <= 50 THEN 1 ELSE 2 END, now() - interval '4 days' + i * interval '1 minute' FROM generate_series(1, 250) i", party);
        jdbc.update("INSERT INTO song_requests (party_code, song_name, decision, votes, requested_at) SELECT ?, 'tonight ' || i, 'accepted',"
                + " 1, now() - interval '1 hour' FROM generate_series(1, 30) i", party);

        clearQueues(Instant.now());
        assertThat(waiting(party)).hasSize(230).contains("old 51", "old 250", "tonight 1", "tonight 30").doesNotContain("old 1", "old 50");

        // one more with two votes: the oldest of the equals goes
        jdbc.update("INSERT INTO song_requests (party_code, song_name, decision, votes, requested_at)"
                + " VALUES (?, 'one more', 'accepted', 2, now() - interval '25 hours')", party);
        clearQueues(Instant.now());
        assertThat(waiting(party)).hasSize(230).contains("one more", "old 52").doesNotContain("old 51");
    }

    /**
     * A list collected until Wednesday for Saturday's party: a planned open or close, or an event of the wishes, keeps it however quiet it
     * is. What is left of the party before goes all the same: it was asked for before the last song played there.
     */
    @Test
    void aPartyWithADateAhead_keepsWhatWasCollectedForIt_notTheLastPartysRest() {
        Instant now = Instant.now();
        LocalDate evening = EveningSummaryService.eveningOf(now);
        Map<String, Consumer<String>> ahead = Map.of(
                "opens in 3 days", party -> jdbc.update("UPDATE party_settings SET next_open_at = ? WHERE party_code = ?", in(now, 3), party),
                "closes in 3 days", party -> jdbc.update("UPDATE party_settings SET next_close_at = ? WHERE party_code = ?", in(now, 3), party),
                "an event tonight", party -> event(party, evening),
                "an event in 30 days", party -> event(party, evening.plusDays(30)));
        Map<String, Consumer<String>> none = Map.of(
                "nothing planned", party -> { },
                "opens in 31 days", party -> jdbc.update("UPDATE party_settings SET next_open_at = ? WHERE party_code = ?", in(now, 31), party),
                "an event in 31 days", party -> event(party, evening.plusDays(31)),
                "the event was last night", party -> event(party, evening.minusDays(1)));

        ahead.forEach((what, plan) -> assertThat(afterTheCleanup(plan, now)).as(what).containsExactly("collected"));
        none.forEach((what, plan) -> assertThat(afterTheCleanup(plan, now)).as(what).isEmpty());
    }

    private List<String> afterTheCleanup(Consumer<String> plan, Instant now) {
        String party = newPartyCode();
        parties.save(PartySettingsEntity.builder().partyCode(party).ownerId("owner-" + party).active(true).build());
        plan.accept(party);
        save(party, "left of the last party", "accepted", now.minus(8, ChronoUnit.DAYS), null);
        save(party, "played there", "played", now.minus(9, ChronoUnit.DAYS), now.minus(7, ChronoUnit.DAYS));
        save(party, "collected", "accepted", now.minus(3, ChronoUnit.DAYS), null);
        clearQueues(now);
        return waiting(party);
    }

    private static Timestamp in(Instant now, int days) {
        return Timestamp.from(now.plus(days, ChronoUnit.DAYS));
    }

    private void event(String party, LocalDate date) {
        jdbc.update("INSERT INTO wish_event (party_code, token, name, event_date) VALUES (?, ?, 'Wesele', ?)", party,
                UUID.randomUUID().toString().replace("-", ""), date);
    }

    /** The DJ put a request back: the party is not quiet, or the next night would take it away again, and it is not the last party's rest. */
    @Test
    void aRequestPutBack_isNotClearedAgainTheNextNight() {
        Instant now = Instant.now();
        Instant old = now.minus(6, ChronoUnit.DAYS);
        String party = newPartyCode();
        SongRequestEntity back = save(party, "put back yesterday", "accepted", old, null);
        back.setRestoredAt(now.minus(30, ChronoUnit.HOURS));
        requests.save(back);

        clearQueues(now);
        assertThat(waiting(party)).containsExactly("put back yesterday");
        clearQueues(now.plus(19, ChronoUnit.HOURS));
        assertThat(waiting(party)).as("49 h after it the party is quiet again").isEmpty();

        String planned = newPartyCode();
        parties.save(PartySettingsEntity.builder().partyCode(planned).ownerId("owner-" + planned).nextOpenAt(now.plus(3, ChronoUnit.DAYS)).build());
        save(planned, "played since", "played", old, now.minus(4, ChronoUnit.DAYS));
        SongRequestEntity kept = save(planned, "put back after it", "accepted", old, null);
        kept.setRestoredAt(now.minus(3, ChronoUnit.DAYS));
        requests.save(kept);
        clearQueues(now);
        assertThat(waiting(planned)).containsExactly("put back after it");
    }

    /** The DJ's own "Wyczyść kolejkę" stays the DJ's in the history, and a song back in the queue is nobody's clearing. */
    @Test
    void onlyTheAppsClearing_isMarkedAsTheApps() {
        String party = newPartyCode();
        Instant old = Instant.now().minus(3, ChronoUnit.DAYS);
        Long byTheApp = save(party, "the app's", "accepted", old, null).getId();
        clearQueues(Instant.now());
        Long byTheDj = save(party, "the DJ's", "accepted", Instant.now(), null).getId();
        requests.rejectWaiting(party, Instant.now());

        assertThat(requests.findById(byTheApp).orElseThrow().isClearedByApp()).isTrue();
        assertThat(requests.findById(byTheDj).orElseThrow().isClearedByApp()).isFalse();

        assertThat(requests.takeBackCleared(byTheApp, 1, Instant.now())).isEqualTo(1);
        assertThat(requests.findById(byTheApp).orElseThrow().isClearedByApp()).isFalse();
    }

    /**
     * A row that someone is writing is left for the next night: the clearing waits for nobody, so it can be no part of a deadlock with a
     * DJ's own writes of several rows — it would hold some of them and wait for the others.
     */
    @Test
    void theNightsClearing_waitsForNobody_andTakesTheRowHeldTheNextTime() throws Exception {
        String party = newPartyCode();
        Instant lastWeek = Instant.now().minus(7, ChronoUnit.DAYS);
        save(party, "first", "accepted", lastWeek, null);
        Long held = save(party, "held", "accepted", lastWeek.plusSeconds(1), null).getId();
        save(party, "last", "accepted", lastWeek.plusSeconds(2), null);
        Instant now = Instant.now();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                jdbc.update("UPDATE song_requests SET votes = 5 WHERE id = ?", held);
                Future<Integer> night = pool.submit(() -> clearQueues(now));
                assertThat(night).as("not waiting for the row held").succeedsWithin(Duration.ofSeconds(10));
            });
        } finally {
            pool.shutdownNow();
        }
        assertThat(waiting(party)).containsExactly("held");

        clearQueues(now);
        assertThat(waiting(party)).isEmpty();
    }

    private List<String> waiting(String party) {
        return jdbc.queryForList("SELECT song_name FROM song_requests WHERE party_code = ? AND decision = 'accepted' ORDER BY id",
                String.class, party);
    }

    /**
     * A guest's 👍 (GuestVoteService): only on a song of that party that still waits — the id comes from the guest —, and taking it
     * back never goes below the first guest's own vote.
     */
    @Test
    void aGuestsVote_countsOnlyOnTheirPartysWaitingSong_andTakingItBackStopsAtOne() {
        String party = newPartyCode();
        Long waiting = save(party, "waiting", "accepted", Instant.now(), null).getId();
        Long played = save(party, "played", "played", Instant.now(), Instant.now()).getId();
        Long elsewhere = save(newPartyCode(), "another party's", "accepted", Instant.now(), null).getId();
        java.util.function.Function<Long, Integer> votes = id ->
                jdbc.queryForObject("SELECT votes FROM song_requests WHERE id = ?", Integer.class, id);

        assertThat(requests.addGuestVote(waiting, party)).isEqualTo(1);
        assertThat(requests.addGuestVote(waiting, party)).isEqualTo(1);
        assertThat(requests.addGuestVote(played, party)).as("played: no longer waits").isZero();
        assertThat(requests.addGuestVote(elsewhere, party)).as("another party's song, by its id").isZero();
        assertThat(List.of(votes.apply(waiting), votes.apply(played), votes.apply(elsewhere))).containsExactly(3, 1, 1);
        Long unchecked = save(party, "unchecked", "accepted", Instant.now(), null).getId();
        jdbc.update("UPDATE song_requests SET checked = false WHERE id = ?", unchecked);
        assertThat(requests.addGuestVote(unchecked, party)).as("let through unchecked: hidden from the guests, no 👍 either").isZero();

        assertThat(requests.removeGuestVote(waiting, party)).isEqualTo(1);
        assertThat(requests.removeGuestVote(waiting, party)).isEqualTo(1);
        assertThat(requests.removeGuestVote(waiting, party)).as("the first guest's own vote stays").isZero();
        assertThat(requests.removeGuestVote(elsewhere, party)).isZero();
        assertThat(votes.apply(waiting)).isEqualTo(1);
    }

    /** A room of guests tapping 👍 on one song at the same moment: every vote counted, none lost (one atomic UPDATE each). */
    @Test
    void guestsVotingAtTheSameMoment_eachVoteCounts() throws Exception {
        String party = newPartyCode();
        Long song = save(party, "the hit", "accepted", Instant.now(), null).getId();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        List<java.util.concurrent.Future<Integer>> votes = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            votes.add(pool.submit(() -> {
                start.await();
                return requests.addGuestVote(song, party);
            }));
        }
        start.countDown();
        int counted = 0;
        for (java.util.concurrent.Future<Integer> vote : votes) {
            counted += vote.get(30, java.util.concurrent.TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertThat(counted).isEqualTo(40);
        assertThat(jdbc.queryForObject("SELECT votes FROM song_requests WHERE id = ?", Integer.class, song)).isEqualTo(41);
    }

    /**
     * The DJ's tips (V28): one more or one less with one statement, only on the party's own song with a number, never below 0.
     */
    @Test
    void aTip_isCountedOnlyOnThePartysNumberedSong_andNeverGoesBelowZero() {
        String party = newPartyCode();
        SongRequestEntity numbered = save(party, "numbered", "played", Instant.now(), Instant.now());
        jdbc.update("UPDATE song_requests SET request_number = 7 WHERE id = ?", numbered.getId());
        SongRequestEntity rejected = save(party, "rejected by the AI", "rejected", Instant.now(), null);

        assertThat(requests.addTip(numbered.getId(), party)).isEqualTo(1);
        assertThat(requests.addTip(numbered.getId(), party)).isEqualTo(1);
        assertThat(requests.addTip(numbered.getId(), newPartyCode())).as("another party's DJ").isZero();
        assertThat(requests.addTip(rejected.getId(), party)).as("no number").isZero();
        assertThat(requests.removeTip(numbered.getId(), party)).isEqualTo(1);
        assertThat(requests.removeTip(numbered.getId(), party)).isEqualTo(1);
        assertThat(requests.removeTip(numbered.getId(), party)).as("none left").isZero();
        assertThat(jdbc.queryForObject("SELECT tips FROM song_requests WHERE id = ?", Integer.class, numbered.getId())).isZero();
        assertThat(jdbc.queryForObject("SELECT tips FROM song_requests WHERE id = ?", Integer.class, rejected.getId())).isZero();
    }

    /**
     * The evening summary: an evening is a day in Polish time from 6:00 to 6:00 — a request at 01:30 is the evening before's, one at
     * 06:00 the next day's —, the latest first, bounded, each with the guests' votes as the summary counts them (of what the AI let
     * through, a skipped one too; not a rejected one; without the DJ's own first vote of a song they added); the evening's requests in
     * the order asked, every decision, only the party's.
     */
    @Test
    void theEvenings_runFromSixToSix_inPolishTime() {
        String party = newPartyCode();
        java.time.ZoneId warsaw = java.time.ZoneId.of("Europe/Warsaw");
        Instant saturday20 = java.time.LocalDateTime.of(2026, 10, 3, 20, 0).atZone(warsaw).toInstant();
        Instant sunday0130 = java.time.LocalDateTime.of(2026, 10, 4, 1, 30).atZone(warsaw).toInstant();
        Instant sunday0559 = java.time.LocalDateTime.of(2026, 10, 4, 5, 59).atZone(warsaw).toInstant();
        Instant sunday0600 = java.time.LocalDateTime.of(2026, 10, 4, 6, 0).atZone(warsaw).toInstant();
        Instant friday23 = java.time.LocalDateTime.of(2026, 9, 25, 23, 0).atZone(warsaw).toInstant();
        save(party, "saturday", "played", saturday20, saturday20.plus(10, ChronoUnit.MINUTES));
        save(party, "after midnight", "accepted", sunday0130, null);
        save(party, "just before six", "rejected", sunday0559, null);
        save(party, "sunday", "accepted", sunday0600, null);
        save(party, "a week before", "played", friday23, null);
        save(newPartyCode(), "another party", "played", saturday20, null);
        // the votes: 3 of a song asked for thrice, 2 of a skipped one, the DJ's song 1 + the guests' 2, none of a rejected one
        SongRequestEntity asked = save(party, "asked thrice", "accepted", saturday20.plus(1, ChronoUnit.HOURS), null);
        jdbc.update("UPDATE song_requests SET votes = 3 WHERE id = ?", asked.getId());
        SongRequestEntity skipped = save(party, "skipped", "rejected", saturday20.plus(2, ChronoUnit.HOURS), null,
                saturday20.plus(3, ChronoUnit.HOURS));
        jdbc.update("UPDATE song_requests SET votes = 2 WHERE id = ?", skipped.getId());
        SongRequestEntity added = save(party, "the DJ's", "played", saturday20.plus(30, ChronoUnit.MINUTES), null);
        jdbc.update("UPDATE song_requests SET votes = 3, added_by_dj = true WHERE id = ?", added.getId());
        SongRequestEntity rejected = save(party, "rejected, voted", "rejected", saturday20.plus(40, ChronoUnit.MINUTES), null);
        jdbc.update("UPDATE song_requests SET votes = 4 WHERE id = ?", rejected.getId());
        // an evening of rejections alone is there, with no votes
        java.time.Instant thursday21 = java.time.LocalDateTime.of(2026, 9, 24, 21, 0).atZone(warsaw).toInstant();
        save(party, "only rejected", "rejected", thursday21, null);

        // 2026-10-03: saturday 1 + after midnight 1 + asked thrice 3 + skipped 2 + the DJ's 2 = 9
        assertThat(requests.findEvenings(party, 10)).extracting(row -> row[0] + " " + ((Number) row[1]).longValue())
                .containsExactly("2026-10-04 1", "2026-10-03 9", "2026-09-25 1", "2026-09-24 0");
        assertThat(requests.findEvenings(party, 2)).hasSize(2);
        Instant from = java.time.LocalDateTime.of(2026, 10, 3, 6, 0).atZone(warsaw).toInstant();
        assertThat(requests.findRequestedBetween(party, from, sunday0600, PageRequest.of(0, 10)))
                .extracting(SongRequestEntity::getSongName).containsExactly("saturday", "the DJ's", "rejected, voted", "asked thrice",
                        "skipped", "after midnight", "just before six");
        assertThat(requests.findRequestedBetween(party, from, sunday0600, PageRequest.of(0, 2))).hasSize(2);
    }

    private SongRequestEntity save(String party, String song, String decision, Instant requestedAt, Instant playedAt) {
        return save(party, song, decision, requestedAt, playedAt, null);
    }

    private SongRequestEntity save(String party, String song, String decision, Instant requestedAt, Instant playedAt,
                                   Instant skippedAt) {
        return requests.save(SongRequestEntity.builder().partyCode(party).songName(song).style("ANY").decision(decision)
                .requestedAt(requestedAt).playedAt(playedAt).skippedAt(skippedAt).build());
    }
}
