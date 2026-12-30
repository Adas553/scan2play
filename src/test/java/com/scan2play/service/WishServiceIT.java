package com.scan2play.service;

import com.scan2play.PostgresIntegrationTest;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.GuestTheme;
import com.scan2play.model.WishVisibility;
import com.scan2play.repository.PartySettingsRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "Życzenia przed imprezą" (V68) on a real PostgreSQL: a wish counts once under guests writing at once — the song's row and the
 * event's count —, the event's ceiling holds under them too, the same song typed two ways is one row, a closed or past event takes
 * nothing, a party has at most five open events, the events go with the party and follow its new code, and the purge deletes them a
 * week after their day.
 */
class WishServiceIT extends PostgresIntegrationTest {

    @Autowired WishService wishes;
    @Autowired PartySettingsRepository parties;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    private String party() {
        String code = newPartyCode('W');
        parties.saveAndFlush(PartySettingsEntity.builder().partyCode(code).ownerId("wish-" + code).active(true).build());
        return code;
    }

    private WishService.Event event(String party) {
        return wishes.create(party, "Wesele Ani i Kuby", WishService.today().plusDays(30), GuestTheme.CLASSIC, WishService.PER_GUEST).orElseThrow();
    }

    @Test
    void aWish_isCounted_andTheSameSongTypedTwoWays_isOneRow() {
        WishService.Event event = event(party());
        assertThat(wishes.add(event.token(), "Wilki – Baśka")).isEqualTo(WishService.Added.ADDED);
        assertThat(wishes.add(event.token(), "wilki - baska (Radio Edit)")).isEqualTo(WishService.Added.ADDED);
        assertThat(wishes.add(event.token(), "Daft Punk - One More Time")).isEqualTo(WishService.Added.ADDED);
        assertThat(wishes.add(event.token(), "coś od zenka")).isEqualTo(WishService.Added.ADDED);
        assertThat(wishes.add(event.token(), "   ")).isEqualTo(WishService.Added.EMPTY);

        assertThat(wishes.wishes(event.id())).containsExactly(
                new WishService.Wish("Wilki - Baśka", 2, true),
                new WishService.Wish("Daft Punk - One More Time", 1, true),
                new WishService.Wish("coś od zenka", 1, false));
        assertThat(wishes.songs(event.id())).isEqualTo(3);
        assertThat(wishes.event(event.partyCode(), event.id()).orElseThrow().wishCount()).as("every wish, the empty one not").isEqualTo(4);
    }

    /** "Popraw" of a wish to check: its votes go to the song's row — a new one, or the one the event has, under that one's name. */
    @Test
    void aWishToCheck_corrected_goesToTheSongs_withItsVotes() {
        String party = party();
        WishService.Event event = event(party);
        for (String song : List.of("Hakuna Matata!", "hakuna matata", "baśka", "Wilki - Baśka", "Wilki - Baśka", "coś od zenka")) {
            wishes.add(event.token(), song);
        }
        assertThat(wishes.correct(party, event.id(), "baśka", " wilki – BASKA (Live) ")).as("under the name the event has it by")
                .contains(new WishService.Correction(WishService.Corrected.CORRECTED, "Wilki - Baśka"));
        assertThat(wishes.correct(party, event.id(), "Hakuna Matata!", "Król Lew – Hakuna Matata"))
                .contains(new WishService.Correction(WishService.Corrected.CORRECTED, "Król Lew - Hakuna Matata"));
        List<WishService.Wish> after = List.of(new WishService.Wish("Wilki - Baśka", 3, true),
                new WishService.Wish("Król Lew - Hakuna Matata", 2, true), new WishService.Wish("coś od zenka", 1, false));
        assertThat(wishes.wishes(event.id())).containsExactlyElementsOf(after);
        assertThat(wishes.event(party, event.id()).orElseThrow().wishCount()).as("as many wishes as before").isEqualTo(6);

        for (String notNamed : List.of("", "Zenek Martyniuk", "- Gwiazda", "!! - Gwiazda", "Akcent - (Live)")) {
            assertThat(wishes.correct(party, event.id(), "coś od zenka", notNamed).orElseThrow().result()).as("\"" + notNamed + "\"")
                    .isEqualTo(WishService.Corrected.NOT_NAMED);
        }
        assertThat(wishes.correct(party, event.id(), "hakuna matata", "Król Lew - Hakuna Matata").orElseThrow().result())
                .as("corrected already, from another tab").isEqualTo(WishService.Corrected.GONE);
        assertThat(wishes.correct(party, event.id(), "Wilki - Baśka", "Kult - Arahja").orElseThrow().result())
                .as("a song a guest named stays as written").isEqualTo(WishService.Corrected.GONE);
        assertThat(wishes.correct(party(), event.id(), "coś od zenka", "Akcent - Gwiazda")).as("another party").isEmpty();
        assertThat(wishes.wishes(event.id())).containsExactlyElementsOf(after);
    }

