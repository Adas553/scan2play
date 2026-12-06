# Obszar 2 — strony gościa i publiczne

Recenzent obszaru 2 (2026-12-05), tylko odczyt kodu. Format i wagi jak w `PROMPT.md`.

### `controller/GuestController.java`
- **[S][niski] 2-S1 — 👍 można dać prośbie niesprawdzonej przez AI, której gość nie widzi (V39), zgadując jej `id`** `src/main/java/com/scan2play/controller/GuestController.java:249`
  Scenariusz: `POST /p/{code}/vote?id=<kolejne id>` → `GuestVoteService.vote` → `SongRequestRepository.addGuestVote` (`:220`) warunkuje tylko `partyCode` i `decision='accepted'`, nie `checked`; id są kolejne, więc skrypt może podbić głosy dowolnej czekającej prośby tej imprezy, także ukrytej przed gośćmi „bez oceny AI”. Skutek mały (głosy to podpowiedź dla DJ-a, limit 300/10 min na adres), ale lista gości ukrywa takie prośby celowo. Poprawka: `AND s.checked = true` w `addGuestVote` (i `removeGuestVote`) — prośba własna gościa i tak nie dostaje 👍. Pewność: potwierdzone (z kodu).
- **[W][niski] 2-W1 — kod imprezy z adresu (`/p/{x}`, `/queue`, `/queue/more`, `/played`, `/library/has`, `/vote`) idzie do bazy bez sprawdzenia kształtu, a nieznany kod nie jest zapamiętywany** `src/main/java/com/scan2play/controller/GuestController.java:111`
  Scenariusz: `/p/<dowolny tekst wielkimi literami, do ~8 KB>` → `partySettingsQueryService.getSettings` → cache nie trzyma nieznanych (`PartySettingsQueryService.java:53`) → każde żądanie to `SELECT` po `party_code` (indeks unikalny, więc tanio). Tylko `partyIndex` przepuszcza kod przez `PartyCodes.typed`, i to tylko gdy różni się od wejścia. Poprawka: na wejściu odrzucić kod niepasujący do `PartyCodes.CODE` (404 bez zapytania); ewentualnie krótki cache negatywny. Pewność: potwierdzone; koszt realny tylko przy zalewie (Cloudflare `/p/*` ma regułę).
- OK poza tym — sprawdzone: przekierowania (`typed` daje tylko `[A-Z0-9]{1,10}`, zapytanie filtrowane `PLAIN_QUERY`, kody w `redirect:` po `getSettings`, więc istniejące), CSRF (POST-y przez formularz z tokenem), adres klienta czytany na wątku żądania przed `Callable`, `Locale` przekazane do `Callable` (a `LocaleContextHolder` w `refuse`/`partyEnded` ustawia `FrameworkServlet` dla async), brak sesji dla GET listy/`played`/`library/has`, 404 dla nieznanego kodu, limit formularza 10 KB (`server.tomcat.max-http-form-post-size`).

### `service/GuestRequestService.java`
- OK — sprawdzone: kolejność (pusty tekst przed limitami; limit gościa → adres/kiosk → doba imprezy; zwrot miejsca przy odmowie limitu serwera, nastroju, odrzuceniu, własnej piosence), dedykacja pominięta przy wyłączonych dedykacjach, styl ustalany przez serwer, `waitText`. Uwaga drobna (bez numeru): wyjątek bazy z `evaluateAndSaveSong` nie oddaje miejsca w limicie gościa — rzadkie, na korzyść ochrony.

### `service/GuestSessionService.java`
- OK — sprawdzone: `compute` atomowy przed oceną AI, okno od ostatniej prośby, `requestLimit`/`cooldownMinutes` ≥ 1 (`DjPartySettingsController:526`, V3), mapa ograniczona (100 000, 24 h), lista własnych próśb w sesji obcięta do 20; świadomie opisany wyścig dwóch kopii sesji JDBC.

