package com.scan2play.template;

import com.scan2play.entity.PartySettingsEntity;
import com.scan2play.model.HistoryEntry;
import com.scan2play.model.StaffPermission;
import com.scan2play.service.PartyStaffService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Renders the real history fragment ({@code history.html :: historyTableContent}) with the real message bundles — the
 * DJ pages are behind a login, so this is what catches a broken expression or a missing message key.
 */
class HistoryFragmentTest {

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

    private static HistoryEntry guest(int i, String songName, String decision) {
        return new HistoryEntry((long) i, java.time.LocalDateTime.of(2026, 9, 29, 20, i % 60).atZone(com.scan2play.util.Times.DISPLAY_ZONE).toInstant(), songName,
                "https://www.youtube.com/results?search_query=" + songName.replace(' ', '+'), "Pop", decision, "ok", null);
    }

    private static PartyStaffService.Access staff(StaffPermission... permissions) {
        return new PartyStaffService.Access(new PartySettingsEntity(), false, Set.of(permissions));
    }

    private static String render(List<HistoryEntry> history, boolean hasMore, Locale locale) {
        return render(history, hasMore, false, locale);
    }

    private static String render(List<HistoryEntry> history, boolean hasMore, boolean heading, Locale locale) {
        Context context = new Context(locale);
        context.setVariable("history", history);
        context.setVariable("historyHasMore", hasMore);
        context.setVariable("historyNextLimit", 100);
        if (heading) {
            context.setVariable("historyHeading", true);
        }
        return engine.process("history", Set.of("historyTableContent"), context);
    }

    @Test
    @DisplayName("in the dashboard's History tab the list has a heading of its own, so it is clear what has appeared — with its count, as the queue's \"Kolejka 8\" (the owner, 2026-10-12)")
    void shouldHaveAHeadingInTheTab() {
        String html = render(List.of(guest(1, "Alpha", "played")), false, true, Locale.ENGLISH);

        String heading = html.substring(html.indexOf("<h4"), html.indexOf("</h4>"));
        assertThat(heading).contains(">Party history</span>", "data-list-count", ">1</span>");
        assertThat(html.split("data-list-count", -1)).as("one count").hasSize(2);
        assertThat(render(List.of(guest(1, "Alpha", "played")), false, true, PL)).contains(">Historia imprezy</span>");
    }

    @Test
    @DisplayName("on the standalone page there is no second heading: the page has its own h1")
    void shouldHaveNoHeadingOnTheStandalonePage() {
        String html = render(List.of(guest(1, "Alpha", "played")), false, Locale.ENGLISH);

        assertThat(html).doesNotContain("<h4");
    }

    @Test
    @DisplayName("every row carries its title and decision, for the search box and the Played / Rejected filter")
    void shouldMarkEachRowForTheFilters() {
        String html = render(List.of(guest(1, "Alpha", "played"), guest(2, "Beta", "rejected")), false, Locale.ENGLISH);

        assertThat(html).containsPattern("<tr[^>]*data-song-name=\"Alpha\"[^>]*data-decision=\"played\"");
        assertThat(html).containsPattern("<tr[^>]*data-song-name=\"Beta\"[^>]*data-decision=\"rejected\"");
    }

    @Test
    @DisplayName("the button of the filter in the model (historyFilter) is the lit one, and only that one; no filter lights All")
    void shouldLightTheButtonOfTheFilter() {
        for (String filter : new String[] {"all", "played", "rejected"}) {
            String html = renderWithFilter(filter);

            for (String other : new String[] {"all", "played", "rejected"}) {
                assertThat(html.contains("class=\"btn btn-outline-secondary btn-sm active\" data-list-filter=\"" + other + "\""))
                        .as("%s is lit when the filter is %s", other, filter).isEqualTo(other.equals(filter));
            }
        }
        assertThat(render(List.of(guest(1, "Alpha", "played")), false, Locale.ENGLISH))
                .contains("active\" data-list-filter=\"all\"");
    }

