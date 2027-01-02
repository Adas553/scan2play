package com.scan2play.service;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.VibeType;
import com.scan2play.repository.SongRequestRepository;
import com.scan2play.util.AfterCommit;
import com.scan2play.util.SongNames;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.function.Consumer;

/**
 * Where one party ends and the next begins under the same code ("Zacznij nową imprezę"): a party's code is permanent — it is on the
 * posters —, so what one evening left behind would count at the next one. What goes: the DJ's "✓ Przyjmij" of the songs that no longer
 * wait, the songs played so far for the rules of no repeats, the guests' daily limit — and the waiting requests, if the DJ says so.
 * What stays: the code, the settings, the hosts' lists, the history and the summaries (each evening has its own).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class NewPartyService {

    private final PartySettingsCommandService settingsCommands;
    private final PartyScheduleService scheduleService;
    private final SongRequestRepository songRequestRepository;
    private final DjService djService;
    private final DeckSetService deckSetService;
    private final GuestRequestLimiter guestRequestLimiter;

    /** What the DJ said of the requests that wait: a list collected for this party, or what the last one left. */
    public enum Waiting {
        KEEP, TO_HISTORY
    }

    /**
     * What came of it. {@code started} false: requests wait and the DJ has not said what with them — nothing was changed.
     * {@code waiting}: how many requests waited, kept or moved.
     */
    public record Result(boolean started, long waiting) {
    }

    /** How many requests wait: the page asks about them only when there are any. */
    public long waiting(String partyCode) {
        return songRequestRepository.countWaiting(partyCode);
    }

    /**
     * Starts the next party, all of it or nothing. The requests that wait are never decided for the DJ: a list collected for days
     * before the party looks the same as one left by the last party, so without an answer ({@code choice} null) nothing happens.
     * Counted under the party's lock of the guests' requests: one that came after the page was opened is asked about too.
     */
    @Transactional
    public Result start(String partyCode, VibeType vibe, String vibeNote, Waiting choice) {
        songRequestRepository.lockRequests(SongRequestCommandService.lockKey(partyCode));   // before the party's row, as everywhere
        long waiting = songRequestRepository.countWaiting(partyCode);
        if (waiting > 0 && choice == null) {
            return new Result(false, waiting);
        }
        if (waiting > 0 && choice == Waiting.TO_HISTORY) {
            djService.clearQueue(partyCode);
        } else if (waiting > 0) {
            djService.keepWaiting(partyCode);   // the next night must not take the list the DJ has just kept
        }
        int forgotten = forgetAcceptedByTheDj(partyCode);
        deckSetService.repeatsCountedFrom(partyCode, Instant.now());
        settingsCommands.updateSettings(partyCode, s -> {
            s.setGlobalVibe(vibe);
            s.setVibeNote(vibeNote);
        });
        scheduleService.openUnlessPlanned(partyCode);
        AfterCommit.run(() -> guestRequestLimiter.resetParty(partyCode));
        log.info("Party [{}]: a new party started — vibe {}, {} waiting request(s) {}, {} earlier acceptance(s) by the DJ forgotten",
                partyCode, vibe, waiting, choice == Waiting.TO_HISTORY ? "moved to the history" : "kept", forgotten);
        return new Result(true, waiting);
    }

    /**
     * A change of the party's settings that may change its vibe (the genre, the DJ's note). When it does, the DJ's earlier
     * "✓ Przyjmij" no longer hold: they were said about another vibe. The songs that wait keep theirs — they are in the queue because
     * the DJ wants them there. A note put right — a comma, a capital letter, a space — says the same vibe.
     *
     * @return how many of them the change ended: the DJ is told, as the next guest may hear a no to a song the DJ has taken
     */
    @Transactional
    public int changeVibe(String partyCode, Consumer<PartySettingsEntity> change) {
        songRequestRepository.lockRequests(SongRequestCommandService.lockKey(partyCode));
        boolean[] changed = new boolean[1];
        settingsCommands.updateSettings(partyCode, s -> {
            VibeType vibe = s.getGlobalVibe();
            String words = SongNames.comparable(s.getVibeNote());
            change.accept(s);
            changed[0] = vibe != s.getGlobalVibe() || !words.equals(SongNames.comparable(s.getVibeNote()));
        });
        if (!changed[0]) {
            return 0;
        }
        int forgotten = forgetAcceptedByTheDj(partyCode);
        log.info("Party [{}]: the vibe changed — {} earlier acceptance(s) by the DJ forgotten", partyCode, forgotten);
        return forgotten;
    }

    private int forgetAcceptedByTheDj(String partyCode) {
        return songRequestRepository.forgetAcceptedByTheDj(partyCode, Instant.now().minus(SongEvaluationService.DJ_ACCEPTED_REMEMBERED));
    }
}
