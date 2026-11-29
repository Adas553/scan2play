# Przegląd 2026-11-29 (niezależny) — „Zgadnij piosenkę” (V87) i „Bingo muzyczne” (V88)

Zakres: gałąź `claude/zealous-knuth-onh7p4` (`637d0ab`), `git diff origin/main...origin/claude/zealous-knuth-onh7p4` — PR-y #323
(`main`) i #324 (`dev`); merge `main` do gałęzi poza zakresem. Kod czytany w osobnym `git worktree` gałęzi, testy w kopiach
(`tools/check.py`), nic w gałęzi nie zmienione. Dokumenty (`05-1j`, `05-1k`, `docs/ideas.md` 22) czytane jako opis zamiaru, sprawdzane
z kodem.

## Wynik w skrócie

**Zgadywanka** jest zrobiona dobrze: poprawna odpowiedź ani wyniki nie trafiają do HTML gościa i TV, dopóki pytanie trwa — nie są
ukryte stylem, tylko nie ma ich w modelu (`Poll.resultsShown`, `answerShown`; jedyna droga do `results` gościa i TV to `PollView`, także
po `POST` głosu). `correctOf` dobrze przenosi zaznaczone pole po usunięciu pustych i powtórzeń, a `results_hidden` przy zgadywance jest
zawsze zapisywane jako `false`. Do poprawy jedna rzecz: „Zadaj ponownie” zakończonej zgadywanki (P5).

**Bingo** ma porządny rdzeń: deterministyczna karta z SHA-256, blokady (start pod wierszem imprezy, karta pod wierszem gry, wygrana
`WHERE code IS NULL` + unikalny indeks), IDOR zamknięty (`party_code` w każdym `UPDATE`/`DELETE`), XSS i CSP w porządku (wszystko przez
`th:text` / `th:attr`, JS bez `innerHTML` z danych DJ-a poza szablonem z serwera, nic inline), polityka prywatności zgodna z tym, co
zapisuje kod. Ale strona DJ-a w obecnej postaci **nie nadaje się do użycia**, a kilka zasad gry krzywdzi uczciwych gości:

1. **P1 (błąd, UI)** — kolizja nazw klas CSS: na stronie DJ-a **wszystkie przyciski „✔ Zagrane” / „Cofnij” leżą jeden na drugim w
   prawym górnym rogu karty gry** (na plakietce „trwa”); da się kliknąć tylko ostatni. Na karcie gościa każde pole ma przez tę samą
   kolizję pustą kreskę i 44 px wysokości pod nazwą. Testy, scenariusze i audyt tego nie widzą.
2. **P2 (ważne)** — po „Zakończ grę” DJ **nie widzi już zwycięzców ani przycisku „✔ Wydane”**, a TV pokazuje kody jeszcze przez
   15 minut i goście przychodzą z kodami.
3. **P3 (ważne)** — pełna karta wygrywa dopiero, **gdy gość na nią spojrzy, i tylko póki gra trwa**: kolejność zwycięzców to kolejność
   odświeżeń, a „Zakończ grę” zaraz po decydującej piosence odbiera wygraną każdemu, kto nie zdążył zajrzeć.
4. **P4 (ważne, wydajność)** — odczyt próśb „Zagrane” (`song_requests.played_at`) nie ma indeksu: 4–16 ms na ciepło, 14–30 ms na
   zimno, dla każdej trwającej gry co 10 s. Po dodaniu indeksu 0,06–0,18 ms.
5. **P5 (ważne)** — „Zadaj ponownie” zakończonej zgadywanki: odpowiedź już znana, stare głosy zostają, „Zgadło X%” kłamie.
6. **P6 (ważne, do decyzji)** — kod na TV może przeczytać każdy na sali. Kod nie jest więc dowodem wygranej; przewodnik nie mówi
   DJ-owi, żeby patrzył na kartę w telefonie.

Reszta to drobne (P7–P16): napisy przycisków, sesja z `GET /p/{code}/bingo` bez ciasteczka, wiele kart z jednego adresu i
wyczerpanie `MAX_CARDS`, 7 z 19 mutacji przeżyło, licznik listy w JS inny niż na serwerze, `/pro`, przewodnik, „Nowości”.

