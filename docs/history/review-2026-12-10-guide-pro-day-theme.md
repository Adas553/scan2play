# Przegląd 2026-12-10 — „Jak to działa” i `/pro` w motywie dziennym (`claude/pensive-cori-11oamd`, `4be3104`)

Zakres: `git diff origin/dev...origin/claude/pensive-cori-11oamd`. To jeden commit, `4be3104`, na `dev` = `f136351` (merge
Adas553/scan2play#359). Zmienionych jest 9 plików, +20 / −7. PR-a jeszcze nie ma. Numery linii pochodzą z tej gałęzi.
**Kod nie był poprawiany.** Punkty wybiera właściciel. Zrzuty są w `review-2026-12-10-shots-guide-pro-day-theme/`: noc po lewej,
dzień po prawej. Poprzednie przeglądy motywu: `review-2026-12-08-dj-day-theme.md`, `review-2026-12-09-login-day-theme.md` (w nim P1
zalecał, żeby `pro` i „Jak to działa” zostały nocne; ta zmiana to odwraca na prośbę właściciela, bo DJ otwiera obie strony z panelu).
Opis motywu: `docs/context/06-7-look.md`.

Tego samego dnia właściciel zdecydował: „popraw wszystko”. Poprawki są na `claude/modest-hopper-c0aygx` (z wmergowanym
`claude/pensive-cori-11oamd`). Opisuje je sekcja „Poprawki” na końcu, a zrzuty „po” mają przedrostek `po-`.

Zmiana: cztery szablony — `guide.html:13`, `guide_pl.html:13`, `pro.html:15`, `pro_pl.html:15` — ładują `components :: dj-theme`
(`dj-theme.js` + `dj-day.css`) zaraz po `app.css`, bez przełącznika, każdy z jednolinijkowym komentarzem „dlaczego”. Dalej: cztery
strony na liście `DjDayThemeCssTest.theWayIn_followsTheDaysChoice` (`:197-210`), cztery scenariusze `day-theme-reads-*`
(`day-theme.js:207-211`), lista stron w 6.7 (`06-7-look.md:51-56`), 6.3 (`06-3-config-templates-static.md:39`) i komentarz
fragmentu (`components.html:15`).

## Wynik w skrócie

**Zmiana jest mała, poprawna i bezpieczna.** To ten sam mechanizm co na drodze do panelu (#359), wpięty w tym samym miejscu. Obie
strony mają `body.page-dj` i używają tylko tokenów (`app.css:1386-1600`: `.s2p-chips`, `.s2p-plan*`, `.s2p-compare`, `.s2p-guide-*`),
więc `dj-day.css` przestawia je w całości bez ani jednej nowej reguły. Urządzenie, które nigdy nie wybierało motywu (gość ze strony
głównej, robot wyszukiwarki), widzi obie strony nocą — sprawdzone na wszystkich sześciu wariantach. W dzień wszystkie teksty mają AA
(`audit --day`: 0 braków na 176 stronach × 3 szerokości, w tym `pro-en` i `pro-free-en`). Mignięcia nie ma (0 klatek przed kremem
przy opóźnionym CSS albo skrypcie). Cztery nowe scenariusze były czerwone przed zmianą — **asercją**, nie wyjątkiem.

Do poprawy:

- **B1 (sprzed tej zmiany).** Linki w tekście przewodnika („programem DJ-a”, „Zagrane samo”, `guide_pl.html:92`, `:154`) nocą mają
  niebieski Bootstrapa **4,02 : 1** (najechane 2,81 : 1) — poniżej AA. W dzień są poprawne (teal, 6,0 : 1). Wyszło przy sprawdzaniu
  „czerwone przed zmianą”.
- **P1.** `/privacy` i `/terms` — strony tej samej rodziny, do których DJ też trafia z panelu (stopka panelu, „Zasady: Polityka
  prywatności, pkt 3” w nowościach, „Regulamin, pkt 5” na `/pro`) — zostały nocne i nie są zapisane w 6.7 jako „celowo nocne”.
- **P2.** Komentarze i nazwa testu mówią o „drodze do panelu”, a lista obejmuje teraz strony serwisu. Nagłówek `dj-day.css:4-5` nie
  wymienia nowych stron.

Bezpieczeństwo: bez uwag.

Testy na tej gałęzi (kopia repo przez `git archive`, `TMPDIR=/tmp/s2p`):

- unit: **1745 / 0** (`python tools/check.py unit`);
- przeglądarka: **590 scenariuszy, 589 zielonych** (`check.py browser`). Czerwony jest tylko `kiosk-full-fits-820x1180` („the page
  does not scroll”), znany z `main`, więc nie należy do tej zmiany. Cztery nowe `day-theme-reads-*` i wszystkie `guide-*`, `pro-*`,
  `copy-the-address-on-pro` są zielone;
- `check.py audit`: **176 stron × 3 szerokości, 0 z przewijaniem w bok lub błędem konsoli**, 5 małych celów — te same co 2026-12-09
  („Szczegóły” / „Details” 36 px, dwa linki godzin 22 px, `#newsChecked` 24 px), żaden na tych stronach;
- `check.py audit --day`: **176 × 3, 0 z przewijaniem, błędem albo kontrastem poniżej progu**, te same 5 małych celów;
- „czerwone przed zmianą”: w kopii wyrenderowanych stron usunąłem z sześciu (`guide-pl/en`, `pro-pl/en`, `pro-free-pl/en`) `<script
  dj-theme.js>` i `<link dj-day.css>` i uruchomiłem cztery nowe scenariusze (`run.py --no-render --no-sandbox`): **4 / 4 czerwone**,
  każdy krokiem „the page loads dj-theme.js (components :: dj-theme)” i „the day theme: expected day, actual None”. Przy przewodniku
  dodatkowo „no text under AA” z dwoma linkami po 4,02 (B1 — bez motywu sprawdzenie liczy na nocnej stronie);
- CI: strony nowych scenariuszy renderują `GuidePageRenderTest` (`guide-pl`, `guide-en`) i `ProPageRenderTest` (`pro-pl`, `pro-en`,
  `pro-free-pl`, `pro-free-en`); oba są na liście `-Dtest=` w `src/test/browser/run.py:87`. Pułapki z #359 (brak testu renderującego
  na liście) tu nie ma.

Własne pomiary: skrypt Playwright na `src/test/browser/server.py` (prawdziwa CSP), 9 stron (`guide-pl`, `guide-en`, `pro-pl`,
`pro-free-pl`, `pro-en`, `pro-free-en`, `dashboard`, `login`, `landing-pl`) × noc / dzień × 390 / 1280 px, dzień ustawiony przez
`localStorage['s2p-dj-theme']='day'` przed załadowaniem strony. 0 błędów konsoli, 0 przewijania w bok. Stany: rozwinięte `<details>`,
skupienie z klawiatury na „← Strona główna” i na pigułce sekcji, najechanie na pigułkę, krok „W skrócie”, „← Panel”, link w tekście,
link „Regulamin, pkt 5”, link stopki; obrazki przewodnika po przewinięciu (zrzut całej strony zostawia je puste przez
`loading="lazy"`).

## Pytanie 1 — czy kod jest dobrze zrobiony?

**Tak.** Wpięcie jest takie samo jak na stronach drogi do panelu: fragment w `<head>` zaraz po `app.css` (`guide_pl.html:11` →
`:13`, `pro_pl.html:13` → `:15`), więc reguły `dj-day.css` wygrywają też miejscem. Nic więcej nie było potrzebne, bo:

- obie strony mają `body.page-dj` (`guide_pl.html:27`, `pro_pl.html:21`), a ich kontener to karta z `--s2p-bg-card` — w dzień
  #fffaf0 na stronie #f5efe3, jak panel (`dashboard-night-day-1280.png`);
- wszystkie ich klasy malują tokenami (`--s2p-text`, `--s2p-border`, `--s2p-action-text`, `--s2p-bg-thead` …), a przyciski są
  Bootstrapowe (`btn-outline-light`, `btn-action`), które `dj-day.css:116-127` już przestawia;
- `dj-theme.js` bez `#themeToggle` tylko ustawia atrybut; `paintBar()` kończy się na braku `<meta name="theme-color">` (żadna z
  czterech stron go nie ma). Na `/pro` drugi skrypt, `dj-nav.js` („Kopiuj adres”), działa bez zmian (`copy-the-address-on-pro`
  zielony).

**Testy.** `theWayIn_followsTheDaysChoice` dostał cztery szablony — test układu, łapie usunięcie fragmentu albo postawienie go przed
`app.css`. Scenariusze `day-theme-reads-guide-pl/-en`, `-pro-pl`, `-pro-free-pl` łapią brak motywu asercją (sprawdzone wyżej) i
każdy tekst poniżej AA w dzień, z rozwiniętymi `<details>`. To dobre pokrycie. Luki (D5):

- brak `day-theme-reads-pro-en` i `-pro-free-en`. Szablony angielskie mają ten sam CSS i ten sam układ, różnią się tekstem (zawijanie,
  długość). Lokalnie pilnuje ich `audit --day` (zielony), ale CI go nie uruchamia (`.github/workflows/` ma tylko `run.py`), więc w CI
  `pro.html` w dzień nie jest sprawdzany wcale. Ryzyko małe: bez fragmentu w `pro.html` czerwony byłby `theWayIn_…`, a kontrast zależy
  od wspólnego CSS-u. Dwie linie w `day-theme.js` zamknęłyby lukę za darmo;
- przewodnik jest renderowany tylko dla gościa (`GuidePageRenderTest`, „← Strona główna”); wariant zalogowany („← Panel”) widzi tylko
  `pro-pl`. Ten sam przycisk i te same klasy, więc to nie luka w kontraście.

**Nazwa testu i komentarze.** `theWayIn_followsTheDaysChoice` i komentarz `components.html:13-18` mówią „the pages a DJ passes on the
way in”, a przewodnik i cennik nie są na drodze do panelu — DJ otwiera je z panelu. Komentarz testu (`:199`) to dopowiada, ale nazwa
nie. Nagłówek `dj-day.css:4-5` („Loaded only by the DJ's pages and the pages on the DJ's way in (login, …, no-panel)”) nie wymienia
nowych stron (P2). Komentarze w szablonach mówią „dlaczego” i nie mają historii — dobrze.

**Dokumentacja.** 6.7 (`:51-56`) i 6.3 (`:39`) dopisują obie strony i zdanie, że gość ze strony głównej widzi je nocą; usunięte
zdanie „Dark by design … `/pro` and "Jak to działa"” — spójnie. Brakuje: `/privacy` i `/terms` (P1) oraz tego, że na urządzeniu
z wybranym dniem gość (np. DJ wylogowany) przechodzi strona główna (noc) → cennik / przewodnik (dzień) → „← Strona główna” (noc) (D4).

## Pytanie 2 — czy jest bezpieczny?

**Tak.** Nie znalazłem nic do poprawy.

- **Strony publiczne, indeksowane** (`SeoController.java:27`: `/pro`, `/jak-to-dziala`). Doszły dwa pliki statyczne z `/js/**` i
  `/css/**` (`permitAll`, wersjonowane). Robot nie ma `s2p-dj-theme` w storage, więc indeksuje tę samą nocną stronę co dotąd: ten sam
  HTML dla wszystkich, treść bez zmian, żadnego ukrywania — nic, co wyszukiwarka mogłaby uznać za cloaking. `canonical` / `hreflang`
  z fragmentu `seo` nie zmienione.
- **CSP `script-src 'self'`.** Plik z własnego originu, bez inline i bez `on…=`; 0 naruszeń pod prawdziwą polityką (`server.py`) we
  wszystkich przebiegach i w 590 scenariuszach.
- **`localStorage`.** Skrypt na tych stronach tylko czyta; liczy się dokładnie `'day'` (`dj-theme.js:46`). Sprawdzone na
  `pro-free-pl`: `null`, `'Day'`, `'day '`, `'<img src=x onerror=alert(1)>'` → noc, nic w DOM-ie, żadnego okna; bez wcześniejszego
  wyboru storage zostaje pusty (skrypt niczego nie zapisuje).
- **Formularze.** Na żadnej z czterech stron nie ma `<form>` (`grep -c "<form"` = 0): `/pro` ma `mailto:` i przycisk „Kopiuj adres”.
  Pułapka (1) z `CLAUDE.md` (CSRF dla gościa bez sesji) nie dotyczy tej zmiany. Skrypt nie robi `fetch`, nie tworzy sesji, nie dotyka
  ciasteczek.
- **Co strona zdradza:** kolor strony mówi patrzącemu na ekran, że na tym urządzeniu ktoś wybrał „☀️”. Nic wrażliwego.

## Pytanie 3 — czy wygląda profesjonalnie i spójnie?

**Tak, w dzień i w nocy.** Noc jest niezmieniona (lewe zrzuty = `dev`). W dzień obie strony wyglądają jak panel i strona logowania:
kremowa strona, karta #fffaf0 z ciepłym cieniem, teal w logo, linkach i znaczkach, cyjan #1fb5d1 jako jedyna akcja („Napisz, że
chcesz Pro”, „Zacznij za darmo”) — `guide-pl-night-day-1280.png`, `pro-pl-night-day-1280.png`, `dashboard-night-day-1280.png`,
`login-night-day-390.png`. Przejście panel → „Konto” → „Jak to działa” → „← Panel” nie zmienia już kolorów — to cel zmiany.

