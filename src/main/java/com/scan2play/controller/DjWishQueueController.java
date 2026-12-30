package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.LibraryMark;
import com.scan2play.model.PlanFeature;
import com.scan2play.model.StaffPermission;
import com.scan2play.model.WishVisibility;
import com.scan2play.service.DeckSetService;
import com.scan2play.service.EveningSummaryService;
import com.scan2play.service.EventPlanService;
import com.scan2play.service.PlanService;
import com.scan2play.service.SongRequestCommandService;
import com.scan2play.service.WishQueue;
import com.scan2play.service.WishService;
import com.scan2play.util.LibraryKey;
import com.scan2play.util.SongList;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.scan2play.controller.ViewAttributes.*;

/**
 * "Dodaj życzenia do kolejki" (V92): the panel's card on the event's evening. The wishes come when the DJ unfolds the card, not with the
 * page — the queue has changed since, and most evenings nobody opens them — and what the DJ ticks goes into the queue with its votes
 * ({@code SongRequestCommandService.addWishes}). Both answers are fragments that wishes-card.js puts into the card.
 * <p>
 * The queue's songs are on the guests' phones and the TV: the DJ sees the list before anything is added, the card says who will see the
 * songs, and a song only one guest wrote, or one the DJ hid from the guests, is never ticked beforehand. Pro, and both WISHES and QUEUE;
 * only an event of this evening.
 */
@Controller
@RequestMapping("/dj/wishes/{id}/queue")
@RequiredArgsConstructor
public class DjWishQueueController {

    /** The most wished songs ticked when the list opens… */
    static final int TICKED = 20;
    /** …each by at least this many guests: one guest's own words the DJ ticks themself. */
    static final int TICKED_FROM = 2;

    private final WishService wishService;
    private final DjSessionHelper sessionHelper;
    private final PlanService planService;
    private final SongRequestCommandService songRequestCommandService;
    private final DeckSetService deckSetService;
    private final EventPlanService eventPlanService;

    /**
     * Where a wish stands: to be added; waiting, with fewer votes than wishes (they can be raised) or with as many (nothing to do);
     * played or skipped this evening; played this evening by the DJ's program without a request — it may be added all the same: the
     * program also plays before the guests come.
     */
    public enum State { NEW, FEWER_VOTES, WAITING, OVER, PLAYED_BY_DECK }

    /**
     * One wish on the card; {@code blocked}: the hosts said "nie grać", {@code hidden}: it is hidden from the event's guests — neither is
     * ticked, but the DJ may tick it.
     */
    public record Row(String songName, int wrote, int votes, State state, boolean blocked, boolean hidden, boolean ticked) {

        public int wishes() {
            return wrote + votes;
        }

        public boolean canBeAdded() {
            return state != State.WAITING && state != State.OVER;
        }

        /** Whether it may be ticked with others at once; one not wanted, hidden or played already only by its own box. */
        public boolean goesWithTheRest() {
            return (state == State.NEW || state == State.FEWER_VOTES) && !blocked && !hidden;
        }

        private Row tickedBeforehand() {
            return new Row(songName, wrote, votes, state, blocked, hidden, true);
        }
    }

    @GetMapping
    public String list(@PathVariable long id, @RequestParam String partyCode, Model model, OAuth2AuthenticationToken authentication,
                       HttpSession session) {
        PartySettingsEntity party = partyOf(partyCode, authentication, session);
        Instant now = Instant.now();
        model.addAttribute(WISH_QUEUE_ROWS, rows(party, id, wishesOf(party, id, now), now));
        model.addAttribute(WISH_QUEUE_MAX, SongRequestCommandService.WISHES_AT_ONCE);
        return "fragments/wishes-queue :: list";
    }

    /**
     * The ticked songs, a field {@code song} each. Read from the whole form, not as a {@code List<String>}: Spring splits a single
     * value at its commas, and "Earth, Wind & Fire - September" ticked alone was no song of the event.
     */
    @PostMapping
    public String add(@PathVariable long id, @RequestParam String partyCode, @RequestParam MultiValueMap<String, String> form,
                      Model model, OAuth2AuthenticationToken authentication, HttpSession session) {
        PartySettingsEntity party = partyOf(partyCode, authentication, session);
        Instant now = Instant.now();
        List<WishService.Wish> wishes = wishesOf(party, id, now);
        // only the event's own wishes, with the votes it counted: the form cannot write anything else into the queue
        List<WishService.Wish> picked = WishQueue.named(wishes, form.getOrDefault("song", List.of()));
        model.addAttribute(WISH_QUEUE_ADDED, songRequestCommandService.addWishes(party.getPartyCode(), picked, now));
        model.addAttribute(WISH_QUEUE_SIZE, SongRequestCommandService.QUEUE_READ);
        model.addAttribute(WISH_QUEUE_LEFT, rows(party, id, wishes, now).stream().filter(Row::canBeAdded).count());
        return "fragments/wishes-queue :: done";
    }

    private PartySettingsEntity partyOf(String partyCode, OAuth2AuthenticationToken authentication, HttpSession session) {
        PartySettingsEntity party = sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session);
        sessionHelper.require(partyCode, StaffPermission.QUEUE, authentication, session);
        planService.require(party, PlanFeature.WISHES);
        return party;
    }

    /** The event's named wishes, each song once, the most wished first; 404 for another party's event or one of another evening. */
    private List<WishService.Wish> wishesOf(PartySettingsEntity party, long id, Instant now) {
        WishService.Event event = wishService.event(party.getPartyCode(), id)
                .filter(found -> found.date().equals(EveningSummaryService.eveningOf(now)))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return WishQueue.oneOfEachSong(wishService.namedWishes(event.id()));
    }

    private List<Row> rows(PartySettingsEntity party, long eventId, List<WishService.Wish> wishes, Instant now) {
        WishQueue queue = songRequestCommandService.wishQueue(party.getPartyCode(), now);
        List<LibraryKey> byTheDeck = deckSetService.playedSince(party.getPartyCode(),
                EveningSummaryService.startOf(EveningSummaryService.eveningOf(now)));
        SongList blocked = SongList.of(planService.asPlanned(party).getHostBlocked());
        // the event's own list too: the hosts wrote it with the plan, and it is the party's only once the DJ says so ("Użyj list na imprezie")
        SongList blockedAtTheEvent = SongList.of(eventPlanService.plan(eventId).blocked());
        // by the song, not the name: a duet is one song here, and hidden under either of its names it is hidden
        List<WishService.Wish> hidden = WishQueue.named(wishes, wishService.visibilities(eventId).entrySet().stream()
                .filter(seen -> seen.getValue() == WishVisibility.HIDDEN).map(Map.Entry::getKey).toList());
        List<Row> rows = new ArrayList<>();
        int ticked = 0;
        for (WishService.Wish wish : wishes) {
            boolean isBlocked = blocked.matches(wish.songName()) || blockedAtTheEvent.matches(wish.songName());
            Row row = new Row(wish.songName(), wish.wrote(), wish.votes(), stateOf(queue, byTheDeck, wish), isBlocked, hidden.contains(wish),
                    false);
            boolean tick = row.goesWithTheRest() && wish.wishes() >= TICKED_FROM && ticked < TICKED;
            ticked += tick ? 1 : 0;
            rows.add(tick ? row.tickedBeforehand() : row);
        }
        return rows;
    }

    private static State stateOf(WishQueue queue, List<LibraryKey> byTheDeck, WishService.Wish wish) {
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
