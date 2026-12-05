# Obszar 8 — baza, program DJ-a, budowa

Przegląd 2026-12-05, tylko odczyt kodu (bez Mavena, bez bazy). Prefiks uwag: `8-`.

## Program DJ-a (`deck-agent/`)

### `deck-agent/pom.xml`
- OK — zależności: `sqlite-jdbc` 3.47.1.0 (po poprawce CVE-2023-32697 z 3.41.2.2), `flatlaf` 3.5.4, JUnit 6.0.3 (test); wtyczki
  przypięte wersjami. Brak znanych podatności w tych wersjach (sprawdzone z pamięci, nie skanerem — do sprawdzenia `mvn
  org.owasp:dependency-check-maven:check` albo Dependabot).

### `deck/Main.java`
- OK — sprawdzone: wątki (rozmowy z serwerem na wątku `zagrane-samo`, okno przez `invokeLater`), jedna kopia (`SingleInstance` przed
  czymkolwiek), tryb konsoli (`--pair` bez kodu → `WRONG_CODE`, wyjście 1).
- **[J][niski] 8-J1 — wybór folderu („Wskaż folder historii…”) robi I/O na wątku Swinga (EDT).** `deck-agent/src/main/java/com/scan2play/deck/Main.java:93-101`
  Scenariusz: `onFolder` jest wołany z `Window.pick()` na EDT; `settings.folder(folder)` zapisuje plik, `holdsAHistory` listuje
  katalogi (`NewestFile.in`) i stat-uje pliki — na wolnym dysku sieciowym / zewnętrznym okno zamiera na ten czas. Poprawka: zapis i
  sprawdzenie na `looks`, wynik do okna przez `invokeLater`. Pewność: potwierdzone (ścieżka), wpływ mały (zwykle milisekundy).

### `deck/Settings.java`
- OK — sprawdzone: token w `~/.scan2play/zagrane.properties`, plik tymczasowy `rw-------` przed zapisem, folder `rwx------`, zamiana
  atomowa; na Windows profil użytkownika. Zapis z dwóch wątków (EDT: folder; `looks`: parowanie) bezpieczny — każdy ma własny plik
  tymczasowy, `Properties.store` synchronizuje na obiekcie.

