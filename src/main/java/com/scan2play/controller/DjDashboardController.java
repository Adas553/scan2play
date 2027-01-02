package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.entity.SongRequestEntity;
import com.scan2play.model.HistoryFilter;
import com.scan2play.model.PanelNews;
import com.scan2play.model.PosterFont;
import com.scan2play.model.PosterTheme;
import com.scan2play.model.StaffPermission;
import com.scan2play.service.AiHealthMonitor;
import com.scan2play.service.DemoParty;
import com.scan2play.service.DjLibraryParser;
import com.scan2play.service.DjLibraryService;
import com.scan2play.util.AccountIds;
import com.scan2play.service.DjService;
import com.scan2play.service.EveningLists;
import com.scan2play.service.EventPlanService;
import com.scan2play.service.FreeAiLimit;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.LogoImage;
import com.scan2play.service.Mailer;
import com.scan2play.service.PartyScheduleService;
import com.scan2play.service.WelcomeEmailService;
import com.scan2play.service.PartySettingsCommandService;
import com.scan2play.service.PanelQueue;
import com.scan2play.service.PlayHistoryService;
import com.scan2play.service.PushNotificationService;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.PlanService;
import com.scan2play.service.StaffInvitationService;
import com.scan2play.service.QrCodeService;
import com.scan2play.service.QueueClearing;
import com.scan2play.service.WishPickList;
import com.scan2play.service.WishService;
import com.scan2play.service.PollService;
import com.scan2play.model.PlanFeature;
import com.scan2play.service.DjLibraryParser;
import com.scan2play.service.DjLibraryService;
import com.scan2play.util.SongList;
import com.scan2play.util.Texts;
import com.scan2play.util.Times;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static com.scan2play.controller.ViewAttributes.*;


/**
 * Controller responsible for DJ dashboard views and AJAX polling endpoints.
 * <p>
 * Handles:
 * <ul>
 *     <li>Main dashboard view</li>
 *     <li>Dashboard AJAX updates (polling by the queue's version)</li>
 *     <li>History view and history fragment</li>
 * </ul>
 * Party settings changes are handled by {@link DjPartySettingsController}.
 * Song queue actions are handled by {@link DjSongController}.
 */
@Controller
@RequestMapping("/dj")
@RequiredArgsConstructor
@Slf4j
public class DjDashboardController {

    private final DjService djService;
    private final PartySettingsCommandService partySettingsCommandService;
    private final QrCodeService qrCodeService;
    private final DjSessionHelper sessionHelper;
    private final PlayHistoryService playHistoryService;
    private final GuestRequestLimiter guestRequestLimiter;
    private final PushNotificationService pushNotificationService;
    private final PartyStaffService partyStaffService;
    private final StaffInvitationService staffInvitationService;
    private final PlanService planService;
    private final AiHealthMonitor aiHealthMonitor;
    private final PartyScheduleService partyScheduleService;
    private final WelcomeEmailService welcomeEmailService;
    /** The Free plan's AI checks an evening: the panel's line near it, its bar at it, the organiser's note the next day. */
    private final FreeAiLimit freeAiLimit;
    /** "Życzenia przed imprezą" (V68): the settings card's state, the invitation's print. */
    private final WishService wishService;
    /** "Pytanie do gości" (V74): the settings card's state. */
    private final PollService pollService;
    /** "Plan imprezy" (V77): tonight's plan above the queue, and "📋 z planu" on a request for one of its songs. */
    private final EventPlanService eventPlanService;
    /** The guests' songs of this evening's events, on the same card above the queue as the plan. */
    private final WishPickList wishPickList;

    /**
     * On every answer of the queue poll, a 204 too: the warnings above the queue that hold now, comma-separated —
     * {@value #FLAG_PARTY_FULL} (the party's 24-hour limit stops guest songs), {@value #FLAG_AI_DOWN} (the AI does not judge the
     * requests, {@code AiHealthMonitor}; the review of 2026-10-21, O2) — or {@value #FLAG_NONE}. The dashboard shows or hides its
     * warnings by it.
     */
    static final String GUEST_LIMITS_HEADER = "X-Guest-Limits";
    static final String FLAG_PARTY_FULL = "party-full";
    static final String FLAG_AI_DOWN = "ai-down";
    /** The Free plan's AI checks of the evening are used: the requests come unchecked ({@code FreeAiLimit}). */
    static final String FLAG_AI_LIMIT = "ai-limit";
    static final String FLAG_NONE = "none";

    /**
     * On every answer of the queue poll, a 204 too: how many requests the server limits have used now,
     * {@code <busiest network>,<party>[,<the Free plan's AI checks this evening>]} — the dashboard keeps its warnings near a limit current by it,
     * without a reload. The third only where the Free plan's limit applies ({@code FreeAiLimit.limitOf} &gt; 0).
     */
    static final String GUEST_LIMITS_USE_HEADER = "X-Guest-Limits-Use";

    /**
     * On every answer of the queue poll, a 204 too: {@code true} while the party is open, {@code false} once the DJ ended it — in any
     * window, so a second window (the DJ's phone) shows the "party closed" banner without a reload.
     */
    static final String PARTY_ACTIVE_HEADER = "X-Party-Active";
    /** The party's planned moments (V55), {@code PartyScheduleService.headerValue}: "open:<epoch s>,close:<epoch s>", either, or empty. */
    static final String PARTY_SCHEDULE_HEADER = "X-Party-Schedule";

    /**
     * The queue's version ({@link #queueVersion}): the poll sends the one it shows, and an unchanged queue is a 204 without a body. A
     * header of our own, not {@code ETag} / {@code If-None-Match}: the proxies in front of the server take the {@code ETag} off a page's
     * answer, so the panel would have none to send back and every poll would carry the whole queue, megabytes on a big evening. Without
     * an {@code ETag} Tomcat compresses the queue too (it leaves an answer with a strong one as it is).
     */
    static final String QUEUE_VERSION_HEADER = "X-Queue-Version";

    /** The history shows this many requests at first, and this many more each time the DJ asks for more. */
    static final int HISTORY_PAGE_SIZE = 50;

