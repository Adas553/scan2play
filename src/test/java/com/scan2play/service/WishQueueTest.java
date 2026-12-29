package com.scan2play.service;

import com.scan2play.service.WishQueue.Place;
import com.scan2play.service.WishQueue.Song;
import com.scan2play.service.WishService.Wish;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Which of the party's songs a wish is: the same name, or the same title with an artist in common; the one that waits first. */
class WishQueueTest {

    private static Song song(long id, String name, Place place) {
        return new Song(id, name, 1, place);
    }

    private static Long idOf(WishQueue queue, String wish) {
        return queue.find(wish).map(Song::id).orElse(null);
    }

    @Test
    void theSameName_howeverItIsWritten_andTheSameTitleOfTheSameArtist() {
        WishQueue queue = new WishQueue(List.of(song(1, "ENEJ – Skrzydlate ręce", Place.WAITING),
                song(2, "Modjo - Lady (Radio Edit)", Place.WAITING), song(3, "Kygo feat. Selena Gomez - It Ain't Me", Place.OVER)));

        assertThat(idOf(queue, "Enej - Skrzydlate rece")).isEqualTo(1);
        assertThat(idOf(queue, "Modjo - Lady")).isEqualTo(2);
        assertThat(idOf(queue, "Kygo - It Ain't Me")).isEqualTo(3);
        assertThat(idOf(queue, "Kenny Rogers - Lady")).as("another artist's song of that title").isNull();
        assertThat(idOf(queue, "Enej - Kamień z napisem Love")).as("another song of the artist").isNull();
        assertThat(idOf(queue, "?!")).as("no name at all").isNull();
    }

    /** Guests who named one artist of a duet and guests who named both: one song on the card, wished for by all of them. */
    @Test
    void theWishesForOneSong_areOneWish_withAllTheirVotes_theMostWishedFirst() {
        assertThat(WishQueue.oneOfEachSong(List.of(new Wish("Kult - Arahja", 7, true), new Wish("Kygo - It Ain't Me", 6, true),
                new Wish("Kenny Rogers - Lady", 5, true), new Wish("Kygo & Selena Gomez - It Ain't Me", 4, true),
                new Wish("Modjo - Lady", 3, true)))).containsExactly(new Wish("Kygo - It Ain't Me", 10, true), new Wish("Kult - Arahja", 7, true),
                new Wish("Kenny Rogers - Lady", 5, true), new Wish("Modjo - Lady", 3, true));
    }

    @Test
    void theOneThatWaits_beforeOnePlayed_beforeOneCleared() {
        WishQueue queue = new WishQueue(List.of(song(1, "Wilki - Baśka", Place.CLEARED), song(2, "Wilki - Baśka", Place.OVER),
                song(3, "Wilki - Baśka (Live)", Place.WAITING), song(4, "Kult - Arahja", Place.CLEARED),
                song(5, "Kult - Arahja", Place.OVER)));

        assertThat(idOf(queue, "Wilki - Baśka")).isEqualTo(3);
        assertThat(idOf(queue, "Kult - Arahja")).isEqualTo(5);
        assertThat(queue.waiting()).isEqualTo(1);
        queue.add(song(6, "Dżem - Whisky", Place.WAITING));
        assertThat(idOf(queue, "Dżem - Whisky")).isEqualTo(6);
        assertThat(queue.waiting()).isEqualTo(2);
    }
}
