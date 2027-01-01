# Pierwsza prawdziwa impreza (sylwester 2026/2027) — wnioski z logów, 2027-01-01

Analiza logów produkcji (HTTP, aplikacja, metryki) z Railway: 28.12.2026 00:00 – 1.01.2027 09:52, 13 723 żądania i 2 678 linii logu.
Wszystkie godziny są polskie. Tylko odczyt: bez bazy, bez formularzy na produkcji, bez zmian w kodzie.

Repozytorium jest publiczne, więc raport nie podaje kodu imprezy, adresów IP, identyfikatorów kont, linków ani treści dedykacji.

**Oznaczenia:** bez oznaczenia — fakt z logów albo z kodu; *(wyliczone)* — wynika z liczb w logach, ale log nie mówi tego wprost;
*(domysł)* — interpretacja.

## W skrócie

**Technicznie się udało, produktowo tylko w połowie.** W noc imprezy nie było ani jednego błędu 5xx, restartu ani wdrożenia, a AI
odpowiedziało na wszystkie 470 próśb. Goście polubili zbieranie piosenek: 455 przyjętych formularzy i 970 głosów. Ale zebrana lista nie
dotrwała do imprezy, a wieczorem aplikacji używało już niewiele osób.

1. **Scan2Play sam skasował zebraną listę.** Automat usuwa prośby czekające ponad 24 h, także po każdym starcie serwera. Wdrożenia
   z 29 i 30.12 usunęły z kolejki 243 prośby, na które padło 739 z 927 policzonych głosów (80 %). DJ nie dostał żadnej informacji,
   a historia mówi „Wyczyszczona przez DJ-a”. Ręczne czyszczenie 96 próśb 30.12 dotyczyło już tylko resztki.
2. **Panel DJ-a co 3 sekundy pobiera całą kolejkę od nowa.** Na 2175 odpytań ani jedno nie skończyło się odpowiedzią 304. Nagłówek `ETag`
   ginie między serwerem a przeglądarką. Jedna odpowiedź miała do 1,4 MB, a te odpytania to 97 % ruchu całej aplikacji w tygodniu.
3. **W noc imprezy przepadł co dziesiąty głos:** 6 z 61 kliknięć skończyło się błędem 403, na dwóch telefonach.
4. **AI odrzuciło około 30 próśb (7 %), w tym „Mandacik” za każdym razem (4 razy).** DJ nie może przywrócić odrzuconej piosenki, więc dwie
   z nich wpisał ręcznie. Log nie zapisuje decyzji AI.
5. **Zbieranie życzeń przed imprezą to realna potrzeba,** ale DJ robił to na zwykłej stronie imprezy. Stronę „Życzeń” otworzył dwa razy,
   drugi raz kilka godzin po tym, jak zniknęła pierwsza część listy, i nic w niej nie założył.

## 1. Przebieg

