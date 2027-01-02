# Ideas — the owner's list (2026-10-28 …)

The numbered items `SESSION_HANDOFF.md` and the code call "item N" / "Next N": what each is, what was decided, what is built and
what waits. Moved word for word from `SESSION_HANDOFF.md` on 2026-11-07, so the handoff stays short; read it when picking the next
piece of work or when a task names an item. A finished item stays here until its release is in `docs/history/`.


1. **A first contact with a new DJ** (the owner, 2026-10-28: "jak ktoś nowy zaloguje się, wysłać maila, że może do nas pisać") — (a) and
   (b) **released 2026-10-28 (#192, V48).** The owner's picks (2026-10-28): the card for new accounts only, above
   the queue until closed, closed by "✕" or "Napisz do nas", the list of new organisers on `/dj/stats`.
   (a) **The organiser's e-mail** (V48): `party_settings.owner_email` — Google's verified address, kept with the name when the organiser
   opens their panel (`DjDashboardController.keepOwner`; never the staff's), gone with the account (`AccountDeletionIT`); `created_at`
   (the parties of before: null — never "new"); the privacy policy PL / EN (sections 2, 3, 5, Google's Gmail in 6). `/dj/stats`: the
   organisers new in the last 7 days with their address (at most 50, `NewOrganisersIT`). The message, sent by hand from
   `scan2playcontact@gmail.com`: `docs/welcome-email.md` (PL, EN). The accounts of before fill the address at their next login.
   (b) **The welcome card** above the queue (`welcome_dismissed_at`; the accounts of before closed by the migration): "Pierwszy raz? Napisz
   do nas", "Napisz do nas" → "Pomoc i kontakt", "Jak to działa →"; closed on the server (`POST /dj/dashboard/welcome-dismiss`,
   `welcome.js`); browser scenarios `welcome-card-*`, seen red first, the one-line heading also with the runner's fonts.
   (c) **automatic e-mails (V64) — released 2026-11-05 (#230; the sender `contact@` #234, the welcome's words #236).** Details: `PROJECT_CONTEXT.md` 5.1 ("The automatic e-mails"), 7.4 (Brevo), 10 (V64). What was built, by the owner's picks:
   - **Brevo** API v3 behind `EmailSender` (`BrevoEmailSender`; a fake in the tests). From `Scan2Play <contact@scan2play.com.pl>`,
     Reply-To `scan2playcontact@gmail.com`. The key: Railway **`BREVO_API_KEY`** (already set; Brevo key "scan2play-production",
     Restricted, Transactional email = All; expires 4.11.2027 **or after 90 days unused** — rotate before). Brevo's "Authorised IPs"
     must stay off. A 401 / 403 is the ERROR line "E-MAIL KEY REFUSED …"; `/dj/stats` shows whether the key is set, the last send Brevo
     took and a later failure in capitals (`email_status`). A send never throws: the login and the pages never wait for it.
   - **The welcome**: once an account (`welcome_sent_at`, a claim — two logins at once send one), after the commit on the e-mails' own
     thread, the panel's language (`email_language`, kept at each panel's opening), the text of `docs/welcome-email.md` (templates
     `email/welcome_pl|en.html`), no marketing; a failed send is given back and the nightly job (4:35) retries the accounts of the last
     7 days. **The accounts of before V64 count as welcomed** (the migration) — nobody old is mailed on the deploy.
   - **The morning summary**: Pro (`PlanFeature.SUMMARY`), ≥ 5 guests' requests that evening (the DJ's additions not counted), at 10:00
     Polish time the next day (12:00 retries the failed), once an evening (`evening_summary.morning_sent_at`); the title and day, 3
     numbers (requests, played, votes), the top 3, a button to `/dj/summary`. The switch **"Poranne podsumowanie"** (the organiser's
     card in "Ustawienia imprezy", on by default) and **"Nie wysyłaj mi tego"** in the morning e-mail (`/email/stop/{token}`, no login: the
     link asks, its "Tak, wyłącz" switches off — mail filters open links —; also the mail program's one-click "Unsubscribe", RFC 8058,
     a `POST`). The welcome has neither (the review of 2026-11-05).
   - Privacy policy PL / EN: Brevo (Brevo SAS, France) as a processor, the welcome and the morning summary in sections 2, 3, 6;
     its data stored in the EU (OVH France, GCP Belgium), its sub-processors outside the EEA said — Cloudflare (USA) and the Brevo group
     in the USA and India (maintenance), on SCCs / the DPF — from Brevo's terms, annex 2 (https://www.brevo.com/legal/termsofuse/,
     read by the owner 2026-11-05; the optional ones — SMS, AI, Integry, Convrrt — are not used: only transactional e-mail by the API).
   - Tests: `AutomaticEmailsTest`, `BrevoEmailSenderTest`, `EmailStopControllerTest`, `AutomaticEmailsIT` (two logins at once, the jobs
     run twice and at once — red without the claims' `IS NULL`), the browser scenario `morning-summary-switch` (red before `forms.js`
     left the form to `cards-in-place.js`).
   - **Released 2026-11-05 (#230); set up the same day:** Brevo's "Authorized IPs" blocking for API keys **deactivated** (it refused
     Railway's address, 401 "unrecognised IP address" — logged as "E-MAIL KEY REFUSED", the key itself was fine); the sender changed to
     **`contact@scan2play.com.pl`** (`SCAN2PLAY_MAIL_FROM`, default) — it must be a **verified sender** in Brevo: the first four
     welcomes were taken (201) and then dropped by Brevo ("sender kontakt@… is not valid", only in Brevo's log). `contact@` is
     forwarded to the Gmail address by Cloudflare Email Routing (the verification code came that way). Those four test accounts count
     as welcomed. Proposed, not built: Brevo's webhook of errors / bounces, so such a drop shows on `/dj/stats` and the welcome is
     tried again.
   - **After the release:** (seen 2026-11-05: Flyway's "now at version v64", the start's "E-mails on (Brevo), from contact@…") the
     first welcome on `/dj/stats` ("last sent") and in Brevo's log (Transactional → Logs); open one in Gmail — "Show original": DKIM and DMARC `PASS`
     for `scan2play.com.pl`. After a few weeks of clean sending, `_dmarc` `p=none` → `quarantine`. Brevo's log of sent e-mails: 1 month,
     no previews of their content (set by the owner 2026-11-05 in Brevo's "Email retention rules", all senders — the default was
     forever; the privacy policy, sections 5 and 6, says so). Brevo's data processing agreement needs no step: it is part of Brevo's Terms of Service, accepted
     with the account (Brevo's help article "Where can I find the Data Processing Agreement (DPA)?", asked 2026-11-05 — there is no
     acceptance page in the app).
   - Not done (proposed): a test e-mail button for the site's owner on `/dj/stats`; the welcome of an account whose address Google did
     not verify (it never has one, so it gets no e-mail).
2. **"Zmień kod imprezy"** (V49; the owner, 2026-10-28: "gość, który ma zawsze jego kod QR i spamuje imprezę DJ-a") — **released
   2026-10-28 (#192, V49).** The owner's picks: a new code (not a ban by address — a venue's Wi-Fi and a mobile network share one), the organiser
   only, last card of "Ustawienia imprezy", asks "Zmienić kod imprezy? Stare plakaty i karty przestaną działać.". Everything of the party
   moves (FKs ON UPDATE CASCADE, requests and feedback by UPDATE), the old code is retired for good (`party_code_retired`), the TV
   screen opened again from the panel. Not done (proposed): closing a party by itself after hours without requests.
3. **The QR print's editor, enriched** (the owner, 2026-10-29: "chcę wzbogacić edytor plakatów i kart") — the ideas, the competitors and
   the mock-ups: the artifact "Edytor wydruku: co dalej" (claude.ai, private). The owner's picks: first **the table tent** (one A4
   sheet, two A5 faces alike, the upper one upside down) and **the number of tables** saved with the party (V50, "Liczba stołów", on the
   cards and the tents, never on the poster), "Numer pierwszego stołu" (never saved) — **released 2026-10-29 (#197,
   V50)** (still to do: print a tent on a home printer and fold it). Then (the owner, 2026-10-29: "zrób następne
   rzeczy z listy") **"Nagłówek na okazję" and "Do internetu" (a story / post PNG)** — built on
   `claude/bold-bell-w3epu5` again, no migration. The theme "Oszczędny" was not built: "Klasyczny" is already the white sheet with no
   fills (an ink note under the club theme was built and taken off again: the owner — everyone knows a dark sheet takes ink). New looks (themes, fonts, ornaments) for every plan; photos on the poster
   later, as Pro. **Released with #197.** Then (the owner, 2026-10-29: "zrób na razie 1") **the print's own fonts** ("S2P Sans" = Source
   Sans 3, "S2P Serif" = Playfair Display, `static/fonts`, OFL, `/fonts/**` public and kept a year) **and the DJ's heading and line
   fitted**, and (the owner: "dodaj wybór kroju") **"Krój nagłówka"** (V51: the theme's, sans, serif, script — Dancing Script) —
   built on `claude/bold-bell-w3epu5` (the longest words were cut on a card and a tent before), released with #197 with V52 and V53, and **four more themes** (V52: Rustykalny, Gala, Neon, Konfetti; the owner picked four of seven mock-ups — Morski, Retro,
   Zimowy when DJs ask; at 10+ themes a picker of thumbnails in place of the list), and **"Kolor tła"** (V53: the theme's, six tints
   or the DJ's own — a light colour a light tint, a dark one a dark paper with light words: the owner asked for dark ones too). Next
   candidates: A5 / A6 for the acrylic stands; the TV screen in the print's look; small ones (A3, the scan distance, a ruler). Open: stickers and business cards against "Zmień kod imprezy" (V49 kills old
   prints). To try on a phone: "Do internetu" opens the share sheet (Instagram) on Android and an iPhone.
4. **To try on real devices** (the release of 2026-10-28): "Panel jako aplikacja" in an iPhone's Safari, the settings beside the queue
   on a monitor ≥ 1400 px, the history's "⋯" and folded line on a phone.
5. **"Godziny imprezy" — the party opens and closes by itself** (V55; the owner, 2026-10-30) — **released 2026-10-30** (#206 / #207,
   then #208 / #209: the card saves in place and looks as every card; V55 applied, the first planned open applied on the minute —
   above). The job runs every minute on a scheduler of two threads (`spring.task.scheduling.pool.size=2`), the due rows picked once in
   a CTE (an `IN (SELECT … LIMIT … SKIP LOCKED)` ran again per row under a nested-loop plan — `PartyScheduleIT`). The owner's picks: one-off "Otwórz o" / "Zamknij o"
   first (a weekly plan for clubs later, its own migration, writing into the same two columns); a manual change wins until the next
   planned moment; the guests read "Prośby od 20:00" / "Prośby od soboty, 20:00"; whoever has OPEN_CLOSE sets it, plan Free, the first
   card of "Ustawienia imprezy" with the panel's line "⏰ Zamknie się jutro o 3:00 ✕", quick choices "dziś 20:00" / "jutro 3:00".
   Details: `PROJECT_CONTEXT.md` 5.1. The idea of item 2 — closing a party by itself after hours without requests — fits this model:
   a job that, after N hours without a request, closes the party through `PartyScheduleService.setActive` (or writes `next_close_at`);
   not built. To try on a phone: the native day and time fields in an iPhone's Safari and on Android.
6. **"Kiosk dla gości" — a tablet at the bar for guests without a phone** (V56, Pro; the owner, 2026-10-30, after Rekwest's kiosk) —
   **released 2026-10-31 (#214, V56 — it also adds KIOSK to the co-organisers' permissions).** The owner's picks: Pro; with votes; whoever has the new permission KIOSK
   makes the link; the most wanted beside the form, as the TV screen. A guest's turn is a session ("Następny gość", or by itself after a
   minute without a touch); the kiosk's own limits (3 requests a minute, 20 👍 per 10 min) in place of the address's; a request marked
   "🖥 kiosk" in the queue. After the review of 2026-10-30 (three fixes, each with a test seen red first): "Następny gość" keeps a
   session with a login (it logged the DJ out), a refused request ends its turn by itself too (the next guest found the last one's
   words and dedication), a lost 👍 goes to the kiosk's address instead of reloading (on an answer that sent the request again).
   Then the review's other points: the list not put in place under a finger (5 s after a touch, 15 s after a 👍's note, an answer
   asked for before a 👍 dropped, the focus kept), "Następny gość" sent in the background (the Wi-Fi down: no browser error page), a
   party closed meanwhile sends the kiosk to its page, the kiosk's limit of 👍 said as the kiosk's, "Wyłącz" without Pro, the request's
   way in `GuestRequestService` (no controller in a controller), "🖥 kiosk" in the history and "Z kiosku" in the summary and a column of the CSV,
   a guard test that V56's words are the stored whole set. Then the layout (the owner's screenshot): one screen, the page never
   scrolls — the list scrolls in its card, "Następny gość" under the form (ten songs had pushed it under the screen of every tablet).
   Then the second review (2026-10-31): the list keeps its place in its card (a refresh or a 👍 threw it back to the top) and fades
   while more is below; a fetch with no answer is given up after 10 s (a hung "Następny gość" held the kiosk for good); the kiosk loads
   its page only once that page answers (the reload every 10 minutes could leave it on the browser's error page); no 👍 while
   "Następny gość" is on its way; a phone scrolls as a page (on 360 × 640 the list had no height); a warning when the kiosk is opened
   with a login (the DJ's panel on a tablet at the bar). Then the review's rest: the secret out of the tablet's address bar (a cookie
   for `/k`, the page shows `/k`), the kiosk's limit of 👍 says the real wait, the same 👍's note read out twice, "Usuń stary link
   kiosku" with a line why on the card without Pro.
   Details: `PROJECT_CONTEXT.md` 5.1. To try on a real tablet: an iPad in Guided Access and an Android tablet
   with the screen pinned, the native keyboard over the form, the suggestions.

7. **The library's details (V57) — variant B of the analysis "Tryb „tylko z biblioteki”"** (the artifact
   https://claude.ai/artifact/7nEtKmgJkVMUie3K5dBT2u; the owner, 2026-11-04: "zróbmy na razie B") — **released
   2026-11-04 (#221, V57 and V58; V60 with #224)** (still to do: upload a rekordbox collection again and see "128 BPM · 5A" beside "✓"
   in the queue). Each song is kept as the file writes it beside
   its key (artist, title, from rekordbox the tempo, key, genre, year; never a path, notes, rating or play count); the queue shows the
   tempo and the key beside "✓" / "?"; the libraries of before stay (their marks as they were; a rekordbox one is asked for again on
   its card). Two causes of a false "✗" fixed with it: a rekordbox track never tagged (no artist, "Wilki - Baśka" for its name) is read
   by its name, both ways round; an M3U's file name loses a track's number ("01 - ") and its underscores. The privacy policy PL / EN
   says what is kept now. The owner tried it locally (2026-11-04, a screenshot): "✓ Masz 128 BPM · 5A" in the queue.
   **Then D0 (V58; the owner, 2026-11-04: "zrób D0")** — on the same branch: the guests' suggestions (iTunes's, as before) with the
   songs the DJ has first, "✓ DJ ma" — the party page and the kiosk ask `GET /p/{code}/library/has` for the suggestions shown (at
   most 10, "✓" only, waited for at most 600 ms); nothing is refused, free text stays. "Podpowiedzi gości" in the library's card, on
   by default (`party_settings.library_hints`); the privacy policy PL / EN says it. Chosen over the full D because Railway's
   PostgreSQL volume is 500 MB (121 MB used, 2026-11-04): a trigram index of whole libraries would fill it after a dozen large ones.
   Next, only if DJs ask: the full D (the library searched — `pg_trgm` + `btree_gin`, which Railway's image `postgres-ssl:18` on
   `postgres:18-trixie` should have: check with the query of the analysis; a bigger volume), then "tylko z biblioteki" (✗ refused,
   "?" and ⭐ through, the nearest songs offered). Open: a real rekordbox export and an M3U of VirtualDJ / Serato to check the fields
   (the fixture is built by hand); whether the rating should filter anything. To try: the test files the owner was given
   (`biblioteka-test-rekordbox.xml`, `biblioteka-test.m3u8`), the guest page typing "wilki".
   **Then V60** (the owner, 2026-11-04: "jeśli 3 jest łatwe … możesz zrobić"): one word's two spellings make one key — "Livin'" /
   "Living", "Stayin'" / "Staying", "Mambo No 5" / "Number 5" were "✗" —, the keys saved before changed the same way by the migration.
   Still apart (not done: the stored keys have no spaces, so such a rule cannot be applied to them): "&" / "and" in a title ("Rock &
   Roll"). The owner has no library of their own: a Spotify playlist exported with Exportify (CSV) can be made an M3U8 to try the
   matching on real titles; rekordbox's own format only from rekordbox (free) with a few files.

8. **"Motyw dla gości" (V59) — variant A′ of the analysis** (the artifact https://claude.ai/artifact/T8uNK1tcQm4nynE53DK1uU; the
   owner, 2026-11-04: "zróbmy A′, Free") — **released 2026-11-04 (#224, V59; #226
   the ghost).** The owner's picks: Free; whoever has VIBE sets it (the staff too); the New Year's theme
   made a universal one, a birthday too ("Konfetti"); "Świąteczny" for the winter one; "Straszny" for Halloween, scarier (the analysis's
   orange kept, a near-black page, a violet mist above and a dark red one below, a dark drip with a small ghost, a bat and a spider, the DJ's name in
   Nosifer's dripping capitals); the TV in the same change; the print's choice apart, its editor saying the guests' theme ("Strona
   gościa: … · zmień"); the ornament's band (56 px above the card, the card 36 px lower; none in the kiosk) and our logo's cyan "2" kept —
   left to me, as recommended. Details: `PROJECT_CONTEXT.md` 5.1, 6.7. To try on real phones: each theme in a dark room (the contrast is
   measured, the feel is not), Nosifer's "Gra: …" with a long DJ name, the TV at the venue; a photo of the TV in "Straszny" for Instagram.
   Next, only if DJs ask: the DJ's own colours (Pro, on the same tokens: a contrast fix and the statuses' hues kept away), more themes
   (each a block of tokens and an SVG; `GuestThemesCssTest` checks it), a summer one once a hue far from the statuses and the cyan is found.
9. **"Podsumowanie wieczoru" — v1 and v2 of the analysis** (the artifact https://claude.ai/artifact/C9kWpRuZ8h5pbnbPDS6Fvx; the owner,
   2026-11-04: "Zrób v1 w całości, potem zaczniemy v2", the open questions left to me; then "zrób razem z v2" for the bar's width on a
   computer) — **released 2026-11-05 (#228, V61, V62 and V63; v3 and the
   refusals before the AI with it).** **v2:** an evening lasts 13 months — instead of a snapshot of the counts
   (planned), the statement that deletes requests ("Wyczyść historię", the 30 days' purge) copies what the summary needs of each into
   `evening_song` (`KEEP_FOR_THE_SUMMARY`; no guest's words, no name of a request the AI rejected): a clear in the middle of a party
   loses nothing and no 06:30 job is needed; the page reads both tables. The evenings' list up to 52, by month; the DJ's title of the
   evening and the hosts' read-only link `/s/{token}` (30 days, one an evening, "Nowy link", "Wyłącz link", `noindex`, no referrer) in
   the panel "Dla gospodarzy" of the hosts' version (`evening_summary`); the bar one compact row on a computer (the owner's screenshot:
   the list half the screen wide); the privacy policy's section 5 and "Wyczyść historię"'s question say the summary keeps the songs.
   Tests: `EveningSummaryIT` (seen red without the copy), `AccountDeletionIT`, `PartyCodeChangeIT`, browser scenarios
   `summary-hosts-panel-phone`, `summary-shared-page`. Kept for Free too (the copy does not ask the plan), read with Pro. **v1:** (no migration). The numbers: a song asked for again is one line (`EveningSummaryService.Song`, by
   `LibraryKey`) — it was twice in the most wanted and in "Chcieli, a nie usłyszeli" though it played; four counts (played, the guests'
   votes, the songs wanted, rejected by the AI), the rest in a line; the evenings' list with the votes (`findEvenings`,
   `SongRequestRepositoryIT`); the half-hours counted in time (the night the clocks go back). The look: the bar in three rows on a phone
   (the counts at ~300 px, were ~560), bars of an SVG in the accent, artists of two songs or more only, what played folded on a phone and
   in two columns on paper. "Dla mnie / Dla gospodarzy" (`view=hosts`): the hosts' version without the DJ's own — one A4 page for ~40
   played. "Kopiuj listę" of the library's gaps; the CSV with four columns at the end. My picks: the switch on the same page; the hosts'
   version without "Chcieli, a nie usłyszeli"; no title from the poster (its heading is a call like "Piosenka dla Pary", and today's, not
   that evening's) — the title is the DJ's, typed (v2). Details: `PROJECT_CONTEXT.md` 5.1. **v3** (the owner: "ok, rób v3"; after v2
   on the same branch, **V62**): why the AI rejected — saved with the request from what the code knows (on the recently played list
   the AI was given: "już grała"; else "nie pasowała"; the prompt unchanged), counted under the rejections, "Odrzucone przez AI" listed,
   a CSV column; "Ostatnie wieczory" (up to 8 around the shown one, from the evenings' query); "Do internetu" in the hosts' panel — a
   story or a post drawn in the page (`summary-social.js`, as the poster's), shared or saved. **Later:** the morning e-mail with the
   summary's link waits for item 1c's sender. **Then** (the owner: "prośby odrzucone jeszcze przed AI — możemy zrobić"; **V63**): the
   requests refused before the AI (the hosts' "nie grać" list, a song the DJ skipped lately, a mood or a message) counted per evening and
   reason in `evening_refusal` — no song, no guest's words —, one line "Zatrzymane, zanim zapytano AI" in the DJ's version.
10. **The guide's videos on "Jak działa Scan2Play" / "How Scan2Play works" — waiting** (the owner, 2026-11-12: not now). Five videos a
   language (setting up, the QR print, the party, the phone, after it; ~27 MB of mp4) with their `<figure>`s, CSS and
   `GuidePageRenderTest.assertTheVideos` are on the branch `claude/epic-noether-ikboeo`, PR #259 kept as a draft — not merged, so
   nothing of them is in `main`'s history; once merged, every recording stays in it for good (mp4 does not delta). The review of
   2026-11-12 found in them: the cursor and the highlight left on the next row after "Pomiń" / "Zagrane" / "Przywróć" (video 3 at
   ~34 s looks like skipping Queen, while Smash Mouth is skipped), the undo bar gone before "Cofnij" is clicked (video 3, ~30 s), the
   16:9 captions unreadable on a phone (~6 px at 390 px), captions too short or over what they name, one-frame black flashes between
   pages, test data ("HARN1", "DJ Koko", dates of the history and the summary that disagree), "Puściłeś" / "pominąłeś". **Back to it
   when:** the recording script is in the repo (next to `src/test/browser/screenshots.py`) — a changed screen means recording again;
   those faults are fixed; the captions are readable on a phone (zoom on the place of the action, or upright videos); and where the
   files live is decided — the repo (a version in the file name, a purge of Cloudflare after a change) or Cloudflare R2 on its own
   host (`media-src` in the CSP, a sentence in the privacy policy). Meanwhile the guide's text alone covers what the videos show.
11. **A guest's message to the DJ, and the guest's contact — variants B0 and A0 of the analysis "Wiadomość gościa do DJ-a"** (the
   artifact https://claude.ai/artifact/PccjYWtKHVmc8zWtSwLtq8; the owner, 2026-11-12: "zrób B0 i A0, Pro, e-mail i telefon") — **on
   `claude/blissful-fermi-izymid`, not released (V67).** The analysis: of the cases (wishes, thanks, "I want to book this DJ", a remark
   during the set, a problem) only the lead is worth a feature, and it needs no guest's data with us. **B0:** the DJ's e-mail and phone
   for bookings (Pro with the profiles, `PlanFeature.PROFILES`; the organiser's alone; the card "Profile, kontakt i napiwki") in
   "Zarezerwuj tego DJ-a" — under an accepted request and on "party ended", a `mailto:` with the subject filled in (the evening's date
   under a request) and a `tel:`; the guest writes or calls outside Scan2Play, which sees nothing; the box shows with a contact alone
   too (before: only with a profile). Not on the party page, the kiosk or the TV. Cloudflare's "Email Address Obfuscation" is off
   (checked 2026-11-12: the addresses on `/privacy` are plain) — switched on, it would rewrite the `mailto:` links. The privacy policy
   PL / EN (the DJ's contact, public; the message goes outside Scan2Play; kept until changed), the terms' Pro list, `/pro`, the guide.
   **A0:** the refusal "a mood or a message, not a song" says where the words can go — "Chcesz coś przekazać DJ-owi? Wpisz piosenkę, a
   swoje słowa dopisz w „💌 Dodaj dedykację”." (only while dedications are on; the kiosk too). **Later, only if DJs ask:** A′ — "Podziękuj
   DJ-owi" after the party (no contact, checked by the AI, its own limit outside the Free plan's 150, read in the evening summary).
   **Only on conditions:** B — a form with the guest's contact (the DJ the controller, Scan2Play the processor, art. 6(1)(b), "18+",
   30 days, the owner only; no log, e-mail or AI) — once B0 shows the demand and the privacy policy names the controller, the legal
   bases and the guests' rights (missing today, whatever this idea becomes). **Rejected:** a message during the party (A), the DJ's
   answer on the guest's page (C), a chat (D) — they distract the DJ at work, need moderation, and C would not outlive the guest's
   30-minute session.

12. **"Życzenia przed imprezą" — variant A of the analysis "Prośby przed imprezą"** (the artifact
   https://claude.ai/artifact/SWNHdiZB3q1MoK6Twkah77; the owner, 2026-11-13: "dobry pomysł (nie tylko na wesela)", then A "tak", Pro
   and the hosts "jak uważasz", the limits "tak", "nowe uprawnienie", the print "od razu wzór") — **on `claude/happy-carson-5odcet`,
   not released (V68 → a database copy first).** The guests of a wedding, an 18th, a ball, a company party write the songs they want
   before it, on the event's own link (`/w/{token}`, on the invitation or in a message): five a guest, nothing of them kept, no other
   guest's wish shown (no AI checks them). The DJ (`/dj/wishes`, the permission WISHES, Pro) makes up to five open events — a party has
   one code for every event, so the wishes are an event's —, sees them counted, the most wished first, marked by the library, and moves
   the ones to play to the hosts' "⭐ Koniecznie zagrać" (the hosts see only those); a line without "Artist - Title" is listed apart, to
   check. "Drukuj zaproszenia": the QR print of the event's link, its own words, the occasion "Zaproszenie" — an editor that saves
   nothing. Deleted a week after the party. The privacy policy PL / EN, the terms, `/pro`, the hosts' page (the guests' wishes the
   hosts gathered themselves go in "⭐" too). Details: `PROJECT_CONTEXT.md` 5.1, `docs/context/05-1i-wishes.md`. To try: a real
   invitation printed (the cards cut to an envelope's size), the link on a phone, "⭐" before a party and the queue's "⭐" during it.
   **Later, only if DJs ask:** an e-mail three days before the party ("84 życzenia, 6 nie masz w bibliotece"); the AI for each wish
   (the list clean enough for the hosts to see whole). **Done (V94, the owner, 2026-12-30):** the guests see the others' wishes and give
   them a 👍, each checked by the AI first — only whether it is a song and which one, not the style ("przepuścić"). **Rejected:** the
   wishes as requests in the evening's queue — weeks-old wishes would bury the room's requests, and "⭐" already carries what the DJ picks.

13. **The ideas of 2026-11-13 — parked** (the owner, 2026-11-17: "na razie odpuszczamy"; nothing of it is being built). **"Propozycje z listy DJ-a"** (the owner's "Wylosuj z playlisty
   DJ-a"; the artifact https://claude.ai/artifact/YY17E3WR3GzzQA2zsJ1x3C): a random song of the whole library is weak (intros and
   edits, songs off the vibe) and lists the library to a script (~99 % of 20 000 tracks in a day from ten addresses), against the
   privacy policy; the analysis recommends B — "Nie wiesz, co wybrać?", three songs of a short list the DJ uploads as the guests'
   (≤ 300, kept in memory), without the played, waiting and "🚫" ones, sent without the AI, "🎲 z propozycji" in the queue. Its variant
   0 is done: the hint to vote 👍 stands above the guests' list now, on the kiosk and the TV too (it was under the list, below a
   phone's screen). Measured: `TABLESAMPLE` samples the whole table, not one party's — no use. Open: B at all, Pro or Free, the list
   uploaded apart or as a second playlist of the same file, the dedication with it, the limits. **Not now** (the owner): "🎶 Leci
   Twoja piosenka!" (the guest page would ask the server every half minute); 🔥 for the song that plays. "Co to było?", parked here
   for want of the DJ's set, is built with it (item 21, 4, V83). **Good, not started:** "Brakuje Ci" — the songs asked for at several parties of the last 30 days that the library has not.

14. **The guests' song suggestions: a single word completed to an artist** (the owner, 2026-11-16: "shak" gave "Shik Shak Shok", not
   Shakira) — built on `claude/awesome-sagan-hhc11y`: a hand-written list of ~380 artists (~200 Polish) in `song-autocomplete.js`, only an addition
   to iTunes's answer, never from the DJ's library; with it each song's versions once and no padding without the typed words. The
   list's review every few months (next 2027-02, `tools/check_artists.py`) and **the learning to come** — an endpoint of the
   artists guests asked for across parties, after a few dozen real parties: `docs/song-suggestions-artists.md`.
   **iTunes's search hides explicit-only songs — (1) below built on `claude/explicit-suggestions`** (the owner, 2026-12-30, after
   "american idiot green day" on a list of wishes; with a line that any song may be typed) — measured first (the owner, 2026-12-03: "safaera" gave only "Party Tyme
   Karaoke", "American Idiot" not there). `/search` returns no song marked explicit, whatever the store (PL, US) or `explicit=Yes`;
   a song with a clean version on Apple Music is found (WAP, Lose Yourself, HUMBLE.). `/lookup?id=<artist>&entity=song` does return
   them (Green Day: "American Idiot", explicit). Of 42 party songs 4 are missing for this reason (~10%: American Idiot, Safaera,
   Tití Me Preguntó, SICKO MODE). The guest can still send the song as typed (`songName`, the suggestions only help). Weighed:
   (1) the artist's catalogue by `/lookup` when the typed words name an artist of the answer — finds all 4, but only with the
   artist typed, and one more ask against iTunes's ~20 a minute per address (a venue's shared Wi-Fi); (2) the title read from a
   karaoke version ("Safaera (made popular by Bad Bunny, …)") — **rejected**: a karaoke version only for 1 of the 4, guessed
   names; (3) another source on the server (Deezer: explicit songs, popularity) — a new dependency, its terms and one Railway
   address's limit. The owner's pick then: nothing; the better answer is "Later" A in `SESSION_HANDOFF.md` (the DJ's library
   first in the suggestions — a song the DJ has is found whatever iTunes hides). (3) is out: Deezer's terms (2026-10-27) allow no
   commercial use and none with AI without its written consent. Built, (1) finds American Idiot also without the artist (by the
   album's name) and Patointeligencja, for which the search has only a remix; not Safaera or SICKO MODE typed alone.

15. **"Pytanie do gości" — the DJ's own question to the room** (the owner, 2026-11-19: "DJ miałby możliwość zamiany strony gościa na
   swoje pytanie … TAK/NIE … wyniki, wykres"; then 2–4 answers "od razu", a new permission, the plan and the results to the guest
   "jak wolisz") — **on `claude/upbeat-franklin-3aa8i3`, not released (V74, no rows moved).** Not the guest page swapped: a card above
   the request form (the guests came to ask for a song), and on the page "DJ nie przyjmuje teraz próśb" — a DJ who closes the requests
   asks alone. Pro (`PlanFeature.POLLS`, as the kiosk and the wishes), the permission POLLS (V74 gives it to the co-organisers' whole
   sets). The guest sees the results after answering (and everyone 15 minutes after the end); the TV shows the question and its bars.
   The DJ may keep the results for later (V75; the owner, 2026-11-19: "poczekać na końcu w razie zabawy"): picked per question,
   switched any time; then the guests and the TV see only how many voted, "↻ Sprawdź wyniki" on the phone.
   The TV may keep the song list while a question is asked (V76; the owner, 2026-11-19: "na TV dalej chcemy widzieć głosy"): a switch
   on each question; rejected: both on one screen (unreadable across a hall), switching by itself (the DJ loses the moment).
   Details: `docs/context/05-1j-polls.md`. **Later, only if DJs ask:** the questions in "Podsumowanie wieczoru"; a CSV. **Rejected:**
   the guests' own words as answers (moderation, the AI, the privacy policy); quizzes with points and names (personal data, a bigger
   feature); the AI checking the DJ's question (their own words, as the vibe note); the kiosk (one device, many guests).

16. **"Trendy próśb" — what guests ask for at every party (the owner, 2026-11-20: "zacznijmy od 3"; the artifact
   https://claude.ai/artifact/RuFmijFHyhEftWPBEtJAWk; then "rób 0") — **variant 0 on `claude/trendy-report`, not released (no
   migration): "Trendy" in the owner's daily report (`SongTrendsService`, Section 5.1c); A–D wait for its numbers.** A reason for a DJ
   to open the panel in a week with no party, from data only Scan2Play has. The rules: parties counted, not votes — a party is a
   DJ's, so it is DJs (the report says "DJ-ów"); only requests the AI let through (`checked`), not the DJ's, the demo's or the
   owner's test parties' (`TRENDS_EXCLUDE_PARTIES`); a song of 3+ DJs, a list only with 10+ DJs in 28 days; "rising" = the last 14
   days against the 14 before (review 2026-11-21 P14); computed nightly after the purge, kept in memory. **0** (recommended
   first): a "Trendy" section in the owner's daily report — does the data suffice? **A:** a card "Na topie" in the panel (top 10
   Free, the whole list and "masz / brakuje Ci" from the library Pro — item 13's "Brakuje Ci" lives here); **B:** a Monday e-mail
   (a switch, consent, the privacy policy); **C:** a public `/trendy` (marketing, threshold 5); **D (later):** per occasion — needs the
   DJ to mark the evening's occasion. A and C need a line in the privacy policy PL / EN. Open: 0 or A first, the thresholds, the
   Free / Pro split, C at all.

17. **"Plan imprezy" — a plan of the evening shared by the DJ and the hosts (the owner, 2026-11-20: "potem 1 trzeba rozpisać", then
   "Tak, rób A"; the artifact https://claude.ai/artifact/NJz27XaayjKZrXmKHariGU) —
   **variants A and B on `claude/event-plan`, not released (V77, only adds: no database copy needed).** The DJ gathers the same things
   before every wedding in Word, a Google form and calls. The owner's five picks taken as recommended: the plan belongs to a wish event
   (`wish_event`), a hosts' link per event (`/h/e/{token}`; the party's own `/h/` link stays), Pro only, the templates wesele /
   osiemnastka / urodziny / impreza firmowa, A then B. One more pick of ours: the event has its own two lists, put over the party's by
   "Użyj list na imprezie" — two weddings planned at once must not overwrite each other. Details: `docs/context/05-1i-wishes.md`.
   **B, done too:** a card "Plan wieczoru" above the queue on the event's evening (the next moment counted down by the DJ's device,
   ticked off on it, "📋 z planu" in the queue). Its review (`docs/history/review-2026-11-21-event-plan-trends.md`) and the fixes:
   a save over a plan changed meanwhile refused with the typed content kept, a limit on the hosts' link, the card only with WISHES,
   "Użyj ich" on the card, ticks by name, the countdown in Polish time, two plans a day, the settings' row "Życzenia i plan imprezy".
   **Known limits of B:** one is left — the ticks are kept on the device that made them (the DJ's phone does not see the
   computer's). The countdown counts in Polish time already (the server's `data-at`), and the queue's poll every 3 s is answered from
   30 s in memory (#295). **"Życzenia" → "Wydarzenia":** done — the page is "Wydarzenia", what the guests wrote "Piosenki gości", the plan "Plan"
   (`05-1i-wishes.md`, "The words"); an event's own lists work by themselves on its day, "Użyj list na imprezie" is gone. **Later, only if DJs ask:** C a push 10 minutes before a moment; D the DJ's own templates; E the
   plan in the hosts' evening summary. **Rejected:** a chat or comments, contracts and payments, a form builder first, the AI checking
   the plan.

18. **A program on the DJ's computer that reads what really plays — variant E released with #297, then parked (removed 2026-11-21); item 19 is the way** (Claude's idea, 2026-11-20, the third of
   the three "to bind the DJs" with "Trendy próśb" (16) and "Plan imprezy" (17); the owner: 3 first, then 1 — this one
   not picked yet). A small program in the background reads the play history of VirtualDJ, Serato or rekordbox and sends
   it to Scan2Play: a request is marked "Zagrane" by itself (no tap during the set), and it unlocks what item 13 parked
   for want of the set's data — "🎶 Leci Twoja piosenka!" for the guest, "Co to było?" (the night's whole set for the
   guests), the evening summary with every song played, not only the requested ones. Binds the DJ: it works at every
   party and takes a chore away. **Risk, to check first:** every program writes its history differently, and not every
   one in a file that can be read while it plays — try one (the one most of the DJs use) before promising any. **Open:**
   which program first; a Java tray app or a small native one; how it logs in (a device token made in the panel, as the
   kiosk's link); what the privacy policy says (the DJ's set is the DJ's data).
   **The analysis (2026-11-21; the artifact https://claude.ai/artifact/Psa7Ve58PHUmVzAFMtJGTA; no code in the app):** the sources are
   the open-source readers on GitHub (What's Now Playing, SSLScrobbler, pyrekordbox) — the vendors' sites were out of the session's
   network, their forums seen only as search snippets. **VirtualDJ** — low risk: `Documents/VirtualDJ/History/<date>.m3u`, plain text,
   a line `#EXTVDJ:<time>…<lastplaytime>…<artist>…<title>…` appended once a song played `historyDelay` (reported 45 s), read while it
   plays; no official "now playing". **Serato 2/3** — low: `Music/_Serato_/History/Sessions/<n>.session`, binary chunks appended on
   every load / eject. **Serato 4** — medium: `master.sqlite` (unencrypted, `history_entry` of the open `history_session`), read
   read-only; not tried on a real file. **rekordbox** — high: `master.db` SQLCipher; rekordbox 7's key is typed in by hand (a debugger
   or "known sources"); no official output (a request on Pioneer's forum). **Traktor** — high: only its Broadcasting (a local Icecast
   stream), turned on every set. **djay Pro** — medium ("basic" in What's Now Playing); **read since 2026-12-03** (`DjayLibrary`,
   tried on the owner's Windows 11, djay Pro 6.0, a request marked by itself on production;
   `tools/spike/djay_spike.py`; Section 5, `05-1d-panel-heading-queue.md`). **Poland:** no data; the world's census 2026
   (Digital DJ Tips, club-heavy): rekordbox 34 %, Serato 27 %, VirtualDJ ~17 %; the guess for wedding DJs with a laptop: VirtualDJ
   and Serato — to measure first (a question "Na czym grasz?" to the DJs; `dj_library.format` read-only on production; Railway's logs
   hold 7 days, no upload in them). **The spike** `tools/spike/dj_history_spike.py` (reads, sends nothing; `selftest`): four real
   Serato 2.4 / 2.5 session files read (3, 16, 51, 5 songs); a song without tags has no artist and the file's name as its title, so
   the match splits "Artist - Title" and a title alone only asks "Chyba leciało, potwierdź". **Into Scan2Play:** a card "Program na
   komputerze" (a 6-digit code for 10 minutes swapped for a token; table `dj_device` with its hash, "Ostatnio", "Odłącz"; Pro), `POST
   /api/device/plays` with a bearer token (≤ 20 songs, no path, idempotent), matched by `LibraryKey` (V42) to the waiting requests →
   `markPlayed`; a song off the requests to `evening_play` (the summary's whole set, the AI's "already played", later "Co to było?");
   1 call per 5 s, 600 songs a day, 3 devices a party; never in "Trendy" (16); a line in the privacy policy. **Variants:** E (recommended
   first) no program — the panel in Chrome / Edge reads the History folder (File System Access API; VirtualDJ and Serato 2/3 only, the tab
   open on the DJ's laptop); A a Java tray app (jpackage; signing: Apple 99 USD a year and notarisation, a Windows certificate and
   SmartScreen); B Electron; C Go / Rust; D a script (a beta with 1–2 DJs). **Not to promise:** rekordbox, Traktor, CDJs without a
   laptop, the DJ's phone, "at once". **Open for the owner:** E first or A at once; the question to the DJs before building; rekordbox
   left out (recommended) or with a typed key; Pro or Free; the whole set kept or only the requests marked; "Leci Twoja piosenka!" and
   "Co to było?" with it or later; 1–2 DJs for a beta with a real history file.
   **Seen on the owner's Windows (2026-11-21):** VirtualDJ's history is in `%LOCALAPPDATA%\VirtualDJ\History` (`<date>.m3u` and
   `tracklist.txt`), not under Documents as the sources say — VirtualDJ's wiki: new installs keep their data in AppData — and **Chrome refuses
   it** ("Nie można otworzyć tego folderu, bo zawiera on pliki systemowe", the owner's try). So E reads Serato 2/3 (Music) and an older
   VirtualDJ install (Documents) only; a newer VirtualDJ on Windows needs the registry's `HomeFolder` moved (not for a DJ; reported
   to fall back to AppData) or the program of item 19. **Variant E, built (the owner, 2026-11-21: "to zróbmy na razie E"; after "Brave?" and "musimy płacić?" — A needs Apple's 99 USD a
   year and a Windows certificate, else the DJ meets Gatekeeper's "Otwórz mimo to" and SmartScreen):** "🎧 Z programu DJ-a" over the
   queue reads VirtualDJ's or Serato 2/3's history folder in Chrome / Edge on a computer (`play-history.js`) and sends each new song to
   `POST /dj/dashboard/plays`; `DeckHistoryService` marks only a "✓" match played. Pro (the owner, 2026-11-21, after the review — `PlanFeature.DECK`, with the program; it counts once
   `PLANS_ENFORCE` is on), nothing of the set kept (a song off the requests dropped; the privacy policy says so),
   no "Chyba leciało, potwierdź" for a title alone yet. Details: `docs/context/05-1d-panel-heading-queue.md`. **Its limits:** Firefox,
   Safari, Brave (only behind a flag) and phones see no button; Serato 4 and rekordbox not read; the tab must stay open (a background
   tab's timers may slow to one a minute — not measured); Serato writes a song when it is loaded on a deck, so "Zagrane" may come
   a little early. **To try:** a real VirtualDJ and a real Serato history at a party (the formats are from the open-source readers and
   Serato 2.4 / 2.5 sample files). **Still open:** Pro or Free; the whole set kept for the summary and "Co to było?"; "Leci Twoja
   piosenka!"; A (a tray app) if DJs of other browsers ask.
   **Variant E parked (the owner, 2026-11-21, after the program of item 19 worked on a real Windows 11):** removed from the panel —
   "W tej przeglądarce (Chrome, Edge)", "Wskaż folder historii", `POST /dj/dashboard/plays`, the browser scenarios `deck-reader-*` —
   because a DJ would get lost choosing between two ways in one card; the card shows the program only. Back only if the program does not
   work out. Its code: commit `6c25e0a` (the merge of #297 on `main`): `js/dashboard/play-history.js`, `DjSongController.deckPlays`,
   `src/test/browser/scenarios/play-history.js`. The server's `DeckHistoryService` stays (the program uses it).

19. **A program in the tray on the DJ's computer — item 18's variant A, stage (1) released (#297 `main`, #298 `dev`, V78); tried on a real Windows 11** (the owner, 2026-11-21: "rozpisz wariant A", then "to może zrobimy wersję A?" once Chrome refused AppData; after
   E is built: E first, A only if the DJs use E and those of other browsers ask). What E cannot: Firefox, Safari, Brave and the tab
   left open; the folders a browser may not open (Serato 4's and djay's databases under `AppData` / `~/Library`); the hardware.
   **The program:** Java 21 + `jpackage` (the server's language; an installer with its own Java, ~40–60 MB — a guess), a tray icon
   (`java.awt.SystemTray`), a separate Maven module outside the app's `src/` (its own release, never deployed to Railway); it reads
   files only — never the screen, other programs or their memory (an antivirus flags that, a DJ would not trust it) — and sends the
   artist, title and time of each new song, never a path. **Logging in:** a device token, as the kiosk's link — "Połącz komputer" in
   the panel shows a 6-digit code valid 10 minutes, the program swaps it for a token of 128 bits; a table `dj_device` (the party, the
   token's hash, a name, created, last seen; a migration), the panel's card "Ostatnio: 21:43" and "Odłącz"; at most 3 a party.
   **The server:** `DeckHistoryService` as it is; a new `POST /api/device/plays` with `Authorization: Bearer` (no session, no CSRF, the
   same ≤ 20 songs and the same match), 1 call per 5 s and 600 songs a day a device; a revoked token 401, the program says "Połączenie
   odłączone w panelu". **Stages:** (1) VirtualDJ and Serato 2/3 (the parsers of `play-history.js` in Java), Serato 4 (`master.sqlite`
   read-only, `sqlite-jdbc`), the pairing, Windows and macOS — roughly 1–2 weeks of work plus tries on a real Mac and PC (a guess); (2)
   djay Pro (its `MediaLibrary.db`; built 2026-12-03, item 18); (3) Traktor — the program listens as a local Icecast server Traktor broadcasts to (as What's Now
   Playing does; the DJ turns broadcasting on each set, the artist sometimes missing); (4) CDJs / XDJs on a network — the Java library
   beat-link (Deep Symmetry; not beside rekordbox on the same computer), only if customers play clubs. **Not planned:** rekordbox's
   encrypted `master.db` (a key typed in by hand, AlphaTheta's licence, broken by each update); recognising the sound (paid services,
   a microphone, mistakes on mixes). **Installing and costs:** macOS — the Apple Developer Program 99 USD a year and notarisation, else
   the DJ goes through System Settings → Privacy & Security → "Open Anyway" (since macOS 15 the right-click "Open" is gone); Windows —
   unsigned: SmartScreen's "More info → Run anyway"; signed: Microsoft Artifact Signing (~10 USD a month, from memory; whether it takes a
   person from Poland is to check) or an OV certificate (hundreds of PLN a year); even signed, warnings until the program has a
   reputation. Updates: the program asks the server for the latest version and opens the download page (no auto-updater). **The way
   to it:** a beta unsigned with the 1–2 DJs of E's tries, the signing paid only for a release to everyone. **Open:** A at all (E's
   numbers first); Pro only (recommended, as the kiosk); which stages after (1); the support it needs (an installation guide, a page
   of "it does not see my songs").
   **Stage (1), built (2026-11-21):** `deck-agent/` (Java 21, Swing and the tray, `sqlite-jdbc`; VirtualDJ — the registry's
   `HomeFolder`, `%LOCALAPPDATA%`, the Documents —, Serato 2/3 and Serato 4), the panel's "Program na komputerze" in the card of "🎧 Z
   programu DJ-a" ("Połącz komputer", the computers, "Odłącz"), V78 `dj_device`, `/api/device/pair` and `/api/device/plays`; details:
   `docs/context/05-1d-panel-heading-queue.md`. Tried end to end in the container: the app on a throw-away database, the real program
   (`--console`) paired by a token, a VirtualDJ file written line by line → the request "Zagrane", the other one and the earlier set
   untouched; 400 / 401 / 403 and no session as they should be. The packages: `.github/workflows/deck-agent.yml` by hand ("Run
   workflow"), unsigned zips for Windows and macOS (~127 MB unpacked on Linux; less without the locale data). Taken as recommended:
   nothing of the set kept, Polish only; Pro (the owner, 2026-11-21). **Tried (the owner, 2026-11-21, Windows 11 with VirtualDJ 8.5, production):**
   SmartScreen's "Uruchom mimo to", the history found in `%LOCALAPPDATA%\VirtualDJ\History`, the pairing, a request marked ~47 s
   after it started (VirtualDJ's `historyDelay` ~45 s + up to 3 s), the other one left, nothing marked twice after a restart, both
   "Odłącz", a wrong code; Cloudflare lets `/api/device/*` through (a 401 from the app). Fixed after it: a second copy of the program
   refused (two tray icons), "Wpisz kod z panelu" for an empty code, the window's last three songs marked. **To try:** a Mac (M1 and
   Intel), a Windows account with a Polish letter, the history under OneDrive's Documents; a real Serato. **Still open:** stages (2)–(4); the signing. **Done after the review (2026-11-21):** the download links in the card (the
   GitHub release `zagrane`, written by "Run workflow" from `main`; Windows, Mac with Apple's chips, Mac with Intel) and the
   first start's help; review `docs/history/review-2026-11-21-play-history.md`. Its third pass: the release uploads all three packages together,
   the Mac bundle is signed ad hoc, the program takes the newest history file of all folders (OneDrive's too); the program's "Odłącz ten komputer" removes it from
   the panel too (`/api/device/unpair`, any plan), Windows' known folders asked by PowerShell, the help for a Windows without "Uruchom
   mimo to" (the owner: "jak uważasz").

20. **"Zagrane samo" for Spotify — a try in `deck-agent` (the owner, 2026-11-25: "zrób próbę ze Spotify w deck-agent")**. Spotify's
   Web API (`recently-played`) is not the way: an app in development mode only for a few accounts added by hand, the full access
   since 2025 only for registered businesses with ~250 000 monthly users, the DJ's Spotify login and tokens kept by us, and Spotify's
   terms forbid playing it in public. Instead the program asks Spotify's desktop app what plays now — Windows: its window's title,
   macOS: AppleScript — and a song heard 30 s is a played one (`NowPlaying`; details `docs/context/05-1d-panel-heading-queue.md`).
   The server unchanged. **Tried (the owner, 2026-11-25, Windows, production):** the window read "Spotify (gra: Linkin Park -
   Faint)", the request "LINKIN PARK - Faint" marked "Zagrane" ~30 s after; paused, "Spotify (nic nie gra)"; a request added while
   its song already played marked too (the song sent only at its 30th second, its start within the server's 2 minutes before the
   request — a request added later in the song stays; the owner: "to raczej dobre zachowanie"). **To try:** a Mac (macOS's question
   about controlling Spotify), an ad, Spotify closed to the tray. **Open:** marking a request whose song plays when it is asked, at
   any minute of it (the program would send "plays now", the server's rule against "zagraj to jeszcze raz" would change).
   Review: `docs/history/review-2026-11-25-spotify.md`. **Then (the owner, 2026-11-25: "czy możemy tak samo dodać Tidal?", "czy
   możemy zrobić sesję multimediów?"):** on Windows Windows' media sessions (`WindowsMedia`) for Spotify and TIDAL — the artist and
   title apart, Windows' documented interface instead of each app's window title (kept for Spotify without a session); TIDAL not on a
   Mac (no AppleScript, macOS' "Now Playing" closed). Deezer or Apple Music would be a name in `WindowsMedia.APPS` each — not added
   untried. **Tried (the owner, 2026-11-25, Windows, a build of the branch):** Spotify works; "TIDAL (gra: Belly Gang Kushington -
   WTF GOIN (feat. 21 Sava…)" — TIDAL has no window-title fallback, so the media sessions' script works; TIDAL Free plays 29-second
   previews only, so no TIDAL song reached the 30 s (the counting is Spotify's, tried). Spotify by default quits when its window is
   closed (no tray); "the window must be open" taken out of the panel's card and the guide (the owner): the media sessions need no
   window, the program's own "okno schowane" stays for a Spotify heard by neither. **Asked the same day, not
   built:** adding the guests' songs to VirtualDJ / Serato by the program — VirtualDJ a playlist `Scan2Play.m3u` (whether it reloads
   by itself is to try) or a plugin; Serato has no API and reads its crates at the start (at most a crate after a restart).

21. **"Zagrane samo" watched — the warning and the test before the party (the owner, 2026-11-27: "zrób 1 i 2", from Claude's list of
   ideas for "Zagrane samo"; "może damy większy wybór" → "Ostrzeż po" 10 / 20 / 30 min or never, 20 by default — 10 alone would
   sound at speeches and the cake, more than 30 is too late).** Built on `claude/funny-hawking-brlqnj`, V81, details
   `docs/context/05-1d-panel-heading-queue.md`. (1) Each computer's row in the card says whether its program sees songs — "widzi
   piosenki · ostatnia 21:43 (VirtualDJ)", in amber "brak nowych piosenek od …" / "program nie łączy się od …" during the party (open, a
   song in 12 h, a guest's request in 60 min — the end of a set at a party left open is no fault), the queue's button amber too; the
   organiser's devices get one push a silence after the minutes chosen. (2) The test: "czeka na pierwszą piosenkę — puść dowolny
   utwór na minutę" in the card, "OSTATNIA PIOSENKA" in the program's window (any song, with its program). Kept on the server: the
   newest song's time and its program's name only (the privacy policy PL / EN changed). Needs a new build of the program for the
   program's name and the window's section (older programs: the time only). Review `docs/history/review-2026-11-27-deck-watch.md`: the
   warning only for a set that stopped (a run of 10 min, V82 — not the test song) while guests ask since its last song (not the set's
   end), only on the computer the set is played on (not a spare laptop), the push to the staff with QUEUE too. Second review
   `docs/history/review-2026-11-27-deck-watch-2.md` (after the release): a set is 30 min of songs or 10 with a guest's request in it (not
   a soundcheck), it goes on after a break of up to 4 h, the guests still asking are two requests 8 min and more after the last song
   (not the set's "one more!"), the DJ's own songs are no guests; the lead gone is amber in the card while guests ask, even after a
   test only; "nigdy" keeps the line true; no migration. **3 and 4 built** (the owner, 2026-11-27: "zbuduj 3 i 4", the picks below; V83;
   review `docs/history/review-2026-11-27-now-playing-and-set.md`; details `docs/context/05-1d-panel-heading-queue.md`): **3 "🎶
   Teraz: …"** on the TV and the kiosk for the guest's request the program marked (only the program's marks, not the DJ's "Zagrane";
   the title only, no dedication — the guest's form promises "Zobaczy ją tylko DJ"; in memory, no query and no new fetch; 6 min or the
   next song; the DJ may switch it off in the program's card — the owner, 2026-11-27, V84); **4 the night's set kept** — every song the program sends, while "Zapisuj set wieczoru" is on (on by default in Pro, a
   switch in the card; kept 30 days like the requests): "Ta piosenka już leciała o 21:30" before the AI for a song among the DJ's last
   "Bez powtórek z ostatnich N" (one rule the DJ knows; 0 = off; only info, no "Poproś jeszcze raz"), "Cały set" in the summary and its
   count in the morning e-mail, "Co to było?" on the guest's page (the last 10, fetched when unfolded). Never in "Trendy" (16). **Not
   built from the same list:** 5 "Chyba leciało — potwierdź", 6 the queue in the program's window; small: the wait from request to play in the summary, "Masz starą wersję programu", Deezer / Apple Music on
   Windows, "Na czym grasz?" to the DJs.

22. **Games for the guests — "Zgadnij piosenkę" built, "Bingo muzyczne" to analyse** (the owner, 2026-11-29: "czy dodałbyś coś jeszcze,
   jakieś gry dla gości?", then "zróbmy najpierw 1, a potem rozpiszesz bingo muzyczne", from Claude's list: 1 "Zgadnij piosenkę", 2 "Pojedynek
   piosenek", 3 "Bingo muzyczne", 4 "Wyzwanie na parkiet"). **1 built** on `claude/zealous-knuth-onh7p4`, V87: a question of "Pytanie do
   gości" (15) with one right answer — hidden from the guests and the TV, with the numbers, until it ends; then ✅, "Trafione!" / "Nie
   tym razem" on the guest's phone and "Zgadło 62% sali" (no points, no names, as 15 rejected); details `docs/context/05-1j-polls.md`.
   **2** — two requests of the queue against each other, the winner to the top — not started. **3 built** (the analysis
   https://claude.ai/artifact/PzPHeW2asRMd5shLEgDo3w; the owner, 2026-11-29: "Wariant B, Trzy etapy, PRO, Nagroda jak uważasz, karta
   jak uważasz"; V88): the DJ's list of 12–60 artists, a 3 × 3 card a guest, ticked by the set, a played request or the DJ's "✔"; only
   the full card wins (Claude's pick: a line comes after 4–6 songs, too soon); the card folded under the question above the field
   (Claude's pick); a code shown to the DJ and on the TV; details `docs/context/05-1k-bingo.md`. The guest picking (the owner,
   2026-11-29: "nie lepiej by gość też sam wybierał wykonawców … bo teraz gość nic nie robi tylko patrzy"; of Claude's three — (a)
   swap a field of the drawn card, (b) pick all nine, (c) as it is — "a) wymiana pól, krótsza wersja jak uważasz, może zostać
   długa"): **"⇄ Wymień" built**, V90 — a field swapped counts from the swap, 3 swaps a card (the owner: "tak, rób z limitem 3", of
   Claude's 3 a card rather than once a field); the card stays 3 × 3. **4** — only if DJs ask (the
   MC's domain, not the guests'). **Not:** a photo wall or the
   guests' words on the TV (moderation, the privacy policy), the tables' ranking with points, games of reaction time (the guest's page
   asks only when looked at).

23. **Several parties of one DJ, each with its own code — later** (the owner, 2027-01-02: "co jakbyśmy wprowadzili dużą zmianę - że DJ może
   mieć kilka imprez i kilka kodów"). Gains: each party its own vibe, lists, queue, history and summary; songs collected for Saturday while
   Friday's party plays; a club with two rooms, an agency; the old code stops working after its party; a reason to pay (one party in Free).
   Costs: the DJ looks at the wrong party's panel while the guests scan the other code (the worst of them); more to decide — the first real
   party's DJ took the simplest way; printed codes; the AI's limits counted by the account; no easy way back. Size L: `party_settings` holds
   the DJ's own (name, links, logo, library, computer) and the party's (vibe, lists, limits) in one row, and `owner_id` is unique.
   **First, built instead:** "Zacznij nową imprezę" under the same code (`docs/context/05-1e-party-hours-theme.md`). Start this one when
   DJs ask for it by themselves, or a club or an agency comes.