Szczegóły, o które pytano:

- **Przycisk w nagłówku.** „← Panel” (zalogowany) prowadzi na `/dj/dashboard` — kremowy w dzień, zgodnie. „← Strona główna” (gość)
  prowadzi na `/` — strona główna jest zawsze nocna (`landing-pl-night-day-390.png`). Na urządzeniu bez wyboru to noc → noc, bez skoku.
  Skok krem → ciemność zdarza się tylko na urządzeniu, które wybrało dzień, a nie jest zalogowane (DJ po „Wyloguj”) — tak samo jak logo
  na stronie logowania od #359. Logo na obu stronach (`home-logo`) prowadzi na `/` także zalogowanego DJ-a (`HomeController` pokazuje
  mu stronę główną) — to samo co logo panelu. Przycisk ma w dzień ramkę `--s2p-grey` 3,69 : 1 i tekst 14,4 : 1; najechany — ciemne
  wypełnienie, tekst 14,4 : 1 (nocą białe, 19,9 : 1). Kolor ma sens.
- **„W skrócie”** (`app.css:1544-1545`, `--s2p-bg-elevated`). Nocą #1e1e1e na karcie #161616 — o ton jaśniej (1,09 : 1); w dzień
  #f1e9da na #fffaf0 — o ton ciemniej (1,16 : 1) (`guide-pl-night-day-390.png`). W dzień pudełko czyta się jak wgłębienie, nie
  wyniesienie. To jednak dokładnie to, co robi panel w dzień z tym samym tokenem (`.s2p-panel-bar`, `.s2p-day-heading`,
  `.s2p-report-tile`, `text-bg-dark`): powierzchnie drugiego planu w karcie są beżowe i ciemniejsze. Jaśniejszego od karty tła nie ma
  (karta to już prawie biel), więc odwrócenie relacji jest nieuniknione i spójne z panelem. Wygląda dobrze: beż oddziela pięć kroków od
  reszty, numery w teal na jasnej tarczy są czytelne. Najechany krok: tło #e9e1d3, tytuł 13,2 : 1. Do zostawienia (D1).
