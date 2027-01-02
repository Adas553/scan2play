package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.entity.SongRequestEntity;
import com.scan2play.model.StaffPermission;
import com.scan2play.service.DjService;
import com.scan2play.service.Plans;
import com.scan2play.service.SongRequestCommandService;
import com.scan2play.util.Times;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "↩ Przywróć" and "✓ Przyjmij" answer the DJ: the request is in the queue, or which song waits there in its place. */
class DjSongControllerTest {

    private static final String PARTY = "ABC12";
    private static final DjService.Restored BACK = new DjService.Restored(true, null, 0);

    private final DjService djService = mock(DjService.class);
    private final MockHttpSession session = new MockHttpSession();
    /** The real notes, over a party the person may run. */
    private final DjSessionHelper helper = spy(new DjSessionHelper(null, null, null, null));
    private MockMvc mockMvc;

    /** A {@link DjService} whose every restore goes through — for the tests over all the endpoints. */
    static DjService restoring() {
        DjService service = mock(DjService.class);
        when(service.restoreSong(any(), any())).thenReturn(BACK);
        when(service.restoreCleared(any(), any())).thenReturn(new DjService.RestoredDay(1, 0, 0));
        return service;
    }

    @BeforeEach
    void setUp() {
        doReturn(PartySettingsEntity.builder().partyCode(PARTY).build()).when(helper)
                .require(eq(PARTY), eq(StaffPermission.QUEUE), any(), any());
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setFallbackToSystemLocale(false);
        mockMvc = MockMvcBuilders.standaloneSetup(new DjSongController(djService, helper, Plans.off(), mock(SongRequestCommandService.class),
                messages)).build();
    }

    private MockHttpServletRequestBuilder restore() {
        return post("/dj/dashboard/restore").param("id", "5").param("partyCode", PARTY).session(session).locale(Locale.forLanguageTag("pl"));
    }

    private void waitsAlready(Integer number) {
        when(djService.restoreSong(anyLong(), eq(PARTY))).thenReturn(new DjService.Restored(false,
                SongRequestEntity.builder().songName("Skaner - Lato <b>").requestNumber(number).build(), 0));
    }

