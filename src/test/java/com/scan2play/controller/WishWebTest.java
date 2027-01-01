package com.scan2play.controller;

import com.scan2play.config.SecurityConfig;
import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.repository.PartySettingsRepository;
import com.scan2play.service.EventPlanService;
import com.scan2play.service.GuestRequestLimiter;
import com.scan2play.service.GuestWishService;
import com.scan2play.service.WishCheck;
import com.scan2play.service.WishService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The guests' page of "Życzenia przed imprezą" (V68) through the real security and the real limits: a wish goes to the service and back
 * to the page, a guest writes five at most, a closed event shows no form, a token that is no event's is a 404, an expired form comes
 * back to the page. A first visit through Spring Session's filter: {@link WishPageSessionWebTest}. Writes the pages of the browser
 * tests ({@code target/browser-harness/wish*.html}).
 */
@WebMvcTest(WishController.class)
@Import({SecurityConfig.class, com.scan2play.service.PlansOffConfig.class, GuestRequestLimiter.class, GuestWishService.class})
class WishWebTest {

    private static final String TOKEN = "Wish_123-xyzWish_123-xy";
    private static final String PAGE = "/w/" + TOKEN;
    /** An event of each test's own: the address limit is the application's, kept from one test to the next. */
    private static final java.util.concurrent.atomic.AtomicLong EVENTS = new java.util.concurrent.atomic.AtomicLong();

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WishService wishService;
    @MockitoBean
    private WishCheck wishCheck;
    @MockitoBean
    private EventPlanService eventPlanService;
    @MockitoBean
    private PartySettingsRepository partySettingsRepository;
    @MockitoBean
    private com.scan2play.service.SiteCounter siteCounter;

    private WishService.Event event;

    @BeforeEach
    void setUp() {
        event = event(false);
        when(partySettingsRepository.findByPartyCode("WSH01")).thenReturn(Optional.of(
                PartySettingsEntity.builder().partyCode("WSH01").ownerId("owner").active(false).djName("DJ Koko").build()));
        when(wishService.byToken(anyString())).thenReturn(Optional.empty());
        when(wishService.byToken(TOKEN)).thenAnswer(call -> Optional.of(event));
        com.scan2play.service.RememberedChoices.of(wishService);
    }

    static WishService.Event event(boolean closed) {
        return new WishService.Event(EVENTS.incrementAndGet(), "WSH01", TOKEN, "Wesele Ani i Kuby", java.time.LocalDate.of(2090, 6, 14),
                closed, 12, Instant.now(), com.scan2play.model.GuestTheme.CLASSIC, WishService.PER_GUEST, false);
    }

    /** A guest's wish sent and answered: off the request's thread, as the AI may be asked meanwhile. */
    private ResultActions send(MockHttpSession session, String csrf, String song) throws Exception {
        return mockMvc.perform(asyncDispatch(mockMvc.perform(post(PAGE).session(session).param("_csrf", csrf).param("song", song))
                .andExpect(request().asyncStarted()).andReturn()));
    }

    static String csrf(String html) {
        Matcher token = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(html);
        assertThat(token.find()).as("the form's CSRF field").isTrue();
        return token.group(1);
    }

