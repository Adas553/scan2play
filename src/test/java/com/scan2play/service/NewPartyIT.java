package com.scan2play.service;

import com.scan2play.PostgresIntegrationTest;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.VibeType;
import com.scan2play.repository.PartySettingsRepository;
import com.scan2play.repository.SongRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "Zacznij nową imprezę" on a real PostgreSQL: what the last party left behind no longer counts, a list collected for this one is
 * never taken without the DJ's word, and nothing else of the party changes.
 */
class NewPartyIT extends PostgresIntegrationTest {

    @Autowired NewPartyService newParties;
    @Autowired PartySettingsQueryService queries;
    @Autowired PartySettingsCommandService settings;
    @Autowired PartySettingsRepository parties;
    @Autowired SongRequestRepository requests;
    @Autowired DjService dj;
    @Autowired GuestRequestLimiter limiter;
    @Autowired JdbcTemplate jdbc;

    private final Instant now = Instant.now();
    private String party;

    @BeforeEach
    void aParty() {
        party = newPartyCode();
        parties.saveAndFlush(PartySettingsEntity.builder().partyCode(party).ownerId("new-" + party).active(true)
                .globalVibe(VibeType.DISCO_POLO).vibeNote("disco polo").hostBlocked("Wilki - Baśka").djName("DJ Ola").build());
    }

    private void song(String name, String decision, Instant playedAt, Instant acceptedByTheDj) {
        jdbc.update("INSERT INTO song_requests (party_code, song_name, decision, requested_at, played_at, dj_accepted_at, votes)"
                        + " VALUES (?, ?, ?, ?, ?, ?, 2)", party, name, decision, Timestamp.from(now.minus(Duration.ofHours(3))),
                playedAt == null ? null : Timestamp.from(playedAt), acceptedByTheDj == null ? null : Timestamp.from(acceptedByTheDj));
    }

    /** The night of a party: a song the DJ took and played, one taken and still waiting, one that only waits. */
    private void anEvening() {
        song("Łobuzy - Mandacik", "played", now.minus(Duration.ofHours(1)), now.minus(Duration.ofHours(2)));
        song("Boys - Wolność", "accepted", null, now.minus(Duration.ofHours(2)));
        song("Queen - Radio Ga Ga", "accepted", null, null);
    }

    private List<String> named(String decision) {
        return jdbc.queryForList("SELECT song_name FROM song_requests WHERE party_code = ? AND decision = ? ORDER BY song_name", String.class,
                party, decision);
    }

    private List<String> takenByTheDj() {
        return requests.findAcceptedByTheDj(party, now.minus(Duration.ofDays(5)), PageRequest.of(0, 10)).stream()
                .map(com.scan2play.entity.SongRequestEntity::getSongName).toList();
    }

    @Test
    void withRequestsWaiting_andNoWordOfThem_nothingChanges() {
        anEvening();
        assertThat(limiter.tryAcquire("203.0.113.20", party)).isEmpty();

        assertThat(newParties.start(party, VibeType.ROCK_AND_METAL, "rock", null)).isEqualTo(new NewPartyService.Result(false, 2));

        assertThat(named("accepted")).containsExactly("Boys - Wolność", "Queen - Radio Ga Ga");
        assertThat(takenByTheDj()).hasSize(2);
        PartySettingsEntity same = queries.getSettings(party);
        assertThat(same.getGlobalVibe()).isEqualTo(VibeType.DISCO_POLO);
        assertThat(same.getVibeNote()).isEqualTo("disco polo");
        assertThat(same.getHistoryClearedAt()).isNull();
    }

    /** New Year's Eve: the songs collected for days wait on, with their votes and the DJ's word. */
    @Test
    void theCollectedList_kept_staysAsItWas() {
        anEvening();

        assertThat(newParties.start(party, VibeType.ROCK_AND_METAL, "rock", NewPartyService.Waiting.KEEP)).isEqualTo(new NewPartyService.Result(true, 2));

        assertThat(named("accepted")).containsExactly("Boys - Wolność", "Queen - Radio Ga Ga");
        assertThat(jdbc.queryForObject("SELECT sum(votes) FROM song_requests WHERE party_code = ? AND decision = 'accepted'", Long.class, party))
                .isEqualTo(4);
        assertThat(takenByTheDj()).as("the DJ's word of a song that waits holds, of one played it does not").containsExactly("Boys - Wolność");
        PartySettingsEntity next = queries.getSettings(party);
        assertThat(next.getGlobalVibe()).isEqualTo(VibeType.ROCK_AND_METAL);
        assertThat(next.getVibeNote()).isEqualTo("rock");
    }

