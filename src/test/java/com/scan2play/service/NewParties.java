package com.scan2play.service;

import com.scan2play.repository.SongRequestRepository;

import static org.mockito.Mockito.mock;

/** {@link NewPartyService} for the controllers' tests: its writes of the settings go through the commands given, the rest to mocks. */
public final class NewParties {

    private NewParties() {
    }

    public static NewPartyService of(PartySettingsCommandService commands) {
        return new NewPartyService(commands, PartySchedules.of(commands), mock(SongRequestRepository.class), mock(DjService.class),
                mock(DeckSetService.class), mock(GuestRequestLimiter.class));
    }
}