    /** "Usuń" of a wish to check: the row goes, and its votes from the event's count — a full event has room again. */
    @Test
    void aWishToCheck_removed_goesWithItsVotes_andMakesRoom() {
        String party = party();
        WishService.Event event = event(party);
        for (String song : List.of("sto lat", "Sto lat!", "Wilki - Baśka")) {
            wishes.add(event.token(), song);
        }
        assertThat(wishes.remove(party(), event.id(), "sto lat")).as("another party").isEmpty();
        assertThat(wishes.remove(party, event.id(), "Wilki - Baśka")).as("not a song a guest named").contains(false);
        assertThat(wishes.event(party, event.id()).orElseThrow().wishCount()).isEqualTo(3);

        jdbc.update("UPDATE wish_event SET wish_count = ? WHERE id = ?", WishService.MAX_WISHES, event.id());
        assertThat(wishes.add(event.token(), "Kult - Arahja")).isEqualTo(WishService.Added.FULL);
        assertThat(wishes.remove(party, event.id(), "sto lat")).contains(true);
        assertThat(wishes.remove(party, event.id(), "sto lat")).as("a second click").contains(false);
        assertThat(wishes.event(party, event.id()).orElseThrow().wishCount()).isEqualTo(WishService.MAX_WISHES - 2);
        assertThat(wishes.add(event.token(), "Kult - Arahja")).isEqualTo(WishService.Added.ADDED);
        assertThat(wishes.wishes(event.id())).extracting(WishService.Wish::songName).containsExactly("Wilki - Baśka", "Kult - Arahja");
    }

    /** Guests writing while the DJ corrects and removes: no deadlock, and no vote lost or counted twice. */
    @Test
    void correctingAndRemoving_whileGuestsWrite_losesNoVote() throws Exception {
        String party = party();
        WishService.Event event = event(party);
        java.util.concurrent.atomic.AtomicInteger turn = new java.util.concurrent.atomic.AtomicInteger();
        atOnce(12, () -> {
            for (int i = 0; i < 25; i++) {
                switch (turn.getAndIncrement() % 6) {
                    case 0 -> wishes.correct(party, event.id(), "baśka", "Wilki - Baśka");
                    case 1 -> wishes.remove(party, event.id(), "sto lat");
                    case 2 -> wishes.add(event.token(), "Wilki - Baśka");
                    case 3 -> wishes.add(event.token(), "sto lat");
                    default -> wishes.add(event.token(), "baśka");
                }
            }
            return true;
        });
        wishes.correct(party, event.id(), "baśka", "Wilki - Baśka");
        wishes.remove(party, event.id(), "sto lat");
        assertThat(wishes.wishes(event.id())).as("300 turns: 50 of the song, 100 of its title alone")
                .containsExactly(new WishService.Wish("Wilki - Baśka", 150, true));
        assertThat(wishes.event(party, event.id()).orElseThrow().wishCount()).isEqualTo(150);
    }

    private long idOf(WishService.Event event, String song) {
        return wishes.shown(event.id()).stream().filter(one -> one.songName().equals(song)).findFirst().orElseThrow().id();
    }

