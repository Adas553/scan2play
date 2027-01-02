package com.scan2play.util;

import com.scan2play.model.LibraryMark;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A song of the DJ's library as the queue matches it (V42): the AI's "Artist - Title" against the DJ's file. The same title and an
 * artist in common is "✓" — whatever the order of the artists, a "The", a guest artist, a version in brackets or after a dash; the
 * same title without one is "? Podobny"; another title "✗".
 */
class LibraryKeyTest {

    private static LibraryMark mark(String asked, String... library) {
        return LibraryKey.of(asked).markIn(java.util.Arrays.stream(library).map(LibraryKey::of).toList());
    }

    @ParameterizedTest(name = "\"{0}\" and \"{1}\": the same version {2}")
    @DisplayName("a version is what the title has beside the song, without its guests")
    @CsvSource(delimiter = '|', value = {
            "Modjo - Lady                | Modjo - Lady (Live)                       | false",
            "Modjo - Lady (Live)         | Modjo - Lady (Remix)                      | false",
            "Modjo - Lady - Remix        | MODJO – lady (remix)                      | true",
            "Modjo - Lady                | Modjo & X - Lady (feat. Y)                | true",
            "Modjo - Lady (Remix)        | Modjo - Lady feat. Y (Remix)              | true",
            "Avicii - Livin' On Levels   | Avicii - Living on Levels                 | true",
            "Pink Floyd - Brick (Part 1) | Pink Floyd - Brick (Part 2)               | false",
            "Weekend - Za miłość         | Weekend - Za miłość (remiks)              | false",
            "Weekend - Za miłość - remiks | Weekend - Za miłość (Remiks)             | true",
            // one recording under two names
            "Kult - Arahja               | kult arahja                               | true",
            "Modjo - Lady                | Modjo - Lady (Hear Me Tonight)            | true",
            "Modjo - Lady                | Modjo - Lady (Radio Edit)                 | true",
            "Avicii - Levels             | Avicii - Levels - Original Mix            | true",
            "Queen - Don't Stop Me Now   | Queen - Don't Stop Me Now - 2011 Remaster | true",
    })
    void tellsTheVersionsApart(String one, String other, boolean same) {
        assertThat(LibraryKey.sameVersion(one, other)).isEqualTo(same);
    }

    @ParameterizedTest(name = "\"{0}\": \"{1}\"")
    @DisplayName("the version as the DJ reads it under the song")
    @CsvSource(delimiter = '|', value = {
            "Skaner - Lato w Kołobrzegu (DJ Sequence Remix)      | DJ Sequence Remix",
            "Modjo - Lady (Hear Me Tonight) [Tiësto Radio Edit]  | Tiësto Radio Edit",
            "Kult - Arahja - Live                                | Live",
            "Kult - Arahja feat. Ktoś - Live at Wembley          | Live at Wembley",
            "Kult - Arahja (wersja akustyczna)                   | wersja akustyczna",
            "Taylor Swift - Love Story (Taylor’s Version)        | Taylor’s Version",
            "Modjo - Lady (Radio Edit) (Live) [Karaoke]          | Live, Karaoke",
            "Skaner - Lato w Kołobrzegu (DJ Bocian remiks 2024)  | DJ Bocian remiks 2024",
            "Weekend - Za miłość - NA ŻYWO                       | NA ŻYWO",
            "Kult - Arahja (koncert w Jarocinie)                 | koncert w Jarocinie",
            "Kult - Arahja (Nightcore)                           | Nightcore",
            "Weekend - Za miłość (oryginalny miks)               | ''",
            // a guest whose name has a version's word
            "Jason Derulo - Secret Love Song (feat. Little Mix)  | ''",
            "CNCO - Reggaetón Lento feat. Little Mix - Live      | Live",
            "Opus - Live Is Life                                 | ''",
            "Modjo - Lady (Album Version)                        | ''",
            "karaoke                                             | ''",
    })
    void namesTheVersion(String name, String version) {
        assertThat(LibraryKey.versionOf(name)).isEqualTo(version);
    }

