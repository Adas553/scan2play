package com.scan2play.service;

import com.scan2play.entity.SongRequestEntity;
import com.scan2play.util.Times;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;

/**
 * When a waiting request leaves the queue by itself: the night's run ({@link SongRequestRetentionService#clearOldWaitingRequests}) takes
 * what has waited over {@link #KEPT}. The panel says so above the queue, and how many the next night takes ({@link #goingTonight}).
 */
public final class QueueClearing {

    /**
     * Longer than any evening and shorter than the gap to the next one. A DJ keeps one party code for every event: left in the queue, last
     * Saturday's requests stand above tonight's.
     */
    static final Duration KEPT = Duration.ofHours(24);

    /** The night's run, Polish time; {@link #CRON} is the same hour. */
    static final LocalTime AT = LocalTime.of(4, 40);

    static final String CRON = "0 40 4 * * *";

    private QueueClearing() {
    }

    /** The night's run after {@code now}. */
    public static Instant next(Instant now) {
        LocalDate today = now.atZone(Times.DISPLAY_ZONE).toLocalDate();
        Instant todays = runOf(today);
        return todays.isAfter(now) ? todays : runOf(today.plusDays(1));
    }

    /** The latest night's run, at {@code now} or before it. */
    static Instant last(Instant now) {
        LocalDate today = now.atZone(Times.DISPLAY_ZONE).toLocalDate();
        Instant todays = runOf(today);
        return todays.isAfter(now) ? runOf(today.minusDays(1)) : todays;
    }

    private static Instant runOf(LocalDate day) {
        return day.atTime(AT).atZone(Times.DISPLAY_ZONE).toInstant();
    }

    /** The next night takes what has waited since before this moment. */
    static Instant cutoff(Instant now) {
        return next(now).minus(KEPT);
    }

    /** How many of the {@code waiting} requests the next night takes off the queue. */
    public static long goingTonight(Collection<SongRequestEntity> waiting) {
        return goingTonight(waiting, Instant.now());
    }

    static long goingTonight(Collection<SongRequestEntity> waiting, Instant now) {
        Instant cutoff = cutoff(now);
        return waiting.stream().map(SongRequestEntity::waitsSince).filter(since -> since != null && since.isBefore(cutoff)).count();
    }
}
