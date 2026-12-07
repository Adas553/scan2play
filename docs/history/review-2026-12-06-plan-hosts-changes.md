# Przegląd 2026-12-06 — „✏️ zmiany gospodarzy” w Planie imprezy (`claude/optimistic-shannon-ukbc61`)

Zakres: `git diff origin/main...origin/claude/optimistic-shannon-ukbc61`. To jeden commit `f93ffa3` na `main` = `e48b1ff`. Zmienione są
19 plików, +180 / −2. PR-a jeszcze nie ma. Numery linii pochodzą z tej gałęzi. **Kod nie był poprawiany.** Właściciel wybiera punkty.

## Wynik w skrócie

Zmiana jest mała, czysta i bezpieczna dla produkcji. Migracja V91 tylko dodaje kolumnę dopuszczającą NULL. Odczyt to jedno zapytanie po
`idx_wish_event_party_date`. `markSeen` pisze tylko wtedy, gdy jest coś nowego. Wydarzenie innej imprezy i osoba bez WISHES dostają 404 / 403,
zanim cokolwiek zostanie zapisane. Nazwa wydarzenia jest escapowana. **Blokujących błędów nie znalazłem**, a wyścig na `now()` w praktyce
nie występuje (sekcja „Pytanie 1”). Do poprawy przed PR-em zostaje głównie odbiór przez DJ-a. Jednorazowy żółty napis na stronie planu jest
na samym dole, pod „Zapisz plan” (P1). W wieczór imprezy linia w panelu powtarza kartę „Plan wieczoru” (P2). Odmowa zapisu (CHANGED)
oznacza zmianę jako obejrzaną, choć formularz pokazuje szkic DJ-a (P3). Do tego dochodzą testy brzegowe w `EventPlanIT` (P4) i kilka drobnych
uwag do tekstów i wyglądu (D1–D7).

Testy na tej gałęzi: unit **1731 / 0**; `it -t EventPlanIT,MigrationIT` **38 / 0** (PostgreSQL 16 w kontenerze). Audyt
`page_audit.py` objął strony `dashboard-host-changes`, `wishes*`, `event-plan*` i `event-plan-hosts-new`: **8 stron × 3 szerokości**, bez
przewijania w bok i bez błędów konsoli. Jest jeden mały cel, „Szczegóły” (36 px) w karcie piosenki w kolejce. Nie należy on do tej zmiany:
jest też w `dashboard.html` z `main`, a audyt tamtego pliku go nie zgłasza, bo przycisk jest tam ukryty. Panel z linią zmian i strona planu
z „Nowe zmiany” **nie były zapisywane przez testy**. W kopii roboczej, nie w repo, dopisałem `write("dashboard-host-changes.html", …)` w
`DashboardPageRenderTest` i `write("event-plan-hosts-new.html", …)` w `EventPlanPageRenderTest`, a potem obejrzałem PNG 320 / 390 / 1280 px.

## Pytanie 1 — `now()` w zapisie i w `markSeen`: czy jest wyścig?

`EventPlanService.write` (`EventPlanService.java:228`) ustawia `plan_saved_at = now()`. W PostgreSQL to czas początku transakcji, czyli
pierwszego polecenia, bo pgjdbc wysyła `BEGIN` razem z nim. W `saveByHosts` i `startFrom` tym poleceniem jest `SELECT … FOR UPDATE` wiersza
`wish_event`. `markSeen` (`:398-401`) działa poza transakcją: jeden `UPDATE` z `plan_seen_at = now()` i warunkiem
`plan_seen_at < plan_saved_at`.

- **Zwykły przeplot jest poprawny.** Gospodarze trzymają blokadę, więc `UPDATE` DJ-a czeka na ich commit. Potem PostgreSQL (READ COMMITTED)
  sprawdza warunek jeszcze raz na nowej wersji wiersza i znajduje nowy zapis. `markSeen` zwraca true, a strona czyta `plan(id)` już po
  commicie. DJ widzi nowy plan i napis „Nowe zmiany”.
- **Odwrotny przeplot też jest poprawny.** `markSeen` bierze blokadę pierwszy, a zapis gospodarzy zaczyna się później. Wtedy
  `plan_saved_at` jest większe od `plan_seen_at` i zapis zostaje nowy.
