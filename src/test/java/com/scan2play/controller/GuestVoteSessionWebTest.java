package com.scan2play.controller;

import com.scan2play.config.SecurityConfig;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.entity.SongRequestEntity;
import com.scan2play.model.DjResponse;
import com.scan2play.service.GuestQueueService;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.GuestSessionService;
import com.scan2play.service.GuestVoteService;
import com.scan2play.service.PartySettingsQueryService;
import com.scan2play.service.SongEvaluationService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.session.MapSession;
import org.springframework.session.MapSessionRepository;
import org.springframework.session.Session;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A 👍 from a page whose token is not the session's, through Spring Session's filter (sessions in memory, as the JDBC ones in
 * production): refused, and with the token of the list fetched again — what guest-party.js does — counted once.
 */
@WebMvcTest(GuestController.class)
@Import({PollView.class, BingoView.class, SecurityConfig.class, com.scan2play.service.PlansOffConfig.class,
        com.scan2play.service.PartySchedulesConfig.class, com.scan2play.service.GuestRequestService.class,
        GuestVoteSessionWebTest.Sessions.class})
class GuestVoteSessionWebTest {

    private static final String PARTY = "ABC12";

    private static final Map<String, Session> SESSIONS = new ConcurrentHashMap<>();

    @TestConfiguration
    static class Sessions {
        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE + 50)
        SessionRepositoryFilter<MapSession> springSessionRepositoryFilter() {
            return new SessionRepositoryFilter<>(new MapSessionRepository(SESSIONS));
        }

        /** As Spring Boot's in the running app: the one {@code RememberedGuest} writes the longer cookie with. */
        @Bean
        CookieSerializer cookieSerializer() {
            return new DefaultCookieSerializer();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private com.scan2play.service.DeckSetService deckSetService;
    @MockitoBean
    private com.scan2play.service.PollService pollService;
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

    @BeforeEach
    void setUp() {
        when(partySettingsQueryService.getSettings(PARTY)).thenReturn(PartySettingsEntity.builder().partyCode(PARTY).active(true)
                .globalVibe(com.scan2play.model.VibeType.ANY).build());
        List<SongRequestEntity> songs = LongStream.rangeClosed(1, 5).mapToObj(id -> SongRequestEntity.builder().id(id).partyCode(PARTY)
                .songName("Artysta - Piosenka " + id).votes(2).build()).toList();
        when(guestQueueService.view(eq(PARTY), any(), any()))
                .thenReturn(new GuestQueueService.GuestQueue(songs, List.of(), Set.of(), null, 0, Set.of()));
        when(guestRequestLimiter.clientIp(any())).thenReturn("203.0.113.7");
        when(guestRequestLimiter.tryAcquireVote(anyString(), anyString())).thenReturn(Optional.empty());
        when(guestVoteService.vote(any(), eq(PARTY), eq(5L))).thenReturn(GuestVoteService.Result.COUNTED);
    }

    private static String token(MvcResult page) throws Exception {
        Matcher token = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(page.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(token.find()).as("a form with its token").isTrue();
        return token.group(1);
    }

    private ResultActions vote(Cookie session, String token) throws Exception {
        var request = post("/p/" + PARTY + "/vote").param("id", "5").param("on", "true").param("_csrf", token)
                .header("X-Requested-With", "fetch");
        return mockMvc.perform(session == null ? request : request.cookie(session));
    }

    /**
     * New Year's Eve: a phone back after an hour loaded the page twice within milliseconds. Each answer made a session of its own — the
     * page kept the token of one, the browser the cookie of the other, and every 👍 was a 403.
     */
    @Test
    void thePageLoadedTwiceAtOnce_aVoteIsRefused_andCountsWithTheTokenOfTheListFetchedAgain() throws Exception {
        MvcResult shown = mockMvc.perform(get("/p/" + PARTY)).andExpect(status().isOk()).andReturn();
        Cookie kept = mockMvc.perform(get("/p/" + PARTY)).andExpect(status().isOk()).andReturn().getResponse().getCookie("SESSION");

        vote(kept, token(shown)).andExpect(status().isForbidden());
        verify(guestVoteService, never()).vote(any(), anyString(), anyLong());

        String fresh = token(mockMvc.perform(get("/p/" + PARTY + "/queue").cookie(kept)).andExpect(status().isOk()).andReturn());
        vote(kept, fresh).andExpect(status().isOk());
        verify(guestVoteService, times(1)).vote(any(), eq(PARTY), eq(5L));
    }

    /** The session ran out (30 minutes): the list fetched again makes a new one — its cookie and its token in one answer. */
    @Test
    void theSessionGone_theListFetchedAgain_bringsANewOneWithItsToken() throws Exception {
        String old = token(mockMvc.perform(get("/p/" + PARTY)).andReturn());
        vote(null, old).andExpect(status().isForbidden());

        MvcResult list = mockMvc.perform(get("/p/" + PARTY + "/queue")).andExpect(status().isOk()).andReturn();
        assertThat(list.getResolvedException()).isNull();
        Cookie session = list.getResponse().getCookie("SESSION");
        assertThat(session).as("the new session's cookie").isNotNull();
        vote(session, token(list)).andExpect(status().isOk());
        verify(guestVoteService, times(1)).vote(any(), eq(PARTY), eq(5L));
    }

    /**
     * A song request waits for the AI in two passes of the filters: the session is a day long after both, its cookie written once, and
     * the page opened again is the same guest's.
     */
    @Test
    void aSongRequest_isRememberedForADay() throws Exception {
        when(guestSessionService.tryAcquire(any(), anyString(), any())).thenReturn(Optional.empty());
        when(guestRequestLimiter.tryAcquire(anyString(), anyString())).thenReturn(Optional.empty());
        when(songEvaluationService.evaluateAndSaveSong(anyString(), anyString(), any(), any(), any(), anyBoolean(), anyBoolean()))
                .thenReturn(new DjResponse("accepted", "OK", "Artysta - Piosenka", DjResponse.KIND_TITLE, 7L, 1, false, 7, null));
        MvcResult page = mockMvc.perform(get("/p/" + PARTY)).andReturn();
        Cookie session = page.getResponse().getCookie("SESSION");
        assertThat(life(session)).isEqualTo(Duration.ofMinutes(30));

        MvcResult sent = mockMvc.perform(post("/p/" + PARTY + "/request").cookie(session).param("_csrf", token(page))
                .param("songName", "Artysta - Piosenka")).andReturn();
        MvcResult answered = mockMvc.perform(asyncDispatch(sent)).andExpect(status().isOk()).andReturn();

        assertThat(life(session)).isEqualTo(Duration.ofDays(1));
        assertThat(answered.getResponse().getHeaders("Set-Cookie")).filteredOn(header -> header.startsWith("SESSION=")).singleElement()
                .asString().startsWith("SESSION=" + session.getValue() + ";").contains("Max-Age=86400");
    }

    private static Duration life(Cookie session) {
        return SESSIONS.get(new String(Base64.getDecoder().decode(session.getValue()), StandardCharsets.UTF_8)).getMaxInactiveInterval();
    }
}
