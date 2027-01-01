package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.service.DjService;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.model.StaffPermission;
import com.scan2play.service.PartySettingsCommandService;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.PlayHistoryService;
import com.scan2play.service.PushNotificationService;
import com.scan2play.service.QrCodeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ExtendedModelMap;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The X-Guest-Limits header of the queue poll (review item 4.1): the dashboard shows a warning while a server limit stops guest
 * songs, and it learns that from every poll — the 204s too, since reaching a limit does not change the queue.
 */
class DjDashboardControllerGuestLimitsTest {

    private static final String PARTY = "ABC12";
    private static final String VERSION = DjDashboardController.queueVersion("3-42");

    private DjService djService;
    private DjSessionHelper sessionHelper;
    private GuestRequestLimiter limiter;
    private DjDashboardController controller;
    private PartySettingsEntity party;
    private final com.scan2play.service.AiHealthMonitor aiHealth = new com.scan2play.service.AiHealthMonitor();

    @BeforeEach
    void setUp() {
        djService = mock(DjService.class);
        sessionHelper = mock(DjSessionHelper.class);
        limiter = mock(GuestRequestLimiter.class);
        controller = new DjDashboardController(djService, mock(PartySettingsCommandService.class), mock(QrCodeService.class), sessionHelper,
                mock(PlayHistoryService.class), limiter, mock(PushNotificationService.class), mock(com.scan2play.service.PartyStaffService.class), mock(com.scan2play.service.StaffInvitationService.class), com.scan2play.service.Plans.off(), aiHealth, com.scan2play.service.PartySchedules.texts(), mock(com.scan2play.service.WelcomeEmailService.class), com.scan2play.service.FreeAiLimit.off(), org.mockito.Mockito.mock(com.scan2play.service.WishService.class), org.mockito.Mockito.mock(com.scan2play.service.PollService.class), org.mockito.Mockito.mock(com.scan2play.service.EventPlanService.class), org.mockito.Mockito.mock(com.scan2play.service.WishPickList.class));
        when(djService.getQueueFingerprint(PARTY)).thenReturn("3-42");
        when(djService.getWaiting(PARTY)).thenReturn(List.of());
        party = PartySettingsEntity.builder().partyCode(PARTY).active(true).build();
        when(sessionHelper.access(eq(PARTY), any(), any())).thenReturn(new PartyStaffService.Access(party, true, StaffPermission.all()));
    }

