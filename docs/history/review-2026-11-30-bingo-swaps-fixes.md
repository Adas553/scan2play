# Przegląd 2026-11-30 (niezależny) — poprawki „⇄ Wymień” w bingo po przeglądzie 2026-11-29

Zakres: `git diff 85df80b origin/claude/magical-volta-gsbnp7 -- . ':!docs/history'` (`8a9c84a`): commity `e0aabad` „Bingo swaps: the
fixes of the review (P1–P10)”, `eceae1a` „Bingo: no titles among the library's artists; the swap form kept on a refresh” (oba już w
`main` / `dev` przez #325–#328) i `ca86eb9` „Bingo: no reversed file names among the library's artists; the DJ's list in columns”
(jeszcze w żadnym PR-ze). Lista tego, co miało zostać naprawione: `review-2026-11-29-bingo-swaps.md` (P1–P10, „Poprawki”, „Po pierwszym
spojrzeniu właściciela”). Oceniane są poprawki, nie to, czy przegląd miał rację co do pierwotnego kodu. Kod czytany w osobnym
`git worktree` gałęzi; testy, mutacje, zrzuty i próby SQL w kopiach i na throw-away bazie `s2p_rv` (PostgreSQL 16 kontenera); w kodzie
nic nie zmienione.

## Wynik w skrócie

Poprawki są porządne i — poza dwoma miejscami — kompletne. Wszystkie dziesięć punktów jest zamkniętych w tym sensie, w jakim przegląd
je opisał, a każdą istotną zmianę zabija jakiś test (16 z 18 mutacji Javy, 9 z 14 mutacji JS / CSS — przeżyłe to luki testów, nie błędy
poza jednym). P3 potwierdzone na PostgreSQL: stara postać (dwa `UPDATE`) daje `deadlock detected`, nowa — `DELETE` gry czeka i przechodzi,
także z nowym `SELECT ended_at` i odczytem zagrań w tej samej transakcji. V90 nigdzie nie była wdrożona w innej postaci: w `main` i `dev`
pojawia się od razu z CHECK-iem (merge `0bb9ae0` / `78885a3` wnoszą już `e0aabad`) — Flyway na produkcji nie zobaczy innej sumy.

Co zostaje / co nowego:

1. **N1 (ważne, drobny błąd w tekście, nowe przez P2)** — pełna karta bez kodu (limit zwycięzców `MAX_WINS` wyczerpany) pokazuje
   „Wszystkie wymiany wykorzystane (3 z 3).”, choć gość nie zużył żadnej. Przyczyna: `canSwap` dostał `ticked() < 9`, a akapit
   `bingoSwapsUsed` dalej wyświetla się dla `swappable and !canSwap`. Potwierdzone testem w kopii (zrzut `guest-bingo-full-not-won-390.png`).
2. **P1 działa częściowo** — zamyka zwykły przypadek (DJ klika „Zagrane” / „✔” w trakcie albo pod koniec piosenki do ~4 min), ale nie
   kliknięcie późniejsze niż 5 min po wymianie: piosenka dłuższa niż 5 min albo DJ, który oznacza kilka próśb naraz po kwadransie. Pomoc
   DJ-a mówi już „klikaj, gdy piosenka się zaczyna”; reszta to decyzja (N4).
3. **N2 (drobne)** — `guest-bingo.js`: odświeżenie karty w trakcie wysyłki wymiany (`visibilitychange`, „↻”) — `busy` nie obejmuje
   `swap`, więc wygrywa ta odpowiedź, która przyjdzie później; potwierdzone scenariuszem (GET wolniejszy od POST-u → na ekranie karta sprzed
   wymiany). To samo zjawisko po stronie serwera może zostawić stary wiersz w pamięci `cards` na 10 min (P4 strzeże tylko wygranej).
4. **N3 (drobne)** — reguła bliźniaków w `libraryArtists` porównuje nazwy wyświetlane dosłownie (`artist_name` / `title_name`); dwa pliki
   różniące się wielkością liter („Elektryczne Gitary - Przyjaciel Wie” i „Przyjaciel wie - Elektryczne Gitary”) zostawiają „Przyjaciel wie”
   na liście. Porównanie po kluczach (`title_key` / `artists`) działa i kosztuje tyle samo (sprawdzone).
5. Reszta drobna: `restoreSwap` po cichu zmienia wybrane pole / wykonawcę, gdy zapamiętane jest już niedostępne (formularz zostaje otwarty z
   innym polem); EN „Swaps a card: 3”; `SESSION_HANDOFF.md` nieaktualny co do #327 / #328; przeżyłe mutacje (J2, J4, J6, M8b, M11, C3).

