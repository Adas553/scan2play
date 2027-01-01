package com.scan2play.controller;

import com.scan2play.config.SecurityConfig;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.service.GuestQueueService;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.GuestSessionService;
import com.scan2play.service.GuestVoteService;
import com.scan2play.service.PartySettingsQueryService;
import com.scan2play.service.BingoService;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "Bingo muzyczne" (V88) through the real web layer — security, Spring Session's filter (sessions in memory): a running game's card on
 * the party page, folded under the form's top, with the session it is drawn from; the card alone fetched again; a full card's code,
 * open; "⇄ Wymień" of a field (V90) in the background, refused, limited, never without the form's token; an ended game for a guest
 * without a card shows none and makes no session; the TV's codes. Leaves {@code guest-bingo*.html} and
 * {@code tv-bingo.html} in {@code target/browser-harness/} for the browser tests.
 */
@WebMvcTest({GuestController.class, GuestBingoController.class, TvScreenController.class})
@Import({PollView.class, BingoView.class, SecurityConfig.class, com.scan2play.service.PlansOffConfig.class,
        com.scan2play.service.PartySchedulesConfig.class, com.scan2play.service.GuestRequestService.class, GuestBingoWebTest.Sessions.class,
        com.scan2play.service.NowPlayingService.class})
class GuestBingoWebTest {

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

    private final BingoService.Game game = new BingoService.Game(4, PARTY, java.util.stream.IntStream.range(0, 25)
            .mapToObj(i -> i == 3 ? "Kygo & Selena Gomez — the longest artist name of the list here" : "Artist " + i).toList(),
            Instant.now().minusSeconds(600), null, 120);

    private BingoService.Card card(int ticked, String code) {
        List<BingoService.Field> fields = java.util.stream.IntStream.range(0, 9)
                .mapToObj(i -> new BingoService.Field(i, game.artists().get(i), i < ticked, null)).toList();
        return new BingoService.Card(game, fields, ticked, ticked == 9 ? 8 : ticked >= 3 ? 1 : 0, code, code == null ? null : Instant.now(),
                false, BingoService.MAX_SWAPS);
    }

    /** A no-break space: "3 z 3" kept on one line. */
    private static final String NBSP = String.valueOf((char) 0xA0);

    @BeforeEach
    void setUp() {
        when(partySettingsQueryService.getSettings(PARTY)).thenReturn(PartySettingsEntity.builder().partyCode(PARTY).active(true)
                .globalVibe(com.scan2play.model.VibeType.ANY).build());
        when(partySettingsQueryService.getSettings(ENDED)).thenReturn(PartySettingsEntity.builder().partyCode(ENDED).active(false).build());
        when(guestQueueService.view(anyString(), any(), any()))
                .thenReturn(new GuestQueueService.GuestQueue(List.of(), List.of(), Set.of(), null, 0, Set.of()));
        when(guestQueueService.mostWanted(anyString())).thenReturn(List.of());
        when(guestRequestLimiter.clientIp(any())).thenReturn("203.0.113.7");
        when(guestRequestLimiter.tryAcquireBingoCard(anyString(), anyString())).thenReturn(Optional.empty());
        when(guestRequestLimiter.tryAcquireBingoSwap(anyString(), anyString())).thenReturn(Optional.empty());
        when(pollService.shown(anyString())).thenReturn(Optional.empty());
        when(bingoService.shown(PARTY)).thenReturn(Optional.of(game));
        when(bingoService.card(eq(game), anyString(), eq(true))).thenReturn(Optional.of(card(5, null)));
    }

    private static void write(String name, String html) throws IOException {
        Files.createDirectories(OUT);
        Files.writeString(OUT.resolve(name), html, StandardCharsets.UTF_8);
    }

