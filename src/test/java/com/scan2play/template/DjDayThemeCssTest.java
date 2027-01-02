package com.scan2play.template;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The day theme of the DJ's panel ({@code dj-day.css}, switched by {@code dj-theme.js}): its colours are tokens, as app.css's
 * (AppCssColoursTest) — written only in its first block, which sets app.css's own tokens again (and one of its own) — and the panel
 * reads at WCAG AA on the cream: the texts on the page and the card, cyan as text, the action's ink on its fill, the statuses; a
 * field's edge and a focus ring at 3 : 1. Every DJ page loads it after app.css. What the templates make of the tokens is read in the
 * browser (scenarios day-theme-reads-*, day-theme-states).
 */
class DjDayThemeCssTest {

    private static final Pattern COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern COLOUR = Pattern.compile("#[0-9a-fA-F]{3,8}\\b|rgba?\\([^)]*\\)|hsla?\\([^)]*\\)");
    private static final Pattern ROOT = Pattern.compile(":root\\s*\\{([^}]*)}");
    private static final Pattern DAY = Pattern.compile("html\\[data-s2p-theme=\"day\"]\\s*\\{([^}]*)}");
    /** The classic theme's thumbnail in the settings: the guests' page as they see it, at night's values. */
    private static final Pattern CLASSIC = Pattern.compile(
            "html\\[data-s2p-theme=\"day\"]\\s+\\.s2p-theme-thumb\\[data-guest-theme=\"CLASSIC\"]\\s*\\{([^}]*)}");
    private static final Pattern DECLARATION = Pattern.compile("([-a-zA-Z0-9]+)\\s*:\\s*([^;]+);");
    /**
     * The day's own: the amber outline of "Zakończ imprezę" (at night Bootstrap's yellow, too light on the cream), and the action's
     * colour as text, which app.css writes var(--s2p-action-text, var(--s2p-action)) and leaves unset.
     */
    private static final Set<String> OWN = Set.of("--s2p-warning-edge", "--s2p-action-text");
    /** Every background a field or a focus ring stands on by day. */
    private static final List<String> BACKGROUNDS = List.of("--s2p-bg", "--s2p-bg-card", "--s2p-bg-row", "--s2p-bg-input",
            "--s2p-bg-elevated", "--s2p-bg-hover");
    /** A rule of a CSS file: its selectors and its declarations (none of our files nests rules but in @media, read on its own). */
    private static final Pattern RULE = Pattern.compile("([^{}]+)\\{([^{}]*)}");

