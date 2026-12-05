# Obszar 7 — przeglądarka (JS i szablony)

## Szablony — przegląd całościowy (grep po wszystkich 70 plikach)

### `templates/**/*.html` — XSS i CSP
- OK — sprawdzone grepem: brak `th:utext`, `th:inline`, `[[…]]`/`[(…)]`, atrybutów `on*=`, elementów `<script>` bez `src`
  i `<style>`/`style="…"` na stronach (te są tylko w `templates/email/*`, gdzie CSP nie działa i są potrzebne). Każdy
  `th:href`/`th:src` ze zmienną prowadzi do adresu zbudowanego na serwerze z ustalonym schematem: `trackUrl` =
  `YouTubeSearchLinks.forQuery` (`https://www.youtube.com/results?…` + `URLEncoder`), `instagramUrl`/`facebookUrl`/`tiktokUrl`
  (`SocialLinks` — zawsze `https://www.<serwis>/…`), `tipUrl` (`TipLinks` — `https://` + host z listy), `booking.mailto/tel`
  (`BookingContact`), obrazy QR jako `data:image/png;base64,` z serwera. Atrybuty `data-*` (`th:attr`) są escapowane przez Thymeleaf.

## JavaScript — plik po pliku

### `static/js/song-autocomplete.js`
- **[B][niski] 7-B1 — spóźniona odpowiedź iTunes otwiera listę podpowiedzi po opuszczeniu pola.** `src/main/resources/static/js/song-autocomplete.js:626-637`
  Scenariusz: gość wpisuje „shakira w”, w ciągu ~300 ms + czasu odpowiedzi iTunes przechodzi dalej (blur zamyka listę po 150 ms,
  `closeDropdown`), ale `onInput` czeka jeszcze na `fetchSuggestions` i potem `renderDropdown` dodaje `is-open` — lista wisi pod
  polem, które nie ma fokusu (zamknie ją dopiero klik gdzie indziej). Sprawdza tylko „czy pole mówi to samo”, nie „czy ma fokus”.
  Poprawka: w `onInput` po `await` `if (document.activeElement !== input) return;`. Pewność: prawdopodobne (scenariusz do
  pokazania w teście przeglądarki z opóźnioną odpowiedzią).
- OK poza tym — sprawdzone: wszystko z iTunes idzie przez `escapeHtml` albo `setAttribute`/`input.value` (bez XSS), `fetch` tylko
  do `itunes.apple.com` (zgodne z `connect-src`), limit pamięci podręcznych (50 / 500), wstrzymanie po 403/429, przerwanie starych
  zapytań (`AbortController`), odpowiedź biblioteki DJ-a ograniczona czasem (600 ms) i niewymagana.

### `static/js/dashboard/events.js`, `main.js`, `common.js`
- OK — sprawdzone: kontrakt zdarzeń `s2p:*` (bez `window`), `csrfHeaders` z `<meta>`, `focusSpot` używa `CSS.escape` w selektorze,
  `showPartyActive` odrzuca odpowiedź pollingu wysłaną przed kliknięciem w tym oknie (wyścig „Zakończ” ↔ poll).

### `static/js/dashboard/forms.js`
- OK — sprawdzone: CSRF w nagłówku każdego POST-a, ścieżki porównywane w całości (`pathOf`), przycisk zablokowany do odpowiedzi
  (podwójny klik = jeden POST), `redirect: 'manual'` + `opaqueredirect` jako „przyjęte” — wygasła sesja daje 403 z filtra CSRF
  (token jest w sesji, `HttpSessionCsrfTokenRepository`), więc nie pokazuje fałszywego ✓; `flash` przywraca własny `innerHTML`
  przycisku (nie dane z serwera). „Cofnij” wysyła `id` z atrybutu ustawionego przez skrypt z ukrytego pola formularza.

### `static/js/dashboard/demo.js`
- OK — sprawdzone: przechwytuje `submit` i linki `/dj/…` w fazie capture przed `forms.js`; poza demo nic nie robi. Ochrona demo jest
  i tak po stronie serwera (`/demo/*` nie ma akcji zapisu — obszar 2), skrypt tylko tłumaczy.

### `static/js/dashboard/polling.js`
- OK — sprawdzone: jeden łańcuch pollingu (`polling`/`pollAgain`, bez dublowania timerów), ukryte okno nie pyta, ETag/304,
  odpowiedź bez `#song-list` (portal Wi-Fi) nie trafia do tabeli, `reloadOnce` przez `sessionStorage` (bez pętli przeładowań),
  `innerHTML` tylko z fragmentu Thymeleaf (escapowany na serwerze; skrypty w `innerHTML` się nie wykonują, CSP i tak blokuje inline).

