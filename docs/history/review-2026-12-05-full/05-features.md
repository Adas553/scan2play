# Obszar 5 — bingo, ankiety, życzenia, podsumowania, trendy, raport

### `service/BingoService.java`
Sprawdzone: IDOR (każda operacja DJ-a po `party_code = ? AND id = ?`; karta gościa po tokenie sesji), SQL (tylko stałe w
konkatenacji), blokady (start pod wierszem imprezy, karta pod wierszem gry, wymiana pod wierszem karty, wygrana `code IS NULL AND
swaps = ?` + unikalny indeks), limity (`MAX_GAMES`, `MAX_CARDS`, `MAX_WINS`, `LIMIT` w każdym odczycie), indeksy V88/V83/V89, pamięci
(rozmiary, unieważnianie po commicie). Wcześniejsze przeglądy bingo (`review-2026-11-29-*`, `review-2026-11-30-*`) zamknęły większość
spraw; poniżej tylko to, czego tam nie ma.
- **[B][niski] 5-B1 — zagrania odczytane przez „starą” (jeszcze trwającą) grę zostają w pamięci po „Zakończ grę” i liczą się zakończonej
  grze.** `src/main/java/com/scan2play/service/BingoService.java:384-392`, `:276-281`, `:637-646`
  Scenariusz: żądanie gościa wzięło z `shownByParty` obiekt `Game` jeszcze trwający (≤ 2 s), DJ klika „Zakończ grę” (`forgetPlays`
  od razu, bo `end` nie ma transakcji), po czym to żądanie woła `plays(game)` → `readPlays` z `to = now + 60 s` i kładzie wynik do
  `playsByGame` na 10 s; kolejne spojrzenia na już zakończoną grę liczą z tej pamięci prośbę „Zagrane” klikniętą kilka sekund po
  końcu → karta pełna po końcu dostaje kod. To samo przy samoczynnym końcu po `RUNS_FOR` (tam nikt nie czyści pamięci). Okno sekund,
  skutek: nagroda za pole zagrane po końcu. Poprawka: w `cardOf` (i liście DJ-a) odrzucać `play.at()` po `game.endedAt()`, albo klucz
  pamięci `(id, endedAt)`. Pewność: prawdopodobne (ścieżka z kodu; nie odtworzone testem).
- **[W][niski] 5-W1 — `distinctArtists` przetwarza każdą linię (regex, `Texts.oneLine`, `LibraryKey.of`) także po osiągnięciu
  `MAX_ARTISTS`.** `src/main/java/com/scan2play/service/BingoService.java:740-752`
  Scenariusz: DJ (lub osoba obsługi z POLLS) wysyła pole `artists` blisko limitu formularza (2 MB, ~1 mln linii) → cała praca na każdej
  linii zamiast `break` po 60; przy odmowie (`tidyArtists` → null) kontroler liczy to drugi raz (`DjBingoController:104`). Tylko
  zalogowany z uprawnieniem, więc niska waga. Poprawka: `break` gdy `artists.size() >= MAX_ARTISTS` przed obróbką linii; opcjonalnie
  limit długości pola w kontrolerze. Pewność: potwierdzone (kod), koszt nie mierzony.
- **[J][niski] 5-J1 — `libraryArtists` nie jest czyszczone po wgraniu nowej biblioteki** — strona bingo podaje stare podpowiedzi do
  10 min (`BingoService.java:188-189`, `:360-373`; `grep libraryArtists` — brak wywołań z `DjLibraryService`). Zgodne z opisem
  („cached 10 min”, `docs/context/05-1k-bingo.md`), więc tylko do rozważenia: publiczne `forgetLibrary(partyCode)` wołane po
  imporcie. Pewność: potwierdzone.
- Znane, bez liczenia: pełny przegląd pamięci `cards` przy `give` i rozmiar `cards` 200 000 (`review-2026-11-29-guest-games.md` P15);
  `swap` na grze z pamięci 2 s (P10 `review-2026-11-29-bingo-swaps.md`, dziś sprawdzane w `swapLocked`); spóźnione kliknięcie przy
  `SWAP_GRACE` (`review-2026-11-30-bingo-swaps-fixes.md` P1, decyzja).