    /** The guests' list (V94): only what they may see and is named, the most wanted first, the newest first among equal ones. */
    @Test
    void theGuestsList_hasTheSongsShown_theirVotesCountedWithTheWishes() {
        String party = party();
        WishService.Event event = event(party);
        assertThat(event.guestsVote()).as("a new event's guests vote").isTrue();
        wishes.add(event.token(), "Kult - Arahja", WishVisibility.SHOWN);
        wishes.add(event.token(), "Wilki - Baśka", WishVisibility.SHOWN);
        wishes.add(event.token(), "Dżem - Whisky", WishVisibility.WAITING);
        wishes.add(event.token(), "Akcent - Gwiazda");
        wishes.add(event.token(), "sto lat", WishVisibility.SHOWN);
        assertThat(wishes.shown(event.id())).extracting(WishService.Shown::songName).containsExactly("Wilki - Baśka", "Kult - Arahja");

        long kult = idOf(event, "Kult - Arahja");
        assertThat(wishes.vote(event.id(), kult, true)).isTrue();
        assertThat(wishes.vote(event.id(), kult, true)).isTrue();
        assertThat(wishes.shown(event.id())).containsExactly(new WishService.Shown(kult, WishService.keyOf("Kult - Arahja"), "Kult - Arahja", 3),
                new WishService.Shown(idOf(event, "Wilki - Baśka"), WishService.keyOf("Wilki - Baśka"), "Wilki - Baśka", 1));
        assertThat(wishes.shown(event.id(), kult)).map(WishService.Shown::votes).contains(3);
        assertThat(wishes.votes(event.id())).isEqualTo(2);
        assertThat(wishes.namedWishes(event.id())).as("the DJ reads the two together").startsWith(new WishService.Wish("Kult - Arahja", 3, true));
        assertThat(wishes.wishes(event.id()).getFirst()).isEqualTo(new WishService.Wish("Kult - Arahja", 3, true));
        assertThat(wishes.event(party, event.id()).orElseThrow().wishCount()).as("a vote fills no event").isEqualTo(5);

        assertThat(wishes.vote(event.id(), kult, false)).isTrue();
        assertThat(wishes.votes(event.id())).isEqualTo(1);
        assertThat(wishes.visibilities(event.id())).isEqualTo(Map.of("Kult - Arahja", WishVisibility.SHOWN, "Wilki - Baśka", WishVisibility.SHOWN,
                "Dżem - Whisky", WishVisibility.WAITING, "Akcent - Gwiazda", WishVisibility.DJ_ONLY));
    }

    /** A 👍 only on a song of that event's list, while its guests vote and it collects. */
    @Test
    void aVote_countsOnlyOnAShownSong_ofAnOpenEventWhoseGuestsVote() {
        String party = party();
        WishService.Event event = event(party);
        WishService.Event other = event(party);
        wishes.add(event.token(), "Kult - Arahja", WishVisibility.SHOWN);
        long kult = idOf(event, "Kult - Arahja");
        assertThat(wishes.vote(other.id(), kult, true)).as("another event's song").isFalse();
        assertThat(wishes.shown(other.id(), kult)).isEmpty();

        assertThat(wishes.setShown(party(), event.id(), "Kult - Arahja", false)).as("another party's DJ").isFalse();
        assertThat(wishes.setShown(party, event.id(), "sto lat", false)).as("no such song").isFalse();
        assertThat(wishes.setShown(party, event.id(), "kult – arahja", false)).isTrue();
        assertThat(wishes.vote(event.id(), kult, true)).as("hidden").isFalse();
        assertThat(wishes.shown(event.id())).isEmpty();
        assertThat(wishes.setShown(party, event.id(), "Kult - Arahja", true)).isTrue();

        assertThat(wishes.setGuestsVote(party(), event.id(), false)).as("another party's DJ").isFalse();
        assertThat(wishes.setGuestsVote(party, event.id(), false)).isTrue();
        assertThat(wishes.event(party, event.id()).orElseThrow().guestsVote()).isFalse();
        assertThat(wishes.vote(event.id(), kult, true)).as("the voting switched off").isFalse();
        assertThat(wishes.setGuestsVote(party, event.id(), true)).isTrue();
        assertThat(wishes.vote(event.id(), kult, true)).isTrue();

        wishes.close(party, event.id());
        assertThat(wishes.vote(event.id(), kult, true)).as("closed").isFalse();
        wishes.reopen(party, event.id());
        jdbc.update("UPDATE wish_event SET event_date = ? WHERE id = ?", java.sql.Date.valueOf(WishService.today().minusDays(1)), event.id());
        assertThat(wishes.vote(event.id(), kult, true)).as("past").isFalse();
        assertThat(wishes.votes(event.id())).isEqualTo(1);
    }