    @ParameterizedTest(name = "\"{0}\" is \"{1}\"")
    @DisplayName("the same song: ✓")
    @CsvSource(delimiter = '|', value = {
            "Daft Punk - One More Time                       | Daft Punk - One More Time (Radio Edit)",
            "Daft Punk - One More Time                       | DAFT PUNK – one more time [Extended Mix]",
            "Wilki - Baśka                                   | Wilki - Baska",
            "Calvin Harris - This Is What You Came For       | Calvin Harris feat. Rihanna - This Is What You Came For",
            "Calvin Harris - This Is What You Came For       | Calvin Harris - This Is What You Came For (feat. Rihanna)",
            "Kygo & Selena Gomez - It Ain't Me               | Selena Gomez, Kygo - It Ain't Me",
            "The Killers - Mr. Brightside                    | Killers - Mr Brightside",
            "Kayah i Bregović - Prawy do lewego              | Bregović & Kayah - Prawy do lewego",
            "David Guetta x Sia - Titanium                   | David Guetta feat. Sia - Titanium",
            "Avicii - Levels                                 | Avicii - Levels - Original Mix",
            "Queen - Don't Stop Me Now                       | Queen - Don't Stop Me Now - 2011 Remaster",
            "Lady Pank - Mniej niż zero - Live               | Lady Pank - Mniej niż zero",
            // the same words in Polish (V101)
            "Weekend - Za miłość - remiks                    | Weekend - Za miłość",
            "Weekend - Za miłość - DJ Bocian REMIKS 2024     | Weekend - Za miłość",
            "Lady Pank - Mniej niż zero - na żywo            | Lady Pank - Mniej niż zero",
            "Lady Pank - Mniej niż zero - Na Żywo w Sopocie  | Lady Pank - Mniej niż zero",
            "Kult - Arahja - wersja akustyczna               | Kult - Arahja",
            // the producer named in the title (V79), after a dash or in brackets
            "Bebeshito – Toketeo                             | Bebeshito, Dj Honda, DJ Jerry - Toketeo - Prod. by Dj Honda x DJ Jerry",
            "Bebeshito - Toketeo                             | Bebeshito - Toketeo - Prod by Dj Honda",
            "Bebeshito - Toketeo                             | Bebeshito - Toketeo - Produced by Dj Honda",
            "Bebeshito - Toketeo                             | Bebeshito - Toketeo (Prod. by Dj Honda x DJ Jerry)",
            "Bebeshito - Toketeo                             | Bebeshito - Toketeo [prod. DJ Jerry]",
            // one word's two spellings (V60, LibraryKey.SPELLINGS)
            "Bon Jovi - Living on a Prayer                   | Bon Jovi - Livin' On A Prayer",
            "Bee Gees - Stayin' Alive                        | Bee Gees - Staying Alive",
            "Bee Gees - Stayin' Alive                        | Bee Gees - Stayin Alive",
            "Lou Bega - Mambo Number 5                       | Lou Bega - Mambo No. 5 (A Little Bit of...)",
            "Lou Bega - Mambo No 5                           | Lou Bega - Mambo Number 5",
    })
    void theSameSong(String asked, String inLibrary) {
        assertThat(mark(asked, inLibrary)).isEqualTo(LibraryMark.HAVE);
    }

    @Test
    @DisplayName("a title's guests: in brackets or not, several, up to the dash; no word that only has \"ft\" in it")
    void theGuestsOfATitle() {
        assertThat(LibraryKey.guestsOf("The Weeknd - I Feel It Coming (feat. Daft Punk)")).containsExactly("daftpunk");
        assertThat(LibraryKey.guestsIn("Starboy [ft. Daft Punk & The Weeknd]")).containsExactly("daftpunk", "weeknd");
        assertThat(LibraryKey.guestsIn("Wake Me Up featuring Aloe Blacc - Radio Edit")).containsExactly("aloeblacc");
        assertThat(LibraryKey.guestsIn("Feat. Rihanna")).containsExactly("rihanna");
        assertThat(LibraryKey.guestsIn("I Feel It Coming feat. Daft Punk (Radio Edit)")).as("a version in brackets after the guest")
                .containsExactly("daftpunk");
        assertThat(LibraryKey.guestsIn("Titanium ft. Sia [Extended Mix]")).containsExactly("sia");
        assertThat(LibraryKey.guestsIn("Song (feat. Daft Punk")).as("a bracket not closed").containsExactly("daftpunk");
        assertThat(LibraryKey.guestsIn("Left Behind")).as("\"ft\" inside a word").isEmpty();
        assertThat(LibraryKey.guestsIn("Gift of Love (Radio Edit)")).isEmpty();
        assertThat(LibraryKey.guestsOf("Daft Punk - Veridis Quo")).isEmpty();
        assertThat(LibraryKey.guestsOf("Kygo feat. Selena Gomez - It Ain't Me")).as("the artist's part is the key's own").isEmpty();
        assertThat(LibraryKey.guestsIn(null)).isEmpty();
    }

