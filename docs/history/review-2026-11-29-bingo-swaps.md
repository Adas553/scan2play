# Przegląd 2026-11-29 (niezależny) — „⇄ Wymień” w bingo (V90)

Zakres: gałąź `claude/nice-pasteur-wdsivb` (`85df80b`), `git diff origin/main...origin/claude/nice-pasteur-wdsivb` — PR-y #325
(`main`) i #326 (`dev`): commity `0a03f4e` „Bingo: a guest swaps a field of their card (V90)” i `e9cd37e` „Bingo: three swaps a card
(V90 swaps)” (+ `85df80b`, sam prompt przeglądu). Bingo z V88 / V89 i poprawki z `review-2026-11-29-guest-games.md` oceniane tylko
tam, gdzie styka się z wymianą. Kod czytany w osobnym `git worktree` gałęzi; testy, mutacje i próby SQL w kopiach i na throw-away bazie
`s2p_review_swaps`; w gałęzi PR-a nic nie zmienione. Dokumenty (`05-1k`, `ideas.md` 22) czytane jako opis zamiaru, sprawdzane z kodem.

## Wynik w skrócie

Rdzeń jest porządny: wymiana idzie pod blokadą wiersza karty (`SELECT … FOR UPDATE` po kluczu głównym), limit 3 liczony w bazie
(`swaps = swaps + 1` pod tą blokadą — dwie wymiany naraz nie przekraczają limitu, test `atOnce`), walidacja `position` / `cell` po stronie
serwera (złe liczby → notka, nie-liczba → 400), tylko własna sesja (`voterOf` z sesji, nic z formularza), CSRF, osobny limit adresu,
XSS i CSP w porządku (wszystko przez `th:text` / `th:attr`, JS bez danych w `innerHTML` poza HTML-em z serwera, nic inline). V90 tylko
dodaje kolumny — na PostgreSQL bez przepisania tabeli (sprawdzone: ten sam `relfilenode` przed i po, 5 000 wierszy). Strażnik w `win`
(`AND cells = …`) zamyka zwykły wyścig „karta policzona ze starych pól, w tej chwili wymiana”.

Ale trzy rzeczy trzeba poprawić przed wydaniem:

1. **P1 (ważne, uczciwość gry)** — **pole wymienione w trakcie piosenki zalicza tę piosenkę**, jeśli DJ oznaczy ją „Zagrane” (prośba)
   albo „✔ Zagrane” (lista bingo) po wymianie — a DJ robi to zwykle w trakcie albo pod koniec piosenki. Gość słyszy wykonawcę z listy
   DJ-a, wymienia na niego pole i za minutę ma ✅. Najprostsza strategia gry to „wymieniaj na to, co słychać”. Potwierdzone testem.
2. **P2 (ważne)** — **wymiana zabiera wygraną pełnej karty, której gość jeszcze nie sprawdził**. Karta nie odświeża się sama; gość
   widzi stare „7 z 9”, wymienia „pole, które i tak nie zagra” — a karta była już pełna. Wymiana zaznaczonego (✅) pola jest też dozwolona
   i nic przed nią nie ostrzega poza ✅ w liście. Potwierdzone testem.
3. **P3 (ważne, rzadkie)** — **zakleszczenie** wymiany z „Usuń grę” DJ-a: drugie `UPDATE` w tej samej transakcji odpala kontrolę
   klucza obcego i bierze `FOR KEY SHARE` na wierszu gry. Odtworzone na PostgreSQL (`deadlock detected`, przegrał DJ). Poprawka: jedno
   `UPDATE` (sprawdzone — po niej usuwanie gry po prostu czeka).

Reszta to drobiazgi (P4–P10). **Czy PR-y można zmergować:** nie przed P1–P3 (sekcja na końcu).

## Testy i sprawdzenia

