# Przegląd 2026-12-02 — „Twoje konto”: adres, sposób logowania, „Zmień hasło” (`claude/brave-darwin-pecf6s`)

Zakres: `git diff origin/main...origin/claude/brave-darwin-pecf6s` — `8765731` „Add "Twoje konto": the login's address and a password
change in the settings”. Bez PR-a. Przeczytany cały diff: `AccountController`, `AccountAdvice`, `PasswordAccountService.changePassword`
(+ `Mail.CHANGED`), `DjAccountEntity.idOf`, `settings.html`, `fragments/components.html`, `app.css`, `js/dashboard/forms.js`, maile
`account-changed_{pl,en}.html`, `messages*.properties` (zdekodowane), testy (`AccountPasswordWebTest`, `PasswordAccountServiceTest`,
`SettingsPageRenderTest`, `scenarios/account.js`) i `docs/context` (05-1d, 06-1, 06-7, 07-09, 11-12); do tego `LoginLimiter`,
`AccountSessions`, `OtherDevicesController`, `PasswordLoginController.reset`. Zrzuty: Playwright na `src/test/browser/server.py`
(`settings-account`, `settings-account-google`; 320 / 390 / 1280 px, karta zwinięta i rozwinięta, menu „Konto” otwarte).

## Wynik w skrócie

Zrobione porządnie i bezpiecznie u podstaw: konto, którego hasło się zmienia, bierze się wyłącznie z logowania
(`authentication.getName()`), nie z formularza — cudzego konta zmienić się nie da; konto Google odbija się w kontrolerze i w serwisie
(`NO_ACCOUNT`); CSRF jest (test bez tokenu: 403); obecne hasło liczy się w `LoginLimiter` dokładnie jak na `/login` (ten sam klucz
adres + klient, ta sama blokada — test); błędy samego formularza są mówione przed jakimkolwiek bcryptem; po zmianie kończą się
inne sesje, ta dostaje nowe id, link „Nie pamiętam hasła” umiera; hasła nie wracają do strony, flash niesie tylko klucz komunikatu,
log tylko `local:<id>`; powrót `backToTheCard` przepuszcza tylko `[A-Za-z0-9]{1,32}` (test z `\r\n` i `//evil.example`).
Scenariusz `account-password-change` jest naprawdę czerwony bez `/dj/account/password` w `RELOADS` (sprawdzone: brak przeładowania,
1 × POST fetch-em).

**Jedna rzecz bezpieczeństwa do poprawy (S1, poprawiona):** mail „hasło zostało zmienione” szedł przez `mayEmail`, a te limity obcy
może wyczerpać „Nie pamiętam hasła” — wtedy właściciel nie dowiaduje się o zmianie. Do tego sześć poprawek wyglądu i tekstów
(P1–P6) i pięć drobnych (D1–D5). Do decyzji właściciela: P7 (dwa „Wyloguj na innych urządzeniach”), P8 (tytuł karty dla konta
Google), S2 (czas zmiany w mailu), S3 (wyścig zmiany z resetem).

Testy po poprawkach: unit **1704 / 0** (przed: 1699 / 0; po decyzjach właściciela 1705 / 0); browser **553 / 554** — nie przechodzi tylko `kiosk-full-fits-820x1180`,
jak na `main`; `audit -t settings`: **15 stron × 3 szerokości, bez przewijania w bok, błędów konsoli i małych celów** (nowa strona
`settings-account-changed.html` — karta rozwinięta, D5).

## Uwagi

