package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.GuestTheme;
import com.scan2play.model.LibraryMark;
import com.scan2play.model.PlanFeature;
import com.scan2play.model.StaffPermission;
import com.scan2play.model.WishVisibility;
import com.scan2play.service.DjLibraryService;
import com.scan2play.service.DjService;
import com.scan2play.service.EventPlanService;
import com.scan2play.service.PartySettingsCommandService;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.PlanService;
import com.scan2play.service.WishService;
import com.scan2play.util.LibraryKey;
import com.scan2play.util.SongList;
import com.scan2play.util.Texts;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.scan2play.controller.ViewAttributes.*;

/**
 * The DJ's page of "Życzenia przed imprezą" (V68, Pro; whoever has the permission WISHES): the party's events, each with its guests'
 * link to send or print as an invitation ({@code /dj/qr-print?wish=}), and the wishes of the one opened — counted, the most wished
 * first, each marked by the DJ's library when there is one — with "⭐ Do „Koniecznie zagrać”", which adds it to the hosts' wish
 * list (V29): the list the AI lets through and the queue marks. A full page load after each form, the page back where it was
 * (scroll-restore.js), what was done said at the bottom of the screen.
 * <p>
 * Without Pro the page offers it: no event is made and the guests' links open nothing ({@link WishController}); an event made before
 * may still be deleted.
 */
@Controller
@RequestMapping("/dj/wishes")
@RequiredArgsConstructor
@Slf4j
public class DjWishesController {

    /** "⭐ Dodaj najczęstsze": the most wished songs at once. */
    public static final int TOP = 10;
    /**
     * The songs listed at first, the most wished first; "Pokaż więcej" shows {@value #STEP} more each time (wishes-list.js) — the page
     * grows, no box scrolls on its own (a scroll in a scroll on a phone, and a "⭐" loads the page again).
     */
    public static final int SHOWN = 10;
    public static final int STEP = 10;

    /** What {@link #done} says of a form that changed nothing: a warning, which stays on the page until it is read. */
    public static final Set<String> REFUSALS = Set.of("invalid", "too_many", "too_many_kept", "reopen_too_many", "must_play_full",
            "correct_not_named", "check_gone", "details_invalid", "details_too_many");

    private final WishService wishService;
    private final DjSessionHelper sessionHelper;
    private final PlanService planService;
    private final DjService djService;
    private final DjLibraryService djLibraryService;
    private final PartySettingsCommandService partySettingsCommandService;
    private final MessageSource messageSource;
    /** "Plan imprezy" (V77): which events have a plan, on the list of events. */
    private final EventPlanService eventPlanService;

    @Value("${scan2play.guest-url}")
    private String rawBaseUrl;

    /**
     * One song of the event as the page lists it: how many wrote it and how many gave it a 👍 — a guest's own idea says more than a tap on
     * a list —, the library's mark (null without a library), whether it is on "⭐" already, who sees it, whether the hosts asked not to
     * play it — the guests do not see it then either —, and the message that says why it is not for the guests ({@link #noteOf}).
     */
    public record Row(String songName, int wrote, int votes, LibraryMark mark, String bpm, String tonality, boolean wanted,
                      WishVisibility visibility, boolean blocked, String note) {

        public int wishes() {
            return wrote + votes;
        }
    }

