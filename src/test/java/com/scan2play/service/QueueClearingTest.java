package com.scan2play.service;

import com.scan2play.entity.SongRequestEntity;
import com.scan2play.util.Times;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.scheduling.support.CronExpression;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** When the queue's clearing runs and what the panel says it will take. */
class QueueClearingTest {

    private static Instant at(String polishTime) {
        return LocalDateTime.parse(polishTime).atZone(Times.DISPLAY_ZONE).toInstant();
    }

    @ParameterizedTest(name = "at {0}: the last run {1}, the next {2}")
    @DisplayName("the night's runs around a moment, Polish time; the nights the clocks change too")
    @CsvSource({
            "2027-01-09T23:30:00, 2027-01-09T04:40:00, 2027-01-10T04:40:00",
            "2027-01-10T02:00:00, 2027-01-09T04:40:00, 2027-01-10T04:40:00",
            "2027-01-10T04:40:00, 2027-01-10T04:40:00, 2027-01-11T04:40:00",
            "2027-03-28T01:30:00, 2027-03-27T04:40:00, 2027-03-28T04:40:00",
            "2027-10-31T12:00:00, 2027-10-31T04:40:00, 2027-11-01T04:40:00",
    })
    void theRunsAround(String now, String last, String next) {
        assertThat(QueueClearing.last(at(now))).isEqualTo(at(last));
        assertThat(QueueClearing.next(at(now))).isEqualTo(at(next));
    }

    @Test
    @DisplayName("the hour the panel counts by is the schedule's")
    void theScheduleIsTheSameHour() {
        LocalDateTime evening = LocalDateTime.parse("2027-01-09T20:00:00");
        assertThat(CronExpression.parse(QueueClearing.CRON).next(evening)).isEqualTo(evening.toLocalDate().plusDays(1).atTime(QueueClearing.AT));
    }

    /** On the evening of a party nothing of it is counted; on the next one last night's is. */
    @Test
    @DisplayName("tonight goes what will have waited over 24 hours by then, from when the DJ put it back")
    void countsWhatTheNextNightTakes() {
        SongRequestEntity yesterday = request("2027-01-08T20:00:00", null);
        SongRequestEntity today = request("2027-01-09T04:41:00", null);
        SongRequestEntity putBack = request("2027-01-02T20:00:00", "2027-01-09T12:00:00");
        SongRequestEntity noTime = SongRequestEntity.builder().build();
        List<SongRequestEntity> waiting = List.of(yesterday, today, putBack, noTime);

        assertThat(QueueClearing.goingTonight(waiting, at("2027-01-08T23:00:00"))).isZero();
        assertThat(QueueClearing.goingTonight(waiting, at("2027-01-09T20:00:00"))).isEqualTo(1);
        assertThat(QueueClearing.goingTonight(waiting, at("2027-01-10T20:00:00"))).isEqualTo(3);
    }

    private static SongRequestEntity request(String came, String restored) {
        return SongRequestEntity.builder().requestedAt(at(came)).restoredAt(restored == null ? null : at(restored)).build();
    }
}
