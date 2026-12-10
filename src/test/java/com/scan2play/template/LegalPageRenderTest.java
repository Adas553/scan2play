package com.scan2play.template;

import com.scan2play.controller.LegalController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.ui.ConcurrentModel;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The privacy policy and the terms, as LegalController serves them in each language. Leaves {@code privacy-pl.html},
 * {@code privacy-en.html}, {@code terms-pl.html} and {@code terms-en.html} in {@code target/browser-harness/}: the panel's footer
 * and news lead there, so the browser tests read them in the DJ's day theme too (scenarios day-theme-reads-privacy-*, -terms-*).
 */
class LegalPageRenderTest {

    private static final Path OUT = Path.of("target", "browser-harness");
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

    @AfterEach
    void resetLocale() {
        LocaleContextHolder.resetLocaleContext();
    }

    /** What the controller does for the locale, with its @ModelAttributes as MVC adds them, rendered like the view resolver would. */
    private static String render(Locale locale, Function<LegalController, String> page) {
        LocaleContextHolder.setLocale(locale);
        LegalController controller = new LegalController(com.scan2play.service.Plans.off());
        ConcurrentModel model = new ConcurrentModel();
        model.addAttribute("plansEnforced", controller.plansEnforced());
        model.addAttribute("pricingLink", controller.pricingLink());
        String view = page.apply(controller);
        MockServletContext servletContext = new MockServletContext();
        WebContext context = new WebContext(JakartaServletWebApplication.buildApplication(servletContext)
                .buildExchange(new MockHttpServletRequest(servletContext), new MockHttpServletResponse()), locale);
        context.setVariables(model.asMap());
        context.setVariable("siteUrl", "https://www.scan2play.com.pl");   // SiteUrlAdvice: the head of a public page needs it whole
        return engine.process(view, context);
    }

    @Test
    void privacyPolicy_inEachLanguage_withTheDaysTheme() throws IOException {
        String pl = render(Locale.forLanguageTag("pl"), LegalController::privacyPolicy);
        String en = render(Locale.ENGLISH, LegalController::privacyPolicy);
        assertThat(pl).contains("<html lang=\"pl\"", "Polityka prywatności", "/js/dj-theme.js", "/css/dj-day.css");
        assertThat(en).contains("<html lang=\"en\"", "Privacy Policy", "/js/dj-theme.js", "/css/dj-day.css");
        write("privacy-pl.html", pl);
        write("privacy-en.html", en);
    }

    @Test
    void terms_inEachLanguage_withTheDaysTheme() throws IOException {
        String pl = render(Locale.forLanguageTag("pl"), LegalController::termsOfService);
        String en = render(Locale.ENGLISH, LegalController::termsOfService);
        assertThat(pl).contains("<html lang=\"pl\"", "Regulamin", "id=\"plans\"", "/js/dj-theme.js", "/css/dj-day.css");
        assertThat(en).contains("<html lang=\"en\"", "Terms of Service", "id=\"plans\"", "/js/dj-theme.js", "/css/dj-day.css");
        write("terms-pl.html", pl);
        write("terms-en.html", en);
    }

    private static void write(String name, String html) throws IOException {
        Files.createDirectories(OUT);
        Files.write(OUT.resolve(name), html.getBytes(StandardCharsets.UTF_8));
    }
}