| co | wynik |
|---|---|
| `python tools/check.py all` (gałąź PR-a, kopia) | unit **1659 / 0 failed**; it **276 / 0 failed** (PostgreSQL 16 kontenera); browser **518 scenariuszy, 1 czerwony: `kiosk-full-fits-820x1180`** — ten sam co na czystym `main`, nic nowego |
| `python tools/check.py audit -t guest,bingo` | 21 stron × 3 szerokości (320 / 390 / 1280): 0 przewijania w bok, 0 błędów konsoli, 0 celów < 44 px |
| V90 na throw-away bazie `s2p_review_swaps` (V1–V89 w transakcjach jak Flyway, 5 000 kart) | `relfilenode` ten sam przed i po (bez przepisania tabeli); CHECK-i działają: `cells` z 2 elementami ✗, `cells` bez `cells_from` ✗, `swaps = 99` ✓ (górnej granicy nie ma — limit trzyma kod), `cells` z NULL w środku **✓ przechodzi** (P10), `cells_from[0]` (indeks 0) ✗ — tablica robi się `[0:9]`, `cardinality` 10 |
| zapytania wymiany (`EXPLAIN ANALYZE`) | `SELECT … FOR UPDATE`, oba `UPDATE`: `Index Scan using party_bingo_card_pkey`, < 1 ms; **drugie `UPDATE` odpala `Trigger for constraint fk_party_bingo_card_bingo`** (wiersz zmieniony już w tej transakcji) — źródło P3 |
| zakleszczenie (dwie sesje `psql`) | T1: wymiana (blokada karty, pierwsze `UPDATE`), T2: `DELETE FROM party_bingo` tej gry (kaskada czeka na kartę), T1: drugie `UPDATE` → **`ERROR: deadlock detected`** w T2. Z jednym `UPDATE` (`cells_from` złożone przez `unnest … WITH ORDINALITY`) T2 czeka i kończy się normalnie |
| scenariusze P1 i P2 jako testy IT (kopia, `BingoServiceIT`) | oba **zielone na kodzie PR-a**, czyli zachowanie potwierdzone: (1) `deck_play` zaczęty przed wymianą + `mark` DJ-a po wymianie → pole ✅; (2) wszystkie pola karty zagrane, karta nieoglądana, wymiana pola → karta nie wygrywa |
| zrzuty (`deviceScaleFactor: 2`, strony z `target/browser-harness/`, najdłuższe nazwy 60 znaków wstawione w DOM) | `docs/history/review-2026-11-29-shots-bingo-swaps/` — opis przy P5 i P8 |

### Mutacje (każda w świeżej kopii, jedna klasa testów)

| # | mutacja | test | wynik |
|---|---|---|---|
| M1 | `cardOf`: „liczy od” bez wymiany (`from = card`) | `BingoServiceIT` | **przeżyła** — sprawdzenie „its artist played before the swap” jest puste (P7) |
| M1u | to samo | `BingoServiceTest` | zabita |
| M2 | `Card.holds` zawsze `false` | `GuestBingoWebTest` | zabita |
| M3 | `swapLocked` bez `code != null` (WON) | `BingoServiceIT` | zabita |
| M4 | `win` bez `AND cells IS NULL` | `BingoServiceIT` | **przeżyła** (P4) |
| M4b | `win` bez `AND cells = ?::smallint[]` | `BingoServiceIT` | **przeżyła** (P4) |
| M5 | limit `>` zamiast `>=` | `BingoServiceIT` | zabita |
| M6 | `cells_from[?]` z indeksem 0-based | `BingoServiceIT` | zabita (CHECK V90) |
| M7 | bez `cards.invalidate` | `BingoServiceIT` | zabita |
| M8 | formularz przy 0 wymian | `GuestBingoWebTest` | zabita |
| M9 | `data-bingo-position` także na wygranej karcie | `GuestBingoWebTest` | zabita |
| M10 | `swap` bez `game.running()` | `BingoServiceIT` | zabita |
| M11 | bez sprawdzenia „wykonawca już na karcie” | `BingoServiceIT` | zabita |
| M12 | `BingoView.swap` bez limitu adresu | `GuestBingoWebTest` | zabita (przypadkiem: NPE z mocka, nie asercja) |
| M13 | `swapsLeft` stałe 3 | `BingoServiceIT` | zabita |
| M14 | `BingoView.swap` bez `session == null` | `GuestBingoWebTest` | przeżyła — równoważna: bez sesji CSRF i tak daje 403 |

4 z 16 przeżyły; istotne są M1 (IT) i M4 / M4b.

## Punkty

### P1 — wymiana w trakcie piosenki zalicza ją, gdy DJ oznaczy ją później (ważne, uczciwość gry)

`BingoService.java:367` (prośby: `played_at`), `:371` (✔ DJ-a: `marked_at`), `:391` (`later` — liczy się **najpóźniejsze** zagranie
wykonawcy), `:602` (pole wymienione liczy od `swappedAt`).

Pole wymienione liczy „piosenki od chwili wymiany”, ale z trzech źródeł czasu tylko jedno mówi, kiedy piosenka **się zaczęła**:

- `deck_play.started_at` — czas startu z programu DJ-a (`DeckSetService.keep`, `:107`; czas z przyszłości przycięty do „teraz”, więc
  nie może być późniejszy niż przyjście raportu). To źródło jest w porządku.
