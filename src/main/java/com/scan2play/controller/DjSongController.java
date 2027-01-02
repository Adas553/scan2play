package com.scan2play.controller;

import com.scan2play.entity.SongRequestEntity;
import com.scan2play.model.PlanFeature;
import com.scan2play.model.StaffPermission;
import com.scan2play.service.DjService;
import com.scan2play.service.PlanService;
import com.scan2play.service.SongRequestCommandService;
import com.scan2play.util.Times;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;

import static com.scan2play.controller.ViewAttributes.REDIRECT_DASHBOARD;

/**
 * Controller responsible for song queue actions performed by the DJ.
 * <p>
 * Every action works on the party the page names ({@code partyCode}; none: the default panel, a page of an older version) and
 * checks what the person may do there ({@link DjSessionHelper#require}, V32).
 * <p>
 * Handles:
 * <ul>
 *     <li>Adding a song the DJ was asked for at the booth</li>
 *     <li>Marking songs as played by the DJ (the DJ's program on the computer marks them by {@link DeviceApiController})</li>
 *     <li>Skipping a song, putting one back, clearing the queue</li>
 * </ul>
 * Dashboard views are handled by {@link DjDashboardController}.
 * Party settings are handled by {@link DjPartySettingsController}.
 */
@Controller
@RequestMapping("/dj")
@RequiredArgsConstructor
public class DjSongController {

    private final DjService djService;
    private final DjSessionHelper sessionHelper;
    private final PlanService planService;
    private final SongRequestCommandService songRequestCommandService;
    private final MessageSource messageSource;

