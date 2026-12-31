package com.scan2play.service;

import com.scan2play.model.GuestTheme;
import com.scan2play.model.LibraryMark;
import com.scan2play.model.WishVisibility;
import com.scan2play.util.CodeGenerator;
import com.scan2play.util.LibraryKey;
import com.scan2play.util.SongNames;
import com.scan2play.util.Times;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * "Życzenia przed imprezą" (V68, Pro): before an event the guests open its link ({@code /w/{token}}) and write the songs they want;
 * the DJ sees them counted and moves the ones to play to "⭐ Koniecznie zagrać". A party has one code for every event, so the wishes
 * belong to an {@link Event} of their own — a DJ collects for two weddings on two Saturdays at once. Kept: the song, how many wrote it
 * and how many gave it a 👍 (V94: an event's guests may see each other's songs, {@link GuestWishService}), and which songs each guest
 * chose, the guest being a random number (V95, {@link WishChoices}).
 * <p>
 * Plain SQL: the lists are read whole and bounded, and nothing an entity would add. Whoever changes the songs takes the event's row
 * first, then a song's, then the guests' choices: the other way round two of them wait for each other.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class WishService {

    /** Events open at once on one party (not closed, their date today or later): a busy month of weekends, with room. */
    public static final int MAX_OPEN_EVENTS = 5;
    /** Wishes of one event: a ball of 300 guests writing five each, with room; a link that leaked to the internet stops there. */
    public static final int MAX_WISHES = 2_000;
    /**
     * The songs one guest writes to an event unless its DJ picks another number: enough for their favourites, few enough that the
     * count means something.
     */
    public static final int PER_GUEST = 5;
    /**
     * The most songs one guest may be let write, as the CHECK of {@code wish_event.per_guest}: past it a few guests writing whole
     * playlists would outweigh everyone else's favourites — and fill the event ({@value #MAX_WISHES}).
     */
    public static final int MAX_PER_GUEST = 10;
    /** The event's name as the guests read it ("Wesele Ani i Kuby"), as the column {@code wish_event.name}. */
    public static final int NAME_MAX = 80;
    /** A song as a guest typed it, as the column {@code guest_wish.song_name}: the party page's field is 150 too. */
    public static final int SONG_MAX = 150;
    /** How far ahead an event may be: a wedding is booked a year or more ahead, invitations go two or three months before. */
    public static final int MAX_DAYS_AHEAD = 2 * 366;
    /** The wishes are kept this many days after the event's date — the privacy policy says so — and then deleted with it. */
    public static final int KEPT_DAYS_AFTER = 7;
    /** The songs the DJ's page lists of one event, the most wished first: the rest are in its CSV. */
    public static final int LIST_MAX = 500;
    /**
     * Events a party keeps at once — open, closed or past (a week after their date): every one of them is on the DJ's page, where it
     * can be closed or deleted, and a party's rows stay bounded however often events are closed and made again.
     */
    public static final int MAX_EVENTS = 20;
    /** The most events of one evening the panel shows the wishes of. */
    static final int MAX_TONIGHT = 5;

    /**
     * One event: its guests' link's secret, its name and date, whether the DJ closed it, how many wishes it took, the look of its
     * guests' page — its own, not the party's ("Motyw dla gości" changed during a party leaves an invitation to a wedding as it was) —,
     * how many songs one guest may write, and whether the guests see each other's songs and vote.
     */
    public record Event(long id, String partyCode, String token, String name, LocalDate date, boolean closed, int wishCount,
                        Instant createdAt, GuestTheme theme, int perGuest, boolean guestsVote) {

        /** Whether the guests may write now: not closed by the DJ, and its day has not passed (Polish time). */
        public boolean open(LocalDate today) {
            return !closed && !date.isBefore(today);
        }

        /** The latest day it may be moved to: the purge deletes it {@value #MAX_DAYS_AHEAD} days after it was made, whatever its date. */
        public LocalDate latestDate() {
            return createdAt.atZone(Times.DISPLAY_ZONE).toLocalDate().plusDays(MAX_DAYS_AHEAD);
        }

        /** Whether it took as many wishes as one event may. */
        public boolean full() {
            return wishCount >= MAX_WISHES;
        }
    }

    /**
     * One song of an event: as the first guest wrote it, how many wrote it — also when the guests' list had it already
     * ({@link #wroteListed}) —, how many others gave it a 👍, and whether it was written as "Artist - Title": one without the dash may be
     * a line of the lyrics or a title alone, so the DJ's page lists it apart, to check. {@code starred}: the DJ picked it ★ for the
     * event's evening ({@link #setStarred}).
     */
    public record Wish(String songName, int wrote, int votes, boolean named, boolean starred) {

        public Wish(String songName, int wrote, int votes, boolean named) {
            this(songName, wrote, votes, named, false);
        }

        /** How many guests want the song: what the lists go by, and its votes in the queue. */
        public int wishes() {
            return wrote + votes;
        }

        /** The song's key in the DJ's library: what "✓ Masz" / "✗ Nie masz" is looked up by. */
        public LibraryKey libraryKey() {
            return LibraryKey.of(songName);
        }
    }

    /** One song of the guests' list: its id for a 👍, and how many want it, the ones who wrote it among them. */
    public record Shown(long id, String songName, int votes) {
    }

    /**
     * What one guest chose at an event: the songs they wrote and the ones they gave a 👍, by id, under their names now, hidden ones too;
     * {@code written} counts also what is off the list since (the DJ removed it): its place among the guest's songs is used.
     */
    public record Choices(int written, Map<Long, String> wrote, Map<Long, String> voted) {

        static final Choices NONE = new Choices(0, Map.of(), Map.of());
    }

    /** A wish the AI is still to be asked about; the party's code for its checks of the day. */
    public record Waiting(long eventId, String partyCode, String songName) {
    }

    /** What became of "Wznów zbieranie". */
    public enum Reopened { REOPENED, NOT_FOUND, TOO_MANY }

    /** What became of a new name and day of an event. */
    public enum Changed { CHANGED, NOT_FOUND, WRONG_DAY, TOO_MANY }

    /** What became of "Popraw" of a wish to check. */
    public enum Corrected { CORRECTED, NOT_NAMED, GONE }

    /** What became of a guest's wish; {@code REPEATED}: they wrote the song before, {@code ENOUGH}: they wrote as many as the event lets. */
    public enum Added { ADDED, CLOSED, FULL, EMPTY, REPEATED, ENOUGH }

    /** What became of a 👍 given or taken back; {@code OWN}: the guest wrote the song, {@code GONE}: it takes no votes (any more). */
    public enum Vote { COUNTED, OWN, GONE }

    /** A wish's key apart from the songs named "Artist - Title": its words only. */
    static final String UNNAMED = "?";

    private static final RowMapper<Event> EVENT = (row, n) -> new Event(row.getLong("id"), row.getString("party_code"),
            row.getString("token"), row.getString("name"), row.getDate("event_date").toLocalDate(), row.getBoolean("closed"),
            row.getInt("wish_count"), row.getTimestamp("created_at").toInstant(), GuestTheme.of(row.getString("guest_theme")),
            row.getInt("per_guest"), row.getBoolean("guests_vote"));

    private static final RowMapper<Shown> SHOWN = (row, n) -> new Shown(row.getLong(1), row.getString(2), row.getInt(3));

    private static final String EVENT_COLUMNS =
            "id, party_code, token, name, event_date, closed, wish_count, created_at, guest_theme, per_guest, guests_vote";

    /**
     * The event's songs as the DJ reads them, a 👍 given by writing the song ({@link #wroteListed}) counted with the ones who wrote it.
     * Takes the event's id twice; the song's own columns are {@code w}'s. {@code NOT wrote}: the version before {@code typed} turns a 👍
     * into a wish without clearing it, and a wish is counted among them already.
     */
    private static final String SONGS_AS_THE_DJ_READS = "SELECT w.song_name, w.wishes + coalesce(t.typed, 0), w.votes - coalesce(t.typed, 0),"
            + " w.wish_key, w.starred FROM guest_wish w LEFT JOIN (SELECT wish_id, count(*) AS typed FROM guest_wish_choice WHERE event_id = ? AND typed"
            + " AND NOT wrote GROUP BY wish_id) t ON t.wish_id = w.id WHERE w.event_id = ?";

    private static final RowMapper<Wish> WISH = (row, n) ->
            new Wish(row.getString(1), row.getInt(2), row.getInt(3), !row.getString(4).startsWith(UNNAMED), row.getBoolean(5));

    /**
     * How many times the AI is asked in vain about a wish before it stays with the DJ, and the wait after the first time, twice as long
     * after each next one: together some 43 hours, so a wish outlives an AI out of reach for a whole day.
     */
    static final int MAX_AI_TRIES = 10;
    private static final int AI_WAIT_MINUTES = 5;

    private final JdbcTemplate jdbc;
    private final WishChoices choices;

    /**
     * Two rows of one song made one: what the DJ hid stays hidden, else the one more people may see decides.
     *
     * @param other the row {@code guest_wish}'s is joined with, as the statement calls it
     */
    private static String joinedVisibility(String other) {
        String both = " IN (guest_wish.visibility, " + other + ".visibility)";
        return "CASE WHEN 'HIDDEN'" + both + " THEN 'HIDDEN' WHEN 'SHOWN'" + both + " THEN 'SHOWN' WHEN 'WAITING'" + both
                + " THEN 'WAITING' ELSE 'DJ_ONLY' END";
    }

    /** Today in Poland: an event's day ends at midnight there, whatever the server's clock. */
    public static LocalDate today() {
        return LocalDate.now(Times.DISPLAY_ZONE);
    }

    /**
     * How many days there are to that day (Polish time): 0 is today, less than 0 a past one. The event of the night still going on is
     * today's until 6:00, as in the panel ({@link #tonight}) — its guests stop writing at midnight all the same ({@link Event#open}).
     */
    public static long daysTo(LocalDate date) {
        return daysTo(date, Instant.now());
    }

    static long daysTo(LocalDate date, Instant now) {
        return date.equals(EveningSummaryService.eveningOf(now)) ? 0
                : ChronoUnit.DAYS.between(now.atZone(Times.DISPLAY_ZONE).toLocalDate(), date);
    }

    /**
     * The party's events for its DJ's page: the ones whose evening has not passed (6:00 the day after) first, the nearest first, then
     * the past ones still kept (a week after their date), the latest first.
     */
    public List<Event> eventsOf(String partyCode) {
        Date evening = Date.valueOf(EveningSummaryService.eveningOf(Instant.now()));
        return jdbc.query("SELECT " + EVENT_COLUMNS + " FROM wish_event WHERE party_code = ?"
                + " ORDER BY (event_date < ?), CASE WHEN event_date < ? THEN NULL ELSE event_date END, event_date DESC, id LIMIT ?",
                EVENT, partyCode, evening, evening, MAX_EVENTS);
    }

    /** The party's event of that id; another party's is none. */
    public Optional<Event> event(String partyCode, long id) {
        return jdbc.query("SELECT " + EVENT_COLUMNS + " FROM wish_event WHERE party_code = ? AND id = ?", EVENT, partyCode, id)
                .stream().findFirst();
    }

    /** An event of tonight whose guests' songs the panel offers for the queue (V92, {@link WishPickList}). */
    public record Tonight(long eventId, String name) {
    }

    /**
     * The party's events of this evening (6:00 to 6:00, as the summary counts it) that have songs named "Artist - Title" — closed or
     * not: the collecting usually ends before the party. The first made first, at most {@value #MAX_TONIGHT}.
     */
    public List<Tonight> tonight(String partyCode, Instant now) {
        return jdbc.query("SELECT e.id, e.name FROM wish_event e WHERE e.party_code = ? AND e.event_date = ? AND EXISTS (SELECT 1 FROM guest_wish w"
                        + " WHERE w.event_id = e.id AND left(w.wish_key, 1) <> ?) ORDER BY e.id LIMIT ?",
                (row, n) -> new Tonight(row.getLong(1), row.getString(2)), partyCode,
                Date.valueOf(EveningSummaryService.eveningOf(now)), UNNAMED, MAX_TONIGHT);
    }

    /** The event whose guests' link this is. */
    public Optional<Event> byToken(String token) {
        if (token == null || token.isEmpty() || token.length() > 32) {
            return Optional.empty();
        }
        return jdbc.query("SELECT " + EVENT_COLUMNS + " FROM wish_event WHERE token = ?", EVENT, token).stream().findFirst();
    }

    /** How many of the party's events are open now (their day not passed, not closed). */
    public int openEvents(String partyCode) {
        Integer open = jdbc.queryForObject("SELECT count(*) FROM wish_event WHERE party_code = ? AND NOT closed AND event_date >= ?",
                Integer.class, partyCode, Date.valueOf(today()));
        return open == null ? 0 : open;
    }

    /**
     * A new event with its guests' link — none when the party has {@value #MAX_OPEN_EVENTS} open already, or keeps {@value #MAX_EVENTS}
     * events. Counted under the party row's lock: two "Utwórz" at once make one too many no more.
     *
     * @param name a name {@link #tidyName} kept
     * @param date today or later, within {@value #MAX_DAYS_AHEAD} days
     * @param theme the look of its guests' page
     * @param perGuest how many songs one guest may write, kept as {@link #allowedPerGuest} says
     * @param guestsVote whether the guests see each other's songs and vote, until {@link #setGuestsVote} changes it
     */
    @Transactional
    public Optional<Event> create(String partyCode, String name, LocalDate date, GuestTheme theme, int perGuest, boolean guestsVote) {
        lockParty(partyCode);
        if (openEvents(partyCode) >= MAX_OPEN_EVENTS || events(partyCode) >= MAX_EVENTS) {
            return Optional.empty();
        }
        Long id = jdbc.queryForObject("INSERT INTO wish_event (party_code, token, name, event_date, guest_theme, per_guest, guests_vote)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id", Long.class, partyCode, CodeGenerator.generateSecret(), name, Date.valueOf(date),
                theme.name(), allowedPerGuest(perGuest), guestsVote);
        log.info("Party [{}]: wishes event {} made for {}", partyCode, id, date);
        return event(partyCode, id);
    }

    /** "Zakończ zbieranie": the guests' link says the collecting has ended. */
    public boolean close(String partyCode, long id) {
        return jdbc.update("UPDATE wish_event SET closed = true WHERE party_code = ? AND id = ?", partyCode, id) == 1;
    }

    /**
     * "Wznów zbieranie": the guests' link takes wishes again — unless that makes more than {@value #MAX_OPEN_EVENTS} open, counted
     * under the party row's lock as {@link #create} counts them (else closing and reopening would pass the limit). An event whose day
     * has passed is reopened without counting: it takes nothing anyway.
     */
    @Transactional
    public Reopened reopen(String partyCode, long id) {
        lockParty(partyCode);
        Optional<Event> event = event(partyCode, id);
        if (event.isEmpty()) {
            return Reopened.NOT_FOUND;
        }
        if (event.get().closed() && !event.get().date().isBefore(today()) && openEvents(partyCode) >= MAX_OPEN_EVENTS) {
            return Reopened.TOO_MANY;
        }
        jdbc.update("UPDATE wish_event SET closed = false WHERE party_code = ? AND id = ?", partyCode, id);
        return Reopened.REOPENED;
    }

    /**
     * A new name and day for the event, its links as they were: a party moved, a name misspelled. A day of today or later, up to
     * {@link Event#latestDate}, or the one it has ({@code WRONG_DAY} otherwise). A past event moved ahead collects again, unless the
     * party has {@value #MAX_OPEN_EVENTS} open already, counted as {@link #reopen} counts them.
     *
     * @param name a name {@link #tidyName} kept
     */
    @Transactional
    public Changed changeDetails(String partyCode, long id, String name, LocalDate date) {
        lockParty(partyCode);
        Event event = event(partyCode, id).orElse(null);
        if (event == null) {
            return Changed.NOT_FOUND;
        }
        LocalDate today = today();
        if (!date.equals(event.date()) && (date.isBefore(today) || date.isAfter(event.latestDate()))) {
            return Changed.WRONG_DAY;
        }
        boolean opens = !event.closed() && event.date().isBefore(today) && !date.isBefore(today);
        if (opens && openEvents(partyCode) >= MAX_OPEN_EVENTS) {
            return Changed.TOO_MANY;
        }
        jdbc.update("UPDATE wish_event SET name = ?, event_date = ? WHERE party_code = ? AND id = ?", name, Date.valueOf(date), partyCode, id);
        return Changed.CHANGED;
    }

    /** The party's row locked for this transaction: what counts its events and then adds to them is one at a time. */
    private void lockParty(String partyCode) {
        jdbc.queryForObject("SELECT party_code FROM party_settings WHERE party_code = ? FOR UPDATE", String.class, partyCode);
    }

    /** How many events the party keeps, open, closed or past. */
    public int events(String partyCode) {
        Integer events = jdbc.queryForObject("SELECT count(*) FROM wish_event WHERE party_code = ?", Integer.class, partyCode);
        return events == null ? 0 : events;
    }

    /** The look of the event's guests' page: its own, whatever the party's "Motyw dla gości" is. */
    public boolean setTheme(String partyCode, long id, GuestTheme theme) {
        return jdbc.update("UPDATE wish_event SET guest_theme = ? WHERE party_code = ? AND id = ?", theme.name(), partyCode, id) == 1;
    }

    /**
     * How many songs one guest may write to the event from now on ({@link #allowedPerGuest}). The wishes written stay: a guest who wrote
     * more than a lower number writes no more.
     */
    public boolean setPerGuest(String partyCode, long id, int perGuest) {
        return jdbc.update("UPDATE wish_event SET per_guest = ? WHERE party_code = ? AND id = ?", allowedPerGuest(perGuest), partyCode,
                id) == 1;
    }

    /**
     * Whether the event's guests see each other's songs and give them a 👍, from now on. Switched on, the list starts with the songs
     * already {@link WishVisibility#SHOWN}: the others were written for the DJ alone, who may show them ({@link #showEarlier}).
     */
    public boolean setGuestsVote(String partyCode, long id, boolean on) {
        return jdbc.update("UPDATE wish_event SET guests_vote = ? WHERE party_code = ? AND id = ?", on, partyCode, id) == 1;
    }

    /** "Ukryj" and "Pokaż gościom" of one song named "Artist - Title"; false when the event has none such. */
    public boolean setShown(String partyCode, long id, String song, boolean shown) {
        String key = keyOf(tidySong(song));
        return !key.startsWith(UNNAMED) && jdbc.update("UPDATE guest_wish SET visibility = ? FROM wish_event e WHERE e.id = event_id"
                        + " AND e.party_code = ? AND event_id = ? AND wish_key = ?",
                (shown ? WishVisibility.SHOWN : WishVisibility.HIDDEN).name(), partyCode, id, key) == 1;
    }

    /**
     * "★": songs named "Artist - Title" picked for the event's evening, or no longer picked — the AI lets a guest's request for one
     * through then, the queue marks it, and the evening's list has it ticked ({@link EventPlanService#tonight}, which is to be told to
     * forget the event it keeps). How many of them the event has, picked already or not: none of one corrected or removed meanwhile; empty
     * for no such event. Under the event's lock, as whatever changes several songs.
     */
    @Transactional
    public Optional<Integer> setStarred(String partyCode, long id, Collection<String> songs, boolean starred) {
        if (!locked(partyCode, id)) {
            return Optional.empty();
        }
        String[] keys = songs.stream().map(song -> keyOf(tidySong(song))).filter(key -> !key.startsWith(UNNAMED)).distinct().toArray(String[]::new);
        return Optional.of(jdbc.update(connection -> {
            PreparedStatement update = connection.prepareStatement(
                    "UPDATE guest_wish SET starred = ? WHERE event_id = ? AND wish_key = ANY (?)");
            update.setBoolean(1, starred);
            update.setLong(2, id);
            update.setArray(3, connection.createArrayOf("varchar", keys));
            return update;
        }));
    }

    /**
     * The songs written for the DJ alone, named "Artist - Title", shown to the guests: the DJ has read them. How many; empty for no such
     * event.
     */
    @Transactional
    public Optional<Integer> showEarlier(String partyCode, long id) {
        if (!locked(partyCode, id)) {
            return Optional.empty();
        }
        return Optional.of(jdbc.update("UPDATE guest_wish SET visibility = 'SHOWN' WHERE event_id = ? AND visibility = 'DJ_ONLY'"
                + " AND left(wish_key, 1) <> ?", id, UNNAMED));
    }

    /** A number of songs a guest may be let write: 1 to {@value #MAX_PER_GUEST}, the nearest one for any other. */
    public static int allowedPerGuest(int asked) {
        return Math.clamp(asked, 1, MAX_PER_GUEST);
    }

    /** "Nowy link": a new secret — the old link (on a photo of an invitation online, say) opens nothing now. The wishes stay. */
    public boolean newLink(String partyCode, long id) {
        return jdbc.update("UPDATE wish_event SET token = ? WHERE party_code = ? AND id = ?", CodeGenerator.generateSecret(), partyCode,
                id) == 1;
    }

    /** The event and its wishes, at once. */
    public boolean delete(String partyCode, long id) {
        return jdbc.update("DELETE FROM wish_event WHERE party_code = ? AND id = ?", partyCode, id) == 1;
    }

    /**
     * A guest's wish at the event of {@code token}, taken while it is open and below {@value #MAX_WISHES}, a song each guest once and as
     * many as the event lets: its row made or counted. A song they gave a 👍 before is their wish instead — one guest either way.
     *
     * @param visibility who may see it; a song the event has already keeps the wider of the two, a hidden one stays hidden
     * @param guest who wrote it, as {@link #choices} knows them
     */
    @Transactional
    public Added add(String token, String typed, WishVisibility visibility, String guest) {
        String song = tidySong(typed);
        if (song.isEmpty()) {
            return Added.EMPTY;
        }
        // held until the end: whatever is counted here, no other wish of the event changes meanwhile
        Event event = jdbc.query("SELECT " + EVENT_COLUMNS + " FROM wish_event WHERE token = ? FOR NO KEY UPDATE", EVENT, token)
                .stream().findFirst().orElse(null);
        if (event == null || !event.open(today())) {
            return Added.CLOSED;
        }
        if (event.full()) {
            return Added.FULL;
        }
        String key = keyOf(song);
        Choices chosen = choices.of(event.id(), guest);
        if (chosen.wrote().values().stream().anyMatch(name -> keyOf(name).equals(key))) {
            return Added.REPEATED;
        }
        if (chosen.written() >= event.perGuest()) {
            return Added.ENOUGH;
        }
        jdbc.update("UPDATE wish_event SET wish_count = wish_count + 1 WHERE id = ?", event.id());
        long id = jdbc.queryForObject("INSERT INTO guest_wish (event_id, wish_key, song_name, visibility) VALUES (?, ?, ?, ?)"
                + " ON CONFLICT (event_id, wish_key) DO UPDATE SET wishes = guest_wish.wishes + 1, last_at = now(), visibility = "
                + joinedVisibility("excluded") + " RETURNING id", Long.class, event.id(), key, song, visibility.name());
        if (!choices.add(event.id(), id, guest, true, false)) {
            choices.voteBecomesWish(id, guest);
            jdbc.update("UPDATE guest_wish SET votes = greatest(0, votes - 1) WHERE id = ?", id);
        }
        return Added.ADDED;
    }

    /** What the guest chose at the event; nothing for null, a visitor nobody knows. */
    public Choices choices(long eventId, String guest) {
        return choices.of(eventId, guest);
    }

    /**
     * "Popraw" of a wish to check: {@code song}, written without its artist, becomes {@code corrected}, "Artist - Title", with its votes
     * and its days — added to that song's when the event has it already, under the name that one has. Only a wish to check: a song
     * named by the guests stays as they wrote it. The guests may see it: these are the DJ's words. {@code CORRECTED} with the song's
     * name on the list; empty for no such event.
     */
    @Transactional
    public Optional<Correction> correct(String partyCode, long id, String song, String corrected) {
        if (!locked(partyCode, id)) {
            return Optional.empty();
        }
        String named = tidySong(corrected);
        if (!hasArtistAndTitle(named)) {
            return Optional.of(new Correction(Corrected.NOT_NAMED, null));
        }
        return Optional.of(renamed(id, toCheckKeyOf(song), named, WishVisibility.SHOWN)
                .map(kept -> new Correction(Corrected.CORRECTED, kept)).orElseGet(() -> new Correction(Corrected.GONE, null)));
    }

    /**
     * The song of {@code key} under the name {@code named}, joined to that song when the event has it already; its name on the list
     * then, empty when no row has the key. The guests' choices go with it. Under the event's lock ({@link #locked}).
     */
    private Optional<String> renamed(long eventId, String key, String named, WishVisibility visibility) {
        Optional<Long> song = idOf(eventId, key);
        if (song.isEmpty()) {
            return Optional.empty();
        }
        Optional<Long> same = idOf(eventId, keyOf(named)).filter(id -> !id.equals(song.get()));
        if (same.isPresent()) {
            return Optional.of(joined(eventId, song.get(), same.get(), visibility));
        }
        jdbc.update("UPDATE guest_wish SET wish_key = ?, song_name = ?, visibility = ? WHERE id = ?", keyOf(named), named, visibility.name(),
                song.get());
        return Optional.of(named);
    }

    private Optional<Long> idOf(long eventId, String key) {
        return jdbc.queryForList("SELECT id FROM guest_wish WHERE event_id = ? AND wish_key = ?", Long.class, eventId, key).stream().findFirst();
    }

    /** The song {@code from} joined to {@code to}, a guest who chose both counted once; the name both have now. */
    private String joined(long eventId, long from, long to, WishVisibility visibility) {
        // the songs before their choices, as a vote takes them: it shares the event with us, only its song makes it wait
        jdbc.queryForList("SELECT id FROM guest_wish WHERE id IN (?, ?) ORDER BY id FOR UPDATE", Long.class, from, to);
        WishChoices.Twice twice = choices.join(from, to);
        if (twice.wishes() > 0) {
            jdbc.update("UPDATE wish_event SET wish_count = greatest(0, wish_count - ?) WHERE id = ?", twice.wishes(), eventId);
        }
        return jdbc.queryForObject("WITH gone AS (DELETE FROM guest_wish WHERE id = ?"
                + " RETURNING wishes, votes, first_at, last_at, starred, CAST(? AS varchar) AS visibility)"
                + " UPDATE guest_wish SET wishes = guest_wish.wishes + gone.wishes - ?, votes = greatest(0, guest_wish.votes + gone.votes - ?),"
                + " first_at = least(guest_wish.first_at, gone.first_at), last_at = greatest(guest_wish.last_at, gone.last_at),"
                + " starred = guest_wish.starred OR gone.starred,"
                + " visibility = " + joinedVisibility("gone") + " FROM gone WHERE guest_wish.id = ? RETURNING song_name", String.class,
                from, visibility.name(), twice.wishes(), twice.votes(), to);
    }

    /** What became of a correction, and the song's name on the list now (null when it was not corrected). */
    public record Correction(Corrected result, String songName) {
    }

    /**
     * "Usuń" of a wish to check: its row, and its votes from the event's count, which makes room for as many. False when there is no
     * such wish (any more); empty for no such event.
     */
    @Transactional
    public Optional<Boolean> remove(String partyCode, long id, String song) {
        if (!locked(partyCode, id)) {
            return Optional.empty();
        }
        List<Integer> votes = jdbc.queryForList("DELETE FROM guest_wish WHERE event_id = ? AND wish_key = ? RETURNING wishes",
                Integer.class, id, toCheckKeyOf(song));
        if (votes.isEmpty()) {
            return Optional.of(false);
        }
        jdbc.update("UPDATE wish_event SET wish_count = greatest(0, wish_count - ?) WHERE id = ?", votes.getFirst(), id);
        return Optional.of(true);
    }

    /**
     * The party's event held until the transaction ends: a guest's {@link #add} takes the event's row before the song's, and so must
     * whoever changes the songs — the other way round the two wait for each other. NO KEY, which leaves the row to the voters' KEY
     * SHARE: one who waits for a FOR UPDATE on a row a wish has just changed holds its old version, the other its new one, and neither
     * goes on. False for no such event.
     */
    private boolean locked(String partyCode, long id) {
        return !jdbc.queryForList("SELECT id FROM wish_event WHERE party_code = ? AND id = ? FOR NO KEY UPDATE", Long.class, partyCode, id)
                .isEmpty();
    }

    /**
     * The guests' list: the event's songs they may see, the most wanted first — the newest first among equal ones, so that a song just
     * written is seen —, at most {@value #LIST_MAX}.
     */
    public List<Shown> shown(long eventId) {
        return jdbc.query("SELECT id, song_name, wishes + votes FROM guest_wish WHERE event_id = ? AND visibility = 'SHOWN'"
                + " AND left(wish_key, 1) <> ? ORDER BY wishes + votes DESC, first_at DESC, wish_key LIMIT ?", SHOWN, eventId, UNNAMED, LIST_MAX);
    }

    /** One song of the guests' list, by its id. */
    public Optional<Shown> shown(long eventId, long id) {
        return jdbc.query("SELECT id, song_name, wishes + votes FROM guest_wish WHERE event_id = ? AND id = ?"
                + " AND visibility = 'SHOWN' AND left(wish_key, 1) <> ?", SHOWN, eventId, id, UNNAMED).stream().findFirst();
    }

    /**
     * A guest's 👍 on a song of the guests' list, or one taken back ({@code on} false): a guest one 👍 a song, however many taps come at
     * once, and none on a song they wrote. {@code GONE} changes nothing: the song is not on the list any more, or the event takes no votes
     * — the guest's 👍 stays with the song, for when it is back.
     */
    @Transactional
    public Vote vote(long eventId, long id, boolean on, String guest) {
        return vote(eventId, id, on, false, guest);
    }

    /** {@link #vote} of a guest who wrote the song, which the list has already: to the DJ one more who thought of it. */
    @Transactional
    public Vote wroteListed(long eventId, long id, String guest) {
        return vote(eventId, id, true, true, guest);
    }

    private Vote vote(long eventId, long id, boolean on, boolean typed, String guest) {
        // the event before the song, as deleting the event takes them: the choice's row needs it (the foreign key)
        boolean takesVotes = !jdbc.queryForList("SELECT id FROM wish_event WHERE id = ? AND guests_vote AND NOT closed AND event_date >= ?"
                + " FOR KEY SHARE", Long.class, eventId, Date.valueOf(today())).isEmpty();
        if (!takesVotes || jdbc.queryForList("SELECT id FROM guest_wish WHERE event_id = ? AND id = ? AND visibility = 'SHOWN'"
                + " AND left(wish_key, 1) <> ? FOR NO KEY UPDATE", Long.class, eventId, id, UNNAMED).isEmpty()) {
            return Vote.GONE;
        }
        Optional<Boolean> wrote = choices.wrote(id, guest);
        if (wrote.orElse(false)) {
            return Vote.OWN;
        }
        if (wrote.isPresent() != on) {
            if (on) {
                choices.add(eventId, id, guest, false, typed);
            } else {
                choices.removeVote(id, guest);
            }
            jdbc.update("UPDATE guest_wish SET votes = greatest(0, votes + ?) WHERE id = ?", on ? 1 : -1, id);
        }
        return Vote.COUNTED;
    }

    /** The songs of an event, and how many of them were written without their artist. */
    public record Counts(int songs, int unnamed) {
        public static final Counts NONE = new Counts(0, 0);
    }

    /** The {@link Counts} of the party's events, by the event's id; none of an event nobody wrote to. */
    public Map<Long, Counts> counts(String partyCode) {
        Map<Long, Counts> counts = new HashMap<>();
        jdbc.query("SELECT w.event_id, count(*), count(*) FILTER (WHERE left(w.wish_key, 1) = ?) FROM wish_event e"
                + " JOIN guest_wish w ON w.event_id = e.id WHERE e.party_code = ? GROUP BY w.event_id",
                row -> { counts.put(row.getLong(1), new Counts(row.getInt(2), row.getInt(3))); }, UNNAMED, partyCode);
        return counts;
    }

    /** Who sees each of the songs {@link #namedWishes} lists, by the song's name. */
    public Map<String, WishVisibility> visibilities(long eventId) {
        Map<String, WishVisibility> seen = new HashMap<>();
        jdbc.query("SELECT song_name, visibility FROM guest_wish WHERE event_id = ? AND left(wish_key, 1) <> ?",
                row -> { seen.put(row.getString(1), WishVisibility.valueOf(row.getString(2))); }, eventId, UNNAMED);
        return seen;
    }

    /**
     * Wishes the AI may be asked about now, of the open events whose guests vote: the ones asked about in vain the fewest times first, so
     * that one it cannot answer about holds up none.
     */
    List<Waiting> waiting(int limit) {
        return jdbc.query("SELECT w.event_id, e.party_code, w.song_name FROM guest_wish w JOIN wish_event e ON e.id = w.event_id"
                        + " WHERE w.visibility = 'WAITING' AND (w.ai_after IS NULL OR w.ai_after <= now()) AND e.guests_vote AND NOT e.closed"
                        + " AND e.event_date >= ? ORDER BY w.ai_tries, w.first_at, w.id LIMIT ?",
                (row, n) -> new Waiting(row.getLong(1), row.getString(2), row.getString(3)), Date.valueOf(today()), limit);
    }

    /**
     * The AI was asked about a waiting wish and did not answer: it is asked again after {@value #AI_WAIT_MINUTES} minutes, twice as many
     * each time, and after {@value #MAX_AI_TRIES} times no more — the wish stays with the DJ, who may show it.
     */
    public void unanswered(Waiting wish) {
        jdbc.update("UPDATE guest_wish SET ai_after = now() + make_interval(mins => " + AI_WAIT_MINUTES + " * (1 << ai_tries)),"
                + " ai_tries = ai_tries + 1, visibility = CASE WHEN ai_tries + 1 >= ? THEN 'DJ_ONLY' ELSE visibility END"
                + " WHERE event_id = ? AND wish_key = ? AND visibility = 'WAITING'", MAX_AI_TRIES, wish.eventId(), keyOf(wish.songName()));
    }

    /** The AI is not to be asked about the event's waiting wishes for so many seconds: its checks of the day are used. */
    @Transactional
    public void askLater(long eventId, long seconds) {
        jdbc.queryForList("SELECT id FROM wish_event WHERE id = ? FOR NO KEY UPDATE", Long.class, eventId);   // before the songs: as locked()
        jdbc.update("UPDATE guest_wish SET ai_after = now() + make_interval(secs => ?) WHERE event_id = ? AND visibility = 'WAITING'",
                (double) seconds, eventId);
    }

    /**
     * What the AI said of a wish that waited for it: {@code named}, the song's name (the wish's own when the AI knew none better), and who
     * may see it. Nothing when the wish waits no more: the DJ corrected, removed, showed or hid it meanwhile.
     */
    @Transactional
    public void settle(Waiting wish, String named, WishVisibility visibility) {
        jdbc.queryForList("SELECT id FROM wish_event WHERE id = ? FOR NO KEY UPDATE", Long.class, wish.eventId());   // before the song: as locked()
        String key = keyOf(wish.songName());
        int settled = jdbc.update("UPDATE guest_wish SET visibility = ? WHERE event_id = ? AND wish_key = ? AND visibility = 'WAITING'",
                visibility.name(), wish.eventId(), key);
        if (settled == 1 && !keyOf(named).equals(key)) {
            renamed(wish.eventId(), key, named, visibility);
        }
    }

    /** The event's songs, the most wished first (the earliest first among equal ones), at most {@value #LIST_MAX}. */
    public List<Wish> wishes(long eventId) {
        return wishes(eventId, LIST_MAX);
    }

    /** The event's songs named "Artist - Title", as {@link #wishes} orders them, at most {@value #LIST_MAX}: the ones for the queue. */
    public List<Wish> namedWishes(long eventId) {
        return jdbc.query(SONGS_AS_THE_DJ_READS + " AND left(w.wish_key, 1) <> ? ORDER BY w.wishes + w.votes DESC, w.first_at, w.wish_key LIMIT ?",
                WISH, eventId, eventId, UNNAMED, LIST_MAX);
    }

    /** {@link #wishes} up to {@code limit} — the CSV takes every one ({@value #MAX_WISHES} at most). */
    public List<Wish> wishes(long eventId, int limit) {
        return jdbc.query(SONGS_AS_THE_DJ_READS + " ORDER BY w.wishes + w.votes DESC, w.first_at, w.wish_key LIMIT ?", WISH, eventId, eventId, limit);
    }

    /**
     * Deletes the events {@value #KEPT_DAYS_AFTER} days after their date, and any made more than {@value #MAX_DAYS_AHEAD} days ago
     * (a date moved on cannot keep them for ever), their wishes with them — what the privacy policy promises. Daily at 04:50 Polish
     * time, after the requests' purge.
     */
    @Scheduled(cron = "0 50 4 * * *", zone = Times.SCHEDULE_ZONE)
    public void purge() {
        int deleted = purgeBefore(today().minusDays(KEPT_DAYS_AFTER), Instant.now().minus(MAX_DAYS_AHEAD, ChronoUnit.DAYS));
        // a line also for none: the log shows the purge ran
        log.info("Wishes purge: {} event(s) deleted with their wishes", deleted);
    }

    /** {@link #purge}: the events dated before {@code dateBefore} or made before {@code madeBefore}. */
    int purgeBefore(LocalDate dateBefore, Instant madeBefore) {
        return jdbc.update("DELETE FROM wish_event WHERE event_date < ? OR created_at < ?", Date.valueOf(dateBefore),
                Timestamp.from(madeBefore));
    }

    /**
     * The event's wishes as a CSV file for the DJ (Excel opens it: ";" between the columns, a byte order mark), every song — the
     * page lists {@value #LIST_MAX}: the song, how many want it, how many of them wrote it and how many gave it a 👍, and the library's
     * mark when the party has one.
     */
    public static String toCsv(List<Wish> wishes, Map<LibraryKey, LibraryMark> marks, MessageSource messages, Locale locale) {
        StringBuilder csv = new StringBuilder().append(EveningSummaryService.BYTE_ORDER_MARK)
                .append(messages.getMessage("wishes.csv.header", null, locale))
                .append(marks.isEmpty() ? "" : ";" + messages.getMessage("summary.csv.library", null, locale)).append("\r\n");
        for (Wish wish : wishes) {
            csv.append(EveningSummaryService.cell(wish.songName())).append(';').append(wish.wishes()).append(';').append(wish.wrote())
                    .append(';').append(wish.votes());
            if (!marks.isEmpty()) {
                LibraryMark mark = marks.get(wish.libraryKey());
                csv.append(';').append(mark == null ? "" : EveningSummaryService.cell(
                        messages.getMessage("summary.csv.library." + mark.name(), null, locale)));
            }
            csv.append("\r\n");
        }
        return csv.toString();
    }

    // ---------------------------------------------------------------- the texts as they are kept

    /**
     * The song's key: "Artist - Title" by {@link LibraryKey} (the version and "feat." left out, the artists sorted — the same song
     * typed two ways is one row); a line without the dash by its words alone, apart ({@value #UNNAMED} before it).
     */
    static String keyOf(String song) {
        if (song.contains(" - ")) {
            LibraryKey key = LibraryKey.of(song);
            if (!key.isEmpty()) {
                return key.title() + "|" + key.artists();
            }
        }
        String words = SongNames.comparable(song);
        return UNNAMED + (words.length() > LibraryKey.MAX ? words.substring(0, LibraryKey.MAX) : words);
    }

    /** The key of a wish to check, by its name on the list; for a song named "Artist - Title" one that no row has. */
    private static String toCheckKeyOf(String song) {
        String key = keyOf(tidySong(song));
        return key.startsWith(UNNAMED) ? key : UNNAMED;
    }

    /** Whether the song is written "Artist - Title", something to read on both sides of the dash. */
    static boolean hasArtistAndTitle(String song) {
        LibraryKey key = LibraryKey.of(song);
        return !key.isEmpty() && !key.artists().isEmpty();
    }

    /** The song as kept: one line, every dash "-" ({@link SongNames#tidy}), at most {@value #SONG_MAX}; "" for nothing to keep. */
    public static String tidySong(String typed) {
        String song = SongNames.tidy(typed);
        if (song.length() > SONG_MAX) {
            song = song.substring(0, SONG_MAX).strip();
        }
        return SongNames.comparable(song).isEmpty() ? "" : song;
    }

    /** An event's name as kept: one line, at most {@value #NAME_MAX}; null for none. */
    public static String tidyName(String typed) {
        if (typed == null) {
            return null;
        }
        String name = typed.replaceAll("\\p{Cc}+", " ").replaceAll("\\s+", " ").strip();
        if (name.length() > NAME_MAX) {
            name = name.substring(0, NAME_MAX).strip();
        }
        return name.isEmpty() ? null : name;
    }
}
