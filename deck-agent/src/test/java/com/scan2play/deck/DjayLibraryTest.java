package com.scan2play.deck;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** djay Pro's history: its archived entries ("TSAF") in MediaLibrary.db, and when an entry counts as played. */
class DjayLibraryTest {

    /** A real entry of djay Pro 6.0 on Windows 11: "A New Level" by Derro Baby on deck 2, 2026-12-03 17:19:00.190 in Poland. */
    private static final byte[] REAL_ENTRY = Base64.getDecoder().decode(
            "VFNBRgMAAwADAAAAAAAAABMAAAArCEFEQ0hpc3RvcnlTZXNzaW9uSXRlbQAIMUQ4OTJCNzQtOTE4RS01RjBGLTYyMEUtQ0JBNUIyOUQ5Q0U3AAh1dWlkAAhC"
            + "MzZBREEwNi1FMTk1LTdGMEYtNTg0Ri05QThEREVDQjZDMjIACHNlc3Npb25VVUlEACsIQURDTWVkaWFJdGVtVGl0bGVJRAAINDM3NjVlOTZlYTc5YjlhZTA4"
            + "ZjUyOWIwMWIxZTA4OWEABQIIQSBOZXcgTGV2ZWwACHRpdGxlAAhEZXJybyBCYWJ5AAhhcnRpc3QAFAAAAAAAgMIxYUAIZHVyYXRpb24ACEdYSjJFMjYyMzAx"
            + "OQAIaXNyYwAACHRpdGxlSUQADwIIZGVja051bWJlcgAwAOxRGPrmYMhBCHN0YXJ0VGltZQAIc3BvdGlmeQAIb3JpZ2luU291cmNlSUQAAA==");
    private static final Instant REAL_START = Instant.parse("2026-12-03T16:19:00.190Z");
    private static final Instant NIGHT = Instant.parse("2026-12-05T20:00:00Z");

    @Test
    void aRealEntry_isReadToTheLastByte() {
        Map<String, Object> item = DjayLibrary.Tsaf.decode(REAL_ENTRY);

        assertEquals("ADCHistorySessionItem", item.get("class"));
        assertEquals("spotify", item.get("originSourceID"));
        @SuppressWarnings("unchecked")
        Map<String, Object> title = (Map<String, Object>) item.get("titleID");
        assertEquals("43765e96ea79b9ae08f529b01b1e089a", title.get("uuid"), "a field name met before: a reference");
        assertEquals("GXJ2E2623019", title.get("isrc"));
        assertEquals(137.555, (Double) title.get("duration"), 0.001);

        assertEquals(new DjayLibrary.Entry(REAL_START, 2, "Derro Baby", "A New Level", Duration.ofMillis(137_555)),
                DjayLibrary.entry(REAL_ENTRY));
    }

    /** A tag not seen yet (a later djay): that entry is left out — never guessed —, and nothing else stops. */
    @Test
    void anUnknownTag_leavesTheEntryOut() {
        byte[] changed = REAL_ENTRY.clone();
        int duration = indexOf(changed, (byte) 0x14);
        changed[duration] = (byte) 0x99;

        assertNull(DjayLibrary.entry(changed));
        assertNull(DjayLibrary.entry("not an archive".getBytes(StandardCharsets.UTF_8)));
        assertNull(DjayLibrary.entry(java.util.Arrays.copyOf(REAL_ENTRY, 200)), "cut in the middle");
        byte[] nested = new byte[200_000];
        java.util.Arrays.fill(nested, (byte) 0x2b);
        System.arraycopy(REAL_ENTRY, 0, nested, 0, 20);
        assertNull(DjayLibrary.entry(nested), "nested without end: no StackOverflowError, which would stop the program's looks");
    }

    @Test
    void aSong_countsAfter30s_unlessItsDeckStartedAnotherWithinThem() {
        DjayLibrary.Entry sanah = entry(1, NIGHT, "Sanah", "Szampan");
        DjayLibrary.Entry mistake = entry(2, NIGHT.plusSeconds(60), "Preview", "Załadowana przez pomyłkę");
        DjayLibrary.Entry replaced = entry(2, NIGHT.plusSeconds(70), "Dżem", "Wehikuł czasu");
        DjayLibrary.Entry otherDeck = entry(1, NIGHT.plusSeconds(80), "Kombii", "Słodkiego miłego życia");
        List<DjayLibrary.Entry> night = List.of(sanah, mistake, replaced, otherDeck);

        assertEquals(List.of(), DjayLibrary.played(night, NIGHT.plusSeconds(29)), "under 30 s: not yet");
        assertEquals(List.of(new Played(NIGHT, "Sanah", "Szampan")), DjayLibrary.played(night, NIGHT.plusSeconds(30)));
        assertEquals(List.of(new Played(NIGHT, "Sanah", "Szampan"), new Played(NIGHT.plusSeconds(70), "Dżem", "Wehikuł czasu"),
                        new Played(NIGHT.plusSeconds(80), "Kombii", "Słodkiego miłego życia")),
                DjayLibrary.played(night, NIGHT.plusSeconds(120)), "the one replaced on its deck within 30 s left out; the other deck's not");
    }