    /** Polls the queue; {@code unchanged} = the client already has this version (the answer is a 204). */
    private MockHttpServletResponse poll(boolean unchanged) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (unchanged) request.addHeader(DjDashboardController.QUEUE_VERSION_HEADER, VERSION);
        MockHttpServletResponse response = new MockHttpServletResponse();
        controller.getDashboardUpdates(PARTY, new ExtendedModelMap(), request, response, null, new MockHttpSession());
        return response;
    }

    @Test
    void noLimitReached_sayNone() {
        MockHttpServletResponse response = poll(true);

        assertThat(response.getStatus()).isEqualTo(204);
        assertThat(response.getHeader(DjDashboardController.GUEST_LIMITS_HEADER)).isEqualTo("none");
    }

    @Test
    void aReachedLimit_isOnA204_too() {
        when(limiter.isPartyLimitReached(PARTY)).thenReturn(true);

        MockHttpServletResponse response = poll(true);

        assertThat(response.getStatus()).isEqualTo(204);
        assertThat(response.getHeader(DjDashboardController.GUEST_LIMITS_HEADER)).isEqualTo("party-full");
    }

    /**
     * The proxies in front of the server take an {@code ETag} off a page's answer, so the panel has none to send back: the version goes
     * in a header of our own, and an {@code If-None-Match} says nothing here.
     */
    @Test
    void theVersion_isAHeaderOfOurOwn_notTheETagTheProxiesTakeAway() {
        MockHttpServletResponse unchanged = poll(true);
        assertThat(unchanged.getStatus()).isEqualTo(204);
        assertThat(unchanged.getHeader(DjDashboardController.QUEUE_VERSION_HEADER)).isEqualTo(VERSION);
        assertThat(unchanged.getHeader("ETag")).as("a strong one would also keep Tomcat from compressing the queue").isNull();
        assertThat(poll(false).getHeader("ETag")).isNull();
    }

    /**
     * The rows say "dziś" and "wczoraj", and how many the next clearing takes: a panel open past midnight, or past the clearing at 04:40,
     * gets them anew, with the queue as it was.
     */
    @Test
    void midnightAndTheClearing_areNewVersionsOfTheQueue() {
        java.util.function.Function<String, String> version = polishTime -> DjDashboardController.queueVersion("3-42",
                java.time.LocalDateTime.parse(polishTime).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant());

        assertThat(version.apply("2026-12-31T20:00:00")).isEqualTo(version.apply("2026-12-31T23:59:59"));
        assertThat(version.apply("2027-01-01T00:00:00")).isNotEqualTo(version.apply("2026-12-31T23:59:59"));
        assertThat(version.apply("2027-01-01T04:40:00")).isNotEqualTo(version.apply("2027-01-01T04:39:59"));
    }

    @Test
    void aFullAnswer_carriesTheHeader() {
        when(limiter.isPartyLimitReached(PARTY)).thenReturn(true);

        MockHttpServletResponse response = poll(false);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader(DjDashboardController.QUEUE_VERSION_HEADER)).isEqualTo(VERSION);
        assertThat(response.getHeader(DjDashboardController.GUEST_LIMITS_HEADER)).isEqualTo("party-full");
    }

    /**
     * The review of 2026-10-21, O2 (the owner, 2026-10-24): three requests in a row the AI did not judge — the bar "AI chwilowo nie
     * ocenia próśb" above the queue of every panel, from the same header (a 204 too), alongside a reached limit; gone with an answer.
     */
    @Test
    void theAiDown_isAFlagOfEveryAnswer_untilTheAiAnswersAgain() {
        for (int i = 0; i < 3; i++) {
            aiHealth.recordUnchecked();
        }
        assertThat(poll(true).getHeader(DjDashboardController.GUEST_LIMITS_HEADER)).isEqualTo("ai-down");
        when(limiter.isPartyLimitReached(PARTY)).thenReturn(true);
        assertThat(poll(false).getHeader(DjDashboardController.GUEST_LIMITS_HEADER)).isEqualTo("party-full,ai-down");

        aiHealth.recordAnswered();
        assertThat(poll(true).getHeader(DjDashboardController.GUEST_LIMITS_HEADER)).isEqualTo("party-full");
    }

    @Test
    void theUseOfTheLimits_isOnEveryAnswer_a204Too() {
        when(limiter.busiestClientRequestsUsed(PARTY)).thenReturn(24);
        when(limiter.partyRequestsUsed(PARTY)).thenReturn(5);

        // no third number while no Free plan's limit applies (the plans off): the header as before, which a panel opened before a
        // deploy — its polling.js takes exactly two numbers — still reads
        assertThat(poll(true).getHeader(DjDashboardController.GUEST_LIMITS_USE_HEADER)).isEqualTo("24,5");
        assertThat(poll(false).getHeader(DjDashboardController.GUEST_LIMITS_USE_HEADER)).isEqualTo("24,5");
    }

    /** The party ended in another window (the DJ's phone): every window learns it from its next poll, a 204 too. */
    @Test
    void whetherThePartyIsOpen_isOnEveryAnswer_a204Too() {
        assertThat(poll(true).getHeader(DjDashboardController.PARTY_ACTIVE_HEADER)).isEqualTo("true");

        party.setActive(false);
        assertThat(poll(true).getHeader(DjDashboardController.PARTY_ACTIVE_HEADER)).isEqualTo("false");
        assertThat(poll(false).getHeader(DjDashboardController.PARTY_ACTIVE_HEADER)).isEqualTo("false");
    }

    /** The hosts' wish list changed (V29): the queue is sent again, so a waiting song gets its ⭐ with nothing else changed. */
    @Test
    void aChangeOfTheHostsWishes_isANewVersionOfTheQueue() {
        party.setHostWanted("Hej sokoły");
        MockHttpServletResponse withWishes = poll(true);
        assertThat(withWishes.getStatus()).as("the old version is not this one any more").isEqualTo(200);
        String version = withWishes.getHeader(DjDashboardController.QUEUE_VERSION_HEADER);

        party.setHostWanted("Hej sokoły\nAkcent");
        assertThat(poll(false).getHeader(DjDashboardController.QUEUE_VERSION_HEADER)).isNotEqualTo(version).startsWith("q-3-42-w");
    }
    /**
     * The organiser's plan changes, the queue stays (V35): Free and Pro are two versions of the rows (without Pro no "💸" and no ⭐),
     * so the window that had Pro's rows gets the Free ones, not a 204.
     */
    @Test
    void aChangeOfThePlan_isANewVersionOfTheQueue() {
        party.setOwnerId("organiser");
        party.setHostWanted("Hej sokoły");
        String pro = versionWith(com.scan2play.service.Plans.enforced("organiser"));
        String free = versionWith(com.scan2play.service.Plans.enforced());

        assertThat(pro).isEqualTo(DjDashboardController.queueVersion("3-42-w" + Integer.toHexString("Hej sokoły".hashCode())));
        assertThat(free).as("no hosts' wishes, no tips").isEqualTo(DjDashboardController.queueVersion("3-42-f")).isNotEqualTo(pro);
    }

    /** The Free plan's AI checks of the evening (FreeAiLimit): the poll says how many, and "ai-limit" once they are used. */
    @Test
    void theFreePlansAiChecks_areOnEveryAnswer_andTheirLimitIsAFlag() {
        party.setOwnerId("organiser");
        com.scan2play.service.PlanService plans = com.scan2play.service.Plans.enforced();
        com.scan2play.service.FreeAiLimit freeAi = new com.scan2play.service.FreeAiLimit(2, plans);
        controller = new DjDashboardController(djService, mock(PartySettingsCommandService.class), mock(QrCodeService.class), sessionHelper,
                mock(PlayHistoryService.class), limiter, mock(PushNotificationService.class), mock(com.scan2play.service.PartyStaffService.class),
                mock(com.scan2play.service.StaffInvitationService.class), plans, new com.scan2play.service.AiHealthMonitor(), com.scan2play.service.PartySchedules.texts(), mock(com.scan2play.service.WelcomeEmailService.class), freeAi, org.mockito.Mockito.mock(com.scan2play.service.WishService.class), org.mockito.Mockito.mock(com.scan2play.service.PollService.class), org.mockito.Mockito.mock(com.scan2play.service.EventPlanService.class), org.mockito.Mockito.mock(com.scan2play.service.WishPickList.class));
        freeAi.tryAcquire(party);
        assertThat(poll(true).getHeader(DjDashboardController.GUEST_LIMITS_USE_HEADER)).isEqualTo("0,0,1");
        assertThat(poll(true).getHeader(DjDashboardController.GUEST_LIMITS_HEADER)).isEqualTo("none");

        freeAi.tryAcquire(party);
        freeAi.tryAcquire(party);
        assertThat(poll(true).getHeader(DjDashboardController.GUEST_LIMITS_USE_HEADER)).endsWith(",3");
        assertThat(poll(false).getHeader(DjDashboardController.GUEST_LIMITS_HEADER)).isEqualTo("ai-limit");
    }

    private String versionWith(com.scan2play.service.PlanService plans) {
        controller = new DjDashboardController(djService, mock(PartySettingsCommandService.class), mock(QrCodeService.class), sessionHelper,
                mock(PlayHistoryService.class), limiter, mock(PushNotificationService.class), mock(com.scan2play.service.PartyStaffService.class),
                mock(com.scan2play.service.StaffInvitationService.class), plans, new com.scan2play.service.AiHealthMonitor(), com.scan2play.service.PartySchedules.texts(), mock(com.scan2play.service.WelcomeEmailService.class), com.scan2play.service.FreeAiLimit.off(), org.mockito.Mockito.mock(com.scan2play.service.WishService.class), org.mockito.Mockito.mock(com.scan2play.service.PollService.class), org.mockito.Mockito.mock(com.scan2play.service.EventPlanService.class), org.mockito.Mockito.mock(com.scan2play.service.WishPickList.class));
        return poll(false).getHeader(DjDashboardController.QUEUE_VERSION_HEADER);
    }
}