## Testy i sprawdzenia

- `tools/check.py all` (worktree gałęzi; `TMPDIR=/tmp/s2p`, Chrome z `/opt/pw-browsers`, PostgreSQL 16 kontenera po
  `ALTER USER postgres PASSWORD '1111'`): **unit 1648/1648**, **it 270/270**, **browser 513/514** — czerwony tylko znany
  `kiosk-full-fits-820x1180` (strona się przewija, lista nie dochodzi do ostatniej piosenki — był czerwony już na czystym `main`).
- `check.py audit -t polls,bingo,guest,tv,summary,dashboard`: 70 stron × 3 szerokości, **bez przewijania w bok i bez błędów
  konsoli/CSP**; 4 małe cele, te same co na `main` („Szczegóły”/„Details” 36 px, dwa linki godzin 22 px). Audyt **nie łapie P1**:
  nałożone przyciski nie wystają poza ekran i każdy ma 44 px.
- **EXPLAIN (ANALYZE, BUFFERS)** na throw-away bazie `s2p_review` (PostgreSQL 16, migracje V1–V88; 1000 imprez, 2,06 mln próśb — jedna
  impreza z 62 000 —, 2 mln piosenek setu, biblioteka 50 000 utworów, 1000 trwających gier po 200 kart). Po teście baza usunięta.

  | zapytanie (`BingoService`) | plan | czas |
  |---|---|---|
  | `deck_play` od startu gry (`readPlays`) | `idx_deck_play_party_started`, Index Cond na obu kolumnach | 1,5 ms (222 wiersze) |
  | `song_requests` `played_at` od startu, impreza z 2000 próśb | `idx_party_decision_time` (tylko `party_code`) + filtr, **2000 wierszy odrzuconych** | **14 ms zimno / 4 ms ciepło** |
  | to samo, impreza z 62 000 próśb | jw., **61 906 odrzuconych** | **30 ms / 16 ms** |
  | to samo z `(party_code, played_at) WHERE played_at IS NOT NULL` | Index Scan Backward | 0,06 / 0,18 ms |
  | `libraryArtists` (GROUP BY 50 000 utworów) | Seq Scan + sort (jedna impreza w tabeli; przy wielu — PK) | 64 ms, raz na 10 min |
  | `wins` / `codesOnTv` | `uk_party_bingo_card_code` (częściowy) | 0,1 ms |
  | `shown` / `running` | `idx_party_bingo_party` / `uk_party_bingo_running` | 0,03 / 0,02 ms |
  | `readCard` | PK `(bingo_id, voter)` | 0,03 ms |
  | `playedBetween` (podsumowanie) | `idx_party_bingo_party` + podzapytanie po indeksie kodów | 0,07 ms |
  | nocny `purge` (1000 gier, 200 000 kart) | Seq Scan `party_bingo` + kaskada po PK kart | 317 ms (raz na dobę) |

- **Zapytania na jedno wejście gościa** przy trwającej grze: nowy gość — `hasCard` (1) + `readCard` (1) + transakcja karty (4) +
  `plays` (3, ale wspólne dla całej sali przez 10 s); powracający — 0 przez 10 min (pamięć `cards`), potem 2 (`hasCard` i `readCard` czytają
  ten sam wiersz dwa razy — drobiazg). TV co 10 s: 1 zapytanie (`wins`), `shown` z pamięci 2 s. Strona DJ-a co 4 s: dostęp + `game` +
  `wins` (+ `plays` z pamięci). Rozsądnie, z wyjątkiem P4.
- **Zrzuty** (DevTools, `deviceScaleFactor: 2`, strony z `target/browser-harness/` po `check.py unit`):
  `review-2026-11-29-shots-guest-games/` — `bingo-390.png`, `bingo-1280.png` (P1 widać od razu), `bingo-new-390.png`,
  `guest-bingo-390.png` (złożona), `guest-bingo-320-open.png`, `guest-bingo-won-390.png`, `polls-quiz-390.png`, `polls-quiz-1280.png`,
  `guest-poll-quiz-390.png`, `tv-bingo-1280x720.png`, `tv-poll-quiz-1280x720.png`, `tv-poll-quiz-1920x1080.png`. Podsumowania z linią
  bingo nie ma w uprzęży (`SummaryPageTest` sprawdza tylko tekst) — nie oglądane. Strony z pytaniem i bingo naraz też nie ma; z
  wysokości obu złożonych kart (~130 px każda przy 390 px) wynika, że na 320 × 640 „Wyślij prośbę” spadnie tuż pod krawędź ekranu
  (szacunek, nie zmierzone).
