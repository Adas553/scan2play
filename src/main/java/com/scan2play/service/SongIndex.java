package com.scan2play.service;

import com.scan2play.model.LibraryMark;
import com.scan2play.util.LibraryKey;
import com.scan2play.util.SongNames;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Songs looked up as the queue and the wishes tell them apart, each song a {@code T} to its owner. The same song is the same name
 * ({@link SongNames#same}), or the same title with an artist in common ({@link LibraryKey}): guests, and the AI, name one artist of a duet
 * or both, and "Modjo - Lady" is "Modjo - Lady (Radio Edit)". The same name wins over the same title; the first song added counts.
 * <p>
 * Looked up in maps: a big evening has 500 wishes and 2 000 requests, and normalising both names of every pair took seconds, under the
 * lock the guests' requests wait for.
 */
final class SongIndex<T> {

    /** What a song is looked up by: its name and its title with the artists. Worked out once a song — that is what a big evening costs. */
    record Key(String name, LibraryKey title) {

        static Key of(String songName) {
            return new Key(SongNames.comparable(songName), LibraryKey.of(songName));
        }

        /** The name alone, without its title: a song kept under it is found by the same name only. */
        static Key ofNameAlone(String songName) {
            return new Key(SongNames.comparable(songName), LibraryKey.of("", ""));
        }
    }

    private record Keyed<T>(LibraryKey key, T song) {
    }

    private final Map<String, T> byName = new HashMap<>();
    private final Map<String, List<Keyed<T>>> byTitle = new HashMap<>();
    private int size;

    void add(T song, Key key) {
        size++;
        if (!key.name().isEmpty()) {
            byName.putIfAbsent(key.name(), song);
        }
        if (!key.title().isEmpty()) {
            byTitle.computeIfAbsent(key.title().title(), title -> new ArrayList<>(1)).add(new Keyed<>(key.title(), song));
        }
    }

    Optional<T> find(Key key) {
        T same = byName.get(key.name());
        if (same != null) {
            return Optional.of(same);
        }
        return byTitle.getOrDefault(key.title().title(), List.of()).stream()
                .filter(one -> key.title().markIn(List.of(one.key())) == LibraryMark.HAVE).map(Keyed::song).findFirst();
    }

    /** Whether a song of this title is here, by any artist. */
    boolean hasTitle(Key key) {
        return byTitle.containsKey(key.title().title());
    }

    int size() {
        return size;
    }
}
