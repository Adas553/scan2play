package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.PlanFeature;
import com.scan2play.model.StaffPermission;
import com.scan2play.service.PlanService;
import com.scan2play.service.SongRequestCommandService;
import com.scan2play.service.WishPickList;
import com.scan2play.service.WishQueue;
import com.scan2play.service.WishService;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

import static com.scan2play.controller.ViewAttributes.*;

/**
 * "Dodaj życzenia do kolejki" (V92): the panel's card on the event's evening. The wishes come when the DJ unfolds the card, not with the
 * page — the queue has changed since, and most evenings nobody opens them — and what the DJ ticks goes into the queue with its votes
 * ({@code SongRequestCommandService.addWishes}). Both answers are fragments that wishes-card.js puts into the card.
 * <p>
 * The queue's songs are on the guests' phones and the TV: the DJ sees the list before anything is added, the card says who will see the
 * songs, and what is ticked beforehand is what the DJ picked ★ at home ({@link WishPickList}). Pro, and both WISHES and QUEUE;
 * only an event of this evening.
 */
@Controller
@RequestMapping("/dj/wishes/{id}/queue")
@RequiredArgsConstructor
public class DjWishQueueController {

    private final WishPickList pickList;
    private final DjSessionHelper sessionHelper;
    private final PlanService planService;
    private final SongRequestCommandService songRequestCommandService;

    @GetMapping
    public String list(@PathVariable long id, @RequestParam String partyCode, Model model, OAuth2AuthenticationToken authentication,
                       HttpSession session) {
        PartySettingsEntity party = partyOf(partyCode, authentication, session);
        Instant now = Instant.now();
        model.addAttribute(WISH_QUEUE_ROWS, pickList.rows(party, id, wishesOf(party, id, now), now));
        model.addAttribute(WISH_QUEUE_MAX, SongRequestCommandService.WISHES_AT_ONCE);
        return "fragments/wishes-queue :: list";
    }

    /**
     * The ticked songs, a field {@code song} each. Read from the whole form, not as a {@code List<String>}: Spring splits a single
     * value at its commas, and "Earth, Wind & Fire - September" ticked alone was no song of the event.
     */
    @PostMapping
    public String add(@PathVariable long id, @RequestParam String partyCode, @RequestParam MultiValueMap<String, String> form,
                      Model model, OAuth2AuthenticationToken authentication, HttpSession session) {
        PartySettingsEntity party = partyOf(partyCode, authentication, session);
        Instant now = Instant.now();
        List<WishService.Wish> wishes = wishesOf(party, id, now);
        // only the event's own wishes, with the votes it counted: the form cannot write anything else into the queue
        List<WishService.Wish> picked = WishQueue.named(wishes, form.getOrDefault("song", List.of()));
        model.addAttribute(WISH_QUEUE_ADDED, songRequestCommandService.addWishes(party.getPartyCode(), picked, now));
        model.addAttribute(WISH_QUEUE_SIZE, SongRequestCommandService.QUEUE_READ);
        model.addAttribute(WISH_QUEUE_LEFT, pickList.rows(party, id, wishes, now).stream().filter(WishPickList.Row::canBeAdded).count());
        return "fragments/wishes-queue :: done";
    }

    private PartySettingsEntity partyOf(String partyCode, OAuth2AuthenticationToken authentication, HttpSession session) {
        PartySettingsEntity party = sessionHelper.require(partyCode, StaffPermission.WISHES, authentication, session);
        sessionHelper.require(partyCode, StaffPermission.QUEUE, authentication, session);
        planService.require(party, PlanFeature.WISHES);
        return party;
    }

    private List<WishService.Wish> wishesOf(PartySettingsEntity party, long id, Instant now) {
        return pickList.wishes(party, id, now).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