- **Mutacje** — każda w świeżej kopii worktree, potem `check.py unit -t …` i `check.py it -t …` klas tej funkcji (Bingo:
  `BingoServiceTest`, `GuestBingoWebTest`, `BingoPageRenderTest`, `BingoServiceIT`; pytania: `PollServiceTest`, `GuestPollWebTest`,
  `PollsPageRenderTest`, `TvScreenWebTest`, `PollServiceIT`). Scenariuszy przeglądarki i pozostałych klas nie uruchamiano przy mutacjach.

  | # | mutacja | wynik |
  |---|---|---|
  | M1 | karta zawsze liczy od swojego powstania (bez `LATE_AFTER`) | zabita (unit) |
  | M2 | późna karta liczy od startu (`LATE_AFTER` → 12 h) | zabita (unit, it) |
  | M3 | `answerShown` także w trakcie pytania | zabita (unit) |
  | M4 | `resultsShown` ignoruje zgadywankę | zabita (unit) |
  | M5 | wygrana bez `WHERE code IS NULL` | zabita (it) |
  | M6 | `ENDS`: 1200 h zamiast 12 h | **przeżyła** |
  | M7 | `codesOnTv` pokazuje kody wydane | zabita (it) |
  | M8 | `codesOnTv` bez 15 minut | **przeżyła** |
  | M9 | limit adresu wyłączony | zabita (unit) |
  | M10 | limit adresu zużywany przy każdym wejściu (bez `hasCard`) | **przeżyła** |
  | M11 | „✔ Wydane” bez `party_code` (IDOR) | zabita (it) |
  | M12 | `MAX_CARDS` wyłączony | **przeżyła** |
  | M13 | `cellsOf`: `nextInt(size)` zamiast `i + nextInt(size - i)` (powtórzenia na karcie) | **przeżyła** |
  | M14 | `correctOf` zwraca numer pola bez przeliczenia | zabita (unit) |
  | M15 | zakończona gra znika z telefonów i TV od razu (bez `SHOWN_AFTER_END`) | **przeżyła** |
  | M16 | „✔ Zagrane” na zakończonej grze | zabita (it) |
  | M17 | zakończona gra tworzy sesję | zabita (unit) |
  | M18 | pełna karta wygrywa też po końcu gry | **przeżyła** (to zmiana, którą proponuję w P3 — żaden test nie pilnuje obecnej zasady) |
  | M19 | `results_hidden` zapisywane dla zgadywanki | zabita (it) |

## Punkty

### P1 — kolizja klas `.s2p-bingo-mark` i `.s2p-bingo-artist`: przyciski DJ-a nałożone, pola gościa zniekształcone (błąd)

`src/main/resources/static/css/app.css:1993` — `.s2p-bingo-mark { position: absolute; top: 0.15rem; right: 0.25rem; … }` jest
pomyślane dla ✅ w polu karty gościa (`fragments/guest-bingo.html:30`), ale tę samą klasę ma przycisk „✔ Zagrane” / „Cofnij” DJ-a
(`fragments/bingo-live.html:32`). `li` listy nie ma `position: relative`, więc **każdy przycisk ląduje w tym samym miejscu**: w prawym
górnym rogu `.card` trwającej gry, na plakietce „trwa” (`bingo-390.png`, `bingo-1280.png`). Klika się tylko wierzchni przycisk, czyli
ostatniego wykonawcę listy. DJ, który chce zaznaczyć „Wilki”, zaznacza kogoś innego, a zaznaczenie pola daje gościom wygrane.
W drugą stronę: `app.css:1999` `.s2p-bingo-artist { min-height: 44px; border-bottom: … }` (wiersz listy DJ-a) trafia też w nazwę
wykonawcy w polu karty gościa (`guest-bingo.html:31`), stąd pusta kreska i nazwa przesunięta w górę w każdym polu
(`guest-bingo-320-open.png`). ✅ zachodzi też na długą nazwę („Kygo & Selena…”, `guest-bingo-won-390.png`).
Scenariusz `bingo-live-refresh` sprawdza treść, nie położenie, a audyt mierzy tylko wystawanie poza ekran i rozmiar.
**Poprawka:** osobne nazwy klas dla strony DJ-a (np. `s2p-bingo-list-row`, `s2p-bingo-mark-btn`) albo zawężenie do
`.s2p-bingo-cell .s2p-bingo-mark`, i `padding-right` w polu na ✅. Do tego scenariusz: każdy przycisk „✔ Zagrane” mieści się w
`getBoundingClientRect()` swojego wiersza, a przyciski się nie pokrywają. Zobaczyć czerwone, potem zielone.

