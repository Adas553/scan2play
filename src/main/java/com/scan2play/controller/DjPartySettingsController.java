package com.scan2play.controller;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.CommentStyle;
import com.scan2play.model.GuestTheme;
import com.scan2play.model.PlanFeature;
import com.scan2play.model.PosterLanguage;
import com.scan2play.model.PosterTheme;
import com.scan2play.model.StaffPermission;
import com.scan2play.model.VibeType;
import com.scan2play.service.NewPartyService;
import com.scan2play.service.PartyCodeService;
import com.scan2play.service.PartyScheduleService;
import com.scan2play.service.PartySettingsCommandService;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.PlanService;
import com.scan2play.util.AccountIds;
import com.scan2play.util.BookingContact;
import com.scan2play.util.CodeGenerator;
import com.scan2play.util.PartySchedule;
import com.scan2play.util.SocialLinks;
import com.scan2play.util.SongList;
import com.scan2play.util.Texts;
import com.scan2play.util.TipLinks;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static com.scan2play.controller.ViewAttributes.*;

/**
 * Controller responsible for party configuration and lifecycle management.
 * <p>
 * Handles:
 * <ul>
 *     <li>Start / end party, and when it opens and closes by itself (V55)</li>
 *     <li>Vibe, who plays, and rate limits</li>
 *     <li>Account deletion (required by Google API Services User Data Policy)</li>
 * </ul>
 * Dashboard views are handled by {@link DjDashboardController}.
 * Song queue actions are handled by {@link DjSongController}.
 */
@Controller
@RequestMapping("/dj")
@RequiredArgsConstructor
@Slf4j
public class DjPartySettingsController {

    /** The most songs the duplicate check looks back at (each is a line of the AI's prompt for every guest's request). */
    static final int MAX_DUPLICATE_CHECK_WINDOW = 50;
    static final int MAX_REQUEST_LIMIT = 100;
    /** A day. */
    static final int MAX_COOLDOWN_MINUTES = 1440;

    private final PartySettingsCommandService partySettingsCommandService;
    private final PartyCodeService partyCodeService;
    private final DjSessionHelper sessionHelper;
    private final PlanService planService;
    private final PartyScheduleService partyScheduleService;
    private final NewPartyService newPartyService;
    private final MessageSource messageSource;

    /** "Zmień kod imprezy" a day for one organiser: each moves the party's rows in about ten tables and retires a code for good. */
    static final int CODE_CHANGES_PER_DAY = 5;
    /** The organisers' changes of the code, a day's window from the first (in memory: a restart forgets them, which costs nothing). */
    private final Cache<String, AtomicInteger> codeChanges =
            Caffeine.newBuilder().expireAfterWrite(Duration.ofDays(1)).maximumSize(10_000).build();

    @Value("${scan2play.guest-url}")
    private String rawBaseUrl;

    /**
     * Re-activates the party session. A planned open it made pointless goes (V55); a planned close stays.
     */
    @PostMapping("/start-party")
    public String startParty(@RequestParam(required = false) String partyCode, OAuth2AuthenticationToken authentication,
                             HttpSession session) {
        PartySettingsEntity settings = sessionHelper.require(partyCode, StaffPermission.OPEN_CLOSE, authentication, session);
        partyScheduleService.setActive(settings.getPartyCode(), true);
        return REDIRECT_DASHBOARD;
    }

    /**
     * Ends the current party session without logging out the DJ. A planned close before the next open goes (it has happened, V55); a
     * planned open stays.
     */
    @PostMapping("/end-party")
    public String endParty(@RequestParam(required = false) String partyCode, OAuth2AuthenticationToken authentication,
                           HttpSession session) {
        PartySettingsEntity settings = sessionHelper.require(partyCode, StaffPermission.OPEN_CLOSE, authentication, session);
        log.info("Ending party {} by {}", settings.getPartyCode(), AccountIds.forLog(authentication.getName()));
        partyScheduleService.setActive(settings.getPartyCode(), false);
        return REDIRECT_DASHBOARD;
    }