- **Obrazki przewodnika** (`#guidePicture1-3`): zrzuty panelu są **nocne** na kremowej stronie (`guide-picture-night-day-1280.png`).
  Mają ramkę i podpis, czytają się jak „zdjęcie ekranu”, nie jak część strony — wyglądają porządnie. Niespójność jest jedna: obok nich
  „obrazki przycisków” (`span.btn` w `.s2p-guide-row`, „Zagrane”, „Pomiń”, „Impreza i kod QR”) są w dzień kremowe, jak prawdziwy panel
  DJ-a w dzień, a zrzut nad nimi — ciemny (D2).
- **Pigułki sekcji** („Na start”, „Przed imprezą” …): tekst 14,4 : 1, ramka #e2d8c6 1,36 : 1 (nocą 1,43 : 1 — ta sama proporcja);
  najechana — ramka ciemna 14,4 : 1; skupienie z klawiatury — pierścień teal 2 px, 6,0 : 1 (nocą #0dcaf0, 9,2 : 1)
  (`guide-chip-focus-night-day-390.png`). Pasek przewijany w bok na telefonie ma tło karty i wygaszanie krawędzi przez `mask-image` na
  `var(--s2p-black)` — w dzień #fffaf0, ale maska bierze tylko kanał alfa, więc wygaszanie działa tak samo (widać na zrzucie przy „W
  trakcie imprezy”).