### `controller/BingoView.java`
OK — sprawdzone: plan (`BINGO`) przed wszystkim, sesja tworzona tylko przy trwającej grze i tylko z pełnej strony, limit adresu dla nowej
karty i wymiany, `hasCard` przed limitem (stała karta nie zużywa limitu), wymiana wymaga istniejącej sesji, TV tylko kody niewydane.
Znane: `hasCard` + `card` czytają wiersz dwa razy bez pamięci (`review-2026-11-29-guest-games.md` P15).

### `controller/DjBingoController.java`
OK — sprawdzone: każda akcja przez `sessionHelper.require(partyCode, POLLS)` (403 dla cudzej imprezy, `find` po dokładnym kodzie),
operacje serwisu po `party_code AND id` (brak IDOR na `id`), start wymaga Pro, koniec/wydanie/usunięcie bez planu (zgodne z opisem),
`live` zwraca 404 dla cudzej gry, przekierowanie na stały prefiks `/dj/bingo?party=` z kodem istniejącej imprezy (bez open redirect).
- **[J][niski] 5-J2 — akcje POST używają surowego `partyCode` z formularza, a nie `settings.getPartyCode()`.**
  `src/main/java/com/scan2play/controller/DjBingoController.java:99-107`, `:119-120`, `:132-133`, `:143-144`, `:152-153`
  Scenariusz: `partyCode=` (puste) → `DjSessionHelper.access` bierze domyślny panel i autoryzacja przechodzi, a serwis działa na
  `party_code = ''` → 404 / „not_running” zamiast błędu formularza. Nieszkodliwe (żadna cudza impreza), ale niespójne z `page`/`live`,
  które używają kodu z encji. Poprawka: `String code = sessionHelper.require(...).getPartyCode()` i dalej `code`. Pewność: potwierdzone.

### `service/PollService.java`
OK — sprawdzone: IDOR (każda operacja po `party_code AND id`; głos po `party_code AND id ... FOR UPDATE`), limity (`MAX_POLLS` pod
blokadą wiersza imprezy, `MAX_VOTES` pod blokadą pytania, `MAX_ANSWERS`, długości `QUESTION_MAX`/`ANSWER_MAX`, znaki sterujące
usuwane), zmiana głosu i podwójne kliknięcie (blokada wiersza pytania), edycja tylko nigdy nie zadanego (`opened_at IS NULL` w jednym
`UPDATE`, więc liczniki w pamięci nie zmieniają rozmiaru), samoczynny koniec po `ASKED_FOR` (Java `endOf` i SQL `ENDS` spójne), poprawna
odpowiedź zgadywanki nie trafia do gości przed końcem (`resultsShown`/`answerShown`), pamięci 2 s czyszczone po commicie,
`resultsOf` — jedno zapytanie dla ≤ 30 pytań, `purge` z indeksem `idx_party_poll_created`. `voterOf` — skrót SHA-256 identyfikatora
sesji (identyfikator nie trafia do bazy).
- Znane, bez liczenia: ponowne zadanie zakończonej zgadywanki — strażnik jest w kontrolerze (`DjPollsController:169`), nie w serwisie
  (`review-2026-11-29-guest-games.md` P5, poprawione); serwisowe `ask` sam go nie sprawdza — patrz 5-J3.

### `controller/PollView.java`
OK — sprawdzone: plan `POLLS`, wyniki ukryte / zgadywanka w trakcie nie trafiają do modelu w ogóle (nie tylko ukryte CSS), sesja
tworzona przed rysowaniem strony tylko przy zadanym pytaniu (CSRF dla gościa bez sesji — „Mind” 1), TV pomija pytanie z `onTv=false`.
Jedno zapytanie po kluczu głównym (`choiceOf`) na wejście gościa z sesją, gdy pytanie jest pokazywane — do przyjęcia.

