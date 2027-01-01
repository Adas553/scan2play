package com.scan2play.service;

import com.scan2play.entity.SongRequestEntity;
import com.scan2play.repository.SongRequestRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static com.scan2play.service.DjService.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Tests for {@link DjService} — the core queue management and song action logic.
 */
@ExtendWith(MockitoExtension.class)
class DjServiceTest {

    @Mock
    private SongRequestRepository songRequestRepository;
    @Mock
    private CacheManager cacheManager;
    @Mock
    private DjLibraryService libraryService;
    @Mock
    private DeckSetService deckSetService;

    @InjectMocks
    private DjService djService;

    private static final String PARTY_CODE = "XY789";

    // ---- getQueueFingerprint ----

    @Test
    void getQueueFingerprint_shouldReturnFingerprintFromRepository() {
        when(songRequestRepository.computeFingerprint(PARTY_CODE, List.of(DECISION_ACCEPTED)))
                .thenReturn("12-487");

        String result = djService.getQueueFingerprint(PARTY_CODE);

        assertThat(result).isEqualTo("12-487");
    }

    @Test
    void getQueueFingerprint_shouldReturnDefault_whenRepositoryReturnsNull() {
        when(songRequestRepository.computeFingerprint(PARTY_CODE, List.of(DECISION_ACCEPTED)))
                .thenReturn(null);

        String result = djService.getQueueFingerprint(PARTY_CODE);

        assertThat(result).isEqualTo("0-0-0");
    }

    // ---- markSongAsPlayed: one conditional UPDATE (review 2026-10-14 W5) ----

    @Test
    void markSongAsPlayed_playsTheRequestOfThePartyNow() {
        Instant before = Instant.now();
        when(songRequestRepository.markPlayed(eq(1L), eq(PARTY_CODE), any(Instant.class))).thenReturn(1);

        djService.markSongAsPlayed(1L, PARTY_CODE);

        ArgumentCaptor<Instant> now = ArgumentCaptor.forClass(Instant.class);
        verify(songRequestRepository).markPlayed(eq(1L), eq(PARTY_CODE), now.capture());
        assertThat(now.getValue()).isBetween(before, Instant.now());
        verify(songRequestRepository, never()).save(any());
    }

    /** The dashboard reads the queue through a 3 s cache — a song that played leaves it at once. */
    @Test
    void markSongAsPlayed_evictsTheCachedDashboardQueueOfTheParty() {
        Cache dashboardQueue = mock(Cache.class);
        when(songRequestRepository.markPlayed(eq(1L), eq(PARTY_CODE), any(Instant.class))).thenReturn(1);
        when(cacheManager.getCache("dashboardQueue")).thenReturn(dashboardQueue);

        djService.markSongAsPlayed(1L, PARTY_CODE);

        verify(dashboardQueue).evict(PARTY_CODE);
    }

    /** Another party's request, one that is gone, or one no longer waiting (skipped, cleared, rejected): nothing changed. */
    @Test
    void markSongAsPlayed_changesNothingElse_whenTheUpdateFindsNoWaitingRequestOfTheParty() {
        when(songRequestRepository.markPlayed(eq(1L), eq(PARTY_CODE), any(Instant.class))).thenReturn(0);

        djService.markSongAsPlayed(1L, PARTY_CODE);

        verify(cacheManager, never()).getCache(any());
        verify(songRequestRepository, never()).save(any());
    }

    // ---- dismissSong: the DJ skips a waiting request (a requests-only party) ----

    @Test
    void dismissSong_skipsTheWaitingRequestOfTheParty_now_andRefreshesTheQueue() {
        ArgumentCaptor<Instant> skippedAt = ArgumentCaptor.forClass(Instant.class);
        when(songRequestRepository.skip(eq(5L), eq(PARTY_CODE), skippedAt.capture())).thenReturn(1);
        Cache queue = mock(Cache.class);
        when(cacheManager.getCache("dashboardQueue")).thenReturn(queue);

        djService.dismissSong(5L, PARTY_CODE);

        assertThat(skippedAt.getValue()).as("when it was skipped: the song stays out of the queue for a while from then")
                .isCloseTo(Instant.now(), org.assertj.core.api.Assertions.within(5, java.time.temporal.ChronoUnit.SECONDS));
        verify(songRequestRepository, never()).save(any());   // one conditional UPDATE (SongRequestVotesIT): the AI's comment stays
        verify(queue).evict(PARTY_CODE);
    }

    // ---- restoreSong ("Cofnij", "↩ Przywróć") ----

