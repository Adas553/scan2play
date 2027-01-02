package com.scan2play.template;

import com.scan2play.entity.SongRequestDedicationEntity;
import com.scan2play.entity.SongRequestEntity;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Renders the real polled {@code <tbody>} of the active queue ({@code dashboard.html :: songTableBody}) with the real
 * message bundles. The dashboard is behind a login, so this is what catches a broken expression, a missing message key
 * or an unescaped song name; the links ({@code @{...}}) need a web context, hence the mock servlet objects.
 */
class DashboardQueueFragmentTest {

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

    private static SongRequestEntity accepted(int i, String songName) {
        return SongRequestEntity.builder().id((long) i).partyCode("ABC12").songName(songName).style("Pop")
                .decision("accepted").djComment("ok").requestedAt(java.time.LocalDateTime.of(2026, 9, 29, 20, i % 60).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant())
                .trackUrl("https://www.youtube.com/results?search_query=" + songName).build();
    }

    /** What the last night took ({@code DjService.lastCleared}); none unless a test says so. */
    private static com.scan2play.service.DjService.ClearedNight clearedNight;

    @org.junit.jupiter.api.AfterEach
    void noNight() {
        clearedNight = null;
    }

    private static String render(List<SongRequestEntity> queue, Locale locale) {
        return render(queue, locale, null);
    }

    private static String render(List<SongRequestEntity> queue, Locale locale, String wanted) {
        return render(queue, locale, wanted, null, null);
    }

