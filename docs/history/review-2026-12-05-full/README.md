# Pełny przegląd aplikacji 2026-12-05 — raport zbiorczy

Zakres: cały kod na `main` z dnia przeglądu — 169 klas Javy (25,5 tys. linii), 6,7 tys. linii JS, 70 szablonów, migracje V1–V90,
program `deck-agent`, budowa i workflowy, skrypt kopii bazy. Prompt i podział: `PROMPT.md`; notatki klasa po klasie: `01-*.md` …
`08-*.md` (każda uwaga z `plik:linia`, scenariuszem i poprawką). Tylko odczyt — nic nie poprawiono, testów nie uruchamiano.

## Wynik w skrócie

**89 nowych uwag: 0 wysokich, 5 średnich (wszystkie bezpieczeństwa), 84 niskie.** Do tego kilkanaście spraw znanych z wcześniejszych
przeglądów (oznaczone „znane: …” w notatkach, nie liczone).

| Obszar | Uwag | S | B | W | J | Średnie |
|---|---|---|---|---|---|---|
| 1 konfiguracja, bezpieczeństwo, konta, e-maile | 9 | 4 | 2 | 0 | 3 | 1-S1, 1-S3 |
| 2 strony gościa i publiczne | 8 | 2 | 0 | 4 | 2 | — |
| 3 kolejka i AI | 14 | 1 | 5 | 1 | 7 | — |
| 4 panel DJ-a i ustawienia imprezy | 11 | 1 | 3 | 1 | 6 | — |
| 5 bingo, ankiety, życzenia, podsumowania | 13 | 1 | 2 | 4 | 6 | — |
| 6 urządzenia, obsługa, biblioteka, plany, push, logo | 12 | 5 | 1 | 3 | 3 | 6-S3, 6-S4 |
| 7 przeglądarka (JS, szablony) | 6 | 1 | 4 | 0 | 1 | — |
| 8 baza, `deck-agent`, budowa, kopia | 16 | 6 | 2 | 3 | 5 | 8-S6 |

**Ocena ogólna: kod jest bezpieczny w podstawach, profesjonalny i wydajny na gorących ścieżkach.** Nie znaleziono IDOR (każde
`UPDATE`/`SELECT` po `id` ma `party_code` albo tajny token; każda akcja panelu przechodzi przez `require`), XSS (brak `th:utext`,
`th:inline`, skryptów inline; CSP `script-src 'self'` bez wyjątków; `innerHTML` tylko z fragmentów serwera albo przez `escapeHtml`),
SQL injection (tylko parametry), XXE, SSRF w push ani enumeracji kont. Tokeny 256-bitowe trzymane jako SHA-256 i jednorazowe;
zmiana identyfikatora sesji przy logowaniu; blokady wierszy/doradcze tam, gdzie liczą się limity i kolejność; cache czyszczony po
commicie; zapytania ograniczone, a indeksy pokrywają kolejkę, limity, urządzenia, set, bingo i ankiety. Ryzykowna logika ma testy
(`*IT` na prawdziwym PostgreSQL). Słabe miejsca to **brzegi**: limity działające „sprawdź, potem policz”, parser pliku od DJ-a,
kopia bazy i drobne niespójności (kod imprezy z formularza zamiast z encji, komentarze sprzeczne z kodem).

## Priorytety

Sprawdzone przez sesję główną w kodzie: oznaczone ✔.

### P1 — do poprawy najpierw (średnie, bezpieczeństwo)

1. **8-S6 ✔ — kopia bazy w R2 zawiera żywe sesje, bez szyfrowania** (`tools/db-backup/backup.sh:31`: `pg_dump` całej bazy). Jedna
   wyciekła kopia = wejście na konta DJ-ów z „Nie wylogowuj mnie” na do 14 dni. Poprawka: `--exclude-table-data='spring_session*'`
   (+ szyfrowanie, np. `age`, z kluczem poza R2). Tanie i natychmiastowe.
2. **1-S3 ✔ — limit złych haseł do obejścia równoległymi żądaniami** (`PasswordAccountService.java:272–277`, `:297–310`:
   `locked()` → bcrypt → `failed()`). Fala równoległych `POST /login/password` przechodzi blokadę, zanim pierwsza próba się policzy.
   Poprawka: atomowo zarezerwować próbę przed bcryptem (oddać przy sukcesie) + test współbieżny. Dotyczy też zmiany hasła i `confirm`.
3. **6-S3 — parser biblioteki: XML bez limitu głębokości → `OutOfMemoryError` całego serwera** (`DjLibraryParser.java:357–420`;
   recenzent odtworzył w izolacji: 60 MB, OOM po 5 s przy 512 MB). Wymaga konta z Pro (dziś: każdego — `PLANS_ENFORCE=false`).
   Poprawka: licznik głębokości w pętli StAX (albo `jdk.xml.maxElementDepth`) + test.
