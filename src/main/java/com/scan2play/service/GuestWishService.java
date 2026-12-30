package com.scan2play.service;

import com.scan2play.model.WishVisibility;
import com.scan2play.util.SongList;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * One guest at an event of "Życzenia przed imprezą" (V68): the songs they write, as many as the event lets, and — when its guests vote
 * (V94) — the others' songs with their 👍. A guest is one vote for a song, written or tapped: the DJ reads the number as so many guests.
 * <p>
 * What is the guest's own is only in their session, gone with it. Against one person in a loop: the event's number a session
 * ({@link WishService.Event#perGuest}), the address's limits ({@link GuestRequestLimiter}), {@value WishService#MAX_WISHES} an event.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GuestWishService {

    /** How many of the guests' songs the page shows before "Pokaż pozostałe". */
    static final int SHOWN = 10;

    /** How many wishes this session wrote to the event of that id, by this + id. */
    public static final String SESSION_PREFIX = "s2p.wishes.";
    /** Which songs they are, as they are kept, by this + id. */
    private static final String SONGS_PREFIX = SESSION_PREFIX + "songs.";
    /** The guest's 👍, by this + id: every song a list has. */
    private static final String VOTES_PREFIX = SESSION_PREFIX + "votes.";

    private final WishService wishService;
    private final WishCheck wishCheck;
    private final EventPlanService eventPlanService;
    private final GuestRequestLimiter guestRequestLimiter;

    private final SessionVotes votes = new SessionVotes(VOTES_PREFIX, WishService.LIST_MAX);
    /** The guests whose song the AI is looking at now, by session and event. */
    private final Set<String> sending = ConcurrentHashMap.newKeySet();

    /** What became of a wish. */
    public sealed interface Written {
        /** Kept under this name; the visibility says whether the other guests see it. */
        record Kept(String songName, WishVisibility visibility) implements Written {
        }

        /** On the guests' list already: the guest's 👍 on it, none of their songs used. */
        record Voted(String songName) implements Written {
        }

        /** Not kept: the message says why. */
        record Refused(String messageKey, Object... args) implements Written {
        }

        /** Not kept: no song but an insult, a joke, a mood. The guest's words, to correct. */
        record NotASong(String typed) implements Written {
        }

        /** Not kept: the collecting has ended. */
        record Closed() implements Written {
        }
    }

    /** One song of the guests' list as this guest sees it: their own ({@code mine}) has their vote already. */
    public record Row(long id, String songName, int votes, boolean mine, boolean voted) {
    }

    /** The guests' list: the first {@value #SHOWN} songs, and the rest, folded on the page. */
    public record Songs(List<Row> shown, List<Row> more) {

        /** Whether there is a song the guest may give a 👍: the hint is shown only then. */
        public boolean votable() {
            return all().anyMatch(song -> !song.mine());
        }

        public Optional<Row> song(long id) {
            return all().filter(song -> song.id() == id).findFirst();
        }

        private Stream<Row> all() {
            return Stream.concat(shown.stream(), more.stream());
        }
    }

    /** What became of a 👍. */
    public enum Voted { COUNTED, OWN, GONE, TOO_MANY }

    /** How many songs the guest may still write; none below zero when the DJ lowered the number meanwhile. */
    public int left(WishService.Event event, HttpSession session) {
        return Math.max(0, event.perGuest() - written(session, event.id()));
    }

    /**
     * A guest's wish. When the event's guests vote, the AI looks at it first — a second or two —: call it off the request's thread.
     *
     * @param clientIp the client address, read on the request's thread
     */
    public Written write(WishService.Event event, String typed, HttpSession session, String clientIp, Locale locale) {
        int written = written(session, event.id());
        if (written >= event.perGuest()) {
            return new Written.Refused("wish.note.per_guest", written);   // not the event's number: the DJ may have lowered it since
        }
        String song = WishService.tidySong(typed);
        if (song.isEmpty()) {
            return new Written.Refused("wish.note.empty");
        }
        Optional<Written> repeated = repeated(event, song, session);
        if (repeated.isPresent()) {
            return repeated.get();
        }
        Optional<Long> wait = guestRequestLimiter.tryAcquireWish(clientIp, event.token(), event.perGuest());
        if (wait.isPresent()) {
            return new Written.Refused("wish.note.too_many", GuestRequestService.waitText(wait.get()));
        }
        if (!event.guestsVote()) {
            return keep(event, song, WishVisibility.DJ_ONLY, wishService.add(event.token(), song), session);
        }
        // the AI takes a second or two, and each request has its own copy of the session: without this a guest's songs sent at once
        // would all be counted as their first
        String guest = session.getId() + ':' + event.id();
        if (!sending.add(guest)) {
            return new Written.Refused("wish.note.sending");
        }
        try {
            return writeForAll(event, song, session, locale);
        } finally {
            sending.remove(guest);
        }
    }

    /** A wish the other guests will see: checked against the list before the AI is asked, and again under the name the AI gave it. */
    private Written writeForAll(WishService.Event event, String song, HttpSession session, Locale locale) {
        Optional<Written> known = known(event, song, session);
        if (known.isPresent()) {
            return known.get();
        }
        Optional<WishCheck.Checked> checked = wishCheck.check(event.id(), song, locale);
        if (checked.isEmpty()) {
            return new Written.NotASong(song);
        }
        String named = checked.get().songName();
        if (!named.equals(song)) {
            known = repeated(event, named, session).or(() -> known(event, named, session));
            if (known.isPresent()) {
                return known.get();
            }
        }
        WishVisibility visibility = checked.get().visibility();
        return keep(event, named, visibility, wishService.add(event.token(), named, visibility), session);
    }

    /**
     * Refused when the guest wrote the song before: counted again it would be one more guest to the DJ. The note names which of their
     * own it is: a live version or a remix is the same song here, which the guest would not guess.
     */
    private Optional<Written> repeated(WishService.Event event, String song, HttpSession session) {
        return WishQueue.sameAmong(songs(session, event.id()), song, () -> wishService.namedWishes(event.id()))
                .map(same -> new Written.Refused("wish.note.repeated", same));
    }

    /** Refused when the hosts asked not to play the song; the guest's 👍 when the guests' list has it already; else empty. */
    private Optional<Written> known(WishService.Event event, String song, HttpSession session) {
        SongList blocked = eventPlanService.blockedSongs(event.id());
        if (blocked.matches(song)) {
            return Optional.of(new Written.Refused("wish.note.blocked"));
        }
        List<WishService.Shown> list = wishService.shown(event.id());
        Optional<WishService.Shown> listed = WishQueue.sameAmong(list.stream().map(WishService.Shown::songName).toList(), song, List::of)
                .flatMap(name -> list.stream().filter(one -> one.songName().equals(name)).findFirst());
        return listed.flatMap(one -> switch (give(event, one.id(), session)) {
            case DONE -> Optional.of(new Written.Voted(one.songName()));
            case ALREADY -> Optional.of(new Written.Refused("wish.note.voted", one.songName()));
            case GONE -> Optional.empty();   // hidden by the DJ this very moment: a wish like any other
        });
    }

    /** What the event did with the wish; one it kept is the guest's from now on. */
    private Written keep(WishService.Event event, String song, WishVisibility visibility, WishService.Added added, HttpSession session) {
        return switch (added) {
            case ADDED -> {
                List<String> songs = songs(session, event.id());
                songs.add(song);
                session.setAttribute(SONGS_PREFIX + event.id(), songs);
                session.setAttribute(SESSION_PREFIX + event.id(), written(session, event.id()) + 1);
                log.info("Wishes event {}: a guest's wish", event.id());
                yield new Written.Kept(song, visibility);
            }
            case FULL -> new Written.Refused("wish.note.full");
            case EMPTY -> new Written.Refused("wish.note.empty");
            case CLOSED -> new Written.Closed();
        };
    }

    /**
     * The event's songs as this guest sees them: the ones the AI took for songs or the DJ showed, without the ones the hosts asked not to
     * play.
     *
     * @param session null for a visitor without one
     */
    public Songs songsOf(WishService.Event event, HttpSession session) {
        Set<String> own = session == null ? Set.of()
                : songs(session, event.id()).stream().map(WishService::keyOf).collect(Collectors.toSet());
        Set<Long> voted = session == null ? Set.of() : votes.of(session, place(event));
        SongList blocked = eventPlanService.blockedSongs(event.id());
        List<Row> rows = wishService.shown(event.id()).stream().filter(song -> !blocked.matches(song.songName()))
                .map(song -> new Row(song.id(), song.songName(), song.votes(), own.contains(song.key()), voted.contains(song.id()))).toList();
        int shown = Math.min(SHOWN, rows.size());
        return new Songs(rows.subList(0, shown), rows.subList(shown, rows.size()));
    }

    /** The guest's 👍 on a song of the list ({@code on}), or taken back. Never on their own song, whatever name the list has it under. */
    public Voted vote(WishService.Event event, long id, boolean on, HttpSession session, String clientIp) {
        if (guestRequestLimiter.tryAcquireWishVote(clientIp, event.token()).isPresent()) {
            return Voted.TOO_MANY;
        }
        Optional<WishService.Shown> song = wishService.shown(event.id(), id)
                .filter(one -> !eventPlanService.blockedSongs(event.id()).matches(one.songName()));
        if (song.isEmpty()) {
            return Voted.GONE;
        }
        if (on && WishQueue.sameAmong(songs(session, event.id()), song.get().songName(), List::of).isPresent()) {
            return Voted.OWN;
        }
        SessionVotes.Step step = on ? give(event, id, session)
                : votes.takeBack(session, place(event), id, () -> wishService.vote(event.id(), id, false));
        return step == SessionVotes.Step.GONE ? Voted.GONE : Voted.COUNTED;
    }

    private SessionVotes.Step give(WishService.Event event, long id, HttpSession session) {
        return votes.give(session, place(event), id, () -> wishService.vote(event.id(), id, true));
    }

    private static String place(WishService.Event event) {
        return String.valueOf(event.id());
    }

    /** How many wishes this session wrote to the event. */
    private static int written(HttpSession session, long eventId) {
        return session.getAttribute(SESSION_PREFIX + eventId) instanceof Integer count ? count : 0;
    }

    /** The songs this session wrote to the event, a list of its own to add to. */
    @SuppressWarnings("unchecked")
    private static List<String> songs(HttpSession session, long eventId) {
        List<String> kept = (List<String>) session.getAttribute(SONGS_PREFIX + eventId);
        return kept == null ? new ArrayList<>() : new ArrayList<>(kept);
    }
}
