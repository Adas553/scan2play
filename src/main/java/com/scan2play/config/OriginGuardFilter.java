package com.scan2play.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Only Cloudflare may talk to the app. Railway answers {@code www.scan2play.com.pl} at its own address too, so a client that goes
 * there skips Cloudflare and may send any {@code CF-Connecting-IP} or {@code X-Forwarded-For}: the guests' limit per address
 * ({@code GuestRequestLimiter}) and the address the app sees would be its to choose. Cloudflare adds {@link #HEADER} with a secret to
 * every request (a Transform Rule); a request without it is refused before anything else runs — no session, no security chain.
 * <p>
 * Off while {@code scan2play.origin-secret} (env {@code ORIGIN_SECRET}) is empty: locally and in the tests. Railway's own healthcheck
 * comes from inside, with the host {@value #RAILWAY_HEALTHCHECK_HOST}, and is let through — only its {@code GET} of the service's
 * Healthcheck Path ({@value #RAILWAY_HEALTHCHECK_PATH}), and the host read from the request's own {@code Host} header: the server's
 * name may come from {@code X-Forwarded-Host} or {@code Forwarded} ({@code server.forward-headers-strategy=FRAMEWORK}), which any
 * client past Cloudflare could send, while a request with that {@code Host} never reaches the service through Railway's edge.
 * <p>
 * The app does not start with the guard off while it trusts a client-address header ({@code guest.client-ip-header}, env
 * {@code GUEST_CLIENT_IP_HEADER}): that header is honest only when Cloudflare alone can reach the app, and a missing secret would
 * otherwise go unnoticed — the site works, open to anyone. On Railway the failed start keeps the deploy before it running.
 * Set the secret only after the Cloudflare rule sends the header, or every request is refused ({@code PROJECT_CONTEXT.md},
 * Section 10).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@Slf4j
public class OriginGuardFilter extends OncePerRequestFilter {

    /** The header Cloudflare's Transform Rule sets. */
    static final String HEADER = "X-Scan2Play-Origin";

    /** The host of Railway's deploy healthcheck (Railway's documentation, "Healthchecks"). */
    static final String RAILWAY_HEALTHCHECK_HOST = "healthcheck.railway.app";

    /** The service's Healthcheck Path in Railway's settings: a page that needs no database row of its own. */
    static final String RAILWAY_HEALTHCHECK_PATH = "/privacy";

    private final byte[] secret;

    /**
     * @param clientIpHeader the header the guests' limit reads the client's address from; empty when none
     * @throws IllegalStateException when that header is trusted and the secret is empty
     */
    public OriginGuardFilter(@Value("${scan2play.origin-secret:}") String secret,
                             @Value("${guest.client-ip-header:}") String clientIpHeader) {
        String value = secret == null ? "" : secret.strip();
        if (value.isEmpty() && clientIpHeader != null && !clientIpHeader.isBlank()) {
            throw new IllegalStateException("ORIGIN_SECRET is not set while GUEST_CLIENT_IP_HEADER=" + clientIpHeader.strip()
                    + " is trusted: past Cloudflare anyone could send that header. Set ORIGIN_SECRET to the value of Cloudflare's"
                    + " Transform Rule (" + HEADER + "), or unset both variables.");
        }
        this.secret = value.getBytes(StandardCharsets.UTF_8);
        log.info(value.isEmpty()
                ? "Origin guard off: ORIGIN_SECRET is not set — the app answers requests that did not come through Cloudflare"
                : "Origin guard on: only requests with Cloudflare's header are answered");
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return secret.length == 0 || railwaysHealthcheck(request);
    }

    private static boolean railwaysHealthcheck(HttpServletRequest request) {
        String host = request.getHeader("Host");
        int port = host == null ? -1 : host.lastIndexOf(':');
        String name = port > 0 ? host.substring(0, port) : host;
        return "GET".equals(request.getMethod()) && RAILWAY_HEALTHCHECK_HOST.equalsIgnoreCase(name)
                && RAILWAY_HEALTHCHECK_PATH.equals(request.getRequestURI()) && request.getQueryString() == null;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String sent = request.getHeader(HEADER);
        // constant time: the answer's timing must not tell how much of a guess was right
        if (sent == null || !MessageDigest.isEqual(secret, sent.getBytes(StandardCharsets.UTF_8))) {
            // a bare answer, not the error page: nothing of the app (a template, a session) runs for it
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("text/plain;charset=UTF-8");
            response.getWriter().write("Forbidden");
            return;
        }
        chain.doFilter(request, response);
    }
}