### `static/js/dashboard/tabs.js`
- **[B][niski] 7-B2 — odpowiedź „Historii” przyjść może po kliknięciu „Panel” i przełącza widok z powrotem na historię.** `src/main/resources/static/js/dashboard/tabs.js:129-150`
  Scenariusz: DJ klika „Historia” (wolna sieć), zaraz potem „Panel” — `activeList` jest jeszcze `'queue'`, więc „Panel” nic nie
  zmienia; gdy przychodzi odpowiedź, `then` ukrywa kolejkę i podświetla „Historia”, choć DJ wybrał „Panel”. Dwa szybkie kliknięcia
  „Historia” pobierają ją dwa razy (bez szkody). Poprawka: licznik żądań jak `historyRequest` w `reloadHistory` — kliknięcie „Panel”
  go zwiększa, a stara odpowiedź jest odrzucana. Pewność: potwierdzone (z kodu; scenariusz przeglądarki z opóźnionym fragmentem).

### `static/js/dashboard/list-tools.js`
- OK — sprawdzone: wszystko przez atrybuty/`textContent`, sortowanie wyciąga wartości raz (O(N log N), jeden reflow), stan po
  pollingu przywracany, `sessionStorage` w `try`, adresy historii budowane z `encodeURIComponent`.

### `static/js/dashboard/cards.js`
- OK — sprawdzone: tylko klasy i `aria-expanded`; zbiory otwartych kart czyszczone z id, których już nie ma (bez wzrostu pamięci).

### `static/js/dashboard/cards-in-place.js`
- OK — sprawdzone: odpowiedź bez karty (strona logowania, portal Wi-Fi) nie trafia na stronę; `<template>` nie wykonuje skryptów;
  CSRF w nagłówku; przycisk zablokowany do odpowiedzi. Selektory `'#' + sender.id` / `card.id` bez `CSS.escape` — id pochodzą z
  szablonu, nie od użytkownika (bez ryzyka).

### `static/js/dashboard/queue-keys.js`
- **[B][niski] 7-B3 — po odrzuconym „Zagrane”/„Pomiń” z klawiatury (Enter / S) wiersz nie reaguje już na klawisze, dopóki kolejka się nie zmieni.** `src/main/resources/static/js/dashboard/queue-keys.js:127-132`
  Scenariusz: DJ naciska Enter, POST wraca 403/5xx albo brak sieci (`forms.js` pokazuje ✗) — wiersz ma już `data-key-sent`; polling
  dostaje 304 (kolejka bez zmian), więc wiersz nie jest podmieniany i kolejne Enter/S na nim nic nie robią (bez komunikatu). Myszą
  działa. Poprawka: zdejmować `data-key-sent` po odpowiedzi odmownej (np. `forms.js` emituje zdarzenie z formularzem) albo po
  kilku sekundach. Pewność: potwierdzone (z kodu).
- Poza tym OK — sprawdzone: klawisze nie działają przy pisaniu, w oknie modalnym, z Alt; Enter na przycisku/linku jest jego;
  kopiowanie przez `textContent`/`value`.

### `static/js/dashboard/add-song.js`, `settings-page.js`, `settings-rows.js`, `settings-toggle.js`, `schedule.js`, `install-hint.js`, `install.js`, `welcome.js`, `news.js`
- OK — sprawdzone: tylko `textContent`/klasy/`hidden`; POST-y z CSRF (`welcome-dismiss`, `news-dismiss` z `keepalive`, `news-emails`
  sprawdza `response.ok`); `localStorage`/`sessionStorage` w `try`; `schedule.js` bierze dziś/jutro z serwera (strefa polska, nie
  zegar urządzenia).

### `static/js/dashboard/push.js`, `push-offer.js`
- OK — sprawdzone: zgoda pytana w geście kliknięcia, subskrypcja z kluczem serwera, przy zmianie klucza stara odpięta, błąd po
  `subscribe` odpina subskrypcję (nic nie zostaje w połowie), CSRF w JSON-owych POST-ach; `push-offer` obserwuje tylko `#queueList` i
  rozłącza `MutationObserver` po pierwszej prośbie. Walidacja `endpoint` subskrypcji (SSRF) jest po stronie serwera — obszar 6.

