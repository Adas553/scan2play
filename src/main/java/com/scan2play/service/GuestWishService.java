package com.scan2play.service;

import com.scan2play.model.WishVisibility;
import com.scan2play.util.SongList;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * One guest at an event of "Życzenia przed imprezą" (V68): the songs they write, as many as the event lets, and — when its guests vote
 * (V94) — the others' songs with their 👍. A guest is one vote for a song, written or tapped: the DJ reads the number as so many guests.
 * <p>
 * {@code guest} is a random number their browser keeps until the event's day ({@code WishGuest}), null for a visitor without one: the wishes
 * are collected for weeks, and a guest comes back to the list. Without the cookie they are a new guest; against one person in a loop: the
 * event's number a guest ({@link WishService.Event#perGuest}), the address's limits ({@link GuestRequestLimiter}),
 * {@value WishService#MAX_WISHES} an event.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GuestWishService {

    /** How many of the guests' songs the page shows before "Pokaż pozostałe". */
    static final int SHOWN = 10;

    private final WishService wishService;
    private final WishCheck wishCheck;
    private final EventPlanService eventPlanService;
    private final GuestRequestLimiter guestRequestLimiter;

    /** The guests whose song the AI is looking at now, by guest and event. */
    private final Set<String> sending = ConcurrentHashMap.newKeySet();

    /** What became of a wish. */
    public sealed interface Written {
        /** Kept under this name; the visibility says whether the other guests see it. */
        record Kept(String songName, WishVisibility visibility) implements Written {

            /** The message that says when the other guests will see it; null for a song they see at once. */
            public String laterKey() {
                return switch (visibility) {
                    case SHOWN -> null;
                    case WAITING -> "wish.added.later";
                    // "once the DJ adds the artist" only to a song without one: the AI may refuse a named one too
                    case DJ_ONLY, HIDDEN -> WishService.hasArtistAndTitle(songName) ? "wish.added.dj_only" : "wish.added.dj";
                };
            }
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

    /**
     * The guests' list: the first {@value #SHOWN} songs, and the rest, folded on the page; {@code wrote} whether this guest wrote any —
     * a list without a song may be one whose songs the guests do not see (yet), theirs among them.
     */
    public record Songs(List<Row> shown, List<Row> more, boolean wrote) {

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
    public int left(WishService.Event event, String guest) {
        return Math.max(0, event.perGuest() - wishService.choices(event.id(), guest).written());
    }

    /**
     * A guest's wish. When the event's guests vote, the AI looks at it first — a second or two —: call it off the request's thread.
     *
     * @param event the event as it is now
     * @param clientIp the client address, read on the request's thread
     */
    public Written write(WishService.Event event, String typed, String guest, String clientIp, Locale locale) {
        if (!event.open(WishService.today())) {
            return new Written.Closed();
        }
        WishService.Choices chosen = wishService.choices(event.id(), guest);
        if (chosen.written() >= event.perGuest()) {
            return new Written.Refused("wish.note.per_guest", chosen.written());   // not the event's number: the DJ may have lowered it since
        }
        String song = WishService.tidySong(typed);
        if (song.isEmpty()) {
            return new Written.Refused("wish.note.empty");
        }
        Optional<Written> repeated = repeated(event, song, chosen);
        if (repeated.isPresent()) {
            return repeated.get();
        }
        Optional<Long> wait = guestRequestLimiter.tryAcquireWish(clientIp, event.token(), event.perGuest());
        if (wait.isPresent()) {
            return new Written.Refused("wish.note.too_many", GuestRequestService.waitText(wait.get()));
        }
        if (!event.guestsVote()) {
            return keep(event, song, WishVisibility.DJ_ONLY, guest);
        }
        // the AI takes a second or two: without this a guest's songs sent at once would each cost a check, however few of them they may write
        String sent = guest + ':' + event.id();
        if (!sending.add(sent)) {
            return new Written.Refused("wish.note.sending");
        }
        try {
            return writeForAll(event, song, chosen, guest, locale);
        } finally {
            sending.remove(sent);
        }
    }

    /** A wish the other guests will see: checked against the list before the AI is asked, and again under the name the AI gave it. */
    private Written writeForAll(WishService.Event event, String song, WishService.Choices chosen, String guest, Locale locale) {
        Optional<Written> known = known(event, song, chosen, guest);
        if (known.isPresent()) {
            return known.get();
        }
        if (event.full()) {
            return new Written.Refused("wish.note.full");   // no question to the AI about a wish there is no room for
        }
        Optional<WishCheck.Checked> checked = wishCheck.check(event, song, locale);
        if (checked.isEmpty()) {
            return new Written.NotASong(song);
        }
        String named = checked.get().songName();
        if (!named.equals(song)) {
            known = repeated(event, named, chosen).or(() -> known(event, named, chosen, guest));
            if (known.isPresent()) {
                return known.get();
            }
        }
        return keep(event, named, checked.get().visibility(), guest);
    }

    /**
     * Refused when the guest wrote the song before: counted again it would be one more guest to the DJ. The note names which of their
     * own it is: a live version or a remix is the same song here, which the guest would not guess.
     */
    private Optional<Written> repeated(WishService.Event event, String song, WishService.Choices chosen) {
        return WishQueue.sameAmong(chosen.wrote().values(), song, () -> wishService.namedWishes(event.id()))
                .map(same -> new Written.Refused("wish.note.repeated", same));
    }

    /**
     * Refused when the hosts asked not to play the song, or the guest gave it their 👍 before — also one the DJ hid since: written now it
     * would count the guest twice; the guest's 👍 when the guests' list has it already; else empty.
     */
    private Optional<Written> known(WishService.Event event, String song, WishService.Choices chosen, String guest) {
        if (eventPlanService.blockedSongs(event.id()).matches(song)) {
            return Optional.of(new Written.Refused("wish.note.blocked"));
        }
        Optional<String> voted = WishQueue.sameAmong(chosen.voted().values(), song, List::of);
        if (voted.isPresent()) {
            return Optional.of(new Written.Refused("wish.note.voted", voted.get()));
        }
        List<WishService.Shown> list = wishService.shown(event.id());
        Optional<WishService.Shown> listed = WishQueue.sameAmong(list.stream().map(WishService.Shown::songName).toList(), song, List::of)
                .flatMap(name -> list.stream().filter(one -> one.songName().equals(name)).findFirst());
        return listed.flatMap(one -> switch (wishService.wroteListed(event.id(), one.id(), guest)) {
            case COUNTED -> Optional.of(new Written.Voted(one.songName()));
            case OWN -> Optional.of(new Written.Refused("wish.note.repeated", one.songName()));
            case GONE -> Optional.empty();   // hidden by the DJ this very moment: a wish like any other
        });
    }

    /** What the event did with the wish; one it kept is the guest's from now on. */
    private Written keep(WishService.Event event, String song, WishVisibility visibility, String guest) {
        return switch (wishService.add(event.token(), song, visibility, guest)) {
            case ADDED -> {
                log.info("Wishes event {}: a guest's wish", event.id());
                yield new Written.Kept(song, visibility);
            }
            case FULL -> new Written.Refused("wish.note.full");
            case EMPTY -> new Written.Refused("wish.note.empty");
            case REPEATED -> new Written.Refused("wish.note.repeated", song);
            case ENOUGH -> new Written.Refused("wish.note.per_guest", event.perGuest());
            case CLOSED -> new Written.Closed();
        };
    }

    /**
     * The event's songs as this guest sees them: the ones the AI took for songs or the DJ showed, without the ones the hosts asked not to
     * play.
     */
    public Songs songsOf(WishService.Event event, String guest) {
        WishService.Choices chosen = wishService.choices(event.id(), guest);
        SongList blocked = eventPlanService.blockedSongs(event.id());
        List<Row> rows = wishService.shown(event.id()).stream().filter(song -> !blocked.matches(song.songName()))
                .map(song -> new Row(song.id(), song.songName(), song.votes(), chosen.wrote().containsKey(song.id()),
                        chosen.voted().containsKey(song.id()))).toList();
        int shown = Math.min(SHOWN, rows.size());
        return new Songs(rows.subList(0, shown), rows.subList(shown, rows.size()), chosen.written() > 0);
    }

    /** The guest's 👍 on a song of the list ({@code on}), or taken back. Never on their own song, whatever name the list has it under. */
    public Voted vote(WishService.Event event, long id, boolean on, String guest, String clientIp) {
        if (guestRequestLimiter.tryAcquireWishVote(clientIp, event.token()).isPresent()) {
            return Voted.TOO_MANY;
        }
        Optional<WishService.Shown> song = wishService.shown(event.id(), id)
                .filter(one -> !eventPlanService.blockedSongs(event.id()).matches(one.songName()));
        if (song.isEmpty()) {
            return Voted.GONE;
        }
        // by the name too: a duet by its other artist is a row of its own
        if (on && WishQueue.sameAmong(wishService.choices(event.id(), guest).wrote().values(), song.get().songName(), List::of).isPresent()) {
            return Voted.OWN;
        }
        return switch (wishService.vote(event.id(), id, on, guest)) {
            case COUNTED -> Voted.COUNTED;
            case OWN -> Voted.OWN;
            case GONE -> Voted.GONE;
        };
    }
}
