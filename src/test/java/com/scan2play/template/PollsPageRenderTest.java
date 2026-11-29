package com.scan2play.template;

import com.scan2play.controller.DjPollsController;
import com.scan2play.controller.DjSessionHelper;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.StaffPermission;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.PlanService;
import com.scan2play.service.Plans;
import com.scan2play.service.PollService;
import com.scan2play.service.TestPolls;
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
 * The DJ's page of "Pytanie do gości" (V74, {@code polls.html}, {@code GET /dj/polls}): the real controller with a mocked service and
 * the real message bundles — the form, the question asked now with its results and its live fragment, the saved and the ended ones with
 * their buttons — and what "Zadaj" makes of the form: no answer typed is "Tak" / "Nie", one answer alone is refused. Leaves
 * {@code polls*.html} in {@code target/browser-harness/} for the browser tests.
 */
class PollsPageRenderTest {

    private static final String PARTY = "POLL1";
    private static final Path OUT = Path.of("target", "browser-harness");
    private static final Locale PL = Locale.forLanguageTag("pl");
    private static SpringTemplateEngine engine;
    private static ResourceBundleMessageSource messages;

    private final PollService polls = mock(PollService.class);
    private PartySettingsEntity party;
    private final PollService.Poll asked = TestPolls.asked(3, PARTY, "Disco polo — tak czy nie?", List.of("Tak", "Nie"), 12);
    private final PollService.Poll saved = TestPolls.saved(2, PARTY, "Kto pierwszy na parkiet?", List.of("Ania", "Kuba"));
    private final PollService.Poll ended = TestPolls.offTv(TestPolls.resultsHidden(
            TestPolls.ended(1, PARTY, "Wolniej czy szybciej?", List.of("Wolniej", "Szybciej", "Tak jak jest"), 9)));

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
        when(polls.pollsOf(PARTY)).thenReturn(List.of(asked, saved, ended));
        when(polls.poll(PARTY, 3L)).thenReturn(Optional.of(asked));
        when(polls.results(asked)).thenReturn(new PollService.Results(asked, List.of(new PollService.Row(0, "Tak", 7, 58, true),
                new PollService.Row(1, "Nie", 5, 42, false)), 12));
        when(polls.results(saved)).thenReturn(new PollService.Results(saved, List.of(new PollService.Row(0, "Ania", 0, 0, false),
                new PollService.Row(1, "Kuba", 0, 0, false)), 0));
        when(polls.results(ended)).thenReturn(new PollService.Results(ended, List.of(new PollService.Row(0, "Wolniej", 2, 22, false),
                new PollService.Row(1, "Szybciej", 6, 67, true), new PollService.Row(2, "Tak jak jest", 1, 11, false)), 9));
        when(polls.create(anyString(), anyString(), anyList(), anyBoolean(), any(), anyBoolean())).thenReturn(Optional.of(asked));
        when(polls.resultsOf(anyList())).thenAnswer(call -> call.<List<PollService.Poll>>getArgument(0).stream().map(polls::results).toList());
    }

    private static OAuth2AuthenticationToken user(String sub) {
        return new OAuth2AuthenticationToken(new DefaultOAuth2User(AuthorityUtils.createAuthorityList("ROLE_USER"), Map.of("sub", sub), "sub"),
                AuthorityUtils.createAuthorityList("ROLE_USER"), "google");
    }

    private DjPollsController controller(PlanService plans) {
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        when(sessionHelper.access(any(), any(), any())).thenReturn(new PartyStaffService.Access(party, true, StaffPermission.all()));
        when(sessionHelper.require(eq(PARTY), eq(StaffPermission.POLLS), any(), any())).thenReturn(party);
        return new DjPollsController(polls, sessionHelper, plans, messages);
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
        assertThat(view).isEqualTo("polls");
        return process(view, model.asMap());
    }

    private static void write(String name, String html) throws IOException {
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve(name), html, StandardCharsets.UTF_8);
    }

    @Test
    void thePage_showsTheForm_theQuestionAskedWithItsResultsLive_andTheOthers() throws IOException {
        String html = render(Plans.off(), Map.of());
        assertThat(html).doesNotContain("??");
        assertThat(html).contains(">Pytanie do gości<", "id=\"pollNewForm\"", "action=\"/dj/polls/create\"", "Pytania: 3 z 30.",
                "placeholder=\"Tak\"", "placeholder=\"Nie\"", ">Zadaj teraz<", ">Zapisz na później<");
        // the question asked: its results, fetched again by polls.js, "Zakończ pytanie" and the TV
        assertThat(html).contains(">Disco polo — tak czy nie?<", ">zadane teraz<", "data-poll-live=\"/dj/polls/3/results?party=POLL1\"",
                ">58%<", "value=\"58\"", ">Głosy: 12<", "action=\"/dj/polls/3/end\"", ">Zakończ pytanie<", "href=\"/p/POLL1/tv?lang=pl\"");
        // saved: its answers and "Zadaj teraz"; ended: its results and "Zadaj ponownie"; each "Usuń" asks first
        assertThat(html).contains(">Kto pierwszy na parkiet?<", ">na później<", ">Ania · Kuba<", "action=\"/dj/polls/2/ask\"",
                ">Wolniej czy szybciej?<", ">zakończone<", ">Zadaj ponownie<", "action=\"/dj/polls/1/ask\"",
                "data-confirm=\"Usunąć to pytanie razem z głosami?\"");
        assertThat(html).containsOnlyOnce("data-poll-live=");
        // the other game for the guests (V88): its own page
        assertThat(html).contains("id=\"bingoFromPolls\"", "href=\"/dj/bingo?party=POLL1\"", ">🎱 Bingo muzyczne →<");
        // the guests' results (V75): picked when made; on each question asked or ended, whether they see them and the switch
        assertThat(html).contains("name=\"hideResults\"", ">Od razu po oddaniu głosu<", ">Dopiero gdy je pokażę (np. zabawa)<",
                ">Wyniki: widoczne dla gości i na TV<", "action=\"/dj/polls/3/results\"", ">🙈 Ukryj wyniki (goście i TV)<",
                ">Wyniki: ukryte (goście i TV widzą tylko liczbę głosów)<", "action=\"/dj/polls/1/results\"",
                ">👀 Pokaż wyniki (goście i TV)<", "samo kończy się po 12 godzinach");
        assertThat(html).doesNotContain("action=\"/dj/polls/2/results\"");
        // the TV screen (V76): only while the question is asked — "Na TV: [Pytanie] [Piosenki]", the one shown pressed —, and the link
        // to the screen; the ended and the saved ones have no switch (it would bring nothing back, and nothing on the phones)
        assertThat(html).contains(">TV: pytanie<", ">Na TV:<", "action=\"/dj/polls/3/tv\"", ">Pytanie<", ">Piosenki<",
                "aria-pressed=\"true\"", "aria-pressed=\"false\"", ">Otwórz ekran TV ↗<");
        assertThat(html).doesNotContain("action=\"/dj/polls/1/tv\"", "action=\"/dj/polls/2/tv\"", "📺");
        assertThat(html.indexOf(">Pytanie<")).as("the question's choice first").isLessThan(html.indexOf(">Piosenki<"));
        DashboardPageRenderTest.assertNothingInline(html);
        write("polls.html", html);
    }

    @Test
    void theResultsFragment_isTheRowsAndTheTotal() throws IOException {
        ConcurrentModel model = new ConcurrentModel();
        LocaleContextHolder.setLocale(PL);
        String view = controller(Plans.off()).results(3L, PARTY, model, user("owner"), new MockHttpSession());
        String html = process(view, model.asMap()).strip();
        assertThat(html).startsWith("<ul").contains(">Tak<", ">58%<", "(7)", "s2p-poll-lead", ">Głosy: 12<").doesNotContain("<form");
        write("polls-results.html", html);
        // a few guests later: what polls.js puts in place
        when(polls.results(asked)).thenReturn(new PollService.Results(asked, List.of(new PollService.Row(0, "Tak", 9, 45, false),
                new PollService.Row(1, "Nie", 11, 55, true)), 20));
        ConcurrentModel later = new ConcurrentModel();
        controller(Plans.off()).results(3L, PARTY, later, user("owner"), new MockHttpSession());
        write("polls-results-next.html", process(view, later.asMap()).strip());
    }

    @Test
    void withoutPro_theOrganiserSeesTheOffer_noFormAndNoAsk_butMayEndAndDelete() throws IOException {
        String html = render(Plans.enforced(), Map.of());
        assertThat(html).contains("data-pro-offer").doesNotContain("id=\"pollNewForm\"", "action=\"/dj/polls/2/ask\"");
        assertThat(html).contains("action=\"/dj/polls/3/end\"", "action=\"/dj/polls/1/delete\"");
        write("polls-free.html", html);
    }

    @Test
    void theToast_saysWhatTheFormDid() throws IOException {
        assertThat(render(Plans.off(), Map.of("pollDone", "asked"))).contains("id=\"pollDone\"", "Pytanie zadane — goście już je widzą.");
        String refused = render(Plans.off(), Map.of("pollDone", "too_many"));
        assertThat(refused).contains("s2p-done-toast-warning", "Masz już 30 pytań");
        write("polls-done.html", refused);
    }

    @Test
    void askingWithNoAnswerTyped_isYesOrNo_inTheDjsLanguage_andOneAnswerIsRefused() {
        DjPollsController controller = controller(Plans.off());
        RedirectAttributesModelMap flash = new RedirectAttributesModelMap();
        assertThat(controller.create(PARTY, "Disco polo?", List.of("", " ", "", ""), false, null, true, user("owner"), new MockHttpSession(), flash, PL))
                .isEqualTo("redirect:/dj/polls?party=POLL1");
        verify(polls).create(PARTY, "Disco polo?", List.of("Tak", "Nie"), false, null, true);
        assertThat(flash.getFlashAttributes().get("pollDone")).isEqualTo("asked");

        RedirectAttributesModelMap refused = new RedirectAttributesModelMap();
        controller.create(PARTY, "Disco polo?", List.of("Tak", "", "", ""), false, null, false, user("owner"), new MockHttpSession(), refused, PL);
        assertThat(refused.getFlashAttributes().get("pollDone")).isEqualTo("invalid");
        controller.create(PARTY, "   ", List.of(), false, null, false, user("owner"), new MockHttpSession(), refused, PL);
        verify(polls, never()).create(eq(PARTY), anyString(), eq(List.of("Tak")), anyBoolean(), any(), anyBoolean());
    }

    /**
     * The words changed, in the question's own card (no page load, nothing on the screen moves): "Edytuj" on one saved for later — a
     * folded form filled with its words that saves the changes; "Popraw jako nowe" on one asked now or before — a new question's
     * form with its words, the old one keeps its votes. Each form's fields have ids of their own.
     */
    @Test
    void aSavedQuestion_isEditedInItsCard_andAnAskedOne_isCorrectedAsANewOne() throws IOException {
        String page = render(Plans.off(), Map.of());
        String saved = card(page, 2);
        assertThat(saved).contains("<details class=\"s2p-poll-change\"", ">Edytuj</summary>", "action=\"/dj/polls/2/edit\"",
                "id=\"poll2EditQuestionInput\"", "value=\"Kto pierwszy na parkiet?\"", "value=\"Ania\"", "value=\"Kuba\"",
                ">Zapisz zmiany<", "type=\"reset\"", "data-poll-change-close", ">Anuluj<")
                .doesNotContain("Popraw jako nowe", "name=\"ask\"", "<details class=\"s2p-poll-change\" open");
        String asked = card(page, 3);
        assertThat(asked).contains(">Popraw jako nowe</summary>", "Nowe pytanie z treścią poprzedniego", "action=\"/dj/polls/create\"",
                "id=\"poll3CopyQuestionInput\"", "value=\"Disco polo — tak czy nie?\"", "value=\"Tak\"", ">Zadaj teraz<",
                ">Zapisz na później<", ">Anuluj<").doesNotContain("/dj/polls/3/edit", ">Edytuj<");
        assertThat(card(page, 1)).as("ended: its results kept for later, as before").contains(">Popraw jako nowe</summary>",
                "value=\"Tak jak jest\"").containsPattern("<option value=\"true\" selected");
        assertThat(page).as("the page's own form stays new").contains("id=\"pollNewForm\"", "id=\"pollQuestionInput\"")
                .doesNotContain("?edit=", "?copy=", "autofocus");
        assertThat(page).containsOnlyOnce("id=\"pollQuestionInput\"").containsOnlyOnce("id=\"poll2EditQuestionInput\"");
        DashboardPageRenderTest.assertNothingInline(page);

        // refused, the card's form is open again (the page audit's look at an open form, at every width)
        String reopened = render(Plans.off(), Map.of("pollDone", "invalid", "pollEditOpen", 2L));
        assertThat(card(reopened, 2)).contains("<details class=\"s2p-poll-change\" open");
        write("polls-edit.html", reopened);
        // without Pro: nothing to change
        assertThat(render(Plans.enforced(), Map.of())).doesNotContain("s2p-poll-change\"");
    }

    /** One question's card of the page, by its id. */
    private static String card(String page, long id) {
        String from = page.substring(page.indexOf("data-poll-id=\"" + id + "\""));
        return from.substring(0, from.indexOf("</section>"));
    }

    @Test
    void savingTheChanges_editsTheQuestion_orSaysItWasAsked() {
        DjPollsController controller = controller(Plans.off());
        when(polls.edit(eq(PARTY), eq(2L), anyString(), anyList(), anyBoolean(), any())).thenReturn(PollService.Edited.EDITED);
        RedirectAttributesModelMap flash = new RedirectAttributesModelMap();
        assertThat(controller.edit(2L, PARTY, " Kto pierwszy? ", List.of("Ania", "", "Kuba", ""), true, null, user("owner"),
                new MockHttpSession(), flash, PL)).isEqualTo("redirect:/dj/polls?party=POLL1");
        verify(polls).edit(PARTY, 2L, "Kto pierwszy?", List.of("Ania", "Kuba"), true, null);
        assertThat(flash.getFlashAttributes().get("pollDone")).isEqualTo("edited");

        when(polls.edit(eq(PARTY), eq(3L), anyString(), anyList(), anyBoolean(), any())).thenReturn(PollService.Edited.ASKED_BEFORE);
        RedirectAttributesModelMap asked = new RedirectAttributesModelMap();
        controller.edit(3L, PARTY, "Disco polo?", List.of(), false, null, user("owner"), new MockHttpSession(), asked, PL);
        verify(polls).edit(PARTY, 3L, "Disco polo?", List.of("Tak", "Nie"), false, null);
        assertThat(asked.getFlashAttributes().get("pollDone")).isEqualTo("not_editable");

        when(polls.poll(PARTY, 2L)).thenReturn(Optional.of(saved));
        RedirectAttributesModelMap invalid = new RedirectAttributesModelMap();
        assertThat(controller.edit(2L, PARTY, "  ", List.of("Ania"), false, null, user("owner"), new MockHttpSession(), invalid, PL))
                .as("back where the DJ was").isEqualTo("redirect:/dj/polls?party=POLL1");
        assertThat(invalid.getFlashAttributes().get("pollDone")).isEqualTo("invalid");
        assertThat(invalid.getFlashAttributes().get("pollEditOpen")).as("its form open again").isEqualTo(2L);
        assertThat(asked.getFlashAttributes().get("pollEditOpen")).isEqualTo(3L);

        when(polls.edit(eq(PARTY), eq(99L), anyString(), anyList(), anyBoolean(), any())).thenReturn(PollService.Edited.NOT_FOUND);
        assertThatThrownBy(() -> controller.edit(99L, PARTY, "Disco polo?", List.of(), false, null, user("owner"), new MockHttpSession(),
                new RedirectAttributesModelMap(), PL)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test
    void theToast_saysTheQuestionCannotBeChangedOnceAsked() throws IOException {
        String html = render(Plans.off(), Map.of("pollDone", "not_editable"));
        assertThat(html).contains("s2p-done-toast-warning", "Tego pytania nie da się już zmienić, bo zostało zadane");
        assertThat(render(Plans.off(), Map.of("pollDone", "edited"))).contains(">Pytanie zmienione.<");
    }

    @Test
    void withoutPro_nothingIsMadeOrAsked() {
        DjPollsController controller = controller(Plans.enforced());
        assertThatThrownBy(() -> controller.create(PARTY, "Disco polo?", List.of(), false, null, true, user("owner"), new MockHttpSession(),
                new RedirectAttributesModelMap(), PL)).isInstanceOf(com.scan2play.service.PlanRequiredException.class);
        assertThatThrownBy(() -> controller.ask(2L, PARTY, user("owner"), new MockHttpSession(), new RedirectAttributesModelMap()))
                .isInstanceOf(com.scan2play.service.PlanRequiredException.class);
        assertThatThrownBy(() -> controller.edit(2L, PARTY, "Disco polo?", List.of(), false, null, user("owner"), new MockHttpSession(),
                new RedirectAttributesModelMap(), PL)).isInstanceOf(com.scan2play.service.PlanRequiredException.class);
        verify(polls, never()).edit(anyString(), org.mockito.ArgumentMatchers.anyLong(), anyString(), anyList(), anyBoolean(), any());
        verify(polls, never()).ask(anyString(), org.mockito.ArgumentMatchers.anyLong());
    }

    /**
     * "Zgadnij piosenkę" (V87): the field marked as the right answer is found again among the answers kept — the empty fields before
     * it left out —; none typed, the first is "Tak"; an empty field marked is refused, nothing made.
     */
    @Test
    void aGuessingGame_keepsTheMarkedAnswer_andAnEmptyOneMarkedIsRefused() {
        DjPollsController controller = controller(Plans.off());
        RedirectAttributesModelMap flash = new RedirectAttributesModelMap();
        controller.create(PARTY, "Co to za piosenka?", List.of("", "Wehikuł czasu", "", "Sen o Victorii"), true, 3, true, user("owner"),
                new MockHttpSession(), flash, PL);
        verify(polls).create(PARTY, "Co to za piosenka?", List.of("Wehikuł czasu", "Sen o Victorii"), true, 1, true);
        assertThat(flash.getFlashAttributes().get("pollDone")).isEqualTo("asked");

        controller.create(PARTY, "Czy to disco polo?", List.of("", "", "", ""), false, 0, false, user("owner"), new MockHttpSession(),
                new RedirectAttributesModelMap(), PL);
        verify(polls).create(PARTY, "Czy to disco polo?", List.of("Tak", "Nie"), false, 0, false);

        RedirectAttributesModelMap refused = new RedirectAttributesModelMap();
        controller.create(PARTY, "Co to za piosenka?", List.of("Wehikuł czasu", "Sen o Victorii", "", ""), false, 2, true, user("owner"),
                new MockHttpSession(), refused, PL);
        assertThat(refused.getFlashAttributes().get("pollDone")).isEqualTo("invalid_correct");
        verify(polls, org.mockito.Mockito.times(2)).create(anyString(), anyString(), anyList(), anyBoolean(), any(), anyBoolean());

        when(polls.edit(eq(PARTY), eq(2L), anyString(), anyList(), anyBoolean(), any())).thenReturn(PollService.Edited.EDITED);
        controller.edit(2L, PARTY, "Kto pierwszy?", List.of("Ania", "Kuba"), false, 1, user("owner"), new MockHttpSession(),
                new RedirectAttributesModelMap(), PL);
        verify(polls).edit(PARTY, 2L, "Kto pierwszy?", List.of("Ania", "Kuba"), false, 1);
    }

    /**
     * A guessing game on the DJ's page: marked as one, the right answer ✅ always (the DJ knows it), "Zakończ i pokaż odpowiedź" while
     * asked, no results' switch (its numbers come with the answer); its form has the right answer picked. Leaves
     * {@code polls-quiz.html} for the page audit.
     */
    @Test
    void aGuessingGame_onTheDjsPage_showsTheRightAnswer_andEndsWithIt() throws IOException {
        PollService.Poll quiz = TestPolls.quiz(TestPolls.asked(3, PARTY, "Co to za piosenka?", List.of("Wehikuł czasu", "Sen o Victorii"),
                12), 1);
        PollService.Poll savedQuiz = TestPolls.quiz(TestPolls.saved(2, PARTY, "A to?", List.of("Autobiografia", "Kryzysowa narzeczona")), 0);
        when(polls.pollsOf(PARTY)).thenReturn(List.of(quiz, savedQuiz));
        when(polls.results(quiz)).thenReturn(new PollService.Results(quiz, List.of(new PollService.Row(0, "Wehikuł czasu", 7, 58, true),
                new PollService.Row(1, "Sen o Victorii", 5, 42, false)), 12));
        when(polls.results(savedQuiz)).thenReturn(new PollService.Results(savedQuiz, List.of(), 0));
        String page = render(Plans.off(), Map.of());
        String asked = card(page, 3);
        assertThat(asked).contains("🎵 zgadywanka", "s2p-poll-correct", "✅ poprawna", "Zgadło 42% sali", ">Zakończ i pokaż odpowiedź<",
                "Zgadywanka: goście i TV zobaczą odpowiedź i wyniki, gdy zakończysz pytanie")
                .doesNotContain("/dj/polls/3/results\" method", "Pokaż wyniki (goście i TV)");
        assertThat(asked).as("its copy's form has the right answer picked")
                .containsPattern("<option value=\"1\" (data-label=\"Odpowiedź 2\" )?selected=\"selected\"( data-label=\"Odpowiedź 2\")?>Odpowiedź 2: Sen o Victorii</option>");
        String saved = card(page, 2);
        assertThat(saved).contains("🎵 zgadywanka", "s2p-poll-correct\">Autobiografia<", "Zgadywanka: goście zobaczą odpowiedź");
        assertThat(page).as("the new question's form: none picked").contains("id=\"pollCorrect\"")
                .containsPattern("id=\"pollCorrect\"[^>]*>\\s*<option value=\"\" selected=\"selected\">Brak — zwykłe pytanie</option>");
        DashboardPageRenderTest.assertNothingInline(page);
        write("polls-quiz.html", page);
    }

    /**
     * A guessing game that ended is not asked again — the room saw its answer and its votes stay —: its card has no "Zadaj ponownie",
     * and a form of an older page is refused; "Popraw jako nowe" makes a fresh one. An ordinary question that ended may be.
     */
    @Test
    void anEndedGuessingGame_isNotAskedAgain() throws IOException {
        PollService.Poll endedQuiz = TestPolls.quiz(TestPolls.ended(4, PARTY, "Co to było?", List.of("Bajm", "Perfect"), 9), 0);
        when(polls.pollsOf(PARTY)).thenReturn(List.of(endedQuiz, ended));
        when(polls.results(endedQuiz)).thenReturn(new PollService.Results(endedQuiz, List.of(new PollService.Row(0, "Bajm", 6, 67, true),
                new PollService.Row(1, "Perfect", 3, 33, false)), 9));
        String page = render(Plans.off(), Map.of());
        assertThat(card(page, 4)).doesNotContain("action=\"/dj/polls/4/ask\"", ">Zadaj ponownie<").contains(">Popraw jako nowe<");
        assertThat(card(page, 1)).contains("action=\"/dj/polls/1/ask\"", ">Zadaj ponownie<");

        when(polls.poll(PARTY, 4L)).thenReturn(Optional.of(endedQuiz));
        RedirectAttributesModelMap flash = new RedirectAttributesModelMap();
        controller(Plans.off()).ask(4L, PARTY, user("owner"), new MockHttpSession(), flash);
        assertThat(flash.getFlashAttributes().get("pollDone")).isEqualTo("quiz_ended");
        verify(polls, never()).ask(anyString(), org.mockito.ArgumentMatchers.anyLong());
        assertThat(render(Plans.off(), Map.of("pollDone", "quiz_ended"))).contains("s2p-done-toast-warning",
                "Ta zgadywanka już się zakończyła i goście znają odpowiedź");
    }
}
