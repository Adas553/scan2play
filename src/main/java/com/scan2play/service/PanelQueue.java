package com.scan2play.service;

import com.scan2play.entity.SongRequestEntity;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The waiting requests as the DJ's panel shows them: at most {@link #SHOWN} rows, so that a list collected for days stays a page a phone can
 * hold. Past that the newest always show, and of the older ones those a guest paid for and those with the most votes: a request just sent
 * must not be missing, and a song with one vote from days ago is the one least missed. The line above the queue says how many wait in all.
 *
 * @param shown        the rows, the oldest first
 * @param waiting      how many requests wait
 * @param goingTonight how many of all of them the next night takes ({@link QueueClearing})
 */
public record PanelQueue(List<SongRequestEntity> shown, int waiting, long goingTonight) {

    /** As many as a party may send in a day ({@code guest.limit.per-party-daily-pro}): an evening's queue shows whole. */
    static final int SHOWN = 400;

    /** How many of them are the newest, whatever their votes. */
    static final int NEWEST = 100;

    private static final Comparator<SongRequestEntity> MOST_WANTED = Comparator.comparing((SongRequestEntity song) -> song.getTips() > 0)
            .thenComparingInt(SongRequestEntity::getVotes)
            .thenComparing(SongRequestEntity::waitsSince, Comparator.nullsFirst(Comparator.<Instant>naturalOrder())).reversed();

    /** @param waiting all of the party's waiting requests, the oldest first */
    public static PanelQueue of(List<SongRequestEntity> waiting) {
        return new PanelQueue(waiting.size() <= SHOWN ? waiting : shownOf(waiting), waiting.size(), QueueClearing.goingTonight(waiting));
    }

    private static List<SongRequestEntity> shownOf(List<SongRequestEntity> waiting) {
        int older = waiting.size() - NEWEST;
        Set<Long> shown = ids(waiting.subList(older, waiting.size()));
        shown.addAll(ids(waiting.subList(0, older).stream().sorted(MOST_WANTED).limit(SHOWN - NEWEST).toList()));
        return waiting.stream().filter(song -> shown.contains(song.getId())).toList();
    }

    private static Set<Long> ids(Collection<SongRequestEntity> songs) {
        return songs.stream().map(SongRequestEntity::getId).collect(Collectors.toCollection(HashSet::new));
    }

    /** Whether some of the waiting requests are not among the rows. */
    public boolean partly() {
        return waiting > shown.size();
    }
}