    /** The furthest back the history goes: the query stays bounded, and the list stays a list a person can use. */
    static final int HISTORY_MAX_LIMIT = 300;

    @Value("${scan2play.guest-url}")
    private String rawBaseUrl;

    private String cleanBaseUrl;

    /**
     * Sanitizes the guest URL once at startup to avoid repeated string operations during requests.
     */
    @PostConstruct
    public void init() {
        this.cleanBaseUrl = com.scan2play.util.Texts.withoutTrailingSlash(rawBaseUrl);
    }

    /**
     * On every answer of the queue poll, a 204 too: what the person may do at the party ({@code owner}, or the permissions' names) — a
     * window whose page was made with other permissions loads itself again (the organiser changed the person's role, V32).
     */
    static final String PANEL_ACCESS_HEADER = "X-Panel-Access";

    /**
     * On every answer of the queue poll, a 204 too, for whoever sees the plan card: tonight's plan's version ({@link #planVersion}) —
     * the card is drawn with the page, so a plan the hosts or another DJ changed during the evening (or one there is now) makes the
     * panel say "Plan wieczoru się zmienił — Odśwież" (plan-card.js).
     */
    static final String PLAN_TONIGHT_HEADER = "X-Plan-Tonight";

    /**
     * The DJ panel: the party {@code party} names, else the default panel ({@link DjSessionHelper#panel}); none at all — a person who
     * came by an invitation that did not work, or whose access was taken away — is the page "no-panel". A person back from Google's
     * login with an invitation waiting is asked "Dołączyć?" first ({@code /join/{token}}), and so is one whose Google address an
     * organiser invited (V34, {@code /dj/invitation}) — before any panel, so no DJ's party is made for someone who came to help.
     */
    @GetMapping("/dashboard")
    public String dashboard(@RequestParam(required = false) String party, Model model, OAuth2AuthenticationToken authentication,
                            HttpSession session) {
        Object pending = session.getAttribute(StaffController.SESSION_PENDING_INVITATION);
        if (pending != null) {
            session.removeAttribute(StaffController.SESSION_PENDING_INVITATION);
            return "redirect:/join/" + pending;
        }
        if (staffInvitationService.waitingFor(StaffController.verifiedAddress(authentication)).isPresent()) {
            return "redirect:/dj/invitation";
        }
        Optional<PartyStaffService.Access> panel = sessionHelper.panel(party, authentication, session);
        model.addAttribute(PANEL_NOTE, sessionHelper.takeNote(session).orElse(null));
        if (panel.isEmpty()) {
            return "no-panel";
        }
        PartyStaffService.Access access = panel.get();
        PartySettingsEntity settings = access.party();
        String partyCode = settings.getPartyCode();
        boolean owner = access.owner();

        log.info("DJ Dashboard access: ownerId={}, partyCode={}, owner={}", AccountIds.forLog(authentication.getName()), partyCode, owner);
        if (owner) {
            keepOwner(settings, authentication);
            // logged in while the news is there: its e-mail would only repeat their own panel (one write a news, not one a load)
            if (settings.getNewsSent() < PanelNews.NUMBER) {
                partySettingsCommandService.markNewsKnown(partyCode, PanelNews.NUMBER);
            }
        }

        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(IS_ACTIVE, settings.isActive());
        boolean welcome = owner && settings.getWelcomeDismissedAt() == null;
        model.addAttribute(WELCOME, welcome);
        // "Nowości" (V80): what is new, to the organiser of an account older than it, until closed — never beside the welcome
        model.addAttribute(NEWS, owner && !welcome && PanelNews.shows(settings));

        // --- Who works on it (V30, V32): the owner everything, the staff what the owner gave them; the panels to switch between ---
        model.addAttribute(IS_OWNER, owner);
        model.addAttribute(ACCESS, access);
        model.addAttribute(PANEL_ACCESS, accessValue(access));
        model.addAttribute(PARTY_NAME, PartyStaffService.nameOf(settings));
        List<PartyStaffService.Panel> panels = partyStaffService.panelsOf(authentication.getName());
        model.addAttribute(PANELS, panels);
        model.addAttribute(HAS_OWN_PARTY, owner || panels.stream().anyMatch(PartyStaffService.Panel::own));
        addSettings(model, settings, owner);

        // --- QR Code ---
        String guestUrl = guestUrl(partyCode);
        String qrCodeBase64Str = qrCodeService.generateQrCodeBase64(guestUrl, 250, 250);
        model.addAttribute(QR_CODE_BASE64, qrCodeBase64Str);
        model.addAttribute(PERMANENT_LINK, guestUrl);
        model.addAttribute(SITE_ADDRESS, siteAddress());   // "Nie masz drukarki?": where a guest types the code

        // --- Active Queue (Accepted songs only) ---
        List<SongRequestEntity> queue = addQueue(model, settings, djService.getDashboardQueue(partyCode));
        model.addAttribute(DEDICATIONS, djService.dedicationsOf(queue));   // the guests' dedications under their songs (V38)
        model.addAttribute(LIBRARY_MARKS, libraryMarks(settings, queue));   // "✓" / "?" / "✗" by the DJ's library (V41, V42)
        // "Ukryj „Nie masz”" beside the search: for anyone of the panel, while the party has a library its plan marks by
        model.addAttribute(LIBRARY_ON, planService.allows(settings, PlanFeature.LIBRARY) && djService.libraryOf(partyCode).isPresent());
        Optional<EventPlanService.Tonight> evening = tonight(settings);
        model.addAttribute(EVENING_LISTS, EveningLists.of(planService.asPlanned(settings), evening));
        // "Plan imprezy" (V77, Pro): tonight's event's plan above the queue, its songs marked in it — for whoever may see the events
        // (WISHES): the plan's notes hold names, and the privacy policy says who sees them
        boolean plans = planService.allows(settings, PlanFeature.WISHES) && access.may(StaffPermission.WISHES);
        EventPlanService.Tonight tonight = plans ? evening.orElse(null) : null;
        // with it tonight's guests' songs, to put into the queue (V92, DjWishQueueController): whoever may see them and work the queue
        model.addAttribute(EVENING_CARDS, EveningCard.of(tonight, plans && access.may(StaffPermission.QUEUE)
                ? wishPickList.tonight(settings, Instant.now()) : List.of()));
        model.addAttribute(PLAN_SONGS, plans ? SongList.of(eventPlanService.tonightSongs(partyCode, Instant.now())) : null);
        model.addAttribute(PLAN_TONIGHT_VERSION, plans ? planVersion(tonight) : null);
        // the hosts saved an event's plan the DJ's side has not opened since (V91): said above the queue at the page's load, not by
        // the poll — the plan's page or the list of events is where it is read. Tonight's event is said in its card instead: a line
        // of its own would be a second block about the same plan, with a second link to the same page
        List<EventPlanService.HostChange> hostChanges = plans
                ? eventPlanService.hostChanges(partyCode, Instant.now(), EventPlanService.MAX_HOST_CHANGES + 1) : List.of();
        boolean tonightChanged = tonight != null && hostChanges.stream().anyMatch(c -> c.eventId() == tonight.eventId());
        model.addAttribute(PLAN_TONIGHT_HOSTS_CHANGED, tonightChanged);
        model.addAttribute(PLAN_HOST_CHANGES, plans ? hostChanges.stream()
                .filter(c -> tonight == null || c.eventId() != tonight.eventId())
                .limit(EventPlanService.MAX_HOST_CHANGES).toList() : null);

        return "dashboard";
    }