    /** One song written by guests with different visibilities: the wider one wins, what the DJ hid stays hidden. */
    @Test
    void theSameSongWrittenAgain_isShown_butNeverOneTheDjHid() {
        String party = party();
        WishService.Event event = event(party);
        wishes.add(event.token(), "Kult - Arahja");
        wishes.add(event.token(), "Kult - Arahja", WishVisibility.WAITING);
        assertThat(wishes.visibilities(event.id())).containsEntry("Kult - Arahja", WishVisibility.WAITING);
        wishes.add(event.token(), "Kult - Arahja", WishVisibility.SHOWN);
        wishes.add(event.token(), "Kult - Arahja", WishVisibility.WAITING);
        assertThat(wishes.visibilities(event.id())).containsEntry("Kult - Arahja", WishVisibility.SHOWN);
        wishes.setShown(party, event.id(), "Kult - Arahja", false);
        wishes.add(event.token(), "Kult - Arahja", WishVisibility.SHOWN);
        assertThat(wishes.visibilities(event.id())).containsEntry("Kult - Arahja", WishVisibility.HIDDEN);

        // "Popraw": the DJ's own words are for the guests to see, with the votes the song has
        wishes.setShown(party, event.id(), "Kult - Arahja", true);
        wishes.vote(event.id(), idOf(event, "Kult - Arahja"), true);
        wishes.add(event.token(), "arahja");
        wishes.correct(party, event.id(), "arahja", "Kult - Arahja");
        wishes.add(event.token(), "whisky");
        wishes.correct(party, event.id(), "whisky", "Dżem - Whisky");
        assertThat(wishes.shown(event.id())).extracting(WishService.Shown::songName, WishService.Shown::votes)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Kult - Arahja", 7), org.assertj.core.groups.Tuple.tuple("Dżem - Whisky", 1));
        assertThat(wishes.votes(event.id())).isEqualTo(1);
    }

    /** "Pokaż je gościom": the songs written for the DJ alone, not the ones waiting for the AI, hidden or without an artist. */
    @Test
    void theSongsWrittenForTheDjAlone_areShownAllAtOnce() {
        String party = party();
        WishService.Event event = event(party);
        for (String song : List.of("Kult - Arahja", "Wilki - Baśka", "sto lat", "Akcent - Gwiazda")) {
            wishes.add(event.token(), song);
        }
        wishes.add(event.token(), "Dżem - Whisky", WishVisibility.WAITING);
        wishes.setShown(party, event.id(), "Akcent - Gwiazda", false);
        assertThat(wishes.showEarlier(party(), event.id())).as("another party's DJ").isEmpty();
        assertThat(wishes.showEarlier(party, event.id())).contains(2);
        assertThat(wishes.showEarlier(party, event.id())).contains(0);
        assertThat(wishes.shown(event.id())).extracting(WishService.Shown::songName).containsExactlyInAnyOrder("Kult - Arahja", "Wilki - Baśka");
    }

    /** What waited for the AI: of open events whose guests vote; its answer names the song, joined to the one the event has. */
    @Test
    void aWaitingWish_isSettled_underTheAisName_onceAndOnlyWhileItWaits() {
        String party = party();
        WishService.Event event = event(party);
        wishes.add(event.token(), "Wilki - Baśka", WishVisibility.SHOWN);
        wishes.add(event.token(), "baśka", WishVisibility.WAITING);
        wishes.add(event.token(), "dj jest słaby", WishVisibility.WAITING);
        wishes.add(event.token(), "Kult - Arahja", WishVisibility.WAITING);
        List<WishService.Waiting> waiting = wishes.waiting(1000).stream().filter(one -> one.eventId() == event.id()).toList();
        assertThat(waiting).extracting(WishService.Waiting::songName).containsExactlyInAnyOrder("baśka", "dj jest słaby", "Kult - Arahja");
        wishes.setGuestsVote(party, event.id(), false);
        assertThat(wishes.waiting(1000)).as("no list, no question").noneMatch(one -> one.eventId() == event.id());
        wishes.setGuestsVote(party, event.id(), true);
        assertThat(wishes.waiting(1)).hasSize(1);

        WishService.Waiting title = new WishService.Waiting(event.id(), "baśka");
        wishes.settle(title, "Wilki - Baśka", WishVisibility.SHOWN);
        wishes.settle(title, "Wilki - Baśka", WishVisibility.SHOWN);
        wishes.settle(new WishService.Waiting(event.id(), "dj jest słaby"), "dj jest słaby", WishVisibility.HIDDEN);
        wishes.setShown(party, event.id(), "Kult - Arahja", false);
        wishes.settle(new WishService.Waiting(event.id(), "Kult - Arahja"), "Kult - Arahja", WishVisibility.SHOWN);
        assertThat(wishes.shown(event.id())).extracting(WishService.Shown::songName, WishService.Shown::votes)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Wilki - Baśka", 2));
        assertThat(wishes.visibilities(event.id())).as("hidden by the DJ meanwhile").containsEntry("Kult - Arahja", WishVisibility.HIDDEN);
        assertThat(wishes.waiting(1000)).noneMatch(one -> one.eventId() == event.id());
        assertThat(wishes.event(party, event.id()).orElseThrow().wishCount()).isEqualTo(4);
    }