    private String page(String path, Cookie... cookies) throws Exception {
        var request = get(path).header("Accept-Language", "pl-PL");
        if (cookies.length > 0) {
            request = request.cookie(cookies);
        }
        return mockMvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void aRunningGame_putsTheGuestsCardUnderTheQuestion_folded_withTheSessionItIsDrawnFrom() throws Exception {
        MvcResult result = mockMvc.perform(get("/p/" + PARTY).header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn();
        assertThat(result.getResolvedException()).isNull();
        String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("id=\"guestBingo\"", "🎱 Bingo muzyczne", "Zaznaczone: 5 z 9", "Linie: 1 z 8", "id=\"bingoGrid\"",
                ">Artist 0<", "s2p-bingo-ticked", "↻ Sprawdź kartę", "/js/guest-bingo.js", "data-url=\"/p/ABC12/bingo\"", "</html>")
                .doesNotContain("id=\"bingoFold\" open", "id=\"bingoWin\"");
        assertThat(html.indexOf("id=\"guestBingo\"")).as("above the request form").isLessThan(html.indexOf("id=\"requestForm\""));
        assertThat(result.getResponse().getHeaders("Set-Cookie")).anyMatch(cookie -> cookie.startsWith("SESSION="));
        verify(bingoService).card(eq(game), org.mockito.ArgumentMatchers.argThat(voter -> voter.matches("[0-9a-f]{32}")), eq(true));
        write("guest-bingo.html", html);
    }

    /** The cookie of the session the party page made: guest-bingo.js fetches the card with it. */
    private Cookie session() throws Exception {
        MvcResult result = mockMvc.perform(get("/p/" + PARTY).header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn();
        String value = result.getResponse().getHeaders("Set-Cookie").stream().filter(cookie -> cookie.startsWith("SESSION="))
                .findFirst().orElseThrow().split(";")[0].substring("SESSION=".length());
        return new Cookie("SESSION", value);
    }

    @Test
    void theCardAlone_isFetchedAgain_andAFullCard_isOpenWithItsCode() throws Exception {
        Cookie session = session();
        String card = page("/p/" + PARTY + "/bingo?open=true", session);
        assertThat(card.strip()).startsWith("<section id=\"guestBingo\"");
        assertThat(card).containsPattern("id=\"bingoFold\"[^>]*open");
        when(bingoService.card(eq(game), anyString(), eq(true))).thenReturn(Optional.of(card(9, "7K2")));
        String won = page("/p/" + PARTY + "/bingo", session);
        assertThat(won).contains("🎉 BINGO!", "id=\"bingoCode\"", ">7K2<", "Kod jest też na TV", "s2p-bingo-won")
                .containsPattern("id=\"bingoFold\"[^>]*open").doesNotContain("data-bingo-refresh");
        write("guest-bingo-card-won.html", won);
        write("guest-bingo-won.html", page("/p/" + PARTY));
    }

    private static String swapToken(String html) {
        Matcher token = Pattern.compile("id=\"bingoSwapForm\"[^>]*>\\s*<input type=\"hidden\" name=\"_csrf\" value=\"([^\"]+)\"").matcher(html);
        assertThat(token.find()).as("the swap form's token").isTrue();
        return token.group(1);
    }

    @Test
    void theSwapsList_offersTheArtistsPlayedAlreadyLast_soSaid() throws Exception {
        when(bingoService.plays(game)).thenReturn(java.util.Map.of(0, new BingoService.Play(Instant.now(), BingoService.Source.SET),
                20, new BingoService.Play(Instant.now(), BingoService.Source.DJ)));
        String html = page("/p/" + PARTY);
        String cells = html.substring(html.indexOf("id=\"bingoSwapCell\""), html.indexOf("</select>", html.indexOf("id=\"bingoSwapCell\"")));
        assertThat(cells).contains("<option value=\"20\">Artist 20 — już zagrane</option>")
                .as("the card's own artist played is no choice at all").doesNotContain("value=\"0\"");
        assertThat(cells.indexOf("value=\"20\"")).as("last").isGreaterThan(cells.indexOf("value=\"24\""));
        assertThat(cells).containsOnlyOnce("value=\"20\"");
    }

    @Test
    void aFullCardWithoutACode_offersNoSwap_andDoesNotSayTheSwapsAreUsed() throws Exception {
        when(bingoService.card(eq(game), anyString(), eq(true))).thenReturn(Optional.of(card(9, null)));
        String html = page("/p/" + PARTY);
        assertThat(html).contains("Zaznaczone: 9 z 9").as("the game's winners all given: no form, its swaps not used")
                .doesNotContain("id=\"bingoSwap\"", "data-bingo-position", "Wszystkie wymiany wykorzystane", "Pole, które jeszcze nie zagrało");
    }

    @Test
    void aRunningCard_offersASwap_forTheListsOtherArtists_andATapPicksTheField() throws Exception {
        String html = page("/p/" + PARTY);
        assertThat(html).contains("id=\"bingoSwap\"", ">⇄ Wymień wykonawcę · zostało 3" + NBSP + "z" + NBSP + "3<", "action=\"/p/ABC12/bingo/swap\"",
                "name=\"position\"", "<option value=\"0\" disabled=\"disabled\">Artist 0 ✅</option>", "<option value=\"5\">Artist 5</option>",
                "<option value=\"24\">Artist 24</option>", "Nowe pole liczy piosenki zagrane od 5 minut po wymianie", "Wymian na kartę: 3",
                "Pole, które jeszcze nie zagrało, możesz wymienić", "data-bingo-position=\"5\"", "data-bingo-position=\"8\"")
                .as("a ticked field is not swapped: no tap on it").doesNotContain("data-bingo-position=\"0\"", "data-bingo-position=\"4\"");
        String cells = html.substring(html.indexOf("id=\"bingoSwapCell\""), html.indexOf("</select>", html.indexOf("id=\"bingoSwapCell\"")));
        assertThat(cells).as("only the artists the card has not").contains("value=\"9\"", "value=\"24\"").doesNotContain("value=\"0\"", "value=\"8\"");
        swapToken(html);
    }

    @Test
    void aSwap_inTheBackground_bringsTheCardBackOpen_orSaysWhyNot() throws Exception {
        MvcResult page = mockMvc.perform(get("/p/" + PARTY).header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn();
        Cookie session = page.getResponse().getCookie("SESSION");
        String token = swapToken(page.getResponse().getContentAsString(StandardCharsets.UTF_8));
        when(bingoService.swap(eq(game), anyString(), eq(2), eq(12))).thenReturn(BingoService.Swapped.SWAPPED);
        List<BingoService.Field> fields = new java.util.ArrayList<>(card(5, null).fields());
        fields.set(2, new BingoService.Field(12, "Artist 12", false, Instant.parse("2026-11-29T21:10:00Z")));
        when(bingoService.card(eq(game), anyString(), eq(true))).thenReturn(Optional.of(new BingoService.Card(game, fields, 2, 0, null,
                null, false, BingoService.MAX_SWAPS - 1)));
        String card = mockMvc.perform(post("/p/" + PARTY + "/bingo/swap").cookie(session).header("X-Requested-With", "fetch")
                        .header("Accept-Language", "pl-PL").param("position", "2").param("cell", "12").param("_csrf", token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(card.strip()).startsWith("<section id=\"guestBingo\"");
        assertThat(card).containsPattern("id=\"bingoFold\"[^>]*open").contains(">Artist 12<", "⇄ liczy od 22:15", "zostało 2" + NBSP + "z" + NBSP + "3").doesNotContain("id=\"bingoNote\"");
        verify(bingoService).swap(eq(game), org.mockito.ArgumentMatchers.argThat(voter -> voter.matches("[0-9a-f]{32}")), eq(2), eq(12));
        write("guest-bingo-card-swapped.html", card);

        when(bingoService.swap(eq(game), anyString(), eq(2), eq(3))).thenReturn(BingoService.Swapped.INVALID);
        String refused = mockMvc.perform(post("/p/" + PARTY + "/bingo/swap").cookie(session).header("X-Requested-With", "fetch")
                        .header("Accept-Language", "pl-PL").param("position", "2").param("cell", "3").param("_csrf", token))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(refused).contains("id=\"bingoNote\"", "Tego wykonawcy nie da się wstawić");

        when(bingoService.swap(eq(game), anyString(), eq(1), eq(14))).thenReturn(BingoService.Swapped.TICKED);
        String ticked = mockMvc.perform(post("/p/" + PARTY + "/bingo/swap").cookie(session).header("X-Requested-With", "fetch")
                        .header("Accept-Language", "pl-PL").param("position", "1").param("cell", "14").param("_csrf", token))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(ticked).contains("id=\"bingoNote\"", "To pole już zagrało — nie da się go wymienić.");

        // without the script: back to the party page
        mockMvc.perform(post("/p/" + PARTY + "/bingo/swap").cookie(session).param("position", "2").param("cell", "12").param("_csrf", token))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/p/ABC12"));

        // the address's limit: nothing swapped
        when(guestRequestLimiter.tryAcquireBingoSwap(anyString(), anyString())).thenReturn(Optional.of(30L));
        String limited = mockMvc.perform(post("/p/" + PARTY + "/bingo/swap").cookie(session).header("X-Requested-With", "fetch")
                        .header("Accept-Language", "pl-PL").param("position", "4").param("cell", "20").param("_csrf", token))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(limited).contains("Za dużo wymian z tej sieci");
        verify(bingoService, never()).swap(any(), anyString(), eq(4), eq(20));
    }

    /**
     * A swap from a page open longer than the session: back to the party's page, in the background too — guest-bingo.js then loads the
     * page again. Never swapped with a new token: the new session has another card, the field and the artist picked are not on it.
     */
    @Test
    void aSwap_withoutTheFormsToken_orTheSession_swapsNothing_andBringsThePageBack() throws Exception {
        MvcResult page = mockMvc.perform(get("/p/" + PARTY)).andExpect(status().isOk()).andReturn();
        mockMvc.perform(post("/p/" + PARTY + "/bingo/swap").cookie(page.getResponse().getCookie("SESSION")).param("position", "0")
                .param("cell", "12")).andExpect(redirectedUrl("/p/" + PARTY));
        mockMvc.perform(post("/p/" + PARTY + "/bingo/swap").param("position", "0").param("cell", "12").header("X-Requested-With", "fetch")
                .param("_csrf", swapToken(page.getResponse().getContentAsString(StandardCharsets.UTF_8))))
                .andExpect(redirectedUrl("/p/" + PARTY));
        verify(bingoService, never()).swap(any(), anyString(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void aCardWithNoSwapsLeft_saysSo_andOffersNone() throws Exception {
        BingoService.Card used = card(5, null);
        when(bingoService.card(eq(game), anyString(), eq(true))).thenReturn(Optional.of(new BingoService.Card(game, used.fields(), 5, 1, null,
                null, false, 0)));
        assertThat(page("/p/" + PARTY)).contains("id=\"bingoSwapsUsed\"", "Wszystkie wymiany wykorzystane (3" + NBSP + "z" + NBSP + "3).")
                .doesNotContain("id=\"bingoSwap\"", "data-bingo-position")
                .as("the help says nothing of a swap none can make").doesNotContain("możesz wymienić");

        MvcResult page = mockMvc.perform(get("/p/" + PARTY).header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn();
        when(bingoService.card(eq(game), anyString(), eq(true))).thenReturn(Optional.of(card(5, null)));
        String token = swapToken(mockMvc.perform(get("/p/" + PARTY).cookie(page.getResponse().getCookie("SESSION")))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        when(bingoService.swap(eq(game), anyString(), eq(1), eq(15))).thenReturn(BingoService.Swapped.NONE_LEFT);
        String refused = mockMvc.perform(post("/p/" + PARTY + "/bingo/swap").cookie(page.getResponse().getCookie("SESSION"))
                        .header("X-Requested-With", "fetch").header("Accept-Language", "pl-PL").param("position", "1").param("cell", "15")
                        .param("_csrf", token))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(refused).contains("id=\"bingoNote\"", "Nie zostało już żadnych wymian na tej karcie.");
    }

    @Test
    void aWonCard_offersNoSwap() throws Exception {
        when(bingoService.card(eq(game), anyString(), eq(true))).thenReturn(Optional.of(card(9, "7K2")));
        assertThat(page("/p/" + PARTY)).contains("id=\"bingoCode\"").doesNotContain("id=\"bingoSwap\"", "data-bingo-position");
    }

    @Test
    void theCardAlone_withoutTheCookie_makesNeitherASessionNorACard() throws Exception {
        MvcResult result = mockMvc.perform(get("/p/" + PARTY + "/bingo")).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("id=\"guestBingo\"", "hidden")
                .doesNotContain("bingoGrid");
        assertThat(result.getResponse().getHeaders("Set-Cookie")).noneMatch(cookie -> cookie.startsWith("SESSION="));
        verify(bingoService, never()).card(any(), anyString(), org.mockito.ArgumentMatchers.anyBoolean());
        verify(guestRequestLimiter, never()).tryAcquireBingoCard(anyString(), anyString());
    }

    @Test
    void aGuestWithACard_spendsNoneOfTheAddressesLimit() throws Exception {
        when(bingoService.hasCard(eq(game), anyString())).thenReturn(true);
        when(guestRequestLimiter.tryAcquireBingoCard(anyString(), anyString())).thenReturn(Optional.of(30L));
        assertThat(page("/p/" + PARTY)).contains("id=\"bingoGrid\"");
        verify(guestRequestLimiter, never()).tryAcquireBingoCard(anyString(), anyString());
    }

    @Test
    void anEndedGame_withoutACard_showsNone_andMakesNoSession() throws Exception {
        BingoService.Game ended = new BingoService.Game(4, PARTY, game.artists(), game.startedAt(), Instant.now(), 120);
        when(bingoService.shown(PARTY)).thenReturn(Optional.of(ended));
        MvcResult result = mockMvc.perform(get("/p/" + PARTY + "/bingo")).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).contains("id=\"guestBingo\"", "hidden")
                .doesNotContain("bingoGrid");
        assertThat(result.getResponse().getHeaders("Set-Cookie")).noneMatch(cookie -> cookie.startsWith("SESSION="));
        verify(bingoService, never()).card(any(), anyString(), eq(true));
    }

    @Test
    void withoutAGame_thePageHasAHiddenPlace_andNoCardIsDrawn() throws Exception {
        when(bingoService.shown(PARTY)).thenReturn(Optional.empty());
        String html = page("/p/" + PARTY + "/bingo");
        assertThat(html).contains("id=\"guestBingo\"", "hidden").doesNotContain("bingoGrid");
        verify(bingoService, never()).card(any(), anyString(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    void theAddressesLimit_drawsNoNewCard() throws Exception {
        when(bingoService.hasCard(eq(game), anyString())).thenReturn(false);
        when(guestRequestLimiter.tryAcquireBingoCard(anyString(), anyString())).thenReturn(Optional.of(30L));
        when(bingoService.card(eq(game), anyString(), eq(false))).thenReturn(Optional.empty());
        String html = page("/p/" + PARTY);
        assertThat(html).doesNotContain("bingoGrid");
        verify(bingoService, never()).card(any(), anyString(), eq(true));
    }

    @Test
    void theTv_showsTheWinnersCodes_orThatTheGameIsOn() throws Exception {
        when(bingoService.codesOnTv(game)).thenReturn(List.of());
        String on = mockMvc.perform(get("/p/" + PARTY + "/tv/list").param("lang", "pl")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(on).contains("id=\"tvBingo\"", "Bingo trwa — Twoja karta jest na telefonie").doesNotContain("tvBingoWon");
        when(bingoService.codesOnTv(game)).thenReturn(List.of("7K2", "4QX"));
        String won = mockMvc.perform(get("/p/" + PARTY + "/tv/list").param("lang", "pl")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(won).contains("id=\"tvBingoWon\"", "Bingo! Podejdź do DJ-a:", "Bingo! Come to the DJ:", ">7K2<", ">4QX<")
                .doesNotContain("id=\"tvBingo\"");
        when(qrCodeService.generateQrCodeBase64(anyString(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyInt()))
                .thenAnswer(call -> new QrCodeService().generateQrCodeBase64(call.getArgument(0), call.getArgument(1), call.getArgument(2)));
        write("tv-bingo.html", mockMvc.perform(get("/p/" + PARTY + "/tv").param("lang", "pl")).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
    }
}
