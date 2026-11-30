package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.PlanFeature;
import com.scan2play.service.BingoService;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.PlanService;
import com.scan2play.service.PollService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

import java.util.Optional;

import static com.scan2play.controller.ViewAttributes.*;

/**
 * What a guest's page and the TV show of "Bingo muzyczne" (V88): the game running — or ended a moment ago —, the guest's card of it
 * (drawn at their first look while it runs), and on the TV the winners' codes. Nothing without the plan's {@link PlanFeature#BINGO}.
 */
@Component
@RequiredArgsConstructor
class BingoView {

    private final BingoService bingoService;
    private final PlanService planService;
    private final GuestRequestLimiter guestRequestLimiter;

    /**
     * For a guest's page ({@code request}: their session, if they have one). A running game makes the session the card is drawn from
     * — before the page is drawn, as a question to answer does (CLAUDE.md "Mind" 1). A new card spends the address's limit; refused,
     * the page shows none until a later look.
     */
    void addForGuest(Model model, PartySettingsEntity settings, HttpServletRequest request) {
        addForGuest(model, settings, request, true);
    }

    /**
     * As {@link #addForGuest(Model, PartySettingsEntity, HttpServletRequest)}; {@code makeSession} false: the card alone, fetched again
     * by guest-bingo.js from a page that made the session already — a request without the cookie makes neither a session nor a card.
     */
    void addForGuest(Model model, PartySettingsEntity settings, HttpServletRequest request, boolean makeSession) {
        boolean on = planService.allows(settings, PlanFeature.BINGO);
        model.addAttribute(BINGO_ON, on);
        if (!on) {
            return;
        }
        Optional<BingoService.Game> shown = bingoService.shown(settings.getPartyCode());
        if (shown.isEmpty()) {
            return;
        }
        BingoService.Game game = shown.get();
        HttpSession session = game.running() && makeSession ? request.getSession() : request.getSession(false);
        if (session == null) {
            return;
        }
        String voter = PollService.voterOf(session);
        boolean make = game.running() && (bingoService.hasCard(game, voter) || guestRequestLimiter.tryAcquireBingoCard(
                guestRequestLimiter.clientIp(request), settings.getPartyCode()).isEmpty());
        bingoService.card(game, voter, make).ifPresent(card -> {
            model.addAttribute(BINGO_GAME, game);
            model.addAttribute(BINGO_CARD, card);
            if (card.won()) {
                model.addAttribute(BINGO_OPEN, true);
            }
            if (card.swapsLeft() > 0 && game.running() && !card.won()) {
                // an artist played already will hardly play again: a swap for them is a swap lost (the plays are kept in memory anyway)
                model.addAttribute(BINGO_PLAYED, bingoService.plays(game).keySet());
            }
        });
    }

    /**
     * "⇄ Wymień" of a guest's card (V90): the field at {@code position} gets the artist at {@code cell} of the list. Null when it was
     * swapped, else the note the card says ({@code guest.bingo.note.*}). Needs the guest's own session: a request without one swaps
     * nothing (its form's token would not have passed anyway).
     */
    String swap(PartySettingsEntity settings, HttpServletRequest request, int position, int cell) {
        Optional<BingoService.Game> shown = planService.allows(settings, PlanFeature.BINGO)
                ? bingoService.shown(settings.getPartyCode()) : Optional.empty();
        HttpSession session = request.getSession(false);
        if (shown.isEmpty() || !shown.get().running() || session == null) {
            return "guest.bingo.note.ended";
        }
        if (guestRequestLimiter.tryAcquireBingoSwap(guestRequestLimiter.clientIp(request), settings.getPartyCode()).isPresent()) {
            return "guest.bingo.note.too_many";
        }
        return switch (bingoService.swap(shown.get(), PollService.voterOf(session), position, cell)) {
            case SWAPPED -> null;
            case NOT_RUNNING, NO_CARD -> "guest.bingo.note.ended";
            case WON -> "guest.bingo.note.won";
            case NONE_LEFT -> "guest.bingo.note.none_left";
            case TICKED -> "guest.bingo.note.ticked";
            case INVALID -> "guest.bingo.note.invalid";
        };
    }

    /** For the TV: while a game runs or a moment after, the winners' codes not yet handed their prize. */
    void addForScreen(Model model, PartySettingsEntity settings) {
        if (!planService.allows(settings, PlanFeature.BINGO)) {
            return;
        }
        bingoService.shown(settings.getPartyCode()).ifPresent(game -> {
            model.addAttribute(BINGO_GAME, game);
            model.addAttribute(BINGO_CODES, bingoService.codesOnTv(game));
        });
    }
}