### `static/js/dashboard/plan-card.js`
- OK — sprawdzone: odhaczenia w `localStorage` po kluczu zdarzenia, filtrowane do stringów; czas odliczany do `data-at` z serwera
  (strefa polska), wszystko przez `textContent`; zmiana wersji planu tylko pokazuje „Odśwież”.

### `static/js/dashboard/library.js`
- OK — sprawdzone: plik ograniczony `data-max-bytes` przed odczytem, wysyłany jako ciało z CSRF w nagłówku; nazwy playlist z XML-a
  idą przez `new Option(...)` (tekst, nie HTML); zdanie serwera tylko z `text/plain` (strona proxy nie trafia do karty); karta po
  zapisie z `DOMParser` (bez wykonania skryptów). „Usuń bibliotekę” pyta przez `data-confirm` w `dj-nav.js` (capture przed tym
  listenerem). Drobne: `unescapeXml` z encją spoza zakresu (`&#x110000;`) rzuca `RangeError` → lista playlist się nie pojawia, bez
  komunikatu (tylko uszkodzony plik; nie liczę jako uwagi).

### `static/js/dashboard/logo.js`
- OK — sprawdzone: tylko PNG/JPEG/WebP (SVG odrzucany), rozmiar przed odczytem, wysyłany PNG z canvas (serwer i tak sprawdza),
  `bitmap.close()` w `finally`, próbka do 1024 px (szybkie na telefonie).

### `static/js/dashboard/play-history.js`
- OK — sprawdzone: nazwy urządzeń i teksty przez `textContent`; odpowiedzi starsze niż ostatnie pytanie odrzucane (`asked`);
  odliczanie kodu kończy się po jego ważności; odświeżanie co minutę tylko przy widocznej stronie i sparowanym komputerze;
  przełączniki wracają do stanu serwera po odmowie.

### `static/js/dj-nav.js`
- OK — sprawdzone: `data-confirm` w fazie capture (przed `forms.js`, `library.js`, `logo.js`), schowek z awaryjną ścieżką, opinia
  (`/dj/feedback`) z CSRF i `textContent` w toaście.

### `static/js/guest-party.js`
- OK — sprawdzone: listy i głosy to fragmenty Thymeleaf (nazwy piosenek gości escapowane przez `th:text`), odpowiedź po
  przekierowaniu (sesja wygasła) odrzucana, przycisk 👍 zablokowany do odpowiedzi (podwójny tap = jeden głos), CSRF w ukrytym polu
  formularza (`FormData`), selektory z `CSS.escape`/liczbowym id; odświeżanie tylko przy powrocie na stronę (bez timera — gorąca
  ścieżka strony gościa nie mnoży zapytań), z progiem 5 s.

### `static/js/kiosk.js`
- **[S][niski] 7-S1 — sekretny adres kiosku `/k/{token}` trafia do historii przeglądarki tabletu przy każdym „Następny gość”.** `src/main/resources/static/js/kiosk.js:44-46, 81-92`
  Scenariusz: `history.replaceState` podmienia tylko wpis bieżącej karty (pasek adresu pokazuje `/k`), ale każde `backHome()` robi
  `location.replace(home)` z tokenem — nawigacja zapisuje `/k/{token}` w globalnej historii (lista „Historia”, podpowiedzi paska
  adresu po wpisaniu „scan2…”). Gość przy tablecie bez Guided Access / przypięcia ekranu może z historii skopiować link i używać
  kiosku z domu (z limitami kiosku). Token jest też w `data-kiosk-url` i `action` formularzy (widoczne tylko w narzędziach).
  Poprawka: `backHome` na adres publiczny `/k` (otwiera ten sam kiosk ciasteczkiem `S2P_KIOSK`) — token potrzebny tylko przy
  pierwszym otwarciu. Pewność: prawdopodobne (zachowanie historii zależy od przeglądarki; sprawdzić w Chrome na Androidzie:
  `chrome://history` po dwóch turach).
- Poza tym OK — sprawdzone: nigdy `reload()` po POST, każde `fetch` z limitem czasu, lista nie podmieniana pod palcem ani w trakcie
  👍, CSRF w `FormData` formularzy.

### `static/js/tv.js`
- OK — sprawdzone: podmiana tylko odpowiedzi zaczynającej się od `<section id="tvList"` i różnej od poprzedniej, co 10 s, Wake Lock
  ponawiany po powrocie strony.

