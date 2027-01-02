package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.PlanFeature;
import com.scan2play.model.StaffPermission;
import com.scan2play.service.BingoService;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.PlanService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Optional;

import static com.scan2play.controller.ViewAttributes.*;

/**
 * The DJ's page of "Bingo muzyczne" (V88, Pro; whoever has the permission POLLS — the guests' games): the list of artists — the last
 * game's again, the party's earlier lists, the library's artists to add —, "Zacznij grę"; the game running with each artist's state
 * (🎧 the program, 🙋 a request, ✔ the DJ's own tick — and "✔ Zagrane" for one the program did not send), the winners' codes with
 * "✔ Wydane", "Zakończ grę"; the party's earlier games. A full page load after each form, the page back where it was
 * (scroll-restore.js); the running game's part fetched again every few seconds (bingo.js).
 * <p>
 * Without Pro the page offers it: no game is started; a game started before may still be ended, handed over and deleted.
 */
@Controller
@RequestMapping("/dj/bingo")
@RequiredArgsConstructor
@Slf4j
public class DjBingoController {

    private final BingoService bingoService;
    private final DjSessionHelper sessionHelper;
    private final PlanService planService;

    @GetMapping
    public String page(@RequestParam(required = false) String party, Model model, OAuth2AuthenticationToken authentication,
                       HttpSession session) {
        PartyStaffService.Access access = sessionHelper.access(party, authentication, session);
        PartySettingsEntity settings = sessionHelper.require(access.party().getPartyCode(), StaffPermission.POLLS, authentication, session);
        String partyCode = settings.getPartyCode();
        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(IS_ACTIVE, settings.isActive());
        model.addAttribute(IS_OWNER, access.owner());
        model.addAttribute(ACCESS, access);
        model.addAttribute(PARTY_NAME, PartyStaffService.nameOf(settings));
        model.addAttribute(PLAN, planService.view(settings, access.owner()));
        List<BingoService.Game> games = bingoService.gamesOf(partyCode);
        model.addAttribute(BINGO_GAMES, games);
        model.addAttribute(BINGO_WIN_COUNTS, bingoService.winCounts(partyCode));
        // the game running — or the one ended a moment ago: its winners come up with their codes after the end
        addRunning(model, games.stream().filter(BingoService::shownNow).findFirst());
        // the list to start from: the last game's (a party is kept from week to week, its DJ plays the same artists)
        model.addAttribute(BINGO_LIST, games.isEmpty() ? "" : String.join("\n", games.getFirst().artists()));
        model.addAttribute(BINGO_LIBRARY, bingoService.libraryArtists(partyCode));
        model.addAttribute(BINGO_MIN, BingoService.MIN_ARTISTS);
        model.addAttribute(BINGO_MAX, BingoService.MAX_ARTISTS);
        model.addAttribute(BINGO_ARTIST_MAX, BingoService.ARTIST_MAX);
        model.addAttribute(BINGO_GAME_MAX, BingoService.MAX_GAMES);
        return "bingo";
    }