| # | Waga | Gdzie | Co | Propozycja / zrobione |
|---|------|-------|----|------------|
| S1 | **bezpieczeństwo** — poprawione | `service/PasswordAccountService.java:424`, `service/LoginLimiter.java` (`mayNotify`) | Mail o zmianie hasła szedł tylko `if (limiter.mayEmail(email, client))`. `mayEmail` ma limit 30 maili na adres dziennie **ze wszystkich klientów** i 150 dziennie dla wszystkich — oba wyczerpie obcy, prosząc o „Nie pamiętam hasła” dla adresu ofiary z 10 adresów IP (3 na godzinę każdy). Scenariusz: ktoś zna hasło (wyciek z innej strony) i ma sesję; najpierw zapycha limity adresu, potem zmienia hasło — właściciel nie dostaje żadnego maila, a stara sesja (jego) zostaje wylogowana bez słowa. | `LoginLimiter.mayNotify(email)`: 10 dziennie na adres, **poza** pozostałymi limitami (każdy wymaga prawidłowego hasła, więc obcy go nie wyśle), liczony do dziennych 150 (dzień Brevo). Testy: `LoginLimiterTest.theNoticeOfAChangedPassword_isNotStoppedByAStrangersRequests`, `PasswordAccountServiceTest.theChangedEMail_comesEvenWhenAStrangerUsedUpTheAddresssEMails` (czerwony z `mayEmail`). Sekcja 8 (07-09) uzupełniona. |
| S2 | do decyzji właściciela — **zrobione** (właściciel: „zrób jak proponujesz”) | `templates/email/account-changed_{pl,en}.html` | Mail nie mówi, **kiedy** hasło zmieniono. Gdy przyjdzie rano, właściciel nie wie, czy to jego wczorajsza zmiana. | Dopisać godzinę (`Europe/Warsaw`, jak w porannym podsumowaniu) — jedna zmienna modelu. Adresu IP / urządzenia nie (dane osobowe w mailu, mało czytelne dla DJ-a). **Zrobione:** „…zostało zmienione w panelu 18.11.2026 o 13:04 (czasu polskiego)” / „…on 18.11.2026 at 13:04 (Polish time)” (`Times.dayWithYear`, `Times.clock`); test `PasswordAccountServiceTest.theChangedEMail_saysWhen` renderuje oba szablony Thymeleafem. |
| S3 | do decyzji właściciela — **zostaje** (rekomendacja przyjęta) | `service/PasswordAccountService.java:400-420` | Wyścig zmiany z resetem: reset robi `UPDATE … WHERE reset_token_hash = ?` (`useResetToken`), zmiana czyta wiersz bez blokady i zapisuje całą encję. Gdy oba przyjdą w tych samych milisekundach (reset wykonał `UPDATE`, nie zatwierdził; zmiana przeczytała stary wiersz), zmiana czeka na blokadę wiersza i nadpisuje hasło resetu. Wymaga, by napastnik znał obecne hasło i trafił w okno rzędu milisekund; odwrotna kolejność jest bezpieczna (zmiana zeruje token, `useResetToken` zwraca 0). Dwie zmiany naraz: wygrywa ostatnia, obie poprawne. | Jeśli warto: `@Lock(PESSIMISTIC_WRITE) findLockedById` w `changePassword` i `resetPassword` + test `*IT` (CLAUDE.md: SQL, który blokuje, na prawdziwym PostgreSQL). Rekomendacja: zostawić do czasu, aż reset i zmiana będą częstsze. |
| P1 | wygląd — poprawione | `templates/settings.html:757`, `static/css/app.css:1641` | Na 320 px zwinięta karta: tytuł łamany w środku słowa — „Logowan / ie i hasło” (adres z prawej zajmuje do 60 %, `.s2p-fold-name` ma `min-width: 0`). | `.s2p-fold-name.s2p-fold-name-words { min-width: min-content; overflow-wrap: normal; }` (pierwotnie `s2p-account-name`, D6) — „Logowanie / i hasło”, adres ustępuje (i tak jest ucięty „…”). Scenariusz `account-phone-320` (czerwony bez reguły). |
| P2 | wygląd — poprawione | `templates/fragments/components.html:76`, `app.css:858` | Menu „Konto”: adres w „Zalogowano jako” miał `text-truncate` — na 320 px i na 1280 px ucięty **w domenie** („…@exampl…”), a to właśnie domena odróżnia dwa konta jednej osoby (gmail vs firmowe) na wspólnym laptopie w klubie — po to ta linia jest. | Adres cały, łamany gdziekolwiek (`overflow-wrap: anywhere`), bez `text-truncate`. Scenariusz `account-phone-320` (czerwony z `text-truncate`). |
| P3 | tekst — poprawione | `templates/fragments/components.html:79-81` | Konto Google widzi w menu „Twoje konto i hasło”, a hasła w Scan2Play nie ma — obietnica, której karta nie spełnia. | Dla konta Google „Twoje konto” (`settings.group.account`), dla konta z hasłem bez zmian. `SettingsPageRenderTest`, scenariusz `account-google`. |
| P4 | tekst — poprawione | `messages*.properties` (`account.card.method`), `settings.html:766` | Etykieta „Logowanie” / EN „Login” przy „Adres e-mail i hasło” — „Login” po angielsku czyta się jak nazwa użytkownika. | „Sposób logowania” / „Sign-in method” (escape `ó` sprawdzony w `git diff`). |
| P5 | tekst maila — poprawione | `templates/email/account-changed_{pl,en}.html:11` | „Pozostałe urządzenia zostały wylogowane” — a jeśli to nie właściciel, zalogowane zostaje właśnie urządzenie napastnika. Mail nie mówi, że nowe hasło przez link je wyrzuci (`PasswordLoginController.reset` → `endAllBut`), więc właściciel może uznać, że „wszystko wylogowane” i nic nie robić. | „…od razu ustaw nowe hasło. Link przyjdzie na ten adres, a nowe hasło wyloguje wszystkie inne urządzenia — także to, na którym zmieniono hasło:” (EN analogicznie). |
| P6 | wygląd — poprawione | `templates/settings.html:785-809` | Na laptopie formularz odstawał od reszty Ustawień: pola `form-control` i przycisk `btn` (duże), a wszystkie inne karty mają `form-control-sm` i `btn btn-sm btn-outline-light mt-3`; obok w tej samej karcie „Bezpieczeństwo konta Google” i „Wyloguj na innych urządzeniach” są `btn-sm`. | `form-control-sm`, `btn-sm`. Na telefonie bez zmian (44 px z ogólnej reguły — audyt rozwiniętej karty: 0 małych celów). |
| P7 | do decyzji właściciela — **zostaje** (rekomendacja przyjęta) | `templates/settings.html:822-828`, `fragments/components.html:122-127` | „Wyloguj na innych urządzeniach” jest dwa razy: w menu „Konto” i w karcie. Nie na jednym ekranie, ta sama akcja (`/dj/logout-others`), oba pytają najpierw — więc nie myli, tylko dubluje. W karcie ma wyjaśnienie, w menu jest szybciej. | **Zostawić oba** (karta tłumaczy, menu to skrót; z karty forms.js wysyła w tle i pokazuje ✓). Gdyby menu miało się skrócić — usunąć z menu, nie z karty. |
| P8 | do decyzji właściciela — **zrobione** | `templates/settings.html:757`, `account.card.title` | Konto Google widzi kartę „Logowanie i hasło”, a w środku „hasło zmieniasz na koncie Google”. Treść wyjaśnia, ale tytuł obiecuje hasło. | Tytuł „Logowanie” dla konta Google (`account.password() ? … : …`) albo jeden tytuł dla obu: „Logowanie”. **Zrobione:** konto Google — „Logowanie” / „Sign-in” (`account.card.title.google`), konto z hasłem bez zmian; `SettingsPageRenderTest` (czerwony bez zmiany), scenariusz `account-google`. |
| D1 | drobiazg — poprawione | `entity/DjAccountEntity.java:72` | `java.util.Optional` pełną nazwą w 4 miejscach zamiast importu; w teście `org.assertj…assertThatThrownBy`. | Importy. (W `SettingsPageRenderTest` pełne nazwy zostają — tak jest w całym pliku.) |
| D2 | test — poprawione | `controller/AccountAdvice.java` | `AccountAdvice` bez testu: ani że konto z hasłem daje `password = true`, a Google `false`, ani że gość nie dostaje nic, ani przycinania pustego adresu. | `AccountAdviceTest` (hasło / Google / pusty adres i nazwa / anonim i brak logowania). |
| D3 | drobiazg — poprawione | `fragments/components.html:76-77` | Konto Google bez adresu i bez nazwy: w menu „Zalogowano jako” i pusta linia. | Zapas `#{account.card.method.google}` („Konto Google”); asercja w `SettingsPageRenderTest`. |
| D4 | drobiazg — poprawione | `static/js/dashboard/forms.js:14` | Linia komentarza ~200 znaków (reszta pliku ≤ 135). | Złamana. |
| D5 | test — poprawione | `test/.../SettingsPageRenderTest.java` (`theAnswerOfAChange_unfoldsTheCard`) | Audyt stron widział kartę tylko **zwiniętą** — pola, przyciski i link „Ustaw nowe przez e-mail” nie były mierzone (szerokość, cele dotyku). | Zapis `settings-account-changed.html` (karta otwarta, z komunikatem) — `check.py audit -t settings` ją obejmuje. |
| D6 | drobiazg (sprzed tej zmiany) — **zrobione** | `templates/settings.html:672` (`#deviceCard`) | Na 320 px „To urządzeni / e” — ten sam problem co P1, w karcie z `main`. | Osobno: ta sama reguła co P1 dla tej karty, albo ogólnie `.s2p-fold-name { overflow-wrap: normal; min-width: min-content }` po sprawdzeniu wszystkich kart na 320 px (stan z prawej ma też `min-content`, więc dwa długie słowa mogą się nie zmieścić). **Zrobione** wąsko: klasa P1 przemianowana na `.s2p-fold-name-words` i dana obu kartom („To / urządzenie”); krok w `account-phone-320` (czerwony bez klasy). Reszty kart nie ruszano. |
| D7 | drobiazg | `controller/AccountController.java:78` | `NO_ACCOUNT` (konto z hasłem usunięte w międzyczasie albo niepotwierdzone) pokazuje „To konto loguje się przez Google…”. Prawie niemożliwe: usunięcie konta kończy jego sesje. | Zostawić; ewentualnie osobny klucz „Nie ma już tego konta. Zaloguj się ponownie.” |

