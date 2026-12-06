package com.scan2play.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.scan2play.util.AfterCommit;
import com.scan2play.util.LibraryKey;
import com.scan2play.util.Texts;
import com.scan2play.util.Times;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * "Bingo muzyczne" (V88, Pro; docs/ideas.md item 22): the DJ starts a game with 12 … 60 artists they will play tonight; each guest
 * gets a card of {@value #CELLS} of them on the party page, and a field is ticked when that artist plays — the night's set the DJ's
 * program sends ({@code deck_play}, V83), a guest's request marked "Zagrane", or the DJ's own "✔" on the list ({@code party_bingo_mark}).
 * A full card wins a code of three characters the guest shows the DJ (and the TV shows); the DJ hands the prize over ("Wydane").
 * <p>
 * Nothing of the guest is kept but the token their session makes ({@link PollService#voterOf}), once they won the code, and the fields
 * they swapped. The card as drawn is not kept: it comes from the token and the game ({@link #cellsOf}), the same at every look; a
 * guest may swap a field for another artist of the list ({@link #swap}, V90) — then the nine places are kept, and the swapped field
 * counts only the songs from {@link #SWAP_GRACE} after the swap on. A card made later than
 * {@link #LATE_AFTER} after the start counts only the songs played from then on — a guest who drops the cookie late in the game gets a
 * fresh card, not a full one.
 * <p>
 * The fields are worked out for the whole game at once ({@link #plays}): the artists of the set since the start, of the requests played
 * since, and the DJ's marks — three bounded reads, kept {@link #PLAYS_FRESH} in memory per game, so a room of phones reads them once.
 */
@Service
@Slf4j
public class BingoService {

    public static final int CELLS = 9;
    public static final int MIN_ARTISTS = 12;
    public static final int MAX_ARTISTS = 60;
    /** An artist as the guests read it on their card, as the column {@code party_bingo.artists}. */
    public static final int ARTIST_MAX = 60;
    /** Games a party keeps: the DJ deletes the old ones to make more. */
    public static final int MAX_GAMES = 30;
    /** Cards of one game: a ball of a thousand guests, with room; a script dropping its cookie stops there. */
    public static final int MAX_CARDS = 5_000;
    /** A game is kept this many days after it started — the privacy policy says so — and then deleted with its cards. */
    public static final int KEPT_DAYS = 90;
    /** A game running longer than this counts as ended at that moment: a DJ who packs up without "Zakończ grę". */
    public static final Duration RUNS_FOR = Duration.ofHours(12);
    /** An ended game stays on the guests' cards and the TV this long: the room sees how it came out. */
    public static final Duration SHOWN_AFTER_END = Duration.ofMinutes(15);
    /** A card made within this of the start counts from the start (the room joins as the DJ announces it); later, from its making. */
    public static final Duration LATE_AFTER = Duration.ofMinutes(15);
    /** A win stays on the TV this long, unless the DJ handed it over before. */
    public static final Duration WIN_ON_TV = Duration.ofMinutes(15);
    /** The codes the TV shows at most. */
    public static final int TV_CODES = 6;
    /**
     * Swaps a card has ("⇄ Wymień", V90): a few, so the guest makes the card theirs — but cannot keep it following the queue of
     * requests (the next songs are on the guests' page) and win ahead of a guest who only looks.
     */
    public static final int MAX_SWAPS = 3;
    /**
     * A field swapped in counts the songs played this long after the swap: a song the room hears at the swap must not tick it. A
     * request's "Zagrane" and the DJ's "✔" carry the moment of the click, which comes during the song or after it, not its start.
     */
    public static final Duration SWAP_GRACE = Duration.ofMinutes(5);
    /** The plays read for one game: more than a night's set and its requests. */
    static final int PLAYS_MAX = 1_000;
    static final Duration PLAYS_FRESH = Duration.ofSeconds(10);
    static final Duration SHOWN_FRESH = Duration.ofSeconds(2);
    /** A code's characters: none two people mistake for each other (0 / O, 1 / I). */
    static final String CODE_CHARS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    /** A game's codes at most: far under the 32 768 there are, so a free one is found at once. */
    static final int MAX_WINS = 500;
    /** The artists of the DJ's library suggested for the list. */
    public static final int LIBRARY_SUGGESTED = 40;
    /**
     * "🎲 Wylosuj" puts this many of the library's suggested artists in the list, drawn at random (bingo.js): about two hours of a
     * game ({@link #songsToFullCard}), and from the artists with the most songs — the ones the DJ plays — so the game ends tonight.
     */
    public static final int DRAW_ARTISTS = 25;
    /** The 3 × 3 card's lines: rows, columns, diagonals. */
    static final int[][] LINES = {{0, 1, 2}, {3, 4, 5}, {6, 7, 8}, {0, 3, 6}, {1, 4, 7}, {2, 5, 8}, {0, 4, 8}, {2, 4, 6}};
    /** The moment a game ends by itself, in SQL: as {@link #endOf} in Java. */
    private static final String ENDS = "coalesce(ended_at, started_at + interval '" + RUNS_FOR.toHours() + " hours')";

    /** One game: its artists in the DJ's order, when it started and ended (null while running), how many cards were drawn. */
    public record Game(long id, String partyCode, List<String> artists, Instant startedAt, Instant endedAt, int cardCount) {

        public boolean running() {
            return endedAt == null;
        }
    }

    /**
     * Where one artist of the list stands: when it last played since the start (null: not yet), what said so, the song as the program
     * or the request wrote it (null for the DJ's "✔"), and whether the artist was only a guest in its title ("(feat. Daft Punk)") —
     * the DJ's list says so, or a DJ who played no Daft Punk of their own would not know why the field is ticked.
     */
    public record Play(Instant at, Source source, String song, boolean guest) {

        /** The DJ's own "✔": no song. */
        public Play(Instant at, Source source) {
            this(at, source, null, false);
        }
    }

    /** What ticked a field: the program's set, a request marked played, the DJ's "✔". */
    public enum Source { SET, REQUEST, DJ }

    /**
     * A guest's card as they see it: its nine fields, how many are ticked, the lines done, the code once it is full, and the swaps it
     * has left ({@link #MAX_SWAPS} at first).
     */
    public record Card(Game game, List<Field> fields, int ticked, int lines, String code, Instant wonAt, boolean given, int swapsLeft) {

        public boolean won() {
            return code != null;
        }

        /** Whether the card has that artist of the list (by its place): "⇄ Wymień" offers only the others. */
        public boolean holds(int cell) {
            return fields.stream().anyMatch(field -> field.cell() == cell);
        }
    }

    /**
     * One field of a card: its place in the game's list, the artist, whether it is ticked, and — for one the guest swapped in — when
     * it was swapped (null: as drawn).
     */
    public record Field(int cell, String artist, boolean ticked, Instant swappedAt) {

        /** A field swapped in counts the songs from then ({@link #SWAP_GRACE} after the swap); null for one as drawn. */
        public Instant countsFrom() {
            return swappedAt == null ? null : swappedAt.plus(SWAP_GRACE);
        }
    }

    /** One winning card, for the DJ and the TV: its code, when, whether the prize was handed over. */
    public record Win(String code, Instant wonAt, Instant givenAt) {
    }

    /** A game of an evening for its summary: when it started, its cards, its winners. */
    public record Played(Instant startedAt, int cards, int wins) {
    }

    private static final RowMapper<Game> GAME = (row, n) -> {
        Instant started = row.getTimestamp("started_at").toInstant();
        return new Game(row.getLong("id"), row.getString("party_code"), artists(row.getArray("artists")), started,
                endOf(started, instant(row.getTimestamp("ended_at")), Instant.now()), row.getInt("card_count"));
    };

    private static final String COLUMNS = "id, party_code, artists, started_at, ended_at, card_count";

    private final JdbcTemplate jdbc;
    /** A card is made under its game's row lock: in a transaction of its own (a call within this class passes no proxy). */
    private final TransactionTemplate transaction;
    private final SecureRandom random = new SecureRandom();
    /** A game's plays per artist ({@link #plays}). */
    private final Cache<Long, Map<Integer, Play>> playsByGame;
    /** The game a party's guests and TV see ({@link #shown}). */
    private final Cache<String, Optional<Game>> shownByParty;
    /** A guest's card row once read (its making and its code): the guests' every look would read it again. */
    private final Cache<String, CardRow> cards;
    /** The artists of a party's library (the DJ's page): a GROUP BY over the library, not at every page load. */
    private final Cache<String, List<String>> libraryArtists;

    /**
     * A card's row: when it was made, its code once won, and — once the guest swapped a field — its nine places ({@code cells}) and
     * since when each counts ({@code from}, null elements for the fields as drawn); both null for a card as drawn; how many swaps it had.
     */
    private record CardRow(Instant seenAt, String code, Instant wonAt, Instant givenAt, int[] cells, Instant[] from, int swaps) {

        CardRow(Instant seenAt, String code, Instant wonAt, Instant givenAt) {
            this(seenAt, code, wonAt, givenAt, null, null, 0);
        }
    }

    private static final String CARD_COLUMNS = "seen_at, code, won_at, given_at, cells, cells_from, swaps";

    private static final RowMapper<CardRow> CARD_ROW = (row, n) -> {
        Array cells = row.getArray("cells");
        Array from = row.getArray("cells_from");
        return new CardRow(row.getTimestamp("seen_at").toInstant(), row.getString("code"), instant(row.getTimestamp("won_at")),
                instant(row.getTimestamp("given_at")), cells == null ? null : places(cells), from == null ? null : moments(from),
                row.getInt("swaps"));
    };

    public BingoService(JdbcTemplate jdbc, TransactionTemplate transaction) {
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.playsByGame = Caffeine.newBuilder().expireAfterWrite(PLAYS_FRESH).maximumSize(10_000).build();
        this.shownByParty = Caffeine.newBuilder().expireAfterWrite(SHOWN_FRESH).maximumSize(10_000).build();
        this.cards = Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(10)).maximumSize(200_000).build();
        this.libraryArtists = Caffeine.newBuilder().expireAfterWrite(Duration.ofMinutes(10)).maximumSize(2_000).build();
    }

    // ---------------------------------------------------------------- the DJ's side

    /** The party's games, the newest first — every one it keeps. */
    public List<Game> gamesOf(String partyCode) {
        return jdbc.query("SELECT " + COLUMNS + " FROM party_bingo WHERE party_code = ? ORDER BY id DESC LIMIT ?", GAME, partyCode,
                MAX_GAMES);
    }

    /** The party's game of that id; another party's is none. */
    public Optional<Game> game(String partyCode, long id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM party_bingo WHERE party_code = ? AND id = ?", GAME, partyCode, id).stream()
                .findFirst();
    }

    /** The game running now, if any. */
    public Optional<Game> running(String partyCode) {
        return jdbc.query("SELECT " + COLUMNS + " FROM party_bingo WHERE party_code = ? AND ended_at IS NULL AND started_at > ?",
                GAME, partyCode, Timestamp.from(Instant.now().minus(RUNS_FOR))).stream().findFirst();
    }

    /** What became of "Zacznij grę". */
    public enum Started { STARTED, TOO_MANY, NO_PARTY }

    /**
     * "Zacznij grę": a new game of these artists ({@link #tidyArtists} kept); the one running before ends. Under the party row's lock:
     * two starts at once leave one running, and a party keeps at most {@value #MAX_GAMES}.
     */
    @Transactional
    public Started start(String partyCode, List<String> artists) {
        if (!lockParty(partyCode)) {
            return Started.NO_PARTY;
        }
        Integer count = jdbc.queryForObject("SELECT count(*) FROM party_bingo WHERE party_code = ?", Integer.class, partyCode);
        if (count != null && count >= MAX_GAMES) {
            return Started.TOO_MANY;
        }
        endRunning(partyCode);
        Long id = jdbc.queryForObject("INSERT INTO party_bingo (party_code, artists) VALUES (?, ?) RETURNING id", Long.class, partyCode,
                artists.toArray(String[]::new));
        log.info("Party [{}]: bingo {} started with {} artists", partyCode, id, artists.size());
        forgetShown(partyCode);
        return Started.STARTED;
    }

    private void endRunning(String partyCode) {
        jdbc.queryForList("UPDATE party_bingo SET ended_at = least(now(), " + ENDS + ") WHERE party_code = ? AND ended_at IS NULL"
                + " RETURNING id", Long.class, partyCode).forEach(this::forgetPlays);
    }

    /** The fields kept in memory were read while the game ran, up to a minute ahead: an ended game's count only up to its end. */
    private void forgetPlays(long id) {
        AfterCommit.run(() -> playsByGame.invalidate(id));
    }

    /** "Zakończ grę": no more fields ticked, no more winners; the cards stay a quarter of an hour. False for no such game. */
    public boolean end(String partyCode, long id) {
        boolean ended = jdbc.update("UPDATE party_bingo SET ended_at = least(now(), " + ENDS + ") WHERE party_code = ? AND id = ?"
                + " AND ended_at IS NULL", partyCode, id) == 1;
        forgetShown(partyCode);
        forgetPlays(id);
        return ended || game(partyCode, id).isPresent();
    }

    /** The game with its cards and marks, at once. */
    public boolean delete(String partyCode, long id) {
        boolean deleted = jdbc.update("DELETE FROM party_bingo WHERE party_code = ? AND id = ?", partyCode, id) == 1;
        playsByGame.invalidate(id);
        forgetShown(partyCode);
        return deleted;
    }

    /**
     * The DJ's "✔" on an artist of the running game's list ({@code on}), or taken back — for a DJ whose program does not send the set,
     * or a song it missed. False: no such game running, or no such artist.
     */
    public boolean mark(String partyCode, long id, int cell, boolean on) {
        Optional<Game> game = game(partyCode, id).filter(Game::running);
        if (game.isEmpty() || cell < 0 || cell >= game.get().artists().size()) {
            return false;
        }
        if (on) {
            jdbc.update("INSERT INTO party_bingo_mark (bingo_id, cell) VALUES (?, ?) ON CONFLICT DO NOTHING", id, cell);
        } else {
            jdbc.update("DELETE FROM party_bingo_mark WHERE bingo_id = ? AND cell = ?", id, cell);
        }
        AfterCommit.run(() -> playsByGame.invalidate(id));
        return true;
    }

    /** "✔ Wydane": the DJ handed the prize of that code over — the TV shows it no more. False for no such code of the party's game. */
    public boolean give(String partyCode, long id, String code) {
        String wanted = code == null ? "" : code.strip().toUpperCase(Locale.ROOT);
        boolean given = jdbc.update("UPDATE party_bingo_card c SET given_at = coalesce(given_at, now()) FROM party_bingo b"
                + " WHERE b.id = c.bingo_id AND b.party_code = ? AND c.bingo_id = ? AND c.code = ?", partyCode, id, wanted) == 1;
        if (given) {
            cards.asMap().keySet().removeIf(key -> key.startsWith(id + ":"));
            forgetShown(partyCode);
        }
        return given;
    }

    /** Each game of the party with a winner, by its id: how many won (the DJ's earlier games). One bounded read. */
    public Map<Long, Integer> winCounts(String partyCode) {
        Map<Long, Integer> counts = new LinkedHashMap<>();
        jdbc.query("SELECT c.bingo_id, count(*) FROM party_bingo_card c JOIN party_bingo b ON b.id = c.bingo_id"
                + " WHERE b.party_code = ? AND c.code IS NOT NULL GROUP BY c.bingo_id LIMIT " + MAX_GAMES,
                row -> {
                    counts.put(row.getLong(1), row.getInt(2));
                }, partyCode);
        return counts;
    }

    /** A game's winners, the first first. */
    public List<Win> wins(long id) {
        return jdbc.query("SELECT code, won_at, given_at FROM party_bingo_card WHERE bingo_id = ? AND code IS NOT NULL"
                        + " ORDER BY won_at LIMIT " + MAX_WINS,
                (row, n) -> new Win(row.getString(1), row.getTimestamp(2).toInstant(), instant(row.getTimestamp(3))), id);
    }

    /** The games that started in an evening ({@code from} … {@code to}), the first first: the evening summary's line. */
    public List<Played> playedBetween(String partyCode, Instant from, Instant to) {
        return jdbc.query("SELECT b.started_at, b.card_count, (SELECT count(*) FROM party_bingo_card c WHERE c.bingo_id = b.id"
                        + " AND c.code IS NOT NULL) FROM party_bingo b WHERE b.party_code = ? AND b.started_at >= ? AND b.started_at < ?"
                        + " ORDER BY b.started_at LIMIT " + MAX_GAMES,
                (row, n) -> new Played(row.getTimestamp(1).toInstant(), row.getInt(2), row.getInt(3)), partyCode, Timestamp.from(from),
                Timestamp.from(to));
    }

    /**
     * The DJ's library's artists with the most songs, for the list ({@value #LIBRARY_SUGGESTED} at most; none without a library). The
     * names as the file writes the first artist; kept ten minutes in memory. One read of the party's tracks (the primary key's
     * range), its rows joined by their keys.
     * <p>
     * A name without tags ("Elektryczne Gitary - Kiler") is kept the other way round too, as a swapped row ({@link
     * DjLibraryParser.Library#swappedSongs}): its "artist" is the title, so the swapped rows are not read. And a file named the other
     * way round ("Przyjaciel wie - Elektryczne Gitary") is a row whose artist is the title: it is told by its twin, the same two names
     * swapped, whose artist has more songs in the library than it — that row is not counted. Twins by their keys, not the names as
     * written: two files of one song may differ in capitals or in a version's words, and the keys are what the parser merged them by.
     */
    public List<String> libraryArtists(String partyCode) {
        return libraryArtists.get(partyCode, code -> {
            List<String> names = jdbc.queryForList("WITH t AS (SELECT title_key, artists, artist_name, swapped FROM dj_library_track"
                    + " WHERE party_code = ? AND artist_name IS NOT NULL),"
                    + " songs AS (SELECT artists, count(*) AS n FROM t WHERE NOT swapped GROUP BY artists),"
                    + " reversed AS (SELECT r.title_key, r.artists FROM t r"
                    + " JOIN t twin ON twin.title_key = r.artists AND twin.artists = r.title_key"
                    + " JOIN songs mine ON mine.artists = r.artists JOIN songs theirs ON theirs.artists = twin.artists"
                    + " WHERE NOT r.swapped AND theirs.n > mine.n)"
                    + " SELECT min(artist_name) FROM t WHERE NOT swapped AND artists <> '' AND position('+' in artists) = 0"
                    + " AND NOT EXISTS (SELECT 1 FROM reversed x WHERE x.title_key = t.title_key AND x.artists = t.artists)"
                    + " GROUP BY artists ORDER BY count(*) DESC, artists LIMIT ?", String.class, code, LIBRARY_SUGGESTED);
            return names.stream().map(name -> Texts.oneLine(name, ARTIST_MAX)).filter(name -> !name.isEmpty()).distinct().toList();
        });
    }

    // ---------------------------------------------------------------- the fields

    /**
     * Each artist of the game's list that played since it started — until it ended — with the moment of its last play and what said
     * so: the program's set (V83), a request marked played, the DJ's "✔". An artist is any of a song's ("Kygo &amp; Selena Gomez" ticks
     * both), compared as the queue compares them ({@link LibraryKey}). Kept {@link #PLAYS_FRESH} in memory; a mark of the DJ reads it
     * again at once.
     */
    public Map<Integer, Play> plays(Game game) {
        return playsByGame.get(game.id(), id -> readPlays(game));
    }

    private Map<Integer, Play> readPlays(Game game) {
        List<Set<String>> wanted = game.artists().stream().map(BingoService::artistKeys).toList();
        Map<Integer, Play> plays = new LinkedHashMap<>();
        Timestamp from = Timestamp.from(game.startedAt());
        Timestamp to = Timestamp.from(game.endedAt() == null ? Instant.now().plusSeconds(60) : game.endedAt());
        // a song's artists and its title's guests: "The Weeknd - I Feel It Coming (feat. Daft Punk)" ticks Daft Punk too, as
        // "The Weeknd feat. Daft Punk - I Feel It Coming" does — the same song, written the other way by another program or file
        jdbc.query("SELECT artist, title, artists_key, started_at FROM deck_play WHERE party_code = ? AND started_at >= ?"
                + " AND started_at <= ? ORDER BY started_at DESC LIMIT " + PLAYS_MAX, row -> {
            String title = row.getString(2);
            note(plays, wanted, artistsOfKey(row.getString(3)), LibraryKey.guestsIn(title), new Play(row.getTimestamp(4).toInstant(),
                    Source.SET, new DeckSetService.SetSong(null, row.getString(1), title, null).name(), false));
        }, game.partyCode(), from, to);
        jdbc.query("SELECT song_name, played_at FROM song_requests WHERE party_code = ? AND played_at >= ? AND played_at <= ?"
                + " ORDER BY played_at DESC LIMIT " + PLAYS_MAX, row -> {
            String song = row.getString(1);
            note(plays, wanted, artistsOfKey(LibraryKey.of(song).artists()), LibraryKey.guestsOf(song),
                    new Play(row.getTimestamp(2).toInstant(), Source.REQUEST, song, false));
        }, game.partyCode(), from, to);
        jdbc.query("SELECT cell, marked_at FROM party_bingo_mark WHERE bingo_id = ?", row -> {
            int cell = row.getInt(1);
            if (cell >= 0 && cell < wanted.size()) {
                later(plays, cell, new Play(row.getTimestamp(2).toInstant(), Source.DJ));
            }
        }, game.id());
        return Map.copyOf(plays);
    }

    /** The song ticks each field with one of its artists, or one of its title's guests — that play then marked {@code guest}. */
    private static void note(Map<Integer, Play> plays, List<Set<String>> wanted, Set<String> artists, Set<String> guests, Play play) {
        if (artists.isEmpty() && guests.isEmpty()) {
            return;
        }
        for (int cell = 0; cell < wanted.size(); cell++) {
            Set<String> field = wanted.get(cell);
            if (field.stream().anyMatch(artists::contains)) {
                later(plays, cell, play);
            } else if (field.stream().anyMatch(guests::contains)) {
                later(plays, cell, new Play(play.at(), play.source(), play.song(), true));
            }
        }
    }

    private static void later(Map<Integer, Play> plays, int cell, Play play) {
        plays.merge(cell, play, (one, other) -> one.at().isAfter(other.at()) ? one : other);
    }

    /** The artists the DJ typed for one field, as the queue's keys make them ("Kygo &amp; Selena Gomez": both). */
    static Set<String> artistKeys(String typed) {
        return artistsOfKey(LibraryKey.of(typed, "x").artists());
    }

    private static Set<String> artistsOfKey(String key) {
        return key == null || key.isEmpty() ? Set.of() : new HashSet<>(Arrays.asList(key.split("\\+")));
    }

    // ---------------------------------------------------------------- the guests' side

    /**
     * The game the guests' page and the TV show: the one running, else the one that ended in the last {@link #SHOWN_AFTER_END}. Looked
     * up at most every {@link #SHOWN_FRESH}.
     */
    public Optional<Game> shown(String partyCode) {
        return shownByParty.get(partyCode, code -> {
            Instant now = Instant.now();
            return jdbc.query("SELECT " + COLUMNS + " FROM party_bingo WHERE party_code = ? AND " + ENDS + " > ?"
                    + " ORDER BY id DESC LIMIT 1", GAME, code, Timestamp.from(now.minus(SHOWN_AFTER_END))).stream().findFirst();
        });
    }

    /**
     * The guest's card of the game: drawn the first time they look while it runs ({@code make}; at most {@value #MAX_CARDS} a game,
     * counted under the game's row lock), else only the one they have. A full card wins its code here — while the game runs, or up to
     * {@link #SHOWN_AFTER_END} after it ended, if it was full at the end.
     *
     * @param voter the guest's token ({@link PollService#voterOf})
     */
    public Optional<Card> card(Game game, String voter, boolean make) {
        if (voter == null || voter.isEmpty()) {
            return Optional.empty();
        }
        String key = game.id() + ":" + voter;
        // read through the memory's loader, not read-then-put: a swap's forgetting (swap) while the row is read waits for the read and
        // removes what it read — a row from before the swap is not kept ten minutes
        CardRow row = cards.get(key, ignored -> readCard(game.id(), voter)
                .or(() -> make && game.running() ? makeCard(game.id(), voter) : Optional.empty()).orElse(null));
        if (row == null) {
            return Optional.empty();
        }
        Card card = cardOf(game, cellsOf(game, voter, row), row, plays(game));
        // a card full at the end still wins while the game is shown: the guest sees the card only when they look, and a DJ who
        // ends the game right after the deciding song must not take the prize from whoever did not look in time. The fields of an
        // ended game count only up to its end (readPlays).
        if (!card.won() && card.ticked() == CELLS && shownNow(game)) {
            Optional<CardRow> won = win(game.id(), voter, row.swaps());
            if (won.isPresent()) {
                cards.put(key, won.get());
                forgetShown(game.partyCode());
                card = cardOf(game, cellsOf(game, voter, won.get()), won.get(), plays(game));
            }
        }
        return Optional.of(card);
    }

    private Optional<CardRow> readCard(long id, String voter) {
        return jdbc.query("SELECT " + CARD_COLUMNS + " FROM party_bingo_card WHERE bingo_id = ? AND voter = ?", CARD_ROW, id, voter)
                .stream().findFirst();
    }

    /** The card's nine places: as the guest swapped them, else as drawn from their token. */
    private static int[] cellsOf(Game game, String voter, CardRow row) {
        return row.cells() != null ? row.cells() : cellsOf(game, voter);
    }

    /** What became of "⇄ Wymień". */
    public enum Swapped { SWAPPED, NO_CARD, NOT_RUNNING, WON, NONE_LEFT, TICKED, INVALID }

    /**
     * "⇄ Wymień": the field at {@code position} (0 … {@value #CELLS} − 1, the card's order) gets the artist at {@code cell} of the
     * game's list — one the card has not —, and counts only the songs played {@link #SWAP_GRACE} after the swap (the song playing
     * now gives nothing). While the game runs and the card has not won, {@value #MAX_SWAPS} times a card (one field twice counts
     * twice); a field ticked now is not swapped — the guest's screen may be older than the card, and a swap would take a tick or
     * the full card's win. Under the card row's lock, so two swaps at once keep both and never pass the limit.
     */
    public Swapped swap(Game game, String voter, int position, int cell) {
        if (!game.running()) {
            return Swapped.NOT_RUNNING;
        }
        if (voter == null || voter.isEmpty() || position < 0 || position >= CELLS || cell < 0 || cell >= game.artists().size()) {
            return Swapped.INVALID;
        }
        Swapped swapped = transaction.execute(status -> swapLocked(game, voter, position, cell));
        cards.invalidate(game.id() + ":" + voter);
        return swapped;
    }

    private Swapped swapLocked(Game game, String voter, int position, int cell) {
        Optional<CardRow> locked = jdbc.query("SELECT " + CARD_COLUMNS + " FROM party_bingo_card WHERE bingo_id = ? AND voter = ?"
                + " FOR UPDATE", CARD_ROW, game.id(), voter).stream().findFirst();
        if (locked.isEmpty()) {
            return Swapped.NO_CARD;
        }
        CardRow row = locked.get();
        if (row.code() != null) {
            return Swapped.WON;
        }
        // the game as it is now, not as the page's memory had it a moment ago ("Zakończ grę" a second before); a plain read, no lock
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT ended_at IS NULL AND started_at > now() - interval '"
                + RUNS_FOR.toSeconds() + " seconds' FROM party_bingo WHERE id = ?", Boolean.class, game.id()))) {
            return Swapped.NOT_RUNNING;
        }
        if (row.swaps() >= MAX_SWAPS) {
            return Swapped.NONE_LEFT;
        }
        int[] cells = cellsOf(game, voter, row).clone();
        if (Arrays.stream(cells).anyMatch(one -> one == cell)) {
            return Swapped.INVALID;
        }
        // read now, not the plays kept PLAYS_FRESH: a song of the last seconds may have ticked it (a swap is rare, three a card); kept
        // for the card the answer shows — the field refused shows its ✅, a card full meanwhile wins its code
        Map<Integer, Play> plays = readPlays(game);
        playsByGame.put(game.id(), plays);
        if (cardOf(game, cells, row, plays).fields().get(position).ticked()) {
            return Swapped.TICKED;
        }
        cells[position] = cell;
        // one statement: a second UPDATE of a row this transaction changed would check the foreign key again and take a share lock
        // of the game's row — and the DJ's "Usuń grę", which holds that row and waits for this card, would deadlock with it
        jdbc.update("UPDATE party_bingo_card SET cells = ?::smallint[], cells_from = (SELECT array_agg(CASE WHEN i = ? THEN now() ELSE f END"
                + " ORDER BY i) FROM unnest(coalesce(cells_from, array_fill(NULL::timestamptz, ARRAY[" + CELLS + "])))"
                + " WITH ORDINALITY AS u(f, i)), swaps = swaps + 1 WHERE bingo_id = ? AND voter = ?",
                Arrays.stream(cells).boxed().toArray(Integer[]::new), position + 1, game.id(), voter);
        return Swapped.SWAPPED;
    }

    /** Whether the guest has a card of the game already (the address's limit is spent only on a new one); a card read is kept. */
    public boolean hasCard(Game game, String voter) {
        if (voter == null) {
            return false;
        }
        return cards.get(game.id() + ":" + voter, ignored -> readCard(game.id(), voter).orElse(null)) != null;
    }

    /**
     * Whether the guests' page and the TV show the game now ({@link #shown}): it runs, or it ended less than {@link #SHOWN_AFTER_END}
     * ago. The DJ's page shows its winners as long.
     */
    public static boolean shownNow(Game game) {
        return game.running() || game.endedAt().isAfter(Instant.now().minus(SHOWN_AFTER_END));
    }

    private Optional<CardRow> makeCard(long id, String voter) {
        return transaction.execute(status -> makeCardLocked(id, voter));
    }

    private Optional<CardRow> makeCardLocked(long id, String voter) {
        List<Integer> locked = jdbc.queryForList("SELECT card_count FROM party_bingo WHERE id = ? AND ended_at IS NULL FOR UPDATE",
                Integer.class, id);
        if (locked.isEmpty() || locked.get(0) >= MAX_CARDS) {
            return Optional.empty();
        }
        if (jdbc.update("INSERT INTO party_bingo_card (bingo_id, voter) VALUES (?, ?) ON CONFLICT DO NOTHING", id, voter) == 1) {
            jdbc.update("UPDATE party_bingo SET card_count = card_count + 1 WHERE id = ?", id);
        }
        return readCard(id, voter);
    }

    /**
     * The full card's code: one of the game's free ones, written only while the card has none — two looks at once give one code. Two
     * cards drawing the same code at once: the unique index refuses the second, which draws again.
     */
    private Optional<CardRow> win(long id, String voter, int swaps) {
        for (int attempt = 0; attempt < 5; attempt++) {
            Set<String> taken = new HashSet<>(jdbc.queryForList("SELECT code FROM party_bingo_card WHERE bingo_id = ? AND code IS NOT NULL",
                    String.class, id));
            if (taken.size() >= MAX_WINS) {
                return Optional.empty();
            }
            String code = freeCode(taken);
            try {
                // only for the card as it was found full: a swap since (the count only grows) changed its fields or their moments —
                // the fields alone would not tell a field swapped away and back
                jdbc.update("UPDATE party_bingo_card SET code = ?, won_at = now() WHERE bingo_id = ? AND voter = ? AND code IS NULL"
                        + " AND swaps = ?", code, id, voter, swaps);
                return readCard(id, voter);
            } catch (DuplicateKeyException e) {
                // another card took this code a moment ago: draw again
            }
        }
        return Optional.empty();
    }

    String freeCode(Set<String> taken) {
        while (true) {
            char[] code = new char[3];
            for (int i = 0; i < code.length; i++) {
                code[i] = CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length()));
            }
            String one = new String(code);
            if (!taken.contains(one)) {
                return one;
            }
        }
    }

    /**
     * The card's fields and what is ticked: an artist played since the card counts — the start, or its making when that came more than
     * {@link #LATE_AFTER} after the start —, and a field the guest swapped in from {@link #SWAP_GRACE} after the swap.
     */
    static Card cardOf(Game game, int[] cells, CardRow row, Map<Integer, Play> plays) {
        Instant card = row.seenAt().isAfter(game.startedAt().plus(LATE_AFTER)) ? row.seenAt() : game.startedAt();
        List<Field> fields = new ArrayList<>(cells.length);
        boolean[] ticked = new boolean[cells.length];
        int count = 0;
        for (int i = 0; i < cells.length; i++) {
            Instant swapped = row.from() == null ? null : row.from()[i];
            Instant from = swapped != null && swapped.plus(SWAP_GRACE).isAfter(card) ? swapped.plus(SWAP_GRACE) : card;
            Play play = plays.get(cells[i]);
            // nor after the game's end: plays read while it still ran stay in memory a few seconds past "Zakończ grę"
            ticked[i] = play != null && !play.at().isBefore(from) && (game.endedAt() == null || !play.at().isAfter(game.endedAt()));
            count += ticked[i] ? 1 : 0;
            fields.add(new Field(cells[i], game.artists().get(cells[i]), ticked[i], swapped));
        }
        int lines = 0;
        for (int[] line : LINES) {
            if (ticked[line[0]] && ticked[line[1]] && ticked[line[2]]) {
                lines++;
            }
        }
        return new Card(game, fields, count, lines, row.code(), row.wonAt(), row.givenAt() != null, Math.max(0, MAX_SWAPS - row.swaps()));
    }

    /** For tests: a card of a row made at {@code seenAt}, not yet won. */
    static Card cardOf(Game game, int[] cells, Instant seenAt, Map<Integer, Play> plays) {
        return cardOf(game, cells, new CardRow(seenAt, null, null, null), plays);
    }

    /** For tests: a card whose fields were swapped in at {@code swappedAt} (null elements: as the card counts). */
    static Card cardOf(Game game, int[] cells, Instant seenAt, Instant[] swappedAt, Map<Integer, Play> plays) {
        return cardOf(game, cells, new CardRow(seenAt, null, null, null, cells, swappedAt, 1), plays);
    }

    /**
     * The card's {@value #CELLS} fields: places of the game's list drawn from the guest's token and the game — the same at every look,
     * another for another guest or another game, never one artist twice.
     */
    static int[] cellsOf(Game game, String voter) {
        long seed;
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest((game.id() + ":" + voter).getBytes(StandardCharsets.UTF_8));
            seed = ByteBuffer.wrap(hash).getLong();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is part of every Java", e);
        }
        SplittableRandom draw = new SplittableRandom(seed);
        int size = game.artists().size();
        int[] places = new int[size];
        for (int i = 0; i < size; i++) {
            places[i] = i;
        }
        for (int i = 0; i < CELLS; i++) {   // a partial Fisher-Yates: the first nine of a shuffle
            int j = i + draw.nextInt(size - i);
            int swap = places[i];
            places[i] = places[j];
            places[j] = swap;
        }
        return Arrays.copyOf(places, CELLS);
    }

    /** The TV's codes: the winners of the game not handed their prize, in the last {@link #WIN_ON_TV}, the first first. */
    public List<String> codesOnTv(Game game) {
        Instant since = Instant.now().minus(WIN_ON_TV);
        return wins(game.id()).stream().filter(win -> win.givenAt() == null && win.wonAt().isAfter(since)).map(Win::code)
                .limit(TV_CODES).toList();
    }

    // ---------------------------------------------------------------- upkeep

    /** Deletes the games started more than {@value #KEPT_DAYS} days ago, their cards with them. Daily at 04:56 Polish time. */
    @Scheduled(cron = "0 56 4 * * *", zone = Times.SCHEDULE_ZONE)
    public void purge() {
        int deleted = purgeBefore(Instant.now().minus(Duration.ofDays(KEPT_DAYS)));
        log.info("Bingo purge: {} game(s) deleted with their cards", deleted);
    }

    int purgeBefore(Instant startedBefore) {
        return jdbc.update("DELETE FROM party_bingo WHERE started_at < ?", Timestamp.from(startedBefore));
    }

    private boolean lockParty(String partyCode) {
        return !jdbc.queryForList("SELECT party_code FROM party_settings WHERE party_code = ? FOR UPDATE", String.class, partyCode)
                .isEmpty();
    }

    // ---------------------------------------------------------------- the list as kept

    /**
     * The DJ's list as kept: one artist a line (or split at ";"), each on one line, at most {@value #ARTIST_MAX}, the empty ones and
     * repeats (by the queue's artist keys) left out, at most {@value #MAX_ARTISTS}; null when fewer than {@value #MIN_ARTISTS} are
     * left or an artist has no letters to match by.
     */
    public static List<String> tidyArtists(String typed) {
        List<String> artists = distinctArtists(typed);
        return artists.size() < MIN_ARTISTS ? null : artists;
    }

    /** The list as {@link #tidyArtists} keeps it, however few: what the DJ's refused list counted. */
    public static List<String> distinctArtists(String typed) {
        if (typed == null) {
            return List.of();
        }
        List<String> artists = new ArrayList<>();
        Set<Set<String>> seen = new HashSet<>();
        for (String one : typed.split("[\\r\\n;]+")) {
            String artist = Texts.oneLine(one.replaceAll("\\p{Cc}+", " "), ARTIST_MAX);
            if (artist.isEmpty() || artists.size() >= MAX_ARTISTS) {
                continue;
            }
            Set<String> keys = artistKeys(artist);
            if (keys.isEmpty()) {
                continue;
            }
            if (seen.add(keys)) {
                artists.add(artist);
            }
        }
        return List.copyOf(artists);
    }

    /**
     * About how many songs of the list play until the room's first full card — the median of a simulation of a hundred cards (20
     * artists ≈ 15, 30 ≈ 21, 40 ≈ 27): the DJ's page says it beside the list.
     */
    public static int songsToFullCard(int artists) {
        return Math.max(CELLS, Math.round(artists * 0.71f));
    }

    private static List<String> artists(Array array) throws SQLException {
        return array == null ? List.of() : List.of((String[]) array.getArray());
    }

    static Instant endOf(Instant startedAt, Instant endedAt, Instant now) {
        if (endedAt != null) {
            return endedAt;
        }
        Instant ends = startedAt.plus(RUNS_FOR);
        return ends.isAfter(now) ? null : ends;
    }

    private void forgetShown(String partyCode) {
        AfterCommit.run(() -> shownByParty.invalidate(partyCode));
    }

    /** Everything kept in memory forgotten: for tests that change the rows by SQL. */
    void forgetCaches() {
        playsByGame.invalidateAll();
        shownByParty.invalidateAll();
        cards.invalidateAll();
        libraryArtists.invalidateAll();
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static int[] places(Array array) throws SQLException {
        Object[] values = (Object[]) array.getArray();
        return Arrays.stream(values).mapToInt(value -> ((Number) value).intValue()).toArray();
    }

    private static Instant[] moments(Array array) throws SQLException {
        Object[] values = (Object[]) array.getArray();
        return Arrays.stream(values).map(value -> value == null ? null : ((Timestamp) value).toInstant()).toArray(Instant[]::new);
    }
}
