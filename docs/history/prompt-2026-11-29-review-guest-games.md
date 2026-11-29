Przeczytaj CLAUDE.md (z AGENTS.md) i „Start here” w SESSION_HANDOFF.md. Resztę dokumentów czytaj tylko w potrzebnych kawałkach
(agent context-finder); testy przez agenta test-runner albo `python tools/check.py`.

ZADANIE: niezależny przegląd gałęzi `claude/zealous-knuth-onh7p4` — PR-y #323 (do `main`) i #324 (do `dev`), jeszcze
niezmergowane. Zakres: `git diff origin/main...origin/claude/zealous-knuth-onh7p4` (merge `main` do gałęzi nie jest częścią tej pracy).
Dwie gry dla gości (`docs/ideas.md` punkt 22):
- „Zgadnij piosenkę” (V87, `party_poll.correct`): pytanie do gości z jedną poprawną odpowiedzią — ukrytą przed gośćmi i TV razem z
  wynikami, dopóki pytanie trwa; po zakończeniu ✅, „Trafione!” / „Nie tym razem”, „Zgadło 62% sali” (`PollService`, `PollView`,
  `DjPollsController`, `fragments/poll-form.html`, `polls.html`, `fragments/guest-poll.html`, `tv.html`, `polls.js`).
- „Bingo muzyczne” (V88, Pro, `PlanFeature.BINGO`, uprawnienie POLLS): DJ podaje 12–60 wykonawców, gość dostaje kartę 3×3, pola
  zaznacza set z programu DJ-a (`deck_play`), prośba oznaczona „Zagrane” albo „✔ Zagrane” DJ-a; pełna karta = kod z 3 znaków na
  telefonie i TV do „✔ Wydane” (`BingoService`, `BingoView`, `GuestBingoController`, `DjBingoController`, `bingo.html`,
  `fragments/bingo-live.html`, `fragments/guest-bingo.html`, `bingo.js`, `guest-bingo.js`, `tv.html`, `summary.html`, polityka
  prywatności, `/pro`, przewodnik).
Decyzje właściciela: dokument analizy https://claude.ai/artifact/PzPHeW2asRMd5shLEgDo3w (sekcja „Do decyzji” i „Decyzje”) i
`docs/ideas.md` punkt 22. Opis działania: `docs/context/05-1j-polls.md` (koniec) i `docs/context/05-1k-bingo.md`. Oceniaj sam —
dokumenty mogą się mylić co do kodu.

Pracujesz tylko na odczyt kodu i w kopiach (`tools/check.py`). NIE poprawiaj niczego w tej sesji, chyba że o to poproszę po
przeczytaniu wyników.

SPRAWDŹ I ODPOWIEDZ NA CZTERY PYTANIA:

1. Czy kod jest dobrze zrobiony i bezpieczny?
   - Zgadywanka: czy poprawna odpowiedź (albo wyniki, które ją zdradzają) nie wycieka gościom ani TV, póki pytanie trwa — w HTML,
     we fragmentach `GET /p/{code}/poll`, `/p/{code}/tv/list`, w `POST` głosu, w danych dla JS; „Zadaj ponownie” zakończonej
     zgadywanki; „Edytuj” (`PollService.correctOf` — mapowanie zaznaczonego pola po usunięciu pustych i powtórzeń); `results_hidden`
     przy zgadywance.
   - Bingo — poprawność: losowanie karty (`cellsOf`: deterministyczne, 9 różnych, rozkład), dopasowanie wykonawców (`LibraryKey`,
     „feat.”, „&”, „The”), granice czasu (start, koniec, 12 h `RUNS_FOR`, 15 min `LATE_AFTER` i `SHOWN_AFTER_END`, `WIN_ON_TV`),
     strefa czasowa, zmiana kodu imprezy (FK ON UPDATE CASCADE), usunięcie konta, impreza bez Pro, demo, kiosk (bez karty).
   - Bingo — oszustwa i nadużycia: nowe ciasteczko = nowa karta (późna karta liczy od powstania — czy da się to obejść w pierwszych
     15 minutach?), limit kart na adres (`tryAcquireBingoCard`), `MAX_CARDS`, kod jednorazowy i unikalny w grze, zrzut cudzego kodu,
     „✔ Wydane” cudzego kodu / innej imprezy (IDOR), zgadywanie kodów.
   - Współbieżność: start pod blokadą wiersza imprezy, karta pod blokadą wiersza gry (`TransactionTemplate`), wygrana
     `WHERE code IS NULL` + unikalny indeks i ponowne losowanie; pamięci Caffeine (`playsByGame` 10 s, `shownByParty`, `cards` 10 min,
     `libraryArtists`) — rozmiary, unieważnianie (np. czy `give` czyści właściwe wpisy, czy karta z pamięci nie pokazuje starego kodu).
   - Bezpieczeństwo: publiczne `GET /p/{code}/bingo` (kiedy tworzy sesję, czy nie da się nim zalać bazy), `POST /dj/bingo/*` (CSRF,
     POLLS, Pro tylko na start, tylko własna impreza), XSS (nazwy wykonawców od DJ-a na telefonach gości i TV, `data-bingo-use`),
     CSP (nic inline), wstrzykiwanie SQL.
   - Prywatność: polityka PL / EN zgodna z tym, co kod zapisuje (token, `seen_at`, kod, 90 dni); nic o gościu poza tym.
   - Baza i wydajność przy 1000 imprez naraz: V87 i V88 tylko dodają; indeksy pasują do zapytań — sprawdź `EXPLAIN (ANALYZE)` na
     throw-away bazie `s2p_*` z dużą liczbą wierszy: `plays` (`deck_play`, `song_requests` po `played_at` — czy jest indeks?),
     `libraryArtists` (GROUP BY po bibliotece 20–50 tys. utworów), `wins`, nocne sprzątanie. Strona gościa: ile zapytań na wejście
     przy trwającej grze (`hasCard`, `card`, `plays`), TV co 10 s (`codesOnTv`), strona DJ-a co 4 s.
   - Testy: czy naprawdę sprawdzają zachowanie? Zrób kilka własnych mutacji (np. `LATE_AFTER`, warunek `answerShown`,
     `WHERE code IS NULL`, `ENDS`, filtr w `codesOnTv`, limit adresu) i podaj, które przeżyły.

2. Czy zmiany są profesjonalne i spójne z projektem?
   - Struktura jak w sąsiednich klasach (`PollService` / `WishService`: JdbcTemplate, małe serwisy, bez zbędnych warstw), nazwy,
     komentarze mówiące „dlaczego” (AGENTS.md: bez historii w kodzie), ograniczone zapytania, brak zdublowanej logiki
     (`BingoView` vs `PollView`, `bingo.js` vs `polls.js`, `guest-bingo.js` vs `guest-poll.js`), szablony jak `polls.html`.
   - Decyzje warte drugiej opinii: uprawnienie POLLS zamiast osobnego BINGO; brak wiersza bingo w ustawieniach (strona złożona musi
     mieścić się na jednym ekranie telefonu) — wejście z panelu (przycisk przy kodzie QR) i ze strony „Pytanie do gości”; nagroda tylko
     za pełną kartę; karta złożona pod pytaniem do gości.
   - Teksty `messages*.properties`: escape'y `\uXXXX`, cudzysłowy jak w reszcie, PL bezosobowo i w tonie panelu, EN naturalny,
     liczby bez złych form („Karty: 214”, „Linie: 2 z 8”), `ImpersonalPolishTextsTest`.
   - Dokumenty: `docs/context` (05-1j, 05-1k, 06-1, 10-2, 11-12, indeks w `PROJECT_CONTEXT.md`) zgodne z kodem, końce linii (CRLF tam,
     gdzie były).

