package com.scan2play.util;

import org.junit.jupiter.api.Test;

import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The hosts' lists (V29): what a line of the list matches, and what the form's text is kept as. */
class SongListTest {

    @Test
    void anArtist_matchesEverySongOfTheirs() {
        SongList list = SongList.of("Akcent");

        assertThat(list.matches("Akcent - Przez twe oczy zielone")).isTrue();
        assertThat(list.matches("Zenek Martyniuk - Przekorny los")).isFalse();
    }

    @Test
    void aTitle_matchesTheSongByAnyone_asPeopleReadIt() {
        SongList list = SongList.of("przez twe oczy ZIELONE\nsanah – Szampan");

        assertThat(list.matches("Akcent - Przez twe oczy zielone")).isTrue();
        assertThat(list.matches("Sanah - Szampan")).as("the dash, the case").isTrue();
        assertThat(list.matches("Baśka")).isFalse();
    }

    /** A line with an artist and a title is that song however many artists are named, as the queue tells songs apart. */
    @Test
    void anArtistAndATitle_matchTheSongByTheArtistWithOthersToo() {
        SongList list = SongList.of("sanah – Szampan\nKygo & Selena Gomez - It Ain't Me");

        assertThat(list.matches("sanah, Dawid Podsiadło - Szampan")).isTrue();
        assertThat(list.matches("Dawid Podsiadło & Sanah - Szampan (Remix)")).as("in any order, any version").isTrue();
        assertThat(list.matches("Dawid Podsiadło - Szampan (feat. sanah)")).as("a guest named in the title").isTrue();
        assertThat(list.matches("Kygo - It Ain't Me")).as("the line names two, the request one").isTrue();

        assertThat(list.matches("Dawid Podsiadło - Szampan")).as("another artist's song of the title").isFalse();
        assertThat(list.matches("sanah, Dawid Podsiadło - Kolońska i szlugi")).as("another song of hers").isFalse();
        assertThat(list.matches("sanah, Dawid Podsiadło - Szampany")).isFalse();
    }

    /** A line with a version is that recording alone: hosts who do not want the remix still hear the song. */
    @Test
    void aLineWithAVersion_isNotTheOriginal_norAnotherVersion() {
        SongList list = SongList.of("Akcent - Gwiazda (Remix)\nPerfect - Autobiografia - karaoke\nModjo - Lady (Radio Edit)");

        assertThat(list.matches("Akcent - Gwiazda (Remix)")).isTrue();
        assertThat(list.matches("AKCENT – Gwiazda - remix")).as("the same version written another way").isTrue();
        assertThat(list.matches("Perfect - Autobiografia (Karaoke)")).isTrue();
        assertThat(list.matches("Akcent - Gwiazda")).as("the original").isFalse();
        assertThat(list.matches("Akcent - Gwiazda (Live)")).as("another version").isFalse();
        assertThat(list.matches("Perfect - Autobiografia")).isFalse();
        assertThat(list.matches("Modjo & X - Lady")).as("\"(Radio Edit)\" is the recording everyone means").isTrue();
    }

    @Test
    void accentsAndTheLetterL_areIgnored() {
        assertThat(SongList.of("Baśka").matches("Wilki - Baska")).isTrue();
        assertThat(SongList.of("Hej sokoly").matches("Hej sokoły")).isTrue();
    }

    @Test
    void aWord_isFoundWhole_notInsideAnother() {
        SongList list = SongList.of("Szampan");

        assertThat(list.matches("Sanah - Szampany")).isFalse();
        assertThat(SongList.of("Love").matches("Glove - Song")).isFalse();
    }

    @Test
    void anyOfTheNames_isChecked_theAisSongOrTheGuestsWords() {
        SongList list = SongList.of("Baby Shark");

        assertThat(list.matches("Pinkfong - Baby Shark Dance", null)).isTrue();
        assertThat(list.matches(null, "puść baby shark!")).isTrue();
        assertThat(list.matches("", "  ")).isFalse();
    }

    @Test
    void anEmptyList_matchesNothing() {
        assertThat(SongList.of(null).matches("Akcent")).isFalse();
        assertThat(SongList.of("  \n ").isEmpty()).isTrue();
    }

    @Test
    void tidy_keepsOneEntryPerLine_withoutBlanksRepeatsOrLinesTooShortToMatch() {
        String typed = "  Akcent  \r\n\r\nakcent\nA\nej\nsanah – Szampan\n";

        assertThat(SongList.tidy(typed)).isEqualTo("Akcent\nsanah - Szampan");
        assertThat(SongList.tidy(" \n ")).isNull();
        assertThat(SongList.tidy(null)).isNull();
    }

    @Test
    void tidy_keepsAtMostAHundredLines_eachOfAtMost150Characters() {
        String many = IntStream.rangeClosed(1, 150).mapToObj(i -> "Song " + i).collect(Collectors.joining("\n"));
        String longLine = "x".repeat(400);

        assertThat(SongList.tidy(many).lines()).hasSize(SongList.MAX_LINES).last().isEqualTo("Song 100");
        assertThat(SongList.tidy(longLine)).hasSize(SongList.LINE_MAX);
        String full = IntStream.rangeClosed(1, 120).mapToObj(i -> i + "x".repeat(200)).collect(Collectors.joining("\n"));
        assertThat(SongList.tidy(full).length()).as("fits the column").isLessThanOrEqualTo(SongList.TEXT_MAX);
    }

    /** What a list typed holds, counted as {@link SongList#tidy} keeps it but without its limit: the page says what did not fit. */
    @Test
    void entries_countsWhatTidyKeeps_beyondTheLimitToo() {
        String many = IntStream.rangeClosed(1, 150).mapToObj(i -> "Song " + i).collect(Collectors.joining("\n"));

        assertThat(SongList.entries(many)).isEqualTo(150);
        assertThat(SongList.entries("  Akcent  \r\n\r\nakcent\nA\nej\nsanah – Szampan\n")).as("as tidy: no blanks, repeats, short ones")
                .isEqualTo(2);
        assertThat(SongList.entries(null)).isZero();
    }
}
