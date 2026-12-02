# Przegląd 2026-12-02 — impreza bez drukarki: kod wpisany ręcznie (`claude/party-code-by-hand`)

Zakres: `git diff origin/main...origin/claude/party-code-by-hand` — `a21acf0` „A party without a printer: the code typed on the
landing page, any case; new codes without O, I, 0, 1” (plus merge `main` i wpisy handoffu). Bez PR-a. Przeczytany cały diff kodu,
szablonów, CSS, tekstów i `docs/context` (04-1a, 05-1a, 05-1d, 05-2, 06-7, 11-12). Testy w kopii repo (`tools/check.py`), audyt
`tools/page_audit.py --shots` (320 / 390 / 1280 px), do tego własne strony do audytu i zrzutów, których testy nie renderują
(strona główna z każdym z trzech komunikatów, 404 kodu `/p/ZZZZZ`, panel z rozwiniętym „Nie masz drukarki?” —
renderowane prawdziwym `SpringTemplateEngine` w kopii, nie w repo) i pomiar kontrastu w headless Chromium.

## Wynik w skrócie

Pomysł jest dobry i zrobiony starannie: `PartyCodes.typed` przepuszcza tylko `[A-Z0-9]{1,10}`, więc przekierowania
(`/p/{KOD}`, `/?partyCode=…#guestCode`) nie dają open redirectu, a `?partyCode=` nie wpisze do strony nic poza takim kodem;
formularz to GET bez tokenu CSRF i bez sesji (testy z `SecurityConfig` to pokazują); `/p/**` w `SecurityConfig` obejmuje też `/p`;
nowe kody bez O, I, 0, 1 nie psują `lockKey` (podzbiór `CHARACTERS`), stare kody działają. Testy sprawdzają zachowanie, żaden
nie jest pusty. Teksty w obu językach, escape'y `\uXXXX` poprawne, polskie teksty bezosobowe w sensie `ImpersonalPolishTextsTest`
(tryb rozkazujący jak w „Pokaż gościom kod QR”).

**Jeden błąd przed merge'em:** na stronie 404 kodu etykieta „Jesteś gościem? Wpisz kod imprezy” jest niewidoczna (kontrast
1,08 : 1) — gość widzi samo pole z błędnym kodem i „Wejdź”, bez słowa, co z tym zrobić (B1). Do poprawy przed merge'em warto też
P1 (każdy błędny kod liczy się jako odwiedzina strony głównej) i P2 (niejasna podpowiedź O/0). Reszta może poczekać.

Testy: unit **1680 / 0**; browser **546 / 547** — nie przechodzi tylko `kiosk-full-fits-820x1180`, jak na `main` (przegląd
2026-12-01); audyt 28 stron × 3 szerokości (`landing-*`, `dashboard*`, 10 stron przeglądu): **bez przewijania w bok i błędów
konsoli**, małe cele dotyku tylko stare („Szczegóły” 36 px, linki harmonogramu) — żaden z tej zmiany. „Wejdź”, pole kodu i
`summary` „Nie masz drukarki?” mają na telefonie ≥ 44 px (summary 45 px; na 1280 px 21 px — tam mysz, jak w reszcie aplikacji).

## Uwagi