    /** Guests voting and writing while the DJ hides, shows and corrects and the AI's answers come: no deadlock, no vote lost. */
    @Test
    void votingWhileEverythingElseHappens_losesNoVote() throws Exception {
        String party = party();
        WishService.Event event = event(party);
        wishes.add(event.token(), "Wilki - Baśka", WishVisibility.SHOWN);
        long id = idOf(event, "Wilki - Baśka");
        java.util.concurrent.atomic.AtomicInteger turn = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger counted = new java.util.concurrent.atomic.AtomicInteger();
        atOnce(12, () -> {
            for (int i = 0; i < 28; i++) {
                switch (turn.getAndIncrement() % 7) {
                    case 0 -> wishes.setShown(party, event.id(), "Wilki - Baśka", false);
                    case 1 -> wishes.setShown(party, event.id(), "Wilki - Baśka", true);
                    case 2 -> wishes.add(event.token(), "baśka", WishVisibility.WAITING);
                    case 3 -> wishes.settle(new WishService.Waiting(event.id(), "baśka"), "Wilki - Baśka", WishVisibility.SHOWN);
                    case 4 -> wishes.correct(party, event.id(), "baśka", "Wilki - Baśka");
                    default -> counted.addAndGet(wishes.vote(event.id(), id, true) ? 1 : 0);
                }
            }
            return true;
        });
        wishes.correct(party, event.id(), "baśka", "Wilki - Baśka");
        assertThat(counted.get()).isPositive();
        assertThat(wishes.votes(event.id())).isEqualTo(counted.get());
        assertThat(wishes.wishes(event.id())).as("336 turns: 48 of the title alone, and the first")
                .containsExactly(new WishService.Wish("Wilki - Baśka", 49 + counted.get(), true));
    }

