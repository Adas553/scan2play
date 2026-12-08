package com.scan2play.template;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
 * reads at WCAG AA on the cream: the texts on the page and the card, cyan as text, the action's ink on its fill, the statuses.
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
        for (String name : declarations(block.group(1)).keySet()) {
            if (name.startsWith("--") && !appRoot().containsKey(name) && !OWN.contains(name)) {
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
        thumbnail.forEach((name, value) -> assertThat(value).as(name + ": app.css's night value").isEqualTo(app.get(name)));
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
        // the edge of an outline button and of a field is seen (WCAG 1.4.11: 3 : 1 for a control's boundary)
        assertThat(GuestThemesCssTest.contrast(day.get("--s2p-grey"), day.get("--s2p-bg-card"))).as("an outline button's edge")
                .isGreaterThanOrEqualTo(3);
    }
}
