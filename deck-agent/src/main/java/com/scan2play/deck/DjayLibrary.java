package com.scan2play.deck;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.sqlite.SQLiteConfig;

/**
 * djay Pro (Algoriddim): its library and history in one SQLite database, {@code MediaLibrary.db} ({@code Music\djay\djay Media
 * Library} on Windows, {@code ~/Music/djay/djay Media Library.djayMediaLibrary} on macOS), a key-value store (YapDatabase): table
 * {@code database2}, a history entry a row of collection {@code historySessionItems}, its value an archived object ({@link Tsaf}) with
 * the song ({@code titleID.artist}, {@code titleID.title}), the deck and the start. Opened read-only, never written: djay writes it
 * (and its {@code -wal}) while it runs.
 *
 * <p>djay writes an entry about a second after a song becomes audible (on the deck the crossfader opens), with no end and no "played"
 * — so a song counts once it has had {@link #PLAYED_AFTER} without another entry on its deck (a song loaded by mistake and replaced,
 * a restart of the same song: the later entry counts), and once while it lasts ({@link #played}). The library's own rows (titles, analysis, play counts) are written on load
 * already, or rise with the entry: not read. Seen in djay Pro 6.0 on Windows 11 (docs/context/05-1d-panel-heading-queue.md).
 */
final class DjayLibrary implements HistorySource {

    /** How long a song plays before it counts: the music apps' rule ({@link NowPlaying#PLAYED_AFTER}). */
    static final Duration PLAYED_AFTER = NowPlaying.PLAYED_AFTER;

    /** At most this many entries a read: a night's set, never a library's whole history. */
    static final int MAX_ENTRIES = 2000;

    static final String COLLECTION = "historySessionItems";

    /** The entries looked at: more than the server takes (12 hours), so a song's earlier entry is still there to compare with. */
    static final Duration TONIGHT = Duration.ofHours(24);

    /** A song's length when djay does not say it. */
    static final Duration LENGTH_UNKNOWN = Duration.ofMinutes(5);

    /** This many of the newest entries unreadable in a row: djay's format changed, not one odd entry. */
    static final int UNREADABLE = 3;

    private final List<Path> databases;
    private final Clock clock;
    private Path current;
    /** When the earliest entry still under {@link #PLAYED_AFTER} at the last read comes of age: the history read again then. */
    private Instant nextDue;

    DjayLibrary(List<Path> databases) {
        this(databases, Clock.systemUTC());
    }

    DjayLibrary(List<Path> databases, Clock clock) {
        this.databases = databases;
        this.clock = clock;
    }

    @Override
    public String program() {
        return "djay";
    }

    @Override
    public boolean present() {
        return databases.stream().anyMatch(Files::isRegularFile);
    }

    /**
     * The files' versions — and, once an entry read too young comes of age, its time: djay writes nothing then, yet the song now
     * counts.
     */
    @Override
    public String version() throws IOException {
        current = databases.stream().filter(Files::isRegularFile).max(Comparator.comparing(NewestFile::databaseWrittenAt)).orElse(null);
        if (current == null) {
            return "";
        }
        Path journal = current.resolveSibling(current.getFileName() + "-wal");
        String files = NewestFile.version(current) + (Files.isRegularFile(journal) ? "|" + NewestFile.version(journal) : "");
        Instant due = nextDue;
        return due != null && !clock.instant().isBefore(due) ? files + "|" + due : files;
    }

    @Override
    public String reading() {
        return current == null ? "" : current.getFileName().toString();
    }

    @Override
    public List<Played> songs() throws IOException {
        if (current == null) {
            return List.of();
        }
        Instant now = clock.instant();
        List<Entry> entries = tonight(read(current), now);
        nextDue = entries.stream().map(entry -> entry.start().plus(PLAYED_AFTER)).filter(now::isBefore).min(Comparator.naturalOrder())
                .orElse(null);
        return played(entries, now);
    }

