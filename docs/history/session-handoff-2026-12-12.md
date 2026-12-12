# Session handoff — moved 2026-12-12

From `SESSION_HANDOFF.md`, word for word: the whole "Start here" as it was on 2026-12-08 (last edited with the DJ's day theme,
`55df26c`). Every branch it names is merged since — #325 … #362 (checked 2026-12-12: `main` = `51cfe89`, `dev` = `205fcc4`; the only
open PR is #259). The items still true (waits for the owner, the standing notes) are carried, shortened, into the new "Start here".

## Releases since 2026-11-28 (Railway, read 2026-12-12)

Each a SUCCESS, from `main` (a SKIPPED one before several — the deploy window or a red check — then a SUCCESS of the same commit):
#321 `22c50b1` 11-29 14:21 · #323 `5c706e0` 11-29 20:15 (V87, V88; V89) · #325 `0bb9ae0` 11-30 10:07 (V90) · #327 `a6c6889` 11-30 11:09 ·
#329 `bce5a3b` 11-30 14:48 · #331 `e2a9a46` 11-30 20:51 · #333 `6d20c86` 12-01 14:44 · #336 `2039890` 12-02 08:05 · #340 `44aaebb`
12-02 14:59 · #342 `e79e24c` 12-02 17:04 · #344 `cdb433b` 12-02 22:21 · #348 `20054ed` 12-03 17:47 (#346 in it) · #350 `5a9d608` 12-04
10:46 · #354 `e48b1ff` 12-06 22:21 (#351–#353 in it: the full review's fixes) · #356 `c23383d` 12-07 12:15 (V91) · #360 `ab8cc44` 12-09
15:10 (#357 in it: the DJ's day theme) · #362 `51cfe89` 12-10 16:33 (live: started 16:46:36 in 8.71 s, Flyway at v91 "up to date",
PostgreSQL 18.6, 0 WARN, 0 × 5xx of 3106 requests in 48 h; one Tomcat `InvalidParameterException` 12-11 14:43 — a bot's
`phpinfo` probe; the 4xx in three bursts, scanners). No deploy FAILED or CRASHED.

## "Start here", as it was

