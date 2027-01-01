package com.scan2play.service;

import com.scan2play.PostgresIntegrationTest;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.GuestTheme;
import com.scan2play.repository.PartySettingsRepository;
import com.scan2play.service.EventPlanService.Moment;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "Plan imprezy" (V77) on a real PostgreSQL: a save replaces the moments whole and keeps their order, two saves at once leave one of
 * the two plans (never a mix), a save made from an older version of the plan writes nothing, the hosts' link writes only while it is
 * the event's — a new one makes the old dead — and only so often, a template only starts an empty plan, tonight's plan is the day's
 * event started last, and the plan goes with its event.
 */
class EventPlanIT extends PostgresIntegrationTest {

    @Autowired EventPlanService plans;
    @Autowired WishService wishes;
    @Autowired PartySettingsRepository parties;
    @Autowired JdbcTemplate jdbc;

    private WishService.Event event() {
        String code = newPartyCode('E');
        parties.saveAndFlush(PartySettingsEntity.builder().partyCode(code).ownerId("plan-" + code).active(true).build());
        return wishes.create(code, "Wesele Ani i Kuby", WishService.today().plusDays(30), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
    }

    private static Moment moment(String label) {
        return new Moment(label, null, null, null);
    }

    @Test
    void aSave_replacesTheMomentsWhole_inTheirOrder_andSaysWhoSaved() {
        WishService.Event event = event();
        plans.save(event.id(), List.of(moment("A"), moment("B"), moment("C")), "Akcent\nAkcent", null, EventPlanService.BY_DJ);
        plans.save(event.id(), List.of(new Moment("Tort", LocalTime.of(23, 0), "Ktoś - Coś", "DJ wybiera"), moment("Oczepiny")),
                "Akcent", "Wilki - Baśka", EventPlanService.BY_DJ);

        EventPlanService.Plan plan = plans.plan(event.id());

        assertThat(plan.moments()).containsExactly(new Moment("Tort", LocalTime.of(23, 0), "Ktoś - Coś", "DJ wybiera"),
                moment("Oczepiny"));
        assertThat(plan.blocked()).isEqualTo("Akcent");
        assertThat(plan.wanted()).isEqualTo("Wilki - Baśka");
        assertThat(plan.savedBy()).isEqualTo("dj");
        assertThat(plan.savedAt()).isNotNull();
    }

    @Test
    void twoSavesAtOnce_leaveOneOfThePlans_neverAMix() throws Exception {
        WishService.Event event = event();
        List<Moment> first = List.of(moment("1a"), moment("1b"), moment("1c"));
        List<Moment> second = List.of(moment("2a"), moment("2b"));
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Void>> saves = new java.util.ArrayList<>();
            for (int i = 0; i < 16; i++) {
                List<Moment> mine = i % 2 == 0 ? first : second;
                Callable<Void> save = () -> {
                    start.await();
                    plans.save(event.id(), mine, null, null, EventPlanService.BY_HOSTS);
                    return null;
                };
                saves.add(pool.submit(save));
            }
            start.countDown();
            for (Future<Void> save : saves) {
                save.get();
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(plans.plan(event.id()).moments()).isIn(first, second);
    }

    @Test
    void theHostsLink_writesWhileItIsTheEvents_aNewOneMakesTheOldDead() {
        WishService.Event event = event();
        assertThat(plans.hostToken(event.partyCode(), event.id())).isEmpty();
        assertThat(plans.newHostLink(event.partyCode(), event.id())).isTrue();
        String old = plans.hostToken(event.partyCode(), event.id()).orElseThrow();
        assertThat(plans.byHostToken(old)).contains(new EventPlanService.HostEvent(event.id(), event.partyCode()));
        assertThat(plans.saveByHosts(old, List.of(moment("Pierwszy taniec")), null, "Akcent", null)).isEqualTo(EventPlanService.Saved.SAVED);
        assertThat(plans.plan(event.id()).savedBy()).isEqualTo("hosts");

        assertThat(plans.newHostLink(event.partyCode(), event.id())).isTrue();
        assertThat(plans.byHostToken(old)).isEmpty();
        assertThat(plans.saveByHosts(old, List.of(moment("nadpisane")), null, null, null)).isEqualTo(EventPlanService.Saved.GONE);
        assertThat(plans.plan(event.id()).moments()).containsExactly(moment("Pierwszy taniec"));

        assertThat(plans.removeHostLink(event.partyCode(), event.id())).isTrue();
        assertThat(plans.hostToken(event.partyCode(), event.id())).isEmpty();
        assertThat(plans.newHostLink("ZZZZZ", event.id())).as("another party's event").isFalse();
        assertThat(plans.byHostToken("x".repeat(33))).isEmpty();
    }

    /**
     * V91: a hosts' save is new to the DJ's side until the plan's page is opened ({@code markSeen}), again after the next hosts' save;
     * the DJ's own save, a past evening and another party's event are not.
     */
    @Test
    void theHostsSave_isNewUntilTheDjOpensThePlan_andAgainAfterTheNext() {
        WishService.Event event = event();
        java.time.Instant now = java.time.Instant.now();
        assertThat(plans.hostChanges(event.partyCode(), now, 3)).as("never saved").isEmpty();
        assertThat(plans.markSeen(event.id())).as("nothing to see").isFalse();

        plans.save(event.id(), List.of(moment("Tort")), null, null, EventPlanService.BY_HOSTS);
        assertThat(plans.hostChanges(event.partyCode(), now, 3)).singleElement().satisfies(change -> {
            assertThat(change.eventId()).isEqualTo(event.id());
            assertThat(change.name()).isEqualTo("Wesele Ani i Kuby");
            assertThat(change.savedAt()).isEqualTo(plans.plan(event.id()).savedAt());
        });
        assertThat(plans.markSeen(event.id())).as("new: seen now").isTrue();
        assertThat(plans.markSeen(event.id())).as("seen already: nothing written").isFalse();
        assertThat(plans.hostChanges(event.partyCode(), now, 3)).isEmpty();

        plans.save(event.id(), List.of(moment("Tort"), moment("Oczepiny")), null, null, EventPlanService.BY_HOSTS);
        assertThat(plans.hostChanges(event.partyCode(), now, 3)).as("the next hosts' save is new again").hasSize(1);
        plans.save(event.id(), List.of(moment("Tort")), null, null, EventPlanService.BY_DJ);
        assertThat(plans.hostChanges(event.partyCode(), now, 3)).as("the DJ saved last: nothing to see").isEmpty();

        plans.save(event.id(), List.of(moment("Tort")), null, null, EventPlanService.BY_HOSTS);
        java.time.Instant afterTheEvening = event.date().plusDays(1).atTime(12, 0).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant();
        assertThat(plans.hostChanges(event.partyCode(), afterTheEvening, 3)).as("a past evening's plan").isEmpty();
        assertThat(plans.hostChanges("ZZZZZ", now, 3)).as("another party").isEmpty();
    }

    /** V91: "seen" keeps which save was seen, not the clock — a save with an earlier {@code plan_saved_at} is still new. */
    @Test
    void seen_isTheSaveThatWasSeen_notTheClock() {
        WishService.Event event = event();
        plans.save(event.id(), List.of(moment("Tort")), null, null, EventPlanService.BY_HOSTS);
        assertThat(plans.markSeen(event.id())).isTrue();
        assertThat(jdbc.queryForObject("SELECT plan_seen_at = plan_saved_at FROM wish_event WHERE id = ?", Boolean.class, event.id()))
                .as("the save seen, copied").isTrue();

        // a hosts' save whose transaction started before the page was opened: its now() is earlier than the one seen
        plans.save(event.id(), List.of(moment("Tort"), moment("Oczepiny")), null, null, EventPlanService.BY_HOSTS);
        jdbc.update("UPDATE wish_event SET plan_saved_at = plan_seen_at - interval '1 second' WHERE id = ?", event.id());
        assertThat(plans.hostChanges(event.partyCode(), java.time.Instant.now(), 3)).as("not the save seen: new").hasSize(1);
        assertThat(plans.markSeen(event.id())).isTrue();
        assertThat(plans.hostChanges(event.partyCode(), java.time.Instant.now(), 3)).isEmpty();
    }

    /** V91: only the party's own events, the latest save first, as many as asked. */
    @Test
    void theHostsChanges_areThePartys_latestFirst_atMostTheLimit() {
        WishService.Event first = event();
        WishService.Event second = wishes.create(first.partyCode(), "Osiemnastka Oli", WishService.today().plusDays(20), GuestTheme.CLASSIC, WishService.PER_GUEST, true)
                .orElseThrow();
        WishService.Event third = wishes.create(first.partyCode(), "Chrzciny", WishService.today().plusDays(10), GuestTheme.CLASSIC, WishService.PER_GUEST, true)
                .orElseThrow();
        WishService.Event elsewhere = event();
        for (WishService.Event e : List.of(second, first, third, elsewhere)) {
            plans.save(e.id(), List.of(moment("Tort")), null, null, EventPlanService.BY_HOSTS);
            jdbc.update("UPDATE wish_event SET plan_saved_at = plan_saved_at + make_interval(secs => ?) WHERE id = ?",
                    List.of(second, first, third, elsewhere).indexOf(e), e.id());
        }
        java.time.Instant now = java.time.Instant.now();
        assertThat(plans.hostChanges(first.partyCode(), now, 3)).extracting(EventPlanService.HostChange::eventId)
                .containsExactly(third.id(), first.id(), second.id());
        assertThat(plans.hostChanges(first.partyCode(), now, 2)).extracting(EventPlanService.HostChange::eventId)
                .containsExactly(third.id(), first.id());
        assertThat(plans.hostChanges(elsewhere.partyCode(), now, 3)).extracting(EventPlanService.HostChange::eventId)
                .containsExactly(elsewhere.id());
    }

    /** V91: the evening runs until 6:00 — yesterday's event is still tonight's at 3:00, a past one at 7:00. */
    @Test
    void theHostsChanges_ofYesterdaysEvent_untilSixInTheMorning() {
        WishService.Event event = event();
        plans.save(event.id(), List.of(moment("Tort")), null, null, EventPlanService.BY_HOSTS);
        java.time.LocalDate day = event.date();
        jdbc.update("UPDATE wish_event SET event_date = ? WHERE id = ?", java.sql.Date.valueOf(day.minusDays(1)), event.id());
        java.time.Instant three = day.atTime(3, 0).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant();
        java.time.Instant seven = day.atTime(7, 0).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant();
        assertThat(plans.hostChanges(event.partyCode(), three, 3)).as("3:00: the evening goes on").hasSize(1);
        assertThat(plans.hostChanges(event.partyCode(), seven, 3)).as("7:00: a past evening").isEmpty();
    }

    /** V91: after "Wyczyść plan" a hosts' save is new again, a hosts' template is a hosts' save, the DJ's template is not. */
    @Test
    void afterAClear_theHostsSave_isNewAgain_andTheHostsTemplateToo() {
        WishService.Event event = event();
        java.time.Instant now = java.time.Instant.now();
        plans.save(event.id(), List.of(moment("Tort")), null, null, EventPlanService.BY_HOSTS);
        assertThat(plans.markSeen(event.id())).isTrue();
        assertThat(plans.clear(event.id())).isTrue();
        assertThat(plans.hostChanges(event.partyCode(), now, 3)).as("cleared: nothing saved").isEmpty();
        assertThat(plans.markSeen(event.id())).as("cleared: nothing to see").isFalse();

        plans.save(event.id(), List.of(moment("Oczepiny")), null, null, EventPlanService.BY_HOSTS);
        assertThat(plans.hostChanges(event.partyCode(), now, 3)).as("saved after the clear").hasSize(1);
        assertThat(plans.markSeen(event.id())).isTrue();

        assertThat(plans.clear(event.id())).isTrue();
        assertThat(plans.startFrom(event.id(), List.of("Tort", "Oczepiny"), EventPlanService.BY_DJ)).isTrue();
        assertThat(plans.hostChanges(event.partyCode(), now, 3)).as("the DJ's template").isEmpty();
        assertThat(plans.clear(event.id())).isTrue();
        assertThat(plans.startFrom(event.id(), List.of("Tort", "Oczepiny"), EventPlanService.BY_HOSTS)).isTrue();
        assertThat(plans.hostChanges(event.partyCode(), now, 3)).as("the hosts' template").hasSize(1);
    }

    /** What the guests of an event that votes neither write nor see (V94): the event's own list, none before anyone wrote one. */
    @Test
    void theBlockedSongs_areTheEventsOwnList() {
        WishService.Event event = event();
        assertThat(plans.blockedSongs(event.id()).matches("Akcent - Gwiazda")).isFalse();
        plans.save(event.id(), List.of(), "Akcent", null, EventPlanService.BY_HOSTS);
        assertThat(plans.blockedSongs(event.id()).matches("Akcent - Gwiazda")).isTrue();
        assertThat(plans.blockedSongs(event.id()).matches("Wilki - Baśka")).isFalse();
        assertThat(plans.blockedSongs(-1).matches("Akcent - Gwiazda")).as("no such event").isFalse();
    }

    @Test
    void aTemplate_startsOnlyAnEmptyPlan_keepingItsLists() {
        WishService.Event event = event();
        plans.save(event.id(), List.of(), "Akcent", null, EventPlanService.BY_HOSTS);

        assertThat(plans.startFrom(event.id(), List.of("Wejście pary", "Tort"), EventPlanService.BY_DJ)).isTrue();
        assertThat(plans.startFrom(event.id(), List.of("Inny"), EventPlanService.BY_DJ)).isFalse();

        EventPlanService.Plan plan = plans.plan(event.id());
        assertThat(plan.moments()).containsExactly(moment("Wejście pary"), moment("Tort"));
        assertThat(plan.blocked()).isEqualTo("Akcent");
    }

    @Test
    void tonight_isTheEventOfTheEvening_untilSixInTheMorning() {
        WishService.Event event = event();   // dated 30 days ahead
        WishService.Event empty = wishes.create(event.partyCode(), "Bez planu", event.date(), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
        java.time.Instant evening = event.date().atTime(22, 0).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant();
        EventPlanService.Tonight unplanned = plans.tonight(event.partyCode(), evening).orElseThrow();
        assertThat(unplanned.eventId()).as("no plan yet: the first made").isEqualTo(event.id());
        assertThat(unplanned.planned()).isFalse();
        assertThat(plans.tonightSongs(event.partyCode(), evening)).isNull();

        plans.save(event.id(), List.of(new Moment("Tort", LocalTime.of(23, 0), "Ktoś - Coś", null), moment("Oczepiny"),
                new Moment("Ostatni taniec", null, "Zespół - Na Koniec", null)), null, null, EventPlanService.BY_DJ);
        plans.save(empty.id(), List.of(), null, "Akcent", EventPlanService.BY_DJ);

        EventPlanService.Tonight tonight = plans.tonight(event.partyCode(), evening).orElseThrow();
        assertThat(tonight.eventId()).as("the event with moments, not the other of the day").isEqualTo(event.id());
        assertThat(tonight.name()).isEqualTo("Wesele Ani i Kuby");
        assertThat(tonight.evening()).isEqualTo(event.date());
        assertThat(tonight.moments()).extracting(Moment::label).containsExactly("Tort", "Oczepiny", "Ostatni taniec");
        assertThat(plans.tonightSongs(event.partyCode(), evening)).isEqualTo("Ktoś - Coś\nZespół - Na Koniec");

        java.time.Instant twoAtNight = evening.plusSeconds(4 * 3600);
        assertThat(plans.tonight(event.partyCode(), twoAtNight)).as("2:00 is still the evening before").isPresent();
        java.time.Instant morning = evening.plusSeconds(9 * 3600);
        assertThat(plans.tonight(event.partyCode(), morning)).as("7:00 is the next day's").isEmpty();
        assertThat(plans.tonightSongs(event.partyCode(), morning)).isNull();
        assertThat(plans.tonight("ZZZZZ", evening)).as("another party's").isEmpty();
    }

    @Test
    void thePlan_goesWithItsEvent() {
        WishService.Event event = event();
        plans.save(event.id(), List.of(moment("A")), null, null, EventPlanService.BY_DJ);

        assertThat(wishes.delete(event.partyCode(), event.id())).isTrue();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM event_plan_item WHERE event_id = ?", Integer.class, event.id())).isZero();
        assertThat(plans.plan(event.id()).moments()).isEmpty();
    }

    @Test
    void clearing_takesTheMomentsTheListsAndTheLastSave_keepsTheHostsLink_andAnOlderPageSavesNothingOverIt() {
        WishService.Event event = event();
        java.time.Instant evening = event.date().atTime(20, 0).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant();
        plans.save(event.id(), List.of(new Moment("Tort", null, "Ktoś - Coś", "imiona")), "Akcent", "Wilki", EventPlanService.BY_HOSTS);
        plans.newHostLink(event.partyCode(), event.id());
        String token = plans.hostToken(event.partyCode(), event.id()).orElseThrow();
        String before = plans.plan(event.id()).version();
        assertThat(plans.tonight(event.partyCode(), evening)).isPresent();

        assertThat(plans.clear(event.id())).isTrue();

        EventPlanService.Plan plan = plans.plan(event.id());
        assertThat(plan.isEmpty()).isTrue();
        assertThat(plan.savedAt()).isNull();
        assertThat(plan.savedBy()).isNull();
        assertThat(plans.tonight(event.partyCode(), evening.plusSeconds(1)).orElseThrow().planned()).as("the panel's card gone at once").isFalse();
        assertThat(plans.byHostToken(token)).as("the hosts' link stays").isPresent();
        assertThat(plans.saveByHosts(token, List.of(moment("Stara strona")), null, null, before))
                .as("a page opened before the clearing").isEqualTo(EventPlanService.Saved.CHANGED);
        assertThat(plans.clear(-1)).isFalse();
    }

    @Test
    void aSaveFromAnOlderVersion_writesNothing_andOneFromTheCurrentOneDoes() {
        WishService.Event event = event();
        String never = plans.plan(event.id()).version();
        assertThat(never).isEmpty();

        assertThat(plans.save(event.id(), List.of(moment("DJ")), null, null, EventPlanService.BY_DJ, never))
                .isEqualTo(EventPlanService.Saved.SAVED);
        String first = plans.plan(event.id()).version();
        assertThat(first).isNotEmpty();
        // the hosts' page was opened before the DJ's save
        plans.newHostLink(event.partyCode(), event.id());
        String token = plans.hostToken(event.partyCode(), event.id()).orElseThrow();
        assertThat(plans.saveByHosts(token, List.of(moment("Para")), null, null, never)).isEqualTo(EventPlanService.Saved.CHANGED);
        assertThat(plans.save(event.id(), List.of(moment("DJ, stara strona")), null, null, EventPlanService.BY_DJ, never))
                .isEqualTo(EventPlanService.Saved.CHANGED);
        assertThat(plans.plan(event.id()).moments()).extracting(Moment::label).as("nothing overwritten").containsExactly("DJ");

        assertThat(plans.saveByHosts(token, List.of(moment("Para")), null, null, first)).isEqualTo(EventPlanService.Saved.SAVED);
        assertThat(plans.plan(event.id()).moments()).extracting(Moment::label).containsExactly("Para");
        assertThat(plans.plan(event.id()).version()).isNotEqualTo(first);
    }

    @Test
    void theHostsLink_savesOnlySoOften() {
        WishService.Event event = event();
        plans.newHostLink(event.partyCode(), event.id());
        String token = plans.hostToken(event.partyCode(), event.id()).orElseThrow();
        for (int i = 0; i < EventPlanService.HOST_SAVES_PER_WINDOW; i++) {
            assertThat(plans.saveByHosts(token, List.of(moment("Zapis " + i)), null, null, null)).isEqualTo(EventPlanService.Saved.SAVED);
        }

        assertThat(plans.saveByHosts(token, List.of(moment("Za dużo")), null, null, null)).isEqualTo(EventPlanService.Saved.TOO_MANY);
        assertThat(plans.plan(event.id()).moments()).extracting(Moment::label).containsExactly("Zapis " + (EventPlanService.HOST_SAVES_PER_WINDOW - 1));
        assertThat(plans.save(event.id(), List.of(moment("DJ")), null, null, EventPlanService.BY_DJ, null))
                .as("the DJ's page is not limited").isEqualTo(EventPlanService.Saved.SAVED);
    }

    @Test
    void twoPlansOnOneDay_tonightsIsTheOneUnderWay_andTheListShowsWhichHaveAPlan() {
        WishService.Event christening = event();
        WishService.Event wedding = wishes.create(christening.partyCode(), "Wesele", christening.date(), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
        WishService.Event none = wishes.create(christening.partyCode(), "Bez planu", christening.date(), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
        plans.save(christening.id(), List.of(new Moment("Obiad", LocalTime.of(14, 0), "Ktoś - Chrzciny", null)), null, null, EventPlanService.BY_DJ);
        plans.save(wedding.id(), List.of(new Moment("Wejście pary", LocalTime.of(19, 0), "Zespół - Wesele", null), moment("Tort")),
                "Disco polo", null, EventPlanService.BY_DJ);
        java.time.ZonedDateTime day = christening.date().atStartOfDay(com.scan2play.util.Times.DISPLAY_ZONE);

        assertThat(plans.tonight(christening.partyCode(), day.withHour(15).toInstant()).orElseThrow().eventId()).isEqualTo(christening.id());
        assertThat(plans.tonightSongs(christening.partyCode(), day.withHour(15).plusMinutes(1).toInstant())).isEqualTo("Ktoś - Chrzciny");
        EventPlanService.Tonight evening = plans.tonight(christening.partyCode(), day.withHour(18).withMinute(30).toInstant()).orElseThrow();
        assertThat(evening.eventId()).isEqualTo(wedding.id());
        assertThat(evening.blocked()).isEqualTo("Disco polo");
        assertThat(plans.tonightSongs(christening.partyCode(), day.withHour(18).withMinute(31).toInstant())).isEqualTo("Zespół - Wesele");

        assertThat(plans.momentCounts(christening.partyCode())).containsOnly(java.util.Map.entry(christening.id(), 1),
                java.util.Map.entry(wedding.id(), 2)).doesNotContainKey(none.id());
    }

    /** The DJ's ★ are tonight's once the event kept is forgotten, the most wished first; a wish without an artist is never one. */
    @Test
    void theSongsPicked_areTonights_theMostWishedFirst() {
        WishService.Event event = event();
        java.time.Instant evening = event.date().atTime(20, 0).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant();
        for (String song : List.of("Wilki - Baśka", "sanah - Szampan", "Sanah – Szampan", "coś od zenka", "Kult - Arahja")) {
            wishes.add(event.token(), song, com.scan2play.model.WishVisibility.SHOWN, java.util.UUID.randomUUID().toString().replace("-", ""));
        }
        assertThat(plans.tonight(event.partyCode(), evening).orElseThrow().picked()).isEmpty();

        assertThat(wishes.setStarred(event.partyCode(), event.id(), List.of("Wilki - Baśka", "SANAH - Szampan", "coś od zenka", "Nie ma - Takiej"),
                true)).contains(2);
        plans.forgetTonight(event.partyCode());

        assertThat(plans.tonight(event.partyCode(), evening.plusSeconds(1)).orElseThrow().picked())
                .containsExactly("sanah - Szampan", "Wilki - Baśka");
        assertThat(plans.picked(event.id())).containsExactly("sanah - Szampan", "Wilki - Baśka");
    }

    @Test
    void aSave_isSeenTonightAtOnce_notAfterTheKeptHalfMinute() {
        WishService.Event event = event();
        java.time.Instant evening = event.date().atTime(20, 0).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant();
        plans.save(event.id(), List.of(new Moment("Tort", null, "Ktoś - Coś", null)), null, null, EventPlanService.BY_DJ);
        assertThat(plans.tonightSongs(event.partyCode(), evening)).isEqualTo("Ktoś - Coś");

        plans.save(event.id(), List.of(new Moment("Tort", null, "Ktoś - Inne", null)), null, null, EventPlanService.BY_DJ);

        assertThat(plans.tonightSongs(event.partyCode(), evening.plusSeconds(1))).isEqualTo("Ktoś - Inne");
    }
}
