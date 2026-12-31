package com.scan2play.template;

import com.scan2play.controller.DjSessionHelper;
import com.scan2play.controller.DjWishesController;
import com.scan2play.controller.ViewAttributes;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.LibraryMark;
import com.scan2play.model.PlanFeature;
import com.scan2play.model.StaffPermission;
import com.scan2play.service.DjLibraryService;
import com.scan2play.service.DjService;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.PlanRequiredException;
import com.scan2play.service.PlanService;
import com.scan2play.service.Plans;
import com.scan2play.service.WishService;
import com.scan2play.util.LibraryKey;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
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
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import org.thymeleaf.context.WebContext;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The DJ's pages "Wydarzenia" (V68, {@code wishes.html} and {@code wish-event.html}, {@code GET /dj/wishes}): the real controller with
 * mocked services and the real message bundles — the events, one event's songs marked by the library, its settings, the forms' answers —
 * and what the forms do: "Utwórz" only with a name and a day, "★" picks the event's songs for its evening and takes one back.
 * Leaves {@code wishes*.html} in {@code target/browser-harness/} for the browser tests.
 */
class WishesPageRenderTest {

    private static final String PARTY = "WISH1";
    private static final Path OUT = Path.of("target", "browser-harness");
    /** An event whose guests vote: 15 want the first song, of whom 3 wrote it. */
    private static final List<WishService.Wish> VOTED = List.of(new WishService.Wish("Wilki - Baśka", 3, 12, true),
            new WishService.Wish("Sanah - Szampan", 4, 0, true), new WishService.Wish("Akcent - Przekorny los", 1, 2, true),
            new WishService.Wish("Dawid Podsiadło - Małomiasteczkowy (a long name that wraps on a phone, to see it does)", 1, 0, true),
            new WishService.Wish("coś od zenka", 2, 0, false));
    private static final Locale PL = Locale.forLanguageTag("pl");
    private static SpringTemplateEngine engine;

    private final WishService wishes = mock(WishService.class);
    private final DjService djService = mock(DjService.class);
    private final DjLibraryService library = mock(DjLibraryService.class);
    private PartySettingsEntity party;
    /** The links the page last rendered made: behind each the app looks for a file of ours. */
    private int links;
    private final WishService.Event event = new WishService.Event(7L, PARTY, "Wish_tok3n-AbCdEfGhIjKl", "Wesele Ani i Kuby",
            WishService.today().plusDays(40), false, 23, Instant.now(), com.scan2play.model.GuestTheme.CLASSIC, WishService.PER_GUEST, false);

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

    @BeforeEach
    void setUp() {
        party = PartySettingsEntity.builder().partyCode(PARTY).ownerId("owner").active(true).hostWanted("Sanah").build();
        WishService.Event closed = new WishService.Event(8L, PARTY, "Wish_tok3n-Zzzzzzzzzzzz", "Osiemnastka Oli",
                WishService.today().plusDays(9), true, 4, Instant.now(), com.scan2play.model.GuestTheme.CLASSIC, WishService.PER_GUEST, false);
        when(wishes.eventsOf(PARTY)).thenReturn(List.of(closed, event));
        when(wishes.openEvents(PARTY)).thenReturn(1);
        when(wishes.event(PARTY, 7L)).thenReturn(Optional.of(event));
        List<WishService.Wish> list = List.of(new WishService.Wish("Wilki - Baśka", 7, 0, true),
                new WishService.Wish("Sanah - Szampan", 4, 0, true), new WishService.Wish("Akcent - Przekorny los", 3, 0, true),
                new WishService.Wish("Dawid Podsiadło - Małomiasteczkowy (a long name that wraps on a phone, to see it does)", 1, 0, true),
                new WishService.Wish("coś od zenka", 2, 0, false));
        when(wishes.wishes(7L)).thenReturn(list);
        when(wishes.wishes(eq(7L), any(Integer.class))).thenReturn(list);
        when(wishes.counts(PARTY)).thenReturn(Map.of(7L, new WishService.Counts(5, 1), 8L, new WishService.Counts(4, 0)));
        when(djService.libraryOf(PARTY)).thenReturn(Optional.of(new DjLibraryService.Info(1200, null, Instant.now(), null, true)));
        when(library.matches(eq(PARTY), anyCollection())).thenReturn(Map.of(
                LibraryKey.of("Wilki - Baśka"), new DjLibraryService.Match(LibraryMark.HAVE, new BigDecimal("128.00"), "5A"),
                LibraryKey.of("Sanah - Szampan"), new DjLibraryService.Match(LibraryMark.MISSING, null, null),
                LibraryKey.of("Akcent - Przekorny los"), new DjLibraryService.Match(LibraryMark.SIMILAR, null, null)));
    }

    private static OAuth2AuthenticationToken user(String sub) {
        return new OAuth2AuthenticationToken(new DefaultOAuth2User(AuthorityUtils.createAuthorityList("ROLE_USER"), Map.of("sub", sub), "sub"),
                AuthorityUtils.createAuthorityList("ROLE_USER"), "google");
    }