    @Test
    @DisplayName("V44: a song the DJ added is marked 🎧 — no guest's words, no vibe, no AI's comment under it")
    void shouldMarkASongTheDjAdded() {
        HistoryEntry added = new HistoryEntry(1L, Instant.parse("2026-09-29T18:00:00Z"), "Kult - Arahja", null, null, "played", null, null,
                1, null, null, 3, 0, true);

        String html = render(List.of(added, guest(2, "Alpha", "played")), false, PL);
        assertThat(html).containsOnlyOnce("s2p-added-by-dj").contains(">🎧 Dodana przez DJ-a<").doesNotContain("??");
        String first = html.substring(html.indexOf("data-history-id=\"1\""), html.indexOf("data-history-id=\"2\""));
        assertThat(first).doesNotContain("guest-text", "s2p-history-sub", "Klimat:");
    }

    @Test
    @DisplayName("V56: a request sent at the venue's kiosk is marked 🖥, as in the queue")
    void shouldMarkARequestFromTheKiosk() {
        HistoryEntry kiosk = new HistoryEntry(1L, Instant.parse("2026-09-29T18:00:00Z"), "Kult - Arahja", null, "Pop", "played", null,
                "kult arahja", 1, null, null, 3, 0, false, true, false, false);

        String html = render(List.of(kiosk, guest(2, "Alpha", "played")), false, PL);
        assertThat(html).containsOnlyOnce("s2p-via-kiosk").contains(">🖥 kiosk<", "title=\"Wysłana z kiosku\"").doesNotContain("??");
    }

    @Test
    @DisplayName("the vibe the AI judged by is the decision's title — \"Dowolny\" / \"Any\" for no genre, never the raw ANY; no column \"Klimat\" (the same in every row, the review of 2026-10-10)")
    void shouldNameTheVibeInTheDecisionsTitle() {
        HistoryEntry any = new HistoryEntry(1L, Instant.parse("2026-09-29T18:00:00Z"), "Song", null, "ANY", "played", null, null);

        assertThat(render(List.of(any), false, PL)).contains("title=\"Klimat: Dowolny\"").doesNotContain(">Klimat<", ">Dowolny<", "ANY", ">Vibe<");
        assertThat(render(List.of(any), false, Locale.ENGLISH)).contains("title=\"Vibe: Any\"").doesNotContain("ANY");
        assertThat(render(List.of(guest(1, "Alpha", "played")), false, PL)).as("a genre as it was saved").contains("title=\"Klimat: Pop\"");
    }

    @Test
    @DisplayName("on a wide screen one line under the song: the guest's words · the AI's comment (either alone when the other is missing, none without both), the whole of it in its title; the columns end with \"Decyzja\"")
    void shouldPutTheGuestsWordsAndTheCommentUnderTheSong() {
        Instant at = Instant.parse("2026-09-29T18:00:00Z");
        String html = render(List.of(new HistoryEntry(1L, at, "Both", null, "Pop", "played", "Hit na parkiet!", "orła cień", 1),
                new HistoryEntry(2L, at, "Words", null, "Pop", "played", null, "bravo", 1),
                new HistoryEntry(3L, at, "None", null, "Pop", "played", null, null, 1)), false, PL);

        assertThat(html).contains("title=\"Gość: „orła cień” · AI: Hit na parkiet!\">Gość: „orła cień” · AI: Hit na parkiet!<", ">Gość: „bravo”<");
        assertThat(html.split("s2p-history-sub", -1)).as("no line without the words and the comment").hasSize(3);
        assertThat(html).contains(">Decyzja<").doesNotContain("Werdykt AI", "Komentarz AI");
    }