### `controller/DjPollsController.java`
OK — sprawdzone: każda akcja przez `require(partyCode, POLLS)`, tworzenie/edycja/zadanie wymagają Pro, koniec/wyniki/TV/usunięcie bez
planu (zgodne z opisem), `GET /{id}/results` z kodem z encji (404 dla cudzego pytania), `correctOf` waliduje indeks poprawnej odpowiedzi.
- **[J][niski] 5-J3 — reguła „zakończonej zgadywanki nie zadaje się ponownie” sprawdzana poza blokadą i poza serwisem.**
  `src/main/java/com/scan2play/controller/DjPollsController.java:169-173`, `src/main/java/com/scan2play/service/PollService.java:279-287`
  Scenariusz: odczyt stanu w kontrolerze, potem osobna transakcja `ask`; każde przyszłe wywołanie `PollService.ask` z innego miejsca
  (np. „Zadaj” z panelu) ominie regułę. Dziś jedyne wywołanie to ten kontroler, więc bez skutku. Poprawka: przenieść warunek do
  `PollService.ask` (po `lockParty`, z wynikiem-enumem jak `Edited`). Pewność: potwierdzone (kod), skutek tylko potencjalny.
- To samo co 5-J2: POST-y używają surowego `partyCode` z formularza (`:103`, `:112`, `:132`, `:143`, `:167-173`, `:182-219`).
- **[W][niski] 5-W2 — lista `answer` bez limitu liczby pól przed obróbką.** `src/main/java/com/scan2play/controller/DjPollsController.java:98`,
  `:128`, `PollService.java:479-484`
  `tidyAnswers` przetwarza (regex + `Texts.oneLine`) każde z dowolnie wielu pól, choć bierze 4. Tylko zalogowany z POLLS; limit
  formularza Tomcata ogranicza całość. Poprawka: `break`, gdy `answers.size() >= MAX_ANSWERS`, i/lub odrzucić > 10 pól. Pewność:
  potwierdzone, waga niska.

### `service/WishService.java`
OK — sprawdzone: IDOR (operacje DJ-a po `party_code AND id`; gość tylko po tokenie 128 bitów z `CodeGenerator.generateSecret`, długość
≤ 32 sprawdzana przed zapytaniem), limity (`MAX_WISHES` w jednym `UPDATE … wish_count < ? RETURNING` — współbieżne wpisy nie
przekroczą, `MAX_OPEN_EVENTS`/`MAX_EVENTS` pod blokadą wiersza imprezy, także przy „Wznów”), długości (`SONG_MAX` 150, `NAME_MAX` 80,
klucz 200+1+200 = `varchar(401)` V68), data „dziś” w strefie Polski, `eventsOf`/`wishes` z `LIMIT`, indeksy V68
(`idx_wish_event_party_date`, PK `(event_id, wish_key)`), purge z datą i `created_at`. CSV przez `EveningSummaryService.cell`
(sprawdzone przy tej klasie niżej).
- **[J][niski] 5-J4 — `lockParty` przez `queryForObject` rzuca `EmptyResultDataAccessException` (500), gdy imprezy nie ma.**
  `src/main/java/com/scan2play/service/WishService.java:187-189`
  Dziś nieosiągalne (kontroler sprawdza imprezę przez `require`), ale inaczej niż `BingoService`/`PollService.lockParty`, które zwracają
  `false`. Poprawka: ten sam wzorzec (`queryForList(...).isEmpty()`). Pewność: potwierdzone, skutek tylko potencjalny.

### `controller/DjWishesController.java`
Sprawdzone: `require(partyCode, WISHES)` w każdej akcji, Pro dla tworzenia/wznowienia/linku/motywu/„⭐”, usunięcie i zamknięcie bez planu
(udokumentowane), CSV z kodem z encji, nazwa pliku z daty (bez wstrzyknięcia nagłówka), data w granicach dziś … +732 dni, „⭐” tylko
dla piosenek, które wydarzenie ma (formularz nie zapisze dowolnego tekstu do listy gospodarzy).
- **[S][niski] 5-S1 — „⭐ Do „Koniecznie zagrać”” zmienia listę gospodarzy imprezy (`host_wanted`) z samym uprawnieniem WISHES, bez
  HOST_LISTS.** `src/main/java/com/scan2play/controller/DjWishesController.java:257-279`
  Scenariusz: osoba obsługi z WISHES, bez HOST_LISTS, klika „⭐ Dodaj 10 najczęstszych” → piosenki gości trafiają do listy, którą AI
  przepuszcza dziś wieczorem. Dla „Plan imprezy” → „Użyj list na imprezie” ta sama zmiana wymaga HOST_LISTS (`docs/context/05-1i-wishes.md:85`),
  więc reguła jest niespójna. Zakres ograniczony (tylko piosenki z życzeń wydarzenia, obsługa to zaufane osoby). Poprawka: wymagać też
  HOST_LISTS (`access.may(HOST_LISTS)` → inaczej 403 i przycisk ukryty w `wishes.html`) albo zapisać decyzję w `05-1h-staff.md`.
  Pewność: potwierdzone (kod); czy to zamierzone — do decyzji właściciela.
