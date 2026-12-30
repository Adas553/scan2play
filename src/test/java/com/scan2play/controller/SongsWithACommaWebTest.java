package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.service.PartySettingsCommandService;
import com.scan2play.service.Plans;
import com.scan2play.service.SongRequestCommandService;
import com.scan2play.service.WishService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.InternalResourceViewResolver;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * One song with a comma in its name, sent alone: Spring reads a single value of a {@code List<String>} as a list between commas, so
 * "Earth, Wind & Fire - September" was two songs, neither the event's, and nothing was added. Through Spring's own reading of the
 * form, which a call of the method does not see (the guests' {@code library/has}: {@code GuestNoSessionWebTest}).
 */
class SongsWithACommaWebTest {

    private static final String PARTY = "PUB01";
    private static final WishService.Wish SEPTEMBER = new WishService.Wish("Earth, Wind & Fire - September", 7, 0, true);

    private final PartySettingsEntity party = PartySettingsEntity.builder().partyCode(PARTY).ownerId("owner").active(true).build();

    private DjSessionHelper helper() {
        DjSessionHelper helper = mock(DjSessionHelper.class);
        when(helper.require(eq(PARTY), any(), any(), any())).thenReturn(party);
        return helper;
    }

    private static InternalResourceViewResolver views() {
        return new InternalResourceViewResolver("/WEB-INF/views/", ".html");
    }

    @Test
    void theOneTickedWish_goesIntoTheQueue() throws Exception {
        WishService wishes = mock(WishService.class);
        when(wishes.event(PARTY, WishControllers.EVENT)).thenReturn(Optional.of(new WishService.Event(WishControllers.EVENT, PARTY, "t",
                "Sylwester", com.scan2play.service.EveningSummaryService.eveningOf(Instant.now()), true, 7, Instant.now(),
                com.scan2play.model.GuestTheme.CLASSIC, WishService.PER_GUEST, false)));
        when(wishes.namedWishes(anyLong())).thenReturn(List.of(SEPTEMBER, new WishService.Wish("Wilki - Baśka", 3, 0, true)));
        SongRequestCommandService commands = mock(SongRequestCommandService.class);

        // as wishes-card.js sends it: a multipart form, the party in the address
        MockMvcBuilders.standaloneSetup(WishControllers.djQueue(wishes, helper(), Plans.off(), commands)).setViewResolvers(views()).build()
                .perform(multipart("/dj/wishes/1/queue").queryParam("partyCode", PARTY).param("song", SEPTEMBER.songName()));

        verify(commands).addWishes(eq(PARTY), eq(List.of(SEPTEMBER)), any());
    }

    /** Tomcat counts a multipart form's names and values against the limit of any form, and refuses the whole form past it. */
    @Test
    void theFiftyLongestNames_fitTheServersForm() throws Exception {
        java.util.Properties properties = new java.util.Properties();
        try (java.io.InputStream in = getClass().getResourceAsStream("/application.properties")) {
            properties.load(in);
        }
        long limit = org.springframework.util.unit.DataSize.parse(properties.getProperty("server.tomcat.max-http-form-post-size")).toBytes();
        int longest = "song=&".length() + 3 * WishService.SONG_MAX;   // at most 3 bytes a char in UTF-8 ("ż" takes 2, "愛" 3)
        assertThat(limit).isGreaterThan((long) SongRequestCommandService.WISHES_AT_ONCE * longest);
    }

    @Test
    void theOneMustPlaySong_goesOnTheHostsList() throws Exception {
        WishService wishes = WishControllers.wishes(PARTY);
        when(wishes.wishes(WishControllers.EVENT)).thenReturn(List.of(SEPTEMBER));
        PartySettingsCommandService settings = mock(PartySettingsCommandService.class);
        doAnswer(call -> {
            call.<Consumer<PartySettingsEntity>>getArgument(1).accept(party);
            return null;
        }).when(settings).updateSettings(anyString(), any());

        MockMvcBuilders.standaloneSetup(WishControllers.djWishes(wishes, helper(), Plans.off(), settings,
                        new org.springframework.context.support.StaticMessageSource())).setViewResolvers(views()).build()
                .perform(post("/dj/wishes/1/must-play").param("partyCode", PARTY).param("song", SEPTEMBER.songName()));

        assertThat(party.getHostWanted()).isEqualTo(SEPTEMBER.songName());
    }
}