    @Test
    void restoreSong_putsTheRequestBackInTheQueue_andForgetsTheSkip() {
        SongRequestEntity song = SongRequestEntity.builder().id(5L).partyCode(PARTY_CODE).songName("Wilki - Baśka")
                .decision(DECISION_REJECTED).djComment("Klasyk wesel!").skippedAt(java.time.Instant.now()).votes(3).build();
        when(songRequestRepository.findById(5L)).thenReturn(Optional.of(song));
        Cache queue = mock(Cache.class);
        when(cacheManager.getCache("dashboardQueue")).thenReturn(queue);

        assertThat(djService.restoreSong(5L, PARTY_CODE).done()).isTrue();

        assertThat(song.getDecision()).isEqualTo(DECISION_ACCEPTED);
        assertThat(song.getSkippedAt()).isNull();
        assertThat(song.getDjComment()).as("the AI's comment, as before the skip").isEqualTo("Klasyk wesel!");
        assertThat(song.getVotes()).as("the guests' votes stay").isEqualTo(3);
        verify(songRequestRepository).lockRequests(SongRequestCommandService.lockKey(PARTY_CODE));
        verify(songRequestRepository).save(song);
        verify(queue).evict(PARTY_CODE);
    }

    /** A "Zagrane" by mistake (the owner, 2026-10-10): back in the queue, no longer played — the AI's duplicate rule reads the played. */
    @Test
    void restoreSong_putsAPlayedRequestBackInTheQueue_andItIsNoLongerPlayed() {
        SongRequestEntity song = SongRequestEntity.builder().id(5L).partyCode(PARTY_CODE).songName("Wilki - Baśka")
                .decision(DECISION_PLAYED).playedAt(java.time.Instant.now()).djComment("Klasyk wesel!").votes(3).tips(2).build();
        when(songRequestRepository.findById(5L)).thenReturn(Optional.of(song));
        Cache queue = mock(Cache.class);
        when(cacheManager.getCache("dashboardQueue")).thenReturn(queue);

        assertThat(djService.restoreSong(5L, PARTY_CODE).done()).isTrue();

        assertThat(song.getDecision()).isEqualTo(DECISION_ACCEPTED);
        assertThat(song.getPlayedAt()).isNull();
        assertThat(List.of(song.getDjComment(), song.getVotes(), song.getTips())).as("the comment, the votes and the tips stay")
                .containsExactly("Klasyk wesel!", 3, 2);
        verify(songRequestRepository).lockRequests(SongRequestCommandService.lockKey(PARTY_CODE));
        verify(songRequestRepository).save(song);
        verify(queue).evict(PARTY_CODE);
    }

    /** "✓ Przyjmij": what the AI rejected gets what an accepted request has; its refusal is not said to the next guest who asks for it. */
    @Test
    void restoreSong_takesARequestTheAiRejected_intoTheQueue() {
        SongRequestEntity song = SongRequestEntity.builder().id(5L).partyCode(PARTY_CODE).songName("Łobuzy & Akcent - Mandacik")
                .guestText("mandacik").decision(DECISION_REJECTED).djComment("Nie dziś").rejectReason(com.scan2play.model.RejectReason.OFF_VIBE).build();
        when(songRequestRepository.findById(5L)).thenReturn(Optional.of(song));
        when(songRequestRepository.findTop400ByPartyCodeAndDecisionInOrderByRequestedAtAsc(PARTY_CODE, List.of(DECISION_ACCEPTED)))
                .thenReturn(List.of());
        when(songRequestRepository.nextRequestNumber(PARTY_CODE)).thenReturn(28);

        assertThat(djService.restoreSong(5L, PARTY_CODE).done()).isTrue();

        assertThat(song.getDecision()).isEqualTo(DECISION_ACCEPTED);
        assertThat(song.getRequestNumber()).isEqualTo(28);
        assertThat(song.getTrackUrl()).startsWith("https://www.youtube.com/results?search_query=").contains("Mandacik");
        assertThat(song.getDjComment()).isNull();
        assertThat(song.getRejectReason()).isNull();
        verify(songRequestRepository).save(song);
    }

