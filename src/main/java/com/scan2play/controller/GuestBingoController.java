package com.scan2play.controller;

import com.scan2play.service.PartySettingsQueryService;
import com.scan2play.entity.PartySettingsEntity;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import static com.scan2play.controller.ViewAttributes.BINGO_OPEN;
import static com.scan2play.controller.ViewAttributes.PARTY_CODE;

/**
 * A guest's bingo card (V88) alone — fetched again by guest-bingo.js when the guest comes back to the page or taps "↻ Sprawdź kartę"
 * (no timer: a room of phones asks only when someone looks). The fields ticked since, and the code once the card is full.
 */
@Controller
@RequestMapping("/p")
@RequiredArgsConstructor
public class GuestBingoController {

    private final PartySettingsQueryService partySettingsQueryService;
    private final BingoView bingoView;

    /** The card, or an empty hidden place when no game is shown; {@code open}: the guest had it unfolded. */
    @GetMapping("/{partyCode}/bingo")
    public String card(@PathVariable String partyCode, @RequestParam(defaultValue = "false") boolean open, Model model,
                       HttpServletRequest request) {
        PartySettingsEntity settings;
        try {
            settings = partySettingsQueryService.getSettings(partyCode);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        model.addAttribute(PARTY_CODE, partyCode);
        if (open) {
            model.addAttribute(BINGO_OPEN, true);
        }
        bingoView.addForGuest(model, settings, request, false);   // the page made the session: none for a request without the cookie
        return "fragments/guest-bingo :: guestBingo";
    }
}