    @Test
    @DisplayName("the artist and the title of a rekordbox track are the AI's one line")
    void theArtistAndTitle_asOneLine() {
        assertThat(LibraryKey.of("Selena Gomez, Kygo", "It Ain't Me (Original Mix)")).isEqualTo(LibraryKey.of("Kygo & Selena Gomez - It Ain't Me"));
        assertThat(LibraryKey.of("", "Intro")).isEqualTo(LibraryKey.of("Intro"));
    }

    @Test
    @DisplayName("the same title, no artist in common (or none known): \"? Podobny\"")
    void theSameTitle_anotherArtist_isSimilar() {
        assertThat(mark("Wilki - Baśka", "Dżem - Baśka")).isEqualTo(LibraryMark.SIMILAR);
        assertThat(mark("Baśka", "Wilki - Baśka")).as("the AI named no artist").isEqualTo(LibraryMark.SIMILAR);
        assertThat(mark("Wilki - Baśka", "Baśka")).as("the file names none").isEqualTo(LibraryMark.SIMILAR);
        assertThat(mark("Wilki - Baśka", "Dżem - Baśka", "Wilki - Baśka (Live)")).as("one of them is the song").isEqualTo(LibraryMark.HAVE);
    }

    @Test
    @DisplayName("another title: ✗; a title too short to tell songs apart is never \"similar\"")
    void anotherTitle_isMissing() {
        assertThat(mark("Daft Punk - One More Time", "Daft Punk - Digital Love")).isEqualTo(LibraryMark.MISSING);
        assertThat(mark("Artist - Part One - Part Two", "Artist - Part One")).as("a dash that names no version stays").isEqualTo(LibraryMark.MISSING);
        assertThat(mark("Kult - Hej", "Golec uOrkiestra - Hej")).as("\"hej\": too short to say \"similar\"").isEqualTo(LibraryMark.MISSING);
        assertThat(mark("Kult - Hej", "Kult - Hej")).isEqualTo(LibraryMark.HAVE);
        assertThat(mark("Wilki - Baśka")).isEqualTo(LibraryMark.MISSING);
    }

    @Test
    @DisplayName("an M3U's name read the other way round: \"✓\" with an artist in common, never \"? Podobny\" by its title alone")
    void aSwappedKey_isHaveOrNothing() {
        List<LibraryKey> none = List.of();
        List<LibraryKey> swapped = List.of(LibraryKey.of("Autobiografia - Perfect"), LibraryKey.of("Bohemian Rhapsody - Queen"));
        assertThat(LibraryKey.of("Ed Sheeran - Perfect").markIn(none, swapped)).as("the band's name is no song of that title")
                .isEqualTo(LibraryMark.MISSING);
        assertThat(LibraryKey.of("Jessie J - Queen").markIn(none, swapped)).isEqualTo(LibraryMark.MISSING);
        assertThat(LibraryKey.of("Autobiografia - Perfect").markIn(none, swapped)).as("the AI wrote it the other way round too")
                .isEqualTo(LibraryMark.HAVE);
        assertThat(LibraryKey.of("Ed Sheeran - Perfect").markIn(List.of(LibraryKey.of("Ed Sheeran - Perfect (Acoustic)")), swapped))
                .isEqualTo(LibraryMark.HAVE);
    }