    static String html(MvcResult result) throws IOException {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    /** A page of the browser tests: the stand-in serves the files at /js/, /css/ — not under the deploy's version. */
    static void write(String name, String html) throws IOException {
        Path out = Path.of("target", "browser-harness", name);
        Files.createDirectories(out.getParent());
        Files.writeString(out, html.replaceAll("\"/[^/\"]+/(js|css)/", "\"/$1/"), StandardCharsets.UTF_8);
    }

    @Test
    void thePage_hasTheEventAndTheForm_inTheGuestsLanguage() throws Exception {
        MvcResult result = mockMvc.perform(get(PAGE).header("Accept-Language", "pl-PL")).andExpect(status().isOk())
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow")).andReturn();
        assertThat(result.getResolvedException()).isNull();
        String html = html(result);
        assertThat(html).contains("<title>Twoja piosenka na imprezę - Scan2Play</title>", ">Wesele Ani i Kuby<", ">14 czerwca 2090<",
                "🎧 Gra:", "DJ Koko", "action=\"" + PAGE + "\"", "name=\"song\"", "data-autocomplete=\"songs\"",
                ">Jaką piosenkę chcesz usłyszeć na imprezie?<", "Do wpisania zostało:\u00a05.", ">Wyślij piosenkę<",
                "Nie zapisujemy Twojego imienia ani adresu", "<meta name=\"referrer\" content=\"no-referrer\">", "<footer", "</html>");
        csrf(html);
        assertThat(html).as("this event's guests have no list").doesNotContain("guestQueueBox", "s2p-vote-btn");
        write("wish.html", html);

        String english = html(mockMvc.perform(get(PAGE).header("Accept-Language", "en")).andExpect(status().isOk()).andReturn());
        assertThat(english).contains(">14 June 2090<", ">Which song do you want to hear at the party?<", ">Send my song<");
    }

    @Test
    void aWish_goesToTheService_andThePageSaysSo_fiveAtMost() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String token = csrf(html(mockMvc.perform(get(PAGE).session(session)).andReturn()));
        List<String> songs = List.of("Wilki – Baśka", "Kult - Arahja", "Dżem - Whisky", "Akcent - Gwiazda", "coś od Zenka");
        assertThat(songs).hasSize(WishService.PER_GUEST);
        for (String song : songs) {
            send(session, token, song)
                    .andExpect(redirectedUrl(PAGE)).andExpect(flash().attribute(ViewAttributes.WISH_ADDED, WishService.tidySong(song)));
        }
        send(session, token, "ABBA - Dancing Queen")
                .andExpect(redirectedUrl(PAGE)).andExpect(flash().attributeExists(ViewAttributes.WISH_NOTE));
        for (String song : songs) {
            verify(wishService).add(eq(TOKEN), eq(WishService.tidySong(song)), eq(com.scan2play.model.WishVisibility.DJ_ONLY), anyString());
        }
        verify(wishService, never()).add(eq(TOKEN), eq("ABBA - Dancing Queen"), any(), any());

        // the sixth's note, and no field any more
        String all = html(mockMvc.perform(get(PAGE).session(session)).andExpect(status().isOk()).andReturn());
        assertThat(all).contains("Wpisane piosenki: 5 — tyle wystarczy.", "id=\"wishAllWritten\"").doesNotContain("id=\"wishForm\"");
        // as the page after the fifth said it
        String last = html(mockMvc.perform(get(PAGE).session(session).flashAttr(ViewAttributes.WISH_ADDED, "Wilki - Baśka"))
                .andExpect(status().isOk()).andReturn());
        assertThat(last).contains("✓ Zapisane: Wilki - Baśka", "To była Twoja ostatnia piosenka.")
                .doesNotContain("id=\"wishForm\"", "id=\"wishAllWritten\"");
        write("wish-last.html", last);
    }

    /** The event as its DJ set it: how many songs one guest may write (V93). */
    private void letWrite(int perGuest) {
        event = new WishService.Event(event.id(), "WSH01", TOKEN, event.name(), event.date(), false, 12, event.createdAt(), event.theme(),
                perGuest, false);
    }

    /**
     * "Piosenek na gościa" (V93): the page counts down from the event's number and refuses past it; changed meanwhile, it holds at the
     * guest's next look — lowered below what they wrote, the note says what they wrote, raised, the field is back.
     */
    @Test
    void aGuest_writesAsManySongsAsTheEventLets_alsoWhenTheDjChangesIt() throws Exception {
        letWrite(2);
        MockHttpSession session = new MockHttpSession();
        String first = html(mockMvc.perform(get(PAGE).session(session).header("Accept-Language", "pl-PL")).andReturn());
        assertThat(first).contains("Do wpisania zostało:\u00a02.");
        String token = csrf(first);
        for (String song : List.of("Wilki - Baśka", "Kult - Arahja")) {
            send(session, token, song)
                    .andExpect(flash().attributeExists(ViewAttributes.WISH_ADDED));
        }
        send(session, token, "ABBA - Dancing Queen")
                .andExpect(flash().attribute(ViewAttributes.WISH_NOTE, org.hamcrest.Matchers.startsWith("Wpisane piosenki: 2 ")));

        letWrite(1);
        assertThat(html(mockMvc.perform(get(PAGE).session(session)).andReturn())).contains("id=\"wishAllWritten\"").doesNotContain("id=\"wishForm\"");
        send(session, token, "ABBA - Dancing Queen")
                .andExpect(flash().attribute(ViewAttributes.WISH_NOTE, org.hamcrest.Matchers.startsWith("Wpisane piosenki: 2 ")));
        verify(wishService, never()).add(eq(TOKEN), eq("ABBA - Dancing Queen"), any(), any());

        letWrite(10);
        assertThat(html(mockMvc.perform(get(PAGE).session(session)).andReturn())).contains("id=\"wishForm\"", "Do wpisania zostało:\u00a08.");
        send(session, token, "ABBA - Dancing Queen")
                .andExpect(flash().attributeExists(ViewAttributes.WISH_ADDED));
    }

