package com.scan2play.template;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every field with the song suggestions ({@code data-autocomplete="songs"}: the guest's page, the kiosk, the wishes, the DJ's two) has the
 * line under them ({@code data-suggestions-hint}): the suggestions lack some songs, and without it one looks as if it could not be sent.
 * Their list has a name for a screen reader, in the page's language ({@code data-suggestions-label}).
 */
class SongFieldsHintTest {

    private static final Pattern FIELD = Pattern.compile("<input[^>]*data-autocomplete=\"songs\"[^>]*>");

    @Test
    void everyFieldWithSongSuggestions_saysASongMayBeTyped() throws IOException {
        List<String> fields = new ArrayList<>();
        for (Resource template : new PathMatchingResourcePatternResolver().getResources("classpath:templates/**/*.html")) {
            Matcher field = FIELD.matcher(template.getContentAsString(StandardCharsets.UTF_8));
            while (field.find()) {
                fields.add(template.getFilename());
                assertThat(field.group()).as(template.getFilename()).contains("th:data-suggestions-hint=\"#{suggestions.hint}\"",
                        "th:data-suggestions-label=\"#{suggestions.label}\"");
            }
        }
        assertThat(fields).containsExactlyInAnyOrder("dashboard.html", "index.html", "kiosk.html", "wish-event.html", "wish.html");
    }
}
