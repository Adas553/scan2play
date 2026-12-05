# Pełny przegląd aplikacji 2026-12-05 — prompt i podział pracy

Prośba właściciela (2026-12-05): „bardzo dokładny przegląd aplikacji. Klasa po klasie. […] Najważniejsze, czy kod jest bezpieczny,
profesjonalny i efektywny i czy nie ma błędów w działaniu.” Gałąź `claude/peaceful-clarke-1vy9uv` (= `main` z dnia przeglądu).

Ten plik to punkt wznowienia: jeśli sesja się skończy, następna czyta ten plik, sekcję „Stan” i notatki obszarów (`NN-*.md`),
po czym kończy obszary, które nie mają „## Podsumowanie obszaru”.

## Prompt (dla każdego obszaru)

Przeczytaj `CLAUDE.md` z `AGENTS.md` i `PROJECT_CONTEXT.md` sekcje 1–3 (tabela mówi, gdzie są sekcje 4–14 — czytaj z nich tylko to,
czego potrzebujesz). Pracujesz **tylko na odczyt kodu**: nie zmieniasz żadnego pliku poza swoim plikiem notatek, nie uruchamiasz
Mavena ani testów (równolegle działa kilku recenzentów; testy ruszą po zebraniu uwag), nie commitujesz.

ZADANIE: przegląd **klasa po klasie** (plik po pliku) listy z Twojego obszaru. Każdy plik czytasz w całości; współpracowników
(wywołujących, szablony, migracje, encje, JS) czytasz tyle, ile trzeba, by ocenić przepływ. Oceniasz cztery rzeczy, w tej kolejności:

1. **Bezpieczeństwo** — autoryzacja (czy DJ/obsługa/gość dostaje tylko swoje: imprezę, prośbę, urządzenie, kartę bingo — IDOR po
   `id`/`code`), CSRF, XSS (`th:utext`, `innerHTML`, atrybuty, JSON w HTML, e-maile), CSP, open redirect, walidacja i limity wejścia
   (rozmiar, długość, liczba), limity zapytań (gość, logowanie, rejestracja, reset hasła, urządzenia), wycieki (sekrety, dane osobowe,
   stack trace w logach i odpowiedziach), sesje (fixation, wylogowanie, „zostań zalogowany”), hasła i tokeny (hash, porównanie w
   stałym czasie, wygaśnięcie, jednorazowość), enumeracja kont, upload (logo, biblioteka DJ-a: XXE, zip/xml bomb, typy), SSRF,
   wstrzyknięcia (SQL/JPQL natywne, nagłówki e-maili, ścieżki), nagłówki zaufane (`X-Forwarded-*`, `CF-Connecting-IP`).
2. **Błędy w działaniu** — wyścigi i współbieżność (dwa kliknięcia, dwa urządzenia, wiele instancji? — dziś jedna), transakcje
   (`@Transactional` na prywatnej metodzie / wywołanie wewnętrzne, lazy loading poza transakcją, `AfterCommit`), strefy czasowe i
   północ, `null`, puste listy, granice (0, 1, max), wyjątki połykane albo puszczane do użytkownika, i18n (brak klucza w jednym z
   `messages*.properties`), stany imprezy (przed/po końcu, zakończona, przeniesiona na nowy kod).
3. **Wydajność** — zapytania bez limitu, N+1, brakujące indeksy (porównaj z migracjami `db/migration`), pętle z zapytaniem w środku,
   cache (czy unieważniany przy zmianie), pamięć (mapy w pamięci, które rosną bez końca), praca w wątku żądania, którą można odłożyć,
   gorące ścieżki: strona gościa, polling panelu, TV/kiosk, API urządzeń.
4. **Profesjonalizm / jakość** — czytelność, martwy kod, duplikacja, za duże klasy/metody, nazwy, komentarze sprzeczne z kodem
   (reguła komentarzy z `AGENTS.md`), brak testu dla ryzykownej logiki (sprawdź `src/test/java`).

**Weryfikuj, nie zgaduj.** Zgłaszasz tylko to, co wynika z przeczytanego kodu: ścieżka wywołań, konkretne wejście → zły wynik. Jeśli
nie umiesz potwierdzić — oznacz „(do sprawdzenia)” i napisz, czym to sprawdzić (test, zapytanie, curl). Zanim zgłosisz coś jako
nowe, poszukaj (`grep`) w `docs/history/review-*.md` i `SESSION_HANDOFF.md`, czy to nie jest znana sprawa albo decyzja właściciela —
wtedy dopisz „znane: <plik>” i nie licz tego jako nowego. Nie zgłaszaj kosmetyki stylu, której nie ma w regułach projektu.

**Zapisuj na bieżąco** (limit czasu sesji!): po KAŻDEJ przeczytanej klasie dopisz jej sekcję do swojego pliku notatek (dopisywanie,
nie przepisywanie całego pliku) — także gdy nic nie znalazłeś („OK — sprawdzone: autoryzacja, limity…” w jednej linii).

Format notatek (po polsku, jak `docs/history/review-*.md`):

```
### `service/Foo.java`
- **[S|B|W|J][wysoki|średni|niski] <PREFIKS><nr> — <jedno zdanie>** `src/main/java/.../Foo.java:123`
  Scenariusz: <wejście/stan → co się dzieje>. Poprawka: <krótko>. Pewność: potwierdzone | prawdopodobne | do sprawdzenia.
```

S = bezpieczeństwo, B = błąd w działaniu, W = wydajność, J = jakość. Prefiks numeracji = numer obszaru (np. `3-`), więc `3-S1`,
`3-B2`… Na końcu pracy dopisz **„## Podsumowanie obszaru”**: liczby uwag według typu i wagi, 3–7 najważniejszych z jednym zdaniem
każda, oraz czego nie sprawdziłeś. W odpowiedzi końcowej podaj tylko to podsumowanie.

