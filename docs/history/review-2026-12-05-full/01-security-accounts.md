# Obszar 1 — konfiguracja, bezpieczeństwo, konta, e-maile

Przegląd klasa po klasie (tylko odczyt kodu), 2026-12-05. Prefiks uwag: `1-`.

### `Scan2playApplication.java`
- OK — sama klasa startowa, nic do oceny.

### `config/AppConfig.java`
- OK — sprawdzone: TTL i rozmiary cache (wszystkie ograniczone `maximumSize`), upsert atrybutów sesji (`SessionStoreIT`).

### `config/SecurityConfig.java`
- **[J][niski] 1-J1 — Javadoc `CONTENT_SECURITY_POLICY` stoi nad `GOOGLE_AUTHORIZATION` (dwa komentarze `/** */` jeden po drugim), więc IDE i javadoc przypisują opis polityki CSP złemu polu, a sama stała `CONTENT_SECURITY_POLICY` jest bez opisu.** `src/main/java/com/scan2play/config/SecurityConfig.java:16-28`
  Poprawka: przenieść stałą `GOOGLE_AUTHORIZATION` nad pierwszy javadoc (albo javadoc pod nią). Przy okazji wiele komentarzy w klasie to historia („review 2026-10-14”, „the owner, 2026-10-12”, „before, both led to the login page”) — reguła komentarzy z `AGENTS.md`, sprzątać przy dotknięciu. Pewność: potwierdzone.
- Sprawdzone bez uwag: lista `permitAll` (każda ścieżka ma kontroler, który sam sprawdza sekret linku / token), wyjątki CSRF (`/csp-report`, `/email/stop/*`, `/h/e/*`, `/api/device/*` — każdy uzasadniony i bez ciasteczka sesji jako uwierzytelnienia), entry point (404 poza `/dj/**`), `requestCache` tylko dla nawigacji, `prompt=select_account`, wylogowanie POST-em z CSRF i kasowaniem `SESSION`, Referrer-Policy `same-origin`, Permissions-Policy. Zmiana id sesji przy logowaniu Google — domyślna (`changeSessionId`).

### `config/StayLoggedIn.java`
- OK — sprawdzone: długa sesja tylko przy logowaniu (nowe id), wybór Google ważny 10 min i czytany raz, kasowany po nieudanym logowaniu; potwierdzenie konta / nowe hasło zawsze zwykła sesja; `Max-Age` ciasteczka uzasadniony w komentarzu. Test: `StayLoggedInTest`.

### `config/OriginGuardFilter.java`
- **[S][średni] 1-S1 — Wyjątek dla healthchecka Railway przepuszcza KAŻDY `GET` (nie tylko `/healthz`), a rozpoznaje go po `request.getServerName()`, czyli po nagłówku `Host` — a przy `server.forward-headers-strategy=FRAMEWORK` po `X-Forwarded-Host`, jeśli `ForwardedHeaderFilter` (Boot rejestruje go też z `HIGHEST_PRECEDENCE`) wykona się przed tym filtrem.** `src/main/java/com/scan2play/config/OriginGuardFilter.java:65-68`
  Scenariusz: klient idzie prosto na `oqz5xl6q.up.railway.app` (z pominięciem Cloudflare) i wysyła `GET /p/ABC` z `X-Forwarded-Host: healthcheck.railway.app` → `shouldNotFilter` = true → strona odpowiada mimo braku sekretu; to samo z dowolnym `CF-Connecting-IP`. Skutki dziś ograniczone (GET-y nie liczą się do limitów gościa — POST-y nadal są blokowane), ale strażnik ma lukę i omija WAF/limity Cloudflare dla wszystkich stron GET. Poprawka: przepuszczać tylko ścieżkę healthchecka Railway (dziś `/privacy` — `HealthController` javadoc; trzymać ją w jednej stałej/zmiennej z ustawieniem Railway) i dalej sprawdzać host — wtedy przepuszczona jest jedna statyczna strona, nie cała aplikacja. Pewność: do sprawdzenia — kolejność dwóch filtrów o równym `@Order` i to, czy krawędź Railway przekazuje `X-Forwarded-Host` od klienta (curl `--resolve` na adres Railway z tym nagłówkiem, albo test `OriginGuardWebTest` z `X-Forwarded-Host`); niezależnie od tego zawężenie do ścieżki healthchecka jest tanie.