    /**
     * The queue's rows, and what the lines above it say of it as a whole: how many wait, what the next night takes, what the last one took.
     *
     * @param waiting all of the party's waiting requests
     * @return the rows: all of them, or the part of a very long queue the panel shows ({@link PanelQueue})
     */
    private List<SongRequestEntity> addQueue(Model model, PartySettingsEntity settings, List<SongRequestEntity> waiting) {
        PanelQueue queue = PanelQueue.of(waiting);
        model.addAttribute(PANEL_QUEUE, queue);
        model.addAttribute(CLEARED_NIGHT, djService.lastCleared(settings.getPartyCode(), settings.getHistoryClearedAt()).orElse(null));
        model.addAttribute(HISTORY, queue.shown());
        return queue.shown();
    }

    /**
     * The queue's marks of the DJ's library (V41), with the tempo and the key of the DJ's track (V57): only with the plan that has it —
     * without Pro the library waits, unmarked.
     */
    private Map<Long, DjLibraryService.Match> libraryMarks(PartySettingsEntity settings, List<SongRequestEntity> songs) {
        return planService.allows(settings, PlanFeature.LIBRARY) ? djService.libraryMarksOf(settings.getPartyCode(), songs) : Map.of();
    }

    /**
     * The page "Ustawienia imprezy" (the design review, 2026-10-10): what a DJ sets before a party, not during it — the hosts' lists,
     * the profiles and the tip link, the guests' limits, this device. The panel keeps the vibe, "Kto gra" and the QR code, and lists
     * these as rows with their state that lead here. Each section only for whom may change it (V32: hidden, not greyed); a person
     * with none of them still has "To urządzenie". The party the page names ({@code ?party=}), as the panel; one the person may not
     * open is a 403.
     */
    @GetMapping("/settings")
    public String settingsPage(@RequestParam(required = false) String party, Model model, OAuth2AuthenticationToken authentication,
                               HttpSession session) {
        PartyStaffService.Access access = sessionHelper.access(party, authentication, session);
        PartySettingsEntity settings = access.party();
        model.addAttribute(PARTY_CODE, settings.getPartyCode());
        model.addAttribute(IS_ACTIVE, settings.isActive());   // the heading of every DJ's page (dj-nav)
        model.addAttribute(IS_OWNER, access.owner());
        model.addAttribute(ACCESS, access);
        model.addAttribute(PARTY_NAME, PartyStaffService.nameOf(settings));
        addSettings(model, settings, access.owner());
        // "✎" beside "Wydarzenia": the hosts save their plan before the party, when the DJ is not in the panel, and this
        // row is the way to the list of events (V91) — for whoever may see the events, with Pro (the hosts cannot save without it)
        model.addAttribute(PLAN_HOSTS_CHANGED_ANY, planService.allows(settings, PlanFeature.WISHES) && access.may(StaffPermission.WISHES)
                && !eventPlanService.hostChanges(settings.getPartyCode(), Instant.now(), 1).isEmpty());
        return "settings";
    }

