package com.scan2play.controller;

import com.scan2play.config.SecurityConfig;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Production, 2026-10-18 (#118): the staff's invitation form moved to the end of the landing page, and a first visit — no session —
 * got the page cut off after 8 KB. The form's CSRF token is kept in the session, which Spring Session can make only before the
 * response is committed; the server had sent the first 8 KB by the time the form was rendered ("Cannot create a session after the
 * response has been committed"). Here with Spring Session's filter (sessions in memory, as the JDBC ones in production) and the
 * mock response's buffer: the whole page, its form and its footer.
 */
@WebMvcTest(HomeController.class)
@Import({SecurityConfig.class, com.scan2play.service.PlansOffConfig.class, LandingPageSessionWebTest.Sessions.class})
class LandingPageSessionWebTest {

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
    private com.scan2play.service.SiteCounter siteCounter;

    @Test
    void aFirstVisit_getsTheWholeLandingPage_withTheInvitationFormAndTheFooter() throws Exception {
        MvcResult result = mockMvc.perform(get("/").header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn();
        assertThat(result.getResolvedException()).isNull();
        String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(result.getResponse().getContentAsByteArray().length).as("longer than the 8 KB it was cut at").isGreaterThan(8192);
        assertThat(html).contains("id=\"staffLoginForm\"", "<footer", "</html>");
    }

    /**
     * "Wpisz kod imprezy" at the top of the page, before the DJs' own lines; back with a code that led to no party, the field holds
     * it and a note says why — with O / 0, I / 1 in it, that its other readings were tried too. What is no code never reaches the
     * page: a link's {@code ?partyCode=} cannot write its own words there.
     */
    @Test
    void theGuestsCodeForm_isFirst_andSaysWhyACodeLedNowhere() throws Exception {
        String html = page("/");
        assertThat(html.indexOf("id=\"guestCode\"")).as("before the title").isPositive().isLessThan(html.indexOf("s2p-landing-title"));
        assertThat(html).containsPattern("<form [^>]*action=\"/p\"[^>]*method=\"get\"[^>]*id=\"guestCode\"")
                .contains("Jesteś gościem? Wpisz kod imprezy", "name=\"code\"", "autocapitalize=\"characters\"")
                .doesNotContain("id=\"guestCodeNote\"");

        assertThat(page("/?partyCode=x7q2z")).contains("value=\"X7Q2Z\"", "id=\"guestCodeNote\"",
                "Nie ma imprezy z kodem X7Q2Z. Sprawdź go").doesNotContain("po zamianie");
        assertThat(page("/?partyCode=7KO2Z")).contains("Nie ma imprezy z kodem 7KO2Z — także po zamianie O na 0 i I na 1");
        assertThat(page("/?partyCode=7KO2ZQ")).as("longer than a party's code: no other reading tried")
                .contains("Nie ma imprezy z kodem 7KO2ZQ. Sprawdź go").doesNotContain("po zamianie");
        assertThat(page("/?partyCode=Zadzwo%C5%84+pod+123")).contains("Kod imprezy to litery i cyfry")
                .doesNotContain("Zadzwoń", "pod 123");
    }

    /** A guest sent back by "Wpisz kod imprezy" is no new visitor of the landing page: only the first visit is counted. */
    @Test
    void aGuestSentBackWithACode_isNotCountedAgain() throws Exception {
        page("/?partyCode=X7Q2Z");
        verify(siteCounter, never()).countVisit(any(), any());
        page("/");
        verify(siteCounter).countVisit(any(), any());
    }

    private String page(String url) throws Exception {
        MvcResult result = mockMvc.perform(get(url).header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getHeaders("Set-Cookie")).as("no session cookie").noneMatch(cookie -> cookie.startsWith("SESSION="));
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /**
     * The review of 2026-10-21, S2: the landing page made a session — a row in {@code spring_session} for 30 minutes — for every
     * visitor, crawlers and monitors too, only for the CSRF token of its invitation form. That form is a GET now: no token, no session.
     */
    @Test
    void aFirstVisit_makesNoSession() throws Exception {
        MvcResult result = mockMvc.perform(get("/").header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getHeaders("Set-Cookie")).as("no session cookie")
                .noneMatch(cookie -> cookie.startsWith("SESSION="));
        String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("method=\"get\" class=\"mt-3\" id=\"staffLoginForm\"").doesNotContain("name=\"_csrf\"");
    }
}