**`ca86eb9` do PR-a do `main` / `dev` przed poprawkami N1–N3:** tak. Jest niezależny od N1 / N2 (nie dotyka szablonu gościa ani
`guest-bingo.js`), łączy się czysto z `main` i `dev` (`git merge-tree`), jego zapytanie jest poprawne i ostrożne (wyrzuca tylko pojedynczy
wiersz-bliźniak, nigdy całego wykonawcy z innymi piosenkami), a koszt (~110–150 ms na 20 000 utworów, raz na 10 min) do przyjęcia. N3 to
ulepszenie tej samej reguły — można je dopisać w tym samym PR-ze albo osobno. Naprawa `run.py` (rozmiar okna scenariusza) jest wartościowa
sama w sobie.

## Testy i sprawdzenia

| co | wynik |
|---|---|
| `python tools/check.py all` (gałąź `8a9c84a`, kopia) | unit **1659 / 0 failed**; it **280 / 0 failed**; browser **522 scenariusze, 1 czerwony: `kiosk-full-fits-820x1180`** — ten sam co na czystym `main`, nic nowego |
| `python tools/check.py audit -t bingo,guest,polls` | 26 stron × 3 szerokości (320 / 390 / 1280): 0 przewijania w bok, 0 błędów konsoli, 0 celów < 44 px |
| V90 w historii `main` / `dev` | `git log -- V90…` na `origin/main` i `origin/dev`: pierwsza wersja V90 w gałęzi pierwszego rodzica to merge `0bb9ae0` (main) / `78885a3` (dev), oba z blobem `e0aabad` (sha1 pliku `d1f372c…` = obecny). `0a03f4e` / `e9cd37e` są w historii tylko jako drugi rodzic merge'a — nigdy nie były czubkiem `main`, więc nie wdrażane. Ryzyko tylko lokalne (baza `scan2play` właściciela, jeśli uruchamiał wcześniejszą gałąź z IntelliJ — jak w P10 przeglądu) |
| nowe `UPDATE` na `s2p_rv` | pierwsza wymiana przy `cells_from IS NULL` → 8 × NULL + chwila na pozycji 9 ✓; druga na poz. 1 → NULL-e w środku zostają ✓; ta sama pozycja drugi raz → tylko jej chwila się zmienia ✓; kolejność elementów zachowana (`ORDER BY i`), `cardinality` 9 ✓ |
| CHECK V90 | `cells` z NULL w środku ✗ odrzucone, `cells` z 8 elementami ✗ odrzucone |
| plan (`EXPLAIN ANALYZE`) nowego `UPDATE` | `Index Scan using party_bingo_card_pkey` + `SubPlan` (`Function Scan on unnest`, 9 wierszy), 0,09 ms |
| zakleszczenie z „Usuń grę” (dwie sesje `psql`: T1 `SELECT … FOR UPDATE` karty, `pg_sleep`, `SELECT ended_at … FROM party_bingo`, `SELECT … FROM party_bingo_mark`, `UPDATE`, `pg_sleep`, `COMMIT`; T2 w trakcie `DELETE FROM party_bingo WHERE id = 1`) | stara postać (dwa `UPDATE`): **`ERROR: deadlock detected`** w T2; nowa postać: T2 czeka i kończy się `DELETE 1`, T1 bez błędu. Zwykłe `SELECT`-y (koniec gry, zagrania) nie biorą blokad wierszy — nowego cyklu nie ma |
| `libraryArtists` na `s2p_rv`: 200 000 utworów innych imprez + 20 000 nazw bez tagów tej imprezy (każda też odwrócona: 40 000 wierszy) | nowe zapytanie **110–150 ms** (stare 48 ms); bitmap index scan po kluczu głównym, dwa hash joiny; wynik w pamięci 10 min — do przyjęcia. Wariant z porównaniem po kluczach (N3): ten sam czas |
| `libraryArtists`, przypadki brzegowe (SQL na `s2p_rv`) | „Kiler” / „Dzieci wybiegły” (wiersze `swapped`) — pominięte ✓; „Przyjaciel wie” z odwróconej nazwy pliku — pominięty ✓; **„Przyjaciel Wie” / „Przyjaciel wie” różna wielkość liter w dwóch plikach — zostaje** (N3); z porównaniem po kluczach — pominięty ✓ |
| `LibraryKey` (jshell na klasach z kopii) | „Elektryczne Gitary - Przyjaciel wie (Remastered)” → ten sam klucz co bez dopisku (tytuł traci wersję), a „Przyjaciel wie (Remastered) - …” jako wykonawca — inny klucz; bliźniaki z `Track::shorter` zgadzają się, gdy linie różnią się tylko długością dopisku, ale nie wielkością liter (N3) |
| N1 (kopia, test w `GuestBingoWebTest`: `card(9, null)`) | czerwony: strona zawiera „Wszystkie wymiany wykorzystane” przy 3 z 3 wymian |
| N2 (kopia, scenariusz `review-swap-refresh-race`: POST 0,3 s, GET 1,0 s, `visibilitychange` zaraz po „Wymień”) | czerwony: na końcu karta z GET-u, nie z wymiany |
| zrzuty (`deviceScaleFactor: 2`, strony z `target/browser-harness/`; lista DJ-a rozmnożona w DOM do 60 wykonawców, co piąty 60 znaków) | `docs/history/review-2026-11-30-shots-bingo-swaps-fixes/` — opis przy P11 i N1 |

