package com.scan2play.deck;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The program's work, a look every few seconds ({@link #tick}): each DJ program's history read again when it changed, its new songs
 * sent to Scan2Play — at most {@value #MAX_PER_CALL} a call, the rest at the next look —, the requests the server marked told to the
 * window. The songs that started more than 10 minutes before the program did are the set before it (or another day's): not sent.
 * With nothing to send the program still calls once a minute, so the panel shows it alive and a "Odłącz" there is heard — and at
 * once after a new pairing, so the window says at once what the server thinks of it (a party without Pro).
 */
final class Agent {

    static final int MAX_PER_CALL = 20;
    static final int MAX_WAITING = 200;
    static final Duration EARLIER_SET = Duration.ofMinutes(10);
    static final Duration ALIVE_EVERY = Duration.ofMinutes(1);

    /**
     * The server down or asking for a break (429): the next call after {@value #FIRST_RETRY_SECONDS} s, then twice as long each time,
     * at most {@link #LONGEST_RETRY} — every computer calling every 3 s the moment the server is back would keep it down. An answer
     * starts again from the first.
     */
    static final long FIRST_RETRY_SECONDS = 3;
    static final Duration LONGEST_RETRY = Duration.ofMinutes(1);

    /** The window's list of songs marked: the last few, newest first — a night of 100 songs is not a list of 100. */
    static final int MARKED_SHOWN = 5;

    /** A song the server marked played, and when the program heard so. */
    record Marked(Instant at, String song) {
    }

    /**
     * The newest song read since the start, whatever it is (a request or not): the window's "Ostatnia piosenka" — the DJ's test that
     * the program sees what plays. Only on this computer: the server keeps no song.
     */
    record Heard(Instant at, String song, String program) {
    }

    /**
     * What the window shows: {@code marked} the last {@value #MARKED_SHOWN}, newest first, {@code markedCount} all since the start,
     * {@code heard} the newest song read (null: none yet).
     */
    record Status(boolean paired, List<String> reading, Instant checkedAt, List<Marked> marked, int markedCount,
                  ServerClient.Outcome last, Heard heard) {

        Status(boolean paired, List<String> reading, Instant checkedAt, List<Marked> marked, int markedCount,
               ServerClient.Outcome last) {
            this(paired, reading, checkedAt, marked, markedCount, last, null);
        }
    }

    /** The places read: first the usual ones, then also what the look through the folders found ({@link #useSources}). */
    private volatile List<HistorySource> sources;
    private final ServerClient client;
    private final Settings settings;
    private final Clock clock;
    private final Consumer<Status> window;
    private final Instant started;
    private final Map<HistorySource, String> versions = new HashMap<>();
    private final Set<HistorySource> readOnce = new HashSet<>();
    private final Set<String> seen = new HashSet<>();
    private final List<Played> waiting = new ArrayList<>();
    private Instant lastCall = Instant.EPOCH;
    /** After a call that did not get an answer: how long the next one waits ({@link #FIRST_RETRY_SECONDS}…), and until when. */
    private Duration retryAfter = Duration.ZERO;
    private Instant nextTry = Instant.EPOCH;
    /** The token of the last call: a new pairing is asked about at once, its answer not mixed with the old token's. */
    private String lastToken;
    private List<Marked> lastMarked = List.of();
    private int markedCount;
    /**
     * The sources of the folder the DJ picked ({@link #useFolder}), read beside the usual ones. Volatile, not under the lock: the
     * window sets it from its own thread and must not wait for a look's call to the server.
     */
    private volatile List<HistorySource> picked = List.of();
    private ServerClient.Outcome lastOutcome;
    private Heard heard;

    Agent(List<HistorySource> sources, ServerClient client, Settings settings, Clock clock, Consumer<Status> window) {
        this.sources = sources;
        this.client = client;
        this.settings = settings;
        this.clock = clock;
        this.window = window;
        this.started = clock.instant();
    }

    synchronized void tick() {
        Instant now = clock.instant();
        String token = settings.token();
        if (token != null && !token.equals(lastToken)) {
            // a pairing after an earlier one (the panel's "Odłącz", then a code of maybe another party): the songs still waiting
            // played for the earlier party and are not sent as played at this one; before this look's reading, whose new songs
            // are the new party's
            if (lastToken != null) {
                waiting.clear();
            }
            lastToken = token;
            lastCall = Instant.EPOCH;
            lastOutcome = null;
            retryAfter = Duration.ZERO;
            nextTry = Instant.EPOCH;
        }
        List<String> reading = new ArrayList<>();
        List<HistorySource> all = new ArrayList<>(sources);
        all.addAll(picked);
        for (HistorySource source : all) {
            if (!source.present()) {
                continue;
            }
            try {
                String version = source.version();
                if (!version.isEmpty() && !version.equals(versions.get(source))) {
                    read(source, source.songs());
                    versions.put(source, version);
                }
                if (!version.isEmpty()) {
                    reading.add(source.program() + " (" + source.reading() + ")");
                }
            } catch (IOException | RuntimeException e) {
                versions.remove(source);   // a file being written, a database busy: read again at the next look
                // said, not left out: a history there that cannot be read (a program's new format) would look like no history at all
                String file = source.reading();
                reading.add(source.program() + " (" + (file.isEmpty() ? "" : file + " — ") + "nie da się odczytać)");
            }
        }
        if (token != null && !now.isBefore(nextTry)
                && (!waiting.isEmpty() || Duration.between(lastCall, now).compareTo(ALIVE_EVERY) >= 0)) {
            send(token, now);
        }
        window.accept(new Status(settings.token() != null, reading.stream().distinct().toList(), now, lastMarked, markedCount, lastOutcome,
                heard));
    }

    private void read(HistorySource source, List<Played> songs) {
        boolean first = readOnce.add(source);
        Instant earlier = started.minus(EARLIER_SET);
        for (Played song : songs) {
            if (!seen.add(source.program() + "|" + song.identity())) {
                continue;
            }
            boolean fresh = song.at() == null ? !first : !song.at().isBefore(earlier);
            if (fresh) {
                waiting.add(song.from(source.program()));
                Instant at = song.at() == null ? clock.instant() : song.at();
                if (heard == null || !at.isBefore(heard.at())) {
                    heard = new Heard(at, song.toString(), source.program());
                }
                if (waiting.size() > MAX_WAITING) {
                    waiting.removeFirst();   // not paired for a long while: tonight's last songs are the ones worth sending
                }
            }
        }
    }

    private void send(String token, Instant now) {
        List<Played> batch = List.copyOf(waiting.subList(0, Math.min(MAX_PER_CALL, waiting.size())));
        lastCall = now;
        ServerClient.Answer answer = client.plays(settings.server(), token, batch);
        lastOutcome = answer.outcome();
        if (answer.outcome() == ServerClient.Outcome.FAILED || answer.outcome() == ServerClient.Outcome.TOO_MANY) {
            retryAfter = retryAfter.isZero() ? Duration.ofSeconds(FIRST_RETRY_SECONDS) : min(retryAfter.multipliedBy(2), LONGEST_RETRY);
            nextTry = now.plus(retryAfter);
        } else {
            retryAfter = Duration.ZERO;
            nextTry = Instant.EPOCH;
        }
        switch (answer.outcome()) {
            // without Pro the songs would be refused again and again: dropped, as the server does not look at them
            case NO_PLAN -> waiting.subList(0, batch.size()).clear();
            case OK -> {
                waiting.subList(0, batch.size()).clear();
                if (!answer.marked().isEmpty()) {
                    List<Marked> newest = new ArrayList<>();
                    for (int i = answer.marked().size() - 1; i >= 0; i--) {
                        newest.add(new Marked(now, answer.marked().get(i)));
                    }
                    newest.addAll(lastMarked);
                    lastMarked = List.copyOf(newest.subList(0, Math.min(MARKED_SHOWN, newest.size())));
                    markedCount += answer.marked().size();
                }
            }
            case DISCONNECTED -> {
                try {
                    settings.disconnected();
                } catch (IOException e) {
                    // the token is refused anyway; the window asks for a new code
                }
            }
            default -> { }   // kept for the next look
        }
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    /**
     * "Odłącz ten komputer" in the window: the server is told (the computer leaves the panel's list, in any plan), then the token is
     * forgotten here — also when the server cannot be reached (its row then stays until the panel's "Odłącz" or a 4th computer).
     */
    synchronized void disconnect() throws IOException {
        String token = settings.token();
        if (token != null) {
            client.unpair(settings.server(), token);
        }
        settings.disconnected();
    }

    /**
     * "Wskaż folder historii…": the folder the DJ picked is read from the next look on, beside the usual places (null: none). A song
     * of it already sent is not sent again; the first read of a new folder is a first read (the set before the program not sent).
     */
    void useFolder(java.nio.file.Path folder) {
        picked = folder == null ? List.of() : Platform.sourcesIn(folder);
    }

    /**
     * The places to read from the next look on: Main starts with the usual ones (no waiting for PowerShell and the look through the
     * folders, which take seconds) and hands over the whole list once they are done. A history read already, found again, sends
     * nothing twice (the songs seen are the program's and the song's, not the source's).
     */
    void useSources(List<HistorySource> all) {
        sources = List.copyOf(all);
    }

    /** The songs read and not sent yet (the tests). */
    synchronized List<Played> waiting() {
        return List.copyOf(waiting);
    }
}