- **Jedyny zły przeplot jest teoretyczny.** Transakcja gospodarzy musiałaby zacząć się (T_h) przed `markSeen` (T_m), a blokadę dostać po
  nim. Tak może się stać tylko wtedy, gdy obie czekają na trzecią blokadę, na przykład na zapis DJ-a w tej samej chwili, i kolejka wpuści
  `markSeen` pierwszy. Musiałby też istnieć wcześniejszy, nieobejrzany zapis gospodarzy, bo inaczej `markSeen` nic nie pisze. Wtedy
  `plan_saved_at = T_h < plan_seen_at = T_m`, a strona przeczytała plan sprzed zapisu, więc nowa zmiana znika bez śladu. Szkoda ogranicza
  się do znacznika, a plan się nie gubi. Zob. P5.

Odwrotny problem jest nieszkodliwy. Gdy zapis gospodarzy zatwierdzi się między `markSeen` a `plan(id)` (`DjEventPlanController.java:76-77`),
strona pokaże już nowy plan, a znacznik zostanie do następnego otwarcia. To fałszywy alarm, nie zgubiona zmiana.

## Błędy

Brak.

## Bezpieczeństwo

Nowych problemów nie znalazłem. Sprawdziłem:

- **Zapis w GET (CSRF).** Ciasteczko sesji ma `SameSite=Lax` (`application.properties:70`), więc obraz, iframe czy `fetch` z obcej strony
  przychodzą bez sesji i nic nie oznaczają. Link z obcej strony otwiera stronę planu jako nawigacja najwyższego poziomu. DJ widzi wtedy plan
  i żółty napis, czyli dokładnie to, co miał zobaczyć. Gorszego skutku nie ma, bo oznaczenie tylko chowa znacznik i nie zmienia planu.
  HEAD też oznacza, ale bez sesji nie zadziała. Podglądy linków w komunikatorach nie mają ciasteczek.
- **Inna impreza i brak WISHES.** `page` najpierw woła `sessionHelper.require(…, WISHES, …)` i `eventOf(partyCode, id)` (404 dla cudzego
  id), a dopiero potem `markSeen(id)` (`DjEventPlanController.java:63-76`). Brak `party_code` w SQL `markSeen` nic więc nie otwiera. Lista
  wydarzeń wymaga WISHES jak dotąd. Panel liczy `plans = Pro && access.may(WISHES)` (`DjDashboardController.java:240`, `:248-249`). Test
  „barman” (QUEUE) potwierdza, że nazwy wydarzeń nie trafiają do roli bez WISHES.
- **XSS.** Szablon używa `th:text="#{eventplan.hosts_changed(${c.name()}, …)}"` (`dashboard.html:325`). Thymeleaf escapuje cały wynik
  `MessageFormat`. Wzorce PL i EN nie mają ASCII `'`, a argumenty nie są parsowane jako wzorzec. Nazwa „Wesele O'Briena” czy „{0}” wyświetli
  się dosłownie.
- **Polityka prywatności.** Nie trzeba jej zmieniać. `plan_seen_at` to czas otwarcia strony przez stronę DJ-a, a nie dane gości ani
  gospodarzy. Kasuje się razem z wydarzeniem, które już jest opisane (`privacy_pl.html:37`, `:113`).

## Poprawki

**P1 — jednorazowe „✏️ Nowe zmiany gospodarzy” jest na dole strony, a samo otwarcie strony już je zużywa.**
`fragments/event-plan.html:93-97`. Linia `#planSaved` stoi pod „Zapisz plan”. Przy planie z kilkoma momentami i dwiema listami na 390 px
to ok. 2 400 px od góry (zrzut `event-plan-hosts-new-390.png`). Scenariusz: DJ stuka „Zobacz plan →” w panelu, patrzy na pierwsze momenty
i wraca. Znacznik zniknął z panelu i z listy, a napis „nowe” przeleciał niezauważony. Przy następnym wejściu jest już szary „Ostatni zapis”.
*Poprawka:* napis „nowe” trzeba pokazać na górze, nad formularzem. Może to być ta sama linia albo alert `text-warning` pod nagłówkiem
wydarzenia, na przykład „✏️ Gospodarze zmienili ten plan 5.12 o 21:14”. Na dole może zostać zwykła linia „Ostatni zapis: gospodarze, …”.
Test: `EventPlanPageRenderTest` sprawdza pozycję (indeks napisu < indeks `id="planSave"`).

