package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.PlanFeature;
import com.scan2play.repository.PartySettingsRepository;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.GuestWishService;
import com.scan2play.service.GuestWishService.Written;
import com.scan2play.service.PlanService;
import com.scan2play.service.WishCheck;
import com.scan2play.service.WishService;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.task.support.TaskExecutorAdapter;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.context.request.async.WebAsyncTask;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static com.scan2play.controller.ViewAttributes.*;

/**
 * The guests' page of "Życzenia przed imprezą" (V68, Pro): before an event a guest opens its link ({@code /w/{token}}, on the
 * invitation, in an e-mail or a chat) and writes the songs they want to hear — as many as the event's DJ lets; the DJ sees them counted
 * ({@link DjWishesController}). When the event's guests vote (V94), under the field are the others' songs, each with a 👍, as the
 * requests at a party. Without a login; of the guest only a random number is kept ({@link WishGuest}). An unknown or old secret, or a party
 * without Pro, is a 404.
 */
@Controller
@RequestMapping("/w")
@RequiredArgsConstructor
public class WishController {

    private final WishService wishService;
    private final GuestWishService guestWishService;
    private final PartySettingsRepository partySettingsRepository;
    private final PlanService planService;
    private final GuestRequestLimiter guestRequestLimiter;
    private final MessageSource messageSource;

    /** The guest's cookie as the session's: over HTTPS only, but on a developer's machine ({@link WishGuest#kept}). */
    @Value("${server.servlet.session.cookie.secure:true}")
    private boolean secureCookies;

    /**
     * The wishes' own threads, on which their guests wait for the AI: on the app's shared ones a hundred wishes at once would take the
     * places of the requests at parties going on now. With all of them busy a wish is kept on its request's thread, which waits for
     * nothing then: the AI looks at no more of them ({@link WishCheck#AT_ONCE}).
     */
    private final ThreadPoolExecutor threads = new ThreadPoolExecutor(0, WishCheck.AT_ONCE, 60, TimeUnit.SECONDS, new SynchronousQueue<>(),
            Thread.ofPlatform().name("wish-", 1).daemon().factory(), new ThreadPoolExecutor.CallerRunsPolicy());

    @PreDestroy
    void shutdown() {
        threads.shutdown();
    }

    /** The page: the event's name and date, the field and the guests' songs — or that the collecting has ended. */
    @GetMapping("/{token}")
    public String page(@PathVariable String token, Model model, HttpServletRequest request) {
        WishService.Event event = event(token);
        PartySettingsEntity party = party(event);
        request.getSession();   // before the page is on its way: the forms' CSRF token is kept in it
        String guest = WishGuest.of(request, event.id());
        boolean open = event.open(WishService.today());
        model.addAttribute(WISH_TOKEN, token);
        model.addAttribute(WISH_EVENT, event);
        model.addAttribute(WISH_DATE, dateText(event.date(), LocaleContextHolder.getLocale()));
        model.addAttribute(WISH_OPEN, open && !event.full());
        model.addAttribute(WISH_LEFT, guestWishService.left(event, guest));
        if (open && event.guestsVote()) {
            model.addAttribute(WISH_LIST, guestWishService.songsOf(event, guest));
        }
        PartySettingsEntity planned = planService.asPlanned(party);
        model.addAttribute(DJ_NAME, party.getDjName());
        model.addAttribute(DJ_LOGO, planned.logoPath());
        // the event's own look (V69), not the party's: "Motyw dla gości" changed during a party leaves the invitation as it was
        model.addAttribute(GUEST_THEME, event.theme());
        return "wish";
    }

