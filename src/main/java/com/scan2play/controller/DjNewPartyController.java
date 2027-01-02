package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.PlanFeature;
import com.scan2play.model.VibeType;
import com.scan2play.service.BingoService;
import com.scan2play.service.NewPartyService;
import com.scan2play.service.PartyScheduleService;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.PlanService;
import com.scan2play.service.PollService;
import com.scan2play.util.Texts;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.Serializable;
import java.util.Locale;

import static com.scan2play.controller.ViewAttributes.*;

/**
 * "Zacznij nową imprezę" ({@link NewPartyService}): a page of its own — the vibe of the next party, what becomes of the requests that
 * wait, what changes and what stays — with plain forms, so it works without a script. The organiser's alone: it is their posters'
 * code, and it may empty the queue.
 */
@Controller
@RequestMapping("/dj/new-party")
@RequiredArgsConstructor
public class DjNewPartyController {

    private final NewPartyService newPartyService;
    private final DjSessionHelper sessionHelper;
    private final PartyScheduleService partyScheduleService;
    private final PlanService planService;
    private final BingoService bingoService;
    private final PollService pollService;
    private final MessageSource messageSource;

    /** What the DJ had picked, back in the form when it asks about the waiting requests (a flash attribute: kept in the session's row). */
    public record Typed(VibeType vibe, String vibeNote) implements Serializable {
    }

    @GetMapping
    public String page(@RequestParam(required = false) String party, Model model, OAuth2AuthenticationToken authentication,
                       HttpSession session) {
        PartyStaffService.Access access = sessionHelper.access(party, authentication, session);
        PartySettingsEntity settings = sessionHelper.requireOwner(access.party().getPartyCode(), authentication, session);
        String partyCode = settings.getPartyCode();
        model.addAttribute(PARTY_CODE, partyCode);
        model.addAttribute(IS_ACTIVE, settings.isActive());
        model.addAttribute(IS_OWNER, true);
        model.addAttribute(ACCESS, access);
        model.addAttribute(PARTY_NAME, PartyStaffService.nameOf(settings));
        model.addAttribute(SCHEDULE, partyScheduleService.view(settings, LocaleContextHolder.getLocale()));
        model.addAttribute(NEW_PARTY_WAITING, newPartyService.waiting(partyCode));
        if (!model.containsAttribute(NEW_PARTY_TYPED)) {
            model.addAttribute(NEW_PARTY_TYPED, new Typed(settings.getGlobalVibe(), settings.getVibeNote()));
        }
        // a game or a question of the last party runs on into this one
        model.addAttribute(NEW_PARTY_BINGO, bingoService.running(partyCode).isPresent());
        model.addAttribute(NEW_PARTY_POLL, pollService.asked(partyCode).isPresent());
        // the lists hold at every party of the code: a line written for the last one's hosts would turn songs down unseen
        boolean listsWork = planService.allows(settings, PlanFeature.HOST_LISTS);
        model.addAttribute(HOST_BLOCKED_COUNT, listsWork ? DjDashboardController.entries(settings.getHostBlocked()) : 0);
        model.addAttribute(HOST_WANTED_COUNT, listsWork ? DjDashboardController.entries(settings.getHostWanted()) : 0);
        return "new-party";
    }

    /** @param queue what with the requests that wait; none when the page saw none waiting — the page asks when some came meanwhile */
    @PostMapping
    public String start(@RequestParam String partyCode, @RequestParam VibeType vibe, @RequestParam(required = false) String vibeNote,
                        @RequestParam(required = false) NewPartyService.Waiting queue, OAuth2AuthenticationToken authentication,
                        HttpSession session, RedirectAttributes redirectAttributes, Locale locale) {
        sessionHelper.requireOwner(partyCode, authentication, session);
        String note = Texts.oneLine(vibeNote, PartySettingsEntity.VIBE_NOTE_MAX);
        NewPartyService.Result result = newPartyService.start(partyCode, vibe, note.isEmpty() ? null : note, queue);
        if (!result.started()) {
            redirectAttributes.addFlashAttribute(NEW_PARTY_ASK, true);
            redirectAttributes.addFlashAttribute(NEW_PARTY_TYPED, new Typed(vibe, note));
            return "redirect:/dj/new-party?party=" + partyCode;
        }
        PartySettingsEntity next = sessionHelper.requireOwner(partyCode, authentication, session);   // as the start left it
        sessionHelper.note(session, PanelLine.note(done(next, result, queue, locale)));
        return "redirect:/dj/dashboard?party=" + partyCode;
    }

    /**
     * What the panel says of the new party: started — or ready and when it opens, as a planned opening stays and the panel above this
     * line says "closed" —, and what became of the requests that waited.
     */
    private String done(PartySettingsEntity next, NewPartyService.Result result, NewPartyService.Waiting queue, Locale locale) {
        String opens = next.isActive() ? null : partyScheduleService.view(next, locale).openText();
        String said = opens == null ? messageSource.getMessage("newparty.done", null, locale)
                : messageSource.getMessage("newparty.done.planned", new Object[]{opens}, locale);
        return result.waiting() == 0 ? said : said + ' ' + messageSource.getMessage(
                queue == NewPartyService.Waiting.TO_HISTORY ? "newparty.done.moved" : "newparty.done.kept", new Object[]{result.waiting()}, locale);
    }
}