### `static/js/guest-poll.js`, `static/js/guest-bingo.js`
- OK — sprawdzone: fragmenty serwera w `<template>`, sprawdzany id korzenia (`guestPoll` / `guestBingo`), przyciski zablokowane do
  odpowiedzi, wygasły formularz → przeładowanie strony GET (bez ponownego POST-a), odświeżanie bez timera z progiem 5 s, karta
  pobrana przed „⇄ Wymień” nie nadpisuje jego odpowiedzi (`swaps`).

### `static/js/polls.js`, `static/js/bingo.js` (strony DJ-a)
- OK — sprawdzone: polling co 3 s / 4 s tylko przy widocznej stronie, zatrzymany po przekierowaniu (koniec sesji), podmiana tylko
  przy zmianie; artyści z biblioteki wstawiani do `textarea.value` (bez HTML); selektor fokusu po `cell` = indeks pola (liczba).

### `static/js/qr-print.js`
- OK — sprawdzone: teksty DJ-a do podglądu przez `textContent` (z `typeset` na węzłach tekstowych), kolory tylko po walidacji
  `#rrggbb` (`rgb()`), style przez CSSOM (dozwolone przez CSP), zapis z CSRF w nagłówku i `redirect: 'manual'` (sukces = 204),
  pętle dopasowania czcionki ograniczone (krok 0,5 pt do minimum), `beforeunload` tylko przy niezapisanych zmianach. Selektory z
  wartością (`option[value="…"]`, `input[value="…"]`) dostają wartości enumów z szablonu lub zapisane tym samym skryptem.

### `static/js/qr-social.js`, `static/js/summary-social.js`, `static/js/summary.js`
- OK — sprawdzone: obraz rysowany na canvas lokalnie (nic nie wysyła), pobranie przez `blob:` z `revokeObjectURL`, teksty z DOM-u
  (już escapowane). `summary.js` — `evening.form.submit()` to GET wyboru wieczoru.

### `static/js/wishes-list.js`, `static/js/staff.js`, `static/js/plan-form.js`, `static/js/folds.js`, `static/js/scroll-restore.js`, `static/js/song-list-count.js`, `static/js/guide-pictures.js`
- OK — sprawdzone: `sessionStorage` w `try` i walidowane (`Array.isArray`, `typeof`), `folds.js` łapie zły `%`-kod w `#`,
  `plan-form.js` limit wierszy (`data-plan-max`) i unikalne id klonów, `staff.js` tylko podpowiada (serwer decyduje,
  `StaffRole.of`), `song-list-count.js` liczy jak `SongList.tidy`, `guide-pictures.js` bierze `src` z `href` szablonu.

### `static/js/guide-nav.js`
- **[B][niski] 7-B4 — adres przewodnika z błędnym kodem `%` w kotwicy wyłącza pasek skoków (wyjątek przy ładowaniu).** `src/main/resources/static/js/guide-nav.js:96-109`
  Scenariusz: `/jak-to-dziala#%zz` (link przepisany ręcznie, ucięty w komunikatorze) → `decodeURIComponent` rzuca `URIError` w
  `openTo()` na końcu IIFE → `mark()` i `edges()` się nie wykonują; to samo przy `hashchange`. Pasek nie podświetla sekcji, aż do
  przewinięcia (listener `scroll` jest już podpięty, więc po przewinięciu wraca) — skutek drobny. `folds.js:160-164` robi to samo
  w `try`. Poprawka: `try { … } catch (e) { return; }` jak w `folds.js`. Pewność: potwierdzone (z kodu).

### `static/sw.js`, `static/manifest.webmanifest`
- OK — sprawdzone: service worker bez `fetch`/cache (strony działają jak bez niego), zakres `/dj/`, treść powiadomienia tylko z
  zaszyfrowanego push serwera, `notificationclick` składa adres względem własnego `origin` i przełącza tylko okna `/dj/`;
  `sw.js` i manifest publiczne (`SecurityConfig`). Skrypty `/js/**` i `/css/**` wersjonowane SHA commita (`fixed` strategy) — moduły
  ES importowane względnie dziedziczą prefiks wersji, więc po wdrożeniu nie mieszają się stare i nowe pliki.

## Szablony — grupami