### `service/GuestVoteService.java`
- OK — sprawdzone: jeden 👍 na piosenkę (sprawdzenie i `UPDATE` w jednym `compute`), `UPDATE … WHERE id AND party_code AND decision='accepted'` (brak IDOR między imprezami), cofnięcie nie schodzi poniżej 1, limit adresu w kontrolerze. Ukryte prośby: zob. 2-S1. Zapytanie do bazy wewnątrz `compute` mapy Caffeine blokuje tylko kubełek klucza — świadome, krótkie.

### `service/GuestQueueService.java`
- **[J][niski] 2-J1 — dokumentacja rekordu mówi o „the queue's 100 at most” i przycisku „Pokaż wszystkie prośby”, a kolejka to `findTop400…`, przycisk „Pokaż pozostałe prośby”** `src/main/java/com/scan2play/service/GuestQueueService.java:16`, `:35`
  Scenariusz: czytelnik szacuje rozmiar fragmentu `moreList` na 100 wierszy; w rzeczywistości do 395. Poprawka: „(the queue's 400 at most)”, nazwa przycisku jak w szablonie. Pewność: potwierdzone.
- Poza tym OK — sprawdzone: niesprawdzone prośby widzi tylko ich autor (lista i TV), lista z cache 3 s, sortowanie stabilne.

### `service/GuestRequestLimiter.java`
- **[S][niski] 2-S2 — mapy okien 👍 / odpowiedzi / kart bingo / zamian (`voteWindows`) i życzeń (`wishWindows`) są wspólne dla wszystkich imprez (100 000 kluczy z adresem), więc zalew zmyślanych adresów przy jednej imprezie wypycha okna innych** `src/main/java/com/scan2play/service/GuestRequestLimiter.java:168`
  Scenariusz: skrypt z nowym adresem IPv6 na każde żądanie (albo z pominięciem Cloudflare, znane: `review-2026-10-21.md:86`) robi >100 000 `POST /p/X/vote` → Caffeine usuwa najstarsze klucze, także `<sieć lokalu>|Y` innej imprezy → jej limit 👍 / kart zaczyna się od nowa. Skutek: limit luźniejszy, nie odmowa — dlatego niski; to ta sama sytuacja, którą review 2026-10-14 naprawiło dla próśb (mapy adresów per impreza). Poprawka: jak `clientWindowsByParty` — okna per impreza, albo zostawić z komentarzem. Pewność: potwierdzone (z kodu).
- Poza tym OK — sprawdzone: `compute` atomowy, okno stałe, log raz na okno bez adresu w treści, doba imprezy sprawdzana przed oknem adresu (nie zakłada okien przy wyczerpanej dobie), `moveParty`/`resetParty`, `perPartyLimit` przez cache ustawień, `clientIp` z nagłówka tylko gdy skonfigurowany (obejście Cloudflare — znane: `review-2026-10-21.md:86`, `SESSION_HANDOFF.md:121`).

### `service/GuestLimitStore.java`
- OK — sprawdzone: zapis tylko zmian w jednej transakcji, `ON CONFLICT`, usuwanie zamkniętych okien, `synchronized` z `@PreDestroy`, błąd → log, nie wyjątek; żądania przed `ApplicationReadyEvent` zachowują nowe okno (`putIfAbsent`) — na korzyść DJ-a, opisane.

### `controller/SongOnlyHint.java`
- OK.

### `controller/GuestPollController.java`
- OK — sprawdzone: pytanie szukane po `party_code AND id … FOR UPDATE` (brak IDOR), indeks odpowiedzi sprawdzany w `PollService.vote`, limit adresu osobny, plan sprawdzany przed liczeniem, głosujący to skrót SHA-256 id sesji (nie id sesji), przekierowanie tylko na istniejący kod.

### `controller/GuestBingoController.java`
- OK — sprawdzone: GET bez tworzenia sesji, zamiana tylko na karcie z sesji gościa (`voterOf`), plan i stan gry przed limitem, limit zamian per adres, pozycje sprawdzane w `BingoService.swap` (obszar 5).

### `controller/WishController.java`
- **[W][niski] 2-W2 — `GET /w/{cokolwiek}` tworzy sesję (wiersz w `SPRING_SESSION` na 30 min) także dla nieznanego tokenu, bo metoda bierze parametr `HttpSession`** `src/main/java/com/scan2play/controller/WishController.java:62`
  Scenariusz: skaner/bot chodzi po `/w/<losowe>` → argument `HttpSession` tworzy sesję, zanim `event(token)` rzuci 404 → wiersz w bazie i `Set-Cookie` na każde żądanie. To ten sam wzór, który review 2026-10-14 W3 usunęło z `/p/{code}` (`GuestController.partyIndex` bierze `HttpServletRequest` i `getSession(false)`). Poprawka: `HttpServletRequest` + `getSession(false)` w `written(...)` (0 bez sesji); stronę z formularzem i tak zrobi token CSRF. Pewność: potwierdzone (z kodu; test: `GET /w/nieznany` → brak `Set-Cookie`).
- Poza tym OK — sprawdzone: 404 dla nieznanego tokenu i imprezy bez planu, przekierowanie tylko na istniejący token, limit adresu bez tokenu w logu, wyścig limitu 5 na sesję — znane: `review-2026-11-13-wishes.md:58` (D2, świadomie), CSRF i pułapka sesji — `WishPageSessionWebTest`.

### `controller/KioskController.java`
- **[W][niski] 2-W3 — `GET /k/{token}` i `GET /k` tworzą sesję przed sprawdzeniem tokenu (parametr `HttpSession`)** `src/main/java/com/scan2play/controller/KioskController.java:90`, `:100`
  Scenariusz: jak 2-W2 — `GET /k/<losowy>` → sesja w PostgreSQL i 404. Kiosk ma mniej ruchu niż `/p`, więc niski. Poprawka: `party(token)` przed `request.getSession()`, albo `getSession(false)` w `addList`. Pewność: potwierdzone (z kodu).
- Poza tym OK — sprawdzone: token ≤ 64 znaki, unikalny indeks `uk_party_settings_kiosk_token` (V56), plan KIOSK przy każdym wejściu, ciasteczko `HttpOnly`/`Lax`/`path=/k`, „Następny gość” unieważnia sesję tylko bez logowania, limity kiosku zamiast adresu, `asPlanned` zwraca kopię (OSIV wyłączone — nic nie wraca do bazy), lista co 10 s (jedno zapytanie po indeksie + cache kolejki 3 s).

### `controller/TvScreenController.java`
- OK — sprawdzone: bez sesji i formularza, tylko sprawdzone przez AI prośby (`mostWanted`), adres QR z konfiguracji (nie z nagłówka `Host`), lista co 10 s (`tv.js`) z cache ustawień, kolejki (3 s), ankiety i bingo (w pamięci — obszar 5); QR 600 px liczony tylko przy wejściu na stronę.

### `controller/HostController.java`
- OK — sprawdzone: token ≤ 32 znaki, link gości 30 dni i tylko z planem, zapis sprawdza token ponownie pod blokadą wiersza (W8 z 2026-10-14), listy przycięte `SongList.tidy`, `/h/e/{token}` bez CSRF świadomie (sekret w adresie, `SecurityConfig`), 404 bez rozróżnienia przyczyny. Drobiazg (bez numeru): `eventPlan` czyta `findByPartyCode` dwa razy (raz w `hostEventOf`) — strona rzadka.

### `controller/SharedSummaryController.java`
- OK — sprawdzone: 404 bez rozróżnienia (token nieznany/stary/wyłączony, brak planu), `no-referrer`, `no-store`, wersja gospodarzy (`HOSTS_VIEW`), brak listy wieczorów i luk biblioteki, `NoIndexFilter` dla `/s/`. Ważność 30 dni i porównanie tokenu w `EveningSummaryService.shared` — obszar 5.

### `controller/DemoController.java`
- **[W][niski] 2-W4 — poll demo (`/demo/updates`, co 3 s z każdego otwartego panelu demo) czyta kolejkę z bazy za każdym razem (`getWaiting`, bez cache i bez odcisku), a dopiero potem liczy ETag** `src/main/java/com/scan2play/controller/DemoController.java:67`
  Scenariusz: 50 osób z posta ogląda demo → ~17 zapytań `findTop400…` na sekundę do jednej imprezy (kilkanaście wierszy) plus `dedicationsOf` przy każdej zmianie. Prawdziwy panel liczy najpierw odcisk kolejki. Poprawka: `djService.getDashboardQueue` (cache 3 s, unieważniany przy zmianie) zamiast `getWaiting` — wiersze gościa demo i tak filtruje `visible`. Pewność: potwierdzone (z kodu); koszt realny dopiero przy dużym ruchu demo.
- Poza tym OK — sprawdzone: tylko kody `DEMO`/`DEME` (inny → 404), każdy widzi przykłady i własne prośby (sesja), `limit` historii przycięty w `addHistory` (`HISTORY_MAX_LIMIT`), token CSRF ładowany przed odpowiedzią, odpowiedź demo bez AI (`demoAnswer`).

### `service/DemoParty.java`
- OK — sprawdzone: wiersze imprez demo znajdowane po kodzie (nie mnożone), reset pod blokadą próśb imprezy w transakcji (szablon — wywołanie wewnętrzne), unieważnienie cache po commicie, kody 4-znakowe (generator daje 5), reset doby imprezy w limiterze. Prośby gości demo zapisywane jako niesprawdzone, więc inni odwiedzający ich nie widzą (lista, TV, panel demo).

### `controller/FeedbackController.java`
- **[J][niski] 2-J2 — przy pustym `partyCode` (dozwolonym przez `DjSessionHelper.access`, który wtedy bierze panel z sesji) wiadomość zapisuje się z `party_code = ''` zamiast kodu imprezy, do której dostęp sprawdzono** `src/main/java/com/scan2play/controller/FeedbackController.java:57`, `:73`
  Scenariusz: `POST /dj/feedback?partyCode=&message=…` → `access` zwraca panel z sesji → `FeedbackEntity.partyCode("")`. Nic nie psuje (kolumna `NOT NULL` przyjmuje pusty tekst), ale właściciel czytający opinie nie wie, której imprezy dotyczą. Poprawka: `partyCode(access.party().getPartyCode())` z wyniku `access(...)`. Pewność: potwierdzone (z kodu).
- Poza tym OK — sprawdzone: dostęp właściciel/obsługa, długość ≤ 2000 przed zapisem, 10 na godzinę na konto (w pamięci), CSRF (POST pod `/dj/**`), logowanie hasłem też daje `OAuth2AuthenticationToken` (`PasswordLoginController:301`), w logu tylko długość wiadomości.

### `entity/FeedbackEntity.java`, `repository/FeedbackRepository.java`
- OK — sprawdzone: kolumny jak w V1 (`party_code varchar(5)`, kody mają 5 znaków), indeksy `owner_id` i `submitted_at`, usuwanie jednym `DELETE` przy usunięciu konta. Uwaga (bez numeru): `submitted_at` — V12 zamieniło na `timestamptz` (sprawdzone w nagłówku migracji), encja `Instant` — zgodne.

### `controller/ForWhomController.java`
- OK — sprawdzone: trzy stałe ścieżki, bez sesji i formularza, `orElseThrow` nieosiągalne (mapowanie = lista `PAGES`).

### `controller/HomeController.java`
- OK — sprawdzone: bez sesji (anonim to `null` z `getUserPrincipal`), `?partyCode=` wraca na stronę tylko jako `PartyCodes.typed` (`[A-Z0-9]{1,10}` albo pusty — brak XSS/odbicia), `/start` przekierowuje stałym adresem, odwiedziny liczone bez robotów i bez zalogowanych.

### `service/SiteCounter.java`
- OK — sprawdzone: tylko liczby (bez adresu, przeglądarki, konta), `INSERT … ON CONFLICT` atomowy, błąd bazy → log, roboty odfiltrowane, `lastDays` ograniczone do dni × zdarzeń. Uwaga (bez numeru): `GUEST_REQUEST` liczony przed limitami — świadomie („whatever comes of it”); każda prośba to jeden `UPDATE` tego samego wiersza dnia (wszystkie imprezy), krótka blokada wiersza — przy obecnym ruchu bez znaczenia.

### `entity/SongRequestDedicationEntity.java`, `repository/SongRequestDedicationRepository.java`
- OK — sprawdzone: kolumny jak w V38 (`varchar(100)`, `ON DELETE CASCADE`), tekst cięty przez `Texts.oneLine` bez rozcinania pary surogatów, `findNewest` ograniczone (`row_number() … <= perSong`, `IN` ≤ 400 id, indeks `idx_dedication_request (song_request_id, id)`), zapytanie tylko dla piosenek z `dedications > 0` (`DjService.dedicationsOf`).

## Podsumowanie obszaru

**Liczby uwag (nowe):** 8 — S: 2 (niskie), B: 0, W: 4 (niskie), J: 2 (niskie). Żadnej wysokiej ani średniej. Znane i niepoliczone:
obejście Cloudflare i zaufany `CF-Connecting-IP` (`review-2026-10-21.md:86`, `SESSION_HANDOFF.md:121`), wyścig limitu 5 życzeń na sesję
(`review-2026-11-13-wishes.md:58`).

**Najważniejsze:**
- **2-S1** — 👍 (`addGuestVote`) nie sprawdza `checked`: skrypt zgadujący kolejne `id` może podbijać głosy próśb „bez oceny AI”, które
  lista gości celowo ukrywa (V39); poprawka jednym warunkiem w zapytaniu.
- **2-S2** — okna limitów 👍/odpowiedzi/kart bingo/zamian i życzeń to jedna mapa 100 000 kluczy dla wszystkich imprez: zalew
  zmyślanych adresów przy jednej imprezie zeruje limity innych (luźniej, nie odmowa) — ten sam wzór, który 2026-10-14 naprawiono dla
  próśb.
- **2-W2 / 2-W3** — `GET /w/{token}` i `GET /k/{token}`, `GET /k` biorą `HttpSession`, więc nieznany token też robi wiersz sesji w
  PostgreSQL (wzór usunięty z `/p/{code}` w review 2026-10-14 W3).
- **2-W4** — poll panelu demo co 3 s czyta kolejkę z bazy bez cache (`getWaiting`); `getDashboardQueue` wystarczy.
- **2-W1** — kod imprezy z adresu idzie do bazy bez sprawdzenia kształtu, a nieznany kod nie jest zapamiętywany (tanie zapytanie po
  indeksie; ważne tylko przy zalewie).
- **2-J1 / 2-J2** — nieaktualny komentarz „100” przy kolejce gościa (jest 400); opinia DJ-a zapisana z `party_code = ''`, gdy
  formularz nie poda kodu.

**Ogólnie:** ścieżka gościa jest szczelna — brak IDOR między imprezami (każde `UPDATE`/`SELECT` z `party_code`), przekierowania tylko
na kody `[A-Z0-9]{1,10}` lub istniejące tokeny, limity liczone atomowo przed AI z oddawaniem miejsca, prośby niesprawdzone widzi tylko
autor (lista, TV, kiosk, demo), `asPlanned` zwraca kopię (OSIV wyłączone).

**Czego nie sprawdziłem:** czy atrybut sesji zapisany wewnątrz `Callable` (`rememberRequest`, flash) trafia do Spring Session JDBC
przy dyspozycji async — kod na to liczy, a działa na produkcji, ale bez jar-a Spring Session nie potwierdziłem ścieżki zapisu (test:
`MockMvc` z `SessionRepositoryFilter` i `asyncDispatch`, potem „Twoja” na `/p/{code}/queue`); szablonów i JS stron gościa (obszar 7);
`PollService`/`BingoService`/`WishService`/`EveningSummaryService.shared` w głąb (obszar 5); `SongEvaluationService` (obszar 3).
Nie uruchamiałem testów ani Mavena (zgodnie z promptem).