- **[W][niski] 5-W3 — `eventSongs::contains` na liście: O(n·m) przy dowolnie długim parametrze `song`.** `DjWishesController.java:264-266`
  500 piosenek wydarzenia × liczba wartości `song` z formularza (bez limitu, poza limitem formularza Tomcata). Tylko zalogowany z WISHES.
  Poprawka: `Set.copyOf(eventSongs)` i `.limit(SongList.MAX_LINES)` na wejściu. Pewność: potwierdzone, koszt nie mierzony.
- To samo co 5-J2 (surowy `partyCode` z formularza w POST-ach).

### `service/EveningSummaryService.java`
Sprawdzone: odczyty ograniczone (`MAX_REQUESTS` = 2000 z `song_requests` i z `evening_song`, `MAX_EVENINGS` = 52, zestaw ≤
`DeckSetService.EVENING_MAX`, bingo ≤ 30), indeksy (`idx_evening_song_party_time`, `idx_party_decision_time`), granice wieczoru 6:00–6:00
w strefie Polski także przy zmianie czasu (`slotCount` 46/50, `slotOf` liczy czas od startu, `eveningOf` zgodne z SQL), link gospodarzy
(128 bitów, 30 dni, długość ≤ 32 sprawdzana, `shareWorks`), CSV (każdy tekst gościa/AI w cudzysłowie, `= + - @ \t` z apostrofem, CR/LF
na spację — ochrona przed formułami), `null` w nazwach (`LibraryKey.of(null)` bezpieczne), dedykacje tylko jako liczba.
- **[B][niski] 5-B2 — tytuł wieczoru ze znakiem NUL (`\u0000`) kończy się błędem 500.** `src/main/java/com/scan2play/service/EveningSummaryService.java:332-342`
  Scenariusz: DJ wkleja tytuł z `\u0000` (`tidyTitle` zamienia tylko `\s+`, znaków sterujących nie) → `saveTitle` → PostgreSQL odrzuca
  bajt 0x00 w `varchar` („invalid byte sequence for encoding UTF8: 0x00”) → wyjątek do użytkownika. Inne pola tego obszaru usuwają
  `\p{Cc}` (`PollService.tidyQuestion`, `WishService.tidyName`, `BingoService.distinctArtists`). Poprawka: `title.replaceAll("[\\p{Cc}\\s]+", " ")`
  (albo `Texts.oneLine`). Tylko zalogowany DJ/obsługa z SUMMARY. Pewność: prawdopodobne (zachowanie PostgreSQL znane; test: `saveTitle`
  z `"a\u0000b"` na bazie `*IT`).
- **[W][niski] 5-W4 — publiczny link gospodarzy liczy całe podsumowanie przy każdym wejściu, bez pamięci i limitu.**
  `EveningSummaryService.java:241-261`, `:369-371`, `:541-549`, `:681-707`; wywołanie `SharedSummaryController.java:43-55` (obszar 2)
  Każde `GET /s/{token}`: 2 zapytania po ≤ 2000 wierszy, dopasowanie do biblioteki, zestaw ≤ 1000 i pętla żądań × zestaw. Link jest
  tajny (128 bitów), więc ryzyko to tylko link, który „wyciekł” i jest odświeżany masowo. Poprawka (jeśli potrzebna): pamięć
  `Summary` na (impreza, wieczór) kilka minut dla wieczorów zakończonych albo limit adresu jak dla gości. Pewność: potwierdzone (kod),
  koszt nie mierzony.
