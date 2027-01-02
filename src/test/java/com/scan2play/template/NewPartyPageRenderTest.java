package com.scan2play.template;

import com.scan2play.controller.DjNewPartyController;
import com.scan2play.controller.DjSessionHelper;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.StaffPermission;
import com.scan2play.model.VibeType;
import com.scan2play.service.BingoService;
import com.scan2play.service.NewPartyService;
import com.scan2play.service.PartySchedules;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.Plans;
import com.scan2play.service.PollService;
import com.scan2play.util.Times;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.ui.ConcurrentModel;
import org.springframework.util.SerializationUtils;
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
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * "Zacznij nową imprezę" ({@code new-party.html}): the real controller with a mocked service and the real message bundles — the
 * question about the waiting requests with neither answer picked, the vibe as it is, when the party opens, the hosts' lists that stay;
 * what the form's answer does. Leaves {@code new-party*.html} in {@code target/browser-harness/} for the browser tests and the audit.
 */
class NewPartyPageRenderTest {

    private static final String PARTY = "NEWP1";
    private static final Path OUT = Path.of("target", "browser-harness");
    private static final Locale PL = Locale.forLanguageTag("pl");
    private static SpringTemplateEngine engine;

    private final NewPartyService newParties = mock(NewPartyService.class);
    private final DjSessionHelper helper = mock(DjSessionHelper.class);
    private final BingoService bingo = mock(BingoService.class);
    private final PollService polls = mock(PollService.class);
    private final DjNewPartyController controller = new DjNewPartyController(newParties, helper, PartySchedules.texts(), Plans.off(),
            bingo, polls, PartySchedules.messages());
    private final OAuth2AuthenticationToken ola = new OAuth2AuthenticationToken(new DefaultOAuth2User(
            AuthorityUtils.createAuthorityList("ROLE_USER"), Map.of("sub", "ola"), "sub"), AuthorityUtils.createAuthorityList("ROLE_USER"), "google");
    private PartySettingsEntity party;