- `song_requests.played_at` — chwila kliknięcia „Zagrane” (`SongRequestRepository.markPlayed`, `COALESCE(played_at, :now)`), także
  przy „Zagrane samo” z programu (`DeckHistoryService.markPlayed` → `DjService.markSongAsPlayed`: `now` raportu, nie start piosenki).
- `party_bingo_mark.marked_at` — chwila „✔ Zagrane” DJ-a na stronie bingo (`now()`).

Scenariusz (bez programu DJ-a, najczęstszy): 22:00:00 leci „Dawid Podsiadło — Małomiasteczkowy”, sala to słyszy. 22:00:30 gość, który
ma Podsiadłę na liście DJ-a, ale nie na karcie, wymienia na niego pole. 22:03 DJ klika „Zagrane” przy prośbie (albo „✔ Zagrane” w
bingo) → `played_at` / `marked_at` = 22:03 > 22:00:30 → pole ✅. Z programem DJ-a to samo przez „Zagrane samo” w oknie między startem
piosenki a raportem programu, i zawsze przy ręcznym „✔”. Test w kopii (`review_aSongPlayingAtTheSwap_ticksTheSwappedField_whenTheDjMarksItAfter`:
`deck_play` przed wymianą, `mark` po niej) — zielony na kodzie PR-a.

To unieważnia uzasadnienie limitu z komentarza `MAX_SWAPS` („cannot keep it following the queue”): nie trzeba śledzić kolejki, wystarczy
słuchać. Trzy wymiany „na słuch” to trzy prawie pewne ✅ — przewaga nad gościem, który tylko patrzy.

**Poprawka (prosta, jedna reguła dla gościa):** pole wymienione liczy od wymiany **plus** zapas na długość piosenki i spóźnienie DJ-a,
np. `SWAP_GRACE = 5 min` — w `cardOf` `from = max(card, swappedAt + SWAP_GRACE)`, a pole pokazuje „⇄ liczy od 22:15” (czas, od którego
naprawdę liczy) i pomoc „Nowe pole liczy piosenki zagrane od 22:15”. Dokładniej (więcej kodu): `SET` od `swappedAt`, `REQUEST` / `DJ`
od `swappedAt + SWAP_GRACE`. Do tego zdanie w `bingo.help` DJ-a: „✔ Zagrane zaznaczaj, gdy piosenka się zaczyna”. Test jak wyżej, z
oczekiwaniem odwróconym. Kolumny V90 zostają bez zmian.

### P2 — wymiana zabiera wygraną pełnej, nieobejrzanej karty; ✅ pole też można wymienić (ważne)

`BingoView.java:86` → `BingoService.swap` (`:475`) nie liczy karty przed wymianą; `guest-bingo.html:34`, `:61` — każde pole, także ✅,
ma `data-bingo-position` i jest w liście „Pole”.

Wygrana zapisuje się dopiero, gdy gość spojrzy na kartę (`card` → `win`), a karta nie odświeża się sama. Gość ma na ekranie „7 z 9”
sprzed kwadransa; w tym czasie zagrały obie brakujące gwiazdy. Wymienia jedną z nich („i tak nie zagra”) → karta przeliczona z nowym
polem ma 8 z 9 i nie wygrywa. Wygraną zabrała mu wymiana, której nie zrobiłby, gdyby widział aktualną kartę. Test w kopii
(`review_aCardFullButNotLookedAt_losesItsWin_whenTheGuestSwapsAField`) — zielony na kodzie PR-a. To samo, choć łagodniej, dla
wymiany pola z ✅ (w aktualnym stanie): gość traci zaznaczenie, nic nie zyskując — „po dwóch drinkach” wystarczy stuknąć złe pole, a
formularz z tym polem wybranym pokazuje tylko „✅” na końcu nazwy w liście.

**Poprawka:** w `BingoView.swap` najpierw `bingoService.card(game, voter, false)` (świeża karta, przy pełnej zapisuje wygraną) — wygrana
→ `WON` i karta z kodem w odpowiedzi; w `swapLocked` odmowa dla pola zagranego teraz (nowe `Swapped.TICKED`, notka „To pole już
zagrało — wymień inne”; `plays(game)` + `cardOf` pod blokadą). W szablonie pola ✅ bez `data-bingo-position`, a w liście „Pole”
`disabled`. Dwa testy: IT jak wyżej (oczekiwanie: wygrana, nic nie wymienione) i `GuestBingoWebTest` (✅ pole bez `data-bingo-position`).

### P3 — zakleszczenie wymiany z „Usuń grę” DJ-a (ważne, rzadkie)