3. Czy wygląda profesjonalnie i czy jest czytelne i łatwe dla DJ-a i gości?
   - Obejrzyj na zrzutach (Playwright, `deviceScaleFactor: 2` dla zrzutów dla ludzi; strony z `target/browser-harness/` po `check.py
     unit` albo prawdziwa aplikacja na throw-away bazie):
     - DJ: formularz pytania z „Poprawna odpowiedź (zgadywanka)” (390 i 1280 px) — czy DJ zrozumie, co to robi i czym różni się od
       „Wyniki dla gości”; karta zadanej zgadywanki i zakończonej; strona `/dj/bingo` bez gry, z trwającą grą (długa lista 40
       wykonawców, kilku zwycięzców), na telefonie w budce i na laptopie — czy „✔ Zagrane”, „✔ Wydane”, „Zakończ grę”, „Zacznij nową
       grę” są jasne i nie do pomylenia; szacunek długości gry; podpowiedzi z biblioteki; wcześniejsze listy.
     - Gość: karta pytania-zgadywanki przed odpowiedzią, po odpowiedzi, po zakończeniu (trafił / nie trafił / nie odpowiadał); karta
       bingo złożona i rozwinięta (320 i 390 px, najdłuższe nazwy wykonawców), wygrana z kodem; czy obie karty naraz (pytanie +
       bingo) nie spychają pola prośby za ekran; „↻ Sprawdź kartę” — czy gość rozumie, że karta nie odświeża się sama.
     - TV 1280×720 i 1920×1080: zgadywanka w trakcie i po końcu, linia bingo z kodami (6 kodów), razem z pytaniem albo listą.
     - Podsumowanie wieczoru z linią bingo.
   - Porównaj z sąsiednimi kartami i stronami: tokeny `app.css`, klasy, odstępy, kolory (zielony poprawnej odpowiedzi i zaznaczonych
     pól), przyciski 44 px na telefonie, motywy gości (`guest-themes.css`).
   - `python tools/check.py audit -t polls,bingo,guest,tv,summary,dashboard` (320 / 390 / 1280 px).
   - Oceń oczami DJ-a na weselu i gościa z telefonem po dwóch drinkach: czy wiedzą, co zrobić, i nic ich nie myli.

4. Czy przewodnik i inne miejsca są aktualne?
   - „Jak działa Scan2Play” (`guide_pl.html` / `guide.html`: `#guidePollsQuiz`, `#guideBingo`) — prawdziwie, prostym językiem, PL i
     EN tak samo; obrazki przewodnika. `/pro` (`data-feature="BINGO"`), polityka prywatności PL / EN, „Nowości” (`PanelNews`), strona
     główna / landing — czy nowe gry powinny tam być, a nie są.

URUCHOM: `python tools/check.py all` (w chmurze: `TMPDIR=/tmp/s2p`, `S2P_CHROME=/opt/pw-browsers/chromium-*/chrome-linux64/chrome`,
`pg_ctlcluster 16 main start` — PostgreSQL kontenera potrafi się zatrzymać między uruchomieniami; gdy *IT nie mogą się zalogować:
`ALTER USER postgres PASSWORD '1111'`). `kiosk-full-fits-820x1180` był czerwony już na czystym `main` — sprawdź, czy nadal tylko on.

WYNIK: zapisz przegląd w `docs/history/review-2026-11-29-guest-games.md`, w stylu poprzednich `docs/history/review-*.md` (po polsku:
„Wynik w skrócie”, „Testy i sprawdzenia”, punkty P1… z plikiem:linią, wagą — błąd / ważne / drobne — dlaczego i proponowaną
poprawką; tabela mutacji; zrzuty w `docs/history/review-2026-11-29-shots-guest-games/`). Zacommituj i wypchnij na gałąź tej sesji
(nie na `claude/zealous-knuth-onh7p4`, nie do `main`), bez PR-a. Na końcu napisz mi po polsku krótko: odpowiedź na każde z czterech
pytań (tak / nie / częściowo i dlaczego), najważniejsze punkty do poprawy w kolejności i czy PR-y #323 / #324 można zmergować przed
poprawkami.