| Kiedy | Co się działo |
| --- | --- |
| 28.12 12:11–12:25 | DJ loguje się przez Google i ustawia panel: limity, motyw strony gości, opis muzyki, styl komentarzy. Otwiera wydruk QR i ekran TV. Link kiosku tworzy i po 11 s usuwa. Ogląda strony życzeń, pytań i obsługi |
| 28.12 14:06 | Pierwsza prośba. Godzina 14:00 to największy szczyt: 74 prośby, 82 głosy, 16 urządzeń |
| 28.12 17:00 | Szczyt głosowania: 250 głosów i 53 prośby w godzinę |
| 28.12 19:32–20:07 | DJ testuje style komentarzy i dodaje ręcznie 6 piosenek |
| 29.12 16:21–16:25 | DJ porządkuje listę: pomija 10 piosenek. „Zagrane” klika łącznie 3 razy i 3 razy cofa |
| 29.12 18:00–19:00 | Kolejny szczyt: 47 próśb. O 18:48 w kolejce są 222 piosenki *(wyliczone)* |
| **29.12 19:10** | **Wdrożenie. Automat usuwa 133 prośby z 28.12** |
| 29.12 19:29–19:48 | DJ otwiera panel i widzi 95 piosenek. Kilkanaście razy otwiera historię, trzy razy podsumowanie. *(Domysł: szuka zaginionej listy)* |
| **29.12 22:43** | **Wdrożenie. Automat usuwa kolejne 23 prośby** |
| 30.12 00:08–00:18 | DJ ponownie ogląda stronę „Życzeń”, historię i podsumowanie |
| 30.12 21:53–21:57 | W kolejce są 182 piosenki. DJ pomija 4 |
| **30.12 22:15 i 22:28** | **Dwa wdrożenia. Automat usuwa 85 + 2 prośby** |
| **30.12 23:29:50** | DJ wraca do panelu, widzi 96 piosenek i **po 9 sekundach czyści całą kolejkę** |
| 31.12 16:53–16:56 | DJ dodaje z telefonu 2 piosenki i otwiera wydruk QR |
| 31.12 22:01–23:12 | Impreza: 26 próśb i 29 głosów. DJ loguje się o 22:06 |
| 31.12 23:12 – 1.01 00:11 | Cisza u gości |
| 1.01 00:11–00:37 | Goście wracają. DJ ma otwarty panel przez 27 minut i niczego nie klika |
| 1.01 00:59–01:02 | Ostatnia fala: 8 próśb z jednego telefonu |
| 1.01 01:46–02:01 | Ostatnie głosy i prośba o 2:01 |
| 1.01 03:01–03:14 | DJ w 22 sekundy oznacza 5 piosenek jako zagrane. Ostatni raz widać go o 3:14 |
| 1.01 04:02 | Ostatnia prośba: „Darude – Sandstorm” |

**Koniec imprezy:** goście skończyli używać aplikacji około 2:00, a DJ o 3:14. DJ nie zamknął imprezy w panelu, więc strona nadal
przyjmuje prośby. Kiedy naprawdę skończyła się muzyka, z logów nie wynika.

## 2. Goście

Adres IP to nie osoba. Przeglądarka Facebooka podaje model telefonu, co pozwoliło połączyć część adresów. Szacunek dla całego
tygodnia: **około 60 osób** *(wyliczone, realnie 50–75)*. Liczba „94 adresy” z wcześniejszej obserwacji zawierała roboty Facebooka
i skanery; prawdziwych adresów gości było 78.

| | Cały okres | Noc imprezy (od 22:00) |
| --- | --- | --- |
| Urządzenia / osoby | ~60 osób | 19 urządzeń |
| Wysłali prośbę | 33 | 13 |
| Głosowali | 27 | 8 |
| Tylko patrzyli | ~18 | najwyżej 6 |
| Wrócili innego dnia | 18 | — |
| Przyjęte formularze / głosy | 455 / 970 | 40 / 55 |

- **Aktywność jest skupiona:** pięć najaktywniejszych urządzeń wysłało 57 % próśb i oddało 53 % głosów.
- **Jeden telefon przepisał całą playlistę:** 97 próśb po kolei według alfabetu (29–30.12). Dostały razem najwyżej 4 głosy, a stanowiły
  około 57 z 96 piosenek, które DJ wyczyścił.
- **Przed imprezą i w jej trakcie to były dwa różne światy.** Wcześniej 81 % wejść pochodziło z aplikacji Facebook, w noc imprezy ani
  jedno. Z 19 urządzeń tylko jedno było widziane wcześniej. Nie da się ustalić, ile osób z Facebooka zeskanowało na miejscu kod QR
  innym programem.
- **Gdzie odpadali:** prawie wszyscy, którzy tylko patrzyli, weszli raz i wyszli przed upływem minuty. Kto wysłał pierwszą prośbę,
  zwykle wysyłał kolejne. Z 19 wyraźnych odmów 18 to własny limit gościa (najaktywniejsi), jedna to wygasły formularz.

## 3. Piosenki

Po połączeniu powtórek: około 350 różnych piosenek, 273 z nich poproszono tylko raz.

