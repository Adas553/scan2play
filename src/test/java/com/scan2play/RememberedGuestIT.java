package com.scan2play;

import com.scan2play.config.StayLoggedIn;
import com.scan2play.entity.DjAccountEntity;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.entity.SongRequestEntity;
import com.scan2play.model.VibeType;
import com.scan2play.repository.DjAccountRepository;
import com.scan2play.repository.PartySettingsRepository;
import com.scan2play.repository.SongRequestRepository;
import com.scan2play.service.BingoService;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A guest remembered for a day ({@code RememberedGuest}) on the application as it runs: Spring Session's sessions in the database,
 * Spring Boot's cookie serializer, the security filters. What the unit test cannot show: the session's own life written to
 * {@code SPRING_SESSION}, the same session's id in the longer cookie, and a login from it that is not a day long.
 */
class RememberedGuestIT extends PostgresIntegrationTest {

    private static final int USUAL = 30 * 60;
    private static final int DAY = 24 * 60 * 60;
    private static final String PASSWORD = "dobre-haslo-1";
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");

    @Autowired WebApplicationContext context;
    @Autowired PartySettingsRepository parties;
    @Autowired SongRequestRepository songs;
    @Autowired DjAccountRepository accounts;
    @Autowired BingoService bingo;
    @Autowired JdbcTemplate jdbc;

    private MockMvc mockMvc;
    private String party;
    private long song;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSessionRepositoryFilter", Filter.class),
                        context.getBean("springSecurityFilterChain", Filter.class))
                .build();
        party = newPartyCode('G');
        parties.saveAndFlush(PartySettingsEntity.builder().partyCode(party).ownerId("guest-" + party).active(true)
                .globalVibe(VibeType.ANY).build());
        song = songs.saveAndFlush(SongRequestEntity.builder().partyCode(party).songName("Artysta - Piosenka").style("ANY")
                .decision("accepted").votes(1).requestedAt(Instant.now()).build()).getId();
    }

    private MvcResult open(String address, Cookie session) throws Exception {
        var request = get(address).secure(true);
        return mockMvc.perform(session == null ? request : request.cookie(session)).andExpect(status().isOk()).andReturn();
    }

    private static String token(MvcResult page) throws Exception {
        Matcher csrf = CSRF.matcher(page.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(csrf.find()).as("the form's token").isTrue();
        return csrf.group(1);
    }

    private MockHttpServletResponse vote(Cookie session, String token) throws Exception {
        return mockMvc.perform(post("/p/" + party + "/vote").secure(true).cookie(session).param("_csrf", token)
                .param("id", String.valueOf(song)).header("X-Requested-With", "fetch")).andExpect(status().isOk()).andReturn().getResponse();
    }

    /** How long the session of this cookie lives without a request, as the database keeps it — its expiry said by the same number. */
    private int life(Cookie session) {
        String id = new String(Base64.getDecoder().decode(session.getValue()), StandardCharsets.UTF_8);
        return jdbc.queryForObject("SELECT max_inactive_interval FROM spring_session WHERE session_id = ? "
                + "AND expiry_time - last_access_time = max_inactive_interval * 1000::bigint", Integer.class, id);
    }

    private static List<String> cookies(MockHttpServletResponse response) {
        return response.getHeaders("Set-Cookie").stream().filter(header -> header.startsWith("SESSION=")).toList();
    }

    /** A cookie's attributes but its life. */
    private static String attributes(String cookie) {
        return cookie.replaceAll("; (Max-Age|Expires)=[^;]*", "");
    }

    @Test
    void aVote_makesTheSessionADayLong_theSameOne_andEachVisitStartsTheDayAgain() throws Exception {
        MvcResult page = open("/p/" + party, null);
        Cookie session = page.getResponse().getCookie("SESSION");
        String first = cookies(page.getResponse()).getFirst();
        assertThat(life(session)).as("who only opened the page").isEqualTo(USUAL);
        assertThat(first).doesNotContain("Max-Age");

        MockHttpServletResponse voted = vote(session, token(page));

        assertThat(life(session)).isEqualTo(DAY);
        assertThat(cookies(voted)).singleElement().asString().contains("Max-Age=" + DAY);
        assertThat(attributes(cookies(voted).getFirst())).as("the same session, the same attributes").isEqualTo(attributes(first));

        MvcResult back = open("/p/" + party, session);
        assertThat(life(session)).isEqualTo(DAY);
        assertThat(cookies(back.getResponse())).singleElement().asString().contains("Max-Age=" + DAY);
        vote(session, token(back));
        assertThat(songs.findById(song).orElseThrow().getVotes()).as("one guest, one vote").isEqualTo(2);
    }

    @Test
    void aBingoCard_isADayLongFromTheFirstLook_itsCookieFromTheSecond() throws Exception {
        assertThat(bingo.start(party, List.of("Wilki", "Dżem", "Perfect", "Lady Pank", "Kygo", "Dua Lipa", "Sanah", "Daft Punk", "ABBA",
                "Queen", "Shakira", "Bajm"))).isEqualTo(BingoService.Started.STARTED);

        MockHttpServletResponse first = open("/p/" + party, null).getResponse();
        Cookie session = first.getCookie("SESSION");

        assertThat(life(session)).isEqualTo(DAY);
        assertThat(cookies(first)).singleElement().asString().doesNotContain("Max-Age");
        assertThat(cookies(open("/p/" + party + "/bingo", session).getResponse())).singleElement().asString().contains("Max-Age=" + DAY);
    }

    /** A login in a remembered guest's browser — a club's shared computer — is the usual one, gone with the browser. */
    @Test
    void aLoginFromARememberedSession_isNotADayLong() throws Exception {
        MvcResult page = open("/p/" + party, null);
        Cookie guest = page.getResponse().getCookie("SESSION");
        vote(guest, token(page));

        MockHttpServletResponse loggedIn = logIn(guest, false);

        assertThat(life(loggedIn.getCookie("SESSION"))).isEqualTo(USUAL);
        assertThat(cookies(loggedIn)).singleElement().asString().doesNotContain("Max-Age", "Expires");
    }

    /** A DJ's 👍 at a party's page changes nothing of their login: the usual one stays usual, the 14 days' one stays 14 days. */
    @Test
    void aDjsVote_leavesTheLoginAsItWas() throws Exception {
        for (boolean stay : new boolean[]{false, true}) {
            Cookie dj = logIn(null, stay).getCookie("SESSION");
            int before = life(dj);
            assertThat(before).isEqualTo(stay ? (int) StayLoggedIn.LONG.toSeconds() : USUAL);

            MockHttpServletResponse voted = vote(dj, token(open("/p/" + party, dj)));

            assertThat(life(dj)).isEqualTo(before);
            assertThat(cookies(voted)).isEmpty();
        }
    }

    private MockHttpServletResponse logIn(Cookie session, boolean stay) throws Exception {
        String email = "guest-" + UUID.randomUUID() + "@example.com";
        accounts.saveAndFlush(DjAccountEntity.builder().email(email)
                .passwordHash(PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(PASSWORD))
                .createdAt(Instant.now()).emailVerifiedAt(Instant.now()).build());
        MvcResult page = open("/login", session);
        Cookie mine = session != null ? session : page.getResponse().getCookie("SESSION");
        var login = post("/login/password").secure(true).cookie(mine).param("_csrf", token(page)).param("email", email)
                .param("password", PASSWORD);
        if (stay) {
            login.param(StayLoggedIn.PARAMETER, "true");
        }
        return mockMvc.perform(login).andExpect(redirectedUrl("/dj/dashboard")).andReturn().getResponse();
    }
}
