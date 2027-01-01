# Niezależny przegląd PR #386 po poprawkach, 2027-01-01

Zakres: cały PR `d44717c0..8ca6e57c`, najdokładniej poprawki `1f8887a2..8ca6e57c` (56 plików, +964/−124), których nikt jeszcze nie oglądał.
PR był otwarty, bez nowszych commitów, `main` stał na `d44717c0`. Bez zmian w kodzie. Poprzedni raport: `review-2027-01-01-pr-386.md`.

**Przegląd jest częściowy.** Ustawienia sieci sesji nie wpuściły do Maven Central, więc `tools/check.py` i aplikacja nie ruszyły. Testy znam
tylko z GitHuba. Strony narysował własny skrypt, który czyta prawdziwe szablony, teksty, CSS i JavaScript, ale nie jest Thymeleafem.

**Oznaczenia:** *(odtworzone)* — na PostgreSQL 16, na klasach z PR albo w przeglądarce; *(z kodu)* — z samego czytania.

## Werdykt

**Scalać po poprawkach 1–3.** Nie znalazłem w PR luki bezpieczeństwa, a wszystkie testy na GitHubie przeszły na tym commicie.

| Obszar | Ocena |
|---|---|
| Bezpieczeństwo | Dobre. Poprawki 1, 2 i 6 zamykają to, co miały zamknąć; nazwa innej wersji jest tylko w panelu DJ-a |
| Jakość kodu | Dobra. Zapytanie czyszczące jest długie, ale czytelne; nieaktualne są teksty i dokumenty (znaleziska 1 i 6) |
| Działanie i wygląd | Dobre z zastrzeżeniami: znaleziska 1–5 |
| Wydajność | Dobra. Czyszczenie ok. 0,3 s wolniejsze raz na dobę, reszta bez zauważalnej różnicy |

## Znaleziska

1. **Średnie — przewodnik obiecuje, że zebrane prośby zostaną, a w dwóch sytuacjach znikają** *(skutek odtworzony, automat z kodu)*.
   `guide_pl.html:223`, `guide.html:212`, `SongRequestRepository.clearQuietAndOverlongQueues`, komentarz `SongRequestRetentionService:94`.
   - Jedno „Zagrane” przed imprezą. 40 próśb, wesele za 3 dni, jedna piosenka zagrana 3 dni temu, potem cisza: znika wszystkie 40.
     `DeckHistoryService.markPlayed` nie sprawdza, czy impreza trwa, więc wystarczy, że DJ słucha zebranych piosenek w domu
     z włączonym programem. To samo robi inna impreza na tym samym kodzie.
   - Ponad 200 próśb starszych niż doba. Z 243 zebranych (tyle zniknęło przed sylwestrem) znikają 43 najmniej chciane, mimo ustawionej daty.

   Wszystko da się przywrócić, ale po jednej. Poprawka: dopisać oba wyjątki w przewodniku i komentarzu (**S**). Do decyzji: „Zagrane” liczy się
   jako granica dopiero, gdy tego wieczoru zagrano kilka piosenek, albo przycisk „Przywróć wszystkie ⌛” (**M**).
2. **Średnie — „Inna wersja” może się nie pojawić, gdy AI skróci nazwę** *(reguła odtworzona, zachowanie AI nieznane)*.
   `SongRequestCommandService.java:296` i `noteVersion`. Nazwa jest porównywana z odpowiedzią AI, nie ze słowami gościa, a prompt każe podać
   „Wykonawca - Tytuł” i nic nie mówi o zachowaniu wersji. Gość pisze „modjo lady remix”, AI odpowiada „Modjo - Lady”: jest głos, ale DJ nie wie
   o remiksie, bo słów drugiego gościa nikt nie zapisuje. Poprawka: gdy nazwa od AI nie ma wersji, a słowa gościa ją mają (remix, live,
   karaoke…), zapisać słowa gościa. **S/M**
3. **Średnie — wybrana podpowiedź przepada, gdy AI pomyli ją z piosenką, która już grała** *(z kodu)*. `SongEvaluationService.java:280–285`.
   Przy zachowanym wyborze zmienia się tylko nazwa, a decyzja i komentarz zostają z innej piosenki. Gość wybiera „Akcent - Gwiazda”, AI czyta
   „Przez twe oczy zielone”, która już leciała, i odrzuca: „Gwiazda” trafia do historii jako odrzucona, a gość czyta, że już grała. To przypadek
   z pierwszej imprezy. Żaden test go nie obejmuje. Poprawka: zachowany wybór traktować jak prośbę nieocenioną (do DJ-a, „bez oceny AI”);
   lista „nie grać” działa dalej. **S**