- **`<details>` „▸”**: przycisk z tekstem 16,5 : 1, znak ▸ w teal; rozwinięta treść wisi pod jasnocyjanową kreską `--s2p-action-28`
  (`guide-details-open-night-day-390.png`). Ramka przycisku 1,8 : 1 (nocą 2,43) — tekst sam mówi, że to przycisk; spójnie z panelem.
- **`/pro`.** Karta Pro: obramowanie `--s2p-action-45` i lekki cyjanowy gradient — w dzień ramka #9adbe2 ma do karty **1,48 : 1**
  (nocą 2,79), odznaka „WCZESNY DOSTĘP” teal na jasnomiętowym tle 5,6 : 1 (nocą 7,5), „Napisz do nas” teal 6,0 : 1, ✓ w karcie Pro
  teal, w karcie Free szare 5,68 : 1 (`pro-card-night-day-1280.png`). Karta Pro odróżnia się w dzień słabiej niż nocą, ale nadal
  wyraźnie — tintą, teal w nagłówku i znaczkach (D3). Ceny „0 zł” 16,5 : 1, tabela porównania: nagłówek ciepły beż jak tabele panelu,
  „✓” i wartości Pro teal 6,0 : 1, „—” 5,68 : 1. Wariant `pro-free-*` (jedna karta „Za darmo”, `pro-free-pl-night-day-390.png`) i
  angielskie — te same liczby (zmierzone na `pro-en`).
- **Stopka**: linki 5,16 : 1 na kremie (nocą 8,56), najechane bez zmiany koloru (jak nocą).

**Rodzina stron.** Strony, na które DJ trafia z panelu albo z tych dwóch stron, i ich motyw po tej zmianie:

| strona | skąd z panelu | motyw w dzień |
|---|---|---|
| „Jak to działa” (`/jak-to-dziala`, `/how-it-works` — obie trasy `LegalController.java:43`, jeden szablon na język) | „Konto” → „Jak to działa”, „Pomoc”, nowości, pusta kolejka (`dashboard.html:257`, `:789`, `components.html:106`, `:246`) | krem ✓ |
| `/pro` (`/cennik`, `/pricing` → 301 na `/pro`) | „Konto” → „Twój plan · Cennik”, „Zobacz, co daje Pro”, „Podsumowanie” bez Pro (`history.html:85`), `dashboard.html:584` | krem ✓ |
| `/privacy` | stopka panelu i ustawień, „Zasady: Polityka prywatności, pkt 3” (`dashboard.html:283`, `settings.html:643`), stopka obu stron | **noc** (P1) |
| `/terms` | stopka panelu, „Regulamin, pkt 5” na `/pro` (`pro_pl.html:63`) | **noc** (P1) |
| `/dla-kogo/*` (`for-whom.html`, `page-landing`) | ze strony głównej, nie z panelu | noc — słusznie, rodzina strony głównej |
| strony błędu | — | noc, celowo (6.7) |
| `summary-guide-demo-*` | to nie strona serwisu, tylko render do zrzutu `guide/summary` (`screenshots.py:41`); prawdziwe podsumowanie ma `only light` | nie dotyczy |

## Pytanie 4 — czy jest czytelne dla DJ-a?

**Tak, na telefonie i na laptopie.** Pomiary w dzień (390 i 1280 px dają te same liczby):

| element | dzień | noc |
|---|---|---|
| teksty stron (`audit --day`, 6 wariantów × 3 szer.) | 0 poniżej AA | — |
| tekst przewodnika, wstęp | 14,4 : 1 | 13,7 : 1 |
| linia kroku „W skrócie” (szara) | 4,90 : 1 | 7,25 : 1 |
| link w tekście przewodnika | 6,0 : 1, najechany 14,4 : 1 | **4,02 : 1, najechany 2,81 : 1** (B1) |
| „← Panel” / „← Strona główna” | tekst 14,4, ramka 3,69 | 17,2 / 17,2 |
| pierścień skupienia (pigułka, przycisk) | teal 2 px, 6,0 : 1 | #0dcaf0, 9,2 : 1 |
| odznaka „WCZESNY DOSTĘP” | 5,6 : 1 | 7,5 : 1 |
| „Napisz do nas”, wartości Pro w tabeli | 6,0 : 1 | 9,2 : 1 |
| „Napisz, że chcesz Pro” (tekst na cyjanie) | 6,07 : 1 | 7,57 : 1 |
| ramka karty Pro | 1,48 : 1 | 2,79 : 1 (D3) |

Najsłabszy tekst w dzień to szara linia kroków „W skrócie” na beżu, 4,90 : 1 — powyżej AA, w słońcu nadal czytelna; nocą była
wyraźniejsza. Cele na telefonie ≥ 44 px (audyt nie zgłasza nic z tych stron; pigułki 44 px, „▸” 44 px). Na laptopie pigułki mają
34 px — świadomie, tylko przy myszy (`pointer: fine`). W słońcu krem z ciemnym tekstem czyta się lepiej niż długi ciemny przewodnik —
to strona, którą DJ czyta w całości, więc zyskuje na motywie najbardziej.

