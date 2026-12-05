# Obszar 4 — panel DJ-a i ustawienia imprezy

Przegląd 2026-12-05, tylko odczyt kodu (bez Mavena i testów). Ścieżki Javy względem `src/main/java/com/scan2play/`.

### `controller/DjSessionHelper.java`
- **[S][niski] 4-S1 — kod imprezy z żądania idzie bez oczyszczenia do logów (`log.warn("IDOR attempt …", …, partyCode)`) i do komunikatu wyjątku** `src/main/java/com/scan2play/controller/DjSessionHelper.java:141-144`
  Scenariusz: zalogowany użytkownik wysyła `partyCode=AB%0D%0A2026-12-05 INFO …` → w logu Railway pojawia się fałszywa linia (log injection; domyślny wzorzec logback nie ucieka CR/LF). Skala mała (tylko zalogowani, pole z limitem długości? — nie ma limitu). Poprawka: logować `PartyCodes`-podobnie oczyszczony kod albo odrzucić kod niepasujący do `[A-Z0-9]{1,10}` przed `find`. Pewność: prawdopodobne (zależy od wzorca logów na Railway).
- **[B][niski] 4-B1 — `access()` sprawdza pustość po `strip()`, ale szuka imprezy po kodzie nieobciętym** `src/main/java/com/scan2play/controller/DjSessionHelper.java:138-141`
  Scenariusz: `partyCode=" ABCDE"` (spacja z kopiowania w starym kliencie) → `blankToNull` ≠ null, `find(" ABCDE")` → 403 „No such party”. Dziś formularze wysyłają kod z `th:value`, więc praktycznie nie występuje. Poprawka: `find(blankToNull(partyCode))`. Pewność: potwierdzone (kod), wpływ znikomy.
- Poza tym OK — sprawdzone: autoryzacja przy każdym żądaniu (`accessOf` bez cache), brak cofania się do innej imprezy przy kodzie nieznanym, `require`/`requireOwner`, wyścig pierwszego logowania (`getOrCreateParty`, 3 próby, każda we własnej transakcji — wywołanie przez proxy serwisu, więc `@Transactional` działa), notatka panelu jednorazowa.

### `service/PartySettingsQueryService.java`
- OK — sprawdzone: kopia przy każdym odczycie (`toBuilder().build()` — płytka; jedyne pole zmienne to `staffLinkPermissions`, a `staffLinkGrants()` oddaje kopię), ładowanie w `Cache.get(key, loader)` (brak wyścigu eviction/put), wyjątek dla nieznanego kodu nie jest cache'owany (brak negatywnego cache — każdy zły kod to zapytanie po unikalnym indeksie; gorące ścieżki gościa są poza tym obszarem), `lookalikeParty` ≤ 31 kodów w jednym `IN`.

### `service/PartySettingsCommandService.java`
- OK — sprawdzone: `updateSettings` czyta wiersz pod `FOR UPDATE` i zapisuje całość (kolumny pisane osobnym SQL-em — `welcomeSentAt`, `newsEmails*`, `newsSent`, `logoVersion`, `emailToken` — są `updatable=false`, więc zapis ustawień ich nie cofa); `open-in-view=false`, więc `lockByPartyCode` nie zwraca nieodświeżonej encji z kontekstu żądania; eviction po commicie (`AfterCommit`); tworzenie imprezy + `startTrial` w jednej transakcji, licznik po commicie.
- `setNowPlayingShown` / `setNewsEmails` to natywne UPDATE-y jednej kolumny — z `updateSettings` serializują się na blokadzie wiersza; `updateSettings` czyta po ich commicie (READ COMMITTED + FOR UPDATE), więc nie cofa `now_playing_shown`. OK.

### `repository/PartySettingsRepository.java`
- **[J][niski] 4-J1 — javadoc `lockByStaffToken` stoi nad `applyDueSchedule`; `applyDueSchedule` ma przez to dwa komentarze, a `lockByStaffToken` żaden** `src/main/java/com/scan2play/repository/PartySettingsRepository.java:75-104`
  Scenariusz: javadoc bierze ostatni komentarz przed deklaracją, więc pierwszy (o blokadzie linku zaproszenia i `PartyStaffRepositoryIT`) wisi bez metody — czytelnik szuka go przy `applyDueSchedule`, a `lockByStaffToken` nie ma opisu, dlaczego blokuje. Poprawka: przenieść blok z linii 75–79 nad `lockByStaffToken` (l. 102). Pewność: potwierdzone.
