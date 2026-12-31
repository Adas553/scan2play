package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.service.EveningSummaryService;
import com.scan2play.service.Plans;
import com.scan2play.service.SongRequestCommandService;
import com.scan2play.service.WishService;
import com.scan2play.service.WishService.Wish;
import org.assertj.core.api.ThrowableAssert;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.ui.ConcurrentModel;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * "Dodaj zaznaczone" (V92) takes the wishes as they are at the click, and the guests may have written more since the DJ's list was
 * drawn: a song of two names ("Kygo - …", "Kygo & Selena Gomez - …") goes by the one more of them wrote, which that may change.
 */
class DjWishQueueControllerTest {

    private static final String PARTY = "PUB01";

    /** The party's event, so many days from this evening. */
    private static WishService.Event event(int days) {
        return new WishService.Event(WishControllers.EVENT, PARTY, "t", "Sylwester", EveningSummaryService.eveningOf(Instant.now()).plusDays(days),
                true, 7, Instant.now(), com.scan2play.model.GuestTheme.CLASSIC, WishService.PER_GUEST, false);
    }

    private static DjSessionHelper helper() {
        DjSessionHelper helper = mock(DjSessionHelper.class);
        when(helper.require(eq(PARTY), any(), any(), any()))
                .thenReturn(PartySettingsEntity.builder().partyCode(PARTY).ownerId("owner").active(true).build());
        return helper;
    }

    /** What goes into the queue when the event has these {@code wishes} at the click and the DJ ticked {@code songs}. */
    @SuppressWarnings("unchecked")
    private static List<Wish> added(List<Wish> wishes, String... songs) {
        WishService service = mock(WishService.class);
        when(service.event(PARTY, WishControllers.EVENT)).thenReturn(Optional.of(event(0)));
        when(service.namedWishes(WishControllers.EVENT)).thenReturn(wishes);
        SongRequestCommandService commands = mock(SongRequestCommandService.class);

        WishControllers.djQueue(service, helper(), Plans.off(), commands).add(WishControllers.EVENT, PARTY,
                new LinkedMultiValueMap<>(Map.of("song", List.of(songs))), new ConcurrentModel(), null, new MockHttpSession());

        ArgumentCaptor<List<Wish>> picked = ArgumentCaptor.forClass(List.class);
        verify(commands).addWishes(eq(PARTY), picked.capture(), any());
        return picked.getValue();
    }

    @Test
    void aSongThatTookItsOtherName_sinceTheListWasDrawn_isStillAdded_withAllItsVotes() {
        assertThat(added(List.of(new Wish("Kygo & Selena Gomez - It Ain't Me", 3, 5, true), new Wish("Kygo - It Ain't Me", 6, 0, true),
                new Wish("Kult - Arahja", 5, 0, true)), "Kygo - It Ain't Me"))
                .containsExactly(new Wish("Kygo & Selena Gomez - It Ain't Me", 9, 5, true));
    }

    /** The card is this evening's: another day's event opened by hand (its number in the address) is a 404, the list and the adding. */
    @Test
    void anEventOfAnotherEvening_isA404_andNothingIsAdded() {
        for (int days : new int[]{-1, 1}) {
            WishService service = mock(WishService.class);
            when(service.event(PARTY, WishControllers.EVENT)).thenReturn(Optional.of(event(days)));
            SongRequestCommandService commands = mock(SongRequestCommandService.class);
            DjWishQueueController controller = WishControllers.djQueue(service, helper(), Plans.off(), commands);

            assertNotFound(() -> controller.list(WishControllers.EVENT, PARTY, new ConcurrentModel(), null, new MockHttpSession()));
            assertNotFound(() -> controller.add(WishControllers.EVENT, PARTY, new LinkedMultiValueMap<>(Map.of("song", List.of("Kult - Arahja"))),
                    new ConcurrentModel(), null, new MockHttpSession()));
            verify(commands, never()).addWishes(any(), any(), any());
        }
    }

    private static void assertNotFound(ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
                refused -> assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    /** The other way round: both artists ticked, and by now two songs of that title, one of each — one box is one song. */
    @Test
    void oneTickedSong_isNeverTwo_andTwoNamesOfOne_areOne() {
        List<Wish> wishes = List.of(new Wish("Kygo - Lost", 9, 0, true), new Wish("Selena Gomez - Lost", 7, 0, true));
        assertThat(added(wishes, "Kygo & Selena Gomez - Lost")).containsExactly(wishes.get(0));
        assertThat(added(wishes, "Kygo - Lost", "Kygo - Lost (Live)")).containsExactly(wishes.get(0));
        assertThat(added(wishes, "Selena Gomez - Lost", "Kygo - Lost")).as("the most wished first, whatever the form's order").isEqualTo(wishes);
        assertThat(added(wishes, "Metallica - One")).as("only the event's own wishes").isEmpty();
    }
}
