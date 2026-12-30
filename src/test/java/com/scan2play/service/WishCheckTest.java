package com.scan2play.service;

import com.scan2play.model.DjResponse;
import com.scan2play.model.GuestTheme;
import com.scan2play.model.WishVisibility;
import com.scan2play.service.WishCheck.Checked;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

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
    private static final String PARTY = "ABC12";
    private static final WishService.Event WEDDING = event(7, PARTY);
    private static final WishService.Event BIRTHDAY = event(8, PARTY);

    private final SongEvaluationService ai = mock(SongEvaluationService.class);
    private final AiHealthMonitor health = mock(AiHealthMonitor.class);
    private final GuestRequestLimiter limiter = new GuestRequestLimiter(60, 10, 500, "");
    private final WishService wishes = mock(WishService.class);
    private final WishCheck check = new WishCheck(ai, health, limiter, wishes);

    private static WishService.Event event(long id, String party) {
        return new WishService.Event(id, party, "token-" + id, "Impreza " + id, WishService.today().plusDays(30), false, 0, Instant.EPOCH,
                GuestTheme.CLASSIC, WishService.PER_GUEST, true);
    }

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
        assertThat(check.check(WEDDING, "Wilki - Baśka", PL)).contains(new Checked("Wilki - Baśka", WishVisibility.WAITING));
        verify(health).recordUnchecked();
        when(ai.askWhatSong("Wilki - Baśka", PL)).thenReturn(answer("accepted", "Wilki - Baśka", "title"));
        assertThat(check.check(WEDDING, "Wilki - Baśka", PL)).contains(new Checked("Wilki - Baśka", WishVisibility.SHOWN));
        verify(health).recordAnswered();
    }

    /** An event's checks of the day: past them the wish waits, no question asked and no outage counted; another event has its own. */
    @Test
    void pastTheEventsChecksOfTheDay_theWishWaits() {
        when(ai.askWhatSong(anyString(), any())).thenReturn(answer("accepted", "Wilki - Baśka", "title"));
        for (int i = 0; i < GuestRequestLimiter.WISH_CHECKS_A_DAY; i++) {
            assertThat(check.check(WEDDING, "Wilki - Baśka", PL).orElseThrow().visibility()).isEqualTo(WishVisibility.SHOWN);
        }
        assertThat(check.check(WEDDING, "Wilki - Baśka", PL)).contains(new Checked("Wilki - Baśka", WishVisibility.WAITING));
        verify(ai, times(GuestRequestLimiter.WISH_CHECKS_A_DAY)).askWhatSong(anyString(), any());
        verify(health, never()).recordUnchecked();
        assertThat(check.check(BIRTHDAY, "Wilki - Baśka", PL)).contains(new Checked("Wilki - Baśka", WishVisibility.SHOWN));
    }

    /**
     * An event deleted and made again has a day of checks of its own, but its party's events share one: past it their wishes wait, the
     * ones asked about later too, and another party's do not.
     */
    @Test
    void pastThePartysChecksOfTheDay_aNewEventsWishWaitsToo() {
        when(ai.askWhatSong(anyString(), any())).thenReturn(answer("accepted", "Wilki - Baśka", "title"));
        for (int i = 0; i < GuestRequestLimiter.WISH_CHECKS_A_DAY_PER_PARTY; i++) {
            assertThat(check.check(event(100 + i / 250, PARTY), "Wilki - Baśka", PL).orElseThrow().visibility()).isEqualTo(WishVisibility.SHOWN);
        }
        assertThat(check.check(event(200, PARTY), "Wilki - Baśka", PL)).contains(new Checked("Wilki - Baśka", WishVisibility.WAITING));
        when(wishes.waiting(WishCheck.CHECKED_AT_ONCE)).thenReturn(List.of(waiting(201, "Kult - Arahja")));
        check.checkWaiting();
        verify(wishes).askLater(eq(201L), org.mockito.ArgumentMatchers.longThat(seconds -> seconds > 0));
        verify(ai, times(GuestRequestLimiter.WISH_CHECKS_A_DAY_PER_PARTY)).askWhatSong(anyString(), any());

        assertThat(check.check(event(300, "XYZ99"), "Wilki - Baśka", PL)).contains(new Checked("Wilki - Baśka", WishVisibility.SHOWN));
    }

    /** A room full of guests at once: the AI looks at so many together, the next one waits its turn, and its guest does not. */
    @Test
    void overTheAisPlaces_aWishWaitsItsTurn_andTheNextOneAfterThemIsAsked() throws Exception {
        CountDownLatch asked = new CountDownLatch(WishCheck.AT_ONCE);
        CountDownLatch answered = new CountDownLatch(1);
        when(ai.askWhatSong(anyString(), any())).thenAnswer(call -> {
            asked.countDown();
            assertThat(answered.await(10, TimeUnit.SECONDS)).isTrue();
            return answer("accepted", "Wilki - Baśka", "title");
        });
        ExecutorService guests = Executors.newFixedThreadPool(WishCheck.AT_ONCE);
        try {
            List<Future<Optional<Checked>>> waiting = new ArrayList<>();
            for (int i = 0; i < WishCheck.AT_ONCE; i++) {
                waiting.add(guests.submit(() -> check.check(WEDDING, "Wilki - Baśka", PL)));
            }
            assertThat(asked.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(check.check(WEDDING, "Wilki - Baśka", PL)).contains(new Checked("Wilki - Baśka", WishVisibility.WAITING));
            verify(health, never()).recordUnchecked();
            answered.countDown();
            for (Future<Optional<Checked>> one : waiting) {
                assertThat(one.get(10, TimeUnit.SECONDS)).contains(new Checked("Wilki - Baśka", WishVisibility.SHOWN));
            }
        } finally {
            answered.countDown();
            guests.shutdownNow();
        }
        assertThat(check.check(WEDDING, "Wilki - Baśka", PL)).contains(new Checked("Wilki - Baśka", WishVisibility.SHOWN));
        when(ai.askWhatSong(eq("boom"), any())).thenThrow(new IllegalStateException("boom"));
        for (int i = 0; i <= WishCheck.AT_ONCE; i++) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> check.check(WEDDING, "boom", PL)).isInstanceOf(IllegalStateException.class);
        }
    }

    private static WishService.Waiting waiting(long event, String song) {
        return new WishService.Waiting(event, PARTY, song);
    }

    /** One wish the AI has nothing to say about does not hold up the others; two in a row, and it is down until the next run. */
    @Test
    void theWaitingWishes_areAskedAboutLater_pastOneWithoutAnAnswer_untilTheAiIsDown() {
        List<WishService.Waiting> waiting = List.of(waiting(7, "??"), waiting(7, "baśka"), waiting(7, "dj jest słaby"), waiting(8, "Kult - Arahja"),
                waiting(8, "Dżem - Whisky"), waiting(8, "Kult - Celina"));
        when(wishes.waiting(WishCheck.CHECKED_AT_ONCE)).thenReturn(waiting);
        when(ai.askWhatSong(eq("baśka"), any())).thenReturn(answer("accepted", "Wilki - Baśka", "title"));
        when(ai.askWhatSong(eq("dj jest słaby"), any())).thenReturn(answer("rejected", "dj jest słaby", "mood"));

        check.checkWaiting();

        verify(wishes).settle(waiting.get(1), "Wilki - Baśka", WishVisibility.SHOWN);
        verify(wishes).settle(waiting.get(2), "dj jest słaby", WishVisibility.HIDDEN);
        verify(wishes, times(2)).settle(any(), anyString(), any());
        for (int unanswered : new int[]{0, 3, 4}) {
            verify(wishes).unanswered(waiting.get(unanswered));
        }
        verify(wishes, times(3)).unanswered(any());
        verify(ai, never()).askWhatSong(eq("Kult - Celina"), any());
        verify(health, never()).recordUnchecked();
    }

    /** What is asked later counts as the event's checks of the day too; with them used its wishes wait, and another event's do not. */
    @Test
    void theWaitingWishes_ofAnEventPastItsChecksOfTheDay_waitForTheNext() {
        for (int i = 0; i < GuestRequestLimiter.WISH_CHECKS_A_DAY - 1; i++) {
            limiter.tryAcquireWishCheck(7, PARTY);
        }
        when(ai.askWhatSong(anyString(), any())).thenAnswer(call -> answer("accepted", call.getArgument(0), "title"));
        List<WishService.Waiting> waiting = List.of(waiting(7, "Kult - Arahja"), waiting(7, "Dżem - Whisky"), waiting(7, "Kult - Celina"),
                waiting(8, "Wilki - Baśka"));
        when(wishes.waiting(WishCheck.CHECKED_AT_ONCE)).thenReturn(waiting);

        check.checkWaiting();

        verify(wishes).settle(waiting.get(0), "Kult - Arahja", WishVisibility.SHOWN);
        verify(wishes).settle(waiting.get(3), "Wilki - Baśka", WishVisibility.SHOWN);
        verify(ai, times(2)).askWhatSong(anyString(), any());
        verify(wishes, times(1)).askLater(eq(7L), org.mockito.ArgumentMatchers.longThat(seconds -> seconds > 0));
        verify(wishes, never()).unanswered(any());
    }

    @Test
    void nothingWaiting_asksNothing() {
        when(wishes.waiting(anyInt())).thenReturn(List.of());
        check.checkWaiting();
        verify(ai, never()).askWhatSong(anyString(), any());
    }
}