### Mutacje (każda w świeżej kopii; Java: `BingoServiceTest`, `GuestBingoWebTest`, `BingoPageRenderTest` + `BingoServiceIT`; JS / CSS: 15 scenariuszy bingo)

| # | mutacja | wynik |
|---|---|---|
| M1 | `cardOf` bez `SWAP_GRACE` (od samej wymiany) | zabita (unit + 3 IT) |
| M1b | `SWAP_GRACE` = 1 min | zabita |
| M2 | bez odmowy `TICKED` | zabita (2 IT) |
| M3 | bez `playsByGame.put` | zabita (`aTickedField_…winsInstead…`) |
| M3b | zagrania z pamięci (`plays(game)`) zamiast świeżych | zabita |
| M4 | strażnik `win` po `cells` (`IS NOT DISTINCT FROM`) | zabita (`theWin_…AwayAndBack`) |
| M4b | `win` bez strażnika | zabita |
| M5 | `cells_from` 0-based w nowym `UPDATE` | zabita |
| M6 | bez odczytu końca gry pod blokadą | zabita |
| M7 | bez reguły bliźniaków | zabita |
| M7b | bliźniak usuwany też przy remisie (`>=`) | zabita |
| M8 | `libraryArtists` czyta wiersze `swapped` | zabita |
| M8b | liczba piosenek (`songs`) liczona z wierszami `swapped` | **przeżyła** — w teście przewaga zespołu jest tak duża, że nic się nie zmienia (drobne, P5) |
| M9 | stuknięcie także na polu ✅ | zabita |
| M10 | lista „Pole” bez `disabled` | zabita |
| M11 | formularz także przy 9 z 9 | **przeżyła** — brak testu pełnej karty bez kodu; to ten sam przypadek co N1 |
| M12 | zdanie o wymianie w pomocy zawsze | zabita |
| M13 | `Field.countsFrom()` bez zapasu (pole mówi godzinę wymiany) | zabita |
| J1 | `restoreSwap` bez przywrócenia fokusu | zabita |
| J2 | `restoreSwap` przywraca też opcję `disabled` | **przeżyła** — ścieżka „pole zagrało w międzyczasie / wykonawca niedostępny” bez scenariusza |
| J3 | bez `restoreSwap` | zabita |
| J4 | `toggle` łapany bez fazy przechwytywania | **przeżyła** — rozwinięcie formularza przez „⇄ Wymień wykonawcę” (nie stuknięciem pola) nie jest sprawdzane; bez przechwytywania obrys po rozwinięciu nie pojawia się |
| J5 | przycisk bez blokady | zabita |
| J6 | przekierowanie → `form.submit()` zamiast `reload` | **przeżyła** — brak scenariusza wygasłego formularza |
| J7 | błąd → `form.submit()` | zabita |
| J8 | stuknięcie pola bez obrysu | zabita |
| C1 | lista DJ-a z powrotem w jednej kolumnie | zabita |
| C2 | `minmax(14.5rem, 1fr)` bez `min(100%, …)` | przeżyła — równoważna przy 320 px (232 px mieści się w karcie); różnica dopiero poniżej ~280 px |
| C3 | bez CSS obrysu (`s2p-bingo-cell-picked`) | **przeżyła** — scenariusz sprawdza klasę, nie wygląd |
| C4 | bez „▾” | zabita |

Konstruktory skrótowe `Card` / `Field` usunięte bez szkód: w `src/main` jedyne wywołania to pełne konstruktory w `cardOf`
(`BingoService.java:634`, `:642`); szablony czytają tylko `swappedAt()` / `countsFrom()`; kompilacja i wszystkie testy zielone.

