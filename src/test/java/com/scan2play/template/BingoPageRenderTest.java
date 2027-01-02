package com.scan2play.template;

import com.scan2play.controller.DjBingoController;
import com.scan2play.controller.DjSessionHelper;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.StaffPermission;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.PlanService;
import com.scan2play.service.Plans;
import com.scan2play.service.BingoService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.ui.ConcurrentModel;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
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
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The DJ's page of "Bingo muzyczne" (V88, {@code bingo.html}): the real controller with a mocked service and the real message bundles —
 * the game running with each artist's state (🎧 / 🙋 / ✔ and "✔ Zagrane"), the winners with "Wydaj nagrodę" (and those of a game ended a moment ago), its live fragment; the list for
 * a new game (the last one's, the library's artists, the earlier lists); the earlier games; what "Zacznij grę" makes of the list; no
 * game without Pro. Leaves {@code bingo*.html} in {@code target/browser-harness/} for the browser tests.
 */
class BingoPageRenderTest {

    private static final String PARTY = "BING1";
    private static final Path OUT = Path.of("target", "browser-harness");
    private static final Locale PL = Locale.forLanguageTag("pl");
    private static SpringTemplateEngine engine;
    private static ResourceBundleMessageSource messages;

    private final BingoService bingo = mock(BingoService.class);
    private PartySettingsEntity party;
    private final List<String> artists = IntStream.range(0, 14).mapToObj(i -> i == 0 ? "Wilki" : i == 1 ? "Dżem" : "Artist " + i).toList();
    private final BingoService.Game running = new BingoService.Game(5, PARTY, artists, Instant.parse("2026-11-29T20:05:00Z"), null, 214);
    private final BingoService.Game earlier = new BingoService.Game(4, PARTY, List.of("Queen", "ABBA"), Instant.parse("2026-11-22T20:00:00Z"),
            Instant.parse("2026-11-22T23:00:00Z"), 80);