| Piosenka | 👍 | Ilu prosiło | Ile osobnych pozycji na liście |
| --- | --- | --- | --- |
| Akcent – (Moja) Gwiazda | 22 | 6 | 3 |
| Ekipa – O JA | 18 | 4 | 4 |
| Skolim – Temperatura | 18 | 4 | 3 |
| Łobuzy – Zbuntowany anioł | 17 | 4 | 4 |
| Golec uOrkiestra – Ściernisco | 17 | 2 | 2 |
| Grubson – Na szczycie | 17 | 2 | 2 |
| Akcent – Pragnienie miłości | 16 | 3 | 2 |
| Weekend – Halo tu Londyn | 16 | 2 | 2 |
| Mata – Kiss cam | 16 | 2 | 2 |
| Lady Pank – Kryzysowa narzeczona | 15 | 5 | 3 |

**Gatunki** *(klasyfikacja przybliżona, po wykonawcy, bez wspomnianej playlisty)*: disco polo i biesiada 47 % próśb, polski pop, rock
i rap 28 %, zagraniczne 25 %. W głosach podobnie: 48 %, 33 % i 20 %. W noc imprezy disco polo spadło do 25 %, reszta podzieliła się po równo.

**Powtórki:**

- Ostatnia kolumna tabeli pokazuje skutek automatu: gdy usunął piosenkę, następna prośba o nią zakładała nową pozycję od zera. Tak
  rozpadła się większość najpopularniejszych utworów.
- **„Zabiorę Cię Tam” to ten sam utwór.** Katalog iTunes ma tylko nagranie Fukaja i Vito Bambino (213 s, 2025). AI zapisało jedną prośbę
  jako „Vito Bambino – …”, drugą jako „Fukaj & Vito Bambino – …”, a kolejka porównuje pełne nazwy. Głosy podzieliły się 2 i 3. DJ oznaczył
  obie pozycje jako zagrane w odstępie 3 sekund.
- Tak samo rozdzieliły się m.in. „Kolorowa sukienka” i „Pogoda”. Lista życzeń łączy takie pary (`WishQueue.oneOfEachSong`),
  zwykła kolejka nie.

## 4. AI

- **Szybkość:** mediana 1,4 s, 95 % odpowiedzi poniżej 1,9 s, najdłuższa 5,5 s. Bez błędów i bez próśb „bez oceny”.
- **Log nie zapisuje decyzji AI.** Liczbę odrzuceń wyliczyłem z bilansu: ile pozycji powstało, ile usunął automat i DJ, ile zostało
  w panelu. Wychodzi **około 30 z 427 (7 %)** *(wyliczone, dokładność ±2)*.
- **„Mandacik” odrzuciło AI.** O 0:19 DJ miał otwarty panel i lista nie urosła, a minutę później następna piosenka już przybyła. Trzy
  wcześniejsze prośby o ten utwór (28.12) też nigdy nie dostały głosu, choć sąsiednie dostawały. Dlaczego AI go odrzuca, z logów nie
  wynika: może to skutek opisu muzyki wpisanego przez DJ-a, którego nie widać w logach.
- **Prawdopodobnie źle odrzucone także** *(domysł: nigdy nie dostały głosu w godzinach, w których dostawały go prawie wszystkie)*: „Ona
  tańczy dla mnie”, „Rapapara”, „Wayup”, „Kolejna noc”, „Súbeme la radio”. „Ona tańczy dla mnie” wysłana ponownie dwie godziny później
  przeszła, więc AI ocenia tę samą piosenkę różnie.
- **Zamieniona piosenka:** „Akcent – Gwiazda” wybrana z podpowiedzi 30.12 stała się „Akcent – Przez twe oczy zielone” i to ona dostała głos.
  Prawdopodobnie tak samo 28.12.
- **„Nastrój”:** 3 przypadki — „Kolędy AI”, wklejony link do YouTube i pojedyncza litera. Ten sam link wysłany ponownie AI uznało za piosenkę.
- **Dedykacje:** 10, z czego 8 trafiło do DJ-a, a 2 przepadły razem z odrzuconą piosenką.