## Punkty

### P1 — `SWAP_GRACE`: działa częściowo (ważne, decyzja)

`BingoService.java:630` (`from = max(card, swapped + SWAP_GRACE)`), `Field.countsFrom()`, `guest-bingo.html:38`.

Poprawne: „liczy od” to `max(chwila karty, wymiana + 5 min)`; `countsFrom()` = `swappedAt + 5 min` — zawsze równe temu, co liczy serwer, bo
wymiana jest zawsze po powstaniu karty (także przy `LATE_AFTER`). `Times.clock` formatuje w `Europe/Warsaw`, serwer porównuje `Instant`-y —
„⇄ liczy od 22:15” zgodne z obliczeniem niezależnie od strefy serwera. `cells_from` to `now()` bazy, `played_at` — `Instant.now()` aplikacji:
różnica zegarów pomijalna.

Co dalej przechodzi: pole liczy zagranie, gdy **czas zagrania** ≥ wymiana + 5 min, a czasem zagrania dla prośby i ✔ DJ-a jest chwila
kliknięcia (`later` bierze najpóźniejsze z trzech źródeł, więc nawet gdy program DJ-a dał prawdziwy start, późniejsze kliknięcie go
„przykrywa”). Gość, który wymienia na wykonawcę, którego słychać, zyskuje, gdy:
- DJ kliknie „Zagrane” / „✔” więcej niż 5 min po wymianie — DJ-e często oznaczają kilka próśb naraz, po kilku piosenkach;
- piosenka trwa dłużej niż 5 min (wersje klubowe, „extended”), a DJ klika pod koniec.
„Zagrane samo” z programu DJ-a: `played_at` = chwila raportu, zwykle sekundy po starcie — w zapasie, w porządku.

Koszt dla uczciwego gościa: pole nie liczy piosenek z pierwszych 5 min — małe, bo wykonawca rzadko gra dwa razy w krótkim czasie.
Jedyny widoczny skutek: gość wymienia pole na X, prosi o piosenkę X, a ta leci za 3 min — bez ✅ (pomoc mówi to jasno: „od 5 minut po
wymianie”).

**Propozycja (decyzja właściciela):** (a) zostawić — pomoc DJ-a już mówi „klikaj, gdy piosenka się zaczyna”, przewodnik też; dopisać w
`05-1k` znane ograniczenie; albo (b) zapas zależny od źródła: `SET` od wymiany (start jest prawdziwy), `REQUEST` / `DJ` od wymiany + 10–15 min;
wymaga trzymania w `Play` najpóźniejszego zagrania każdego źródła osobno (`later` po źródłach). Polecam (a) teraz, (b) dopiero gdy wyjdzie na
imprezie.

Powiązane (ze starego kodu V88, nie z poprawek): ✔ DJ-a to jeden wiersz na wykonawcę (`INSERT … ON CONFLICT DO NOTHING`, `:288`), więc
wykonawca już oznaczony nie dostanie nowej chwili, gdy zagra drugi raz — pole wymienione na niego po pierwszym ✔ nie zaznaczy się bez
„Cofnij” i ponownego ✔. Lista „Na wykonawcę z listy DJ-a” nie mówi, kto już grał. Propozycja: w liście dopisek „(już grał)” albo takie
pozycje na końcu.

### P2 — `Swapped.TICKED`, świeże zagrania: działa (drobne uwagi)

`BingoService.java:527–531`, `guest-bingo.html:34`, `:62`.

- Odczyt `readPlays` w transakcji wymiany czyta tylko tabele, których ta transakcja nie zmienia (`deck_play`, `song_requests`,
  `party_bingo_mark`), w READ COMMITTED — do pamięci trafiają wyłącznie dane zatwierdzone. Jedyne okno: ✔ DJ-a zatwierdzony i unieważniony
  (`AfterCommit`) między odczytem a `put` → pamięć bez tego ✔ przez ≤ `PLAYS_FRESH` (10 s) — tyle samo, co zwykła świeżość; koniec gry w tym
  oknie nie dokłada zagrań po końcu (odczyt sprzed końca ich nie ma). Bez znaczenia.
- Koszt: trzy krótkie zapytania na wymianę (≤ 3 skuteczne na kartę + odmowy pod limitem adresu) — do przyjęcia.
- Pełna karta nieoglądana: każde pole jest zagrane → każda wymiana to `TICKED` → odpowiedź liczy kartę z odłożonych zagrań → `win` → kod.
  Zabija to M3 / M3b. Wyjątek: limit zwycięzców — wtedy N1.
