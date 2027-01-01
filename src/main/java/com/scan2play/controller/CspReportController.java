package com.scan2play.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Where browsers report what the Content-Security-Policy would block ({@code report-uri}, see {@code SecurityConfig}; review item
 * 5.1). While the policy is only reported, these lines in the log show what still has to change before it is enforced.
 * <p>
 * Public, without CSRF (a browser sends the report on its own) — so anyone can post here: the body is read up to
 * {@value #MAX_BODY} bytes, each distinct violation is logged once per {@link #REPEAT} (a page with a blocked script reports it on
 * every load), at most {@value #MAX_LOGGED_PER_HOUR} distinct ones an hour are logged (then one line says the rest is not — a
 * flood of made-up reports cannot fill the log; review 2026-10-14), the logged fields are cut short, and the addresses of the page
 * and of the source lose their query (a link shared on Facebook has the visitor's click id in it).
 * <p>
 * Not logged: the script Facebook's own browser puts into every page it opens ({@link #FACEBOOKS_OWN}) — the policy stops it, nothing of
 * ours is missing, and most guests who come from a post have it.
 */
@RestController
@Slf4j
public class CspReportController {

    static final int MAX_BODY = 8 * 1024;
    static final int MAX_LOGGED_PER_HOUR = 100;
    private static final Duration REPEAT = Duration.ofHours(1);
    private static final int MAX_FIELD = 200;
    private static final Pattern FACEBOOKS_OWN = Pattern.compile("https://connect\\.facebook\\.net/[a-z]{2}_[A-Z]{2}/pcm\\.js");

    /** Only reads a tree: no configuration of the app's mapper is needed. */
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Cache<String, Boolean> logged = Caffeine.newBuilder().expireAfterWrite(REPEAT).maximumSize(1_000).build();
    /** The hour {@link #loggedThisHour} counts in. */
    private Instant hourStarted = Instant.EPOCH;
    private int loggedThisHour;

    @PostMapping("/csp-report")
    public ResponseEntity<Void> report(HttpServletRequest request) {
        try {
            String body = new String(request.getInputStream().readNBytes(MAX_BODY), StandardCharsets.UTF_8);
            JsonNode report = objectMapper.readTree(body).path("csp-report");
            if (report.isObject()) {
                String directive = field(report, "effective-directive", field(report, "violated-directive", "?"));
                String blocked = field(report, "blocked-uri", "?");
                String page = withoutQuery(field(report, "document-uri", "?"));
                String source = withoutQuery(field(report, "source-file", "")) + ":" + report.path("line-number").asText("");
                if (FACEBOOKS_OWN.matcher(blocked).matches()) {
                    return ResponseEntity.noContent().build();
                }
                if (logged.asMap().putIfAbsent(directive + ' ' + blocked + ' ' + page, Boolean.TRUE) == null && mayLog()) {
                    log.warn("CSP violation: {} blocked '{}' on {} (from {})", directive, blocked, page, source);
                }
            }
        } catch (IOException | RuntimeException e) {
            log.debug("Unreadable CSP report: {}", e.getMessage());
        }
        return ResponseEntity.noContent().build();
    }

    /** One more line in this hour's share; past it, one line that says so and nothing more until the next hour. */
    private synchronized boolean mayLog() {
        Instant now = Instant.now();
        if (!now.isBefore(hourStarted.plus(REPEAT))) {
            hourStarted = now;
            loggedThisHour = 0;
        }
        if (loggedThisHour < MAX_LOGGED_PER_HOUR) {
            loggedThisHour++;
            return true;
        }
        if (loggedThisHour++ == MAX_LOGGED_PER_HOUR) {
            log.warn("CSP reports: more than {} different ones this hour — the rest of the hour is not logged", MAX_LOGGED_PER_HOUR);
        }
        return false;
    }

    private static String field(JsonNode report, String name, String otherwise) {
        String value = report.path(name).asText("");
        if (value.isBlank()) {
            return otherwise;
        }
        value = value.replaceAll("[\\r\\n\\t]", " ");
        return value.length() > MAX_FIELD ? value.substring(0, MAX_FIELD) + "…" : value;
    }

    private static String withoutQuery(String url) {
        int query = url.indexOf('?');
        return query < 0 ? url : url.substring(0, query);
    }
}