- Reszta OK — sprawdzone: wszystkie zapytania po unikalnych indeksach albo z `LIMIT` (`newOrganisers`, `welcomesDue`, `newsDue`, `applyDueSchedule` z `MATERIALIZED` + `SKIP LOCKED`), parametry bindowane (brak wstrzyknięć), roszczenia e-maili jednym UPDATE-em (jeden nadawca).

### `entity/PartySettingsEntity.java`
- **[J][niski] 4-J2 — `@PrePersist generateCode()` losuje kod bez sprawdzenia `party_code_retired`** `src/main/java/com/scan2play/entity/PartySettingsEntity.java:412-420`
  Scenariusz: dziś martwa gałąź — każda ścieżka tworząca imprezę (`createNewParty` przez `PartyCodeService.freshCode`, `DemoParty` ze stałym kodem) ustawia kod sama; nowy kod bez kodu dostałby kod, który mógł mieć inna impreza (gość z plakatem starej trafiłby do nowej — dokładnie to, przed czym chroni V49). Poprawka: zamiast losować — `IllegalStateException` („kod nadaje PartyCodeService”), albo usunąć gałąź. Pewność: potwierdzone (gałąź nieosiągalna dziś).
- Reszta OK — sprawdzone: `@ToString.Exclude` na tokenach i adresie e-mail (encja nigdzie nie jest logowana w całości — grep), `@Builder.Default` przy polach z wartościami, kolumny pisane SQL-em `updatable=false`, `logoPath()` z kodem `[A-Z0-9]` (brak wstrzyknięcia w URL), długości kolumn zgodne ze stałymi.

### `util/CodeGenerator.java`
- OK — `SecureRandom`, 128-bitowe sekrety base64url, alfabet nowych kodów bez O/I/0/1.

### `util/PartyCodes.java`
- OK — sprawdzone: wynik zawsze `[A-Z0-9]{1,10}` (bezpieczny w przekierowaniu `/p/{code}`), `lookalikeReadings` ograniczone do długości 5 (≤ 31 wariantów), `toUpperCase(Locale.ROOT)`.

### `service/PartyCodeService.java`
- OK — sprawdzone: kolejność blokad jak przy usuwaniu konta (blokada doradcza kolejki → wiersz imprezy), wszystkie tabele z `party_code` mają `ON UPDATE CASCADE` (V49 przepięło V30/V34/V41/V45; V61/V63/V68/V74/V78/V83/V88 od początku), `song_requests` i `feedback` (bez FK) przepisywane ręcznie, stary kod do `party_code_retired`, cache i limity gości przenoszone po commicie. Wyścig dwóch `changeCode` losujących ten sam wolny kod — teoretyczny (32^5), skończyłby się naruszeniem UNIQUE i rollbackiem, nie złym stanem.

### `controller/DjDashboardController.java`
- **[B][niski] 4-B2 — po `require(partyCode, …)` metoda działa dalej na surowym parametrze, nie na kodzie zwróconej imprezy** `src/main/java/com/scan2play/controller/DjDashboardController.java:744-747` (także `dismissWelcome`/`dismissNews` l. 458-478, `historyFragment` l. 609-611)
  Scenariusz: `POST /dj/dashboard/guest-limit-reset` z pustym `partyCode` (strona sprzed wersji z kodem — tak opisuje to `DjSessionHelper.access`) → `require` oddaje domyślny panel i sprawdza uprawnienie do niego, a `resetParty("")` nie resetuje niczego; `dismissWelcome("")` → `updateSettings("")` → `IllegalArgumentException` → 500. Bezpieczeństwa to nie łamie (pusty kod nie trafia w cudzą imprezę), ale „zgodność ze starą stroną” obiecana w `DjSessionHelper` działa tylko w części miejsc. Poprawka: zawsze `String code = settings.getPartyCode()` z wyniku `require`/`requireOwner` (jak robi `historyView`) — albo uznać pusty kod za 400 i usunąć gałąź „starej strony”. Pewność: potwierdzone (ścieżka kodu); wpływ mały.
- **[W][niski] 4-W1 — `historyFragment` i `historyView` sprawdzają dostęp dwa razy (`access` + `require` → dla obsługi dwa zapytania `party_staff` na żądanie)** `src/main/java/com/scan2play/controller/DjDashboardController.java:582-583, 609-610`
  Scenariusz: osoba z obsługi klika „Pokaż więcej” → 2× `findByPartyCodeAndMemberId` (unikalny indeks, tanie). Poprawka: `access.may(HISTORY)` na już pobranym `Access` (jak `require` robi w środku). Pewność: potwierdzone; koszt znikomy.
