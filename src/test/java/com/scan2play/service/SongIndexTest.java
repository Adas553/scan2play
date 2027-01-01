package com.scan2play.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** One song, however its guests and the AI name it — and no other song taken for it. */
class SongIndexTest {

    private static SongIndex<String> of(String... names) {
        SongIndex<String> index = new SongIndex<>();
        List.of(names).forEach(name -> index.add(name, SongIndex.Key.of(name)));
        return index;
    }

    private static String find(SongIndex<String> index, String name) {
        return index.find(SongIndex.Key.of(name)).orElse(null);
    }

    @Test
    void aDuet_isOneSong_byOneOfItsArtistsOrByBoth() {
        SongIndex<String> queue = of("Vito Bambino - Zabiorę Cię Tam", "Wilki - Baśka");

        assertThat(find(queue, "Fukaj & Vito Bambino - Zabiorę Cię Tam")).isEqualTo("Vito Bambino - Zabiorę Cię Tam");
        assertThat(find(of("Fukaj & Vito Bambino - Zabiorę Cię Tam"), "Vito Bambino - zabiore cie tam")).isNotNull();
        assertThat(find(queue, "wilki baśka")).as("the same name without the dash").isEqualTo("Wilki - Baśka");
    }

    @Test
    void theTitleOfAnotherArtist_orATitleAlone_isNotTheSong() {
        SongIndex<String> queue = of("Modjo - Lady", "Kult - Arahja");

        assertThat(find(queue, "Kenny Rogers - Lady")).isNull();
        assertThat(find(queue, "Lady")).isNull();
        assertThat(find(queue, "Kult - Baranek")).isNull();
        assertThat(find(queue, "?!")).isNull();
        assertThat(queue.hasTitle(SongIndex.Key.of("Kenny Rogers - Lady"))).isTrue();
        assertThat(queue.size()).isEqualTo(2);
    }

    @Test
    void theSameName_winsOverTheSameTitle() {
        assertThat(find(of("Modjo - Lady (Radio Edit)", "Modjo - Lady"), "modjo – lady")).isEqualTo("Modjo - Lady");
    }
}