    private DjWishesController controller(PlanService plans) {
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        PartyStaffService.Access access = new PartyStaffService.Access(party, true, StaffPermission.all());
        when(sessionHelper.access(any(), any(), any())).thenReturn(access);
        when(sessionHelper.require(eq(PARTY), eq(StaffPermission.WISHES), any(), any())).thenReturn(party);
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        com.scan2play.service.EventPlanService eventPlans = org.mockito.Mockito.mock(com.scan2play.service.EventPlanService.class);
        when(eventPlans.plan(7L)).thenReturn(new com.scan2play.service.EventPlanService.Plan(List.of(), "Akcent", null, null, null));
        when(eventPlans.momentCounts(PARTY)).thenReturn(Map.of(7L, 6));   // "Wesele Ani i Kuby" has a plan, "Osiemnastka Oli" none
        // the hosts changed the wedding's plan since the DJ's side opened it (V91)
        when(eventPlans.hostChanges(eq(PARTY), any(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of(
                new com.scan2play.service.EventPlanService.HostChange(7L, "Wesele Ani i Kuby", Instant.now())));
        DjWishesController controller = new DjWishesController(wishes, sessionHelper, plans, djService, library, messages, eventPlans,
                com.scan2play.controller.WishControllers.head(wishes, eventPlans, "https://www.scan2play.com.pl/"));
        return controller;
    }

    /** The list of events ({@code opened} null), or that event's songs. */
    private String render(PlanService plans, Long opened, Map<String, Object> flash) {
        return render(plans, opened, null, false, flash);
    }

    /** "Ustawienia" of the event. */
    private String settings(PlanService plans, Map<String, Object> flash) {
        return render(plans, 7L, "settings", false, flash);
    }

    /** The form of a new event, under "+ Nowe". */
    private String newEvent(Map<String, Object> flash) {
        return render(Plans.off(), null, null, true, flash);
    }

    private String render(PlanService plans, Long opened, String tab, boolean asksNew, Map<String, Object> flash) {
        LocaleContextHolder.setLocale(PL);
        ConcurrentModel model = new ConcurrentModel();
        model.addAllAttributes(flash);
        String view = controller(plans).page(PARTY, opened, tab, asksNew, model, user("owner"), new MockHttpSession());
        assertThat(view).isEqualTo(opened == null ? "wishes" : "wish-event");
        MockServletContext servletContext = new MockServletContext();
        links = 0;
        MockHttpServletResponse response = new MockHttpServletResponse() {
            @Override
            public String encodeURL(String url) {
                links++;
                return url;
            }
        };
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), response), PL);
        context.setVariables(model.asMap());
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token"));
        return engine.process(view, context);
    }

    private static void write(String name, String html) throws IOException {
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve(name), html, StandardCharsets.UTF_8);
    }

    @Test
    void theList_hasEachEventWithItsNumbers_andLeadsToIt() throws IOException {
        WishService.Event past = new WishService.Event(9L, PARTY, "Wish_tok3n-Yyyyyyyyyyyy", "Urodziny Marka", WishService.today().minusDays(2),
                false, 3, Instant.now(), event.theme(), event.perGuest(), false);
        List<WishService.Event> upcoming = wishes.eventsOf(PARTY);
        when(wishes.eventsOf(PARTY)).thenReturn(List.of(upcoming.get(0), upcoming.get(1), past));
        String html = render(Plans.off(), null, Map.of());
        assertThat(html).doesNotContain("??").contains(">Wydarzenia<", "href=\"/dj/wishes?party=WISH1&amp;new=true\"", ">+ Nowe<",
                "href=\"/jak-to-dziala#before\"").as("the form only when asked for").doesNotContain("id=\"wishNewForm\"");
        String closed = html.substring(html.indexOf("data-event-id=\"8\""), html.indexOf("data-event-id=\"7\""));
        assertThat(closed).contains("href=\"/dj/wishes?party=WISH1&amp;event=8\"", ">Osiemnastka Oli<", ">za 9 dni<", ">zbieranie zakończone<",
                ">piosenek: 4 ·<", ">brak planu<").doesNotContain("bez wykonawcy", "zmiany od gospodarzy");
        String open = html.substring(html.indexOf("data-event-id=\"7\""), html.indexOf("id=\"wishPast\""));
        assertThat(open).contains(">Wesele Ani i Kuby<", ">za 40 dni<", ">zbiera piosenki<", ">piosenek: 5 ·<", ">bez wykonawcy: 1 ·<",
                ">momentów w planie: 6<")
                .containsPattern("<a\\s+href=\"/dj/wishes/7/plan\\?party=" + PARTY + "\"[^>]*><span\\s[^>]*>✎ zmiany od gospodarzy</span></a>");
        // the past ones folded, and when they go
        assertThat(html.substring(html.indexOf("id=\"wishPast\""))).contains(">Minione (1) — znikają 7 dni po dacie<", ">Urodziny Marka<", ">po imprezie<")
                .doesNotContain("za -");
        // without Pro the hosts cannot save: not said (a change left from before included)
        assertThat(render(Plans.enforced(), null, Map.of())).doesNotContain("zmiany od gospodarzy", "id=\"wishNewBtn\"").contains("data-pro-offer");
        DashboardPageRenderTest.assertNothingInline(html);
        write("wishes.html", html);

        // a day away, and the day itself
        for (int days : new int[]{0, 1}) {
            when(wishes.eventsOf(PARTY)).thenReturn(List.of(new WishService.Event(7L, PARTY, "Wish_tok3n-Zzzzzzzzzzzz", "Sylwester",
                    WishService.today().plusDays(days), false, 3, Instant.now(), event.theme(), event.perGuest(), false)));
            assertThat(render(Plans.off(), null, Map.of())).contains(days == 0 ? ">dziś<" : ">jutro<");
        }
    }

    /** The form of a new event is under "+ Nowe", and at once while there is no event. */
    @Test
    void aNewEvent_isAskedFor_orTheFirstThingToDo() throws IOException {
        String html = newEvent(Map.of());
        assertThat(html).doesNotContain("??", "id=\"wishEvents\"").contains("id=\"wishNewForm\"", "action=\"/dj/wishes/create\"",
                "id=\"backToEvents\"", "Otwarte wydarzenia: 1. Naraz może ich być 5.");
        write("wishes-new.html", html);

        when(wishes.eventsOf(PARTY)).thenReturn(List.of());
        String first = render(Plans.off(), null, Map.of());
        assertThat(first).doesNotContain("??").contains("id=\"wishNewForm\"", ">Wydarzenia<", "id=\"backToSettings\"", "id=\"wishSteps\"",
                "<strong>Utwórz wydarzenie</strong> <span>Wystarczy nazwa i data.</span>", "<strong>W dniu imprezy</strong>");
        assertThat(html).as("known once there is an event").doesNotContain("id=\"wishSteps\"");
        write("wishes-first.html", first);
    }

    @Test
    void anEvent_hasItsHead_andItsSongsMarkedByTheLibrary() throws IOException {
        String html = render(Plans.off(), 7L, Map.of());
        assertThat(html).doesNotContain("??");
        // its three pages under one head: the guests' link the first thing to do
        assertThat(html).contains(">Wesele Ani i Kuby<", ">za 40 dni<", "data-copy-text=\"https://www.scan2play.com.pl/w/Wish_tok3n-AbCdEfGhIjKl\"",
                ">Wyślij link gościom<", "href=\"/dj/qr-print?party=WISH1&amp;wish=7&amp;layout=cards\"", ">Piosenki gości (5)<", ">Plan (6)<", ">Ustawienia<",
                "href=\"/dj/wishes/7/plan?party=WISH1\"", "href=\"/dj/wishes?party=WISH1&amp;event=7&amp;tab=settings\"", "href=\"/dj/wishes?party=WISH1\"");
        assertThat(html).containsPattern("aria-current=\"page\"[^>]*>Piosenki gości");
        assertThat(html).as("what is set seldom is elsewhere").doesNotContain("wishDeleteBtn", "wishCloseBtn", "wishDetailsForm", "wishGuestsVote");
        // the most wished first, marked by the library, the tempo beside "✓"; the one the hosts' list names already said so
        assertThat(html.indexOf("Wilki - Baśka")).isLessThan(html.indexOf("Sanah - Szampan"));
        assertThat(html).contains("data-library=\"have\"", ">128 BPM · 5A<", "data-library=\"missing\"", "data-library=\"similar\"",
                "aria-label=\"Wybierz na wieczór: Wilki - Baśka\"");
        String sanah = html.substring(html.indexOf(">Sanah - Szampan<"), html.indexOf(">Akcent - Przekorny los<"));
        assertThat(sanah).as("on the hosts' list, not picked by the DJ yet").contains(">⭐ chcą jej gospodarze<", "aria-pressed=\"false\"", ">☆<");
        String akcent = html.substring(html.indexOf(">Akcent - Przekorny los<"), html.indexOf(">Dawid Podsiadło"));
        assertThat(akcent).as("the event's \"nie grać\": the hosts do not want it").contains("🚫").doesNotContain("⭐");
        // written without the artist: apart — no star, no mark
        assertThat(html).contains(">Bez wykonawcy<", ">coś od zenka<");
        // which songs show, by the script; the search only over a list longer than it shows at first
        assertThat(html).contains("data-wish-filter=\"starred\"", "data-wish-filter=\"unnamed\"", "data-wish-filter=\"missing\"")
                .doesNotContain("id=\"wishSearch\"");
        assertThat(html).contains("href=\"/dj/wishes/7/csv?party=WISH1\"");
        assertThat(html).as("four songs: picked one by one").doesNotContain("id=\"wishTopBtn\"");
        DashboardPageRenderTest.assertNothingInline(html);
        write("wishes-event.html", html);
    }

    /** What is set seldom: the event itself, the guests' list, the link, the end; what each does said beside it. */
    @Test
    void theSettings_haveTheEvent_theLink_andTheEnd() throws IOException {
        String html = settings(Plans.off(), Map.of());
        assertThat(html).doesNotContain("??", "id=\"wishRows\"").contains("value=\"https://www.scan2play.com.pl/w/Wish_tok3n-AbCdEfGhIjKl\"", ">Nowy link<",
                "Nowy link wyłącza obecny, także na wydrukowanych zaproszeniach.", ">Zakończ zbieranie<", "Możesz to cofnąć.", ">Usuń wydarzenie<",
                "Wydarzenie zniknie samo 7 dni po dacie");
        assertThat(html).containsPattern("aria-current=\"page\"[^>]*>Ustawienia");
        // deleting says what goes with the event, and that it is for good
        assertThat(html).contains("data-confirm=\"Usunąć „Wesele Ani i Kuby”? Znikną piosenki gości, plan i listy gospodarzy, a linki dla gości i dla "
                + "gospodarzy przestaną działać. Tego nie da się cofnąć.\"");
        DashboardPageRenderTest.assertNothingInline(html);
        write("wishes-settings.html", html);
    }

    /** An event that stopped collecting: collecting again is the first thing to do, its link is not sent; a past one has neither. */
    @Test
    void aClosedEvent_offersToCollectAgain_andAPastOneNothing() {
        when(wishes.event(PARTY, 7L)).thenReturn(Optional.of(new WishService.Event(7L, PARTY, event.token(), event.name(), event.date(),
                true, 23, event.createdAt(), event.theme(), 3, false)));
        assertThat(render(Plans.off(), 7L, Map.of())).contains("id=\"wishReopenBtn\"", "action=\"/dj/wishes/7/closed\"", ">zbieranie zakończone<")
                .doesNotContain("wishSendBtn", "wishPrintBtn");
        assertThat(settings(Plans.off(), Map.of())).doesNotContain("wishCloseBtn");
        when(wishes.event(PARTY, 7L)).thenReturn(Optional.of(new WishService.Event(7L, PARTY, event.token(), event.name(),
                WishService.today().minusDays(2), false, 23, event.createdAt(), event.theme(), 3, false)));
        assertThat(render(Plans.off(), 7L, Map.of())).contains(">po imprezie<").doesNotContain("wishSendBtn", "wishReopenBtn");
        assertThat(settings(Plans.off(), Map.of())).as("a party moved to a later day collects again").contains("wishDetailsForm", "wishDeleteBtn")
                .doesNotContain("wishDetailsTheme", "wishLinkCard", "wishVoteCard", "wishCloseBtn");
    }

    /** A wish to check is corrected, by the page's one form, or removed, which asks first; without Pro only removed. */
    @Test
    void aWishToCheck_isCorrectedOrRemoved_andThePageSaysWhich() {
        when(wishes.wishes(7L)).thenReturn(List.of(new WishService.Wish("coś \"od\" <zenka>", 2, 0, false), new WishService.Wish("sto lat", 1, 0, false)));
        String html = render(Plans.off(), 7L, Map.of());
        assertThat(html).contains("action=\"/dj/wishes/7/check/correct\"", "action=\"/dj/wishes/7/check/remove\"",
                "data-song=\"coś &quot;od&quot; &lt;zenka&gt;\"", "data-confirm=\"Usunąć wpis „sto lat”?\"", "„Popraw” dopisuje wykonawcę")
                .doesNotContain("<zenka>", "??");
        assertThat(html.split("data-wish-correct", -1)).as("a button a row").hasSize(3);
        assertThat(html.split("id=\"wishCorrectForm\"", -1)).as("one form for all of them").hasSize(2);
        assertThat(render(Plans.enforced(), 7L, Map.of())).contains("/check/remove").doesNotContain("data-wish-correct", "wishCorrectForm");

        assertThat(answerTo(WishService.Corrected.CORRECTED, "Wilki - Baśka")).contains("Na liście piosenek: Wilki - Baśka.", "data-toast-hide");
        assertThat(answerTo(WishService.Corrected.NOT_NAMED, null)).contains(">Wpisz wykonawcę i tytuł, z myślnikiem").doesNotContain("data-toast-hide");
        assertThat(answerTo(WishService.Corrected.GONE, null)).contains("Tego wpisu już tu nie ma").doesNotContain("data-toast-hide");
        assertThatThrownBy(() -> controller(Plans.off()).correct(9L, PARTY, "sto lat", "A - B", user("owner"), new MockHttpSession(),
                new RedirectAttributesModelMap())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

        when(wishes.remove(PARTY, 7L, "sto lat")).thenReturn(Optional.of(true), Optional.of(false));
        for (String said : List.of("check_removed", "check_gone")) {
            RedirectAttributesModelMap answer = new RedirectAttributesModelMap();
            assertThat(controller(Plans.off()).remove(7L, PARTY, "sto lat", user("owner"), new MockHttpSession(), answer))
                    .isEqualTo("redirect:/dj/wishes?party=WISH1&event=7");
            assertThat(answer.getFlashAttributes().get(ViewAttributes.WISH_DONE)).isEqualTo(said);
        }
    }

    /** The page after "Popraw" that ended so. */
    @SuppressWarnings("unchecked")
    private String answerTo(WishService.Corrected result, String songName) {
        when(wishes.correct(PARTY, 7L, "sto lat", "typed")).thenReturn(Optional.of(new WishService.Correction(result, songName)));
        RedirectAttributesModelMap answer = new RedirectAttributesModelMap();
        controller(Plans.off()).correct(7L, PARTY, "sto lat", "typed", user("owner"), new MockHttpSession(), answer);
        return render(Plans.off(), 7L, (Map<String, Object>) answer.getFlashAttributes());
    }

    /** Who the guests see (V94): the switch and the songs written before in the settings; "Ukryj" and "Pokaż gościom" a song, and why not seen. */
    @Test
    void theGuestsList_isSwitched_andItsSongsHiddenOrShown() throws IOException {
        String off = settings(Plans.off(), Map.of());
        assertThat(off).contains("id=\"wishGuestsVote\"", ">Goście widzą listę i głosują 👍<").doesNotContain("wishEarlierForm")
                .as("what the switch would do, not what it does").contains(">Teraz listę widzisz tylko Ty. Po włączeniu ")
                .containsPattern("<input class=\"form-check-input\" type=\"checkbox\" role=\"switch\" id=\"wishGuestsVote\" name=\"on\" value=\"true\"\\s+aria");
        String unseen = render(Plans.off(), 7L, Map.of());
        assertThat(unseen).doesNotContain("/dj/wishes/7/visibility", "poparło:");
        assertThat(unseen.split("data-guests-see", -1)).as("only what the hosts do not want played").hasSize(2);
        assertThat(unseen.substring(unseen.indexOf(">Akcent - Przekorny los<"))).contains(">🚫 Gospodarze: nie grać<");

        when(wishes.event(PARTY, 7L)).thenReturn(Optional.of(new WishService.Event(7L, PARTY, event.token(), event.name(), event.date(),
                false, 23, event.createdAt(), event.theme(), 3, true)));
        when(wishes.wishes(7L)).thenReturn(VOTED);
        when(wishes.visibilities(7L)).thenReturn(Map.of("Wilki - Baśka", com.scan2play.model.WishVisibility.SHOWN,
                "Sanah - Szampan", com.scan2play.model.WishVisibility.HIDDEN, "Akcent - Przekorny los", com.scan2play.model.WishVisibility.SHOWN,
                "Dawid Podsiadło - Małomiasteczkowy (a long name that wraps on a phone, to see it does)", com.scan2play.model.WishVisibility.WAITING));
        String on = settings(Plans.off(), Map.of());
        assertThat(on).contains(">Goście widzą piosenki innych i liczbę głosów, bez imion.", "checked=\"checked\"").doesNotContain("wishEarlierForm");
        write("wishes-vote-settings.html", on);
        String html = render(Plans.off(), 7L, Map.of());
        assertThat(html).doesNotContain("??");
        String wilki = html.substring(html.indexOf(">Wilki - Baśka<"), html.indexOf(">Sanah - Szampan<"));
        assertThat(wilki).as("whose idea it was, and who only tapped").contains(">wpisało:\u00a03 · poparło:\u00a012<");
        assertThat(html).contains("data-votes=\"15\"");
        assertThat(wilki).contains(">Ukryj przed gośćmi<", "aria-label=\"Więcej: Wilki - Baśka\"", "name=\"shown\" value=\"false\"").doesNotContain("data-guests-see");
        String sanah = html.substring(html.indexOf(">Sanah - Szampan<"), html.indexOf(">Akcent - Przekorny los<"));
        assertThat(sanah).as("nobody voted").contains(">wpisało:\u00a04<").doesNotContain("poparło:");
        assertThat(sanah).contains(">Pokaż gościom<", ">🙈 ukryta przed gośćmi<", "name=\"shown\" value=\"true\"");
        String akcent = html.substring(html.indexOf(">Akcent - Przekorny los<"), html.indexOf(">Dawid Podsiadło - Mało"));
        assertThat(akcent).as("on the event's \"Nie grać\"").contains("🚫 na liście „Nie grać”").doesNotContain("/visibility");
        assertThat(html).contains("⏳ czeka na sprawdzenie przez AI");
        write("wishes-vote.html", html);

        // switched on for an event that collected for the DJ alone
        when(wishes.visibilities(7L)).thenReturn(Map.of("Wilki - Baśka", com.scan2play.model.WishVisibility.DJ_ONLY,
                "Sanah - Szampan", com.scan2play.model.WishVisibility.DJ_ONLY, "Akcent - Przekorny los", com.scan2play.model.WishVisibility.SHOWN));
        String earlier = settings(Plans.off(), Map.of());
        assertThat(earlier).contains("action=\"/dj/wishes/7/show-earlier\"", "Piosenki, które widzisz tylko Ty: 2", ">Pokaż je gościom<",
                "data-confirm=\"Goście zobaczą te piosenki na swojej liście: 2.");
        write("wishes-vote-earlier.html", earlier);
        assertThat(settings(Plans.enforced(), Map.of()) + render(Plans.enforced(), 7L, Map.of())).as("without Pro nothing to switch")
                .doesNotContain("wishGuestsVote\"", "/visibility", "show-earlier");

        when(wishes.setGuestsVote(PARTY, 7L, true)).thenReturn(true);
        when(wishes.setShown(PARTY, 7L, "Sanah - Szampan", true)).thenReturn(true);
        when(wishes.showEarlier(PARTY, 7L)).thenReturn(Optional.of(2));
        assertThat(doneInSettings(answer -> controller(Plans.off()).guestsVote(7L, PARTY, true, user("owner"), new MockHttpSession(), answer)))
                .contains("Goście widzą listę i mogą głosować.");
        assertThat(doneAfter(answer -> controller(Plans.off()).visibility(7L, PARTY, "Sanah - Szampan", true, user("owner"), new MockHttpSession(), answer)))
                .contains("Goście widzą teraz: Sanah - Szampan.");
        assertThat(doneInSettings(answer -> controller(Plans.off()).showEarlier(7L, PARTY, user("owner"), new MockHttpSession(), answer)))
                .contains("Piosenek dodanych do listy gości: 2.");
        assertThatThrownBy(() -> controller(Plans.off()).visibility(7L, PARTY, "Nie ma - Takiej", true, user("owner"), new MockHttpSession(),
                new RedirectAttributesModelMap())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    /**
     * A song the DJ hid from the guests, or the hosts asked not to play, is marked also once the guests have no list any more (the
     * collecting closed, the voting switched off), and "⭐ Dodaj 10 najczęstszych" never takes it: it would reach the party all the same.
     */
    @Test
    void aHiddenSong_staysMarkedAfterTheCollecting() {
        when(wishes.visibilities(7L)).thenReturn(Map.of("Wilki - Baśka", com.scan2play.model.WishVisibility.HIDDEN,
                "Sanah - Szampan", com.scan2play.model.WishVisibility.WAITING, "Akcent - Przekorny los", com.scan2play.model.WishVisibility.SHOWN,
                "Dawid Podsiadło - Małomiasteczkowy (a long name that wraps on a phone, to see it does)", com.scan2play.model.WishVisibility.DJ_ONLY));
        party.setHostWanted("");
        for (boolean[] closedAndVoting : new boolean[][]{{true, true}, {false, false}, {true, false}}) {
            when(wishes.event(PARTY, 7L)).thenReturn(Optional.of(new WishService.Event(7L, PARTY, event.token(), event.name(), event.date(),
                    closedAndVoting[0], 23, event.createdAt(), event.theme(), 3, closedAndVoting[1])));
            String html = render(Plans.off(), 7L, Map.of());
            assertThat(html).doesNotContain("??", "/visibility", "⏳ czeka na sprawdzenie", ">goście jej nie widzą<");
            assertThat(html.substring(html.indexOf(">Wilki - Baśka<"), html.indexOf(">Sanah - Szampan<"))).contains(">🙈 ukryta przed gośćmi<");
            assertThat(html.substring(html.indexOf(">Akcent - Przekorny los<"))).contains(">🚫 Gospodarze: nie grać<");
        }
    }

    /** The page after the DJ's click, with what it says. */
    @SuppressWarnings("unchecked")
    private String doneAfter(java.util.function.Function<RedirectAttributesModelMap, String> click) {
        RedirectAttributesModelMap answer = new RedirectAttributesModelMap();
        assertThat(click.apply(answer)).isEqualTo("redirect:/dj/wishes?party=WISH1&event=7");
        String html = render(Plans.off(), 7L, (Map<String, Object>) answer.getFlashAttributes());
        assertThat(html).doesNotContain("??");
        return html;
    }

    /** "Ustawienia" after the DJ's click there, with what it says. */
    @SuppressWarnings("unchecked")
    private String doneInSettings(java.util.function.Function<RedirectAttributesModelMap, String> click) {
        RedirectAttributesModelMap answer = new RedirectAttributesModelMap();
        assertThat(click.apply(answer)).isEqualTo("redirect:/dj/wishes?party=WISH1&event=7&tab=settings");
        String html = settings(Plans.off(), (Map<String, Object>) answer.getFlashAttributes());
        assertThat(html).doesNotContain("??");
        return html;
    }

    /** "Piosenek na gościa" (V93) and the look of the guests' page (V69): five and "Klasyczny" for a new event, the event's own on its settings. */
    @Test
    void theSongsPerGuest_andTheLook_arePickedWhenMade_andChangedWithTheEvent() {
        when(wishes.event(PARTY, 7L)).thenReturn(Optional.of(new WishService.Event(7L, PARTY, event.token(), event.name(), event.date(),
                false, 23, event.createdAt(), com.scan2play.model.GuestTheme.WEDDING, 3, false)));
        String made = newForm(newEvent(Map.of()));
        assertThat(options(made, "wishPerGuest")).containsExactly("1", "2", "3", "4", "5*", "6", "7", "8", "9", "10");
        assertThat(made).contains("name=\"theme\"", "value=\"CLASSIC\" selected=\"selected\"", "value=\"WEDDING\"", ">Weselny<", ">Straszny<");
        String html = settings(Plans.off(), Map.of());
        assertThat(options(html, "wishDetailsPerGuest")).containsExactly("1", "2", "3*", "4", "5", "6", "7", "8", "9", "10");
        assertThat(html).contains("value=\"WEDDING\" selected=\"selected\"", ">Piosenek na gościa<").doesNotContain("value=\"CLASSIC\" selected");

        when(wishes.changeDetails(eq(PARTY), eq(7L), any(), any())).thenReturn(WishService.Changed.CHANGED, WishService.Changed.CHANGED,
                WishService.Changed.WRONG_DAY);
        String day = event.date().toString();
        controller(Plans.off()).details(7L, PARTY, "Wesele", day, "CONFETTI", 8, user("owner"), new MockHttpSession(), new RedirectAttributesModelMap());
        verify(wishes).setPerGuest(PARTY, 7L, 8);
        verify(wishes).setTheme(PARTY, 7L, com.scan2play.model.GuestTheme.CONFETTI);
        // a past event's form has neither, and a refused one changes nothing
        controller(Plans.off()).details(7L, PARTY, "Wesele", day, null, null, user("owner"), new MockHttpSession(), new RedirectAttributesModelMap());
        controller(Plans.off()).details(7L, PARTY, "Wesele", day, "CLASSIC", 2, user("owner"), new MockHttpSession(), new RedirectAttributesModelMap());
        verify(wishes, org.mockito.Mockito.times(1)).setPerGuest(any(), org.mockito.ArgumentMatchers.anyLong(), anyInt());
        verify(wishes, org.mockito.Mockito.times(1)).setTheme(any(), org.mockito.ArgumentMatchers.anyLong(), any());
    }

    /** The event's name and day changed: the form filled in with the ones it has, what became of it said, the tonight's plan chosen anew. */
    @Test
    void theNameAndTheDay_areChanged_andARefusalSaysWhy() {
        String html = settings(Plans.off(), Map.of());
        String form = html.substring(html.indexOf("id=\"wishDetailsForm\""), html.indexOf("id=\"wishDetailsBtn\""));
        assertThat(html).contains("action=\"/dj/wishes/7/details\"", "aria-label=\"Zmień nazwę i datę\"", ">✎<", ">Zapisz<");
        assertThat(form).contains("value=\"Wesele Ani i Kuby\"", "value=\"" + event.date() + "\"", "min=\"" + WishService.today() + "\"",
                "max=\"" + event.latestDate() + "\"");
        assertThat(settings(Plans.enforced(), Map.of())).doesNotContain("wishDetailsForm");

        java.time.LocalDate day = java.time.LocalDate.of(2090, 6, 14);
        when(wishes.changeDetails(PARTY, 7L, "Wesele Ani i Jakuba", day)).thenReturn(WishService.Changed.CHANGED);
        assertThat(doneInSettings(answer -> controller(Plans.off()).details(7L, PARTY, " Wesele Ani  i Jakuba ", "2090-06-14", null, null, user("owner"), new MockHttpSession(), answer)))
                .contains("Zapisane: „Wesele Ani i Jakuba”, 14 czerwca 2090. Linki działają dalej.", "data-toast-hide");

        when(wishes.changeDetails(PARTY, 7L, "Wesele", day)).thenReturn(WishService.Changed.WRONG_DAY, WishService.Changed.TOO_MANY);
        for (String said : List.of("Nic się nie zmieniło: wpisz nazwę i datę imprezy", "otwartych wydarzeń jest już 5")) {
            assertThat(doneInSettings(answer -> controller(Plans.off()).details(7L, PARTY, "Wesele", "2090-06-14", null, null, user("owner"), new MockHttpSession(), answer)))
                    .contains(said, "s2p-done-toast-warning").doesNotContain("data-toast-hide");
        }
        for (String[] typed : new String[][]{{" ", "2090-06-14"}, {"Wesele", "jutro"}, {null, null}}) {
            RedirectAttributesModelMap answer = new RedirectAttributesModelMap();
            controller(Plans.off()).details(7L, PARTY, typed[0], typed[1], null, null, user("owner"), new MockHttpSession(), answer);
            assertThat(answer.getFlashAttributes().get(ViewAttributes.WISH_DONE)).isEqualTo("details_invalid");
        }
        verify(wishes, org.mockito.Mockito.times(3)).changeDetails(eq(PARTY), eq(7L), any(), any());
    }

    /** The options of the select of that id, the picked one with a "*". */
    private static List<String> options(String html, String select) {
        String from = html.substring(html.indexOf("<select id=\"" + select + "\""));
        return java.util.regex.Pattern.compile("<option value=\"(\\d+)\"( selected=\"selected\")?>\\1</option>")
                .matcher(from.substring(0, from.indexOf("</select>"))).results()
                .map(option -> option.group(1) + (option.group(2) == null ? "" : "*")).toList();
    }

    /**
     * Many songs: the 10 most wished shown, the rest in the same list hidden, "Pokaż więcej" under it (wishes-list.js shows 10 more
     * each time and remembers how many) — the page grows, no box scrolls on its own; the same for the ones without an artist. A list that
     * long can be searched.
     */
    @Test
    void manySongs_theFirstTenShown_theRestOneListOnFromThere() throws IOException {
        List<WishService.Wish> many = new java.util.ArrayList<>();
        for (int i = 0; i < 25; i++) {
            many.add(new WishService.Wish("Artysta " + i + " - Piosenka " + i, 30 - i, 0, true));
        }
        for (int i = 0; i < 12; i++) {
            many.add(new WishService.Wish("tytuł " + i, 1, 0, false));
        }
        when(wishes.wishes(7L)).thenReturn(many);
        String html = render(Plans.off(), 7L, Map.of());
        String rows = html.substring(html.indexOf("id=\"wishRows\""), html.indexOf("</ol>", html.indexOf("id=\"wishRows\"")));
        assertThat(rows.split("<li ", -1)).as("every song in one list").hasSize(26);
        assertThat(rows.split("hidden=\"hidden\"", -1)).as("past the first 10, hidden").hasSize(16);
        assertThat(rows.indexOf(">Artysta 9 - ")).isLessThan(rows.indexOf("hidden=\"hidden\""));
        assertThat(rows.indexOf(">Artysta 10 - ")).isGreaterThan(rows.indexOf("hidden=\"hidden\""));
        String check = html.substring(html.indexOf("id=\"wishCheck\""), html.indexOf("</ul>", html.indexOf("id=\"wishCheck\"")));
        assertThat(check.split("hidden=\"hidden\"", -1)).hasSize(3);
        assertThat(html.split("data-more-show", -1)).as("\"Pokaż więcej\" under each list").hasSize(3);
        assertThat(html).contains("data-shown=\"10\"", "data-step=\"10\"", ">Pokaż więcej<", ">Pokaż mniej<",
                "<script src=\"/js/wishes-list.js\">", "id=\"wishSearch\"", "id=\"backToEvents\" class=\"s2p-back-link\"").doesNotContain("folds.js");
        write("wishes-long.html", html);
    }

    /** A long list makes no more links than a short one: with one a row the page of 500 songs took ten times as long. */
    @Test
    void aLongList_makesNoMoreLinks_thanAShortOne() {
        when(wishes.event(PARTY, 7L)).thenReturn(Optional.of(new WishService.Event(7L, PARTY, event.token(), event.name(), event.date(),
                false, 23, event.createdAt(), event.theme(), 3, true)));
        List<Integer> made = new java.util.ArrayList<>();
        for (int songs : new int[]{12, 60}) {
            List<WishService.Wish> list = new java.util.ArrayList<>();
            Map<String, com.scan2play.model.WishVisibility> seen = new java.util.HashMap<>();
            for (int i = 0; i < songs; i++) {
                list.add(new WishService.Wish("Artysta " + i + " - Piosenka " + i, 1, 1, true));
                seen.put("Artysta " + i + " - Piosenka " + i, com.scan2play.model.WishVisibility.SHOWN);
                list.add(new WishService.Wish("tytuł " + i, 1, 0, false));
            }
            when(wishes.wishes(7L)).thenReturn(list);
            when(wishes.visibilities(7L)).thenReturn(seen);
            String html = render(Plans.off(), 7L, Map.of());
            assertThat(html.split("action=\"/dj/wishes/7/visibility\"", -1)).as("\"Ukryj\" on each song").hasSize(songs + 1);
            assertThat(html.split("action=\"/dj/wishes/7/check/remove\"", -1)).as("\"Usuń\" on each to check").hasSize(songs + 1);
            assertThat(html.split("s2p-wish-star\"", -1)).as("\"☆\" on each song").hasSize(songs + 1);
            assertThat(html.split("action=\"/dj/wishes/7/star\"", -1)).as("and under the list").hasSize(songs + 2);
            made.add(links);
        }
        assertThat(made.get(0)).isPositive();
        assertThat(made.get(1)).isEqualTo(made.get(0));
    }

    /** How many want each song in a badge, as the panel's queue shows a request's votes — warm from two on; the ones without an artist too. */
    @Test
    void theSongs_haveTheirVotesInABadge_asInThePanel() {
        String html = render(Plans.off(), 7L, Map.of());
        String rows = html.substring(html.indexOf("id=\"wishRows\""), html.indexOf("</ol>", html.indexOf("id=\"wishRows\"")));
        assertThat(rows).containsPattern("class=\"badge [^\"]*text-bg-warning[^\"]*\"[^>]*data-votes=\"7\"[^>]*>7<")
                .containsPattern("class=\"badge [^\"]*text-bg-secondary[^\"]*\"[^>]*data-votes=\"1\"[^>]*>1<")
                .doesNotContain("×");
        String check = html.substring(html.indexOf("id=\"wishCheck\""), html.indexOf("</ul>", html.indexOf("id=\"wishCheck\"")));
        assertThat(check).contains("data-votes=\"2\"", "coś od zenka").doesNotContain("(2)");
    }

    /** Twelve named songs, the most wished first; the first {@code starred} of them picked ★. */
    private static List<WishService.Wish> twelve(int starred) {
        return java.util.stream.IntStream.rangeClosed(1, 12)
                .mapToObj(i -> new WishService.Wish("Artysta " + i + " - Piosenka", 20 - i, 0, true, i <= starred)).toList();
    }

    /** Every one of the most wished picked already: no "★ Wybierz 10 najczęstszych", it would change nothing. */
    @Test
    void theTopButton_isGone_whenTheyAreAllPicked() {
        when(wishes.wishes(7L)).thenReturn(twelve(10));
        assertThat(render(Plans.off(), 7L, Map.of())).doesNotContain("id=\"wishTopBtn\"").contains("aria-pressed=\"true\"", ">★<", ">☆<");
    }

    /**
     * "★ Wybierz 10 najczęstszych" says which it picks — not what the hosts do not want, the DJ hid or picked already — and sends those,
     * as the page counted them: not "the ten most wished" counted again at the click, when guests may have written more.
     */
    @Test
    void theTopButton_sendsTheSongsItsQuestionNames() {
        List<WishService.Wish> songs = new java.util.ArrayList<>(twelve(1));
        songs.add(1, new WishService.Wish("Akcent - Przekorny los", 19, 0, true));
        when(wishes.wishes(7L)).thenReturn(songs);
        when(wishes.visibilities(7L)).thenReturn(Map.of("Artysta 2 - Piosenka", com.scan2play.model.WishVisibility.HIDDEN));
        String html = render(Plans.off(), 7L, Map.of());
        int start = html.indexOf("id=\"wishTopForm\"");
        assertThat(start).as("the form of \"★ Wybierz 10 najczęstszych\"").isPositive();
        String form = html.substring(start, html.indexOf("</form>", start));
        assertThat(form).contains("data-confirm=\"Oznaczyć ★ na wieczór: Artysta 3 - Piosenka; Artysta 4 - Piosenka;", "Artysta 11 - Piosenka?\"",
                        "name=\"song\" value=\"Artysta 3 - Piosenka\"", "name=\"on\" value=\"true\"", ">★ Wybierz 10 najczęstszych<")
                .doesNotContain("Akcent", "Artysta 1 -", "Artysta 2 -", "Artysta 12 -");
        assertThat(form.split("name=\"song\"", -1)).as("the nine the question names").hasSize(10);
    }

    /** Once the event's evening is over there is nothing to pick for. */
    @Test
    void aPastEvent_hasNoStars() {
        WishService.Event past = new WishService.Event(7L, PARTY, event.token(), event.name(), WishService.today().minusDays(2), false, 17,
                Instant.now(), event.theme(), event.perGuest(), false);
        when(wishes.event(PARTY, 7L)).thenReturn(Optional.of(past));
        when(wishes.wishes(7L)).thenReturn(twelve(1));
        assertThat(render(Plans.off(), 7L, Map.of())).contains("Artysta 1 - Piosenka").doesNotContain("s2p-wish-star", "wishTopBtn", "wishStarNote");
    }

    @Test
    void withoutPro_thePageOffersIt_andMakesNothing() throws IOException {
        String html = render(Plans.enforced(), 7L, Map.of());
        assertThat(html).contains("data-pro-offer", "Piosenki gości przed imprezą i plan z gospodarzami są w Pro.")
                .doesNotContain("id=\"wishSendBtn\"", "s2p-wish-star");
        assertThat(render(Plans.enforced(), null, null, true, Map.of())).contains("data-pro-offer").doesNotContain("id=\"wishNewForm\"");
        assertThat(settings(Plans.enforced(), Map.of())).as("an event made before may be deleted").contains(">Usuń wydarzenie<")
                .doesNotContain("id=\"wishLinkInput\"");
        assertThatThrownBy(() -> controller(Plans.enforced()).create(PARTY, "Wesele", WishService.today().toString(), null, WishService.PER_GUEST, true, user("owner"),
                new MockHttpSession(), new RedirectAttributesModelMap())).isInstanceOf(PlanRequiredException.class)
                .extracting("feature").isEqualTo(PlanFeature.WISHES);
        verify(wishes, never()).create(anyString(), anyString(), any(), any(), anyInt(), anyBoolean());
    }

    @Test
    void aFormsAnswer_isSaid_andAnEmptyEvent_tellsWhatToDo() throws IOException {
        when(wishes.wishes(7L)).thenReturn(List.of());
        when(wishes.counts(PARTY)).thenReturn(Map.of());
        String html = render(Plans.off(), 7L, Map.of(ViewAttributes.WISH_DONE, "created", ViewAttributes.WISH_DONE_ARG,
                new String[]{"Wesele Ani i Kuby"}));
        assertThat(html).contains("id=\"wishDone\"", "Gotowe: „Wesele Ani i Kuby”. Teraz wyślij link gościom.", ">Piosenki gości (0)<", "id=\"wishEmpty\"")
                .doesNotContain("id=\"wishCsv\"", "id=\"wishRows\"", "id=\"wishFilter\"");
        write("wishes-empty.html", html);
        assertThat(render(Plans.off(), null, Map.of(ViewAttributes.WISH_DONE, "deleted", ViewAttributes.WISH_DONE_ARG, new String[0])))
                .contains("Wydarzenie usunięte razem z piosenkami i planem.").doesNotContain("id=\"wishEvent\"");
    }

    @Test
    void create_needsANameAndADayAhead() {
        DjWishesController controller = controller(Plans.off());
        RedirectAttributesModelMap answer = new RedirectAttributesModelMap();
        assertThat(controller.create(PARTY, "  ", WishService.today().toString(), null, WishService.PER_GUEST, true, user("owner"), new MockHttpSession(), answer))
                .isEqualTo("redirect:/dj/wishes?party=WISH1&new=true");
        assertThat(answer.getFlashAttributes().get(ViewAttributes.WISH_DONE)).isEqualTo("invalid");
        controller.create(PARTY, "Wesele", WishService.today().minusDays(1).toString(), null, WishService.PER_GUEST, true, user("owner"), new MockHttpSession(), answer);
        controller.create(PARTY, "Wesele", "14.06.2027", null, WishService.PER_GUEST, true, user("owner"), new MockHttpSession(), answer);
        verify(wishes, never()).create(anyString(), anyString(), any(), any(), anyInt(), anyBoolean());

        when(wishes.create(PARTY, "Wesele Ani i Kuby", WishService.today().plusDays(3), com.scan2play.model.GuestTheme.WEDDING, 3, true))
                .thenReturn(Optional.of(event));
        assertThat(controller.create(PARTY, "  Wesele\tAni  i Kuby ", WishService.today().plusDays(3).toString(), "WEDDING", 3, true, user("owner"),
                new MockHttpSession(), answer)).isEqualTo("redirect:/dj/wishes?party=WISH1&event=7");
    }

    /**
     * Whether the guests see each other's songs is asked, with neither answer picked — the hosts may plan a surprise —, and an event
     * without the answer (a form changed by hand, a page older than the question) is not made.
     */
    @Test
    void create_asksWhetherTheGuestsSeeTheList_andTakesNoAnswerForNone() {
        String html = newEvent(Map.of());
        String form = newForm(html);
        assertThat(form).contains(">Czy goście mają widzieć listę i głosować?<", ">Nie — listę widzisz tylko Ty<", "Zapytaj o to gospodarzy")
                .doesNotContain("checked");
        assertThat(form.split("type=\"radio\" name=\"guestsVote\"[^>]* required", -1)).as("two answers, one of them needed").hasSize(3);

        DjWishesController controller = controller(Plans.off());
        RedirectAttributesModelMap unanswered = new RedirectAttributesModelMap();
        controller.create(PARTY, "Wesele", WishService.today().toString(), null, WishService.PER_GUEST, null, user("owner"), new MockHttpSession(), unanswered);
        assertThat(unanswered.getFlashAttributes().get(ViewAttributes.WISH_DONE)).isEqualTo("invalid");
        verify(wishes, never()).create(anyString(), anyString(), any(), any(), anyInt(), anyBoolean());
        assertThat(newEvent(Map.of(ViewAttributes.WISH_DONE, "invalid", ViewAttributes.WISH_DONE_ARG, new String[0])))
                .contains("i wybierz, czy goście mają widzieć listę.");

        when(wishes.create(anyString(), anyString(), any(), any(), anyInt(), anyBoolean())).thenReturn(Optional.of(event));
        for (boolean answer : new boolean[]{true, false}) {
            controller.create(PARTY, "Wesele", WishService.today().toString(), null, WishService.PER_GUEST, answer, user("owner"), new MockHttpSession(),
                    new RedirectAttributesModelMap());
            verify(wishes).create(PARTY, "Wesele", WishService.today(), com.scan2play.model.GuestTheme.CLASSIC, WishService.PER_GUEST, answer);
        }
    }

    /** A refused form comes back as the DJ filled it in — the answer too, once given; what was no name or no day stays empty. */
    @Test
    @SuppressWarnings("unchecked")
    void aRefusedForm_comesBackFilledIn() throws IOException {
        String day = WishService.today().plusDays(20).toString();
        RedirectAttributesModelMap unanswered = new RedirectAttributesModelMap();
        controller(Plans.off()).create(PARTY, " Wesele \"Ani\" i Kuby ", day, "WEDDING", 8, null, user("owner"), new MockHttpSession(), unanswered);
        // the session is kept in the database, and the version before this one reads it after a rollback: no class of ours in it
        List<String> kept = new java.util.ArrayList<>();
        new java.io.ObjectOutputStream(new java.io.ByteArrayOutputStream()) {
            @Override
            protected void annotateClass(Class<?> written) {
                kept.add(written.getName());
            }
        }.writeObject(new java.util.HashMap<>(unanswered.getFlashAttributes()));
        assertThat(kept).isNotEmpty().allMatch(name -> name.startsWith("java.") || name.startsWith("[Ljava."));
        String html = newEvent((Map<String, Object>) unanswered.getFlashAttributes());
        String form = newForm(html);
        assertThat(form).contains("value=\"Wesele &quot;Ani&quot; i Kuby\"", "value=\"" + day + "\"").doesNotContain("checked");
        assertThat(form).contains("value=\"WEDDING\" selected=\"selected\"").doesNotContain("value=\"CLASSIC\" selected");
        assertThat(options(html, "wishPerGuest")).contains("8*", "5");
        assertThat(wrongFields(form)).containsExactly("wishNewVote", "wishNewVoteYes", "wishNewVoteNo");
        write("wishes-refused.html", html);

        for (boolean answer : new boolean[]{true, false}) {
            RedirectAttributesModelMap past = new RedirectAttributesModelMap();
            controller(Plans.off()).create(PARTY, "  ", "2020-02-03", null, 5, answer, user("owner"), new MockHttpSession(), past);
            String page = newEvent((Map<String, Object>) past.getFlashAttributes());
            write("wishes-refused-fields.html", page);
            String back = newForm(page);
            assertThat(wrongFields(back)).containsExactly("wishName", "wishDate");
            assertThat(back).contains("value=\"2020-02-03\"").containsPattern("id=\"wishName\"[^>]* value=\"\"")
                    .containsPattern("value=\"" + answer + "\"[^>]* checked").doesNotContainPattern("value=\"" + !answer + "\"[^>]* checked");
        }
        RedirectAttributesModelMap noDay = new RedirectAttributesModelMap();
        controller(Plans.off()).create(PARTY, "Wesele", "jutro", null, 5, true, user("owner"), new MockHttpSession(), noDay);
        assertThat(newForm(newEvent((Map<String, Object>) noDay.getFlashAttributes()))).contains("value=\"Wesele\"")
                .containsPattern("id=\"wishDate\"[^>]* value=\"\"").doesNotContain("jutro");
        assertThat(wrongFields(newForm(newEvent((Map<String, Object>) noDay.getFlashAttributes())))).containsExactly("wishDate");
        assertThat(wrongFields(newForm(newEvent(Map.of())))).isEmpty();
    }

    /** The ids of the fields marked as the ones to correct: to the eye, and to a screen reader (the two answers by their group). */
    private static List<String> wrongFields(String form) {
        return java.util.regex.Pattern.compile("<(?:input|fieldset)\\b[^>]*>").matcher(form).results().map(java.util.regex.MatchResult::group)
                .filter(tag -> tag.contains("is-invalid") || tag.contains("aria-invalid=\"true\""))
                .map(tag -> tag.replaceAll("(?s).*\\bid=\"(\\w+)\".*", "$1")).toList();
    }

    private static String newForm(String html) {
        return html.substring(html.indexOf("id=\"wishNewForm\""), html.indexOf("id=\"wishCreateBtn\""));
    }

    /**
     * The two limits said: twenty events kept — no form, the page says to delete one; five open — "Wznów" refused and said, a
     * refused "Utwórz" says which limit it met.
     */
    @Test
    void theLimits_areSaid_twentyKept_andFiveOpenWhenReopening() {
        List<WishService.Event> twenty = new java.util.ArrayList<>();
        for (int i = 0; i < WishService.MAX_EVENTS; i++) {
            twenty.add(new WishService.Event(100 + i, PARTY, "Wish_tok3n-" + i, "Impreza " + i, WishService.today().plusDays(i), true, 0,
                    Instant.now(), com.scan2play.model.GuestTheme.CLASSIC, WishService.PER_GUEST, false));
        }
        when(wishes.eventsOf(PARTY)).thenReturn(twenty);
        String html = newEvent(Map.of());
        assertThat(html).doesNotContain("id=\"wishNewForm\"")
                .contains("Wydarzeń jest już 20 (razem z zakończonymi) — usuń któreś, żeby dodać kolejne.");

        DjWishesController controller = controller(Plans.off());
        RedirectAttributesModelMap created = new RedirectAttributesModelMap();
        when(wishes.create(anyString(), anyString(), any(), any(), anyInt(), anyBoolean())).thenReturn(Optional.empty());
        when(wishes.events(PARTY)).thenReturn(WishService.MAX_EVENTS);
        controller.create(PARTY, "Wesele", WishService.today().toString(), null, WishService.PER_GUEST, true, user("owner"), new MockHttpSession(), created);
        assertThat(created.getFlashAttributes().get(ViewAttributes.WISH_DONE)).isEqualTo("too_many_kept");
        when(wishes.events(PARTY)).thenReturn(WishService.MAX_OPEN_EVENTS);
        controller.create(PARTY, "Wesele", WishService.today().toString(), null, WishService.PER_GUEST, true, user("owner"), new MockHttpSession(), created);
        assertThat(created.getFlashAttributes().get(ViewAttributes.WISH_DONE)).isEqualTo("too_many");

        RedirectAttributesModelMap reopened = new RedirectAttributesModelMap();
        when(wishes.reopen(PARTY, 7L)).thenReturn(WishService.Reopened.TOO_MANY);
        assertThat(controller.closed(7L, PARTY, false, user("owner"), new MockHttpSession(), reopened))
                .isEqualTo("redirect:/dj/wishes?party=WISH1&event=7");
        assertThat(reopened.getFlashAttributes().get(ViewAttributes.WISH_DONE)).isEqualTo("reopen_too_many");
        assertThat(render(Plans.off(), 7L, Map.of(ViewAttributes.WISH_DONE, "reopen_too_many", ViewAttributes.WISH_DONE_ARG,
                new String[]{"5"}))).contains("Otwartych wydarzeń jest już 5 — zakończ zbieranie w jednym, żeby wznowić to.");
    }

    /** The form's songs, a field {@code song} each. */
    private static org.springframework.util.MultiValueMap<String, String> songs(String... names) {
        return new org.springframework.util.LinkedMultiValueMap<>(Map.of("song", List.of(names)));
    }

    /** A ☆ picks the song and the ★ takes it back; the panel asks for tonight's event anew, and the page says what was done. */
    @Test
    void aStar_picksTheSong_andTakesItBack_andThePanelHasItAtOnce() {
        when(wishes.setStarred(eq(PARTY), eq(7L), any(), anyBoolean())).thenReturn(Optional.of(1), Optional.of(1), Optional.of(2));
        com.scan2play.service.EventPlanService eventPlans = mock(com.scan2play.service.EventPlanService.class);
        DjWishesController controller = controller(Plans.off());
        ReflectionTestUtils.setField(controller, "eventPlanService", eventPlans);
        List<List<String>> asked = List.of(List.of("Wilki - Baśka"), List.of("Wilki - Baśka"), List.of("Wilki - Baśka", "Sanah - Szampan"));
        List<String> said = List.of("★ Na wieczór: Wilki - Baśka.", "Już bez ★: Wilki - Baśka.", "Oznaczone ★ na wieczór: 2.");
        for (int i = 0; i < 3; i++) {
            RedirectAttributesModelMap answer = new RedirectAttributesModelMap();
            assertThat(controller.star(7L, PARTY, i != 1, songs(asked.get(i).toArray(String[]::new)), user("owner"), new MockHttpSession(), answer))
                    .isEqualTo("redirect:/dj/wishes?party=WISH1&event=7");
            assertThat(render(Plans.off(), 7L, new java.util.HashMap<>(answer.getFlashAttributes()))).contains(said.get(i));
        }
        verify(wishes).setStarred(PARTY, 7L, List.of("Wilki - Baśka"), true);
        verify(wishes).setStarred(PARTY, 7L, List.of("Wilki - Baśka"), false);
        // sent by the page's script: the same, nothing to load
        controller.starInPlace(7L, PARTY, true, songs("Sanah - Szampan"), user("owner"), new MockHttpSession());
        verify(wishes).setStarred(PARTY, 7L, List.of("Sanah - Szampan"), true);
        verify(eventPlans, org.mockito.Mockito.times(4)).forgetTonight(PARTY);

        when(wishes.setStarred(eq(PARTY), eq(9L), any(), anyBoolean())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> controller.star(9L, PARTY, true, songs("A - B"), user("owner"), new MockHttpSession(),
                new RedirectAttributesModelMap())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    /** A ☆ of a song corrected or removed meanwhile: said as gone, never "★" — the script's answer makes it load the page that says so. */
    @Test
    void aStar_ofASongNotThereAnyMore_saysSo() {
        when(wishes.setStarred(eq(PARTY), eq(7L), any(), anyBoolean())).thenReturn(Optional.of(0));
        DjWishesController controller = controller(Plans.off());
        RedirectAttributesModelMap answer = new RedirectAttributesModelMap();
        controller.star(7L, PARTY, true, songs("Wilki - Baśka"), user("owner"), new MockHttpSession(), answer);
        assertThat(render(Plans.off(), 7L, new java.util.HashMap<>(answer.getFlashAttributes())))
                .contains("Tego wpisu już tu nie ma").doesNotContain("★ Na wieczór:");
        assertThatThrownBy(() -> controller.starInPlace(7L, PARTY, true, songs("Wilki - Baśka"), user("owner"), new MockHttpSession()))
                .hasMessageContaining("404");
    }

    @Test
    void theCsv_hasEverySong_andTheLibrarysMark() {
        when(wishes.wishes(eq(7L), any(Integer.class))).thenReturn(VOTED);
        var response = controller(Plans.off()).csv(7L, PARTY, user("owner"), new MockHttpSession(), PL);
        String csv = new String(response.getBody(), StandardCharsets.UTF_8);
        assertThat(csv).startsWith("﻿Piosenka;Ile osób;Wpisało;Poparło;W bibliotece\r\n")
                .contains("\"Wilki - Baśka\";15;3;12;\"tak\"\r\n", "\"Sanah - Szampan\";4;4;0;\"nie\"\r\n", "\"coś od zenka\";2;2;0;\r\n");
        assertThat(response.getHeaders().getContentDisposition().getFilename()).isEqualTo("scan2play-piosenki-" + event.date() + ".csv");
    }
}
