package com.scan2play.service;

import com.scan2play.model.GuestTheme;
import com.scan2play.model.WishVisibility;
import com.scan2play.service.GuestWishService.Voted;
import com.scan2play.service.GuestWishService.Written;
import com.scan2play.util.SongList;
import org.junit.jupiter.api.BeforeEach;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** One guest at an event whose guests vote (V94): what becomes of a song they type, and of their 👍. */
class GuestWishServiceTest {

    private static final long EVENT = 7L;
    private static final String TOKEN = "Wish_tok3n";
    private static final String IP = "203.0.113.7";
    private static final Locale PL = Locale.forLanguageTag("pl");

    private final WishService wishes = mock(WishService.class);
    private final WishCheck check = mock(WishCheck.class);
    private final EventPlanService plans = mock(EventPlanService.class);
    private static final String GUEST = "one-guest";
    private static final String OTHER = "another-guest";

    private GuestWishService service;

    @BeforeEach
    void setUp() {
        // 3 votes an address in its window
        service = new GuestWishService(wishes, check, plans, new GuestRequestLimiter(60, 10, 500, "", 3, java.time.Clock.systemUTC()));
        when(plans.blockedSongs(EVENT)).thenReturn(SongList.of("Akcent"));
        when(wishes.shown(EVENT)).thenReturn(List.of(new WishService.Shown(1, "Wilki - Baśka", 4),
                new WishService.Shown(2, "Kygo & Selena Gomez - It Ain't Me", 2),
                new WishService.Shown(3, "Akcent - Gwiazda", 1)));
        when(wishes.shown(EVENT, 1)).thenReturn(Optional.of(new WishService.Shown(1, "Wilki - Baśka", 4)));
        when(wishes.shown(EVENT, 2)).thenReturn(Optional.of(new WishService.Shown(2, "Kygo & Selena Gomez - It Ain't Me", 2)));
        when(wishes.shown(EVENT, 3)).thenReturn(Optional.of(new WishService.Shown(3, "Akcent - Gwiazda", 1)));
        when(wishes.byToken(TOKEN)).thenReturn(Optional.of(event(3, true)));
        RememberedChoices.of(wishes);
    }

    private static WishService.Event event(int perGuest, boolean guestsVote) {
        return new WishService.Event(EVENT, "ABC12", TOKEN, "Wesele", WishService.today().plusDays(30), false, 7, Instant.now(),
                GuestTheme.CLASSIC, perGuest, guestsVote);
    }

    private Written write(String typed) {
        return service.write(event(3, true), typed, GUEST, IP, PL);
    }

    private void aiSays(String typed, String named, WishVisibility visibility) {
        when(check.check(any(), eq(typed), eq(PL))).thenReturn(Optional.of(new WishCheck.Checked(named, visibility)));
    }

    /** The refusal's message and what it names. */
    private static void assertRefused(Written written, String key, Object... args) {
        assertThat(written).isInstanceOfSatisfying(Written.Refused.class, refused -> {
            assertThat(refused.messageKey()).isEqualTo(key);
            assertThat(refused.args()).containsExactly(args);
        });
    }

    @Test
    void aNewSong_isKeptUnderTheAisName_andIsTheGuestsOwn() {
        aiSays("hakuna matata", "Król Lew - Hakuna Matata", WishVisibility.SHOWN);
        assertThat(write(" hakuna matata ")).isEqualTo(new Written.Kept("Król Lew - Hakuna Matata", WishVisibility.SHOWN));
        verify(wishes).add(TOKEN, "Król Lew - Hakuna Matata", WishVisibility.SHOWN, GUEST);
        assertThat(service.left(event(3, true), GUEST)).isEqualTo(2);

        assertRefused(write("Król Lew – hakuna matata"), "wish.note.repeated", "Król Lew - Hakuna Matata");
        aiSays("hakuna matata król lew", "Król Lew - Hakuna Matata", WishVisibility.SHOWN);
        assertRefused(write("hakuna matata król lew"), "wish.note.repeated", "Król Lew - Hakuna Matata");
        assertThat(service.left(event(3, true), GUEST)).as("a repeated song takes none").isEqualTo(2);
    }