### P2 — po „Zakończ grę” DJ traci listę zwycięzców i „✔ Wydane” (ważne)

`DjBingoController.java:62` — `addRunning` tylko dla gry, która trwa; `bingo.html:98–112` („Wcześniejsze gry”) pokazuje datę,
wykonawców i karty, bez zwycięzców (komentarz szablonu obiecuje „cards and winners”). Tymczasem TV pokazuje kody jeszcze
`SHOWN_AFTER_END` = 15 min (`BingoView.addForScreen` → `shown`), telefon zwycięzcy też. Typowy przebieg: ostatnia piosenka, „Zakończ
grę”, goście podchodzą z kodami — i DJ nie ma ich z czym porównać ani jak zdjąć z TV. **Poprawka:** na stronie DJ-a pokazywać
zwycięzców z „✔ Wydane” dla gry z `shown()` (trwającej albo zakończonej < 15 min), a w „Wcześniejszych grach” przynajmniej ich liczbę
(jak w podsumowaniu); `give` już działa na zakończonej grze.

### P3 — wygrana tylko przy spojrzeniu gościa i tylko póki gra trwa (ważne)

`BingoService.java:380` — `card.ticked() == CELLS && game.running()`: kod powstaje w `card()`, czyli przy wejściu gościa na stronę
lub „↻ Sprawdź kartę” (karta nie odświeża się sama). Skutki:
- kolejność zwycięzców (`won_at`, lista DJ-a, TV) to kolejność **odświeżeń**, nie zapełnienia karty;
- DJ, który kończy grę zaraz po decydującej piosence (przy 3 wygranych to naturalne), odbiera wygraną każdemu, kto nie zdążył zajrzeć.
  Potwierdzenie mówi „nikt już nie wygra”, ale gość widzi potem kartę z 9 ✅ i „Gra zakończona”.

`readPlays` już przycina zagrania do `endedAt` (`BingoService.java:300`), więc wygrana po końcu jest bezpieczna. **Poprawka:**
pozwolić wygrać karcie pełnej na moment końca, póki gra jest pokazywana (`SHOWN_AFTER_END`) — warunek `game.running()` zamienić na
`game.running() || game.endedAt() != null` w oknie `shown()` (M18 pokazuje, że żaden test tego nie pilnuje). W przewodniku i w
`guest.bingo.help` jedno zdanie: „Karta nie odświeża się sama — stuknij ↻ po piosence”. Opcjonalnie `won_at` = moment zapełnienia
(najpóźniejsze z dziewięciu `Play.at`), żeby kolejność była uczciwa.

### P4 — `song_requests.played_at` bez indeksu: każde odświeżenie zagrań gry przegląda wszystkie prośby imprezy (ważne, wydajność)

`BingoService.java:305` — `WHERE party_code = ? AND played_at >= ? AND played_at <= ? ORDER BY played_at DESC LIMIT 1000`. Na
`song_requests` są indeksy `(party_code)`, `(party_code, decision, requested_at)`, `(party_code, requested_at) WHERE NOT added_by_dj`,
żaden z `played_at`. Planista bierze wszystkie wiersze imprezy i filtruje: 2000 próśb → 14 ms na zimno, 62 000 (stały klub z
jednym kodem od lat) → 30 ms. Odczyt idzie raz na `PLAYS_FRESH` = 10 s na każdą grę, którą ktoś ogląda. 1000 trwających gier to
1,5–3 s pracy bazy na każde 10 s, przy zimnym buforze więcej. **Poprawka (V89):**
`CREATE INDEX idx_song_requests_party_played ON public.song_requests (party_code, played_at) WHERE played_at IS NOT NULL;` →
0,06–0,18 ms (zmierzone). `05-1k-bingo.md` wymienia tylko `idx_deck_play_party_started` — dopisać.

