package com.scan2play.service;

import com.scan2play.util.AfterCommit;
import com.scan2play.entity.SongRequestDedicationEntity;
import com.scan2play.entity.SongRequestEntity;
import com.scan2play.repository.SongRequestDedicationRepository;
import com.scan2play.repository.SongRequestRepository;
import com.scan2play.util.LibraryKey;
import com.scan2play.util.SongNames;
import com.scan2play.util.Times;
import com.scan2play.util.YouTubeSearchLinks;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Service responsible for song queue management and direct song actions.
 * <p>
 * Key responsibilities:
 * <ul>
 *     <li>Queue queries (Dashboard, History, Public)</li>
 *     <li>Song status changes (mark as played, skip, clear)</li>
 * </ul>
 * <p>
 * AI evaluation is handled by {@link SongEvaluationService}.
 * Party settings are managed by {@link PartySettingsCommandService}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DjService {

    public static final String DECISION_ACCEPTED = "accepted";
    public static final String DECISION_REJECTED = "rejected";
    public static final String DECISION_PLAYED = "played";

    /** The cache of a party's waiting requests, by party code (AppConfig: 3 s); evicted after a song leaves the queue. */
    public static final String QUEUE_CACHE = "dashboardQueue";

    private final SongRequestRepository songRequestRepository;
    private final SongRequestDedicationRepository dedicationRepository;
    private final CacheManager cacheManager;
    private final DjLibraryService libraryService;
    /** The night's set (V83): after "Wyczyść historię" only what plays later is "Już leciało". */
    private final DeckSetService deckSetService;

    // ---- Queue Queries ----

    /**
     * Computes a lightweight fingerprint of the active queue.
     * Part of the version the panel's poll compares (a 204 when nothing changed) — avoids full DB fetch
     * and Thymeleaf rendering when the queue hasn't changed between polls.
     *
     * @param partyCode The unique code of the party.
     * @return A fingerprint string (count, max id, a hash of the rows — see the repository).
     */
    public String getQueueFingerprint(String partyCode) {
        String raw = songRequestRepository.computeFingerprint(partyCode, List.of(DECISION_ACCEPTED));
        return raw != null ? raw : "0-0-0";
    }

    /**
     * Returns the accepted songs (waiting in queue) in FIFO order: {@link #getWaiting} through a 3 s cache, for the pages that do not
     * have to show a change at once. The panel shows a part of a very long one ({@link PanelQueue}).
     *
     * @param partyCode The unique code of the party.
     * @return List of accepted song requests (max {@value SongRequestCommandService#QUEUE_READ}), oldest first.
     */
    @Cacheable(value = QUEUE_CACHE, key = "#partyCode")
    public List<SongRequestEntity> getDashboardQueue(String partyCode) {
        return getWaiting(partyCode);
    }

    /**
     * The party's waiting requests, the oldest first, read now — not through the 3 s cache of {@link #getDashboardQueue}. The DJ's poll renders
     * from it when the queue's fingerprint changed (review 2026-10-14 K1): the cache, filled by a guest's page a moment before a
     * new request committed, gave the old list under the new version, and every later poll was a 204 over it. Read after the
     * fingerprint, so the list is never older than the version it is sent with.
     */
    public List<SongRequestEntity> getWaiting(String partyCode) {
        return songRequestRepository.findNewestWaiting(partyCode, PageRequest.of(0, SongRequestCommandService.QUEUE_READ)).reversed();
    }

    /** How many of a song's dedications the queue shows: the newest; "+N" says how many more there are. */
    static final int DEDICATIONS_SHOWN = 3;

    /**
     * The newest {@value #DEDICATIONS_SHOWN} dedications of each of the songs (V38), by the song's id, the oldest of them first. No
     * query when none of the songs has one ({@code dedications} on the row) — the queue of most parties.
     */
    public Map<Long, List<SongRequestDedicationEntity>> dedicationsOf(List<SongRequestEntity> songs) {
        List<Long> ids = songs.stream().filter(song -> song.getDedications() > 0).map(SongRequestEntity::getId).toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        return dedicationRepository.findNewest(ids, DEDICATIONS_SHOWN).stream()
                .collect(Collectors.groupingBy(SongRequestDedicationEntity::getSongRequestId, LinkedHashMap::new, Collectors.toList()));
    }

    /** The party's library (V41) as the settings show it, and its part of the version the panel's poll compares; empty when it has none. */
    public Optional<DjLibraryService.Info> libraryOf(String partyCode) {
        return libraryService.info(partyCode);
    }

    /**
     * For each of the songs, by its id: "✓", "?" or "✗" by the party's library (V41, V42; {@link LibraryKey#markIn}), with the tempo
     * and the key of the DJ's track (V57). One lookup for all of them (the panel shows a bounded part of the queue); none, and no marks, when the
     * party has no library.
     */
    public Map<Long, DjLibraryService.Match> libraryMarksOf(String partyCode, List<SongRequestEntity> songs) {
        if (songs.isEmpty() || libraryService.info(partyCode).isEmpty()) {
            return Map.of();
        }
        Map<Long, LibraryKey> keys = new LinkedHashMap<>();
        songs.forEach(song -> keys.put(song.getId(), LibraryKey.of(song.getSongName())));
        Map<LibraryKey, DjLibraryService.Match> found = libraryService.matches(partyCode, new HashSet<>(keys.values()));
        Map<Long, DjLibraryService.Match> marks = new LinkedHashMap<>();
        keys.forEach((id, key) -> marks.put(id, found.getOrDefault(key, DjLibraryService.Match.MISSING)));
        return marks;
    }

    // ---- Song Actions ----

    /**
     * Marks a waiting song request as "played" — the moment it happened recorded, kept when it is set already, so a second
     * confirmation does not move a song in the history. One conditional {@code UPDATE} ({@link SongRequestRepository#markPlayed}):
     * only the given party's request (IDOR protection), and only one that waits or has played — a window with an old list cannot
     * play a request skipped, cleared or rejected meanwhile.
     *
     * @param id             The ID of the song request.
     * @param ownerPartyCode The partyCode of the authenticated DJ (from session).
     * @return whether the request is played now (false: not the party's, gone, or no longer waiting)
     */
    @Transactional
    public boolean markSongAsPlayed(Long id, String ownerPartyCode) {
        if (songRequestRepository.markPlayed(id, ownerPartyCode, Instant.now()) > 0) {
            evictDashboardQueueAfterCommit(ownerPartyCode);
            log.info("Marked song ID={} as PLAYED for party {}", id, ownerPartyCode);
            return true;
        }
        log.warn("Not marked played: DJ party {} asked for song {} (not theirs, gone, or no longer waiting)", ownerPartyCode, id);
        return false;
    }

    /**
     * The DJ skips a waiting request (a song they do not have, or do not want to play now): it leaves the queue as rejected, with
     * {@code skippedAt} set and the AI's comment kept, and shows in the history's rejected requests as skipped by the DJ. Only a waiting (accepted) request;
     * one that played stays played. One conditional {@code UPDATE} ({@link SongRequestRepository#skip}), as "Zagrane": only the given
     * party's request (IDOR protection), only while it waits — read and saved, a "Zagrane" in another window that committed in between
     * was turned into a skip (review 2026-10-14, {@code SongRequestVotesIT.pominRightAfterZagrane_leavesTheSongPlayed}).
     *
     * @param id             The ID of the song request.
     * @param ownerPartyCode The partyCode of the authenticated DJ (from session).
     */
    @Transactional
    public void dismissSong(Long id, String ownerPartyCode) {
        // the AI's comment stays: a restore gives the request back with it
        if (songRequestRepository.skip(id, ownerPartyCode, Instant.now()) > 0) {
            evictDashboardQueueAfterCommit(ownerPartyCode);
            log.info("Song ID={} skipped by the DJ of party {}", id, ownerPartyCode);
        } else {
            log.warn("Not skipped: DJ party {} asked for song {} (not theirs, gone, or no longer waiting)", ownerPartyCode, id);
        }
    }

    /**
     * Undoes a skip or a "Zagrane" ("Cofnij" right after it, "↩ Przywróć" in the history — at any time, the owner 2026-10-10): the
     * request waits in the queue again, in its old place (by its request time), with its votes, the guest's words and its tips. A skip
     * no longer keeps the song out of the queue; a "Zagrane" by mistake no longer counts as played — the AI's duplicate rule ("już
     * leciała") reads only the played ones, so the guests may ask for it again.
     * <p>
     * A request the AI rejected goes into the queue the same way ("✓ Przyjmij" in the history: the DJ decides, not the AI), with what an
     * accepted one has: the party's next number, its "Podejrzyj" link. The AI's comment goes: it says no, and the next guest to ask for
     * the song would hear it beside a yes. So does one the app's cleanup cleared; not one the DJ cleared with the queue, and only the DJ's own.
     * <p>
     * Under the party's lock of the guests' requests ({@code SongRequestCommandService}): when the same song waits in the queue
     * already (asked for again meanwhile), no second row — a request the night cleared or the AI rejected joins it, votes and all
     * ({@link #join}); a skip or a "Zagrane" changes nothing: the DJ has dealt with those votes.
     *
     * @return whether the request went back to the queue, and if not, the same song that waits there already
     */
    @Transactional
    public Restored restoreSong(Long id, String ownerPartyCode) {
        songRequestRepository.lockRequests(SongRequestCommandService.lockKey(ownerPartyCode));
        SongRequestEntity song = songRequestRepository.findById(id).orElse(null);
        if (song == null || !song.getPartyCode().equals(ownerPartyCode)) {
            log.warn("Restore refused: DJ party {} asked for song {} (not theirs, or gone)", ownerPartyCode, id);
            return Restored.NOT;
        }
        boolean skipped = DECISION_REJECTED.equals(song.getDecision()) && song.getSkippedAt() != null;
        boolean refusedByTheAi = DECISION_REJECTED.equals(song.getDecision()) && !skipped && song.getClearedAt() == null;
        boolean clearedByTheApp = DECISION_REJECTED.equals(song.getDecision()) && !skipped && song.isClearedByApp();
        if (!skipped && !refusedByTheAi && !clearedByTheApp && !DECISION_PLAYED.equals(song.getDecision())) {
            return Restored.NOT;
        }
        Optional<SongRequestEntity> waiting = SongRequestCommandService.sameSong(getWaiting(ownerPartyCode), song.getSongName());
        if (waiting.isPresent()) {
            SongRequestEntity there = waiting.get();
            if ((clearedByTheApp || refusedByTheAi) && join(there, song, refusedByTheAi ? Instant.now() : song.getDjAcceptedAt())) {
                evictDashboardQueueAfterCommit(ownerPartyCode);
                log.info("Party [{}]: '{}' (ID={}, {} vote(s)) joined the same song that waits, ID={}", ownerPartyCode, song.getSongName(), id,
                        song.getVotes(), there.getId());
                return new Restored(false, there, song.getVotes());
            }
            log.info("Party [{}]: '{}' not restored — the same song waits already", ownerPartyCode, song.getSongName());
            return new Restored(false, there, 0);
        }
        song.setDecision(DECISION_ACCEPTED);
        song.setSkippedAt(null);   // with the AI's comment, as before the skip
        song.setPlayedAt(null);    // …or the "Zagrane"
        song.setClearedAt(null);   // …or the app's cleanup
        song.setClearedByApp(false);
        song.setRestoredAt(Instant.now());
        if (refusedByTheAi) {
            log.info("Party [{}]: the DJ takes '{}' the AI rejected ({})", ownerPartyCode, song.getSongName(), song.getRejectReason());
            song.setDjAcceptedAt(Instant.now());
            song.setRejectReason(null);
            song.setDjComment(null);
            song.setTrackUrl(YouTubeSearchLinks.forQuery(SongNames.sharesNoWord(song.getGuestText(), song.getSongName())
                    ? song.getGuestText() : song.getSongName()));
            Integer number = songRequestRepository.nextRequestNumber(ownerPartyCode);
            song.setRequestNumber(number != null ? number : songRequestRepository.maxRequestNumber(ownerPartyCode) + 1);
        }
        songRequestRepository.save(song);
        evictDashboardQueueAfterCommit(ownerPartyCode);
        log.info("Song ID={} ({}) restored to the queue by the DJ of party {}", id,
                skipped ? "skipped" : refusedByTheAi ? "rejected by the AI" : clearedByTheApp ? "cleared by the app" : "played", ownerPartyCode);
        return new Restored(true, song, 0);
    }

    /**
     * What {@link #restoreSong} did: the request waits in the queue again ({@code done}), or not. {@code song}: that request, or the same
     * song that waited already — the DJ is told which, as it may be there by another of its names —, null when there is neither;
     * {@code votes}: how many the request brought to the song that waited, 0 when nothing changed.
     */
    public record Restored(boolean done, SongRequestEntity song, int votes) {

        static final Restored NOT = new Restored(false, null, 0);
    }

    /**
     * {@code gone}, a request from the history for a song that waits, joins the waiting one: its votes, tips, dedications and version go
     * to that row, and its own is deleted — left in the history, a second "↩ Przywróć" would add the votes again and the summary would
     * count them twice.
     *
     * @return false when the song has just left the queue: nothing changed
     */
    private boolean join(SongRequestEntity waiting, SongRequestEntity gone, Instant djAcceptedAt) {
        // the wishes of one event put into the queue on two evenings are the same guests: as many votes as guests, not twice
        int votes = waiting.isFromWishes() && gone.isFromWishes() ? Math.max(0, gone.getVotes() - waiting.getVotes()) : gone.getVotes();
        if (songRequestRepository.joinWaiting(waiting.getId(), votes, gone.getTips(), gone.getDedications(), djAcceptedAt) == 0) {
            return false;
        }
        waiting.setVotes(waiting.getVotes() + votes);   // detached by the update: for the next one that joins it
        boolean named = SongRequestCommandService.addVersion(waiting, gone.getSongName());
        for (String version : gone.otherVersionNames()) {
            named |= SongRequestCommandService.addVersion(waiting, version);
        }
        if (named) {
            songRequestRepository.setOtherVersions(waiting.getId(), waiting.getOtherVersions());
        }
        if (gone.getDedications() > 0) {
            dedicationRepository.moveTo(waiting.getId(), gone.getId());
        }
        songRequestRepository.deleteById(gone.getId());
        return true;
    }

    /**
     * Puts back into the queue all that the app's cleanup cleared on {@code day} (Polish time; the history's day, which has one night's
     * run under one heading): each as {@link #restoreSong} does, the most wanted first — one whose song waits already joins it. What the
     * queue has no room for stays in the history: past {@value SongRequestCommandService#QUEUE_READ} a request finds no match.
     */
    @Transactional
    public RestoredDay restoreCleared(String ownerPartyCode, LocalDate day) {
        songRequestRepository.lockRequests(SongRequestCommandService.lockKey(ownerPartyCode));
        Page<SongRequestEntity> cleared = songRequestRepository.findClearedByTheApp(ownerPartyCode,
                day.atStartOfDay(Times.DISPLAY_ZONE).toInstant(), day.plusDays(1).atStartOfDay(Times.DISPLAY_ZONE).toInstant(),
                PageRequest.of(0, SongRequestCommandService.QUEUE_READ));
        List<SongRequestEntity> waiting = getWaiting(ownerPartyCode);
        SongIndex<SongRequestEntity> queue = new SongIndex<>();
        waiting.forEach(song -> SongRequestCommandService.addTo(queue, song));
        List<Long> back = new ArrayList<>();
        Map<SongRequestEntity, SongRequestEntity> joining = new LinkedHashMap<>();
        for (SongRequestEntity song : cleared) {
            Optional<SongRequestEntity> there = queue.find(SongIndex.Key.of(song.getSongName()));
            if (there.isPresent()) {
                joining.put(song, there.get());
            } else if (waiting.size() + back.size() < SongRequestCommandService.QUEUE_READ) {
                SongRequestCommandService.addTo(queue, song);
                back.add(song.getId());
            }
        }
        if (!back.isEmpty()) {
            songRequestRepository.restoreCleared(back, Instant.now());
        }
        int joined = 0;   // after the others are back: one may join a song of the same night
        for (Map.Entry<SongRequestEntity, SongRequestEntity> pair : joining.entrySet()) {
            joined += join(pair.getValue(), pair.getKey(), pair.getKey().getDjAcceptedAt()) ? 1 : 0;
        }
        if (!back.isEmpty() || joined > 0) {
            evictDashboardQueueAfterCommit(ownerPartyCode);
        }
        log.info("Party [{}]: {} of {} request(s) the app cleared on {} restored to the queue by the DJ, {} joined a song that waits",
                ownerPartyCode, back.size(), cleared.getTotalElements(), day, joined);
        return new RestoredDay(back.size(), joined, cleared.getTotalElements() - back.size() - joined);
    }

    /**
     * What {@link #restoreCleared} did: how many wait in the queue again, how many joined a song that waited already, and how many stayed in
     * the history.
     */
    public record RestoredDay(int back, int joined, long left) {
    }

    /**
     * "Zostaw na kolejną dobę" above the queue: what the next night would clear waits for one day more, as if put back now. The night after
     * takes it, unless the DJ says so again: a list forgotten still ends.
     *
     * @return how many requests stay
     */
    @Transactional
    public int keepWaiting(String ownerPartyCode) {
        songRequestRepository.lockRequests(SongRequestCommandService.lockKey(ownerPartyCode));
        Instant now = Instant.now();
        int kept = songRequestRepository.keepWaiting(ownerPartyCode, QueueClearing.cutoff(now), now);
        evictDashboardQueueAfterCommit(ownerPartyCode);
        log.info("Party [{}]: the DJ keeps {} waiting request(s) for another day", ownerPartyCode, kept);
        return kept;
    }

    /** How long the panel says what a night took off the queue: a DJ collecting songs does not open it every day. */
    static final Duration CLEARED_TOLD = Duration.ofDays(3);

    /** A night the app's cleanup took requests off the queue: when, and how many of that day's can still be put back. */
    public record ClearedNight(Instant at, long requests) {
    }

    /**
     * The latest such night within {@link #CLEARED_TOLD}, for the line above the queue; empty when nothing of it is left to put back.
     *
     * @param partySince since when the party is this one ({@code historyClearedAt}; null: always): a night before "Zacznij nową
     *                   imprezę" took the last party's requests, and one tap on the line would bring them to this one. The history
     *                   still has them.
     */
    @Transactional(readOnly = true)
    public Optional<ClearedNight> lastCleared(String partyCode, Instant partySince) {
        Instant told = Instant.now().minus(CLEARED_TOLD);
        Instant since = partySince != null && partySince.isAfter(told) ? partySince : told;
        List<SongRequestRepository.ClearedRun> runs = songRequestRepository.countClearedByTheApp(partyCode);
        return runs.stream().map(SongRequestRepository.ClearedRun::getClearedAt).filter(at -> at.isAfter(since)).max(Comparator.naturalOrder())
                .map(latest -> new ClearedNight(latest, runs.stream()
                        .filter(run -> Times.dayKey(run.getClearedAt()).equals(Times.dayKey(latest)))   // "↩ Przywróć" takes the whole day
                        .mapToLong(SongRequestRepository.ClearedRun::getRequests).sum()));
    }

    /**
     * The DJ counts a tip for a song ("💸", V28: a payment titled with the song's number came in) or takes one back ({@code add}
     * false) — one atomic {@code UPDATE}, only the DJ's own song with a number, never below 0. The queue's cache goes, so every
     * window of the DJ shows the new count with its next poll.
     *
     * @return whether the count changed
     */
    @Transactional
    public boolean countTip(Long id, String ownerPartyCode, boolean add) {
        int changed = add ? songRequestRepository.addTip(id, ownerPartyCode) : songRequestRepository.removeTip(id, ownerPartyCode);
        if (changed > 0) {
            evictDashboardQueueAfterCommit(ownerPartyCode);
            log.info("Party [{}]: the DJ {} a tip for song ID={}", ownerPartyCode, add ? "counted" : "took back", id);
        } else {
            log.warn("Tip not counted: DJ party {} asked for song {} (not theirs, no number, or no tip to take back)",
                    ownerPartyCode, id);
        }
        return changed > 0;
    }

    /**
     * The DJ clears the queue ("Wyczyść kolejkę"): every waiting request leaves it as rejected, with {@code clearedAt} set and the
     * AI's comment kept, and shows in the history's rejected requests as cleared by the DJ — in the page's language (V25; the fixed
     * English note "Cleared by the DJ 🧹" it wrote over the AI's comment before is gone, as the skips' notes went with V23). Unlike a
     * skip, the song may be asked for again at once. Songs that played stay played; the one playing now has been confirmed played already.
     * <p>
     * Under the party's lock of the guests' requests: this and "Dodaj życzenia do kolejki" write the same rows, each in an order of its
     * own, and without the lock the two at once were a deadlock that failed one of them.
     *
     * @param ownerPartyCode the partyCode of the authenticated DJ (from the session) — only their own queue
     * @return number of requests taken out of the queue
     */
    @Transactional
    public int clearQueue(String ownerPartyCode) {
        songRequestRepository.lockRequests(SongRequestCommandService.lockKey(ownerPartyCode));
        int cleared = songRequestRepository.rejectWaiting(ownerPartyCode, Instant.now());
        evictDashboardQueueAfterCommit(ownerPartyCode);
        log.info("Party [{}]: the DJ cleared the queue — {} waiting request(s) rejected", ownerPartyCode, cleared);
        return cleared;
    }

    /**
     * The DJ clears the history ("Wyczyść historię" — a weekend's guests' words should not stay on the list): the party's requests
     * that played or were rejected are deleted. The waiting ones stay, and so do the ones the DJ skipped within
     * {@link SongRequestCommandService#SKIP_REMEMBERED} — deleting them would let the song back into the queue. The AI's duplicate
     * rule reads the songs that played, so after this it no longer knows what played before — and "Już leciało" of the night's set
     * looks only at the songs played after it ({@link DeckSetService#repeatsCountedFrom}); the set itself stays for the summary.
     * <p>
     * Under the party's lock of the guests' requests, as {@link #restoreSong}: a skip put back at the same moment is either
     * back in the queue or deleted, never half of each.
     *
     * @param ownerPartyCode the partyCode of the authenticated DJ (from the session) — only their own history
     * @return number of deleted requests
     */
    @Transactional
    public int clearHistory(String ownerPartyCode) {
        songRequestRepository.lockRequests(SongRequestCommandService.lockKey(ownerPartyCode));
        int deleted = songRequestRepository.deleteHistory(ownerPartyCode,
                Instant.now().minus(SongRequestCommandService.SKIP_REMEMBERED));
        // the songs' numbers start again from the highest one left — #1 with the queue empty (the owner, 2026-10-08)
        songRequestRepository.resetRequestCounter(ownerPartyCode);
        deckSetService.repeatsCountedFrom(ownerPartyCode, Instant.now());
        log.info("Party [{}]: the DJ cleared the history — {} request(s) deleted", ownerPartyCode, deleted);
        return deleted;
    }

    /**
     * The party's waiting requests changed outside this class (a guest's request or 👍): read them again, not from the 3 s cache —
     * after the commit, when there is a transaction.
     */
    public void refreshQueue(String partyCode) {
        evictDashboardQueueAfterCommit(partyCode);
    }

    /**
     * A song that has played (or was skipped) leaves the queue at once, not when the 3 s cache of {@link #getDashboardQueue}
     * expires: the dashboard asks for the queue right after the click. After the commit, not
     * before: a request that read the queue while this transaction was still open would put the old list back. Without a
     * transaction the cache is evicted at once.
     */
    private void evictDashboardQueueAfterCommit(String partyCode) {
        AfterCommit.run(() -> {
            Cache cache = cacheManager.getCache(QUEUE_CACHE);
            if (cache != null) cache.evict(partyCode);
        });
    }
}