    @Test
    void aSongOnTheList_getsTheGuestsVote_withoutTheAi_andTakesNoneOfTheirSongs() {
        assertThat(write("Wilki – baska (Live)")).isEqualTo(new Written.Voted("Wilki - Baśka"));
        verify(wishes).wroteListed(EVENT, 1, GUEST);
        verify(check, never()).check(any(), eq("Wilki - baska (Live)"), eq(PL));
        assertThat(service.left(event(3, true), GUEST)).isEqualTo(3);
        assertRefused(write("Wilki - Baśka"), "wish.note.voted", "Wilki - Baśka");
        assertThat(write("Kygo - It Ain't Me")).as("one artist of a duet").isEqualTo(new Written.Voted("Kygo & Selena Gomez - It Ain't Me"));

        // under the name the AI gave it
        assertThat(service.write(event(3, true), "wilki baska", OTHER, IP, PL)).as("typed without the dash").isEqualTo(new Written.Voted("Wilki - Baśka"));
        aiSays("baśka", "Wilki - Baśka", WishVisibility.SHOWN);
        assertThat(service.write(event(3, true), "baśka", "a third one", IP, PL)).isEqualTo(new Written.Voted("Wilki - Baśka"));
        verify(wishes, never()).add(anyString(), anyString(), any(), any());
    }

    @Test
    void aSongTheHostsDoNotWant_isRefused_alsoWhenOnlyTheAiKnowsIt() {
        assertRefused(write("Akcent - Przekorny los"), "wish.note.blocked");
        verify(check, never()).check(any(), anyString(), any());
        aiSays("przekorny los", "Akcent - Przekorny los", WishVisibility.SHOWN);
        assertRefused(write("przekorny los"), "wish.note.blocked");
        verify(wishes, never()).add(anyString(), anyString(), any(), any());
    }

    @Test
    void noSong_isNotKept_andGivesTheGuestsWordsBack() {
        when(check.check(any(), eq("dj jest słaby"), eq(PL))).thenReturn(Optional.empty());
        assertThat(write("dj jest słaby")).isEqualTo(new Written.NotASong("dj jest słaby"));
        verify(wishes, never()).add(anyString(), anyString(), any(), any());
        assertThat(service.left(event(3, true), GUEST)).isEqualTo(3);
    }

    @Test
    void theEventsGuestsNotVoting_theWishGoesToTheDjAlone_andTheAiIsNotAsked() {
        assertThat(service.write(event(1, false), "Wilki - Baśka", GUEST, IP, PL))
                .isEqualTo(new Written.Kept("Wilki - Baśka", WishVisibility.DJ_ONLY));
        verify(wishes).add(TOKEN, "Wilki - Baśka", WishVisibility.DJ_ONLY, GUEST);
        verify(check, never()).check(any(), anyString(), any());
        assertRefused(service.write(event(1, false), "Kult - Arahja", GUEST, IP, PL), "wish.note.per_guest", 1);
    }

    @Test
    void whatTheEventDoesNotTake_isSaid_andTakesNoneOfTheGuestsSongs() {
        aiSays("Kult - Arahja", "Kult - Arahja", WishVisibility.SHOWN);
        doReturn(WishService.Added.FULL, WishService.Added.CLOSED, WishService.Added.REPEATED, WishService.Added.ENOUGH)
                .when(wishes).add(TOKEN, "Kult - Arahja", WishVisibility.SHOWN, GUEST);
        assertRefused(write("Kult - Arahja"), "wish.note.full");
        assertThat(write("Kult - Arahja")).isEqualTo(new Written.Closed());
        assertRefused(write("Kult - Arahja"), "wish.note.repeated", "Kult - Arahja");
        assertRefused(write("Kult - Arahja"), "wish.note.per_guest", 3);
        assertRefused(write(" "), "wish.note.empty");
        assertThat(service.left(event(3, true), GUEST)).isEqualTo(3);
    }

