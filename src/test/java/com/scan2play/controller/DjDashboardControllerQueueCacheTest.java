package com.scan2play.controller;

import com.scan2play.config.AppConfig;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.entity.SongRequestEntity;
import com.scan2play.model.StaffPermission;
import com.scan2play.repository.PartySettingsRepository;
import com.scan2play.repository.SongRequestRepository;
import com.scan2play.service.DjService;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.PartySettingsCommandService;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.Plans;
import com.scan2play.service.PlayHistoryService;
import com.scan2play.service.PushNotificationService;
import com.scan2play.service.QrCodeService;
import com.scan2play.service.SongRequestCommandService;
import com.scan2play.service.StaffInvitationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.ui.ExtendedModelMap;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

/**
 * The DJ's queue poll with the real 3 s cache of the waiting requests ({@code dashboardQueue}, {@link AppConfig}) — review
 * 2026-10-14 K1: the guest page fills that cache too, and a guest's request committed within its 3 s must not be answered with
 * the new version over the old list. That froze the DJ's queue: every later poll matched the version and got a 204, and the
 * request stayed invisible until something else changed the queue.
 */
@SpringJUnitConfig(DjDashboardControllerQueueCacheTest.Config.class)
class DjDashboardControllerQueueCacheTest {

    private static final String PARTY = "ABC12";

    @Configuration
    @EnableCaching
    static class Config {
        @Bean
        CacheManager cacheManager() {
            return new AppConfig().cacheManager();
        }

        @Bean
        SongRequestRepository songRequestRepository() {
            return mock(SongRequestRepository.class);
        }

        @Bean
        DjService djService(SongRequestRepository songRequestRepository, CacheManager cacheManager) {
            return new DjService(songRequestRepository, mock(com.scan2play.repository.SongRequestDedicationRepository.class), cacheManager,
                mock(com.scan2play.service.DjLibraryService.class), mock(com.scan2play.service.DeckSetService.class));
        }

        @Bean
        SongRequestCommandService songRequestCommandService(SongRequestRepository songRequestRepository, DjService djService) {
            PartySettingsRepository parties = mock(PartySettingsRepository.class);
            when(parties.existsByPartyCode(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
            return new SongRequestCommandService(songRequestRepository, mock(com.scan2play.repository.SongRequestDedicationRepository.class), parties, djService);
        }
    }

    @Autowired
    private SongRequestRepository songRequestRepository;
    @Autowired
    private DjService djService;
    @Autowired
    private CacheManager cacheManager;
    @Autowired
    private SongRequestCommandService commands;

    private DjDashboardController controller;
    private com.scan2play.service.EventPlanService eventPlans;

    @BeforeEach
    void setUp() {
        reset(songRequestRepository);
        cacheManager.getCache(DjService.QUEUE_CACHE).clear();
        eventPlans = mock(com.scan2play.service.EventPlanService.class);
        DjSessionHelper sessionHelper = mock(DjSessionHelper.class);
        PartySettingsEntity party = PartySettingsEntity.builder().partyCode(PARTY).active(true).build();
        when(sessionHelper.access(eq(PARTY), any(), any())).thenReturn(new PartyStaffService.Access(party, true, StaffPermission.all()));
        controller = new DjDashboardController(djService, mock(PartySettingsCommandService.class), mock(QrCodeService.class),
                sessionHelper, mock(PlayHistoryService.class), mock(GuestRequestLimiter.class), mock(PushNotificationService.class),
                mock(PartyStaffService.class), mock(StaffInvitationService.class), Plans.off(), new com.scan2play.service.AiHealthMonitor(), com.scan2play.service.PartySchedules.texts(), mock(com.scan2play.service.WelcomeEmailService.class), com.scan2play.service.FreeAiLimit.off(), org.mockito.Mockito.mock(com.scan2play.service.WishService.class), org.mockito.Mockito.mock(com.scan2play.service.PollService.class), eventPlans, org.mockito.Mockito.mock(com.scan2play.service.WishPickList.class));
    }

    private static SongRequestEntity waiting(long id, String name) {
        return SongRequestEntity.builder().id(id).partyCode(PARTY).songName(name).decision(DjService.DECISION_ACCEPTED)
                .requestedAt(Instant.now()).build();
    }

    /** The queue in the database is now {@code songs}, with the fingerprint {@code fingerprint}. */
    private void queueIs(String fingerprint, SongRequestEntity... songs) {
        when(songRequestRepository.computeFingerprint(eq(PARTY), anyCollection())).thenReturn(fingerprint);
        when(songRequestRepository.findTop400ByPartyCodeAndDecisionInOrderByRequestedAtAsc(eq(PARTY), anyCollection()))
                .thenReturn(List.of(songs));
    }

    private record Answer(int status, String version, List<SongRequestEntity> queue) {
    }

    @SuppressWarnings("unchecked")
    private Answer poll(String version) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (version != null) request.addHeader(DjDashboardController.QUEUE_VERSION_HEADER, version);
        MockHttpServletResponse response = new MockHttpServletResponse();
        ExtendedModelMap model = new ExtendedModelMap();
        controller.getDashboardUpdates(PARTY, model, request, response, null, new MockHttpSession());
        return new Answer(response.getStatus(), response.getHeader(DjDashboardController.QUEUE_VERSION_HEADER), (List<SongRequestEntity>) model.get(ViewAttributes.HISTORY));
    }

