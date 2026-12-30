package com.scan2play.service;

import com.scan2play.model.DjResponse;
import com.scan2play.model.WishVisibility;
import com.scan2play.util.SongNames;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Semaphore;

/**
 * The AI's look at a wish before the other guests see it (V94): whether it is a song at all, and which one. It judges nothing else —
 * not the style: the event is months away, and the DJ picks the songs. With the AI out of reach, {@value #AT_ONCE} guests waiting for it
 * already, or past an event's checks of the day ({@link GuestRequestLimiter#WISH_CHECKS_A_DAY}), the wish is kept for the DJ and the AI is
 * asked later ({@link #checkWaiting}).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class WishCheck {

    /**
     * How many guests' wishes the AI looks at together: a link read out to a whole room brings a hundred at once, and each waits for the AI
     * on a thread of its own ({@code WishController}). The ones over it wait their turn without their guest.
     */
    public static final int AT_ONCE = 20;
    /** How many waiting wishes one run asks about: one after another, at a second or two each, on a thread of the scheduler's two. */
    static final int CHECKED_AT_ONCE = 10;
    /** So many wishes in a row without an answer mean the AI is down, not that it has nothing to say about one of them. */
    static final int DOWN_AFTER = 2;
    private static final int EVERY_MINUTES = 2;
    /** The language the AI is asked in with no guest there: the song's name is the same in either. */
    private static final Locale LATER = Locale.forLanguageTag("pl");

    private final SongEvaluationService songEvaluationService;
    private final AiHealthMonitor aiHealthMonitor;
    private final GuestRequestLimiter guestRequestLimiter;
    private final WishService wishService;

    private final Semaphore asking = new Semaphore(AT_ONCE);

    /** A wish to keep: the song's name, and who may see it. */
    public record Checked(String songName, WishVisibility visibility) {
    }

    /**
     * What a guest wrote, as it is to be kept; empty for no song at all.
     *
     * @param song the guest's words as {@link WishService#tidySong} keeps them
     */
    public Optional<Checked> check(WishService.Event event, String song, Locale locale) {
        if (!asking.tryAcquire()) {
            return Optional.of(new Checked(song, WishVisibility.WAITING));
        }
        try {
            return ask(event, song, locale);
        } finally {
            asking.release();
        }
    }

    private Optional<Checked> ask(WishService.Event event, String song, Locale locale) {
        if (guestRequestLimiter.tryAcquireWishCheck(event.id(), event.partyCode()).isPresent()) {
            return Optional.of(new Checked(song, WishVisibility.WAITING));   // no outage: the AI's health is not touched
        }
        DjResponse answer = songEvaluationService.askWhatSong(song, locale);
        if (answer == null) {
            aiHealthMonitor.recordUnchecked();
            return Optional.of(new Checked(song, WishVisibility.WAITING));
        }
        aiHealthMonitor.recordAnswered();
        return checked(song, answer);
    }

    /**
     * The song as the AI named it, unless its answer is a guess: a line of the lyrics (it makes up an artist for those), or a name with
     * none of the guest's words in it. A song without an artist stays with the DJ, to check — and so does one the AI refused without
     * calling it a mood, which it is not asked to do.
     */
    static Optional<Checked> checked(String song, DjResponse answer) {
        if (answer.isMood()) {
            return Optional.empty();
        }
        String named = WishService.tidySong(answer.songName());
        boolean known = !answer.isLyrics() && WishService.hasArtistAndTitle(named) && !SongNames.sharesNoWord(song, named);
        String kept = known ? named : song;
        boolean shown = DjService.DECISION_ACCEPTED.equals(answer.decision()) && WishService.hasArtistAndTitle(kept);
        return Optional.of(new Checked(kept, shown ? WishVisibility.SHOWN : WishVisibility.DJ_ONLY));
    }

    /**
     * The wishes kept while the AI could not be asked, {@value #CHECKED_AT_ONCE} at a time. {@value #DOWN_AFTER} in a row without an answer
     * end the run: the AI is still down. One the AI never answers about is asked about less and less often, then no more
     * ({@link WishService#unanswered}). No guest waits for these, so a failure is not one more unchecked request to its health.
     */
    @Scheduled(fixedDelay = EVERY_MINUTES * 60_000L, initialDelay = EVERY_MINUTES * 60_000L)
    public void checkWaiting() {
        List<WishService.Waiting> waiting = wishService.waiting(CHECKED_AT_ONCE);
        Set<Long> usedUp = new HashSet<>();   // the events whose checks of the day are used, or their party's
        int settled = 0;
        int unanswered = 0;
        for (WishService.Waiting wish : waiting) {
            if (usedUp.contains(wish.eventId())) {
                continue;
            }
            Optional<Long> wait = guestRequestLimiter.tryAcquireWishCheck(wish.eventId(), wish.partyCode());
            if (wait.isPresent()) {
                usedUp.add(wish.eventId());
                wishService.askLater(wish.eventId(), wait.get());
                continue;
            }
            DjResponse answer = songEvaluationService.askWhatSong(wish.songName(), LATER);
            if (answer == null) {
                wishService.unanswered(wish);
                if (++unanswered == DOWN_AFTER) {
                    break;
                }
                continue;
            }
            unanswered = 0;
            aiHealthMonitor.recordAnswered();
            // no song at all: its guest is long gone, so it is hidden, for the DJ to see
            Checked checked = checked(wish.songName(), answer).orElse(new Checked(wish.songName(), WishVisibility.HIDDEN));
            wishService.settle(wish, checked.songName(), checked.visibility());
            settled++;
        }
        if (!waiting.isEmpty()) {
            log.info("Wishes: {} of {} that waited for the AI checked", settled, waiting.size());
        }
    }
}
