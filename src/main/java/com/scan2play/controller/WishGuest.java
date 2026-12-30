package com.scan2play.controller;

import com.scan2play.service.WishService;
import com.scan2play.util.Times;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.web.util.WebUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;

/**
 * Who a guest of an event of wishes is: a random number in a cookie of their browser, from their first wish or 👍 until the event's day
 * ends. Their session ends after half an hour, while an event collects for weeks: back the next day a guest is still one vote a song.
 * <p>
 * Each event has a number of its own, so no one is known from one event to another, and the database keeps only its hash.
 */
final class WishGuest {

    /** The cookie's name, followed by the event's id. */
    static final String COOKIE_PREFIX = "S2P_WISHES_";
    /** 128 bits in hex: the column {@code guest_wish_choice.guest}. */
    private static final int LENGTH = 32;

    private WishGuest() {
    }

    /** The guest as the event knows them; null for a visitor without the cookie and without a session: they have chosen nothing. */
    static String of(HttpServletRequest request, long eventId) {
        String number = number(request, eventId);
        return number == null ? null : hash(number);
    }

    /**
     * {@link #of}, their number kept in their browser: for what they write or vote.
     *
     * @param secure whether the cookie goes over HTTPS only: said by the settings, as the session's — a proxy's header lost on the way would
     *               drop it silently from a cookie that lives for months
     */
    static String kept(HttpServletRequest request, HttpServletResponse response, WishService.Event event, boolean secure) {
        request.getSession();
        String number = number(request, event.id());
        Duration left = Duration.between(Instant.now(), event.date().plusDays(1).atStartOfDay(Times.DISPLAY_ZONE));
        if (left.isPositive()) {
            response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(COOKIE_PREFIX + event.id(), number).path("/w").httpOnly(true)
                    .secure(secure).sameSite("Lax").maxAge(left).build().toString());
        }
        return hash(number);
    }

    /** The cookie's, else one made of the session: a new guest's two taps at once, both without the cookie yet, are one guest's. */
    private static String number(HttpServletRequest request, long eventId) {
        Cookie cookie = WebUtils.getCookie(request, COOKIE_PREFIX + eventId);
        if (cookie != null && cookie.getValue().matches("[0-9a-f]{" + LENGTH + "}")) {
            return cookie.getValue();
        }
        HttpSession session = request.getSession(false);
        return session == null ? null : hash(session.getId() + ':' + eventId);
    }

    private static String hash(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, LENGTH);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is part of every Java", e);
        }
    }
}
