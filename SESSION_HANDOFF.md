# Session Handoff — 2026-12-12

The current state only: the branch, what waits for the owner, what comes next. **Kept short: the whole file ≤ 15 KB, "Start here"
≤ 4 KB, an item ≤ 4 lines.** After each release move to `docs/history/session-handoff-<date>.md`, word for word: the released
items and their checks (migrations applied, the deploy's lines), the previous "state" item, a review's fixed points, the owner's
words behind a decision — keep here only `main` and its deploy, open PRs and branches, what waits for the owner, the next step.
The owner's numbered ideas ("item N") are in `docs/ideas.md`; traps seen before in `CLAUDE.md` ("Mind").

**The history** (decisions, the owner's words, what was tried) is in `docs/history/session-handoff-<date>.md`, one file for each
tidying, by date (from `-2026-09` on). The latest, `session-handoff-2026-12-12.md`: #321 … #362 (the guests' games, "⇄ Wymień", the
code typed by hand, "Twoje konto", djay Pro, the AI's prompt, the full review's fixes, the hosts' plan changes V91, the DJ's day
theme) and every deploy since 11-28; before it `-2026-11-29.md` (#319 / #320, "Teraz leci"), `-2026-11-27.md` (#272 … #318).
Working agreements: `CLAUDE.md`. Architecture and rules: `PROJECT_CONTEXT.md`. Reviews: `docs/history/review-*.md` (the latest
`review-2026-12-29-wishes-queue-per-guest.md`).

## Start here

- **2026-12-12 — the state.** `main` = `51cfe89` (#362: the guide, `/pro` and the legal pages in the DJ's day theme), `dev` = `205fcc4`
  (#361); every PR up to #362 merged, the only open one is #259 (the guide's videos, old). The deploy: 2026-12-10 16:33 UTC
  SUCCESS, Flyway at v91, started in 8.7 s, 0 WARN, 0 × 5xx in 48 h. Every release #321 … #362 and the old "Start here":
  `docs/history/session-handoff-2026-12-12.md`. Next: the owner's pick (below, `docs/ideas.md`).
- **2026-12-29 — the wishes, merged to `dev` and `main`** (#367 … #372; `05-1i-wishes.md`): "Dodaj życzenia do kolejki" (V92), "Piosenek na
  gościa" (V93), the review's eleven points (`docs/history/review-2026-12-29-wishes-queue-per-guest.md`), the card's "Zaznacz / Odznacz
  wszystkie" and Shift + click. The deploys not looked at yet; waits for a look on a phone.
- **2026-12-30 — the wishes, released** (#374, #376; `main` = `f3e8f580`): "Do sprawdzenia" with "Popraw" and "Usuń", the guests see each
  other's wishes and vote 👍 (V94, V95; events made before have it off). The deploy 21:28 UTC SUCCESS, Flyway at v95, no error in the
  log. No deploy on New Year's Eve (a restart also clears what waits over 24 h). Not tried: a real phone, the real AI.
- **2026-12-31 — released** (#377 and #378 to `dev`, #379; `main` = `d4d173c5`): whether the guests see the list of wishes is asked when
  an event is made, "wpisało: 3 · 👍 12" (V96, `05-1i-wishes.md`); the songs iTunes's search hides, and a line that any song may be typed
  (`docs/ideas.md`, item 14). The deploy 10:20 UTC SUCCESS, Flyway at v96, no error in the log. Tried on the owner's phone: the
  suggestions. Not tried: a screen reader, a venue's Wi-Fi, a new event of wishes on production.
- **The song iTunes hides comes sooner** — `claude/late-song-sooner`, its PR to `dev`: on the owner's phone it came 2.5–3 s after the list,
  so at its end once the list was scrolled; now an artist's first 50 songs are asked for (~0.8 s), all 200 only when it is not there. And
  the browser tests no longer fill Windows's table of global atoms (no program could copy a picture until a restart) or the temp folder.
- **Waits for the owner — a look on a phone / TV / in daylight** (all released): "Teraz" on the TV and the kiosk, "JUŻ GRAŁO", "Co to
  było?", "Cały set" (#319); "Zgadnij piosenkę", "Bingo muzyczne", "⇄ Wymień" (#323 … #331); the code typed by hand on `/` (#341);
  "Twoje konto", "Zmień hasło", "Usuń konto" asks for the password (#343, #353); "✏️ nowe od gospodarzy" (#355); the day theme — the
  panel, the way in, the guide and `/pro` (#357 … #362; the emoji on Windows and an iPhone); "Włącz" of the push offer on Android and the iPhone app (P9).
- **deck-agent built from `main`** (the owner ran "Program DJ-a (deck-agent)", 2026-12-13): djay Pro (#347), the 8-character pairing
  code's hint, the full review's 8-S1, 8-S3, 8-B1, 8-B2, 8-W1. Not tried: a Mac, a real Serato,
  in djay TIDAL / local files, decks 3/4, Automix.
- **The full review 2026-12-05** (`docs/history/review-2026-12-05-full/README.md`): P1, the owner's picks, P2, the browser's and
  deck-agent's points fixed and released (#351 … #354). Left on purpose: 4-B2 / 5-J2, 3-B1, 3-B2, 3-S1 (the prompt, with a measure on
  Gemini), 2-W*, 5-W*, 6-W*, 8-W2/W3, the rest of J. The "already played" list
  reads the last 12 h only (`findRecentlyPlayed`, on `claude/quirky-pascal-7ca3cm`, waits for a PR).
- **Waits for the owner (other):** a registration with a password on production (Brevo must send); on an iPhone Enter ("Idź") on
  `/login`, "⭐" and "Nowy link" in "Obsługa"; `TRENDS_EXCLUDE_PARTIES` on Railway (optional), then "Trendy" decide the DJs' card; P6
  (codes on the TV), P14 ("Nowości", landing pages); the three Polish texts with "DJ" and a masculine verb (`ImpersonalPolishTextsTest`).
- **Railway waits for GitHub's checks** (`checkSuites`): a red check — even Maven Central's `429` before any test — makes the deploy
  SKIPPED, and a green re-run does not deploy it; then "Deploy Latest Commit" (Ctrl+K in the service), not `redeploy`. The deploy
  window (#269, Fri–Sun 18:00–6:00) holds a commit back the same way. UptimeRobot: `docs/monitoring.md`.
- **The plans:** everyone keeps Pro (`PLANS_ENFORCE=false`) until there are customers and a registered business; `/pro` public with
  one free card; the day's steps: `docs/plans-switch-on.md`; the owner's picks: `docs/history/session-handoff-2026-11-17.md`.
- **Only Cloudflare reaches the app** (since 2026-11-06): the Cloudflare Transform Rule `X-Scan2Play-Origin` and Railway's
  `ORIGIN_SECRET`; Railway's own address is 403. To change the secret: the rule and the variable together (403 for a minute between
  the two); never delete it on the live site — with `GUEST_CLIENT_IP_HEADER` set the app then does not start (Sections 8, 10).
- **The database's copies:** nightly to Cloudflare R2 (`db-backup`), encrypted (`AGE_RECIPIENT`, `.dump.age`, no `spring_session*`
  rows) since 2026-12-06: "Backup done" every night, 12-10 … 12-12 ~99 KB. The private key: the owner's machine and a passphrase-locked
  copy in the owner's e-mail. Restore last checked 2026-12-02 (a plain `.dump`). **Waits: the next monthly restore (~2027-01-02), of a
  `.age` copy** — the proof the key opens them; a look at the bucket's Settings (not public, the 30-day rule).
- **The repository is public** (`LICENSE`: viewing only) — GitHub Actions have no minute limit. Nothing secret in the repo, the docs
  or a commit — ever.
- **Cloud sessions:** the environment `scan2play` (personal) allows `www.scan2play.com.pl` — the curl of a release check; the
  Default environment allows no site. **Railway:** neither service sleeps; a spending limit of 15 USD (an alert at 10 USD);
  Healthcheck Path `/privacy`.

## Next

The owner's numbered ideas — what each is, what is built, what waits — are in `docs/ideas.md`. Open now: see "Start here".

## Later (not now)

A. **The library for guests:** first suggestions from the DJ's library before iTunes; a full "library only" mode (no AI, karaoke) only
   after talks with DJs. Asked again 2026-10-28 ("gość widzi tylko piosenki z biblioteki?" — and the cheaper "przyjmuj tylko z
   biblioteki", ✗ refused at once): the owner, "jednak nie warto". Analysed again 2026-11-04 (item 7): B (V57) and D0 (V58, the
   suggestions the DJ has marked) built; the full D (the library searched) and the hard mode wait for the owner.
B. "Opis klimatu" → "Opis imprezy" with a note in the panel that the AI reads it (the guide says it since 2026-10-28: optional, counts
   for more than the vibe, adds to it or — with the vibe "Dowolny" — replaces it).
C. (Done 2026-10-28: on a phone "Ukryj ✗", "+ Dodaj" and the search on one line.)
D. GitHub Actions' minutes: no limit while the repository is public; estimate the use from the workflows' history if it goes
   private (2 000 minutes, budgets at $0 — the tests would stop and Railway might hold `main`'s deploy).
E. From the history (`session-handoff-2026-10-24.md`): talks with DJs (its item 1), Gemini + Google Search for lyrics (item 6), the
   terms before `PLANS_ENFORCE` (item 5), the Gemini comparison for the next model (item 4).
F. **A light theme for the guests — only when someone asks** (the DJ's panel has its day theme since 2026-12-08, Section 6.7;
   the owner, 2026-10-28, about the rest: not now). Dark is right where the app is used: a DJ's booth in
   a dark room (a bright panel dazzles and lights the room; DJ software is dark), guests' phones in the dark; the print is light
   already (its four themes). The cost: the colours are tokens (`app.css`), but the templates carry dark Bootstrap classes
   (`text-light` ×71, `btn-outline-light` ×60, `border-secondary` ×58, `bg-dark` ×28, `bg-black` ×24, `text-white` ×23) and
   `color-scheme: dark` on 22 pages — each moved to a token, then every contrast checked twice. When DJs of daytime outdoor events
   ask: first the guest page alone, light by the phone's own setting (`prefers-color-scheme`), the panel staying dark.

G. **The comment style "Ciekawostki"** (`CommentStyle.TRIVIA`, V65): built in `93938b2`, reverted after `GeminiComparison trivia`
   (2026-11-08): the world's hits right, the Polish songs about half made up ("Orła cień" sung by Kasia Stankiewicz, "Sen o
   Victorii" on "Detox") although the prompt forbids guessing. Parked (the owner); again only with Google Search, measured first.

## Waiting for the owner (not code)

- `VAPID_PUBLIC_KEY` / `VAPID_PRIVATE_KEY` in the `dev` environment (IntelliJ or a dev server): without them "To urządzenie" has no
  switch of the notifications (the owner's screenshot, 2026-10-28) — the same pair as production, never in the repo or a chat.
- Gemini's prepaid credits: top up or auto-reload (at zero every request goes to the DJ unchecked); a budget alert in Google Cloud.
- YouTube key "Klucz API 2" and `YOUTUBE_API_KEY` in IntelliJ, the Spotify app and `SPOTIFY_*` in IntelliJ — delete them; the
  disabled OAuth secret `****IgiS` — delete it.
- Search Console: request the indexing of `/dj-weselny`, `/kluby`, `/puby`.
- `SCAN2PLAY_GUEST_URL` in IntelliJ follows the local network's address — change it when the network changes.
- `server.forward-headers-strategy=FRAMEWORK` trusts `X-Forwarded-*` and the guests' limit `CF-Connecting-IP`: safe because only
  Cloudflare reaches the app (`OriginGuardFilter`, `ORIGIN_SECRET`) — keep the Cloudflare rule and the variable together.
