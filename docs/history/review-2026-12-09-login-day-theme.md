# Przegląd 2026-12-09 — droga DJ-a do panelu w motywie dziennym (`claude/login-day-theme-1796816854`)

Zakres: `git diff origin/dev...origin/claude/login-day-theme-1796816854`. Gałąź ma jeden commit, `3b1ae6e`, na `dev` = `d759922` (motyw
dzienny z PR Adas553/scan2play#357). Zmienionych jest 14 plików, +97 / −8. PR-a jeszcze nie ma. Numery linii pochodzą z tej gałęzi.
**Kod nie był poprawiany.** Punkty wybiera właściciel. Zrzuty są w `review-2026-12-09-shots-login-day-theme/`: noc po lewej, dzień po
prawej. Poprzedni przegląd motywu: `review-2026-12-08-dj-day-theme.md`; opis motywu: `docs/context/06-7-look.md`.

Tego samego dnia właściciel zdecydował: „popraw wszystko”. Poprawki są na `claude/pensive-cori-11oamd` (z wmergowanym
`claude/login-day-theme-1796816854`). Opisuje je sekcja „Poprawki” na końcu, a zrzuty „po” mają przedrostek `po-`.

Zmiana: siedem stron, przez które DJ wchodzi do panelu (`login`, `register`, `password-forgot`, `password-reset`, `account-confirm`,
`account-notice`, `no-panel`), ładuje nowy fragment `components :: dj-theme` (`dj-theme.js` + `dj-day.css`) zaraz po `app.css`, bez
przełącznika. `dj-head` woła teraz ten sam fragment (`components.html:11`, `:19-22`). Karta stron konta dostaje w dzień kolor karty
(`dj-day.css:221`).

## Wynik w skrócie

**Zmiana jest mała, dobrze pomyślana i bezpieczna.** Jeden fragment zamiast dwóch kopii, ta sama kolejność co w panelu (po `app.css`),
żadnego nowego JS-a. Urządzenie, które nigdy nie wybierało motywu, widzi te strony nocą, jak dotąd. Strona główna zostaje ciemna także
na urządzeniu „dziennym” (`landing-pl-night-day-390.png`). Nie ma mignięcia: z `dj-day.css` albo `dj-theme.js` opóźnionym o 1,5 s
pierwsza klatka z treścią jest już kremowa (0 klatek przed kremem, pomiar niżej). Wszystkie teksty tych stron w dzień mają AA
(`audit --day`: 0 braków na 175 stronach × 3 szerokości).

Do poprawy:

- **B1.** Najechany myszą link („Nie pamiętasz hasła?”, „Załóż je”, „Wróć do logowania”) ma w dzień jasny cyjan na kremie:
  **2,1 : 1** (nocą 9,2 : 1) (`login-link-hover-night-day-1280.png`).
- **P1.** Na drodze DJ-a brakuje strony zaproszenia `/join/{token}` (`join.html`): DJ z kremowych „Ustawień” albo z `no-panel` trafia
  przez „Dołącz” na ciemną stronę i wraca na kremowy panel.
- **P2.** Nowe scenariusze były czerwone przed zmianą, ale wyjątkiem (`TypeError`), nie asercją. Żaden test nie łapie B1 ani reguły
  karty.

Bezpieczeństwo: bez uwag.

Testy na tej gałęzi (kopia repo, `TMPDIR=/tmp/s2p`):

- unit: **1743 / 0** (`python tools/check.py unit`);
- przeglądarka: **585 scenariuszy, 584 zielone** (`check.py browser`). Czerwony jest tylko `kiosk-full-fits-820x1180`, czerwony także
  na `main` (sprawdzone 2026-12-08), więc nie należy do tej zmiany. Nowe `day-theme-way-in` i siedem `day-theme-reads-*` są zielone;
- audyt `check.py audit`: **175 stron × 3 szerokości, 0 z przewijaniem w bok lub błędem konsoli**, 5 małych celów — te same co
  2026-12-08 („Szczegóły” / „Details” 36 px, dwa linki godzin 22 px, `#newsChecked` 24 px); żaden nie jest na tych siedmiu stronach;
- audyt `check.py audit --day`: **175 × 3, 0 z przewijaniem, błędem albo kontrastem poniżej progu**, te same 5 małych celów;
- „czerwone przed zmianą”: w kopii wyrenderowanych stron usunąłem z siedmiu stron `<script dj-theme.js>` i `<link dj-day.css>` i
  uruchomiłem osiem nowych scenariuszy: **8 / 8 czerwonych**, każdy przez `TypeError: Cannot read properties of null (reading 'src')`
  w `chosenOnThisDevice` (P2).

Własne pomiary: skrypt Playwright na `src/test/browser/server.py` (prawdziwa CSP), 9 stron (siedem + `dashboard` + `landing-pl`) × noc /
dzień × 390 / 1280 px, dzień ustawiony przez `localStorage['s2p-dj-theme']='day'` przed załadowaniem strony. 0 błędów konsoli, 0
przewijania w bok. Stany logowania: komunikat błędu (`account.login.wrong`, wstawiony jak w `login.html:25`), zaznaczone „Nie wylogowuj
mnie”, skupienie z klawiatury na polu, na „Zaloguj się” i na linku, najechanie myszą na link.

## Pytanie 1 — czy kod jest dobrze zrobiony?

**Tak.** Wydzielenie `dj-theme` z `dj-head` (`components.html:8-22`) to najprostszy sposób, żeby strony bez `dj-nav` dostały motyw bez
`scroll-restore.js`, który ukrywa stronę do `DOMContentLoaded` i na stronie logowania niczemu by nie służył. Każda z siedmiu stron ma
fragment w `<head>` zaraz po `app.css` (np. `login.html:12`, `password-reset.html:14`), więc reguły `dj-day.css` wygrywają też miejscem —
to ta sama lekcja co B1 z 2026-12-08. `dj-theme.js` nie wymagał zmian: bez `#themeToggle` `apply()` tylko ustawia atrybut, a
`paintBar()` kończy się na braku `<meta name="theme-color">` (`dj-theme.js:23-24`; żadna z siedmiu stron go nie ma).

**Reguła karty** `html[data-s2p-theme="day"] .page-account .card { background: var(--s2p-bg-card); }` (`dj-day.css:221`) jest słuszna.
`app.css:437` kładzie kartę stron gościa na `--s2p-bg-elevated`, w dzień #f1e9da, czyli *ciemniej* niż strona #f5efe3 (1,05 : 1) — karta
wyglądałaby na wgłębienie. Z regułą: #fffaf0 na #f5efe3, jaśniej, jak karta panelu (zmierzone na obu: karta #fffaf0, strona #f5efe3).
Kolor jest tokenem, więc `DjDayThemeCssTest` („kolory tylko w bloku tokenów”) dalej przechodzi. Nie łapie jej żaden test (P2).

**Czego zmiana nie objęła.** `app.css:446` ustawia linkom w karcie stron konta `:hover { color: var(--s2p-action-hover) }`. W dzień
`--s2p-action-hover` to #35bfd8 — kolor wypełnienia, nie tekstu. Motyw z 2026-12-08 przestawił ten sam przypadek dla `.btn-link`
(`dj-day.css:164`: hover = `--s2p-text`), ale tej reguły nie było na stronach z motywem, więc nikt jej nie widział. Teraz jest: B1.
Ten sam wzór ma `#pushOffer [data-push-offer-state] a:hover` (`app.css:1310`) na panelu — to błąd sprzed tej zmiany, warto go
poprawić razem z B1.

**Testy.**

- `DjDayThemeCssTest.theWayIn_followsTheDaysChoice` (`:197-210`) pilnuje, że każda z siedmiu stron ma `dj-theme` po `app.css` i że
  `dj-head` woła `dj-theme` zaraz po `scroll-restore`. Dobry test układu. Wzorzec `containsPattern` (`:208`) jest kruchy: komentarz
  Thymeleafa między `<script>` a `<th:block>` zrobi go czerwonym bez błędu w zachowaniu (D4).
- `day-theme-way-in` sprawdza: noc na urządzeniu bez wyboru, brak przełącznika, `dj-theme.js` w `<head>` bez `defer`, `dj-day.css` po
  `app.css`, a po `chosenOnThisDevice()` atrybut `day` i inne tło `body`. To dobre sprawdzenie, ale część „przed pierwszym malowaniem”
  jest tylko strukturalna. Rzeczywistą ścieżkę (storage ustawiony *przed* załadowaniem) sprawdza dopiero `audit --day`, który teraz
  obejmuje też te strony.
- `day-theme-reads-*` (siedem stron) używają `chosenOnThisDevice()` (`day-theme.js:133-138`): zapis do storage i ponowne doklejenie
  `dj-theme.js`. Działa, bo skrypt jest idempotentny, ale dokleja drugi komplet nasłuchów `storage` / `pageshow` (bez skutku w teście).
  Na stronie bez skryptu pada `TypeError` na `document.querySelector(...).src` — scenariusz jest czerwony, ale komunikat nie mówi, czego
  brakuje (P2).
- Nie ma sprawdzenia stanu najechania (B1) ani tego, że karta jest jaśniejsza od strony.

**Komentarze.** Mówią „dlaczego” (`components.html:13-18`: DJ, który wybrał dzień, nie loguje się na ciemnej stronie; urządzenie bez
wyboru zostaje przy nocy) i nie ma w nich historii. Nagłówek `dj-day.css:4-6` po zmianie łamie zdanie w połowie („… only
(fragments/components :: dj-theme),⏎ after app.css …”) — kosmetyka, D5. Ten sam jednolinijkowy komentarz powtarza się w siedmiu
szablonach; to akceptowalne, bo mówi czytelnikowi szablonu, czemu nie ma tu przełącznika.

**Dokumentacja.** `06-7-look.md:49-57` i `06-3-config-templates-static.md:39` opisują nowy fragment i listę stron. Brakuje:
`day-theme-way-in` na liście scenariuszy (`06-7-look.md:57`) i zdania, które strony DJ-a *celowo* zostają nocne (`join`, `pro`,
„Jak to działa”, strony błędu) — D6, związane z P1.

## Pytanie 2 — czy jest bezpieczny?

**Tak.** Nie znalazłem nic do poprawy.

- **Strony publiczne bez sesji.** Doszły dwa zasoby statyczne z `/js/**` i `/css/**`, `permitAll` (`SecurityConfig.java:243`, wersjonowane
  `:251`), bez formularza i bez żądania do aplikacji. Skrypt nie robi `fetch`, nie tworzy sesji i nie dotyka tokenu CSRF. Pułapka (1) z
  `CLAUDE.md` (formularz z CSRF dla gościa bez sesji) nie dotyczy tej zmiany: formularze stron się nie zmieniły.
- **CSP `script-src 'self'`.** Plik z własnego originu, bez inline i bez `on…=`; 0 naruszeń przy wszystkich przebiegach pod prawdziwą
  polityką (`server.py`) i w 585 scenariuszach (harness przerywa scenariusz przy naruszeniu).
- **`localStorage`.** Liczy się tylko dokładnie `'day'` (`dj-theme.js:46`). Sprawdziłem `null`, `'Day'` i
  `'<img src=x onerror=alert(1)>'` na `password-reset`: za każdym razem noc, a wartość nie trafia do DOM-u. Na stronach bez przełącznika
  skrypt niczego nie zapisuje — tylko czyta.
- **Strony z sekretnym linkiem** (`password-reset`, `account-confirm`, `account-notice` z `<meta name="referrer" content="no-referrer">`).
  Meta stoi *przed* nowym `<script>` i `<link>` (`password-reset.html:10` → `:14`, `account-confirm.html:10` → `:14`,
  `account-notice.html:9` → `:13`), więc oba żądania idą bez `Referer`. Nawet bez niej poszłyby na ten sam origin
  (`Referrer-Policy: same-origin`, `SecurityConfig.java:227`). Skrypt nie czyta `location`, nie zna tokenu i nie wysyła niczego.
  Odpowiedź na `/js/dj-theme.js` jest wspólna dla wszystkich (rok cache przez wersjonowaną ścieżkę), więc też niczego nie zdradza.
- **Co skrypt zmienia na tych stronach:** tylko atrybut `data-s2p-theme` na `<html>`. Czytnik ekranu i formularz są te same.
- **Co strona zdradza o urządzeniu:** kolor strony logowania mówi osobie patrzącej na ekran, że na tym urządzeniu ktoś wybrał „☀️”.
  To nie jest informacja wrażliwa.

## Pytanie 3 — czy wygląda profesjonalnie i spójnie?

**Tak, w dzień i w nocy.** Noc jest niezmieniona (zrzuty lewe = `dev`). W dzień strony konta wyglądają jak panel: ta sama kremowa strona
#f5efe3, karta #fffaf0, teal w logo i linkach, cyjan #1fb5d1 jako jedyna akcja („Zaloguj się przez Google”, „Potwierdź i zaloguj się”),
pola z ramką #8a8174 i tłem #fffdf8 (`login-night-day-390.png`, `login-night-day-1280.png`, `account-confirm-night-day-390.png`,
`password-reset-night-day-390.png`). Obok panelu (`dashboard-night-day-1280.png`) to jedna rodzina — przejście „Zaloguj się” → panel nie
zmienia już kolorów. `no-panel` (`no-panel-night-day-390.png`) ma `page-dj` i karty `bg-dark`, więc dostaje te same reguły co panel:
żółty komunikat, karty, „Dołącz”, „Załóż własną imprezę” spójne.