    /** The running game's part alone (the fragment {@code fragments/bingo-live :: bingoLive}), fetched again by the page every few seconds. */
    @GetMapping("/{id}/live")
    public String live(@PathVariable long id, @RequestParam String party, Model model, OAuth2AuthenticationToken authentication,
                       HttpSession session) {
        PartySettingsEntity settings = sessionHelper.require(party, StaffPermission.POLLS, authentication, session);
        BingoService.Game game = bingoService.game(settings.getPartyCode(), id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute(PARTY_CODE, settings.getPartyCode());
        addRunning(model, Optional.of(game));
        return "fragments/bingo-live :: bingoLive";
    }

    private void addRunning(Model model, Optional<BingoService.Game> running) {
        running.ifPresent(game -> {
            model.addAttribute(BINGO_RUNNING, game);
            model.addAttribute(BINGO_PLAYS, bingoService.plays(game));
            model.addAttribute(BINGO_WINS, bingoService.wins(game.id()));
        });
    }

    /** "Zacznij grę": a new game of the artists typed, one a line; the one running before ends. Pro. */
    @PostMapping("/start")
    public String start(@RequestParam String partyCode, @RequestParam(required = false) String artists,
                        OAuth2AuthenticationToken authentication, HttpSession session, RedirectAttributes redirectAttributes) {
        planService.require(sessionHelper.require(partyCode, StaffPermission.POLLS, authentication, session), PlanFeature.BINGO);
        List<String> kept = BingoService.tidyArtists(artists);
        if (kept == null) {
            done(redirectAttributes, "invalid");
            // as the server counted them: repeats by the queue's keys ("The Beatles" / "Beatles") count once, the page's count does not
            int counted = BingoService.distinctArtists(artists).size();
            redirectAttributes.addFlashAttribute(BINGO_DONE_COUNT, counted);
            log.info("Party [{}]: bingo not started — {} different artist(s) in the list, {} to {} needed", partyCode, counted,
                    BingoService.MIN_ARTISTS, BingoService.MAX_ARTISTS);
            return back(partyCode);
        }
        switch (bingoService.start(partyCode, kept)) {
            case STARTED -> done(redirectAttributes, "started");
            case TOO_MANY -> {
                done(redirectAttributes, "too_many");
                log.info("Party [{}]: bingo not started — the party has its {} games already", partyCode, BingoService.MAX_GAMES);
            }
            case NO_PARTY -> throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return back(partyCode);
    }

    /** "Zakończ grę": no more fields ticked, no more winners. Any plan. */
    @PostMapping("/{id}/end")
    public String end(@PathVariable long id, @RequestParam String partyCode, OAuth2AuthenticationToken authentication,
                      HttpSession session, RedirectAttributes redirectAttributes) {
        sessionHelper.require(partyCode, StaffPermission.POLLS, authentication, session);
        found(bingoService.end(partyCode, id));
        done(redirectAttributes, "ended");
        return back(partyCode);
    }

    /**
     * "✔ Zagrane" on an artist of the list ({@code on=true}), or "Cofnij" — the DJ's own tick for a song the program did not send.
     * Any plan, as ending: it starts nothing.
     */
    @PostMapping("/{id}/mark")
    public String mark(@PathVariable long id, @RequestParam String partyCode, @RequestParam int cell, @RequestParam boolean on,
                       OAuth2AuthenticationToken authentication, HttpSession session, RedirectAttributes redirectAttributes) {
        sessionHelper.require(partyCode, StaffPermission.POLLS, authentication, session);
        if (!bingoService.mark(partyCode, id, cell, on)) {
            done(redirectAttributes, "not_running");
        }
        return back(partyCode);
    }

    /** "✔ Wydane": the prize of that code handed over — the TV shows the code no more. Any plan. */
    @PostMapping("/{id}/give")
    public String give(@PathVariable long id, @RequestParam String partyCode, @RequestParam String code,
                       OAuth2AuthenticationToken authentication, HttpSession session, RedirectAttributes redirectAttributes) {
        sessionHelper.require(partyCode, StaffPermission.POLLS, authentication, session);
        done(redirectAttributes, bingoService.give(partyCode, id, code) ? "given" : "no_code");
        return back(partyCode);
    }

    /** "Usuń": the game with its cards, at once. Any plan. */
    @PostMapping("/{id}/delete")
    public String delete(@PathVariable long id, @RequestParam String partyCode, OAuth2AuthenticationToken authentication,
                         HttpSession session, RedirectAttributes redirectAttributes) {
        sessionHelper.require(partyCode, StaffPermission.POLLS, authentication, session);
        found(bingoService.delete(partyCode, id));
        log.info("Party [{}]: bingo {} deleted", partyCode, id);
        done(redirectAttributes, "deleted");
        return back(partyCode);
    }

    private static void found(boolean changed) {
        if (!changed) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    private static void done(RedirectAttributes redirectAttributes, String key) {
        redirectAttributes.addFlashAttribute(BINGO_DONE, key);
    }

    private static String back(String partyCode) {
        return "redirect:/dj/bingo?party=" + partyCode;
    }
}
