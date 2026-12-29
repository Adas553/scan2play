package com.scan2play.service;

import com.scan2play.model.LibraryMark;
import com.scan2play.util.LibraryKey;
import com.scan2play.util.SongNames;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The party's songs the event's wishes are compared with when the DJ puts them into the queue (V92): the ones that wait, the ones
 * played or skipped this evening, and the wishes cleared with the queue this evening.
 * <p>
 * The same song is the same name ({@link SongNames#same}), or the same title with an artist in common ({@link LibraryKey}, as the wishes
 * are counted together): "Modjo - Lady" is "Modjo - Lady (Radio Edit)". Looked up in maps: a big evening has 500 wishes and 2 000
 * requests, and normalising both names of every pair took seconds, under the lock the guests' requests wait for.
 */
public final class WishQueue {

    /** Where a song is: in the queue, played or skipped this evening, or a wish cleared with the queue this evening. */
    public enum Place { WAITING, OVER, CLEARED }

    /** One song of the party's: its request, and its votes now. */
    public record Song(long id, String name, int votes, Place place) {
    }

    /** What a song is looked up by: its name and its title with the artists. Worked out once a song — that is what a big evening costs. */
    private record Key(String name, LibraryKey title) {

        private static Key of(String songName) {
            return new Key(SongNames.comparable(songName), LibraryKey.of(songName));
        }
    }

    private record Keyed(LibraryKey key, Song song) {
    }

    /** The songs of one place, by name and by title; the first of a name counts. */
    private static final class Index {
        private final Map<String, Song> byName = new HashMap<>();
        private final Map<String, List<Keyed>> byTitle = new HashMap<>();
        private int size;

        private void add(Song song, Key key) {
            size++;
            if (!key.name().isEmpty()) {
                byName.putIfAbsent(key.name(), song);
            }
            if (!key.title().isEmpty()) {
                byTitle.computeIfAbsent(key.title().title(), title -> new ArrayList<>(1)).add(new Keyed(key.title(), song));
            }
        }

        private Optional<Song> find(Key key) {
            Song same = byName.get(key.name());
            if (same != null) {
                return Optional.of(same);
            }
            return byTitle.getOrDefault(key.title().title(), List.of()).stream()
                    .filter(one -> key.title().markIn(List.of(one.key())) == LibraryMark.HAVE).map(Keyed::song).findFirst();
        }
    }

    private final Map<Place, Index> places = new EnumMap<>(Place.class);

    public WishQueue(List<Song> songs) {
        for (Place place : Place.values()) {
            places.put(place, new Index());
        }
        songs.forEach(this::add);
    }

    /**
     * The event's wishes with each song once, the most wished first: guests who named one artist of a duet and guests who named both
     * ("Kygo - …", "Kygo & Selena Gomez - …") are two wishes in the DJ's list but one song here, under the name more of them wrote, with
     * the votes of them all — else the second one's would be lost as "in the queue already".
     */
    public static List<WishService.Wish> oneOfEachSong(List<WishService.Wish> wishes) {
        Index seen = new Index();
        List<WishService.Wish> songs = new ArrayList<>();
        for (WishService.Wish wish : wishes) {
            Key key = Key.of(wish.songName());
            Song same = seen.find(key).orElse(null);
            if (same == null) {
                seen.add(new Song(songs.size(), wish.songName(), wish.wishes(), Place.WAITING), key);   // the id: its place in songs
                songs.add(wish);
            } else {
                WishService.Wish first = songs.get((int) same.id());
                songs.set((int) same.id(), new WishService.Wish(first.songName(), first.wishes() + wish.wishes(), first.named()));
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
        Index songs = new Index();
        for (int i = 0; i < wishes.size(); i++) {
            WishService.Wish wish = wishes.get(i);
            songs.add(new Song(i, wish.songName(), wish.wishes(), Place.WAITING), Key.of(wish.songName()));   // the id: its place in wishes
        }
        return names.stream().map(name -> songs.find(Key.of(name))).flatMap(Optional::stream).mapToInt(song -> (int) song.id())
                .distinct().sorted().mapToObj(wishes::get).toList();
    }

    /** Whether {@code song} is one of {@code names} already: a guest's own wishes, each of which counts once. */
    public static boolean isAmong(Collection<String> names, String song) {
        Index songs = new Index();
        names.forEach(name -> songs.add(new Song(0, name, 0, Place.WAITING), Key.of(name)));
        return songs.find(Key.of(song)).isPresent();
    }

    /** One more song: a wish put into the queue just now, which the next ones are compared with too. */
    void add(Song song) {
        places.get(song.place()).add(song, Key.of(song.name()));
    }

    /** The song among the party's: the one that waits before one that has been, before one cleared; empty for a new one. */
    public Optional<Song> find(String songName) {
        Key key = Key.of(songName);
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
        return places.get(Place.WAITING).size;
    }
}
