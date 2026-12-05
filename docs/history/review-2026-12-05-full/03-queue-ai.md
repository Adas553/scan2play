# Obszar 3 — kolejka i AI

### `service/SongRequestCommandService.java`
- OK — sprawdzone: blokada doradcza na imprezę przed odczytem kolejki i sprawdzeniem, czy impreza istnieje (usunięcie konta trzyma
  tę samą blokadę); `addVote`/`markChecked`/`addDedication` z `clearAutomatically` — kopia wiersza odłączona, `setVotes` w pamięci
  nie zapisuje całego wiersza (i encja ma `@DynamicUpdate`); numer `#N` pod blokadą z licznika `party_settings` (nigdy nie maleje);
  `lockKey` — 5 znaków × 6 bitów, bez kolizji, inna przestrzeń niż `hashtext` w `DeckSetService`; `refreshQueue` → `AfterCommit`;
  odczyty ograniczone (400 czekających, 100 pominięć); testy: `SongRequestVotesIT`, `SongRequestDedicationsIT`, `RequestsLockKeyTest`.
- **[B][niski] 3-B1 — Prośba odrzucona przez AI dla piosenki, którą DJ niedawno pominął, przepada bez śladu w historii** `src/main/java/com/scan2play/service/SongRequestCommandService.java:191`
  Scenariusz: AI odrzuca „X” (poza klimatem), a DJ pominął „X” w ciągu 2 h → `sameSongSkippedByTheDj` zwraca `SKIPPED_BY_DJ` także dla
  `decision=rejected`; nic nie jest zapisane, gość słyszy „DJ pominął” zamiast werdyktu AI, a podsumowanie liczy `SKIPPED_BY_DJ`
  zamiast `REJECTED_BY_AI`. Skutek drobny (oba to odmowa). Poprawka: sprawdzać pominięcie tylko dla `DECISION_ACCEPTED` (odrzuconą
  zapisać jak każdą inną). Pewność: potwierdzone (z kodu).
