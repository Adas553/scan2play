package com.scan2play.controller;

import com.scan2play.config.SecurityConfig;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.repository.PartySettingsRepository;
import com.scan2play.service.EventPlanService;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.GuestWishService;
import com.scan2play.service.WishCheck;
import com.scan2play.service.WishService;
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
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The guests' page of "Życzenia przed imprezą" (V68) on a first visit — no session yet — through Spring Session's filter (sessions in
 * memory, as the JDBC ones in production) and the mock response's buffer: the whole page, its form with the CSRF token and its
 * footer. The trap of the landing page (2026-10-18): the token is kept in the session, which can be made only before the response is
 * committed, and the page was cut after 8 KB.
 */
@WebMvcTest(WishController.class)
@Import({SecurityConfig.class, com.scan2play.service.PlansOffConfig.class, GuestRequestLimiter.class, GuestWishService.class,
        WishPageSessionWebTest.Sessions.class})
class WishPageSessionWebTest {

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

    @MockitoBean
    private WishService wishService;
    @MockitoBean
    private WishCheck wishCheck;
    @MockitoBean
    private EventPlanService eventPlanService;
    @MockitoBean
    private PartySettingsRepository partySettingsRepository;
    @MockitoBean
    private com.scan2play.service.SiteCounter siteCounter;

    @Test
    void aFirstVisit_getsTheWholePage_withTheFormsTokenAndTheFooter() throws Exception {
        com.scan2play.service.RememberedChoices.of(wishService);
        WishService.Event event = WishWebTest.event(false);
        when(wishService.byToken(event.token())).thenReturn(Optional.of(event));
        when(partySettingsRepository.findByPartyCode("WSH01")).thenReturn(Optional.of(
                PartySettingsEntity.builder().partyCode("WSH01").ownerId("owner").active(false).djName("DJ Koko").build()));

        MvcResult result = mockMvc.perform(get("/w/" + event.token()).header("Accept-Language", "pl-PL"))
                .andExpect(status().isOk()).andReturn();
        assertThat(result.getResolvedException()).isNull();
        String html = WishWebTest.html(result);
        WishWebTest.csrf(html);
        assertThat(html).contains("id=\"wishForm\"", "<footer", "</html>");
    }

    /**
     * An event full of wishes whose guests vote (V94): no field, so the first form — the first token, the session — is in the list far
     * down the page, and the page must still come whole; so must the list fetched alone.
     */
    @Test
    void aFirstVisit_toAFullEventWithTheGuestsList_getsTheWholePage() throws Exception {
        com.scan2play.service.RememberedChoices.of(wishService);
        WishService.Event one = WishWebTest.event(false);
        WishService.Event event = new WishService.Event(one.id(), "WSH01", one.token(), one.name(), one.date(), false, WishService.MAX_WISHES,
                one.createdAt(), one.theme(), WishService.PER_GUEST, true);
        when(wishService.byToken(event.token())).thenReturn(Optional.of(event));
        when(eventPlanService.blockedSongs(event.id())).thenReturn(com.scan2play.util.SongList.of(null));
        when(wishService.shown(event.id())).thenReturn(java.util.stream.IntStream.range(0, 300).mapToObj(i ->
                new WishService.Shown(i, "Artysta - Piosenka " + i, 1)).toList());
        when(partySettingsRepository.findByPartyCode("WSH01")).thenReturn(Optional.of(
                PartySettingsEntity.builder().partyCode("WSH01").ownerId("owner").active(false).djName("DJ Koko").build()));

        for (String path : new String[]{"", "/songs", "/songs/more"}) {
            MvcResult result = mockMvc.perform(get("/w/" + event.token() + path)).andExpect(status().isOk()).andReturn();
            assertThat(result.getResolvedException()).as(path).isNull();
            String html = WishWebTest.html(result);
            WishWebTest.csrf(html);
            assertThat(html).as(path).contains(path.isEmpty() ? "</html>" : path.equals("/songs") ? "id=\"moreRequests\"" : "Piosenka 299");
            assertThat(html).doesNotContain("id=\"wishForm\"");
        }
    }
}
