package com.scan2play.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * The limits of the login with a password (V72), in memory — one instance by design (Section 13); a restart forgets them, which
 * costs an attacker nothing they could not get by waiting. Each is a fixed window from its first count. Every check is made together
 * with its count under this object's lock (no I/O inside), so requests sent side by side cannot pass a limit together. A client is its address —
 * an IPv6 address by its /64, which one connection owns whole ({@link #clientKey}).
 * <ul>
 * <li>wrong passwords of one address from one client: {@value #FAILURES_PER_EMAIL_AND_CLIENT} in {@value #FAILURE_WINDOW_MINUTES}
 *     min, then that client waits for that address — guessing one person's password is slow, and a stranger's wrong passwords do
 *     not lock the owner out;</li>
 * <li>wrong passwords of one address from all clients: {@value #FAILURES_PER_EMAIL} in the same window, then the address waits —
 *     guessing from many clients is slow too. Locking someone out this way takes that many requests every 15 minutes from
 *     several clients, and "Nie pamiętasz hasła?" still lets the owner in (the new password's link logs in past this lock);</li>
 * <li>wrong passwords from one client: {@value #FAILURES_PER_CLIENT} in the same window — trying one password on many addresses
 *     is slow;</li>
 * <li>e-mails to one address asked from one client: one a minute and {@value #EMAILS_PER_ADDRESS_AND_CLIENT_HOUR} an hour;
 *     from all clients {@value #EMAILS_PER_ADDRESS_HOUR} an hour — except a client's first one of the hour: a stranger asking
 *     again and again cannot keep the owner's own "Nie pamiętasz hasła?" from arriving;</li>
 * <li>e-mails to one address from all clients, that exception included: {@value #EMAILS_PER_ADDRESS_DAY} a day — clients are
 *     cheap (an IPv6 /56 is 256 of them), so without a ceiling many could flood one mailbox;</li>
 * <li>e-mails asked from one client: {@value #EMAILS_PER_CLIENT_HOUR} an hour — nor many mailboxes;</li>
 * <li>e-mails about accounts from everyone: {@value #ACCOUNT_EMAILS_DAY} a day — the account's e-mails go through the same Brevo
 *     account as every other e-mail of the app (the daily report, the automatic ones), whose day has a limit: a flood of account
 *     e-mails stops at this, not at Brevo's;</li>
 * <li>new accounts from one client: {@value #REGISTRATIONS_PER_CLIENT_HOUR} an hour — each costs a bcrypt hash;</li>
 * <li>"Nie pamiętam hasła" from one client: {@value #RESETS_PER_CLIENT_HOUR} an hour, counted before the form's work is queued — the
 *     account forms share one small queue, and a flood of one form must not push out everyone's registrations;</li>
 * <li>"hasło zostało zmienione" ({@link #mayNotify}): {@value #NOTICES_PER_ADDRESS_DAY} a day to one address, past every limit above —
 *     each takes the account's right password, so a stranger cannot send it, and a stranger's requests filling the address's limits
 *     must not keep the owner from hearing that their password changed.</li>
 * </ul>
 */
@Component
@Slf4j
public class LoginLimiter {

    static final int FAILURES_PER_EMAIL_AND_CLIENT = 10;
    static final int FAILURES_PER_EMAIL = 50;
    static final int FAILURES_PER_CLIENT = 50;
    static final int FAILURE_WINDOW_MINUTES = 15;
    static final int EMAILS_PER_ADDRESS_AND_CLIENT_HOUR = 3;
    static final int EMAILS_PER_ADDRESS_HOUR = 10;
    static final int EMAILS_PER_CLIENT_HOUR = 20;
    static final int EMAILS_PER_ADDRESS_DAY = 30;
    static final int ACCOUNT_EMAILS_DAY = 150;
    static final int REGISTRATIONS_PER_CLIENT_HOUR = 10;
    static final int RESETS_PER_CLIENT_HOUR = 20;
    static final int NOTICES_PER_ADDRESS_DAY = 10;
    private static final int MAX_KEYS = 50_000;
    /** The characters of an IPv6 literal (with an embedded IPv4 part or a zone): nothing else reaches {@link InetAddress}. */
    private static final Pattern IPV6_LITERAL = Pattern.compile("[0-9A-Fa-f:.]+(%[0-9A-Za-z_.-]+)?");
    /** {@link #emailsDay}'s key of all account e-mails together (an address always has an '@'). */
    private static final String ALL = "all";

    private final Cache<String, AtomicInteger> failuresByEmailAndClient;
    private final Cache<String, AtomicInteger> failuresByEmail;
    private final Cache<String, AtomicInteger> failuresByClient;
    private final Cache<String, AtomicInteger> emailsMinute;
    private final Cache<String, AtomicInteger> emailsPairHour;
    private final Cache<String, AtomicInteger> emailsHour;
    private final Cache<String, AtomicInteger> emailsByClient;
    private final Cache<String, AtomicInteger> emailsDay;
    private final Cache<String, AtomicInteger> registrationsByClient;
    private final Cache<String, AtomicInteger> resetsByClient;
    private final Cache<String, AtomicInteger> noticesDay;

    public LoginLimiter() {
        this(Ticker.systemTicker());
    }

    LoginLimiter(Ticker ticker) {
        Duration failures = Duration.ofMinutes(FAILURE_WINDOW_MINUTES);
        Duration hour = Duration.ofHours(1);
        failuresByEmailAndClient = window(failures, ticker);
        failuresByEmail = window(failures, ticker);
        failuresByClient = window(failures, ticker);
        emailsMinute = window(Duration.ofMinutes(1), ticker);
        emailsPairHour = window(hour, ticker);
        emailsHour = window(hour, ticker);
        emailsByClient = window(hour, ticker);
        emailsDay = window(Duration.ofDays(1), ticker);
        registrationsByClient = window(hour, ticker);
        resetsByClient = window(hour, ticker);
        noticesDay = window(Duration.ofDays(1), ticker);
    }

    /** A counter's window starts with its first count (expireAfterWrite: counting in place is no write). */
    private static Cache<String, AtomicInteger> window(Duration length, Ticker ticker) {
        return Caffeine.newBuilder().expireAfterWrite(length).maximumSize(MAX_KEYS).ticker(ticker).build();
    }

    private static int count(Cache<String, AtomicInteger> cache, String key) {
        AtomicInteger counter = cache.getIfPresent(key);
        return counter == null ? 0 : counter.get();
    }

    private static void add(Cache<String, AtomicInteger> cache, String key) {
        cache.get(key, k -> new AtomicInteger()).incrementAndGet();
    }

    /**
     * The key of a client address: an IPv4 address as it is; an IPv6 address by its first 64 bits — a provider gives a connection a
     * whole /64, so its addresses are one client. Not an address at all (a header gone wrong): as it is.
     */
    static String clientKey(String client) {
        if (client == null || client.indexOf(':') < 0) {
            return String.valueOf(client);
        }
        if (!IPV6_LITERAL.matcher(client.strip()).matches()) {
            return client;   // InetAddress would ask the DNS for a name that does not start like a literal ("zz:1")
        }
        try {
            // only a literal's characters: parsed, never looked up
            byte[] bytes = InetAddress.getByName(client.strip()).getAddress();
            return bytes.length == 16 ? HexFormat.of().formatHex(bytes, 0, 8) + "::/64" : client;
        } catch (UnknownHostException | IllegalArgumentException notAnAddress) {
            return client;
        }
    }

    private static String pair(String email, String clientKey) {
        return email + "|" + clientKey;
    }

    /** Whether this client may not try another password of this address for now (its own, the address's or its wrong ones). */
    public synchronized boolean locked(String email, String client) {
        String key = clientKey(client);
        return count(failuresByEmailAndClient, pair(email, key)) >= FAILURES_PER_EMAIL_AND_CLIENT
                || count(failuresByEmail, email) >= FAILURES_PER_EMAIL
                || count(failuresByClient, key) >= FAILURES_PER_CLIENT;
    }

    /**
     * One try of a password of this address: false when the client is locked out of it ({@link #locked}), otherwise the try is
     * counted as a wrong one now — before the slow comparison — and {@link #succeeded} takes it back. The check and the count are
     * one step: requests sent side by side cannot all pass the check before any of them has been counted.
     */
    public synchronized boolean tryPassword(String email, String client) {
        if (locked(email, client)) {
            return false;
        }
        failed(email, client);
        return true;
    }

    synchronized void failed(String email, String client) {
        String key = clientKey(client);
        add(failuresByEmailAndClient, pair(email, key));
        add(failuresByEmail, email);
        add(failuresByClient, key);
    }

    /**
     * A right password: the address's wrong ones are forgotten, and the client's count loses the try {@link #tryPassword} added
     * (its earlier wrong ones stay — it may be trying many addresses).
     */
    public synchronized void succeeded(String email, String client) {
        String key = clientKey(client);
        failuresByEmailAndClient.invalidate(pair(email, key));
        failuresByEmail.invalidate(email);
        AtomicInteger byClient = failuresByClient.getIfPresent(key);
        if (byClient != null) {
            byClient.updateAndGet(n -> Math.max(0, n - 1));
        }
    }

    /** A new password set by the e-mail's link: whoever tried this address's old one, it no longer counts. */
    public synchronized void passwordChanged(String email) {
        failuresByEmail.invalidate(email);
        failuresByEmailAndClient.asMap().keySet().removeIf(key -> key.startsWith(email + "|"));
    }

    /** Whether an e-mail may go to this address, asked from this client — counted when it may. */
    public synchronized boolean mayEmail(String email, String client) {
        String key = clientKey(client);
        String pair = pair(email, key);
        boolean firstOfThePair = count(emailsPairHour, pair) == 0;
        if (count(emailsMinute, pair) >= 1 || count(emailsPairHour, pair) >= EMAILS_PER_ADDRESS_AND_CLIENT_HOUR
                || (!firstOfThePair && count(emailsHour, email) >= EMAILS_PER_ADDRESS_HOUR)
                || count(emailsByClient, key) >= EMAILS_PER_CLIENT_HOUR
                || count(emailsDay, email) >= EMAILS_PER_ADDRESS_DAY) {
            return false;
        }
        if (count(emailsDay, ALL) >= ACCOUNT_EMAILS_DAY) {
            log.warn("Password accounts: {} e-mails today — no more until the day's window ends", ACCOUNT_EMAILS_DAY);
            return false;
        }
        add(emailsMinute, pair);
        add(emailsPairHour, pair);
        add(emailsHour, email);
        add(emailsByClient, key);
        add(emailsDay, email);
        add(emailsDay, ALL);
        return true;
    }

    /**
     * Whether "hasło zostało zmienione" may go to this address — counted when it may, and among the day's account e-mails (Brevo's
     * day), though no other limit stops it (see the class).
     */
    public synchronized boolean mayNotify(String email) {
        if (count(noticesDay, email) >= NOTICES_PER_ADDRESS_DAY) {
            return false;
        }
        add(noticesDay, email);
        add(emailsDay, ALL);
        return true;
    }

    /** Whether this client may make another account now — counted when it may. */
    public synchronized boolean mayRegister(String client) {
        String key = clientKey(client);
        if (count(registrationsByClient, key) >= REGISTRATIONS_PER_CLIENT_HOUR) {
            return false;
        }
        add(registrationsByClient, key);
        return true;
    }

    /** Whether this client may ask for another new password's link now — counted when it may. */
    public synchronized boolean mayAskReset(String client) {
        String key = clientKey(client);
        if (count(resetsByClient, key) >= RESETS_PER_CLIENT_HOUR) {
            return false;
        }
        add(resetsByClient, key);
        return true;
    }
}
