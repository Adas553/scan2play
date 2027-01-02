package com.scan2play.util;

import com.scan2play.model.LibraryMark;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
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
     * before the same way). The word "prod" alone is not one: "- Prodigy Tribute" is a title's own words. In Polish "remiks", "na żywo"
     * and "wersja" (V101 for the keys saved before): a word added here needs such a migration.
     */
    private static final Pattern VERSION_AFTER_DASH = Pattern.compile(
            "(?i)\\s-\\s[^-]*\\b(?:mix|edit|remix|remiks|version|wersja|na\\s+[żŻz]ywo|remaster(?:ed)?|radio|extended|original"
                    + "|club|live|acoustic|instrumental|rework|bootleg|vip|dub|prod(?:uced\\s+|\\.\\s*|\\s+)by)\\b[^-]*$");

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

    /** {@link #of(String)} with the guests its title names among the artists: "X - Y (feat. Z)" is a song of X and of Z. */
    public static LibraryKey withGuests(String name) {
        LibraryKey song = of(name);
        Set<String> artists = new TreeSet<>(guestsOf(name));
        if (artists.isEmpty()) {
            return song;
        }
        if (!song.artists.isEmpty()) {
            artists.addAll(Arrays.asList(song.artists.split("\\+")));
        }
        return new LibraryKey(song.title, cut(String.join("+", artists)));
    }

    /** A word that makes the words in brackets or after the last dash a version, as {@link SongNames#comparable} leaves it. */
    private static final Pattern VERSION_WORD = Pattern.compile("\\w*mi(?:x|ks)|rmx|edit|version|wersja|live|zywo|koncert\\w*|unplugged|acoustic"
            + "|akustyczn\\w*|instrumental\\w*|karaoke|cover|rework|bootleg|mashup|vip|dub|demo|slowed|sped|nightcore|part|pt|cz|czesc");

    /** The words, with any number, of a version that is the recording everyone means: "(Radio Edit)", "(Original Mix)", "- 2011 Remaster". */
    private static final Pattern USUAL_WORD = Pattern.compile("original|oryginaln\\w*|extended|radio|radiow\\w*|album|albumow\\w*|single|full|long"
            + "|studio|stereo|mono|digital|remaster|remastered|mix|miks|edit|version|wersja");

    /**
     * Which version of its song the AI's one line names, as it writes it: "Lady (Hear Me Tonight) (DJ X Remix)" is "DJ X Remix", "Arahja -
     * Live" is "Live". "" for the recording everyone means — no version named, the rest of a longer title in brackets, a guest artist, or
     * {@link #USUAL_WORD}s alone.
     */
    public static String versionOf(String name) {
        String line = SongNames.tidy(name);
        int dash = line.indexOf(" - ");
        String title = GUESTS.matcher(dash < 0 ? line : line.substring(dash + 3))
                .replaceAll(guest -> guest.group().endsWith("- ") ? " - " : " ");
        List<String> parts = new ArrayList<>(BRACKETS.matcher(title).results()
                .map(part -> part.group().substring(1, part.group().length() - 1).strip()).toList());
        String unbracketed = BRACKETS.matcher(title).replaceAll(" ");
        int lastDash = unbracketed.lastIndexOf(" - ");
        if (lastDash >= 0) {
            parts.add(unbracketed.substring(lastDash + 3).strip());
        }
        return parts.stream().filter(LibraryKey::namesAnotherVersion).collect(Collectors.joining(", "));
    }

    private static boolean namesAnotherVersion(String part) {
        List<String> words = Arrays.stream(part.split("[^\\p{L}\\p{M}\\p{N}]+")).map(SongNames::comparable).filter(word -> !word.isEmpty()).toList();
        return words.stream().anyMatch(word -> VERSION_WORD.matcher(word).matches())
                && !words.stream().allMatch(word -> USUAL_WORD.matcher(word).matches() || word.chars().allMatch(Character::isDigit));
    }

    /** Whether two names of one song mean the same version of it ({@link #versionOf}), however each is written. */
    public static boolean sameVersion(String one, String other) {
        return SongNames.comparable(versionOf(one)).equals(SongNames.comparable(versionOf(other)));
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
