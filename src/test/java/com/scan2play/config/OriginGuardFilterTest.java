package com.scan2play.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Railway answers our domain at its own address too, past Cloudflare — where a client may send any CF-Connecting-IP. With the secret
 * set only a request carrying Cloudflare's header reaches the app; Railway's healthcheck from inside still does; without the secret
 * (locally, the tests) nothing changes — unless a client-address header is trusted, then the app does not start.
 */
class OriginGuardFilterTest {

    private static final String SECRET = "s3cret-from-cloudflare";

    /** The status, and whether the request went on to the app. */
    private record Outcome(int status, boolean passed) {
    }

    private static Outcome send(String secret, MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        new OriginGuardFilter(secret, "").doFilter(request, response, chain);
        return new Outcome(response.getStatus(), chain.getRequest() != null);
    }

    private static MockHttpServletRequest get(String path, String header) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setServerName("www.scan2play.com.pl");
        if (header != null) {
            request.addHeader(OriginGuardFilter.HEADER, header);
        }
        return request;
    }

    @Test
    void throughCloudflare_theRequestGoesOn() throws Exception {
        assertThat(send(SECRET, get("/p/ABC12", SECRET))).isEqualTo(new Outcome(200, true));
    }

    @Test
    void pastCloudflare_withoutTheHeader_orAWrongOne_isRefused() throws Exception {
        assertThat(send(SECRET, get("/p/ABC12", null))).isEqualTo(new Outcome(403, false));
        assertThat(send(SECRET, get("/p/ABC12", "guess"))).isEqualTo(new Outcome(403, false));
        assertThat(send(SECRET, get("/p/ABC12", SECRET + "x"))).isEqualTo(new Outcome(403, false));
        MockHttpServletRequest post = new MockHttpServletRequest("POST", "/p/ABC12/request");
        post.addHeader("CF-Connecting-IP", "203.0.113.7");   // a made-up address: exactly what the guard is for
        assertThat(send(SECRET, post)).isEqualTo(new Outcome(403, false));
    }

    @Test
    void railwaysHealthcheck_fromInside_goesOn() throws Exception {
        assertThat(send(SECRET, healthcheck("GET", "/privacy"))).isEqualTo(new Outcome(200, true));
        MockHttpServletRequest withPort = healthcheck("GET", "/privacy");
        withPort.removeHeader("Host");
        withPort.addHeader("Host", OriginGuardFilter.RAILWAY_HEALTHCHECK_HOST + ":8080");
        assertThat(send(SECRET, withPort)).as("with a port").isEqualTo(new Outcome(200, true));
        assertThat(send(SECRET, healthcheck("POST", "/p/ABC12/request"))).as("only its GET").isEqualTo(new Outcome(403, false));
        assertThat(send(SECRET, healthcheck("GET", "/dj"))).as("only its path").isEqualTo(new Outcome(403, false));
        MockHttpServletRequest query = healthcheck("GET", "/privacy");
        query.setQueryString("x=1");
        assertThat(send(SECRET, query)).as("its path alone").isEqualTo(new Outcome(403, false));
    }

    /**
     * Past Cloudflare a client may name any server: with {@code server.forward-headers-strategy=FRAMEWORK} its
     * {@code X-Forwarded-Host} / {@code Forwarded} becomes the server's name — never the healthcheck's way in.
     */
    @Test
    void aForwardedHealthcheckHost_isNoWayIn() throws Exception {
        MockHttpServletRequest forwarded = get("/privacy", null);
        forwarded.setServerName(OriginGuardFilter.RAILWAY_HEALTHCHECK_HOST);   // as ForwardedHeaderFilter would leave it
        forwarded.addHeader("Host", "scan2play-production.up.railway.app");
        forwarded.addHeader("X-Forwarded-Host", OriginGuardFilter.RAILWAY_HEALTHCHECK_HOST);
        assertThat(send(SECRET, forwarded)).isEqualTo(new Outcome(403, false));
    }

    private static MockHttpServletRequest healthcheck(String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setServerName(OriginGuardFilter.RAILWAY_HEALTHCHECK_HOST);
        request.addHeader("Host", OriginGuardFilter.RAILWAY_HEALTHCHECK_HOST);
        return request;
    }

    @Test
    void withoutTheSecret_theGuardIsOff() throws Exception {
        assertThat(send("", get("/", null))).isEqualTo(new Outcome(200, true));
        assertThat(send("  ", get("/", null))).isEqualTo(new Outcome(200, true));
    }

    /** Production's pair: a trusted client-address header is honest only behind the guard — without the secret no start. */
    @Test
    void aTrustedClientAddressHeader_withoutTheSecret_stopsTheStart() {
        for (String missing : new String[] {"", "  ", null}) {
            assertThatThrownBy(() -> new OriginGuardFilter(missing, "CF-Connecting-IP"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("ORIGIN_SECRET")
                    .hasMessageContaining("CF-Connecting-IP");
        }
    }

    @Test
    void aTrustedClientAddressHeader_withTheSecret_starts_andGuards() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        new OriginGuardFilter(SECRET, "CF-Connecting-IP").doFilter(get("/p/ABC12", null), response, chain);
        assertThat(new Outcome(response.getStatus(), chain.getRequest() != null)).isEqualTo(new Outcome(403, false));
        assertThatCode(() -> new OriginGuardFilter("", "  ")).as("a blank header is none").doesNotThrowAnyException();
    }
}
