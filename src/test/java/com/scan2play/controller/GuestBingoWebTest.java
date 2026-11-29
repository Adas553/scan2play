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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * "Bingo muzyczne" (V88) through the real web layer — security, Spring Session's filter (sessions in memory): a running game's card on
 * the party page, folded under the form's top, with the session it is drawn from; the card alone fetched again; a full card's code,
 * open; an ended game for a guest without a card shows none and makes no session; the TV's codes. Leaves {@code guest-bingo*.html} and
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
                .mapToObj(i -> new BingoService.Field(i, game.artists().get(i), i < ticked)).toList();
        return new BingoService.Card(game, fields, ticked, ticked == 9 ? 8 : ticked >= 3 ? 1 : 0, code, code == null ? null : Instant.now(),
                false);
    }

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