- **[J][niski] 5-J5 — klasa ma 807 linii i łączy cztery odpowiedzialności** (odczyt wieczoru z dwóch źródeł, liczenie `Summary`, CSV,
  tytuł/link gospodarzy). Logika jest czysta i statyczna (dobrze testowalna, `EveningSummaryServiceTest`), więc tylko do rozważenia przy
  następnej zmianie: CSV (`toCsv`, `cell`, `waitedMinutes`, `artistOf`/`titleOf`) do osobnej klasy — używa jej też `WishService.toCsv`.
  Pewność: potwierdzone.

### `entity/EveningSummaryEntity.java`
OK — sprawdzone: zgodna z V61/V64 (długości, `uk_evening_summary_party_evening`, unikalny `share_token`), `morningSentAt` tylko do
odczytu, zapisy wyłącznie przez upserty repozytorium (brak `save(...)` w kodzie — `grep`), `shareWorks` wymaga tokenu i daty.

### `repository/EveningSummaryRepository.java`
OK — sprawdzone: wszystkie natywne zapytania z parametrami (bez sklejania), upserty `ON CONFLICT` (tytuł, link, poranny e-mail —
`claimMorning` jednokrotny przy dwóch przebiegach), `LIMIT` w odczytach list, indeksy V61/V63 pod każde `WHERE`, purge partiami.
`deleteEveningsBefore` bez indeksu na `evening_summary(evening)` — tabela mała (wiersz tylko dla nazwanego/udostępnionego/wysłanego
wieczoru), raz na dobę; bez uwagi. `guestRequestsSince` z `IN (:partyCodes)` — rozmiar listy ocenia `AdminReportService` niżej.
  Uzupełnienie do 5-S1: `DjEventPlanController.java:154` dla „Użyj list na imprezie” woła `require(partyCode, HOST_LISTS)`;
  `StaffPermissionEndpointsTest.java:153` testuje must-play tylko z WISHES — czyli obecne zachowanie jest utrwalone testem, ale
  nigdzie nie opisane jako decyzja.

### `service/SongTrendsService.java`
OK — sprawdzone: jedno zapytanie z `LIMIT 50 001` (ślad obcięcia w raporcie), wyłączenia imprez jako parametr (`string_to_array(?)`,
bez sklejania), tylko to, co AI przepuściło, bez dodanych przez DJ-a i dema, próg anonimowości `MIN_PARTIES_PER_SONG` = 3 (piosenka
z jednej imprezy nie trafia do listy), `belowMinimum` tylko jako znacznik (lista widoczna dziś wyłącznie właścicielowi — opisane),
podział 28 dni na dwie połowy bez dziury (każdy wiersz w jednej), wywołanie raz dziennie (raport) i z podglądu właściciela.
Indeks `idx_song_requests_requested_at`. Testy `SongTrendsServiceTest`, `SongTrendsIT`.

### `service/AdminReportService.java`
OK — sprawdzone: wysyłka „raz dziennie” przez warunkowy `UPDATE email_status` (dwa przebiegi / dwa serwery przy wdrożeniu wyślą raz),
zwrot roszczenia i liczników logu przy błędzie (`finally`), `Mailer.send` synchroniczny (wynik oznacza przyjęcie przez Brevo), e-mail
bez adresów, imion i tytułów wieczorów (`withoutContacts` dla HTML i osobny `emailText`), linie logu to wzorce komunikatów bez
argumentów (`LogTally.message`), `lastFailure` to stałe teksty (`Mailer.record`), `guestRequestsSince` z ≤ 50 kodami, imprezy ≤ 50
(+3 na demo), harmonogram w strefie Polski bez przejścia przez północ, pula harmonogramu 2 wątki (`application.properties:130`).
Koszt: do 50 × `summarize` (2 × ≤ 2000 wierszy) + trendy — raz dziennie; przy trwałej awarii budowy ponawiane co 5 min przez 3 h
(36 razy) — do przyjęcia.
- **[J][niski] 5-J6 — `sendOnce` łapie tylko błąd budowy; wyjątek z `logTally.take()` (przed `try`) zostawiłby dzisiejsze roszczenie
  bez zwrotu.** `src/main/java/com/scan2play/service/AdminReportService.java:239-245`
  `take()` to operacja w pamięci, praktycznie nie rzuca — więc tylko porządek: `take()` do środka `try`. Pewność: potwierdzone (kod),
  skutek mało prawdopodobny.

