package com.scan2play.controller;

import com.scan2play.config.SecurityConfig;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.service.GuestQueueService;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.GuestSessionService;
import com.scan2play.service.GuestVoteService;
import com.scan2play.service.PartySettingsQueryService;
import com.scan2play.service.PollService;
import com.scan2play.service.TestPolls;
import com.scan2play.service.QrCodeService;
import com.scan2play.service.SongEvaluationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.session.MapSession;
import org.springframework.session.MapSessionRepository;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "Pytanie do gości" (V74) through the real web layer — security, CSRF, Spring Session's filter (sessions in memory, as the JDBC ones in
 * production) and the mock response's buffer: the question above the form on a first visit, with its form's token and the whole page;
 * on the page "the DJ is not taking requests" too — the DJ asked it alone —, which then makes the session its form needs; an answer
 * without a login, back as the card with the results; a vote without the token refused before anything is counted; the TV showing the
 * question in place of the list. Leaves {@code guest-poll*.html} and {@code tv-poll.html} in {@code target/browser-harness/} for the
 * browser tests.
 */
@WebMvcTest({GuestController.class, GuestPollController.class, TvScreenController.class})
@Import({PollView.class, BingoView.class, SecurityConfig.class, com.scan2play.service.PlansOffConfig.class,
        com.scan2play.service.PartySchedulesConfig.class, com.scan2play.service.GuestRequestService.class, GuestPollWebTest.Sessions.class,
        com.scan2play.service.NowPlayingService.class})
class GuestPollWebTest {

    private static final String PARTY = "ABC12";
    private static final String ENDED = "END12";
    private static final Path OUT = Path.of("target", "browser-harness");

