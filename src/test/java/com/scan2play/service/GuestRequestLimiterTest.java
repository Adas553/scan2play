package com.scan2play.service;

import com.scan2play.service.GuestRequestLimiter.Refusal;
import com.scan2play.service.GuestRequestLimiter.Scope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The server-side limits of guest requests (review item 4.1): per client address and party, and per party, counted before
 * the evaluation whatever the session cookie says.
 */
@ExtendWith(OutputCaptureExtension.class)
class GuestRequestLimiterTest {

    private static final String PARTY = "ABC12";
    private static final String IP = "203.0.113.7";

    private TestClock clock;

    @BeforeEach
    void setUp() {
        clock = new TestClock();
    }

    /** 3 requests per 10 minutes per address and party, 5 per day per party. */
    private GuestRequestLimiter limiter() {
        return new GuestRequestLimiter(3, 10, 5, "", clock);
    }

    @Test
    void oneAddress_isRefusedPastItsLimit_withTheSecondsLeftInTheWindow() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire(IP, PARTY)).isEmpty();
        }
        clock.advance(Duration.ofMinutes(4));

        Optional<Refusal> refusal = limiter.tryAcquire(IP, PARTY);

        assertThat(refusal).contains(new Refusal(Scope.CLIENT, 360));
    }

    /**
     * An event whose DJ lets a guest write more songs (V93) lets an address write more, so six guests on one Wi-Fi still write all
     * theirs; one that lets fewer leaves the address's limit as it was.
     */
    @Test
    void theWishesOfAnAddress_growWithTheEventsNumberOfSongs() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < 6 * 10; i++) {
            assertThat(limiter.tryAcquireWish(IP, "ten-each", 10)).as("wish " + (i + 1)).isEmpty();
        }
        assertThat(limiter.tryAcquireWish(IP, "ten-each", 10)).isPresent();
        for (int i = 0; i < GuestRequestLimiter.WISHES_PER_ADDRESS; i++) {
            assertThat(limiter.tryAcquireWish(IP, "one-each", 1)).as("wish " + (i + 1)).isEmpty();
        }
        assertThat(limiter.tryAcquireWish(IP, "one-each", 1)).isPresent();
    }

    /** A 👍 on the others' wishes (V94): the votes' limit, an address at an event, apart from the wishes written and the party's votes. */
    @Test
    void theVotesOnWishes_haveTheVotesLimit_anAddressAtAnEvent() {
        GuestRequestLimiter limiter = new GuestRequestLimiter(3, 10, 5, "", 2, clock);
        assertThat(limiter.tryAcquireWishVote(IP, "event-a")).isEmpty();
        assertThat(limiter.tryAcquireWishVote(IP, "event-a")).isEmpty();
        assertThat(limiter.tryAcquireWishVote(IP, "event-a")).contains(600L);
        assertThat(limiter.tryAcquireWishVote(IP, "event-b")).as("another event").isEmpty();
        assertThat(limiter.tryAcquireWishVote("198.51.100.1", "event-a")).as("another address").isEmpty();
        assertThat(limiter.tryAcquireWish(IP, "event-a", 5)).as("a wish").isEmpty();
        clock.advance(Duration.ofMinutes(11));
        assertThat(limiter.tryAcquireWishVote(IP, "event-a")).as("the window passed").isEmpty();
    }

    /**
     * "Życzenia przed imprezą" (V68): {@value GuestRequestLimiter#WISHES_PER_ADDRESS} wishes an address and an event in the address's
     * window — not the party's day nor its requests; another event or another address has its own.
     */
    @Test
    void theWishes_haveTheirOwnLimit_anAddressAtAnEvent() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < GuestRequestLimiter.WISHES_PER_ADDRESS; i++) {
            assertThat(limiter.tryAcquireWish(IP, "event-a", 5)).isEmpty();
        }
        clock.advance(Duration.ofMinutes(4));
        assertThat(limiter.tryAcquireWish(IP, "event-a", 5)).contains(360L);
        assertThat(limiter.tryAcquireWish(IP, "event-b", 5)).as("another event").isEmpty();
        assertThat(limiter.tryAcquireWish("198.51.100.1", "event-a", 5)).as("another address").isEmpty();
        assertThat(limiter.tryAcquire(IP, PARTY)).as("the requests: untouched").isEmpty();
        assertThat(limiter.partyRequestsUsed(PARTY)).isEqualTo(1);

        clock.advance(Duration.ofMinutes(7));
        assertThat(limiter.tryAcquireWish(IP, "event-a", 5)).as("the window passed").isEmpty();
    }

    /**
     * The venue's kiosk (V56): its own limit — three requests a minute — in place of an address's (it shares the venue's Wi-Fi with
     * the phones: their window stays whole); the party's day counts its requests as every guest's.
     */
    @Test
    void theKiosk_hasItsOwnLimit_notTheAddresses_andCountsInThePartysDay() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquireKiosk(PARTY)).isEmpty();
        }
        clock.advance(Duration.ofSeconds(20));
        assertThat(limiter.tryAcquireKiosk(PARTY)).contains(new Refusal(Scope.CLIENT, 40));
        assertThat(limiter.busiestClientRequestsUsed(PARTY)).as("no address's window used").isZero();
        assertThat(limiter.tryAcquire(IP, PARTY)).as("the phones on the same Wi-Fi ask as before").isEmpty();

        clock.advance(Duration.ofSeconds(40));
        assertThat(limiter.tryAcquireKiosk(PARTY)).isEmpty();   // a minute later: again
        assertThat(limiter.partyRequestsUsed(PARTY)).as("3 + 1 from the kiosk, 1 from a phone").isEqualTo(5);
        assertThat(limiter.tryAcquireKiosk(PARTY)).as("the party's day of 5 spent").contains(new Refusal(Scope.PARTY, 86_340));
    }

    /** The kiosk's 👍: its own limit — twenty in the address's window —, whichever guest's turn. */
    @Test
    void theKiosksVotes_haveTheirOwnLimit() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < 20; i++) {
            assertThat(limiter.tryAcquireKioskVote(PARTY)).isEmpty();
        }
        assertThat(limiter.tryAcquireKioskVote(PARTY)).contains(600L);
        assertThat(limiter.tryAcquireVote(IP, PARTY)).as("a phone's 👍 is its own").isEmpty();
    }

    @Test
    void oneAddress_mayAskAgain_onceItsWindowHasEnded() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire(IP, PARTY);
        }
        clock.advance(Duration.ofMinutes(10));

        assertThat(limiter.tryAcquire(IP, PARTY)).isEmpty();
    }

    @Test
    void theAddressLimit_isPerParty_andPerAddress() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire(IP, PARTY);
        }

        assertThat(limiter.tryAcquire(IP, "OTHER")).isEmpty();
        assertThat(limiter.tryAcquire("198.51.100.1", PARTY)).isEmpty();
    }

    @Test
    void theParty_isRefusedPastItsDailyLimit_whateverTheAddress() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAcquire("198.51.100." + i, PARTY)).isEmpty();
        }

        assertThat(limiter.tryAcquire("198.51.100.99", PARTY)).map(Refusal::scope).contains(Scope.PARTY);
        assertThat(limiter.tryAcquire("198.51.100.99", "OTHER")).as("another party is not affected").isEmpty();

        clock.advance(Duration.ofHours(24));
        assertThat(limiter.tryAcquire("198.51.100.99", PARTY)).isEmpty();
    }

    /**
     * The organiser's "Odblokuj prośby gości" (review 2026-10-14 W4): one guest with a script spent the party's 300 for the day and
     * the others were refused until the next day — the party's window starts again. The addresses keep theirs: the one that spent it
     * is still held by its own limit.
     */
    @Test
    void thePartysDailyLimit_canBeStartedAgain_theAddressesKeepTheirs() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire(IP, PARTY);
        }
        limiter.tryAcquire("198.51.100.1", PARTY);
        limiter.tryAcquire("198.51.100.2", PARTY);
        assertThat(limiter.isPartyLimitReached(PARTY)).isTrue();
        limiter.tryAcquire("198.51.100.3", "OTHER");

        limiter.resetParty(PARTY);

        assertThat(limiter.isPartyLimitReached(PARTY)).isFalse();
        assertThat(limiter.partyRequestsUsed(PARTY)).isZero();
        assertThat(limiter.tryAcquire("198.51.100.4", PARTY)).isEmpty();
        assertThat(limiter.tryAcquire(IP, PARTY)).as("the address that spent it: still its own limit").map(Refusal::scope)
                .contains(Scope.CLIENT);
        assertThat(limiter.partyRequestsUsed("OTHER")).as("another party untouched").isEqualTo(1);
    }

    /**
     * "Zmień kod imprezy": the party's day and its addresses' windows go on under the new code — a new code is no new day of AI
     * checks, nor a new window for the address that spent the old one. Requests the new code counted meanwhile are added.
     */
    @Test
    void aNewCode_keepsThePartysDay_andItsAddressesWindows() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire(IP, PARTY)).isEmpty();
        }
        assertThat(limiter.tryAcquire("198.51.100.4", "NEW99")).as("one counted under the new code meanwhile").isEmpty();
        clock.advance(Duration.ofMinutes(1));

        limiter.moveParty(PARTY, "NEW99");

        assertThat(limiter.partyRequestsUsed("NEW99")).isEqualTo(4);
        assertThat(limiter.partyRequestsUsed(PARTY)).isZero();
        assertThat(limiter.tryAcquire(IP, "NEW99")).as("the address that spent its window: still held")
                .contains(new Refusal(Scope.CLIENT, 540));
        assertThat(limiter.tryAcquire("192.0.2.1", "NEW99")).isEmpty();
        assertThat(limiter.isPartyLimitReached("NEW99")).as("5 a day: 3 + 1 + 1").isTrue();
        clock.advance(Duration.ofHours(24));
        assertThat(limiter.tryAcquire("192.0.2.1", "NEW99")).as("the day counted from the old code's first request").isEmpty();
    }

    /** The AI's checks of a party's wishes: all its events together, going on under a new code — no code is a new day of them. */
    @Test
    void theWishChecksOfAPartysEvents_areCountedTogether_andFollowItsNewCode() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < GuestRequestLimiter.WISH_CHECKS_A_DAY_PER_PARTY; i++) {
            assertThat(limiter.tryAcquireWishCheck(i / GuestRequestLimiter.WISH_CHECKS_A_DAY, PARTY)).as("check " + (i + 1)).isEmpty();
        }
        clock.advance(Duration.ofHours(1));
        assertThat(limiter.tryAcquireWishCheck(20, PARTY)).as("a new event").contains(23 * 3600L);

        limiter.moveParty(PARTY, "NEW99");

        assertThat(limiter.tryAcquireWishCheck(21, "NEW99")).contains(23 * 3600L);
        assertThat(limiter.tryAcquireWishCheck(22, "OTHER")).isEmpty();
        clock.advance(Duration.ofHours(23));
        assertThat(limiter.tryAcquireWishCheck(23, "NEW99")).isEmpty();
    }

    /** A window that has ended is not moved: the new code starts its own day. */
    @Test
    void aNewCode_afterThePartysDayEnded_startsItsOwn() {
        GuestRequestLimiter limiter = limiter();
        assertThat(limiter.tryAcquire(IP, PARTY)).isEmpty();
        clock.advance(Duration.ofHours(25));

        limiter.moveParty(PARTY, "NEW99");

        assertThat(limiter.partyRequestsUsed("NEW99")).isZero();
        assertThat(limiter.addressWindowsOf("NEW99")).isZero();
        assertThat(limiter.partyDays()).isEmpty();
    }

    /**
     * Once the party's day is spent, a request from a new address is refused without a window kept for that address: a flood from
     * ever new addresses (IPv6: one for each request) no longer grows the party's map in memory.
     */
    @Test
    void pastThePartysDailyLimit_newAddressesAreNotKept() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < 5; i++) {
            limiter.tryAcquire("198.51.100." + i, PARTY);
        }
        assertThat(limiter.addressWindowsOf(PARTY)).isEqualTo(5);

        for (int i = 0; i < 1000; i++) {
            assertThat(limiter.tryAcquire("2001:db8::" + Integer.toHexString(i), PARTY)).map(Refusal::scope).contains(Scope.PARTY);
        }

        assertThat(limiter.addressWindowsOf(PARTY)).as("the flood's addresses not kept").isEqualTo(5);
    }

    @Test
    void aRequestRefusedByItsAddress_doesNotCountAgainstTheParty() {
        GuestRequestLimiter limiter = limiter();
        for (int i = 0; i < 10; i++) {
            limiter.tryAcquire(IP, PARTY); // 3 pass, 7 refused by the address limit
        }

        // the party has used 3 of its 5
        assertThat(limiter.tryAcquire("198.51.100.1", PARTY)).isEmpty();
        assertThat(limiter.tryAcquire("198.51.100.2", PARTY)).isEmpty();
        assertThat(limiter.tryAcquire("198.51.100.3", PARTY)).map(Refusal::scope).contains(Scope.PARTY);
    }

    @Test
    void theDashboardReadsThePartysUse_withoutTakingAnything() {
        GuestRequestLimiter limiter = limiter();
        assertThat(limiter.partyRequestsUsed(PARTY)).isZero();
        assertThat(limiter.isPartyLimitReached(PARTY)).isFalse();

        for (int i = 0; i < 5; i++) {
            limiter.tryAcquire("198.51.100." + i, PARTY);
        }
        limiter.tryAcquire("198.51.100.99", PARTY); // refused: the count stays at the limit
        assertThat(limiter.partyRequestsUsed(PARTY)).isEqualTo(5);
        assertThat(limiter.isPartyLimitReached(PARTY)).isTrue();
        assertThat(limiter.partyRequestsUsed(PARTY)).as("reading takes nothing").isEqualTo(5);

        clock.advance(Duration.ofHours(24));
        assertThat(limiter.partyRequestsUsed(PARTY)).isZero();
        assertThat(limiter.isPartyLimitReached(PARTY)).isFalse();
    }

    @Test
    void theBusiestNetwork_isTheAddressWithTheMostRequestsInAnOpenWindow_atThisParty() {
        GuestRequestLimiter limiter = new GuestRequestLimiter(3, 10, 0, "", clock);
        assertThat(limiter.busiestClientRequestsUsed(PARTY)).isZero();

        limiter.tryAcquire("198.51.100.1", PARTY);
        limiter.tryAcquire(IP, PARTY);
        limiter.tryAcquire(IP, PARTY);
        for (int i = 0; i < 5; i++) {
            limiter.tryAcquire("198.51.100.2", "OTHER"); // another party does not count
        }
        assertThat(limiter.busiestClientRequestsUsed(PARTY)).isEqualTo(2);

        limiter.tryAcquire(IP, PARTY);
        limiter.tryAcquire(IP, PARTY); // refused: shown as the limit, not more
        assertThat(limiter.busiestClientRequestsUsed(PARTY)).isEqualTo(3);

        clock.advance(Duration.ofMinutes(10));
        assertThat(limiter.busiestClientRequestsUsed(PARTY)).as("the windows have ended").isZero();
    }

    /**
     * A flood of made-up addresses at one party (each a new window) neither pushes another party's windows out — its guest would
     * get a fresh limit — nor makes that party's dashboard read them on every poll (review 2026-10-14: all the windows of every
     * party, up to 100 000, were read every 3 s).
     */
    @Test
    void aFloodAtOneParty_leavesTheOtherPartysWindowsAlone() {
        GuestRequestLimiter limiter = new GuestRequestLimiter(3, 10, 0, "", clock);
        for (int i = 0; i < 3; i++) {
            limiter.tryAcquire(IP, PARTY);
        }

        for (int i = 0; i < 120_000; i++) {
            limiter.tryAcquire("10." + (i >> 16) + "." + ((i >> 8) & 255) + "." + (i & 255), "FLOOD");
        }

        assertThat(limiter.tryAcquire(IP, PARTY)).as("still held by its own window").isPresent();
        assertThat(limiter.busiestClientRequestsUsed(PARTY)).isEqualTo(3);
    }

    @Test
    void aLimitOfZero_isOff() {
        GuestRequestLimiter limiter = new GuestRequestLimiter(0, 10, 0, "", clock);

        for (int i = 0; i < 1000; i++) {
            assertThat(limiter.tryAcquire(IP, PARTY)).isEmpty();
        }
    }

    @Test
    void requestsInParallel_passOnlyUpToTheLimit() throws Exception {
        GuestRequestLimiter limiter = new GuestRequestLimiter(3, 10, 0, "", clock);
        int requests = 32;
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Optional<Refusal>>> results = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return limiter.tryAcquire(IP, PARTY);
                }));
            }
            start.countDown();

            int passed = 0;
            for (Future<Optional<Refusal>> result : results) {
                if (result.get().isEmpty()) {
                    passed++;
                }
            }
            assertThat(passed).isEqualTo(3);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void clientIp_isTheRemoteAddress_whenNoHeaderIsConfigured() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(IP);
        request.addHeader("CF-Connecting-IP", "198.51.100.1");

        assertThat(limiter().clientIp(request)).isEqualTo(IP);
    }

    @Test
    void clientIp_isTheConfiguredHeader_whenPresent_andTheRemoteAddressOtherwise() {
        GuestRequestLimiter limiter = new GuestRequestLimiter(3, 10, 5, "CF-Connecting-IP", clock);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.1");

        assertThat(limiter.clientIp(request)).isEqualTo("10.0.0.1");

        request.addHeader("CF-Connecting-IP", " 198.51.100.1 ");
        assertThat(limiter.clientIp(request)).isEqualTo("198.51.100.1");
    }

    /**
     * One IPv6 connection has a whole /64 of addresses and may send each request from another one: they are one address here, as at the
     * login ({@link LoginLimiter#clientKey}), so its limits hold.
     */
    @Test
    void ipv6Addresses_ofOneNetwork_areOneAddress() {
        GuestRequestLimiter limiter = new GuestRequestLimiter(3, 10, 50, "CF-Connecting-IP", clock);
        for (int i = 1; i <= 3; i++) {
            assertThat(limiter.tryAcquire(limiter.clientIp(from("2001:db8:1:2:aaaa::" + i)), PARTY)).isEmpty();
        }
        assertThat(limiter.tryAcquire(limiter.clientIp(from("2001:db8:1:2:bbbb:cccc:dddd:eeee")), PARTY)).as("the same /64")
                .map(Refusal::scope).contains(Scope.CLIENT);
        assertThat(limiter.tryAcquire(limiter.clientIp(from("2001:db8:1:3::1")), PARTY)).as("another network").isEmpty();
        assertThat(limiter.clientIp(from("not an address"))).as("a header gone wrong: as it is").isEqualTo("not an address");

        // the same without the header: the connection's own address
        MockHttpServletRequest direct = new MockHttpServletRequest();
        direct.setRemoteAddr("2001:db8:1:2:ffff::9");
        assertThat(limiter.clientIp(direct)).isEqualTo(limiter.clientIp(from("2001:db8:1:2::1")));
    }

    private static MockHttpServletRequest from(String address) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("CF-Connecting-IP", address);
        return request;
    }

    /** A party whose organiser has Pro has a larger day; the panel is told that party's own limit. */
    @Test
    void aPartyWithPro_hasItsOwnLargerDay() {
        GuestRequestLimiter limiter = new GuestRequestLimiter(0, 10, 3, "", 300, clock, 5, "PRO01"::equals);

        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAcquire(IP, "PRO01")).as("Pro's request %d", i + 1).isEmpty();
        }
        assertThat(limiter.tryAcquire(IP, "PRO01")).map(Refusal::scope).contains(Scope.PARTY);
        assertThat(limiter.perPartyLimit("PRO01")).isEqualTo(5);
        assertThat(limiter.partyRequestsUsed("PRO01")).isEqualTo(5);
        assertThat(limiter.isPartyLimitReached("PRO01")).isTrue();

        for (int i = 0; i < 3; i++) {
            assertThat(limiter.tryAcquire(IP, PARTY)).isEmpty();
        }
        assertThat(limiter.tryAcquireKiosk(PARTY)).as("Free: the smaller day, the kiosk's requests in it too")
                .map(Refusal::scope).contains(Scope.PARTY);
        assertThat(limiter.perPartyLimit(PARTY)).isEqualTo(3);
        assertThat(limiter.isPartyLimitReached(PARTY)).isTrue();
    }

    /** The guests' 👍 have a limit of their own per address and party: a vote never uses up a request, nor the other way round. */
    @Test
    void votes_haveTheirOwnLimitPerAddress_apartFromTheRequests() {
        GuestRequestLimiter limiter = new GuestRequestLimiter(3, 10, 5, "", 2, clock);

        assertThat(limiter.tryAcquireVote(IP, PARTY)).isEmpty();
        assertThat(limiter.tryAcquireVote(IP, PARTY)).isEmpty();
        assertThat(limiter.tryAcquireVote(IP, PARTY)).as("two votes per window").contains(600L);
        assertThat(limiter.tryAcquireVote("198.51.100.1", PARTY)).as("another network").isEmpty();
        assertThat(limiter.tryAcquire(IP, PARTY)).as("the requests are counted apart").isEmpty();

        clock.advance(Duration.ofMinutes(10));
        assertThat(limiter.tryAcquireVote(IP, PARTY)).as("a new window").isEmpty();
    }

    /**
     * A limit reached is written to the log once, naming the party — never the guest's address (the privacy pages: "never … in
     * its own logs") nor the secret of a wishes' link.
     */
    @Test
    void aLimitReached_isLogged_withoutTheAddress_orTheWishesSecret(CapturedOutput output) {
        GuestRequestLimiter limiter = new GuestRequestLimiter(1, 10, 50, "", 1, clock);
        String token = "s3cretWishesToken";

        limiter.tryAcquire(IP, PARTY);
        limiter.tryAcquire(IP, PARTY);
        limiter.tryAcquireVote(IP, PARTY);
        limiter.tryAcquireVote(IP, PARTY);
        for (int i = 0; i <= GuestRequestLimiter.WISHES_PER_ADDRESS; i++) {
            limiter.tryAcquireWish(IP, token, 5);
        }

        assertThat(output.getOut()).contains("Guest request limit of 1 per PT10M reached for 'one address @ " + PARTY + "'")
                .contains("reached for 'one address's votes @ " + PARTY + "'")
                .contains("reached for 'one address @ a wishes' link'")
                .doesNotContain(IP).doesNotContain(token);
    }
}
