package com.scan2play.service;

import com.scan2play.entity.SongRequestEntity;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** What the panel's table shows of a queue longer than an evening's ({@link PanelQueue}). */
class PanelQueueTest {

    private static final Instant NOW = Instant.now();

    /** {@code count} waiting requests of one vote, the oldest first, a minute apart up to now: nobody waits a day. */
    private static List<SongRequestEntity> waiting(int count) {
        return new ArrayList<>(IntStream.rangeClosed(1, count).mapToObj(i -> SongRequestEntity.builder().id((long) i).songName("Song " + i)
                .decision("accepted").requestedAt(NOW.minusSeconds(60L * (count - i))).build()).toList());
    }

    @Test
    void anEveningsQueue_showsWhole() {
        List<SongRequestEntity> waiting = waiting(PanelQueue.SHOWN);

        PanelQueue queue = PanelQueue.of(waiting);

        assertThat(queue.shown()).isEqualTo(waiting);
        assertThat(queue.waiting()).isEqualTo(PanelQueue.SHOWN);
        assertThat(queue.partly()).isFalse();
    }

    /** The newest always show, whatever their votes; of the older ones the tipped and the most voted stay, in the queue's own order. */
    @Test
    void aLongerOne_showsTheNewest_andTheMostWantedOfTheOlder() {
        List<SongRequestEntity> waiting = waiting(430);
        waiting.get(0).setVotes(9);
        waiting.get(1).setTips(1);

        PanelQueue queue = PanelQueue.of(waiting);

        assertThat(queue.partly()).isTrue();
        assertThat(queue.waiting()).isEqualTo(430);
        List<Long> shown = queue.shown().stream().map(SongRequestEntity::getId).toList();
        assertThat(shown).hasSize(PanelQueue.SHOWN).isSorted().startsWith(1L, 2L).endsWith(429L, 430L);
        assertThat(shown).as("the oldest with one vote are the ones left out").doesNotContain(3L, 32L).contains(33L);
    }

    /** A request just sent must not be missing, however many older ones have more votes. */
    @Test
    void theNewest_showWithOneVote_besideAnyNumberOfMoreWantedOnes() {
        List<SongRequestEntity> waiting = waiting(600);
        waiting.subList(0, 550).forEach(song -> song.setVotes(5));

        assertThat(PanelQueue.of(waiting).shown()).containsAll(waiting.subList(550, 600));
    }

    /** One the DJ has just put back is old by its request: of those with as many votes it is the first to show. */
    @Test
    void aRequestJustPutBack_shows() {
        List<SongRequestEntity> waiting = waiting(600);
        waiting.get(4).setRestoredAt(NOW);

        assertThat(PanelQueue.of(waiting).shown()).contains(waiting.get(4)).doesNotContain(waiting.get(3));
    }

    /** The next night takes what waits, shown or not. */
    @Test
    void whatTheNextNightTakes_isCountedInTheWholeQueue() {
        List<SongRequestEntity> waiting = waiting(450);
        waiting.forEach(song -> song.setRequestedAt(song.getRequestedAt().minusSeconds(3 * 86_400)));

        assertThat(PanelQueue.of(waiting).goingTonight()).isEqualTo(450);
    }
}