    /**
     * A guest's wish: kept, or why not — back to the page either way (it says which). Off the request's thread, as a request at a party:
     * the AI may take seconds.
     */
    @PostMapping("/{token}")
    public WebAsyncTask<String> write(@PathVariable String token, @RequestParam(required = false) String song, HttpServletRequest request,
                                      HttpServletResponse response, RedirectAttributes redirectAttributes) {
        WishService.Event event = event(token);
        party(event);
        String guest = WishGuest.kept(request, response, event, secureCookies);
        String clientIp = guestRequestLimiter.clientIp(request);
        Locale locale = LocaleContextHolder.getLocale();
        return new WebAsyncTask<>(null, new TaskExecutorAdapter(threads), () -> {
            Written written = guestWishService.write(event, song, guest, clientIp, locale);
            switch (written) {
                case Written.Kept kept -> {
                    redirectAttributes.addFlashAttribute(WISH_ADDED, kept.songName());
                    if (event.guestsVote()) {
                        redirectAttributes.addFlashAttribute(WISH_ADDED_LATER, kept.laterKey());
                    }
                }
                case Written.Voted voted -> redirectAttributes.addFlashAttribute(WISH_VOTED, voted.songName());
                case Written.Refused refused -> note(redirectAttributes, locale, refused.messageKey(), refused.args());
                case Written.NotASong notASong -> {
                    note(redirectAttributes, locale, "wish.note.not_a_song");
                    redirectAttributes.addFlashAttribute(WISH_TYPED, notASong.typed());
                }
                case Written.Closed closed -> { }   // the page says the collecting has ended
            }
            return "redirect:/w/" + token;
        });
    }

    /**
     * The guests' songs alone: the page fetches them again when the guest comes back to it and on "↻ Odśwież" (guest-party.js), as the
     * party page its requests. Empty when the event's guests do not vote (any more), or the collecting has ended.
     */
    @GetMapping("/{token}/songs")
    public String songs(@PathVariable String token, Model model, HttpServletRequest request) {
        addSongs(token, model, request);
        return "fragments/wish-songs :: songs";
    }

    /** The folded rest of the songs: fetched only when the guest unfolds it. */
    @GetMapping("/{token}/songs/more")
    public String moreSongs(@PathVariable String token, Model model, HttpServletRequest request) {
        addSongs(token, model, request);
        return "fragments/wish-songs :: moreSongs";
    }

    private void addSongs(String token, Model model, HttpServletRequest request) {
        WishService.Event event = event(token);
        party(event);
        if (event.guestsVote() && event.open(WishService.today())) {
            model.addAttribute(WISH_TOKEN, token);
            model.addAttribute(WISH_LIST, guestWishService.songsOf(event, WishGuest.of(request, event.id())));
        }
    }

    /**
     * A 👍 on another guest's song, or taken back ({@code on=false}). Sent by guest-party.js in the background: the answer is that song's
     * row with its new votes and a note when the 👍 did not count. Without the script: back to the page.
     */
    @PostMapping("/{token}/vote")
    public String vote(@PathVariable String token, @RequestParam long id, @RequestParam(defaultValue = "true") boolean on,
                       @RequestHeader(value = "X-Requested-With", required = false) String requestedWith, Model model,
                       HttpServletRequest request, HttpServletResponse response, RedirectAttributes redirectAttributes) {
        WishService.Event event = event(token);
        party(event);
        String guest = WishGuest.kept(request, response, event, secureCookies);
        boolean open = event.open(WishService.today());
        boolean takesVotes = open && event.guestsVote();
        String note = !open ? "wish.closed" : !takesVotes ? "wish.vote.gone"   // the DJ has just taken the whole list away
                : switch (guestWishService.vote(event, id, on, guest, guestRequestLimiter.clientIp(request))) {
                    case COUNTED -> null;
                    case OWN -> "wish.vote.own";
                    case GONE -> "wish.vote.gone";
                    case TOO_MANY -> "guest.vote.too_many";
                };
        Locale locale = LocaleContextHolder.getLocale();
        if (!"fetch".equals(requestedWith)) {
            if (note != null) {
                note(redirectAttributes, locale, note);
            }
            return "redirect:/w/" + token;
        }
        if (takesVotes) {
            model.addAttribute(WISH_TOKEN, token);
            model.addAttribute(VOTE_SONG, guestWishService.songsOf(event, guest).song(id).orElse(null));
        }
        model.addAttribute(VOTE_NOTE, note == null ? null : messageSource.getMessage(note, null, locale));
        return "fragments/wish-songs :: voteAnswer";
    }

    private void note(RedirectAttributes redirectAttributes, Locale locale, String messageKey, Object... args) {
        redirectAttributes.addFlashAttribute(WISH_NOTE, messageSource.getMessage(messageKey, args, locale));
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