### P5 — „Zadaj ponownie” zakończonej zgadywanki: odpowiedź znana, stare głosy zostają (ważne)

`polls.html:96` pokazuje „Zadaj ponownie” każdemu niezapisanemu pytaniu, także zgadywance. `PollService.askLocked` (`:289`) zmienia
tylko `opened_at` / `closed_at`, głosów nie czyści. Po zakończeniu sala zobaczyła ✅ na telefonach i TV, więc po ponownym zadaniu każdy
może zmienić głos na poprawny, a „Zgadło X% sali” liczy też stare głosy. Dokument (`05-1j`) to opisuje („ukrywa ją znowu”), ale ponowne
ukrycie nic tu nie daje. **Poprawka:** dla zakończonej zgadywanki zamiast „Zadaj ponownie” pokazać „Popraw jako nowe” (to już jest),
albo przy ponownym zadaniu zgadywanki czyścić jej głosy (z potwierdzeniem).

### P6 — kod na TV czyta każdy na sali (ważne, do decyzji właściciela)

`tv.html:36–39` pokazuje kody niewydanych wygranych przez 15 min. Kod ma być tym, co „gość pokazuje DJ-owi”, ale każdy może go
przepisać z ekranu i podejść pierwszy. Po „✔ Wydane” prawdziwy zwycięzca widzi na telefonie „✔ Nagroda wydana” — spór się wyda, ale
nagroda już poszła. Zgadywanie kodów nie jest problemem: DJ porównuje z listą, a kodów jest 32 768. **Propozycja:** TV mówi tylko
„🎉 Bingo! 2 osoby — podejdź do DJ-a z telefonem”, bez kodów (albo z kodem częściowo zasłoniętym), a przewodnik i `bingo.help` mówią
DJ-owi: „sprawdź kartę na telefonie gościa — kod i dziewięć ✅”. To decyzja właściciela (TV z kodami była w analizie).

### P7 — napisy przycisków „✔ Zagrane” / „✔ Wydane” wyglądają jak stan (drobne)

`messages_pl.properties`: `bingo.wins.give=✔ Wydane` (przycisk) obok `bingo.wins.given=✔ wydane` (stan) — różni je tylko wielkość
litery. Podobnie `bingo.mark=✔ Zagrane`: DJ o drugiej w nocy przeczyta to jako „już zagrane”. „Zagrane” w panelu kolejki też jest
czynnością, więc to jest spójne z projektem, ale tu stan i przycisk stoją obok siebie. **Propozycja:** „Wydaj nagrodę” → stan
„✔ Wydane 23:45”; „Zaznacz: zagrane” albo „+ Zagrane”.

### P8 — `GET /p/{code}/bingo` bez ciasteczka tworzy sesję (i kartę) (drobne, bezpieczeństwo)

`BingoView.java:47` — przy trwającej grze `request.getSession()` dla strony **i** dla samego fragmentu (`GuestBingoController`).
Fragment pobiera tylko `guest-bingo.js` ze strony, która sesję już ma. Skrypt bez ciasteczka robi więc wiersz `SPRING_SESSION`
(JDBC, 30 min) przy każdym żądaniu, bez limitu, i kartę (do 300 / 10 min z adresu). Pytanie do gości działa tak samo od V74, więc to
nie jest nowa klasa ryzyka, ale nowy endpoint. **Poprawka:** fragment z `getSession(false)` (bez sesji → pusta karta, jak dziś bez
gry); strona imprezy bez zmian.

### P9 — wiele kart z jednego adresu; `MAX_CARDS` można wyczerpać (drobne, nadużycia)