    /** What the panel's settings and the page "Ustawienia imprezy" show: the party's own values and the server's limits' use. */
    private void addSettings(Model model, PartySettingsEntity settings, boolean owner) {
        String partyCode = settings.getPartyCode();
        if (owner) {
            model.addAttribute(STAFF, partyStaffService.staffOf(partyCode));
            // the DJ's library (V41): the organiser's card and its row in "Więcej" alone
            Optional<DjLibraryService.Info> library = djService.libraryOf(partyCode);
            model.addAttribute(LIBRARY_TRACKS, library.map(DjLibraryService.Info::tracks).orElse(null));
            model.addAttribute(LIBRARY_UPLOADED, library.map(info -> Times.day(info.uploadedAt())).orElse(null));
            model.addAttribute(LIBRARY_PLAYLIST, library.map(DjLibraryService.Info::playlist).orElse(null));
            // a rekordbox library uploaded before V57: its keys alone — uploaded again, the queue shows the tempo and the key
            model.addAttribute(LIBRARY_HINTS, settings.isLibraryHints());   // "Podpowiedzi gości" (V58)
            model.addAttribute(LIBRARY_OLD, library.map(info -> !info.withDetails() && info.format() == DjLibraryParser.Format.REKORDBOX)
                    .orElse(false));
            model.addAttribute(LIBRARY_MAX_BYTES, DjLibraryController.MAX_BYTES);
            model.addAttribute(LIBRARY_MAX_MB, DjLibraryController.MAX_BYTES / (1024 * 1024));
            // the DJ's logo (V45): the organiser's card shows the one saved, whatever the plan shows the guests
            model.addAttribute(DJ_LOGO, settings.logoPath());
            model.addAttribute(LOGO_MAX_BYTES, LogoImage.MAX_BYTES);
            model.addAttribute(LOGO_MAX_MB, LogoImage.MAX_BYTES / (1024 * 1024));
            model.addAttribute(LOGO_MAX_SIDE, LogoImage.MAX_SIDE);
        }
        // what the organiser's plan has (V35): the cards of a feature without Pro say so to the organiser, in place of their form;
        // what the party works with — the comment style, the guests' limits — is the plan's (the saved values wait for Pro)
        model.addAttribute(PLAN, planService.view(settings, owner));
        PartySettingsEntity planned = planService.asPlanned(settings);

        // --- When it opens and closes by itself (V55): the panel's line, the card "Godziny imprezy" ---
        model.addAttribute(SCHEDULE, partyScheduleService.view(settings, LocaleContextHolder.getLocale()));

        // --- Party State ---
        model.addAttribute(GLOBAL_VIBE, settings.getGlobalVibe());
        model.addAttribute(VIBE_NOTE, settings.getVibeNote());
        model.addAttribute(DJ_NAME, settings.getDjName());
        model.addAttribute(INSTAGRAM_URL, settings.getInstagramUrl());
        model.addAttribute(FACEBOOK_URL, settings.getFacebookUrl());
        model.addAttribute(TIKTOK_URL, settings.getTiktokUrl());
        model.addAttribute(BOOKING_EMAIL, settings.getBookingEmail());   // the contact for bookings (V67), with the profiles
        model.addAttribute(BOOKING_PHONE, settings.getBookingPhone());
        model.addAttribute(TIP_URL, settings.getTipUrl());
        model.addAttribute(COMMENT_STYLE, planned.getCommentStyle());
        model.addAttribute(DEDICATIONS_ON, settings.isDedicationsOn());   // the guests' dedications on or off (V38)
        model.addAttribute(GUEST_THEME, settings.getGuestTheme());   // "Motyw dla gości" (V59)
        model.addAttribute(GUEST_THEMES, com.scan2play.model.GuestTheme.values());
        model.addAttribute(MORNING_SUMMARY, settings.isMorningSummary());   // "Poranne podsumowanie" (V64), the organiser's card
        model.addAttribute(NEWS_EMAILS, settings.isNewsEmails());   // "Nowości mailem" (V80), the organiser's card
        // --- The hosts' lists (V29) and the link that lets them fill the lists ---
        model.addAttribute(HOST_BLOCKED, settings.getHostBlocked());
        model.addAttribute(HOST_WANTED, settings.getHostWanted());
        model.addAttribute(HOST_BLOCKED_COUNT, entries(settings.getHostBlocked()));
        model.addAttribute(HOST_WANTED_COUNT, entries(settings.getHostWanted()));
        model.addAttribute(SONG_LIST_MAX, SongList.MAX_LINES);
        // a link made more than 30 days ago (V37) is shown as none: it opens nothing, and "Utwórz link" makes a new one
        boolean hostLinkWorks = settings.hostLinkWorks(Instant.now());
        model.addAttribute(HOST_LINK, hostLinkWorks ? cleanBaseUrl + "/h/" + settings.getHostToken() : null);
        model.addAttribute(HOST_LINK_UNTIL, hostLinkWorks ? Times.day(PartySettingsEntity.linkWorksUntil(settings.getHostTokenMadeAt())) : null);
        // the venue's kiosk (V56): its link to copy and open on the tablet, or none
        model.addAttribute(KIOSK_LINK, settings.kioskLink(cleanBaseUrl));
        // "Życzenia przed imprezą" (V68): the card's state, the events collecting now
        model.addAttribute(WISH_OPEN, wishService.openEvents(partyCode));
        // "Pytanie do gości" (V74): the card's state, the question asked now
        model.addAttribute(POLL_ASKED, pollService.asked(partyCode).orElse(null));
        model.addAttribute(REQUEST_LIMIT, planned.getRequestLimit());
        model.addAttribute(COOLDOWN_MINUTES, planned.getCooldownMinutes());
        model.addAttribute(DUPLICATE_CHECK_WINDOW, planned.getDuplicateCheckWindow());

        // --- The server's guest limits (they are not the DJ's to set) and whether one stops guest songs now ---
        model.addAttribute(SERVER_LIMIT_PER_NETWORK, guestRequestLimiter.perClientLimit());
        model.addAttribute(SERVER_LIMIT_WINDOW_MINUTES, guestRequestLimiter.clientWindowMinutes());
        model.addAttribute(SERVER_LIMIT_PER_PARTY, guestRequestLimiter.perPartyLimit(partyCode));
        model.addAttribute(PARTY_REQUESTS_USED, guestRequestLimiter.partyRequestsUsed(partyCode));
        model.addAttribute(BUSIEST_NETWORK_REQUESTS_USED, guestRequestLimiter.busiestClientRequestsUsed(partyCode));
        model.addAttribute(PARTY_LIMIT_REACHED, guestRequestLimiter.isPartyLimitReached(partyCode));
        model.addAttribute(AI_DOWN, aiDown(partyCode));
        // the Free plan's AI checks of the evening (FreeAiLimit): the line near it, the bar at it; yesterday's, to the organiser only
        // and only when it was reached — the offer of Pro the next day, never during the party
        // — only when some came unchecked, and only until this evening's first request: a party the next evening (a wedding's
        // second day) is a party, and the note would be an offer of Pro during it
        FreeAiLimit.Use tonight = freeAiLimit.today(settings);
        model.addAttribute(FREE_AI, tonight);
        FreeAiLimit.Use yesterday = owner && tonight.asked() == 0 ? freeAiLimit.yesterday(settings) : null;
        model.addAttribute(FREE_AI_YESTERDAY, yesterday != null && yesterday.unchecked() > 0 ? yesterday : null);
        // the gift of Pro when the plans were switched on: until when, to the organiser it gives Pro to
        java.time.Instant giftEnds = owner ? planService.giftEndsFor(settings) : null;
        model.addAttribute(PLAN_GIFT_UNTIL, giftEnds == null ? null : Times.day(giftEnds.minusSeconds(1)));

        // --- Notifications on the DJ's devices (offered only when the server has the keys) ---
        model.addAttribute(PUSH_PUBLIC_KEY, pushNotificationService.publicKey());
    }

