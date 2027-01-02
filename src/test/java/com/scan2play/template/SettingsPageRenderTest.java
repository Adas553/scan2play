package com.scan2play.template;

import com.scan2play.controller.DjDashboardController;
import com.scan2play.controller.DjSessionHelper;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.entity.PartyStaffEntity;
import com.scan2play.model.StaffPermission;
import com.scan2play.model.StaffRole;
import com.scan2play.model.VibeType;
import com.scan2play.service.DjService;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.PartySettingsCommandService;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.PlayHistoryService;
import com.scan2play.service.PushNotificationService;
import com.scan2play.service.QrCodeService;
import com.scan2play.service.StaffInvitationService;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Renders the real page "Ustawienia imprezy" ({@code settings.html}, {@code GET /dj/settings}; the design review, 2026-10-10) — the
 * real controller with mocked services, the real message bundles — for the owner, a co-organiser and a person of the staff with no
 * settings, and leaves {@code settings.html} / {@code settings-staff.html} in {@code target/browser-harness/} for the browser tests.
 * What moved here from the panel keeps the ids its scripts and scenarios use.
 */
class SettingsPageRenderTest {

    private static final String PARTY = "HARN1";
    private static final Path OUT = Path.of("target", "browser-harness");
    private static final Locale PL = Locale.forLanguageTag("pl");
    /** Between a state's parts ("Ustawione: 3", "🚫 0 · ⭐ 1 · link"), so a phone never puts a part on a line of its own. */
    private static final String NBSP = String.valueOf((char) 0xA0);

    private static SpringTemplateEngine engine;
    /** The events' plans the page asks (V91); a test that needs a hosts' change sets its own and puts this back. */
    private static com.scan2play.service.EventPlanService eventPlans = mock(com.scan2play.service.EventPlanService.class);

    /**
     * A VAPID public key of the right shape (made here): the page offers the switch of the notifications, and the browser scenarios
     * {@code push-*} subscribe with it (65 bytes, an uncompressed point).
     */
    private static final String PUBLIC_KEY = publicKey();

