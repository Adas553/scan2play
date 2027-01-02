package com.scan2play.controller;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.StaffPermission;
import com.scan2play.repository.PartySettingsRepository;
import com.scan2play.service.DjService;
import com.scan2play.service.EveningSummaryService;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.PartySettingsCommandService;
import com.scan2play.service.PartySettingsQueryService;
import com.scan2play.service.PartyStaffService;
import com.scan2play.service.PlayHistoryService;
import com.scan2play.service.PushNotificationService;
import com.scan2play.service.QrCodeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.view.InternalResourceViewResolver;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Every endpoint of the panel refuses a person of the staff who was not given its permission — on the server: a hidden button is only
 * the look (V32). The real {@link DjSessionHelper} over a person whose row has every permission but the one tested (refused), then
 * only that one (let through); what is never handed over is refused even with every permission. A new endpoint belongs in this list.
 */
class StaffPermissionEndpointsTest {

    private static final String PUB = "PUB01";

    private final PartySettingsEntity pub = PartySettingsEntity.builder().partyCode(PUB).ownerId("pub-owner").active(true).build();
    private PartyStaffService staff;
    private final com.scan2play.service.SongRequestCommandService songCommands = mock(com.scan2play.service.SongRequestCommandService.class);
    private MockMvc mockMvc;
    private final OAuth2AuthenticationToken kasia = new OAuth2AuthenticationToken(new DefaultOAuth2User(
            AuthorityUtils.createAuthorityList("ROLE_USER"), Map.of("sub", "kasia"), "sub"), AuthorityUtils.createAuthorityList("ROLE_USER"), "google");