4. **Niskie — „Inna wersja” zajmuje za dużo miejsca** *(odtworzone)*. `dashboard.html:703`. Powtarza wykonawcę i tytuł przy każdej wersji
   i nie ma limitu linii. Przy 768 px wiersz rośnie ze 120 do 267 px (trzy zwykłe wersje), a trzy bardzo długie nazwy dają na telefonie
   zwiniętą kartę z ok. 575 px żółtego tekstu. Przy kilku wersjach dalej jest „Inna wersja”, w liczbie pojedynczej. Podtytuł w nawiasie też
   uchodzi za wersję: „Modjo - Lady (Hear Me Tonight)”. `noteVersion` nie przycina nazw, a zapis ponad 800 znaków kończy się błędem bazy
   (sprawdzone), więc gość nie odda głosu; potrzeba do tego nienaturalnie długich nazw od AI. Poprawka: pokazywać samą wersję („Inne wersje:
   Live 2020 · Karaoke”), najwyżej dwie linie, każdą nazwę przycinać przed zapisem. **S**
5. **Niskie — długa nazwa bez spacji rozpycha panel** *(odtworzone)*. `dashboard.html`, `#panelNote`. Komunikat „Ta piosenka już czeka” po
   „Przywróć” na osobnej stronie historii: 150 znaków bez spacji daje 1334 px przewijania w bok przy 390 px. Pasek w zakładce Historia
   jest w porządku. Poprawka: `text-break`. **S**
6. **Niskie — nieaktualne dokumenty** *(z kodu)*. `SESSION_HANDOFF.md`, „Start here”: `main` = `74bbcc46`, #384 czeka i jedyny otwarty PR to #259,
   a #384 i #385 są scalone, `main` = `d44717c0`. Opis PR #386 nie wspomina o V99, V100, dacie imprezy ani „Inna wersja”. **S**

Starsze, poza tym PR: przy 768 px przycisk 💸 w kolejce wychodzi 30 px za krawędź (tabela przewija się w bok, tak samo przed poprawkami);
w stopce na stałe „© 2026”. Dwa inne starsze punkty właściciel dostał w rozmowie.

## Co jest w porządku i jak to sprawdzono

- **Prośba nieoceniona przez AI** (poprawka 1): „Modjo - Lady (obcy tekst)” nie łączy się już z „Modjo - Lady” *(klasy z PR)*.
- **Lista „nie grać” i podpowiedź** (poprawka 2): sprawdzane są słowa gościa i nazwa od AI; remiks piosenki z listy też jest blokowany.
- **„Inna wersja” nie wycieka:** pole czyta tylko `dashboard.html`. Strona gościa, kiosk i TV narysowane z tymi danymi nie mają ani jednej nazwy.
  Podsumowanie, CSV, maile i powiadomienia go nie używają, a demo je pomija w szablonie.
- **XSS:** `<img onerror>` w komunikacie „już czeka” pokazuje się jako tekst, także na pasku. Strona logowania do Wi-Fi zamiast odpowiedzi
  nie pokazuje komunikatu.
- **Przywracanie** *(z kodu)*: uprawnienie do kolejki, własna impreza, CSRF, blokada imprezy; prośby wyczyszczonej przez DJ-a nie wraca ani serwer,
  ani przycisk.
- **Czyszczenie** (samo zapytanie z PR): 48,00 h zostaje, 48,02 h znika; 30 dni zostaje, 30 dni i minuta znika; wydarzenie dzisiejszego wieczoru
  działa do 6:00, wczorajsze po 6:00 już nie; 200 zostaje, 201. znika; przywrócona 47 h temu zostaje, 49 h temu znika; imprezy się nie mieszają.
  Plan Pro nie ma znaczenia. DJ, który nigdy nie klika „Zagrane” albo wyczyścił historię, ma resztki z poprzedniej imprezy.
- **Równoczesność:** 20 s, 13 połączeń, 83 tys. głosów, „Zagrane”, przywróceń i nowych próśb na 20 imprezach w trakcie 194 czyszczeń: 0 błędów
  i zakleszczeń. Prośba w trakcie czyszczenia zostaje; prośba, na którą ktoś właśnie głosuje, czeka do następnej nocy. To polecenia SQL
  odtworzone w skrypcie, nie sama aplikacja.