## Sprawdzone i w porządku

- **Autoryzacja:** `changePassword(authentication.getName(), …)` — id z logowania, nie z formularza; `idOf` przyjmuje tylko
  `local:<liczba>`, a temat Google (`1234567890`) daje `NO_ACCOUNT` (test). Kontroler odrzuca konto Google przed serwisem (test,
  `verifyNoInteractions`). `/dj/**` wymaga logowania (test „not logged in”).
- **CSRF:** globalne, `/dj/account/password` nie jest wyjęte (`SecurityConfig.java:234`); test bez tokenu strony → 403, nic się nie
  zmienia.
- **Zgadywanie obecnego hasła:** ten sam `LoginLimiter` i ten sam klucz co `/login` (`clientAddress.clientIp`) — 10 na adres z
  klienta, 50 na adres, 50 na klienta w 15 min; test pokazuje, że blokada formularza blokuje też `/login`. Formularz nie jest więc
  szybszą drogą niż logowanie, a ukradziona sesja nie daje więcej prób. Brak hasła / złe nowe / różne powtórzenia — bez bcrypta i
  bez liczenia (test). Pomyłka w „Nowe hasło” nie zdradza nic o obecnym.
- **Sesje:** `endAllBut(…, id tej sesji)`, potem `changeSessionId()` (test: nowe id, kontekst zostaje, flash przeżywa zmianę id).
  Reset przez link też kończy wszystkie inne sesje — dlatego P5 może to obiecać.