    @Test
    @DisplayName("\"Wyczyść historię\" posts to its own endpoint and asks first (what goes, that the AI forgets); none with nothing to clear")
    void shouldOfferToClearTheHistory_onlyWhenThereIsOne() {
        String html = render(List.of(guest(1, "Alpha", "played")), false, PL);

        assertThat(html).containsPattern("<form action=\"/dj/dashboard/clear-history\" method=\"post\"[^>]*data-confirm=\"[^\"]*na zawsze[^\"]*AI zapomni");
        assertThat(html).contains("id=\"clearHistoryBtn\"", ">Wyczyść historię<");
        assertThat(render(List.of(guest(1, "Alpha", "played")), false, Locale.ENGLISH)).contains(">Clear the history<", "for good");
        assertThat(render(List.of(), false, PL)).doesNotContain("clear-history", "clearHistoryBtn");
    }

    @Test
    @DisplayName("↩ Przywróć and ✓ Przyjmij: the DJ's, and of the staff only for whom may work the queue")
    void theButtonsPuttingARequestIntoTheQueue_areOnlyForWhomMayWorkIt() {
        List<HistoryEntry> history = List.of(guest(1, "Played", "played"), guest(2, "Rejected by the AI", "rejected"));
        Context context = new Context(PL);
        context.setVariable("history", history);
        context.setVariable("historyHasMore", false);
        context.setVariable("historyNextLimit", 100);

        assertThat(engine.process("history", Set.of("historyTableContent"), context)).as("the DJ").contains("↩ Przywróć", "✓ Przyjmij");
        context.setVariable("access", staff(StaffPermission.HISTORY, StaffPermission.QUEUE));
        assertThat(engine.process("history", Set.of("historyTableContent"), context)).contains("↩ Przywróć", "✓ Przyjmij");
        context.setVariable("access", staff(StaffPermission.HISTORY));
        assertThat(engine.process("history", Set.of("historyTableContent"), context))
                .contains("Rejected by the AI").doesNotContain("↩ Przywróć", "✓ Przyjmij", "/dj/dashboard/restore");
    }

    @Test
    @DisplayName("V28: the song's number in the history's first column; no \"💸\" there — the tips are counted in the queue")
    void shouldShowTheSongsNumber_withoutTips() {
        HistoryEntry played = new HistoryEntry(1L, Instant.parse("2026-09-29T18:00:00Z"), "Played", null, "ANY", "played", null,
                null, 1, null, null, 27, 1);
        HistoryEntry rejected = guest(2, "Rejected by the AI", "rejected");
        String html = render(List.of(played, rejected), false, PL).replaceAll("\\s+", " ");

        assertThat(html).containsPattern("<tr[^>]*data-song-number=\"27\"")
                .contains("<th data-sort=\"number\" class=\"text-nowrap\">ID</th>",
                        "<td class=\"text-nowrap s2p-number-cell\" data-sort-value=\"number\" data-val=\"27\">#27</td>")
                .doesNotContain("tip-count", "💸");
    }

    @Test
    @DisplayName("\"Podsumowanie wieczoru\" opens in a new tab beside \"Wyczyść historię\", whose question says the summary keeps the songs")
    void shouldOfferTheEveningSummary_beforeTheHistoryIsCleared() {
        String html = render(List.of(guest(1, "Alpha", "played")), false, PL);

        assertThat(html).contains("href=\"/dj/summary\" target=\"_blank\" rel=\"noopener\" id=\"summaryLink\"", ">Podsumowanie wieczoru<",
                "Podsumowanie wieczoru zachowa ich piosenki (bez słów gości).");
        assertThat(html.indexOf("id=\"summaryLink\"")).isLessThan(html.indexOf("id=\"clearHistoryBtn\""));
        assertThat(render(List.of(), false, PL)).doesNotContain("summaryLink");
    }

    @Test
    @DisplayName("a filter with nothing in it (\"Zagrane\" before a song played) keeps the summary and \"Wyczyść historię\" while the party has history")
    void anEmptyFilter_keepsTheSummaryAndTheClearing_whileThePartyHasHistory() {
        Context context = new Context(PL);
        context.setVariable("history", List.of());
        context.setVariable("historyHasMore", false);
        context.setVariable("historyAny", true);
        context.setVariable("activeFilter", "played");
        String html = engine.process("history", Set.of("historyTableContent"), context);
        assertThat(html).contains("id=\"summaryLink\"", "id=\"clearHistoryBtn\"", ">Brak historii.<");

        context.setVariable("historyAny", false);
        assertThat(engine.process("history", Set.of("historyTableContent"), context)).doesNotContain("summaryLink", "clearHistoryBtn");
    }