- Poza tym OK: porównanie w stałym czasie (`MessageDigest.isEqual`), odmowa startu z `GUEST_CLIENT_IP_HEADER` bez sekretu, odpowiedź 403 bez szablonu i sesji.

### `config/DeviceBodyLimitFilter.java`
- OK — sprawdzone: odmowa po `Content-Length` i po odczycie `MAX_BYTES+1`, ciało chunked czytane z limitem; `ReadBody` zwraca poprawną długość. (Drobne: `startsWith("/api/device/")` bez odjęcia context path — kontekst jest pusty, bez skutku.)

### `config/GuestFormExpiredHandler.java`
- OK — sprawdzone: wzorce ścieżek zakotwiczone (`matches`), przenoszony do przekierowania tylko `token` zgodny z `[A-Za-z0-9_-]{1,100}` (brak open redirect / wstrzyknięcia nagłówka), hasło nigdy nie wraca w flashu, inne odmowy → `AccessDeniedHandlerImpl` (403).

### `config/NoIndexFilter.java`
- OK — `X-Robots-Tag` dla stron imprez, DJ-a, linków e-mail; `/k` dokładnie, by nie łapać `/kluby`.

### `config/VersionedAssetCacheFilter.java`
- OK — sprawdzone: rok tylko dla wersji commita i `/fonts/`, dzień dla niewersjonowanych, `no-store` przy statusie innym niż 200/206/304 i przy wyjątku.

### `config/WebConfig.java`
- OK — sprawdzone: `lang` z parametru/ciasteczka zawężony do pl/en (nic z wejścia nie trafia dalej), ciasteczko `HttpOnly`, `SameSite=Lax`, `Secure` wg żądania.

### `config/GeminiConfig.java`
- OK w tym obszarze (klucz z env, brak klucza = brak startu, timeout 15 s bez ponowień). Użycie ocenia obszar 3. Uwaga poboczna (do sprawdzenia przez obszar 3): bean `objectMapper()` to goły Jackson 2 (`com.fasterxml`) — w Boot 4 MVC używa Jacksona 3, więc ten bean nie wpływa na odpowiedzi JSON; nazwa sugeruje co innego.

### `controller/PasswordLoginController.java`
- OK — sprawdzone: CSRF na każdym POST (strony robią token przed renderem), `changeSessionId()` + nowy token CSRF przy każdym logowaniu (brak fixation), te same odpowiedzi „Sprawdź skrzynkę” (brak enumeracji), link z tokenem tylko jako parametr (w szablonach `th:value`/`th:text`, bez `utext`; `#{__${noticeText}__}` — klucz ustawiany tylko przez serwer), 410 dla starego linku, reset kończy inne sesje przed zmianą id. Wyścig resetu ze zmianą hasła — znane: `review-2026-12-02-account-password.md` S3.

### `service/PasswordAccountService.java`
- **[S][niski] 1-S2 — „Nie pamiętam hasła” nie ma żadnego limitu na wątku żądania, a jego praca idzie do wspólnej, jednowątkowej kolejki 50 zadań, która przy przepełnieniu po cichu odrzuca zadania — także rejestracje i ponowne linki potwierdzenia innych osób.** `src/main/java/com/scan2play/service/PasswordAccountService.java:181-203`
  Scenariusz: skrypt z jedną sesją (token CSRF z `GET /password/forgot`) wysyła setki `POST /password/forgot` na sekundę z losowymi adresami → `requestPasswordReset` za każdym razem wrzuca zadanie (dwa zapytania do bazy; `mayEmail` liczy się dopiero w tle) → kolejka stale pełna → prawdziwy DJ widzi „Sprawdź skrzynkę”, a mail nigdy nie przychodzi (w logu tylko `a form's work dropped`). Rejestracja ma `mayRegister(client)` przed kolejką, reset nie. Poprawka: przed `inBackground` tani limit klienta (np. `limiter.mayAskReset(client)` — 20/h jak `EMAILS_PER_CLIENT_HOUR`), wtedy jeden klient nie zapcha kolejki. Pewność: prawdopodobne (zależy od tempa, jakie przepuści Cloudflare; WAF/limit Cloudflare może to już ucinać — do sprawdzenia w regułach Cloudflare).