    /** The same song started again on its deck (seen after 12 s): one play, from the later start. */
    @Test
    void aSongStartedAgain_isOnePlay_fromTheLaterStart() {
        List<DjayLibrary.Entry> night = List.of(entry(1, NIGHT, "Sanah", "Szampan"), entry(1, NIGHT.plusSeconds(12), "Sanah", "Szampan"));

        assertEquals(List.of(new Played(NIGHT.plusSeconds(12), "Sanah", "Szampan")), DjayLibrary.played(night, NIGHT.plusSeconds(60)));
    }

    /**
     * djay writes another entry of a song that plays on (seen after 130 s of a longer song): one play, also with the next song mixed in
     * between. Played again once it has ended: a play of its own.
     */
    @Test
    void anotherEntryOfASongThatStillLasts_isTheSamePlay() {
        List<DjayLibrary.Entry> night = List.of(entry(1, NIGHT, "Sanah", "Szampan"), entry(2, NIGHT.plusSeconds(90), "Dżem", "Wehikuł czasu"),
                entry(1, NIGHT.plusSeconds(130), "Sanah", "Szampan"), entry(1, NIGHT.plusSeconds(600), "Sanah", "Szampan"));

        assertEquals(List.of(new Played(NIGHT, "Sanah", "Szampan"), new Played(NIGHT.plusSeconds(90), "Dżem", "Wehikuł czasu"),
                new Played(NIGHT.plusSeconds(600), "Sanah", "Szampan")), DjayLibrary.played(night, NIGHT.plusSeconds(900)));
    }

    /** Also with an entry of a wrong clock (a year ahead) in the database: it neither counts nor hides tonight's. */
    @Test
    void onlyTonight_isRead() {
        DjayLibrary.Entry lastWeek = entry(1, NIGHT.minus(Duration.ofDays(7)), "Stary", "Set");
        DjayLibrary.Entry tonight = entry(1, NIGHT, "Sanah", "Szampan");
        DjayLibrary.Entry later = entry(2, NIGHT.plusSeconds(200), "Dżem", "Wehikuł czasu");
        DjayLibrary.Entry nextYear = entry(1, NIGHT.plus(Duration.ofDays(365)), "Zły", "Zegar");

        List<DjayLibrary.Entry> read = DjayLibrary.tonight(List.of(nextYear, later, lastWeek, tonight), NIGHT.plusSeconds(300));
        assertEquals(List.of(tonight, later, nextYear), read);
        assertEquals(2, DjayLibrary.played(read, NIGHT.plusSeconds(300)).size());
    }