**Co warto logować** (bez nowych danych o gościu, tekst prośby jest w logu już dziś): numer prośby, decyzję, rodzaj (`requestKind`), powód
odrzucenia, czas oraz to, czy AI zmieniło nazwę. Do tego odmowy z powodu limitu i liczbę usuniętych próśb dla każdej imprezy.

## 5. DJ

**Używał:** kolejki, „Pomiń” (27 razy, głównie duplikaty), ręcznego dodawania (8 piosenek), historii, podsumowania, wydruku QR, limitów, motywów.
**Spróbował i porzucił:** kiosk (11 s), bingo (wysłał formularz, gra się nie zaczęła), życzenia przed imprezą (2 wizyty, bez założenia).
**Nie ruszył:** pytań do gości, obsługi, powiadomień, programu DJ-a, zamknięcia imprezy.

**Podczas imprezy** miał panel na ekranie łącznie około 46 minut z 5 godzin. Oznaczył 6 piosenek jako zagrane, w tym 5 w 22 sekundy
o 3:01. W kolejce zostały 34.

**Dlaczego nie oznaczał** *(domysły, do potwierdzenia u DJ-a)*:

1. Oznacza po fakcie, hurtem. W trakcie grania nie ma wolnej ręki.
2. „Zagrane” nic mu nie daje w chwili, gdy gra. Korzyść mają tylko goście.
3. Nie ma programu DJ-a, który robi to sam.
4. Panel wymieniał całą listę co 3 sekundy, więc dotknięcie przycisku mogło trafić w moment podmiany. Logi tego nie pokażą.

Nie wiadomo, czy grał z listy. Oznaczone piosenki wskazują, że przynajmniej część tak.

**Logowanie przeszkadza na telefonie:** 14 logowań przez Google w 4 dni. Trzy razy telefon trafił na stronę logowania i DJ zrezygnował.

## 6. Technika

| Obszar | Wynik |
| --- | --- |
| Błędy 5xx, ERROR aplikacji | 0 przez cały tydzień |
| Błędy 4xx prawdziwych osób | 6 × 403 przy głosie, 1 × 405 (niżej), jedno przerwane połączenie (499) |
| Strona gościa (noc imprezy) | mediana 52 ms, 95 % poniżej 78 ms |
| Głos / kolejka gości | mediana 42 / 39 ms |
| Prośba (z AI) | mediana 1,3 s, 95 % poniżej 1,8 s |
| Odpytanie panelu DJ-a | mediana 205 ms przed imprezą, najdłużej 4,5 s |
| CPU | do 0,04 rdzenia; w noc imprezy 0,035 z otwartym panelem DJ-a, 0,002 bez niego |
| Pamięć | 0,5–0,62 GB w noc imprezy, chwilowo do 1,8 GB przy wdrożeniu (działają dwie kopie) |
| Wdrożenia | 8 startów od 29.12 do 31.12 14:18. **W noc imprezy żadnego** |
| CSP | 14 wpisów: 12 to skrypt przeglądarki Facebooka, 2 to dodatki. Nieszkodliwe |

31.12 był czwartkiem, a okno blokujące wdrożenia obejmuje piątek–niedzielę. Tej nocy nic by wdrożenia nie zatrzymało.

### Kolejka usuwana po 24 h (nowe)

`SongRequestRetentionService.clearOldWaitingRequests` zakłada, że doba to więcej niż każda impreza i mniej niż przerwa do następnej. Zbieranie
przez trzy dni łamie to założenie. Automat działa codziennie o 4:40 i przy każdym starcie (`atStart`).

| Kiedy | Usunięto z kolejki |
| --- | --- |
| 29.12 19:10 | 133 |
| 29.12 22:43 | 23 |
| 30.12 22:15 | 85 |
| 30.12 22:28 | 2 |

