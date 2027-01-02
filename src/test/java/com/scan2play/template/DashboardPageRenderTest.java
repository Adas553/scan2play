package com.scan2play.template;

import com.scan2play.config.SecurityConfig;
import com.scan2play.controller.DjDashboardController;
import com.scan2play.controller.DjSessionHelper;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.entity.SongRequestEntity;
import com.scan2play.model.HistoryEntry;
import com.scan2play.model.HistoryFilter;
import com.scan2play.model.VibeType;
import com.scan2play.service.DjService;
import com.scan2play.model.StaffPermission;
import com.scan2play.model.StaffRole;
import com.scan2play.service.PartySettingsCommandService;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.PlayHistoryService;
import com.scan2play.service.PushNotificationService;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.QrCodeService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.ui.ConcurrentModel;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Renders the real {@code dashboard.html} — the whole page, with the real message bundles and the model that the real
 * {@link DjDashboardController#dashboard} puts together (its services are mocks) — and checks what the page's scripts depend
 * on: the ids of the buttons, the party code, the CSRF meta tags, the scripts.
 * <p>
 * It is an ordinary unit test that also leaves its result in {@code target/browser-harness/}: the browser tests
 * ({@code src/test/browser}, see its README) serve those files and run the real scripts on them. Nothing here needs a browser.
 * <ul>
 *   <li>{@code dashboard.html} — the party in Polish, two requests in the queue;</li>
 *   <li>{@code dashboard-en.html} — the same party in English;</li>
 *   <li>{@code history-<filter>[-more].html} — the History tab's fragment;</li>
 *   <li>{@code csp.txt} — the real Content-Security-Policy.</li>
 * </ul>
 */
class DashboardPageRenderTest {

    private static final String PARTY = "HARN1";
    private static final Path OUT = Path.of("target", "browser-harness");
    private static final Locale PL = Locale.forLanguageTag("pl");

    private static SpringTemplateEngine engine;

    @BeforeAll
    static void setUpEngine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");

        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        messages.setFallbackToSystemLocale(false);

        engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.setTemplateEngineMessageSource(messages);
    }

    /** Tonight's party plan as the dashboard asks for it (V77): none, unless a test sets one (and puts this one back). */
    private static com.scan2play.service.EventPlanService eventPlans = mock(com.scan2play.service.EventPlanService.class);

    /** Tonight's events' wishes as the dashboard asks for them (V92): none, unless a test sets them (and puts this back). */
    private static com.scan2play.service.WishService wishEvents = mock(com.scan2play.service.WishService.class);

    /** What the controller does for a DJ with these settings, rendered like the view resolver would. */
    /** What the last night took off the queue ({@code DjService.lastCleared}); none unless a test says so. */
    private static DjService.ClearedNight clearedNight;

    private static String renderDashboard(PartySettingsEntity settings, List<SongRequestEntity> queue, Locale locale) {
        return renderDashboard(settings, queue, locale, new GuestRequestLimiter(30, 10, 300, ""));
    }

    private static String renderDashboard(PartySettingsEntity settings, List<SongRequestEntity> queue, Locale locale,
                                          GuestRequestLimiter limiter) {
        com.scan2play.service.PartyStaffService staff = mock(com.scan2play.service.PartyStaffService.class);
        when(staff.staffOf(PARTY)).thenReturn(List.of(com.scan2play.entity.PartyStaffEntity.builder().id(7L).partyCode(PARTY)
                .memberId("kasia").memberName("Kasia").joinedAt(java.time.Instant.now()).build()));
        return renderDashboard(settings, queue, locale, limiter, ownerToken(), staff, new MockHttpSession(),
                new PartyStaffService.Access(settings, true, StaffPermission.all()), null);
    }

    /**
     * The same for {@code user} — the owner, or someone on the party's staff (V30) with what they may do there (V32) — with the staff
     * service given and the note the panel shows ({@code DjSessionHelper.Note}, or null).
     */
    private static String renderDashboard(PartySettingsEntity settings, List<SongRequestEntity> queue, Locale locale,
                                          GuestRequestLimiter limiter, OAuth2AuthenticationToken user,
                                          PartyStaffService staff, MockHttpSession session, PartyStaffService.Access access,
                                          DjSessionHelper.Note note) {
        return renderDashboard(settings, queue, locale, limiter, user, staff, session, access, note, com.scan2play.service.Plans.off());
    }

    /** The same with the plans as {@code plans} decides them (V35). */
    private static String renderDashboard(PartySettingsEntity settings, List<SongRequestEntity> queue, Locale locale,
                                          GuestRequestLimiter limiter, OAuth2AuthenticationToken user,
                                          PartyStaffService staff, MockHttpSession session, PartyStaffService.Access access,
                                          DjSessionHelper.Note note, com.scan2play.service.PlanService plans) {
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        DjService djService = mock(DjService.class);
        QrCodeService qrCodeService = mock(QrCodeService.class);
        when(sessionHelper.panel(any(), any(), any())).thenReturn(java.util.Optional.of(access));
        when(sessionHelper.takeNote(any())).thenReturn(java.util.Optional.ofNullable(note));
        when(djService.getDashboardQueue(PARTY)).thenReturn(queue);
        when(djService.dedicationsOf(queue)).thenReturn(dedications);
        when(djService.libraryMarksOf(PARTY, queue)).thenReturn(libraryMarks);
        when(djService.libraryOf(PARTY)).thenReturn(library);
        when(djService.lastCleared(org.mockito.ArgumentMatchers.eq(PARTY), any())).thenReturn(java.util.Optional.ofNullable(clearedNight));
        when(qrCodeService.generateQrCodeBase64(anyString(), anyInt(), anyInt())).thenReturn(null);

        DjDashboardController controller = new DjDashboardController(djService, mock(PartySettingsCommandService.class),
                qrCodeService, sessionHelper, mock(PlayHistoryService.class), limiter, push, staff, mock(com.scan2play.service.StaffInvitationService.class), plans, new com.scan2play.service.AiHealthMonitor(), com.scan2play.service.PartySchedules.of(mock(PartySettingsCommandService.class), com.scan2play.service.PartySchedules.FRIDAY_NOON), mock(com.scan2play.service.WelcomeEmailService.class), freeAiLimit, wishEvents, org.mockito.Mockito.mock(com.scan2play.service.PollService.class), eventPlans, wishPicks);
        ReflectionTestUtils.setField(controller, "rawBaseUrl", "http://localhost:8080/");
        controller.init();

        ConcurrentModel model = new ConcurrentModel();
        // the request's language, as the app's LocaleResolver sets it (the plan's words, V55, are made in the controller)
        org.springframework.context.i18n.LocaleContextHolder.setLocale(locale);
        String view;
        try {
            view = controller.dashboard(null, model, user, session);
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();
        }
        assertThat(view).isEqualTo("dashboard");

        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(
                JakartaServletWebApplication.buildApplication(servletContext)
                        .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()),
                locale);
        context.setVariables(model.asMap());
        // what LanguageSwitchAdvice adds to every page's model (the footer's and the menu's "Polski · English")
        context.setVariable("langSwitch", new com.scan2play.controller.LanguageSwitchAdvice.LanguageSwitch(
                "/dj/dashboard?party=" + PARTY + "&lang=pl", "/dj/dashboard?party=" + PARTY + "&lang=en"));
        // what Spring Security's CsrfRequestDataValueProcessor / the `_csrf` request attribute give the real page
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "harness-csrf-token"));
        return engine.process(view, context);
    }

    /**
     * "Nie masz drukarki?" under the empty queue's "Drukuj": the link to the guests' chat, the TV, and the code to write by hand
     * with the site's address, where a guest types it (the landing page's "Wpisz kod imprezy"). Folded: a <details>, no script.
     */
    @Test
    void anEmptyQueue_tellsTheWaysWithoutAPrinter() {
        String html = renderDashboard(party(), List.of(), PL);
        String hint = noPrinter(html);
        assertThat(hint).startsWith("<details").doesNotContain(" open").contains(">🖨 Nie masz drukarki?<",
                "Wyślij gościom link", "„Kopiuj link” wyżej", "href=\"/p/" + PARTY + "/tv?lang=pl\"", "id=\"noPrinterTv\" class=\"link-info\"",
                "Napisz mazakiem na kartce adres i kod");
        // the sheet as it should look: the site's address, then the code — both, so the address is not left off
        String sheet = hint.substring(hint.indexOf("id=\"noPrinterSheet\""));
        assertThat(sheet).containsPattern("localhost:8080</span>\\s*<span><span>kod:</span>\\s*<strong[^>]*id=\"noPrinterCode\">" + PARTY + "<");
        assertThat(html.indexOf("id=\"noPrinter\"")).as("inside the empty queue's block").isGreaterThan(html.indexOf("id=\"queueEmpty\""));
        assertThat(noPrinter(renderDashboard(party(), List.of(), Locale.ENGLISH))).contains(">🖨 No printer?<",
                "Write the address and the code", "<span>code:</span>", "localhost:8080").doesNotContain("??");
    }

    /**
     * Above the queue a warning from 80 % of a server limit: the party's day, under it ("wyczerpany" takes over at the limit), and one
     * network's ten minutes (the review of 2026-10-28: it was said only by the row "Limity gości" of "Więcej", which is gone).
     */
    @Test
    void nearAServerLimit_theQueueSaysIt() {
        GuestRequestLimiter limiter = new GuestRequestLimiter(30, 10, 300, "");
        String calm = renderDashboard(party(), List.of(), PL, limiter);
        assertThat(element(calm, "data-limit-near=\"network\"")).contains("hidden=\"hidden\"");
        assertThat(element(calm, "data-limit-near=\"party\"")).contains("hidden=\"hidden\"");

        for (int i = 0; i < 24; i++) {
            limiter.tryAcquire("203.0.113.7", PARTY);
        }
        String network = renderDashboard(party(), List.of(), PL, limiter);
        assertThat(element(network.substring(network.indexOf("id=\"guestLimitWarnings\"")), "data-limit-near=\"network\""))
                .doesNotContain("hidden", "data-below").endsWith(">Jedna sieć (np. Wi-Fi lokalu): 24 z 30 próśb w 10 minut")
                .contains("data-template=\"Jedna sieć (np. Wi-Fi lokalu): {used} z {limit} próśb w 10 minut\"");

        GuestRequestLimiter busy = new GuestRequestLimiter(0, 10, 300, "");
        for (int i = 0; i < 250; i++) {
            busy.tryAcquire("203.0.113." + (i % 200), PARTY);
        }
        String party = renderDashboard(party(), List.of(), PL, busy);
        String warning = party.substring(party.indexOf("id=\"guestLimitWarnings\""));
        assertThat(element(warning, "data-limit-near=\"party\"")).doesNotContain("hidden").endsWith(">Impreza: 250 z 300 próśb na dobę")
                .contains("data-below=\"true\"", "data-template=\"Impreza: {used} z {limit} próśb na dobę\"");
    }

    /** "Nie masz drukarki?": its whole <details>. */
    private static String noPrinter(String html) {
        int at = html.indexOf("id=\"noPrinter\"");
        assertThat(at).as("noPrinter").isPositive();
        return html.substring(html.lastIndexOf("<details", at), html.indexOf("</details>", at));
    }

    /** One element, from its opening tag to the end of its text, found by a piece of its opening tag. */
    private static String element(String html, String piece) {
        int at = html.indexOf(piece);
        assertThat(at).as(piece).isPositive();
        int start = html.lastIndexOf("<", at);
        return html.substring(start, html.indexOf("</", at));
    }

    private static OAuth2AuthenticationToken ownerToken() {
        return new OAuth2AuthenticationToken(
                new DefaultOAuth2User(AuthorityUtils.createAuthorityList("ROLE_USER"), Map.of("sub", "owner"), "sub"),
                AuthorityUtils.createAuthorityList("ROLE_USER"), "google");
    }

    /**
     * Notifications on the server, with a public key of the right shape (made here): the page offers the switch "🔔 Powiadomienia
     * na tym urządzeniu" (the browser scenario {@code push}).
     */
    private static PushNotificationService pushWithKey() {
        try {
            java.security.KeyPairGenerator generator = java.security.KeyPairGenerator.getInstance("EC");
            generator.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
            PushNotificationService push = mock(PushNotificationService.class);
            when(push.publicKey()).thenReturn(com.scan2play.VapidKeyGenerator.publicKeyBase64Url(
                    (java.security.interfaces.ECPublicKey) generator.generateKeyPair().getPublic()));
            return push;
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** This evening's events' songs for the card above the queue: none, unless a test says so. */
    private static com.scan2play.service.WishPickList wishPicks = mock(com.scan2play.service.WishPickList.class);

    /**
     * This evening's event on its card above the queue (V77, variant B): its name, the lists that work by themselves, under "Plan (4)"
     * every moment with its time, song and note, a ✓ for each, and the link to the plan's page — and "📋 z planu" on a request for one of
     * its songs. Without an event tonight: no card, no mark. {@code dashboard-plan.html} for the browser tests ({@code scenarios/plan-card.js}).
     */
    @Test
    void tonightsPlan_isAboveTheQueue_andItsSongsAreMarked() throws IOException {
        com.scan2play.service.EventPlanService plans = mock(com.scan2play.service.EventPlanService.class);
        java.time.LocalDate evening = com.scan2play.service.EveningSummaryService.eveningOf(java.time.Instant.now());
        com.scan2play.service.EventPlanService.Moment oczepiny =
                new com.scan2play.service.EventPlanService.Moment("Oczepiny", java.time.LocalTime.of(0, 30), null, null);
        com.scan2play.service.EventPlanService.Tonight tonight = new com.scan2play.service.EventPlanService.Tonight(7L,
                "Wesele Ani i Kuby", evening, List.of(
                        new com.scan2play.service.EventPlanService.Moment("Podziękowania dla rodziców", java.time.LocalTime.of(21, 0),
                                "Wilki - Baśka", "imiona: Ewa i Marek"),
                        new com.scan2play.service.EventPlanService.Moment("Tort", java.time.LocalTime.of(23, 0), null, "DJ wybiera"),
                        oczepiny,
                        new com.scan2play.service.EventPlanService.Moment("Ostatni taniec", null, "Zespół - Na Koniec", null)),
                "Disco polo", null, List.of());
        when(plans.tonight(org.mockito.ArgumentMatchers.eq(PARTY), any())).thenReturn(java.util.Optional.of(tonight));
        when(plans.tonightSongs(org.mockito.ArgumentMatchers.eq(PARTY), any())).thenReturn("Wilki - Baśka\nZespół - Na Koniec");
        String html;
        String bartender;
        String secondDj;
        try {
            eventPlans = plans;
            html = renderDashboard(party(), List.of(song(1, "Wilki - Baśka"), song(2, "sanah - Szampan")), PL);
            // the plan's notes hold names: only whoever may see the events (WISHES), as the privacy policy says
            bartender = renderDashboard(party(), List.of(song(1, "Wilki - Baśka")), PL, new GuestRequestLimiter(30, 10, 300, ""),
                    ownerToken(), mock(PartyStaffService.class), new MockHttpSession(),
                    new PartyStaffService.Access(party(), false, java.util.EnumSet.of(StaffPermission.QUEUE)), null);
            secondDj = renderDashboard(party(), List.of(song(1, "Wilki - Baśka")), PL, new GuestRequestLimiter(30, 10, 300, ""),
                    ownerToken(), mock(PartyStaffService.class), new MockHttpSession(),
                    new PartyStaffService.Access(party(), false, java.util.EnumSet.of(StaffPermission.QUEUE, StaffPermission.WISHES)), null);
        } finally {
            eventPlans = mock(com.scan2play.service.EventPlanService.class);
        }

        assertWhatTheScriptsNeed(html);
        assertThat(html).doesNotContain("??");
        assertThat(html).contains("id=\"eveningCard7\"", "data-plan-event=\"7\"", "data-key=\"Oczepiny|00:30\"",
                "data-at=\"" + tonight.at(oczepiny) + "\"",
                ">Dziś: Wesele Ani i Kuby<", "href=\"/dj/wishes/7/plan?party=" + PARTY + "\"", ">Plan (4)<", ">🚫 nie grać 1<",
                "data-time=\"23:00\"", "data-time=\"00:30\"", "data-label=\"Oczepiny\"", "data-song=\"Zespół - Na Koniec\"",
                ">imiona: Ewa i Marek<", "aria-label=\"Odhacz: Tort\"", "data-text-in=\"za {0} min\"")
                .as("no songs of the guests: no button for them").doesNotContain("data-wishes-", ">★ wybrane");
        assertThat(html.substring(html.indexOf("data-evening-lists"), html.indexOf("data-evening-always")))
                .as("the event has no songs to play: the ⭐ is the party's").doesNotContain(">⭐ koniecznie");
        assertThat(html).as("without a script the folded plan does not open: a link to its page")
                .containsPattern("<noscript><a[^>]*href=\"/dj/wishes/7/plan\\?party=" + PARTY + "\"[^>]*>Otwórz plan →</a></noscript>");
        assertThat(html.indexOf("data-evening-card")).as("above the queue").isLessThan(html.indexOf("id=\"queueList\""));
        String wilki = html.substring(html.indexOf("Wilki - Baśka", html.indexOf("id=\"queueList\"")));
        assertThat(wilki.substring(0, wilki.indexOf("</tr>"))).as("the plan's song marked").contains(">📋 z planu<");
        String szampan = html.substring(html.indexOf("sanah - Szampan", html.indexOf("id=\"queueList\"")));
        assertThat(szampan.substring(0, szampan.indexOf("</tr>"))).as("another song not").doesNotContain("z planu");
        assertThat(html.substring(html.indexOf("data-key=\"Ostatni taniec|\""))).as("no time: no data-at")
                .startsWith("data-key=\"Ostatni taniec|\" data-label=");
        assertThat(html).as("the plan's version as drawn, the notice of a change hidden till the poll brings another").contains(
                "id=\"planTonightVersion\" value=\"" + com.scan2play.controller.DjDashboardController.planVersion(tonight) + "\"")
                .containsPattern("id=\"planChanged\"[^>]*hidden");
        write("dashboard-plan.html", html);
        assertThat(bartender).as("no WISHES: no version either").doesNotContain("id=\"planTonightVersion\"");
        assertThat(bartender).as("no WISHES: no card, no mark").doesNotContain("data-evening-card", "z planu<");
        assertThat(secondDj).as("WISHES: the card").contains("data-evening-card");

        assertThat(renderDashboard(party(), List.of(song(1, "Wilki - Baśka")), PL)).as("no plan tonight: no card, no mark")
                .doesNotContain("data-evening-card", "z planu<");
    }

    /**
     * The party's own lists work on an event's evening too: its card says so beside the event's, or a line written for one wedding would
     * turn songs down at the next one unseen. The link to change them only for whoever may.
     */
    @Test
    void thePartysOwnLists_areSaidOnTheEveningsCard() throws IOException {
        com.scan2play.service.EventPlanService plans = mock(com.scan2play.service.EventPlanService.class);
        when(plans.tonight(org.mockito.ArgumentMatchers.eq(PARTY), any())).thenReturn(java.util.Optional.of(
                new com.scan2play.service.EventPlanService.Tonight(7L, "Osiemnastka B",
                        com.scan2play.service.EveningSummaryService.eveningOf(java.time.Instant.now()), List.of(), "Ich Troje", null, List.of())));
        PartySettingsEntity party = party();
        party.setHostBlocked("Akcent\nBaby Shark");
        party.setHostWanted("Ed Sheeran - Perfect");
        String html;
        String helper;
        String none;
        try {
            eventPlans = plans;
            html = renderDashboard(party, List.of(), PL);
            helper = renderDashboard(party, List.of(), PL, new GuestRequestLimiter(30, 10, 300, ""), ownerToken(),
                    mock(PartyStaffService.class), new MockHttpSession(),
                    new PartyStaffService.Access(party, false, java.util.EnumSet.of(StaffPermission.QUEUE, StaffPermission.WISHES)), null);
            PartySettingsEntity without = party();
            without.setHostWanted(null);
            none = renderDashboard(without, List.of(), PL);
        } finally {
            eventPlans = mock(com.scan2play.service.EventPlanService.class);
        }
        assertThat(none).as("no lists of the party").contains("data-evening-lists").doesNotContain("data-evening-always");
        String own = html.substring(html.indexOf("data-evening-lists"), html.indexOf("data-evening-always"));
        assertThat(own).contains(">Na dziś:<", ">🚫 nie grać 1<").doesNotContain(">⭐ koniecznie");
        String always = html.substring(html.indexOf("data-evening-always"), html.indexOf("id=\"queueList\""));
        assertThat(always).contains(">Na każdej imprezie:<", ">🚫 nie grać 2<", ">⭐ koniecznie 1<",
                "href=\"/dj/settings?party=" + PARTY + "#hostListsCard\"", ">Zmień →<");
        assertThat(helper).as("no HOST_LISTS: said, nothing to change").contains("data-evening-always", ">🚫 nie grać 2<")
                .doesNotContain("#hostListsCard");
        assertNothingInline(html);
        write("dashboard-own-lists.html", html);
    }

    /**
     * The guests' songs on the evening's card (V92) for whoever has WISHES and QUEUE, "od gości, sprzed imprezy" on a song that
     * came from it, and the card's fragments through the real controller: with nothing picked ★ the 20 most wished ticked, not one the hosts do not want, one
     * the DJ's program has played or one a single guest wrote, nor one that waits with its votes or has been. {@code dashboard-wishes.html}, {@code wishes-queue-list.html} and
     * {@code wishes-queue-done.html} for {@code scenarios/wishes-card.js}.
     */
    @Test
    void tonightsWishes_haveACardAboveTheQueue_andItsListKnowsTheQueue() throws IOException {
        SongRequestEntity fromWishes = song(1, "Ich Troje - Zawsze z Tobą");
        fromWishes.setAddedByDj(true);
        fromWishes.setFromWishes(true);
        com.scan2play.service.WishPickList tonight = mock(com.scan2play.service.WishPickList.class);
        when(tonight.tonight(any(), any())).thenReturn(List.of(new com.scan2play.service.WishPickList.Songs(5L, "Sylwester 2026", 63),
                new com.scan2play.service.WishPickList.Songs(6L, "Poprawiny", 0)));
        String html;
        String bartender;
        String guestbook;
        try {
            wishPicks = tonight;
            html = renderDashboard(party(), List.of(fromWishes, song(2, "sanah - Szampan")), PL);
            bartender = renderDashboard(party(), List.of(fromWishes), PL, new GuestRequestLimiter(30, 10, 300, ""),
                    ownerToken(), mock(PartyStaffService.class), new MockHttpSession(),
                    new PartyStaffService.Access(party(), false, java.util.EnumSet.of(StaffPermission.QUEUE)), null);
            guestbook = renderDashboard(party(), List.of(fromWishes), PL, new GuestRequestLimiter(30, 10, 300, ""),
                    ownerToken(), mock(PartyStaffService.class), new MockHttpSession(),
                    new PartyStaffService.Access(party(), false, java.util.EnumSet.of(StaffPermission.WISHES)), null);
        } finally {
            wishPicks = mock(com.scan2play.service.WishPickList.class);
        }
        assertWhatTheScriptsNeed(html);
        assertThat(html).doesNotContain("??").contains("id=\"eveningCard5\"", "data-wishes-card=\"5\"", "data-wishes-url=\"/dj/wishes/5/queue\"", ">Dziś: Sylwester 2026<",
                ">Piosenki gości (63)<", "id=\"eveningCard6\"", ">Piosenki gości (0)<", ">📝 od gości, sprzed imprezy<")
                .doesNotContain("s2p-added-by-dj", "data-plan-open", "data-evening-lists");
        assertThat(html.indexOf("id=\"eveningCard5\"")).as("above the queue").isLessThan(html.indexOf("id=\"queueList\""));
        assertThat(bartender).as("no WISHES: no card").doesNotContain("data-evening-card");
        assertThat(guestbook).as("no QUEUE: no songs to add").doesNotContain("data-wishes-card").contains("id=\"queueList\"");
        assertThat(html).as("only what was done is read out, not the whole list")
                .contains("data-wishes-body></div>", "<div role=\"status\" data-wishes-result></div>");
        assertThat(renderDashboard(party(), List.of(), PL)).as("no event tonight").doesNotContain("data-evening-card");
        write("dashboard-wishes.html", html);

        List<com.scan2play.service.WishService.Wish> wishes = new java.util.ArrayList<>(List.of(
                new com.scan2play.service.WishService.Wish("Ich Troje - Zawsze z Tobą", 99, 0, true),
                new com.scan2play.service.WishService.Wish("Enej - Skrzydlate ręce", 8, 90, true),
                new com.scan2play.service.WishService.Wish("Akcent - Gwiazda", 97, 0, true),
                new com.scan2play.service.WishService.Wish("Boys - Wolność", 96, 0, true),
                new com.scan2play.service.WishService.Wish("Dżem - Whisky", 95, 0, true)));
        for (int i = 1; i <= 60; i++) {
            wishes.add(new com.scan2play.service.WishService.Wish("Artysta " + i + " - Piosenka " + i, 61 - i, 0, true));
        }
        com.scan2play.service.WishService service = mock(com.scan2play.service.WishService.class);
        java.time.LocalDate evening = com.scan2play.service.EveningSummaryService.eveningOf(java.time.Instant.now());
        when(service.event(PARTY, 5L)).thenReturn(java.util.Optional.of(new com.scan2play.service.WishService.Event(5L, PARTY, "t",
                "Sylwester 2026", evening, true, 64, java.time.Instant.now(), com.scan2play.model.GuestTheme.CLASSIC, com.scan2play.service.WishService.PER_GUEST, false)));
        when(service.event(PARTY, 6L)).thenReturn(java.util.Optional.of(new com.scan2play.service.WishService.Event(6L, PARTY, "t",
                "Jutro", evening.plusDays(1), true, 64, java.time.Instant.now(), com.scan2play.model.GuestTheme.CLASSIC, com.scan2play.service.WishService.PER_GUEST, false)));
        when(service.namedWishes(5L)).thenReturn(wishes);
        when(service.visibilities(5L)).thenReturn(Map.of("Artysta 3 - Piosenka 3", com.scan2play.model.WishVisibility.HIDDEN,
                "Artysta 4 - Piosenka 4", com.scan2play.model.WishVisibility.WAITING));
        com.scan2play.service.SongRequestCommandService commands = mock(com.scan2play.service.SongRequestCommandService.class);
        when(commands.wishQueue(org.mockito.ArgumentMatchers.eq(PARTY), any())).thenReturn(new com.scan2play.service.WishQueue(List.of(
                new com.scan2play.service.WishQueue.Song(1, "Ich Troje - Zawsze z Tobą", 99, com.scan2play.service.WishQueue.Place.WAITING),
                new com.scan2play.service.WishQueue.Song(2, "ENEJ – Skrzydlate ręce", 1, com.scan2play.service.WishQueue.Place.WAITING),
                new com.scan2play.service.WishQueue.Song(3, "Akcent - Gwiazda", 1, com.scan2play.service.WishQueue.Place.OVER),
                new com.scan2play.service.WishQueue.Song(4, "Artysta 1 - Piosenka 1", 60, com.scan2play.service.WishQueue.Place.CLEARED))));
        com.scan2play.service.DeckSetService deck = mock(com.scan2play.service.DeckSetService.class);
        when(deck.playedSince(PARTY, com.scan2play.service.EveningSummaryService.startOf(evening)))
                .thenReturn(List.of(com.scan2play.util.LibraryKey.of("Dżem - Whisky (Remastered)")));
        when(commands.addWishes(org.mockito.ArgumentMatchers.eq(PARTY), any(), any()))
                .thenReturn(new com.scan2play.service.SongRequestCommandService.WishesAdded(19, 1, 0, 0));
        PartySettingsEntity party = party();
        party.setHostBlocked("Boys");
        com.scan2play.service.EventPlanService eventPlans = mock(com.scan2play.service.EventPlanService.class);
        when(eventPlans.plan(5L)).thenReturn(new com.scan2play.service.EventPlanService.Plan(List.of(), "Artysta 2", null, null, "HOSTS"));
        DjSessionHelper helper = mock(DjSessionHelper.class);
        when(helper.require(org.mockito.ArgumentMatchers.eq(PARTY), any(), any(), any())).thenReturn(party);
        com.scan2play.controller.DjWishQueueController controller = new com.scan2play.controller.DjWishQueueController(
                new com.scan2play.service.WishPickList(service, com.scan2play.service.Plans.off(), commands, deck, eventPlans), helper,
                com.scan2play.service.Plans.off(), commands);

        ConcurrentModel model = new ConcurrentModel();
        assertThat(controller.list(5L, PARTY, model, ownerToken(), new MockHttpSession())).isEqualTo("fragments/wishes-queue :: list");
        String list = engine.process("fragments/wishes-queue", java.util.Set.of("list"),
                new org.thymeleaf.context.Context(PL, model.asMap()));
        assertThat(list).doesNotContain("??", "Every wish", "s2p-wishes-group").contains("Zobaczą je goście na telefonach i na TV. AI ich nie sprawdza.",
                "data-text=\"Zaznaczone 50, więcej naraz się nie da.");
        assertThat(list.split("checked=\"checked\"", -1)).as("the 20 most wished that can be added").hasSize(21);
        assertThat(wishRow(list, "Ich Troje")).contains("data-wish-state=\"WAITING\"", "disabled=\"disabled\"", ">już w kolejce<")
                .as("nobody voted: the badge says it all").doesNotContain("data-wish-split");
        assertThat(wishRow(list, "Enej")).contains("data-wish-state=\"FEWER_VOTES\"", "checked=\"checked\"", ">98<", ">wpisało:\u00a08 · poparło:\u00a090<");
        assertThat(wishRow(list, "Akcent")).contains("data-wish-state=\"OVER\"", "disabled=\"disabled\"");
        assertThat(wishRow(list, "Boys")).contains("data-wish-state=\"NEW\"", ">🚫 Gospodarze: nie grać<")
                .doesNotContain("checked=\"checked\"", "disabled=\"disabled\"");
        assertThat(wishRow(list, "Artysta 2 -")).as("on the event's own list")
                .contains(">🚫 Gospodarze: nie grać<").doesNotContain("checked=\"checked\"", "disabled=\"disabled\"");
        assertThat(wishRow(list, "Artysta 3 -")).as("the DJ hid it from the guests")
                .contains(">🙈 ukryta przed gośćmi<", "data-wish-free=\"true\"").doesNotContain("checked=\"checked\"", "disabled=\"disabled\"");
        assertThat(wishRow(list, "Artysta 4 -")).as("only waits for the AI").contains("checked=\"checked\"").doesNotContain("Ukryta");
        assertThat(wishRow(list, "Whisky")).as("played by the DJ's program: the DJ may add it all the same")
                .contains("data-wish-state=\"PLAYED_BY_DECK\"", "data-wish-free=\"true\"", ">dziś już grane z programu DJ-a<")
                .doesNotContain("checked=\"checked\"", "disabled=\"disabled\"");
        assertThat(wishRow(list, "Artysta 1 -")).as("cleared with the queue: to be added again")
                .contains("data-wish-state=\"NEW\"", "checked=\"checked\"");
        assertThat(list).contains(">Zaznacz wszystkie<", ">Odznacz wszystkie<",
                "data-text-left-out=\"Niezaznaczone: {0} — ");
        assertThat(list.split("data-wish-with-rest=\"true\"", -1)).as("ticked with the others: not the two the hosts do not want, the one"
                + " hidden, the one played, nor the two that cannot be added").hasSize(wishes.size() - 6 + 1);
        for (String apart : List.of("Boys", "Artysta 2 -", "Artysta 3 -", "Whisky", "Ich Troje", "Akcent")) {
            assertThat(wishRow(list, apart)).doesNotContain("data-wish-with-rest");
        }
        write("wishes-queue-list.html", list);

        ConcurrentModel answer = new ConcurrentModel();
        controller.add(5L, PARTY, ticked("Enej - Skrzydlate ręce", "A text the event never had"), answer, ownerToken(),
                new MockHttpSession());
        org.mockito.Mockito.verify(commands).addWishes(org.mockito.ArgumentMatchers.eq(PARTY),
                org.mockito.ArgumentMatchers.eq(List.of(wishes.get(1))), any());
        String done = engine.process("fragments/wishes-queue", java.util.Set.of("done"),
                new org.thymeleaf.context.Context(PL, answer.asMap()));
        assertThat(done).contains("Dodane do kolejki: 19.", "Więcej głosów dla czekających: 1.", "Zostało do wyboru: 63.", "data-wishes-left=\"63\"")
                .doesNotContain("Nie zmieściło się", "Już w kolejce");
        write("wishes-queue-done.html", done);

        // picked ★ at home: first, ticked — a single guest's too — and nothing else; not one the hosts do not want, nor one that waits
        List<com.scan2play.service.WishService.Wish> picked = new java.util.ArrayList<>(wishes);
        for (int i : new int[]{0, 3, 20, 64}) {
            com.scan2play.service.WishService.Wish wish = wishes.get(i);
            picked.set(i, new com.scan2play.service.WishService.Wish(wish.songName(), wish.wrote(), wish.votes(), true, true));
        }
        when(service.namedWishes(5L)).thenReturn(picked);
        ConcurrentModel atHome = new ConcurrentModel();
        controller.list(5L, PARTY, atHome, ownerToken(), new MockHttpSession());
        String home = engine.process("fragments/wishes-queue", java.util.Set.of("list"), new org.thymeleaf.context.Context(PL, atHome.asMap()));
        assertThat(home).doesNotContain("??").contains(">★ Wybrane w domu (4)<", ">Pozostałe (61)<");
        assertThat(home.split("checked=\"checked\"", -1)).as("the two that can be added").hasSize(3);
        for (String one : List.of("Artysta 16 -", "Artysta 60 -")) {
            assertThat(wishRow(home, one)).contains("checked=\"checked\"");
        }
        assertThat(wishRow(home, "Boys")).contains(">🚫 Gospodarze: nie grać<").doesNotContain("checked=");
        assertThat(wishRow(home, "Ich Troje")).contains("data-wish-state=\"WAITING\"").doesNotContain("checked=");
        for (String one : List.of("Ich Troje", "Boys", "Artysta 16 -", "Artysta 60 -")) {
            assertThat(home.indexOf(one)).as(one).isLessThan(home.indexOf(">Pozostałe"));
        }
        assertThat(home.indexOf("Enej")).isGreaterThan(home.indexOf(">Pozostałe"));
        write("wishes-queue-list-picked.html", home);
        java.time.Instant now = java.time.Instant.now();

        // the card's number: what may still be added, counted as the list is
        when(service.tonight(PARTY, now)).thenReturn(List.of(new com.scan2play.service.WishService.Tonight(5L, "Sylwester 2026")));
        com.scan2play.service.WishPickList picks = new com.scan2play.service.WishPickList(service, com.scan2play.service.Plans.off(), commands,
                deck, eventPlans);
        assertThat(picks.tonight(party, now)).containsExactly(new com.scan2play.service.WishPickList.Songs(5L, "Sylwester 2026", 63));

        // one song under two names: one line with the votes of both, and added with them
        when(service.namedWishes(5L)).thenReturn(List.of(new com.scan2play.service.WishService.Wish("Kygo - It Ain't Me", 6, 0, true),
                new com.scan2play.service.WishService.Wish("Kygo & Selena Gomez - It Ain't Me", 4, 0, true)));
        ConcurrentModel duet = new ConcurrentModel();
        controller.list(5L, PARTY, duet, ownerToken(), new MockHttpSession());
        assertThat(engine.process("fragments/wishes-queue", java.util.Set.of("list"), new org.thymeleaf.context.Context(PL, duet.asMap()))
                .split("<li", -1)).hasSize(2);
        controller.add(5L, PARTY, ticked("Kygo - It Ain't Me"), new ConcurrentModel(), ownerToken(), new MockHttpSession());
        org.mockito.Mockito.verify(commands).addWishes(org.mockito.ArgumentMatchers.eq(PARTY), org.mockito.ArgumentMatchers.eq(
                List.of(new com.scan2play.service.WishService.Wish("Kygo - It Ain't Me", 10, 0, true))), any());

        // wishes of one guest each, and a queue without room for them all
        when(service.namedWishes(5L)).thenReturn(List.of(new com.scan2play.service.WishService.Wish("Kult - Arahja", 1, 0, true)));
        ConcurrentModel single = new ConcurrentModel();
        controller.list(5L, PARTY, single, ownerToken(), new MockHttpSession());
        assertThat(wishRow(engine.process("fragments/wishes-queue", java.util.Set.of("list"),
                new org.thymeleaf.context.Context(PL, single.asMap())), "Arahja")).as("one guest's words: the DJ ticks them")
                .contains("data-wish-free=\"true\"").doesNotContain("checked=\"checked\"", "disabled=\"disabled\"");
        when(commands.addWishes(org.mockito.ArgumentMatchers.eq(PARTY), any(), any()))
                .thenReturn(new com.scan2play.service.SongRequestCommandService.WishesAdded(3, 0, 2, 45));
        ConcurrentModel full = new ConcurrentModel();
        controller.add(5L, PARTY, ticked("Kult - Arahja"), full, ownerToken(), new MockHttpSession());
        assertThat(engine.process("fragments/wishes-queue", java.util.Set.of("done"), new org.thymeleaf.context.Context(PL, full.asMap())))
                .contains("Dodane do kolejki: 3.", "Już w kolejce albo dziś zagrane: 2.", "Nie zmieściło się: 45 — kolejka jest pełna (2\u00A0000).");

        assertThatThrownBy(() -> controller.list(6L, PARTY, new ConcurrentModel(), ownerToken(), new MockHttpSession()))
                .as("another evening's event").hasMessageContaining("404");
        assertThatThrownBy(() -> controller.list(7L, PARTY, new ConcurrentModel(), ownerToken(), new MockHttpSession()))
                .as("not the party's").hasMessageContaining("404");
    }

    /** The card's form: a field {@code song} for each ticked wish. */
    private static org.springframework.util.MultiValueMap<String, String> ticked(String... songs) {
        return new org.springframework.util.LinkedMultiValueMap<>(Map.of("song", List.of(songs)));
    }

    /** One wish of the card's list: its whole {@code <li>}. */
    private static String wishRow(String html, String song) {
        int at = html.indexOf(song);
        return html.substring(html.lastIndexOf("<li", at), html.indexOf("</li>", at));
    }

    /**
     * The hosts changed an event's plan nobody of the party has opened since (V91): a line above the queue with its plan's link, the
     * day and the time only — only for whoever may see the events (WISHES); none without a change. Tonight's event is said in its card
     * "Plan wieczoru", not as a line. {@code dashboard-host-changes.html} for the pages' audit.
     */
    @Test
    void theHostsChanges_areSaidAboveTheQueue_toWhoeverSeesTheEvents() throws IOException {
        java.time.Instant saved = java.time.Instant.now().minus(java.time.Duration.ofHours(20));
        String when = com.scan2play.util.Times.day(saved) + " " + com.scan2play.util.Times.clock(saved);
        List<com.scan2play.service.EventPlanService.HostChange> changes = List.of(
                new com.scan2play.service.EventPlanService.HostChange(7L, "Wesele Ani i Kuby", saved),
                new com.scan2play.service.EventPlanService.HostChange(9L, "Osiemnastka Oli", saved));
        com.scan2play.service.EventPlanService plans = mock(com.scan2play.service.EventPlanService.class);
        when(plans.hostChanges(org.mockito.ArgumentMatchers.eq(PARTY), any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(changes);
        com.scan2play.service.EventPlanService withTonight = mock(com.scan2play.service.EventPlanService.class);
        when(withTonight.hostChanges(org.mockito.ArgumentMatchers.eq(PARTY), any(), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(changes);
        when(withTonight.tonight(org.mockito.ArgumentMatchers.eq(PARTY), any())).thenReturn(java.util.Optional.of(
                new com.scan2play.service.EventPlanService.Tonight(7L, "Wesele Ani i Kuby",
                        com.scan2play.service.EveningSummaryService.eveningOf(java.time.Instant.now()),
                        List.of(new com.scan2play.service.EventPlanService.Moment("Tort", java.time.LocalTime.of(23, 0), null, null)),
                        null, null, List.of())));
        String html;
        String tonight;
        String bartender;
        try {
            eventPlans = plans;
            html = renderDashboard(party(), List.of(song(1, "Wilki - Baśka")), PL);
            bartender = renderDashboard(party(), List.of(song(1, "Wilki - Baśka")), PL, new GuestRequestLimiter(30, 10, 300, ""),
                    ownerToken(), mock(PartyStaffService.class), new MockHttpSession(),
                    new PartyStaffService.Access(party(), false, java.util.EnumSet.of(StaffPermission.QUEUE)), null);
            eventPlans = withTonight;
            tonight = renderDashboard(party(), List.of(song(1, "Wilki - Baśka")), PL);
        } finally {
            eventPlans = mock(com.scan2play.service.EventPlanService.class);
        }
        assertThat(html).doesNotContain("??").contains("id=\"planHostChanges\"", "data-event-id=\"7\"", "data-event-id=\"9\"",
                ">✎ Gospodarze zmienili plan „Wesele Ani i Kuby” · " + when + "<",
                "href=\"/dj/wishes/7/plan?party=" + PARTY + "\"", ">Zobacz plan →<")
                .doesNotContain("id=\"planCardHostsChanged\"");
        assertThat(html.indexOf("id=\"planHostChanges\"")).as("above the queue").isLessThan(html.indexOf("id=\"queueList\""));
        assertThat(bartender).as("no WISHES: not said").doesNotContain("id=\"planHostChanges\"");
        assertThat(renderDashboard(party(), List.of(song(1, "Wilki - Baśka")), PL)).as("no change: nothing")
                .doesNotContain("id=\"planHostChanges\"", "id=\"planCardHostsChanged\"");

        // tonight's event: in its card, the other event still a line
        assertThat(tonight).contains("data-evening-card", "id=\"planCardHostsChanged\"", ">✎ Gospodarze zmienili plan →<",
                "data-event-id=\"9\"", "Gospodarze zmienili plan „Osiemnastka Oli”")
                .doesNotContain("data-event-id=\"7\"", "Gospodarze zmienili plan „Wesele Ani i Kuby”");
        assertThat(tonight.indexOf("id=\"planCardHostsChanged\"")).isGreaterThan(tonight.indexOf("id=\"eveningCardTitle7\""))
                .isLessThan(tonight.indexOf("id=\"planCardOpen\""));
        write("dashboard-host-changes.html", tonight);
    }

    /** A party of the product: the DJ plays from their own software, the guests' requests wait on the dashboard. */
    private static PartySettingsEntity party() {
        return PartySettingsEntity.builder().partyCode(PARTY).ownerId("owner").active(true).globalVibe(VibeType.ANY)
                .instagramUrl("https://www.instagram.com/dj.koko/").tipUrl("https://buycoffee.to/djkoko")
                .hostWanted("Hej sokoły").hostToken("AbC_123-xyzAbC_123-xyz").hostTokenMadeAt(java.time.Instant.now())
                .staffToken("Inv_123-xyzInv_123-xyz").staffTokenMadeAt(java.time.Instant.now())
                .welcomeDismissedAt(java.time.Instant.now())   // a returning organiser: no welcome card (V48)
                .newsSeen(com.scan2play.model.PanelNews.NUMBER).build();   // and the news closed (V80)
    }

    /**
     * An organiser of an account older than the news (V80): the card "Nowości" above the queue — its three lines, each with its part
     * of the guide, "✕" closed on the server, and the offer of the news e-mails while they are off. Never with the welcome, never to
     * the staff, never to an account made since. {@code dashboard-news.html} for {@code scenarios/news.js}.
     */
    @Test
    void anOrganiserOfBefore_seesTheNewsAboveTheQueue() throws IOException {
        PartySettingsEntity party = party();
        party.setNewsSeen(0);

        String html = renderDashboard(party, List.of(song(1, "Wilki - Baśka")), PL);

        assertWhatTheScriptsNeed(html);
        assertThat(html).contains("id=\"newsCard\"", ">Nowości w Scan2Play<", "data-news-close", "aria-label=\"Zamknij nowości\"",
                "href=\"/jak-to-dziala#deck\"", "href=\"/jak-to-dziala#guidePolls\"", "href=\"/jak-to-dziala#before\"",
                ">🎧 Zagrane samo.<", ">🗳 Pytanie do gości.<", ">📅 Wydarzenia.<",
                "id=\"newsEmailsAsk\"", "id=\"newsEmailsOn\"", ">Wysyłaj mi nowości mailem<", "id=\"newsEmailsDone\"",
                "Wyłączysz to w każdej chwili w Ustawieniach imprezy albo linkiem w mailu.",
                "id=\"newsEmailsPolicy\"", "href=\"/privacy#dataUse\"", ">Zasady: Polityka prywatności, pkt 3<");
        assertThat(html.indexOf("id=\"newsCard\"")).as("above the queue").isLessThan(html.indexOf("id=\"queueList\""));
        String card = html.substring(html.indexOf("id=\"newsCard\""), html.indexOf("id=\"queueList\""));
        assertThat(card).as("an outline: the view's one action stays \"Drukuj\"").doesNotContain("btn-action");
        write("dashboard-news.html", html);

        String en = renderDashboard(party, List.of(), Locale.ENGLISH);
        assertThat(en).contains(">What&#39;s new in Scan2Play<", "href=\"/how-it-works#deck\"", ">E-mail me what&#39;s new<");

        party.setNewsEmails(true);
        assertThat(renderDashboard(party, List.of(), PL)).as("the e-mails on already: not offered").contains("id=\"newsCard\"")
                .doesNotContain("id=\"newsEmailsAsk\"");
        PartySettingsEntity newAccount = party();
        newAccount.setNewsSeen(0);
        newAccount.setCreatedAt(com.scan2play.model.PanelNews.SINCE);
        assertThat(renderDashboard(newAccount, List.of(), PL)).as("an account made since: not news to it").doesNotContain("id=\"newsCard\"");
        PartySettingsEntity welcomed = party();
        welcomed.setNewsSeen(0);
        welcomed.setWelcomeDismissedAt(null);
        assertThat(renderDashboard(welcomed, List.of(), PL)).as("the welcome first").contains("id=\"welcomeCard\"")
                .doesNotContain("id=\"newsCard\"");
    }

    /**
     * "Powiadomienia o prośbach" above the queue: rendered hidden with the server's key (push-offer.js shows it only while this
     * browser has not been asked), to the owner and the staff; under the welcome or the news (app.css shows it once they are closed), never without the keys
     * ({@code scenarios/push-offer.js}).
     */
    @Test
    void theOfferOfNotifications_isAboveTheQueue_oneCardAtATime() throws IOException {
        String html = renderDashboard(party(), List.of(song(1, "Wilki - Baśka")), PL);

        assertThat(html).contains("id=\"pushOffer\" hidden", "data-public-key=\"B", ">Powiadomienia o prośbach<",
                "id=\"pushOfferOn\"", ">Włącz<", "id=\"pushOfferLater\"", ">Nie, dziękuję<", "aria-label=\"Zamknij propozycję powiadomień\"",
                "data-push-offer-state=\"on\"", "data-push-offer-state=\"denied\"", "data-push-offer-state=\"denied-app\"", "data-push-offer-state=\"error\"");
        assertThat(html).as("blocked in the phone's app: its settings, not a padlock it has not").contains(
                "odblokuj je w ustawieniach telefonu (powiadomienia aplikacji Scan2Play), potem włącz je w <a href=\"/dj/settings?party=" + PARTY + "#deviceCard\">");
        assertThat(html).as("each answer: where the switch is, a link to the card").contains(
                "Wyłączysz je w <a href=\"/dj/settings?party=" + PARTY + "#deviceCard\">„Ustawieniach imprezy”, w karcie „To urządzenie”</a>.",
                "potem włącz je w <a href=\"/dj/settings?party=" + PARTY + "#deviceCard\">",
                "spróbuj w <a href=\"/dj/settings?party=" + PARTY + "#deviceCard\">");
        assertThat(html.indexOf("id=\"pushOffer\"")).as("above the queue").isLessThan(html.indexOf("id=\"queueList\""));
        String card = html.substring(html.indexOf("id=\"pushOffer\""), html.indexOf("id=\"queueList\""));
        assertThat(card).as("an outline: the view's one action stays \"Drukuj\"").doesNotContain("btn-action");
        assertThat(renderDashboard(party(), List.of(), Locale.ENGLISH)).contains(">Request notifications<", ">Turn on<");

        PartySettingsEntity welcomed = party();
        welcomed.setWelcomeDismissedAt(null);
        // rendered under them too: app.css keeps it hidden while they show and shows it the moment they are closed (push-offer-after-*)
        String withWelcome = renderDashboard(welcomed, List.of(), PL);
        assertThat(withWelcome.indexOf("id=\"welcomeCard\"")).as("the welcome first").isNotNegative()
                .isLessThan(withWelcome.indexOf("id=\"pushOffer\""));
        PartySettingsEntity news = party();
        news.setNewsSeen(0);
        String withNews = renderDashboard(news, List.of(), PL);
        assertThat(withNews.indexOf("id=\"newsCard\"")).as("the news first").isNotNegative()
                .isLessThan(withNews.indexOf("id=\"pushOffer\""));
        assertThat(renderStaffPanel(StaffRole.QUEUE, List.of(new PartyStaffService.Panel(PARTY, "Klub Ola", false))))
                .as("the staff get the notifications too").contains("id=\"pushOffer\"");
        push = mock(PushNotificationService.class);   // no keys on the server: nothing to switch on
        try {
            assertThat(renderDashboard(party(), List.of(), PL)).as("without the keys").doesNotContain("id=\"pushOffer\"");
        } finally {
            push = pushWithKey();
        }
    }

    /**
     * A new organiser's first panel (V48): the welcome card above the queue — "Pierwszy raz? Napisz do nas", leading to "Pomoc i kontakt"
     * and the guide, closed on the server. {@code dashboard-welcome.html} (an empty queue) and {@code dashboard-welcome-en.html} (two
     * requests) for the browser tests ({@code scenarios/welcome.js}).
     */
    @Test
    void aNewOrganiser_isWelcomedAboveTheQueue() throws IOException {
        PartySettingsEntity party = party();
        party.setWelcomeDismissedAt(null);

        String html = renderDashboard(party, List.of(), PL);

        assertWhatTheScriptsNeed(html);
        assertThat(html).contains("id=\"welcomeCard\"", ">Pierwszy raz? Napisz do nas<", "id=\"welcomeWrite\"", "data-welcome-close",
                "data-bs-target=\"#feedbackModal\"", "id=\"welcomeGuide\"", "href=\"/jak-to-dziala\"",
                "id=\"welcomeEvents\"", ">Zbierz piosenki gości przed imprezą →<", "id=\"eventsLink\"", ">📅 Wydarzenia<",
                "href=\"/dj/wishes?party=" + PARTY + "\"");
        assertThat(html.indexOf("id=\"welcomeCard\"")).as("above the queue").isLessThan(html.indexOf("id=\"queueList\""));
        String card = html.substring(html.indexOf("id=\"welcomeCard\""), html.indexOf("id=\"queueList\""));
        assertThat(card).as("an outline: the view's one action stays \"Drukuj\"").doesNotContain("btn-action");
        write("dashboard-welcome.html", html);

        String en = renderDashboard(party, List.of(song(1, "Wilki - Baśka"), song(2, "sanah - Szampan")), Locale.ENGLISH);
        assertThat(en).contains(">First time? Write to us<", "href=\"/how-it-works\"");
        write("dashboard-welcome-en.html", en);
    }

    /** Friday 2026-10-30, 20:00 and Saturday 3:00 in Poland: the planned open and close of the tests (V55). */
    static final Instant OPEN_FRIDAY_20 = Instant.parse("2026-10-30T19:00:00Z");
    static final Instant CLOSE_SATURDAY_3 = Instant.parse("2026-10-31T02:00:00Z");

    /**
     * The party's plan on the panel (V55), on Friday at noon: a closed party that opens today at 20:00 and closes tomorrow at 3:00 — a
     * line each under the heading, the open first, its words leading to the card, "✕" sent in the background with the moment. Written
     * as {@code dashboard-schedule.html} for {@code scenarios/schedule.js}. Who may not open and close the party reads it, no "✕".
     */
    @Test
    void thePlannedOpenAndClose_areUnderTheHeading() throws IOException {
        PartySettingsEntity party = party();
        party.setActive(false);
        party.setNextOpenAt(OPEN_FRIDAY_20);
        party.setNextCloseAt(CLOSE_SATURDAY_3);

        String html = renderDashboard(party, List.of(song(1, "Wilki - Baśka")), PL);

        assertWhatTheScriptsNeed(html);
        String line = html.substring(html.indexOf("id=\"partySchedule\""), html.indexOf("id=\"djTabBar\""));
        assertThat(line).contains("data-schedule-key=\"open:1793386800\"", ">Otworzy się dziś o 20:00<",
                "data-schedule-key=\"close:1793412000\"", ">Zamknie się jutro o 3:00<",
                "href=\"/dj/settings?party=HARN1#partyHoursCard\"", "action=\"/dj/dashboard/schedule/cancel\"",
                "name=\"event\" value=\"open\"", "aria-label=\"Anuluj zaplanowane otwarcie\"");
        assertThat(line.indexOf("open:")).as("the open first: it comes first").isLessThan(line.indexOf("close:"));
        assertThat(html).as("the closed banner says what the guests read meanwhile, its plain words kept for the poll")
                .contains("id=\"partyClosedDescription\"", ">Goście skanujący Twój kod QR zobaczą „Prośby od 20:00”. Do tego czasu nie mogą dodawać piosenek.<",
                        "data-plain=\"Goście skanujący Twój kod QR zobaczą informację, że impreza się zakończyła. Nie mogą dodawać nowych piosenek.\"");
        write("dashboard-schedule.html", html);

        String en = renderDashboard(party, List.of(), Locale.ENGLISH);
        assertThat(en).contains(">Opens today at 20:00<", ">Closes tomorrow at 3:00<", "aria-label=\"Cancel the planned closing\"");

        party.setNextOpenAt(null);
        party.setActive(true);
        assertThat(renderDashboard(party, List.of(), PL)).contains(">Zamknie się jutro o 3:00<").doesNotContain("open:");
        PartySettingsEntity planned = party();
        planned.setNextCloseAt(CLOSE_SATURDAY_3);
        String viewer = renderDashboard(planned, List.of(), PL, new GuestRequestLimiter(30, 10, 300, ""), kasia(),
                mock(PartyStaffService.class), new MockHttpSession(),
                new PartyStaffService.Access(planned, false, StaffRole.QUEUE.permissions().stream()
                        .filter(p -> p != StaffPermission.OPEN_CLOSE).collect(java.util.stream.Collectors.toSet())), null);
        assertThat(viewer).as("read, not changed, without OPEN_CLOSE").contains(">Zamknie się jutro o 3:00<")
                .doesNotContain("/dj/dashboard/schedule/cancel", "#partyHoursCard");
        assertThat(renderDashboard(party(), List.of(), PL)).as("nothing planned: no line").doesNotContain("id=\"partySchedule\"");
    }

    /** A request sent at the venue's kiosk (V56): marked in the queue, "🖥 kiosk", its title saying so; another is not. */
    @Test
    void aRequestFromTheKiosk_isMarkedInTheQueue() {
        SongRequestEntity fromKiosk = numbered(21, 4, "Wilki - Baśka", "wilki baśka", 1, 0);
        fromKiosk.setViaKiosk(true);
        String html = renderDashboard(party(), List.of(fromKiosk, numbered(22, 5, "sanah - Szampan", "szampan", 1, 0)), PL);
        assertThat(html.split("s2p-via-kiosk", -1)).as("one mark, on the kiosk's request").hasSize(2);
        String row = html.substring(html.indexOf("data-song-id=\"21\""), html.indexOf("data-song-id=\"22\""));
        assertThat(row).contains("title=\"Wysłana z kiosku\">🖥 kiosk<");
    }

    @Test
    void aReturningOrganiser_andTheStaff_areNotWelcomed() {
        assertThat(renderDashboard(party(), List.of(), PL)).doesNotContain("id=\"welcomeCard\"", "Napisz do nas<");
        assertThat(renderStaffPanel(StaffRole.QUEUE, List.of())).doesNotContain("id=\"welcomeCard\"");
        assertThat(renderStaffPanel(StaffRole.QUEUE, List.of())).as("the news is the organiser's (V80)").doesNotContain("id=\"newsCard\"");
    }

    /** A waiting request with its "🔍 Podejrzyj" link: YouTube's search results for the song's name. */
    private static SongRequestEntity song(long id, String name) {
        return SongRequestEntity.builder().id(id).partyCode(PARTY).songName(name).style("Pop").decision("accepted")
                .djComment("ok").requestedAt(java.time.LocalDateTime.of(2026, 9, 29, 20, 0, (int) id).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant())
                .trackUrl("https://www.youtube.com/results?search_query=" + java.net.URLEncoder.encode(name, StandardCharsets.UTF_8)).build();
    }

    private static void write(String name, String html) throws IOException {
        Files.createDirectories(OUT);
        Files.write(OUT.resolve(name), html.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * The page runs under a Content-Security-Policy without {@code 'unsafe-inline'} for scripts (review 5.1): no {@code <script>}
     * without {@code src}, no {@code on…=} attribute.
     */
    static void assertNothingInline(String html) {
        assertThat(java.util.regex.Pattern.compile("<script(?![^>]*\\ssrc=)[^>]*>").matcher(html).find())
                .as("an inline <script>").isFalse();
        assertThat(java.util.regex.Pattern.compile("\\son[a-z]+\\s*=", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(html).find())
                .as("an inline on…= handler").isFalse();
    }

    /** The things every page the browser tests use must have: without them the scripts do nothing at all. */
    private static void assertWhatTheScriptsNeed(String html) {
        assertThat(html).contains("id=\"partyCode\"", "value=\"" + PARTY + "\"");
        assertThat(html).contains("name=\"_csrf\" content=\"harness-csrf-token\"", "name=\"_csrf_header\" content=\"X-CSRF-TOKEN\"");
        assertThat(html).contains("id=\"song-list\"");
        // the lists and the tabs (dashboard.js): the queue's search box, count and "nothing matches" row, the tab bar, the two panels
        assertThat(html).contains("id=\"queueList\"", "data-list-search", "data-list-count", "data-nomatch", "id=\"queue-content\"",
                "id=\"history-content\"", "data-poll-offline", "data-form-refused", "data-form-refused-reload", "id=\"djTabBar\"", "data-dj-tab=\"panel\"", "data-dj-tab=\"history\"", "data-dj-tab=\"settings\"");
        // the warnings of the server's guest limits (dashboard.js, applyGuestLimits) and the line with the limits
        assertThat(html).contains("id=\"guestLimitWarnings\"", "data-guest-limit=\"party-full\"", "data-limit-near=\"party\"");
        // the AI not judging (review 2026-10-21, O2): the bar is there, hidden while the AI answers (polling.js shows it by the flag)
        assertThat(html).contains("data-guest-limit=\"ai-down\"");
        assertThat(html.substring(html.indexOf("data-guest-limit=\"ai-down\"") - 120, html.indexOf("data-guest-limit=\"ai-down\"")))
                .contains("d-none");
        // the organiser's way out when the party's day is spent (review 2026-10-14 W4): in the warning, for whom may set the limits
        assertThat(html).contains("action=\"/dj/dashboard/guest-limit-reset\"");
        // the scripts are ES modules (review 3.3): main.js imports the dashboard's parts
        assertThat(html).contains("<script type=\"module\" src=\"/js/dashboard/main.js\">");
        // no player: the DJ's own software plays (the YouTube player, Auto-Pilot, the background playlist and the DJ pick are gone)
        assertThat(html).doesNotContain("id=\"yt-player\"", "/js/youtube-autopilot.js", "/js/wake-lock.js", "id=\"autoToggle\"",
                "id=\"fallbackQueue\"", "id=\"fallbackInput\"", "id=\"dj-pick-form\"", "data-playback-mode", "data-video-id");
        // no inline handler calls a global function any more: the modules attach their listeners (a step towards a CSP, 5.1)
        assertThat(html).doesNotContain("copyPartyLink(");
        assertNothingInline(html);
        // what came out of the inline scripts: the scroll memory, the DJ navigation (feedback, confirm), the vibe select
        assertThat(html).contains("<script src=\"/js/scroll-restore.js\">", "<script src=\"/js/dj-nav.js\">", "data-auto-submit",
                "data-confirm=\"");
        // the day theme: set in <head> before the first paint (not deferred), its switch in the account bar
        assertThat(html).contains("<script src=\"/js/dj-theme.js\">", "href=\"/css/dj-day.css\"", "id=\"themeToggle\"");
        assertThat(html).doesNotContain("??");   // a message key that no bundle has renders as ??key_pl??
    }

    @Test
    @DisplayName("the dashboard: the queue with Played / Skip / Preview, the settings, no player (written to target/browser-harness/dashboard.html)")
    void shouldRenderTheDashboard() throws IOException {
        SongRequestEntity waiting = song(1, "Wilki - Baśka");
        waiting.setGuestText("ta o Baśce, co ją Wilki grają");
        // none of the guest's words in the AI's song: "⚠ Sprawdź" (the browser scenario check-song-phone)
        SongRequestEntity other = song(2, "sanah - Szampan");
        other.setGuestText("orła cień");
        String html = renderDashboard(party(), List.of(waiting, other), PL);

        assertWhatTheScriptsNeed(html);
        assertThat(html).contains("Wilki - Baśka", "sanah - Szampan");
        // the settings: the card "Impreza" and the QR code — the rare ones are the tab "Ustawienia", the page "Ustawienia imprezy"
        // (SettingsPageRenderTest); the rows of "Więcej" that led there said it twice (the owner, 2026-10-28)
        assertThat(html).contains("id=\"partyCard\"", ">Impreza<", "id=\"qrCard\"", "href=\"/dj/settings?party=HARN1\">Ustawienia</a>")
                .doesNotContain("id=\"settingsMore\"", ">Więcej<", "data-settings-row", "s2p-row\"",
"id=\"limitsCard\"", "id=\"deviceCard\"", "id=\"linksCard\"", "id=\"hostListsCard\"", "id=\"staffCard\"",
                        "action=\"/dj/dashboard/limits\"", "action=\"/dj/dashboard/tip-link\"", "action=\"/dj/dashboard/dj-links\"",
                        "action=\"/dj/dashboard/host-lists\"", "id=\"pushToggle\"", "id=\"installApp\"", "Źródło odtwarzania");
        assertThat(html).as("the AI's comment a line under the song, no vibe / verdict / energy columns in the waiting queue")
                .contains("class=\"small text-secondary s2p-queue-comment\"", ">AI: ok<")
                .doesNotContain("ZAAKCEPTOWANE", "badge-energy", "data-sort=\"energy\"");
        assertThat(html).as("the account's buttons under one menu, the party's end in words")
                .contains("id=\"accountMenuBtn\"", ">Konto<", ">Wyloguj<", "id=\"deleteAccountBtn\"", ">Zakończ imprezę<");
        // the owner, 2026-10-12: the guide and one window of help — the address, the guide, the old "Zgłoś uwagę" form
        assertThat(html).as("\"Instrukcja\" and \"Pomoc i kontakt\" in the menu, the help window with the address and the form")
                .contains(">Instrukcja<", "id=\"helpMenuBtn\"", ">Pomoc i kontakt<",
                        ">contact@scan2play.com.pl<", "data-copy-text=\"contact@scan2play.com.pl\"", ">Kopiuj<",
                        ">Zgłoś problem albo pomysł<", "id=\"feedbackMessage\"")
                .doesNotContain(">Zgłoś uwagę<");
        for (String link : List.of("guideMenuLink", "helpGuideLink", "queueEmptyGuide")) {
            assertThat(html).as(link + " leads to the guide in Polish")
                    .containsPattern("<a [^>]*(id=\"" + link + "\"[^>]*href=\"/jak-to-dziala\"|href=\"/jak-to-dziala\"[^>]*id=\"" + link + "\")");
        }
        assertThat(html).as("the time of a request: the clock, the day under it, the full moment in the title")
                .contains("title=\"29.09.2026 20:00:01\"", ">20:00</span>", ">" + com.scan2play.util.Times.day(Instant.parse("2026-09-29T18:00:01Z")) + "</span>").doesNotContain(">29.09.2026 20:00:01<");
        assertThat(html).as("our logo above the page's heading").contains(
                "<span class=\"s2p-logo\"><img src=\"/images/logo-small.svg\" alt=\"\" class=\"s2p-logo-mark\"><span>Scan<span class=\"s2p-logo-two\">2</span>Play</span></span>",
                "<h1 class=\"visually-hidden\">Panel DJ-a</h1>");
        assertThat(html).as("the queue sorts by votes, the most wanted first").contains("<th data-sort=\"votes\" data-sort-first=\"desc\"", ">Głosy<");
        // the DJ's vibe note form, and "any" means "the AI judges" here: the guests pick no vibe
        assertThat(html).as("only the demo tells robots off; the panel is behind the login and robots.txt").doesNotContain("name=\"robots\"");
        assertThat(html).as("the AI's comment style (V22): the party's own picked, saved as soon as picked")
                .contains("action=\"/dj/dashboard/comment-style\"", "id=\"commentStyleSelect\"", ">Komentarze AI<",
                        "selected=\"selected\">Klasyczne<", ">Sarkastyczne<")
                .doesNotContain("data-example", "commentStyleExample", "łagodne", "SARCASTIC_LIGHT");
        assertThat(html).as("the vibe note (V16) and who plays (V17): one form, one \"Zapisz\"")
                .contains("action=\"/dj/dashboard/party-words\"", "id=\"vibeNoteInput\"", "id=\"djNameInput\"", ">Opis klimatu<", ">Kto gra<")
                .doesNotContain("action=\"/dj/dashboard/dj-name\"", "action=\"/dj/dashboard/vibe-note\"", "(widzą goście)");
        assertThat(html).contains(">Dowolny<").doesNotContain("Goście wybierają", "ocenia AI");
        assertThat(html).contains("Gość: „ta o Baśce, co ją Wilki grają”");
        assertThat(html.split(">⚠ Sprawdź<", -1)).as("only the song with none of the guest's words").hasSize(2);
        // the vibe and the QR code fold under one button, so the queue comes first (app.css); it names what it holds —
        // "Ustawienia" is the tab of the page "Ustawienia imprezy"
        assertThat(html).contains("id=\"settingsToggle\"", ">Impreza i kod QR<", "data-dj-tab=\"settings\"", ">Ustawienia</a>");
        // the class alone, not the button's s2p-settings-toggle
        assertThat(html.split("s2p-settings(?![-\\w])", -1).length - 1).as("the folded parts: the row of the settings' cards and its two columns").isEqualTo(3);
        // "Wyczyść kolejkę": the DJ's own queue (no party code in the form), asks first
        assertThat(html).contains("action=\"/dj/dashboard/clear-queue\"", "id=\"clearQueueBtn\"", ">Wyczyść kolejkę<",
                "data-confirm=\"Usunąć wszystkie czekające prośby z kolejki?");
        // "Dodaj piosenkę" (V44): a button over the queue, its form folded (add-song.js) with the guests' suggestions
        assertThat(html).contains("id=\"addSongToggle\"", "aria-controls=\"addSongForm\"", ">+ Dodaj piosenkę<",
                        "action=\"/dj/dashboard/add-song\"", "name=\"song\" required maxlength=\"150\"", "data-autocomplete=\"songs\"",
                        "src=\"/js/song-autocomplete.js\"")
                .containsPattern("<form[^>]*id=\"addSongForm\"[^>]*hidden");
        assertThat(html).contains("action=\"/dj/dashboard/play\"", "action=\"/dj/dashboard/dismiss\"", ">⏭ Pomiń<", ">Podejrzyj<",
                "href=\"https://www.youtube.com/results?search_query=Wilki+-+Ba%C5%9Bka\"");
        // the request's buttons: "▶ Zagrane" filled and short (one line), "⏭ Pomiń" outlined but readable (the owner, 2026-10-07)
        assertThat(html).containsPattern("class=\"btn btn-sm btn-action text-nowrap s2p-btn-played\"[^>]*>▶ Zagrane<")
                .containsPattern("class=\"btn btn-sm btn-outline-light text-nowrap s2p-btn-skip\"[^>]*>⏭ Pomiń<")
                .containsPattern("class=\"btn btn-sm btn-outline-secondary [^\"]*\"[^>]*>Podejrzyj<")   // a button as in the history (the owner, 2026-10-10)
                .doesNotContain("btn-outline-danger text-danger", "Oznacz jako zagrane", "btn-outline-secondary\" title=\"Nie tę");
        assertThat(html).doesNotContain("Powered by YouTube", "🔍 YOUTUBE", "▶ YOUTUBE", "YouTube API Services");
        // "Cofnij" after "Pomiń": a bar forms.js shows for a few seconds after a skip; hidden until then
        assertThat(html).contains("id=\"undoSkip\"", "Pominięto:", "data-undo-button", ">Cofnij<");
        assertThat(html.substring(html.indexOf("id=\"undoSkip\""), html.indexOf("data-undo-song"))).contains("hidden");
        assertThat(html).as("the staff (V30, V32): on the page \"Obsługa\", from \"Ustawienia imprezy\"")
                .doesNotContain("id=\"staffManageLink\"", "id=\"staffMenuLink\"", "id=\"staffLinkInput\"", "Inv_123-xyz", "id=\"panelBar\"", "id=\"panelNote\"", "id=\"makeOwnPartyBtn\"");
        assertThat(html).as("every form of the queue names the party it shows (V32: two tabs, two parties)")
                .contains("id=\"panelAccess\" value=\"owner\"");
        String playForm = html.substring(html.indexOf("action=\"/dj/dashboard/play\""));
        assertThat(playForm.substring(0, playForm.indexOf("</form>"))).contains("name=\"partyCode\" value=\"HARN1\"");
        assertThat(html).as("the owner deletes their account; leaving a staff is not theirs")
                .contains("action=\"/dj/delete-account\"").doesNotContain("id=\"leaveStaffBtn\"", "action=\"/dj/staff/leave\"");
        assertThat(html).as("every other device of the account logged out from the menu, after a question")
                .contains("action=\"/dj/logout-others\"", "Wylogować to konto na wszystkich innych urządzeniach");
        assertThat(html).as("the heading in one row: our logo (the way home, 2026-10-24) beside \"Zakończ\" (a word on a phone) and \"Konto\"")
                .containsPattern("s2p-account-bar\">\\s*<div class=\"fs-4 fw-bold text-white me-auto s2p-min-w-0\">"
                        + "<a href=\"/\" class=\"s2p-home-logo\"[^>]*><span class=\"s2p-logo\">")
                .contains(">Zakończ<", "aria-label=\"Zakończ imprezę\"");
        write("dashboard.html", html);
    }

    @Test
    @DisplayName("the Content-Security-Policy of the real server (written to target/browser-harness/csp.txt): the stand-in sends it, enforced")
    void shouldWriteThePolicyForTheBrowserTests() throws IOException {
        assertThat(SecurityConfig.CONTENT_SECURITY_POLICY).contains("script-src 'self'").doesNotContain("'unsafe-eval'", "youtube", "ytimg");
        write("csp.txt", SecurityConfig.CONTENT_SECURITY_POLICY);
    }

    /** Kasia, on the staff of {@code party}: her Google subject and name. */
    private static OAuth2AuthenticationToken kasia() {
        return new OAuth2AuthenticationToken(new DefaultOAuth2User(AuthorityUtils.createAuthorityList("ROLE_USER"),
                Map.of("sub", "kasia", "name", "Kasia"), "sub"), AuthorityUtils.createAuthorityList("ROLE_USER"), "google");
    }

    /** The panel of Kasia on the staff of Klub Ola with {@code role}'s permissions, right after she joined. */
    private static String renderStaffPanel(StaffRole role, List<PartyStaffService.Panel> panels) {
        PartySettingsEntity pub = party();
        pub.setDjName("Klub Ola");
        pub.setWelcomeDismissedAt(null);   // the organiser has not closed the welcome card: the staff never see it anyway (V48)
        PartyStaffService staff = mock(PartyStaffService.class);
        when(staff.panelsOf("kasia")).thenReturn(panels);
        return renderDashboard(pub, List.of(song(1, "Wilki - Baśka")), PL, new GuestRequestLimiter(30, 10, 300, ""), kasia(), staff,
                new MockHttpSession(), new PartyStaffService.Access(pub, false, role.permissions()),
                new DjSessionHelper.Note("dashboard.staff.joined", "Klub Ola", false));
    }

    /** The guests' dedications the dashboard's queue shows (V38), by the song's id: none, unless a test gives them. */
    private static Map<Long, List<com.scan2play.entity.SongRequestDedicationEntity>> dedications = Map.of();
    /** The queue's marks of the DJ's library (V41), by the song's id: none, unless a test gives them. */
    private static Map<Long, com.scan2play.service.DjLibraryService.Match> libraryMarks = Map.of();
    /** The party's library (V41): none, unless a test gives one. */
    private static java.util.Optional<com.scan2play.service.DjLibraryService.Info> library = java.util.Optional.empty();
    /** The notifications on the server (with their keys, as production); a test that needs a server without them sets and restores it. */
    private static PushNotificationService push = pushWithKey();

    private static com.scan2play.entity.SongRequestDedicationEntity dedication(long songId, String text) {
        return com.scan2play.entity.SongRequestDedicationEntity.builder().songRequestId(songId).text(text).checked(true)
                .createdAt(java.time.Instant.now()).build();
    }

    /** A waiting request with its number (V28), the guest's words, the AI's comment, the votes and the DJ's tips. */
    private static SongRequestEntity numbered(long id, int number, String name, String guestText, int votes, int tips) {
        SongRequestEntity request = song(id, name);
        request.setRequestNumber(number);
        request.setGuestText(guestText);
        request.setDjComment("Klasyk parkietu — idealny, żeby rozkręcić salę!");
        request.setVotes(votes);
        request.setTips(tips);
        return request;
    }

    /**
     * The queue a phone folds (the review of 2026-10-10, cards.js): a request with tips counted ("💸 2" stays folded), one with none
     * of the guest's words ("⚠ Sprawdź", the guest's words stay), one on the hosts' list ("⭐", party(): "Hej sokoły") — for the owner
     * ({@code dashboard-cards.html}) and for the staff's "Podgląd", who has no buttons ({@code dashboard-cards-viewer.html}).
     */
    @Test
    void shouldRenderTheFoldedCardsForTheBrowserTests() throws IOException {
        List<SongRequestEntity> queue = List.of(
                numbered(11, 12, "Daft Punk - One More Time", "daft punk one more time", 4, 2),
                numbered(12, 13, "sanah - Szampan", "orła cień", 1, 0),
                numbered(13, 14, "Golec uOrkiestra - Hej sokoły", "hej sokoły dla babci", 2, 0));
        // this evening's: the line above them is the quiet rule, not the yellow one about tonight
        queue.forEach(request -> request.setRequestedAt(java.time.Instant.now()));
        // the first one with four guests' dedications (V38): the newest three shown, "+1 więcej"; a phone folds them to "💌 4"
        queue.getFirst().setDedications(4);
        dedications = Map.of(11L, List.of(dedication(11, "Dla Zosi"), dedication(11, "Dla Ani"),
                dedication(11, "Dla Damiana od najlepszego wujka")));
        String owner;
        try {
            owner = renderDashboard(party(), queue, PL);
        } finally {
            dedications = Map.of();
        }
        assertThat(owner).contains("💌 „Dla Damiana od najlepszego wujka”", ">+1 więcej<", "s2p-dedication-count", ">💌 4<",
                "title=\"Dedykacje gości — dotknij karty, żeby je przeczytać\"");
        assertThat(owner).contains("class=\"btn btn-sm d-md-none s2p-card-toggle\" aria-expanded=\"false\"",
                "aria-label=\"Szczegóły\"", "s2p-check-song", "s2p-host-wanted", "💸 2", ">Podejrzyj<");
        // "Kopiuj" and the queue's keys (queue-keys.js): "Zagrane" / "Pomiń" by the keyboard only for whom may press them
        assertThat(owner).contains("s2p-btn-copy", ">Kopiuj<", "data-copied=\"Skopiowano\"",
                "id=\"queueKeys\"", ">Skróty klawiszowe<", "<kbd>Enter</kbd> <span class=\"s2p-key-what\">zagrane</span>",
                "<kbd>S</kbd> <span class=\"s2p-key-what\">pomiń</span>", "<kbd>Backspace</kbd> <span class=\"s2p-key-what\">cofnij</span>");
        assertThat(owner).contains("id=\"queueClearing\"", ">Prośby znikają z kolejki po 24\u00A0h.<").doesNotContain("data-clearing=");
        assertThat(owner).as("the way out of a spent day (W4)").contains(">Odblokuj prośby gości<");
        write("dashboard-cards.html", owner);

        // the staff's "Podgąd": the plain cards, one line each (queue-cards-viewer) — the dedications are the owner's page's
        queue.getFirst().setDedications(0);
        PartyStaffService staff = mock(PartyStaffService.class);
        String viewer = renderDashboard(party(), queue, PL, new GuestRequestLimiter(30, 10, 300, ""), kasia(), staff,
                new MockHttpSession(), new PartyStaffService.Access(party(), false, StaffRole.VIEWER.permissions()), null);
        assertThat(viewer).contains("s2p-card-toggle", ">Kopiuj<", "<kbd>C</kbd> <span class=\"s2p-key-what\">kopiuj</span>",
                        "<kbd>Esc</kbd> <span class=\"s2p-key-what\">odznacz</span>")
                .doesNotContain("action=\"/dj/dashboard/play\"", "action=\"/dj/dashboard/tip-count\"", "<kbd>Enter</kbd>",
                        "action=\"/dj/dashboard/guest-limit-reset\"");
        write("dashboard-cards-viewer.html", viewer);

        // a remix asked for after the original: the DJ reads it on the folded card too ({@code queue-other-version}), however long its name
        SongRequestEntity song = numbered(14, 15, "Skaner - Lato w Kołobrzegu", "lato w kołobrzegu", 3, 0);
        song.setOtherVersions("Skaner - Lato w Kołobrzegu (DJ Sequence Remix)\nSkaner - Lato w Kołobrzegu (Live)");
        SongRequestEntity longNames = numbered(15, 16, "Modjo - Lady (Hear Me Tonight)", "modjo lady", 4, 0);
        longNames.setOtherVersions("Modjo - Lady (" + "Bardzo Długa Nazwa Wersji ".repeat(6) + "Remix)\nModjo - Lady ("
                + "Jeszcze Dłuższa Nazwa Wersji ".repeat(6) + "Edit)\nModjo - Lady (Live)");
        write("dashboard-other-version.html", renderDashboard(party(), List.of(song, longNames), PL));
    }

    /**
     * The line above the queue: requests leave it after a day. The way to the events is for whom may open them, in a plan that has them;
     * the rest read the rule alone.
     */
    @Test
    void theQueueSaysItsRequestsLeaveAfterADay_withTheWayToTheEvents_forWhomMayOpenThem() {
        String rule = "Prośby starsze niż 24\u00a0h znikają z kolejki i trafiają do historii.";
        String events = "href=\"/dj/wishes?party=" + PARTY + "\">Użyj Wydarzeń →</a>";
        List<SongRequestEntity> queue = List.of(song(1, "Alpha"));
        PartySettingsEntity party = party();

        assertThat(renderDashboard(party, queue, PL)).contains("id=\"queueClearing\"", rule, "Zbierasz piosenki przed imprezą?", events);
        assertThat(renderStaffPanel(StaffRole.QUEUE, List.of())).contains(rule).doesNotContain(events);
        assertThat(renderDashboard(party, queue, PL, new GuestRequestLimiter(30, 10, 300, ""), ownerToken(), mock(PartyStaffService.class),
                new MockHttpSession(), new PartyStaffService.Access(party, true, StaffPermission.all()), null,
                com.scan2play.service.Plans.enforced())).as("the Free plan").contains(rule).doesNotContain(events);
    }

    /**
     * The morning of a DJ who collects songs: a night has taken 152 requests, the next one takes two more. One button puts the first back,
     * one keeps the others; who may only look reads both lines without them. {@code dashboard-morning.html} for the browser tests.
     */
    @Test
    void aCollectedQueueInTheMorning_offersToPutBackAndToKeep() throws IOException {
        List<SongRequestEntity> queue = List.of(numbered(11, 12, "Wilki - Baśka", "baśka", 3, 0), numbered(12, 13, "sanah - Szampan", "szampan", 1, 0));
        clearedNight = new DjService.ClearedNight(java.time.LocalDate.of(2026, 12, 30).atTime(4, 40)
                .atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant(), 152);
        try {
            String html = renderDashboard(party(), queue, PL);
            assertThat(html).contains("id=\"queueCleared\"", "action=\"/dj/dashboard/restore-day\"", ">↩ Przywróć<", "action=\"/dj/dashboard/keep-queue\"",
                    ">Zostaw na kolejną dobę<", "data-cleared-day=\"2026-12-30\"", "data-clearing=\"2 prośby znikną");
            write("dashboard-morning.html", html);

            assertThat(renderStaffPanel(StaffRole.VIEWER, List.of())).contains("id=\"queueCleared\"", "data-cleared-day=\"2026-12-30\"")
                    .doesNotContain("/dj/dashboard/restore-day", "/dj/dashboard/keep-queue");
        } finally {
            clearedNight = null;
        }
    }

    /**
     * The panel of someone on the party's staff with the role "Obsługa kolejki" (V30, V32): the queue, the history, the notifications,
     * closing the party, the QR code — no settings, no lists, no staff. One line says whose panel it is and the role; unfolded, what
     * she may do. A bartender without a party of her own: no switcher, but "Załóż własną imprezę" in the menu.
     * {@code dashboard-staff.html} for the browser tests.
     */
    @Test
    void theStaffsPanel_queueRole_isTheQueueAndTheHistory() throws IOException {
        String html = renderStaffPanel(StaffRole.QUEUE, List.of(new PartyStaffService.Panel(PARTY, "Klub Ola", false)));
        write("dashboard-staff.html", html);

        assertThat(html).doesNotContain("??");
        assertThat(html).contains("id=\"panelNote\"", "Dołączono do obsługi: Klub Ola.",
                "id=\"panelBar\"", ">Klub Ola<", "id=\"panelRole\"", ">Obsługa kolejki<", "id=\"panelCan\"",
                "data-permission=\"QUEUE\"", "Zagrane, Pomiń, Cofnij, Przywróć", "data-permission=\"CLEAR_QUEUE\"",
                "action=\"/dj/dashboard/play\"", "action=\"/dj/dashboard/dismiss\"", "id=\"clearQueueBtn\"", "data-dj-tab=\"settings\"",
                "action=\"/dj/dashboard/add-song\"",
                "action=\"/dj/end-party\"", "Zakończyć imprezę: Klub Ola?",
                "id=\"leaveStaffBtn\"", "action=\"/dj/staff/leave\"", "Opuścić obsługę tej imprezy?",
                // no party of her own: made on purpose from the menu, never by a click on "Mój panel"
                "id=\"makeOwnPartyBtn\"", ">Załóż własną imprezę<",
                "id=\"panelAccess\" value=\"QUEUE,TIPS,CLEAR_QUEUE,OPEN_CLOSE,HISTORY\"");
        assertThat(html).as("one panel only: nothing to switch to").doesNotContain("id=\"panelSwitcher\"", "Mój panel");
        assertThat(html).as("the staff's button opens the QR code only").contains(">Kod QR<").doesNotContain(">Impreza i kod QR<");
        assertThat(html).doesNotContain("action=\"/dj/delete-account\"", "id=\"staffMenuLink\"");
        assertThat(html).as("the staff's own other devices: theirs to log out too").contains("action=\"/dj/logout-others\"");
        assertThat(html).as("no \"Wklej link\" on another's party: she has joined already (the owner, 2026-10-10)")
                .doesNotContain("id=\"joinStaffForm\"", "action=\"/dj/join\"");
        assertThat(html).as("the QR code, its link and its print: the staff's too — it is on the tables anyway (the owner, 2026-10-09)")
                .contains("id=\"partyLinkInput\"", "value=\"http://localhost:8080/p/HARN1\"", "id=\"qrPrintLink\"", "aria-label=\"Link dla gości\"",
                        "id=\"tvScreenLink\"");
        assertThat(html).as("the owner's: the settings, the limits, the lists, the profiles, the tip link, the staff")
                .doesNotContain("action=\"/dj/dashboard/vibe\"", "action=\"/dj/dashboard/limits\"", "id=\"hostListsCard\"",
                        "action=\"/dj/dashboard/dj-links\"", "action=\"/dj/dashboard/tip-link\"",
                        "Inv_123-xyz", "id=\"hostLinkInput\"", "/h/", "data-open-settings");
        assertThat(html).as("the events need their own permission").doesNotContain("id=\"eventsLink\"");
    }

    /** "Podgląd" (V32): the queue and the history to look at — no button that changes anything. */
    @Test
    void theStaffsPanel_viewer_changesNothing() {
        String html = renderStaffPanel(StaffRole.VIEWER, List.of(new PartyStaffService.Panel(PARTY, "Klub Ola", false)));

        assertThat(html).contains(">Podgląd<", "id=\"song-list\"", ">Wilki - Baśka<", "data-dj-tab=\"history\"")
                .doesNotContain("action=\"/dj/dashboard/play\"", "action=\"/dj/dashboard/dismiss\"", "id=\"clearQueueBtn\"",
                        "action=\"/dj/end-party\"", "action=\"/dj/start-party\"", "s2p-tip-count", "data-permission=\"QUEUE\"",
                        "id=\"addSongToggle\"", "action=\"/dj/dashboard/add-song\"");
    }

    /** "Współorganizator" (V32): the party's settings cards too — still not the staff, the profiles or the tip link. */
    @Test
    void theStaffsPanel_coOrganiser_hasTheSettingsButNotTheStaffOrTheMoney() {
        String html = renderStaffPanel(StaffRole.CO_ORGANISER, List.of(new PartyStaffService.Panel(PARTY, "Klub Ola", false)));

        assertThat(html).contains(">Współorganizator<", ">Impreza i kod QR<", "id=\"partyCard\"", "data-open-settings")
                .doesNotContain("action=\"/dj/dashboard/tip-link\"", "id=\"staffMenuLink\"",
                        "action=\"/dj/delete-account\"");
    }

    /** A DJ with a party of her own on another's staff: the other panel to open, her own named as the guests see it. */
    @Test
    void theStaffsPanel_withAPartyOfTheirOwn_offersTheirPanel() {
        String html = renderStaffPanel(StaffRole.QUEUE, List.of(new PartyStaffService.Panel("KASIA", "DJ Kasia", true),
                new PartyStaffService.Panel(PARTY, "Klub Ola", false)));

        assertThat(html).contains("id=\"panelSwitcher\"", "action=\"/dj/panel\"", ">DJ Kasia (Twoja impreza)<",
                "name=\"party\" value=\"KASIA\"", "name=\"party\" value=\"HARN1\"");
        String current = html.substring(html.indexOf("name=\"party\" value=\"HARN1\""));
        assertThat(current.substring(0, current.indexOf("</button>"))).as("the panel open now is lit").contains("aria-current=\"page\"");
    }

    @Test
    @DisplayName("the same party in English (written to target/browser-harness/dashboard-en.html): the page says which language it is")
    void shouldRenderTheDashboardInEnglish() throws IOException {
        String html = renderDashboard(party(), List.of(song(1, "Song One")), Locale.ENGLISH);

        assertWhatTheScriptsNeed(html);
        assertThat(html).contains(">⏭ Skip<", ">▶ Played<", ">Preview<", ">Settings<", ">QR code<");
        write("dashboard-en.html", html);
    }

    @Test
    @DisplayName("<html lang> is the language of the texts: the bundle that wrote them says it, so they cannot disagree (a locale without a bundle gets the English one)")
    void shouldDeclareTheLanguageOfTheTexts() {
        assertThat(renderDashboard(party(), List.of(), PL)).contains("<html lang=\"pl\">");
        assertThat(renderDashboard(party(), List.of(), Locale.ENGLISH)).contains("<html lang=\"en\">");
        // A German browser: there is no German bundle, the texts are the English ones — and so is the declared language
        // (a `${#locale.language}` would have said "de" over English texts)
        String german = renderDashboard(party(), List.of(song(1, "Song One")), Locale.GERMAN);
        assertThat(german).contains(">Preview<", "<html lang=\"en\">");
    }

    /**
     * When the entry {@code i} of the sample timeline happened, counting back from the newest (1): every entry a minute older than
     * the one before, the first five on Tuesday 29.09, the rest on Monday 28.09 — two days, so the history has two day headings.
     */
    private static Instant historyAt(int i) {
        java.time.LocalDateTime start = i <= 5 ? java.time.LocalDateTime.of(2026, 9, 29, 22, 0) : java.time.LocalDateTime.of(2026, 9, 28, 23, 30);
        return start.atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant().minus(i, ChronoUnit.MINUTES);
    }

    /** A row of the sample timeline: {@code i} counts back from the newest (1), see {@link #historyAt}. */
    private static HistoryEntry historyEntry(int i, String title, String decision) {
        // the 3rd the DJ skipped ("⏭ Pominięta przez DJ-a", "↩ Przywróć"), with the AI's longer comment kept (a phone's card shows it);
        // the 6th the DJ cleared with the queue
        return new HistoryEntry((long) i, historyAt(i), title, "https://www.youtube.com/results?search_query=song" + i, "Pop", decision,
                i == 3 ? "Klasyk wesel, ale parkiet chce dziś czegoś szybszego — może później?" : "ok",
                // the guest's words: the 2nd's are not in its song ("⚠ Sprawdź"), the 4th's are
                i == 2 ? "orła cień" : i == 4 ? "bravo" : null,
                i == 5 ? 12 : i == 8 ? 3 : 1,   // the votes: a ranking to sort (12 before 3 — as numbers)
                i == 3 ? historyAt(i) : null,
                i == 6 ? historyAt(i) : null);   // the 6th cleared with the whole queue ("🧹 Wyczyszczona przez DJ-a", V25)
    }

    /** What the real server does with a filter: the entries whose decision the filter includes (the flags are the real enum's). */
    private static boolean belongsTo(HistoryEntry entry, HistoryFilter filter) {
        return "rejected".equals(entry.decision()) ? filter.includesRejected() : filter.includesPlayed();
    }

    /** What the app's cleanup cleared on each day, for the next {@link #renderHistory}. */
    private static Map<String, Long> clearedDays = Map.of();

    /** The History tab's fragment as {@code DjDashboardController.historyFragment} builds it for what the service answers, rendered in Polish. */
    private static String renderHistory(HistoryFilter filter, int limit, List<HistoryEntry> entries, boolean hasMore) {
        return renderHistory(filter, limit, entries, hasMore, true, com.scan2play.service.Plans.off());
    }

    /** The History tab for the owner or ({@code owner} false) a person of the staff with every permission, under {@code plans}. */
    private static String renderHistory(HistoryFilter filter, int limit, List<HistoryEntry> entries, boolean hasMore, boolean isOwner,
                                        com.scan2play.service.PlanService plans) {
        PlayHistoryService history = mock(PlayHistoryService.class);
        when(history.getHistory(PARTY, limit, filter)).thenReturn(new PlayHistoryService.Page(entries, hasMore));
        when(history.clearedByTheApp(PARTY, entries)).thenReturn(clearedDays);
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        PartyStaffService.Access owner = new PartyStaffService.Access(party(), isOwner, StaffPermission.all());
        when(sessionHelper.access(any(), any(), any())).thenReturn(owner);
        when(sessionHelper.require(any(), any(), any(), any())).thenReturn(owner.party());
        DjDashboardController controller = new DjDashboardController(mock(DjService.class), mock(PartySettingsCommandService.class),
                mock(QrCodeService.class), sessionHelper, history, mock(GuestRequestLimiter.class), mock(PushNotificationService.class), mock(PartyStaffService.class), mock(com.scan2play.service.StaffInvitationService.class), plans, new com.scan2play.service.AiHealthMonitor(), com.scan2play.service.PartySchedules.of(mock(PartySettingsCommandService.class), com.scan2play.service.PartySchedules.FRIDAY_NOON), mock(com.scan2play.service.WelcomeEmailService.class), com.scan2play.service.FreeAiLimit.off(), org.mockito.Mockito.mock(com.scan2play.service.WishService.class), org.mockito.Mockito.mock(com.scan2play.service.PollService.class), org.mockito.Mockito.mock(com.scan2play.service.EventPlanService.class), org.mockito.Mockito.mock(com.scan2play.service.WishPickList.class));

        ConcurrentModel model = new ConcurrentModel();
        String view = controller.historyFragment(PARTY, limit, filter.param(), model, ownerToken(), new MockHttpSession());
        assertThat(view).isEqualTo("history :: historyTableContent");

        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(
                JakartaServletWebApplication.buildApplication(servletContext)
                        .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariables(model.asMap());
        return engine.process("history", Set.of("historyTableContent"), context);
    }

    @Test
    @DisplayName("the History tab as the dashboard fetches it: a first page and a longer one (\"Show more\") for each filter, through the real controller (written to target/browser-harness/history-<filter>[-more].html)")
    void shouldRenderTheHistoryForTheBrowserTests() throws IOException {
        // ten entries on one timeline, newest first: songs that played or were rejected
        List<HistoryEntry> timeline = List.of(
                historyEntry(1, "Żółć — piosenka", "played"), historyEntry(2, "Played Alpha", "played"), historyEntry(3, "Rejected Beat", "rejected"),
                historyEntry(4, "Played Bravo", "played"), historyEntry(5, "Guest Charlie", "played"), historyEntry(6, "Rejected Delta", "rejected"),
                historyEntry(7, "Played Echo", "played"), historyEntry(8, "Guest Foxtrot", "played"), historyEntry(9, "Rejected Golf", "rejected"),
                historyEntry(10, "Played Hotel", "played"));
        int firstPage = 4;   // a "page" of the sample is four entries, so that a short list has something to show more of

        for (HistoryFilter filter : HistoryFilter.values()) {
            List<HistoryEntry> ofKind = timeline.stream().filter(entry -> belongsTo(entry, filter)).toList();
            boolean older = ofKind.size() > firstPage;
            // the controller asks for a page of 50, and "Show more" for the 100 that its button carries (data-limit)
            String first = renderHistory(filter, 50, ofKind.subList(0, Math.min(firstPage, ofKind.size())), older);
            String more = renderHistory(filter, 100, ofKind, false);

            assertThat(first).as(filter.param()).contains("data-list-filter=\"" + filter.param() + "\"").doesNotContain("??");
            assertThat(first.contains("data-history-more")).as("%s: a button to show more only where older entries exist", filter.param()).isEqualTo(older);
            if (older) {
                assertThat(first).contains("data-limit=\"100\"");
            }
            assertThat(more).as(filter.param() + " (more)").doesNotContain("data-history-more").doesNotContain("??");
            if (filter == HistoryFilter.ALL) {
                // a heading where a new day starts (Polish weekday names: the fragment is rendered in Polish)
                assertThat(first.split("data-day-heading", -1).length - 1).as("the first page: one day").isEqualTo(1);
                assertThat(more.split("data-day-heading", -1).length - 1).as("the whole timeline: two days").isEqualTo(2);
                assertThat(more).contains("wtorek, 29.09", "poniedziałek, 28.09");
                assertThat(more.indexOf("wtorek, 29.09")).isLessThan(more.indexOf("poniedziałek, 28.09"));
            }
            write("history-" + filter.param() + ".html", first);
            write("history-" + filter.param() + "-more.html", more);
        }
    }

    /** The history the morning after a night's cleanup ({@code history-cleared.html}): one click puts the night's requests back. */
    @Test
    void shouldRenderAClearedDayForTheBrowserTests() throws IOException {
        List<HistoryEntry> night = java.util.stream.LongStream.rangeClosed(1, 3).mapToObj(i -> new HistoryEntry(i, historyAt(1), "Cleared " + i,
                null, "Pop", "rejected", "ok", null, 1, null, historyAt(1), (int) i, 0, false, false, false, true)).toList();
        clearedDays = Map.of(com.scan2play.util.Times.dayKey(historyAt(1)), 34L);
        try {
            String html = renderHistory(HistoryFilter.ALL, 50, night, true);
            assertThat(html).contains("↩ Przywróć wszystkie (34)").doesNotContain("??");
            write("history-cleared.html", html);
        } finally {
            clearedDays = Map.of();
        }
    }

    /**
     * The standalone history page ({@code /dj/history-view?party=}) as {@code DjDashboardController.historyView} builds it: a first
     * page with older entries to show — written to {@code history-page.html} for the browser scenario that checks its filter and
     * "Pokaż więcej" ask for the same party (review 2026-10-14 W7). The page names its party for the scripts.
     */
    @Test
    void shouldRenderTheStandaloneHistoryPageForTheBrowserTests() throws IOException {
        PlayHistoryService history = mock(PlayHistoryService.class);
        // and one the DJ added (V44) with a long title: on a phone's folded line "🎧" alone, so the song keeps its room
        HistoryEntry added = new HistoryEntry(11L, historyAt(1), "sanah - Najlepszy dzień w moim życiu",
                "https://www.youtube.com/results?search_query=sanah", "Pop", "played", null, null, 1, null, null, 9, 0, true);
        // and one from the wishes (V92): "📝" alone there too
        HistoryEntry wished = new HistoryEntry(12L, historyAt(1), "Ich Troje - Zawsze z Tobą", "https://www.youtube.com/results?search_query=troje",
                "Pop", "played", null, null, 9, null, null, 10, 0, true, false, true, false);
        // and one the app's cleanup cleared (V98): the longest word before a button ({@code history-cleared-restore-aligned})
        HistoryEntry cleared = new HistoryEntry(13L, historyAt(3), "Boney M. - Rasputin", "https://www.youtube.com/results?search_query=rasputin",
                "Pop", "rejected", "ok", "rasputin", 5, null, historyAt(3), 8, 0, false, false, false, true);
        when(history.getHistory(PARTY, 50, HistoryFilter.ALL)).thenReturn(new PlayHistoryService.Page(List.of(
                historyEntry(1, "Played Alpha", "played"), historyEntry(2, "Rejected Beat", "rejected"), added, wished, cleared), true));
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        PartyStaffService.Access owner = new PartyStaffService.Access(party(), true, StaffPermission.all());
        when(sessionHelper.access(any(), any(), any())).thenReturn(owner);
        when(sessionHelper.require(any(), any(), any(), any())).thenReturn(owner.party());
        DjDashboardController controller = new DjDashboardController(mock(DjService.class), mock(PartySettingsCommandService.class),
                mock(QrCodeService.class), sessionHelper, history, mock(GuestRequestLimiter.class), mock(PushNotificationService.class),
                mock(PartyStaffService.class), mock(com.scan2play.service.StaffInvitationService.class), com.scan2play.service.Plans.off(), new com.scan2play.service.AiHealthMonitor(), com.scan2play.service.PartySchedules.of(mock(PartySettingsCommandService.class), com.scan2play.service.PartySchedules.FRIDAY_NOON), mock(com.scan2play.service.WelcomeEmailService.class), com.scan2play.service.FreeAiLimit.off(), org.mockito.Mockito.mock(com.scan2play.service.WishService.class), org.mockito.Mockito.mock(com.scan2play.service.PollService.class), org.mockito.Mockito.mock(com.scan2play.service.EventPlanService.class), org.mockito.Mockito.mock(com.scan2play.service.WishPickList.class));

        ConcurrentModel model = new ConcurrentModel();
        assertThat(controller.historyView(50, null, PARTY, model, ownerToken(), new MockHttpSession())).isEqualTo("history");

        String html = historyPage(model, PL);
        assertThat(html).contains("id=\"partyCode\"", "value=\"" + PARTY + "\"", "data-history-more", "data-list-filter=\"played\"",
                        "s2p-added-by-dj", ">🎧 Dodana przez DJ-a<", ">📝 od gości, sprzed imprezy<")
                .doesNotContain("??");
        assertNothingInline(html);
        write("history-page.html", html);
        write("history-page-en.html", historyPage(model, Locale.ENGLISH));   // other words, other widths before the buttons
    }

    private static String historyPage(ConcurrentModel model, Locale locale) {
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(
                JakartaServletWebApplication.buildApplication(servletContext)
                        .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), locale);
        context.setVariables(model.asMap());
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "harness-csrf-token"));
        return engine.process("history", context);
    }

    // ---------------------------------------------------------------- the plans (V35)

    /** The plans not enforced (production today): not one mark of Pro anywhere — nothing changes for the DJs. */
    @Test
    void withThePlansNotEnforced_nothingSaysPro() {
        String html = renderDashboard(party(), List.of(numbered(11, 12, "Golec uOrkiestra - Hej sokoły", "hej sokoły", 1, 2)), PL);
        assertThat(html).contains(">Zabawne<", "s2p-btn-tip", "s2p-host-wanted")
                .doesNotContain("s2p-pro", "data-pro-offer", "· Pro", "W planie Pro", "<optgroup", "disabled=\"disabled\" value=\"FUNNY\"");
    }

    /**
     * An organiser without Pro, the plans enforced (variant B of the review 2026-10-14): the AI's other comment styles are there but
     * not to pick, and the queue changes nothing but what the plan has not: no 💸, no ⭐ of the hosts' list (kept, not applied). The
     * Pro features' cards with "PRO" are on the page "Ustawienia imprezy" (SettingsPageRenderTest).
     * {@code dashboard-free.html} for the browser tests.
     */
    @Test
    void aFreeOrganiser_seesProInTheCommentStyles_neverInTheQueue() throws IOException {
        PartySettingsEntity party = party();
        party.setRequestLimit(5);   // saved while on Pro: kept, but the party works with the defaults
        PartyStaffService staff = mock(PartyStaffService.class);
        String html = renderDashboard(party, List.of(numbered(11, 12, "Golec uOrkiestra - Hej sokoły", "hej sokoły", 1, 2)), PL,
                new GuestRequestLimiter(30, 10, 300, ""), ownerToken(), staff, new MockHttpSession(),
                new PartyStaffService.Access(party, true, StaffPermission.all()), null, com.scan2play.service.Plans.enforced());

        assertWhatTheScriptsNeed(html);
        assertThat(html).as("the comment styles: \"Klasyczne\" to pick, the others under \"W planie Pro\" and not")
                .contains(">Klasyczne<", "<optgroup label=\"W planie Pro\">", ">Zabawne<", ">Sarkastyczne<", ">Krótkie<")
                .doesNotContain("· Pro<")
                .containsPattern("disabled=\"disabled\"[^>]*value=\"FUNNY\"|value=\"FUNNY\"[^>]*disabled=\"disabled\"");
        assertThat(html).as("the queue: no 💸 and no ⭐ without Pro — the song's own number and the buttons stay")
                .contains("Golec uOrkiestra - Hej sokoły", "s2p-btn-played", "s2p-btn-skip")
                .doesNotContain("s2p-btn-tip", "action=\"/dj/dashboard/tip-count\"", "s2p-host-wanted");
        assertThat(html).as("the account menu: the plan and the pricing page").contains("id=\"pricingMenuLink\"", "Twój plan: Free · Cennik");
        assertThat(html).as("\"Zagrane samo\" (DECK): nothing of it in the queue, no offer either — /pro names it")
                .doesNotContain("id=\"deckToggle\"", "id=\"deckReader\"", "releases/download/zagrane");
        assertThat(html).as("the events are Pro: the settings' row offers them, the panel does not").doesNotContain("id=\"eventsLink\"");
        write("dashboard-free.html", html);
    }

    /** The Free plan's AI checks of the evening the page is rendered with (none by default). */
    private static com.scan2play.service.FreeAiLimit freeAiLimit = com.scan2play.service.FreeAiLimit.off();

    @org.junit.jupiter.api.AfterEach
    void noFreeAiLimit() {
        freeAiLimit = com.scan2play.service.FreeAiLimit.off();
    }

    /**
     * The Free plan's AI checks of the evening used (FreeAiLimit): the bar says the requests still come "bez oceny AI" — no offer of
     * Pro during the party; the settings' badge says 150/150. {@code dashboard-free-ai.html} for the browser tests.
     */
    @Test
    void pastTheFreePlansAiChecks_theBarSaysTheRequestsComeUnchecked() throws IOException {
        PartySettingsEntity party = party();
        com.scan2play.service.PlanService plans = com.scan2play.service.Plans.enforced();
        freeAiLimit = new com.scan2play.service.FreeAiLimit(150, plans);
        for (int i = 0; i < 151; i++) {
            freeAiLimit.tryAcquire(party);
        }
        String html = renderDashboard(party, List.of(), PL, new GuestRequestLimiter(30, 10, 300, ""), ownerToken(),
                mock(PartyStaffService.class), new MockHttpSession(), new PartyStaffService.Access(party, true, StaffPermission.all()),
                null, plans);

        assertWhatTheScriptsNeed(html);
        assertThat(html).containsPattern("class=\"alert alert-warning small py-2 mb-2\" role=\"status\" data-guest-limit=\"ai-limit\">")
                .contains("Oceny AI na ten wieczór wykorzystane (150 w planie Free)", "data-limit-near=\"ai\"", "data-limit=\"150\"")
                .as("no offer of Pro during the party").doesNotContain("data-free-ai-yesterday");
        write("dashboard-free-ai.html", html);
    }

    /** The staff past the Free plan's checks: the bar and the tooltip say what happens, not which plan the organiser has. */
    @Test
    void pastTheFreePlansAiChecks_theStaffAreNotToldOfThePlan() {
        PartySettingsEntity party = party();
        com.scan2play.service.PlanService plans = com.scan2play.service.Plans.enforced();
        freeAiLimit = new com.scan2play.service.FreeAiLimit(150, plans);
        for (int i = 0; i < 151; i++) {
            freeAiLimit.tryAcquire(party);
        }
        SongRequestEntity unchecked = song(1, "cokolwiek gość wpisał");
        unchecked.setChecked(false);
        String staffs = renderDashboard(party, List.of(unchecked), PL, new GuestRequestLimiter(30, 10, 300, ""), kasia(),
                mock(PartyStaffService.class), new MockHttpSession(),
                new PartyStaffService.Access(party, false, StaffRole.CO_ORGANISER.permissions()), null, plans);
        assertThat(staffs).contains("⚠ Oceny AI na ten wieczór wykorzystane. Prośby gości nadal przychodzą", "title=\"AI nie działało, gdy przyszła, albo podało inną piosenkę")
                .doesNotContain("planie Free", "planu Free");
        String owners = renderDashboard(party, List.of(unchecked), PL, new GuestRequestLimiter(30, 10, 300, ""), ownerToken(),
                mock(PartyStaffService.class), new MockHttpSession(), new PartyStaffService.Access(party, true, StaffPermission.all()),
                null, plans);
        assertThat(owners).contains("(150 w planie Free)", "oceny planu Free na ten wieczór");
    }

    /** The day after the checks ran out: the organiser alone sees what came unchecked, and the way to Pro; the staff nothing. */
    @Test
    void theDayAfter_theOrganiserSeesWhatCameUnchecked_andTheWayToPro() throws IOException {
        PartySettingsEntity party = party();
        com.scan2play.service.PlanService plans = com.scan2play.service.Plans.enforced();
        java.util.concurrent.atomic.AtomicReference<java.time.Instant> now =
                new java.util.concurrent.atomic.AtomicReference<>(java.time.Instant.parse("2026-11-07T20:00:00Z"));
        freeAiLimit = new com.scan2play.service.FreeAiLimit(150, plans, new java.time.Clock() {
            @Override public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
            @Override public java.time.Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public java.time.Instant instant() { return now.get(); }
        });
        for (int i = 0; i < 212; i++) {
            freeAiLimit.tryAcquire(party);
        }
        now.set(java.time.Instant.parse("2026-11-08T11:00:00Z"));   // the next day, 12:00 in Warsaw

        String html = renderDashboard(party, List.of(), PL, new GuestRequestLimiter(30, 10, 300, ""), ownerToken(),
                mock(PartyStaffService.class), new MockHttpSession(), new PartyStaffService.Access(party, true, StaffPermission.all()),
                null, plans);
        assertThat(html).contains("data-free-ai-yesterday", "Wczoraj goście wysłali 212 próśb do oceny, AI oceniło 150",
                "W Pro AI ocenia każdą prośbę.", "href=\"/pro\"", ">Zobacz, co daje Pro<");
        write("dashboard-free-ai-yesterday.html", html);   // the browser tests
        assertThat(html).as("a new evening: no bar").containsPattern("data-guest-limit=\"ai-limit\"[^>]*d-none|d-none[^>]*data-guest-limit=\"ai-limit\"");

        String staffs = renderDashboard(party, List.of(), PL, new GuestRequestLimiter(30, 10, 300, ""), kasia(),
                mock(PartyStaffService.class), new MockHttpSession(),
                new PartyStaffService.Access(party, false, StaffRole.CO_ORGANISER.permissions()), null, plans);
        assertThat(staffs).as("the staff: not theirs to buy").doesNotContain("data-free-ai-yesterday");

        freeAiLimit.tryAcquire(party);   // this evening's first request: a party again
        assertThat(renderDashboard(party, List.of(), PL, new GuestRequestLimiter(30, 10, 300, ""), ownerToken(),
                mock(PartyStaffService.class), new MockHttpSession(), new PartyStaffService.Access(party, true, StaffPermission.all()),
                null, plans)).as("no offer of Pro during the next party").doesNotContain("data-free-ai-yesterday");
    }

    /** An evening that used exactly the Free plan's checks sent nothing unchecked: no note the next day. */
    @Test
    void theDayAfter_exactlyTheLimit_noNote() {
        PartySettingsEntity party = party();
        com.scan2play.service.PlanService plans = com.scan2play.service.Plans.enforced();
        java.util.concurrent.atomic.AtomicReference<java.time.Instant> now =
                new java.util.concurrent.atomic.AtomicReference<>(java.time.Instant.parse("2026-11-07T20:00:00Z"));
        freeAiLimit = new com.scan2play.service.FreeAiLimit(150, plans, new java.time.Clock() {
            @Override public java.time.ZoneId getZone() { return java.time.ZoneOffset.UTC; }
            @Override public java.time.Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public java.time.Instant instant() { return now.get(); }
        });
        for (int i = 0; i < 150; i++) {
            freeAiLimit.tryAcquire(party);
        }
        now.set(java.time.Instant.parse("2026-11-08T11:00:00Z"));
        assertThat(renderDashboard(party, List.of(), PL, new GuestRequestLimiter(30, 10, 300, ""), ownerToken(),
                mock(PartyStaffService.class), new MockHttpSession(), new PartyStaffService.Access(party, true, StaffPermission.all()),
                null, plans)).doesNotContain("data-free-ai-yesterday");
    }

    /** The gift of Pro (scan2play.plans.gift-until): one quiet line to the organiser — until when, and the pricing page; the staff nothing. */
    @Test
    void theGiftOfPro_isOneLineToTheOrganiser() throws IOException {
        PartySettingsEntity party = party();
        com.scan2play.repository.DjPlanRepository rows = mock(com.scan2play.repository.DjPlanRepository.class);
        when(rows.findById(anyString())).thenReturn(java.util.Optional.empty());
        com.scan2play.service.PlanService plans = new com.scan2play.service.PlanService(rows,
                new org.springframework.cache.concurrent.ConcurrentMapCacheManager(com.scan2play.service.PlanService.CACHE), true, "", 0,
                java.time.LocalDate.now(com.scan2play.util.Times.DISPLAY_ZONE).plusDays(3).toString());
        String html = renderDashboard(party, List.of(), PL, new GuestRequestLimiter(30, 10, 300, ""), ownerToken(),
                mock(PartyStaffService.class), new MockHttpSession(), new PartyStaffService.Access(party, true, StaffPermission.all()),
                null, plans);
        assertThat(html).contains("data-plan-gift", "Scan2Play ma teraz plany Free i Pro. Do ", "masz Pro w prezencie, potem plan Free.",
                ">Zobacz cennik →<");
        write("dashboard-plan-gift.html", html);   // the browser tests
        String staffs = renderDashboard(party, List.of(), PL, new GuestRequestLimiter(30, 10, 300, ""), kasia(),
                mock(PartyStaffService.class), new MockHttpSession(),
                new PartyStaffService.Access(party, false, StaffRole.CO_ORGANISER.permissions()), null, plans);
        assertThat(staffs).doesNotContain("data-plan-gift");
        assertThat(renderDashboard(party, List.of(), PL)).as("the plans off: nothing").doesNotContain("data-plan-gift");
    }

    /** Below 80 % of the checks: no line, no bar — and no badge of AI checks while the plans are off. */
    @Test
    void belowTheFreePlansAiChecks_nothingShows_andNothingWhilePlansAreOff() {
        PartySettingsEntity party = party();
        com.scan2play.service.PlanService plans = com.scan2play.service.Plans.enforced();
        freeAiLimit = new com.scan2play.service.FreeAiLimit(150, plans);
        freeAiLimit.tryAcquire(party);
        String html = renderDashboard(party, List.of(), PL, new GuestRequestLimiter(30, 10, 300, ""), ownerToken(),
                mock(PartyStaffService.class), new MockHttpSession(), new PartyStaffService.Access(party, true, StaffPermission.all()),
                null, plans);
        assertThat(html).containsPattern("data-guest-limit=\"ai-limit\"[^>]*d-none|d-none[^>]*data-guest-limit=\"ai-limit\"")
                .containsPattern("data-limit-near=\"ai\"[^>]*hidden");
        freeAiLimit = com.scan2play.service.FreeAiLimit.off();
        assertThat(renderDashboard(party, List.of(), PL, new GuestRequestLimiter(30, 10, 300, ""), ownerToken(),
                mock(PartyStaffService.class), new MockHttpSession(), new PartyStaffService.Access(party, true, StaffPermission.all()),
                null, com.scan2play.service.Plans.off())).doesNotContain("ai-limit", "data-limit-near=\"ai\"");
    }

    /** The staff of a party without Pro (V35): nothing of Pro, no row of a Pro feature — the staff cannot buy it (6.7: hidden). */
    @Test
    void theStaffOfAFreeParty_seeNoPro_andNoRowOfAProFeature() {
        String html = renderDashboard(party(), List.of(), PL, new GuestRequestLimiter(30, 10, 300, ""), kasia(),
                mock(PartyStaffService.class), new MockHttpSession(),
                new PartyStaffService.Access(party(), false, StaffRole.CO_ORGANISER.permissions()), null,
                com.scan2play.service.Plans.enforced());
        assertThat(html).contains("id=\"partyCard\"", ">Klasyczne<")
                .doesNotContain("s2p-pro", "· Pro", "<optgroup", ">Zabawne<", "pricingMenuLink");
    }

    /** An organiser with Pro, the plans enforced: the panel as today. */
    @Test
    void aProOrganiser_hasThePanelAsToday() {
        PartySettingsEntity party = party();
        String html = renderDashboard(party, List.of(numbered(11, 12, "Golec uOrkiestra - Hej sokoły", "hej sokoły", 1, 2)), PL,
                new GuestRequestLimiter(30, 10, 300, ""), ownerToken(), mock(PartyStaffService.class), new MockHttpSession(),
                new PartyStaffService.Access(party, true, StaffPermission.all()), null, com.scan2play.service.Plans.enforced("owner"));
        assertThat(html).contains(">Zabawne<", "s2p-btn-tip", "s2p-host-wanted", "Twój plan: Pro · Cennik")
                .doesNotContain("s2p-pro", "· Pro<", "<optgroup");
        assertThat(html).as("\"Zagrane samo\": the button, the card and the program's three downloads with the first start's help")
                .contains("id=\"deckToggle\"", "id=\"deckReader\"", "Pobierz program:",
                        "releases/download/zagrane/Scan2Play-Zagrane-windows.zip", "releases/download/zagrane/Scan2Play-Zagrane-macos.zip",
                        "releases/download/zagrane/Scan2Play-Zagrane-macos-intel.zip", "Mac (M1 i nowsze)", "Mac (Intel)",
                        "„Uruchom mimo to”", "„Otwórz mimo to”");
        String card = html.substring(html.indexOf("id=\"deckReader\""), html.indexOf("</section>", html.indexOf("id=\"deckReader\"")));
        // one way only, the program: a second one in the browser was too much to choose from (variant E parked, docs/ideas.md item 18)
        assertThat(card).as("no reading in this browser").doesNotContain("deckBrowser", "deckPick",   // the button "Wskaż folder historii" of E; the program's own is named in its help
                "Ta karta panelu musi zostać otwarta", "Chrome lub Edge", "W tej przeglądarce");
        assertThat(card).as("what reaches Scan2Play: said once").containsOnlyOnce("trafiają tylko wykonawca, tytuł i godzina");
        assertThat(card).as("a card as \"Impreza\": framed, the first time's three steps in order, the privacy line last")
                .contains("class=\"card bg-dark border-secondary p-3 mb-3 s2p-deck-reader\"", "class=\"s2p-deck-steps");
        assertThat(card.indexOf("Pobierz program:")).isLessThan(card.indexOf("Rozpakuj plik zip i uruchom"));
        assertThat(card.indexOf("Rozpakuj plik zip i uruchom")).isLessThan(card.indexOf("Połącz go z tą imprezą:"));
        assertThat(card.indexOf("Połącz go z tą imprezą:")).isLessThan(card.indexOf("trafiają tylko wykonawca"));
        assertThat(card).as("when a song is marked: VirtualDJ writes it to its history some 45 seconds after it started")
                .contains("około 45 sekund");
        assertThat(card).as("Serato of any version: the program reads 4 and 5 (no version named, as if only 4 were); Spotify and Tidal too")
                .contains("historię VirtualDJ, Serato i djay oraz to, co grają Spotify i Tidal, i sam oznacza").doesNotContain("Serato 4");
        assertThat(card).as("the first start: SmartScreen's own words; a Windows that gives no way past it leads to the panel's help; "
                        + "the Mac's second question")
                .contains("„System Windows ochronił ten komputer”", "Jeśli „Uruchom mimo to” się nie pojawia",
                        "napisz do nas przez „Pomoc i kontakt”", "potwierdź hasłem",
                        "Program nie widzi historii VirtualDJ, Serato albo djay? W jego oknie: „Wskaż folder historii…”",
                        "„VirtualDJ, Serato albo djay nie na liście?”");
        assertThat(card).as("Spotify and Tidal: on Windows only playing (Windows' media sessions, no window needed); the Mac's "
                        + "question about controlling Spotify allowed")
                .contains("na Windows wystarczy, że grają", "może sterować Spotify — pozwól").doesNotContain("musi być otwarte");
    }

    /** "Podsumowanie wieczoru" (V35): to an organiser without Pro, the way to /pro with "PRO"; to the staff of such a party, nothing. */
    @Test
    void theEveningSummary_withoutPro_leadsToWhatProAdds() {
        List<HistoryEntry> one = List.of(historyEntry(1, "Played Alpha", "played"));
        assertThat(renderHistory(HistoryFilter.ALL, 50, one, false, true, com.scan2play.service.Plans.off()))
                .contains("href=\"/dj/summary?party=HARN1\"").doesNotContain("s2p-pro");
        assertThat(renderHistory(HistoryFilter.ALL, 50, one, false, true, com.scan2play.service.Plans.enforced()))
                .contains("id=\"summaryLink\"", "href=\"/pro\"", ">Podsumowanie wieczoru<", "class=\"s2p-pro\">PRO<")
                .doesNotContain("/dj/summary");
        assertThat(renderHistory(HistoryFilter.ALL, 50, one, false, false, com.scan2play.service.Plans.enforced()))
                .doesNotContain("id=\"summaryLink\"", "s2p-pro");
    }

    /**
     * The DJ's panel of a made-up party, for the pictures of the landing page (src/test/browser/screenshots.py: a laptop's screen,
     * {@code static/images/landing/dashboard-<lang>.webp}): the queue with the guests' words, the AI's comments, the votes, a song on the
     * hosts' list (⭐), one to check (⚠) and tips. No real person in it. The English picture has songs known everywhere and the guests'
     * words in English (the owner, 2026-10-18: Zenek, sanah and Podsiadło are known in Poland only).
     */
    @Test
    void theLandingPagesPicture_ofTheDashboard() throws IOException {
        for (Locale locale : List.of(PL, Locale.ENGLISH)) {
            boolean pl = locale == PL;
            PartySettingsEntity party = party();
            party.setDjName(pl ? "DJ Kuba" : "DJ Alex");
            party.setGlobalVibe(VibeType.WEDDING_CLASSICS);
            party.setHostWanted(pl ? "Przez twe oczy zielone" : "I Wanna Dance with Somebody");
            List<SongRequestEntity> queue = List.of(
                    pl ? demo(21, 12, "Zenek Martyniuk - Przez twe oczy zielone", "zenek oczy zielone", 9, 0, 1,
                            "Sala już śpiewa — to musi polecieć!")
                       : demo(21, 12, "Whitney Houston - I Wanna Dance with Somebody", "whitney dance with somebody", 9, 0, 1,
                            "The whole room sings this one!"),
                    demo(22, 15, "ABBA - Dancing Queen", "abba dancing queen", 6, 2, 4,
                            pl ? "Klasyk parkietu, idealny na rozkręcenie." : "A dance-floor classic, perfect to warm up."),
                    pl ? demo(23, 18, "Dawid Podsiadło - Małomiasteczkowy", "podsiadło małomiasteczkowy", 4, 0, 7,
                            "Świetny wybór na drugą część wieczoru.")
                       : demo(23, 18, "Ed Sheeran - Perfect", "ed sheeran perfect", 4, 0, 7,
                            "Great pick for the slow dance."),
                    demo(24, 21, "Smash Mouth - All Star", pl ? "ta piosenka ze shreka" : "the shrek song", 2, 0, 11,
                            pl ? "Dobra energia, wszyscy znają refren." : "Good energy, everyone knows the chorus."),
                    demo(25, 23, "Queen - Don't Stop Me Now", "queen dont stop me now", 3, 1, 14,
                            pl ? "Petarda na koniec seta!" : "A banger to end the set!"));
            // the guests' dedications (V38) under two songs
            queue.get(0).setDedications(2);
            queue.get(2).setDedications(1);
            dedications = Map.of(
                    21L, List.of(dedication(21, pl ? "Dla Młodej Pary — wszystkiego najlepszego!" : "For the newlyweds — all the best!"),
                            dedication(21, pl ? "Dla babci Heli" : "For Grandma Helen")),
                    23L, List.of(dedication(23, pl ? "Dla Ani na 18-stkę" : "For Mum and Dad — 30 years together")));
            String html;
            try {
                html = renderDashboard(party, queue, locale);
            } finally {
                dedications = Map.of();
            }
            write("landing-demo-dashboard-" + locale.getLanguage() + ".html", html);
            assertThat(html).contains(pl ? "DJ Kuba" : "DJ Alex", "s2p-host-wanted", "s2p-check-song",
                    pl ? "Dla babci Heli" : "For Grandma Helen", pl ? "Dla Ani na 18-stkę" : "For Mum and Dad — 30 years together")
                    .doesNotContain("??", pl ? ">wczoraj<" : ">yesterday<");
            if (!pl) {
                assertThat(html).as("songs known everywhere, the guests' words in English")
                        .doesNotContain("Zenek", "Podsiadło", "sanah", "zielone", "shreka");
            }
            write("landing-demo-dashboard-" + locale.getLanguage() + ".html", html);
        }
    }

    private static SongRequestEntity demo(long id, int number, String name, String guestText, int votes, int tips, int minute,
                                          String comment) {
        SongRequestEntity request = song(id, name);
        request.setRequestNumber(number);
        request.setGuestText(guestText);
        request.setVotes(votes);
        request.setTips(tips);
        request.setDjComment(comment);
        // today, whenever the pictures are made: the day under the time says "dziś" ("wczoraj" with a fixed date a day later)
        request.setRequestedAt(java.time.LocalDate.now(com.scan2play.util.Times.DISPLAY_ZONE).atTime(21, minute)
                .atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant());
        return request;
    }

    /**
     * The screen for a TV (Next 7 c, an idea from Rekwest): under the QR code's print, the party's public screen in a new tab — the
     * most wanted songs and the code, to open on a TV or a laptop by a projector.
     */
    @Test
    void theQrCard_leadsToTheTvScreen() {
        String html = renderDashboard(party(), List.of(), PL);
        // the screen speaks the panel's language (the owner, 2026-10-23): the link carries it to the TV
        assertThat(DashboardPageRenderTest.tagOf(html, "tvScreenLink")).contains("href=\"/p/HARN1/tv?lang=pl\"", "target=\"_blank\"",
                "rel=\"noopener\"");
        assertThat(html).contains(">📺 Ekran na TV<");
        assertThat(html.indexOf("id=\"tvScreenLink\"")).as("beside the print").isGreaterThan(html.indexOf("id=\"qrPrintLink\""));
        String english = renderDashboard(party(), List.of(), Locale.ENGLISH);
        assertThat(english).contains(">📺 Screen for a TV<");
        assertThat(DashboardPageRenderTest.tagOf(english, "tvScreenLink")).contains("href=\"/p/HARN1/tv?lang=en\"");
        assertThat(DashboardPageRenderTest.tagOf(renderDashboard(party(), List.of(), Locale.GERMAN), "tvScreenLink"))
                .as("any other language: English").contains("href=\"/p/HARN1/tv?lang=en\"");
    }

    /**
     * The language in the menu "Konto" (the owner, 2026-10-18): the panel's footer is far under a long queue, so the menu has
     * "Polski" / "English" too — this panel ({@code ?party=}) in that language, the one shown marked.
     */
    @Test
    void theAccountMenu_switchesTheLanguage() {
        String html = renderDashboard(party(), List.of(), PL);
        String menu = html.substring(html.indexOf("aria-labelledby=\"accountMenuBtn\""), html.indexOf("</ul>", html.indexOf("aria-labelledby=\"accountMenuBtn\"")));
        assertThat(menu).contains("Język / Language", "href=\"/dj/dashboard?party=HARN1&amp;lang=en\"", ">English<", ">Polski<")
                .containsPattern("<a [^>]*href=\"/dj/dashboard\\?party=HARN1&amp;lang=pl\"[^>]*aria-current=\"true\"");
        assertThat(html).as("and the footer").contains("id=\"langSwitch\"");
    }

    /** The opening tag of the element with this id. */
    static String tagOf(String html, String id) {
        int at = html.indexOf("id=\"" + id + "\"");
        assertThat(at).as(id).isPositive();
        return html.substring(html.lastIndexOf('<', at), html.indexOf('>', at) + 1);
    }

    /** The guests' dedications (V38) on or off in the card "Impreza", saved as soon as picked (data-auto-submit), as the vibe. */
    @Test
    void theDedications_areSwitchedInThePartyCard() {
        String on = renderDashboard(party(), List.of(), PL);
        assertThat(on).contains("action=\"/dj/dashboard/dedications\"", "id=\"dedicationsSelect\"", ">Dedykacje gości<",
                "value=\"true\" selected=\"selected\">Włączone<", "value=\"false\">Wyłączone<").doesNotContain("??");
        assertThat(on.indexOf("id=\"dedicationsSelect\"")).as("in the card \"Impreza\"").isGreaterThan(on.indexOf("id=\"partyCard\""))
                .isLessThan(on.indexOf("action=\"/dj/dashboard/party-words\""));
        assertThat(on.substring(on.indexOf("id=\"dedicationsSelect\""))).startsWith("id=\"dedicationsSelect\" name=\"on\" data-auto-submit");

        PartySettingsEntity offParty = party();
        offParty.setDedicationsOn(false);
        assertThat(renderDashboard(offParty, List.of(), PL)).contains("value=\"false\" selected=\"selected\">Wyłączone<");
        assertThat(renderDashboard(party(), List.of(), Locale.ENGLISH)).contains(">Guests’ dedications<", ">On<", ">Off<");
    }

    /**
     * The DJ's library (V41, V42): each waiting song "✓ Masz", "? Podobny" or "✗ Nie masz" under its name, with what it means on
     * hover; a song the service has no mark for (no library) none. Written for the browser tests as {@code dashboard-library.html}.
     */
    @Test
    void theLibrary_marksEachSong() throws IOException {
        libraryMarks = Map.of(1L, match(com.scan2play.model.LibraryMark.HAVE, "128.00", "5A"),
                2L, match(com.scan2play.model.LibraryMark.MISSING, null, null),
                4L, match(com.scan2play.model.LibraryMark.SIMILAR, "122.50", null),
                5L, match(com.scan2play.model.LibraryMark.HAVE, null, "8B"),
                6L, match(com.scan2play.model.LibraryMark.HAVE, null, null));
        library = java.util.Optional.of(new com.scan2play.service.DjLibraryService.Info(3,
                com.scan2play.service.DjLibraryParser.Format.M3U, java.time.Instant.now(), null, true));
        try {
            String html = renderDashboard(party(), List.of(song(1, "Wilki - Baśka"), song(2, "sanah - Szampan"), song(3, "ABBA - SOS"),
                    song(4, "Dżem - Baśka"), song(5, "Akcent - Przez Twe Oczy Zielone"), song(6, "ABBA - Mamma Mia")), PL);

            assertWhatTheScriptsNeed(html);
            assertThat(rowFor(html, 1)).contains("data-library=\"have\"", "text-bg-success", ">✓ Masz<", "title=\"Ten utwór jest w Twojej bibliotece\"");
            assertThat(rowFor(html, 2)).contains("data-library=\"missing\"", ">✗ Nie masz<", "title=\"Tego utworu nie ma w Twojej bibliotece");
            assertThat(rowFor(html, 3)).doesNotContain("data-library", "s2p-library");
            assertThat(rowFor(html, 4)).contains("data-library=\"similar\"", ">? Podobny<",
                    "title=\"Masz utwór o tym tytule, ale innego wykonawcy albo zapisany inaczej — sprawdź\"");
            // the tempo and the key of the DJ's track beside its mark (V57), as the file says them: either alone, or none
            assertThat(rowFor(html, 1)).contains("class=\"small text-secondary s2p-library-tempo\"",
                    "title=\"Tempo i tonacja Twojego utworu, z Twojej biblioteki\"", ">128 BPM · 5A<");
            assertThat(rowFor(html, 4)).contains(">122.5 BPM<");
            assertThat(rowFor(html, 5)).contains("s2p-library-tempo", ">8B<").doesNotContain("BPM");
            assertThat(rowFor(html, 6)).contains("data-library=\"have\"").doesNotContain("s2p-library-tempo");
            assertThat(rowFor(html, 2)).doesNotContain("s2p-library-tempo");
            assertThat(html).as("the switch \"Ukryj „Nie masz”\" beside the search, for a party with marks: it says the mark it hides")
                    .contains("id=\"libraryOnly\"", ">Ukryj „Nie masz”<", ">Ukryj ✗<", "aria-label=\"Ukryj „Nie masz”\"", "aria-pressed=\"false\"",
                            ">+ Dodaj<", "aria-label=\"Dodaj piosenkę\"");
            write("dashboard-library.html", html);
        } finally {
            libraryMarks = Map.of();
            library = java.util.Optional.empty();
        }
    }

    private static com.scan2play.service.DjLibraryService.Match match(com.scan2play.model.LibraryMark mark, String bpm, String tonality) {
        return new com.scan2play.service.DjLibraryService.Match(mark, bpm == null ? null : new java.math.BigDecimal(bpm), tonality);
    }

    @Test
    void withoutALibrary_noSongIsMarked() {
        assertThat(renderDashboard(party(), List.of(song(1, "Wilki - Baśka")), PL)).doesNotContain("data-library", "s2p-library",
                "id=\"libraryOnly\"");
    }

    /** The row of the song {@code id} in the queue, up to the next row. */
    private static String rowFor(String html, long id) {
        int start = html.indexOf("data-song-id=\"" + id + "\"");
        int end = html.indexOf("</tr>", start);
        return html.substring(start, end);
    }
}