- Sprawdzone bez uwag: bcrypt przez `DelegatingPasswordEncoder` z `upgradeEncoding`, NFC, limit 72 bajtów przy ustawianiu i porównaniu, `dummyHash` dla nieistniejącego adresu (czas logowania niezależny od istnienia konta), tokeny 256 bitów przechowywane jako SHA-256, wygaśnięcie (48 h / 1 h), jednorazowość przez `UPDATE … WHERE hash` (`useVerifyToken`, `useResetToken`), maile po commicie (`AfterCommit` w transakcji `TransactionTemplate`), link do loga tylko z `dev-links` i bez Brevo. Uwagi P1–P4 z `review-2026-11-18-password-login.md` są poprawione w kodzie.

### `service/LoginLimiter.java`
- **[S][średni] 1-S3 — Limity złych haseł to „sprawdź, potem policz” bez atomowości: `locked()` jest czytane przed porównaniem bcrypt (~100 ms), a `failed()` dopiero po nim, więc równoległe żądania jednego klienta przechodzą wszystkie przez `locked()` zanim którekolwiek się policzy.** `src/main/java/com/scan2play/service/LoginLimiter.java:134-146`, `PasswordAccountService.java:296-305`
  Scenariusz: napastnik z jednego IP wysyła 200 `POST /login/password` naraz (jedna sesja, jeden token CSRF wystarcza — token nie zmienia się przy złym haśle) na adres ofiary → wszystkie widzą licznik < 10 → 200 prób w oknie zamiast 10 (limit adresu 50 i klienta 50 — tak samo). Po fali okno 15 min zamyka klienta, ale następna fala po 15 min znów daje ~200; z kilku IP odpowiednio więcej. Przy okazji 200 równoległych bcryptów zajmuje CPU produkcji. To samo dotyczy obecnego hasła w `changePassword` i `confirm`. Poprawka: liczyć próbę przed porównaniem (atomowe `tryAttempt`: `incrementAndGet` i porównanie z progiem, odmowa gdy po zwiększeniu > limit), a przy sukcesie zdejmować licznik jak dziś (`succeeded`); test z `CountDownLatch`/równoległymi wywołaniami. Pewność: prawdopodobne (kod potwierdza okno wyścigu; liczba prób w fali zależy od wątków Tomcata i Cloudflare — do sprawdzenia testem współbieżnym `LoginLimiterTest`/`PasswordAccountServiceTest`).
- **[B][niski] 1-B1 — `mayEmail` / `mayRegister` / `mayNotify` też są „sprawdź, potem dodaj” bez blokady.** `src/main/java/com/scan2play/service/LoginLimiter.java:161-205`
  Scenariusz: `mayEmail` i `mayRegister` są wołane głównie na jednym wątku tła (rejestracja, reset) — tam bez skutku; `mayRegister` jednak na wątku żądania (`requestRegistration`), więc fala równoległych rejestracji z jednego klienta przekracza 10/h (koszt: kolejka i bcrypt w tle, ograniczone kolejką 50). Poprawka: ta sama atomowa metoda co w 1-S3. Pewność: potwierdzone (kod), skutek mały.
- Poza tym OK: wszystkie mapy Caffeine z `maximumSize(50 000)` i oknem (pamięć ograniczona), klucz IPv6 po /64 bez zapytań DNS (`IPV6_LITERAL` przed `InetAddress.getByName`), wyjątek „pierwszy mail klienta w godzinie” i `mayNotify` poza limitami — zgodnie z decyzjami z `review-2026-11-18-password-login.md` P2 i `review-2026-12-02-account-password.md` S1. Blokada cudzego adresu 50 próbami/15 min — znane: `review-2026-11-18-password-login.md` P2.

### `service/AccountSessions.java`
- OK — sprawdzone: indeks nazwy logowania (`sub` Google / `local:<id>`) zgodny z `DefaultOAuth2User` z atrybutem nazwy `sub`; własna sesja pomijana; brak repozytorium w teście kontrolera → nic.

### `controller/AccountController.java`
- OK — sprawdzone: konto z logowania (`authentication.getName()`), nie z formularza; konto Google odbite przed serwisem; walidacja przed bcryptem; po zmianie `endAllBut` + `changeSessionId()`; powrót tylko z kodem `[A-Za-z0-9]{1,32}` (brak open redirect). Zbieżne z `review-2026-12-02-account-password.md` („Sprawdzone i w porządku”, D7 znane).

### `controller/AccountAdvice.java`
- OK — dane z tokenu logowania bez zapytania, `null` dla gościa; test `AccountAdviceTest`.