- `<select>` z pierwszymi opcjami `disabled`: algorytm wyboru HTML wybiera pierwszą opcję **nie** wyłączoną — tak robią Chrome, Firefox i
  Safari (iOS też). Przy 9 z 9 formularza nie ma (`canSwap`), więc lista nigdy nie jest cała wyłączona.

### P3 — jedno `UPDATE`: działa

`BingoService.java:533–539`. Poprawność i zakleszczenie — tabela „Testy”. PostgreSQL pomija kontrolę klucza obcego przy `UPDATE` bez
zmiany `bingo_id`, gdy wiersza nie wstawiła ta sama transakcja (`SELECT … FOR UPDATE` nie zmienia `xmin`) — to samo na PostgreSQL 18.
`start` / `endRunning` (`UPDATE party_bingo`) i `mark` (`INSERT party_bingo_mark`, `KEY SHARE` na grze) nie wchodzą w konflikt z wymianą.

### P4 — strażnik `AND swaps = ?`: działa

`BingoService.java:585–600`. Wiersz z pamięci włożony po `invalidate`: `win` z nieaktualnym licznikiem nic nie zapisuje, a `readCard`
oddaje świeży wiersz, który trafia do pamięci — przy okazji naprawia pamięć. Dwie wymiany: licznik rośnie przy każdej. Wymiana w trakcie
wygranej: możliwa tylko na polu niezaznaczonym, czyli karta i tak nie była pełna (albo DJ zrobił „Cofnij”) — strażnik nie blokuje wygranej,
która powinna przejść. Mutacje M4 / M4b zabite. Pozostaje tylko wyświetlanie starego wiersza (N2).

### P5 — pomoc o wymianie tylko przy `canSwap`: działa; zob. N1 dla akapitu obok.

### P6 — `guest-bingo.js`: działa częściowo (drobne)

`guest-bingo.js:25–41` (`refresh`, `busy`), `:54–67` (`restoreSwap`), `:88–112` (`swap`), `:124–128` (`toggle`).

Dobrze: blokada przycisku (J5), `reload` przy przekierowaniu, notka przy błędzie bez drugiego `POST` (J7), fokus i wybory po odświeżeniu (J1,
J3), obrys za stuknięciem i listą (J8). `toggle` łapany w fazie przechwytywania — słusznie, bo nie bąbelkuje.

Do poprawy:
- **N2 — wyścig odświeżenia z wymianą.** `busy` ustawia tylko `refresh`; `swap` go nie sprawdza ani nie ustawia. Odświeżenie (`visibilitychange`
  po powrocie do karty, „↻”, `pageshow`) w trakcie wysyłki → dwa `replace`, wygrywa późniejsza odpowiedź; GET obsłużony przed zatwierdzeniem
  wymiany pokazuje kartę sprzed niej, bez notki. Scenariusz w kopii czerwony (niżej). Po stronie serwera ten sam przeplot może zostawić stary
  wiersz w `cards` (`card`: `readCard` → `cards.put`, `:446–455`) na 10 min. Poprawka: `swap` ustawia `busy = true` / `finally busy = false`, a
  `refresh` przy `busy` nic nie robi; na serwerze `cards.get(key, k -> readCard(…))` zamiast `getIfPresent` + `put` (Caffeine wtedy nie
  zostawia wartości liczonej w trakcie `invalidate`).
- `restoreSwap`: gdy zapamiętane pole zagrało albo wykonawca zniknął z listy, formularz zostaje **otwarty z innym polem / wykonawcą** (pierwszą
  dostępną opcją) — obrys to pokazuje, ale gość może stuknąć „Wymień” z rozpędu. Komentarz mówi „is not kept”, co jest prawdą, ale skutek jest
  po cichu inny. Propozycja: wtedy zwinąć formularz albo wybrać pustą opcję „— wybierz —” (`required`). Mutacja J2 przeżyła — brak scenariusza.
- Mutacje J4 (rozwinięcie przez linię „⇄ Wymień wykonawcę”) i J6 (wygasły formularz) przeżyły — dwa krótkie scenariusze.

```js
// scenariusz z kopii (bingo.js): czerwony na 8a9c84a
S2P.scenario({ name: 'review-swap-refresh-race', page: 'guest-bingo', viewport: '390,844',
    setup: { delays: { '/p/ABC12/bingo/swap': 0.3, '/p/ABC12/bingo': 1.0 } },
    run: async function (t) {
        document.querySelector('#bingoFold > summary').click();
        document.querySelector('#bingoGrid [data-bingo-position="6"]').click();
        document.getElementById('bingoSwapCell').value = '12';
        document.querySelector('#bingoSwapForm button[type="submit"]').click();
        document.dispatchEvent(new Event('visibilitychange'));
        await new Promise(function (r) { setTimeout(r, 2000); });
        t.step('the swap\'s answer shown at the end', !!document.querySelector('#guestBingo .s2p-bingo-cell-since'), true);
    } });
```