    /** The page: the events, and the one {@code event} names opened with its wishes. */
    @GetMapping
    public String page(@RequestParam(required = false) String party, @RequestParam(required = false) Long event, Model model,
                       OAuth2AuthenticationToken authentication, HttpSession session) {
        PartyStaffService.Access access = sessionHelper.access(party, authentication, session);
        PartySettingsEntity settings = sessionHelper.require(access.party().getPartyCode(), StaffPermission.WISHES, authentication, session);
        String partyCode = settings.getPartyCode();
        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(IS_ACTIVE, settings.isActive());   // the heading of every DJ's page (dj-nav)
        model.addAttribute(IS_OWNER, access.owner());
        model.addAttribute(ACCESS, access);
        model.addAttribute(PARTY_NAME, PartyStaffService.nameOf(settings));
        model.addAttribute(PLAN, planService.view(settings, access.owner()));
        model.addAttribute(WISH_MUST_PLAY, access.may(StaffPermission.HOST_LISTS) && planService.allows(settings, PlanFeature.HOST_LISTS));
        List<WishService.Event> events = wishService.eventsOf(partyCode);
        model.addAttribute(WISH_EVENTS, events);
        Map<Long, Integer> typedVotes = wishService.typedVotes(partyCode);
        model.addAttribute(WISH_COUNTS, events.stream().collect(Collectors.toMap(WishService.Event::id,
                one -> one.wishCount() + typedVotes.getOrDefault(one.id(), 0))));
        model.addAttribute(PLAN_COUNTS, eventPlanService.momentCounts(partyCode));   // "📋 plan (6)" beside an event
        // "✏️ nowe od gospodarzy" beside an event whose plan the hosts saved since the DJ's side last opened it (V91); without Pro
        // the hosts cannot save, and a change left from before is not said, as in the panel
        model.addAttribute(PLAN_HOST_CHANGED_IDS, planService.allows(settings, PlanFeature.WISHES)
                ? eventPlanService.hostChanges(partyCode, Instant.now(), WishService.MAX_EVENTS).stream()
                        .map(EventPlanService.HostChange::eventId).collect(Collectors.toSet())
                : Set.of());
        // eventsOf lists MAX_EVENTS at most, which is all a party keeps: as many listed is as many kept
        model.addAttribute(WISH_KEPT_FULL, events.size() >= WishService.MAX_EVENTS);
        model.addAttribute(WISH_MAX_EVENTS, WishService.MAX_EVENTS);
        model.addAttribute(GUEST_THEMES, GuestTheme.values());   // the look of an event's guests' page (V69)
        model.addAttribute(WISH_OPEN, wishService.openEvents(partyCode));
        model.addAttribute(WISH_MAX_OPEN, WishService.MAX_OPEN_EVENTS);
        model.addAttribute(WISH_NAME_MAX, WishService.NAME_MAX);
        model.addAttribute(WISH_DATE_MIN, WishService.today().toString());
        model.addAttribute(WISH_DATE_MAX, WishService.today().plusDays(WishService.MAX_DAYS_AHEAD).toString());
        if (event != null) {
            wishService.event(partyCode, event).ifPresent(opened ->
                    addEvent(model, settings, opened, typedVotes.getOrDefault(opened.id(), 0)));
        }
        return "wishes";
    }

    /** The opened event: its wishes, the named ones and the ones to check apart, each marked by the library; {@code typedVotes} of its 👍. */
    private void addEvent(Model model, PartySettingsEntity settings, WishService.Event event, int typedVotes) {
        List<WishService.Wish> wishes = wishService.wishes(event.id());
        Map<LibraryKey, DjLibraryService.Match> matches = libraryMatches(settings, wishes);
        SongList wanted = SongList.of(settings.getHostWanted());
        boolean guestsSee = event.guestsVote() && event.open(WishService.today());
        Map<String, WishVisibility> visibilities = wishService.visibilities(event.id());
        SongList blocked = eventPlanService.blockedSongs(event.id());
        List<Row> named = new ArrayList<>();
        List<Row> check = new ArrayList<>();
        int missing = 0;
        for (WishService.Wish wish : wishes) {
            DjLibraryService.Match match = wish.named() ? matches.get(wish.libraryKey()) : null;
            WishVisibility visibility = visibilities.get(wish.songName());
            boolean isBlocked = blocked.matches(wish.songName());
            Row row = new Row(wish.songName(), wish.wrote(), wish.votes(), match == null ? null : match.mark(),
                    match == null ? null : match.bpmText(), match == null ? null : match.tonality(), wanted.matches(wish.songName()),
                    visibility, isBlocked, noteOf(visibility, isBlocked, guestsSee));
            (wish.named() ? named : check).add(row);
            if (match != null && match.mark() == LibraryMark.MISSING) {
                missing++;
            }
        }
        model.addAttribute(WISH_EVENT, event);
        model.addAttribute(WISH_GUESTS_SEE, guestsSee);
        model.addAttribute(WISH_DATE, WishController.dateText(event.date(), LocaleContextHolder.getLocale()));
        model.addAttribute(WISH_ROWS, named);
        model.addAttribute(WISH_CHECK, check);
        model.addAttribute(WISH_SONGS, wishService.songs(event.id()));
        model.addAttribute(WISH_VOTES, wishService.votes(event.id()) - typedVotes);
        model.addAttribute(WISH_EARLIER, guestsSee ? visibilities.values().stream().filter(WishVisibility.DJ_ONLY::equals).count() : 0L);
        model.addAttribute(WISH_MISSING, matches.isEmpty() ? null : missing);
        // what "⭐ Dodaj 10 najczęstszych" adds, said before it does: the guests wrote them, and the list lets them past the AI — so none
        // the hosts do not want or the DJ hid
        model.addAttribute(WISH_TOP, named.stream().filter(row -> !row.blocked() && row.visibility() != WishVisibility.HIDDEN).limit(TOP)
                .filter(row -> !row.wanted()).map(Row::songName).toList());
        model.addAttribute(WISH_LINK, linkOf(event));
        model.addAttribute(WISH_SHOWN, SHOWN);   // the songs listed at first, and "Pokaż więcej"'s step (wishes-list.js)
        model.addAttribute(WISH_STEP, STEP);
    }

