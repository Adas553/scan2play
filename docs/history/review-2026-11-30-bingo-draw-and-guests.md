# Przegląd 2026-11-30 — „🎲 Wylosuj 25 z biblioteki” i goście z tytułu w bingo

Zakres: `git diff origin/main...origin/claude/great-bell-cnv4bs` — `b538fcd` „Bingo: "Wylosuj 25 z biblioteki" draws a game's list
from the DJ's library” i `8a7603c` „Bingo: a guest named in a title ("feat. Daft Punk") ticks that artist's field”. Testy, zrzuty i
pomiary w kopii repo (`tools/check.py`, `/tmp/s2p`), regex sprawdzany w `jshell` na klasach skompilowanych z gałęzi przed poprawką.
Drobne poprawki zrobione od razu na tej samej gałęzi (sekcja „Poprawki”); reszta do decyzji.

## Wynik w skrócie

Obie zmiany są małe, dobrze umieszczone i spójne z projektem: losowanie to kilkanaście linii w `bingo.js` bez nowego endpointu, goście
z tytułu to dwie metody w `LibraryKey` użyte tylko w `BingoService.readPlays` — klucze kolejki (`LibraryKey.of`), znaczki biblioteki
✓ / ? / ✗ i kolumny bazy bez zmian. Testy zielone, audyt bez uwag. Jeden prawdziwy błąd regexu (G1, poprawiony), reszta to czytelność
dla DJ-a i drobiazgi.

1. **G1 (błąd, poprawiony)** — gość poza nawiasem, a po nim wersja w nawiasie: „I Feel It Coming feat. Daft Punk (Radio Edit)”,
   „Titanium ft. Sia [Extended Mix]” → `guestsIn` = `[]`. To częsta postać nazw plików i tytułów w Serato / rekordbox.
2. **D1 (do poprawy, tekst)** — pomoc przycisku nie mówi, że gra jeszcze nie ruszyła; jest długa (trzy zdania, ~170 znaków).
3. **D2 (do poprawy, telefon)** — przy 390 px po dotknięciu „🎲” pole z listą jest nad ekranem; zmianę widać tylko po wyłączonych
   „+” i liczniku.
4. **D3 (do decyzji)** — biblioteka z 12–24 wykonawcami: „Wylosuj 14 z biblioteki” wstawia zawsze tych samych 14 (tylko w innej
   kolejności), a pomoc obiecuje „inną” listę.
5. **D4 (do decyzji)** — na liście DJ-a pole zaznaczone przez feat. pokazuje tylko „🎧 22:14”; DJ, który nie grał Daft Punk, nie wie
   czemu.
6. Drobiazgi: `btn-outline-info` jedyny w projekcie (N1), „(with X)” Spotify nie jest gościem (N2), fałszywe trafienia „12 ft tall”
   (N3), „Start here” ponad 4 KB (N4), pełne nazwy klas w teście (N5, poprawione).

## Testy i sprawdzenia

| co | wynik |
|---|---|
| `check.py unit` (gałąź `8a7603c`) | **1663 / 0 failed** |
| `check.py it -t BingoServiceIT` | **16 / 0 failed** (pierwsze podejście: błąd hasła `postgres` w kontenerze — nie kod) |
| `check.py browser` — 19 scenariuszy bingo (`guest-bingo-*`, `bingo-*`, `tv-bingo`) | **19 / 0 failed** |
| `check.py audit -t bingo` (320 / 390 / 1280) | 3 strony × 3 szerokości: 0 przewijania w bok, 0 błędów konsoli (CSP), 0 celów < 44 px |
| po poprawkach: `unit -t LibraryKeyTest,BingoPageRenderTest,BingoServiceTest`, `it -t BingoServiceIT`, te same 19 scenariuszy | 47 / 0, 16 / 0, 19 / 0 |
| `jshell`, `guestsIn` — czas (po rozgrzaniu) | typowy tytuł 7,5 µs, bez gościa 1,3 µs (`LibraryKey.of` tej samej linii: 9,3 µs); tytuł 200 znaków z niezamkniętym nawiasem i jednym „feat.” 33 µs. `readPlays` przy 2 × 1000 wierszy: ≤ 15 ms dodatkowo, raz na `PLAYS_FRESH` = 10 s na grę — bez znaczenia. Dłuższych tytułów baza nie trzyma (`deck_play.title` 200, `song_name` 255) |
| zrzuty `/dj/bingo` bez gry (`bingo-new.html`, 390 i 1280 px) | `docs/history/review-2026-11-30-shots-bingo-draw/` |

