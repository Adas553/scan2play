package com.scan2play.service;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.util.SongList;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The lists that work for a party now, for the AI and the queue: the party's own ("Lista gospodarzy" of its settings, every evening)
 * and, on the evening of an event, that event's — its hosts' "nie grać" and "koniecznie zagrać" and the songs the DJ picked ★ from the
 * guests' ones. Nothing is switched on: a DJ plans two weddings on two Saturdays at once, and each one's lists are on its own evening.
 * <p>
 * Where they disagree the event's own word counts: a song its hosts want is played though the party's list says no. "Nie grać" goes
 * before both ⭐ and ★.
 */
public final class EveningLists {

    private final SongList partyBlocked;
    private final SongList partyWanted;
    private final SongList eventBlocked;
    private final SongList eventWanted;
    /** The DJ's ★: whole songs, not words to look for, and as many as they like — {@link SongList} keeps 100 lines. */
    private final WishQueue picked;

    private EveningLists(PartySettingsEntity party, String blocked, String wanted, List<String> songs) {
        partyBlocked = SongList.of(party.getHostBlocked());
        partyWanted = SongList.of(party.getHostWanted());
        eventBlocked = SongList.of(blocked);
        eventWanted = SongList.of(wanted);
        picked = new WishQueue(songs.stream().map(song -> new WishQueue.Song(0, song, 0, WishQueue.Place.WAITING)).toList());
    }

    /**
     * @param planned the party as its plan lets it work ({@code PlanService.asPlanned})
     * @param tonight the evening's event ({@link EventPlanService#tonight}); empty also for a party whose plan has no events
     */
    public static EveningLists of(PartySettingsEntity planned, Optional<EventPlanService.Tonight> tonight) {
        return tonight.map(event -> new EveningLists(planned, event.blocked(), event.wanted(), event.picked()))
                .orElseGet(() -> new EveningLists(planned, null, null, List.of()));
    }

    /** The hosts' lists as they work with the plan of one event: of two on one day, the one looked at may not be tonight's. */
    public static EveningLists of(PartySettingsEntity planned, EventPlanService.Plan plan) {
        return new EveningLists(planned, plan.blocked(), plan.wanted(), List.of());
    }

    /** Whether the hosts asked not to play the song. */
    public boolean blocks(String song) {
        return eventBlocked.matches(song) || partyBlocked.matches(song) && !eventWanted.matches(song);
    }

    /** Whether the hosts want the song. */
    public boolean wants(String song) {
        return (eventWanted.matches(song) || partyWanted.matches(song)) && !blocks(song);
    }

    /** Whether the DJ picked the song ★ for tonight. */
    public boolean picks(String song) {
        return song != null && picked.find(song).isPresent() && !blocks(song);
    }

    /**
     * The lists as one short text that changes with them ("" for none): a part of the queue's version for the panel's poll — a song
     * gets its mark, or loses it, with the queue as it was. Without the lists made ready to compare: the queue asks every 3 s.
     */
    public static String version(PartySettingsEntity planned, Optional<EventPlanService.Tonight> tonight) {
        return part("-w", planned.getHostWanted()) + part("-b", planned.getHostBlocked())
                + part("-ew", tonight.map(EventPlanService.Tonight::wanted).orElse(null))
                + part("-eb", tonight.map(EventPlanService.Tonight::blocked).orElse(null))
                + part("-es", tonight.map(EventPlanService.Tonight::picked).filter(songs -> !songs.isEmpty()).orElse(null));
    }

    private static String part(String name, Object list) {
        return list == null ? "" : name + Integer.toHexString(Objects.hashCode(list));
    }
}