    private static String css(String path) throws IOException {
        return COMMENT.matcher(new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8)).replaceAll("");
    }

    private static Map<String, String> declarations(String body) {
        Map<String, String> found = new LinkedHashMap<>();
        Matcher d = DECLARATION.matcher(body);
        while (d.find()) {
            found.put(d.group(1), d.group(2).trim());
        }
        return found;
    }

    private static Map<String, String> appRoot() throws IOException {
        Matcher root = ROOT.matcher(css("static/css/app.css"));
        assertThat(root.find()).isTrue();
        return declarations(root.group(1));
    }

    /** The tokens block: the first html[data-s2p-theme="day"] { … } of the file. */
    private static Matcher tokens(String css) {
        Matcher block = DAY.matcher(css);
        assertThat(block.find()).as("dj-day.css has its tokens block").isTrue();
        return block;
    }

    @Test
    void coloursAreWrittenOnlyInTheTokensBlock_andAreAppCssTokens() throws IOException {
        String css = css("static/css/dj-day.css");
        Matcher block = tokens(css);
        String outside = CLASSIC.matcher(css.substring(0, block.start()) + css.substring(block.end())).replaceAll("");
        assertThat(COLOUR.matcher(outside).results().map(MatchResult::group).toList()).as("colours outside the tokens block").isEmpty();

        Set<String> unknown = new TreeSet<>();
        Map<String, String> app = appRoot();
        for (String name : declarations(block.group(1)).keySet()) {
            if (name.startsWith("--") && !app.containsKey(name) && !OWN.contains(name)) {
                unknown.add(name);
            }
        }
        assertThat(unknown).as("tokens app.css does not have (a typo is a colour left at night's)").isEmpty();
    }

    @Test
    void theClassicThemesThumbnail_keepsTheNight() throws IOException {
        Matcher classic = CLASSIC.matcher(css("static/css/dj-day.css"));
        assertThat(classic.find()).as("the classic thumbnail's block").isTrue();
        Map<String, String> app = appRoot();
        Map<String, String> thumbnail = declarations(classic.group(1));
        assertThat(thumbnail).isNotEmpty();
        // the action as text is the thumbnail's own action, not the day's teal; the rest app.css's night values
        thumbnail.forEach((name, value) -> assertThat(value).as(name + ": app.css's night value")
                .isEqualTo("--s2p-action-text".equals(name) ? "var(--s2p-action)" : app.get(name)));
    }

    @Test
    void bootstrapsLinkChannels_areTheDaysTokens() throws IOException {
        // Bootstrap reads a link's colour as bare channels, which the colour check above does not see: they follow the tokens
        String css = css("static/css/dj-day.css");
        Map<String, String> day = declarations(tokens(css).group(1));
        assertThat(channels(css, "--bs-link-color-rgb")).isEqualTo(rgb(day.get("--s2p-cyan")));
        assertThat(channels(css, "--bs-link-hover-color-rgb")).isEqualTo(rgb(day.get("--s2p-text")));
    }

    private static String channels(String css, String name) {
        Matcher m = Pattern.compile(Pattern.quote(name) + "\\s*:\\s*([^;]+);").matcher(css);
        assertThat(m.find()).as(name).isTrue();
        return m.group(1).replaceAll("\\s", "");
    }

    private static String rgb(String hex) {
        String h = hex.substring(1);
        if (h.length() == 3) {
            h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
        }
        return Integer.parseInt(h.substring(0, 2), 16) + "," + Integer.parseInt(h.substring(2, 4), 16) + ","
                + Integer.parseInt(h.substring(4, 6), 16);
    }

    @Test
    void aFieldsEdge_isGrey_andSeenOnEveryBackground() throws IOException {
        String css = css("static/css/dj-day.css");
        Map<String, String> day = declarations(tokens(css).group(1));
        // the templates' fields carry border-secondary (faint by day, for the cards): the field's own rule outweighs it
        assertThat(css).containsPattern("html\\[data-s2p-theme=\"day\"] :is\\(\\.form-control, \\.form-select\\)\\.border-secondary\\s*"
                + "\\{\\s*border-color:\\s*var\\(--s2p-grey\\)\\s*!important");
        for (String background : BACKGROUNDS) {
            assertThat(GuestThemesCssTest.contrast(day.get("--s2p-grey"), day.get(background))).as("a field's edge on " + background)
                    .isGreaterThanOrEqualTo(3);
        }
    }

    @Test
    void aFocusRing_isCyanAsText_seenByDay() throws IOException {
        // a ring of the action's fill (#1fb5d1) was 2.3 : 1 on the cream; --s2p-cyan, or the action as text, is the ring's colour
        List<String> wrong = new ArrayList<>();
        Matcher outline = Pattern.compile("outline:[^;]*var\\(--s2p-action\\)").matcher(css("static/css/app.css"));
        while (outline.find()) {
            if (!outline.group().contains("var(--s2p-action-text, ")) {   // the action as text, the fill only at night
                wrong.add(outline.group());
            }
        }
        assertThat(wrong).as("rings in the action's fill").isEmpty();
        Map<String, String> day = declarations(tokens(css("static/css/dj-day.css")).group(1));
        for (String background : BACKGROUNDS) {
            assertThat(GuestThemesCssTest.contrast(day.get("--s2p-cyan"), day.get(background))).as("a ring on " + background)
                    .isGreaterThanOrEqualTo(3);
        }
    }

    @Test
    void onTheActionsFill_theTextIsItsInk() throws IOException {
        // the page's colour on the action's fill was dark on cyan at night and cream on cyan by day (2.1 : 1, the plan's ✓)
        List<String> wrong = new ArrayList<>();
        Matcher rule = RULE.matcher(css("static/css/app.css"));
        while (rule.find()) {
            Map<String, String> d = declarations(rule.group(2));
            String fill = d.getOrDefault("background", d.get("background-color"));
            String colour = d.get("color");
            if ("var(--s2p-action)".equals(fill) && colour != null && !colour.startsWith("var(--s2p-action-ink)")) {
                wrong.add(rule.group(1).trim() + " { color: " + colour + " }");
            }
        }
        assertThat(wrong).isEmpty();
    }

    @Test
    void everyDjPage_loadsTheDayThemeAfterAppCss() throws IOException {
        // after app.css, so a rule of dj-day.css as specific as app.css's or Bootstrap's wins by its place (the switch's height
        // was Bootstrap's on two pages and its own on six); every page with the account bar has it, or its switch does nothing
        List<String> pages = new ArrayList<>();
        for (Resource page : new PathMatchingResourcePatternResolver().getResources("classpath:templates/*.html")) {
            String html = page.getContentAsString(StandardCharsets.UTF_8);
            if (!html.contains("components :: dj-nav(")) {
                continue;
            }
            pages.add(page.getFilename());
            int app = html.indexOf("@{/css/app.css}");
            int head = html.indexOf("components :: dj-head");
            assertThat(head).as(page.getFilename() + ": dj-head").isPositive();
            assertThat(head).as(page.getFilename() + ": dj-head after app.css").isGreaterThan(app);
            assertThat(app).as(page.getFilename() + ": app.css").isPositive();
        }
        assertThat(pages).as("the DJ's pages").hasSize(10);
    }

    @Test
    void theWayInAndTheSitesPagesThePanelOpens_followTheDaysChoice() throws IOException {
        // the way in, the pages a DJ passes before the panel: a DJ who chose the day does not log in on a dark page and land on a
        // cream panel; "Dołącz" (the settings, no-panel) leads to the staff's invitation
        List<String> wayIn = List.of("login", "register", "password-forgot", "password-reset", "account-confirm", "account-notice",
                "no-panel", "join");
        // the site's pages the panel opens: "Jak to działa" and the pricing (its menus), the privacy policy and the terms (its
        // footer and news, the pricing's "Regulamin, pkt 5") — one template a language
        List<String> openedFromThePanel = List.of("guide", "guide_pl", "pro", "pro_pl", "privacy", "privacy_pl", "terms", "terms_pl");
        for (List<String> pages : List.of(wayIn, openedFromThePanel)) {
            String which = pages == wayIn ? "the way in" : "opened from the panel";
            for (String page : pages) {
                String html = new ClassPathResource("templates/" + page + ".html").getContentAsString(StandardCharsets.UTF_8);
                int app = html.indexOf("@{/css/app.css}");
                int theme = html.indexOf("components :: dj-theme}");
                assertThat(app).as(page + " (" + which + "): app.css").isPositive();
                assertThat(theme).as(page + " (" + which + "): dj-theme after app.css").isGreaterThan(app);
            }
        }
        // dj-head: scroll-restore.js, then the same theme (whatever stands between them)
        String fragments = new ClassPathResource("templates/fragments/components.html").getContentAsString(StandardCharsets.UTF_8);
        int start = fragments.indexOf("th:fragment=\"dj-head\"");
        String head = fragments.substring(start, fragments.indexOf("</th:block>", fragments.indexOf("components :: dj-theme}", start)));
        assertThat(head).as("dj-head").contains("scroll-restore.js", "components :: dj-theme}");
        assertThat(head.indexOf("scroll-restore.js")).as("scroll-restore.js first").isLessThan(head.indexOf("components :: dj-theme}"));
    }

    @Test
    void aLinkPointedAt_keepsTheTextsInk() throws IOException {
        // app.css turns a few links --s2p-action-hover when pointed at: a fill's colour, by day pale cyan on the cream (2.1 : 1);
        // each such rule has its line in dj-day.css
        String day = css("static/css/dj-day.css").replaceAll("\\s+", " ");
        List<String> missing = new ArrayList<>();
        Matcher rule = RULE.matcher(css("static/css/app.css"));
        while (rule.find()) {
            if (!"var(--s2p-action-hover)".equals(declarations(rule.group(2)).get("color"))) {
                continue;
            }
            for (String selector : rule.group(1).split(",")) {
                String wanted = "html[data-s2p-theme=\"day\"] " + selector.trim().replaceAll("\\s+", " ");
                if (!day.contains(wanted)) {
                    missing.add(selector.trim());
                }
            }
        }
        assertThat(missing).as("app.css's links in --s2p-action-hover without their day line").isEmpty();
    }

    @Test
    void aBrowsersOwnDarkMode_leavesTheCreamAlone() throws IOException {
        // the pages say <meta name="color-scheme" content="dark"> (a browser's dark mode would darken them again); by day the CSS
        // property overrides it — "only light", or Samsung Internet's dark mode may darken the cream
        assertThat(declarations(tokens(css("static/css/dj-day.css")).group(1))).containsEntry("color-scheme", "only light");
    }

    @Test
    void theFeedbacksToast_keepsBootstrapsWhiteOnItsFill() throws IOException {
        // text-white is darkened by day (dark on Bootstrap's green, 3.3 : 1); text-bg-* keeps white on it in both themes
        String js = new ClassPathResource("static/js/dj-nav.js").getContentAsString(StandardCharsets.UTF_8);
        assertThat(js).contains("'text-bg-success'", "'text-bg-danger'").doesNotContain("'toast text-white");
    }

    @Test
    void thePanelReadsOnTheCream() throws IOException {
        Map<String, String> day = declarations(tokens(css("static/css/dj-day.css")).group(1));
        Map<String, String> app = appRoot();
        for (String background : List.of("--s2p-bg", "--s2p-bg-card", "--s2p-bg-row")) {
            String bg = day.get(background);
            for (String text : List.of("--s2p-text", "--s2p-text-muted", "--s2p-text-dim", "--s2p-white", "--s2p-light", "--s2p-cyan",
                    "--s2p-action-text", "--s2p-green", "--s2p-red", "--s2p-danger-text", "--s2p-warning")) {
                assertThat(GuestThemesCssTest.contrast(day.get(text), bg)).as(text + " on " + background).isGreaterThanOrEqualTo(4.5);
            }
        }
        // the tables' head holds the column names and the sort arrows only
        for (String text : List.of("--s2p-text", "--s2p-white", "--s2p-light", "--s2p-cyan", "--s2p-action-text")) {
            assertThat(GuestThemesCssTest.contrast(day.get(text), day.get("--s2p-bg-thead"))).as(text + " in a table's head")
                    .isGreaterThanOrEqualTo(4.5);
        }
        // the action's ink (app.css's, unchanged) on its fill, the fill pressed and under the pointer
        for (String fill : List.of("--s2p-action", "--s2p-action-hover", "--s2p-action-active")) {
            assertThat(GuestThemesCssTest.contrast(app.get("--s2p-action-ink"), day.get(fill))).as("the action's text on " + fill)
                    .isGreaterThanOrEqualTo(4.5);
        }
        assertThat(GuestThemesCssTest.contrast(day.get("--s2p-green-ink"), day.get("--s2p-green"))).as("a green button's text")
                .isGreaterThanOrEqualTo(4.5);
        assertThat(GuestThemesCssTest.contrast(day.get("--s2p-green-ink"), day.get("--s2p-green-hover"))).as("… under the pointer")
                .isGreaterThanOrEqualTo(4.5);
        assertThat(GuestThemesCssTest.contrast(app.get("--s2p-ink"), day.get("--s2p-warning-edge"))).as("the amber button pressed")
                .isGreaterThanOrEqualTo(4.5);
        // the edge of an outline button is seen (WCAG 1.4.11: 3 : 1 for a control's boundary; a field's: below)
        assertThat(GuestThemesCssTest.contrast(day.get("--s2p-grey"), day.get("--s2p-bg-card"))).as("an outline button's edge")
                .isGreaterThanOrEqualTo(3);
    }
}