`BingoService.java:504–507`: dwa `UPDATE` tego samego wiersza w jednej transakcji. Drugie trafia wiersz zmieniony już przez tę
transakcję, więc PostgreSQL odpala kontrolę klucza obcego `fk_party_bingo_card_bingo` mimo niezmienionego `bingo_id` — i bierze
`FOR KEY SHARE` na wierszu `party_bingo`. `BingoService.delete` (`DELETE FROM party_bingo`) trzyma blokadę wiersza gry i w kaskadzie czeka
na wiersz karty, który trzyma wymiana → cykl. Odtworzone (`deadlock detected`, PostgreSQL zabił usuwanie DJ-a; równie dobrze może zabić
wymianę — wtedy gość dostaje 500, a `guest-bingo.js` wysyła formularz drugi raz). Rzadkie (DJ usuwa grę w tej samej sekundzie), ale
kolejność blokad jest zła z konstrukcji. `makeCardLocked` (blokada gry → `INSERT` karty) i `win` (pojedyncze `UPDATE` bez transakcji)
cyklu z wymianą nie tworzą: `INSERT … ON CONFLICT DO NOTHING` czekałby tylko na kartę tego samego gościa, a ta istnieje, więc `card` do
`makeCard` nie dochodzi.

**Poprawka:** jedno `UPDATE` — np. `cells_from = (SELECT array_agg(CASE WHEN i = ? THEN now() ELSE f END ORDER BY i) FROM
unnest(coalesce(cells_from, array_fill(NULL::timestamptz, ARRAY[9]))) WITH ORDINALITY AS u(f, i))` razem z `cells` i `swaps` (sprawdzone:
po nim `DELETE` gry czeka i przechodzi), albo `cells_from` złożone w Javie z zablokowanego wiersza + `now()` z bazy. Komentarz „one
statement: a second UPDATE of the row in this transaction takes the game row's key-share lock (FK check)”.

### P4 — strażnik `win` porównuje pola, nie wersję karty; nieprzetestowany (drobne)

`BingoService.java:568`, `:439`, `:483`.

`AND cells = ?` nie widzi wymiany A→B→A tego samego pola (te same `cells`, nowe `cells_from`): gdyby `card` liczył kartę ze starego
wiersza, wygrałby ze starych „od”. Stary wiersz w pamięci jest możliwy: `card` czyta wiersz z bazy, w tym czasie wymiana commituje i robi
`cards.invalidate`, a potem `card` robi `cards.put(key, staryWiersz)` — stary wiersz zostaje w pamięci do 10 min (gość widzi stare pola do
następnej wymiany; wygraną ze starych pól zatrzymuje strażnik — chyba że A→B→A). Mało prawdopodobne, ale strażnik po liczniku jest i
prostszy, i szczelny. Mutacje M4 i M4b przeżyły: żaden test nie dochodzi do `win` ze starym wierszem.

**Poprawka:** `AND swaps = ?` (licznik tylko rośnie) zamiast `cells IS NULL` / `cells = ?` — jedna gałąź zamiast dwóch. Test: wiersz w
pamięci (`bingo.card`), wymiana przez SQL bez `invalidate`, wszystkie pola starej karty zagrane → `card` nie daje kodu.

### P5 — przy 0 wymian pomoc dalej mówi „Pole możesz wymienić: stuknij je.” (drobne)

`messages_pl.properties:1503` (`guest.bingo.help`), `guest-bingo.html:42` — pomoc zależy tylko od `running`. Zrzut
`320-5-none-left-note.png`: „…Pole możesz wymienić: stuknij je.” nad „Wszystkie wymiany wykorzystane (3 z 3).”, a stuknięcie nic nie
robi. Poprawka: zdanie o wymianie osobnym kluczem, tylko przy `canSwap`.

### P6 — `guest-bingo.js`: wysyłka bez blokady, ponowny `POST` przy przekierowaniu i błędzie (drobne)

`guest-bingo.js:46–55`, `:61`. Inaczej niż `guest-poll.js:72–91`, który robi to samo dobrze:

- przycisk „Wymień” nie jest blokowany na czas `fetch` — podwójne stuknięcie wysyła dwa żądania; drugie (ten sam wykonawca już na
  karcie) wraca z notką „Tego wykonawcy nie da się wstawić…”, która zastępuje udaną kartę: gość czyta „nie udało się”, choć się udało;
- `response.redirected` (wygasły formularz / sesja) → `form.submit()` wysyła ten sam `POST` ze starym tokenem jeszcze raz, zamiast
  `window.location.reload()`;
- odpowiedź nie-OK (400, 403, 500 — np. po P3) → `form.submit()` → gość ląduje na stronie błędu zamiast na karcie z notką.