**P2 — w wieczór imprezy panel mówi o tej samej zmianie dwa razy.** `dashboard.html:319-329` i `:343-348`. Gdy gospodarze zmienią plan
dzisiejszego wydarzenia, nad kolejką stoją jedna pod drugą żółta linia „Gospodarze zmienili plan „Wesele…” · … Zobacz plan →” i karta
„📋 Plan wieczoru” z własnym „Otwórz plan”. Oba linki prowadzą do tej samej strony. Po pollu dochodzi trzecia informacja,
„📋 Plan wieczoru się zmienił. Odśwież” (`:340`). Na telefonie to trzy bloki nad kolejką w chwili, gdy DJ gra. Jeśli „Nowości” lub oferta
powiadomień są jeszcze otwarte, bloków jest pięć.
*Poprawka:* zmianę dzisiejszego wydarzenia (`c.eventId() == planTonight.eventId()`) trzeba pominąć na liście i dodać do nagłówka karty
krótki znacznik „✏️ zmiany gospodarzy” obok „Otwórz plan”. W kontrolerze wystarczy jeden filtr. Osobna linia zostaje tylko dla innych,
przyszłych wydarzeń.

**P3 — odmowa zapisu (CHANGED) oznacza zmianę gospodarzy jako obejrzaną, choć DJ jej nie widzi.** `DjEventPlanController.java:76`,
`EventPlanForm.java:72-76`. DJ edytuje plan, w tym czasie gospodarze zapisują, a „Zapisz plan” DJ-a zostaje odrzucony. Przekierowanie robi
GET, a ten woła `markSeen` (true), więc żółte „Nowe zmiany gospodarzy” pojawia się nad **szkicem DJ-a** (`planDraft`), a nie nad planem
gospodarzy. Komunikat mówi „odświeżenie strony go pokaże”. Po odświeżeniu napis jest już zwykły i nic nie wyróżnia tej zmiany. Jeśli DJ
zapisze szkic, zmiany gospodarzy znikają, a znacznik nigdy o nich nie powiedział. Komunikat `eventplan.done.changed` o odmowie mówi to
wprost, więc to nie błąd, tylko niespójność.
*Poprawka:* gdy jest `planDraft`, nie wołać `markSeen`. Linia `#planSaved` pokazuje wtedy zwykły tekst, a znacznik czeka, aż DJ zobaczy
prawdziwy plan. Test: render z flash `planDraft` → `verify(plans, never()).markSeen(…)`.

**P4 — `EventPlanIT` nie pokrywa przypadków brzegowych nowego SQL.** `EventPlanIT.java:117-142`.
- „Inna impreza” (`:141`) pyta o `"ZZZZZ"`, który nie ma żadnych wydarzeń, więc nie sprawdza filtra. Potrzebna jest druga impreza z
  własnym zapisem gospodarzy: `hostChanges(pierwsza)` nie może jej zawierać, i odwrotnie.
- Kolejność i limit (`ORDER BY plan_saved_at DESC, id LIMIT ?`): trzy wydarzenia, `limit` 2, najnowszy pierwszy.
- Granica wieczoru: wydarzenie z wczorajszą datą i `now` o 3:00 dziś ma być na liście, a o 7:00 już nie. Istniejący test sprawdza tylko
  „następny dzień 12:00”.
- „Wyczyść plan” (`clear`), a potem zapis gospodarzy, ma znów dać nowy zapis. Szablon gospodarzy (`startFrom(…, BY_HOSTS)`) też.
Wszystkie te przypadki działają, sprawdziłem to czytając kod, ale żaden test by nie zauważył ich zepsucia. CLAUDE.md wymaga testu w
`*IT` dla nowego SQL tego rodzaju.

**P5 (wzmocnienie, niski priorytet) — „obejrzane” jako wersja, a nie jako zegar.** `EventPlanService.java:398-401`, `:387-388`.
Proponowana zmiana: `SET plan_seen_at = plan_saved_at` i warunek `plan_seen_at IS DISTINCT FROM plan_saved_at`, w `markSeen` i w
`hostChanges`. Znacznik oznacza wtedy dokładnie ten zapis, który był w wierszu w chwili oznaczenia. Teoretyczny przeplot z „Pytania 1” już
nie gubi zmiany, a zapis z `plan_saved_at` wcześniejszym od poprzedniego (dwie transakcje w kolejce blokad) też zostaje „nowy”. Kolumna
zmienia znaczenie na „który zapis obejrzano”, więc trzeba poprawić komentarz V91 w nowej migracji, bo V91 jeszcze nie jest na produkcji, i
w `10-2-migrations.md`. Test w `EventPlanIT`: `markSeen` → `plan_seen_at` równe `plan_saved_at`.