### Strony gościa: `index.html`, `result.html`, `party_ended.html`, `wish.html`, `kiosk.html`, `tv.html`, `host.html`, `host-plan.html`, `fragments/guest-*.html`
- OK — sprawdzone grepem i wyrywkowo: dane gości i DJ-a tylko przez `th:text` / `th:attr` (escapowane); formularze POST przez
  `th:action` (token CSRF dodaje Thymeleaf); linki zewnętrzne `target="_blank" rel="noopener noreferrer nofollow"`; strona gospodarzy
  (`fragments/event-plan.html`) celowo bez tokenu (zapis po sekrecie linku `/h/e/…`, wyjątek CSRF w `SecurityConfig` — decyzja
  opisana w komentarzu szablonu, ocena wyjątku: obszar 1/2).

### Strony DJ-a: `dashboard.html`, `settings.html`, `history.html`, `staff.html`, `bingo.html`, `polls.html`, `wishes.html`, `event-plan.html`, `event-plan-print.html`, `summary.html`, `qr-print.html`, `stats-report.html`, `stats-news.html`, `join.html`, `no-panel.html`, `fragments/staff-role.html`, `fragments/components.html`, `fragments/poll-form.html`, `fragments/bingo-live.html`
- OK — sprawdzone: `<meta name="_csrf">` na stronach z `fetch`; formularze bez `th:action` (`history.html:92,199`,
  `components.html:343,352`, `event-plan.html` przez `djFields`) mają token wstawiony ręcznie; brak skryptów inline i `on*`.
- **[J][niski] 7-J1 — komentarz w `settings.html` przypisuje „✓ / ✗” karty „Godziny imprezy” skryptowi `schedule.js`, a robi to `cards-in-place.js`.** `src/main/resources/templates/settings.html:112`
  Scenariusz: czytelnik szuka obsługi przycisku w `schedule.js` (który tylko wypełnia pola dnia/godziny). Poprawka: „(cards-in-place.js)”.
  Pewność: potwierdzone.