    @BeforeEach
    void setUp() {
        PartySettingsQueryService query = mock(PartySettingsQueryService.class);
        when(query.getSettings(PUB)).thenReturn(pub);
        staff = mock(PartyStaffService.class);
        when(staff.partiesOf(anyString())).thenReturn(List.of(pub));
        PartySettingsRepository parties = mock(PartySettingsRepository.class);
        when(parties.findByOwnerId(anyString())).thenReturn(Optional.empty());
        DjSessionHelper helper = new DjSessionHelper(query, mock(PartySettingsCommandService.class), parties, staff);

        PlayHistoryService history = mock(PlayHistoryService.class);
        when(history.getHistory(any(), org.mockito.ArgumentMatchers.anyInt(), any())).thenReturn(new PlayHistoryService.Page(List.of(), false));
        com.scan2play.service.WishService wishes = WishControllers.wishes(PUB);
        DjDashboardController dashboard = new DjDashboardController(mock(DjService.class), mock(PartySettingsCommandService.class),
                mock(QrCodeService.class), helper, history, mock(GuestRequestLimiter.class), mock(PushNotificationService.class), staff, mock(com.scan2play.service.StaffInvitationService.class), com.scan2play.service.Plans.off(), new com.scan2play.service.AiHealthMonitor(), com.scan2play.service.PartySchedules.texts(), mock(com.scan2play.service.WelcomeEmailService.class), com.scan2play.service.FreeAiLimit.off(), wishes, org.mockito.Mockito.mock(com.scan2play.service.PollService.class), org.mockito.Mockito.mock(com.scan2play.service.EventPlanService.class), org.mockito.Mockito.mock(com.scan2play.service.WishPickList.class));
        ReflectionTestUtils.setField(dashboard, "rawBaseUrl", "http://localhost:8080");
        dashboard.init();
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new DjSongController(DjSongControllerTest.restoring(), helper, com.scan2play.service.Plans.off(), songCommands, codesAsTexts()),
                        new DjPartySettingsController(mock(PartySettingsCommandService.class), mock(com.scan2play.service.PartyCodeService.class), helper, com.scan2play.service.Plans.off(), com.scan2play.service.PartySchedules.of(mock(PartySettingsCommandService.class)), com.scan2play.service.NewParties.of(mock(PartySettingsCommandService.class)), codesAsTexts()),
                        dashboard,
                        new DjSummaryController(oneEvening(), helper, codesAsTexts(), com.scan2play.service.Plans.off(), "https://www.scan2play.com.pl/"),
                        new StaffController(staff, mock(PartySettingsCommandService.class), helper,
                                mock(com.scan2play.service.StaffInvitationService.class), com.scan2play.service.Plans.off()),
                        new FeedbackController(mock(com.scan2play.repository.FeedbackRepository.class), helper),
                        new DjLibraryController(mock(com.scan2play.service.DjLibraryService.class), helper,
                                com.scan2play.service.Plans.off(), codesAsTexts(), mock(PartySettingsCommandService.class),
                                DjLibraryController.MAX_BYTES),
                        new PartyLogoController(mock(com.scan2play.service.PartyLogoService.class), query, helper,
                                com.scan2play.service.Plans.off(), codesAsTexts()),
                        WishControllers.djWishes(wishes, helper, com.scan2play.service.Plans.off(), codesAsTexts()),
                        WishControllers.djPlan(wishes, helper, com.scan2play.service.Plans.off(), codesAsTexts()),
                        WishControllers.djQueue(PUB, helper, com.scan2play.service.Plans.off()),
                        new DjPollsController(PollControllers.polls(PUB), helper, com.scan2play.service.Plans.off(), codesAsTexts()),
                        new DjNewPartyController(com.scan2play.service.NewParties.of(mock(PartySettingsCommandService.class)), helper,
                                com.scan2play.service.PartySchedules.texts(), com.scan2play.service.Plans.off(),
                                mock(com.scan2play.service.BingoService.class), mock(com.scan2play.service.PollService.class), codesAsTexts()),
                        new DjBingoController(PollControllers.bingo(PUB), helper, com.scan2play.service.Plans.off()))
                .setViewResolvers(new InternalResourceViewResolver("/WEB-INF/views/", ".html")).build();
    }

    private void kasiaMay(Set<StaffPermission> permissions) {
        when(staff.accessOf(pub, "kasia")).thenReturn(Optional.of(new PartyStaffService.Access(pub, false, permissions)));
    }

    /** The answer's status — a request let through is answered (below 400), not only "nothing thrown" (the review of 2026-10-14). */
    private int perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.principal(kasia).session(new MockHttpSession())).andReturn().getResponse().getStatus();
    }

    static Stream<Arguments> delegated() {
        return Stream.of(
                Arguments.of(StaffPermission.QUEUE, post("/dj/dashboard/play").param("id", "1").param("partyCode", PUB)),
                Arguments.of(StaffPermission.QUEUE, post("/dj/dashboard/dismiss").param("id", "1").param("partyCode", PUB)),
                Arguments.of(StaffPermission.QUEUE, post("/dj/dashboard/restore").param("id", "1").param("partyCode", PUB)),
                Arguments.of(StaffPermission.QUEUE, post("/dj/dashboard/restore").header("X-Requested-With", "fetch").param("id", "1").param("partyCode", PUB)),
                Arguments.of(StaffPermission.QUEUE, post("/dj/dashboard/restore-day").param("day", "2027-01-02").param("partyCode", PUB)),
                Arguments.of(StaffPermission.QUEUE, post("/dj/dashboard/keep-queue").param("partyCode", PUB)),
                Arguments.of(StaffPermission.QUEUE, post("/dj/dashboard/keep-queue").header("X-Requested-With", "fetch").param("partyCode", PUB)),
                Arguments.of(StaffPermission.QUEUE, post("/dj/dashboard/restore-day").header("X-Requested-With", "fetch").param("day", "2027-01-02").param("partyCode", PUB)),
                Arguments.of(StaffPermission.QUEUE, post("/dj/dashboard/add-song").param("song", "Wilki - Baśka").param("partyCode", PUB)),
                Arguments.of(StaffPermission.TIPS, post("/dj/dashboard/tip-count").param("id", "1").param("partyCode", PUB)),
                Arguments.of(StaffPermission.CLEAR_QUEUE, post("/dj/dashboard/clear-queue").param("partyCode", PUB)),
                Arguments.of(StaffPermission.OPEN_CLOSE, post("/dj/end-party").param("partyCode", PUB)),
                Arguments.of(StaffPermission.OPEN_CLOSE, post("/dj/start-party").param("partyCode", PUB)),
                Arguments.of(StaffPermission.HISTORY, get("/dj/history-view/fragment").param("partyCode", PUB)),
                Arguments.of(StaffPermission.HISTORY, get("/dj/history-view").param("party", PUB)),
                Arguments.of(StaffPermission.VIBE, post("/dj/dashboard/vibe").header("X-Requested-With", "fetch").param("partyCode", PUB)
                        .param("newVibe", "ANY")),
                Arguments.of(StaffPermission.VIBE, post("/dj/dashboard/party-words").header("X-Requested-With", "fetch").param("partyCode", PUB)
                        .param("vibeNote", "wesele")),
                Arguments.of(StaffPermission.VIBE, post("/dj/dashboard/vibe").param("partyCode", PUB).param("newVibe", "ANY")),
                Arguments.of(StaffPermission.VIBE, post("/dj/dashboard/comment-style").param("partyCode", PUB).param("commentStyle", "FUNNY")),
                Arguments.of(StaffPermission.VIBE, post("/dj/dashboard/dedications").param("partyCode", PUB).param("on", "false")),
                Arguments.of(StaffPermission.VIBE, post("/dj/dashboard/guest-theme").param("partyCode", PUB).param("theme", "SCARY")),
                Arguments.of(StaffPermission.VIBE, post("/dj/dashboard/party-words").param("partyCode", PUB).param("vibeNote", "x")
                        .param("djName", "x")),
                // the QR print as the DJ sets it (V46): the party's words, as the vibe note
                Arguments.of(StaffPermission.VIBE, post("/dj/qr-print/settings").param("partyCode", PUB).param("heading", "x")),
                Arguments.of(StaffPermission.LIMITS, post("/dj/dashboard/limits").param("partyCode", PUB).param("requestLimit", "2")
                        .param("cooldownMinutes", "3").param("duplicateCheckWindow", "5")),
                Arguments.of(StaffPermission.LIMITS, post("/dj/dashboard/guest-limit-reset").param("partyCode", PUB)),
                Arguments.of(StaffPermission.HOST_LISTS, post("/dj/dashboard/host-lists").param("partyCode", PUB).param("blocked", "x")),
                Arguments.of(StaffPermission.HOST_LISTS, post("/dj/dashboard/host-link").param("partyCode", PUB).param("link", "off")),
                Arguments.of(StaffPermission.SUMMARY, get("/dj/summary").param("party", PUB)),
                Arguments.of(StaffPermission.SUMMARY, get("/dj/summary/csv").param("party", PUB)),
                // the evening's title and its hosts' link (V61)
                Arguments.of(StaffPermission.SUMMARY, post("/dj/summary/title").param("party", PUB).param("evening", "2026-10-10").param("title", "x")),
                Arguments.of(StaffPermission.SUMMARY, post("/dj/summary/share").param("party", PUB).param("evening", "2026-10-10")),
                Arguments.of(StaffPermission.SUMMARY, post("/dj/summary/share/off").param("party", PUB).param("evening", "2026-10-10")),
                // "Życzenia przed imprezą" (V68): the events, their links, the wishes, the invitation's print
                Arguments.of(StaffPermission.WISHES, get("/dj/wishes").param("party", PUB).param("event", "1")),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/create").param("partyCode", PUB).param("name", "Wesele")
                        .param("date", com.scan2play.service.WishService.today().plusDays(1).toString())),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/closed").param("partyCode", PUB).param("closed", "true")),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/closed").param("partyCode", PUB).param("closed", "false")),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/details").param("partyCode", PUB).param("name", "Wesele").param("date", "2090-06-14")),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/link").param("partyCode", PUB)),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/guests-vote").param("partyCode", PUB).param("on", "true")),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/visibility").param("partyCode", PUB).param("song", "Wilki - Baśka")
                        .param("shown", "false")),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/show-earlier").param("partyCode", PUB)),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/check/correct").param("partyCode", PUB).param("song", "baśka")
                        .param("corrected", "Wilki - Baśka")),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/check/remove").param("partyCode", PUB).param("song", "baśka")),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/delete").param("partyCode", PUB)),
                Arguments.of(StaffPermission.WISHES, get("/dj/wishes/1/csv").param("party", PUB)),
                Arguments.of(StaffPermission.WISHES, get("/dj/qr-print").param("party", PUB).param("wish", "1")),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/star").param("partyCode", PUB).param("song", "Wilki - Baśka")
                        .param("on", "true")),
                // "Plan imprezy" (V77): the event's plan, its save, its template, the hosts' link, the print
                Arguments.of(StaffPermission.WISHES, get("/dj/wishes/1/plan").param("party", PUB)),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/plan").param("partyCode", PUB).param("label", "Tort")),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/plan/template").param("partyCode", PUB).param("template", "wedding")),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/plan/clear").param("partyCode", PUB)),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/plan/host-link").param("partyCode", PUB)),
                Arguments.of(StaffPermission.WISHES, post("/dj/wishes/1/plan/host-link").param("partyCode", PUB).param("on", "false")),
                Arguments.of(StaffPermission.WISHES, get("/dj/wishes/1/plan/print").param("party", PUB)),
                // "Pytanie do gości" (V74): the questions, their results, asking, ending, deleting
                Arguments.of(StaffPermission.POLLS, get("/dj/polls").param("party", PUB)),
                Arguments.of(StaffPermission.POLLS, get("/dj/polls/1/results").param("party", PUB)),
                Arguments.of(StaffPermission.POLLS, post("/dj/polls/create").param("partyCode", PUB).param("question", "Disco polo?")
                        .param("ask", "true")),
                Arguments.of(StaffPermission.POLLS, post("/dj/polls/1/ask").param("partyCode", PUB)),
                Arguments.of(StaffPermission.POLLS, post("/dj/polls/1/edit").param("partyCode", PUB).param("question", "Disco polo?")),
                Arguments.of(StaffPermission.POLLS, post("/dj/polls/1/end").param("partyCode", PUB)),
                Arguments.of(StaffPermission.POLLS, post("/dj/polls/1/results").param("partyCode", PUB).param("hidden", "false")),
                Arguments.of(StaffPermission.POLLS, post("/dj/polls/1/tv").param("partyCode", PUB).param("onTv", "false")),
                Arguments.of(StaffPermission.POLLS, post("/dj/polls/1/delete").param("partyCode", PUB)),
                // "Bingo muzyczne" (V88): the guests' games, the same permission
                Arguments.of(StaffPermission.POLLS, get("/dj/bingo").param("party", PUB)),
                Arguments.of(StaffPermission.POLLS, get("/dj/bingo/1/live").param("party", PUB)),
                Arguments.of(StaffPermission.POLLS, post("/dj/bingo/start").param("partyCode", PUB).param("artists", PollControllers.twelveArtists())),
                Arguments.of(StaffPermission.POLLS, post("/dj/bingo/1/end").param("partyCode", PUB)),
                Arguments.of(StaffPermission.POLLS, post("/dj/bingo/1/mark").param("partyCode", PUB).param("cell", "0").param("on", "true")),
                Arguments.of(StaffPermission.POLLS, post("/dj/bingo/1/give").param("partyCode", PUB).param("code", "7K2")),
                Arguments.of(StaffPermission.POLLS, post("/dj/bingo/1/delete").param("partyCode", PUB)));
    }

    @ParameterizedTest(name = "{1}: {0}")
    @MethodSource("delegated")
    void anEndpoint_isRefusedWithoutItsPermission_andLetThroughWithIt(StaffPermission needed, MockHttpServletRequestBuilder request) throws Exception {
        EnumSet<StaffPermission> allBut = EnumSet.allOf(StaffPermission.class);
        allBut.remove(needed);
        kasiaMay(allBut);
        assertThatThrownBy(() -> perform(request)).hasRootCauseInstanceOf(AccessDeniedException.class);

        kasiaMay(EnumSet.of(needed));
        assertThat(perform(request)).as("let through, and answered").isLessThan(400);
    }

    /** "Dodaj życzenia do kolejki" (V92): who sees the wishes and works the queue — both, for the list and for the click. */
    @org.junit.jupiter.api.Test
    void theWishesIntoTheQueue_needBothPermissions() throws Exception {
        for (MockHttpServletRequestBuilder request : List.of(get("/dj/wishes/1/queue").param("partyCode", PUB),
                post("/dj/wishes/1/queue").param("partyCode", PUB).param("song", "Wilki - Baśka"))) {
            for (StaffPermission one : List.of(StaffPermission.WISHES, StaffPermission.QUEUE)) {
                kasiaMay(EnumSet.of(one));
                assertThatThrownBy(() -> perform(request)).hasRootCauseInstanceOf(AccessDeniedException.class);
            }
            kasiaMay(EnumSet.of(StaffPermission.WISHES, StaffPermission.QUEUE));
            assertThat(perform(request)).as("let through, and answered").isLessThan(400);
        }
    }

    /** "Dodaj piosenkę" (V44): the song goes to the party the page names, the person's; nothing typed is a 400, nothing added. */
    @org.junit.jupiter.api.Test
    void addingASong_addsItToTheNamedParty_andNothingTypedIsRefused() throws Exception {
        kasiaMay(EnumSet.of(StaffPermission.QUEUE));

        assertThat(perform(post("/dj/dashboard/add-song").param("song", "Wilki – Baśka").param("partyCode", PUB))).isEqualTo(302);
        org.mockito.Mockito.verify(songCommands).addByTheDj(PUB, "Wilki – Baśka");
        assertThat(perform(post("/dj/dashboard/add-song").param("song", "   ").param("partyCode", PUB))).isEqualTo(400);
        assertThat(perform(post("/dj/dashboard/add-song").param("partyCode", PUB))).isEqualTo(400);
        org.mockito.Mockito.verifyNoMoreInteractions(songCommands);
    }

    /**
     * What is anyone's of the staff, with no permission at all — the QR code to print (the code is on the tables anyway), the queue's
     * poll (the warnings, the access), "Opinia", "Opuść obsługę", the switch of panels — and never another party's.
     */
    static Stream<Arguments> anyoneOfTheStaff() {
        return Stream.of(
                Arguments.of(get("/dj/qr-print").param("party", PUB)),
                Arguments.of(get("/dj/dashboard/updates").param("partyCode", PUB)),
                Arguments.of(post("/dj/feedback").param("partyCode", PUB).param("message", "Super")),
                Arguments.of(post("/dj/staff/leave").param("partyCode", PUB)),
                Arguments.of(post("/dj/panel").param("party", PUB)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("anyoneOfTheStaff")
    void anEndpointOfTheWholeStaff_needsNoPermission_butRefusesAnotherParty(MockHttpServletRequestBuilder request) throws Exception {
        kasiaMay(EnumSet.noneOf(StaffPermission.class));
        assertThat(perform(request)).as("let through, and answered").isLessThan(400);

        when(staff.accessOf(pub, "kasia")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> perform(request)).hasRootCauseInstanceOf(AccessDeniedException.class);
    }

    static Stream<Arguments> neverHandedOver() {
        return Stream.of(
                Arguments.of(post("/dj/dashboard/dj-links").param("partyCode", PUB).param("instagram", "@x")),
                Arguments.of(post("/dj/dashboard/tip-link").param("partyCode", PUB).param("tip", "")),
                Arguments.of(post("/dj/dashboard/booking-contact").param("partyCode", PUB).param("bookingEmail", "")),
                Arguments.of(post("/dj/dashboard/clear-history").param("partyCode", PUB)),
                // "Zacznij nową imprezę": may empty the queue, under the organiser's own code
                Arguments.of(get("/dj/new-party").param("party", PUB)),
                Arguments.of(post("/dj/new-party").param("partyCode", PUB).param("vibe", "ANY").param("queue", "TO_HISTORY")),
                Arguments.of(post("/dj/dashboard/welcome-dismiss").param("partyCode", PUB)),
                Arguments.of(post("/dj/dashboard/party-code").param("partyCode", PUB)),
                // "Poranne podsumowanie" (V64): the organiser's own e-mail
                Arguments.of(post("/dj/dashboard/morning-summary").param("partyCode", PUB).param("on", "false")),
                // "Nowości" (V80): the organiser's card and their own consent to the news e-mails
                Arguments.of(post("/dj/dashboard/news-dismiss").param("partyCode", PUB)),
                Arguments.of(post("/dj/dashboard/news-emails").param("partyCode", PUB).param("on", "true")),
                // the staff and its invitations (V32, V33, V34)
                Arguments.of(get("/dj/staff").param("party", PUB)),
                Arguments.of(post("/dj/staff/permissions").param("partyCode", PUB).param("id", "7").param("role", "VIEWER")),
                Arguments.of(post("/dj/staff/remove").param("partyCode", PUB).param("id", "7")),
                Arguments.of(post("/dj/staff/link").param("partyCode", PUB).param("link", "new").param("role", "CO_ORGANISER")),
                Arguments.of(post("/dj/staff/invite").param("partyCode", PUB).param("email", "ola@gmail.com").param("role", "CO_ORGANISER")),
                Arguments.of(post("/dj/staff/invitation/cancel").param("partyCode", PUB).param("id", "3")),
                // the DJ's library (V41): the organiser's own collection
                Arguments.of(post("/dj/library").param("partyCode", PUB).contentType(org.springframework.http.MediaType.APPLICATION_OCTET_STREAM)
                        .content("#EXTM3U\nA - B.mp3\n")),
                Arguments.of(post("/dj/library/delete").param("partyCode", PUB)),
                Arguments.of(post("/dj/library/hints").param("partyCode", PUB).param("on", "false")),
                // the DJ's logo (V45)
                Arguments.of(post("/dj/logo").param("partyCode", PUB).contentType(org.springframework.http.MediaType.APPLICATION_OCTET_STREAM)
                        .content(com.scan2play.service.TestImages.png(40, 20))),
                Arguments.of(post("/dj/logo/delete").param("partyCode", PUB)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("neverHandedOver")
    void whatIsNeverHandedOver_isRefusedEvenWithEveryPermission(MockHttpServletRequestBuilder request) {
        kasiaMay(StaffPermission.all());
        assertThatThrownBy(() -> perform(request)).hasRootCauseInstanceOf(AccessDeniedException.class);
    }

    /**
     * The page "Ustawienia imprezy" (2026-10-10) opens for anyone on the staff — "To urządzenie" is everyone's; each card is shown by
     * its permission — and never for another party.
     */
    @org.junit.jupiter.api.Test
    void theSettingsPage_opensForTheStaff_withoutAPermission_andNeverForAnotherParty() {
        kasiaMay(EnumSet.noneOf(StaffPermission.class));
        assertThatCode(() -> assertThat(perform(get("/dj/settings").param("party", PUB))).isLessThan(400)).doesNotThrowAnyException();

        when(staff.accessOf(pub, "kasia")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> perform(get("/dj/settings").param("party", PUB))).hasRootCauseInstanceOf(AccessDeniedException.class);
    }

    /** Another party than one the person works at: refused whatever the code says, nothing falls back to another party. */
    @ParameterizedTest(name = "{1}: {0}")
    @MethodSource("delegated")
    void anotherParty_isRefused(StaffPermission ignored, MockHttpServletRequestBuilder request) {
        kasiaMay(StaffPermission.all());
        when(staff.accessOf(pub, "kasia")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> perform(request)).hasRootCauseInstanceOf(AccessDeniedException.class);
    }

    /** A party with one evening of requests: the summary and its CSV answer 200, not the 404 of a party without any. */
    private static EveningSummaryService oneEvening() {
        EveningSummaryService summaries = mock(EveningSummaryService.class);
        when(summaries.evenings(PUB)).thenReturn(List.of(new EveningSummaryService.Evening(java.time.LocalDate.of(2026, 10, 10), 3)));
        when(summaries.hasRequests(PUB, java.time.LocalDate.of(2026, 10, 10))).thenReturn(true);   // a title or a link: an evening there is
        return summaries;
    }

    /** The CSV's header and its words: any text will do here. */
    private static StaticMessageSource codesAsTexts() {
        StaticMessageSource messages = new StaticMessageSource();
        messages.setUseCodeAsDefaultMessage(true);
        return messages;
    }
}