### `deck/ServerClient.java`
- OK — sprawdzone: przekierowania wyłączone (`Redirect.NEVER` — token `Bearer` nie idzie za przekierowaniem), limity czasu 10/15 s,
  `NumberFormatException` z `Json` łapane jako `IllegalArgumentException`, 401 → odłączenie, 403 tylko z `{"error":"plan"}` = brak
  Pro (403 Cloudflare'a = nieudane wywołanie).
- **[S][niski] 8-S1 — serwer wpisany z `http://` jest przyjmowany; token leci wtedy otwartym tekstem.** `deck-agent/src/main/java/com/scan2play/deck/ServerClient.java:99-104`
  Scenariusz: DJ w „Zmień serwer” wpisuje `http://www.scan2play.com.pl` (albo ktoś mu podyktuje) → `stripSlash` zostawia `http`,
  parowanie i każde `/api/device/plays` niesie `Authorization: Bearer <token>` bez TLS (produkcja i tak przekierowałaby na https —
  ale przekierowania są wyłączone, więc wywołanie kończy się `FAILED` dopiero po wysłaniu nagłówka). Poprawka: dla hostów innych niż
  `localhost`/`127.0.0.1` wymusić `https://` (zamienić schemat albo odmówić). Pewność: potwierdzone (kod); wymaga działania samego DJ-a.

### `deck/Agent.java`
- OK — sprawdzone: partia ≤ 20 (= `DeckHistoryService.MAX_PLAYS`), kolejka ≤ 200, „żyje” raz na minutę, ponowienia co 3 s przy
  błędzie mieszczą się w `DjDeviceService.CALLS_PER_MINUTE` = 30, 400 → porzucenie partii (bez pętli), `tick`/`disconnect`
  synchronizowane, `sources`/`picked` volatile.
- **[B][niski] 8-B1 — piosenki czekające z poprzedniego parowania idą do nowej imprezy.** `deck-agent/src/main/java/com/scan2play/deck/Agent.java:131-136,192-198`
  Scenariusz: program chodzi kilka dni (zasobnik); panel odłącza komputer (401 → token skasowany, `waiting` zostaje, do 200
  piosenek), DJ paruje z imprezą następnego dnia → pierwsza partia to piosenki z poprzedniej nocy, wysłane jako zagrane na nowej
  imprezie. Serwer odcina piosenki starsze niż `DeckHistoryService.OLDEST` przy „ostatniej piosence”, a prośby młodsze od piosenki
  nie są oznaczane, a `DeckSetService.keep` też odcina starsze niż `TONIGHT` (= `OLDEST`) — szkoda tylko, gdy nowe parowanie
  przypada w tym oknie (dwie imprezy jednego wieczoru: piosenki pierwszej w secie drugiej). Poprawka: `waiting.clear()` przy nowym tokenie (`token != lastToken`). Pewność: prawdopodobne.
- **[W][niski] 8-W1 — przy niedostępnym serwerze ponowienie co 3 s bez odstępu rosnącego.** `deck-agent/src/main/java/com/scan2play/deck/Agent.java:134-136`
  Scenariusz: `FAILED`/`TOO_MANY` z niepustą kolejką → `send` przy każdym `tick` (20 wywołań/min z każdego komputera), także przy 429
  („Serwer prosi o chwilę przerwy”, a program pyta znowu za 3 s). Mieści się w limicie 30/min, ale po awarii Railway wszystkie
  komputery uderzają naraz. Poprawka: po 429/`FAILED` następne wywołanie najwcześniej po 30–60 s. Pewność: potwierdzone (kod).

### `deck/Json.java`
- OK — sprawdzone: cudzysłowy i znaki sterujące uciekane, pola cięte do 500 jednostek UTF-16 bez rozcinania pary zastępczej (zgodne z
  `DeviceApiController.DECK_FIELD_MAX`, który też liczy `length()`), `\u` z ucięciem → -1, zła cyfra → `NumberFormatException`
  łapany wyżej.
- **[J][niski] 8-J2 — dwa komentarze Javadoc jeden po drugim; pierwszy („The songs as the server takes them…”) wisi nad
  `FIELD_MAX`, a nie nad `plays()`.** `deck-agent/src/main/java/com/scan2play/deck/Json.java:35-43` Poprawka: przenieść nad `plays`.
  Pewność: potwierdzone.

### `deck/HistorySource.java`, `deck/Played.java`, `deck/NewestFile.java`, `deck/Xml.java`
- OK — sprawdzone: `Played.fromEpoch` (ms / s / sekundy od 2001), `identity` z czasem, `Xml.unescape` z `Character.toString` łapiącym
  zły punkt kodowy (`IllegalArgumentException`), brak XXE (żaden parser XML — regex).

### `deck/VirtualDjHistory.java`
- OK — sprawdzone: czytany tylko najnowszy `.m3u` (jeden dzień), `lastplaytime` ≤ 15 cyfr, regex `<(\w+)>(.*?)</\1>` bez
  katastrofalnego cofania (leniwy, jedna linia), BOM zdjęty.

### `deck/SeratoSessions.java`
- **[B][niski] 8-B2 — przepełnienie `int` przy uszkodzonej długości kawałka czyni cały plik sesji nieczytelnym.** `deck-agent/src/main/java/com/scan2play/deck/SeratoSessions.java:86-93,103-117`
  Scenariusz: kawałek z długością ≥ 2^31 − i − 8 (bajt uszkodzony, bit najwyższy ustawiony) → `i = Integer.MAX_VALUE`, warunek
  `i + 8 <= to` przepełnia się do liczby ujemnej i jest prawdziwy → `data.get(MAX_VALUE)` rzuca `IndexOutOfBoundsException` →
  `Agent` pokazuje „nie da się odczytać” i nie wysyła także piosenek sprzed uszkodzenia. Poprawka: pętla na `long` (`while (i + 8L
  <= to)`) albo `break`, gdy `i + 8L + length > to`. Pewność: potwierdzone (arytmetyka); w praktyce tylko przy uszkodzonym pliku.

### `deck/Serato4Database.java`
- OK — sprawdzone: SQLite tylko do odczytu, `busy_timeout` 3 s, jedna transakcja odczytu (spójny obraz), `LIMIT 2000`, nazwy tabel
  w `PRAGMA table_info(...)` stałe (nie z danych), liczniki odtworzeń (`givePlays`) liczone od pierwszego odczytu sesji.

### `deck/DjayLibrary.java`
- OK — sprawdzone: zapytanie z parametrem, `LIMIT 2000`, dekoder TSAF z limitem zagnieżdżenia 16, każdy błąd bufora
  (`BufferUnderflow`, `IndexOutOfBounds`) łapany jako `RuntimeException` i wpis pominięty; 3 nieczytelne z rzędu → błąd widoczny w oknie.

### `deck/Platform.java`
- OK — sprawdzone: przegląd folderów ograniczony (głębokość 4, 30 000 folderów, bez dowiązań), PowerShell / `reg` z limitem czasu,
  wyjście czytane po końcu (małe).
- **[S][niski] 8-S2 — `powershell` i `reg` wołane po samej nazwie (wyszukiwanie w PATH / katalogu bieżącym).** `deck-agent/src/main/java/com/scan2play/deck/Platform.java:323-324,354`, `WindowsMedia.java:228-229`
  Scenariusz: Windows szuka pliku wykonywalnego m.in. w katalogu aplikacji i bieżącym; ktoś, kto może pisać w katalogu, z którego
  program startuje, podkłada `powershell.exe` → uruchamia się z prawami DJ-a. Wymaga już zapisu na dysku użytkownika, więc niewielki
  zysk dla atakującego. Poprawka: pełna ścieżka `%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe` i
  `%SystemRoot%\System32\reg.exe`. Pewność: do sprawdzenia (kolejność wyszukiwania `ProcessBuilder` na Windows w JDK 21 — test na
  Windows z podłożonym plikiem w katalogu roboczym). Pokrewne znane: `review-2026-11-25-media-sessions.md` M5 (antywirus).

### `deck/NowPlaying.java`, `deck/WindowsMedia.java`
- OK — sprawdzone: jeden PowerShell na wszystkie aplikacje, kończy się z rodzicem (`Get-Process -Id $parent`) i hakiem zamknięcia,
  ponowne starty z odstępem rosnącym do 10 min, bufor linii ≤ 100, `osascript` z limitem 5 s, lista procesów raz na 10 s;
  `synchronized` na `version/reading/songs`, `last` volatile. Wcześniejsze uwagi: `review-2026-11-25-media-sessions.md`.

### `deck/SingleInstance.java`
- OK — sprawdzone: blokada pliku trzymana przez statyczne pole `Main.running`, kanał zamykany przy błędzie.

### `deck/Window.java`
- OK — sprawdzone: wszystkie zmiany komponentów przez `invokeLater`, listy przebudowywane tylko przy zmianie, długie teksty cięte.
- **[S][niski] 8-S3 — tytuły piosenek trafiają do `JLabel` bez wyłączenia HTML Swinga.** `deck-agent/src/main/java/com/scan2play/deck/Window.java:117-121,383,397,415`
  Scenariusz: plik z tagiem tytułu/wykonawcy zaczynającym się od `<html>` (np. `<html><img src='http://x.example/p.png'>`), zagrany w
  VirtualDJ, albo nazwa prośby oznaczonej przez serwer (`marked`, nazwa od AI) → `longText` → `new JLabel(...)` renderuje HTML: obraz
  ładowany z sieci (zdradza IP komputera DJ-a), wygląd okna podmieniony. Bez wykonania kodu. Poprawka:
  `label.putClientProperty("html.disable", Boolean.TRUE)` w `longText` (i w wierszach „CZYTA”, które niosą tytuł ze Spotify).
  Pewność: potwierdzone (Swing renderuje tekst zaczynający się od `<html>`); prawdopodobieństwo małe.

## Migracje (`src/main/resources/db/migration/V1–V90`)

Sposób: każdy plik przeczytany (bez komentarzy), lista indeksów i ograniczeń zestawiona z zapytaniami natywnymi / JPQL / metodami
pochodnymi repozytoriów (`grep` po `FROM|UPDATE|DELETE <tabela>` w `src/main/java`). Zastosowanych migracji się nie zmienia —
uwagi dotyczą obecnego schematu i następnych wersji.

### V1–V19 (baza, kolejka YouTube/Spotify, sesje, strefy czasu, usunięcie dostawców)
- OK — sprawdzone: V9 usuwa duplikaty indeksów (`idx_owner_id` = UNIQUE `owner_id`; `idx_party_code` = prefiks
  `idx_party_decision_time`); V11 = schemat Spring Session JDBC z indeksem `EXPIRY_TIME` (sprzątanie) i `PRINCIPAL_NAME`; V12 zamienia
  znaczniki na `timestamptz` w strefie serwera (testy: `TimestampMigrationIT`); V18/V19 usuwają wiersze przed `DROP` (testy:
  `SpotifyRemovalMigrationIT`, `YouTubeRemovalMigrationIT`). Tabele usunięte w V19 nie mają już odniesień w kodzie.

### V20–V40 (pominięte/wyczyszczone, push, numery próśb, obsługa, plany, dedykacje, licznik)
- OK — sprawdzone: V28 numeruje wiersze `ROW_NUMBER()` i dopiero potem zakłada częściowy UNIQUE `(party_code, request_number)`
  (`RequestNumberMigrationIT`); V36 przenosi próby w postaci skrótu SHA-256 `owner_id` (`TrialUsedMigrationIT`); V38
  `ON DELETE CASCADE` z `song_requests` + indeks `(song_request_id, id)` pod `IN (:ids)`; V21 UNIQUE `endpoint` + indeks `owner_id`.
- **[J][niski] 8-J3 — `song_requests` i `feedback` nie mają klucza obcego do `party_settings`, w przeciwieństwie do wszystkich
  tabel od V30.** `src/main/resources/db/migration/V1__baseline.sql:16-73`
  Scenariusz: zmiana kodu imprezy i usunięcie konta muszą pamiętać o tych dwóch tabelach ręcznie (`PartyCodeService`: `UPDATE
  song_requests/feedback SET party_code`, testy `PartyCodeChangeIT`, `AccountDeletionIT`) — nowa ścieżka usuwania/zmiany kodu, która o
  nich zapomni, zostawi sieroty bez błędu bazy. Poprawka (opcjonalna, przy okazji): migracja dodająca FK `ON DELETE CASCADE ON UPDATE
  CASCADE` po sprawdzeniu sierot (`SELECT … WHERE party_code NOT IN (SELECT party_code FROM party_settings)`; uwaga na imprezę demo).
  Pewność: potwierdzone (schemat); obecny kod obsługuje oba przypadki.

### V41–V60 (biblioteka DJ-a, logo, plakat, zmiana kodu, harmonogram, kiosk)
- OK — sprawdzone: V49 przestawia FK na `ON UPDATE CASCADE` (logo, obsługa, zaproszenia, biblioteka) i dodaje
  `party_code_retired`; V55 częściowe indeksy harmonogramu (`WHERE … IS NOT NULL`); V56 UNIQUE `kiosk_token`; V60/V79 przepisują
  klucze biblioteki z usunięciem kolizji przed `UPDATE` (`LibraryKeySpellingsMigrationIT`, `LibraryKeyProducerMigrationIT`);
  ograniczenia `CHECK` dla wszystkich wyliczeń plakatu/motywu. `dj_library_track` szukany po `(party_code, title_key = ANY(?))` —
  prefiks PK.

### V61–V77 (podsumowania, e-maile automatyczne, życzenia, limity gości, konta z hasłem, ankiety, plan imprezy)
- OK — sprawdzone: `evening_song` (PK `song_request_id`, indeksy `(party_code, requested_at)` i `(requested_at)` pod oba rodzaje
  zapytań i czystkę), V64 `email_token` z domyślnym `gen_random_uuid()` (encja `insertable = false` — wartość daje baza), V72 UNIQUE
  `email` (serwis zapisuje adres małymi literami: `EmailAddresses.clean`) i częściowe UNIQUE na skrótach tokenów, V74 częściowy
  UNIQUE „jedno pytanie zadane na imprezę”, `CHECK` liczby odpowiedzi i wyboru.
- **[W][niski] 8-W2 — dwie nocne czystki bez indeksu na kolumnie warunku.** `src/main/resources/db/migration/V61__evening_summary.sql:34-46`, `V68__guest_wishes.sql:27-29`
  Scenariusz: `DELETE FROM evening_summary WHERE evening < :before` (UNIQUE `(party_code, evening)` nie pomaga przy warunku bez
  `party_code`) i `DELETE FROM wish_event WHERE event_date < ? OR created_at < ?` (`created_at` bez indeksu, `OR` → pełny skan). Tabele
  są małe (wiersz na imprezę-wieczór / wydarzenie), więc dziś to milisekundy raz na dobę. Poprawka: nic teraz; przy wzroście
  `evening_summary` indeks `(evening)`. Pewność: potwierdzone (schemat vs zapytania), wpływ pomijalny.
- **[W][niski] 8-W3 — `newOrganisers` (statystyki właściciela) sortuje `party_settings` po `created_at` bez indeksu.** `src/main/java/com/scan2play/repository/PartySettingsRepository.java:53`
  Jest tylko częściowy `idx_party_settings_welcome_due (created_at) WHERE welcome_sent_at IS NULL`. Pełny skan tabeli organizatorów
  przy każdym otwarciu `/dj/stats` — dziś setki wierszy. Poprawka: nic teraz; indeks `(created_at)` przy tysiącach kont. Pewność:
  potwierdzone.

### V78–V90 (urządzenia DJ-a, nowości, cisza decku, set, bingo)
- OK — sprawdzone: `dj_device` UNIQUE `token_hash` (`character(64)`, token trzymany jako skrót), FK `ON DELETE/UPDATE CASCADE`,
  częściowy indeks `last_play_at` pod `DeckWatchService`; `deck_play` indeksy `(party_code, started_at DESC)` i `(started_at)` pod
  czystkę partiami (`LIMIT`); V85 częściowy indeks `(party_code, requested_at) WHERE NOT added_by_dj`, V89 `(party_code, played_at)
  WHERE played_at IS NOT NULL` — zgodne z zapytaniami `song_requests … AND NOT added_by_dj` i `party_code = ? AND played_at >= ? AND
  played_at <= ?`; V88 częściowe UNIQUE „jedna gra
  na imprezę” i kodu wygranej w grze, `CHECK` spójności wygranej; V90 `CHECK` 9 komórek bez NULL.
- Zapytania na `party_bingo_card … JOIN party_bingo WHERE b.party_code = ?` idą przez `idx_party_bingo_party` i PK karty — OK.

## Budowa i wdrożenie

### `pom.xml`
- OK — sprawdzone: Spring Boot 4.1.2 (zarządza wersjami sterownika PostgreSQL, Flyway, Caffeine, Spring Session), jawne wersje:
  `google-genai` 1.74.0, `zerodep-web-push-java` 2.1.5, Bootstrap (webjar) 5.3.8, ZXing 3.5.4 (bez `jcommander`, `jai-imageio`),
  JaCoCo 0.8.15; tylko Maven Central; `.mvn/wrapper` z sumą SHA-256 dystrybucji. Znanych podatności w tych wersjach nie znam
  (sprawdzone z pamięci, bez skanera — do sprawdzenia: alerty Dependabota w GitHub albo `dependency-check`).
- **[J][niski] 8-J4 — komentarz przy webjarze Bootstrapa mówi, że CSP „nie wymienia innego hosta dla skryptów i stylów poza
  YouTube’em” — YouTube usunięto (V19), w `config/*` nie ma już „youtube”.** `pom.xml:69-71` Poprawka: skreślić „but YouTube's”.
  Pewność: potwierdzone (`grep -i youtube src/main/java/com/scan2play/config` pusty).

### `.github/dependabot.yml`
- OK — tylko poprawki bezpieczeństwa (decyzja właściciela).
- **[S][niski] 8-S4 — obraz `tools/db-backup` (`postgres:18-alpine` + `aws-cli`) nie jest objęty niczym, co powiadomi o
  podatności; `deck-agent/pom.xml` — do sprawdzenia.** `.github/dependabot.yml:7-19`
  Wpisy `updates` dotyczą `directory: /` (Maven i Actions). Alerty Dependabota dla Mavena idą z grafu zależności, który zwykle widzi
  każdy `pom.xml` w repo (wtedy `deck-agent` z `sqlite-jdbc` jest objęty) — sprawdzić w GitHub: Insights → Dependency graph, czy
  `deck-agent/pom.xml` jest na liście. Obraz Dockera nie ma alertów w ogóle; jest przebudowywany przez Railway (tag pływający), więc
  łatki Alpine przychodzą same przy przebudowie. Poprawka: nic pilnego; ewentualnie wpis `package-ecosystem: docker` dla
  `/tools/db-backup` (tylko alerty, `open-pull-requests-limit: 0`). Pewność: do sprawdzenia.

### `.github/workflows/*.yml`, `.github/scripts/*`
- OK — sprawdzone: akcje przypięte SHA, `permissions: contents: read` (zapis tylko w jobie `release` z `main`, uruchamianym ręcznie),
  wiadomość commita do `deploy-window.sh` przez zmienną środowiska (bez wstrzyknięcia do skryptu), brak sekretów w PR-ach z forków,
  `db-tests` na PostgreSQL 18 jak produkcja, obrazy runnerów przypięte (`ubuntu-24.04`), `concurrency` nie przerywa ręcznego wydania.
- **[S][niski] 8-S5 — wydanie programu DJ-a („zagrane”) bez sum kontrolnych i bez podpisu.** `.github/workflows/deck-agent.yml:136-160`
  Znane: niepodpisane pakiety to decyzja (beta, komentarz w workflow i „Pierwsze uruchomienie” w panelu). Nowe tylko to: DJ nie ma jak
  sprawdzić, że ZIP z wydania jest tym z budowy — brak `SHA256SUMS` w wydaniu ani atestacji. Poprawka (tania):
  `actions/attest-build-provenance` dla trzech ZIP-ów albo plik `sha256sum` w wydaniu i w panelu. Pewność: potwierdzone.

### `tools/db-backup/` (`Dockerfile`, `backup.sh`)
- OK — sprawdzone: zmienne sprawdzane bez wypisywania wartości, `set -eu`, kopia sprawdzana `pg_restore --list` przed wysłaniem,
  plik tymczasowy kasowany `trap`, token R2 tylko zapis do jednego kubełka, retencja 30 dni regułą kubełka, `*.dump` w `.gitignore`.
- **[S][średni] 8-S6 — kopia zawiera żywe sesje (`spring_session`) i leży w R2 niezaszyfrowana: wyciek jednej nocnej kopii daje
  przejęcie zalogowanych DJ-ów na do 14 dni.** `tools/db-backup/backup.sh:35`
  Scenariusz: `pg_dump` bez wyłączeń zrzuca `SPRING_SESSION.SESSION_ID` (to jest wartość ciasteczka sesji, jawnie) i atrybuty
  (kontekst bezpieczeństwa); sesja „Nie wylogowuj mnie” żyje 14 dni od ostatniego użycia (`application.properties:60`). Kto dostanie
  plik (wyciek tokenu R2, błędnie publiczny kubełek, plik pobrany na laptop do próby odtworzenia), ustawia ciasteczko i jest w panelu
  DJ-a. Poza tym w kopii są adresy e-mail, skróty haseł i tokenów — to normalne dla kopii, ale też powód do szyfrowania. Poprawka:
  `pg_dump --exclude-table-data='spring_session*'` (po odtworzeniu DJ-e zalogują się ponownie — i tak pożądane po awarii) oraz
  szyfrowanie po stronie klienta przed wysłaniem (`age -r <klucz publiczny>`; klucz prywatny poza Railway). Pewność: potwierdzone
  (skrypt + schemat V11); prawdopodobieństwo wycieku małe (kubełek prywatny, token o wąskich prawach).
- **[J][niski] 8-J5 — `FROM postgres:18-alpine` bez skrótu obrazu i `apk add aws-cli` bez wersji: każda przebudowa w Railway może
  wziąć inny `pg_dump`/`aws-cli` (np. zmiana sum kontrolnych S3, którą skrypt już raz obchodzi zmiennymi
  `AWS_*_CHECKSUM_*`).** `tools/db-backup/Dockerfile:4-5` Ryzyko: cicha awaria nocnej kopii po przebudowie; łagodzi je to, że skrypt
  kończy się błędem, a `SESSION_HANDOFF.md` śledzi „Backup done”. Poprawka: przypiąć skrót obrazu (i podnosić świadomie) albo
  alarm na brak „Backup done” w logach. Pewność: potwierdzone (plik).

### `Dockerfile` aplikacji / konfiguracja Railway
- Brak w repozytorium (Railway buduje z `pom.xml` swoim builderem; zmienne i ustawienia w Railway) — nie sprawdzane; poza kodem.

## Podsumowanie obszaru

**Uwagi: 16** — wysokich 0, średnich 1, niskich 15.

| Typ | wysoki | średni | niski | razem |
|---|---|---|---|---|
| S — bezpieczeństwo | 0 | 1 | 5 | 6 |
| B — błędy w działaniu | 0 | 0 | 2 | 2 |
| W — wydajność | 0 | 0 | 3 | 3 |
| J — jakość | 0 | 0 | 5 | 5 |

Najważniejsze:
1. **8-S6** (średni) — nocna kopia bazy w R2 jest niezaszyfrowana i zawiera `spring_session`: wyciek jednego pliku daje przejęcie
   sesji DJ-ów („Nie wylogowuj mnie”: 14 dni). Poprawka: `--exclude-table-data='spring_session*'` i szyfrowanie `age` przed wysłaniem.
2. **8-S3** — program DJ-a wkłada tytuły piosenek (tagi plików, nazwy próśb od serwera) do `JLabel` bez `html.disable`: tekst
   zaczynający się od `<html>` renderuje się jako HTML Swinga (obrazy z sieci, podmiana wyglądu).
3. **8-S1** — „Zmień serwer” przyjmuje `http://`, więc token urządzenia może pójść otwartym tekstem; wymusić `https` poza localhost.
4. **8-B1** — piosenki czekające z poprzedniego parowania (do 200) idą do nowej imprezy po ponownym połączeniu; `waiting.clear()` przy
   nowym tokenie.
5. **8-B2** — przepełnienie `int` w parserze sesji Serato przy uszkodzonej długości kawałka czyni cały plik nieczytelnym zamiast
   oddać piosenki sprzed uszkodzenia.
6. **8-S5** — wydanie „zagrane” bez sum kontrolnych / atestacji (poza znaną decyzją o braku podpisu).
7. **8-W1** — program ponawia co 3 s przy 429/awarii serwera bez rosnącego odstępu (mieści się w limicie 30/min, ale po awarii
   wszyscy naraz).

Migracje: indeksy pokrywają zapytania gorących ścieżek (kolejka, limity gościa, urządzenia, set, bingo, ankiety); braki tylko przy
nocnych czystkach i statystykach na małych tabelach (8-W2, 8-W3). `song_requests`/`feedback` bez FK do `party_settings` (8-J3) —
obsłużone ręcznie w `PartyCodeService` i usuwaniu konta, z testami IT.

Czego nie sprawdziłem: nic nie uruchamiane (Maven, testy, baza, Windows/macOS) — zachowanie `ProcessBuilder` na Windows (8-S2),
pokrycie `deck-agent/pom.xml` alertami Dependabota (8-S4) i znane CVE zależności sprawdzone tylko z pamięci, bez skanera; konfiguracja
Railway (builder, zmienne, kubełek R2) poza repozytorium; migracji V1–V60 nie analizowałem pod kątem danych produkcyjnych (są już
zastosowane — oceniany obecny schemat); testy `deck-agent/src/test` tylko wylistowane, nie czytane.

## Poprawione (2026-12-05)

Tylko `deck-agent/`; testy w kopii modułu (`mvn -B -ntp verify`): 103 testy, 0 błędów, 1 pominięty (tylko Windows). Każdy nowy test
był najpierw czerwony na starym kodzie.

- **8-S1** → `ServerClient.stripSlash` przemianowane na `address` (też w `Main`): `http://` zamieniane na `https://`, chyba że host to
  `localhost`, `127.0.0.1` albo `[::1]` (z dowolnym portem; nazwa użytkownika przed `@` się nie liczy — `http://localhost:80@evil…` →
  https). Działa też dla adresu zapisanego wcześniej w `zagrane.properties` (każde wywołanie przechodzi przez `address`). Test:
  `ServerClientTest.aServerTypedWithHttp_isCalledOverHttps_exceptThisComputer`.
- **8-S3** → `Window.longText` (wiersze „Ostatnia piosenka”, „Oznaczone”, „CZYTA”): `html.disable` ustawione przed tekstem; dymek
  (`JToolTip` to osobny komponent, nie dziedziczy `html.disable` etykiety — sprawdzone) dostaje własne `html.disable`, chyba że
  program ustawił swój dymek HTML (Spotify „co zrobić”, znacznik `OWN_TIP`). Test: `WindowTest.aTitleWrittenAsHtml_isShownAsText`.
- **8-B1** → `Agent.tick`: nowy token po wcześniejszym (`lastToken != null`) czyści `waiting`; sprawdzenie tokenu przeniesione przed
  odczyt historii, więc piosenki odczytane w tym samym spojrzeniu idą już do nowej imprezy. Pierwsze parowanie po starcie programu nie
  czyści (piosenki od startu są tej nocy). Test: `AgentTest.aNewPairing_doesNotSendTheEarlierPairingsSongs`.
- **8-B2** → `SeratoSessions.forEachChunk` i `song`: warunek pętli `i + 8L <= to` (long), uszkodzona długość kończy pętlę zamiast
  `IndexOutOfBoundsException`. Test: `HistoryFormatsTest.serato_aDamagedLength_keepsTheSongsBeforeIt` (uszkodzona długość kawałka
  `oent` i pola wewnątrz `adat`).
- **8-W1** → `Agent`: po `FAILED`/`TOO_MANY` następne wywołanie najwcześniej po 3 s, potem 6, 12, 24, 48, dalej co 60 s
  (`FIRST_RETRY_SECONDS`, `LONGEST_RETRY`); każda odpowiedź serwera (OK, brak Pro, odłączono) i nowy token zerują odstęp. Test:
  `AgentTest.aServerDownOrAskingForABreak_isCalledLessAndLessOften`.
