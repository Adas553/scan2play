package com.scan2play;

import com.scan2play.util.LibraryKey;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V101 on a database with libraries uploaded before it: a title's key loses a version named in Polish after a dash ("Za miłość -
 * remiks" is "zamilosc") as {@link LibraryKey} makes the new ones, checked against the Java itself; the song the library has without it
 * stays, of two with one new key the shorter name; a title that only has the word inside, a name that does not make its saved key and a
 * track without its name stay. A throw-away database of its own, migrated to V100, given libraries, and then to the end.
 */
@ExtendWith(PostgresIntegrationTest.OnlyUnderFailsafe.class)
class LibraryKeyPolishVersionsMigrationIT {

    private static final String HOST = env("PGHOST", "localhost");
    private static final String PORT = env("PGPORT", "5432");
    private static final String USER = env("PGUSER", "postgres");
    private static final String PASSWORD = env("PGPASSWORD", "1111");
    private static String database;

    @BeforeAll
    static void createDatabase() throws SQLException {
        database = "s2p_it_libpl_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                + "_" + ThreadLocalRandom.current().nextInt(1000, 10000);
        onServer("CREATE DATABASE " + database);
    }

    @AfterAll
    static void dropDatabase() throws SQLException {
        onServer("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
    }

    @Test
    void thePolishVersionsAreCutFromTheKeysOfBefore_andTheirDoublesGo() throws SQLException {
        String url = "jdbc:postgresql://" + HOST + ":" + PORT + "/" + database;
        Flyway.configure().dataSource(url, USER, PASSWORD).target("100").load().migrate();
        try (Connection connection = DriverManager.getConnection(url, USER, PASSWORD); Statement statement = connection.createStatement()) {
            for (String party : new String[]{"WED01", "WED02"}) {
                statement.execute("INSERT INTO party_settings (party_code, owner_id, active, global_vibe, request_limit, cooldown_minutes,"
                        + " duplicate_check_window) VALUES ('" + party + "', 'dj-" + party + "', true, 'ANY', 2, 3, 15)");
                statement.execute("INSERT INTO dj_library (party_code, track_count, format, uploaded_at) VALUES ('" + party
                        + "', 8, 'REKORDBOX', now())");
            }
            // the keys as V100 made them
            statement.execute("INSERT INTO dj_library_track (party_code, title_key, artists, title_name) VALUES"
                    // the song the library has already: the one with the version goes
                    + " ('WED01', 'zamilosc', 'weekend', 'Za miłość'),"
                    + " ('WED01', 'zamiloscremiks', 'weekend', 'Za miłość - remiks'),"
                    // two versions of one song: the shorter name stays, as an upload keeps it
                    + " ('WED01', 'arahjanazywo', 'kult', 'Arahja - Na Żywo'),"
                    + " ('WED01', 'arahjawersjaakustyczna', 'kult', 'Arahja – wersja akustyczna'),"
                    // a version in brackets before the dash, more words beside the version's
                    + " ('WED01', 'hitdjbocianremiks2024', 'kali', 'Hit (Radio Edit) - DJ Bocian REMIKS 2024'),"
                    // the word inside another, in the title itself, in brackets: no version after a dash
                    + " ('WED01', 'noczremiksowana', 'mata', 'Noc - Zremiksowana'),"
                    + " ('WED01', 'remiks', 'mata', 'Remiks'),"
                    + " ('WED01', 'noc', 'mata', 'Noc (remiks)'),"
                    // a name that does not make the key saved beside it, a track without its name (uploaded before V57)
                    + " ('WED01', 'otherkey', 'band', 'Song - remiks'),"
                    + " ('WED01', 'oldremiks', 'band', NULL),"
                    // the same song at another party, where nothing is in its way
                    + " ('WED02', 'zamiloscremiks', 'weekend', 'Za miłość - remiks')");
        }

        Flyway.configure().dataSource(url, USER, PASSWORD).load().migrate();

        try (Connection connection = DriverManager.getConnection(url, USER, PASSWORD); Statement statement = connection.createStatement()) {
            assertThat(keys(statement, "WED01")).containsExactly(
                    "arahja|kult|Arahja - Na Żywo",
                    "hit|kali|Hit (Radio Edit) - DJ Bocian REMIKS 2024",
                    "noc|mata|Noc (remiks)",
                    "noczremiksowana|mata|Noc - Zremiksowana",
                    "oldremiks|band|null",
                    "otherkey|band|Song - remiks",
                    "remiks|mata|Remiks",
                    "zamilosc|weekend|Za miłość");
            assertThat(keys(statement, "WED02")).containsExactly("zamilosc|weekend|Za miłość - remiks");
            // the migration cuts them as the Java does
            assertThat(LibraryKey.of("Weekend", "Za miłość - remiks").title()).isEqualTo("zamilosc");
            assertThat(LibraryKey.of("Kult", "Arahja - Na Żywo").title()).isEqualTo("arahja");
            assertThat(LibraryKey.of("Kult", "Arahja – wersja akustyczna").title()).isEqualTo("arahja");
            assertThat(LibraryKey.of("Kali", "Hit (Radio Edit) - DJ Bocian REMIKS 2024").title()).isEqualTo("hit");
            assertThat(LibraryKey.of("Mata", "Noc - Zremiksowana").title()).isEqualTo("noczremiksowana");
        }
    }

    private static List<String> keys(Statement statement, String party) throws SQLException {
        List<String> keys = new ArrayList<>();
        try (ResultSet rows = statement.executeQuery("SELECT title_key || '|' || artists || '|' || coalesce(title_name, 'null')"
                + " FROM dj_library_track WHERE party_code = '" + party + "' ORDER BY title_key, artists")) {
            while (rows.next()) {
                keys.add(rows.getString(1));
            }
        }
        return keys;
    }

    private static void onServer(String sql) throws SQLException {
        try (Connection connection = DriverManager.getConnection("jdbc:postgresql://" + HOST + ":" + PORT + "/postgres", USER, PASSWORD);
             Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
