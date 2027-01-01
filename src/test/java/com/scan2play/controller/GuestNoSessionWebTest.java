package com.scan2play.controller;

import com.scan2play.config.SecurityConfig;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.service.GuestQueueService;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.GuestSessionService;
import com.scan2play.service.GuestVoteService;
import com.scan2play.service.PartySettingsQueryService;
import com.scan2play.service.SongEvaluationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The review of 2026-10-14, W3: every {@code GET /p/{anything}} made a session — a row in PostgreSQL ({@code spring_session}) for 30
 * minutes — because the controller asked for an {@code HttpSession}; a script without cookies could fill the database with
 * random codes. A code that is no party, and a party that has ended, now make none. The page of an open party still needs one: its
 * form carries the CSRF token, which lives in the session.
 */
@WebMvcTest(GuestController.class)
@Import({PollView.class, BingoView.class, SecurityConfig.class, com.scan2play.service.PlansOffConfig.class,
        com.scan2play.service.PartySchedulesConfig.class, com.scan2play.service.GuestRequestService.class})
class GuestNoSessionWebTest {

    @Autowired
    private MockMvc mockMvc;

    /** The night's set (V83): none kept, unless a test gives one. */
    @MockitoBean
    private com.scan2play.service.DeckSetService deckSetService;
    /** "Pytanie do gości" (V74): no question asked here (an empty Optional, the mock's default). */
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
        doThrow(new IllegalArgumentException("no such party")).when(partySettingsQueryService).getSettings(anyString());
        doReturn(PartySettingsEntity.builder().partyCode("ENDED").active(false).build())
                .when(partySettingsQueryService).getSettings("ENDED");
    }

    private static void noSession(MvcResult result) {
        assertThat(result.getRequest().getSession(false)).as("a session was made").isNull();
    }

    /** "Ten kod imprezy nie istnieje" (the error page's 404), not the landing page for DJs (the review of 2026-10-21, C3). */
    @Test
    void aCodeThatIsNoParty_isA404_withoutASession() throws Exception {
        noSession(mockMvc.perform(get("/p/X7Q2Z")).andExpect(status().isNotFound()).andReturn());
    }

    /**
     * "Jesteś gościem? Wpisz kod imprezy" (the landing page): the code a guest typed — any case, the whole link pasted — leads to its
     * party's page; one that is no party, or no code, back to the landing page with it. A GET for anyone, and never a session.
     */
    @Test
    void aTypedCode_leadsToItsParty_withoutASession() throws Exception {
        noSession(mockMvc.perform(get("/p").param("code", " ended ")).andExpect(redirectedUrl("/p/ENDED")).andReturn());
        noSession(mockMvc.perform(get("/p").param("code", "https://www.scan2play.com.pl/p/ended"))
                .andExpect(redirectedUrl("/p/ENDED")).andReturn());
    }

    @Test
    void aTypedCodeThatIsNoParty_goesBackToTheLandingPage_withIt() throws Exception {
        noSession(mockMvc.perform(get("/p").param("code", "x7q2z")).andExpect(redirectedUrl("/?partyCode=X7Q2Z#guestCode")).andReturn());
        // what cannot be a code is not carried back: nothing of a link's text is written into the page
        noSession(mockMvc.perform(get("/p").param("code", "<b>hi</b>")).andExpect(redirectedUrl("/?partyCode=#guestCode")).andReturn());
        noSession(mockMvc.perform(get("/p")).andExpect(redirectedUrl("/")).andReturn());   // an address cut short
    }

    /**
     * An older code with O / 0 or I / 1 in it, copied by eye the other way round: the one party it reads as is where the guest
     * meant to go; none (or two) — back to the landing page.
     */
    @Test
    void aTypedCodeWithALookalikeMixedUp_leadsToTheOnePartyItReadsAs() throws Exception {
        doReturn(Optional.of("AB1O2")).when(partySettingsQueryService).lookalikeParty("ABIO2");
        noSession(mockMvc.perform(get("/p").param("code", "abio2")).andExpect(redirectedUrl("/p/AB1O2")).andReturn());
        noSession(mockMvc.perform(get("/p").param("code", "abi02")).andExpect(redirectedUrl("/?partyCode=ABI02#guestCode")).andReturn());
    }

    /** A code typed into the address on a phone comes in lower case: the codes are capitals — one redirect, no session. */
    @Test
    void aCodeInLowerCase_isRedirectedToItsCapitals() throws Exception {
        noSession(mockMvc.perform(get("/p/ended")).andExpect(redirectedUrl("/p/ENDED")).andReturn());
        noSession(mockMvc.perform(get("/p/x7q2z")).andExpect(redirectedUrl("/p/X7Q2Z")).andReturn());
        noSession(mockMvc.perform(get("/p/X7Q2Z")).andExpect(status().isNotFound()).andReturn());
        // the address's query goes along (the language); one a redirect would read otherwise ("{x}", another site) does not
        noSession(mockMvc.perform(get("/p/ended?lang=en")).andExpect(redirectedUrl("/p/ENDED?lang=en")).andReturn());
        noSession(mockMvc.perform(get("/p/ended").with(request -> {
            request.setQueryString("x={lang}");
            return request;
        })).andExpect(redirectedUrl("/p/ENDED")).andReturn());
        noSession(mockMvc.perform(get("/p/ended?next=//evil.example")).andExpect(redirectedUrl("/p/ENDED")).andReturn());
    }

    @Test
    void theListOfACodeThatIsNoParty_isA404_withoutASession() throws Exception {
        noSession(mockMvc.perform(get("/p/X7Q2Z/queue")).andExpect(status().isNotFound()).andReturn());
        noSession(mockMvc.perform(get("/p/X7Q2Z/queue/more")).andExpect(status().isNotFound()).andReturn());
    }

    /**
     * The guest's page was open longer than the session lives (30 minutes): the form's CSRF token is gone with it. The request comes
     * back to the party's page with what the guest typed — the song and the dedication — and a note, not to the error page "403"
     * with the song lost (review 2026-10-14; the dedication: review 2026-10-21, U3).
     */
    @Test
    void aRequestFromAPageOpenTooLong_comesBackToTheParty_withItsText() throws Exception {
        MvcResult result = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/p/ABC12/request")
                        .param("songName", "Wilki - Baśka").param("dedication", "  dla Ani\nna 18-stkę ")
                        .param("_csrf", "a-token-of-an-old-session").header("Accept-Language", "pl-PL"))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl("/p/ABC12"))
                .andReturn();

        // what the party's page gets on its next load (the flash of the new session)
        @SuppressWarnings("unchecked")
        java.util.List<org.springframework.web.servlet.FlashMap> flashes = (java.util.List<org.springframework.web.servlet.FlashMap>)
                result.getRequest().getSession().getAttribute(
                        org.springframework.web.servlet.support.SessionFlashMapManager.class.getName() + ".FLASH_MAPS");
        assertThat(flashes).singleElement().satisfies(flash -> {
            assertThat(flash.getTargetRequestPath()).isEqualTo("/p/ABC12");
            assertThat(flash.get("lastRequest")).isEqualTo("Wilki - Baśka");
            // the dedication too (review 2026-10-21, U3: "dla Ani na 18-stkę" was lost), one line as the page's field takes it
            assertThat(flash.get("lastDedication")).isEqualTo("dla Ani na 18-stkę");
            assertThat((String) flash.get("errorMessage")).contains("wyślij prośbę jeszcze raz");
        });

        // anything else without its token is refused as before
        mockMvc.perform(post("/p/ABC12/anything").param("id", "7")).andExpect(status().isForbidden());
    }

    /**
     * The answer to a request stands at the form's own address: a guest whose phone opened that tab again asked for it with a GET and got
     * a 405. It leads to the party's page; what is no code is a 404, never a redirect to somewhere else.
     */
    @Test
    void theRequestsAddressOpened_leadsToThePartysPage_withoutASession() throws Exception {
        noSession(mockMvc.perform(get("/p/ABC12/request")).andExpect(redirectedUrl("/p/ABC12")).andReturn());
        noSession(mockMvc.perform(get("/p/abc12/request")).andExpect(redirectedUrl("/p/ABC12")).andReturn());
        mockMvc.perform(get("/p/{code}/request", "{x}")).andExpect(status().isNotFound());
        mockMvc.perform(get("/p/a-code-far-too-long/request")).andExpect(status().isNotFound());
    }

    @Test
    void aPartyThatHasEnded_saysSo_withoutASession() throws Exception {
        noSession(mockMvc.perform(get("/p/ENDED")).andExpect(status().isOk()).andReturn());
    }

    /** The footer's "Polski · English" (LanguageSwitchAdvice, the owner 2026-10-18): this page in each language, the one shown marked. */
    @Test
    void theFooter_switchesTheLanguage_ofThisPage() throws Exception {
        MvcResult result = mockMvc.perform(get("/p/ENDED").header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn();
        noSession(result);
        String html = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(html).contains("id=\"langSwitch\"", "href=\"/p/ENDED?lang=pl\"", "href=\"/p/ENDED?lang=en\"", ">Polski<", ">English<");
        assertThat(html).containsPattern("<a [^>]*href=\"/p/ENDED\\?lang=pl\"[^>]*aria-current=\"true\"")
                .doesNotContainPattern("<a [^>]*href=\"/p/ENDED\\?lang=en\"[^>]*aria-current");
    }

    /**
     * "Which of these does the DJ have" (V58): asked as the guest types, so never a session; a code that is no party, or a party with
     * nothing to tell, a 404; otherwise the true / false of each song, in their order.
     */
    /** "Co to było?" (V83): a 404 for a code that is no party; the DJ's last songs for one — never a session, even on a phone. */
    @Test
    void whatWasThat_isAnsweredWithoutASession_orA404() throws Exception {
        noSession(mockMvc.perform(get("/p/X7Q2Z/played")).andExpect(status().isNotFound()).andReturn());

        doReturn(PartySettingsEntity.builder().partyCode("OPEN1").active(true).build()).when(partySettingsQueryService).getSettings("OPEN1");
        doReturn(java.util.List.of(new com.scan2play.service.DeckSetService.SetSong(java.time.Instant.parse("2026-11-27T20:30:00Z"),
                "Wilki", "Baśka", "VirtualDJ"))).when(deckSetService).lastPlayed(org.mockito.ArgumentMatchers.eq("OPEN1"),
                org.mockito.ArgumentMatchers.any());
        MvcResult list = mockMvc.perform(get("/p/OPEN1/played")).andExpect(status().isOk()).andReturn();
        noSession(list);
        assertThat(list.getResponse().getContentAsString()).contains("id=\"playedSongs\"", "Wilki - Baśka", ">21:30<")
                .doesNotContain("_csrf");
    }

    @Test
    void theLibrarysHints_areAnsweredWithoutASession_orA404() throws Exception {
        noSession(mockMvc.perform(get("/p/X7Q2Z/library/has").param("song", "Wilki - Baśka")).andExpect(status().isNotFound()).andReturn());
        noSession(mockMvc.perform(get("/p/ENDED/library/has").param("song", "Wilki - Baśka")).andExpect(status().isNotFound()).andReturn());

        PartySettingsEntity open = PartySettingsEntity.builder().partyCode("OPEN1").active(true).build();
        doReturn(open).when(partySettingsQueryService).getSettings("OPEN1");
        doReturn(true).when(libraryHintService).on(open);
        doReturn(java.util.List.of(true, false)).when(libraryHintService).have("OPEN1", java.util.List.of("Wilki - Baśka", "ABBA - SOS"));
        doReturn(true).when(libraryHintService).mayAsk(org.mockito.ArgumentMatchers.eq("OPEN1"), org.mockito.ArgumentMatchers.any());
        MvcResult answer = mockMvc.perform(get("/p/OPEN1/library/has").param("song", "Wilki - Baśka", "ABBA - SOS"))
                .andExpect(status().isOk()).andReturn();
        noSession(answer);
        assertThat(answer.getResponse().getContentAsString()).isEqualTo("[true,false]");
        // one suggestion with a comma in its name is one song, not a list
        doReturn(java.util.List.of(true)).when(libraryHintService).have("OPEN1", java.util.List.of("Earth, Wind & Fire - September"));
        assertThat(mockMvc.perform(get("/p/OPEN1/library/has").param("song", "Earth, Wind & Fire - September"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).isEqualTo("[true]");

        // the address asked too often this minute: a 429, the library not looked at — the suggestions go unmarked
        doReturn(false).when(libraryHintService).mayAsk(org.mockito.ArgumentMatchers.eq("OPEN1"), org.mockito.ArgumentMatchers.any());
        noSession(mockMvc.perform(get("/p/OPEN1/library/has").param("song", "Wilki - Baśka")).andExpect(status().isTooManyRequests())
                .andReturn());
        org.mockito.Mockito.verify(libraryHintService, org.mockito.Mockito.times(2)).have(org.mockito.ArgumentMatchers.eq("OPEN1"),
                org.mockito.ArgumentMatchers.any());
    }
}
