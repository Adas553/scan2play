package com.scan2play.template;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code <html lang>} says the language a page is written in (a screen reader pronounces by it, the browser's own translation
 * decides by it). A page whose texts come from the message bundles declares the language of the bundle that wrote them
 * ({@code th:lang="#{html.lang}"}), so the two cannot disagree — a {@code ${#locale.language}} would say "de" over English texts
 * for a browser whose language has no bundle. A page whose text is written into the template (the legal pages: one file per
 * language, {@code LegalController} picks it) declares the language of its file.
 * <p>
 * The whole dashboard is rendered in {@code DashboardPageRenderTest}; here: every page of {@code templates/} is checked for the
 * declaration (so a new page cannot forget it), and the two pages that need no model are rendered in three locales.
 */
class HtmlLangDeclarationTest {

    private static final Locale PL = Locale.forLanguageTag("pl");
    private static final Pattern HTML_TAG = Pattern.compile("<html[^>]*>");

    private static ResourceBundleMessageSource messages;
    private static SpringTemplateEngine engine;

    @BeforeAll
    static void setUpEngine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");

        messages = new ResourceBundleMessageSource();
        messages.setBasename("messages");
        messages.setDefaultEncoding("UTF-8");
        messages.setFallbackToSystemLocale(false);

        engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        engine.setTemplateEngineMessageSource(messages);
    }

    /** The pages of templates/ (not the fragments in its subdirectories), by file name without the extension. */
    private static List<String> pages() throws IOException {
        List<String> names = new ArrayList<>();
        for (Resource page : new PathMatchingResourcePatternResolver().getResources("classpath:templates/*.html")) {
            names.add(page.getFilename().replaceAll("\\.html$", ""));
        }
        return names;
    }

    private static String source(String page) throws IOException {
        try (var in = new PathMatchingResourcePatternResolver().getResource("classpath:templates/" + page + ".html").getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String htmlTag(String page) throws IOException {
        Matcher tag = HTML_TAG.matcher(source(page));
        assertThat(tag.find()).as("%s has an <html> tag", page).isTrue();
        return tag.group();
    }

    @Test
    @DisplayName("every page whose texts come from the message bundles declares the language of the bundle (a new page cannot forget it)")
    void shouldDeclareTheLanguageOfTheBundle_onEveryPageThatUsesIt() throws IOException {
        List<String> checked = new ArrayList<>();
        for (String page : pages()) {
            if (source(page).contains("#{")) {
                assertThat(htmlTag(page)).as("<html> of %s", page).contains("th:lang=\"#{html.lang}\"");
                checked.add(page);
            }
        }
        // the seven pages of the DJ, the guests and the errors — a scan that found none would pass without saying anything
        assertThat(checked).contains("dashboard", "landing", "index", "history", "result", "error", "party_ended");
    }

    /**
     * Every page says whether it is dark or white ({@code <meta name="color-scheme">}): a browser's own dark mode (Samsung Internet's
     * "dark theme for websites") darkens a page that does not — it greyed the logo's dark tile and turned the yellow tip button
     * brown (the owner's phone, 2026-10-08). The white print pages say "only light", so they are never darkened either.
     */
    @Test
    @DisplayName("every page declares its colour scheme, so a browser's own dark mode leaves it as it is")
    void shouldDeclareTheColourScheme_onEveryPage() throws IOException {
        for (String page : pages()) {
            String expected = page.equals("qr-print") || page.equals("summary") || page.equals("event-plan-print") ? "only light" : "dark";
            assertThat(source(page)).as(page).contains("<meta name=\"color-scheme\" content=\"" + expected + "\">");
        }
    }

    @Test
    @DisplayName("the legal pages and the guide have their text written in, one file per language: no message keys, and the language of the file")
    void shouldDeclareTheLanguageOfTheFile_onTheLegalPages() throws IOException {
        for (String page : List.of("terms", "privacy", "guide")) {
            assertThat(source(page)).as(page).doesNotContain("#{");
            assertThat(htmlTag(page)).as(page).contains("lang=\"en\"").doesNotContain("th:lang");
            assertThat(source(page + "_pl")).as(page + "_pl").doesNotContain("#{");
            assertThat(htmlTag(page + "_pl")).as(page + "_pl").contains("lang=\"pl\"").doesNotContain("th:lang");
        }
    }

    @Test
    @DisplayName("each bundle names its own language, and a locale without a bundle gets the default one")
    void shouldNameTheLanguageInEachBundle() {
        assertThat(messages.getMessage("html.lang", null, Locale.ENGLISH)).isEqualTo("en");
        assertThat(messages.getMessage("html.lang", null, PL)).isEqualTo("pl");
        assertThat(messages.getMessage("html.lang", null, Locale.GERMAN)).isEqualTo("en");
    }

    @Test
    @DisplayName("the pages that need no model say the language of their texts: Polish, English, and English for a locale without a bundle")
    void shouldRenderTheDeclaredLanguage() {
        for (String page : List.of("party_ended", "error", "email-stop", "email-stopped")) {
            assertThat(render(page, PL)).as("%s in Polish", page).contains("<html lang=\"pl\">");
            assertThat(render(page, Locale.ENGLISH)).as("%s in English", page).contains("<html lang=\"en\">");
            assertThat(render(page, Locale.GERMAN)).as("%s for a German browser", page).contains("<html lang=\"en\">");
        }
    }

    @Test
    @DisplayName("\"Nie wysyłaj mi tego\" (V64): the link asks first — its answer a POST to the page's own address, no CSRF token")
    void shouldAskBeforeTheEmailsAreOff() {
        assertThat(engine.process("email-stop", webContext(PL))).contains("Wyłączyć poranne podsumowanie?", ">Tak, wyłącz<",
                "<form method=\"post\"", "href=\"/dj/settings#morningSummaryCard\"").doesNotContain("??", "action=", "_csrf");
        assertThat(engine.process("email-stop", webContext(Locale.ENGLISH))).contains("Switch the morning summary off?",
                ">Yes, switch it off<").doesNotContain("??");
    }

    @Test
    @DisplayName("\"Nie wysyłaj mi tego\" (V64): the page says it is done and where to switch it on again, in the person's language")
    void shouldSayTheEmailsAreOff() {
        assertThat(engine.process("email-stopped", webContext(PL))).contains("Gotowe — bez porannych podsumowań",
                "href=\"/dj/settings#morningSummaryCard\"", ">Ustawieniach imprezy<").doesNotContain("??");
        assertThat(engine.process("email-stopped", webContext(Locale.ENGLISH))).contains("Done — no more morning summaries",
                ">Party settings<").doesNotContain("??");
    }

    @Test
    @DisplayName("a guest's dead end leads back to the party's link, not to the DJs' login page (the owner, 2026-10-01)")
    void shouldLeadTheGuestBackToTheParty() {
        WebContext ended = webContext(PL);
        ended.setVariable("partyCode", "ABC12");
        assertThat(engine.process("party_ended", ended)).contains("href=\"/p/ABC12\" id=\"checkAgainBtn\"", "Sprawdź ponownie")
                .doesNotContain("??");

        WebContext error = webContext(PL);
        error.setVariable("status", 500);
        error.setVariable("path", "/p/ABC12/request");
        assertThat(engine.process("error", error)).contains("href=\"/p/ABC12\"", "id=\"retryBtn\"", "Spróbuj ponownie")
                .doesNotContain("??");
        error.setVariable("path", "/dj/dashboard");
        assertThat(engine.process("error", error)).contains("href=\"/dj/dashboard\"");
    }

    @Test
    @DisplayName("a guest's page of a code that is no party: the code's form, holding it, in place of a retry that cannot help")
    void aCodeThatIsNoParty_offersTheCodeOnceMore() {
        WebContext error = webContext(PL);
        error.setVariable("status", 404);
        error.setVariable("path", "/p/X7Q2Z");
        String html = engine.process("error", error);
        writeForTheBrowserTests("error-404-code.html", html);   // the pages' audit: the form on the error page's card
        assertThat(html).containsPattern("<form [^>]*action=\"/p\"[^>]*id=\"guestCodeAgain\"")
                .contains("value=\"X7Q2Z\"", "Jesteś gościem? Wpisz kod imprezy").doesNotContain("id=\"retryBtn\"", "??");
        error.setVariable("path", "/p/<b>x");
        assertThat(engine.process("error", error)).contains("id=\"guestCodeAgain\"").doesNotContain("value=\"<", "&lt;b&gt;");

        // a 404 under a party's own page (its code is right): the way back to that party, not the code's form
        error.setVariable("path", "/p/X7Q2Z/request/5");
        assertThat(engine.process("error", error)).contains("id=\"retryBtn\"", "href=\"/p/X7Q2Z\"").doesNotContain("guestCodeAgain");
        error.setVariable("path", "/dj/nothing");
        assertThat(engine.process("error", error)).contains("id=\"retryBtn\"").doesNotContain("guestCodeAgain");
        error.setVariable("status", 500);
        error.setVariable("path", "/p/ABC12/request");
        assertThat(engine.process("error", error)).contains("id=\"retryBtn\"").doesNotContain("guestCodeAgain");
    }

    @Test
    @DisplayName("\"Spróbuj ponownie\" never leads to another site: //host and /\\host are the home page (review 2026-10-14)")
    void theErrorPagesRetry_staysOnTheSite() {
        WebContext error = webContext(PL);
        error.setVariable("status", 400);
        // what Tomcat gives the error page for GET //evil.example/x and GET /\evil.example/x (checked with curl, 2026-10-15)
        for (String path : List.of("//evil.example/x", "/\\evil.example/x", "evil.example")) {
            error.setVariable("path", path);
            assertThat(engine.process("error", error)).as(path).containsPattern("href=\"/\"\\s+id=\"retryBtn\"")
                    .doesNotContain("evil.example");
        }
    }

    /** A web request's context: the pages link their styles and scripts with "@{/css/...}", which needs one. */
    /** A page for the pages' audit (tools/page_audit.py): target/browser-harness/NAME. */
    private static void writeForTheBrowserTests(String name, String html) {
        try {
            java.nio.file.Path out = java.nio.file.Path.of("target", "browser-harness", name);
            java.nio.file.Files.createDirectories(out.getParent());
            java.nio.file.Files.writeString(out, html, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static WebContext webContext(Locale locale) {
        MockServletContext servletContext = new MockServletContext();
        return new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), locale);
    }

    private static String render(String page, Locale locale) {
        WebContext context = webContext(locale);
        context.setVariable("status", 404);   // what error.html reads; party_ended needs nothing
        return engine.process(page, context);
    }
}