    /** A djay whose entries cannot be read: an error, said in the window; one odd entry among readable ones is only left out. */
    @Test
    void aFormatNotKnown_isAnError_oneOddEntryIsNot(@TempDir Path dir) throws Exception {
        Path database = dir.resolve("MediaLibrary.db");
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database)) {
            table(connection);
            insert(connection, DjayLibrary.COLLECTION, "e1", REAL_ENTRY);
            insert(connection, DjayLibrary.COLLECTION, "e2", new byte[]{1});
            insert(connection, DjayLibrary.COLLECTION, "e3", new byte[]{1});
            assertEquals(1, DjayLibrary.read(database).size());

            insert(connection, DjayLibrary.COLLECTION, "e4", new byte[]{1});
            assertThrows(java.io.IOException.class, () -> DjayLibrary.read(database), "the newest three");
        }
    }

    /**
     * The database as djay writes it: read read-only; a song too young is sent once it comes of age though djay writes nothing then
     * (the version changes by itself); another collection's rows (the titles written on load) are not history.
     */
    @Test
    void theDatabase_aSongComesOfAge_withoutDjayWritingAgain(@TempDir Path dir) throws Exception {
        Path database = dir.resolve("djay").resolve("djay Media Library").resolve("MediaLibrary.db");
        Files.createDirectories(database.getParent());
        MutableClock clock = new MutableClock(NIGHT.plusSeconds(10));
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + database)) {
            table(connection);
            insert(connection, "mediaItemTitleIDs", "t1", archive(title("Załadowana", "Tylko")));
            insert(connection, DjayLibrary.COLLECTION, "e1", archive(item("e1", "S", NIGHT, 1, "Sanah", "Szampan")));
            insert(connection, DjayLibrary.COLLECTION, "e0", REAL_ENTRY);   // two days before
        }
        DjayLibrary djay = new DjayLibrary(List.of(dir.resolve("nowhere.db"), database), clock);

        assertTrue(djay.present());
        String version = djay.version();
        assertEquals("MediaLibrary.db", djay.reading());
        assertEquals(List.of(), djay.songs(), "10 s: not yet");
        assertEquals(version, djay.version(), "nothing new yet");

        clock.now = NIGHT.plusSeconds(31);
        String comeOfAge = djay.version();
        assertNotEquals(version, comeOfAge, "read again once the song has had its 30 s");
        assertEquals(List.of(new Played(NIGHT, "Sanah", "Szampan")), djay.songs());
    }

    @Test
    void theDatabase_isLookedFor_whereDjayKeepsIt(@TempDir Path home) throws Exception {
        Platform windows = new Platform(home, Map.of("OneDrive", home.resolve("OneDrive").toString()), true,
                Map.of("music", home.resolve("Muzyka")));
        assertTrue(windows.djayDatabases().containsAll(List.of(
                home.resolve("Music").resolve("djay").resolve("djay Media Library").resolve("MediaLibrary.db"),
                home.resolve("Muzyka").resolve("djay").resolve("djay Media Library").resolve("MediaLibrary.db"),
                home.resolve("OneDrive").resolve("Music").resolve("djay").resolve("djay Media Library").resolve("MediaLibrary.db"))));
        assertTrue(new Platform(home, Map.of(), false).djayDatabases().contains(
                home.resolve("Music").resolve("djay").resolve("djay Media Library.djayMediaLibrary").resolve("MediaLibrary.db")));

        Path elsewhere = home.resolve("D").resolve("Muzyka DJ").resolve("djay").resolve("djay Media Library");
        Files.createDirectories(elsewhere);
        Files.writeString(elsewhere.resolve("MediaLibrary.db"), "x");
        assertEquals(List.of(elsewhere.resolve("MediaLibrary.db")), Platform.look(List.of(home)).djayDatabases(), "found by the look");
        assertTrue(Platform.sourcesIn(elsewhere.getParent()).stream().anyMatch(source -> source.program().equals("djay") && source.present()),
                "a picked folder: djay's own");
        assertTrue(Platform.sourcesIn(elsewhere).stream().anyMatch(source -> source.program().equals("djay") && source.present()),
                "a picked folder: its library");
    }

    // ------------------------------------------------------------------------------------------------------------------ helpers

    private static DjayLibrary.Entry entry(int deck, Instant start, String artist, String title) {
        return new DjayLibrary.Entry(start, deck, artist, title, Duration.ofSeconds(200));
    }

    private static Map<String, Object> title(String artist, String title) {
        Map<String, Object> song = new LinkedHashMap<>();
        song.put("class", "ADCMediaItemTitleID");
        song.put("title", title);
        song.put("artist", artist);
        song.put("duration", 200.5);
        return song;
    }

    private static Map<String, Object> item(String id, String session, Instant start, int deck, String artist, String title) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("class", "ADCHistorySessionItem");
        item.put("uuid", id);
        item.put("sessionUUID", session);
        item.put("titleID", title(artist, title));
        item.put("deckNumber", deck);
        item.put("startTime", start);
        return item;
    }

    /** An entry archived as djay does it (every string written out, no references: both are read). */
    private static byte[] archive(Map<String, Object> object) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("TSAF".getBytes(StandardCharsets.US_ASCII));
        out.writeBytes(new byte[16]);
        write(out, object);
        return out.toByteArray();
    }

    private static void write(ByteArrayOutputStream out, Object value) {
        switch (value) {
            case String text -> {
                out.write(0x08);
                out.writeBytes(text.getBytes(StandardCharsets.UTF_8));
                out.write(0);
            }
            case Integer number when number == 1 -> out.write(0x2d);   // deck 1, as djay writes it
            case Integer number -> {
                out.write(0x0f);
                out.write(number);
            }
            case Double number -> {
                out.write(0x14);
                aligned(out, number);
            }
            case Instant at -> {
                out.write(0x30);
                aligned(out, (at.toEpochMilli() / 1000.0) - 978_307_200L);
            }
            case Map<?, ?> object -> {
                out.write(0x2b);
                write(out, object.get("class"));
                object.forEach((name, field) -> {
                    if (!name.equals("class")) {
                        write(out, field);
                        write(out, name);
                    }
                });
                out.write(0);
            }
            default -> throw new IllegalArgumentException(String.valueOf(value));
        }
    }

    private static void aligned(ByteArrayOutputStream out, double number) {
        while (out.size() % 8 != 0) {
            out.write(0);
        }
        out.writeBytes(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(number).array());
    }

    private static void table(Connection connection) throws Exception {
        try (Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE database2 (rowid INTEGER PRIMARY KEY, collection CHAR NOT NULL, key CHAR NOT NULL, data BLOB,"
                    + " metadata BLOB)");
        }
    }

    private static void insert(Connection connection, String collection, String key, byte[] data) throws Exception {
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO database2 (collection, key, data) VALUES (?, ?, ?)")) {
            insert.setString(1, collection);
            insert.setString(2, key);
            insert.setBytes(3, data);
            insert.executeUpdate();
        }
    }

    private static int indexOf(byte[] bytes, byte value) {
        for (int i = 20; i < bytes.length; i++) {
            if (bytes[i] == value) {
                return i;
            }
        }
        throw new AssertionError("no byte " + value);
    }

    private static final class MutableClock extends Clock {
        Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
