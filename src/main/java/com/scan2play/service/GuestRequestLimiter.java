package com.scan2play.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.scan2play.model.Plan;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Server-side limits on guest song requests that do not depend on the session cookie.
 * <p>
 * The per-guest limit set by the DJ lives in the session ({@link GuestSessionService}), and a request without the cookie gets
 * a new session and so no limit at all. Every request costs a Gemini call. Two limits here, both counted <b>before</b> the
 * evaluation and atomically:
 * <ul>
 *     <li><b>client IP + party</b> — {@code guest.limit.per-ip-party} requests per {@code guest.limit.per-ip-window-minutes}.
 *         Loose on purpose: the guests on a venue's Wi-Fi share one public address.</li>
 *     <li><b>party</b> — {@code guest.limit.per-party-daily} requests per 24 hours, whatever the address, so one party (or a
 *         script that fakes addresses) cannot spend more than its own share; a party whose organiser has Pro:
 *         {@code guest.limit.per-party-daily-pro} ({@link #perPartyLimit}). The DJ's queue shows as many waiting requests
 *         ({@code PanelQueue.SHOWN}) and reads five days of them ({@code SongRequestCommandService.QUEUE_READ}): raise both with it.</li>
 * </ul>
 * Each limit is a fixed window that starts with the first request after the previous one ended. A limit of 0 or less is off.
 * <p>
 * The guests' 👍 on the songs of the list ({@link GuestVoteService}) have a limit of their own, per client IP + party
 * ({@code guest.limit.votes-per-ip-party} per the same window): they cost no AI call, so a vote never uses up a request.
 * The counts are in memory (a single instance, Section 13 of {@code PROJECT_CONTEXT.md}). The parties' 24-hour windows are also
 * written to the database once a minute and read at the start ({@link GuestLimitStore}, V71), so a deploy during a party does not
 * hand it a new day; the address windows are not — a guest's address is never stored — and start again with the application.
 * <p>
 * The client address is {@link HttpServletRequest#getRemoteAddr()} — with {@code server.forward-headers-strategy=FRAMEWORK}
 * the first entry of {@code X-Forwarded-For}, which a client can fake — unless {@code guest.client-ip-header} names a header
 * set by a proxy that overwrites it (e.g. {@code CF-Connecting-IP} behind Cloudflare).
 */
@Service
@Slf4j
public class GuestRequestLimiter {

    /** Which of the two limits refused a request, and how long until it lets the next one through. */
    public record Refusal(Scope scope, long waitSeconds) {
    }

    public enum Scope { CLIENT, PARTY }

    private static final Duration PARTY_WINDOW = Duration.ofHours(24);
    /**
     * The venue's kiosk (V56): one tablet for every guest without a phone, so not the address's limit (it shares the venue's Wi-Fi
     * with the phones) but its own — {@value #KIOSK_REQUESTS} requests a minute (one guest types in about twenty seconds) and
     * {@value #KIOSK_VOTES} 👍 in the address's window (a guest may vote again after "Następny gość": this keeps one person at the
     * tablet from piling votes). The party's day counts its requests as every guest's.
     */
    static final int KIOSK_REQUESTS = 3;
    static final Duration KIOSK_WINDOW = Duration.ofMinutes(1);
    public static final int KIOSK_VOTES = 20;
    /**
     * "Życzenia przed imprezą" (V68): the wishes one address may write to one event in the address's window — an office's Wi-Fi is
     * one address for a company party's guests; the event's own ceiling ({@code WishService.MAX_WISHES}) holds the rest. An event
     * that lets a guest write more songs lets an address write more too: always {@value #WISHING_GUESTS_PER_ADDRESS} guests' worth
     * ({@link #wishesPerAddress}).
     */
    public static final int WISHES_PER_ADDRESS = 30;
    static final int WISHING_GUESTS_PER_ADDRESS = 6;
    /**
     * The AI's checks of one event's wishes in {@link #PARTY_WINDOW} (V94): a wedding's whole list in a day, and what a leaked link may
     * cost. Past it a wish is kept unchecked, for the DJ alone until the AI is asked later ({@code WishCheck}).
     */
    public static final int WISH_CHECKS_A_DAY = 500;
    /**
     * The checks of all the party's events together in {@link #PARTY_WINDOW}: two weddings' whole lists. An event deleted and made again
     * is a new event, so without this each one would be {@value #WISH_CHECKS_A_DAY} more.
     */
    public static final int WISH_CHECKS_A_DAY_PER_PARTY = 1000;
    /** Parties with open windows at once (only known parties count requests: GuestController reads the party first). */
    private static final int MAX_PARTIES = 10_000;
    /** Address windows of one party at once: a venue has hundreds; a flood beyond it drops that party's own oldest. */
    private static final int MAX_ADDRESSES_PER_PARTY = 20_000;

    private record Window(Instant start, int count) {
    }

    private final int perClientLimit;
    private final int perClientVoteLimit;
    private final Duration clientWindow;
    private final int perPartyLimit;
    private final int perPartyProLimit;
    /** Whether the party of this code works with Pro (its organiser's plan); false for a code that is no party. */
    private final Predicate<String> pro;
    private final String clientIpHeader;
    private final Clock clock;

    /**
     * The address windows by party, then by address: a party's dashboard reads only its own (every poll, every 3 s), and a flood of
     * made-up addresses at one party fills only that party's map — it cannot push another party's windows out (review 2026-10-14:
     * one map of 100 000 for every party). A party's map goes a window after its last request.
     */
    private final Cache<String, Cache<String, Window>> clientWindowsByParty;
    /**
     * The 👍, answers, bingo cards and swaps by party, then by address and kind — split as the requests' windows are, so a flood
     * at one party cannot push another party's windows out and give its guests a fresh limit.
     */
    private final Cache<String, Cache<String, Window>> voteWindowsByParty;
    private final Cache<String, Window> partyWindows;
    private final Cache<String, Window> kioskWindows;
    /** The wishes by the event's link, then by address: the same reason. */
    private final Cache<String, Cache<String, Window>> wishWindowsByEvent;
    /** The AI's checks of the wishes, by the event's id. */
    private final Cache<String, Window> wishCheckWindows;
    /** The AI's checks of the wishes to all of a party's events, by the party's code. */
    private final Cache<String, Window> partyWishCheckWindows;

    @Autowired
    public GuestRequestLimiter(@Value("${guest.limit.per-ip-party:60}") int perClientLimit,
                               @Value("${guest.limit.per-ip-window-minutes:10}") int clientWindowMinutes,
                               @Value("${guest.limit.per-party-daily:300}") int perPartyLimit,
                               @Value("${guest.client-ip-header:}") String clientIpHeader,
                               @Value("${guest.limit.votes-per-ip-party:300}") int perClientVoteLimit,
                               @Value("${guest.limit.per-party-daily-pro:400}") int perPartyProLimit,
                               ObjectProvider<PartySettingsQueryService> parties, ObjectProvider<PlanService> plans) {
        this(perClientLimit, clientWindowMinutes, perPartyLimit, clientIpHeader, perClientVoteLimit, Clock.systemUTC(),
                perPartyProLimit, partyCode -> hasPro(partyCode, parties.getIfAvailable(), plans.getIfAvailable()));
    }

    /**
     * Whether the party's organiser has Pro. Not for a code that is no party, nor where the parties or the plans are not there to
     * ask (a test of one controller that brings the limiter alone): the smaller day then.
     */
    private static boolean hasPro(String partyCode, PartySettingsQueryService parties, PlanService plans) {
        if (parties == null || plans == null) {
            return false;
        }
        try {
            return plans.planOf(parties.getSettings(partyCode)) == Plan.PRO;
        } catch (IllegalArgumentException noSuchParty) {
            return false;
        }
    }

    /** With the votes' default limit (tests and the page renders). */
    public GuestRequestLimiter(int perClientLimit, int clientWindowMinutes, int perPartyLimit, String clientIpHeader) {
        this(perClientLimit, clientWindowMinutes, perPartyLimit, clientIpHeader, 300, Clock.systemUTC());
    }

    GuestRequestLimiter(int perClientLimit, int clientWindowMinutes, int perPartyLimit, String clientIpHeader, Clock clock) {
        this(perClientLimit, clientWindowMinutes, perPartyLimit, clientIpHeader, 300, clock);
    }

    GuestRequestLimiter(int perClientLimit, int clientWindowMinutes, int perPartyLimit, String clientIpHeader,
                        int perClientVoteLimit, Clock clock) {
        this(perClientLimit, clientWindowMinutes, perPartyLimit, clientIpHeader, perClientVoteLimit, clock, perPartyLimit,
                partyCode -> false);
    }

    /** With Pro's own limit of a party's day, and which parties have Pro. */
    GuestRequestLimiter(int perClientLimit, int clientWindowMinutes, int perPartyLimit, String clientIpHeader,
                        int perClientVoteLimit, Clock clock, int perPartyProLimit, Predicate<String> pro) {
        this.perPartyProLimit = perPartyProLimit;
        this.pro = pro;
        this.perClientLimit = perClientLimit;
        this.perClientVoteLimit = perClientVoteLimit;
        this.clientWindow = Duration.ofMinutes(Math.max(1, clientWindowMinutes));
        this.perPartyLimit = perPartyLimit;
        this.clientIpHeader = clientIpHeader == null ? "" : clientIpHeader.strip();
        this.clock = clock;
        // Bounded, so a flood of fake addresses cannot grow the maps without end; an entry is dropped one window after its last
        // request at the latest (the window's own start decides whether it is still open).
        this.clientWindowsByParty = Caffeine.newBuilder().expireAfterAccess(clientWindow).maximumSize(MAX_PARTIES).build();
        this.voteWindowsByParty = Caffeine.newBuilder().expireAfterAccess(clientWindow).maximumSize(MAX_PARTIES).build();
        this.partyWindows = Caffeine.newBuilder().expireAfterWrite(PARTY_WINDOW).maximumSize(10_000).build();
        this.kioskWindows = Caffeine.newBuilder().expireAfterWrite(KIOSK_WINDOW).maximumSize(MAX_PARTIES).build();
        this.wishWindowsByEvent = Caffeine.newBuilder().expireAfterAccess(clientWindow).maximumSize(MAX_PARTIES).build();
        this.wishCheckWindows = Caffeine.newBuilder().expireAfterWrite(PARTY_WINDOW).maximumSize(MAX_PARTIES).build();
        this.partyWishCheckWindows = Caffeine.newBuilder().expireAfterWrite(PARTY_WINDOW).maximumSize(MAX_PARTIES).build();
    }

    /**
     * The address a request came from, as every limit by address counts it: the configured proxy header if it is present, the remote
     * address otherwise — an IPv6 one by its /64 ({@link LoginLimiter#clientKey}): one connection has all of its addresses, and a new one
     * for each request would pass every limit. Read it on the request thread — not inside the {@code Callable} of an async request.
     */
    public String clientIp(HttpServletRequest request) {
        if (!clientIpHeader.isEmpty()) {
            String value = request.getHeader(clientIpHeader);
            if (value != null && !value.isBlank()) {
                // CF-Connecting-IP holds one address; take the first one in case a header holds a list
                return LoginLimiter.clientKey(value.split(",", 2)[0].strip());
            }
        }
        return LoginLimiter.clientKey(request.getRemoteAddr());
    }

    /**
     * Counts one request against both limits.
     *
     * @return empty if the request may go on (it has been counted), otherwise the limit that refused it
     */
    public Optional<Refusal> tryAcquire(String clientIp, String partyCode) {
        if (isPartyLimitReached(partyCode)) {
            // the party's day is spent: refused whatever the address, and no address window is made — a flood from ever new
            // addresses (IPv6 gives one each request) would otherwise fill the party's map up to its bound
            return acquire(partyWindows, partyCode, perPartyLimit(partyCode), PARTY_WINDOW, partyCode).map(wait -> new Refusal(Scope.PARTY, wait));
        }
        Optional<Long> clientWait = acquire(clientWindowsOf(partyCode), clientIp, perClientLimit, clientWindow, "one address @ " + partyCode);
        if (clientWait.isPresent()) {
            return Optional.of(new Refusal(Scope.CLIENT, clientWait.get()));
        }
        return acquire(partyWindows, partyCode, perPartyLimit(partyCode), PARTY_WINDOW, partyCode)
                .map(wait -> new Refusal(Scope.PARTY, wait));
    }

    /**
     * Counts one request from the party's kiosk (V56) against the kiosk's own limit, then the party's day — never an address's.
     *
     * @return empty if the request may go on (it has been counted), otherwise the limit that refused it ({@link Scope#CLIENT}: the
     *         kiosk's)
     */
    public Optional<Refusal> tryAcquireKiosk(String partyCode) {
        Optional<Long> kioskWait = acquire(kioskWindows, partyCode + "|kiosk", KIOSK_REQUESTS, KIOSK_WINDOW, "the kiosk @ " + partyCode);
        if (kioskWait.isPresent()) {
            return Optional.of(new Refusal(Scope.CLIENT, kioskWait.get()));
        }
        return acquire(partyWindows, partyCode, perPartyLimit(partyCode), PARTY_WINDOW, partyCode)
                .map(wait -> new Refusal(Scope.PARTY, wait));
    }

    /** Counts one 👍 (or its taking back) at the party's kiosk (V56) against the kiosk's own limit of votes. */
    public Optional<Long> tryAcquireKioskVote(String partyCode) {
        return acquire(windowsOf(voteWindowsByParty, partyCode), "kiosk", KIOSK_VOTES, clientWindow, "the kiosk's votes @ " + partyCode);
    }

    /**
     * Counts one wish written before an event (V68) against the address's limit at that event's link — not the party's day: the
     * wishes are no requests, and the AI's checks of them have a limit of their own ({@link #tryAcquireWishCheck}).
     *
     * @param perGuest how many songs the event lets one guest write
     * @return empty if the wish may go on (it has been counted), otherwise the seconds to wait
     */
    public Optional<Long> tryAcquireWish(String clientIp, String eventToken, int perGuest) {
        return acquire(windowsOf(wishWindowsByEvent, eventToken), clientIp, wishesPerAddress(perGuest), clientWindow,
                "one address @ a wishes' link");
    }

    /**
     * Counts one 👍 on another guest's wish (V94), or its taking back, against the address's limit at that event's link: as many as the
     * 👍 at a party, apart from the wishes written.
     */
    public Optional<Long> tryAcquireWishVote(String clientIp, String eventToken) {
        return acquire(windowsOf(wishWindowsByEvent, eventToken), clientIp + "|vote", perClientVoteLimit, clientWindow,
                "one address's votes @ a wishes' link");
    }

    /**
     * Counts one question to the AI about a wish of the event against the event's day and its party's; empty if it may be asked, otherwise
     * the seconds to wait. The event first: one that has used its own takes nothing from the party's other events.
     */
    public Optional<Long> tryAcquireWishCheck(long eventId, String partyCode) {
        return acquire(wishCheckWindows, String.valueOf(eventId), WISH_CHECKS_A_DAY, PARTY_WINDOW, "the AI's checks of wishes event " + eventId)
                .or(() -> acquire(partyWishCheckWindows, partyCode, WISH_CHECKS_A_DAY_PER_PARTY, PARTY_WINDOW,
                        "the AI's checks of the wishes @ " + partyCode));
    }

    /** The wishes one address may write in its window to an event that lets one guest write {@code perGuest} songs. */
    static int wishesPerAddress(int perGuest) {
        return Math.max(WISHES_PER_ADDRESS, WISHING_GUESTS_PER_ADDRESS * perGuest);
    }

    /**
     * Counts one guest's 👍 (or its taking back) against the votes' limit of the client address at the party.
     *
     * @return empty if the vote may go on (it has been counted), otherwise the seconds to wait
     */
    public Optional<Long> tryAcquireVote(String clientIp, String partyCode) {
        return acquire(windowsOf(voteWindowsByParty, partyCode), clientIp, perClientVoteLimit, clientWindow, "one address's votes @ " + partyCode);
    }

    /**
     * Counts one guest's answer to the DJ's question (V74), or its change, against the address's limit at the party — as many as
     * the 👍, but a count of its own: a hall on the venue's Wi-Fi is one address, and the 👍 given before the DJ says "answer now"
     * must not refuse the answers the DJ waits for on the stage.
     *
     * @return empty if the answer may go on (it has been counted), otherwise the seconds to wait
     */
    public Optional<Long> tryAcquirePollAnswer(String clientIp, String partyCode) {
        return acquire(windowsOf(voteWindowsByParty, partyCode), clientIp + "|poll", perClientVoteLimit, clientWindow,
                "one address's answers @ " + partyCode);
    }

    /**
     * A new bingo card (V88) from an address: counted as the 👍 are, apart — only a card drawn for the first time (a guest's later looks
     * cost nothing), so a script dropping its cookie gets no thousand cards from one address.
     */
    public Optional<Long> tryAcquireBingoCard(String clientIp, String partyCode) {
        return acquire(windowsOf(voteWindowsByParty, partyCode), clientIp + "|bingo", perClientVoteLimit, clientWindow,
                "one address's bingo cards @ " + partyCode);
    }

    /** A swap of a bingo card's field (V90) from an address: counted as the 👍 are, apart from the cards — each one writes a row. */
    public Optional<Long> tryAcquireBingoSwap(String clientIp, String partyCode) {
        return acquire(windowsOf(voteWindowsByParty, partyCode), clientIp + "|bingo-swap", perClientVoteLimit, clientWindow,
                "one address's bingo swaps @ " + partyCode);
    }

    /**
     * The organiser's "Odblokuj prośby gości": the party's 24-hour window starts again. One guest with a script can spend the
     * party's whole day (60 per 10 min from one address reach 300 in under an hour), and every other guest would be refused until
     * the next day, with nothing the DJ could do. The addresses keep their windows, so the one that spent it is
     * still held by its own limit. The demo's nightly reset too ({@code DemoParty}).
     */
    public void resetParty(String partyCode) {
        partyWindows.invalidate(partyCode);
        log.info("Party [{}]: the guests' daily request limit started again", partyCode);
    }

    /**
     * "Zmień kod imprezy" ({@link PartyCodeService#changeCode}): the party's day and its addresses' windows go on under the new code.
     * They are keyed by the code, so without this a new code would be a new day of AI checks — and a new window for the address that
     * spent the old one. Requests the new code counted meanwhile are added; a window that has ended is not moved.
     * {@link GuestLimitStore} writes the new key and deletes the old one at its next write.
     */
    public void moveParty(String oldCode, String newCode) {
        Instant now = clock.instant();
        moveDay(partyWindows, oldCode, newCode, now);
        moveDay(partyWishCheckWindows, oldCode, newCode, now);
        Cache<String, Window> votes = voteWindowsByParty.asMap().remove(oldCode);
        if (votes != null) {
            voteWindowsByParty.asMap().putIfAbsent(newCode, votes);   // a new code has no guests yet: nothing to add up
        }
        Cache<String, Window> addresses = clientWindowsByParty.asMap().remove(oldCode);
        if (addresses != null) {
            Cache<String, Window> target = clientWindowsOf(newCode);
            addresses.asMap().forEach((address, window) -> {
                if (now.isBefore(window.start().plus(clientWindow))) {
                    target.asMap().merge(address, window, (opened, moved) -> together(opened, moved, clientWindow, now));
                }
            });
        }
    }

    private static void moveDay(Cache<String, Window> days, String oldCode, String newCode, Instant now) {
        Window day = days.asMap().remove(oldCode);
        if (day != null && now.isBefore(day.start().plus(PARTY_WINDOW))) {
            days.asMap().merge(newCode, day, (opened, moved) -> together(opened, moved, PARTY_WINDOW, now));
        }
    }

    /** The moved window (open) and the one the new code opened meanwhile as one: the earlier start, the counts added. */
    private static Window together(Window opened, Window moved, Duration length, Instant now) {
        if (!now.isBefore(opened.start().plus(length))) {
            return moved;
        }
        return new Window(opened.start().isBefore(moved.start()) ? opened.start() : moved.start(), opened.count() + moved.count());
    }

    // ---- Kept across a restart (GuestLimitStore) ----

    /** A party's 24-hour window as it is kept across a restart: when it started and what it has counted. */
    public record PartyDay(Instant start, int count) {
    }

    /** The parties' 24-hour windows that are still open, by party code — never an address's window: no address is stored. */
    public Map<String, PartyDay> partyDays() {
        Instant now = clock.instant();
        Map<String, PartyDay> open = new HashMap<>();
        partyWindows.asMap().forEach((partyCode, window) -> {
            if (now.isBefore(window.start().plus(PARTY_WINDOW))) {
                open.put(partyCode, new PartyDay(window.start(), window.count()));
            }
        });
        return open;
    }

    /**
     * Puts back the parties' windows of before a restart, the ones still open. A party that has counted a request since the start
     * keeps its new window.
     */
    public void restorePartyDays(Map<String, PartyDay> kept) {
        Instant now = clock.instant();
        kept.forEach((partyCode, day) -> {
            if (day.count() > 0 && now.isBefore(day.start().plus(PARTY_WINDOW))) {
                partyWindows.asMap().putIfAbsent(partyCode, new Window(day.start(), day.count()));
            }
        });
    }

    // ---- What the DJ's dashboard shows (reads only) ----

    /** Requests per client address and party per window; 0 or less = off. */
    public int perClientLimit() {
        return perClientLimit;
    }

    public long clientWindowMinutes() {
        return clientWindow.toMinutes();
    }

    /** Requests of this party per 24 hours — more when its organiser has Pro; 0 or less = off. */
    public int perPartyLimit(String partyCode) {
        return pro.test(partyCode) ? perPartyProLimit : perPartyLimit;
    }

    /** How many requests the party has used of its 24-hour window (0 when no window is open). */
    public int partyRequestsUsed(String partyCode) {
        Window window = partyWindows.getIfPresent(partyCode);
        if (window == null || !clock.instant().isBefore(window.start().plus(PARTY_WINDOW))) {
            return 0;
        }
        int limit = perPartyLimit(partyCode);
        return limit > 0 ? Math.min(window.count(), limit) : window.count();
    }

    /**
     * The most requests one client address has used of its open window at this party — the network closest to its limit (at a
     * party that is usually the venue's Wi-Fi, which all its guests share). 0 when no window is open. Reads the party's own address
     * windows — one per address that asked there in the last window, a few dozen at a busy party — on every queue poll of a
     * dashboard (every 3 s).
     */
    public int busiestClientRequestsUsed(String partyCode) {
        Cache<String, Window> windows = clientWindowsByParty.getIfPresent(partyCode);
        if (windows == null) {
            return 0;
        }
        Instant now = clock.instant();
        int busiest = 0;
        for (Window window : windows.asMap().values()) {
            if (now.isBefore(window.start().plus(clientWindow))) {
                busiest = Math.max(busiest, window.count());
            }
        }
        return perClientLimit > 0 ? Math.min(busiest, perClientLimit) : busiest;
    }

    /** How many address windows the party keeps in memory (tests). */
    long addressWindowsOf(String partyCode) {
        Cache<String, Window> windows = clientWindowsByParty.getIfPresent(partyCode);
        if (windows == null) {
            return 0;
        }
        windows.cleanUp();
        return windows.estimatedSize();
    }

    /** The windows of one party (or one wishes' link): a key's own map, its oldest dropped first when a flood fills it. */
    private Cache<String, Window> windowsOf(Cache<String, Cache<String, Window>> byKey, String key) {
        return byKey.get(key, k -> Caffeine.newBuilder().expireAfterWrite(clientWindow).maximumSize(MAX_ADDRESSES_PER_PARTY).build());
    }

    private Cache<String, Window> clientWindowsOf(String partyCode) {
        return clientWindowsByParty.get(partyCode, code ->
                Caffeine.newBuilder().expireAfterWrite(clientWindow).maximumSize(MAX_ADDRESSES_PER_PARTY).build());
    }

    /** Whether the party's 24-hour limit is spent: its guests are refused until the window ends. */
    public boolean isPartyLimitReached(String partyCode) {
        int limit = perPartyLimit(partyCode);
        return limit > 0 && partyRequestsUsed(partyCode) >= limit;
    }

    /**
     * Takes one request from the key's window in one atomic step; returns the seconds to wait if the window is full.
     *
     * @param logged what the log calls the window when its limit is reached: the party, never the key itself — a key holds the
     *               guest's address or a wishes' link's secret, and the privacy pages say neither is written to the logs
     */
    private Optional<Long> acquire(Cache<String, Window> windows, String key, int limit, Duration length, String logged) {
        if (limit <= 0) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        long[] waitSeconds = {-1};
        windows.asMap().compute(key, (k, window) -> {
            if (window == null || !now.isBefore(window.start().plus(length))) {
                return new Window(now, 1);
            }
            if (window.count() >= limit) {
                waitSeconds[0] = Math.max(1, Duration.between(now, window.start().plus(length)).toSeconds());
                if (window.count() == limit) {
                    log.warn("Guest request limit of {} per {} reached for '{}'", limit, length, logged);
                    return new Window(window.start(), limit + 1); // log once per window
                }
                return window;
            }
            return new Window(window.start(), window.count() + 1);
        });
        return waitSeconds[0] < 0 ? Optional.empty() : Optional.of(waitSeconds[0]);
    }
}
