# Przegląd 2026-12-01 — „Powiadomienia o prośbach” nad kolejką (push-offer)

Zakres: `git diff origin/main...origin/claude/ecstatic-cannon-6bj95a` (`0a2ca57` „Offer request notifications above the dashboard
queue”, `23ddb4c` „Push offer: keep it out of the other browser scenarios, a plain heading”), PR-y
[Adas553/scan2play#333](https://github.com/Adas553/scan2play/pull/333) (do `main`) i
[Adas553/scan2play#334](https://github.com/Adas553/scan2play/pull/334) (do `dev`). Sprawdzone z opisem autora punkt po punkcie;
testy w kopii repo (`tools/check.py`), zrzuty `tools/page_audit.py --shots` (320 / 390 / 1280 px), scenariusze w headless Chrome
kontenera (Chromium 1243), także bez czcionki Inter (CLAUDE.md, „Mind” (4)).

## Wynik w skrócie

Zmiana robi to, co mówi opis: pasek pokazuje się tylko przy `pushSupported()`, `Notification.permission === 'default'` i bez
`scan2play.pushOfferDismissed`; „Włącz” idzie przez wspólne `subscribeThisDevice`; zamknięte pytanie przeglądarki zostawia pasek;
szablon renderuje go tylko z kluczem VAPID, nigdy obok „Pierwszy raz?” / „Nowości” ani w demo, obsłudze też. Przełącznik w
„Ustawieniach imprezy” zachowuje się jak przedtem (pytanie o zgodę wciąż pierwsze w kliknięciu — `requestPermission` przed pierwszym
`await`). Dwa realne problemy (P1 — przycisk mógł zostać wyłączony na zawsze, P2 — focus ginął po odpowiedzi) — **naprawione na tej
gałęzi**, każdy ze scenariuszem widzianym najpierw na czerwono. Po decyzji właściciela naprawione też P3–P8 i P10 (sekcja na końcu).

Testy po poprawkach: unit 1664 / 0; scenariusze `push-*`, `welcome-*`, `news-*`, `install-*`, `dashboard-heading-*` 34 / 34; cały
zestaw przeglądarkowy 537 / 538 (nie przechodzi tylko `kiosk-full-fits-820x1180`, jak na `main`); bez Inter w fontconfig
(czcionki runnera GitHuba) `push-offer-narrow-phone`, `push-offer-turn-on`, `welcome-card-one-line-*`, `dashboard-heading-one-row`
zielone — nagłówek paska w jednej linii na 320 px; audyt `dashboard*` 16 stron × 3 szerokości: bez przewijania w bok i błędów
konsoli, małe cele dotyku tylko stare („Szczegóły” 36 px, linki harmonogramu) — żaden z paska.

## Uwagi

| # | Waga | Gdzie | Co | Propozycja |
|---|------|-------|----|------------|
| P1 | **błąd** (naprawiony) | `js/dashboard/push.js:68-75`, `js/dashboard/push-offer.js:59-61` | `subscribeThisDevice` odrzucało obietnicę, gdy `Notification.requestPermission()` się nie udało (wyjątek przeglądarki) — `push-offer.js` ma tylko `.then`, więc „Włącz” zostawał `disabled` na zawsze, bez komunikatu (w konsoli „unhandled rejection”). To samo dla klucza, którego `keyBytes` nie umie zdekodować (wyjątek synchronicznie w kliknięciu, po `on.disabled = true`). W Ustawieniach przełącznik zostawał wtedy „włączony”, choć nic nie zasubskrybowano (było tak i przed refaktorem). | `subscribeThisDevice` nigdy nie odrzuca (`requestPermission` w `try` → `'error'`); `keyBytes` liczone raz przy starcie — zły klucz: paska nie ma. Scenariusze `push-offer-question-fails` i `push-permission-fails` (stand-in `answer: 'throw'`). |
| P2 | **ważne** (naprawione) | `js/dashboard/push-offer.js:30-34, 68-69` | Po odpowiedzi „Włącz” znika razem z `[data-push-offer-ways]` (`d-none`), a focus zostaje na niewidocznym przycisku → `document.body`. Czytnik ekranu nie musi też ogłosić notki: `role="status"` jest na elemencie, który dopiero przestaje być `hidden`. | Notka dostaje `tabIndex = -1` i focus (czytnik ją przeczyta, Tab idzie dalej od karty). Krok w `push-offer-turn-on`. |
| P3 | ważne (decyzja właściciela, tekst) | `messages*.properties` `dashboard.push.denied` w pasku, `push-offer.js:21` | Po „zablokowane” notka każe odblokować w przeglądarce i odświeżyć. Po odblokowaniu (Chrome: „Zezwalaj”) zgoda jest `granted`, ale subskrypcji nie ma — pasek już się nie pokaże (zgoda ≠ `default`), więc DJ, który zrobił, co kazano, **nie dostaje powiadomień** i nic mu tego nie mówi. | Dla paska osobny tekst: „…odblokuj je w ustawieniach przeglądarki, potem włącz w „Ustawieniach imprezy”, w karcie „To urządzenie”.” Albo (zachowanie) pokazywać pasek także przy `granted` bez subskrypcji — wtedy „Włącz” bez pytania. |
| P4 | ważne (decyzja produktowa) | `templates/dashboard.html:291` | Pasek stoi nad kolejką także w trakcie imprezy (obsługa na telefonie, DJ na nowym urządzeniu): na 390 px ok. 230 px z 844, pierwsza prośba zjeżdża pod pół ekranu (zrzut `dashboard-390`). Jedno „Nie teraz” go usuwa, ale w złym momencie to przeszkadza. | Do wyboru: pokazywać tylko, gdy kolejka jest pusta (jak „Panel jako aplikacja”), albo przy niezamkniętej imprezie wersja jednolinijkowa. |
| P5 | drobne (tekst) | `messages_pl.properties:427` `dashboard.push.offer.later` | „Nie teraz” obiecuje „później”, a pasek nie wraca na tym urządzeniu nigdy (tak samo jak `install.hint.later` — spójne, ale mylące). | Zostawić z dopiskiem w notce „Włączysz je zawsze w „Ustawieniach imprezy”…” albo „Nie, dziękuję”. |
| P6 | drobne (tekst) | `messages_pl.properties:428` `dashboard.push.offer.close` | `aria-label` ✕ to samo „Zamknij” — powitanie ma „Zamknij powitanie”. | „Zamknij propozycję powiadomień” / „Close the offer of notifications”. |
| P7 | drobne (tekst) | `messages*.properties` `dashboard.push.offer.done` / `.error` | Notki odsyłają do „Ustawień imprezy”, karta „To urządzenie”, słowami — obok jest gotowy wzór linku (`installHintGo`: `/dj/settings?party=…#deviceCard`). | Link w notce zamiast samej nazwy (zmiana szablonu i tekstu). |
| P8 | drobne | `messages.properties:426` | EN „isn't” z prostym apostrofem; w pliku przeważa `’` (9 : 3), `dashboard.push.denied` też. | `isn’t`. |
| P9 | drobne (do sprawdzenia na iPhonie) | `js/dashboard/push.js:78` | Między zgodą a `pushManager.subscribe` jest teraz `register` + `ready` (wcześniej rejestracja była gotowa przed kliknięciem). Safari wymaga gestu do pytania o zgodę — ono wciąż jest pierwsze — a przy zgodzie `granted` `subscribe` gestu nie potrzebuje; w Chrome bez znaczenia. | Próba „Włącz” w pasku w aplikacji na iPhonie (już na liście w `SESSION_HANDOFF.md`). |
| P10 | drobne (testy) | `DashboardPageRenderTest.java` (nowy test) | Test sprawdza powitanie, „Nowości” i obsługę, ale nie demo ani brak klucza VAPID, choć komentarz i dokument to obiecują. | Dwa `doesNotContain("id=\"pushOffer\"")`: `renderDemo…` i model z `pushPublicKey = null`. |
| P11 | drobne | `push.js` (stara wersja `Notification.requestPermission(callback)`) | Starsze Safari zwraca `undefined` i woła callback — ale takie Safari nie ma `PushManager`, więc `pushSupported()` jest fałszem i pasek się nie pokaże. Nic do zrobienia. | — |

Sprawdzone bez uwag: podwójne kliknięcie „Włącz” (`disabled` synchronicznie przed `requestPermission`); `localStorage` zablokowany
(pasek się pokazuje, „Nie teraz” chowa go na tę stronę, `try/catch` przy obu dostępach); CSP (moduł ES, bez inline — `csp-*` zielone);
`[hidden]` kontra `.d-flex` (rzędy przycisków chowane `d-none`, notki — `<p>` bez klasy `display` — atrybutem); warunki Thymeleaf
(`welcome` / `news` z kontrolera tylko dla właściciela, `demo` z `DemoController`, `pushPublicKey` z `PushNotificationService`);
`#installHint` czeka przez `:has(#pushOffer:not([hidden]))` i wraca po zamknięciu paska; obsługa ma kartę „To urządzenie” w
„Ustawieniach imprezy” (`DjDashboardController.settingsPage`), więc notki odsyłają ją w dobre miejsce; obietnica „o każdej nowej
prośbie na liście — także gdy panel nie jest na ekranie” jest prawdziwa (`SongEvaluationService:294-300`: nowa przyjęta prośba →
właściciel i cała obsługa; `sw.js` pokazuje powiadomienie bez względu na otwarte okno). Głos na prośbę już czekającą nie jest nową
prośbą i powiadomienia nie daje — zgodnie z tekstem.

## Co jest dobrze

- Wspólne `subscribeThisDevice` zamiast kopii — jedna ścieżka zgody, subskrypcji i sprzątania po błędzie serwera dla obu miejsc;
  wynik jako napis stanu, który obie strony tłumaczą na swoje notki.
- Decyzja „per urządzenie w `localStorage`, nie na serwerze” trafna i opisana w komentarzu modułu, który mówi „dlaczego”, bez historii.
- Jedna karta naraz (powitanie, „Nowości”, „Panel jako aplikacja”) i przycisk w obrysie — „Drukuj” zostaje jedyną akcją widoku.
- Styl modułu jak `welcome.js` / `install-hint.js`: IIFE, zależności DOM w nagłówku, focus na kolejce po zamknięciu.
- Scenariusze obejmują każdą gałąź (włączone, zablokowane, zamknięte pytanie, odmowa serwera, 320 px, trzy przypadki „nie pokazuj”),
  a pozostałe scenariusze odrzucają pasek przed startem modułów — nie przesuwa im układów.
- Teksty PL bezosobowe / w 2. osobie bez rodzaju (`ImpersonalPolishTextsTest` zielony), `\uXXXX` w properties, końce linii bez zmian
  (`git ls-files --eol`: LF w kodzie i properties, CRLF w `docs/context/*`).
- Na zrzutach pasek wygląda jak karta powitalna (ta sama klasa `s2p-welcome`, ten sam układ przycisków na telefonie), nagłówek w
  jednej linii na 320 px.

## Poprawki na tej gałęzi

| # | Zmiana |
|---|--------|
| P1 | `push.js`: `subscribeThisDevice` łapie wyjątek `requestPermission` → `'error'` (nigdy nie odrzuca); `push-offer.js`: klucz dekodowany przy starcie, zły — paska nie ma. Stand-in `scenarios/push.js`: `answer: 'throw'`. Scenariusze `push-offer-question-fails` (pasek: notka błędu, nic nie wysłane) i `push-permission-fails` (Ustawienia: przełącznik wraca na „wyłączony” z notką błędu) — czerwone przed poprawką („TIMEOUT … unhandled rejection”, przełącznik został włączony), zielone po. |
| P2 | `push-offer.js`: widoczna notka dostaje focus (`tabIndex = -1`). Krok „the focus on the note” w `push-offer-turn-on` — czerwony przed, zielony po. |

Nie zrobione wtedy (do decyzji właściciela): P3–P8, P9 (próba na iPhonie), P10.

## Po decyzji właściciela (2026-12-01: „napraw P3 i P4 jak proponujesz i drobne też”)

| # | Zmiana |
|---|--------|
| P3 | Pasek ma własny tekst „zablokowane” (`dashboard.push.offer.denied`): „…odblokuj je w ustawieniach przeglądarki (kłódka przy adresie), potem włącz je w „Ustawieniach imprezy”, w karcie „To urządzenie”.” Kroki w `push-offer-blocked` (czerwone przed). |
| P4 | `app.css`: pasek czeka na pustą kolejkę, jak „Panel jako aplikacja” — nigdy nad prośbami; odpowiedź po „Włącz” (`data-answered`) zostaje, choćby przyszła prośba. Scenariusz `push-offer-not-over-requests` (czerwony przed) i krok w `push-offer-turn-on`. |
| P5 | „Nie teraz” → „Nie, dziękuję” / „No, thanks” (pasek nie wraca). |
| P6 | `aria-label` ✕: „Zamknij propozycję powiadomień” / „Close the offer of notifications”. |
| P7 | Każda z trzech notek kończy się linkiem do karty (`/dj/settings?party=…#deviceCard`, tekst `dashboard.push.offer.where`), jak `email.stopped.again` + `email.stopped.settings`. Kroki w `push-offer-turn-on` / `-blocked`, asercje w `DashboardPageRenderTest`. |
| P8 | EN `isn\u2019t`. |
| P10 | `DashboardPageRenderTest`: bez kluczy VAPID — brak paska; `DemoPageRenderTest`: demo z kluczami na serwerze — brak paska. |

Testy po tych zmianach: unit 1664 / 0; przeglądarka 538 / 539 (tylko `kiosk-full-fits-820x1180`, jak na `main`); audyt `dashboard*`
bez zmian (stare małe cele, nic z paska); bez Inter `push-offer-narrow-phone` / `-turn-on` / `-blocked` zielone.

Zostaje: P9 — próba „Włącz” w aplikacji na iPhonie i na Androidzie.

## Po pierwszym spojrzeniu właściciela (2026-12-01)

Na dev: po ✕ na „Pierwszy raz?” pasek pojawiał się dopiero po odświeżeniu — szablon go nie renderował obok powitania (`welcome != true`
w `th:if`), a DJ rzadko przeładowuje panel (kolejka odświeża się sama). Teraz jak „Panel jako aplikacja”: renderowany także pod
powitaniem i „Nowościami”, `app.css` chowa go, póki one są (`:has(:is(#welcomeCard, #newsCard):not([hidden]))`), i pokazuje w chwili
ich zamknięcia — jedna karta naraz zostaje. Scenariusze `push-offer-after-the-welcome` i `push-offer-after-the-news` (czerwone przed),
`DashboardPageRenderTest` — pasek pod kartą, nie zamiast niej.

## Ocena

- **Kod:** dobry, mały i czytelny; jedyny realny błąd (P1, przycisk wyłączony na zawsze przy wyjątku przeglądarki) i luka dostępności
  (P2) naprawione; refaktor `push.js` nie zmienił zachowania przełącznika.
- **Spójność z projektem:** wysoka — konwencje modułów ES, komentarze „dlaczego”, escape'y, końce linii, dokumenty `05-1c` / `06-3`
  i scenariusze zgodne z `CLAUDE.md`; brakuje tylko dwóch asercji w teście szablonu (P10).
- **Czytelność dla DJ-a:** jasne, co dostanie i na którym urządzeniu, obietnica prawdziwa; słabe miejsca: ścieżka po „zablokowane”
  (P3 — po odblokowaniu DJ zostaje bez powiadomień) i pasek nad kolejką w trakcie imprezy (P4).