    /** What the app's cleanup cleared may be needed after all; it counts as the DJ's sign that the party goes on ({@code restoredAt}). */
    @Test
    void restoreSong_putsBackWhatTheAppCleared() {
        SongRequestEntity song = SongRequestEntity.builder().id(5L).partyCode(PARTY_CODE).songName("Wilki - Baśka").requestNumber(12)
                .decision(DECISION_REJECTED).djComment("Klasyk wesel!").clearedAt(java.time.Instant.now()).clearedByApp(true).votes(3).build();
        when(songRequestRepository.findById(5L)).thenReturn(Optional.of(song));

        assertThat(djService.restoreSong(5L, PARTY_CODE).done()).isTrue();

        assertThat(song.getDecision()).isEqualTo(DECISION_ACCEPTED);
        assertThat(song.getClearedAt()).isNull();
        assertThat(song.isClearedByApp()).isFalse();
        assertThat(song.getRestoredAt()).isCloseTo(java.time.Instant.now(), org.assertj.core.api.Assertions.within(5, java.time.temporal.ChronoUnit.SECONDS));
        assertThat(List.of(song.getDjComment(), song.getVotes(), song.getRequestNumber())).as("as it was before").containsExactly("Klasyk wesel!", 3, 12);
    }

    @Test
    void restoreSong_leavesAnotherPartysSong_aClearedOne_andASongThatWaitsAlready() {
        SongRequestEntity foreign = SongRequestEntity.builder().id(6L).partyCode("OTHER").songName("A")
                .decision(DECISION_REJECTED).skippedAt(java.time.Instant.now()).build();
        SongRequestEntity cleared = SongRequestEntity.builder().id(7L).partyCode(PARTY_CODE).songName("B")
                .decision(DECISION_REJECTED).clearedAt(java.time.Instant.now()).build();
        SongRequestEntity skipped = SongRequestEntity.builder().id(8L).partyCode(PARTY_CODE).songName("Wilki - Baśka")
                .decision(DECISION_REJECTED).skippedAt(java.time.Instant.now()).build();
        when(songRequestRepository.findById(6L)).thenReturn(Optional.of(foreign));
        when(songRequestRepository.findById(7L)).thenReturn(Optional.of(cleared));
        when(songRequestRepository.findById(8L)).thenReturn(Optional.of(skipped));
        when(songRequestRepository.findTop400ByPartyCodeAndDecisionInOrderByRequestedAtAsc(PARTY_CODE, List.of(DECISION_ACCEPTED)))
                .thenReturn(List.of(SongRequestEntity.builder().id(9L).songName("wilki baśka").decision(DECISION_ACCEPTED).build()));

        assertThat(djService.restoreSong(6L, PARTY_CODE).done()).isFalse();
        assertThat(djService.restoreSong(7L, PARTY_CODE).done()).isFalse();
        assertThat(djService.restoreSong(8L, PARTY_CODE).done()).isFalse();
        assertThat(djService.restoreSong(8L, PARTY_CODE).waiting().getId()).as("the DJ is told which one waits").isEqualTo(9L);
        assertThat(djService.restoreSong(6L, PARTY_CODE).waiting()).as("nothing of another party's queue").isNull();
        assertThat(djService.restoreSong(99L, PARTY_CODE).done()).as("gone").isFalse();

        assertThat(List.of(foreign, cleared, skipped)).extracting(SongRequestEntity::getDecision).containsOnly(DECISION_REJECTED);
        verify(songRequestRepository, never()).save(any());
    }

    @Test
    void clearQueue_rejectsTheOwnPartysWaitingRequests_underTheLock_markedClearedNow_andRefreshesTheQueue() {
        java.time.Instant before = java.time.Instant.now();
        when(songRequestRepository.rejectWaiting(eq(PARTY_CODE), any())).thenReturn(3);
        Cache queue = mock(Cache.class);
        when(cacheManager.getCache("dashboardQueue")).thenReturn(queue);

        assertThat(djService.clearQueue(PARTY_CODE)).isEqualTo(3);

        InOrder order = inOrder(songRequestRepository);
        order.verify(songRequestRepository).lockRequests(SongRequestCommandService.lockKey(PARTY_CODE));
        order.verify(songRequestRepository).rejectWaiting(eq(PARTY_CODE),
                argThat(clearedAt -> !clearedAt.isBefore(before) && !clearedAt.isAfter(java.time.Instant.now())));
        verify(queue).evict(PARTY_CODE);
    }

    @Test
    void clearHistory_deletesTheOwnPartysHistory_underTheLock_keepingTheSkipsThatStillKeepTheirSongOut() {
        when(songRequestRepository.deleteHistory(eq(PARTY_CODE), any())).thenReturn(12);
        Instant before = Instant.now();

        assertThat(djService.clearHistory(PARTY_CODE)).isEqualTo(12);

        ArgumentCaptor<Instant> skippedAfter = ArgumentCaptor.forClass(Instant.class);
        InOrder order = inOrder(songRequestRepository);
        order.verify(songRequestRepository).lockRequests(SongRequestCommandService.lockKey(PARTY_CODE));
        order.verify(songRequestRepository).deleteHistory(eq(PARTY_CODE), skippedAfter.capture());
        assertThat(skippedAfter.getValue()).as("a skip of the last 2 hours stays")
                .isBetween(before.minus(SongRequestCommandService.SKIP_REMEMBERED), Instant.now().minus(SongRequestCommandService.SKIP_REMEMBERED));
        verifyNoInteractions(cacheManager);   // the queue is not touched
        org.mockito.Mockito.verify(deckSetService).historyCleared(eq(PARTY_CODE), any());   // "Już leciało" starts again
    }