Strona główna zostaje nocna w obu przypadkach (`landing-pl-night-day-390.png`). To zgodne z 6.7 („the landing page and the guests' pages
always are”), ale znaczy, że DJ w dzień przechodzi: krem (panel) → „Wyloguj” → ciemna strona główna albo logo na stronie logowania → ciemna
strona główna. To decyzja projektowa, nie błąd: strona główna jest dla gości i nowych DJ-ów.

Rozjeżdżają się dwie rzeczy:

- **Cień karty.** Strony konta mają Bootstrapowy `shadow-lg` (`login.html:22` i pięć innych) — czarny `rgba(0,0,0,.175)` 1 rem × 3 rem.
  Na kremie to wyraźna szara mgła pod kartą (`account-confirm-night-day-390.png`), cięższa niż cień karty panelu, który w dzień idzie
  przez ciepłe tokeny `--s2p-black-50/60/70` (D1).
- **Przycisk „Zaloguj się”** (`btn-outline-light`) ma w dzień ramkę `--s2p-border-strong`, 1,8 : 1 do karty (nocą biała, 15,8 : 1). Tekst
  ma 14,4 : 1, więc przycisk da się rozpoznać, a WCAG nie wymaga ramki przy przycisku z tekstem. To ten sam wygląd co obrysowe przyciski
  panelu — spójny, choć w dzień drugi sposób logowania wygląda słabiej niż nocą (D3).