- **[J][niski] 3-J1 — Komentarze z historią decyzji** `src/main/java/com/scan2play/service/SongRequestCommandService.java:69` (`the owner, 2026-10-05: 12 hours was too long`), `:101` („review 2026-10-14 W9”), `:201` („review 2026-10-14 K1”), `:227-228` („The code's 32-bit hash gave … review 2026-10-14”)
  Reguła komentarzy z `AGENTS.md`: kto/kiedy/co było wcześniej → `docs/history/`. Poprawka: przy najbliższej zmianie pliku zostawić
  tylko „dlaczego”. Pewność: potwierdzone.

### `service/SongEvaluationService.java`
- OK — sprawdzone: tekst gościa przycięty do 150 znaków przed promptem (`forPrompt`), cudzysłowy zamienione; schemat odpowiedzi
  (`ANSWER_SCHEMA`), decyzja sprowadzana do `accepted|rejected` (`withKnownDecision`), nazwa porządkowana (`SongNames.tidy`);
  błąd/timeout AI → prośba do DJ-a „bez sprawdzenia”, limit Free zwracany (`giveBack`), zdrowie AI liczone; lista „nie grać”
  sprawdzana przed AI i na nazwie od AI; „Już leciało” przed AI (bez kosztu) i na nazwie od AI; push w tle (`sender.execute`) po
  commicie `saveOrVote`; wywołanie z `Callable` (wątek Tomcata zwolniony), timeout 15 s bez ponowień (`GeminiConfig`).
  Prompt injection tekstem gościa — znane: `docs/history/review-2026-09-30.md` 4.6 (przycięcie zrobione).
- **[B][niski] 3-B2 — Odpowiedź AI przyjmowana do `DjResponse` może nieść pola serwera (`requestId`, `votes`, `ownSong`, `requestNumber`), które wracają do gościa bez zmian dla „nastroju”** `src/main/java/com/scan2play/service/SongEvaluationService.java:401`, `:254-257`
  Scenariusz: `objectMapper.readValue(text, DjResponse.class)` czyta cały rekord, nie tylko 4–5 pól schematu; przy `requestKind=mood`
  odpowiedź AI wraca do `GuestRequestService` bez `savedAs`, więc gdyby model dopisał `"ownSong": true` albo `"requestId": 5`, kontroler
  pokaże „to już Twoja piosenka” albo zapamięta obcy id w sesji (tylko przy `isMood` id nie jest zapamiętywany — `ownSong` jednak zwraca
  limit gościa). Schemat strukturalny Gemini zwykle nie dodaje pól spoza schematu, więc praktycznie mało prawdopodobne. Poprawka: czytać
  odpowiedź AI do osobnego rekordu z 5 polami (albo zerować pola serwera po odczycie). Pewność: prawdopodobne (zależy od modelu).
- **[J][niski] 3-J2 — Komentarze sprzeczne z kodem / nieaktualne** `src/main/java/com/scan2play/service/SongEvaluationService.java:209` („Capture locale in the main thread (where LocaleContextHolder is available)” — od dawna nie ma innego wątku: ocena jest synchroniczna); `:51` („Extracted from DjService …” — historia); `:78`, `:399` (daty „2026-10-07”); `src/main/java/com/scan2play/model/DjResponse.java:8` („Gemini's JSON mode has no schema” — jest `ANSWER_SCHEMA`).
  Poprawka: przepisać na „dlaczego” przy najbliższej zmianie. Pewność: potwierdzone.
- **[J][niski] 3-J3 — Klasa robi dużo (539 linii, 13 zależności): reguły odmowy przed AI, wywołanie AI, zapis, push, dedykacja** `src/main/java/com/scan2play/service/SongEvaluationService.java:200-318`
  `evaluateAndSaveSong` ma ~120 linii i 6 wczesnych wyjść; kolejność reguł (lista „nie grać” → „już leciało” → limit Free → AI → powtórka
  bez AI → nastrój → „nie grać” na nazwie AI → „koniecznie” → „już leciało” na nazwie AI → zapis) jest kluczowa i rozproszona.
  Poprawka (gdy klasa znów urośnie): wydzielić „reguły odmowy” (hosty, set, powtórki) do jednej klasy z testem kolejności. Pewność:
  potwierdzone (ocena jakości).

### `service/PromptBuilder.java`
- OK — sprawdzone: szablony ładowane przy starcie (brak pliku zatrzymuje start), `String.format` z danymi jako argumentami (nie jako
  format — `%` w tekście gościa nie psuje), notatka DJ-a i dedykacja w jednej linii bez `"`, styl spoza listy → „any”, język spoza
  `en/pl` → `en`. Testy przez `SongEvaluationServiceTest`/`GeminiComparison`.
- **[S][niski] 3-S1 — Nazwy ostatnio granych piosenek idą do promptu bez zamiany cudzysłowów i bez limitu długości łącznej** `src/main/java/com/scan2play/service/PromptBuilder.java:140-142` (z `SongEvaluationService.java:385-390`)
  Scenariusz: nazwa granej piosenki to nazwa wymyślona przez AI z tekstu gościa (≤ 255 znaków), łączona przecinkami do reguły powtórek;
  przy oknie „Bez powtórek z ostatnich N” (N do ustawienia przez DJ-a) wchodzi N × 255 znaków. Gość, którego prośbę DJ zagrał, może więc
  wpływać na prompt kolejnych gości (pośrednia injekcja) — skutek jak 4.6 (żart, nie zagrożenie). Poprawka: `replace('"','\'')` i
  `Texts.oneLine(name, 150)` dla każdej nazwy. Pewność: potwierdzone (droga danych); skutek niski. Okno ograniczone do 50
  (`DjPartySettingsController.MAX_DUPLICATE_CHECK_WINDOW`), więc najwyżej ~12,8 tys. znaków na prośbę — koszt tokenów, nie awaria.

### `config/GeminiConfig.java` (pod kątem użycia)
- OK — sprawdzone: klucz z env, brak → błąd startu; timeout 15 s, 1 próba. Bean `ObjectMapper` (Jackson 2, `new ObjectMapper()`) używa
  tylko `SongEvaluationService`; pozostałe klasy mają własne instancje — bez szkody.
- **[J][niski] 3-J4 — Javadoc `thinkingBudget` w `SongEvaluationService` mówi o budżecie, a model produkcyjny (`gemini-3.6-flash`) bierze `thinking-level`** `src/main/java/com/scan2play/service/SongEvaluationService.java:103-109`
  Budżet działa tylko dla `gemini-2*` (`thinkingConfig`); opis „How many tokens the model may think” wprowadza w błąd. Poprawka: dopisać
  „only for Gemini 2.x models”. Pewność: potwierdzone.

### `model/DjResponse.java`
- OK — sprawdzone poza 3-B2 i 3-J2: `isVote`, `with*`, `savedAs` spójne; `isUnchecked`/`isRepeat` porównują dokładnie (wartości tylko
  serwera).

### `service/AiHealthMonitor.java`
- OK — sprawdzone: liczniki atomowe, `alarm` zsynchronizowany, pasek „AI nie ocenia” gaśnie godzinę po ostatniej porażce, raport co
  5 min tylko gdy były porażki; test `AiHealthMonitorTest`.
- **[B][niski] 3-B3 — Przy awarii AI dłuższej niż 6 h drugi push nie przychodzi, choć javadoc obiecuje „najwyżej co 6 godzin”** `src/main/java/com/scan2play/service/AiHealthMonitor.java:76`
  Scenariusz: Gemini pada (np. 402, kredyty na zero) i nie wraca; alarm woła się tylko przy `incrementAndGet() == DOWN_AFTER`, czyli raz
  na serię — licznik rośnie dalej (4, 5, …) i bez udanej odpowiedzi nie wraca do 3. Właściciel dostaje jeden push na całą awarię (log
  co 5 min jest). Poprawka: `>= DOWN_AFTER` (limit 6 h już pilnuje częstotliwości) albo zmienić javadoc na „raz na awarię”. Pewność:
  potwierdzone (z kodu).

### `service/FreeAiLimit.java`
- OK — sprawdzone: klucz po `id` wiersza imprezy (zmiana kodu nie zeruje), Caffeine z limitem 20 000 wpisów i 54 h od pierwszego
  zapisu (pamięć ograniczona), `giveBack` nie schodzi poniżej 0, `restore` nie nadpisuje nowszego licznika i odrzuca obce klucze,
  wieczór od 6:00 do 6:00 czasu polskiego (`EveningSummaryService.eveningOf`); test `FreeAiLimitTest`. Wywołanie `limitOf` →
  `planService.planOf` na każdą prośbę — koszt po stronie `PlanService` (obszar 6).

### `service/SongRequestRetentionService.java`
- OK — sprawdzone: partie po 1000 wierszy, każda w swojej transakcji (`@Transactional` metody repozytorium, wywołanie z zewnątrz
  beana), najwyżej 200 partii na noc; `idx_song_requests_requested_at` znajduje wiersze; dedykacje znikają kaskadą (V38 `ON DELETE
  CASCADE`); `evening_song` dostaje kopię w tym samym poleceniu (`ON CONFLICT DO NOTHING`); czyszczenie kolejki (24 h) przed purge'em;
  oba także po starcie, błąd nie zatrzymuje startu; test `SongRequestRetentionServiceTest`.
- **[B][niski] 3-B4 — Wyjątek w pierwszym kroku nocnego `purgeStaleRequests` pomija pozostałe dwa (podsumowania 13 mies., sety 30 dni)** `src/main/java/com/scan2play/service/SongRequestRetentionService.java:90-94`
  Scenariusz: `deleteRequestedBefore` rzuca (np. chwilowy błąd połączenia) → `purgeSummariesBefore` i `purgeSetsBefore` nie ruszają tej
  nocy; następnej nocy nadrabiają, więc najwyżej doba spóźnienia obietnicy z polityki prywatności. Poprawka: każdy krok w osobnym
  `try/catch` (jak `runAtStart`). Pewność: potwierdzone (z kodu).
- **[J][niski] 3-J5 — Komentarze mówią „300 najstarszych”, a kolejka czyta 400** `src/main/java/com/scan2play/service/SongRequestRetentionService.java:75`, `src/main/java/com/scan2play/repository/SongRequestRepository.java:127` („≤ 300 rows”), `:290` („the 300 oldest waiting requests”)
  `findTop400ByPartyCodeAndDecisionInOrderByRequestedAtAsc` czyta 400 (limit dzienny Pro). Poprawka: poprawić liczbę albo pisać
  „ograniczenie zapytania kolejki”. Pewność: potwierdzone.

### `entity/SongRequestEntity.java`
- OK — sprawdzone: `@DynamicUpdate` (zapis tylko zmienionych kolumn — chroni głosy przed zapisem całego wiersza), przycinanie pól
  `@PrePersist/@PreUpdate`, domyślne wartości `@Builder.Default` zgodne z migracjami (V15, V28, V38, V39, V44, V56, V62).
- **[J][niski] 3-J6 — `songName` bez `@Column(length = 255)`, choć stała `SONG_NAME_MAX = 255` przycina do 255** `src/main/java/com/scan2play/entity/SongRequestEntity.java:47`
  Działa (domyślne `varchar(255)` Hibernate i baseline), ale stała i kolumna mogą się rozjechać niezauważenie. Poprawka: `@Column(length
  = SONG_NAME_MAX)`. Pewność: potwierdzone (kosmetyka spójności; niski).

### `repository/SongRequestRepository.java`
- OK — sprawdzone: każde zapytanie ograniczone (Top400, `Pageable`, `LIMIT`) i zawężone do imprezy; zapytania zmieniające wiersz
  z id od klienta mają `partyCode` w warunku (`markPlayed`, `skip`, `addGuestVote`, `removeGuestVote`, `addTip`, `removeTip`);
  `addVote`/`markChecked`/`addDedication` bez `partyCode`, ale id pochodzi z serwera (wiersz znaleziony pod blokadą); natywne SQL tylko
  z parametrami (bez sklejania wejścia — `KEEP_FOR_THE_SUMMARY` to stała); `clearAutomatically` na każdym `@Modifying`.
- **[W][niski] 3-W1 — `clearWaitingRequestedBefore` nie ma indeksu pod `decision='accepted' AND requested_at < :cutoff` dla wszystkich imprez** `src/main/java/com/scan2play/repository/SongRequestRepository.java:295-299`
  Planista użyje `idx_song_requests_requested_at` (zakres po czasie: prawie cała tabela starsza niż doba) albo seq scan — raz na noc
  po ≤ 30 dniach wierszy, więc to sekundy. Nic do zmiany teraz; częściowy indeks `WHERE decision = 'accepted'` gdyby tabela urosła.
  Pewność: prawdopodobne (sprawdzić `EXPLAIN` na kopii produkcji).

### `service/LibraryHintService.java`
- OK — sprawdzone: odpowiedź tylko „✓/nie” dla ≤ 10 nazw po ≤ 300 znaków, limit 120 zapytań/min na adres i imprezę (Caffeine, 20 000
  kluczy, wygasa 2 min); `on` (impreza otwarta, plan z biblioteką, przełącznik) liczone przed limitem, ale z cache
  (`PartySettingsQueryService`, `DjLibraryService.info`), więc bez zapytań do bazy; jeden odczyt bazy na wszystkie nazwy
  (`DjLibraryService.marks`); klucz limitu tworzony dopiero dla istniejącej imprezy (`GuestController.libraryHas`); test
  `LibraryHintServiceTest`. Zaufanie do adresu klienta (`GuestRequestLimiter.clientIp`) — obszar 2.

### `service/PlayHistoryService.java`
- OK — sprawdzone: jedno zapytanie z `Pageable` (`limit + 1`, by wiedzieć o starszych), filtr w zapytaniu, moment wpisu liczony tak
  jak sortowanie (`COALESCE(playedAt, skippedAt, clearedAt, requestedAt)`); `partyCode` z sesji DJ-a (kontroler — obszar 4); test
  `PlayHistoryServiceTest`.

### `service/NowPlayingService.java`
- OK — sprawdzone: Caffeine z `expireAfterWrite(6 min)` i limitem 10 000 imprez (pamięć ograniczona); `remove(key, shown)` warunkowe —
  nie usuwa nowszej piosenki wstawionej równolegle; `now` sprawdza jeszcze czas startu; brak zapytań na gorącej ścieżce TV/kiosku;
  test `NowPlayingServiceTest`.

### `service/EveningRefusals.java`
- OK — sprawdzone: jeden `INSERT … ON CONFLICT DO UPDATE` (atomowy licznik), demo pominięte, błąd tylko w logu (nie psuje odpowiedzi
  gościowi), nic z tekstu gościa nie jest zapisane.
  Testy: `EveningSummaryIT` (zapis do bazy), `SongEvaluationServiceTest` (wywołania).

### `util/SongNames.java`
- OK — sprawdzone: `same` nigdy dla pustej formy porównawczej (sama interpunkcja/emoji nie łączy próśb), `tidy` zamienia znaki
  sterujące i myślniki, `sharesNoWord` luźne z założenia; koszt: `comparable` (NFD + 2 regexy) liczone dla ≤ 400 + 100 wierszy na
  prośbę pod blokadą — mikrosekundy, bez znaczenia; test `SongNamesTest`.

### `util/Texts.java`
- **[B][niski] 3-B5 — `oneLine` nie łamie na separatorach linii Unicode (U+2028, U+2029, U+0085) ani nie zwija NBSP: `\s` w Javie bez `UNICODE_CHARACTER_CLASS` to tylko ASCII** `src/main/java/com/scan2play/util/Texts.java:37`
  Scenariusz: gość wkleja tekst z U+2028 w polu piosenki lub dedykacji → `asTyped`/`asDedication` zostawiają go, więc „jedna linia”
  trafia do promptu z łamaniem wiersza (`forPrompt` nie woła `SongNames.tidy`, które łapie tylko `\p{Cc}`: U+0085 tak, U+2028/2029 —
  kategoria Zl/Zp — nie) i do kolejki DJ-a/CSV z łamaniem. Skutek kosmetyczny + drobne ułatwienie injekcji w prompt (znane 4.6).
  Poprawka: `replaceAll("[\\s\\p{Z}\\u0085]+", " ")` albo `(?U)\\s+`. Pewność: potwierdzone (semantyka `\s` w `java.util.regex`);
  sprawdzić testem `TextsTest` z `"a b"`.
- Poza tym OK — `oneLine` nie tnie pary surogatów, `polishPlural` poprawne (12–14), `withoutTrailingSlash`; test `TextsTest`.

### `util/LibraryKey.java`
- OK — sprawdzone: klucze przycięte do 200 (kolumny), regexy bez zagnieżdżonych kwantyfikatorów (backtracking ograniczony do
  odcinka między myślnikami; wejście gościa ≤ 300 znaków — `LibraryHintService`), `matchIn` liniowe po utworach jednego tytułu;
  test `LibraryKeyTest`. Kolizje `spelledOne` („ing”→„in” wszędzie) opisane i świadome.

### `util/SongList.java`
- OK — sprawdzone: ≤ 100 linii po ≤ 150 znaków także przy odczycie (`of` → `lines` z limitem), dopasowanie całych słów, linie < 3
  litery pominięte; budowana na każdą prośbę z ustawień (≤ 100 fraz — tanio); test `SongListTest`.

### `util/Times.java`
- OK — sprawdzone: `Instant` wszędzie, strefa wyświetlania i harmonogramów `Europe/Warsaw`, formatery niezmienne (bezpieczne
  wątkowo), `null` → ""; test `TimesTest`. (Komentarz `:23-24` z historią „review of 2026-10-14” — jak 3-J1.)

### `util/AfterCommit.java`
- OK — sprawdzone: przy aktywnej synchronizacji akcja po commicie (nie przy rollbacku), bez niej od razu. Wyjątek z akcji po commicie
  poleciałby do wywołującego mimo zapisanych danych — dziś akcje to tylko `cache.evict`, więc bez ryzyka.

### `util/YouTubeSearchLinks.java`
- OK — sprawdzone: stały prefiks `https://www.youtube.com/results?search_query=`, zapytanie kodowane `URLEncoder` (brak open
  redirect / `javascript:`); test `YouTubeSearchLinksTest`.

### `model/*` (pozostałe: `CommentStyle`, `GuestTheme`, `HistoryEntry`, `HistoryFilter`, `LibraryMark`, `PanelNews`, `Plan`, `PlanFeature`, `PlanSource`, `Poster*`, `RefusalReason`, `RejectReason`, `StaffPermission`, `StaffRole`, `VibeType`)
- OK — sprawdzone: wartości z formularzy przez `of(...)` z domyślną (nieznana → bezpieczna wartość), `PosterTheme.accent` tylko
  `#rrggbb` (bez wstrzyknięcia CSS), `StaffPermission.parse` pomija nieznane nazwy (nie nadaje uprawnień), `HistoryFilter.fromParam`
  bez wyjątków; testy `GuestThemeTest`, `HistoryFilterTest`, `PosterColoursTest`, `StaffRoleTest`.
- **[J][niski] 3-J7 — Javadoc nie mówi, że `StaffPermission.POLLS` daje też „Bingo muzyczne”, a `RefusalReason`/`EveningRefusals` piszą „odmowa przed oceną AI”, choć `NOT_A_SONG` i `SKIPPED_BY_DJ` liczone są po odpowiedzi AI** `src/main/java/com/scan2play/model/StaffPermission.java` (`POLLS`; `DjBingoController:52,79,99…` wymaga `POLLS`), `src/main/java/com/scan2play/model/RefusalReason.java:3-6`, `src/main/java/com/scan2play/service/EveningRefusals.java:3`
  Organizator, który daje komuś „Pytania do gości”, nie wie, że daje też bingo. Poprawka: dopisać do javadoc (i etykiety w panelu —
  obszar 4/5 do sprawdzenia). Pewność: potwierdzone (z kodu).

## Podsumowanie obszaru

**Uwagi: 14, wszystkie niskie** — S: 1 (3-S1), B: 5 (3-B1 … 3-B5), W: 1 (3-W1), J: 7 (3-J1 … 3-J7). Nic wysokiego ani średniego:
rdzeń kolejki (blokada doradcza na imprezę, głosy atomowymi `UPDATE` z `clearAutomatically`, `@DynamicUpdate`, numery `#N` z
licznika pod blokadą, `AfterCommit` przy cache) i ścieżka AI (przycięcie tekstu gościa, schemat odpowiedzi, timeout 15 s bez
ponowień, przejście „bez sprawdzenia” przy awarii, limit Free) są poprawne i pokryte testami (`SongRequestVotesIT`,
`SongRequestDedicationsIT`, `SongEvaluationServiceTest`, `FreeAiLimitTest`, `AiHealthMonitorTest`, …). Wszystkie zapytania
repozytorium są ograniczone; zmiany po id od klienta mają `partyCode` w warunku.

Najważniejsze:
- **3-B3** — przy awarii Gemini trwającej ponad 6 h właściciel dostaje tylko jeden push (alarm tylko przy `== DOWN_AFTER`), choć opis
  obiecuje powtórkę co 6 h.
- **3-B5** — `Texts.oneLine` nie zamienia U+2028/U+2029 ani NBSP (`\s` w Javie to tylko ASCII): „jedna linia” gościa może trafić do
  promptu i kolejki z łamaniem wiersza.
- **3-B1** — prośba odrzucona przez AI dla piosenki pominiętej przez DJ-a w ciągu 2 h nie jest zapisana i liczy się jako „pominięta
  przez DJ-a”, nie jako odrzucenie AI (historia i podsumowanie).
- **3-B4** — błąd pierwszego kroku nocnej retencji pomija usuwanie podsumowań (13 mies.) i setów (30 dni) tej nocy.
- **3-S1** — nazwy ostatnio granych piosenek (wymyślone przez AI z tekstu gości) idą do promptu bez zamiany `"` i przycięcia —
  pośrednia odmiana znanej injekcji promptu (review 2026-09-30, 4.6); skutek żartobliwy, koszt tokenów ≤ 50 × 255 znaków.
- **3-B2** — odpowiedź AI czytana wprost do `DjResponse` mogłaby nieść pola serwera (`ownSong`, `requestId`), które dla „nastroju”
  wracają do gościa bez nadpisania; mało prawdopodobne przy schemacie Gemini.
- **3-J2/3-J5/3-J7** — komentarze sprzeczne z kodem („JSON mode has no schema”, „300 najstarszych” przy Top400, „main thread”,
  `POLLS` daje też bingo).

Nie sprawdzone: działanie na prawdziwej bazie (`EXPLAIN` dla 3-W1, testy `*IT` — nie uruchamiano Mavena zgodnie z poleceniem);
treść szablonów promptów `src/main/resources/prompts/*.txt` (tylko sposób ich wypełniania); `PlanService.planOf`, `DeckSetService`,
`DjLibraryService`, `PushNotificationService`, `GuestRequestService`/kontrolery (obszary 2, 4, 6) — czytane tylko tyle, ile trzeba
dla przepływu; zaufanie do adresu klienta w limitach (obszar 2).
