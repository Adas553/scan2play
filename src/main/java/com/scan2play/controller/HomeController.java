package com.scan2play.controller;

import com.scan2play.service.PlanService;
import com.scan2play.service.SiteCounter;
import com.scan2play.util.PartyCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Locale;

@Controller
@RequiredArgsConstructor
public class HomeController {

    private final PlanService planService;
    private final SiteCounter siteCounter;

    /**
     * The landing page's button: the login page — Google or a password (then the DJ's party — {@link DjSessionHelper#getPartySettings}).
     * The old links of the landing page's tiles ({@code /start/requests} and the like) lead there too.
     */
    @GetMapping({"/start", "/start/{kind}"})
    public String start(@RequestHeader(value = "User-Agent", required = false) String userAgent) {
        siteCounter.countVisit(SiteCounter.Event.START, userAgent);
        return "redirect:/login";
    }

    /**
     * The landing page. It makes no session (the review of 2026-10-21, S2: a row in {@code spring_session} for every visitor,
     * crawlers too): its form for the staff's invitation is a GET ({@code GET /join}), so it carries no CSRF token. A form that
     * posts would need its token loaded here, before the page is rendered — after the first 8 KB no session can be made
     * (production, 2026-10-18: a first visit got the page cut off). Pro is named only while the plans are enforced
     * ({@code plansEnforced}); the header's and the footer's "Cennik" always ({@code pricingLink}). A logged-in DJ gets it too (the
     * panel's logo leads here, and sending them back to the panel made the logo seem dead) — its start buttons lead to the panel
     * ({@code loggedIn}), and their visit is not counted as a visitor's.
     */
    @GetMapping("/")
    public String home(Authentication authentication, Model model, Locale locale,
                       @RequestHeader(value = "User-Agent", required = false) String userAgent,
                       @RequestParam(value = "partyCode", required = false) String partyCode) {
        boolean loggedIn = authentication != null && authentication.isAuthenticated();
        if (!loggedIn && partyCode == null) {
            // a visitor (a robot is not counted): how many come from a post, in which language (V40). A guest sent back by
            // "Wpisz kod imprezy" (?partyCode=) is no new visitor
            siteCounter.countVisit("pl".equals(locale.getLanguage()) ? SiteCounter.Event.LANDING_PL : SiteCounter.Event.LANDING_EN,
                    userAgent);
        }
        model.addAttribute("loggedIn", loggedIn);
        model.addAttribute("plansEnforced", planService.isEnforced());
        model.addAttribute("pricingLink", true);
        if (partyCode != null) {
            // back from "Wpisz kod imprezy" (GuestController.byTypedCode) with a code that led to no party: shown again only as a
            // code — what a link puts in ?partyCode= is never written into the page as it came. "lookalike": its readings with O / 0,
            // I / 1 swapped were tried too, and the note says so — the guest need not try them by hand
            String typed = PartyCodes.typed(partyCode);
            model.addAttribute("typedPartyCode", typed);
            model.addAttribute("typedPartyCodeNote", typed.isEmpty() ? "invalid"
                    : PartyCodes.lookalikeReadings(typed).isEmpty() ? "unknown" : "lookalike");
        }
        return "landing";
    }
}