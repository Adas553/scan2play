package com.scan2play.service;

import com.scan2play.entity.SongRequestEntity;
import com.scan2play.repository.SongRequestRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static com.scan2play.service.SongRequestRetentionService.BATCH_SIZE;
import static com.scan2play.service.SongRequestRetentionService.MAX_BATCHES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class SongRequestRetentionServiceTest {

    @Mock
    private SongRequestRepository repository;

    @Mock
    private com.scan2play.repository.EveningSummaryRepository eveningSummaryRepository;

    @Mock
    private DeckSetService deckSetService;

    @InjectMocks
    private SongRequestRetentionService service;

    private static final Instant CUTOFF = java.time.LocalDateTime.of(2026, 8, 30, 4, 45).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant();

    @Test
    @DisplayName("requests are kept 30 days from requested_at (the privacy pages say the same)")
    void shouldKeepRequestsThirtyDays() {
        assertThat(SongRequestEntity.MAX_AGE_DAYS).isEqualTo(30);
    }

    @Test
    @DisplayName("the nightly run deletes what was requested more than 30 days ago — the cutoff is 30 days before now")
    void shouldPurgeWithACutoffThirtyDaysBack() {
        when(repository.deleteRequestedBefore(any(), eq(BATCH_SIZE))).thenReturn(0);
        Instant before = Instant.now();

        service.purgeStaleRequests();

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(repository).deleteRequestedBefore(cutoff.capture(), eq(BATCH_SIZE));
        assertThat(Duration.between(cutoff.getValue(), before.minus(30, ChronoUnit.DAYS)).abs()).isLessThan(Duration.ofMinutes(1));
    }

    @Test
    @DisplayName("one step failing does not keep the others from running (the privacy policy promises each)")
    void aFailingStep_doesNotStopTheOthers() {
        when(repository.deleteRequestedBefore(any(), eq(BATCH_SIZE))).thenThrow(new org.springframework.dao.QueryTimeoutException("busy"));
        when(deckSetService.deleteStartedBefore(any(), eq(BATCH_SIZE))).thenReturn(0);

        service.purgeStaleRequests();

        verify(deckSetService).deleteStartedBefore(any(), eq(BATCH_SIZE));
    }

    @Test
    @DisplayName("the nights' sets (V83) go 30 days after their songs, batch by batch as the requests")
    void theSets_arePurgedThirtyDaysBack_inBatches() {
        when(repository.deleteRequestedBefore(any(), eq(BATCH_SIZE))).thenReturn(0);
        when(deckSetService.deleteStartedBefore(any(), eq(BATCH_SIZE))).thenReturn(BATCH_SIZE, 7);
        Instant before = Instant.now();

        service.purgeStaleRequests();

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(deckSetService, org.mockito.Mockito.times(2)).deleteStartedBefore(cutoff.capture(), eq(BATCH_SIZE));
        assertThat(Duration.between(cutoff.getValue(), before.minus(30, ChronoUnit.DAYS)).abs()).isLessThan(Duration.ofMinutes(1));
    }

    @Test
    @DisplayName("when nothing is old enough one statement is run, and nothing else")
    void shouldStopAtOnce_whenNothingIsOld() {
        when(repository.deleteRequestedBefore(CUTOFF, BATCH_SIZE)).thenReturn(0);

        assertThat(service.purgeRequestedBefore(CUTOFF)).isZero();

        verify(repository, times(1)).deleteRequestedBefore(CUTOFF, BATCH_SIZE);
        verifyNoMoreInteractions(repository);
    }

    @Test
    @DisplayName("a backlog is deleted in batches, until one comes back short — every batch is a statement of its own")
    void shouldDeleteInBatchesUntilABatchIsShort() {
        when(repository.deleteRequestedBefore(CUTOFF, BATCH_SIZE)).thenReturn(BATCH_SIZE, BATCH_SIZE, 250);

        assertThat(service.purgeRequestedBefore(CUTOFF)).isEqualTo(2 * BATCH_SIZE + 250);

        verify(repository, times(3)).deleteRequestedBefore(CUTOFF, BATCH_SIZE);
    }

    @Test
    @DisplayName("exactly full last batch: one more statement finds nothing and ends the run")
    void shouldAskOnceMore_afterAFullBatch() {
        when(repository.deleteRequestedBefore(CUTOFF, BATCH_SIZE)).thenReturn(BATCH_SIZE, 0);

        assertThat(service.purgeRequestedBefore(CUTOFF)).isEqualTo(BATCH_SIZE);

        verify(repository, times(2)).deleteRequestedBefore(CUTOFF, BATCH_SIZE);
    }

    @Test
    @DisplayName("a run is bounded: at most MAX_BATCHES batches a night, the rest waits for the next night")
    void shouldStopAfterTheMaximumNumberOfBatches() {
        when(repository.deleteRequestedBefore(CUTOFF, BATCH_SIZE)).thenReturn(BATCH_SIZE);   // there is always more

        assertThat(service.purgeRequestedBefore(CUTOFF)).isEqualTo(MAX_BATCHES * BATCH_SIZE);

        verify(repository, times(MAX_BATCHES)).deleteRequestedBefore(CUTOFF, BATCH_SIZE);
    }

    @Test
    @DisplayName("the batches are small enough to be short transactions, and the bound is a couple of hundred thousand rows a night")
    void shouldHaveSensibleLimits() {
        assertThat(BATCH_SIZE).isBetween(100, 5000);
        assertThat((long) BATCH_SIZE * MAX_BATCHES).isBetween(50_000L, 1_000_000L);
    }

    /**
     * The queue is the party's 400 oldest waiting requests, and a DJ keeps one party code for every event — without "Wyczyść kolejkę"
     * last Saturday's requests hid tonight's. By how long the party has been quiet, not by each request's age: a list collected for days
     * before a party lost its oldest songs, the ones with the most votes ({@code SongRequestRepositoryIT} has the rules on a database).
     */
    @Test
    @DisplayName("the nightly run clears the queues of parties quiet for 48 hours, and the old requests past the 200 most wanted")
    void shouldClearTheQueuesOfQuietParties() {
        Instant before = Instant.now();

        service.clearOldWaitingRequests();

        ArgumentCaptor<Instant> quietSince = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Instant> dayAgo = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<Instant> clearedAt = ArgumentCaptor.forClass(Instant.class);
        verify(repository).clearQuietAndOverlongQueues(quietSince.capture(), dayAgo.capture(), eq(200), clearedAt.capture(),
                eq(EveningSummaryService.eveningOf(before)), eq(30));
        assertThat(Duration.between(quietSince.getValue(), before.minus(48, ChronoUnit.HOURS)).abs()).isLessThan(Duration.ofMinutes(1));
        assertThat(Duration.between(dayAgo.getValue(), before.minus(24, ChronoUnit.HOURS)).abs()).isLessThan(Duration.ofMinutes(1));
        assertThat(Duration.between(clearedAt.getValue(), before).abs()).isLessThan(Duration.ofMinutes(1));
    }

    @Test
    @DisplayName("the log says how many requests each party lost, and that the cleanup ran when none did")
    void shouldLogWhatEachPartyLost(CapturedOutput output) {
        when(repository.clearQuietAndOverlongQueues(any(), any(), anyInt(), any(), any(), anyInt()))
                .thenReturn(List.of(cleared("ABCDE", 96), cleared("FGHJK", 4))).thenReturn(List.of());

        service.clearOldWaitingRequests();
        service.clearOldWaitingRequests();

        assertThat(output).contains("Party [ABCDE]: 96 waiting request(s) cleared by the app", "Party [FGHJK]: 4 waiting",
                "Queue cleanup: 100 request(s) cleared", "Queue cleanup: 0 request(s) cleared");
    }

    private static SongRequestRepository.ClearedQueue cleared(String party, long requests) {
        return new SongRequestRepository.ClearedQueue() {
            @Override
            public String getPartyCode() {
                return party;
            }

            @Override
            public long getRequests() {
                return requests;
            }
        };
    }

    @Test
    @DisplayName("the clearing is a scheduled job of its own — every day at 04:40, before the purge")
    void shouldClearTheOldWaitingEveryNight() throws Exception {
        Scheduled scheduled = SongRequestRetentionService.class.getMethod("clearOldWaitingRequests").getAnnotation(Scheduled.class);

        assertThat(scheduled).isNotNull();
        assertThat(scheduled.cron()).isEqualTo("0 40 4 * * *");
        assertThat(scheduled.zone()).as("Polish time, not the server's UTC").isEqualTo("Europe/Warsaw");
    }

    @Test
    @DisplayName("it is a scheduled job — every day at 04:45")
    void shouldBeScheduledEveryNight() throws Exception {
        Scheduled scheduled = SongRequestRetentionService.class.getMethod("purgeStaleRequests").getAnnotation(Scheduled.class);

        assertThat(scheduled).isNotNull();
        assertThat(scheduled.cron()).isEqualTo("0 45 4 * * *");
        assertThat(scheduled.zone()).isEqualTo("Europe/Warsaw");
    }

    @Test
    @DisplayName("after a start both run as well — a night the app was down skips nothing")
    void shouldRunBothAtStart() throws Exception {
        EventListener listener = SongRequestRetentionService.class.getMethod("atStart").getAnnotation(EventListener.class);
        assertThat(listener).isNotNull();
        assertThat(listener.value()).containsExactly(ApplicationReadyEvent.class);
        when(repository.deleteRequestedBefore(any(), eq(BATCH_SIZE))).thenReturn(0);
        Instant before = Instant.now();

        service.atStart();

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(repository).clearQuietAndOverlongQueues(cutoff.capture(), any(), eq(200), any(), any(), anyInt());
        assertThat(Duration.between(cutoff.getValue(), before.minus(Duration.ofHours(48))).abs())
                .as("the night's own rule — a deploy clears no list still being collected").isLessThan(Duration.ofMinutes(1));
        verify(repository).deleteRequestedBefore(any(), eq(BATCH_SIZE));
    }

    @Test
    @DisplayName("a failure at start is logged, never stops the start, and the other cleanup still runs")
    void shouldNotStopTheStart_whenACleanupFails() {
        when(repository.clearQuietAndOverlongQueues(any(), any(), anyInt(), any(), any(), anyInt())).thenThrow(new IllegalStateException("database down"));
        when(repository.deleteRequestedBefore(any(), eq(BATCH_SIZE))).thenReturn(0);

        service.atStart();

        verify(repository).deleteRequestedBefore(any(), eq(BATCH_SIZE));
    }
}