**P6 — jeden atrybut widoku, dwa typy.** `ViewAttributes.java:374-378`, `DjWishesController.java:113-114`, `DjDashboardController.java:248`.
`planHostChanges` jest w panelu `List<HostChange>` (null bez Pro lub WISHES), a na liście wydarzeń `Set<Long>`, który nigdy nie jest null,
także bez Pro. Javadoc opisuje tylko pierwszy przypadek. Bez Pro gospodarze nie zapiszą (`HostController.java:139`), więc skutkiem jest
co najwyżej stary znacznik po wygaśnięciu Pro, widoczny na liście, a nie w panelu.
*Poprawka:* osobna stała, na przykład `PLAN_HOST_CHANGED_IDS` („the list of events: ids of …”), albo poprawiony javadoc. Druga możliwość
to lista z bramką Pro jak w panelu, dla spójności.

## Drobne / wygląd

**D1 — pełna data z sekundami w panelu.** `dashboard.html:325`, `messages_pl.properties:1669`. Tekst „… · 05.12.2026 21:14:00” na 390 px
łamie się w dwie linie (zrzut). Sekundy i rok nic DJ-owi nie mówią. *Poprawka:* krócej, na przykład `Times.weekday` + `Times.clock`
(„sob. 21:14”), albo „dziś 21:14” / „5.12 21:14”. Na stronie planu (`eventplan.saved.*`) pełna data może zostać, bo jest tam spójna z
„Ostatni zapis”.

**D2 — „✏️ zmiany gospodarzy” nie mówi, że chodzi o coś nowego.** `messages_pl.properties:1253`, `messages.properties:1256`. Na liście stoi
obok „📋 plan (6)” i brzmi jak stała cecha wydarzenia, a znika po otwarciu planu. *Propozycja:* PL „✏️ nowe od gospodarzy” albo
„✏️ nowe zmiany gospodarzy”, EN „✏️ new from the hosts”. Wtedy też zgadza się z „✏️ Nowe zmiany gospodarzy” na stronie planu.

**D3 — znacznik na liście łamie się w środku i nie jest linkiem.** `wishes.html:95-96`. Na 390 px „✏️ zmiany / gospodarzy” rozpada się na
dwie linie (zrzut `wishes-390.png`). Brak `text-nowrap`, choć „📋 plan (6)” jest krótkie. Żeby zobaczyć plan, trzeba rozwinąć wydarzenie i
dopiero tam kliknąć „📋 Plan imprezy”. *Poprawka:* `text-nowrap` i ewentualnie link do `/dj/wishes/{id}/plan`. Wtedy cel ≥ 44 px, jak przy
linku w panelu.

**D4 — w panelu link jest daleko od tekstu na laptopie i osobno na telefonie.** `dashboard.html:323`
(`justify-content-between`). Na 1280 px „Zobacz plan →” stoi przy prawej krawędzi, ok. 460 px od końca zdania. Na 320 / 390 px jest w
osobnej linii z 44 px wysokości, więc blok ma ok. 120 px. Działa, cel ma 44 px, ale wygląda luźno. *Propozycja:* link zaraz po tekście,
bez `justify-content-between`, albo całe zdanie jako link (jeden cel).

**D5 — `role="status"` na liście renderowanej przy wczytaniu.** `dashboard.html:322`. Region na żywo obecny od początku nie zostanie
ogłoszony, a nadpisuje semantykę `<ul>` (czytnik nie powie „lista, 2 elementy”). *Poprawka:* usunąć `role`. Ewentualnie dodać
`aria-label` z tytułem.

**D6 — dwie prawie te same nazwy klas.** `wishes.html:96` ma `s2p-plan-hosts-changed`, które nie ma reguły w CSS, a `app.css:2133` ma
`s2p-plan-host-changes`. *Poprawka:* usunąć martwą klasę albo użyć jednej nazwy. Komentarz CSS „warm as a thing to read” jest niejasny.
Wystarczy „yellow: something new to read, not an error”.

**D7 — kolor ostrzeżenia.** `app.css:2133`. `--s2p-warning` (żółty) mają też „Zakończ imprezę” i „Użyj list na imprezie”, a karta
„Plan wieczoru” ma akcent `--s2p-action` (niebieski, `:2116`). Zmiana planu to informacja, nie ostrzeżenie. Żółty jest do przyjęcia, bo
wyróżnia „nowe” i ✏️ do niego pasuje. Przy P2 lepiej jednak użyć jednego języka: znacznik w karcie planu w tym samym żółtym, a nie
osobny żółty blok.