4. **6-S4 ✔ — `AverageBpm="1E-40000000"` = 27 s CPU na ścieżkę** (`DjLibraryParser.java:57`, `:465`: `new BigDecimal(…)` →
   `setScale(2)`). Większy wykładnik — OOM albo nieobsłużony `ArithmeticException` (500). Poprawka: w `decimal()` odrzucić długi
   tekst / dużą `scale()` przed `setScale`. Razem z 6-S3 i 6-W1 (limit czasu bez pracy CPU parsera) — jedna zmiana parsera.
5. **1-S1 — strażnik Cloudflare przepuszcza każdy `GET` z nazwą serwera `healthcheck.railway.app`** (`OriginGuardFilter.java:67`).
   Przy `forward-headers-strategy=FRAMEWORK` ta nazwa pochodzi z `X-Forwarded-Host` / `Forwarded: host=`, jeśli `ForwardedHeaderFilter`
   (też `HIGHEST_PRECEDENCE`) działa wcześniej — w Spring Boot beany `FilterRegistrationBean` są zbierane przed zwykłymi filtrami,
   a sortowanie jest stabilne, więc **prawdopodobnie tak** (nie potwierdzone uruchomieniem: brak Mavena offline w tej sesji). Skutek:
   omijanie Cloudflare (WAF, limity) dla stron GET. Poprawka niezależna od kolejności: wyjątek tylko dla ścieżki healthchecka
   (`/privacy`) i rozpoznanie po `Host` z surowego żądania; test na prawdziwym serwerze (`RANDOM_PORT`) z `X-Forwarded-Host`.

### P2 — niskie, ale warte jednej rundy (błędy widoczne dla ludzi albo tanie zabezpieczenia)

- **2-S1 ✔** 👍 na prośbę bez oceny AI (ukrytą przed gośćmi) przez zgadywanie `id`: `SongRequestRepository.java:220–221` bez
  `AND s.checked = true`.
- **4-S1** „Zmień kod imprezy” bez limitu (kaskada po ~10 tabelach, kod na zawsze zabrany z puli).
- **1-S2 / 1-B2** „Nie pamiętam hasła” bez limitu przed wspólną kolejką 50 zadań; maile kont gubione przy pełnej kolejce bez
  ponowienia, a log mówi, że wyśle je noc.
- **2-S2** limity 👍/odpowiedzi/bingo/życzeń w jednej mapie 100 000 kluczy dla wszystkich imprez — zalew jednej wyrzuca okna innych
  (ten sam wzór poprawiony dla próśb 2026-10-14).
- **7-S1** sekretny link kiosku `/k/{token}` zostaje w historii przeglądarki tabletu (`kiosk.js:44–46`, `81–92`).
- **8-S1 / 8-S3** `deck-agent`: „Zmień serwer” przyjmuje `http://` (token otwartym tekstem); tytuły w `JLabel` bez
  `html.disable` (tytuł z `<html>` ładuje obraz z sieci → IP komputera DJ-a).
- **6-S5** odczyt logo bez limitu czasu trzyma jedno z dwóch pozwoleń semafora.
- **Błędy działania:** 3-B3 (alarm „Gemini nie działa” tylko raz, nie co 6 h), 3-B5 (`Texts.oneLine` nie łapie U+2028/U+2029/NBSP),
  3-B1 (odrzucenie AI po pominięciu przez DJ-a liczone jako „pominięte”), 3-B4 (wyjątek w pierwszym kroku nocnej czystki blokuje
  resztę), 4-B2 / 5-J2 (akcje na surowym `partyCode` z formularza — 500 przy pustym), 4-B3 (cache planu czyszczony przed commitem),
  5-B1 (kod bingo za pole zagrane sekundy po „Zakończ grę”), 5-B2 (`\u0000` w tytule wieczoru → 500), 6-B1 (`PlanService.ownPlan`
  może zapamiętać „Free” na 10 min nowemu DJ-owi), 7-B2 / 7-B3 (panel: spóźniona historia przełącza widok; wiersz przestaje reagować
  na klawisze po odrzuconym Enter/S), 8-B1 (`deck-agent` po zmianie imprezy wysyła stare piosenki), 8-B2 (uszkodzony plik Serato
  → cały nieczytelny).

### P3 — do decyzji właściciela

- **1-S4** usunięcie konta bez pytania o hasło (zmiana hasła pyta — z powodu sesji na cudzym urządzeniu).
- **5-S1** „⭐ Do „Koniecznie zagrać”” zmienia listę gospodarzy z samym uprawnieniem WISHES (inna droga wymaga HOST_LISTS); test
  `StaffPermissionEndpointsTest.java:153` utrwala obecne zachowanie.
