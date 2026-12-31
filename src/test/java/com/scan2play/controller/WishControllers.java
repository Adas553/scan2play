package com.scan2play.controller;

import com.scan2play.service.DjLibraryService;
import com.scan2play.service.DjService;
import com.scan2play.service.PlanService;
import com.scan2play.service.WishService;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * "Życzenia przed imprezą" (V68) for the endpoint-wide tests ({@link StaffPermissionEndpointsTest}, {@link PlanFeatureEndpointsTest}):
 * a {@link WishService} whose party has the event {@value #EVENT}, and the real {@link DjWishesController} over it.
 */
public final class WishControllers {

    /** The id of the party's one event. */
    static final long EVENT = 1;

    private WishControllers() {
    }

    static WishService wishes(String partyCode) {
        WishService wishes = mock(WishService.class);
        WishService.Event event = new WishService.Event(EVENT, partyCode, "wish-token", "Wesele Ani i Kuby",
                WishService.today().plusDays(30), false, 0, Instant.now(), com.scan2play.model.GuestTheme.CLASSIC, WishService.PER_GUEST, false);
        when(wishes.event(partyCode, EVENT)).thenReturn(Optional.of(event));
        when(wishes.eventsOf(partyCode)).thenReturn(List.of(event));
        when(wishes.create(anyString(), anyString(), any(), any(), anyInt(), anyBoolean())).thenReturn(Optional.of(event));
        when(wishes.close(partyCode, EVENT)).thenReturn(true);
        when(wishes.reopen(partyCode, EVENT)).thenReturn(WishService.Reopened.REOPENED);
        when(wishes.newLink(partyCode, EVENT)).thenReturn(true);
        when(wishes.changeDetails(org.mockito.ArgumentMatchers.eq(partyCode), org.mockito.ArgumentMatchers.eq(EVENT), anyString(), any()))
                .thenReturn(WishService.Changed.CHANGED);
        when(wishes.setTheme(org.mockito.ArgumentMatchers.eq(partyCode), org.mockito.ArgumentMatchers.eq(EVENT), any())).thenReturn(true);
        when(wishes.setPerGuest(org.mockito.ArgumentMatchers.eq(partyCode), org.mockito.ArgumentMatchers.eq(EVENT), org.mockito.ArgumentMatchers.anyInt())).thenReturn(true);
        when(wishes.setGuestsVote(org.mockito.ArgumentMatchers.eq(partyCode), org.mockito.ArgumentMatchers.eq(EVENT), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(true);
        when(wishes.setShown(org.mockito.ArgumentMatchers.eq(partyCode), org.mockito.ArgumentMatchers.eq(EVENT), anyString(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(true);
        when(wishes.showEarlier(partyCode, EVENT)).thenReturn(Optional.of(3));
        when(wishes.delete(partyCode, EVENT)).thenReturn(true);
        when(wishes.correct(org.mockito.ArgumentMatchers.eq(partyCode), org.mockito.ArgumentMatchers.eq(EVENT), anyString(), anyString()))
                .thenReturn(Optional.of(new WishService.Correction(WishService.Corrected.CORRECTED, "Wilki - Baśka")));
        when(wishes.remove(org.mockito.ArgumentMatchers.eq(partyCode), org.mockito.ArgumentMatchers.eq(EVENT), anyString())).thenReturn(Optional.of(true));
        when(wishes.wishes(anyLong())).thenReturn(List.of());
        when(wishes.wishes(anyLong(), anyInt())).thenReturn(List.of());
        when(wishes.namedWishes(anyLong())).thenReturn(List.of());
        return wishes;
    }

    /** "Plan imprezy" (V77) of the party's event: the real {@link DjEventPlanController} over a plan service that finds every change made. */
    static DjEventPlanController djPlan(WishService wishes, DjSessionHelper helper, PlanService plans, MessageSource messages) {
        com.scan2play.service.EventPlanService eventPlans = mock(com.scan2play.service.EventPlanService.class);
        when(eventPlans.plan(anyLong())).thenReturn(new com.scan2play.service.EventPlanService.Plan(List.of(), null, null, null, null));
        when(eventPlans.hostToken(anyString(), anyLong())).thenReturn(Optional.empty());
        when(eventPlans.newHostLink(anyString(), anyLong())).thenReturn(true);
        when(eventPlans.removeHostLink(anyString(), anyLong())).thenReturn(true);
        when(eventPlans.startFrom(anyLong(), any(), anyString())).thenReturn(true);
        when(eventPlans.clear(anyLong())).thenReturn(true);
        when(eventPlans.save(anyLong(), any(), any(), any(), any(), any())).thenReturn(com.scan2play.service.EventPlanService.Saved.SAVED);
        DjEventPlanController controller = new DjEventPlanController(wishes, eventPlans, helper, plans, messages,
                head(wishes, eventPlans, "http://localhost:8080"));
        ReflectionTestUtils.setField(controller, "rawBaseUrl", "http://localhost:8080");
        return controller;
    }

    /** "Dodaj życzenia do kolejki" (V92): the real {@link DjWishQueueController} over an event of this evening. */
    static DjWishQueueController djQueue(String partyCode, DjSessionHelper helper, PlanService plans) {
        WishService wishes = mock(WishService.class);
        when(wishes.event(partyCode, EVENT)).thenReturn(Optional.of(new WishService.Event(EVENT, partyCode, "wish-token", "Sylwester",
                com.scan2play.service.EveningSummaryService.eveningOf(Instant.now()), true, 3, Instant.now(),
                com.scan2play.model.GuestTheme.CLASSIC, WishService.PER_GUEST, false)));
        com.scan2play.service.SongRequestCommandService commands = mock(com.scan2play.service.SongRequestCommandService.class);
        return djQueue(wishes, helper, plans, commands);
    }

    static DjWishQueueController djQueue(WishService wishes, DjSessionHelper helper, PlanService plans,
                                         com.scan2play.service.SongRequestCommandService commands) {
        when(commands.wishQueue(anyString(), any())).thenReturn(new com.scan2play.service.WishQueue(List.of()));
        when(commands.addWishes(anyString(), any(), any())).thenReturn(
                new com.scan2play.service.SongRequestCommandService.WishesAdded(0, 0, 0, 0));
        com.scan2play.service.EventPlanService eventPlans = mock(com.scan2play.service.EventPlanService.class);
        when(eventPlans.plan(anyLong())).thenReturn(new com.scan2play.service.EventPlanService.Plan(List.of(), null, null, null, null));
        return new DjWishQueueController(new com.scan2play.service.WishPickList(wishes, plans, commands,
                mock(com.scan2play.service.DeckSetService.class), eventPlans), helper, plans, commands);
    }

    static DjWishesController djWishes(WishService wishes, DjSessionHelper helper, PlanService plans, MessageSource messages) {
        com.scan2play.service.EventPlanService eventPlans = mock(com.scan2play.service.EventPlanService.class);
        when(eventPlans.plan(anyLong())).thenReturn(new com.scan2play.service.EventPlanService.Plan(List.of(), null, null, null, null));
        when(wishes.setStarred(anyString(), anyLong(), any(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(Optional.of(1));
        DjWishesController controller = new DjWishesController(wishes, helper, plans, mock(DjService.class), mock(DjLibraryService.class),
                messages, eventPlans, head(wishes, eventPlans, "http://localhost:8080"));
        return controller;
    }

    /** The head of an event's pages, its guests' link at that address. */
    public static WishEventHead head(WishService wishes, com.scan2play.service.EventPlanService eventPlans, String baseUrl) {
        WishEventHead head = new WishEventHead(wishes, eventPlans);
        ReflectionTestUtils.setField(head, "rawBaseUrl", baseUrl);
        return head;
    }
}
