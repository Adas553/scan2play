package com.scan2play;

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
 * V97 on a database with events already: a song the DJ had put on the party's "koniecznie zagrać" is picked ★ in the event to come it was
 * written to — not in a past one, not in another party's, not a wish to check — and the party's list stays. A throw-away database of its
 * own, migrated to V96, given an event the old way, and then to the end.
 */
@ExtendWith(PostgresIntegrationTest.OnlyUnderFailsafe.class)
class WishStarredMigrationIT {

    private static final String HOST = env("PGHOST", "localhost");
    private static final String PORT = env("PGPORT", "5432");
    private static final String USER = env("PGUSER", "postgres");
    private static final String PASSWORD = env("PGPASSWORD", "1111");
    private static String database;

    @BeforeAll
    static void createDatabase() throws SQLException {
        database = "s2p_it_starred_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))
                + "_" + ThreadLocalRandom.current().nextInt(1000, 10000);
        onServer("CREATE DATABASE " + database);
    }

    @AfterAll
    static void dropDatabase() throws SQLException {
        onServer("DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
    }

    @Test
    void theSongsPickedBefore_arePickedInTheirEvent() throws SQLException {
        String url = "jdbc:postgresql://" + HOST + ":" + PORT + "/" + database;
        Flyway.configure().dataSource(url, USER, PASSWORD).target("96").load().migrate();
        try (Connection connection = DriverManager.getConnection(url, USER, PASSWORD); Statement statement = connection.createStatement()) {
            for (String party : List.of("ST001:Wilki - Baśka\nAkcent\nCoś od zenka", "ST002:")) {
                String[] parts = party.split(":", 2);
                statement.execute("INSERT INTO party_settings (active, cooldown_minutes, duplicate_check_window, owner_id, party_code, request_limit,"
                        + " global_vibe, host_wanted) VALUES (true, 3, 5, 'o-" + parts[0] + "', '" + parts[0] + "', 2, 'ANY', "
                        + (parts[1].isEmpty() ? "NULL" : "'" + parts[1] + "'") + ")");
            }
            event(statement, 1, "ST001", 30);
            event(statement, 2, "ST001", -5);
            event(statement, 3, "ST002", 30);
            for (int event = 1; event <= 3; event++) {
                statement.execute("INSERT INTO guest_wish (event_id, wish_key, song_name) VALUES (" + event + ", 'baska|wilki', 'Wilki - Baśka'), ("
                        + event + ", 'gwiazda|akcent', 'Akcent - Gwiazda'), (" + event + ", '?cos od zenka', 'Coś od zenka')");
            }
        }

        Flyway.configure().dataSource(url, USER, PASSWORD).load().migrate();

        try (Connection connection = DriverManager.getConnection(url, USER, PASSWORD); Statement statement = connection.createStatement()) {
            List<String> starred = new ArrayList<>();
            try (ResultSet rows = statement.executeQuery("SELECT event_id, song_name FROM guest_wish WHERE starred ORDER BY 1, 2")) {
                while (rows.next()) {
                    starred.add(rows.getLong(1) + " " + rows.getString(2));
                }
            }
            assertThat(starred).containsExactly("1 Wilki - Baśka");
            try (ResultSet list = statement.executeQuery("SELECT host_wanted FROM party_settings WHERE party_code = 'ST001'")) {
                assertThat(list.next()).isTrue();
                assertThat(list.getString(1)).as("the party's list stays").isEqualTo("Wilki - Baśka\nAkcent\nCoś od zenka");
            }
        }
    }

    private static void event(Statement statement, int id, String party, int days) throws SQLException {
        statement.execute("INSERT INTO wish_event (id, party_code, token, name, event_date) OVERRIDING SYSTEM VALUE VALUES (" + id + ", '" + party
                + "', 'token-" + id + "', 'Wesele', CURRENT_DATE + " + days + ")");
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