- **Migracje:** V1–V100 przechodzą na pustej bazie, zapis bez nowych kolumn i stare czyszczenie z `main` działają na nowej. V98–V100 tylko
  dodają kolumny. Powrotu starej aplikacji nie uruchamiałem; stare czyszczenie znów zabierałoby wszystko starsze niż doba.
- **Program DJ-a** rozpoznaje piosenkę, na którą głosowano pod inną wersją: porównuje tytuł bez wersji.
- **`X-Queue-Version`** zmienia się po głosie z inną wersją i po przywróceniu. Wyjątek bez znaczenia: głos i cofnięty 👍 w tych samych 3 sekundach.
- **Pamiętanie gościa 24 h** *(z kodu)*: nie dotyczy zalogowanych, logowanie przywraca zwykły czas, logo ze wspólnego bufora jest poza listą.
- **Logi i polityka prywatności PL i EN** zgadzają się z kodem; nazwa innej wersji mieści się w opisie tekstu prośby i znika z nią po 30 dniach.
- **Wygląd:** kolejka i historia przy 390, 768, 1024 i 1280 px, po polsku i angielsku; strony nie przewijają się w bok. Przyciski historii stoją
  w jednej linii, a na ekranie dotykowym przyciski list mają co najmniej 44 px wysokości. Obejrzane zrzuty: część z 32, w obu motywach.
- **`decisionWidths` i `noteVersion`:** czytelne. Ukryte kopie słów w każdym wierszu to nietypowy, ale opisany sposób na równą kolumnę.

## Testy na GitHubie (commit `8ca6e57c`)

Unit 1895, baza 354 (PostgreSQL 18.7), przeglądarka 688 scenariuszy: wszystko przeszło, także `history-line-columns-phone`
i `kiosk-full-fits-820x1180`.

## Pomiary

| Co | `main` | PR przed poprawkami | Po poprawkach |
|---|---|---|---|
| Szukanie tej samej piosenki, 400 czekających, mediana | 0,96 ms | 5,01 ms | 4,71 ms |
| Odczyt 400 czekających z bazy, mediana | 0,75 ms | — | 0,84 ms |
| Czyszczenie, 480 tys. wierszy, 24 tys. czeka | — | 513 ms | 792 ms |
| Czyszczenie, 480 tys. wierszy, 240 tys. czeka | — | 3,4 s | 3,6 s |
| Czyszczenie, 40 imprez po 12 tys. wierszy | — | 493 ms | 301 ms |

Czyszczenie to mediana z pięciu uruchomień. `EXPLAIN ANALYZE`: dwa pełne odczyty tabeli, a „ostatnie Zagrane” z `idx_song_requests_party_played`;
raz na dobę wystarczy. Liczba zapytań aplikacji *(z kodu)*: odpytanie panelu i strona gościa bez zmian, głos na nową wersję to jeden `UPDATE` więcej.

## Różnice wobec poprzedniego raportu

- Punkt 3 uznano za załatwiony. Zostały dwa przypadki, w których prośby znikają mimo daty (znalezisko 1).
- Punkt 4 uznano za załatwiony. Działa tylko wtedy, gdy AI zachowa wersję w nazwie (znalezisko 2).
- Nikt nie zauważył, że zachowany wybór gościa dziedziczy odrzucenie innej piosenki (znalezisko 3).
- Szerokości 768 i 1024 px nie były oglądane: historia jest dobra, w kolejce przeszkadza wysokość „Inna wersja” (znalezisko 4).
- Czasy czyszczenia i szukania są zbliżone do poprzednich.

## Czego nie sprawdzono

- `tools/check.py` (unit, it, browser, audit, audit --day) i psucie zabezpieczeń: brak dostępu do Maven Central.
- Działająca aplikacja: całe ścieżki gość–DJ, CSRF na żywo, ciasteczko 24 h, liczba zapytań, czas całej prośby, start starej wersji na nowej bazie.
- Strony narysowane przez Thymeleaf; wynik prośby i zrzuty kiosku i TV. Kontrasty motywu dziennego tylko na oko.
- Prawdziwe AI: czy zachowuje wersję w nazwie, jak często myli wybór z podpowiedzi.
- Prawdziwe telefony; przechodzenie `X-Queue-Version` przez Cloudflare i Railway.