    private static String publicKey() {
        try {
            java.security.KeyPairGenerator generator = java.security.KeyPairGenerator.getInstance("EC");
            generator.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
            return com.scan2play.VapidKeyGenerator.publicKeyBase64Url(
                    (java.security.interfaces.ECPublicKey) generator.generateKeyPair().getPublic());
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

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

    private static PartySettingsEntity party() {
        return PartySettingsEntity.builder().partyCode(PARTY).ownerId("owner").active(true).globalVibe(VibeType.ANY)
                .instagramUrl("https://www.instagram.com/dj.koko/").tipUrl("https://buycoffee.to/djkoko")
                .bookingEmail("rezerwacje@djkoko.pl").bookingPhone("600 100 200")
                .hostWanted("Hej sokoły").hostToken("AbC_123-xyzAbC_123-xyz")
                .hostTokenMadeAt(java.time.Instant.now()).build();
    }

    private static OAuth2AuthenticationToken user(String sub) {
        return new OAuth2AuthenticationToken(new DefaultOAuth2User(AuthorityUtils.createAuthorityList("ROLE_USER"), Map.of("sub", sub), "sub"),
                AuthorityUtils.createAuthorityList("ROLE_USER"), "google");
    }

    /** What the controller does for {@code access} with {@code limiter}, rendered like the view resolver would. */
    private static String render(PartyStaffService.Access access, GuestRequestLimiter limiter, Locale locale) {
        return render(access, limiter, locale, com.scan2play.service.Plans.off());
    }

    /** The same with the plans as {@code plans} decides them (V35). */
    private static String render(PartyStaffService.Access access, GuestRequestLimiter limiter, Locale locale,
                                 com.scan2play.service.PlanService plans) {
        return render(access, limiter, locale, plans, mock(DjService.class));
    }

    /** The same with the party's queue and library (V41) as {@code djService} has them. */
    private static String render(PartyStaffService.Access access, GuestRequestLimiter limiter, Locale locale,
                                 com.scan2play.service.PlanService plans, DjService djService) {
        return render(access, limiter, locale, plans, djService, Map.of());
    }

    /** The same after a redirect that left {@code flash} for the page (as Spring puts the flash attributes into its model). */
    private static String render(PartyStaffService.Access access, GuestRequestLimiter limiter, Locale locale,
                                 com.scan2play.service.PlanService plans, DjService djService, Map<String, Object> flash) {
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        when(sessionHelper.access(any(), any(), any())).thenReturn(access);
        PartyStaffService staff = mock(PartyStaffService.class);
        when(staff.staffOf(PARTY)).thenReturn(List.of(PartyStaffEntity.builder().id(7L).partyCode(PARTY).memberId("kasia")
                .memberName("Kasia").joinedAt(Instant.now()).build()));
        PushNotificationService push = mock(PushNotificationService.class);
        when(push.publicKey()).thenReturn(PUBLIC_KEY);
        DjDashboardController controller = new DjDashboardController(djService, mock(PartySettingsCommandService.class),
                mock(QrCodeService.class), sessionHelper, mock(PlayHistoryService.class), limiter, push, staff,
                mock(StaffInvitationService.class), plans, new com.scan2play.service.AiHealthMonitor(), com.scan2play.service.PartySchedules.of(mock(PartySettingsCommandService.class), com.scan2play.service.PartySchedules.FRIDAY_NOON), mock(com.scan2play.service.WelcomeEmailService.class), com.scan2play.service.FreeAiLimit.off(), org.mockito.Mockito.mock(com.scan2play.service.WishService.class), org.mockito.Mockito.mock(com.scan2play.service.PollService.class), eventPlans, org.mockito.Mockito.mock(com.scan2play.service.WishPickList.class));
        ReflectionTestUtils.setField(controller, "rawBaseUrl", "http://localhost:8080/");
        controller.init();

        ConcurrentModel model = new ConcurrentModel();
        model.addAllAttributes(flash);
        // the request's language, as the app's LocaleResolver sets it (the plan's words, V55, are made in the controller)
        org.springframework.context.i18n.LocaleContextHolder.setLocale(locale);
        String view;
        try {
            view = controller.settingsPage(PARTY, model, user(access.owner() ? "owner" : "kasia"), new MockHttpSession());
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();
        }
        assertThat(view).isEqualTo("settings");

        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), locale);
        context.setVariables(model.asMap());
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "harness-csrf-token"));
        String html = engine.process(view, context);
        assertThat(html).doesNotContain("??");
        DashboardPageRenderTest.assertNothingInline(html);
        return html;
    }

    /**
     * The answer to "Godziny imprezy" sent in the background (V55): the real controller, on Friday at noon, with the form's fields, and
     * the card it answers with rendered as the view resolver would — the fragment {@code settings :: partyHoursCard} alone.
     */
    @SuppressWarnings("unchecked")
    private static String renderHoursAnswer(PartySettingsEntity party, Map<String, String> fields) {
        PartySettingsCommandService commands = mock(PartySettingsCommandService.class);
        when(commands.updateSettings(any(), any())).thenAnswer(call -> {
            ((java.util.function.Consumer<PartySettingsEntity>) call.getArgument(1)).accept(party);
            return party;
        });
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        when(sessionHelper.require(any(), any(), any(), any())).thenReturn(party);
        when(sessionHelper.access(any(), any(), any())).thenReturn(new PartyStaffService.Access(party, true, StaffPermission.all()));
        com.scan2play.controller.DjPartySettingsController controller = new com.scan2play.controller.DjPartySettingsController(commands,
                mock(com.scan2play.service.PartyCodeService.class), sessionHelper,
                com.scan2play.service.Plans.off(), com.scan2play.service.PartySchedules.of(commands, com.scan2play.service.PartySchedules.FRIDAY_NOON), com.scan2play.service.NewParties.of(commands),
                com.scan2play.service.PartySchedules.messages());
        ConcurrentModel model = new ConcurrentModel();
        org.springframework.context.i18n.LocaleContextHolder.setLocale(PL);
        String view;
        try {
            view = controller.updateSchedule(PARTY, fields.get("openDate"), fields.get("openTime"), fields.get("closeDate"),
                    fields.get("closeTime"), fields.get("cancel"), "fetch", user("owner"), new MockHttpSession(), model,
                    new org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap());
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.resetLocaleContext();
        }
        assertThat(view).isEqualTo("settings :: partyHoursCard");
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariables(model.asMap());
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "harness-csrf-token"));
        String html = engine.process("settings", Set.of("partyHoursCard"), context);
        assertThat(html).doesNotContain("??");
        DashboardPageRenderTest.assertNothingInline(html);
        return html;
    }

    /**
     * "Zapisz" sent in the background: the answer is the card alone — no page, no heading —, unfolded, the plan as
     * saved; or why not with the fields as typed. {@code settings-hours-answer-saved.html} / {@code -refused.html} for the stand-in.
     */
    @Test
    void theHoursSentInTheBackground_areAnsweredWithTheCardAlone() throws IOException {
        PartySettingsEntity party = party();
        party.setActive(false);
        String saved = renderHoursAnswer(party, Map.of("openDate", "2026-10-30", "openTime", "21:00", "closeDate", "2026-10-31",
                "closeTime", "04:00"));
        assertThat(saved.trim()).startsWith("<details").endsWith("</details>").doesNotContain("<html", "djTabBar", "hostListsCard");
        assertThat(saved).doesNotContain("partyHoursError", "Zapisano");
        assertThat(saved).contains("id=\"partyHoursCard\" data-saves-in-place open=\"open\"", "id=\"partyHoursSave\"",
                ">⏰ Otworzy się dziś o 21:00<", ">⏰ Zamknie się jutro o 4:00<", "name=\"openTime\" value=\"21:00\"",
                "action=\"/dj/dashboard/schedule\"", "id=\"openHoursCancel\"");
        write("settings-hours-answer-saved.html", saved);

        String refused = renderHoursAnswer(party(), Map.of("openDate", "2026-10-30", "openTime", "11:30"));
        assertThat(refused).contains("id=\"partyHoursCard\" data-saves-in-place open=\"open\"", "id=\"partyHoursError\"",
                ">Ta pora już minęła: wybierz późniejszą.<", "name=\"openTime\" value=\"11:30\"");
        write("settings-hours-answer-refused.html", refused);
    }

    /** "✎" beside "Wydarzenia" while the hosts changed a plan nobody of the party has opened since (V91); Pro only. */
    @Test
    void theHostsChange_isMarkedBesideTheWishes() {
        com.scan2play.service.EventPlanService changed = mock(com.scan2play.service.EventPlanService.class);
        when(changed.hostChanges(org.mockito.ArgumentMatchers.eq(PARTY), any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of(
                new com.scan2play.service.EventPlanService.HostChange(7L, "Wesele Ani i Kuby", Instant.now())));
        String html;
        String free;
        try {
            eventPlans = changed;
            html = render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL);
            free = render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL, com.scan2play.service.Plans.enforced());
        } finally {
            eventPlans = mock(com.scan2play.service.EventPlanService.class);
        }
        String row = html.substring(html.indexOf("id=\"wishesRow\""), html.indexOf("id=\"pollsRow\""));
        assertThat(row).contains("id=\"wishesHostsChanged\"", "title=\"✎ zmiany od gospodarzy\"",
                "class=\"visually-hidden\">✎ zmiany od gospodarzy</span>");
        assertThat(free).as("without Pro the hosts cannot save").doesNotContain("id=\"wishesHostsChanged\"");
        assertThat(render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL)).as("no change: nothing")
                .doesNotContain("id=\"wishesHostsChanged\"");
    }

    private static PartyStaffService.Access owner() {
        return new PartyStaffService.Access(party(), true, StaffPermission.all());
    }

    private static PartyStaffService.Access staff(Set<StaffPermission> permissions) {
        return new PartyStaffService.Access(party(), false, permissions);
    }

    private static void write(String name, String html) throws IOException {
        Files.createDirectories(OUT);
        Files.write(OUT.resolve(name), html.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("the owner: the hosts' lists, the profiles and the tip link, the limits, this device — what the scripts need (written to target/browser-harness/settings.html)")
    void theOwner_hasEveryCard() throws IOException {
        String html = render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL);

        assertThat(html).as("what the scripts need: the CSRF token, the party, the page's module, the manifest (the app's install offer)")
                .contains("name=\"_csrf\" content=\"harness-csrf-token\"", "name=\"_csrf_header\" content=\"X-CSRF-TOKEN\"",
                        "id=\"partyCode\" value=\"HARN1\"", "<script type=\"module\" src=\"/js/dashboard/settings-page.js\">",
                        "<script src=\"/js/dj-nav.js\">", "rel=\"manifest\"");
        assertThat(html).contains("<title>Ustawienia imprezy - Scan2Play</title>", ">Ustawienia imprezy<");
        assertThat(html).as("the heading and the tabs of every DJ's page, the tab of the settings lit, the others of the same party")
                .contains("id=\"djTabBar\"", "id=\"end-party-form\"", "id=\"accountMenuBtn\"",
                        "href=\"/dj/dashboard?party=HARN1#top\">Panel DJ-a</a>", "href=\"/dj/settings?party=HARN1\">Ustawienia</a>",
                        "<script src=\"/webjars/bootstrap/js/bootstrap.bundle.min.js\" defer>")
                .doesNotContain("id=\"backToPanel\"");
        assertThat(html.split("<script src=\"/js/dj-nav.js\">", -1)).as("dj-nav.js once: a second copy would ask every question twice").hasSize(2);
        assertThat(html).as("every card folded to its heading and its state (the panel's rows'), the card the address names unfolded by folds.js")
                .contains("<details class=\"card bg-dark border-secondary s2p-fold\" id=\"hostListsCard\" data-saves-in-place>",
                        "<details class=\"card bg-dark border-secondary s2p-fold\" id=\"libraryCard\" data-saves-in-place>",
                        "<details class=\"card bg-dark border-secondary s2p-fold\" id=\"deviceCard\">",
                        "class=\"s2p-fold-state\">🚫" + NBSP + "0" + NBSP + "·" + NBSP + "⭐" + NBSP + "1" + NBSP + "·" + NBSP + "link<", "class=\"s2p-fold-state\">Ustawione:" + NBSP + "3<",
                        "class=\"s2p-fold-state s2p-fold-state-empty\">Nie wgrano<", "<script src=\"/js/folds.js\">")
                .doesNotContain("id=\"settingsJump\"", "s2p-fold\" id=\"hostListsCard\" open");
        assertThat(html).as("the cards in four groups, each under its heading")
                .contains("id=\"settingsGroupParty\">Impreza</h2>", "id=\"settingsGroupGuests\">Dla gości</h2>",
                        "id=\"settingsGroupDj\">Ty jako DJ</h2>", "id=\"settingsGroupAccess\">Dostęp</h2>");
        assertThat(html.indexOf("id=\"partyHoursCard\"")).as("\"Limity gości\" right under \"Godziny imprezy\"")
                .isLessThan(html.indexOf("id=\"limitsCard\"")).isLessThan(html.indexOf("id=\"hostListsCard\""));
        assertThat(html).as("\"Obsługa\", \"Życzenia\" and \"Pytanie\" rows like a folded card, with their state, leading to their pages")
                .contains("id=\"staffRow\"", "href=\"/dj/staff?party=HARN1\"", ">Obsługa<",
                        "href=\"/dj/wishes?party=HARN1\"", "id=\"wishesRow\"", "href=\"/dj/polls?party=HARN1\"", "id=\"pollsRow\"")
                .doesNotContain("id=\"wishesCard\"", "id=\"pollsCard\"");
        assertThat(html).as("the hosts' lists (V29): both in one form, the hosts' link to copy, a new one asks first")
                .contains("id=\"hostListsCard\"", "action=\"/dj/dashboard/host-lists\"", "id=\"hostBlockedInput\"", "name=\"blocked\"",
                        ">Hej sokoły</textarea>", ">Listy gospodarzy<", "jeden utwór lub wykonawca w linii.",
                        "value=\"http://localhost:8080/h/AbC_123-xyzAbC_123-xyz\" id=\"hostLinkInput\"", "data-copy-target=\"hostLinkInput\"",
                        "action=\"/dj/dashboard/host-link\"", ">Nowy link<", "data-confirm=\"Utworzyć nowy link? Stary przestanie działać.\"",
                        "id=\"hostLinkOffBtn\"", ">Wyłącz<", "Link dla gospodarzy — wypełnią listy bez konta",
                        // it works 30 days (V37)
                        "id=\"hostLinkUntil\"", ">Działa do " + com.scan2play.util.Times.day(java.time.Instant.now().plus(java.time.Duration.ofDays(30)))
                                + ".<")
                .doesNotContain("para młoda, solenizant", "Na następną imprezę");
        assertThat(html).as("the lines each hosts' list holds, counted as typed (js/song-list-count.js), and the limit")
                .contains("<script src=\"/js/song-list-count.js\">", "data-list-for=\"hostBlockedInput\"",
                        "data-list-for=\"hostWantedInput\"", "data-list-max=\"100\"");
        assertThat(html).as("the DJ's profiles (V24) and tip link (V27), each form with its note for a refused one hidden until then")
                .contains("id=\"linksCard\"", "id=\"djLinksForm\"", "action=\"/dj/dashboard/dj-links\"", "id=\"instagramInput\"",
                        "id=\"facebookInput\"", "id=\"tiktokInput\"", "value=\"https://www.instagram.com/dj.koko/\"",
                        "Goście widzą je na swojej stronie i na wydruku.", "id=\"tipLinkForm\"", "action=\"/dj/dashboard/tip-link\"",
                        "id=\"tipInput\" name=\"tip\"", "value=\"https://buycoffee.to/djkoko\"", ">Link do napiwków<",
                        "pieniądze idą w 100% prosto do Ciebie, Scan2Play nie bierze prowizji", "Nie zapisano: to nie jest link do Twojej strony", "data-form-error hidden",
                        // the contact for bookings (V67), in the same card
                        "id=\"bookingContactForm\"", "action=\"/dj/dashboard/booking-contact\"", ">Kontakt do rezerwacji<",
                        "id=\"bookingEmailInput\" name=\"bookingEmail\"", "value=\"rezerwacje@djkoko.pl\"", "id=\"bookingPhoneInput\" name=\"bookingPhone\"",
                        "value=\"600 100 200\"", "podaj kontakt firmowy", "Nie zapisano: wpisz adres e-mail", ">Profile, kontakt i napiwki<")
                .doesNotContain("Scan2Play ich nie dotyka", "(goście widzą");
        assertThat(html).as("a form refused by the server (the session ran out) says so, hidden until then (review 2026-10-14 W1)")
                .contains("data-form-refused hidden", "Nie zapisano. Sesja mogła wygasnąć albo zerwało się połączenie",
                        "data-form-refused-reload", ">Odśwież stronę<", "aria-label=\"Zamknij\"");
        assertThat(html).as("the guests' limits and the server's in one line, what they are unfolded")
                .contains("id=\"limitsCard\"", "action=\"/dj/dashboard/limits\"", "id=\"requestLimit\"", ">Prośby na gościa<",
                        ">Potem przerwa (min)<", ">Bez powtórek z ostatnich<", "id=\"serverLimitsInfo\"", ">Limity serwera:<",
                        ">na 10 min<", ">na 24 h<", "Jedna sieć to np. Wi-Fi lokalu")
                .doesNotContain("chronią przed nadużyciami", "najbardziej aktywna sieć");
        assertThat(html).as("this device: the notifications, the app, an invitation pasted (on the person's own party)")
                .contains("id=\"deviceCard\"", "id=\"pushSettings\"", "data-public-key=\"" + PUBLIC_KEY + "\"", "id=\"pushToggle\"",
                        ">Powiadomienia o prośbach<", "id=\"installApp\"", "id=\"installAppBtn\"", "id=\"joinStaffForm\"", "action=\"/dj/join\"",
                        ">Zaproszenie do obsługi? Wklej link<");
        assertThat(html).as("the DJ's library (V41): a file sent by library.js, what it does, none uploaded yet")
                .contains("id=\"libraryCard\"", ">Twoja biblioteka<", "id=\"libraryForm\"",
                        "action=\"/dj/library\"", "id=\"libraryFile\"", "accept=\".xml,.m3u,.m3u8\"", "data-sending=\"Wgrywanie…\"",
                        "data-refused=\"Nie udało się wgrać pliku.", "id=\"libraryAnswer\" role=\"status\" hidden",
                        "Plik → Eksportuj kolekcję w formacie XML", ">Nie masz jeszcze wgranej biblioteki.<")
                .doesNotContain("action=\"/dj/library/delete\"", "libraryHintsForm");
        write("settings.html", html);
    }

    /** A library uploaded: how many tracks and when, and the way to delete it (written as {@code settings-library.html}). */
    @Test
    void theOwnersLibrary_saysItsTracksAndDay_andCanBeDeleted() throws IOException {
        DjService djService = mock(DjService.class);
        Instant uploaded = Instant.now();
        when(djService.libraryOf(PARTY)).thenReturn(java.util.Optional.of(
                new com.scan2play.service.DjLibraryService.Info(1234, com.scan2play.service.DjLibraryParser.Format.REKORDBOX, uploaded, "Kluby / Piątek", true)));

        String html = render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL, com.scan2play.service.Plans.off(), djService);

        assertThat(html).contains("id=\"libraryState\"", ">Utwory w bibliotece: 1\u00A0234 · playlista „Kluby / Piątek” · wgrano " + com.scan2play.util.Times.day(uploaded) + "<",
                "id=\"libraryForm\"", "action=\"/dj/library/delete\"", "id=\"libraryDeleteForm\"",
                // "Usuń" small in the state's box (it asks first), our own file field, "Wgraj" disabled until a file is chosen
                "class=\"btn btn-sm btn-link text-danger s2p-library-delete\">Usuń<",
                "data-confirm=\"Usunąć bibliotekę? Znaczniki znikną z kolejki",
                "<label for=\"libraryFile\" class=\"s2p-file-drop\" id=\"libraryDrop\">", ">Wybierz plik<", ">XML, M3U lub M3U8 · do 64 MB<",
                "id=\"libraryUpload\" disabled", ">Jak przygotować plik?<",
                ">Przy każdej prośbie w kolejce zobaczysz, czy masz ten utwór, a z kolekcji rekordboxa także jego tempo i tonację.")
                .as("uploaded with its tempo and key (V57): nothing to ask").doesNotContain("s2p-library-old");
        // "Podpowiedzi gości" (V58): saved as picked, on by default, and it says that nothing is refused by it
        assertThat(html).contains("action=\"/dj/library/hints\"", "id=\"libraryHintsForm\"", ">Podpowiedzi gości<",
                "<option value=\"true\" selected=\"selected\">Najpierw Twoje utwory, z „✓ DJ ma”</option>",
                "<option value=\"false\">Bez zaznaczania</option>", "Prośby o inne przyjmujemy jak dotąd.");
        assertThat(html.indexOf("id=\"libraryHintsSelect\" name=\"on\" data-auto-submit")).isPositive();
        write("settings-library.html", html);
    }

    /**
     * "Podpowiedzi gości" switched off (V58): the card is answered in place (cards-in-place.js) — the page its redirect leads to, the
     * choice's part "✓ Zapisane" beside the new choice. {@code settings-library-hints-answer.html} for the stand-in.
     */
    @Test
    void theGuestsSuggestionsSwitched_sayTheyAreSaved_inTheirPart() throws IOException {
        DjService djService = mock(DjService.class);
        when(djService.libraryOf(PARTY)).thenReturn(java.util.Optional.of(new com.scan2play.service.DjLibraryService.Info(1234,
                com.scan2play.service.DjLibraryParser.Format.REKORDBOX, Instant.now(), null, true)));
        PartySettingsEntity off = party();
        off.setLibraryHints(false);

        String html = render(new PartyStaffService.Access(off, true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""), PL,
                com.scan2play.service.Plans.off(), djService, Map.of("libraryHintsSaved", true));

        assertThat(html).contains("id=\"libraryCard\" data-saves-in-place", "id=\"libraryHintsBox\"",
                "id=\"libraryHintsForm\" data-in-place=\"libraryHintsBox\"", "<option value=\"false\" selected=\"selected\">Bez zaznaczania</option>",
                "id=\"libraryHintsSaved\">✓ Zapisane<");
        assertThat(render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL, com.scan2play.service.Plans.off(), djService))
                .as("only after a save").doesNotContain("libraryHintsSaved");
        write("settings-library-hints-answer.html", html);
    }

    /**
     * A rekordbox library uploaded before V57 has its keys alone: the card asks for it again, for the tempo and the key in the queue.
     * An M3U's would gain neither: not asked.
     */
    @Test
    void anOldRekordboxLibrary_isAskedForAgain_anOldM3uNot() {
        DjService rekordbox = mock(DjService.class);
        when(rekordbox.libraryOf(PARTY)).thenReturn(java.util.Optional.of(new com.scan2play.service.DjLibraryService.Info(1234,
                com.scan2play.service.DjLibraryParser.Format.REKORDBOX, Instant.now(), null, false)));
        DjService m3u = mock(DjService.class);
        when(m3u.libraryOf(PARTY)).thenReturn(java.util.Optional.of(new com.scan2play.service.DjLibraryService.Info(12,
                com.scan2play.service.DjLibraryParser.Format.M3U, Instant.now(), null, false)));

        assertThat(render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL, com.scan2play.service.Plans.off(), rekordbox))
                .contains("class=\"small text-secondary mb-3 s2p-library-old\">Wgraj kolekcję jeszcze raz, a kolejka pokaże też tempo i tonację Twoich utworów.<");
        assertThat(render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL, com.scan2play.service.Plans.off(), m3u))
                .doesNotContain("s2p-library-old");
    }

    /**
     * "Twoje logo" (V45): without one the field to choose an image (any the browser reads, at most 2 MB), the preview hidden, "Wgraj"
     * disabled; with one the logo from our address and a small "Usuń" that asks first (written as {@code settings-logo.html}).
     */
    @Test
    void theOwnersLogo_canBeUploaded_shown_andDeleted() throws IOException {
        String none = render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL);
        assertThat(none).contains("id=\"logoCard\"", "id=\"logoForm\"", "action=\"/dj/logo\"", ">Nie masz jeszcze logo.<",
                        "accept=\"image/png,image/jpeg,image/webp\"", ">PNG, JPEG lub WebP · do 2 MB<", "data-max-bytes=\"2097152\"",
                        "data-max-side=\"512\"", "id=\"logoPreview\" hidden", "id=\"logoUpload\" disabled", "class=\"s2p-fold-state s2p-fold-state-empty\" id=\"logoState\">Nie wgrano<")
                .doesNotContain("id=\"logoDeleteForm\"", "id=\"logoCurrent\"");

        PartySettingsEntity withLogo = party().toBuilder().logoVersion("0123456789abcdef".repeat(4)).build();
        String html = render(new PartyStaffService.Access(withLogo, true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""), PL);
        assertThat(html).contains("src=\"/p/" + PARTY + "/logo.png?v=0123456789abcdef\"", "id=\"logoCurrent\"", "id=\"logoDeleteForm\"",
                "action=\"/dj/logo/delete\"", "data-confirm=\"Usunąć logo? Zniknie ze strony gości", ">Wgrane<");
        write("settings-logo.html", html);

        assertThat(render(staff(StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""), PL)).as("the organiser's alone")
                .doesNotContain("logoCard");
    }

    /** The use of each server limit is a badge the DJ notices: grey, yellow from 80 %, red at the limit. */
    @Test
    void theUseOfTheServerLimits_standsOut_andTurnsYellowThenRed() {
        GuestRequestLimiter limiter = new GuestRequestLimiter(30, 10, 300, "");
        for (int i = 0; i < 24; i++) {
            limiter.tryAcquire("203.0.113.7", PARTY);
        }
        String html = render(owner(), limiter, PL);
        assertThat(badge(html, "network")).contains("text-bg-warning").endsWith(">24/30");
        assertThat(badge(html, "party")).contains("text-bg-secondary").endsWith(">24/300");

        for (int i = 0; i < 6; i++) {
            limiter.tryAcquire("203.0.113.7", PARTY);
        }
        html = render(owner(), limiter, PL);
        assertThat(badge(html, "network")).contains("text-bg-danger").endsWith(">30/30");
    }

    /** The badge of one limit's use, from its opening tag to its text. */
    private static String badge(String html, String limit) {
        int at = html.indexOf("data-limit-use=\"" + limit + "\"");
        assertThat(at).as("the badge of " + limit).isPositive();
        int start = html.lastIndexOf("<span", at);
        return html.substring(start, html.indexOf("</span>", at));
    }

    /** A co-organiser (V32): the lists and the limits she was given, this device — never the profiles, the money or the staff. */
    @Test
    void aCoOrganiser_seesWhatSheWasGiven_notTheMoneyOrTheStaff() throws IOException {
        String html = render(staff(StaffRole.CO_ORGANISER.permissions()), new GuestRequestLimiter(30, 10, 300, ""), PL);

        assertThat(html).contains("id=\"hostListsCard\"", "id=\"limitsCard\"", "id=\"deviceCard\"", "id=\"pushToggle\"", "s2p-fold-state")
                .doesNotContain("id=\"linksCard\"", "action=\"/dj/dashboard/tip-link\"", "action=\"/dj/dashboard/dj-links\"",
                        "href=\"/dj/staff", "id=\"staffRow\"", "id=\"joinStaffForm\"", "id=\"libraryCard\"", "id=\"morningSummaryCard\"",
                        "id=\"newsEmailsCard\"");
        assertThat(html).as("this device alone in the last group: its heading says so, not \"Dostęp\"")
                .contains("id=\"settingsGroupAccess\">Urządzenie</h2>").doesNotContain(">Dostęp</h2>");
        assertThat(render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL)).contains("id=\"settingsGroupAccess\">Dostęp</h2>",
                "<h3 class=\"s2p-card-title s2p-fold-name\">Obsługa</h3>");
        write("settings-staff.html", html);
    }

    /**
     * "Zmień kod imprezy" (V49): the organiser's card, last, folded to the code; the form asks first ("Stare plakaty i karty przestaną
     * działać") and loads the page. After the change ({@code settings-code-changed.html}) the card is open with the new code and the
     * way to print it. A co-organiser never sees it. For the browser tests ({@code scenarios/party-code.js}).
     */
    @Test
    void theOrganiser_canChangeThePartyCode_aCoOrganiserCannot() throws IOException {
        String html = render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL);
        assertThat(html).contains("id=\"partyCodeCard\"", ">Kod imprezy<", "id=\"partyCodeState\"", ">" + PARTY + "<",
                "action=\"/dj/dashboard/party-code\"", "data-confirm=\"Zmienić kod imprezy? Stare plakaty i karty przestaną działać.\"",
                ">Zmień kod imprezy<").doesNotContain("id=\"partyCodeChanged\"");
        assertThat(html.indexOf("id=\"partyCodeCard\"")).as("the last card").isGreaterThan(html.indexOf("id=\"deviceCard\""));

        String changed = render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL, com.scan2play.service.Plans.off(),
                mock(DjService.class), Map.of(com.scan2play.controller.ViewAttributes.CODE_CHANGED, PARTY));
        assertThat(changed).contains("id=\"partyCodeChanged\"", "Nowy kod imprezy: " + PARTY + ".",
                "href=\"/dj/qr-print?party=" + PARTY + "\"").containsPattern("id=\"partyCodeCard\"[^>]*open");
        write("settings-code-changed.html", changed);

        assertThat(render(staff(StaffRole.CO_ORGANISER.permissions()), new GuestRequestLimiter(30, 10, 300, ""), PL))
                .doesNotContain("id=\"partyCodeCard\"", "/dj/dashboard/party-code");
    }

    /**
     * Someone of the staff with no settings ("Obsługa kolejki"): this device and, as they may open and close the party, its hours (V55)
     * — no row of jumps.
     */
    @Test
    void theStaffWithoutSettings_haveThisDeviceAlone() {
        String html = render(staff(StaffRole.QUEUE.permissions()), new GuestRequestLimiter(30, 10, 300, ""), PL);

        assertThat(html).contains("id=\"deviceCard\"", "id=\"pushToggle\"", "id=\"partyHoursCard\"")
                .doesNotContain("id=\"hostListsCard\"", "id=\"limitsCard\"", "id=\"linksCard\"", "id=\"settingsJump\"", "id=\"joinStaffForm\"");
    }

    /**
     * A group's condition repeats its cards' (a card rendered alone by its controller has no group around it): a person of the staff
     * with one permission sees that permission's card in its group — never hidden with the group, never a heading over nothing.
     * The organiser sees all four groups; the plans enforced change none of it (the staff never see an offer).
     */
    @Test
    void eachPermissionAlone_showsItsCard_inAGroupThatIsNeverEmpty() {
        Map<StaffPermission, List<String>> cards = Map.of(StaffPermission.OPEN_CLOSE, List.of("partyHoursCard"),
                StaffPermission.LIMITS, List.of("limitsCard"), StaffPermission.HOST_LISTS, List.of("hostListsCard"),
                StaffPermission.KIOSK, List.of("kioskCard"), StaffPermission.VIBE, List.of("guestThemeCard"),
                StaffPermission.WISHES, List.of("wishesRow"), StaffPermission.POLLS, List.of("pollsRow"));
        for (StaffPermission permission : StaffPermission.values()) {
            List<String> expected = new java.util.ArrayList<>(cards.getOrDefault(permission, List.of()));
            expected.add("deviceCard");
            Map<String, List<String>> groups = groupsOf(render(staff(Set.of(permission)), new GuestRequestLimiter(30, 10, 300, ""), PL));
            assertThat(groups.values().stream().flatMap(List::stream).toList()).as(permission + " alone").isEqualTo(expected);
            assertThat(groups).as(permission + " alone: no heading over nothing").allSatisfy((group, ids) -> assertThat(ids).isNotEmpty());
        }
        assertThat(groupsOf(render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL))).as("the organiser").containsExactly(
                Map.entry("settingsGroupParty", List.of("partyHoursCard", "limitsCard", "hostListsCard", "kioskCard")),
                Map.entry("settingsGroupGuests", List.of("guestThemeCard", "wishesRow", "pollsRow")),
                Map.entry("settingsGroupDj", List.of("linksCard", "logoCard", "libraryCard", "morningSummaryCard", "newsEmailsCard")),
                Map.entry("settingsGroupAccess", List.of("staffRow", "deviceCard", "partyCodeCard")));
        assertThat(groupsOf(render(staff(StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""), PL,
                com.scan2play.service.Plans.enforced())).keySet()).as("every permission, no Pro: the free cards alone, each in its group")
                .containsExactly("settingsGroupParty", "settingsGroupGuests", "settingsGroupAccess");
    }

    /** The page's groups in order, each with the ids of its cards and rows. */
    private static Map<String, List<String>> groupsOf(String html) {
        Map<String, List<String>> groups = new java.util.LinkedHashMap<>();
        java.util.regex.Matcher section = java.util.regex.Pattern.compile("<section [^>]*aria-labelledby=\"(\\w+)\"[^>]*>(.*?)</section>",
                java.util.regex.Pattern.DOTALL).matcher(html);
        while (section.find()) {
            List<String> ids = new java.util.ArrayList<>();
            java.util.regex.Matcher card = java.util.regex.Pattern.compile("<(?:details|a) [^>]*class=\"card [^\"]*\\bs2p-fold(?:-link)?\\b[^>]*>")
                    .matcher(section.group(2));
            while (card.find()) {
                java.util.regex.Matcher id = java.util.regex.Pattern.compile("\\bid=\"(\\w+)\"").matcher(card.group());
                ids.add(id.find() ? id.group(1) : "?");
            }
            groups.put(section.group(1), ids);
        }
        return groups;
    }

    /**
     * "Motyw dla gości" (V59): the first card of the group "Dla gości", for whoever may change the vibe (VIBE) — the organiser, a co-organiser —, folded to
     * the theme's name; unfolded, a radio per theme on a thumbnail drawn by the theme's own tokens (the page loads guest-themes.css),
     * the party's checked; "Zapisz" only without the script; "Podejrzyj stronę gościa" opens the party page in a new tab. The staff
     * without VIBE never see it. {@code settings.html} carries it for the browser tests; {@code settings-guest-theme.html} a party with
     * the scary theme.
     */
    @Test
    void theGuestsTheme_hasACard_forWhoeverMayChangeTheVibe() throws IOException {
        PartySettingsEntity scary = party();
        scary.setGuestTheme(com.scan2play.model.GuestTheme.SCARY);
        String html = render(new PartyStaffService.Access(scary, true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""), PL);
        assertThat(html).contains("<link href=\"/css/guest-themes.css\" rel=\"stylesheet\">");
        String card = html.substring(html.indexOf("id=\"guestThemeCard\""), html.indexOf("id=\"wishesRow\""));
        assertThat(html.indexOf("id=\"guestThemeCard\"")).as("the first of the group \"Dla gości\"").isGreaterThan(html.indexOf("id=\"settingsGroupGuests\"")).isLessThan(html.indexOf("id=\"wishesRow\""));
        assertThat(card).contains("data-saves-in-place", ">Motyw dla gości<", "id=\"guestThemeState\">Straszny<",
                ">Goście widzą go na stronie prośby, wyniku, w kiosku i na ekranie TV.<", "action=\"/dj/dashboard/guest-theme\"",
                "data-in-place", "<noscript><button type=\"submit\"", "href=\"/p/" + PARTY + "\"", "target=\"_blank\" rel=\"noopener\"",
                ">Podejrzyj stronę gościa<", ">Klasyczny<", ">Świąteczny<", ">Straszny<", ">Konfetti<", ">Weselny<")
                .doesNotContain("id=\"guestThemeSaved\"", "PRO");
        assertThat(card.split("type=\"radio\"", -1)).as("one radio per theme").hasSize(com.scan2play.model.GuestTheme.values().length + 1);
        for (com.scan2play.model.GuestTheme theme : com.scan2play.model.GuestTheme.values()) {
            assertThat(card).contains("data-guest-theme=\"" + theme.name() + "\"");
        }
        assertThat(card).containsPattern("id=\"guestTheme-scary\" value=\"SCARY\"[^>]*checked=\"checked\"");
        assertThat(card.split("checked=\"checked\"", -1)).as("one picked").hasSize(2);
        write("settings-guest-theme.html", html);

        assertThat(render(staff(StaffRole.CO_ORGANISER.permissions()), new GuestRequestLimiter(30, 10, 300, ""), PL))
                .contains("id=\"guestThemeCard\"");
        assertThat(render(staff(StaffRole.QUEUE.permissions()), new GuestRequestLimiter(30, 10, 300, ""), PL))
                .doesNotContain("id=\"guestThemeCard\"");
    }

    /**
     * A theme picked (V59): the server answers with the card alone, unfolded, the new theme picked and "✓ Zapisane" — as the hours'
     * card. {@code settings-guest-theme-answer.html} for the stand-in.
     */
    @Test
    @SuppressWarnings("unchecked")
    void aThemePicked_isAnsweredWithTheCardAlone() throws IOException {
        PartySettingsEntity party = party();
        PartySettingsCommandService commands = mock(PartySettingsCommandService.class);
        when(commands.updateSettings(any(), any())).thenAnswer(call -> {
            ((java.util.function.Consumer<PartySettingsEntity>) call.getArgument(1)).accept(party);
            return party;
        });
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        when(sessionHelper.require(any(), any(), any(), any())).thenReturn(party);
        when(sessionHelper.access(any(), any(), any())).thenReturn(new PartyStaffService.Access(party, true, StaffPermission.all()));
        com.scan2play.controller.DjPartySettingsController controller = new com.scan2play.controller.DjPartySettingsController(commands,
                mock(com.scan2play.service.PartyCodeService.class), sessionHelper,
                com.scan2play.service.Plans.off(), com.scan2play.service.PartySchedules.of(commands, com.scan2play.service.PartySchedules.FRIDAY_NOON), com.scan2play.service.NewParties.of(commands),
                com.scan2play.service.PartySchedules.messages());
        ConcurrentModel model = new ConcurrentModel();
        String view = controller.updateGuestTheme(PARTY, "WEDDING", "fetch", user("owner"), new MockHttpSession(), model);
        assertThat(view).isEqualTo("settings :: guestThemeCard");
        assertThat(party.getGuestTheme()).isEqualTo(com.scan2play.model.GuestTheme.WEDDING);
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariables(model.asMap());
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "harness-csrf-token"));
        String html = engine.process("settings", Set.of("guestThemeCard"), context);
        assertThat(html).doesNotContain("??");
        DashboardPageRenderTest.assertNothingInline(html);
        assertThat(html.trim()).startsWith("<details").endsWith("</details>").doesNotContain("<html", "partyHoursCard");
        assertThat(html).contains("id=\"guestThemeCard\" data-saves-in-place open=\"open\"", "id=\"guestThemeState\">Weselny<",
                "id=\"guestThemeSaved\">✓ Zapisane<").containsPattern("id=\"guestTheme-wedding\" value=\"WEDDING\"[^>]*checked=\"checked\"");
        write("settings-guest-theme-answer.html", html);
    }

    /**
     * "Poranne podsumowanie" (V64): the organiser's card, folded to its state, a switch that sends at once (data-auto-submit, the card
     * answered in place) — on for a new account.
     */
    @Test
    void theMorningSummary_hasASwitch_forTheOrganiser() throws IOException {
        String html = render(new PartyStaffService.Access(party(), true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""), PL);

        String card = html.substring(html.indexOf("id=\"morningSummaryCard\""), html.indexOf("</details>", html.indexOf("id=\"morningSummaryCard\"")));
        assertThat(card).contains("data-saves-in-place", ">Poranne podsumowanie<", "id=\"morningSummaryState\">Włączone<",
                "action=\"/dj/dashboard/morning-summary\"", "data-in-place", "name=\"partyCode\" value=\"" + PARTY + "\"",
                "Rano po wieczorze z co najmniej 5 prośbami gości").containsPattern(
                "id=\"morningSummaryToggle\" name=\"on\" value=\"true\"\\s+data-auto-submit checked=\"checked\">");
    }

    /**
     * "Nowości mailem" (V80): the organiser's card, folded to its state, a switch that sends at once — off for every account until the
     * organiser switches it on (the consent the privacy policy asks for).
     */
    @Test
    void theNewsEmails_haveASwitch_offByDefault() throws IOException {
        String html = render(new PartyStaffService.Access(party(), true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""), PL);

        String card = html.substring(html.indexOf("id=\"newsEmailsCard\""), html.indexOf("</details>", html.indexOf("id=\"newsEmailsCard\"")));
        assertThat(card).contains("data-saves-in-place", ">Nowości mailem<", "s2p-fold-state-empty", ">Wyłączone<",
                "action=\"/dj/dashboard/news-emails\"", "data-in-place", "name=\"partyCode\" value=\"" + PARTY + "\"",
                "tylko o nowych funkcjach, bez reklam", "href=\"/privacy#dataUse\"", ">Zasady: Polityka prywatności, pkt 3<").containsPattern(
                "id=\"newsEmailsToggle\" name=\"on\" value=\"true\"\\s+data-auto-submit>").doesNotContain("checked");
    }

    /** The news switch flipped (V80): the consent kept by its own statement, the card alone answered, "✓ Zapisane" in it. */
    @Test
    void theNewsEmailsSwitched_areKept_andAnsweredWithTheCardAlone() throws IOException {
        PartySettingsEntity party = party();
        PartySettingsCommandService commands = mock(PartySettingsCommandService.class);
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        when(sessionHelper.requireOwner(any(), any(), any())).thenReturn(party);
        com.scan2play.controller.DjPartySettingsController controller = new com.scan2play.controller.DjPartySettingsController(commands,
                mock(com.scan2play.service.PartyCodeService.class), sessionHelper,
                com.scan2play.service.Plans.off(), com.scan2play.service.PartySchedules.of(commands, com.scan2play.service.PartySchedules.FRIDAY_NOON), com.scan2play.service.NewParties.of(commands),
                com.scan2play.service.PartySchedules.messages());
        ConcurrentModel model = new ConcurrentModel();
        String view = controller.updateNewsEmails(PARTY, true, "fetch", user("owner"), new MockHttpSession(), model);
        assertThat(view).isEqualTo("settings :: newsEmailsCard");
        org.mockito.Mockito.verify(commands).setNewsEmails(PARTY, true);
        assertThat(controller.updateNewsEmails(PARTY, false, null, user("owner"), new MockHttpSession(), new ConcurrentModel()))
                .as("without the script: the page again, at the card").isEqualTo("redirect:/dj/settings?party=" + PARTY + "#newsEmailsCard");
        org.mockito.Mockito.verify(commands).setNewsEmails(PARTY, false);
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariables(model.asMap());
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "harness-csrf-token"));
        String html = engine.process("settings", Set.of("newsEmailsCard"), context);
        assertThat(html).doesNotContain("??");
        DashboardPageRenderTest.assertNothingInline(html);
        assertThat(html.trim()).startsWith("<details").endsWith("</details>").doesNotContain("<html", "morningSummaryCard");
        assertThat(html).contains("id=\"newsEmailsCard\" data-saves-in-place open=\"open\"", "id=\"newsEmailsState\">Włączone<",
                "id=\"newsEmailsSaved\">✓ Zapisane<", "checked=\"checked\"");
        write("settings-news-answer.html", html);
    }

    /**
     * The switch flipped (V64): the server answers with the card alone, unfolded, the new state and "✓ Zapisane" — as the theme's card.
     * {@code settings-morning-answer.html} for the stand-in.
     */
    @Test
    @SuppressWarnings("unchecked")
    void theMorningSummarySwitched_isAnsweredWithTheCardAlone() throws IOException {
        PartySettingsEntity party = party();
        PartySettingsCommandService commands = mock(PartySettingsCommandService.class);
        when(commands.updateSettings(any(), any())).thenAnswer(call -> {
            ((java.util.function.Consumer<PartySettingsEntity>) call.getArgument(1)).accept(party);
            return party;
        });
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        when(sessionHelper.requireOwner(any(), any(), any())).thenReturn(party);
        com.scan2play.controller.DjPartySettingsController controller = new com.scan2play.controller.DjPartySettingsController(commands,
                mock(com.scan2play.service.PartyCodeService.class), sessionHelper,
                com.scan2play.service.Plans.off(), com.scan2play.service.PartySchedules.of(commands, com.scan2play.service.PartySchedules.FRIDAY_NOON), com.scan2play.service.NewParties.of(commands),
                com.scan2play.service.PartySchedules.messages());
        ConcurrentModel model = new ConcurrentModel();
        String view = controller.updateMorningSummary(PARTY, false, "fetch", user("owner"), new MockHttpSession(), model);
        assertThat(view).isEqualTo("settings :: morningSummaryCard");
        assertThat(party.isMorningSummary()).isFalse();
        assertThat(controller.updateMorningSummary(PARTY, true, null, user("owner"), new MockHttpSession(), new ConcurrentModel()))
                .as("without the script: the page again, at the card").isEqualTo("redirect:/dj/settings?party=" + PARTY + "#morningSummaryCard");
        party.setMorningSummary(false);
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariables(model.asMap());
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "harness-csrf-token"));
        String html = engine.process("settings", Set.of("morningSummaryCard"), context);
        assertThat(html).doesNotContain("??");
        DashboardPageRenderTest.assertNothingInline(html);
        assertThat(html.trim()).startsWith("<details").endsWith("</details>").doesNotContain("<html", "guestThemeCard");
        assertThat(html).contains("id=\"morningSummaryCard\" data-saves-in-place open=\"open\"", "id=\"morningSummaryState\">Wyłączone<",
                "id=\"morningSummarySaved\">✓ Zapisane<").doesNotContain("checked");
        write("settings-morning-answer.html", html);
    }

    /** A closed party that opens today at 20:00 and closes tomorrow at 3:00 (V55), seen on Friday at noon. */
    private static PartySettingsEntity planned() {
        PartySettingsEntity party = party();
        party.setActive(false);
        party.setNextOpenAt(DashboardPageRenderTest.OPEN_FRIDAY_20);
        party.setNextCloseAt(DashboardPageRenderTest.CLOSE_SATURDAY_3);
        return party;
    }

    /**
     * "Godziny imprezy" (V55): the first card, folded to the next moment; unfolded, the planned moments with "✕" (a form of its own,
     * so Enter in a field saves), the day and the time of each in Polish time, the quick choices, one "Zapisz" — a page load, back
     * here. Written as {@code settings-hours.html} for {@code scenarios/schedule.js}; nothing planned, it says "Nie ustawiono".
     */
    @Test
    void thePartysHours_areTheFirstCard() throws IOException {
        String html = render(new PartyStaffService.Access(planned(), true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""), PL);

        String card = html.substring(html.indexOf("id=\"partyHoursCard\""), html.indexOf("id=\"hostListsCard\""));
        assertThat(html.indexOf("id=\"partyHoursCard\"")).as("the first card").isLessThan(html.indexOf("id=\"hostListsCard\""));
        assertThat(card).contains("id=\"partyHoursState\">Otworzy się dziś o 20:00<", ">Godziny imprezy<",
                ">Teraz impreza jest zamknięta.<", "action=\"/dj/dashboard/schedule\"", "data-today=\"2026-10-30\"",
                "data-tomorrow=\"2026-10-31\"",
                "name=\"openDate\" value=\"2026-10-30\" min=\"2026-10-30\"", "name=\"openTime\" value=\"20:00\"",
                "name=\"closeDate\" value=\"2026-10-31\"", "name=\"closeTime\" value=\"03:00\"",
                ">⏰ Otworzy się dziś o 20:00<", ">⏰ Zamknie się jutro o 3:00<", "form=\"openHoursCancel\"",
                "id=\"openHoursCancel\"", "name=\"cancel\" value=\"close\"",
                "data-day=\"today\" data-time=\"20:00\" data-hours-fill=\"open\">dziś 20:00<",
                "data-day=\"tomorrow\" data-time=\"03:00\" data-hours-fill=\"close\">jutro 3:00<")
                .doesNotContain(" open=\"open\"", "id=\"partyHoursError\"");
        assertThat(card).contains("id=\"partyHoursNow\"", "data-open=\"Teraz impreza jest otwarta.\"",
                "data-closed=\"Teraz impreza jest zamknięta.\"");
        assertThat(card.indexOf("id=\"openHours\"")).as("\"Otwórz o\" on top").isLessThan(card.indexOf("id=\"closeHours\""));
        PartySettingsEntity closesFirst = planned();
        closesFirst.setActive(true);
        closesFirst.setNextOpenAt(java.time.Instant.parse("2026-10-31T19:00:00Z"));
        String open = render(new PartyStaffService.Access(closesFirst, true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""), PL);
        assertThat(open.indexOf("id=\"openHours\"")).as("\"Otwórz o\" on top, also when the close comes first")
                .isLessThan(open.indexOf("id=\"closeHours\""));
        assertThat(open).as("the folded line: the next moment").contains("id=\"partyHoursState\">Zamknie się jutro o 3:00<");
        assertThat(card.indexOf("id=\"partyHoursSave\"")).as("the save before the cancels: Enter saves")
                .isLessThan(card.indexOf("id=\"openHoursCancel\""));
        write("settings-hours.html", html);

        assertThat(render(owner(), new GuestRequestLimiter(30, 10, 300, ""), Locale.ENGLISH))
                .contains(">Party hours<", "id=\"partyHoursState\">Not set<", ">The party is open now.<", ">tomorrow 3:00<");
        assertThat(render(staff(Set.of(StaffPermission.QUEUE)), new GuestRequestLimiter(30, 10, 300, ""), PL))
                .as("without OPEN_CLOSE: no card").doesNotContain("id=\"partyHoursCard\"");
    }

    /** A plan refused (V55): the card open, why, and the fields as typed — not as saved. {@code settings-hours-error.html}. */
    @Test
    void aPlanRefused_saysWhy_withTheFieldsAsTyped() throws IOException {
        String html = render(new PartyStaffService.Access(planned(), true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""),
                PL, com.scan2play.service.Plans.off(), mock(DjService.class),
                Map.of("scheduleError", "schedule.error.past", "scheduleTyped", new String[]{"2026-10-29", "20:00", "", ""}));

        assertThat(html).contains("id=\"partyHoursCard\" data-saves-in-place open=\"open\"", ">Ta pora już minęła: wybierz późniejszą.<",
                "name=\"openDate\" value=\"2026-10-29\"", "name=\"closeDate\" value=\"\"",
                "class=\"small text-danger mt-1\" role=\"alert\" id=\"partyHoursError\"");
        assertThat(html.indexOf("id=\"partyHoursError\"")).as("why: under \"Zapisz\", as every card")
                .isGreaterThan(html.indexOf("id=\"partyHoursSave\""));
        write("settings-hours-error.html", html);

        assertThat(render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL, com.scan2play.service.Plans.off(), mock(DjService.class),
                Map.of("scheduleSaved", true))).as("saved: the card open, no sentence — \"✓\" on the button, as every card")
                .contains("id=\"partyHoursCard\" data-saves-in-place open=\"open\"").doesNotContain("id=\"partyHoursError\"", "Zapisano");
    }

    /**
     * The venue's kiosk (V56): a card folded to "Włączony" / "Wyłączony"; with a link — to copy, to open on the tablet, made again
     * (asking first) or taken away, page loads; without — "Utwórz link kiosku". Whoever has KIOSK; not the queue's staff.
     * {@code settings-kiosk.html} for the browser tests.
     */
    @Test
    void theKiosk_hasACard_withItsLink() throws IOException {
        PartySettingsEntity withKiosk = party();
        withKiosk.setKioskToken("Kiosk_123-xyzKiosk_123-x");
        String html = render(new PartyStaffService.Access(withKiosk, true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""), PL);
        String card = html.substring(html.indexOf("id=\"kioskCard\""), html.indexOf("id=\"linksCard\""));
        assertThat(card).contains(">Kiosk dla gości<", "class=\"s2p-fold-state\" id=\"kioskState\">Włączony<",
                "value=\"http://localhost:8080/k/Kiosk_123-xyzKiosk_123-x\" id=\"kioskLinkInput\"", "data-copy-target=\"kioskLinkInput\"",
                "id=\"kioskOpen\"", "href=\"http://localhost:8080/k/Kiosk_123-xyzKiosk_123-x\" target=\"_blank\"",
                "action=\"/dj/dashboard/kiosk-link\"", "data-confirm=\"Utworzyć nowy link? Tablet ze starym linkiem przestanie działać.\"",
                ">Nowy link<", "id=\"kioskLinkOffBtn\"", "Dostęp nadzorowany");
        write("settings-kiosk.html", html);

        assertThat(render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL)).contains("class=\"s2p-fold-state s2p-fold-state-empty\" id=\"kioskState\">Wyłączony<", ">Utwórz link kiosku<")
                .doesNotContain("id=\"kioskLinkInput\"", "id=\"kioskLinkOffBtn\"");
        assertThat(render(staff(StaffRole.QUEUE.permissions()), new GuestRequestLimiter(30, 10, 300, ""), PL))
                .as("the queue's staff: not theirs").doesNotContain("id=\"kioskCard\"");
        assertThat(render(staff(StaffRole.CO_ORGANISER.permissions()), new GuestRequestLimiter(30, 10, 300, ""), PL))
                .as("a co-organiser: theirs").contains("id=\"kioskCard\"");
    }

    /**
     * "Nowy link" of the kiosk sent in the background: the answer is the card alone, unfolded, with the new link — rendered through the
     * real controller as the view resolver would. {@code settings-kiosk-answer.html} for the stand-in.
     */
    @Test
    @SuppressWarnings("unchecked")
    void theKiosksLinkSentInTheBackground_isAnsweredWithTheCardAlone() throws IOException {
        PartySettingsEntity row = party();
        PartySettingsCommandService commands = mock(PartySettingsCommandService.class);
        when(commands.updateSettings(any(), any())).thenAnswer(call -> {
            ((java.util.function.Consumer<PartySettingsEntity>) call.getArgument(1)).accept(row);
            return row;
        });
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        when(sessionHelper.require(any(), any(), any(), any())).thenReturn(row);
        when(sessionHelper.access(any(), any(), any())).thenReturn(new PartyStaffService.Access(row, true, StaffPermission.all()));
        com.scan2play.controller.DjPartySettingsController controller = new com.scan2play.controller.DjPartySettingsController(commands,
                mock(com.scan2play.service.PartyCodeService.class), sessionHelper,
                com.scan2play.service.Plans.off(), com.scan2play.service.PartySchedules.texts(), com.scan2play.service.NewParties.of(commands),
                com.scan2play.service.PartySchedules.messages());
        ReflectionTestUtils.setField(controller, "rawBaseUrl", "http://localhost:8080/");
        ConcurrentModel model = new ConcurrentModel();
        assertThat(controller.updateKioskLink(PARTY, "new", "fetch", user("owner"), new MockHttpSession(), model))
                .isEqualTo("settings :: kioskCard");

        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariables(model.asMap());
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "harness-csrf-token"));
        String html = engine.process("settings", Set.of("kioskCard"), context);
        assertThat(html.trim()).startsWith("<details").endsWith("</details>");
        assertThat(html).contains("id=\"kioskCard\" data-saves-in-place open=\"open\"", "class=\"s2p-fold-state\" id=\"kioskState\">Włączony<",
                "value=\"http://localhost:8080/k/" + row.getKioskToken() + "\"", "id=\"kioskLinkNewBtn\"", ">Nowy link<")
                .doesNotContain("??");
        write("settings-kiosk-answer.html", html);

        // "Wyłącz" then: the card without a link — for the stand-in, the answer after which the focus must stay in the card
        ConcurrentModel off = new ConcurrentModel();
        controller.updateKioskLink(PARTY, "off", "fetch", user("owner"), new MockHttpSession(), off);
        WebContext offContext = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        offContext.setVariables(off.asMap());
        offContext.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "harness-csrf-token"));
        String offHtml = engine.process("settings", Set.of("kioskCard"), offContext);
        assertThat(offHtml).contains("class=\"s2p-fold-state s2p-fold-state-empty\" id=\"kioskState\">Wyłączony<", "id=\"kioskLinkNewBtn\"").doesNotContain("id=\"kioskLinkOffBtn\"");
        write("settings-kiosk-answer-off.html", offHtml);
    }

    /**
     * The hosts' link made again (V29): the page "Ustawienia imprezy" the server redirects to, with the new link — what
     * cards-in-place.js takes the link's box from. {@code settings-host-link-answer.html} for the stand-in.
     */
    @Test
    void theHostsLinkMadeAgain_isOnThePageTheServerAnswersWith() throws IOException {
        PartySettingsEntity renewed = party();
        renewed.setHostToken("New_456-abcNew_456-abc");
        String html = render(new PartyStaffService.Access(renewed, true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""), PL);
        assertThat(html).contains("id=\"hostListsCard\" data-saves-in-place", "id=\"hostLinkBox\"",
                "value=\"http://localhost:8080/h/New_456-abcNew_456-abc\"", "data-in-place=\"hostLinkBox\"");
        write("settings-host-link-answer.html", html);
    }

    @Test
    void inEnglish() {
        String html = render(owner(), new GuestRequestLimiter(30, 10, 300, ""), Locale.ENGLISH);
        assertThat(html).contains("<html lang=\"en\">", ">Party settings<", ">Request notifications<", ">Requests per guest<",
                ">per 10 min<", ">per 24 h<", "One network is e.g. the venue’s Wi-Fi");
    }

    // ---------------------------------------------------------------- the plans (V35)

    @Test
    void withThePlansNotEnforced_nothingSaysPro() {
        assertThat(render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL))
                .doesNotContain("s2p-pro", "data-pro-offer", "W planie Pro", "Zobacz, co daje Pro");
    }

    /**
     * An organiser without Pro, the plans enforced (variant B): each card of a Pro feature keeps its title with "PRO" and says, in
     * place of its form, that what was saved waits (the lists, the profiles) or what holds (the limits: 2 / 3 / 15), with the way to
     * /pro; no form of it is on the page. {@code settings-free.html} for the browser tests.
     */
    @Test
    void aFreeOrganiser_seesEachProCard_withWhatWaits_andNoForm() throws IOException {
        PartySettingsEntity saved = party();
        saved.setRequestLimit(5);
        String html = render(new PartyStaffService.Access(saved, true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""),
                PL, com.scan2play.service.Plans.enforced());

        String hosts = html.substring(html.indexOf("id=\"hostListsCard\""), html.indexOf("</summary>", html.indexOf("id=\"hostListsCard\"")));
        assertThat(hosts).as("a folded card of a Pro feature: \"PRO\" by its heading, said once — no state beside it")
                .contains("class=\"s2p-pro\">PRO<").doesNotContain("s2p-fold-state");
        assertThat(html).as("the hosts' lists: kept (⭐ 1), not editable here, the link not shown")
                .contains("id=\"hostListsCard\"", "Twoje listy są zachowane: 🚫 0 · ⭐ 1. Wrócą, gdy włączysz Pro",
                        "href=\"/pro\"", ">Zobacz, co daje Pro<")
                .doesNotContain("id=\"hostListsForm\"", "action=\"/dj/dashboard/host-lists\"", "id=\"hostLinkInput\"",
                        "action=\"/dj/dashboard/host-link\"", ">Hej sokoły</textarea>");
        assertThat(html).as("the profiles and the tip link: kept, not editable")
                .contains("id=\"linksCard\"", "Twoje profile, kontakt do rezerwacji i link do napiwków są zachowane. Wrócą, gdy włączysz Pro.")
                .doesNotContain("id=\"djLinksForm\"", "id=\"tipLinkForm\"", "dj.koko", "buycoffee.to/djkoko", "id=\"bookingContactForm\"",
                        "rezerwacje@djkoko.pl");
        assertThat(html).as("the limits: what holds without Pro, the server's use still there")
                .contains("id=\"limitsCard\"", "Każda impreza bez Pro: 2 prośby na gościa, potem 3 min przerwy, bez powtórek z ostatnich 15.",
                        "id=\"serverLimitsInfo\"")
                .doesNotContain("action=\"/dj/dashboard/limits\"", "id=\"requestLimit\"");
        assertThat(html).as("the library: what it would do, no form")
                .contains("id=\"libraryCard\"", "Wgraj swoją bibliotekę, a przy każdej prośbie zobaczysz, czy masz ten utwór.")
                .doesNotContain("id=\"libraryForm\"", "action=\"/dj/library\"");
        assertThat(html).as("the kiosk (V56): the offer, no link to make").contains("id=\"kioskCard\"",
                "Kiosk dla gości bez telefonu — w planie Pro.").doesNotContain("action=\"/dj/dashboard/kiosk-link\"");
        saved.setKioskToken("Kiosk_123-xyzKiosk_123-x");
        String kept = render(new PartyStaffService.Access(saved, true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""),
                PL, com.scan2play.service.Plans.enforced());
        String kiosk = kept.substring(kept.indexOf("id=\"kioskCard\""), kept.indexOf("id=\"linksCard\""));
        assertThat(kiosk).as("a link made with Pro: it opens nothing now, and can be taken away").contains("Kiosk dla gości bez telefonu",
                "id=\"kioskLinkOffBtn\"", "name=\"link\" value=\"off\"").doesNotContain("id=\"kioskLinkNewBtn\"", "id=\"kioskLinkInput\"");
        assertThat(kiosk).as("the button says what it takes away, and why it is there").contains(">Usuń stary link kiosku<",
                "id=\"kioskOldHelp\"", "Link kiosku utworzony w planie Pro bez niego nic nie otwiera.");
        String morning = html.substring(html.indexOf("id=\"morningSummaryCard\""), html.indexOf("</details>", html.indexOf("id=\"morningSummaryCard\"")));
        assertThat(morning).as("the morning summary (V64): the offer, no switch").contains("class=\"s2p-pro\">PRO<",
                "Podsumowanie wieczoru mailem następnego ranka — w planie Pro.").doesNotContain("s2p-fold-state", "morningSummaryToggle");
        assertThat(html).contains("id=\"deviceCard\"", "id=\"pushToggle\"");
        write("settings-free.html", html);
    }

    /** A new organiser without Pro and nothing saved: "Dostępne w planie Pro." and what the card would do. */
    @Test
    void aFreeOrganiserWithNothingSaved_isToldWhatTheCardsDo() {
        PartySettingsEntity fresh = PartySettingsEntity.builder().partyCode(PARTY).ownerId("owner").active(true).globalVibe(VibeType.ANY).build();
        String html = render(new PartyStaffService.Access(fresh, true, StaffPermission.all()), new GuestRequestLimiter(30, 10, 300, ""),
                PL, com.scan2play.service.Plans.enforced());
        assertThat(html).contains(">Dostępne w planie Pro.<", "Przyciski Twoich profili, Twój e-mail i telefon do rezerwacji i „Napiwek dla DJ-a” u gości i na wydruku — w planie Pro.")
                .doesNotContain("zachowane");
    }

    /** A co-organiser of a party without Pro: no card of a Pro feature at all (hidden: not hers to buy). */
    @Test
    void aCoOrganiserOfAFreeParty_seesNoProCard() {
        String html = render(staff(StaffRole.CO_ORGANISER.permissions()), new GuestRequestLimiter(30, 10, 300, ""), PL,
                com.scan2play.service.Plans.enforced());
        assertThat(html).contains("id=\"deviceCard\"")
                .doesNotContain("id=\"hostListsCard\"", "id=\"limitsCard\"", "s2p-pro", "id=\"staffRow\"");
    }

    /** A library uploaded under Pro, the plan gone: it waits, unmarked — and it can still be deleted (the organiser's own data). */
    @Test
    void aFreeOrganisersLibrary_waits_andCanBeDeleted() {
        DjService djService = mock(DjService.class);
        when(djService.libraryOf(PARTY)).thenReturn(java.util.Optional.of(
                new com.scan2play.service.DjLibraryService.Info(10, com.scan2play.service.DjLibraryParser.Format.M3U, Instant.now(), null, true)));

        String html = render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL, com.scan2play.service.Plans.enforced(), djService);

        assertThat(html).contains("Twoja biblioteka jest zapisana — znaczniki w kolejce wrócą z planem Pro.", "action=\"/dj/library/delete\"")
                .doesNotContain("id=\"libraryForm\"");
    }

    // ---------------------------------------------------------------- "Twoje konto" (AccountAdvice, AccountController)

    private static final com.scan2play.controller.AccountAdvice.Account PASSWORD_ACCOUNT =
            new com.scan2play.controller.AccountAdvice.Account("ola.kowalska-dj-na-wesela@example.com", "DJ Ola", true);
    private static final com.scan2play.controller.AccountAdvice.Account GOOGLE_ACCOUNT =
            new com.scan2play.controller.AccountAdvice.Account("ola@gmail.com", "Ola", false);

    private static String renderAccount(PartyStaffService.Access access, Map<String, Object> flash, Locale locale) {
        Map<String, Object> model = new java.util.HashMap<>(flash);
        model.putIfAbsent(com.scan2play.controller.AccountAdvice.ACCOUNT, PASSWORD_ACCOUNT);
        return render(access, new GuestRequestLimiter(30, 10, 300, ""), locale, com.scan2play.service.Plans.off(), mock(DjService.class), model);
    }

    /**
     * Everyone's own login, last, in a group of its own — the organiser's and the staff's alike: the address (on the folded line and
     * whole inside), how they log in, "Zmień hasło" with the current password first, and the other devices logged out. The account
     * menu says who is logged in and leads here. {@code settings-account.html} for the pages' audit.
     */
    @Test
    void aPasswordAccount_seesItsAddress_andChangesItsPassword() throws IOException {
        String html = renderAccount(owner(), Map.of(), PL);

        assertThat(groupsOf(html)).containsEntry("settingsGroupAccount", List.of("accountCard"));
        assertThat(html).contains(">Twoje konto<", ">Logowanie i hasło<",
                "id=\"accountState\">ola.kowalska-dj-na-wesela@example.com<", ">ola.kowalska-dj-na-wesela@example.com</dd>",
                ">Adres e-mail i hasło</dd>", "id=\"passwordChangeForm\"", "action=\"/dj/account/password\"",
                "name=\"partyCode\" value=\"HARN1\"", "autocomplete=\"username\"",
                "name=\"currentPassword\"", "autocomplete=\"current-password\"",
                "name=\"newPassword\"", "name=\"repeatPassword\"", "minlength=\"" + com.scan2play.service.PasswordAccountService.PASSWORD_MIN + "\"",
                "maxlength=\"" + com.scan2play.service.PasswordAccountService.PASSWORD_MAX + "\"", "autocomplete=\"new-password\"",
                ">Co najmniej 8 znaków.<", "href=\"/password/forgot\"", "id=\"accountLogoutOthersForm\"", "action=\"/dj/logout-others\"");
        assertThat(html).as("the folded card, nothing to say yet").contains("id=\"accountCard\">")
                .doesNotContain("id=\"accountError\"", "id=\"accountChanged\"", "id=\"googlePasswordNote\"");
        assertThat(html).as("the menu: who is logged in, the way to this card")
                .contains("id=\"accountWho\"", ">Zalogowano jako<", "href=\"/dj/settings?party=HARN1#accountCard\"", ">Twoje konto i hasło<");
        assertThat(html.indexOf("id=\"accountWho\"")).as("first in the menu").isLessThan(html.indexOf("id=\"guideMenuLink\""));
        write("settings-account.html", html);

        assertThat(groupsOf(renderAccount(staff(StaffRole.QUEUE.permissions()), Map.of(), PL)))
                .as("the staff have their own account too").containsEntry("settingsGroupAccount", List.of("accountCard"));
        assertThat(renderAccount(owner(), Map.of(), Locale.ENGLISH)).contains(">Your account<", ">Login and password<",
                ">Current password<", ">Repeat the new password<", ">Logged in as<", ">Your account and password<");
    }

    /** The answer of "Zmień hasło": the card unfolded with it — never a password put back into a field. */
    @Test
    void theAnswerOfAChange_unfoldsTheCard() throws IOException {
        String done = renderAccount(owner(), Map.of(com.scan2play.controller.AccountController.ACCOUNT_CHANGED, true), PL);
        assertThat(done).contains("id=\"accountCard\" open=\"open\"", "id=\"accountChanged\"",
                ">Hasło zmienione. Pozostałe urządzenia zostały wylogowane.<");
        write("settings-account-changed.html", done);   // the card unfolded, for the pages' audit (a folded card hides its fields)

        Map<String, String> errors = Map.of("account.change.wrong", "Obecne hasło jest nieprawidłowe.",
                "account.password.short", "Hasło musi mieć co najmniej 8 znaków.",
                "account.password.long", "Hasło może mieć najwyżej 64 znaki.",
                "account.change.mismatch", "Nowe hasła się różnią. Wpisz to samo hasło dwa razy.",
                "account.change.locked", "Za dużo błędnych haseł.");
        errors.forEach((key, text) -> assertThat(renderAccount(owner(), Map.of(com.scan2play.controller.AccountController.ACCOUNT_ERROR, key), PL))
                .as(key).contains("id=\"accountCard\" open=\"open\"", "id=\"accountError\"", text)
                .doesNotContainPattern("type=\"password\"[^>]*value="));

        // under the button, not above the form: the page comes back where it was and nothing above the button moves
        String mismatch = renderAccount(owner(), Map.of(com.scan2play.controller.AccountController.ACCOUNT_ERROR, "account.change.mismatch"), PL);
        assertThat(mismatch.indexOf("id=\"accountError\"")).as("the error after the button")
                .isGreaterThan(mismatch.indexOf("id=\"passwordChangeBtn\""));
        assertThat(done.indexOf("id=\"accountChanged\"")).as("the success after the button")
                .isGreaterThan(done.indexOf("id=\"passwordChangeBtn\""));
        assertThat(mismatch.indexOf("id=\"passwordForgotLink\"")).as("the way out of a forgotten password after the answer")
                .isGreaterThan(mismatch.indexOf("id=\"accountError\""));
        write("settings-account-error.html", mismatch);
    }

    /**
     * "Usuń konto" at the card's end: a password account types its current password first — the menu leads here instead of
     * deleting after a question —; a Google account has none of ours, its menu's question stays. A refusal unfolds the card.
     */
    @Test
    void usunKonto_ofAPasswordAccount_asksItsPasswordOnTheCard() {
        String html = renderAccount(owner(), Map.of(), PL);
        assertThat(html).contains("id=\"accountDeleteForm\"", "action=\"/dj/delete-account\"", "id=\"deletePasswordInput\"",
                ">Usuwa konto i wszystko, co z nim związane: imprezy, piosenki, prośby gości. Tego nie da się cofnąć.<",
                "id=\"deleteAccountLink\"", "href=\"/dj/settings?party=HARN1#accountDeleteForm\"")
                .doesNotContain("id=\"deleteAccountBtn\"", "id=\"accountDeleteError\"");
        assertThat(html.indexOf("id=\"accountDeleteForm\"")).as("last on the card").isGreaterThan(html.indexOf("id=\"accountLogoutOthersForm\""));

        String wrong = renderAccount(owner(), Map.of(com.scan2play.controller.AccountController.DELETE_ERROR, "account.change.wrong"), PL);
        assertThat(wrong).contains("id=\"accountCard\" open=\"open\"", "id=\"accountDeleteError\"", ">Obecne hasło jest nieprawidłowe.<")
                .doesNotContain("id=\"accountError\"");
        assertThat(wrong.indexOf("id=\"accountDeleteError\"")).as("under its button").isGreaterThan(wrong.indexOf("id=\"accountDeleteBtn\""));

        String google = renderAccount(owner(), Map.of(com.scan2play.controller.AccountAdvice.ACCOUNT, GOOGLE_ACCOUNT), PL);
        assertThat(google).contains("id=\"accountDeleteForm\"", "id=\"deleteAccountBtn\"")
                .doesNotContain("id=\"deletePasswordInput\"", "id=\"deleteAccountLink\"");
    }

    /** A Google account: its address, no form — the password is Google's —, the way to Google's security page. */
    @Test
    void aGoogleAccount_hasNoPasswordForm_butTheWayToGoogle() throws IOException {
        String html = renderAccount(owner(), Map.of(com.scan2play.controller.AccountAdvice.ACCOUNT, GOOGLE_ACCOUNT), PL);

        assertThat(html).contains("id=\"accountState\">ola@gmail.com<", ">Konto Google</dd>", "id=\"googlePasswordNote\"",
                "href=\"https://myaccount.google.com/security\" target=\"_blank\" rel=\"noopener noreferrer\"",
                "id=\"accountLogoutOthersForm\"")
                .doesNotContain("id=\"passwordChangeForm\"", "name=\"currentPassword\"");
        assertThat(html).as("the card's name: no password to speak of either").contains(">Logowanie</h3>").doesNotContain(">Logowanie i hasło<");
        assertThat(html).as("the menu's way to the card: no password to speak of").contains("id=\"accountMenuLink\"", ">Twoje konto</a>")
                .doesNotContain(">Twoje konto i hasło<");
        write("settings-account-google.html", html);

        String noAddress = renderAccount(owner(), Map.of(com.scan2play.controller.AccountAdvice.ACCOUNT,
                new com.scan2play.controller.AccountAdvice.Account(null, null, false)), PL);
        assertThat(noAddress).as("Google gave no address nor name: the menu still says which kind of account")
                .contains("id=\"accountWhoName\">Konto Google<", ">Google nie podał adresu</dd>");
    }

    @Test
    void withoutALogin_thereIsNoAccountCard_norTheMenusLine() {
        String html = render(owner(), new GuestRequestLimiter(30, 10, 300, ""), PL);
        assertThat(html).doesNotContain("id=\"accountCard\"", "id=\"accountWho\"", "settingsGroupAccount");
    }
}