Wymiana jest odporna na powtórkę (ten sam wykonawca drugi raz → `INVALID`, wymiana nie liczy się podwójnie), więc to tylko UX.
Poprawka: jak w `guest-poll.js` — `disabled` na czas wysyłki, `reload` przy przekierowaniu, `form.submit()` tylko przy braku sieci,
inaczej notka. Scenariusz przeglądarkowy: podwójne kliknięcie → jedno żądanie.

### P7 — testy: puste sprawdzenie w IT i stan „po wymianie” z 3 z 3 (drobne)

- `BingoServiceIT.java:230`: `UPDATE deck_play SET started_at = now() - interval '1 minute'` przesuwa zagranie **przed start gry**, więc
  `readPlays` w ogóle go nie czyta — asercja „its artist played before the swap” przechodzi bez względu na `cellsFrom` (mutacja M1
  przeżyła IT; zabija ją tylko `BingoServiceTest`). Zagranie trzeba umieścić między startem gry a wymianą.
- `GuestBingoWebTest.java:214`: karta „po wymianie” budowana 7-argumentowym konstruktorem `Card`, który daje `swapsLeft = MAX_SWAPS` —
  dlatego `guest-bingo-card-swapped.html` (i zrzut `390-4-after-swap.png`) mówi „zostało 3 z 3” po wymianie. Konstruktory skrótowe
  `Card` / `Field` / `CardRow` (`BingoService.java:121`…) istnieją tylko dla testów i maskują takie błędy — lepiej je usunąć i podawać
  `swapsLeft` jawnie.
- Strażnik `win` (P4) i scenariusze P1 / P2 bez testów.

### P8 — wygląd i dotyk (drobne)

Zrzuty (`docs/history/review-2026-11-29-shots-bingo-swaps/`): karta mieści się w 320 i 390 px także z nazwami po 60 znaków
(`320-3-long-names.png`; listy 262 / 332 px, ucinają nazwę w zamkniętym `<select>`, rozwinięta lista systemowa pokaże całość), linia
„⇄ Wymień wykonawcę · zostało 3 z 3” ma 44–48 px, pola 72–186 px wysokości i 83 / 106 px szerokości — cele dotyku w porządku. Po
stuknięciu pola formularz jest w ekranie i fokus na liście „Na wykonawcę z listy DJ-a” (`390-6-after-tap-viewport.png`,
`320-6-after-tap-viewport.png`). Rozwinięty formularz dokłada ok. 285 px: pole prośby schodzi z 828 na 1113 px (320 × 640) —
akceptowalne, bo formularz jest domyślnie złożony, a karta też.

Do poprawy:

- linia „⇄ Wymień wykonawcę · zostało 3 z 3” nie ma znaku rozwijania (▾ / ▲), który mają inne złożone karty (`s2p-fold`) — wygląda jak
  napis, nie przycisk (`390-1-card-open-swap-folded.png`);
- stuknięte pole nie jest wyróżnione na karcie (tylko wybrane w liście „Pole” niżej) — przy 320 px stuknięte pole wyjeżdża nad ekran
  (`320-6-after-tap-viewport.png`), gość nie widzi, które wybrał, poza nazwą w liście;
- „Wszystkie wymiany wykorzystane (3 z 3).” łamie się na „(3 z / 3).” przy 320 px (`320-5-none-left-note.png`) — `&nbsp;` w „3 z 3”;
- czytnik ekranu / klawiatura: pola to `li` z kliknięciem, bez roli i fokusu, ale ta sama droga jest przez `summary` i dwie listy — w
  porządku; pomoc „stuknij je” można uzupełnić o „albo rozwiń „⇄ Wymień wykonawcę””.

Oczami gościa: „zostało 3 z 3” jest jasne; „Nowe pole liczy piosenki od teraz — to, co już leciało, się nie liczy” też — po P1 lepiej
konkretna godzina („od 22:15”) niż „od teraz”.

### P9 — teksty, dokumenty, przewodnik (drobne)

- `guest.bingo.swap.help` (PL `:1509`, EN): „Każda wymiana zużywa jedną z trzech” — liczba na sztywno obok `MAX_SWAPS`; lepiej `{0}`.
  Escape'y `\uXXXX`, cudzysłowy „…” / “…”, apostrofy (brak `'` w tekstach z argumentami), `ImpersonalPolishTextsTest` — w porządku;
  „zostało 2 z 3” zgodne z decyzją.
- Polityka PL / EN: „zapisywane są wykonawcy karty z listy DJ-a i chwila wymiany” — zgodne z `cells` / `cells_from`; brak słowa o
  liczbie wymian (`swaps`) — do dopisania („i liczba wymian”). Usuwanie po 90 dniach razem z grą — bez zmian (kolumny w tym samym
  wierszu, `purge` / `ON DELETE CASCADE`).
- Przewodnik PL / EN (`#guideBingo`): wymiana i limit 3 opisane tak samo w obu językach, prosto. Po P1 dopisać „✔ Zagrane zaznaczaj, gdy
  piosenka się zaczyna”.
