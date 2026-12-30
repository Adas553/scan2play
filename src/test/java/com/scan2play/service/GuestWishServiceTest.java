package com.scan2play.service;

import com.scan2play.model.GuestTheme;
import com.scan2play.model.WishVisibility;
import com.scan2play.service.GuestWishService.Voted;
import com.scan2play.service.GuestWishService.Written;
import com.scan2play.util.SongList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;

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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
    private final MockHttpSession session = new MockHttpSession();
    private GuestWishService service;

    @BeforeEach
    void setUp() {
        // 3 votes an address in its window
        service = new GuestWishService(wishes, check, plans, new GuestRequestLimiter(60, 10, 500, "", 3, java.time.Clock.systemUTC()));
        when(plans.blockedSongs(EVENT)).thenReturn(SongList.of("Akcent"));
        when(wishes.shown(EVENT)).thenReturn(List.of(new WishService.Shown(1, WishService.keyOf("Wilki - Baśka"), "Wilki - Baśka", 4),
                new WishService.Shown(2, WishService.keyOf("Kygo & Selena Gomez - It Ain't Me"), "Kygo & Selena Gomez - It Ain't Me", 2),
                new WishService.Shown(3, WishService.keyOf("Akcent - Gwiazda"), "Akcent - Gwiazda", 1)));
        when(wishes.shown(EVENT, 1)).thenReturn(Optional.of(new WishService.Shown(1, WishService.keyOf("Wilki - Baśka"), "Wilki - Baśka", 4)));
        when(wishes.shown(EVENT, 2)).thenReturn(Optional.of(new WishService.Shown(2, "k", "Kygo & Selena Gomez - It Ain't Me", 2)));
        when(wishes.shown(EVENT, 3)).thenReturn(Optional.of(new WishService.Shown(3, "a", "Akcent - Gwiazda", 1)));
        when(wishes.vote(anyLong(), anyLong(), anyBoolean())).thenReturn(true);
        when(wishes.add(anyString(), anyString(), any())).thenReturn(WishService.Added.ADDED);
        when(wishes.add(anyString(), anyString())).thenReturn(WishService.Added.ADDED);
    }

    private static WishService.Event event(int perGuest, boolean guestsVote) {
        return new WishService.Event(EVENT, "ABC12", TOKEN, "Wesele", WishService.today().plusDays(30), false, 7, Instant.now(),
                GuestTheme.CLASSIC, perGuest, guestsVote);
    }

    private Written write(String typed) {
        return service.write(event(3, true), typed, session, IP, PL);
    }

    private void aiSays(String typed, String named, WishVisibility visibility) {
        when(check.check(EVENT, typed, PL)).thenReturn(Optional.of(new WishCheck.Checked(named, visibility)));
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
        verify(wishes).add(TOKEN, "Król Lew - Hakuna Matata", WishVisibility.SHOWN);
        assertThat(service.left(event(3, true), session)).isEqualTo(2);

        assertRefused(write("Król Lew – hakuna matata"), "wish.note.repeated", "Król Lew - Hakuna Matata");
        aiSays("hakuna matata król lew", "Król Lew - Hakuna Matata", WishVisibility.SHOWN);
        assertRefused(write("hakuna matata król lew"), "wish.note.repeated", "Król Lew - Hakuna Matata");
        assertThat(service.left(event(3, true), session)).as("a repeated song takes none").isEqualTo(2);
    }

    @Test
    void aSongOnTheList_getsTheGuestsVote_withoutTheAi_andTakesNoneOfTheirSongs() {
        assertThat(write("Wilki – baska (Live)")).isEqualTo(new Written.Voted("Wilki - Baśka"));
        verify(wishes).vote(EVENT, 1, true);
        verify(check, never()).check(EVENT, "Wilki - baska (Live)", PL);
        assertThat(service.left(event(3, true), session)).isEqualTo(3);
        assertRefused(write("Wilki - Baśka"), "wish.note.voted", "Wilki - Baśka");
        assertThat(write("Kygo - It Ain't Me")).as("one artist of a duet").isEqualTo(new Written.Voted("Kygo & Selena Gomez - It Ain't Me"));

        // under the name the AI gave it
        MockHttpSession other = new MockHttpSession();
        assertThat(service.write(event(3, true), "wilki baska", other, IP, PL)).as("typed without the dash").isEqualTo(new Written.Voted("Wilki - Baśka"));
        other = new MockHttpSession();
        aiSays("baśka", "Wilki - Baśka", WishVisibility.SHOWN);
        assertThat(service.write(event(3, true), "baśka", other, IP, PL)).isEqualTo(new Written.Voted("Wilki - Baśka"));
        verify(wishes, never()).add(anyString(), anyString(), any());
    }

    @Test
    void aSongTheHostsDoNotWant_isRefused_alsoWhenOnlyTheAiKnowsIt() {
        assertRefused(write("Akcent - Przekorny los"), "wish.note.blocked");
        verify(check, never()).check(anyLong(), anyString(), any());
        aiSays("przekorny los", "Akcent - Przekorny los", WishVisibility.SHOWN);
        assertRefused(write("przekorny los"), "wish.note.blocked");
        verify(wishes, never()).add(anyString(), anyString(), any());
    }

    @Test
    void noSong_isNotKept_andGivesTheGuestsWordsBack() {
        when(check.check(EVENT, "dj jest słaby", PL)).thenReturn(Optional.empty());
        assertThat(write("dj jest słaby")).isEqualTo(new Written.NotASong("dj jest słaby"));
        verify(wishes, never()).add(anyString(), anyString(), any());
        assertThat(service.left(event(3, true), session)).isEqualTo(3);
    }

    @Test
    void theEventsGuestsNotVoting_theWishGoesToTheDjAlone_andTheAiIsNotAsked() {
        assertThat(service.write(event(1, false), "Wilki - Baśka", session, IP, PL))
                .isEqualTo(new Written.Kept("Wilki - Baśka", WishVisibility.DJ_ONLY));
        verify(wishes).add(TOKEN, "Wilki - Baśka");
        verify(check, never()).check(anyLong(), anyString(), any());
        assertRefused(service.write(event(1, false), "Kult - Arahja", session, IP, PL), "wish.note.per_guest", 1);
    }

    @Test
    void whatTheEventDoesNotTake_isSaid_andTakesNoneOfTheGuestsSongs() {
        aiSays("Kult - Arahja", "Kult - Arahja", WishVisibility.SHOWN);
        when(wishes.add(TOKEN, "Kult - Arahja", WishVisibility.SHOWN)).thenReturn(WishService.Added.FULL, WishService.Added.CLOSED);
        assertRefused(write("Kult - Arahja"), "wish.note.full");
        assertThat(write("Kult - Arahja")).isEqualTo(new Written.Closed());
        assertRefused(write(" "), "wish.note.empty");
        assertThat(service.left(event(3, true), session)).isEqualTo(3);
    }

    /** Each request has its own copy of the session: two songs at once would both be the guest's first. */
    @Test
    void aSecondSong_whileTheAiLooksAtTheFirst_isRefused() throws Exception {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        when(check.check(EVENT, "Kult - Arahja", PL)).thenAnswer(call -> {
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
        when(check.check(EVENT, "Kult - Celina", PL)).thenThrow(new IllegalStateException("boom"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> write("Kult - Celina")).isInstanceOf(IllegalStateException.class);
        aiSays("Kult - Polska", "Kult - Polska", WishVisibility.SHOWN);
        assertThat(write("Kult - Polska")).isInstanceOf(Written.Kept.class);
    }

    @Test
    void theList_isTheEventsSongs_withoutTheBlocked_theGuestsOwnAndVotedMarked() {
        aiSays("wilki", "Wilki - Baśka 2", WishVisibility.SHOWN);
        write("wilki");
        service.vote(event(3, true), 1, true, session, IP);
        List<WishService.Shown> shown = new ArrayList<>(wishes.shown(EVENT));
        shown.add(new WishService.Shown(9, WishService.keyOf("Wilki - Baśka 2"), "Wilki - Baśka 2", 1));
        for (int i = 10; i < 20; i++) {
            shown.add(new WishService.Shown(i, "a" + i, "Artysta - Piosenka " + i, 1));
        }
        when(wishes.shown(EVENT)).thenReturn(shown);

        GuestWishService.Songs songs = service.songsOf(event(3, true), session);
        assertThat(songs.shown()).hasSize(GuestWishService.SHOWN).startsWith(new GuestWishService.Row(1, "Wilki - Baśka", 4, false, true),
                new GuestWishService.Row(2, "Kygo & Selena Gomez - It Ain't Me", 2, false, false),
                new GuestWishService.Row(9, "Wilki - Baśka 2", 1, true, false));
        assertThat(songs.more()).extracting(GuestWishService.Row::id).containsExactly(17L, 18L, 19L);
        assertThat(songs.song(18)).isPresent();
        assertThat(songs.song(3)).as("the hosts do not want it").isEmpty();
        assertThat(songs.votable()).isTrue();

        GuestWishService.Songs visitors = service.songsOf(event(3, true), null);
        assertThat(visitors.shown()).as("a visitor without a session").noneMatch(row -> row.mine() || row.voted()).hasSize(10);
        when(wishes.shown(EVENT)).thenReturn(List.of(new WishService.Shown(9, WishService.keyOf("Wilki - Baśka 2"), "Wilki - Baśka 2", 1)));
        assertThat(service.songsOf(event(3, true), session).votable()).as("only their own").isFalse();
    }

    @Test
    void aVote_countsOnce_isTakenBack_andNeverGoesToTheGuestsOwnSong() {
        WishService.Event event = event(3, true);
        assertThat(service.vote(event, 1, true, session, IP)).isEqualTo(Voted.COUNTED);
        assertThat(service.vote(event, 1, true, session, IP)).as("a second tap").isEqualTo(Voted.COUNTED);
        verify(wishes, times(1)).vote(EVENT, 1, true);
        assertThat(service.vote(event, 1, false, session, IP)).isEqualTo(Voted.COUNTED);
        verify(wishes, times(1)).vote(EVENT, 1, false);
        assertThat(service.vote(event, 1, true, session, IP)).as("the address's limit").isEqualTo(Voted.TOO_MANY);

        String elsewhere = "198.51.100.1";
        assertThat(service.vote(event, 3, true, session, elsewhere)).as("the hosts do not want it").isEqualTo(Voted.GONE);
        assertThat(service.vote(event, 99, true, session, elsewhere)).as("no such song").isEqualTo(Voted.GONE);
        aiSays("it aint me", "Kygo - It Ain't Me 2", WishVisibility.SHOWN);
        when(wishes.shown(EVENT)).thenReturn(List.of());
        aiSays("Kygo - It Ain't Me", "Kygo - It Ain't Me", WishVisibility.SHOWN);
        assertThat(write("Kygo - It Ain't Me")).isInstanceOf(Written.Kept.class);
        assertThat(service.vote(event, 2, true, session, elsewhere)).as("their own, listed as the duet").isEqualTo(Voted.OWN);
        verify(wishes, never()).vote(EVENT, 2, true);
    }
}