### Strony publiczne i błędów: `landing.html`, `for-whom.html`, `guide*.html`, `pro*.html`, `privacy*.html`, `terms*.html`, `login.html`, `register.html`, `password-forgot.html`, `password-reset.html`, `account-confirm.html`, `account-notice.html`, `error.html`, `email-stop*.html`
- OK — sprawdzone: `error.html` nie pokazuje wyjątku ani śladu stosu (tylko `status`), „Spróbuj ponownie” bez open redirect
  (`//…` i `\` odrzucane — znane: `review-2026-10-14.md`); `email-stop.html` POST bez tokenu — endpoint wyjęty z CSRF celowo
  (jednorazowy token w adresie, `SecurityConfig:234`).

### E-maile: `templates/email/*.html`
- OK — sprawdzone: style inline tylko tu (CSP nie dotyczy poczty), dane przez `th:text`, linki z serwera (`siteUrl`, `link`,
  `stopUrl`), brak `th:utext`.

## Podsumowanie obszaru

**Uwagi: 6, wszystkie niskiej wagi.** S: 1 (niska), B: 4 (niskie), W: 0, J: 1 (niska). Wysokich i średnich brak.

Stan ogólny: warstwa przeglądarki jest w dobrym stanie pod kątem bezpieczeństwa. Szablony nie mają `th:utext`, `th:inline`,
skryptów inline ani `on*`; CSP (`script-src 'self'`, wymuszone na produkcji od 2026-10-15) nie ma wyjątków do obchodzenia.
Każdy `innerHTML` w JS dostaje albo fragment Thymeleaf (escapowany na serwerze), albo tekst z iTunes przepuszczony przez
`escapeHtml`. Każdy POST z `fetch` ma CSRF w nagłówku albo w ukrytym polu, a odpowiedź strony logowania czy portalu Wi-Fi nigdy
nie trafia do DOM. Na gorących ścieżkach jest oszczędnie: strona gościa nie ma timera, panel pyta co 3 s z ETag/304 i nie pyta,
gdy jest ukryty, TV i kiosk co 10 s.

Najważniejsze:
1. **7-S1** — sekretny link kiosku `/k/{token}` zapisuje się w historii przeglądarki tabletu przy każdym „Następny gość”
   (`kiosk.js` `backHome` → `location.replace(home)`). Gość może go stamtąd przepisać. Poprawka: wracać przez publiczne `/k`
   (ciasteczko).
2. **7-B2** — w `tabs.js` odpowiedź „Historii”, która przyjdzie po kliknięciu „Panel”, przełącza widok z powrotem na historię.
3. **7-B3** — w `queue-keys.js` po odrzuconym Enter/S (`data-key-sent`) wiersz przestaje reagować na klawisze, dopóki kolejka się
   nie zmieni (304 nie podmienia wierszy).
4. **7-B1** — w `song-autocomplete.js` spóźniona odpowiedź iTunes otwiera listę podpowiedzi pod polem, które nie ma już fokusu.
5. **7-B4** — w `guide-nav.js` `decodeURIComponent` bez `try` przy złym `%` w kotwicy zatrzymuje skrypt przy ładowaniu.
6. **7-J1** — komentarz w `settings.html:112` wskazuje `schedule.js` zamiast `cards-in-place.js`.

Czego nie sprawdziłem: nie uruchamiałem testów przeglądarki ani audytu stron (zakaz uruchamiania w tym przeglądzie), więc
7-B1 i 7-S1 są „prawdopodobne”, a nie pokazane. Szablonów (≈750 KB) nie czytałem linia po linii: sprawdziłem je grepem pod kątem
wszystkich wzorców XSS, CSP i CSRF oraz przeczytałem wybrane formularze i fragmenty. Dostępności nie oceniałem poza miejscami,
gdzie psuje działanie. Strony serwera, które JS woła (walidacja `endpoint` push — SSRF, wyjątki CSRF `/h/e/…` i `/email/stop/*`,
autoryzacja `/dj/devices*`), należą do obszarów 1, 2 i 6.

## Poprawione (2026-12-05)

Tylko `static/js/**`, komentarz w `settings.html` i `src/test/browser/**`. Każdy nowy scenariusz był najpierw czerwony na
niepoprawionym skrypcie (z właściwego powodu), potem zielony.

- **7-S1** → `kiosk.js` `backHome`: droga powrotna to publiczne `/k` (`data-kiosk-public`, ciasteczko `S2P_KIOSK`), nie
  `/k/{token}`; dopiero gdy `/k` odpowie 404 (ciasteczko zgubione, link zrobiony od nowa) — pytanie i wczytanie `/k/{token}` (ta
  strona zostawia ciasteczko z powrotem albo mówi, że link jest nowy). Serwer bez zmian: `KioskController.kioskByCookie` (`GET /k`)
  otwiera ten sam kiosk po ciasteczku (ścieżka `/k`, `HttpOnly`, 90 dni), bez ciasteczka 404. Formularze (`/k/{token}/request`,
  `/next`, `/vote`, lista) nadal po tokenie — to POST-y / `fetch`, nie wpisy historii. Stand-in (`server.py`): `GET /k` i stan
  `kioskCookie`. → scenariusz `kiosk-cookie-lost-goes-by-token` (nowy) oraz oczekiwania `['/k', 'replace']` / `GET /k` w
  istniejących `kiosk-*` (`kiosk-answer-then-next-guest`, `kiosk-untouched-waits` itd. — czerwone przed poprawką: ładowały
  `/k/{token}`), `kiosk-hides-its-secret` sprawdza `data-kiosk-public`. Do dopisania przez właściciela Javy: javadoc
  `KioskController` („kiosk.js's way back still go by the token”) i komentarz `kiosk.html` przy `data-kiosk-url` są teraz
  nieaktualne (token — tylko gdy ciasteczka brak).
- **7-B1** → `song-autocomplete.js` `onInput`: po `await fetchSuggestions` `if (document.activeElement !== input) return;`. →
  `song-suggestions-late-answer-after-blur`.
- **7-B2** → `dashboard/tabs.js`: licznik kliknięć `tabClick` — „Panel” i „Historia” go zwiększają, odpowiedź „Historii” (i jej
  błąd) z kliknięcia, po którym było następne, jest odrzucana. → `tabs-late-history-after-panel` (opóźniony fragment 1,5 s).
- **7-B3** → `forms.js` `refused()` emituje nowe zdarzenie `EVENTS.FORM_REFUSED` (`events.js`, `{ form }`), `queue-keys.js` zdejmuje
  wtedy `data-key-sent` z wiersza formularza — po ✗ Enter/S wysyła jeszcze raz; po przyjęciu nadal raz. → `queue-keys-after-refused`.
- **7-B4** → `guide-nav.js` `openTo()`: `decodeURIComponent` w `try` (jak `folds.js`); zły `%` = brak miejsca do otwarcia, `mark()`
  i `edges()` się wykonują. → `guide-nav-bad-hash` (`#%zz` przy wejściu, potem `#%zy` i dobry `#guidePicture4`).
- **7-J1** → `settings.html:112`: „(schedule.js)” → „(cards-in-place.js)”. Bez scenariusza (komentarz).