    // ---- The demo (DemoController, DemoParty): the panel of a party no one owns, shown to anyone, only to look at ----

    /** The demo's panel: as its owner sees it — every card, every button (the page's script keeps them from sending) — and the queue given. */
    void demoPanel(Model model, PartySettingsEntity settings, List<SongRequestEntity> queue) {
        PartyStaffService.Access access = demoAccess(settings);
        String partyCode = settings.getPartyCode();
        model.addAttribute(IS_ACTIVE, settings.isActive());
        model.addAttribute(IS_OWNER, true);
        model.addAttribute(PANEL_ACCESS, accessValue(access));
        model.addAttribute(PARTY_NAME, PartyStaffService.nameOf(settings));
        model.addAttribute(PANELS, List.of());
        model.addAttribute(HAS_OWN_PARTY, true);
        addSettings(model, settings, true);
        String guestUrl = guestUrl(partyCode);
        model.addAttribute(QR_CODE_BASE64, qrCodeService.generateQrCodeBase64(guestUrl, 250, 250));
        model.addAttribute(PERMANENT_LINK, guestUrl);
        model.addAttribute(SITE_ADDRESS, siteAddress());   // "Nie masz drukarki?": where a guest types the code
        demoQueue(model, settings, queue);
    }

    /** The demo's queue: the rows of the panel ({@code dashboard :: songTableBody}) for the queue given. */
    void demoQueue(Model model, PartySettingsEntity settings, List<SongRequestEntity> queue) {
        model.addAttribute(PARTY_CODE, settings.getPartyCode());
        model.addAttribute(ACCESS, demoAccess(settings));
        model.addAttribute(PLAN, planService.view(settings, true));
        model.addAttribute(HISTORY, queue);
        model.addAttribute(DEDICATIONS, djService.dedicationsOf(queue));
        model.addAttribute(EVENING_LISTS, EveningLists.of(planService.asPlanned(settings), Optional.empty()));   // the demo has no events
    }

    /** The demo's History tab: the fragment the panel's tab shows ({@code history :: historyTableContent}). */
    void demoHistory(Model model, PartySettingsEntity settings, int limit, String filter) {
        model.addAttribute(PARTY_CODE, settings.getPartyCode());
        model.addAttribute(IS_OWNER, true);
        model.addAttribute(ACCESS, demoAccess(settings));
        model.addAttribute(PLAN, planService.view(settings, true));
        addHistory(model, settings, limit, filter);
        model.addAttribute(HISTORY_HEADING, true);
    }

    private static PartyStaffService.Access demoAccess(PartySettingsEntity settings) {
        return new PartyStaffService.Access(settings, true, java.util.Set.of());
    }

    /** The entries of a hosts' list as stored ({@code SongList.tidy}: one per line), 0 for none. */
    static int entries(String list) {
        return list == null || list.isBlank() ? 0 : list.split("\n").length;
    }

    /**
     * What the organiser's Google account says of them, kept with the party — written only when it changed: their name for their
     * staff (V32: "Ola Kowalska" where the party has no "Kto gra", not its code), and their address to write to them about the
     * account and help (V48). Never the staff's: only the owner's panel calls it.
     */
    private void keepOwner(PartySettingsEntity settings, OAuth2AuthenticationToken authentication) {
        Object name = authentication.getPrincipal().getAttribute("name");
        String kept = Texts.oneLine(name == null ? null : name.toString(), PartySettingsEntity.OWNER_NAME_MAX);
        String ownerName = kept.isEmpty() ? null : kept;
        String ownerEmail = ownerEmail(authentication);
        String language = Mailer.languageOf(LocaleContextHolder.getLocale());   // the e-mails' language: the panel's (V64)
        if (!Objects.equals(ownerName, settings.getOwnerName()) || !Objects.equals(ownerEmail, settings.getOwnerEmail())
                || !language.equals(settings.getEmailLanguage())) {
            partySettingsCommandService.updateSettings(settings.getPartyCode(), s -> {
                s.setOwnerName(ownerName);
                s.setOwnerEmail(ownerEmail);
                s.setEmailLanguage(language);
            });
        }
        // the welcome e-mail (V64), once: sent off this request's thread after the address is committed — never waited for
        if (ownerEmail != null) {
            welcomeEmailService.sendLater(settings);
        }
    }

    /** The organiser's address as kept: only one Google verified — an unverified one could be anyone's — else null. */
    static String ownerEmail(OAuth2AuthenticationToken authentication) {
        String address = StaffController.verifiedAddress(authentication);
        return address == null || address.strip().length() > PartySettingsEntity.OWNER_EMAIL_MAX ? null : address.strip();
    }

    /**
     * "✕" or "Napisz do nas" on the panel's welcome card (V48): closed for good, on every device of the organiser's — the server
     * keeps it, not the browser. The organiser's alone; the staff never see the card. Written once: a second close keeps the first
     * time.
     */
    @PostMapping("/dashboard/welcome-dismiss")
    public ResponseEntity<Void> dismissWelcome(@RequestParam String partyCode, OAuth2AuthenticationToken authentication,
                                               HttpSession session) {
        PartySettingsEntity settings = sessionHelper.requireOwner(partyCode, authentication, session);
        if (settings.getWelcomeDismissedAt() == null) {
            partySettingsCommandService.updateSettings(partyCode, s -> {
                if (s.getWelcomeDismissedAt() == null) {
                    s.setWelcomeDismissedAt(Instant.now());
                }
            });
        }
        return ResponseEntity.noContent().build();
    }

    /**
     * "✕" on the panel's card "Nowości" (V80): this news closed for good, on every device of the organiser's. The organiser's alone,
     * as the card; a second close changes nothing.
     */
    @PostMapping("/dashboard/news-dismiss")
    public ResponseEntity<Void> dismissNews(@RequestParam String partyCode, OAuth2AuthenticationToken authentication,
                                            HttpSession session) {
        PartySettingsEntity settings = sessionHelper.requireOwner(partyCode, authentication, session);
        if (settings.getNewsSeen() < PanelNews.NUMBER) {
            partySettingsCommandService.updateSettings(partyCode, s -> s.setNewsSeen(Math.max(s.getNewsSeen(), PanelNews.NUMBER)));
        }
        return ResponseEntity.noContent().build();
    }