    @BeforeAll
    static void setUpEngine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.setTemplateEngineMessageSource(PartySchedules.messages());
    }

    @BeforeEach
    void setUp() {
        party = PartySettingsEntity.builder().partyCode(PARTY).ownerId("ola").active(true).globalVibe(VibeType.ROCK_AND_METAL)
                .vibeNote("wesele 40+").build();
        when(helper.access(any(), any(), any())).thenReturn(new PartyStaffService.Access(party, true, StaffPermission.all()));
        when(helper.requireOwner(eq(PARTY), any(), any())).thenReturn(party);
    }

    private String render(Map<String, Object> flash) {
        LocaleContextHolder.setLocale(PL);
        ConcurrentModel model = new ConcurrentModel();
        model.addAllAttributes(flash);
        assertThat(controller.page(PARTY, model, ola, new MockHttpSession())).isEqualTo("new-party");
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariables(model.asMap());
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token"));
        String html = engine.process("new-party", context);
        assertThat(html).doesNotContain("??");
        DashboardPageRenderTest.assertNothingInline(html);
        return html;
    }

    private static void write(String name, String html) throws IOException {
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve(name), html, StandardCharsets.UTF_8);
    }

    @Test
    void withRequestsWaiting_thePageAsks_andPicksNoAnswer() throws IOException {
        when(newParties.waiting(PARTY)).thenReturn(243L);
        party.setHostBlocked("Wilki - Baśka\nDżem - Whisky");
        party.setHostWanted("ABBA - Waterloo");

        String html = render(Map.of());

        assertThat(html).contains("Prośby w kolejce: 243. Co z nimi zrobić?", "value=\"KEEP\" required", "value=\"TO_HISTORY\" required",
                "value=\"wesele 40+\"", "nie grać 2, koniecznie zagrać 1", "#hostListsCard").doesNotContain("checked", "id=\"newPartyOpens\"",
                "id=\"newPartyCloses\"", "id=\"newPartyAsk\"");
        assertThat(html).as("the vibe as it is").containsPattern("value=\"ROCK_AND_METAL\"\\s+selected=\"selected\"");
        assertThat(html).as("no link to the page it is").doesNotContain("id=\"newPartyFromClosed\"");
        write("new-party.html", html);
    }

    @Test
    void withAnEmptyQueue_nothingIsAsked_andAClosedPartySaysWhenItOpens() throws IOException {
        party.setActive(false);
        String html = render(Map.of());
        assertThat(html).contains("Impreza otworzy się od razu.").doesNotContain("id=\"newPartyQueue\"", "id=\"newPartyLists\"",
                "id=\"newPartyRuns\"");
        assertThat(html).as("one button that starts a party, not \"Wznów\" above it").doesNotContain("/dj/start-party");
        write("new-party-empty.html", html);

        party.setNextOpenAt(Instant.now().plusSeconds(3 * 86400));
        party.setNextCloseAt(Instant.now().plusSeconds(3 * 86400 + 7 * 3600));
        assertThat(render(Map.of())).contains("id=\"newPartyOpens\">Otworzy się ", "id=\"newPartyCloses\">Zamknie się ")
                .doesNotContain("Impreza otworzy się od razu.");
    }

    /** A game or a question of the last party goes on into this one, and nothing else on the way here says so. */
    @Test
    void whatStillRuns_isNamed_withTheWayToEndIt() throws IOException {
        when(bingo.running(PARTY)).thenReturn(Optional.of(mock(BingoService.Game.class)));
        assertThat(render(Map.of())).contains("Bingo trwa dalej. Zakończ je", "/dj/bingo?party=" + PARTY).doesNotContain("/dj/polls");

        when(polls.asked(PARTY)).thenReturn(Optional.of(mock(PollService.Poll.class)));
        String both = render(Map.of());
        assertThat(both).contains("Bingo i pytanie do gości trwają dalej. Zakończ je", "/dj/bingo?party=" + PARTY, "/dj/polls?party=" + PARTY);
        write("new-party-runs.html", both);

        when(bingo.running(PARTY)).thenReturn(Optional.empty());
        assertThat(render(Map.of())).contains("Pytanie do gości trwa dalej. Zakończ je").doesNotContain("/dj/bingo");
    }

    @Test
    void requestsThatCameMeanwhile_areAskedAbout_withWhatTheDjTyped() throws IOException {
        when(newParties.start(PARTY, VibeType.POP_AND_DANCE, "pop lat 80.", null)).thenReturn(new NewPartyService.Result(false, 1));
        RedirectAttributesModelMap flash = new RedirectAttributesModelMap();

        assertThat(controller.start(PARTY, VibeType.POP_AND_DANCE, " pop lat\n80. ", null, ola, new MockHttpSession(), flash, PL))
                .isEqualTo("redirect:/dj/new-party?party=" + PARTY);

        // the session is a row of the database: what does not serialize there is an error page instead of the question
        assertThat(flash.getFlashAttributes().values()).allSatisfy(value -> assertThat(SerializationUtils.serialize(value)).isNotEmpty());

        when(newParties.waiting(PARTY)).thenReturn(1L);
        String html = render(new java.util.HashMap<>(flash.getFlashAttributes()));
        assertThat(html).contains("id=\"newPartyAsk\"", "Nowa impreza jeszcze się nie zaczęła", "value=\"pop lat 80.\"", "is-invalid");
        assertThat(html).containsPattern("value=\"POP_AND_DANCE\"\\s+selected=\"selected\"");
        write("new-party-ask.html", html);
    }

    @Test
    void aStartedParty_leadsToThePanel_whichSaysWhatBecameOfTheRequests() {
        when(newParties.start(eq(PARTY), eq(VibeType.ROCK_AND_METAL), any(), any())).thenReturn(new NewPartyService.Result(true, 12));
        MockHttpSession session = new MockHttpSession();

        assertThat(controller.start(PARTY, VibeType.ROCK_AND_METAL, "  ", NewPartyService.Waiting.KEEP, ola, session, new RedirectAttributesModelMap(), PL))
                .isEqualTo("redirect:/dj/dashboard?party=" + PARTY);
        verify(newParties).start(PARTY, VibeType.ROCK_AND_METAL, null, NewPartyService.Waiting.KEEP);
        verify(helper).note(session, said("Nowa impreza zaczęta. Prośby, które zostały w kolejce: 12."));

        controller.start(PARTY, VibeType.ROCK_AND_METAL, null, NewPartyService.Waiting.TO_HISTORY, ola, session, new RedirectAttributesModelMap(), PL);
        verify(helper).note(session, said("Nowa impreza zaczęta. Prośby przeniesione do historii: 12."));

        when(newParties.start(eq(PARTY), eq(VibeType.ROCK_AND_METAL), any(), any())).thenReturn(new NewPartyService.Result(true, 0));
        controller.start(PARTY, VibeType.ROCK_AND_METAL, null, null, ola, session, new RedirectAttributesModelMap(), PL);
        verify(helper).note(session, said("Nowa impreza zaczęta."));
    }

    /** The panel above the note says "closed": the party is ready, and opens when the DJ planned. */
    @Test
    void aPartyPlannedToOpenLater_isReady_notStarted() {
        party.setActive(false);
        party.setNextOpenAt(ZonedDateTime.now(Times.DISPLAY_ZONE).plusDays(1).with(LocalTime.of(20, 59)).toInstant());
        when(newParties.start(eq(PARTY), any(), any(), any())).thenReturn(new NewPartyService.Result(true, 12));
        MockHttpSession session = new MockHttpSession();

        controller.start(PARTY, VibeType.ROCK_AND_METAL, null, NewPartyService.Waiting.KEEP, ola, session, new RedirectAttributesModelMap(), PL);

        verify(helper).note(session, said("Nowa impreza gotowa. Otworzy się jutro o 20:59. Prośby, które zostały w kolejce: 12."));
    }

    private static DjSessionHelper.Note said(String line) {
        return new DjSessionHelper.Note("history.restore.all.said", line, false);
    }
}