    /** Nothing is asked about a wish the event will not take: the collecting has ended, its day has passed, it is full. */
    @Test
    void aWishTheEventCannotTake_costsNoQuestionToTheAi() {
        WishService.Event open = event(3, true);
        assertThat(service.write(new WishService.Event(EVENT, "ABC12", TOKEN, "Wesele", open.date(), true, 7, Instant.now(), GuestTheme.CLASSIC, 3,
                true), "Kult - Arahja", GUEST, IP, PL)).as("closed").isEqualTo(new Written.Closed());
        assertThat(service.write(new WishService.Event(EVENT, "ABC12", TOKEN, "Wesele", WishService.today().minusDays(1), false, 7, Instant.now(),
                GuestTheme.CLASSIC, 3, true), "Kult - Arahja", GUEST, IP, PL)).as("the day after").isEqualTo(new Written.Closed());
        WishService.Event full = new WishService.Event(EVENT, "ABC12", TOKEN, "Wesele", open.date(), false, WishService.MAX_WISHES, Instant.now(),
                GuestTheme.CLASSIC, 3, true);
        assertRefused(service.write(full, "Kult - Arahja", GUEST, IP, PL), "wish.note.full");
        assertThat(service.write(full, "Wilki - Baśka", GUEST, IP, PL)).as("a vote needs no room").isEqualTo(new Written.Voted("Wilki - Baśka"));
        verify(check, never()).check(any(), anyString(), any());
        verify(wishes, never()).add(anyString(), anyString(), any(), any());
    }

    /** A guest gave a song their 👍, the DJ hid it: written now, it would count the guest twice — and nothing says it is hidden. */
    @Test
    void aSongTheGuestVotedFor_hiddenSince_isNotTakenAsTheirWishToo() {
        service.vote(event(3, true), 1, true, GUEST, IP);
        when(wishes.shown(EVENT)).thenReturn(List.of());
        assertRefused(write("wilki – baska"), "wish.note.voted", "Wilki - Baśka");
        aiSays("baśka", "Wilki - Baśka", WishVisibility.SHOWN);
        assertRefused(write("baśka"), "wish.note.voted", "Wilki - Baśka");
        verify(wishes, never()).add(anyString(), anyString(), any(), any());
        aiSays("Wilki - Baśka", "Wilki - Baśka", WishVisibility.SHOWN);
        assertThat(service.write(event(3, true), "Wilki - Baśka", OTHER, IP, PL)).as("another guest").isInstanceOf(Written.Kept.class);
    }

    /** Each song sent at once would cost a check, however few of them the guest may write. */
    @Test
    void aSecondSong_whileTheAiLooksAtTheFirst_isRefused() throws Exception {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        when(check.check(any(), eq("Kult - Arahja"), eq(PL))).thenAnswer(call -> {
            asked.countDown();
            assertThat(answer.await(10, TimeUnit.SECONDS)).isTrue();
            return Optional.of(new WishCheck.Checked("Kult - Arahja", WishVisibility.SHOWN));
        });
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<Written> first = pool.submit(() -> write("Kult - Arahja"));
            assertThat(asked.await(10, TimeUnit.SECONDS)).isTrue();
            assertRefused(write("Dżem - Whisky"), "wish.note.sending");
            answer.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isInstanceOf(Written.Kept.class);
        } finally {
            answer.countDown();
            pool.shutdownNow();
        }
        aiSays("Dżem - Whisky", "Dżem - Whisky", WishVisibility.SHOWN);
        assertThat(write("Dżem - Whisky")).as("the first answered").isInstanceOf(Written.Kept.class);

        // the AI's failure lets the next one through too
        when(check.check(any(), eq("Kult - Celina"), eq(PL))).thenThrow(new IllegalStateException("boom"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> write("Kult - Celina")).isInstanceOf(IllegalStateException.class);
        aiSays("Kult - Polska", "Kult - Polska", WishVisibility.SHOWN);
        assertThat(write("Kult - Polska")).isInstanceOf(Written.Kept.class);
    }

