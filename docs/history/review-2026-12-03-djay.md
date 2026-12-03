# Przegląd 2026-12-03 — „Zagrane samo” czyta djay Pro (`claude/inspiring-volta-fqi4um`)

Zakres: `git diff origin/main...origin/claude/inspiring-volta-fqi4um` (21 plików, +897 / −52; gałąź zawiera cały `main` = `eb42d6f3`).
Bez PR-a. Numery linii — z tej gałęzi. **Wszystko poprawione na słowo właściciela** (sekcja „Poprawione” na końcu).

Sprawdzone też na **kopii** prawdziwej bazy djay (13 wpisów historii z 2026-12-03, djay Pro 6.0, Windows 11), na danych celowo
uszkodzonych i w logach produkcji z próby o 17:54.

## Wynik w skrócie

Podstawa jest dobra. Dekoder odczytał wszystkie 13 prawdziwych wpisów; 300 000 losowo uszkodzonych lub uciętych kopii wpisu nie
wyrzuciło ani jednego wyjątku poza `entry()`. Do serwera idzie tylko wykonawca, tytuł, czas i nazwa programu. Nowych endpointów nie ma.

**Przed wydaniem do poprawy były dwie rzeczy:** ten sam utwór potrafi policzyć się dwa razy (B1), a nieznany format djay wygląda w oknie
jak poprawne działanie (B2). Do tego przewodnik cytuje stary napis z okna programu (P1) i kilka tekstów (P2–P5).

Testy: unit **1705 / 0**; `deck-agent` **96 / 0** (2 pominięte); `audit` `/pro` i `/guide` (PL, EN, także `/pro` w wersji Free):
**6 stron × 3 szerokości**, bez przewijania w bok, błędów i małych celów; zrzut `/pro` po polsku na 320 px obejrzany.
**`/privacy` nie jest w audycie** (testy nie renderują jej do `browser-harness`) — tam zmieniło się jedno słowo w akapicie.

## Błędy

**B1 (średnia) — ten sam utwór liczy się drugi raz.** `DjayLibrary.java:187-201`. W prawdziwej bazie deck 2 ma dwa kolejne wpisy tego
samego utworu: 17:21:17 i 17:23:27, bez innej piosenki pomiędzy. `played()` odrzuca wpis tylko wtedy, gdy następny na decku zaczął się w
ciągu 30 s, więc oba wychodzą jako zagrane. Skutki:
- prośba o tę piosenkę wysłana, *gdy ona leci*, oznaczy się jako zagrana, choć nie poleciała od nowa;
- „Cały set” i „Co to było?” mają ją dwa razy (serwer skleja tylko do 2 minut, `DeckSetService.SAME_PLAY`; tu było 2 min 10 s).

Nie wiadomo, czy djay dopisuje wpis przy ponownym puszczeniu, czy już przy zamknięciu i otwarciu crossfadera. W drugim przypadku
zdarzałoby się to na każdej imprezie.
*Poprawka:* zasada, którą ma już `NowPlaying` (`:149`, `lastPlayed`): ten sam utwór bez innego policzonego pomiędzy to jedno zagranie.
Test: dwa wpisy co 130 s → jeden `Played`. *Próba:* puścić piosenkę, po minucie zamknąć i otworzyć crossfader.

**B2 (średnia) — nieznany format wygląda jak działanie.** `DjayLibrary.java:134-137`, `:149-153`. Wpis, którego dekoder nie zna, jest pomijany
po cichu. Sprawdzone: baza z 5 nieczytelnymi wpisami daje pustą listę bez błędu, a okno pokazuje zielone „✓ djay (MediaLibrary.db)”.
`Serato4Database` w takim razie rzuca błąd i okno mówi „nie da się odczytać”. To realne: w innych obiektach djay są znaczniki, których
dekoder nie zna (`0x0b`, `0x0c`, `0x1a`, `0x1b`, `0x2e`), a TIDAL, pliki lokalne i Mac nie były próbowane.
*Poprawka:* gdy trzy najnowsze wpisy (albo wszystkie, gdy jest ich mniej) są nieczytelne — `IOException`. Jeden dziwny wpis nadal tylko pomijany.

## Poprawki (teksty i zachowanie)