    /**
     * The AI's name for a wish that waited, while the DJ's "Popraw" has the event: it waits for the event holding no song. A song new to
     * the list is where it matters: its row needs the event's (the foreign key), so with the wish's row taken first the two would each
     * wait for the other.
     */
    @Test
    void aWaitingWish_isSettled_afterTheDjsCorrection_holdingNoSongMeanwhile() throws Exception {
        String party = party();
        WishService.Event event = event(party);
        wishes.add(event.token(), "baśka", WishVisibility.WAITING);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> settled = new TransactionTemplate(transactions).execute(status -> {
                jdbc.queryForList("SELECT id FROM wish_event WHERE id = ? FOR UPDATE", event.id());
                Future<?> waits = pool.submit(() -> wishes.settle(new WishService.Waiting(event.id(), "baśka"), "Wilki - Baśka", WishVisibility.SHOWN));
                awaitLockWaiters(jdbc, 1);
                assertThat(jdbc.queryForList("SELECT id FROM guest_wish WHERE event_id = ? FOR UPDATE SKIP LOCKED", event.id()))
                        .as("the song is free").hasSize(1);
                return waits;
            });
            settled.get();
        } finally {
            pool.shutdownNow();
        }
        assertThat(wishes.shown(event.id())).extracting(WishService.Shown::songName).containsExactly("Wilki - Baśka");
    }

    /** Fifty guests writing the same song at the same moment: fifty, in one row, and the event's count fifty too. */
    @Test
    void guestsWritingAtOnce_areEachCounted() throws Exception {
        WishService.Event event = event(party());
        List<WishService.Added> answers = atOnce(50, () -> wishes.add(event.token(), "ABBA - Dancing Queen"));
        assertThat(answers).containsOnly(WishService.Added.ADDED);
        assertThat(wishes.wishes(event.id())).containsExactly(new WishService.Wish("ABBA - Dancing Queen", 50, true));
        assertThat(wishes.event(event.partyCode(), event.id()).orElseThrow().wishCount()).isEqualTo(50);
    }

    /** One place left and ten guests at once: one gets it, the others hear the event is full — never 2 001. */
    @Test
    void theEventsCeiling_holdsUnderGuestsWritingAtOnce() throws Exception {
        WishService.Event event = event(party());
        jdbc.update("UPDATE wish_event SET wish_count = ? WHERE id = ?", WishService.MAX_WISHES - 1, event.id());
        List<WishService.Added> answers = atOnce(10, () -> wishes.add(event.token(), "Queen - Don't Stop Me Now"));
        assertThat(answers).filteredOn(answer -> answer == WishService.Added.ADDED).hasSize(1);
        assertThat(answers).filteredOn(answer -> answer == WishService.Added.FULL).hasSize(9);
        assertThat(wishes.event(event.partyCode(), event.id()).orElseThrow().wishCount()).isEqualTo(WishService.MAX_WISHES);
    }

    @Test
    void aClosedOrPastEvent_takesNothing_andReopenedTakesAgain() {
        String party = party();
        WishService.Event event = event(party);
        assertThat(wishes.close(party, event.id())).isTrue();
        assertThat(wishes.add(event.token(), "Wilki - Baśka")).isEqualTo(WishService.Added.CLOSED);
        assertThat(wishes.reopen(party, event.id())).isEqualTo(WishService.Reopened.REOPENED);
        assertThat(wishes.add(event.token(), "Wilki - Baśka")).isEqualTo(WishService.Added.ADDED);

        jdbc.update("UPDATE wish_event SET event_date = ? WHERE id = ?", java.sql.Date.valueOf(WishService.today().minusDays(1)), event.id());
        assertThat(wishes.add(event.token(), "Wilki - Baśka")).as("the day has passed").isEqualTo(WishService.Added.CLOSED);
        assertThat(wishes.add("no-such-token", "Wilki - Baśka")).isEqualTo(WishService.Added.CLOSED);
        assertThat(wishes.wishes(event.id())).containsExactly(new WishService.Wish("Wilki - Baśka", 1, true));
    }

    @Test
    void aParty_hasAtMostFiveOpenEvents_aClosedOneMakesRoom_andAnotherPartyCannotTouchThem() {
        String party = party();
        List<WishService.Event> made = new ArrayList<>();
        for (int i = 0; i < WishService.MAX_OPEN_EVENTS; i++) {
            made.add(wishes.create(party, "Impreza " + i, WishService.today().plusDays(i), GuestTheme.CLASSIC, WishService.PER_GUEST).orElseThrow());
        }
        assertThat(wishes.create(party, "Szósta", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST)).isEmpty();
        wishes.close(party, made.get(0).id());
        assertThat(wishes.create(party, "Szósta", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST)).isPresent();
        assertThat(wishes.eventsOf(party)).hasSize(WishService.MAX_OPEN_EVENTS + 1);

        String other = party();
        assertThat(wishes.event(other, made.get(1).id())).isEmpty();
        assertThat(wishes.close(other, made.get(1).id())).isFalse();
        assertThat(wishes.reopen(other, made.get(0).id())).isEqualTo(WishService.Reopened.NOT_FOUND);
        assertThat(wishes.newLink(other, made.get(1).id())).isFalse();
        assertThat(wishes.delete(other, made.get(1).id())).isFalse();
        assertThat(wishes.byToken(made.get(1).token())).isPresent();
    }

    @Test
    void reopening_keepsTheLimitOfOpenEvents() {
        String party = party();
        List<WishService.Event> made = new ArrayList<>();
        for (int i = 0; i < WishService.MAX_OPEN_EVENTS; i++) {
            made.add(wishes.create(party, "Impreza " + i, WishService.today().plusDays(i), GuestTheme.CLASSIC, WishService.PER_GUEST).orElseThrow());
        }
        wishes.close(party, made.get(0).id());
        WishService.Event sixth = wishes.create(party, "Szósta", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST).orElseThrow();

        assertThat(wishes.reopen(party, made.get(0).id())).isEqualTo(WishService.Reopened.TOO_MANY);
        assertThat(wishes.openEvents(party)).isEqualTo(WishService.MAX_OPEN_EVENTS);
        assertThat(wishes.event(party, made.get(0).id()).orElseThrow().closed()).as("still closed").isTrue();

        wishes.close(party, sixth.id());
        assertThat(wishes.reopen(party, made.get(0).id())).isEqualTo(WishService.Reopened.REOPENED);
        assertThat(wishes.reopen(party, made.get(1).id())).as("open already: nothing to count").isEqualTo(WishService.Reopened.REOPENED);
        assertThat(wishes.openEvents(party)).isEqualTo(WishService.MAX_OPEN_EVENTS);
    }

    @Test
    void aParty_keepsAtMostTwentyEvents_closedOrNot_andListsEachOfThem() {
        String party = party();
        List<WishService.Event> made = new ArrayList<>();
        for (int i = 0; i < WishService.MAX_EVENTS; i++) {
            WishService.Event one = wishes.create(party, "Impreza " + i, WishService.today().plusDays(i), GuestTheme.CLASSIC, WishService.PER_GUEST).orElseThrow();
            wishes.close(party, one.id());
            made.add(one);
        }
        assertThat(wishes.create(party, "Jedna za dużo", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST)).isEmpty();
        assertThat(wishes.events(party)).isEqualTo(WishService.MAX_EVENTS);
        assertThat(wishes.eventsOf(party)).hasSize(WishService.MAX_EVENTS);

        wishes.delete(party, made.get(0).id());
        assertThat(wishes.create(party, "Jedna za dużo", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST)).isPresent();
    }

    /**
     * "Piosenek na gościa" (V93): the event's own number, kept when it is made and changed after, the nearest allowed one for any other;
     * an event the version before made (its INSERT names no such column) lets five, as it did.
     */
    @Test
    void theSongsPerGuest_areTheEvents_keptAndChanged_fiveForAnEventMadeBefore() {
        String party = party();
        WishService.Event event = wishes.create(party, "Wesele Ani i Kuby", WishService.today().plusDays(30), GuestTheme.CLASSIC, 3)
                .orElseThrow();
        assertThat(event.perGuest()).isEqualTo(3);
        assertThat(wishes.byToken(event.token()).orElseThrow().perGuest()).isEqualTo(3);

        assertThat(wishes.setPerGuest(party, event.id(), WishService.MAX_PER_GUEST)).isTrue();
        assertThat(wishes.eventsOf(party)).extracting(WishService.Event::perGuest).containsExactly(10);
        assertThat(wishes.setPerGuest(party, event.id(), 500)).isTrue();
        assertThat(wishes.event(party, event.id()).orElseThrow().perGuest()).isEqualTo(10);
        assertThat(wishes.setPerGuest(party, event.id(), 0)).isTrue();
        assertThat(wishes.event(party, event.id()).orElseThrow().perGuest()).isEqualTo(1);
        assertThat(wishes.setPerGuest(party(), event.id(), 7)).as("another party's").isFalse();
        assertThat(wishes.event(party, event.id()).orElseThrow().perGuest()).isEqualTo(1);

        jdbc.update("INSERT INTO wish_event (party_code, token, name, event_date, guest_theme) VALUES (?, ?, 'Dawniej', ?, 'CLASSIC')", party,
                "before-V93-" + party, java.sql.Date.valueOf(WishService.today()));
        assertThat(wishes.byToken("before-V93-" + party).orElseThrow().perGuest()).isEqualTo(WishService.PER_GUEST);
    }

    /** The look of the guests' page is the event's own: the party's "Motyw dla gości" changed during a party leaves it as it was. */
    @Test
    void theEventsLook_isItsOwn_keptAndChanged_notTheParties() {
        String party = party();
        WishService.Event event = wishes.create(party, "Wesele Ani i Kuby", WishService.today().plusDays(30),
                GuestTheme.WEDDING, WishService.PER_GUEST).orElseThrow();
        assertThat(wishes.event(party, event.id()).orElseThrow().theme()).isEqualTo(GuestTheme.WEDDING);
        jdbc.update("UPDATE party_settings SET guest_theme = 'SCARY' WHERE party_code = ?", party);
        assertThat(wishes.byToken(event.token()).orElseThrow().theme()).as("the party's look changed, the event's not")
                .isEqualTo(GuestTheme.WEDDING);

        assertThat(wishes.setTheme(party, event.id(), GuestTheme.CONFETTI)).isTrue();
        assertThat(wishes.eventsOf(party)).extracting(WishService.Event::theme).containsExactly(GuestTheme.CONFETTI);
        assertThat(wishes.setTheme(party(), event.id(), GuestTheme.SCARY)).as("another party's").isFalse();
        assertThat(wishes.event(party, event.id()).orElseThrow().theme()).isEqualTo(GuestTheme.CONFETTI);
    }

    @Test
    void aNewLink_makesTheOldOneDead_andKeepsTheWishes() {
        String party = party();
        WishService.Event event = event(party);
        wishes.add(event.token(), "Wilki - Baśka");
        assertThat(wishes.newLink(party, event.id())).isTrue();
        assertThat(wishes.byToken(event.token())).isEmpty();
        assertThat(wishes.add(event.token(), "Wilki - Baśka")).isEqualTo(WishService.Added.CLOSED);
        String token = wishes.event(party, event.id()).orElseThrow().token();
        assertThat(token).isNotEqualTo(event.token()).hasSize(22);
        assertThat(wishes.add(token, "Wilki - Baśka")).isEqualTo(WishService.Added.ADDED);
        assertThat(wishes.wishes(event.id())).containsExactly(new WishService.Wish("Wilki - Baśka", 2, true));
    }

    /** The events follow "Zmień kod imprezy" (V49: ON UPDATE CASCADE) and go with the party, their wishes with them. */
    @Test
    void theEvents_followTheNewCode_andGoWithTheParty() {
        String party = party();
        WishService.Event event = event(party);
        wishes.add(event.token(), "Wilki - Baśka");
        String renamed = "X" + party.substring(1);
        jdbc.update("UPDATE party_settings SET party_code = ? WHERE party_code = ?", renamed, party);
        assertThat(wishes.event(renamed, event.id())).isPresent();

        jdbc.update("DELETE FROM party_settings WHERE party_code = ?", renamed);
        assertThat(wishes.byToken(event.token())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_wish WHERE event_id = ?", Integer.class, event.id())).isZero();
    }

    /** The purge: a week after the event's day, or two years after it was made, the event goes and its wishes with it. */
    @Test
    void thePurge_deletesTheEventsAWeekAfterTheirDay() {
        String party = party();
        WishService.Event kept = event(party);
        WishService.Event past = wishes.create(party, "Po imprezie", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST).orElseThrow();
        WishService.Event old = wishes.create(party, "Dawno", WishService.today().plusDays(10), GuestTheme.CLASSIC, WishService.PER_GUEST).orElseThrow();
        wishes.add(past.token(), "Wilki - Baśka");
        LocalDate today = WishService.today();
        jdbc.update("UPDATE wish_event SET event_date = ? WHERE id = ?", java.sql.Date.valueOf(today.minusDays(WishService.KEPT_DAYS_AFTER + 1)), past.id());
        jdbc.update("UPDATE wish_event SET created_at = ? WHERE id = ?",
                java.sql.Timestamp.from(Instant.now().minus(WishService.MAX_DAYS_AHEAD + 1, ChronoUnit.DAYS)), old.id());

        wishes.purge();

        assertThat(wishes.eventsOf(party)).extracting(WishService.Event::id).containsExactly(kept.id());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_wish WHERE event_id = ?", Integer.class, past.id())).isZero();
    }

    /** The DJ's page: the events still ahead first, the nearest first; the past ones after them. */
    @Test
    void theEvents_areListedTheNearestFirst_thePastOnesLast() {
        String party = party();
        WishService.Event later = wishes.create(party, "Później", WishService.today().plusDays(20), GuestTheme.CLASSIC, WishService.PER_GUEST).orElseThrow();
        WishService.Event sooner = wishes.create(party, "Wcześniej", WishService.today().plusDays(2), GuestTheme.CLASSIC, WishService.PER_GUEST).orElseThrow();
        WishService.Event past = wishes.create(party, "Było", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST).orElseThrow();
        jdbc.update("UPDATE wish_event SET event_date = ? WHERE id = ?", java.sql.Date.valueOf(WishService.today().minusDays(3)), past.id());
        assertThat(wishes.eventsOf(party)).extracting(WishService.Event::id).containsExactly(sooner.id(), later.id(), past.id());
        assertThat(wishes.openEvents(party)).isEqualTo(2);
    }

    private static <T> List<T> atOnce(int threads, Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> answers = new ArrayList<>();
            for (Future<T> future : futures) {
                answers.add(future.get());
            }
            return answers;
        } finally {
            pool.shutdownNow();
        }
    }
}