    /**
     * "Godziny imprezy" (V55): when the party opens and closes by itself — a day and a time each, in Polish time, either empty for
     * none — or, with {@code cancel=open|close} (the "✕" beside a planned moment), that moment taken away. Whoever may open and close
     * the party (OPEN_CLOSE), any plan. Sent in the background ({@code X-Requested-With: fetch}, schedule.js): the answer is the card
     * alone, saying what was saved or why not ({@link PartySchedule.Problem}; nothing is saved then) — the page stays where it is.
     * Without the script: the page "Ustawienia imprezy" again at the card, the same words carried as flash attributes.
     */
    @PostMapping("/dashboard/schedule")
    public String updateSchedule(@RequestParam String partyCode, @RequestParam(required = false) String openDate,
                                 @RequestParam(required = false) String openTime, @RequestParam(required = false) String closeDate,
                                 @RequestParam(required = false) String closeTime, @RequestParam(required = false) String cancel,
                                 @RequestHeader(value = "X-Requested-With", required = false) String requestedWith,
                                 OAuth2AuthenticationToken authentication, HttpSession session, Model model,
                                 RedirectAttributes redirectAttributes) {
        sessionHelper.require(partyCode, StaffPermission.OPEN_CLOSE, authentication, session);
        Map<String, Object> outcome = new HashMap<>();
        if (cancel != null) {
            partyScheduleService.cancel(partyCode, cancelsOpen(cancel));
            outcome.put(SCHEDULE_SAVED, true);
        } else {
            try {
                partyScheduleService.plan(partyCode, new PartySchedule.Plan(PartySchedule.moment(openDate, openTime),
                        PartySchedule.moment(closeDate, closeTime)));
                outcome.put(SCHEDULE_SAVED, true);
            } catch (PartySchedule.Refused e) {
                log.info("Party [{}]: the plan not saved — {}", partyCode, e.problem());
                outcome.put(SCHEDULE_ERROR, e.problem().messageKey());
                // what was typed comes back in the fields, to be put right
                outcome.put(SCHEDULE_TYPED, new String[]{nonNull(openDate), nonNull(openTime), nonNull(closeDate), nonNull(closeTime)});
            }
        }
        if (!"fetch".equals(requestedWith)) {
            outcome.forEach(redirectAttributes::addFlashAttribute);
            return REDIRECT_SETTINGS + "?party=" + partyCode + "#partyHoursCard";
        }
        // the card as the page shows it, the party read again after the change
        PartyStaffService.Access access = sessionHelper.access(partyCode, authentication, session);
        model.addAllAttributes(outcome);
        model.addAttribute(ACCESS, access);
        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(IS_ACTIVE, access.party().isActive());
        model.addAttribute(SCHEDULE, partyScheduleService.view(access.party(), LocaleContextHolder.getLocale()));
        return "settings :: partyHoursCard";
    }

    /**
     * The "✕" beside a planned moment on the panel (V55), sent in the background: that moment taken away — the panel's poll then hides
     * its line ({@code X-Party-Schedule}).
     */
    @PostMapping("/dashboard/schedule/cancel")
    public String cancelScheduled(@RequestParam String partyCode, @RequestParam String event,
                                  OAuth2AuthenticationToken authentication, HttpSession session) {
        sessionHelper.require(partyCode, StaffPermission.OPEN_CLOSE, authentication, session);
        partyScheduleService.cancel(partyCode, cancelsOpen(event));
        return REDIRECT_DASHBOARD;
    }

