package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.CommentStyle;
import com.scan2play.model.VibeType;
import com.scan2play.service.NewPartyService;
import com.scan2play.service.PartySettingsCommandService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The party's vibe: the DJ's own words about it ({@code POST /dj/dashboard/party-words}, V16, with "Kto gra") — one line, at most 150 characters,
 * empty clears them, only the party's own DJ — and the vibes of the list (V16: LATINO instead of three).
 */
class DjPartySettingsControllerVibeTest {

    private static final String PARTY = "ABC12";

    private PartySettingsCommandService settingsService;
    private DjSessionHelper sessionHelper;
    private MockMvc mockMvc;
    private OAuth2AuthenticationToken token;
    private MockHttpSession session;

    @BeforeEach
    void setUp() {
        settingsService = mock(PartySettingsCommandService.class);
        sessionHelper = mock(DjSessionHelper.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new DjPartySettingsController(
                settingsService, mock(com.scan2play.service.PartyCodeService.class), sessionHelper, com.scan2play.service.Plans.off(), com.scan2play.service.PartySchedules.of(settingsService), com.scan2play.service.NewParties.of(settingsService), com.scan2play.service.PartySchedules.messages())).build();
        token = new OAuth2AuthenticationToken(
                new DefaultOAuth2User(AuthorityUtils.createAuthorityList("ROLE_USER"), Map.of("sub", "owner"), "sub"),
                AuthorityUtils.createAuthorityList("ROLE_USER"), "google");
        session = new MockHttpSession();
    }

    /**
     * Posts the card "Impreza"'s words (one form, {@code POST /dj/dashboard/party-words}, the design review 2026-10-10) and gives the
     * party after what the controller asked the settings service to change.
     */
    @SuppressWarnings("unchecked")
    private PartySettingsEntity sendWords(String note, String name) throws Exception {
        var request = post("/dj/dashboard/party-words").param("partyCode", PARTY).principal(token).session(session);
        if (note != null) {
            request.param("vibeNote", note);
        }
        if (name != null) {
            request.param("djName", name);
        }
        mockMvc.perform(request).andExpect(status().is3xxRedirection());
        ArgumentCaptor<Consumer<PartySettingsEntity>> updater = ArgumentCaptor.forClass(Consumer.class);
        verify(sessionHelper).require(eq(PARTY), eq(com.scan2play.model.StaffPermission.VIBE), any(), any());   // a co-organiser's too (V32)
        verify(settingsService).updateSettings(eq(PARTY), updater.capture());
        PartySettingsEntity party = PartySettingsEntity.builder().partyCode(PARTY).vibeNote("the old note").djName("DJ Old").build();
        updater.getValue().accept(party);
        return party;
    }

    /** The note alone (the name's field left empty). */
    private String send(String note) throws Exception {
        return sendWords(note, null).getVibeNote();
    }

    /** Who plays (V17) alone. */
    private String sendDjName(String name) throws Exception {
        return sendWords(null, name).getDjName();
    }

    @Test
    void theNoteAndWhoPlays_areSavedTogether() throws Exception {
        PartySettingsEntity party = sendWords("wesele 40+", "DJ Koko");
        assertThat(party.getVibeNote()).isEqualTo("wesele 40+");
        assertThat(party.getDjName()).isEqualTo("DJ Koko");
    }

    @Test
    void whoPlays_isKeptOnOneLine() throws Exception {
        assertThat(sendDjName("  DJ\n Koko ")).isEqualTo("DJ Koko");
    }

    @Test
    void whoPlays_isCutTo60Characters() throws Exception {
        assertThat(sendDjName("x".repeat(200))).hasSize(PartySettingsEntity.DJ_NAME_MAX);
    }

    @Test
    void whoPlays_emptyClearsIt() throws Exception {
        assertThat(sendDjName("  ")).isNull();
    }

    @Test
    void theNote_isKeptOnOneLine() throws Exception {
        assertThat(send("  wesele 40+,\n  polskie przeboje,   bez rapu ")).isEqualTo("wesele 40+, polskie przeboje, bez rapu");
    }

    @Test
    void aLongNote_isCutTo150Characters() throws Exception {
        assertThat(send("x".repeat(400))).hasSize(PartySettingsEntity.VIBE_NOTE_MAX);
    }

    @Test
    void anEmptyNote_clearsIt() throws Exception {
        assertThat(send("   ")).isNull();
    }

    @Test
    void noNoteAtAll_clearsIt() throws Exception {
        assertThat(send(null)).isNull();
    }