- **Link resetu:** zerowany przy zmianie (`resetTokenHash = null`), test `toReset(waitingLink)` pusty.
- **Wycieki haseł:** hasła tylko w `@RequestParam`, nigdzie w modelu ani flash (klucz komunikatu); log `local:<id>`; HTML po błędzie
  bez `value` w polach hasła (test); `autocomplete` `current-password` / `new-password` i ukryte `username` dla menedżera haseł.
  `#{__${accountError}__}` — preprocessing klucza z flash ustawianego tylko przez serwer (ten sam wzór co `password-forgot.html`).
- **Przekierowanie:** `backToTheCard` — kod tylko `[A-Za-z0-9]{1,32}`, `UriComponentsBuilder`; `\r\n`, `&`, `//` dają domyślne
  ustawienia (test).
- **`AccountAdvice` na wszystkich kontrolerach:** bez zapytań (atrybuty logowania); `account` czyta tylko `dj-nav` i `settings.html`,
  a `dj-nav` jest tylko na stronach `/dj/**` (wyszukane w szablonach) — strona gościa, TV, kiosk, strona główna go nie wypisują;
  od Spring 6 model nie trafia do adresu przekierowania; kontrolery REST modelu nie renderują.
- **Teksty:** escape'y w obu plikach poprawne po zdekodowaniu; polskie teksty bezosobowe tam, gdzie mówią o skutku („Pozostałe
  urządzenia zostaną wylogowane”), błędy mówią, co zrobić („Odczekaj 15 minut albo ustaw nowe hasło przez e-mail” — link przez
  e-mail rzeczywiście omija blokadę).
- **Wygląd:** grupa „TWOJE KONTO” ma ten sam nagłówek co pozostałe; karta zwinięta z adresem po prawej jak stany innych kart;
  na 320 / 390 / 1280 px nic nie wychodzi w bok; tryb Google — bez formularza, przycisk do Google w nowej karcie z
  `noopener noreferrer`.

## Decyzje właściciela (2026-12-02)

„Zrób jak proponujesz”: S2 (data i godzina w mailu), P8 (tytuł „Logowanie” dla konta Google) i D6 („To urządzenie” na 320 px)
zrobione; P7 (oba „Wyloguj na innych urządzeniach”) i S3 (blokada wiersza przy zmianie i resecie) zostają, jak w rekomendacji.