    private static String render(List<SongRequestEntity> queue, Locale locale, String wanted, String blocked,
                                 com.scan2play.service.EventPlanService.Tonight tonight) {
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(
                JakartaServletWebApplication.buildApplication(servletContext)
                        .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()),
                locale);
        com.scan2play.service.PanelQueue panel = com.scan2play.service.PanelQueue.of(queue);
        context.setVariable("panelQueue", panel);
        context.setVariable("history", panel.shown());
        context.setVariable("clearedNight", clearedNight);
        context.setVariable("eveningLists", com.scan2play.service.EveningLists.of(com.scan2play.entity.PartySettingsEntity.builder()
                .hostWanted(wanted).hostBlocked(blocked).build(), java.util.Optional.ofNullable(tonight)));
        return engine.process("dashboard", Set.of("songTableBody"), context);
    }

    @Test
    @DisplayName("a song asked for in another version too names it for the DJ; nobody asked: no such line")
    void shouldNameTheOtherVersions() {
        SongRequestEntity song = accepted(1, "Skaner - Lato w Kołobrzegu");
        song.setOtherVersions("Skaner - Lato w Kołobrzegu (DJ <b> Remix)\nSkaner - Lato w Kołobrzegu");

        assertThat(render(List.of(song), PL)).contains("s2p-other-version", "Inne wersje: DJ &lt;b&gt; Remix · oryginał</span>",
                "title=\"Proszono też o: Skaner - Lato w Kołobrzegu (DJ &lt;b&gt; Remix) · Skaner - Lato w Kołobrzegu. Głosy liczą się razem\"");
        assertThat(render(List.of(song), Locale.ENGLISH)).contains("Other versions: DJ &lt;b&gt; Remix · original</span>");
        song.setOtherVersions("Skaner - Lato w Kołobrzegu (Live)");
        assertThat(render(List.of(song), PL)).contains("Inna wersja: Live</span>");
        assertThat(render(List.of(accepted(2, "Wilki - Baśka")), PL)).doesNotContain("s2p-other-version");
    }

    @Test
    @DisplayName("the rows say how many of them the next night takes off the queue; none: nothing said")
    void shouldCountWhatTheNextNightTakes() {
        SongRequestEntity tonight = accepted(9, "Alpha");
        tonight.setRequestedAt(java.time.Instant.now());

        assertThat(render(List.of(tonight), PL)).doesNotContain("data-clearing");
        assertThat(render(List.of(accepted(1, "Alpha"), tonight), PL)).contains("data-clearing=\"1 prośba zniknie dziś w nocy i trafi do historii.\"");
        assertThat(render(java.util.stream.IntStream.range(0, 22).mapToObj(i -> accepted(i, "Alpha")).toList(), PL))
                .contains("data-clearing=\"22 prośby znikną dziś w nocy i trafią do historii.\"");
        assertThat(render(java.util.stream.IntStream.range(0, 12).mapToObj(i -> accepted(i, "Alpha")).toList(), PL))
                .contains("data-clearing=\"12 próśb zniknie dziś w nocy i trafi do historii.\"");
        assertThat(render(List.of(accepted(1, "Alpha"), accepted(2, "Beta")), Locale.ENGLISH))
                .contains("data-clearing=\"2 requests will leave the queue tonight and go to the history.\"");
    }

    @Test
    @DisplayName("more wait than the table shows: how many in all, and all of them counted for the night")
    void shouldSayHowManyWait_whereTheQueueHasMoreThanItShows() {
        List<SongRequestEntity> full = java.util.stream.IntStream.range(0, 430).mapToObj(i -> accepted(i, "Alpha")).toList();

        assertThat(render(full, PL)).contains("data-over=\"Pokazujemy 400 z 430 próśb: najnowsze i te z największą liczbą głosów.\"",
                "data-waiting=\"430\"", "data-clearing=\"430 próśb zniknie dziś w nocy i trafi do historii.\"");
        assertThat(render(full, Locale.ENGLISH)).contains("data-over=\"Showing 400 of 430 requests: the newest and the most voted.\"");
        assertThat(render(full.subList(0, 400), PL)).doesNotContain("data-over", "data-waiting");
    }

    @Test
    @DisplayName("the rows say what the last night took off the queue, and its day for \"↩ Przywróć\"; also with nothing waiting")
    void shouldSayWhatTheLastNightTook() {
        assertThat(render(List.of(), PL)).doesNotContain("data-cleared");
        java.time.Instant night = java.time.LocalDate.now(com.scan2play.util.Times.DISPLAY_ZONE).atTime(4, 40)
                .atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant();
        String day = com.scan2play.util.Times.day(night);
        clearedNight = new com.scan2play.service.DjService.ClearedNight(night, 152);

        assertThat(render(List.of(), PL)).contains("data-cleared=\"W nocy " + day + " zniknęły z kolejki 152 prośby.\"",
                "data-cleared-day=\"" + com.scan2play.util.Times.dayKey(night) + "\"");
        assertThat(render(List.of(), Locale.ENGLISH)).contains("data-cleared=\"On the night of " + day + ", 152 requests left the queue.\"");
        clearedNight = new com.scan2play.service.DjService.ClearedNight(night, 1);
        assertThat(render(List.of(), PL)).contains("zniknęła z kolejki 1 prośba.");
        clearedNight = new com.scan2play.service.DjService.ClearedNight(night, 89);
        assertThat(render(List.of(), PL)).contains("zniknęło z kolejki 89 próśb.");
    }

    @Test
    @DisplayName("V29: a song on the hosts' \"koniecznie zagrać\" list is marked ⭐ in the queue")
    void shouldMarkTheSongsTheHostsWant() {
        String html = render(List.of(accepted(1, "Golec uOrkiestra - Hej sokoły"), accepted(2, "Beta")), PL,
                "Hej sokoly");

        assertThat(html).containsOnlyOnce("s2p-host-wanted").contains("⭐ Życzenie gospodarzy").doesNotContain("??");
        assertThat(html.indexOf("s2p-host-wanted")).isLessThan(html.indexOf(">Beta<"));
        assertThat(render(List.of(accepted(1, "Hej sokoły")), PL)).as("no list, no mark").doesNotContain("s2p-host-wanted");
    }

    @Test
    @DisplayName("V44: a song the DJ added is marked 🎧, with no guest's words; one on the hosts' \"nie grać\" is marked 🚫, not left out")
    void shouldMarkTheSongsTheDjAdded_andTheHostsDoNotWant() {
        SongRequestEntity added = accepted(1, "Kult - Arahja");
        added.setAddedByDj(true);
        added.setDjComment(null);
        String html = render(List.of(added, accepted(2, "Beta")), PL, null, "Kult", null);

        assertThat(html).containsOnlyOnce("s2p-added-by-dj").contains(">🎧 Dodana przez DJ-a<")
                .containsOnlyOnce("s2p-host-blocked").contains(">🚫 Gospodarze: nie grać<").doesNotContain("??");
        String first = html.substring(html.indexOf("data-song-id=\"1\""), html.indexOf("data-song-id=\"2\""));
        assertThat(first).contains("s2p-added-by-dj", "s2p-host-blocked", "/dj/dashboard/play").doesNotContain("guest-text");
        assertThat(render(List.of(accepted(1, "Kult - Arahja")), PL)).as("no list, no mark; a guest's song, no 🎧")
                .doesNotContain("s2p-host-blocked", "s2p-added-by-dj");
    }

    @Test
    @DisplayName("tonight's event's lists work beside the party's: its own word counts where they disagree, \"nie grać\" before ★")
    void shouldMarkTheSongsByTonightsEvent() {
        var tonight = new com.scan2play.service.EventPlanService.Tonight(7L, "Wesele", java.time.LocalDate.of(2027, 6, 12), List.of(),
                "Boys", "Akcent - Przekorny los", List.of("sanah - Szampan", "Boys - Jesteś szalona"));
        String html = render(List.of(accepted(1, "Akcent - Przekorny los"), accepted(2, "Sanah - Szampan (Live)"),
                accepted(3, "Boys - Jesteś szalona"), accepted(4, "Akcent - Gwiazda")), PL, null, "Akcent", tonight);

        java.util.function.IntFunction<String> row = i -> html.substring(html.indexOf("data-song-id=\"" + i + "\""),
                i == 4 ? html.length() : html.indexOf("data-song-id=\"" + (i + 1) + "\""));
        assertThat(row.apply(1)).as("the party's list says no, the event's hosts want it").contains("s2p-host-wanted")
                .doesNotContain("s2p-host-blocked");
        assertThat(row.apply(2)).as("the DJ's ★, another version of the song").contains(">★ Wybrana<").doesNotContain("s2p-host-");
        assertThat(row.apply(3)).as("picked, but the hosts do not want it").contains("s2p-host-blocked").doesNotContain("★");
        assertThat(row.apply(4)).as("the party's list goes on").contains("s2p-host-blocked");
        assertThat(html).doesNotContain("??");
    }

    @Test
    @DisplayName("V28: the song's number in the first column (sortable, the search finds it), \"💸\" counts a tip, \"−1\" takes one back")
    void shouldShowTheSongsNumberAndItsTips() {
        SongRequestEntity tipped = accepted(1, "Alpha");
        tipped.setRequestNumber(27);
        tipped.setTips(2);
        SongRequestEntity plain = accepted(2, "Beta");
        plain.setRequestNumber(28);
        String html = render(List.of(tipped, plain, accepted(3, "Before V28")), PL).replaceAll("\\s+", " ");

        assertThat(html).containsPattern("<tr[^>]*data-song-id=\"1\"[^>]*data-song-number=\"27\"");
        assertThat(html).contains("<td class=\"text-nowrap s2p-number-cell\" data-sort-value=\"number\" data-val=\"27\">#27</td>");
        assertThat(html.indexOf(">#27</td>")).isLessThan(html.indexOf(">Alpha<"));
        assertThat(html).contains("<form action=\"/dj/dashboard/tip-count\" method=\"post\" class=\"m-0\">",
                "title=\"Przyszła wpłata z #27 w tytule? Policz napiwek\">💸 2</button>", "<input type=\"hidden\" name=\"add\" value=\"false\" />",
                "title=\"Przyszła wpłata z #28 w tytule? Policz napiwek\">💸</button>");
        // "−1" in every numbered row, so the first tip moves nothing — usable only where there are tips, hidden elsewhere
        assertThat(html.split("name=\"add\" value=\"false\"", -1)).hasSize(3);
        assertThat(html).containsOnlyOnce("class=\"m-0 invisible\"").containsOnlyOnce("aria-hidden=\"true\" disabled=\"disabled\">−1</button>");
        assertThat(html.indexOf("data-song-id=\"2\"")).isLessThan(html.indexOf("class=\"m-0 invisible\""));
        String beforeV28 = html.substring(html.indexOf("data-song-id=\"3\""));
        assertThat(beforeV28).as("no number, no tips").doesNotContain("tip-count", ">#")
                .contains("<td class=\"text-nowrap s2p-number-cell\" data-sort-value=\"number\"></td>");
        assertThat(html).doesNotContain("??");
    }

    @Test
    @DisplayName("the polled tbody keeps its id, and every row its id and song name")
    void shouldKeepTheHooksOfTheScripts() {
        String html = render(List.of(accepted(1, "Alpha")), Locale.ENGLISH);

        assertThat(html).contains("id=\"song-list\"").doesNotContain("data-playback-mode");
        assertThat(html).containsPattern("<tr[^>]*data-song-id=\"1\"[^>]*data-song-name=\"Alpha\"");
    }

    @Test
    @DisplayName("every row carries its song name for the search box; a \"nothing matches\" row is there, hidden")
    void shouldMarkRowsForTheSearch() {
        String html = render(List.of(accepted(1, "Alpha"), accepted(2, "Żółć")), Locale.ENGLISH);

        assertThat(html).contains("data-song-name=\"Alpha\"", "data-song-name=\"Żółć\"");
        assertThat(html).containsPattern("<tr data-nomatch[^>]*class=\"d-none\"");
        assertThat(html).contains("Nothing matches.");
    }

    @Test
    @DisplayName("a song name is never rendered as HTML, not even inside an attribute (it comes from guests)")
    void shouldEscapeTheSongName() {
        String html = render(List.of(accepted(1, "\"><script>alert(1)</script>")), Locale.ENGLISH);

        assertThat(html).doesNotContain("<script>alert(1)</script>");
        assertThat(html).contains("&lt;script&gt;");
    }

    @Test
    @DisplayName("an empty queue says so, and has no song rows for the search to work on")
    void shouldRenderAnEmptyQueue() {
        String html = render(List.of(), Locale.ENGLISH);

        assertThat(html).contains("No pending requests.");
        assertThat(html).doesNotContain("data-song-id");
    }

    /** The song's "🔍" link: YouTube's search results in a new tab, for the DJ to look at a song they do not know (no player). */
    @Test
    @DisplayName("a row's link opens the song on YouTube's search results, in a new tab; nothing on the page plays it")
    void shouldLinkToTheSearchResults() {
        String html = render(List.of(accepted(1, "Alpha")), Locale.ENGLISH);

        String alpha = html.substring(html.indexOf("data-song-id=\"1\""), html.indexOf("</tr>", html.indexOf("data-song-id=\"1\"")));
        assertThat(alpha).contains("href=\"https://www.youtube.com/results?search_query=Alpha\"", "target=\"_blank\"",
                "rel=\"noopener noreferrer\"", "Preview");
        assertThat(alpha).doesNotContain("data-video-id", "youtube-preview", "▶ YOUTUBE");
    }

    @Test
    @DisplayName("each row has its votes, sortable as a number; a song of more than one guest stands out")
    void shouldShowTheVotes() {
        SongRequestEntity wanted = accepted(1, "Wanted");
        wanted.setVotes(12);
        String html = render(List.of(wanted, accepted(2, "Alone")), PL);

        assertThat(html).doesNotContain("??");
        String first = html.substring(html.indexOf("data-song-id=\"1\""), html.indexOf("data-song-id=\"2\""));
        assertThat(first).contains("data-sort-value=\"votes\" data-val=\"12\"").containsPattern("text-bg-warning\">12<");
        assertThat(html.substring(html.indexOf("data-song-id=\"2\""))).contains("data-val=\"1\"").containsPattern("text-bg-secondary\">1<");
    }

    @Test
    @DisplayName("the guest's own words under every song — escaped, also when they read like the song's name (the DJ checks the AI); none when missing")
    void shouldShowTheGuestsWords_always() {
        SongRequestEntity shrek = accepted(1, "Smash Mouth - All Star");
        shrek.setGuestText("ta z Shreka <b>na wesele</b>");
        SongRequestEntity same = accepted(2, "Wilki - Baśka");
        same.setGuestText("wilki baśka");
        String html = render(List.of(shrek, same, accepted(3, "Without words")), PL);

        assertThat(html).contains("Gość: „ta z Shreka &lt;b&gt;na wesele&lt;/b&gt;”", "Gość: „wilki baśka”");
        assertThat(html.split("guest-text", -1)).as("the two rows with words have the line, the one without none").hasSize(3);
    }

    @Test
    @DisplayName("\"⚠ Sprawdź\" on a song with none of the guest's words (maybe another song); none on a song that has one, none without words")
    void shouldMarkASongWithNoneOfTheGuestsWords() {
        SongRequestEntity other = accepted(1, "Dżem - Sen o Victorii");
        other.setGuestText("orła cień");
        SongRequestEntity same = accepted(2, "Wilki - Baśka");
        same.setGuestText("ta o Baśce");
        String html = render(List.of(other, same, accepted(3, "Without words")), PL);

        assertThat(html).doesNotContain("??");
        String first = html.substring(html.indexOf("data-song-id=\"1\""), html.indexOf("data-song-id=\"2\""));
        assertThat(first).contains(">⚠ Sprawdź<", "title=\"W piosence od AI nie ma żadnego słowa gościa");
        assertThat(html.split("s2p-check-song", -1)).as("only the first row").hasSize(2);
        assertThat(render(List.of(other), Locale.ENGLISH)).contains(">⚠ Check<");
    }

    @Test
    @DisplayName("Polish text of the \"nothing matches\" row, with every message key resolved")
    void shouldRenderInPolish() {
        String html = render(List.of(accepted(1, "Alpha")), PL);

        assertThat(html).contains("Nic nie pasuje.");
        assertThat(html).doesNotContain("??");
    }

    @Test
    @DisplayName("V39: a request the AI did not judge is marked \"bez oceny AI\" — the guests' list and the TV do not show it")
    void shouldMarkARequestTheAiDidNotJudge() {
        SongRequestEntity unchecked = accepted(1, "cokolwiek gość wpisał");
        unchecked.setChecked(false);

        String html = render(List.of(unchecked, accepted(2, "Beta")), PL);

        assertThat(html.split("s2p-request-unchecked", -1)).as("only the first row").hasSize(2);
        assertThat(html).contains(">bez oceny AI<", "lista gości i ekran TV jej nie pokazują").doesNotContain("??");
        assertThat(html.substring(html.indexOf("data-song-id=\"2\""))).doesNotContain("s2p-request-unchecked");
    }

    /**
     * Its tooltip names the Free plan only where the Free plan's limit applies to the party (FreeAiLimit, {@code freeAi} of the page
     * and of every poll): while the plans are off — production now — nothing says "Free", only that the AI was down.
     */
    @Test
    @DisplayName("\"bez oceny AI\": the Free plan in its tooltip only where its limit applies — never while the plans are off")
    void theUncheckedTooltip_namesTheFreePlan_onlyWhereItsLimitApplies() {
        SongRequestEntity unchecked = accepted(1, "cokolwiek gość wpisał");
        unchecked.setChecked(false);
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariable("history", List.of(unchecked));

        String noLimit = engine.process("dashboard", Set.of("songTableBody"), context);
        context.setVariable("freeAi", new com.scan2play.service.FreeAiLimit.Use(0, 0));
        String limitOff = engine.process("dashboard", Set.of("songTableBody"), context);
        context.setVariable("freeAi", new com.scan2play.service.FreeAiLimit.Use(151, 150));
        String free = engine.process("dashboard", Set.of("songTableBody"), context);

        for (String html : List.of(noLimit, limitOff)) {
            assertThat(html).contains("title=\"AI nie działało, gdy przyszła, albo podało inną piosenkę niż wybrana z podpowiedzi:").doesNotContain("Free", "??");
        }
        assertThat(free).contains("title=\"AI jej nie oceniło (nie działało, oceny planu Free na ten wieczór się skończyły albo podało inną piosenkę niż wybrana z podpowiedzi):")
                .doesNotContain("??");
    }

    @Test
    @DisplayName("V38: the guests' dedications under the song, newest last, escaped; \"niesprawdzona\" without the AI, \"+N\" for the rest")
    void shouldShowTheGuestsDedications() {
        SongRequestEntity szampan = accepted(1, "sanah - Szampan");
        szampan.setDedications(5);
        SongRequestEntity plain = accepted(2, "Beta");
        Map<Long, List<SongRequestDedicationEntity>> dedications = Map.of(1L, List.of(
                dedication(1L, "dla Ani na <b>18-stkę</b>", true), dedication(1L, "dla Pana Młodego", false),
                dedication(1L, "od świadków", true)));
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), PL);
        context.setVariable("history", List.of(szampan, plain));
        context.setVariable("dedications", dedications);
        String html = engine.process("dashboard", Set.of("songTableBody"), context);

        assertThat(html).contains("💌 „dla Ani na &lt;b&gt;18-stkę&lt;/b&gt;”", "💌 „dla Pana Młodego”", "💌 „od świadków”",
                ">+2 więcej<").doesNotContain("??");
        assertThat(html.split("s2p-dedication\"", -1)).as("three lines, one each").hasSize(4);
        assertThat(html.split("s2p-dedication-unchecked", -1)).as("the unchecked one marked").hasSize(2);
        assertThat(html.substring(html.indexOf("data-song-id=\"2\""))).doesNotContain("💌");
        assertThat(html.indexOf("dla Ani")).isLessThan(html.indexOf("od świadków"));

        context.setVariable("dedications", null);
        assertThat(engine.process("dashboard", Set.of("songTableBody"), context)).as("no map (a test, an old page): no line, the count only")
                .doesNotContain("s2p-dedication\"", "💌 „").contains(">💌 5<");
    }

    private static SongRequestDedicationEntity dedication(long songId, String text, boolean checked) {
        return SongRequestDedicationEntity.builder().songRequestId(songId).text(text).checked(checked).createdAt(java.time.Instant.now()).build();
    }
}