**Urządzenie, które nigdy nie wybierało**: wszystkie sześć wariantów nocą (atrybut `null`, tło #0b0b0b; `report` pomiaru wyżej).

**Mignięcie: brak.** 390 px, storage = `day`, licznik klatek `requestAnimationFrame` od początku dokumentu:

- `guide-pl`, `dj-day.css` opóźniony o 1,5 s: pierwsza klatka z `body` w 1529 ms już `day` i #f5efe3; `first-paint` 1608 ms;
  klatek przed kremem: 0;
- `guide-pl`, `dj-theme.js` opóźniony: pierwsza klatka 1586 ms, krem; 0;
- `pro-pl`: to samo (1574 / 1540 ms, 0 i 0).

**`color-scheme`.** Meta `dark` zostaje (`guide_pl.html:7`, `pro_pl.html:7`), w dzień obliczone `colorScheme` na `<html>` to
`light only` (`dj-day.css:25`), nocą — meta, jak dotąd. Wymuszony tryb ciemny Samsung Internet na kremie nadal niesprawdzony na
prawdziwym telefonie — ten sam otwarty punkt co dla panelu (przegląd 2026-12-09, D2).

**Koszt dla gościa.** Każdy odwiedzający (także robot i gość, który nigdy nie wybierał) pobiera teraz dwa zasoby blokujące
renderowanie: `dj-theme.js` 3,8 KB i `dj-day.css` 15,3 KB. Przy pierwszej wizycie to jedno dodatkowe pobranie przed pierwszym
malowaniem (HTTP/2, ten sam origin), potem rok z cache (ścieżka wersjonowana). Mało, ale to strony z wyszukiwarki, liczone w
Core Web Vitals (D6).

## Punkty

### Błędy

**B1. Linki w tekście przewodnika nocą: niebieski Bootstrapa, 4,02 : 1 (najechany 2,81 : 1). Sprzed tej zmiany.**
`guide_pl.html:92` („programem DJ-a” → `#guideDeckSet`), `:154` („„Zagrane samo”” → `#deck`) i te same w `guide.html` nie mają klasy,
a `app.css` nie ustawia koloru linkom w `.s2p-guide-row p` — zostaje `--bs-link-color` Bootstrapa #0d6efd na #161616
(`guide-row-link-night-day-1280.png`, lewa strona). W dzień `dj-day.css` ustawia `--bs-link-color-rgb` na teal, więc tam 6,0 : 1.
*Dlaczego to ważne:* to jedyny tekst obu stron poniżej AA i jedyny niebieski na stronie — `app.css:190` usunął go już z `.btn-link`
z tego samego powodu. Nocny audyt (`check.py audit`) kontrastu nie mierzy, a scenariusze `reads` liczą tylko dzień, więc nikt tego nie
widział; wyszło, gdy sprawdzenie „czerwone przed zmianą” policzyło stronę nocą. *Propozycja:* `.s2p-guide a:not(.btn) { color:
var(--s2p-action-text, var(--s2p-action)); }` (jak `.s2p-faq a`, `app.css:1484`) — nocą #0dcaf0 9,2 : 1; najechany jak w dzień
(`--s2p-text`). Test: scenariusz nocny „no text under AA” na `guide-pl` (funkcja `lowTexts` już jest w `day-theme.js`) — na tej gałęzi
czerwony, po poprawce zielony.

### Bezpieczeństwo

Brak (Pytanie 2).

### Do poprawy przed PR-em

**P1. `/privacy` i `/terms` zostały nocne, a DJ trafia na nie z panelu.**
Stopka panelu i ustawień ma „Polityka prywatności” i „Regulamin” (`dashboard-night-day-1280.png`, dół), nowości mają „Zasady: Polityka
prywatności, pkt 3” (`dashboard.html:283`, `settings.html:643`), a `/pro` w dzień — „Regulamin, pkt 5” (`pro_pl.html:63`). Po tej
zmianie DJ w dzień przechodzi krem → ciemna strona prawna → „Wstecz” na krem: ten sam skok, który zmiana usuwa dla przewodnika.
*Dlaczego to ważne:* 6.7 po zmianie wymienia jako celowo nocne już tylko strony błędu, więc te dwie zostały nocne przez przeoczenie,
nie z decyzji. *Propozycja (do wyboru):* (a) dodać `dj-theme` do `privacy.html`, `privacy_pl.html`, `terms.html`, `terms_pl.html` —
mają `card bg-dark text-light border-secondary`, które `dj-day.css` już przestawia; trzeba wtedy test renderujący (dziś żaden nie
zapisuje tych stron do `target/browser-harness`, więc ani scenariusz, ani audyt ich nie widzi), wpis w `run.py:87` i scenariusze
`day-theme-reads-privacy` / `-terms`; albo (b) zostawić je nocne i dopisać do zdania „Dark by design” w 6.7 (`06-7-look.md:56`)
z powodem (czyta się je raz, głównie przed rejestracją). Polecam (a): to te same strony serwisu co przewodnik, linkowane z panelu.

**P2. Nazwy i komentarze mówią „droga do panelu”, a lista obejmuje strony otwierane z panelu.**
`DjDayThemeCssTest.theWayIn_followsTheDaysChoice` (`:197`), komentarz fragmentu (`components.html:15`: „the pages a DJ passes on the way
in (…, the guide, the pricing)”) i nagłówek `dj-day.css:4-5` (nowe strony w ogóle niewymienione). *Dlaczego to ważne:* następna osoba,
która doda stronę „otwieraną z panelu”, nie znajdzie jej kategorii po nazwie, a nagłówek CSS-u — pierwsze miejsce, gdzie się patrzy,
kto ładuje plik — jest nieaktualny. *Propozycja:* nazwa `theDjsOtherPages_followTheDaysChoice` (albo dwie listy w teście: „the way
in” i „opened from the panel”, z komunikatem asercji mówiącym, z której listy jest strona); w `components.html` i `dj-day.css` dwa
zdania: „on the DJ's way in (…) and on the site's pages the panel opens (the guide, the pricing)”.

### Drobne

**D1. „W skrócie” w dzień jest ciemniejsze od karty (1,16 : 1), nocą jaśniejsze (1,09 : 1).** Spójne z panelem (te same powierzchnie
na `--s2p-bg-elevated` w dzień są beżowe), wygląda dobrze (`guide-pl-night-day-390.png`). *Propozycja:* zostawić; jeśli właściciel woli
wyniesienie, jedyną drogą jest ramka zamiast tła, bo jaśniejszego od karty tokenu nie ma.

**D2. Zrzuty panelu w przewodniku są nocne na kremowej stronie** (`guide-picture-night-day-1280.png`), a „obrazki przycisków” obok
nich — dzienne. *Dlaczego to ważne:* DJ, który wybrał dzień, widzi w przewodniku panel inny niż swój. Nie razi (ramka, podpis), ale
jest niespójne. *Propozycja:* na razie zostawić. Jeśli kiedyś — `screenshots.py` z drugim przebiegiem w dzień i dwa `<img>` w
`figure`, przełączane `html[data-s2p-theme="day"]` (ukryty obrazek z `loading="lazy"` i `display: none` Chrome nie pobiera).

**D3. Karta Pro w dzień odróżnia się słabiej.** Ramka `--s2p-action-45` 1,48 : 1 (nocą 2,79), ramka odznaki to samo
(`pro-card-night-day-1280.png`). Nadal widać tintę, teal „Napisz do nas” i teal ✓. *Propozycja:* jeśli ma się wyróżniać jak nocą —
w `dj-day.css` linia `html[data-s2p-theme="day"] .s2p-plan-pro { border-color: var(--s2p-cyan); }` (teal, ok. 6 : 1) albo cięższy
alfa `--s2p-action-45` w dzień; do decyzji przy oglądaniu.

**D4. Urządzenie z wybranym dniem, ale bez logowania** (DJ po „Wyloguj”, wspólny laptop): strona główna (noc) → „Cennik” / „Jak to
działa” (dzień) → „← Strona główna” (noc). *Propozycja:* zaakceptować (rzadkie, to urządzenie DJ-a) i dopisać jedno zdanie w 6.7
obok „a visitor from the landing page, who never chose, sees them dark”.

**D5. Brak `day-theme-reads-pro-en` i `-pro-free-en`; przewodnik zalogowany nierenderowany.** Lokalnie pokrywa to `audit --day`, w CI
— nic, bo CI nie uruchamia audytu. *Propozycja:* dwie linie w `day-theme.js:211` (strony są już renderowane przez `ProPageRenderTest`);
wariant zalogowany przewodnika pominąć (ten sam przycisk co `pro-pl`).

**D6. Dwa zasoby blokujące renderowanie dla każdego gościa stron z wyszukiwarki** (19 KB, pierwsza wizyta). *Propozycja:* zostawić —
to warunek braku mignięcia; ewentualnie sprawdzić LCP `/pro` i `/jak-to-dziala` w PageSpeed po wdrożeniu.

**D7. Kontrast ramek kontrolek w dzień nieco niższy niż nocą** — pigułki 1,36 (1,43), przycisk „▸” 1,8 (2,43). Tekst w nich ma
≥ 9 : 1, więc WCAG 1.4.11 nie wymaga ramki; ta sama proporcja co w panelu. Do zostawienia, zapisane dla porządku.

## Poprawki

Wszystkie punkty, na `claude/modest-hopper-c0aygx` (merge `claude/pensive-cori-11oamd`, potem poprawki).

- **B1.** `app.css`, przy `.s2p-guide-row`: `.s2p-guide-row :is(p, li) a { color: var(--s2p-action-text, var(--s2p-action)); }` —
  jak linki pytań na `/pro`. Nocą **9,24 : 1** (było 4,02; najechany 9,24, było 2,81), w dzień teal 6,0 : 1
  (`po-guide-row-link-night-day-1280.png`). Reguła nie sięga pigułek, kroków „W skrócie” ani obrazków (inne kontenery). Nowe
  scenariusze `night-reads-guide-pl` / `-en` (każdy tekst nocą na AA — nocny audyt kontrastu nie mierzy): czerwone bez reguły
  („programem DJ-a” 4,02, „Zagrane samo” 4,02), zielone z nią; `night-reads-pro-pl` / `-pro-free-pl` pilnują cennika (zielone od
  początku).
- **Ten sam błąd na `/privacy`, znaleziony przy P1.** `<code>` („?lang=pl”, „?lang=en”, „lang”) miał różowy Bootstrapa: nocą
  **3,43 : 1**, w dzień 4,33 : 1. `app.css`: `.page-legal code { color: var(--s2p-light); }` — nocą jasny, w dzień ciemny tekst.
  Scenariusze `night-reads-privacy-pl` / `-en` czerwone bez reguły, zielone z nią; `night-reads-terms-pl` zielony.
- **P1.** `privacy.html`, `privacy_pl.html`, `terms.html`, `terms_pl.html` ładują `dj-theme` po `app.css`, z komentarzem skąd DJ tu
  trafia (`po-privacy-pl-night-day-390.png`, `po-terms-pl-night-day-1280.png`). Karta (`card bg-dark text-light border-secondary`)
  i „Strona główna” (`btn-outline-light`) przechodzą przez istniejące reguły `dj-day.css` — bez nowego CSS-u. Nowy
  `LegalPageRenderTest` zapisuje `privacy-pl/en.html` i `terms-pl/en.html` do `target/browser-harness` (sprawdza `lang`, nagłówek,
  `#plans` w regulaminie i oba pliki motywu) i jest na liście `-Dtest=` w `run.py:87` (lekcja z #359) i w `src/test/browser/README.md`.
  Scenariusze `day-theme-reads-privacy-pl/-en`, `-terms-pl/-en`: na stronach bez fragmentu czerwone krokiem „the page loads
  dj-theme.js”; z nim zielone (po poprawce `code`).
- **P2.** Test przemianowany na `theWayInAndTheSitesPagesThePanelOpens_followTheDaysChoice`, z dwiema listami — „the way in” (osiem
  stron) i „opened from the panel” (przewodnik, cennik, polityka, regulamin, po dwa szablony) — a komunikat asercji mówi, z której
  listy jest strona. Komentarz `components.html` i nagłówek `dj-day.css` rozróżniają drogę do panelu i strony serwisu otwierane z
  panelu i wymieniają wszystkie.
- **D1, D2.** Zgodnie z propozycją bez zmian: beżowe „W skrócie” jest spójne z panelem; dzienne zrzuty przewodnika — dopiero przy
  następnym `screenshots.py`, jeśli właściciel zechce.
- **D3.** `dj-day.css`: `html[data-s2p-theme="day"] .s2p-plan-pro { border-color: var(--s2p-action); }` — ramka karty Pro w dzień
  **2,35 : 1** (było 1,48; nocą bez zmian 2,79) (`po-pro-card-night-day-1280.png`). Odznaki „WCZESNY DOSTĘP” nie ruszałem: ta sama
  klasa `.s2p-pro` jest w panelu i celowo nie wygląda jak przycisk. Scenariusz `day-theme-pro-card-stands-apart` (ramka ≥ 2 : 1 nocą i
  w dzień): bez reguły czerwony („1.48”), z nią zielony.
- **D4.** Zdanie w 6.7: urządzenie z wybranym dniem, ale wylogowane — strona główna ciemna, strony serwisu kremowe, „Cennik” i
  „← Strona główna” zmieniają kolory; zaakceptowane, bo to urządzenie DJ-a. Tam też: strony „Dla kogo” celowo nocne.
- **D5.** Scenariusze `day-theme-reads-pro-en` i `-pro-free-en`. Wariant zalogowany przewodnika pominięty, jak proponowano.
- **D6, D7.** Bez zmian w kodzie (D6: sprawdzić LCP `/pro` i `/jak-to-dziala` w PageSpeed po wdrożeniu).
- **Dokumentacja.** 6.7: lista stron (droga do panelu i strony otwierane z panelu), karta Pro w dzień, nowe scenariusze; 6.3: lista
  stron fragmentu.

Testy po poprawkach (kopia repo, `TMPDIR=/tmp/s2p`):

- unit: **1747 / 0** (dwa nowe w `LegalPageRenderTest`);
- przeglądarka: **604 scenariusze, 603 zielone** (doszło 14 nowych); czerwony tylko znany `kiosk-full-fits-820x1180`;
- `audit`: **180 stron × 3 szerokości** (doszły `privacy-pl/en`, `terms-pl/en`), 0 z przewijaniem lub błędem, te same 5 małych celów;
- `audit --day`: 180 × 3, 0 z przewijaniem, błędem albo kontrastem poniżej progu;
- „czerwone przed poprawką” (reguły CSS tymczasowo zdjęte, fragment zdjęty z wyrenderowanych stron prawnych): `night-reads-guide-pl/-en`,
  `night-reads-privacy-pl/-en`, `day-theme-reads-privacy-pl/-en`, `-terms-pl/-en`, `day-theme-pro-card-stands-apart` — wszystkie
  czerwone asercją; po przywróceniu zielone.