    /** Kept by the DJ at noon, songs of days ago are still there for the evening after the next night's clearing. */
    @Test
    void theCollectedList_kept_livesThroughTheNextNight() {
        song("Dżem - Whisky", "accepted", null, null);
        jdbc.update("UPDATE song_requests SET requested_at = ? WHERE party_code = ?", Timestamp.from(now.minus(Duration.ofDays(3))), party);

        newParties.start(party, VibeType.ANY, null, NewPartyService.Waiting.KEEP);
        Instant night = QueueClearing.next(now);
        requests.clearWaitingSinceBefore(QueueClearing.cutoff(now), night);

        assertThat(named("accepted")).containsExactly("Dżem - Whisky");
    }

    @Test
    void whatTheLastPartyLeft_movedToTheHistory_andNothingOfItCounts_theRestStays() {
        anEvening();

        newParties.start(party, VibeType.ROCK_AND_METAL, null, NewPartyService.Waiting.TO_HISTORY);

        assertThat(named("accepted")).isEmpty();
        assertThat(named("rejected")).as("in the history, as after \"Wyczyść kolejkę\"").containsExactly("Boys - Wolność", "Queen - Radio Ga Ga");
        assertThat(named("played")).containsExactly("Łobuzy - Mandacik");
        assertThat(takenByTheDj()).isEmpty();
        PartySettingsEntity next = queries.getSettings(party);
        assertThat(next.getVibeNote()).isNull();
        assertThat(next.getHistoryClearedAt()).as("songs played before are no repeats").isAfter(now.minusSeconds(1));
        assertThat(next.getHostBlocked()).isEqualTo("Wilki - Baśka");
        assertThat(next.getDjName()).isEqualTo("DJ Ola");
        assertThat(next.isActive()).isTrue();
    }

    /** A later save of the settings (a whole row) does not take the boundary back. */
    @Test
    void theMomentRepeatsCountFrom_survivesALaterSaveOfTheSettings() {
        newParties.start(party, VibeType.ROCK_AND_METAL, null, null);
        Instant from = queries.getSettings(party).getHistoryClearedAt();

        settings.updateSettings(party, s -> s.setDjName("DJ Koko"));

        assertThat(queries.getSettings(party).getHistoryClearedAt()).isNotNull().isEqualTo(from);
    }

    @Test
    void theGuestsDailyLimit_startsAgain() {
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire("203.0.113." + (30 + i), party)).isEmpty();
        }
        assertThat(limiter.partyRequestsUsed(party)).isEqualTo(3);

        newParties.start(party, VibeType.ANY, null, null);

        assertThat(limiter.partyRequestsUsed(party)).isZero();
    }

    @Test
    void anotherVibe_forgetsWhatTheDjTook_butOfTheSongsThatWait_andTheSameVibeForgetsNothing() {
        anEvening();

        song("Kult - Arahja", "played", now.minus(Duration.ofDays(6)), now.minus(Duration.ofDays(6)));   // ended by itself: not counted

        assertThat(newParties.changeVibe(party, s -> s.setDjName("DJ Koko"))).isZero();
        assertThat(newParties.changeVibe(party, s -> s.setGlobalVibe(VibeType.DISCO_POLO))).isZero();
        assertThat(newParties.changeVibe(party, s -> s.setVibeNote("Disco  polo."))).as("a full stop and a capital letter").isZero();
        assertThat(takenByTheDj()).as("the vibe is the same").hasSize(2);
        assertThat(queries.getSettings(party).getVibeNote()).as("saved all the same").isEqualTo("Disco  polo.");

        assertThat(newParties.changeVibe(party, s -> s.setVibeNote("wesele 40+"))).as("the one played").isEqualTo(1);
        assertThat(takenByTheDj()).containsExactly("Boys - Wolność");
        assertThat(queries.getSettings(party).getVibeNote()).isEqualTo("wesele 40+");
        assertThat(queries.getSettings(party).getDjName()).isEqualTo("DJ Koko");
    }

    /** Two tabs, the vibe changed, the queue and the history cleared at once: each waits for the other's lock, none fails. */
    @Test
    void atOnceWithTheOtherButtons_noneFails() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            for (int round = 0; round < 10; round++) {
                anEvening();
                List<Future<?>> all = new ArrayList<>();
                all.add(pool.submit(() -> newParties.start(party, VibeType.ROCK_AND_METAL, null, NewPartyService.Waiting.TO_HISTORY)));
                all.add(pool.submit(() -> newParties.start(party, VibeType.ROCK_AND_METAL, null, NewPartyService.Waiting.KEEP)));
                all.add(pool.submit(() -> newParties.changeVibe(party, s -> s.setGlobalVibe(VibeType.DISCO_POLO))));
                all.add(pool.submit(() -> dj.clearQueue(party)));
                all.add(pool.submit(() -> dj.clearHistory(party)));
                all.add(pool.submit(() -> settings.updateSettings(party, s -> s.setDjName("DJ Koko"))));
                for (Future<?> one : all) {
                    one.get(20, TimeUnit.SECONDS);
                }
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(queries.getSettings(party).getDjName()).isEqualTo("DJ Koko");
    }
}