    private static String renderWithFilter(String filter) {
        Context context = new Context(Locale.ENGLISH);
        context.setVariable("history", List.of(guest(1, "Alpha", "played")));
        context.setVariable("historyHasMore", false);
        context.setVariable("historyNextLimit", 100);
        context.setVariable("historyFilter", filter);
        return engine.process("history", Set.of("historyTableContent"), context);
    }

    @Test
    @DisplayName("a song shows its style (in the decision's title since 2026-10-10), and the \"Preview\" link to YouTube's search results — no energy rating")
    void shouldRenderASong() {
        String html = render(List.of(guest(1, "Alpha Beta", "played")), false, Locale.ENGLISH);

        assertThat(html).contains("title=\"Vibe: Pop\"").doesNotContain("7/10", "data-sort=\"energy\"");
        assertThat(html).contains("href=\"https://www.youtube.com/results?search_query=Alpha+Beta\"", ">Preview<");
        assertThat(html).doesNotContain(">LINK<", "🎶");
    }

    @Test
    @DisplayName("a song without a link has no \"Preview\", never \"null\"")
    void shouldLeaveOutWhatIsMissing() {
        HistoryEntry bare = new HistoryEntry(1L, java.time.Instant.parse("2026-09-29T18:00:00Z"), "Song", null, "Pop", "rejected",
                null, null);
        String html = render(List.of(bare), false, Locale.ENGLISH);

        assertThat(html).doesNotContain(">Preview<", "badge-energy", ">null<");
    }

    @Test
    @DisplayName("a song shows the guest's own words under it, also when they read like the song's name; none when missing")
    void shouldShowTheGuestsWords() {
        HistoryEntry shrek = new HistoryEntry(1L, java.time.Instant.parse("2026-09-29T18:00:00Z"), "Smash Mouth - All Star",
                null, "Pop", "rejected", "no", "the one from Shrek");
        HistoryEntry same = new HistoryEntry(2L, java.time.Instant.parse("2026-09-29T18:01:00Z"), "Wilki - Baśka",
                null, "Pop", "played", "ok", "wilki baska");
        String html = render(List.of(shrek, same, guest(3, "Without words", "played")), false, Locale.ENGLISH);

        assertThat(html).contains("Guest: “the one from Shrek”", "Guest: “wilki baska”");
        assertThat(html.split("guest-text", -1)).as("the two rows with words have the line, the one without none").hasSize(3);
    }

    @Test
    @DisplayName("\"⚠ Sprawdź\" on a song with none of the guest's words (maybe another song); none on a song that has one")
    void shouldMarkASongWithNoneOfTheGuestsWords() {
        HistoryEntry other = new HistoryEntry(1L, java.time.Instant.parse("2026-09-29T18:00:00Z"), "Dżem - Sen o Victorii",
                null, "Pop", "played", "ok", "orła cień");
        HistoryEntry same = new HistoryEntry(2L, java.time.Instant.parse("2026-09-29T18:01:00Z"), "Wilki - Baśka",
                null, "Pop", "played", "ok", "ta o Baśce");
        String html = render(List.of(other, same), false, Locale.forLanguageTag("pl"));

        assertThat(html).doesNotContain("??");
        String row = html.substring(html.indexOf("data-song-name=\"Dżem - Sen o Victorii\""));
        assertThat(row.substring(0, row.indexOf("</tr>"))).contains(">⚠ Sprawdź<");
        assertThat(html.split("s2p-check-song", -1)).as("only the first row").hasSize(2);
    }

