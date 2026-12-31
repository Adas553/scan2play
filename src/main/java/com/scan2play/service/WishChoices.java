package com.scan2play.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Which songs of an event each guest wrote or gave a 👍 (V95, {@code guest_wish_choice}): a guest counts once for a song, whatever name
 * it has by now. Only the rows: the songs' numbers go with them in {@link WishService}, in one transaction and under its locks.
 */
@Component
@RequiredArgsConstructor
class WishChoices {

    /** How many guests had chosen both of two songs made one: each was counted twice, by a wish or by a 👍. */
    record Twice(int wishes, int votes) {
    }

    private final JdbcTemplate jdbc;

    /** What the guest chose at the event, a row a song at most; nothing for null, a visitor nobody knows. */
    WishService.Choices of(long eventId, String guest) {
        if (guest == null) {
            return WishService.Choices.NONE;
        }
        int[] written = {0};
        Map<Long, String> wrote = new HashMap<>();
        Map<Long, String> voted = new HashMap<>();
        jdbc.query("SELECT c.wish_id, c.wrote, w.song_name FROM guest_wish_choice c LEFT JOIN guest_wish w ON w.id = c.wish_id"
                + " WHERE c.event_id = ? AND c.guest = ?", row -> {
            boolean own = row.getBoolean(2);
            written[0] += own ? 1 : 0;
            if (row.getString(3) != null) {
                (own ? wrote : voted).put(row.getLong(1), row.getString(3));
            }
        }, eventId, guest);
        return new WishService.Choices(written[0], wrote, voted);
    }

    /** Whether the guest wrote the song (true) or gave it a 👍 (false); empty for neither. */
    Optional<Boolean> wrote(long wishId, String guest) {
        return jdbc.queryForList("SELECT wrote FROM guest_wish_choice WHERE wish_id = ? AND guest = ?", Boolean.class, wishId, guest)
                .stream().findFirst();
    }

    /**
     * The song is the guest's choice from now on; false when it was already.
     *
     * @param wrote their wish; else a 👍, {@code typed} when they gave it by writing the song
     */
    boolean add(long eventId, long wishId, String guest, boolean wrote, boolean typed) {
        return jdbc.update("INSERT INTO guest_wish_choice (event_id, guest, wish_id, wrote, typed) VALUES (?, ?, ?, ?, ?)"
                + " ON CONFLICT (wish_id, guest) DO NOTHING", eventId, guest, wishId, wrote, typed) == 1;
    }

    /** The guest's 👍 on the song is their wish from now on. */
    void voteBecomesWish(long wishId, String guest) {
        jdbc.update("UPDATE guest_wish_choice SET wrote = true, typed = false WHERE wish_id = ? AND guest = ?", wishId, guest);
    }

    void removeVote(long wishId, String guest) {
        jdbc.update("DELETE FROM guest_wish_choice WHERE wish_id = ? AND guest = ? AND NOT wrote", wishId, guest);
    }

    /**
     * The choices of the song {@code from} go to {@code to}, a guest who chose both being one: a wish stays before a 👍, and of two wishes
     * the second is off the list, its place among the guest's songs still used. {@code from} has no 👍: it was never on the guests' list.
     */
    Twice join(long from, long to) {
        int votes = jdbc.update("DELETE FROM guest_wish_choice c WHERE c.wish_id = ? AND NOT c.wrote"
                + " AND EXISTS (SELECT 1 FROM guest_wish_choice o WHERE o.wish_id = ? AND o.guest = c.guest)", to, from);
        int wishes = jdbc.update("UPDATE guest_wish_choice c SET wish_id = NULL WHERE c.wish_id = ?"
                + " AND EXISTS (SELECT 1 FROM guest_wish_choice o WHERE o.wish_id = ? AND o.guest = c.guest)", from, to);
        jdbc.update("UPDATE guest_wish_choice SET wish_id = ? WHERE wish_id = ?", to, from);
        return new Twice(wishes, votes);
    }
}