    /**
     * One guest is one vote for a song: the DJ reads the number as so many guests, and ticks from two on. The same song again, typed
     * another way or with the duet's other artist too, is said, not counted, and takes none of the guest's songs.
     */
    @Test
    void theSameSongAgain_isSaid_andCountsOnce() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String token = csrf(html(mockMvc.perform(get(PAGE).session(session)).andReturn()));
        send(session, token, "Kygo - It Ain't Me")
                .andExpect(flash().attributeExists(ViewAttributes.WISH_ADDED));
        for (String again : List.of("Kygo - It Ain't Me", "kygo – it ain’t me", "Kygo & Selena Gomez - It Ain't Me (Radio Edit)")) {
            send(session, token, again).andExpect(redirectedUrl(PAGE))
                    .andExpect(flash().attribute(ViewAttributes.WISH_NOTE, "„Kygo - It Ain't Me” to już jedna z Twoich piosenek. "
                            + "Inne wersje (live, remiks) liczymy razem. Wpisz inną."))
                    .andExpect(flash().attributeCount(1));
        }
        verify(wishService, times(1)).add(eq(TOKEN), anyString(), any(), any());
        assertThat(html(mockMvc.perform(get(PAGE).session(session)).andReturn())).contains("Do wpisania zostało:\u00a04.");