    @Test
    void theList_isTheEventsSongs_withoutTheBlocked_theGuestsOwnAndVotedMarked() {
        aiSays("wilki", "Wilki - Baśka 2", WishVisibility.SHOWN);
        write("wilki");
        service.vote(event(3, true), 1, true, GUEST, IP);
        List<WishService.Shown> shown = new ArrayList<>(wishes.shown(EVENT));
        shown.add(new WishService.Shown(9, "Wilki - Baśka 2", 1));
        for (int i = 10; i < 20; i++) {
            shown.add(new WishService.Shown(i, "Artysta - Piosenka " + i, 1));
        }
        when(wishes.shown(EVENT)).thenReturn(shown);

        GuestWishService.Songs songs = service.songsOf(event(3, true), GUEST);
        assertThat(songs.shown()).hasSize(GuestWishService.SHOWN).startsWith(new GuestWishService.Row(1, "Wilki - Baśka", 4, false, true),
                new GuestWishService.Row(2, "Kygo & Selena Gomez - It Ain't Me", 2, false, false),
                new GuestWishService.Row(9, "Wilki - Baśka 2", 1, true, false));
        assertThat(songs.more()).extracting(GuestWishService.Row::id).containsExactly(17L, 18L, 19L);
        assertThat(songs.song(18)).isPresent();
        assertThat(songs.song(3)).as("the hosts do not want it").isEmpty();
        assertThat(songs.votable()).isTrue();

        GuestWishService.Songs visitors = service.songsOf(event(3, true), null);
        assertThat(visitors.shown()).as("a visitor nobody knows").noneMatch(row -> row.mine() || row.voted()).hasSize(10);
        when(wishes.shown(EVENT)).thenReturn(List.of(new WishService.Shown(9, "Wilki - Baśka 2", 1)));
        assertThat(service.songsOf(event(3, true), GUEST).votable()).as("only their own").isFalse();
    }

    @Test
    void aVote_countsOnce_isTakenBack_andNeverGoesToTheGuestsOwnSong() {
        WishService.Event event = event(3, true);
        assertThat(service.vote(event, 1, true, GUEST, IP)).isEqualTo(Voted.COUNTED);
        assertThat(service.songsOf(event, GUEST).song(1).orElseThrow().voted()).isTrue();
        assertThat(service.vote(event, 1, false, GUEST, IP)).isEqualTo(Voted.COUNTED);
        assertThat(service.songsOf(event, GUEST).song(1).orElseThrow().voted()).isFalse();
        assertThat(service.vote(event, 1, true, GUEST, IP)).isEqualTo(Voted.COUNTED);
        assertThat(service.vote(event, 1, true, GUEST, IP)).as("the address's limit").isEqualTo(Voted.TOO_MANY);

        String elsewhere = "198.51.100.1";
        assertThat(service.vote(event, 3, true, GUEST, elsewhere)).as("the hosts do not want it").isEqualTo(Voted.GONE);
        assertThat(service.vote(event, 99, true, GUEST, elsewhere)).as("no such song").isEqualTo(Voted.GONE);
        aiSays("it aint me", "Kygo - It Ain't Me 2", WishVisibility.SHOWN);
        when(wishes.shown(EVENT)).thenReturn(List.of());
        aiSays("Kygo - It Ain't Me", "Kygo - It Ain't Me", WishVisibility.SHOWN);
        assertThat(write("Kygo - It Ain't Me")).isInstanceOf(Written.Kept.class);
        assertThat(service.vote(event, 2, true, GUEST, elsewhere)).as("their own, listed as the duet").isEqualTo(Voted.OWN);
        verify(wishes, never()).vote(EVENT, 2, true, GUEST);
        doReturn(WishService.Vote.OWN, WishService.Vote.GONE).when(wishes).vote(EVENT, 2, true, OTHER);
        assertThat(service.vote(event, 2, true, OTHER, "198.51.100.2")).as("their own, under another name by now").isEqualTo(Voted.OWN);
        assertThat(service.vote(event, 2, true, OTHER, "198.51.100.2")).as("hidden this very moment").isEqualTo(Voted.GONE);
    }
}