### `GUESTS` — przypadki brzegowe (`jshell`, gałąź przed poprawką)

| tytuł | `guestsIn` | ocena |
|---|---|---|
| „Left Behind”, „Soft Cell”, „Gift of Love”, „Swift” | `[]` | ✓ „ft” w środku słowa nie jest gościem (prefiks `^` / spacja / nawias) |
| „Song (feat. A) [ft. B]”, „Song (feat. A, B and C)”, „Song feat. A - Remix feat. B” | `a, b` / `a, b, c` / `a, b` | ✓ kilka featów, podział jak `ARTISTS` |
| „Song (feat. Daft Punk” (nawias niezamknięty) | `daftpunk` | ✓ do końca linii |
| „Song (Feat. The Weeknd)”, „Song (feat. Lil Nas X)” | `weeknd`, `lilnasx` | ✓ „The” zdjęte jak w kluczu; „ X” na końcu to nie separator |
| **„I Feel It Coming feat. Daft Punk (Radio Edit)”, „Titanium feat. Sia (Extended)”** | **`[]`** | ✗ **G1** — grupa nie może zawierać „(”, a „(” nie było końcem |
| „Song ft.Sia” (bez spacji) | `[]` | tak samo jak klucz kolejki (`FEATURING` też wymaga spacji) — spójne |
| „12 ft tall”, „A Feat of Strength” | `tall`, `ofstrength` | fałszywe trafienie, nieszkodliwe (N3) |
| „Song (with Bebe Rexha)” | `[]` | N2 |
| `guestsOf("Kygo feat. Selena Gomez - It Ain't Me (feat. Selena Gomez)")` | `selenagomez` | ✓ już w `artists`; suma bez powtórzeń |
| `guestsOf("A - B - C (feat. D)")`, `guestsOf("Artist-Song (feat. Z)")` | `d`, `z` | ✓ dzieli na pierwszym „ - ” jak `LibraryKey.of`; bez „ - ” cała linia jest tytułem — jak w `of` |

### Czy testy łapią regresję

- `LibraryKeyTest.theGuestsOfATitle` — usunięcie gałęzi nawiasów, `^`, podziału `ARTISTS` albo cięcia w `guestsOf` daje czerwień.
  Nie łapał G1 (dopisane, czerwone na starym regexie — tabela wyżej).
- `BingoServiceIT` — bez `with(…)` w gałęzi seta albo próśb `plays.get(…)` jest `null` → czerwony. Oba źródła sprawdzone osobno (🙋 Daft
  Punk, 🎧 Sanah).
- `bingo-list-draw` — łapie: brak zastąpienia listy, powtórki, wykonawcę spoza biblioteki, „+” niewyłączone, brak licznika, losowanie
  bez tasowania (pięć prób tej samej listy). Nie łapie: tasowania z odchyleniem (`sort(() => Math.random() - .5)`) — rozsądnie, test
  rozkładu w przeglądarce byłby kruchy; „+” po losowaniu → potem wcześniejsza lista (włącza wszystkie „+” — to stare zachowanie
  `data-bingo-use`, nie zmienione); że przycisk nie wysyła formularza (`type="button"` — kliknięcie w scenariuszu i tak by przeładowało
  stronę i scenariusz by padł).
- `BingoPageRenderTest.theDraw_takesAtMostTheLibrarysArtists_andNeedsEnoughForAGame` — 14 → „Wylosuj 14”, 11 → bez przycisku ✓.

## Punkty

### G1 — gość przed nawiasem wersji nie zaznacza pola (błąd, poprawiony)

`LibraryKey.java:86` (`GUESTS`): grupa `([^()\[\]]+?)` kończyła się tylko na `)` / `]`, ` - ` albo końcu linii. Przy „feat. Daft Punk
(Radio Edit)” po „Daft Punk ” stoi „(” — ani koniec, ani znak grupy — więc dopasowanie przepadało. Klucz kolejki tego nie dotyczy
(`FEATURING` tnie do myślnika, `BRACKETS` osobno). Poprawka: koniec także przed nawiasem otwierającym (`(?=[(\[])`); Javadoc wymienia ten
przypadek. Test: dwa przypadki w `LibraryKeyTest` (plus nawias niezamknięty i „Left Behind” zapisane wprost).

### D1 — pomoc „🎲” nie mówi, że gra nie ruszyła (do poprawy, tekst)

`messages_pl.properties:1476` / `messages.properties:1479`. Przycisk stoi między polem a „Zacznij grę”, więc DJ, który zna stronę, się
domyśli; ale „Wylosuj” może brzmieć jak „losuj karty”. Teksty strony mówią do DJ-a na „Ty” („zagrasz”, „Twoja biblioteka”) — tu też,
zgodnie z resztą; `ImpersonalPolishTextsTest` tego nie dotyczy (bez „DJ” z czasownikiem). Propozycja (krócej, z tym, czego brakuje):

- PL: „Zastępuje listę w polu wykonawcami, których piosenek masz najwięcej. Gra ruszy dopiero po „Zacznij grę” — usuń tych, których
  dziś nie zagrasz.”
- EN: „Replaces the list with your artists with the most songs. Nothing starts until “Start the game” — take out anyone you won’t play
  tonight.”

„Dotknij jeszcze raz” można pominąć — kostka sama to mówi; jeśli D3 zostanie, i tak trzeba by go warunkować.

### D2 — telefon: po losowaniu lista jest poza ekranem (do poprawy, decyzja o zachowaniu)

Zrzut `bingo-new-390.png`: pole 605–860 px, „🎲” ok. 995 px — przy wysokości ekranu 844 px pole jest nad nim. Losowanie nic nie
przewija (`bingo.js:54–68`); DJ widzi tylko wyłączone „+”. Propozycja: po losowaniu `field.scrollIntoView({ block: 'nearest' })` (bez
fokusu — klawiatura telefonu by wyskoczyła), scenariusz przy 390 px sprawdzający, że pole jest w oknie (czerwony przed). Alternatywa:
przenieść „🎲” nad pole (obok etykiety) — wtedy jasne też, że zastępuje to, co w polu, ale rozdziela je od listy „+”.

### D3 — biblioteka 12–24: „Wylosuj 14” to zawsze ci sami (do decyzji)

`bingo.html:82–83`: `drawn = min(DRAW_ARTISTS, size)`. Przy 14 wykonawcach każde dotknięcie daje tę samą czternastkę w innej kolejności,
a pomoc mówi „by wylosować inną”. Opcje: (a) przy `size <= DRAW_ARTISTS` przycisk „Wstaw wszystkich z biblioteki (14)” i bez zdania o
ponownym losowaniu; (b) pokazywać „🎲” dopiero od `size > DRAW_ARTISTS`; (c) zostawić. Polecam (a) — jeden tekst więcej, a DJ z małą
biblioteką też ma listę jednym dotknięciem.

### D4 — DJ nie widzi, że pole zaznaczył feat. (do decyzji)

`fragments/bingo-live.html:32`: obok wykonawcy „🎧 22:14” / „🙋 22:14”. Ikona i godzina wystarczą, gdy wykonawca grał pod własnym
nazwiskiem; przy feat. DJ widzi „Daft Punk 🎧 22:14”, choć grał The Weeknd. Ma godzinę — dopasuje do seta w programie — więc to nie
błąd, ale pytanie gości „czemu mam Daft Punk?” DJ rozwiąże szybciej z tytułem. Propozycja: `Play` z polem `song` („The Weeknd - I Feel It
Coming (feat. Daft Punk)”, z `deck_play.artist`/`title` albo `song_name`, które `readPlays` już czyta — zero nowych zapytań) w `title`
znacznika, a przy feat. dopisek „· feat.” w tekście. Koszt: rekord, dwa zapytania z jedną kolumną więcej, test renderu.

### Liczba 25 (`BingoService.java:104`)

Dobra. Pomoc pola mówi „20 to ok. 1,5 godziny, 30 — ok. 2,5”; 25 to ok. 18 piosenek z listy do pierwszej pełnej karty (`bingo.js`
`showCount`, `songsToFullCard`) — ok. 2 godziny, jak w Javadocu. Losowanie z 40 wykonawców z największą liczbą piosenek (`LIBRARY_SUGGESTED`)
sprawia, że 25 to prawie 2/3 puli — lista będzie „typowa” dla DJ-a; mniejsze N dawałoby większą różnorodność, ale dłuższą grę przy
rzadkich wykonawcach. Zostawić.

### Wpływ na „⇄ Wymień”, wygrane, pamięć podręczną

- `swap` czyta `readPlays` na świeżo (`BingoService.java` ok. 542) — pole zaznaczone przez gościa z tytułu jest `TICKED` i odmowa jest
  spójna z ✅ na karcie gościa. `SWAP_GRACE` liczy od `Play.at` (najpóźniejsze zagranie pola, `later`) — goście tylko dodają zagrania,
  logika bez zmian.
- Wygrane: zagrań może być tylko więcej (monotonicznie), więc żadna zapisana wygrana nie „przestaje” być pełną kartą. Po wdrożeniu gra,
  która trwa, policzy feat. także dla piosenek sprzed wdrożenia — jednorazowe i zgodne z regułą.
- `PLAYS_FRESH` (10 s, na grę) bez zmian; koszt w tabeli wyżej.
- Wiersz seta bez wykonawcy (Serato: „Artist - Title” w tytule) — `guestsIn` czyta całą linię, więc znajdzie też feat. z części
  wykonawcy; ci są już w `artists_key`, wynik ten sam. Bez zmian.

### Drobiazgi

- **N1** — `bingo.html:84` `btn-outline-info`: jedyny w szablonach (reszta: `-light` 109, `-secondary` 62). Na zrzutach turkus jest
  bliski akcentowi „Zacznij grę” — przycisk wyróżnia się jako pomocnik, ale rywalizuje z główną akcją. Propozycja: `btn-outline-light`
  (jak inne akcje drugiego rzędu); decyzja wyglądu — zostawione. Klasa `s2p-bingo-use` daje tylko 44 px wysokości (`app.css:2028`) —
  w porządku.
- **N2** — „(with Bebe Rexha)” (Spotify) nie jest gościem; „with” w nawiasie na początku byłoby bezpieczne, „with” w tytule nie
  („Dancing with Myself”). Dopisać, gdy ktoś zgłosi.
- **N3** — „12 ft tall”, „A Feat of Strength” dają „gościa” „tall” / „ofstrength”; zaznaczy to pole tylko wykonawcy o takiej nazwie —
  nieszkodliwe.
- **N4** — `SESSION_HANDOFF.md` „Start here” 4,6 KB (limit 4 KB; na `main` już 4,2 KB) — wpis skrócony do dwóch linii (poprawka); sekcja wciąż 4,4 KB —
  przy najbliższym porządku po wydaniu przenieść zmergowane wpisy do `docs/history/`.
- **N5** — `BingoPageRenderTest`: `java.util.stream.Stream` / `IntStream` pełnymi nazwami — importy (poprawka).
- Spójność: komentarze mówią „dlaczego”, bez historii ✓; escape'y `\uXXXX` w obu `messages*.properties` (z parą zastępczą dla 🎲) ✓;
  końce linii jak w `main` (`05-1k-bingo.md` CRLF, reszta LF; `git ls-files --eol`) ✓; CSP — żadnego inline, obsługa w `bingo.js` przez
  `data-bingo-draw` ✓; `05-1k-bingo.md` opisuje oba (pula 40, ≥ 12, „nic nie wysłane do «Zacznij grę»”, `guestsIn` / `guestsOf`, scenariusz
  w liście testów) ✓.

## Poprawki (2026-11-30, ta sama sesja)

| punkt | co zrobione |
|---|---|
| G1 | `LibraryKey.GUESTS`: koniec także przed „(” / „[”; Javadoc. `LibraryKeyTest.theGuestsOfATitle`: „feat. Daft Punk (Radio Edit)”, „ft. Sia [Extended Mix]” (czerwone przed), nawias niezamknięty, „Left Behind” |
| N4 | wpis gałęzi w „Start here” krótszy, z odnośnikiem do tego przeglądu |
| N5 | importy `Stream` / `IntStream` w `BingoPageRenderTest` |

Do decyzji właściciela: D1 (tekst pomocy), D2 (przewinięcie albo miejsce „🎲”), D3 (mała biblioteka), D4 (tytuł przy znaczniku), N1
(kolor przycisku).

## Poprawki wg zaleceń (2026-11-30, ta sama sesja, na prośbę właściciela)

| punkt | co zrobione |
|---|---|
| D1 | pomoc „🎲” (PL / EN): „Zastępuje listę w polu wykonawcami, których piosenek masz najwięcej. Gra ruszy dopiero po „Zacznij grę” — usuń tych, których dziś nie zagrasz.” — asercja w `BingoPageRenderTest` |
| D2 | `bingo.js`: po losowaniu `field.scrollIntoView({ block: 'nearest' })`, bez fokusu (bez klawiatury telefonu). Scenariusz `bingo-list-draw-shows-the-list` (390 × 844: „🎲” u góry ekranu, pole nad nim → po dotknięciu pole na ekranie, bez fokusu) — czerwony przed (timeout), zielony po |
| D3 | biblioteka z nie więcej niż 25 wykonawcami: „Wstaw wszystkich z biblioteki (14)” / „Add all 14 from your library” (`bingo.new.draw.all`) zamiast „🎲 Wylosuj 14”; nowa pomoc nie obiecuje „innej” listy. `BingoPageRenderTest.theDraw_ofASmallLibrary_putsAllOfIt_andNeedsEnoughForAGame` (czerwony przed) |
| D4 | `BingoService.Play` ma `song` („Artist - Title” z `deck_play.artist` / `title` przez `SetSong.name()` albo `song_name`; `null` dla „✔” DJ-a) i `guest` (pole zaznaczone tylko przez gościa z tytułu). `note` dostaje artystów i gości osobno (`with` usunięte); te same dwa zapytania, jedna kolumna więcej. Na liście DJ-a znacznik „🙋 21:50 · feat.” (`bingo.source.feat`), piosenka w `title`. Do gości (`BingoView` bierze tylko `keySet`) i do JSON-a nic nie trafia. `BingoServiceIT` (`song` / `guest` dla 🙋 Daft Punk, 🎧 Sanah, Dżem, Wilki) i `BingoPageRenderTest` (czerwone przed) |
| N1 | „🎲” `btn-outline-light`, jak inne akcje drugiego rzędu |
| `05-1k-bingo.md` | D2–D4 i nowy scenariusz dopisane |

Sprawdzenia po poprawkach: `check.py unit` 1663 / 0; `it -t BingoServiceIT` 16 / 0; 20 scenariuszy bingo / 0; `audit -t bingo` (320 /
390 / 1280) bez uwag. Zrzuty `po-bingo-list-390.png` („Artist 3 🙋 21:50 · feat.” w jednej linii, jak pozostałe znaczniki) i `po-bingo-new-390.png`
(nowa pomoc, jasny obrys „🎲”).

Zostaje bez zmian: N2 („(with X)” — gdy ktoś zgłosi), N3 (nieszkodliwe), N4 („Start here” — przy porządku po wydaniu).
