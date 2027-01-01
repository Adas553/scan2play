package com.scan2play.config;

import com.scan2play.controller.ViewAttributes;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.http.server.PathContainer;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.util.pattern.PathPatternParser;

import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Whose session is a day long, and when its cookie gets the day too. With the sessions' store: {@code RememberedGuestIT}. */
class RememberedGuestTest {

    private static final int USUAL = 30 * 60;
    private static final int DAY = 24 * 60 * 60;

    private boolean madeByThisPage;
    /** The mock request marks its session as an old one at once: whether it is new is said here. */
    private final MockHttpSession session = new MockHttpSession() {
        @Override
        public boolean isNew() {
            return madeByThisPage;
        }
    };
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private RememberedGuest rememberedGuest;

    @BeforeEach
    void setUp() {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        beans.registerSingleton("cookieSerializer", new DefaultCookieSerializer());
        rememberedGuest = new RememberedGuest(beans.getBeanProvider(CookieSerializer.class));
        session.setMaxInactiveInterval(USUAL);
    }

    private MockHttpServletRequest request(String method) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/p/ABC12");
        request.setSession(session);
        return request;
    }

    private static ModelAndView page(String attribute) {
        return new ModelAndView("index", Map.of(attribute, "x"));
    }

    @Test
    void whoSendsAForm_isRememberedForADay_cookieToo() {
        assertThat(rememberedGuest.preHandle(request("POST"), response, this)).isTrue();

        assertThat(session.getMaxInactiveInterval()).isEqualTo(DAY);
        assertThat(response.getHeaders("Set-Cookie")).singleElement().asString().startsWith("SESSION=").contains("Max-Age=" + DAY);
    }

    @Test
    void whoOnlyLooks_keepsTheUsualSession() {
        rememberedGuest.preHandle(request("GET"), response, this);
        rememberedGuest.postHandle(request("GET"), response, this, page(ViewAttributes.GUEST_QUEUE));

        assertThat(session.getMaxInactiveInterval()).isEqualTo(USUAL);
        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
    }

    @Test
    void aRememberedGuestsVisit_startsTheDayOfTheCookieAgain() {
        session.setMaxInactiveInterval(DAY);

        rememberedGuest.preHandle(request("GET"), response, this);

        assertThat(response.getHeaders("Set-Cookie")).singleElement().asString().contains("Max-Age=" + DAY);
    }

    @Test
    void aVisitorWithoutASession_getsNone() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/p/ABC12");

        rememberedGuest.preHandle(request, response, this);
        rememberedGuest.postHandle(request, response, this, null);

        assertThat(request.getSession(false)).isNull();
    }

    /** The card drawn at the first look: the session made by this very page gets its cookie from Spring Session, after ours. */
    @Test
    void aBingoCard_isRemembered_theNewSessionsCookieLeftToSpringSession() {
        madeByThisPage = true;

        rememberedGuest.postHandle(request("GET"), response, this, page(ViewAttributes.BINGO_CARD));

        assertThat(session.getMaxInactiveInterval()).isEqualTo(DAY);
        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
    }

    /** A DJ trying their own party's page: neither longer nor shorter, and the login's cookie still ends with the browser. */
    @Test
    void aPersonLoggedIn_isLeftAsTheyAre() {
        MockHttpServletRequest request = request("POST");
        request.setUserPrincipal(() -> "dj");

        rememberedGuest.preHandle(request, response, this);
        rememberedGuest.postHandle(request, response, this, page(ViewAttributes.BINGO_CARD));

        assertThat(session.getMaxInactiveInterval()).isEqualTo(USUAL);
        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
    }

    @Test
    void theSecondPassOfASongRequest_writesNoSecondCookie() {
        MockHttpServletRequest request = request("POST");
        request.setDispatcherType(DispatcherType.ASYNC);

        rememberedGuest.preHandle(request, response, this);

        assertThat(response.getHeaders("Set-Cookie")).isEmpty();
    }

    /** The logo is kept by shared caches ({@code Cache-Control: public}): a session's cookie in it would be everyone's. */
    @Test
    void theLogoTheTvAndTheKiosk_areNotAmongItsPages() {
        assertThat(matches("/p/ABC12")).isTrue();
        assertThat(matches("/p/ABC12/vote")).isTrue();
        for (String other : new String[]{"/p/ABC12/logo.png", "/p/ABC12/tv", "/p/ABC12/played", "/k/token", "/k/token/vote", "/w/token"}) {
            assertThat(matches(other)).as(other).isFalse();
        }
    }

    private static boolean matches(String path) {
        return Arrays.stream(RememberedGuest.PAGES).anyMatch(page -> PathPatternParser.defaultInstance.parse(page)
                .matches(PathContainer.parsePath(path)));
    }
}
