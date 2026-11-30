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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import static com.scan2play.controller.ViewAttributes.BINGO_NOTE;
import static com.scan2play.controller.ViewAttributes.BINGO_OPEN;
import static com.scan2play.controller.ViewAttributes.PARTY_CODE;

/**
 * A guest's bingo card (V88) alone, and "⇄ Wymień" of its field (V90) — fetched again by guest-bingo.js when the guest comes back to the page or taps "↻ Sprawdź kartę"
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
        PartySettingsEntity settings = party(partyCode);
        model.addAttribute(PARTY_CODE, partyCode);
        if (open) {
            model.addAttribute(BINGO_OPEN, true);
        }
        bingoView.addForGuest(model, settings, request, false);   // the page made the session: none for a request without the cookie
        return "fragments/guest-bingo :: guestBingo";
    }

    /**
     * "⇄ Wymień" (V90): the field at {@code position} (0 … 8) gets the artist at {@code cell} of the game's list; it counts the songs
     * from {@link com.scan2play.service.BingoService#SWAP_GRACE} after the swap. An address's limit apart ({@link com.scan2play.service.GuestRequestLimiter#tryAcquireBingoSwap}). Sent by
     * guest-bingo.js ({@code X-Requested-With: fetch}): the card again, unfolded, with a note when it was not swapped; without the
     * script back to the page.
     */
    @PostMapping("/{partyCode}/bingo/swap")
    public String swap(@PathVariable String partyCode, @RequestParam(defaultValue = "-1") int position,
                       @RequestParam(defaultValue = "-1") int cell,
                       @RequestHeader(value = "X-Requested-With", required = false) String requestedWith, Model model,
                       HttpServletRequest request) {
        PartySettingsEntity settings = party(partyCode);
        String note = bingoView.swap(settings, request, position, cell);
        if (!"fetch".equals(requestedWith)) {
            return "redirect:/p/" + partyCode;
        }
        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(BINGO_OPEN, true);
        model.addAttribute(BINGO_NOTE, note);
        bingoView.addForGuest(model, settings, request, false);
        return "fragments/guest-bingo :: guestBingo";
    }

    private PartySettingsEntity party(String partyCode) {
        try {
            return partySettingsQueryService.getSettings(partyCode);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }
}
