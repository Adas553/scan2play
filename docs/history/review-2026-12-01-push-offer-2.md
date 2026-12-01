# Przegląd 2026-12-01 (drugi) — „Powiadomienia o prośbach” nad kolejką, świeżym okiem

Zakres: `git diff $(git merge-base origin/main 0a2ca57^)...origin/claude/ecstatic-cannon-6bj95a` — od `0a2ca57` („Offer request
notifications above the dashboard queue”) do `d66b216` („Push offer: comes the moment the welcome or the news is closed, no reload”),
PR-y [Adas553/scan2play#333](https://github.com/Adas553/scan2play/pull/333) i
[Adas553/scan2play#334](https://github.com/Adas553/scan2play/pull/334) (scalone) oraz
[Adas553/scan2play#335](https://github.com/Adas553/scan2play/pull/335) (do `dev`, otwarty). Poprzedni przegląd z poprawkami:
`review-2026-12-01-push-offer.md` (P1–P10) — tu oceniony, nie powtarzany. Lokalnie na Windowsie (headless Chrome, nie kontener):
`tools/check.py` w kopii repo, mutacje kodu (każda cofnięta po sprawdzeniu), własne zrzuty scenariuszy z pustą kolejką.

## Wynik w skrócie

Kod robi to, co opisano: pasek tylko przy `pushSupported()`, `Notification.permission === 'default'` i bez
`scan2play.pushOfferDismissed`; „Włącz” przez wspólne `subscribeThisDevice`, które nigdy nie odrzuca; notki z linkiem do
`/dj/settings?party=…#deviceCard` i focusem; szablon bez kluczy VAPID i w demo — bez paska; `app.css` trzyma jedną kartę naraz, pasek
tylko nad pustą kolejką, odpowiedź (`data-answered`) zostaje. Poprawki P1–P10 poprzedniego przeglądu są dobre (P1 i P2 sprawdzone
mutacją — bez nich scenariusze czerwone). **Błędów w kodzie aplikacji nie znalazłem.** Znalazłem za to dwie dziury w testach, przez
które dwie z obiecanych reguł mogły zniknąć bez czerwonego testu (T1, T2), i jedno ryzyko na iPhonie w kolejności rejestracji
service workera (R1) — wszystkie trzy **naprawione na tej gałęzi**, każda ze scenariuszem widzianym najpierw na czerwono.

## Uwagi

| # | Waga | Gdzie | Co | Propozycja |
|---|------|-------|----|------------|
| T1 | **ważne** (testy; naprawione) | `src/test/browser/scenarios/push-offer.js` (`notShown`: `push-offer-asked-before`, `-dismissed-before`, `-iphone-tab`) | Trzy scenariusze „paska nie ma” działały na domyślnej kolejce **z prośbami**. Od P4 (pasek tylko nad pustą kolejką) `app.css` chowa wtedy pasek zawsze, więc przechodziły niezależnie od skryptu: mutacja „bez warunku `Notification.permission !== 'default'`” (`push-offer.js:21`) — zielono. To samo dla warunku `localStorage` i `pushSupported()`. | `setup: { queue: [] }` i czekanie na `#queueEmpty`. Teraz każda z trzech mutacji (zgoda, „Nie, dziękuję” wcześniej, brak push) robi swój scenariusz czerwonym. |
| T2 | **ważne** (testy; naprawione) | `app.css:1256` | Reguła „gdy pasek widać, `#installHint` czeka” nie miała testu — usunięta, wszystko zielone. | Scenariusz `push-offer-before-the-install-hint` (390 px, `beforeinstallprompt` wysłany ręcznie, jak w `install-hint-empty-queue`): podpowiedź czeka pod paskiem, przychodzi po „Nie, dziękuję”. Czerwony z regułą usuniętą, zielony z nią. |
| R1 | **ważne** (ryzyko na iPhonie, do P9; naprawione) | `js/dashboard/push.js:68-90` (`subscribeThisDevice`) | Na panelu service worker nie jest zarejestrowany (rejestruje go tylko strona „Ustawienia imprezy” przy wczytaniu). Po refaktorze pierwsza rejestracja (`register` + `ready`: instalacja, aktywacja) szła **po** odpowiedzi na pytanie o zgodę, między stuknięciem DJ-a a `pushManager.subscribe`. W Chrome bez znaczenia; w aplikacji na iPhonie to dokładnie miejsce, które P9 każe sprawdzić — im dłużej między gestem a subskrypcją, tym większe ryzyko. Przełącznik w Ustawieniach miał rejestrację gotową przed kliknięciem. | Rejestracja startuje w tym samym kliknięciu tuż przed pytaniem (nie potrzebuje gestu; pytanie dalej w tym samym kliknięciu), a po zgodzie się na nią tylko czeka; błąd rejestracji złapany (`.catch`) i powiedziany dopiero przy zgodzie. Krok „the service worker registered while the browser asks” w `push-offer-turn-on` (stand-in zapisuje, czy rejestracja była przed pytaniem) — czerwony przed, zielony po. Próba P9 na iPhonie dalej potrzebna. |
| W1 | ważne (tekst; naprawione po decyzji właściciela) | `messages_pl.properties:431`, `messages.properties:432` (`dashboard.push.offer.denied`); też stare `dashboard.push.denied` (`:421` / `:422`) | „Odblokuj je w ustawieniach przeglądarki (kłódka przy adresie)” — w aplikacji z ekranu początkowego **nie ma paska adresu ani kłódki**. Na iPhonie pasek pokazuje się *wyłącznie* w aplikacji (w karcie Safari `pushSupported()` jest fałszem), więc tam ta notka zawsze prowadzi donikąd; odblokowuje się w iOS: Ustawienia → Powiadomienia → Scan2Play. Na Androidzie w zainstalowanej aplikacji: informacje o aplikacji → Powiadomienia. | Druga notka dla `isInstalledApp()` (np. `data-push-offer-state="denied-app"`): „…odblokuj je w ustawieniach telefonu (Powiadomienia → Scan2Play), potem włącz je w …”. Nowy tekst — do decyzji. |
| D1 | drobne (naprawione) | `docs/context/06-3-config-templates-static.md:47` | Opis `push-offer.js`: „until "Nie teraz" there” — przycisk to od P5 „Nie, dziękuję”. | „until "Nie, dziękuję" there”. |
| D2 | drobne (naprawione) | `js/dashboard/push-offer.js:9-10` | Nagłówek modułu: linia 162 znaki (reszta ≤ 135) i dwa razy z rzędu „app.css keeps it …”. | Jedno zdanie: „app.css keeps it under the welcome and "Nowości" and off a queue with requests — not an answer, which stays.” |
| D3 | drobne (wygląd; naprawione) | `templates/dashboard.html:304-312` | Linki w notkach mają domyślny niebieski Bootstrapa, a obok w tej samej karcie „Nie, dziękuję” i w powitaniu „Jak to działa →” są w kolorze akcentu (cyjan). Na żółtej notce „zablokowane” niebieski link wygląda obco (zrzut `denied-320`). | `class="link-info"` (albo klasa linku projektu) na trzech `<a>` — do oka właściciela. |
| D4 | drobne (naprawione) | `css/app.css:1259`, `push-offer.js:70-82` | Prośba, która przyjdzie, *gdy przeglądarka pyta* o zgodę: pasek znika (jeszcze bez `data-answered`), focus z „Włącz” spada na `body`; po zamkniętym pytaniu (`default`) pasek zostaje schowany. Po zgodzie / odmowie wraca z notką — więc nic nie ginie, ale pasek „ucieka” spod palca. | `data-asking` na czas pytania i `:not([data-answered], [data-asking])` w regule. |
| D5 | drobne (produkt; naprawione) | `css/app.css:1259` | Notka „✓ Włączone…” stoi nad kolejką do „✕” albo przeładowania — także całą noc nad prośbami (to świadome: odpowiedź zostaje). Przy okazji `#installHint` czeka do tego „✕”. | Do rozważenia: notka „włączone” znika przy pierwszej prośbie albo po kilku sekundach; „zablokowane” / „błąd” zostają. |
| D6 | drobne (naprawione) | `js/dashboard/settings-rows.js:13` | Własna kopia warunku „przeglądarka umie push” obok nowego `pushSupported()` z `push.js`. | `import { pushSupported } from './push.js'` (moduł bez `#pushSettings` nic nie robi). |
| D7 | drobne (tekst; naprawione) | `messages_pl.properties:425` | „o każdej nowej prośbie **na liście**”, a nagłówek tuż pod paskiem to „Kolejka”. | „…o każdej nowej prośbie w kolejce…” / „…every new request in the queue…”. |

Sprawdzone bez uwag:

- **Wyścigi.** Podwójne „Włącz” — `disabled` synchronicznie przed pierwszym `await`. „✕” w trakcie pytania (Chrome na komputerze
  zostawia stronę klikalną) — pasek schowany i zapamiętany; późniejsza odpowiedź ustawia notkę w schowanej karcie, `focus()` na
  niewidocznym elemencie nic nie robi, subskrypcja i tak powstaje przy zgodzie. Powitanie / „Nowości” zamknięte w trakcie — niemożliwe
  (pod nimi pasek jest niewidoczny, więc „Włącz” nieklikalne). Prośba w trakcie — D4. Dwie karty panelu: w drugiej „Włącz” po zgodzie
  danej w pierwszej daje tę samą subskrypcję jeszcze raz — nieszkodliwe.
- **Brak `localStorage`** (oba dostępy w `try`), **starsze Safari** (bez `PushManager` → brak paska; stara forma
  `requestPermission(callback)` nie wchodzi w grę), **przeglądarka bez push / iPhone w karcie** (brak paska — od T1 naprawdę sprawdzone).
- **CSRF:** `post()` wysyła nagłówek z `csrfHeaders()` (meta tokenu jest na panelu — tak samo `welcome.js`, `news.js`); fetch bez
  sesji: punkt wejścia przekierowałby fetch na `/` (200 po przekierowaniu — `response.ok`), ale POST bez sesji zatrzymuje wcześniej
  filtr CSRF (token w sesji, `HttpSessionCsrfTokenRepository`) z 403 → „błąd”, nie fałszywe „✓ Włączone” (wywnioskowane z
  konfiguracji, nie sprawdzone na żywo).
  **CSP:** moduł ES, bez inline (`csp-*` zielone; mój własny `<style>` w scenariuszu zrzutów CSP zablokowała — działa).
- **Obsługa:** pasek renderowany także jej (`DashboardPageRenderTest`), `PushController` bierze `OAuth2AuthenticationToken` — logowanie
  hasłem też go tworzy (`PasswordLoginController:301`); `SongEvaluationService:294-300` wysyła do właściciela i każdego z obsługi;
  `/dj/settings?party=` przyjmuje obsługę (`settingsPage`: „a person with none of them still has «To urządzenie»”). Link niesie
  `party=${partyCode}` — tę imprezę, którą panel pokazuje.
- **Nic nie wycieka:** w HTML tylko klucz publiczny VAPID (`data-public-key`), prywatny nigdy nie trafia do modelu.
- **Dostępność:** `aria-labelledby`, `aria-label` „Zamknij propozycję powiadomień”, notki `role="status"` z focusem
  (`tabIndex = -1`), focus na `#queueList` po zamknięciu; `[hidden]` kontra `.d-flex` — rząd przycisków chowany `d-none`, notki to `<p>`
  bez klasy `display`; reguły `display: none !important` w `app.css` tylko chowają, nigdy nie pokazują `[hidden]`.
- **Obietnica tekstu:** „każda nowa prośba na liście” = nowy wiersz przyjęty (albo niesprawdzony przy AI w dół), od każdego gościa i z
  kiosku (ta sama ścieżka), do właściciela i obsługi; głos na czekającą prośbę i piosenka dodana przez DJ-a powiadomienia nie dają —
  zgodnie z tekstem („nowa prośba”). „Także gdy panel nie jest na ekranie” — prawda, póki przeglądarka / aplikacja działa w tle
  (`sw.js` pokazuje powiadomienie bez względu na okno).

## Mutacje (czy testy widzą zmianę)

| Mutacja | Wynik |
|---------|-------|
| bez reguły „pod powitaniem / „Nowościami”” (`app.css:1255`) | czerwone `push-offer-after-the-welcome`, `-after-the-news` |
| bez `data-answered` (`push-offer.js:79`) | czerwone `push-offer-turn-on` („the answer stays over a request”) |
| bez `try/catch` wokół `requestPermission` (`push.js`) | czerwone `push-offer-question-fails`, `push-permission-fails` |
| bez reguły pustej kolejki (`app.css:1259`) | czerwone `push-offer-not-over-requests` |
| bez `remember()` przy zamknięciu | czerwone `push-offer-not-now` |
| bez warunku demo w szablonie | czerwony `DemoPageRenderTest` |
| bez reguły „`#installHint` czeka” (`app.css:1256`) | **zielono** → T2; po poprawce czerwone `push-offer-before-the-install-hint` |
| bez warunku zgody `default` / `localStorage` / `pushSupported()` | **zielono** → T1; po poprawce czerwone `push-offer-asked-before` / `-dismissed-before` / `-iphone-tab` |

## Wygląd

Zrzuty własnych scenariuszy z pustą kolejką (tymczasowe, niewersjonowane; 390 / 320 / 1280 px, PL i EN, obsługa, notki „włączone”,
„zablokowane”, „błąd”, powitanie i pasek po jego zamknięciu): pasek wygląda jak karta powitalna (ta sama `s2p-welcome`, ✕ w rogu,
„Włącz” na całą szerokość na telefonie, „Nie, dziękuję” pod nim jako link), na telefonie przyciski ≥ 44 px, bez przewijania w bok, nagłówek
w jednej linii na 320 px (PL i EN). Na 1280 px przyciski 38 px — jak w powitaniu, reguła 44 px dotyczy telefonu. Czcionek runnera
GitHuba (DejaVu / Liberation) nie da się odtworzyć na Windowsie przez fontconfig; zastępczo Verdana (szersza od DejaVu Sans) łamie
nagłówek na dwie linie, ale łamie też zakładki panelu i przewija stronę w bok — to próba zbyt surowa, nie wynik. Miarodajne są
poprzedni przegląd (kontener bez Inter: zielono) i GitHub (`browser-tests.yml` puszcza `push-offer-narrow-phone` na czcionkach runnera).
Audyt `dashboard*` (16 stron × 3 szerokości): bez przewijania w bok i błędów konsoli; małe cele dotyku tylko stare („Szczegóły” 36 px,
„End Party” 42 px, linki harmonogramu) — nic z paska (strony audytu mają prośby, więc pasek na nich i tak schowany).

## Czytelność dla DJ-a

„Powiadomienia o prośbach — To urządzenie da znać o każdej nowej prośbie na liście — także wtedy, gdy panel nie jest na ekranie.”
Jasne, co dostanie i gdzie (to urządzenie), obietnica prawdziwa (wyżej). „Włącz” / „Nie, dziękuję” — uczciwe (pasek nie wraca).
Notki mówią, co dalej, i prowadzą linkiem do przełącznika; jedyna dziura to „zablokowane” w aplikacji (W1) — tam kłódki nie ma.
Kolejność kart nie jest natarczywa: każda czeka, aż poprzednią zamknięto, żadna nie wchodzi nad prośby; na Androidzie nowy DJ
zobaczy po kolei trzy karty (powitanie → powiadomienia → „Panel jako aplikacja”), ale każdą zamyka jedno stuknięcie i żadna nie wraca.
Ton zgodny z `dashboard.welcome.*` / `dashboard.install.*`: bezosobowo albo 2. osoba bez rodzaju („Wyłączysz je w…”), krótko;
`ImpersonalPolishTextsTest` zielony. EN naturalny, nazwy „Party settings” / „This device” zgodne z `settings.title` i
`dashboard.device.title`.

## Co jest dobrze

- Jedna ścieżka włączania (`subscribeThisDevice`) dla paska i przełącznika, zwracająca stan zamiast wyjątku — obie strony mają po
  kilka linii tłumaczenia stanu na notki.
- Stan w `localStorage`, nie na serwerze — trafna decyzja, opisana w komentarzu „dlaczego”; komentarze bez historii.
- „Jedna karta naraz” i „nigdy nad prośbami” zrobione samym CSS (`:has`) — działa po zamknięciu powitania i po odświeżeniu kolejki
  bez żadnego kodu w `welcome.js` / `news.js` / `polling.js`.
- Moduł w stylu `welcome.js` / `install-hint.js` (IIFE, zależności DOM w nagłówku, focus po zamknięciu); escape'y `\uXXXX` w
  properties; końce linii bez zmian (`git ls-files --eol`: kod i properties LF w indeksie, `docs/context/*` CRLF).
- Scenariusze pokrywają każdą odpowiedź przeglądarki i serwera, a reszta zestawu ma pasek odrzucony przed startem modułów.

## Poprawki na tej gałęzi

| # | Zmiana |
|---|--------|
| T1 | `scenarios/push-offer.js`: trzy scenariusze „paska nie ma” nad pustą kolejką (czekają na `#queueEmpty`). Czerwone z usuniętym warunkiem zgody, `localStorage` albo `pushSupported()`; zielone bez mutacji. |
| T2 | Nowy scenariusz `push-offer-before-the-install-hint`. Czerwony z usuniętą regułą `app.css:1256`, zielony z nią. |
| R1 | `push.js` `subscribeThisDevice`: rejestracja service workera startuje w kliknięciu przed pytaniem, po zgodzie tylko się na nią czeka. Stand-in `scenarios/push.js` zapisuje `registeredWhenAsked`; krok w `push-offer-turn-on` — czerwony przed, zielony po. |

Testy przed poprawkami: unit 1664 / 0, przeglądarka 541 / 541 (na Windowsie także `kiosk-full-fits-820x1180`). Po poprawkach: unit
1664 / 0; `push-*`, `welcome-*`, `news-*`, `install-*` 37 / 37; cały zestaw przeglądarkowy 542 / 542; audyt `dashboard*` bez zmian
(stare małe cele, 0 stron z przewijaniem w bok albo błędami).

Zostawione wtedy do decyzji właściciela: W1, D1–D7 — zrobione niżej. Zostaje P9 — próba „Włącz” na Androidzie i w aplikacji na
iPhonie (po R1 rejestracja nie stoi już między zgodą a subskrypcją, ale tylko prawdziwy iPhone to potwierdzi).

## Po decyzji właściciela (2026-12-01: „popraw wszystko co możesz”)

| # | Zmiana |
|---|--------|
| W1 | Nowa notka `denied-app` — w pasku (`dashboard.push.offer.denied.app`) i przy przełączniku w Ustawieniach (`dashboard.push.denied.app`, `settings.html`): w aplikacji z ekranu początkowego na telefonie (`isInstalledApp()` i iPhone / Android — `push.js` `deniedNote()`) „…odblokuj je w ustawieniach telefonu (powiadomienia aplikacji Scan2Play), potem włącz je w …” / „…potem zamknij aplikację i otwórz ją jeszcze raz.”; w przeglądarce i w aplikacji na komputerze zostaje kłódka. Scenariusze `push-offer-blocked-in-the-app` i `push-permission-denied-in-the-app` (stand-in: UA iPhone'a, `navigator.standalone`) — czerwone przed, zielone po; asercja w `DashboardPageRenderTest`. |
| D1 | `06-3`: „Nie, dziękuję”. |
| D2 | Nagłówek `push-offer.js` przepisany: bez 162-znakowej linii i podwójnego „app.css keeps it”, z nowymi regułami (`data-asking`, „✓” znika). |
| D3 | `app.css`: link w notkach w kolorze akcentu (`--s2p-action`, jak `.btn-link`). Krok w `push-offer-turn-on` (kolor linku = kolor „Nie, dziękuję”) — czerwony przed (`rgb(13, 110, 253)`), zielony po. |
| D4 | `data-asking` na czas pytania przeglądarki; reguła pustej kolejki go omija — pasek nie ucieka spod palca, a po zamkniętym pytaniu znów czeka na pustą kolejkę. Scenariusz `push-offer-request-while-asking` (stand-in: `answer = 'wait'`, odpowiedź `answerNow`) — czerwony przed, zielony po. |
| D5 | „✓ Włączone…” znika na dobre przy pierwszej prośbie (`MutationObserver` na `#queueList` — kolejka odświeża wiersze sama; focus przenoszony na kolejkę tylko, jeśli był w karcie — nigdy z pola wyszukiwania). „Zablokowane” / „błąd” zostają, bo każą coś zrobić (krok przeniesiony do `push-offer-blocked`). Kroki w `push-offer-turn-on` — czerwone przed, zielone po. |
| D6 | `settings-rows.js` bierze `pushSupported()` z `push.js`. |
| D7 | „…o każdej nowej prośbie w kolejce…” / „…every new request in the queue…”. |

Przy okazji `hide()` w `push-offer.js` przenosi focus na kolejkę zawsze po „✕” / „Nie, dziękuję” (jak dotąd), a przy zniknięciu
„✓” tylko wtedy, gdy focus był w karcie. Mutacje `data-answered` i reguły pustej kolejki po tych zmianach dalej czerwone
(`push-offer-blocked`, `push-offer-not-over-requests`).

Testy po tych zmianach: unit 1664 / 0 (`ImpersonalPolishTextsTest` z nowymi tekstami zielony); `push-*`, `welcome-*`, `news-*`, `install-*`, `csp-*` 41 / 41; cały zestaw przeglądarkowy 545 / 545; audyt `dashboard*` i `settings*` (28 stron × 3 szerokości) — 0 z przewijaniem w bok albo błędami, małe cele dotyku tylko stare. Zrzuty: notka „zablokowane” w aplikacji (390 px) i „✓ Włączone” — link w kolorze akcentu, układ jak karta powitalna.

## Ocena

- **Kod:** dobry — mały, czytelny, bez błędów logiki; poprawki P1–P10 trafne. Jedno ryzyko kolejności na iPhonie (R1) usunięte.
- **Bezpieczeństwo:** bez uwag — CSRF, CSP bez inline, tylko klucz publiczny w HTML, obsługa przez te same uprawnienia co przełącznik.
- **Spójność i wygląd:** wysoka — karta jak powitanie, konwencje modułów, escape'y, końce linii, dokumenty; testy miały dwie dziury
  (T1, T2), które przepuszczały usunięcie czterech obiecanych reguł — załatane; drobne: dokument `06-3` (D1), kolor linków w notkach (D3).
- **Czytelność dla DJ-a:** jasne, co, gdzie i po co; obietnica prawdziwa; słabe miejsce — notka „zablokowane” w aplikacji odsyła do
  kłódki, której tam nie ma (W1; po decyzji właściciela poprawione — notka odsyła do ustawień telefonu).