    /**
     * Why a song is not for the guests; null for one that is. The hosts' "nie grać" and what the DJ hid also when the guests have no list
     * (any more): on the party's evening the song could still reach them, through the queue or "⭐". The rest says nothing then.
     */
    private static String noteOf(WishVisibility visibility, boolean blocked, boolean guestsSee) {
        if (blocked) {
            return guestsSee ? "wishes.row.blocked" : "wishes.queue.blocked";
        }
        if (visibility == WishVisibility.HIDDEN) {
            return "wishes.row.hidden";
        }
        if (!guestsSee || visibility == null || visibility == WishVisibility.SHOWN) {
            return null;
        }
        return visibility == WishVisibility.WAITING ? "wishes.row.waiting" : "wishes.row.unseen";
    }

    /** The wishes against the DJ's library — none when the party has no library, or no Pro for it. */
    private Map<LibraryKey, DjLibraryService.Match> libraryMatches(PartySettingsEntity settings, List<WishService.Wish> wishes) {
        String partyCode = settings.getPartyCode();
        if (wishes.isEmpty() || !planService.allows(settings, PlanFeature.LIBRARY) || djService.libraryOf(partyCode).isEmpty()) {
            return Map.of();
        }
        return djLibraryService.matches(partyCode, wishes.stream().filter(WishService.Wish::named).map(WishService.Wish::libraryKey).toList());
    }

    /**
     * A new event's form as the DJ filled it in, null for what they left out, with the names of the fields to correct ({@code wrong}).
     * It waits in the session, which is kept in the database, for the page to come back: Java's own types only, since a class the version
     * before does not have would break the DJ's every page after a rollback.
     */
    private static Map<String, Object> filledIn(String name, LocalDate date, boolean dateFits, GuestTheme theme, int perGuest,
                                                Boolean guestsVote) {
        List<String> wrong = new ArrayList<>();
        if (name == null) wrong.add("name");
        if (!dateFits) wrong.add("date");
        if (guestsVote == null) wrong.add("guestsVote");
        Map<String, Object> form = new HashMap<>();
        form.put("name", name);
        form.put("date", date);
        form.put("theme", theme.name());
        form.put("perGuest", perGuest);
        form.put("guestsVote", guestsVote);
        form.put("wrong", wrong);
        return form;
    }