Prośby w tych dniach miała tylko ta impreza (i 2 próby w demo). Niezależne potwierdzenie: strona panelu zmalała z 62,7 kB o 18:48 do 33,8 kB
o 19:29, choć DJ usunął w tym czasie jedną piosenkę. Bez wdrożeń stałoby się to samo, tylko o 4:40. Usunięte piosenki są nadal
w historii (30 dni od prośby) i w podsumowaniu, więc da się je odczytać.

### Odpytywanie panelu bez 304 (nowe)

Serwer wysyła `ETag` i odpowiada 304 tylko wtedy, gdy przeglądarka go odeśle. Na produkcji nagłówek nie dociera do przeglądarki: sprawdziłem
to zwykłym GET-em na publicznym demo, które działa tak samo. Własne nagłówki `X-…` dochodzą. Usuwa go Cloudflare albo pośrednik Railway —
bez wglądu w ich ustawienia nie da się powiedzieć który. Dodatkowo Tomcat nie kompresuje odpowiedzi z mocnym `ETag`, stąd 1,4 MB na
odcinku serwer – Cloudflare; do przeglądarki idzie już skompresowane. Testy przeglądarkowe tego nie widzą, bo działają bez pośrednika.

Skutki: 1,2 GB ruchu w cztery dni od jednego DJ-a, prawie całe zużycie CPU i wymiana całej listy na ekranie co 3 sekundy.

### Błąd 1: GET `/p/{kod}/request` → 405

Przyczyna potwierdzona: `GuestController.requestSong` pokazuje wynik pod adresem formularza, a GET pod tym adresem nie istnieje. W tygodniu
2 przypadki, ale tylko **jeden to gość** (31.12 17:27, ponownie otwarta karta). Drugi, o 22:02, przyszedł z tego samego adresu co
prośba, lecz z inną, fałszywą przeglądarką i bez ciasteczek: to automat sprawdzający linki. Kiosk ma ten sam brak (`POST /k/{token}/request`),
odświeżony tablet pokaże błąd; w logach nie wystąpiło. **Priorytet niski, poprawka bardzo mała.**

### Błąd 2: głos → 403

Przyczyna potwierdzona, skala większa niż zakładano: **6 kliknięć na 2 telefonach** (0:11 i 0:21), a nie 2 na jednym. Po wygaśnięciu sesji
przeglądarka wczytała stronę dwa razy w odstępie 6 ms: raz bez ciasteczka sesji, raz ze starym. Powstały dwie sesje, a token na
stronie należał do innej niż ciasteczko. Drugi telefon miał odmianę tego samego: stronę i ponownie wysłany stary formularz. Jeden gość
zrezygnował po 2 próbach, drugi kliknął 4 razy i udało się dopiero po wczytaniu dalszej części listy, która przyniosła świeży token.
Takie podwójne wejście zdarzyło się w tygodniu 3 razy (i raz podobnie w aplikacji Facebook). `GuestFormExpiredHandler` nie obejmuje głosów
ani „⇄ Wymień” w bingo gościa. **Priorytet wysoki:** to 10 % głosów w noc imprezy i będzie wracać u każdego, kto odkłada telefon na pół godziny.

## 7. Produkt: życzenia na zwykłej stronie

- **Potrzeba jest prawdziwa.** 91 % próśb i 94 % głosów padło przed imprezą.
- **Droga DJ-a była naturalna:** jeden link, jeden kod QR, wrzucenie na Facebooka. „Życzenia” wymagają zrozumienia, że to osobna rzecz
  z osobnym linkiem. DJ tę stronę widział i nie skorzystał *(powód: do zapytania)*.
- **Zwykła strona się do tego nie nadaje, a nic o tym nie mówi.** Usuwa prośby po dobie, pozwala głosować ponownie po 30 minutach (głosy są
  pamiętane w sesji, więc wyniki zebrane przez 3 dni są zawyżone) i nie łączy duetów. „Życzenia” mają to rozwiązane.
- **Wniosek:** najpierw zwykła strona musi przestać gubić prośby. Dopiero potem warto podpowiadać „Życzenia”, i to w chwili, gdy DJ zaczyna
  zbierać, a nie w menu.

