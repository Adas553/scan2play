package com.scan2play.util;

import com.scan2play.model.LibraryMark;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A song of the DJ's library as the queue matches it (V42): its {@code title} and its {@code artists}, each
 * {@link SongNames#comparable} — the case, the accents and the punctuation never tell two songs apart:
 * <ul>
 *     <li>the title without a version: in brackets ("(Radio Edit)", "[Extended Mix]", "(feat. X)") or after a dash with a version's
 *     word ("- Original Mix", "- 2011 Remaster", "- Live", "- Prod. by X"), and without a guest artist ("feat. X");</li>
 *     <li>the spellings of one word made one (V60, {@link #SPELLINGS}): "Livin'" is "Living", "Mambo No. 5" is "Mambo Number 5";</li>
 *     <li>the artists a set, sorted and joined by "+": split at ",", "&amp;", "x", "and", "i", "feat.", "vs" …, each without a leading
 *     "The" — "Kygo &amp; Selena Gomez" is "Selena Gomez, Kygo".</li>
 * </ul>
 * A request is "✓" when the library has its title with an artist in common, "? Podobny" with the title alone ({@link #markIn}).
 * The match is by these keys alone; the names as the file writes them ({@code DjLibraryParser.Track}) are only shown.
 */
public record LibraryKey(String title, String artists) {

    /** The longest key: as the columns {@code dj_library_track.title_key} and {@code artists}. */
    public static final int MAX = 200;

    /** A title shorter than this ("Hej", "Sen") is too common to call another artist's song of that name "similar". */
    static final int SHORTEST_TITLE = 4;

    /** Between the artists of a song. */
    private static final Pattern ARTISTS = Pattern.compile(
            "(?i)\\s*(?:,|;|&|\\+|/|\\s(?:x|and|i|oraz|feat\\.?|ft\\.?|featuring|vs\\.?|with)\\s)\\s*");

    private static final Pattern THE = Pattern.compile("(?i)^the\\s+");

    /** A version in brackets: "(Radio Edit)", "[Extended Mix]", "(feat. Rihanna)". */
    private static final Pattern BRACKETS = Pattern.compile("\\([^)]*\\)|\\[[^]]*]");

    /** A guest artist in a title, up to the dash or the end: "feat. Rihanna", "ft. X", "featuring Y". */
    private static final Pattern FEATURING = Pattern.compile("(?i)\\s(?:feat\\.?|ft\\.?|featuring)\\s[^-]*");

    /**
     * The last part after a dash when it names a version: "Original Mix", "2011 Remaster", "Live", or the producer: "Prod. by X",
     * "Produced by X" (Serato and the files from the internet write "Toketeo - Prod. by Dj Honda x DJ Jerry"; V79 cut the keys saved
     * before the same way). The word "prod" alone is not one: "- Prodigy Tribute" is a title's own words.
     */
    private static final Pattern VERSION_AFTER_DASH = Pattern.compile(
            "(?i)\\s-\\s[^-]*\\b(?:mix|edit|remix|version|remaster(?:ed)?|radio|extended|original|club|live|acoustic|instrumental"
                    + "|rework|bootleg|vip|dub|prod(?:uced\\s+|\\.\\s*|\\s+)by)\\b[^-]*$");

    /**
     * The spellings of one word written two ways, made one in a title's key — on the key as {@link SongNames#comparable} leaves it,
     * without spaces, so that the keys saved before (V60 changes them the same way) can be changed too: "ing" is "in" ("Livin' On A
     * Prayer" and "Living on a Prayer", "Stayin' Alive" and "Staying Alive" — a file's name drops the apostrophe as well), "number" is
     * "no" ("Mambo No. 5", "Mambo Number 5"). In the same order as the migration's. Two titles of one artist made one by it ("Sing",
     * "Sin") would say "✓" for each other: a song a DJ would have both of is rare, and the title alone of 3 letters is never "?".
     */
    static final String[][] SPELLINGS = {{"ing", "in"}, {"number", "no"}};

    /** The AI's one line, "Artist - Title" (the first dash parts them; none: a title alone). */
    public static LibraryKey of(String name) {
        String line = SongNames.tidy(name);
        int dash = line.indexOf(" - ");
        return dash < 0 ? of("", line) : of(line.substring(0, dash), line.substring(dash + 3));
    }

    /** A track of a collection, by its artist and title as the program keeps them. */
    public static LibraryKey of(String artist, String title) {
        String artists = Arrays.stream(ARTISTS.split(SongNames.tidy(artist)))
                .map(one -> SongNames.comparable(THE.matcher(one.strip()).replaceFirst("")))
                .filter(one -> !one.isEmpty()).distinct().sorted().collect(Collectors.joining("+"));
        String core = BRACKETS.matcher(SongNames.tidy(title)).replaceAll(" ");
        core = VERSION_AFTER_DASH.matcher(FEATURING.matcher(" " + core).replaceAll(" ").strip()).replaceAll("");
        return new LibraryKey(cut(spelledOne(SongNames.comparable(core))), cut(artists));
    }

    /**
     * A guest named in a title, in brackets or not: "(feat. Daft Punk)", "[ft. X &amp; Y]", "featuring Z - Remix" up to the dash,
     * "feat. Sia (Extended)" up to the version's bracket. The word alone: "Left Behind" names no one.
     */
    private static final Pattern GUESTS = Pattern.compile(
            "(?i)(?:^|[\\s(\\[])(?:feat\\.?|ft\\.?|featuring)\\s+([^()\\[\\]]+?)\\s*(?:[)\\]]|(?=[(\\[])|\\s-\\s|$)");

    /**
     * The artists a song's title names as its guests — "I Feel It Coming (feat. Daft Punk)": "daftpunk" —, as the keys of {@link #artists()}.
     * The key of a song leaves them out ({@link #of(String, String)} cuts "feat. X" from the title, so a library's title matches a
     * request's); a guest is still one of the song's artists for "Bingo muzyczne".
     */
    public static Set<String> guestsIn(String title) {
        Set<String> guests = new TreeSet<>();
        Matcher found = GUESTS.matcher(SongNames.tidy(title));
        while (found.find()) {
            Arrays.stream(ARTISTS.split(found.group(1)))
                    .map(one -> SongNames.comparable(THE.matcher(one.strip()).replaceFirst("")))
                    .filter(one -> !one.isEmpty()).forEach(guests::add);
        }
        return guests;
    }

    /** {@link #guestsIn(String)} of the AI's one line, "Artist - Title": a guest in its title part. */
    public static Set<String> guestsOf(String name) {
        String line = SongNames.tidy(name);
        int dash = line.indexOf(" - ");
        return dash < 0 ? guestsIn(line) : guestsIn(line.substring(dash + 3));
    }

    /**
     * The title of the AI's one line with its version, without its guests: "Lady (Radio Edit)" and "Lady" are one song ({@link #of(String)})
     * and two versions, "Lady (feat. X)" is the same version as "Lady".
     */
    public static String versionOf(String name) {
        String line = SongNames.tidy(name);
        int dash = line.indexOf(" - ");
        return spelledOne(SongNames.comparable(GUESTS.matcher(dash < 0 ? line : line.substring(dash + 3)).replaceAll(" ")));
    }

    /** No title left to match: a line of punctuation, a version alone. */
    public boolean isEmpty() {
        return title.isEmpty();
    }

    /**
     * This request against the library's tracks of its title: "✓" when one of them has an artist in common, "? Podobny" when none
     * has (and the title is long enough to say so), "✗" when there is no track of the title.
     */
    public LibraryMark markIn(Collection<LibraryKey> library) {
        return markIn(library, Set.of());
    }

    /**
     * The same with the {@code swapped} keys of an M3U's names read the other way round ({@code DjLibraryParser.Library}): one of them
     * with an artist in common is "✓" too, but the same title alone is never "? Podobny" — its title is an artist's name, and "Ed
     * Sheeran - Perfect" is no song like the band Perfect's.
     */
    public LibraryMark markIn(Collection<LibraryKey> library, Collection<LibraryKey> swapped) {
        return matchIn(library, swapped).mark();
    }

    /** The mark of a request and the library's track that gave it (null for "✗"): the queue shows that track's tempo and key. */
    public record Match(LibraryMark mark, LibraryKey track) {
    }

    /** {@link #markIn(Collection, Collection)} with the track it found: "✓" the one with an artist in common, "?" one of the title. */
    public Match matchIn(Collection<LibraryKey> library, Collection<LibraryKey> swapped) {
        if (isEmpty()) {
            return new Match(LibraryMark.MISSING, null);
        }
        Set<String> mine = artists.isEmpty() ? Set.of() : new HashSet<>(Arrays.asList(artists.split("\\+")));
        LibraryKey sameTitle = null;
        for (LibraryKey track : library) {
            if (title.equals(track.title)) {
                if (track.sharesAnArtistWith(mine)) {
                    return new Match(LibraryMark.HAVE, track);
                }
                if (sameTitle == null) {
                    sameTitle = track;
                }
            }
        }
        for (LibraryKey track : swapped) {
            if (title.equals(track.title) && track.sharesAnArtistWith(mine)) {
                return new Match(LibraryMark.HAVE, track);
            }
        }
        return sameTitle != null && title.length() >= SHORTEST_TITLE ? new Match(LibraryMark.SIMILAR, sameTitle)
                : new Match(LibraryMark.MISSING, null);
    }

    private boolean sharesAnArtistWith(Set<String> theirs) {
        return !artists.isEmpty() && Arrays.stream(artists.split("\\+")).anyMatch(theirs::contains);
    }

    /** A title's key with {@link #SPELLINGS} made one. */
    static String spelledOne(String key) {
        String one = key;
        for (String[] spelling : SPELLINGS) {
            one = one.replace(spelling[0], spelling[1]);
        }
        return one;
    }

    private static String cut(String key) {
        return key.length() > MAX ? key.substring(0, MAX) : key;
    }
}
