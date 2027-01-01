package com.scan2play.controller;

import com.scan2play.service.EventPlanService;
import com.scan2play.service.WishPickList;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * One event of this evening above the panel's queue: its plan with the lists that work tonight, and its guests' songs to put into the
 * queue — one card for both, so the DJ has one place to look at.
 *
 * @param plan      the plan, lists and ★ of the event chosen for tonight; null for another event of the same day — its lists do not work
 * @param songsLeft how many of its guests' songs may still be added; null without any, or for whoever may not add them
 */
public record EveningCard(long eventId, String name, EventPlanService.Tonight plan, Integer songsLeft) {

    /** Whether the plan has moments to count down to. */
    public boolean hasMoments() {
        return plan != null && !plan.moments().isEmpty();
    }

    public int blocked() {
        return plan == null ? 0 : plan.blockedCount();
    }

    public int wanted() {
        return plan == null ? 0 : plan.wantedCount();
    }

    public int picked() {
        return plan == null ? 0 : plan.picked().size();
    }

    public boolean hasLists() {
        return blocked() + wanted() + picked() > 0;
    }

    /** The cards of the evening, the chosen event's first; an event with nothing to show has none. */
    static List<EveningCard> of(EventPlanService.Tonight tonight, List<WishPickList.Songs> songs) {
        List<EveningCard> cards = new ArrayList<>();
        if (tonight != null) {
            Optional<WishPickList.Songs> itsSongs = songs.stream().filter(one -> one.eventId() == tonight.eventId()).findFirst();
            EveningCard card = new EveningCard(tonight.eventId(), tonight.name(), tonight, itsSongs.map(WishPickList.Songs::left).orElse(null));
            if (card.hasMoments() || card.hasLists() || card.songsLeft() != null) {
                cards.add(card);
            }
        }
        songs.stream().filter(one -> tonight == null || one.eventId() != tonight.eventId())
                .forEach(one -> cards.add(new EveningCard(one.eventId(), one.name(), null, one.left())));
        return cards;
    }
}