- OK poza tym — sprawdzone: każda akcja przez `access`/`require`/`requireOwner` (brak IDOR), `qrPrint` z `wish` sprawdza WISHES + plan i szuka wydarzenia w obrębie imprezy (`wishService.event(partyCode, wish)`), `layout` z białej listy, `history` z limitem 50…300, polling: `fingerprint` (1 zapytanie) + w pamięci/cache (plan, biblioteka, plan wieczoru 30 s, ustawienia), pełne renderowanie z `getWaiting` (świeże, nie 3-sekundowy cache — K1), `keepOwner` zapisuje tylko przy zmianie, powitalny e-mail po commicie poza wątkiem żądania, sekrety (link gospodarzy, kiosku) w modelu także dla obsługi, ale szablon `settings.html` pokazuje je tylko przy `access.may('HOST_LISTS'/'KIOSK')`.

### `service/DjService.java`
- OK — sprawdzone: wszystkie akcje na prośbach jednym warunkowym UPDATE-em z `party_code` w WHERE (IDOR), `restoreSong` pod blokadą doradczą imprezy i z kontrolą właściciela prośby, `clearHistory` pod tą samą blokadą, kolejka ≤ 400, dedykacje jednym zapytaniem (bez N+1, tylko gdy są), znaki biblioteki jednym zapytaniem, eviction cache kolejki po commicie. (Same zapytania repozytorium — obszar 3.)

### `controller/ViewAttributes.java`
- **[J][niski] 4-J3 — stała `BINGO_ACTIVE` („bingoActive”) nieużywana ani w Javie, ani w szablonach** `src/main/java/com/scan2play/controller/ViewAttributes.java:433-434`
  Scenariusz: martwy kod (grep po `BINGO_ACTIVE` i `bingoActive`: brak użyć). Poprawka: usunąć. Pewność: potwierdzone.
- Reszta OK — same stałe (233), bez powtórzonych wartości (dwie nazwy na ten sam atrybut modelu nadpisywałyby się).

### `controller/DjPartySettingsController.java`
- **[S][niski] 4-S2 — „Zmień kod imprezy” bez żadnego limitu: każde wywołanie przepisuje wszystkie wiersze `song_requests`/`feedback` imprezy i na zawsze zabiera kod z puli** `src/main/java/com/scan2play/controller/DjPartySettingsController.java:545-553`, `src/main/java/com/scan2play/service/PartyCodeService.java:184-207`
  Scenariusz: zalogowany organizator (konto zakłada każdy) skryptem `POST /dj/dashboard/party-code` w pętli → przy każdym: blokada doradcza + `UPDATE song_requests … WHERE party_code=?` (cała historia, kaskady FK po 10 tabelach) + wiersz w `party_code_retired`; tabela rośnie bez końca, pula 32^5 maleje (realnie wyczerpanie wymaga milionów żądań — zagrożeniem jest raczej obciążenie bazy). Nie ma limitu ani w kontrolerze, ani w `config/` (grep). Poprawka: prosty limit na właściciela (np. 5 zmian / dobę w pamięci albo kolumna `code_changed_at` i „raz na N minut”). Pewność: potwierdzone (brak limitu); skala ryzyka — niska (wymaga konta, szkodzi głównie bazie).
- Wzorzec 4-B2 (surowy `partyCode` po `require`) występuje też tu: `updateSchedule`, `cancelScheduled`, `updateGlobalVibe`, `updateCommentStyle`, `updateDedications`, `updateGuestTheme`, `updateMorningSummary`, `updateNewsEmails`, `updatePoster`, `updateDjLinks`, `updateBookingContact`, `updateTipLink`, `updateHostLists`, `updateHostLink`, `updateKioskLink`, `updateLimits`, `changePartyCode` (pusty kod → `require` przechodzi dla domyślnego panelu → `updateSettings("")` → `IllegalArgumentException` → 500 zamiast zapisu). Tylko `startParty`/`endParty` używają `settings.getPartyCode()`. Ten sam wpływ (mały) i ta sama poprawka.
- OK poza tym — sprawdzone: uprawnienia zgodne z opisem (VIBE / HOST_LISTS / KIOSK / LIMITS / OPEN_CLOSE; profile, napiwki, kontakt, e-maile, kod, usunięcie konta — właściciel), plan sprawdzany po autoryzacji, wejście ograniczone (`Texts.oneLine` z maksimum kolumny, `SongList.tidy` ≤ `MAX_LINES`, `SocialLinks`/`TipLinks`/`BookingContact` z białą listą, `posterTables` 1…50, `wholeWithin` z NaN/∞, enumy `of(...)` z wartością domyślną, `cancelsOpen`/`link` z białej listy → 400), dane kontaktowe nie trafiają do logów, przekierowania tylko na stałe ścieżki + kod sprawdzony przez `require` (brak open redirect), nowy sekret linku unieważnia stary.