    @Test
    void dismissSong_thatSkipsNothing_leavesTheQueueAlone() {
        // another party's song, one that played, one skipped already: the UPDATE's condition matches no row (SongRequestVotesIT)
        when(songRequestRepository.skip(eq(6L), eq(PARTY_CODE), any())).thenReturn(0);

        djService.dismissSong(6L, PARTY_CODE);

        verify(songRequestRepository, never()).save(any());
        verifyNoInteractions(cacheManager);
    }

    // ---- countTip (V28) ----

    @Test
    void countTip_countsOrTakesBack_onTheDjsOwnSong_andRefreshesTheQueue() {
        org.springframework.cache.Cache cache = mock(org.springframework.cache.Cache.class);
        when(cacheManager.getCache(DjService.QUEUE_CACHE)).thenReturn(cache);
        when(songRequestRepository.addTip(5L, PARTY_CODE)).thenReturn(1);
        when(songRequestRepository.removeTip(5L, PARTY_CODE)).thenReturn(1);

        assertThat(djService.countTip(5L, PARTY_CODE, true)).isTrue();
        assertThat(djService.countTip(5L, PARTY_CODE, false)).isTrue();

        verify(cache, times(2)).evict(PARTY_CODE);
    }

    @Test
    void countTip_onAnotherPartysSong_changesNothing() {
        when(songRequestRepository.addTip(5L, PARTY_CODE)).thenReturn(0);

        assertThat(djService.countTip(5L, PARTY_CODE, true)).isFalse();

        verify(cacheManager, never()).getCache(any());
    }

    // ---- the DJ's library (V41) ----

    private static SongRequestEntity waiting(long id, String song) {
        return SongRequestEntity.builder().id(id).partyCode(PARTY_CODE).songName(song).decision(DECISION_ACCEPTED).build();
    }

    @Test
    void libraryMarks_sayForEachSong_whetherTheDjHasIt_withTheTracksTempo_inOneLookup() {
        when(libraryService.info(PARTY_CODE)).thenReturn(Optional.of(new DjLibraryService.Info(2, DjLibraryParser.Format.M3U, Instant.now(), null, true)));
        var have = com.scan2play.util.LibraryKey.of("Daft Punk - One More Time");
        var similar = com.scan2play.util.LibraryKey.of("Dżem - Baśka");
        var haveMatch = new DjLibraryService.Match(com.scan2play.model.LibraryMark.HAVE, new java.math.BigDecimal("122.00"), "5A");
        var similarMatch = new DjLibraryService.Match(com.scan2play.model.LibraryMark.SIMILAR, null, null);
        when(libraryService.matches(eq(PARTY_CODE), anyCollection())).thenReturn(java.util.Map.of(have, haveMatch, similar, similarMatch));

        var marks = djService.libraryMarksOf(PARTY_CODE, List.of(waiting(1, "Daft Punk - One More Time"), waiting(2, "Wilki - Baśka"),
                waiting(3, "Daft Punk - One More Time (Radio Edit)"), waiting(4, "Dżem - Baśka")));

        assertThat(marks).containsEntry(1L, haveMatch).containsEntry(3L, haveMatch).containsEntry(4L, similarMatch).hasSize(4);
        assertThat(marks.get(2L).mark()).as("a song the library has not").isEqualTo(com.scan2play.model.LibraryMark.MISSING);
        assertThat(marks.get(2L).bpm()).isNull();
        assertThat(marks.get(1L).bpmText()).as("the tempo as a DJ reads it").isEqualTo("122");
        verify(libraryService, times(1)).matches(eq(PARTY_CODE), anyCollection());
    }

    @Test
    void libraryMarks_areNone_withoutALibrary_orWithoutSongs() {
        when(libraryService.info(PARTY_CODE)).thenReturn(Optional.empty());

        assertThat(djService.libraryMarksOf(PARTY_CODE, List.of(waiting(1, "Wilki - Baśka")))).isEmpty();
        assertThat(djService.libraryMarksOf(PARTY_CODE, List.of())).isEmpty();
        verify(libraryService, never()).matches(anyString(), anyCollection());
    }
}
