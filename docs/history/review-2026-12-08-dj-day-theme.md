# Przegląd 2026-12-08 — motyw dzienny panelu DJ-a „☀️ / 🌙” (`claude/happy-cray-lt1m3l`)

Zakres: `git diff origin/main...origin/claude/happy-cray-lt1m3l`. Gałąź ma dwa commity, `5ccd9b6` i `10bb8a6`, na `main` = `c23383d`.
Zmienionych jest 22 pliki, +547 / −40. PR-a jeszcze nie ma. Numery linii pochodzą z tej gałęzi. **Kod nie był poprawiany.** Punkty
wybiera właściciel. Zrzuty są w `review-2026-12-08-shots-dj-day-theme/`: noc po lewej, dzień po prawej, chyba że podpis mówi inaczej.

Tego samego dnia właściciel zdecydował: „popraw wszystko”. Poprawki są na `claude/compassionate-albattani-o9j60k` (z wmergowanym
`claude/happy-cray-lt1m3l`). Opisuje je sekcja „Poprawki” na końcu, a zrzuty „po” mają przedrostek `po-`.

## Wynik w skrócie

Pomysł jest dobrze pomyślany. Kolory to tokeny, szablony się nie zmieniają, a noc zostaje nietknięta. Sprawdziłem to mechanicznie:
23 zmienione linie `app.css` różnią się od `main` tylko zapisem `var(--s2p-action-text, var(--s2p-action))` i jednym komentarzem, a
`--s2p-action-text` ustawia wyłącznie `dj-day.css:42`. Nocą i na stronach gości wartość jest więc ta sama co dotąd. Na żadną stronę gościa,
TV ani kiosku nic nie trafia, bo `dj-head` ładuje tylko osiem stron z `dj-nav`. CSP jest zachowane. Tekst w dzień czyta się dobrze: we
wszystkich 18 stronach × 3 szerokościach nie ma żadnego tekstu w motywie dziennym poniżej AA. Wyjątkiem są fałszywe alarmy, czyli tekst
zastępczy wewnątrz `<progress>`, którego przeglądarka nie rysuje.

**Do poprawy przed PR-em są cztery błędy.** Pierwsze trzy to:

- Przycisk ☀️/🌙 ma na komputerze 24 px wysokości obok 31 px „Konto” na sześciu z ośmiu stron, bo `dj-day.css` stoi w różnych miejscach
  `<head>` (B1).
- Toast „Pomoc i kontakt” ma w dzień ciemny tekst na zielonym tle Bootstrapa, 3,31 : 1 (B2).
- Wciśnięty „✓” planu wieczoru ma kremowy znak na cyjanie, 2,14 : 1 (B3).

Czwarty błąd (B4): wybrany przycisk `btn-light` („Na TV: Pytanie”, przełącznik paneli) jest w dzień jaśniejszy od karty (1,01 : 1), więc
wygląda na mniej wybrany niż niewybrany. Do tego dochodzą ramki pól: w dzień 1,36 : 1 wobec 3,3–3,9 : 1 nocą, a WCAG 1.4.11 wymaga
3 : 1 (P1). Są też pierścienie skupienia w `--s2p-action`, w dzień 2,35 : 1 (P2), oraz testy, które żadnej z tych rzeczy nie łapią (P3).
Bezpieczeństwo jest w porządku: problemów nie znalazłem.

Testy na tej gałęzi (kopia repo, `TMPDIR=/tmp/s2p`):

- unit: **1736 / 0** (`python tools/check.py unit`);
- przeglądarka: **562 scenariusze, 561 zielonych**. Czerwony jest tylko `kiosk-full-fits-820x1180`, czerwony także na `main` (sprawdzone
  2026-12-08), więc nie należy do tej zmiany. Nowe `day-theme`, `day-theme-phone` i zmieniony `phone-width-360` są zielone;
- audyt `check.py audit`: **175 stron × 3 szerokości, 0 z przewijaniem w bok lub błędem konsoli**, 5 małych celów. Żaden z nich nie
  należy do tej zmiany: „Szczegóły” / „Details” 36 px, dwa linki „Otworzy się / Zamknie się …” 22 px, pole `#newsChecked` 24 px.
  Przycisk ☀️/🌙 nie jest na liście.

Audyt `page_audit.py` sprawdza tylko noc. Motyw dzienny sprawdziłem własnym skryptem Playwright na tych samych stronach i pod tą samą CSP
(`src/test/browser/server.py`). Skrypt ustawiał `localStorage['s2p-dj-theme']='day'` przez `addInitScript` i działał na 18 stronach:
`dashboard`, `-plan`, `-cards`, `-welcome`, `-library`, `-schedule`, `-free`, `settings`, `-guest-theme`, `-kiosk`, `-account`,
`history-page`, `staff`, `bingo`, `polls`, `polls-results`, `wishes` i `event-plan`. Każdą stronę sprawdził przy 320, 390 i 1280 px, w dzień
i w nocy: 108 przebiegów, 0 błędów konsoli, 0 przewijania w bok. Dla każdego widocznego tekstu liczył kontrast z rzeczywistym tłem, czyli
tłami przodków złożonymi z przezroczystością. Dla każdego pola liczył kontrast ramki z tłem wokół. Do tego doszły stany: otwarte menu
„Konto”, okno „Pomoc i kontakt”, „+ Dodaj piosenkę”, czytnik „Z programu DJ-a”, pasek „Cofnij” po „▶ Zagrane”, zamknięta impreza (baner),
skupienie z klawiatury, toast opinii, wciśnięty „✓” planu, „Na TV” w ankiecie i miniatury motywów gości.