- **6-S2** globalny limit złych kodów parowania pozwala zablokować parowanie wszystkim na 10 min (świadoma decyzja w Javadocu).

### P4 — wydajność i jakość (przy okazji)

Wydajność (nic pilnego przy dzisiejszym ruchu): 2-W1…W4 (sesja w bazie dla nieznanego tokenu `/w/`, `/k/`; demo bez cache),
5-W1…W4 (listy z formularzy bez zbiorów; `/s/{token}` bez cache), 6-W1…W3 (`LogTally` na `AppenderBase` z `synchronized`; logo z
parametrem omija Cloudflare), 8-W1…W3 (`deck-agent` ponawia co 3 s bez narastania; brak indeksów tylko przy nocnych czystkach).
Jakość: głównie komentarze sprzeczne z kodem (3-J2, 3-J5, 3-J7, 4-J4, 4-J6, 7-J1, 8-J4 — część w miejscach ważnych dla
bezpieczeństwa), martwy kod (4-J2, 4-J3, 4-J5), powielona kontrola administratora (1-J3), `EveningSummaryService` 807 linii (5-J5).

## Czego przegląd nie objął

- Niczego nie uruchamiano (równolegle pracowało 8 recenzentów): uwagi „prawdopodobne” / „do sprawdzenia” — 1-S1, 1-S3 (współbieżność),
  7-S1, 7-B1, 8-S2, 8-S4 — potwierdzi test przy poprawce. 6-S3 i 6-S4 recenzent odtworzył w izolowanej próbie na OpenJDK 21.
- Szablony (70 plików) sprawdzone wzorcami (XSS/CSP/CSRF) i wybiórczo, nie linia po linii; dostępność — tylko gdzie psuje działanie.
- Wersje zależności oceniane z pamięci, bez skanera podatności (Dependabot — do sprawdzenia, czy obejmuje `deck-agent`).
- Konfiguracja Railway, Cloudflare i kubełka R2 (poza repozytorium); treść szablonów promptów `prompts/*.txt`.
- Zapis atrybutów sesji wewnątrz `Callable` (dyspozycja async) do Spring Session JDBC — działa na produkcji, nie potwierdzone testem.

## Proponowana kolejność pracy

1. Jedna gałąź „bezpieczeństwo P1”: 8-S6 (skrypt kopii), 1-S3 (limiter + test współbieżny), 6-S3 + 6-S4 + 6-W1 (parser + testy),
   1-S1 (wyjątek healthchecka po ścieżce + test). Potem przegląd tej gałęzi i wydanie.
2. Druga gałąź: P2 (głównie jednolinijkowe poprawki z testami).
3. Decyzje P3 — od właściciela.

## Poprawione (2026-12-05, na słowo właściciela)

Gałąź `claude/peaceful-clarke-1vy9uv`. Każda zmiana zachowania z testem.

**P1 (średnie):**
- **8-S6** — `tools/db-backup/backup.sh` i ręczny `pg_dump` w `docs/database-backup.md`: `--exclude-table-data='spring_session*'`
  (tabele zostają, bez wierszy; po odtworzeniu wszyscy logują się na nowo). Sprawdzone na próbnej bazie PostgreSQL 16. Szyfrowanie
  (decyzja właściciela: „jak uważasz”): `age` do klucza publicznego ze zmiennej `AGE_RECIPIENT`, plik `.dump.age`; bez zmiennej
  jak dotąd, z linią w logu. Klucz prywatny tylko u właściciela — kroki w `docs/database-backup.md` („Encrypt the copies”). Skrypt
  sprawdzony z zastępczym `aws`: zaszyfrowana kopia otwiera się kluczem, zły klucz → `BACKUP FAILED`.
- **1-S3** — `LoginLimiter.tryPassword`: sprawdzenie i policzenie próby w jednym kroku (`synchronized`), przed bcryptem; dobre hasło
  oddaje próbę (`succeeded`). Logowanie, potwierdzenie konta, zmiana hasła. Pozostałe liczniki limitera też pod tą blokadą (1-B1).
  Test: 256 równoległych prób → dokładnie 10 przepuszczonych.
- **6-S3 / 6-S4** — `DjLibraryParser`: limit głębokości dowolnych elementów (`MAX_ELEMENT_DEPTH`), tempo z wykładnikiem
  (`|scale| > 20`) pomijane. Testy z plikiem 40 000 zagnieżdżeń i `1E-40000000` / `1E-999999999`.