Także (bez osobnego numeru): między 0:00 a 6:00 lista wydarzeń nazywa wczorajsze wydarzenie „zakończone” (`today()`), a znacznik nadal przy
nim stoi (`eveningOf`). To spójne z „wieczór trwa do 6:00”, więc nie trzeba nic zmieniać.

## Pytanie 5 — czego brakuje (ocena, bez wdrażania)

- **Znacznik w Ustawieniach przy „Życzenia i plan imprezy”.** Warto, niewielkim kosztem. To jedyna droga do listy wydarzeń, a zapis
  gospodarzy zdarza się zwykle przed imprezą, gdy DJ nie siedzi w panelu. Panel ma już linię, więc wystarczy „✏️” przy wejściu. Jedno
  `hostChanges(…, 1)`, gdy `access.may(WISHES)`.
- **Linia w panelu przez poll.** Nie warto. Poll kolejki ma ETag i każda nowa rzecz w nim to koszt na każdym urządzeniu co kilka sekund.
  Zmiana planu przyszłego wydarzenia nie jest pilna w trakcie innej imprezy. Na dzisiejszy plan poll już mówi („Plan wieczoru się
  zmienił”).
- **Obsługa oznacza zmianę jako obejrzaną dla wszystkich.** Tak jest, bo `markSeen` nie patrzy, kto otwiera (`access.owner()`), a stan
  jest jeden na wydarzenie. Obsługa z WISHES to zwykle drugi DJ albo asystent, który i tak pracuje na tym samym planie, więc wspólny stan
  wystarcza. Stan na osobę wymagałby osobnej tabeli (wydarzenie × osoba), co jest za dużo jak na tę funkcję. Tańszy kompromis to
  oznaczanie tylko przez organizatora. Wtedy jednak obsługa widziałaby znacznik, dopóki DJ nie wejdzie, co też jest mylące. *Rekomendacja:*
  zostawić jak jest, a w `05-1i-wishes.md` wprost napisać, że „obejrzane” jest jedno dla imprezy.
- **E-mail lub push do DJ-a po zapisie gospodarzy.** Nie teraz. Przy P1–P2 znacznik wystarczy, a push dla zmian, które mogą przychodzić
  seriami (limit `HOST_SAVES_PER_WINDOW`), wymagałby skupiania w paczki.

## Sprawdzone, bez uwag

- **Migracja V91** (`V91__event_plan_seen.sql`). `ADD COLUMN … timestamptz` bez DEFAULT i NOT NULL to zmiana samych metadanych, z krótką
  blokadą ACCESS EXCLUSIVE na małej tabeli. Nie przenosi wierszy. `ddl-auto=validate` jest w porządku, bo encja nie mapuje kolumny, a
  dostęp jest tylko przez `JdbcTemplate`. Stara wersja aplikacji działa przy nowej kolumnie, więc wycofanie jest bezpieczne. Po wdrożeniu
  wcześniejsze zapisy gospodarzy pokażą się raz jako nowe, ale tylko dla wydarzeń od dzisiejszego wieczoru. Komentarz migracji to opisuje.
  `MigrationIT` jest zielony.
- **Zapytania.** `hostChanges` ma `party_code = ? AND event_date >= ?`, czyli zakres po `idx_wish_event_party_date`, impreza ma co najwyżej
  `MAX_EVENTS` wierszy, a `LIMIT` jest. Panel wykonuje jedno zapytanie przy wczytaniu strony i nie dodaje nic do pollu. Lista wydarzeń ma
  jedno zapytanie więcej. `markSeen` pisze tylko wtedy, gdy jest nowe.
- **„Wyczyść plan”** zeruje `plan_saved_*`, a `plan_seen_at` zostaje. Następny zapis gospodarzy ma `now()` > `plan_seen_at`, więc jest
  nowy. Zapis DJ-a i szablon DJ-a dają `plan_saved_by = 'dj'`, czyli nic nowego. Szablon gospodarzy daje `'hosts'`, czyli nowe. Odmowa
  zapisu (CHANGED, TOO_MANY, GONE) nic nie pisze.
- **`eveningOf` a `WishService.today()`.** Panel i lista używają tego samego `eveningOf`, a różnica z „zakończone” jest opisana wyżej.
- **Strona planu bez Pro** (tylko do odczytu) też oznacza zmianę jako obejrzaną. To w porządku, bo DJ ją widzi.
- **`messages*.properties`.** Nowe linie są czystym ASCII z `\uXXXX`. `git ls-files --eol` pokazuje `i/lf w/lf` dla obu plików i bez
  zmian. `git diff --stat` daje +4 / −0 w każdym. `05-1i-wishes.md` i `10-2-migrations.md` zachowują CRLF w nowych liniach.