| # | Waga | Gdzie | Co | Propozycja |
|---|------|-------|----|------------|
| B1 | **błąd** | `templates/error.html:31-34`, `fragments/components.html:447`, `static/css/app.css:817-818` | Etykieta formularza na stronie błędu ma kolor Bootstrapa `rgb(33,37,41)` na karcie `rgb(30,30,30)` — **1,08 : 1**, praktycznie niewidoczna (zrzuty `error-404-code-pl-390.png`, `-1280.png`). Na stronie głównej kolor daje `.s2p-guest-code`, na `.page-error` nic. Gość z literówką w adresie widzi „Ten kod imprezy nie istnieje…”, a pod tym nieopisane pole z tym samym kodem; „Błąd 404” stoi zaraz pod polem jak jego podpis. Testy tego nie widzą: strony 404 nie ma w `target/browser-harness`, więc audyt jej nie ogląda. | `.s2p-party-code-form .form-label { color: var(--s2p-text); }` (dla obu miejsc, nie tylko `.page-error`) i odstęp przed „Błąd 404” (`.page-error .s2p-party-code-form { margin-bottom: 1rem }`). `HtmlLangDeclarationTest.aCodeThatIsNoParty_offersTheCodeOnceMore` niech zapisuje stronę do `browser-harness/error-404-code.html` (oraz `GuestPageRenderTest` stronę główną z notką, np. `landing-pl-code-unknown.html`) — wtedy `check.py audit` obejmie oba stany. |
| P1 | do poprawy | `controller/HomeController.java:47-50` | Licznik odwiedzin (`SiteCounter`, V40: „ile osób przychodzi z posta, w jakim języku”) liczy każde `GET /` niezalogowanego — teraz także każdy powrót z błędnym kodem (`/?partyCode=…`). Gość, który pomyli się trzy razy, to trzech „odwiedzających stronę dla DJ-ów”. Pierwszego wejścia gościa nie da się odróżnić, powrotów — tak. | `if (!loggedIn && partyCode == null)`; w `LandingPageSessionWebTest` (albo osobnym teście) `verify(siteCounter, never())` dla `/?partyCode=X7Q2Z`. |
| P2 | do poprawy (tekst) | `messages_pl.properties:214`, `messages.properties:215` (`partycode.lookalike`) | „O i 0 oraz I i 1 łatwo pomylić — spróbuj drugiego znaku.” — „drugiego znaku” czyta się jak „drugiego znaku kodu”; gość nie wie, co zmienić. Do tego nowe kody nie mają O/0/I/1, więc podpowiedź pomaga tylko przy starych kodach — a wtedy serwer może zrobić to sam. | Tekst: „Nie ma imprezy z kodem {0}. Litera O i zero oraz litera I i jedynka łatwo się mylą — spróbuj wpisać je na odwrót.” / EN „…The letter O and zero, the letter I and one look alike — try them the other way round.” Później (może poczekać): w `byTypedCode`, gdy kod ma O/0/I/1, jedno zapytanie `party_code IN (…)` o warianty (≤ 2⁵ = 32, ograniczone), przy dokładnie jednym trafieniu przekierowanie od razu. |
| P3 | do poprawy (czytelność dla DJ-a) | `templates/dashboard.html:753-765`, `messages_pl.properties:553,555` | (a) „Wyślij gościom link — na grupę albo SMS-em.” — w rozwiniętej liście nie ma ani linku, ani przycisku; „Kopiuj link” jest wyżej, ale DJ czytający listę go nie łączy z tym punktem. (b) „Napisz kod mazakiem na kartce — goście otworzą www.scan2play.com.pl i go wpiszą: **7K2XB**” — wyróżniony jest tylko kod; łatwo napisać na kartce sam kod, bez adresu, a bez adresu gość nie ma gdzie go wpisać. Na pytanie „czy DJ wie, co napisać na kartce” — nie do końca. | (a) „Wyślij gościom link (przycisk „Kopiuj link” wyżej) — na grupę albo SMS-em.” albo mały przycisk kopiowania w tym punkcie (`data-copy-target="partyLinkInput"`, już działa). (b) Pokazać wprost, co ma być na kartce — dwie linie w ramce: `www.scan2play.com.pl` / `kod: 7K2XB`, z tekstem „Napisz na kartce mazakiem:”. |
| P4 | do poprawy (wygląd) | `templates/dashboard.html:760-762` (`#noPrinterTv`) | Link „📺 Ekran na TV” ma domyślny niebieski Bootstrapa `#0d6efd`: **4,02 : 1** na `#161616` (poniżej 4,5 : 1 dla małego tekstu) i jako jedyny w panelu nie jest w kolorach aplikacji (obok cyjanowe „Pierwszy raz? Zobacz, jak to działa”). | `class="link-info"` jak inne linki w tekście albo `btn btn-sm btn-outline-light` jak ten sam link w karcie QR (`dashboard.html:228`). |
| P5 | do decyzji właściciela | `templates/landing.html:28-32`, `fragments/components.html:453` | Ramka gościa stoi przed logo i tytułem: na 390 px przesuwa tytuł o ok. 150 px, na 1280 px ok. 110 px (zrzuty `landing-pl-320.png`, `landing-pl-1280.png`). Mieści się i nie przewija w bok, ale pierwszy wypełniony cyjanowy przycisk, jaki widzi DJ, to gościnne „Wejdź”, w tym samym kolorze co „Zbieraj prośby gości”. | „Wejdź” jako `btn-outline-light` (jeden główny przycisk na ekranie). Na `lg` można ramkę przenieść w prawy górny róg obok „Cennik / Polski / English”, żeby logo i tytuł wróciły na górę. |
| P6 | drobiazg | `templates/error.html:13,33,51` | `guestPage` obejmuje każdy 404 pod `/p/{X}/…`, więc także 404 podstrony istniejącej imprezy (np. nieistniejąca prośba) — znika link powrotu, zamiast niego formularz z poprawnym kodem (jedno „Wejdź” prowadzi tam samo, więc nie szkodzi). Strona 404 nie daje też podpowiedzi O/0, którą daje strona główna. | Zostawić; ewentualnie `note` = `'lookalike'` przy `PartyCodes.hasLookalikes(code)` — ale wtedy tekst nie powinien powtarzać „Nie ma imprezy z kodem…” (już jest w opisie). |
| P7 | drobiazg (docs) | `docs/context/05-2-guest-flow.md:49`, komentarz `templates/error.html:49` | „the landing page is for DJs” — teraz ma na górze formularz gościa. 05-2 nie wspomina też przekierowania `/p/{kod}` małymi literami ani formularza na 404 (11-12 i 05-1a tak). 06-7 nie wymaga zmian (nie wylicza klas). | Jedno zdanie w 05-2 przy stronie gościa; w komentarzu `error.html` „the landing page is mostly for DJs (a guest's code form at its top)”. |
| D1 | drobiazg | `test/.../DashboardPageRenderTest.java:217-218` | Nowy helper `noPrinter` wstawiony między javadoc metody `element` a nią samą — dwa javadoci pod rząd, `element` straciła opis. | Przenieść `noPrinter` pod `element`. |
| D2 | drobiazg | `templates/fragments/components.html:438-445` | Fragment `partyCodeForm` stoi pod banerem „Footer Fragment — Scan2Play's legal pages”, który opisuje stopkę niżej. | Przenieść formularz nad baner. |
| D3 | drobiazg | `util/PartyCodes.java:17` | `[\s\-]` bez `UNICODE_CHARACTER_CLASS` nie łapie twardej spacji (U+00A0) ani spacji z komunikatorów w środku kodu — „7K2 XB” skopiowane z Messengera bywa „invalid”. Kropka na końcu („7K2XB.”) też daje „invalid”, a pole wraca puste (to celowe — nic spoza kodu nie wraca na stronę — ale gość nie widzi, co wpisał). | `Pattern.compile("[\\s\\p{Z}\\-.]+")`; test z `"7K2 XB"` i `"7K2XB."`. |
| D4 | drobiazg | `controller/GuestController.java:95-99` | Przekierowanie małych liter gubi parametry (`/p/abc12?lang=en` → `/p/ABC12`). Dotyczy tylko adresu wpisanego ręcznie, więc rzadkie. | Dopisać `request.getQueryString()` po stałej ścieżce (bez ryzyka open redirectu — host i ścieżka są nasze) albo zostawić. |
| D5 | uwaga (bez zmian) | `util/CodeGenerator.java:18` | Odpada O/I/0/1; przy pisaniu ręcznym mylą się też Z/2, S/5, B/8, G/6, U/V. Usunięcie ich zmniejszyłoby przestrzeń do 22⁵ ≈ 5,2 mln. | Nie zmieniać teraz; wrócić, jeśli właściciel zobaczy takie pomyłki na imprezie. |

## Sprawdzone i w porządku

- **Open redirect / wstrzyknięcie tekstu:** `byTypedCode` (`GuestController.java:70-85`) i `partyIndex` (`:95-99`) przekierowują
  tylko na `/p/` + `[A-Z0-9]{1,10}` albo `/?partyCode=` + to samo; `https://evil.example/x`, `//evil.example`, `<b>…</b>`,
  `7K2XB\evil` dają pusty kod (`PartyCodesTest.whatCannotBeACode_isNone`). `HomeController` przepuszcza `?partyCode=` przez
  `PartyCodes.typed`, a szablon wypisuje go przez `th:text` / `th:value`. Obcy link może co najwyżej pokazać „Nie ma imprezy z
  kodem FREEBEER” — 10 liter i cyfr, bez znaczenia.
- **Sesja:** formularz GET (`CsrfRequestDataValueProcessor` nie dodaje tokenu do GET); `GuestNoSessionWebTest` i
  `LandingPageSessionWebTest` sprawdzają brak `SESSION` dla `/p?code=`, `/p/ended`, `/?partyCode=…`.
- **`SecurityConfig.java:243`:** `"/p/**"` (PathPattern) pasuje też do `/p`; test z zaimportowanym `SecurityConfig` dostaje
  przekierowanie na `/`, nie na logowanie.
- **Wydajność i zgadywanie:** jeden wpisany kod = jedno zapytanie po unikalnym indeksie (`findByPartyCode`), istniejąca impreza z
  cache `getSettings`; nieistniejących się nie cache'uje — tak samo jak dotąd przy `GET /p/{kod}` (404). Wyrocznia „jest / nie
  ma” istniała już (200 vs 404), nowa ścieżka jej nie poszerza; 32⁵ ≈ 33,5 mln kodów. Limitu zapytań na `/p/**` nie ma ani przed,
  ani po tej zmianie — temat na osobno, jeśli kiedyś w logach pojawi się skanowanie.
- **Kody:** `NEW_CODE_CHARACTERS` ⊂ `CHARACTERS` (test), więc `SongRequestCommandService.lockKey` bez zmian; `changeCode`
  („Nowy link”) też idzie przez `freshCode`. Rachunek w `CodeGeneratorTest` (raz na ~6 700 przebiegów) się zgadza.
- **Teksty:** oba pliki, wszystkie klucze w obu, escape'y poprawne, końce linii bez zmian (LF jak cały plik); placeholder
  „np. 7K2XB” sam nie ma O/I/0/1. Komentarze mówią „dlaczego”, bez historii.
- **Testy:** każdy nowy test sprawdza zachowanie (przekierowania, notkę, kolejność na stronie, `details` bez `open`, adres strony,
  32 znaki w użyciu). Brakuje: P1 (licznik), stron 404 i strony głównej z notką w `browser-harness` (B1).

## Zrzuty (`review-2026-12-02-shots-party-code/`)

- `landing-pl-320.png`, `landing-pl-1280.png` — strona główna bez komunikatu (góra strony);
- `landing-lookalike-pl-390.png`, `landing-invalid-pl-390.png` — z komunikatem;
- `error-404-code-pl-390.png`, `error-404-code-pl-1280.png` — 404 kodu `/p/ZZZZZ`: niewidoczna etykieta (B1);
- `dashboard-noprinter-pl-320.png`, `-390.png`, `dashboard-noprinter-en-1280.png` — pusta kolejka z rozwiniętym „Nie masz
  drukarki?” (kod w harnessie to `HARN1`, adres `localhost:8080`; emoji drukarki w kontenerze bez czcionki emoji jest jednobarwne).
- po poprawkach (`po-*.png`): `po-error-404-code-pl-390.png`, `-1280.png` (etykieta widoczna, „Wejdź” obrysowany, odstęp przed
  „Błąd 404”), `po-landing-pl-code-390.png`, `po-landing-pl-1280.png` (nowa notka O/0, I/1; „Wejdź” obrysowany),
  `po-dashboard-noprinter-pl-320.png`, `po-dashboard-noprinter-en-1280.png` (kartka: adres nad kodem; link TV w kolorze aplikacji).

## Poprawki (2026-12-02, na prośbę właściciela: „popraw wszystko, co możesz”)

| # | Co zrobione |
|---|-------------|
| B1 | `app.css`: `.s2p-party-code-form .form-label { color: var(--s2p-text) }` dla obu miejsc formularza (było tylko na stronie głównej, przez `.s2p-guest-code`), odstęp `margin-block` przed „Błąd 404”. Kontrast etykiety na 404: 1,08 → ok. 13 : 1 (`rgb(224,224,224)` na `#1e1e1e`). Strony `error-404-code.html` (`HtmlLangDeclarationTest`) i `landing-{pl,en}-code.html` (`GuestPageRenderTest`) trafiają do `browser-harness`, więc `check.py audit` je ogląda. |
| P1 | `HomeController`: licznik tylko przy `partyCode == null`; test `LandingPageSessionWebTest.aGuestSentBackWithACode_isNotCountedAgain`. |
| P2 | Zrobione oba: serwer sam próbuje odczytów z zamienionymi O/0, I/1 — `PartyCodes.lookalikeReadings` (≤ 31 kodów, tylko dla kodu ≤ 5 znaków), jedno zapytanie JPQL `PartySettingsRepository.findExistingCodes` (`IN`, po unikalnym indeksie), `PartySettingsQueryService.lookalikeParty`: przy dokładnie jednym trafieniu `GET /p?code=` przekierowuje od razu, przy dwóch lub zera — powrót z notką. Notka mówi teraz, że zamiany sprawdzono: „Nie ma imprezy z kodem {0} — także po zamianie O na 0 i I na 1 (i odwrotnie). Sprawdź go na plakacie, kartce albo ekranie na imprezie.” (EN analogicznie). `PartyCodes.hasLookalikes` usunięte (nieużywane). Testy: `PartyCodesTest`, `PartySettingsQueryServiceTest`, `GuestNoSessionWebTest`, `LandingPageSessionWebTest`, nowy `PartyCodeLookalikeIT` (prawdziwy PostgreSQL). |
| P3 | „Wyślij gościom link — na grupę albo SMS-em (przycisk „Kopiuj link” wyżej).”; kartka narysowana tak, jak ma wyglądać (`#noPrinterSheet`, ramka przerywana): adres strony, pod nim „kod: **7K2XB**”; tekst „Napisz mazakiem na kartce adres i kod — goście otworzą stronę i wpiszą kod:”. Nowy klucz `dashboard.noprinter.sheet.code`. |
| P4 | `#noPrinterTv` z `class="link-info"` — `#0dcaf0`, jak reszta linków panelu. |
| P5 | „Wejdź” jako `btn-outline-light`. Po decyzji właściciela (propozycja z czatu): na telefonie ramka zostaje na górze pod „Cennik / Polski / English” (gość przychodzi z telefonem); od `lg` bez ramki, jedna linia w nagłówku po lewej — „Jesteś gościem? Wpisz kod imprezy [pole] Wejdź” — więc logo i tytuł wracają na górę (tytuł na 1280 px: 192 px od góry zamiast ok. 300); z notką po błędnym kodzie pełna ramka na każdej szerokości. Formularz w slocie `.s2p-guest-code-slot` (cała linia, więc zawsze pod linkami na telefonie). Scenariusze `landing-guest-code-phone`, `-wide` (czerwony przed zmianą), `-noted-wide`; zrzuty `po-p5-*.png`. |
| P6 | Formularz tylko dla 404 samego `/p/{kod}` (dokładnie dwa człony ścieżki, `error.html`); 404 podstrony imprezy (`/p/{kod}/request/5`) ma z powrotem „Spróbuj ponownie” prowadzące do imprezy — asercja w `HtmlLangDeclarationTest`. Przycisk „Wejdź” na 404 przechodzi przez `byTypedCode`, więc zamiany O/0, I/1 działają też stamtąd. |
| P7 | 05-2 (strona główna „mostly for DJs”, małe litery, 404 z formularzem), 05-1d (kartka), 11-12 (warianty, zapytanie przy przekierowaniu, licznik), komentarz w `error.html`. |
| D1 | `noPrinter` pod metodą `element`, javadoc wrócił na miejsce. |
| D2 | `partyCodeForm` nad banerem stopki. |
| D3 | `SEPARATORS = [\s\p{Z}\-.]+` — twarda spacja i kropka; testy `"7K2 XB"`, `"7K2XB."`. |
| D4 | Przekierowanie małych liter zachowuje zapytanie, gdy składa się tylko ze zwykłych znaków (`PLAIN_QUERY`: litery, cyfry, `_=&%.+-`, ≤ 200) — `{` (zmienna szablonu dla `RedirectView`) ani `/` nie przechodzą; testy `?lang=en`, `?x={lang}`, `?next=//evil.example`. |
| D5 | Bez zmian: znaki nowych kodów zostają (33,5 mln kodów). Gdyby na imprezach widać było pomyłki Z/2, S/5, B/8, G/6 — dopisać te pary do `PartyCodes.lookalikeReadings` (zapytanie dalej ≤ 31 kodów), nie zmieniać alfabetu. |

Testy po poprawkach: unit **1683 / 0**; it **282 / 0** (+ `PartyCodeLookalikeIT` 1 / 0; w kontenerze hasło `postgres` ustawione na
`1111` z profilu `local`); audyt `error-404`, `landing-*`, `dashboard*` — 21 stron × 3 szerokości, bez przewijania w bok i błędów,
małe cele tylko stare; browser **546 / 547** (jak przed poprawkami: czerwony tylko `kiosk-full-fits-820x1180`, ten sam co na `main`).

Po P5 / P6: unit **1683 / 0**; browser **549 / 550** (czerwony tylko `kiosk-full-fits-820x1180`, jak na `main`); audyt
`landing*`, `error*` — 9 stron × 3 szerokości, bez przewijania w bok i błędów; szerokości 320 / 390 / 992 / 1280 bez przewijania.