## Pytanie 4 — czy jest czytelne dla DJ-a?

**Tak, na telefonie i na laptopie, poza B1.** Pomiary w dzień (390 i 1280 px dają te same liczby):

| element | dzień | noc |
|---|---|---|
| teksty strony (`audit --day`, 7 stron × 3 szer.) | 0 poniżej AA | — |
| komunikat błędu logowania (`alert-danger`) | 13,0 : 1 | 10,4 : 1 |
| link „Nie pamiętasz hasła?” | 6,0 : 1 | 8,5 : 1 |
| ten link najechany myszą | **2,1 : 1** (B1) | 9,2 : 1 |
| ramka pola e-mail / hasła | 3,69 : 1 | 12,8 : 1 (białe pole) |
| pierścień skupienia pola i przycisku | teal #066a7d, 2 px, 6,0 : 1 | #0dcaf0, 8,5 : 1 |
| skupienie linku | obrys przeglądarki, ciemny | jasny |
| „Nie wylogowuj mnie” zaznaczone | niebieski Bootstrapa, 4,33 : 1 do karty | 3,7 : 1 |
| tekst „Zaloguj się przez Google” | 6,07 : 1 | 7,57 : 1 |

Stany są na `login-email-focus-night-day-390.png`: komunikat błędu, zaznaczone pole wyboru i skupienie z klawiatury na adresie — w dzień
wszystko wyraźne, pierścień teal czytelniejszy niż nocny neon na białym polu. Na telefonie cele mają ≥ 44 px (audyt nie zgłasza nic
z tych stron), „Nie wylogowuj mnie” to cały wiersz 44 px. W słońcu krem z ciemnym tekstem czyta się lepiej niż białe pola na czarnym.