    private static boolean cancelsOpen(String event) {
        return switch (event) {
            case "open" -> true;
            case "close" -> false;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
    }

    private static String nonNull(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * Updates the global music vibe/theme for the event. When that ends the DJ's earlier "✓ Przyjmij" ({@link NewPartyService#changeVibe}),
     * the panel's note says so.
     */
    @PostMapping("/dashboard/vibe")
    public String updateGlobalVibe(@RequestParam String partyCode, @RequestParam VibeType newVibe,
                                   OAuth2AuthenticationToken authentication, HttpSession session, Locale locale) {
        consentsEnded(changeVibe(partyCode, newVibe, authentication, session), locale)
                .ifPresent(line -> sessionHelper.note(session, PanelLine.note(line)));
        return REDIRECT_DASHBOARD;
    }

    /** {@link #updateGlobalVibe} sent in the background (forms.js): that note as one line of text, 204 when there is none. */
    @PostMapping(path = "/dashboard/vibe", headers = "X-Requested-With=fetch")
    public ResponseEntity<String> updateGlobalVibeInPlace(@RequestParam String partyCode, @RequestParam VibeType newVibe,
                                                          OAuth2AuthenticationToken authentication, HttpSession session, Locale locale) {
        return consentsEnded(changeVibe(partyCode, newVibe, authentication, session), locale).map(PanelLine::answer)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    private int changeVibe(String partyCode, VibeType newVibe, OAuth2AuthenticationToken authentication, HttpSession session) {
        sessionHelper.require(partyCode, StaffPermission.VIBE, authentication, session);
        return newPartyService.changeVibe(partyCode, s -> s.setGlobalVibe(newVibe));
    }

    /** What the DJ is told when a change of the vibe ended {@code consents} earlier "✓ Przyjmij"; nothing when it ended none. */
    private Optional<String> consentsEnded(int consents, Locale locale) {
        return consents == 0 ? Optional.empty()
                : Optional.of(messageSource.getMessage("dashboard.vibe.consents_ended", new Object[]{consents}, locale));
    }

    /**
     * How the AI words its comment to the guest (V22): classic, funny, lightly sarcastic, sarcastic or short. An unknown value is a
     * 400 (the enum binding), as for the vibe.
     */
    @PostMapping("/dashboard/comment-style")
    public String updateCommentStyle(@RequestParam String partyCode, @RequestParam CommentStyle commentStyle,
                                     OAuth2AuthenticationToken authentication, HttpSession session) {
        PartySettingsEntity party = sessionHelper.require(partyCode, StaffPermission.VIBE, authentication, session);
        if (commentStyle != CommentStyle.CLASSIC) {
            planService.require(party, PlanFeature.COMMENT_STYLES);   // "Klasyczne" is everyone's (V35)
        }
        partySettingsCommandService.updateSettings(partyCode, s -> s.setCommentStyle(commentStyle));
        return REDIRECT_DASHBOARD;
    }

    /**
     * Whether the guests may add a dedication to a request (V38): saved as soon as the DJ picks, as the vibe. Off, the party page has
     * no field and the server takes none.
     */
    @PostMapping("/dashboard/dedications")
    public String updateDedications(@RequestParam String partyCode, @RequestParam boolean on,
                                    OAuth2AuthenticationToken authentication, HttpSession session) {
        sessionHelper.require(partyCode, StaffPermission.VIBE, authentication, session);
        partySettingsCommandService.updateSettings(partyCode, s -> s.setDedicationsOn(on));
        return REDIRECT_DASHBOARD;
    }

    /**
     * "Motyw dla gości" (V59): the look of the guests' pages — the party page, the result, the "party ended" page, the kiosk, the TV.
     * Whoever may change the party's vibe (VIBE): the look is the party's mood as the vibe is. Any plan. An unknown value is the classic
     * look. Sent in the background as soon as a theme is picked (cards-in-place.js, {@code X-Requested-With: fetch}): the answer is the
     * card alone, saying it is saved; without the script the page "Ustawienia imprezy" again at the card.
     */
    @PostMapping("/dashboard/guest-theme")
    public String updateGuestTheme(@RequestParam String partyCode, @RequestParam(required = false) String theme,
                                   @RequestHeader(value = "X-Requested-With", required = false) String requestedWith,
                                   OAuth2AuthenticationToken authentication, HttpSession session, Model model) {
        sessionHelper.require(partyCode, StaffPermission.VIBE, authentication, session);
        GuestTheme picked = GuestTheme.of(theme);
        partySettingsCommandService.updateSettings(partyCode, s -> s.setGuestTheme(picked));
        if (!"fetch".equals(requestedWith)) {
            return REDIRECT_SETTINGS + "?party=" + partyCode + "#guestThemeCard";
        }
        model.addAttribute(ACCESS, sessionHelper.access(partyCode, authentication, session));
        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(GUEST_THEME, picked);
        model.addAttribute(GUEST_THEMES, GuestTheme.values());
        model.addAttribute(GUEST_THEME_SAVED, true);
        return "settings :: guestThemeCard";
    }

    /**
     * "Poranne podsumowanie" (V64): the organiser's switch of the morning e-mail of a busy evening — their address, so theirs alone.
     * Sent as soon as it is switched (cards-in-place.js, {@code X-Requested-With: fetch}): the answer is the card alone, saying it is
     * saved; without the script the page "Ustawienia imprezy" again at the card. Kept whatever the plan: the e-mail itself is Pro's.
     */
    @PostMapping("/dashboard/morning-summary")
    public String updateMorningSummary(@RequestParam String partyCode, @RequestParam(defaultValue = "false") boolean on,
                                       @RequestHeader(value = "X-Requested-With", required = false) String requestedWith,
                                       OAuth2AuthenticationToken authentication, HttpSession session, Model model) {
        PartySettingsEntity settings = sessionHelper.requireOwner(partyCode, authentication, session);
        partySettingsCommandService.updateSettings(partyCode, s -> s.setMorningSummary(on));
        if (!"fetch".equals(requestedWith)) {
            return REDIRECT_SETTINGS + "?party=" + partyCode + "#morningSummaryCard";
        }
        model.addAttribute(IS_OWNER, true);
        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(PLAN, planService.view(settings, true));
        model.addAttribute(MORNING_SUMMARY, on);
        model.addAttribute(MORNING_SUMMARY_SAVED, true);
        return "settings :: morningSummaryCard";
    }

    /**
     * "Nowości mailem" (V80): the organiser's consent to the e-mails of what is new — their address, so theirs alone; off until they
     * switch it on here or on the panel's card "Nowości". Kept with its time (the proof of the consent). Answered as "Poranne
     * podsumowanie": the card alone to {@code X-Requested-With: fetch}, else the page "Ustawienia imprezy" again at the card.
     */
    @PostMapping("/dashboard/news-emails")
    public String updateNewsEmails(@RequestParam String partyCode, @RequestParam(defaultValue = "false") boolean on,
                                   @RequestHeader(value = "X-Requested-With", required = false) String requestedWith,
                                   OAuth2AuthenticationToken authentication, HttpSession session, Model model) {
        sessionHelper.requireOwner(partyCode, authentication, session);
        partySettingsCommandService.setNewsEmails(partyCode, on);
        log.info("Party [{}]: the news e-mails switched {}", partyCode, on ? "on" : "off");
        if (!"fetch".equals(requestedWith)) {
            return REDIRECT_SETTINGS + "?party=" + partyCode + "#newsEmailsCard";
        }
        model.addAttribute(IS_OWNER, true);
        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(NEWS_EMAILS, on);
        model.addAttribute(NEWS_EMAILS_SAVED, true);
        return "settings :: newsEmailsCard";
    }

    /**
     * The card "Impreza"'s words, under one "Zapisz" (the design review, 2026-10-10: each field had its own): the DJ's own words
     * about the vibe (V16) — one line, at most {@value PartySettingsEntity#VIBE_NOTE_MAX} characters; the AI is given it with every
     * request, the guests see it on the party page — and who plays (V17), e.g. "DJ Koko" — at most
     * {@value PartySettingsEntity#DJ_NAME_MAX}; the guests see "🎧 Gra: DJ Koko". Empty clears either. Other words about the vibe end
     * the DJ's earlier "✓ Przyjmij", as {@link #updateGlobalVibe} does.
     */
    @PostMapping("/dashboard/party-words")
    public String updatePartyWords(@RequestParam String partyCode, @RequestParam(required = false) String vibeNote,
                                   @RequestParam(required = false) String djName,
                                   OAuth2AuthenticationToken authentication, HttpSession session, Locale locale) {
        consentsEnded(changeWords(partyCode, vibeNote, djName, authentication, session), locale)
                .ifPresent(line -> sessionHelper.note(session, PanelLine.note(line)));
        return REDIRECT_DASHBOARD;
    }

    /** {@link #updatePartyWords} sent in the background (forms.js): that note as one line of text, 204 when there is none. */
    @PostMapping(path = "/dashboard/party-words", headers = "X-Requested-With=fetch")
    public ResponseEntity<String> updatePartyWordsInPlace(@RequestParam String partyCode, @RequestParam(required = false) String vibeNote,
                                                          @RequestParam(required = false) String djName,
                                                          OAuth2AuthenticationToken authentication, HttpSession session, Locale locale) {
        return consentsEnded(changeWords(partyCode, vibeNote, djName, authentication, session), locale).map(PanelLine::answer)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    private int changeWords(String partyCode, String vibeNote, String djName, OAuth2AuthenticationToken authentication, HttpSession session) {
        sessionHelper.require(partyCode, StaffPermission.VIBE, authentication, session);
        String note = Texts.oneLine(vibeNote, PartySettingsEntity.VIBE_NOTE_MAX);
        String name = Texts.oneLine(djName, PartySettingsEntity.DJ_NAME_MAX);
        return newPartyService.changeVibe(partyCode, s -> {
            s.setVibeNote(note.isEmpty() ? null : note);
            s.setDjName(name.isEmpty() ? null : name);
        });
    }

    /**
     * The QR print as the DJ sets it (V46, V47), from the print page (qr-print.js, in the background — 204): the DJ's own heading and
     * line (one line each, cut to {@value PartySettingsEntity#POSTER_HEADING_MAX} / {@value PartySettingsEntity#POSTER_LINE_MAX}; empty =
     * ours / none), the language, the look (the theme; the DJ's colour "#rrggbb", anything else the theme's own; the heading's font, V51,
     * anything else the theme's; the heading's size, V54, SMALL / NORMAL / LARGE, anything else NORMAL; the white badge behind the logo, V70, AUTO / ALWAYS / NEVER, anything else AUTO; the paper's colour, V53, "#rrggbb", anything else the theme's), the number of tables
     * (V50: 1 … {@value PartySettingsEntity#POSTER_TABLES_MAX}, more is the most; anything else none) and what of the DJ's it shows.
     * Whoever may change the party's card "Impreza" (VIBE), any plan: the words on paper are the party's, as its vibe note; the logo
     * shown stays the plan's (PlanService.asPlanned).
     */
    @PostMapping("/qr-print/settings")
    @ResponseBody
    public ResponseEntity<Void> updatePoster(@RequestParam String partyCode, @ModelAttribute PosterForm form,
                                             OAuth2AuthenticationToken authentication, HttpSession session) {
        sessionHelper.require(partyCode, StaffPermission.VIBE, authentication, session);
        partySettingsCommandService.updateSettings(partyCode, form::applyTo);
        return ResponseEntity.noContent().build();
    }

    /**
     * The print page's editor as sent (qr-print.html #posterForm): every field a text or a box, read leniently by {@link #applyTo} — a
     * box not sent is off. A new field of the print is a component here and a line in {@code applyTo}.
     */
    public record PosterForm(String heading, String line, String language, String theme, String accent, String font, String size,
                             String paper, String badge, String tables, Boolean showLogo, Boolean showLinks, Boolean showTip, Boolean showAddress) {

        /** The party's print as the form says (one line each, cut to their columns; anything not understood is the default). */
        void applyTo(PartySettingsEntity s) {
            String ownHeading = Texts.oneLine(heading, PartySettingsEntity.POSTER_HEADING_MAX);
            String ownLine = Texts.oneLine(line, PartySettingsEntity.POSTER_LINE_MAX);
            s.setPosterHeading(ownHeading.isEmpty() ? null : ownHeading);
            s.setPosterLine(ownLine.isEmpty() ? null : ownLine);
            s.setPosterLanguage(PosterLanguage.of(language));
            s.setPosterTheme(PosterTheme.of(theme));
            s.setPosterAccent(PosterTheme.accent(accent));
            s.setPosterFont(com.scan2play.model.PosterFont.of(font));
            s.setPosterSize(com.scan2play.model.PosterSize.of(size));
            s.setPosterLogoBadge(com.scan2play.model.PosterLogoBadge.of(badge));
            s.setPosterPaper(PosterTheme.accent(paper));
            s.setPosterTables(posterTables(tables));
            s.setPosterShowLogo(Boolean.TRUE.equals(showLogo));
            s.setPosterShowLinks(Boolean.TRUE.equals(showLinks));
            s.setPosterShowTip(Boolean.TRUE.equals(showTip));
            s.setPosterShowAddress(Boolean.TRUE.equals(showAddress));
        }
    }

    /** The number of tables as kept (V50): a whole number from 1, more than the most is the most; anything else none. */
    static Integer posterTables(String value) {
        if (value == null || !value.trim().matches("\\d{1,9}")) {
            return null;
        }
        int tables = Integer.parseInt(value.trim());
        return tables < 1 ? null : Math.min(tables, PartySettingsEntity.POSTER_TABLES_MAX);
    }

    /**
     * The DJ's profiles (V24) the guests see under "🎧 Gra: …" and on the QR print: each one "@name", a name, or a link copied from
     * the site, kept as an https address on that site ({@link SocialLinks}); empty clears it. 400 and nothing saved when one of them
     * is not a profile on its site.
     */
    @PostMapping("/dashboard/dj-links")
    public String updateDjLinks(@RequestParam String partyCode, @RequestParam(required = false) String instagram,
                                @RequestParam(required = false) String facebook, @RequestParam(required = false) String tiktok,
                                OAuth2AuthenticationToken authentication, HttpSession session) {
        planService.require(sessionHelper.requireOwner(partyCode, authentication, session), PlanFeature.PROFILES);
        String instagramUrl;
        String facebookUrl;
        String tiktokUrl;
        try {
            instagramUrl = SocialLinks.instagram(Texts.oneLine(instagram, PartySettingsEntity.LINK_MAX));
            facebookUrl = SocialLinks.facebook(Texts.oneLine(facebook, PartySettingsEntity.LINK_MAX));
            tiktokUrl = SocialLinks.tiktok(Texts.oneLine(tiktok, PartySettingsEntity.LINK_MAX));
        } catch (IllegalArgumentException e) {
            log.info("Party [{}]: the DJ's links not saved — {}", partyCode, e.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        partySettingsCommandService.updateSettings(partyCode, s -> {
            s.setInstagramUrl(instagramUrl);
            s.setFacebookUrl(facebookUrl);
            s.setTiktokUrl(tiktokUrl);
        });
        return REDIRECT_DASHBOARD;
    }

    /**
     * The DJ's contact for bookings (V67, with the profiles): an e-mail address and a phone number the guests see under "Zarezerwuj
     * tego DJ-a" ({@link BookingContact}); an empty one clears it. 400 and nothing saved when one of them is not an address or a
     * number. The organiser's alone, as the profiles: it is their business's contact.
     */
    @PostMapping("/dashboard/booking-contact")
    public String updateBookingContact(@RequestParam String partyCode, @RequestParam(required = false) String bookingEmail,
                                       @RequestParam(required = false) String bookingPhone,
                                       OAuth2AuthenticationToken authentication, HttpSession session) {
        planService.require(sessionHelper.requireOwner(partyCode, authentication, session), PlanFeature.PROFILES);
        String email;
        String phone;
        try {
            email = BookingContact.email(bookingEmail);
            phone = BookingContact.phone(bookingPhone);
        } catch (IllegalArgumentException e) {
            // not the value: it is the DJ's contact, and the log is kept by the host
            log.info("Party [{}]: the contact for bookings not saved — not an e-mail address or a phone number", partyCode);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        partySettingsCommandService.updateSettings(partyCode, s -> {
            s.setBookingEmail(email);
            s.setBookingPhone(phone);
        });
        return REDIRECT_DASHBOARD;
    }

    /**
     * The DJ's tip link (V27): the guests see "💸 Napiwek dla DJ-a" on the party page and under an accepted request, and the link
     * on the QR print. Kept as an https address on one of the services ({@link TipLinks}); empty clears it. 400 and nothing saved
     * when it is not a page there.
     */
    @PostMapping("/dashboard/tip-link")
    public String updateTipLink(@RequestParam String partyCode, @RequestParam(required = false) String tip,
                                OAuth2AuthenticationToken authentication, HttpSession session) {
        planService.require(sessionHelper.requireOwner(partyCode, authentication, session), PlanFeature.TIPS);
        String tipUrl;
        try {
            tipUrl = TipLinks.tipUrl(Texts.oneLine(tip, PartySettingsEntity.LINK_MAX));
        } catch (IllegalArgumentException e) {
            log.info("Party [{}]: the tip link not saved — {}", partyCode, e.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        partySettingsCommandService.updateSettings(partyCode, s -> s.setTipUrl(tipUrl));
        return REDIRECT_DASHBOARD;
    }

    /**
     * The hosts' lists (V29), as the DJ edits them: "🚫 nie grać" and "⭐ koniecznie zagrać", one song or artist per line
     * ({@link SongList#tidy}); an empty one clears it.
     */
    @PostMapping("/dashboard/host-lists")
    public String updateHostLists(@RequestParam String partyCode, @RequestParam(required = false) String blocked,
                                  @RequestParam(required = false) String wanted,
                                  OAuth2AuthenticationToken authentication, HttpSession session) {
        planService.require(sessionHelper.require(partyCode, StaffPermission.HOST_LISTS, authentication, session),
                PlanFeature.HOST_LISTS);
        String blockedList = SongList.tidy(blocked);
        String wantedList = SongList.tidy(wanted);
        partySettingsCommandService.updateSettings(partyCode, s -> {
            s.setHostBlocked(blockedList);
            s.setHostWanted(wantedList);
        });
        return REDIRECT_DASHBOARD;
    }

    /**
     * The hosts' link (V29, {@code /h/{token}}): {@code link=new} makes one — a new secret, so a link given for the last event stops
     * working —, {@code link=off} takes it away.
     */
    @PostMapping("/dashboard/host-link")
    public String updateHostLink(@RequestParam String partyCode, @RequestParam String link,
                                 OAuth2AuthenticationToken authentication, HttpSession session) {
        planService.require(sessionHelper.require(partyCode, StaffPermission.HOST_LISTS, authentication, session),
                PlanFeature.HOST_LISTS);
        String token = switch (link) {
            case "new" -> CodeGenerator.generateSecret();
            case "off" -> null;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
        Instant madeAt = token == null ? null : Instant.now();
        partySettingsCommandService.updateSettings(partyCode, s -> {
            s.setHostToken(token);
            s.setHostTokenMadeAt(madeAt);   // it works 30 days (V37)
        });
        // a full page load: the page "Ustawienia imprezy" of the same party again (a co-organiser's too), at the card
        return REDIRECT_SETTINGS + "?party=" + partyCode + "#hostListsCard";
    }

    /**
     * The venue's kiosk link (V56, {@code /k/{token}}): {@code link=new} makes one — a new secret, so the old tablet's link stops
     * working; Pro —, {@code link=off} takes it away — any plan, as the logo and the library are deleted: without Pro a link made
     * before opens nothing, but it should not come back by itself with Pro. Whoever has the permission KIOSK. Sent in the background ({@code X-Requested-With:
     * fetch}, cards-in-place.js): the answer is the card alone, with the new link — the page stays where it is. Without the script, a
     * page load back to the card.
     */
    @PostMapping("/dashboard/kiosk-link")
    public String updateKioskLink(@RequestParam String partyCode, @RequestParam String link,
                                  @RequestHeader(value = "X-Requested-With", required = false) String requestedWith,
                                  OAuth2AuthenticationToken authentication, HttpSession session, Model model) {
        PartySettingsEntity party = sessionHelper.require(partyCode, StaffPermission.KIOSK, authentication, session);
        String token = switch (link) {
            case "new" -> {
                planService.require(party, PlanFeature.KIOSK);
                yield CodeGenerator.generateSecret();
            }
            case "off" -> null;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        };
        log.info("Party [{}]: the kiosk link {}", partyCode, token == null ? "taken away" : "made");
        PartySettingsEntity saved = partySettingsCommandService.updateSettings(partyCode, s -> s.setKioskToken(token));
        if (!"fetch".equals(requestedWith)) {
            return REDIRECT_SETTINGS + "?party=" + partyCode + "#kioskCard";
        }
        // the card as the page shows it, after the change
        PartyStaffService.Access access = sessionHelper.access(partyCode, authentication, session);
        model.addAttribute(ACCESS, access);
        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(PLAN, planService.view(party, access.owner()));
        model.addAttribute(KIOSK_LINK, saved.kioskLink(Texts.withoutTrailingSlash(rawBaseUrl)));
        model.addAttribute(CARD_SAVED, true);
        return "settings :: kioskCard";
    }

    /**
     * Updates the rate limiting and duplicate checking parameters for the party.
     */
    @PostMapping("/dashboard/limits")
    public String updateLimits(@RequestParam String partyCode,
                               @RequestParam double requestLimit,
                               @RequestParam double cooldownMinutes,
                               @RequestParam double duplicateCheckWindow,
                               OAuth2AuthenticationToken authentication, HttpSession session) {
        // without Pro every party has the defaults (V35): the form is not shown, and the server does not take it
        planService.require(sessionHelper.require(partyCode, StaffPermission.LIMITS, authentication, session),
                PlanFeature.GUEST_LIMITS);

        // Whole numbers within bounds (review item 5.4): the duplicate window is read from the database and sent to the AI with
        // every guest's request, so it has a ceiling; the guest limit's own ceilings only keep the numbers sensible. All three
        // the same way: a number with a fraction is rounded, not refused.
        int safeRequestLimit = wholeWithin(requestLimit, 1, MAX_REQUEST_LIMIT);
        int safeCooldownMinutes = wholeWithin(cooldownMinutes, 1, MAX_COOLDOWN_MINUTES);
        int safeDuplicateCheckWindow = wholeWithin(duplicateCheckWindow, 0, MAX_DUPLICATE_CHECK_WINDOW);

        partySettingsCommandService.updateSettings(partyCode, s -> {
            s.setRequestLimit(safeRequestLimit);
            s.setCooldownMinutes(safeCooldownMinutes);
            s.setDuplicateCheckWindow(safeDuplicateCheckWindow);
        });
        return REDIRECT_DASHBOARD;
    }

    /**
     * "Zmień kod imprezy" (V49, the organiser's alone — it makes their posters and cards dead): the party gets a new code, the old
     * one stops working for good ({@link PartyCodeService}) — against a guest who keeps the code and spams every party. A full page
     * load: "Ustawienia imprezy" of the new code, its card unfolded with the new code and the way to print it again. This browser's
     * panel follows at once; the organiser's other devices and the staff's open panels find the old code gone at their next poll
     * (a 403) and load their panel again, which is the new code's. {@value #CODE_CHANGES_PER_DAY} a day: more is a script, not a
     * DJ — said on the card, nothing changed.
     */
    @PostMapping("/dashboard/party-code")
    public String changePartyCode(@RequestParam String partyCode, OAuth2AuthenticationToken authentication, HttpSession session,
                                  RedirectAttributes redirectAttributes) {
        sessionHelper.requireOwner(partyCode, authentication, session);
        if (codeChanges.get(authentication.getName(), owner -> new AtomicInteger()).incrementAndGet() > CODE_CHANGES_PER_DAY) {
            log.info("Party [{}]: the code not changed — {} changes today already", partyCode, CODE_CHANGES_PER_DAY);
            redirectAttributes.addFlashAttribute(CODE_CHANGE_REFUSED, CODE_CHANGES_PER_DAY);
            return REDIRECT_SETTINGS + "?party=" + partyCode + "#partyCodeCard";
        }
        String newCode = partyCodeService.changeCode(partyCode);
        session.setAttribute(DjSessionHelper.SESSION_PARTY_CODE, newCode);
        redirectAttributes.addFlashAttribute(CODE_CHANGED, newCode);
        return REDIRECT_SETTINGS + "?party=" + newCode + "#partyCodeCard";
    }

    /** {@code value} rounded to a whole number within {@code min}..{@code max}; not a number at all is {@code min}. */
    static int wholeWithin(double value, int min, int max) {
        if (Double.isNaN(value)) {
            return min;
        }
        return (int) Math.round(Math.min(max, Math.max(min, value)));
    }
}