    @Test
    void anotherDjsParty_isNotChanged() throws Exception {
        doThrow(new org.springframework.security.access.AccessDeniedException("not yours"))
                .when(sessionHelper).require(eq(PARTY), any(), any(), any());

        try {
            mockMvc.perform(post("/dj/dashboard/party-words").param("partyCode", PARTY).param("vibeNote", "x").principal(token).session(session));
        } catch (Exception expected) {
            // the access denial surfaces from the standalone MockMvc
        }
        verify(settingsService, never()).updateSettings(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void theCommentStyle_isSaved_forTheDjsOwnParty_andAnUnknownOneIsRefused() throws Exception {
        mockMvc.perform(post("/dj/dashboard/comment-style").param("partyCode", PARTY).param("commentStyle", "SARCASTIC")
                .principal(token).session(session)).andExpect(status().is3xxRedirection());

        verify(sessionHelper).require(eq(PARTY), eq(com.scan2play.model.StaffPermission.VIBE), any(), any());   // a co-organiser's too (V32)
        ArgumentCaptor<Consumer<PartySettingsEntity>> updater = ArgumentCaptor.forClass(Consumer.class);
        verify(settingsService).updateSettings(eq(PARTY), updater.capture());
        PartySettingsEntity party = PartySettingsEntity.builder().partyCode(PARTY).build();
        assertThat(party.getCommentStyle()).as("a new party's style").isEqualTo(CommentStyle.CLASSIC);
        updater.getValue().accept(party);
        assertThat(party.getCommentStyle()).isEqualTo(CommentStyle.SARCASTIC);

        mockMvc.perform(post("/dj/dashboard/comment-style").param("partyCode", PARTY).param("commentStyle", "RUDE")
                .principal(token).session(session)).andExpect(status().isBadRequest());
    }

    @Test
    void theLatinoVibe_canBeChosen_theThreeItReplacedCannot() throws Exception {
        mockMvc.perform(post("/dj/dashboard/vibe").param("partyCode", PARTY).param("newVibe", "LATINO").principal(token).session(session))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(post("/dj/dashboard/vibe").param("partyCode", PARTY).param("newVibe", "SALSA_AND_TIMBA").principal(token).session(session))
                .andExpect(status().isBadRequest());
        assertThat(VibeType.valueOf("KIDS")).isNotNull();
    }
    /** The guests' dedications (V38) on or off, saved as soon as picked — by whoever may change the vibe (V32). */
    @SuppressWarnings("unchecked")
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void theDedications_areSwitchedOnOrOff(boolean on) throws Exception {
        mockMvc.perform(post("/dj/dashboard/dedications").param("partyCode", PARTY).param("on", String.valueOf(on))
                .principal(token).session(session)).andExpect(status().is3xxRedirection());

        ArgumentCaptor<Consumer<PartySettingsEntity>> updater = ArgumentCaptor.forClass(Consumer.class);
        verify(sessionHelper).require(eq(PARTY), eq(com.scan2play.model.StaffPermission.VIBE), any(), any());
        verify(settingsService).updateSettings(eq(PARTY), updater.capture());
        PartySettingsEntity party = PartySettingsEntity.builder().partyCode(PARTY).dedicationsOn(!on).build();
        updater.getValue().accept(party);
        assertThat(party.isDedicationsOn()).isEqualTo(on);
    }

    /** The controller over a {@link NewPartyService} whose every change of the vibe ends {@code consents} "✓ Przyjmij". */
    private MockMvc endingConsents(int consents) {
        NewPartyService newParties = mock(NewPartyService.class);
        when(newParties.changeVibe(eq(PARTY), any())).thenReturn(consents);
        return MockMvcBuilders.standaloneSetup(new DjPartySettingsController(settingsService, mock(com.scan2play.service.PartyCodeService.class),
                sessionHelper, com.scan2play.service.Plans.off(), com.scan2play.service.PartySchedules.of(settingsService), newParties,
                com.scan2play.service.PartySchedules.messages())).build();
    }

    private MockHttpServletRequestBuilder inPolish(String path, String field, String value) {
        return post(path).param("partyCode", PARTY).param(field, value).principal(token).session(session).locale(Locale.forLanguageTag("pl"));
    }

    /** The AI says no again to songs the DJ has taken: the DJ hears it where the change is made, not from a guest. */
    @Test
    void aChangeThatEndsTheDjsConsents_saysHowMany_inTheBackgroundAndAsThePanelsNote() throws Exception {
        String said = "Zapisane. AI oceni od nowa piosenki przyjęte wcześniej przyciskiem „✓ Przyjmij”: 3.";
        for (String[] form : new String[][]{{"/dj/dashboard/vibe", "newVibe", "LATINO"}, {"/dj/dashboard/party-words", "vibeNote", "wesele"}}) {
            endingConsents(3).perform(inPolish(form[0], form[1], form[2]).header("X-Requested-With", "fetch")).andExpect(status().isOk())
                    .andExpect(content().contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8))).andExpect(content().string(said));
            verify(sessionHelper, never()).note(any(), any());

            endingConsents(3).perform(inPolish(form[0], form[1], form[2])).andExpect(redirectedUrl("/dj/dashboard"));
            verify(sessionHelper).note(session, new DjSessionHelper.Note("history.restore.all.said", said, false));
            clearInvocations(sessionHelper);
        }
    }

    @Test
    void aChangeThatEndsNone_needsNoWords() throws Exception {
        endingConsents(0).perform(inPolish("/dj/dashboard/vibe", "newVibe", "LATINO").header("X-Requested-With", "fetch"))
                .andExpect(status().isNoContent());
        endingConsents(0).perform(inPolish("/dj/dashboard/party-words", "vibeNote", "wesele")).andExpect(redirectedUrl("/dj/dashboard"));
        verify(sessionHelper, never()).note(any(), any());
    }
}
