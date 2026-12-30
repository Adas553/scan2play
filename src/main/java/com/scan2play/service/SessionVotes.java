package com.scan2play.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.http.HttpSession;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Which songs each guest gave their 👍, per place — a party, an event of wishes: one vote a song, taken back with a second tap.
 * <p>
 * Kept twice: in memory, by session id — the check and the vote are one atomic step there, so two quick taps (or two tabs) count once —
 * and in the session, so that it outlives a deploy (the sessions are in the database; after a restart the memory starts from the
 * session). A guest who drops the cookie is a new guest: a vote is a hint for the DJ, not an election; {@link GuestRequestLimiter}
 * bounds what one network can do.
 */
final class SessionVotes {

    enum Step {
        /** Counted, or taken back, now. */
        DONE,
        /** It was so already: nothing changed. */
        ALREADY,
        /** The song takes no votes any more: nothing changed. */
        GONE
    }

    private final String attributePrefix;
    private final int kept;
    /** The guest's 👍 per place, by session id and place: the songs' ids. */
    private final Cache<String, Set<Long>> votes = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofHours(24))
            .maximumSize(100_000)
            .build();

    /**
     * @param attributePrefix the session attribute of a guest's 👍, followed by the place
     * @param kept            how many the session remembers per place, the newest ones: an old 👍 forgotten can only be given again
     */
    SessionVotes(String attributePrefix, int kept) {
        this.attributePrefix = attributePrefix;
        this.kept = kept;
    }

    /** The songs this guest gave their 👍 at the place (as far as the server remembers). */
    Set<Long> of(HttpSession session, String place) {
        Set<Long> known = votes.getIfPresent(key(session.getId(), place));
        return known != null ? Set.copyOf(known) : Set.copyOf(remembered(session, place));
    }

    /** The guest's 👍 on the song {@code id}; {@code count} counts it on the song, false when the song takes none any more. */
    Step give(HttpSession session, String place, long id, BooleanSupplier count) {
        return change(session, place, ids -> {
            if (ids.contains(id)) {
                return Step.ALREADY;
            }
            if (!count.getAsBoolean()) {
                return Step.GONE;
            }
            ids.add(id);
            return Step.DONE;
        });
    }

    /**
     * The guest's 👍 on the song {@code id} taken back; {@code uncount} takes it off the song. A song that takes no votes any more keeps
     * the vote, so the guest keeps it too: were it forgotten, the guest could give a second one when the song is back.
     */
    Step takeBack(HttpSession session, String place, long id, BooleanSupplier uncount) {
        return change(session, place, ids -> {
            if (!ids.contains(id)) {
                return Step.ALREADY;
            }
            if (!uncount.getAsBoolean()) {
                return Step.GONE;
            }
            ids.remove(id);
            return Step.DONE;
        });
    }

    /** The guest's 👍 at the place forgotten; they stay on the songs. */
    void forget(HttpSession session, String place) {
        votes.invalidate(key(session.getId(), place));
        session.removeAttribute(attributePrefix + place);
    }

    /** What a tap does to the guest's songs, in the atomic step: a second tap of the same guest waits for this one, then finds it done. */
    private interface Change {
        Step to(Set<Long> ids);
    }

    private Step change(HttpSession session, String place, Change change) {
        Step[] step = new Step[1];
        Set<Long> after = votes.asMap().compute(key(session.getId(), place), (key, known) -> {
            Set<Long> ids = new LinkedHashSet<>(known != null ? known : remembered(session, place));
            step[0] = change.to(ids);
            return newest(ids);
        });
        if (step[0] == Step.DONE) {
            // no lock here: with Spring Session JDBC each request writes its own copy back; the memory above decides, the session only
            // seeds it after a restart
            session.setAttribute(attributePrefix + place, new ArrayList<>(after));
        }
        return step[0];
    }

    private Set<Long> newest(Set<Long> ids) {
        if (ids.size() <= kept) {
            return ids;
        }
        List<Long> list = new ArrayList<>(ids);
        return new LinkedHashSet<>(list.subList(list.size() - kept, list.size()));
    }

    @SuppressWarnings("unchecked")
    private List<Long> remembered(HttpSession session, String place) {
        List<Long> ids = (List<Long>) session.getAttribute(attributePrefix + place);
        return ids == null ? List.of() : ids;
    }

    private static String key(String sessionId, String place) {
        return sessionId + ':' + place;
    }
}
