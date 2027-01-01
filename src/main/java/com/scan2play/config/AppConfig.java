package com.scan2play.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.scan2play.service.DjLibraryService;
import com.scan2play.service.DjService;
import com.scan2play.service.PartySettingsQueryService;
import com.scan2play.service.PlanService;
import com.scan2play.service.QrCodeService;
import org.springframework.boot.web.server.MimeMappings;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.server.servlet.ConfigurableServletWebServerFactory;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.session.jdbc.PostgreSqlJdbcIndexedSessionRepositoryCustomizer;

import java.time.Duration;
import java.util.List;

@Configuration
@EnableCaching
@EnableScheduling
public class AppConfig {

    /**
     * Custom CacheManager with per-cache TTL configuration via Caffeine.
     * <ul>
     *     <li>{@code partySettings} — long-lived; read through {@code PartySettingsQueryService} (a copy per caller),
     *         evicted after every committed change ({@code PartySettingsCommandService.updateSettings})</li>
     *     <li>{@code qr-codes} — long-lived</li>
     *     <li>{@code dashboardQueue} — 3s TTL, auto-expires to keep polling data fresh (the guest page reads it too)</li>
     *     <li>{@code accountPlan} — the organisers' plans (V35), 10 min; read only while the plans are enforced</li>
     *     <li>{@code djLibrary} — what the parties' libraries are (V41), the version the panel's poll compares; evicted after an upload or a
     *         deletion ({@code DjLibraryService})</li>
     * </ul>
     */
    @Bean
    public CacheManager cacheManager() {
        SimpleCacheManager cacheManager = new SimpleCacheManager();
        cacheManager.setCaches(List.of(
                buildCache(PartySettingsQueryService.CACHE, Duration.ofHours(24), 500),
                buildCache(QrCodeService.QR_CODE_CACHE, Duration.ofHours(24), 1000),
                buildCache(DjService.QUEUE_CACHE, Duration.ofSeconds(3), 200),
                buildCache(PlanService.CACHE, PlanService.CACHE_TTL, 2000),
                buildCache(DjLibraryService.CACHE, Duration.ofHours(24), 500)
        ));
        return cacheManager;
    }

    /**
     * The web app's manifest ({@code static/manifest.webmanifest}, the dashboard on the phone's Home Screen) with its own type:
     * neither Tomcat's nor Spring Boot's list of types has the extension.
     */
    @Bean
    public WebServerFactoryCustomizer<ConfigurableServletWebServerFactory> webManifestMimeType() {
        return factory -> {
            MimeMappings mappings = new MimeMappings(MimeMappings.DEFAULT);
            mappings.add("webmanifest", "application/manifest+json");
            factory.setMimeMappings(mappings);
        };
    }

    /**
     * The sessions' attributes written with PostgreSQL's {@code INSERT … ON CONFLICT DO UPDATE}. Spring Session inserts an attribute
     * that was not in the session when the request read it, so two requests of one session at once that both add the same one
     * (the CSRF token of a new session: a page and its first poll, a crawler fetching pages in parallel with one cookie) met the
     * primary key, and the second request was a 500. Now the later write wins, as for an attribute that was there.
     * {@code SessionStoreIT}.
     */
    @Bean
    public PostgreSqlJdbcIndexedSessionRepositoryCustomizer sessionAttributesUpsert() {
        return new PostgreSqlJdbcIndexedSessionRepositoryCustomizer();
    }

    private CaffeineCache buildCache(String name, Duration ttl, int maxSize) {
        return new CaffeineCache(name, Caffeine.newBuilder()
                .expireAfterWrite(ttl)
                .maximumSize(maxSize)
                .build());
    }
}