### `util/PartySchedule.java`
- OK — sprawdzone: parsowanie dnia/godziny tylko `LocalDate`/`LocalTime.parse` (inne wejście → `NOT_A_MOMENT`), strefa `Times.DISPLAY_ZONE` z regułą zmiany czasu (luka wiosną → godzina później, powtórka jesienią → pierwsza), granice: przeszłość/ta sama minuta → `PAST`, > 365 dni → `TOO_FAR`, ta sama minuta otwarcia i zamknięcia → `SAME_MOMENT`; `settle` nie zostawia momentu, który nic nie zmienia. Skrajny rok (`+999999999-12-31`) mieści się w `Instant` i kończy na `TOO_FAR` — bez 500.

### `service/PartyScheduleService.java`
- OK — sprawdzone: plan sprawdzany wewnątrz `updateSettings` pod blokadą wiersza (`Refused` = RuntimeException → rollback, kontroler łapie), ręczne „Zakończ/Wznów” czyści moment, który stracił sens, zadanie co minutę jednym zapytaniem z `LIMIT 500 … SKIP LOCKED` + eviction cache po commicie, dni/„dziś”/„jutro” liczone w polskiej strefie od `Clock` (testowalne), wszystkie klucze `schedule.*` i `party.opens.*` (także `day.1…7`, `error.*`) są w obu `messages*.properties`.

### `controller/DjSongController.java`
- **[J][niski] 4-J4 — komentarze mówią „kod imprezy z sesji, nigdy z formularza”, a kod bierze go z formularza (`partyCode`) i sprawdza dostęp** `src/main/java/com/scan2play/controller/DjSongController.java:114, 131, 145`
  Scenariusz: czytelnik (albo recenzent bezpieczeństwa) wierzy, że te akcje nie czytają kodu z żądania, i przeoczy, że ochrona to `require`/`requireOwner` (od 2026-10-10 strona nazywa imprezę — opis klasy w l. 27 mówi to dobrze). Sprzeczne z regułą komentarzy z `AGENTS.md`. Poprawka: „the party the page names, checked by `require`”. Pewność: potwierdzone.
- **[J][niski] 4-J5 — nieużywane importy `java.util.List`, `java.util.Map`** `src/main/java/com/scan2play/controller/DjSongController.java:19-20`. Pewność: potwierdzone.
- OK poza tym — sprawdzone: każda akcja na kodzie zwróconym przez `require` (nie na surowym parametrze — tu wzorzec 4-B2 nie występuje), uprawnienia QUEUE / TIPS(+plan) / CLEAR_QUEUE / właściciel dla historii, IDOR po `id` zamknięty w SQL (`party_code` w WHERE — `DjService`), piosenka DJ-a przycinana (`Texts.oneLine(…, DJ_SONG_MAX)`), przekierowanie tylko z kodem sprawdzonym.

### `controller/DjSummaryController.java`
- **[J][niski] 4-J6 — opis klasy: „Only the logged-in DJ's party — there is no party code to ask for”, a każda metoda przyjmuje `party` i działa na imprezie, którą nazywa (także obsługi z SUMMARY)** `src/main/java/com/scan2play/controller/DjSummaryController.java:65`
  Scenariusz: komentarz sprzeczny z kodem (reguła z `AGENTS.md`); ochroną jest `sessionHelper.require(party, SUMMARY)` + plan. Poprawka: „the party the page names, for whom has SUMMARY (and the plan that has it)”. Pewność: potwierdzone.