    /** One history entry: when it became audible, its deck (null: not said), the song and its length. */
    record Entry(Instant start, Integer deck, String artist, String title, Duration length) {
    }

    /**
     * The entries of the database, newest {@value #MAX_ENTRIES}; one that cannot be read (a format not known yet) left out. The newest
     * {@value #UNREADABLE} unreadable, or all there are: an error, which the window shows as "nie da się odczytać" — no songs and no
     * error would look like a program that works.
     */
    static List<Entry> read(Path database) throws IOException {
        SQLiteConfig options = new SQLiteConfig();
        options.setReadOnly(true);
        options.setBusyTimeout(3000);
        try (Connection connection = options.createConnection("jdbc:sqlite:" + database.toAbsolutePath());
             PreparedStatement query = connection.prepareStatement(
                     "SELECT data FROM database2 WHERE collection = ? ORDER BY rowid DESC LIMIT " + MAX_ENTRIES)) {
            query.setString(1, COLLECTION);
            List<Entry> entries = new ArrayList<>();
            int newestUnreadable = 0;
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    Entry entry = entry(rows.getBytes(1));
                    if (entry != null) {
                        entries.add(entry);
                    } else if (entries.isEmpty()) {
                        newestUnreadable++;
                    }
                }
            }
            if (newestUnreadable >= UNREADABLE || newestUnreadable > 0 && entries.isEmpty()) {
                throw new IOException("djay: history entries in a format not known");
            }
            return entries;
        } catch (SQLException e) {
            throw new IOException("djay: " + e.getMessage(), e);
        }
    }

    /** An entry from its archived value; null when it cannot be read or has no start or no song. */
    static Entry entry(byte[] data) {
        Map<String, Object> item;
        try {
            item = Tsaf.decode(data);
        } catch (RuntimeException e) {
            return null;
        }
        Object song = item.get("titleID");
        Object start = item.get("startTime");
        if (!(song instanceof Map<?, ?> title) || !(start instanceof Instant at)) {
            return null;
        }
        Integer deck = item.get("deckNumber") instanceof Number number ? number.intValue() : null;
        Played played = new Played(at, text(title.get("artist")), text(title.get("title")));
        return played.isEmpty() ? null : new Entry(at, deck, played.artist(), played.title(), length(title.get("duration")));
    }

    private static String text(Object value) {
        return value instanceof String s ? s : "";
    }

    private static Duration length(Object seconds) {
        return seconds instanceof Double s && s > 0 && s < TONIGHT.toSeconds() ? Duration.ofMillis(Math.round(s * 1000)) : LENGTH_UNKNOWN;
    }

    /** Tonight's entries ({@link #TONIGHT}) by their start: djay keeps every night in the one database. */
    static List<Entry> tonight(List<Entry> entries, Instant now) {
        Instant since = now.minus(TONIGHT);
        return entries.stream().filter(entry -> entry.start().isAfter(since)).sorted(Comparator.comparing(Entry::start)).toList();
    }

    /**
     * The entries that played, of entries by their start: {@link #PLAYED_AFTER} since it, and no later entry on the same deck within it —
     * that one replaced it (another song, or the same one started again). An entry of a song that still lasts is the same play: djay
     * writes another one for it, and a guest asking for the song while it plays must not have the request marked by it.
     */
    static List<Played> played(List<Entry> entries, Instant now) {
        List<Played> songs = new ArrayList<>();
        Map<List<String>, Instant> lasts = new HashMap<>();
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (now.isBefore(entry.start().plus(PLAYED_AFTER))) {
                break;   // and so are all the later ones
            }
            if (replaced(entries, i)) {
                continue;
            }
            Instant until = lasts.put(List.of(entry.artist(), entry.title()), entry.start().plus(entry.length()));
            if (until == null || !entry.start().isBefore(until)) {
                songs.add(new Played(entry.start(), entry.artist(), entry.title()));
            }
        }
        return songs;
    }

    private static boolean replaced(List<Entry> entries, int index) {
        Entry entry = entries.get(index);
        Instant counts = entry.start().plus(PLAYED_AFTER);
        for (int i = index + 1; i < entries.size() && entries.get(i).start().isBefore(counts); i++) {
            Entry later = entries.get(i);
            if (entry.deck() != null && entry.deck().equals(later.deck()) && later.start().isAfter(entry.start())) {
                return true;
            }
        }
        return false;
    }

    /**
     * djay's archive of an object ("TSAF"): a 20-byte header (the strings' count at 16, little-endian), then one value. A value is a
     * tag and what follows: {@code 0x2b} an object — its class name, then each field as its value followed by its name, ended by
     * {@code 0x00}; {@code 0x08} a UTF-8 string ended by {@code 0x00}; {@code 0x05} and a byte, a string seen before (counted from 0
     * in the order they came, field names too); {@code 0x0f} and a signed byte; {@code 0x2d} the number 1; {@code 0x14} a double and
     * {@code 0x30} a date (a double, seconds since 2001-01-01 UTC), both little-endian at the next multiple of 8 from the value's
     * start. Any other tag: not known yet, an error (the entry is left out, never guessed). Seen in djay Pro 6.0's history entries.
     */
    static final class Tsaf {

        private static final long APPLE_EPOCH = 978_307_200L;

        /** Objects in objects: an entry has 2. Damaged data nested without end would overflow the stack and stop the program's looks. */
        private static final int MAX_DEPTH = 16;

        private final ByteBuffer bytes;
        private final List<String> strings = new ArrayList<>();
        private int depth;

        private Tsaf(byte[] data) {
            this.bytes = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        }

        /** The object's fields (a nested object is a map, a date an Instant); an error when it is not a TSAF object. */
        static Map<String, Object> decode(byte[] data) {
            if (data == null || data.length < 21 || data[0] != 'T' || data[1] != 'S' || data[2] != 'A' || data[3] != 'F') {
                throw new IllegalArgumentException("not TSAF");
            }
            Tsaf archive = new Tsaf(data);
            archive.bytes.position(20);
            if (!(archive.value() instanceof Map<?, ?> object)) {
                throw new IllegalArgumentException("not an object");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> fields = (Map<String, Object>) object;
            return fields;
        }

        private Object value() {
            int tag = Byte.toUnsignedInt(bytes.get());
            return switch (tag) {
                case 0x08 -> string();
                case 0x05 -> {
                    int index = Byte.toUnsignedInt(bytes.get());
                    if (index >= strings.size()) {
                        throw new IllegalArgumentException("a reference to no string");
                    }
                    yield strings.get(index);
                }
                case 0x0f -> (int) bytes.get();
                case 0x2d -> 1;
                case 0x14 -> aligned();
                case 0x30 -> {
                    double seconds = aligned();
                    yield Instant.ofEpochSecond(APPLE_EPOCH).plusNanos(Math.round(seconds * 1_000_000_000d));
                }
                case 0x2b -> object();
                default -> throw new IllegalArgumentException("tag 0x" + Integer.toHexString(tag));
            };
        }

        private String string() {
            int start = bytes.position();
            int end = start;
            while (bytes.get(end) != 0) {
                end++;
            }
            String text = new String(bytes.array(), start, end - start, StandardCharsets.UTF_8);
            bytes.position(end + 1);
            strings.add(text);
            return text;
        }

        private double aligned() {
            bytes.position((bytes.position() + 7) & ~7);
            return bytes.getDouble();
        }

        private Map<String, Object> object() {
            if (++depth > MAX_DEPTH) {
                throw new IllegalArgumentException("nested too deep");
            }
            Map<String, Object> fields = new HashMap<>();
            fields.put("class", value());
            while (bytes.get(bytes.position()) != 0) {
                Object value = value();
                if (!(value() instanceof String name)) {
                    throw new IllegalArgumentException("a field without a name");
                }
                fields.put(name, value);
            }
            bytes.get();
            depth--;
            return fields;
        }
    }
}
