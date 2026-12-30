package com.scan2play.service;

import com.scan2play.repository.SongRequestRepository;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Set;

/**
 * A guest's 👍 on a waiting song in the list of the party page (the owner, 2026-10-08): one vote per song, as many songs as the guest
 * likes, taken back with a second tap. The guest's own request is already their vote (no 👍 on it). The votes go to the same
 * {@code votes} as a second request for the song — the DJ's "Głosy" column and the guests' "🔥 Najwięcej głosów".
 * <p>
 * Which songs a guest gave their 👍: {@link SessionVotes}; {@link GuestRequestLimiter#tryAcquireVote} bounds what one network can do.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GuestVoteService {

    /** How many of a guest's 👍 the session remembers per party (the newest ones). */
    static final int MY_VOTES_KEPT = 100;

    /** The session attribute of the guest's 👍 at a party, followed by the party code. */
    private static final String MY_VOTES_PREFIX = "myVotes_";

    public enum Result {
        /** The 👍 counts (now, or it did already). */
        COUNTED,
        /** The 👍 was taken back (or there was none). */
        TAKEN_BACK,
        /** The song no longer waits — the DJ played or skipped it: nothing changed. */
        GONE
    }

    private final SongRequestRepository songRequestRepository;
    private final DjService djService;

    private final SessionVotes votes = new SessionVotes(MY_VOTES_PREFIX, MY_VOTES_KEPT);

    /** The waiting songs this guest gave their 👍 at the party (as far as the server remembers). */
    public Set<Long> myVotes(HttpSession session, String partyCode) {
        return votes.of(session, partyCode);
    }

    /**
     * The guest's 👍 on the waiting song {@code requestId} of the party. A second 👍 on the same song changes nothing. The caller
     * leaves out the guest's own requests (they are their vote already).
     */
    public Result vote(HttpSession session, String partyCode, long requestId) {
        SessionVotes.Step step = votes.give(session, partyCode, requestId,
                () -> songRequestRepository.addGuestVote(requestId, partyCode) != 0);
        if (step == SessionVotes.Step.DONE) {
            djService.refreshQueue(partyCode);
            log.info("Party [{}]: a guest's 👍 on request {}", partyCode, requestId);
        }
        return step == SessionVotes.Step.GONE ? Result.GONE : Result.COUNTED;
    }

    /**
     * The guest takes their 👍 on {@code requestId} back. Nothing to take back (no 👍 of theirs) changes nothing. A song the DJ played
     * or skipped meanwhile keeps the vote ({@code removeGuestVote} changes only a waiting one), and so does the guest: "↩ Przywróć"
     * puts the song back with it, and the guest's 👍 shows and can be taken back.
     */
    public Result takeBack(HttpSession session, String partyCode, long requestId) {
        SessionVotes.Step step = votes.takeBack(session, partyCode, requestId,
                () -> songRequestRepository.removeGuestVote(requestId, partyCode) != 0);
        if (step == SessionVotes.Step.DONE) {
            djService.refreshQueue(partyCode);
        }
        return step == SessionVotes.Step.GONE ? Result.GONE : Result.TAKEN_BACK;
    }

    /**
     * The guest's 👍 at the party forgotten in the same session — they stay on the songs, the next guest may give their own: the end
     * of a guest's turn at the venue's kiosk (V56) in a session that is kept (a DJ logged in in that browser).
     */
    public void forget(HttpSession session, String partyCode) {
        votes.forget(session, partyCode);
    }
}