### P7 — testy: działa

IT „przed wymianą” sprawdza teraz naprawdę (M1 zabita także w IT). Karta „po wymianie” w `GuestBingoWebTest` mówi „zostało 2 z 3”.

### P8 — wygląd: działa

„▾” / „▴” (C4 zabita), obrys wybranego pola (J8 zabita; sam CSS obrysu bez sprawdzenia — C3), twarde spacje w „3 z 3” w obu tekstach (EN i
PL). Audyt bez uwag.

### P9 — teksty i dokumenty: działa (drobne)

- `messages*.properties`: escape'y `\uXXXX` wszędzie (żadnego znaku spoza ASCII), ` ` w „{0} z {1}” i „({0} z {0})”; `bingo.help` i
  `guest.bingo.swap.help` mają argumenty i nie mają `'` (MessageFormat); PL bezosobowo dla gościa, do DJ-a „klikaj” (jak reszta strony DJ-a),
  `ImpersonalPolishTextsTest` zielony. Końce linii bez zmian (LF w `messages*`, szablonach, `SESSION_HANDOFF.md`; CRLF w `05-1k`, `10-2`,
  `11-12`).
- EN `guest.bingo.swap.help` (`messages.properties:1513`): „Swaps a card: 3” → „Swaps per card: 3”.
- Przewodnik PL / EN ma „5 minut” / „3 razy” na sztywno (`guide*.html`), a szablony gościa i DJ-a biorą je z `SWAP_GRACE` / `MAX_SWAPS` —
  przy zmianie stałej przewodnik się rozjedzie. Można `th:text` z `T(…BingoService)`; drobne.
- Polityka PL / EN („chwila każdej wymiany i ich liczba”), `05-1k`, `10-2`, `11-12` — zgodne z kodem.
- `SESSION_HANDOFF.md` (w `main` / `dev` i na gałęzi): „its fixes … on `claude/magical-volta-gsbnp7` … to bring onto the PR's branch before
  the merge” — nieaktualne: poprawki weszły jako #327 / #328 (`main` = `a6c6889`); do uaktualnienia przy następnym commicie dokumentów.

### P10 — CHECK V90, koniec gry pod blokadą: działa

Tabela „Testy”. CHECK odrzuca NULL w `cells`; V90 nigdy nie była na `main` / `dev` w innej postaci. `started_at > now() - RUNS_FOR`
odtwarza `Game.running()`; M6 zabita.

### P11 — `libraryArtists` (bliźniaki) i lista DJ-a w kolumnach (`ca86eb9`)

`BingoService.java:346–360`, `app.css` (`.s2p-bingo-artists`).

Bliźniaki: reguła jest ostrożna — wyrzuca **jeden wiersz** (ten, którego bliźniak ma wykonawcę z większą liczbą piosenek), nie cały
zespół, więc prawdziwy wykonawca traci najwyżej jedną piosenkę w liczeniu. Prawdziwy fałszywy alarm wymaga pary „X — piosenka Y” i „Y —
piosenka X” z tagów — w praktyce nie spotkasz. Utwory z tagami rekordbox nie mają wierszy `swapped` (tylko `addName` je tworzy), więc dotyczy to
tylko nazw bez tagów. Tytuły tytułowe („Iron Maiden - Iron Maiden”) — bliźniak to ten sam wiersz, `n > n` fałsz, zostaje ✓. Remis — oba
zostają (zgodnie z opisem).

- **N3 (drobne)** — porównanie po nazwach wyświetlanych (`:351`) jest wrażliwe na wielkość liter i pisownię: dwa pliki „Elektryczne Gitary -
  Przyjaciel Wie” i „Przyjaciel wie - Elektryczne Gitary” dają dwa zwykłe wiersze (wiersze `swapped` usunięte przez `removeAll` w
  `DjLibraryParser`), a „Wie” ≠ „wie” — „Przyjaciel wie” zostaje (sprawdzone SQL-em). Poprawka: `twin.title_key = r.artists AND twin.artists =
  r.title_key` (klucze są znormalizowane tak samo jak przy łączeniu wersji w `Songs.merge`), `t` z `title_key` — sprawdzone: pomija, ten sam czas.