- **1-S1** — `OriginGuardFilter`: wyjątek healthchecka tylko dla `GET /privacy` bez zapytania i po surowym nagłówku `Host`, nigdy po
  `getServerName()` (`X-Forwarded-Host` / `Forwarded`). Uwaga: zmiana Healthcheck Path w Railway wymaga zmiany
  `RAILWAY_HEALTHCHECK_PATH`.

**Decyzje właściciela:**
- **1-S4** — „Usuń konto” konta z hasłem pyta o obecne hasło (karta „Twoje konto”, `AccountController`, limity jak przy logowaniu);
  menu prowadzi do karty. Konto Google — jak dotąd pytanie w menu (nie ma naszego hasła).
- **5-S1** — „⭐ Do Koniecznie zagrać” wymaga też HOST_LISTS (jak „Użyj na imprezie”); bez niego przyciski się nie pokazują.
- **6-S1** (z 6-S2) — globalny licznik złych kodów parowania w osobnym cache (zalew adresów go nie wyzeruje), klient IPv6 po /64.
- **6-S2** — kod parowania: 8 znaków Crockford Base32 (2^40, np. `K7RM-4XQP`; myślnik, spacje, małe litery, O/I/L czytane jak
  należy). Limit dla wszystkich zostaje, ale 100 000 na 10 min zamiast 1000: bez niego kod odgadłby atak z tysięcy sieci IPv6 /64
  (każda to osobny klient), a przy nim zalew sprawdza się tylko z ogromnej liczby adresów. Stary deck-agent wysyła kod, jak go
  wpisano — działa z nowym; nowe wydanie zmienia tylko podpowiedź i szerokość pola.

**P2 (niskie):** 2-S1 (👍 tylko na prośby sprawdzone przez AI, `SongRequestRepositoryIT`), 4-S1 (5 zmian kodu imprezy na dobę),
1-S2 (20 „Nie pamiętam hasła” na godzinę z jednego klienta, przed kolejką), 1-B2 (log i komentarz `Mailer` bez obietnicy ponowienia),
2-S2 (okna 👍/odpowiedzi/bingo osobno dla każdej imprezy, życzenia osobno dla każdego linku; idą za nowym kodem), 6-S5 (odczyt logo
z limitem czasu 1 min — `Bounded` biblioteki), 3-B3 (alarm „Gemini nie działa” powtarzany co 6 h przez całą awarię), 3-B5
(`Texts.oneLine`: U+2028/U+2029/U+0085/NBSP), 3-B4 (kroki nocnej czystki niezależne), 4-B3 (cache planu czyszczony po commicie),
5-B1 (zagranie po końcu gry bingo nie zaznacza pola), 5-B2 (znaki sterujące w tytule wieczoru), 6-B1 (`PlanService` czyta plan do
cache w jednym kroku), komentarze i martwy kod: 1-J1, 1-J2, 2-J1, 3-J5, 4-J3, 4-J4, 4-J5, 4-J6.

**Przeglądarka (szczegóły: koniec `07-frontend.md`):** 7-S1 (kiosk wraca na publiczne `/k`, po sekrecie tylko przy 404 — zgubione
ciasteczko), 7-B1, 7-B2, 7-B3 (zdarzenie `s2p:form-refused`), 7-B4, 7-J1; każda zmiana ze scenariuszem przeglądarkowym.
`kiosk-full-fits-820x1180` pada w kontenerze chmurowym tak samo na `main` (i bez fontu Inter) — nie od tych zmian, do sprawdzenia
osobno.

**deck-agent:** 8-S1 (`http://` podnoszone do `https://`, poza localhost i adresami prywatnymi IPv4 — test w sieci lokalnej działa),
8-S3 (`html.disable` w etykietach Swing), 8-B1 (nowy token czyści czekające piosenki), 8-B2 (`SeratoSessions`: granica bez
przepełnienia), 8-W1 (ponowienia 3 → 60 s). Wymaga nowego wydania agenta.

**Nie zrobione (świadomie):** 4-B2 / 5-J2 (akcje na surowym `partyCode` przy pustym polu — dotyczy tylko stron sprzed wielu imprez,
bezpieczeństwa nie łamie; zmiana w ~30 metodach), 3-B1, 3-B2, 3-S1 (prompt — osobna praca z pomiarem na Gemini), wydajność 2-W*,
5-W*, 6-W*, 8-W2/W3 (nic pilnego przy obecnym ruchu), pozostałe J.

**`kiosk-full-fits-820x1180` lokalnie (2026-12-06, Windows, Chrome headless, strony tej gałęzi świeżo wyrenderowane przez
`check.py all`):** przechodzi — samodzielnie (`check.py browser -t kiosk-full-fits-820x1180`) i w pełnym przebiegu (560
scenariuszy, 0 błędów). Układ kiosku na tablecie w pionie jest dobry; błąd w chmurze to sprawa kontenera, nie kodu.