- **Komentarze** mówią „dlaczego” (dlaczego nie przez poll, dlaczego `markSeen` pisze tylko gdy nowe). Odwołania „(V91)” są w stylu reszty
  kodu. Historii („kto i kiedy”) nie ma.
- **Dokumentacja.** `05-1i-wishes.md` ma pełny akapit, `10-2-migrations.md` wiersz V91, a SESSION_HANDOFF mieści się w 4 liniach.
  Kolejność wierszy w tabeli `10-2` (V83, V90, V91, V89 …) była pomieszana już wcześniej.
- **Wygląd.** Na 320 / 390 / 1280 px nic nie przewija się w bok. Link „Zobacz plan →” ma 44 px. Nazwa wydarzenia łamie się
  (`text-break`), a długa nazwa nie rozpycha strony.

## Poprawione (2026-12-06, „popraw wszystko”)

Na gałęzi `claude/bold-carson-itego4`: `claude/optimistic-shannon-ukbc61` scalona, a na niej poprawki.

- **P1**: „✏️ Nowe zmiany gospodarzy, …” jest na górze strony planu (`event-plan.html`, `#planHostsNew`, pod nazwą wydarzenia). Linia
  `#planSaved` na dole jest znów taka jak na `main`. Test: napis jest przed `#planForm`.
- **P2**: zmiana dzisiejszego wydarzenia nie ma już osobnej linii. Jest znacznik „✏️ nowe od gospodarzy” w nagłówku karty
  „Plan wieczoru” (`#planCardHostsChanged`, `PLAN_TONIGHT_HOSTS_CHANGED`). Inne wydarzenia nadal mają linię nad kolejką (do 3, kontroler
  pyta o 4 i odfiltrowuje dzisiejsze). Test z dwoma zmianami i planem na dziś.
- **P3**: nad szkicem odmówionego zapisu (`planDraft`) nie ma `markSeen`. Test: `never()`.
- **P4**: w `EventPlanIT` doszły testy: druga impreza z własną zmianą, kolejność i limit, granica 6:00 (3:00 / 7:00), „Wyczyść plan” i
  szablony DJ-a / gospodarzy.
- **P5**: `markSeen` ustawia `plan_seen_at = plan_saved_at`, a oba zapytania używają `IS DISTINCT FROM`. Komentarz V91 (migracja jeszcze
  niewydana) i wiersz w `10-2-migrations.md` opisują nowe znaczenie. Test `seen_isTheSaveThatWasSeen_notTheClock` był czerwony na starym
  SQL, zanim stał się zielony.
- **P6**: lista wydarzeń ma osobny atrybut `PLAN_HOST_CHANGED_IDS`. Bez Pro znacznika nie ma (test z `Plans.enforced()`). Javadoc
  `PLAN_HOST_CHANGES` mówi już tylko o panelu.
- **D1**: w panelu jest dzień i godzina (`Times.day` + `Times.clock`, „05.12 21:14”).
- **D2**: „✏️ nowe od gospodarzy” / „✏️ new from the hosts”.
- **D3**: na liście znacznik to link do planu, z `text-nowrap`.
- **D4**: link „Zobacz plan →” stoi zaraz po zdaniu.
- **D5**: zamiast `role="status"` jest `aria-label`.
- **D6**: martwa klasa usunięta, wszędzie jest teraz `s2p-plan-host-new`, a komentarz CSS poprawiony.
- **D7**: znacznik w karcie ma ten sam żółty kolor.
- **Pytanie 5**: przy „Życzenia i plan imprezy” w Ustawieniach jest „✏️” (z ukrytym tekstem dla czytnika, `PLAN_HOSTS_CHANGED_ANY`,
  z Pro i WISHES). W `05-1i-wishes.md` jest napisane wprost, że „obejrzane” jest jedno dla imprezy. Bez pollu i bez push.

Testy: unit **1733 / 0**; `it -t EventPlanIT,MigrationIT` **42 / 0**. Audyt objął 26 stron (`dashboard-host-changes`, `dashboard-plan`,
`wishes*`, `event-plan*`, `settings*`) × 3 szerokości: bez przewijania w bok i bez błędów. Jest tylko znany wcześniej „Szczegóły” (36 px).
Zrzuty 390 / 1280 px panelu, góry strony planu i listy wydarzeń obejrzane.