**Urządzenie, które nigdy nie wybierało** (nowy telefon, komputer w biurze): wszystkie siedem stron nocą, zmierzone (atrybut `null`,
tło #0b0b0b). **Link z e-maila na innym urządzeniu** (reset hasła na telefonie, „☀️” wybrane na laptopie): noc, bo wybór jest
zapisany na urządzeniu — tak, jak mówi 6.7. To samo dotyczy linku otwartego we wbudowanej przeglądarce aplikacji pocztowej (Gmail,
Outlook), która ma osobny storage: noc nawet na tym samym telefonie. To akceptowalne (link otwiera się raz, a panel po nim i tak pokaże
noc, dopóki DJ nie kliknie „☀️” w tej przeglądarce), ale warto o tym wiedzieć przy „dlaczego logowanie jest ciemne?”.

**`no-panel`** widzi też barman, któremu odebrano dostęp. Strona idzie za wyborem *urządzenia*, nie osoby, więc na telefonie barmana
(który nie wybierał) jest nocna, a na wspólnym tablecie przy barze, na którym DJ wybrał dzień, kremowa — tak jak panel, który barman
widział tam chwilę wcześniej. To spójne; `no-panel` słusznie jest na liście.

**Mignięcie przy pierwszym wyświetleniu: brak.** `dj-theme.js` jest w `<head>` bez `defer`, a `dj-day.css` blokuje renderowanie. Pomiar
(390 px, storage = `day`, licznik klatek `requestAnimationFrame` od początku dokumentu):

- `dj-day.css` opóźniony o 1,5 s: pierwsza klatka z `body` w 3067 ms, już `day` i #f5efe3; `first-paint` 3084 ms, po końcu CSS
  (3042 ms); klatek przed kremem: 0;
- `dj-theme.js` opóźniony o 1,5 s: pierwsza klatka 3038 ms, `day`, #f5efe3; `first-paint` 3068 ms, po skrypcie (3031 ms); 0.

**`<meta name="color-scheme" content="dark">` w dzień.** Na wszystkich siedmiu stronach zostaje `dark`, a `dj-day.css:22` ustawia na
`<html>` `color-scheme: light`. Obliczone `colorScheme` w dzień to `light`, więc pola, pasek przewijania i lista `select` są jasne —
właściwość CSS wygrywa z meta, jak na panelu (przegląd 2026-12-08, tabela „color-scheme”). Dwie rzeczy zostają niesprawdzone, bo zależą
od przeglądarki na urządzeniu (D2): kolor pustej karty przed pierwszą klatką przy otwarciu linku z e-maila w nowej karcie (wg meta —
ciemny, przez ułamek sekundy) i to, czy wymuszony tryb ciemny Samsung Internet / Chrome na Androidzie, przed którym meta `dark` broniła
(`06-3`, 2026-10-08), nie przyciemni kremu, gdy korzeń mówi `light`. To samo dotyczy panelu od #357.

## Punkty

### Błędy

**B1. Najechany link na stronach konta: jasny cyjan na kremie, 2,1 : 1 (nocą 9,2 : 1).**
`app.css:446`: `.page-account .card a:not(.btn):not(.s2p-home-logo):hover { color: var(--s2p-action-hover); }`. W dzień
`--s2p-action-hover` = #35bfd8 (`dj-day.css:46`), kolor wypełnienia przycisku, nie tekstu. Dotyczy „Nie pamiętasz hasła?”, „Załóż je”,
„Wróć do logowania”, „Zaloguj się” na `register` itd. na sześciu stronach `page-account` (`login-link-hover-night-day-1280.png`).
*Dlaczego to ważne:* na laptopie przy stanowisku link, na który DJ właśnie celuje, blednie do prawie niewidocznego; WCAG 1.4.3 obejmuje
każdy stan tekstu. Zmiana wprowadziła ten stan w dzień, bo wcześniej te strony nie miały motywu. *Propozycja:* w części 2 `dj-day.css`
obok `.btn-link` (`:164`): `html[data-s2p-theme="day"] .page-account .card a:not(.btn):not(.s2p-home-logo):hover { color:
var(--s2p-text); }` — jak hover `.btn-link`. Przy okazji ta sama linia dla `#pushOffer [data-push-offer-state] a:hover` (`app.css:1310`,
panel, błąd sprzed tej zmiany). Test: w `DjDayThemeCssTest` — każda reguła `app.css` z `color: var(--s2p-action-hover)` ma odpowiednik
w `dj-day.css` (albo scenariusz, który ustawia `:hover` przez CDP i mierzy kontrast).

### Bezpieczeństwo

Brak (Pytanie 2).

### Do poprawy przed PR-em

**P1. Brakuje strony zaproszenia `/join/{token}` (`join.html`).**
To strona na drodze zalogowanego DJ-a: „Dołącz” w „Ustawieniach” (`settings.html:709-716`, POST `/dj/join` → `/join/{token}`) i ten sam
formularz na `no-panel` prowadzą na `join.html`, która pyta „Dołączyć?” (`StaffController.java:43`, `:71`). Ma `page-guest` i nie ma
`dj-theme`, więc DJ w dzień przechodzi krem → ciemna strona → krem. To dokładnie to, co commit naprawia dla logowania. *Dlaczego to
ważne:* ten sam skok kolorów, który był powodem zmiany, tylko w innym miejscu. *Propozycja:* dodać `dj-theme` do `join.html` (lista w
`theWayIn_followsTheDaysChoice` i scenariusz `day-theme-reads-staff-invite-problem` / strony zaproszenia). Zaproszenie z linku otwiera
też nowy barman na własnym telefonie — ten nie wybierał, więc zobaczy noc, jak dziś. Pozostałe strony, o które pytano, proponuję
zostawić nocne i zapisać to w 6.7 (D6): `pro` i „Jak to działa” (`components.html:106`, `:116`) to publiczne strony serwisu dla
wszystkich, jak strona główna; strony błędu (`error.html`) widzą głównie goście.

**P2. Testy łapią brak motywu tylko wyjątkiem, a B1 i reguły karty wcale.**
Na stronach bez `dj-theme` osiem nowych scenariuszy pada przez `TypeError` w `chosenOnThisDevice` (`day-theme.js:136`), nie przez
asercję. Usunięcie `dj-day.css:221` (karta ciemniejsza od strony) przechodzi na zielono: `#6b6358` na #f1e9da ma nadal 4,9 : 1.
*Dlaczego to ważne:* czerwony scenariusz z wyjątkiem mówi „skrypt testu się wysypał”, a nie „strona nie ma motywu”; następna osoba może
„naprawić” test zamiast strony. *Propozycja:* w `chosenOnThisDevice` najpierw `t.check('dj-theme.js on the page', !!script)` (albo
zwrócić `false` i sprawdzić w `reads`); w `day-theme-way-in` dodać `t.check('the card lighter than the page', …)` (luminancja karty >
strony) — na `dev` czerwone, na gałęzi zielone; do B1 test z jego propozycji.

### Drobne

**D1. Cień karty stron konta w dzień jest czarny.** `shadow-lg` Bootstrapa (`login.html:22`, `register.html:19`, `password-forgot.html:18`
i trzy pozostałe) nie przechodzi przez tokeny, więc w dzień kładzie szarą mgłę `rgba(0,0,0,.175)` pod kremową kartą
(`account-confirm-night-day-390.png`). *Propozycja:* `html[data-s2p-theme="day"] .page-account .card.shadow-lg { box-shadow: 0 1rem 3rem
var(--s2p-black-50) !important; }` — ciepła mgła jak w panelu.

**D2. `color-scheme`: niesprawdzone na prawdziwym Androidzie.** Meta `dark` + CSS `light` daje dobrze wyrenderowaną stronę w Chromium
(pomiar wyżej), ale wymuszony tryb ciemny przeglądarki (Samsung Internet, „Auto Dark Mode” Chrome) może kremową stronę przyciemnić, bo
korzeń już nie deklaruje ciemnego schematu. *Propozycja:* sprawdzić na Samsungu przy „look on a phone”; jeśli przyciemnia —
`color-scheme: only light` w `dj-day.css:22` (słowo `only` wyłącza wymuszone przyciemnianie), co naprawi też panel.

**D3. „Zaloguj się” (obrys) w dzień ma ramkę 1,8 : 1.** `dj-day.css:113-115` (`--s2p-border-strong`). Tekst 14,4 : 1, więc to nie jest
błąd dostępności, ale drugi sposób logowania wygląda w słońcu słabiej niż nocą. Do decyzji razem z panelem: `--s2p-grey` (3,69 : 1, jak
ramka pola) wyrównałby przycisk z polami nad nim.

**D4. Kruchy wzorzec w `DjDayThemeCssTest:208`.** `[^<]*<script[^>]*scroll-restore[^>]*></script>\s*<th:block …` pada przy komentarzu
albo zmianie kolejności, która niczego nie psuje. *Propozycja:* wyciąć treść fragmentu `dj-head` i sprawdzić `contains("components ::
dj-theme")` oraz że `scroll-restore` jest przed nim.

**D5. Nagłówek `dj-day.css:4-6`** po zmianie łamie zdanie („… only (fragments/components :: dj-theme),⏎ after app.css …”). Przepisać
na dwa zdania: kto ładuje plik; dlaczego po `app.css`.

**D6. Dokumentacja.** `06-7-look.md:57`: dopisać `day-theme-way-in` do listy scenariuszy. W zdaniu o stronach drogi do panelu
(`:51-53`) dopisać, które strony DJ-a celowo zostają nocne (`pro`, „Jak to działa”, błędy) i dlaczego — wtedy następna strona dostanie
motyw albo nie z rozmysłem, a nie przez przeoczenie (P1). Link otwarty w przeglądarce aplikacji pocztowej (osobny storage, noc)
warto wspomnieć w tym samym miejscu.

**D7. Pas tła pod kartą na długiej stronie (sprzed tej zmiany).** Przy 390 px poświata `page-guest` kończy się na wysokości okna, a niżej
tło ma inny odcień — widać to nocą i w dzień (`login-night-day-390.png`, ok. 1690 px). Nie należy do tej zmiany; w dzień jest trochę
bardziej widoczne.

## Poprawki

Wszystkie punkty, na `claude/pensive-cori-11oamd` (merge `claude/login-day-theme-1796816854`, potem poprawki).

- **B1.** `dj-day.css`, obok `.btn-link`: najechany link kart stron konta i `#pushOffer [data-push-offer-state] a:hover` (panel, błąd
  sprzed zmiany) mają w dzień kolor `--s2p-text`. Pomiar: **14,4 : 1** (było 2,1; nocą bez zmian 9,2)
  (`po-login-link-hover-night-day-1280.png`). Test `DjDayThemeCssTest.aLinkPointedAt_keepsTheTextsInk`: każda reguła `app.css` z
  `color: var(--s2p-action-hover)` ma swoją linię dnia; na stanie sprzed poprawki czerwony, wymienia oba selektory.
- **P1.** `join.html` ładuje `dj-theme` (`po-join-confirm-night-day-390.png`). `GuestPageRenderTest` zapisuje stronę „Dołączyć?”
  (`join-confirm.html`) do `target/browser-harness`, więc widzą ją scenariusze i audyt; nowy scenariusz
  `day-theme-reads-join-confirm`, `join` na liście `theWayIn_followsTheDaysChoice` (oba czerwone przed poprawką). Reguła karty objęła
  `.page-guest .card` (karta zaproszenia nie ma `page-account`); strony gości `dj-day.css` nie ładują, więc ich to nie dotyczy.
  `pro`, „Jak to działa” i strony błędu zostają nocne — zapisane w 6.7.
- **P2.** `chosenOnThisDevice(t)` zapisuje krok „the page loads dj-theme.js (components :: dj-theme)” zamiast `TypeError`
  (sprawdzone: na stronie bez skryptu scenariusz pada tym krokiem). `day-theme-way-in` sprawdza, że karta jest jaśniejsza od strony —
  bez reguły karty czerwony („241,233,218 on 245,239,227”).
- **D1.** `html[data-s2p-theme="day"] .page-guest .card.shadow-lg { box-shadow: 0 1rem 3rem var(--s2p-black-50) !important; }` —
  ciepła mgła tokenu zamiast czarnej (`po-account-confirm-night-day-390.png`).
- **D2.** `color-scheme: only light` (`dj-day.css`, blok tokenów, z komentarzem dlaczego); test
  `aBrowsersOwnDarkMode_leavesTheCreamAlone`. Obliczone w Chromium: `light only`. Na Samsungu nadal niesprawdzone — przy „look on a
  phone”.
- **D3.** `.btn-outline-light` w dzień ma ramkę `--s2p-grey` (3,69 : 1 do karty, było 1,8), jak „Konto” i ramki pól. Dotyczy też
  przycisków obrysowych panelu („+ Dodaj piosenkę”, „Pomiń”; `po-dashboard-night-day-1280.png`); noc bez zmian.
- **D4.** Test `dj-head` bez kruchego wzorca: wycina fragment i sprawdza, że jest w nim `scroll-restore.js`, a po nim `dj-theme`.
- **D5.** Nagłówek `dj-day.css` przepisany na pełne zdania (kto ładuje, dlaczego po `app.css`).
- **D6.** `06-7-look.md`: `join` na liście, strony celowo nocne i dlaczego, link z e-maila w przeglądarce aplikacji pocztowej,
  karta i `only light`, `day-theme-way-in` i nowe sprawdzenia testu; `06-3`: `join`; komentarz `dj-theme` w `components.html`.
- **D7. Wycofany.** To nie błąd strony, tylko zrzutu: poświata `body::before` ma `position: fixed; inset: 0` (`app.css:118-129`),
  więc zrzut całej strony maluje ją tylko na pierwszej wysokości okna. W przeglądarce warstwa jedzie z ekranem.

Testy po poprawkach (kopia repo, `TMPDIR=/tmp/s2p`):

- unit: **1745 / 0** (dwa nowe testy w `DjDayThemeCssTest`);
- przeglądarka: **586 scenariuszy, 585 zielonych**; czerwony tylko znany `kiosk-full-fits-820x1180`;
- `audit`: **176 stron × 3 szerokości** (doszła `join-confirm`), 0 z przewijaniem lub błędem, te same 5 małych celów;
- `audit --day`: 176 × 3, 0 z przewijaniem, błędem albo kontrastem poniżej progu.

Po PR-ach (Adas553/scan2play#359, #360) CI pokazało jeszcze jeden błąd przeglądanej gałęzi: `day-theme-reads-account-sent` bez
werdyktu, bo `account-sent.html` pisze `PasswordLoginWebTest`, którego nie było na liście testów renderujących w `run.py` (CI
renderuje tylko nią; `check.py` lokalnie — wszystkimi testami, więc tam było zielono). Test dopisany do listy. `db-tests` jednego
przebiegu padł na 429 z Maven Central, przed kompilacją — nie ta zmiana.