- `bingo.help` (strona DJ-a `/dj/bingo`) — ani słowa o wymianach. DJ powinien wiedzieć, że goście mogą wymienić do 3 pól (karty
  zwycięzców mają wtedy „⇄ od …”) i kiedy klikać ✔ (P1).
- `/pro`: opis bingo bez wymiany wystarczy (to szczegół gry, nie cecha planu).
- `SESSION_HANDOFF.md`: „`claude/nice-pasteur-wdsivb` (from `main`, V90), no PR yet” — PR-y #325 / #326 już są.
- `05-1k-bingo.md`, `10-2-migrations.md`, `11-12-…`: zgodne z kodem (po P1–P4 do uzupełnienia). Końce linii jak na `main` (CRLF w
  `05-1k`, `10-2`, `11-12`; LF w `messages*`, `ideas.md`, `SESSION_HANDOFF.md`).

### P10 — baza i drobiazgi kodu (drobne)

- CHECK V90 przepuszcza NULL w środku `cells` (`{1,NULL,2,…}` przyjęte) — `places` (`BingoService.java`, koniec pliku) zrobiłoby wtedy
  NPE i 500 na stronie gościa. Zapisuje tylko serwer, więc to obrona na zapas: `AND array_position(cells, NULL) IS NULL`. **Jeśli
  dopisywać, to w V90 przed merge'em** — V90 nie jest na `main` ani `dev`.
- V90 zmieniona w tej samej gałęzi (`0a03f4e` bez `swaps`, `e9cd37e` z `swaps`, 9 minut różnicy); `git branch -r --contains 0a03f4e` —
  tylko ta gałąź, więc nigdzie wdrożona. Gdyby właściciel uruchomił `0a03f4e` z IntelliJ na swojej bazie `scan2play`, Flyway odmówi
  startu (inna suma kontrolna V90) — wtedy ręcznie: usunąć kolumny i wiersz V90 z `flyway_schema_history` (tylko lokalnie).
- `swap` sprawdza `game.running()` na grze z pamięci `shown` (2 s), nie pod blokadą: wymiana do 2 s po „Zakończ grę” przechodzi i zużywa
  wymianę na pole, które już nigdy nie zagra (zagrania liczą się do końca gry). Nieszkodliwe; można sprawdzić `ended_at` w `swapLocked`.
- Limit adresu 300 / 10 min (`tryAcquireBingoSwap`, wspólne okno z 👍): rozsądny przy NAT-cie sali — skutecznych wymian i tak jest 3 na
  kartę, limit chroni tylko przed seriami odmów (każda to krótka transakcja po kluczu głównym).
- Limit 3 a nowe ciasteczko: nowa karta ma nowe 3 wymiany, ale po `LATE_AFTER` liczy od swojego powstania, a wymienione pola od wymiany —
  razem nic ponad to, co daje nowa karta sama (P9 z przeglądu `guest-games`, bez zmian).
- Kiosk nie pokazuje bingo; `party_ended.html` pokazuje kartę i — póki gra trwa — formularz wymiany (spójnie z kartą).

### P11 — decyzje warte drugiej opinii (bez zmian w kodzie)

- **Limit 3 na kartę zamiast „każde pole raz”** — dobry: prosty do powiedzenia („zostało 2 z 3”), a „każde pole raz” dawałoby 9 wymian.
  Liczba w kodzie bez ustawienia DJ-a — w porządku na start; ustawienie dopiero, gdy DJ-e poproszą.
- **Wymiana pola z ✅ dozwolona** — nie widzę zysku dla gościa, tylko ryzyko pomyłki (i P2). Zalecam zabronić.
- **Brak wymian po końcu gry** — słusznie (pole i tak by nie zagrało).
- **Kolejka próśb na stronie gościa** — po P1 zostaje „wymieniaj na wykonawcę z czołówki kolejki”: to strategia, nie oszustwo, i limit 3
  ją ogranicza; zgodne z decyzją właściciela.

## Czy PR-y można zmergować