    @Test
    @DisplayName("the match names the track that gave the mark: the one with an artist in common before another of the title")
    void matchNamesTheTrack() {
        LibraryKey dzem = LibraryKey.of("Dżem - Baśka");
        LibraryKey wilki = LibraryKey.of("Wilki - Baśka");
        LibraryKey swapped = LibraryKey.of("Baśka - Wilki");

        assertThat(wilki.matchIn(List.of(dzem, wilki), List.of())).isEqualTo(new LibraryKey.Match(LibraryMark.HAVE, wilki));
        assertThat(LibraryKey.of("Lady Pank - Baśka").matchIn(List.of(dzem, wilki), List.of()))
                .isEqualTo(new LibraryKey.Match(LibraryMark.SIMILAR, dzem));
        assertThat(LibraryKey.of("Baśka - Wilki").matchIn(List.of(), List.of(swapped)))
                .isEqualTo(new LibraryKey.Match(LibraryMark.HAVE, swapped));
        assertThat(LibraryKey.of("ABBA - SOS").matchIn(List.of(dzem), List.of()))
                .isEqualTo(new LibraryKey.Match(LibraryMark.MISSING, null));
    }

    /**
     * The spellings made one on the key without its spaces — as V60 changes the keys saved before, by the same two replaces in the
     * same order (the migration's SQL is checked against this in LibraryKeySpellingsMigrationIT). Other songs stay apart.
     */
    @Test
    @DisplayName("the spellings are made one on the key, as the migration does; other songs stay apart")
    void spellings() {
        assertThat(LibraryKey.spelledOne("livingonaprayer")).isEqualTo("livinonaprayer");
        assertThat(LibraryKey.spelledOne("mambonumber5")).isEqualTo("mambono5");
        assertThat(LibraryKey.of("Bon Jovi - Livin' On A Prayer").title()).isEqualTo("livinonaprayer");
        assertThat(mark("Ed Sheeran - Perfect", "Ed Sheeran - Perfect Symphony")).isEqualTo(LibraryMark.MISSING);
        assertThat(mark("Queen - Bohemian Rhapsody", "Queen - Bohemian Rhapsody")).isEqualTo(LibraryMark.HAVE);
        assertThat(mark("Ed Sheeran - Sing", "Nine Inch Nails - Sin")).as("a title of 3 letters alone is never \"?\"").isEqualTo(LibraryMark.MISSING);
    }

    /**
     * A producer after a dash is a version: cut as "- Original Mix" is (V79 cuts the keys saved before the same way). A title whose
     * own words merely start with "prod" ("Prodigy", "Production Line") keeps them.
     */
    @Test
    @DisplayName("\"- Prod. by X\" is cut from the title; a word that only starts with \"prod\" is not")
    void producer() {
        assertThat(LibraryKey.of("Bebeshito, Dj Honda, DJ Jerry", "Toketeo - Prod. by Dj Honda x DJ Jerry").title()).isEqualTo("toketeo");
        assertThat(LibraryKey.of("X - Song - Prod.by Y").title()).isEqualTo("song");
        assertThat(LibraryKey.of("X - Song - Prodigy Tribute").title()).isEqualTo("songprodigytribute");
        assertThat(LibraryKey.of("X - Song - Production Line").title()).isEqualTo("songproductionline");
        assertThat(LibraryKey.of("X - Song - Prod. Bylina").title()).as("\"by\" only as a word").isEqualTo("songprodbylina");
        assertThat(LibraryKey.of("X - Prod by Y").title()).as("a title of the producer alone stays").isEqualTo("prodbyy");
    }

    @Test
    @DisplayName("nothing to compare is empty; a long name is cut to the columns")
    void emptyAndLong() {
        assertThat(LibraryKey.of(null).isEmpty()).isTrue();
        assertThat(LibraryKey.of(" (Radio Edit) - !!").isEmpty()).isTrue();
        LibraryKey longOne = LibraryKey.of("a".repeat(500) + " - " + "b".repeat(500));
        assertThat(longOne.title()).hasSize(LibraryKey.MAX);
        assertThat(longOne.artists()).hasSize(LibraryKey.MAX);
    }
}