    /** The value of {@link #PANEL_ACCESS_HEADER}: "owner", or the permissions' names. */
    static String accessValue(PartyStaffService.Access access) {
        return access.owner() ? "owner" : StaffPermission.format(access.permissions());
    }

    /** The side of the QR code on the print page, in pixels: sharp on an A4 poster (the cards show it smaller). */
    static final int QR_PRINT_SIZE = 1000;

    /**
     * The party's QR code to print and put up: {@code layout=poster} — one A4 poster — or
     * {@code cards} — eight cards on a sheet to cut out and put on the tables — or {@code tent} — a table tent, one A4 sheet folded
     * across its middle (V50); the cards and the tents as many as the party's tables, numbered, when the DJ set them. The bar above it,
     * which is not printed, follows the DJ's language. Anything else is the poster.
     * <p>
     * With {@code wish} (V68, whoever has WISHES, Pro): the invitation of an event of "Życzenia przed imprezą" — the code and the
     * address of its guests' link, its own heading ("Jaką piosenkę chcesz usłyszeć?") and the event's name and day, in the look of
     * the occasion "Zaproszenie"; the editor shows its changes but saves none (the party's own print stays as the DJ saved it).
     */
    @GetMapping("/qr-print")
    public String qrPrint(@RequestParam(defaultValue = "poster") String layout, @RequestParam(required = false) String party,
                          @RequestParam(required = false) Long wish,
                          Model model, OAuth2AuthenticationToken authentication, HttpSession session, Locale locale) {
        // the staff's too (V30): the code is on the tables anyway, a bartender prints a new one
        // the profiles and the tip link as the organiser's plan has them (V35)
        PartyStaffService.Access access = sessionHelper.access(party, authentication, session);
        PartySettingsEntity settings = planService.asPlanned(access.party());
        String partyCode = settings.getPartyCode();
        String guestUrl = guestUrl(partyCode);
        WishService.Event invitation = null;
        if (wish != null) {
            planService.require(sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session), PlanFeature.WISHES);
            invitation = wishService.event(partyCode, wish).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            guestUrl = cleanBaseUrl + "/w/" + invitation.token();
            // a copy, never saved: the invitation's heading is ours, its line the event, its look the occasion "Zaproszenie"
            settings = settings.toBuilder().posterHeading(null).posterLine(invitationLine(invitation.name(), invitation.date()))
                    .posterTheme(PosterTheme.ELEGANT).posterFont(PosterFont.SCRIPT)
                    .posterAccent(null).posterPaper(null).posterTables(null).build();
        }
        model.addAttribute(PARTY_CODE, partyCode);
        // the DJ's profiles under the code: on paper the guests read them, "@djkoko" (V24)
        model.addAttribute(INSTAGRAM_URL, settings.getInstagramUrl());
        model.addAttribute(FACEBOOK_URL, settings.getFacebookUrl());
        model.addAttribute(TIKTOK_URL, settings.getTiktokUrl());
        model.addAttribute(TIP_URL, settings.getTipUrl());
        model.addAttribute(DJ_LOGO, settings.logoPath());
        model.addAttribute(PERMANENT_LINK, guestUrl);
        model.addAttribute(QR_CODE_BASE64, qrCodeService.generateQrCodeBase64(guestUrl, QR_PRINT_SIZE, QR_PRINT_SIZE));
        model.addAttribute(QR_LAYOUT, "cards".equals(layout) || "tent".equals(layout) ? layout : "poster");
        // the print as the DJ set it (V46): the words, the language, what of the DJ's it shows — and the editor for whom may change
        // the party's card "Impreza"; the parts left off are rendered hidden, so the editor's preview shows them again at once
        model.addAttribute(POSTER, settings);
        model.addAttribute(PRINT_LANG, settings.getPosterLanguage().printed(locale.getLanguage()));
        model.addAttribute(POSTER_EDIT, invitation != null || access.may(StaffPermission.VIBE));
        model.addAttribute(WISH_PRINT, invitation);
        model.addAttribute(POSTER_THEMES, PosterTheme.values());
        model.addAttribute(POSTER_FONTS, PosterFont.values());
        // the editor's line: the guests' look is set apart (V59) — an invitation's is its event's own (V69), changed on the event: the
        // party's, which acts on its page tonight, is not the invitation's
        model.addAttribute(GUEST_THEME, invitation != null ? invitation.theme() : settings.getGuestTheme());
        return "qr-print";
    }

    /**
     * The invitation's line: the event's name and its day, within the print's line ({@value PartySettingsEntity#POSTER_LINE_MAX}, the
     * cards' and the tents' room) — an event's name may be {@value WishService#NAME_MAX}: a long one is cut, at a space when one is
     * near the end, and the day stays whole.
     */
    public static String invitationLine(String name, LocalDate date) {
        String day = " · " + date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"));
        int room = PartySettingsEntity.POSTER_LINE_MAX - day.length();
        if (name.length() <= room) {
            return name + day;
        }
        String cut = name.substring(0, room - 1);   // "…" takes the last place
        if (Character.isHighSurrogate(cut.charAt(cut.length() - 1))) {
            cut = cut.substring(0, cut.length() - 1);   // never half an emoji
        }
        int space = cut.lastIndexOf(' ');
        return (space > room / 2 ? cut.substring(0, space) : cut).strip() + "…" + day;
    }

    /** The address the guests open: what the QR code holds. */
    private String guestUrl(String partyCode) {
        return cleanBaseUrl + "/p/" + partyCode;
    }

    /** The site's address to write by hand ("www.scan2play.com.pl"): its landing page takes a party's code. */
    private String siteAddress() {
        return cleanBaseUrl.replaceFirst("^https?://", "");
    }

    /**
     * Displays the history of played and rejected songs — the last {@code limit} entries of the kind {@code filter}
     * says (see {@link #addHistory}).
     */
    @GetMapping("/history-view")
    public String historyView(@RequestParam(defaultValue = "" + HISTORY_PAGE_SIZE) int limit,
                              @RequestParam(required = false) String filter, @RequestParam(required = false) String party,
                              Model model, OAuth2AuthenticationToken authentication, HttpSession session) {
        PartyStaffService.Access access = sessionHelper.access(party, authentication, session);
        PartySettingsEntity settings = sessionHelper.require(access.party().getPartyCode(), StaffPermission.HISTORY, authentication, session);
        String partyCode = settings.getPartyCode();

        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(IS_ACTIVE, settings.isActive());
        model.addAttribute(IS_OWNER, access.owner());
        model.addAttribute(ACCESS, access);
        model.addAttribute(PARTY_NAME, PartyStaffService.nameOf(settings));
        model.addAttribute(PLAN, planService.view(settings, access.owner()));
        addHistory(model, settings, limit, filter);

        return "history";
    }

    /**
     * Returns the history table as an HTML fragment for AJAX-based tab switching.
     * Used by the dashboard to load history without a full page reload,
     * so the DJ keeps their place on the page. "Show more" asks for the same fragment with a larger
     * {@code limit}, and a button of the filter (All / Played / Rejected) with another
     * {@code filter}.
     */
    @GetMapping("/history-view/fragment")
    public String historyFragment(@RequestParam String partyCode,
                                  @RequestParam(defaultValue = "" + HISTORY_PAGE_SIZE) int limit,
                                  @RequestParam(required = false) String filter, Model model,
                                  OAuth2AuthenticationToken authentication, HttpSession session) {
        PartyStaffService.Access access = sessionHelper.access(partyCode, authentication, session);
        PartySettingsEntity settings = sessionHelper.require(partyCode, StaffPermission.HISTORY, authentication, session);
        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(IS_OWNER, access.owner());
        model.addAttribute(ACCESS, access);
        model.addAttribute(PLAN, planService.view(settings, access.owner()));
        addHistory(model, settings, limit, filter);
        // The fragment lands under the dashboard's other panels: it gets a heading of its own (the standalone page has one)
        model.addAttribute(HISTORY_HEADING, true);
        return "history :: historyTableContent";
    }

    /**
     * Puts the last {@code limit} entries of the history in the model — songs of guests that played or were rejected — at least
     * one page, at most {@value #HISTORY_MAX_LIMIT}
     * (the queries are always bounded) — and what the "Show more" button needs: whether there are older ones to show
     * and the limit to ask for next. The entries are of the kind the filter says (a missing or unknown filter is
     * "all"); the filter goes into the model too, so that its button is the lit one.
     */
    private void addHistory(Model model, PartySettingsEntity settings, int requestedLimit, String filterParam) {
        int limit = Math.max(HISTORY_PAGE_SIZE, Math.min(requestedLimit, HISTORY_MAX_LIMIT));
        HistoryFilter filter = HistoryFilter.fromParam(filterParam);
        PlayHistoryService.Page page = playHistoryService.getHistory(settings.getPartyCode(), limit, filter);
        model.addAttribute(HISTORY_FILTER, filter.param());
        model.addAttribute(HISTORY, page.entries());
        model.addAttribute(HISTORY_CLEARED, playHistoryService.clearedByTheApp(settings.getPartyCode(), page.entries()));
        // an empty filter asks once more, for one entry of any kind (a bounded read, only then)
        model.addAttribute(HISTORY_ANY, !page.entries().isEmpty() || (filter != HistoryFilter.ALL
                && !playHistoryService.getHistory(settings.getPartyCode(), 1, HistoryFilter.ALL).entries().isEmpty()));
        model.addAttribute(HISTORY_HAS_MORE, page.hasMore() && limit < HISTORY_MAX_LIMIT);
        model.addAttribute(HISTORY_NEXT_LIMIT, Math.min(limit + HISTORY_PAGE_SIZE, HISTORY_MAX_LIMIT));
    }

    /**
     * Tonight's plan as one short text that changes with it — its event, moments and lists ("-": none). Not with the DJ's ★: they
     * pick songs on the same screens the panel says "Plan wieczoru się zmienił" on. Kept 30 s with the plan
     * (EventPlanService.tonight), so asking for it every 3 s costs no query.
     */
    public static String planVersion(EventPlanService.Tonight tonight) {
        return tonight == null || !tonight.planned() ? "-" : Integer.toHexString(Objects.hash(tonight.eventId(), tonight.name(),
                tonight.evening(), tonight.moments(), tonight.blocked(), tonight.wanted()));
    }

    /** Tonight's event of a party whose plan has them; its lists work for the whole party, whoever of the staff looks. */
    private Optional<EventPlanService.Tonight> tonight(PartySettingsEntity settings) {
        return planService.allows(settings, PlanFeature.WISHES) ? eventPlanService.tonight(settings.getPartyCode(), Instant.now())
                : Optional.empty();
    }

    /**
     * AJAX polling endpoint that returns a partial HTML fragment of the song request table.
     * <p>
     * The poll names the version of the queue it shows ({@link #QUEUE_VERSION_HEADER}): unchanged since, the answer is a 204 without a
     * body. This avoids unnecessary Thymeleaf rendering, reduces bandwidth, and prevents the client-side DOM replacement
     * that would reset any active column sorting.
     */
    @GetMapping("/dashboard/updates")
    public String getDashboardUpdates(@RequestParam String partyCode, Model model,
                                      HttpServletRequest request, HttpServletResponse response,
                                      OAuth2AuthenticationToken authentication, HttpSession session) {
        // the owner or anyone of the staff (V30); an access taken away is a 403 — the page loads itself again and says so
        PartyStaffService.Access access = sessionHelper.access(partyCode, authentication, session);
        PartySettingsEntity settings = access.party();
        response.setHeader(PANEL_ACCESS_HEADER, accessValue(access));
        // Not part of the version: the warnings follow the limits even while the queue stays the same
        FreeAiLimit.Use freeAi = freeAiLimit.today(settings);
        response.setHeader(GUEST_LIMITS_HEADER, guestLimitFlags(partyCode, freeAi));
        // the third number only where the Free plan's limit applies: while the plans are off the header stays as it was, and a panel
        // opened before a deploy (whose polling.js takes exactly two numbers) keeps following the limits
        response.setHeader(GUEST_LIMITS_USE_HEADER, guestRequestLimiter.busiestClientRequestsUsed(partyCode)
                + "," + guestRequestLimiter.partyRequestsUsed(partyCode) + (freeAi.limit() > 0 ? "," + freeAi.asked() : ""));
        response.setHeader(PARTY_ACTIVE_HEADER, String.valueOf(settings.isActive()));
        // …and its plan (V55): the panel hides a planned moment's line once it is applied, cancelled or made pointless
        response.setHeader(PARTY_SCHEDULE_HEADER, PartyScheduleService.headerValue(settings));

        // --- Lightweight fingerprint check (avoids full query + render) ---
        // the lists too, the party's and tonight's event's: a song becomes ⭐ when the hosts add it, with the queue as it was (or 🚫, one
        // the DJ added, V44), or ★. As the organiser's plan has them (V35), with the tips: a change of the plan sends the rows again
        PartySettingsEntity planned = planService.asPlanned(settings);
        PlanService.View plan = planService.view(settings, access.owner());
        String fingerprint = djService.getQueueFingerprint(partyCode);
        // a new library (V41) marks the same queue anew: its upload's moment is part of the version (only with the plan that shows marks)
        String library = plan.allows("LIBRARY") ? djService.libraryOf(partyCode)
                .map(info -> "-l" + Long.toHexString(info.uploadedAt().toEpochMilli())).orElse("") : "";
        Optional<EventPlanService.Tonight> evening = tonight(settings);
        String marks = EveningLists.version(planned, evening) + (plan.allows("TIPS") ? "" : "-f") + library;
        // tonight's plan's songs (V77): a request becomes "📋 z planu" when the plan names it, with the queue as it was
        boolean plans = plan.allows("WISHES") && access.may(StaffPermission.WISHES);
        String planSongs = plans ? eventPlanService.tonightSongs(partyCode, Instant.now()) : null;
        if (plans) {
            response.setHeader(PLAN_TONIGHT_HEADER, planVersion(evening.orElse(null)));
        }
        marks += planSongs == null ? "" : "-p" + Integer.toHexString(planSongs.hashCode());
        if (alreadyShown(queueVersion(fingerprint + marks), request, response)) {
            return null;  // response is short-circuited — Spring skips view resolution
        }

        // --- Full render (queue changed) ---
        // The list read now, not the 3 s cache the guests' page fills: a request committed after the cache was filled would get
        // the new version over the old list, and every later poll a 204 — the request never shown (review 2026-10-14 K1)
        List<SongRequestEntity> waiting = addQueue(model, settings, djService.getWaiting(partyCode));
        model.addAttribute(DEDICATIONS, djService.dedicationsOf(waiting));
        model.addAttribute(LIBRARY_MARKS, libraryMarks(settings, waiting));
        model.addAttribute(EVENING_LISTS, EveningLists.of(planned, evening));
        model.addAttribute(PLAN_SONGS, planSongs == null ? null : SongList.of(planSongs));
        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(ACCESS, access);   // the rows' buttons by the person's permissions (V32)
        model.addAttribute(PLAN, plan);       // and by the organiser's plan (V35): no 💸 without Pro
        model.addAttribute(FREE_AI, freeAi);  // "bez oceny AI" names the Free plan only where its limit applies
        return "dashboard :: songTableBody";
    }

    /**
     * "Odblokuj prośby gości" in the warning above the queue (review 2026-10-14 W4): the party's 24-hour limit of guest requests starts
     * again — one guest with a script could spend it and leave every other guest refused until the next day. For whom may set the
     * guests' limits (the organiser, a person of the staff with LIMITS); not a feature of a plan — it is the server's limit, the same
     * for every party. The next poll of every window says the limit is no longer reached (X-Guest-Limits).
     */
    @PostMapping("/dashboard/guest-limit-reset")
    public String resetGuestLimit(@RequestParam String partyCode, OAuth2AuthenticationToken authentication, HttpSession session) {
        sessionHelper.require(partyCode, StaffPermission.LIMITS, authentication, session);
        guestRequestLimiter.resetParty(partyCode);
        return REDIRECT_DASHBOARD + "?party=" + partyCode;
    }

    /**
     * The version of a queue whose rows {@code rows} stands for: with today's date, as the rows say "dziś" and "wczoraj", and the next
     * clearing, as they say how many it takes — a panel open past midnight, or past the clearing, gets them anew.
     */
    static String queueVersion(String rows) {
        return queueVersion(rows, Instant.now());
    }

    static String queueVersion(String rows, Instant now) {
        return "q-" + rows + "-d" + now.atZone(Times.DISPLAY_ZONE).toLocalDate().toEpochDay() + "-c" + QueueClearing.next(now).getEpochSecond();
    }

    /** Puts the queue's version on the answer; when the poll already shows it, the answer is a 204 and nothing is to be rendered. */
    static boolean alreadyShown(String version, HttpServletRequest request, HttpServletResponse response) {
        response.setHeader(QUEUE_VERSION_HEADER, version);
        if (!version.equals(request.getHeader(QUEUE_VERSION_HEADER))) {
            return false;
        }
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
        return true;
    }

    /** The value of {@link #GUEST_LIMITS_HEADER}. */
    private String guestLimitFlags(String partyCode, FreeAiLimit.Use freeAi) {
        List<String> flags = new ArrayList<>(3);
        if (guestRequestLimiter.isPartyLimitReached(partyCode)) {
            flags.add(FLAG_PARTY_FULL);
        }
        if (aiDown(partyCode)) {
            flags.add(FLAG_AI_DOWN);
        }
        if (freeAi.reached()) {
            flags.add(FLAG_AI_LIMIT);
        }
        return flags.isEmpty() ? FLAG_NONE : String.join(",", flags);
    }

    /** Whether the panel says the AI does not judge the requests now — never the demo's, which asks no AI. */
    private boolean aiDown(String partyCode) {
        return !DemoParty.isDemo(partyCode) && aiHealthMonitor.isAiDown();
    }
}