    @Test
    void aRequestCommittedWhileTheQueueIsCached_reachesTheDj_andThePollDoesNotFreeze() {
        SongRequestEntity first = waiting(12, "Wilki - Baśka");
        queueIs("1-12-a", first);
        Answer before = poll(null);
        assertThat(before.queue()).extracting(SongRequestEntity::getId).containsExactly(12L);

        // a guest opens the party page: the cache holds the queue of one song
        assertThat(djService.getDashboardQueue(PARTY)).hasSize(1);
        // …and another guest's request commits within the cache's 3 s
        queueIs("2-13-b", first, waiting(13, "sanah - Szampan"));

        Answer changed = poll(before.version());
        assertThat(changed.status()).isEqualTo(200);
        assertThat(changed.queue()).as("the list the new version stands for").extracting(SongRequestEntity::getId)
                .containsExactly(12L, 13L);
        // the next poll with that version: nothing new, and nothing was hidden behind it
        assertThat(poll(changed.version()).status()).isEqualTo(204);
    }

    /**
     * Tonight's party plan (V77): a request for one of its songs is marked "📋 z planu" — the poll's rows get the plan's songs, and a
     * change of them (the hosts or the DJ saved the plan) changes the version, so the queue as it was comes again with its marks.
     */
    @Test
    void tonightsPlansSongs_markTheQueue_andTheirChangeSendsItAgain() {
        queueIs("1-12-a", waiting(12, "Wilki - Baśka"));
        Answer before = poll(null);
        assertThat(poll(before.version()).status()).isEqualTo(204);

        when(eventPlans.tonightSongs(eq(PARTY), any())).thenReturn("Wilki - Baśka\nZespół - Na Koniec");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(DjDashboardController.QUEUE_VERSION_HEADER, before.version());
        MockHttpServletResponse response = new MockHttpServletResponse();
        ExtendedModelMap model = new ExtendedModelMap();
        controller.getDashboardUpdates(PARTY, model, request, response, null, new MockHttpSession());

        assertThat(response.getStatus()).as("the plan changed: the rows again").isEqualTo(200);
        assertThat(response.getHeader(DjDashboardController.QUEUE_VERSION_HEADER)).isNotEqualTo(before.version());
        com.scan2play.util.SongList songs = (com.scan2play.util.SongList) model.get(ViewAttributes.PLAN_SONGS);
        assertThat(songs.matches("Wilki - Baśka")).isTrue();
        assertThat(songs.matches("sanah - Szampan")).isFalse();
    }

    /**
     * Every answer of the poll, a 204 too, carries tonight's plan's version: "-" without a plan, another text when there is one or it
     * changes — the panel says "Plan wieczoru się zmienił" (plan-card.js).
     */
    @Test
    void everyAnswer_carriesTonightsPlansVersion() {
        queueIs("1-12-a", waiting(12, "Wilki - Baśka"));
        Answer first = poll(null);
        MockHttpServletResponse none = new MockHttpServletResponse();
        MockHttpServletRequest again = new MockHttpServletRequest();
        again.addHeader(DjDashboardController.QUEUE_VERSION_HEADER, first.version());
        controller.getDashboardUpdates(PARTY, new ExtendedModelMap(), again, none, null, new MockHttpSession());
        assertThat(none.getStatus()).isEqualTo(204);
        assertThat(none.getHeader(DjDashboardController.PLAN_TONIGHT_HEADER)).isEqualTo("-");

        com.scan2play.service.EventPlanService.Tonight tonight = new com.scan2play.service.EventPlanService.Tonight(7L, "Wesele",
                java.time.LocalDate.of(2027, 6, 12), List.of(new com.scan2play.service.EventPlanService.Moment("Tort", null, null, null)),
                null, null, List.of());
        when(eventPlans.tonight(eq(PARTY), any())).thenReturn(java.util.Optional.of(tonight));
        MockHttpServletResponse planned = new MockHttpServletResponse();
        controller.getDashboardUpdates(PARTY, new ExtendedModelMap(), again, planned, null, new MockHttpSession());
        assertThat(planned.getHeader(DjDashboardController.PLAN_TONIGHT_HEADER)).isEqualTo(DjDashboardController.planVersion(tonight))
                .isNotEqualTo("-");
    }