    /**
     * "Utwórz": a new event with its guests' link — its name and day as the guests read them, how many songs each may write, and whether
     * they see each other's: asked, with no answer picked beforehand, and refused without one — the hosts may plan a surprise the list
     * would give away. A refused form comes back as it was filled in, the fields to correct marked.
     */
    @PostMapping("/create")
    public String create(@RequestParam String partyCode, @RequestParam(required = false) String name,
                         @RequestParam(required = false) String date, @RequestParam(required = false) String theme,
                         @RequestParam(defaultValue = "" + WishService.PER_GUEST) int perGuest,
                         @RequestParam(required = false) Boolean guestsVote,
                         OAuth2AuthenticationToken authentication, HttpSession session,
                         RedirectAttributes redirectAttributes) {
        planService.require(sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session), PlanFeature.WISHES);
        String kept = WishService.tidyName(name);
        LocalDate day = dayOf(date);
        boolean dayFits = day != null && !day.isBefore(WishService.today())
                && !day.isAfter(WishService.today().plusDays(WishService.MAX_DAYS_AHEAD));
        if (kept == null || guestsVote == null || !dayFits) {
            done(redirectAttributes, "invalid");
            redirectAttributes.addFlashAttribute(WISH_NEW, filledIn(kept, day, dayFits, GuestTheme.of(theme), perGuest, guestsVote));
            return back(partyCode, null);
        }
        return wishService.create(partyCode, kept, day, GuestTheme.of(theme), perGuest, guestsVote).map(made -> {
            done(redirectAttributes, "created", made.name());
            return back(partyCode, made.id());
        }).orElseGet(() -> {
            // which of the two limits: the page says what to do about it
            if (wishService.events(partyCode) >= WishService.MAX_EVENTS) {
                done(redirectAttributes, "too_many_kept", String.valueOf(WishService.MAX_EVENTS));
            } else {
                done(redirectAttributes, "too_many", String.valueOf(WishService.MAX_OPEN_EVENTS));
            }
            return back(partyCode, null);
        });
    }

    /** The event's new name and day: a party moved, a name misspelled. Its links stay, and what the guests wrote. Pro, as making it. */
    @PostMapping("/{id}/details")
    public String details(@PathVariable long id, @RequestParam String partyCode, @RequestParam(required = false) String name,
                          @RequestParam(required = false) String date, OAuth2AuthenticationToken authentication, HttpSession session,
                          RedirectAttributes redirectAttributes) {
        planService.require(sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session), PlanFeature.WISHES);
        WishService.Event event = wishService.event(partyCode, id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Locale locale = LocaleContextHolder.getLocale();
        String kept = WishService.tidyName(name);
        LocalDate day = dayOf(date);
        WishService.Changed changed = kept == null || day == null ? WishService.Changed.WRONG_DAY
                : wishService.changeDetails(partyCode, id, kept, day);
        switch (changed) {
            case CHANGED -> {
                eventPlanService.forgetTonight(partyCode);
                done(redirectAttributes, "details", kept, WishController.dateText(day, locale));
            }
            case WRONG_DAY -> done(redirectAttributes, "details_invalid", WishController.dateText(event.latestDate(), locale));
            case TOO_MANY -> done(redirectAttributes, "details_too_many", String.valueOf(WishService.MAX_OPEN_EVENTS));
            case NOT_FOUND -> found(false);
        }
        return back(partyCode, id);
    }

    /**
     * "Zakończ zbieranie" ({@code closed=true}) or "Wznów zbieranie" — reopened only with Pro, and only while fewer than
     * {@value WishService#MAX_OPEN_EVENTS} are open (the page says so otherwise).
     */
    @PostMapping("/{id}/closed")
    public String closed(@PathVariable long id, @RequestParam String partyCode, @RequestParam boolean closed,
                         OAuth2AuthenticationToken authentication, HttpSession session, RedirectAttributes redirectAttributes) {
        PartySettingsEntity party = sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session);
        if (!closed) {
            planService.require(party, PlanFeature.WISHES);
        }
        if (closed) {
            found(wishService.close(partyCode, id));
            done(redirectAttributes, "closed");
            return back(partyCode, id);
        }
        WishService.Reopened reopened = wishService.reopen(partyCode, id);
        found(reopened != WishService.Reopened.NOT_FOUND);
        if (reopened == WishService.Reopened.TOO_MANY) {
            done(redirectAttributes, "reopen_too_many", String.valueOf(WishService.MAX_OPEN_EVENTS));
        } else {
            done(redirectAttributes, "reopened");
        }
        return back(partyCode, id);
    }

    /** "Nowy link": the old one (a photo of an invitation online) opens nothing; the wishes stay. Pro. */
    @PostMapping("/{id}/link")
    public String newLink(@PathVariable long id, @RequestParam String partyCode, OAuth2AuthenticationToken authentication,
                          HttpSession session, RedirectAttributes redirectAttributes) {
        planService.require(sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session), PlanFeature.WISHES);
        found(wishService.newLink(partyCode, id));
        done(redirectAttributes, "new_link");
        return back(partyCode, id);
    }

    /**
     * The look of the event's guests' page (V69): its own, not the party's "Motyw dla gości" — which a DJ changes during a party. Pro,
     * as making the event; anything but a look of the guests' pages is the classic one.
     */
    @PostMapping("/{id}/theme")
    public String theme(@PathVariable long id, @RequestParam String partyCode, @RequestParam(required = false) String theme,
                        OAuth2AuthenticationToken authentication, HttpSession session, RedirectAttributes redirectAttributes) {
        planService.require(sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session), PlanFeature.WISHES);
        found(wishService.setTheme(partyCode, id, GuestTheme.of(theme)));
        done(redirectAttributes, "theme");
        return back(partyCode, id);
    }

    /**
     * "Piosenek na gościa" (V93): how many songs one guest may write, from now on — the wishes written stay. Pro, as making the event.
     */
    @PostMapping("/{id}/per-guest")
    public String perGuest(@PathVariable long id, @RequestParam String partyCode, @RequestParam int perGuest,
                           OAuth2AuthenticationToken authentication, HttpSession session, RedirectAttributes redirectAttributes) {
        planService.require(sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session), PlanFeature.WISHES);
        found(wishService.setPerGuest(partyCode, id, perGuest));
        done(redirectAttributes, "per_guest", String.valueOf(WishService.allowedPerGuest(perGuest)));
        return back(partyCode, id);
    }

    /** "Goście widzą listę i głosują" (V94): whether the event's guests see each other's songs, from now on. Pro, as making the event. */
    @PostMapping("/{id}/guests-vote")
    public String guestsVote(@PathVariable long id, @RequestParam String partyCode, @RequestParam(defaultValue = "false") boolean on,
                             OAuth2AuthenticationToken authentication, HttpSession session, RedirectAttributes redirectAttributes) {
        planService.require(sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session), PlanFeature.WISHES);
        found(wishService.setGuestsVote(partyCode, id, on));
        done(redirectAttributes, on ? "guests_vote_on" : "guests_vote_off");
        return back(partyCode, id);
    }

    /** "Ukryj" or "Pokaż gościom" of one song; its votes stay either way. Pro. */
    @PostMapping("/{id}/visibility")
    public String visibility(@PathVariable long id, @RequestParam String partyCode, @RequestParam String song, @RequestParam boolean shown,
                             OAuth2AuthenticationToken authentication, HttpSession session, RedirectAttributes redirectAttributes) {
        planService.require(sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session), PlanFeature.WISHES);
        found(wishService.setShown(partyCode, id, song, shown));
        done(redirectAttributes, shown ? "shown" : "hidden", WishService.tidySong(song));
        return back(partyCode, id);
    }

    /** "Pokaż je gościom": the songs only the DJ sees, all of them on the guests' list. Pro. */
    @PostMapping("/{id}/show-earlier")
    public String showEarlier(@PathVariable long id, @RequestParam String partyCode, OAuth2AuthenticationToken authentication,
                              HttpSession session, RedirectAttributes redirectAttributes) {
        planService.require(sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session), PlanFeature.WISHES);
        int shown = wishService.showEarlier(partyCode, id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        done(redirectAttributes, "earlier_shown", String.valueOf(shown));
        return back(partyCode, id);
    }

    /** "Usuń": the event and its wishes, at once — any plan, as the library and the logo. */
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, @RequestParam String partyCode, OAuth2AuthenticationToken authentication,
                         HttpSession session, RedirectAttributes redirectAttributes) {
        sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session);
        found(wishService.delete(partyCode, id));
        eventPlanService.forgetTonight(partyCode);
        log.info("Party [{}]: wishes event {} deleted", partyCode, id);
        done(redirectAttributes, "deleted");
        return back(partyCode, null);
    }

    /**
     * "⭐ Do „Koniecznie zagrać”" and "⭐ Dodaj 10 najczęstszych": the songs named ({@code song}) added to the hosts' wish list — the AI
     * lets a guest's request for one through, the queue marks it. "Dodaj 10" sends the songs its question named, not "the ten most
     * wished" counted again here: guests writing meanwhile would make them others than the DJ said yes to. The list keeps
     * {@value SongList#MAX_LINES}: what does not fit is said, not dropped in silence. The permission HOST_LISTS too, as for "Użyj na
     * imprezie" of the event's plan: it is the party's list the AI reads tonight that changes. The songs are read from the whole form:
     * Spring splits a single value of a {@code List<String>} at its commas ("Earth, Wind & Fire - September").
     */
    @PostMapping("/{id}/must-play")
    public String mustPlay(@PathVariable long id, @RequestParam String partyCode, @RequestParam MultiValueMap<String, String> form,
                           OAuth2AuthenticationToken authentication, HttpSession session, RedirectAttributes redirectAttributes) {
        PartySettingsEntity party = sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session);
        sessionHelper.require(partyCode, StaffPermission.HOST_LISTS, authentication, session);
        planService.require(party, PlanFeature.WISHES);
        planService.require(party, PlanFeature.HOST_LISTS);
        WishService.Event event = wishService.event(partyCode, id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        // only songs the event has, named "Artist - Title" (the ones to check the DJ reads first): the form is no way to write to the
        // hosts' list
        List<String> eventSongs = wishService.wishes(event.id()).stream().filter(WishService.Wish::named).map(WishService.Wish::songName)
                .toList();
        List<String> chosen = form.getOrDefault("song", List.of()).stream().filter(eventSongs::contains).distinct().toList();
        int[] counts = new int[2];   // added, did not fit
        partySettingsCommandService.updateSettings(partyCode, s -> {
            String before = s.getHostWanted();
            SongList list = SongList.of(before);
            // a song the list names already ("Akcent" names every song of Akcent) is not written again
            List<String> adding = chosen.stream().filter(one -> !list.matches(one)).toList();
            String joined = before == null || before.isBlank() ? String.join("\n", adding)
                    : before + (adding.isEmpty() ? "" : "\n" + String.join("\n", adding));
            String kept = SongList.tidy(joined);
            s.setHostWanted(kept);
            counts[0] = Math.max(0, SongList.entries(kept) - SongList.entries(before));
            counts[1] = Math.max(0, SongList.entries(joined) - SongList.entries(kept));
        });
        log.info("Party [{}]: {} wish(es) of event {} added to the hosts' wish list, {} did not fit", partyCode, counts[0], id, counts[1]);
        done(redirectAttributes, counts[1] > 0 ? "must_play_full" : "must_play", String.valueOf(counts[0]), String.valueOf(counts[1]));
        return back(partyCode, id);
    }

    /**
     * "Popraw" of a wish to check: the DJ writes the artist, and it goes to the songs above with its votes — where it can be starred,
     * marked by the library and put into the queue. Pro, as what it is for.
     */
    @PostMapping("/{id}/check/correct")
    public String correct(@PathVariable long id, @RequestParam String partyCode, @RequestParam String song, @RequestParam String corrected,
                          OAuth2AuthenticationToken authentication, HttpSession session, RedirectAttributes redirectAttributes) {
        planService.require(sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session), PlanFeature.WISHES);
        WishService.Correction correction = wishService.correct(partyCode, id, song, corrected)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        switch (correction.result()) {
            case CORRECTED -> done(redirectAttributes, "corrected", correction.songName());
            case NOT_NAMED -> done(redirectAttributes, "correct_not_named");
            case GONE -> done(redirectAttributes, "check_gone");
        }
        return back(partyCode, id);
    }

    /** "Usuń" of a wish to check: a joke, a line nobody can make out. Any plan, as deleting the event. */
    @PostMapping("/{id}/check/remove")
    public String remove(@PathVariable long id, @RequestParam String partyCode, @RequestParam String song,
                         OAuth2AuthenticationToken authentication, HttpSession session, RedirectAttributes redirectAttributes) {
        sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session);
        boolean removed = wishService.remove(partyCode, id, song).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        done(redirectAttributes, removed ? "check_removed" : "check_gone");
        return back(partyCode, id);
    }

    /** The event's wishes as a CSV file, every song. */
    @GetMapping("/{id}/csv")
    public ResponseEntity<byte[]> csv(@PathVariable long id, @RequestParam String party, OAuth2AuthenticationToken authentication,
                                      HttpSession session, Locale locale) {
        PartySettingsEntity settings = sessionHelper.require(party, StaffPermission.WISHES, authentication, session);
        WishService.Event event = wishService.event(settings.getPartyCode(), id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        List<WishService.Wish> wishes = wishService.wishes(event.id(), WishService.MAX_WISHES);
        Map<LibraryKey, LibraryMark> marks = new LinkedHashMap<>();
        libraryMatches(settings, wishes).forEach((key, match) -> marks.put(key, match.mark()));
        String csv = WishService.toCsv(wishes, marks, messageSource, locale);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("scan2play-zyczenia-" + event.date() + ".csv").build().toString())
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }

    /** The guests' link of the event: {@code https://…/w/{token}}. */
    private String linkOf(WishService.Event event) {
        return Texts.withoutTrailingSlash(rawBaseUrl) + "/w/" + event.token();
    }

    private static LocalDate dayOf(String date) {
        try {
            return date == null || date.isBlank() ? null : LocalDate.parse(date.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static void found(boolean changed) {
        if (!changed) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    /** What the page says after a form: {@code wishes.done.<key>}, with its arguments. */
    private static void done(RedirectAttributes redirectAttributes, String key, String... args) {
        redirectAttributes.addFlashAttribute(WISH_DONE, key);
        redirectAttributes.addFlashAttribute(WISH_DONE_ARG, args.length == 0 || args[0] == null ? new String[0] : args);
    }

    private static String back(String partyCode, Long event) {
        // no anchor: the page loads again where the DJ was (scroll-restore.js), the answer at the bottom of the screen
        return "redirect:/dj/wishes?party=" + partyCode + (event == null ? "" : "&event=" + event);
    }
}
