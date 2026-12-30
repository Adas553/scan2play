package com.scan2play.service;

import com.scan2play.model.DjResponse;
import com.scan2play.model.WishVisibility;
import com.scan2play.service.WishCheck.Checked;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The AI's look at a wish (V94): what is kept of its answer, and what happens while it cannot be asked. */
class WishCheckTest {

    private static final Locale PL = Locale.forLanguageTag("pl");

    private final SongEvaluationService ai = mock(SongEvaluationService.class);
    private final AiHealthMonitor health = mock(AiHealthMonitor.class);
    private final GuestRequestLimiter limiter = new GuestRequestLimiter(60, 10, 500, "");
    private final WishService wishes = mock(WishService.class);
    private final WishCheck check = new WishCheck(ai, health, limiter, wishes);

    private static DjResponse answer(String decision, String songName, String kind) {
        return new DjResponse(decision, "…", songName, kind);
    }

    @Test
    void aSong_isShown_underTheAisName() {
        assertThat(WishCheck.checked("hakuna matata", answer("accepted", "Król Lew – Hakuna Matata", "title")))
                .contains(new Checked("Król Lew - Hakuna Matata", WishVisibility.SHOWN));
        assertThat(WishCheck.checked("Wilki - Baśka", answer("accepted", "Wilki - Baśka", "title")))
                .contains(new Checked("Wilki - Baśka", WishVisibility.SHOWN));
    }

    @Test
    void whatIsNoSong_isNotKept() {
        assertThat(WishCheck.checked("dj jest słaby", answer("rejected", "dj jest słaby", "mood"))).isEmpty();
        assertThat(WishCheck.checked("coś wesołego", answer("accepted", "coś wesołego", "mood"))).isEmpty();
    }

    /** The AI's name only when it is one and is about the guest's words; without an artist the wish stays with the DJ, to check. */
    @Test
    void aGuess_doesNotReplaceTheGuestsWords() {
        assertThat(WishCheck.checked("coś od zenka", answer("accepted", "Zenek Martyniuk", "artist")))
                .contains(new Checked("coś od zenka", WishVisibility.DJ_ONLY));
        assertThat(WishCheck.checked("ta co leci w radiu", answer("accepted", "ABBA - Waterloo", "title")))
                .contains(new Checked("ta co leci w radiu", WishVisibility.DJ_ONLY));
        assertThat(WishCheck.checked("jesteś szalona mówię ci", answer("accepted", "Boys - Jesteś szalona", "lyrics")))
                .contains(new Checked("jesteś szalona mówię ci", WishVisibility.DJ_ONLY));
        assertThat(WishCheck.checked("Wilki - Baśka", answer("accepted", "", "title"))).as("no name from the AI")
                .contains(new Checked("Wilki - Baśka", WishVisibility.SHOWN));
        assertThat(WishCheck.checked("Wilki - Baśka", answer("rejected", "Wilki - Baśka", "title"))).as("refused, though a song")
                .contains(new Checked("Wilki - Baśka", WishVisibility.DJ_ONLY));
    }

    @Test
    void theAiDown_theWishWaits_andItsHealthKnows() {
        assertThat(check.check(7, "Wilki - Baśka", PL)).contains(new Checked("Wilki - Baśka", WishVisibility.WAITING));
        verify(health).recordUnchecked();
        when(ai.askWhatSong("Wilki - Baśka", PL)).thenReturn(answer("accepted", "Wilki - Baśka", "title"));
        assertThat(check.check(7, "Wilki - Baśka", PL)).contains(new Checked("Wilki - Baśka", WishVisibility.SHOWN));
        verify(health).recordAnswered();
    }

    /** An event's checks of the day: past them the wish waits, no question asked and no outage counted; another event has its own. */
    @Test
    void pastTheEventsChecksOfTheDay_theWishWaits() {
        when(ai.askWhatSong(anyString(), any())).thenReturn(answer("accepted", "Wilki - Baśka", "title"));
        for (int i = 0; i < GuestRequestLimiter.WISH_CHECKS_A_DAY; i++) {
            assertThat(check.check(7, "Wilki - Baśka", PL).orElseThrow().visibility()).isEqualTo(WishVisibility.SHOWN);
        }
        assertThat(check.check(7, "Wilki - Baśka", PL)).contains(new Checked("Wilki - Baśka", WishVisibility.WAITING));
        verify(ai, times(GuestRequestLimiter.WISH_CHECKS_A_DAY)).askWhatSong(anyString(), any());
        verify(health, never()).recordUnchecked();
        assertThat(check.check(8, "Wilki - Baśka", PL)).contains(new Checked("Wilki - Baśka", WishVisibility.SHOWN));
    }

    @Test
    void theWaitingWishes_areAskedAboutLater_untilTheAiFailsAgain() {
        List<WishService.Waiting> waiting = List.of(new WishService.Waiting(7, "baśka"), new WishService.Waiting(7, "dj jest słaby"),
                new WishService.Waiting(8, "Kult - Arahja"), new WishService.Waiting(8, "Dżem - Whisky"));
        when(wishes.waiting(WishCheck.CHECKED_AT_ONCE)).thenReturn(waiting);
        when(ai.askWhatSong(eq("baśka"), any())).thenReturn(answer("accepted", "Wilki - Baśka", "title"));
        when(ai.askWhatSong(eq("dj jest słaby"), any())).thenReturn(answer("rejected", "dj jest słaby", "mood"));

        check.checkWaiting();

        verify(wishes).settle(waiting.get(0), "Wilki - Baśka", WishVisibility.SHOWN);
        verify(wishes).settle(waiting.get(1), "dj jest słaby", WishVisibility.HIDDEN);
        verify(ai, never()).askWhatSong(eq("Dżem - Whisky"), any());
        verify(wishes, times(2)).settle(any(), anyString(), any());
        verify(health, never()).recordUnchecked();
    }

    @Test
    void nothingWaiting_asksNothing() {
        when(wishes.waiting(anyInt())).thenReturn(List.of());
        check.checkWaiting();
        verify(ai, never()).askWhatSong(anyString(), any());
    }
}
