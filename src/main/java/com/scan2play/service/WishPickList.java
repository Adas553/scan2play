package com.scan2play.service;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.LibraryMark;
import com.scan2play.model.WishVisibility;
import com.scan2play.util.LibraryKey;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The guests' songs of this evening's events as the panel offers them for the queue (V92): each compared with what waits, was played or
 * skipped this evening, the ones the DJ picked ★ first. How many are left to choose is on the panel's card, so it is counted the same way
 * at the page's load and after songs were added.
 */
@Service
@RequiredArgsConstructor
public class WishPickList {

    /** With nothing picked ★: the most wished songs ticked when the list opens… */
    static final int TICKED = 20;
    /** …each by at least this many guests: one guest's own words the DJ ticks themself. */
    static final int TICKED_FROM = 2;

    private final WishService wishService;
    private final PlanService planService;
    private final SongRequestCommandService songRequestCommandService;
    private final DeckSetService deckSetService;
    private final EventPlanService eventPlanService;

    /**
     * Where a wish stands: to be added; waiting, with fewer votes than wishes (they can be raised) or with as many (nothing to do);
     * played or skipped this evening; played this evening by the DJ's program without a request — it may be added all the same: the
     * program also plays before the guests come.
     */
    public enum State {
        NEW, FEWER_VOTES, WAITING, OVER, PLAYED_BY_DECK;

        public boolean canBeAdded() {
            return this != WAITING && this != OVER;
        }
    }

    /**
     * One wish on the card; {@code blocked}: the hosts said "nie grać", {@code hidden}: it is hidden from the event's guests — neither is
     * ticked, but the DJ may tick it. {@code starred}: the DJ picked it for this evening before the party.
     */
    public record Row(String songName, int wrote, int votes, State state, boolean blocked, boolean hidden, boolean starred, boolean ticked) {

        public int wishes() {
            return wrote + votes;
        }

        public boolean canBeAdded() {
            return state.canBeAdded();
        }

        /** Whether it may be ticked with others at once; one not wanted, hidden or played already only by its own box. */
        public boolean goesWithTheRest() {
            return (state == State.NEW || state == State.FEWER_VOTES) && !blocked && !hidden;
        }

        private Row tickedBeforehand() {
            return new Row(songName, wrote, votes, state, blocked, hidden, starred, true);
        }
    }

    /** An event of this evening with songs of its guests, and how many of them may still be added to the queue. */
    public record Songs(long eventId, String name, int left) {
    }

    /** This evening's events that have songs to pick from, the first made first; asks nothing more on an evening without one. */
    public List<Songs> tonight(PartySettingsEntity party, Instant now) {
        List<WishService.Tonight> events = wishService.tonight(party.getPartyCode(), now);
        if (events.isEmpty()) {
            return List.of();
        }
        Evening evening = evening(party, now);
        return events.stream().map(event -> new Songs(event.eventId(), event.name(), (int) named(event.eventId()).stream()
                .filter(wish -> evening.stateOf(wish).canBeAdded()).count())).toList();
    }

    /** The event's named wishes, each song once, the most wished first; empty for another party's event or one of another evening. */
    public Optional<List<WishService.Wish>> wishes(PartySettingsEntity party, long eventId, Instant now) {
        return wishService.event(party.getPartyCode(), eventId)
                .filter(event -> event.date().equals(EveningSummaryService.eveningOf(now))).map(event -> named(event.id()));
    }

    /**
     * The wishes as the card lists them: the picked ones first. Those are ticked, and nothing else; with none picked, the most wished are.
     */
    public List<Row> rows(PartySettingsEntity party, long eventId, List<WishService.Wish> wishes, Instant now) {
        Evening evening = evening(party, now);
        EveningLists lists = EveningLists.of(planService.asPlanned(party), eventPlanService.plan(eventId));
        // by the song, not the name: a duet is one song here, and hidden under either of its names it is hidden
        List<WishService.Wish> hidden = WishQueue.named(wishes, wishService.visibilities(eventId).entrySet().stream()
                .filter(seen -> seen.getValue() == WishVisibility.HIDDEN).map(Map.Entry::getKey).toList());
        boolean picked = wishes.stream().anyMatch(WishService.Wish::starred);
        int most = picked ? SongRequestCommandService.WISHES_AT_ONCE : TICKED;
        List<Row> rows = new ArrayList<>();
        int ticked = 0;
        for (WishService.Wish wish : Stream.concat(wishes.stream().filter(WishService.Wish::starred),
                wishes.stream().filter(wish -> !wish.starred())).toList()) {
            Row row = new Row(wish.songName(), wish.wrote(), wish.votes(), evening.stateOf(wish), lists.blocks(wish.songName()),
                    hidden.contains(wish), wish.starred(), false);
            boolean tick = row.goesWithTheRest() && ticked < most && (picked ? wish.starred() : wish.wishes() >= TICKED_FROM);
            ticked += tick ? 1 : 0;
            rows.add(tick ? row.tickedBeforehand() : row);
        }
        return rows;
    }

    private List<WishService.Wish> named(long eventId) {
        return WishQueue.oneOfEachSong(wishService.namedWishes(eventId));
    }

    private Evening evening(PartySettingsEntity party, Instant now) {
        return new Evening(songRequestCommandService.wishQueue(party.getPartyCode(), now), deckSetService.playedSince(party.getPartyCode(),
                EveningSummaryService.startOf(EveningSummaryService.eveningOf(now))));
    }

    /** What the wishes are compared with: the party's requests of this evening, and what the DJ's program played. */
    private record Evening(WishQueue queue, List<LibraryKey> byTheDeck) {

        private State stateOf(WishService.Wish wish) {
            WishQueue.Song song = queue.find(wish.songName()).orElse(null);
            if (song != null && song.place() == WishQueue.Place.WAITING) {
                return song.votes() < wish.wishes() ? State.FEWER_VOTES : State.WAITING;
            }
            if (song != null && song.place() == WishQueue.Place.OVER) {
                return State.OVER;
            }
            return !byTheDeck.isEmpty() && wish.libraryKey().markIn(byTheDeck) == LibraryMark.HAVE ? State.PLAYED_BY_DECK : State.NEW;
        }
    }
}