**P1 — przewodnik został w połowie przy starym tekście.** Cytuje przycisk, którego w oknie już nie ma, i nie mówi, jaki folder wskazać dla
djay: `guide_pl.html:264`, `:323-326`, `:344`; `guide.html:254`, `:315-318`, `:337`. Gotowe brzmienie:
- wstęp: „…czyta w tle historię VirtualDJ, Serato albo djay (albo to, co grają Spotify i Tidal)…”;
- okno: „Nie widzi historii, bo VirtualDJ, Serato albo djay trzyma ją w nietypowym miejscu (np. na dysku zewnętrznym)? „Wskaż folder
  historii…” (gdy coś już czyta: „VirtualDJ, Serato albo djay nie na liście? Wskaż ich folder…”) i wybierz folder tego programu: „VirtualDJ”,
  „_Serato_” (Serato 4/5: „Serato\Library”, na Macu „Serato/Library”) albo „djay Media Library”.”;
- prywatność: „niczego w VirtualDJ, Serato, djay, Spotify ani Tidalu nie zmienia”;
- po angielsku to samo: “VirtualDJ’s, Serato’s or djay’s history”, “…or “djay Media Library””, “changes nothing in VirtualDJ, Serato, djay, Spotify or TIDAL”.

**P2 — nie widać, że djay liczy dopiero to, co słychać.** `guide_pl.html:285`, `guide.html:275`. DJ, który testuje program w słuchawkach
przy zamkniętym crossfaderze, uzna go za zepsuty. Dopisać po „…po 30 sekundach grania.”: „W djay liczy się dopiero piosenka, którą słychać na
sali — nie odsłuch przy zamkniętym crossfaderze.” / “In djay a song counts only once the room hears it — not while the crossfader keeps its deck
closed.” Karta w panelu jest już długa: bez zmian.

**P3 — okno programu: za szeroka linia i dwuznaczny przecinek.** `Window.java:128-129`: druga linia „Jeszcze nic…” urosła z 420 do 496 px i
poszerza całe okno, które potem się nie zwęża. `Window.java:76` czyta się: „djay, Spotify i Tidal zamknięte”. Gotowe brzmienie:
- „Jeszcze nic. Piosenka z kolejki oznaczy się sama po puszczeniu:<br>z Serato po kilku sekundach, z VirtualDJ po około 45 s,<br>z djay, Spotify
  i Tidala po 30 s.” (na Macu bez Tidala; `WindowTest` szuka „ze Spotify…”);
- „Brak historii VirtualDJ, Serato i djay; Spotify i Tidal zamknięte.”

**P4 — kto ma już program, nie zobaczy djay.** Program sam się nie aktualizuje i nie mówi o nowej wersji, a panel od wdrożenia napisze, że
czyta djay. Dopisać do „Czyta VirtualDJ, Serato DJ…” (`guide_pl.html:305`, `guide.html:296`): „Program pobrany przed grudniem 2026 nie czyta djay — pobierz
go jeszcze raz.” / “A program downloaded before December 2026 does not read djay — download it again.” Kolejność wydania: najpierw „Run workflow”
z `main`, zaraz potem wdrożenie strony.

**P5 (do decyzji) — obietnica djay na Macu i na iPadzie.** Teksty mówią „program na Windows albo Mac czyta… djay”, a Mac nie był próbowany.
Wielu DJ-ów gra w djay na iPadzie, którego program nie przeczyta. Propozycja w tych samych liniach przewodnika: „djay Pro (na komputerze, nie na
iPadzie; na Macu jeszcze niesprawdzone)”. Na `/pro` bez zmian. TIDAL w djay nie jest nigdzie obiecany — dobrze.

## Drobne

- **D1 — jeden zepsuty wpis może zatrzymać program.** `DjayLibrary.java:149-153`, `:277-289`. Głęboko zagnieżdżone dane (dziesiątki tysięcy bajtów `0x2b`)
  dają `StackOverflowError`, którego `catch (RuntimeException)` ani `Agent.tick` nie łapie, a wtedy planista nie robi już żadnego
  odczytu (sprawdzone). Bardzo mało prawdopodobne; poprawka to limit zagnieżdżenia (np. 16) w `object()`.
- **D2 — wpis z datą z przyszłości** (zegar laptopa kiedyś źle ustawiony) na zawsze wygrywa w `newestSession` (`:173-181`) i dzisiejszy set nie jest
  czytany. Poprawka: pominąć wpisy późniejsze niż „teraz” + 1 min.
- **D3 — 30 s liczy się od startu, nie z grania** (djay nie zapisuje końca). Piosenka zatrzymana po 5 s albo zamieniona na *innym* decku oznaczy
  prośbę. Bez zmiany w kodzie; dopisać jako znane ograniczenie w `05-1d-panel-heading-queue.md:216-218`.