- OK poza tym — sprawdzone: SUMMARY + plan na każdym wejściu, wszystkie zapytania po `settings.getPartyCode()` (nie po parametrze), tytuł i link tylko dla wieczoru z prośbami (`existing` → 404), przekierowanie przez `UriComponentsBuilder…encode()` (parametr `party` nie wstrzyknie nagłówka/ścieżki), CSV z ochroną przed formułami (`= + - @` i tab → apostrof, `EveningSummaryService.toCsv`), nazwa pliku z `LocalDate` (brak wstrzyknięcia w `Content-Disposition`). Nieistniejący dzień w `?evening=` → pusta strona, zapytania ograniczone do dnia.

### `controller/DjEventPlanController.java`
- OK — sprawdzone: każde wejście `require(…, WISHES)` (+ plan WISHES przy zmianach; „Użyj na imprezie” także HOST_LISTS + plan HOST_LISTS), wydarzenie sprawdzane w obrębie imprezy (`eventOf(partyCode, id)` → 404) zanim cokolwiek pójdzie po samym `id`; link gospodarzy zmieniany SQL-em z `party_code` w WHERE; przekierowania na stałe ścieżki z `id` (long) i kodem sprawdzonym przez `require`; formularz ograniczony do 10 KB (`server.tomcat.max-http-form-post-size`), więc szkic we flash-atrybucie (sesja w bazie) jest mały. Wzorzec 4-B2 (surowy `partyCode`) też tu — pusty kod kończy się 404 z `eventOf("")`, bez szkody. `useLists` woła `require` dwa razy (2 odczyty dostępu) — kosmetyka wydajności, jak 4-W1.

### `controller/EventPlanForm.java`
- OK — sprawdzone: kolumny przez `getParameterValues` (bez dzielenia po przecinkach), wiersze zapasowe nigdy ponad `MAX_MOMENTS`, szablon tylko z białej listy `TEMPLATES`, `CHANGED`/`TOO_MANY` zachowują wpisane jako szkic, `GONE` → 404.

### `service/EventPlanService.java`
- **[B][niski] 4-B3 — cache „tonight” unieważniany przed commitem zapisu planu: odczyt panelu w tej chwili wkłada stary plan na 30 s** `src/main/java/com/scan2play/service/EventPlanService.java:227-229, 244-245`
  Scenariusz: DJ zapisuje plan (`save` → `write` w transakcji) → `tonights.invalidate(party)` wykonuje się w środku transakcji → poll panelu (co 3 s) w tym samym momencie czyta jeszcze stary plan z bazy (READ COMMITTED) i `tonights.put(...)` → karta planu i „📋 z planu” są stare do 30 s, choć opis mówi „a save forgets it at once”. Projekt rozwiązuje to samo gdzie indziej `AfterCommit` (`PartySettingsCommandService`, `DjService`). Poprawka: `AfterCommit.run(() -> tonights.invalidate(code))`. Pewność: potwierdzone (kolejność w kodzie); wpływ: najwyżej 30 s nieaktualnej karty.
- OK poza tym — sprawdzone: zapis pod `FOR UPDATE` wiersza wydarzenia z kontrolą wersji (brak zgubionej zmiany DJ/gospodarze), limit zapisów linku gospodarzy (30 / 10 min, Caffeine z `maximumSize`), `MAX_MOMENTS`, długości pól w punktach kodowych (= znaki PostgreSQL), znaki sterujące usuwane, `tonight` ≤ 5 wydarzeń dnia (5 × `plan(id)` raz na 30 s na imprezę — akceptowalne), `momentCounts` jednym zapytaniem z limitem, tokeny `generateSecret` 128 bitów; wewnętrzne wywołanie `save(…)` → `save(…, null)` opisane i samo `@Transactional`.

### `controller/StatsController.java`
- OK — sprawdzone: 404 dla każdego poza `scan2play.admin-id` (i dla wszystkich, gdy puste), porównanie z `authentication.getName()` — konta hasłowe mają `local:<id>`, identyfikatory Google są liczbowe, więc konto hasłowe nie podszyje się pod administratora; odpowiedź `text/plain` (adresy i nazwy organizatorów bez ryzyka XSS), lista nowych organizatorów z `Limit.of(50)` i od 7 dni.

### `util/BookingContact.java`
- OK — sprawdzone: e-mail z wąskiego wzorca (bez `%`, `?`, `&`, nowych linii — brak wstrzyknięcia nagłówków `mailto:`), długość ≤ 254, telefon 6–15 cyfr i ≤ 20 znaków, `tel:` z samych cyfr, temat kodowany `URLEncoder`; wartości nie trafiają do logów (kontroler).