- M8b przeżyła: test nie odróżnia liczenia piosenek z wierszami `swapped` i bez — jeden wiersz testu z remisem bliskim (np. zespół 2 piosenki,
  odwrócony plik 1) by to złapał.

Kolumny (zrzuty `dj-list-running-*.png`, `dj-list-ended-*.png`, 60 wykonawców, co piąty 60 znaków): 390 px — 1 kolumna, 768 — 2, 1280 i
1920 — 3 (karta strony ma stałą szerokość ok. 800 px, więc 1920 = 1280); nic w bok. Lista z 3 624 px wysokości (telefon) spada do 1 654 px
(laptop, trwająca) i 1 103 px (zakończona). Uwagi (drobne):
- przy 3 kolumnach kolumna ma ~240 px; z „✔ 21:40” i „Cofnij” nawet krótkie nazwy łamią się na dwie linie („Wykonawca / 17”), 60 znaków — na
  pięć (`dj-list-running-1280.png`). Czytelne, ale nierówne; `14.5rem` → `16rem` dałoby 2 kolumny na 768 i 1280 z mniejszą liczbą złamań —
  kwestia gustu;
- kolejność czytania: wierszami (1, 2, 3 w pierwszym rzędzie). Dla DJ-a szukającego nazwy na liście, którą sam wpisał, to obojętne; kolejność
  kolumnami (CSS `columns`) przy odświeżaniu co 4 s przesuwałaby wiersze między kolumnami — wierszami jest lepiej;
- gra zakończona: wiersze bez przycisków dalej mają `min-height: 44px` — luźno, nieszkodliwie.

### N1 — pełna karta bez kodu: „Wszystkie wymiany wykorzystane (3 z 3).” (ważne, prosty błąd tekstu)

`guest-bingo.html:16` (`canSwap … and bingoCard.ticked() < 9`), `:53` (`th:if="${swappable and !canSwap}"`).

Gdy gra ma już `MAX_WINS` zwycięzców, pełna karta nie dostaje kodu; gość widzi 9 z 9, a pod spodem „Wszystkie wymiany wykorzystane (3 z 3).”
— nieprawda (zużył 0) i myli w najgorszym momencie (pełna karta bez nagrody). Zrzut `guest-bingo-full-not-won-390.png`. Test w kopii czerwony.
Poprawka: `th:if="${swappable and bingoCard.swapsLeft() == 0}"`; przy 9 z 9 bez kodu raczej osobne zdanie („Karta pełna — nagrody już
rozdane”), jeśli limit zwycięzców ma być wyjaśniony. Test: `GuestBingoWebTest` z `card(9, null)` (zabije też M11).

## Czy poprawki P1–P10 i „Po pierwszym spojrzeniu właściciela” działają

| punkt | działa? | dlaczego |
|---|---|---|
| P1 | częściowo | zwykły przypadek zamknięty; późne / zbiorcze kliknięcie DJ-a i piosenki > 5 min dalej dają zysk (decyzja) |
| P2 | tak | świeże zagrania pod blokadą, odmowa ✅, wygrana pełnej karty w odpowiedzi; obok nowy błąd N1 |
| P3 | tak | sprawdzone dwiema sesjami `psql` |
| P4 | tak | zamyka wszystkie trzy wyścigi; nie blokuje należnej wygranej |
| P5 | tak | — |
| P6 | częściowo | blokada / `reload` / notka tak; wyścig z odświeżeniem (N2) i ciche przestawienie wyboru w `restoreSwap` |
| P7 | tak | M1 zabita w IT |
| P8 | tak | — |
| P9 | tak (drobne) | EN „Swaps a card”, przewodnik na sztywno, `SESSION_HANDOFF.md` nieaktualny |
| P10 | tak | V90 nigdzie wdrożona w innej postaci |
| „Kiler” (`NOT swapped`) | tak | M8 zabita |
| formularz po odświeżeniu | tak (drobne) | fokus i wybory wracają; ścieżka „niedostępne” bez scenariusza (J2) |
| „Przyjaciel wie” (bliźniaki) | tak, częściowo | dla jednej pisowni tak; różna wielkość liter — nie (N3) |
| lista DJ-a w kolumnach | tak | 1 / 2 / 3 kolumny, nic w bok |
| `run.py` rozmiar okna | tak | regex łapie `viewport: '…'` tylko w bloku scenariusza; w żadnym bloku nie ma drugiego dopasowania ani tekstu w `title`; 6 scenariuszy dostało rozmiar (`guest-bingo-phone-320`, `guest-poll-phone-390` / `-320`, `polls-page-phone-390` / `-320`, `guest-poll-quiz-phone-320`); mierzą `clientWidth` i 44 px — to, co mówią. Ale przeszły także w 1280 px, czyli same nie wiedzą, w jakim oknie są: warto, by `S2P` sprawdzał `document.documentElement.clientWidth` z `viewport` scenariusza przed `run` (drobne) |

