package com.scan2play.config;

import com.scan2play.controller.ViewAttributes;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import java.time.Duration;

/**
 * A guest who did something at a party — sent a request, gave a 👍, answered the DJ's question, got a bingo card — is remembered for
 * {@link #FOR} without a visit instead of the usual 30 minutes: a phone back from the pocket an hour later still shows what is theirs,
 * and a 👍 given before counts once. What is theirs hangs on the session's id, so it is the same session, only longer: its own
 * {@code MAX_INACTIVE_INTERVAL}, and its cookie sent again with a {@code Max-Age}, as the browser inside another app (Facebook's)
 * forgets a cookie without one when it is closed.
 * <p>
 * Who only opens the page — a passer-by, a link's preview, a crawler — keeps the usual session. So does everyone logged in: a DJ who
 * tries their own party's page on a shared computer must not stay logged in there for a day. A login from a remembered guest's session
 * makes it the usual one again ({@link StayLoggedIn#atLogin}). The venue's kiosk ({@code /k/…}) is many guests on one tablet and is not
 * among {@link #PAGES}.
 */
public class RememberedGuest implements HandlerInterceptor {

    /** How long a guest is remembered without a visit; the privacy policy says it. */
    public static final Duration FOR = Duration.ofHours(24);

    /**
     * The guest's page, what its forms send, and the parts it fetches when the guest comes back to it. Named one by one: an answer kept
     * by shared caches, as the party's logo under {@code /p/{code}/logo.png}, must never carry a session's cookie.
     */
    static final String[] PAGES = {"/p/{code}", "/p/{code}/request", "/p/{code}/vote", "/p/{code}/queue", "/p/{code}/poll/{id}",
            "/p/{code}/bingo", "/p/{code}/bingo/swap"};

    private static final int SECONDS = (int) FOR.toSeconds();

    private final ObjectProvider<CookieSerializer> cookies;

    /** @param cookies Spring Session's writer of its cookie — the same name and attributes; none in a test without the sessions' store */
    RememberedGuest(ObjectProvider<CookieSerializer> cookies) {
        this.cookies = cookies;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (request.getDispatcherType() == DispatcherType.ASYNC) {
            return true;   // a song request's second pass, after the AI: done at the first
        }
        HttpSession session = guestsOwn(request);
        if (session != null && ("POST".equals(request.getMethod()) || session.getMaxInactiveInterval() == SECONDS)) {
            remember(session, request, response);
        }
        return true;
    }

    /** A bingo card is drawn by looking at the page, without a form. */
    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler, ModelAndView page) {
        if (page == null || !page.getModel().containsKey(ViewAttributes.BINGO_CARD)) {
            return;
        }
        HttpSession session = guestsOwn(request);
        if (session != null && session.getMaxInactiveInterval() != SECONDS) {
            remember(session, request, response);
        }
    }

    /** The guest's session; null without one, and for a person logged in. */
    private static HttpSession guestsOwn(HttpServletRequest request) {
        return request.getUserPrincipal() == null ? request.getSession(false) : null;
    }

    private void remember(HttpSession session, HttpServletRequest request, HttpServletResponse response) {
        if (session.getMaxInactiveInterval() != SECONDS) {
            session.setMaxInactiveInterval(SECONDS);
        }
        if (session.isNew()) {
            return;   // Spring Session writes a new session's cookie itself, after this one: the next visit's gets the Max-Age
        }
        cookies.ifAvailable(writer -> {
            CookieSerializer.CookieValue cookie = new CookieSerializer.CookieValue(request, response, session.getId());
            cookie.setCookieMaxAge(SECONDS);
            writer.writeCookieValue(cookie);
        });
    }
}