    /**
     * Adds a song to the queue by hand ("Dodaj piosenkę", V44): a guest asked at the booth. For whom may work the queue; no AI,
     * no guest's limit ({@link SongRequestCommandService#addByTheDj}). Nothing typed: 400 — the page's field asks for a song first.
     *
     * @param song the song as typed or picked from the suggestions ("Artist – Title")
     * @return Redirects back to the dashboard.
     */
    @PostMapping("/dashboard/add-song")
    public String addSong(@RequestParam(defaultValue = "") String song, @RequestParam(required = false) String partyCode,
                          OAuth2AuthenticationToken authentication, HttpSession session) {
        String ownerPartyCode = sessionHelper.require(partyCode, StaffPermission.QUEUE, authentication, session).getPartyCode();
        if (song.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        songRequestCommandService.addByTheDj(ownerPartyCode, song);
        return REDIRECT_DASHBOARD;
    }

    /**
     * Marks a specific song request as "played".
     * Validates that the song belongs to the authenticated DJ's party (IDOR protection).
     *
     * @param id The ID of the song request to archive.
     * @return Redirects back to the dashboard.
     */
    @PostMapping("/dashboard/play")
    public String markAsPlayed(@RequestParam Long id, @RequestParam(required = false) String partyCode,
                               OAuth2AuthenticationToken authentication, HttpSession session) {
        String ownerPartyCode = sessionHelper.require(partyCode, StaffPermission.QUEUE, authentication, session).getPartyCode();
        djService.markSongAsPlayed(id, ownerPartyCode);
        return REDIRECT_DASHBOARD;
    }

    /**
     * Skips a waiting song request: it leaves the queue as rejected (a song the DJ does not have, or does not want now).
     * Validates that the song belongs to the authenticated DJ's party (IDOR protection).
     *
     * @param id The ID of the song request.
     * @return Redirects back to the dashboard.
     */
    @PostMapping("/dashboard/dismiss")
    public String dismiss(@RequestParam Long id, @RequestParam(required = false) String partyCode,
                          OAuth2AuthenticationToken authentication, HttpSession session) {
        String ownerPartyCode = sessionHelper.require(partyCode, StaffPermission.QUEUE, authentication, session).getPartyCode();
        djService.dismissSong(id, ownerPartyCode);
        return REDIRECT_DASHBOARD;
    }

    /**
     * Puts a request the DJ skipped or marked played back in the queue ("Cofnij" right after it, "↩ Przywróć" in the history), one the
     * app's cleanup cleared, or one the AI rejected into it ("✓ Przyjmij" there). Only the authenticated DJ's own party ({@link DjService#restoreSong}).
     *
     * @param id The ID of the song request.
     * @return Redirects back to the dashboard, where the standalone history page's form lands, with what became of the request as the
     *         panel's note.
     */
    @PostMapping("/dashboard/restore")
    public String restore(@RequestParam Long id, @RequestParam(required = false) String partyCode,
                          OAuth2AuthenticationToken authentication, HttpSession session, Locale locale) {
        String ownerPartyCode = sessionHelper.require(partyCode, StaffPermission.QUEUE, authentication, session).getPartyCode();
        whatBecameOf(djService.restoreSong(id, ownerPartyCode), locale).ifPresent(line -> sessionHelper.note(session, PanelLine.note(line)));
        return REDIRECT_DASHBOARD;
    }

    /**
     * {@link #restore} sent in the background (forms.js, {@code X-Requested-With: fetch}: the panel's History tab, "Cofnij"): the same
     * words as one line of text; 204 when there is nothing to put back.
     */
    @PostMapping(path = "/dashboard/restore", headers = "X-Requested-With=fetch")
    public ResponseEntity<String> restoreInPlace(@RequestParam Long id, @RequestParam(required = false) String partyCode,
                                                 OAuth2AuthenticationToken authentication, HttpSession session, Locale locale) {
        String ownerPartyCode = sessionHelper.require(partyCode, StaffPermission.QUEUE, authentication, session).getPartyCode();
        return whatBecameOf(djService.restoreSong(id, ownerPartyCode), locale).map(PanelLine::answer)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * "↩ Przywróć wszystkie" at a day of the history: what the app's cleanup cleared on it goes back into the queue
     * ({@link DjService#restoreCleared}), for whom may work the queue.
     *
     * @return to the dashboard, with how many went back as the panel's note
     */
    @PostMapping("/dashboard/restore-day")
    public String restoreDay(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day,
                             @RequestParam(required = false) String partyCode, OAuth2AuthenticationToken authentication, HttpSession session,
                             Locale locale) {
        sessionHelper.note(session, PanelLine.note(restoredDay(day, partyCode, authentication, session, locale)));
        return REDIRECT_DASHBOARD;
    }

    /** {@link #restoreDay} sent in the background (forms.js): the same words as one line of text. */
    @PostMapping(path = "/dashboard/restore-day", headers = "X-Requested-With=fetch")
    public ResponseEntity<String> restoreDayInPlace(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day,
                                                    @RequestParam(required = false) String partyCode,
                                                    OAuth2AuthenticationToken authentication, HttpSession session, Locale locale) {
        return PanelLine.answer(restoredDay(day, partyCode, authentication, session, locale));
    }

    /**
     * "Zostaw na kolejną dobę" in the line above the queue: what the next night would clear waits for one day more
     * ({@link DjService#keepWaiting}), for whom may work the queue.
     *
     * @return to the dashboard, with how many stay as the panel's note
     */
    @PostMapping("/dashboard/keep-queue")
    public String keepQueue(@RequestParam(required = false) String partyCode, OAuth2AuthenticationToken authentication, HttpSession session,
                            Locale locale) {
        sessionHelper.note(session, PanelLine.note(kept(partyCode, authentication, session, locale)));
        return REDIRECT_DASHBOARD;
    }

    /** {@link #keepQueue} sent in the background (forms.js): the same words as one line of text. */
    @PostMapping(path = "/dashboard/keep-queue", headers = "X-Requested-With=fetch")
    public ResponseEntity<String> keepQueueInPlace(@RequestParam(required = false) String partyCode, OAuth2AuthenticationToken authentication,
                                                   HttpSession session, Locale locale) {
        return PanelLine.answer(kept(partyCode, authentication, session, locale));
    }

    private String kept(String partyCode, OAuth2AuthenticationToken authentication, HttpSession session, Locale locale) {
        String ownerPartyCode = sessionHelper.require(partyCode, StaffPermission.QUEUE, authentication, session).getPartyCode();
        int kept = djService.keepWaiting(ownerPartyCode);
        // none: a page opened before the night's run, clicked after it — the requests it promised to keep are gone
        return kept == 0 ? messageSource.getMessage("dashboard.queue.clearing.kept.none", null, locale)
                : messageSource.getMessage("dashboard.queue.clearing.kept", new Object[]{kept}, locale);
    }

    private String restoredDay(LocalDate day, String partyCode, OAuth2AuthenticationToken authentication, HttpSession session, Locale locale) {
        String ownerPartyCode = sessionHelper.require(partyCode, StaffPermission.QUEUE, authentication, session).getPartyCode();
        // the days the history has: a request goes the night after its last day. A date far outside them fits no moment in time
        LocalDate today = LocalDate.now(Times.DISPLAY_ZONE);
        if (day.isAfter(today) || day.isBefore(today.minusDays(SongRequestEntity.MAX_AGE_DAYS + 1))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        DjService.RestoredDay done = djService.restoreCleared(ownerPartyCode, day);
        boolean allJoined = done.back() == 0 && done.joined() > 0;
        StringBuilder said = new StringBuilder(allJoined
                ? messageSource.getMessage("history.restore.all.joined.only", new Object[]{done.joined()}, locale)
                : messageSource.getMessage("history.restore.all.done", new Object[]{done.back()}, locale));
        if (done.joined() > 0 && !allJoined) {
            said.append(' ').append(messageSource.getMessage("history.restore.all.joined", new Object[]{done.joined()}, locale));
        }
        if (done.left() > 0) {
            said.append(' ').append(messageSource.getMessage("history.restore.all.left", new Object[]{done.left()}, locale));
        }
        return said.toString();
    }

    /**
     * What the DJ is told of a request put back: it is in the queue — the row leaves the history, which alone does not say where it
     * went —, or the same song waits already and how many votes the request brought to it. The song as the panel names it ("Wilki -
     * Baśka (#27)"). Empty when nothing was put back.
     */
    private Optional<String> whatBecameOf(DjService.Restored restored, Locale locale) {
        SongRequestEntity song = restored.song();
        if (song == null) {
            return Optional.empty();
        }
        String named = song.getSongName() + (song.getRequestNumber() == null ? "" : " (#" + song.getRequestNumber() + ")");
        if (restored.done()) {
            return Optional.of(messageSource.getMessage("history.restore.back", new Object[]{named}, locale));
        }
        return Optional.of(messageSource.getMessage(restored.votes() > 0 ? "history.restore.joined" : "history.restore.waits",
                new Object[]{named, restored.votes()}, locale));
    }

    /**
     * Counts a tip for a song ("💸", V28) — or takes one back ({@code add=false}) — at a song in the queue. The party
     * the form names, if the person may run its queue ({@link DjSessionHelper#require}); the song must be one of its
     * ({@link DjService#countTip}).
     *
     * @param id The ID of the song request.
     * @return Redirects back to the dashboard.
     */
    @PostMapping("/dashboard/tip-count")
    public String countTip(@RequestParam Long id, @RequestParam(defaultValue = "true") boolean add,
                           @RequestParam(required = false) String partyCode,
                           OAuth2AuthenticationToken authentication, HttpSession session) {
        String ownerPartyCode = planService.require(sessionHelper.require(partyCode, StaffPermission.TIPS, authentication, session),
                PlanFeature.TIPS).getPartyCode();
        djService.countTip(id, ownerPartyCode, add);
        return REDIRECT_DASHBOARD;
    }

    /**
     * Clears the DJ's queue: every waiting request leaves it as rejected (it stays in the history). The party the form
     * names, if the person may run its queue ({@link DjSessionHelper#require}).
     *
     * @return Redirects back to the dashboard.
     */
    @PostMapping("/dashboard/clear-queue")
    public String clearQueue(@RequestParam(required = false) String partyCode, OAuth2AuthenticationToken authentication,
                             HttpSession session) {
        String ownerPartyCode = sessionHelper.require(partyCode, StaffPermission.CLEAR_QUEUE, authentication, session).getPartyCode();
        djService.clearQueue(ownerPartyCode);
        return REDIRECT_DASHBOARD;
    }

    /**
     * Clears the DJ's history: the requests that played or were rejected are deleted ({@link DjService#clearHistory}). The party the
     * form names, if the person may run its queue ({@link DjSessionHelper#require}).
     *
     * @return Redirects to the standalone history page (the dashboard's History tab sends it in the background and reloads the tab).
     */
    @PostMapping("/dashboard/clear-history")
    public String clearHistory(@RequestParam(required = false) String partyCode, OAuth2AuthenticationToken authentication,
                             HttpSession session) {
        // the owner alone (V30): the staff work the queue, the history is the owner's record of the evenings
        String ownerPartyCode = sessionHelper.requireOwner(partyCode, authentication, session).getPartyCode();
        djService.clearHistory(ownerPartyCode);
        return "redirect:/dj/history-view?party=" + ownerPartyCode;
    }
}