- **D4 — „44 s” to nie jest czas oznaczenia.** Wpis 17:54:58,9; aplikacja oznaczyła prośbę o 17:55:31,7, czyli po **33 s** (44 s daje czas przyjęcia
  linii przez logi Railway). Poprawić `05-1d-panel-heading-queue.md:222` i `SESSION_HANDOFF.md:53`. Opis prób z datami (`05-1d…:220-223`)
  należy do `docs/history/`, nie do `docs/context/`.
- **D5 — sprzeczności w `docs/ideas.md`:** `:318` „Not to promise: … djay”, `:356` djay jako przyszły etap.
- **D6 — komentarze bez djay:** `DeviceApiController.java:30`, `DeckHistoryService.java:20`, `PlanFeature.java:47`, `Platform.java:128-133` (opis `look`).
- **D7 — martwy kod i powtórzenie:** pole `Entry.id` nie jest używane (`DjayLibrary.java:119`, `:160`); `writtenAt` (`:87-99`) to kopia metody z
  `Serato4Database` — do `NewestFile`.
- **D8 — testy:** `WindowTest.theTexts_areImpersonal` nie sprawdza `NOTHING_MARKED`, a `nothingMarkedYet_speaksOfBothPrograms` nie zna djay; znacznik `0x2d`
  (deck 1) nie ma testu (na prawdziwej bazie działa).

## Sprawdzone, bez uwag

- **Dekoder:** granice bufora (wyjątek pomija wpis), wyrównanie do 8 B, odwołania `0x05`, decki 1 i 2. Znak spoza ASCII w bazie djay jest w UTF-8 pod
  `0x08`, jak zakłada dekoder; wpisu z polskimi literami w historii jeszcze nie było — warto puścić jeden taki utwór.
- **`nextDue` / `version()`:** wpis wychodzi, gdy djay nic już nie zapisze. Po nim jest jeden zbędny odczyt; drugi raz nic się nie wysyła (`Agent.seen`).
- **WAL:** zapis zmienia czas pliku `-wal` od razu, także gdy jego rozmiar stoi (próba na SQLite w Windows). Zablokowana baza = „nie da się odczytać” i
  ponowny odczyt za 3 s, jak w Serato.
- **Tylko odczyt:** plik bazy się nie zmienia. Gdy djay jest zamknięty, SQLite tworzy obok puste `-wal` i `-shm`; nie wywołuje to ponownych odczytów.
- **Pierwsze uruchomienie:** set starszy niż 10 minut przed startem programu nie idzie. Przepisanie bazy (nowe `rowid`) nic nie dubluje:
  tożsamość piosenki to czas, wykonawca i tytuł.
- **Wydajność:** odczyt 2000 z 20 000 wpisów w bazie 165 MB: ok. 80 ms; pętla O(n²) dla 2000 wpisów: ok. 14 ms (a liczy się tylko jedna sesja).
  Przy odczycie najwyżej co 3 s wystarczy. Zapytanie ma `LIMIT` i idzie po indeksie djay.
- **Prywatność:** polityka PL i EN mówi prawdę (wykonawca, tytuł, czas, nazwa programu).
- **Forma:** `docs/context` w CRLF, `messages*.properties` bez znaków spoza ASCII, teksty bezosobowe.

Nadal niesprawdzone: TIDAL i pliki lokalne w djay, decki 3/4, Automix, macOS.

## Poprawione (2026-12-03, „zrób wszystkie”)

- **B1:** wpis utworu, który jeszcze trwa (długość z `titleID.duration`, bez niej 5 min), to to samo zagranie — także gdy pomiędzy wszedł inny
  utwór. Na kopii prawdziwej bazy trzy wpisy utworu o długości 221 s dają jedno zagranie. Puszczony ponownie *po* końcu liczy się osobno.
  Uwaga przy próbach: ta sama piosenka puszczona od nowa przed upływem swojej długości nie oznaczy drugiej prośby.
- **B2:** trzy najnowsze wpisy nieczytelne (albo wszystkie) to błąd, który okno mówi.
- **D2, D7:** zamiast najnowszej sesji czytane są ostatnie 24 godziny — wpis z przyszłości niczego nie zasłania, a pola `id` i `session` odpadły.
  Pętla nie jest już O(n²).
- **P1–P5, D1, D3–D6, D8:** jak w propozycjach. P3: linia okna ma teraz 328 px (było 496). P4 bez daty: „Masz już program, a nie czyta djay?
  Pobierz go jeszcze raz.”
