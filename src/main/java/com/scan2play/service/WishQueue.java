package com.scan2play.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The party's songs the event's wishes are compared with when the DJ puts them into the queue (V92): the ones that wait, the ones
 * played or skipped this evening, and the wishes cleared with the queue this evening.
 * <p>
 * The same song as {@link SongIndex} tells it, as the wishes are counted together.
 */
public final class WishQueue {

    /** Where a song is: in the queue, played or skipped this evening, or a wish cleared with the queue this evening. */
    public enum Place { WAITING, OVER, CLEARED }

    /** One song of the party's: its request, and its votes now. */
    public record Song(long id, String name, int votes, Place place) {
    }

    private final Map<Place, SongIndex<Song>> places = new EnumMap<>(Place.class);

    public WishQueue(List<Song> songs) {
        for (Place place : Place.values()) {
            places.put(place, new SongIndex<>());
        }
        songs.forEach(this::add);
    }

    /**
     * The event's wishes with each song once, the most wished first: guests who named one artist of a duet and guests who named both
     * ("Kygo - …", "Kygo & Selena Gomez - …") are two wishes in the DJ's list but one song here, under the name more of them wrote, with
     * the votes of them all — else the second one's would be lost as "in the queue already".
     */
    public static List<WishService.Wish> oneOfEachSong(List<WishService.Wish> wishes) {
        SongIndex<Integer> seen = new SongIndex<>();   // each song's place in songs
        List<WishService.Wish> songs = new ArrayList<>();
        for (WishService.Wish wish : wishes) {
            SongIndex.Key key = SongIndex.Key.of(wish.songName());
            Integer same = seen.find(key).orElse(null);
            if (same == null) {
                seen.add(songs.size(), key);
                songs.add(wish);
            } else {
                WishService.Wish first = songs.get(same);
                songs.set(same, new WishService.Wish(first.songName(), first.wrote() + wish.wrote(), first.votes() + wish.votes(),
                        first.named(), first.starred() || wish.starred()));
            }
        }
        songs.sort(Comparator.comparingInt(WishService.Wish::wishes).reversed());
        return songs;
    }

    /**
     * The {@code wishes} (each song once, {@link #oneOfEachSong}) that these names are, in the wishes' order, each at most once. By the
     * song, not by its name alone: a song of two names goes by the one more guests wrote, and a wish written since the DJ's list was
     * drawn may have changed which one that is. A name that is none of them is left out.
     */
    public static List<WishService.Wish> named(List<WishService.Wish> wishes, Collection<String> names) {
        SongIndex<Integer> places = new SongIndex<>();   // each song's place in wishes
        for (int i = 0; i < wishes.size(); i++) {
            places.add(i, SongIndex.Key.of(wishes.get(i).songName()));
        }
        return names.stream().map(name -> places.find(SongIndex.Key.of(name))).flatMap(Optional::stream).distinct().sorted().map(wishes::get).toList();
    }

    /**
     * The one of {@code names} — a guest's own wishes, each of which counts once — that {@code song} is already; empty for a new song.
     * Also a duet's by its other artist, when another guest wrote both: with "Kygo &amp; Selena Gomez - …" among the event's wishes,
     * "Kygo - …" and "Selena Gomez - …" are one song on the DJ's card, and one guest's two would be two votes for it.
     *
     * @param wishes the event's wishes; asked for only when one of {@code names} has the song's title by another artist
     */
    public static Optional<String> sameAmong(Collection<String> names, String song, Supplier<List<WishService.Wish>> wishes) {
        SongIndex.Key key = SongIndex.Key.of(song);
        SongIndex<String> own = new SongIndex<>();
        names.forEach(name -> own.add(name, SongIndex.Key.of(name)));
        Optional<String> same = own.find(key);
        if (same.isPresent() || !own.hasTitle(key)) {
            return same;
        }
        SongIndex<String> asked = new SongIndex<>();
        asked.add(song, key);
        return wishes.get().stream().map(wish -> SongIndex.Key.of(wish.songName())).filter(wish -> asked.find(wish).isPresent())
                .map(own::find).flatMap(Optional::stream).findFirst();
    }

    /** One more song: a wish put into the queue just now, which the next ones are compared with too. */
    void add(Song song) {
        places.get(song.place()).add(song, SongIndex.Key.of(song.name()));
    }

    /** The song among the party's: the one that waits before one that has been, before one cleared; empty for a new one. */
    public Optional<Song> find(String songName) {
        SongIndex.Key key = SongIndex.Key.of(songName);
        for (Place place : Place.values()) {
            Optional<Song> found = places.get(place).find(key);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    /** How many songs wait. */
    int waiting() {
        return places.get(Place.WAITING).size();
    }
}