**Nie przed P1–P3.** `main` wdraża się od razu (w oknie weekendowym), a P1 i P2 dotyczą tego, kto wygrywa nagrodę — na prawdziwej
imprezie szybko wyjdzie, że „wymiana na to, co leci” działa, albo gość straci wygraną przez wymianę. P3 jest rzadkie, ale poprawka to
jedno zapytanie. Żadna z poprawek P1–P4 nie zmienia schematu; jeśli ma wejść CHECK z P10, to w V90 przed merge'em. P5–P9 można zrobić
w tej samej rundzie (to kilka linii) albo po merge'u. #326 (`dev`) — jak #325.

## Poprawki (2026-11-29, ta sama sesja, na prośbę właściciela)

Na gałęzi `claude/magical-volta-gsbnp7` (gałąź PR-a `claude/nice-pasteur-wdsivb` wmergowana) — do przeniesienia na gałąź PR-a przed
merge'em.

| punkt | co zrobione |
|---|---|
| P1 | `BingoService.SWAP_GRACE` = 5 min: pole wymienione liczy piosenki od 5 min po wymianie (`cardOf`; `Field.countsFrom()`), pole mówi „⇄ liczy od 22:15”, formularz „Nowe pole liczy piosenki zagrane od 5 minut po wymianie — to, co leci teraz albo już leciało, się nie liczy”. `bingo.help` DJ-a: goście mogą wymienić do 3 pól, „Zagrane” i ✔ klikać, gdy piosenka się zaczyna; przewodnik PL / EN to samo. Testy `theSongPlayingAtTheSwap_doesNotTickTheSwappedField_whenTheDjMarksItAfter` (IT; czerwony na kodzie PR-a — w przeglądzie zielony z odwrotnym oczekiwaniem) i `BingoServiceTest` (zagranie w zapasie / po nim). |
| P2 | `swapLocked` odmawia pola zagranego teraz (`Swapped.TICKED`, notka „To pole już zagrało — nie da się go wymienić. Karta jest teraz aktualna.”) — zagrania czytane świeżo pod blokadą i odłożone do pamięci, więc odpowiedź pokazuje ✅ i kod pełnej karty (bez tego karta z odpowiedzi była z 10-sekundowej pamięci — znalezione przez nowy test). Pełna karta ma wszystkie pola zagrane, więc wymiana jej nie psuje, a odpowiedź zapisuje wygraną. Szablon: pola z ✅ bez `data-bingo-position`, w liście „Pole” `disabled`; formularz znika przy 9 z 9 bez kodu (limit zwycięzców). Testy `aTickedField_isNotSwapped_andACardFullBeforeTheGuestLooked_winsInsteadOfLosingAField` (IT), `GuestBingoWebTest` (TICKED, brak stuknięcia na ✅). |
| P3 | Jedno `UPDATE` (`cells`, `cells_from` złożone przez `unnest … WITH ORDINALITY`, `swaps`) z komentarzem, dlaczego. Ta postać zapytania sprawdzona wcześniej na PostgreSQL z równoległym `DELETE` gry (czeka, bez zakleszczenia). Odczyt końca gry (P10) i zagrań (P2) to zwykłe `SELECT`-y, bez blokad. |
| P4 | `win(id, voter, swaps)`: `AND swaps = ?` zamiast `cells IS NULL` / `cells = ?`. Test `theWin_isWrittenOnlyForTheCardAsItWasFoundFull_notAfterAFieldSwappedAwayAndBack` (wiersz w pamięci, pole wymienione tam i z powrotem). |
| P5 | Zdanie o wymianie osobnym kluczem `guest.bingo.help.swap` („Pole, które jeszcze nie zagrało, możesz wymienić: stuknij je albo rozwiń „⇄ Wymień wykonawcę”.”), tylko gdy wymiana jest możliwa. |
| P6 | `guest-bingo.js` jak `guest-poll.js`: przycisk wyłączony na czas wysyłki, przekierowanie → `location.reload()`, błąd / brak sieci → notka pod formularzem (`guest.bingo.swap.failed`) i przycisk znowu działa — bez drugiego `POST`. Scenariusze `guest-bingo-swap` (jedno żądanie przy dwóch stuknięciach) i `guest-bingo-swap-failed` — czerwone na starym skrypcie, zielone po poprawce. |
| P7 | IT „przed wymianą” naprawdę przed nią (gra i karta przesunięte godzinę wstecz, wymiana 10 min, zagrania przed / w zapasie / po). Konstruktory skrótowe `Card` (bez `swapsLeft`) i `Field` (bez `swappedAt`) usunięte; karta „po wymianie” w `GuestBingoWebTest` ma „zostało 2 z 3”. |
| P8 | Linia „⇄ Wymień wykonawcę” z „▾” / „▴”; wybrane pole obrysowane na karcie (`s2p-bingo-cell-picked`, za stuknięciem i za listą „Pole”); „3 z 3” z twardymi spacjami. Zrzuty `po-320-*`, `po-390-*`. |
| P9 | Liczby w tekstach z argumentów (`MAX_SWAPS`, `SWAP_GRACE`); polityka PL / EN: „chwila każdej wymiany i ich liczba”; `SESSION_HANDOFF.md`; `05-1k`, `10-2`, `11-12`. |
| P10 | V90: `array_position(cells, NULL) IS NULL` w CHECK (V90 nigdzie nie wdrożona); `swapLocked` czyta koniec gry z bazy (`Swapped.NOT_RUNNING` także dla gry z pamięci strony sprzed „Zakończ grę”), test `aSwap_afterTheGameEnded_isRefused_evenWithTheGameAsThePagesMemoryHadIt`. Limit adresu bez zmian. |