## Pytanie 1 — czy kod jest dobrze zrobiony?

**W większości tak.** Podział `dj-day.css` na „1. tokeny” i „2. ciemne klasy Bootstrapa na tokenach” jest czytelny. Komentarze mówią,
dlaczego jest tak, a nie inaczej: dlaczego krem, a nie biel, dlaczego teal jako tekst, dlaczego nie `prefers-color-scheme`. `dj-theme.js`
ma 53 linie, nie ma zależności, a `try/catch` otacza każde użycie storage. `DjDayThemeCssTest` pilnuje, żeby kolory były tylko w bloku
tokenów i żeby każdy token istniał w `app.css`, bo literówka zostawiłaby nocną wartość. Pilnuje też AA tekstów na kremie. Miniatura
„Klasyczny” w „Motywie dla gości” zostaje ciemna, a test trzyma jej wartości równe nocnym (`guest-themes-night-day-390.png`).

**Kolejność ładowania CSS nie jest jednolita** i właśnie z niej bierze się B1. Na `dashboard.html:17` i `history.html:14` fragment `dj-head`
stoi *przed* `bootstrap.min.css` i `app.css`. Na sześciu pozostałych stronach (`settings.html:28`, `staff.html:16`, `bingo.html:12`,
`polls.html:14`, `wishes.html:16`, `event-plan.html:16`) stoi *po* nich. Komentarz na `dj-day.css:4` mówi „after app.css”. Reguły motywu
mają specyficzność co najmniej (0,1,1), a `:root` z `app.css` ma (0,1,0), więc tokeny i nadpisania klas wygrywają bez względu na kolejność.
Jedyna reguła o specyficzności równej regule Bootstrapa to `.s2p-theme-toggle { line-height: 1 }` (`dj-day.css:217`, (0,1,0) wobec
`.btn`). Wygrywa tylko tam, gdzie `dj-day.css` jest później. Pomiar przy 1280 px: na `dashboard` i `history-page` przycisk ma 31 px
(line-height 21 px), na pozostałych sześciu stronach 24 px (line-height 14 px) obok 31 px „Konto”. Przycisk zmienia więc wysokość przy
przejściu między zakładkami, także nocą (`switch-height-dashboard-vs-settings-day-1280.png`). Na telefonie `min-height: 44px` z `app.css`
wyrównuje wszystko do 44 px.

**Czego nadpisanie nie obejmuje.** Przeszukałem klasy w ośmiu szablonach i w `fragments/`:

| klasa / miejsce | ile | dzień | wynik |
|---|---|---|---|
| `text-light` / `text-white` | 113 / 24 | `--s2p-text` | dobrze; wyjątek toast `dj-nav.js:123` (B2) |
| `bg-dark` / `bg-black` | 44 / 46 | karta / pole | dobrze, ale pole ma ten sam kolor co karta (P1) |
| `border-secondary` | 109 | `--s2p-border` #e2d8c6 | na polach 1,36 : 1 (P1); na kartach to zamierzone |
| `dropdown-menu-dark`, `table-dark` | 2 / 2 | tokeny | dobrze (`account-menu-night-day-390.png`) |
| `btn-close-white` | 9 | `filter: none` | dobrze: ciemny krzyżyk (`help-modal-night-day-390.png`) |
| `text-bg-dark` | 10 | jasny beż | dobrze |
| `text-bg-secondary` / `-warning` / `-danger` | 15 / 9 / 4 | Bootstrap bez zmian | dobrze (biel na #6c757d 4,69; czarny na żółtym 12,9) |
| `text-bg-info` | 4 | Bootstrap #0dcaf0 | neon na kremie, sprzeczny z 6.7 (D3) |
| `btn-light` | 4 | Bootstrap #f8f9fa | wybrany = niewidoczny (B4) |
| `btn-dark` | 1 | Bootstrap | czytelny |
| `link-info` | 2 | teal | dobrze |
| `::before` / `::after` | — | tokeny | dobrze; `.s2p-plan li::before`, `.s2p-guide-steps a::before` używają już `--s2p-action-text` |
| inline SVG | 0 na stronach DJ-a | — | — |
| `color-scheme` | — | `light` na `html` | natywne pola daty i czasu, `select`, pasek przewijania są jasne (`event-plan-fields-night-day-390.png`); `<meta name="color-scheme" content="dark">` przegrywa z właściwością CSS, jak należy |
| pola wyboru | 5 | `:not(:checked)` krem, ramka `--s2p-grey` 3,77 : 1 | dobrze; zaznaczone zostają niebieskie z Bootstrapa (jak nocą) |

W samym `app.css` jest jeszcze jeden kolor tekstu na wypełnieniu akcji, którego zamiana nie objęła:
`.s2p-plan-tick[aria-pressed="true"] { … color: var(--s2p-bg); }` (`app.css:2138`). Nocą to #0b0b0b na #0dcaf0 (10,05 : 1). W dzień to
krem na #1fb5d1 (2,14 : 1), czyli B3.

**Noc i motywy gości.** Zmiana jest przezroczysta, co pokazałem wyżej. `GuestThemesCssTest` nie musi się zmieniać, bo żaden motyw gości
nie ustawia `--s2p-action-text`, a strony gości nie ładują `dj-day.css`. Jest jedno ukryte ryzyko: miniatura „Klasyczny”
(`dj-day.css:204-214`) nie przywraca `--s2p-action-text`. Dziś miniatura nie ma tekstu w kolorze akcji, więc nic z tego nie wynika (D8).

**Testy.**

- `DjDayThemeCssTest` sprawdza tylko pierwszy blok, czyli tokeny. Nie widzi:
  - że pola dostają `--s2p-border` przez `.border-secondary`, choć test sprawdza ramkę `--s2p-grey` (`DjDayThemeCssTest.java:120`) (P1);
  - pierścieni skupienia w `--s2p-action` (P2);
  - reguł `app.css`, które kładą `--s2p-bg` na cyjanie (B3);
  - kolorów zapisanych jako same kanały: `--bs-link-color-rgb: 6, 106, 125` i `--bs-link-hover-color-rgb: 43, 38, 32` (`dj-day.css:76`,
    `:80`). Wzorzec `COLOUR` (`:27`) ich nie łapie (D5).
- Scenariusz `day-theme` sprawdza tło `body`, trzy kolory, „▶ Zagrane”, zakładkę i pamięć urządzenia. To dobry test przełącznika, ale nie
  test motywu: przeoczona ciemna klasa albo ramka 1,36 : 1 przejdą.
- `day-theme-phone` mierzy wysokość przycisku na panelu, czyli tam, gdzie `line-height: 1` i tak przegrywa. B1 jest więc dla niego
  niewidoczne.
- Nic nie pilnuje, żeby każda strona z `dj-nav(` miała `dj-head`. Dziewiąta strona dostałaby przycisk, który nic nie robi (P3).
- Brakuje stanów: toastu, ✓ planu, `btn-light`, skupienia z klawiatury i czytnika ekranu (`aria-pressed` jest sprawdzane, nazwa też).

## Pytanie 2 — czy jest bezpieczny?

Tak. Nie znalazłem nic do poprawy.

- **CSP.** `dj-theme.js` i `dj-day.css` to osobne pliki z `'self'`. Nie ma `on…=` ani `style="…"`, a `NoInlineCodeInTemplatesTest` jest
  zielony w ramach 1736 testów. Przy 108 przebiegach pod prawdziwą CSP z `server.py` konsola nie zgłosiła ani jednego błędu.
- **localStorage.** Liczy się tylko dokładnie `'day'` (`dj-theme.js:30`, `:51`). Każda inna wartość, także wpisana ręcznie czy
  `<script>`, daje noc. Wartość nigdy nie trafia do DOM-u ani do żądań, więc nie ma przez nią XSS ani wycieku. Zablokowany storage (tryb
  prywatny, stare Safari z `QuotaExceededError` przy `setItem`) daje noc, a przycisk przełącza wtedy tylko bieżącą stronę (`:13-18`,
  `:39-45`).
- **Zdarzenie `storage`.** Przychodzi tylko z tego samego originu. Obca strona go nie wyśle, a w najgorszym razie zmieni kolory.
  `localStorage.clear()` w innej karcie (`key === null`) nie przełącza tej karty. To kosmetyka, D9.
- **Cache i service worker.** `th:src="@{/js/dj-theme.js}"` i `th:href="@{/css/dj-day.css}"` przechodzą przez `ResourceUrlEncodingFilter`
  (`application.properties:221-223`, ścieżki `/js/**` i `/css/**`). Dostają więc `/<wersja>/…` i rok cache z `VersionedAssetCacheFilter`,
  jak pozostałe pliki. `sw.js` obsługuje tylko powiadomienia i nie trzyma zasobów w cache, więc nic tu nie dochodzi.
- **Strony gości.** `dj-head` jest tylko w ośmiu szablonach z `dj-nav` (`grep dj-head`: `staff`, `event-plan`, `wishes`, `dashboard`,
  `polls`, `history`, `settings`, `bingo`). Atrybut `data-s2p-theme` ustawia tylko `dj-theme.js`.

## Pytanie 3 — czy wygląda profesjonalnie i spójnie z projektem?

**Całość tak** (`dashboard-night-day-1280.png`). Krem #f5efe3, karta #fffaf0, beżowy nagłówek tabeli #efe6d5 z cyjanową linią i ciepła
szarość tekstu (#2b2620, #6b6358) tworzą jedną rodzinę: każdy beż ma ten sam ciepły odcień. Na stronie jest jedna akcja, „▶ Zagrane”
cyjan z ciemnym atramentem (6,07 : 1). Wszystko inne jest obrysem, jak nocą. Na zamkniętej imprezie jedyną akcją jest „▶ Wznów imprezę”
w żółtym banerze (`party-closed-night-day-390.png`). Statusy da się rozpoznać:

- zielony #157a3a: 5,21 : 1 na karcie, 4,73 : 1 na tle strony;
- czerwony #c62828: 5,40 : 1;
- „⚠ Sprawdź” i liczby głosów: żółte wypełnienie Bootstrapa z czarnym tekstem, 12,9 : 1 (`dashboard-cards-day-390.png`);
- „Zakończ” bursztynowy #8a5a00: 5,70 : 1.

Rozjeżdżają się trzy rzeczy:

- **Neonowy `text-bg-info`** (#0dcaf0): „⭐ Życzenie gospodarzy” (`dashboard.html:633`), DEMO, „trwa” bingo, „ZADANE” ankiety. To dokładnie
  ten neon, którego 6.7 w dzień unika, i stoi obok spokojniejszego #1fb5d1 przycisku (`dashboard-cards-day-390.png`; D3).
- **Wybrany `btn-light`** to prawie biała pigułka bez ramki na kremie, a niewybrany sąsiad ma wyraźną ramkę. Akcent jest odwrócony
  (`polls-tv-picked-night-day-390.png`; B4).
- **Cienie** `--s2p-black-50/60/70` zostały nocne, więc karta panelu rzuca ciężki szary cień. Poświata strony (`--s2p-action-20` na
  #f5efe3) daje w lewym górnym rogu zielonkawą plamę (`dashboard-night-day-1280.png`; D4).

**Przycisk ☀️/🌙.** Ma tę samą ramkę i ten sam kolor co „Konto” (`btn-outline-secondary`) i stoi między „Zakończ” a „Konto”. Na telefonie
ma 44 × 44 px i jest w jednym rzędzie nawet przy 320 px, co sprawdza scenariusz. Na komputerze jest za niski na sześciu stronach (B1).
Przełączenie nie przesuwa układu: przy 390 i 1280 px pozycje przycisków są te same w dzień i w nocy (pomiar `top`/`left`). Emoji
sprawdziłem tylko w Chromium na Linuksie (Noto Color Emoji). Windowsa (Segoe UI Emoji), Androida i iPhone'a nie sprawdzałem. Żółty
półksiężyc 🌙 na kremie ma tam słaby kontrast, ale niesie go ramka przycisku (D7).

## Pytanie 4 — czy jest czytelny dla DJ-a?

**Tekst tak.** Żaden widoczny tekst w motywie dziennym nie spada poniżej AA na 18 stronach przy 3 szerokościach. Liczyłem to na
rzeczywistym tle, nie tylko na tokenach. Bingo w dzień jest nawet lepsze niż nocą: „✔ wydane 23:45” (`text-success`) ma nocą 3,4 : 1, a w
dzień dostaje `--s2p-green`. Najważniejsze elementy są w dzień tak samo wyraźne:

- „▶ Zagrane”: 6,07 : 1 (nocą 7,57);
- ⚠ Sprawdź: 12,9 : 1;
- liczba głosów: żółta 12,9 : 1, szara 4,69 : 1;
- tekst „Teraz” i linia planu („za 12 min”): teal #066a7d, 6,0 : 1 na karcie;
- pasek „Cofnij”: 12,1 : 1 (`undo-bar-night-day-390.png`).

**Ramki i skupienie nie.** To ważne dla DJ-a w słońcu na weselu w plenerze:

- **Pola formularzy.** Nocą 0 pól ma ramkę poniżej 3 : 1, w dzień prawie wszystkie: `settings` 17/20, `settings-account` 21/24, `polls`
  28/28, `event-plan` 19/19, `wishes` 5/5, a „Szukaj…” w kolejce 1/1. Ramka #e2d8c6 na #fffdf8 daje 1,36 : 1. Tło pola (`bg-dark` →
  #fffaf0) jest takie samo jak tło karty. Pustego pola „Wykonawca - Tytuł” prawie nie widać (`event-plan-fields-night-day-390.png`). Nocą
  czarne pole odcina się od karty. P1.
- **Pierścień skupienia.** Na logo (`app.css:547`) i na polu pliku biblioteki (`:1365`) pierścień ma kolor `--s2p-action`: nocą
  9,2–10 : 1, w dzień 2,35 : 1 (`logo-focus-ring-night-day-1280.png`). Pozostałe pierścienie w `app.css` używają `--s2p-cyan` (teal,
  6 : 1), więc te są dobre. Własne cienie skupienia Bootstrapa (`.btn` szary 4 px, `.form-control` niebieski 25 %) są słabe w obu motywach:
  w dzień 1,4–1,9 : 1, nocą 1,2–1,8 : 1. Ten problem istniał już wcześniej i nie należy do tej zmiany (D10).
- **Przycisk.** Nazwa dla czytnika ekranu to „Motyw dzienny” z `aria-pressed="true|false"`: wzorzec przycisku przełącznika jest poprawny,
  a emoji mają `aria-hidden`. Osoba widząca nocą widzi ☀️ („przełącz na słońce”), a w dzień 🌙 („wróć na noc”), więc droga powrotu jest
  oczywista. Jedynie `title` zostaje „Motyw dzienny” także na 🌙, czyli po najechaniu myszą na księżyc dymek mówi „dzienny” (D1). Na
  dotyku dymka nie ma. Na ekranie przycisk nie ma podpisu, ale ☀️/🌙 obok „Konto” jest zrozumiałe bez niego.

## Punkty

### Błędy

**B1. Przycisk ☀️/🌙 ma na komputerze 24 px obok 31 px „Konto” na sześciu stronach i zmienia wysokość między zakładkami.**
`dj-day.css:217` (`.s2p-theme-toggle { line-height: 1 }`) ma tę samą specyficzność co `.btn` Bootstrapa. Wygrywa tylko tam, gdzie
`dj-head` jest po `bootstrap.min.css`: `settings.html:28`, `staff.html:16`, `bingo.html:12`, `polls.html:14`, `wishes.html:16`,
`event-plan.html:16`. Na `dashboard.html:17` i `history.html:14` jest przed nim. Komentarz na `dj-day.css:4` („after app.css”) nie jest
prawdziwy dla dwóch stron. *Dlaczego to ważne:* rząd konta wygląda na krzywy na komputerze przy stanowisku, a przycisk skacze, gdy DJ
przechodzi „Panel DJ-a” → „Ustawienia” (`switch-height-dashboard-vs-settings-day-1280.png`). *Propozycja:* przenieść `dj-head` na
`dashboard.html` i `history.html` za `app.css`. `scroll-restore.js` dalej zadziała przed pierwszym malowaniem, bo stoi w `<head>`. Do tego
usunąć `line-height: 1`, bo wysokość ma być wysokością `.btn-sm`, albo podnieść regułę do `.btn.s2p-theme-toggle`. W `day-theme-phone`
lub w nowym scenariuszu warto porównać wysokość z „Konto” przy 1280 px na `settings`, nie tylko na panelu.

**B2. Toast „Pomoc i kontakt” ma w dzień ciemny tekst na zieleni lub czerwieni Bootstrapa: 3,31 : 1, a nocą 4,53 : 1.**
`dj-nav.js:123` ustawia `'toast text-white border-0 ' + (success ? 'bg-success' : 'bg-danger')`. `dj-day.css:83` zamienia `.text-white`
na `--s2p-text`, a `bg-success`/`bg-danger` zostają (`feedback-toast-night-day-390.png`). *Dlaczego:* to jedyna informacja, że wiadomość
doszła albo nie, a w słońcu 3,3 : 1 przy 16 px czyta się źle. *Propozycja:* w `dj-nav.js` użyć `text-bg-success`/`text-bg-danger` (biel z
Bootstrapa w obu motywach) zamiast `text-white` + `bg-*`. Druga możliwość to `html[data-s2p-theme="day"] .text-white` z `:not(.toast)`.

**B3. Wciśnięty „✓” planu wieczoru: kremowy znak na cyjanie, 2,14 : 1 (nocą 10,05 : 1).**
`app.css:2138`: `.s2p-plan-tick[aria-pressed="true"] { background: var(--s2p-action); … color: var(--s2p-bg); }`. W dzień `--s2p-bg` to
krem (`plan-tick-night-day-390.png`). *Dlaczego:* „✓” jest jedyną oznaką, że moment (tort, oczepiny) już był. *Propozycja:*
`color: var(--s2p-action-ink)`, tak jak „▶ Zagrane”: w dzień 6,07 : 1, nocą #062c33 na #0dcaf0 7,57 : 1, czyli wygląd prawie bez zmian.
Do tego dopisać do testu „tekst na `--s2p-action` to `--s2p-action-ink`”.

**B4. Wybrany `btn-light` jest w dzień mniej widoczny niż niewybrany.**
`polls.html:120` („Na TV: Pytanie / Piosenki”, wybrany `btn-light`, niewybrany `btn-outline-secondary`) i `dashboard.html:95`
(przełącznik paneli obsługi). W dzień wypełnienie #f8f9fa ma na karcie #fffaf0 kontrast 1,01 : 1 przy ramce w tym samym kolorze, a
niewybrany ma ramkę #8a8174 (`polls-tv-picked-night-day-390.png`). To samo dotyczy „Odśwież” w `formRefused` (`components.html:387`).
*Dlaczego:* DJ widzi zaznaczone to, czego nie wybrał, a „Na TV” zmienia ekran przy gościach. *Propozycja:* w części 2 `dj-day.css`
przenieść `.btn-light` na tokeny jako odwrotność nocy: `--bs-btn-bg: var(--s2p-text)`, `--bs-btn-color: var(--s2p-bg-card)`, ramka
`var(--s2p-text)`, hover o ton jaśniejszy.

### Bezpieczeństwo

Brak (Pytanie 2).

### Do poprawy przed PR-em

**P1. Ramki pól w dzień mają 1,36 : 1 wobec wymaganych 3 : 1. Nocą mają 3,3–3,9 : 1.**
`dj-day.css:92` (`.border-secondary` → `--s2p-border` #e2d8c6, `!important`), a pola w szablonach mają prawie zawsze
`… bg-dark/bg-black text-light border-secondary`. `dj-day.css:169-174` (`border-color: var(--s2p-border-strong)`, 1,84 : 1) i tak
przegrywa z `!important`. Pomiar w dzień (pola poniżej 3 : 1 / wszystkie): `settings` 17/20, `settings-account` 21/24, `polls` 28/28,
`event-plan` 19/19, `wishes` 5/5, `staff` 6/54, panel 1/1. Nocą 0 na wszystkich stronach. Tło pola `bg-dark` = `--s2p-bg-card`, czyli tyle
samo co karta (`event-plan-fields-night-day-390.png`). *Dlaczego:* WCAG 1.4.11. W słońcu pusty „Wykonawca - Tytuł” czy „Szukaj…”
znika. *Propozycja:* `html[data-s2p-theme="day"] :is(.form-control, .form-select).border-secondary { border-color: var(--s2p-grey)
!important; }`. `--s2p-grey` #8a8174 daje 3,77 : 1 na polu i 3,35–3,69 : 1 na tłach. Pola mogłyby też mieć tło `--s2p-bg-input`
zamiast karty. W `DjDayThemeCssTest` sprawdzić ramkę pola: token, który faktycznie dostaje pole, na `--s2p-bg-input` i `--s2p-bg-card`
≥ 3.

**P2. Pierścień skupienia w `--s2p-action`: w dzień 2,35 : 1 (nocą 9–10 : 1).**
`app.css:547` (`.s2p-home-logo:focus-visible`, logo w `dj-nav`) i `app.css:1365` (`.s2p-file-input:focus-visible + .s2p-file-drop`,
wgrywanie biblioteki); `logo-focus-ring-night-day-1280.png`. Linia pod aktywną zakładką (`border-bottom: 2px solid var(--s2p-action)`,
`app.css:307`) ma 2,1 : 1, ale zakładkę wyróżnia też tekst w kolorze teal, więc tam to nie przeszkadza. *Dlaczego:* WCAG 2.4.11/1.4.11
dla osób z klawiaturą, a 6.7 mówi, że pierścienie są w `--s2p-cyan`. *Propozycja:* zamienić `--s2p-action` na `--s2p-cyan` w tych dwóch
regułach. Nocą obie zmienne mają #0dcaf0, więc noc się nie zmieni.

**P3. Testy nie łapią regresji motywu dziennego.**
`DjDayThemeCssTest` sprawdza tylko tokeny. Scenariusze sprawdzają kilka kolorów na panelu. B1–B4, P1 i P2 przechodzą przez wszystkie
testy na zielono. *Propozycja:*

- (a) scenariusz `day-theme-contrast`: w dzień na panelu, `settings`, `polls`, `event-plan` każdy widoczny tekst ≥ 4,5 : 1 (lub 3 dla
  dużego) i każda ramka pola ≥ 3 : 1, liczone na złożonym tle. Wystarczy logika z tego przeglądu (opisana w „Wyniku w skrócie”: tło
  przodków złożone z przezroczystością, ok. 40 linii JS);
- (b) `page_audit.py --day` (ten sam `localStorage` przez `Page.addScriptToEvaluateOnNewDocument`), żeby `check.py audit` widział oba
  motywy;
- (c) test szablonów: każdy plik z `dj-nav(` zawiera `dj-head`, a `dj-head` stoi po `app.css` (B1);
- (d) w `DjDayThemeCssTest` reguła: w `app.css` nie ma `color: var(--s2p-bg)` ani `var(--s2p-black)` na wypełnieniu `--s2p-action` (B3).

### Drobne

**D1. `title` „Motyw dzienny” także na 🌙** (`components.html:69-71`). Myszą na księżycu dymek mówi „dzienny”. *Propozycja:* zostawić
stałe `aria-label` (wzorzec przełącznika), a `title` ustawiać w `apply()` (`dj-theme.js:20-28`) z dwóch tekstów `data-*`, np.
„Motyw dzienny” / „Motyw nocny”.

**D2. Pasek przeglądarki zostaje ciemny w dzień.** `<meta name="theme-color" content="#1a1a1a">` (`dashboard.html:24`,
`settings.html:25`). Na Androidzie i w zainstalowanej aplikacji ciemny pasek wisi nad kremem. *Propozycja:* w `apply()` ustawiać
`content` z `getComputedStyle(root).getPropertyValue('--s2p-bg')`. To nie jest kolor w JS, tylko token.

**D3. `text-bg-info` jest w dzień neonowy** (`dashboard.html:633` „⭐ Życzenie gospodarzy”, `:42` DEMO, `polls.html:65`,
`bingo.html:46`). To #0dcaf0, którego 6.7 w dzień unika (`dashboard-cards-day-390.png`). *Propozycja:* `html[data-s2p-theme="day"]
.text-bg-info { background-color: var(--s2p-action) !important; color: var(--s2p-action-ink) !important; }`.

**D4. Cienie i poświata są nocne.** `--s2p-black-50/60/70` (cienie kart, menu, pasków) i `--s2p-action-20` (poświata) nie mają wartości
dziennych. Karta panelu rzuca ciężki szary cień, a lewy górny róg strony jest zielonkawy (`dashboard-night-day-1280.png`). *Propozycja:*
w bloku tokenów lżejsze cienie (np. `rgba(43, 38, 32, 0.12)`), a poświatę `--s2p-action-20` przyciszyć do 0,06 albo wyłączyć.

**D5. Kolory zapisane jako kanały poza blokiem tokenów.** `dj-day.css:76` i `:80` (`--bs-link-color-rgb: 6, 106, 125`,
`--bs-link-hover-color-rgb: 43, 38, 32`) powtarzają `--s2p-cyan` i `--s2p-text`, a `COLOUR` w teście ich nie widzi. Gdy token się
zmieni, te wartości się rozjadą. *Propozycja:* przenieść je do bloku tokenów z komentarzem „= --s2p-cyan” i dopisać test równości kanałów
z tokenem.

**D6. Nieaktualny komentarz.** `scroll-restore.js:1` nadal mówi o fragmencie „scroll-restore-script”, a ten nazywa się teraz `dj-head`.

**D7. Emoji nie sprawdzone na prawdziwych systemach.** ☀️ (U+2600 + FE0F) i 🌙 wyglądają dobrze w Chromium na Linuksie. Na Windowsie
(Segoe UI Emoji), Androidzie i iPhonie nie sprawdzałem. Żółty półksiężyc na kremie ma słaby kontrast, ale niesie go ramka. Do
sprawdzenia przy „look on a laptop and a phone in daylight” z `SESSION_HANDOFF.md`.

**D8. Miniatura „Klasyczny” nie przywraca `--s2p-action-text` ani `--s2p-border-strong`** (`dj-day.css:204-214`). Dziś bez skutku, bo
miniatura nie ma tekstu akcji, a jej obrys ma być w kolorze panelu. Gdyby kiedyś dostała tekst, w dzień byłby teal na czarnym. Do
rozważenia jedna linia `--s2p-action-text: var(--s2p-action);` w tym bloku. Przy okazji: `appRoot()` jest wołane w pętli
(`DjDayThemeCssTest.java:75`) i czyta `app.css` raz na token. Wystarczy raz przed pętlą.

**D9. Strona przywrócona z pamięci wstecz (bfcache) zostaje w starym motywie; `storage` przy `clear()`.** Zamrożona strona nie dostaje `storage`. Przy
„Ustawienia → ☀️ → Wstecz” panel może wrócić nocny. Chrome zwykle nie trzyma w bfcache stron z `no-store` (Spring Security), Safari
bywa inne. Nie sprawdzałem tego na urządzeniu. *Propozycja:* `window.addEventListener('pageshow', e => { if (e.persisted)
apply(stored() === 'day'); })`. Przy okazji: zdarzenie `storage` z `key === null` (`localStorage.clear()` w innej karcie,
`dj-theme.js:51`) nie przełącza tej karty. Wystarczy `event.key === KEY || event.key === null`.

**D10. Cienie skupienia Bootstrapa są słabe w obu motywach** (`.btn` szary 4 px: dzień 1,92, noc 1,79; `.form-control` niebieski 25 %:
dzień 1,38, noc 1,24). Problem istniał już wcześniej i nie należy do tej zmiany. Notuję go, bo w dzień P2 i P1 go wzmacniają. Osobna
sprawa: jeden pierścień `--s2p-cyan` dla `.btn:focus-visible` i `.form-control:focus` w `app.css`.

## Poprawki (2026-12-08)

Gałąź `claude/compassionate-albattani-o9j60k`: merge `claude/happy-cray-lt1m3l` (`27e40c7`), poprawki `55df26c`, `998508b`, `6a27298` i ostatni commit (wyjątek dla etykiety wyłączonej kontrolki). Każdy nowy
test widziałem najpierw czerwony na kodzie z przeglądu (worktree `10bb8a6`), potem zielony.

| Punkt | Co zmienione | Po poprawce |
|---|---|---|
| B1 | `dj-head` na `dashboard.html` i `history.html` przeniesiony za `app.css`, jak na pozostałych sześciu stronach; `line-height: 1` usunięte, `min-width: 44px` | ☀️/🌙 h 31 = „Konto” h 31 na 8 stronach przy 1280 px, w dzień i nocą |
| B2 | `dj-nav.js`: toast `text-bg-success` / `text-bg-danger` (biel Bootstrapa w obu motywach); `#feedbackToast` w `components.html` tak samo; w dzień ✕ zostaje biały (`.btn-close-white:not(.toast …)`) | biały na zieleni 4,52 : 1 w obu motywach (`po-feedback-toast-night-day-390.png`) |
| B3 | `.s2p-plan-tick[aria-pressed="true"]`: `color: var(--s2p-action-ink)` | dzień 6,07 : 1, noc 7,57 : 1 (`po-plan-tick-night-day-390.png`) |
| B4 | `dj-day.css`: `.btn-light` na tokenach, odwrotność nocy (tło `--s2p-text`, tekst `--s2p-bg-card`) | wybrane „Pytanie” rgb(43,38,32), 14,41 : 1 wobec karty (`po-polls-tv-picked-night-day-390.png`) |
| P1 | ramka pól `--s2p-grey` także przy `.border-secondary`; pola `bg-dark`/`bg-black` dostają `--s2p-bg-input` | wszystkie ramki pól ≥ 3 : 1 na 10 stronach × 390 / 1280 px (`po-event-plan-fields-night-day-390.png`) |
| P2 | pierścienie logo, wgrywania biblioteki i wybranego wiersza (`tr.s2p-chosen`, znaleziony przez nowy test) w `--s2p-cyan` | rgb(6,106,125) 2 px na logo (`po-logo-focus-ring-night-day-1280.png`), przełączniku i polach |
| P3 | (a) scenariusze `day-theme-reads-*` (11 stron + karty przy 390 px), `day-theme-switch-height`, `day-theme-states`, `day-theme-picked-button`; (b) `page_audit.py --day` / `check.py audit --day`; (c) `everyDjPage_loadsTheDayThemeAfterAppCss`; (d) `onTheActionsFill_theTextIsItsInk`, `aFieldsEdge_isGrey_andSeenOnEveryBackground`, `aFocusRing_isCyanAsText_seenByDay`, `theFeedbacksToast_keepsBootstrapsWhiteOnItsFill` | — |
| D1 | `title` z `data-title-day` / `data-title-night` w `apply()`; nowy klucz `dashboard.theme.night` („Motyw nocny” / „Night theme”) | — |
| D2 | `paintBar()`: `meta[name="theme-color"]` = obliczony `--s2p-bg` w dzień, zapisane `data-night` nocą | — |
| D3 | `text-bg-info` w dzień: `--s2p-action` z `--s2p-action-ink` | — |
| D4 | dzienne `--s2p-black-50/60/70` (`rgba(43,38,32,0.12–0.16)`), poświata `--s2p-action-20` 0,05 | — |
| D5 | komentarze „= --s2p-cyan / --s2p-text” przy kanałach; test `bootstrapsLinkChannels_areTheDaysTokens` | — |
| D6 | `scroll-restore.js:1` mówi „dj-head” | — |
| D7 | bez zmian: emoji trzeba obejrzeć na Windowsie, Androidzie i iPhonie | do zrobienia na urządzeniach |
| D8 | miniatura „Klasyczny” przywraca `--s2p-action-text`; `appRoot()` raz przed pętlą | — |
| D9 | `pageshow` z `persisted` stosuje zapisany motyw; `storage` także przy `key === null` | — |
| D10 | jeden pierścień w `app.css`: `.btn:focus-visible`, `.form-control:focus`, `.form-select:focus` — `outline: 2px solid var(--s2p-action-text, var(--s2p-action))`, bez cienia Bootstrapa; w dzień teal, nocą cyjan jak dotąd | — |

Dokumentacja: `docs/context/06-7-look.md` (motyw dzienny, nowy punkt „Skupienie z klawiatury”), `CLAUDE.md` (`audit --day`),
`SESSION_HANDOFF.md`.

Testy po poprawkach (kopia repo, `TMPDIR=/tmp/s2p`):

- unit: **1742 / 0** (było 1736; 6 nowych testów w `DjDayThemeCssTest`);
- przeglądarka: **577 scenariuszy w 606 s, 575 zielonych**. Czerwony był `kiosk-full-fits-820x1180`, czerwony także na
  `main`. Drugi był `day-theme-states`: pole, na którym scenariusz sprawdzał pierścień, stoi w zwiniętych ustawieniach panelu, więc
  `focus()` na nie nie trafiał. Scenariusz bierze teraz pierwsze widoczne pole i sprawdza, że klawiatura na nim jest: na tym kodzie
  jest zielony, na kodzie z przeglądu czerwony (✓ 2,14, ✕, logo 2,35, „Konto” i pole bez pierścienia). 17 scenariuszy `day-theme-*`
  po tej poprawce: 17 / 17;
- audyt `check.py audit`: **175 stron × 3 szerokości, 0 z przewijaniem w bok lub błędem konsoli (699 s)**, te same 5 małych
  celów co przed zmianą;
- audyt `check.py audit --day`: **175 × 3 (701 s), 0 z przewijaniem w bok lub błędem konsoli, 0 pól z ramką poniżej 3 : 1**. Zgłosił
  16 stron `settings*` przy 390 i 1280 px (32 pomiary), na każdej z jednym tekstem poniżej AA: etykieta „Powiadomienia o prośbach”, 3,05 : 1. Przełącznik
  `#pushToggle` jest `disabled`, dopóki `push.js` nie sprawdzi przeglądarki (w Chrome bez okna zostaje wyłączony), a Bootstrap daje
  wtedy etykiecie `opacity: .5`. WCAG 1.4.3 nie wymaga kontrastu od nieaktywnej kontrolki, więc audyt i scenariusze pomijają teraz
  etykietę wyłączonej kontrolki (`label.control.disabled`), tak jak już pomijały samą kontrolkę. Ponownie `--day -p settings`:
  16 stron × 3, 0 problemów (36 s).

Pozostaje: D7 i obejrzenie motywu w dzień na laptopie i telefonie (`SESSION_HANDOFF.md`), potem PR do `dev`.
