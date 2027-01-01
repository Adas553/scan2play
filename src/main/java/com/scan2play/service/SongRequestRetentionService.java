package com.scan2play.service;

import com.scan2play.entity.SongRequestEntity;
import com.scan2play.repository.EveningSummaryRepository;
import com.scan2play.repository.SongRequestRepository;
import com.scan2play.util.Times;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Deletes the guests' song requests {@value SongRequestEntity#MAX_AGE_DAYS} days after they were made — the retention the
 * privacy pages promise (the requests hold what guests typed; a party's history needs no more than a month).
 * <p>
 * The purge is counted from {@code requested_at} (the table has no other date) and is bounded: it deletes in batches of
 * {@value #BATCH_SIZE}, each in its own transaction, and at most {@value #MAX_BATCHES} batches a night — the rest waits for
 * the next night. So the first run over a long backlog cannot hold locks for long or run for ever.
 * <p>
 * It also removes the DJ history for good (played and rejected requests are the same rows), which is why that history reaches
 * back 30 days at most. What the evening summary needs of a deleted request goes to {@code evening_song} in the same statement
 * (V61, {@code SongRequestRepository.KEEP_FOR_THE_SUMMARY}); those songs, the evenings' titles and their hosts' links are deleted
 * {@value #SUMMARY_MONTHS} months after the evening, the same way. The nights' sets of the DJs' programs (V83) go after
 * {@value DeckSetService#KEPT_DAYS} days, as the requests.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SongRequestRetentionService {

    /** Rows per DELETE: one short transaction each. */
    static final int BATCH_SIZE = 1000;

    /** Batches per run: at most {@code BATCH_SIZE * MAX_BATCHES} rows a night (200 000), the rest goes the next night. */
    static final int MAX_BATCHES = 200;

    /** How long the evening summary keeps an evening's songs, its title and its link (V61): a year of parties and a month more. */
    static final int SUMMARY_MONTHS = 13;

    /**
     * A party nobody asked for a song at for this long is over, and what still waits there is not the next one's. Two days: a list
     * collected before a party may have a day without a request, and losing it is worse than last night's requests seen again —
     * "Wyczyść kolejkę" takes those away with one click.
     */
    static final Duration QUIET = Duration.ofHours(48);

    /** Waiting longer than this, a request counts to {@link #OLD_KEPT}: never one of this evening's. */
    static final Duration OLD = Duration.ofHours(24);

    /**
     * How many requests older than {@link #OLD} stay in the queue of a party that goes on, those with the most votes: the panel shows
     * the 400 oldest waiting, so a list collected for weeks would leave no place for the evening's own.
     */
    static final int OLD_KEPT = 200;

    /**
     * How far ahead a party's date (a planned open or close, an event) keeps what was collected for it, however quiet the party is: as long
     * as a request lives — one made now is gone by a later date.
     */
    static final int DATE_AHEAD_DAYS = SongRequestEntity.MAX_AGE_DAYS;

    private final SongRequestRepository songRequestRepository;
    private final EveningSummaryRepository eveningSummaryRepository;
    private final DeckSetService deckSetService;

    /**
     * Both cleanups after a start as well: a night the app was down at 04:40 (a deploy, a crash, a sleeping service) would leave
     * the old requests a day longer. By the same rules as at night, so a deploy clears nothing of a list still being collected. A failure
     * is logged and never stops the start; the night tries again.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void atStart() {
        runAtStart("Queue cleanup", this::clearOldWaitingRequests);
        runAtStart("Song request cleanup", this::purgeStaleRequests);
    }

    private static void runAtStart(String what, Runnable cleanup) {
        try {
            cleanup.run();
        } catch (RuntimeException e) {
            log.warn("{} at start failed, the night's run tries again", what, e);
        }
    }

    /**
     * Clears the queue of a party that has been {@link #QUIET}, and of one that goes on the old requests past the {@link #OLD_KEPT} most
     * wanted — as "Wyczyść kolejkę" does: rejected, cleared, kept in the history, which says the app did it and has "↩ Przywróć". A quiet
     * party with a date ahead ({@link #DATE_AHEAD_DAYS}) loses only what is left of the party before. The queue is the party's 400
     * oldest waiting requests and a DJ keeps one party code for every event, so without "Wyczyść kolejkę" last Saturday's requests stood
     * above tonight's and, past 400, hid them (and a song asked for again among the hidden ones became a second row). Runs daily at
     * 04:40, before the purge.
     */
    @Scheduled(cron = "0 40 4 * * *", zone = Times.SCHEDULE_ZONE)
    public void clearOldWaitingRequests() {
        Instant now = Instant.now();
        long cleared = 0;
        for (SongRequestRepository.ClearedQueue queue : songRequestRepository.clearQuietAndOverlongQueues(now.minus(QUIET), now.minus(OLD),
                OLD_KEPT, now, EveningSummaryService.eveningOf(now), DATE_AHEAD_DAYS)) {
            log.info("Party [{}]: {} waiting request(s) cleared by the app", queue.getPartyCode(), queue.getRequests());
            cleared += queue.getRequests();
        }
        // a line also for none: the log shows that the cleanup ran
        log.info("Queue cleanup: {} request(s) cleared from the queues of parties quiet for {} h or with more than {} waiting over {} h",
                cleared, QUIET.toHours(), OLD_KEPT, OLD.toHours());
    }

    /** Runs daily at 04:45. */
    @Scheduled(cron = "0 45 4 * * *", zone = Times.SCHEDULE_ZONE)
    public void purgeStaleRequests() {
        // each on its own: one failing (the database busy, a lock) must not keep the others' promises of the privacy policy
        step("requests", () -> purgeRequestedBefore(Instant.now().minus(SongRequestEntity.MAX_AGE_DAYS, ChronoUnit.DAYS)));
        step("summaries", () -> purgeSummariesBefore(LocalDate.now(Times.DISPLAY_ZONE).minusMonths(SUMMARY_MONTHS)));
        step("sets", () -> purgeSetsBefore(Instant.now().minus(DeckSetService.KEPT_DAYS, ChronoUnit.DAYS)));
    }

    private static void step(String what, Runnable purge) {
        try {
            purge.run();
        } catch (RuntimeException e) {
            log.error("Cleanup of the {} failed, tried again tomorrow night: {}", what, e.toString());
        }
    }

    /**
     * Deletes the nights' sets (V83, {@link DeckSetService}) of songs that started before {@code cutoff}, batch by batch as the
     * requests: the set is kept as long as the requests it is shown with.
     *
     * @return how many songs were deleted
     */
    int purgeSetsBefore(Instant cutoff) {
        int deleted = 0;
        for (int batch = 0; batch < MAX_BATCHES; batch++) {
            int n = deckSetService.deleteStartedBefore(cutoff, BATCH_SIZE);
            deleted += n;
            if (n < BATCH_SIZE) {
                break;
            }
        }
        // a line also for none: the privacy policy promises the 30 days
        log.info("Set cleanup: deleted {} song(s) of the DJs' sets played more than {} days ago", deleted, DeckSetService.KEPT_DAYS);
        return deleted;
    }

    /**
     * Deletes the evenings' kept songs (V61) asked for before the evening of {@code before} starts (6:00 Polish time), batch by batch as the requests,
     * and the evenings' titles and links of before it.
     *
     * @return how many songs were deleted
     */
    int purgeSummariesBefore(LocalDate before) {
        // the evening of `before` starts at 6:00: what is earlier that night belongs to the evening before, purged with its title
        Instant cutoff = EveningSummaryService.startOf(before);
        int deleted = 0;
        for (int batch = 0; batch < MAX_BATCHES; batch++) {
            int n = eveningSummaryRepository.deleteSongsRequestedBefore(cutoff, BATCH_SIZE);
            deleted += n;
            if (n < BATCH_SIZE) {
                break;
            }
        }
        int evenings = eveningSummaryRepository.deleteEveningsBefore(before);
        eveningSummaryRepository.deleteRefusalsBefore(before);   // the counts of the requests refused before the AI (V63)
        log.info("Evening summary cleanup: deleted {} song(s) and {} evening(s) of before {}", deleted, evenings, before);
        return deleted;
    }

    /**
     * Deletes the requests made before {@code cutoff}, batch by batch.
     *
     * @return how many were deleted
     */
    int purgeRequestedBefore(Instant cutoff) {
        int deleted = 0;
        for (int batch = 0; batch < MAX_BATCHES; batch++) {
            int n = songRequestRepository.deleteRequestedBefore(cutoff, BATCH_SIZE);
            deleted += n;
            if (n < BATCH_SIZE) {
                break;   // nothing older is left
            }
        }
        // a line also for none: the log shows that the 30-day purge the privacy policy promises ran
        log.info("Song request cleanup: deleted {} request(s) made more than {} days ago", deleted, SongRequestEntity.MAX_AGE_DAYS);
        return deleted;
    }
}