    /**
     * Tonight's event's lists mark the queue by themselves, and a ★ the DJ gives or takes back sends the rows again — but is no change of
     * the plan: the panel would say so to the DJ who has just picked a song.
     */
    @Test
    void tonightsLists_markTheQueue_andAStarIsNoNewPlan() {
        queueIs("1-12-a", waiting(12, "Wilki - Baśka"));
        com.scan2play.service.EventPlanService.Tonight listed = new com.scan2play.service.EventPlanService.Tonight(7L, "Wesele",
                java.time.LocalDate.of(2027, 6, 12), List.of(), "Akcent", null, List.of());
        when(eventPlans.tonight(eq(PARTY), any())).thenReturn(java.util.Optional.of(listed));
        Answer before = poll(null);
        assertThat(poll(before.version()).status()).isEqualTo(204);

        com.scan2play.service.EventPlanService.Tonight picked = new com.scan2play.service.EventPlanService.Tonight(7L, "Wesele",
                listed.evening(), List.of(), "Akcent", null, List.of("Wilki - Baśka"));
        when(eventPlans.tonight(eq(PARTY), any())).thenReturn(java.util.Optional.of(picked));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(DjDashboardController.QUEUE_VERSION_HEADER, before.version());
        ExtendedModelMap model = new ExtendedModelMap();
        MockHttpServletResponse response = new MockHttpServletResponse();
        controller.getDashboardUpdates(PARTY, model, request, response, null, new MockHttpSession());

        assertThat(response.getStatus()).as("a ★: the rows again").isEqualTo(200);
        com.scan2play.service.EveningLists lists = (com.scan2play.service.EveningLists) model.get(ViewAttributes.EVENING_LISTS);
        assertThat(lists.picks("Wilki - Baśka")).isTrue();
        assertThat(lists.blocks("Akcent - Przekorny los")).isTrue();
        assertThat(DjDashboardController.planVersion(picked)).isEqualTo(DjDashboardController.planVersion(listed)).isNotEqualTo("-");
    }

    /** The guests' list (the same cache) shows a new request, or one more vote, with its next read — not up to 3 s later. */
    @Test
    void aGuestsRequestOrVote_isInTheGuestsListAtOnce() {
        SongRequestEntity first = waiting(12, "Wilki - Baśka");
        queueIs("1-12-a", first);
        assertThat(djService.getDashboardQueue(PARTY)).hasSize(1);

        SongRequestEntity request = waiting(0, "sanah - Szampan");
        request.setId(null);
        when(songRequestRepository.save(request)).thenReturn(waiting(13, "sanah - Szampan"));
        assertThat(commands.saveOrVote(request, Set.of()).outcome()).isEqualTo(SongRequestCommandService.Outcome.NEW);
        queueIs("2-13-b", first, waiting(13, "sanah - Szampan"));   // committed
        assertThat(djService.getDashboardQueue(PARTY)).extracting(SongRequestEntity::getId).containsExactly(12L, 13L);

        // the same song again: a vote on the waiting one
        when(songRequestRepository.addVote(12L)).thenReturn(1);
        assertThat(commands.saveOrVote(waiting(0, "wilki baśka"), Set.of()).outcome()).isEqualTo(SongRequestCommandService.Outcome.VOTE);
        SongRequestEntity voted = waiting(12, "Wilki - Baśka");
        voted.setVotes(2);
        queueIs("2-13-c", voted, waiting(13, "sanah - Szampan"));   // committed
        assertThat(djService.getDashboardQueue(PARTY)).extracting(SongRequestEntity::getVotes).containsExactly(2, 1);
    }
}