    @Test
    @DisplayName("a song shows its votes (the history sorted by them is the party's ranking); one guest's is a grey 1")
    void shouldShowTheVotes() {
        HistoryEntry wanted = new HistoryEntry(1L, java.time.Instant.parse("2026-09-29T18:00:00Z"), "Wanted",
                null, "Pop", "played", "ok", null, 12);
        String html = render(List.of(wanted, guest(2, "Intro", "played")), false, Locale.ENGLISH);

        assertThat(html).contains("<th data-sort=\"votes\" data-sort-first=\"desc\"", ">Votes<");
        assertThat(html).contains("data-sort-value=\"votes\" data-val=\"12\"").containsPattern("text-bg-warning\">12<");
        String intro = html.substring(html.indexOf("data-song-name=\"Intro\""));
        assertThat(intro.substring(0, intro.indexOf("</tr>"))).contains("data-val=\"1\"", "badge text-bg-secondary\">1<").doesNotContain("text-bg-warning");
    }

    @Test
    @DisplayName("a request the DJ skipped or marked played has \"↩ Przywróć\" (back to the queue), one the AI rejected \"✓ Przyjmij\"; one cleared with the queue has neither")
    void shouldOfferToRestoreWhatTheDjSkippedOrPlayed() {
        java.time.Instant at = java.time.Instant.parse("2026-09-29T18:00:00Z");
        HistoryEntry skipped = new HistoryEntry(41L, at, "Skipped", null, "Pop", "rejected", "Klasyk wesel!", null, 2, at, null);
        HistoryEntry byTheAi = new HistoryEntry(42L, at, "ByTheAi", null, "Pop", "rejected", "Not tonight", null, 1);
        HistoryEntry cleared = new HistoryEntry(44L, at, "Cleared", null, "Pop", "rejected", "Hit na parkiet!", null, 1, null, at);
        String html = render(List.of(skipped, byTheAi, guest(43, "Played", "played"), cleared), false, Locale.forLanguageTag("pl"));

        assertThat(html.split("action=\"/dj/dashboard/restore\"", -1)).as("three forms: the skip's, the played one's and the rejected one's").hasSize(4);
        String row = html.substring(html.indexOf("data-song-name=\"Skipped\""));
        assertThat(row.substring(0, row.indexOf("</tr>"))).contains("action=\"/dj/dashboard/restore\"",
                "name=\"id\" value=\"41\"", "↩ Przywróć", "title=\"Z powrotem do kolejki, razem z głosami gości\"",
                ">Pominięte<", "title=\"⏭ Pominięta przez DJ-a — przez 2 godziny", "Klasyk wesel!");
        // "Zagrane" by mistake (the owner, 2026-10-10): back to the queue at any time, it then no longer counts as played
        String playedRow = html.substring(html.indexOf("data-song-name=\"Played\""));
        assertThat(playedRow.substring(0, playedRow.indexOf("</tr>"))).contains("action=\"/dj/dashboard/restore\"",
                "name=\"id\" value=\"43\"", "↩ Przywróć", ">ZAGRANE<");
        String aiRow = html.substring(html.indexOf("data-song-name=\"ByTheAi\""));
        assertThat(aiRow.substring(0, aiRow.indexOf("</tr>"))).as("rejected by the AI, not skipped").doesNotContain("Pominięta")
                .contains("status-rejected", ">ODRZUCONE<", "✖", "name=\"id\" value=\"42\"", "s2p-accept", "✓ Przyjmij",
                        "title=\"Do kolejki mimo decyzji AI").doesNotContain("↩ Przywróć");
        // the AI took it, the DJ skipped it (the owner, 2026-10-07): "skipped" in place of the verdict, not "rejected", not a ✖
        assertThat(row.substring(0, row.indexOf("</tr>"))).contains("status-skipped")
                .doesNotContain("status-rejected", "✖", "ZAAKCEPTOWANE", "s2p-accept")
                .contains("aria-hidden=\"true\">ODRZUCONE<");   // a hidden copy, for the word's width
        // cleared with the whole queue (V25): said in the page's language, the AI's comment kept, no way back to the queue
        String clearedRow = html.substring(html.indexOf("data-song-name=\"Cleared\""));
        assertThat(clearedRow.substring(0, clearedRow.indexOf("</tr>"))).contains("status-skipped", ">Wyczyszczone<", "title=\"🧹 Wyczyszczona przez DJ-a",
                "Hit na parkiet!").doesNotContain("restore", "Pominięta", "Cleared by the DJ", "✖");
    }