### `service/AccountDeletionService.java`
- **[S][niski] 1-S4 — Usunięcie konta z hasłem nie pyta o hasło, choć zmiana hasła pyta o nie właśnie po to, by „sesja zostawiona na cudzym urządzeniu nie wystarczyła do przejęcia konta”.** `src/main/java/com/scan2play/controller/DjPartySettingsController.java:560-567` → `service/AccountDeletionService.java:199`
  Scenariusz: DJ zostawia zalogowany panel (np. „Nie wylogowuj mnie” — 14 dni) na komputerze klubu; ktokolwiek przy nim robi `POST /dj/delete-account` (formularz w Ustawieniach z CSRF) → nieodwracalne usunięcie imprezy, historii, biblioteki, planu i konta. Dla konta Google to samo (tam re-autoryzacja Google byłaby droższa). Poprawka (do decyzji właściciela): dla konta z hasłem pole „Obecne hasło” w formularzu usunięcia, sprawdzane jak w `changePassword` (te same limity); dla Google — przynajmniej wpisanie kodu imprezy / słowa „USUŃ”. Pewność: potwierdzone (kod), waga zależna od decyzji — ryzyko wymaga dostępu do otwartej sesji.
- Sprawdzone bez uwag: kolejność blokad (`S2PR`, potem wiersz imprezy — `AccountDeletionIT`), kaskady FK z `party_settings` obejmują logo, obsługę, zaproszenia, bibliotekę, podsumowania, odmowy, życzenia, plan wydarzenia (przez `wish_event`), urządzenia, zestaw, ankiety, bingo; `song_requests` i `feedback` (bez FK) usuwane osobno; cache imprezy i planu czyszczone po commicie; sesje kończone po commicie. `trial_used` zostaje celowo (V36), `party_code_retired` nie ma danych osoby.

### `entity/DjAccountEntity.java`
- OK — kolumny zgodne z V72/V73 (`password_hash` 255), `idOf` odporne na śmieci, `userId()` z prefiksem, którego temat Google (same cyfry) nie ma.

### `repository/DjAccountRepository.java`
- OK — każde wyszukiwanie po indeksie unikalnym (V72: `email`, częściowe na hashach tokenów), zużycie linku jednym `UPDATE … WHERE hash` (bez wyścigu), `googleAccountHas` po indeksie `lower(owner_email)` z parametrem (bez wstrzyknięcia).

### `util/EmailAddresses.java`
- **[J][niski] 1-J2 — Javadoc klasy mówi „No e-mail is ever sent to it” i opisuje tylko zaproszenia obsługi (V34), a `clean()` jest dziś walidacją adresów kont z hasłem (V72), na które idą maile z linkami.** `src/main/java/com/scan2play/util/EmailAddresses.java:8-10`
  Poprawka: opisać oba użycia (zaproszenia i konta). Pewność: potwierdzone.
- Poza tym OK: `SHAPE` odrzuca białe znaki ASCII (w tym `\r\n`) i drugie `@`, długość ≤ 254; adres idzie do Brevo w JSON-ie (nie w surowym nagłówku), więc wstrzyknięcie nagłówka nie zachodzi (sprawdzone niżej przy `BrevoEmailSender`).

### `service/Mailer.java`
- **[B][niski] 1-B2 — Maile kont (potwierdzenie, nowe hasło, „hasło zmienione”) idą przez `mailer.later`, który przy pełnej kolejce (100) zadanie odrzuca z logiem „the nightly job sends it” — ale dla maili kont żadnego nocnego ponowienia nie ma, a `PasswordAccountService.send` ignoruje zwrócone `false`; token linku jest już zapisany, limit `mayEmail` zużyty.** `src/main/java/com/scan2play/service/Mailer.java:113-131`, `PasswordAccountService.java:469`
  Scenariusz: wysyłka nowości (`NewsEmailService`, do 200 maili na jednym wątku `email-`, każdy do 15 s przy wolnym Brevo) zajmuje wątek; w tym czasie > 100 zadań w kolejce → DJ prosi o nowe hasło, widzi „Sprawdź skrzynkę”, maila nie ma, a kolejna prośba z tego klienta jest przez minutę blokowana (`emailsMinute`). Mało prawdopodobne przy dzisiejszym ruchu. Poprawka: maile kont na osobnym executorze albo przed kolejnymi maile nowości w paczkach; przynajmniej poprawić komunikat logu (dla maili kont nie ma ponowienia) i oddać limit przy `false`. Pewność: potwierdzone (kod), skutek rzadki.
