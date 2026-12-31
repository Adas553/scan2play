package com.scan2play.controller;

import com.scan2play.service.EventPlanService;
import com.scan2play.service.WishService;
import com.scan2play.util.Texts;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;

import java.util.Locale;

import static com.scan2play.controller.ViewAttributes.*;

/**
 * What the three pages of one event — "Piosenki gości", "Plan", "Ustawienia" — show above themselves ({@code
 * fragments/wish-event.html}): its name, its day, its guests' link to send, and the way between them.
 */
@Component
@RequiredArgsConstructor
public class WishEventHead {

    public static final String SONGS = "songs";
    public static final String PLAN_TAB = "plan";
    public static final String SETTINGS = "settings";

    private final WishService wishService;
    private final EventPlanService eventPlanService;

    @Value("${scan2play.guest-url}")
    private String rawBaseUrl;

    void addTo(Model model, String partyCode, WishService.Event event, String tab, Locale locale) {
        model.addAttribute(WISH_EVENT, event);
        model.addAttribute(WISH_DATE, WishController.dateText(event.date(), locale));
        model.addAttribute(WISH_LINK, Texts.withoutTrailingSlash(rawBaseUrl) + "/w/" + event.token());
        model.addAttribute(WISH_TAB, tab);
        model.addAttribute(WISH_SONGS, wishService.counts(partyCode).getOrDefault(event.id(), WishService.Counts.NONE).songs());
        model.addAttribute(PLAN_MOMENTS, eventPlanService.momentCounts(partyCode).get(event.id()));
    }
}