    @TestConfiguration
    static class Sessions {
        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE + 50)
        SessionRepositoryFilter<MapSession> springSessionRepositoryFilter() {
            return new SessionRepositoryFilter<>(new MapSessionRepository(new ConcurrentHashMap<>()));
        }
    }

    @Autowired
    private MockMvc mockMvc;

    /** The night's set (V83): none kept. */
    @MockitoBean
    private com.scan2play.service.DeckSetService deckSetService;
    @MockitoBean
    private PollService pollService;
    @MockitoBean
    private com.scan2play.service.BingoService bingoService;
    @MockitoBean
    private com.scan2play.service.LibraryHintService libraryHintService;
    @MockitoBean
    private com.scan2play.service.SiteCounter siteCounter;
    @MockitoBean
    private SongEvaluationService songEvaluationService;
    @MockitoBean
    private GuestQueueService guestQueueService;
    @MockitoBean
    private PartySettingsQueryService partySettingsQueryService;
    @MockitoBean
    private GuestSessionService guestSessionService;
    @MockitoBean
    private GuestRequestLimiter guestRequestLimiter;
    @MockitoBean
    private GuestVoteService guestVoteService;
    @MockitoBean
    private QrCodeService qrCodeService;

    private final PollService.Poll asked = TestPolls.asked(5, PARTY, "Disco polo — tak czy nie?", List.of("Tak", "Nie", "Tylko jedna"),
            12);
    private final PollService.Results results = new PollService.Results(asked, List.of(new PollService.Row(0, "Tak", 7, 58, true),
            new PollService.Row(1, "Nie", 4, 33, false), new PollService.Row(2, "Tylko jedna", 1, 8, false)), 12);

    @BeforeEach
    void setUp() {
        when(partySettingsQueryService.getSettings(PARTY)).thenReturn(PartySettingsEntity.builder().partyCode(PARTY).active(true)
                .globalVibe(com.scan2play.model.VibeType.ANY).build());
        when(partySettingsQueryService.getSettings(ENDED)).thenReturn(PartySettingsEntity.builder().partyCode(ENDED).active(false).build());
        when(guestQueueService.view(anyString(), any(), any()))
                .thenReturn(new GuestQueueService.GuestQueue(List.of(), List.of(), Set.of(), null, 0, Set.of()));
        when(guestQueueService.mostWanted(anyString())).thenReturn(List.of());
        when(guestRequestLimiter.clientIp(any())).thenReturn("203.0.113.7");
        when(guestRequestLimiter.tryAcquirePollAnswer(anyString(), anyString())).thenReturn(Optional.empty());
        when(pollService.shown(PARTY)).thenReturn(Optional.of(asked));
        when(pollService.results(asked)).thenReturn(results);
    }

    private static void write(String name, String html) throws IOException {
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve(name), html, StandardCharsets.UTF_8);
    }

    private static String csrfToken(String html) {
        Matcher token = Pattern.compile("id=\"pollForm\"[^>]*>\\s*<input type=\"hidden\" name=\"_csrf\" value=\"([^\"]+)\"").matcher(html);
        assertThat(token.find()).as("the question's form carries the CSRF token").isTrue();
        return token.group(1);
    }

    @Test
    void aFirstVisit_seesTheQuestionAboveTheForm_withItsToken_andTheWholePage() throws Exception {
        MvcResult result = mockMvc.perform(get("/p/" + PARTY).header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn();
        assertThat(result.getResolvedException()).isNull();
        String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("id=\"guestPoll\"", ">🗳 Pytanie od DJ-a<", ">Disco polo — tak czy nie?<",
                "action=\"/p/ABC12/poll/5\"", "name=\"choice\" value=\"0\"", ">Tak<", ">Tylko jedna<", "/js/guest-poll.js", "</html>");
        csrfToken(html);
        assertThat(html.indexOf("id=\"guestPoll\"")).as("above the request form").isLessThan(html.indexOf("id=\"requestForm\""));
        assertThat(html).as("no results before the guest answers").doesNotContain("s2p-poll-bar");
        assertThat(result.getResponse().getHeaders("Set-Cookie")).anyMatch(cookie -> cookie.startsWith("SESSION="));
        write("guest-poll.html", html);
    }

    @Test
    void aGuestWhoAnswered_seesTheResults_withTheirAnswerMarked_andMayChangeIt() throws Exception {
        when(pollService.choiceOf(eq(5L), anyString())).thenReturn(Optional.of(1));
        String html = mockMvc.perform(get("/p/" + PARTY).header("Accept-Language", "pl-PL")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("s2p-poll-bar", "value=\"58\"", ">58%<", "(7)", ">Głosy: 12<", "✓ Twoja", "id=\"pollChangeForm\"",
                ">Zmień odpowiedź:<").doesNotContain("id=\"pollForm\"");
        // the other answers to change one's mind, not the one given
        String change = html.substring(html.indexOf("id=\"pollChangeForm\""));
        change = change.substring(0, change.indexOf("</form>"));
        assertThat(change).contains("value=\"0\"", "value=\"2\"").doesNotContain("value=\"1\"");
        // folded to one line on the page: the question and the guest's answer — the request field stays near the top
        assertThat(html).contains("id=\"pollFold\"", ">Twoja: Nie<").doesNotContain("id=\"pollFold\" open");
        write("guest-poll-answered.html", html);
    }

    @Test
    void anEndedQuestion_showsItsResultsToEveryone_withNoForm() throws Exception {
        PollService.Poll ended = TestPolls.ended(5, PARTY, asked.question(), asked.answers(), 12);
        when(pollService.shown(PARTY)).thenReturn(Optional.of(ended));
        when(pollService.results(ended)).thenReturn(new PollService.Results(ended, results.rows(), 12));
        String html = mockMvc.perform(get("/p/" + PARTY + "/poll").header("Accept-Language", "pl-PL")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(html.strip()).startsWith("<section id=\"guestPoll\"");
        assertThat(html).contains(">🗳 Wyniki pytania<", ">58%<", "Pytanie zakończone.").doesNotContain("<form");
        write("guest-poll-card-ended.html", html);
    }

    @Test
    void nothingAsked_leavesAnEmptyHiddenPlace_andMakesNoSession() throws Exception {
        when(pollService.shown(PARTY)).thenReturn(Optional.empty());
        MvcResult result = mockMvc.perform(get("/p/" + PARTY + "/poll")).andExpect(status().isOk()).andReturn();
        String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("id=\"guestPoll\"", "hidden", "data-url=\"/p/ABC12/poll\"").doesNotContain("<form");
        assertThat(result.getResponse().getHeaders("Set-Cookie")).noneMatch(cookie -> cookie.startsWith("SESSION="));
    }

    /** The DJ closed the requests to ask the room alone: the question on "DJ nie przyjmuje teraz próśb", with the session its form needs. */
    @Test
    void thePageOfAClosedParty_asksTheQuestion_andMakesTheSessionItsFormNeeds() throws Exception {
        PollService.Poll endedParty = TestPolls.asked(6, ENDED, "Kto pierwszy na parkiet?", List.of("Ania", "Kuba"), 0);
        when(pollService.shown(ENDED)).thenReturn(Optional.of(endedParty));
        when(pollService.results(endedParty)).thenReturn(new PollService.Results(endedParty, List.of(), 0));
        MvcResult result = mockMvc.perform(get("/p/" + ENDED).header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn();
        assertThat(result.getResolvedException()).isNull();
        String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("id=\"partyEndedTitle\"", ">Kto pierwszy na parkiet?<", "action=\"/p/END12/poll/6\"", "/js/guest-poll.js",
                "<footer", "</html>");
        csrfToken(html);
        assertThat(result.getResponse().getHeaders("Set-Cookie")).anyMatch(cookie -> cookie.startsWith("SESSION="));
        write("guest-poll-ended.html", html);
    }

    @Test
    void anAnswer_needsNoLogin_andComesBackAsTheCardWithTheResults() throws Exception {
        MvcResult page = mockMvc.perform(get("/p/" + PARTY)).andReturn();
        Cookie session = page.getResponse().getCookie("SESSION");
        assertThat(session).isNotNull();
        String token = csrfToken(page.getResponse().getContentAsString(StandardCharsets.UTF_8));
        when(pollService.vote(eq(PARTY), eq(5L), anyString(), eq(2))).thenReturn(PollService.Voted.VOTED);
        when(pollService.choiceOf(eq(5L), anyString())).thenReturn(Optional.of(2));

        String card = mockMvc.perform(post("/p/" + PARTY + "/poll/5").cookie(session).param("choice", "2").param("_csrf", token)
                        .header("X-Requested-With", "fetch").header("Accept-Language", "pl-PL"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(card.strip()).startsWith("<section id=\"guestPoll\"");
        assertThat(card).contains("s2p-poll-bar", "✓ Twoja", "open").doesNotContain("id=\"pollNote\"");
        assertThat(card).as("unfolded right after the answer").containsPattern("id=\"pollFold\"[^>]*open");
        verify(pollService).vote(eq(PARTY), eq(5L), anyString(), eq(2));
        verify(guestRequestLimiter).tryAcquirePollAnswer("203.0.113.7", PARTY);
        verify(guestRequestLimiter, never()).tryAcquireVote(anyString(), anyString());
        write("guest-poll-answer.html", card);
    }

    @Test
    void anAnswerToAnEndedQuestion_saysSo() throws Exception {
        MvcResult page = mockMvc.perform(get("/p/" + PARTY)).andReturn();
        String token = csrfToken(page.getResponse().getContentAsString(StandardCharsets.UTF_8));
        when(pollService.vote(anyString(), anyLong(), anyString(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(PollService.Voted.NOT_ASKED);
        String card = mockMvc.perform(post("/p/" + PARTY + "/poll/5").cookie(page.getResponse().getCookie("SESSION")).param("choice", "0")
                        .param("_csrf", token).header("X-Requested-With", "fetch").header("Accept-Language", "pl-PL"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(card).contains("id=\"pollNote\"", "To pytanie jest już zakończone.");

        when(pollService.vote(anyString(), anyLong(), anyString(), org.mockito.ArgumentMatchers.anyInt())).thenReturn(PollService.Voted.INVALID);
        String invalid = mockMvc.perform(post("/p/" + PARTY + "/poll/5").cookie(page.getResponse().getCookie("SESSION")).param("choice", "9")
                        .param("_csrf", token).header("X-Requested-With", "fetch").header("Accept-Language", "pl-PL"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(invalid).as("an answer the question has not: not \"ended\"").contains("Tej odpowiedzi nie ma w pytaniu")
                .doesNotContain("To pytanie jest już zakończone.");
    }

    @Test
    void anAnswerWithoutTheToken_isRefused_beforeAnythingIsCounted() throws Exception {
        mockMvc.perform(post("/p/" + PARTY + "/poll/5").session(new MockHttpSession()).param("choice", "0")
                .header("X-Requested-With", "fetch")).andExpect(status().is3xxRedirection());
        verify(pollService, never()).vote(anyString(), anyLong(), anyString(), org.mockito.ArgumentMatchers.anyInt());
    }

    /** The DJ keeps the results for a game's end (V75): no number of an answer anywhere in the guest's card, only how many voted. */
    @Test
    void resultsKeptForLater_areNotInTheGuestsCard_onlyTheirAnswerAndHowManyVoted() throws Exception {
        PollService.Poll hidden = TestPolls.resultsHidden(TestPolls.asked(5, PARTY, "Kto pierwszy na parkiet?",
                List.of("Ania", "Kuba"), 23));
        when(pollService.shown(PARTY)).thenReturn(Optional.of(hidden));
        when(pollService.choiceOf(eq(5L), anyString())).thenReturn(Optional.of(1));
        String html = mockMvc.perform(get("/p/" + PARTY + "/poll").header("Accept-Language", "pl-PL")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains(">🗳 Pytanie od DJ-a<", "id=\"pollMineHidden\"", ">Kuba<", "✓ Twoja", "Wyniki pokaże DJ.", ">Głosy: 23<",
                "data-poll-refresh", "↻ Sprawdź wyniki", "id=\"pollChangeForm\"");
        assertThat(html).as("no share, no bar, no count of an answer").doesNotContain("%", "s2p-poll-bar", "s2p-poll-lead", "(7)");
        verify(pollService, never()).results(any());
        write("guest-poll-hidden.html", mockMvc.perform(get("/p/" + PARTY).header("Accept-Language", "pl-PL")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));

        String tv = mockMvc.perform(get("/p/" + PARTY + "/tv/list").param("lang", "pl")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(tv).contains(">Pytanie DJ-a<", "id=\"tvPollHidden\"", "Wyniki pokaże DJ", ">Głosy: 23<", ">Votes: 23<")
                .doesNotContain("%", "tv-poll-bar", "tv-poll-lead");
    }

    /** The DJ keeps the songs on the TV (V76): the screen shows the most wanted, the phones still the question. */
    @Test
    void aQuestionOffTheTv_leavesTheSongsOnTheScreen_andStaysOnThePhones() throws Exception {
        PollService.Poll offTv = TestPolls.offTv(asked);
        when(pollService.shown(PARTY)).thenReturn(Optional.of(offTv));
        when(pollService.results(offTv)).thenReturn(results);
        String tv = mockMvc.perform(get("/p/" + PARTY + "/tv/list").param("lang", "pl")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(tv).contains("Najczęściej wybierane").doesNotContain("Disco polo", "tv-poll");
        String card = mockMvc.perform(get("/p/" + PARTY + "/poll").header("Accept-Language", "pl-PL")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(card).contains(">Disco polo — tak czy nie?<", "id=\"pollForm\"");
    }

    @Test
    void theTv_showsTheQuestionWithItsResults_inPlaceOfTheList() throws Exception {
        String html = mockMvc.perform(get("/p/" + PARTY + "/tv/list").param("lang", "pl")).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html.strip()).startsWith("<section id=\"tvList\"");
        assertThat(html).contains(">Pytanie DJ-a<", ">The DJ asks<", ">Disco polo — tak czy nie?<", "Zeskanuj kod i odpowiedz na telefonie",
                "tv-poll-lead", ">58%<", "value=\"58\"", ">Głosy: 12<", ">Votes: 12<").doesNotContain("Najczęściej wybierane", "<form");
        assertThat(mockMvc.perform(get("/p/" + PARTY + "/tv/list")).andReturn().getResponse().getHeaders("Set-Cookie"))
                .as("the TV makes no session").noneMatch(cookie -> cookie.startsWith("SESSION="));
        when(qrCodeService.generateQrCodeBase64(anyString(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt()))
                .thenAnswer(call -> new QrCodeService().generateQrCodeBase64(call.getArgument(0), call.getArgument(1), call.getArgument(2)));
        write("tv-poll.html", mockMvc.perform(get("/p/" + PARTY + "/tv").param("lang", "pl")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));

        // the longest a DJ can type: the question's 120 characters and four answers of 40 (tv-poll-longest)
        PollService.Poll longest = TestPolls.asked(5, PARTY, ("Która piosenka ma zagrać jako ostatnia tej nocy, kiedy już wszyscy "
                + "zmęczeni, ale nikt nie chce iść do domu? ").repeat(2).substring(0, PollService.QUESTION_MAX),
                List.of("Pierwsza z długich odpowiedzi DJ-a, ta!!", "Druga odpowiedź, równie długa jak tamta!",
                        "Trzecia odpowiedź, by zająć całe miejsce", "Czwarta i ostatnia, też czterdzieści zn."), 40);
        when(pollService.shown(PARTY)).thenReturn(Optional.of(longest));
        when(pollService.results(longest)).thenReturn(new PollService.Results(longest, List.of(
                new PollService.Row(0, longest.answers().get(0), 10, 25, false), new PollService.Row(1, longest.answers().get(1), 15, 38, true),
                new PollService.Row(2, longest.answers().get(2), 5, 13, false), new PollService.Row(3, longest.answers().get(3), 10, 25, false)),
                40));
        write("tv-poll-long.html", mockMvc.perform(get("/p/" + PARTY + "/tv").param("lang", "pl")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
    }

    /**
     * "Zgadnij piosenkę" (V87) while it is asked: neither the right answer nor a number in the guest's card or the TV — not even in the
     * page's source (a guest would read it, a bar leading would give it away) —, only the guest's own answer and how many voted.
     */
    @Test
    void aGuessingGame_whileAsked_hidesTheRightAnswerAndTheNumbers_fromTheGuestsAndTheTv() throws Exception {
        PollService.Poll quiz = TestPolls.quiz(TestPolls.asked(5, PARTY, "Co to za piosenka?",
                List.of("Dżem - Wehikuł czasu", "Perfect - Autobiografia", "Lady Pank - Mniej niż zero"), 18), 0);
        when(pollService.shown(PARTY)).thenReturn(Optional.of(quiz));
        when(pollService.results(quiz)).thenReturn(new PollService.Results(quiz, List.of(new PollService.Row(0, quiz.answers().get(0), 11, 61, true),
                new PollService.Row(1, quiz.answers().get(1), 5, 28, false), new PollService.Row(2, quiz.answers().get(2), 2, 11, false)), 18));
        String first = mockMvc.perform(get("/p/" + PARTY + "/poll").header("Accept-Language", "pl-PL")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(first).contains(">🎵 Zgadnij!<", ">Co to za piosenka?<", "id=\"pollForm\"", ">Dżem - Wehikuł czasu<")
                .doesNotContain("poprawna", "s2p-poll-correct", "s2p-poll-bar", "%");

        when(pollService.choiceOf(eq(5L), anyString())).thenReturn(Optional.of(1));
        String answered = mockMvc.perform(get("/p/" + PARTY + "/poll").header("Accept-Language", "pl-PL")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(answered).contains(">Twoja: Perfect - Autobiografia<", "Odpowiedź pokaże DJ.", "↻ Sprawdź odpowiedź", ">Głosy: 18<",
                "id=\"pollChangeForm\"").doesNotContain("poprawna", "s2p-poll-correct", "s2p-poll-bar", "%", "Trafione", "Nie tym razem");
        verify(pollService, never()).results(any());

        String tv = mockMvc.perform(get("/p/" + PARTY + "/tv/list").param("lang", "pl")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(tv).contains(">Zgadnij!<", ">Guess!<", "Zeskanuj kod i odpowiedz na telefonie", "Odpowiedź pokaże DJ", ">Głosy: 18<")
                .doesNotContain("%", "tv-poll-bar", "tv-poll-lead", "tv-poll-correct", "✅");
        write("guest-poll-quiz.html", mockMvc.perform(get("/p/" + PARTY).header("Accept-Language", "pl-PL")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
    }

    /**
     * "Zgadnij piosenkę" (V87) once it ended: the right answer marked ✅ for everyone, whether the guest got it, and how much of the
     * room did — on the phone and on the TV (where the right answer, not the most picked one, stands out).
     */
    @Test
    void aGuessingGame_thatEnded_marksTheRightAnswer_andTellsTheGuestWhetherTheyGotIt() throws Exception {
        PollService.Poll quiz = TestPolls.quiz(TestPolls.ended(5, PARTY, "Co to za piosenka?",
                List.of("Dżem - Wehikuł czasu", "Perfect - Autobiografia", "Lady Pank - Mniej niż zero"), 18), 1);
        // the guest's session, made while the question was asked (they answered it then); an ended one makes none
        Cookie session = mockMvc.perform(get("/p/" + PARTY)).andReturn().getResponse().getCookie("SESSION");
        assertThat(session).isNotNull();
        when(pollService.shown(PARTY)).thenReturn(Optional.of(quiz));
        when(pollService.results(quiz)).thenReturn(new PollService.Results(quiz, List.of(new PollService.Row(0, quiz.answers().get(0), 11, 61, true),
                new PollService.Row(1, quiz.answers().get(1), 5, 28, false), new PollService.Row(2, quiz.answers().get(2), 2, 11, false)), 18));

        when(pollService.choiceOf(eq(5L), anyString())).thenReturn(Optional.of(1));
        String right = mockMvc.perform(get("/p/" + PARTY + "/poll").cookie(session).header("Accept-Language", "pl-PL")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(right).contains(">🎵 Odpowiedź<", "s2p-poll-right", ">✅ Trafione!<", "s2p-poll-correct", "✅ poprawna",
                ">Zgadło 28% sali<").doesNotContain("<form", "Nie tym razem");
        write("guest-poll-quiz-right.html", right);

        when(pollService.choiceOf(eq(5L), anyString())).thenReturn(Optional.of(0));
        String wrong = mockMvc.perform(get("/p/" + PARTY + "/poll").cookie(session).header("Accept-Language", "pl-PL")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(wrong).contains("s2p-poll-wrong", ">❌ Nie tym razem<", "✓ Twoja", "✅ poprawna").doesNotContain("Trafione");

        when(pollService.choiceOf(eq(5L), anyString())).thenReturn(Optional.empty());
        String none = mockMvc.perform(get("/p/" + PARTY + "/poll").cookie(session).header("Accept-Language", "pl-PL")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(none).contains(">Odpowiedź: Perfect - Autobiografia<").doesNotContain("Trafione", "Nie tym razem");

        String tv = mockMvc.perform(get("/p/" + PARTY + "/tv/list").param("lang", "pl")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(tv).contains(">Odpowiedź<", ">The answer<", "tv-poll-correct", "✅", ">Zgadło 28% sali<", ">28% got it right<")
                .doesNotContain("tv-poll-lead", "Zeskanuj kod i odpowiedz");
        when(qrCodeService.generateQrCodeBase64(anyString(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt()))
                .thenAnswer(call -> new QrCodeService().generateQrCodeBase64(call.getArgument(0), call.getArgument(1), call.getArgument(2)));
        write("tv-poll-quiz.html", mockMvc.perform(get("/p/" + PARTY + "/tv").param("lang", "pl")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
    }
}
