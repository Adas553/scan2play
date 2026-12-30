package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.PlanFeature;
import com.scan2play.repository.PartySettingsRepository;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.GuestRequestService;
import com.scan2play.service.PlanService;
import com.scan2play.service.WishQueue;
import com.scan2play.service.WishService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static com.scan2play.controller.ViewAttributes.*;

/**
 * The guests' page of "Życzenia przed imprezą" (V68, Pro): before an event a guest opens its link ({@code /w/{token}}, on the
 * invitation, in an e-mail or a chat) and writes the songs they want to hear — as many as the event's DJ lets; the DJ sees them counted
 * ({@link DjWishesController}). Without a login and without anything of the guest kept: the song and how many wrote it. Nobody sees
 * another guest's wishes here — they are not checked by the AI, so they are the DJ's alone.
 * <p>
 * Against one person writing in a loop: the event's number a session ({@link WishService.Event#perGuest}), at least
 * {@value GuestRequestLimiter#WISHES_PER_ADDRESS} an address in its window, {@value WishService#MAX_WISHES} an event. An unknown or
 * old secret, or a party without Pro, is a 404.
 */
@Controller
@RequestMapping("/w")
@RequiredArgsConstructor
@Slf4j
public class WishController {

    /** How many wishes this session wrote to the event of that id, by {@link #SESSION_PREFIX} + id. */
    static final String SESSION_PREFIX = "s2p.wishes.";
    /** Which songs they are, by this + id: one guest is one vote for a song. Only in the session, gone with it. */
    private static final String SONGS_PREFIX = "s2p.wishes.songs.";

    private final WishService wishService;
    private final PartySettingsRepository partySettingsRepository;
    private final PlanService planService;
    private final GuestRequestLimiter guestRequestLimiter;
    private final MessageSource messageSource;

    /** The page: the event's name and date, and the field — or that the collecting has ended. */
    @GetMapping("/{token}")
    public String page(@PathVariable String token, Model model, HttpSession session) {
        WishService.Event event = event(token);
        PartySettingsEntity party = party(event);
        Locale locale = LocaleContextHolder.getLocale();
        model.addAttribute(WISH_TOKEN, token);
        model.addAttribute(WISH_EVENT, event);
        model.addAttribute(WISH_DATE, dateText(event.date(), locale));
        model.addAttribute(WISH_OPEN, event.open(WishService.today()) && !event.full());
        model.addAttribute(WISH_LEFT, event.perGuest() - written(session, event.id()));
        PartySettingsEntity planned = planService.asPlanned(party);
        model.addAttribute(DJ_NAME, party.getDjName());
        model.addAttribute(DJ_LOGO, planned.logoPath());
        // the event's own look (V69), not the party's: "Motyw dla gości" changed during a party leaves the invitation as it was
        model.addAttribute(GUEST_THEME, event.theme());
        return "wish";
    }

    /** A guest's wish: kept, or why not — back to the page either way (it says which). */
    @PostMapping("/{token}")
    public String write(@PathVariable String token, @RequestParam(required = false) String song, HttpSession session,
                        HttpServletRequest request, RedirectAttributes redirectAttributes) {
        WishService.Event event = event(token);
        party(event);
        Locale locale = LocaleContextHolder.getLocale();
        String back = "redirect:/w/" + token;
        // the guest's own number, not a guard: two posts at once read the session as it was before either (Spring Session loads it
        // per request) — the address's limit and the event's ceiling below are what hold
        int written = written(session, event.id());
        if (written >= event.perGuest()) {
            // what the guest wrote, not the event's number: the DJ may have lowered it since
            redirectAttributes.addFlashAttribute(WISH_NOTE, messageSource.getMessage("wish.note.per_guest",
                    new Object[]{written}, locale));
            return back;
        }
        if (WishService.tidySong(song).isEmpty()) {
            redirectAttributes.addFlashAttribute(WISH_NOTE, messageSource.getMessage("wish.note.empty", null, locale));
            return back;
        }
        List<String> songs = songs(session, event.id());
        Optional<String> same = WishQueue.sameAmong(songs, song, () -> wishService.namedWishes(event.id()));
        if (same.isPresent()) {
            // counted again it would be one more guest to the DJ, who reads the number as so many, and a tick in the panel's list.
            // Which of the guest's own it is: a live version or a remix is the same song here, which the guest would not guess
            redirectAttributes.addFlashAttribute(WISH_NOTE, messageSource.getMessage("wish.note.repeated", new Object[]{same.get()}, locale));
            return back;
        }
        Optional<Long> wait = guestRequestLimiter.tryAcquireWish(guestRequestLimiter.clientIp(request), token, event.perGuest());
        if (wait.isPresent()) {
            redirectAttributes.addFlashAttribute(WISH_NOTE, messageSource.getMessage("wish.note.too_many",
                    new Object[]{GuestRequestService.waitText(wait.get())}, locale));
            return back;
        }
        WishService.Added added = wishService.add(token, song);
        switch (added) {
            case ADDED -> {
                session.setAttribute(SESSION_PREFIX + event.id(), written + 1);
                songs.add(WishService.tidySong(song));
                session.setAttribute(SONGS_PREFIX + event.id(), songs);
                redirectAttributes.addFlashAttribute(WISH_ADDED, WishService.tidySong(song));
                log.info("Wishes event {}: a guest's wish", event.id());
            }
            case FULL -> redirectAttributes.addFlashAttribute(WISH_NOTE, messageSource.getMessage("wish.note.full", null, locale));
            case EMPTY -> redirectAttributes.addFlashAttribute(WISH_NOTE, messageSource.getMessage("wish.note.empty", null, locale));
            case CLOSED -> { }   // the page says the collecting has ended
        }
        return back;
    }

    /** How many wishes this session wrote to the event. */
    private static int written(HttpSession session, long eventId) {
        return session.getAttribute(SESSION_PREFIX + eventId) instanceof Integer count ? count : 0;
    }

    /** The songs this session wrote to the event, a list of its own to add to. */
    @SuppressWarnings("unchecked")
    private static ArrayList<String> songs(HttpSession session, long eventId) {
        List<String> kept = (List<String>) session.getAttribute(SONGS_PREFIX + eventId);
        return kept == null ? new ArrayList<>() : new ArrayList<>(kept);
    }

    /** "14 czerwca 2027" / "14 June 2027": the day as the page's language writes it. */
    static String dateText(LocalDate date, Locale locale) {
        Locale written = "pl".equals(locale.getLanguage()) ? Locale.forLanguageTag("pl") : Locale.ENGLISH;
        return date.format(DateTimeFormatter.ofPattern("d MMMM yyyy", written));
    }

    private WishService.Event event(String token) {
        return wishService.byToken(token).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    /** The event's party, with the plan that has the wishes — else a 404, as a link that never was. */
    private PartySettingsEntity party(WishService.Event event) {
        return partySettingsRepository.findByPartyCode(event.partyCode())
                .filter(party -> planService.allows(party, PlanFeature.WISHES))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