    @Test
    @DisplayName("a request the app's own cleanup cleared says so, under the word and in the title; the DJ is not named")
    void shouldSayWhenTheAppClearedIt() {
        java.time.Instant at = java.time.Instant.parse("2026-09-29T18:00:00Z");
        HistoryEntry byTheApp = new HistoryEntry(45L, at, "Old", null, "Pop", "rejected", "Hit!", null, 3, null, at, 7, 0, false, false,
                false, true);
        HistoryEntry byTheDj = new HistoryEntry(46L, at, "Cleared", null, "Pop", "rejected", "Hit!", null, 1, null, at);
        String html = render(List.of(byTheApp, byTheDj), false, Locale.forLanguageTag("pl"));

        String old = html.substring(html.indexOf("data-song-name=\"Old\""), html.indexOf("data-song-name=\"Cleared\""));
        assertThat(old).contains("status-skipped", ">Wyczyszczone<", ">automatycznie<", "title=\"⌛ Wyczyszczona automatycznie", ">⌛<",
                        "action=\"/dj/dashboard/restore\"", "↩ Przywróć", "text-secondary\">automatycznie<").doesNotContain("przez DJ-a", "🧹");
        assertThat(html.substring(html.indexOf("data-song-name=\"Cleared\""))).as("the DJ meant it").contains("przez DJ-a", ">🧹<")
                .doesNotContain("text-secondary\">automatycznie<", "Wyczyszczona automatycznie", "restore");
        assertThat(render(List.of(byTheDj), false, Locale.forLanguageTag("pl"))).as("no room kept for a word nobody sees")
                .doesNotContain("automatycznie");
    }

    @Test
    @DisplayName("a song name is never rendered as HTML, not even inside an attribute (it comes from guests)")
    void shouldEscapeTheTitle() {
        String html = render(List.of(guest(1, "\"><script>alert(1)</script>", "played")), false, Locale.ENGLISH);

        assertThat(html).doesNotContain("<script>alert(1)</script>");
        assertThat(html).contains("&lt;script&gt;");
    }

    @Test
    @DisplayName("the time of a row is the moment of the event, shown in Polish time; data-val, for sorting, is the same moment in UTC")
    void shouldShowTheTimeOfTheEvent() {
        String html = render(List.of(guest(5, "Alpha", "played")), false, Locale.ENGLISH);

        assertThat(html).contains("29.09.2026 20:05:00");   // 20:05 in Warsaw (summer time, UTC+2)
        assertThat(html).contains("data-val=\"2026-09-29T18:05:00.000Z\"");
    }

    @Test
    @DisplayName("the list has a search box, the three filter buttons (All chosen at first, then Played, Rejected), a count and a scroll box")
    void shouldHaveTheListTools() {
        String html = render(List.of(guest(1, "Alpha", "played")), false, Locale.ENGLISH);

        assertThat(html).contains("data-list", "data-list-search", "data-list-count", "data-nomatch", "list-scroll");
        assertThat(html).containsPattern("class=\"btn btn-outline-secondary btn-sm active\"[^>]*data-list-filter=\"all\"");
        assertThat(html).contains("data-list-filter=\"played\"", "data-list-filter=\"rejected\"");
        assertThat(html).contains(">All<", ">Played<", ">Rejected<", "placeholder=\"Search");
        assertThat(html.split("data-list-filter=", -1)).hasSize(4);             // exactly three buttons
        assertThat(html.indexOf("data-list-filter=\"all\"")).isLessThan(html.indexOf("data-list-filter=\"played\""));
        assertThat(html.indexOf("data-list-filter=\"played\"")).isLessThan(html.indexOf("data-list-filter=\"rejected\""));
    }

