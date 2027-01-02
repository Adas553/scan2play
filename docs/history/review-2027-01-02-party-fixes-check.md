# Czy problemy z pierwszej imprezy są naprawione — sprawdzenie PR #386, 2027-01-02

Sprawdzony commit: `1b2c98b6` (PR [#386](https://github.com/Adas553/scan2play/pull/386)), porównany z `d44717c0`. PR jest **otwarty,
niescalony i niewdrożony**: produkcja działa na `d44717c0` od 1.01.2027 11:05. Testy na GitHubie (jednostkowe, baza, przeglądarka)
są dla `1b2c98b6` zielone, więc całego zestawu nie puszczałem. Kod bez zmian.

**Jak sprawdzałem.** Stara i nowa wersja działały obok siebie, każda z własną jednorazową bazą, z przesuwanym zegarem i atrapą AI. Z logów
produkcji odtworzyłem prawdziwy ruch z 28.12–2.01: 470 próśb, 927 głosów, odpytania panelu i wdrożenia o ich prawdziwych godzinach.
Pojedyncze problemy odtwarzałem osobno, w prawdziwej przeglądarce (390 i 1280 px).

Oznaczenia: **[O]** odtworzone na obu wersjach, **[N]** zobaczone tylko na nowej, **[P]** odczytane z produkcji, **[K]** tylko z kodu.
Godziny są polskie.

## 1. Odpowiedź

**Czy wszystkie problemy są naprawione? Nie wszystkie, ale prawie wszystkie techniczne tak.** Zniknęły przepadające głosy, strony
błędu i panel pobierający całą listę co 3 sekundy, a DJ może wreszcie przyjąć piosenkę odrzuconą przez AI. Najważniejszy problem,
znikająca lista, jest naprawiony **częściowo**: DJ, który zrobi dokładnie to samo, znowu straci zebrane piosenki. Tym razem zobaczy
ostrzeżenie dzień wcześniej i odzyska większość dwoma dotknięciami.

**Czy aplikacja będzie działać lepiej? Tak, wyraźnie, i nic ważnego się nie pogorszyło.** W odtworzonej godzinie imprezy stara wersja
zgubiła 6 z 61 głosów, a nowa żadnego. Do panelu DJ-a poszły 4 MB zamiast 2,4 GB. PR warto scalić teraz: dopóki działa stara wersja,
listę kasuje każde wdrożenie, a nie tylko noc.

## 2. Wszystkie problemy

### Z części 1

| # | Problem | Jak było | Jak jest | Ocena |
| --- | --- | --- | --- | --- |
| 1 | Skasowana lista | Wdrożenia zabrały 241 próśb i 961 głosów, bez słowa dla DJ-a (na produkcji 243 próśb) | Wdrożenie nie zabiera nic. Noc nadal zabiera wszystko, co czeka ponad dobę. Żółta linia uprzedza, „↩ Przywróć wszystkie” oddaje cały dzień | **Częściowo** [O] |
| 2 | Panel pobiera całą kolejkę | 0 odpowiedzi „bez zmian” na 1996, 1201 MB | 95% odpowiedzi 204, 2,2 MB. Lista nie podmienia się, gdy nic się nie zmieniło | **Naprawione** [O] |
| 3 | Głos → 403 | Głos przepada, drugie dotknięcie też | Strona sama pobiera świeży token i głos się liczy. Bez JavaScriptu powrót na stronę imprezy | **Naprawione** [O] |
| 3 | „⇄ Wymień” w bingo → 403 | Błąd za każdym razem | Strona wczytuje się z nową kartą, druga próba działa | **Naprawione** [O] |
| 4 | GET na adresie wyniku → 405 | Strona „Ups”, u gościa i na kiosku | Powrót na stronę imprezy albo kiosku | **Naprawione** [O] |
| 5 | Brak decyzji AI w logu | Nic nie da się policzyć | Jedna linia na prośbę. Liczby z logu zgodziły się z bazą | **Naprawione** [O] |
| 6 | DJ nie cofnie odmowy AI | Brak przycisku, DJ wpisuje ręcznie | „✓ Przyjmij” w historii. Następny gość dokłada głos, choć AI znów odmawia | **Naprawione, dopóki piosenka czeka** [O] |
| 7 | AI zamienia wybraną piosenkę | „Akcent – Gwiazda” → „Przez twe oczy zielone” | Zostaje wybór gościa. Ale inni goście i TV jej nie widzą, dopóki AI raz nie nazwie jej dobrze | **Naprawione, z ceną** [O] |
| 8 | Duety dzielą głosy | Osobne pozycje | Ten sam tytuł i wspólny wykonawca to jedna pozycja. Sam tytuł bez wykonawcy nadal stoi osobno | **Częściowo** [O] |
| 9 | Gość zapominany po 30 min | Po 35 min znikają „moje prośby” i można głosować drugi raz | Pamięta przez 24 h (sprawdzone po 35 min, 6 h i 23 h) | **Naprawione** [O] |
| 10 | Podpowiedź „Wydarzeń” | Brak | Świadomie niezrobione. Jest link z żółtej linii, ale zebranych piosenek nie da się tam przenieść | **Niezrobione** [N, K] |
| 11 | 97 próśb z jednego telefonu | DJ tego nie widzi | Świadomie niezrobione. Zmiana 9 daje tylko podstawę: telefon jest rozpoznawany przez dobę | **Niezrobione** [K] |
| 12 | Konto i `fbclid` w logach | Pełny identyfikator i adres | Ostatnie 4 znaki identyfikatora [K], adres bez parametrów [O] | **Naprawione** |
| 13 | Wpisy CSP od Facebooka | Zasłaniają prawdziwe | Pomijany jest tylko ten jeden skrypt, inne nadal widać | **Naprawione** [O] |
| 14 | Okno wdrożeń | Czwartek 31.12.2026 wieczorem przepuszczony | Zablokowany od 18:00 do 6:00. Tak samo wieczory przed innymi świętami (sprawdzone 2026–2030) | **Naprawione** [O] |

**Do punktu 1, ten sam DJ.** Kolumny pokazują, ile próśb / głosów czeka.

| Kiedy | Stara wersja | Nowa, DJ robi to samo | Nowa, DJ przywraca |
| --- | --- | --- | --- |
| 28.12 19:50 | 143 / 625 | 142 / 613 | 142 / 613 |
| 29.12 18:50 | 227 / 832 | 223 / 763, żółta linia: „152 prośby znikną dziś w nocy” | tak samo |
| 29.12 19:10 i 22:42, wdrożenia | **−158 / −775** | bez strat | bez strat |
| 30.12 4:40, noc | bez strat | **−152 / −694** | **−152 / −694** |
| 30.12 17:06, DJ przywraca dzień | nie ma jak | — | **+139 / +597** |
| 30.12 22:15 i 22:28, wdrożenia | **−83 / −186** | bez strat | bez strat |
| 30.12 23:30, DJ czyści resztę | −101 / −160 | −184 / −306 | nie czyści |
| 31.12 4:40, noc | bez strat | bez strat | **−84 / −181**, potem przywrócone |
| **31.12 21:30, początek imprezy** | **11 / 19** | **11 / 19** | **322 / 903** |

- **Czy znowu straciłby listę?** Tak, o 4:40 zamiast przy wdrożeniu.
- **Czy zauważyłby ostrzeżenie?** Raczej tak. 29.12 otwierał panel wiele razy, a linia stoi nad kolejką i mieści się na pierwszym ekranie telefonu.
- **Czy wiedziałby, co zrobić?** Raczej nie. Linia nie mówi, jak zatrzymać piosenki, i nie mówi, że da się je przywrócić. Jedyny link
  prowadzi do „Wydarzeń”, do których zebrane piosenki nie przejdą. Następnego dnia nad kolejką nie ma słowa o tym, że 152 prośby zniknęły.
- **Czy łatwo odzyskać?** Tak, jeśli zajrzy do historii: przycisk jest na pierwszym ekranie, dwa dotknięcia i potwierdzenie. Przywrócone
  piosenki zostają co najmniej dobę, więc przywrócone dzień przed imprezą dotrwają do jej końca.
- **Nie wraca 13 piosenek z 97 głosami** *(nowe)*. To te najbardziej lubiane: ktoś poprosił o nie ponownie po czyszczeniu, więc nowa pozycja
  już czeka, a stare głosy zostają w historii. „Pragnienie miłości” czeka z 1 głosem, a 13 zostało w historii. Podobnie „Kryzysowa narzeczona” i „Temperatura”.

**Do punktu 3.** Odtworzone dokładnie jak w raporcie: dwa wczytania strony naraz po wygaśnięciu sesji, jedno bez ciasteczka, drugie ze starym.
Stara wersja: 403, 403 i głos stracony. Nowa: 403, świeża strona w tle, 200 i głos policzony. W logu nadal będzie więc pojedyncze 403
przed udanym głosem. To nie jest strata.
Kto tylko otworzy stronę i pierwszą prośbę wyśle po ponad 30 minutach, w obu wersjach wraca na stronę z zachowanym tekstem i wysyła drugi raz.

**Do punktu 5.** Z samego logu policzyłem w odtworzeniu 447 przyjętych, 22 odrzucone, 150 nazw innych niż wpisał gość, 32 głosy zamiast nowej
pozycji i 187 próśb zabranych przez automat. Są też odmowy z limitu (własny gościa, imprezy, kiosku, sieci). Powód odrzucenia to tylko
jedna z dwóch kategorii: „nie pasuje” albo „niedawno grane”, bez uzasadnienia AI. Nowych danych osobowych nie ma: tekst prośby był w logu wcześniej, a z
dedykacji zapisywana jest tylko długość.

**Do punktu 8.**

| Piosenka | Pozycji wg raportu | Dziś | Uwaga |
| --- | --- | --- | --- |
| Zabiorę Cię Tam | 2 (2 i 3 głosy) | **1, z 2 głosami** | Te 5 głosów to były 2 osoby: po godzinie aplikacja ich nie poznała i zagłosowały drugi raz |
| Kolorowa sukienka | 2 | 1 albo 2 | Łączy się, gdy AI dopisze wykonawcę. Sam tytuł zostaje osobno |
| Pogoda | 2 | 2 | Skolim i parodia innego zespołu. To dwa różne utwory |
| Ekipa – O jak miło | 4 | 1 | Dopisani wykonawcy i „(feat. …)” nie tworzą już osobnej pozycji |
| Zbuntowany anioł | 4 | 1 | Wersja „(Radio Edit)” już nie tworzy osobnej pozycji |
| (Moja) Gwiazda | 3 | 2 | „Gwiazda” i „Moja gwiazda” to różne tytuły |
| Na szczycie | 2 | 2 | Drugą gość wpisał jako „Na szczycie góry” |
| Temperatura, Kryzysowa narzeczona, Pragnienie miłości, Ściernisko, Halo tu Londyn, Kiss cam | 2–3 | 1 | Dodatkowe pozycje tworzyło czyszczenie. Po nim nadal powstają, ale w kolejce stoi jedna |

### Z części 2: problemy bez zadania

| Problem | Stan | Co zrobić |
| --- | --- | --- |
| AI odrzuca dobre piosenki, raz tak, raz inaczej | **Dalej jest.** Prompt bez zmian [K]. DJ może już przyjąć, a log pokaże skalę | Zmierzyć po następnej imprezie, dopiero potem ruszać prompt (M) |
| Przyjęta przez DJ-a piosenka znów odrzucana | **Dalej jest** po zagraniu albo wyczyszczeniu [O] | Pamiętać decyzję DJ-a do końca imprezy (S/M) |
| „Nastrój” dla linku albo jednej litery | **Dalej jest** [O]. Gość czyta prośbę o tytuł lub wykonawcę, więc wie, co robić | Link i jedną literę odrzucać przed AI z jasnym zdaniem (S) |
| Dedykacja ginie z odrzuconą piosenką | **Dalej jest** [O], także po „✓ Przyjmij” [K]. W sylwestra 2 z 10 | Trzymać ją przy odrzuconej i oddać po przyjęciu (S/M) |
| „Zagrane” hurtem na koniec | **Częściowo.** Zniknęła jedna możliwa przyczyna: przycisk przytrzymany dłużej niż 3 s w starej wersji nie działał, w nowej działa [O] | Rozmowa z DJ-em |
| 14 logowań w 4 dni, porzucone na telefonie | **Dalej jest.** „Nie wylogowuj mnie” istnieje od listopada, ale jest domyślnie odznaczone [K] | Rozmowa z DJ-em, potem ewentualnie zaznaczać domyślnie na telefonie (S) |
| Bingo się nie zaczęło | **Dalej jest.** Przy mniej niż 12 różnych wykonawcach strona podaje powód, a log milczy [O]. Że tak było w sylwestra, to wniosek | Jedna linia logu z powodem odmowy (S) |
| Niezamknięta impreza | **Dalej jest** [P]. Strona przyjmuje prośby, ale kolejka i tak czyści się co noc, więc szkoda jest mała | Rozmowa z DJ-em. Planowane zamknięcie już istnieje |
| Głosy z kilku dni zawyżone | **Naprawione przy okazji** przez 9. W odtworzeniu 128 powtórnych głosów mniej [O] | — |
| Historia mówiła „Wyczyszczona przez DJ-a” | **Naprawione przy okazji** [N]. Teraz „Wyczyszczone automatycznie” | — |
| Kiosk i TV wypróbowane i porzucone, mało osób wieczorem | Nie wynika z błędu | Rozmowa z DJ-em |

## 3. Stara i nowa wersja w liczbach

**Godzina imprezy** [O]: 370 próśb czeka, panel otwarty cały czas, 19 telefonów, 26 próśb, 61 głosów, 6 osób wraca po 36–55 minutach,
dwie z nich z podwójnym wczytaniem strony. Głosy liczyłem w osobnym przebiegu bez panelu, resztę w przebiegu z panelem.

| | Stara | Nowa |
| --- | --- | --- |
| Głosy utracone | **6 z 61** | **0** |
| Głosy tej samej osoby policzone drugi raz (próbowano 8) | 4, reszta z błędem 403 | 0 |
| Błędy 403 | 20 | 2, oba naprawione w tle |
| Prośby utracone | 0 z 26 | 0 z 26 |
| Podwójne pozycje (4 duety w danych) | 4 | 0 |
| Odświeżenia panelu bez treści | 0 z 1043 | 959 z 1043 (92%) |
| Przesłane do panelu | 2411 MB | 4,2 MB |
| Odświeżenie panelu, mediana / 95% | 467 / 590 ms | 7 / 453 ms |
| Strona gościa, mediana / 95% | 23 / 33 ms | 21 / 34 ms |
| Głos, mediana / 95% | 19 / 51 ms | 19 / 33 ms |
| Zapytania do bazy | 14 232 | 9 682 |
| Praca procesora | 516 s | 62 s |

**Cztery prawdziwe dni** [O]: odpytania panelu o godzinach z produkcji.

| | Stara | Nowa |
| --- | --- | --- |
| Odpowiedzi bez treści (204) | 0 z 1996 | 1894 z 1996 (95%), w noc imprezy 98% |
| Przesłane do panelu | 1201 MB (na produkcji w tych samych chwilach 1204 MB) | 2,2 MB |
| Na godzinę otwartego panelu | 644 MB | 1,2 MB, z przywróconą listą 2,0 MB |
| Powtórne głosy tego samego telefonu, które się policzyły | o 128 więcej | — |
| Prośby zabrane przy wdrożeniach | 241 | 0 |

Megabajty są liczone na wyjściu z serwera. Telefon DJ-a pobierał mniej, bo Cloudflare kompresował odpowiedzi.

**Przytrzymany palec** [O]: przez 20 s bez zmian stara wersja podmieniła listę 6 razy, czyli przy każdym odświeżeniu. Nowa zrobiła to raz,
przy pierwszym odświeżeniu po otwarciu strony, potem wcale. Nowa prośba pojawia się w obu po 1–3 s.

**Co mogło się pogorszyć:**

| Obszar | Wynik |
| --- | --- |
| Sesje w bazie | 27 zamiast 22 po godzinie z 19 telefonami. To bez znaczenia. Gość, który tylko patrzy, nadal znika po 30 minutach |
| Wspólny telefon lub tablet | Druga osoba przez dobę widzi prośby pierwszej i nie zagłosuje na to samo. Kiosku to nie dotyczy [K] |
| Napisy w panelu | Jedna linia. Gdy nic nie znika, jest szara i krótka |
| Nowe kroki dla DJ-a | Żadnych obowiązkowych. Kto zbiera kilka dni, musi codziennie przywracać listę |
| Czas wysłania prośby (bez AI) | Bez zmian: mediana 46 i 45 ms, 95% 93 i 69 ms |
| Historia pełna wyczyszczonych | 152 wiersze, po 50 na stronie. Czytelna, z jednym przyciskiem na dzień |
| Migracje V98–V101 | Przeszły w 0,05 s na małej bazie |
| Powrót do starej wersji | Działa: stara wstaje na bazie V101, przyjmuje prośby i głosy, potem nowa rusza znowu [O]. Ale stara od razu przy starcie skasuje prośby starsze niż doba |
| **Ponad 400 próśb naraz** | **Ryzyko większe niż dotąd** [N]. Panel czyta 400 najstarszych. Po przywróceniu 398 i 6 nowych próśb DJ nie zobaczył 4 najnowszych, a licznik pokazał „400”. W sylwestra z przywracaniem byłoby najwyżej 333 |

**Czy DJ, który nie zna aplikacji, to zrozumie?**

- **Żółta linia:** co i kiedy zniknie, tak. Co z tym zrobić, nie.
- **„Użyj Wydarzeń”:** słabo. Otwiera formularz nowego wydarzenia i nie mówi, że zebrane piosenki zostają w kolejce.
- **„↩ Przywróć wszystkie (152)”:** tak. Pytanie przed przywróceniem jest jasne, po nim pojawia się „Wróciło do kolejki: 152”.
- **„Inna wersja: Remix”:** tak. Krótki dopisek pod tytułem.

**Produkcja** [P], tylko odczyt: potwierdzone 243 usunięte prośby (133 + 23 + 85 + 2), 6 × 403 na 61 głosów i zero odpowiedzi 304. Odpytań
naliczyłem 2257, a nie 2175. Stara zasada nadal działa: w nocy 2.01 o 4:40 zabrała 33 prośby. Błędów 5xx w tygodniu nie było.

## 4. Co dalej jest nienaprawione

Żaden punkt nie wstrzymuje scalenia.

> **Zrobione tego samego dnia, wszystkie siedem**, na gałęzi tego raportu (na wierzchu PR #386, migracja V102). Opis każdego punktu niżej zostaje
> taki, jaki był przed poprawką. Sprawdzone na uruchomionej aplikacji z przesuwanym zegarem (trzy wieczory, dwie noce o 4:40):
>
> | Punkt | Co jest teraz | Wynik próby |
> | --- | --- | --- |
> | 1 | „Zostaw na kolejną dobę” w żółtej linii | 12 próśb i 19 głosów przed nocą, tyle samo po. Bez kliknięcia następna noc zabiera 12 |
> | 2 | Rano „W nocy 08.01 zniknęło z kolejki 12 próśb. ↩ Przywróć”, przez 3 dni albo do zamknięcia ✕ | Linia znika po przywróceniu |
> | 3 | Przywracana prośba oddaje głosy, napiwki i dedykacje tej, która już czeka | 5 + 2 = 7 i 3 + 1 = 4 głosy. Drugie kliknięcie nic nie dodaje |
> | 4 | Kolejka czyta do 2000 próśb, panel pokazuje 400: najnowsze i najczęściej wybierane | Przy 430 najnowsza widoczna, głos na niewidoczną policzony |
> | 5 | Piosenki przyjętej przez DJ-a AI nie odrzuca przez 5 dni | Zagrana, po dwóch dniach następny gość: w kolejce, choć AI znów odmówiło |
> | 6 | Dedykacja zostaje przy odrzuconej piosence | Po „✓ Przyjmij” widać ją w panelu |
> | 7 | `bingo not started — 3 different artist(s) in the list, 12 to 60 needed` | Linia jest w logu |
>
> Punkt 5 trwa 5 dni, a nie „do końca imprezy”, bo DJ może imprezy nie zamknąć. Wersja z samego PR #386 uruchomiła się na bazie po V102 bez błędów.

1. **Ostrzeżenie bez wyjścia.** DJ zbierający piosenki kilka dni przeczyta, że znikną, i nie będzie mógł tego zatrzymać. Poprawka: przycisk
   „Zostaw na kolejną dobę” w żółtej linii. Kolumna, która to umożliwia, już jest (V99). **S, przed następną imprezą ze zbieraniem.**
2. **Rano panel milczy.** DJ zobaczy krótszą listę bez wyjaśnienia, jak 29.12. Poprawka: „W nocy zniknęły 152 prośby. ↩ Przywróć” nad
   kolejką, z istniejącym przywracaniem. **S, razem z 1.**
3. **Najlubiane piosenki wracają bez głosów.** DJ przywróci listę, a jej czołówka będzie na dole. Poprawka: przy „Przywróć wszystkie” dodać stare
   głosy do pozycji, która już czeka. **S/M (test na bazie), razem z 1.**
4. **Ponad 400 próśb: najnowsze są niewidoczne.** Przy dużej zebranej liście DJ nie zobaczy próśb z sali, a goście przeczytają, że
   przyjęte. Poprawka: linia „Pokazujemy 400 z 430” i zawsze widoczne najnowsze. **S/M, później**, ale przed imprezą większą od sylwestra.
5. **Decyzja DJ-a zapominana po zagraniu albo nocy.** „Mandacik” znów byłby odrzucany. Poprawka: piosenka przyjęta przez DJ-a omija odmowę AI
   do końca imprezy. **S/M, później.**
6. **Dedykacja ginie z odrzuconą piosenką.** Gość jej nie odzyska, nawet gdy DJ piosenkę przyjmie. **S/M, później.**
7. **Brak śladu po odmowie bingo** w logu, więc następnym razem znów będziemy zgadywać. **S, przy okazji.**

## 5. Lista kontrolna na następną imprezę

Filtry wpisz w Railway → Observability (RailQL). `KOD` to kod imprezy. Filtry HTTP i „Queue cleanup” wypróbowałem na produkcji. Linie z `verdict=`
i „cleared by the app” pojawią się dopiero po wdrożeniu PR.

**Zaraz po wdrożeniu**

| Co | Filtr albo miejsce | Dobrze, gdy |
| --- | --- | --- |
| Start i migracje | `logs{service=scan2play "Successfully applied"}` | „4 migrations … now at version v101”, z siedmioma poprawkami: „5 migrations … v102” |
| Panel nie pobiera listy | `http{service=scan2play path=/dj/dashboard/updates} rollup count by http_status` | 204 to ponad 80% przy panelu otwartym 10 minut |
| Błędy serwera | `http{service=scan2play http_status>=500} rollup count by path` | 0 |

**W trakcie**

| Co | Filtr albo miejsce | Dobrze, gdy |
| --- | --- | --- |
| Linia nad kolejką | Panel | Szara. Żółta oznacza, że w nocy coś zniknie: „Zostaw na kolejną dobę” |
| Licznik kolejki | Panel | Poniżej 400. Z siedmioma poprawkami większy nie szkodzi: panel mówi „Pokazujemy 400 z …” |
| Odrzucenia AI | Historia → „Odrzucone” | DJ widzi „✓ Przyjmij” i używa go przy dobrych piosenkach |
| Głosy | `http{service=scan2play method=POST path="/p/*/vote"} rollup count by http_status` | 403 poniżej 5% i po każdym następuje 200 |

**Dzień po**

| Co | Filtr | Dobrze, gdy |
| --- | --- | --- |
| Decyzje AI | `logs{service=scan2play "Party [KOD]" "verdict="}` | Jedna linia na ocenioną prośbę |
| Odrzucone | `logs{service=scan2play "Party [KOD]" "verdict=rejected"}` | Poniżej 5% i bez piosenek, które DJ sam by zagrał |
| Wybór z podpowiedzi obroniony | `logs{service=scan2play "the guest's pick stays"}` | Kilka najwyżej. Więcej znaczy, że AI często myli tytuły |
| Limity | `logs{service=scan2play "refused before the AI"}` | Najwyżej co dziesiąta prośba |
| Zabrane w nocy | `logs{service=scan2play "cleared by the app"}` | Liczba równa temu, co zapowiadała żółta linia |
| Bingo | `logs{service=scan2play "bingo not started"}` | Brak linii. Jeśli jest, mówi dlaczego |
| Błędy gości | `http{service=scan2play path="/p/*" http_status>=400} rollup count by method, http_status` | 405: zero. 403: tylko pojedyncze |
| Ruch panelu | `http{service=scan2play path=/dj/dashboard/updates} rollup sum(tx_bytes)` | Poniżej 20 MB na godzinę otwartego panelu |

Logi są trzymane 7 dni, więc odczyt trzeba zrobić w tygodniu po imprezie.

## 6. Pytania do DJ-a

1. Zauważyłeś, że 29 i 30 grudnia zniknęła większość listy? Dlatego wyczyściłeś resztę?
2. Gdyby panel napisał „152 prośby znikną dziś w nocy”, co byś zrobił? Czego szukałbyś na ekranie?
3. Co powstrzymało Cię przed „Życzeniami” (dziś „Wydarzenia”)? Przeszedłbyś tam, gdyby zebrane piosenki przeniosły się same?
4. Jeden telefon wysłał 97 próśb. Przeszkadzało to? Wolałbyś je ukryć jednym ruchem czy ograniczyć liczbę na osobę?
5. Dlaczego oznaczałeś „Zagrane” na koniec? W jakim programie grasz i czy zainstalowałbyś dodatek, który robi to sam?
6. Dlaczego logowałeś się tyle razy? Widziałeś „Nie wylogowuj mnie na tym urządzeniu”?
7. Co miało się stać po starcie bingo i co zobaczyłeś?
8. Jaki opis muzyki wpisałeś? Od niego może zależeć, że AI odrzucało „Mandacik”.

## 7. Czego nie sprawdziłem

- **Prawdziwe AI.** Nie mam klucza, więc decyzje i nazwy podawała atrapa. Nie wiadomo, czy AI nadal odrzuca „Mandacik”, jak często myli
  tytuły i czy zawsze dopisuje wykonawcę. Od tego ostatniego zależy, ile duetów naprawdę się połączy.
- **Nowa wersja na produkcji.** Nie jest wdrożona, więc 204, `verdict=` i V98–V101 widziałem tylko u siebie. Pośrednik w teście usuwał `ETag` tak jak
  produkcja, ale to nie Cloudflare.
- **Dokładne liczby odtworzenia.** Gościa rozpoznawałem po adresie i przeglądarce, a listę odrzuconych odgadywałem jak raport. Dlatego stara
  wersja zgubiła 241 próśb zamiast 243. Limity gości podniosłem, żeby przeszły wszystkie prawdziwe prośby.
- **Czas migracji na bazie produkcyjnej** i czas odpowiedzi na Railway. Czasy w tabeli nadają się tylko do porównania wersji.
- **Prawdziwe telefony.** Widok 390 px był w Chrome. Nie sprawdzałem iPhone'a ani przeglądarki w aplikacji Facebook.
- **Co zrobi DJ.** Ocena, czy zrozumie napisy, jest moja.