- **2026-11-29 — the state.** `main` = `4beb2e1` (#319: "🎶 Teraz: …" on the TV and the kiosk, the night's set kept, V83–V86), `dev` =
  `815035b` (#320); every PR up to #320 merged. The deploy: 2026-11-28 11:02 UTC, SUCCESS (after a SKIPPED one, below), Flyway at
  v86, started in 6.0 s, no WARN, 0 × 5xx. The history of #319 / #320 and the reviews: `docs/history/session-handoff-2026-11-29.md`.
- **Waits for the owner (#319):** a look at a real party — the "Teraz" bar on the TV and the kiosk, "JUŻ GRAŁO" on a guest's phone,
  "Co to było?", the question when "Zapisuj set wieczoru" goes off, "Cały set" in the next morning's summary.
- **2026-11-29 — merged (#323 / #324, `main` = `5c706e0`, not deployed yet — the weekend's window):** "Zgadnij piosenkę" (V87) and
  "Bingo muzyczne" (V88, Pro) with the fixes of the review (`docs/history/review-2026-11-29-guest-games.md`; V89 an index). Waits: the
  deploy (Flyway at v89), a look on a phone and a TV; the owner's P6 (the codes on the TV) and P14 ("Nowości", the landing pages).
- **2026-11-30 — "⇄ Wymień" (V90) merged:** #325 / #326 and the review's fixes #327 / #328 (`main` = `a6c6889`, not deployed yet —
  then Flyway at v90): a guest swaps a field not ticked, counting from 5 min after the swap, 3 a card (`05-1k-bingo.md`). Waits for the
  owner: a look on a phone. **`claude/peaceful-archimedes-xl6vzh`** (no PR yet): `ca86eb9` (no reversed file names among the library's
  artists, the DJ's list in columns) and the fixes of `docs/history/review-2026-11-30-bingo-swaps-fixes.md` (N1–N3, a shorter DJ's list).
- **`claude/great-bell-cnv4bs`** (no PR yet): "🎲 Wylosuj 25 z biblioteki" on `/dj/bingo`; a title's "(feat. X)" ticks X. Reviewed:
  `docs/history/review-2026-11-30-bingo-draw-and-guests.md` (G1, D1–D4, N1 fixed), then a PR to `dev`.
- **`claude/ecstatic-cannon-6bj95a`** (#333 / #334 merged; a new PR to `dev`): "Powiadomienia o prośbach" above an empty queue
  (`push-offer.js`), now also right after "Pierwszy raz?" / "Nowości" is closed, no reload. Reviewed:
  `docs/history/review-2026-12-01-push-offer.md`, then `-push-offer-2.md` (all fixed, W1 and D1–D7 on the owner's word). Waits: a
  try of "Włącz" on Android and the iPhone app (P9).
- **2026-12-02 — released #339 / #340** (`main` = `44aaebb`; the deploy 15:12 UTC SUCCESS, "Origin guard on", Flyway at v90, 0 × 5xx):
  no start without `ORIGIN_SECRET` while `GUEST_CLIENT_IP_HEADER` is set; every `party_code` follows a new code (`MigrationIT`), the
  guests' limits too (`moveParty`); the backup restore check (waits for the owner, below).
- **`claude/party-code-by-hand`** (#341 to `dev`, #342 to `main`): a party without a printer — "Jesteś gościem? Wpisz kod imprezy" on `/` and the 404 of a
  code (`GET /p?code=`), `/p/{code}` in lower case redirected, new codes without O, I, 0, 1, "🖨 Nie masz drukarki?" under the empty
  queue. Reviewed: `docs/history/review-2026-12-02-party-code-by-hand.md` (B1, P1–P7, D1–D4 fixed; P5: on a laptop one line in the header —
  the owner's pick). Waits: a look on a phone, then the merge.
- **`claude/brave-darwin-pecf6s`** (#343 to `dev`, #344 to `main`): "Twoje konto" — the last group of the settings (everyone's): the address and the way
  of logging in, "Zmień hasło" (the current one first, other sessions end, an e-mail), Google's page for a Google account,
  "Zalogowano jako" in the account menu (Section 8). Reviewed: `docs/history/review-2026-12-02-account-password.md` (S1, P1–P6,
  D1–D6, S2, P8 fixed; P7, S3 kept — the owner's word); waits: a look on a phone, then the merge.
- **`claude/hopeful-newton-c5t9hm`** (#345 / #346 merged, `main` = `eb42d6f`): "Zmień hasło" no longer jumps — the redirect without `#accountCard`, the page back
  where it was, the answer under the button (`data-s2p-answer`, `scroll-restore.js`). Tried by the owner locally. Found: iTunes's
  search returns no explicit-only songs (Bad Bunny's "Safaera": only karaoke and covers) — not our filter.
- **`claude/inspiring-volta-fqi4um`** (#347 to `dev`, #348 to `main`): "Zagrane samo" reads djay Pro (`deck-agent` `DjayLibrary`: `MediaLibrary.db`'s
  `historySessionItems`, a song counts 30 s after its start unless its deck started another; tried on the owner's Windows, djay 6.0),
  the texts (panel, guide, `/pro`, privacy) name djay; `tools/spike/djay_spike.py`. **Tried end to end 2026-12-03** (the branch's
  build, production, Spotify in djay): a request marked by itself 33 s after its audible start, none while silent. Reviewed:
  `docs/history/review-2026-12-03-djay.md` (all fixed). Waits: the merge, then "Run workflow" from `main` with
  the deploy. Not tried: TIDAL / local files in djay, decks 3/4, Automix, macOS.
- **`claude/fervent-gates-ypd6on`** (a PR to `dev`): the AI's prompt — a song is rejected for the genre or the notes only when the AI knows the
  artist, no promise that it plays, no jokes about dancing or illness; measured on Gemini (Section 7.1), `gemini-3.6-flash` stays. Waits:
  the review, then the merge. Not in it: the "already played" list has no time limit (`findRecentlyPlayed`: last event's songs too).
- **`claude/bold-carson-itego4`** (#355 to `dev`, #356 to `main`; `claude/optimistic-shannon-ukbc61` + its review's fixes): "✏️ nowe od gospodarzy" — a hosts'
  save of a plan the DJ's side has not seen: on the list of events, in the settings, above the queue (tonight's in its card), once at the
  top of the plan's page (V91 `plan_seen_at` = the save seen; `05-1i-wishes.md`; review `review-2026-12-06-plan-hosts-changes.md`).
  Unit 1733, `EventPlanIT` / `MigrationIT` 42 green. Waits: a look on a phone, the merge (`main` deploys V91).
- **`claude/happy-cray-lt1m3l`** (no PR yet): the DJ's day theme — "☀️" / "🌙" in the panel's account bar, a cream page with the
  brand's cyan (variant "B" of three previews, the owner's pick), the DJ's pages only, remembered on the device (Section 6.7,
  `dj-day.css`, `dj-theme.js`). Reviewed (`docs/history/review-2026-12-08-dj-day-theme.md`, B1–B4, P1–P3, D1–D10 fixed on
  **`claude/compassionate-albattani-o9j60k`** = this branch + the fixes). Waits: a look in daylight (laptop, phone; the emoji on
  Windows and an iPhone), then a PR to `dev` from that branch.
- **2026-12-05 — the full review** (`claude/peaceful-clarke-1vy9uv`, read only): `docs/history/review-2026-12-05-full/README.md` — 89 new
  points, 0 high, 5 medium (security: the backup holds live sessions, the password limit vs parallel requests, the library parser's
  depth and `BigDecimal`, the healthcheck exception of `OriginGuardFilter`). Waits: the owner's pick of what to fix (P1 first).
- **Waits for the owner (from the releases):** "Run workflow" of "Program DJ-a (deck-agent)" from `main` (the window's "OSTATNIA
  PIOSENKA", the program's name sent); a try on a Mac (the program, Spotify) and a real Serato; a registration with a password on
  production (Brevo must send); on an iPhone Enter ("Idź") on `/login`; `TRENDS_EXCLUDE_PARTIES` on Railway (optional), then 2–4
  weeks of "Trendy" decide the DJs' card; a look on a phone at "Plan imprezy" (the hosts' page, the panel on the evening).
- **Railway waits for GitHub's checks** (`checkSuites`): a red check — even Maven Central's `429` before any test — makes the deploy
  SKIPPED, and a green re-run does not deploy it; then "Deploy Latest Commit" (Ctrl+K in the service), not `redeploy` (seen
  2026-11-28). The deploy window (#269, Fri–Sun 18:00–6:00) holds a commit back the same way. UptimeRobot: `docs/monitoring.md`.
- **Waits for the owner (the wishes, #263):** the three older Polish texts with "DJ" and a masculine verb (`guest.vote.gone`,
  `party.ended.subtitle`, `party.tip.title`, listed in `ImpersonalPolishTextsTest`); item 13 parked (the owner). To try on an
  **iPhone**: "⭐" and "Nowy link" in "Obsługa" come back where they were.
- **The plans:** everyone keeps Pro (`PLANS_ENFORCE=false`) until there are customers and a registered business; `/pro` public with
  one free card; the day's steps: `docs/plans-switch-on.md`; the owner's picks: `docs/history/session-handoff-2026-11-17.md`.
- **Only Cloudflare reaches the app** (since 2026-11-06): the Cloudflare Transform Rule `X-Scan2Play-Origin` and Railway's
  `ORIGIN_SECRET`; Railway's own address is 403. To change the secret: the rule and the variable together (403 for a minute between
  the two); never delete it on the live site — with `GUEST_CLIENT_IP_HEADER` set the app then does not start (Sections 8, 10).
- **The database's copies:** nightly to Cloudflare R2 (`db-backup`): "Backup done" every night 11-26 … 12-02 (278–292 KB; 12-02 98 KB
  after one account deleted 12-01 14:58 UTC); the bucket: a file every night since 11-16. **Restore checked 2026-12-02** (the owner's
  machine, PostgreSQL 18.3, `scan2play-2026-12-02.dump`): exit 0, no error, Flyway 90, 13 parties, 36 requests — next in a month.
  Waits: a look at the bucket's Settings (not public, the 30-day rule). By hand only before a migration that changes existing rows.
  **Encrypted since 2026-12-06** (`AGE_RECIPIENT` on `db-backup`, a classic X25519 key): the first run gave
  `scan2play-2026-12-06.dump.age` (99 KB, no `spring_session*` rows). The private key: the owner's machine
  (`$HOME\scan2play-backup-key.txt`) and a copy locked with a passphrase in the owner's e-mail. Waits: a restore of a `.age` copy
  (the next monthly check) — the proof that the key opens them.
- **The repository is public** (`LICENSE`: viewing only) — GitHub Actions have no minute limit. Nothing secret in the repo, the docs
  or a commit — ever.
- **Cloud sessions:** the environment `scan2play` (personal) allows `www.scan2play.com.pl` — the curl of a release check; the
  Default environment allows no site. **Railway:** neither service sleeps; a spending limit of 15 USD (an alert at 10 USD);
  Healthcheck Path `/privacy`.