- Poza tym OK: `send` nigdy nie rzuca, status w `email_status` (jeden wiersz, `UPDATE` po PK), `plainText` tylko na szablonach serwera (regexy bez katastrofalnego cofania na tych danych), encje dekodowane we właściwej kolejności (`&amp;` na końcu).

### `service/EmailSender.java`
- OK — `toString()` rekordu bez adresu (adres nie trafia do logów).

### `service/BrevoEmailSender.java`
- OK — sprawdzone: ciało budowane Jacksonem (adres, temat, treść jako wartości JSON — brak wstrzyknięcia nagłówków, a temat z tytułu wieczoru jest jednoliniowy — `EveningSummaryService.tidyTitle`), klucz tylko w nagłówku `api-key` i nigdy w logu, timeouty (połączenie 5 s, odpowiedź 15 s → `UNKNOWN`, bez ponowienia), log odpowiedzi Brevo skrócony do 200 znaków. `List-Unsubscribe` + `List-Unsubscribe-Post` (RFC 8058).

### `service/WelcomeEmailService.java`
- OK — sprawdzone: „raz” przez claim jednym `UPDATE`, oddanie claimu przy porażce, nocne ponowienie ograniczone (7 dni, 50), wysyłka po commicie na wątku maili; imię w szablonie przez `th:text` (żaden szablon `email/*` nie ma `th:utext`).

### `service/NewsEmailService.java`
- OK — sprawdzone: tylko zgoda (`news_emails`), claim na wiersz, `AtomicBoolean` przed drugim kliknięciem i zdejmowany przy odrzuceniu z kolejki, limit 200 na wysyłkę, „Nie wysyłaj mi nowości” + `List-Unsubscribe`. `sendTry` na dowolny adres — tylko dla administratora (sprawdzone przy `AdminNewsController`). Zob. 1-B2 (długa wysyłka blokuje wątek maili kont).

### `service/MorningSummaryEmailService.java`
- OK — sprawdzone: claim wieczoru upsertem, oddanie przy porażce, warunki (Pro, przełącznik, adres, ≥ 5 próśb), limit 500 imprez na przebieg; impreza usunięta w międzyczasie → `false`; link do podsumowania wymaga logowania (strona sama sprawdza właściciela — obszar 5). Wysyłka synchroniczna na jednym z dwóch wątków harmonogramu — przy 500 imprezach i wolnym Brevo do ~2 h zajęcia jednego wątku; drugi obsługuje zadanie co minutę (`spring.task.scheduling.pool.size=2`), więc bez skutku dziś.

### `controller/CspReportController.java`
- OK — sprawdzone: publiczny bez CSRF z uzasadnieniem, ciało czytane do 8 KB, pola przycięte do 200 znaków i bez `\r\n\t` (brak wstrzyknięcia linii logu), adres strony bez query (sekrety linków `?token=` nie trafiają do logu), deduplikacja Caffeine (1 000, 1 h) i 100 linii/h.

### `controller/EmailStopController.java`
- OK — sprawdzone: GET tylko pyta (filtry pocztowe), POST wyłącza; sekret 128 bitów (`email_token`, V64, indeks unikalny) — zgadywanie niewykonalne, więc brak limitu nie szkodzi; zła długość → 404 bez zapytania; brak CSRF uzasadniony (RFC 8058) i nieszkodliwy (bez sekretu nic się nie zmieni); zapis idempotentny.

### `controller/HealthController.java`
- OK — sprawdzone: wynik bazy pamiętany 5 s (zalew `/healthz` nie bierze połączeń puli), `queryTimeout` 2 s, `no-store`, WARN zamiast ERROR. Drobne (bez wpływu): po wygaśnięciu 5 s kilka równoczesnych żądań może zapytać bazę naraz (brak „jeden pyta, reszta czeka”) — ograniczone pulą 15, nie zgłaszam jako uwagi.

### `controller/OtherDevicesController.java`
- OK — konto z logowania, własna sesja zostaje, POST z CSRF. Test `OtherDevicesControllerTest`.

### `controller/PushController.java`
- OK w tym obszarze — DJ z logowania (`authentication.getName()`), null-e odbite 400; walidacja `endpoint` (SSRF — adres usługi push, na który serwer wysyła) jest w `PushSubscriptionService` — ocenia obszar 6. Wypisanie po `(ownerId, endpoint)` — nie da się wypisać cudzego urządzenia.

