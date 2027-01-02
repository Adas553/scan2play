package com.scan2play.service;

import com.scan2play.entity.SongRequestDedicationEntity;
import com.scan2play.entity.SongRequestEntity;
import com.scan2play.repository.PartySettingsRepository;
import com.scan2play.repository.SongRequestDedicationRepository;
import com.scan2play.repository.SongRequestRepository;
import com.scan2play.util.CodeGenerator;
import com.scan2play.util.LibraryKey;
import com.scan2play.util.SongNames;
import com.scan2play.util.Texts;
import com.scan2play.util.YouTubeSearchLinks;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.scan2play.service.DjService.DECISION_ACCEPTED;

/**
 * Saves a guest's request — or, when the same song already waits in the queue, counts the guest's vote on it instead of a second
 * row: the DJ sees how many guests want a song ("×3"), and the queue does not fill with repeats.
 * <p>
 * <b>Concurrency:</b> the party's requests are saved under a transaction-scoped advisory lock, so two guests who ask for the same
 * song at the same moment make one row with two votes ({@code SongRequestVotesIT}), and two new songs never get the same number.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SongRequestCommandService {

    /**
     * What happened to a request: a new row, a vote on a waiting song, or nothing — the guest's own song already waits, the DJ
     * skipped this song lately, or the AI rejected it as it rejected the same guest's request for it before.
     */
    public enum Outcome { NEW, VOTE, ALREADY_YOURS, SKIPPED_BY_DJ, REJECTED_AGAIN }

    /**
     * @param request the row the request is in now: the new one, or the waiting song it was counted on (with its votes), or the
     *                request the DJ skipped ({@link Outcome#SKIPPED_BY_DJ}; nothing was saved), or the guest's earlier rejected one
     */
    public record Saved(Outcome outcome, SongRequestEntity request, boolean dedicationAdded) {

        public Saved(Outcome outcome, SongRequestEntity request) {
            this(outcome, request, false);
        }
    }

    /**
     * A guest's dedication with the request (V38): one line of at most {@value SongRequestDedicationEntity#TEXT_MAX} characters;
     * {@code checked} false when the AI could not be asked.
     */
    public record Dedication(String text, boolean checked) {
    }

    /** The most dedications a song keeps: the queue shows the newest few, and a guest's own song asked again uses no limit of theirs. */
    static final int DEDICATIONS_PER_SONG = 20;

    /** The upper 32 bits of every lock key of guest requests: "S2PR". */
    private static final long REQUESTS_LOCK_SPACE = 0x5332_5052L << 32;

    /**
     * How long a song the DJ skipped stays out of the queue, from the skip (the owner, 2026-10-05: 12 hours was too long — a skip
     * by mistake can also be undone, "Cofnij" / "↩ Przywróć"). A DJ keeps one party (one QR code) for every event, so it never
     * lasts beyond the evening.
     */
    static final Duration SKIP_REMEMBERED = Duration.ofHours(2);

    /** How many other versions a song's row names ({@link #noteVersion}): enough to tell the DJ, and a row that stays short. */
    static final int VERSIONS_NAMED = 3;

    /** The longest song the DJ adds in the panel: as long as a guest's words may be. */
    public static final int DJ_SONG_MAX = 150;

    /** The most wishes put into the queue at once (V92): more would bury the requests of the guests in the room. */
    public static final int WISHES_AT_ONCE = 50;

    /**
     * The most requests that wait: as many as the queue reads ({@code DjService.getWaiting}) — a song past them would find no match. Five
     * days of the most a party may send in one ({@code guest.limit.per-party-daily-pro}), as the DJ may keep them past the night.
     */
    public static final int QUEUE_READ = 2000;

    /** The most of the DJ's skips a request is compared with (a bounded read; two hours have far fewer). */
    static final int SKIPS_READ = 100;

    private final SongRequestRepository songRequestRepository;
    private final SongRequestDedicationRepository dedicationRepository;
    private final PartySettingsRepository partySettingsRepository;
    private final DjService djService;

    /**
     * Saves {@code request}, unless the same song already waits in the party's queue: then the waiting song gets one vote more
     * (and keeps its name, its link, its verdict and the words of the guest who asked first). A guest's own waiting song is not
     * counted again ({@link Outcome#ALREADY_YOURS}). That holds for a request the AI rejected too: the AI does not judge a song the
     * same way every time, and the party took this one already — the caller tells the guest the verdict the song was taken with.
     * A rejected request for a song that does not wait is a row of its own — the history shows it —, but one a guest: the DJ may take
     * each row ("✓ Przyjmij"), and each brings its vote, so a guest who asked three times would have three
     * ({@link Outcome#REJECTED_AGAIN}).
     * <p>
     * A song the DJ skipped ("Pomiń" — usually "I do not have it") within {@link #SKIP_REMEMBERED} is not saved again: it would
     * come back to the queue with every guest who asks for it ({@link Outcome#SKIPPED_BY_DJ}). Clearing the whole queue is not
     * such a decision about one song, so a cleared song may be asked for again.
     *
     * @param request     the request as the AI judged it, not saved yet
     * <p>
     * Nothing is saved for a party that is not there any more: the AI judges a request outside any transaction, and the organiser
     * may delete the account meanwhile — the guest's words would stay 30 days after "Usuń konto". The deletion holds this lock until
     * it commits (review 2026-10-14 W9, {@code AccountDeletionIT}), so the question asked under it has the final answer.
     *
     * @param guestsOwnIds the guest's earlier requests at this party (their session), to tell their own song
     * @throws IllegalArgumentException when the party is gone (as {@code PartySettingsQueryService.getSettings} for an unknown code)
     */
    @Transactional
    public Saved saveOrVote(SongRequestEntity request, Set<Long> guestsOwnIds) {
        return saveOrVote(request, guestsOwnIds, null);
    }

    /**
     * The same, with the guest's dedication (V38; null: none): saved on the song's row — the new one, the waiting song a vote was
     * counted on, or the guest's own waiting song asked again — and counted there, under the same lock. With a rejected request too: the
     * DJ may take it ("✓ Przyjmij") and then reads it in the queue. Not with a song the DJ skipped (nothing is saved); not past
     * {@link #DEDICATIONS_PER_SONG} on one song.
     */
    @Transactional
    public Saved saveOrVote(SongRequestEntity request, Set<Long> guestsOwnIds, Dedication dedication) {
        Saved saved = save(request, guestsOwnIds);
        if (dedication == null || saved.outcome() == Outcome.SKIPPED_BY_DJ || saved.request().getDedications() >= DEDICATIONS_PER_SONG) {
            return saved;
        }
        SongRequestEntity song = saved.request();
        dedicationRepository.save(SongRequestDedicationEntity.builder().songRequestId(song.getId()).text(dedication.text())
                .checked(dedication.checked()).createdAt(Instant.now()).build());
        songRequestRepository.addDedication(song.getId());
        song.setDedications(song.getDedications() + 1);
        // the guest's own song asked again: no vote changed the queue, the dedication did (its count is in the fingerprint)
        djService.refreshQueue(request.getPartyCode());
        return new Saved(saved.outcome(), song, true);
    }

    /**
     * A song the DJ or the staff add in the panel (V44): a guest asked at the booth. It goes into the queue as the AI's accepted
     * request would — under the same lock, with the party's next number, a vote on the same song when it waits already — but no
     * AI judges it, no guest's limit counts it, and a song skipped lately comes back: the DJ asks for it. The hosts' "🚫 nie grać"
     * does not stop it either; the queue marks it ({@code DjDashboardController}), the DJ decides.
     *
     * @param typed the song as the DJ typed or picked it ("Artist – Title"), cut to one line of {@value #DJ_SONG_MAX} characters
     * @throws IllegalArgumentException when nothing is typed, or the party is gone
     */
    @Transactional
    public Saved addByTheDj(String partyCode, String typed) {
        String name = SongNames.tidy(Texts.oneLine(typed, DJ_SONG_MAX));
        if (name.isEmpty()) {
            throw new IllegalArgumentException("No song to add");
        }
        SongRequestEntity request = SongRequestEntity.builder()
                .partyCode(partyCode)
                .songName(name)
                .decision(DECISION_ACCEPTED)
                .trackUrl(YouTubeSearchLinks.forQuery(name))
                .addedByDj(true)
                .requestedAt(Instant.now())
                .build();
        Saved saved = save(request, Set.of(), true);
        log.info("Party [{}]: the DJ added '{}' ({})", partyCode, saved.request().getSongName(), saved.outcome());
        return saved;
    }

    /**
     * What {@link #addWishes} did with each of the songs it was given: {@code added} to the queue; {@code raised} the votes of one that
     * waits; {@code unchanged} — it waits with as many votes already, or was played or skipped this evening; {@code noRoom} — the queue
     * is full.
     */
    public record WishesAdded(int added, int raised, int unchanged, int noRoom) {
    }

    /**
     * The wishes the DJ picked on the event's evening (V92) put into the queue, the most wished first, at most
     * {@value #WISHES_AT_ONCE}: each a row the DJ added, with as many votes as guests wished for it. One that waits already gets its
     * votes raised to that number ({@code raiseVotes} — the same pick sent twice changes nothing), one played or skipped this evening
     * is left out. A wish cleared with the queue this evening comes back as the row it was: a second row would count the same guests'
     * votes twice in the summary. All under one lock with the guests' requests: a guest asking for the same song meanwhile is a vote
     * on it.
     *
     * @throws IllegalArgumentException when the party is gone
     */
    @Transactional
    public WishesAdded addWishes(String partyCode, List<WishService.Wish> picked, Instant now) {
        songRequestRepository.lockRequests(lockKey(partyCode));
        if (!partySettingsRepository.existsByPartyCode(partyCode)) {
            throw new IllegalArgumentException("Party not found: " + partyCode);
        }
        WishQueue queue = wishQueue(partyCode, now);
        List<Long> newRows = new ArrayList<>();
        int added = 0;
        int raised = 0;
        int unchanged = 0;
        int noRoom = 0;
        for (WishService.Wish wish : picked.stream().limit(WISHES_AT_ONCE).toList()) {
            WishQueue.Song song = queue.find(wish.songName()).orElse(null);
            if (song != null && song.place() != WishQueue.Place.CLEARED) {
                // nothing is raised of a song that waited when it was read and has been played since: it does not come back
                int votesUp = song.place() == WishQueue.Place.WAITING ? songRequestRepository.raiseVotes(song.id(), wish.wishes()) : 0;
                raised += votesUp;
                unchanged += 1 - votesUp;
                continue;
            }
            if (queue.waiting() >= QUEUE_READ) {
                noRoom++;
                continue;
            }
            // a microsecond apart: the queue is read by this moment, and the most wished stay first
            Instant at = now.truncatedTo(ChronoUnit.MICROS).plus(added, ChronoUnit.MICROS);
            long id;
            if (song != null && songRequestRepository.takeBackCleared(song.id(), wish.wishes(), at) > 0) {
                id = song.id();
            } else {
                id = addWish(partyCode, wish, at);
                newRows.add(id);
            }
            queue.add(new WishQueue.Song(id, wish.songName(), wish.wishes(), WishQueue.Place.WAITING));
            added++;
        }
        if (!newRows.isEmpty()) {
            // the history cleared this evening: what it had is kept for the summary, and the new rows bring the same guests' votes again
            songRequestRepository.forgetClearedWishes(newRows, eveningStart(now));
            songRequestRepository.takeTheirVotesFromTheKept(newRows, eveningStart(now));
        }
        djService.refreshQueue(partyCode);
        log.info("Party [{}]: {} wish(es) put into the queue, {} waiting song(s) got more votes, {} unchanged, {} did not fit", partyCode,
                added, raised, unchanged, noRoom);
        return new WishesAdded(added, raised, unchanged, noRoom);
    }

    /** A wish as a new row of the queue, with the party's next number; its id. */
    private long addWish(String partyCode, WishService.Wish wish, Instant at) {
        Integer number = songRequestRepository.nextRequestNumber(partyCode);
        return songRequestRepository.save(SongRequestEntity.builder()
                .partyCode(partyCode)
                .songName(wish.songName())
                .decision(DECISION_ACCEPTED)
                .trackUrl(YouTubeSearchLinks.forQuery(wish.songName()))
                .addedByDj(true)
                .fromWishes(true)
                .votes(wish.wishes())
                .requestNumber(number != null ? number : songRequestRepository.maxRequestNumber(partyCode) + 1)
                .requestedAt(at)
                .build()).getId();
    }

    /** The party's songs the wishes are compared with, as they are now: one query, so a song is in one place ({@link WishQueue}). */
    @Transactional(readOnly = true)
    public WishQueue wishQueue(String partyCode, Instant now) {
        return new WishQueue(songRequestRepository.findForWishes(partyCode, eveningStart(now), QUEUE_READ,
                        EveningSummaryService.MAX_REQUESTS).stream()
                .map(row -> new WishQueue.Song(((Number) row[0]).longValue(), (String) row[1], ((Number) row[2]).intValue(),
                        WishQueue.Place.valueOf((String) row[3])))
                .toList());
    }

    /** When the evening of {@code now} began: 6:00 ({@link EveningSummaryService#eveningOf}). */
    private static Instant eveningStart(Instant now) {
        return EveningSummaryService.startOf(EveningSummaryService.eveningOf(now));
    }

    private Saved save(SongRequestEntity request, Set<Long> guestsOwnIds) {
        return save(request, guestsOwnIds, false);
    }

    private Saved save(SongRequestEntity request, Set<Long> guestsOwnIds, boolean byTheDj) {
        songRequestRepository.lockRequests(lockKey(request.getPartyCode()));
        if (!partySettingsRepository.existsByPartyCode(request.getPartyCode())) {
            throw new IllegalArgumentException("Party not found: " + request.getPartyCode());
        }
        Optional<SongRequestEntity> waiting = sameSongWaiting(request);
        if (waiting.isPresent()) {
            SongRequestEntity song = waiting.get();
            if (guestsOwnIds.contains(song.getId())) {
                // no second vote, but the DJ is told which version the guest would rather have
                if (noteVersion(song, request.getSongName())) {
                    djService.refreshQueue(request.getPartyCode());
                }
                return new Saved(Outcome.ALREADY_YOURS, song);
            }
            if (songRequestRepository.addVote(song.getId()) > 0) {
                song.setVotes(song.getVotes() + 1);
                if (!song.isChecked() && request.isChecked() && DECISION_ACCEPTED.equals(request.getDecision())) {
                    // the AI has just accepted a song of the same name (V39): the guests' list and the TV may show it. Not on a
                    // rejection — the AI may have rejected the very words that must not be on the TV
                    String name = SongRequestEntity.fittingName(request.getSongName());
                    songRequestRepository.markChecked(song.getId(), name);
                    song.setSongName(name);
                    song.setChecked(true);
                }
                noteVersion(song, request.getSongName());
                djService.refreshQueue(request.getPartyCode());
                log.info("Party [{}]: one more vote for '{}' ({} now)", request.getPartyCode(), song.getSongName(), song.getVotes());
                return new Saved(Outcome.VOTE, song);
            }
            // The DJ played or skipped it since it was read (that does not take this lock): as if it had not been waiting
        }
        Optional<SongRequestEntity> skipped = byTheDj ? Optional.empty() : sameSongSkippedByTheDj(request);
        if (skipped.isPresent()) {
            log.info("Party [{}]: '{}' was skipped by the DJ lately — not back in the queue", request.getPartyCode(),
                    request.getSongName());
            return new Saved(Outcome.SKIPPED_BY_DJ, skipped.get());
        }
        if (DECISION_ACCEPTED.equals(request.getDecision())) {
            // a song in the queue gets the party's next number ("#27", V28) — under this lock, so two at once never share one
            Integer number = songRequestRepository.nextRequestNumber(request.getPartyCode());
            request.setRequestNumber(number != null ? number : songRequestRepository.maxRequestNumber(request.getPartyCode()) + 1);
            // the guests' list shows the new song with its next read, not up to 3 s later (review 2026-10-14 K1)
            djService.refreshQueue(request.getPartyCode());
        } else {
            Optional<SongRequestEntity> before = rejectedBefore(request, guestsOwnIds);
            if (before.isPresent()) {
                return new Saved(Outcome.REJECTED_AGAIN, before.get());
            }
        }
        return new Saved(Outcome.NEW, songRequestRepository.save(request));
    }

    /** The guest's own earlier request for the same song that the AI rejected and the DJ has not taken, if any. */
    private Optional<SongRequestEntity> rejectedBefore(SongRequestEntity request, Set<Long> guestsOwnIds) {
        return guestsOwnIds.isEmpty() ? Optional.empty()
                : sameSong(songRequestRepository.findRejectedByTheAi(request.getPartyCode(), guestsOwnIds), request.getSongName());
    }

    /**
     * The request that joined the waiting {@code song} was for another version of it — the remix, or the original where the remix waits:
     * its name goes to the song's row for the DJ, each version once and at most {@value #VERSIONS_NAMED}.
     *
     * @return whether the row names one more
     */
    private boolean noteVersion(SongRequestEntity song, String askedFor) {
        boolean added = addVersion(song, askedFor);
        if (added) {
            songRequestRepository.setOtherVersions(song.getId(), song.getOtherVersions());
        }
        return added;
    }

    /** {@link #noteVersion} on the entity alone: whether it names one version more; the caller saves it. */
    static boolean addVersion(SongRequestEntity song, String askedFor) {
        List<String> named = song.otherVersionNames();
        if (named.size() >= VERSIONS_NAMED || LibraryKey.sameVersion(askedFor, song.getSongName())
                || named.stream().anyMatch(name -> LibraryKey.sameVersion(askedFor, name))) {
            return false;
        }
        song.setOtherVersions(Stream.concat(named.stream(), Stream.of(SongRequestEntity.fittingName(askedFor))).collect(Collectors.joining("\n")));
        return true;
    }

    /** The song of the request, if the DJ skipped it within {@link #SKIP_REMEMBERED}, as {@link #sameSong} tells it. */
    private Optional<SongRequestEntity> sameSongSkippedByTheDj(SongRequestEntity request) {
        return sameSong(songRequestRepository.findSkippedByTheDj(request.getPartyCode(),
                Instant.now().minus(SKIP_REMEMBERED), PageRequest.of(0, SKIPS_READ)), request.getSongName());
    }

    /** The waiting song of the party that is the same as the request, as {@link #sameSong} tells it. */
    private Optional<SongRequestEntity> sameSongWaiting(SongRequestEntity request) {
        return sameSong(djService.getWaiting(request.getPartyCode()), request.getSongName());
    }

    /**
     * The one of {@code songs} that is {@code name}: the same name, or the same title with an artist in common ({@link SongIndex}) — a
     * duet asked for by one of its artists and by both is one song, and its votes are not split between two rows.
     * <p>
     * One the AI did not check is the same by its name alone: that name is a guest's own words, and a request joined to it answers
     * with them, shows them to the other guests and on the TV ({@link #save}), and is refused when the DJ skipped them.
     */
    static Optional<SongRequestEntity> sameSong(List<SongRequestEntity> songs, String name) {
        SongIndex<SongRequestEntity> index = new SongIndex<>();
        songs.forEach(song -> addTo(index, song));
        return index.find(SongIndex.Key.of(name));
    }

    /** Adds {@code song} as {@link #sameSong} looks it up. */
    static void addTo(SongIndex<SongRequestEntity> index, SongRequestEntity song) {
        index.add(song, song.isChecked() ? SongIndex.Key.of(song.getSongName()) : SongIndex.Key.ofNameAlone(song.getSongName()));
    }

    /**
     * The advisory-lock key of a party's guest requests: "S2PR" and the code itself — each of its five characters by its place in
     * {@link CodeGenerator#CHARACTERS} (1–36, six bits: 30 bits in all), so two parties never share a key. The code's 32-bit hash
     * gave "AOXXX" and "B0XXX" one key, and two parties took turns for nothing (review 2026-10-14). A code of another shape (none
     * is made) gets its hash, with the top bit of the half set: apart from every packed code.
     */
    static long lockKey(String partyCode) {
        long packed = 0;
        boolean madeByTheApp = partyCode != null && !partyCode.isEmpty() && partyCode.length() <= CodeGenerator.CODE_LENGTH;
        for (int i = 0; madeByTheApp && i < partyCode.length(); i++) {
            int place = CodeGenerator.CHARACTERS.indexOf(partyCode.charAt(i));
            madeByTheApp = place >= 0;
            packed = (packed << 6) | (place + 1);
        }
        long half = madeByTheApp ? packed : 0x8000_0000L | (Objects.hashCode(partyCode) & 0x7FFF_FFFFL);
        return REQUESTS_LOCK_SPACE | half;
    }
}
