package com.scan2play.template;

import com.scan2play.entity.SongRequestEntity;
import com.scan2play.model.VibeType;
import com.scan2play.service.GuestQueueService.GuestQueue;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Renders the real guest page ({@code index.html}) and result page with the real message bundles: a song is asked for (the DJ sets
 * the mood), the requests sent lately are listed, and a request the AI read as a mood comes back with its text.
 */
class GuestPageRenderTest {

    private static final Locale PL = Locale.forLanguageTag("pl");

    private static SpringTemplateEngine engine;

    @BeforeAll
    static void setUpEngine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");

        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        messages.setFallbackToSystemLocale(false);

        engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.setTemplateEngineMessageSource(messages);
    }

    /** A list of five or fewer (nothing folded), no 👍 given. */
    private static GuestQueue queue(List<SongRequestEntity> shown, Set<Long> mine, String mySong) {
        return new GuestQueue(shown, List.of(), mine, mySong, mine.size(), Set.of());
    }

    private static String render(Locale locale, Map<String, Object> flash) {
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(
                JakartaServletWebApplication.buildApplication(servletContext)
                        .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()),
                locale);
        Map<String, Object> model = new HashMap<>(Map.of(
                "globalVibe", VibeType.ANY, "guestQueue", queue(List.of(), Set.of(), null), "partyCode", "ABC12"));
        model.putAll(flash);
        context.setVariables(model);
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token"));
        return engine.process("index", context);
    }

    /** The opening tag of the element with this id. */
    private static String tag(String html, String id) {
        int at = html.indexOf("id=\"" + id + "\"");
        assertThat(at).as(id).isPositive();
        return html.substring(html.lastIndexOf('<', at), html.indexOf('>', at) + 1);
    }

    @Test
    void theFormAsksForASong_inBothLanguages() {
        for (Locale locale : List.of(PL, Locale.ENGLISH)) {
            String html = render(locale, Map.of());

            assertThat(html).as(locale.toString()).doesNotContain("??");
            assertThat(html).contains("id=\"songInput\"", "id=\"songInputHelp\"")
                    .doesNotContain("id=\"modeMood\"", "id=\"modeSong\"", "name=\"requestMode\"", "name=\"style\"", "id=\"styleInput\"");
            assertThat(html).as("no YouTube on the page").doesNotContain("Powered by YouTube", "YouTube API Services");
            assertThat(html).as("our logo is the page's heading").containsPattern(
                    "<h1 class=\"display-5 fw-bold mb-2\"><span class=\"s2p-logo\"><img src=\"/images/logo-small.svg\"[^>]*><span>Scan<span class=\"s2p-logo-two\">2</span>Play</span></span></h1>");
            // no inline script (CSP, review 5.1): the page's script is a file
            DashboardPageRenderTest.assertNothingInline(html);
            assertThat(html).contains("<script src=\"/js/guest-party.js\">");
            assertThat(tag(html, "submitBtn")).contains("data-text-submitting=\"");
        }
        writePreview("index.html", render(PL, Map.of()));
    }

    /**
     * The guest is asked for the artist and the title (the owner, 2026-10-16): the AI does not always find a song by a line of its lyrics
     * — it made up four different songs for one line —, so the page promises nothing of the kind.
     */
    @Test
    void theGuestIsAskedForTheArtistAndTheTitle_notALineOfTheLyrics() {
        assertThat(render(PL, Map.of())).contains(">Wpisz wykonawcę i tytuł.<").doesNotContain("tekstu");
        assertThat(render(Locale.ENGLISH, Map.of())).contains(">Type the artist and the title.<").doesNotContain("lyrics");
    }

    /** For a look in a browser (the page links /css/app.css): target/guest-page/NAME. */
    /** A page for the browser tests (target/browser-harness/), its assets' versioned paths plain, as WishWebTest.write does. */
    private static void writeHarness(String name, String html) {
        try {
            java.nio.file.Path out = java.nio.file.Path.of("target", "browser-harness", name);
            java.nio.file.Files.createDirectories(out.getParent());
            java.nio.file.Files.writeString(out, html.replaceAll("\"/[^/\"]+/(js|css)/", "\"/$1/"), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static void writePreview(String name, String html) {
        try {
            java.nio.file.Path out = java.nio.file.Path.of("target", "guest-page", name);
            java.nio.file.Files.createDirectories(out.getParent());
            java.nio.file.Files.writeString(out, html, java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** The page the browser tests open (src/test/browser, page 'guest'): it runs the real guest scripts under the real CSP. */
    private static void writeForTheBrowserTests(String name, String html) {
        try {
            java.nio.file.Path out = java.nio.file.Path.of("target", "browser-harness", name);
            java.nio.file.Files.createDirectories(out.getParent());
            java.nio.file.Files.writeString(out, html, java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static SongRequestEntity song(long id, String name) {
        return SongRequestEntity.builder().id(id).songName(name).build();
    }

    /** A song with its number at the party (V28): "#18" before it on the list. */
    private static SongRequestEntity numbered(long id, String name, int number) {
        return SongRequestEntity.builder().id(id).songName(name).requestNumber(number).build();
    }

    /**
     * The DJ's logo (V45, Pro): the page's head in place of ours, from our address, with its words for a screen reader; ours then a quiet
     * "Działa na Scan2Play" over the footer. Without one,
     * the page as before (written as {@code guest-logo.html}, {@code result-logo.html}, {@code party-ended-logo.html}).
     */
    @Test
    void theDjsLogo_standsAboveOurs_onTheGuestsPages() {
        Map<String, Object> dj = Map.of("djName", "DJ Koko", "djLogo", "/p/ABC12/logo.png?v=0123456789abcdef");
        String html = render(PL, dj);
        writeForTheBrowserTests("guest-logo.html", html);
        assertThat(tag(html, "djLogo")).contains("src=\"/p/ABC12/logo.png?v=0123456789abcdef\"", "class=\"s2p-logo-tile s2p-dj-logo\"", "alt=\"Logo DJ-a\"");
        String head = html.substring(html.indexOf("<h1"), html.indexOf("</h1>"));
        assertThat(head).contains("id=\"djLogo\"").doesNotContain("s2p-logo\"");
        assertThat(html).contains("id=\"poweredBy\"", ">Działa na<");
        assertThat(html.indexOf("id=\"poweredBy\"")).isGreaterThan(html.indexOf("id=\"djName\""));
        assertThat(render(Locale.ENGLISH, dj)).contains("alt=\"The DJ&#39;s logo\"");
        assertThat(render(PL, Map.of("djName", "DJ Koko"))).doesNotContain("djLogo", "poweredBy").contains("class=\"s2p-logo\"");

        String ended = renderEnded(PL, dj);
        writeForTheBrowserTests("party-ended-logo.html", ended);
        assertThat(ended).contains("id=\"djLogo\"", "src=\"/p/ABC12/logo.png?v=0123456789abcdef\"", "id=\"poweredBy\"").doesNotContain("👋");
        String accepted = renderResult(new com.scan2play.model.DjResponse("accepted", "Dobry wybór", "sanah - Szampan", "title"), dj);
        writeForTheBrowserTests("result-logo.html", accepted);
        assertThat(accepted.indexOf("id=\"djLogo\"")).isNotNegative().isLessThan(accepted.indexOf("class=\"s2p-logo\""));
    }

    /**
     * A closed party that opens by itself later (V55): its page says when — "Prośby od 20:00" today, "Prośby od soboty, 20:00" on
     * another day, in the guest's language, Polish time — in place of "DJ nie przyjmuje teraz próśb"; without a planned open, as before.
     * The words are the real service's, on Friday 2026-10-30 at noon. {@code party-ended-opens*.html} for the phone scenarios.
     */
    @Test
    void aPartyThatOpensLater_saysWhen() {
        com.scan2play.service.PartyScheduleService schedule = com.scan2play.service.PartySchedules.of(
                org.mockito.Mockito.mock(com.scan2play.service.PartySettingsCommandService.class),
                com.scan2play.service.PartySchedules.FRIDAY_NOON);
        com.scan2play.entity.PartySettingsEntity today = com.scan2play.entity.PartySettingsEntity.builder()
                .nextOpenAt(java.time.Instant.parse("2026-10-30T19:00:00Z")).build();
        com.scan2play.entity.PartySettingsEntity saturday = com.scan2play.entity.PartySettingsEntity.builder()
                .nextOpenAt(java.time.Instant.parse("2026-10-31T19:00:00Z")).build();

        String html = renderEnded(PL, Map.of("opensAt", schedule.guestOpens(today, PL)));
        assertThat(html).contains("id=\"partyEndedTitle\">Prośby od 20:00<", "id=\"partyOpensNote\"", "id=\"checkAgainBtn\"")
                .doesNotContain("DJ nie przyjmuje teraz próśb", "Impreza mogła się skończyć");
        writeForTheBrowserTests("party-ended-opens.html", html);

        String en = renderEnded(Locale.ENGLISH, Map.of("opensAt", schedule.guestOpens(saturday, Locale.ENGLISH), "djName", "DJ Koko",
                "instagramUrl", "https://www.instagram.com/dj.koko/"));
        assertThat(en).contains("id=\"partyEndedTitle\">Requests from Saturday, 20:00<", ">The DJ starts taking requests then.");
        writeForTheBrowserTests("party-ended-opens-en.html", en);
        assertThat(renderEnded(PL, Map.of("opensAt", schedule.guestOpens(saturday, PL)))).contains(">Prośby od soboty, 20:00<");

        assertThat(renderEnded(PL, Map.of())).contains(">DJ nie przyjmuje teraz próśb<").doesNotContain("partyOpensNote");
    }

    /**
     * The suggestions marked by the DJ's library (V58): the song field names the address that tells which the DJ has, and the mark's
     * words — only when the party has something to tell. Written for the browser tests as {@code guest-library.html}.
     */
    @Test
    void theSongField_asksTheLibrary_onlyWhenThePartyTellsIt() {
        String html = render(PL, Map.of("libraryHints", true));
        assertThat(tag(html, "songInput")).contains("data-autocomplete=\"songs\"", "data-library-url=\"/p/ABC12/library/has\"",
                "data-library-label=\"✓ DJ ma\"");
        assertThat(tag(render(Locale.ENGLISH, Map.of("libraryHints", true)), "songInput")).contains("data-library-label=\"✓ The DJ has it\"");
        assertThat(tag(render(PL, Map.of("libraryHints", false)), "songInput")).doesNotContain("data-library");
        assertThat(tag(render(PL, Map.of()), "songInput")).doesNotContain("data-library");
        writeForTheBrowserTests("guest-library.html", html);
    }

    /** No order to tell (the DJ plays from their own software): the guests' requests, unnumbered, and the guest's own "waits". */
    @Test
    void theGuestsRequests_areListed_andTheGuestsOwnWaitsForTheDj() {
        // with who plays and the DJ's three profiles: the browser tests load the page — the icons too — under the real CSP
        String html = render(PL, Map.of("guestQueue", queue(List.of(numbered(3, "Newest", 18), numbered(2, "Mine", 17), numbered(1, "Oldest", 16)),
                Set.of(2L), "Mine"), "djName", "DJ Koko", "instagramUrl", "https://www.instagram.com/dj.koko/",
                "facebookUrl", "https://www.facebook.com/djkoko", "tiktokUrl", "https://www.tiktok.com/@dj_koko"));
        writePreview("index-with-queue.html", html);
        writeForTheBrowserTests("guest.html", html);

        assertThat(html).doesNotContain("??");
        assertThat(html).contains("id=\"guestQueueBox\"", "data-url=\"/p/ABC12/queue\"");
        assertThat(html).contains(">Prośby gości<", "Twoja prośba „Mine” czeka u DJ-a")
                .doesNotContain("Następne w kolejce", "w kolejce", "Teraz gra", "list-group-numbered", "Ostatnio wysłane", "Najwięcej głosów");
        assertThat(html.indexOf("Newest")).as("the order given (the service's)").isLessThan(html.indexOf(">Mine<"));
        String mine = html.substring(html.indexOf(">Mine<"), html.indexOf("Oldest"));
        assertThat(mine).as("the guest's own song is marked").contains("Twoja");
        assertThat(html.substring(html.indexOf("Newest"), html.indexOf(">Mine<"))).doesNotContain("Twoja");
    }

    /**
     * What the 👍 is for, above the list — under it, after five songs and "Pokaż pozostałe", a phone showed it below the screen —, and
     * only while there is a song to vote for: the guest's own is their vote already.
     */
    @Test
    void theHintToVote_standsAboveTheList_onlyWithASongToVoteFor() {
        String html = render(PL, Map.of("guestQueue", queue(List.of(numbered(2, "Newest", 18), numbered(1, "Mine", 17)), Set.of(1L), "Mine")));
        assertThat(html).contains("id=\"voteHint\"", ">Daj 👍 piosenkom, które też chcesz usłyszeć — DJ widzi, czego goście chcą najbardziej.<");
        assertThat(html.split("id=\"voteHint\"", -1)).as("once").hasSize(2);
        assertThat(html.indexOf("id=\"voteHint\"")).isGreaterThan(html.indexOf(">Prośby gości<")).isLessThan(html.indexOf("id=\"guestRequests\""));
        assertThat(render(Locale.ENGLISH, Map.of("guestQueue", queue(List.of(numbered(2, "Newest", 18)), Set.of(), null))))
                .contains(">Tap 👍 on the songs you want to hear too — the DJ sees what guests want most.<");

        String onlyMine = render(PL, Map.of("guestQueue", queue(List.of(numbered(1, "Mine", 17)), Set.of(1L), "Mine")));
        assertThat(onlyMine).contains(">Prośby gości<").doesNotContain("voteHint");
    }

    /**
     * The guests' theme (V59): the themes' stylesheet after app.css and the theme on <body> — the party page, the result, the "party
     * ended" page; nothing more for the classic look (app.css alone, as before). Written as {@code guest-theme-<theme>.html} (the list
     * and the guest's own song, so the browser tests see the statuses in each theme), {@code result-theme.html} and
     * {@code party-ended-theme.html}.
     */
    @Test
    void theGuestsTheme_isOnEveryGuestsPage_andTheClassicOneLoadsNothingMore() {
        for (com.scan2play.model.GuestTheme theme : com.scan2play.model.GuestTheme.values()) {
            String html = render(PL, Map.of("guestTheme", theme, "djName", "DJ Łukasz Żółć", "guestQueue",
                    queue(List.of(numbered(3, "Wham! - Last Christmas", 20), numbered(2, "Dawid Podsiadło - Małomiasteczkowy", 21),
                            numbered(1, "Michael Jackson - Thriller", 22)), Set.of(2L), "Dawid Podsiadło - Małomiasteczkowy")));
            String key = theme.name().toLowerCase(Locale.ROOT);
            writeForTheBrowserTests("guest-theme-" + key + ".html", html);
            if (theme.themed()) {
                assertThat(html).contains("<body class=\"page-guest\" data-guest-theme=\"" + theme.name() + "\">",
                        "<link href=\"/css/guest-themes.css\"");
                assertThat(html.indexOf("/css/guest-themes.css")).as("after app.css: its tokens win").isGreaterThan(html.indexOf("/css/app.css"));
            } else {
                assertThat(html).contains("<body class=\"page-guest\">").doesNotContain("guest-themes", "data-guest-theme");
            }
        }
        assertThat(render(PL, Map.of())).as("a page without the attribute (the demo, the tests of before): the classic look")
                .doesNotContain("guest-themes", "data-guest-theme");

        // a long name in the scary theme's wide face: set smaller, under "Gra:" whole if it must
        writeForTheBrowserTests("guest-theme-scary-long.html", render(PL, Map.of("guestTheme", com.scan2play.model.GuestTheme.SCARY,
                "djName", "DJ Krzysztof Wiśniewski", "guestQueue", queue(List.of(numbered(1, "Michael Jackson - Thriller", 22)), Set.of(), null))));

        String ended = renderEnded(PL, Map.of("guestTheme", com.scan2play.model.GuestTheme.WEDDING, "djName", "DJ Kuba"));
        assertThat(ended).contains("data-guest-theme=\"WEDDING\"", "/css/guest-themes.css");
        writeForTheBrowserTests("party-ended-theme.html", ended);
        String result = renderResult(new com.scan2play.model.DjResponse("rejected", "Nie tym razem.", "Zenek - Przez twe oczy", "title"),
                Map.of("guestTheme", com.scan2play.model.GuestTheme.SCARY, "djName", "DJ Nocny Marek"));
        assertThat(result).contains("data-guest-theme=\"SCARY\"", "/css/guest-themes.css");
        writeForTheBrowserTests("result-theme.html", result);
    }

    /** Several of the guest's songs wait: counted, none named — naming one read as the AI's mix-up (the owner, 2026-10-07). */
    @Test
    void severalOfTheGuestsSongsWaiting_areCounted_notNamed() {
        String html = render(PL, Map.of("guestQueue", queue(List.of(song(3, "Third"), song(2, "Second"), song(1, "First")),
                Set.of(1L, 2L, 3L), null)));

        assertThat(html).contains("Czekają u DJ-a Twoje prośby: 3").doesNotContain("Twoja prośba „", "??");
        assertThat(html.split(">Twoja<", -1)).as("each of them marked in the list").hasSize(4);
    }

    /** The result page is about this request alone: no other of the guest's waiting songs on it. */
    @Test
    void theResultPage_namesNoOtherWaitingSong() {
        String html = renderResult(new com.scan2play.model.DjResponse("accepted", "Dobry wybór", "Golec uOrkiestra - Ściernisko", "title"));

        assertThat(html).contains("TAK!").doesNotContain("id=\"myPosition\"", "czeka u DJ-a", "Czekają u DJ-a");
    }

    /**
     * "Co to było?" (V83): folded under the list while the party keeps its set and the program sent a song tonight — its address for
     * guest-party.js, nothing fetched with the page; none otherwise. Its list (GET /p/{code}/played) the newest first with their
     * times, or "nothing yet". Writes {@code guest-with-set.html}, {@code guest-played.html} and {@code guest-played-none.html}.
     */
    @Test
    void whatWasThat_isFoldedUnderTheList_andItsListIsTheSetsLastSongs() {
        String none = render(PL, Map.of());
        assertThat(none).doesNotContain("playedTonight");
        for (Locale locale : List.of(PL, Locale.ENGLISH)) {
            String html = render(locale, Map.of("playedTonight", true));
            assertThat(html).as(locale.toString()).doesNotContain("??").contains("id=\"playedTonight\"", "data-url=\"/p/ABC12/played\"",
                    locale == PL ? "Co to było? Ostatnie piosenki" : "What was that? The last songs");
            assertThat(tag(html, "playedTonight")).as("folded").doesNotContain(" open>", " open=\"");
            DashboardPageRenderTest.assertNothingInline(html);
        }
        writeForTheBrowserTests("guest-with-set.html", render(PL, Map.of("playedTonight", true)));

        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(
                JakartaServletWebApplication.buildApplication(servletContext)
                        .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        java.time.Instant at = java.time.Instant.parse("2026-11-28T20:42:00Z");
        context.setVariable("playedSongs", List.of(new com.scan2play.service.DeckSetService.SetSong(at, "Wilki", "Baśka", "VirtualDJ"),
                new com.scan2play.service.DeckSetService.SetSong(at.minusSeconds(240), null, "Golec uOrkiestra - Ściernisco", "Serato"),
                new com.scan2play.service.DeckSetService.SetSong(at.minusSeconds(480), "Kayah & Goran Bregović",
                        "Prawy do lewego (Radio Edit, Remastered 2024 Version)", "VirtualDJ")));
        String list = engine.process("fragments/guest-played", Set.of("playedList"), context);
        assertThat(list).contains("id=\"playedSongs\"", ">21:42<", ">Wilki - Baśka<", ">Golec uOrkiestra - Ściernisco<", ">21:34<")
                .doesNotContain("??", "<html", "VirtualDJ", "Serato");
        assertThat(list.indexOf("Wilki")).as("the newest first").isLessThan(list.indexOf("Golec"));
        writeForTheBrowserTests("guest-played.html", list);
        context.setVariable("playedSongs", List.of());
        String empty = engine.process("fragments/guest-played", Set.of("playedList"), context);
        assertThat(empty).contains("id=\"playedNone\"", "Jeszcze nic nie zagrało.");
        writeForTheBrowserTests("guest-played-none.html", empty);
    }

    /** GET /p/{code}/queue renders the fragment alone: the same list, with its refresh button, and nothing when it is empty. */
    @Test
    void theFragmentAlone_isTheList_withItsRefreshButton() {
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(
                JakartaServletWebApplication.buildApplication(servletContext)
                        .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariable("guestQueue", queue(List.of(song(1, "First")), Set.of(), null));
        String fragment = engine.process("fragments/guest-queue", Set.of("guestQueue"), context);

        assertThat(fragment).contains("data-guest-queue-refresh", "Odśwież", "First").doesNotContain("??", "<html");

        context.setVariable("guestQueue", null);
        assertThat(engine.process("fragments/guest-queue", Set.of("guestQueue"), context).strip()).isEmpty();
    }

    /** A list longer than the limit, saved (HostController: the first ones kept): the hosts read that the rest did not fit, not "saved". */
    @Test
    void theHostsPage_saysWhenAListDidNotFit() {
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariables(Map.of("hostToken", "AbC_123-xyz", "hostSaved", true, "hostDropped", 100, "songListMax", 100));
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token"));
        String html = engine.process("host", context);

        assertThat(html).contains("id=\"hostDropped\"", "Zapisane, ale lista mieści najwyżej 100 pozycji — dalsze się nie zapisały.")
                .doesNotContain("id=\"hostSaved\"", "??");
    }

    /** The hosts' page (V29, /h/{token}): both lists, the form to its own secret address, no Referer and no search engine. */
    @Test
    void theHostsPage_showsBothLists_andPostsToItsLink() {
        for (Locale locale : List.of(PL, Locale.ENGLISH)) {
            MockServletContext servletContext = new MockServletContext();
            WebContext context = new WebContext(
                    JakartaServletWebApplication.buildApplication(servletContext)
                            .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), locale);
            context.setVariables(Map.of("hostToken", "AbC_123-xyz", "djName", "DJ Koko", "hostBlocked", "Akcent\nBaby Shark",
                    "hostWanted", "Hej sokoły", "hostSaved", true, "songListMax", 100));
            context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token"));
            String html = engine.process("host", context);
            if (locale == PL) {
                writePreview("host.html", html);
                writeForTheBrowserTests("host.html", html);
                assertThat(html).contains("🚫 Nie grać", "⭐ Koniecznie zagrać", "✓ Zapisane", "🎧 Gra: DJ Koko");
            }

            assertThat(html).doesNotContain("??");
            assertThat(html).contains("action=\"/h/AbC_123-xyz\"", "method=\"post\"", "content=\"no-referrer\"", "noindex");
            assertThat(html).contains(">Akcent\nBaby Shark</textarea>", ">Hej sokoły</textarea>");
            // the lines each list holds, counted as typed (js/song-list-count.js), and the limit
            assertThat(html).contains("<script src=\"/js/song-list-count.js\">", "data-list-for=\"blocked\"", "data-list-for=\"wanted\"",
                    "data-list-max=\"100\"");
        }
    }

    /**
     * The language switch (LanguageSwitchAdvice, the owner 2026-10-18) on the two pages without the footer before: the hosts' page and
     * the staff's invitation — the footer now, with "Polski · English".
     */
    @Test
    void theHostsPage_andTheInvitation_haveTheFooter_withTheLanguageSwitch() {
        var langSwitch = new com.scan2play.controller.LanguageSwitchAdvice.LanguageSwitch("/h/T?lang=pl", "/h/T?lang=en");
        Map<String, Map<String, Object>> pages = Map.of(
                "host", Map.of("hostToken", "T", "djName", "DJ Koko", "hostBlocked", "", "hostWanted", "", "songListMax", 100),
                "join", Map.of("joinPartyName", "Klub Ola", "joinOwnerName", "Ola Kowalska", "joinLoggedIn", false,
                        "joinToken", "invite", "joinRole", com.scan2play.model.StaffRole.QUEUE,
                        "joinPermissions", List.copyOf(com.scan2play.model.StaffRole.QUEUE.permissions())));
        pages.forEach((page, model) -> {
            MockServletContext servletContext = new MockServletContext();
            WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                    .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), Locale.ENGLISH);
            context.setVariables(model);
            context.setVariable("langSwitch", langSwitch);
            context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token"));
            String html = engine.process(page, context);
            assertThat(html).as(page).contains("id=\"langSwitch\"", "href=\"/h/T?lang=pl\"", ">English<", "href=\"/privacy\"")
                    .containsPattern("<a [^>]*href=\"/h/T\\?lang=en\"[^>]*aria-current=\"true\"");
        });
    }

    /** The staff's invitation (V30, /join/{token}): the party named, one button through the login, no Referer, no search engine. */
    @Test
    void theInvitationPage_namesTheParty_andLeadsToTheLogin() {
        for (Locale locale : List.of(PL, Locale.ENGLISH)) {
            MockServletContext servletContext = new MockServletContext();
            WebContext context = new WebContext(
                    JakartaServletWebApplication.buildApplication(servletContext)
                            .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), locale);
            context.setVariables(Map.of("joinPartyName", "Klub Ola", "joinOwnerName", "Ola Kowalska", "joinLoggedIn", false,
                    "joinToken", "invite", "joinRole", com.scan2play.model.StaffRole.QUEUE,
                    "joinPermissions", List.copyOf(com.scan2play.model.StaffRole.QUEUE.permissions())));
            String html = engine.process("join", context);
            if (locale == PL) {
                writePreview("join.html", html);
                assertThat(html).contains(">Ola Kowalska zaprasza Cię do obsługi imprezy: Klub Ola<",
                        "Zaczynasz z rolą „Obsługa kolejki”. Możesz:", ">Zagrane, Pomiń, Cofnij, Przywróć, Dodaj piosenkę<", ">Historia<",
                        ">Zaloguj się i dołącz<");
            }

            assertThat(html).doesNotContain("??", "action=\"/join/invite\"");
            assertThat(html).contains("id=\"joinButton\"", "href=\"/start\"", "content=\"no-referrer\"", "noindex");
        }
    }

    /**
     * Logged in, the invitation asks: "Dołącz" is a form (POST, its CSRF token), "Nie, dziękuję" leads away — opening the page joins
     * nothing (the review, 2026-10-10). A full staff or an old link says what happened.
     */
    @Test
    void theInvitationPage_loggedIn_asks_andAProblemIsSaid() {
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariables(Map.of("joinPartyName", "Klub Ola", "joinLoggedIn", true, "joinToken", "invite",
                "joinRole", com.scan2play.model.StaffRole.QUEUE, "joinPermissions", List.copyOf(com.scan2play.model.StaffRole.QUEUE.permissions())));
        String html = engine.process("join", context);
        writePreview("join-confirm.html", html);
        writeHarness("join-confirm.html", html);   // the browser scenarios (day-theme-reads-join-confirm) and the pages' audit
        assertThat(html).contains(">Zaproszenie do obsługi: Klub Ola<", "action=\"/join/invite\" method=\"post\"", ">Dołącz<",
                        "id=\"joinDecline\"", ">Nie, dziękuję<")
                .doesNotContain("href=\"/start\"", "zaprasza Cię", "/dj/invitation", "??");

        // a link made with "Własne" (V33): its ticked permissions — none ticked: only what everyone on the staff has
        context.setVariables(Map.of("joinPartyName", "Klub Ola", "joinLoggedIn", true, "joinToken", "invite",
                "joinRole", com.scan2play.model.StaffRole.CUSTOM, "joinPermissions",
                List.of(com.scan2play.model.StaffPermission.TIPS, com.scan2play.model.StaffPermission.SUMMARY)));
        String custom = engine.process("join", context);
        assertThat(custom).contains("Zaczynasz z rolą „Własne”. Możesz:", ">Liczenie napiwków 💸<", ">Podsumowanie wieczoru<")
                .doesNotContain(">Historia<", "??");

        context.setVariables(Map.of("joinPartyName", "Klub Ola", "joinProblem", "join.problem.full"));
        String full = engine.process("join", context);
        assertThat(full).contains(">Nie można dołączyć<", "Obsługa jest pełna: Klub Ola.")
                .doesNotContain("id=\"joinButton\"", "??");
    }

    /**
     * An invitation by e-mail (V34, /dj/invitation): who invites, to which party, with which role; "Dołącz" and "Nie, dziękuję" are
     * both forms that name the invitation (POST, CSRF) — declining it takes it off the organiser's list.
     */
    @Test
    void anInvitationByEmail_asks_andBothAnswersArePosts() {
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariables(Map.of("joinPartyName", "Klub Ola", "joinOwnerName", "Ola Kowalska", "joinLoggedIn", true,
                "joinInvitationId", 3L, "joinRole", com.scan2play.model.StaffRole.VIEWER,
                "joinPermissions", List.of(com.scan2play.model.StaffPermission.HISTORY)));
        context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token"));
        String html = engine.process("join", context);
        writePreview("join-invitation.html", html);

        assertThat(html).contains(">Ola Kowalska zaprasza Cię do obsługi imprezy: Klub Ola<", "Zaczynasz z rolą „Podgląd”. Możesz:",
                "action=\"/dj/invitation/accept\" method=\"post\"", "action=\"/dj/invitation/decline\" method=\"post\"",
                "name=\"id\" value=\"3\"", ">Dołącz<", ">Nie, dziękuję<")
                .doesNotContain("action=\"/join/", "href=\"/dj/dashboard\"", "href=\"/start\"", "??");
    }

    /** "👥 Jestem z obsługi" on the landing page (V30): folded, a form to GET /join (no session, review 2026-10-21 S2); open with a note after a link that did not work. */
    @Test
    void theLandingPage_letsTheStaffPasteTheirLink() {
        String[] pages = new String[2];
        for (int i = 0; i < 2; i++) {
            MockServletContext servletContext = new MockServletContext();
            MockHttpServletRequest request = new MockHttpServletRequest(servletContext);
            if (i == 1) {
                request.setParameter("staffLink", "invalid");
            }
            WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                    .buildExchange(request, new MockHttpServletResponse()), PL);
            context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token"));
            pages[i] = engine.process("landing", context);
        }
        writePreview("landing.html", pages[0]);

        assertThat(pages[0]).doesNotContain("??");
        // the owner, 2026-10-18 ("czy ten przycisk jest profesjonalny"): words a newcomer knows, no "→" on what only unfolds, and
        // under the last "Zbieraj prośby gości" — not floating between the hero and the steps
        assertThat(pages[0]).contains("id=\"staffLogin\"", ">Masz link z zaproszeniem od DJ-a? Wklej go tutaj<", "action=\"/join\" method=\"get\"",
                "name=\"link\"", ">Zaloguj się i dołącz<").doesNotContain("id=\"staffLinkInvalid\"", "obsługi imprezy? Dołącz");
        assertThat(pages[0].indexOf("id=\"staffLogin\"")).as("under the final start, above the footer")
                .isGreaterThan(pages[0].indexOf("id=\"landingFinal\"")).isLessThan(pages[0].indexOf("<footer"));
        assertThat(tag(pages[0], "staffLogin")).as("folded at first").doesNotContain("open");
        assertThat(tag(pages[1], "staffLogin")).as("open after a link that did not work").contains("open");
        assertThat(pages[1]).contains("id=\"staffLinkInvalid\"", "Ten link nie działa — poproś organizatora o nowy.");
        // the owner, 2026-10-30: the tips go 100% to the DJ — said where a DJ compares the apps
        assertThat(pages[0]).contains(">Czy bierzecie coś z napiwków?<", "Napiwki w 100% trafiają do DJ-a", "nie bierze prowizji");
    }

    @Test
    void anEmptyQueue_showsNoList() {
        String html = render(PL, Map.of());

        assertThat(html).doesNotContain("id=\"guestRequests\"", "id=\"myPosition\"");
    }

    @Test
    void aMood_comesBackWithItsText_askingForASong() {
        String html = render(PL, Map.of("lastRequest", "coś do tańca", "errorMessage", "Tutaj DJ przyjmuje konkretne piosenki"));

        assertThat(tag(html, "songInput")).contains("value=\"coś do tańca\"");
        assertThat(html).contains("Tutaj DJ przyjmuje konkretne piosenki").doesNotContain("errorHint");

        // where a message can go instead: a dedication with a song (the controller sends it only while the DJ takes dedications)
        String hinted = render(PL, Map.of("lastRequest", "sto lat Ania", "errorMessage", "Tutaj DJ przyjmuje konkretne piosenki",
                "errorHint", "Chcesz coś przekazać DJ\u2011owi?"));
        assertThat(hinted).contains("<span id=\"errorHint\" class=\"d-block fw-normal mt-1\">Chcesz coś przekazać DJ\u2011owi?</span>");
    }

    private static String renderResult(com.scan2play.model.DjResponse response) {
        return renderResult(response, Map.of());
    }

    private static String renderResult(com.scan2play.model.DjResponse response, String tipUrl) {
        return renderResult(response, Map.<String, Object>of("tipUrl", tipUrl));
    }

    /**
     * The DJ's tip link (V27): a button on the party page, opened in a new tab, the link read under it with "straight to the DJ";
     * under a request only when it reached the DJ; none without a link.
     */
    @Test
    void theDjsTipLink_isAButton_onThePartyPage_andUnderAnAcceptedRequest() {
        String html = render(PL, Map.of("tipUrl", "https://revolut.me/djkoko"));

        assertThat(html).contains("id=\"djTip\"", "<a href=\"https://revolut.me/djkoko\" target=\"_blank\" rel=\"noopener noreferrer nofollow\"",
                "💸 Napiwek dla DJ-a", "revolut.me/djkoko · 100% dla DJ-a, prosto na jego konto",
                "Jeśli chcesz, wpisz w tytule wpłaty numer piosenki z listy (np. #27)");
        assertThat(render(PL, Map.of())).doesNotContain("djTip", "Napiwek");

        String accepted = renderResult(new com.scan2play.model.DjResponse("accepted", "Dobry wybór", "sanah - Szampan", "title",
                5L, 1, false, 27), "https://www.paypal.com/paypalme/djkoko");
        // the link with "prosto do DJ-a" only on the party page: under a request one line fewer
        assertThat(accepted).doesNotContain("prosto do DJ-a", "paypal.com/paypalme/djkoko ·");
        assertThat(accepted).contains("href=\"https://www.paypal.com/paypalme/djkoko\"",
                "id=\"requestNumber\"", "Numer Twojej piosenki: #27", "Jeśli chcesz, wpisz #27 w tytule wpłaty — DJ będzie wiedział, za którą piosenkę");
        String rejected = renderResult(new com.scan2play.model.DjResponse("rejected", "Nie dziś", "Nirvana - Lithium", "title"),
                "https://revolut.me/djkoko");
        assertThat(rejected).doesNotContain("djTip", "revolut.me");
        assertThat(renderResult(new com.scan2play.model.DjResponse("accepted", "Dobry wybór", "sanah - Szampan", "title")))
                .doesNotContain("djTip");
    }

    /** The AI could not be asked: the request went to the DJ — "sent", not "yes", and no energy. */
    @Test
    void aRequestPassedOnWithoutTheAi_saysItWentToTheDj() {
        String unchecked = renderResult(new com.scan2play.model.DjResponse("accepted", "AI jest chwilowo niedostępne", "sanah",
                com.scan2play.model.DjResponse.KIND_UNCHECKED));
        assertThat(unchecked).contains("PRZEKAZANE", "AI jest chwilowo niedostępne").doesNotContain("TAK!", "Energia", "Energy");
        assertThat(unchecked).as("no YouTube API").doesNotContain("YouTube API Services");

        String accepted = renderResult(new com.scan2play.model.DjResponse("accepted", "Dobry wybór", "sanah - Szampan", "title"));
        // no energy rating anywhere (the owner, 2026-10-10)
        assertThat(accepted).contains("TAK!").doesNotContain("PRZEKAZANE", "Energia", "Energy");
    }

    /**
     * One list (the owner, 2026-10-08: three lists showed one song up to three times): each song once, in the service's order, with
     * its 👍 and count — one guest's too; no "Najwięcej głosów", no "Ostatnio wysłane".
     */
    @Test
    void oneList_eachSongOnce_withItsVotes() {
        SongRequestEntity wilki = SongRequestEntity.builder().id(1L).songName("Wilki - Baśka").votes(4).requestNumber(12).build();
        SongRequestEntity sanah = SongRequestEntity.builder().id(2L).songName("sanah - Szampan").votes(2).build();
        String html = render(PL, Map.of("guestQueue", queue(List.of(wilki, sanah, song(3, "Alone")), Set.of(), null)));

        assertThat(html).as("the songs' numbers (V28), for the title of a tip").contains(">#12<").doesNotContain(">#null<");
        assertThat(html).contains("id=\"guestRequests\"", ">Prośby gości<", ">👍 4<", ">👍 2<", ">👍 1<")
                .doesNotContain("??", "id=\"mostWanted\"", "id=\"upNext\"", "id=\"moreRequests\"", "Najwięcej głosów", "Ostatnio wysłane");
        assertThat(html.split(">Wilki - Baśka<", -1)).as("once").hasSize(2);
        assertThat(html.indexOf("Wilki - Baśka")).isLessThan(html.indexOf("sanah - Szampan"));
        assertThat(html).contains("data-song-id=\"1\"", "data-song-id=\"2\"", "data-song-id=\"3\"");
    }

    /**
     * The 👍 (the owner, 2026-10-08: one vote per song): every song but the guest's own has a button with its count — outlined to
     * give the vote, filled when given (a second tap takes it back); the guest's own shows "Twoja" and a green pill, no button.
     */
    @Test
    void everySongButTheGuestsOwn_hasAVoteButton_filledWhenGiven() {
        SongRequestEntity mine = SongRequestEntity.builder().id(1L).songName("Mine").votes(1).build();
        SongRequestEntity voted = SongRequestEntity.builder().id(2L).songName("Voted").votes(3).build();
        SongRequestEntity other = SongRequestEntity.builder().id(3L).songName("Other").votes(1).build();
        GuestQueue queue = new GuestQueue(List.of(voted, other, mine), List.of(), Set.of(1L), "Mine", 1, Set.of(2L));
        String html = render(PL, Map.of("guestQueue", queue));
        java.util.function.Function<String, String> row = name -> {
            String from = html.substring(html.indexOf(">" + name + "<"));
            return from.substring(0, from.indexOf("</li>"));
        };

        // one pill of one size on every row (the owner: badges of different sizes looked untidy); "Twoja" beside the name
        assertThat(row.apply("Mine")).contains(">Twoja<", "s2p-vote-pill s2p-vote-mine", "btn-success", ">👍 1<",
                "title=\"Twoja prośba — to już Twój głos\"").doesNotContain("<form", "s2p-vote-btn");
        assertThat(row.apply("Mine").indexOf(">Twoja<")).as("beside the name, before the pill").isLessThan(row.apply("Mine").indexOf("s2p-vote-pill"));
        assertThat(List.of(row.apply("Mine"), row.apply("Other"), row.apply("Voted"))).allSatisfy(r -> assertThat(r.split("s2p-vote-pill", -1)).hasSize(2));
        assertThat(row.apply("Other")).contains("action=\"/p/ABC12/vote\"", "name=\"id\" value=\"3\"", "name=\"on\" value=\"true\"",
                "btn-outline-warning", "aria-pressed=\"false\"", "title=\"Zagłosuj na tę piosenkę\"", ">👍 1<");
        assertThat(row.apply("Voted")).contains("name=\"on\" value=\"false\"", "btn-warning", "aria-pressed=\"true\"",
                "title=\"Twój głos — dotknij, aby go cofnąć\"", ">👍 3<").doesNotContain("btn-outline-warning");
        assertThat(html).contains("id=\"voteHint\"").doesNotContain("??", "id=\"moreRequests\"");
        // a screen reader going from button to button: which song, not "👍 1" for each
        assertThat(row.apply("Other")).contains("aria-label=\"👍 1 — Other\"");
        assertThat(row.apply("Voted")).contains("aria-label=\"👍 3 — Voted\"");
    }

    /** A fragment of guest-queue.html alone, as the server renders it for the page's script. */
    private static String fragment(String name, Map<String, Object> variables) {
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariables(variables);
        context.setVariable("partyCode", "ABC12");
        return engine.process("fragments/guest-queue", Set.of(name), context);
    }

    /**
     * More than five waiting: the rest folded under "Pokaż pozostałe prośby (N)", NOT in the page — fetched when unfolded (the
     * fragment moreList: with 300 waiting, every guest's refresh carrying them all is too much) —, with a search over the list.
     */
    @Test
    void moreThanFiveWaiting_theRestIsFolded_fetchedWhenUnfolded_withASearch() {
        SongRequestEntity top = SongRequestEntity.builder().id(9L).songName("Top song").votes(5).build();
        List<SongRequestEntity> shown = new java.util.ArrayList<>(List.of(top));
        shown.addAll(java.util.stream.LongStream.rangeClosed(1, 4).mapToObj(i -> song(i, "Recent " + i)).toList());
        List<SongRequestEntity> more = List.of(song(5, "Older 5"), song(6, "Wilki - Baśka"));
        GuestQueue queue = new GuestQueue(shown, more, Set.of(), null, 0, Set.of());
        String html = render(PL, Map.of("guestQueue", queue));
        writeForTheBrowserTests("guest-many.html", html);

        assertThat(html).contains("<details", "id=\"moreRequests\"", "data-url=\"/p/ABC12/queue/more\"", "Pokaż pozostałe prośby (2)",
                "id=\"requestSearch\"", "placeholder=\"Szukaj w prośbach\"", "Nie ma takiej prośby").doesNotContain("??");
        assertThat(html).as("the rest is not in the page").doesNotContain("Older 5", "Wilki - Baśka");

        String rest = fragment("moreList", Map.of("guestQueue", queue));
        assertThat(rest).contains("Older 5", "Wilki - Baśka", "data-song-id=\"6\"").doesNotContain("Top song", "Recent 1", "<html", "??");
        assertThat(rest.split("s2p-vote-btn", -1)).as("a 👍 for each of the two").hasSize(3);
        writeForTheBrowserTests("guest-queue-more.html", rest);

        // what GET /p/{code}/queue answers ("↻ Odśwież", the guest coming back to the page): the same list, alone
        String again = fragment("guestQueue", Map.of("guestQueue", queue));
        assertThat(again).contains("data-guest-queue-refresh", "Top song", "Recent 4", "id=\"moreRequests\"")
                .doesNotContain("Older 5", "<html", "??");
        writeForTheBrowserTests("guest-queue.html", again);
    }

    /**
     * The answer to a 👍 sent in the background (the fragment voteAnswer): that song's row with its new votes, nothing else of the
     * list — the page takes only the votes, nothing moves —; when the song no longer waits, only the note.
     */
    @Test
    void theAnswerToAVote_isThatSongsRow_orTheNote() {
        SongRequestEntity voted = SongRequestEntity.builder().id(4L).songName("Recent 4").votes(2).build();
        GuestQueue queue = new GuestQueue(List.of(song(9, "Top song"), voted), List.of(), Set.of(), null, 0, Set.of(4L));
        String answer = fragment("voteAnswer", Map.of("guestQueue", queue, "voteSong", voted));
        assertThat(answer).contains("data-song-id=\"4\"", "aria-pressed=\"true\"", ">👍 2<")
                .doesNotContain("Top song", "id=\"voteNote\"", "<html", "??");
        writeForTheBrowserTests("guest-vote-answer.html", answer);

        String gone = fragment("voteAnswer", Map.of("guestQueue", queue,
                "voteNote", "Tej piosenki nie ma już w kolejce — DJ ją zagrał albo pominął."));
        assertThat(gone).contains("id=\"voteNote\"", "s2p-vote-note", "nie ma już w kolejce").doesNotContain("data-song-id");
        writeForTheBrowserTests("guest-vote-gone.html", gone);
    }

    /** The same song already waited: the guest's request was one more vote on it — or it was their own, and nothing changed. */
    @Test
    void aVote_andTheGuestsOwnSongAskedForAgain_sayWhatHappened() {
        String vote = renderResult(new com.scan2play.model.DjResponse("accepted", "Klasyk!", "Wilki - Baśka", "title", 5L, 3, false));
        assertThat(vote).contains("Ktoś już o to prosił — dodaliśmy Twój głos! Głosów:\u00a03").doesNotContain("id=\"voteOwn\"");

        String own = renderResult(new com.scan2play.model.DjResponse("accepted", "Klasyk!", "Wilki - Baśka", "title", 5L, 2, true));
        assertThat(own).contains("Ta piosenka już czeka w kolejce i ma Twój głos. Głosów:\u00a02").doesNotContain("id=\"voteAdded\"");

        String first = renderResult(new com.scan2play.model.DjResponse("accepted", "Klasyk!", "Wilki - Baśka", "title", 5L, 1, false));
        assertThat(first).doesNotContain("id=\"voteAdded\"", "id=\"voteOwn\"");
    }

    /** The DJ's vibe and note (V16) in one quiet line under who plays (the design review, 2026-10-09: a pale box between the field and the button); the guests pick no vibe. */
    @Test
    void theDjsVibeAndNote_areShownInOneBox() {
        String withNote = render(PL, Map.of("vibeNote", "wesele 40+, <b>bez rapu</b>"));
        assertThat(withNote).contains("id=\"vibeNote\"", ">Klimat imprezy<", "wesele 40+, &lt;b&gt;bez rapu&lt;/b&gt;")
                .doesNotContain("??", "id=\"styleInput\"");
        assertThat(withNote).as("no vibe of the list: no name after the title, the colon still — the note follows it")
                .doesNotContain("id=\"partyVibeName\"").contains("Klimat imprezy</span><span class=\"text-secondary\">:</span> <span id=\"vibeNote\"");

        String both = render(PL, Map.of("vibeNote", "wesele +40", "globalVibe", VibeType.CLUB_AND_EDM));
        assertThat(both).containsOnlyOnce("id=\"partyVibe\"").contains("id=\"partyVibeName\" class=\"fw-semibold\">Klubowa &amp; EDM<", "wesele +40")
                .contains("Klimat imprezy</span><span class=\"text-secondary\">:</span> <span id=\"partyVibeName\"")
                .doesNotContain("UWAGA", "id=\"styleInput\"", "name=\"style\"");
        assertThat(render(PL, Map.of())).as("any vibe, no note: no box").doesNotContain("id=\"partyVibe\"");
    }

    /**
     * The installed app takes every address of the site: a DJ testing their QR code landed on the guest page in it with no way back
     * (the owner, 2026-10-08). The guest page and the result page have "← Twój panel DJ-a", shown only in the app (app.css).
     */
    @Test
    void theGuestPages_haveTheWayBackToTheDashboard_forTheApp() {
        String page = render(PL, Map.of());
        String result = renderResult(new com.scan2play.model.DjResponse("accepted", "Dobry wybór", "sanah - Szampan", "title"));

        for (String html : List.of(page, result)) {
            assertThat(html).contains("s2p-standalone-only", "id=\"backToDashboard\"", "href=\"/dj/dashboard\"", "← Twój panel DJ-a")
                    .doesNotContain("??")
                    // our logo is no link on a guest's page: a guest at a wedding does not land on the page for DJs by a tap
                    .doesNotContain("s2p-home-logo");
        }
        assertThat(render(Locale.ENGLISH, Map.of())).contains("← Your DJ dashboard");
    }

    /**
     * A demo party's guest page (DemoParty; the owner, 2026-10-24): its way back leads to the demo's panel, in a browser too — the
     * visitor came from there and has no DJ's dashboard (it led to Google's login).
     */
    @Test
    void aDemoPartysGuestPage_leadsBackToTheDemo_inABrowserToo() {
        String english = render(Locale.ENGLISH, Map.of("partyCode", "DEME"));
        assertThat(tag(english, "backToDashboard")).contains("href=\"/demo\"");
        assertThat(english).contains("← Back to the demo panel", "s2p-demo-back").doesNotContain("s2p-standalone-only", "/dj/dashboard");
        assertThat(render(PL, Map.of("partyCode", "DEMO"))).contains("← Wróć do panelu demo").doesNotContain("??");
    }

    /**
     * Who plays (V17): "🎧 Gra: DJ Koko" under the title, escaped; nothing when the DJ wrote nothing. The name a span of its own (a guests'
     * theme sets it alone in its face, V59), marked when long: over 16 letters, over 26.
     */
    @Test
    void whoPlays_isShownUnderTheTitle() {
        assertThat(render(PL, Map.of("djName", "DJ <b>Koko</b>")))
                .contains("id=\"djName\"", ">🎧 Gra:</span> <span class=\"s2p-dj-name\">DJ &lt;b&gt;Koko&lt;/b&gt;</span>").doesNotContain("??");
        assertThat(render(Locale.ENGLISH, Map.of("djName", "DJ Koko"))).contains(">🎧 Playing:</span> <span class=\"s2p-dj-name\">DJ Koko</span>");
        assertThat(render(PL, Map.of("djName", "DJ Krzysztof Wiśniewski"))).contains("class=\"s2p-dj-name s2p-dj-long\"");
        assertThat(render(PL, Map.of("djName", "DJ Krzysztof Wiśniewski-Kowalczyk"))).contains("class=\"s2p-dj-name s2p-dj-longer\"");
        assertThat(render(PL, Map.of())).doesNotContain("id=\"djName\"");
    }

    /** The empty field shows the suggestions' own format, "Wykonawca – Tytuł" (song-autocomplete.js fills it in so). */
    @Test
    void theSongField_showsTheSuggestionsFormat() {
        assertThat(render(PL, Map.of())).contains("placeholder=\"Wykonawca – Tytuł\"");
        assertThat(render(Locale.ENGLISH, Map.of())).contains("placeholder=\"Artist – Title\"");
    }

    /** The DJ's profiles (V24): a button for each one the DJ gave, opened in a new tab, nothing passed to the site. */
    @Test
    void theDjsProfiles_areButtons() {
        String html = render(PL, Map.of("instagramUrl", "https://www.instagram.com/dj.koko/", "tiktokUrl", "https://www.tiktok.com/@dj_koko"));

        assertThat(html).contains("id=\"djLinks\"",
                "<a href=\"https://www.instagram.com/dj.koko/\" target=\"_blank\" rel=\"noopener noreferrer nofollow\"",
                "href=\"https://www.tiktok.com/@dj_koko\"", ">Instagram<", ">TikTok<").doesNotContain(">Facebook<");
        assertThat(html.split("<svg ", -1)).as("an icon on each button, drawn in the text's colour").hasSize(3);
        assertThat(html).contains("fill=\"currentColor\" viewBox=\"0 0 16 16\" aria-hidden=\"true\"");
        assertThat(render(PL, Map.of())).doesNotContain("id=\"djLinks\"");
    }

    /**
     * The DJ's contact after the party (an idea from Rekwest, 2026-10-16): the page "party ended" and the result of a request that
     * reached the DJ show the DJ's profiles under "Zarezerwuj tego DJ-a na swoją imprezę" — the guest writes to the DJ there, Scan2Play
     * keeps no guest's address. Nothing without a profile: a name alone is no way to reach the DJ.
     */
    @Test
    void theDjsContact_onThePartyEndedPage_andUnderAnAcceptedRequest() {
        // the contact for bookings (V67) too: a long address, which must not widen a phone's page (scenarios dj-booking-*)
        Map<String, Object> dj = Map.of("djName", "DJ <b>Koko</b>", "instagramUrl", "https://www.instagram.com/dj.koko/",
                "facebookUrl", "https://www.facebook.com/djkoko", "tiktokUrl", "https://www.tiktok.com/@dj_koko",
                "booking", com.scan2play.util.BookingContact.of("rezerwacje.wesela.i.osiemnastki@dj-koko-entertainment.com.pl",
                        "+48 600 100 200", "Zapytanie o rezerwację DJ-a (Scan2Play)"));
        String ended = renderEnded(PL, dj);
        writePreview("party-ended.html", ended);
        writeForTheBrowserTests("party-ended.html", ended);

        assertThat(ended).contains("id=\"djBooking\"", ">Zarezerwuj tego DJ\u2011a na swoją imprezę<", ">Skontaktuj się prosto z DJ\u2011em:<",
                "href=\"mailto:rezerwacje.wesela.i.osiemnastki@dj-koko-entertainment.com.pl?subject=Zapytanie%20o%20rezerwacj%C4%99%20DJ-a%20%28Scan2Play%29\"",
                ">rezerwacje.wesela.i.osiemnastki@dj-koko-entertainment.com.pl<", "href=\"tel:+48600100200\"", ">+48 600 100 200<",
                ">Wiadomość trafia prosto do DJ\u2011a — Scan2Play jej nie widzi.<",
                "🎧 DJ &lt;b&gt;Koko&lt;/b&gt;", "<a href=\"https://www.instagram.com/dj.koko/\" target=\"_blank\" rel=\"noopener noreferrer nofollow\"",
                "href=\"https://www.facebook.com/djkoko\"", "href=\"https://www.tiktok.com/@dj_koko\"").doesNotContain("??");
        assertThat(ended.split("<svg ", -1)).as("an icon on each button").hasSize(6);
        assertThat(ended.indexOf("id=\"djContact\"")).as("the e-mail and the phone before the profiles")
                .isLessThan(ended.indexOf("id=\"djLinks\""));
        assertThat(ended.indexOf("id=\"djBooking\"")).as("under \"check again\"").isGreaterThan(ended.indexOf("id=\"checkAgainBtn\""));
        assertThat(renderEnded(Locale.ENGLISH, dj)).contains(">Book this DJ for your own party<", ">Contact the DJ directly:<",
                ">Your message goes straight to the DJ — Scan2Play does not see it.<");
        Map<String, Object> profilesOnly = new HashMap<>(dj);
        profilesOnly.remove("booking");
        assertThat(renderEnded(PL, profilesOnly)).contains(">Napisz do DJ\u2011a przez profil:<")
                .doesNotContain("djContact", "mailto:", "tel:", "Scan2Play jej nie widzi");
        // a contact alone is a way to reach the DJ: the box without profiles, only the phone
        assertThat(renderEnded(PL, Map.of("djName", "DJ Koko", "booking", com.scan2play.util.BookingContact.of(null, "600 100 200", "x"))))
                .contains("id=\"djBooking\"", "href=\"tel:600100200\"", ">Skontaktuj się prosto z DJ\u2011em:<")
                .doesNotContain("djContactEmail", "mailto:", "id=\"djLinks\"");
        assertThat(renderEnded(PL, Map.of("djName", "DJ Koko"))).as("a name alone").doesNotContain("djBooking", "Zarezerwuj", "DJ Koko");
        assertThat(renderEnded(PL, Map.of())).doesNotContain("djBooking").contains("id=\"checkAgainBtn\"");

        String accepted = renderResult(new com.scan2play.model.DjResponse("accepted", "Dobry wybór", "sanah - Szampan", "title"), dj);
        writeForTheBrowserTests("result.html", accepted);
        assertThat(accepted).contains("id=\"djBooking\"", ">Zarezerwuj tego DJ\u2011a na swoją imprezę<", "href=\"https://www.tiktok.com/@dj_koko\"",
                        "href=\"tel:+48600100200\"")
                .doesNotContain("??");
        assertThat(accepted.split("🎧", -1)).as("who plays once, at the top").hasSize(2);
        assertThat(accepted.indexOf("id=\"djBooking\"")).as("under the page's one action")
                .isGreaterThan(accepted.indexOf("href=\"/p/ABC12\""));
        assertThat(renderResult(new com.scan2play.model.DjResponse("rejected", "Nie dziś", "Nirvana - Lithium", "title"), dj))
                .doesNotContain("djBooking", "Zarezerwuj");
    }

    /**
     * A song that played tonight already (V83, {@code DjResponse.KIND_REPEAT}): refused, but gently — "JUŻ GRAŁO" in amber, not a
     * red "NIE"; the AI's own refusal stays "NIE". Writes {@code result-repeat.html}.
     */
    @Test
    void aSongThatPlayedTonight_isRefusedGently() {
        String repeat = renderResult(new com.scan2play.model.DjResponse("rejected", "Ta piosenka już dziś leciała — o 21:30. Poproś o coś innego!",
                "sanah - Szampan", com.scan2play.model.DjResponse.KIND_REPEAT), Map.of());
        writeForTheBrowserTests("result-repeat.html", repeat);
        assertThat(repeat).contains("class=\"repeat\"", ">JUŻ GRAŁO<", "o 21:30").doesNotContain(">NIE<", "class=\"rejected\"", "??");
        assertThat(renderResult(new com.scan2play.model.DjResponse("rejected", "Nie ten klimat", "Nirvana - Lithium", "title"), Map.of()))
                .contains("class=\"rejected\"", ">NIE<").doesNotContain("JUŻ GRAŁO");
    }

    private static String renderEnded(Locale locale, Map<String, Object> extra) {
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), locale);
        Map<String, Object> model = new HashMap<>(Map.of("partyCode", "ABC12"));
        model.putAll(extra);
        context.setVariables(model);
        return engine.process("party_ended", context);
    }

    private static String renderResult(com.scan2play.model.DjResponse response, Map<String, Object> extra) {
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        Map<String, Object> model = new HashMap<>(Map.of("response", response, "partyCode", "ABC12"));
        model.putAll(extra);
        context.setVariables(model);
        return engine.process("result", context);
    }

    /**
     * The guest's page of a made-up party, for the pictures of the landing page (src/test/browser/screenshots.py: a phone's screen,
     * {@code static/images/landing/guest-<lang>.webp}): who plays, the vibe, the field, the guest's own request waiting and the most
     * wanted songs with their votes. No real person in it.
     */
    @Test
    void theLandingPagesPicture_ofTheGuestsPage() {
        for (Locale locale : List.of(PL, Locale.ENGLISH)) {
            // the English picture: songs known everywhere (the owner, 2026-10-18), as on the panel's picture
            boolean pl = locale == PL;
            String dj = pl ? "DJ Kuba" : "DJ Alex";
            String mine = pl ? "sanah - Szampan" : "Dua Lipa - Levitating";
            List<SongRequestEntity> songs = List.of(
                    demo(1, 12, pl ? "Zenek Martyniuk - Przez twe oczy zielone" : "Whitney Houston - I Wanna Dance with Somebody", 9),
                    demo(2, 15, "ABBA - Dancing Queen", 6),
                    demo(3, 18, pl ? "Dawid Podsiadło - Małomiasteczkowy" : "Ed Sheeran - Perfect", 4),
                    demo(4, 21, "Queen - Don't Stop Me Now", 3), demo(5, 23, mine, 1));
            String html = render(locale, Map.of("djName", dj, "globalVibe", VibeType.WEDDING_CLASSICS,
                    "guestQueue", new GuestQueue(songs, List.of(), Set.of(5L), mine, 1, Set.of(2L))));
            // the dedication (V38) folded under the field: unfolded, it pushed the guests' requests out of the phone's screen
            assertThat(html).contains(dj, mine, "id=\"dedicationBox\"").doesNotContain("??");
            if (!pl) {
                assertThat(html).doesNotContain("Zenek", "Podsiadło", "sanah");
            }
            writeForTheBrowserTests("landing-demo-guest-" + locale.getLanguage() + ".html", html);
        }
    }

    private static SongRequestEntity demo(long id, int number, String name, int votes) {
        return SongRequestEntity.builder().id(id).songName(name).requestNumber(number).votes(votes).build();
    }
    /**
     * The landing page (2026-10-17, an idea from Rekwest): at once how it looks — the DJ's panel on a laptop and the guest's page on
     * a phone, real pictures of the app in the page's language (src/test/browser/screenshots.py), each with its size and what it shows
     * —, then three steps, what one gets, for whom and the questions (details: no script), and the start again at the end. The way in
     * for the staff and the guide stay.
     */
    @Test
    void theLandingPage_showsTheApp_thenTheStepsTheFeaturesForWhomAndTheQuestions() {
        for (Locale locale : List.of(PL, Locale.ENGLISH)) {
            String lang = locale.getLanguage();
            MockServletContext servletContext = new MockServletContext();
            WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                    .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), locale);
            context.setVariable("_csrf", new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "token"));
            // what LanguageSwitchAdvice adds to every page's model
            context.setVariable("langSwitch", new com.scan2play.controller.LanguageSwitchAdvice.LanguageSwitch("/?lang=pl", "/?lang=en"));
            context.setVariable("pricingLink", true);   // HomeController
            String html = engine.process("landing", context);
            writeForTheBrowserTests("landing-" + lang + ".html", html);
            // the pages' audit sees the guest's form with its note too (HomeController: back with a code that led to no party)
            context.setVariable("typedPartyCode", "7KO2Z");
            context.setVariable("typedPartyCodeNote", "lookalike");
            writeForTheBrowserTests("landing-" + lang + "-code.html", engine.process("landing", context));
            context.removeVariable("typedPartyCode");
            context.removeVariable("typedPartyCodeNote");

            assertThat(html).as(lang).doesNotContain("??");
            // the language at the top too (the owner, 2026-10-18), above the logo — and in the footer
            assertThat(html.indexOf("id=\"langSwitchTop\"")).as("at the top").isPositive().isLessThan(html.indexOf("id=\"landingStart\""));
            assertThat(html).contains("id=\"langSwitch\"").containsPattern("id=\"langSwitchTop\"[^>]*>\\s*<a [^>]*href=\"/\\?lang=pl\"");
            assertThat(tag(html, "landingDashboardShot")).contains("src=\"/images/landing/dashboard-" + lang + ".webp\"",
                    "width=\"1920\"", "height=\"1140\"", "alt=\"", "fetchpriority=\"high\"");
            assertThat(tag(html, "landingGuestShot")).contains("src=\"/images/landing/guest-" + lang + ".webp\"",
                    "width=\"780\"", "height=\"1560\"", "alt=\"");
            for (String shot : List.of("dashboard", "guest")) {
                assertThat(getClass().getResource("/static/images/landing/" + shot + "-" + lang + ".webp")).as(shot + " " + lang).isNotNull();
            }
            assertThat(html.indexOf("id=\"landingSteps\"")).as("the steps after the pictures")
                    .isGreaterThan(html.indexOf("id=\"landingGuestShot\""));
            assertThat(html.split("class=\"s2p-landing-step\"", -1)).as("three steps").hasSize(4);
            assertThat(section(html, "landingFeatures").split("class=\"s2p-landing-card\"", -1)).as("six features").hasSize(7);
            // the guests' dedications (V38) in place of "no repeats, no spam" — the repeats are in the vibe's card now
            assertThat(section(html, "landingFeatures")).contains(locale == PL ? ">Dedykacje<" : ">Dedications<")
                    .doesNotContain(locale == PL ? "Bez powtórek" : "No repeats");
            assertThat(section(html, "landingWho").split("class=\"s2p-landing-card", -1)).as("four kinds of party").hasSize(5);
            // the first three lead to their pages "Dla kogo" (2026-10-21), in the page's language; karaoke has none yet
            String q = locale == PL ? "" : "?lang=en";
            assertThat(section(html, "landingWho")).contains("href=\"/dj-weselny" + q + "\"", "href=\"/kluby" + q + "\"",
                    "href=\"/puby" + q + "\"").doesNotContain("karaoke\"");
            assertThat(section(html, "landingWho").split("class=\"stretched-link\"", -1)).as("three cards are links").hasSize(4);
            assertThat(section(html, "landingFaq").split("<details", -1)).as("eight questions — the tips' and the weak signal's too").hasSize(9);
            assertThat(html.split("href=\"/start\"", -1)).as("the start at the top and at the end").hasSize(3);
            assertThat(html).contains("id=\"staffLogin\"", "id=\"landingGuide\"", "id=\"landingFinal\"", "href=\"/privacy\"");
            // no "PRO" on one card (the owner, 2026-10-18); Pro only while the plans are enforced — the pricing page always, beside the
            // language at the top, in the answer to "Ile to kosztuje?" and in the footer (before the switch it says everything is free)
            assertThat(html).doesNotContain("s2p-pro", ">PRO<").doesNotContainPattern("(?U)\\bPro\\b");
            String pricing = "href=\"/pro" + q + "\"";
            assertThat(html.indexOf(pricing + " id=\"headerPricing\"")).as("\"Cennik\" at the top, before the language")
                    .isPositive().isLessThan(html.indexOf("id=\"langSwitchTop\""));
            assertThat(section(html, "landingFaq")).contains(pricing + " class=\"d-block mt-2\"");
            assertThat(html).contains("id=\"footerPricing\"");
            context.setVariable("plansEnforced", true);
            assertThat(section(engine.process("landing", context), "landingFaq")).as("the plans enforced")
                    .contains(pricing, locale == PL ? "Pro dodaje" : "Pro adds");
            // what the DJ keeps in hand at once under the hero (a DJ's first fear), the first party after what one gets
            assertThat(html.indexOf("id=\"landingControl\"")).as("\"Ty decydujesz\" before the steps")
                    .isPositive().isLessThan(html.indexOf("id=\"landingSteps\""));
            assertThat(html.indexOf("id=\"landingFirstParty\"")).as("the first party after the features, before for whom")
                    .isGreaterThan(html.indexOf("id=\"landingFeatures\"")).isLessThan(html.indexOf("id=\"landingWho\""));
            if (locale == Locale.ENGLISH) {
                assertThat(html).contains(">Fewer people at the booth. More control over the room.<", ">You decide<", ">Wedding DJs<");
                continue;
            }
            assertThat(html).contains(">Mniej ludzi przy konsoli. Więcej kontroli nad salą.<", ">Ty decydujesz<",
                    ">Czy goście muszą coś instalować?<", ">DJ weselny<");
        }
    }

    /** The element with this id and all that is in it, up to the next section of the page. */
    private static String section(String html, String id) {
        int at = html.indexOf("id=\"" + id + "\"");
        assertThat(at).as(id).isPositive();
        int end = html.indexOf("<section", at);
        return html.substring(at, end < 0 ? html.length() : end);
    }

    /**
     * The guest's dedication (V38): folded under the song's field ("💌 Dodaj dedykację", no script — a details element), at most 100
     * characters, posted with the song; unfolded with what the guest typed when a mood brought them back. Only the DJ sees it. The
     * result says whether it went to the DJ.
     */
    @Test
    void theDedication_isFoldedUnderTheField_andTheResultSaysWhatCameOfIt() {
        String html = render(PL, Map.of());
        assertThat(html).contains("id=\"dedicationBox\"", ">💌 Dodaj dedykację<", "name=\"dedication\"", "maxlength=\"100\"",
                "Zobaczy ją tylko DJ").doesNotContain("??");
        assertThat(tag(html, "dedicationBox")).doesNotContain("open");
        assertThat(html.indexOf("id=\"dedicationInput\"")).isGreaterThan(html.indexOf("id=\"songInput\""))
                .isLessThan(html.indexOf("id=\"submitBtn\""));
        assertThat(tag(html, "dedicationInput")).doesNotContain("required");
        String back = render(PL, Map.of("lastDedication", "dla <Ani>"));
        assertThat(tag(back, "dedicationBox")).contains("open");
        assertThat(tag(back, "dedicationInput")).contains("value=\"dla &lt;Ani&gt;\"");
        assertThat(render(Locale.ENGLISH, Map.of())).contains(">💌 Add a dedication<", "Only the DJ sees it");
        assertThat(render(PL, Map.of("dedicationsOn", false))).as("the DJ switched them off").doesNotContain("dedicationBox", "name=\"dedication\"");
        assertThat(render(PL, Map.of("dedicationsOn", true))).contains("id=\"dedicationBox\"");

        com.scan2play.model.DjResponse accepted = new com.scan2play.model.DjResponse("accepted", "ok", "sanah - Szampan", "title");
        assertThat(renderResult(accepted.withDedication(true))).contains("id=\"dedicationSent\"", "💌 Dedykacja trafiła do DJ-a")
                .doesNotContain("??", "dedicationRefused");
        assertThat(renderResult(accepted.withDedication(false))).contains("id=\"dedicationRefused\"", "Dedykacji nie dołączono")
                .doesNotContain("dedicationSent");
        assertThat(renderResult(accepted)).doesNotContain("dedicationSent", "dedicationRefused");
    }
}