`tryAcquireBingoCard` liczy z limitem głosów: 300 kart / 10 min na adres i imprezę. W pierwszych 15 min (`LATE_AFTER`) każda nowa
karta liczy od startu. Skrypt, który trzyma ciasteczka, zbiera w tym czasie ~600 kart od startu i prawie na pewno ma pierwszą pełną
kartę. Ręcznie, w kilku kartach incognito, przewaga jest mała. Obejście 15 minut później już nic nie daje: nowa karta liczy od swojego
powstania (M1, M2 zabite). `MAX_CARDS` = 5000 wyczerpie ~17 okien adresu (albo kilka adresów IPv6), a wtedy prawdziwi goście nie
dostają kart. Niższy limit uderzyłby w salę za jednym NAT-em, więc to świadomy kompromis. **Propozycja:** zostawić; dopisać test
`MAX_CARDS` (M12 przeżyła) i zdanie w `05-1k` o tym kompromisie.

### P10 — testy: 7 z 19 mutacji przeżyło (drobne)

Przeżyły: M6 (`ENDS` — 12 h w SQL nieprzetestowane; jest tylko `endOf` w Javie), M8 (15 min kodu na TV), M10 (limit spalany przy
każdym wejściu — test limitu nie ma powracającego gościa), M12 (`MAX_CARDS`), M13 (**`cellsOf` z powtórzeniami** — test „nine
different” losuje za mało kart; pętla po 10 000 tokenów na liście 12 wykonawców by ją zabiła), M15 (`SHOWN_AFTER_END`), M18 (P3).
Zgadywanka jest pokryta dobrze (M3, M4, M14, M19 zabite).

### P11 — licznik listy w `bingo.js` liczy inaczej niż serwer (drobne)

`bingo.js:13–24` porównuje wielkością liter, a `tidyArtists` kluczami kolejki (`LibraryKey`: „The Beatles” = „Beatles”, „feat.”,
„&”). Licznik pokazuje „Wykonawcy: 12”, a serwer odrzuca listę ogólnym „Wpisz co najmniej 12 różnych…”. **Propozycja:** w komunikacie
`invalid` podać, ile serwer uznał („Różnych: 11 — powtórki jak The Beatles / Beatles liczą się raz”).

### P12 — `/pro`: „zwycięzca pokazuje kod z TV” (drobne)

`pro_pl.html` (`data-feature="BINGO"`) — zwycięzca pokazuje kod z telefonu, TV go tylko powtarza. W EN tak samo.

### P13 — przewodnik (drobne)

`guide_pl.html` / `guide.html` `#guidePollsQuiz` i `#guideBingo` — prawdziwe, proste, PL = EN. Brakuje: że karta gościa nie
odświeża się sama (↻), co się dzieje z pełnymi kartami po „Zakończ grę” (P3) i żeby DJ sprawdzał kartę w telefonie (P6). Obrazków
przewodnika nowe gry nie potrzebują (wiersze z przyciskiem, jak sąsiednie).

### P14 — „Nowości”, landing, panel bez Pro (drobne, do decyzji)

`PanelNews` (`NUMBER = 1`) nie zmienione: dwie nowe gry to dobry kandydat na wiadomość nr 2 (karta + e-mail — decyzja właściciela,
`docs/news.md`). Strony `/dj-weselny`, `/kluby`, `/puby` nie wspominają ani zgadywanki, ani bingo, a na weselu to mocny argument.
W panelu bez Pro przycisk „🎱 Bingo muzyczne” znika (`dashboard.html:234`), podczas gdy „Pytanie do gości” pokazuje ofertę — przy
`PLANS_ENFORCE=false` dziś bez znaczenia.

### P15 — drobiazgi kodu (drobne)

- `BingoService.give` (`:249`) przegląda całą pamięć `cards` (do 200 000 wpisów) przy każdym „✔ Wydane”. To akceptowalne, ale wystarczy
  zapamiętać `voter` przy kodzie, albo przyjąć 10-minutowe opóźnienie „Nagroda wydana” na telefonie.
- `BingoView.addForGuest` → `hasCard` i `card` czytają ten sam wiersz dwa razy, gdy nie ma go w pamięci.
- `cards` 200 000 × (klucz + `CardRow`) to kilkadziesiąt MB w najgorszym razie. Warto mieć to na uwadze przy limicie RAM na Railway.