    @BeforeAll
    static void setUpEngine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        messages.setFallbackToSystemLocale(false);
        engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.setTemplateEngineMessageSource(messages);
    }

    @BeforeEach
    void setUp() {
        party = PartySettingsEntity.builder().partyCode(PARTY).ownerId("owner").active(true).build();
        when(bingo.gamesOf(PARTY)).thenReturn(List.of(running, earlier));
        when(bingo.game(PARTY, 5L)).thenReturn(Optional.of(running));
        when(bingo.plays(running)).thenReturn(Map.of(
                0, new BingoService.Play(Instant.parse("2026-11-29T20:30:00Z"), BingoService.Source.SET, "Wilki - Baśka", false),
                1, new BingoService.Play(Instant.parse("2026-11-29T20:40:00Z"), BingoService.Source.DJ),
                3, new BingoService.Play(Instant.parse("2026-11-29T20:50:00Z"), BingoService.Source.REQUEST,
                        "The Weeknd - I Feel It Coming (feat. Artist 3)", true)));
        when(bingo.wins(5L)).thenReturn(List.of(new BingoService.Win("7K2", Instant.parse("2026-11-29T22:41:00Z"), null),
                new BingoService.Win("4QX", Instant.parse("2026-11-29T22:43:00Z"), Instant.parse("2026-11-29T22:45:00Z"))));
        // 30 artists: "🎲 Wylosuj 25" has enough to draw from (bingo-list-draw)
        when(bingo.libraryArtists(PARTY)).thenReturn(Stream.concat(Stream.of("Wilki", "Sanah", "Daft Punk"),
                IntStream.range(4, 31).mapToObj(i -> "Lib " + i)).toList());
        when(bingo.winCounts(PARTY)).thenReturn(Map.of(4L, 3));
        when(bingo.start(anyString(), anyList())).thenReturn(BingoService.Started.STARTED);
    }

    private static OAuth2AuthenticationToken user(String sub) {
        return new OAuth2AuthenticationToken(new DefaultOAuth2User(AuthorityUtils.createAuthorityList("ROLE_USER"), Map.of("sub", sub), "sub"),
                AuthorityUtils.createAuthorityList("ROLE_USER"), "google");
    }

    private DjBingoController controller(PlanService plans) {
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        when(sessionHelper.access(any(), any(), any())).thenReturn(new PartyStaffService.Access(party, true, StaffPermission.all()));
        when(sessionHelper.require(eq(PARTY), eq(StaffPermission.POLLS), any(), any())).thenReturn(party);
        return new DjBingoController(bingo, sessionHelper, plans);
    }

    private static String process(String view, Map<String, Object> model) {
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariables(model);
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token"));
        if (view.contains("::")) {
            String[] parts = view.split("::");
            return engine.process(parts[0].strip(), java.util.Set.of(parts[1].strip()), context);
        }
        return engine.process(view, context);
    }

    private String render(PlanService plans, Map<String, Object> flash) {
        LocaleContextHolder.setLocale(PL);
        ConcurrentModel model = new ConcurrentModel();
        model.addAllAttributes(flash);
        String view = controller(plans).page(PARTY, model, user("owner"), new MockHttpSession());
        assertThat(view).isEqualTo("bingo");
        return process(view, model.asMap());
    }

    private static void write(String name, String html) throws IOException {
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve(name), html, StandardCharsets.UTF_8);
    }

    @Test
    void thePage_showsTheRunningGame_itsArtistsAndWinners_live_andTheListForANewOne() throws IOException {
        String html = render(Plans.off(), Map.of());
        assertThat(html).doesNotContain("??");
        assertThat(html).contains(">Bingo muzyczne<", "id=\"bingoRunningCard\"", "Gra od 21:05", "data-bingo-live=\"/dj/bingo/5/live?party=BING1\"",
                "Karty: 214 · zagrani wykonawcy: 3 z 14", ">Zakończ grę<", "href=\"/p/BING1/tv?lang=pl\"");
        // the artists: what ticked them, "✔ Zagrane" for the rest, "Cofnij" for the DJ's own tick only
        assertThat(html).contains(">Wilki<", ">🎧 21:30<", ">Dżem<", ">✔ 21:40<", ">Cofnij<", ">✔ Zagrane<", "aria-label=\"✔ Zagrane: Artist 2\"");
        // the song in the marker's title; a field ticked by a title's guest says so — the DJ played none of that artist's own
        assertThat(html).contains("title=\"Wilki - Baśka\"", "title=\"The Weeknd - I Feel It Coming (feat. Artist 3)\"", ">🙋 21:50 · feat.<");
        assertThat(html).as("\"Cofnij\" only at the DJ's own tick").containsOnlyOnce("name=\"on\" value=\"false\"");
        // the winners: the code, the time, "Wydaj nagrodę" until handed over, then when; look at the phone first
        assertThat(html).contains("🎉 Zwycięzcy (2)", ">7K2<", ">23:41<", ">Wydaj nagrodę<", "aria-label=\"Wydaj nagrodę: 7K2\"",
                        "name=\"code\" value=\"7K2\"", ">✔ wydane 23:45<", "Przed wydaniem spójrz na telefon gościa")
                .doesNotContain("name=\"code\" value=\"4QX\"");
        // the day as the page says it: with its year once that is over
        String day = com.scan2play.util.Times.day(earlier.startedAt());
        // a new game: folded while one runs, the last list in the field, the library's artists, the earlier lists, asks first
        assertThat(html).contains("id=\"bingoNewForm\"", ">Zacznij nową grę (kończy tę)<", "data-confirm=\"Zacząć nową grę?",
                "data-bingo-add=\"Sanah\"", ">+ Sanah<", "data-bingo-draw=\"25\"", ">🎲 Wylosuj 25 z biblioteki<", "Gra ruszy dopiero po „Zacznij grę”", "data-bingo-use=\"Queen;ABBA\"", ">" + day + " · wykonawcy: 2<", "Wilki\nDżem\nArtist 2")
                .doesNotContain("<details class=\"s2p-bingo-new\" open");
        assertThat(html).contains("id=\"bingoGamesCard\"", day + " 21:00 · wykonawcy: 2 · karty: 80 · zwycięzcy: 3", "action=\"/dj/bingo/4/delete\"");
        assertThat(html).as("the running card's badge only").contains("s2p-bingo-running").doesNotContain(">zakończona<");
        DashboardPageRenderTest.assertNothingInline(html);
        write("bingo.html", html);
    }

    @Test
    void theDraw_ofASmallLibrary_putsAllOfIt_andNeedsEnoughForAGame() {
        List<String> fourteen = IntStream.range(0, 14).mapToObj(i -> "Lib " + i).toList();
        when(bingo.libraryArtists(PARTY)).thenReturn(fourteen);
        assertThat(render(Plans.off(), Map.of())).as("no more than the library has: all of them, no draw")
                .contains("data-bingo-draw=\"14\"", ">Wstaw wszystkich z biblioteki (14)<").doesNotContain("Wylosuj");

        when(bingo.libraryArtists(PARTY)).thenReturn(fourteen.subList(0, BingoService.MIN_ARTISTS - 1));
        assertThat(render(Plans.off(), Map.of())).as("too few for a game: the \"+\" buttons only")
                .contains("data-bingo-add=\"Lib 0\"").doesNotContain("data-bingo-draw");
    }

    @Test
    void withoutAGame_theListIsOpen_andTheLiveFragmentIsTheArtistsAndWinners() throws IOException {
        when(bingo.gamesOf(PARTY)).thenReturn(List.of(earlier));
        String html = render(Plans.off(), Map.of("bingoDone", "invalid", "bingoDoneCount", 11));
        assertThat(html).contains("<details class=\"s2p-bingo-new\" open", ">Nowa gra<", "s2p-done-toast-warning",
                "Różnych wykonawców: 11 — potrzeba co najmniej 12", "„The Beatles” i „Beatles”").doesNotContain("bingoRunningCard", "data-confirm=\"Zacząć");
        write("bingo-new.html", html);

        ConcurrentModel model = new ConcurrentModel();
        LocaleContextHolder.setLocale(PL);
        String view = controller(Plans.off()).live(5L, PARTY, model, user("owner"), new MockHttpSession());
        String live = process(view, model.asMap()).strip();
        assertThat(live).contains("id=\"bingoArtistsList\"", ">7K2<").doesNotContain("<html", "bingoNewForm");
        write("bingo-live.html", live);
        // a guest's full card later: what bingo.js puts in place
        when(bingo.wins(5L)).thenReturn(List.of(new BingoService.Win("7K2", Instant.parse("2026-11-29T22:41:00Z"), null),
                new BingoService.Win("9PX", Instant.parse("2026-11-29T22:50:00Z"), null)));
        ConcurrentModel later = new ConcurrentModel();
        controller(Plans.off()).live(5L, PARTY, later, user("owner"), new MockHttpSession());
        write("bingo-live-next.html", process(view, later.asMap()).strip());
    }

    @Test
    void aGameEndedAMomentAgo_keepsItsWinners_toHandOver_butNoMoreTicks() throws IOException {
        BingoService.Game ended = new BingoService.Game(5, PARTY, artists, Instant.now().minusSeconds(3600), Instant.now().minusSeconds(300), 214);
        when(bingo.gamesOf(PARTY)).thenReturn(List.of(ended, earlier));
        when(bingo.plays(ended)).thenReturn(Map.of());
        String html = render(Plans.off(), Map.of("bingoDone", "ended"));
        assertThat(html).contains("id=\"bingoRunningCard\"", "Gra zakończona o ", ">zakończona<", "karta pełna w chwili końca wygrywa"
                        + " jeszcze przez kwadrans", ">Wydaj nagrodę<", "action=\"/dj/bingo/5/give\"", "data-bingo-live=\"/dj/bingo/5/live?party=BING1\"",
                "Gra zakończona. Karty i zwycięzcy zostają na kwadrans.", "<details class=\"s2p-bingo-new\" open", ">Nowa gra<")
                .doesNotContain("action=\"/dj/bingo/5/end\"", "action=\"/dj/bingo/5/mark\"", ">✔ Zagrane<", "s2p-bingo-running",
                        "data-confirm=\"Zacząć");
        DashboardPageRenderTest.assertNothingInline(html);
        write("bingo-ended.html", html);
        // an hour later it is one of the earlier games
        BingoService.Game longAgo = new BingoService.Game(5, PARTY, artists, Instant.now().minusSeconds(7200), Instant.now().minusSeconds(3600), 214);
        when(bingo.gamesOf(PARTY)).thenReturn(List.of(longAgo, earlier));
        assertThat(render(Plans.off(), Map.of())).doesNotContain("id=\"bingoRunningCard\"").contains("action=\"/dj/bingo/5/delete\"");
    }

    @Test
    void startingAGame_keepsTheTidyList_andAShortOneIsRefused() {
        DjBingoController controller = controller(Plans.off());
        RedirectAttributesModelMap flash = new RedirectAttributesModelMap();
        String twelve = String.join("\n", IntStream.range(0, 12).mapToObj(i -> "Artist " + (char) ('A' + i)).toList());
        assertThat(controller.start(PARTY, twelve + "\n\nartist a", user("owner"), new MockHttpSession(), flash)).isEqualTo("redirect:/dj/bingo?party=BING1");
        verify(bingo).start(eq(PARTY), eq(BingoService.tidyArtists(twelve)));
        assertThat(flash.getFlashAttributes().get("bingoDone")).isEqualTo("started");
        RedirectAttributesModelMap refused = new RedirectAttributesModelMap();
        controller.start(PARTY, "Wilki\nDżem", user("owner"), new MockHttpSession(), refused);
        assertThat(refused.getFlashAttributes().get("bingoDone")).isEqualTo("invalid");
        // as the server counts them: "The Beatles" and "Beatles" once
        RedirectAttributesModelMap repeats = new RedirectAttributesModelMap();
        controller.start(PARTY, "Wilki\nDżem\nThe Beatles\nBeatles", user("owner"), new MockHttpSession(), repeats);
        assertThat(repeats.getFlashAttributes().get("bingoDone")).isEqualTo("invalid");
        assertThat(repeats.getFlashAttributes().get("bingoDoneCount")).isEqualTo(3);
        verify(bingo, org.mockito.Mockito.times(1)).start(anyString(), anyList());
    }

    /** A game that did not start leaves its reason in the log: at the first party the form was sent and nothing said why no game began. */
    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    void aGameNotStarted_saysWhyInTheLog(org.springframework.boot.test.system.CapturedOutput output) {
        DjBingoController controller = controller(Plans.off());
        controller.start(PARTY, "Wilki\nsanah\nWILKI", user("owner"), new MockHttpSession(), new RedirectAttributesModelMap());
        assertThat(output).contains("Party [" + PARTY + "]: bingo not started — 2 different artist(s) in the list, 12 to 60 needed")
                .doesNotContain("sanah");

        when(bingo.start(anyString(), anyList())).thenReturn(BingoService.Started.TOO_MANY);
        controller.start(PARTY, String.join("\n", IntStream.range(0, 12).mapToObj(i -> "Artist " + (char) ('A' + i)).toList()), user("owner"),
                new MockHttpSession(), new RedirectAttributesModelMap());
        assertThat(output).contains("bingo not started — the party has its " + BingoService.MAX_GAMES + " games already");
    }

    @Test
    void withoutPro_noGameIsStarted_butOneRunningMayBeEnded() throws IOException {
        String html = render(Plans.enforced(), Map.of());
        assertThat(html).contains("data-pro-offer").doesNotContain("id=\"bingoNewForm\"");
        assertThat(html).contains("action=\"/dj/bingo/5/end\"", "action=\"/dj/bingo/4/delete\"");
        assertThatThrownBy(() -> controller(Plans.enforced()).start(PARTY, "x", user("owner"), new MockHttpSession(),
                new RedirectAttributesModelMap())).isInstanceOf(com.scan2play.service.PlanRequiredException.class);
        verify(bingo, never()).start(anyString(), anyList());
    }
}