    /** The row leaves the history, and on a phone its button is a bare ✓: the DJ hears where the song went. */
    @Test
    void aRequestPutBack_isNamed_asInTheQueueNow() throws Exception {
        when(djService.restoreSong(5L, PARTY)).thenReturn(new DjService.Restored(true,
                SongRequestEntity.builder().songName("Skaner - Lato").requestNumber(27).build(), 0));

        mockMvc.perform(restore().header("X-Requested-With", "fetch")).andExpect(status().isOk())
                .andExpect(content().contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8)))
                .andExpect(content().string("Skaner - Lato (#27): w kolejce."));
        mockMvc.perform(restore()).andExpect(redirectedUrl("/dj/dashboard"));

        assertThat(helper.takeNote(session)).contains(new DjSessionHelper.Note("history.restore.all.said", "Skaner - Lato (#27): w kolejce.", false));
    }

    @Test
    void nothingToPutBack_needsNoWords() throws Exception {
        when(djService.restoreSong(5L, PARTY)).thenReturn(new DjService.Restored(false, null, 0));

        mockMvc.perform(restore().header("X-Requested-With", "fetch")).andExpect(status().isNoContent()).andExpect(content().string(""));
        mockMvc.perform(restore()).andExpect(redirectedUrl("/dj/dashboard"));

        assertThat(helper.takeNote(session)).isEmpty();
    }

    @Test
    void theSameSongWaitingAlready_isNamed_inTheBackgroundAsPlainText_onTheHistoryPageAsThePanelsNote() throws Exception {
        waitsAlready(27);

        mockMvc.perform(restore().header("X-Requested-With", "fetch")).andExpect(status().isOk())
                .andExpect(content().contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8)))
                .andExpect(content().string("Ta piosenka już czeka w kolejce: Skaner - Lato <b> (#27)"));
        assertThat(helper.takeNote(session)).as("said at once, not again on the next page").isEmpty();

        mockMvc.perform(restore()).andExpect(redirectedUrl("/dj/dashboard"));
        assertThat(helper.takeNote(session)).contains(new DjSessionHelper.Note("history.restore.all.said",
                "Ta piosenka już czeka w kolejce: Skaner - Lato <b> (#27)", false));
    }

    /** A request the night cleared, for a song asked for again since: the DJ hears that its votes are not lost. */
    @Test
    void aRequestThatJoinedTheWaitingSong_saysHowManyVotesItBrought() throws Exception {
        when(djService.restoreSong(5L, PARTY)).thenReturn(new DjService.Restored(false,
                SongRequestEntity.builder().songName("Kult - Arahja").requestNumber(27).build(), 9));

        mockMvc.perform(restore().header("X-Requested-With", "fetch"))
                .andExpect(content().string("Ta piosenka już czeka w kolejce: Kult - Arahja (#27). Dodane do niej głosy: 9"));
    }

    @Test
    void theQueueKeptForAnotherDay_saysHowMany_inTheBackgroundAndAsThePanelsNote() throws Exception {
        when(djService.keepWaiting(PARTY)).thenReturn(152);
        MockHttpServletRequestBuilder keep = post("/dj/dashboard/keep-queue").param("partyCode", PARTY).session(session)
                .locale(Locale.forLanguageTag("pl"));
        String said = "Zostają na kolejną dobę: 152. Dziś w nocy nic nie zniknie.";

        mockMvc.perform(keep).andExpect(redirectedUrl("/dj/dashboard"));
        assertThat(helper.takeNote(session)).contains(new DjSessionHelper.Note("history.restore.all.said", said, false));
        mockMvc.perform(keep.header("X-Requested-With", "fetch")).andExpect(status().isOk())
                .andExpect(content().contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8))).andExpect(content().string(said));
    }

    /** A page opened before the night's run and clicked after it: "stay: 0" would read as if the queue were safe. */
    @Test
    void nothingLeftToKeep_isSaidInWords_notAsAZero() throws Exception {
        when(djService.keepWaiting(PARTY)).thenReturn(0);

        mockMvc.perform(post("/dj/dashboard/keep-queue").param("partyCode", PARTY).session(session).locale(Locale.forLanguageTag("pl"))
                        .header("X-Requested-With", "fetch"))
                .andExpect(content().string("Nie ma już próśb do zostawienia — najbliższej nocy nic nie zniknie."));
    }

    @Test
    void aSongWithoutANumber_isNamedAlone() throws Exception {
        waitsAlready(null);

        mockMvc.perform(restore().header("X-Requested-With", "fetch"))
                .andExpect(content().string("Ta piosenka już czeka w kolejce: Skaner - Lato <b>"));
    }

    private MockHttpServletRequestBuilder restoreDay(String day) {
        return post("/dj/dashboard/restore-day").param("day", day).param("partyCode", PARTY).session(session).locale(Locale.forLanguageTag("pl"));
    }

    @Test
    void aDayPutBack_saysHowMany_andHowManyStayed() throws Exception {
        LocalDate today = LocalDate.now(Times.DISPLAY_ZONE);
        when(djService.restoreCleared(PARTY, today)).thenReturn(new DjService.RestoredDay(34, 0, 0));
        mockMvc.perform(restoreDay(today.toString()).header("X-Requested-With", "fetch")).andExpect(status().isOk())
                .andExpect(content().contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8)))
                .andExpect(content().string("Wróciło do kolejki: 34."));
        assertThat(helper.takeNote(session)).isEmpty();

        when(djService.restoreCleared(PARTY, today.minusDays(30))).thenReturn(new DjService.RestoredDay(11, 13, 2));
        mockMvc.perform(restoreDay(today.minusDays(30).toString())).andExpect(redirectedUrl("/dj/dashboard"));
        assertThat(helper.takeNote(session)).contains(new DjSessionHelper.Note("history.restore.all.said",
                "Wróciło do kolejki: 11. Dołączyło do piosenek, które już czekały: 13 (głosy dodane). W historii zostało: 2 — w kolejce nie ma już"
                        + " miejsca.", false));
    }

    /** All of them joined songs that wait: no "back in the queue: 0". */
    @Test
    void aDayWhoseSongsAllWaitAlready_saysSo() throws Exception {
        LocalDate today = LocalDate.now(Times.DISPLAY_ZONE);
        when(djService.restoreCleared(PARTY, today)).thenReturn(new DjService.RestoredDay(0, 6, 0));

        mockMvc.perform(restoreDay(today.toString()).header("X-Requested-With", "fetch"))
                .andExpect(content().string("Te piosenki już czekały w kolejce: 6. Głosy dodane."));
    }

    /** A day the history never has is the sender's mistake, whatever its size: the farthest ones do not fit a moment in time. */
    @Test
    void aDayTheHistoryNeverHas_isABadRequest() throws Exception {
        LocalDate today = LocalDate.now(Times.DISPLAY_ZONE);
        for (String day : new String[]{"jutro", "", today.plusDays(2).toString(), today.minusDays(40).toString(), LocalDate.MAX.toString(),
                "-5000-01-01"}) {
            mockMvc.perform(restoreDay(day)).andExpect(status().isBadRequest());
            mockMvc.perform(restoreDay(day).header("X-Requested-With", "fetch")).andExpect(status().isBadRequest());
        }
        verify(djService, never()).restoreCleared(any(), any());
    }
}