### P16 — decyzje warte drugiej opinii (bez zmian w kodzie)

- **POLLS zamiast osobnego BINGO** — dobra decyzja: to ta sama rola („gry dla gości”), opis uprawnienia zmieniony na „Pytanie do gości
  i bingo muzyczne”.
- **Bez wiersza w ustawieniach, wejście z przycisku przy QR i ze strony pytania** — sensowne. Przycisk przy QR jest widoczny wieczorem,
  a tam DJ tego szuka.
- **Nagroda tylko za pełną kartę, linie jako postęp** — dobra decyzja. „Linie: 1 z 8” jest czytelne.
- **Karta złożona pod pytaniem, nad polem prośby** — dobrze. Złożona to jedna linia („Zaznaczone: 5 z 9 · Linie: 1 z 8”), pole prośby
  zostaje na ekranie przy 390 px. Przy 320 × 640 i obu kartach naraz — patrz szacunek wyżej.
- **Struktura** jak w `PollService` / `WishService` (JdbcTemplate, bez repozytoriów i warstw). `BingoView` i `PollView` są podobne, ale
  nie zdublowane. `guest-bingo.js` to ~50 linii wzorowanych na `guest-poll.js` — osobny plik wymusza CSP, więc to do przyjęcia.
  Komentarze mówią „dlaczego”. Jeden ślad historii: „the analysis of 2026-11-29” w javadocu `songsToFullCard` — do przeniesienia
  przy okazji.
- **Teksty** — escape'y `\uXXXX` w porządku, PL bezosobowo („Pole zaznacza się”, „Zgadło 62% sali”), liczby bez złych form („Karty:
  214”, „Linie: 2 z 8”, „Zwycięzcy (2)”). `ImpersonalPolishTextsTest` zielony. Dokumenty (`05-1j`, `05-1k`, `06-1`, `10-2`, `11-12`,
  indeks) zgodne z kodem poza P4 i P5. CRLF zachowane tam, gdzie było (`05-1k` nowy, w CRLF jak sąsiednie).

## Czy PR-y można zmergować

**Nie przed P1.** Strona DJ-a jest w trakcie gry nieużywalna. P1 to kilka linii CSS i jeden scenariusz. P2–P5 warto zrobić w tej
samej rundzie (P4 to jedna migracja, P2 i P5 to szablon i warunek, P3 to warunek i zdanie w tekście). P6 czeka na decyzję
właściciela. Zgadywanka sama w sobie jest gotowa, ale siedzi w tym samym PR.

## Poprawki (2026-11-29, ta sama sesja, na prośbę właściciela)

