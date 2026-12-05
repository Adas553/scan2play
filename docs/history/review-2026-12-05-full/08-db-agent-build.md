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