## Zadania

S — do pół dnia, M — dzień lub dwa, L — więcej. Żadnego z nich nie ma w `docs/ideas.md` ani w `SESSION_HANDOFF.md`; w uwagach jest to, co się z nimi łączy.

### Przed następną imprezą

| # | Problem i dowód | Rozwiązanie | Wielkość |
| --- | --- | --- | --- |
| 1 | Automat usuwa zbieraną listę: 243 prośby, 80 % głosów | Czyścić kolejkę dopiero, gdy w imprezie od 24 h nikt nie prosił i nie głosował. Cel z przeglądu 2026-10-14 (zeszłotygodniowe prośby nie zasłaniają dzisiejszych) zostaje. W historii pisać „wyczyszczone automatycznie”, nie „przez DJ-a”. Test `*IT` | S/M |
| 2 | Panel nigdy nie dostaje 304: 0 z 2175 | Wersja kolejki we własnym nagłówku `X-…` zamiast `ETag`, odpowiedź bez treści, gdy nic się nie zmieniło. Ten sam mechanizm w demo. Test z pośrednikiem, który usuwa `ETag` | S |
| 3 | Głos kończy się 403: 6 z 61 w noc imprezy | Skrypt pobiera świeży token i raz ponawia. Bez JavaScriptu powrót na stronę imprezy. To samo dla „⇄ Wymień” w bingo. CSRF zostaje | S |
| 4 | GET na adresie wyniku → 405: 1 gość | GET przekierowuje na stronę imprezy, w kiosku na stronę kiosku | S |

**Zrobione 2027-01-01 (1–4).** Inaczej niż w tabeli: próg to 48 h bez prośby (głos nie zostawia godziny, więc się nie liczy), a z próśb
starszych niż doba zostaje 200 z największą liczbą głosów; „⇄ Wymień” w bingo po wygaśnięciu sesji wczytuje stronę od nowa, bo nowa
sesja ma inną kartę i ponowienie zmieniłoby pole na cudzej. Wersja kolejki ma w sobie dzień („dziś” / „wczoraj” po północy).

### Następne

| # | Problem i dowód | Rozwiązanie | Wielkość |
| --- | --- | --- | --- |
| 5 | Nie wiadomo, co AI odrzuca i dlaczego | Jedna linia logu na prośbę (rozdział 4), liczba usuniętych próśb na imprezę | S |
| 6 | DJ nie może cofnąć decyzji AI: ~30 odrzuceń, 2 piosenki wpisane ręcznie | „Przyjmij mimo to” przy odrzuconej piosence w historii (dziś „↩ Przywróć” mają tylko pominięte i zagrane) | S/M |
| 7 | AI zamienia piosenkę wybraną z podpowiedzi („Gwiazda”) | Gdy gość wybrał podpowiedź, zostaje jej nazwa, a AI ocenia tylko, czy pasuje | S |
| 8 | Duety dzielą głosy („Zabiorę Cię Tam”: 2 i 3) | Użyć w kolejce reguły z życzeń: ten sam tytuł i wspólny wykonawca (`LibraryKey`). Testy `*IT` | M |
| 9 | Sesja gościa żyje 30 minut: można głosować ponownie, znikają „moje prośby”, stąd też błąd 3 | Dłuższa pamięć gościa (np. doba). Wymaga zmiany w polityce prywatności i decyzji właściciela | M |

**Zrobione 2027-01-01 (5–8).** Inaczej niż w tabeli:
- **6:** przycisk nazywa się „✓ Przyjmij”. Komentarz AI z odmową znika, żeby następny gość nie usłyszał go przy przyjętej piosence.
- **7:** zostaje nazwa z podpowiedzi tylko wtedy, gdy AI podało inny tytuł. Poprawki wykonawcy i wersji nadal robi AI. Taka piosenka ma
  plakietkę „bez oceny AI” i nie pokazuje się innym gościom ani na TV, bo jej nazwa przychodzi z przeglądarki gościa.