Zrobione na gałęzi `claude/nice-pasteur-wdsivb` (gałąź PR-a wciągnięta merge'em, poprawki w osobnym commicie) — do przeniesienia na
`claude/zealous-knuth-onh7p4` albo do zmergowania zamiast niej.

| punkt | co zrobione |
|---|---|
| P1 | Klasy rozdzielone: karta gościa `s2p-bingo-cell-mark` / `s2p-bingo-cell-artist`, lista DJ-a `s2p-bingo-row`, `s2p-bingo-row-name`, `s2p-bingo-mark-btn`; pole karty ma miejsce nad i pod nazwą na ✅. Scenariusze `bingo-marks-in-rows-390` / `-1280` (każdy przycisk w swoim wierszu, żaden na innym, plakietka odkryta) i `guest-bingo-field-name-clear` (bez kreski pod nazwą, tekst poza ✅) — **czerwone na gałęzi PR-a** (13 przycisków poza wierszem, 78 nałożeń; 9 kresek, ✅ na nazwie), zielone po poprawce. Zrzuty `po-bingo-390.png`, `po-bingo-1280.png`, `po-guest-bingo-320-open.png`. |
| P2 | Strona DJ-a pokazuje grę z `BingoService.shownNow` — trwającą albo zakończoną < 15 min: „Gra zakończona o 18:44”, plakietka „zakończona”, zwycięzcy z „Wydaj nagrodę”, bez „✔ Zagrane” i „Zakończ grę”; formularz nowej gry otwarty. „Wcześniejsze gry” z liczbą zwycięzców (`winCounts`, jedno zapytanie `GROUP BY`). Zrzut `po-bingo-ended-390.png`. |
| P3 | Karta pełna w chwili końca wygrywa jeszcze przez `SHOWN_AFTER_END` (`card`: `shownNow(game)`); zagrania zakończonej gry liczone do jej końca, a pamięć zagrań czyszczona przy „Zakończ grę” i przy końcu przez nową grę (`forgetPlays`). Teksty: potwierdzenie końca, komunikat, pomoc gościa („Karta nie odświeża się sama — po piosence stuknij „↻ Sprawdź kartę””). Test `aCardFullAtTheEnd_stillWins_aQuarterOfAnHour_butNoSongAfterTheEndCounts`. |
| P4 | V89 `idx_song_requests_party_played (party_code, played_at) WHERE played_at IS NOT NULL`; `10-2-migrations.md`, `05-1k`. |
| P5 | Zakończona zgadywanka bez „Zadaj ponownie”; `POST /dj/polls/{id}/ask` starej strony odmawia (`quiz_ended`, „użyj „Popraw jako nowe””). Test `anEndedGuessingGame_isNotAskedAgain`. |
| P6 | Bez zmiany TV (decyzja właściciela); DJ dostaje pod zwycięzcami „Przed wydaniem spójrz na telefon gościa: kod i dziewięć ✅ na karcie”, gość „pokaż kartę”, przewodnik to samo. |
| P7 | Przycisk „Wydaj nagrodę” (aria z kodem), stan „✔ wydane 23:45”. „✔ Zagrane” zostaje (jak „Zagrane” w kolejce). |
| P8 | `GET /p/{code}/bingo` bez ciasteczka: ani sesji, ani karty (`BingoView.addForGuest(…, false)`); strona imprezy bez zmian. Test `theCardAlone_withoutTheCookie_makesNeitherASessionNorACard`. |
| P9 | Bez zmiany limitu (kompromis z NAT-em sali, opisany w `05-1k`); test `MAX_CARDS`. |
| P10 | Testy na przeżyte mutacje: `ENDS` w SQL i 15 min pokazywania (`aGameRunningTwelveHours_…`), 15 min kodu na TV, limit adresu powracającego gościa (`aGuestWithACard_spendsNoneOfTheAddressesLimit`), `MAX_CARDS`, `cellsOf` na 12 000 kartach listy 12 wykonawców (bez powtórzeń, równy rozkład). |
| P11 | Odrzucona lista mówi, ilu różnych wykonawców policzył serwer („Różnych wykonawców: 11 — … Powtórki (np. „The Beatles” i „Beatles”) liczą się raz”; `BingoService.distinctArtists`). |
| P12 | `/pro` PL / EN: kod na telefonie, TV woła zwycięzcę. |
| P13 | Przewodnik PL / EN: „Wydaj nagrodę” po spojrzeniu na kartę, ↻, kwadrans po końcu. |
| P14 | Bez zmian — „Nowości” (e-mail do organizatorów) i strony `/dj-weselny`, `/kluby`, `/puby` to decyzja właściciela. |
| P15 | `hasCard` odkłada przeczytany wiersz do pamięci (drugie czytanie znika); `give` bez zmian. Historia z javadocu `songsToFullCard` usunięta. |

**Sprawdzenia po poprawkach:** `check.py all` — unit 1653/1653, it 273/273, browser 516/517 (czerwony tylko znany
`kiosk-full-fits-820x1180`); `audit -t polls,bingo,guest,tv,summary,dashboard` — 71 stron × 3 szerokości, bez przewijania i błędów,
te same 4 małe cele co na `main`. Mutacje, które przeżyły (M6, M8, M10, M12, M13, M15, M18 jako powrót do „tylko póki trwa”), oraz
nowe na poprawki — M20 (fragment robi sesję), M21 (zakończona zgadywanka zadana ponownie), M22 (strona DJ-a bez gry zakończonej przed
chwilą), M23 (pamięć zagrań nie czyszczona przy „Zakończ grę”; zabita dopiero dodatkowym testem) — **wszystkie zabite**.
