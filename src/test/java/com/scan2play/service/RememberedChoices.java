package com.scan2play.service;

import com.scan2play.service.WishService.Added;
import com.scan2play.service.WishService.Choices;
import com.scan2play.service.WishService.Shown;
import com.scan2play.service.WishService.Vote;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * A mocked {@link WishService} that takes every wish and 👍 and remembers which guest's they are, as its table does ({@code WishServiceIT}
 * checks the real one): for the tests of what a guest is told. Its events are found by {@code byToken}, its songs by {@code shown}.
 */
public final class RememberedChoices {

    private record Guest(long event, String name) {
    }

    private final WishService wishes;
    private final Map<Guest, Map<Long, String>> wrote = new HashMap<>();
    private final Map<Guest, Map<Long, String>> voted = new HashMap<>();
    private long nextId = 1_000;

    private RememberedChoices(WishService wishes) {
        this.wishes = wishes;
    }

    public static RememberedChoices of(WishService wishes) {
        RememberedChoices remembered = new RememberedChoices(wishes);
        when(wishes.choices(anyLong(), any())).thenAnswer(call -> remembered.choices(call.getArgument(0), call.getArgument(1)));
        when(wishes.add(anyString(), anyString(), any(), any())).thenAnswer(call ->
                remembered.add(call.getArgument(0), call.getArgument(1), call.getArgument(3)));
        when(wishes.vote(anyLong(), anyLong(), anyBoolean(), any())).thenAnswer(call ->
                remembered.vote(call.getArgument(0), call.getArgument(1), call.getArgument(2), call.getArgument(3)));
        when(wishes.wroteListed(anyLong(), anyLong(), any())).thenAnswer(call ->
                remembered.vote(call.getArgument(0), call.getArgument(1), true, call.getArgument(2)));
        return remembered;
    }

    private Choices choices(long event, String guest) {
        Map<Long, String> own = new HashMap<>();
        songs(wrote, event, guest).forEach((id, song) -> own.put(listed(event, song).orElse(id), song));   // the list came after the wish
        return new Choices(own.size(), own, Map.copyOf(songs(voted, event, guest)));
    }

    private Added add(String token, String song, String guest) {
        long event = wishes.byToken(token).orElseThrow().id();
        songs(wrote, event, guest).put(nextId++, song);
        return Added.ADDED;
    }

    private Optional<Long> listed(long event, String song) {
        return wishes.shown(event).stream().filter(one -> one.songName().equals(song)).map(Shown::id).findFirst();
    }

    private Vote vote(long event, long id, boolean on, String guest) {
        if (choices(event, guest).wrote().containsKey(id)) {
            return Vote.OWN;
        }
        if (on) {
            songs(voted, event, guest).put(id, wishes.shown(event, id).map(Shown::songName).orElse("?"));
        } else {
            songs(voted, event, guest).remove(id);
        }
        return Vote.COUNTED;
    }

    private static Map<Long, String> songs(Map<Guest, Map<Long, String>> of, long event, String guest) {
        return of.computeIfAbsent(new Guest(event, guest), one -> new HashMap<>());
    }
}