- **8:** ta sama reguła działa też przy „Pomiń” (pominięty duet nie wraca pod drugą nazwą) i przy „↩ Przywróć”. Wersja w nawiasie, np.
  „(Radio Edit)”, liczy się jako ta sama piosenka, tak jak w życzeniach.

**Zrobione 2027-01-01 (9, decyzja właściciela).** Gość jest pamiętany 24 godziny od ostatniej wizyty, ale dopiero gdy coś zrobi: wyśle
prośbę, da 👍, odpowie na pytanie DJ-a albo dostanie kartę bingo. Kto tylko otworzy stronę, ma dalej 30 minut. Logowanie DJ-a i kiosk bez
zmian. Polityka prywatności (PL i EN) mówi o 24 godzinach.

### Po rozmowie z DJ-em

| # | Problem i dowód | Rozwiązanie | Wielkość |
| --- | --- | --- | --- |
| 10 | „Życzenia” są niewidoczne w chwili, gdy są potrzebne: 2 wizyty, 0 założonych | Podpowiedź w panelu, gdy prośby zbierają się bez grania („Zbierasz życzenia przed imprezą?”), z przeniesieniem już zebranych | M |
| 11 | Jeden telefon wysłał 97 próśb | Pokazać DJ-owi, ile próśb jest od jednego gościa, i pozwolić pominąć je razem. Zależy od zadania 9 | M |

### Porządki

| # | Problem i dowód | Rozwiązanie | Wielkość |
| --- | --- | --- | --- |
| 12 | W logach INFO jest identyfikator konta Google DJ-a i adresy z `fbclid` | Skrócić albo usunąć | S |
| 13 | Wpisy CSP od skryptu Facebooka zasłaniają prawdziwe | Pomijać ten jeden adres | S |
| 14 | Okno blokujące wdrożenia nie obejmuje świąt w tygodniu | Dopisać sylwestra i dni przed świętami albo pamiętać ręcznie | S |

**Zrobione 2027-01-01 (12–14).** Okno wdrożeń obejmuje wieczór przed każdym świętem ustawowo wolnym, nie tylko sylwestra.

Program DJ-a (deck-agent) już sam oznacza „Zagrane”, więc nowej funkcji do tego nie proponuję.

## Pytania do DJ-a

1. Czy grałeś piosenki z listy? Jeśli tak, to mniej więcej ile i skąd wiedziałeś, co wybrać?
2. 29 i 30 grudnia z listy zniknęła większość piosenek (to był nasz błąd). Zauważyłeś to? Dlatego wyczyściłeś resztę?
3. Dlaczego oznaczałeś piosenki dopiero na koniec? Co musiałoby się stać, żebyś robił to na bieżąco albo wcale nie musiał?
4. Otwierałeś stronę „Życzenia przed imprezą”. Co Cię powstrzymało przed użyciem?
5. W jakim programie grasz? Czy zainstalowałbyś mały program, który sam oznacza zagrane piosenki?
6. Gdzie na imprezie był kod QR i czy mówiłeś o nim do mikrofonu?
7. Czego najbardziej brakowało Ci tej nocy i czy użyjesz Scan2Play następnym razem?

## Czego nie da się ustalić z logów

- Które piosenki naprawdę zagrały i ile osób było na sali.
- Dokładna liczba gości i to, ilu z nich głosowało wcześniej przez Facebooka.
- Powód i pełna lista odrzuceń AI oraz treść opisu muzyki DJ-a (są w bazie, do której nie zaglądałem).
- Czy DJ miał kłopot z klikaniem w panelu.
- Co działo się przed 25.12 (logi trzymane są 7 dni). Impreza powstała 28.12, więc jej dane są kompletne.

## Od czego zacząć

Zadania 1–4 w jednej paczce, najlepiej przed następnym wdrożeniem czegokolwiek: dopóki pierwsze nie jest zrobione, każde wdrożenie znów
skasuje prośby starsze niż doba. Potem 5, żeby następna impreza pokazała decyzje AI.