## Kolejność poprawek

1. N1 (tekst pełnej karty bez kodu) + test — przed następną imprezą z bingo.
2. N2 (`busy` także dla `swap`; `cards.get` z funkcją) + scenariusz.
3. N3 (bliźniaki po kluczach) — razem z `ca86eb9` albo zaraz po.
4. P1 — decyzja (a) / (b); dopisek „(już grał)” w liście wymiany.
5. Drobne: `restoreSwap`, scenariusze J2 / J4 / J6, EN „Swaps per card”, przewodnik z argumentów, `SESSION_HANDOFF.md`, sprawdzenie rozmiaru okna w `run.py`.

## Poprawki (2026-11-30, ta sama sesja, na prośbę właściciela)

Na gałęzi `claude/peaceful-archimedes-xl6vzh` (wmergowana `claude/magical-volta-gsbnp7`, czyli z `ca86eb9`).

| punkt | co zrobione |
|---|---|
| N1 | `guest-bingo.html`: „Wszystkie wymiany wykorzystane” tylko przy `swapsLeft() == 0`; pełna karta bez kodu nie ma ani formularza, ani tego zdania. Test `aFullCardWithoutACode_offersNoSwap_andDoesNotSayTheSwapsAreUsed` (czerwony przed poprawką; zabija też M11) |
| N2 | `guest-bingo.js`: w trakcie wysyłki wymiany karta nie jest pobierana (`sending`), a karta pobrana przed wymianą nie zakrywa jej odpowiedzi (licznik `swaps`). Serwer: `card` i `hasCard` czytają wiersz przez funkcję ładującą pamięci (`cards.get(key, …)`) zamiast `getIfPresent` + `put` — `invalidate` wymiany czeka na odczyt i usuwa to, co przeczytał. Scenariusz `guest-bingo-swap-not-covered-by-a-refresh` (czerwony przed poprawką) |
| `restoreSwap` | pole już zagrane albo wykonawca niedostępny → formularz zostaje złożony, zamiast otworzyć się z innym wyborem. Scenariusz `guest-bingo-swap-kept-only-as-picked` (czerwony przed); `guest-bingo-swap-opened-by-its-line` (rozwinięcie linią, obrys — luka J4) |
| N3 | `libraryArtists`: bliźniaki po kluczach (`twin.title_key = r.artists AND twin.artists = r.title_key`), wiersz wykluczany po `(title_key, artists)`. Test IT rozszerzony: „Dżem - Whisky” i „whisky - dżem” (inne wielkie litery), wiersz `swapped` przy remisie (luka M8b) |
| lista DJ-a krótsza | z myszą na laptopie (`min-width: 768px` i `pointer: fine` albo `none`) wiersze jednej linii (2,25rem), mniejsze „✔ Zagrane”, kolumny od 12,5rem; telefon i tablet (palec) bez zmian — 44 px. 50 wykonawców: ok. 900 px zamiast ok. 3 600 px (`po-dj-list-compact-1540.png`, `-390.png`). Scenariusze `bingo-list-columns-1280` (wiersze ≤ 40 px) i `-390` (≥ 44 px) |
| P1 | decyzja właściciela: zapas zostaje 5 min dla wszystkich źródeł (dłuższy dla „Zagrane” / ✔ zabrałby ✅ gościowi, który wymienia pole na X i prosi o piosenkę X), znane ograniczenie dopisane w `05-1k`; w liście „Na wykonawcę z listy DJ-a” wykonawcy już zagrani na końcu, „Wilki — już zagrane” (`BINGO_PLAYED` z `plays(game)`, tylko gdy wymiana jest możliwa) — test `theSwapsList_offersTheArtistsPlayedAlreadyLast_soSaid` |
| teksty / dokumenty | EN „Swaps per card”; `05-1k` (N1–N3, lista, P1); `SESSION_HANDOFF.md` (#325–#328 zmergowane, ta gałąź) |

Nie zrobione: scenariusz wygasłego formularza (J6 — stoisko testów nie umie dziś odpowiedzieć przekierowaniem na `POST` wymiany),
liczby w przewodniku z argumentów, sprawdzenie rozmiaru okna w `run.py`.