### `controller/LegalController.java`
- OK — strony statyczne, wybór szablonu tylko z dwóch stałych (`_pl` lub bez), przekierowanie `/cennik`/`/pricing` na stały adres (bez open redirect).

### `controller/LanguageSwitchAdvice.java`
- OK — sprawdzone: tylko GET, ścieżka musi zaczynać się od `/` i nie od `//` (brak linku do obcego hosta; `\` i zakodowane `/` odrzuca Tomcat / `StrictHttpFirewall`), wynik w `th:href` (escapowany). Drobne: jako globalne `@ControllerAdvice` buduje dwa URI także dla odpowiedzi JSON/fragmentów (polling co 3 s) — koszt pomijalny.

### `controller/SiteUrlAdvice.java`
- OK — stała z konfiguracji, tylko dla trzech kontrolerów stron publicznych.

### `controller/SeoController.java`
- OK — treść z listy stałych ścieżek i stałej konfiguracji (nic z żądania nie trafia do XML), `robots.txt` wyłącza `/dj/`, `/login/`, `/oauth2/`. `/register` i `/password/*` nie są w `Disallow` ani w `NoIndexFilter`, ale ich szablony (i `login.html`, `account-*.html`) mają własny `<meta name="robots" content="noindex">` — w porządku.

### `controller/AdminNewsController.java`
- OK — sprawdzone: każdy endpoint `requireOwner` (404 dla innych i przy pustym `ADMIN_GOOGLE_ID`; konto z hasłem `local:N` nie może być równe tematowi Google), próba tylko na adres administratora z konfiguracji (nie z formularza), `lang` zawężony do pl/en, `done` porównywany w szablonie ze stałymi.
- **[J][niski] 1-J3 — Ta sama kontrola administratora (`adminId` z `scan2play.admin-id`, `requireOwner` → 404) jest skopiowana w trzech kontrolerach.** `src/main/java/com/scan2play/controller/AdminNewsController.java:68-72`, `AdminReportController.java:160-164`, `StatsController.java:52-53`
  Scenariusz: zmiana reguły (np. drugi administrator, porównanie po adresie) musi trafić w trzy miejsca; nowy panel administracyjny łatwo dodać bez niej. Poprawka: jeden mały bean (`AdminAccess.require(authentication)`) albo reguła w `SecurityConfig` dla `/dj/stats/**` z `access(...)`. Pewność: potwierdzone.

### `controller/AdminReportController.java`
- OK — sprawdzone: `requireOwner` na każdym endpoincie, czas parsowany (`LocalTime.parse`, zły → 400), dni jako enum (Spring odrzuca inne), `sent`/`saved` porównywane w szablonie ze stałymi. Duplikacja kontroli — 1-J3.

### `application.properties`, `application-local.properties`
- OK — sprawdzone: brak sekretów (wszystkie klucze z env, bez wartości domyślnych dla `PGUSER`/`PGPASSWORD`, `GOOGLE_*`, `GOOGLE_AI_API_KEY`; `ORIGIN_SECRET`, `BREVO_API_KEY`, VAPID puste domyślnie), ciasteczko sesji `Secure`/`HttpOnly`/`SameSite=Lax` jawnie, `ddl-auto=validate`, OSIV off, ograniczona pula wątków async (kolejka 50) i Hikari (15, timeout 5 s), `max-http-form-post-size=10KB`, `baseline-on-migrate=false`, stack trace skrócony w logach (`%wEx{30}`), błędy bez stack trace i komunikatu w odpowiedzi (domyślne Boot). Hasło `1111` i `cookie.secure=false` tylko w profilu `local`. `server.forward-headers-strategy=FRAMEWORK` ufa `X-Forwarded-*` od każdego — bezpieczne tylko razem z `OriginGuardFilter` i `GUEST_CLIENT_IP_HEADER` (oba wymuszone przy starcie); zob. 1-S1 (`X-Forwarded-Host` a wyjątek healthchecka).
- Komentarze pełne historii (daty, pomiary, „the review of 2026-10-14 asked”) — reguła komentarzy z `AGENTS.md`, do sprzątania przy dotknięciu; nie liczę jako uwagi.

## Podsumowanie obszaru

Przeczytane w całości: 39 plików (klasa startowa, 11 klas `config/`, 14 kontrolerów, 10 serwisów, encja, repozytorium, `EmailAddresses`, oba pliki `application*.properties`) oraz potrzebne fragmenty współpracowników (migracje V21, V36, V49, V64, V72, V80 i klucze obce, szablony kont i `email/*`, `DjPartySettingsController.deleteAccount`, `StatsController`, `EveningSummaryService.tidyTitle`, wcześniejsze przeglądy haseł).

**Liczby uwag (nowych):** 9 — bezpieczeństwo 4 (średnie 2, niskie 2), błędy 2 (niskie 2), wydajność 0, jakość 3 (niskie 3). Wysokich brak.

**Najważniejsze:**
1. **1-S3 (S, średni)** — limity złych haseł w `LoginLimiter` to „sprawdź, potem policz” wokół bcrypta: fala równoległych `POST /login/password` z jednego klienta przechodzi przez `locked()` zanim którakolwiek próba się policzy — ~setki prób na okno 15 min zamiast 10 (także `changePassword`, `confirm`); poprawka: atomowe liczenie próby przed porównaniem + test współbieżny.
2. **1-S1 (S, średni, do sprawdzenia)** — `OriginGuardFilter` przepuszcza każdy `GET`, gdy `getServerName()` = `healthcheck.railway.app`; przy `forward-headers-strategy=FRAMEWORK` nazwa może pochodzić z `X-Forwarded-Host`, więc klient idący prosto na adres Railway omija strażnika dla wszystkich stron GET; poprawka: przepuszczać tylko ścieżkę healthchecka (`/privacy`).
3. **1-S4 (S, niski, do decyzji)** — usunięcie konta (`POST /dj/delete-account`) nie pyta o hasło, choć zmiana hasła pyta właśnie z powodu sesji zostawionej na cudzym urządzeniu (14 dni „Nie wylogowuj mnie”).
4. **1-S2 (S, niski)** — „Nie pamiętam hasła” nie ma limitu przed wspólną kolejką 50 zadań tła; zalew zapycha kolejkę i po cichu gubi rejestracje i resety innych osób.
5. **1-B2 (B, niski)** — maile kont idą przez `Mailer.later`, który przy pełnej kolejce gubi zadanie z logiem „the nightly job sends it”, a dla maili kont ponowienia nie ma; wysyłka nowości (do 200 maili synchronicznie na tym samym wątku) może tę kolejkę zapchać.
6. **1-J3 (J, niski)** — kontrola administratora skopiowana w trzech kontrolerach (`AdminNews`, `AdminReport`, `Stats`).

Pozostałe: 1-B1 (inne liczniki `LoginLimiter` też nieatomowe; `mayRegister` na wątku żądania), 1-J1 (javadoc CSP przy złej stałej w `SecurityConfig`), 1-J2 (nieaktualny javadoc `EmailAddresses` — „No e-mail is ever sent to it”).

Znane i nie liczone: blokada cudzego adresu 50 próbami (`review-2026-11-18-password-login.md` P2), wyścig resetu ze zmianą hasła (`review-2026-12-02-account-password.md` S3), D7 tamże.

Mocne strony potwierdzone: brak enumeracji kont (te same odpowiedzi, `dummyHash`, praca w tle), tokeny 256 bitów jako SHA-256 i jednorazowe przez `UPDATE … WHERE`, `changeSessionId` + nowy token CSRF przy każdym logowaniu, kończenie innych sesji przy zmianie/resecie hasła i usunięciu konta, CSP bez `unsafe-inline`, nagłówki (Referrer, Permissions, `X-Robots-Tag`), brak `th:utext` w szablonach kont i maili, maile przez JSON API (brak wstrzyknięcia nagłówków), adresy nie w logach.

**Czego nie sprawdziłem:** nie uruchamiałem testów ani aplikacji (zgodnie z promptem) — 1-S1 wymaga sprawdzenia kolejności `ForwardedHeaderFilter` vs `OriginGuardFilter` i zachowania krawędzi Railway wobec `X-Forwarded-Host` (curl `--resolve` albo test w `OriginGuardWebTest`), 1-S3 — testem współbieżnym; reguł Cloudflare (WAF/limity, które mogą łagodzić 1-S2 i 1-S3); walidacji `endpoint` w `PushSubscriptionService` (obszar 6); autoryzacji `/dj/summary` z linku porannego maila (obszar 5); szablonów `email/*` poza brakiem `utext`; zawartości `messages*.properties` (klucze `account.*` — przyjąłem z testów renderujących).