## Podział (obszary i pliki notatek)

Ścieżki Javy względem `src/main/java/com/scan2play/`.

1. **`01-security-accounts.md` — konfiguracja, bezpieczeństwo, konta, e-maile:** `Scan2playApplication`, `config/*` (wszystkie),
   `controller/PasswordLoginController`, `AccountController`, `AccountAdvice`, `CspReportController`, `EmailStopController`,
   `HealthController`, `OtherDevicesController`, `PushController`, `LegalController`, `LanguageSwitchAdvice`, `SiteUrlAdvice`,
   `SeoController`, `AdminNewsController`, `AdminReportController`; `service/PasswordAccountService`, `LoginLimiter`, `AccountSessions`,
   `AccountDeletionService`, `Mailer`, `EmailSender`, `BrevoEmailSender`, `WelcomeEmailService`, `NewsEmailService`,
   `MorningSummaryEmailService`; `entity/DjAccountEntity`, `repository/DjAccountRepository`; `util/EmailAddresses`;
   `application*.properties`.
2. **`02-guest.md` — strony gościa i publiczne:** `controller/GuestController`, `GuestPollController`, `GuestBingoController`,
   `WishController`, `KioskController`, `TvScreenController`, `HostController`, `SharedSummaryController`, `DemoController`,
   `FeedbackController`, `ForWhomController`, `HomeController`, `SongOnlyHint`; `service/GuestRequestService`, `GuestRequestLimiter`,
   `GuestLimitStore`, `GuestSessionService`, `GuestVoteService`, `GuestQueueService`, `DemoParty`, `SiteCounter`;
   `entity/FeedbackEntity`, `repository/FeedbackRepository`, `entity/SongRequestDedicationEntity`,
   `repository/SongRequestDedicationRepository`.
3. **`03-queue-ai.md` — kolejka i AI:** `service/SongRequestCommandService`, `SongEvaluationService`, `PromptBuilder`,
   `AiHealthMonitor`, `FreeAiLimit`, `SongRequestRetentionService`, `LibraryHintService`, `PlayHistoryService`, `NowPlayingService`,
   `EveningRefusals`; `config/GeminiConfig` (tylko pod kątem użycia); `entity/SongRequestEntity`, `repository/SongRequestRepository`;
   `model/*` (wszystkie); `util/SongNames`, `LibraryKey`, `SongList`, `Texts`, `Times`, `AfterCommit`, `YouTubeSearchLinks`.
4. **`04-dj-panel.md` — panel DJ-a i ustawienia imprezy:** `controller/DjDashboardController`, `DjSessionHelper`, `ViewAttributes`,
   `DjPartySettingsController`, `DjSongController`, `DjSummaryController`, `DjEventPlanController`, `EventPlanForm`, `StatsController`;
   `entity/PartySettingsEntity`, `repository/PartySettingsRepository`; `service/DjService`, `PartySettingsCommandService`,
   `PartySettingsQueryService`, `PartyCodeService`, `PartyScheduleService`, `EventPlanService`; `util/PartySchedule`, `PartyCodes`,
   `CodeGenerator`, `BookingContact`, `SocialLinks`, `TipLinks`.
5. **`05-features.md` — bingo, ankiety, życzenia, podsumowania, trendy, raport:** `service/BingoService`, `controller/BingoView`,
   `DjBingoController`, `service/PollService`, `controller/PollView`, `DjPollsController`, `service/WishService`,
   `controller/DjWishesController`, `service/EveningSummaryService`, `entity/EveningSummaryEntity`,
   `repository/EveningSummaryRepository`, `service/SongTrendsService`, `service/AdminReportService`.
6. **`06-devices-staff-plans.md` — urządzenia DJ-a, obsługa, biblioteka, plany, push, logo:** `controller/DeviceApiController`,
   `DjDeviceController`, `DjLibraryController`, `StaffController`, `PartyLogoController`; `service/DjDeviceService`,
   `DeckHistoryService`, `DeckSetService`, `DeckWatchService`, `DjLibraryParser`, `DjLibraryService`, `PartyStaffService`,
   `StaffInvitationService`, `PlanService`, `PlanRequiredException`, `PushNotificationService`, `PushSubscriptionService`,
   `LogoImage`, `PartyLogoService`, `QrCodeService`, `LogTally`; `entity/` i `repository/` dla: `DjPlan`, `PartyStaff`,
   `PushSubscription`, `StaffInvitation`, `StaffPermissionsConverter`.
7. **`07-frontend.md` — przeglądarka:** `src/main/resources/static/js/**/*.js` (wszystkie moduły) i szablony
   `src/main/resources/templates/**/*.html` (XSS: `th:utext`, `th:inline`, atrybuty `on*`, `data-*` czytane przez JS; CSP — skrypty
   inline; formularze bez CSRF; dostępność tylko gdy psuje działanie), `static/sw.js`/manifest, jeśli są.
8. **`08-db-agent-build.md` — baza, program DJ-a, budowa:** `db/migration/V*.sql` (indeksy vs zapytania repozytoriów, ograniczenia,
   migracje przenoszące wiersze), `deck-agent/**` (klasa po klasie: bezpieczeństwo tokenu urządzenia, parsowanie plików Serato /
   djay / VirtualDJ, wątki), `pom.xml` (wersje zależności — znane podatności?), `.github/workflows/*`, `tools/db-backup`, `Dockerfile`/
   konfiguracja Railway, jeśli są.

## Stan

2026-12-05: wszystkie 8 obszarów skończone (każdy plik ma „## Podsumowanie obszaru”); raport zbiorczy z priorytetami: `README.md`.
Następny krok: poprawki P1 na słowo właściciela.