Mutacje po poprawkach (12, ta sama metoda): bez „liczy od” wymiany, bez zapasu (IT i unit), bez strażnika `swaps` w `win`, bez
odmowy pola zagranego, bez odczytu końca gry pod blokadą, bez odłożenia świeżych zagrań, `cells_from` 0-based, stuknięcie na ✅, lista
„Pole” bez `disabled`, pomoc o wymianie przy 0 wymian, limit `>` — **wszystkie zabite**.

Sprawdzenia po poprawkach: `check.py all` — unit 1659 / 0 failed, it **279** / 0 failed (3 nowe testy IT bingo), browser 519
scenariuszy, czerwony tylko `kiosk-full-fits-820x1180` (jak na czystym `main`); `check.py audit -t guest,bingo` — 21 stron × 3
szerokości, 0 problemów.

### Po pierwszym spojrzeniu właściciela (2026-11-30)

| co | przyczyna i poprawka |
|---|---|
| Na liście wymiany (i w podpowiedziach „Z Twojej biblioteki”) „Kiler”, „Przyjaciel wie” — tytuły, nie wykonawcy | Biblioteka zapisuje nazwę bez tagów („Elektryczne Gitary - Kiler”) także odwrotnie (`dj_library_track.swapped`, V43 — żeby prośba „Kiler - Elektryczne Gitary” też ją znalazła), a `BingoService.libraryArtists` (V88) brał te wiersze za wykonawców. Teraz `AND NOT swapped`; test `theLibrarysArtists_areNotTheTitlesOfUntaggedNamesReadTheOtherWayRound` (czerwony bez poprawki). Lista gry, którą DJ już zaczął, zostaje jaka była — „Kiler” i „Przyjaciel wie” trzeba usunąć z niej ręcznie przy następnej grze. |
| „⇄ Wymień wykonawcę” zwija się po powrocie do karty przeglądarki | Powrót odświeża kartę (`visibilitychange`), a serwer zwraca formularz złożony. `guest-bingo.js` zapamiętuje otwarty formularz, wybrane pole i wykonawcę oraz fokus i przywraca je po odświeżeniu (pole zagrane w międzyczasie albo wykonawca już niedostępny — nie). Scenariusz `guest-bingo-swap-kept-on-refresh` (czerwony na poprzednim skrypcie). |
| „Przyjaciel wie” dalej w podpowiedziach (2026-11-30) | Nie wiersz odwrócony, tylko plik nazwany odwrotnie („Przyjaciel wie - Elektryczne Gitary”): wiersz zwykły z „wykonawcą” „Przyjaciel wie”. `libraryArtists` pomija teraz wiersz, którego bliźniak (te same dwie nazwy zamienione, `artist_name` / `title_name`) ma wykonawcę z większą liczbą piosenek w bibliotece; przy remisie (po jednej piosence) zostają oba — nie da się rozstrzygnąć. Test rozszerzony (czerwony na poprzednim zapytaniu: „Przyjaciel wie” na liście). |
| Lista wykonawców gry DJ-a zajmuje dużo miejsca (2026-11-30) | Siatka kolumn (`minmax(min(100%, 14.5rem), 1fr)`): 3 kolumny na laptopie, 1 na telefonie. Scenariusze `bingo-list-columns-1280` / `-390` (czerwone na poprzednim CSS). Przy tym znaleziony błąd testów: `run.py` czytał `viewport:` tylko na początku linii, więc 7 scenariuszy „telefonowych” (`bingo-marks-in-rows-390`, `guest-bingo-phone-320`, `guest-poll-phone-*`, `polls-page-phone-*`, `guest-poll-quiz-phone-320`) szło w oknie 1280 px — teraz `viewport` jest czytany w całym bloku; wszystkie przechodzą w swoich rozmiarach. |