## Podsumowanie obszaru

**Liczby uwag (nowe):** 13 — S: 1 (niski), B: 2 (niski 2), W: 4 (niski 4), J: 6 (niski 6). Wysokich i średnich brak.
Znane sprawy (bez liczenia): pełny przegląd pamięci `cards` przy „Wydane” i jej rozmiar, podwójny odczyt karty, `swap` na grze z pamięci
2 s, spóźnione kliknięcie przy `SWAP_GRACE`, ponowne zadanie zakończonej zgadywanki — wszystkie z `review-2026-11-29-*` / `-11-30-*`.

**Ogólnie:** obszar jest w dobrym stanie. Autoryzacja jest spójna (każda akcja DJ-a przez `require(partyCode, uprawnienie)`, każde
zapytanie po `party_code AND id` — IDOR na `id` niemożliwy; goście tylko po tokenie sesji lub sekrecie 128 bitów), SQL wyłącznie
parametryzowany, wszystkie odczyty ograniczone, limity liczone pod blokadami wierszy, pamięci czyszczone po commicie, CSV chroniony
przed formułami, e-mail właściciela bez danych osobowych. `th:utext` / `th:inline` w szablonach tego obszaru — brak.

**Najważniejsze:**
1. **5-S1** — „⭐ Do „Koniecznie zagrać”” zmienia listę gospodarzy (`host_wanted`, przepuszczaną przez AI) z samym WISHES, a „Użyj list
   na imprezie” wymaga do tego HOST_LISTS — niespójne uprawnienia obsługi; do decyzji właściciela (wymagać HOST_LISTS albo opisać).
2. **5-B1** — zagrania policzone przez obiekt gry sprzed „Zakończ grę” zostają do 10 s w pamięci i mogą dać kod za pole zagrane po końcu
   (okno sekund; poprawka: w `cardOf` odrzucać zagrania po `endedAt`).
3. **5-B2** — tytuł wieczoru z `\u0000` → 500 (jedyne pole obszaru, które nie usuwa `\p{Cc}`).
4. **5-W4** — publiczny link `/s/{token}` liczy całe podsumowanie przy każdym wejściu, bez pamięci i limitu (ryzyko tylko przy
   wycieku linku).
5. **5-J2** — POST-y kontrolerów bingo/ankiet/życzeń używają surowego `partyCode` z formularza zamiast kodu z encji zwróconej przez
   `require` (puste pole → autoryzacja na domyślny panel, operacja na `''`); nieszkodliwe, ale niespójne.
6. **5-W1 / 5-W2 / 5-W3** — obróbka list z formularza DJ-a (artyści bingo, odpowiedzi ankiety, piosenki „⭐”) bez wczesnego `break` /
   `Set`; tylko dla zalogowanych z uprawnieniem.

**Czego nie sprawdziłem:** niczego nie uruchamiałem (zgodnie z promptem) — 5-B1 i 5-B2 nie odtworzone testem (proponowane: test
`BingoServiceTest` z grą zakończoną i zagraniem po końcu w pamięci; `saveTitle("a\u0000b")` w `EveningSummaryIT`); kosztów 5-W1…W4
nie mierzyłem. Szablony i JS (`bingo.js`, `guest-bingo.js`, `polls.js`, `wishes-list.js`) tylko `grep` na `utext` — pełna ocena w
obszarze 7; kontrolery gościa (`GuestBingoController`, `GuestPollController`, `WishController`, `SharedSummaryController`) czytane tylko
w zakresie przepływu — ocena w obszarze 2; `DjSummaryController` (wywołujący `EveningSummaryService`) — obszar 4; zapytania
`SongRequestRepository.findEvenings` / `findRequestedBetween` — obszar 3.