    @Test
    @DisplayName("the count is the number of rows, with a \"+\" (also in data-suffix) when older entries exist")
    void shouldShowTheCount() {
        List<HistoryEntry> fifty = IntStream.range(0, 50).mapToObj(i -> guest(i, "Song " + i, "played")).toList();

        String more = render(fifty, true, Locale.ENGLISH);
        String all = render(fifty.subList(0, 12), false, Locale.ENGLISH);

        assertThat(more).containsPattern("data-list-count[^>]*data-suffix=\"\\+\"[^>]*>50\\+<");
        assertThat(all).containsPattern("data-list-count[^>]*>12<");
        assertThat(all).doesNotContain("data-suffix=\"+\"");   // no suffix at all: the script reads a missing one as empty
    }

    @Test
    @DisplayName("\"Show more\" is there only when older entries exist, and carries the limit to ask for")
    void shouldOfferShowMoreOnlyWhenThereAreOlderEntries() {
        List<HistoryEntry> history = List.of(guest(1, "Alpha", "played"));

        String with = render(history, true, Locale.ENGLISH);
        String without = render(history, false, Locale.ENGLISH);

        assertThat(with).containsPattern("data-history-more[^>]*data-limit=\"100\"[^>]*>Show more<");
        assertThat(without).doesNotContain("data-history-more");
    }

    @Test
    @DisplayName("an empty history says so; the tools are still there and the \"nothing matches\" row is hidden")
    void shouldRenderAnEmptyHistory() {
        String html = render(List.of(), false, Locale.ENGLISH);

        assertThat(html).contains("History is empty.");
        assertThat(html).containsPattern("<tr data-nomatch[^>]*class=\"d-none\"");
    }

    @Test
    @DisplayName("Polish texts of the tools and of the link, with every message key resolved")
    void shouldRenderInPolish() {
        String html = render(List.of(guest(1, "Alpha", "played"), guest(2, "Utwór", "rejected")), true, PL);

        assertThat(html).contains(">Wszystkie<", ">Zagrane<", ">Odrzucone<", ">Pokaż więcej<",
                "placeholder=\"Szukaj…\"");
        assertThat(html).contains("Nic nie pasuje.", ">Podejrzyj<");
        assertThat(html).doesNotContain("??");
    }

    @Test
    @DisplayName("a day with more than one request the app cleared has \"↩ Przywróć wszystkie (34)\" in its heading, asking first; not for the staff who may not work the queue")
    void shouldOfferToRestoreAllOfADay() {
        java.time.Instant at = java.time.Instant.parse("2026-09-29T02:40:00Z");
        HistoryEntry cleared = new HistoryEntry(45L, at, "Old", null, "Pop", "rejected", "Hit!", null, 3, null, at, 7, 0, false, false, false, true);
        java.util.function.BiFunction<Long, Object, String> page = (count, access) -> {
            Context context = new Context(PL);
            context.setVariable("history", List.of(cleared));
            context.setVariable("historyHasMore", false);
            context.setVariable("historyCleared", java.util.Map.of("2026-09-29", count));
            context.setVariable("partyCode", "ABC12");
            context.setVariable("access", access);
            return engine.process("history", Set.of("historyTableContent"), context);
        };

        String html = page.apply(34L, null);
        String heading = html.substring(html.indexOf("data-day-heading"), html.indexOf("data-song-name"));
        assertThat(heading).contains("action=\"/dj/dashboard/restore-day\"", "name=\"day\" value=\"2026-09-29\"", "value=\"ABC12\"",
                "↩ Przywróć wszystkie (34)", "data-confirm=\"Przywrócić do kolejki wszystkie prośby wyczyszczone automatycznie "
                        + com.scan2play.util.Times.day(at) + " (34)?");
        assertThat(page.apply(1L, null)).as("one: its own button is enough").doesNotContain("restore-day").contains("↩ Przywróć<");
        assertThat(page.apply(34L, new com.scan2play.service.PartyStaffService.Access(null, false,
                java.util.EnumSet.of(com.scan2play.model.StaffPermission.HISTORY)))).doesNotContain("restore-day", "↩ Przywróć");
    }
}