        // another song of that artist, and the same song from another guest, count
        send(session, token, "Kygo - Firestone")
                .andExpect(flash().attributeExists(ViewAttributes.WISH_ADDED));
        MockHttpSession other = new MockHttpSession();
        String othersToken = csrf(html(mockMvc.perform(get(PAGE).session(other)).andReturn()));
        send(other, othersToken, "Kygo - It Ain't Me")
                .andExpect(flash().attributeExists(ViewAttributes.WISH_ADDED));
    }

    /** The songs written are kept for each event apart: a guest of two parties may ask for the same song at both. */
    @Test
    void theSameSong_forAnotherEvent_isAWishOfItsOwn() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String token = csrf(html(mockMvc.perform(get(PAGE).session(session)).andReturn()));
        for (int party = 1; party <= 2; party++) {
            send(session, token, "Wilki - Baśka")
                    .andExpect(flash().attributeExists(ViewAttributes.WISH_ADDED));
            event = event(false);   // the link of the next party's event, in the same browser
        }
        verify(wishService, times(2)).add(eq(TOKEN), eq("Wilki - Baśka"), any(), any());
    }

    /**
     * One artist of a duet, then the other: one song to the DJ once another guest wrote both, so the second is refused — by the guest's
     * own wish, never naming the other guest's.
     */
    @Test
    void aDuet_byOneArtistAndThenTheOther_countsOnce() throws Exception {
        when(wishService.namedWishes(event.id())).thenReturn(List.of(new WishService.Wish("Kygo & Selena Gomez - It Ain't Me", 1, 0, true),
                new WishService.Wish("Kygo - It Ain't Me", 1, 0, true)));
        MockHttpSession session = new MockHttpSession();
        String token = csrf(html(mockMvc.perform(get(PAGE).session(session)).andReturn()));
        send(session, token, "Kygo - It Ain't Me")
                .andExpect(flash().attributeExists(ViewAttributes.WISH_ADDED));
        verify(wishService, never()).namedWishes(org.mockito.ArgumentMatchers.anyLong());   // read only for a title written before
        send(session, token, "Selena Gomez - It Ain't Me")
                .andExpect(flash().attribute(ViewAttributes.WISH_NOTE, org.hamcrest.Matchers.startsWith("„Kygo - It Ain't Me” to już jedna")))
                .andExpect(flash().attributeCount(1));
        send(session, token, "Metallica - It Ain't Me")
                .andExpect(flash().attribute(ViewAttributes.WISH_ADDED, "Metallica - It Ain't Me"));
    }

    /** A wish the event did not take (it was full) is not the guest's: once there is room, the same song may be sent again. */
    @Test
    void aSongNotTaken_mayBeSentAgain() throws Exception {
        when(wishService.add(eq(TOKEN), anyString(), any(), any())).thenReturn(WishService.Added.FULL, WishService.Added.ADDED);
        MockHttpSession session = new MockHttpSession();
        String token = csrf(html(mockMvc.perform(get(PAGE).session(session)).andReturn()));
        send(session, token, "Wilki - Baśka")
                .andExpect(flash().attributeExists(ViewAttributes.WISH_NOTE));
        send(session, token, "Wilki - Baśka")
                .andExpect(flash().attributeExists(ViewAttributes.WISH_ADDED));
    }

    /**
     * The wishes are collected for weeks, a session ends after half an hour: the guest back the next day, with the cookie of their first
     * wish, is still the guest who wrote it. The database gets a hash of the cookie's number, and another event another one.
     */
    @Test
    void aGuestBackWithoutTheirSession_isStillTheSameGuest() throws Exception {
        letVote(12);
        MockHttpSession session = new MockHttpSession();
        MvcResult first = mockMvc.perform(get(PAGE).session(session)).andReturn();
        assertThat(first.getResponse().getCookies()).as("a look at the page leaves nothing").isEmpty();
        MvcResult voted = mockMvc.perform(post(PAGE + "/vote").session(session).param("_csrf", csrf(html(first))).param("id", "2")
                .header("X-Requested-With", "fetch")).andExpect(status().isOk()).andReturn();
        jakarta.servlet.http.Cookie cookie = voted.getResponse().getCookie(WishGuest.COOKIE_PREFIX + event.id());
        assertThat(cookie.getValue()).matches("[0-9a-f]{32}").doesNotContain(session.getId());
        assertThat(voted.getResponse().getHeader("Set-Cookie")).contains("Path=/w;", "HttpOnly", "SameSite=Lax")
                .as("said by the settings, not by this request, which is http").contains("Secure");
        java.time.Duration left = java.time.Duration.between(Instant.now(),
                event.date().plusDays(1).atStartOfDay(com.scan2play.util.Times.DISPLAY_ZONE));
        assertThat((long) cookie.getMaxAge()).as("until the end of the event's day").isBetween(left.toSeconds() - 60, left.toSeconds() + 1);
        org.mockito.ArgumentCaptor<String> guest = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(wishService).vote(eq(event.id()), eq(2L), eq(true), guest.capture());
        assertThat(guest.getValue()).matches("[0-9a-f]{32}").isNotEqualTo(cookie.getValue());

        MockHttpSession nextDay = new MockHttpSession();
        String page = html(mockMvc.perform(get(PAGE).session(nextDay).cookie(cookie)).andReturn());
        assertThat(songRow(page, 2)).contains("aria-pressed=\"true\"");
        aiSays("Kult - Celina", "Kult - Celina", com.scan2play.model.WishVisibility.SHOWN);
        mockMvc.perform(asyncDispatch(mockMvc.perform(post(PAGE).session(nextDay).cookie(cookie).param("_csrf", csrf(page)).param("song", "Kult - Celina"))
                .andExpect(request().asyncStarted()).andReturn())).andExpect(flash().attributeExists(ViewAttributes.WISH_ADDED));
        verify(wishService).add(eq(TOKEN), eq("Kult - Celina"), any(), eq(guest.getValue()));
        assertThat(html(mockMvc.perform(get(PAGE).cookie(cookie).header("Accept-Language", "pl-PL")).andReturn())).contains("Do wpisania zostało:\u00a04.");
        assertThat(html(mockMvc.perform(get(PAGE + "/songs").cookie(cookie)).andReturn())).as("without a session").contains("aria-pressed=\"true\"");

        assertThat(html(mockMvc.perform(get(PAGE)).andReturn())).as("another guest").doesNotContain("aria-pressed=\"true\"").contains("Do wpisania zostało:\u00a05.");
        cookie.setValue("'; DROP TABLE guest_wish; --");
        assertThat(html(mockMvc.perform(get(PAGE).cookie(cookie)).andExpect(status().isOk()).andReturn())).as("no number of ours")
                .contains("Do wpisania zostało:\u00a05.");
    }

    /** A cookie that is no number of ours is not a guest's name: the guest gets a number as any new one. */
    @Test
    void aCookieThatIsNoNumberOfOurs_isReplaced() throws Exception {
        letVote(12);
        for (String forged : List.of("1", "'; DROP TABLE guest_wish; --", "0123456789ABCDEF0123456789ABCDEF", "g".repeat(32), "0".repeat(33))) {
            MockHttpSession session = new MockHttpSession();
            String token = csrf(html(mockMvc.perform(get(PAGE).session(session)).andReturn()));
            MvcResult voted = mockMvc.perform(post(PAGE + "/vote").session(session).param("_csrf", token).param("id", "2")
                    .cookie(new jakarta.servlet.http.Cookie(WishGuest.COOKIE_PREFIX + event.id(), forged))
                    .header("X-Requested-With", "fetch")).andExpect(status().isOk()).andReturn();
            assertThat(voted.getResponse().getCookie(WishGuest.COOKIE_PREFIX + event.id()).getValue()).as(forged)
                    .matches("[0-9a-f]{32}").isNotEqualTo(forged);
        }
    }

    /**
     * A room full of guests writing at once while the AI is slow: their wishes wait on threads of their own — not the app's, which the
     * requests at a party going on now need —, and the next one is answered all the same.
     */
    @Test
    void wishesAtOnce_waitOnThreadsOfTheirOwn_andOneMoreIsStillAnswered() throws Exception {
        letVote(1);
        java.util.concurrent.CountDownLatch asked = new java.util.concurrent.CountDownLatch(WishCheck.AT_ONCE);
        java.util.concurrent.CountDownLatch answered = new java.util.concurrent.CountDownLatch(1);
        List<String> threads = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        when(wishCheck.check(eq(event), anyString(), any())).thenAnswer(call -> {
            threads.add(Thread.currentThread().getName());
            asked.countDown();
            if (threads.size() <= WishCheck.AT_ONCE) {
                answered.await(10, java.util.concurrent.TimeUnit.SECONDS);
            }
            return Optional.of(new WishCheck.Checked(call.getArgument(1), com.scan2play.model.WishVisibility.WAITING));
        });
        List<MvcResult> waiting = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < WishCheck.AT_ONCE; i++) {
                waiting.add(sent(i));
            }
            assertThat(asked.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(threads).hasSize(WishCheck.AT_ONCE).allMatch(name -> name.startsWith("wish-"));
            mockMvc.perform(asyncDispatch(sent(WishCheck.AT_ONCE))).andExpect(redirectedUrl(PAGE))
                    .andExpect(flash().attribute(ViewAttributes.WISH_ADDED_LATER, "wish.added.later"));
        } finally {
            answered.countDown();
        }
        for (MvcResult one : waiting) {
            mockMvc.perform(asyncDispatch(one)).andExpect(redirectedUrl(PAGE)).andExpect(flash().attributeExists(ViewAttributes.WISH_ADDED));
        }
    }

    /** A new guest's wish, from an address of their own, on its way. */
    private MvcResult sent(int guest) throws Exception {
        MockHttpSession session = new MockHttpSession();
        String token = csrf(html(mockMvc.perform(get(PAGE).session(session)).andReturn()));
        return mockMvc.perform(post(PAGE).session(session).param("_csrf", token).param("song", "Kult - Piosenka " + guest).with(request -> {
            request.setRemoteAddr("198.51.100." + guest);
            return request;
        })).andExpect(request().asyncStarted()).andReturn();
    }

    /** The song's row in the guests' list. */
    private static String songRow(String html, long id) {
        String row = html.substring(html.indexOf("data-song-id=\"" + id + "\""));
        return row.substring(0, row.indexOf("</li>"));
    }

    @Test
    void aWishAdded_saysHowManyAreLeft() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String token = csrf(html(mockMvc.perform(get(PAGE).session(session)).andReturn()));
        send(session, token, "Wilki - Baśka").andExpect(redirectedUrl(PAGE));
        String html = html(mockMvc.perform(get(PAGE).session(session).flashAttr(ViewAttributes.WISH_ADDED, "Wilki - Baśka")).andReturn());
        // a hard space: on a phone 346 - 380 px wide the number stood alone on the last line
        assertThat(html).contains("✓ Zapisane: Wilki - Baśka", "Możesz dopisać jeszcze piosenek:\u00a04.", "id=\"wishForm\"", "Do wpisania zostało:\u00a04.");
        write("wish-added.html", html);
    }

    @Test
    void anEmptyWish_isNotSent_andAFullEvent_saysSo() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String token = csrf(html(mockMvc.perform(get(PAGE).session(session)).andReturn()));
        send(session, token, "  !! ")
                .andExpect(flash().attribute(ViewAttributes.WISH_NOTE, "Wpisz wykonawcę i tytuł piosenki."));
        verify(wishService, never()).add(anyString(), anyString(), any(), any());
        when(wishService.add(eq(TOKEN), anyString(), any(), any())).thenReturn(WishService.Added.FULL);
        send(session, token, "Wilki - Baśka")
                .andExpect(flash().attribute(ViewAttributes.WISH_NOTE, "Lista piosenek na tę imprezę jest już pełna. Dziękujemy!"))
                .andExpect(flash().attributeCount(1));
    }

    /** The event's own look, not the party's: "Motyw dla gości" changed during a party leaves an invitation to a wedding as it was. */
    @Test
    void thePage_hasTheEventsLook_notTheParties() throws Exception {
        when(partySettingsRepository.findByPartyCode("WSH01")).thenReturn(Optional.of(PartySettingsEntity.builder().partyCode("WSH01")
                .ownerId("owner").guestTheme(com.scan2play.model.GuestTheme.SCARY).build()));
        event = new WishService.Event(EVENTS.incrementAndGet(), "WSH01", TOKEN, "Wesele Ani i Kuby", java.time.LocalDate.of(2090, 6, 14),
                false, 0, Instant.now(), com.scan2play.model.GuestTheme.WEDDING, WishService.PER_GUEST, false);
        String html = html(mockMvc.perform(get(PAGE)).andExpect(status().isOk()).andReturn());
        assertThat(html).contains("data-guest-theme=\"WEDDING\"").doesNotContain("SCARY");
    }

    @Test
    void aClosedEvent_showsNoForm() throws Exception {
        event = event(true);
        String html = html(mockMvc.perform(get(PAGE)).andExpect(status().isOk()).andReturn());
        assertThat(html).contains("id=\"wishClosed\"", "Zbieranie piosenek zakończone.").doesNotContain("id=\"wishForm\"");
        write("wish-closed.html", html);
        letVote(3);
        event = new WishService.Event(event.id(), "WSH01", TOKEN, event.name(), event.date(), true, 40, event.createdAt(), event.theme(),
                WishService.PER_GUEST, true);
        assertThat(html(mockMvc.perform(get(PAGE).header("Accept-Language", "pl-PL")).andReturn())).as("nothing is checked or seen here any more")
                .contains("Usuwamy je 7 dni po imprezie.").doesNotContain("sprawdza najpierw AI", "guestQueueBox");
    }

    @Test
    void aTokenThatIsNoEvents_isA404() throws Exception {
        mockMvc.perform(get("/w/nothing-here")).andExpect(status().isNotFound());
        when(partySettingsRepository.findByPartyCode("WSH01")).thenReturn(Optional.empty());
        mockMvc.perform(get(PAGE)).andExpect(status().isNotFound());
    }

    /** An event whose guests vote (V94), with songs of theirs. */
    private void letVote(int songs) {
        event = new WishService.Event(event.id(), "WSH01", TOKEN, event.name(), event.date(), false, 40, event.createdAt(), event.theme(),
                WishService.PER_GUEST, true);
        List<WishService.Shown> list = new java.util.ArrayList<>();
        for (String song : List.of("Wilki - Baśka", "ABBA - Dancing Queen", "Dawid Podsiadło & Kortez - Małomiasteczkowy (a long name that wraps on a phone, to see it does)",
                "Kult - Arahja", "Dżem - Whisky", "Queen - Don't Stop Me Now", "Sanah - Szampan", "Lady Pank - Mniej niż zero", "Kayah - Prawy do lewego",
                "Boney M. - Rasputin", "Perfect - Autobiografia", "<b>Bold</b> - Song", "Maanam - Kocham Cię, kochanie moje")) {
            if (list.size() < songs) {
                list.add(new WishService.Shown(list.size() + 1, song, Math.max(1, 12 - list.size())));
            }
        }
        when(wishService.shown(event.id())).thenReturn(list);
        for (WishService.Shown song : list) {
            when(wishService.shown(event.id(), song.id())).thenReturn(Optional.of(song));
        }
        when(eventPlanService.blockedSongs(event.id())).thenReturn(com.scan2play.util.SongList.of("Lady Pank"));
    }

    private void aiSays(String typed, String named, com.scan2play.model.WishVisibility visibility) {
        when(wishCheck.check(eq(event), eq(typed), any()))
                .thenReturn(Optional.of(new WishCheck.Checked(named, visibility)));
    }

    /** The guests' songs under the field: ten, the rest folded, each with its votes; the guest's own and voted ones marked. */
    @Test
    void anEventWhoseGuestsVote_listsTheirSongs_withAVoteEach() throws Exception {
        letVote(13);
        MockHttpSession session = new MockHttpSession();
        String first = html(mockMvc.perform(get(PAGE).session(session).header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn());
        assertThat(first).contains("id=\"guestQueueBox\"", "data-url=\"" + PAGE + "/songs\"", ">Co wybrali goście<", ">Pokaż pozostałe piosenki (2)<",
                "data-url=\"" + PAGE + "/songs/more\"", "action=\"" + PAGE + "/vote\"", "/js/guest-party.js", "Piosenki i liczbę głosów widzą DJ i inni goście, a każdą nową piosenkę sprawdza najpierw AI.",
                "aria-label=\"👍 11 — ABBA - Dancing Queen\"")
                .doesNotContain("??", "Lady Pank", "Maanam", "DJ zobaczy wszystkie piosenki");
        assertThat(first.split("data-song-id=", -1)).as("ten songs").hasSize(11);
        assertThat(first.indexOf("Wilki - Baśka")).isLessThan(first.indexOf("ABBA - Dancing Queen"));

        String token = csrf(first);
        aiSays("Dżem - Whiskey", "Dżem - Whisky", com.scan2play.model.WishVisibility.SHOWN);
        send(session, token, "Dżem - Whiskey").andExpect(redirectedUrl(PAGE)).andExpect(flash().attribute(ViewAttributes.WISH_VOTED, "Dżem - Whisky"));
        verify(wishService).wroteListed(eq(event.id()), eq(5L), anyString());
        String voted = html(mockMvc.perform(get(PAGE).session(session).header("Accept-Language", "pl-PL")).andReturn());
        assertThat(voted).contains("„Dżem - Whisky” jest już na liście — dodaliśmy Twój głos.", "Do wpisania zostało:\u00a05.");
        assertThat(voted.split("aria-pressed=\"true\"", -1)).hasSize(2);
        assertThat(voted.substring(voted.indexOf("data-song-id=\"5\""), voted.indexOf("data-song-id=\"6\""))).contains("aria-pressed=\"true\"", "name=\"on\" value=\"false\"");

        // a song of the guest's own, listed under the name the AI gave it
        when(wishService.shown(event.id())).thenReturn(List.of());
        aiSays("baska", "Wilki - Baśka", com.scan2play.model.WishVisibility.SHOWN);
        send(session, token, "baska").andExpect(flash().attribute(ViewAttributes.WISH_ADDED, "Wilki - Baśka"))
                .andExpect(flash().attribute(ViewAttributes.WISH_ADDED_LATER, (Object) null));
        letVote(13);
        assertThat(html(mockMvc.perform(get(PAGE).session(session).header("Accept-Language", "pl-PL")).andReturn()))
                .contains("✓ Zapisane: Wilki - Baśka").doesNotContain("wishAddedLater");
        String page = html(mockMvc.perform(get(PAGE).session(session).header("Accept-Language", "pl-PL")).andReturn());
        assertThat(page.substring(page.indexOf("data-song-id=\"1\""), page.indexOf("data-song-id=\"2\"")))
                .contains(">Twoja<", "s2p-vote-mine", "Twoja piosenka — to już Twój głos").doesNotContain("s2p-vote-btn");
        write("wish-vote.html", page);
        write("wish-vote-songs.html", html(mockMvc.perform(get(PAGE + "/songs").session(session).header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn()));
        String more = html(mockMvc.perform(get(PAGE + "/songs/more").session(session).header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn());
        assertThat(more).contains("Maanam - Kocham Cię, kochanie moje", "&lt;b&gt;Bold").doesNotContain("Lady Pank", "Wilki", "<b>Bold");
        write("wish-vote-more.html", more);
        write("wish-vote-en.html", html(mockMvc.perform(get(PAGE).session(session).header("Accept-Language", "en")).andReturn()));

        event = new WishService.Event(event.id(), "WSH01", TOKEN, event.name(), event.date(), false, 40, event.createdAt(),
                com.scan2play.model.GuestTheme.WEDDING, WishService.PER_GUEST, true);
        write("wish-vote-wedding.html", html(mockMvc.perform(get(PAGE).session(session).header("Accept-Language", "pl-PL")).andReturn()));
    }

    @Test
    void aVoteInTheBackground_answersWithTheSongsRow_orSaysWhyNot() throws Exception {
        letVote(12);
        MockHttpSession session = new MockHttpSession();
        String token = csrf(html(mockMvc.perform(get(PAGE).session(session)).andReturn()));
        List<WishService.Shown> after = new java.util.ArrayList<>(wishService.shown(event.id()));
        after.set(1, new WishService.Shown(2, after.get(1).songName(), 12));
        when(wishService.shown(event.id())).thenReturn(after);
        String answer = html(mockMvc.perform(post(PAGE + "/vote").session(session).param("_csrf", token).param("id", "2").param("on", "true")
                .header("X-Requested-With", "fetch").header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn());
        assertThat(answer).contains("data-song-id=\"2\"", "👍 12", "aria-pressed=\"true\"").doesNotContain("voteNote", "data-song-id=\"1\"");
        write("wish-vote-answer.html", answer);

        when(wishService.shown(event.id(), 3)).thenReturn(Optional.empty());
        String gone = html(mockMvc.perform(post(PAGE + "/vote").session(session).param("_csrf", token).param("id", "3")
                .header("X-Requested-With", "fetch").header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn());
        assertThat(gone).contains("id=\"voteNote\"", "Tej piosenki nie ma już na liście.");

        // without the script: back to the page, the note there
        mockMvc.perform(post(PAGE + "/vote").session(session).param("_csrf", token).param("id", "3").header("Accept-Language", "pl-PL"))
                .andExpect(redirectedUrl(PAGE)).andExpect(flash().attribute(ViewAttributes.WISH_NOTE, "Tej piosenki nie ma już na liście."));
        mockMvc.perform(post(PAGE + "/vote").session(session).param("id", "2")).andExpect(redirectedUrl(PAGE));   // no token: not counted

        // the DJ switched the voting off, or the collecting has ended, with the page still open
        event = event(false);
        assertThat(html(mockMvc.perform(post(PAGE + "/vote").session(session).param("_csrf", token).param("id", "2")
                .header("X-Requested-With", "fetch").header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn()))
                .contains("Tej piosenki nie ma już na liście.").doesNotContain("data-song-id");
        event = event(true);
        String off = html(mockMvc.perform(post(PAGE + "/vote").session(session).param("_csrf", token).param("id", "2")
                .header("X-Requested-With", "fetch").header("Accept-Language", "pl-PL")).andExpect(status().isOk()).andReturn());
        assertThat(off).contains("Zbieranie piosenek zakończone.").doesNotContain("data-song-id");
        assertThat(html(mockMvc.perform(get(PAGE + "/songs").session(session)).andExpect(status().isOk()).andReturn())).isBlank();
        assertThat(html(mockMvc.perform(get(PAGE + "/songs/more").session(session)).andExpect(status().isOk()).andReturn())).isBlank();
        verify(wishService, never()).vote(eq(event.id()), org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyBoolean(), any());
        mockMvc.perform(get("/w/nothing-here/songs")).andExpect(status().isNotFound());
    }

    /** What the AI takes for no song comes back in the field; one it could not be asked about is kept, and the guest told it waits. */
    @Test
    void noSong_comesBackInTheField_andOneToBeCheckedLaterIsSaid() throws Exception {
        letVote(0);
        MockHttpSession session = new MockHttpSession();
        String empty = html(mockMvc.perform(get(PAGE).session(session).header("Accept-Language", "pl-PL")).andReturn());
        assertThat(empty).contains("Twoja piosenka będzie pierwsza!").doesNotContain("data-guest-queue-refresh", "Co wybrali goście", "voteHint");
        write("wish-vote-empty.html", empty);
        String token = csrf(empty);
        when(wishCheck.check(eq(event), eq("dj jest \"słaby\""), any())).thenReturn(Optional.empty());
        send(session, token, "dj jest \"słaby\"").andExpect(flash().attribute(ViewAttributes.WISH_TYPED, "dj jest \"słaby\""))
                .andExpect(flash().attributeExists(ViewAttributes.WISH_NOTE));
        String again = html(mockMvc.perform(get(PAGE).session(session).header("Accept-Language", "pl-PL")).andReturn());
        assertThat(again).contains("To nie wygląda na piosenkę.", "value=\"dj jest &quot;słaby&quot;\"");
        write("wish-vote-refused.html", again);

        aiSays("Kult - Arahja", "Kult - Arahja", com.scan2play.model.WishVisibility.WAITING);
        send(session, token, "Kult - Arahja").andExpect(flash().attribute(ViewAttributes.WISH_ADDED_LATER, "wish.added.later"));
        String waits = html(mockMvc.perform(get(PAGE).session(session).header("Accept-Language", "pl-PL")).andReturn());
        assertThat(waits).contains("✓ Zapisane: Kult - Arahja", "Innym gościom pokażemy ją, gdy ją sprawdzimy.");
        assertThat(waits).as("the list is empty, though not because nobody picked a song").contains(">Na razie nie ma tu piosenek do głosowania.<")
                .doesNotContain("Twoja piosenka będzie pierwsza!");
        write("wish-vote-waits.html", waits);

        aiSays("coś od zenka", "coś od zenka", com.scan2play.model.WishVisibility.DJ_ONLY);
        send(session, token, "coś od zenka").andExpect(flash().attribute(ViewAttributes.WISH_ADDED_LATER, "wish.added.dj"));
        assertThat(html(mockMvc.perform(get(PAGE).session(session).header("Accept-Language", "pl-PL")).andReturn())).as("no artist: nobody but the DJ checks it")
                .contains("✓ Zapisane: coś od zenka", "Na razie widzi ją tylko DJ. Gdy dopisze wykonawcę, zobaczą ją też inni goście.")
                .doesNotContain("gdy ją sprawdzimy");

        aiSays("Kult - Polska", "Kult - Polska", com.scan2play.model.WishVisibility.DJ_ONLY);
        send(session, token, "Kult - Polska");
        assertThat(html(mockMvc.perform(get(PAGE).session(session).header("Accept-Language", "pl-PL")).andReturn())).as("the artist is there already")
                .contains("✓ Zapisane: Kult - Polska", ">Na razie widzi ją tylko DJ.<").doesNotContain("dopisze wykonawcę");
    }

    /** A page left open longer than the session (its CSRF token gone): back to the page, saying to send it again — not a 403. */
    @Test
    void anExpiredForm_comesBackToThePage() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(post(PAGE).session(session).param("_csrf", "an-old-token").param("song", "Wilki - Baśka"))
                .andExpect(redirectedUrl(PAGE));
        assertThat(html(mockMvc.perform(get(PAGE).session(session)).andReturn()))
                .contains("id=\"wishNote\"", "Strona była otwarta za długo — wyślij piosenkę jeszcze raz.");
        verify(wishService, never()).add(anyString(), anyString(), any(), any());
        // a 👍 on another guest's song: the page again without the script, a 403 for guest-party.js, which sends it again with a new token
        mockMvc.perform(post(PAGE + "/vote").session(session).param("_csrf", "an-old-token").param("id", "2")).andExpect(redirectedUrl(PAGE));
        mockMvc.perform(post(PAGE + "/vote").session(session).param("_csrf", "an-old-token").param("id", "2")
                .header("X-Requested-With", "fetch")).andExpect(status().isForbidden());
    }
}
