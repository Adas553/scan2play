package com.scan2play.service;

import com.scan2play.PostgresIntegrationTest;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.GuestTheme;
import com.scan2play.model.WishVisibility;
import com.scan2play.repository.PartySettingsRepository;
import com.scan2play.service.WishService.Vote;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * "Życzenia przed imprezą" (V68) on a real PostgreSQL: a wish counts once under guests writing at once — the song's row and the
 * event's count —, the event's ceiling holds under them too, the same song typed two ways is one row, a closed or past event takes
 * nothing, a party has at most five open events, the events go with the party and follow its new code, and the purge deletes them a
 * week after their day.
 */
class WishServiceIT extends PostgresIntegrationTest {

    @Autowired WishService wishes;
    @Autowired EventPlanService plans;
    @Autowired PartySettingsRepository parties;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    private String party() {
        String code = newPartyCode('W');
        parties.saveAndFlush(PartySettingsEntity.builder().partyCode(code).ownerId("wish-" + code).active(true).build());
        return code;
    }

    private WishService.Event event(String party) {
        return wishes.create(party, "Wesele Ani i Kuby", WishService.today().plusDays(30), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
    }

    /** A guest nobody has seen, as {@code WishGuest} names one. */
    private static String someone() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    /** A wish of a guest nobody has seen. */
    private WishService.Added add(String token, String song) {
        return add(token, song, WishVisibility.DJ_ONLY);
    }

    private WishService.Added add(String token, String song, WishVisibility visibility) {
        return wishes.add(token, song, visibility, someone());
    }

    /** The 👍 of the event's songs together, as the table keeps them. */
    private int votes(WishService.Event event) {
        return jdbc.queryForObject("SELECT coalesce(sum(votes), 0) FROM guest_wish WHERE event_id = ?", Integer.class, event.id());
    }

    /** Every number of the event is so many guests: a song's wishes and 👍 the choices of it, the event's count its songs' wishes. */
    private void assertEachNumberIsGuests(WishService.Event event) {
        assertThat(jdbc.queryForList("SELECT song_name FROM guest_wish w WHERE event_id = ? AND (wishes, votes) <> (SELECT count(*) FILTER (WHERE wrote),"
                + " count(*) FILTER (WHERE NOT wrote) FROM guest_wish_choice c WHERE c.wish_id = w.id)", String.class, event.id())).isEmpty();
        assertThat(jdbc.queryForObject("SELECT wish_count - (SELECT coalesce(sum(wishes), 0) FROM guest_wish WHERE event_id = e.id) FROM wish_event e"
                + " WHERE id = ?", Integer.class, event.id())).as("the event's count over its songs' wishes").isZero();
    }

    @Test
    void aWish_isCounted_andTheSameSongTypedTwoWays_isOneRow() {
        WishService.Event event = event(party());
        assertThat(add(event.token(), "Wilki – Baśka")).isEqualTo(WishService.Added.ADDED);
        assertThat(add(event.token(), "wilki - baska (Radio Edit)")).isEqualTo(WishService.Added.ADDED);
        assertThat(add(event.token(), "Daft Punk - One More Time")).isEqualTo(WishService.Added.ADDED);
        assertThat(add(event.token(), "coś od zenka")).isEqualTo(WishService.Added.ADDED);
        assertThat(add(event.token(), "   ")).isEqualTo(WishService.Added.EMPTY);

        assertThat(wishes.wishes(event.id())).containsExactly(
                new WishService.Wish("Wilki - Baśka", 2, 0, true),
                new WishService.Wish("Daft Punk - One More Time", 1, 0, true),
                new WishService.Wish("coś od zenka", 1, 0, false));
        assertThat(wishes.counts(event.partyCode())).as("three songs, one without its artist").isEqualTo(Map.of(event.id(), new WishService.Counts(3, 1)));
        assertThat(wishes.counts(party())).as("another party").isEmpty();
        assertThat(wishes.event(event.partyCode(), event.id()).orElseThrow().wishCount()).as("every wish, the empty one not").isEqualTo(4);
    }

    /** "Popraw" of a wish to check: its votes go to the song's row — a new one, or the one the event has, under that one's name. */
    @Test
    void aWishToCheck_corrected_goesToTheSongs_withItsVotes() {
        String party = party();
        WishService.Event event = event(party);
        for (String song : List.of("Hakuna Matata!", "hakuna matata", "baśka", "Wilki - Baśka", "Wilki - Baśka", "coś od zenka")) {
            add(event.token(), song);
        }
        assertThat(wishes.correct(party, event.id(), "baśka", " wilki – BASKA (Live) ")).as("under the name the event has it by")
                .contains(new WishService.Correction(WishService.Corrected.CORRECTED, "Wilki - Baśka"));
        assertThat(wishes.correct(party, event.id(), "Hakuna Matata!", "Król Lew – Hakuna Matata"))
                .contains(new WishService.Correction(WishService.Corrected.CORRECTED, "Król Lew - Hakuna Matata"));
        List<WishService.Wish> after = List.of(new WishService.Wish("Wilki - Baśka", 3, 0, true),
                new WishService.Wish("Król Lew - Hakuna Matata", 2, 0, true), new WishService.Wish("coś od zenka", 1, 0, false));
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
    /** ★ given and taken back, another party's event untouched; a wish to check joined to a picked song, or picked itself, stays picked. */
    @Test
    void aStar_isGivenAndTakenBack_andStaysWithTheSong() {
        WishService.Event event = event(party());
        add(event.token(), "Wilki - Baśka");
        add(event.token(), "Kult - Arahja");
        add(event.token(), "baśka");
        assertThat(wishes.setStarred("ZZZZZ", event.id(), List.of("Wilki - Baśka"), true)).as("another party's").isEmpty();
        assertThat(wishes.setStarred(event.partyCode(), event.id(), List.of("Wilki - Baśka", "Kult - Arahja"), true)).contains(2);
        assertThat(wishes.setStarred(event.partyCode(), event.id(), List.of("Wilki - Baśka"), true)).as("picked already: it is there").contains(1);
        assertThat(wishes.setStarred(event.partyCode(), event.id(), List.of("Kult - Arahja"), false)).contains(1);
        assertThat(wishes.setStarred(event.partyCode(), event.id(), List.of(), true)).contains(0);
        assertThat(wishes.setStarred(event.partyCode(), event.id(), List.of("Nie ma - Takiej"), true)).as("not there any more").contains(0);

        assertThat(wishes.correct(event.partyCode(), event.id(), "baśka", "Wilki - Baśka")).isPresent();
        assertThat(wishes.namedWishes(event.id())).extracting(WishService.Wish::songName, WishService.Wish::wrote, WishService.Wish::starred)
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("Wilki - Baśka", 2, true),
                        org.assertj.core.groups.Tuple.tuple("Kult - Arahja", 1, false));
        assertEachNumberIsGuests(event);
    }

    @Test
    void aWishToCheck_removed_goesWithItsVotes_andMakesRoom() {
        String party = party();
        WishService.Event event = event(party);
        for (String song : List.of("sto lat", "Sto lat!", "Wilki - Baśka")) {
            add(event.token(), song);
        }
        assertThat(wishes.remove(party(), event.id(), "sto lat")).as("another party").isEmpty();
        assertThat(wishes.remove(party, event.id(), "Wilki - Baśka")).as("not a song a guest named").contains(false);
        assertThat(wishes.event(party, event.id()).orElseThrow().wishCount()).isEqualTo(3);

        jdbc.update("UPDATE wish_event SET wish_count = ? WHERE id = ?", WishService.MAX_WISHES, event.id());
        assertThat(add(event.token(), "Kult - Arahja")).isEqualTo(WishService.Added.FULL);
        assertThat(wishes.remove(party, event.id(), "sto lat")).contains(true);
        assertThat(wishes.remove(party, event.id(), "sto lat")).as("a second click").contains(false);
        assertThat(wishes.event(party, event.id()).orElseThrow().wishCount()).isEqualTo(WishService.MAX_WISHES - 2);
        assertThat(add(event.token(), "Kult - Arahja")).isEqualTo(WishService.Added.ADDED);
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
                    case 2 -> add(event.token(), "Wilki - Baśka");
                    case 3 -> add(event.token(), "sto lat");
                    default -> add(event.token(), "baśka");
                }
            }
            return true;
        });
        wishes.correct(party, event.id(), "baśka", "Wilki - Baśka");
        wishes.remove(party, event.id(), "sto lat");
        assertThat(wishes.wishes(event.id())).as("300 turns: 50 of the song, 100 of its title alone")
                .containsExactly(new WishService.Wish("Wilki - Baśka", 150, 0, true));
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
        assertThat(event.guestsVote()).as("as the DJ answered").isTrue();
        add(event.token(), "Kult - Arahja", WishVisibility.SHOWN);
        add(event.token(), "Wilki - Baśka", WishVisibility.SHOWN);
        add(event.token(), "Dżem - Whisky", WishVisibility.WAITING);
        add(event.token(), "Akcent - Gwiazda");
        add(event.token(), "sto lat", WishVisibility.SHOWN);
        assertThat(wishes.shown(event.id())).extracting(WishService.Shown::songName).containsExactly("Wilki - Baśka", "Kult - Arahja");

        long kult = idOf(event, "Kult - Arahja");
        String guest = someone();
        assertThat(wishes.vote(event.id(), kult, true, someone())).isEqualTo(Vote.COUNTED);
        assertThat(wishes.vote(event.id(), kult, true, guest)).isEqualTo(Vote.COUNTED);
        assertThat(wishes.shown(event.id())).containsExactly(new WishService.Shown(kult, "Kult - Arahja", 3),
                new WishService.Shown(idOf(event, "Wilki - Baśka"), "Wilki - Baśka", 1));
        assertThat(wishes.shown(event.id(), kult)).map(WishService.Shown::votes).contains(3);
        assertThat(votes(event)).isEqualTo(2);
        assertThat(wishes.namedWishes(event.id())).as("the DJ reads one wrote it, two gave a 👍").startsWith(new WishService.Wish("Kult - Arahja", 1, 2, true));
        assertThat(wishes.wishes(event.id()).getFirst()).isEqualTo(new WishService.Wish("Kult - Arahja", 1, 2, true));
        assertThat(wishes.event(party, event.id()).orElseThrow().wishCount()).as("a vote fills no event").isEqualTo(5);

        assertThat(wishes.vote(event.id(), kult, false, guest)).isEqualTo(Vote.COUNTED);
        assertThat(votes(event)).isEqualTo(1);
        assertEachNumberIsGuests(event);
        assertThat(wishes.visibilities(event.id())).isEqualTo(Map.of("Kult - Arahja", WishVisibility.SHOWN, "Wilki - Baśka", WishVisibility.SHOWN,
                "Dżem - Whisky", WishVisibility.WAITING, "Akcent - Gwiazda", WishVisibility.DJ_ONLY));
    }

    /** A 👍 only on a song of that event's list, while its guests vote and it collects. */
    @Test
    void aVote_countsOnlyOnAShownSong_ofAnOpenEventWhoseGuestsVote() {
        String party = party();
        WishService.Event event = event(party);
        WishService.Event other = event(party);
        add(event.token(), "Kult - Arahja", WishVisibility.SHOWN);
        long kult = idOf(event, "Kult - Arahja");
        assertThat(wishes.vote(other.id(), kult, true, someone())).as("another event's song").isEqualTo(Vote.GONE);
        assertThat(wishes.shown(other.id(), kult)).isEmpty();

        assertThat(wishes.setShown(party(), event.id(), "Kult - Arahja", false)).as("another party's DJ").isFalse();
        assertThat(wishes.setShown(party, event.id(), "sto lat", false)).as("no such song").isFalse();
        assertThat(wishes.setShown(party, event.id(), "kult – arahja", false)).isTrue();
        assertThat(wishes.vote(event.id(), kult, true, someone())).as("hidden").isEqualTo(Vote.GONE);
        assertThat(wishes.shown(event.id())).isEmpty();
        assertThat(wishes.setShown(party, event.id(), "Kult - Arahja", true)).isTrue();

        assertThat(wishes.setGuestsVote(party(), event.id(), false)).as("another party's DJ").isFalse();
        assertThat(wishes.setGuestsVote(party, event.id(), false)).isTrue();
        assertThat(wishes.event(party, event.id()).orElseThrow().guestsVote()).isFalse();
        assertThat(wishes.vote(event.id(), kult, true, someone())).as("the voting switched off").isEqualTo(Vote.GONE);
        assertThat(wishes.setGuestsVote(party, event.id(), true)).isTrue();
        assertThat(wishes.vote(event.id(), kult, true, someone())).isEqualTo(Vote.COUNTED);

        wishes.close(party, event.id());
        assertThat(wishes.vote(event.id(), kult, true, someone())).as("closed").isEqualTo(Vote.GONE);
        wishes.reopen(party, event.id());
        jdbc.update("UPDATE wish_event SET event_date = ? WHERE id = ?", java.sql.Date.valueOf(WishService.today().minusDays(1)), event.id());
        assertThat(wishes.vote(event.id(), kult, true, someone())).as("past").isEqualTo(Vote.GONE);
        assertThat(votes(event)).isEqualTo(1);
    }

    /** One song written by guests with different visibilities: the wider one wins, what the DJ hid stays hidden. */
    @Test
    void theSameSongWrittenAgain_isShown_butNeverOneTheDjHid() {
        String party = party();
        WishService.Event event = event(party);
        add(event.token(), "Kult - Arahja");
        add(event.token(), "Kult - Arahja", WishVisibility.WAITING);
        assertThat(wishes.visibilities(event.id())).containsEntry("Kult - Arahja", WishVisibility.WAITING);
        add(event.token(), "Kult - Arahja", WishVisibility.SHOWN);
        add(event.token(), "Kult - Arahja", WishVisibility.WAITING);
        assertThat(wishes.visibilities(event.id())).containsEntry("Kult - Arahja", WishVisibility.SHOWN);
        wishes.setShown(party, event.id(), "Kult - Arahja", false);
        add(event.token(), "Kult - Arahja", WishVisibility.SHOWN);
        assertThat(wishes.visibilities(event.id())).containsEntry("Kult - Arahja", WishVisibility.HIDDEN);

        // "Popraw": the DJ's own words are for the guests to see, with the votes the song has
        wishes.setShown(party, event.id(), "Kult - Arahja", true);
        wishes.vote(event.id(), idOf(event, "Kult - Arahja"), true, someone());
        add(event.token(), "arahja");
        wishes.correct(party, event.id(), "arahja", "Kult - Arahja");
        add(event.token(), "whisky");
        wishes.correct(party, event.id(), "whisky", "Dżem - Whisky");
        assertThat(wishes.shown(event.id())).extracting(WishService.Shown::songName, WishService.Shown::votes)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Kult - Arahja", 7), org.assertj.core.groups.Tuple.tuple("Dżem - Whisky", 1));
        assertThat(votes(event)).isEqualTo(1);
    }

    /** "Pokaż je gościom": the songs written for the DJ alone, not the ones waiting for the AI, hidden or without an artist. */
    @Test
    void theSongsWrittenForTheDjAlone_areShownAllAtOnce() {
        String party = party();
        WishService.Event event = event(party);
        for (String song : List.of("Kult - Arahja", "Wilki - Baśka", "sto lat", "Akcent - Gwiazda")) {
            add(event.token(), song);
        }
        add(event.token(), "Dżem - Whisky", WishVisibility.WAITING);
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
        add(event.token(), "Wilki - Baśka", WishVisibility.SHOWN);
        add(event.token(), "baśka", WishVisibility.WAITING);
        add(event.token(), "dj jest słaby", WishVisibility.WAITING);
        add(event.token(), "Kult - Arahja", WishVisibility.WAITING);
        List<WishService.Waiting> waiting = wishes.waiting(1000).stream().filter(one -> one.eventId() == event.id()).toList();
        assertThat(waiting).extracting(WishService.Waiting::songName).containsExactlyInAnyOrder("baśka", "dj jest słaby", "Kult - Arahja");
        assertThat(waiting).extracting(WishService.Waiting::partyCode).containsOnly(party);
        wishes.setGuestsVote(party, event.id(), false);
        assertThat(wishes.waiting(1000)).as("no list, no question").noneMatch(one -> one.eventId() == event.id());
        wishes.setGuestsVote(party, event.id(), true);
        assertThat(wishes.waiting(1)).hasSize(1);

        WishService.Waiting title = new WishService.Waiting(event.id(), event.partyCode(), "baśka");
        wishes.settle(title, "Wilki - Baśka", WishVisibility.SHOWN);
        wishes.settle(title, "Wilki - Baśka", WishVisibility.SHOWN);
        wishes.settle(new WishService.Waiting(event.id(), event.partyCode(), "dj jest słaby"), "dj jest słaby", WishVisibility.HIDDEN);
        wishes.setShown(party, event.id(), "Kult - Arahja", false);
        wishes.settle(new WishService.Waiting(event.id(), event.partyCode(), "Kult - Arahja"), "Kult - Arahja", WishVisibility.SHOWN);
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
        add(event.token(), "Wilki - Baśka", WishVisibility.SHOWN);
        long id = idOf(event, "Wilki - Baśka");
        java.util.concurrent.atomic.AtomicInteger turn = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger counted = new java.util.concurrent.atomic.AtomicInteger();
        atOnce(12, () -> {
            for (int i = 0; i < 28; i++) {
                switch (turn.getAndIncrement() % 7) {
                    case 0 -> wishes.setShown(party, event.id(), "Wilki - Baśka", false);
                    case 1 -> wishes.setShown(party, event.id(), "Wilki - Baśka", true);
                    case 2 -> add(event.token(), "baśka", WishVisibility.WAITING);
                    case 3 -> wishes.settle(new WishService.Waiting(event.id(), event.partyCode(), "baśka"), "Wilki - Baśka", WishVisibility.SHOWN);
                    case 4 -> wishes.correct(party, event.id(), "baśka", "Wilki - Baśka");
                    default -> counted.addAndGet(wishes.vote(event.id(), id, true, someone()) == Vote.COUNTED ? 1 : 0);
                }
            }
            return true;
        });
        wishes.correct(party, event.id(), "baśka", "Wilki - Baśka");
        assertThat(counted.get()).isPositive();
        assertThat(votes(event)).isEqualTo(counted.get());
        assertThat(wishes.wishes(event.id())).as("336 turns: 48 of the title alone, and the first")
                .containsExactly(new WishService.Wish("Wilki - Baśka", 49, counted.get(), true));
        assertEachNumberIsGuests(event);
    }

    /**
     * To the DJ a guest who wrote a song the list had already thought of it as the first one did; to the guest it is a 👍: no place among
     * their songs used, and taken back as any. Given again by a tap, it is a tap.
     */
    @Test
    void aListedSongWrittenAgain_isAWishToTheDj_andAVoteToTheGuest() {
        String party = party();
        WishService.Event event = event(party);
        add(event.token(), "Kult - Arahja", WishVisibility.SHOWN);
        long kult = idOf(event, "Kult - Arahja");
        String writer = someone();
        assertThat(wishes.wroteListed(event.id(), kult, writer)).isEqualTo(Vote.COUNTED);
        wishes.vote(event.id(), kult, true, writer);
        wishes.vote(event.id(), kult, true, someone());
        assertThat(wishes.wishes(event.id())).as("two wrote it, one tapped").containsExactly(new WishService.Wish("Kult - Arahja", 2, 1, true));
        assertThat(wishes.namedWishes(event.id())).containsExactly(new WishService.Wish("Kult - Arahja", 2, 1, true));
        assertThat(wishes.shown(event.id(), kult)).map(WishService.Shown::votes).contains(3);
        assertThat(votes(event)).isEqualTo(2);
        assertThat(wishes.choices(event.id(), writer)).isEqualTo(new WishService.Choices(0, Map.of(), Map.of(kult, "Kult - Arahja")));
        assertThat(wishes.event(party, event.id()).orElseThrow().wishCount()).as("it fills no event").isEqualTo(1);

        wishes.vote(event.id(), kult, false, writer);
        assertThat(wishes.wishes(event.id())).containsExactly(new WishService.Wish("Kult - Arahja", 1, 1, true));
        wishes.vote(event.id(), kult, true, writer);
        assertThat(wishes.wishes(event.id())).as("a tap now").containsExactly(new WishService.Wish("Kult - Arahja", 1, 2, true));

        // written, hidden and written once more: their wish, counted as one; and the same through "Popraw" of the title alone
        String twice = someone();
        wishes.wroteListed(event.id(), kult, twice);
        wishes.add(event.token(), "Kult - Arahja", WishVisibility.SHOWN, twice);
        String both = someone();
        wishes.wroteListed(event.id(), kult, both);
        wishes.add(event.token(), "arahja", WishVisibility.DJ_ONLY, both);
        wishes.correct(party, event.id(), "arahja", "Kult - Arahja");
        assertThat(wishes.wishes(event.id())).containsExactly(new WishService.Wish("Kult - Arahja", 3, 2, true));
        assertEachNumberIsGuests(event);
    }

    /** Guests who vote for a song, take it back and write its title too, while "Popraw" joins the two: no deadlock, each guest once. */
    @Test
    void aGuestOfBothSongs_whileTheyAreJoined_isStillCountedOnce() throws Exception {
        String party = party();
        WishService.Event event = event(party);
        add(event.token(), "Wilki - Baśka", WishVisibility.SHOWN);
        long id = idOf(event, "Wilki - Baśka");
        java.util.concurrent.atomic.AtomicInteger thread = new java.util.concurrent.atomic.AtomicInteger();
        atOnce(12, () -> {
            boolean dj = thread.getAndIncrement() % 4 == 0;
            for (int i = 0; i < 60; i++) {
                if (dj) {
                    wishes.correct(party, event.id(), "baśka", "Wilki - Baśka");
                    continue;
                }
                String guest = someone();
                wishes.vote(event.id(), id, true, guest);
                wishes.add(event.token(), "baśka", WishVisibility.DJ_ONLY, guest);
                wishes.vote(event.id(), id, false, guest);
                wishes.vote(event.id(), id, true, guest);
            }
            return true;
        });
        wishes.correct(party, event.id(), "baśka", "Wilki - Baśka");
        assertThat(wishes.wishes(event.id())).as("nine guests' threads, sixty each, and the first").containsExactly(
                new WishService.Wish("Wilki - Baśka", 541, 0, true));
        assertEachNumberIsGuests(event);
    }

    /** One 👍 a song and a guest, however many taps come at once and however often it is taken back; none on a song of their own. */
    @Test
    void aGuest_isOneVoteForASong_howeverTheyTap() throws Exception {
        String party = party();
        WishService.Event event = event(party);
        add(event.token(), "Kult - Arahja", WishVisibility.SHOWN);
        long kult = idOf(event, "Kult - Arahja");
        String guest = someone();
        assertThat(atOnce(20, () -> wishes.vote(event.id(), kult, true, guest))).containsOnly(Vote.COUNTED);
        assertThat(votes(event)).isEqualTo(1);
        assertThat(wishes.choices(event.id(), guest)).isEqualTo(new WishService.Choices(0, Map.of(), Map.of(kult, "Kult - Arahja")));
        assertThat(atOnce(20, () -> wishes.vote(event.id(), kult, false, guest))).containsOnly(Vote.COUNTED);
        assertThat(votes(event)).isZero();

        wishes.vote(event.id(), kult, true, guest);
        wishes.setShown(party, event.id(), "Kult - Arahja", false);
        assertThat(wishes.vote(event.id(), kult, false, guest)).as("hidden: the 👍 stays with it").isEqualTo(Vote.GONE);
        assertThat(wishes.choices(event.id(), guest).voted()).containsKey(kult);
        assertThat(wishes.choices(event.id(), null)).as("a visitor nobody knows").isEqualTo(new WishService.Choices(0, Map.of(), Map.of()));

        wishes.add(event.token(), "Dżem - Whisky", WishVisibility.SHOWN, guest);
        assertThat(wishes.vote(event.id(), idOf(event, "Dżem - Whisky"), true, guest)).isEqualTo(Vote.OWN);
        assertThat(wishes.choices(event.id(), guest).written()).isEqualTo(1);
        assertThat(wishes.choices(event(party).id(), guest).written()).as("another event").isZero();
        assertEachNumberIsGuests(event);
    }

    /** As many songs a guest as the event lets, each once, also when they are sent at once. */
    @Test
    void aGuestsSongs_areAsManyAsTheEventLets_alsoSentAtOnce() throws Exception {
        WishService.Event event = event(party());
        String guest = someone();
        java.util.concurrent.atomic.AtomicInteger song = new java.util.concurrent.atomic.AtomicInteger();
        List<WishService.Added> answers = atOnce(12, () -> wishes.add(event.token(), "Kult - Piosenka " + song.getAndIncrement(),
                WishVisibility.SHOWN, guest));
        assertThat(answers).filteredOn(WishService.Added.ADDED::equals).hasSize(WishService.PER_GUEST);
        assertThat(answers).filteredOn(WishService.Added.ENOUGH::equals).hasSize(12 - WishService.PER_GUEST);

        String other = someone();
        assertThat(atOnce(8, () -> wishes.add(event.token(), "Dżem - Whisky", WishVisibility.SHOWN, other)))
                .containsExactlyInAnyOrder(WishService.Added.ADDED, WishService.Added.REPEATED, WishService.Added.REPEATED, WishService.Added.REPEATED,
                        WishService.Added.REPEATED, WishService.Added.REPEATED, WishService.Added.REPEATED, WishService.Added.REPEATED);
        assertEachNumberIsGuests(event);
    }

    /** A guest gave a 👍, the DJ hid the song, the guest writes it: two people want it, not three. */
    @Test
    void aSongTheGuestVotedFor_writtenByThem_isTheirWishInstead() {
        String party = party();
        WishService.Event event = event(party);
        add(event.token(), "Kult - Arahja", WishVisibility.SHOWN);
        String guest = someone();
        long kult = idOf(event, "Kult - Arahja");
        wishes.vote(event.id(), kult, true, guest);
        wishes.setShown(party, event.id(), "Kult - Arahja", false);
        assertThat(wishes.add(event.token(), "Kult - Arahja", WishVisibility.SHOWN, guest)).isEqualTo(WishService.Added.ADDED);
        assertThat(wishes.wishes(event.id())).containsExactly(new WishService.Wish("Kult - Arahja", 2, 0, true));
        assertThat(wishes.choices(event.id(), guest)).isEqualTo(new WishService.Choices(1, Map.of(kult, "Kult - Arahja"), Map.of()));
        assertEachNumberIsGuests(event);
    }

    /** "Popraw" and the AI's name take the guests' choices along: the song is still its guest's, and a guest of both songs is one. */
    @Test
    void aSongRenamed_isStillItsGuests_andAGuestOfBothIsCountedOnce() {
        String party = party();
        WishService.Event event = event(party);
        String author = someone();
        wishes.add(event.token(), "arahja", WishVisibility.DJ_ONLY, author);
        wishes.correct(party, event.id(), "arahja", "Kult - Arahja");
        long kult = idOf(event, "Kult - Arahja");
        assertThat(wishes.vote(event.id(), kult, true, author)).as("their own, under the DJ's name").isEqualTo(Vote.OWN);
        assertThat(wishes.add(event.token(), "Kult - Arahja", WishVisibility.SHOWN, author)).isEqualTo(WishService.Added.REPEATED);

        // the one who voted writes its title alone, and so does one who wrote it: "Popraw" joins the two
        String voter = someone();
        wishes.vote(event.id(), kult, true, voter);
        wishes.vote(event.id(), kult, true, someone());
        wishes.add(event.token(), "arahja!", WishVisibility.DJ_ONLY, voter);
        wishes.add(event.token(), "arahja", WishVisibility.DJ_ONLY, author);
        add(event.token(), "arahja");
        assertThat(wishes.wishes(event.id())).extracting(WishService.Wish::wishes).containsExactlyInAnyOrder(3, 3);
        wishes.correct(party, event.id(), "arahja", "Kult - Arahja");
        assertThat(wishes.wishes(event.id())).as("the author, the voter, two more").containsExactly(new WishService.Wish("Kult - Arahja", 3, 1, true));
        assertThat(wishes.event(party, event.id()).orElseThrow().wishCount()).isEqualTo(3);
        assertThat(wishes.choices(event.id(), voter)).isEqualTo(new WishService.Choices(1, Map.of(kult, "Kult - Arahja"), Map.of()));
        assertThat(wishes.choices(event.id(), author).written()).as("the second one's place stays used").isEqualTo(2);
        assertEachNumberIsGuests(event);

        // the AI's name for one that waited
        wishes.add(event.token(), "whisky", WishVisibility.WAITING, author);
        wishes.settle(new WishService.Waiting(event.id(), event.partyCode(), "whisky"), "Dżem - Whisky", WishVisibility.SHOWN);
        assertThat(wishes.vote(event.id(), idOf(event, "Dżem - Whisky"), true, author)).isEqualTo(Vote.OWN);

        // removed by the DJ: off the list, its place still used
        wishes.add(event.token(), "sto lat", WishVisibility.DJ_ONLY, author);
        wishes.remove(party, event.id(), "sto lat");
        assertThat(wishes.choices(event.id(), author).written()).isEqualTo(4);
        assertThat(wishes.choices(event.id(), author).wrote()).hasSize(2);
        assertEachNumberIsGuests(event);
        wishes.delete(party, event.id());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM guest_wish_choice WHERE event_id = ?", Integer.class, event.id())).isZero();
    }

    /** Few guests doing everything at once, on two names of a song that the DJ and the AI join: no deadlock, each number still guests. */
    @Test
    void theSameGuests_votingAndWritingWhileSongsAreJoined_areEachCountedOnce() throws Exception {
        String party = party();
        WishService.Event event = event(party);
        wishes.setPerGuest(party, event.id(), WishService.MAX_PER_GUEST);
        add(event.token(), "Wilki - Baśka", WishVisibility.SHOWN);
        long id = idOf(event, "Wilki - Baśka");
        List<String> guests = java.util.stream.Stream.generate(WishServiceIT::someone).limit(4).toList();
        java.util.concurrent.atomic.AtomicInteger turn = new java.util.concurrent.atomic.AtomicInteger();
        atOnce(12, () -> {
            for (int i = 0; i < 40; i++) {
                int now = turn.getAndIncrement();
                String guest = guests.get(now / 9 % guests.size());
                switch (now % 9) {
                    case 0 -> wishes.setShown(party, event.id(), "Wilki - Baśka", now % 2 == 0);
                    case 1 -> wishes.add(event.token(), "baśka", WishVisibility.WAITING, guest);
                    case 2 -> wishes.settle(new WishService.Waiting(event.id(), event.partyCode(), "baśka"), "Wilki - Baśka", WishVisibility.SHOWN);
                    case 3 -> wishes.correct(party, event.id(), "baśka", "Wilki - Baśka");
                    case 4 -> wishes.add(event.token(), "Wilki - Baśka", WishVisibility.SHOWN, guest);
                    case 5 -> wishes.askLater(event.id(), 0);
                    case 6 -> wishes.vote(event.id(), id, false, guest);
                    default -> wishes.vote(event.id(), id, true, guest);
                }
            }
            return true;
        });
        wishes.correct(party, event.id(), "baśka", "Wilki - Baśka");
        assertThat(wishes.wishes(event.id())).singleElement().satisfies(song -> assertThat(song.wishes()).as("the first and the four").isBetween(1, 5));
        assertEachNumberIsGuests(event);
    }

    /** A wish the AI does not answer about: asked again later and later, behind the others, and at last left to the DJ. */
    @Test
    void aWishTheAiNeverAnswersAbout_isAskedAboutLessAndLess_thenLeftToTheDj() {
        WishService.Event event = event(party());
        add(event.token(), "Kult - Arahja", WishVisibility.WAITING);
        add(event.token(), "Dżem - Whisky", WishVisibility.WAITING);
        WishService.Waiting kult = new WishService.Waiting(event.id(), event.partyCode(), "Kult - Arahja");
        WishService.Waiting whisky = new WishService.Waiting(event.id(), event.partyCode(), "Dżem - Whisky");
        assertThat(waitingOf(event)).containsExactly(kult, whisky);
        for (int tries = 1; tries < WishService.MAX_AI_TRIES; tries++) {
            wishes.unanswered(kult);
            assertThat(waitingOf(event)).as("not at once").containsExactly(whisky);
            assertThat(jdbc.queryForObject("SELECT round(extract(epoch FROM ai_after - now()) / 60) FROM guest_wish WHERE event_id = ?"
                    + " AND song_name = 'Kult - Arahja'", Integer.class, event.id())).as("minutes after " + tries).isEqualTo(5 << (tries - 1));
            jdbc.update("UPDATE guest_wish SET ai_after = now() WHERE event_id = ? AND ai_after IS NOT NULL", event.id());
            assertThat(waitingOf(event)).as("behind the one not asked about").containsExactly(whisky, kult);
        }
        wishes.unanswered(kult);
        assertThat(wishes.visibilities(event.id())).containsEntry("Kult - Arahja", WishVisibility.DJ_ONLY).containsEntry("Dżem - Whisky", WishVisibility.WAITING);

        wishes.askLater(event.id(), 3600);
        assertThat(waitingOf(event)).as("the checks of the day used").isEmpty();
    }

    private List<WishService.Waiting> waitingOf(WishService.Event event) {
        return wishes.waiting(1000).stream().filter(one -> one.eventId() == event.id()).toList();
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
        add(event.token(), "baśka", WishVisibility.WAITING);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> settled = new TransactionTemplate(transactions).execute(status -> {
                jdbc.queryForList("SELECT id FROM wish_event WHERE id = ? FOR UPDATE", event.id());
                Future<?> waits = pool.submit(() -> wishes.settle(new WishService.Waiting(event.id(), event.partyCode(), "baśka"), "Wilki - Baśka", WishVisibility.SHOWN));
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
        List<WishService.Added> answers = atOnce(50, () -> add(event.token(), "ABBA - Dancing Queen"));
        assertThat(answers).containsOnly(WishService.Added.ADDED);
        assertThat(wishes.wishes(event.id())).containsExactly(new WishService.Wish("ABBA - Dancing Queen", 50, 0, true));
        assertThat(wishes.event(event.partyCode(), event.id()).orElseThrow().wishCount()).isEqualTo(50);
    }

    /** One place left and ten guests at once: one gets it, the others hear the event is full — never 2 001. */
    @Test
    void theEventsCeiling_holdsUnderGuestsWritingAtOnce() throws Exception {
        WishService.Event event = event(party());
        jdbc.update("UPDATE wish_event SET wish_count = ? WHERE id = ?", WishService.MAX_WISHES - 1, event.id());
        List<WishService.Added> answers = atOnce(10, () -> add(event.token(), "Queen - Don't Stop Me Now"));
        assertThat(answers).filteredOn(answer -> answer == WishService.Added.ADDED).hasSize(1);
        assertThat(answers).filteredOn(answer -> answer == WishService.Added.FULL).hasSize(9);
        assertThat(wishes.event(event.partyCode(), event.id()).orElseThrow().wishCount()).isEqualTo(WishService.MAX_WISHES);
    }

    @Test
    void aClosedOrPastEvent_takesNothing_andReopenedTakesAgain() {
        String party = party();
        WishService.Event event = event(party);
        assertThat(wishes.close(party, event.id())).isTrue();
        assertThat(add(event.token(), "Wilki - Baśka")).isEqualTo(WishService.Added.CLOSED);
        assertThat(wishes.reopen(party, event.id())).isEqualTo(WishService.Reopened.REOPENED);
        assertThat(add(event.token(), "Wilki - Baśka")).isEqualTo(WishService.Added.ADDED);

        jdbc.update("UPDATE wish_event SET event_date = ? WHERE id = ?", java.sql.Date.valueOf(WishService.today().minusDays(1)), event.id());
        assertThat(add(event.token(), "Wilki - Baśka")).as("the day has passed").isEqualTo(WishService.Added.CLOSED);
        assertThat(add("no-such-token", "Wilki - Baśka")).isEqualTo(WishService.Added.CLOSED);
        assertThat(wishes.wishes(event.id())).containsExactly(new WishService.Wish("Wilki - Baśka", 1, 0, true));
    }

    @Test
    void aParty_hasAtMostFiveOpenEvents_aClosedOneMakesRoom_andAnotherPartyCannotTouchThem() {
        String party = party();
        List<WishService.Event> made = new ArrayList<>();
        for (int i = 0; i < WishService.MAX_OPEN_EVENTS; i++) {
            made.add(wishes.create(party, "Impreza " + i, WishService.today().plusDays(i), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow());
        }
        assertThat(wishes.create(party, "Szósta", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST, true)).isEmpty();
        wishes.close(party, made.get(0).id());
        assertThat(wishes.create(party, "Szósta", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST, true)).isPresent();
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
            made.add(wishes.create(party, "Impreza " + i, WishService.today().plusDays(i), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow());
        }
        wishes.close(party, made.get(0).id());
        WishService.Event sixth = wishes.create(party, "Szósta", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();

        assertThat(wishes.reopen(party, made.get(0).id())).isEqualTo(WishService.Reopened.TOO_MANY);
        assertThat(wishes.openEvents(party)).isEqualTo(WishService.MAX_OPEN_EVENTS);
        assertThat(wishes.event(party, made.get(0).id()).orElseThrow().closed()).as("still closed").isTrue();

        wishes.close(party, sixth.id());
        assertThat(wishes.reopen(party, made.get(0).id())).isEqualTo(WishService.Reopened.REOPENED);
        assertThat(wishes.reopen(party, made.get(1).id())).as("open already: nothing to count").isEqualTo(WishService.Reopened.REOPENED);
        assertThat(wishes.openEvents(party)).isEqualTo(WishService.MAX_OPEN_EVENTS);
    }

    /** A new name and day: the links and the wishes as they were, a wrong day refused, and a past event moved ahead counted as reopened. */
    @Test
    void theNameAndTheDay_areChanged_withTheLinksKept_andTheLimitOfOpenEvents() {
        String party = party();
        WishService.Event event = event(party);
        add(event.token(), "Wilki - Baśka");
        java.time.LocalDate later = WishService.today().plusDays(90);

        assertThat(wishes.changeDetails(party, event.id(), "Wesele Ani i Jakuba", later)).isEqualTo(WishService.Changed.CHANGED);
        WishService.Event moved = wishes.byToken(event.token()).orElseThrow();
        assertThat(moved.name()).isEqualTo("Wesele Ani i Jakuba");
        assertThat(moved.date()).isEqualTo(later);
        assertThat(moved.wishCount()).isEqualTo(1);

        for (java.time.LocalDate wrong : List.of(WishService.today().minusDays(1), event.latestDate().plusDays(1))) {
            assertThat(wishes.changeDetails(party, event.id(), "Inna", wrong)).isEqualTo(WishService.Changed.WRONG_DAY);
        }
        assertThat(wishes.changeDetails(party(), event.id(), "Inna", later)).as("another party's event").isEqualTo(WishService.Changed.NOT_FOUND);
        assertThat(wishes.event(party, event.id()).orElseThrow().name()).isEqualTo("Wesele Ani i Jakuba");

        // yesterday's party: its name may be corrected, its day moved ahead only while there is room for one more open event
        java.time.LocalDate yesterday = WishService.today().minusDays(1);
        jdbc.update("UPDATE wish_event SET event_date = ? WHERE id = ?", java.sql.Date.valueOf(yesterday), event.id());
        assertThat(wishes.changeDetails(party, event.id(), "Poprawiny", yesterday)).isEqualTo(WishService.Changed.CHANGED);
        List<WishService.Event> open = new ArrayList<>();
        for (int i = 0; i < WishService.MAX_OPEN_EVENTS; i++) {
            open.add(event(party));
        }
        assertThat(wishes.changeDetails(party, event.id(), "Poprawiny", later)).isEqualTo(WishService.Changed.TOO_MANY);
        assertThat(wishes.changeDetails(party, open.get(0).id(), "Przełożone", later)).as("open already: nothing to count").isEqualTo(WishService.Changed.CHANGED);
        wishes.close(party, open.get(0).id());
        assertThat(wishes.changeDetails(party, event.id(), "Poprawiny", later)).isEqualTo(WishService.Changed.CHANGED);
        assertThat(wishes.openEvents(party)).isEqualTo(WishService.MAX_OPEN_EVENTS);
    }

    @Test
    void aParty_keepsAtMostTwentyEvents_closedOrNot_andListsEachOfThem() {
        String party = party();
        List<WishService.Event> made = new ArrayList<>();
        for (int i = 0; i < WishService.MAX_EVENTS; i++) {
            WishService.Event one = wishes.create(party, "Impreza " + i, WishService.today().plusDays(i), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
            wishes.close(party, one.id());
            made.add(one);
        }
        assertThat(wishes.create(party, "Jedna za dużo", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST, true)).isEmpty();
        assertThat(wishes.events(party)).isEqualTo(WishService.MAX_EVENTS);
        assertThat(wishes.eventsOf(party)).hasSize(WishService.MAX_EVENTS);

        wishes.delete(party, made.get(0).id());
        assertThat(wishes.create(party, "Jedna za dużo", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST, true)).isPresent();
    }

    /**
     * The version before {@code typed} (V96), back after a rollback, makes a 👍 given by writing the song a wish and leaves {@code typed}
     * as it was: one guest who wrote the song, not two — in the event's numbers, too.
     */
    @Test
    void aTypedVote_madeAWishByTheVersionBefore_isCountedOnce() {
        String party = party();
        WishService.Event event = event(party);
        add(event.token(), "Kult - Arahja", WishVisibility.SHOWN);
        long kult = idOf(event, "Kult - Arahja");
        wishes.vote(event.id(), kult, true, someone());
        String writer = someone();
        wishes.wroteListed(event.id(), kult, writer);
        jdbc.update("UPDATE guest_wish_choice SET wrote = true WHERE wish_id = ? AND guest = ?", kult, writer);
        jdbc.update("UPDATE guest_wish SET wishes = wishes + 1, votes = votes - 1 WHERE id = ?", kult);
        jdbc.update("UPDATE wish_event SET wish_count = wish_count + 1 WHERE id = ?", event.id());
        assertEachNumberIsGuests(event);

        assertThat(wishes.wishes(event.id())).containsExactly(new WishService.Wish("Kult - Arahja", 2, 1, true));
        assertThat(wishes.namedWishes(event.id())).containsExactly(new WishService.Wish("Kult - Arahja", 2, 1, true));
    }

    /**
     * "Piosenek na gościa" (V93): the event's own number, kept when it is made and changed after, the nearest allowed one for any other;
     * an event the version before made (its INSERT names no such column) lets five, as it did.
     */
    @Test
    void theSongsPerGuest_areTheEvents_keptAndChanged_fiveForAnEventMadeBefore() {
        String party = party();
        WishService.Event event = wishes.create(party, "Wesele Ani i Kuby", WishService.today().plusDays(30), GuestTheme.CLASSIC, 3, true)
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

    /** Whether the guests see each other's songs is what the DJ answered making the event, until they switch it. */
    @Test
    void theGuestsList_isAsTheDjAnswered_untilSwitched() {
        String party = party();
        WishService.Event event = wishes.create(party, "Wesele Ani i Kuby", WishService.today().plusDays(30), GuestTheme.CLASSIC,
                WishService.PER_GUEST, false).orElseThrow();
        assertThat(event.guestsVote()).isFalse();
        assertThat(wishes.byToken(event.token()).orElseThrow().guestsVote()).isFalse();
        assertThat(wishes.setGuestsVote(party, event.id(), true)).isTrue();
        assertThat(wishes.event(party, event.id()).orElseThrow().guestsVote()).isTrue();
    }

    /** The look of the guests' page is the event's own: the party's "Motyw dla gości" changed during a party leaves it as it was. */
    @Test
    void theEventsLook_isItsOwn_keptAndChanged_notTheParties() {
        String party = party();
        WishService.Event event = wishes.create(party, "Wesele Ani i Kuby", WishService.today().plusDays(30),
                GuestTheme.WEDDING, WishService.PER_GUEST, true).orElseThrow();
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
        add(event.token(), "Wilki - Baśka");
        assertThat(wishes.newLink(party, event.id())).isTrue();
        assertThat(wishes.byToken(event.token())).isEmpty();
        assertThat(add(event.token(), "Wilki - Baśka")).isEqualTo(WishService.Added.CLOSED);
        String token = wishes.event(party, event.id()).orElseThrow().token();
        assertThat(token).isNotEqualTo(event.token()).hasSize(22);
        assertThat(add(token, "Wilki - Baśka")).isEqualTo(WishService.Added.ADDED);
        assertThat(wishes.wishes(event.id())).containsExactly(new WishService.Wish("Wilki - Baśka", 2, 0, true));
    }

    /** The events follow "Zmień kod imprezy" (V49: ON UPDATE CASCADE) and go with the party, their wishes with them. */
    @Test
    void theEvents_followTheNewCode_andGoWithTheParty() {
        String party = party();
        WishService.Event event = event(party);
        add(event.token(), "Wilki - Baśka");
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
        WishService.Event past = wishes.create(party, "Po imprezie", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
        WishService.Event old = wishes.create(party, "Dawno", WishService.today().plusDays(10), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
        add(past.token(), "Wilki - Baśka");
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
        WishService.Event later = wishes.create(party, "Później", WishService.today().plusDays(20), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
        WishService.Event sooner = wishes.create(party, "Wcześniej", WishService.today().plusDays(2), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
        WishService.Event past = wishes.create(party, "Było", WishService.today(), GuestTheme.CLASSIC, WishService.PER_GUEST, true).orElseThrow();
        jdbc.update("UPDATE wish_event SET event_date = ? WHERE id = ?", java.sql.Date.valueOf(WishService.today().minusDays(3)), past.id());
        assertThat(wishes.eventsOf(party)).extracting(WishService.Event::id).containsExactly(sooner.id(), later.id(), past.id());
        assertThat(wishes.openEvents(party)).isEqualTo(2);
    }

    /**
     * A vote holds the event's row by its key until it ends, so nobody who changes the event's songs or its plan may wait for it there: they
     * hold that row and then need a song the voter has — each would wait for the other. Here the vote stays open, so a stronger lock is caught
     * every time, not only when the threads happen to meet.
     */
    @Test
    void whoeverChangesTheSongsOrThePlan_doesNotWaitForAVote_onTheEventsRow() {
        String party = party();
        WishService.Event event = event(party);
        for (String song : List.of("baśka", "arahja", "sto lat")) {
            add(event.token(), song);
        }
        add(event.token(), "whisky", WishVisibility.WAITING);
        add(event.token(), "Kult - Celina", WishVisibility.SHOWN);
        WishService.Waiting whisky = wishes.waiting(Integer.MAX_VALUE).stream().filter(wish -> wish.eventId() == event.id()).findFirst().orElseThrow();
        plans.newHostLink(party, event.id());
        String hosts = plans.hostToken(party, event.id()).orElseThrow();
        List<EventPlanService.Moment> moments = List.of(new EventPlanService.Moment("Tort", null, null, null));
        Map<String, Callable<Object>> changes = new LinkedHashMap<>();
        changes.put("a wish", () -> add(event.token(), "Dżem - Whisky"));
        changes.put("Popraw", () -> wishes.correct(party, event.id(), "baśka", "Wilki - Baśka"));
        changes.put("Popraw to a song listed", () -> wishes.correct(party, event.id(), "arahja", "Kult - Celina"));
        changes.put("Usuń", () -> wishes.remove(party, event.id(), "sto lat"));
        changes.put("Ukryj", () -> wishes.setShown(party, event.id(), "Kult - Celina", false));
        changes.put("Pokaż je gościom", () -> wishes.showEarlier(party, event.id()));
        changes.put("the AI's answer", () -> {
            wishes.settle(whisky, "Dżem - Whisky", WishVisibility.SHOWN);
            return null;
        });
        changes.put("the AI asked later", () -> {
            wishes.askLater(event.id(), 60);
            return null;
        });
        changes.put("the plan saved", () -> plans.save(event.id(), moments, null, null, EventPlanService.BY_DJ));
        changes.put("the plan saved by the hosts", () -> plans.saveByHosts(hosts, moments, null, null, null));
        changes.put("Wyczyść plan", () -> plans.clear(event.id()));
        changes.put("a template", () -> plans.startFrom(event.id(), List.of("Tort"), EventPlanService.BY_DJ));

        List<String> waited = new ArrayList<>();
        ExecutorService others = Executors.newCachedThreadPool();
        try {
            new TransactionTemplate(transactions).executeWithoutResult(vote -> {
                jdbc.queryForList("SELECT id FROM wish_event WHERE id = ? FOR KEY SHARE", Long.class, event.id());
                changes.forEach((name, change) -> {
                    try {
                        others.submit(change).get(5, TimeUnit.SECONDS);
                    } catch (TimeoutException e) {
                        waited.add(name);
                    } catch (Exception e) {
                        throw new IllegalStateException(name, e);
                    }
                });
            });
        } finally {
            others.shutdown();
        }
        assertThat(waited).as("waited for the vote").isEmpty();
        assertThat(wishes.wishes(event.id())).extracting(WishService.Wish::songName)
                .containsExactlyInAnyOrder("Dżem - Whisky", "Wilki - Baśka", "Kult - Celina");
        assertThat(plans.plan(event.id()).moments()).isEqualTo(moments);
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