### `util/SocialLinks.java`
- OK — sprawdzone: zapisywany jest zawsze adres zbudowany przez aplikację na `https://www.<serwis>/…` (host sprawdzany dokładnie albo jako subdomena serwisu, a i tak podmieniany), nazwy z białych list znaków, ścieżka `/people/…/<id>` z surowej ścieżki URI (bez spacji, `"`, `<` — `URI.create` je odrzuca; w HTML i tak przez `th:href`), długości mieszczą się w kolumnie 200; `handle()` nie woła `URI.create` na adresie Facebooka.

### `util/TipLinks.java`
- OK — sprawdzone: biała lista hostów (z `www.`/`m.`), bez userinfo, portu, zapytania; ścieżka 1–3 segmenty z białej listy znaków; inne schematy (`javascript:`, `data:`) odrzucone; wynik zawsze `https://`, ≤ 200 znaków.

## Podsumowanie obszaru

Przejrzane w całości 24 pliki z listy obszaru 4 (+ współpracownicy w potrzebnym zakresie: `PartyStaffService.accessOf`, `PlanService`, `DjLibraryService.info`, `WelcomeEmailService.sendLater`, `FreeAiLimit`, `PasswordLoginController.authentication`, `settings.html` — tylko warunki kart, migracje FK V30–V88, `application.properties`).

**Liczby uwag (12, wszystkie niskiej wagi; żadnej wysokiej ani średniej):**

| Typ | wysoki | średni | niski |
|---|---|---|---|
| S — bezpieczeństwo | 0 | 0 | 2 (4-S1, 4-S2) |
| B — błędy w działaniu | 0 | 0 | 3 (4-B1, 4-B2, 4-B3) |
| W — wydajność | 0 | 0 | 1 (4-W1) |
| J — jakość | 0 | 0 | 6 (4-J1 … 4-J6) |

**Najważniejsze:**
1. **4-S2** — „Zmień kod imprezy” nie ma żadnego limitu: skrypt zalogowanego organizatora może w pętli przepisywać całą historię imprezy (kaskady po ~10 tabelach) i zabierać kody z puli na zawsze; poprawka: limit zmian na właściciela.
2. **4-B2** — prawie wszystkie akcje `DjPartySettingsController` (i kilka w `DjDashboardController`) po `require(partyCode, …)` działają na surowym parametrze zamiast na `settings.getPartyCode()`: obiecana obsługa „strony bez kodu” (pusty `partyCode` → domyślny panel) kończy się 500 albo działaniem na nicości. Bez skutków dla bezpieczeństwa (`DjSongController`, `DjSummaryController` robią to dobrze).
3. **4-B3** — `EventPlanService` unieważnia cache planu „na dziś” przed commitem zapisu: równoległy poll panelu może włożyć stary plan na 30 s (reszta projektu robi to `AfterCommit`).
4. **4-S1** — surowy `partyCode` z żądania trafia do `log.warn` (log injection CR/LF; tylko zalogowani).
5. **4-J4 / 4-J6** — komentarze sprzeczne z kodem w miejscach ważnych dla bezpieczeństwa („kod z sesji, nigdy z formularza”, „nie ma kodu imprezy do podania”) — od 2026-10-10 kod imprezy przychodzi z formularza i chroni go `require`.
6. **4-J1** — javadoc `lockByStaffToken` wisi nad `applyDueSchedule` w `PartySettingsRepository`; drobiazgi: nieużywana stała `BINGO_ACTIVE` (4-J3), nieużywane importy (4-J5), martwa gałąź losowania kodu w `@PrePersist` bez sprawdzenia `party_code_retired` (4-J2).

**Ogólna ocena:** obszar w dobrym stanie — autoryzacja sprawdzana przy każdym żądaniu (brak IDOR po `partyCode`/`id`/`wish`), zapisy ustawień pod blokadą wiersza z eviction po commicie, kolumny pisane osobnym SQL-em chronione `updatable=false`, wejście ograniczone (długości, białe listy, 10 KB formularza), polling panelu tani (1–2 zapytania, reszta z cache), logika ryzykowna pokryta testami (w tym `*IT`).

**Czego nie sprawdziłem:** zapytań `SongRequestRepository` używanych przez `DjService` (obszar 3), `EveningSummaryService` poza ochroną CSV (obszar 5), szablonów i JS panelu poza warunkami widoczności linków (obszar 7), wzorca logów na Railway (dla 4-S1), testów nie uruchamiałem (zgodnie z promptem).
