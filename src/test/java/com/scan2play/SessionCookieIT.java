package com.scan2play;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.VibeType;
import com.scan2play.repository.PartySettingsRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The session cookie as the running app sends it — the embedded Tomcat, where Spring Boot builds the cookie serializer from
 * {@code server.servlet.session.cookie.*}; a MockMvc test builds it from the mock servlet context instead and sees none of them.
 * Over plain http, as a proxy's lost {@code X-Forwarded-Proto} would look: {@code Secure} must not depend on the request.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "GOOGLE_AI_API_KEY=it-dummy",
        "GOOGLE_CLIENT_ID=it-dummy",
        "GOOGLE_CLIENT_SECRET=it-dummy"
})
class SessionCookieIT extends PostgresIntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    PartySettingsRepository parties;

    @Test
    void theLoginPagesSessionCookie_isSecure_httpOnly_andLax() throws Exception {
        HttpResponse<Void> page = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/login")).GET().build(),
                HttpResponse.BodyHandlers.discarding());

        assertThat(page.statusCode()).isEqualTo(200);
        String cookie = page.headers().allValues("Set-Cookie").stream().filter(header -> header.startsWith("SESSION="))
                .findFirst().orElseThrow();
        assertThat(cookie).contains("; Secure", "; HttpOnly", "; SameSite=Lax", "; Path=/").doesNotContain("Max-Age", "Expires");
    }

    /** The cookie of a guest remembered for a day ({@code RememberedGuest}) is written apart from the session's making: as safe as it. */
    @Test
    void aRememberedGuestsCookie_isAsSafe_andLastsADay() throws Exception {
        String party = newPartyCode('C');
        parties.saveAndFlush(PartySettingsEntity.builder().partyCode(party).ownerId("cookie-" + party).active(true)
                .globalVibe(VibeType.ANY).build());
        HttpClient browser = HttpClient.newHttpClient();
        URI page = URI.create("http://localhost:" + port + "/p/" + party);
        HttpResponse<String> opened = browser.send(HttpRequest.newBuilder(page).GET().build(), HttpResponse.BodyHandlers.ofString());
        String session = sessionCookie(opened).replaceFirst(";.*", "");
        Matcher token = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(opened.body());
        assertThat(token.find()).as("the form's token").isTrue();

        HttpResponse<String> voted = browser.send(HttpRequest.newBuilder(URI.create(page + "/vote")).header("Cookie", session)
                .header("X-Requested-With", "fetch").header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString("id=1&_csrf=" + URLEncoder.encode(token.group(1), StandardCharsets.UTF_8)))
                .build(), HttpResponse.BodyHandlers.ofString());

        assertThat(voted.statusCode()).isEqualTo(200);
        assertThat(sessionCookie(voted)).startsWith(session + ";")
                .contains("; Secure", "; HttpOnly", "; SameSite=Lax", "; Path=/", "; Max-Age=86400");
    }

    private static String sessionCookie(HttpResponse<?> response) {
        return response.headers().allValues("Set-Cookie").stream().filter(header -> header.startsWith("SESSION=")).findFirst().orElseThrow();
    }
}
