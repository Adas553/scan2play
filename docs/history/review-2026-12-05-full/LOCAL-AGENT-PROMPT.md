# Prompt dla lokalnego agenta (Claude Code na komputerze właściciela)

Skopiuj blok poniżej do Claude Code uruchomionego w lokalnym repozytorium (`D:\Coding\scan2play` lub gdzie je masz).

---

```
Przeczytaj CLAUDE.md (z AGENTS.md) i „Start here” w SESSION_HANDOFF.md. Potem
docs/history/review-2026-12-05-full/README.md, sekcję „Poprawione” — to kontekst: pełny przegląd aplikacji z 2026-12-05 i
jego poprawki, zrobione w sesji w chmurze na gałęzi claude/peaceful-clarke-1vy9uv (PR-y do main i dev).

Pracuj na tej gałęzi: git fetch origin claude/peaceful-clarke-1vy9uv, potem jej checkout (bez zmian w moim bieżącym
drzewie — jeśli mam niezatwierdzone zmiany, zapytaj najpierw). Zasady z CLAUDE.md obowiązują: testy w kopii repo przez
tools/check.py (nigdy mvnw w repo, aplikacja może działać w IntelliJ), nie dotykaj bazy scan2play, zmian nie commituj —
zostaw je do przejrzenia w IntelliJ, chyba że powiem inaczej.

Zadania, po kolei:

1. Scenariusz kiosk-full-fits-820x1180 („the page does not scroll”, „the list scrolls in its card to its last song”).
   W kontenerze w chmurze pada tak samo na main i na gałęzi, także bez fontu Inter — nie wiadomo, czy to kontener, czy
   prawdziwy błąd układu kiosku na tablecie w pionie (820×1180). Uruchom go tutaj:
   python tools/check.py browser -t kiosk-full-fits-820x1180
   Przechodzi: zapisz to w docs/history/review-2026-12-05-full/README.md (koniec sekcji „Poprawione”) i koniec zadania.
   Pada: znajdź przyczynę (zrzut: page_audit.py --shots, albo scenariusz z zrzutem), popraw CSS/szablon kiosku, scenariusz
   ma przejść; pokaż mi przyczynę zanim poprawisz coś poza kioskiem.

2. Pełne sprawdzenie gałęzi na Windowsie:
   python tools/check.py all
   python tools/check.py audit
   (wszystkie strony; zmienione: ustawienia — karta „Twoje konto” z hasłem przy „Usuń konto” i karta kodu imprezy; menu
   konta; życzenia — gwiazdki „Koniecznie zagrać”; przewodnik; kiosk). Raport: sumy i tylko to, co padło.

3. Parowanie programu DJ-a nowym kodem (8 znaków, np. K7RM-4XQP), na żywo:
   - zbuduj deck-agent w kopii (cd deck-agent, mvn -B -ntp package w katalogu tymczasowym — tak jak inne buildy, poza repo);
   - aplikacja działa z IntelliJ (profil local) — jeśli nie działa, poproś mnie o uruchomienie, nie uruchamiaj jej sam w repo;
   - w panelu: kolejka › „Z programu DJ-a” › „Połącz komputer” — kod ma wyglądać jak XXXX-XXXX;
   - w programie (java -jar …, serwer http://localhost:8080 lub adres LAN) wpisz kod małymi literami, z myślnikiem;
     ma się połączyć; drugi raz ten sam kod — „zły kod”;
   - sprawdź, czy kod mieści się w polu programu (Windows, skalowanie ekranu jakie mam).
   Zrzut lub opis wyniku. Nie publikuj wydania — to robię ja („Run workflow” na main w Actions, po scaleniu).

4. Nie rób: klucza age do kopii bazy (robię go sam, klucz prywatny nie może trafić do rozmowy), pushu do main ani dev,
   zmian zmiennych w Railway.

Na końcu krótkie podsumowanie po polsku: co przeszło, co padło, co poprawiłeś (pliki), co czeka na mnie.
```
